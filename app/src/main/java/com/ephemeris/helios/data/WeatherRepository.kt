package com.ephemeris.helios.data

import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.LiveHourlyCalibration
import com.ephemeris.helios.utils.datastore.SettingsDataStore
import com.ephemeris.helios.utils.location.Coordinates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

sealed interface WeatherState {
    data object MissingApiKey : WeatherState
    data object Idle : WeatherState
    data class Loading(val previous: WeatherSnapshot? = null) : WeatherState
    data class Ready(val snapshot: WeatherSnapshot) : WeatherState
    data class Error(val message: String, val previous: WeatherSnapshot? = null) : WeatherState

    val snapshotOrNull: WeatherSnapshot?
        get() = when (this) {
            is Ready -> snapshot
            is Loading -> previous
            is Error -> previous
            else -> null
        }
}

/**
 * Single source of truth for WeatherAPI.com current weather & 6-hour forecast,
 * plus the effective [AtmosphericConditions] applied across Helios.
 *
 * Live weather overrides manual sky/cloud settings ONLY when:
 * 1. User enabled "Live Weather" in Weather settings (`useLiveWeather == true`), AND
 * 2. TimeMachine is set to Now (`timeRepository.isAutoUpdateEnabled == true`), AND
 * 3. A valid WeatherAPI snapshot is available.
 *
 * Whenever the user scrubs TimeMachine (`isAutoUpdateEnabled == false`), live weather
 * automatically pauses and falls back to the user's manual sky settings.
 */
class WeatherRepository(
    private val locationRepository: LocationRepository,
    private val timeRepository: TimeRepository,
    settingsDataStore: SettingsDataStore,
    private val backendClient: HeliosBackendClient,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val fetchMutex = Mutex()

    val hasApiKey: Boolean = backendClient.isConfigured

    private val _weatherState = MutableStateFlow<WeatherState>(
        if (hasApiKey) WeatherState.Idle else WeatherState.MissingApiKey,
    )
    val weatherState: StateFlow<WeatherState> = _weatherState.asStateFlow()

    val latestSnapshot: StateFlow<WeatherSnapshot?> = _weatherState
        .map { it.snapshotOrNull }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = null,
        )

    private val useLiveWeatherFlow = settingsDataStore.settingsFlow
        .map { it.useLiveWeather }
        .distinctUntilChanged()

    private val manualConditionsFlow = settingsDataStore.settingsFlow
        .map { it.atmosphericConditions }
        .distinctUntilChanged()

    val isLiveWeatherApplied: StateFlow<Boolean> = combine(
        useLiveWeatherFlow,
        timeRepository.isAutoUpdateEnabled,
        latestSnapshot,
    ) { enabled, isNow, snapshot ->
        enabled && isNow && snapshot != null
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = false,
    )

    val isLiveWeatherPausedByTimeMachine: StateFlow<Boolean> = combine(
        useLiveWeatherFlow,
        timeRepository.isAutoUpdateEnabled,
    ) { enabled, isNow ->
        enabled && !isNow
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = false,
    )

    /**
     * Effective atmospheric conditions used by [EphemerisRepository], Exposure, and all charts.
     */
    val effectiveAtmosphericConditions: StateFlow<AtmosphericConditions> = combine(
        manualConditionsFlow,
        useLiveWeatherFlow,
        timeRepository.isAutoUpdateEnabled,
        latestSnapshot,
    ) { manual, useLive, isNow, snapshot ->
        if (useLive && isNow && snapshot != null) {
            snapshot.toAtmosphericConditions(groundSurface = manual.groundSurface)
        } else {
            manual
        }
    }.distinctUntilChanged()
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = AtmosphericConditions.DEFAULT,
        )

    private val currentDateZoneFlow = timeRepository.currentTime
        .map { it.toLocalDate() to it.zone }
        .distinctUntilChanged()

    private val groundSurfaceFlow = manualConditionsFlow
        .map { it.groundSurface }
        .distinctUntilChanged()

    /**
     * Hourly live-weather calibration (hourly cloud cover/layer + hourly reverse-engineered ozone)
     * for today's local date. Non-null ONLY when Live Weather is active and TimeMachine is at Now.
     */
    val liveHourlyCalibration: StateFlow<LiveHourlyCalibration?> = combine(
        isLiveWeatherApplied,
        latestSnapshot,
        locationRepository.coordinates,
        currentDateZoneFlow,
        groundSurfaceFlow,
    ) { applied, snapshot, coords, dateZone, groundSurface ->
        if (applied && snapshot != null && coords != null) {
            LiveHourlyCalibration.fromSnapshot(
                snapshot = snapshot,
                date = dateZone.first,
                zoneId = dateZone.second,
                coordinates = coords,
                groundSurface = groundSurface,
            )
        } else {
            null
        }
    }.distinctUntilChanged()
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = null,
        )

    init {
        if (hasApiKey) {
            // Auto-fetch whenever Live Weather is turned ON (and TimeMachine is at Now) or location moves
            scope.launch {
                combine(
                    locationRepository.coordinates.filterNotNull(),
                    useLiveWeatherFlow,
                    timeRepository.isAutoUpdateEnabled,
                ) { coords, useLive, isNow ->
                    Triple(coords, useLive, isNow)
                }.collect { (coords, useLive, isNow) ->
                    if (useLive && isNow) {
                        fetchIfStale(coords, force = false)
                    }
                }
            }
        }
    }

    /**
     * Ensures weather data is fresh for the current location (used by Exposure screen and
     * manual refresh button). Respects the 20-minute / 3 km cache unless [force] is `true`.
     */
    fun ensureFresh(force: Boolean = false) {
        if (!hasApiKey) {
            _weatherState.value = WeatherState.MissingApiKey
            return
        }
        val coords = locationRepository.coordinates.value ?: return
        scope.launch {
            fetchIfStale(coords, force = force)
        }
    }

    private suspend fun fetchIfStale(coords: Coordinates, force: Boolean) {
        if (!hasApiKey) {
            _weatherState.value = WeatherState.MissingApiKey
            return
        }
        fetchMutex.withLock {
            val existing = _weatherState.value.snapshotOrNull
            val nowMs = System.currentTimeMillis()
            if (!force && existing != null) {
                val ageMs = nowMs - existing.fetchedAtEpochMs
                val movedMeters = haversineMeters(
                    existing.latitude,
                    existing.longitude,
                    coords.latitude,
                    coords.longitude,
                )
                if (ageMs < CACHE_TTL_MS && movedMeters < DISTANCE_THRESHOLD_METERS) {
                    return
                }
            }

            _weatherState.value = WeatherState.Loading(previous = existing)
            val result = backendClient.fetchWeatherForecast(
                latitude = coords.latitude,
                longitude = coords.longitude,
            )
            result.fold(
                onSuccess = { snapshot ->
                    _weatherState.value = WeatherState.Ready(snapshot)
                },
                onFailure = { error ->
                    _weatherState.value = WeatherState.Error(
                        message = error.message ?: "Unable to reach WeatherAPI",
                        previous = existing,
                    )
                },
            )
        }
    }

    companion object {
        private const val CACHE_TTL_MS = 20 * 60 * 1000L // 20 minutes
        private const val DISTANCE_THRESHOLD_METERS = 3_000.0 // 3 km

        internal fun haversineMeters(
            lat1: Double,
            lon1: Double,
            lat2: Double,
            lon2: Double,
        ): Double {
            val r = 6_371_000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2.0) * sin(dLat / 2.0) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2.0) * sin(dLon / 2.0)
            val c = 2.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
            return r * c
        }
    }
}

package com.ephemeris.helios.data

import android.location.Location
import com.ephemeris.helios.utils.GpsEvent
import com.ephemeris.helios.utils.LocationService
import com.ephemeris.helios.utils.LocationStatus
import com.ephemeris.helios.utils.datastore.LocationDataStore
import com.ephemeris.helios.utils.datastore.SettingsDataStore
import com.ephemeris.helios.utils.location.AltitudeCorrector
import com.ephemeris.helios.utils.location.Coordinates
import com.ephemeris.helios.utils.location.MapboxElevationEngine
import com.ephemeris.helios.utils.location.NativeGeocodingEngine
import com.ephemeris.helios.utils.location.PlaceSearchResult
import com.ephemeris.helios.utils.location.SavedLocation
import com.ephemeris.helios.utils.network.TimeApiClient
import com.ephemeris.helios.utils.round
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.roundToInt

/**
 * Single source of truth for observer coordinates, saved locations DataStore persistence,
 * geocoding/timezone/elevation enrichment, and incoming GPS hardware fixes.
 */
class LocationRepository(
    private val locationDataStore: LocationDataStore,
    settingsDataStore: SettingsDataStore,
    private val geocodingEngine: NativeGeocodingEngine,
    private val locationService: LocationService,
    private val altitudeCorrector: AltitudeCorrector,
    private val mapboxTokenRepository: MapboxTokenRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var saveJob: Job? = null

    private val _isLoaded = MutableStateFlow(false)
    val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    val coordinates: StateFlow<Coordinates?> = combine(
        locationDataStore.coordinatesFlow,
        settingsDataStore.settingsFlow,
    ) { coords, settings ->
        coords?.copy(
            useHorizonDip = settings.useHorizonDip,
            useInstantaneousSemidiameter = settings.useInstantaneousSemidiameter,
        )
    }
        .onEach { _isLoaded.value = true }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = null,
        )

    val savedLocations: StateFlow<List<SavedLocation>> = locationDataStore.savedLocationsFlow
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList(),
        )

    private val _locationStatus = MutableStateFlow(LocationStatus.DISABLED)
    val locationStatus: StateFlow<LocationStatus> = _locationStatus.asStateFlow()

    private val _isContinuousTrackingEnabled = MutableStateFlow(false)
    val isContinuousTrackingEnabled: StateFlow<Boolean> = _isContinuousTrackingEnabled.asStateFlow()

    init {
        // Collect GPS fixes off the Main thread (also keeps Geoid fallback I/O off the Main thread)
        scope.launch {
            locationService.gpsEvents.collect { event ->
                when (event) {
                    is GpsEvent.Fix -> {
                        val realAltitude = altitudeCorrector.getRealAltitudeOrNull(event.location)
                        val roundedAltitude = realAltitude?.let { kotlin.math.round(it * 10.0) / 10.0 } ?: 0.0
                        val gpsCoords = Coordinates(
                            latitude = event.location.latitude,
                            longitude = event.location.longitude,
                            altitude = roundedAltitude,
                        )
                        _locationStatus.value = LocationStatus.CURRENT
                        saveCoordinates(
                            newCoordinates = gpsCoords,
                            isFromGPS = true,
                            // If the Fused/network fix lacked an altitude sensor reading, fetch DEM elevation
                            fetchAltitude = realAltitude == null,
                        )
                    }
                    GpsEvent.Failed -> {
                        onLocationRequestFailed()
                    }
                }
            }
        }
    }

    fun onLocationRequestStarted() {
        _locationStatus.value = LocationStatus.SEARCHING
    }

    fun onLocationRequestFailed() {
        if (_locationStatus.value == LocationStatus.SEARCHING) {
            _locationStatus.value = LocationStatus.DISABLED
        }
    }

    fun setContinuousTracking(enabled: Boolean) {
        _isContinuousTrackingEnabled.value = enabled
        if (enabled && _locationStatus.value != LocationStatus.CURRENT) {
            _locationStatus.value = LocationStatus.SEARCHING
        } else if (!enabled && _locationStatus.value == LocationStatus.SEARCHING) {
            _locationStatus.value = LocationStatus.DISABLED
        }
    }

    fun saveCoordinates(
        newCoordinates: Coordinates,
        isFromGPS: Boolean = false,
        fetchAltitude: Boolean = !isFromGPS,
    ) {
        if (!isFromGPS) {
            _locationStatus.value = LocationStatus.DISABLED
        }

        // Cancel any slower in-flight lookup so stale manual/map results can never overwrite a newer GPS fix
        saveJob?.cancel()
        saveJob = scope.launch {
            val finalCoords = enrichCoordinates(
                coordinates = newCoordinates,
                isFromGPS = isFromGPS,
                fetchAltitude = fetchAltitude,
            )
            locationDataStore.saveCoordinates(finalCoords)
        }
    }

    fun saveCurrentLocationToList(customName: String? = null) {
        val current = coordinates.value ?: return
        saveCoordinatesToList(
            target = current,
            customName = customName,
            fetchAltitude = false,
        )
    }

    fun saveCoordinatesToList(
        target: Coordinates,
        customName: String? = null,
        fetchAltitude: Boolean = false,
    ) {
        scope.launch {
            val enriched = enrichCoordinates(
                coordinates = target.copy(
                    locationName = customName?.trim()?.takeIf { it.isNotEmpty() } ?: target.locationName,
                ),
                isFromGPS = false,
                fetchAltitude = fetchAltitude,
            )
            locationDataStore.addOrUpdateSavedLocation(
                SavedLocation(
                    name = enriched.locationName ?: "Saved Location",
                    latitude = enriched.latitude,
                    longitude = enriched.longitude,
                    altitude = enriched.altitude,
                    timezoneId = enriched.timezoneId,
                ),
            )
        }
    }

    fun removeSavedLocation(id: String) {
        scope.launch {
            locationDataStore.removeSavedLocation(id)
        }
    }

    fun restoreSavedLocation(location: SavedLocation, index: Int? = null) {
        scope.launch {
            locationDataStore.restoreSavedLocation(location, index)
        }
    }

    fun renameSavedLocation(id: String, newName: String) {
        scope.launch {
            locationDataStore.renameSavedLocation(id, newName)
        }
    }

    fun selectSavedLocation(location: SavedLocation) {
        if (_isContinuousTrackingEnabled.value) {
            locationService.stopLocationTracking()
            setContinuousTracking(false)
        }
        saveCoordinates(
            newCoordinates = location.toCoordinates(),
            isFromGPS = false,
            fetchAltitude = false,
        )
    }

    suspend fun searchPlaces(query: String): List<PlaceSearchResult> =
        geocodingEngine.searchPlaces(query)

    fun addSearchedPlace(
        place: PlaceSearchResult,
        selectImmediately: Boolean = false,
    ) {
        scope.launch {
            val fullName = listOfNotNull(place.displayName, place.secondaryText)
                .joinToString(", ")
                .ifBlank { place.displayName }
            val enriched = enrichCoordinates(
                coordinates = Coordinates(
                    latitude = place.latitude,
                    longitude = place.longitude,
                    altitude = 0.0,
                    locationName = fullName,
                ),
                isFromGPS = false,
                fetchAltitude = true,
            )
            val saved = SavedLocation(
                name = enriched.locationName ?: fullName,
                latitude = enriched.latitude,
                longitude = enriched.longitude,
                altitude = enriched.altitude,
                timezoneId = enriched.timezoneId,
            )
            locationDataStore.addOrUpdateSavedLocation(saved)
            if (selectImmediately) {
                if (_isContinuousTrackingEnabled.value) {
                    locationService.stopLocationTracking()
                    setContinuousTracking(false)
                }
                _locationStatus.value = LocationStatus.DISABLED
                locationDataStore.saveCoordinates(enriched)
            }
        }
    }

    private suspend fun enrichCoordinates(
        coordinates: Coordinates,
        isFromGPS: Boolean,
        fetchAltitude: Boolean,
    ): Coordinates = coroutineScope {
        val nameDeferred = async {
            coordinates.locationName ?: run {
                val loc = Location("").apply {
                    latitude = coordinates.latitude
                    longitude = coordinates.longitude
                }
                geocodingEngine.getStreetAddress(loc) ?: "Unknown location"
            }
        }

        val timezoneDeferred = async {
            coordinates.timezoneId ?: run {
                val fetched = try {
                    TimeApiClient.getTimezoneForCoordinates(
                        coordinates.latitude,
                        coordinates.longitude,
                    )?.timezone
                } catch (e: Exception) {
                    e.printStackTrace()
                    null
                }
                fetched ?: if (isFromGPS) {
                    // Offline GPS fix: device's own timezone is authoritative
                    ZoneId.systemDefault().id
                } else {
                    // Offline manual location: solar-meridian UTC offset fallback
                    val offsetHours = (coordinates.longitude / 15.0).roundToInt().coerceIn(-12, 14)
                    ZoneOffset.ofHours(offsetHours).id
                }
            }
        }

        val altitudeDeferred = async {
            if (fetchAltitude) {
                val mapboxToken = mapboxTokenRepository.ensureValidToken().orEmpty()
                MapboxElevationEngine.getElevation(
                    lat = coordinates.latitude,
                    lon = coordinates.longitude,
                    accessToken = mapboxToken,
                ).round(1) ?: coordinates.altitude
            } else {
                coordinates.altitude
            }
        }

        coordinates.copy(
            locationName = nameDeferred.await(),
            timezoneId = timezoneDeferred.await(),
            altitude = altitudeDeferred.await(),
        )
    }
}

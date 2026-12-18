package com.ephemeris.helios.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ephemeris.helios.data.DailyEphemerisBundle
import com.ephemeris.helios.data.EphemerisRepository
import com.ephemeris.helios.data.LocationRepository
import com.ephemeris.helios.data.MoonUiData
import com.ephemeris.helios.data.SunUiData
import com.ephemeris.helios.data.TimeRepository
import com.ephemeris.helios.data.WeatherRepository
import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.BurnTimeEstimate
import com.ephemeris.helios.utils.calc.CombinedLightMetrics
import com.ephemeris.helios.utils.calc.EclipseEphemeris
import com.ephemeris.helios.utils.calc.ExposureEngine
import com.ephemeris.helios.utils.calc.FitzpatrickSkinType
import com.ephemeris.helios.utils.calc.LiveUpdatesData
import com.ephemeris.helios.utils.calc.OutdoorActivity
import com.ephemeris.helios.utils.calc.PhotoAstronomyEngine
import com.ephemeris.helios.utils.calc.SpfOption
import com.ephemeris.helios.utils.datastore.AppSettings
import com.ephemeris.helios.utils.datastore.ColorTempMode
import com.ephemeris.helios.utils.datastore.IlluminanceMode
import com.ephemeris.helios.utils.datastore.MeasurementUnitSystem
import com.ephemeris.helios.utils.datastore.ResolvedUnits
import com.ephemeris.helios.utils.datastore.SettingsDataStore
import com.ephemeris.helios.utils.getSunPhase
import com.ephemeris.helios.utils.location.Coordinates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

private const val UPCOMING_ECLIPSE_DISPLAY_COUNT = 4
private const val UPCOMING_ECLIPSE_CACHE_COUNT = 5

data class HomeUiState(
    val currentTime: ZonedDateTime,
    val isAutoUpdateEnabled: Boolean,
    val coordinates: Coordinates,
    val sun: SunUiData,
    val moon: MoonUiData,
    val photoSummary: HomePhotoSummary,
    val burnEstimate: BurnTimeEstimate,
    val skinType: FitzpatrickSkinType,
    val medMultiplier: Double,
    val spf: SpfOption,
    val isLiveWeatherApplied: Boolean,
    val effectiveConditions: AtmosphericConditions,
    val eclipseToday: EclipseEphemeris.LocalEclipseEvent? = null,
    val liveEclipse: EclipseEphemeris.InstantEclipseState? = null,
    val upcomingEclipses: List<EclipseEphemeris.LocalEclipseEvent> = emptyList(),
    val isEclipseLoading: Boolean = false,
    val illuminanceMode: IlluminanceMode = IlluminanceMode.GLOBAL,
    val colorTempMode: ColorTempMode = ColorTempMode.DIRECT,
    val combinedColorTempPurkinje: Boolean = true,
    val unitSystem: MeasurementUnitSystem = MeasurementUnitSystem.SYSTEM,
    val customUnits: ResolvedUnits = ResolvedUnits.METRIC,
    val combinedIlluminance: Double = 0.0,
    val combinedPeakIlluminance: Double = 0.0,
    val combinedColorTemp: Double = Double.NaN,
    val combinedPeakColorTemp: Double = Double.NaN,
)

private data class HomeEphemerisBundle(
    val time: ZonedDateTime,
    val isAutoUpdate: Boolean,
    val coords: Coordinates?,
    val daily: DailyEphemerisBundle?,
    val live: LiveUpdatesData?,
)

private data class HomeEclipseBundle(
    val eclipseToday: EclipseEphemeris.LocalEclipseEvent?,
    val isEclipseTodayLoading: Boolean,
    val upcoming: UpcomingEclipsesState,
)

private data class UpcomingEclipsesState(
    val eclipses: List<EclipseEphemeris.LocalEclipseEvent> = emptyList(),
    val isLoading: Boolean = true,
)

private data class UpcomingEclipseLocationKey(
    val zoneId: ZoneId,
    val latBucket: Int,
    val lngBucket: Int,
)

private data class UpcomingEclipseQuery(
    val date: LocalDate,
    val zoneId: ZoneId,
    val coords: Coordinates,
    val latBucket: Int,
    val lngBucket: Int,
)

private data class UpcomingEclipseWindowCache(
    val locationKey: UpcomingEclipseLocationKey,
    val windowStartDate: LocalDate,
    val eclipses: List<EclipseEphemeris.LocalEclipseEvent>,
)

private data class HomeBurnCacheKey(
    val minuteEpoch: Long,
    val coords: Coordinates,
    val conditions: AtmosphericConditions,
    val skinType: FitzpatrickSkinType,
    val medMultiplier: Double,
    val spf: SpfOption,
    val activity: OutdoorActivity,
)

private data class HomePhotoAstronomyCacheKey(
    val date: LocalDate,
    val zoneId: ZoneId,
    val latitude: Double,
    val longitude: Double,
    val altitude: Double,
    val useHorizonDip: Boolean,
    val useInstantaneousSemidiameter: Boolean,
    val dailyIdentity: Int,
    val moonIlluminationBucket: Int,
)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    locationRepository: LocationRepository,
    private val timeRepository: TimeRepository,
    ephemerisRepository: EphemerisRepository,
    weatherRepository: WeatherRepository,
    private val settingsDataStore: SettingsDataStore,
) : ViewModel() {

    @Volatile private var cachedBurnKey: HomeBurnCacheKey? = null
    @Volatile private var cachedBurnValue: BurnTimeEstimate? = null
    @Volatile private var cachedUpcomingWindow: UpcomingEclipseWindowCache? = null

    private val photoCacheLock = Any()
    private val photoAstronomyCache = object : LinkedHashMap<HomePhotoAstronomyCacheKey, PhotoAstronomyEngine.DailyPhotoAstronomy>(8, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<HomePhotoAstronomyCacheKey, PhotoAstronomyEngine.DailyPhotoAstronomy>?,
        ): Boolean = size > 4
    }

    fun jumpToEclipseInstant(instantUtc: Instant) {
        val zone = timeRepository.currentZoneId.value
        timeRepository.travelTo(instantUtc.atZone(zone))
    }

    fun cycleIlluminanceMode() {
        val current = uiState.value?.illuminanceMode ?: IlluminanceMode.GLOBAL
        viewModelScope.launch {
            settingsDataStore.setIlluminanceMode(current.next())
        }
    }

    fun cycleColorTempMode() {
        val current = uiState.value?.colorTempMode ?: ColorTempMode.DIRECT
        viewModelScope.launch {
            settingsDataStore.setColorTempMode(current.next())
        }
    }

    private val upcomingEclipsesFlow: StateFlow<UpcomingEclipsesState> = combine(
        timeRepository.currentTime,
        locationRepository.coordinates.filterNotNull(),
    ) { time, coords ->
        UpcomingEclipseQuery(
            date = time.toLocalDate(),
            zoneId = time.zone,
            coords = coords,
            latBucket = (coords.latitude * 20.0).roundToInt(),
            lngBucket = (coords.longitude * 20.0).roundToInt(),
        )
    }
        .distinctUntilChanged { old, new ->
            old.date == new.date &&
                old.zoneId == new.zoneId &&
                old.latBucket == new.latBucket &&
                old.lngBucket == new.lngBucket
        }
        .transformLatest { query ->
            val locKey = UpcomingEclipseLocationKey(query.zoneId, query.latBucket, query.lngBucket)
            val dayStartInstant = query.date.atStartOfDay(query.zoneId).toInstant()

            // Reuse cached multi-eclipse window whenever current date stays within the window
            // (padded 1 day backward so crossing midnight back and forth never triggers recomputation).
            val cached = cachedUpcomingWindow
            if (cached != null && cached.locationKey == locKey && !query.date.isBefore(cached.windowStartDate)) {
                val filtered = cached.eclipses.filter { event ->
                    eclipseEndInstant(event).isAfter(dayStartInstant)
                }
                val hasEnough = filtered.size >= UPCOMING_ECLIPSE_DISPLAY_COUNT ||
                    (cached.eclipses.size < UPCOMING_ECLIPSE_CACHE_COUNT && query.date.isBefore(cached.windowStartDate.plusDays(30)))
                if (hasEnough) {
                    emit(
                        UpcomingEclipsesState(
                            eclipses = filtered.take(UPCOMING_ECLIPSE_DISPLAY_COUNT),
                            isLoading = false,
                        ),
                    )
                    return@transformLatest
                }
            }

            // Show loading state immediately; debounce only subsequent date jumps (not initial load)
            // so rapid multi-month TimeMachine scrubbing never churns CPU.
            emit(UpcomingEclipsesState(eclipses = emptyList(), isLoading = true))
            if (cached != null) {
                delay(120.milliseconds)
            }

            val windowStart = query.date.minusDays(1)
            val computed = EclipseEphemeris.findUpcomingEclipses(
                fromTime = windowStart.atStartOfDay(query.zoneId),
                coordinates = query.coords,
                count = UPCOMING_ECLIPSE_CACHE_COUNT,
                maxYearsAhead = 6,
                filter = EclipseEphemeris.EclipseFilter.VISIBLE_LOCALLY,
            )
            currentCoroutineContext().ensureActive()
            cachedUpcomingWindow = UpcomingEclipseWindowCache(
                locationKey = locKey,
                windowStartDate = windowStart,
                eclipses = computed,
            )
            val filtered = computed.filter { event ->
                eclipseEndInstant(event).isAfter(dayStartInstant)
            }
            emit(
                UpcomingEclipsesState(
                    eclipses = filtered.take(UPCOMING_ECLIPSE_DISPLAY_COUNT),
                    isLoading = false,
                ),
            )
        }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = UpcomingEclipsesState(eclipses = emptyList(), isLoading = true),
        )

    private val ephemerisFlow = combine(
        timeRepository.currentTime,
        timeRepository.isAutoUpdateEnabled,
        locationRepository.coordinates,
        ephemerisRepository.dailyData,
        ephemerisRepository.liveUpdates,
    ) { time, isAutoUpdate, coords, daily, live ->
        HomeEphemerisBundle(time, isAutoUpdate, coords, daily, live)
    }

    private val eclipseFlow = combine(
        ephemerisRepository.eclipseToday,
        ephemerisRepository.isEclipseTodayLoading,
        upcomingEclipsesFlow,
    ) { eclipseToday, isTodayLoading, upcoming ->
        HomeEclipseBundle(eclipseToday, isTodayLoading, upcoming)
    }

    val uiState: StateFlow<HomeUiState?> = combine(
        ephemerisFlow,
        eclipseFlow,
        weatherRepository.effectiveAtmosphericConditions,
        weatherRepository.isLiveWeatherApplied,
        settingsDataStore.settingsFlow,
    ) { eph, eclipse, effectiveConditions, isLiveWeatherApplied, settings ->
        buildState(eph, eclipse, effectiveConditions, isLiveWeatherApplied, settings)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null,
        )

    private fun buildState(
        eph: HomeEphemerisBundle,
        eclipse: HomeEclipseBundle,
        effectiveConditions: AtmosphericConditions,
        isLiveWeatherApplied: Boolean,
        settings: AppSettings,
    ): HomeUiState? {
        val coords = eph.coords ?: return null
        val daily = eph.daily ?: return null
        val live = eph.live ?: return null

        val sun = SunUiData(
            live = live.sun,
            daily = daily.sun,
            phase = getSunPhase(live.sun.position.altitude, coords.sunApparentHorizonAlt).desc,
        )
        val moon = MoonUiData(
            live = live.moon,
            daily = daily.moon,
        )

        val moonMetrics = live.moon.metrics
        val illumBucket = (moonMetrics.illuminationPercent / 5.0).roundToInt()
        val dailyCoords = daily.coordinates
        val photoKey = HomePhotoAstronomyCacheKey(
            date = daily.date,
            zoneId = daily.zoneId,
            latitude = dailyCoords.latitude,
            longitude = dailyCoords.longitude,
            altitude = dailyCoords.altitude,
            useHorizonDip = dailyCoords.useHorizonDip,
            useInstantaneousSemidiameter = dailyCoords.useInstantaneousSemidiameter,
            dailyIdentity = System.identityHashCode(daily),
            moonIlluminationBucket = illumBucket,
        )
        val baseAstronomy = synchronized(photoCacheLock) { photoAstronomyCache[photoKey] }
            ?: PhotoAstronomyEngine.calculateDaily(
                date = daily.date,
                zoneId = daily.zoneId,
                coordinates = dailyCoords,
                sunEvents = daily.sun.events,
                sunChartArrays = daily.sun.chartArrays,
                moonChartArrays = daily.moon.chartArrays,
                moonDistanceKm = moonMetrics.distanceKm,
                moonIlluminationPercent = moonMetrics.illuminationPercent,
                moonPhase = moonMetrics.phase,
            ).also { calculated ->
                synchronized(photoCacheLock) { photoAstronomyCache[photoKey] = calculated }
            }
        val liveAstronomy = baseAstronomy.copy(
            moonExtreme = PhotoAstronomyEngine.evaluateMoonExtreme(
                distanceKm = moonMetrics.distanceKm,
                illuminationPercent = moonMetrics.illuminationPercent,
                phase = moonMetrics.phase,
            ),
        )
        val photoSummary = buildHomePhotoSummary(
            sun = sun,
            moon = moon,
            coordinates = coords,
            astronomy = liveAstronomy,
            currentTime = eph.time,
            atmosphericConditions = effectiveConditions,
        )

        val minuteBucket = eph.time.toEpochSecond() / 60L
        val burnKey = HomeBurnCacheKey(
            minuteEpoch = minuteBucket,
            coords = coords,
            conditions = effectiveConditions,
            skinType = settings.exposureSkinType,
            medMultiplier = settings.exposureMedMultiplier,
            spf = settings.exposureSpf,
            activity = settings.exposureActivity,
        )
        val burnEstimate = if (burnKey == cachedBurnKey && cachedBurnValue != null) {
            cachedBurnValue!!
        } else {
            ExposureEngine.calculateBurnTime(
                startTime = eph.time,
                coordinates = coords,
                conditions = effectiveConditions,
                skinType = settings.exposureSkinType,
                spf = settings.exposureSpf,
                activity = settings.exposureActivity,
                currentUviOverride = sun.metrics.uvIntensity,
                medMultiplier = settings.exposureMedMultiplier,
            ).also {
                cachedBurnKey = burnKey
                cachedBurnValue = it
            }
        }

        val combinedIlluminance = CombinedLightMetrics.combineIlluminance(
            sun = sun.metrics,
            moon = moon.metrics,
            mode = settings.illuminanceMode,
        )
        val combinedPeakIlluminance = max(
            sun.dailyPeakMetrics.illuminanceFor(settings.illuminanceMode),
            CombinedLightMetrics.combineIlluminance(
                sun = null,
                moon = moon.dailyPeakMetrics,
                mode = settings.illuminanceMode,
            ),
        )
        val combinedColorTemp = CombinedLightMetrics.combineColorTemp(
            sun = sun.metrics,
            moon = moon.metrics,
            mode = settings.colorTempMode,
            lunarPurkinje = settings.combinedColorTempPurkinje,
        )
        val combinedPeakColorTemp = CombinedLightMetrics.combineColorTemp(
            sun = sun.dailyPeakMetrics,
            moon = moon.dailyPeakMetrics,
            mode = settings.colorTempMode,
            lunarPurkinje = settings.combinedColorTempPurkinje,
        )

        val isEclipseLoading = eclipse.eclipseToday == null &&
            eclipse.upcoming.eclipses.isEmpty() &&
            (eclipse.isEclipseTodayLoading || eclipse.upcoming.isLoading)

        return HomeUiState(
            currentTime = eph.time,
            isAutoUpdateEnabled = eph.isAutoUpdate,
            coordinates = coords,
            sun = sun,
            moon = moon,
            photoSummary = photoSummary,
            burnEstimate = burnEstimate,
            skinType = settings.exposureSkinType,
            medMultiplier = settings.exposureMedMultiplier,
            spf = settings.exposureSpf,
            isLiveWeatherApplied = isLiveWeatherApplied,
            effectiveConditions = effectiveConditions,
            eclipseToday = eclipse.eclipseToday,
            liveEclipse = live.eclipseState,
            upcomingEclipses = eclipse.upcoming.eclipses,
            isEclipseLoading = isEclipseLoading,
            illuminanceMode = settings.illuminanceMode,
            colorTempMode = settings.colorTempMode,
            combinedColorTempPurkinje = settings.combinedColorTempPurkinje,
            unitSystem = settings.unitSystem,
            customUnits = settings.customUnits,
            combinedIlluminance = combinedIlluminance,
            combinedPeakIlluminance = combinedPeakIlluminance,
            combinedColorTemp = combinedColorTemp,
            combinedPeakColorTemp = combinedPeakColorTemp,
        )
    }

    private fun eclipseEndInstant(event: EclipseEphemeris.LocalEclipseEvent): Instant = when (event) {
        is EclipseEphemeris.LocalEclipseEvent.Solar ->
            event.details.c4?.instantUtc
                ?: event.details.global.p4Utc
                ?: event.greatestEclipseUtc
        is EclipseEphemeris.LocalEclipseEvent.Lunar -> event.details.p4.instantUtc
    }
}

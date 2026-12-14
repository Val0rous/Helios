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
import com.ephemeris.helios.utils.calc.EclipseEphemeris
import com.ephemeris.helios.utils.calc.ExposureEngine
import com.ephemeris.helios.utils.calc.FitzpatrickSkinType
import com.ephemeris.helios.utils.calc.LiveUpdatesData
import com.ephemeris.helios.utils.calc.OutdoorActivity
import com.ephemeris.helios.utils.calc.PhotoAstronomyEngine
import com.ephemeris.helios.utils.calc.SpfOption
import com.ephemeris.helios.utils.datastore.AppSettings
import com.ephemeris.helios.utils.datastore.SettingsDataStore
import com.ephemeris.helios.utils.getSunPhase
import com.ephemeris.helios.utils.location.Coordinates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.roundToInt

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
)

private data class HomeEphemerisBundle(
    val time: ZonedDateTime,
    val isAutoUpdate: Boolean,
    val coords: Coordinates?,
    val daily: DailyEphemerisBundle?,
    val live: LiveUpdatesData?,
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
    val moonIlluminationBucket: Int,
)

private data class HomeUpcomingEclipseCacheKey(
    val date: LocalDate,
    val zoneId: ZoneId,
    val latBucket: Int,
    val lngBucket: Int,
)

class HomeViewModel(
    locationRepository: LocationRepository,
    private val timeRepository: TimeRepository,
    ephemerisRepository: EphemerisRepository,
    weatherRepository: WeatherRepository,
    settingsDataStore: SettingsDataStore,
) : ViewModel() {

    @Volatile private var cachedBurnKey: HomeBurnCacheKey? = null
    @Volatile private var cachedBurnValue: BurnTimeEstimate? = null
    @Volatile private var cachedPhotoKey: HomePhotoAstronomyCacheKey? = null
    @Volatile private var cachedPhotoAstronomy: PhotoAstronomyEngine.DailyPhotoAstronomy? = null
    @Volatile private var cachedUpcomingEclipseKey: HomeUpcomingEclipseCacheKey? = null
    @Volatile private var cachedUpcomingEclipses: List<EclipseEphemeris.LocalEclipseEvent> = emptyList()

    fun jumpToEclipseInstant(instantUtc: Instant) {
        val zone = timeRepository.currentZoneId.value
        timeRepository.travelTo(instantUtc.atZone(zone))
    }

    private val ephemerisFlow = combine(
        timeRepository.currentTime,
        timeRepository.isAutoUpdateEnabled,
        locationRepository.coordinates,
        ephemerisRepository.dailyData,
        ephemerisRepository.liveUpdates,
    ) { time, isAutoUpdate, coords, daily, live ->
        HomeEphemerisBundle(time, isAutoUpdate, coords, daily, live)
    }

    val uiState: StateFlow<HomeUiState?> = combine(
        ephemerisFlow,
        weatherRepository.effectiveAtmosphericConditions,
        weatherRepository.isLiveWeatherApplied,
        settingsDataStore.settingsFlow,
    ) { eph, effectiveConditions, isLiveWeatherApplied, settings ->
        buildState(eph, effectiveConditions, isLiveWeatherApplied, settings)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null,
        )

    private fun buildState(
        eph: HomeEphemerisBundle,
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
        val photoKey = HomePhotoAstronomyCacheKey(
            date = eph.time.toLocalDate(),
            zoneId = eph.time.zone,
            latitude = coords.latitude,
            longitude = coords.longitude,
            altitude = coords.altitude,
            useHorizonDip = coords.useHorizonDip,
            moonIlluminationBucket = illumBucket,
        )
        val baseAstronomy = if (photoKey == cachedPhotoKey && cachedPhotoAstronomy != null) {
            cachedPhotoAstronomy!!
        } else {
            PhotoAstronomyEngine.calculateDaily(
                date = eph.time.toLocalDate(),
                zoneId = eph.time.zone,
                coordinates = coords,
                sunEvents = daily.sun.events,
                sunChartArrays = daily.sun.chartArrays,
                moonChartArrays = daily.moon.chartArrays,
                moonDistanceKm = moonMetrics.distanceKm,
                moonIlluminationPercent = moonMetrics.illuminationPercent,
                moonPhase = moonMetrics.phase,
            ).also {
                cachedPhotoKey = photoKey
                cachedPhotoAstronomy = it
            }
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

        val upcomingKey = HomeUpcomingEclipseCacheKey(
            date = eph.time.toLocalDate(),
            zoneId = eph.time.zone,
            latBucket = (coords.latitude * 20.0).roundToInt(),
            lngBucket = (coords.longitude * 20.0).roundToInt(),
        )
        val upcomingEclipses = if (upcomingKey == cachedUpcomingEclipseKey && cachedUpcomingEclipses.isNotEmpty()) {
            cachedUpcomingEclipses
        } else {
            EclipseEphemeris.findUpcomingEclipses(
                fromTime = eph.time.toLocalDate().atStartOfDay(eph.time.zone),
                coordinates = coords,
                count = 4,
                maxYearsAhead = 6,
                filter = EclipseEphemeris.EclipseFilter.VISIBLE_LOCALLY,
            ).also {
                cachedUpcomingEclipseKey = upcomingKey
                cachedUpcomingEclipses = it
            }
        }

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
            eclipseToday = daily.eclipseToday,
            liveEclipse = live.eclipseState,
            upcomingEclipses = upcomingEclipses,
        )
    }
}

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
import com.ephemeris.helios.utils.calc.LiveUpdatesData
import com.ephemeris.helios.utils.calc.LocalDayTimeline
import com.ephemeris.helios.utils.calc.MilkyWayEphemeris
import com.ephemeris.helios.utils.calc.PhotoAstronomyEngine
import com.ephemeris.helios.utils.getSunPhase
import com.ephemeris.helios.utils.location.Coordinates
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.roundToInt

data class PhotoUiState(
    val currentTime: ZonedDateTime,
    val coordinates: Coordinates,
    val sun: SunUiData,
    val moon: MoonUiData,
    val astronomy: PhotoAstronomyEngine.DailyPhotoAstronomy,
    val atmosphericConditions: AtmosphericConditions = AtmosphericConditions.DEFAULT,
)

private data class DailyPhotoAstronomyCacheKey(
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

private data class MilkyWaySeasonCacheKey(
    val year: Int,
    val zoneId: ZoneId,
    val latitude: Double,
    val longitude: Double,
    val altitude: Double,
    val useHorizonDip: Boolean,
)

class PhotoViewModel(
    locationRepository: LocationRepository,
    private val timeRepository: TimeRepository,
    ephemerisRepository: EphemerisRepository,
    weatherRepository: WeatherRepository,
) : ViewModel() {

    private var cachedKey: DailyPhotoAstronomyCacheKey? = null
    private var cachedAstronomy: PhotoAstronomyEngine.DailyPhotoAstronomy? = null
    private var cachedSeasonKey: MilkyWaySeasonCacheKey? = null
    private var cachedSeason: MilkyWayEphemeris.SeasonInfo? = null

    val uiState: StateFlow<PhotoUiState?> = combine(
        timeRepository.currentTime,
        locationRepository.coordinates,
        ephemerisRepository.dailyData,
        ephemerisRepository.liveUpdates,
        weatherRepository.effectiveAtmosphericConditions,
    ) { time, coords, daily, live, effectiveConditions ->
        buildState(time, coords, daily, live, effectiveConditions)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = buildState(
            time = timeRepository.currentTime.value,
            coords = locationRepository.coordinates.value,
            daily = ephemerisRepository.dailyData.value,
            live = ephemerisRepository.liveUpdates.value,
            effectiveConditions = weatherRepository.effectiveAtmosphericConditions.value,
        ),
    )

    fun jumpToDecimalHour(hour: Double) {
        val state = uiState.value ?: return
        if (!hour.isFinite()) return
        val normalized = ((hour % 24.0) + 24.0) % 24.0
        val timeline = LocalDayTimeline(state.currentTime.toLocalDate(), state.currentTime.zone)
        val elapsed = timeline.wallClockHourToElapsedHour(normalized)
        val targetTime = timeline.elapsedHourToZonedDateTime(elapsed)
        timeRepository.travelTo(targetTime)
    }

    private fun buildState(
        time: ZonedDateTime,
        coords: Coordinates?,
        daily: DailyEphemerisBundle?,
        live: LiveUpdatesData?,
        effectiveConditions: AtmosphericConditions,
    ): PhotoUiState? {
        if (coords == null || daily == null || live == null) return null

        val moonMetrics = live.moon.metrics
        val seasonKey = MilkyWaySeasonCacheKey(
            year = time.year,
            zoneId = time.zone,
            latitude = coords.latitude,
            longitude = coords.longitude,
            altitude = coords.altitude,
            useHorizonDip = coords.useHorizonDip,
        )
        val seasonInfo = if (seasonKey == cachedSeasonKey && cachedSeason != null) {
            cachedSeason!!
        } else {
            MilkyWayEphemeris.calculateSeasonInfo(
                year = time.year,
                zoneId = time.zone,
                coordinates = coords,
            ).also {
                cachedSeasonKey = seasonKey
                cachedSeason = it
            }
        }

        // Bucket illumination to 5% steps so scrubbing within the day reuses the daily scan.
        // Key by daily's own date/zone/coordinates and identity so a stale DailyEphemerisBundle
        // during a date or location switch can never poison the cache for the new target.
        val illumBucket = (moonMetrics.illuminationPercent / 5.0).roundToInt()
        val dailyCoords = daily.coordinates
        val key = DailyPhotoAstronomyCacheKey(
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

        val baseAstronomy = if (key == cachedKey && cachedAstronomy != null) {
            cachedAstronomy!!
        } else {
            PhotoAstronomyEngine.calculateDaily(
                date = daily.date,
                zoneId = daily.zoneId,
                coordinates = dailyCoords,
                sunEvents = daily.sun.events,
                sunChartArrays = daily.sun.chartArrays,
                moonChartArrays = daily.moon.chartArrays,
                moonDistanceKm = moonMetrics.distanceKm,
                moonIlluminationPercent = moonMetrics.illuminationPercent,
                moonPhase = moonMetrics.phase,
            ).copy(milkyWaySeason = seasonInfo).also {
                cachedKey = key
                cachedAstronomy = it
            }
        }

        // Always evaluate Supermoon / Micromoon against live lunar distance & illumination
        val liveMoonExtreme = PhotoAstronomyEngine.evaluateMoonExtreme(
            distanceKm = moonMetrics.distanceKm,
            illuminationPercent = moonMetrics.illuminationPercent,
            phase = moonMetrics.phase,
        )
        val astronomy = baseAstronomy.copy(
            moonExtreme = liveMoonExtreme,
            milkyWaySeason = seasonInfo,
        )

        return PhotoUiState(
            currentTime = time,
            coordinates = coords,
            sun = SunUiData(
                live = live.sun,
                daily = daily.sun,
                phase = getSunPhase(live.sun.position.altitude, coords.sunApparentHorizonAlt).desc,
            ),
            moon = MoonUiData(
                live = live.moon,
                daily = daily.moon,
            ),
            astronomy = astronomy,
            atmosphericConditions = effectiveConditions,
        )
    }
}

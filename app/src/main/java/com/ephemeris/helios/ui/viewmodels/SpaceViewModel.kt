package com.ephemeris.helios.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ephemeris.helios.data.DailyEphemerisBundle
import com.ephemeris.helios.data.EphemerisRepository
import com.ephemeris.helios.data.LocationRepository
import com.ephemeris.helios.data.TimeRepository
import com.ephemeris.helios.ui.composables.cards.ChartArrays
import com.ephemeris.helios.utils.Charts
import com.ephemeris.helios.utils.calc.LiveUpdatesData
import com.ephemeris.helios.utils.calc.LocalDayTimeline
import com.ephemeris.helios.utils.calc.MilkyWayEphemeris
import com.ephemeris.helios.utils.calc.PlanetaryEphemeris
import com.ephemeris.helios.utils.datastore.AppSettings
import com.ephemeris.helios.utils.datastore.MeasurementUnitSystem
import com.ephemeris.helios.utils.datastore.ResolvedUnits
import com.ephemeris.helios.utils.datastore.SettingsDataStore
import com.ephemeris.helios.utils.location.Coordinates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.roundToInt

data class PlanetRowUi(
    val planet: PlanetaryEphemeris.Planet,
    val position: PlanetaryEphemeris.PlanetaryPosition,
    val events: PlanetaryEphemeris.PlanetaryDailyEvents,
) {
    val isAboveHorizon: Boolean get() = position.altitude > PlanetaryEphemeris.ALT_RISE_SET
}

data class SpaceDailyCurves(
    val planetCurves: Map<PlanetaryEphemeris.Planet, PlanetaryEphemeris.PlanetaryDailyCurve>,
    val milkyWayCurve: MilkyWayEphemeris.DailyCurve,
)

data class SpaceUiState(
    val currentTime: ZonedDateTime,
    val coordinates: Coordinates,
    val unitSystem: MeasurementUnitSystem,
    val customUnits: ResolvedUnits,
    val milkyWayArch: MilkyWayEphemeris.ArchGeometry,
    val milkyWayVisibility: MilkyWayEphemeris.DailyVisibility,
    val milkyWaySeason: MilkyWayEphemeris.SeasonInfo,
    val planets: List<PlanetRowUi>,
    val dailyCurves: SpaceDailyCurves,
    val moonIlluminationPercent: Double,
    val sunAltitudeDeg: Double,
)

private data class SpaceDailyCacheKey(
    val date: LocalDate,
    val zoneId: ZoneId,
    val latitude: Double,
    val longitude: Double,
    val altitude: Double,
    val useHorizonDip: Boolean,
    val useInstantaneousSemidiameter: Boolean,
    val dailyIdentity: Int,
    val moonIllumBucket: Int,
)

private data class SpaceSeasonCacheKey(
    val year: Int,
    val zoneId: ZoneId,
    val latitude: Double,
    val longitude: Double,
    val altitude: Double,
    val useHorizonDip: Boolean,
)

private data class SpaceDailyBundle(
    val milkyWayVisibility: MilkyWayEphemeris.DailyVisibility,
    val planetEvents: Map<PlanetaryEphemeris.Planet, PlanetaryEphemeris.PlanetaryDailyEvents>,
    val dailyCurves: SpaceDailyCurves,
)

class SpaceViewModel(
    locationRepository: LocationRepository,
    private val timeRepository: TimeRepository,
    ephemerisRepository: EphemerisRepository,
    settingsDataStore: SettingsDataStore,
) : ViewModel() {

    @Volatile private var cachedDailyKey: SpaceDailyCacheKey? = null
    @Volatile private var cachedDailyBundle: SpaceDailyBundle? = null
    @Volatile private var cachedSeasonKey: SpaceSeasonCacheKey? = null
    @Volatile private var cachedSeasonInfo: MilkyWayEphemeris.SeasonInfo? = null

    val uiState: StateFlow<SpaceUiState?> = combine(
        timeRepository.currentTime,
        locationRepository.coordinates,
        ephemerisRepository.dailyData,
        ephemerisRepository.liveUpdates,
        settingsDataStore.settingsFlow,
    ) { time, coords, daily, live, settings ->
        buildState(time, coords, daily, live, settings)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null,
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
        settings: AppSettings,
    ): SpaceUiState? {
        if (coords == null || daily == null || live == null) return null

        val date = time.toLocalDate()
        val zoneId = time.zone
        val moonIllum = live.moon.metrics.illuminationPercent
        val illumBucket = (moonIllum / 5.0).roundToInt()

        val seasonKey = SpaceSeasonCacheKey(
            year = time.year,
            zoneId = zoneId,
            latitude = coords.latitude,
            longitude = coords.longitude,
            altitude = coords.altitude,
            useHorizonDip = coords.useHorizonDip,
        )
        val seasonInfo = if (seasonKey == cachedSeasonKey && cachedSeasonInfo != null) {
            cachedSeasonInfo!!
        } else {
            MilkyWayEphemeris.calculateSeasonInfo(
                year = time.year,
                zoneId = zoneId,
                coordinates = coords,
            ).also {
                cachedSeasonKey = seasonKey
                cachedSeasonInfo = it
            }
        }

        val dailyDate = daily.date
        val dailyZone = daily.zoneId
        val dailyCoords = daily.coordinates
        val dailyKey = SpaceDailyCacheKey(
            date = dailyDate,
            zoneId = dailyZone,
            latitude = dailyCoords.latitude,
            longitude = dailyCoords.longitude,
            altitude = dailyCoords.altitude,
            useHorizonDip = dailyCoords.useHorizonDip,
            useInstantaneousSemidiameter = dailyCoords.useInstantaneousSemidiameter,
            dailyIdentity = System.identityHashCode(daily),
            moonIllumBucket = illumBucket,
        )
        val dailyBundle = if (dailyKey == cachedDailyKey && cachedDailyBundle != null) {
            cachedDailyBundle!!
        } else {
            val sunAltSampler = buildHourSampler(
                daily.sun.chartArrays,
                Charts.Sun.Daily.Elevation,
            )
            val moonAltSampler = buildHourSampler(
                daily.moon.chartArrays,
                Charts.Moon.Daily.Elevation,
            )
            val moonAzSampler = buildAzimuthSampler(
                daily.moon.chartArrays,
                Charts.Moon.Daily.Trajectory,
            )
            val visibility = MilkyWayEphemeris.calculateDailyVisibility(
                date = dailyDate,
                zoneId = dailyZone,
                coordinates = dailyCoords,
                moonIlluminationPercent = moonIllum,
                sunAltitudeAtWallHour = sunAltSampler,
                moonAltitudeAtWallHour = moonAltSampler,
                moonAzimuthAtWallHour = moonAzSampler,
            )
            val eventsMap = PlanetaryEphemeris.Planet.entries.associateWith { planet ->
                PlanetaryEphemeris.calculateDailyEvents(
                    planet = planet,
                    date = dailyDate,
                    zoneId = dailyZone,
                    coordinates = dailyCoords,
                )
            }
            val planetCurves = PlanetaryEphemeris.Planet.entries.associateWith { planet ->
                PlanetaryEphemeris.calculateDailyCurve(
                    planet = planet,
                    date = dailyDate,
                    zoneId = dailyZone,
                    coordinates = dailyCoords,
                    stepMinutes = 10.0,
                )
            }
            val milkyWayCurve = MilkyWayEphemeris.calculateDailyCurve(
                date = dailyDate,
                zoneId = dailyZone,
                coordinates = dailyCoords,
                stepMinutes = 10.0,
                sunAltitudeAtWallHour = sunAltSampler,
            )
            SpaceDailyBundle(
                milkyWayVisibility = visibility,
                planetEvents = eventsMap,
                dailyCurves = SpaceDailyCurves(
                    planetCurves = planetCurves,
                    milkyWayCurve = milkyWayCurve,
                ),
            ).also {
                cachedDailyKey = dailyKey
                cachedDailyBundle = it
            }
        }

        val arch = MilkyWayEphemeris.calculateArchGeometry(
            zonedDateTime = time,
            coordinates = coords,
            bandStepDeg = 4.0,
        )

        val planets = PlanetaryEphemeris.Planet.entries.map { planet ->
            val pos = PlanetaryEphemeris.calculatePosition(planet, time, coords)
            val ev = dailyBundle.planetEvents[planet]
                ?: PlanetaryEphemeris.calculateDailyEvents(planet, date, zoneId, coords)
            PlanetRowUi(planet = planet, position = pos, events = ev)
        }

        return SpaceUiState(
            currentTime = time,
            coordinates = coords,
            unitSystem = settings.unitSystem,
            customUnits = settings.customUnits,
            milkyWayArch = arch,
            milkyWayVisibility = dailyBundle.milkyWayVisibility,
            milkyWaySeason = seasonInfo,
            planets = planets,
            dailyCurves = dailyBundle.dailyCurves,
            moonIlluminationPercent = moonIllum,
            sunAltitudeDeg = live.sun.position.altitude,
        )
    }

    private fun buildHourSampler(
        chartArrays: ChartArrays,
        key: Charts,
    ): ((Double) -> Double)? {
        val xs = chartArrays.timeXValues
        val ys = chartArrays.yDataSets[key] ?: return null
        if (xs.isEmpty() || ys.size != xs.size) return null
        return { hour -> sampleLinear(xs, ys, hour, isCircular = false) }
    }

    private fun buildAzimuthSampler(
        chartArrays: ChartArrays,
        key: Charts,
    ): ((Double) -> Double)? {
        val xs = chartArrays.timeXValues
        val ys = chartArrays.xDataSets[key] ?: return null
        if (xs.isEmpty() || ys.size != xs.size) return null
        return { hour -> sampleLinear(xs, ys, hour, isCircular = true) }
    }

    private fun sampleLinear(
        xs: FloatArray,
        ys: FloatArray,
        hour: Double,
        isCircular: Boolean,
    ): Double {
        val target = hour.toFloat().coerceIn(xs.first(), xs.last())
        var lo = 0
        var hi = xs.lastIndex
        while (lo + 1 < hi) {
            val mid = (lo + hi) ushr 1
            if (xs[mid] <= target) lo = mid else hi = mid
        }
        val dx = xs[hi] - xs[lo]
        val frac = if (abs(dx) < 1e-6f) 0.0 else ((target - xs[lo]) / dx).toDouble().coerceIn(0.0, 1.0)
        val y0 = ys[lo].toDouble()
        val y1 = ys[hi].toDouble()
        if (!isCircular) return y0 + (y1 - y0) * frac
        var diff = y1 - y0
        if (diff > 180.0) diff -= 360.0
        if (diff < -180.0) diff += 360.0
        return ((y0 + diff * frac) % 360.0 + 360.0) % 360.0
    }
}

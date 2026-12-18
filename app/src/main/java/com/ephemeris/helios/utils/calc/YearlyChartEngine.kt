package com.ephemeris.helios.utils.calc

import com.ephemeris.helios.utils.datastore.ColorTempMode
import com.ephemeris.helios.utils.datastore.IlluminanceMode
import com.ephemeris.helios.utils.datastore.IrradianceMode
import com.ephemeris.helios.utils.datastore.MoonColorTempMode
import com.ephemeris.helios.utils.datastore.MoonIlluminanceMode
import com.ephemeris.helios.utils.datastore.ResolvedUnits
import com.ephemeris.helios.utils.location.Coordinates
import com.ephemeris.helios.utils.location.estimateHistoricalOzone
import com.ephemeris.helios.utils.location.estimateRegionalAod550
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.*

/** Timeframe selector for main Elevation / Trajectory charts. */
enum class ChartTimeframe(val shortLabel: String, val label: String) {
    DAILY("D", "Day"),
    MONTHLY("M", "Month"),
    YEARLY("Y", "Year");

    fun next(): ChartTimeframe = when (this) {
        DAILY -> MONTHLY
        MONTHLY -> YEARLY
        YEARLY -> DAILY
    }
}

/** Timeframe selector for Lunar Illumination detail chart. */
enum class IlluminationTimeframe(val shortLabel: String, val label: String) {
    DAILY("D", "Day"),
    WEEKLY("W", "Week"),
    MONTHLY("M", "Month"),
    YEARLY("Y", "Year");

    fun next(): IlluminationTimeframe = when (this) {
        DAILY -> WEEKLY
        WEEKLY -> MONTHLY
        MONTHLY -> YEARLY
        YEARLY -> DAILY
    }
}

/** Generic 1D series for Daily / Weekly / Monthly / Yearly metric charts. */
data class MetricSeries(
    val xValues: FloatArray,
    val yValues: FloatArray,
    val minX: Float,
    val maxX: Float,
    val currentX: Float,
    val currentY: Float,
    val xTicks: List<Pair<Float, String>>,
    val unit: String,
    val minValue: Float = yValues.filter { it.isFinite() }.minOrNull() ?: 0f,
    val maxValue: Float = yValues.filter { it.isFinite() }.maxOrNull() ?: 1f,
)

/** Paired UVI and mW/m² series computed in a single pass for instantaneous unit toggling. */
data class UvDualSeries(
    val uviSeries: MetricSeries,
    val mwSeries: MetricSeries,
)

/** Trajectory curve (Azimuth 0..360° vs Altitude -90..90°). */
data class TrajectoryCurve(
    val label: String,
    val azimuths: FloatArray,
    val altitudes: FloatArray,
)

/** Yearly or Monthly Trajectory overlay bundle (extremes + equinox/equator + today). */
data class PeriodTrajectoryData(
    val highExtreme: TrajectoryCurve,
    val lowExtreme: TrajectoryCurve,
    val middleCurve: TrajectoryCurve?,
    val todayCurve: TrajectoryCurve,
    val shiftToNorthCenter: Boolean,
    val horizonAltDeg: Float,
    val latitudeDeg: Float,
    val minDeclinationDeg: Float,
    val maxDeclinationDeg: Float,
)

/** Yearly Sun Rise/Set, TimeMachine Photo-Light heatmap, and Stacked Daylight/Twilight data. */
data class YearlySunRiseSetData(
    val year: Int,
    val dayCount: Int,
    val currentDayIndex: Int,
    /** Sunrise hour (0..24) or NaN if polar day/night. */
    val sunriseHours: FloatArray,
    /** Sunset hour (0..24) or NaN if polar day/night. */
    val sunsetHours: FloatArray,
    /** True if the Sun remains above the horizon all day. */
    val isPolarDay: BooleanArray,
    /** Stacked daily duration components (each sums with others to 24.0h). */
    val daylightHours: FloatArray,
    val civilHours: FloatArray,
    val nauticalHours: FloatArray,
    val astroHours: FloatArray,
    val nightHours: FloatArray,
    /** Vertical samples per day for the photo-light heatmap (00:00..24:00). */
    val photoRows: Int,
    /** Flattened [day * photoRows + row] solar altitudes in degrees for SolarColorMap rendering. */
    val photoAltitudeGrid: FloatArray,
    val horizonAltDeg: Float,
)

/** Yearly Moon Rise/Set and daily uptime data. */
data class YearlyMoonRiseSetData(
    val year: Int,
    val dayCount: Int,
    val currentDayIndex: Int,
    val moonriseHours: FloatArray,
    val moonsetHours: FloatArray,
    val uptimeHours: FloatArray,
    val isUpAllDay: BooleanArray,
    /** Vertical samples per day for the Moon altitude heatmap (00:00..24:00 inclusive). */
    val altitudeRows: Int,
    /** Flattened [day * altitudeRows + row] apparent lunar altitudes in degrees. */
    val altitudeGrid: FloatArray,
    val horizonAltDeg: Float,
)

/** Daily angular velocity bundle: °/min curve, 24-hour °/h histogram, and Δv/min 2nd derivative. */
data class DailyVelocityData(
    val hours: FloatArray,
    val degPerMin: FloatArray,
    val hourlyDeltaBars: FloatArray, // size 24: net elevation change (deg) in each hour [h, h+1]
    val accelDegPerMin2: FloatArray, // 2nd derivative: Δ(°/min) per minute
    val currentHour: Float,
    val currentDegPerMin: Float,
    val currentAccelDegPerMin2: Float,
)

/** Yearly Equation of Time curve with zero-crossing day indices & extrema. */
data class YearlyEotData(
    val year: Int,
    val dayCount: Int,
    val currentDayIndex: Int,
    val eotMinutes: FloatArray,
    val currentEotMinutes: Float,
    val zeroCrossingDays: List<Float>,
    val maxFastMinutes: Float,
    val maxSlowMinutes: Float,
)

/** Orbital snapshot for realistic top-down Keplerian ellipse visualization. */
data class OrbitSnapshot(
    val isLunar: Boolean,
    val eccentricity: Double,
    val trueAnomalyDeg: Double, // 0° = perihelion/perigee, 180° = aphelion/apogee
    val currentDistanceKm: Double,
    val minDistanceKm: Double,
    val maxDistanceKm: Double,
    val meanDistanceKm: Double,
    val nearLabel: String, // "Perihelion" / "Perigee"
    val farLabel: String,  // "Aphelion" / "Apogee"
    val nearDateLabel: String,
    val farDateLabel: String,
    val centerBodyLabel: String, // "Sun" / "Earth"
    val orbitingBodyLabel: String, // "Earth" / "Moon"
)

/** Lunar phase event marker along an Illumination D/W/M/Y series. */
data class IlluminationPhaseMarker(
    val x: Float,
    val y: Float,
    val label: String,
    val phase: MoonMetrics.LunarPhase,
)

data class LunarIlluminationData(
    val series: MetricSeries,
    val markers: List<IlluminationPhaseMarker>,
)

/** Interactive Solar Panel yield simulation result. */
data class SolarPanelConfig(
    val tiltDeg: Float = 30f,
    val azimuthDeg: Float = 180f, // 180° = South, 0° = North
    val panelPowerW: Float = 400f,
    val panelCount: Int = 8,
    val totalAreaM2: Float = 16f,
    val useAreaMode: Boolean = false,
    val efficiencyPercent: Float = 85f, // System perf ratio in Panel mode, or module+sys % in Area mode
)

data class SolarPanelYieldResult(
    val livePoaWm2: Double,
    val liveOutputW: Double,
    val todayPoaKwhPerM2: Double,
    val todayYieldKwh: Double,
    val estimatedAnnualKwh: Double,
    val optimalTiltDeg: Double,
    val dailyHours: FloatArray,
    val dailyOutputW: FloatArray,
)

/**
 * Pure-Kotlin astronomical engine for Monthly & Yearly top charts and clickable metric detail views.
 */
object YearlyChartEngine {

    const val KM_PER_AU = 149_597_870.7
    const val KM_PER_LD = 384_400.0
    private const val EARTH_RADIUS_KM = 6378.14
    private const val MONTH_LABELS = "JFMAMJJASOND"
    private val MONTH_NAMES = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    // =========================================================================
    // 1. TOP CHARTS: MONTHLY & YEARLY ELEVATION + TRAJECTORY
    // =========================================================================

    fun computePeriodSunElevation(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        timeframe: ChartTimeframe,
    ): MetricSeries {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val lat = coordinates.latitude
        val lon = coordinates.longitude

        return when (timeframe) {
            ChartTimeframe.MONTHLY -> {
                val monthLen = date.lengthOfMonth()
                val firstDay = date.withDayOfMonth(1)
                val x = FloatArray(monthLen) { (it + 1).toFloat() }
                val y = FloatArray(monthLen)
                for (i in 0 until monthLen) {
                    val d = firstDay.plusDays(i.toLong())
                    val tz = d.atTime(12, 0).atZone(zone).offset.totalSeconds / 3600.0
                    val noonHour = approximateSolarNoonHour(d, lon, tz)
                    val pos = SolarEphemeris.getPositionAtHour(d, noonHour, lat, lon, tz)
                    y[i] = pos.altitude.toFloat()
                }
                val curIdx = (date.dayOfMonth - 1).coerceIn(0, monthLen - 1)
                val ticks = buildMonthDayTicks(monthLen)
                MetricSeries(
                    xValues = x,
                    yValues = y,
                    minX = 1f,
                    maxX = monthLen.toFloat(),
                    currentX = date.dayOfMonth.toFloat(),
                    currentY = y[curIdx],
                    xTicks = ticks,
                    unit = "°",
                )
            }

            else -> {
                val year = date.year
                val jan1 = LocalDate.of(year, 1, 1)
                val dayCount = jan1.lengthOfYear()
                val x = FloatArray(dayCount) { it.toFloat() }
                val y = FloatArray(dayCount)
                for (i in 0 until dayCount) {
                    val d = jan1.plusDays(i.toLong())
                    val tz = d.atTime(12, 0).atZone(zone).offset.totalSeconds / 3600.0
                    val noonHour = approximateSolarNoonHour(d, lon, tz)
                    val pos = SolarEphemeris.getPositionAtHour(d, noonHour, lat, lon, tz)
                    y[i] = pos.altitude.toFloat()
                }
                val curIdx = (date.dayOfYear - 1).coerceIn(0, dayCount - 1)
                MetricSeries(
                    xValues = x,
                    yValues = y,
                    minX = 0f,
                    maxX = (dayCount - 1).toFloat(),
                    currentX = curIdx.toFloat(),
                    currentY = y[curIdx],
                    xTicks = buildYearMonthTicks(year),
                    unit = "°",
                )
            }
        }
    }

    fun computePeriodMoonElevation(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        timeframe: ChartTimeframe,
    ): MetricSeries {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone

        return when (timeframe) {
            ChartTimeframe.MONTHLY -> {
                val monthLen = date.lengthOfMonth()
                val firstDay = date.withDayOfMonth(1)
                val x = FloatArray(monthLen) { (it + 1).toFloat() }
                val y = FloatArray(monthLen)
                for (i in 0 until monthLen) {
                    val d = firstDay.plusDays(i.toLong())
                    y[i] = computeLunarDayPeakAltitude(d, zone, coordinates).toFloat()
                }
                val curIdx = (date.dayOfMonth - 1).coerceIn(0, monthLen - 1)
                MetricSeries(
                    xValues = x,
                    yValues = y,
                    minX = 1f,
                    maxX = monthLen.toFloat(),
                    currentX = date.dayOfMonth.toFloat(),
                    currentY = y[curIdx],
                    xTicks = buildMonthDayTicks(monthLen),
                    unit = "°",
                )
            }

            else -> {
                val year = date.year
                val jan1 = LocalDate.of(year, 1, 1)
                val dayCount = jan1.lengthOfYear()
                val x = FloatArray(dayCount) { it.toFloat() }
                val y = FloatArray(dayCount)
                for (i in 0 until dayCount) {
                    val d = jan1.plusDays(i.toLong())
                    y[i] = approximateLunarMaxAltitudeDeg(d, zone, coordinates).toFloat()
                }
                val curIdx = (date.dayOfYear - 1).coerceIn(0, dayCount - 1)
                MetricSeries(
                    xValues = x,
                    yValues = y,
                    minX = 0f,
                    maxX = (dayCount - 1).toFloat(),
                    currentX = curIdx.toFloat(),
                    currentY = y[curIdx],
                    xTicks = buildYearMonthTicks(year),
                    unit = "°",
                )
            }
        }
    }

    fun computePeriodSunTrajectory(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        timeframe: ChartTimeframe,
    ): PeriodTrajectoryData {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val year = date.year

        val todayCurve = sampleSunTrajectory(date, zone, coordinates, "Today")
        return when (timeframe) {
            ChartTimeframe.MONTHLY -> {
                val monthLen = date.lengthOfMonth()
                val firstDay = date.withDayOfMonth(1)
                var maxDec = -90.0
                var minDec = 90.0
                var maxDecDate = firstDay
                var minDecDate = firstDay
                var minAbsDec = 90.0
                var eqDate = firstDay.plusDays((monthLen / 2).toLong())

                // Sample start/noon/end across every day so months containing a solstice or equinox
                // capture the true declination bounds and extreme curves accurately.
                for (i in 0..monthLen) {
                    val d = firstDay.plusDays(i.toLong())
                    val sampleDay = if (i == monthLen) firstDay.plusDays((monthLen - 1).toLong()) else d
                    val epoch0 = d.atStartOfDay(zone).toInstant().toEpochMilli()
                    val dec0 = Math.toDegrees(SolarEphemeris.calculateSolarDeclinationRad(epoch0))
                    if (dec0 > maxDec) {
                        maxDec = dec0
                        maxDecDate = sampleDay
                    }
                    if (dec0 < minDec) {
                        minDec = dec0
                        minDecDate = sampleDay
                    }
                    if (i < monthLen) {
                        val epoch12 = d.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
                        val dec12 = Math.toDegrees(SolarEphemeris.calculateSolarDeclinationRad(epoch12))
                        if (dec12 > maxDec) {
                            maxDec = dec12
                            maxDecDate = d
                        }
                        if (dec12 < minDec) {
                            minDec = dec12
                            minDecDate = d
                        }
                        if (abs(dec12) < minAbsDec) {
                            minAbsDec = abs(dec12)
                            eqDate = d
                        }
                    }
                }

                val midDay = if (minDec <= 0.0 && maxDec >= 0.0) eqDate else firstDay.plusDays((monthLen / 2).toLong())
                val monthName = MONTH_NAMES[date.monthValue - 1]
                val cMax = sampleSunTrajectory(maxDecDate, zone, coordinates, "$monthName ${maxDecDate.dayOfMonth}")
                val cMin = sampleSunTrajectory(minDecDate, zone, coordinates, "$monthName ${minDecDate.dayOfMonth}")
                val cMid = sampleSunTrajectory(midDay, zone, coordinates, "$monthName ${midDay.dayOfMonth}")
                val peakMax = cMax.altitudes.maxOrNull() ?: 0f
                val peakMin = cMin.altitudes.maxOrNull() ?: 0f
                val (high, low) = if (peakMax >= peakMin) cMax to cMin else cMin to cMax
                val peakIdx = todayCurve.altitudes.indices.maxByOrNull { todayCurve.altitudes[it] } ?: 0
                val shiftNorth = todayCurve.azimuths[peakIdx] !in 90f..270f
                PeriodTrajectoryData(
                    highExtreme = high,
                    lowExtreme = low,
                    middleCurve = cMid,
                    todayCurve = todayCurve,
                    shiftToNorthCenter = shiftNorth,
                    horizonAltDeg = coordinates.sunApparentHorizonAlt.toFloat(),
                    latitudeDeg = coordinates.latitude.toFloat(),
                    minDeclinationDeg = minDec.toFloat(),
                    maxDeclinationDeg = maxDec.toFloat(),
                )
            }

            else -> {
                val junZdt = SeasonalEphemeris.getJuneSolstice(year, zone)
                val decZdt = SeasonalEphemeris.getDecemberSolstice(year, zone)
                val eqDate = SeasonalEphemeris.getMarchEquinox(year, zone).toLocalDate()
                val junDate = junZdt.toLocalDate()
                val decDate = decZdt.toLocalDate()

                val junCurve = sampleSunTrajectory(junDate, zone, coordinates, "Jun Solstice")
                val decCurve = sampleSunTrajectory(decDate, zone, coordinates, "Dec Solstice")
                val eqCurve = sampleSunTrajectory(eqDate, zone, coordinates, "Equinox")

                val junPeak = junCurve.altitudes.maxOrNull() ?: 0f
                val decPeak = decCurve.altitudes.maxOrNull() ?: 0f
                val (high, low) = if (junPeak >= decPeak) junCurve to decCurve else decCurve to junCurve

                val peakIdx = eqCurve.altitudes.indices.maxByOrNull { eqCurve.altitudes[it] } ?: 0
                val shiftNorth = if (abs(coordinates.latitude) < 0.5) {
                    false
                } else {
                    eqCurve.azimuths[peakIdx] !in 90f..270f
                }

                val maxDec = Math.toDegrees(SolarEphemeris.calculateSolarDeclinationRad(junZdt.toInstant().toEpochMilli()))
                val minDec = Math.toDegrees(SolarEphemeris.calculateSolarDeclinationRad(decZdt.toInstant().toEpochMilli()))

                PeriodTrajectoryData(
                    highExtreme = high,
                    lowExtreme = low,
                    middleCurve = eqCurve,
                    todayCurve = todayCurve,
                    shiftToNorthCenter = shiftNorth,
                    horizonAltDeg = coordinates.sunApparentHorizonAlt.toFloat(),
                    latitudeDeg = coordinates.latitude.toFloat(),
                    minDeclinationDeg = min(minDec, maxDec).toFloat(),
                    maxDeclinationDeg = max(minDec, maxDec).toFloat(),
                )
            }
        }
    }

    fun computePeriodMoonTrajectory(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        timeframe: ChartTimeframe,
    ): PeriodTrajectoryData {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone

        val todayCurve = sampleMoonTrajectory(date, zone, coordinates, "Today")
        val searchDays = if (timeframe == ChartTimeframe.MONTHLY) date.lengthOfMonth() else date.lengthOfYear()
        val startDate = if (timeframe == ChartTimeframe.MONTHLY) date.withDayOfMonth(1) else LocalDate.of(date.year, 1, 1)

        var maxDecDate = startDate
        var minDecDate = startDate
        var eqDate = startDate
        var maxDec = -90.0
        var minDec = 90.0
        var minAbsDec = 90.0

        for (dIdx in 0 until searchDays) {
            val d = startDate.plusDays(dIdx.toLong())
            val zdt = d.atTime(12, 0).atZone(zone)
            val dec = LunarEphemeris.calculateDeclinationDeg(zdt)
            if (dec > maxDec) {
                maxDec = dec
                maxDecDate = d
            }
            if (dec < minDec) {
                minDec = dec
                minDecDate = d
            }
            if (abs(dec) < minAbsDec) {
                minAbsDec = abs(dec)
                eqDate = d
            }
        }

        val northCurve = sampleMoonTrajectory(maxDecDate, zone, coordinates, "North Lunistice")
        val southCurve = sampleMoonTrajectory(minDecDate, zone, coordinates, "South Lunistice")
        val eqCurve = sampleMoonTrajectory(eqDate, zone, coordinates, "Equatorial")

        val northPeak = northCurve.altitudes.maxOrNull() ?: 0f
        val southPeak = southCurve.altitudes.maxOrNull() ?: 0f
        val (high, low) = if (northPeak >= southPeak) northCurve to southCurve else southCurve to northCurve
        val peakIdx = eqCurve.altitudes.indices.maxByOrNull { eqCurve.altitudes[it] } ?: 0
        val shiftNorth = eqCurve.azimuths[peakIdx] !in 90f..270f

        // Derive effective topocentric declination bounds directly from the topocentric lunar curves
        // so lunar parallax is matched seamlessly across every latitude (equator, tropics, mid-latitudes).
        val latRad = Math.toRadians(coordinates.latitude)
        val sinLat = sin(latRad)
        val cosLat = cos(latRad)
        var effMinDec = Double.POSITIVE_INFINITY
        var effMaxDec = Double.NEGATIVE_INFINITY
        fun accumulateEffectiveDec(curve: TrajectoryCurve) {
            for (i in curve.azimuths.indices) {
                val altRad = Math.toRadians(curve.altitudes[i].toDouble())
                val azRad = Math.toRadians(curve.azimuths[i].toDouble())
                val sinDec = (sinLat * sin(altRad) + cosLat * cos(altRad) * cos(azRad)).coerceIn(-1.0, 1.0)
                val decDeg = Math.toDegrees(asin(sinDec))
                if (decDeg < effMinDec) effMinDec = decDeg
                if (decDeg > effMaxDec) effMaxDec = decDeg
            }
        }
        accumulateEffectiveDec(northCurve)
        accumulateEffectiveDec(southCurve)
        accumulateEffectiveDec(todayCurve)
        if (!effMinDec.isFinite() || !effMaxDec.isFinite()) {
            effMinDec = minDec
            effMaxDec = maxDec
        }

        return PeriodTrajectoryData(
            highExtreme = high,
            lowExtreme = low,
            middleCurve = eqCurve,
            todayCurve = todayCurve,
            shiftToNorthCenter = shiftNorth,
            horizonAltDeg = coordinates.moonApparentHorizonAlt.toFloat(),
            latitudeDeg = coordinates.latitude.toFloat(),
            minDeclinationDeg = effMinDec.toFloat(),
            maxDeclinationDeg = effMaxDec.toFloat(),
        )
    }

    data class PeriodSpaceElevationData(
        val planetSeries: Map<PlanetaryEphemeris.Planet, MetricSeries>,
        val milkyWayPeakSeries: MetricSeries,
        val milkyWayDarkSkyFraction: FloatArray,
    )

    data class PeriodSpaceTrajectoryData(
        val planetTrajectories: Map<PlanetaryEphemeris.Planet, PeriodTrajectoryData>,
        val eclipticMinDecDeg: Float,
        val eclipticMaxDecDeg: Float,
        val shiftToNorthCenter: Boolean,
    )

    /**
     * Computes Monthly or Yearly daily peak (meridian culmination) elevations for all 5 visible
     * planets plus the Milky Way Galactic Center (with a per-day dark-sky visibility weight so
     * the Milky Way background nebula glows strongest during dark-sky core season).
     */
    fun computePeriodSpaceElevations(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        timeframe: ChartTimeframe,
    ): PeriodSpaceElevationData {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val lat = coordinates.latitude

        val isMonthly = timeframe == ChartTimeframe.MONTHLY
        val dayCount = if (isMonthly) date.lengthOfMonth() else date.lengthOfYear()
        val startDate = if (isMonthly) date.withDayOfMonth(1) else LocalDate.of(date.year, 1, 1)
        val x = FloatArray(dayCount) { i -> if (isMonthly) (i + 1).toFloat() else i.toFloat() }
        val minX = if (isMonthly) 1f else 0f
        val maxX = if (isMonthly) dayCount.toFloat() else (dayCount - 1).toFloat()
        val curIdx = (if (isMonthly) date.dayOfMonth - 1 else date.dayOfYear - 1).coerceIn(0, dayCount - 1)
        val curX = x[curIdx]
        val ticks = if (isMonthly) buildMonthDayTicks(dayCount) else buildYearMonthTicks(date.year)

        // Planets move slowly in declination (< 0.5°/day), so step=2 for Yearly gives < 0.01° error
        val step = if (isMonthly) 1 else 2

        val planetMap = LinkedHashMap<PlanetaryEphemeris.Planet, MetricSeries>(PlanetaryEphemeris.Planet.entries.size)
        for (planet in PlanetaryEphemeris.Planet.entries) {
            val y = FloatArray(dayCount) { Float.NaN }
            var i = 0
            while (i < dayCount) {
                val d = startDate.plusDays(i.toLong())
                val dec = PlanetaryEphemeris.calculateDeclinationDeg(planet, d, zone)
                y[i] = (90.0 - abs(lat - dec)).coerceIn(-90.0, 90.0).toFloat()
                i += step
            }
            if (y[dayCount - 1].isNaN()) {
                val dLast = startDate.plusDays((dayCount - 1).toLong())
                val dec = PlanetaryEphemeris.calculateDeclinationDeg(planet, dLast, zone)
                y[dayCount - 1] = (90.0 - abs(lat - dec)).coerceIn(-90.0, 90.0).toFloat()
            }
            if (step > 1) {
                for (k in 0 until dayCount) {
                    if (y[k].isNaN()) {
                        val prev = k - 1
                        val next = (k + 1).coerceAtMost(dayCount - 1)
                        y[k] = 0.5f * (y[prev] + y[next])
                    }
                }
            }
            planetMap[planet] = MetricSeries(
                xValues = x,
                yValues = y,
                minX = minX,
                maxX = maxX,
                currentX = curX,
                currentY = y[curIdx],
                xTicks = ticks,
                unit = "°",
            )
        }

        // Milky Way Galactic Center (Sgr A*): culmination altitude is ~constant (90 - |lat - (-29.01°)|),
        // while its dark-sky prominence peaks near opposition to the Sun (~June 21, RA ≈ 17h45m vs Sun RA ≈ 6h).
        val coreCulmAlt = (90.0 - abs(lat - MilkyWayEphemeris.GALACTIC_CENTER_DEC_J2000_DEG))
            .coerceIn(-90.0, 90.0).toFloat()
        val mwY = FloatArray(dayCount) { coreCulmAlt }
        val darkWeight = FloatArray(dayCount)
        for (k in 0 until dayCount) {
            val d = startDate.plusDays(k.toLong())
            // Sun longitude ≈ 90° around June 21 when Sgr A* (RA 266.4°) culminates at local midnight.
            val doyFrac = (d.dayOfYear - 172.0) / 365.25
            // Cosine alignment with midnight culmination (1.0 in Jun, 0.0 in Dec)
            val nightAlignment = (0.5 + 0.5 * cos(2.0 * PI * doyFrac)).coerceIn(0.0, 1.0)
            // Keep subtle presence even off-season, boosted strongly during prime Milky Way season
            darkWeight[k] = (0.22 + 0.78 * nightAlignment).toFloat()
        }

        val mwSeries = MetricSeries(
            xValues = x,
            yValues = mwY,
            minX = minX,
            maxX = maxX,
            currentX = curX,
            currentY = coreCulmAlt,
            xTicks = ticks,
            unit = "°",
        )

        return PeriodSpaceElevationData(
            planetSeries = planetMap,
            milkyWayPeakSeries = mwSeries,
            milkyWayDarkSkyFraction = darkWeight,
        )
    }

    /**
     * Computes Monthly or Yearly Trajectory bundles for all 5 visible planets, matching
     * [computePeriodSunTrajectory] and [computePeriodMoonTrajectory].
     */
    fun computePeriodSpaceTrajectories(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        timeframe: ChartTimeframe,
    ): PeriodSpaceTrajectoryData {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val isMonthly = timeframe == ChartTimeframe.MONTHLY
        val searchDays = if (isMonthly) date.lengthOfMonth() else date.lengthOfYear()
        val startDate = if (isMonthly) date.withDayOfMonth(1) else LocalDate.of(date.year, 1, 1)
        val scanStep = if (isMonthly) 2 else 5

        val trajectories = LinkedHashMap<PlanetaryEphemeris.Planet, PeriodTrajectoryData>(PlanetaryEphemeris.Planet.entries.size)
        var globalMinDec = 90.0
        var globalMaxDec = -90.0
        val horizonAlt = (PlanetaryEphemeris.ALT_RISE_SET - coordinates.horizonDipDeg).toFloat()

        for (planet in PlanetaryEphemeris.Planet.entries) {
            val todayCurve = samplePlanetTrajectory(planet, date, zone, coordinates, "Today")
            var minDec = 90.0
            var maxDec = -90.0
            var minDecDate = date
            var maxDecDate = date

            var dIdx = 0
            while (dIdx < searchDays) {
                val d = startDate.plusDays(dIdx.toLong())
                val dec = PlanetaryEphemeris.calculateDeclinationDeg(planet, d, zone)
                if (dec < minDec) {
                    minDec = dec
                    minDecDate = d
                }
                if (dec > maxDec) {
                    maxDec = dec
                    maxDecDate = d
                }
                dIdx += scanStep
            }
            val lastDay = startDate.plusDays((searchDays - 1).toLong())
            val lastDec = PlanetaryEphemeris.calculateDeclinationDeg(planet, lastDay, zone)
            if (lastDec < minDec) {
                minDec = lastDec
                minDecDate = lastDay
            }
            if (lastDec > maxDec) {
                maxDec = lastDec
                maxDecDate = lastDay
            }

            if (minDec < globalMinDec) globalMinDec = minDec
            if (maxDec > globalMaxDec) globalMaxDec = maxDec

            val cMax = samplePlanetTrajectory(planet, maxDecDate, zone, coordinates, "${planet.displayName} High")
            val cMin = samplePlanetTrajectory(planet, minDecDate, zone, coordinates, "${planet.displayName} Low")
            val peakMax = cMax.altitudes.maxOrNull() ?: 0f
            val peakMin = cMin.altitudes.maxOrNull() ?: 0f
            val (high, low) = if (peakMax >= peakMin) cMax to cMin else cMin to cMax

            trajectories[planet] = PeriodTrajectoryData(
                highExtreme = high,
                lowExtreme = low,
                middleCurve = null,
                todayCurve = todayCurve,
                shiftToNorthCenter = coordinates.latitude < 0.0,
                horizonAltDeg = horizonAlt,
                latitudeDeg = coordinates.latitude.toFloat(),
                minDeclinationDeg = minDec.toFloat(),
                maxDeclinationDeg = maxDec.toFloat(),
            )
        }

        return PeriodSpaceTrajectoryData(
            planetTrajectories = trajectories,
            eclipticMinDecDeg = if (globalMinDec <= globalMaxDec) globalMinDec.toFloat() else -23.44f,
            eclipticMaxDecDeg = if (globalMinDec <= globalMaxDec) globalMaxDec.toFloat() else 23.44f,
            shiftToNorthCenter = coordinates.latitude < 0.0,
        )
    }

    private fun samplePlanetTrajectory(
        planet: PlanetaryEphemeris.Planet,
        date: LocalDate,
        zone: ZoneId,
        coordinates: Coordinates,
        label: String,
    ): TrajectoryCurve {
        val curve = PlanetaryEphemeris.calculateDailyCurve(
            planet = planet,
            date = date,
            zoneId = zone,
            coordinates = coordinates,
            stepMinutes = 20.0,
        )
        return TrajectoryCurve(
            label = label,
            azimuths = curve.azimuths,
            altitudes = curve.altitudes,
        )
    }

    // =========================================================================
    // 2. YEARLY RISE & SET (SUN & MOON)
    // =========================================================================

    /**
     * Exact analytical duration (in hours, `0f..24f`) that a body at declination `(sinDec, cosDec)`
     * spends above altitude [altDeg] for observer latitude `(sinLat, cosLat)`.
     */
    private fun hoursAboveAltitude(
        sinLat: Double,
        cosLat: Double,
        sinDec: Double,
        cosDec: Double,
        altDeg: Double,
    ): Float {
        val denom = cosLat * cosDec
        val sinAlt = sin(Math.toRadians(altDeg))
        if (abs(denom) < 1e-12) {
            return if (sinLat * sinDec >= sinAlt) 24f else 0f
        }
        val cosH = (sinAlt - sinLat * sinDec) / denom
        return when {
            cosH <= -1.0 -> 24f
            cosH >= 1.0 -> 0f
            else -> (24.0 / PI * acos(cosH)).toFloat()
        }
    }

    fun computeYearlySunRiseSet(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
    ): YearlySunRiseSetData {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val year = date.year
        val jan1 = LocalDate.of(year, 1, 1)
        val dayCount = jan1.lengthOfYear()
        val latRad = Math.toRadians(coordinates.latitude)
        val sinLat = sin(latRad)
        val cosLat = cos(latRad)
        val lon = coordinates.longitude
        val horizonAlt = coordinates.sunApparentHorizonAlt

        val sunriseHours = FloatArray(dayCount) { Float.NaN }
        val sunsetHours = FloatArray(dayCount) { Float.NaN }
        val isPolarDay = BooleanArray(dayCount)

        val daylightHours = FloatArray(dayCount)
        val civilHours = FloatArray(dayCount)
        val nauticalHours = FloatArray(dayCount)
        val astroHours = FloatArray(dayCount)
        val nightHours = FloatArray(dayCount)

        val photoIntervals = 144 // 10-minute spacing
        val photoRows = photoIntervals + 1 // 145 exact endpoint samples: 00:00..24:00 inclusive
        val dtHours = 24.0 / photoIntervals
        val photoGrid = FloatArray(dayCount * photoRows)

        for (dayIdx in 0 until dayCount) {
            val d = jan1.plusDays(dayIdx.toLong())
            val tzOffset = d.atTime(12, 0).atZone(zone).offset.totalSeconds / 3600.0
            val posNoon = SolarEphemeris.getPositionAtHour(d, 12.0, coordinates.latitude, lon, tzOffset)
            val decRad = Math.toRadians(posNoon.declination)
            val sinDec = sin(decRad)
            val cosDec = cos(decRad)
            val eot = posNoon.eotMinutes

            var prevAlt = Double.NaN
            var prevHour = 0.0
            var riseH = Float.NaN
            var setH = Float.NaN

            for (row in 0 until photoRows) {
                val hour = row * dtHours
                val tst = (hour * 60.0) + eot + (4.0 * lon) - (60.0 * tzOffset)
                var haDeg = (tst / 4.0) - 180.0
                while (haDeg < -180.0) haDeg += 360.0
                while (haDeg > 180.0) haDeg -= 360.0
                val sinAlt = (sinLat * sinDec + cosLat * cosDec * cos(Math.toRadians(haDeg))).coerceIn(-1.0, 1.0)
                val altDeg = Math.toDegrees(asin(sinAlt))

                photoGrid[dayIdx * photoRows + row] = altDeg.toFloat()

                if (row > 0) {
                    val prevDiff = prevAlt - horizonAlt
                    val curDiff = altDeg - horizonAlt
                    if (prevDiff < 0.0 && curDiff >= 0.0 && riseH.isNaN()) {
                        val frac = (-prevDiff / (curDiff - prevDiff)).coerceIn(0.0, 1.0)
                        riseH = (prevHour + frac * dtHours).toFloat()
                    } else if (prevDiff >= 0.0 && curDiff < 0.0 && setH.isNaN()) {
                        val frac = (prevDiff / (prevDiff - curDiff)).coerceIn(0.0, 1.0)
                        setH = (prevHour + frac * dtHours).toFloat()
                    }
                }
                prevAlt = altDeg
                prevHour = hour
            }

            sunriseHours[dayIdx] = riseH
            sunsetHours[dayIdx] = setH

            // Exact continuous analytical durations eliminate discrete sample-count stair-stepping
            val aboveDay = hoursAboveAltitude(sinLat, cosLat, sinDec, cosDec, horizonAlt)
            val aboveCivil = maxOf(
                aboveDay,
                hoursAboveAltitude(sinLat, cosLat, sinDec, cosDec, SolarEphemeris.ALT_CIVIL_TWILIGHT),
            )
            val aboveNaut = maxOf(
                aboveCivil,
                hoursAboveAltitude(sinLat, cosLat, sinDec, cosDec, SolarEphemeris.ALT_NAUTICAL_TWILIGHT),
            )
            val aboveAstro = maxOf(
                aboveNaut,
                hoursAboveAltitude(sinLat, cosLat, sinDec, cosDec, SolarEphemeris.ALT_ASTRONOMICAL_TWILIGHT),
            )

            isPolarDay[dayIdx] = aboveDay >= 23.999f
            daylightHours[dayIdx] = aboveDay
            civilHours[dayIdx] = (aboveCivil - aboveDay).coerceAtLeast(0f)
            nauticalHours[dayIdx] = (aboveNaut - aboveCivil).coerceAtLeast(0f)
            astroHours[dayIdx] = (aboveAstro - aboveNaut).coerceAtLeast(0f)
            nightHours[dayIdx] = (24f - aboveAstro).coerceAtLeast(0f)
        }

        return YearlySunRiseSetData(
            year = year,
            dayCount = dayCount,
            currentDayIndex = (date.dayOfYear - 1).coerceIn(0, dayCount - 1),
            sunriseHours = sunriseHours,
            sunsetHours = sunsetHours,
            isPolarDay = isPolarDay,
            daylightHours = daylightHours,
            civilHours = civilHours,
            nauticalHours = nauticalHours,
            astroHours = astroHours,
            nightHours = nightHours,
            photoRows = photoRows,
            photoAltitudeGrid = photoGrid,
            horizonAltDeg = horizonAlt.toFloat(),
        )
    }

    fun computeYearlyMoonRiseSet(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
    ): YearlyMoonRiseSetData {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val year = date.year
        val jan1 = LocalDate.of(year, 1, 1)
        val dayCount = jan1.lengthOfYear()
        val horizonAlt = coordinates.moonApparentHorizonAlt

        val riseHours = FloatArray(dayCount) { Float.NaN }
        val setHours = FloatArray(dayCount) { Float.NaN }
        val uptimeHours = FloatArray(dayCount)
        val isUpAllDay = BooleanArray(dayCount)

        val latRad = Math.toRadians(coordinates.latitude)
        val sinLat = sin(latRad)
        val cosLat = cos(latRad)
        val lon = coordinates.longitude
        val intervals = 96 // 15-minute intervals
        val altitudeRows = intervals + 1 // 97 exact endpoint samples: 00:00..24:00 inclusive
        val dtHours = 24.0 / intervals
        val altitudeGrid = FloatArray(dayCount * altitudeRows)

        for (dayIdx in 0 until dayCount) {
            val d = jan1.plusDays(dayIdx.toLong())
            val tzOffset = d.atTime(12, 0).atZone(zone).offset.totalSeconds / 3600.0
            val t0 = calculateJulianCentury(d, 0.0, tzOffset)
            val t24 = calculateJulianCentury(d, 24.0, tzOffset)
            val g0 = LunarEphemeris.calculateApparentGeocentric(t0)
            val g24 = LunarEphemeris.calculateApparentGeocentric(t24)

            val ra0 = g0.raRad
            var dRa = g24.raRad - ra0
            while (dRa < -PI) dRa += 2 * PI
            while (dRa > PI) dRa -= 2 * PI
            val dec0 = g0.decRad
            val dDec = g24.decRad - dec0
            val dist0 = g0.distanceKm
            val dDist = g24.distanceKm - dist0

            val jd0 = calculateJulianDayUtc(d, 0.0, tzOffset)
            val tUtc0 = (jd0 - 2451545.0) / 36525.0
            val gmst0Deg = 280.46061837 + 360.98564736629 * (jd0 - 2451545.0) +
                0.000387933 * tUtc0 * tUtc0 - (tUtc0 * tUtc0 * tUtc0) / 38710000.0
            val lst0Rad = Math.toRadians(gmst0Deg + lon + g0.equationOfEquinoxesDeg)
            val siderealRadPerHour = Math.toRadians(15.0 * 1.00273790935)

            var prevAlt = Double.NaN
            var prevH = 0.0
            var riseH = Float.NaN
            var setH = Float.NaN
            var upHours = 0.0
            var allAbove = true

            for (row in 0 until altitudeRows) {
                val hour = row * dtHours
                val frac = hour / 24.0
                val ra = ra0 + frac * dRa
                val dec = dec0 + frac * dDec
                val dist = dist0 + frac * dDist
                val lst = lst0Rad + hour * siderealRadPerHour
                val ha = lst - ra
                val sinGeoAlt = (sinLat * sin(dec) + cosLat * cos(dec) * cos(ha)).coerceIn(-1.0, 1.0)
                val geoAltRad = asin(sinGeoAlt)
                val parallaxRad = asin((EARTH_RADIUS_KM / dist).coerceIn(0.0, 0.1)) * cos(geoAltRad)
                val altDeg = Math.toDegrees(geoAltRad - parallaxRad)

                altitudeGrid[dayIdx * altitudeRows + row] = altDeg.toFloat()
                if (altDeg < horizonAlt) allAbove = false

                if (row > 0) {
                    val prevDiff = prevAlt - horizonAlt
                    val curDiff = altDeg - horizonAlt
                    when {
                        prevDiff >= 0.0 && curDiff >= 0.0 -> upHours += dtHours
                        prevDiff < 0.0 && curDiff >= 0.0 -> {
                            val f = (-prevDiff / (curDiff - prevDiff)).coerceIn(0.0, 1.0)
                            upHours += (1.0 - f) * dtHours
                            if (riseH.isNaN()) riseH = (prevH + f * dtHours).toFloat()
                        }
                        prevDiff >= 0.0 && curDiff < 0.0 -> {
                            val f = (prevDiff / (prevDiff - curDiff)).coerceIn(0.0, 1.0)
                            upHours += f * dtHours
                            if (setH.isNaN()) setH = (prevH + f * dtHours).toFloat()
                        }
                    }
                }
                prevAlt = altDeg
                prevH = hour
            }

            riseHours[dayIdx] = riseH
            setHours[dayIdx] = setH
            uptimeHours[dayIdx] = upHours.toFloat().coerceIn(0f, 24f)
            isUpAllDay[dayIdx] = allAbove
        }

        return YearlyMoonRiseSetData(
            year = year,
            dayCount = dayCount,
            currentDayIndex = (date.dayOfYear - 1).coerceIn(0, dayCount - 1),
            moonriseHours = riseHours,
            moonsetHours = setHours,
            uptimeHours = uptimeHours,
            isUpAllDay = isUpAllDay,
            altitudeRows = altitudeRows,
            altitudeGrid = altitudeGrid,
            horizonAltDeg = horizonAlt.toFloat(),
        )
    }

    // =========================================================================
    // 3. IRRADIANCE (DAILY & YEARLY MAX / DAILY ENERGY + SOLAR PANEL YIELD)
    // =========================================================================

    enum class IrradianceYearlyStat(val label: String) {
        DAILY_MAX("Daily Max"),
        DAILY_ENERGY("Daily Energy"),
    }

    fun computeDailySunIrradiance(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        mode: IrradianceMode,
        conditions: AtmosphericConditions,
        liveCalibration: LiveHourlyCalibration? = null,
    ): MetricSeries {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val timeline = LocalDayTimeline(date, zone)
        val anchorOffset = timeline.startUtcAnchorOffsetHours
        val n = 289
        val hours = FloatArray(n) { it * (24f / (n - 1)) }
        val hoursDouble = DoubleArray(n) { hours[it].toDouble() }
        val alts = DoubleArray(n)
        val dists = DoubleArray(n)
        for (i in 0 until n) {
            val elapsed = timeline.wallClockHourToElapsedHour(hoursDouble[i])
            val pos = SolarEphemeris.getPositionAtHour(date, elapsed, coordinates.latitude, coordinates.longitude, anchorOffset)
            alts[i] = pos.altitude
            dists[i] = pos.distanceAu
        }
        val dni = FloatArray(n)
        val ghi = FloatArray(n)
        val dhi = FloatArray(n)
        val dummy = FloatArray(n)
        val ozone = estimateHistoricalOzone(
            latitude = coordinates.latitude,
            date = date,
            longitude = coordinates.longitude,
            altitudeMeters = coordinates.altitude,
        )
        val aod = estimateRegionalAod550(coordinates.latitude, coordinates.longitude, date)
        val applicableCal = liveCalibration?.takeIf { it.appliesTo(date, zone) }
        SunMetrics.calculateMetrics(
            sunElevationsDeg = alts,
            observerAltitudeMeters = coordinates.altitude,
            distancesAu = dists,
            ozoneDU = ozone,
            horizonAltDeg = coordinates.sunApparentHorizonAlt,
            outIrradiance = dni,
            outUvi = dummy,
            outIlluminance = dummy,
            outShadowRatio = dummy,
            outAirMass = dummy,
            outColorTemp = dummy,
            outGlobalIrradiance = ghi,
            outDiffuseIrradiance = dhi,
            conditions = conditions,
            aod550 = aod,
            liveCalibration = applicableCal,
            wallClockHours = if (applicableCal != null) hoursDouble else null,
        )
        val y = when (mode) {
            IrradianceMode.DIRECT -> dni
            IrradianceMode.GLOBAL -> ghi
            IrradianceMode.DIFFUSE -> dhi
        }
        val curH = currentTime.hour + currentTime.minute / 60f + currentTime.second / 3600f
        val curY = interpolateAt(hours, y, curH)
        return MetricSeries(
            xValues = hours,
            yValues = y,
            minX = 0f,
            maxX = 24f,
            currentX = curH,
            currentY = curY,
            xTicks = DAILY_HOUR_TICKS,
            unit = "W/m²",
        )
    }

    fun computeYearlySunIrradiance(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        mode: IrradianceMode,
        stat: IrradianceYearlyStat,
        conditions: AtmosphericConditions,
    ): MetricSeries {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val year = date.year
        val jan1 = LocalDate.of(year, 1, 1)
        val dayCount = jan1.lengthOfYear()
        val x = FloatArray(dayCount) { it.toFloat() }
        val y = FloatArray(dayCount)

        val latRad = Math.toRadians(coordinates.latitude)
        val sinLat = sin(latRad)
        val cosLat = cos(latRad)
        val lon = coordinates.longitude
        val samples = 48
        val dtHours = 24.0 / samples
        val alts = DoubleArray(samples)
        val dists = DoubleArray(samples)
        val dni = FloatArray(samples)
        val ghi = FloatArray(samples)
        val dhi = FloatArray(samples)
        val dummy = FloatArray(samples)

        for (dayIdx in 0 until dayCount) {
            val d = jan1.plusDays(dayIdx.toLong())
            val tz = d.atTime(12, 0).atZone(zone).offset.totalSeconds / 3600.0
            val posNoon = SolarEphemeris.getPositionAtHour(d, 12.0, coordinates.latitude, lon, tz)
            val decRad = Math.toRadians(posNoon.declination)
            val sinDec = sin(decRad)
            val cosDec = cos(decRad)
            val eot = posNoon.eotMinutes
            val dist = posNoon.distanceAu
            val ozone = estimateHistoricalOzone(
                latitude = coordinates.latitude,
                date = d,
                longitude = coordinates.longitude,
                altitudeMeters = coordinates.altitude,
            )
            val aod = estimateRegionalAod550(coordinates.latitude, coordinates.longitude, d)

            for (s in 0 until samples) {
                val hour = (s + 0.5) * dtHours
                val tst = (hour * 60.0) + eot + (4.0 * lon) - (60.0 * tz)
                var haDeg = (tst / 4.0) - 180.0
                while (haDeg < -180.0) haDeg += 360.0
                while (haDeg > 180.0) haDeg -= 360.0
                val sinAlt = (sinLat * sinDec + cosLat * cosDec * cos(Math.toRadians(haDeg))).coerceIn(-1.0, 1.0)
                alts[s] = Math.toDegrees(asin(sinAlt))
                dists[s] = dist
            }

            SunMetrics.calculateMetrics(
                sunElevationsDeg = alts,
                observerAltitudeMeters = coordinates.altitude,
                distancesAu = dists,
                ozoneDU = ozone,
                horizonAltDeg = coordinates.sunApparentHorizonAlt,
                outIrradiance = dni,
                outUvi = dummy,
                outIlluminance = dummy,
                outShadowRatio = dummy,
                outAirMass = dummy,
                outColorTemp = dummy,
                outGlobalIrradiance = ghi,
                outDiffuseIrradiance = dhi,
                conditions = conditions,
                aod550 = aod,
            )

            val selected = when (mode) {
                IrradianceMode.DIRECT -> dni
                IrradianceMode.GLOBAL -> ghi
                IrradianceMode.DIFFUSE -> dhi
            }

            y[dayIdx] = when (stat) {
                IrradianceYearlyStat.DAILY_MAX -> selected.maxOrNull() ?: 0f
                IrradianceYearlyStat.DAILY_ENERGY -> {
                    var wh = 0.0
                    for (v in selected) if (v.isFinite() && v > 0f) wh += v * dtHours
                    (wh / 1000.0).toFloat() // kWh/m²/day
                }
            }
        }

        val curIdx = (date.dayOfYear - 1).coerceIn(0, dayCount - 1)
        return MetricSeries(
            xValues = x,
            yValues = y,
            minX = 0f,
            maxX = (dayCount - 1).toFloat(),
            currentX = curIdx.toFloat(),
            currentY = y[curIdx],
            xTicks = buildYearMonthTicks(year),
            unit = if (stat == IrradianceYearlyStat.DAILY_MAX) "W/m²" else "kWh/m²",
        )
    }

    fun computeSolarPanelYield(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        config: SolarPanelConfig,
        conditions: AtmosphericConditions,
        liveCalibration: LiveHourlyCalibration? = null,
    ): SolarPanelYieldResult {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val timeline = LocalDayTimeline(date, zone)
        val anchorOffset = timeline.startUtcAnchorOffsetHours
        val ozone = estimateHistoricalOzone(
            latitude = coordinates.latitude,
            date = date,
            longitude = coordinates.longitude,
            altitudeMeters = coordinates.altitude,
        )
        val aod = estimateRegionalAod550(coordinates.latitude, coordinates.longitude, date)
        val applicableCal = liveCalibration?.takeIf { it.appliesTo(date, zone) }
        val liveWallHour = currentTime.hour + currentTime.minute / 60.0 + currentTime.second / 3600.0
        val albedo = conditions.groundSurface.shortwaveAlbedo
        val effFrac = (config.efficiencyPercent.coerceIn(1f, 100f) / 100.0)

        fun poaToWatts(poaWm2: Double): Double = if (config.useAreaMode) {
            config.totalAreaM2.coerceAtLeast(0.1f) * poaWm2 * effFrac
        } else {
            config.panelCount.coerceAtLeast(1) * config.panelPowerW.coerceAtLeast(1f) * (poaWm2 / 1000.0) * effFrac
        }

        // 1. Live instantaneous POA & output
        val livePos = SolarEphemeris.calculatePosition(currentTime, coordinates)
        val liveMetrics = SunMetrics.calculateMetrics(
            sunElevationDeg = livePos.altitude,
            observerAltitudeMeters = coordinates.altitude,
            distanceAu = livePos.distanceAu,
            ozoneDU = ozone,
            horizonAltDeg = coordinates.sunApparentHorizonAlt,
            conditions = conditions,
            aod550 = aod,
            liveCalibration = applicableCal,
            wallClockHour = liveWallHour,
        )
        val livePoa = SunMetrics.calculateSolarPanelPoa(
            dni = liveMetrics.irradiance,
            ghi = liveMetrics.globalIrradiance,
            dhi = liveMetrics.diffuseIrradiance,
            sunAltDeg = livePos.altitude,
            sunAzDeg = livePos.azimuth,
            panelTiltDeg = config.tiltDeg.toDouble(),
            panelAzimuthDeg = config.azimuthDeg.toDouble(),
            groundAlbedo = albedo,
        )
        val liveOutputW = poaToWatts(livePoa)

        // 2. Today's 24h POA curve & daily kWh
        val n = 145 // every 10 min
        val hours = FloatArray(n) { it * (24f / (n - 1)) }
        val hoursDouble = DoubleArray(n) { hours[it].toDouble() }
        val alts = DoubleArray(n)
        val azs = DoubleArray(n)
        val dists = DoubleArray(n)
        for (i in 0 until n) {
            val elapsed = timeline.wallClockHourToElapsedHour(hoursDouble[i])
            val pos = SolarEphemeris.getPositionAtHour(date, elapsed, coordinates.latitude, coordinates.longitude, anchorOffset)
            alts[i] = pos.altitude
            azs[i] = pos.azimuth
            dists[i] = pos.distanceAu
        }
        val dni = FloatArray(n)
        val ghi = FloatArray(n)
        val dhi = FloatArray(n)
        val dummy = FloatArray(n)
        SunMetrics.calculateMetrics(
            sunElevationsDeg = alts,
            observerAltitudeMeters = coordinates.altitude,
            distancesAu = dists,
            ozoneDU = ozone,
            horizonAltDeg = coordinates.sunApparentHorizonAlt,
            outIrradiance = dni,
            outUvi = dummy,
            outIlluminance = dummy,
            outShadowRatio = dummy,
            outAirMass = dummy,
            outColorTemp = dummy,
            outGlobalIrradiance = ghi,
            outDiffuseIrradiance = dhi,
            conditions = conditions,
            aod550 = aod,
            liveCalibration = applicableCal,
            wallClockHours = if (applicableCal != null) hoursDouble else null,
        )
        val outputCurve = FloatArray(n)
        val dtHours = 24.0 / (n - 1)
        var todayPoaWhPerM2 = 0.0
        for (i in 0 until n) {
            val poa = SunMetrics.calculateSolarPanelPoa(
                dni = dni[i].toDouble(),
                ghi = ghi[i].toDouble(),
                dhi = dhi[i].toDouble(),
                sunAltDeg = alts[i],
                sunAzDeg = azs[i],
                panelTiltDeg = config.tiltDeg.toDouble(),
                panelAzimuthDeg = config.azimuthDeg.toDouble(),
                groundAlbedo = albedo,
            )
            outputCurve[i] = poaToWatts(poa).toFloat()
            val weight = if (i == 0 || i == n - 1) 0.5 else 1.0
            todayPoaWhPerM2 += poa * dtHours * weight
        }
        val todayPoaKwhPerM2 = todayPoaWhPerM2 / 1000.0
        val todayYieldKwh = poaToWatts(todayPoaKwhPerM2)

        // 3. Estimated annual yield sampled across 12 mid-month representative days (fast & accurate)
        var annualPoaKwhPerM2 = 0.0
        val year = date.year
        val samples = 24
        val dtAnn = 24.0 / samples
        val annAlts = DoubleArray(samples)
        val annAzs = DoubleArray(samples)
        val annDists = DoubleArray(samples)
        val annDni = FloatArray(samples)
        val annGhi = FloatArray(samples)
        val annDhi = FloatArray(samples)
        val annDummy = FloatArray(samples)
        for (m in 1..12) {
            val repDate = LocalDate.of(year, m, 15)
            val daysInMonth = repDate.lengthOfMonth()
            val tz = repDate.atTime(12, 0).atZone(zone).offset.totalSeconds / 3600.0
            val mOzone = estimateHistoricalOzone(
                latitude = coordinates.latitude,
                date = repDate,
                longitude = coordinates.longitude,
                altitudeMeters = coordinates.altitude,
            )
            val mAod = estimateRegionalAod550(coordinates.latitude, coordinates.longitude, repDate)
            for (s in 0 until samples) {
                val h = (s + 0.5) * dtAnn
                val pos = SolarEphemeris.getPositionAtHour(repDate, h, coordinates.latitude, coordinates.longitude, tz)
                annAlts[s] = pos.altitude
                annAzs[s] = pos.azimuth
                annDists[s] = pos.distanceAu
            }
            SunMetrics.calculateMetrics(
                sunElevationsDeg = annAlts,
                observerAltitudeMeters = coordinates.altitude,
                distancesAu = annDists,
                ozoneDU = mOzone,
                horizonAltDeg = coordinates.sunApparentHorizonAlt,
                outIrradiance = annDni,
                outUvi = annDummy,
                outIlluminance = annDummy,
                outShadowRatio = annDummy,
                outAirMass = annDummy,
                outColorTemp = annDummy,
                outGlobalIrradiance = annGhi,
                outDiffuseIrradiance = annDhi,
                conditions = conditions,
                aod550 = mAod,
            )
            var dayPoaWh = 0.0
            for (s in 0 until samples) {
                dayPoaWh += SunMetrics.calculateSolarPanelPoa(
                    dni = annDni[s].toDouble(),
                    ghi = annGhi[s].toDouble(),
                    dhi = annDhi[s].toDouble(),
                    sunAltDeg = annAlts[s],
                    sunAzDeg = annAzs[s],
                    panelTiltDeg = config.tiltDeg.toDouble(),
                    panelAzimuthDeg = config.azimuthDeg.toDouble(),
                    groundAlbedo = albedo,
                ) * dtAnn
            }
            annualPoaKwhPerM2 += (dayPoaWh / 1000.0) * daysInMonth
        }
        val estimatedAnnualKwh = poaToWatts(annualPoaKwhPerM2)
        // Rule-of-thumb annual optimal tilt ≈ |latitude| * 0.87 (clamped 5°..65°)
        val optimalTilt = (abs(coordinates.latitude) * 0.87).coerceIn(5.0, 65.0)

        return SolarPanelYieldResult(
            livePoaWm2 = livePoa,
            liveOutputW = liveOutputW,
            todayPoaKwhPerM2 = todayPoaKwhPerM2,
            todayYieldKwh = todayYieldKwh,
            estimatedAnnualKwh = estimatedAnnualKwh,
            optimalTiltDeg = optimalTilt,
            dailyHours = hours,
            dailyOutputW = outputCurve,
        )
    }

    // =========================================================================
    // 4. UV INDEX / UVA / UVB (DAILY & YEARLY MAX)
    // =========================================================================

    enum class UvBand(val label: String) {
        UVI("Total"),
        UVA("UVA"),
        UVB("UVB"),
    }

    enum class UvDisplayUnit(val label: String) {
        UVI("UVI"),
        MW_M2("mW/m²"),
    }

    fun computeDailyUv(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        band: UvBand,
        conditions: AtmosphericConditions,
        displayUnit: UvDisplayUnit = UvDisplayUnit.UVI,
        liveCalibration: LiveHourlyCalibration? = null,
    ): MetricSeries {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val timeline = LocalDayTimeline(date, zone)
        val anchorOffset = timeline.startUtcAnchorOffsetHours
        val ozone = estimateHistoricalOzone(
            latitude = coordinates.latitude,
            date = date,
            longitude = coordinates.longitude,
            altitudeMeters = coordinates.altitude,
        )
        val aod = estimateRegionalAod550(coordinates.latitude, coordinates.longitude, date)
        val applicableCal = liveCalibration?.takeIf { it.appliesTo(date, zone) }

        val n = 289
        val hours = FloatArray(n) { it * (24f / (n - 1)) }
        val y = FloatArray(n)
        for (i in 0 until n) {
            val h = hours[i].toDouble()
            val elapsed = timeline.wallClockHourToElapsedHour(h)
            val pos = SolarEphemeris.getPositionAtHour(date, elapsed, coordinates.latitude, coordinates.longitude, anchorOffset)
            y[i] = evaluateUvSample(
                sunElevationDeg = pos.altitude,
                distanceAu = pos.distanceAu,
                ozoneDU = ozone,
                aod550 = aod,
                coordinates = coordinates,
                conditions = conditions,
                band = band,
                displayUnit = displayUnit,
                liveCalibration = applicableCal,
                wallClockHour = h,
            )
        }
        val curH = currentTime.hour + currentTime.minute / 60f + currentTime.second / 3600f
        return MetricSeries(
            xValues = hours,
            yValues = y,
            minX = 0f,
            maxX = 24f,
            currentX = curH,
            currentY = interpolateAt(hours, y, curH),
            xTicks = DAILY_HOUR_TICKS,
            unit = displayUnit.label,
        )
    }

    fun computeYearlyUvMax(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        band: UvBand,
        conditions: AtmosphericConditions,
        displayUnit: UvDisplayUnit = UvDisplayUnit.UVI,
    ): MetricSeries {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val year = date.year
        val jan1 = LocalDate.of(year, 1, 1)
        val dayCount = jan1.lengthOfYear()
        val x = FloatArray(dayCount) { it.toFloat() }
        val y = FloatArray(dayCount)
        val lon = coordinates.longitude

        for (dayIdx in 0 until dayCount) {
            val d = jan1.plusDays(dayIdx.toLong())
            val tz = d.atTime(12, 0).atZone(zone).offset.totalSeconds / 3600.0
            val noonH = approximateSolarNoonHour(d, lon, tz)
            val pos = SolarEphemeris.getPositionAtHour(d, noonH, coordinates.latitude, lon, tz)
            val ozone = estimateHistoricalOzone(
                latitude = coordinates.latitude,
                date = d,
                longitude = coordinates.longitude,
                altitudeMeters = coordinates.altitude,
            )
            val aod = estimateRegionalAod550(coordinates.latitude, coordinates.longitude, d)
            y[dayIdx] = evaluateUvSample(pos.altitude, pos.distanceAu, ozone, aod, coordinates, conditions, band, displayUnit)
        }
        val curIdx = (date.dayOfYear - 1).coerceIn(0, dayCount - 1)
        return MetricSeries(
            xValues = x,
            yValues = y,
            minX = 0f,
            maxX = (dayCount - 1).toFloat(),
            currentX = curIdx.toFloat(),
            currentY = y[curIdx],
            xTicks = buildYearMonthTicks(year),
            unit = displayUnit.label,
        )
    }

    private fun evaluateUvSample(
        sunElevationDeg: Double,
        distanceAu: Double,
        ozoneDU: Double,
        aod550: Double,
        coordinates: Coordinates,
        conditions: AtmosphericConditions,
        band: UvBand,
        displayUnit: UvDisplayUnit,
        liveCalibration: LiveHourlyCalibration? = null,
        wallClockHour: Double = Double.NaN,
    ): Float {
        return when (band) {
            UvBand.UVI -> {
                val uvi = SunMetrics.calculateMetrics(
                    sunElevationDeg = sunElevationDeg,
                    observerAltitudeMeters = coordinates.altitude,
                    distanceAu = distanceAu,
                    ozoneDU = ozoneDU,
                    horizonAltDeg = coordinates.sunApparentHorizonAlt,
                    conditions = conditions,
                    aod550 = aod550,
                    liveCalibration = liveCalibration,
                    wallClockHour = wallClockHour,
                ).uvIntensity
                when (displayUnit) {
                    UvDisplayUnit.UVI -> uvi.toFloat()
                    UvDisplayUnit.MW_M2 -> (uvi * 25.0).toFloat()
                }
            }

            UvBand.UVA -> {
                val res = SunMetrics.calculateUvaUvb(
                    sunElevationDeg = sunElevationDeg,
                    observerAltitudeMeters = coordinates.altitude,
                    distanceAu = distanceAu,
                    ozoneDU = ozoneDU,
                    horizonAltDeg = coordinates.sunApparentHorizonAlt,
                    conditions = conditions,
                    aod550 = aod550,
                    liveCalibration = liveCalibration,
                    wallClockHour = wallClockHour,
                )
                when (displayUnit) {
                    UvDisplayUnit.UVI -> res.uvaUvi.toFloat()
                    UvDisplayUnit.MW_M2 -> res.uvaMwPerM2.toFloat()
                }
            }

            UvBand.UVB -> {
                val res = SunMetrics.calculateUvaUvb(
                    sunElevationDeg = sunElevationDeg,
                    observerAltitudeMeters = coordinates.altitude,
                    distanceAu = distanceAu,
                    ozoneDU = ozoneDU,
                    horizonAltDeg = coordinates.sunApparentHorizonAlt,
                    conditions = conditions,
                    aod550 = aod550,
                    liveCalibration = liveCalibration,
                    wallClockHour = wallClockHour,
                )
                when (displayUnit) {
                    UvDisplayUnit.UVI -> res.uvbUvi.toFloat()
                    UvDisplayUnit.MW_M2 -> res.uvbMwPerM2.toFloat()
                }
            }
        }
    }

    fun computeDailyUvPair(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        band: UvBand,
        conditions: AtmosphericConditions,
        liveCalibration: LiveHourlyCalibration? = null,
    ): UvDualSeries {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val timeline = LocalDayTimeline(date, zone)
        val anchorOffset = timeline.startUtcAnchorOffsetHours
        val ozone = estimateHistoricalOzone(
            latitude = coordinates.latitude,
            date = date,
            longitude = coordinates.longitude,
            altitudeMeters = coordinates.altitude,
        )
        val aod = estimateRegionalAod550(coordinates.latitude, coordinates.longitude, date)
        val applicableCal = liveCalibration?.takeIf { it.appliesTo(date, zone) }

        val n = 289
        val hours = FloatArray(n) { it * (24f / (n - 1)) }
        val yUvi = FloatArray(n)
        val yMw = FloatArray(n)
        for (i in 0 until n) {
            val h = hours[i].toDouble()
            val elapsed = timeline.wallClockHourToElapsedHour(h)
            val pos = SolarEphemeris.getPositionAtHour(date, elapsed, coordinates.latitude, coordinates.longitude, anchorOffset)
            evaluateUvPairSample(
                sunElevationDeg = pos.altitude,
                distanceAu = pos.distanceAu,
                ozoneDU = ozone,
                aod550 = aod,
                coordinates = coordinates,
                conditions = conditions,
                band = band,
                liveCalibration = applicableCal,
                wallClockHour = h,
            ) { uvi, mw ->
                yUvi[i] = uvi
                yMw[i] = mw
            }
        }
        val curH = currentTime.hour + currentTime.minute / 60f + currentTime.second / 3600f
        return UvDualSeries(
            uviSeries = MetricSeries(
                xValues = hours,
                yValues = yUvi,
                minX = 0f,
                maxX = 24f,
                currentX = curH,
                currentY = interpolateAt(hours, yUvi, curH),
                xTicks = DAILY_HOUR_TICKS,
                unit = UvDisplayUnit.UVI.label,
            ),
            mwSeries = MetricSeries(
                xValues = hours,
                yValues = yMw,
                minX = 0f,
                maxX = 24f,
                currentX = curH,
                currentY = interpolateAt(hours, yMw, curH),
                xTicks = DAILY_HOUR_TICKS,
                unit = UvDisplayUnit.MW_M2.label,
            ),
        )
    }

    fun computeYearlyUvMaxPair(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        band: UvBand,
        conditions: AtmosphericConditions,
    ): UvDualSeries {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val year = date.year
        val jan1 = LocalDate.of(year, 1, 1)
        val dayCount = jan1.lengthOfYear()
        val x = FloatArray(dayCount) { it.toFloat() }
        val yUvi = FloatArray(dayCount)
        val yMw = FloatArray(dayCount)
        val lon = coordinates.longitude

        for (dayIdx in 0 until dayCount) {
            val d = jan1.plusDays(dayIdx.toLong())
            val tz = d.atTime(12, 0).atZone(zone).offset.totalSeconds / 3600.0
            val noonH = approximateSolarNoonHour(d, lon, tz)
            val pos = SolarEphemeris.getPositionAtHour(d, noonH, coordinates.latitude, lon, tz)
            val ozone = estimateHistoricalOzone(
                latitude = coordinates.latitude,
                date = d,
                longitude = coordinates.longitude,
                altitudeMeters = coordinates.altitude,
            )
            val aod = estimateRegionalAod550(coordinates.latitude, coordinates.longitude, d)
            evaluateUvPairSample(pos.altitude, pos.distanceAu, ozone, aod, coordinates, conditions, band) { uvi, mw ->
                yUvi[dayIdx] = uvi
                yMw[dayIdx] = mw
            }
        }
        val curIdx = (date.dayOfYear - 1).coerceIn(0, dayCount - 1)
        val monthTicks = buildYearMonthTicks(year)
        return UvDualSeries(
            uviSeries = MetricSeries(
                xValues = x,
                yValues = yUvi,
                minX = 0f,
                maxX = (dayCount - 1).toFloat(),
                currentX = curIdx.toFloat(),
                currentY = yUvi[curIdx],
                xTicks = monthTicks,
                unit = UvDisplayUnit.UVI.label,
            ),
            mwSeries = MetricSeries(
                xValues = x,
                yValues = yMw,
                minX = 0f,
                maxX = (dayCount - 1).toFloat(),
                currentX = curIdx.toFloat(),
                currentY = yMw[curIdx],
                xTicks = monthTicks,
                unit = UvDisplayUnit.MW_M2.label,
            ),
        )
    }

    private inline fun evaluateUvPairSample(
        sunElevationDeg: Double,
        distanceAu: Double,
        ozoneDU: Double,
        aod550: Double,
        coordinates: Coordinates,
        conditions: AtmosphericConditions,
        band: UvBand,
        liveCalibration: LiveHourlyCalibration? = null,
        wallClockHour: Double = Double.NaN,
        onValues: (uvi: Float, mwPerM2: Float) -> Unit,
    ) {
        when (band) {
            UvBand.UVI -> {
                val uvi = SunMetrics.calculateMetrics(
                    sunElevationDeg = sunElevationDeg,
                    observerAltitudeMeters = coordinates.altitude,
                    distanceAu = distanceAu,
                    ozoneDU = ozoneDU,
                    horizonAltDeg = coordinates.sunApparentHorizonAlt,
                    conditions = conditions,
                    aod550 = aod550,
                    liveCalibration = liveCalibration,
                    wallClockHour = wallClockHour,
                ).uvIntensity
                onValues(uvi.toFloat(), (uvi * 25.0).toFloat())
            }

            UvBand.UVA -> {
                val res = SunMetrics.calculateUvaUvb(
                    sunElevationDeg = sunElevationDeg,
                    observerAltitudeMeters = coordinates.altitude,
                    distanceAu = distanceAu,
                    ozoneDU = ozoneDU,
                    horizonAltDeg = coordinates.sunApparentHorizonAlt,
                    conditions = conditions,
                    aod550 = aod550,
                    liveCalibration = liveCalibration,
                    wallClockHour = wallClockHour,
                )
                onValues(res.uvaUvi.toFloat(), res.uvaMwPerM2.toFloat())
            }

            UvBand.UVB -> {
                val res = SunMetrics.calculateUvaUvb(
                    sunElevationDeg = sunElevationDeg,
                    observerAltitudeMeters = coordinates.altitude,
                    distanceAu = distanceAu,
                    ozoneDU = ozoneDU,
                    horizonAltDeg = coordinates.sunApparentHorizonAlt,
                    conditions = conditions,
                    aod550 = aod550,
                    liveCalibration = liveCalibration,
                    wallClockHour = wallClockHour,
                )
                onValues(res.uvbUvi.toFloat(), res.uvbMwPerM2.toFloat())
            }
        }
    }

    // =========================================================================
    // 5. ILLUMINANCE, SHADOWS, COLOR TEMP, AIR MASS (SUN & MOON — DAILY & YEARLY)
    // =========================================================================

    fun computeDailySunIlluminance(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        mode: IlluminanceMode,
        conditions: AtmosphericConditions,
        liveCalibration: LiveHourlyCalibration? = null,
    ): MetricSeries {
        val date = currentTime.toLocalDate()
        val (hours, alts, dists) = sampleSunDay(currentTime, coordinates)
        val n = hours.size
        val hoursDouble = DoubleArray(n) { hours[it].toDouble() }
        val global = FloatArray(n)
        val direct = FloatArray(n)
        val diffuse = FloatArray(n)
        val dummy = FloatArray(n)
        val ozone = estimateHistoricalOzone(
            latitude = coordinates.latitude,
            date = date,
            longitude = coordinates.longitude,
            altitudeMeters = coordinates.altitude,
        )
        val aod = estimateRegionalAod550(coordinates.latitude, coordinates.longitude, date)
        val applicableCal = liveCalibration?.takeIf { it.appliesTo(date, currentTime.zone) }
        SunMetrics.calculateMetrics(
            sunElevationsDeg = alts,
            observerAltitudeMeters = coordinates.altitude,
            distancesAu = dists,
            ozoneDU = ozone,
            horizonAltDeg = coordinates.sunApparentHorizonAlt,
            outIrradiance = dummy,
            outUvi = dummy,
            outIlluminance = global,
            outShadowRatio = dummy,
            outAirMass = dummy,
            outColorTemp = dummy,
            outDirectIlluminance = direct,
            outDiffuseIlluminance = diffuse,
            conditions = conditions,
            aod550 = aod,
            liveCalibration = applicableCal,
            wallClockHours = if (applicableCal != null) hoursDouble else null,
        )
        val y = when (mode) {
            IlluminanceMode.GLOBAL -> global
            IlluminanceMode.DIRECT -> direct
            IlluminanceMode.DIFFUSE -> diffuse
        }
        val curH = currentTime.hour + currentTime.minute / 60f + currentTime.second / 3600f
        return MetricSeries(hours, y, 0f, 24f, curH, interpolateAt(hours, y, curH), DAILY_HOUR_TICKS, "lx")
    }

    fun computeYearlySunIlluminanceMax(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        mode: IlluminanceMode,
        conditions: AtmosphericConditions,
    ): MetricSeries = computeYearlySunNoonMetric(currentTime, coordinates, conditions, "lx") { m ->
        m.illuminanceFor(mode).toFloat()
    }

    fun computeDailySunShadows(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        conditions: AtmosphericConditions,
    ): MetricSeries {
        val (hours, alts, dists) = sampleSunDay(currentTime, coordinates)
        val n = hours.size
        val shadows = FloatArray(n)
        val dummy = FloatArray(n)
        SunMetrics.calculateMetrics(
            sunElevationsDeg = alts,
            observerAltitudeMeters = coordinates.altitude,
            distancesAu = dists,
            horizonAltDeg = coordinates.sunApparentHorizonAlt,
            outIrradiance = dummy,
            outUvi = dummy,
            outIlluminance = dummy,
            outShadowRatio = shadows,
            outAirMass = dummy,
            outColorTemp = dummy,
            conditions = conditions,
        )
        // Replace 0 (below horizon) with NaN so the curve breaks cleanly at sunrise/sunset
        for (i in 0 until n) if (shadows[i] <= 0f) shadows[i] = Float.NaN
        val curH = currentTime.hour + currentTime.minute / 60f + currentTime.second / 3600f
        return MetricSeries(hours, shadows, 0f, 24f, curH, interpolateAt(hours, shadows, curH), DAILY_HOUR_TICKS, "×")
    }

    fun computeYearlySunShadowsMin(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        conditions: AtmosphericConditions,
    ): MetricSeries = computeYearlySunNoonMetric(currentTime, coordinates, conditions, "×") { m ->
        if (m.shadowRatio > 0.0) m.shadowRatio.toFloat() else Float.NaN
    }

    fun computeDailySunColorTemp(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        mode: ColorTempMode,
        conditions: AtmosphericConditions,
    ): MetricSeries {
        val (hours, alts, dists) = sampleSunDay(currentTime, coordinates)
        val n = hours.size
        val direct = FloatArray(n)
        val global = FloatArray(n)
        val diffuse = FloatArray(n)
        val dummy = FloatArray(n)
        SunMetrics.calculateMetrics(
            sunElevationsDeg = alts,
            observerAltitudeMeters = coordinates.altitude,
            distancesAu = dists,
            horizonAltDeg = coordinates.sunApparentHorizonAlt,
            outIrradiance = dummy,
            outUvi = dummy,
            outIlluminance = dummy,
            outShadowRatio = dummy,
            outAirMass = dummy,
            outColorTemp = direct,
            outGlobalColorTemp = global,
            outDiffuseColorTemp = diffuse,
            conditions = conditions,
        )
        val y = when (mode) {
            ColorTempMode.DIRECT -> direct
            ColorTempMode.GLOBAL -> global
            ColorTempMode.DIFFUSE -> diffuse
        }
        val curH = currentTime.hour + currentTime.minute / 60f + currentTime.second / 3600f
        return MetricSeries(hours, y, 0f, 24f, curH, interpolateAt(hours, y, curH), DAILY_HOUR_TICKS, "K")
    }

    fun computeYearlySunColorTempMax(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        mode: ColorTempMode,
        conditions: AtmosphericConditions,
    ): MetricSeries = computeYearlySunNoonMetric(currentTime, coordinates, conditions, "K") { m ->
        val v = m.colorTempFor(mode)
        if (v.isFinite()) v.toFloat() else Float.NaN
    }

    fun computeDailySunAirMass(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        conditions: AtmosphericConditions,
    ): MetricSeries {
        val (hours, alts, dists) = sampleSunDay(currentTime, coordinates)
        val n = hours.size
        val airMass = FloatArray(n)
        val dummy = FloatArray(n)
        SunMetrics.calculateMetrics(
            sunElevationsDeg = alts,
            observerAltitudeMeters = coordinates.altitude,
            distancesAu = dists,
            horizonAltDeg = coordinates.sunApparentHorizonAlt,
            outIrradiance = dummy,
            outUvi = dummy,
            outIlluminance = dummy,
            outShadowRatio = dummy,
            outAirMass = airMass,
            outColorTemp = dummy,
            conditions = conditions,
        )
        for (i in 0 until n) if (airMass[i] <= 0f) airMass[i] = Float.NaN
        val curH = currentTime.hour + currentTime.minute / 60f + currentTime.second / 3600f
        return MetricSeries(hours, airMass, 0f, 24f, curH, interpolateAt(hours, airMass, curH), DAILY_HOUR_TICKS, "AM")
    }

    fun computeYearlySunAirMassMin(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        conditions: AtmosphericConditions,
    ): MetricSeries = computeYearlySunNoonMetric(currentTime, coordinates, conditions, "AM") { m ->
        if (m.airMass > 0.0) m.airMass.toFloat() else Float.NaN
    }

    // --- Moon Daily & Yearly Metrics ---

    fun computeDailyMoonIlluminance(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        mode: MoonIlluminanceMode,
        conditions: AtmosphericConditions,
    ): MetricSeries {
        val (hours, alts, dists) = sampleMoonDay(currentTime, coordinates)
        val n = hours.size
        val hoursD = DoubleArray(n) { hours[it].toDouble() }
        val global = FloatArray(n)
        val direct = FloatArray(n)
        val dummy = FloatArray(n)
        MoonMetrics.calculateMetrics(
            date = currentTime.toLocalDate(),
            hoursCalc = hoursD,
            zoneId = currentTime.zone,
            moonElevationsDeg = alts,
            distancesKm = dists,
            observerAltitudeMeters = coordinates.altitude,
            horizonAltDeg = coordinates.moonApparentHorizonAlt,
            outIlluminance = global,
            outShadowRatio = dummy,
            outColorTemp = dummy,
            outAirMass = dummy,
            outDirectIlluminance = direct,
            conditions = conditions,
        )
        val y = when (mode) {
            MoonIlluminanceMode.GLOBAL -> global
            MoonIlluminanceMode.DIRECT -> direct
        }
        val curH = currentTime.hour + currentTime.minute / 60f + currentTime.second / 3600f
        return MetricSeries(hours, y, 0f, 24f, curH, interpolateAt(hours, y, curH), DAILY_HOUR_TICKS, "lx")
    }

    fun computeYearlyMoonIlluminanceMax(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        mode: MoonIlluminanceMode,
        conditions: AtmosphericConditions,
    ): MetricSeries = computeYearlyMoonCulminationMetric(currentTime, coordinates, conditions, "lx") { altDeg, distKm, zdt ->
        if (altDeg <= coordinates.moonApparentHorizonAlt) {
            0f
        } else {
            val res = computeMoonPeakMetricsAt(altDeg, distKm, zdt, coordinates, conditions)
            res.illuminanceFor(mode).toFloat()
        }
    }

    fun computeDailyMoonShadows(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        conditions: AtmosphericConditions,
    ): MetricSeries {
        val (hours, alts, dists) = sampleMoonDay(currentTime, coordinates)
        val n = hours.size
        val hoursD = DoubleArray(n) { hours[it].toDouble() }
        val shadows = FloatArray(n)
        val dummy = FloatArray(n)
        MoonMetrics.calculateMetrics(
            date = currentTime.toLocalDate(),
            hoursCalc = hoursD,
            zoneId = currentTime.zone,
            moonElevationsDeg = alts,
            distancesKm = dists,
            observerAltitudeMeters = coordinates.altitude,
            horizonAltDeg = coordinates.moonApparentHorizonAlt,
            outIlluminance = dummy,
            outShadowRatio = shadows,
            outColorTemp = dummy,
            outAirMass = dummy,
            conditions = conditions,
        )
        for (i in 0 until n) if (shadows[i] <= 0f) shadows[i] = Float.NaN
        val curH = currentTime.hour + currentTime.minute / 60f + currentTime.second / 3600f
        return MetricSeries(hours, shadows, 0f, 24f, curH, interpolateAt(hours, shadows, curH), DAILY_HOUR_TICKS, "×")
    }

    fun computeYearlyMoonShadowsMin(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        conditions: AtmosphericConditions,
    ): MetricSeries = computeYearlyMoonCulminationMetric(currentTime, coordinates, conditions, "×") { altDeg, _, _ ->
        if (altDeg <= coordinates.moonApparentHorizonAlt || conditions.isDirectShadowOccluded()) {
            Float.NaN
        } else {
            computeShadowRatio(
                geometricAltDeg = altDeg,
                horizonAltDeg = coordinates.moonApparentHorizonAlt,
                semiDiameterDeg = LunarEphemeris.MEAN_SEMI_DIAMETER_DEG,
            ).toFloat()
        }
    }

    fun computeDailyMoonColorTemp(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        mode: MoonColorTempMode,
        conditions: AtmosphericConditions,
    ): MetricSeries {
        val (hours, alts, dists) = sampleMoonDay(currentTime, coordinates)
        val n = hours.size
        val hoursD = DoubleArray(n) { hours[it].toDouble() }
        val globalLux = FloatArray(n)
        val directCt = FloatArray(n)
        val dummy = FloatArray(n)
        MoonMetrics.calculateMetrics(
            date = currentTime.toLocalDate(),
            hoursCalc = hoursD,
            zoneId = currentTime.zone,
            moonElevationsDeg = alts,
            distancesKm = dists,
            observerAltitudeMeters = coordinates.altitude,
            horizonAltDeg = coordinates.moonApparentHorizonAlt,
            outIlluminance = globalLux,
            outShadowRatio = dummy,
            outColorTemp = directCt,
            outAirMass = dummy,
            conditions = conditions,
        )
        val y = if (mode == MoonColorTempMode.DIRECT) {
            directCt
        } else {
            FloatArray(n) { i ->
                val phys = directCt[i].toDouble()
                val lux = globalLux[i].toDouble()
                if (phys.isNaN() || lux <= 0.0) {
                    Float.NaN
                } else {
                    val smoothSin = SunMetrics.smoothDiffuseSinElev(sin(Math.toRadians(alts[i].toDouble())))
                    MoonMetrics.computePerceivedColorTempKelvin(
                        physicalColorTempKelvin = phys,
                        illuminanceLux = lux,
                        landscapeReflectance = conditions.effectiveLunarReflectance(smoothSin),
                    ).toFloat()
                }
            }
        }
        val curH = currentTime.hour + currentTime.minute / 60f + currentTime.second / 3600f
        return MetricSeries(hours, y, 0f, 24f, curH, interpolateAt(hours, y, curH), DAILY_HOUR_TICKS, "K")
    }

    fun computeYearlyMoonColorTempMax(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        mode: MoonColorTempMode,
        conditions: AtmosphericConditions,
    ): MetricSeries = computeYearlyMoonCulminationMetric(currentTime, coordinates, conditions, "K") { altDeg, distKm, zdt ->
        if (altDeg <= coordinates.moonApparentHorizonAlt) {
            Float.NaN
        } else {
            val res = computeMoonPeakMetricsAt(altDeg, distKm, zdt, coordinates, conditions)
            val v = res.colorTempFor(mode)
            if (v.isFinite()) v.toFloat() else Float.NaN
        }
    }

    // --- Combined Sun + Moon Daily & Yearly Light Metrics ---

    fun computeDailyCombinedIlluminance(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        mode: IlluminanceMode,
        conditions: AtmosphericConditions,
        liveCalibration: LiveHourlyCalibration? = null,
    ): MetricSeries {
        val date = currentTime.toLocalDate()
        val (hours, sunAlts, sunDists) = sampleSunDay(currentTime, coordinates)
        val (_, moonAlts, moonDists) = sampleMoonDay(currentTime, coordinates)
        val n = hours.size
        val hoursD = DoubleArray(n) { hours[it].toDouble() }
        val sunGlobal = FloatArray(n)
        val sunDirect = FloatArray(n)
        val sunDiffuse = FloatArray(n)
        val moonGlobal = FloatArray(n)
        val moonDirect = FloatArray(n)
        val moonDiffuse = FloatArray(n)
        val dummy = FloatArray(n)

        val ozone = estimateHistoricalOzone(
            latitude = coordinates.latitude,
            date = date,
            longitude = coordinates.longitude,
            altitudeMeters = coordinates.altitude,
        )
        val aod = estimateRegionalAod550(coordinates.latitude, coordinates.longitude, date)
        val applicableCal = liveCalibration?.takeIf { it.appliesTo(date, currentTime.zone) }

        SunMetrics.calculateMetrics(
            sunElevationsDeg = sunAlts,
            observerAltitudeMeters = coordinates.altitude,
            distancesAu = sunDists,
            ozoneDU = ozone,
            horizonAltDeg = coordinates.sunApparentHorizonAlt,
            outIrradiance = dummy,
            outUvi = dummy,
            outIlluminance = sunGlobal,
            outShadowRatio = dummy,
            outAirMass = dummy,
            outColorTemp = dummy,
            outDirectIlluminance = sunDirect,
            outDiffuseIlluminance = sunDiffuse,
            conditions = conditions,
            aod550 = aod,
            liveCalibration = applicableCal,
            wallClockHours = if (applicableCal != null) hoursD else null,
        )

        MoonMetrics.calculateMetrics(
            date = date,
            hoursCalc = hoursD,
            zoneId = currentTime.zone,
            moonElevationsDeg = moonAlts,
            distancesKm = moonDists,
            observerAltitudeMeters = coordinates.altitude,
            horizonAltDeg = coordinates.moonApparentHorizonAlt,
            outIlluminance = moonGlobal,
            outShadowRatio = dummy,
            outColorTemp = dummy,
            outAirMass = dummy,
            outDirectIlluminance = moonDirect,
            outDiffuseIlluminance = moonDiffuse,
            conditions = conditions,
        )

        val sunArr = when (mode) {
            IlluminanceMode.GLOBAL -> sunGlobal
            IlluminanceMode.DIRECT -> sunDirect
            IlluminanceMode.DIFFUSE -> sunDiffuse
        }
        val moonArr = when (mode) {
            IlluminanceMode.GLOBAL -> moonGlobal
            IlluminanceMode.DIRECT -> moonDirect
            IlluminanceMode.DIFFUSE -> moonDiffuse
        }
        val y = FloatArray(n) { i ->
            CombinedLightMetrics.combineIlluminance(sunArr[i].toDouble(), moonArr[i].toDouble()).toFloat()
        }
        val curH = currentTime.hour + currentTime.minute / 60f + currentTime.second / 3600f
        return MetricSeries(hours, y, 0f, 24f, curH, interpolateAt(hours, y, curH), DAILY_HOUR_TICKS, "lx")
    }

    fun computeYearlyCombinedIlluminanceMax(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        mode: IlluminanceMode,
        conditions: AtmosphericConditions,
    ): MetricSeries {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val year = date.year
        val jan1 = LocalDate.of(year, 1, 1)
        val dayCount = jan1.lengthOfYear()
        val x = FloatArray(dayCount) { it.toFloat() }
        val y = FloatArray(dayCount)
        val lon = coordinates.longitude

        val mGlobal = FloatArray(1)
        val mDirect = FloatArray(1)
        val mDiffuse = FloatArray(1)
        val mDummy = FloatArray(1)

        for (i in 0 until dayCount) {
            val d = jan1.plusDays(i.toLong())
            val zdt = d.atTime(12, 0).atZone(zone)
            val tz = zdt.offset.totalSeconds / 3600.0
            val noonH = approximateSolarNoonHour(d, lon, tz)
            val sunPos = SolarEphemeris.getPositionAtHour(d, noonH, coordinates.latitude, lon, tz)
            val ozone = estimateHistoricalOzone(
                latitude = coordinates.latitude,
                date = d,
                longitude = coordinates.longitude,
                altitudeMeters = coordinates.altitude,
            )
            val aod = estimateRegionalAod550(coordinates.latitude, coordinates.longitude, d)
            val sunMetrics = SunMetrics.calculateMetrics(
                sunElevationDeg = sunPos.altitude,
                observerAltitudeMeters = coordinates.altitude,
                distanceAu = sunPos.distanceAu,
                ozoneDU = ozone,
                horizonAltDeg = coordinates.sunApparentHorizonAlt,
                conditions = conditions,
                aod550 = aod,
            )
            val sunNoonLux = sunMetrics.illuminanceFor(mode)

            val moonAtNoon = LunarEphemeris.getPositionAtHour(d, noonH, coordinates, tz)
            MoonMetrics.calculateMetrics(
                date = d,
                hoursCalc = doubleArrayOf(noonH),
                zoneId = zone,
                moonElevationsDeg = floatArrayOf(moonAtNoon.altitude.toFloat()),
                distancesKm = doubleArrayOf(moonAtNoon.distanceKm),
                observerAltitudeMeters = coordinates.altitude,
                horizonAltDeg = coordinates.moonApparentHorizonAlt,
                outIlluminance = mGlobal,
                outShadowRatio = mDummy,
                outColorTemp = mDummy,
                outAirMass = mDummy,
                outDirectIlluminance = mDirect,
                outDiffuseIlluminance = mDiffuse,
                conditions = conditions,
            )
            val moonNoonLux = when (mode) {
                IlluminanceMode.GLOBAL -> mGlobal[0].toDouble()
                IlluminanceMode.DIRECT -> mDirect[0].toDouble()
                IlluminanceMode.DIFFUSE -> mDiffuse[0].toDouble()
            }
            var bestLux = CombinedLightMetrics.combineIlluminance(sunNoonLux, moonNoonLux)

            // During polar night or deep polar winter twilight, daily peak lux may come from lunar culmination
            if (sunNoonLux < 1.0) {
                val t = calculateJulianCentury(d, 12.0, tz)
                val geo = LunarEphemeris.calculateApparentGeocentric(t)
                val decDeg = Math.toDegrees(geo.decRad)
                val geoMaxAlt = 90.0 - abs(coordinates.latitude - decDeg)
                val parallax = Math.toDegrees(asin((EARTH_RADIUS_KM / geo.distanceKm).coerceIn(0.0, 0.1))) *
                    cos(Math.toRadians(geoMaxAlt.coerceIn(-90.0, 90.0)))
                val peakAlt = (geoMaxAlt - parallax).coerceIn(-90.0, 90.0)
                if (peakAlt > coordinates.moonApparentHorizonAlt) {
                    MoonMetrics.calculateMetrics(
                        date = d,
                        hoursCalc = doubleArrayOf(12.0),
                        zoneId = zone,
                        moonElevationsDeg = floatArrayOf(peakAlt.toFloat()),
                        distancesKm = doubleArrayOf(geo.distanceKm),
                        observerAltitudeMeters = coordinates.altitude,
                        horizonAltDeg = coordinates.moonApparentHorizonAlt,
                        outIlluminance = mGlobal,
                        outShadowRatio = mDummy,
                        outColorTemp = mDummy,
                        outAirMass = mDummy,
                        outDirectIlluminance = mDirect,
                        outDiffuseIlluminance = mDiffuse,
                        conditions = conditions,
                    )
                    val moonPeakLux = when (mode) {
                        IlluminanceMode.GLOBAL -> mGlobal[0].toDouble()
                        IlluminanceMode.DIRECT -> mDirect[0].toDouble()
                        IlluminanceMode.DIFFUSE -> mDiffuse[0].toDouble()
                    }
                    if (moonPeakLux > bestLux) bestLux = moonPeakLux
                }
            }
            y[i] = bestLux.toFloat()
        }
        val curIdx = (date.dayOfYear - 1).coerceIn(0, dayCount - 1)
        return MetricSeries(
            xValues = x,
            yValues = y,
            minX = 0f,
            maxX = (dayCount - 1).toFloat(),
            currentX = curIdx.toFloat(),
            currentY = y[curIdx],
            xTicks = buildYearMonthTicks(year),
            unit = "lx",
        )
    }

    fun computeDailyCombinedColorTemp(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        mode: ColorTempMode,
        conditions: AtmosphericConditions,
        lunarPurkinje: Boolean = false,
    ): MetricSeries {
        val date = currentTime.toLocalDate()
        val (hours, sunAlts, sunDists) = sampleSunDay(currentTime, coordinates)
        val (_, moonAlts, moonDists) = sampleMoonDay(currentTime, coordinates)
        val n = hours.size
        val hoursD = DoubleArray(n) { hours[it].toDouble() }

        val sunGlobalLux = FloatArray(n)
        val sunDirectLux = FloatArray(n)
        val sunDiffuseLux = FloatArray(n)
        val sunDirectCt = FloatArray(n)
        val sunGlobalCt = FloatArray(n)
        val sunDiffuseCt = FloatArray(n)

        val moonGlobalLux = FloatArray(n)
        val moonDirectLux = FloatArray(n)
        val moonDiffuseLux = FloatArray(n)
        val moonPerceivedCt = FloatArray(n)
        val moonDirectCt = FloatArray(n)
        val dummy = FloatArray(n)

        SunMetrics.calculateMetrics(
            sunElevationsDeg = sunAlts,
            observerAltitudeMeters = coordinates.altitude,
            distancesAu = sunDists,
            horizonAltDeg = coordinates.sunApparentHorizonAlt,
            outIrradiance = dummy,
            outUvi = dummy,
            outIlluminance = sunGlobalLux,
            outShadowRatio = dummy,
            outAirMass = dummy,
            outColorTemp = sunDirectCt,
            outDirectIlluminance = sunDirectLux,
            outDiffuseIlluminance = sunDiffuseLux,
            outGlobalColorTemp = sunGlobalCt,
            outDiffuseColorTemp = sunDiffuseCt,
            conditions = conditions,
        )

        MoonMetrics.calculateMetrics(
            date = date,
            hoursCalc = hoursD,
            zoneId = currentTime.zone,
            moonElevationsDeg = moonAlts,
            distancesKm = moonDists,
            observerAltitudeMeters = coordinates.altitude,
            horizonAltDeg = coordinates.moonApparentHorizonAlt,
            outIlluminance = moonGlobalLux,
            outShadowRatio = dummy,
            outColorTemp = moonPerceivedCt,
            outAirMass = dummy,
            outDirectIlluminance = moonDirectLux,
            outDiffuseIlluminance = moonDiffuseLux,
            outDirectColorTemp = moonDirectCt,
            conditions = conditions,
        )

        val y = FloatArray(n) { i ->
            val sunLux: Double
            val sunK: Double
            val moonLux: Double
            when (mode) {
                ColorTempMode.GLOBAL -> {
                    sunLux = sunGlobalLux[i].toDouble()
                    sunK = sunGlobalCt[i].toDouble()
                    moonLux = moonGlobalLux[i].toDouble()
                }
                ColorTempMode.DIRECT -> {
                    sunLux = sunDirectLux[i].toDouble()
                    sunK = sunDirectCt[i].toDouble()
                    moonLux = moonDirectLux[i].toDouble()
                }
                ColorTempMode.DIFFUSE -> {
                    sunLux = sunDiffuseLux[i].toDouble()
                    sunK = sunDiffuseCt[i].toDouble()
                    moonLux = moonDiffuseLux[i].toDouble()
                }
            }
            val moonK = CombinedLightMetrics.selectLunarColorTemp(
                directK = moonDirectCt[i].toDouble(),
                perceivedK = moonPerceivedCt[i].toDouble(),
                mode = mode,
                lunarPurkinje = lunarPurkinje,
            )
            CombinedLightMetrics.combineColorTempKelvin(sunLux, sunK, moonLux, moonK).toFloat()
        }
        val curH = currentTime.hour + currentTime.minute / 60f + currentTime.second / 3600f
        return MetricSeries(hours, y, 0f, 24f, curH, interpolateAt(hours, y, curH), DAILY_HOUR_TICKS, "K")
    }

    fun computeYearlyCombinedColorTempMax(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        mode: ColorTempMode,
        conditions: AtmosphericConditions,
        lunarPurkinje: Boolean = false,
    ): MetricSeries {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val year = date.year
        val jan1 = LocalDate.of(year, 1, 1)
        val dayCount = jan1.lengthOfYear()
        val x = FloatArray(dayCount) { it.toFloat() }
        val y = FloatArray(dayCount)
        val lon = coordinates.longitude

        val mGlobal = FloatArray(1)
        val mDirect = FloatArray(1)
        val mDiffuse = FloatArray(1)
        val mPerceivedCt = FloatArray(1)
        val mDirectCt = FloatArray(1)
        val mDummy = FloatArray(1)

        for (i in 0 until dayCount) {
            val d = jan1.plusDays(i.toLong())
            val zdt = d.atTime(12, 0).atZone(zone)
            val tz = zdt.offset.totalSeconds / 3600.0
            val noonH = approximateSolarNoonHour(d, lon, tz)
            val sunPos = SolarEphemeris.getPositionAtHour(d, noonH, coordinates.latitude, lon, tz)
            val ozone = estimateHistoricalOzone(
                latitude = coordinates.latitude,
                date = d,
                longitude = coordinates.longitude,
                altitudeMeters = coordinates.altitude,
            )
            val aod = estimateRegionalAod550(coordinates.latitude, coordinates.longitude, d)
            val sunMetrics = SunMetrics.calculateMetrics(
                sunElevationDeg = sunPos.altitude,
                observerAltitudeMeters = coordinates.altitude,
                distanceAu = sunPos.distanceAu,
                ozoneDU = ozone,
                horizonAltDeg = coordinates.sunApparentHorizonAlt,
                conditions = conditions,
                aod550 = aod,
            )

            val moonAtNoon = LunarEphemeris.getPositionAtHour(d, noonH, coordinates, tz)
            MoonMetrics.calculateMetrics(
                date = d,
                hoursCalc = doubleArrayOf(noonH),
                zoneId = zone,
                moonElevationsDeg = floatArrayOf(moonAtNoon.altitude.toFloat()),
                distancesKm = doubleArrayOf(moonAtNoon.distanceKm),
                observerAltitudeMeters = coordinates.altitude,
                horizonAltDeg = coordinates.moonApparentHorizonAlt,
                outIlluminance = mGlobal,
                outShadowRatio = mDummy,
                outColorTemp = mPerceivedCt,
                outAirMass = mDummy,
                outDirectIlluminance = mDirect,
                outDiffuseIlluminance = mDiffuse,
                outDirectColorTemp = mDirectCt,
                conditions = conditions,
            )

            val sunLux: Double
            val sunK: Double
            val moonLux: Double
            when (mode) {
                ColorTempMode.GLOBAL -> {
                    sunLux = sunMetrics.globalIlluminance
                    sunK = sunMetrics.globalColorTemp
                    moonLux = mGlobal[0].toDouble()
                }
                ColorTempMode.DIRECT -> {
                    sunLux = sunMetrics.directIlluminance
                    sunK = sunMetrics.colorTemp
                    moonLux = mDirect[0].toDouble()
                }
                ColorTempMode.DIFFUSE -> {
                    sunLux = sunMetrics.diffuseIlluminance
                    sunK = sunMetrics.diffuseColorTemp
                    moonLux = mDiffuse[0].toDouble()
                }
            }
            val moonK = CombinedLightMetrics.selectLunarColorTemp(
                directK = mDirectCt[0].toDouble(),
                perceivedK = mPerceivedCt[0].toDouble(),
                mode = mode,
                lunarPurkinje = lunarPurkinje,
            )
            var combinedK = CombinedLightMetrics.combineColorTempKelvin(sunLux, sunK, moonLux, moonK)

            // During polar night when Sun is below astronomical twilight at solar noon, fall back to lunar culmination
            if (!combinedK.isFinite()) {
                val t = calculateJulianCentury(d, 12.0, tz)
                val geo = LunarEphemeris.calculateApparentGeocentric(t)
                val decDeg = Math.toDegrees(geo.decRad)
                val geoMaxAlt = 90.0 - abs(coordinates.latitude - decDeg)
                val parallax = Math.toDegrees(asin((EARTH_RADIUS_KM / geo.distanceKm).coerceIn(0.0, 0.1))) *
                    cos(Math.toRadians(geoMaxAlt.coerceIn(-90.0, 90.0)))
                val peakAlt = (geoMaxAlt - parallax).coerceIn(-90.0, 90.0)
                if (peakAlt > coordinates.moonApparentHorizonAlt) {
                    MoonMetrics.calculateMetrics(
                        date = d,
                        hoursCalc = doubleArrayOf(12.0),
                        zoneId = zone,
                        moonElevationsDeg = floatArrayOf(peakAlt.toFloat()),
                        distancesKm = doubleArrayOf(geo.distanceKm),
                        observerAltitudeMeters = coordinates.altitude,
                        horizonAltDeg = coordinates.moonApparentHorizonAlt,
                        outIlluminance = mGlobal,
                        outShadowRatio = mDummy,
                        outColorTemp = mPerceivedCt,
                        outAirMass = mDummy,
                        outDirectIlluminance = mDirect,
                        outDiffuseIlluminance = mDiffuse,
                        outDirectColorTemp = mDirectCt,
                        conditions = conditions,
                    )
                    val pMoonLux = when (mode) {
                        ColorTempMode.GLOBAL -> mGlobal[0].toDouble()
                        ColorTempMode.DIRECT -> mDirect[0].toDouble()
                        ColorTempMode.DIFFUSE -> mDiffuse[0].toDouble()
                    }
                    val pMoonK = CombinedLightMetrics.selectLunarColorTemp(
                        directK = mDirectCt[0].toDouble(),
                        perceivedK = mPerceivedCt[0].toDouble(),
                        mode = mode,
                        lunarPurkinje = lunarPurkinje,
                    )
                    combinedK = CombinedLightMetrics.combineColorTempKelvin(0.0, Double.NaN, pMoonLux, pMoonK)
                }
            }
            y[i] = if (combinedK.isFinite()) combinedK.toFloat() else Float.NaN
        }
        val curIdx = (date.dayOfYear - 1).coerceIn(0, dayCount - 1)
        return MetricSeries(
            xValues = x,
            yValues = y,
            minX = 0f,
            maxX = (dayCount - 1).toFloat(),
            currentX = curIdx.toFloat(),
            currentY = y[curIdx],
            xTicks = buildYearMonthTicks(year),
            unit = "K",
        )
    }

    fun computeDailyMoonAirMass(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        conditions: AtmosphericConditions,
    ): MetricSeries {
        val (hours, alts, dists) = sampleMoonDay(currentTime, coordinates)
        val n = hours.size
        val hoursD = DoubleArray(n) { hours[it].toDouble() }
        val airMass = FloatArray(n)
        val dummy = FloatArray(n)
        MoonMetrics.calculateMetrics(
            date = currentTime.toLocalDate(),
            hoursCalc = hoursD,
            zoneId = currentTime.zone,
            moonElevationsDeg = alts,
            distancesKm = dists,
            observerAltitudeMeters = coordinates.altitude,
            horizonAltDeg = coordinates.moonApparentHorizonAlt,
            outIlluminance = dummy,
            outShadowRatio = dummy,
            outColorTemp = dummy,
            outAirMass = airMass,
            conditions = conditions,
        )
        for (i in 0 until n) if (airMass[i] <= 0f) airMass[i] = Float.NaN
        val curH = currentTime.hour + currentTime.minute / 60f + currentTime.second / 3600f
        return MetricSeries(hours, airMass, 0f, 24f, curH, interpolateAt(hours, airMass, curH), DAILY_HOUR_TICKS, "AM")
    }

    fun computeYearlyMoonAirMassMin(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        conditions: AtmosphericConditions,
    ): MetricSeries = computeYearlyMoonCulminationMetric(currentTime, coordinates, conditions, "AM") { altDeg, _, _ ->
        if (altDeg <= coordinates.moonApparentHorizonAlt) {
            Float.NaN
        } else {
            val amElev = exp(-coordinates.altitude / 8434.0)
            val relAm = if (altDeg >= 0.0) {
                1.0 / (sin(Math.toRadians(altDeg)) + 0.50572 * (altDeg + 6.07995).pow(-1.6364))
            } else {
                val a = abs(altDeg)
                37.92 + 14.891 * a + 5.0 * a * a
            }
            (relAm * amElev).toFloat()
        }
    }

    // =========================================================================
    // 6. DISTANCE & REALISTIC KEPLERIAN ORBIT (SUN & MOON — YEARLY ONLY)
    // =========================================================================

    enum class DistanceDetailUnit(val label: String) {
        KM("km"),
        MI("mi"),
        AU("AU"),
        LD("LD"),
    }

    fun computeInstantDistanceKm(
        currentTime: ZonedDateTime,
        isLunar: Boolean,
    ): Double = if (isLunar) {
        LunarEphemeris.calculateDistanceKm(currentTime)
    } else {
        val tz = currentTime.offset.totalSeconds / 3600.0
        val decHour = currentTime.hour + currentTime.minute / 60.0 + currentTime.second / 3600.0
        val t = calculateJulianCentury(currentTime.toLocalDate(), decHour, tz)
        SolarEphemeris.calculateEcliptic(t).distanceAu * KM_PER_AU
    }

    fun computeYearlyDistanceX(
        currentTime: ZonedDateTime,
        year: Int = currentTime.year,
    ): Float {
        val zone = currentTime.zone
        val jan1 = LocalDate.of(year, 1, 1)
        val dayCount = jan1.lengthOfYear()
        val startZdt = jan1.atStartOfDay(zone)
        val endZdt = jan1.plusYears(1).atStartOfDay(zone)
        val spanMs = Duration.between(startZdt, endZdt).toMillis().coerceAtLeast(1L)
        val elapsedMs = Duration.between(startZdt, currentTime).toMillis()
        return ((elapsedMs.toDouble() / spanMs.toDouble()) * dayCount).toFloat().coerceIn(0f, dayCount.toFloat())
    }

    fun computeYearlyDistance(
        currentTime: ZonedDateTime,
        isLunar: Boolean,
        unit: DistanceDetailUnit,
    ): MetricSeries {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val year = date.year
        val jan1 = LocalDate.of(year, 1, 1)
        val dayCount = jan1.lengthOfYear()
        val startZdt = jan1.atStartOfDay(zone)
        val endZdt = jan1.plusYears(1).atStartOfDay(zone)
        val totalMinutes = ChronoUnit.MINUTES.between(startZdt, endZdt).coerceAtLeast(1L)
        // 12-hour resolution for Moon (~13.25 orbits/yr) and 24-hour resolution for Sun,
        // continuously spanning Jan 1 00:00 -> next Jan 1 00:00 so H/D/Y scrubbing aligns exactly.
        val stepsPerDay = if (isLunar) 2 else 1
        val sampleCount = dayCount * stepsPerDay + 1
        val x = FloatArray(sampleCount)
        val y = FloatArray(sampleCount)

        for (i in 0 until sampleCount) {
            val frac = i.toDouble() / (sampleCount - 1).coerceAtLeast(1)
            val zdt = startZdt.plusMinutes((frac * totalMinutes).roundToLong())
            val km = computeInstantDistanceKm(zdt, isLunar)
            x[i] = (frac * dayCount).toFloat()
            y[i] = convertDistanceKm(km, unit).toFloat()
        }

        val curX = computeYearlyDistanceX(currentTime, year)
        val curY = convertDistanceKm(computeInstantDistanceKm(currentTime, isLunar), unit).toFloat()
        return MetricSeries(
            xValues = x,
            yValues = y,
            minX = 0f,
            maxX = dayCount.toFloat(),
            currentX = curX,
            currentY = curY,
            xTicks = buildYearMonthTicks(year),
            unit = unit.label,
        )
    }

    private data class OrbitApsides(
        val minKm: Double,
        val maxKm: Double,
        val nearDateLabel: String,
        val farDateLabel: String,
    )

    private val sunYearApsidesCache = ConcurrentHashMap<Int, OrbitApsides>()
    private val moonDayApsidesCache = ConcurrentHashMap<String, OrbitApsides>()

    fun computeOrbitSnapshot(
        currentTime: ZonedDateTime,
        isLunar: Boolean,
    ): OrbitSnapshot {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val year = date.year
        val tz = currentTime.offset.totalSeconds / 3600.0
        val decHour = currentTime.hour + currentTime.minute / 60.0 + currentTime.second / 3600.0
        val t = calculateJulianCentury(date, decHour, tz)

        return if (!isLunar) {
            // Earth's heliocentric orbit around the Sun
            val e = 0.016708634 - 0.000042037 * t
            val mDeg = ((357.52911 + 35999.05029 * t - 0.0001537 * t * t) % 360.0 + 360.0) % 360.0
            val mRad = Math.toRadians(mDeg)
            // Equation of center -> true anomaly ν (0° = perihelion, 180° = aphelion)
            val eqCenterDeg = (1.914602 - 0.004817 * t) * sin(mRad) +
                (0.019993 - 0.000101 * t) * sin(2 * mRad) +
                0.000289 * sin(3 * mRad)
            val trueAnomalyDeg = ((mDeg + eqCenterDeg) % 360.0 + 360.0) % 360.0
            val curKm = SolarEphemeris.calculateEcliptic(t).distanceAu * KM_PER_AU

            val apsides = sunYearApsidesCache.computeIfAbsent(year) { y ->
                val jan1 = LocalDate.of(y, 1, 1)
                val days = jan1.lengthOfYear()
                var minKm = Double.MAX_VALUE
                var maxKm = Double.MIN_VALUE
                var minDate = jan1
                var maxDate = jan1
                for (i in 0 until days) {
                    val d = jan1.plusDays(i.toLong())
                    val tDay = calculateJulianCentury(d, 12.0, 0.0)
                    val km = SolarEphemeris.calculateEcliptic(tDay).distanceAu * KM_PER_AU
                    if (km < minKm) { minKm = km; minDate = d }
                    if (km > maxKm) { maxKm = km; maxDate = d }
                }
                OrbitApsides(
                    minKm = minKm,
                    maxKm = maxKm,
                    nearDateLabel = "${MONTH_NAMES[minDate.monthValue - 1]} ${minDate.dayOfMonth}",
                    farDateLabel = "${MONTH_NAMES[maxDate.monthValue - 1]} ${maxDate.dayOfMonth}",
                )
            }

            OrbitSnapshot(
                isLunar = false,
                eccentricity = e,
                trueAnomalyDeg = trueAnomalyDeg,
                currentDistanceKm = curKm,
                minDistanceKm = apsides.minKm,
                maxDistanceKm = apsides.maxKm,
                meanDistanceKm = KM_PER_AU,
                nearLabel = "Perihelion",
                farLabel = "Aphelion",
                nearDateLabel = apsides.nearDateLabel,
                farDateLabel = apsides.farDateLabel,
                centerBodyLabel = "Sun",
                orbitingBodyLabel = "Earth",
            )
        } else {
            // Moon's geocentric orbit around Earth (anomalistic month ≈ 27.55455d)
            val mPrimeDeg = ((134.9633964 + 477198.8675055 * t) % 360.0 + 360.0) % 360.0
            val mPrimeRad = Math.toRadians(mPrimeDeg)
            val eqCenterDeg = 6.288774 * sin(mPrimeRad) + 0.213618 * sin(2 * mPrimeRad)
            val trueAnomalyDeg = ((mPrimeDeg + eqCenterDeg) % 360.0 + 360.0) % 360.0
            val curKm = LunarEphemeris.calculateDistanceKm(currentTime)

            val cacheKey = "${date}_${zone.id}"
            if (moonDayApsidesCache.size > 64) moonDayApsidesCache.clear()
            val apsides = moonDayApsidesCache.computeIfAbsent(cacheKey) {
                var minKm = Double.MAX_VALUE
                var maxKm = Double.MIN_VALUE
                var minDate = date
                var maxDate = date
                for (offset in -14..14) {
                    val d = date.plusDays(offset.toLong())
                    val km = LunarEphemeris.calculateDistanceKm(d.atTime(12, 0).atZone(zone))
                    if (km < minKm) { minKm = km; minDate = d }
                    if (km > maxKm) { maxKm = km; maxDate = d }
                }
                OrbitApsides(
                    minKm = minKm,
                    maxKm = maxKm,
                    nearDateLabel = "${MONTH_NAMES[minDate.monthValue - 1]} ${minDate.dayOfMonth}",
                    farDateLabel = "${MONTH_NAMES[maxDate.monthValue - 1]} ${maxDate.dayOfMonth}",
                )
            }

            OrbitSnapshot(
                isLunar = true,
                eccentricity = 0.0549,
                trueAnomalyDeg = trueAnomalyDeg,
                currentDistanceKm = curKm,
                minDistanceKm = apsides.minKm,
                maxDistanceKm = apsides.maxKm,
                meanDistanceKm = KM_PER_LD,
                nearLabel = "Perigee",
                farLabel = "Apogee",
                nearDateLabel = apsides.nearDateLabel,
                farDateLabel = apsides.farDateLabel,
                centerBodyLabel = "Earth",
                orbitingBodyLabel = "Moon",
            )
        }
    }

    // =========================================================================
    // 7. VELOCITY (DAILY ONLY: °/min, °/h HISTOGRAM, Δv/min ACCELERATION)
    // =========================================================================

    fun computeDailyVelocity(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        isLunar: Boolean,
    ): DailyVelocityData {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val timeline = LocalDayTimeline(date, zone)
        val anchorOffset = timeline.startUtcAnchorOffsetHours

        val n = 289 // every 5 minutes
        val hours = FloatArray(n) { it * (24f / (n - 1)) }
        val alts = DoubleArray(n)
        val degPerMin = FloatArray(n)

        if (!isLunar) {
            for (i in 0 until n) {
                val elapsed = timeline.wallClockHourToElapsedHour(hours[i].toDouble())
                val pos = SolarEphemeris.getPositionAtHour(date, elapsed, coordinates.latitude, coordinates.longitude, anchorOffset)
                alts[i] = pos.altitude
                degPerMin[i] = pos.solarSpeedDegPerMin.toFloat()
            }
        } else {
            val model = LunarEphemeris.createDailyModel(date, coordinates, zone)
            val dtMin = 24.0 * 60.0 / (n - 1) // 5 min
            for (i in 0 until n) {
                val elapsed = timeline.wallClockHourToElapsedHour(hours[i].toDouble())
                val pos = model.evaluateAtHour(elapsed)
                alts[i] = pos.altitude
                degPerMin[i] = pos.lunarSpeedDegPerMin.toFloat()
            }
            // Fallback central difference if speed is unavailable
            if (degPerMin.all { it == 0f }) {
                for (i in 0 until n) {
                    val prev = max(0, i - 1)
                    val next = min(n - 1, i + 1)
                    degPerMin[i] = ((alts[next] - alts[prev]) / ((next - prev) * dtMin)).toFloat()
                }
            }
        }

        // 24 hourly histogram bars: net vertical travel (°/hour) during each hour [h, h+1]
        val stepPerHour = (n - 1) / 24 // 12
        val hourlyBars = FloatArray(24) { h ->
            val i0 = h * stepPerHour
            val i1 = ((h + 1) * stepPerHour).coerceAtMost(n - 1)
            (alts[i1] - alts[i0]).toFloat()
        }

        // 2nd derivative: Δv/min (in °/min², scaled nicely for display as °/min per hour or °/min²)
        // User asked for "deltaV/min": rate of change of (°/min) per minute = d²Alt/dt² in °/min².
        val dtMin = 24.0 * 60.0 / (n - 1) // 5.0 min
        val accel = FloatArray(n)
        for (i in 0 until n) {
            val prev = max(0, i - 1)
            val next = min(n - 1, i + 1)
            accel[i] = ((degPerMin[next] - degPerMin[prev]) / ((next - prev) * dtMin)).toFloat()
        }

        val curH = currentTime.hour + currentTime.minute / 60f + currentTime.second / 3600f
        return DailyVelocityData(
            hours = hours,
            degPerMin = degPerMin,
            hourlyDeltaBars = hourlyBars,
            accelDegPerMin2 = accel,
            currentHour = curH,
            currentDegPerMin = interpolateAt(hours, degPerMin, curH),
            currentAccelDegPerMin2 = interpolateAt(hours, accel, curH),
        )
    }

    // =========================================================================
    // 8. DECLINATION (YEARLY ONLY) & EQUATION OF TIME (YEARLY 4-SEGMENT)
    // =========================================================================

    enum class MoonDeclinationMode(val label: String) {
        GEOCENTRIC("Geocentric"),
        TOPOCENTRIC("Topocentric"),
    }

    fun computeYearlyDeclination(
        currentTime: ZonedDateTime,
        isLunar: Boolean,
        coordinates: Coordinates? = null,
        moonMode: MoonDeclinationMode = MoonDeclinationMode.GEOCENTRIC,
    ): MetricSeries {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val year = date.year
        val jan1 = LocalDate.of(year, 1, 1)
        val dayCount = jan1.lengthOfYear()
        val x = FloatArray(dayCount) { it.toFloat() }
        val y = FloatArray(dayCount)
        val localTime = currentTime.toLocalTime()

        for (i in 0 until dayCount) {
            val d = jan1.plusDays(i.toLong())
            val zdt = d.atTime(localTime).atZone(zone)
            y[i] = if (isLunar) {
                if (moonMode == MoonDeclinationMode.TOPOCENTRIC && coordinates != null) {
                    LunarEphemeris.calculatePosition(zdt, coordinates).topocentricDeclination.toFloat()
                } else {
                    LunarEphemeris.calculateDeclinationDeg(zdt).toFloat()
                }
            } else {
                val tz = zdt.offset.totalSeconds / 3600.0
                SolarEphemeris.getPositionAtHour(d, 12.0, 0.0, 0.0, tz).declination.toFloat()
            }
        }
        val curIdx = (date.dayOfYear - 1).coerceIn(0, dayCount - 1)
        return MetricSeries(
            xValues = x,
            yValues = y,
            minX = 0f,
            maxX = (dayCount - 1).toFloat(),
            currentX = curIdx.toFloat(),
            currentY = y[curIdx],
            xTicks = buildYearMonthTicks(year),
            unit = "°",
        )
    }

    fun computeYearlyEquationOfTime(currentTime: ZonedDateTime): YearlyEotData {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val year = date.year
        val jan1 = LocalDate.of(year, 1, 1)
        val dayCount = jan1.lengthOfYear()
        val eot = FloatArray(dayCount)
        val zeroCrossings = mutableListOf<Float>()

        for (i in 0 until dayCount) {
            val d = jan1.plusDays(i.toLong())
            val tz = d.atTime(12, 0).atZone(zone).offset.totalSeconds / 3600.0
            val v = SolarEphemeris.getPositionAtHour(d, 12.0, 0.0, 0.0, tz).eotMinutes.toFloat()
            eot[i] = v
            if (i > 0) {
                val prev = eot[i - 1]
                if ((prev < 0f && v >= 0f) || (prev > 0f && v <= 0f)) {
                    val frac = if (v != prev) abs(prev) / abs(v - prev) else 0f
                    zeroCrossings.add((i - 1) + frac)
                }
            }
        }
        val curIdx = (date.dayOfYear - 1).coerceIn(0, dayCount - 1)
        return YearlyEotData(
            year = year,
            dayCount = dayCount,
            currentDayIndex = curIdx,
            eotMinutes = eot,
            currentEotMinutes = eot[curIdx],
            zeroCrossingDays = zeroCrossings,
            maxFastMinutes = eot.maxOrNull() ?: 16.4f,
            maxSlowMinutes = eot.minOrNull() ?: -14.3f,
        )
    }

    // =========================================================================
    // 9. LUNAR ILLUMINATION (D / W / M / Y)
    // =========================================================================

    private fun evalLunarIllumAndElong(zdt: ZonedDateTime): Pair<Float, Double> {
        val decHour = zdt.hour + zdt.minute / 60.0 + zdt.second / 3600.0
        val tz = zdt.offset.totalSeconds / 3600.0
        val t = calculateJulianCentury(zdt.toLocalDate(), decHour, tz)
        val moonEcl = LunarEphemeris.calculateGeocentricEcliptic(t)
        val sunEcl = SolarEphemeris.calculateEcliptic(t)
        var elong = (moonEcl.longitudeDeg - (sunEcl.trueLongitudeDeg - 0.00569)) % 360.0
        if (elong < 0.0) elong += 360.0
        val psiRad = acos((cos(Math.toRadians(moonEcl.latitudeDeg)) * cos(Math.toRadians(elong))).coerceIn(-1.0, 1.0))
        val sunDistKm = sunEcl.distanceAu * KM_PER_AU
        val phaseAngleRad = atan2(sunDistKm * sin(psiRad), moonEcl.distanceKm - sunDistKm * cos(psiRad))
        val illumPct = ((1.0 + cos(phaseAngleRad)) * 50.0).toFloat()
        return illumPct to elong
    }

    fun computeInstantLunarIlluminationPct(currentTime: ZonedDateTime): Float =
        evalLunarIllumAndElong(currentTime).first

    fun lunarIlluminationWindowStart(
        currentTime: ZonedDateTime,
        timeframe: IlluminationTimeframe,
    ): LocalDate = when (timeframe) {
        IlluminationTimeframe.DAILY -> currentTime.toLocalDate()
        IlluminationTimeframe.WEEKLY -> currentTime.toLocalDate().with(DayOfWeek.MONDAY)
        IlluminationTimeframe.MONTHLY -> currentTime.toLocalDate().withDayOfMonth(1)
        IlluminationTimeframe.YEARLY -> LocalDate.of(currentTime.year, 1, 1)
    }

    fun computeLunarIlluminationX(
        currentTime: ZonedDateTime,
        timeframe: IlluminationTimeframe,
        windowStart: LocalDate = lunarIlluminationWindowStart(currentTime, timeframe),
    ): Float {
        val zone = currentTime.zone
        val startZdt = windowStart.atStartOfDay(zone)
        val (endZdt, xMax) = when (timeframe) {
            IlluminationTimeframe.DAILY -> windowStart.plusDays(1).atStartOfDay(zone) to 24f
            IlluminationTimeframe.WEEKLY -> windowStart.plusDays(7).atStartOfDay(zone) to 7f
            IlluminationTimeframe.MONTHLY -> windowStart.plusMonths(1).atStartOfDay(zone) to windowStart.lengthOfMonth().toFloat()
            IlluminationTimeframe.YEARLY -> windowStart.plusYears(1).atStartOfDay(zone) to windowStart.lengthOfYear().toFloat()
        }
        val spanMs = Duration.between(startZdt, endZdt).toMillis().coerceAtLeast(1L)
        val elapsedMs = Duration.between(startZdt, currentTime).toMillis()
        return ((elapsedMs.toDouble() / spanMs.toDouble()) * xMax).toFloat().coerceIn(0f, xMax)
    }

    fun computeLunarIllumination(
        currentTime: ZonedDateTime,
        timeframe: IlluminationTimeframe,
    ): LunarIlluminationData {
        val zone = currentTime.zone
        val markers = mutableListOf<IlluminationPhaseMarker>()

        val startDate = lunarIlluminationWindowStart(currentTime, timeframe)
        val startZdt = startDate.atStartOfDay(zone)
        val endZdt: ZonedDateTime
        val sampleCount: Int
        val xMax: Float
        val xTicks: List<Pair<Float, String>>

        when (timeframe) {
            IlluminationTimeframe.DAILY -> {
                endZdt = startDate.plusDays(1).atStartOfDay(zone)
                sampleCount = 97
                xMax = 24f
                xTicks = DAILY_HOUR_TICKS
            }

            IlluminationTimeframe.WEEKLY -> {
                endZdt = startDate.plusDays(7).atStartOfDay(zone)
                sampleCount = 169
                xMax = 7f
                xTicks = (0..6).map { day ->
                    val d = startDate.plusDays(day.toLong())
                    day.toFloat() to "${MONTH_NAMES[d.monthValue - 1]} ${d.dayOfMonth}"
                }
            }

            IlluminationTimeframe.MONTHLY -> {
                val daysInMonth = startDate.lengthOfMonth()
                endZdt = startDate.plusMonths(1).atStartOfDay(zone)
                sampleCount = daysInMonth * 8 + 1
                xMax = daysInMonth.toFloat()
                xTicks = listOf(0, daysInMonth / 4, daysInMonth / 2, (daysInMonth * 3) / 4, daysInMonth - 1)
                    .distinct()
                    .map { day ->
                        val d = startDate.plusDays(day.toLong())
                        day.toFloat() to "${MONTH_NAMES[d.monthValue - 1]} ${d.dayOfMonth}"
                    }
            }

            IlluminationTimeframe.YEARLY -> {
                val year = startDate.year
                val days = startDate.lengthOfYear()
                endZdt = startDate.plusYears(1).atStartOfDay(zone)
                sampleCount = days * 2 + 1
                xMax = days.toFloat()
                xTicks = buildYearMonthTicks(year)
            }
        }

        val totalMinutes = ChronoUnit.MINUTES.between(startZdt, endZdt).coerceAtLeast(1L)
        val xValues = FloatArray(sampleCount)
        val yValues = FloatArray(sampleCount)
        val elongs = DoubleArray(sampleCount)

        for (i in 0 until sampleCount) {
            val frac = i.toDouble() / (sampleCount - 1).coerceAtLeast(1)
            val zdt = startZdt.plusMinutes((frac * totalMinutes).roundToLong())
            val (illum, elong) = evalLunarIllumAndElong(zdt)
            xValues[i] = (frac * xMax).toFloat()
            yValues[i] = illum
            elongs[i] = elong
        }

        // Detect New Moon (0°), First Quarter (90°), Full Moon (180°), Last Quarter (270°) in W/M views
        if (timeframe == IlluminationTimeframe.WEEKLY || timeframe == IlluminationTimeframe.MONTHLY) {
            for (i in 1 until sampleCount) {
                val e0 = elongs[i - 1]
                val e1 = elongs[i]
                // Check wrap-around crossing 0° (New Moon)
                if (e0 > 300.0 && e1 < 60.0) {
                    val f = ((360.0 - e0) / (360.0 - e0 + e1)).coerceIn(0.0, 1.0)
                    val mx = (xValues[i - 1] + f * (xValues[i] - xValues[i - 1])).toFloat()
                    markers.add(IlluminationPhaseMarker(mx, 0f, "New", MoonMetrics.LunarPhase.NEW_MOON))
                } else {
                    val targets = listOf(
                        90.0 to ("1Q" to MoonMetrics.LunarPhase.FIRST_QUARTER),
                        180.0 to ("Full" to MoonMetrics.LunarPhase.FULL_MOON),
                        270.0 to ("3Q" to MoonMetrics.LunarPhase.LAST_QUARTER),
                    )
                    for ((target, info) in targets) {
                        if (e0 < target && e1 >= target) {
                            val f = ((target - e0) / (e1 - e0)).coerceIn(0.0, 1.0)
                            val mx = (xValues[i - 1] + f * (xValues[i] - xValues[i - 1])).toFloat()
                            val my = (yValues[i - 1] + f * (yValues[i] - yValues[i - 1])).toFloat()
                            markers.add(IlluminationPhaseMarker(mx, my, info.first, info.second))
                        }
                    }
                }
            }
        }

        val currentX = computeLunarIlluminationX(currentTime, timeframe, startDate)
        val curY = computeInstantLunarIlluminationPct(currentTime)
        return LunarIlluminationData(
            series = MetricSeries(
                xValues = xValues,
                yValues = yValues,
                minX = 0f,
                maxX = xMax,
                currentX = currentX,
                currentY = curY,
                xTicks = xTicks,
                unit = "%",
                minValue = 0f,
                maxValue = 100f,
            ),
            markers = markers,
        )
    }

    // =========================================================================
    // INTERNAL HELPERS
    // =========================================================================

    private val DAILY_HOUR_TICKS = listOf(
        0f to "00",
        6f to "06",
        12f to "12",
        18f to "18",
        24f to "24",
    )

    private fun buildYearMonthTicks(year: Int): List<Pair<Float, String>> {
        val ticks = mutableListOf<Pair<Float, String>>()
        for (m in 1..12) {
            val d = LocalDate.of(year, m, 1)
            ticks.add((d.dayOfYear - 1).toFloat() to MONTH_LABELS[m - 1].toString())
        }
        return ticks
    }

    private fun buildMonthDayTicks(monthLen: Int): List<Pair<Float, String>> = listOf(
        1f to "1",
        8f to "8",
        15f to "15",
        22f to "22",
        monthLen.toFloat() to monthLen.toString(),
    )

    private fun convertDistanceKm(km: Double, unit: DistanceDetailUnit): Double = when (unit) {
        DistanceDetailUnit.KM -> km
        DistanceDetailUnit.MI -> km * ResolvedUnits.KM_TO_MILES
        DistanceDetailUnit.AU -> km / KM_PER_AU
        DistanceDetailUnit.LD -> km / KM_PER_LD
    }

    private fun approximateSolarNoonHour(date: LocalDate, lon: Double, tzOffset: Double): Double {
        val rough = 12.0 - (lon / 15.0) + tzOffset
        val pos = SolarEphemeris.getPositionAtHour(date, rough.coerceIn(0.0, 24.0), 0.0, lon, tzOffset)
        return (12.0 - (lon / 15.0) - (pos.eotMinutes / 60.0) + tzOffset).coerceIn(0.0, 24.0)
    }

    private fun sampleSunDay(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
    ): Triple<FloatArray, DoubleArray, DoubleArray> {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val timeline = LocalDayTimeline(date, zone)
        val anchorOffset = timeline.startUtcAnchorOffsetHours
        val n = 289
        val hours = FloatArray(n) { it * (24f / (n - 1)) }
        val alts = DoubleArray(n)
        val dists = DoubleArray(n)
        for (i in 0 until n) {
            val elapsed = timeline.wallClockHourToElapsedHour(hours[i].toDouble())
            val pos = SolarEphemeris.getPositionAtHour(date, elapsed, coordinates.latitude, coordinates.longitude, anchorOffset)
            alts[i] = pos.altitude
            dists[i] = pos.distanceAu
        }
        return Triple(hours, alts, dists)
    }

    private fun sampleMoonDay(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
    ): Triple<FloatArray, FloatArray, DoubleArray> {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val model = LunarEphemeris.createDailyModel(date, coordinates, zone)
        val n = 289
        val hours = FloatArray(n) { it * (24f / (n - 1)) }
        val hoursD = DoubleArray(n) { hours[it].toDouble() }
        val alts = FloatArray(n)
        val azs = FloatArray(n)
        val dists = DoubleArray(n)
        model.fillDailyCurve(hoursD, alts, azs, dists)
        return Triple(hours, alts, dists)
    }

    private fun sampleSunTrajectory(
        date: LocalDate,
        zone: ZoneId,
        coordinates: Coordinates,
        label: String,
    ): TrajectoryCurve {
        val timeline = LocalDayTimeline(date, zone)
        val anchorOffset = timeline.startUtcAnchorOffsetHours
        val n = 241
        val az = FloatArray(n)
        val alt = FloatArray(n)
        for (i in 0 until n) {
            val h = i * (24.0 / (n - 1))
            val elapsed = timeline.wallClockHourToElapsedHour(h)
            val pos = SolarEphemeris.getPositionAtHour(date, elapsed, coordinates.latitude, coordinates.longitude, anchorOffset)
            az[i] = pos.azimuth.toFloat()
            alt[i] = pos.altitude.toFloat()
        }
        return TrajectoryCurve(label, az, alt)
    }

    private fun sampleMoonTrajectory(
        date: LocalDate,
        zone: ZoneId,
        coordinates: Coordinates,
        label: String,
    ): TrajectoryCurve {
        val model = LunarEphemeris.createDailyModel(date, coordinates, zone)
        val n = 241
        val hours = DoubleArray(n) { it * (24.0 / (n - 1)) }
        val alt = FloatArray(n)
        val az = FloatArray(n)
        val dist = DoubleArray(n)
        model.fillDailyCurve(hours, alt, az, dist)
        return TrajectoryCurve(label, az, alt)
    }

    private fun computeLunarDayPeakAltitude(
        date: LocalDate,
        zone: ZoneId,
        coordinates: Coordinates,
    ): Double {
        val model = LunarEphemeris.createDailyModel(date, coordinates, zone)
        val n = 73 // every 20 minutes
        val hours = DoubleArray(n) { it * (24.0 / (n - 1)) }
        val alts = FloatArray(n)
        val azs = FloatArray(n)
        val dists = DoubleArray(n)
        model.fillDailyCurve(hours, alts, azs, dists)
        return (alts.maxOrNull() ?: -90f).toDouble()
    }

    private fun approximateLunarMaxAltitudeDeg(
        date: LocalDate,
        zone: ZoneId,
        coordinates: Coordinates,
    ): Double {
        val tz = date.atTime(12, 0).atZone(zone).offset.totalSeconds / 3600.0
        val t = calculateJulianCentury(date, 12.0, tz)
        val geo = LunarEphemeris.calculateApparentGeocentric(t)
        val decDeg = Math.toDegrees(geo.decRad)
        val geoMaxAltDeg = 90.0 - abs(coordinates.latitude - decDeg)
        val parallaxDeg = Math.toDegrees(asin((EARTH_RADIUS_KM / geo.distanceKm).coerceIn(0.0, 0.1))) *
            cos(Math.toRadians(geoMaxAltDeg.coerceIn(-90.0, 90.0)))
        return (geoMaxAltDeg - parallaxDeg).coerceIn(-90.0, 90.0)
    }

    private fun computeYearlySunNoonMetric(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        conditions: AtmosphericConditions,
        unit: String,
        extractor: (SunMetrics.SunMetricsResult) -> Float,
    ): MetricSeries {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val year = date.year
        val jan1 = LocalDate.of(year, 1, 1)
        val dayCount = jan1.lengthOfYear()
        val x = FloatArray(dayCount) { it.toFloat() }
        val y = FloatArray(dayCount)
        val lon = coordinates.longitude

        for (i in 0 until dayCount) {
            val d = jan1.plusDays(i.toLong())
            val tz = d.atTime(12, 0).atZone(zone).offset.totalSeconds / 3600.0
            val noonH = approximateSolarNoonHour(d, lon, tz)
            val pos = SolarEphemeris.getPositionAtHour(d, noonH, coordinates.latitude, lon, tz)
            val ozone = estimateHistoricalOzone(
                latitude = coordinates.latitude,
                date = d,
                longitude = coordinates.longitude,
                altitudeMeters = coordinates.altitude,
            )
            val aod = estimateRegionalAod550(coordinates.latitude, coordinates.longitude, d)
            val metrics = SunMetrics.calculateMetrics(
                sunElevationDeg = pos.altitude,
                observerAltitudeMeters = coordinates.altitude,
                distanceAu = pos.distanceAu,
                ozoneDU = ozone,
                horizonAltDeg = coordinates.sunApparentHorizonAlt,
                conditions = conditions,
                aod550 = aod,
            )
            y[i] = extractor(metrics)
        }
        val curIdx = (date.dayOfYear - 1).coerceIn(0, dayCount - 1)
        return MetricSeries(
            xValues = x,
            yValues = y,
            minX = 0f,
            maxX = (dayCount - 1).toFloat(),
            currentX = curIdx.toFloat(),
            currentY = y[curIdx],
            xTicks = buildYearMonthTicks(year),
            unit = unit,
        )
    }

    private fun computeYearlyMoonCulminationMetric(
        currentTime: ZonedDateTime,
        coordinates: Coordinates,
        conditions: AtmosphericConditions,
        unit: String,
        extractor: (peakAltDeg: Double, distKm: Double, zdt: ZonedDateTime) -> Float,
    ): MetricSeries {
        val date = currentTime.toLocalDate()
        val zone = currentTime.zone
        val year = date.year
        val jan1 = LocalDate.of(year, 1, 1)
        val dayCount = jan1.lengthOfYear()
        val x = FloatArray(dayCount) { it.toFloat() }
        val y = FloatArray(dayCount)

        for (i in 0 until dayCount) {
            val d = jan1.plusDays(i.toLong())
            val zdt = d.atTime(12, 0).atZone(zone)
            val tz = zdt.offset.totalSeconds / 3600.0
            val t = calculateJulianCentury(d, 12.0, tz)
            val geo = LunarEphemeris.calculateApparentGeocentric(t)
            val decDeg = Math.toDegrees(geo.decRad)
            val geoMaxAlt = 90.0 - abs(coordinates.latitude - decDeg)
            val parallax = Math.toDegrees(asin((EARTH_RADIUS_KM / geo.distanceKm).coerceIn(0.0, 0.1))) *
                cos(Math.toRadians(geoMaxAlt.coerceIn(-90.0, 90.0)))
            val peakAlt = (geoMaxAlt - parallax).coerceIn(-90.0, 90.0)
            y[i] = extractor(peakAlt, geo.distanceKm, zdt)
        }
        val curIdx = (date.dayOfYear - 1).coerceIn(0, dayCount - 1)
        return MetricSeries(
            xValues = x,
            yValues = y,
            minX = 0f,
            maxX = (dayCount - 1).toFloat(),
            currentX = curIdx.toFloat(),
            currentY = y[curIdx],
            xTicks = buildYearMonthTicks(year),
            unit = unit,
        )
    }

    private fun computeMoonPeakMetricsAt(
        peakAltDeg: Double,
        distKm: Double,
        zdt: ZonedDateTime,
        coordinates: Coordinates,
        conditions: AtmosphericConditions,
    ): MoonMetrics.LunarMetricsResult {
        val globalLux = FloatArray(1)
        val directLux = FloatArray(1)
        val shadow = FloatArray(1)
        val directCt = FloatArray(1)
        val airMass = FloatArray(1)
        MoonMetrics.calculateMetrics(
            date = zdt.toLocalDate(),
            hoursCalc = doubleArrayOf(12.0),
            zoneId = zdt.zone,
            moonElevationsDeg = floatArrayOf(peakAltDeg.toFloat()),
            distancesKm = doubleArrayOf(distKm),
            observerAltitudeMeters = coordinates.altitude,
            horizonAltDeg = coordinates.moonApparentHorizonAlt,
            outIlluminance = globalLux,
            outShadowRatio = shadow,
            outColorTemp = directCt,
            outAirMass = airMass,
            outDirectIlluminance = directLux,
            conditions = conditions,
        )
        val smoothSin = SunMetrics.smoothDiffuseSinElev(sin(Math.toRadians(peakAltDeg)))
        val physK = directCt[0].toDouble()
        val perceivedK = if (physK.isFinite() && globalLux[0] > 0f) {
            MoonMetrics.computePerceivedColorTempKelvin(
                physicalColorTempKelvin = physK,
                illuminanceLux = globalLux[0].toDouble(),
                landscapeReflectance = conditions.effectiveLunarReflectance(smoothSin),
            )
        } else {
            Double.NaN
        }
        return MoonMetrics.LunarMetricsResult(
            illuminationPercent = 0.0,
            isWaxing = true,
            ageDays = 0.0,
            phase = MoonMetrics.LunarPhase.FULL_MOON,
            distanceKm = distKm,
            angularDiameterDegrees = 0.5,
            isSupermoon = false,
            illuminanceLux = globalLux[0].toDouble(),
            directIlluminanceLux = directLux[0].toDouble(),
            globalIlluminanceLux = globalLux[0].toDouble(),
            shadowRatio = shadow[0].toDouble(),
            airMass = airMass[0].toDouble(),
            colorTempKelvin = physK,
            perceivedColorTempKelvin = perceivedK,
        )
    }

    private fun interpolateAt(x: FloatArray, y: FloatArray, targetX: Float): Float {
        if (x.isEmpty() || y.isEmpty()) return Float.NaN
        if (targetX <= x.first()) return y.first()
        if (targetX >= x.last()) return y.last()
        var lo = 0
        var hi = x.lastIndex
        while (lo + 1 < hi) {
            val mid = (lo + hi) ushr 1
            if (x[mid] <= targetX) lo = mid else hi = mid
        }
        val y0 = y[lo]
        val y1 = y[hi]
        if (!y0.isFinite()) return y1
        if (!y1.isFinite()) return y0
        val dx = x[hi] - x[lo]
        if (dx == 0f) return y0
        val f = ((targetX - x[lo]) / dx).coerceIn(0f, 1f)
        return y0 + f * (y1 - y0)
    }

    private fun calculateJulianDayUtc(date: LocalDate, decimalHour: Double, tzOffsetHours: Double): Double {
        var y = date.year
        var m = date.monthValue
        if (m <= 2) {
            y -= 1
            m += 12
        }
        val a = y / 100
        val b = 2 - a + (a / 4)
        val jdMidnight = floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + date.dayOfMonth + b - 1524.5
        return jdMidnight + ((decimalHour - tzOffsetHours) / 24.0)
    }

    private fun calculateJulianCentury(date: LocalDate, decimalHour: Double, tzOffsetHours: Double): Double {
        val jd = calculateJulianDayUtc(date, decimalHour, tzOffsetHours)
        val deltaT = calculateDeltaT(date.year, date.monthValue)
        return (jd + deltaT / 86400.0 - 2451545.0) / 36525.0
    }
}

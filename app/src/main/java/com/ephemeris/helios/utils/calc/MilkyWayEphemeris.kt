package com.ephemeris.helios.utils.calc

import com.ephemeris.helios.utils.location.Coordinates
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/**
 * Astronomical ephemeris for the Milky Way Galactic Center (Sagittarius A*, ICRS J2000.0).
 *
 * Uses Jean Meeus (*Astronomical Algorithms*, 2nd ed.):
 * - Chapter 21 (Eqs. 21.2–21.4): Rigorous equatorial precession from J2000.0 to epoch of date.
 * - Chapter 22 & 23 (Eq. 23.1): Full 63-term IAU 1980 Nutation and Laskar True Obliquity.
 * - Chapter 12 (Eq. 12.4) & Chapter 13: Greenwich Apparent Sidereal Time and horizontal coordinates.
 */
object MilkyWayEphemeris {

    /** Sagittarius A* right ascension (ICRS J2000.0): 17h 45m 40.04s = 266.416833°. */
    const val GALACTIC_CENTER_RA_J2000_DEG = (17.0 + 45.0 / 60.0 + 40.04 / 3600.0) * 15.0

    /** Sagittarius A* declination (ICRS J2000.0): -29° 00' 28.1" = -29.007806°. */
    const val GALACTIC_CENTER_DEC_J2000_DEG = -(29.0 + 28.1 / 3600.0)

    /** Standard star rise/set geometric horizon altitude (34' refraction). */
    const val ALT_HORIZON_DEG = -0.5667

    /** Astronomical twilight threshold (true dark sky). */
    const val ASTRONOMICAL_NIGHT_SUN_ALT_DEG = -18.0

    /** Minimum core altitude considered well clear of horizon haze for prime imaging. */
    const val CORE_CLEAR_ALT_DEG = 10.0

    /** Moonlight illumination threshold above which a risen Moon washes out Milky Way detail. */
    const val MOON_INTERFERENCE_ILLUM_PERCENT = 18.0

    enum class VisibilityQuality {
        /** Astronomical dark sky, core >= 10° high, and moonless for at least part of the window. */
        PRIME,
        /** Astronomical dark sky, core above horizon (< 10°), and moonless. */
        LOW_CORE,
        /** Astronomical dark sky with core above horizon, but bright Moon is also above the horizon. */
        MOONLIT,
        /** Core never rises above the horizon from this latitude (lat > ~61° N). */
        NEVER_RISES,
        /** Core is up during daytime / twilight only, or no astronomical night occurs on this date. */
        NOT_VISIBLE_IN_DARK_SKY,
    }

    data class GalacticCenterPosition(
        val altitude: Double,
        val azimuth: Double,
        val rightAscensionDeg: Double,
        val declinationDeg: Double,
    )

    data class MilkyWayWindow(
        val startHour: Double,
        val endHour: Double,
        val durationHours: Double,
        val peakHour: Double,
        val peakAltitude: Double,
        val peakAzimuth: Double,
        val startAzimuth: Double,
        val endAzimuth: Double,
        val moonlessStartHour: Double?,
        val moonlessEndHour: Double?,
        val moonlessDurationHours: Double,
        val quality: VisibilityQuality,
    ) {
        val isFullyMoonless: Boolean
            get() = moonlessDurationHours >= (durationHours - 0.08).coerceAtLeast(0.0) && moonlessDurationHours > 0.0

        val isPartiallyMoonless: Boolean
            get() = moonlessDurationHours > 0.08 && !isFullyMoonless
    }

    data class DailyVisibility(
        val windows: List<MilkyWayWindow>,
        val overallQuality: VisibilityQuality,
        val coreRiseHour: Double?,
        val coreCulminationHour: Double?,
        val coreCulminationAltitude: Double,
        val coreSetHour: Double?,
        val hasAstronomicalNight: Boolean,
        val coreNeverRises: Boolean,
    )

    private data class ApparentEquatorial(
        val raDeg: Double,
        val decDeg: Double,
        val deltaPsiDeg: Double,
        val trueObliquityDeg: Double,
    )

    private fun normalize360(deg: Double): Double {
        val m = deg % 360.0
        return if (m < 0.0) m + 360.0 else m
    }

    private fun julianDayUt(date: LocalDate, utcDecimalHour: Double): Double {
        var y = date.year
        var m = date.monthValue
        val d = date.dayOfMonth + utcDecimalHour / 24.0
        if (m <= 2) {
            y -= 1
            m += 12
        }
        val a = floor(y / 100.0)
        val b = 2.0 - a + floor(a / 4.0)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + d + b - 1524.5
    }

    private fun precessAndNutateGalacticCenter(jde: Double): ApparentEquatorial {
        val t = (jde - 2451545.0) / 36525.0
        val t2 = t * t
        val t3 = t2 * t

        // Meeus Chapter 21, Eqs. 21.2–21.4 (from J2000.0 to epoch T)
        val zetaRad = Math.toRadians((2306.2181 * t + 0.30188 * t2 + 0.017998 * t3) / 3600.0)
        val zRad = Math.toRadians((2306.2181 * t + 1.09468 * t2 + 0.018203 * t3) / 3600.0)
        val thetaRad = Math.toRadians((2004.3109 * t - 0.42665 * t2 - 0.041833 * t3) / 3600.0)

        val ra0 = Math.toRadians(GALACTIC_CENTER_RA_J2000_DEG)
        val dec0 = Math.toRadians(GALACTIC_CENTER_DEC_J2000_DEG)

        val a = cos(dec0) * sin(ra0 + zetaRad)
        val b = cos(thetaRad) * cos(dec0) * cos(ra0 + zetaRad) - sin(thetaRad) * sin(dec0)
        val c = sin(thetaRad) * cos(dec0) * cos(ra0 + zetaRad) + cos(thetaRad) * sin(dec0)

        val raMeanRad = atan2(a, b) + zRad
        val decMeanRad = asin(c.coerceIn(-1.0, 1.0))

        val nutation = calculateNutation(t)
        val trueObliqDeg = calculateTrueObliquityDeg(t, nutation.deltaEpsDeg)
        val epsRad = Math.toRadians(trueObliqDeg)

        // Meeus Chapter 23, Eq. 23.1: Nutation in RA and Dec
        val deltaRaDeg = (cos(epsRad) + sin(epsRad) * sin(raMeanRad) * tan(decMeanRad)) * nutation.deltaPsiDeg -
            (cos(raMeanRad) * tan(decMeanRad)) * nutation.deltaEpsDeg
        val deltaDecDeg = (sin(epsRad) * cos(raMeanRad)) * nutation.deltaPsiDeg +
            sin(raMeanRad) * nutation.deltaEpsDeg

        val raAppDeg = normalize360(Math.toDegrees(raMeanRad) + deltaRaDeg)
        val decAppDeg = (Math.toDegrees(decMeanRad) + deltaDecDeg).coerceIn(-90.0, 90.0)

        return ApparentEquatorial(
            raDeg = raAppDeg,
            decDeg = decAppDeg,
            deltaPsiDeg = nutation.deltaPsiDeg,
            trueObliquityDeg = trueObliqDeg,
        )
    }

    private fun toHorizontal(
        eq: ApparentEquatorial,
        jdUt: Double,
        latDeg: Double,
        lonDeg: Double,
    ): GalacticCenterPosition {
        val tu = (jdUt - 2451545.0) / 36525.0
        val gmstDeg = normalize360(
            280.46061837 +
                360.98564736629 * (jdUt - 2451545.0) +
                0.000387933 * tu * tu -
                (tu * tu * tu) / 38710000.0
        )
        val gastDeg = normalize360(gmstDeg + eq.deltaPsiDeg * cos(Math.toRadians(eq.trueObliquityDeg)))
        val lhaRad = Math.toRadians(normalize360(gastDeg + lonDeg - eq.raDeg))

        val latRad = Math.toRadians(latDeg)
        val decRad = Math.toRadians(eq.decDeg)

        val sinAlt = (sin(latRad) * sin(decRad) + cos(latRad) * cos(decRad) * cos(lhaRad)).coerceIn(-1.0, 1.0)
        val altDeg = Math.toDegrees(asin(sinAlt))

        val azFromSouthRad = atan2(
            sin(lhaRad),
            cos(lhaRad) * sin(latRad) - tan(decRad) * cos(latRad),
        )
        val azDeg = normalize360(Math.toDegrees(azFromSouthRad) + 180.0)

        return GalacticCenterPosition(
            altitude = altDeg,
            azimuth = azDeg,
            rightAscensionDeg = eq.raDeg,
            declinationDeg = eq.decDeg,
        )
    }

    /**
     * Computes the Galactic Center's apparent horizontal position at [zonedDateTime] for [coordinates].
     */
    fun calculatePosition(
        zonedDateTime: ZonedDateTime,
        coordinates: Coordinates,
    ): GalacticCenterPosition {
        val localHour = zonedDateTime.hour +
            zonedDateTime.minute / 60.0 +
            zonedDateTime.second / 3600.0 +
            zonedDateTime.nano / 3_600_000_000_000.0
        val tzOffsetHours = zonedDateTime.offset.totalSeconds / 3600.0
        val jdUt = julianDayUt(zonedDateTime.toLocalDate(), localHour - tzOffsetHours)
        val deltaTDays = calculateDeltaT(zonedDateTime.year, zonedDateTime.monthValue) / 86400.0
        val eq = precessAndNutateGalacticCenter(jdUt + deltaTDays)
        return toHorizontal(eq, jdUt, coordinates.latitude, coordinates.longitude)
    }

    /**
     * Computes daily Milky Way Galactic Center visibility windows on [date] in [zoneId].
     *
     * Optional [sunAltitudeAtWallHour] and [moonAltitudeAtWallHour] samplers allow callers that
     * already have daily altitude curves cached to evaluate in O(1) per sample.
     */
    fun calculateDailyVisibility(
        date: LocalDate,
        zoneId: ZoneId,
        coordinates: Coordinates,
        moonIlluminationPercent: Double,
        sunAltitudeAtWallHour: ((Double) -> Double)? = null,
        moonAltitudeAtWallHour: ((Double) -> Double)? = null,
    ): DailyVisibility {
        val timeline = LocalDayTimeline(date, zoneId)
        val totalElapsedHours = timeline.durationHours

        // Precession/nutation changes < 0.05" across 24 hours; compute once at local noon.
        val noonUtcHour = (totalElapsedHours * 0.5) - timeline.startUtcAnchorOffsetHours
        val jdNoonUt = julianDayUt(date, noonUtcHour)
        val deltaTDays = calculateDeltaT(date.year, date.monthValue) / 86400.0
        val eq = precessAndNutateGalacticCenter(jdNoonUt + deltaTDays)

        val stepMinutes = 2.0
        val steps = (totalElapsedHours * 60.0 / stepMinutes).toInt().coerceAtLeast(1)

        var maxCoreAlt = Double.NEGATIVE_INFINITY
        var culminationElapsed: Double? = null
        var riseElapsed: Double? = null
        var setElapsed: Double? = null
        var hasDarkSky = false

        val sampleElapsed = DoubleArray(steps + 1)
        val sampleWall = DoubleArray(steps + 1)
        val sampleGcAlt = DoubleArray(steps + 1)
        val sampleGcAz = DoubleArray(steps + 1)
        val sampleVisible = BooleanArray(steps + 1)
        val sampleMoonless = BooleanArray(steps + 1)

        val moonBrightEnoughToInterfere = moonIlluminationPercent > MOON_INTERFERENCE_ILLUM_PERCENT

        for (i in 0..steps) {
            val elapsed = (i * stepMinutes / 60.0).coerceAtMost(totalElapsedHours)
            val wall = timeline.elapsedHourToWallClockHour(elapsed)
            val utcHour = elapsed - timeline.startUtcAnchorOffsetHours
            val jdUt = julianDayUt(date, utcHour)
            val gc = toHorizontal(eq, jdUt, coordinates.latitude, coordinates.longitude)

            val sampleTime by lazy { timeline.elapsedHourToZonedDateTime(elapsed) }
            val sunAlt = sunAltitudeAtWallHour?.invoke(wall) ?: SolarEphemeris.calculatePosition(
                time = sampleTime,
                coordinates = coordinates,
            ).altitude

            val moonAlt = moonAltitudeAtWallHour?.invoke(wall) ?: LunarEphemeris.calculatePosition(
                time = sampleTime,
                coordinates = coordinates,
            ).altitude

            sampleElapsed[i] = elapsed
            sampleWall[i] = wall
            sampleGcAlt[i] = gc.altitude
            sampleGcAz[i] = gc.azimuth

            if (gc.altitude > maxCoreAlt) {
                maxCoreAlt = gc.altitude
                culminationElapsed = elapsed
            }
            if (i > 0) {
                val prevAlt = sampleGcAlt[i - 1]
                if (prevAlt < ALT_HORIZON_DEG && gc.altitude >= ALT_HORIZON_DEG && riseElapsed == null) {
                    val frac = (ALT_HORIZON_DEG - prevAlt) / (gc.altitude - prevAlt).coerceAtLeast(1e-9)
                    riseElapsed = sampleElapsed[i - 1] + frac * (elapsed - sampleElapsed[i - 1])
                }
                if (prevAlt >= ALT_HORIZON_DEG && gc.altitude < ALT_HORIZON_DEG && setElapsed == null) {
                    val frac = (prevAlt - ALT_HORIZON_DEG) / (prevAlt - gc.altitude).coerceAtLeast(1e-9)
                    setElapsed = sampleElapsed[i - 1] + frac * (elapsed - sampleElapsed[i - 1])
                }
            }

            val isDark = sunAlt <= ASTRONOMICAL_NIGHT_SUN_ALT_DEG
            if (isDark) hasDarkSky = true

            val isVisible = isDark && gc.altitude >= ALT_HORIZON_DEG
            sampleVisible[i] = isVisible
            sampleMoonless[i] = isVisible && (!moonBrightEnoughToInterfere || moonAlt < coordinates.moonApparentHorizonAlt)
        }

        val coreNeverRises = maxCoreAlt < ALT_HORIZON_DEG

        // Extract contiguous dark-sky Galactic Center visibility windows
        val windows = mutableListOf<MilkyWayWindow>()
        var idx = 0
        while (idx <= steps) {
            if (!sampleVisible[idx]) {
                idx++
                continue
            }
            val startIdx = idx
            while (idx + 1 <= steps && sampleVisible[idx + 1]) {
                idx++
            }
            val endIdx = idx
            val duration = (sampleElapsed[endIdx] - sampleElapsed[startIdx]).coerceAtLeast(0.0)
            // Ignore tiny < 8 minute horizon-grazing blips
            if (duration >= 8.0 / 60.0) {
                var peakIdx = startIdx
                for (k in startIdx..endIdx) {
                    if (sampleGcAlt[k] > sampleGcAlt[peakIdx]) {
                        peakIdx = k
                    }
                }

                // Longest contiguous moonless sub-interval inside this window
                var bestMlStart = -1
                var bestMlEnd = -1
                var totalMoonlessHours = 0.0
                var k = startIdx
                while (k <= endIdx) {
                    if (!sampleMoonless[k]) {
                        k++
                        continue
                    }
                    val mlS = k
                    while (k + 1 <= endIdx && sampleMoonless[k + 1]) {
                        k++
                    }
                    val mlE = k
                    val mlDur = (sampleElapsed[mlE] - sampleElapsed[mlS]).coerceAtLeast(0.0)
                    totalMoonlessHours += mlDur
                    if (bestMlStart == -1 || (mlE - mlS) > (bestMlEnd - bestMlStart)) {
                        bestMlStart = mlS
                        bestMlEnd = mlE
                    }
                    k++
                }

                val peakAlt = sampleGcAlt[peakIdx]
                val hasUsefulMoonless = totalMoonlessHours >= 10.0 / 60.0
                val quality = when {
                    !hasUsefulMoonless -> VisibilityQuality.MOONLIT
                    peakAlt >= CORE_CLEAR_ALT_DEG -> VisibilityQuality.PRIME
                    else -> VisibilityQuality.LOW_CORE
                }

                windows += MilkyWayWindow(
                    startHour = sampleWall[startIdx],
                    endHour = sampleWall[endIdx],
                    durationHours = duration,
                    peakHour = sampleWall[peakIdx],
                    peakAltitude = peakAlt,
                    peakAzimuth = sampleGcAz[peakIdx],
                    startAzimuth = sampleGcAz[startIdx],
                    endAzimuth = sampleGcAz[endIdx],
                    moonlessStartHour = if (bestMlStart >= 0 && hasUsefulMoonless) sampleWall[bestMlStart] else null,
                    moonlessEndHour = if (bestMlEnd >= 0 && hasUsefulMoonless) sampleWall[bestMlEnd] else null,
                    moonlessDurationHours = totalMoonlessHours,
                    quality = quality,
                )
            }
            idx++
        }

        val overallQuality = when {
            coreNeverRises -> VisibilityQuality.NEVER_RISES
            windows.isEmpty() -> VisibilityQuality.NOT_VISIBLE_IN_DARK_SKY
            windows.any { it.quality == VisibilityQuality.PRIME } -> VisibilityQuality.PRIME
            windows.any { it.quality == VisibilityQuality.LOW_CORE } -> VisibilityQuality.LOW_CORE
            else -> VisibilityQuality.MOONLIT
        }

        return DailyVisibility(
            windows = windows,
            overallQuality = overallQuality,
            coreRiseHour = riseElapsed?.let(timeline::elapsedHourToWallClockHour),
            coreCulminationHour = culminationElapsed?.let(timeline::elapsedHourToWallClockHour),
            coreCulminationAltitude = maxCoreAlt,
            coreSetHour = setElapsed?.let(timeline::elapsedHourToWallClockHour),
            hasAstronomicalNight = hasDarkSky,
            coreNeverRises = coreNeverRises,
        )
    }
}

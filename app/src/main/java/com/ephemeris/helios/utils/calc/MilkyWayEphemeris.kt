package com.ephemeris.helios.utils.calc

import com.ephemeris.helios.utils.location.Coordinates
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/**
 * Full-precision Milky Way & Galactic Center (Sagittarius A*, ICRS J2000.0) ephemeris engine.
 *
 * Implements Jean Meeus (*Astronomical Algorithms*, 2nd ed.):
 * - **Chapter 21 (Eqs. 21.2–21.4):** Rigorous equatorial precession from J2000.0 to epoch of date.
 * - **Chapter 22 & 23 (Eqs. 23.1–23.3):** Full 63-term IAU 1980 Nutation, Laskar 10th-order True
 *   Obliquity, and annual stellar aberration ($\kappa = 20.49552''$).
 * - **Chapter 12 (Eq. 12.4) & Chapter 13:** Greenwich Apparent Sidereal Time, horizontal
 *   coordinates, observer elevation horizon dip, and sub-minute bisection / golden-section root
 *   finding for rise, culmination, and set.
 * - **IAU Galactic Coordinate Transform (J2000.0 / Hipparcos):** Full 360° Galactic Plane band
 *   geometry, arch apex & horizon feet azimuths, core inclination/tilt angle, Moon-to-core
 *   angular separation, annual Milky Way season & New Moon calendar, and daily chart curves.
 */
object MilkyWayEphemeris {

    /** Sagittarius A* right ascension (ICRS J2000.0): 17h 45m 40.04s = 266.416833°. */
    const val GALACTIC_CENTER_RA_J2000_DEG = (17.0 + 45.0 / 60.0 + 40.04 / 3600.0) * 15.0

    /** Sagittarius A* declination (ICRS J2000.0): -29° 00' 28.1" = -29.007806°. */
    const val GALACTIC_CENTER_DEC_J2000_DEG = -(29.0 + 28.1 / 3600.0)

    /** IAU / Hipparcos J2000.0 North Galactic Pole & Galactic Longitude of North Celestial Pole. */
    private const val NGP_RA_J2000_DEG = 192.85948
    private const val NGP_DEC_J2000_DEG = 27.12825
    private const val GAL_LON_NCP_DEG = 122.93192

    /** Constant of annual aberration in arcseconds (IAU 1976 / Meeus Ch. 23). */
    private const val ABERRATION_KAPPA_DEG = 20.49552 / 3600.0

    /** Standard star rise/set geometric horizon altitude (34' refraction). */
    const val ALT_HORIZON_DEG = -0.5667

    /** Astronomical twilight threshold (true dark sky). */
    const val ASTRONOMICAL_NIGHT_SUN_ALT_DEG = -18.0

    /** Minimum core altitude considered well clear of horizon haze for prime imaging. */
    const val CORE_CLEAR_ALT_DEG = 10.0

    /** Minimum core altitude used when delineating the annual Milky Way photography season. */
    const val SEASON_MIN_CORE_ALT_DEG = 5.0

    /** Moonlight illumination threshold above which a risen Moon washes out Milky Way detail. */
    const val MOON_INTERFERENCE_ILLUM_PERCENT = 18.0

    /** Angular separation threshold where even a thinner crescent (`10–18%`) degrades core contrast. */
    const val MOON_CLOSE_SEPARATION_DEG = 45.0

    private const val GOLDEN_RATIO_CONJ = 0.6180339887498949

    enum class VisibilityQuality {
        /** Astronomical dark sky, core >= 10° high, and moonless for at least part of the window. */
        PRIME,
        /** Astronomical dark sky, core above horizon (< 10°), and moonless. */
        LOW_CORE,
        /** Astronomical dark sky with core above horizon, but moonlight washes out core contrast. */
        MOONLIT,
        /** Core never rises above the horizon from this latitude (lat > ~61° N). */
        NEVER_RISES,
        /** Core is up during daytime / twilight only, or no astronomical night occurs on this date. */
        NOT_VISIBLE_IN_DARK_SKY,
    }

    enum class ArchShape(val label: String) {
        LOW_ARCH("Low Arch"),
        IDEAL_ARCH("Classic Arch"),
        HIGH_ARCH("High Arch"),
        OVERHEAD("Overhead Band"),
        BELOW_HORIZON("Below Horizon"),
    }

    data class GalacticCenterPosition(
        val altitude: Double,
        val azimuth: Double,
        val rightAscensionDeg: Double,
        val declinationDeg: Double,
    )

    /**
     * A sampled sky-dome point along the Milky Way Galactic Plane ($b = 0^\circ$),
     * directly usable for 3D Compass, AR Mode, and sky map overlays.
     */
    data class GalacticBandPoint(
        val galacticLonDeg: Double,
        val altitudeDeg: Double,
        val azimuthDeg: Double,
        val isCoreRegion: Boolean,
        val isAboveHorizon: Boolean,
    )

    /**
     * Full Milky Way arch & core orientation geometry at a given instant and observer location.
     */
    data class ArchGeometry(
        val corePosition: GalacticCenterPosition,
        /** unsigned inclination of the Galactic Plane at Sgr A* relative to the horizon (`0°` flat .. `90°` vertical). */
        val coreTiltDeg: Double,
        /** Signed inclination (`-90°..+90°`) indicating whether the band leans left or right on the sky. */
        val coreTiltSignedDeg: Double,
        /** Highest altitude reached by any point of the Galactic Plane above the horizon. */
        val apexAltitudeDeg: Double,
        val apexAzimuthDeg: Double,
        val apexGalacticLonDeg: Double,
        /** Azimuths where the Galactic Plane meets the observer's horizon on either side of the apex. */
        val leftFootAzimuthDeg: Double?,
        val rightFootAzimuthDeg: Double?,
        /** Angular azimuth span along the horizon between both feet (`0°..180°`). */
        val archSpanDeg: Double?,
        val shape: ArchShape,
        /** Full 360° Galactic Plane points (`b = 0°`) projected to local `(altitude, azimuth)`. */
        val bandPoints: List<GalacticBandPoint>,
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
        /** Core tilt (`0°` flat .. `90°` vertical) at [peakHour]. */
        val coreTiltAtPeakDeg: Double = 0.0,
        /** Galactic Plane arch apex altitude at [peakHour]. */
        val archApexAtPeakDeg: Double = 0.0,
        /** Arch shape classification at [peakHour]. */
        val archShapeAtPeak: ArchShape = ArchShape.BELOW_HORIZON,
        /** Minimum angular separation (degrees) between Moon and Sgr A* while both are above horizon, or `null` if Moon never interferes. */
        val minMoonSeparationDeg: Double? = null,
        /** Angular separation (degrees) between Moon and Sgr A* at [peakHour] (always computed when Moon position is available). */
        val moonSeparationAtPeakDeg: Double? = null,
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
        val coreRiseAzimuth: Double?,
        val coreCulminationHour: Double?,
        val coreCulminationAltitude: Double,
        val coreCulminationAzimuth: Double?,
        val coreSetHour: Double?,
        val coreSetAzimuth: Double?,
        val hasAstronomicalNight: Boolean,
        val coreNeverRises: Boolean,
    )

    data class BestMilkyWayNight(
        val date: LocalDate,
        val moonIlluminationPercent: Double,
        val peakCoreAltitudeDeg: Double,
        val darkMoonlessHours: Double,
        val archApexAtPeakDeg: Double,
    )

    data class SeasonInfo(
        val year: Int,
        val seasonStartDate: LocalDate?,
        val seasonEndDate: LocalDate?,
        val peakSeasonDate: LocalDate?,
        val coreNeverRises: Boolean,
        val bestNewMoonNights: List<BestMilkyWayNight>,
    ) {
        fun isInSeason(date: LocalDate): Boolean {
            val start = seasonStartDate ?: return false
            val end = seasonEndDate ?: return false
            return !date.isBefore(start) && !date.isAfter(end)
        }
    }

    /**
     * Precomputed daily elevation, azimuth, core tilt, and arch apex arrays ready for future
     * Milky Way charts (mirrors Helios's Sun/Moon daily curve structure).
     */
    data class DailyCurve(
        val timeHours: FloatArray,
        val altitudes: FloatArray,
        val azimuths: FloatArray,
        val coreTilts: FloatArray,
        val archApexAltitudes: FloatArray,
        val isDarkSky: BooleanArray,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is DailyCurve) return false
            return timeHours.contentEquals(other.timeHours) &&
                altitudes.contentEquals(other.altitudes) &&
                azimuths.contentEquals(other.azimuths) &&
                coreTilts.contentEquals(other.coreTilts) &&
                archApexAltitudes.contentEquals(other.archApexAltitudes) &&
                isDarkSky.contentEquals(other.isDarkSky)
        }

        override fun hashCode(): Int {
            var result = timeHours.contentHashCode()
            result = 31 * result + altitudes.contentHashCode()
            result = 31 * result + azimuths.contentHashCode()
            result = 31 * result + coreTilts.contentHashCode()
            result = 31 * result + archApexAltitudes.contentHashCode()
            result = 31 * result + isDarkSky.contentHashCode()
            return result
        }
    }

    private data class EpochReductionParams(
        val zetaRad: Double,
        val zRad: Double,
        val thetaRad: Double,
        val deltaPsiDeg: Double,
        val deltaEpsDeg: Double,
        val trueObliqDeg: Double,
        val epsRad: Double,
        val sunTrueLonRad: Double,
        val earthEcc: Double,
        val earthPerihelionRad: Double,
    )

    private data class ApparentEquatorial(
        val raDeg: Double,
        val decDeg: Double,
    )

    private fun normalize360(deg: Double): Double {
        val m = deg % 360.0
        return if (m < 0.0) m + 360.0 else m
    }

    private fun normalizeSigned180(deg: Double): Double {
        val m = ((deg + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        return m
    }

    private fun apparentHorizonDeg(coordinates: Coordinates): Double =
        ALT_HORIZON_DEG - coordinates.horizonDipDeg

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

    /**
     * Precomputes epoch-of-date precession, nutation, true obliquity, and annual-aberration solar
     * parameters once per instant (or once per calendar day — changes `< 0.1"` over 24 hours).
     */
    private fun computeEpochParams(jde: Double): EpochReductionParams {
        val t = (jde - 2451545.0) / 36525.0
        val t2 = t * t
        val t3 = t2 * t

        // Meeus Chapter 21, Eqs. 21.2–21.4 (from J2000.0 to epoch T)
        val zetaRad = Math.toRadians((2306.2181 * t + 0.30188 * t2 + 0.017998 * t3) / 3600.0)
        val zRad = Math.toRadians((2306.2181 * t + 1.09468 * t2 + 0.018203 * t3) / 3600.0)
        val thetaRad = Math.toRadians((2004.3109 * t - 0.42665 * t2 - 0.041833 * t3) / 3600.0)

        val nutation = calculateNutation(t)
        val trueObliqDeg = calculateTrueObliquityDeg(t, nutation.deltaEpsDeg)
        val epsRad = Math.toRadians(trueObliqDeg)

        // Meeus Chapter 25 low-precision true solar longitude (accurate to ~0.001°, more than
        // sufficient for the 20.5" annual aberration term where 0.01° error is < 0.004")
        val l0 = normalize360(280.46646 + 36000.76983 * t + 0.0003032 * t2)
        val mDeg = normalize360(357.52911 + 35999.05029 * t - 0.0001537 * t2)
        val mRad = Math.toRadians(mDeg)
        val cDeg = (1.914602 - 0.004817 * t - 0.000014 * t2) * sin(mRad) +
            (0.019993 - 0.000101 * t) * sin(2.0 * mRad) +
            0.000289 * sin(3.0 * mRad)
        val sunTrueLonRad = Math.toRadians(normalize360(l0 + cDeg))
        val earthEcc = 0.016708634 - 0.000042037 * t - 0.0000001267 * t2
        val earthPerihelionRad = Math.toRadians(102.93735 + 1.71946 * t + 0.00046 * t2)

        return EpochReductionParams(
            zetaRad = zetaRad,
            zRad = zRad,
            thetaRad = thetaRad,
            deltaPsiDeg = nutation.deltaPsiDeg,
            deltaEpsDeg = nutation.deltaEpsDeg,
            trueObliqDeg = trueObliqDeg,
            epsRad = epsRad,
            sunTrueLonRad = sunTrueLonRad,
            earthEcc = earthEcc,
            earthPerihelionRad = earthPerihelionRad,
        )
    }

    /**
     * Reduces any J2000.0 ICRS `(raJ2000Deg, decJ2000Deg)` to apparent equatorial coordinates of date
     * applying Meeus Ch. 21 precession, Ch. 22–23 nutation, and Ch. 23 annual stellar aberration.
     */
    private fun reduceJ2000ToApparent(
        raJ2000Deg: Double,
        decJ2000Deg: Double,
        params: EpochReductionParams,
    ): ApparentEquatorial {
        val ra0 = Math.toRadians(raJ2000Deg)
        val dec0 = Math.toRadians(decJ2000Deg)

        val a = cos(dec0) * sin(ra0 + params.zetaRad)
        val b = cos(params.thetaRad) * cos(dec0) * cos(ra0 + params.zetaRad) - sin(params.thetaRad) * sin(dec0)
        val c = sin(params.thetaRad) * cos(dec0) * cos(ra0 + params.zetaRad) + cos(params.thetaRad) * sin(dec0)

        val raMeanRad = atan2(a, b) + params.zRad
        val decMeanRad = asin(c.coerceIn(-1.0, 1.0))

        val sinRa = sin(raMeanRad)
        val cosRa = cos(raMeanRad)
        val sinDec = sin(decMeanRad)
        val cosDec = cos(decMeanRad).coerceAtLeast(1e-6)
        val tanDec = sinDec / cosDec
        val sinEps = sin(params.epsRad)
        val cosEps = cos(params.epsRad)
        val tanEps = tan(params.epsRad)

        // Meeus Chapter 23, Eq. 23.1: Nutation in RA and Dec
        val deltaRaNutDeg = (cosEps + sinEps * sinRa * tanDec) * params.deltaPsiDeg -
            (cosRa * tanDec) * params.deltaEpsDeg
        val deltaDecNutDeg = (sinEps * cosRa) * params.deltaPsiDeg +
            sinRa * params.deltaEpsDeg

        // Meeus Chapter 23, Eqs. 23.2–23.3: Annual stellar aberration
        val sinSun = sin(params.sunTrueLonRad)
        val cosSun = cos(params.sunTrueLonRad)
        val sinPi = sin(params.earthPerihelionRad)
        val cosPi = cos(params.earthPerihelionRad)
        val k = ABERRATION_KAPPA_DEG
        val ek = params.earthEcc * k

        val deltaRaAberDeg = -k * (cosRa * cosSun * cosEps + sinRa * sinSun) / cosDec +
            ek * (cosRa * cosPi * cosEps + sinRa * sinPi) / cosDec
        val deltaDecAberDeg = -k * (cosSun * cosEps * (tanEps * cosDec - sinRa * sinDec) + cosRa * sinDec * sinSun) +
            ek * (cosPi * cosEps * (tanEps * cosDec - sinRa * sinDec) + cosRa * sinDec * sinPi)

        val raAppDeg = normalize360(Math.toDegrees(raMeanRad) + deltaRaNutDeg + deltaRaAberDeg)
        val decAppDeg = (Math.toDegrees(decMeanRad) + deltaDecNutDeg + deltaDecAberDeg).coerceIn(-90.0, 90.0)
        return ApparentEquatorial(raDeg = raAppDeg, decDeg = decAppDeg)
    }

    /**
     * Converts Galactic coordinates `(galacticLonDeg, galacticLatDeg)` to ICRS J2000.0 equatorial
     * `(raDeg, decDeg)` using the IAU / Hipparcos galactic pole definition.
     */
    fun galacticToEquatorialJ2000(galacticLonDeg: Double, galacticLatDeg: Double = 0.0): Pair<Double, Double> {
        val lRad = Math.toRadians(galacticLonDeg)
        val bRad = Math.toRadians(galacticLatDeg)
        val ngpDecRad = Math.toRadians(NGP_DEC_J2000_DEG)
        val dL = Math.toRadians(GAL_LON_NCP_DEG) - lRad

        val sinDec = (sin(bRad) * sin(ngpDecRad) + cos(bRad) * cos(ngpDecRad) * cos(dL)).coerceIn(-1.0, 1.0)
        val decDeg = Math.toDegrees(asin(sinDec))

        val y = cos(bRad) * sin(dL)
        val x = sin(bRad) * cos(ngpDecRad) - cos(bRad) * sin(ngpDecRad) * cos(dL)
        val raDeg = normalize360(NGP_RA_J2000_DEG + Math.toDegrees(atan2(y, x)))
        return raDeg to decDeg
    }

    private fun gastDegrees(jdUt: Double, params: EpochReductionParams): Double {
        val tu = (jdUt - 2451545.0) / 36525.0
        val gmstDeg = normalize360(
            280.46061837 +
                360.98564736629 * (jdUt - 2451545.0) +
                0.000387933 * tu * tu -
                (tu * tu * tu) / 38710000.0
        )
        return normalize360(gmstDeg + params.deltaPsiDeg * cos(params.epsRad))
    }

    private fun equatorialToHorizontal(
        eq: ApparentEquatorial,
        gastDeg: Double,
        latDeg: Double,
        lonDeg: Double,
    ): GalacticCenterPosition {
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
     * Computes exact spherical angular separation in degrees (`0°..180°`) between two sky positions
     * given in horizontal `(altitudeDeg, azimuthDeg)` coordinates.
     */
    fun angularSeparationDeg(
        alt1Deg: Double,
        az1Deg: Double,
        alt2Deg: Double,
        az2Deg: Double,
    ): Double {
        val a1 = Math.toRadians(alt1Deg)
        val a2 = Math.toRadians(alt2Deg)
        val dAz = Math.toRadians(az1Deg - az2Deg)
        val cosSep = (sin(a1) * sin(a2) + cos(a1) * cos(a2) * cos(dAz)).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(cosSep))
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
        val params = computeEpochParams(jdUt + deltaTDays)
        val coreEq = reduceJ2000ToApparent(GALACTIC_CENTER_RA_J2000_DEG, GALACTIC_CENTER_DEC_J2000_DEG, params)
        val gast = gastDegrees(jdUt, params)
        return equatorialToHorizontal(coreEq, gast, coordinates.latitude, coordinates.longitude)
    }

    /**
     * Computes the full 360° Galactic Plane arch geometry, core inclination/tilt angle, arch apex,
     * and horizon feet azimuths at [zonedDateTime] for [coordinates].
     */
    fun calculateArchGeometry(
        zonedDateTime: ZonedDateTime,
        coordinates: Coordinates,
        bandStepDeg: Double = 5.0,
    ): ArchGeometry {
        val localHour = zonedDateTime.hour +
            zonedDateTime.minute / 60.0 +
            zonedDateTime.second / 3600.0 +
            zonedDateTime.nano / 3_600_000_000_000.0
        val tzOffsetHours = zonedDateTime.offset.totalSeconds / 3600.0
        val jdUt = julianDayUt(zonedDateTime.toLocalDate(), localHour - tzOffsetHours)
        val deltaTDays = calculateDeltaT(zonedDateTime.year, zonedDateTime.monthValue) / 86400.0
        val params = computeEpochParams(jdUt + deltaTDays)
        val gast = gastDegrees(jdUt, params)
        val coreEq = reduceJ2000ToApparent(GALACTIC_CENTER_RA_J2000_DEG, GALACTIC_CENTER_DEC_J2000_DEG, params)
        return computeArchGeometryFast(
            coreEq = coreEq,
            params = params,
            gastDeg = gast,
            coordinates = coordinates,
            bandStepDeg = bandStepDeg,
        )
    }

    private fun computeArchGeometryFast(
        coreEq: ApparentEquatorial,
        params: EpochReductionParams,
        gastDeg: Double,
        coordinates: Coordinates,
        bandStepDeg: Double = 5.0,
    ): ArchGeometry {
        val horizon = apparentHorizonDeg(coordinates)
        val corePos = equatorialToHorizontal(coreEq, gastDeg, coordinates.latitude, coordinates.longitude)

        // Core tilt / inclination of Galactic Plane at l = 0° (signed and unsigned in [0°, 90°])
        val (tiltAbs, tiltSigned) = computeCoreTiltDeg(params, gastDeg, coordinates)

        val step = bandStepDeg.coerceIn(2.0, 15.0)
        val count = (360.0 / step).toInt().coerceAtLeast(24)
        val points = ArrayList<GalacticBandPoint>(count)

        var apexAlt = Double.NEGATIVE_INFINITY
        var apexLon = 0.0

        for (i in 0 until count) {
            val lDeg = (i * 360.0) / count
            val (raJ, decJ) = galacticToEquatorialJ2000(lDeg, 0.0)
            val eq = reduceJ2000ToApparent(raJ, decJ, params)
            val pos = equatorialToHorizontal(eq, gastDeg, coordinates.latitude, coordinates.longitude)
            val signedLon = normalizeSigned180(lDeg)
            val above = pos.altitude >= horizon
            points += GalacticBandPoint(
                galacticLonDeg = lDeg,
                altitudeDeg = pos.altitude,
                azimuthDeg = pos.azimuth,
                isCoreRegion = abs(signedLon) <= 30.0,
                isAboveHorizon = above,
            )
            if (pos.altitude > apexAlt) {
                apexAlt = pos.altitude
                apexLon = lDeg
            }
        }

        // Exact analytical Galactic Plane apex & horizon feet from the North Galactic Pole (NGP)
        // Since the Galactic Plane is the great circle 90° from NGP:
        //   max altitude of plane = 90° - |NGP_alt|
        //   azimuth of apex = NGP_az + 180° (if NGP_alt > 0) or NGP_az (if NGP_alt < 0)
        val ngpEq = reduceJ2000ToApparent(NGP_RA_J2000_DEG, NGP_DEC_J2000_DEG, params)
        val ngpPos = equatorialToHorizontal(ngpEq, gastDeg, coordinates.latitude, coordinates.longitude)
        val analyticApexAlt = (90.0 - abs(ngpPos.altitude)).coerceIn(0.0, 90.0)
        val analyticApexAz = if (ngpPos.altitude >= 0.0) {
            normalize360(ngpPos.azimuth + 180.0)
        } else {
            ngpPos.azimuth
        }

        // Find where the Galactic Plane crosses the horizon (the two arch feet)
        val crossings = mutableListOf<Double>()
        for (i in 0 until count) {
            val p0 = points[i]
            val p1 = points[(i + 1) % count]
            val d0 = p0.altitudeDeg - horizon
            val d1 = p1.altitudeDeg - horizon
            if ((d0 < 0.0 && d1 >= 0.0) || (d0 >= 0.0 && d1 < 0.0)) {
                val frac = (abs(d0) / abs(d1 - d0).coerceAtLeast(1e-9)).coerceIn(0.0, 1.0)
                val deltaAz = normalizeSigned180(p1.azimuthDeg - p0.azimuthDeg)
                crossings += normalize360(p0.azimuthDeg + frac * deltaAz)
            }
        }

        var leftFoot: Double? = null
        var rightFoot: Double? = null
        var archSpan: Double? = null
        if (crossings.size >= 2 && analyticApexAlt >= 3.0) {
            // Order feet relative to apex azimuth: left = counter-clockwise from apex, right = clockwise
            val rel0 = normalizeSigned180(crossings[0] - analyticApexAz)
            val rel1 = normalizeSigned180(crossings[1] - analyticApexAz)
            if (rel0 <= rel1) {
                leftFoot = crossings[0]
                rightFoot = crossings[1]
            } else {
                leftFoot = crossings[1]
                rightFoot = crossings[0]
            }
            archSpan = abs(normalizeSigned180(rightFoot - leftFoot))
        }

        val shape = classifyArchShape(analyticApexAlt)

        return ArchGeometry(
            corePosition = corePos,
            coreTiltDeg = tiltAbs,
            coreTiltSignedDeg = tiltSigned,
            apexAltitudeDeg = analyticApexAlt,
            apexAzimuthDeg = analyticApexAz,
            apexGalacticLonDeg = apexLon,
            leftFootAzimuthDeg = leftFoot,
            rightFootAzimuthDeg = rightFoot,
            archSpanDeg = archSpan,
            shape = shape,
            bandPoints = points,
        )
    }

    /**
     * Fast analytical arch apex altitude using only the North Galactic Pole's local altitude
     * (`apexAlt = 90° - |NGP_alt|`), O(1) without sampling the 360° band.
     */
    private fun computeArchApexAltitudeFast(
        ngpEq: ApparentEquatorial,
        gastDeg: Double,
        coordinates: Coordinates,
    ): Double {
        val ngpPos = equatorialToHorizontal(ngpEq, gastDeg, coordinates.latitude, coordinates.longitude)
        return (90.0 - abs(ngpPos.altitude)).coerceIn(0.0, 90.0)
    }

    private fun classifyArchShape(apexAltDeg: Double): ArchShape = when {
        apexAltDeg < 10.0 -> ArchShape.BELOW_HORIZON
        apexAltDeg < 25.0 -> ArchShape.LOW_ARCH
        apexAltDeg <= 55.0 -> ArchShape.IDEAL_ARCH
        apexAltDeg <= 78.0 -> ArchShape.HIGH_ARCH
        else -> ArchShape.OVERHEAD
    }

    /**
     * Computes the inclination/tilt of the Galactic Plane at the Galactic Center (`l = 0°, b = 0°`):
     * `0°` = lying flat along the horizon, `90°` = standing straight vertical like a pillar.
     */
    private fun computeCoreTiltDeg(
        params: EpochReductionParams,
        gastDeg: Double,
        coordinates: Coordinates,
    ): Pair<Double, Double> {
        val (raM, decM) = galacticToEquatorialJ2000(-2.0, 0.0)
        val (raP, decP) = galacticToEquatorialJ2000(2.0, 0.0)
        val posM = equatorialToHorizontal(reduceJ2000ToApparent(raM, decM, params), gastDeg, coordinates.latitude, coordinates.longitude)
        val posP = equatorialToHorizontal(reduceJ2000ToApparent(raP, decP, params), gastDeg, coordinates.latitude, coordinates.longitude)

        val midAltRad = Math.toRadians((posM.altitude + posP.altitude) * 0.5)
        val dAlt = posP.altitude - posM.altitude
        val dAzProjected = normalizeSigned180(posP.azimuth - posM.azimuth) * cos(midAltRad).coerceAtLeast(1e-4)

        val signedDeg = Math.toDegrees(atan2(dAlt, abs(dAzProjected).coerceAtLeast(1e-6)))
        val absDeg = abs(Math.toDegrees(atan2(abs(dAlt), abs(dAzProjected)))).coerceIn(0.0, 90.0)
        return absDeg to signedDeg
    }

    /**
     * Determines whether a risen Moon meaningfully degrades Milky Way core visibility based on
     * lunar illumination AND spherical angular separation between the Moon and Sagittarius A*.
     */
    private fun isMoonInterfering(
        moonAltDeg: Double,
        moonHorizonDeg: Double,
        moonIlluminationPercent: Double,
        moonCoreSeparationDeg: Double?,
    ): Boolean {
        if (moonAltDeg < moonHorizonDeg) return false
        if (moonIlluminationPercent > MOON_INTERFERENCE_ILLUM_PERCENT) return true
        // Even a 10–18% crescent washes out contrast if sitting right next to the core (< 45°)
        if (moonIlluminationPercent > 10.0 && moonCoreSeparationDeg != null && moonCoreSeparationDeg < MOON_CLOSE_SEPARATION_DEG) {
            return true
        }
        return false
    }

    /**
     * Computes daily Milky Way Galactic Center visibility windows on [date] in [zoneId], including
     * sub-minute rise/culmination/set root finding, core tilt, arch apex geometry, and Moon-to-core
     * angular separation.
     */
    fun calculateDailyVisibility(
        date: LocalDate,
        zoneId: ZoneId,
        coordinates: Coordinates,
        moonIlluminationPercent: Double,
        sunAltitudeAtWallHour: ((Double) -> Double)? = null,
        moonAltitudeAtWallHour: ((Double) -> Double)? = null,
        moonAzimuthAtWallHour: ((Double) -> Double)? = null,
    ): DailyVisibility {
        val timeline = LocalDayTimeline(date, zoneId)
        val totalElapsedHours = timeline.durationHours
        val horizon = apparentHorizonDeg(coordinates)

        val noonUtcHour = (totalElapsedHours * 0.5) - timeline.startUtcAnchorOffsetHours
        val jdNoonUt = julianDayUt(date, noonUtcHour)
        val deltaTDays = calculateDeltaT(date.year, date.monthValue) / 86400.0
        val params = computeEpochParams(jdNoonUt + deltaTDays)
        val coreEq = reduceJ2000ToApparent(GALACTIC_CENTER_RA_J2000_DEG, GALACTIC_CENTER_DEC_J2000_DEG, params)
        val ngpEq = reduceJ2000ToApparent(NGP_RA_J2000_DEG, NGP_DEC_J2000_DEG, params)

        fun corePosAtElapsed(elapsed: Double): GalacticCenterPosition {
            val jdUt = julianDayUt(date, elapsed - timeline.startUtcAnchorOffsetHours)
            return equatorialToHorizontal(coreEq, gastDegrees(jdUt, params), coordinates.latitude, coordinates.longitude)
        }

        val stepMinutes = 2.0
        val steps = (totalElapsedHours * 60.0 / stepMinutes).toInt().coerceAtLeast(1)

        var maxCoreIdx = 0
        var maxCoreAlt = Double.NEGATIVE_INFINITY
        var riseBracketIdx: Int? = null
        var setBracketIdx: Int? = null
        var hasDarkSky = false

        val sampleElapsed = DoubleArray(steps + 1)
        val sampleWall = DoubleArray(steps + 1)
        val sampleGcAlt = DoubleArray(steps + 1)
        val sampleGcAz = DoubleArray(steps + 1)
        val sampleMoonAlt = DoubleArray(steps + 1)
        val sampleMoonSep = DoubleArray(steps + 1) { Double.NaN }
        val sampleVisible = BooleanArray(steps + 1)
        val sampleMoonless = BooleanArray(steps + 1)

        val moonHorizon = coordinates.moonApparentHorizonAlt

        for (i in 0..steps) {
            val elapsed = (i * stepMinutes / 60.0).coerceAtMost(totalElapsedHours)
            val wall = timeline.elapsedHourToWallClockHour(elapsed)
            val gc = corePosAtElapsed(elapsed)

            val sampleTime by lazy { timeline.elapsedHourToZonedDateTime(elapsed) }
            val sunAlt = sunAltitudeAtWallHour?.invoke(wall) ?: SolarEphemeris.calculatePosition(
                time = sampleTime,
                coordinates = coordinates,
            ).altitude

            val moonPosFallback by lazy {
                LunarEphemeris.calculatePosition(time = sampleTime, coordinates = coordinates)
            }
            val moonAlt = moonAltitudeAtWallHour?.invoke(wall) ?: moonPosFallback.altitude
            val moonAz = moonAzimuthAtWallHour?.invoke(wall) ?: moonPosFallback.azimuth

            sampleElapsed[i] = elapsed
            sampleWall[i] = wall
            sampleGcAlt[i] = gc.altitude
            sampleGcAz[i] = gc.azimuth
            sampleMoonAlt[i] = moonAlt

            if (gc.altitude > maxCoreAlt) {
                maxCoreAlt = gc.altitude
                maxCoreIdx = i
            }
            if (i > 0) {
                val prevAlt = sampleGcAlt[i - 1]
                if (prevAlt < horizon && gc.altitude >= horizon && riseBracketIdx == null) {
                    riseBracketIdx = i
                }
                if (prevAlt >= horizon && gc.altitude < horizon && setBracketIdx == null) {
                    setBracketIdx = i
                }
            }

            val isDark = sunAlt <= ASTRONOMICAL_NIGHT_SUN_ALT_DEG
            if (isDark) hasDarkSky = true

            val isVisible = isDark && gc.altitude >= horizon
            sampleVisible[i] = isVisible
            if (isVisible) {
                val sep = if (moonAz.isFinite() && moonAlt.isFinite()) {
                    angularSeparationDeg(gc.altitude, gc.azimuth, moonAlt, moonAz)
                } else {
                    null
                }
                if (sep != null) sampleMoonSep[i] = sep
                sampleMoonless[i] = !isMoonInterfering(
                    moonAltDeg = moonAlt,
                    moonHorizonDeg = moonHorizon,
                    moonIlluminationPercent = moonIlluminationPercent,
                    moonCoreSeparationDeg = sep,
                )
            }
        }

        // Refine exact rise, set, and culmination with sub-minute root finding
        val refinedRiseElapsed = riseBracketIdx?.let { idx ->
            refineHorizonCrossing(
                lo = sampleElapsed[idx - 1],
                hi = sampleElapsed[idx],
                horizon = horizon,
                rising = true,
                altAtElapsed = { corePosAtElapsed(it).altitude },
            )
        }
        val refinedSetElapsed = setBracketIdx?.let { idx ->
            refineHorizonCrossing(
                lo = sampleElapsed[idx - 1],
                hi = sampleElapsed[idx],
                horizon = horizon,
                rising = false,
                altAtElapsed = { corePosAtElapsed(it).altitude },
            )
        }
        val culmLo = sampleElapsed[(maxCoreIdx - 1).coerceAtLeast(0)]
        val culmHi = sampleElapsed[(maxCoreIdx + 1).coerceAtMost(steps)]
        val refinedCulmElapsed = refineMaximum(
            lo = culmLo,
            hi = culmHi,
            altAtElapsed = { corePosAtElapsed(it).altitude },
        )
        val culmPos = corePosAtElapsed(refinedCulmElapsed)
        val coreNeverRises = culmPos.altitude < horizon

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
            if (duration >= 8.0 / 60.0) {
                var peakIdx = startIdx
                var minMoonSepWhileUp = Double.POSITIVE_INFINITY
                for (k in startIdx..endIdx) {
                    if (sampleGcAlt[k] > sampleGcAlt[peakIdx]) {
                        peakIdx = k
                    }
                    if (sampleMoonAlt[k] >= moonHorizon && sampleMoonSep[k].isFinite()) {
                        minMoonSepWhileUp = min(minMoonSepWhileUp, sampleMoonSep[k])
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

                val peakJdUt = julianDayUt(date, sampleElapsed[peakIdx] - timeline.startUtcAnchorOffsetHours)
                val peakGast = gastDegrees(peakJdUt, params)
                val (peakTilt, _) = computeCoreTiltDeg(params, peakGast, coordinates)
                val peakArchApex = computeArchApexAltitudeFast(ngpEq, peakGast, coordinates)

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
                    coreTiltAtPeakDeg = peakTilt,
                    archApexAtPeakDeg = peakArchApex,
                    archShapeAtPeak = classifyArchShape(peakArchApex),
                    minMoonSeparationDeg = minMoonSepWhileUp.takeIf { it.isFinite() },
                    moonSeparationAtPeakDeg = sampleMoonSep[peakIdx].takeIf { it.isFinite() },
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

        val risePos = refinedRiseElapsed?.let(::corePosAtElapsed)
        val setPos = refinedSetElapsed?.let(::corePosAtElapsed)

        return DailyVisibility(
            windows = windows,
            overallQuality = overallQuality,
            coreRiseHour = refinedRiseElapsed?.let(timeline::elapsedHourToWallClockHour),
            coreRiseAzimuth = risePos?.azimuth,
            coreCulminationHour = if (!coreNeverRises) timeline.elapsedHourToWallClockHour(refinedCulmElapsed) else null,
            coreCulminationAltitude = culmPos.altitude,
            coreCulminationAzimuth = if (!coreNeverRises) culmPos.azimuth else null,
            coreSetHour = refinedSetElapsed?.let(timeline::elapsedHourToWallClockHour),
            coreSetAzimuth = setPos?.azimuth,
            hasAstronomicalNight = hasDarkSky,
            coreNeverRises = coreNeverRises,
        )
    }

    /**
     * Computes the annual Milky Way Galactic Center season (start date, end date, peak season date,
     * and best New Moon imaging nights) for [year], [zoneId], and [coordinates].
     */
    fun calculateSeasonInfo(
        year: Int,
        zoneId: ZoneId,
        coordinates: Coordinates,
    ): SeasonInfo {
        // Quick latitude check: max altitude of Sgr A* is 90° - |lat - (-29.01°)|
        val maxTheoreticalAlt = 90.0 - abs(coordinates.latitude - GALACTIC_CENTER_DEC_J2000_DEG)
        if (maxTheoreticalAlt < apparentHorizonDeg(coordinates)) {
            return SeasonInfo(
                year = year,
                seasonStartDate = null,
                seasonEndDate = null,
                peakSeasonDate = null,
                coreNeverRises = true,
                bestNewMoonNights = emptyList(),
            )
        }

        // Precompute epoch reduction once at mid-year (changes < 0.01° over 1 year)
        val midYearDate = LocalDate.of(year, 7, 1)
        val midYearJd = julianDayUt(midYearDate, 12.0)
        val deltaTDays = calculateDeltaT(year, 7) / 86400.0
        val params = computeEpochParams(midYearJd + deltaTDays)
        val coreEq = reduceJ2000ToApparent(GALACTIC_CENTER_RA_J2000_DEG, GALACTIC_CENTER_DEC_J2000_DEG, params)
        val ngpEq = reduceJ2000ToApparent(NGP_RA_J2000_DEG, NGP_DEC_J2000_DEG, params)

        val latRad = Math.toRadians(coordinates.latitude)
        val startOfYear = LocalDate.of(year, 1, 1)
        val daysInYear = if (startOfYear.isLeapYear) 366 else 365

        val darkCoreHoursByDay = DoubleArray(daysInYear)
        val peakCoreAltByDay = DoubleArray(daysInYear)
        val peakArchApexByDay = DoubleArray(daysInYear)

        // Anchor local midnight using the zone's standard offset (handles civil vs solar longitude)
        val approxTzHours = midYearDate.atStartOfDay(zoneId).offset.totalSeconds / 3600.0
        val stepHours = 0.25 // 15-minute resolution across 365 days -> ~35k lightweight trig ops (~3 ms)

        var firstInSeasonIdx = -1
        var lastInSeasonIdx = -1
        var bestDayIdx = -1
        var bestDarkCoreHours = 0.0

        for (dayIdx in 0 until daysInYear) {
            val date = startOfYear.plusDays(dayIdx.toLong())
            var darkHours = 0.0
            var peakAlt = Double.NEGATIVE_INFINITY
            var peakArch = 0.0

            // Scan centered around local midnight: 18:00 on `date` to 06:00 on `date + 1` (12h night span)
            // plus daylight-free high-lat nights: full 24h from noon to noon
            var h = -12.0
            while (h <= 12.0 + 1e-9) {
                val utcHour = h - approxTzHours
                val jdUt = julianDayUt(date, utcHour)
                val sunAlt = fastApproxSunAltitudeDeg(jdUt, latRad, coordinates.longitude)
                if (sunAlt <= ASTRONOMICAL_NIGHT_SUN_ALT_DEG) {
                    val gast = gastDegrees(jdUt, params)
                    val gcPos = equatorialToHorizontal(coreEq, gast, coordinates.latitude, coordinates.longitude)
                    if (gcPos.altitude >= SEASON_MIN_CORE_ALT_DEG) {
                        darkHours += stepHours
                        if (gcPos.altitude > peakAlt) {
                            peakAlt = gcPos.altitude
                            peakArch = computeArchApexAltitudeFast(ngpEq, gast, coordinates)
                        }
                    }
                }
                h += stepHours
            }

            darkCoreHoursByDay[dayIdx] = darkHours
            peakCoreAltByDay[dayIdx] = if (peakAlt.isFinite()) peakAlt else Double.NaN
            peakArchApexByDay[dayIdx] = peakArch

            if (darkHours >= 0.5) {
                if (firstInSeasonIdx == -1) firstInSeasonIdx = dayIdx
                lastInSeasonIdx = dayIdx
                if (darkHours > bestDarkCoreHours) {
                    bestDarkCoreHours = darkHours
                    bestDayIdx = dayIdx
                }
            }
        }

        if (firstInSeasonIdx == -1) {
            return SeasonInfo(
                year = year,
                seasonStartDate = null,
                seasonEndDate = null,
                peakSeasonDate = null,
                coreNeverRises = false,
                bestNewMoonNights = emptyList(),
            )
        }

        // Find New Moon local minima inside the Milky Way season using Meeus Ch. 48 Eq. 48.4
        val moonIllumByDay = DoubleArray(daysInYear) { dayIdx ->
            if (dayIdx in firstInSeasonIdx..lastInSeasonIdx) {
                val d = startOfYear.plusDays(dayIdx.toLong())
                val jdMidnight = julianDayUt(d, -approxTzHours)
                fastMoonIlluminationPercent(jdMidnight)
            } else {
                100.0
            }
        }

        val bestNights = mutableListOf<BestMilkyWayNight>()
        for (dayIdx in firstInSeasonIdx..lastInSeasonIdx) {
            val cur = moonIllumByDay[dayIdx]
            if (cur > 8.0 || darkCoreHoursByDay[dayIdx] < 1.0) continue
            val prev = if (dayIdx > firstInSeasonIdx) moonIllumByDay[dayIdx - 1] else 100.0
            val next = if (dayIdx < lastInSeasonIdx) moonIllumByDay[dayIdx + 1] else 100.0
            if (cur <= prev && cur <= next) {
                bestNights += BestMilkyWayNight(
                    date = startOfYear.plusDays(dayIdx.toLong()),
                    moonIlluminationPercent = cur,
                    peakCoreAltitudeDeg = peakCoreAltByDay[dayIdx],
                    darkMoonlessHours = darkCoreHoursByDay[dayIdx],
                    archApexAtPeakDeg = peakArchApexByDay[dayIdx],
                )
            }
        }

        return SeasonInfo(
            year = year,
            seasonStartDate = startOfYear.plusDays(firstInSeasonIdx.toLong()),
            seasonEndDate = startOfYear.plusDays(lastInSeasonIdx.toLong()),
            peakSeasonDate = if (bestDayIdx >= 0) startOfYear.plusDays(bestDayIdx.toLong()) else null,
            coreNeverRises = false,
            bestNewMoonNights = bestNights,
        )
    }

    /**
     * Computes daily elevation, azimuth, core tilt, and arch apex curves across the local calendar
     * day (ready for future Milky Way charts & trajectory views).
     */
    fun calculateDailyCurve(
        date: LocalDate,
        zoneId: ZoneId,
        coordinates: Coordinates,
        stepMinutes: Double = 5.0,
        sunAltitudeAtWallHour: ((Double) -> Double)? = null,
    ): DailyCurve {
        val timeline = LocalDayTimeline(date, zoneId)
        val totalElapsed = timeline.durationHours
        val safeStep = stepMinutes.coerceIn(1.0, 30.0)
        val steps = (totalElapsed * 60.0 / safeStep).toInt().coerceAtLeast(1)

        val noonUtcHour = (totalElapsed * 0.5) - timeline.startUtcAnchorOffsetHours
        val jdNoonUt = julianDayUt(date, noonUtcHour)
        val deltaTDays = calculateDeltaT(date.year, date.monthValue) / 86400.0
        val params = computeEpochParams(jdNoonUt + deltaTDays)
        val coreEq = reduceJ2000ToApparent(GALACTIC_CENTER_RA_J2000_DEG, GALACTIC_CENTER_DEC_J2000_DEG, params)
        val ngpEq = reduceJ2000ToApparent(NGP_RA_J2000_DEG, NGP_DEC_J2000_DEG, params)
        val latRad = Math.toRadians(coordinates.latitude)

        val hours = FloatArray(steps + 1)
        val alts = FloatArray(steps + 1)
        val azs = FloatArray(steps + 1)
        val tilts = FloatArray(steps + 1)
        val archApex = FloatArray(steps + 1)
        val darkMask = BooleanArray(steps + 1)

        for (i in 0..steps) {
            val elapsed = (i * safeStep / 60.0).coerceAtMost(totalElapsed)
            val wall = timeline.elapsedHourToWallClockHour(elapsed)
            val jdUt = julianDayUt(date, elapsed - timeline.startUtcAnchorOffsetHours)
            val gast = gastDegrees(jdUt, params)
            val gc = equatorialToHorizontal(coreEq, gast, coordinates.latitude, coordinates.longitude)
            val (tilt, _) = computeCoreTiltDeg(params, gast, coordinates)
            val apex = computeArchApexAltitudeFast(ngpEq, gast, coordinates)
            val sunAlt = sunAltitudeAtWallHour?.invoke(wall) ?: fastApproxSunAltitudeDeg(jdUt, latRad, coordinates.longitude)

            hours[i] = wall.toFloat()
            alts[i] = gc.altitude.toFloat()
            azs[i] = gc.azimuth.toFloat()
            tilts[i] = tilt.toFloat()
            archApex[i] = apex.toFloat()
            darkMask[i] = sunAlt <= ASTRONOMICAL_NIGHT_SUN_ALT_DEG
        }

        return DailyCurve(
            timeHours = hours,
            altitudes = alts,
            azimuths = azs,
            coreTilts = tilts,
            archApexAltitudes = archApex,
            isDarkSky = darkMask,
        )
    }

    /**
     * Fast Meeus Ch. 25 solar altitude (`< 0.02°` accuracy) used for 365-day Milky Way season scans.
     */
    private fun fastApproxSunAltitudeDeg(jdUt: Double, latRad: Double, lonDeg: Double): Double {
        val t = (jdUt - 2451545.0) / 36525.0
        val l0 = normalize360(280.46646 + 36000.76983 * t + 0.0003032 * t * t)
        val mRad = Math.toRadians(normalize360(357.52911 + 35999.05029 * t))
        val cDeg = (1.914602 - 0.004817 * t) * sin(mRad) + 0.019993 * sin(2.0 * mRad)
        val sunLonRad = Math.toRadians(normalize360(l0 + cDeg))
        val epsRad = Math.toRadians(23.439291 - 0.0130042 * t)

        val raRad = atan2(cos(epsRad) * sin(sunLonRad), cos(sunLonRad))
        val decRad = asin((sin(epsRad) * sin(sunLonRad)).coerceIn(-1.0, 1.0))

        val gmstDeg = normalize360(280.46061837 + 360.98564736629 * (jdUt - 2451545.0))
        val lhaRad = Math.toRadians(gmstDeg + lonDeg) - raRad
        val sinAlt = (sin(latRad) * sin(decRad) + cos(latRad) * cos(decRad) * cos(lhaRad)).coerceIn(-1.0, 1.0)
        return Math.toDegrees(asin(sinAlt))
    }

    /**
     * Meeus Chapter 48 (Eq. 48.4) lunar illuminated fraction (`0.0..100.0%`, accurate to `~0.15%`).
     */
    private fun fastMoonIlluminationPercent(jd: Double): Double {
        val t = (jd - 2451545.0) / 36525.0
        val t2 = t * t
        val t3 = t2 * t
        val dDeg = normalize360(297.8501921 + 445267.1114034 * t - 0.0018819 * t2 + t3 / 545868.0)
        val mDeg = normalize360(357.5291092 + 35999.0502909 * t - 0.0001536 * t2 + t3 / 24490000.0)
        val mPrimeDeg = normalize360(134.9633964 + 477198.8675055 * t + 0.0087414 * t2 + t3 / 69699.0)

        val dRad = Math.toRadians(dDeg)
        val mRad = Math.toRadians(mDeg)
        val mpRad = Math.toRadians(mPrimeDeg)

        val phaseAngleDeg = 180.0 - dDeg -
            6.289 * sin(mpRad) +
            2.100 * sin(mRad) -
            1.274 * sin(2.0 * dRad - mpRad) -
            0.658 * sin(2.0 * dRad) -
            0.214 * sin(2.0 * mpRad) -
            0.110 * sin(dRad)
        return ((1.0 + cos(Math.toRadians(phaseAngleDeg))) * 50.0).coerceIn(0.0, 100.0)
    }

    private fun refineHorizonCrossing(
        lo: Double,
        hi: Double,
        horizon: Double,
        rising: Boolean,
        altAtElapsed: (Double) -> Double,
    ): Double {
        var a = lo
        var b = hi
        repeat(16) {
            val mid = 0.5 * (a + b)
            val alt = altAtElapsed(mid)
            val isBelow = alt < horizon
            if (rising) {
                if (isBelow) a = mid else b = mid
            } else {
                if (isBelow) b = mid else a = mid
            }
        }
        return 0.5 * (a + b)
    }

    private fun refineMaximum(
        lo: Double,
        hi: Double,
        altAtElapsed: (Double) -> Double,
    ): Double {
        var a = lo
        var b = hi
        var x1 = b - GOLDEN_RATIO_CONJ * (b - a)
        var x2 = a + GOLDEN_RATIO_CONJ * (b - a)
        var f1 = altAtElapsed(x1)
        var f2 = altAtElapsed(x2)
        repeat(18) {
            if (f1 < f2) {
                a = x1
                x1 = x2
                f1 = f2
                x2 = a + GOLDEN_RATIO_CONJ * (b - a)
                f2 = altAtElapsed(x2)
            } else {
                b = x2
                x2 = x1
                f2 = f1
                x1 = b - GOLDEN_RATIO_CONJ * (b - a)
                f1 = altAtElapsed(x1)
            }
        }
        return 0.5 * (a + b)
    }
}

package com.ephemeris.helios.utils.calc

import com.ephemeris.helios.utils.calc.vsop87.HeliocentricCoords
import com.ephemeris.helios.utils.calc.vsop87.Vsop87dJupiter
import com.ephemeris.helios.utils.calc.vsop87.Vsop87dMars
import com.ephemeris.helios.utils.calc.vsop87.Vsop87dMercury
import com.ephemeris.helios.utils.calc.vsop87.Vsop87dPlanetTable
import com.ephemeris.helios.utils.calc.vsop87.Vsop87dSaturn
import com.ephemeris.helios.utils.calc.vsop87.Vsop87dVenus
import com.ephemeris.helios.utils.location.Coordinates
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.*

/**
 * High-precision planetary ephemeris engine for the five classical naked-eye planets
 * (Mercury, Venus, Mars, Jupiter, and Saturn), implementing Jean Meeus's
 * *Astronomical Algorithms* (2nd ed., 1998):
 *
 * - **Chapter 32 & Appendix III (VSOP87D):** Heliocentric dynamical ecliptic-of-date `(L, B, R)`
 *   from the official IMCCE / Bureau des Longitudes VSOP87D series (`< 1"` accuracy across 1800–2200 AD),
 *   sharing Earth's VSOP87D solution from [SolarEphemeris].
 * - **Chapter 33:** Geocentric rectangular reduction with iterative light-time correction
 *   ($\tau = 0.0057755183 \cdot \Delta$ days), annual aberration (Chapter 23, Eqs. 23.2–23.3),
 *   and VSOP87-to-FK5 dynamical frame conversion (Eq. 32.3).
 * - **Chapters 22 & 12:** Full 63-term IAU 1980 Nutation ([calculateNutation]),
 *   Laskar 10th-order True Obliquity ([calculateTrueObliquityDeg]),
 *   and Greenwich/Local Apparent Sidereal Time (Eq. 12.4 + equation of the equinoxes).
 * - **Chapter 40:** Topocentric diurnal parallax on the WGS84 reference ellipsoid.
 * - **Chapters 41 & 45 + Mallama & Hilton (2018):** Phase angle, illuminated fraction, solar elongation,
 *   apparent angular diameter, Saturn ring inclination ($B, B'$), and *Astronomical Almanac* $V$-band
 *   apparent visual magnitudes.
 */
object PlanetaryEphemeris {

    /**
     * Planets are angularly tiny point-sources compared to the Sun and Moon (~4"–66" vs ~1800").
     * Standard rise/set occurs when the planet's center crosses the geometric horizon adjusted
     * for standard atmospheric refraction (-34 arcminutes).
     */
    const val ALT_RISE_SET = -0.5667

    /** Astronomical Unit in kilometers (IAU 2012 exact definition). */
    const val AU_IN_KM = 149_597_870.7

    /** Light-time per Astronomical Unit in days (Meeus Eq. 33.3). */
    private const val LIGHT_TIME_DAYS_PER_AU = 0.0057755183

    /** Constant of annual aberration in arcseconds (Meeus Ch. 23, IAU 1976). */
    private const val ABERRATION_KAPPA_ARCSEC = 20.49552

    /** WGS84 Earth equatorial radius in meters and flattening factor. */
    private const val EARTH_EQUATORIAL_RADIUS_M = 6_378_137.0
    private const val EARTH_EQUATORIAL_RADIUS_KM = 6_378.137
    private const val WGS84_B_OVER_A = 1.0 - (1.0 / 298.257223563)

    private const val ARCSEC_PER_RAD = 206_264.80624709636
    private const val GOLDEN_RATIO_CONJ = 0.6180339887498949

    /**
     * The five naked-eye visible planets supported by Helios.
     */
    enum class Planet(
        val displayName: String,
        val equatorialRadiusKm: Double,
        val isInferior: Boolean,
        internal val vsopTable: Vsop87dPlanetTable,
    ) {
        MERCURY("Mercury", 2_439.7, true, Vsop87dMercury),
        VENUS("Venus", 6_051.8, true, Vsop87dVenus),
        MARS("Mars", 3_396.2, false, Vsop87dMars),
        JUPITER("Jupiter", 71_492.0, false, Vsop87dJupiter),
        SATURN("Saturn", 60_268.0, false, Vsop87dSaturn),
    }

    data class PlanetaryPosition(
        val altitude: Double,
        val azimuth: Double,
        val rightAscension: Double,
        val declination: Double,
        val distanceKm: Double,
        val distanceAU: Double,
        val heliocentricDistanceAU: Double = 0.0,
        val elongationDeg: Double = 0.0,
        val isEvening: Boolean = false,
        val phaseAngleDeg: Double = 0.0,
        val illuminatedFraction: Double = 1.0,
        val visualMagnitude: Double = 0.0,
        val angularDiameterArcsec: Double = 0.0,
        val apparentEclipticLonDeg: Double = 0.0,
        val apparentEclipticLatDeg: Double = 0.0,
        val saturnRingTiltDeg: Double? = null,
    )

    data class PlanetaryDailyEvents(
        val culmination: Double?,
        val culminationAltitude: Double?,
        val culminationAzimuth: Double? = null,
        val rise: Double?,
        val riseAzimuth: Double?,
        val set: Double?,
        val setAzimuth: Double?,
        val isUpAllDay: Boolean,
        val isDownAllDay: Boolean,
        val visibleDurationHours: Double = 0.0,
        val culminationElapsedHours: Double? = culmination,
        val riseSetEvents: List<RiseSetEvent> = emptyList(),
    )

    data class PlanetaryApproach(
        val dateTime: ZonedDateTime,
        val distanceAU: Double,
        val distanceKm: Double,
        val isClosest: Boolean,
    )

    /**
     * Geocentric apparent state at a given Julian Ephemeris Day (JDE / TT),
     * exposed internally for direct astronomical verification against Meeus / JPL benchmarks.
     */
    internal data class ApparentGeocentricState(
        val rightAscensionDeg: Double,
        val declinationDeg: Double,
        val apparentEclipticLonDeg: Double,
        val apparentEclipticLatDeg: Double,
        val geometricDistanceAu: Double,
        val lightTimeDistanceAu: Double,
        val heliocentricDistanceAu: Double,
        val earthDistanceAu: Double,
        val elongationDeg: Double,
        val isEvening: Boolean,
        val phaseAngleDeg: Double,
        val illuminatedFraction: Double,
        val visualMagnitude: Double,
        val angularDiameterArcsec: Double,
        val deltaPsiDeg: Double,
        val trueObliquityDeg: Double,
        val saturnRingTiltDeg: Double?,
    )

    private fun normalizeDegrees(deg: Double): Double {
        val m = deg % 360.0
        return if (m < 0.0) m + 360.0 else m
    }

    private fun normalizeSignedDegrees(deg: Double): Double {
        val m = ((deg + 180.0) % 360.0 + 360.0) % 360.0
        return m - 180.0
    }

    /**
     * Evaluates heliocentric dynamical ecliptic-of-date `(L, B, R)` for [planet] at [jde] (TT).
     */
    internal fun evaluateHeliocentric(planet: Planet, jde: Double): HeliocentricCoords {
        val tau = (jde - 2451545.0) / 365250.0
        return planet.vsopTable.evaluate(tau)
    }

    /**
     * Full Meeus Chapter 33 apparent geocentric place and Chapter 41/45 physical ephemeris
     * for [planet] at Julian Ephemeris Day [jde] (Terrestrial Time).
     */
    internal fun calculateApparentGeocentricState(
        planet: Planet,
        jde: Double,
    ): ApparentGeocentricState {
        val t = (jde - 2451545.0) / 36525.0
        val tau = t / 10.0

        // 1. Earth heliocentric coordinates at instant t (VSOP87D from SolarEphemeris)
        val earth = SolarEphemeris.evaluateVsop87dEarth(tau)
        val cosB0 = cos(earth.latRad)
        val x0 = earth.radiusAu * cosB0 * cos(earth.lonRad)
        val y0 = earth.radiusAu * cosB0 * sin(earth.lonRad)
        val z0 = earth.radiusAu * sin(earth.latRad)

        // 2. Planet heliocentric coordinates at instant t (true geometric distance Δ)
        val pGeom = planet.vsopTable.evaluate(tau)
        val cosBGeom = cos(pGeom.latRad)
        val xGeom = pGeom.radiusAu * cosBGeom * cos(pGeom.lonRad) - x0
        val yGeom = pGeom.radiusAu * cosBGeom * sin(pGeom.lonRad) - y0
        val zGeom = pGeom.radiusAu * sin(pGeom.latRad) - z0
        val geometricDistanceAu = sqrt(xGeom * xGeom + yGeom * yGeom + zGeom * zGeom)

        // 3. Iterative light-time correction (Meeus Ch. 33, Eqs. 33.1–33.3):
        //    Evaluate planet at (t - τ_lt) while Earth remains at t. Two iterations converge to <10^-11 AU.
        var lightTimeDistanceAu = geometricDistanceAu
        var pDelayed = pGeom
        var x = xGeom
        var y = yGeom
        var z = zGeom
        repeat(2) {
            val ltDays = LIGHT_TIME_DAYS_PER_AU * lightTimeDistanceAu
            val tauDelayed = (jde - ltDays - 2451545.0) / 365250.0
            pDelayed = planet.vsopTable.evaluate(tauDelayed)
            val cosB = cos(pDelayed.latRad)
            x = pDelayed.radiusAu * cosB * cos(pDelayed.lonRad) - x0
            y = pDelayed.radiusAu * cosB * sin(pDelayed.lonRad) - y0
            z = pDelayed.radiusAu * sin(pDelayed.latRad) - z0
            lightTimeDistanceAu = sqrt(x * x + y * y + z * z)
        }

        // Geocentric ecliptical coordinates referred to mean dynamical ecliptic & equinox of date
        val lambdaMeanDeg = normalizeDegrees(Math.toDegrees(atan2(y, x)))
        val betaMeanDeg = Math.toDegrees(atan2(z, sqrt(x * x + y * y)))

        // 4. Annual (stellar) aberration (Meeus Ch. 23, Eqs. 23.2–23.3)
        //    Combined with light-time planet evaluation above, this gives full planetary aberration.
        val sunTrueLonDeg = normalizeDegrees(Math.toDegrees(earth.lonRad) + 180.0)
        val eEarth = 0.016708634 - 0.000042037 * t - 0.0000001267 * t * t
        val piEarthDeg = 102.93735 + 1.71946 * t + 0.00046 * t * t
        val sunMinusLamRad = Math.toRadians(sunTrueLonDeg - lambdaMeanDeg)
        val piMinusLamRad = Math.toRadians(piEarthDeg - lambdaMeanDeg)
        val betaMeanRad = Math.toRadians(betaMeanDeg)

        val dLambdaAberrArcsec =
            (-ABERRATION_KAPPA_ARCSEC * cos(sunMinusLamRad) +
                eEarth * ABERRATION_KAPPA_ARCSEC * cos(piMinusLamRad)) / cos(betaMeanRad)
        val dBetaAberrArcsec =
            -ABERRATION_KAPPA_ARCSEC * sin(betaMeanRad) *
                (sin(sunMinusLamRad) - eEarth * sin(piMinusLamRad))

        var lambdaDeg = lambdaMeanDeg + dLambdaAberrArcsec / 3600.0
        var betaDeg = betaMeanDeg + dBetaAberrArcsec / 3600.0

        // 5. Conversion from VSOP87 dynamical frame to FK5 system (Meeus Eq. 32.3)
        val lambdaPrimeRad = Math.toRadians(lambdaDeg - 1.397 * t - 0.00031 * t * t)
        val cosLp = cos(lambdaPrimeRad)
        val sinLp = sin(lambdaPrimeRad)
        val dLambdaFk5Arcsec = -0.09033 + 0.03916 * (cosLp + sinLp) * tan(Math.toRadians(betaDeg))
        val dBetaFk5Arcsec = 0.03916 * (cosLp - sinLp)

        lambdaDeg = normalizeDegrees(lambdaDeg + dLambdaFk5Arcsec / 3600.0)
        betaDeg += dBetaFk5Arcsec / 3600.0

        // 6. Full 63-term IAU 1980 Nutation & Laskar True Obliquity (Meeus Ch. 22)
        val nutation = calculateNutation(t)
        val lambdaApparentDeg = normalizeDegrees(lambdaDeg + nutation.deltaPsiDeg)
        val trueObliquityDeg = calculateTrueObliquityDeg(t, nutation.deltaEpsDeg)

        // 7. Apparent geocentric equatorial coordinates (Meeus Eqs. 13.3–13.4)
        val lamRad = Math.toRadians(lambdaApparentDeg)
        val betRad = Math.toRadians(betaDeg)
        val epsRad = Math.toRadians(trueObliquityDeg)

        val rightAscensionDeg = normalizeDegrees(
            Math.toDegrees(
                atan2(
                    sin(lamRad) * cos(epsRad) - tan(betRad) * sin(epsRad),
                    cos(lamRad),
                )
            )
        )
        val declinationDeg = Math.toDegrees(
            asin((sin(betRad) * cos(epsRad) + cos(betRad) * sin(epsRad) * sin(lamRad)).coerceIn(-1.0, 1.0))
        )

        // 8. Phase angle i and illuminated fraction k (Meeus Ch. 41, Eqs. 41.1–41.2)
        val rPlanet = pDelayed.radiusAu
        val rEarth = earth.radiusAu
        val d = lightTimeDistanceAu
        val cosPhase = ((rPlanet * rPlanet + d * d - rEarth * rEarth) / (2.0 * rPlanet * d)).coerceIn(-1.0, 1.0)
        val phaseAngleDeg = Math.toDegrees(acos(cosPhase))
        val illuminatedFraction = 0.5 * (1.0 + cosPhase)

        // 9. Solar elongation (angular separation from apparent Sun) and Evening/Morning side
        val sunApparentLonDeg = normalizeDegrees(
            sunTrueLonDeg - (20.4898 / rEarth) / 3600.0 + nutation.deltaPsiDeg
        )
        val dLonSunDeg = normalizeSignedDegrees(lambdaApparentDeg - sunApparentLonDeg)
        val cosElong = (cos(betRad) * cos(Math.toRadians(dLonSunDeg))).coerceIn(-1.0, 1.0)
        val elongationDeg = Math.toDegrees(acos(cosElong))
        val isEvening = dLonSunDeg > 0.0

        // 10. Saturn ring inclination B & B' (Meeus Ch. 45) for Saturn ring tilt and magnitude
        var saturnRingTiltDeg: Double? = null
        var saturnEffectiveRingRad = 0.0
        if (planet == Planet.SATURN) {
            val incRad = Math.toRadians(28.075216 - 0.012998 * t + 0.000004 * t * t)
            val omegaDeg = 169.508470 + 1.394681 * t + 0.000412 * t * t
            val lamSatRad = Math.toRadians(lambdaMeanDeg - omegaDeg)
            val sinB = (sin(incRad) * cos(betaMeanRad) * sin(lamSatRad) - cos(incRad) * sin(betaMeanRad))
                .coerceIn(-1.0, 1.0)
            val bEarthRad = asin(sinB)
            saturnRingTiltDeg = Math.toDegrees(bEarthRad)

            // Saturnicentric latitude of the Sun B' (Meeus Ch. 45 steps 7–8)
            val nNodeDeg = 113.6655 + 0.8771 * t
            val lHelioDeg = normalizeDegrees(Math.toDegrees(pDelayed.lonRad))
            val bHelioDeg = Math.toDegrees(pDelayed.latRad)
            val lPrimeDeg = lHelioDeg - 0.01759 / rPlanet
            val bPrimeRad = Math.toRadians(bHelioDeg - 0.000764 * cos(Math.toRadians(lHelioDeg - nNodeDeg)) / rPlanet)
            val sinBPrime = (sin(incRad) * cos(bPrimeRad) * sin(Math.toRadians(lPrimeDeg - omegaDeg)) -
                cos(incRad) * sin(bPrimeRad)).coerceIn(-1.0, 1.0)
            val bSunRad = asin(sinBPrime)

            // Mallama & Hilton (2018) effective ring inclination β = sqrt(B_E * B_S) if same sign, else 0
            val product = bEarthRad * bSunRad
            saturnEffectiveRingRad = if (product > 0.0) sqrt(product) else 0.0
        }

        // 11. Apparent visual magnitude V (Mallama & Hilton, 2018, Astronomical Almanac)
        val visualMagnitude = calculateVisualMagnitude(
            planet = planet,
            rAu = rPlanet,
            deltaAu = d,
            phaseAngleDeg = phaseAngleDeg,
            saturnEffectiveRingRad = saturnEffectiveRingRad,
        )

        // 12. Apparent equatorial angular diameter (arcseconds)
        val distanceKm = geometricDistanceAu * AU_IN_KM
        val angularDiameterArcsec =
            2.0 * asin((planet.equatorialRadiusKm / distanceKm).coerceIn(-1.0, 1.0)) * ARCSEC_PER_RAD

        return ApparentGeocentricState(
            rightAscensionDeg = rightAscensionDeg,
            declinationDeg = declinationDeg,
            apparentEclipticLonDeg = lambdaApparentDeg,
            apparentEclipticLatDeg = betaDeg,
            geometricDistanceAu = geometricDistanceAu,
            lightTimeDistanceAu = lightTimeDistanceAu,
            heliocentricDistanceAu = rPlanet,
            earthDistanceAu = rEarth,
            elongationDeg = elongationDeg,
            isEvening = isEvening,
            phaseAngleDeg = phaseAngleDeg,
            illuminatedFraction = illuminatedFraction,
            visualMagnitude = visualMagnitude,
            angularDiameterArcsec = angularDiameterArcsec,
            deltaPsiDeg = nutation.deltaPsiDeg,
            trueObliquityDeg = trueObliquityDeg,
            saturnRingTiltDeg = saturnRingTiltDeg,
        )
    }

    /**
     * Apparent $V$-band visual magnitude from Mallama & Hilton (2018),
     * *"Computing apparent planetary magnitudes for The Astronomical Almanac"*,
     * *Astronomy and Computing*, 25, 10–24.
     */
    private fun calculateVisualMagnitude(
        planet: Planet,
        rAu: Double,
        deltaAu: Double,
        phaseAngleDeg: Double,
        saturnEffectiveRingRad: Double,
    ): Double {
        val distTerm = 5.0 * log10(rAu * deltaAu)
        val a = phaseAngleDeg
        val a2 = a * a
        return when (planet) {
            Planet.MERCURY -> {
                val a3 = a2 * a
                val a4 = a2 * a2
                val a5 = a4 * a
                val a6 = a3 * a3
                distTerm - 0.613 +
                    6.3280e-2 * a -
                    1.6336e-3 * a2 +
                    3.3644e-5 * a3 -
                    3.4265e-7 * a4 +
                    1.6893e-9 * a5 -
                    3.0334e-12 * a6
            }
            Planet.VENUS -> {
                if (a < 163.7) {
                    val a3 = a2 * a
                    val a4 = a2 * a2
                    distTerm - 4.384 -
                        1.044e-3 * a +
                        3.687e-4 * a2 -
                        2.814e-6 * a3 +
                        9.938e-9 * a4
                } else {
                    // Forward-scattering crescent regime (163.7° <= α <= 179°)
                    distTerm + 236.05828 - 2.8191 * a + 8.39034e-3 * a2
                }
            }
            Planet.MARS -> {
                distTerm - 1.601 + 2.267e-2 * a - 1.302e-4 * a2
            }
            Planet.JUPITER -> {
                distTerm - 9.395 - 3.7e-4 * a + 6.16e-4 * a2
            }
            Planet.SATURN -> {
                val sinBeta = sin(saturnEffectiveRingRad)
                distTerm - 8.914 - 1.825 * sinBeta + 0.026 * a - 0.378 * sinBeta * exp(-2.25 * a)
            }
        }
    }

    /**
     * Computes Julian Day (UT) and Julian Ephemeris Day (TT) from Gregorian calendar date and UTC hour.
     */
    private fun calculateJdUtAndJde(date: LocalDate, utcDecimalHour: Double): Pair<Double, Double> {
        var y = date.year
        var m = date.monthValue
        if (m <= 2) {
            y -= 1
            m += 12
        }
        val a = y / 100
        val b = 2 - a + (a / 4)
        val jdMidnight = floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + date.dayOfMonth + b - 1524.5
        val jdUt = jdMidnight + utcDecimalHour / 24.0
        val deltaT = calculateDeltaT(date.year, date.monthValue)
        val jde = jdUt + deltaT / 86400.0
        return jdUt to jde
    }

    /**
     * Converts an apparent geocentric state into topocentric horizontal coordinates
     * (altitude & azimuth) using Meeus Chapter 12 Apparent Sidereal Time and Chapter 40 diurnal parallax.
     */
    private fun toPlanetaryPosition(
        state: ApparentGeocentricState,
        jdUt: Double,
        lat: Double,
        lon: Double,
        elevationMeters: Double = 0.0,
    ): PlanetaryPosition {
        // 1. Greenwich Apparent Sidereal Time (Meeus Eq. 12.4 + Equation of the Equinoxes)
        val tUt = (jdUt - 2451545.0) / 36525.0
        val gmstDeg = 280.46061837 +
            360.98564736629 * (jdUt - 2451545.0) +
            0.000387933 * tUt * tUt -
            (tUt * tUt * tUt) / 38_710_000.0
        val eqOfEquinoxesDeg = state.deltaPsiDeg * cos(Math.toRadians(state.trueObliquityDeg))
        val lastDeg = normalizeDegrees(gmstDeg + eqOfEquinoxesDeg + lon)

        // Geocentric local hour angle
        val haRad = Math.toRadians(normalizeSignedDegrees(lastDeg - state.rightAscensionDeg))
        val decRad = Math.toRadians(state.declinationDeg)
        val latRad = Math.toRadians(lat)

        // 2. Topocentric diurnal parallax on WGS84 ellipsoid (Meeus Ch. 40, Eqs. 40.2–40.3)
        val u = atan(WGS84_B_OVER_A * tan(latRad))
        val elevRatio = elevationMeters / EARTH_EQUATORIAL_RADIUS_M
        val rhoSinPhiPrime = WGS84_B_OVER_A * sin(u) + elevRatio * sin(latRad)
        val rhoCosPhiPrime = cos(u) + elevRatio * cos(latRad)

        val distanceKm = state.geometricDistanceAu * AU_IN_KM
        val sinPi = (EARTH_EQUATORIAL_RADIUS_KM / distanceKm).coerceIn(0.0, 1.0)

        val cosDec = cos(decRad)
        val sinDec = sin(decRad)
        val denom = cosDec - rhoCosPhiPrime * sinPi * cos(haRad)
        val deltaRaRad = atan2(-rhoCosPhiPrime * sinPi * sin(haRad), denom)
        val topoHaRad = haRad - deltaRaRad
        val topoDecRad = atan2((sinDec - rhoSinPhiPrime * sinPi) * cos(deltaRaRad), denom)

        // 3. Local Horizontal Coordinates (Altitude & Azimuth clockwise from True North)
        val sinAlt = (sin(latRad) * sin(topoDecRad) + cos(latRad) * cos(topoDecRad) * cos(topoHaRad))
            .coerceIn(-1.0, 1.0)
        val altitudeDeg = Math.toDegrees(asin(sinAlt))

        val azY = sin(topoHaRad)
        val azX = cos(topoHaRad) * sin(latRad) - tan(topoDecRad) * cos(latRad)
        val azimuthDeg = normalizeDegrees(Math.toDegrees(atan2(azY, azX)) + 180.0)

        return PlanetaryPosition(
            altitude = altitudeDeg,
            azimuth = azimuthDeg,
            rightAscension = state.rightAscensionDeg,
            declination = state.declinationDeg,
            distanceKm = distanceKm,
            distanceAU = state.geometricDistanceAu,
            heliocentricDistanceAU = state.heliocentricDistanceAu,
            elongationDeg = state.elongationDeg,
            isEvening = state.isEvening,
            phaseAngleDeg = state.phaseAngleDeg,
            illuminatedFraction = state.illuminatedFraction,
            visualMagnitude = state.visualMagnitude,
            angularDiameterArcsec = state.angularDiameterArcsec,
            apparentEclipticLonDeg = state.apparentEclipticLonDeg,
            apparentEclipticLatDeg = state.apparentEclipticLatDeg,
            saturnRingTiltDeg = state.saturnRingTiltDeg,
        )
    }

    /**
     * Computes full apparent topocentric position and physical metrics for [planet]
     * at the given local [date], [decimalHour], UTC offset [tzOffsetHours], and observer coordinates.
     */
    fun calculatePosition(
        planet: Planet,
        date: LocalDate,
        decimalHour: Double,
        tzOffsetHours: Double,
        lat: Double,
        lon: Double,
        elevationMeters: Double = 0.0,
    ): PlanetaryPosition {
        val (jdUt, jde) = calculateJdUtAndJde(date, decimalHour - tzOffsetHours)
        val state = calculateApparentGeocentricState(planet, jde)
        return toPlanetaryPosition(state, jdUt, lat, lon, elevationMeters)
    }

    fun calculatePosition(
        planet: Planet,
        date: LocalDate,
        decimalHour: Double,
        tzOffsetHours: Double,
        coordinates: Coordinates,
    ): PlanetaryPosition = calculatePosition(
        planet = planet,
        date = date,
        decimalHour = decimalHour,
        tzOffsetHours = tzOffsetHours,
        lat = coordinates.latitude,
        lon = coordinates.longitude,
        elevationMeters = coordinates.altitude,
    )

    fun calculatePosition(
        planet: Planet,
        zonedDateTime: ZonedDateTime,
        lat: Double,
        lon: Double,
        elevationMeters: Double = 0.0,
    ): PlanetaryPosition {
        val decimalHour = zonedDateTime.hour +
            zonedDateTime.minute / 60.0 +
            zonedDateTime.second / 3600.0 +
            zonedDateTime.nano / 3_600_000_000_000.0
        val tzOffsetHours = zonedDateTime.offset.totalSeconds / 3600.0
        return calculatePosition(planet, zonedDateTime.toLocalDate(), decimalHour, tzOffsetHours, lat, lon, elevationMeters)
    }

    fun calculatePosition(
        planet: Planet,
        zonedDateTime: ZonedDateTime,
        coordinates: Coordinates,
    ): PlanetaryPosition = calculatePosition(
        planet = planet,
        zonedDateTime = zonedDateTime,
        lat = coordinates.latitude,
        lon = coordinates.longitude,
        elevationMeters = coordinates.altitude,
    )

    /**
     * Computes DST-safe daily planetary events (rise, set, culmination, visible duration,
     * and full multi-crossing list) for [planet] on [date] in [zoneId].
     */
    fun calculateDailyEvents(
        planet: Planet,
        date: LocalDate,
        zoneId: ZoneId,
        coordinates: Coordinates,
    ): PlanetaryDailyEvents {
        val timeline = LocalDayTimeline(date, zoneId)
        val targetAlt = ALT_RISE_SET - coordinates.horizonDipDeg
        return calculateDailyEventsInternal(
            planet = planet,
            timeline = timeline,
            lat = coordinates.latitude,
            lon = coordinates.longitude,
            elevationMeters = coordinates.altitude,
            targetAlt = targetAlt,
        )
    }

    fun calculateDailyEvents(
        planet: Planet,
        date: LocalDate,
        tzOffsetHours: Double,
        lat: Double,
        lon: Double,
        elevationMeters: Double = 0.0,
        horizonDipDeg: Double = 0.0,
    ): PlanetaryDailyEvents {
        val timeline = LocalDayTimeline.fixedOffset(date, tzOffsetHours)
        return calculateDailyEventsInternal(
            planet = planet,
            timeline = timeline,
            lat = lat,
            lon = lon,
            elevationMeters = elevationMeters,
            targetAlt = ALT_RISE_SET - horizonDipDeg,
        )
    }

    private fun calculateDailyEventsInternal(
        planet: Planet,
        timeline: LocalDayTimeline,
        lat: Double,
        lon: Double,
        elevationMeters: Double,
        targetAlt: Double,
    ): PlanetaryDailyEvents {
        val date = timeline.date
        val anchorOffset = timeline.startUtcAnchorOffsetHours
        val dayHours = timeline.durationHours

        fun evalPos(elapsedHour: Double): PlanetaryPosition = calculatePosition(
            planet = planet,
            date = date,
            decimalHour = elapsedHour,
            tzOffsetHours = anchorOffset,
            lat = lat,
            lon = lon,
            elevationMeters = elevationMeters,
        )

        // Scan in 15-minute intervals across the continuous physical day
        val stepHours = 0.25
        val numSteps = max(1, ceil(dayHours / stepHours).toInt())
        val actualStep = dayHours / numSteps
        val sampleTimes = DoubleArray(numSteps + 1) { i -> i * actualStep }
        val sampleAlts = DoubleArray(numSteps + 1) { i -> evalPos(sampleTimes[i]).altitude }

        // Detect all horizon crossings (handling brief grazings and multi-crossing days cleanly)
        val crossingElapsed = mutableListOf<Pair<Double, Boolean>>() // (elapsedHour, isRise)
        for (i in 0 until numSteps) {
            val f0 = sampleAlts[i] - targetAlt
            val f1 = sampleAlts[i + 1] - targetAlt
            if (f0 * f1 <= 0.0 && (f0 != 0.0 || f1 != 0.0)) {
                val isRise = f1 > f0
                val root = bisectCrossing(sampleTimes[i], sampleTimes[i + 1], f0, targetAlt) { h ->
                    evalPos(h).altitude
                }
                if (crossingElapsed.isEmpty() || abs(root - crossingElapsed.last().first) > 1e-3) {
                    crossingElapsed.add(root to isRise)
                }
            }
        }

        // Convert crossings to wall-clock RiseSetEvents
        val riseSetEvents = crossingElapsed.map { (elapsed, isRise) ->
            val pos = evalPos(elapsed)
            RiseSetEvent(
                timeHour = timeline.elapsedHourToWallClockHour(elapsed),
                azimuth = pos.azimuth,
                isRise = isRise,
            )
        }

        val firstRise = riseSetEvents.firstOrNull { it.isRise }
        val firstSet = riseSetEvents.firstOrNull { !it.isRise }

        // Compute exact total visible duration above targetAlt across [0, dayHours]
        var visibleDurationHours = 0.0
        val boundaries = buildList {
            add(0.0)
            crossingElapsed.forEach { add(it.first) }
            add(dayHours)
        }
        for (i in 0 until boundaries.size - 1) {
            val a = boundaries[i]
            val b = boundaries[i + 1]
            if (b - a > 1e-6) {
                val midAlt = evalPos(0.5 * (a + b)).altitude
                if (midAlt > targetAlt) {
                    visibleDurationHours += (b - a)
                }
            }
        }

        // Refine culmination (maximum altitude) with golden-section search
        var maxIdx = 0
        for (i in 1..numSteps) {
            if (sampleAlts[i] > sampleAlts[maxIdx]) maxIdx = i
        }
        val searchLow = sampleTimes[max(0, maxIdx - 1)]
        val searchHigh = sampleTimes[min(numSteps, maxIdx + 1)]
        val culmElapsed = goldenSectionMax(searchLow, searchHigh, tolerance = 1e-4) { h ->
            evalPos(h).altitude
        }
        val culmPos = evalPos(culmElapsed)
        val culmWallClock = timeline.elapsedHourToWallClockHour(culmElapsed)

        // Check for interior grazing peaks if no crossings were found on the 15-min grid
        val isUpAllDay = crossingElapsed.isEmpty() && visibleDurationHours >= dayHours - 1e-3
        val isDownAllDay = crossingElapsed.isEmpty() && visibleDurationHours <= 1e-3

        return PlanetaryDailyEvents(
            culmination = culmWallClock,
            culminationAltitude = culmPos.altitude,
            culminationAzimuth = culmPos.azimuth,
            rise = firstRise?.timeHour,
            riseAzimuth = firstRise?.azimuth,
            set = firstSet?.timeHour,
            setAzimuth = firstSet?.azimuth,
            isUpAllDay = isUpAllDay,
            isDownAllDay = isDownAllDay,
            visibleDurationHours = visibleDurationHours,
            culminationElapsedHours = culmElapsed,
            riseSetEvents = riseSetEvents,
        )
    }

    private fun bisectCrossing(
        t0: Double,
        t1: Double,
        f0Init: Double,
        targetAlt: Double,
        evalAlt: (Double) -> Double,
    ): Double {
        var low = t0
        var high = t1
        var fLow = f0Init
        repeat(24) {
            val mid = 0.5 * (low + high)
            val fMid = evalAlt(mid) - targetAlt
            if (fLow * fMid <= 0.0) {
                high = mid
            } else {
                low = mid
                fLow = fMid
            }
        }
        return 0.5 * (low + high)
    }

    private fun goldenSectionMax(
        aInit: Double,
        bInit: Double,
        tolerance: Double,
        f: (Double) -> Double,
    ): Double {
        var a = aInit
        var b = bInit
        var c = b - GOLDEN_RATIO_CONJ * (b - a)
        var d = a + GOLDEN_RATIO_CONJ * (b - a)
        var fc = f(c)
        var fd = f(d)
        while (b - a > tolerance) {
            if (fc < fd) {
                a = c
                c = d
                fc = fd
                d = a + GOLDEN_RATIO_CONJ * (b - a)
                fd = f(d)
            } else {
                b = d
                d = c
                fd = fc
                c = b - GOLDEN_RATIO_CONJ * (b - a)
                fc = f(c)
            }
        }
        return 0.5 * (a + b)
    }

    /**
     * Computes geometric geocentric distance (AU) for [planet] at [jde] (fast path without
     * full apparent equatorial reduction, used for apsis / closest-approach scanning).
     */
    private fun geometricDistanceAu(planet: Planet, jde: Double): Double {
        val tau = (jde - 2451545.0) / 365250.0
        val earth = SolarEphemeris.evaluateVsop87dEarth(tau)
        val p = planet.vsopTable.evaluate(tau)
        val cosB0 = cos(earth.latRad)
        val cosB = cos(p.latRad)
        val dx = p.radiusAu * cosB * cos(p.lonRad) - earth.radiusAu * cosB0 * cos(earth.lonRad)
        val dy = p.radiusAu * cosB * sin(p.lonRad) - earth.radiusAu * cosB0 * sin(earth.lonRad)
        val dz = p.radiusAu * sin(p.latRad) - earth.radiusAu * sin(earth.latRad)
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    /**
     * Finds the next closest approach (perigee / inferior conjunction / opposition) or
     * farthest approach (apogee / superior conjunction / conjunction) for [planet] after [startZdt].
     *
     * Scans in 1-day steps up to 850 days (exceeding Mars's longest synodic cycle) and refines
     * the extremum with golden-section search to `< 1 second`.
     */
    fun calculateNextApproach(
        planet: Planet,
        startZdt: ZonedDateTime,
        findClosest: Boolean = true,
    ): PlanetaryApproach {
        val utcDecimal = startZdt.toInstant().epochSecond / 86400.0 + 2440587.5
        val deltaT = calculateDeltaT(startZdt.year, startZdt.monthValue)
        val startJde = utcDecimal + deltaT / 86400.0

        val maxDays = 850
        var prevDist = geometricDistanceAu(planet, startJde)
        var currDist = geometricDistanceAu(planet, startJde + 1.0)
        var bestBracketCenter = startJde + 1.0

        for (day in 2..maxDays) {
            val nextDist = geometricDistanceAu(planet, startJde + day.toDouble())
            val isExtremum = if (findClosest) {
                currDist < prevDist && currDist <= nextDist
            } else {
                currDist > prevDist && currDist >= nextDist
            }
            if (isExtremum) {
                bestBracketCenter = startJde + (day - 1).toDouble()
                break
            }
            prevDist = currDist
            currDist = nextDist
        }

        // Golden-section refinement on [bestBracketCenter - 1, bestBracketCenter + 1]
        val refinedJde = goldenSectionMax(
            aInit = bestBracketCenter - 1.0,
            bInit = bestBracketCenter + 1.0,
            tolerance = 1e-5, // < 1 second
        ) { jde ->
            val d = geometricDistanceAu(planet, jde)
            if (findClosest) -d else d
        }

        val refinedDistAu = geometricDistanceAu(planet, refinedJde)
        val refinedJdUt = refinedJde - deltaT / 86400.0
        val epochSeconds = ((refinedJdUt - 2440587.5) * 86400.0).roundToLong()
        val exactZdt = ZonedDateTime.ofInstant(Instant.ofEpochSecond(epochSeconds), startZdt.zone)

        return PlanetaryApproach(
            dateTime = exactZdt,
            distanceAU = refinedDistAu,
            distanceKm = refinedDistAu * AU_IN_KM,
            isClosest = findClosest,
        )
    }

    data class PlanetaryDailyCurve(
        val timeHours: FloatArray,
        val altitudes: FloatArray,
        val azimuths: FloatArray,
    )

    /**
     * Fast 24-hour altitude & azimuth curve for [planet] using 3-point quadratic interpolation of
     * apparent geocentric `(RA, Dec)` across `[0h, 12h, 24h]` combined with exact per-step
     * topocentric sidereal transformation (`< 0.005°` error, ~50× faster than full VSOP per step).
     */
    fun calculateDailyCurve(
        planet: Planet,
        date: LocalDate,
        zoneId: ZoneId,
        coordinates: Coordinates,
        stepMinutes: Double = 10.0,
    ): PlanetaryDailyCurve {
        val timeline = LocalDayTimeline(date, zoneId)
        val totalElapsed = timeline.durationHours
        val safeStep = stepMinutes.coerceIn(2.0, 30.0)
        val steps = (totalElapsed * 60.0 / safeStep).toInt().coerceAtLeast(1)
        val anchorOffset = timeline.startUtcAnchorOffsetHours

        val (_, jde0) = calculateJdUtAndJde(date, 0.0 - anchorOffset)
        val (_, jde1) = calculateJdUtAndJde(date, totalElapsed * 0.5 - anchorOffset)
        val (_, jde2) = calculateJdUtAndJde(date, totalElapsed - anchorOffset)

        val s0 = calculateApparentGeocentricState(planet, jde0)
        val s1 = calculateApparentGeocentricState(planet, jde1)
        val s2 = calculateApparentGeocentricState(planet, jde2)

        // Unwrap right ascension around s1 so quadratic interpolation never crosses 0°/360° seam
        val ra1 = s1.rightAscensionDeg
        val ra0 = ra1 + normalizeSignedDegrees(s0.rightAscensionDeg - ra1)
        val ra2 = ra1 + normalizeSignedDegrees(s2.rightAscensionDeg - ra1)

        val dec0 = s0.declinationDeg
        val dec1 = s1.declinationDeg
        val dec2 = s2.declinationDeg

        val hours = FloatArray(steps + 1)
        val alts = FloatArray(steps + 1)
        val azs = FloatArray(steps + 1)

        for (i in 0..steps) {
            val elapsed = (i * safeStep / 60.0).coerceAtMost(totalElapsed)
            val wall = timeline.elapsedHourToWallClockHour(elapsed)
            val u = (elapsed / totalElapsed).coerceIn(0.0, 1.0)
            // Lagrange quadratic basis on u ∈ {0, 0.5, 1}
            val l0 = (1.0 - u) * (1.0 - 2.0 * u)
            val l1 = 4.0 * u * (1.0 - u)
            val l2 = u * (2.0 * u - 1.0)

            val interpRa = normalizeDegrees(l0 * ra0 + l1 * ra1 + l2 * ra2)
            val interpDec = l0 * dec0 + l1 * dec1 + l2 * dec2
            val interpState = s1.copy(
                rightAscensionDeg = interpRa,
                declinationDeg = interpDec,
            )

            val (jdUt, _) = calculateJdUtAndJde(date, elapsed - anchorOffset)
            val pos = toPlanetaryPosition(
                state = interpState,
                jdUt = jdUt,
                lat = coordinates.latitude,
                lon = coordinates.longitude,
                elevationMeters = coordinates.altitude,
            )
            hours[i] = wall.toFloat()
            alts[i] = pos.altitude.toFloat()
            azs[i] = pos.azimuth.toFloat()
        }

        return PlanetaryDailyCurve(
            timeHours = hours,
            altitudes = alts,
            azimuths = azs,
        )
    }

    /**
     * Computes apparent geocentric declination (degrees) at local noon on [date] for fast
     * Monthly/Yearly culmination and ecliptic-band trajectory calculations.
     */
    fun calculateDeclinationDeg(
        planet: Planet,
        date: LocalDate,
        zoneId: ZoneId,
    ): Double {
        val tzOffset = date.atTime(12, 0).atZone(zoneId).offset.totalSeconds / 3600.0
        val (_, jde) = calculateJdUtAndJde(date, 12.0 - tzOffset)
        return calculateApparentGeocentricState(planet, jde).declinationDeg
    }
}

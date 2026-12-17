package com.ephemeris.helios.utils.calc

import com.ephemeris.helios.utils.datastore.MoonColorTempMode
import com.ephemeris.helios.utils.datastore.MoonIlluminanceMode
import com.ephemeris.helios.utils.location.Coordinates
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.*

object MoonMetrics {

    private const val ATMOSPHERE_SCALE_HEIGHT = 8434.0
    private const val MOON_SEMI_DIAMETER_DEG = 0.258
    private const val AIR_MASS_AT_ZERO = 1.0 / (0.50572 * 0.0521265083015075) // 6.07995^-1.6364 ≈ 0.0521265 -> AM ≈ 37.92
    private const val ASTRONOMICAL_TWILIGHT_DEG = -18.0

    enum class LunarPhase(val displayName: String) {
        NEW_MOON("New Moon"),
        WAXING_CRESCENT("Waxing Crescent"),
        FIRST_QUARTER("First Quarter"),
        WAXING_GIBBOUS("Waxing Gibbous"),
        FULL_MOON("Full Moon"),
        WANING_GIBBOUS("Waning Gibbous"),
        LAST_QUARTER("Last Quarter"),
        WANING_CRESCENT("Waning Crescent")
    }

    data class LunarMetricsResult(
        val illuminationPercent: Double, // 0.0 to 100.0
        val isWaxing: Boolean,           // true from New Moon -> Full Moon, false from Full Moon -> New Moon
        val ageDays: Double,             // 0.0 to 29.53
        val phase: LunarPhase,
        val distanceKm: Double,          // Earth-Moon distance in kilometers
        val angularDiameterDegrees: Double, // Apparent visual size in the sky
        val isSupermoon: Boolean,
        /** Global Horizontal lunar illuminance (lux) — default illuminance metric (direct horizontal + ambient sky). */
        val illuminanceLux: Double,
        /** Direct beam lunar illuminance (lux). */
        val directIlluminanceLux: Double = illuminanceLux,
        /** Global Horizontal lunar illuminance (lux): alias for [illuminanceLux]. */
        val globalIlluminanceLux: Double = illuminanceLux,
        /** Diffuse / Ambient sky lunar illuminance (lux): Rayleigh-scattered moonlight (including lunar twilight). */
        val diffuseIlluminanceLux: Double = 0.0,
        val shadowRatio: Double,
        val airMass: Double,
        /** Physical direct lunar beam color temperature (K). */
        val colorTempKelvin: Double,
        /** Human dark-adapted perceived moonlight color temperature (K, Purkinje shift). */
        val perceivedColorTempKelvin: Double,
        /**
         * Position angle of the Moon's illuminated limb relative to the observer's local zenith
         * (`χ - q`, degrees, counter-clockwise from Zenith / vertical-up in the sky):
         *   `0°` = bright limb straight up ("smiling" crescent),
         *  `-90°` = bright limb right (Northern Hemisphere First Quarter at transit),
         *  `+90°` = bright limb left (Southern Hemisphere First Quarter / Northern Last Quarter),
         * `±180°` = bright limb straight down ("frowning" crescent).
         */
        val brightLimbZenithAngleDeg: Double = Double.NaN,
        /**
         * Position angle of the Moon's North rotation axis relative to the observer's local zenith
         * (`P - q`, degrees, counter-clockwise from Zenith / vertical-up in the sky):
         *   `0°` = Lunar North straight up (typical Northern Hemisphere transit),
         *  `+90°` / `-90°` = Lunar North horizontal (Equatorial rising/setting sideways Moon),
         * `±180°` = Lunar North straight down (Southern Hemisphere transit — Tycho at top).
         *
         * Decoupled from [brightLimbZenithAngleDeg] so lunar maria and craters never flip upside
         * down during waning phases or spin around opposition at Full Moon / lunar eclipses.
         */
        val lunarNorthZenithAngleDeg: Double = Double.NaN,
    ) {
        fun illuminanceFor(mode: MoonIlluminanceMode): Double = when (mode) {
            MoonIlluminanceMode.GLOBAL -> globalIlluminanceLux
            MoonIlluminanceMode.DIRECT -> directIlluminanceLux
        }

        fun colorTempFor(mode: MoonColorTempMode): Double = when (mode) {
            MoonColorTempMode.PURKINJE -> perceivedColorTempKelvin
            MoonColorTempMode.DIRECT -> colorTempKelvin
        }
    }

    /**
     * Advisories for when the Moon is above the horizon (so metrics are still computed),
     * yet too dim in practice for a human observer to notice shadows or lunar color temperature.
     */
    data class LunarMetricNoticeability(
        val shouldWarnUnnoticeableShadows: Boolean,
        val shadowsOnlyFaint: Boolean,
        val shouldWarnUnnoticeableColorTemp: Boolean,
    )

    private const val SHADOW_UNNOTICEABLE_MAX_LUX = 0.005 // 5 mlx (starlight/airglow floor ~1–2 mlx)
    private const val SHADOW_FAINT_MAX_LUX = 0.025        // 25 mlx (~Quarter Moon for crisp shadows)
    private const val COLOR_TEMP_UNNOTICEABLE_MAX_ILLUM_PERCENT = 1.0
    private const val COLOR_TEMP_UNNOTICEABLE_MAX_LUX = 0.0005 // 0.5 mlx
    private const val CIVIL_TWILIGHT_ALT_DEG = -6.0

    /**
     * Decides when to inform the user that lunar shadows or lunar color temperature
     * are not realistically noticeable (e.g., near New Moon, ultra-thin crescent, or
     * optionally when daylight/civil twilight overwhelms moonlight).
     *
     * Returns all-false when the Moon is below the horizon, since the UI already displays
     * an off/infinite state there.
     */
    @Suppress("unused")
    fun evaluateMetricNoticeability(
        metrics: LunarMetricsResult,
        sunElevationDeg: Double? = null,
    ): LunarMetricNoticeability {
        val isMoonUp = metrics.directIlluminanceLux > 0.0 && !metrics.colorTempKelvin.isNaN()
        if (!isMoonUp) {
            return LunarMetricNoticeability(
                shouldWarnUnnoticeableShadows = false,
                shadowsOnlyFaint = false,
                shouldWarnUnnoticeableColorTemp = false,
            )
        }

        val drownedOutBySun = sunElevationDeg != null && sunElevationDeg > CIVIL_TWILIGHT_ALT_DEG
        val shadowsUnnoticeable = drownedOutBySun || metrics.illuminanceLux < SHADOW_UNNOTICEABLE_MAX_LUX
        val shadowsFaint = !shadowsUnnoticeable && metrics.illuminanceLux < SHADOW_FAINT_MAX_LUX
        val colorTempUnnoticeable = drownedOutBySun ||
            metrics.illuminationPercent < COLOR_TEMP_UNNOTICEABLE_MAX_ILLUM_PERCENT ||
            metrics.illuminanceLux < COLOR_TEMP_UNNOTICEABLE_MAX_LUX

        return LunarMetricNoticeability(
            shouldWarnUnnoticeableShadows = shadowsUnnoticeable,
            shadowsOnlyFaint = shadowsFaint,
            shouldWarnUnnoticeableColorTemp = colorTempUnnoticeable,
        )
    }

    private data class LunarPhaseGeometry(
        val normalizedElongationDeg: Double,
        val signedPhaseAngleDeg: Double,
    )

    private data class LunarIlluminanceComponents(
        val directLux: Double,
        val diffuseLux: Double,
        val globalLux: Double,
    )

    private fun calculatePhaseGeometry(t: Double): LunarPhaseGeometry {
        // Core Lunar Arguments (Meeus Chapter 47)
        var dDeg = (297.8501921 + 445267.1114034 * t) % 360.0
        if (dDeg < 0.0) dDeg += 360.0
        val dRad = Math.toRadians(dDeg)

        val mDeg = (357.5291092 + 35999.0502909 * t) % 360.0
        val mRad = Math.toRadians(mDeg)

        val mPrimeDeg = (134.9633964 + 477198.8675055 * t) % 360.0
        val mPrimeRad = Math.toRadians(mPrimeDeg)

        // Phase Angle (Meeus Chapter 48): angle Sun-Moon-Earth, signed around 0° (Full Moon)
        val signedPhaseAngleDeg = 180.0 - dDeg -
            6.289 * sin(mPrimeRad) +
            2.100 * sin(mRad) -
            1.274 * sin(2 * dRad - mPrimeRad) -
            0.658 * sin(2 * dRad) -
            0.214 * sin(2 * mPrimeRad) -
            0.110 * sin(dRad)

        return LunarPhaseGeometry(
            normalizedElongationDeg = dDeg,
            signedPhaseAngleDeg = signedPhaseAngleDeg,
        )
    }

    private fun foldPhaseAngleToAlpha(signedPhaseAngleDeg: Double): Double {
        var alpha = abs(signedPhaseAngleDeg) % 360.0
        if (alpha > 180.0) alpha = 360.0 - alpha
        return alpha
    }

    private fun computeAirMass(altitudeDeg: Double, elevationModifier: Double): Double {
        val relativeAirMass = if (altitudeDeg >= 0.0) {
            val sinAlt = sin(Math.toRadians(altitudeDeg))
            val amDenominator = sinAlt + 0.50572 * (altitudeDeg + 6.07995).pow(-1.6364)
            1.0 / amDenominator
        } else {
            val absElev = abs(altitudeDeg)
            AIR_MASS_AT_ZERO + (14.891 * absElev) + (5.0 * absElev * absElev)
        }
        return relativeAirMass * elevationModifier
    }

    private fun computeExoAtmosphericLux(alphaDeg: Double, distanceKm: Double): Double {
        // 1. Exo-atmospheric visual magnitude (V) with opposition surge polynomial
        var visualMagnitude = -12.73 + 0.026 * alphaDeg + (4.0e-9) * alphaDeg.pow(4)

        // 2. Adjust magnitude for current Earth-Moon distance (closer moon = brighter)
        visualMagnitude += 5.0 * log10(distanceKm / 384400.0)

        // 3. Convert Magnitude to Lux: E = 10^((-m_V - 14.18) / 2.5)
        return 10.0.pow((-visualMagnitude - 14.18) / 2.5)
    }

    /**
     * Computes Direct Beam, Diffuse/Ambient Sky, and Global Horizontal lunar illuminance,
     * mirroring [SunMetrics]'s Liu-Jordan clear-sky + twilight scattering model with
     * cloud attenuation and ground-albedo multiple reflection.
     */
    private fun computeIlluminanceComponents(
        moonElevDeg: Double,
        horizonAltDeg: Double,
        alphaDeg: Double,
        distanceKm: Double,
        actualAirMass: Double,
        amElevationModifier: Double,
        conditions: AtmosphericConditions = AtmosphericConditions.DEFAULT,
    ): LunarIlluminanceComponents {
        val exoAtmosphericLux = computeExoAtmosphericLux(alphaDeg, distanceKm)
        val sinElev = sin(Math.toRadians(moonElevDeg))
        val smoothSinElev = SunMetrics.smoothDiffuseSinElev(sinElev)
        val altScale = SunMetrics.smoothTwilightAltitudeScale(sinElev, amElevationModifier)
        val cloudGlobalSwTransmittance = conditions.globalSwTransmittance()

        if (moonElevDeg <= horizonAltDeg) {
            val clearTwilightDiffuse = if (moonElevDeg > ASTRONOMICAL_TWILIGHT_DEG) {
                0.271 * exoAtmosphericLux * smoothSinElev * altScale
            } else {
                0.0
            }
            val cloudTwilightDiffuse = clearTwilightDiffuse * cloudGlobalSwTransmittance
            val twilightDiffuse = max(
                0.0,
                cloudTwilightDiffuse + conditions.groundSwExtraDiffuse(cloudTwilightDiffuse, smoothSinElev),
            )
            return LunarIlluminanceComponents(
                directLux = 0.0,
                diffuseLux = twilightDiffuse,
                globalLux = twilightDiffuse,
            )
        }

        val posSinElev = max(0.0, sinElev)
        val clearBeamTransmittance = 0.74.pow(actualAirMass)
        val clearDirectLux = exoAtmosphericLux * clearBeamTransmittance
        val clearDirectHorizontalLux = clearDirectLux * posSinElev

        // Unified C∞-smooth Liu-Jordan clear-sky + lunar twilight scatter (zero kink at 0°)
        val clearDiffuseLux = max(
            0.0,
            (0.271 - 0.2939 * clearBeamTransmittance) * exoAtmosphericLux * smoothSinElev * altScale,
        )
        val clearGlobalLux = clearDirectHorizontalLux + clearDiffuseLux

        val directLux = clearDirectLux * conditions.directBeamTransmittance()
        val directHorizontalLux = directLux * posSinElev
        val cloudGlobalLux = clearGlobalLux * cloudGlobalSwTransmittance
        val cloudDiffuseLux = max(
            clearDiffuseLux * cloudGlobalSwTransmittance,
            cloudGlobalLux - directHorizontalLux,
        )
        val groundExtraDiffuse = conditions.groundSwExtraDiffuse(
            downwellingBeforeGround = directHorizontalLux + cloudDiffuseLux,
            smoothSinElev = smoothSinElev,
        )
        val diffuseLux = max(0.0, cloudDiffuseLux + groundExtraDiffuse)
        val globalLux = directHorizontalLux + diffuseLux

        return LunarIlluminanceComponents(
            directLux = directLux,
            diffuseLux = diffuseLux,
            globalLux = globalLux,
        )
    }

    private fun computeColorTempKelvin(actualAirMass: Double): Double {
        // Smooth exponential Rayleigh reddening (matches SunMetrics' physical model):
        // 4100K baseline at zenith (AM=1), smoothly approaching 1800K at moonrise/moonset.
        return 1800.0 + 2300.0 * exp(-0.1 * (actualAirMass - 1.0))
    }

    /**
     * Estimates human-perceived moonlight color temperature accounting for the Purkinje effect
     * (CIE 191:2010 mesopic-to-scotopic rod dominance blended in perceptually uniform mireds).
     *
     * Direct moonlight is physically ~4100K at zenith, yet appears cool silvery-blue (~7000K–8000K)
     * to dark-adapted eyes because rods peak near 498 nm. Near the horizon, Rayleigh scattering
     * removes blue-green wavelengths so rising/setting Moons retain their warm amber/orange hue.
     */
    fun computePerceivedColorTempKelvin(
        physicalColorTempKelvin: Double,
        illuminanceLux: Double,
        landscapeReflectance: Double = AtmosphericConditions.BASELINE_LUNAR_REFLECTANCE,
    ): Double {
        if (physicalColorTempKelvin.isNaN() || illuminanceLux <= 0.0) return Double.NaN

        // Convert horizontal illuminance (lx) to landscape luminance (cd/m², default 18% reflectance).
        // Use a smooth Hill/sigmoid rod-dominance curve across the mesopic range (half-saturation at
        // 0.16 cd/m², the geometric midpoint of CIE 191's [0.005, 5.0] cd/m² bounds) so there are
        // no hard-clamp corners or artificial plateaus on bright Full Moon nights.
        val landscapeLuminance = illuminanceLux * (landscapeReflectance / PI)
        val rodFactor = 1.0 / (1.0 + (landscapeLuminance / 0.16).pow(0.75))

        // Short-wavelength availability for rod stimulation (drops sharply near the horizon)
        val normalizedBlue = ((physicalColorTempKelvin - 1800.0) / 2300.0).coerceIn(0.0, 1.0)
        val blueAvailability = normalizedBlue * normalizedBlue

        val scotopicTargetK = 8000.0
        val shiftWeight = rodFactor * blueAvailability
        val physicalMired = 1_000_000.0 / physicalColorTempKelvin
        val targetMired = 1_000_000.0 / scotopicTargetK
        val perceivedMired = physicalMired + shiftWeight * (targetMired - physicalMired)
        return 1_000_000.0 / perceivedMired
    }

    /**
     * Computes the observer's parallactic angle `q` (Meeus Eq. 14.1, pole-safe `cos(φ)`-scaled form)
     * in degrees, representing the clockwise rotation of Celestial North from the local Zenith
     * (negative when rising East, `0°` at southern transit in Northern Hemisphere, positive when
     * setting West, `±90°` at equatorial rise/set, `±180°` at northern transit in Southern Hemisphere).
     */
    internal fun computeParallacticAngleDeg(
        moonTopocentricDecDeg: Double,
        moonTopocentricHourAngleDeg: Double,
        observerLatDeg: Double,
    ): Double {
        val latRad = Math.toRadians(observerLatDeg)
        val topoDecRad = Math.toRadians(moonTopocentricDecDeg)
        val hRad = Math.toRadians(moonTopocentricHourAngleDeg)
        val qRad = atan2(
            cos(latRad) * sin(hRad),
            sin(latRad) * cos(topoDecRad) - cos(latRad) * sin(topoDecRad) * cos(hRad),
        )
        return normalizeSigned180(Math.toDegrees(qRad))
    }

    /**
     * Computes the orientation of the Moon's illuminated limb relative to the observer's local
     * zenith (`χ - q`, in degrees, counter-clockwise from vertical-up in the sky), using:
     * - Meeus Eq. 48.5 for the bright-limb position angle `χ` (CCW from Celestial North), and
     * - Meeus Eq. 14.1 (pole-safe `cos(φ)`-scaled form) for the parallactic angle `q`.
     */
    internal fun computeBrightLimbZenithAngleDeg(
        sunRaDeg: Double,
        sunDecDeg: Double,
        moonRaDeg: Double,
        moonDecDeg: Double,
        moonTopocentricDecDeg: Double,
        moonTopocentricHourAngleDeg: Double,
        observerLatDeg: Double,
    ): Double {
        val dAlpha = Math.toRadians(sunRaDeg - moonRaDeg)
        val sunDec = Math.toRadians(sunDecDeg)
        val moonDec = Math.toRadians(moonDecDeg)

        val chiDeg = Math.toDegrees(
            atan2(
                cos(sunDec) * sin(dAlpha),
                sin(sunDec) * cos(moonDec) - cos(sunDec) * sin(moonDec) * cos(dAlpha),
            ),
        )
        val qDeg = computeParallacticAngleDeg(
            moonTopocentricDecDeg = moonTopocentricDecDeg,
            moonTopocentricHourAngleDeg = moonTopocentricHourAngleDeg,
            observerLatDeg = observerLatDeg,
        )
        return normalizeSigned180(chiDeg - qDeg)
    }

    /**
     * Computes the Position Angle `P` of the Moon's North rotation axis (CCW / Eastward from
     * Celestial North, in `(-180°, +180°]`) following Meeus Chapter 53 & Cassini's Laws
     * (mean inclination of lunar equator to ecliptic `I = 1.54242°`, ascending node `Ω`).
     */
    internal fun computeLunarNorthAxisPaDeg(
        t: Double,
        moonRaDeg: Double,
        moonDecDeg: Double,
        trueObliquityDeg: Double,
        deltaPsiDeg: Double = 0.0,
    ): Double {
        val omegaDeg = 125.0445479 -
            1934.1362891 * t +
            0.0020754 * t * t +
            (t * t * t) / 467441.0 -
            (t * t * t * t) / 60616000.0 +
            deltaPsiDeg
        val omegaRad = Math.toRadians(omegaDeg)
        val inclRad = Math.toRadians(1.54242)
        val epsRad = Math.toRadians(trueObliquityDeg)

        // By Cassini's 3rd Law, the Moon's North spin pole tilts by I = 1.54242° from the
        // North Ecliptic Pole toward ecliptic longitude Ω + 90°.
        val xEcl = -sin(inclRad) * sin(omegaRad)
        val yEcl = sin(inclRad) * cos(omegaRad)
        val zEcl = cos(inclRad)

        // Rotate from Ecliptic to True Equatorial coordinates by obliquity ε
        val xEq = xEcl
        val yEq = yEcl * cos(epsRad) - zEcl * sin(epsRad)
        val zEq = yEcl * sin(epsRad) + zEcl * cos(epsRad)

        val poleRaRad = atan2(yEq, xEq)
        val poleDecRad = asin(zEq.coerceIn(-1.0, 1.0))

        val dAlpha = poleRaRad - Math.toRadians(moonRaDeg)
        val moonDecRad = Math.toRadians(moonDecDeg)
        val paRad = atan2(
            cos(poleDecRad) * sin(dAlpha),
            sin(poleDecRad) * cos(moonDecRad) - cos(poleDecRad) * sin(moonDecRad) * cos(dAlpha),
        )
        return normalizeSigned180(Math.toDegrees(paRad))
    }

    /**
     * Computes the orientation of the Moon's North rotation axis relative to the observer's
     * local zenith (`P - q`, degrees, counter-clockwise from vertical-up in the sky).
     */
    internal fun computeLunarNorthZenithAngleDeg(
        t: Double,
        moonRaDeg: Double,
        moonDecDeg: Double,
        trueObliquityDeg: Double,
        deltaPsiDeg: Double,
        moonTopocentricDecDeg: Double,
        moonTopocentricHourAngleDeg: Double,
        observerLatDeg: Double,
    ): Double {
        val axisPaDeg = computeLunarNorthAxisPaDeg(
            t = t,
            moonRaDeg = moonRaDeg,
            moonDecDeg = moonDecDeg,
            trueObliquityDeg = trueObliquityDeg,
            deltaPsiDeg = deltaPsiDeg,
        )
        val qDeg = computeParallacticAngleDeg(
            moonTopocentricDecDeg = moonTopocentricDecDeg,
            moonTopocentricHourAngleDeg = moonTopocentricHourAngleDeg,
            observerLatDeg = observerLatDeg,
        )
        return normalizeSigned180(axisPaDeg - qDeg)
    }

    private fun normalizeSigned180(deg: Double): Double {
        var angle = deg % 360.0
        if (angle > 180.0) angle -= 360.0
        if (angle <= -180.0) angle += 360.0
        return angle
    }

    fun calculateMetrics(
        time: ZonedDateTime,
        coordinates: Coordinates,
        conditions: AtmosphericConditions = AtmosphericConditions.DEFAULT,
    ): LunarMetricsResult {
        val position = LunarEphemeris.calculatePosition(
            time = time,
            coordinates = coordinates
        )
        val decimalHour = time.hour + (time.minute / 60.0) + (time.second / 3600.0)
        val tzOffsetHours = time.offset.totalSeconds / 3600.0
        val ttJdExact = calculateTtJulianDay(time.year, time.monthValue, time.dayOfMonth, decimalHour, tzOffsetHours)
        val t = (ttJdExact - 2451545.0) / 36525.0

        // Full Meeus Ch. 47 (Moon) & Ch. 25 (Sun) geocentric ecliptic coordinates for exact
        // apparent elongation (Δλ = 0° at true New Moon, 180° at true Full Moon; solar aberration -0.00569°).
        val moonEcliptic = LunarEphemeris.calculateGeocentricEcliptic(t)
        val sunEcliptic = SolarEphemeris.calculateEcliptic(t)
        var trueElongationDeg = (moonEcliptic.longitudeDeg - (sunEcliptic.trueLongitudeDeg - 0.00569)) % 360.0
        if (trueElongationDeg < 0.0) trueElongationDeg += 360.0

        // Exact 3D phase angle & illuminated fraction (Meeus Chapter 48, Eqs. 48.1–48.3)
        val psiRad = acos(
            (cos(Math.toRadians(moonEcliptic.latitudeDeg)) * cos(Math.toRadians(trueElongationDeg)))
                .coerceIn(-1.0, 1.0),
        )
        val sunDistanceKm = sunEcliptic.distanceAu * AU_TO_KM
        val phaseAngleRad = atan2(
            sunDistanceKm * sin(psiRad),
            moonEcliptic.distanceKm - sunDistanceKm * cos(psiRad),
        )
        val alphaDeg = Math.toDegrees(phaseAngleRad)
        val illuminationFraction = (1.0 + cos(phaseAngleRad)) / 2.0
        val illuminationPercent = illuminationFraction * 100.0

        // True waxing/waning & Moon Age anchored to exact Meeus Chapter 49 New Moon instant
        val isWaxing = trueElongationDeg < 180.0
        val lastNewMoonJde = calculateLastNewMoonJde(ttJdExact)
        val ageDays = (ttJdExact - lastNewMoonJde).coerceAtLeast(0.0)

        val phase = when (trueElongationDeg) {
            in 0.0..<6.0, in 354.0..360.0 -> LunarPhase.NEW_MOON
            in 6.0..<84.0 -> LunarPhase.WAXING_CRESCENT
            in 84.0..<96.0 -> LunarPhase.FIRST_QUARTER
            in 96.0..<174.0 -> LunarPhase.WAXING_GIBBOUS
            in 174.0..<186.0 -> LunarPhase.FULL_MOON
            in 186.0..<264.0 -> LunarPhase.WANING_GIBBOUS
            in 264.0..<276.0 -> LunarPhase.LAST_QUARTER
            in 276.0..<354.0 -> LunarPhase.WANING_CRESCENT
            else -> LunarPhase.NEW_MOON
        }

        // Apparent angular diameter in degrees (~0.49° at apogee to ~0.55° at perigee)
        val angularDiameterDegrees = Math.toDegrees(2.0 * asin(1737.4 / position.distanceKm))

        // Supermoon: Full Moon within 360,000 km perigee threshold
        val isSupermoon = (phase == LunarPhase.FULL_MOON || illuminationPercent >= 98.0) && (position.distanceKm <= 360000.0)

        val amElevationModifier = exp(-coordinates.altitude / ATMOSPHERE_SCALE_HEIGHT)
        var actualAirMass = 0.0
        var shadowRatio = 0.0
        var colorTempKelvin = Double.NaN
        var perceivedColorTempKelvin = Double.NaN

        val horizonAltDeg = coordinates.moonApparentHorizonAlt(position.distanceKm)
        val semiDiameterDeg = if (coordinates.useInstantaneousSemidiameter) {
            LunarEphemeris.calculateSemiDiameterDeg(position.distanceKm)
        } else {
            MOON_SEMI_DIAMETER_DEG
        }

        val isAboveHorizon = position.altitude > horizonAltDeg
        if (isAboveHorizon) {
            actualAirMass = computeAirMass(position.altitude, amElevationModifier)
        }

        val illuminance = computeIlluminanceComponents(
            moonElevDeg = position.altitude,
            horizonAltDeg = horizonAltDeg,
            alphaDeg = alphaDeg,
            distanceKm = position.distanceKm,
            actualAirMass = actualAirMass,
            amElevationModifier = amElevationModifier,
            conditions = conditions,
        )

        if (isAboveHorizon) {
            shadowRatio = if (conditions.isDirectShadowOccluded()) {
                0.0
            } else {
                computeShadowRatio(
                    geometricAltDeg = position.altitude,
                    horizonAltDeg = horizonAltDeg,
                    semiDiameterDeg = semiDiameterDeg,
                )
            }
            val clearColorTemp = computeColorTempKelvin(actualAirMass)
            colorTempKelvin = conditions.adjustDirectColorTemp(clearColorTemp)
            val purkinjePhysicalBase = if (colorTempKelvin.isNaN()) {
                conditions.adjustDiffuseColorTemp(clearColorTemp)
            } else {
                colorTempKelvin
            }
            val smoothSinElev = SunMetrics.smoothDiffuseSinElev(sin(Math.toRadians(position.altitude)))
            perceivedColorTempKelvin = computePerceivedColorTempKelvin(
                physicalColorTempKelvin = purkinjePhysicalBase,
                illuminanceLux = illuminance.globalLux,
                landscapeReflectance = conditions.effectiveLunarReflectance(smoothSinElev),
            )
        }

        // Apparent solar equatorial coordinates for exact bright-limb & lunar-north angles relative to zenith
        val nutation = calculateNutation(t)
        val sunApparentLonRad = Math.toRadians(sunEcliptic.trueLongitudeDeg + nutation.deltaPsiDeg - 0.00569)
        val trueObliquityDeg = calculateTrueObliquityDeg(t, nutation.deltaEpsDeg)
        val trueEpsRad = Math.toRadians(trueObliquityDeg)
        val sunRaDeg = Math.toDegrees(
            atan2(cos(trueEpsRad) * sin(sunApparentLonRad), cos(sunApparentLonRad)),
        )
        val sunDecDeg = Math.toDegrees(
            asin((sin(trueEpsRad) * sin(sunApparentLonRad)).coerceIn(-1.0, 1.0)),
        )
        val brightLimbZenithAngleDeg = computeBrightLimbZenithAngleDeg(
            sunRaDeg = sunRaDeg,
            sunDecDeg = sunDecDeg,
            moonRaDeg = position.rightAscension,
            moonDecDeg = position.declination,
            moonTopocentricDecDeg = position.topocentricDeclination,
            moonTopocentricHourAngleDeg = position.topocentricHourAngle,
            observerLatDeg = coordinates.latitude,
        )
        val lunarNorthZenithAngleDeg = computeLunarNorthZenithAngleDeg(
            t = t,
            moonRaDeg = position.rightAscension,
            moonDecDeg = position.declination,
            trueObliquityDeg = trueObliquityDeg,
            deltaPsiDeg = nutation.deltaPsiDeg,
            moonTopocentricDecDeg = position.topocentricDeclination,
            moonTopocentricHourAngleDeg = position.topocentricHourAngle,
            observerLatDeg = coordinates.latitude,
        )

        return LunarMetricsResult(
            illuminationPercent = illuminationPercent,
            isWaxing = isWaxing,
            ageDays = ageDays,
            phase = phase,
            distanceKm = round(position.distanceKm),
            angularDiameterDegrees = round(angularDiameterDegrees * 1000) / 1000.0,
            isSupermoon = isSupermoon,
            illuminanceLux = illuminance.globalLux,
            directIlluminanceLux = illuminance.directLux,
            globalIlluminanceLux = illuminance.globalLux,
            diffuseIlluminanceLux = illuminance.diffuseLux,
            shadowRatio = shadowRatio,
            airMass = actualAirMass,
            colorTempKelvin = colorTempKelvin,
            perceivedColorTempKelvin = perceivedColorTempKelvin,
            brightLimbZenithAngleDeg = brightLimbZenithAngleDeg,
            lunarNorthZenithAngleDeg = lunarNorthZenithAngleDeg,
        )
    }

    /**
     * Single-pass batch metrics calculator for 1,441-point daily lunar charts (mirrors [SunMetrics]).
     * [outIlluminance] receives Global Horizontal lunar illuminance (default).
     */
    fun calculateMetrics(
        date: LocalDate,
        hoursCalc: DoubleArray,
        tzOffsetHours: Double,
        moonElevationsDeg: FloatArray,
        distancesKm: DoubleArray,
        observerAltitudeMeters: Double,
        horizonAltDeg: Double,
        outIlluminance: FloatArray,
        outShadowRatio: FloatArray,
        outColorTemp: FloatArray,
        outAirMass: FloatArray,
        outDirectIlluminance: FloatArray? = null,
        outDiffuseIlluminance: FloatArray? = null,
        outDirectColorTemp: FloatArray? = null,
        conditions: AtmosphericConditions = AtmosphericConditions.DEFAULT,
    ) {
        calculateMetrics(
            date = date,
            hoursCalc = hoursCalc,
            zoneId = LocalDayTimeline.fixedOffset(date, tzOffsetHours).zoneId,
            moonElevationsDeg = moonElevationsDeg,
            distancesKm = distancesKm,
            observerAltitudeMeters = observerAltitudeMeters,
            horizonAltDeg = horizonAltDeg,
            outIlluminance = outIlluminance,
            outShadowRatio = outShadowRatio,
            outColorTemp = outColorTemp,
            outAirMass = outAirMass,
            outDirectIlluminance = outDirectIlluminance,
            outDiffuseIlluminance = outDiffuseIlluminance,
            outDirectColorTemp = outDirectColorTemp,
            conditions = conditions,
        )
    }

    /**
     * DST-aware single-pass batch metrics calculator for 1,441-point daily lunar charts.
     */
    fun calculateMetrics(
        date: LocalDate,
        hoursCalc: DoubleArray,
        zoneId: ZoneId,
        moonElevationsDeg: FloatArray,
        distancesKm: DoubleArray,
        observerAltitudeMeters: Double,
        horizonAltDeg: Double,
        outIlluminance: FloatArray,
        outShadowRatio: FloatArray,
        outColorTemp: FloatArray,
        outAirMass: FloatArray,
        outDirectIlluminance: FloatArray? = null,
        outDiffuseIlluminance: FloatArray? = null,
        outDirectColorTemp: FloatArray? = null,
        conditions: AtmosphericConditions = AtmosphericConditions.DEFAULT,
    ) {
        val size = moonElevationsDeg.size
        val amElevationModifier = exp(-observerAltitudeMeters / ATMOSPHERE_SCALE_HEIGHT)
        val shadowOccluded = conditions.isDirectShadowOccluded()
        val timeline = LocalDayTimeline(date, zoneId)
        val anchorOffset = timeline.startUtcAnchorOffsetHours
        val dayHours = timeline.durationHours

        // Signed phase angle changes smoothly (~-12°/day), so interpolating its unwrapped value
        // between local start-of-day and end-of-day (23h/24h/25h) accurately captures Full/New Moon crossings.
        val t0 = calculateJulianCentury(date.year, date.monthValue, date.dayOfMonth, 0.0, anchorOffset)
        val tEnd = calculateJulianCentury(date.year, date.monthValue, date.dayOfMonth, dayHours, anchorOffset)
        val signedPhase0 = calculatePhaseGeometry(t0).signedPhaseAngleDeg
        var deltaPhase = calculatePhaseGeometry(tEnd).signedPhaseAngleDeg - signedPhase0
        while (deltaPhase > 180.0) deltaPhase -= 360.0
        while (deltaPhase < -180.0) deltaPhase += 360.0

        for (i in 0 until size) {
            val moonElevDeg = moonElevationsDeg[i].toDouble()
            val frac = timeline.wallClockHourToElapsedHour(hoursCalc[i]) / dayHours
            val alphaDeg = foldPhaseAngleToAlpha(signedPhase0 + frac * deltaPhase)

            if (moonElevDeg <= horizonAltDeg) {
                outAirMass[i] = 0f
                outShadowRatio[i] = 0f
                outColorTemp[i] = Float.NaN
                outDirectColorTemp?.set(i, Float.NaN)

                val illuminance = computeIlluminanceComponents(
                    moonElevDeg = moonElevDeg,
                    horizonAltDeg = horizonAltDeg,
                    alphaDeg = alphaDeg,
                    distanceKm = distancesKm[i],
                    actualAirMass = 0.0,
                    amElevationModifier = amElevationModifier,
                    conditions = conditions,
                )
                outIlluminance[i] = illuminance.globalLux.toFloat()
                outDirectIlluminance?.set(i, 0f)
                outDiffuseIlluminance?.set(i, illuminance.diffuseLux.toFloat())
                continue
            }

            val actualAirMass = computeAirMass(moonElevDeg, amElevationModifier)
            outAirMass[i] = actualAirMass.toFloat()

            val illuminance = computeIlluminanceComponents(
                moonElevDeg = moonElevDeg,
                horizonAltDeg = horizonAltDeg,
                alphaDeg = alphaDeg,
                distanceKm = distancesKm[i],
                actualAirMass = actualAirMass,
                amElevationModifier = amElevationModifier,
                conditions = conditions,
            )
            outIlluminance[i] = illuminance.globalLux.toFloat()
            outDirectIlluminance?.set(i, illuminance.directLux.toFloat())
            outDiffuseIlluminance?.set(i, illuminance.diffuseLux.toFloat())

            outShadowRatio[i] = if (shadowOccluded) {
                0f
            } else {
                computeShadowRatio(
                    geometricAltDeg = moonElevDeg,
                    horizonAltDeg = horizonAltDeg,
                    semiDiameterDeg = MOON_SEMI_DIAMETER_DEG,
                ).toFloat()
            }

            val clearPhysicalColorTemp = computeColorTempKelvin(actualAirMass)
            val directColorTemp = conditions.adjustDirectColorTemp(clearPhysicalColorTemp)
            outDirectColorTemp?.set(i, directColorTemp.toFloat())
            val purkinjePhysicalBase = if (directColorTemp.isNaN()) {
                conditions.adjustDiffuseColorTemp(clearPhysicalColorTemp)
            } else {
                directColorTemp
            }
            val smoothSinElev = SunMetrics.smoothDiffuseSinElev(sin(Math.toRadians(moonElevDeg)))
            outColorTemp[i] = computePerceivedColorTempKelvin(
                physicalColorTempKelvin = purkinjePhysicalBase,
                illuminanceLux = illuminance.globalLux,
                landscapeReflectance = conditions.effectiveLunarReflectance(smoothSinElev),
            ).toFloat()
        }
    }

    /**
     * Calculates the peak physical metrics for the Moon on a given day.
     * This evaluates the light and atmospheric conditions at the exact second of Culmination.
     * Returns null if the Moon does not culminate on this specific calendar day.
     */
    fun calculatePeakMetrics(
        time: ZonedDateTime, // Pass any time during the target day
        coordinates: Coordinates,
        dailyEvents: LunarEphemeris.LunarDailyEvents? = null,
        conditions: AtmosphericConditions = AtmosphericConditions.DEFAULT,
    ): LunarMetricsResult? {
        // 1. Reuse precomputed daily events when available to avoid scanning the day twice
        val resolvedEvents = dailyEvents ?: LunarEphemeris.calculateDailyEvents(
            time = time,
            coordinates = coordinates
        )

        // If the moon does not culminate today (due to the 24h 50m lunar cycle), there is no peak.
        val culminationElapsedHour = resolvedEvents.culminationElapsedHours ?: return null

        // 2. Construct the exact unambiguous ZonedDateTime of the peak (handles 23h/25h DST days)
        val peakTime = LocalDayTimeline(time.toLocalDate(), time.zone)
            .elapsedHourToZonedDateTime(culminationElapsedHour)

        // 3. Run the full physics engine at that exact second
        return calculateMetrics(
            time = peakTime,
            coordinates = coordinates,
            conditions = conditions,
        )
    }

    private const val AU_TO_KM = 149_597_870.7
    private const val NEW_MOON_EPOCH_JDE = 2451550.09766
    private const val SYNODIC_MONTH_DAYS = 29.530588861

    /**
     * Returns the Julian Ephemeris Day (TT) of the most recent true New Moon at or before [ttJdExact]
     * using Meeus Chapter 49 (*Phases of the Moon*, 2nd ed., pp. 349–352, accurate to ~1 minute).
     */
    internal fun calculateLastNewMoonJde(ttJdExact: Double): Double {
        var k = floor((ttJdExact - NEW_MOON_EPOCH_JDE) / SYNODIC_MONTH_DAYS).toLong()
        var jde = calculateNewMoonJde(k)
        while (jde > ttJdExact) {
            k -= 1L
            jde = calculateNewMoonJde(k)
        }
        var nextJde = calculateNewMoonJde(k + 1L)
        while (nextJde <= ttJdExact) {
            k += 1L
            jde = nextJde
            nextJde = calculateNewMoonJde(k + 1L)
        }
        return jde
    }

    /**
     * Evaluates the true New Moon instant (JDE in TT) for integer lunation index [k]
     * (`k = 0` is the New Moon of 2000 Jan 6, Meeus Chapter 49).
     */
    internal fun calculateNewMoonJde(k: Long): Double {
        val kd = k.toDouble()
        val t = kd / 1236.85
        val t2 = t * t
        val t3 = t2 * t
        val t4 = t3 * t

        // Mean New Moon (Meeus Eq. 49.1)
        val jde0 = NEW_MOON_EPOCH_JDE +
            SYNODIC_MONTH_DAYS * kd +
            0.00015437 * t2 -
            0.000000150 * t3 +
            0.00000000073 * t4

        val e = 1.0 - 0.002516 * t - 0.0000074 * t2
        val e2 = e * e

        // Fundamental arguments in radians (Meeus Eqs. 49.4–49.7)
        val m = Math.toRadians(2.5534 + 29.10535670 * kd - 0.0000014 * t2 - 0.00000011 * t3)
        val mPrime = Math.toRadians(201.5643 + 385.81693528 * kd + 0.0107582 * t2 + 0.00001238 * t3 - 0.000000058 * t4)
        val f = Math.toRadians(160.7108 + 390.67050284 * kd - 0.0016118 * t2 - 0.00000227 * t3 + 0.000000011 * t4)
        val omega = Math.toRadians(124.7746 - 1.56375588 * kd + 0.0020672 * t2 + 0.00000215 * t3)

        // Principal New Moon periodic corrections (days, Meeus p. 351)
        val principalCorrection =
            -0.40720 * sin(mPrime) +
            0.17241 * e * sin(m) +
            0.01608 * sin(2.0 * mPrime) +
            0.01039 * sin(2.0 * f) +
            0.00739 * e * sin(mPrime - m) -
            0.00514 * e * sin(mPrime + m) +
            0.00208 * e2 * sin(2.0 * m) -
            0.00111 * sin(mPrime - 2.0 * f) -
            0.00057 * sin(mPrime + 2.0 * f) +
            0.00056 * e * sin(2.0 * mPrime + m) -
            0.00042 * sin(3.0 * mPrime) +
            0.00042 * e * sin(m + 2.0 * f) +
            0.00038 * e * sin(m - 2.0 * f) -
            0.00024 * e * sin(2.0 * mPrime - m) -
            0.00017 * sin(omega) -
            0.00007 * sin(mPrime + 2.0 * m) +
            0.00004 * sin(2.0 * mPrime - 2.0 * f) +
            0.00004 * sin(3.0 * m) +
            0.00003 * sin(mPrime + m - 2.0 * f) +
            0.00003 * sin(2.0 * mPrime + 2.0 * f) -
            0.00003 * sin(mPrime + m + 2.0 * f) +
            0.00003 * sin(mPrime - m + 2.0 * f) -
            0.00002 * sin(mPrime - m - 2.0 * f) -
            0.00002 * sin(3.0 * mPrime + m) +
            0.00002 * sin(4.0 * mPrime)

        // Planetary arguments A1..A14 (days, Meeus pp. 351–352)
        val planetaryCorrection =
            0.000325 * sin(Math.toRadians(299.77 + 0.107408 * kd - 0.009173 * t2)) +
            0.000165 * sin(Math.toRadians(251.88 + 0.016321 * kd)) +
            0.000164 * sin(Math.toRadians(251.83 + 26.651886 * kd)) +
            0.000126 * sin(Math.toRadians(349.42 + 36.412478 * kd)) +
            0.000110 * sin(Math.toRadians(84.66 + 18.206239 * kd)) +
            0.000062 * sin(Math.toRadians(141.74 + 53.303771 * kd)) +
            0.000060 * sin(Math.toRadians(207.14 + 2.453732 * kd)) +
            0.000056 * sin(Math.toRadians(154.84 + 7.306860 * kd)) +
            0.000047 * sin(Math.toRadians(34.52 + 27.261239 * kd)) +
            0.000042 * sin(Math.toRadians(207.19 + 0.121824 * kd)) +
            0.000040 * sin(Math.toRadians(291.34 + 1.844379 * kd)) +
            0.000037 * sin(Math.toRadians(161.72 + 24.198154 * kd)) +
            0.000035 * sin(Math.toRadians(239.56 + 25.513099 * kd)) +
            0.000023 * sin(Math.toRadians(331.55 + 3.592518 * kd))

        return jde0 + principalCorrection + planetaryCorrection
    }

    private fun calculateTtJulianDay(year: Int, month: Int, day: Int, decimalHour: Double, tzOffsetHours: Double): Double {
        var y = year
        var m = month
        if (m <= 2) {
            y -= 1
            m += 12
        }
        val a = y / 100
        val b = 2 - a + (a / 4)

        val jdMidnight = floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + day + b - 1524.5
        val utcDecimalHour = decimalHour - tzOffsetHours
        val jdExact = jdMidnight + (utcDecimalHour / 24.0)
        val deltaTSeconds = calculateDeltaT(year, month)
        return jdExact + (deltaTSeconds / 86400.0)
    }

    private fun calculateJulianCentury(year: Int, month: Int, day: Int, decimalHour: Double, tzOffsetHours: Double): Double {
        val ttJdExact = calculateTtJulianDay(year, month, day, decimalHour, tzOffsetHours)
        return (ttJdExact - 2451545.0) / 36525.0
    }
}

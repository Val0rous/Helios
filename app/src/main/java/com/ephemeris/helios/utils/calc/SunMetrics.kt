package com.ephemeris.helios.utils.calc

import com.ephemeris.helios.utils.datastore.ColorTempMode
import com.ephemeris.helios.utils.datastore.IlluminanceMode
import com.ephemeris.helios.utils.datastore.IrradianceMode
import kotlin.math.*

object SunMetrics {
    private const val SOLAR_CONSTANT = 1361.0
    private const val DIRECT_LUMINOUS_EFFICACY = 105.0
    private const val NAUTICAL_TWILIGHT_DEG = -12.0
    private const val ASTRONOMICAL_TWILIGHT_DEG = -18.0
    private const val DEFAULT_OZONE_DU = 300.0
    private const val MIN_OZONE_DU = 80.0
    private const val ATMOSPHERE_SCALE_HEIGHT = 8434.0
    private const val SUN_SEMI_DIAMETER_DEG = 0.266

    /** Global-mean 550 nm Aerosol Optical Depth implicitly assumed by KNMI TEMIS & Meinel clear-sky baselines. */
    const val DEFAULT_AOD_550 = 0.15
    /** Standard mid-latitude column precipitable water vapor (cm) implicitly assumed by Meinel clear-sky baseline. */
    const val BASELINE_PWV_CM = 1.5
    private const val AEROSOL_SCALE_HEIGHT = 2000.0
    private const val UV_AOD_EXTINCTION = 0.30
    private const val BROADBAND_BEAM_AOD_COEFF = 0.78

    // Softplus transition scale for diffuse sky scattering across the horizon:
    // gives C∞ continuity between twilight exponential sky glow (~3.9 lux at -6°, ~320 lux at sunrise,
    // ~570 lux at 0°) and daytime Liu-Jordan diffuse irradiance with zero kink at 0°.
    private const val DIFFUSE_SOFTPLUS_SCALE = 0.0195

    // Exact Kasten-Young air mass value & derivative at 0° for C1-smooth sub-zero continuation
    private val AIR_MASS_AT_ZERO = 1.0 / (0.50572 * 6.07995.pow(-1.6364))
    private const val AIR_MASS_SLOPE_AT_ZERO = 14.891

    // KNMI TEMIS v2.x (Allaart et al. 2004 / 2017) clear-sky erythemal UV parameterization constants
    private const val TEMIS_S = 2.0877
    private const val TEMIS_TAU = 1.0597
    private const val TEMIS_EPSILON = 0.2755
    private const val TEMIS_F = 0.0477
    private const val TEMIS_G = 1.6325
    private const val TEMIS_H = 5.6499
    private const val TEMIS_J = 0.0485
    private const val UVI_PER_WATT_PER_SQM = 40.0
    // Exact logarithmic slope d(ln UVW)/d(elevDeg) of TEMIS at 0°+ (~0.22244 / deg) for C1-smooth twilight decay
    private val TEMIS_TWILIGHT_DECAY_PER_DEG =
        (1.0 / TEMIS_EPSILON + TEMIS_TAU / (TEMIS_EPSILON * TEMIS_EPSILON)) *
            (1.0 - TEMIS_EPSILON) * (PI / 180.0)
    private val TEMIS_HORIZON_BASE = TEMIS_S * TEMIS_EPSILON * exp(-TEMIS_TAU / TEMIS_EPSILON)
    // Non-ozone clear-sky Rayleigh + boundary-layer aerosol UV altitude gain (~5.4%/km near sea level,
    // tapering with barometric pressure; combines with tropospheric ozone removal for ~6.5–7%/km total)
    private const val UV_ALTITUDE_PRESSURE_GAIN = 0.48
    private const val MIN_UV_ALTITUDE_MODIFIER = 0.85

    data class SunMetricsResult(
        /** Direct Normal Irradiance (DNI, W/m²) — default irradiance metric. */
        val irradiance: Double,
        /** Global Horizontal Irradiance (GHI, W/m²): direct horizontal beam + diffuse sky. */
        val globalIrradiance: Double = irradiance,
        /** Diffuse Horizontal Irradiance (DHI, W/m²): scattered ambient sky radiation. */
        val diffuseIrradiance: Double = 0.0,
        val uvIntensity: Double,
        /** Global Horizontal Illuminance (lux) — default illuminance metric (direct horizontal + ambient sky). */
        val luminance: Double,
        /** Direct beam illuminance (lux). */
        val directIlluminance: Double = luminance,
        /** Global Horizontal Illuminance (lux): alias for [luminance]. */
        val globalIlluminance: Double = luminance,
        /** Diffuse / Ambient sky illuminance (lux): scattered skylight (including twilight). */
        val diffuseIlluminance: Double = 0.0,
        val shadowRatio: Double,
        val airMass: Double,
        /** Direct beam solar color temperature (K) — default color temperature metric. */
        val colorTemp: Double,
        /** Global Horizontal daylight color temperature (K): mired-weighted blend of direct + sky. */
        val globalColorTemp: Double = colorTemp,
        /** Diffuse / Ambient open-shade skylight color temperature (K), including blue hour/twilight. */
        val diffuseColorTemp: Double = Double.NaN,
        val distanceKm: Double,
        val distanceAu: Double,
        val solarSpeed: Double
    ) {
        fun irradianceFor(mode: IrradianceMode): Double = when (mode) {
            IrradianceMode.DIRECT -> irradiance
            IrradianceMode.GLOBAL -> globalIrradiance
            IrradianceMode.DIFFUSE -> diffuseIrradiance
        }

        fun illuminanceFor(mode: IlluminanceMode): Double = when (mode) {
            IlluminanceMode.GLOBAL -> globalIlluminance
            IlluminanceMode.DIRECT -> directIlluminance
            IlluminanceMode.DIFFUSE -> diffuseIlluminance
        }

        fun colorTempFor(mode: ColorTempMode): Double = when (mode) {
            ColorTempMode.DIRECT -> colorTemp
            ColorTempMode.GLOBAL -> globalColorTemp
            ColorTempMode.DIFFUSE -> diffuseColorTemp
        }
    }

    private fun smoothstep(t: Double): Double {
        val x = t.coerceIn(0.0, 1.0)
        return x * x * (3.0 - (2.0 * x))
    }

    /**
     * C∞-smooth softplus replacement for `max(0, sin(elev))` in clear-sky diffuse sky scattering.
     * Matches exponential twilight sky decay below the horizon and converges exponentially to exact
     * `sin(elev)` above +5° with zero kink at 0°.
     */
    internal fun smoothDiffuseSinElev(sinElev: Double): Double {
        val scaled = sinElev / DIFFUSE_SOFTPLUS_SCALE
        return when {
            scaled > 20.0 -> sinElev
            scaled < -30.0 -> 0.0
            else -> DIFFUSE_SOFTPLUS_SCALE * ln1p(exp(scaled))
        }
    }

    /**
     * Smooth altitude attenuation factor for diffuse sky scattering: applies barometric pressure
     * scaling in twilight (thinner high-altitude air scatters less twilight glow) and converges smoothly
     * to 1.0 in daytime (where Liu-Jordan already accounts for altitude via higher direct beam transmittance).
     */
    internal fun smoothTwilightAltitudeScale(sinElev: Double, amElevationModifier: Double): Double {
        if (amElevationModifier == 1.0) return 1.0
        val scaled = sinElev / DIFFUSE_SOFTPLUS_SCALE
        val twilightWeight = when {
            scaled > 20.0 -> 0.0
            scaled < -20.0 -> 1.0
            else -> 1.0 / (1.0 + exp(scaled))
        }
        return 1.0 + (amElevationModifier - 1.0) * twilightWeight
    }

    private fun computeDiffuseColorTempKelvin(
        sunElevDeg: Double,
        smoothSinElev: Double,
        amElevationModifier: Double,
    ): Double {
        if (sunElevDeg <= NAUTICAL_TWILIGHT_DEG) return Double.NaN
        // Clear-sky Rayleigh skylight (~8,500 K near horizon -> ~11,500 K at zenith) plus
        // Chappuis ozone absorption blue-hour bump peaking around -4.5° (~13,000 K).
        val baseSkyK = 8500.0 + (3000.0 * smoothSinElev.pow(0.6))
        val blueHourShift = 4500.0 * exp(-((sunElevDeg + 4.5) / 3.5).pow(2))
        val altitudeClarityFactor = 1.0 + 0.12 * (1.0 - amElevationModifier)
        return (baseSkyK + blueHourShift) * altitudeClarityFactor
    }

    /**
     * Computes boundary-layer altitude-tapered excess 550 nm aerosol optical depth relative to
     * [DEFAULT_AOD_550]. Strictly `0.0` when `aod550 == DEFAULT_AOD_550` so default clear-sky
     * benchmarks and altitude UV scaling remain completely unchanged with zero double-counting.
     */
    private fun effectiveDeltaAod(aod550: Double, observerAltitudeMeters: Double): Double {
        val rawDelta = aod550.coerceIn(0.01, 2.0) - DEFAULT_AOD_550
        if (rawDelta == 0.0) return 0.0
        val altScale = exp(-observerAltitudeMeters.coerceAtLeast(-500.0) / AEROSOL_SCALE_HEIGHT)
        return rawDelta * altScale
    }

    /**
     * Estimates total column precipitable water vapor (cm) from surface temperature (°C) and
     * relative humidity (%) using Magnus saturation vapor pressure + Prata (1996) QJRMS scaling.
     * Standard mid-latitude reference (~15°C, 55% RH) yields ~1.5 cm ([BASELINE_PWV_CM]).
     */
    fun estimatePrecipitableWaterCm(tempC: Double, humidityPercent: Int): Double {
        if (!tempC.isFinite()) return BASELINE_PWV_CM
        val t = tempC.coerceIn(-60.0, 60.0)
        val rh = humidityPercent.coerceIn(0, 100) / 100.0
        val esHpa = 6.1094 * exp((17.625 * t) / (t + 243.04))
        val eHpa = rh * esHpa
        val tempK = t + 273.15
        return ((46.5 * eHpa) / tempK).coerceIn(0.15, 7.5)
    }

    /**
     * Lacis & Hansen (1974) broadband near-infrared solar water-vapor absorptance along optical
     * water path `u = pwvCm * airMass` (cm).
     */
    private fun waterVaporAbsorptance(opticalPathCm: Double): Double {
        val u = opticalPathCm.coerceAtLeast(0.0)
        return (2.9 * u) / ((1.0 + 141.5 * u).pow(0.635) + 5.925 * u)
    }

    /**
     * Broadband solar irradiance transmittance ratio for precipitable water vapor [pwvCm] relative
     * to [BASELINE_PWV_CM] (`1.5 cm`). Applied exclusively to broadband W/m² (water vapor absorbs
     * near-infrared radiation while remaining virtually transparent across visible lux and UV).
     * Strictly `1.0` at [BASELINE_PWV_CM].
     */
    fun waterVaporBroadbandRatio(pwvCm: Double, relativeAirMass: Double): Double {
        if (!pwvCm.isFinite() || abs(pwvCm - BASELINE_PWV_CM) < 1e-4) return 1.0
        val am = relativeAirMass.coerceAtLeast(0.5)
        val smoothAm = am / (1.0 + am / 14.0)
        val tObs = 1.0 - waterVaporAbsorptance(pwvCm.coerceIn(0.15, 7.5) * smoothAm)
        val tBase = 1.0 - waterVaporAbsorptance(BASELINE_PWV_CM * smoothAm)
        return (tObs / tBase).coerceIn(0.85, 1.12)
    }

    /**
     * C∞-smooth UV aerosol transmittance modifier relative to [DEFAULT_AOD_550].
     * Equals `1.0` identically when `effectiveDeltaAod == 0.0`.
     */
    private fun computeUvAodModifier(effectiveDeltaAod: Double, smoothSinElev: Double): Double {
        if (effectiveDeltaAod == 0.0) return 1.0
        val uvPathFactor = 1.0 / (0.45 * smoothSinElev + 0.55)
        return exp(-UV_AOD_EXTINCTION * effectiveDeltaAod * uvPathFactor).coerceIn(0.45, 1.15)
    }

    fun calculateMetrics(
        sunElevationDeg: Double,
        observerAltitudeMeters: Double,
        distanceAu: Double = 1.0,   // Default to 1 for safety
        ozoneDU: Double = DEFAULT_OZONE_DU,
        solarSpeed: Double = 0.0,
        horizonAltDeg: Double = -0.833,
        conditions: AtmosphericConditions = AtmosphericConditions.DEFAULT,
        aod550: Double = DEFAULT_AOD_550,
        liveCalibration: LiveHourlyCalibration? = null,
        wallClockHour: Double = Double.NaN,
    ): SunMetricsResult {
        val outIrradiance = FloatArray(1)
        val outGlobalIrradiance = FloatArray(1)
        val outDiffuseIrradiance = FloatArray(1)
        val outUvi = FloatArray(1)
        val outIlluminance = FloatArray(1)
        val outDirectIlluminance = FloatArray(1)
        val outDiffuseIlluminance = FloatArray(1)
        val outShadowRatio = FloatArray(1)
        val outAirMass = FloatArray(1)
        val outColorTemp = FloatArray(1)
        val outGlobalColorTemp = FloatArray(1)
        val outDiffuseColorTemp = FloatArray(1)

        calculateMetrics(
            sunElevationsDeg = doubleArrayOf(sunElevationDeg),
            observerAltitudeMeters = observerAltitudeMeters,
            distancesAu = doubleArrayOf(distanceAu),
            ozoneDU = ozoneDU,
            horizonAltDeg = horizonAltDeg,
            outIrradiance = outIrradiance,
            outUvi = outUvi,
            outIlluminance = outIlluminance,
            outShadowRatio = outShadowRatio,
            outAirMass = outAirMass,
            outColorTemp = outColorTemp,
            outGlobalIrradiance = outGlobalIrradiance,
            outDiffuseIrradiance = outDiffuseIrradiance,
            outDirectIlluminance = outDirectIlluminance,
            outDiffuseIlluminance = outDiffuseIlluminance,
            outGlobalColorTemp = outGlobalColorTemp,
            outDiffuseColorTemp = outDiffuseColorTemp,
            conditions = conditions,
            aod550 = aod550,
            liveCalibration = liveCalibration,
            wallClockHours = if (liveCalibration != null && wallClockHour.isFinite()) {
                doubleArrayOf(wallClockHour)
            } else {
                null
            },
        )

        // 1 AU is exactly 149,597,870.7 kilometers
        val distanceKm = distanceAu * 149597870.7

        return SunMetricsResult(
            irradiance = outIrradiance[0].toDouble(),
            globalIrradiance = outGlobalIrradiance[0].toDouble(),
            diffuseIrradiance = outDiffuseIrradiance[0].toDouble(),
            uvIntensity = outUvi[0].toDouble(),
            luminance = outIlluminance[0].toDouble(),
            directIlluminance = outDirectIlluminance[0].toDouble(),
            globalIlluminance = outIlluminance[0].toDouble(),
            diffuseIlluminance = outDiffuseIlluminance[0].toDouble(),
            shadowRatio = outShadowRatio[0].toDouble(),
            airMass = outAirMass[0].toDouble(),
            colorTemp = outColorTemp[0].toDouble(),
            globalColorTemp = outGlobalColorTemp[0].toDouble(),
            diffuseColorTemp = outDiffuseColorTemp[0].toDouble(),
            distanceKm = distanceKm,
            distanceAu = distanceAu,
            solarSpeed = solarSpeed
        )
    }

    private fun computeTemisUvi(
        sunElevDeg: Double,
        posSinElev: Double,
        smoothSinElev: Double,
        invOzoneThousand: Double,
        temisConstantTerm: Double,
        distanceModifier: Double,
        uvAltitudeModifier: Double,
        effectiveDeltaAod: Double,
    ): Double {
        if (sunElevDeg <= NAUTICAL_TWILIGHT_DEG) return 0.0

        val uvw = if (sunElevDeg >= 0.0) {
            val muX = (1.0 - TEMIS_EPSILON) * posSinElev + TEMIS_EPSILON
            val xOzone = invOzoneThousand * posSinElev
            val temisBracket = if (xOzone > 0.0) {
                TEMIS_F * xOzone.pow(TEMIS_G) + temisConstantTerm
            } else {
                temisConstantTerm
            }
            TEMIS_S * muX * exp(-TEMIS_TAU / muX) * temisBracket
        } else {
            // C1-smooth diffuse twilight UV decay matching TEMIS's exact value & derivative at 0°,
            // tapering cleanly to 0 at nautical twilight (-12°) with zero corner at 0° or sunrise.
            val twilightTaper = 1.0 - smoothstep(-sunElevDeg / -NAUTICAL_TWILIGHT_DEG)
            TEMIS_HORIZON_BASE * temisConstantTerm * exp(TEMIS_TWILIGHT_DECAY_PER_DEG * sunElevDeg) * twilightTaper
        }
        val aodModifier = computeUvAodModifier(effectiveDeltaAod, smoothSinElev)
        return UVI_PER_WATT_PER_SQM * uvw * distanceModifier * uvAltitudeModifier * aodModifier
    }

    /**
     * Computes clear-sky erythemal UV Index using the operational KNMI TEMIS v2.x parameterization
     * (Allaart et al., 2004 / 2017) with C1-smooth civil-twilight diffuse UV decay, a
     * barometrically tapered non-ozone altitude modifier, and regional 550 nm AOD attenuation.
     */
    fun calculateClearSkyUvi(
        sunElevationDeg: Double,
        observerAltitudeMeters: Double,
        distanceAu: Double = 1.0,
        ozoneDU: Double = DEFAULT_OZONE_DU,
        @Suppress("UNUSED_PARAMETER") horizonAltDeg: Double = -0.833,
        aod550: Double = DEFAULT_AOD_550,
    ): Double {
        if (sunElevationDeg <= NAUTICAL_TWILIGHT_DEG) return 0.0
        val safeOzone = ozoneDU.coerceAtLeast(MIN_OZONE_DU)
        val amElevationModifier = exp(-observerAltitudeMeters / ATMOSPHERE_SCALE_HEIGHT)
        val uvAltitudeModifier = (1.0 + UV_ALTITUDE_PRESSURE_GAIN * (1.0 - amElevationModifier))
            .coerceAtLeast(MIN_UV_ALTITUDE_MODIFIER)
        val distanceModifier = 1.0 / (distanceAu * distanceAu)
        val sinElev = sin(Math.toRadians(sunElevationDeg))
        val posSinElev = max(0.0, sinElev)
        val smoothSinElev = smoothDiffuseSinElev(sinElev)
        val deltaAod = effectiveDeltaAod(aod550, observerAltitudeMeters)
        return computeTemisUvi(
            sunElevDeg = sunElevationDeg,
            posSinElev = posSinElev,
            smoothSinElev = smoothSinElev,
            invOzoneThousand = 1000.0 / safeOzone,
            temisConstantTerm = TEMIS_H / safeOzone + TEMIS_J,
            distanceModifier = distanceModifier,
            uvAltitudeModifier = uvAltitudeModifier,
            effectiveDeltaAod = deltaAod,
        )
    }

    /**
     * Calculates all metrics in a single pass to maximize CPU cache efficiency.
     * @param sunElevationsDeg Input array of sun altitudes in degrees.
     * @param observerAltitudeMeters Physical elevation of the observer in meters.
     * @param ozoneDU Ozone thickness in Dobson Units.
     * @param outAirMass Pre-allocated array to store Air Mass results.
     * @param outIrradiance Pre-allocated array to store Direct Normal Irradiance (W/m^2).
     * @param outIlluminance Pre-allocated array to store Global Horizontal Illuminance (lux).
     * @param outUvi Pre-allocated array to store UV Index.
     * @param outShadowRatio Pre-allocated array to store Shadow Ratios.
     * @param outGlobalIrradiance Optional pre-allocated array for Global Horizontal Irradiance (W/m^2).
     * @param outDiffuseIrradiance Optional pre-allocated array for Diffuse Horizontal Irradiance (W/m^2).
     * @param outDirectIlluminance Optional pre-allocated array for Direct beam Illuminance (lux).
     * @param outDiffuseIlluminance Optional pre-allocated array for Diffuse/Ambient Illuminance (lux).
     * @param outGlobalColorTemp Optional pre-allocated array for Global Horizontal daylight Color Temp (K).
     * @param outDiffuseColorTemp Optional pre-allocated array for Diffuse/Ambient skylight Color Temp (K).
     * @param conditions Weather (cloud cover & layer) and ground surface albedo modifiers.
     */
    fun calculateMetrics(
        sunElevationsDeg: DoubleArray,
        observerAltitudeMeters: Double,
        distancesAu: DoubleArray,
        ozoneDU: Double = DEFAULT_OZONE_DU,
        horizonAltDeg: Double = -0.833,
        outIrradiance: FloatArray,
        outUvi: FloatArray,
        outIlluminance: FloatArray,
        outShadowRatio: FloatArray,
        outAirMass: FloatArray,
        outColorTemp: FloatArray,
        outGlobalIrradiance: FloatArray? = null,
        outDiffuseIrradiance: FloatArray? = null,
        outDirectIlluminance: FloatArray? = null,
        outDiffuseIlluminance: FloatArray? = null,
        outGlobalColorTemp: FloatArray? = null,
        outDiffuseColorTemp: FloatArray? = null,
        conditions: AtmosphericConditions = AtmosphericConditions.DEFAULT,
        aod550: Double = DEFAULT_AOD_550,
        liveCalibration: LiveHourlyCalibration? = null,
        wallClockHours: DoubleArray? = null,
    ) {
        val size = sunElevationsDeg.size
        val useLiveHourly = liveCalibration != null && wallClockHours != null && wallClockHours.size >= size

        // Hoist constant calculations outside the loop
        // 1. Air Mass Elevation Modifier: e^(-h / 8434)
        val amElevationModifier = exp(-observerAltitudeMeters / ATMOSPHERE_SCALE_HEIGHT)

        // 2. KNMI TEMIS v2.x UV Modifiers (pressure-tapered altitude scaling, no double-counting with tropospheric O3)
        val effectiveBaseOzone = conditions.manualOzoneDu ?: ozoneDU
        val baseSafeOzone = effectiveBaseOzone.coerceAtLeast(MIN_OZONE_DU)
        val baseInvOzoneThousand = 1000.0 / baseSafeOzone
        val baseTemisConstantTerm = TEMIS_H / baseSafeOzone + TEMIS_J
        val uvAltitudeModifier = (1.0 + UV_ALTITUDE_PRESSURE_GAIN * (1.0 - amElevationModifier))
            .coerceAtLeast(MIN_UV_ALTITUDE_MODIFIER)
        val effectiveAodInput = liveCalibration?.aod550 ?: aod550
        val deltaAod = effectiveDeltaAod(effectiveAodInput, observerAltitudeMeters)

        // 3. Static weather, moisture & ground surface modifiers (used when live hourly calibration is inactive)
        val staticBeamTransmittance = conditions.directBeamTransmittance()
        val staticGlobalSwTransmittance = conditions.globalSwTransmittance()
        val staticUvCloudFactor = conditions.uvCloudModificationFactor()
        val staticDiffuseLuminousEfficacy = conditions.diffuseLuminousEfficacy()
        val staticPwvCm = conditions.manualPrecipitableWaterCm()

        for (i in 0 until size) {
            val sunElevDeg = sunElevationsDeg[i]
            val distanceAu = distancesAu[i]
            val distanceModifier = 1.0 / (distanceAu * distanceAu)
            val extraterrestrialIrradiance = SOLAR_CONSTANT * distanceModifier
            val sunElevRad = Math.toRadians(sunElevDeg)
            val sinElev = sin(sunElevRad)
            val posSinElev = max(0.0, sinElev)
            val smoothSinElev = smoothDiffuseSinElev(sinElev)

            val hour = if (useLiveHourly) wallClockHours[i] else Double.NaN
            val invOzoneThousand: Double
            val temisConstantTerm: Double
            val cloudBeamTransmittance: Double
            val cloudGlobalSwTransmittance: Double
            val uvCloudFactor: Double
            val diffuseLuminousEfficacy: Double
            val uvSurfaceMult: Double
            if (useLiveHourly) {
                val cal = liveCalibration
                val o3 = cal.ozoneAt(hour).coerceAtLeast(MIN_OZONE_DU)
                invOzoneThousand = 1000.0 / o3
                temisConstantTerm = TEMIS_H / o3 + TEMIS_J
                cloudBeamTransmittance = cal.beamTransmittanceAt(hour)
                cloudGlobalSwTransmittance = cal.globalSwTransmittanceAt(hour)
                uvCloudFactor = cal.uvCloudFactorAt(hour)
                diffuseLuminousEfficacy = cal.diffuseLuminousEfficacyAt(hour)
                uvSurfaceMult = cal.uvSurfaceMultiplierAt(hour, smoothSinElev)
            } else {
                invOzoneThousand = baseInvOzoneThousand
                temisConstantTerm = baseTemisConstantTerm
                cloudBeamTransmittance = staticBeamTransmittance
                cloudGlobalSwTransmittance = staticGlobalSwTransmittance
                uvCloudFactor = staticUvCloudFactor
                diffuseLuminousEfficacy = staticDiffuseLuminousEfficacy
                uvSurfaceMult = conditions.uvSurfaceMultiplier(smoothSinElev)
            }
            val shadowOccluded = cloudBeamTransmittance < 0.02

            // If the sun is below the apparent horizon, all direct-beam metrics are strictly 0.
            // Ambient sky scatter (Diffuse, Global, & twilight UV) decays smoothly through twilight.
            if (sunElevDeg <= horizonAltDeg) {
                outAirMass[i] = 0f
                outIrradiance[i] = 0f
                outShadowRatio[i] = 0f
                outColorTemp[i] = Float.NaN

                val clearTwilightUvi = computeTemisUvi(
                    sunElevDeg = sunElevDeg,
                    posSinElev = 0.0,
                    smoothSinElev = smoothSinElev,
                    invOzoneThousand = invOzoneThousand,
                    temisConstantTerm = temisConstantTerm,
                    distanceModifier = distanceModifier,
                    uvAltitudeModifier = uvAltitudeModifier,
                    effectiveDeltaAod = deltaAod,
                )
                outUvi[i] = (clearTwilightUvi * uvCloudFactor * uvSurfaceMult).toFloat()

                val clearTwilightDhi = if (sunElevDeg > ASTRONOMICAL_TWILIGHT_DEG) {
                    val altScale = smoothTwilightAltitudeScale(sinElev, amElevationModifier)
                    0.271 * extraterrestrialIrradiance * smoothSinElev * altScale
                } else {
                    0.0
                }
                val cloudTwilightDhi = clearTwilightDhi * cloudGlobalSwTransmittance
                val groundExtraTwilight = if (useLiveHourly) {
                    liveCalibration.groundSwExtraDiffuseAt(hour, cloudTwilightDhi, smoothSinElev)
                } else {
                    conditions.groundSwExtraDiffuse(cloudTwilightDhi, smoothSinElev)
                }
                val twilightDhi = max(0.0, cloudTwilightDhi + groundExtraTwilight)
                val twilightLux = twilightDhi * diffuseLuminousEfficacy
                val twilightPwvCm = if (useLiveHourly) {
                    liveCalibration.precipitableWaterCmAt(hour)
                } else {
                    staticPwvCm
                }
                val twilightWvRatio = waterVaporBroadbandRatio(twilightPwvCm, AIR_MASS_AT_ZERO)
                val twilightIrradianceDhi = twilightDhi * twilightWvRatio
                val clearTwilightColorTemp = computeDiffuseColorTempKelvin(
                    sunElevDeg = sunElevDeg,
                    smoothSinElev = smoothSinElev,
                    amElevationModifier = amElevationModifier,
                )
                val twilightColorTemp = (if (useLiveHourly) {
                    liveCalibration.adjustDiffuseColorTempAt(hour, clearTwilightColorTemp)
                } else {
                    conditions.adjustDiffuseColorTemp(clearTwilightColorTemp)
                }).toFloat()

                outIlluminance[i] = twilightLux.toFloat()
                outDirectIlluminance?.set(i, 0f)
                outDiffuseIrradiance?.set(i, twilightIrradianceDhi.toFloat())
                outGlobalIrradiance?.set(i, twilightIrradianceDhi.toFloat())
                outDiffuseIlluminance?.set(i, twilightLux.toFloat())
                outDiffuseColorTemp?.set(i, twilightColorTemp)
                outGlobalColorTemp?.set(i, twilightColorTemp)
                continue
            }

            // 1. Air Mass (Kasten-Young with C1-smooth Sub-Zero Continuation)
            val relativeAirMass = if (sunElevDeg >= 0.0) {
                val amDenominator = sinElev + 0.50572 * (sunElevDeg + 6.07995).pow(-1.6364)
                1.0 / amDenominator
            } else {
                val absElev = abs(sunElevDeg)
                AIR_MASS_AT_ZERO + (AIR_MASS_SLOPE_AT_ZERO * absElev) + (5.0 * absElev * absElev)
            }
            val actualAirMass = relativeAirMass * amElevationModifier
            outAirMass[i] = actualAirMass.toFloat()

            // 2. Irradiance (Direct Normal, Diffuse Horizontal, Global Horizontal)
            val aodBeamTransmittance = if (deltaAod == 0.0) {
                1.0
            } else {
                val smoothAodAm = relativeAirMass / (1.0 + relativeAirMass / 12.0)
                val tauBaseline = -ln(0.7) * actualAirMass
                val tauAodDelta = (BROADBAND_BEAM_AOD_COEFF * deltaAod * smoothAodAm)
                    .coerceAtLeast(-0.35 * tauBaseline)
                exp(-tauAodDelta)
            }
            val clearDirectIrradiance = extraterrestrialIrradiance * 0.7.pow(actualAirMass) * aodBeamTransmittance
            val clearDirectHorizontalIrradiance = clearDirectIrradiance * posSinElev

            // Unified C∞-smooth Liu-Jordan clear-sky + twilight diffuse model (zero kink at 0°)
            // Note: reduced DNI from higher AOD automatically transfers scattered flux into diffuse sky.
            val altScale = smoothTwilightAltitudeScale(sinElev, amElevationModifier)
            val clearDiffuseIrradiance = max(
                0.0,
                (0.271 * extraterrestrialIrradiance - 0.2939 * clearDirectIrradiance) * smoothSinElev * altScale,
            )
            val clearGlobalIrradiance = clearDirectHorizontalIrradiance + clearDiffuseIrradiance

            // Cloud attenuation & broken-cloud diffuse scattering + ground-sky multiple bounce
            val directIrradiance = clearDirectIrradiance * cloudBeamTransmittance
            val directHorizontalIrradiance = directIrradiance * posSinElev
            val cloudGlobalIrradiance = clearGlobalIrradiance * cloudGlobalSwTransmittance
            val cloudDiffuseIrradiance = max(
                clearDiffuseIrradiance * cloudGlobalSwTransmittance,
                cloudGlobalIrradiance - directHorizontalIrradiance,
            )
            val downwellingBeforeGround = directHorizontalIrradiance + cloudDiffuseIrradiance
            val groundExtraDiffuse = if (useLiveHourly) {
                liveCalibration.groundSwExtraDiffuseAt(hour, downwellingBeforeGround, smoothSinElev)
            } else {
                conditions.groundSwExtraDiffuse(
                    downwellingBeforeGround = downwellingBeforeGround,
                    smoothSinElev = smoothSinElev,
                )
            }
            val diffuseIrradiance = max(0.0, cloudDiffuseIrradiance + groundExtraDiffuse)
            val globalIrradiance = directHorizontalIrradiance + diffuseIrradiance

            // Precipitable water vapor (NIR absorption): scales broadband W/m² only,
            // leaving visible illuminance (lux) unattenuated since H2O is transparent in 400–700 nm.
            val pwvCm = if (useLiveHourly) {
                liveCalibration.precipitableWaterCmAt(hour)
            } else {
                staticPwvCm
            }
            val waterVaporRatio = waterVaporBroadbandRatio(pwvCm, relativeAirMass)
            outIrradiance[i] = (directIrradiance * waterVaporRatio).toFloat()
            outDiffuseIrradiance?.set(i, (diffuseIrradiance * waterVaporRatio).toFloat())
            outGlobalIrradiance?.set(i, (globalIrradiance * waterVaporRatio).toFloat())

            // 3. Illuminance (Global Horizontal default, Direct Beam, Diffuse/Ambient Sky)
            val directIlluminance = directIrradiance * DIRECT_LUMINOUS_EFFICACY
            val directHorizontalIlluminance = directHorizontalIrradiance * DIRECT_LUMINOUS_EFFICACY
            val diffuseIlluminance = diffuseIrradiance * diffuseLuminousEfficacy
            val globalIlluminance = directHorizontalIlluminance + diffuseIlluminance

            outIlluminance[i] = globalIlluminance.toFloat()
            outDirectIlluminance?.set(i, directIlluminance.toFloat())
            outDiffuseIlluminance?.set(i, diffuseIlluminance.toFloat())

            // 4. UV Index (KNMI TEMIS v2.x with AOD, cloud CMF & ground surface albedo amplification)
            val clearUvi = computeTemisUvi(
                sunElevDeg = sunElevDeg,
                posSinElev = posSinElev,
                smoothSinElev = smoothSinElev,
                invOzoneThousand = invOzoneThousand,
                temisConstantTerm = temisConstantTerm,
                distanceModifier = distanceModifier,
                uvAltitudeModifier = uvAltitudeModifier,
                effectiveDeltaAod = deltaAod,
            )
            outUvi[i] = (clearUvi * uvCloudFactor * uvSurfaceMult).toFloat()

            // 5. Shadow Ratio (Refracted apparent elevation; diffused to 0 under opaque overcast)
            outShadowRatio[i] = if (shadowOccluded) {
                0f
            } else {
                computeShadowRatio(
                    geometricAltDeg = sunElevDeg,
                    horizonAltDeg = horizonAltDeg,
                    semiDiameterDeg = SUN_SEMI_DIAMETER_DEG,
                ).toFloat()
            }

            // 6. Color Temperature (Direct Beam, Diffuse/Ambient Skylight, and Mired-Weighted Global Daylight)
            val clearDirectColorTemp = 1800.0 + 3700.0 * exp(-0.1 * (actualAirMass - 1.0))
            val directColorTemp = if (useLiveHourly) {
                liveCalibration.adjustDirectColorTempAt(hour, clearDirectColorTemp)
            } else {
                conditions.adjustDirectColorTemp(clearDirectColorTemp)
            }
            val clearDiffuseColorTemp = computeDiffuseColorTempKelvin(
                sunElevDeg = sunElevDeg,
                smoothSinElev = smoothSinElev,
                amElevationModifier = amElevationModifier,
            )
            val diffuseColorTemp = if (useLiveHourly) {
                liveCalibration.adjustDiffuseColorTempAt(hour, clearDiffuseColorTemp)
            } else {
                conditions.adjustDiffuseColorTemp(clearDiffuseColorTemp)
            }
            val globalColorTemp = when {
                directColorTemp.isNaN() -> diffuseColorTemp
                globalIlluminance > 0.0 && !diffuseColorTemp.isNaN() -> {
                    val directWeight = directHorizontalIlluminance / globalIlluminance
                    val diffuseWeight = diffuseIlluminance / globalIlluminance
                    val mixedMired = directWeight * (1_000_000.0 / directColorTemp) +
                        diffuseWeight * (1_000_000.0 / diffuseColorTemp)
                    1_000_000.0 / mixedMired
                }
                else -> directColorTemp
            }

            outColorTemp[i] = directColorTemp.toFloat()
            outDiffuseColorTemp?.set(i, diffuseColorTemp.toFloat())
            outGlobalColorTemp?.set(i, globalColorTemp.toFloat())
        }
    }

    /**
     * Broadband UV spectral components on a horizontal surface (W/m²) plus CIE McKinlay-Diffey
     * erythemal UV Index contributions:
     * - [uvaWm2]: UVA (315–400 nm) broadband irradiance in W/m².
     * - [uvbWm2]: UVB (280–315 nm) broadband irradiance in W/m².
     * - [uvaUvi]: Erythemal UV Index contribution from UVA (~10–25% of total UVI).
     * - [uvbUvi]: Erythemal UV Index contribution from UVB (~75–90% of total UVI).
     */
    data class UvaUvbResult(
        val uvaWm2: Double,
        val uvbWm2: Double,
        val uvaUvi: Double = 0.0,
        val uvbUvi: Double = 0.0,
    ) {
        val uvaMwPerM2: Double get() = uvaWm2 * 1000.0
        val uvbMwPerM2: Double get() = uvbWm2 * 1000.0
    }

    private const val TOA_UVA_WM2 = 85.0
    private const val TOA_UVB_WM2 = 18.5
    private const val EARTH_RADIUS_KM = 6371.0
    private const val OZONE_LAYER_HEIGHT_KM = 22.0
    // Band-averaged McKinlay-Diffey erythemal efficiency across solar UVA (315-400 nm) * 40 UVI/(W/m²)
    private const val UVA_ERYTHEMAL_UVI_PER_WM2 = 0.030

    /**
     * Physically parameterized clear-sky + cloud/albedo-adjusted UVA (315–400 nm) and UVB (280–315 nm)
     * horizontal irradiance in W/m² (Bird & Riordan / Madronich spectral transmittance approximation)
     * together with partitioned erythemal UV Index contributions matching KNMI TEMIS total UVI.
     */
    fun calculateUvaUvb(
        sunElevationDeg: Double,
        observerAltitudeMeters: Double,
        distanceAu: Double = 1.0,
        ozoneDU: Double = DEFAULT_OZONE_DU,
        @Suppress("UNUSED_PARAMETER") horizonAltDeg: Double = -0.833,
        conditions: AtmosphericConditions = AtmosphericConditions.DEFAULT,
        aod550: Double = DEFAULT_AOD_550,
        liveCalibration: LiveHourlyCalibration? = null,
        wallClockHour: Double = Double.NaN,
    ): UvaUvbResult {
        if (sunElevationDeg <= NAUTICAL_TWILIGHT_DEG) return UvaUvbResult(0.0, 0.0, 0.0, 0.0)

        val useLiveHourly = liveCalibration != null && wallClockHour.isFinite()
        val effectiveOzoneInput = when {
            useLiveHourly -> liveCalibration.ozoneAt(wallClockHour)
            conditions.manualOzoneDu != null -> conditions.manualOzoneDu
            else -> ozoneDU
        }
        val effectiveAodInput = liveCalibration?.aod550 ?: aod550
        val safeOzone = effectiveOzoneInput.coerceAtLeast(MIN_OZONE_DU)
        val deltaAod = effectiveDeltaAod(effectiveAodInput, observerAltitudeMeters)
        val aodRatio = (1.0 + deltaAod / DEFAULT_AOD_550).coerceIn(0.2, 5.0)
        val distanceModifier = 1.0 / (distanceAu * distanceAu)
        val amElevationModifier = exp(-observerAltitudeMeters / ATMOSPHERE_SCALE_HEIGHT)
        val elevRad = Math.toRadians(sunElevationDeg)
        val sinElev = sin(elevRad)
        val cosElev = cos(elevRad)
        val posSinElev = max(0.0, sinElev)
        val smoothSinElev = smoothDiffuseSinElev(sinElev)

        // Kasten-Young relative air mass (clamped for sub-horizon diffuse twilight path)
        val relativeAirMass = if (sunElevationDeg >= 0.0) {
            1.0 / (sinElev + 0.50572 * (sunElevationDeg + 6.07995).pow(-1.6364))
        } else {
            val absElev = abs(sunElevationDeg)
            (AIR_MASS_AT_ZERO + AIR_MASS_SLOPE_AT_ZERO * absElev + 5.0 * absElev * absElev)
                .coerceAtMost(60.0)
        }
        val pressureAirMass = relativeAirMass * amElevationModifier

        // Spherical-shell ozone air mass (Komhyr / Robinson; accurate down to & below horizon)
        val rPlusH = EARTH_RADIUS_KM + OZONE_LAYER_HEIGHT_KM
        val cosTerm = if (sunElevationDeg >= 0.0) cosElev else 1.0
        val sinZenithTerm = (EARTH_RADIUS_KM * cosTerm) / rPlusH
        val ozoneAirMass = 1.0 / sqrt((1.0 - sinZenithTerm * sinZenithTerm).coerceAtLeast(1e-4))

        val twilightTaper = if (sunElevationDeg < 0.0) {
            1.0 - smoothstep(-sunElevationDeg / -NAUTICAL_TWILIGHT_DEG)
        } else {
            1.0
        }

        // --- UVA (315–400 nm): weak ozone absorption, moderate Rayleigh & aerosol scatter ---
        val tauO3Uva = 0.00012 * safeOzone * ozoneAirMass
        val tauRayleighUva = 0.50 * pressureAirMass
        val tauAerosolUva = 0.12 * aodRatio * relativeAirMass
        val uvaO3Trans = exp(-tauO3Uva)
        val uvaDirect = TOA_UVA_WM2 * distanceModifier * posSinElev *
            exp(-(tauO3Uva + tauRayleighUva + tauAerosolUva))
        val uvaRayleighTrans = exp(-tauRayleighUva)
        val uvaAerosolTrans = exp(-tauAerosolUva)
        val uvaDiffuse = TOA_UVA_WM2 * distanceModifier * smoothSinElev * uvaO3Trans *
            (0.50 * (1.0 - uvaRayleighTrans) + 0.72 * uvaRayleighTrans * (1.0 - uvaAerosolTrans))
        val clearUva = max(0.0, (uvaDirect + uvaDiffuse) * twilightTaper)

        // --- UVB (280–315 nm): strong ozone absorption + strong Rayleigh scattering ---
        val tauO3Uvb = 0.0052 * safeOzone * ozoneAirMass
        val tauRayleighUvb = 0.95 * pressureAirMass
        val tauAerosolUvb = 0.16 * aodRatio * relativeAirMass
        val uvbO3Trans = exp(-tauO3Uvb)
        val uvbDirect = TOA_UVB_WM2 * distanceModifier * posSinElev *
            exp(-(tauO3Uvb + tauRayleighUvb + tauAerosolUvb))
        val uvbRayleighTrans = exp(-tauRayleighUvb)
        val uvbAerosolTrans = exp(-tauAerosolUvb)
        val uvbDiffuse = TOA_UVB_WM2 * distanceModifier * smoothSinElev * uvbO3Trans *
            (0.48 * (1.0 - uvbRayleighTrans) + 0.68 * uvbRayleighTrans * (1.0 - uvbAerosolTrans))
        // Pressure-tapered altitude boost matching clear-sky UV gain
        val uvAltBoost = (1.0 + UV_ALTITUDE_PRESSURE_GAIN * (1.0 - amElevationModifier))
            .coerceAtLeast(MIN_UV_ALTITUDE_MODIFIER)
        val clearUvb = max(0.0, (uvbDirect + uvbDiffuse) * uvAltBoost * twilightTaper)

        val uvCloudFactor = if (useLiveHourly) {
            liveCalibration.uvCloudFactorAt(wallClockHour)
        } else {
            conditions.uvCloudModificationFactor()
        }
        val surfaceMult = if (useLiveHourly) {
            liveCalibration.uvSurfaceMultiplierAt(wallClockHour, smoothSinElev)
        } else {
            conditions.uvSurfaceMultiplier(smoothSinElev)
        }
        val finalUva = clearUva * uvCloudFactor * surfaceMult
        val finalUvb = clearUvb * uvCloudFactor * surfaceMult

        // Partition total erythemal UV Index cleanly into UVA + UVB contributions
        val totalUvi = calculateClearSkyUvi(
            sunElevationDeg = sunElevationDeg,
            observerAltitudeMeters = observerAltitudeMeters,
            distanceAu = distanceAu,
            ozoneDU = safeOzone,
            horizonAltDeg = horizonAltDeg,
            aod550 = effectiveAodInput,
        ) * uvCloudFactor * surfaceMult
        val uvaUvi = (finalUva * UVA_ERYTHEMAL_UVI_PER_WM2).coerceIn(0.0, totalUvi)
        val uvbUvi = (totalUvi - uvaUvi).coerceAtLeast(0.0)

        return UvaUvbResult(
            uvaWm2 = finalUva,
            uvbWm2 = finalUvb,
            uvaUvi = uvaUvi,
            uvbUvi = uvbUvi,
        )
    }

    /**
     * Computes Plane-of-Array (POA) total irradiance (W/m²) on a tilted solar panel using the
     * Liu & Jordan isotropic sky transposition model (direct beam + isotropic diffuse sky +
     * ground-reflected albedo).
     *
     * @param dni Direct Normal Irradiance (W/m²).
     * @param ghi Global Horizontal Irradiance (W/m²).
     * @param dhi Diffuse Horizontal Irradiance (W/m²).
     * @param sunAltDeg Solar altitude angle in degrees.
     * @param sunAzDeg Solar azimuth in degrees (0° = N, 90° = E, 180° = S, 270° = W).
     * @param panelTiltDeg Panel tilt from horizontal in degrees (0° = flat, 90° = vertical).
     * @param panelAzimuthDeg Direction the panel faces in degrees (180° = South, 0° = North).
     * @param groundAlbedo Broadband shortwave ground reflectance (default ~0.20).
     */
    fun calculateSolarPanelPoa(
        dni: Double,
        ghi: Double,
        dhi: Double,
        sunAltDeg: Double,
        sunAzDeg: Double,
        panelTiltDeg: Double,
        panelAzimuthDeg: Double,
        groundAlbedo: Double = 0.20,
    ): Double {
        val tiltRad = Math.toRadians(panelTiltDeg.coerceIn(0.0, 90.0))
        val cosTilt = cos(tiltRad)
        val sinTilt = sin(tiltRad)

        val beamPoa = if (sunAltDeg > 0.0 && dni > 0.0) {
            val altRad = Math.toRadians(sunAltDeg)
            val deltaAzRad = Math.toRadians(sunAzDeg - panelAzimuthDeg)
            val cosIncidence = sin(altRad) * cosTilt + cos(altRad) * sinTilt * cos(deltaAzRad)
            dni * max(0.0, cosIncidence)
        } else {
            0.0
        }
        val diffusePoa = dhi * (1.0 + cosTilt) * 0.5
        val reflectedPoa = ghi * groundAlbedo.coerceIn(0.0, 0.95) * (1.0 - cosTilt) * 0.5
        return max(0.0, beamPoa + diffusePoa + reflectedPoa)
    }
}

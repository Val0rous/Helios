package com.ephemeris.helios.utils.calc

import com.ephemeris.helios.utils.datastore.ColorTempMode
import com.ephemeris.helios.utils.datastore.IlluminanceMode

/**
 * Photometric combination of solar and lunar light for overall ambient sky metrics.
 *
 * - **Illuminance** combines linearly in lux (`E_total = E_sun + E_moon`) because illuminance is an
 *   additive photometric flux density over the same photopic V(lambda) weighting.
 * - **Color Temperature** combines via illuminance-weighted **mired** (`10^6 / T`) averaging, the
 *   same physically consistent chromaticity approximation used by [SunMetrics] to mix direct beam
 *   and diffuse skylight. Contributions below [MIN_COLOR_TEMP_LUX] (0.5 mlx, matching
 *   [MoonMetrics.COLOR_TEMP_UNNOTICEABLE_MAX_LUX]) are excluded so a New Moon or pitch-black sky
 *   never injects a spurious Kelvin value.
 */
object CombinedLightMetrics {

    /** Minimum measurable illuminance (0.5 mlx) required for a source to contribute to overall CCT. */
    const val MIN_COLOR_TEMP_LUX: Double = 0.0005

    /**
     * Returns the combined linear illuminance (lux) from Sun and Moon for the requested [mode].
     */
    fun combineIlluminance(
        sun: SunMetrics.SunMetricsResult?,
        moon: MoonMetrics.LunarMetricsResult?,
        mode: IlluminanceMode,
    ): Double {
        val sunLux = when (mode) {
            IlluminanceMode.GLOBAL -> sun?.globalIlluminance ?: 0.0
            IlluminanceMode.DIRECT -> sun?.directIlluminance ?: 0.0
            IlluminanceMode.DIFFUSE -> sun?.diffuseIlluminance ?: 0.0
        }
        val moonLux = when (mode) {
            IlluminanceMode.GLOBAL -> moon?.globalIlluminanceLux ?: 0.0
            IlluminanceMode.DIRECT -> moon?.directIlluminanceLux ?: 0.0
            IlluminanceMode.DIFFUSE -> moon?.diffuseIlluminanceLux ?: 0.0
        }
        return combineIlluminance(sunLux, moonLux)
    }

    /**
     * Linearly sums two illuminance components in lux, sanitizing negative or non-finite values.
     */
    fun combineIlluminance(sunLux: Double, moonLux: Double): Double {
        val s = if (sunLux.isFinite() && sunLux > 0.0) sunLux else 0.0
        val m = if (moonLux.isFinite() && moonLux > 0.0) moonLux else 0.0
        return s + m
    }

    /**
     * Returns the overall combined correlated color temperature (Kelvin) of Sun + Moon for [mode],
     * or [Double.NaN] when neither source provides measurable light above [MIN_COLOR_TEMP_LUX].
     *
     * When [lunarPurkinje] is `true`, the Moon's share uses its Purkinje-shifted perceived color
     * temperature while the Sun's share remains strictly physical.
     */
    fun combineColorTemp(
        sun: SunMetrics.SunMetricsResult?,
        moon: MoonMetrics.LunarMetricsResult?,
        mode: ColorTempMode,
        lunarPurkinje: Boolean = false,
    ): Double {
        val sunLux: Double
        val sunTempK: Double
        val moonLux: Double
        val moonTempK: Double

        when (mode) {
            ColorTempMode.GLOBAL -> {
                sunLux = sun?.globalIlluminance ?: 0.0
                sunTempK = sun?.globalColorTemp ?: Double.NaN
                moonLux = moon?.globalIlluminanceLux ?: 0.0
                moonTempK = selectLunarColorTemp(
                    directK = moon?.colorTempKelvin ?: Double.NaN,
                    perceivedK = moon?.perceivedColorTempKelvin ?: Double.NaN,
                    mode = mode,
                    lunarPurkinje = lunarPurkinje,
                )
            }
            ColorTempMode.DIRECT -> {
                sunLux = sun?.directIlluminance ?: 0.0
                sunTempK = sun?.colorTemp ?: Double.NaN
                moonLux = moon?.directIlluminanceLux ?: 0.0
                moonTempK = selectLunarColorTemp(
                    directK = moon?.colorTempKelvin ?: Double.NaN,
                    perceivedK = moon?.perceivedColorTempKelvin ?: Double.NaN,
                    mode = mode,
                    lunarPurkinje = lunarPurkinje,
                )
            }
            ColorTempMode.DIFFUSE -> {
                sunLux = sun?.diffuseIlluminance ?: 0.0
                sunTempK = sun?.diffuseColorTemp ?: Double.NaN
                moonLux = moon?.diffuseIlluminanceLux ?: 0.0
                moonTempK = selectLunarColorTemp(
                    directK = moon?.colorTempKelvin ?: Double.NaN,
                    perceivedK = moon?.perceivedColorTempKelvin ?: Double.NaN,
                    mode = mode,
                    lunarPurkinje = lunarPurkinje,
                )
            }
        }

        return combineColorTempKelvin(
            sunLux = sunLux,
            sunTempK = sunTempK,
            moonLux = moonLux,
            moonTempK = moonTempK,
        )
    }

    /**
     * Selects the lunar share's color temperature (K) for a given [mode] and [lunarPurkinje] flag.
     * Only affects the Moon's contribution; solar color temperature is untouched.
     */
    fun selectLunarColorTemp(
        directK: Double,
        perceivedK: Double,
        mode: ColorTempMode,
        lunarPurkinje: Boolean,
    ): Double = when (mode) {
        ColorTempMode.DIRECT -> if (lunarPurkinje) {
            if (directK.isFinite()) {
                perceivedK.takeIf { it.isFinite() } ?: directK
            } else {
                Double.NaN
            }
        } else {
            directK
        }
        ColorTempMode.GLOBAL, ColorTempMode.DIFFUSE -> if (lunarPurkinje) {
            perceivedK.takeIf { it.isFinite() } ?: directK
        } else {
            directK.takeIf { it.isFinite() } ?: perceivedK
        }
    }

    /**
     * Illuminance-weighted mired (`10^6 / T`) blend of solar and lunar color temperatures.
     */
    fun combineColorTempKelvin(
        sunLux: Double,
        sunTempK: Double,
        moonLux: Double,
        moonTempK: Double,
    ): Double {
        val sunValid = sunLux.isFinite() && sunLux > MIN_COLOR_TEMP_LUX &&
            sunTempK.isFinite() && sunTempK > 0.0
        val moonValid = moonLux.isFinite() && moonLux > MIN_COLOR_TEMP_LUX &&
            moonTempK.isFinite() && moonTempK > 0.0

        return when {
            sunValid && moonValid -> {
                val totalLux = sunLux + moonLux
                val mixedMired = (sunLux / totalLux) * (1_000_000.0 / sunTempK) +
                    (moonLux / totalLux) * (1_000_000.0 / moonTempK)
                1_000_000.0 / mixedMired
            }
            sunValid -> sunTempK
            moonValid -> moonTempK
            else -> Double.NaN
        }
    }
}

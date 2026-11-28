package com.ephemeris.helios.utils.calc

import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure photographic exposure triangle, lunar surface (Looney-11), and astrophotography
 * star-pinpoint (NPF & 500-rule) calculator.
 */
object CameraExposureCalculator {

    enum class SolveTarget(val label: String) {
        SHUTTER("Shutter"),
        APERTURE("Aperture"),
        ISO("ISO"),
    }

    enum class NdFilter(val label: String, val stops: Double) {
        NONE("Off", 0.0),
        ND4("ND4 · 2", 2.0),
        ND8("ND8 · 3", 3.0),
        ND16("ND16 · 4", 4.0),
        ND64("ND64 · 6", 6.0),
        ND1000("ND1000 · 10", 10.0),
        ND32000("ND32K · 15", 15.0),
    }

    enum class SensorFormat(
        val label: String,
        val cropFactor: Double,
        /** Typical pixel pitch in micrometers (µm) used by the NPF star-pinpoint rule. */
        val defaultPixelPitchUm: Double,
    ) {
        FULL_FRAME("FF", 1.0, 5.9),
        APS_C("APS-C", 1.5, 3.9),
        MICRO_FOUR_THIRDS("MFT", 2.0, 3.3),
        ONE_INCH("1\"", 2.7, 2.4),
    }

    enum class Preset(val label: String) {
        SCENE("Live"),
        LANDSCAPE("Landscape"),
        PORTRAIT("Portrait"),
        LONG_EXPOSURE("Long Exp."),
        MOON_SURFACE("Moon"),
        MILKY_WAY("Milky Way"),
    }

    /** Standard 1/3-stop aperture ladder (f/1.2 – f/32). */
    val APERTURE_STOPS: List<Double> = listOf(
        1.2, 1.4, 1.6, 1.8, 2.0, 2.2, 2.5, 2.8, 3.2, 3.5, 4.0, 4.5,
        5.0, 5.6, 6.3, 7.1, 8.0, 9.0, 10.0, 11.0, 13.0, 14.0, 16.0,
        18.0, 20.0, 22.0, 25.0, 29.0, 32.0,
    )

    /** Standard 1/3-stop shutter speed ladder in seconds (1/8000s – 30s). */
    val SHUTTER_STOPS_SEC: List<Double> = listOf(
        1.0 / 8000.0, 1.0 / 6400.0, 1.0 / 5000.0, 1.0 / 4000.0, 1.0 / 3200.0, 1.0 / 2500.0,
        1.0 / 2000.0, 1.0 / 1600.0, 1.0 / 1250.0, 1.0 / 1000.0, 1.0 / 800.0, 1.0 / 640.0,
        1.0 / 500.0, 1.0 / 400.0, 1.0 / 320.0, 1.0 / 250.0, 1.0 / 200.0, 1.0 / 160.0,
        1.0 / 125.0, 1.0 / 100.0, 1.0 / 80.0, 1.0 / 60.0, 1.0 / 50.0, 1.0 / 40.0,
        1.0 / 30.0, 1.0 / 25.0, 1.0 / 20.0, 1.0 / 15.0, 1.0 / 13.0, 1.0 / 10.0,
        1.0 / 8.0, 1.0 / 6.0, 1.0 / 5.0, 1.0 / 4.0, 1.0 / 3.0, 0.4, 0.5, 0.6, 0.8,
        1.0, 1.3, 1.6, 2.0, 2.5, 3.2, 4.0, 5.0, 6.0, 8.0, 10.0, 13.0, 15.0, 20.0, 25.0, 30.0,
    )

    /** Standard 1/3-stop ISO ladder (ISO 50 – 51200). */
    val ISO_STOPS: List<Int> = listOf(
        50, 64, 80, 100, 125, 160, 200, 250, 320, 400, 500, 640, 800,
        1000, 1250, 1600, 2000, 2500, 3200, 4000, 5000, 6400, 8000,
        10000, 12800, 16000, 20000, 25600, 32000, 40000, 51200,
    )

    /** Common focal lengths (mm) for quick astro / handheld shutter limits. */
    val FOCAL_LENGTHS_MM: List<Int> = listOf(14, 16, 20, 24, 35, 50, 85, 200)

    data class ExposureSolution(
        val effectiveEv100: Double,
        val aperture: Double,
        val shutterSeconds: Double,
        val iso: Int,
        val exactSolvedValue: Double,
        val isBulbShutter: Boolean,
        val isOutOfRange: Boolean,
        val advisory: String?,
    )

    data class StarPinpointResult(
        val npfMaxSeconds: Double,
        val rule500MaxSeconds: Double,
        val isWithinNpf: Boolean,
        val isWithinRule500: Boolean,
    )

    /**
     * Converts incident scene illuminance (lux) to photographic EV100 using standard incident
     * light-meter calibration (`C = 250`, `EV100 = log2(E / 2.5)`).
     *
     * Floors dark astronomical skies cleanly at `-6.5 EV` (moonless clear night sky) when
     * combined sun+moon illuminance drops to starlight levels.
     */
    fun sceneEv100FromLux(combinedLux: Double): Double {
        if (!combinedLux.isFinite() || combinedLux <= 0.0025) return -6.5
        return (ln(combinedLux / 2.5) / ln(2.0)).coerceIn(-6.5, 17.5)
    }

    /**
     * Computes photographic EV100 directly for the sunlit **Moon surface** (Looney-11 rule,
     * calibrated to live lunar phase illumination and atmospheric extinction at [moonAltitudeDeg]).
     *
     * - Full Moon high in the sky (`~100%`, `airMass ≈ 1`): `EV100 ≈ 13.7` (`f/11, 1/100s, ISO 100`).
     * - Quarter Moon (`~50%`): `~2.0 EV` dimmer due to opposition-surge dropoff & oblique incidence.
     * - Thin Crescent (`~10%`): `~4.0 EV` dimmer.
     * - Low Moon near horizon (`1°–10°`): dimmed by atmospheric extinction (`~0.24 EV` per extra airmass).
     */
    fun moonSurfaceEv100(
        illuminationPercent: Double,
        moonAltitudeDeg: Double,
        airMass: Double,
        cloudCoverPercent: Int = 0,
    ): Double {
        val frac = (illuminationPercent / 100.0).coerceIn(0.01, 1.0)
        // Base Full Moon surface brightness at zenith (Looney-11: f/11, 1/100s, ISO 100 -> 13.56 EV)
        val fullMoonZenithEv = 13.7
        // Phase-angle brightness curve (accounts for lunar opposition surge near full)
        val phaseDropEv = when {
            frac >= 0.96 -> (1.0 - frac) * 10.0 // subtle 0..0.4 EV drop near full
            frac >= 0.50 -> 0.4 + ((0.96 - frac) / 0.46) * 1.6 // ~2.0 EV at quarter
            else -> 2.0 + (ln(0.50 / frac) / ln(2.0)) * 0.95
        }
        val effectiveAirMass = when {
            airMass.isFinite() && airMass >= 1.0 -> airMass.coerceAtMost(35.0)
            moonAltitudeDeg <= 0.0 -> 35.0
            else -> (1.0 / (kotlin.math.sin(Math.toRadians(moonAltitudeDeg.coerceIn(0.5, 90.0))) + 0.025))
                .coerceIn(1.0, 35.0)
        }
        // Visual atmospheric extinction ~0.20 mag/airmass -> ~0.22 EV per airmass above zenith
        val extinctionEv = (effectiveAirMass - 1.0) * 0.22
        val cloudEv = (cloudCoverPercent / 100.0).coerceIn(0.0, 1.0) * 2.5
        return (fullMoonZenithEv - phaseDropEv - extinctionEv - cloudEv).coerceIn(1.0, 14.5)
    }

    /**
     * Estimates Milky Way / nightscape sky EV100 based on live moonlight presence.
     */
    fun milkyWayEv100(
        moonAltitudeDeg: Double,
        moonIlluminationPercent: Double,
    ): Double {
        if (moonAltitudeDeg < -0.5 || moonIlluminationPercent < 10.0) return -6.5
        val moonBoost = (moonIlluminationPercent / 100.0) * 2.5
        return (-6.5 + moonBoost).coerceIn(-6.5, -3.0)
    }

    /**
     * Solves the exposure triangle for [solveTarget] given base [sceneEv100], [ndFilter],
     * and [exposureCompEv] (where `+1.0 EV` makes the photo 1 stop brighter).
     */
    fun solve(
        sceneEv100: Double,
        solveTarget: SolveTarget,
        aperture: Double,
        shutterSeconds: Double,
        iso: Int,
        ndFilter: NdFilter = NdFilter.NONE,
        exposureCompEv: Double = 0.0,
    ): ExposureSolution {
        // Effective EV100 after ND attenuation and user exposure compensation
        val effectiveEv = sceneEv100 - ndFilter.stops - exposureCompEv
        val twoToEv = 2.0.pow(effectiveEv)

        return when (solveTarget) {
            SolveTarget.SHUTTER -> {
                val exactShutter = (aperture * aperture) / (twoToEv * (iso / 100.0))
                val isBulb = exactShutter > 30.0
                val isTooFast = exactShutter < SHUTTER_STOPS_SEC.first()
                val snappedShutter = if (isBulb) {
                    exactShutter
                } else {
                    nearestShutterStop(exactShutter)
                }
                val advisory = when {
                    isTooFast -> "Too bright — stop down, lower ISO, or add ND"
                    isBulb -> "Bulb mode — use tripod & cable/timer"
                    snappedShutter >= 1.0 / 30.0 -> "Tripod recommended for sharp results"
                    else -> null
                }
                ExposureSolution(
                    effectiveEv100 = effectiveEv,
                    aperture = aperture,
                    shutterSeconds = snappedShutter,
                    iso = iso,
                    exactSolvedValue = exactShutter,
                    isBulbShutter = isBulb,
                    isOutOfRange = isTooFast,
                    advisory = advisory,
                )
            }

            SolveTarget.APERTURE -> {
                val exactAperture = sqrt(shutterSeconds * twoToEv * (iso / 100.0))
                val isOutOfRange = exactAperture < APERTURE_STOPS.first() || exactAperture > APERTURE_STOPS.last()
                val snappedAperture = nearestApertureStop(exactAperture)
                val advisory = when {
                    exactAperture < APERTURE_STOPS.first() -> "Too dark for f/1.2 — slower shutter or higher ISO"
                    exactAperture > APERTURE_STOPS.last() -> "Too bright for f/32 — faster shutter or add ND"
                    else -> null
                }
                ExposureSolution(
                    effectiveEv100 = effectiveEv,
                    aperture = snappedAperture,
                    shutterSeconds = shutterSeconds,
                    iso = iso,
                    exactSolvedValue = exactAperture,
                    isBulbShutter = shutterSeconds > 30.0,
                    isOutOfRange = isOutOfRange,
                    advisory = advisory,
                )
            }

            SolveTarget.ISO -> {
                val exactIso = 100.0 * (aperture * aperture) / (shutterSeconds * twoToEv)
                val isOutOfRange = exactIso < ISO_STOPS.first() || exactIso > ISO_STOPS.last()
                val snappedIso = nearestIsoStop(exactIso)
                val advisory = when {
                    exactIso < ISO_STOPS.first() -> "Too bright for ISO 50 — faster shutter, stop down, or add ND"
                    exactIso > ISO_STOPS.last() -> "Very low light — open aperture or lengthen shutter"
                    snappedIso >= 6400 -> "High ISO — expect elevated sensor noise"
                    else -> null
                }
                ExposureSolution(
                    effectiveEv100 = effectiveEv,
                    aperture = aperture,
                    shutterSeconds = shutterSeconds,
                    iso = snappedIso,
                    exactSolvedValue = exactIso,
                    isBulbShutter = shutterSeconds > 30.0,
                    isOutOfRange = isOutOfRange,
                    advisory = advisory,
                )
            }
        }
    }

    /**
     * Computes maximum shutter time before star trailing appears using both the modern
     * **NPF rule** (`(35·N + 30·p) / (f · cos δ)`) and the classic **500-rule** (`500 / (f · crop)`).
     */
    fun calculateStarPinpointLimit(
        focalLengthMm: Double,
        aperture: Double,
        sensorFormat: SensorFormat,
        currentShutterSeconds: Double,
        targetDeclinationDeg: Double = 0.0,
    ): StarPinpointResult {
        val safeFocal = focalLengthMm.coerceAtLeast(1.0)
        val cosDec = cos(Math.toRadians(targetDeclinationDeg.coerceIn(-75.0, 75.0))).coerceAtLeast(0.25)
        val npf = (35.0 * aperture + 30.0 * sensorFormat.defaultPixelPitchUm) / (safeFocal * cosDec)
        val rule500 = 500.0 / (safeFocal * sensorFormat.cropFactor)
        return StarPinpointResult(
            npfMaxSeconds = npf,
            rule500MaxSeconds = rule500,
            isWithinNpf = currentShutterSeconds <= npf * 1.03,
            isWithinRule500 = currentShutterSeconds <= rule500 * 1.03,
        )
    }

    fun nearestApertureStop(value: Double): Double {
        if (!value.isFinite() || value <= APERTURE_STOPS.first()) return APERTURE_STOPS.first()
        if (value >= APERTURE_STOPS.last()) return APERTURE_STOPS.last()
        val logVal = ln(value)
        return APERTURE_STOPS.minBy { abs(ln(it) - logVal) }
    }

    fun nearestShutterStop(seconds: Double): Double {
        if (!seconds.isFinite() || seconds <= SHUTTER_STOPS_SEC.first()) return SHUTTER_STOPS_SEC.first()
        if (seconds >= SHUTTER_STOPS_SEC.last()) return SHUTTER_STOPS_SEC.last()
        val logVal = ln(seconds)
        return SHUTTER_STOPS_SEC.minBy { abs(ln(it) - logVal) }
    }

    fun nearestIsoStop(value: Double): Int {
        if (!value.isFinite() || value <= ISO_STOPS.first()) return ISO_STOPS.first()
        if (value >= ISO_STOPS.last()) return ISO_STOPS.last()
        val logVal = ln(value)
        return ISO_STOPS.minBy { abs(ln(it.toDouble()) - logVal) }
    }

    fun formatAperture(aperture: Double, locale: Locale = Locale.getDefault()): String {
        val rounded = (aperture * 10.0).roundToInt() / 10.0
        return if (rounded >= 10.0 && abs(rounded - rounded.roundToInt()) < 0.05) {
            "f/${rounded.roundToInt()}"
        } else {
            String.format(locale, "f/%.1f", rounded)
        }
    }

    fun formatShutter(seconds: Double, locale: Locale = Locale.getDefault()): String {
        if (!seconds.isFinite() || seconds <= 0.0) return "—"
        return when {
            seconds < 0.35 -> {
                val denom = (1.0 / seconds).roundToInt().coerceAtLeast(1)
                "1/${denom}s"
            }
            seconds < 1.0 -> String.format(locale, "%.1fs", seconds)
            seconds < 10.0 -> {
                val tenths = (seconds * 10.0).roundToInt()
                if (tenths % 10 == 0) "${tenths / 10}s" else String.format(locale, "%.1fs", tenths / 10.0)
            }
            seconds < 60.0 -> "${seconds.roundToInt()}s"
            seconds < 3600.0 -> {
                val totalSec = seconds.roundToInt()
                val m = totalSec / 60
                val s = totalSec % 60
                if (s == 0) "${m}m" else "${m}m ${s}s"
            }
            else -> {
                val totalMin = (seconds / 60.0).roundToInt()
                val h = totalMin / 60
                val m = totalMin % 60
                if (m == 0) "${h}h" else "${h}h ${m}m"
            }
        }
    }

    fun formatEv(ev: Double, locale: Locale = Locale.getDefault(), showPlusSign: Boolean = false): String {
        if (!ev.isFinite()) return "—"
        val sign = when {
            ev < -0.04 -> "\u2212"
            showPlusSign && ev > 0.04 -> "+"
            else -> ""
        }
        return String.format(locale, "%s%.1f", sign, abs(ev))
    }
}

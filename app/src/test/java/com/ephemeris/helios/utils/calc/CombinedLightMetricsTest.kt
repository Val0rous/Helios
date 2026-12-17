package com.ephemeris.helios.utils.calc

import com.ephemeris.helios.utils.datastore.ColorTempMode
import com.ephemeris.helios.utils.datastore.IlluminanceMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CombinedLightMetricsTest {

    private fun sampleSun(
        globalLux: Double = 0.0,
        directLux: Double = 0.0,
        diffuseLux: Double = 0.0,
        directK: Double = Double.NaN,
        globalK: Double = Double.NaN,
        diffuseK: Double = Double.NaN,
    ) = SunMetrics.SunMetricsResult(
        irradiance = 0.0,
        uvIntensity = 0.0,
        luminance = globalLux,
        directIlluminance = directLux,
        globalIlluminance = globalLux,
        diffuseIlluminance = diffuseLux,
        shadowRatio = 0.0,
        airMass = 0.0,
        colorTemp = directK,
        globalColorTemp = globalK,
        diffuseColorTemp = diffuseK,
        distanceKm = 149_600_000.0,
        distanceAu = 1.0,
        solarSpeed = 0.0,
    )

    private fun sampleMoon(
        globalLux: Double = 0.0,
        directLux: Double = 0.0,
        diffuseLux: Double = 0.0,
        directK: Double = Double.NaN,
        perceivedK: Double = Double.NaN,
    ) = MoonMetrics.LunarMetricsResult(
        illuminationPercent = 100.0,
        isWaxing = true,
        ageDays = 14.7,
        phase = MoonMetrics.LunarPhase.FULL_MOON,
        distanceKm = 384400.0,
        angularDiameterDegrees = 0.52,
        isSupermoon = false,
        illuminanceLux = globalLux,
        directIlluminanceLux = directLux,
        globalIlluminanceLux = globalLux,
        diffuseIlluminanceLux = diffuseLux,
        shadowRatio = 0.0,
        airMass = 1.5,
        colorTempKelvin = directK,
        perceivedColorTempKelvin = perceivedK,
    )

    @Test
    fun combineIlluminance_sumsLinearlyPerModeAndSanitizesInvalidValues() {
        val sun = sampleSun(globalLux = 1000.0, directLux = 700.0, diffuseLux = 300.0)
        val moon = sampleMoon(globalLux = 0.25, directLux = 0.20, diffuseLux = 0.05)

        assertEquals(1000.25, CombinedLightMetrics.combineIlluminance(sun, moon, IlluminanceMode.GLOBAL), 1e-9)
        assertEquals(700.20, CombinedLightMetrics.combineIlluminance(sun, moon, IlluminanceMode.DIRECT), 1e-9)
        assertEquals(300.05, CombinedLightMetrics.combineIlluminance(sun, moon, IlluminanceMode.DIFFUSE), 1e-9)
        assertEquals(0.25, CombinedLightMetrics.combineIlluminance(Double.NaN, 0.25), 1e-9)
        assertEquals(0.0, CombinedLightMetrics.combineIlluminance(-5.0, Double.NEGATIVE_INFINITY), 1e-9)
    }

    @Test
    fun combineColorTemp_daytimeSunDominatesOverMoon() {
        val sun = sampleSun(globalLux = 80_000.0, globalK = 5600.0)
        val moon = sampleMoon(globalLux = 0.08, directK = 4100.0, perceivedK = 5000.0)

        val combined = CombinedLightMetrics.combineColorTemp(sun, moon, ColorTempMode.GLOBAL)
        assertEquals(5600.0, combined, 0.01)
    }

    @Test
    fun combineColorTemp_twilightAndFullMoonUseIlluminanceWeightedMiredAverage() {
        // Equal illuminance (0.25 lx each) of 10,000 K twilight (100 MK^-1) and 4,000 K moonlight (250 MK^-1):
        // Mean mired = 175 MK^-1 -> 1,000,000 / 175 = 5714.2857 K (harmonic mean, not arithmetic 7,000 K).
        val sun = sampleSun(globalLux = 0.25, globalK = 10_000.0)
        val moon = sampleMoon(globalLux = 0.25, directK = 4_000.0, perceivedK = 5_200.0)

        val combined = CombinedLightMetrics.combineColorTemp(sun, moon, ColorTempMode.GLOBAL)
        assertEquals(1_000_000.0 / 175.0, combined, 1e-6)
    }

    @Test
    fun combineColorTemp_moonlitNightFallsBackToMoonAndHandlesOvercast() {
        val darkSun = sampleSun(globalLux = 0.0, directLux = 0.0, diffuseLux = 0.0)

        // Clear full moon night: GLOBAL and DIRECT both use physical moonlight CCT
        val clearMoon = sampleMoon(globalLux = 0.25, directLux = 0.20, diffuseLux = 0.05, directK = 4100.0, perceivedK = 5100.0)
        assertEquals(4100.0, CombinedLightMetrics.combineColorTemp(darkSun, clearMoon, ColorTempMode.GLOBAL), 1e-6)
        assertEquals(4100.0, CombinedLightMetrics.combineColorTemp(darkSun, clearMoon, ColorTempMode.DIRECT), 1e-6)
        assertEquals(5100.0, CombinedLightMetrics.combineColorTemp(darkSun, clearMoon, ColorTempMode.DIFFUSE), 1e-6)

        // Overcast full moon night: direct beam occluded (directK = NaN), GLOBAL falls back to perceived/diffused CCT
        val overcastMoon = sampleMoon(globalLux = 0.05, directLux = 0.0, diffuseLux = 0.05, directK = Double.NaN, perceivedK = 6000.0)
        assertEquals(6000.0, CombinedLightMetrics.combineColorTemp(darkSun, overcastMoon, ColorTempMode.GLOBAL), 1e-6)
        assertTrue(CombinedLightMetrics.combineColorTemp(darkSun, overcastMoon, ColorTempMode.DIRECT).isNaN())
        assertEquals(6000.0, CombinedLightMetrics.combineColorTemp(darkSun, overcastMoon, ColorTempMode.DIFFUSE), 1e-6)
    }

    @Test
    fun combineColorTemp_returnsNaNBelowUnnoticeableIlluminanceThreshold() {
        val darkSun = sampleSun(globalLux = 0.0, globalK = Double.NaN)
        // New Moon above horizon still has geometric air mass CCT, but negligible flux (0.0001 lx <= 0.0005 lx)
        val newMoon = sampleMoon(globalLux = 0.0001, directLux = 0.00008, directK = 4100.0, perceivedK = Double.NaN)

        assertTrue(CombinedLightMetrics.combineColorTemp(darkSun, newMoon, ColorTempMode.GLOBAL).isNaN())
        assertTrue(CombinedLightMetrics.combineColorTemp(darkSun, newMoon, ColorTempMode.DIRECT).isNaN())
    }
}

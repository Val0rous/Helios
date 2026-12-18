package com.ephemeris.helios.ui.composables.charts

import com.ephemeris.helios.utils.Charts
import com.ephemeris.helios.utils.calc.LunarEphemeris
import com.ephemeris.helios.utils.calc.SolarEphemeris
import com.ephemeris.helios.utils.location.Coordinates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartIconVisibilityTest {

    @Test
    fun sunVisibleDiscFraction_zeroBelowRiseThresholdAndTransitionsAcrossDiscDiameter() {
        val seaLevel = Coordinates(41.9, 12.5, altitude = 0.0, useHorizonDip = false)
        val rise = SolarEphemeris.ALT_SUNRISE_SUNSET.toFloat() // -0.833°
        val diameter = (2.0 * SolarEphemeris.MEAN_SEMI_DIAMETER_DEG).toFloat()

        // Below sunrise threshold (including civil twilight right below horizon) must be 0
        assertEquals(0f, computeVisibleDiscFraction(-5.0f, Charts.Sun.Daily.Elevation, seaLevel), 1e-5f)
        assertEquals(0f, computeVisibleDiscFraction(-1.5f, Charts.Sun.Daily.Elevation, seaLevel), 1e-5f)
        assertEquals(0f, computeVisibleDiscFraction(rise, Charts.Sun.Daily.Elevation, seaLevel), 1e-5f)

        // Halfway across apparent horizon = 50% visible
        assertEquals(
            0.5f,
            computeVisibleDiscFraction(rise + diameter * 0.5f, Charts.Sun.Daily.Elevation, seaLevel),
            1e-4f,
        )

        // Lower limb cleared horizon = 100% visible
        assertEquals(
            1f,
            computeVisibleDiscFraction(rise + diameter, Charts.Sun.Daily.Elevation, seaLevel),
            1e-5f,
        )
        assertEquals(1f, computeVisibleDiscFraction(10.0f, Charts.Sun.Daily.Elevation, seaLevel), 1e-5f)
    }

    @Test
    fun sunAndMoonVisibleDiscFraction_respectAltitudeHorizonDipWhenEnabled() {
        val mountainOff = Coordinates(45.8, 6.8, altitude = 3600.0, useHorizonDip = false)
        val mountainOn = Coordinates(45.8, 6.8, altitude = 3600.0, useHorizonDip = true)

        // At 3600m, dip = 0.032 * sqrt(3600) = 1.92° -> sun rises at -0.833 - 1.92 = -2.753°
        val dipRiseSun = mountainOn.sunApparentHorizonAlt.toFloat()
        val testAlt = dipRiseSun + 0.30f // ~-2.45° (risen with dip ON, still below with dip OFF)

        assertEquals(0f, computeVisibleDiscFraction(testAlt, Charts.Sun.Daily.Elevation, mountainOff), 1e-5f)
        assertTrue(computeVisibleDiscFraction(testAlt, Charts.Sun.Daily.Elevation, mountainOn) > 0.5f)
        assertEquals(0f, computeVisibleDiscFraction(dipRiseSun - 0.05f, Charts.Sun.Daily.Elevation, mountainOn), 1e-5f)

        // Same behavior for Moon
        val dipRiseMoon = mountainOn.moonApparentHorizonAlt.toFloat()
        val moonDiameter = (2.0 * LunarEphemeris.MEAN_SEMI_DIAMETER_DEG).toFloat()
        assertEquals(0f, computeVisibleDiscFraction(dipRiseMoon, Charts.Moon.Daily.Elevation, mountainOn), 1e-5f)
        assertEquals(
            0.5f,
            computeVisibleDiscFraction(dipRiseMoon + moonDiameter * 0.5f, Charts.Moon.Daily.Elevation, mountainOn),
            1e-4f,
        )
        assertEquals(
            1f,
            computeVisibleDiscFraction(dipRiseMoon + moonDiameter, Charts.Moon.Daily.Elevation, mountainOn),
            1e-5f,
        )
    }
}

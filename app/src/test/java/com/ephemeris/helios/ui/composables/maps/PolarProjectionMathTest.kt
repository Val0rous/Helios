package com.ephemeris.helios.ui.composables.maps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PolarProjectionMathTest {

    @Test
    fun polarLatitudeThreshold_detectsMercatorCutoffCleanly() {
        assertFalse(PolarProjectionMath.isPolarLatitude(0.0))
        assertFalse(PolarProjectionMath.isPolarLatitude(85.0))
        assertFalse(PolarProjectionMath.isPolarLatitude(-85.0))
        assertTrue(PolarProjectionMath.isPolarLatitude(85.01))
        assertTrue(PolarProjectionMath.isPolarLatitude(-85.01))
        assertTrue(PolarProjectionMath.isPolarLatitude(90.0))
        assertTrue(PolarProjectionMath.isPolarLatitude(-90.0))
    }

    @Test
    fun southPoleProjection_alignsNorthUpAndPoleSouth() {
        // Standing at 88°S, 0°E: South Pole (90°S) lies 2° directly South (+Y)
        val pole = PolarProjectionMath.projectRelativeDeg(
            lat = -90.0,
            lon = 0.0,
            centerLat = -88.0,
            centerLon = 0.0,
        )
        assertEquals(0.0, pole.xDeg, 1e-6)
        assertEquals(2.0, pole.yDeg, 1e-6)

        // Point further North along same meridian (86°S, 0°E) lies 2° directly North (-Y)
        val northPt = PolarProjectionMath.projectRelativeDeg(
            lat = -86.0,
            lon = 0.0,
            centerLat = -88.0,
            centerLon = 0.0,
        )
        assertEquals(0.0, northPt.xDeg, 1e-6)
        assertEquals(-2.0, northPt.yDeg, 1e-6)

        // At exact South Pole (-90°, 0°), meridian 90°E lies directly East (+X)
        val eastPt = PolarProjectionMath.projectRelativeDeg(
            lat = -85.0,
            lon = 90.0,
            centerLat = -90.0,
            centerLon = 0.0,
        )
        assertEquals(5.0, eastPt.xDeg, 1e-6)
        assertEquals(0.0, eastPt.yDeg, 1e-6)
    }

    @Test
    fun northPoleProjection_alignsNorthUpAndPoleNorth() {
        // Standing at 88°N, 0°E: North Pole (90°N) lies 2° directly North (-Y)
        val pole = PolarProjectionMath.projectRelativeDeg(
            lat = 90.0,
            lon = 0.0,
            centerLat = 88.0,
            centerLon = 0.0,
        )
        assertEquals(0.0, pole.xDeg, 1e-6)
        assertEquals(-2.0, pole.yDeg, 1e-6)

        // At exact North Pole (+90°, 0°), meridian 90°E lies directly East (+X)
        val eastPt = PolarProjectionMath.projectRelativeDeg(
            lat = 85.0,
            lon = 90.0,
            centerLat = 90.0,
            centerLon = 0.0,
        )
        assertEquals(5.0, eastPt.xDeg, 1e-6)
        assertEquals(0.0, eastPt.yDeg, 1e-6)
    }

    @Test
    fun panAcrossExactSouthPole_flipsMeridianAndCompensatesBearingSmoothly() {
        // Start at 89°S, 0°E; drag map UP by 2° (so crosshair moves 2° South across 90°S to 89°S, 180°E)
        val result = PolarProjectionMath.panByScreenDelta(
            centerLat = -89.0,
            centerLon = 0.0,
            panDxPx = 0f,
            panDyPx = -200f,
            pxPerDeg = 100f,
            bearingDeg = 0.0,
        )
        assertEquals(-89.0, result.latitude, 1e-6)
        assertEquals(180.0, result.longitude, 1e-6)
        assertEquals(180.0, result.bearingDeg, 1e-6)
    }

    @Test
    fun panAcrossExactNorthPole_flipsMeridianAndCompensatesBearingSmoothly() {
        // Start at 89°N, 0°E; drag map DOWN by 2° (so crosshair moves 2° North across 90°N to 89°N, 180°E)
        val result = PolarProjectionMath.panByScreenDelta(
            centerLat = 89.0,
            centerLon = 0.0,
            panDxPx = 0f,
            panDyPx = 200f,
            pxPerDeg = 100f,
            bearingDeg = 0.0,
        )
        assertEquals(89.0, result.latitude, 1e-6)
        assertEquals(180.0, result.longitude, 1e-6)
        assertEquals(180.0, result.bearingDeg, 1e-6)
    }
}

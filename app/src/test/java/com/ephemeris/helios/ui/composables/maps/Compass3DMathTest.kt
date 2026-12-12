package com.ephemeris.helios.ui.composables.maps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class Compass3DMathTest {

    @Test
    fun skyToEnu_mapsCardinalsAndZenithAccurately() {
        val north = Compass3DMath.skyToEnu(0.0, 0.0)
        assertEquals(0f, north.x, 1e-5f)
        assertEquals(1f, north.y, 1e-5f)
        assertEquals(0f, north.z, 1e-5f)

        val east = Compass3DMath.skyToEnu(90.0, 0.0)
        assertEquals(1f, east.x, 1e-5f)
        assertEquals(0f, east.y, 1e-5f)
        assertEquals(0f, east.z, 1e-5f)

        val south = Compass3DMath.skyToEnu(180.0, 0.0)
        assertEquals(0f, south.x, 1e-5f)
        assertEquals(-1f, south.y, 1e-5f)
        assertEquals(0f, south.z, 1e-5f)

        val zenith = Compass3DMath.skyToEnu(123.0, 90.0)
        assertEquals(0f, zenith.x, 1e-5f)
        assertEquals(0f, zenith.y, 1e-5f)
        assertEquals(1f, zenith.z, 1e-5f)
    }

    @Test
    fun domeCamera_projectsRightHandedAcrossYawAndPitch() {
        // Facing North at level horizon (pitch = 0°): East is right, Zenith is up, North is deeper than South
        val levelNorthCam = Compass3DMath.DomeCamera(
            yawDeg = 0f,
            pitchDeg = 0f,
            centerX = 500f,
            centerY = 500f,
            domeRadiusPx = 200f,
        )
        val east = levelNorthCam.projectSky(90.0, 0.0)
        val west = levelNorthCam.projectSky(270.0, 0.0)
        val zenith = levelNorthCam.projectSky(0.0, 90.0)
        val north = levelNorthCam.projectSky(0.0, 0.0)
        val south = levelNorthCam.projectSky(180.0, 0.0)

        assertTrue("East must project to the right of center", east.x > 500f)
        assertTrue("West must project to the left of center", west.x < 500f)
        assertTrue("Zenith must project above center", zenith.y < 500f)
        assertTrue("North must be farther into screen than South when facing North", north.depth > south.depth)

        // Facing East (yaw = 90°): South is to the right, North is to the left
        val eastCam = Compass3DMath.DomeCamera(
            yawDeg = 90f,
            pitchDeg = 34f,
            centerX = 500f,
            centerY = 500f,
            domeRadiusPx = 200f,
        )
        val southFromEast = eastCam.projectSky(180.0, 0.0)
        val northFromEast = eastCam.projectSky(0.0, 0.0)
        assertTrue("South must project right when facing East", southFromEast.x > 500f)
        assertTrue("North must project left when facing East", northFromEast.x < 500f)
    }

    @Test
    fun extractOrientationFromRotationMatrix_staysContinuousFromFlatToSkyGazing() {
        // Construct exact device->ENU rotation matrix for yaw (clockwise from North) and tiltUp (0° flat -> 120° skyward)
        fun rotationMatrixFor(yawDeg: Double, tiltUpDeg: Double): FloatArray {
            val y = Math.toRadians(yawDeg)
            val t = Math.toRadians(tiltUpDeg)
            val sinY = sin(y)
            val cosY = cos(y)
            val sinT = sin(t)
            val cosT = cos(t)

            // Device +X (right) = (cosY, -sinY, 0)
            // Device +Y (top)   = (sinY * cosT, cosY * cosT, sinT)
            // Device +Z (screen normal) = (-sinY * sinT, -cosY * sinT, cosT)
            return floatArrayOf(
                cosY.toFloat(), (sinY * cosT).toFloat(), (-sinY * sinT).toFloat(),
                (-sinY).toFloat(), (cosY * cosT).toFloat(), (-cosY * sinT).toFloat(),
                0f, sinT.toFloat(), cosT.toFloat(),
            )
        }

        val testYaws = listOf(0.0, 45.0, 90.0, 180.0, 237.5, 352.0)
        val testTilts = listOf(0.0, 25.0, 45.0, 75.0, 90.0, 115.0, 150.0)
        val declination = 4.5f

        for (yaw in testYaws) {
            for (tilt in testTilts) {
                val r = rotationMatrixFor(yaw, tilt)
                val reading = Compass3DMath.extractOrientationFromRotationMatrix(r, declinationDeg = declination)
                val magDelta = Compass3DMath.shortestAngleDeltaDeg(yaw.toFloat(), reading.magneticAzimuthDeg)
                val expectedTrue = Compass3DMath.normalizeDegrees(yaw.toFloat() + declination)
                val trueDelta = Compass3DMath.shortestAngleDeltaDeg(expectedTrue, reading.trueAzimuthDeg)

                assertEquals("Magnetic azimuth drift at yaw=$yaw, tilt=$tilt", 0f, magDelta, 0.2f)
                assertEquals("True azimuth drift at yaw=$yaw, tilt=$tilt", 0f, trueDelta, 0.2f)
                assertEquals("Device tilt mismatch at yaw=$yaw, tilt=$tilt", tilt.toFloat(), reading.devicePitchUpDeg, 0.2f)
                assertEquals("Camera pitch mismatch at tilt=$tilt", (90.0 - tilt).toFloat(), reading.cameraPitchDeg, 0.2f)
            }
        }
    }

    @Test
    fun mapDeviceTiltToCameraPitch_coversTopDownHorizonAndBelowViews() {
        assertEquals(90f, Compass3DMath.mapDeviceTiltToCameraPitch(0f), 1e-4f)
        assertEquals(45f, Compass3DMath.mapDeviceTiltToCameraPitch(45f), 1e-4f)
        assertEquals(0f, Compass3DMath.mapDeviceTiltToCameraPitch(90f), 1e-4f)
        assertEquals(-45f, Compass3DMath.mapDeviceTiltToCameraPitch(135f), 1e-4f)
        assertEquals(-90f, Compass3DMath.mapDeviceTiltToCameraPitch(180f), 1e-4f)
    }

    @Test
    fun domeCamera_supportsExactTopDownAndBottomUpViewsWithoutSingularity() {
        val topDown = Compass3DMath.DomeCamera(0f, 90f, 500f, 500f, 200f)
        val northTop = topDown.projectSky(0.0, 0.0)
        val eastTop = topDown.projectSky(90.0, 0.0)
        val zenithTop = topDown.projectSky(0.0, 90.0)
        assertEquals(500f, zenithTop.x, 1e-3f)
        assertEquals(500f, zenithTop.y, 1e-3f)
        assertTrue("North should be at top in top-down view", northTop.y < 500f)
        assertTrue("East should be at right in top-down view", eastTop.x > 500f)

        val bottomUp = Compass3DMath.DomeCamera(0f, -90f, 500f, 500f, 200f)
        val nadirBottom = bottomUp.projectSky(0.0, -90.0)
        val northBottom = bottomUp.projectSky(0.0, 0.0)
        assertEquals(500f, nadirBottom.x, 1e-3f)
        assertEquals(500f, nadirBottom.y, 1e-3f)
        assertTrue("North should flip toward bottom when looking straight up from below", northBottom.y > 500f)
    }

    @Test
    fun smoothAngleDeg_crossesNorthWraparoundCleanly() {
        val smoothedClockwise = Compass3DMath.smoothAngleDeg(currentDeg = 355f, targetDeg = 5f, alpha = 0.5f)
        assertEquals(0f, smoothedClockwise, 1e-3f)

        val smoothedCcw = Compass3DMath.smoothAngleDeg(currentDeg = 2f, targetDeg = 352f, alpha = 0.5f)
        assertEquals(357f, smoothedCcw, 1e-3f)
    }

    @Test
    fun azimuthToCardinal16_mapsBoundariesCorrectly() {
        assertEquals("N", Compass3DMath.azimuthToCardinal16(0f))
        assertEquals("N", Compass3DMath.azimuthToCardinal16(359.5f))
        assertEquals("NE", Compass3DMath.azimuthToCardinal16(45f))
        assertEquals("E", Compass3DMath.azimuthToCardinal16(90f))
        assertEquals("SE", Compass3DMath.azimuthToCardinal16(135f))
        assertEquals("S", Compass3DMath.azimuthToCardinal16(180f))
        assertEquals("SW", Compass3DMath.azimuthToCardinal16(225f))
        assertEquals("W", Compass3DMath.azimuthToCardinal16(270f))
        assertEquals("NW", Compass3DMath.azimuthToCardinal16(315f))
        assertEquals("NNW", Compass3DMath.azimuthToCardinal16(337.5f))
    }
}

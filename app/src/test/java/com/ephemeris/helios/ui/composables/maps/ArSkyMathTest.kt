package com.ephemeris.helios.ui.composables.maps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class ArSkyMathTest {

    // Upright portrait phone facing True North along horizon (0° alt, 0° roll):
    // Device +X -> East (1,0,0), Device +Y -> Up (0,0,1), Device +Z -> South (0,-1,0)
    private fun uprightFacingNorth(): FloatArray = floatArrayOf(
        1f, 0f, 0f,
        0f, 0f, -1f,
        0f, 1f, 0f,
    )

    // Phone flat on table with screen up (back camera looking straight down at Nadir):
    // Device +X -> East, Device +Y -> North, Device +Z -> Up
    private fun flatScreenUp(): FloatArray = floatArrayOf(
        1f, 0f, 0f,
        0f, 1f, 0f,
        0f, 0f, 1f,
    )

    // Phone lying screen-down facing Zenith (back camera looking straight up at +90°):
    // Device +X -> East, Device +Y -> South, Device +Z -> Down
    private fun backCameraFacingZenith(): FloatArray = floatArrayOf(
        1f, 0f, 0f,
        0f, -1f, 0f,
        0f, 0f, -1f,
    )

    @Test
    fun quaternion_roundTripsAllRotationBranches() {
        val matrices = listOf(
            flatScreenUp(), // trace > 0 (identity)
            uprightFacingNorth(), // 90° around X
            backCameraFacingZenith(), // 180° around X (r00 largest)
            floatArrayOf(-1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, -1f), // 180° around Y (r11 largest)
            floatArrayOf(-1f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 1f), // 180° around Z (r22 largest)
            ArSkyMath.applyWorldAzimuthOffset(uprightFacingNorth(), 137.5f),
        )

        for (m in matrices) {
            val q = ArSkyMath.rotationMatrixToQuaternion(m)
            val norm = sqrt(q.w * q.w + q.x * q.x + q.y * q.y + q.z * q.z)
            assertEquals(1f, norm, 1e-4f)

            val roundTrip = ArSkyMath.quaternionToRotationMatrix(q)
            for (i in 0 until 9) {
                assertEquals("Index $i mismatch", m[i], roundTrip[i], 1e-4f)
            }
        }
    }

    @Test
    fun slerp_handlesOppositeHemisphereAndMidpoint() {
        val q0 = ArSkyMath.rotationMatrixToQuaternion(uprightFacingNorth())
        val rEast = ArSkyMath.applyWorldAzimuthOffset(uprightFacingNorth(), 90f)
        val qEast = ArSkyMath.rotationMatrixToQuaternion(rEast)
        // Negated quaternion represents identical 3D rotation
        val qEastNeg = Quat(-qEast.w, -qEast.x, -qEast.y, -qEast.z)

        val midPos = ArSkyMath.slerp(q0, qEast, 0.5f)
        val midNeg = ArSkyMath.slerp(q0, qEastNeg, 0.5f)

        val aimPos = ArSkyMath.extractCameraAim(ArSkyMath.quaternionToRotationMatrix(midPos))
        val aimNeg = ArSkyMath.extractCameraAim(ArSkyMath.quaternionToRotationMatrix(midNeg))

        assertEquals(45f, aimPos.azimuthDeg, 0.25f)
        assertEquals(45f, aimNeg.azimuthDeg, 0.25f)
        assertEquals(0f, aimPos.altitudeDeg, 0.25f)
    }

    @Test
    fun applyWorldAzimuthOffset_positiveEastDeclinationShiftsNorthClockwise() {
        val rTrue = ArSkyMath.applyWorldAzimuthOffset(uprightFacingNorth(), 12f)
        val aim = ArSkyMath.extractCameraAim(rTrue)
        assertEquals(12f, aim.azimuthDeg, 0.05f)
        assertEquals(0f, aim.altitudeDeg, 0.05f)
    }

    @Test
    fun extractCameraAim_handlesCardinalHorizonZenithAndNadirWithoutNaN() {
        val aimNorth = ArSkyMath.extractCameraAim(uprightFacingNorth())
        assertEquals(0f, aimNorth.azimuthDeg, 0.1f)
        assertEquals(0f, aimNorth.altitudeDeg, 0.1f)

        val aimSouth = ArSkyMath.extractCameraAim(ArSkyMath.applyWorldAzimuthOffset(uprightFacingNorth(), 180f))
        assertEquals(180f, aimSouth.azimuthDeg, 0.1f)
        assertEquals(0f, aimSouth.altitudeDeg, 0.1f)

        val aimZenith = ArSkyMath.extractCameraAim(backCameraFacingZenith())
        assertEquals(90f, aimZenith.altitudeDeg, 0.1f)
        assertFalse(aimZenith.azimuthDeg.isNaN())

        val aimNadir = ArSkyMath.extractCameraAim(flatScreenUp())
        assertEquals(-90f, aimNadir.altitudeDeg, 0.1f)
        assertFalse(aimNadir.azimuthDeg.isNaN())
    }

    @Test
    fun computeViewfinderFov_appliesCenterCropAndZoomRatio() {
        // 4:3 sensor (8mm x 6mm), focal length 6mm, tall 9:20 portrait viewport
        val fov1x = ArSkyMath.computeViewfinderFov(
            sensorWidthMm = 8f,
            sensorHeightMm = 6f,
            focalLengthMm = 6f,
            viewWidthPx = 1080f,
            viewHeightPx = 2400f,
            zoomRatio = 1f,
        )
        // Portrait CenterCrop fits height (8mm) -> tanHalfY = 8 / (2 * 6) = 0.6667
        assertEquals(8f / 12f, fov1x.tanHalfFovY, 1e-4f)
        // Width is center-cropped to 8 * (1080 / 2400) = 3.6mm -> tanHalfX = 3.6 / 12 = 0.3
        assertEquals(0.3f, fov1x.tanHalfFovX, 1e-4f)
        assertTrue(fov1x.verticalFovDeg > fov1x.horizontalFovDeg)

        val fov2x = ArSkyMath.computeViewfinderFov(
            sensorWidthMm = 8f,
            sensorHeightMm = 6f,
            focalLengthMm = 6f,
            viewWidthPx = 1080f,
            viewHeightPx = 2400f,
            zoomRatio = 2f,
        )
        assertEquals(fov1x.tanHalfFovX / 2f, fov2x.tanHalfFovX, 1e-4f)
        assertEquals(fov1x.tanHalfFovY / 2f, fov2x.tanHalfFovY, 1e-4f)
    }

    @Test
    fun projection_placesTargetsInExpectedScreenQuadrantsAndDirectionOfManualDrag() {
        val fov = ArSkyMath.defaultFov(1000f, 2000f, zoomRatio = 1f)
        val proj = ArSkyMath.ArCameraProjection(uprightFacingNorth(), fov, 1000f, 2000f)

        val northHorizon = proj.projectSky(0.0, 0.0)
        assertNotNull(northHorizon)
        assertEquals(500f, northHorizon!!.x, 1e-3f)
        assertEquals(1000f, northHorizon.y, 1e-3f)
        assertTrue(northHorizon.isOnScreen)

        val slightlyEast = proj.projectSky(10.0, 0.0)!!
        assertTrue("East of North should appear right of center", slightlyEast.x > 500f)
        assertEquals(1000f, slightlyEast.y, 1e-3f)

        val slightlyWest = proj.projectSky(350.0, 0.0)!!
        assertTrue("West of North should appear left of center", slightlyWest.x < 500f)

        val aboveHorizon = proj.projectSky(0.0, 15.0)!!
        assertEquals(500f, aboveHorizon.x, 1e-3f)
        assertTrue("Positive altitude should appear above center", aboveHorizon.y < 1000f)

        val behindCamera = proj.projectSky(180.0, 0.0)
        assertNull("Target directly behind camera must not project", behindCamera)

        // Decreasing world azimuth offset shifts AR sky objects right (+x), matching rightward user drag
        val rShifted = ArSkyMath.applyWorldAzimuthOffset(uprightFacingNorth(), -5f)
        val projShifted = ArSkyMath.ArCameraProjection(rShifted, fov, 1000f, 2000f)
        val shiftedNorth = projShifted.projectSky(0.0, 0.0)!!
        assertTrue("Negative offset should shift North marker right", shiftedNorth.x > 500f)
    }

    @Test
    fun projectClippedSegment_clipsAcrossNearPlaneWithoutDroppingVisiblePart() {
        val fov = ArSkyMath.defaultFov(1000f, 2000f)
        val proj = ArSkyMath.ArCameraProjection(uprightFacingNorth(), fov, 1000f, 2000f)

        // Segment from North (forward = +1) to South-East (behind camera, az = 110°)
        val pFront = Compass3DMath.skyToEnu(0.0, 0.0)
        val pBehind = Compass3DMath.skyToEnu(110.0, 0.0)
        val seg = proj.projectClippedSegment(pFront, pBehind)
        assertNotNull(seg)
        assertEquals(500f, seg!!.x0, 1e-2f)
        assertTrue("Clipped end toward East must lie to the right", seg.x1 > seg.x0)

        // Segment completely behind camera
        val pBack1 = Compass3DMath.skyToEnu(170.0, 0.0)
        val pBack2 = Compass3DMath.skyToEnu(190.0, 0.0)
        assertNull(proj.projectClippedSegment(pBack1, pBack2))
    }

    @Test
    fun computeEdgeIndicator_guidesTowardOffScreenTargetsAndHidesWhenVisible() {
        val fov = ArSkyMath.defaultFov(1000f, 2000f)
        val proj = ArSkyMath.ArCameraProjection(uprightFacingNorth(), fov, 1000f, 2000f)

        // Visible dead-ahead target -> null indicator
        val visibleInd = proj.computeEdgeIndicator(
            Compass3DMath.skyToEnu(0.0, 0.0),
            left = 40f,
            top = 120f,
            right = 960f,
            bottom = 1880f,
        )
        assertNull(visibleInd)

        // Target due East (90° right of North) -> right edge, pointing right (~0°)
        val eastInd = proj.computeEdgeIndicator(
            Compass3DMath.skyToEnu(90.0, 0.0),
            left = 40f,
            top = 120f,
            right = 960f,
            bottom = 1880f,
        )
        assertNotNull(eastInd)
        assertEquals(960f, eastInd!!.x, 1e-2f)
        assertEquals(0f, eastInd.angleDeg, 1f)
        assertEquals(90f, eastInd.angularDistanceDeg, 0.5f)

        // Target at Zenith (+90° alt) -> top edge, pointing up (~-90°)
        val zenithInd = proj.computeEdgeIndicator(
            Compass3DMath.skyToEnu(0.0, 90.0),
            left = 40f,
            top = 120f,
            right = 960f,
            bottom = 1880f,
        )
        assertNotNull(zenithInd)
        assertEquals(120f, zenithInd!!.y, 1e-2f)
        assertEquals(-90f, zenithInd.angleDeg, 1f)

        // Target directly behind (South, 180°) -> valid finite edge position
        val behindInd = proj.computeEdgeIndicator(
            Compass3DMath.skyToEnu(180.0, 0.0),
            left = 40f,
            top = 120f,
            right = 960f,
            bottom = 1880f,
        )
        assertNotNull(behindInd)
        assertFalse(behindInd!!.x.isNaN())
        assertFalse(behindInd.y.isNaN())
        assertEquals(180f, behindInd.angularDistanceDeg, 0.5f)
    }

    @Test
    fun rollRotation_keepsHorizonLockedWhenDeviceTiltsSideways() {
        // Rotate upright North-facing phone 90° clockwise around viewing axis (-Z):
        // Device +X now points Down (0,0,-1), Device +Y points East (1,0,0), Device +Z still South (0,-1,0)
        val rolled90Cw = floatArrayOf(
            0f, 1f, 0f,
            0f, 0f, -1f,
            -1f, 0f, 0f,
        )
        val fov = ArSkyMath.defaultFov(1000f, 1000f)
        val proj = ArSkyMath.ArCameraProjection(rolled90Cw, fov, 1000f, 1000f)

        // Point due East (az 15°, alt 0°) should now project toward TOP of screen (y < 500)
        val eastPt = proj.projectSky(15.0, 0.0)!!
        assertEquals(500f, eastPt.x, 1e-2f)
        assertTrue(eastPt.y < 500f)

        // Point above North horizon (az 0°, alt +15°) should now project toward LEFT of screen (x < 500)
        val upPt = proj.projectSky(0.0, 15.0)!!
        assertTrue(upPt.x < 500f)
        assertEquals(500f, upPt.y, 1e-2f)
        assertTrue(abs(cos(Math.toRadians(15.0)) - upPt.forward) < 1e-4)
        assertTrue(sin(Math.toRadians(15.0)) > 0.0)
    }
}

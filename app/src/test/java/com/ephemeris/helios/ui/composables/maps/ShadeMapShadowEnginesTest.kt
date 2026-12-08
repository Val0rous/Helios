package com.ephemeris.helios.ui.composables.maps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.tan

class ShadeMapShadowEnginesTest {

    // --- ShadeMapLighting tests ---

    @Test
    fun lighting_transitionsSmoothlyAcrossHorizonWithoutAbruptBlackout() {
        val justAbove = ShadeMapLighting.evaluate(0.2)
        val exactHorizon = ShadeMapLighting.evaluate(0.0)
        val justBelow = ShadeMapLighting.evaluate(-0.2)
        val blueHour = ShadeMapLighting.evaluate(-6.0)
        val deepNight = ShadeMapLighting.evaluate(-20.0)

        // Direct intensity must NOT snap from >2.0 to 0.0 across 0°
        assertTrue(
            "Direct intensity should remain positive at exact sunset (was ${exactHorizon.directIntensity})",
            exactHorizon.directIntensity in 0.45..0.80,
        )
        assertTrue(
            "Direct intensity change across ±0.2° should be smooth (was ${justAbove.directIntensity} -> ${justBelow.directIntensity})",
            abs(justAbove.directIntensity - justBelow.directIntensity) < 0.25,
        )

        // Buildings must stay clearly legible (never crushed pitch-black) at dusk, blue hour, and night
        fun luminance(c: androidx.compose.ui.graphics.Color): Float =
            0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue

        assertTrue("Horizon building luminance should be bright warm dusk", luminance(exactHorizon.buildingColor) > 0.50f)
        assertTrue("Blue hour building luminance should stay legible", luminance(blueHour.buildingColor) > 0.35f)
        assertTrue("Deep night building luminance should not be crushed black", luminance(deepNight.buildingColor) > 0.18f)
        assertTrue("Ambient intensity at night should remain legible", deepNight.ambientIntensity >= 0.20)
    }

    @Test
    fun lighting_usesUnifiedCustomBuildingShadowsAcrossAllDaytimeAltitudesWithoutNativeCsm() {
        val midday = ShadeMapLighting.evaluate(50.0)
        val midMorning = ShadeMapLighting.evaluate(19.0)
        val lowSun = ShadeMapLighting.evaluate(10.0)
        val veryLowSun = ShadeMapLighting.evaluate(1.5)
        val sunset = ShadeMapLighting.evaluate(0.0)
        val belowCutoff = ShadeMapLighting.evaluate(-2.0)

        // Native Mapbox CSM shadows stay permanently disabled (preventing 15° clip, 19° patchwork, and roof acne)
        for (state in listOf(midday, midMorning, lowSun, veryLowSun, sunset, belowCutoff)) {
            assertFalse(state.castNativeShadows)
            assertEquals(0.0, state.nativeBuildingShadowIntensity, 1e-6)
        }

        // Unified custom building shadows run smoothly across the entire day (0.54 low-sun -> 0.46 midday)
        assertEquals(0.46, midday.customBuildingShadowOpacity, 1e-4)
        assertTrue(midMorning.customBuildingShadowOpacity in 0.50..0.55)
        assertEquals(0.54, lowSun.customBuildingShadowOpacity, 1e-4)
        assertEquals(0.54, veryLowSun.customBuildingShadowOpacity, 1e-4)

        // At sunset (0°): smoothly tapering, not zero; below -1.5°: completely gone
        assertTrue(sunset.customBuildingShadowOpacity in 0.15..0.35)
        assertEquals(0.0, belowCutoff.customBuildingShadowOpacity, 1e-6)
        assertEquals(0.0, belowCutoff.terrainShadowOpacity, 1e-6)
    }

    @Test
    fun lighting_avoidsHillshadeHalfSingularityAndStaysWithinMapboxSpecBoundsAcrossAllAltitudes() {
        // Sweep every 0.1° from -18° to 90°
        for (tenths in -180..900) {
            val alt = tenths / 10.0
            val state = ShadeMapLighting.evaluate(alt)
            assertTrue(
                "hillshadeExaggeration=${state.hillshadeExaggeration} at alt=$alt° must stay <= 0.46 to avoid FP16 0/0 NaN near 0.50",
                state.hillshadeExaggeration in 0.0..0.46,
            )
            assertTrue(
                "directIntensity=${state.directIntensity} at alt=$alt° must stay within Mapbox [0, 1] spec",
                state.directIntensity in 0.0..1.0,
            )
            assertTrue(
                "ambientIntensity=${state.ambientIntensity} at alt=$alt° must stay within Mapbox [0, 1] spec",
                state.ambientIntensity in 0.0..1.0,
            )
        }
    }

    // --- TerrainShadowMath tests ---

    @Test
    fun terrariumDecoder_decodesSeaLevelAndPeaksAccurately() {
        // Sea level = 0m => R=128, G=0, B=0
        assertEquals(0f, TerrainShadowMath.decodeTerrariumElevation(128, 0, 0), 1e-4f)
        // +1000m => 33768 = 131*256 + 232
        assertEquals(1000f, TerrainShadowMath.decodeTerrariumElevation(131, 232, 0), 1e-4f)
        // -100m => 32668 = 127*256 + 156
        assertEquals(-100f, TerrainShadowMath.decodeTerrariumElevation(127, 156, 0), 1e-4f)
    }

    @Test
    fun terrainShadow_castsOppositeSunAzimuthWithExactPhysicalLength() {
        val tileSize = 64
        val padding = 32
        val gridSize = tileSize + 2 * padding
        val metersPerPixel = 50.0
        val elevations = FloatArray(gridSize * gridSize)

        // Place a 500m sharp ridge running North-South along the center column
        val ridgeCol = padding + tileSize / 2
        for (row in 0 until gridSize) {
            elevations[row * gridSize + ridgeCol] = 500f
        }

        // Sun due East (azimuth = 90°) at 45° altitude -> shadow must extend 500m (10 pixels) WEST
        val mask45 = TerrainShadowMath.computeShadowMask(
            paddedElevations = elevations,
            tileSize = tileSize,
            padding = padding,
            metersPerPixel = metersPerPixel,
            sunAzimuthDeg = 90.0,
            sunAltitudeDeg = 45.0,
            applyEarthCurvature = false,
        )

        val midRow = tileSize / 2
        val ridgeOutCol = tileSize / 2
        // East of ridge (sunward) must remain sunlit
        assertEquals(0f, mask45[midRow * tileSize + (ridgeOutCol + 2)], 1e-4f)
        // 5 pixels (250m) west of ridge must be solidly in shadow
        assertTrue(mask45[midRow * tileSize + (ridgeOutCol - 5)] > 0.9f)
        // 12 pixels (600m) west of ridge must be sunlit again (> 500m / tan(45°))
        assertEquals(0f, mask45[midRow * tileSize + (ridgeOutCol - 12)], 1e-4f)

        // Sun due East at 10° altitude -> shadow length = 500 / tan(10°) ≈ 2835m ≈ 56.7 pixels!
        val mask10 = TerrainShadowMath.computeShadowMask(
            paddedElevations = elevations,
            tileSize = tileSize,
            padding = padding,
            metersPerPixel = metersPerPixel,
            sunAzimuthDeg = 90.0,
            sunAltitudeDeg = 10.0,
            applyEarthCurvature = false,
        )
        // 25 pixels (1250m) west of ridge must now be deeply in shadow (whereas at 45° it was sunlit)
        assertTrue(mask10[midRow * tileSize + (ridgeOutCol - 25)] > 0.9f)
    }

    @Test
    fun terrainShadow_castsNorthWhenSunIsSouth() {
        val tileSize = 64
        val padding = 16
        val gridSize = tileSize + 2 * padding
        val elevations = FloatArray(gridSize * gridSize)

        // East-West ridge at middle row
        val ridgeRow = padding + tileSize / 2
        for (col in 0 until gridSize) {
            elevations[ridgeRow * gridSize + col] = 400f
        }

        // Sun due South (180°) at 20° altitude -> shadow casts NORTH (smaller row index)
        val mask = TerrainShadowMath.computeShadowMask(
            paddedElevations = elevations,
            tileSize = tileSize,
            padding = padding,
            metersPerPixel = 50.0,
            sunAzimuthDeg = 180.0,
            sunAltitudeDeg = 20.0,
            applyEarthCurvature = false,
        )

        val midCol = tileSize / 2
        val ridgeOutRow = tileSize / 2
        // North of ridge (smaller row) -> shadowed
        assertTrue(mask[(ridgeOutRow - 8) * tileSize + midCol] > 0.9f)
        // South of ridge (larger row, sunward) -> sunlit
        assertEquals(0f, mask[(ridgeOutRow + 2) * tileSize + midCol], 1e-4f)
    }

    @Test
    fun terrainShadow_earthCurvatureShortensGrazingLongDistanceShadows() {
        val tileSize = 64
        val padding = 64
        val gridSize = tileSize + 2 * padding
        val metersPerPixel = 500.0 // 32 km padding!
        val elevations = FloatArray(gridSize * gridSize)

        // Tall 1000m mountain ridge 30 km (60 pixels) east of tile center
        val ridgeCol = padding + tileSize / 2 + 60
        for (row in 0 until gridSize) {
            elevations[row * gridSize + ridgeCol] = 1000f
        }

        // At 1.85° altitude, flat-Earth shadow is 1000 / tan(1.85°) ≈ 30.96 km (reaches tile center),
        // while curved-Earth drops the mountain by 30000² / (2 * 7.323e6) ≈ 61.5m so it falls short!
        val flatMask = TerrainShadowMath.computeShadowMask(
            paddedElevations = elevations,
            tileSize = tileSize,
            padding = padding,
            metersPerPixel = metersPerPixel,
            sunAzimuthDeg = 90.0,
            sunAltitudeDeg = 1.85,
            applyEarthCurvature = false,
        )
        val curvedMask = TerrainShadowMath.computeShadowMask(
            paddedElevations = elevations,
            tileSize = tileSize,
            padding = padding,
            metersPerPixel = metersPerPixel,
            sunAzimuthDeg = 90.0,
            sunAltitudeDeg = 1.85,
            applyEarthCurvature = true,
        )

        val centerIdx = (tileSize / 2) * tileSize + (tileSize / 2)
        assertTrue("Flat Earth ray should shadow center", flatMask[centerIdx] > 0.5f)
        assertTrue(
            "Curved Earth ray should produce less shadow than flat Earth at 30 km",
            curvedMask[centerIdx] < flatMask[centerIdx],
        )
    }

    @Test
    fun terrainShadow_returnsZeroMaskBelowHorizonCutoff() {
        val tileSize = 32
        val padding = 16
        val gridSize = tileSize + 2 * padding
        val elevations = FloatArray(gridSize * gridSize) { i -> if (i % 7 == 0) 2000f else 0f }

        val mask = TerrainShadowMath.computeShadowMask(
            paddedElevations = elevations,
            tileSize = tileSize,
            padding = padding,
            metersPerPixel = 100.0,
            sunAzimuthDeg = 120.0,
            sunAltitudeDeg = -2.0,
        )
        assertTrue(mask.all { it == 0f })
    }

    @Test
    fun terrainShadow_suppressesSrtmMicroNoisePatchworkAtThreeDegrees() {
        val tileSize = 64
        val padding = 16
        val gridSize = tileSize + 2 * padding
        // Simulate flat urban ground with ±2.5m SRTM 30m DEM vertical jitter (5m peak-to-peak)
        val noisyFlat = FloatArray(gridSize * gridSize) { i ->
            val r = i / gridSize
            val c = i % gridSize
            if ((r + c) % 2 == 0) 25.0f else 20.0f
        }

        val mask = TerrainShadowMath.computeShadowMask(
            paddedElevations = noisyFlat,
            tileSize = tileSize,
            padding = padding,
            metersPerPixel = 54.0,
            sunAzimuthDeg = 95.0,
            sunAltitudeDeg = 3.0,
            applyEarthCurvature = false,
        )
        assertTrue("Expected zero patchwork shadows on ±2.5m noisy flat ground at 3°", mask.all { it == 0f })
    }

    // --- BuildingShadowMath tests ---

    @Test
    fun buildingShadow_stretchesContinuouslyBelow15DegreesDownToHorizon() {
        val height = 20.0
        val lat = 45.0

        val at15 = BuildingShadowMath.projectShadowOffset(height, lat, sunAzimuthDeg = 270.0, sunAltitudeDeg = 15.0)
        val at5 = BuildingShadowMath.projectShadowOffset(height, lat, sunAzimuthDeg = 270.0, sunAltitudeDeg = 5.0)
        val at2 = BuildingShadowMath.projectShadowOffset(height, lat, sunAzimuthDeg = 270.0, sunAltitudeDeg = 2.0)

        // Exact lengths = h / tan(alt)
        assertEquals(height / tan(Math.toRadians(15.0)), at15.lengthMeters, 1e-3)
        assertEquals(height / tan(Math.toRadians(5.0)), at5.lengthMeters, 1e-3)
        assertEquals(BuildingShadowMath.MAX_SHADOW_LENGTH_METERS, at2.lengthMeters, 1e-3) // 20/tan(2°) = 572.7m -> capped at 550m

        // Sun in West (270°) -> shadow stretches EAST (dLng > 0, dLat ≈ 0)
        assertTrue(at5.dLng > at15.dLng)
        assertEquals(0.0, at5.dLat, 1e-9)
    }
}

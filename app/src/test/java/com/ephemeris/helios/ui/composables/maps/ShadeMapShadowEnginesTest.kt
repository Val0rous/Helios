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

    @Test
    fun lighting_enablesMoonShadowsOnlyWhenDarkEnoughAndScalesGraduallyWithPhaseAndAltitude() {
        // 1. Daytime and civil twilight: even a high Full Moon MUST NOT cast lunar shadows
        val daytime = ShadeMapLighting.evaluate(
            sunAltitudeDeg = 20.0,
            sunAzimuthDeg = 180.0,
            moonAltitudeDeg = 40.0,
            moonAzimuthDeg = 90.0,
            moonIlluminationFraction = 1.0,
        )
        assertFalse(daytime.isLunarShadowActive)
        assertEquals(180.0, daytime.activeLightAzimuthDeg, 1e-6)

        val civilTwilight = ShadeMapLighting.evaluate(
            sunAltitudeDeg = -4.0,
            sunAzimuthDeg = 280.0,
            moonAltitudeDeg = 40.0,
            moonAzimuthDeg = 90.0,
            moonIlluminationFraction = 1.0,
        )
        assertFalse(civilTwilight.isLunarShadowActive)
        assertEquals(0.0, civilTwilight.terrainShadowOpacity, 1e-6)
        assertEquals(0.0, civilTwilight.customBuildingShadowOpacity, 1e-6)

        // 2. Deep night: New Moon / thin crescent or Moon below horizon casts NO shadows
        val newMoonNight = ShadeMapLighting.evaluate(
            sunAltitudeDeg = -18.0,
            sunAzimuthDeg = 0.0,
            moonAltitudeDeg = 45.0,
            moonAzimuthDeg = 140.0,
            moonIlluminationFraction = 0.15,
        )
        assertFalse(newMoonNight.isLunarShadowActive)
        assertEquals(0.0, newMoonNight.terrainShadowOpacity, 1e-6)
        assertEquals(0.0, newMoonNight.customBuildingShadowOpacity, 1e-6)

        val moonBelowHorizon = ShadeMapLighting.evaluate(
            sunAltitudeDeg = -18.0,
            sunAzimuthDeg = 0.0,
            moonAltitudeDeg = -1.0,
            moonAzimuthDeg = 140.0,
            moonIlluminationFraction = 1.0,
        )
        assertFalse(moonBelowHorizon.isLunarShadowActive)
        assertEquals(0.0, moonBelowHorizon.terrainShadowOpacity, 1e-6)

        // 3. Gradual emergence as sky darkens (nautical -> astronomical twilight) with Full Moon
        val nauticalTwilight = ShadeMapLighting.evaluate(
            sunAltitudeDeg = -8.5,
            sunAzimuthDeg = 290.0,
            moonAltitudeDeg = 35.0,
            moonAzimuthDeg = 125.0,
            moonIlluminationFraction = 1.0,
        )
        val fullMoonNight = ShadeMapLighting.evaluate(
            sunAltitudeDeg = -18.0,
            sunAzimuthDeg = 0.0,
            moonAltitudeDeg = 35.0,
            moonAzimuthDeg = 125.0,
            moonIlluminationFraction = 1.0,
        )
        assertTrue(nauticalTwilight.isLunarShadowActive)
        assertTrue(fullMoonNight.isLunarShadowActive)
        assertEquals(125.0, fullMoonNight.activeLightAzimuthDeg, 1e-6)
        assertEquals(35.0, fullMoonNight.activeLightAltitudeDeg, 1e-6)
        assertTrue(
            "Full astronomical night should have stronger lunar shadows than mid-nautical twilight",
            fullMoonNight.terrainShadowOpacity > nauticalTwilight.terrainShadowOpacity * 1.5,
        )
        assertTrue(
            "Full Moon shadows should be clearly visible yet softer than daytime Sun",
            fullMoonNight.terrainShadowOpacity in 0.30..0.42 &&
                fullMoonNight.customBuildingShadowOpacity in 0.30..0.42,
        )

        // 4. Phase monotonicity: Quarter < Gibbous < Full Moon
        val quarterMoon = ShadeMapLighting.evaluate(-18.0, 0.0, 35.0, 125.0, 0.50)
        val gibbousMoon = ShadeMapLighting.evaluate(-18.0, 0.0, 35.0, 125.0, 0.75)
        assertTrue(quarterMoon.isLunarShadowActive)
        assertTrue(quarterMoon.terrainShadowOpacity < gibbousMoon.terrainShadowOpacity)
        assertTrue(gibbousMoon.terrainShadowOpacity < fullMoonNight.terrainShadowOpacity)

        // 5. Lunar horizon extinction: low 2° Moon casts much softer shadow than high 35° Moon
        val lowMoon = ShadeMapLighting.evaluate(-18.0, 0.0, 2.0, 125.0, 1.0)
        assertTrue(lowMoon.isLunarShadowActive)
        assertTrue(lowMoon.terrainShadowOpacity < fullMoonNight.terrainShadowOpacity * 0.25)

        // 6. Smooth handoff across -6° onset & Mapbox spec bounds across full sweep
        var prevDirect = ShadeMapLighting.evaluate(-2.0, 270.0, 35.0, 120.0, 1.0).directIntensity
        for (tenths in -21 downTo -180) {
            val sunAlt = tenths / 10.0
            val s = ShadeMapLighting.evaluate(sunAlt, 270.0, 35.0, 120.0, 1.0)
            assertTrue("Smooth direct intensity at sunAlt=$sunAlt°", abs(s.directIntensity - prevDirect) < 0.05)
            assertTrue("hillshade <= 0.46 at sunAlt=$sunAlt°", s.hillshadeExaggeration in 0.0..0.46)
            assertTrue("directIntensity in [0,1] at sunAlt=$sunAlt°", s.directIntensity in 0.0..1.0)
            assertTrue("ambientIntensity in [0,1] at sunAlt=$sunAlt°", s.ambientIntensity in 0.0..1.0)
            prevDirect = s.directIntensity
        }
    }

    @Test
    fun shadeMapLighting_eclipseModulationDimsSolarTotalityAndSuppressesLunarShadows() {
        val clearNoon = ShadeMapLighting.evaluate(
            sunAltitudeDeg = 45.0,
            sunAzimuthDeg = 180.0,
            moonAltitudeDeg = 45.0,
            moonAzimuthDeg = 180.0,
            moonIlluminationFraction = 0.0,
            eclipseState = null,
        )
        val totalSolarState = com.ephemeris.helios.utils.calc.EclipseEphemeris.InstantEclipseState.Solar(
            phase = com.ephemeris.helios.utils.calc.EclipseEphemeris.SolarEclipsePhase.TOTAL,
            magnitude = 1.03,
            obscuration = 1.0,
            separationInSolarRadii = 0.02,
            moonToSunRadiusRatio = 1.03,
            positionAngleDeg = 90.0,
            zenithAngleDeg = 90.0,
            skyDimmingFactor = 1.0,
            isAboveHorizon = true,
        )
        val eclipsedNoon = ShadeMapLighting.evaluate(
            sunAltitudeDeg = 45.0,
            sunAzimuthDeg = 180.0,
            moonAltitudeDeg = 45.0,
            moonAzimuthDeg = 180.0,
            moonIlluminationFraction = 0.0,
            eclipseState = totalSolarState,
        )
        assertTrue("Solar totality must dramatically dim direct intensity", eclipsedNoon.directIntensity < clearNoon.directIntensity * 0.2)
        assertEquals(0.0, eclipsedNoon.terrainShadowOpacity, 1e-6)
        assertEquals(0.0, eclipsedNoon.customBuildingShadowOpacity, 1e-6)
        assertTrue("Hillshade exaggeration must stay <= 0.45", eclipsedNoon.hillshadeExaggeration in 0.0..0.45)

        // Total lunar eclipse (Blood Moon) must suppress Full Moon cast shadows
        val clearFullMoon = ShadeMapLighting.evaluate(
            sunAltitudeDeg = -20.0,
            sunAzimuthDeg = 0.0,
            moonAltitudeDeg = 40.0,
            moonAzimuthDeg = 180.0,
            moonIlluminationFraction = 1.0,
            eclipseState = null,
        )
        val bloodMoonState = com.ephemeris.helios.utils.calc.EclipseEphemeris.InstantEclipseState.Lunar(
            phase = com.ephemeris.helios.utils.calc.EclipseEphemeris.LunarEclipsePhase.TOTAL,
            penumbralMagnitude = 2.2,
            umbralMagnitude = 1.25,
            umbralObscuration = 1.0,
            shadowDistanceInLunarRadii = 0.3,
            umbraRadiusInLunarRadii = 2.6,
            penumbraRadiusInLunarRadii = 4.6,
            shadowPositionAngleDeg = 110.0,
            shadowZenithAngleDeg = 110.0,
            bloodMoonIntensity = 1.0,
            isAboveHorizon = true,
        )
        val eclipsedFullMoon = ShadeMapLighting.evaluate(
            sunAltitudeDeg = -20.0,
            sunAzimuthDeg = 0.0,
            moonAltitudeDeg = 40.0,
            moonAzimuthDeg = 180.0,
            moonIlluminationFraction = 1.0,
            eclipseState = bloodMoonState,
        )
        assertTrue(clearFullMoon.isLunarShadowActive)
        assertFalse("Total lunar eclipse should suppress lunar cast shadows", eclipsedFullMoon.isLunarShadowActive)
        assertEquals(0.0, eclipsedFullMoon.terrainShadowOpacity, 1e-6)
        assertEquals(0.0, eclipsedFullMoon.customBuildingShadowOpacity, 1e-6)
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

    @Test
    fun terrainShadow_twoByTwoSunQuadrantMatchesThreeByThreeAcrossAllOctants() {
        val tileSize = 32
        val grid3 = tileSize * 3
        val grid2 = tileSize * 2
        // Create varied mountainous terrain across a 3×3 tile block
        val full3x3 = FloatArray(grid3 * grid3) { idx ->
            val r = idx / grid3
            val c = idx % grid3
            val peak1 = (800f - kotlin.math.hypot((c - 20f), (r - 22f)) * 28f).coerceAtLeast(0f)
            val peak2 = (950f - kotlin.math.hypot((c - 74f), (r - 18f)) * 30f).coerceAtLeast(0f)
            val peak3 = (720f - kotlin.math.hypot((c - 78f), (r - 76f)) * 25f).coerceAtLeast(0f)
            val peak4 = (880f - kotlin.math.hypot((c - 16f), (r - 74f)) * 26f).coerceAtLeast(0f)
            maxOf(peak1, peak2, peak3, peak4)
        }

        val azimuths = doubleArrayOf(22.0, 67.0, 112.0, 157.0, 202.0, 247.0, 292.0, 337.0)
        for (az in azimuths) {
            val mask3x3 = TerrainShadowMath.computeShadowMask(
                paddedElevations = full3x3,
                tileSize = tileSize,
                padding = tileSize,
                metersPerPixel = 50.0,
                sunAzimuthDeg = az,
                sunAltitudeDeg = 12.0,
                applyEarthCurvature = true,
            )

            val q = TerrainShadowMath.computeSunQuadrant(az)
            val colBase = if (q.sunTileDx < 0) 0 else tileSize
            val rowBase = if (q.sunTileDy < 0) 0 else tileSize
            val sub2x2 = FloatArray(grid2 * grid2)
            for (r in 0 until grid2) {
                System.arraycopy(full3x3, (rowBase + r) * grid3 + colBase, sub2x2, r * grid2, grid2)
            }

            val mask2x2 = TerrainShadowMath.computeShadowMask(
                elevations = sub2x2,
                gridWidth = grid2,
                gridHeight = grid2,
                tileSize = tileSize,
                outColStart = q.outColStart(tileSize),
                outRowStart = q.outRowStart(tileSize),
                metersPerPixel = 50.0,
                sunAzimuthDeg = az,
                sunAltitudeDeg = 12.0,
                applyEarthCurvature = true,
            )

            for (i in mask3x3.indices) {
                // Identical to within < 0.001 (less than 0.25/255 alpha step) across all 8 octants
                assertEquals("Mismatch at az=$az° pixel=$i", mask3x3[i], mask2x2[i], 1e-3f)
            }
        }
    }

    @Test
    fun terrainShadow_keepsLengtheningBelowHalfDegreeDownToSunrise() {
        val tileSize = 64
        val padding = 64
        val gridSize = tileSize + 2 * padding
        val metersPerPixel = 200.0
        val elevations = FloatArray(gridSize * gridSize)

        // 80m ridge on East side of center tile:
        // At 0.7° -> shadow length ≈ 6,548 m (~33 px, halfway across the 64px tile)
        // At 0.1° -> shadow length ≈ 45,836 m (sweeps completely across the 64px tile)
        val peakCol = padding + tileSize - 4
        for (row in 0 until gridSize) {
            elevations[row * gridSize + peakCol] = 80f
        }

        val mask07 = TerrainShadowMath.computeShadowMask(
            paddedElevations = elevations,
            tileSize = tileSize,
            padding = padding,
            metersPerPixel = metersPerPixel,
            sunAzimuthDeg = 90.0,
            sunAltitudeDeg = 0.7,
            applyEarthCurvature = false,
        )
        val mask01 = TerrainShadowMath.computeShadowMask(
            paddedElevations = elevations,
            tileSize = tileSize,
            padding = padding,
            metersPerPixel = metersPerPixel,
            sunAzimuthDeg = 90.0,
            sunAltitudeDeg = 0.1,
            applyEarthCurvature = false,
        )

        val shadowed07 = mask07.count { it > 0.5f }
        val shadowed01 = mask01.count { it > 0.5f }
        assertTrue(
            "Expected terrain shadow at 0.1° ($shadowed01 px) to extend farther than at 0.7° ($shadowed07 px)",
            shadowed01 > shadowed07,
        )
    }

    @Test
    fun demDiskCache_quantizesElevationsToHalfMeterAndRoundTrips() {
        val sample = floatArrayOf(-430.5f, 0f, 3715.0f, 8848.5f, 123.4f)
        val encoded = DemTileDiskCache.encodeHalfMeterShorts(sample)
        val decoded = DemTileDiskCache.decodeHalfMeterShorts(encoded, sample.size)
        for (i in sample.indices) {
            assertEquals(sample[i], decoded[i], 0.26f)
        }
    }

    @Test
    fun coarseHorizon_distanceTrackedCurvedEarthMatchesAnalyticalFormula() {
        val gridW = 160
        val gridH = 32
        val metersPerPixel = 1000.0 // 1 km/px
        val elevations = FloatArray(gridW * gridH)

        // 3,715m Teide-like ridge running N-S at col = 140
        val peakCol = 140
        val peakHeight = 3715f
        for (r in 0 until gridH) {
            elevations[r * gridW + peakCol] = peakHeight
        }

        val altDeg = 0.5
        val field = TerrainShadowMath.computeHorizonField(
            elevations = elevations,
            gridWidth = gridW,
            gridHeight = gridH,
            metersPerPixel = metersPerPixel,
            sunAzimuthDeg = 90.0, // Sun due East -> sweeps West (decreasing col)
            sunAltitudeDeg = altDeg,
            applyEarthCurvature = true,
        )

        val midRow = gridH / 2
        val tanAlt = tan(Math.toRadians(altDeg))
        for (distKm in intArrayOf(40, 80, 120)) {
            val col = peakCol - distKm
            val dMeters = distKm * 1000.0
            val expectedH = (
                peakHeight - dMeters * tanAlt -
                    (dMeters * dMeters) / (2.0 * TerrainShadowMath.EFFECTIVE_EARTH_RADIUS_M)
                ).toFloat()
            val idx = midRow * gridW + col
            assertEquals("Curved-Earth ray height mismatch at ${distKm}km", expectedH, field.horizonH[idx], 0.5f)
            assertEquals("Tracked occluder distance mismatch at ${distKm}km", dMeters.toFloat(), field.horizonDist[idx], 1.0f)
        }
    }

    @Test
    fun coarseHorizon_castsContinuousShadowOntoFlatOceanTileFarDownwindOfPeakWithoutSunwardLeak() {
        val tileSize = 32
        val coarseGridSize = tileSize * 2
        val fineGridSize = tileSize * 2
        val fineZ = 12
        val coarseZ = 8 // scale = 16 -> 1 coarse tile = 16 fine tiles (~138 km at Tenerife)
        val scale = 1 shl (fineZ - coarseZ)

        // Tenerife area at z=12: fine tile (1856, 1711) -> coarse (116, 106)
        val cx = 116
        val cy = 106
        val sunAz = 90.0 // Sun due East -> shadow casts West; dxPair=(0,1), dyPair=(-1,0)
        val sunAlt = 1.0
        val quadrant = TerrainShadowMath.computeSunQuadrant(sunAz)

        // Coarse 2×2 covers cx=116..117 (cols 0..63), cy=105..106 (rows 0..63).
        // Put a 3,715m Mount Teide massif in the eastern half of coarse tile 116 (cols 24..28, rows 44..52).
        val coarseElev = FloatArray(coarseGridSize * coarseGridSize)
        for (r in 44..52) {
            for (c in 24..28) {
                coarseElev[r * coarseGridSize + c] = 3715f
            }
        }
        val coarseMpp = TerrainShadowMath.tileMetersPerPixel(coarseZ, cy, tileSize)
        val coarseField = TerrainShadowMath.computeHorizonField(
            elevations = coarseElev,
            gridWidth = coarseGridSize,
            gridHeight = coarseGridSize,
            metersPerPixel = coarseMpp,
            sunAzimuthDeg = sunAz,
            sunAltitudeDeg = sunAlt,
            applyEarthCurvature = true,
        )

        // 1) Pick a completely flat ocean fine tile FAR WEST (downwind) of Teide:
        //    fineX = cx*16 + 4 (= coarse col 8..10, ~6 fine tiles / ~50 km west of Teide!)
        //    fineY = cy*16 + 8 (= coarse row 48, directly aligned with Teide's latitude)
        val downwindFineX = cx * scale + 4
        val downwindFineY = cy * scale + 8
        val flatOceanFine = FloatArray(fineGridSize * fineGridSize) // 0m everywhere!
        val fineMpp = TerrainShadowMath.tileMetersPerPixel(fineZ, downwindFineY, tileSize)

        val unseededMask = TerrainShadowMath.computeShadowMask(
            elevations = flatOceanFine,
            gridWidth = fineGridSize,
            gridHeight = fineGridSize,
            tileSize = tileSize,
            outColStart = quadrant.outColStart(tileSize),
            outRowStart = quadrant.outRowStart(tileSize),
            metersPerPixel = fineMpp,
            sunAzimuthDeg = sunAz,
            sunAltitudeDeg = sunAlt,
            applyEarthCurvature = true,
            coarseSeed = null,
        )
        assertTrue("Unseeded flat ocean tile should have zero shadow (the old cutoff)", unseededMask.all { it == 0f })

        val downwindSeed = TerrainShadowMath.buildCoarseHorizonSeed(
            fineZ = fineZ,
            fineX = downwindFineX,
            fineY = downwindFineY,
            coarseZ = coarseZ,
            quadrant = quadrant,
            field = coarseField,
            tileSize = tileSize,
        )
        val seededMask = TerrainShadowMath.computeShadowMask(
            elevations = flatOceanFine,
            gridWidth = fineGridSize,
            gridHeight = fineGridSize,
            tileSize = tileSize,
            outColStart = quadrant.outColStart(tileSize),
            outRowStart = quadrant.outRowStart(tileSize),
            metersPerPixel = fineMpp,
            sunAzimuthDeg = sunAz,
            sunAltitudeDeg = sunAlt,
            applyEarthCurvature = true,
            coarseSeed = downwindSeed,
        )
        val centerPixel = seededMask[(tileSize / 2) * tileSize + (tileSize / 2)]
        assertTrue(
            "Seeded flat ocean tile ~50 km downwind of 3,715m peak must be deeply shadowed (was $centerPixel)",
            centerPixel > 0.9f,
        )

        // 2) Pick a flat ocean fine tile EAST (sunward) of Teide: fineX = cx*16 + 15 (= coarse col 30..32)
        val sunwardFineX = cx * scale + 15
        val sunwardSeed = TerrainShadowMath.buildCoarseHorizonSeed(
            fineZ = fineZ,
            fineX = sunwardFineX,
            fineY = downwindFineY,
            coarseZ = coarseZ,
            quadrant = quadrant,
            field = coarseField,
            tileSize = tileSize,
        )
        val sunwardMask = TerrainShadowMath.computeShadowMask(
            elevations = flatOceanFine,
            gridWidth = fineGridSize,
            gridHeight = fineGridSize,
            tileSize = tileSize,
            outColStart = quadrant.outColStart(tileSize),
            outRowStart = quadrant.outRowStart(tileSize),
            metersPerPixel = fineMpp,
            sunAzimuthDeg = sunAz,
            sunAltitudeDeg = sunAlt,
            applyEarthCurvature = true,
            coarseSeed = sunwardSeed,
        )
        assertTrue("Sunward ocean tile east of peak must remain 100% sunlit", sunwardMask.all { it == 0f })
    }

    @Test
    fun coarseHorizon_selectsOptimalZoomByAltitudeAndSkipsHighSun() {
        // Tenerife at z=12 (28.3°N -> fine tile width ≈ 8.6 km)
        val yTenerife = 1711
        assertEquals(null, TerrainShadowMath.selectCoarseHorizonZoom(12, yTenerife, sunAltitudeDeg = 50.0))
        assertEquals(null, TerrainShadowMath.selectCoarseHorizonZoom(12, yTenerife, sunAltitudeDeg = -2.0))
        assertEquals(10, TerrainShadowMath.selectCoarseHorizonZoom(12, yTenerife, sunAltitudeDeg = 10.0))
        assertEquals(8, TerrainShadowMath.selectCoarseHorizonZoom(12, yTenerife, sunAltitudeDeg = 2.0))
        assertEquals(7, TerrainShadowMath.selectCoarseHorizonZoom(12, yTenerife, sunAltitudeDeg = 0.2))
    }

    // --- BuildingShadowMath tests ---

    @Test
    fun buildingShadow_stretchesContinuouslyBelowOneDegreeDownToHorizon() {
        val height = 20.0
        val lat = 45.0

        val at15 = BuildingShadowMath.projectShadowOffset(height, lat, sunAzimuthDeg = 270.0, sunAltitudeDeg = 15.0)
        val at5 = BuildingShadowMath.projectShadowOffset(height, lat, sunAzimuthDeg = 270.0, sunAltitudeDeg = 5.0)
        val at07 = BuildingShadowMath.projectShadowOffset(height, lat, sunAzimuthDeg = 270.0, sunAltitudeDeg = 0.7)
        val at03 = BuildingShadowMath.projectShadowOffset(height, lat, sunAzimuthDeg = 270.0, sunAltitudeDeg = 0.3)

        // Exact lengths = h / tan(alt) all the way below 0.7° down to sunrise/sunset
        assertEquals(height / tan(Math.toRadians(15.0)), at15.lengthMeters, 1e-3)
        assertEquals(height / tan(Math.toRadians(5.0)), at5.lengthMeters, 1e-3)
        assertEquals(height / tan(Math.toRadians(0.7)), at07.lengthMeters, 1e-3)
        assertEquals(height / tan(Math.toRadians(0.3)), at03.lengthMeters, 1e-3)
        assertTrue("Shadow at 0.3° must stretch farther than at 0.7°", at03.lengthMeters > at07.lengthMeters)

        // Sun in West (270°) -> shadow stretches EAST (dLng > 0, dLat ≈ 0)
        assertTrue(at5.dLng > at15.dLng)
        assertEquals(0.0, at5.dLat, 1e-9)
    }

    // --- 3D Building Mesh & Shadow Mapping tests (R2 / MapLibre-portable core) ---

    @Test
    fun triangulator_handlesConcaveLShapeAndCourtyardHolePreservingArea() {
        // Concave L-shape: 20×20 square minus 10×10 top-right notch -> exact area = 300 m²
        val lX = doubleArrayOf(0.0, 20.0, 20.0, 10.0, 10.0, 0.0)
        val lY = doubleArrayOf(0.0, 0.0, 10.0, 10.0, 20.0, 20.0)
        val lTris = PolygonTriangulator2D.triangulate(lX, lY)
        assertEquals(4 * 6, lTris.size) // 6-gon -> 4 triangles
        assertEquals(300.0, totalTriangleArea(lTris), 1e-4)

        // Square with courtyard hole: 20×20 outer (400 m²) minus 8×8 inner CW hole (64 m²) = 336 m²
        val sqX = doubleArrayOf(0.0, 20.0, 20.0, 0.0)
        val sqY = doubleArrayOf(0.0, 0.0, 20.0, 20.0)
        val holeX = doubleArrayOf(6.0, 6.0, 14.0, 14.0) // CW
        val holeY = doubleArrayOf(6.0, 14.0, 14.0, 6.0)
        val courtyardTris = PolygonTriangulator2D.triangulate(sqX, sqY, listOf(holeX), listOf(holeY))
        assertTrue("Courtyard triangulation must produce triangles", courtyardTris.isNotEmpty())
        assertEquals(336.0, totalTriangleArea(courtyardTris), 1e-4)
    }

    @Test
    fun buildingMeshBuilder_producesOutwardWallNormalsAndSlopedRoofNormals() {
        val originLng = 12.0407
        val originLat = 44.2227 // Forlì
        val footprint = squareBuilding(
            centerLng = originLng,
            centerLat = originLat,
            halfMeters = 10.0,
            heightMeters = 12.0,
            roofShape = BuildingRoofShape.GABLED,
            roofHeightMeters = 4.0,
        )

        val mesh = BuildingMeshBuilder.build(
            buildings = listOf(footprint),
            originLng = originLng,
            originLat = originLat,
            elevationSampler = TerrainElevationSampler { _, _ -> 34.0 },
        )
        assertFalse("Mesh must not be empty", mesh.isEmpty)
        assertEquals(34.0, mesh.originZ, 1e-4)
        assertEquals(1f, mesh.resolvedElevationRatio, 1e-6f)

        var horizontalWallVerts = 0
        var slopedRoofVerts = 0
        val v = mesh.vertices
        for (i in 0 until mesh.vertexCount) {
            val base = i * BuildingMesh3D.STRIDE_FLOATS
            val nx = v[base + 3]
            val ny = v[base + 4]
            val nz = v[base + 5]
            val isRoof = v[base + 7]
            val nLen = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
            assertEquals("Every normal must be unit length", 1f, nLen, 1e-3f)
            if (isRoof < 0.5f && abs(nz) < 1e-3f) {
                horizontalWallVerts++
            }
            if (isRoof > 0.5f && nz > 0.1f && nz < 0.99f) {
                slopedRoofVerts++
            }
        }
        assertTrue("Expected vertical wall vertices", horizontalWallVerts >= 24)
        assertTrue("Expected diagonal gabled roof vertices with tilted normals", slopedRoofVerts >= 12)
    }

    @Test
    fun buildingMeshBuilder_addsHillsideSkirtWithoutFloatingOnSlopedTerrain() {
        val originLng = 11.35
        val originLat = 46.50
        val footprint = squareBuilding(
            centerLng = originLng,
            centerLat = originLat,
            halfMeters = 10.0,
            heightMeters = 10.0,
        )
        // Steep terrain rising +8m across the building footprint (center at 108m, downhill at 100m)
        val mesh = BuildingMeshBuilder.build(
            buildings = listOf(footprint),
            originLng = originLng,
            originLat = originLat,
            elevationSampler = TerrainElevationSampler { lng, _ ->
                if (lng >= originLng) 108.0 else 100.0
            },
        )
        // Roof sits at centerGround + height (108 + 10 - originZ), foundation extends below min ground (100 - 3.5 - originZ)
        assertTrue("Roof must reach centerGround + height", mesh.maxZ >= (118.0 - mesh.originZ - 0.1).toFloat())
        assertTrue("Foundation skirt must extend below minGround", mesh.minZ <= (96.6 - mesh.originZ).toFloat())
    }

    @Test
    fun buildingMeshBuilder_anchorsRoofToCenterGroundSoCornerBumpsDoNotInflateHeight() {
        val originLng = 11.35
        val originLat = 46.50
        val footprint = squareBuilding(
            centerLng = originLng,
            centerLat = originLat,
            halfMeters = 10.0,
            heightMeters = 10.0,
        )
        // Mild +1.5m DEM bump on one side while footprint center is at 100m
        val mesh = BuildingMeshBuilder.build(
            buildings = listOf(footprint),
            originLng = originLng,
            originLat = originLat,
            elevationSampler = TerrainElevationSampler { lng, _ ->
                if (lng > originLng + 1e-5) 101.5 else 100.0
            },
        )
        // Roof stays anchored at centerGround + 10m (110m), not inflated to 111.5m
        assertEquals(10.0f, mesh.maxZ, 0.05f)
    }

    @Test
    fun mercatorModelMatrix_mapsLocalVerticesToExactWorldPixelsAtHighZoom() {
        val originLng = 12.0407
        val originLat = 44.2227
        val testLng = 12.0462
        val testLat = 44.2281
        val zoom = 18.0

        val (localX, localY) = ShadowProjectionMath.geoToLocalMeters(testLng, testLat, originLng, originLat)
        val model = ShadowProjectionMath.computeMercatorModelMatrix(
            originLng = originLng,
            originLat = originLat,
            originZ = 120.0,
            cameraLat = originLat,
            zoom = zoom,
        )

        // Transform local (localX, localY, 15.0) through model matrix
        val worldX = model[0] * localX + model[4] * localY + model[8] * 15.0 + model[12]
        val worldY = model[1] * localX + model[5] * localY + model[9] * 15.0 + model[13]
        val worldZ = model[2] * localX + model[6] * localY + model[10] * 15.0 + model[14]

        val worldSize = 512.0 * Math.pow(2.0, zoom)
        val expectedWorldX = BuildingMeshBuilder.lngToNormMercatorX(testLng) * worldSize
        val expectedWorldY = BuildingMeshBuilder.latToNormMercatorY(testLat) * worldSize

        assertEquals(expectedWorldX, worldX, 1e-4)
        assertEquals(expectedWorldY, worldY, 1e-4)
        assertEquals(135.0, worldZ, 1e-6)
    }

    @Test
    fun sunLightProjection_castsUpwindBuildingOntoDownwindNeighborWallAcrossAltitudes() {
        // Tall building (25m) 15m EAST of a shorter neighbor (15m)
        val originLng = 12.0407
        val originLat = 44.2227
        val metersPerDegLng = BuildingShadowMath.METERS_PER_DEGREE_LAT * kotlin.math.cos(Math.toRadians(originLat))
        val eastCaster = squareBuilding(
            centerLng = originLng + 15.0 / metersPerDegLng,
            centerLat = originLat,
            halfMeters = 5.0,
            heightMeters = 25.0,
        )
        val westReceiver = squareBuilding(
            centerLng = originLng - 5.0 / metersPerDegLng,
            centerLat = originLat,
            halfMeters = 5.0,
            heightMeters = 15.0,
        )
        val mesh = BuildingMeshBuilder.build(
            buildings = listOf(eastCaster, westReceiver),
            originLng = originLng,
            originLat = originLat,
            elevationSampler = TerrainElevationSampler { _, _ -> 0.0 },
        )

        // Test both mid-morning (35°) and low grazing sun (3°) from due East (90°)
        for (sunAlt in listOf(35.0, 3.0)) {
            val proj = ShadowProjectionMath.computeSunLightVP(
                mesh = mesh,
                cameraLocalX = 0.0,
                cameraLocalY = 0.0,
                cameraZoom = 16.0,
                sunAzimuthDeg = 90.0,
                sunAltitudeDeg = sunAlt,
                shadowMapSize = 2048,
            )

            // Sun ray traveling WEST from caster top (x=10, y=0, z=25) hits westReceiver's east wall (x=0, y=0)
            // at height zWall = 25 - 10 * tan(sunAlt)
            val wallHitZ = (25.0 - 10.0 * tan(Math.toRadians(sunAlt))).toFloat()
            val casterNdc = transformPoint(proj.lightVP, 10f, 0f, 25f)
            val wallNdc = transformPoint(proj.lightVP, 0f, 0f, wallHitZ)

            // Same light-space XY texel, and caster depth MUST be strictly smaller (closer to sun) than wall depth
            assertEquals("Caster & wall hit must align in light-space X at alt=$sunAlt", casterNdc[0], wallNdc[0], 1e-3f)
            assertEquals("Caster & wall hit must align in light-space Y at alt=$sunAlt", casterNdc[1], wallNdc[1], 1e-3f)
            assertTrue(
                "Caster depth (${casterNdc[2]}) must be closer to sun than neighbor wall (${wallNdc[2]}) at alt=$sunAlt",
                casterNdc[2] < wallNdc[2],
            )
            assertTrue("Wall hit must lie inside shadow frustum NDC [-1, 1]", wallNdc[0] in -1f..1f && wallNdc[1] in -1f..1f && wallNdc[2] in -1f..1f)
        }
    }

    @Test
    fun sunLightProjection_tightensFrustumAtHighZoomAndMaximizesVerticalWallResolution() {
        val originLng = 12.0407
        val originLat = 44.2227
        val metersPerDegLng = BuildingShadowMath.METERS_PER_DEGREE_LAT * kotlin.math.cos(Math.toRadians(originLat))
        // Spread buildings across a 400m neighborhood
        val buildings = listOf(-180.0, 0.0, 180.0).map { dx ->
            squareBuilding(
                centerLng = originLng + dx / metersPerDegLng,
                centerLat = originLat,
                halfMeters = 10.0,
                heightMeters = 12.0,
            )
        }
        val mesh = BuildingMeshBuilder.build(
            buildings = buildings,
            originLng = originLng,
            originLat = originLat,
            elevationSampler = TerrainElevationSampler { _, _ -> 0.0 },
        )

        val projZ16 = ShadowProjectionMath.computeSunLightVP(
            mesh = mesh,
            cameraLocalX = 0.0,
            cameraLocalY = 0.0,
            cameraZoom = 16.0,
            sunAzimuthDeg = 90.0,
            sunAltitudeDeg = 15.0,
            shadowMapSize = 4096,
        )
        val projZ185 = ShadowProjectionMath.computeSunLightVP(
            mesh = mesh,
            cameraLocalX = 0.0,
            cameraLocalY = 0.0,
            cameraZoom = 18.5,
            sunAzimuthDeg = 90.0,
            sunAltitudeDeg = 15.0,
            shadowMapSize = 4096,
        )

        assertTrue(
            "High zoom shadow texels (${projZ185.texelSizeMeters}m) must be < 5cm and much sharper than z16 (${projZ16.texelSizeMeters}m)",
            projZ185.texelSizeMeters < 0.05f && projZ185.texelSizeMeters < projZ16.texelSizeMeters * 0.4f,
        )
        // Non-square frustum gives a 10m vertical wall a large vertical NDC span at 15° sun
        val baseNdc = transformPoint(projZ185.lightVP, 0f, 0f, 0f)
        val topNdc = transformPoint(projZ185.lightVP, 0f, 0f, 10f)
        val wallVerticalTexels = abs(topNdc[1] - baseNdc[1]) * 0.5f * 4096f
        assertTrue("10m wall should span > 400 vertical shadow texels at z18.5 (got $wallVerticalTexels)", wallVerticalTexels > 400f)
    }

    private fun squareBuilding(
        centerLng: Double,
        centerLat: Double,
        halfMeters: Double,
        heightMeters: Double,
        roofShape: BuildingRoofShape = BuildingRoofShape.FLAT,
        roofHeightMeters: Double = 0.0,
    ): BuildingFootprint {
        val dLat = halfMeters / BuildingShadowMath.METERS_PER_DEGREE_LAT
        val dLng = halfMeters / (BuildingShadowMath.METERS_PER_DEGREE_LAT * kotlin.math.cos(Math.toRadians(centerLat)))
        val ring = listOf(
            GeoPoint(centerLng - dLng, centerLat - dLat),
            GeoPoint(centerLng + dLng, centerLat - dLat),
            GeoPoint(centerLng + dLng, centerLat + dLat),
            GeoPoint(centerLng - dLng, centerLat + dLat),
        )
        return BuildingFootprint(
            rings = listOf(ring),
            heightMeters = heightMeters,
            minHeightMeters = 0.0,
            minLng = centerLng - dLng,
            maxLng = centerLng + dLng,
            minLat = centerLat - dLat,
            maxLat = centerLat + dLat,
            roofShape = roofShape,
            roofHeightMeters = roofHeightMeters,
        )
    }

    private fun totalTriangleArea(tris: DoubleArray): Double {
        var area = 0.0
        var i = 0
        while (i + 5 < tris.size) {
            val ax = tris[i]
            val ay = tris[i + 1]
            val bx = tris[i + 2]
            val by = tris[i + 3]
            val cx = tris[i + 4]
            val cy = tris[i + 5]
            area += 0.5 * abs((bx - ax) * (cy - ay) - (by - ay) * (cx - ax))
            i += 6
        }
        return area
    }

    private fun transformPoint(m: FloatArray, x: Float, y: Float, z: Float): FloatArray {
        val ox = m[0] * x + m[4] * y + m[8] * z + m[12]
        val oy = m[1] * x + m[5] * y + m[9] * z + m[13]
        val oz = m[2] * x + m[6] * y + m[10] * z + m[14]
        val ow = m[3] * x + m[7] * y + m[11] * z + m[15]
        return floatArrayOf(ox / ow, oy / ow, oz / ow)
    }
}

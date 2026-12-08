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
}

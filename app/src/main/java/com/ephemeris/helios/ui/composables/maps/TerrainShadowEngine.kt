package com.ephemeris.helios.ui.composables.maps

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.mapbox.bindgen.DataRef
import com.mapbox.maps.CanonicalTileID
import com.mapbox.maps.Image
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan

internal data class DemTileKey(val z: Int, val x: Int, val y: Int)

internal data class CoarseHorizonKey(
    val z: Int,
    val x: Int,
    val y: Int,
    val azQuant: Int,
    val altQuant: Int,
)

/**
 * Coarse-zoom horizon field computed on a 2×2 sun-quadrant block, tracking both the winning
 * occluder's ray elevation ([horizonH], meters ASL) and its ground distance ([horizonDist], meters)
 * so fine tiles can continue exact curved-Earth propagation seamlessly across tile boundaries.
 */
internal class CoarseHorizonField(
    val width: Int,
    val height: Int,
    val horizonH: FloatArray,
    val horizonDist: FloatArray,
    val maxHorizonHeight: Float,
) {
    /** Bilinearly samples `(horizonH, horizonDist)` into [out] (`[0]=H`, `[1]=dist`). */
    fun sampleInto(cCol: Float, cRow: Float, out: FloatArray) {
        val x = cCol.coerceIn(0f, (width - 1).toFloat())
        val y = cRow.coerceIn(0f, (height - 1).toFloat())
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val x1 = if (x0 + 1 < width) x0 + 1 else x0
        val y1 = if (y0 + 1 < height) y0 + 1 else y0
        val fx = x - x0
        val fy = y - y0
        val w00 = (1f - fx) * (1f - fy)
        val w10 = fx * (1f - fy)
        val w01 = (1f - fx) * fy
        val w11 = fx * fy

        val i00 = y0 * width + x0
        val i10 = y0 * width + x1
        val i01 = y1 * width + x0
        val i11 = y1 * width + x1

        out[0] = horizonH[i00] * w00 + horizonH[i10] * w10 + horizonH[i01] * w01 + horizonH[i11] * w11
        out[1] = horizonDist[i00] * w00 + horizonDist[i10] * w10 + horizonDist[i01] * w01 + horizonDist[i11] * w11
    }
}

/**
 * Maps fine 2×2 grid pixel coordinates `(fCol, fRow)` into a [CoarseHorizonField] covering the
 * same sun-facing quadrant at a coarser zoom level.
 */
internal data class CoarseHorizonSeed(
    val field: CoarseHorizonField,
    val colOffsetFinePx: Float,
    val rowOffsetFinePx: Float,
    val invScale: Float,
) {
    fun sampleFinePixel(fCol: Float, fRow: Float, out: FloatArray) {
        val cCol = (colOffsetFinePx + fCol + 0.5f) * invScale - 0.5f
        val cRow = (rowOffsetFinePx + fRow + 0.5f) * invScale - 0.5f
        field.sampleInto(cCol, cRow, out)
    }
}

/**
 * Sun-facing 2×2 tile neighborhood offsets (`dx` ∈ {-1, +1}, `dy` ∈ {-1, +1}) indicating which
 * adjacent DEM tiles lie toward the sun and can physically cast shadows onto the target tile.
 */
internal data class SunQuadrant(
    val sunTileDx: Int,
    val sunTileDy: Int,
) {
    /** Tile column offsets `[leftColDx, rightColDx]` in Web Mercator order (+East). */
    val dxPair: Pair<Int, Int>
        get() = if (sunTileDx < 0) (-1 to 0) else (0 to 1)

    /** Tile row offsets `[topRowDy, bottomRowDy]` in Web Mercator order (+South). */
    val dyPair: Pair<Int, Int>
        get() = if (sunTileDy < 0) (-1 to 0) else (0 to 1)

    /** Pixel column index where the center target tile begins inside the `2*tileSize` grid. */
    fun outColStart(tileSize: Int): Int = if (sunTileDx < 0) tileSize else 0

    /** Pixel row index where the center target tile begins inside the `2*tileSize` grid. */
    fun outRowStart(tileSize: Int): Int = if (sunTileDy < 0) tileSize else 0
}

/**
 * Pure-Kotlin curved-Earth terrain cast-shadow solver using an O(N) shear-warped scanline horizon
 * sweep over Terrarium DEM elevation tiles.
 *
 * Key properties:
 * - Sun-quadrant 2×2 sweep (`256×256` instead of `384×384`) delivers mathematically identical
 *   shadows to a 3×3 neighborhood at 2.25× faster CPU speed and ~55% fewer cold tile downloads.
 * - Never misses thin ridges or steep peaks regardless of azimuth.
 * - Bilinear horizon interpolation eliminates diagonal stair-stepping artifacts.
 * - Tangent-plane Earth curvature + standard atmospheric refraction (k ≈ 0.13) accurately bounds
 *   grazing shadows all the way down to exact sunrise/sunset (`0.0°`).
 * - Pure math methods are 100% JVM unit-testable without Android or map-SDK dependencies.
 */
internal object TerrainShadowMath {
    const val TILE_SIZE = 128
    const val EARTH_EQUATORIAL_CIRCUMFERENCE_M = 40_075_016.68557849
    // Effective Earth radius accounting for standard terrestrial atmospheric refraction (k = 0.13)
    const val EFFECTIVE_EARTH_RADIUS_M = 6_371_000.0 / (1.0 - 0.13)
    // Allow shadows to lengthen continuously all the way to geometric sunrise/sunset (0°),
    // then hold maximum horizon length while fading out smoothly across 0° -> -1.5°.
    private const val MIN_SWEEP_ALTITUDE_DEG = 0.0
    private const val MAX_SIGNIFICANT_PEAK_M = 5_000.0
    private const val MIN_COARSE_ZOOM = 6

    /** Decodes a single Mapzen Terrarium RGB pixel into elevation in meters above sea level. */
    fun decodeTerrariumElevation(r: Int, g: Int, b: Int): Float {
        return (r * 256f + g.toFloat() + b / 256f) - 32768f
    }

    /** Returns the geographic latitude (degrees) at the vertical center of a Web Mercator tile. */
    fun tileCenterLatitudeDeg(z: Int, y: Int): Double {
        val n = (1 shl z).toDouble()
        val mercY = PI * (1.0 - 2.0 * (y + 0.5) / n)
        return Math.toDegrees(atan(sinh(mercY)))
    }

    /** Returns ground resolution (meters per pixel) for a [tileSize]-px tile at zoom [z], row [y]. */
    fun tileMetersPerPixel(z: Int, y: Int, tileSize: Int = TILE_SIZE): Double {
        val latRad = Math.toRadians(tileCenterLatitudeDeg(z, y))
        val tilesCount = (1 shl z).toDouble()
        return (EARTH_EQUATORIAL_CIRCUMFERENCE_M * cos(latRad)) / (tilesCount * tileSize)
    }

    /**
     * Selects the sharpest coarse zoom level `coarseZ < z` whose 1-tile upwind reach covers the
     * maximum curved-Earth shadow cast by a 5,000 m peak at [sunAltitudeDeg], or `null` when the
     * fine 2×2 sun-quadrant grid already covers the entire possible shadow length.
     */
    fun selectCoarseHorizonZoom(
        z: Int,
        y: Int,
        sunAltitudeDeg: Double,
        tileSize: Int = TILE_SIZE,
    ): Int? {
        if (z <= MIN_COARSE_ZOOM || sunAltitudeDeg <= ShadeMapLighting.SHADOW_CUTOFF_ALTITUDE_DEG) {
            return null
        }
        val fineTileWidthM = tileMetersPerPixel(z, y, tileSize) * tileSize
        val effectiveAltRad = Math.toRadians(sunAltitudeDeg.coerceAtLeast(MIN_SWEEP_ALTITUDE_DEG))
        val tanAlt = tan(effectiveAltRad)
        // Exact positive root of D²/(2*R_eff) + D*tan(alt) - H_max = 0
        val maxShadowMeters = EFFECTIVE_EARTH_RADIUS_M * (
            sqrt(tanAlt * tanAlt + (2.0 * MAX_SIGNIFICANT_PEAK_M) / EFFECTIVE_EARTH_RADIUS_M) - tanAlt
            )
        if (maxShadowMeters <= fineTileWidthM * 0.90) {
            return null
        }

        var coarseZ = (z - 2).coerceAtLeast(MIN_COARSE_ZOOM)
        while (coarseZ > MIN_COARSE_ZOOM) {
            val coarseTileWidthM = fineTileWidthM * (1 shl (z - coarseZ))
            if (coarseTileWidthM >= maxShadowMeters) break
            coarseZ--
        }
        return coarseZ
    }

    /** Builds a [CoarseHorizonSeed] aligning a fine `(fineZ, fineX, fineY)` 2×2 grid onto [field]. */
    fun buildCoarseHorizonSeed(
        fineZ: Int,
        fineX: Int,
        fineY: Int,
        coarseZ: Int,
        quadrant: SunQuadrant,
        field: CoarseHorizonField,
        tileSize: Int = TILE_SIZE,
    ): CoarseHorizonSeed {
        val zoomDiff = fineZ - coarseZ
        val scale = 1 shl zoomDiff
        val cx = fineX ushr zoomDiff
        val cy = fineY ushr zoomDiff
        val (dx0, _) = quadrant.dxPair
        val (dy0, _) = quadrant.dyPair
        val colOffsetFinePx = ((fineX + dx0 - (cx + dx0) * scale) * tileSize).toFloat()
        val rowOffsetFinePx = ((fineY + dy0 - (cy + dy0) * scale) * tileSize).toFloat()
        return CoarseHorizonSeed(
            field = field,
            colOffsetFinePx = colOffsetFinePx,
            rowOffsetFinePx = rowOffsetFinePx,
            invScale = 1f / scale.toFloat(),
        )
    }

    /**
     * Returns the upwind sun-facing quadrant `(sunTileDx, sunTileDy)` for [sunAzimuthDeg].
     * Shadows propagate along `(-sin(az), +cos(az))`, so only terrain in the opposite direction
     * `(+sin(az), -cos(az))` can occlude the center tile.
     */
    fun computeSunQuadrant(sunAzimuthDeg: Double): SunQuadrant {
        val azRad = Math.toRadians(sunAzimuthDeg)
        val rayDirX = -sin(azRad)
        val rayDirY = cos(azRad)
        val sunTileDx = if (rayDirX >= 0.0) -1 else 1
        val sunTileDy = if (rayDirY >= 0.0) -1 else 1
        return SunQuadrant(sunTileDx = sunTileDx, sunTileDy = sunTileDy)
    }

    /**
     * Computes a coordinate-invariant curved-Earth [CoarseHorizonField] across a
     * `[gridWidth]×[gridHeight]` elevation grid by tracking both winning occluder ray elevation
     * and ground distance `d` from that occluder (`H(D) = h_M - D*tan(alt) - D²/(2*R_eff)`).
     */
    fun computeHorizonField(
        elevations: FloatArray,
        gridWidth: Int,
        gridHeight: Int,
        metersPerPixel: Double,
        sunAzimuthDeg: Double,
        sunAltitudeDeg: Double,
        applyEarthCurvature: Boolean = true,
    ): CoarseHorizonField {
        require(elevations.size == gridWidth * gridHeight) {
            "Expected ${gridWidth * gridHeight} elevation samples, got ${elevations.size}"
        }
        val horizonH = FloatArray(elevations.size)
        val horizonDist = FloatArray(elevations.size)

        var maxElevation = Float.NEGATIVE_INFINITY
        var minElevation = Float.POSITIVE_INFINITY
        for (i in elevations.indices) {
            val h = elevations[i]
            if (h < minElevation) minElevation = h
            if (h > maxElevation) maxElevation = h
        }
        if (sunAltitudeDeg <= ShadeMapLighting.SHADOW_CUTOFF_ALTITUDE_DEG || maxElevation - minElevation < 0.5f) {
            System.arraycopy(elevations, 0, horizonH, 0, elevations.size)
            return CoarseHorizonField(gridWidth, gridHeight, horizonH, horizonDist, maxElevation)
        }

        val effectiveAltRad = Math.toRadians(sunAltitudeDeg.coerceAtLeast(MIN_SWEEP_ALTITUDE_DEG))
        val tanAlt = tan(effectiveAltRad)
        val azRad = Math.toRadians(sunAzimuthDeg)
        val rayDirX = -sin(azRad)
        val rayDirY = cos(azRad)
        val invEffEarthRadius = (1.0 / EFFECTIVE_EARTH_RADIUS_M).toFloat()

        var maxHorizonH = Float.NEGATIVE_INFINITY

        if (abs(rayDirX) >= abs(rayDirY)) {
            val stepX = if (rayDirX >= 0.0) 1 else -1
            val slopeY = (rayDirY / abs(rayDirX)).toFloat()
            val stepMeters = metersPerPixel * hypot(1.0, slopeY.toDouble())
            val stepMetersF = stepMeters.toFloat()
            val halfStepMetersF = stepMetersF * 0.5f
            val dzPerStep = (stepMeters * tanAlt).toFloat()
            val maxRowF = (gridHeight - 1).toFloat()

            var prevH = FloatArray(gridHeight) { -1e9f }
            var currH = FloatArray(gridHeight)
            var prevDist = FloatArray(gridHeight)
            var currDist = FloatArray(gridHeight)

            val startCol = if (stepX > 0) 0 else gridWidth - 1
            val endCol = if (stepX > 0) gridWidth - 1 else 0

            var col = startCol
            while (true) {
                val isFirst = (col == startCol)
                for (row in 0 until gridHeight) {
                    val idx = row * gridWidth + col
                    val terrainH = elevations[idx]
                    val rayHeight: Float
                    val rayDist: Float
                    if (isFirst) {
                        rayHeight = -1e9f
                        rayDist = 0f
                    } else {
                        val srcRow = row - slopeY
                        if (srcRow < 0f || srcRow > maxRowF) {
                            rayHeight = -1e9f
                            rayDist = 0f
                        } else {
                            val i0 = floor(srcRow).toInt()
                            val i1 = if (i0 + 1 < gridHeight) i0 + 1 else i0
                            val frac = srcRow - i0
                            val invFrac = 1f - frac
                            val incomingH = prevH[i0] * invFrac + prevH[i1] * frac
                            val incomingDist = prevDist[i0] * invFrac + prevDist[i1] * frac
                            val curvDrop = if (applyEarthCurvature) {
                                stepMetersF * (incomingDist + halfStepMetersF) * invEffEarthRadius
                            } else {
                                0f
                            }
                            rayHeight = incomingH - dzPerStep - curvDrop
                            rayDist = incomingDist + stepMetersF
                        }
                    }

                    val bestH: Float
                    val bestDist: Float
                    if (terrainH >= rayHeight) {
                        bestH = terrainH
                        bestDist = 0f
                    } else {
                        bestH = rayHeight
                        bestDist = rayDist
                    }
                    currH[row] = bestH
                    currDist[row] = bestDist
                    horizonH[idx] = bestH
                    horizonDist[idx] = bestDist
                    if (bestH > maxHorizonH) maxHorizonH = bestH
                }

                val tmpH = prevH; prevH = currH; currH = tmpH
                val tmpD = prevDist; prevDist = currDist; currDist = tmpD
                if (col == endCol) break
                col += stepX
            }
        } else {
            val stepY = if (rayDirY >= 0.0) 1 else -1
            val slopeX = (rayDirX / abs(rayDirY)).toFloat()
            val stepMeters = metersPerPixel * hypot(slopeX.toDouble(), 1.0)
            val stepMetersF = stepMeters.toFloat()
            val halfStepMetersF = stepMetersF * 0.5f
            val dzPerStep = (stepMeters * tanAlt).toFloat()
            val maxColF = (gridWidth - 1).toFloat()

            var prevH = FloatArray(gridWidth) { -1e9f }
            var currH = FloatArray(gridWidth)
            var prevDist = FloatArray(gridWidth)
            var currDist = FloatArray(gridWidth)

            val startRow = if (stepY > 0) 0 else gridHeight - 1
            val endRow = if (stepY > 0) gridHeight - 1 else 0

            var row = startRow
            while (true) {
                val isFirst = (row == startRow)
                val gridRowOffset = row * gridWidth
                for (col in 0 until gridWidth) {
                    val idx = gridRowOffset + col
                    val terrainH = elevations[idx]
                    val rayHeight: Float
                    val rayDist: Float
                    if (isFirst) {
                        rayHeight = -1e9f
                        rayDist = 0f
                    } else {
                        val srcCol = col - slopeX
                        if (srcCol < 0f || srcCol > maxColF) {
                            rayHeight = -1e9f
                            rayDist = 0f
                        } else {
                            val i0 = floor(srcCol).toInt()
                            val i1 = if (i0 + 1 < gridWidth) i0 + 1 else i0
                            val frac = srcCol - i0
                            val invFrac = 1f - frac
                            val incomingH = prevH[i0] * invFrac + prevH[i1] * frac
                            val incomingDist = prevDist[i0] * invFrac + prevDist[i1] * frac
                            val curvDrop = if (applyEarthCurvature) {
                                stepMetersF * (incomingDist + halfStepMetersF) * invEffEarthRadius
                            } else {
                                0f
                            }
                            rayHeight = incomingH - dzPerStep - curvDrop
                            rayDist = incomingDist + stepMetersF
                        }
                    }

                    val bestH: Float
                    val bestDist: Float
                    if (terrainH >= rayHeight) {
                        bestH = terrainH
                        bestDist = 0f
                    } else {
                        bestH = rayHeight
                        bestDist = rayDist
                    }
                    currH[col] = bestH
                    currDist[col] = bestDist
                    horizonH[idx] = bestH
                    horizonDist[idx] = bestDist
                    if (bestH > maxHorizonH) maxHorizonH = bestH
                }

                val tmpH = prevH; prevH = currH; currH = tmpH
                val tmpD = prevDist; prevDist = currDist; currDist = tmpD
                if (row == endRow) break
                row += stepY
            }
        }

        return CoarseHorizonField(gridWidth, gridHeight, horizonH, horizonDist, maxHorizonH)
    }

    /**
     * Convenience symmetric-padding entry point (`(tileSize + 2 * padding)²` elevation grid).
     */
    fun computeShadowMask(
        paddedElevations: FloatArray,
        tileSize: Int,
        padding: Int,
        metersPerPixel: Double,
        sunAzimuthDeg: Double,
        sunAltitudeDeg: Double,
        applyEarthCurvature: Boolean = true,
    ): FloatArray {
        val gridSize = tileSize + 2 * padding
        return computeShadowMask(
            elevations = paddedElevations,
            gridWidth = gridSize,
            gridHeight = gridSize,
            tileSize = tileSize,
            outColStart = padding,
            outRowStart = padding,
            metersPerPixel = metersPerPixel,
            sunAzimuthDeg = sunAzimuthDeg,
            sunAltitudeDeg = sunAltitudeDeg,
            applyEarthCurvature = applyEarthCurvature,
        )
    }

    /**
     * Computes a [tileSize]×[tileSize] normalized cast-shadow mask (`0f` = sunlit, `1f` = full
     * shadow) for the sub-window starting at ([outColStart], [outRowStart]) inside a
     * `[gridWidth]×[gridHeight]` elevation grid, optionally seeded along its outer upwind edges
     * from a [CoarseHorizonSeed] so distant peaks (> 1 tile upwind) cast unbroken shadows.
     *
     * Grid convention (standard Web Mercator):
     * - `col` increases East (`+x`)
     * - `row` increases South (`+y`)
     * - [sunAzimuthDeg] is clockwise from North (`0°=N, 90°=E, 180°=S, 270°=W`).
     */
    fun computeShadowMask(
        elevations: FloatArray,
        gridWidth: Int,
        gridHeight: Int,
        tileSize: Int,
        outColStart: Int,
        outRowStart: Int,
        metersPerPixel: Double,
        sunAzimuthDeg: Double,
        sunAltitudeDeg: Double,
        applyEarthCurvature: Boolean = true,
        coarseSeed: CoarseHorizonSeed? = null,
    ): FloatArray {
        val out = FloatArray(tileSize * tileSize)
        if (sunAltitudeDeg <= ShadeMapLighting.SHADOW_CUTOFF_ALTITUDE_DEG) {
            return out
        }

        require(elevations.size == gridWidth * gridHeight) {
            "Expected ${gridWidth * gridHeight} elevation samples, got ${elevations.size}"
        }

        // Fast-path flat terrain / open ocean tiles only when no distant coarse peak can shadow them
        var minH = Float.POSITIVE_INFINITY
        var maxH = Float.NEGATIVE_INFINITY
        for (i in elevations.indices) {
            val h = elevations[i]
            if (h < minH) minH = h
            if (h > maxH) maxH = h
        }
        if (maxH - minH < 0.5f && (coarseSeed == null || coarseSeed.field.maxHorizonHeight <= minH + 2f)) {
            return out
        }

        val effectiveAltRad = Math.toRadians(sunAltitudeDeg.coerceAtLeast(MIN_SWEEP_ALTITUDE_DEG))
        val tanAlt = tan(effectiveAltRad)

        // Unit vector pointing AWAY from the sun (shadow propagation direction in (col=+E, row=+S))
        val azRad = Math.toRadians(sunAzimuthDeg)
        val rayDirX = -sin(azRad)
        val rayDirY = cos(azRad)
        val invEffEarthRadius = (1.0 / EFFECTIVE_EARTH_RADIUS_M).toFloat()

        val outColEnd = outColStart + tileSize - 1
        val outRowEnd = outRowStart + tileSize - 1

        // SRTM/Terrarium 30m DEMs carry ~3-5m vertical micro-noise (canopy, buildings, quantization)
        // that causes blocky false self-shadowing on flat/urban ground around low sun altitudes.
        // Subtracting a small height bias eliminates patchwork while preserving real hill/mountain shadows.
        val noiseBias = (6.0 - (metersPerPixel - 50.0).coerceAtLeast(0.0) * 0.015)
            .coerceIn(2.0, 6.0)
            .toFloat()

        val seedSample = if (coarseSeed != null) FloatArray(2) else null

        if (abs(rayDirX) >= abs(rayDirY)) {
            // Primary sweep along columns
            val stepX = if (rayDirX >= 0.0) 1 else -1
            val slopeY = (rayDirY / abs(rayDirX)).toFloat()
            val stepMeters = metersPerPixel * hypot(1.0, slopeY.toDouble())
            val stepMetersF = stepMeters.toFloat()
            val halfStepMetersF = stepMetersF * 0.5f
            val dzPerStep = (stepMeters * tanAlt).toFloat()
            val softBand = (stepMeters * 0.22).coerceIn(5.0, 55.0).toFloat()
            val maxRowF = (gridHeight - 1).toFloat()

            var prevH = FloatArray(gridHeight) { -1e9f }
            var currH = FloatArray(gridHeight)
            var prevDist = FloatArray(gridHeight)
            var currDist = FloatArray(gridHeight)

            val startCol = if (stepX > 0) 0 else gridWidth - 1
            val endCol = if (stepX > 0) gridWidth - 1 else 0

            var col = startCol
            while (true) {
                val isFirst = (col == startCol)
                val inOutputCol = col in outColStart..outColEnd
                val outCol = col - outColStart

                for (row in 0 until gridHeight) {
                    val terrainH = elevations[row * gridWidth + col]
                    val rayHeight: Float
                    val rayDist: Float

                    if (isFirst) {
                        if (coarseSeed != null && seedSample != null) {
                            coarseSeed.sampleFinePixel(col.toFloat(), row.toFloat(), seedSample)
                            rayHeight = seedSample[0]
                            rayDist = seedSample[1]
                        } else {
                            rayHeight = -1e9f
                            rayDist = 0f
                        }
                    } else {
                        val srcRow = row - slopeY
                        if (srcRow < 0f || srcRow > maxRowF) {
                            if (coarseSeed != null && seedSample != null) {
                                coarseSeed.sampleFinePixel(col.toFloat(), row.toFloat(), seedSample)
                                rayHeight = seedSample[0]
                                rayDist = seedSample[1]
                            } else {
                                rayHeight = -1e9f
                                rayDist = 0f
                            }
                        } else {
                            val i0 = floor(srcRow).toInt()
                            val i1 = if (i0 + 1 < gridHeight) i0 + 1 else i0
                            val frac = srcRow - i0
                            val invFrac = 1f - frac
                            val incomingH = prevH[i0] * invFrac + prevH[i1] * frac
                            val incomingDist = prevDist[i0] * invFrac + prevDist[i1] * frac
                            val curvDrop = if (applyEarthCurvature) {
                                stepMetersF * (incomingDist + halfStepMetersF) * invEffEarthRadius
                            } else {
                                0f
                            }
                            rayHeight = incomingH - dzPerStep - curvDrop
                            rayDist = incomingDist + stepMetersF
                        }
                    }

                    if (inOutputCol && row in outRowStart..outRowEnd) {
                        val depth = rayHeight - terrainH - noiseBias
                        if (depth > 0f) {
                            val t = (depth / softBand).coerceIn(0f, 1f)
                            out[(row - outRowStart) * tileSize + outCol] = t * t * (3f - 2f * t)
                        }
                    }

                    if (terrainH >= rayHeight) {
                        currH[row] = terrainH
                        currDist[row] = 0f
                    } else {
                        currH[row] = rayHeight
                        currDist[row] = rayDist
                    }
                }

                val tmpH = prevH; prevH = currH; currH = tmpH
                val tmpD = prevDist; prevDist = currDist; currDist = tmpD

                if (col == endCol) break
                col += stepX
            }
        } else {
            // Primary sweep along rows
            val stepY = if (rayDirY >= 0.0) 1 else -1
            val slopeX = (rayDirX / abs(rayDirY)).toFloat()
            val stepMeters = metersPerPixel * hypot(slopeX.toDouble(), 1.0)
            val stepMetersF = stepMeters.toFloat()
            val halfStepMetersF = stepMetersF * 0.5f
            val dzPerStep = (stepMeters * tanAlt).toFloat()
            val softBand = (stepMeters * 0.22).coerceIn(5.0, 55.0).toFloat()
            val maxColF = (gridWidth - 1).toFloat()

            var prevH = FloatArray(gridWidth) { -1e9f }
            var currH = FloatArray(gridWidth)
            var prevDist = FloatArray(gridWidth)
            var currDist = FloatArray(gridWidth)

            val startRow = if (stepY > 0) 0 else gridHeight - 1
            val endRow = if (stepY > 0) gridHeight - 1 else 0

            var row = startRow
            while (true) {
                val isFirst = (row == startRow)
                val inOutputRow = row in outRowStart..outRowEnd
                val outRowOffset = (row - outRowStart) * tileSize
                val gridRowOffset = row * gridWidth

                for (col in 0 until gridWidth) {
                    val terrainH = elevations[gridRowOffset + col]
                    val rayHeight: Float
                    val rayDist: Float

                    if (isFirst) {
                        if (coarseSeed != null && seedSample != null) {
                            coarseSeed.sampleFinePixel(col.toFloat(), row.toFloat(), seedSample)
                            rayHeight = seedSample[0]
                            rayDist = seedSample[1]
                        } else {
                            rayHeight = -1e9f
                            rayDist = 0f
                        }
                    } else {
                        val srcCol = col - slopeX
                        if (srcCol < 0f || srcCol > maxColF) {
                            if (coarseSeed != null && seedSample != null) {
                                coarseSeed.sampleFinePixel(col.toFloat(), row.toFloat(), seedSample)
                                rayHeight = seedSample[0]
                                rayDist = seedSample[1]
                            } else {
                                rayHeight = -1e9f
                                rayDist = 0f
                            }
                        } else {
                            val i0 = floor(srcCol).toInt()
                            val i1 = if (i0 + 1 < gridWidth) i0 + 1 else i0
                            val frac = srcCol - i0
                            val invFrac = 1f - frac
                            val incomingH = prevH[i0] * invFrac + prevH[i1] * frac
                            val incomingDist = prevDist[i0] * invFrac + prevDist[i1] * frac
                            val curvDrop = if (applyEarthCurvature) {
                                stepMetersF * (incomingDist + halfStepMetersF) * invEffEarthRadius
                            } else {
                                0f
                            }
                            rayHeight = incomingH - dzPerStep - curvDrop
                            rayDist = incomingDist + stepMetersF
                        }
                    }

                    if (inOutputRow && col in outColStart..outColEnd) {
                        val depth = rayHeight - terrainH - noiseBias
                        if (depth > 0f) {
                            val t = (depth / softBand).coerceIn(0f, 1f)
                            out[outRowOffset + (col - outColStart)] = t * t * (3f - 2f * t)
                        }
                    }

                    if (terrainH >= rayHeight) {
                        currH[col] = terrainH
                        currDist[col] = 0f
                    } else {
                        currH[col] = rayHeight
                        currDist[col] = rayDist
                    }
                }

                val tmpH = prevH; prevH = currH; currH = tmpH
                val tmpD = prevDist; prevDist = currDist; currDist = tmpD

                if (row == endRow) break
                row += stepY
            }
        }

        return out
    }

    /** Encodes a normalized shadow mask into 32-bit premultiplied RGBA bytes. */
    fun encodeMaskToPremultipliedRgba(mask: FloatArray, shadowColorArgb: Int): ByteArray {
        val r = ((shadowColorArgb shr 16) and 0xFF).toFloat()
        val g = ((shadowColorArgb shr 8) and 0xFF).toFloat()
        val b = (shadowColorArgb and 0xFF).toFloat()

        val bytes = ByteArray(mask.size * 4)
        var offset = 0
        for (i in mask.indices) {
            val alpha = mask[i].coerceIn(0f, 1f)
            if (alpha > 0.004f) {
                bytes[offset] = (r * alpha + 0.5f).toInt().coerceIn(0, 255).toByte()
                bytes[offset + 1] = (g * alpha + 0.5f).toInt().coerceIn(0, 255).toByte()
                bytes[offset + 2] = (b * alpha + 0.5f).toInt().coerceIn(0, 255).toByte()
                bytes[offset + 3] = (255f * alpha + 0.5f).toInt().coerceIn(0, 255).toByte()
            }
            offset += 4
        }
        return bytes
    }
}

/**
 * Compact, crash-safe binary LRU disk cache for pre-decoded `tileSize × tileSize` elevation grids.
 *
 * Each elevation sample is quantized to 0.5 m (`Short`, range `-16,384 m .. +16,383.5 m`),
 * shrinking each 128×128 tile to 32 KB (~2,000 tiles in 64 MB) and loading in ~0.2 ms with zero
 * PNG decompression overhead. Completely map-SDK-agnostic and ready for future Cloudflare DEM URLs.
 */
internal class DemTileDiskCache(
    private val directory: File,
    private val tileSize: Int = TerrainShadowMath.TILE_SIZE,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
) {
    private val expectedByteCount = tileSize * tileSize * 2
    private val pruning = AtomicBoolean(false)
    @Volatile
    private var writesSincePrune = 0

    init {
        if (!directory.exists()) {
            directory.mkdirs()
        }
    }

    fun get(key: DemTileKey): FloatArray? {
        val file = tileFile(key)
        if (!file.isFile || file.length().toInt() != expectedByteCount) return null
        return try {
            val raw = file.readBytes()
            if (raw.size != expectedByteCount) return null
            // Refresh mtime lazily (once per hour) for low-overhead LRU ordering
            val now = System.currentTimeMillis()
            if (now - file.lastModified() > TOUCH_INTERVAL_MS) {
                file.setLastModified(now)
            }
            decodeHalfMeterShorts(raw, tileSize * tileSize)
        } catch (_: Throwable) {
            null
        }
    }

    fun put(key: DemTileKey, elevations: FloatArray) {
        if (elevations.size != tileSize * tileSize) return
        try {
            if (!directory.exists()) {
                directory.mkdirs()
            }
            val bytes = encodeHalfMeterShorts(elevations)
            val target = tileFile(key)
            val tmp = File(directory, "${target.name}.${System.nanoTime()}.tmp")
            FileOutputStream(tmp).use { it.write(bytes) }
            if (!tmp.renameTo(target)) {
                tmp.delete()
            }
            if (++writesSincePrune >= PRUNE_EVERY_N_WRITES) {
                writesSincePrune = 0
                pruneIfNeeded()
            }
        } catch (_: Throwable) {
            // Disk cache is strictly best-effort; never fail a shadow render on I/O error
        }
    }

    fun pruneIfNeeded() {
        if (!pruning.compareAndSet(false, true)) return
        try {
            val files = directory.listFiles { f -> f.isFile && f.name.endsWith(".dem") } ?: return
            var totalBytes = 0L
            for (f in files) totalBytes += f.length()
            if (totalBytes <= maxBytes) return

            val targetBytes = (maxBytes * 0.80).toLong()
            files.sortBy { it.lastModified() }
            for (f in files) {
                if (totalBytes <= targetBytes) break
                val len = f.length()
                if (f.delete()) {
                    totalBytes -= len
                }
            }
        } finally {
            pruning.set(false)
        }
    }

    fun clear() {
        directory.listFiles()?.forEach { it.delete() }
    }

    private fun tileFile(key: DemTileKey): File =
        File(directory, "z${key.z}_x${key.x}_y${key.y}.dem")

    companion object {
        const val DEFAULT_MAX_BYTES = 64L * 1024L * 1024L
        private const val TOUCH_INTERVAL_MS = 60L * 60L * 1000L
        private const val PRUNE_EVERY_N_WRITES = 32
        private const val QUANT_SCALE = 2f // 0.5 m vertical precision (-16,384 m .. +16,383.5 m)

        fun encodeHalfMeterShorts(elevations: FloatArray): ByteArray {
            val bytes = ByteArray(elevations.size * 2)
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            for (i in elevations.indices) {
                val q = (elevations[i] * QUANT_SCALE).roundToInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                buf.putShort(q.toShort())
            }
            return bytes
        }

        fun decodeHalfMeterShorts(bytes: ByteArray, count: Int): FloatArray {
            val out = FloatArray(count)
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val invScale = 1f / QUANT_SCALE
            for (i in 0 until count) {
                out[i] = buf.short * invScale
            }
            return out
        }
    }
}

/**
 * Pure-Kotlin, map-SDK-agnostic terrain shadow engine combining:
 * 1. In-memory LRU DEM cache (zero-allocation TimeMachine scrubbing)
 * 2. Compact 64 MB binary disk cache (0.2 ms revisits across app restarts)
 * 3. HTTP/2 multiplexed OkHttp fetcher (configurable URL builder for future Cloudflare migration)
 * 4. Sun-quadrant 2×2 curved-Earth shadow sweep
 */
internal class TerrainShadowEngine(
    private val diskCache: DemTileDiskCache? = null,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val tileUrlBuilder: (DemTileKey) -> String = DEFAULT_TERRARIUM_URL_BUILDER,
) {
    private val tileSize = TerrainShadowMath.TILE_SIZE

    // 128 cached 128×128 FloatArrays ≈ 8 MB RAM — keeps scrubbing & tab switches 100% instant
    private val demCache = object : LruCache<DemTileKey, FloatArray>(128) {}
    private val inFlight = ConcurrentHashMap<DemTileKey, CompletableDeferred<FloatArray?>>()

    // 8 cached 256×256 CoarseHorizonFields ≈ 4 MB RAM — shared across all visible fine tiles
    private val coarseHorizonCache = object : LruCache<CoarseHorizonKey, CoarseHorizonField>(8) {}
    private val inFlightCoarse = ConcurrentHashMap<CoarseHorizonKey, CompletableDeferred<CoarseHorizonField?>>()
    // 32 cached 128×128 terrain shadow masks ≈ 2 MB RAM — lets 3D building walls darken inside mountain shadows
    private val shadowMaskCache = object : LruCache<DemTileKey, FloatArray>(32) {}
    private val shadowVersionCounter = AtomicLong(0L)
    private val emptyTileBytes = ByteArray(tileSize * tileSize * 4)

    val terrainShadowVersion: Long
        get() = shadowVersionCounter.get()

    /**
     * Bilinearly samples terrain elevation (meters ASL, unexaggerated) from resident RAM DEM tiles
     * at the sharpest cached zoom level, or returns `null` if no covering tile is cached yet.
     */
    fun sampleCachedElevationMeters(lng: Double, lat: Double): Double? {
        val clampedLat = lat.coerceIn(-85.05112878, 85.05112878)
        val normX = ((lng + 180.0) / 360.0).let { it - floor(it) }
        val rad = Math.toRadians(clampedLat)
        val normY = ((1.0 - ln(tan(PI / 4.0 + rad / 2.0)) / PI) * 0.5).coerceIn(0.0, 0.9999999)

        for (z in 12 downTo 6) {
            val n = (1 shl z).toDouble()
            val tx = floor(normX * n).toInt().coerceIn(0, (1 shl z) - 1)
            val ty = floor(normY * n).toInt().coerceIn(0, (1 shl z) - 1)
            val tile = synchronized(demCache) { demCache.get(DemTileKey(z, tx, ty)) } ?: continue
            val fx = ((normX * n - tx) * tileSize - 0.5).coerceIn(0.0, (tileSize - 1).toDouble())
            val fy = ((normY * n - ty) * tileSize - 0.5).coerceIn(0.0, (tileSize - 1).toDouble())
            val x0 = floor(fx).toInt()
            val y0 = floor(fy).toInt()
            val x1 = (x0 + 1).coerceAtMost(tileSize - 1)
            val y1 = (y0 + 1).coerceAtMost(tileSize - 1)
            val wx = fx - x0
            val wy = fy - y0
            val h00 = tile[y0 * tileSize + x0].toDouble()
            val h10 = tile[y0 * tileSize + x1].toDouble()
            val h01 = tile[y1 * tileSize + x0].toDouble()
            val h11 = tile[y1 * tileSize + x1].toDouble()
            return (h00 * (1.0 - wx) + h10 * wx) * (1.0 - wy) +
                (h01 * (1.0 - wx) + h11 * wx) * wy
        }
        return null
    }

    /**
     * Bilinearly samples the latest mountain/terrain cast-shadow intensity (`0f` sunlit .. `1f` shaded)
     * from resident cached shadow masks at the sharpest available zoom level.
     */
    fun sampleCachedTerrainShadow(lng: Double, lat: Double): Float {
        val clampedLat = lat.coerceIn(-85.05112878, 85.05112878)
        val normX = ((lng + 180.0) / 360.0).let { it - floor(it) }
        val rad = Math.toRadians(clampedLat)
        val normY = ((1.0 - ln(tan(PI / 4.0 + rad / 2.0)) / PI) * 0.5).coerceIn(0.0, 0.9999999)

        for (z in 12 downTo 6) {
            val n = (1 shl z).toDouble()
            val tx = floor(normX * n).toInt().coerceIn(0, (1 shl z) - 1)
            val ty = floor(normY * n).toInt().coerceIn(0, (1 shl z) - 1)
            val mask = synchronized(shadowMaskCache) { shadowMaskCache.get(DemTileKey(z, tx, ty)) } ?: continue
            val fx = ((normX * n - tx) * tileSize - 0.5).coerceIn(0.0, (tileSize - 1).toDouble())
            val fy = ((normY * n - ty) * tileSize - 0.5).coerceIn(0.0, (tileSize - 1).toDouble())
            val x0 = floor(fx).toInt()
            val y0 = floor(fy).toInt()
            val x1 = (x0 + 1).coerceAtMost(tileSize - 1)
            val y1 = (y0 + 1).coerceAtMost(tileSize - 1)
            val wx = (fx - x0).toFloat()
            val wy = (fy - y0).toFloat()
            val s00 = mask[y0 * tileSize + x0].coerceIn(0f, 1f)
            val s10 = mask[y0 * tileSize + x1].coerceIn(0f, 1f)
            val s01 = mask[y1 * tileSize + x0].coerceIn(0f, 1f)
            val s11 = mask[y1 * tileSize + x1].coerceIn(0f, 1f)
            return (s00 * (1f - wx) + s10 * wx) * (1f - wy) +
                (s01 * (1f - wx) + s11 * wx) * wy
        }
        return 0f
    }

    /**
     * Returns true if all DEM tiles needed for `(z, x, y)` at `(sunAzimuthDeg, sunAltitudeDeg)`
     * (including the coarse-horizon quadrant when active) are already resident in RAM.
     */
    fun isQuadrantWarmInRam(
        z: Int,
        x: Int,
        y: Int,
        sunAzimuthDeg: Double,
        sunAltitudeDeg: Double = 45.0,
    ): Boolean {
        val quadrant = TerrainShadowMath.computeSunQuadrant(sunAzimuthDeg)
        if (!isSingleQuadrantWarmInRam(z, x, y, quadrant)) return false
        val coarseZ = TerrainShadowMath.selectCoarseHorizonZoom(z, y, sunAltitudeDeg, tileSize)
        if (coarseZ != null) {
            val zoomDiff = z - coarseZ
            if (!isSingleQuadrantWarmInRam(coarseZ, x ushr zoomDiff, y ushr zoomDiff, quadrant)) {
                return false
            }
        }
        return true
    }

    private fun isSingleQuadrantWarmInRam(
        z: Int,
        x: Int,
        y: Int,
        quadrant: SunQuadrant,
    ): Boolean {
        val maxTileIndex = (1 shl z) - 1
        val (dx0, dx1) = quadrant.dxPair
        val (dy0, dy1) = quadrant.dyPair
        synchronized(demCache) {
            for (dy in intArrayOf(dy0, dy1)) {
                val ny = (y + dy).coerceIn(0, maxTileIndex)
                for (dx in intArrayOf(dx0, dx1)) {
                    val nx = ((x + dx) % (maxTileIndex + 1) + (maxTileIndex + 1)) % (maxTileIndex + 1)
                    if (demCache.get(DemTileKey(z, nx, ny)) == null) return false
                }
            }
        }
        return true
    }

    /**
     * Renders a premultiplied RGBA shadow tile (`tileSize × tileSize × 4` bytes) for `(z, x, y)`
     * using the sun-facing 2×2 DEM tile quadrant (`256×256` sweep), seeded along its outer upwind
     * boundaries from a shared coarse-zoom horizon field whenever long grazing shadows can exceed
     * a single fine tile width.
     */
    suspend fun renderShadowRgba(
        z: Int,
        x: Int,
        y: Int,
        sunAzimuthDeg: Double,
        sunAltitudeDeg: Double,
        shadowColorArgb: Int,
    ): ByteArray {
        if (sunAltitudeDeg <= ShadeMapLighting.SHADOW_CUTOFF_ALTITUDE_DEG) {
            return emptyTileBytes
        }

        val quadrant = TerrainShadowMath.computeSunQuadrant(sunAzimuthDeg)
        val coarseZ = TerrainShadowMath.selectCoarseHorizonZoom(z, y, sunAltitudeDeg, tileSize)

        // Fetch the 4 fine tiles and (if needed) the shared coarse horizon field in parallel
        val (gridTiles, coarseField) = coroutineScope {
            val coarseJob = if (coarseZ != null) {
                val zoomDiff = z - coarseZ
                async {
                    loadCoarseHorizonField(
                        coarseZ = coarseZ,
                        cx = x ushr zoomDiff,
                        cy = y ushr zoomDiff,
                        quadrant = quadrant,
                        sunAzimuthDeg = sunAzimuthDeg,
                        sunAltitudeDeg = sunAltitudeDeg,
                    )
                }
            } else {
                null
            }
            val fineTilesJob = async { loadQuadrantDemTiles(z, x, y, quadrant) }
            Pair(fineTilesJob.await(), coarseJob?.await())
        }

        val (dx0, _) = quadrant.dxPair
        val (dy0, _) = quadrant.dyPair
        val centerGx = if (dx0 == 0) 0 else 1
        val centerGy = if (dy0 == 0) 0 else 1
        val centerTile = gridTiles[centerGy * 2 + centerGx] ?: return emptyTileBytes

        return withContext(Dispatchers.Default) {
            val gridSize = tileSize * 2
            val stitched = stitchQuadrantTiles(gridTiles, centerTile, centerGx, centerGy)
            val coarseSeed = if (coarseZ != null && coarseField != null) {
                TerrainShadowMath.buildCoarseHorizonSeed(
                    fineZ = z,
                    fineX = x,
                    fineY = y,
                    coarseZ = coarseZ,
                    quadrant = quadrant,
                    field = coarseField,
                    tileSize = tileSize,
                )
            } else {
                null
            }

            val metersPerPixel = TerrainShadowMath.tileMetersPerPixel(z, y, tileSize)
            val mask = TerrainShadowMath.computeShadowMask(
                elevations = stitched,
                gridWidth = gridSize,
                gridHeight = gridSize,
                tileSize = tileSize,
                outColStart = quadrant.outColStart(tileSize),
                outRowStart = quadrant.outRowStart(tileSize),
                metersPerPixel = metersPerPixel,
                sunAzimuthDeg = sunAzimuthDeg,
                sunAltitudeDeg = sunAltitudeDeg,
                applyEarthCurvature = true,
                coarseSeed = coarseSeed,
            )
            synchronized(shadowMaskCache) {
                shadowMaskCache.put(DemTileKey(z, x, y), mask)
            }
            shadowVersionCounter.incrementAndGet()
            TerrainShadowMath.encodeMaskToPremultipliedRgba(mask, shadowColorArgb)
        }
    }

    private suspend fun loadCoarseHorizonField(
        coarseZ: Int,
        cx: Int,
        cy: Int,
        quadrant: SunQuadrant,
        sunAzimuthDeg: Double,
        sunAltitudeDeg: Double,
    ): CoarseHorizonField? {
        val key = CoarseHorizonKey(
            z = coarseZ,
            x = cx,
            y = cy,
            azQuant = (sunAzimuthDeg * 50.0).roundToInt(),
            altQuant = (sunAltitudeDeg * 50.0).roundToInt(),
        )
        synchronized(coarseHorizonCache) {
            coarseHorizonCache.get(key)?.let { return it }
        }

        val existing = inFlightCoarse[key]
        if (existing != null) {
            return existing.await()
        }

        val deferred = CompletableDeferred<CoarseHorizonField?>()
        val raced = inFlightCoarse.putIfAbsent(key, deferred)
        if (raced != null) {
            return raced.await()
        }

        try {
            val gridTiles = loadQuadrantDemTiles(coarseZ, cx, cy, quadrant)
            val (dx0, _) = quadrant.dxPair
            val (dy0, _) = quadrant.dyPair
            val centerGx = if (dx0 == 0) 0 else 1
            val centerGy = if (dy0 == 0) 0 else 1
            val centerTile = gridTiles[centerGy * 2 + centerGx]
            val field = if (centerTile != null) {
                withContext(Dispatchers.Default) {
                    val gridSize = tileSize * 2
                    val stitched = stitchQuadrantTiles(gridTiles, centerTile, centerGx, centerGy)
                    val metersPerPixel = TerrainShadowMath.tileMetersPerPixel(coarseZ, cy, tileSize)
                    TerrainShadowMath.computeHorizonField(
                        elevations = stitched,
                        gridWidth = gridSize,
                        gridHeight = gridSize,
                        metersPerPixel = metersPerPixel,
                        sunAzimuthDeg = sunAzimuthDeg,
                        sunAltitudeDeg = sunAltitudeDeg,
                        applyEarthCurvature = true,
                    )
                }
            } else {
                null
            }
            if (field != null) {
                synchronized(coarseHorizonCache) {
                    coarseHorizonCache.put(key, field)
                }
            }
            deferred.complete(field)
            return field
        } catch (_: Throwable) {
            deferred.complete(null)
            return null
        } finally {
            inFlightCoarse.remove(key, deferred)
        }
    }

    private suspend fun loadQuadrantDemTiles(
        z: Int,
        x: Int,
        y: Int,
        quadrant: SunQuadrant,
    ): List<FloatArray?> = coroutineScope {
        val (dx0, dx1) = quadrant.dxPair
        val (dy0, dy1) = quadrant.dyPair
        val dxArr = intArrayOf(dx0, dx1)
        val dyArr = intArrayOf(dy0, dy1)
        val maxTileIndex = (1 shl z) - 1
        val jobs = ArrayList<kotlinx.coroutines.Deferred<FloatArray?>>(4)
        for (dy in dyArr) {
            val ny = (y + dy).coerceIn(0, maxTileIndex)
            for (dx in dxArr) {
                val nx = ((x + dx) % (maxTileIndex + 1) + (maxTileIndex + 1)) % (maxTileIndex + 1)
                jobs.add(async(Dispatchers.IO) { loadDemTile(DemTileKey(z, nx, ny)) })
            }
        }
        jobs.awaitAll()
    }

    private fun stitchQuadrantTiles(
        gridTiles: List<FloatArray?>,
        centerTile: FloatArray,
        centerGx: Int,
        centerGy: Int,
    ): FloatArray {
        val gridSize = tileSize * 2
        val stitched = FloatArray(gridSize * gridSize)
        for (gy in 0..1) {
            for (gx in 0..1) {
                val tile = gridTiles[gy * 2 + gx]
                val dstRowStart = gy * tileSize
                val dstColStart = gx * tileSize
                if (tile != null) {
                    for (row in 0 until tileSize) {
                        System.arraycopy(
                            tile,
                            row * tileSize,
                            stitched,
                            (dstRowStart + row) * gridSize + dstColStart,
                            tileSize,
                        )
                    }
                } else {
                    val fallbackRow = when {
                        gy < centerGy -> 0
                        gy > centerGy -> tileSize - 1
                        else -> -1
                    }
                    val fallbackCol = when {
                        gx < centerGx -> 0
                        gx > centerGx -> tileSize - 1
                        else -> -1
                    }
                    for (row in 0 until tileSize) {
                        val srcR = if (fallbackRow >= 0) fallbackRow else row
                        val dstOffset = (dstRowStart + row) * gridSize + dstColStart
                        for (col in 0 until tileSize) {
                            val srcC = if (fallbackCol >= 0) fallbackCol else col
                            stitched[dstOffset + col] = centerTile[srcR * tileSize + srcC]
                        }
                    }
                }
            }
        }
        return stitched
    }

    /** Loads (or returns from RAM/disk cache) a decoded `tileSize × tileSize` Terrarium DEM tile. */
    suspend fun loadDemTile(z: Int, x: Int, y: Int): FloatArray? = loadDemTile(DemTileKey(z, x, y))

    private suspend fun loadDemTile(key: DemTileKey): FloatArray? {
        synchronized(demCache) {
            demCache.get(key)?.let { return it }
        }

        val existing = inFlight[key]
        if (existing != null) {
            return existing.await()
        }

        val deferred = CompletableDeferred<FloatArray?>()
        val raced = inFlight.putIfAbsent(key, deferred)
        if (raced != null) {
            return raced.await()
        }

        try {
            val result = withContext(Dispatchers.IO) {
                diskCache?.get(key) ?: fetchAndDecodeTerrariumTile(key)?.also { decoded ->
                    diskCache?.put(key, decoded)
                }
            }
            if (result != null) {
                synchronized(demCache) {
                    demCache.put(key, result)
                }
            }
            deferred.complete(result)
            return result
        } catch (_: Throwable) {
            deferred.complete(null)
            return null
        } finally {
            inFlight.remove(key, deferred)
        }
    }

    private fun fetchAndDecodeTerrariumTile(key: DemTileKey): FloatArray? {
        val request = Request.Builder()
            .url(tileUrlBuilder(key))
            .header("User-Agent", "Helios-Android/1.0")
            .get()
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body
                val options = BitmapFactory.Options().apply {
                    inScaled = false
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val bitmap = body.byteStream().use { stream ->
                    BitmapFactory.decodeStream(stream, null, options)
                } ?: return null
                try {
                    downsampleTerrariumBitmap(bitmap, tileSize, preservePeaks = key.z <= 9)
                } finally {
                    bitmap.recycle()
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun downsampleTerrariumBitmap(
        bitmap: Bitmap,
        targetSize: Int,
        preservePeaks: Boolean = false,
    ): FloatArray {
        val srcW = bitmap.width
        val srcH = bitmap.height
        val pixels = IntArray(srcW * srcH)
        bitmap.getPixels(pixels, 0, srcW, 0, 0, srcW, srcH)

        val out = FloatArray(targetSize * targetSize)
        if (srcW == targetSize * 2 && srcH == targetSize * 2) {
            // Fast 2×2 downsample from standard 256×256 Terrarium PNG -> 128×128;
            // at coarse zooms (z <= 9), blend toward the local max to preserve sharp summit heights
            for (y in 0 until targetSize) {
                val sy0 = (y * 2) * srcW
                val sy1 = sy0 + srcW
                val dstRow = y * targetSize
                for (x in 0 until targetSize) {
                    val sx = x * 2
                    val h00 = decodePixel(pixels[sy0 + sx])
                    val h10 = decodePixel(pixels[sy0 + sx + 1])
                    val h01 = decodePixel(pixels[sy1 + sx])
                    val h11 = decodePixel(pixels[sy1 + sx + 1])
                    val avg = (h00 + h10 + h01 + h11) * 0.25f
                    out[dstRow + x] = if (preservePeaks) {
                        val peak = max(max(h00, h10), max(h01, h11))
                        avg * 0.25f + peak * 0.75f
                    } else {
                        avg
                    }
                }
            }
        } else {
            for (y in 0 until targetSize) {
                val sy = (y * srcH / targetSize).coerceIn(0, srcH - 1) * srcW
                val dstRow = y * targetSize
                for (x in 0 until targetSize) {
                    val sx = (x * srcW / targetSize).coerceIn(0, srcW - 1)
                    out[dstRow + x] = decodePixel(pixels[sy + sx])
                }
            }
        }
        return out
    }

    private fun decodePixel(argb: Int): Float {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return TerrainShadowMath.decodeTerrariumElevation(r, g, b)
    }

    companion object {
        val DEFAULT_TERRARIUM_URL_BUILDER: (DemTileKey) -> String = { key ->
            "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/${key.z}/${key.x}/${key.y}.png"
        }

        fun defaultHttpClient(): OkHttpClient {
            val dispatcher = Dispatcher().apply {
                maxRequests = 32
                maxRequestsPerHost = 16
            }
            return OkHttpClient.Builder()
                .dispatcher(dispatcher)
                .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }
    }
}

/**
 * Thin Mapbox adapter wrapping the map-SDK-agnostic [TerrainShadowEngine] into Mapbox's
 * [CanonicalTileID] / [Image] types. Keeps RAM + disk caches + HTTP/2 pool alive across screen
 * transitions so revisiting ShadeMap is instant.
 */
internal class TerrainShadowTileProvider(
    private val engine: TerrainShadowEngine,
) {
    private val tileSize = TerrainShadowMath.TILE_SIZE

    val terrainShadowVersion: Long
        get() = engine.terrainShadowVersion

    fun sampleCachedElevationMeters(lng: Double, lat: Double): Double? =
        engine.sampleCachedElevationMeters(lng, lat)

    fun sampleCachedTerrainShadow(lng: Double, lat: Double): Float =
        engine.sampleCachedTerrainShadow(lng, lat)

    suspend fun loadDemTile(z: Int, x: Int, y: Int): FloatArray? =
        engine.loadDemTile(z, x, y)

    fun isQuadrantWarmInRam(
        tileId: CanonicalTileID,
        sunAzimuthDeg: Double,
        sunAltitudeDeg: Double = 45.0,
    ): Boolean =
        engine.isQuadrantWarmInRam(tileId.z.toInt(), tileId.x, tileId.y, sunAzimuthDeg, sunAltitudeDeg)

    suspend fun renderShadowTile(
        tileId: CanonicalTileID,
        sunAzimuthDeg: Double,
        sunAltitudeDeg: Double,
        shadowColorArgb: Int,
    ): Image {
        val rgba = engine.renderShadowRgba(
            z = tileId.z.toInt(),
            x = tileId.x,
            y = tileId.y,
            sunAzimuthDeg = sunAzimuthDeg,
            sunAltitudeDeg = sunAltitudeDeg,
            shadowColorArgb = shadowColorArgb,
        )
        return bytesToMapboxImage(rgba, tileSize)
    }

    private fun bytesToMapboxImage(bytes: ByteArray, size: Int): Image {
        val dataRef = DataRef.allocateNative(bytes.size)
        dataRef.buffer.put(bytes)
        return Image(size, size, dataRef)
    }

    companion object {
        @Volatile
        private var sharedProvider: TerrainShadowTileProvider? = null

        fun getShared(cacheDir: File): TerrainShadowTileProvider {
            return sharedProvider ?: synchronized(this) {
                sharedProvider ?: TerrainShadowTileProvider(
                    TerrainShadowEngine(
                        diskCache = DemTileDiskCache(File(cacheDir, "helios_dem_v1")),
                    ),
                ).also { sharedProvider = it }
            }
        }
    }
}

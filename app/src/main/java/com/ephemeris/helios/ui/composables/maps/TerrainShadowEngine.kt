package com.ephemeris.helios.ui.composables.maps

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
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.tan

internal data class DemTileKey(val z: Int, val x: Int, val y: Int)

/**
 * Pure-Kotlin curved-Earth terrain cast-shadow solver using an O(N) shear-warped scanline horizon
 * sweep over AWS Mapzen Terrarium DEM elevation tiles.
 *
 * Key properties:
 * - Never misses thin ridges or steep peaks regardless of azimuth.
 * - Bilinear horizon interpolation eliminates diagonal stair-stepping artifacts.
 * - Tangent-plane Earth curvature + standard atmospheric refraction (k ≈ 0.13) prevents distant
 *   mountains from casting unrealistically long shadows near sunrise/sunset.
 * - Pure math methods are 100% JVM unit-testable without Android or OpenGL dependencies.
 */
internal object TerrainShadowMath {
    const val TILE_SIZE = 128
    const val EARTH_EQUATORIAL_CIRCUMFERENCE_M = 40_075_016.68557849
    // Effective Earth radius accounting for standard terrestrial atmospheric refraction (k = 0.13)
    const val EFFECTIVE_EARTH_RADIUS_M = 6_371_000.0 / (1.0 - 0.13)
    private const val MIN_SWEEP_ALTITUDE_DEG = 0.35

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
     * Computes a [tileSize]×[tileSize] normalized cast-shadow mask (`0f` = sunlit, `1f` = full
     * shadow) for the center tile of a padded `(tileSize + 2 * padding)²` elevation grid.
     *
     * Grid convention (standard Web Mercator):
     * - `col` increases East (`+x`)
     * - `row` increases South (`+y`)
     * - [sunAzimuthDeg] is clockwise from North (`0°=N, 90°=E, 180°=S, 270°=W`).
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
        val out = FloatArray(tileSize * tileSize)
        if (sunAltitudeDeg <= ShadeMapLighting.SHADOW_CUTOFF_ALTITUDE_DEG) {
            return out
        }

        val gridSize = tileSize + 2 * padding
        require(paddedElevations.size == gridSize * gridSize) {
            "Expected ${gridSize * gridSize} elevation samples, got ${paddedElevations.size}"
        }

        // Fast-path flat terrain / ocean tiles
        var minH = Float.POSITIVE_INFINITY
        var maxH = Float.NEGATIVE_INFINITY
        for (i in paddedElevations.indices) {
            val h = paddedElevations[i]
            if (h < minH) minH = h
            if (h > maxH) maxH = h
        }
        if (maxH - minH < 0.5f) {
            return out
        }

        val effectiveAltRad = Math.toRadians(sunAltitudeDeg.coerceAtLeast(MIN_SWEEP_ALTITUDE_DEG))
        val tanAlt = tan(effectiveAltRad)

        // Unit vector pointing AWAY from the sun (shadow propagation direction in (col=+E, row=+S))
        val azRad = Math.toRadians(sunAzimuthDeg)
        val rayDirX = -sin(azRad)
        val rayDirY = cos(azRad)

        // Tangent-plane Earth curvature + refraction correction centered on the target tile
        val curved = if (applyEarthCurvature) {
            val centerCoord = padding + (tileSize - 1) * 0.5
            val inv2R = (metersPerPixel * metersPerPixel) / (2.0 * EFFECTIVE_EARTH_RADIUS_M)
            FloatArray(paddedElevations.size).also { dst ->
                for (row in 0 until gridSize) {
                    val dy = row - centerCoord
                    val dy2 = dy * dy
                    val rowOffset = row * gridSize
                    for (col in 0 until gridSize) {
                        val dx = col - centerCoord
                        val drop = ((dx * dx + dy2) * inv2R).toFloat()
                        dst[rowOffset + col] = paddedElevations[rowOffset + col] - drop
                    }
                }
            }
        } else {
            paddedElevations
        }

        val outStart = padding
        val outEnd = padding + tileSize - 1

        // SRTM/Terrarium 30m DEMs carry ~3-5m vertical micro-noise (canopy, buildings, quantization)
        // that causes blocky false self-shadowing on flat/urban ground around ~2°-4° sun altitude.
        // Subtracting a small height bias eliminates patchwork while preserving real hill/mountain shadows.
        val noiseBias = (6.0 - (metersPerPixel - 50.0).coerceAtLeast(0.0) * 0.015)
            .coerceIn(2.0, 6.0)
            .toFloat()

        if (abs(rayDirX) >= abs(rayDirY)) {
            // Primary sweep along columns
            val stepX = if (rayDirX >= 0.0) 1 else -1
            val slopeY = (rayDirY / abs(rayDirX)).toFloat()
            val stepMeters = metersPerPixel * hypot(1.0, slopeY.toDouble())
            val dzPerStep = (stepMeters * tanAlt).toFloat()
            val softBand = (stepMeters * 0.22).coerceIn(5.0, 55.0).toFloat()

            var prevHorizon = FloatArray(gridSize) { -1e9f }
            var currHorizon = FloatArray(gridSize)

            val startCol = if (stepX > 0) 0 else gridSize - 1
            val endCol = if (stepX > 0) gridSize - 1 else 0

            var col = startCol
            while (true) {
                val isFirst = (col == startCol)
                val inOutputCol = col in outStart..outEnd
                val outCol = col - outStart

                for (row in 0 until gridSize) {
                    val terrainH = curved[row * gridSize + col]
                    val rayHeight = if (isFirst) {
                        -1e9f
                    } else {
                        val srcRow = row - slopeY
                        val incoming = sampleLinear(prevHorizon, srcRow, gridSize)
                        incoming - dzPerStep
                    }

                    if (inOutputCol && row in outStart..outEnd) {
                        val depth = rayHeight - terrainH - noiseBias
                        if (depth > 0f) {
                            val t = (depth / softBand).coerceIn(0f, 1f)
                            out[(row - outStart) * tileSize + outCol] = t * t * (3f - 2f * t)
                        }
                    }

                    currHorizon[row] = max(terrainH, rayHeight)
                }

                val tmp = prevHorizon
                prevHorizon = currHorizon
                currHorizon = tmp

                if (col == endCol) break
                col += stepX
            }
        } else {
            // Primary sweep along rows
            val stepY = if (rayDirY >= 0.0) 1 else -1
            val slopeX = (rayDirX / abs(rayDirY)).toFloat()
            val stepMeters = metersPerPixel * hypot(slopeX.toDouble(), 1.0)
            val dzPerStep = (stepMeters * tanAlt).toFloat()
            val softBand = (stepMeters * 0.22).coerceIn(5.0, 55.0).toFloat()

            var prevHorizon = FloatArray(gridSize) { -1e9f }
            var currHorizon = FloatArray(gridSize)

            val startRow = if (stepY > 0) 0 else gridSize - 1
            val endRow = if (stepY > 0) gridSize - 1 else 0

            var row = startRow
            while (true) {
                val isFirst = (row == startRow)
                val inOutputRow = row in outStart..outEnd
                val outRowOffset = (row - outStart) * tileSize
                val gridRowOffset = row * gridSize

                for (col in 0 until gridSize) {
                    val terrainH = curved[gridRowOffset + col]
                    val rayHeight = if (isFirst) {
                        -1e9f
                    } else {
                        val srcCol = col - slopeX
                        val incoming = sampleLinear(prevHorizon, srcCol, gridSize)
                        incoming - dzPerStep
                    }

                    if (inOutputRow && col in outStart..outEnd) {
                        val depth = rayHeight - terrainH - noiseBias
                        if (depth > 0f) {
                            val t = (depth / softBand).coerceIn(0f, 1f)
                            out[outRowOffset + (col - outStart)] = t * t * (3f - 2f * t)
                        }
                    }

                    currHorizon[col] = max(terrainH, rayHeight)
                }

                val tmp = prevHorizon
                prevHorizon = currHorizon
                currHorizon = tmp

                if (row == endRow) break
                row += stepY
            }
        }

        return out
    }

    /** Encodes a normalized shadow mask into 32-bit premultiplied RGBA bytes for Mapbox [Image]. */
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

    private fun sampleLinear(arr: FloatArray, index: Float, size: Int): Float {
        if (index < 0f || index > size - 1) return -1e9f
        val i0 = floor(index).toInt()
        val i1 = (i0 + 1).coerceAtMost(size - 1)
        val frac = index - i0
        return arr[i0] * (1f - frac) + arr[i1] * frac
    }
}

/**
 * Fetches, caches, and renders AWS Mapzen Terrarium DEM elevation tiles into Mapbox custom raster
 * shadow tiles. Safe for concurrent calls across multiple visible tiles.
 */
internal class TerrainShadowTileProvider {
    private val tileSize = TerrainShadowMath.TILE_SIZE

    // 96 cached 128×128 FloatArrays ≈ 6 MB RAM — makes TimeMachine scrubbing 100% network-free
    private val demCache = object : LruCache<DemTileKey, FloatArray>(96) {}
    private val inFlight = ConcurrentHashMap<DemTileKey, CompletableDeferred<FloatArray?>>()

    private val emptyTileBytes = ByteArray(tileSize * tileSize * 4)

    fun createTransparentTileImage(): Image = bytesToMapboxImage(emptyTileBytes, tileSize)

    suspend fun renderShadowTile(
        tileId: CanonicalTileID,
        sunAzimuthDeg: Double,
        sunAltitudeDeg: Double,
        shadowColorArgb: Int,
    ): Image {
        if (sunAltitudeDeg <= ShadeMapLighting.SHADOW_CUTOFF_ALTITUDE_DEG) {
            return createTransparentTileImage()
        }

        val z = tileId.z.toInt()
        val x = tileId.x
        val y = tileId.y
        val maxTileIndex = (1 shl z) - 1

        // Fetch 3×3 neighborhood in parallel (deduplicated across adjacent shadow tiles)
        val gridTiles: List<FloatArray?> = coroutineScope {
            val jobs = ArrayList<kotlinx.coroutines.Deferred<FloatArray?>>(9)
            for (dy in -1..1) {
                val ny = (y + dy).coerceIn(0, maxTileIndex)
                for (dx in -1..1) {
                    val nx = ((x + dx) % (maxTileIndex + 1) + (maxTileIndex + 1)) % (maxTileIndex + 1)
                    jobs.add(async(Dispatchers.IO) { loadDemTile(DemTileKey(z, nx, ny)) })
                }
            }
            jobs.awaitAll()
        }

        // If the center tile failed to load (e.g. offline), return transparent instead of erroring
        val centerTile = gridTiles[4] ?: return createTransparentTileImage()

        return withContext(Dispatchers.Default) {
            val gridSize = tileSize * 3
            val padded = FloatArray(gridSize * gridSize)

            for (gy in 0..2) {
                for (gx in 0..2) {
                    val tile = gridTiles[gy * 3 + gx]
                    val dstRowStart = gy * tileSize
                    val dstColStart = gx * tileSize
                    if (tile != null) {
                        for (row in 0 until tileSize) {
                            System.arraycopy(
                                tile,
                                row * tileSize,
                                padded,
                                (dstRowStart + row) * gridSize + dstColStart,
                                tileSize,
                            )
                        }
                    } else {
                        // Gracefully pad missing neighbors with clamped center-edge heights
                        val fallbackRow = when (gy) {
                            0 -> 0
                            2 -> tileSize - 1
                            else -> -1
                        }
                        val fallbackCol = when (gx) {
                            0 -> 0
                            2 -> tileSize - 1
                            else -> -1
                        }
                        for (row in 0 until tileSize) {
                            val srcR = if (fallbackRow >= 0) fallbackRow else row
                            val dstOffset = (dstRowStart + row) * gridSize + dstColStart
                            for (col in 0 until tileSize) {
                                val srcC = if (fallbackCol >= 0) fallbackCol else col
                                padded[dstOffset + col] = centerTile[srcR * tileSize + srcC]
                            }
                        }
                    }
                }
            }

            val metersPerPixel = TerrainShadowMath.tileMetersPerPixel(z, y, tileSize)
            val mask = TerrainShadowMath.computeShadowMask(
                paddedElevations = padded,
                tileSize = tileSize,
                padding = tileSize,
                metersPerPixel = metersPerPixel,
                sunAzimuthDeg = sunAzimuthDeg,
                sunAltitudeDeg = sunAltitudeDeg,
                applyEarthCurvature = true,
            )
            val rgba = TerrainShadowMath.encodeMaskToPremultipliedRgba(mask, shadowColorArgb)
            bytesToMapboxImage(rgba, tileSize)
        }
    }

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
                fetchAndDecodeTerrariumTile(key)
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
        val url = URL("https://s3.amazonaws.com/elevation-tiles-prod/terrarium/${key.z}/${key.x}/${key.y}.png")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 6_000
            readTimeout = 8_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Helios-Android/1.0")
        }
        return try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                null
            } else {
                val options = BitmapFactory.Options().apply {
                    inScaled = false
                    inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
                }
                val bitmap = connection.inputStream.use { stream ->
                    BitmapFactory.decodeStream(stream, null, options)
                } ?: return null
                try {
                    downsampleTerrariumBitmap(bitmap, tileSize)
                } finally {
                    bitmap.recycle()
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun downsampleTerrariumBitmap(
        bitmap: android.graphics.Bitmap,
        targetSize: Int,
    ): FloatArray {
        val srcW = bitmap.width
        val srcH = bitmap.height
        val pixels = IntArray(srcW * srcH)
        bitmap.getPixels(pixels, 0, srcW, 0, 0, srcW, srcH)

        val out = FloatArray(targetSize * targetSize)
        if (srcW == targetSize * 2 && srcH == targetSize * 2) {
            // Fast 2×2 average downsample from standard 256×256 Terrarium PNG -> 128×128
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
                    out[dstRow + x] = (h00 + h10 + h01 + h11) * 0.25f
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

    private fun bytesToMapboxImage(bytes: ByteArray, size: Int): Image {
        val dataRef = DataRef.allocateNative(bytes.size)
        dataRef.buffer.put(bytes)
        return Image(size, size, dataRef)
    }

    fun clear() {
        synchronized(demCache) {
            demCache.evictAll()
        }
    }
}

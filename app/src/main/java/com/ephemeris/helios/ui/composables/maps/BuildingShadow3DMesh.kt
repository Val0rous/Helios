package com.ephemeris.helios.ui.composables.maps

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt

/**
 * Map-SDK-agnostic elevation sampler returning rendered terrain elevation in meters
 * (already multiplied by terrain exaggeration), or `null` if elevation is unavailable.
 *
 * - On Mapbox SDK v11: delegates to `ElevationData.getElevation` with fallback to the RAM DEM cache.
 * - On future self-hosted MapLibre + Cloudflare R2: delegates to the R2 DEM cache or MapLibre terrain API.
 */
internal fun interface TerrainElevationSampler {
    fun sampleElevationMeters(lng: Double, lat: Double): Double?
}

/**
 * Interleaved 3D building triangle mesh in local metric Web Mercator tangent coordinates
 * (`+X` East, `+Y` North, `+Z` Up relative to `[originLng, originLat, originZ]`).
 *
 * Vertex layout (`STRIDE_FLOATS = 8`, `32` bytes per vertex):
 * `[x, y, z, nx, ny, nz, ao, isRoof]`
 *
 * Pure Kotlin / zero map-SDK or Android GL imports — 100% portable to future MapLibre + R2.
 */
internal class BuildingMesh3D(
    val originLng: Double,
    val originLat: Double,
    val originZ: Double,
    val vertices: FloatArray,
    val vertexCount: Int,
    val minX: Float,
    val maxX: Float,
    val minY: Float,
    val maxY: Float,
    val minZ: Float,
    val maxZ: Float,
    val buildingCount: Int,
    val resolvedElevationRatio: Float,
) {
    val isEmpty: Boolean
        get() = vertexCount == 0

    companion object {
        const val STRIDE_FLOATS = 8
        const val STRIDE_BYTES = STRIDE_FLOATS * 4

        val EMPTY = BuildingMesh3D(
            originLng = 0.0,
            originLat = 0.0,
            originZ = 0.0,
            vertices = FloatArray(0),
            vertexCount = 0,
            minX = 0f,
            maxX = 0f,
            minY = 0f,
            maxY = 0f,
            minZ = 0f,
            maxZ = 0f,
            buildingCount = 0,
            resolvedElevationRatio = 1f,
        )
    }
}

internal class SunLightProjection(
    val lightVP: FloatArray,
    val texelSizeMeters: Float,
)

/**
 * Pure-Kotlin 2D Ear-Clipping polygon triangulator supporting arbitrary concave footprints
 * (L-shaped, U-shaped, T-shaped buildings) as well as courtyard holes.
 */
internal object PolygonTriangulator2D {
    private const val EPS = 1e-7

    fun signedArea(xs: DoubleArray, ys: DoubleArray): Double {
        val n = xs.size
        if (n < 3) return 0.0
        var sum = 0.0
        for (i in 0 until n) {
            val j = (i + 1) % n
            sum += xs[i] * ys[j] - xs[j] * ys[i]
        }
        return sum * 0.5
    }

    /**
     * Removes consecutive duplicate / near-zero-length points and ensures the requested winding
     * (`wantCcw = true` for outer rings, `false` for holes).
     */
    fun cleanRing(
        xs: DoubleArray,
        ys: DoubleArray,
        wantCcw: Boolean,
    ): Pair<DoubleArray, DoubleArray> {
        val n = xs.size
        if (n < 3) return DoubleArray(0) to DoubleArray(0)
        val outX = ArrayList<Double>(n)
        val outY = ArrayList<Double>(n)
        for (i in 0 until n) {
            val x = xs[i]
            val y = ys[i]
            if (outX.isNotEmpty()) {
                val dx = x - outX.last()
                val dy = y - outY.last()
                if (dx * dx + dy * dy < 1e-6) continue
            }
            outX.add(x)
            outY.add(y)
        }
        while (outX.size > 1) {
            val dx = outX.first() - outX.last()
            val dy = outY.first() - outY.last()
            if (dx * dx + dy * dy < 1e-6) {
                outX.removeAt(outX.lastIndex)
                outY.removeAt(outY.lastIndex)
            } else {
                break
            }
        }
        if (outX.size < 3) return DoubleArray(0) to DoubleArray(0)

        var rx = DoubleArray(outX.size) { outX[it] }
        var ry = DoubleArray(outY.size) { outY[it] }
        val area = signedArea(rx, ry)
        if (abs(area) < 1e-5) return DoubleArray(0) to DoubleArray(0)

        val isCcw = area > 0.0
        if (isCcw != wantCcw) {
            rx = DoubleArray(rx.size) { rx[rx.lastIndex - it] }
            ry = DoubleArray(ry.size) { ry[ry.lastIndex - it] }
        }
        return rx to ry
    }

    /**
     * Triangulates a CCW outer ring (optionally with CW holes) into flat `[x0, y0, x1, y1, x2, y2, ...]`
     * CCW triangle vertex coordinates.
     */
    fun triangulate(
        outerX: DoubleArray,
        outerY: DoubleArray,
        holesX: List<DoubleArray> = emptyList(),
        holesY: List<DoubleArray> = emptyList(),
    ): DoubleArray {
        val (mergedX, mergedY) = if (holesX.isEmpty()) {
            outerX to outerY
        } else {
            bridgeHoles(outerX, outerY, holesX, holesY)
        }
        val n = mergedX.size
        if (n < 3) return DoubleArray(0)
        if (n == 3) {
            return doubleArrayOf(
                mergedX[0], mergedY[0],
                mergedX[1], mergedY[1],
                mergedX[2], mergedY[2],
            )
        }

        val indices = IntArray(n) { it }
        var remaining = n
        val tris = DoubleArray((n - 2) * 6)
        var outPos = 0

        var guard = 0
        val maxIterations = n * n + 16
        var idx = 0
        while (remaining > 3 && guard < maxIterations) {
            guard++
            var earFound = false
            for (step in 0 until remaining) {
                val cur = (idx + step) % remaining
                val prev = (cur + remaining - 1) % remaining
                val next = (cur + 1) % remaining

                val ia = indices[prev]
                val ib = indices[cur]
                val ic = indices[next]

                val ax = mergedX[ia]
                val ay = mergedY[ia]
                val bx = mergedX[ib]
                val by = mergedY[ib]
                val cx = mergedX[ic]
                val cy = mergedY[ic]

                val cross = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)
                if (cross <= EPS) continue

                var containsOther = false
                for (k in 0 until remaining) {
                    val ik = indices[k]
                    if (ik == ia || ik == ib || ik == ic) continue
                    val px = mergedX[ik]
                    val py = mergedY[ik]
                    // Allow coincident bridge vertices
                    if ((abs(px - ax) < EPS && abs(py - ay) < EPS) ||
                        (abs(px - bx) < EPS && abs(py - by) < EPS) ||
                        (abs(px - cx) < EPS && abs(py - cy) < EPS)
                    ) {
                        continue
                    }
                    if (pointInTriangle(px, py, ax, ay, bx, by, cx, cy)) {
                        containsOther = true
                        break
                    }
                }
                if (containsOther) continue

                tris[outPos++] = ax
                tris[outPos++] = ay
                tris[outPos++] = bx
                tris[outPos++] = by
                tris[outPos++] = cx
                tris[outPos++] = cy

                // Remove vertex `cur`
                for (m in cur until remaining - 1) {
                    indices[m] = indices[m + 1]
                }
                remaining--
                idx = cur % remaining
                earFound = true
                break
            }

            if (!earFound) {
                // Degenerate/collinear fallback: clip the smallest-angle positive-area vertex
                var bestCur = -1
                var bestCross = -Double.MAX_VALUE
                for (cur in 0 until remaining) {
                    val prev = (cur + remaining - 1) % remaining
                    val next = (cur + 1) % remaining
                    val ia = indices[prev]
                    val ib = indices[cur]
                    val ic = indices[next]
                    val c = (mergedX[ib] - mergedX[ia]) * (mergedY[ic] - mergedY[ia]) -
                        (mergedY[ib] - mergedY[ia]) * (mergedX[ic] - mergedX[ia])
                    if (c > bestCross) {
                        bestCross = c
                        bestCur = cur
                    }
                }
                if (bestCur < 0) break
                val prev = (bestCur + remaining - 1) % remaining
                val next = (bestCur + 1) % remaining
                val ia = indices[prev]
                val ib = indices[bestCur]
                val ic = indices[next]
                if (bestCross > EPS) {
                    tris[outPos++] = mergedX[ia]
                    tris[outPos++] = mergedY[ia]
                    tris[outPos++] = mergedX[ib]
                    tris[outPos++] = mergedY[ib]
                    tris[outPos++] = mergedX[ic]
                    tris[outPos++] = mergedY[ic]
                }
                for (m in bestCur until remaining - 1) {
                    indices[m] = indices[m + 1]
                }
                remaining--
                idx = bestCur % remaining
            }
        }

        if (remaining == 3) {
            val ia = indices[0]
            val ib = indices[1]
            val ic = indices[2]
            val cross = (mergedX[ib] - mergedX[ia]) * (mergedY[ic] - mergedY[ia]) -
                (mergedY[ib] - mergedY[ia]) * (mergedX[ic] - mergedX[ia])
            if (cross > EPS) {
                tris[outPos++] = mergedX[ia]
                tris[outPos++] = mergedY[ia]
                tris[outPos++] = mergedX[ib]
                tris[outPos++] = mergedY[ib]
                tris[outPos++] = mergedX[ic]
                tris[outPos++] = mergedY[ic]
            }
        }

        return if (outPos == tris.size) tris else tris.copyOf(outPos)
    }

    private fun bridgeHoles(
        outerX: DoubleArray,
        outerY: DoubleArray,
        holesX: List<DoubleArray>,
        holesY: List<DoubleArray>,
    ): Pair<DoubleArray, DoubleArray> {
        // Order holes by rightmost vertex descending so each bridge connects cleanly to the merged outer ring
        val order = holesX.indices
            .map { idx ->
                var maxX = -Double.MAX_VALUE
                var maxIdx = 0
                val hx = holesX[idx]
                for (i in hx.indices) {
                    if (hx[i] > maxX) {
                        maxX = hx[i]
                        maxIdx = i
                    }
                }
                Triple(idx, maxIdx, maxX)
            }
            .sortedByDescending { it.third }

        val polyX = ArrayList<Double>(outerX.size + holesX.sumOf { it.size + 2 })
        val polyY = ArrayList<Double>(outerY.size + holesY.sumOf { it.size + 2 })
        for (i in outerX.indices) {
            polyX.add(outerX[i])
            polyY.add(outerY[i])
        }

        for ((holeListIdx, holeRightIdx, _) in order) {
            val hx = holesX[holeListIdx]
            val hy = holesY[holeListIdx]
            if (hx.size < 3) continue
            val mx = hx[holeRightIdx]
            val my = hy[holeRightIdx]

            // Find the nearest visible outer vertex to the right of (mx, my), falling back to nearest overall
            var bestOuterIdx = -1
            var bestDistSq = Double.MAX_VALUE
            for (i in polyX.indices) {
                val ox = polyX[i]
                val oy = polyY[i]
                if (ox >= mx - EPS) {
                    val dSq = (ox - mx) * (ox - mx) + (oy - my) * (oy - my)
                    if (dSq < bestDistSq) {
                        bestDistSq = dSq
                        bestOuterIdx = i
                    }
                }
            }
            if (bestOuterIdx < 0) {
                for (i in polyX.indices) {
                    val ox = polyX[i]
                    val oy = polyY[i]
                    val dSq = (ox - mx) * (ox - mx) + (oy - my) * (oy - my)
                    if (dSq < bestDistSq) {
                        bestDistSq = dSq
                        bestOuterIdx = i
                    }
                }
            }
            if (bestOuterIdx < 0) continue

            // Splice hole into outer polygon at bestOuterIdx
            val insertAt = bestOuterIdx + 1
            val splicedX = ArrayList<Double>(hx.size + 2)
            val splicedY = ArrayList<Double>(hy.size + 2)
            for (k in hx.indices) {
                val j = (holeRightIdx + k) % hx.size
                splicedX.add(hx[j])
                splicedY.add(hy[j])
            }
            splicedX.add(mx)
            splicedY.add(my)
            splicedX.add(polyX[bestOuterIdx])
            splicedY.add(polyY[bestOuterIdx])
            polyX.addAll(insertAt, splicedX)
            polyY.addAll(insertAt, splicedY)
        }

        return DoubleArray(polyX.size) { polyX[it] } to DoubleArray(polyY.size) { polyY[it] }
    }

    private fun pointInTriangle(
        px: Double,
        py: Double,
        ax: Double,
        ay: Double,
        bx: Double,
        by: Double,
        cx: Double,
        cy: Double,
    ): Boolean {
        val c1 = (bx - ax) * (py - ay) - (by - ay) * (px - ax)
        val c2 = (cx - bx) * (py - by) - (cy - by) * (px - bx)
        val c3 = (ax - cx) * (py - cy) - (ay - cy) * (px - cx)
        return c1 >= -EPS && c2 >= -EPS && c3 >= -EPS
    }
}

/**
 * Pure-Kotlin 3D building mesh builder transforming geographic [BuildingFootprint]s into a single
 * GPU-ready vertex buffer in exact Web Mercator tangent metric coordinates (zero latitude drift).
 */
internal object BuildingMeshBuilder {
    private const val FOUNDATION_SKIRT_METERS = 3.5

    fun build(
        buildings: List<BuildingFootprint>,
        originLng: Double,
        originLat: Double,
        elevationSampler: TerrainElevationSampler,
    ): BuildingMesh3D {
        if (buildings.isEmpty()) return BuildingMesh3D.EMPTY

        val originMercX = lngToNormMercatorX(originLng)
        val originMercY = latToNormMercatorY(originLat)
        val metersPerMercator = TerrainShadowMath.EARTH_EQUATORIAL_CIRCUMFERENCE_M *
            cos(Math.toRadians(originLat)).coerceAtLeast(0.01)

        // First pass: sample ground elevations for each building so we can pick a local originZ
        // (keeps 32-bit float vertex Z small even at 3,000m alpine villages)
        val centerGroundZs = DoubleArray(buildings.size)
        val minGroundZs = DoubleArray(buildings.size)
        val maxGroundZs = DoubleArray(buildings.size)
        var resolvedCount = 0
        var sumOriginZ = 0.0

        for (bIdx in buildings.indices) {
            val b = buildings[bIdx]
            val cLng = (b.minLng + b.maxLng) * 0.5
            val cLat = (b.minLat + b.maxLat) * 0.5
            val centerElev = elevationSampler.sampleElevationMeters(cLng, cLat)
            if (centerElev != null && centerElev.isFinite()) {
                resolvedCount++
                var minE: Double = centerElev
                var maxE: Double = centerElev
                // Sample up to 4 footprint corners so hillside houses never float or sink
                val ring = b.rings.firstOrNull()
                if (ring != null && ring.size >= 3) {
                    val step = max(1, ring.size / 4)
                    var i = 0
                    while (i < ring.size) {
                        val pt = ring[i]
                        val e = elevationSampler.sampleElevationMeters(pt.lng, pt.lat)
                        if (e != null && e.isFinite()) {
                            if (e < minE) minE = e
                            if (e > maxE) maxE = e
                        }
                        i += step
                    }
                }
                centerGroundZs[bIdx] = centerElev
                minGroundZs[bIdx] = minE
                maxGroundZs[bIdx] = maxE
                sumOriginZ += centerElev
            } else {
                centerGroundZs[bIdx] = 0.0
                minGroundZs[bIdx] = 0.0
                maxGroundZs[bIdx] = 0.0
            }
        }

        val originZ = if (resolvedCount > 0) sumOriginZ / resolvedCount else 0.0
        val resolvedRatio = resolvedCount.toFloat() / buildings.size.toFloat()

        val builder = FloatVertexBuilder(initialVertices = buildings.size * 36)

        for (bIdx in buildings.indices) {
            val b = buildings[bIdx]
            if (b.heightMeters <= 0.25) continue

            val centerGroundLocal = centerGroundZs[bIdx] - originZ
            val minGroundLocal = minGroundZs[bIdx] - originZ
            val maxGroundLocal = maxGroundZs[bIdx] - originZ
            val isElevatedPart = b.minHeightMeters > 0.15

            val baseZ = if (isElevatedPart) {
                centerGroundLocal + b.minHeightMeters
            } else {
                minGroundLocal - FOUNDATION_SKIRT_METERS
            }
            // Anchor roofs to footprint center ground so minor DEM corner bumps do not inflate
            // 3D caster height above the 2D ground shadow projection, while still clearing uphill terrain.
            val topZ = max(centerGroundLocal + b.heightMeters, maxGroundLocal + 0.5)
            if (topZ <= baseZ + 0.05) continue

            val effectiveRoofHeight = if (b.roofShape != BuildingRoofShape.FLAT) {
                b.roofHeightMeters.coerceIn(0.0, (topZ - centerGroundLocal - b.minHeightMeters) * 0.72)
            } else {
                0.0
            }
            val eaveZ = (topZ - effectiveRoofHeight).coerceAtLeast(baseZ + 0.05)
            val aoBaseZ = if (isElevatedPart) baseZ else minGroundLocal

            for (rIdx in b.rings.indices) {
                val rawOuter = b.rings[rIdx]
                if (rawOuter.size < 3) continue

                val rawOuterX = DoubleArray(rawOuter.size) { i ->
                    (lngToNormMercatorX(rawOuter[i].lng) - originMercX) * metersPerMercator
                }
                val rawOuterY = DoubleArray(rawOuter.size) { i ->
                    (originMercY - latToNormMercatorY(rawOuter[i].lat)) * metersPerMercator
                }
                val (outerX, outerY) = PolygonTriangulator2D.cleanRing(rawOuterX, rawOuterY, wantCcw = true)
                if (outerX.size < 3) continue

                // Clean courtyard holes (CW winding so inner courtyard wall normals point inward into courtyard)
                val rawHoles = b.holesPerRing.getOrNull(rIdx).orEmpty()
                val holesX = ArrayList<DoubleArray>(rawHoles.size)
                val holesY = ArrayList<DoubleArray>(rawHoles.size)
                for (hole in rawHoles) {
                    if (hole.size < 3) continue
                    val hx = DoubleArray(hole.size) { i ->
                        (lngToNormMercatorX(hole[i].lng) - originMercX) * metersPerMercator
                    }
                    val hy = DoubleArray(hole.size) { i ->
                        (originMercY - latToNormMercatorY(hole[i].lat)) * metersPerMercator
                    }
                    val (cleanHx, cleanHy) = PolygonTriangulator2D.cleanRing(hx, hy, wantCcw = false)
                    if (cleanHx.size >= 3) {
                        holesX.add(cleanHx)
                        holesY.add(cleanHy)
                    }
                }

                // 1. Vertical outer walls
                emitWalls(builder, outerX, outerY, baseZ, eaveZ, aoBaseZ)

                // 2. Vertical inner courtyard walls (CW ring => (dy, -dx) points INTO the courtyard)
                for (hIdx in holesX.indices) {
                    emitWalls(builder, holesX[hIdx], holesY[hIdx], baseZ, eaveZ, aoBaseZ)
                }

                // 3. Roof (flat or diagonal pitched for R2 OSM/Overture roof tags)
                val canPitch = holesX.isEmpty() && effectiveRoofHeight > 0.25
                if (canPitch) {
                    when (b.roofShape) {
                        BuildingRoofShape.PYRAMIDAL -> emitPyramidalRoof(builder, outerX, outerY, eaveZ, topZ)
                        BuildingRoofShape.GABLED -> emitGabledOrHippedRoof(
                            builder, outerX, outerY, eaveZ, topZ, b.roofDirectionDeg, hipped = false,
                        )
                        BuildingRoofShape.HIPPED -> emitGabledOrHippedRoof(
                            builder, outerX, outerY, eaveZ, topZ, b.roofDirectionDeg, hipped = true,
                        )
                        BuildingRoofShape.SKILLION -> emitSkillionRoof(
                            builder, outerX, outerY, eaveZ, topZ, b.roofDirectionDeg,
                        )
                        BuildingRoofShape.FLAT -> emitFlatCap(builder, outerX, outerY, holesX, holesY, topZ, up = true)
                    }
                } else {
                    emitFlatCap(builder, outerX, outerY, holesX, holesY, topZ, up = true)
                }

                // 4. Underside cap for elevated skybridges / overhangs so shadows & upward camera look solid
                if (isElevatedPart) {
                    emitFlatCap(builder, outerX, outerY, holesX, holesY, baseZ, up = false)
                }
            }
        }

        return builder.build(
            originLng = originLng,
            originLat = originLat,
            originZ = originZ,
            buildingCount = buildings.size,
            resolvedElevationRatio = resolvedRatio,
        )
    }

    private fun emitWalls(
        builder: FloatVertexBuilder,
        xs: DoubleArray,
        ys: DoubleArray,
        bottomZ: Double,
        topZ: Double,
        aoBaseZ: Double,
    ) {
        val n = xs.size
        val aoBottom = ((bottomZ - aoBaseZ) / max(topZ - aoBaseZ, 1.0)).toFloat().coerceIn(0f, 1f)
        val z0 = bottomZ.toFloat()
        val z1 = topZ.toFloat()

        for (i in 0 until n) {
            val j = (i + 1) % n
            val x0 = xs[i].toFloat()
            val y0 = ys[i].toFloat()
            val x1 = xs[j].toFloat()
            val y1 = ys[j].toFloat()

            val dx = xs[j] - xs[i]
            val dy = ys[j] - ys[i]
            val len = hypot(dx, dy)
            if (len < 1e-4) continue

            // Outward normal for CCW outer ring (and inward-to-courtyard normal for CW hole ring)
            val nx = (dy / len).toFloat()
            val ny = (-dx / len).toFloat()

            // Triangle 1: (p0, z0) -> (p1, z0) -> (p1, z1)  (CCW viewed from outside)
            builder.addVertex(x0, y0, z0, nx, ny, 0f, aoBottom, 0f)
            builder.addVertex(x1, y1, z0, nx, ny, 0f, aoBottom, 0f)
            builder.addVertex(x1, y1, z1, nx, ny, 0f, 1f, 0f)

            // Triangle 2: (p0, z0) -> (p1, z1) -> (p0, z1)
            builder.addVertex(x0, y0, z0, nx, ny, 0f, aoBottom, 0f)
            builder.addVertex(x1, y1, z1, nx, ny, 0f, 1f, 0f)
            builder.addVertex(x0, y0, z1, nx, ny, 0f, 1f, 0f)
        }
    }

    private fun emitFlatCap(
        builder: FloatVertexBuilder,
        outerX: DoubleArray,
        outerY: DoubleArray,
        holesX: List<DoubleArray>,
        holesY: List<DoubleArray>,
        z: Double,
        up: Boolean,
    ) {
        val tris = PolygonTriangulator2D.triangulate(outerX, outerY, holesX, holesY)
        val zf = z.toFloat()
        val nz = if (up) 1f else -1f
        val isRoof = if (up) 1f else 0f
        val ao = if (up) 1f else 0.75f

        var i = 0
        while (i + 5 < tris.size) {
            val x0 = tris[i].toFloat()
            val y0 = tris[i + 1].toFloat()
            val x1 = tris[i + 2].toFloat()
            val y1 = tris[i + 3].toFloat()
            val x2 = tris[i + 4].toFloat()
            val y2 = tris[i + 5].toFloat()
            if (up) {
                builder.addVertex(x0, y0, zf, 0f, 0f, nz, ao, isRoof)
                builder.addVertex(x1, y1, zf, 0f, 0f, nz, ao, isRoof)
                builder.addVertex(x2, y2, zf, 0f, 0f, nz, ao, isRoof)
            } else {
                builder.addVertex(x0, y0, zf, 0f, 0f, nz, ao, isRoof)
                builder.addVertex(x2, y2, zf, 0f, 0f, nz, ao, isRoof)
                builder.addVertex(x1, y1, zf, 0f, 0f, nz, ao, isRoof)
            }
            i += 6
        }
    }

    private fun emitPyramidalRoof(
        builder: FloatVertexBuilder,
        xs: DoubleArray,
        ys: DoubleArray,
        eaveZ: Double,
        peakZ: Double,
    ) {
        var cx = 0.0
        var cy = 0.0
        for (i in xs.indices) {
            cx += xs[i]
            cy += ys[i]
        }
        cx /= xs.size
        cy /= ys.size

        val n = xs.size
        for (i in 0 until n) {
            val j = (i + 1) % n
            emitSlopedTriangle(
                builder = builder,
                x0 = xs[i], y0 = ys[i], z0 = eaveZ,
                x1 = xs[j], y1 = ys[j], z1 = eaveZ,
                x2 = cx, y2 = cy, z2 = peakZ,
                isRoof = 1f,
            )
        }
    }

    private fun emitGabledOrHippedRoof(
        builder: FloatVertexBuilder,
        xs: DoubleArray,
        ys: DoubleArray,
        eaveZ: Double,
        peakZ: Double,
        directionDeg: Double?,
        hipped: Boolean,
    ) {
        // Choose ridge axis along either explicit roof direction or longest footprint edge
        val (ux, uy) = principalAxis(xs, ys, directionDeg)
        val vx = -uy
        val vy = ux

        var minU = Double.POSITIVE_INFINITY
        var maxU = Double.NEGATIVE_INFINITY
        var minV = Double.POSITIVE_INFINITY
        var maxV = Double.NEGATIVE_INFINITY
        for (i in xs.indices) {
            val pu = xs[i] * ux + ys[i] * uy
            val pv = xs[i] * vx + ys[i] * vy
            if (pu < minU) minU = pu
            if (pu > maxU) maxU = pu
            if (pv < minV) minV = pv
            if (pv > maxV) maxV = pv
        }
        val spanU = (maxU - minU).coerceAtLeast(0.5)
        val spanV = (maxV - minV).coerceAtLeast(0.5)
        val midV = (minV + maxV) * 0.5
        val hipInset = if (hipped) (spanV * 0.45).coerceAtMost(spanU * 0.35) else 0.0
        val ridgeU0 = minU + hipInset
        val ridgeU1 = maxU - hipInset

        // Compute world coordinates of the 4 oriented bounding box corners and 2 ridge endpoints
        fun fromUv(u: Double, v: Double): Pair<Double, Double> = (u * ux + v * vx) to (u * uy + v * vy)

        val (c0x, c0y) = fromUv(minU, minV)
        val (c1x, c1y) = fromUv(maxU, minV)
        val (c2x, c2y) = fromUv(maxU, maxV)
        val (c3x, c3y) = fromUv(minU, maxV)
        val (r0x, r0y) = fromUv(ridgeU0, midV)
        val (r1x, r1y) = fromUv(ridgeU1, midV)

        // Cap the eave plane underneath so non-rectangular footprints never show gaps under the ridge
        emitFlatCap(builder, xs, ys, emptyList(), emptyList(), eaveZ, up = true)

        // Slope 1 (minV side -> ridge)
        emitSlopedQuad(builder, c0x, c0y, eaveZ, c1x, c1y, eaveZ, r1x, r1y, peakZ, r0x, r0y, peakZ)
        // Slope 2 (maxV side -> ridge)
        emitSlopedQuad(builder, c2x, c2y, eaveZ, c3x, c3y, eaveZ, r0x, r0y, peakZ, r1x, r1y, peakZ)
        // End triangles (vertical gable walls or sloped hipped ends)
        val endIsRoof = if (hipped) 1f else 0f
        emitSlopedTriangle(builder, c1x, c1y, eaveZ, c2x, c2y, eaveZ, r1x, r1y, peakZ, isRoof = endIsRoof)
        emitSlopedTriangle(builder, c3x, c3y, eaveZ, c0x, c0y, eaveZ, r0x, r0y, peakZ, isRoof = endIsRoof)
    }

    private fun emitSkillionRoof(
        builder: FloatVertexBuilder,
        xs: DoubleArray,
        ys: DoubleArray,
        eaveZ: Double,
        peakZ: Double,
        directionDeg: Double?,
    ) {
        // Direction points downhill (direction roof faces); default to shortest axis
        val (dx, dy) = if (directionDeg != null && directionDeg.isFinite()) {
            val rad = Math.toRadians(directionDeg)
            sin(rad) to cos(rad)
        } else {
            val (ux, uy) = principalAxis(xs, ys, null)
            -uy to ux
        }

        var minProj = Double.POSITIVE_INFINITY
        var maxProj = Double.NEGATIVE_INFINITY
        for (i in xs.indices) {
            val p = xs[i] * dx + ys[i] * dy
            if (p < minProj) minProj = p
            if (p > maxProj) maxProj = p
        }
        val span = (maxProj - minProj).coerceAtLeast(0.5)

        fun zAt(x: Double, y: Double): Double {
            val t = ((x * dx + y * dy - minProj) / span).coerceIn(0.0, 1.0)
            // High at minProj (uphill), low at maxProj (downhill)
            return peakZ * (1.0 - t) + eaveZ * t
        }

        // Fill vertical triangular/trapezoidal wall extensions between eaveZ and tilted roof plane
        val n = xs.size
        for (i in 0 until n) {
            val j = (i + 1) % n
            val z0 = zAt(xs[i], ys[i])
            val z1 = zAt(xs[j], ys[j])
            if (z0 > eaveZ + 0.02 || z1 > eaveZ + 0.02) {
                val ex = xs[j] - xs[i]
                val ey = ys[j] - ys[i]
                val len = hypot(ex, ey)
                if (len > 1e-4) {
                    val nx = (ey / len).toFloat()
                    val ny = (-ex / len).toFloat()
                    builder.addVertex(xs[i].toFloat(), ys[i].toFloat(), eaveZ.toFloat(), nx, ny, 0f, 1f, 0f)
                    builder.addVertex(xs[j].toFloat(), ys[j].toFloat(), eaveZ.toFloat(), nx, ny, 0f, 1f, 0f)
                    builder.addVertex(xs[j].toFloat(), ys[j].toFloat(), z1.toFloat(), nx, ny, 0f, 1f, 0f)

                    builder.addVertex(xs[i].toFloat(), ys[i].toFloat(), eaveZ.toFloat(), nx, ny, 0f, 1f, 0f)
                    builder.addVertex(xs[j].toFloat(), ys[j].toFloat(), z1.toFloat(), nx, ny, 0f, 1f, 0f)
                    builder.addVertex(xs[i].toFloat(), ys[i].toFloat(), z0.toFloat(), nx, ny, 0f, 1f, 0f)
                }
            }
        }

        // Triangulate sloped top plane
        val tris = PolygonTriangulator2D.triangulate(xs, ys)
        var i = 0
        while (i + 5 < tris.size) {
            val x0 = tris[i]
            val y0 = tris[i + 1]
            val x1 = tris[i + 2]
            val y1 = tris[i + 3]
            val x2 = tris[i + 4]
            val y2 = tris[i + 5]
            emitSlopedTriangle(
                builder,
                x0, y0, zAt(x0, y0),
                x1, y1, zAt(x1, y1),
                x2, y2, zAt(x2, y2),
                isRoof = 1f,
            )
            i += 6
        }
    }

    private fun principalAxis(
        xs: DoubleArray,
        ys: DoubleArray,
        directionDeg: Double?,
    ): Pair<Double, Double> {
        if (directionDeg != null && directionDeg.isFinite()) {
            // OSM roof:direction points perpendicular to the ridge (direction of roof slope)
            val rad = Math.toRadians(directionDeg + 90.0)
            return sin(rad) to cos(rad)
        }
        var bestLenSq = -1.0
        var ux = 1.0
        var uy = 0.0
        val n = xs.size
        for (i in 0 until n) {
            val j = (i + 1) % n
            val dx = xs[j] - xs[i]
            val dy = ys[j] - ys[i]
            val lenSq = dx * dx + dy * dy
            if (lenSq > bestLenSq) {
                bestLenSq = lenSq
                val len = sqrt(lenSq).coerceAtLeast(1e-6)
                ux = dx / len
                uy = dy / len
            }
        }
        return ux to uy
    }

    private fun emitSlopedQuad(
        builder: FloatVertexBuilder,
        x0: Double, y0: Double, z0: Double,
        x1: Double, y1: Double, z1: Double,
        x2: Double, y2: Double, z2: Double,
        x3: Double, y3: Double, z3: Double,
    ) {
        emitSlopedTriangle(builder, x0, y0, z0, x1, y1, z1, x2, y2, z2, isRoof = 1f)
        emitSlopedTriangle(builder, x0, y0, z0, x2, y2, z2, x3, y3, z3, isRoof = 1f)
    }

    private fun emitSlopedTriangle(
        builder: FloatVertexBuilder,
        x0: Double, y0: Double, z0: Double,
        x1: Double, y1: Double, z1: Double,
        x2: Double, y2: Double, z2: Double,
        isRoof: Float,
    ) {
        val ux = x1 - x0
        val uy = y1 - y0
        val uz = z1 - z0
        val vx = x2 - x0
        val vy = y2 - y0
        val vz = z2 - z0
        var nx = uy * vz - uz * vy
        var ny = uz * vx - ux * vz
        var nz = ux * vy - uy * vx
        val len = sqrt(nx * nx + ny * ny + nz * nz)
        if (len < 1e-6) return
        nx /= len
        ny /= len
        nz /= len

        val nxf = nx.toFloat()
        val nyf = ny.toFloat()
        val nzf = nz.toFloat()
        builder.addVertex(x0.toFloat(), y0.toFloat(), z0.toFloat(), nxf, nyf, nzf, 1f, isRoof)
        builder.addVertex(x1.toFloat(), y1.toFloat(), z1.toFloat(), nxf, nyf, nzf, 1f, isRoof)
        builder.addVertex(x2.toFloat(), y2.toFloat(), z2.toFloat(), nxf, nyf, nzf, 1f, isRoof)
    }

    internal fun lngToNormMercatorX(lng: Double): Double = (lng + 180.0) / 360.0

    internal fun latToNormMercatorY(lat: Double): Double =
        (1.0 - BuildingShadowMath.latToMercatorY(lat) / PI) * 0.5

    internal fun normMercatorToLngLat(mercX: Double, mercY: Double): GeoPoint {
        val lng = mercX * 360.0 - 180.0
        val lat = Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * mercY))))
        return GeoPoint(lng = lng, lat = lat)
    }
}

private class FloatVertexBuilder(initialVertices: Int) {
    private var data = FloatArray(max(initialVertices, 64) * BuildingMesh3D.STRIDE_FLOATS)
    private var floatCount = 0
    private var minX = Float.POSITIVE_INFINITY
    private var maxX = Float.NEGATIVE_INFINITY
    private var minY = Float.POSITIVE_INFINITY
    private var maxY = Float.NEGATIVE_INFINITY
    private var minZ = Float.POSITIVE_INFINITY
    private var maxZ = Float.NEGATIVE_INFINITY

    fun addVertex(
        x: Float,
        y: Float,
        z: Float,
        nx: Float,
        ny: Float,
        nz: Float,
        ao: Float,
        isRoof: Float,
    ) {
        val needed = floatCount + BuildingMesh3D.STRIDE_FLOATS
        if (needed > data.size) {
            data = data.copyOf(max(data.size * 2, needed))
        }
        data[floatCount++] = x
        data[floatCount++] = y
        data[floatCount++] = z
        data[floatCount++] = nx
        data[floatCount++] = ny
        data[floatCount++] = nz
        data[floatCount++] = ao
        data[floatCount++] = isRoof

        if (x < minX) minX = x
        if (x > maxX) maxX = x
        if (y < minY) minY = y
        if (y > maxY) maxY = y
        if (z < minZ) minZ = z
        if (z > maxZ) maxZ = z
    }

    fun build(
        originLng: Double,
        originLat: Double,
        originZ: Double,
        buildingCount: Int,
        resolvedElevationRatio: Float,
    ): BuildingMesh3D {
        val vCount = floatCount / BuildingMesh3D.STRIDE_FLOATS
        if (vCount == 0) return BuildingMesh3D.EMPTY
        return BuildingMesh3D(
            originLng = originLng,
            originLat = originLat,
            originZ = originZ,
            vertices = if (floatCount == data.size) data else data.copyOf(floatCount),
            vertexCount = vCount,
            minX = minX,
            maxX = maxX,
            minY = minY,
            maxY = maxY,
            minZ = minZ,
            maxZ = maxZ,
            buildingCount = buildingCount,
            resolvedElevationRatio = resolvedElevationRatio,
        )
    }
}

/**
 * Pure-Kotlin matrix & orthographic sun shadow-frustum math shared by Mapbox v11 today and future
 * MapLibre Native + R2 adapters.
 */
internal object ShadowProjectionMath {
    private const val MIN_SHADOW_SUN_ALTITUDE_DEG = 0.75

    /**
     * Unit vector pointing **toward the sun** in local metric tangent space (`+X` East, `+Y` North,
     * `+Z` Up).
     */
    fun sunDirectionLocal(azimuthDeg: Double, altitudeDeg: Double): FloatArray {
        val azRad = Math.toRadians(azimuthDeg)
        val altRad = Math.toRadians(altitudeDeg)
        val cosAlt = cos(altRad)
        return floatArrayOf(
            (sin(azRad) * cosAlt).toFloat(),
            (cos(azRad) * cosAlt).toFloat(),
            sin(altRad).toFloat(),
        )
    }

    /**
     * Converts `(lng, lat)` into the same local metric `(x, y)` space used by [BuildingMesh3D].
     */
    fun geoToLocalMeters(
        lng: Double,
        lat: Double,
        originLng: Double,
        originLat: Double,
    ): Pair<Double, Double> {
        val originMercX = BuildingMeshBuilder.lngToNormMercatorX(originLng)
        val originMercY = BuildingMeshBuilder.latToNormMercatorY(originLat)
        val metersPerMercator = TerrainShadowMath.EARTH_EQUATORIAL_CIRCUMFERENCE_M *
            cos(Math.toRadians(originLat)).coerceAtLeast(0.01)
        val x = (BuildingMeshBuilder.lngToNormMercatorX(lng) - originMercX) * metersPerMercator
        val y = (originMercY - BuildingMeshBuilder.latToNormMercatorY(lat)) * metersPerMercator
        return x to y
    }

    /**
     * Builds a column-major 64-bit model matrix transforming local metric `(x, y, z)` coordinates
     * into Mapbox / MapLibre Native Web Mercator world pixels (`[0, 512 * 2^zoom]` for X East,
     * Y South) and latitude-compensated meters for Z Up.
     */
    fun computeMercatorModelMatrix(
        originLng: Double,
        originLat: Double,
        originZ: Double,
        cameraLat: Double,
        zoom: Double,
    ): DoubleArray {
        val worldSize = 512.0 * 2.0.pow(zoom)
        val cosOriginLat = cos(Math.toRadians(originLat)).coerceAtLeast(0.01)
        val cosCameraLat = cos(Math.toRadians(cameraLat)).coerceAtLeast(0.01)
        val metersPerMercator = TerrainShadowMath.EARTH_EQUATORIAL_CIRCUMFERENCE_M * cosOriginLat
        val scaleXY = worldSize / metersPerMercator
        val heightScaler = cosCameraLat / cosOriginLat

        val originWorldX = BuildingMeshBuilder.lngToNormMercatorX(originLng) * worldSize
        val originWorldY = BuildingMeshBuilder.latToNormMercatorY(originLat) * worldSize

        return doubleArrayOf(
            scaleXY, 0.0, 0.0, 0.0,
            0.0, -scaleXY, 0.0, 0.0,
            0.0, 0.0, heightScaler, 0.0,
            originWorldX, originWorldY, originZ * heightScaler, 1.0,
        )
    }

    /** Column-major 64-bit 4×4 matrix multiplication (`out = a * b`). */
    fun multiplyMat4Double(a: DoubleArray, b: DoubleArray, out: DoubleArray = DoubleArray(16)): DoubleArray {
        for (col in 0 until 4) {
            val b0 = b[col * 4]
            val b1 = b[col * 4 + 1]
            val b2 = b[col * 4 + 2]
            val b3 = b[col * 4 + 3]
            for (row in 0 until 4) {
                out[col * 4 + row] =
                    a[row] * b0 +
                    a[4 + row] * b1 +
                    a[8 + row] * b2 +
                    a[12 + row] * b3
            }
        }
        return out
    }

    /**
     * Builds a tight, texel-snapped orthographic sun view-projection matrix (`lightVP`) in local
     * metric coordinates:
     * - XY frustum tightly wraps the active neighborhood around `(cameraLocalX, cameraLocalY)` for
     *   maximum shadow-map sharpness on walls & roofs, quantized to shadow texels to stop pan crawl.
     * - Z depth range spans the entire [mesh] AABB so tall upwind buildings outside the focus box
     *   still cast shadows cleanly onto walls inside the viewport without near-plane clipping.
     */
    fun computeSunLightVP(
        mesh: BuildingMesh3D,
        cameraLocalX: Double,
        cameraLocalY: Double,
        cameraZoom: Double,
        sunAzimuthDeg: Double,
        sunAltitudeDeg: Double,
        shadowMapSize: Int,
        outMatrix: FloatArray = FloatArray(16),
    ): SunLightProjection {
        val clampedAlt = sunAltitudeDeg.coerceIn(MIN_SHADOW_SUN_ALTITUDE_DEG, 89.5)
        val sunDir = sunDirectionLocal(sunAzimuthDeg, clampedAlt)
        val fx = sunDir[0].toDouble()
        val fy = sunDir[1].toDouble()
        val fz = sunDir[2].toDouble()

        // Orthonormal right-handed light basis (R, U, F) where F points TOWARD the sun
        val upX: Double
        val upY: Double
        val upZ: Double
        if (abs(fz) > 0.99) {
            upX = 0.0
            upY = 1.0
            upZ = 0.0
        } else {
            upX = 0.0
            upY = 0.0
            upZ = 1.0
        }
        var rx = upY * fz - upZ * fy
        var ry = upZ * fx - upX * fz
        var rz = upX * fy - upY * fx
        val rLen = sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(1e-9)
        rx /= rLen
        ry /= rLen
        rz /= rLen

        val ux = fy * rz - fz * ry
        val uy = fz * rx - fx * rz
        val uz = fx * ry - fy * rx

        // Tight zoom-adaptive focus box centered on camera; depth range still spans full mesh AABB
        // so tall upwind buildings outside the focus box cast complete shadows without clipping.
        val focusRadius = (240.0 * 2.0.pow(16.0 - cameraZoom)).coerceIn(40.0, 900.0)
        val focusMinX = max(mesh.minX.toDouble(), cameraLocalX - focusRadius)
        val focusMaxX = min(mesh.maxX.toDouble(), cameraLocalX + focusRadius)
        val focusMinY = max(mesh.minY.toDouble(), cameraLocalY - focusRadius)
        val focusMaxY = min(mesh.maxY.toDouble(), cameraLocalY + focusRadius)

        val fMinX = if (focusMinX < focusMaxX) focusMinX else mesh.minX.toDouble()
        val fMaxX = if (focusMinX < focusMaxX) focusMaxX else mesh.maxX.toDouble()
        val fMinY = if (focusMinY < focusMaxY) focusMinY else mesh.minY.toDouble()
        val fMaxY = if (focusMinY < focusMaxY) focusMaxY else mesh.maxY.toDouble()
        val fMinZ = mesh.minZ.toDouble()
        val fMaxZ = mesh.maxZ.toDouble()

        var minLx = Double.POSITIVE_INFINITY
        var maxLx = Double.NEGATIVE_INFINITY
        var minLy = Double.POSITIVE_INFINITY
        var maxLy = Double.NEGATIVE_INFINITY
        for (ix in 0..1) {
            val px = if (ix == 0) fMinX else fMaxX
            for (iy in 0..1) {
                val py = if (iy == 0) fMinY else fMaxY
                for (iz in 0..1) {
                    val pz = if (iz == 0) fMinZ else fMaxZ
                    val lx = px * rx + py * ry + pz * rz
                    val ly = px * ux + py * uy + pz * uz
                    if (lx < minLx) minLx = lx
                    if (lx > maxLx) maxLx = lx
                    if (ly < minLy) minLy = ly
                    if (ly > maxLy) maxLy = ly
                }
            }
        }

        // Depth range ld = -dot(P, F) covers the FULL mesh AABB so upwind skyscrapers never clip
        var minLd = Double.POSITIVE_INFINITY
        var maxLd = Double.NEGATIVE_INFINITY
        for (ix in 0..1) {
            val px = if (ix == 0) mesh.minX.toDouble() else mesh.maxX.toDouble()
            for (iy in 0..1) {
                val py = if (iy == 0) mesh.minY.toDouble() else mesh.maxY.toDouble()
                for (iz in 0..1) {
                    val pz = if (iz == 0) fMinZ else fMaxZ
                    val ld = -(px * fx + py * fy + pz * fz)
                    if (ld < minLd) minLd = ld
                    if (ld > maxLd) maxLd = ld
                }
            }
        }

        // Independent X/Y frustum spans avoid wasting vertical shadow-map texels at low solar
        // altitudes (2.5x-3.5x sharper cast shadow edges across vertical walls).
        val spanX = (maxLx - minLx).coerceAtLeast(16.0) * 1.03
        val spanY = (maxLy - minLy).coerceAtLeast(16.0) * 1.03
        val texelSizeX = spanX / shadowMapSize.toDouble()
        val texelSizeY = spanY / shadowMapSize.toDouble()
        val centerLx = floor(((minLx + maxLx) * 0.5) / texelSizeX) * texelSizeX
        val centerLy = floor(((minLy + maxLy) * 0.5) / texelSizeY) * texelSizeY

        val left = centerLx - spanX * 0.5
        val right = centerLx + spanX * 0.5
        val bottom = centerLy - spanY * 0.5
        val top = centerLy + spanY * 0.5

        val depthPad = max(8.0, (maxLd - minLd) * 0.04)
        val near = minLd - depthPad
        val far = maxLd + depthPad

        val sx = 2.0 / (right - left)
        val sy = 2.0 / (top - bottom)
        val sz = 2.0 / (far - near).coerceAtLeast(1.0)
        val tx = -(right + left) / (right - left)
        val ty = -(top + bottom) / (top - bottom)
        val tz = -(far + near) / (far - near).coerceAtLeast(1.0)

        // Column-major 4x4: [Row 0 = sx*R, Row 1 = sy*U, Row 2 = -sz*F, Row 3 = (0,0,0,1)]
        outMatrix[0] = (sx * rx).toFloat()
        outMatrix[1] = (sy * ux).toFloat()
        outMatrix[2] = (-sz * fx).toFloat()
        outMatrix[3] = 0f

        outMatrix[4] = (sx * ry).toFloat()
        outMatrix[5] = (sy * uy).toFloat()
        outMatrix[6] = (-sz * fy).toFloat()
        outMatrix[7] = 0f

        outMatrix[8] = (sx * rz).toFloat()
        outMatrix[9] = (sy * uz).toFloat()
        outMatrix[10] = (-sz * fz).toFloat()
        outMatrix[11] = 0f

        outMatrix[12] = tx.toFloat()
        outMatrix[13] = ty.toFloat()
        outMatrix[14] = tz.toFloat()
        outMatrix[15] = 1f

        return SunLightProjection(
            lightVP = outMatrix,
            texelSizeMeters = max(texelSizeX, texelSizeY).toFloat(),
        )
    }
}

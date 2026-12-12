package com.ephemeris.helios.ui.composables.maps

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import com.mapbox.geojson.MultiPolygon
import com.mapbox.geojson.Point
import com.mapbox.geojson.Polygon
import com.mapbox.maps.QueriedSourceFeature
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

internal data class GeoPoint(val lng: Double, val lat: Double)

internal data class GeoBounds(
    val west: Double,
    val south: Double,
    val east: Double,
    val north: Double,
) {
    /** Mapbox ImageSource corner order: top-left, top-right, bottom-right, bottom-left. */
    fun toImageSourceCoordinates(): List<List<Double>> = listOf(
        listOf(west, north),
        listOf(east, north),
        listOf(east, south),
        listOf(west, south),
    )
}

/**
 * Roof geometry classification supporting flat extrusions (Mapbox composite) as well as OSM /
 * Overture roof tags (`roof:shape`, `roof:height`, `roof:direction`) for self-hosted R2 planet
 * PMTiles.
 */
internal enum class BuildingRoofShape {
    FLAT,
    GABLED,
    HIPPED,
    PYRAMIDAL,
    SKILLION,
    ;

    companion object {
        fun fromOsmTag(raw: String?): BuildingRoofShape = when (raw?.trim()?.lowercase()) {
            "gabled", "gambrel", "half-hipped", "saltbox" -> GABLED
            "hipped", "mansard" -> HIPPED
            "pyramidal", "cone", "dome", "onion" -> PYRAMIDAL
            "skillion", "lean_to", "lean-to" -> SKILLION
            else -> FLAT
        }
    }
}

internal data class BuildingFootprint(
    val rings: List<List<GeoPoint>>,
    val heightMeters: Double,
    val minHeightMeters: Double,
    val minLng: Double,
    val maxLng: Double,
    val minLat: Double,
    val maxLat: Double,
    val holesPerRing: List<List<List<GeoPoint>>> = emptyList(),
    val roofShape: BuildingRoofShape = BuildingRoofShape.FLAT,
    val roofHeightMeters: Double = 0.0,
    val roofDirectionDeg: Double? = null,
)

internal data class ShadowGeoOffset(
    val dLng: Double,
    val dLat: Double,
    val lengthMeters: Double,
)

/**
 * Pure-Kotlin geometry math for projecting 3D building cast shadows onto the ground plane across
 * all daytime solar altitudes down to sunrise/sunset (`0°`), clipping smoothly to the overlay
 * bitmap bounds with zero additional GPU cost.
 */
internal object BuildingShadowMath {
    const val MIN_ZOOM_FOR_BUILDING_SHADOWS = 13.5
    const val METERS_PER_DEGREE_LAT = 111_320.0
    // Allow shadows to stretch continuously all the way to geometric sunrise/sunset (0°),
    // only clamping at 0.08° (~716× height) to avoid infinite Skia path coordinates.
    const val MIN_PROJECTION_ALTITUDE_DEG = 0.08
    const val MAX_SHADOW_LENGTH_METERS = 4_000.0

    /**
     * Computes the geographic offset `(dLng, dLat)` of the shadow cast by a point at
     * [heightMeters] above the ground for a sun at ([sunAzimuthDeg], [sunAltitudeDeg]).
     */
    fun projectShadowOffset(
        heightMeters: Double,
        latitudeDeg: Double,
        sunAzimuthDeg: Double,
        sunAltitudeDeg: Double,
        maxShadowMeters: Double = MAX_SHADOW_LENGTH_METERS,
    ): ShadowGeoOffset {
        if (heightMeters <= 0.0 || sunAltitudeDeg <= ShadeMapLighting.SHADOW_CUTOFF_ALTITUDE_DEG) {
            return ShadowGeoOffset(0.0, 0.0, 0.0)
        }
        val effectiveAltRad = Math.toRadians(sunAltitudeDeg.coerceIn(MIN_PROJECTION_ALTITUDE_DEG, 89.5))
        val shadowLength = (heightMeters / tan(effectiveAltRad)).coerceAtMost(maxShadowMeters)

        // Shadow points opposite to sun azimuth (0°=N, 90°=E, 180°=S, 270°=W)
        val azRad = Math.toRadians(sunAzimuthDeg)
        val eastMeters = -sin(azRad) * shadowLength
        val northMeters = -cos(azRad) * shadowLength

        val cosLat = cos(Math.toRadians(latitudeDeg)).coerceAtLeast(0.01)
        val dLat = northMeters / METERS_PER_DEGREE_LAT
        val dLng = eastMeters / (METERS_PER_DEGREE_LAT * cosLat)
        return ShadowGeoOffset(dLng = dLng, dLat = dLat, lengthMeters = shadowLength)
    }

    /**
     * Computes a tight square ground-plane bounding box centered on ([centerLng], [centerLat])
     * sized proportionally to [zoom] so the shadow raster stays crisp (~0.6–4.5 m/px).
     */
    fun computeShadowOverlayBounds(
        centerLng: Double,
        centerLat: Double,
        zoom: Double,
    ): GeoBounds {
        val halfSpanMeters = (460.0 * 2.0.pow(16.0 - zoom)).coerceIn(75.0, 2_200.0)
        val cosLat = cos(Math.toRadians(centerLat)).coerceAtLeast(0.01)
        val dLat = halfSpanMeters / METERS_PER_DEGREE_LAT
        val dLng = halfSpanMeters / (METERS_PER_DEGREE_LAT * cosLat)
        return GeoBounds(
            west = centerLng - dLng,
            south = (centerLat - dLat).coerceAtLeast(-85.0),
            east = centerLng + dLng,
            north = (centerLat + dLat).coerceAtMost(85.0),
        )
    }

    /** Exact Web Mercator Y projection so ImageSource alignment is pixel-accurate at all latitudes. */
    fun latToMercatorY(latDeg: Double): Double {
        val clamped = latDeg.coerceIn(-85.05112878, 85.05112878)
        val rad = Math.toRadians(clamped)
        return ln(tan(PI / 4.0 + rad / 2.0))
    }
}

/**
 * Extracts building footprints from Mapbox's loaded `"composite"` vector source and rasterizes
 * exact, non-overlapping cast-shadow silhouettes onto a reusable offscreen [Bitmap] for an
 * `ImageSource` placed directly beneath `"3d-buildings"`.
 */
internal class BuildingShadowRenderer(
    private val bitmapSize: Int = 1536,
) {
    private val bitmap: Bitmap = Bitmap.createBitmap(bitmapSize, bitmapSize, Bitmap.Config.ARGB_8888)
    private val canvas: Canvas = Canvas(bitmap)
    private val path: Path = Path()
    private val shadowPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        // PorterDuff.Mode.SRC guarantees overlapping wall quads & adjacent buildings NEVER double-darken
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)
    }

    fun parseFeatures(features: List<QueriedSourceFeature>): List<BuildingFootprint> {
        val result = ArrayList<BuildingFootprint>(features.size)
        for (queried in features) {
            val feature = queried.queriedFeature.feature
            val height = feature.getNumberProperty("height")?.toDouble() ?: continue
            if (height <= 0.5) continue
            val minHeight = (feature.getNumberProperty("min_height")?.toDouble() ?: 0.0)
                .coerceIn(0.0, height - 0.1)

            val (rings, holesPerRing) = extractRingsWithHoles(feature.geometry())
            if (rings.isEmpty()) continue

            val roofShapeTag = feature.getStringProperty("roof:shape")
                ?: feature.getStringProperty("roof_shape")
            val roofShape = BuildingRoofShape.fromOsmTag(roofShapeTag)
            val rawRoofHeight = (feature.getNumberProperty("roof:height")
                ?: feature.getNumberProperty("roof_height"))?.toDouble()
                ?: if (roofShape != BuildingRoofShape.FLAT) {
                    (height - minHeight).coerceAtLeast(0.0).times(0.28).coerceIn(0.8, 6.0)
                } else {
                    0.0
                }
            val roofHeight = rawRoofHeight.coerceIn(0.0, ((height - minHeight) * 0.7).coerceAtLeast(0.0))
            val roofDirection = (feature.getNumberProperty("roof:direction")
                ?: feature.getNumberProperty("roof_direction"))?.toDouble()

            var minLng = Double.POSITIVE_INFINITY
            var maxLng = Double.NEGATIVE_INFINITY
            var minLat = Double.POSITIVE_INFINITY
            var maxLat = Double.NEGATIVE_INFINITY
            for (ring in rings) {
                for (pt in ring) {
                    if (pt.lng < minLng) minLng = pt.lng
                    if (pt.lng > maxLng) maxLng = pt.lng
                    if (pt.lat < minLat) minLat = pt.lat
                    if (pt.lat > maxLat) maxLat = pt.lat
                }
            }

            result.add(
                BuildingFootprint(
                    rings = rings,
                    heightMeters = height,
                    minHeightMeters = minHeight,
                    minLng = minLng,
                    maxLng = maxLng,
                    minLat = minLat,
                    maxLat = maxLat,
                    holesPerRing = holesPerRing,
                    roofShape = roofShape,
                    roofHeightMeters = roofHeight,
                    roofDirectionDeg = roofDirection,
                ),
            )
        }
        return result
    }

    /**
     * Renders the unified cast shadow silhouette of all [buildings] within [bounds] into the
     * internal reusable [Bitmap] and returns it.
     *
     * When [elevationSampler] is provided (returning exaggerated terrain elevation in meters,
     * matching the 3D building mesh), each building's cast shadow length accounts for local
     * terrain slope so the ground shadow edge meets neighboring 3D wall shadows seamlessly.
     */
    fun render(
        buildings: List<BuildingFootprint>,
        bounds: GeoBounds,
        sunAzimuthDeg: Double,
        sunAltitudeDeg: Double,
        shadowColorArgb: Int,
        elevationSampler: ((lng: Double, lat: Double) -> Double?)? = null,
    ): Bitmap {
        bitmap.eraseColor(Color.TRANSPARENT)
        if (buildings.isEmpty() || sunAltitudeDeg <= ShadeMapLighting.SHADOW_CUTOFF_ALTITUDE_DEG) {
            return bitmap
        }

        // Force full alpha on the paint; overall shadow opacity is controlled smoothly by RasterLayer
        shadowPaint.color = shadowColorArgb or (0xFF shl 24)

        val centerLat = (bounds.north + bounds.south) * 0.5
        val northMerc = BuildingShadowMath.latToMercatorY(bounds.north)
        val southMerc = BuildingShadowMath.latToMercatorY(bounds.south)
        val lngSpan = (bounds.east - bounds.west).coerceAtLeast(1e-9)
        val mercSpan = (northMerc - southMerc).coerceAtLeast(1e-9)
        val scaleX = bitmapSize / lngSpan
        val scaleY = bitmapSize / mercSpan

        // Pre-compute unit 1-meter shadow offset at viewport center latitude for fast inner loop
        val unitOffset = BuildingShadowMath.projectShadowOffset(
            heightMeters = 1.0,
            latitudeDeg = centerLat,
            sunAzimuthDeg = sunAzimuthDeg,
            sunAltitudeDeg = sunAltitudeDeg,
            maxShadowMeters = Double.MAX_VALUE,
        )
        val unitLen = unitOffset.lengthMeters.coerceAtLeast(1e-9)
        val tanAlt = 1.0 / unitLen
        val maxScale = BuildingShadowMath.MAX_SHADOW_LENGTH_METERS / unitLen

        fun toX(lng: Double): Float = ((lng - bounds.west) * scaleX).toFloat()
        fun toY(lat: Double): Float = ((northMerc - BuildingShadowMath.latToMercatorY(lat)) * scaleY).toFloat()

        for (b in buildings) {
            var slopeFactor = 1.0
            if (elevationSampler != null) {
                val cLng = (b.minLng + b.maxLng) * 0.5
                val cLat = (b.minLat + b.maxLat) * 0.5
                val baseTop = b.heightMeters.coerceAtMost(maxScale)
                val flatDist = baseTop * unitLen
                if (flatDist > 0.5) {
                    val e0 = elevationSampler(cLng, cLat)
                    val eTip = if (e0 != null && e0.isFinite()) {
                        elevationSampler(cLng + unitOffset.dLng * baseTop, cLat + unitOffset.dLat * baseTop)
                    } else {
                        null
                    }
                    if (e0 != null && eTip != null && e0.isFinite() && eTip.isFinite()) {
                        val slopeDown = (e0 - eTip) / flatDist
                        val denom = (tanAlt - slopeDown).coerceAtLeast(tanAlt * 0.35)
                        slopeFactor = (tanAlt / denom).coerceIn(0.3, 3.0)
                    }
                }
            }

            val topScale = (b.heightMeters * slopeFactor).coerceAtMost(maxScale)
            val topDLng = unitOffset.dLng * topScale
            val topDLat = unitOffset.dLat * topScale

            val baseScale = (b.minHeightMeters * slopeFactor).coerceAtMost(maxScale)
            val baseDLng = unitOffset.dLng * baseScale
            val baseDLat = unitOffset.dLat * baseScale

            // Fast bounding-box cull (footprint + projected shadow union vs overlay bounds)
            val shadowMinLng = minOf(b.minLng + baseDLng, b.minLng + topDLng)
            val shadowMaxLng = maxOf(b.maxLng + baseDLng, b.maxLng + topDLng)
            val shadowMinLat = minOf(b.minLat + baseDLat, b.minLat + topDLat)
            val shadowMaxLat = maxOf(b.maxLat + baseDLat, b.maxLat + topDLat)
            if (shadowMaxLng < bounds.west || shadowMinLng > bounds.east ||
                shadowMaxLat < bounds.south || shadowMinLat > bounds.north
            ) {
                continue
            }

            for (ring in b.rings) {
                val n = ring.size
                if (n < 3) continue

                // 1. Shifted roof polygon
                path.rewind()
                for (i in 0 until n) {
                    val p = ring[i]
                    val x = toX(p.lng + topDLng)
                    val y = toY(p.lat + topDLat)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                canvas.drawPath(path, shadowPaint)

                // 2. Vertical wall cast-shadow quads connecting base ring to shifted roof ring
                for (i in 0 until n) {
                    val p0 = ring[i]
                    val p1 = ring[(i + 1) % n]
                    path.rewind()
                    path.moveTo(toX(p0.lng + baseDLng), toY(p0.lat + baseDLat))
                    path.lineTo(toX(p1.lng + baseDLng), toY(p1.lat + baseDLat))
                    path.lineTo(toX(p1.lng + topDLng), toY(p1.lat + topDLat))
                    path.lineTo(toX(p0.lng + topDLng), toY(p0.lat + topDLat))
                    path.close()
                    canvas.drawPath(path, shadowPaint)
                }
            }
        }

        return bitmap
    }

    fun dispose() {
        if (!bitmap.isRecycled) {
            bitmap.recycle()
        }
    }

    private fun extractRingsWithHoles(
        geometry: com.mapbox.geojson.Geometry?,
    ): Pair<List<List<GeoPoint>>, List<List<List<GeoPoint>>>> {
        return when (geometry) {
            is Polygon -> {
                val allRings = geometry.coordinates()
                val outer = allRings.firstOrNull()?.toGeoPoints()
                if (outer != null && outer.size >= 3) {
                    val holes = allRings.drop(1).mapNotNull { ring ->
                        ring.toGeoPoints().takeIf { it.size >= 3 }
                    }
                    listOf(outer) to listOf(holes)
                } else {
                    emptyList<List<GeoPoint>>() to emptyList()
                }
            }
            is MultiPolygon -> {
                val outers = ArrayList<List<GeoPoint>>()
                val holesList = ArrayList<List<List<GeoPoint>>>()
                for (polyRings in geometry.coordinates()) {
                    val outer = polyRings.firstOrNull()?.toGeoPoints()
                    if (outer != null && outer.size >= 3) {
                        outers.add(outer)
                        holesList.add(
                            polyRings.drop(1).mapNotNull { ring ->
                                ring.toGeoPoints().takeIf { it.size >= 3 }
                            },
                        )
                    }
                }
                outers to holesList
            }
            else -> emptyList<List<GeoPoint>>() to emptyList()
        }
    }

    private fun List<Point>.toGeoPoints(): List<GeoPoint> {
        val count = if (size > 1 && first() == last()) size - 1 else size
        val pts = ArrayList<GeoPoint>(count)
        for (i in 0 until count) {
            val p = this[i]
            pts.add(GeoPoint(lng = p.longitude(), lat = p.latitude()))
        }
        return pts
    }
}

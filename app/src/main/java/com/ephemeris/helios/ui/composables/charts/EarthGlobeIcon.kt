package com.ephemeris.helios.ui.composables.charts

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.createBitmap
import com.ephemeris.helios.R
import com.ephemeris.helios.utils.calc.SolarEphemeris
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Mean obliquity of the ecliptic (J2000.0, degrees). */
internal const val EARTH_OBLIQUITY_DEG = 23.439291

/**
 * Astronomical orientation of Earth for rendering the fully-lit rotating globe icon.
 *
 * Coordinate convention (Sun-facing / subsolar view of Earth's sunlit hemisphere, matching
 * NASA DSCOVR EPIC with Ecliptic North up `+Y` and the viewer along the Earth→Sun line `+Z`):
 * - [centralLongitudeDeg] is the subsolar meridian facing the center of the globe (`12:00 UTC` = `0°`,
 *   decreasing by `15°/hour` so Earth's continents drift smoothly West→East / left→right as time advances).
 * - [solarLongitudeDeg] is the Sun's true geocentric ecliptic longitude (`0°` = March Equinox,
 *   `90°` = June Solstice, `180°` = September Equinox, `270°` = December Solstice).
 * - ([northPoleX], [northPoleY], [northPoleZ]) is Earth's North Pole unit vector in screen space:
 *   - **June Solstice** (`90°`): North Pole / Arctic tilts `+23.44°` toward the viewer (Northern Summer;
 *     Antarctica hidden in polar night).
 *   - **December Solstice** (`270°`): South Pole / Antarctica tilts `+23.44°` toward the viewer (Southern
 *     Summer; Arctic hidden in polar night).
 *   - **March / September Equinoxes** (`0°` / `180°`): Equator centered (`northPoleZ = 0`), spin axis
 *     tilted `±23.44°` sideways in-plane relative to Ecliptic North.
 */
@Immutable
data class EarthGlobeOrientation(
    val centralLongitudeDeg: Double,
    val solarLongitudeDeg: Double,
    val northPoleX: Double,
    val northPoleY: Double,
    val northPoleZ: Double,
) {
    /**
     * Clockwise screen-plane axial tilt of Earth's North Pole from vertical up (degrees):
     * `+23.44°` at March Equinox, `0°` at Solstices (where the axis nods `±23.44°` toward/away
     * from the Sun/viewer), and `-23.44°` at September Equinox.
     */
    val inPlaneTiltDeg: Double
        get() = Math.toDegrees(atan2(northPoleX, northPoleY))
}

/**
 * Computes Earth's live UTC spin meridian and live seasonal 3D axial tilt for [time].
 */
fun computeEarthGlobeOrientation(time: ZonedDateTime): EarthGlobeOrientation =
    computeEarthGlobeOrientation(time.toInstant().toEpochMilli())

/**
 * Computes Earth's live UTC spin meridian and live seasonal 3D axial tilt for UTC [epochMillis].
 */
fun computeEarthGlobeOrientation(epochMillis: Long): EarthGlobeOrientation {
    val msInDay = ((epochMillis % 86_400_000L) + 86_400_000L) % 86_400_000L
    val utcHours = msInDay / 3_600_000.0
    // At 12:00 UTC the Prime Meridian (0°) faces center; as UTC advances, central longitude
    // moves westward so continents visibly rotate left -> right (West -> East).
    val centralLonDeg = normalizeSignedDegrees((12.0 - utcHours) * 15.0)
    val solarLonDeg = SolarEphemeris.calculateSolarLongitudeDeg(epochMillis)

    val epsRad = Math.toRadians(EARTH_OBLIQUITY_DEG)
    val lamRad = Math.toRadians(solarLonDeg)
    val sinEps = sin(epsRad)
    // Projection of fixed inertial North Pole (0, sin ε, cos ε) onto the subsolar camera frame
    // (+Z toward Sun, +Y Ecliptic North, +X right-handed = +Y × +Z):
    val nx = sinEps * cos(lamRad)
    val ny = cos(epsRad)
    val nz = sinEps * sin(lamRad)

    return EarthGlobeOrientation(
        centralLongitudeDeg = centralLonDeg,
        solarLongitudeDeg = solarLonDeg,
        northPoleX = nx,
        northPoleY = ny,
        northPoleZ = nz,
    )
}

private fun normalizeSignedDegrees(deg: Double): Double {
    var d = ((deg + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
    if (d == -180.0) d = 180.0
    return d
}

// =========================================================================
// Fast Zero-Allocation Orthographic Sphere Projector (72x72 cached bitmap)
// =========================================================================

private const val GLOBE_RENDER_SIZE = 72
private const val GLOBE_SPHERE_RADIUS = 35.0f // Leaves 1px transparent AA margin on all sides

private class EarthSurfaceMap(
    val width: Int,
    val height: Int,
    val pixels: IntArray,
)

private object EarthSurfaceMapCache {
    @Volatile
    private var cached: EarthSurfaceMap? = null

    fun get(resources: Resources): EarthSurfaceMap? {
        cached?.let { return it }
        return synchronized(this) {
            cached?.let { return it }
            val opts = BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = BitmapFactory.decodeResource(
                resources,
                R.drawable.earth_surface_map,
                opts,
            ) ?: return null
            val w = bitmap.width
            val h = bitmap.height
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            bitmap.recycle()
            EarthSurfaceMap(w, h, pixels).also { cached = it }
        }
    }
}

/**
 * Precomputed unit-sphere pixel geometry for every active pixel inside the `72×72` globe disc
 * (~3,950 pixels). Computing this once eliminates `sqrt`, `pow`, and dead corner loops on every update.
 */
private object EarthSphereLut {
    val count: Int
    val pixelIndex: IntArray
    val sx: FloatArray
    val sy: FloatArray
    val sz: FloatArray
    val alphaShift24: IntArray
    val surfaceScale: FloatArray
    val atmoR: FloatArray
    val atmoG: FloatArray
    val atmoB: FloatArray

    init {
        val total = GLOBE_RENDER_SIZE * GLOBE_RENDER_SIZE
        val tmpIdx = IntArray(total)
        val tmpSx = FloatArray(total)
        val tmpSy = FloatArray(total)
        val tmpSz = FloatArray(total)
        val tmpAlpha = IntArray(total)
        val tmpScale = FloatArray(total)
        val tmpAtmoR = FloatArray(total)
        val tmpAtmoG = FloatArray(total)
        val tmpAtmoB = FloatArray(total)

        val center = (GLOBE_RENDER_SIZE - 1) * 0.5f
        val invR = 1f / GLOBE_SPHERE_RADIUS
        var n = 0

        for (y in 0 until GLOBE_RENDER_SIZE) {
            val py = -(y - center) * invR // +Y up
            for (x in 0 until GLOBE_RENDER_SIZE) {
                val px = (x - center) * invR
                val r2 = px * px + py * py
                val dist = sqrt(r2)
                val edgeAlphaF = ((1f - dist) * GLOBE_SPHERE_RADIUS + 0.5f).coerceIn(0f, 1f)
                if (edgeAlphaF <= 0f) continue

                var ux = px
                var uy = py
                var ur2 = r2
                if (ur2 > 0.9998f) {
                    val s = 0.9999f / dist
                    ux *= s
                    uy *= s
                    ur2 = ux * ux + uy * uy
                }
                val uz = sqrt((1f - ur2).coerceAtLeast(0f))

                // Fully lit sphere with just a subtle 11% spherical limb curvature + soft atmospheric sheen
                val limbShade = (0.89 + 0.11 * uz.toDouble().pow(0.55)).toFloat()
                val atmo = ((1.0 - uz.toDouble()).pow(3.2) * 0.24).toFloat()

                tmpIdx[n] = y * GLOBE_RENDER_SIZE + x
                tmpSx[n] = ux
                tmpSy[n] = uy
                tmpSz[n] = uz
                tmpAlpha[n] = (edgeAlphaF * 255f).roundToInt().coerceIn(0, 255) shl 24
                tmpScale[n] = limbShade * (1f - atmo)
                tmpAtmoR[n] = 135f * atmo
                tmpAtmoG[n] = 205f * atmo
                tmpAtmoB[n] = 255f * atmo
                n++
            }
        }

        count = n
        pixelIndex = tmpIdx.copyOf(n)
        sx = tmpSx.copyOf(n)
        sy = tmpSy.copyOf(n)
        sz = tmpSz.copyOf(n)
        alphaShift24 = tmpAlpha.copyOf(n)
        surfaceScale = tmpScale.copyOf(n)
        atmoR = tmpAtmoR.copyOf(n)
        atmoG = tmpAtmoG.copyOf(n)
        atmoB = tmpAtmoB.copyOf(n)
    }
}

/**
 * Stateful ping-pong renderer that projects [EarthSurfaceMap] onto a `72×72` `ImageBitmap`
 * without per-frame bitmap allocations. Re-renders only when the quantized UTC spin (`0.5°` = 2 min)
 * or seasonal solar longitude (`0.5°` ≈ 12 h) changes.
 */
private class EarthGlobeRenderer {
    private val buffers = Array(2) {
        createBitmap(GLOBE_RENDER_SIZE, GLOBE_RENDER_SIZE, Bitmap.Config.ARGB_8888)
    }
    private val scratchPixels = IntArray(GLOBE_RENDER_SIZE * GLOBE_RENDER_SIZE)
    private var slot = 0
    private var lastSpinBucket = Int.MIN_VALUE
    private var lastSolarBucket = Int.MIN_VALUE
    private var cachedImage: ImageBitmap? = null

    fun render(map: EarthSurfaceMap, orientation: EarthGlobeOrientation): ImageBitmap {
        val spinBucket = (orientation.centralLongitudeDeg * 2.0).roundToInt()
        val solarBucket = (orientation.solarLongitudeDeg * 2.0).roundToInt()
        val existing = cachedImage
        if (existing != null && spinBucket == lastSpinBucket && solarBucket == lastSolarBucket) {
            return existing
        }

        val nx = orientation.northPoleX.toFloat()
        val ny = orientation.northPoleY.toFloat()
        val nz = orientation.northPoleZ.toFloat()

        // Front equatorial vector M0 = normalize((0, 0, 1) - nz * N)
        var m0x = -nz * nx
        var m0y = -nz * ny
        var m0z = 1f - nz * nz
        val mInvLen = 1f / sqrt(m0x * m0x + m0y * m0y + m0z * m0z)
        m0x *= mInvLen
        m0y *= mInvLen
        m0z *= mInvLen

        // East equatorial vector E0 = N x M0
        val e0x = ny * m0z - nz * m0y
        val e0y = nz * m0x - nx * m0z
        val e0z = nx * m0y - ny * m0x

        val centerLonRad = Math.toRadians(orientation.centralLongitudeDeg)
        val mw = map.width
        val mh = map.height
        val mhMax = mh - 1
        val mapPixels = map.pixels
        val invTwoPi = 1.0 / (2.0 * PI)
        val invPi = 1.0 / PI

        val count = EarthSphereLut.count
        val idxArr = EarthSphereLut.pixelIndex
        val sxArr = EarthSphereLut.sx
        val syArr = EarthSphereLut.sy
        val szArr = EarthSphereLut.sz
        val alphaArr = EarthSphereLut.alphaShift24
        val scaleArr = EarthSphereLut.surfaceScale
        val atmoRArr = EarthSphereLut.atmoR
        val atmoGArr = EarthSphereLut.atmoG
        val atmoBArr = EarthSphereLut.atmoB

        val out = scratchPixels
        for (i in 0 until count) {
            val ux = sxArr[i]
            val uy = syArr[i]
            val uz = szArr[i]

            val sinLat = (ux * nx + uy * ny + uz * nz).coerceIn(-1f, 1f).toDouble()
            val lat = asin(sinLat)
            val pEast = (ux * e0x + uy * e0y + uz * e0z).toDouble()
            val pFront = (ux * m0x + uy * m0y + uz * m0z).toDouble()
            var lon = centerLonRad + atan2(pEast, pFront)
            if (lon > PI) lon -= 2.0 * PI else if (lon < -PI) lon += 2.0 * PI

            val u = (lon * invTwoPi + 0.5) * mw - 0.5
            val v = (0.5 - lat * invPi) * mh - 0.5

            val uFloor = floor(u)
            val fx = (u - uFloor).toFloat()
            var x0 = uFloor.toInt() % mw
            if (x0 < 0) x0 += mw
            val x1 = if (x0 + 1 < mw) x0 + 1 else 0

            val vFloor = floor(v)
            val fy = (v - vFloor).toFloat().coerceIn(0f, 1f)
            val y0 = vFloor.toInt().coerceIn(0, mhMax)
            val y1 = if (y0 + 1 <= mhMax) y0 + 1 else mhMax

            val row0 = y0 * mw
            val row1 = y1 * mw
            val c00 = mapPixels[row0 + x0]
            val c10 = mapPixels[row0 + x1]
            val c01 = mapPixels[row1 + x0]
            val c11 = mapPixels[row1 + x1]

            val oneMinusFx = 1f - fx
            val oneMinusFy = 1f - fy
            val w00 = oneMinusFx * oneMinusFy
            val w10 = fx * oneMinusFy
            val w01 = oneMinusFx * fy
            val w11 = fx * fy

            val r = ((c00 ushr 16) and 0xFF) * w00 +
                ((c10 ushr 16) and 0xFF) * w10 +
                ((c01 ushr 16) and 0xFF) * w01 +
                ((c11 ushr 16) and 0xFF) * w11
            val g = ((c00 ushr 8) and 0xFF) * w00 +
                ((c10 ushr 8) and 0xFF) * w10 +
                ((c01 ushr 8) and 0xFF) * w01 +
                ((c11 ushr 8) and 0xFF) * w11
            val b = (c00 and 0xFF) * w00 +
                (c10 and 0xFF) * w10 +
                (c01 and 0xFF) * w01 +
                (c11 and 0xFF) * w11

            val s = scaleArr[i]
            val ir = (r * s + atmoRArr[i]).toInt().coerceIn(0, 255)
            val ig = (g * s + atmoGArr[i]).toInt().coerceIn(0, 255)
            val ib = (b * s + atmoBArr[i]).toInt().coerceIn(0, 255)

            out[idxArr[i]] = alphaArr[i] or (ir shl 16) or (ig shl 8) or ib
        }

        slot = 1 - slot
        val target = buffers[slot]
        target.setPixels(out, 0, GLOBE_RENDER_SIZE, 0, 0, GLOBE_RENDER_SIZE, GLOBE_RENDER_SIZE)
        val image = target.asImageBitmap()
        lastSpinBucket = spinBucket
        lastSolarBucket = solarBucket
        cachedImage = image
        return image
    }
}

/**
 * Remembers a live-rotating, seasonally tilted orthographic Earth globe [ImageBitmap] synced
 * with [currentTime]. Updates only when Earth's UTC spin changes by ≥0.5° (2 minutes) or seasonal
 * solar longitude changes by ≥0.5° (~12 hours), with zero idle cost and zero per-frame allocations.
 */
@Composable
fun rememberEarthGlobeBitmap(currentTime: ZonedDateTime): ImageBitmap? {
    val resources = LocalResources.current
    val surfaceMap = remember(resources) { EarthSurfaceMapCache.get(resources) } ?: return null
    val renderer = remember { EarthGlobeRenderer() }
    val orientation = computeEarthGlobeOrientation(currentTime)
    return renderer.render(surfaceMap, orientation)
}

/**
 * Draws the borderless, fully-lit rotating Earth globe centered at [center] with visual disc
 * radius [radius]. Matches the clean borderless style of the Sun and Moon icons.
 */
fun DrawScope.drawEarthGlobe(
    center: Offset,
    radius: Float,
    globeBitmap: ImageBitmap?,
) {
    if (globeBitmap == null) {
        drawCircle(
            color = Color(0xFF2582D6),
            radius = radius,
            center = center,
        )
        return
    }
    // Scale bitmap so the sphere limb (radius 35px inside 72px) aligns exactly with [radius]
    val drawDiameter = radius * 2f * (GLOBE_RENDER_SIZE / (2f * GLOBE_SPHERE_RADIUS))
    val dstSizePx = drawDiameter.roundToInt().coerceAtLeast(1)
    val leftPx = (center.x - dstSizePx / 2f).roundToInt()
    val topPx = (center.y - dstSizePx / 2f).roundToInt()
    drawImage(
        image = globeBitmap,
        dstOffset = IntOffset(leftPx, topPx),
        dstSize = IntSize(dstSizePx, dstSizePx),
        filterQuality = FilterQuality.High,
    )
}

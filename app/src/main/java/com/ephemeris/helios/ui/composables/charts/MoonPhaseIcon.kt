package com.ephemeris.helios.ui.composables.charts

import androidx.core.graphics.createBitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.ephemeris.helios.ui.theme.ChartAlphas
import com.ephemeris.helios.ui.theme.LocalCustomColors
import com.ephemeris.helios.utils.calc.MoonMetrics
import com.ephemeris.helios.utils.location.Coordinates
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Visual parameters describing the Moon's illuminated disc as seen by the observer.
 *
 * @property illuminationFraction Illuminated fraction of the lunar disc in `[0f, 1f]`
 *   (`0f` = New Moon, `0.5f` = Quarter, `1f` = Full Moon).
 * @property isWaxing `true` from New Moon to Full Moon, `false` from Full Moon to New Moon.
 * @property isSouthernHemisphere Flips the illuminated limb horizontally for Southern Hemisphere observers
 *   (Northern: waxing = right lit, waning = left lit; Southern: waxing = left lit, waning = right lit).
 * @property brightLimbZenithAngleDeg Optional bright-limb position angle relative to local zenith
 *   (`χ - q`, degrees CCW from vertical-up). Used only when real-life sky tilt is enabled (charts).
 */
@Immutable
data class MoonPhaseAppearance(
    val illuminationFraction: Float,
    val isWaxing: Boolean,
    val isSouthernHemisphere: Boolean = false,
    val brightLimbZenithAngleDeg: Float? = null,
) {
    companion object {
        val Full = MoonPhaseAppearance(illuminationFraction = 1f, isWaxing = true)

        fun from(
            metrics: MoonMetrics.LunarMetricsResult,
            coordinates: Coordinates? = null,
        ): MoonPhaseAppearance = MoonPhaseAppearance(
            illuminationFraction = (metrics.illuminationPercent / 100.0).toFloat().coerceIn(0f, 1f),
            isWaxing = metrics.isWaxing,
            isSouthernHemisphere = (coordinates?.latitude ?: 0.0) < 0.0,
            brightLimbZenithAngleDeg = metrics.brightLimbZenithAngleDeg
                .takeIf { it.isFinite() }
                ?.toFloat(),
        )
    }
}

/**
 * Draws an astronomically accurate Moon phase disc centered in `[0, iconSize] × [0, iconSize]`,
 * rendering a cached photorealistic lunar surface texture (selenographic maria, ray craters,
 * highland micro-relief, and spherical limb shading) strictly inside the illuminated portion.
 *
 * - **New Moon (`0%`)**: unlit disc with circular border.
 * - **Full Moon (`100%`)**: complete illuminated lunar disc with circular border.
 * - **Intermediate phases (`0%..100%`)**: orthographic semi-elliptical terminator whose filled area
 *   equals `illuminationFraction` of the disc area, oriented to the lit limb for waxing vs. waning
 *   (and observer hemisphere or live sky tilt).
 */
fun DrawScope.drawMoonPhaseIcon(
    iconSize: Float,
    phase: MoonPhaseAppearance,
    @Suppress("UNUSED_PARAMETER") fillColor: Color,
    borderColor: Color,
    backgroundColor: Color = Color.Transparent,
    isDimmed: Boolean = false,
    reusablePath: Path = Path(),
    outerRadiusRatio: Float = 10f / 24f,
    strokeWidthPx: Float = iconSize * (1.75f / 24f),
    applyRealLifeTilt: Boolean = false,
    overlayScrimColor: Color = Color.Transparent,
) {
    val cx = iconSize / 2f
    val cy = iconSize / 2f
    val center = Offset(cx, cy)

    // Default matches Material 24dp icon optical disc diameter (20dp / 24dp) and Sun border stroke weight
    val outerRadius = iconSize * outerRadiusRatio
    val strokeWidth = strokeWidthPx
    val radius = (outerRadius - (strokeWidth / 2f)).coerceAtLeast(0.5f)

    val alphaScale = if (isDimmed) ChartAlphas.ICON_BELOW_HORIZON else 1f
    val effectiveBorder = borderColor.copy(alpha = borderColor.alpha * alphaScale)
    val f = phase.illuminationFraction.coerceIn(0f, 1f)

    // Unlit disc background fill so New Moon and dark limbs remain clearly visible (especially in dark mode)
    if (f < 0.999f && backgroundColor != Color.Transparent) {
        drawCircle(
            color = backgroundColor.copy(alpha = backgroundColor.alpha * alphaScale),
            radius = radius,
            center = center,
        )
    }

    val outerRect = Rect(
        left = cx - radius,
        top = cy - radius,
        right = cx + radius,
        bottom = cy + radius,
    )

    when {
        f >= 0.999f -> {
            val tiltZenithAngle = if (applyRealLifeTilt) phase.brightLimbZenithAngleDeg else null
            val rotationDegrees = when {
                tiltZenithAngle != null -> -tiltZenithAngle - 90f
                phase.isSouthernHemisphere -> 180f
                else -> 0f
            }
            reusablePath.reset()
            reusablePath.addOval(outerRect)
            if (rotationDegrees != 0f) {
                rotate(degrees = rotationDegrees, pivot = center) {
                    clipPath(reusablePath) {
                        drawLunarSurfaceTexture(cx = cx, cy = cy, radius = radius, alpha = alphaScale)
                    }
                }
            } else {
                clipPath(reusablePath) {
                    drawLunarSurfaceTexture(cx = cx, cy = cy, radius = radius, alpha = alphaScale)
                }
            }
        }

        f > 0.001f -> {
            val tiltZenithAngle = if (applyRealLifeTilt) phase.brightLimbZenithAngleDeg else null
            // When real-life sky tilt is active, draw a canonical right-lit phase and rotate
            // clockwise by `(-zenithAngleCCW - 90°)` so the bright limb points at the exact
            // observed angle relative to local zenith (handling rising, transit, setting, and
            // hemisphere automatically). Otherwise keep the upright hemisphere-aware orientation.
            val litOnRight = if (tiltZenithAngle != null) {
                true
            } else {
                phase.isWaxing xor phase.isSouthernHemisphere
            }
            val rotationDegrees = if (tiltZenithAngle != null) {
                -tiltZenithAngle - 90f
            } else {
                0f
            }
            val outerSweep = if (litOnRight) 180f else -180f
            val rx = radius * abs(2f * f - 1f)

            reusablePath.reset()
            // 1. Lit outer limb from top pole (-90°) to bottom pole (+90°)
            reusablePath.arcTo(
                rect = outerRect,
                startAngleDegrees = -90f,
                sweepAngleDegrees = outerSweep,
                forceMoveTo = true,
            )
            // 2. Return from bottom pole (+90°) to top pole (-90°) along the terminator
            if (rx < 0.25f) {
                // Quarter Moon: straight vertical terminator
                reusablePath.lineTo(cx, cy - radius)
            } else {
                val terminatorRect = Rect(
                    left = cx - rx,
                    top = cy - radius,
                    right = cx + rx,
                    bottom = cy + radius,
                )
                val terminatorSweep = if (f > 0.5f) outerSweep else -outerSweep
                reusablePath.arcTo(
                    rect = terminatorRect,
                    startAngleDegrees = 90f,
                    sweepAngleDegrees = terminatorSweep,
                    forceMoveTo = false,
                )
            }
            reusablePath.close()

            if (rotationDegrees != 0f) {
                rotate(degrees = rotationDegrees, pivot = center) {
                    clipPath(reusablePath) {
                        drawLunarSurfaceTexture(cx = cx, cy = cy, radius = radius, alpha = alphaScale)
                    }
                }
            } else {
                val surfaceFlip = if (phase.isSouthernHemisphere) 180f else 0f
                clipPath(reusablePath) {
                    if (surfaceFlip != 0f) {
                        rotate(degrees = surfaceFlip, pivot = center) {
                            drawLunarSurfaceTexture(cx = cx, cy = cy, radius = radius, alpha = alphaScale)
                        }
                    } else {
                        drawLunarSurfaceTexture(cx = cx, cy = cy, radius = radius, alpha = alphaScale)
                    }
                }
            }
        }
    }

    // Optional scrim overlay (used by the large Illumination tile so foreground text stays legible)
    if (overlayScrimColor != Color.Transparent) {
        drawCircle(
            color = overlayScrimColor,
            radius = radius,
            center = center,
        )
    }

    // Circular border is always drawn (both New Moon and Full Moon, above and below horizon)
    drawCircle(
        color = effectiveBorder,
        radius = radius,
        center = center,
        style = Stroke(width = strokeWidth),
    )
}

private fun DrawScope.drawLunarSurfaceTexture(
    cx: Float,
    cy: Float,
    radius: Float,
    alpha: Float,
) {
    val bmp = LunarTextureCache.bitmap
    val left = (cx - radius).roundToInt()
    val top = (cy - radius).roundToInt()
    val diameter = (radius * 2f).roundToInt().coerceAtLeast(1)
    drawImage(
        image = bmp,
        dstOffset = IntOffset(left, top),
        dstSize = IntSize(diameter, diameter),
        alpha = alpha,
        filterQuality = FilterQuality.High,
    )
}

/**
 * Generates and caches a single 256×256 photorealistic near-side lunar texture once per process
 * (~6ms one-time CPU synthesis, ~256 KB RAM) so every Moon icon blit is a single GPU texture draw.
 * Features are projected onto a 3D hemisphere so maria, craters, and regolith naturally foreshorten
 * toward the limb just like telescopic lunar photography.
 */
private object LunarTextureCache {
    private const val SIZE = 256

    private data class MareBasin(
        val x: Float,
        val y: Float,
        val rx: Float,
        val ry: Float,
        val angleDeg: Float,
        val depth: Float,
        val blueTint: Float = 0f,
    )

    private data class MicroCrater(
        val x: Float,
        val y: Float,
        val r: Float,
        val depth: Float,
        val rimBright: Float,
    )

    // Selenographic near-side maria in spherical-projected disc coordinates
    private val MARIA = listOf(
        // Oceanus Procellarum (broad western sea, broken into organic lobes)
        MareBasin(x = -0.58f, y = -0.18f, rx = 0.30f, ry = 0.36f, angleDeg = -16f, depth = 0.31f, blueTint = 0.03f),
        MareBasin(x = -0.46f, y = 0.14f, rx = 0.26f, ry = 0.25f, angleDeg = 18f, depth = 0.26f, blueTint = 0.02f),
        // Mare Imbrium (iconic large NW circular basin)
        MareBasin(x = -0.24f, y = -0.35f, rx = 0.31f, ry = 0.28f, angleDeg = -6f, depth = 0.33f, blueTint = 0.015f),
        // Sinus Iridum bay along NW rim of Imbrium
        MareBasin(x = -0.46f, y = -0.54f, rx = 0.13f, ry = 0.11f, angleDeg = -30f, depth = 0.27f),
        // Mare Frigoris (soft northern band — wide & gentle so it never looks like a hard stripe)
        MareBasin(x = -0.08f, y = -0.73f, rx = 0.44f, ry = 0.11f, angleDeg = -5f, depth = 0.22f),
        // Mare Serenitatis (upper-right rounded sea)
        MareBasin(x = 0.21f, y = -0.34f, rx = 0.22f, ry = 0.22f, angleDeg = 10f, depth = 0.33f, blueTint = 0.015f),
        // Mare Tranquillitatis (rich titanium-tinted eastern sea)
        MareBasin(x = 0.38f, y = -0.04f, rx = 0.26f, ry = 0.21f, angleDeg = -20f, depth = 0.36f, blueTint = 0.055f),
        // Mare Vaporum & Sinus Medii (soft central transition)
        MareBasin(x = 0.04f, y = -0.14f, rx = 0.15f, ry = 0.12f, angleDeg = 8f, depth = 0.23f),
        // Mare Fecunditatis (SE lobe)
        MareBasin(x = 0.61f, y = 0.14f, rx = 0.17f, ry = 0.21f, angleDeg = 12f, depth = 0.31f, blueTint = 0.03f),
        // Mare Nectaris (smaller SE basin)
        MareBasin(x = 0.38f, y = 0.25f, rx = 0.14f, ry = 0.14f, angleDeg = 0f, depth = 0.29f),
        // Mare Crisium (iconic isolated oval near NE limb)
        MareBasin(x = 0.74f, y = -0.24f, rx = 0.13f, ry = 0.16f, angleDeg = 10f, depth = 0.36f, blueTint = 0.04f),
        // Mare Nubium (south-west basin)
        MareBasin(x = -0.22f, y = 0.32f, rx = 0.25f, ry = 0.17f, angleDeg = 12f, depth = 0.27f),
        // Mare Humorum (far SW small circular sea)
        MareBasin(x = -0.52f, y = 0.38f, rx = 0.13f, ry = 0.12f, angleDeg = 0f, depth = 0.31f),
    )

    // Bright highland ranges separating maria (Apennines, Caucasus, Alps, southern highlands)
    private val HIGHLAND_RIDGES = listOf(
        // Montes Apenninus + Haemus separating Imbrium & Serenitatis/Vaporum
        MareBasin(x = -0.01f, y = -0.24f, rx = 0.10f, ry = 0.20f, angleDeg = 32f, depth = 0.14f),
        // Montes Alpes / northern highland bridge
        MareBasin(x = 0.01f, y = -0.56f, rx = 0.15f, ry = 0.08f, angleDeg = -18f, depth = 0.12f),
        // Bright highland strip separating Crisium from Tranquillitatis/Fecunditatis
        MareBasin(x = 0.58f, y = -0.20f, rx = 0.07f, ry = 0.19f, angleDeg = 14f, depth = 0.16f),
    )

    private val CRATERS: List<MicroCrater> = buildList {
        // Prominent named ray & highland craters (kept realistic in scale, never sticker-like)
        add(MicroCrater(x = -0.13f, y = 0.67f, r = 0.046f, depth = 0.08f, rimBright = 0.19f)) // Tycho
        add(MicroCrater(x = -0.29f, y = -0.07f, r = 0.044f, depth = 0.07f, rimBright = 0.17f)) // Copernicus
        add(MicroCrater(x = -0.55f, y = -0.09f, r = 0.026f, depth = 0.06f, rimBright = 0.15f)) // Kepler
        add(MicroCrater(x = -0.64f, y = -0.35f, r = 0.024f, depth = 0.05f, rimBright = 0.20f)) // Aristarchus
        add(MicroCrater(x = -0.14f, y = -0.75f, r = 0.036f, depth = 0.15f, rimBright = 0.07f)) // Plato (dark floor)
        add(MicroCrater(x = 0.06f, y = 0.80f, r = 0.056f, depth = 0.09f, rimBright = 0.07f))  // Clavius
        add(MicroCrater(x = 0.43f, y = 0.39f, r = 0.038f, depth = 0.08f, rimBright = 0.09f))  // Theophilus
        add(MicroCrater(x = 0.23f, y = 0.58f, r = 0.040f, depth = 0.08f, rimBright = 0.08f))
        add(MicroCrater(x = -0.35f, y = 0.64f, r = 0.038f, depth = 0.08f, rimBright = 0.08f))
        add(MicroCrater(x = 0.08f, y = 0.43f, r = 0.034f, depth = 0.07f, rimBright = 0.07f))
        add(MicroCrater(x = -0.04f, y = 0.25f, r = 0.038f, depth = 0.08f, rimBright = 0.06f)) // Ptolemaeus
        add(MicroCrater(x = 0.54f, y = -0.54f, r = 0.034f, depth = 0.07f, rimBright = 0.08f))
        add(MicroCrater(x = 0.31f, y = -0.68f, r = 0.032f, depth = 0.07f, rimBright = 0.07f))
        add(MicroCrater(x = 0.75f, y = 0.35f, r = 0.034f, depth = 0.07f, rimBright = 0.07f))

        // Deterministic fine highland & mare micro-craters for rich telescopic grain
        var seed = 0x5EED1234L
        fun nextFloat(): Float {
            seed = (seed * 6364136223846793005L + 1442695040888963407L)
            return ((seed ushr 40).toInt() and 0xFFFFFF) / 16777216f
        }
        repeat(80) {
            val angle = nextFloat() * 2f * PI.toFloat()
            val rad = sqrt(nextFloat()) * 0.94f
            val cx = cos(angle) * rad
            val cy = sin(angle) * rad
            val cr = 0.012f + nextFloat() * 0.024f
            add(
                MicroCrater(
                    x = cx,
                    y = cy,
                    r = cr,
                    depth = 0.045f + nextFloat() * 0.045f,
                    rimBright = 0.04f + nextFloat() * 0.055f,
                ),
            )
        }
    }

    val bitmap: ImageBitmap by lazy { generateLunarBitmap() }

    private fun generateLunarBitmap(): ImageBitmap {
        val pixels = IntArray(SIZE * SIZE)
        val half = (SIZE - 1) * 0.5f
        val invHalf = 1f / half

        val cosA = FloatArray(MARIA.size) { i -> cos(Math.toRadians(MARIA[i].angleDeg.toDouble())).toFloat() }
        val sinA = FloatArray(MARIA.size) { i -> sin(Math.toRadians(MARIA[i].angleDeg.toDouble())).toFloat() }
        val ridgeCosA = FloatArray(HIGHLAND_RIDGES.size) { i ->
            cos(Math.toRadians(HIGHLAND_RIDGES[i].angleDeg.toDouble())).toFloat()
        }
        val ridgeSinA = FloatArray(HIGHLAND_RIDGES.size) { i ->
            sin(Math.toRadians(HIGHLAND_RIDGES[i].angleDeg.toDouble())).toFloat()
        }

        for (py in 0 until SIZE) {
            val ny = (py - half) * invHalf
            val rowOffset = py * SIZE
            for (px in 0 until SIZE) {
                val nx = (px - half) * invHalf
                val r2 = nx * nx + ny * ny
                val rRaw = sqrt(r2)
                val r = rRaw.coerceAtMost(0.996f)
                val ux = if (rRaw > 0.996f) nx / rRaw * 0.996f else nx
                val uy = if (rRaw > 0.996f) ny / rRaw * 0.996f else ny

                // Spherical surface projection: gently stretches arc length toward the limb so
                // maria, regolith grain, and craters foreshorten naturally like a 3D sphere.
                val z = sqrt((1f - r * r).coerceAtLeast(0.002f))
                val sphereScale = if (r > 0.001f) {
                    (asin(r) / (PI.toFloat() * 0.5f)) / r
                } else {
                    2f / PI.toFloat()
                }
                // Blend orthographic & spherical coordinates so central maria stay properly scaled
                val projScale = 0.62f + 0.58f * sphereScale
                val sx = ux * projScale
                val sy = uy * projScale

                // 1. Multi-scale fractal regolith (macro highland mottling + mid-scale ejecta + fine grain)
                val nMacro = fbm3(sx * 2.8f + 4.1f, sy * 2.8f + 7.3f)
                val nMid = fbm3(sx * 7.6f + 13.4f, sy * 7.6f + 5.9f)
                val nFine = fbm3(sx * 20.0f + 19.2f, sy * 20.0f + 11.8f)

                // Two-level domain warp gives organic geological coastlines instead of smooth ellipses
                val warpX = (fbm3(sx * 3.8f + 1.7f, sy * 3.8f + 9.2f) - 0.5f) * 0.24f +
                    (nMid - 0.5f) * 0.07f
                val warpY = (fbm3(sx * 3.8f + 8.3f, sy * 3.8f + 2.8f) - 0.5f) * 0.24f +
                    (nFine - 0.5f) * 0.05f
                val wx = sx + warpX
                val wy = sy + warpY

                // Base highland albedo (luminous pale silver-stone, brighter in southern highlands)
                val southHighlandBoost = ((sy + 0.12f) * 0.055f).coerceIn(-0.02f, 0.05f)
                var albedo = 0.875f + southHighlandBoost +
                    (nMacro - 0.5f) * 0.095f +
                    (nMid - 0.5f) * 0.075f +
                    (nFine - 0.5f) * 0.065f
                var blueShift = 0f

                // 2. Smooth Gaussian-feathered basaltic maria (velvety photographic contrast, no hard rings)
                var mareMask = 0f
                var mareBlue = 0f
                for (i in MARIA.indices) {
                    val m = MARIA[i]
                    val dx = wx - m.x
                    val dy = wy - m.y
                    val lx = dx * cosA[i] + dy * sinA[i]
                    val ly = -dx * sinA[i] + dy * cosA[i]
                    val d2 = (lx / m.rx) * (lx / m.rx) + (ly / m.ry) * (ly / m.ry)
                    if (d2 < 2.8f) {
                        // Soft exponential dome breaks up hard circular edges into natural lava plains
                        val falloff = exp(-d2 * 1.38f)
                        val contrib = falloff * m.depth
                        mareMask = mareMask + contrib * (1f - mareMask * 0.85f)
                        mareBlue = maxOf(mareBlue, falloff * m.blueTint)
                    }
                }

                // Bright highland mountain ranges intruding between adjacent maria
                var ridgeMask = 0f
                for (i in HIGHLAND_RIDGES.indices) {
                    val h = HIGHLAND_RIDGES[i]
                    val dx = wx - h.x
                    val dy = wy - h.y
                    val lx = dx * ridgeCosA[i] + dy * ridgeSinA[i]
                    val ly = -dx * ridgeSinA[i] + dy * ridgeCosA[i]
                    val d2 = (lx / h.rx) * (lx / h.rx) + (ly / h.ry) * (ly / h.ry)
                    if (d2 < 2.5f) {
                        ridgeMask = maxOf(ridgeMask, exp(-d2 * 1.5f) * h.depth)
                    }
                }

                val effectiveMare = (mareMask - ridgeMask * 1.15f).coerceIn(0f, 0.34f)
                // Internal basalt mottling so maria show subtle lava flows and wrinkle ridges
                albedo -= effectiveMare * (0.86f + nMid * 0.22f + nFine * 0.12f)
                albedo += ridgeMask * 0.32f
                blueShift += mareBlue * (1f - ridgeMask * 2f).coerceIn(0f, 1f)

                // 3. Feathery radial ejecta ray systems (Tycho, Copernicus, Kepler)
                albedo += evaluateCraterRays(
                    px = sx,
                    py = sy,
                    cx = -0.13f,
                    cy = 0.67f,
                    maxDist = 1.05f,
                    rayFreq = 13f,
                    phaseOffset = 0.35f,
                    strength = 0.135f,
                )
                albedo += evaluateCraterRays(
                    px = sx,
                    py = sy,
                    cx = -0.29f,
                    cy = -0.07f,
                    maxDist = 0.44f,
                    rayFreq = 11f,
                    phaseOffset = 1.85f,
                    strength = 0.105f,
                )
                albedo += evaluateCraterRays(
                    px = sx,
                    py = sy,
                    cx = -0.55f,
                    cy = -0.09f,
                    maxDist = 0.24f,
                    rayFreq = 9f,
                    phaseOffset = 2.6f,
                    strength = 0.08f,
                )

                // 4. Organic craters with noise-broken rims & subtle NW-to-SE directional micro-relief
                val rimJitter = 0.88f + nFine * 0.24f
                for (c in CRATERS) {
                    val dx = sx - c.x
                    val dy = sy - c.y
                    val d = hypot(dx, dy)
                    if (d < c.r * 1.75f) {
                        val nd = d / c.r
                        if (nd < 0.82f) {
                            val directional = (dx * 0.7f + dy * 0.7f) / c.r
                            albedo -= c.depth * (1f - nd * nd * 0.72f) * (0.85f - directional * 0.42f)
                        } else {
                            val rimT = 1f - abs(nd - 1.02f) / 0.73f
                            if (rimT > 0f) {
                                val directional = (-dx * 0.7f - dy * 0.7f) / c.r
                                albedo += c.rimBright * rimT * rimT * rimJitter * (0.80f + directional * 0.25f)
                            }
                        }
                    }
                }

                // 5. Realistic Lommel-Seeliger / lunar opposition limb darkening
                // Real Full Moon stays luminous almost to the edge, then rounds gently at the limb
                val limbShade = 0.77f + 0.23f * z.pow(0.36f)
                val subtleTopLeftLight = (1f - hypot(ux + 0.16f, uy + 0.16f) * 0.08f).coerceIn(0.91f, 1.02f)
                val lum = (albedo * limbShade * subtleTopLeftLight).coerceIn(0.42f, 0.985f)

                // Subtle photographic lunar neutral-ivory for highlands, cool slate-silver for titanium maria
                val red = (lum * (1.012f - blueShift * 0.30f) * 255f).roundToInt().coerceIn(0, 255)
                val green = (lum * (1.000f - blueShift * 0.08f) * 255f).roundToInt().coerceIn(0, 255)
                val blue = (lum * (0.968f + blueShift * 0.48f) * 255f).roundToInt().coerceIn(0, 255)

                pixels[rowOffset + px] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
            }
        }

        val androidBitmap = createBitmap(SIZE, SIZE)
        androidBitmap.setPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        return androidBitmap.asImageBitmap()
    }

    private fun evaluateCraterRays(
        px: Float,
        py: Float,
        cx: Float,
        cy: Float,
        maxDist: Float,
        rayFreq: Float,
        phaseOffset: Float,
        strength: Float,
    ): Float {
        val dx = px - cx
        val dy = py - cy
        val dist = hypot(dx, dy)
        if (dist <= 0.001f || dist >= maxDist) return 0f
        val angle = atan2(dy, dx)
        val angularPattern = 0.5f + 0.5f * sin(angle * rayFreq + phaseOffset) *
            cos(angle * (rayFreq * 0.61f) - phaseOffset * 1.37f)
        val sharpened = angularPattern.pow(3.6f)
        val radialFalloff = exp(-dist * 2.7f / maxDist) * (1f - dist / maxDist)
        return strength * sharpened * radialFalloff
    }

    private fun fbm3(x: Float, y: Float): Float {
        var value = 0f
        var amp = 0.5f
        var freq = 1f
        var norm = 0f
        repeat(3) {
            value += amp * valueNoise(x * freq, y * freq)
            norm += amp
            freq *= 2.07f
            amp *= 0.5f
        }
        return value / norm
    }

    private fun valueNoise(x: Float, y: Float): Float {
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        val fx = x - ix
        val fy = y - iy
        val ux = fx * fx * (3f - 2f * fx)
        val uy = fy * fy * (3f - 2f * fy)

        val v00 = hash2d(ix, iy)
        val v10 = hash2d(ix + 1, iy)
        val v01 = hash2d(ix, iy + 1)
        val v11 = hash2d(ix + 1, iy + 1)

        val nx0 = v00 + (v10 - v00) * ux
        val nx1 = v01 + (v11 - v01) * ux
        return nx0 + (nx1 - nx0) * uy
    }

    private fun hash2d(x: Int, y: Int): Float {
        var h = x * 374761393 + y * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0x7FFFFFFF) / 2147483647f
    }
}

/**
 * Standalone composable rendering the Moon at its exact illumination percentage and waxing/waning orientation.
 */
@Composable
fun MoonPhaseIcon(
    phase: MoonPhaseAppearance,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    fillColor: Color = LocalCustomColors.current.moon,
    borderColor: Color = LocalCustomColors.current.moonBorder,
    backgroundColor: Color = LocalCustomColors.current.moonUnlit,
    isDimmed: Boolean = false,
) {
    val path = remember { Path() }
    Canvas(modifier = modifier.size(size)) {
        drawMoonPhaseIcon(
            iconSize = this.size.minDimension,
            phase = phase,
            fillColor = fillColor,
            borderColor = borderColor,
            backgroundColor = backgroundColor,
            isDimmed = isDimmed,
            reusablePath = path,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun MoonPhaseIconCyclePreview() {
    val phases = listOf(
        MoonPhaseAppearance(0.00f, isWaxing = true),   // New Moon
        MoonPhaseAppearance(0.20f, isWaxing = true),   // Waxing Crescent
        MoonPhaseAppearance(0.50f, isWaxing = true),   // First Quarter
        MoonPhaseAppearance(0.75f, isWaxing = true),   // Waxing Gibbous
        MoonPhaseAppearance(1.00f, isWaxing = true),   // Full Moon
        MoonPhaseAppearance(0.75f, isWaxing = false),  // Waning Gibbous
        MoonPhaseAppearance(0.50f, isWaxing = false),  // Last Quarter
        MoonPhaseAppearance(0.20f, isWaxing = false),  // Waning Crescent
    )
    Column {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .background(Color(0xFFF8F9FF))
                .padding(12.dp),
        ) {
            phases.forEach { phase ->
                MoonPhaseIcon(
                    phase = phase,
                    size = 24.dp,
                    fillColor = Color(0xFFD6E3FF),
                    borderColor = Color(0xFF2962FF),
                    backgroundColor = Color(0xFFE2E6F0),
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .background(Color(0xFF10131C))
                .padding(12.dp),
        ) {
            phases.forEach { phase ->
                MoonPhaseIcon(
                    phase = phase,
                    size = 24.dp,
                    fillColor = Color(0xFF003FA6),
                    borderColor = Color(0xFFB4C5FF),
                    backgroundColor = Color(0xFF333742),
                )
            }
        }
    }
}

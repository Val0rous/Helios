package com.ephemeris.helios.ui.composables.charts

import android.content.res.Resources
import android.graphics.BitmapFactory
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.ephemeris.helios.R
import com.ephemeris.helios.ui.theme.ChartAlphas
import com.ephemeris.helios.ui.theme.LocalCustomColors
import com.ephemeris.helios.utils.calc.MoonMetrics
import com.ephemeris.helios.utils.location.Coordinates
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Visual parameters describing the Moon's illuminated disc as seen by the observer.
 *
 * @property illuminationFraction Illuminated fraction of the lunar disc in `[0f, 1f]`
 *   (`0f` = New Moon, `0.5f` = Quarter, `1f` = Full Moon).
 * @property isWaxing `true` from New Moon to Full Moon, `false` from Full Moon to New Moon.
 * @property isSouthernHemisphere Flips the illuminated limb horizontally for Southern Hemisphere observers
 *   when live sky angles are unavailable (Northern: waxing = right lit, waning = left lit;
 *   Southern: waxing = left lit, waning = right lit).
 * @property brightLimbZenithAngleDeg Optional bright-limb position angle relative to local zenith
 *   (`χ - q`, degrees CCW from vertical-up). Controls the illuminated terminator angle.
 * @property lunarNorthZenithAngleDeg Optional lunar north-pole axis position angle relative to local zenith
 *   (`P - q`, degrees CCW from vertical-up). Controls the NASA lunar surface orientation independently
 *   of the phase terminator so maria & craters rotate accurately by observer latitude and hour angle
 *   without flipping during waning phases or spinning around opposition at Full Moon.
 * @property observerLatitudeDeg Optional observer latitude in degrees (`[-90°, +90°]`). Used when
 *   `applyRealLifeTilt` is `false` (static preview icons such as telemetry/illumination tiles) to show
 *   a steady latitude-accurate tilt without rotating as the Moon streaks across the sky.
 */
@Immutable
data class MoonPhaseAppearance(
    val illuminationFraction: Float,
    val isWaxing: Boolean,
    val isSouthernHemisphere: Boolean = false,
    val brightLimbZenithAngleDeg: Float? = null,
    val lunarNorthZenithAngleDeg: Float? = null,
    val observerLatitudeDeg: Float? = null,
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
            lunarNorthZenithAngleDeg = metrics.lunarNorthZenithAngleDeg
                .takeIf { it.isFinite() }
                ?.toFloat(),
            observerLatitudeDeg = coordinates?.latitude
                ?.takeIf { it.isFinite() }
                ?.toFloat(),
        )
    }
}

/**
 * Canonical latitude-only Moon tilt (clockwise screen degrees in `[0°, 180°]`, invariant to time
 * of day) equal to the parallactic angle at a fixed reference sky position (`δ = 0°`, `H = +30°`):
 * - `+90°N` (North Pole): `0°` (upright North-up)
 * - `+45°N` (Northern mid-latitudes): `~27°` (gentle natural northern tilt)
 * - `0°` (Equator): `90°` (sideways / Cheshire-Cat smile)
 * - `-35°S` (Southern mid-latitudes): `~145°` (inverted southern tilt)
 * - `-90°S` (South Pole): `180°` (strictly inverted South-up)
 */
internal fun computeStaticLatitudeTiltDeg(latitudeDeg: Float): Float {
    val latRad = Math.toRadians(latitudeDeg.coerceIn(-90f, 90f).toDouble())
    return Math.toDegrees(atan2(0.5 * cos(latRad), sin(latRad))).toFloat()
}

/**
 * Resolves the clockwise screen rotation (degrees) for the North-up lunar surface texture.
 *
 * - When [applyRealLifeTilt] is `true` and [MoonPhaseAppearance.lunarNorthZenithAngleDeg] (`P - q`)
 *   is available, rotates by `-lunarNorthZenithAngleDeg` so the Moon's North Pole tracks its exact
 *   live angle as the Moon streaks across the sky.
 * - When [applyRealLifeTilt] is `false` (static previews) and [MoonPhaseAppearance.observerLatitudeDeg]
 *   is available, applies [computeStaticLatitudeTiltDeg] so the Moon shows the observer's proper
 *   latitude tilt without rotating over the day.
 * - Otherwise falls back to a clean hemisphere orientation (`180°` Southern, `0°` Northern).
 */
internal fun resolveLunarSurfaceRotationDeg(
    phase: MoonPhaseAppearance?,
    applyRealLifeTilt: Boolean,
): Float {
    if (phase == null) return 0f
    val northZenith = if (applyRealLifeTilt) phase.lunarNorthZenithAngleDeg else null
    return when {
        northZenith != null -> -northZenith
        !applyRealLifeTilt && phase.observerLatitudeDeg != null ->
            computeStaticLatitudeTiltDeg(phase.observerLatitudeDeg)
        phase.isSouthernHemisphere -> 180f
        else -> 0f
    }
}

/**
 * Dual-resolution process-wide cache for NASA SVS LRO (LROC WAC 2025, public domain) orthographic
 * near-side lunar textures:
 * - [iconBitmap] (`256×256`, `moon_surface_icon.png`, ~51 KB): used for all small/medium icons.
 * - [tileBitmap] (`768×768`, `moon_surface_tile.png`, ~389 KB): lazy-decoded only when a large
 *   Moon render (such as the circular `LunarIllumination` tile) requests high resolution.
 */
internal object LunarSurfaceTextureStore {
    private const val HIGH_RES_THRESHOLD_PX = 256

    @Volatile
    private var iconBitmap: ImageBitmap? = null

    @Volatile
    private var tileBitmap: ImageBitmap? = null

    fun getOrLoad(resources: Resources, highRes: Boolean): ImageBitmap? {
        if (highRes) {
            tileBitmap?.let { return it }
            synchronized(this) {
                tileBitmap?.let { return it }
                val decoded = decodeUnscaled(resources, R.drawable.moon_surface_tile)
                if (decoded != null) {
                    tileBitmap = decoded
                    return decoded
                }
            }
        }
        iconBitmap?.let { return it }
        synchronized(this) {
            iconBitmap?.let { return it }
            val decoded = decodeUnscaled(resources, R.drawable.moon_surface_icon)
            if (decoded != null) {
                iconBitmap = decoded
            }
            return decoded
        }
    }

    fun cachedForDiameter(diameterPx: Int): ImageBitmap? {
        if (diameterPx > HIGH_RES_THRESHOLD_PX) {
            tileBitmap?.let { return it }
        }
        return iconBitmap ?: tileBitmap
    }

    private fun decodeUnscaled(resources: Resources, resId: Int): ImageBitmap? {
        val opts = BitmapFactory.Options().apply { inScaled = false }
        return runCatching {
            BitmapFactory.decodeResource(resources, resId, opts)?.asImageBitmap()
        }.getOrNull()
    }
}

/**
 * Loads and caches the appropriate NASA LRO lunar surface texture (`256×256` for icons,
 * `768×768` when [highRes] is `true` for large tiles like `LunarIllumination`).
 */
@Composable
fun rememberLunarSurfaceBitmap(highRes: Boolean = false): ImageBitmap? {
    val resources = LocalResources.current
    return remember(resources, highRes) {
        LunarSurfaceTextureStore.getOrLoad(resources, highRes = highRes)
    }
}

/**
 * Draws an astronomically accurate borderless Moon phase disc centered in `[0, iconSize] × [0, iconSize]`,
 * rendering the NASA LRO near-side lunar surface texture strictly inside the illuminated portion,
 * with the unlit part of the disc filled with a theme-adapted dark color ([backgroundColor]).
 *
 * The illuminated terminator (`brightLimbZenithAngleDeg = χ - q`) and the lunar surface orientation
 * (`lunarNorthZenithAngleDeg = P - q`) are rotated independently so the Moon's maria, craters, and
 * phase tilt match the observer's exact latitude and sky position across all phases.
 */
fun DrawScope.drawMoonPhaseIcon(
    iconSize: Float,
    phase: MoonPhaseAppearance,
    @Suppress("UNUSED_PARAMETER") fillColor: Color,
    borderColor: Color = Color.Transparent,
    backgroundColor: Color = Color.Transparent,
    isDimmed: Boolean = false,
    reusablePath: Path = Path(),
    outerRadiusRatio: Float = 10f / 24f,
    strokeWidthPx: Float = 0f,
    applyRealLifeTilt: Boolean = false,
    overlayScrimColor: Color = Color.Transparent,
    surfaceBitmap: ImageBitmap? = null,
) {
    val cx = iconSize / 2f
    val cy = iconSize / 2f
    val center = Offset(cx, cy)

    val hasBorder = (borderColor != Color.Transparent) && (strokeWidthPx > 0f)
    // Default matches Material 24dp icon optical disc diameter (20dp / 24dp)
    val outerRadius = iconSize * outerRadiusRatio
    val radius = (outerRadius - if (hasBorder) strokeWidthPx / 2f else 0f).coerceAtLeast(0.5f)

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
    val surfaceRotationDeg = resolveLunarSurfaceRotationDeg(
        phase = phase,
        applyRealLifeTilt = applyRealLifeTilt,
    )

    when {
        f >= 0.999f -> {
            reusablePath.reset()
            reusablePath.addOval(outerRect)
            clipPath(reusablePath) {
                if (abs(surfaceRotationDeg) > 0.01f) {
                    rotate(degrees = surfaceRotationDeg, pivot = center) {
                        drawLunarSurfaceTexture(
                            cx = cx,
                            cy = cy,
                            radius = radius,
                            alpha = alphaScale,
                            surfaceBitmap = surfaceBitmap,
                        )
                    }
                } else {
                    drawLunarSurfaceTexture(
                        cx = cx,
                        cy = cy,
                        radius = radius,
                        alpha = alphaScale,
                        surfaceBitmap = surfaceBitmap,
                    )
                }
            }
        }

        f > 0.001f -> {
            val tiltZenithAngle = if (applyRealLifeTilt) phase.brightLimbZenithAngleDeg else null
            val staticLatTiltDeg = if (!applyRealLifeTilt) {
                phase.observerLatitudeDeg?.let { computeStaticLatitudeTiltDeg(it) }
            } else {
                null
            }
            // - Live sky-arc mode (`applyRealLifeTilt = true`): canonical right-lit terminator rotated
            //   to exact bright-limb angle `(-brightLimbZenithAngleDeg - 90°)` while surface stays
            //   decoupled at `-lunarNorthZenithAngleDeg`.
            // - Static latitude mode (`applyRealLifeTilt = false` with `observerLatitudeDeg`): canonical
            //   Northern terminator (waxing = right, waning = left) rotated together with the surface by
            //   `staticLatTiltDeg` (0° North Pole -> 27° mid-N -> 90° Equator -> 145° mid-S -> 180° S Pole).
            // - Fallback (no coordinates): upright hemisphere flip (`isWaxing xor isSouthernHemisphere`).
            val litOnRight = when {
                tiltZenithAngle != null -> true
                staticLatTiltDeg != null -> phase.isWaxing
                else -> phase.isWaxing xor phase.isSouthernHemisphere
            }
            val terminatorRotationDeg = when {
                tiltZenithAngle != null -> -tiltZenithAngle - 90f
                staticLatTiltDeg != null -> staticLatTiltDeg
                else -> 0f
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

            if (abs(terminatorRotationDeg) > 0.01f) {
                rotate(degrees = terminatorRotationDeg, pivot = center) {
                    clipPath(reusablePath) {
                        // Decouple surface orientation from the phase terminator so Lunar North
                        // always points to `P - q` (exact latitude & sky-arc rotation).
                        val deltaSurfaceRotation = surfaceRotationDeg - terminatorRotationDeg
                        if (abs(deltaSurfaceRotation) > 0.01f) {
                            rotate(degrees = deltaSurfaceRotation, pivot = center) {
                                drawLunarSurfaceTexture(
                                    cx = cx,
                                    cy = cy,
                                    radius = radius,
                                    alpha = alphaScale,
                                    surfaceBitmap = surfaceBitmap,
                                )
                            }
                        } else {
                            drawLunarSurfaceTexture(
                                cx = cx,
                                cy = cy,
                                radius = radius,
                                alpha = alphaScale,
                                surfaceBitmap = surfaceBitmap,
                            )
                        }
                    }
                }
            } else {
                clipPath(reusablePath) {
                    if (abs(surfaceRotationDeg) > 0.01f) {
                        rotate(degrees = surfaceRotationDeg, pivot = center) {
                            drawLunarSurfaceTexture(
                                cx = cx,
                                cy = cy,
                                radius = radius,
                                alpha = alphaScale,
                                surfaceBitmap = surfaceBitmap,
                            )
                        }
                    } else {
                        drawLunarSurfaceTexture(
                            cx = cx,
                            cy = cy,
                            radius = radius,
                            alpha = alphaScale,
                            surfaceBitmap = surfaceBitmap,
                        )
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

    // Optional border stroke (disabled by default for borderless Moon icons; used by large dial tiles)
    if (hasBorder) {
        drawCircle(
            color = effectiveBorder,
            radius = radius,
            center = center,
            style = Stroke(width = strokeWidthPx),
        )
    }
}

/**
 * Legacy Moon phase icon drawer with themed blue outline border (`strokeWidthPx = iconSize * 1.75 / 24`).
 * Kept as a deprecated backup reference in case the bordered style is ever needed again.
 */
@Deprecated(
    message = "Replaced by borderless drawMoonPhaseIcon with adaptive dark unlit disc; kept as backup reference.",
    replaceWith = ReplaceWith(
        "drawMoonPhaseIcon(iconSize, phase, fillColor, Color.Transparent, backgroundColor, isDimmed, reusablePath, outerRadiusRatio, 0f, applyRealLifeTilt, overlayScrimColor)",
    ),
)
fun DrawScope.drawLegacyMoonPhaseIcon(
    iconSize: Float,
    phase: MoonPhaseAppearance,
    fillColor: Color,
    borderColor: Color,
    backgroundColor: Color = Color.Transparent,
    isDimmed: Boolean = false,
    reusablePath: Path = Path(),
    outerRadiusRatio: Float = 10f / 24f,
    strokeWidthPx: Float = iconSize * (1.75f / 24f),
    applyRealLifeTilt: Boolean = false,
    overlayScrimColor: Color = Color.Transparent,
    surfaceBitmap: ImageBitmap? = null,
) {
    drawMoonPhaseIcon(
        iconSize = iconSize,
        phase = phase,
        fillColor = fillColor,
        borderColor = borderColor,
        backgroundColor = backgroundColor,
        isDimmed = isDimmed,
        reusablePath = reusablePath,
        outerRadiusRatio = outerRadiusRatio,
        strokeWidthPx = strokeWidthPx,
        applyRealLifeTilt = applyRealLifeTilt,
        overlayScrimColor = overlayScrimColor,
        surfaceBitmap = surfaceBitmap,
    )
}

internal fun DrawScope.drawLunarSurfaceTexture(
    cx: Float,
    cy: Float,
    radius: Float,
    alpha: Float,
    surfaceBitmap: ImageBitmap? = null,
) {
    val left = (cx - radius).roundToInt()
    val top = (cy - radius).roundToInt()
    val diameter = (radius * 2f).roundToInt().coerceAtLeast(1)
    val bmp = surfaceBitmap ?: LunarSurfaceTextureStore.cachedForDiameter(diameter)
    if (bmp != null) {
        drawImage(
            image = bmp,
            dstOffset = IntOffset(left, top),
            dstSize = IntSize(diameter, diameter),
            alpha = alpha,
            filterQuality = FilterQuality.High,
        )
    } else {
        drawCircle(
            color = Color(0xFFDDE1E8).copy(alpha = alpha),
            radius = radius,
            center = Offset(cx, cy),
        )
    }
}

/**
 * Standalone composable rendering the Moon at its exact illumination percentage, waxing/waning
 * orientation, and latitude/sky-arc rotation using the NASA LRO near-side lunar texture.
 */
@Composable
fun MoonPhaseIcon(
    phase: MoonPhaseAppearance,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    fillColor: Color = LocalCustomColors.current.moon,
    borderColor: Color = Color.Transparent,
    backgroundColor: Color = LocalCustomColors.current.moonUnlit,
    isDimmed: Boolean = false,
    applyRealLifeTilt: Boolean = false,
) {
    val path = remember { Path() }
    val surfaceBitmap = rememberLunarSurfaceBitmap(highRes = size >= 96.dp)
    Canvas(modifier = modifier.size(size)) {
        drawMoonPhaseIcon(
            iconSize = this.size.minDimension,
            phase = phase,
            fillColor = fillColor,
            borderColor = borderColor,
            backgroundColor = backgroundColor,
            isDimmed = isDimmed,
            reusablePath = path,
            strokeWidthPx = if (borderColor != Color.Transparent) this.size.minDimension * (1.75f / 24f) else 0f,
            applyRealLifeTilt = applyRealLifeTilt,
            surfaceBitmap = surfaceBitmap,
        )
    }
}

/**
 * Legacy standalone Moon phase icon composable with themed blue outline border.
 * Kept as a deprecated backup reference.
 */
@Deprecated(
    message = "Replaced by borderless MoonPhaseIcon; kept as backup reference.",
    replaceWith = ReplaceWith("MoonPhaseIcon(phase, modifier, size, fillColor, Color.Transparent, backgroundColor, isDimmed)"),
)
@Composable
fun LegacyMoonPhaseIcon(
    phase: MoonPhaseAppearance,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    fillColor: Color = LocalCustomColors.current.moon,
    borderColor: Color = LocalCustomColors.current.moonBorder,
    backgroundColor: Color = LocalCustomColors.current.moonUnlit,
    isDimmed: Boolean = false,
) {
    val path = remember { Path() }
    val surfaceBitmap = rememberLunarSurfaceBitmap(highRes = size >= 96.dp)
    Canvas(modifier = modifier.size(size)) {
        @Suppress("DEPRECATION")
        drawLegacyMoonPhaseIcon(
            iconSize = this.size.minDimension,
            phase = phase,
            fillColor = fillColor,
            borderColor = borderColor,
            backgroundColor = backgroundColor,
            isDimmed = isDimmed,
            reusablePath = path,
            surfaceBitmap = surfaceBitmap,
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
                    backgroundColor = Color(0xFF1F232C),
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
                    backgroundColor = Color(0xFF282D38),
                )
            }
        }
    }
}

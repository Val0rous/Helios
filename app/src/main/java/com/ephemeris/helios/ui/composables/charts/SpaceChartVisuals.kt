package com.ephemeris.helios.ui.composables.charts

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.ephemeris.helios.utils.calc.MilkyWayEphemeris
import com.ephemeris.helios.utils.calc.PlanetaryEphemeris
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Distinct, theme-harmonious accent color for each of the 5 naked-eye planets, matching Space UI.
 */
fun planetChartColor(planet: PlanetaryEphemeris.Planet): Color = when (planet) {
    PlanetaryEphemeris.Planet.MERCURY -> Color(0xFFB3ADA6)
    PlanetaryEphemeris.Planet.VENUS -> Color(0xFFF5D89B)
    PlanetaryEphemeris.Planet.MARS -> Color(0xFFE06B43)
    PlanetaryEphemeris.Planet.JUPITER -> Color(0xFFD9A773)
    PlanetaryEphemeris.Planet.SATURN -> Color(0xFFEAC978)
}

/**
 * Draws a crisp, distinctive procedural icon for any of the 5 naked-eye planets inside a
 * `[0, iconSize] × [0, iconSize]` local canvas origin (matching [drawMoonPhaseIcon] conventions).
 */
fun DrawScope.drawPlanetIcon(
    planet: PlanetaryEphemeris.Planet,
    iconSize: Float,
    isBelow: Boolean,
    saturnRingTiltDeg: Float = 22f,
) {
    val alpha = if (isBelow) 0.54f else 1f
    val cx = iconSize * 0.5f
    val cy = iconSize * 0.5f
    val center = Offset(cx, cy)

    when (planet) {
        PlanetaryEphemeris.Planet.MERCURY -> {
            val r = iconSize * 0.38f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFD9D4CD).copy(alpha = alpha),
                        Color(0xFFA8A29A).copy(alpha = alpha),
                        Color(0xFF6B6762).copy(alpha = alpha),
                    ),
                    center = Offset(cx - r * 0.28f, cy - r * 0.28f),
                    radius = r * 1.45f,
                ),
                radius = r,
                center = center,
            )
            // Subtle impact craters
            if (!isBelow) {
                val craterColor = Color(0xFF5D5954).copy(alpha = 0.42f * alpha)
                drawCircle(craterColor, radius = r * 0.20f, center = Offset(cx + r * 0.22f, cy - r * 0.14f))
                drawCircle(craterColor, radius = r * 0.14f, center = Offset(cx - r * 0.24f, cy + r * 0.24f))
                drawCircle(craterColor, radius = r * 0.11f, center = Offset(cx + r * 0.08f, cy + r * 0.34f))
            }
            drawCircle(
                color = Color(0xFF474440).copy(alpha = 0.55f * alpha),
                radius = r,
                center = center,
                style = Stroke(width = (iconSize * 0.055f).coerceAtLeast(1f)),
            )
        }

        PlanetaryEphemeris.Planet.VENUS -> {
            val r = iconSize * 0.41f
            // Soft luminous atmosphere halo when above horizon
            if (!isBelow) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFFFEEBD).copy(alpha = 0.40f),
                            Color(0xFFFFEEBD).copy(alpha = 0f),
                        ),
                        center = center,
                        radius = iconSize * 0.54f,
                    ),
                    radius = iconSize * 0.54f,
                    center = center,
                )
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFFF8DF).copy(alpha = alpha),
                        Color(0xFFF3D598).copy(alpha = alpha),
                        Color(0xFFC79F5B).copy(alpha = alpha),
                    ),
                    center = Offset(cx - r * 0.26f, cy - r * 0.28f),
                    radius = r * 1.45f,
                ),
                radius = r,
                center = center,
            )
            // Subtle creamy cloud swirl
            if (!isBelow) {
                drawArc(
                    color = Color(0xFFFFFDF2).copy(alpha = 0.45f),
                    startAngle = 200f,
                    sweepAngle = 115f,
                    useCenter = false,
                    topLeft = Offset(cx - r * 0.65f, cy - r * 0.45f),
                    size = Size(r * 1.3f, r * 0.65f),
                    style = Stroke(width = (iconSize * 0.06f).coerceAtLeast(1f), cap = StrokeCap.Round),
                )
            }
            drawCircle(
                color = Color(0xFF9C7838).copy(alpha = 0.55f * alpha),
                radius = r,
                center = center,
                style = Stroke(width = (iconSize * 0.055f).coerceAtLeast(1f)),
            )
        }

        PlanetaryEphemeris.Planet.MARS -> {
            val r = iconSize * 0.39f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFF2966E).copy(alpha = alpha),
                        Color(0xFFD9643D).copy(alpha = alpha),
                        Color(0xFF8C321A).copy(alpha = alpha),
                    ),
                    center = Offset(cx - r * 0.28f, cy - r * 0.26f),
                    radius = r * 1.45f,
                ),
                radius = r,
                center = center,
            )
            if (!isBelow) {
                // Dark albedo feature + polar ice cap
                val clipCircle = Path().apply {
                    addOval(androidx.compose.ui.geometry.Rect(cx - r, cy - r, cx + r, cy + r))
                }
                clipPath(clipCircle) {
                    drawOval(
                        color = Color(0xFF7D2B16).copy(alpha = 0.42f),
                        topLeft = Offset(cx - r * 0.15f, cy - r * 0.05f),
                        size = Size(r * 0.85f, r * 0.55f),
                    )
                    drawOval(
                        color = Color(0xFFFFF4EB).copy(alpha = 0.78f),
                        topLeft = Offset(cx - r * 0.38f, cy - r * 1.06f),
                        size = Size(r * 0.76f, r * 0.36f),
                    )
                }
            }
            drawCircle(
                color = Color(0xFF6B2412).copy(alpha = 0.60f * alpha),
                radius = r,
                center = center,
                style = Stroke(width = (iconSize * 0.055f).coerceAtLeast(1f)),
            )
        }

        PlanetaryEphemeris.Planet.JUPITER -> {
            val r = iconSize * 0.44f
            val clipCircle = Path().apply {
                addOval(androidx.compose.ui.geometry.Rect(cx - r, cy - r, cx + r, cy + r))
            }
            clipPath(clipCircle) {
                drawCircle(
                    color = Color(0xFFF0DEC2).copy(alpha = alpha),
                    radius = r,
                    center = center,
                )
                // Equatorial atmospheric bands
                drawRect(
                    color = Color(0xFFC98B5B).copy(alpha = 0.88f * alpha),
                    topLeft = Offset(cx - r, cy - r * 0.58f),
                    size = Size(r * 2f, r * 0.26f),
                )
                drawRect(
                    color = Color(0xFFB56E42).copy(alpha = 0.90f * alpha),
                    topLeft = Offset(cx - r, cy - r * 0.14f),
                    size = Size(r * 2f, r * 0.28f),
                )
                drawRect(
                    color = Color(0xFFC79565).copy(alpha = 0.82f * alpha),
                    topLeft = Offset(cx - r, cy + r * 0.34f),
                    size = Size(r * 2f, r * 0.24f),
                )
                // Great Red Spot
                if (!isBelow) {
                    drawOval(
                        color = Color(0xFFD14F2E).copy(alpha = 0.92f),
                        topLeft = Offset(cx + r * 0.06f, cy + r * 0.12f),
                        size = Size(r * 0.46f, r * 0.26f),
                    )
                }
                // Spherical limb darkening
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0xFF3E2614).copy(alpha = 0.45f * alpha),
                        ),
                        center = Offset(cx - r * 0.22f, cy - r * 0.22f),
                        radius = r * 1.25f,
                    ),
                    radius = r,
                    center = center,
                )
            }
            drawCircle(
                color = Color(0xFF704C2B).copy(alpha = 0.60f * alpha),
                radius = r,
                center = center,
                style = Stroke(width = (iconSize * 0.05f).coerceAtLeast(1f)),
            )
        }

        PlanetaryEphemeris.Planet.SATURN -> {
            val r = iconSize * 0.30f
            val ringRx = iconSize * 0.49f
            val ringRy = iconSize * 0.17f
            val tilt = saturnRingTiltDeg.coerceIn(-28f, 28f).let {
                if (abs(it) < 12f) if (it >= 0f) 18f else -18f else it
            }
            val ringStroke = (iconSize * 0.075f).coerceAtLeast(1.2f)
            val ringOuterColor = Color(0xFFEAD49A).copy(alpha = 0.92f * alpha)
            val ringInnerColor = Color(0xFFB39458).copy(alpha = 0.72f * alpha)

            // 1. Back half of Saturn's rings (behind globe)
            rotate(degrees = -tilt, pivot = center) {
                drawArc(
                    color = ringOuterColor,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(cx - ringRx, cy - ringRy),
                    size = Size(ringRx * 2f, ringRy * 2f),
                    style = Stroke(width = ringStroke, cap = StrokeCap.Round),
                )
                drawArc(
                    color = ringInnerColor,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(cx - ringRx * 0.82f, cy - ringRy * 0.78f),
                    size = Size(ringRx * 1.64f, ringRy * 1.56f),
                    style = Stroke(width = ringStroke * 0.45f),
                )
            }

            // 2. Saturn's golden-cream sphere
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFFF2C9).copy(alpha = alpha),
                        Color(0xFFE5C478).copy(alpha = alpha),
                        Color(0xFFA68542).copy(alpha = alpha),
                    ),
                    center = Offset(cx - r * 0.25f, cy - r * 0.25f),
                    radius = r * 1.45f,
                ),
                radius = r,
                center = center,
            )
            drawCircle(
                color = Color(0xFF7D622A).copy(alpha = 0.55f * alpha),
                radius = r,
                center = center,
                style = Stroke(width = (iconSize * 0.048f).coerceAtLeast(1f)),
            )

            // 3. Front half of Saturn's rings (crossing cleanly in front of globe)
            rotate(degrees = -tilt, pivot = center) {
                drawArc(
                    color = ringOuterColor,
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(cx - ringRx, cy - ringRy),
                    size = Size(ringRx * 2f, ringRy * 2f),
                    style = Stroke(width = ringStroke, cap = StrokeCap.Round),
                )
                drawArc(
                    color = ringInnerColor,
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(cx - ringRx * 0.82f, cy - ringRy * 0.78f),
                    size = Size(ringRx * 1.64f, ringRy * 1.56f),
                    style = Stroke(width = ringStroke * 0.45f),
                )
            }
        }
    }
}

// =========================================================================
// REALISTIC ROTATING MILKY WAY BACKGROUND RENDERER
// =========================================================================

private data class GalacticStarSeed(
    val galacticLonDeg: Float,
    /** Perpendicular offset across band width in `[-1.0, +1.0]`. */
    val crossOffset: Float,
    /** Normalized visual size (`0.4..1.4`). */
    val radiusScale: Float,
    /** Warm-to-cool star tint (`0f` = blue-white, `1f` = champagne-gold). */
    val warmth: Float,
    /** Base alpha (`0.25..0.95`). */
    val brightness: Float,
)

/**
 * Deterministic Galactic starfield anchored to fixed Galactic `(l, b)` coordinates so the entire
 * star-studded Milky Way rotates cohesively as Earth spins and the user scrubs Time Machine.
 */
private val GALACTIC_STARS: List<GalacticStarSeed> = run {
    var seed = 0x5EED_CAFE_1337L
    fun nextFloat(): Float {
        seed = (seed * 6364136223846793005L + 1442695040888963407L)
        return ((seed ushr 40) and 0xFFFFFFL).toFloat() / 0x1000000.toFloat()
    }
    List(135) { idx ->
        // Concentrate ~55% of stars toward the Galactic Center & bright Scutum/Cygnus/Carina arms
        val lon = if (idx < 75) {
            val u = (nextFloat() - 0.5f) + (nextFloat() - 0.5f) // triangular peak around 0°
            ((u * 95f) + 360f) % 360f
        } else {
            nextFloat() * 360f
        }
        // Gaussian-like cross-band concentration
        val cross = ((nextFloat() + nextFloat() + nextFloat()) / 3f - 0.5f) * 2.4f
        val radius = 0.45f + nextFloat() * nextFloat() * 1.15f
        val warmth = if (abs(normalizeSignedLon(lon)) < 40f) {
            0.35f + nextFloat() * 0.65f
        } else {
            nextFloat() * 0.55f
        }
        val brightness = 0.28f + nextFloat() * 0.68f
        GalacticStarSeed(lon, cross, radius, warmth, brightness)
    }
}

private fun normalizeSignedLon(lonDeg: Float): Float {
    var d = lonDeg % 360f
    if (d > 180f) d -= 360f
    if (d < -180f) d += 360f
    return d
}

/**
 * Physical surface-brightness & visual-width profile along the Milky Way Galactic equator (`l`):
 * - Peaks sharply around the Galactic Core (`l = 0°`, Sagittarius/Scorpius bulge)
 * - Secondary bright lobes in Cygnus (`l ≈ 78°`) and Carina/Vela (`l ≈ 286°`)
 * - Gentle faint river near the Galactic Anticenter (`l ≈ 180°`, Auriga/Orion)
 */
private fun galacticLuminanceWeight(lonDeg: Float): Float {
    val dCore = normalizeSignedLon(lonDeg)
    val dCygnus = normalizeSignedLon(lonDeg - 78f)
    val dCarina = normalizeSignedLon(lonDeg - 286f)
    val bulge = exp(-(dCore * dCore) / (2f * 30f * 30f))
    val cygnus = 0.42f * exp(-(dCygnus * dCygnus) / (2f * 26f * 26f))
    val carina = 0.46f * exp(-(dCarina * dCarina) / (2f * 28f * 28f))
    return (0.24f + 0.76f * bulge + cygnus + carina).coerceIn(0.22f, 1.0f)
}

private data class MilkyWayPalette(
    val outerHalo: Color,
    val midNebula: Color,
    val warmBulge: Color,
    val dustRift: Color,
    val coolStar: Color,
    val warmStar: Color,
    val alphaBoost: Float,
)

private fun resolveMilkyWayPalette(surfaceColor: Color): MilkyWayPalette {
    val isDark = surfaceColor.luminance() < 0.5f
    return if (isDark) {
        MilkyWayPalette(
            outerHalo = Color(0xFF425296),
            midNebula = Color(0xFFA2B8F2),
            warmBulge = Color(0xFFFFDFAA),
            dustRift = Color(0xFF0A0E1C),
            coolStar = Color(0xFFE6EEFF),
            warmStar = Color(0xFFFFE5B8),
            alphaBoost = 1.0f,
        )
    } else {
        MilkyWayPalette(
            outerHalo = Color(0xFF3E4E8C),
            midNebula = Color(0xFF5D6FB5),
            warmBulge = Color(0xFFD9954E),
            dustRift = Color(0xFF283254),
            coolStar = Color(0xFF384785),
            warmStar = Color(0xFFC47A2C),
            alphaBoost = 0.86f,
        )
    }
}

/**
 * Paints the realistic rotating 360° Milky Way band in Trajectory space (`Azimuth × Altitude`),
 * anchored to [arch]'s live Galactic Plane points and core tilt.
 */
internal fun DrawScope.drawMilkyWayTrajectoryBackground(
    arch: MilkyWayEphemeris.ArchGeometry,
    surfaceColor: Color,
    zeroYPixel: Float,
    shiftAz: (Float) -> Float,
    mapX: (Float) -> Float,
    mapY: (Float) -> Float,
    globalAlpha: Float = 1f,
) {
    val points = arch.bandPoints
    if (points.size < 4 || globalAlpha <= 0.01f) return

    val palette = resolveMilkyWayPalette(surfaceColor)
    val n = points.size

    // Project all 360° band points once into chart pixel coordinates
    val xs = FloatArray(n)
    val ys = FloatArray(n)
    val azs = FloatArray(n)
    val lons = FloatArray(n)
    for (i in 0 until n) {
        val pt = points[i]
        val sAz = shiftAz(pt.azimuthDeg.toFloat())
        azs[i] = sAz
        xs[i] = mapX(sAz)
        ys[i] = mapY(pt.altitudeDeg.toFloat())
        lons[i] = pt.galacticLonDeg.toFloat()
    }

    fun renderPass(passAlpha: Float) {
        val aScale = passAlpha * palette.alphaBoost * globalAlpha

        // 1. Multi-layered cosmic nebula strokes along each continuous segment (skip 0°/360° seam)
        for (i in 0 until n) {
            val next = (i + 1) % n
            if (abs(azs[next] - azs[i]) > 90f) continue

            val p0 = Offset(xs[i], ys[i])
            val p1 = Offset(xs[next], ys[next])
            val midLon = lons[i]
            val lum = galacticLuminanceWeight(midLon)
            val coreFactor = exp(-(normalizeSignedLon(midLon) * normalizeSignedLon(midLon)) / (2f * 26f * 26f))

            val outerWidth = (15.dp.toPx() + 26.dp.toPx() * lum)
            val midWidth = (6.dp.toPx() + 14.dp.toPx() * lum)
            val innerWidth = (2.5.dp.toPx() + 6.5.dp.toPx() * coreFactor)

            // Outer indigo/violet galactic halo
            drawLine(
                color = lerp(palette.outerHalo, palette.warmBulge, coreFactor * 0.28f)
                    .copy(alpha = (0.09f + 0.14f * lum) * aScale),
                start = p0,
                end = p1,
                strokeWidth = outerWidth,
                cap = StrokeCap.Round,
            )
            // Mid starlight river
            drawLine(
                color = lerp(palette.midNebula, palette.warmBulge, coreFactor * 0.58f)
                    .copy(alpha = (0.11f + 0.19f * lum) * aScale),
                start = p0,
                end = p1,
                strokeWidth = midWidth,
                cap = StrokeCap.Round,
            )
            // Warm inner sheen near the Galactic Core & bright arms
            if (lum > 0.38f) {
                drawLine(
                    color = lerp(palette.midNebula, palette.warmBulge, 0.45f + 0.55f * coreFactor)
                        .copy(alpha = (0.10f + 0.22f * coreFactor) * aScale),
                    start = p0,
                    end = p1,
                    strokeWidth = innerWidth,
                    cap = StrokeCap.Round,
                )
            }
        }

        // 2. Subtle dark "Great Rift" dust lane slicing through the bright core (-25°..+85°)
        for (i in 0 until n) {
            val next = (i + 1) % n
            if (abs(azs[next] - azs[i]) > 90f) continue
            val signedLon = normalizeSignedLon(lons[i])
            if (signedLon !in -28f..88f) continue

            val dx = xs[next] - xs[i]
            val dy = ys[next] - ys[i]
            val segLen = hypot(dx, dy).coerceAtLeast(1f)
            val nx = -dy / segLen
            val ny = dx / segLen
            val riftOffset = 1.8.dp.toPx()
            val riftStrength = exp(-((signedLon - 18f) * (signedLon - 18f)) / (2f * 36f * 36f))

            drawLine(
                color = palette.dustRift.copy(alpha = 0.20f * riftStrength * aScale),
                start = Offset(xs[i] + nx * riftOffset, ys[i] + ny * riftOffset),
                end = Offset(xs[next] + nx * riftOffset, ys[next] + ny * riftOffset),
                strokeWidth = (2.2.dp.toPx() + 3.2.dp.toPx() * riftStrength),
                cap = StrokeCap.Round,
            )
        }

        // 3. Elliptical warm Galactic Core Bulge bloom tilted by live coreTiltSignedDeg
        val coreAz = shiftAz(arch.corePosition.azimuth.toFloat())
        val coreCenter = Offset(mapX(coreAz), mapY(arch.corePosition.altitude.toFloat()))
        drawGalacticCoreBloom(
            center = coreCenter,
            tiltDeg = arch.coreTiltSignedDeg.toFloat(),
            palette = palette,
            alpha = aScale,
        )

        // 4. Deterministic Galactic starfield anchored to the live band
        val lonStep = 360f / n
        for (star in GALACTIC_STARS) {
            val exactIdx = (star.galacticLonDeg / lonStep).coerceIn(0f, n - 0.001f)
            val i0 = exactIdx.toInt() % n
            val i1 = (i0 + 1) % n
            if (abs(azs[i1] - azs[i0]) > 90f) continue

            val frac = exactIdx - exactIdx.toInt()
            val bx = xs[i0] + (xs[i1] - xs[i0]) * frac
            val by = ys[i0] + (ys[i1] - ys[i0]) * frac
            val dx = xs[i1] - xs[i0]
            val dy = ys[i1] - ys[i0]
            val len = hypot(dx, dy).coerceAtLeast(1f)
            val nx = -dy / len
            val ny = dx / len

            val lum = galacticLuminanceWeight(star.galacticLonDeg)
            val halfWidth = (6.dp.toPx() + 13.dp.toPx() * lum)
            val sx = bx + nx * star.crossOffset * halfWidth
            val sy = by + ny * star.crossOffset * halfWidth
            if (sx < -4f || sx > size.width + 4f || sy < -4f || sy > size.height + 4f) continue

            val starColor = lerp(palette.coolStar, palette.warmStar, star.warmth)
                .copy(alpha = (star.brightness * (0.35f + 0.65f * lum) * aScale).coerceIn(0f, 0.95f))
            drawCircle(
                color = starColor,
                radius = (0.75.dp.toPx() * star.radiusScale),
                center = Offset(sx, sy),
            )
        }
    }

    // Crisp luminous Milky Way above horizon, softly muted below horizon
    clipRect(bottom = zeroYPixel) {
        renderPass(passAlpha = 1.0f)
    }
    clipRect(top = zeroYPixel) {
        renderPass(passAlpha = 0.36f)
    }
}

/**
 * Paints the realistic Milky Way background river in Daily Elevation space (`Time × Altitude`),
 * showing the Galactic Center's 24h path, subtle overhead Arch Apex mist, dark-sky glow boost,
 * drifting starlight specks, and the live tilted Galactic Core bloom at [currentHour].
 */
internal fun DrawScope.drawMilkyWayElevationBackground(
    dailyCurve: MilkyWayEphemeris.DailyCurve,
    arch: MilkyWayEphemeris.ArchGeometry,
    currentHour: Float,
    surfaceColor: Color,
    zeroYPixel: Float,
    mapX: (Float) -> Float,
    mapY: (Float) -> Float,
) {
    val n = dailyCurve.timeHours.size
    if (n < 2) return

    val palette = resolveMilkyWayPalette(surfaceColor)
    val xs = FloatArray(n) { i -> mapX(dailyCurve.timeHours[i]) }
    val coreYs = FloatArray(n) { i -> mapY(dailyCurve.altitudes[i]) }
    val apexYs = FloatArray(n) { i -> mapY(dailyCurve.archApexAltitudes[i]) }

    fun renderPass(passAlpha: Float) {
        val aScale = passAlpha * palette.alphaBoost

        // 1. Subtle overhead arch-envelope mist between Galactic Core & Galactic Plane apex
        val archPath = Path().apply {
            moveTo(xs[0], apexYs[0])
            for (i in 1 until n) lineTo(xs[i], apexYs[i])
            for (i in n - 1 downTo 0) lineTo(xs[i], coreYs[i])
            close()
        }
        drawPath(
            path = archPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    palette.outerHalo.copy(alpha = 0.13f * aScale),
                    palette.midNebula.copy(alpha = 0.05f * aScale),
                ),
            ),
        )

        // 2. Layered luminous Milky Way river along the 24h Galactic Core path
        for (i in 0 until n - 1) {
            val p0 = Offset(xs[i], coreYs[i])
            val p1 = Offset(xs[i + 1], coreYs[i + 1])
            val darkBoost = if (dailyCurve.isDarkSky.getOrNull(i) == true) 1.0f else 0.55f
            val segAlpha = aScale * darkBoost

            drawLine(
                color = palette.outerHalo.copy(alpha = 0.19f * segAlpha),
                start = p0,
                end = p1,
                strokeWidth = 28.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = lerp(palette.midNebula, palette.warmBulge, 0.35f).copy(alpha = 0.22f * segAlpha),
                start = p0,
                end = p1,
                strokeWidth = 14.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = palette.warmBulge.copy(alpha = 0.20f * segAlpha),
                start = p0,
                end = p1,
                strokeWidth = 5.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
            // Subtle dark dust rift slicing the core
            drawLine(
                color = palette.dustRift.copy(alpha = 0.14f * segAlpha),
                start = Offset(p0.x, p0.y - 1.5.dp.toPx()),
                end = Offset(p1.x, p1.y - 1.5.dp.toPx()),
                strokeWidth = 2.4.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }

        // 3. Deterministic embedded starlight along the 24h Milky Way river
        for (idx in 0 until GALACTIC_STARS.size step 2) {
            val star = GALACTIC_STARS[idx]
            val u = star.galacticLonDeg / 360f
            val fIdx = (u * (n - 1)).coerceIn(0f, (n - 1).toFloat())
            val i0 = fIdx.toInt()
            val i1 = (i0 + 1).coerceAtMost(n - 1)
            val frac = fIdx - i0
            val bx = xs[i0] + (xs[i1] - xs[i0]) * frac
            val by = coreYs[i0] + (coreYs[i1] - coreYs[i0]) * frac
            val darkBoost = if (dailyCurve.isDarkSky.getOrNull(i0) == true) 1.0f else 0.45f
            val sx = bx
            val sy = by + star.crossOffset * 11.dp.toPx()
            val starColor = lerp(palette.coolStar, palette.warmStar, star.warmth)
                .copy(alpha = (star.brightness * 0.72f * darkBoost * aScale).coerceIn(0f, 0.9f))
            drawCircle(
                color = starColor,
                radius = 0.72.dp.toPx() * star.radiusScale,
                center = Offset(sx, sy),
            )
        }

        // 4. Live tilted Galactic Core bloom at currentHour
        val liveCoreCenter = Offset(
            mapX(currentHour),
            mapY(arch.corePosition.altitude.toFloat()),
        )
        drawGalacticCoreBloom(
            center = liveCoreCenter,
            tiltDeg = arch.coreTiltSignedDeg.toFloat(),
            palette = palette,
            alpha = aScale,
        )
    }

    clipRect(bottom = zeroYPixel) {
        renderPass(passAlpha = 1.0f)
    }
    clipRect(top = zeroYPixel) {
        renderPass(passAlpha = 0.34f)
    }
}

/**
 * Paints a soft, luminous Milky Way Galactic Core seasonal background band for Monthly/Yearly
 * Elevation charts, glowing strongest during dark-sky Milky Way season.
 */
internal fun DrawScope.drawMilkyWayPeriodElevationBackground(
    xValues: FloatArray,
    yValues: FloatArray,
    darkSkyWeights: FloatArray,
    surfaceColor: Color,
    zeroYPixel: Float,
    mapX: (Float) -> Float,
    mapY: (Float) -> Float,
) {
    val n = xValues.size
    if (n < 2) return
    val palette = resolveMilkyWayPalette(surfaceColor)

    fun renderPass(passAlpha: Float) {
        val aScale = passAlpha * palette.alphaBoost
        val stride = (n / 72).coerceAtLeast(1)
        var i = 0
        while (i < n - 1) {
            val next = (i + stride).coerceAtMost(n - 1)
            val w = darkSkyWeights.getOrElse(i) { 0.5f }.coerceIn(0.15f, 1.0f)
            val p0 = Offset(mapX(xValues[i]), mapY(yValues[i]))
            val p1 = Offset(mapX(xValues[next]), mapY(yValues[next]))

            drawLine(
                color = palette.outerHalo.copy(alpha = 0.18f * w * aScale),
                start = p0,
                end = p1,
                strokeWidth = (18.dp.toPx() + 14.dp.toPx() * w),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = lerp(palette.midNebula, palette.warmBulge, 0.45f * w)
                    .copy(alpha = 0.24f * w * aScale),
                start = p0,
                end = p1,
                strokeWidth = (7.dp.toPx() + 8.dp.toPx() * w),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = palette.warmBulge.copy(alpha = 0.20f * w * aScale),
                start = p0,
                end = p1,
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
            )
            i = next
        }

        // Subtle starfield speckles along the seasonal Milky Way ribbon
        for (idx in 0 until GALACTIC_STARS.size step 3) {
            val star = GALACTIC_STARS[idx]
            val fIdx = ((star.galacticLonDeg / 360f) * (n - 1)).toInt().coerceIn(0, n - 1)
            val w = darkSkyWeights.getOrElse(fIdx) { 0.5f }
            val sx = mapX(xValues[fIdx])
            val sy = mapY(yValues[fIdx]) + star.crossOffset * (8.dp.toPx() + 5.dp.toPx() * w)
            val starColor = lerp(palette.coolStar, palette.warmStar, star.warmth)
                .copy(alpha = (star.brightness * 0.65f * w * aScale).coerceIn(0f, 0.85f))
            drawCircle(
                color = starColor,
                radius = 0.7.dp.toPx() * star.radiusScale,
                center = Offset(sx, sy),
            )
        }
    }

    clipRect(bottom = zeroYPixel) {
        renderPass(passAlpha = 1.0f)
    }
    clipRect(top = zeroYPixel) {
        renderPass(passAlpha = 0.34f)
    }
}

/**
 * Draws the warm, tilted elliptical Galactic Core (Sgr A*) glow plus a delicate 4-point star glint.
 */
private fun DrawScope.drawGalacticCoreBloom(
    center: Offset,
    tiltDeg: Float,
    palette: MilkyWayPalette,
    alpha: Float,
) {
    if (center.x < -40f || center.x > size.width + 40f || center.y < -40f || center.y > size.height + 40f) {
        return
    }
    val rx = 24.dp.toPx()
    val ry = 10.dp.toPx()

    // Tilted elliptical bulge glow aligned with live Milky Way core tilt
    withTransform({
        translate(left = center.x, top = center.y)
        rotate(degrees = -tiltDeg, pivot = Offset.Zero)
        scale(scaleX = 1f, scaleY = ry / rx, pivot = Offset.Zero)
    }) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    palette.warmBulge.copy(alpha = 0.52f * alpha),
                    palette.midNebula.copy(alpha = 0.22f * alpha),
                    Color.Transparent,
                ),
                center = Offset.Zero,
                radius = rx,
            ),
            radius = rx,
            center = Offset.Zero,
        )
    }

    // Crisp subtle 4-point Galactic Center sparkle right at Sgr A*
    val arm = 4.2.dp.toPx()
    val starColor = palette.warmStar.copy(alpha = (0.88f * alpha).coerceIn(0f, 1f))
    val sparkStroke = 1.1.dp.toPx()
    drawLine(starColor, Offset(center.x - arm, center.y), Offset(center.x + arm, center.y), sparkStroke, StrokeCap.Round)
    drawLine(starColor, Offset(center.x, center.y - arm), Offset(center.x, center.y + arm), sparkStroke, StrokeCap.Round)
    drawCircle(starColor, radius = 1.5.dp.toPx(), center = center)
}

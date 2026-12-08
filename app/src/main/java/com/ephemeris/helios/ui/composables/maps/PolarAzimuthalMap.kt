package com.ephemeris.helios.ui.composables.maps

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

internal data class PolarPoint(val xDeg: Double, val yDeg: Double)

internal data class PolarPanResult(
    val latitude: Double,
    val longitude: Double,
    val bearingDeg: Double,
)

/**
 * Pure-Kotlin Polar Azimuthal Equidistant projection math used when Web Mercator breaks down
 * near the North and South Poles (`|lat| > 85.0°`).
 *
 * Orientation convention (matching [FullscreenAzimuthMap]'s compass HUD):
 * - At `bearingDeg == 0`, local True North at `(centerLat, centerLon)` points straight UP (`-Y`)
 *   and local East points straight RIGHT (`+X`), even right at `±90°` along meridian `centerLon`.
 */
internal object PolarProjectionMath {
    /** Latitude beyond which 2D Web Mercator tiles & Google Maps camera targets clamp (`±85.05°`). */
    const val POLAR_MERCATOR_THRESHOLD_DEG = 85.0

    /** Latitude beyond which Mapbox ShadeMap switches to 3D Globe projection. */
    const val GLOBE_PROJECTION_THRESHOLD_DEG = 80.0

    fun isPolarLatitude(latitudeDeg: Double): Boolean =
        abs(latitudeDeg) > POLAR_MERCATOR_THRESHOLD_DEG

    fun isNearPolarLatitude(latitudeDeg: Double): Boolean =
        abs(latitudeDeg) > GLOBE_PROJECTION_THRESHOLD_DEG

    fun normalizeLongitude(lonDeg: Double): Double {
        var norm = ((lonDeg + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        if (norm == -180.0) norm = 180.0
        return norm
    }

    fun normalizeBearing(bearingDeg: Double): Double =
        ((bearingDeg % 360.0) + 360.0) % 360.0

    /** Angular distance from the active Pole in degrees (`0°` at Pole, `5°` at `±85°`). */
    fun colatitudeDeg(latitudeDeg: Double, isSouthPole: Boolean): Double =
        if (isSouthPole) (90.0 + latitudeDeg).coerceAtLeast(0.0) else (90.0 - latitudeDeg).coerceAtLeast(0.0)

    /**
     * Projects geographic `(lat, lon)` onto the polar plane relative to `(centerLat, centerLon)`
     * in degrees, with local North pointing along `-Y` and local East along `+X`.
     */
    fun projectRelativeDeg(
        lat: Double,
        lon: Double,
        centerLat: Double,
        centerLon: Double,
    ): PolarPoint {
        val isSouth = centerLat < 0.0
        val rPt = colatitudeDeg(lat, isSouth)
        val rCenter = colatitudeDeg(centerLat, isSouth)
        val dLonRad = Math.toRadians(lon - centerLon)
        val ptX = rPt * sin(dLonRad)
        val ptY = if (isSouth) -rPt * cos(dLonRad) else rPt * cos(dLonRad)
        val centerY = if (isSouth) -rCenter else rCenter
        return PolarPoint(
            xDeg = ptX,
            yDeg = ptY - centerY,
        )
    }

    /**
     * Converts a screen-space finger drag `(panDxPx, panDyPx)` into updated `(latitude, longitude)`
     * plus a compensated `bearingDeg` that keeps the underlying polar map rock-steady beneath the
     * user's finger—even when panning straight across the exact `±90°` Pole.
     */
    fun panByScreenDelta(
        centerLat: Double,
        centerLon: Double,
        panDxPx: Float,
        panDyPx: Float,
        pxPerDeg: Float,
        bearingDeg: Double,
    ): PolarPanResult {
        if (pxPerDeg <= 0f || (panDxPx == 0f && panDyPx == 0f)) {
            return PolarPanResult(centerLat, centerLon, normalizeBearing(bearingDeg))
        }
        val isSouth = centerLat < 0.0
        // Dragging the map by (+dx, +dy) moves the viewport crosshair by (-dx, -dy)
        val sx = -panDxPx.toDouble()
        val sy = -panDyPx.toDouble()

        val bearingRad = Math.toRadians(bearingDeg)
        val cosB = cos(bearingRad)
        val sinB = sin(bearingRad)
        // Inverse of FullscreenAzimuthMap's bearing rotation:
        // gx = ux*cosB + uy*sinB, gy = -ux*sinB + uy*cosB
        val mapDxDeg = (sx * cosB - sy * sinB) / pxPerDeg
        val mapDyDeg = (sx * sinB + sy * cosB) / pxPerDeg

        val rCenter = colatitudeDeg(centerLat, isSouth)
        val centerY = if (isSouth) -rCenter else rCenter
        val newX = mapDxDeg
        val newY = centerY + mapDyDeg
        val newR = hypot(newX, newY)

        val newLat = if (isSouth) {
            (-90.0 + newR).coerceIn(-90.0, 90.0)
        } else {
            (90.0 - newR).coerceIn(-90.0, 90.0)
        }

        val dLonDeg = if (newR < 1e-6) {
            0.0
        } else if (isSouth) {
            Math.toDegrees(atan2(newX, -newY))
        } else {
            Math.toDegrees(atan2(newX, newY))
        }
        val newLon = normalizeLongitude(centerLon + dLonDeg)
        val compensatedBearing = if (isSouth) {
            normalizeBearing(bearingDeg - dLonDeg)
        } else {
            normalizeBearing(bearingDeg + dLonDeg)
        }
        return PolarPanResult(
            latitude = newLat,
            longitude = newLon,
            bearingDeg = compensatedBearing,
        )
    }
}

// Simplified continental outlines (lat, lon) for visual geographic context when zooming out from the Poles
private val ANTARCTICA_OUTLINE: List<Pair<Double, Double>> = listOf(
    -63.2 to -57.0, -65.0 to -64.0, -68.5 to -67.0, -72.5 to -74.0, -73.8 to -95.0,
    -74.8 to -110.0, -74.2 to -135.0, -77.5 to -158.0, -78.5 to -168.0, -82.0 to -165.0,
    -84.5 to -150.0, -83.0 to 170.0, -78.0 to 165.0, -72.0 to 170.0, -67.0 to 164.0,
    -66.5 to 140.0, -66.0 to 115.0, -66.5 to 90.0, -69.0 to 75.0, -67.5 to 60.0,
    -68.5 to 40.0, -70.5 to 15.0, -70.0 to -5.0, -73.5 to -20.0, -77.5 to -35.0,
    -81.0 to -55.0, -75.0 to -61.0, -69.5 to -61.5, -64.5 to -58.5,
)

private val ARCTIC_LANDMASSES: List<List<Pair<Double, Double>>> = listOf(
    // Northern Greenland
    listOf(
        83.6 to -34.0, 82.8 to -22.0, 81.5 to -15.0, 79.0 to -18.0, 76.0 to -20.0,
        74.0 to -25.0, 74.0 to -56.0, 77.0 to -70.0, 80.5 to -65.0, 82.0 to -52.0,
    ),
    // Ellesmere Island (Canada)
    listOf(
        83.1 to -74.0, 82.5 to -62.0, 79.5 to -74.0, 76.5 to -81.0, 77.5 to -88.0,
        80.5 to -86.0, 82.0 to -82.0,
    ),
    // Svalbard
    listOf(
        80.6 to 20.0, 79.8 to 26.0, 77.5 to 23.0, 76.6 to 16.5, 78.5 to 11.5, 79.8 to 11.5,
    ),
    // Franz Josef Land
    listOf(
        81.8 to 58.0, 81.2 to 63.0, 80.0 to 60.0, 80.2 to 48.0, 81.2 to 50.0,
    ),
    // Severnaya Zemlya
    listOf(
        81.2 to 95.5, 80.2 to 100.0, 78.2 to 104.0, 78.0 to 99.0, 79.6 to 91.5,
    ),
    // Northern Novaya Zemlya
    listOf(
        77.0 to 68.5, 75.8 to 68.0, 73.5 to 57.5, 74.5 to 55.0, 76.4 to 61.5,
    ),
)

private val PARALLEL_RINGS_DEG = doubleArrayOf(89.0, 88.0, 87.0, 86.0, 85.0, 80.0, 75.0, 70.0, 66.56)

/**
 * Theme-aware Polar Azimuthal Equidistant map renderer for latitudes beyond Web Mercator's
 * `±85.0°` limit (including the exact North Pole `+90°` and South Pole `-90°`).
 *
 * Supports smooth 1-finger panning (including directly across the Pole), pinch zoom, and 2-finger
 * rotation synchronized with [FullscreenAzimuthMap]'s compass overlay.
 */
@Composable
internal fun PolarAzimuthalMap(
    latitude: Double,
    longitude: Double,
    modifier: Modifier = Modifier,
    topContentPadding: Dp = 0.dp,
    bottomContentPadding: Dp = 0.dp,
    interactive: Boolean = true,
    showCenterPin: Boolean = false,
    bearingDeg: Float = 0f,
    onBearingChange: (Float) -> Unit = {},
    onCenterSettled: (Double, Double) -> Unit = { _, _ -> },
) {
    val isDark = isSystemInDarkTheme()
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val baseLabelStyle = MaterialTheme.typography.labelSmall

    var displayLat by remember { mutableDoubleStateOf(latitude) }
    var displayLon by remember { mutableDoubleStateOf(longitude) }
    var pxPerDeg by remember { mutableFloatStateOf(0f) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var gestureVersion by remember { mutableIntStateOf(0) }

    val latestBearing by rememberUpdatedState(bearingDeg)
    val latestOnBearingChange by rememberUpdatedState(onBearingChange)
    val latestOnCenterSettled by rememberUpdatedState(onCenterSettled)

    // Sync external coordinate changes (e.g. TopBar edit / GPS button) into local display state
    LaunchedEffect(latitude, longitude) {
        val dLat = abs(latitude - displayLat)
        val dLon = abs(PolarProjectionMath.normalizeLongitude(longitude - displayLon))
        if (dLat > 1e-4 || dLon > 1e-4) {
            displayLat = latitude
            displayLon = longitude
        }
    }

    // Initialize default scale once canvas dimensions are known so the ±85° ring frames nicely
    LaunchedEffect(canvasSize) {
        if (pxPerDeg <= 0f && canvasSize.width > 0 && canvasSize.height > 0) {
            val minDim = min(canvasSize.width, canvasSize.height).toFloat()
            pxPerDeg = (minDim / (if (interactive) 13.5f else 12.0f)).coerceIn(14f, 120f)
        }
    }

    // Debounce user pan gestures before persisting coordinates back to ViewModel.
    // When the user pans past the ±85° polar boundary, hand off quickly to Google Maps.
    LaunchedEffect(gestureVersion) {
        if (!interactive || gestureVersion == 0) return@LaunchedEffect
        val debounceMs = if (PolarProjectionMath.isPolarLatitude(displayLat)) 260L else 90L
        delay(debounceMs)
        latestOnCenterSettled(displayLat, displayLon)
    }

    val oceanColor = if (isDark) Color(0xFF0E1B2A) else Color(0xFFC8DEF4)
    val iceSheetColor = if (isDark) Color(0xFF1D2A38) else Color(0xFFF0F4F8)
    val packIceColor = if (isDark) Color(0xFF152536) else Color(0xFFDCEAF7)
    val landStrokeColor = if (isDark) Color(0xFF33475B) else Color(0xFFB3C7DC)
    val graticuleColor = if (isDark) Color.White.copy(alpha = 0.14f) else Color(0xFF334155).copy(alpha = 0.16f)
    val mercatorLimitColor = if (isDark) Color(0xFF64B5F6).copy(alpha = 0.36f) else Color(0xFF1976D2).copy(alpha = 0.35f)
    val labelColor = if (isDark) Color.White.copy(alpha = 0.62f) else Color(0xFF1E293B).copy(alpha = 0.68f)
    val poleMarkerColor = MaterialTheme.colorScheme.primary

    val dashedEffect = remember(density) {
        with(density) { PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()), 0f) }
    }
    val reusablePath = remember { Path() }

    val labelStyle = remember(baseLabelStyle, labelColor) {
        baseLabelStyle.copy(
            color = labelColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
        )
    }
    val poleBadgeStyle = remember(baseLabelStyle, poleMarkerColor) {
        baseLabelStyle.copy(
            color = poleMarkerColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
        )
    }

    // Pre-measure all static graticule & pole labels ONCE (zero per-frame text layout allocations)
    val southParallelLayouts = remember(textMeasurer, labelStyle) {
        PARALLEL_RINGS_DEG
            .filter { abs(it - 66.56) >= 0.1 }
            .associateWith { absLat -> textMeasurer.measure("${absLat.toInt()}°S", labelStyle) }
    }
    val northParallelLayouts = remember(textMeasurer, labelStyle) {
        PARALLEL_RINGS_DEG
            .filter { abs(it - 66.56) >= 0.1 }
            .associateWith { absLat -> textMeasurer.measure("${absLat.toInt()}°N", labelStyle) }
    }
    val cardinalMeridianLayouts = remember(textMeasurer, labelStyle) {
        listOf(
            0.0 to textMeasurer.measure("0°", labelStyle),
            90.0 to textMeasurer.measure("90°E", labelStyle),
            180.0 to textMeasurer.measure("180°", labelStyle),
            -90.0 to textMeasurer.measure("90°W", labelStyle),
        )
    }
    val southPoleBadgeLayout = remember(textMeasurer, poleBadgeStyle) {
        textMeasurer.measure("90°S", poleBadgeStyle)
    }
    val northPoleBadgeLayout = remember(textMeasurer, poleBadgeStyle) {
        textMeasurer.measure("90°N", poleBadgeStyle)
    }

    val interactionModifier = if (interactive) {
        Modifier.pointerInput(Unit) {
            detectTransformGestures { _, pan, zoom, rotation ->
                val currentScale = pxPerDeg.coerceAtLeast(10f)
                val nextScale = (currentScale * zoom).coerceIn(8f, 520f)
                pxPerDeg = nextScale

                val rotatedBearing = PolarProjectionMath.normalizeBearing(
                    latestBearing.toDouble() - rotation.toDouble(),
                )
                val panned = PolarProjectionMath.panByScreenDelta(
                    centerLat = displayLat,
                    centerLon = displayLon,
                    panDxPx = pan.x,
                    panDyPx = pan.y,
                    pxPerDeg = nextScale,
                    bearingDeg = rotatedBearing,
                )
                displayLat = panned.latitude
                displayLon = panned.longitude
                latestOnBearingChange(panned.bearingDeg.toFloat())
                gestureVersion++
            }
        }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { canvasSize = it }
            .then(interactionModifier),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val topPx = topContentPadding.toPx()
            val bottomPx = bottomContentPadding.toPx()
            val visibleHeight = (size.height - topPx - bottomPx).coerceAtLeast(1f)
            val cx = size.width / 2f
            val cy = topPx + visibleHeight / 2f

            val scale = if (pxPerDeg > 0f) pxPerDeg else (min(size.width, visibleHeight) / 13.5f)
            val isSouth = displayLat < 0.0
            val bearingRad = Math.toRadians(bearingDeg.toDouble())
            val cosB = cos(bearingRad).toFloat()
            val sinB = sin(bearingRad).toFloat()

            fun toScreen(lat: Double, lon: Double): Offset {
                val rel = PolarProjectionMath.projectRelativeDeg(
                    lat = lat,
                    lon = lon,
                    centerLat = displayLat,
                    centerLon = displayLon,
                )
                val ux = (rel.xDeg * scale).toFloat()
                val uy = (rel.yDeg * scale).toFloat()
                return Offset(
                    x = cx + ux * cosB + uy * sinB,
                    y = cy - ux * sinB + uy * cosB,
                )
            }

            // 1. Ocean background
            drawRect(color = oceanColor)

            val poleScreen = toScreen(if (isSouth) -90.0 else 90.0, displayLon)

            // 2. Polar continent / pack-ice layer
            if (isSouth) {
                reusablePath.reset()
                ANTARCTICA_OUTLINE.forEachIndexed { idx, (lat, lon) ->
                    val pt = toScreen(lat, lon)
                    if (idx == 0) reusablePath.moveTo(pt.x, pt.y) else reusablePath.lineTo(pt.x, pt.y)
                }
                reusablePath.close()
                drawPath(path = reusablePath, color = iceSheetColor, style = Fill)
                drawPath(
                    path = reusablePath,
                    color = landStrokeColor,
                    style = Stroke(width = 1.5.dp.toPx(), join = StrokeJoin.Round),
                )
            } else {
                // Subtle Arctic sea-ice cap within 82°N
                drawCircle(
                    color = packIceColor,
                    radius = 8f * scale,
                    center = poleScreen,
                )
                for (poly in ARCTIC_LANDMASSES) {
                    reusablePath.reset()
                    poly.forEachIndexed { idx, (lat, lon) ->
                        val pt = toScreen(lat, lon)
                        if (idx == 0) reusablePath.moveTo(pt.x, pt.y) else reusablePath.lineTo(pt.x, pt.y)
                    }
                    reusablePath.close()
                    drawPath(path = reusablePath, color = iceSheetColor, style = Fill)
                    drawPath(
                        path = reusablePath,
                        color = landStrokeColor,
                        style = Stroke(width = 1.4.dp.toPx(), join = StrokeJoin.Round),
                    )
                }
            }

            // 3. Radial longitude meridians every 30°
            val maxMeridianColat = 30.0
            val edgeLat = if (isSouth) -90.0 + maxMeridianColat else 90.0 - maxMeridianColat
            val primaryGraticuleColor = graticuleColor.copy(alpha = graticuleColor.alpha * 1.6f)
            val primaryStroke = 1.2.dp.toPx()
            val minorStroke = 0.85.dp.toPx()
            for (deg in 0 until 360 step 30) {
                val lon = if (deg > 180) deg - 360.0 else deg.toDouble()
                val outerPt = toScreen(edgeLat, lon)
                val isPrimary = deg % 90 == 0
                drawLine(
                    color = if (isPrimary) primaryGraticuleColor else graticuleColor,
                    start = poleScreen,
                    end = outerPt,
                    strokeWidth = if (isPrimary) primaryStroke else minorStroke,
                )
            }

            // 4. Concentric latitude parallels
            val parallelStroke = 1.dp.toPx()
            val mercatorStroke = 1.3.dp.toPx()
            val minLabelRadiusPx = 28.dp.toPx()
            val maxLabelRadiusPx = maxOf(size.width, size.height) * 0.9f
            val parallelLayouts = if (isSouth) southParallelLayouts else northParallelLayouts
            for (absLat in PARALLEL_RINGS_DEG) {
                val rPx = ((90.0 - absLat) * scale).toFloat()
                val isMercatorEdge = abs(absLat - 85.0) < 0.01
                val isPolarCircle = abs(absLat - 66.56) < 0.1
                drawCircle(
                    color = if (isMercatorEdge) mercatorLimitColor else graticuleColor,
                    radius = rPx,
                    center = poleScreen,
                    style = Stroke(
                        width = if (isMercatorEdge) mercatorStroke else parallelStroke,
                        pathEffect = if (isMercatorEdge || isPolarCircle) dashedEffect else null,
                    ),
                )

                // Latitude degree label along meridian 0° (pre-measured)
                if (rPx in minLabelRadiusPx..maxLabelRadiusPx) {
                    val layout = parallelLayouts[absLat] ?: continue
                    val labelPos = toScreen(if (isSouth) -absLat else absLat, 0.0)
                    if (labelPos.x in 12f..(size.width - 12f) && labelPos.y in (topPx + 12f)..(size.height - bottomPx - 12f)) {
                        drawText(
                            textLayoutResult = layout,
                            topLeft = Offset(
                                x = labelPos.x - layout.size.width / 2f,
                                y = labelPos.y - layout.size.height - 2.dp.toPx(),
                            ),
                        )
                    }
                }
            }

            // 5. Cardinal meridian labels (0°, 90°E, 180°, 90°W) around the 85° ring
            val labelLat = if (isSouth) -85.0 else 85.0
            for ((lon, layout) in cardinalMeridianLayouts) {
                val pt = toScreen(labelLat, lon)
                if (pt.x in 20f..(size.width - 20f) && pt.y in (topPx + 20f)..(size.height - bottomPx - 20f)) {
                    drawText(
                        textLayoutResult = layout,
                        topLeft = Offset(
                            x = pt.x - layout.size.width / 2f,
                            y = pt.y + 3.dp.toPx(),
                        ),
                    )
                }
            }

            // 6. Exact Geographic Pole marker (90°S / 90°N)
            val crossArm = 7.dp.toPx()
            drawLine(
                color = poleMarkerColor,
                start = Offset(poleScreen.x - crossArm, poleScreen.y),
                end = Offset(poleScreen.x + crossArm, poleScreen.y),
                strokeWidth = 1.6.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = poleMarkerColor,
                start = Offset(poleScreen.x, poleScreen.y - crossArm),
                end = Offset(poleScreen.x, poleScreen.y + crossArm),
                strokeWidth = 1.6.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = poleMarkerColor,
                radius = 3.2.dp.toPx(),
                center = poleScreen,
            )
            val poleLayout = if (isSouth) southPoleBadgeLayout else northPoleBadgeLayout
            drawText(
                textLayoutResult = poleLayout,
                topLeft = Offset(
                    x = poleScreen.x + 8.dp.toPx(),
                    y = poleScreen.y - poleLayout.size.height / 2f,
                ),
            )

            // 7. Optional static center pin (used in MapCard)
            if (showCenterPin) {
                val center = Offset(cx, cy)
                drawCircle(color = Color.White, radius = 7.dp.toPx(), center = center)
                drawCircle(color = Color(0xFFEA4335), radius = 5.dp.toPx(), center = center)
            }
        }
    }
}

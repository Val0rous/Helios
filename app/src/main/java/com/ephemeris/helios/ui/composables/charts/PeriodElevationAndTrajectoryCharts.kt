package com.ephemeris.helios.ui.composables.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ephemeris.helios.ui.theme.ChartAlphas
import com.ephemeris.helios.ui.theme.GoogleSansFlexRounded
import com.ephemeris.helios.ui.theme.LocalCustomColors
import com.ephemeris.helios.utils.calc.MetricSeries
import com.ephemeris.helios.utils.calc.PeriodTrajectoryData
import com.ephemeris.helios.utils.calc.TrajectoryCurve
import com.ephemeris.helios.utils.charts.IS_APPARENT_ELEVATION_DEFAULT
import com.ephemeris.helios.utils.charts.LocalTrajectoryCenterMode
import com.ephemeris.helios.utils.charts.transformApparentElevation
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val APPARENT_DEGREE_TICKS = listOf(-90, -56, -41, -30, -20, -10, 0, 10, 20, 30, 41, 56, 90)
private const val NOON_ELEVATION_MIN_DEG = -23.44f
private const val ELEVATION_MAX_DEG = 90f
private const val TRAJECTORY_BAND_STEPS = 360

/**
 * Descriptor for a single celestial body inside the unified [PeriodElevationChart].
 */
data class PeriodElevationSeries(
    val series: MetricSeries,
    val strokeColor: Color,
    val fillTopColor: Color? = null,
    val strokeWidthDp: Float = 1.9f,
    val calloutPrefix: String? = null,
    val drawIcon: (DrawScope.(iconSize: Float, isBelow: Boolean) -> Unit)? = null,
)

/**
 * Coordinate-mapping scope for optional background underlays (such as the seasonal Milky Way
 * nebula ribbon) inside [PeriodElevationChart].
 */
class PeriodElevationUnderlayScope(
    val zeroYPixel: Float,
    val mapX: (Float) -> Float,
    val mapYDeg: (Float) -> Float,
)

/**
 * Descriptor for a single celestial body inside the unified [PeriodTrajectoryChart].
 */
data class PeriodTrajectorySeries(
    val data: PeriodTrajectoryData,
    val bandColor: Color,
    val extremeColor: Color,
    val equinoxColor: Color,
    val todayColor: Color,
    val currentAzimuth: Float? = null,
    val currentAltitude: Float? = null,
    val showBand: Boolean = true,
    val showExtremeLines: Boolean = true,
    val showApexLabels: Boolean = false,
    val todayStrokeWidthDp: Float = 2.3f,
    val drawIcon: (DrawScope.(iconSize: Float, isBelow: Boolean) -> Unit)? = null,
)

/**
 * Coordinate-mapping scope for optional background underlays (such as the rotating Milky Way
 * band) inside [PeriodTrajectoryChart].
 */
class PeriodTrajectoryUnderlayScope(
    val zeroYPixel: Float,
    val shiftAz: (Float) -> Float,
    val mapX: (Float) -> Float,
    val mapYDeg: (Float) -> Float,
)

/**
 * Convenience overload for Sun, Moon, or Sun+Moon Combo Monthly/Yearly Elevation charts —
 * delegates directly to the unified multi-series [PeriodElevationChart].
 */
@Composable
fun PeriodElevationChart(
    primarySeries: MetricSeries?,
    isPrimaryMoon: Boolean,
    horizonAltDeg: Float,
    modifier: Modifier = Modifier,
    secondarySeries: MetricSeries? = null,
    isApparentElevation: Boolean = IS_APPARENT_ELEVATION_DEFAULT,
) {
    if (primarySeries == null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val colors = LocalCustomColors.current
    val primaryStroke = if (isPrimaryMoon) colors.moonPath else colors.sunPath
    val primaryFill = if (isPrimaryMoon) colors.fills.moonBackground else colors.fills.dayBackground
    val secondaryStroke = colors.moonPath
    val secondaryFill = colors.fills.moonBackground

    val seriesList = remember(
        primarySeries,
        secondarySeries,
        isPrimaryMoon,
        primaryStroke,
        primaryFill,
        secondaryStroke,
        secondaryFill,
    ) {
        buildList {
            if (secondarySeries != null) {
                add(
                    PeriodElevationSeries(
                        series = secondarySeries,
                        strokeColor = secondaryStroke.copy(alpha = 0.85f),
                        fillTopColor = secondaryFill.copy(alpha = 0.24f),
                        strokeWidthDp = 1.75f,
                    ),
                )
            }
            add(
                PeriodElevationSeries(
                    series = primarySeries,
                    strokeColor = primaryStroke,
                    fillTopColor = primaryFill.copy(alpha = 0.42f),
                    strokeWidthDp = 2.25f,
                    calloutPrefix = if (isPrimaryMoon) "Peak" else "Noon",
                ),
            )
        }
    }

    PeriodElevationChart(
        seriesList = seriesList,
        horizonAltDeg = horizonAltDeg,
        modifier = modifier,
        isApparentElevation = isApparentElevation,
    )
}

/**
 * Unified Monthly / Yearly Elevation chart supporting Sun, Moon, Sun+Moon Combo, and Space
 * (5 Planets + Milky Way) with identical axes, `sin`/`lin` projection, horizon line, and date marker.
 */
@Composable
fun PeriodElevationChart(
    seriesList: List<PeriodElevationSeries>,
    horizonAltDeg: Float,
    modifier: Modifier = Modifier,
    isApparentElevation: Boolean = IS_APPARENT_ELEVATION_DEFAULT,
    minDegOverride: Float? = null,
    backgroundUnderlay: (DrawScope.(PeriodElevationUnderlayScope) -> Unit)? = null,
) {
    val referenceSeries = seriesList.lastOrNull()?.series
    if (referenceSeries == null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val colors = LocalCustomColors.current
    val colorScheme = MaterialTheme.colorScheme
    val textMeasurer = rememberTextMeasurer()

    val baseLabelStyle = MaterialTheme.typography.labelSmall
    val labelStyle = remember(colors.chartLabel, baseLabelStyle) {
        baseLabelStyle.copy(
            fontFamily = GoogleSansFlexRounded,
            color = colors.chartLabel,
            fontSize = 9.5.sp,
            fontFeatureSettings = "tnum",
        )
    }
    val calloutStyle = remember(colorScheme.onSurface) {
        TextStyle(
            color = colorScheme.onSurface,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = GoogleSansFlexRounded,
            fontFeatureSettings = "tnum",
        )
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val topPad = 16.dp.toPx()
        val bottomPad = 16.dp.toPx()
        val plotW = size.width.coerceAtLeast(1f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

        val minDeg = minDegOverride ?: NOON_ELEVATION_MIN_DEG
        val maxDeg = ELEVATION_MAX_DEG

        fun projectY(deg: Float): Float = if (isApparentElevation) transformApparentElevation(deg) else deg
        val minY = projectY(minDeg)
        val maxY = projectY(maxDeg)
        val ySpan = (maxY - minY).coerceAtLeast(1f)

        val xRange = (referenceSeries.maxX - referenceSeries.minX).coerceAtLeast(1f)
        fun mapX(x: Float): Float = ((x - referenceSeries.minX) / xRange).coerceIn(0f, 1f) * plotW
        fun mapYDeg(deg: Float): Float = topPad + (1f - ((projectY(deg) - minY) / ySpan)) * plotH

        val horizonY = mapYDeg(horizonAltDeg)
        val clampedHorizonY = horizonY.coerceIn(0f, size.height)
        val gridDashEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()), 0f)
        val markerDashEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()), 0f)

        // 1. Full-bleed day & night backgrounds matching DailyChart
        drawRect(
            color = colorScheme.surface,
            topLeft = Offset(0f, 0f),
            size = Size(size.width, clampedHorizonY),
        )
        drawRect(
            color = colorScheme.surfaceVariant,
            topLeft = Offset(0f, clampedHorizonY),
            size = Size(size.width, (size.height - clampedHorizonY).coerceAtLeast(0f)),
        )

        // 2. Optional background underlay (e.g. seasonal Milky Way ribbon)
        if (backgroundUnderlay != null) {
            clipRect(left = 0f, top = 0f, right = size.width, bottom = size.height) {
                backgroundUnderlay(
                    PeriodElevationUnderlayScope(
                        zeroYPixel = clampedHorizonY,
                        mapX = ::mapX,
                        mapYDeg = ::mapYDeg,
                    ),
                )
            }
        }

        // 3. Curves & optional area fills clipped to full canvas
        clipRect(left = 0f, top = 0f, right = size.width, bottom = size.height) {
            for (item in seriesList) {
                drawSeriesCurve(
                    series = item.series,
                    strokeColor = item.strokeColor,
                    fillTopColor = item.fillTopColor,
                    baselineY = clampedHorizonY,
                    strokeWidthPx = item.strokeWidthDp.dp.toPx(),
                    mapX = ::mapX,
                    mapY = ::mapYDeg,
                )
            }
        }

        // 4. Solid horizon line matching DailyChart
        if (horizonY in 0f..size.height) {
            drawLine(
                color = colorScheme.outline,
                start = Offset(0f, horizonY),
                end = Offset(size.width, horizonY),
                strokeWidth = 1.5.dp.toPx(),
            )
        }

        // 5. Horizontal degree gridlines & inside-edge Y labels
        val ticks: List<Int> = if (isApparentElevation) {
            APPARENT_DEGREE_TICKS.filter { it >= minDeg && it <= maxDeg }
        } else {
            val startTick = ((minDeg / 15f).toInt() * 15).coerceAtLeast(-90)
            (startTick..90 step 15).toList()
        }
        val leftLabelPad = 4.dp.toPx()
        val horizontalGridColor = colorScheme.outline.copy(alpha = ChartAlphas.GRID_HORIZONTAL)
        for (deg in ticks) {
            val yPx = mapYDeg(deg.toFloat())
            if (deg != 0) {
                drawLine(
                    color = horizontalGridColor,
                    start = Offset(0f, yPx),
                    end = Offset(size.width, yPx),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = gridDashEffect,
                )
            }
            val txt = textMeasurer.measure("${deg}°", labelStyle)
            drawText(
                textLayoutResult = txt,
                topLeft = Offset(
                    x = leftLabelPad,
                    y = (yPx - txt.size.height / 2f).coerceIn(0f, size.height - txt.size.height),
                ),
            )
        }

        // 6. Full-height vertical gridlines & inside-bottom X labels
        val verticalGridColor = colorScheme.outlineVariant.copy(alpha = ChartAlphas.GRID_VERTICAL)
        val bottomLabelPad = 2.dp.toPx()
        for ((tx, label) in referenceSeries.xTicks) {
            val xPx = mapX(tx)
            if (xPx > 1f && xPx < size.width - 1f) {
                drawLine(
                    color = verticalGridColor,
                    start = Offset(xPx, 0f),
                    end = Offset(xPx, size.height),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            val measured = textMeasurer.measure(label, labelStyle)
            val lx = (xPx - measured.size.width / 2f)
                .coerceIn(leftLabelPad, (size.width - measured.size.width - leftLabelPad).coerceAtLeast(leftLabelPad))
            drawText(
                textLayoutResult = measured,
                topLeft = Offset(lx, size.height - measured.size.height - bottomLabelPad),
            )
        }

        // 7. Current date vertical marker + live body icons / dots
        val curX = mapX(referenceSeries.currentX)
        drawLine(
            color = colors.dropLine.copy(alpha = 0.55f),
            start = Offset(curX, 0f),
            end = Offset(curX, size.height),
            strokeWidth = 1.dp.toPx(),
            pathEffect = markerDashEffect,
        )

        for ((index, item) in seriesList.withIndex()) {
            val curVal = item.series.currentY
            if (!curVal.isFinite()) continue
            val curY = mapYDeg(curVal).coerceIn(6.dp.toPx(), size.height - 6.dp.toPx())
            val isBelow = curVal < horizonAltDeg

            if (item.drawIcon != null) {
                val iconSizePx = (if (isBelow) 11.dp else 16.dp).toPx()
                translate(left = curX - iconSizePx / 2f, top = curY - iconSizePx / 2f) {
                    item.drawIcon.invoke(this, iconSizePx, isBelow)
                }
            } else {
                val isTopPrimary = index == seriesList.lastIndex
                drawCircle(
                    color = colorScheme.surface,
                    radius = (if (isTopPrimary) 5.5f else 4.5f).dp.toPx(),
                    center = Offset(curX, curY),
                )
                drawCircle(
                    color = item.strokeColor,
                    radius = (if (isTopPrimary) 4.0f else 3.2f).dp.toPx(),
                    center = Offset(curX, curY),
                )
            }

            if (item.calloutPrefix != null) {
                val labelText = "${item.calloutPrefix} ${curVal.roundToInt()}°"
                val measured = textMeasurer.measure(labelText, calloutStyle)
                val minBadgeX = 30.dp.toPx()
                val maxBadgeX = (size.width - measured.size.width - 6.dp.toPx()).coerceAtLeast(minBadgeX)
                val badgeX = (curX + 6.dp.toPx()).let { candidate ->
                    if (candidate > maxBadgeX) {
                        (curX - measured.size.width - 6.dp.toPx()).coerceIn(minBadgeX, maxBadgeX)
                    } else {
                        candidate.coerceIn(minBadgeX, maxBadgeX)
                    }
                }
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(badgeX, 4.dp.toPx()),
                )
            }
        }
    }
}

/**
 * Convenience overload for Sun, Moon, or Sun+Moon Combo Monthly/Yearly Trajectory charts —
 * delegates directly to the unified multi-series [PeriodTrajectoryChart].
 */
@Composable
fun PeriodTrajectoryChart(
    sunData: PeriodTrajectoryData?,
    moonData: PeriodTrajectoryData? = null,
    currentSunAzimuth: Float? = null,
    currentSunAltitude: Float? = null,
    currentMoonAzimuth: Float? = null,
    currentMoonAltitude: Float? = null,
    modifier: Modifier = Modifier,
    isApparentElevation: Boolean = IS_APPARENT_ELEVATION_DEFAULT,
) {
    if (sunData == null && moonData == null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val colors = LocalCustomColors.current
    val seriesList = remember(
        sunData,
        moonData,
        currentSunAzimuth,
        currentSunAltitude,
        currentMoonAzimuth,
        currentMoonAltitude,
        colors,
    ) {
        buildList {
            if (moonData != null) {
                add(
                    PeriodTrajectorySeries(
                        data = moonData,
                        bandColor = colors.fills.moonBackground.copy(alpha = if (sunData != null) 0.14f else 0.24f),
                        extremeColor = colors.moonPath.copy(alpha = 0.45f),
                        equinoxColor = colors.moonPath.copy(alpha = 0.30f),
                        todayColor = colors.moonPath,
                        currentAzimuth = currentMoonAzimuth,
                        currentAltitude = currentMoonAltitude,
                        showApexLabels = sunData == null,
                    ),
                )
            }
            if (sunData != null) {
                add(
                    PeriodTrajectorySeries(
                        data = sunData,
                        bandColor = colors.fills.dayBackground.copy(alpha = 0.22f),
                        extremeColor = colors.sunPath.copy(alpha = 0.55f),
                        equinoxColor = colors.sunPath.copy(alpha = 0.38f),
                        todayColor = colors.sunPath,
                        currentAzimuth = currentSunAzimuth,
                        currentAltitude = currentSunAltitude,
                        showApexLabels = true,
                    ),
                )
            }
        }
    }

    PeriodTrajectoryChart(
        seriesList = seriesList,
        modifier = modifier,
        isApparentElevation = isApparentElevation,
    )
}

/**
 * Unified Monthly / Yearly Trajectory chart supporting Sun, Moon, Sun+Moon Combo, and Space
 * (5 Planets + rotating Milky Way background band).
 */
@Composable
fun PeriodTrajectoryChart(
    seriesList: List<PeriodTrajectorySeries>,
    modifier: Modifier = Modifier,
    isApparentElevation: Boolean = IS_APPARENT_ELEVATION_DEFAULT,
    sharedBandData: PeriodTrajectoryData? = null,
    sharedBandColor: Color = Color.Transparent,
    backgroundUnderlay: (DrawScope.(PeriodTrajectoryUnderlayScope) -> Unit)? = null,
) {
    val primary = seriesList.lastOrNull()?.data
    if (primary == null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val colors = LocalCustomColors.current
    val colorScheme = MaterialTheme.colorScheme
    val textMeasurer = rememberTextMeasurer()

    val baseLabelStyle = MaterialTheme.typography.labelSmall
    val labelStyle = remember(colors.chartLabel, baseLabelStyle) {
        baseLabelStyle.copy(
            fontFamily = GoogleSansFlexRounded,
            color = colors.chartLabel,
            fontSize = 9.5.sp,
            fontFeatureSettings = "tnum",
        )
    }
    val legendStyle = remember(colors.chartLabel) {
        TextStyle(
            color = colors.chartLabel.copy(alpha = 0.85f),
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = GoogleSansFlexRounded,
        )
    }

    val trajectoryCenterMode = LocalTrajectoryCenterMode.current
    val shiftNorth = trajectoryCenterMode.shouldShiftToNorth(primary.shiftToNorthCenter)

    val sharedBandIntervals = remember(sharedBandData, shiftNorth) {
        sharedBandData?.let { precomputeTrajectoryIntervals(it, shiftNorth) }
    }
    val seriesIntervals = remember(seriesList, shiftNorth) {
        seriesList.map { s ->
            if (s.showBand) precomputeTrajectoryIntervals(s.data, shiftNorth) else null
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val topPad = 16.dp.toPx()
        val bottomPad = 16.dp.toPx()
        val plotW = size.width.coerceAtLeast(1f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

        val minY = -90f
        val maxY = 90f

        fun shiftAz(az: Float): Float = if (shiftNorth) ((az + 180f) % 360f + 360f) % 360f else ((az % 360f) + 360f) % 360f
        fun mapX(shiftedAz: Float): Float = (shiftedAz / 360f).coerceIn(0f, 1f) * plotW
        fun mapY(alt: Float): Float {
            val projected = if (isApparentElevation) transformApparentElevation(alt) else alt
            return topPad + (1f - ((projected - minY) / (maxY - minY)).coerceIn(0f, 1f)) * plotH
        }

        val gridDashEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()), 0f)
        val horizonY = mapY(primary.horizonAltDeg)

        // 1. Full-bleed day & night backgrounds matching DailyChart
        drawRect(
            color = colorScheme.surface,
            topLeft = Offset(0f, 0f),
            size = Size(size.width, horizonY),
        )
        drawRect(
            color = colorScheme.surfaceVariant,
            topLeft = Offset(0f, horizonY),
            size = Size(size.width, (size.height - horizonY).coerceAtLeast(0f)),
        )

        // 2. Optional background underlay (e.g. rotating Milky Way band) + swept sky bands & curves
        clipRect(left = 0f, top = 0f, right = size.width, bottom = size.height) {
            backgroundUnderlay?.invoke(
                this,
                PeriodTrajectoryUnderlayScope(
                    zeroYPixel = horizonY,
                    shiftAz = ::shiftAz,
                    mapX = ::mapX,
                    mapYDeg = ::mapY,
                ),
            )

            if (sharedBandIntervals != null && sharedBandColor.alpha > 0.001f) {
                drawTrajectoryBandIntervals(
                    bandIntervals = sharedBandIntervals,
                    bandColor = sharedBandColor,
                    mapX = ::mapX,
                    mapY = ::mapY,
                )
            }

            for (idx in seriesList.indices) {
                val item = seriesList[idx]
                drawTrajectoryBundle(
                    data = item.data,
                    bandIntervals = seriesIntervals[idx],
                    bandColor = item.bandColor,
                    extremeColor = item.extremeColor,
                    equinoxColor = item.equinoxColor,
                    todayColor = item.todayColor,
                    todayStrokeWidthDp = item.todayStrokeWidthDp,
                    showExtremeLines = item.showExtremeLines,
                    shiftAz = ::shiftAz,
                    mapX = ::mapX,
                    mapY = ::mapY,
                    textMeasurer = if (item.showApexLabels) textMeasurer else null,
                    legendStyle = legendStyle,
                )
            }
        }

        // 3. Solid horizon line matching DailyChart
        drawLine(
            color = colorScheme.outline,
            start = Offset(0f, horizonY),
            end = Offset(size.width, horizonY),
            strokeWidth = 1.5.dp.toPx(),
        )

        // 4. Horizontal degree gridlines & all 13 Y-axis labels matching DailyChart (both sin & lin)
        val degTicks = if (isApparentElevation) APPARENT_DEGREE_TICKS else (-90..90 step 15).toList()
        val leftLabelPad = 4.dp.toPx()
        val horizontalGridColor = colorScheme.outline.copy(alpha = ChartAlphas.GRID_HORIZONTAL)
        for (deg in degTicks) {
            val yPx = mapY(deg.toFloat())
            if (deg != 0) {
                drawLine(
                    color = horizontalGridColor,
                    start = Offset(0f, yPx),
                    end = Offset(size.width, yPx),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = gridDashEffect,
                )
            }
            val txt = textMeasurer.measure("${deg}°", labelStyle)
            drawText(
                textLayoutResult = txt,
                topLeft = Offset(
                    x = leftLabelPad,
                    y = yPx - (txt.size.height / 2f),
                ),
            )
        }

        // 5. Full-height vertical gridlines & degree X-axis labels matching DailyChart (30° intervals)
        val verticalGridColor = colorScheme.outlineVariant.copy(alpha = ChartAlphas.GRID_VERTICAL)
        val bottomLabelPad = 2.dp.toPx()
        for (az in 30..330 step 30) {
            val xPx = mapX(az.toFloat())
            drawLine(
                color = verticalGridColor,
                start = Offset(xPx, 0f),
                end = Offset(xPx, size.height),
                strokeWidth = 1.dp.toPx(),
            )
            val realAzimuth = if (shiftNorth) (az + 180) % 360 else az
            val text = "${if (realAzimuth == 360 || realAzimuth == 0) 0 else realAzimuth}°"
            val txt = textMeasurer.measure(text, labelStyle)
            drawText(
                textLayoutResult = txt,
                topLeft = Offset(
                    x = xPx - (txt.size.width / 2.5f),
                    y = size.height - txt.size.height - bottomLabelPad,
                ),
            )
        }

        // 6. Live body icons / markers on today's trajectory
        for ((index, item) in seriesList.withIndex()) {
            val az = item.currentAzimuth ?: continue
            val alt = item.currentAltitude ?: continue
            val px = mapX(shiftAz(az))
            val py = mapY(alt)
            val isBelow = alt < item.data.horizonAltDeg

            if (item.drawIcon != null) {
                val iconSizePx = (if (isBelow) 11.5.dp else 19.dp).toPx()
                if (!isBelow) {
                    clipRect(bottom = horizonY - 1.5f) {
                        translate(left = px - iconSizePx / 2f, top = py - iconSizePx / 2f) {
                            item.drawIcon.invoke(this, iconSizePx, false)
                        }
                    }
                } else {
                    translate(left = px - iconSizePx / 2f, top = py - iconSizePx / 2f) {
                        item.drawIcon.invoke(this, iconSizePx, true)
                    }
                }
            } else {
                val isTopPrimary = index == seriesList.lastIndex
                drawCircle(
                    color = colorScheme.surface,
                    radius = (if (isTopPrimary) 6.0f else 5.5f).dp.toPx(),
                    center = Offset(px, py),
                )
                drawCircle(
                    color = if (isTopPrimary && item.todayColor == colors.sunPath) colors.sun else item.todayColor,
                    radius = (if (isTopPrimary) 4.5f else 4.0f).dp.toPx(),
                    center = Offset(px, py),
                )
            }
        }
    }
}

/**
 * Exact closed-form altitude intervals in `[-90°, +90°]` where a celestial body whose declination
 * sweeps continuously across `[decMin, decMax]` can appear at observer latitude [latRad] and
 * true azimuth [azRad].
 */
internal fun computeTrajectoryAltitudeIntervals(
    latRad: Double,
    azRad: Double,
    sinDecMin: Double,
    sinDecMax: Double,
): List<Pair<Float, Float>> {
    val a = sin(latRad)
    val b = cos(latRad) * cos(azRad)
    val r = hypot(a, b)
    val loDec = min(sinDecMin, sinDecMax)
    val hiDec = max(sinDecMin, sinDecMax)

    if (r < 1e-9) {
        return if (0.0 in loDec..hiDec) listOf(-90f to 90f) else emptyList()
    }

    val vMin = loDec / r
    val vMax = hiDec / r
    if (vMax < -1.0 || vMin > 1.0) return emptyList()

    val cMin = vMin.coerceIn(-1.0, 1.0)
    val cMax = vMax.coerceIn(-1.0, 1.0)
    val tMin = asin(cMin)
    val tMax = asin(cMax)

    val alpha = atan2(b, a)
    val uLo = alpha - PI / 2.0
    val uHi = alpha + PI / 2.0

    val raw = ArrayList<Pair<Double, Double>>(4)
    val twoPi = 2.0 * PI
    for (k in -1..1) {
        val offset = k * twoPi
        val rL = max(tMin + offset, uLo)
        val rH = min(tMax + offset, uHi)
        if (rH > rL + 1e-9) {
            raw.add((rL - alpha) to (rH - alpha))
        }
        val fL = max(PI - tMax + offset, uLo)
        val fH = min(PI - tMin + offset, uHi)
        if (fH > fL + 1e-9) {
            raw.add((fL - alpha) to (fH - alpha))
        }
    }
    if (raw.isEmpty()) return emptyList()

    raw.sortBy { it.first }
    val merged = ArrayList<Pair<Float, Float>>(2)
    var curL = raw[0].first
    var curH = raw[0].second
    for (i in 1 until raw.size) {
        val (nL, nH) = raw[i]
        if (nL <= curH + 1e-6) {
            if (nH > curH) curH = nH
        } else {
            merged.add(
                Math.toDegrees(curL).toFloat().coerceIn(-90f, 90f) to
                    Math.toDegrees(curH).toFloat().coerceIn(-90f, 90f),
            )
            curL = nL
            curH = nH
        }
    }
    merged.add(
        Math.toDegrees(curL).toFloat().coerceIn(-90f, 90f) to
            Math.toDegrees(curH).toFloat().coerceIn(-90f, 90f),
    )
    return merged
}

private fun precomputeTrajectoryIntervals(
    data: PeriodTrajectoryData,
    shiftNorth: Boolean,
    steps: Int = TRAJECTORY_BAND_STEPS,
): Array<List<Pair<Float, Float>>> {
    val latRad = Math.toRadians(data.latitudeDeg.toDouble())
    val sinDecMin = sin(Math.toRadians(data.minDeclinationDeg.toDouble()))
    val sinDecMax = sin(Math.toRadians(data.maxDeclinationDeg.toDouble()))
    return Array(steps + 1) { k ->
        val sAz = k * (360.0 / steps)
        val trueAz = if (shiftNorth) (sAz + 180.0) % 360.0 else sAz
        computeTrajectoryAltitudeIntervals(latRad, Math.toRadians(trueAz), sinDecMin, sinDecMax)
    }
}

private fun DrawScope.drawTrajectoryBandIntervals(
    bandIntervals: Array<List<Pair<Float, Float>>>,
    bandColor: Color,
    mapX: (Float) -> Float,
    mapY: (Float) -> Float,
) {
    val steps = bandIntervals.size - 1
    if (steps < 1) return
    val bandPath = Path()
    val azStep = 360f / steps
    for (k in 0 until steps) {
        val prev = bandIntervals[k]
        val curr = bandIntervals[k + 1]
        if (prev.isEmpty() && curr.isEmpty()) continue
        val x0 = mapX(k * azStep)
        val x1 = mapX((k + 1) * azStep)

        when {
            prev.size == 1 && curr.size == 1 -> {
                bandPath.moveTo(x0, mapY(prev[0].second))
                bandPath.lineTo(x1, mapY(curr[0].second))
                bandPath.lineTo(x1, mapY(curr[0].first))
                bandPath.lineTo(x0, mapY(prev[0].first))
                bandPath.close()
            }

            prev.size == 2 && curr.size == 2 -> {
                for (j in 0..1) {
                    bandPath.moveTo(x0, mapY(prev[j].second))
                    bandPath.lineTo(x1, mapY(curr[j].second))
                    bandPath.lineTo(x1, mapY(curr[j].first))
                    bandPath.lineTo(x0, mapY(prev[j].first))
                    bandPath.close()
                }
            }

            prev.size == 2 && curr.size == 1 -> {
                val xMid = (x0 + x1) * 0.5f
                val yPinch = mapY((prev[0].second + prev[1].first) * 0.5f)
                bandPath.moveTo(x0, mapY(prev[1].second))
                bandPath.lineTo(x1, mapY(curr[0].second))
                bandPath.lineTo(x1, mapY(curr[0].first))
                bandPath.lineTo(x0, mapY(prev[0].first))
                bandPath.lineTo(x0, mapY(prev[0].second))
                bandPath.lineTo(xMid, yPinch)
                bandPath.lineTo(x0, mapY(prev[1].first))
                bandPath.close()
            }

            prev.size == 1 && curr.size == 2 -> {
                val xMid = (x0 + x1) * 0.5f
                val yPinch = mapY((curr[0].second + curr[1].first) * 0.5f)
                bandPath.moveTo(x0, mapY(prev[0].second))
                bandPath.lineTo(x1, mapY(curr[1].second))
                bandPath.lineTo(x1, mapY(curr[1].first))
                bandPath.lineTo(xMid, yPinch)
                bandPath.lineTo(x1, mapY(curr[0].second))
                bandPath.lineTo(x1, mapY(curr[0].first))
                bandPath.lineTo(x0, mapY(prev[0].first))
                bandPath.close()
            }

            prev.isEmpty() -> {
                for (c in curr) {
                    val yMid = mapY((c.first + c.second) * 0.5f)
                    bandPath.moveTo(x0, yMid)
                    bandPath.lineTo(x1, mapY(c.second))
                    bandPath.lineTo(x1, mapY(c.first))
                    bandPath.close()
                }
            }

            curr.isEmpty() -> {
                for (p in prev) {
                    val yMid = mapY((p.first + p.second) * 0.5f)
                    bandPath.moveTo(x0, mapY(p.second))
                    bandPath.lineTo(x1, yMid)
                    bandPath.lineTo(x0, mapY(p.first))
                    bandPath.close()
                }
            }
        }
    }
    drawPath(path = bandPath, color = bandColor)
}

private fun DrawScope.drawTrajectoryBundle(
    data: PeriodTrajectoryData,
    bandIntervals: Array<List<Pair<Float, Float>>>?,
    bandColor: Color,
    extremeColor: Color,
    equinoxColor: Color,
    todayColor: Color,
    todayStrokeWidthDp: Float,
    showExtremeLines: Boolean,
    shiftAz: (Float) -> Float,
    mapX: (Float) -> Float,
    mapY: (Float) -> Float,
    textMeasurer: TextMeasurer?,
    legendStyle: TextStyle,
) {
    if (bandIntervals != null) {
        drawTrajectoryBandIntervals(bandIntervals, bandColor, mapX, mapY)
    }

    if (showExtremeLines) {
        val dashThin = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
        val dotThin = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx()))

        drawWrappedTrajectory(data.highExtreme, extremeColor, 1.3.dp.toPx(), dashThin, shiftAz, mapX, mapY)
        drawWrappedTrajectory(data.lowExtreme, extremeColor, 1.3.dp.toPx(), dashThin, shiftAz, mapX, mapY)

        data.middleCurve?.let {
            drawWrappedTrajectory(it, equinoxColor, 1.1.dp.toPx(), dotThin, shiftAz, mapX, mapY)
        }
    }

    drawWrappedTrajectory(data.todayCurve, todayColor, todayStrokeWidthDp.dp.toPx(), null, shiftAz, mapX, mapY)

    if (textMeasurer != null) {
        fun drawApexLabel(curve: TrajectoryCurve, offsetY: Float) {
            val peakIdx = curve.altitudes.indices.maxByOrNull { curve.altitudes[it] } ?: return
            val x = mapX(shiftAz(curve.azimuths[peakIdx]))
            val y = mapY(curve.altitudes[peakIdx]) + offsetY
            val short = curve.label.substringBefore(" ")
            val m = textMeasurer.measure(short, legendStyle)
            drawText(
                textLayoutResult = m,
                topLeft = Offset(
                    (x - m.size.width / 2f).coerceIn(28.dp.toPx(), (size.width - m.size.width - 6.dp.toPx()).coerceAtLeast(28.dp.toPx())),
                    y.coerceIn(4.dp.toPx(), (size.height - 18.dp.toPx() - m.size.height).coerceAtLeast(4.dp.toPx())),
                ),
            )
        }
        drawApexLabel(data.highExtreme, -13.dp.toPx())
        drawApexLabel(data.lowExtreme, 3.dp.toPx())
    }
}

private fun DrawScope.drawWrappedTrajectory(
    curve: TrajectoryCurve,
    color: Color,
    strokeWidthPx: Float,
    pathEffect: PathEffect?,
    shiftAz: (Float) -> Float,
    mapX: (Float) -> Float,
    mapY: (Float) -> Float,
) {
    if (curve.azimuths.isEmpty()) return
    val path = Path()
    var prevAz = Float.NaN
    for (i in curve.azimuths.indices) {
        val az = shiftAz(curve.azimuths[i])
        val alt = curve.altitudes[i]
        val x = mapX(az)
        val y = mapY(alt)
        if (prevAz.isNaN() || abs(az - prevAz) > 120f) {
            path.moveTo(x, y)
        } else {
            path.lineTo(x, y)
        }
        prevAz = az
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(
            width = strokeWidthPx,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
            pathEffect = pathEffect,
        ),
    )
}

private fun DrawScope.drawSeriesCurve(
    series: MetricSeries,
    strokeColor: Color,
    fillTopColor: Color?,
    baselineY: Float,
    strokeWidthPx: Float,
    mapX: (Float) -> Float,
    mapY: (Float) -> Float,
) {
    val n = series.xValues.size
    if (n < 2) return
    val strokePath = Path()
    val fillPath = if (fillTopColor != null) Path() else null

    var i = 0
    while (i < n) {
        while (i < n && !series.yValues[i].isFinite()) i++
        if (i >= n) break
        val segStart = i
        while (i < n && series.yValues[i].isFinite()) i++
        val segEnd = i - 1

        val startX = mapX(series.xValues[segStart])
        val startY = mapY(series.yValues[segStart])
        strokePath.moveTo(startX, startY)
        fillPath?.moveTo(startX, baselineY)
        fillPath?.lineTo(startX, startY)

        for (k in segStart + 1..segEnd) {
            val px = mapX(series.xValues[k])
            val py = mapY(series.yValues[k])
            strokePath.lineTo(px, py)
            fillPath?.lineTo(px, py)
        }
        fillPath?.lineTo(mapX(series.xValues[segEnd]), baselineY)
        fillPath?.close()
    }

    if (fillPath != null && fillTopColor != null) {
        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                0f to fillTopColor,
                1f to fillTopColor.copy(alpha = 0.03f),
            ),
        )
    }
    drawPath(
        path = strokePath,
        color = strokeColor,
        style = Stroke(
            width = strokeWidthPx,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        ),
    )
}

package com.ephemeris.helios.ui.composables.charts

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ephemeris.helios.R
import com.ephemeris.helios.ui.composables.SolarColorMap
import com.ephemeris.helios.ui.theme.ChartAlphas
import com.ephemeris.helios.ui.theme.CustomColorScheme
import com.ephemeris.helios.ui.theme.GoogleSansFlexRounded
import com.ephemeris.helios.ui.theme.LocalCustomColors
import com.ephemeris.helios.utils.LightPhasePreferences
import com.ephemeris.helios.utils.LocalIs24HourFormat
import com.ephemeris.helios.utils.formatAxisHourTick
import com.ephemeris.helios.utils.calc.DailyVelocityData
import com.ephemeris.helios.utils.calc.LunarIlluminationData
import com.ephemeris.helios.utils.calc.MetricSeries
import com.ephemeris.helios.utils.calc.OrbitSnapshot
import com.ephemeris.helios.utils.calc.YearlyEotData
import com.ephemeris.helios.utils.calc.YearlyMoonRiseSetData
import com.ephemeris.helios.utils.calc.YearlySunRiseSetData
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// =========================================================================
// 1. GENERIC INTERACTIVE LINE / AREA CHART (Daily, Weekly, Monthly, Yearly)
// =========================================================================

/**
 * Logarithmic Y-axis configuration using the exact `log10(y * scale + 1)` transform
 * from the original daily charts so extreme Shadows, Air Mass, and Illuminance values
 * are never clipped.
 */
data class LogAxisConfig(
    val scale: Float,
    val ticks: List<Float>,
    val floorMaxY: Float = 0f,
)

/**
 * Preserves Helios's signature per-metric color gradients from the original daily charts
 * and adapts gracefully when values exceed nominal bounds.
 */
sealed class MetricChartFillStyle {
    data object Solid : MetricChartFillStyle()
    data class IrradianceGradient(val nominalMax: Float = 950f) : MetricChartFillStyle()
    data class UvBands(
        val isMwPerM2: Boolean = false,
        val isTotalErythemal: Boolean = true,
        val nominalMaxMw: Float = 60_000f,
    ) : MetricChartFillStyle()
    data class IlluminanceGradient(val nominalMax: Float) : MetricChartFillStyle()
    data object ShadowGradient : MetricChartFillStyle()
    data object AirMassGradient : MetricChartFillStyle()
    data class ColorTempGradient(val isMoon: Boolean = false) : MetricChartFillStyle()
    data object DistanceRedBlueGradient : MetricChartFillStyle()
    data object DeclinationSignedGradient : MetricChartFillStyle()
}

private val DISTANCE_NEAR_RED = Color(0xFFD32F2F)
private val DISTANCE_FAR_BLUE = Color(0xFF0288D1)
private val IRRADIANCE_OVERDRIVE_PEAK = Color(0xFFD84315)
private val UV_EXTREME_DEEP_VIOLET = Color(0xFF4A148C)

@Composable
fun GenericMetricLineChart(
    series: MetricSeries?,
    strokeColor: Color,
    fillColor: Color,
    modifier: Modifier = Modifier,
    isSigned: Boolean = false,
    fixedMinY: Float? = null,
    fixedMaxY: Float? = null,
    explicitYTicks: List<Float>? = null,
    yAxisUnit: String? = null,
    logAxis: LogAxisConfig? = null,
    fillStyle: MetricChartFillStyle = MetricChartFillStyle.Solid,
    formatY: (Float) -> String = { formatSmartNumber(it) },
) {
    if (series == null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val colors = LocalCustomColors.current
    val colorScheme = MaterialTheme.colorScheme
    val is24Hour = LocalIs24HourFormat.current
    val textMeasurer = rememberTextMeasurer()

    val labelStyle = remember(colors.chartLabel) {
        TextStyle(
            color = colors.chartLabel,
            fontSize = 10.sp,
            fontFamily = GoogleSansFlexRounded,
            fontFeatureSettings = "tnum",
        )
    }
    val unitStyle = remember(colors.chartLabel) {
        TextStyle(
            color = colors.chartLabel.copy(alpha = 0.82f),
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = GoogleSansFlexRounded,
        )
    }

    val finiteValues = remember(series.yValues) {
        series.yValues.filter { it.isFinite() }
    }

    val (minY, maxY) = remember(finiteValues, isSigned, fixedMinY, fixedMaxY, logAxis) {
        if (logAxis != null) {
            val rawMax = finiteValues.maxOrNull() ?: 0f
            0f to max(logAxis.floorMaxY, rawMax).coerceAtLeast(1e-4f)
        } else if (fixedMinY != null && fixedMaxY != null) {
            val rawMin = finiteValues.minOrNull() ?: fixedMinY
            val rawMax = finiteValues.maxOrNull() ?: fixedMaxY
            min(fixedMinY, rawMin) to max(fixedMaxY, rawMax)
        } else if (finiteValues.isEmpty()) {
            0f to 1f
        } else {
            val rawMin = finiteValues.min()
            val rawMax = finiteValues.max()
            if (isSigned) {
                val bound = max(abs(rawMin), abs(rawMax)).coerceAtLeast(1e-4f) * 1.12f
                -bound to bound
            } else {
                val span = (rawMax - rawMin).takeIf { it > 1e-4f } ?: (rawMax.coerceAtLeast(1e-4f) * 0.1f)
                val lo = fixedMinY ?: if (rawMin >= 0f && rawMin < rawMax * 0.35f) 0f else (rawMin - span * 0.12f)
                val hi = fixedMaxY ?: (rawMax + span * 0.12f)
                lo to hi.coerceAtLeast(lo + 1e-4f)
            }
        }
    }

    Canvas(
        modifier = modifier.fillMaxSize(),
    ) {
        val leftPad = 46.dp.toPx()
        val rightPad = 12.dp.toPx()
        val topPad = if (yAxisUnit != null) 20.dp.toPx() else 12.dp.toPx()
        val bottomPad = 20.dp.toPx()
        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

        val xRange = (series.maxX - series.minX).coerceAtLeast(1e-4f)
        val yRange = (maxY - minY).coerceAtLeast(1e-5f)

        val logMin = if (logAxis != null) log10(minY.coerceAtLeast(0f) * logAxis.scale + 1f) else 0f
        val logMax = if (logAxis != null) log10(maxY.coerceAtLeast(0f) * logAxis.scale + 1f) else 1f
        val logSpan = (logMax - logMin).coerceAtLeast(1e-5f)

        fun mapX(x: Float): Float = leftPad + ((x - series.minX) / xRange).coerceIn(0f, 1f) * plotW
        fun mapY(y: Float): Float = if (logAxis != null) {
            val ly = log10(y.coerceAtLeast(0f) * logAxis.scale + 1f)
            topPad + (1f - ((ly - logMin) / logSpan).coerceIn(0f, 1f)) * plotH
        } else {
            topPad + (1f - ((y - minY) / yRange).coerceIn(0f, 1f)) * plotH
        }

        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))

        if (!yAxisUnit.isNullOrBlank()) {
            val unitLbl = textMeasurer.measure(yAxisUnit, unitStyle)
            drawText(
                textLayoutResult = unitLbl,
                topLeft = Offset(
                    (leftPad - unitLbl.size.width - 4.dp.toPx()).coerceAtLeast(0f),
                    1.dp.toPx(),
                ),
            )
        }

        // Y-axis gridlines & labels
        val yTickValues: List<Float> = when {
            explicitYTicks != null -> explicitYTicks.filter { it in (minY - yRange * 0.015f)..(maxY + yRange * 0.015f) }
            logAxis != null -> logAxis.ticks.filter { it <= maxY * 1.001f }
            else -> {
                val ySteps = 4
                (0..ySteps).map { s -> minY + (s.toFloat() / ySteps) * (maxY - minY) }
            }
        }

        val minLabelGapPx = if (explicitYTicks != null) 7.dp.toPx() else 9.dp.toPx()
        var lastLabelY = Float.POSITIVE_INFINITY
        for (v in yTickValues) {
            val yPx = mapY(v)
            val isZeroLine = (isSigned && abs(v) < yRange * 0.02f) || (logAxis != null && v == 0f)
            drawLine(
                color = colorScheme.onSurfaceVariant.copy(
                    alpha = if (isZeroLine) 0.45f else ChartAlphas.GRID_HORIZONTAL * 0.7f,
                ),
                start = Offset(leftPad, yPx),
                end = Offset(leftPad + plotW, yPx),
                strokeWidth = if (isZeroLine) 1.dp.toPx() else 0.75.dp.toPx(),
                pathEffect = if (isZeroLine) null else dash,
            )
            if (isZeroLine || abs(yPx - lastLabelY) >= minLabelGapPx) {
                val lbl = textMeasurer.measure(formatY(v), labelStyle)
                drawText(
                    textLayoutResult = lbl,
                    topLeft = Offset(
                        (leftPad - lbl.size.width - 4.dp.toPx()).coerceAtLeast(0f),
                        (yPx - lbl.size.height / 2f).coerceIn(0f, size.height - lbl.size.height),
                    ),
                )
                lastLabelY = yPx
            }
        }

        // X ticks
        val isDailyHourAxis = series.minX == 0f && series.maxX == 24f
        for ((tx, label) in series.xTicks) {
            val xPx = mapX(tx)
            drawLine(
                color = colorScheme.onSurfaceVariant.copy(alpha = ChartAlphas.GRID_VERTICAL),
                start = Offset(xPx, topPad),
                end = Offset(xPx, topPad + plotH),
                strokeWidth = 0.75.dp.toPx(),
            )
            val displayLabel = if (isDailyHourAxis && label.toIntOrNull() != null) {
                formatAxisHourTick(tx.roundToInt(), is24Hour)
            } else {
                label
            }
            val lbl = textMeasurer.measure(displayLabel, labelStyle)
            drawText(
                textLayoutResult = lbl,
                topLeft = Offset(
                    (xPx - lbl.size.width / 2f).coerceIn(leftPad, size.width - lbl.size.width - 2.dp.toPx()),
                    topPad + plotH + 4.dp.toPx(),
                ),
            )
        }

        val baselineY = if (isSigned) mapY(0f) else topPad + plotH

        // Build contiguous segments (skipping NaN gaps)
        val strokePath = Path()
        val fillPath = Path()
        val n = series.xValues.size
        var i = 0
        while (i < n) {
            while (i < n && !series.yValues[i].isFinite()) i++
            if (i >= n) break
            val segStart = i
            while (i < n && series.yValues[i].isFinite()) i++
            val segEnd = i - 1

            val sx = mapX(series.xValues[segStart])
            val sy = mapY(series.yValues[segStart])
            strokePath.moveTo(sx, sy)
            fillPath.moveTo(sx, baselineY)
            fillPath.lineTo(sx, sy)
            for (k in segStart + 1..segEnd) {
                val px = mapX(series.xValues[k])
                val py = mapY(series.yValues[k])
                strokePath.lineTo(px, py)
                fillPath.lineTo(px, py)
            }
            fillPath.lineTo(mapX(series.xValues[segEnd]), baselineY)
            fillPath.close()
        }

        clipRect(leftPad, topPad, leftPad + plotW, topPad + plotH) {
            when (fillStyle) {
                MetricChartFillStyle.Solid -> {
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            0f to fillColor.copy(alpha = 0.42f),
                            1f to fillColor.copy(alpha = 0.04f),
                            startY = topPad,
                            endY = topPad + plotH,
                        ),
                    )
                    drawPath(
                        path = strokePath,
                        color = strokeColor,
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }

                is MetricChartFillStyle.IrradianceGradient -> {
                    val brush = buildSeriesHorizontalBrush(series, leftPad, plotW) { v ->
                        val frac = (v / fillStyle.nominalMax.coerceAtLeast(1e-3f)).coerceAtLeast(0f)
                        when {
                            frac <= 0.5f -> lerp(colors.fills.irrLow, colors.fills.irrMid, frac * 2f)
                            frac <= 1.0f -> lerp(colors.fills.irrMid, colors.fills.irrHigh, (frac - 0.5f) * 2f)
                            else -> lerp(
                                colors.fills.irrHigh,
                                IRRADIANCE_OVERDRIVE_PEAK.copy(alpha = colors.fills.irrHigh.alpha),
                                ((frac - 1f) / 0.35f).coerceIn(0f, 1f),
                            )
                        }
                    }
                    drawPath(path = fillPath, brush = brush)
                    drawPath(
                        path = strokePath,
                        color = strokeColor,
                        style = Stroke(width = 2.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }

                is MetricChartFillStyle.UvBands -> {
                    clipPath(fillPath) {
                        if (!fillStyle.isMwPerM2 || fillStyle.isTotalErythemal) {
                            val divisor = if (fillStyle.isMwPerM2) 25f else 1f
                            val colW = (plotW / n.coerceAtLeast(1)) + 1f
                            for (idx in 0 until n) {
                                val raw = series.yValues[idx]
                                if (!raw.isFinite() || raw <= 0f) continue
                                val uvi = raw / divisor
                                val bandColor = uvBandColorFor(uvi, colors)
                                val xPx = mapX(series.xValues[idx])
                                drawRect(
                                    color = bandColor,
                                    topLeft = Offset(xPx - colW * 0.5f, topPad),
                                    size = Size(colW, plotH),
                                )
                            }
                        } else {
                            val refMax = max(fillStyle.nominalMaxMw, maxY).coerceAtLeast(1f)
                            val brush = buildSeriesHorizontalBrush(series, leftPad, plotW) { v ->
                                val f = (v / refMax).coerceIn(0f, 1f)
                                when {
                                    f < 0.25f -> lerp(colors.fills.uvDarkGreen, colors.fills.uvYellow, f / 0.25f)
                                    f < 0.55f -> lerp(colors.fills.uvYellow, colors.fills.uvOrange, (f - 0.25f) / 0.30f)
                                    f < 0.80f -> lerp(colors.fills.uvOrange, colors.fills.uvRed, (f - 0.55f) / 0.25f)
                                    else -> lerp(colors.fills.uvRed, colors.fills.uvPurple, (f - 0.80f) / 0.20f)
                                }
                            }
                            drawRect(brush = brush, topLeft = Offset(leftPad, topPad), size = Size(plotW, plotH))
                        }
                    }
                    drawPath(
                        path = strokePath,
                        color = strokeColor,
                        style = Stroke(width = 2.0.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }

                is MetricChartFillStyle.IlluminanceGradient -> {
                    val topRef = max(fillStyle.nominalMax, maxY)
                    val brush = Brush.verticalGradient(
                        0.0f to colors.fills.luxBright,
                        1.0f to colors.fills.luxDim,
                        startY = mapY(topRef),
                        endY = baselineY,
                    )
                    drawPath(path = fillPath, brush = brush)
                    drawPath(
                        path = strokePath,
                        color = strokeColor,
                        style = Stroke(width = 2.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }

                MetricChartFillStyle.ShadowGradient -> {
                    val deepShadow = lerp(colors.fills.shadowLong, Color.Black.copy(alpha = colors.fills.shadowLong.alpha), 0.35f)
                    val brush = buildSeriesHorizontalBrush(series, leftPad, plotW) { v ->
                        when {
                            v <= 0f -> colors.fills.shadowLong
                            v <= 10f -> lerp(colors.fills.shadowShort, colors.fills.shadowLong, v / 10f)
                            else -> lerp(
                                colors.fills.shadowLong,
                                deepShadow,
                                (log10((v / 10f).coerceAtLeast(1f)) / 1.5f).coerceIn(0f, 1f),
                            )
                        }
                    }
                    drawPath(path = fillPath, brush = brush)
                    drawPath(
                        path = strokePath,
                        color = strokeColor,
                        style = Stroke(width = 2.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }

                MetricChartFillStyle.AirMassGradient -> {
                    val deepHorizon = lerp(colors.fills.amHorizon, Color(0xFF8D1D14).copy(alpha = colors.fills.amHorizon.alpha), 0.35f)
                    val brush = buildSeriesHorizontalBrush(series, leftPad, plotW) { v ->
                        when {
                            v <= 0f -> colors.fills.amHorizon
                            v <= 10f -> lerp(colors.fills.amZenith, colors.fills.amHorizon, ((v - 1f) / 9f).coerceIn(0f, 1f))
                            else -> lerp(
                                colors.fills.amHorizon,
                                deepHorizon,
                                (log10((v / 10f).coerceAtLeast(1f)) / 0.8f).coerceIn(0f, 1f),
                            )
                        }
                    }
                    drawPath(path = fillPath, brush = brush)
                    drawPath(
                        path = strokePath,
                        color = strokeColor,
                        style = Stroke(width = 2.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }

                is MetricChartFillStyle.ColorTempGradient -> {
                    val fills = colors.fills
                    val coolMoonFill = lerp(colors.ct5500, colors.moonPath, 0.45f).copy(alpha = fills.ct5500.alpha)
                    val deepBlueFill = lerp(coolMoonFill, Color(0xFF1565C0).copy(alpha = fills.ct5500.alpha), 0.45f)
                    val warmEmberFill = lerp(fills.ct2000, Color(0xFFB71C1C).copy(alpha = fills.ct2000.alpha), 0.35f)

                    // Map key Kelvin stops onto the actual visible Y span [minY..maxY] cleanly
                    val stops = mutableListOf<Pair<Float, Color>>()
                    fun addKelvinStop(k: Float, c: Color) {
                        val frac = ((maxY - k) / yRange).coerceIn(0f, 1f)
                        stops.add(frac to c)
                    }
                    if (maxY > 8500f) addKelvinStop(maxY, deepBlueFill)
                    if (fillStyle.isMoon || maxY > 6000f) addKelvinStop(max(8000f, min(maxY, 8500f)), coolMoonFill)
                    addKelvinStop(5500f, fills.ct5500)
                    addKelvinStop(4000f, fills.ct4000)
                    addKelvinStop(3000f, fills.ct3000)
                    addKelvinStop(2000f, fills.ct2000)
                    if (minY < 1900f) addKelvinStop(minY, warmEmberFill)

                    val orderedStops = stops
                        .sortedBy { it.first }
                        .distinctBy { (it.first * 1000f).roundToInt() }
                        .toTypedArray()

                    val brush = if (orderedStops.size >= 2) {
                        Brush.verticalGradient(
                            colorStops = orderedStops,
                            startY = topPad,
                            endY = topPad + plotH,
                        )
                    } else {
                        Brush.verticalGradient(
                            0f to fills.ct5500,
                            1f to fills.ct2000,
                            startY = topPad,
                            endY = topPad + plotH,
                        )
                    }
                    drawPath(path = fillPath, brush = brush)
                    drawPath(
                        path = strokePath,
                        color = strokeColor,
                        style = Stroke(width = 2.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }

                MetricChartFillStyle.DistanceRedBlueGradient -> {
                    val neutralMid = lerp(colorScheme.surface, colorScheme.onSurfaceVariant, 0.30f)
                    val fillBrush = Brush.verticalGradient(
                        0.0f to DISTANCE_FAR_BLUE.copy(alpha = 0.44f),
                        0.5f to neutralMid.copy(alpha = 0.22f),
                        1.0f to DISTANCE_NEAR_RED.copy(alpha = 0.44f),
                        startY = topPad,
                        endY = topPad + plotH,
                    )
                    val strokeBrush = Brush.verticalGradient(
                        0.0f to DISTANCE_FAR_BLUE,
                        0.5f to lerp(DISTANCE_FAR_BLUE, DISTANCE_NEAR_RED, 0.5f),
                        1.0f to DISTANCE_NEAR_RED,
                        startY = topPad,
                        endY = topPad + plotH,
                    )
                    drawPath(path = fillPath, brush = fillBrush)
                    drawPath(
                        path = strokePath,
                        brush = strokeBrush,
                        style = Stroke(width = 2.3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }

                MetricChartFillStyle.DeclinationSignedGradient -> {
                    val zeroY = mapY(0f)
                    val northColor = colors.warmWave
                    val southColor = colors.coolWave
                    clipRect(left = leftPad, top = topPad, right = leftPad + plotW, bottom = zeroY) {
                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                0f to northColor.copy(alpha = 0.45f),
                                1f to northColor.copy(alpha = 0.06f),
                                startY = topPad,
                                endY = zeroY,
                            ),
                        )
                        drawPath(
                            path = strokePath,
                            color = northColor,
                            style = Stroke(width = 2.3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                    }
                    clipRect(left = leftPad, top = zeroY, right = leftPad + plotW, bottom = topPad + plotH) {
                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                0f to southColor.copy(alpha = 0.06f),
                                1f to southColor.copy(alpha = 0.45f),
                                startY = zeroY,
                                endY = topPad + plotH,
                            ),
                        )
                        drawPath(
                            path = strokePath,
                            color = southColor,
                            style = Stroke(width = 2.3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                    }
                }
            }
        }

        // TimeMachine cursor (single source of truth)
        val activeX = series.currentX
        val activeY = series.currentY

        val cx = mapX(activeX)
        drawLine(
            color = colors.dropLine.copy(alpha = 0.6f),
            start = Offset(cx, topPad),
            end = Offset(cx, topPad + plotH),
            strokeWidth = 1.dp.toPx(),
            pathEffect = dash,
        )
        if (activeY.isFinite()) {
            val cy = mapY(activeY)
            val markerColor = when (fillStyle) {
                MetricChartFillStyle.DistanceRedBlueGradient -> {
                    val f = ((activeY - minY) / yRange).coerceIn(0f, 1f)
                    lerp(DISTANCE_NEAR_RED, DISTANCE_FAR_BLUE, f)
                }
                MetricChartFillStyle.DeclinationSignedGradient -> {
                    if (activeY >= 0f) colors.warmWave else colors.coolWave
                }
                else -> strokeColor
            }
            drawCircle(color = colorScheme.surface, radius = 5.5.dp.toPx(), center = Offset(cx, cy))
            drawCircle(color = markerColor, radius = 4.dp.toPx(), center = Offset(cx, cy))
        }
    }
}

private fun uvBandColorFor(uvi: Float, colors: CustomColorScheme): Color {
    val fills = colors.fills
    return when {
        uvi < 0.01f -> Color.Transparent
        uvi < 2f -> fills.uvDarkGreen
        uvi < 3f -> fills.uvGreen
        uvi < 5f -> fills.uvYellow
        uvi < 6f -> fills.uvAmber
        uvi < 8f -> fills.uvOrange
        uvi < 10f -> fills.uvRed
        uvi < 11f -> fills.uvDarkRed
        uvi <= 14f -> fills.uvPurple
        else -> lerp(
            fills.uvPurple,
            UV_EXTREME_DEEP_VIOLET.copy(alpha = fills.uvPurple.alpha),
            ((uvi - 14f) / 6f).coerceIn(0f, 1f),
        )
    }
}

private fun buildSeriesHorizontalBrush(
    series: MetricSeries,
    leftPad: Float,
    plotW: Float,
    colorForValue: (Float) -> Color,
): Brush {
    val xRange = (series.maxX - series.minX).coerceAtLeast(1e-4f)
    val n = series.xValues.size
    val step = max(1, n / 48)
    val stops = mutableListOf<Pair<Float, Color>>()

    for (i in 0 until n step step) {
        val y = series.yValues[i]
        if (y.isFinite()) {
            val frac = ((series.xValues[i] - series.minX) / xRange).coerceIn(0f, 1f)
            stops.add(frac to colorForValue(y))
        }
    }
    val peakIdx = series.yValues.indices.filter { series.yValues[it].isFinite() }.maxByOrNull { series.yValues[it] }
    if (peakIdx != null) {
        val frac = ((series.xValues[peakIdx] - series.minX) / xRange).coerceIn(0f, 1f)
        stops.add(frac to colorForValue(series.yValues[peakIdx]))
    }
    val lastIdx = series.yValues.indexOfLast { it.isFinite() }
    if (lastIdx >= 0) {
        val frac = ((series.xValues[lastIdx] - series.minX) / xRange).coerceIn(0f, 1f)
        stops.add(frac to colorForValue(series.yValues[lastIdx]))
    }

    val finalStops = stops
        .sortedBy { it.first }
        .distinctBy { (it.first * 1000f).roundToInt() }
        .toTypedArray()

    return if (finalStops.size >= 2) {
        Brush.horizontalGradient(
            colorStops = finalStops,
            startX = leftPad,
            endX = leftPad + plotW,
        )
    } else {
        val c = finalStops.firstOrNull()?.second ?: colorForValue(0f)
        Brush.horizontalGradient(0f to c, 1f to c, startX = leftPad, endX = leftPad + plotW)
    }
}

// =========================================================================
// 2. YEARLY SUN RISE/SET (STANDARD + TWILIGHTS, PHOTO LIGHT, STACKED DAYLENGTH)
// =========================================================================

private const val RISE_SET_BITMAP_HEIGHT = 288

private fun smoothCoverage(value: Float, threshold: Float, grad: Float): Float {
    val t = ((value - threshold) / grad + 0.5f).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun blendArgb(c0: Int, c1: Int, t: Float): Int {
    val inv = 1f - t
    val a = (((c0 ushr 24) and 0xFF) * inv + ((c1 ushr 24) and 0xFF) * t + 0.5f).toInt().coerceIn(0, 255)
    val r = (((c0 ushr 16) and 0xFF) * inv + ((c1 ushr 16) and 0xFF) * t + 0.5f).toInt().coerceIn(0, 255)
    val g = (((c0 ushr 8) and 0xFF) * inv + ((c1 ushr 8) and 0xFF) * t + 0.5f).toInt().coerceIn(0, 255)
    val b = ((c0 and 0xFF) * inv + (c1 and 0xFF) * t + 0.5f).toInt().coerceIn(0, 255)
    return (a shl 24) or (r shl 16) or (g shl 8) or b
}

/**
 * Renders a 2× horizontally upsampled, 2D-gradient anti-aliased bitmap from a `[dayCount × srcRows]`
 * altitude grid (where `row = 0` is `00:00` bottom and `row = srcRows - 1` is `24:00` top).
 * Analytic partial derivatives give razor-smooth curves across steep twilight & diagonal lunar bands.
 */
private inline fun renderSmoothAltitudeBitmap(
    grid: FloatArray,
    dayCount: Int,
    srcRows: Int,
    outH: Int = RISE_SET_BITMAP_HEIGHT,
    shadePixel: (altDeg: Float, screenGrad: Float) -> Int,
): Bitmap {
    val outW = (dayCount * 2).coerceAtLeast(1)
    val pixels = IntArray(outW * outH)
    val maxDay = (dayCount - 1).coerceAtLeast(1)
    val maxRow = (srcRows - 1).coerceAtLeast(1)
    val dayStepPerPx = maxDay.toFloat() / (outW - 1).coerceAtLeast(1).toFloat()
    val rowStepPerPx = maxRow.toFloat() / outH.toFloat()

    for (py in 0 until outH) {
        val hourFrac = (outH - 1 - py + 0.5f) / outH.toFloat()
        val rowF = (hourFrac * maxRow).coerceIn(0f, maxRow.toFloat())
        val y0 = floor(rowF).toInt()
        val y1 = if (y0 < maxRow) y0 + 1 else y0
        val fy = rowF - y0
        val invFy = 1f - fy
        val dstRowOffset = py * outW

        for (px in 0 until outW) {
            val dayF = (px * dayStepPerPx).coerceIn(0f, maxDay.toFloat())
            val x0 = floor(dayF).toInt()
            val x1 = if (x0 < maxDay) x0 + 1 else x0
            val fx = dayF - x0

            val col0 = x0 * srcRows
            val col1 = x1 * srcRows
            val a00 = grid[col0 + y0]
            val a10 = grid[col1 + y0]
            val a01 = grid[col0 + y1]
            val a11 = grid[col1 + y1]

            val aBottom = a00 + (a10 - a00) * fx
            val aTop = a01 + (a11 - a01) * fx
            val alt = aBottom + (aTop - aBottom) * fy

            val dAltDx = ((a10 - a00) * invFy + (a11 - a01) * fy) * dayStepPerPx
            val dAltDy = (aTop - aBottom) * rowStepPerPx
            val grad = hypot(dAltDx, dAltDy).coerceAtLeast(0.05f)

            pixels[dstRowOffset + px] = shadePixel(alt, grad)
        }
    }
    return Bitmap.createBitmap(pixels, outW, outH, Bitmap.Config.ARGB_8888)
}

enum class SunRiseSetChartMode(val label: String) {
    RISE_SET("Rise & Set"),
    PHOTO_LIGHT("Photo Light"),
    DAY_LENGTH("Day Length"),
}

@Composable
fun YearlySunRiseSetChart(
    data: YearlySunRiseSetData?,
    mode: SunRiseSetChartMode,
    modifier: Modifier = Modifier,
    lightPhasePreferences: LightPhasePreferences = LightPhasePreferences(),
) {
    if (data == null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val colors = LocalCustomColors.current
    val colorScheme = MaterialTheme.colorScheme
    val is24Hour = LocalIs24HourFormat.current
    val textMeasurer = rememberTextMeasurer()

    val labelStyle = remember(colors.chartLabel) {
        TextStyle(
            color = colors.chartLabel,
            fontSize = 10.sp,
            fontFamily = GoogleSansFlexRounded,
            fontFeatureSettings = "tnum",
        )
    }

    // Smooth 2D anti-aliased Rise & Set bitmap with Civil / Nautical / Astronomical twilight bands
    val standardRiseSetBitmap = remember(data, mode, colors) {
        if (mode != SunRiseSetChartMode.RISE_SET) {
            null
        } else {
            val horizonF = data.horizonAltDeg
            val dayArgb = colors.dayBackground.copy(alpha = 0.90f).toArgb()
            val civilArgb = colors.civilTwilight.copy(alpha = 0.90f).toArgb()
            val nauticalArgb = colors.nauticalTwilight.copy(alpha = 0.90f).toArgb()
            val astroArgb = colors.astronomicalTwilight.copy(alpha = 0.90f).toArgb()
            val nightArgb = colors.nightBackground.copy(alpha = 0.92f).toArgb()

            renderSmoothAltitudeBitmap(
                grid = data.photoAltitudeGrid,
                dayCount = data.dayCount,
                srcRows = data.photoRows,
            ) { alt, grad ->
                var argb = nightArgb
                val tAstro = smoothCoverage(alt, -18f, grad)
                if (tAstro > 0f) argb = blendArgb(argb, astroArgb, tAstro)
                val tNaut = smoothCoverage(alt, -12f, grad)
                if (tNaut > 0f) argb = blendArgb(argb, nauticalArgb, tNaut)
                val tCivil = smoothCoverage(alt, -6f, grad)
                if (tCivil > 0f) argb = blendArgb(argb, civilArgb, tCivil)
                val tDay = smoothCoverage(alt, horizonF, grad)
                if (tDay > 0f) argb = blendArgb(argb, dayArgb, tDay)
                argb
            }.asImageBitmap()
        }
    }

    // Smooth 2× upsampled TimeMachine SolarColorMap bitmap via O(1) LUT lookup
    val photoBitmap = remember(data, mode, lightPhasePreferences) {
        if (mode != SunRiseSetChartMode.PHOTO_LIGHT) {
            null
        } else {
            val lut = SolarColorMap.getArgbLut(data.horizonAltDeg.toDouble(), lightPhasePreferences)
            renderSmoothAltitudeBitmap(
                grid = data.photoAltitudeGrid,
                dayCount = data.dayCount,
                srcRows = data.photoRows,
            ) { alt, _ ->
                SolarColorMap.lookupArgb(lut, alt.toDouble())
            }.asImageBitmap()
        }
    }

    val monthLetters = "JFMAMJJASOND"
    val dayLengthLayerPaint = remember { Paint().apply { alpha = 0.92f } }

    Canvas(modifier = modifier.fillMaxSize()) {
        val leftPad = if (is24Hour) 32.dp.toPx() else 36.dp.toPx()
        val rightPad = 10.dp.toPx()
        val topPad = 10.dp.toPx()
        val bottomPad = 20.dp.toPx()
        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

        val dayMax = (data.dayCount - 1).coerceAtLeast(1).toFloat()
        fun mapDayX(day: Float): Float = leftPad + (day / dayMax).coerceIn(0f, 1f) * plotW
        fun mapHourY(hour: Float): Float = topPad + (1f - (hour / 24f).coerceIn(0f, 1f)) * plotH

        clipRect(leftPad, topPad, leftPad + plotW, topPad + plotH) {
            when (mode) {
                SunRiseSetChartMode.RISE_SET -> {
                    standardRiseSetBitmap?.let { bmp ->
                        drawImage(
                            image = bmp,
                            dstOffset = IntOffset(leftPad.roundToInt(), topPad.roundToInt()),
                            dstSize = IntSize(plotW.roundToInt().coerceAtLeast(1), plotH.roundToInt().coerceAtLeast(1)),
                            filterQuality = FilterQuality.Medium,
                        )
                    }

                    // Crisp sunrise & sunset boundary curves on top of twilight bands
                    val risePath = Path()
                    val setPath = Path()
                    var inRise = false
                    var inSet = false
                    var prevRise = Float.NaN
                    var prevSet = Float.NaN
                    for (d in 0 until data.dayCount) {
                        val x = mapDayX(d.toFloat())
                        val r = data.sunriseHours[d]
                        val s = data.sunsetHours[d]
                        if (r.isFinite()) {
                            val yr = mapHourY(r)
                            if (!inRise || (prevRise.isFinite() && abs(r - prevRise) > 6f)) {
                                risePath.moveTo(x, yr)
                                inRise = true
                            } else {
                                risePath.lineTo(x, yr)
                            }
                            prevRise = r
                        } else {
                            inRise = false
                            prevRise = Float.NaN
                        }
                        if (s.isFinite()) {
                            val ys = mapHourY(s)
                            if (!inSet || (prevSet.isFinite() && abs(s - prevSet) > 6f)) {
                                setPath.moveTo(x, ys)
                                inSet = true
                            } else {
                                setPath.lineTo(x, ys)
                            }
                            prevSet = s
                        } else {
                            inSet = false
                            prevSet = Float.NaN
                        }
                    }
                    val boundaryStroke = Stroke(
                        width = 1.8.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    )
                    drawPath(risePath, color = colors.sunPath, style = boundaryStroke)
                    drawPath(setPath, color = colors.sunPath, style = boundaryStroke)
                }

                SunRiseSetChartMode.PHOTO_LIGHT -> {
                    photoBitmap?.let { bmp ->
                        drawImage(
                            image = bmp,
                            dstOffset = IntOffset(leftPad.roundToInt(), topPad.roundToInt()),
                            dstSize = IntSize(plotW.roundToInt().coerceAtLeast(1), plotH.roundToInt().coerceAtLeast(1)),
                            filterQuality = FilterQuality.Medium,
                        )
                    }
                }

                SunRiseSetChartMode.DAY_LENGTH -> {
                    // Build smooth cumulative vector paths from topPad down to each twilight boundary,
                    // composited inside a single 0.92-alpha layer for zero hairline seams or double-tinting.
                    val dayPath = Path().apply { moveTo(leftPad, topPad) }
                    val civilPath = Path().apply { moveTo(leftPad, topPad) }
                    val nauticalPath = Path().apply { moveTo(leftPad, topPad) }
                    val astroPath = Path().apply { moveTo(leftPad, topPad) }

                    for (d in 0 until data.dayCount) {
                        val x = mapDayX(d.toFloat())
                        val hDay = data.daylightHours[d]
                        val hCivil = hDay + data.civilHours[d]
                        val hNaut = hCivil + data.nauticalHours[d]
                        val hAstro = hNaut + data.astroHours[d]

                        dayPath.lineTo(x, topPad + (hDay / 24f).coerceIn(0f, 1f) * plotH)
                        civilPath.lineTo(x, topPad + (hCivil / 24f).coerceIn(0f, 1f) * plotH)
                        nauticalPath.lineTo(x, topPad + (hNaut / 24f).coerceIn(0f, 1f) * plotH)
                        astroPath.lineTo(x, topPad + (hAstro / 24f).coerceIn(0f, 1f) * plotH)
                    }

                    val rightEdge = leftPad + plotW
                    dayPath.lineTo(rightEdge, topPad); dayPath.close()
                    civilPath.lineTo(rightEdge, topPad); civilPath.close()
                    nauticalPath.lineTo(rightEdge, topPad); nauticalPath.close()
                    astroPath.lineTo(rightEdge, topPad); astroPath.close()

                    val canvas = drawContext.canvas
                    canvas.saveLayer(Rect(leftPad, topPad, rightEdge, topPad + plotH), dayLengthLayerPaint)
                    drawRect(
                        color = colors.nightBackground.copy(alpha = 1f),
                        topLeft = Offset(leftPad, topPad),
                        size = Size(plotW, plotH),
                    )
                    drawPath(astroPath, color = colors.astronomicalTwilight.copy(alpha = 1f))
                    drawPath(nauticalPath, color = colors.nauticalTwilight.copy(alpha = 1f))
                    drawPath(civilPath, color = colors.civilTwilight.copy(alpha = 1f))
                    drawPath(dayPath, color = colors.dayBackground.copy(alpha = 1f))
                    canvas.restore()
                }
            }
        }

        // Hour Y-axis labels (0h..24h)
        val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()))
        for (h in listOf(0, 6, 12, 18, 24)) {
            val yPx = if (mode == SunRiseSetChartMode.DAY_LENGTH) {
                topPad + (h / 24f) * plotH
            } else {
                mapHourY(h.toFloat())
            }
            drawLine(
                color = Color.White.copy(alpha = 0.25f),
                start = Offset(leftPad, yPx),
                end = Offset(leftPad + plotW, yPx),
                strokeWidth = 0.75.dp.toPx(),
                pathEffect = dash,
            )
            val txt = if (mode == SunRiseSetChartMode.DAY_LENGTH) "${h}h" else formatAxisHourTick(h, is24Hour)
            val m = textMeasurer.measure(txt, labelStyle)
            drawText(
                textLayoutResult = m,
                topLeft = Offset(
                    (leftPad - m.size.width - 4.dp.toPx()).coerceAtLeast(0f),
                    (yPx - m.size.height / 2f).coerceIn(0f, size.height - m.size.height),
                ),
            )
        }

        // Month labels along bottom
        for (m in 0 until 12) {
            val dayOfMonthStart = (m * (data.dayCount / 12f))
            val xPx = mapDayX(dayOfMonthStart)
            drawLine(
                color = Color.White.copy(alpha = 0.16f),
                start = Offset(xPx, topPad),
                end = Offset(xPx, topPad + plotH),
                strokeWidth = 0.6.dp.toPx(),
            )
            val lbl = textMeasurer.measure(monthLetters[m].toString(), labelStyle)
            drawText(
                textLayoutResult = lbl,
                topLeft = Offset(
                    (xPx + (plotW / 24f) - lbl.size.width / 2f).coerceIn(leftPad, size.width - lbl.size.width),
                    topPad + plotH + 4.dp.toPx(),
                ),
            )
        }

        // Today's vertical marker
        val curX = mapDayX(data.currentDayIndex.toFloat())
        drawLine(
            color = colorScheme.onSurface,
            start = Offset(curX, topPad),
            end = Offset(curX, topPad + plotH),
            strokeWidth = 1.6.dp.toPx(),
        )
    }
}

// =========================================================================
// 3. YEARLY MOON RISE/SET & UPTIME
// =========================================================================

enum class MoonRiseSetChartMode(val label: String) {
    RISE_SET("Rise & Set"),
    UPTIME("Uptime"),
}

@Composable
fun YearlyMoonRiseSetChart(
    data: YearlyMoonRiseSetData?,
    mode: MoonRiseSetChartMode,
    modifier: Modifier = Modifier,
) {
    if (data == null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    val colors = LocalCustomColors.current
    val colorScheme = MaterialTheme.colorScheme
    val is24Hour = LocalIs24HourFormat.current
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = remember(colors.chartLabel) {
        TextStyle(
            color = colors.chartLabel,
            fontSize = 10.sp,
            fontFamily = GoogleSansFlexRounded,
            fontFeatureSettings = "tnum",
        )
    }
    val monthLetters = "JFMAMJJASOND"

    // Smooth 2D anti-aliased diagonal lunar visibility ribbons (zero vertical-rect stair-stepping)
    val moonRiseSetBitmap = remember(data, mode, colors) {
        if (mode != MoonRiseSetChartMode.RISE_SET) {
            null
        } else {
            val nightColor = colors.nightBackground.copy(alpha = 0.88f)
            val nightArgb = nightColor.toArgb()
            val moonArgb = colors.moonPath.copy(alpha = 0.72f).compositeOver(nightColor).toArgb()
            val horizonF = data.horizonAltDeg

            renderSmoothAltitudeBitmap(
                grid = data.altitudeGrid,
                dayCount = data.dayCount,
                srcRows = data.altitudeRows,
            ) { alt, grad ->
                val t = smoothCoverage(alt, horizonF, grad)
                when {
                    t <= 0f -> nightArgb
                    t >= 1f -> moonArgb
                    else -> blendArgb(nightArgb, moonArgb, t)
                }
            }.asImageBitmap()
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val leftPad = if (is24Hour) 32.dp.toPx() else 36.dp.toPx()
        val rightPad = 10.dp.toPx()
        val topPad = 10.dp.toPx()
        val bottomPad = 20.dp.toPx()
        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

        val dayMax = (data.dayCount - 1).coerceAtLeast(1).toFloat()
        fun mapDayX(day: Float): Float = leftPad + (day / dayMax).coerceIn(0f, 1f) * plotW
        fun mapHourY(hour: Float): Float = topPad + (1f - (hour / 24f).coerceIn(0f, 1f)) * plotH

        clipRect(leftPad, topPad, leftPad + plotW, topPad + plotH) {
            if (mode == MoonRiseSetChartMode.RISE_SET) {
                moonRiseSetBitmap?.let { bmp ->
                    drawImage(
                        image = bmp,
                        dstOffset = IntOffset(leftPad.roundToInt(), topPad.roundToInt()),
                        dstSize = IntSize(plotW.roundToInt().coerceAtLeast(1), plotH.roundToInt().coerceAtLeast(1)),
                        filterQuality = FilterQuality.Medium,
                    )
                }
            } else {
                drawRect(
                    color = colors.nightBackground.copy(alpha = 0.88f),
                    topLeft = Offset(leftPad, topPad),
                    size = Size(plotW, plotH),
                )
                val moonBand = colors.moonPath.copy(alpha = 0.72f)
                val uptimeFill = Path().apply { moveTo(leftPad, topPad) }
                val uptimeStroke = Path()
                for (d in 0 until data.dayCount) {
                    val x = mapDayX(d.toFloat())
                    val y = topPad + (data.uptimeHours[d] / 24f).coerceIn(0f, 1f) * plotH
                    uptimeFill.lineTo(x, y)
                    if (d == 0) uptimeStroke.moveTo(x, y) else uptimeStroke.lineTo(x, y)
                }
                uptimeFill.lineTo(leftPad + plotW, topPad)
                uptimeFill.close()
                drawPath(uptimeFill, color = moonBand)
                drawPath(
                    uptimeStroke,
                    color = colors.moonPath,
                    style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }

        val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()))
        for (h in listOf(0, 6, 12, 18, 24)) {
            val yPx = if (mode == MoonRiseSetChartMode.UPTIME) {
                topPad + (h / 24f) * plotH
            } else {
                mapHourY(h.toFloat())
            }
            drawLine(
                color = Color.White.copy(alpha = 0.22f),
                start = Offset(leftPad, yPx),
                end = Offset(leftPad + plotW, yPx),
                strokeWidth = 0.75.dp.toPx(),
                pathEffect = dash,
            )
            val txt = if (mode == MoonRiseSetChartMode.UPTIME) "${h}h" else formatAxisHourTick(h, is24Hour)
            val m = textMeasurer.measure(txt, labelStyle)
            drawText(
                textLayoutResult = m,
                topLeft = Offset(
                    (leftPad - m.size.width - 4.dp.toPx()).coerceAtLeast(0f),
                    (yPx - m.size.height / 2f).coerceIn(0f, size.height - m.size.height),
                ),
            )
        }

        for (m in 0 until 12) {
            val xPx = mapDayX(m * (data.dayCount / 12f))
            val lbl = textMeasurer.measure(monthLetters[m].toString(), labelStyle)
            drawText(
                textLayoutResult = lbl,
                topLeft = Offset(
                    (xPx + (plotW / 24f) - lbl.size.width / 2f).coerceIn(leftPad, size.width - lbl.size.width),
                    topPad + plotH + 4.dp.toPx(),
                ),
            )
        }

        val curX = mapDayX(data.currentDayIndex.toFloat())
        drawLine(
            color = colorScheme.onSurface,
            start = Offset(curX, topPad),
            end = Offset(curX, topPad + plotH),
            strokeWidth = 1.6.dp.toPx(),
        )
    }
}

// =========================================================================
// 4. REALISTIC KEPLERIAN ELLIPTICAL ORBIT DIAGRAM
// =========================================================================

@Composable
fun EllipticalOrbitChart(
    orbit: OrbitSnapshot?,
    modifier: Modifier = Modifier,
) {
    if (orbit == null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val colors = LocalCustomColors.current
    val colorScheme = MaterialTheme.colorScheme
    val isDarkSurface = colorScheme.surface.luminance() < 0.5f
    val textMeasurer = rememberTextMeasurer()
    val earthPainter = painterResource(id = R.drawable.ic_public)
    val oceanColor = if (isDarkSurface) Color(0xFF29B6F6) else Color(0xFF1E88E5)
    val landColor = if (isDarkSurface) Color(0xFF66BB6A) else Color(0xFF43A047)
    val rimColor = if (isDarkSurface) Color(0xFF4FC3F7) else Color(0xFF1565C0)

    val labelStyle = remember(colors.chartLabel) {
        TextStyle(
            color = colors.chartLabel,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = GoogleSansFlexRounded,
            fontFeatureSettings = "tnum",
        )
    }
    val tinyStyle = remember(colors.chartLabel) {
        TextStyle(
            color = colors.chartLabel.copy(alpha = 0.78f),
            fontSize = 9.sp,
            fontFamily = GoogleSansFlexRounded,
            fontFeatureSettings = "tnum",
        )
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.48f

        val eVis = if (orbit.isLunar) 0.24f else 0.18f
        val a = (size.width * 0.34f).coerceAtMost(size.height * 0.44f / sqrt(1f - eVis * eVis))
        val b = a * sqrt(1f - eVis * eVis)
        val focalShift = a * eVis

        val focusX = cx - focalShift
        val focusY = cy
        val periX = cx - a
        val apoX = cx + a

        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))

        drawLine(
            color = colorScheme.onSurfaceVariant.copy(alpha = 0.28f),
            start = Offset(periX - 6.dp.toPx(), cy),
            end = Offset(apoX + 6.dp.toPx(), cy),
            strokeWidth = 1.dp.toPx(),
            pathEffect = dash,
        )

        val cross = 3.dp.toPx()
        drawLine(
            color = colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
            start = Offset(cx - cross, cy),
            end = Offset(cx + cross, cy),
            strokeWidth = 1.dp.toPx(),
        )
        drawLine(
            color = colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
            start = Offset(cx, cy - cross),
            end = Offset(cx, cy + cross),
            strokeWidth = 1.dp.toPx(),
        )

        // Orbit ellipse colored Red (periapsis left) -> Blue (apoapsis right)
        val orbitBrush = Brush.horizontalGradient(
            0f to DISTANCE_NEAR_RED.copy(alpha = 0.72f),
            0.5f to colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
            1f to DISTANCE_FAR_BLUE.copy(alpha = 0.72f),
            startX = periX,
            endX = apoX,
        )
        drawOval(
            brush = orbitBrush,
            topLeft = Offset(cx - a, cy - b),
            size = Size(a * 2f, b * 2f),
            style = Stroke(width = 2.dp.toPx()),
        )

        val nuRad = Math.toRadians(orbit.trueAnomalyDeg)
        val rVis = a * (1f - eVis * eVis) / (1f + eVis * cos(nuRad).toFloat())
        val bodyX = focusX - rVis * cos(nuRad).toFloat()
        val bodyY = focusY + rVis * sin(nuRad).toFloat()

        val orbitStroke = if (orbit.isLunar) colors.moonPath else colors.sunPath
        drawLine(
            color = orbitStroke.copy(alpha = 0.7f),
            start = Offset(focusX, focusY),
            end = Offset(bodyX, bodyY),
            strokeWidth = 1.4.dp.toPx(),
        )

        drawCircle(color = DISTANCE_NEAR_RED, radius = 3.2.dp.toPx(), center = Offset(periX, cy))
        drawCircle(color = DISTANCE_FAR_BLUE, radius = 3.2.dp.toPx(), center = Offset(apoX, cy))

        if (!orbit.isLunar) {
            drawCircle(color = colors.sun.copy(alpha = 0.22f), radius = 15.dp.toPx(), center = Offset(focusX, focusY))
            drawCircle(color = colors.sun, radius = 9.dp.toPx(), center = Offset(focusX, focusY))
        } else {
            drawEarthGlobeIcon(
                center = Offset(focusX, focusY),
                earthSize = 23.dp.toPx(),
                earthPainter = earthPainter,
                oceanColor = oceanColor,
                landColor = landColor,
                rimColor = rimColor,
                cutoutColor = colorScheme.surface,
            )
        }
        val centerLbl = textMeasurer.measure(orbit.centerBodyLabel, tinyStyle)
        drawText(
            textLayoutResult = centerLbl,
            topLeft = Offset(focusX - centerLbl.size.width / 2f, focusY + 13.dp.toPx()),
        )

        if (!orbit.isLunar) {
            drawEarthGlobeIcon(
                center = Offset(bodyX, bodyY),
                earthSize = 19.dp.toPx(),
                earthPainter = earthPainter,
                oceanColor = oceanColor,
                landColor = landColor,
                rimColor = rimColor,
                cutoutColor = colorScheme.surface,
            )
        } else {
            drawCircle(color = colorScheme.surface, radius = 7.5.dp.toPx(), center = Offset(bodyX, bodyY))
            drawCircle(color = colors.moon, radius = 5.5.dp.toPx(), center = Offset(bodyX, bodyY))
        }

        val bodyLbl = textMeasurer.measure(orbit.orbitingBodyLabel, labelStyle)
        val bodyLblGap = if (!orbit.isLunar) 11.dp.toPx() else 8.dp.toPx()
        val lblOffsetY = if (bodyY >= cy) bodyLblGap else -bodyLbl.size.height - bodyLblGap
        drawText(
            textLayoutResult = bodyLbl,
            topLeft = Offset(
                (bodyX - bodyLbl.size.width / 2f).coerceIn(4.dp.toPx(), size.width - bodyLbl.size.width - 4.dp.toPx()),
                (bodyY + lblOffsetY).coerceIn(2.dp.toPx(), size.height - bodyLbl.size.height - 16.dp.toPx()),
            ),
        )

        val nearTitle = textMeasurer.measure(orbit.nearLabel, labelStyle)
        val nearSub = textMeasurer.measure(orbit.nearDateLabel, tinyStyle)
        drawText(
            textLayoutResult = nearTitle,
            topLeft = Offset(4.dp.toPx(), cy - nearTitle.size.height - 4.dp.toPx()),
        )
        drawText(
            textLayoutResult = nearSub,
            topLeft = Offset(4.dp.toPx(), cy + 4.dp.toPx()),
        )

        val farTitle = textMeasurer.measure(orbit.farLabel, labelStyle)
        val farSub = textMeasurer.measure(orbit.farDateLabel, tinyStyle)
        drawText(
            textLayoutResult = farTitle,
            topLeft = Offset(size.width - farTitle.size.width - 4.dp.toPx(), cy - farTitle.size.height - 4.dp.toPx()),
        )
        drawText(
            textLayoutResult = farSub,
            topLeft = Offset(size.width - farSub.size.width - 4.dp.toPx(), cy + 4.dp.toPx()),
        )

        val eccText = "True eccentricity e = ${"%.4f".format(orbit.eccentricity)} · True anomaly ${orbit.trueAnomalyDeg.roundToInt()}°"
        val eccMeas = textMeasurer.measure(eccText, tinyStyle)
        drawText(
            textLayoutResult = eccMeas,
            topLeft = Offset((size.width - eccMeas.size.width) / 2f, size.height - eccMeas.size.height - 2.dp.toPx()),
        )
    }
}

/**
 * Draws the exact same upright Earth globe icon used in [SolarDistanceBar] and [LunarDistanceBar]:
 * surface cutout halo, ocean circle, green `ic_public` continents, and crisp blue rim.
 */
private fun DrawScope.drawEarthGlobeIcon(
    center: Offset,
    earthSize: Float,
    earthPainter: Painter,
    oceanColor: Color,
    landColor: Color,
    rimColor: Color,
    cutoutColor: Color,
) {
    val cutoutRadius = earthSize * 0.42f + 2.dp.toPx()
    drawCircle(
        color = cutoutColor,
        radius = cutoutRadius,
        center = center,
    )
    drawCircle(
        color = oceanColor,
        radius = earthSize * 0.39f,
        center = center,
    )
    translate(
        left = center.x - earthSize / 2f,
        top = center.y - earthSize / 2f,
    ) {
        with(earthPainter) {
            draw(
                size = Size(earthSize, earthSize),
                colorFilter = ColorFilter.tint(landColor),
            )
        }
    }
    drawCircle(
        color = rimColor,
        radius = earthSize * 0.375f,
        center = center,
        style = Stroke(width = earthSize * 0.09f),
    )
}

// =========================================================================
// 5. VELOCITY 24-HOUR HISTOGRAM (°/hour)
// =========================================================================

@Composable
fun VelocityHistogramChart(
    data: DailyVelocityData?,
    isLunar: Boolean,
    modifier: Modifier = Modifier,
) {
    if (data == null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val colors = LocalCustomColors.current
    val colorScheme = MaterialTheme.colorScheme
    val is24Hour = LocalIs24HourFormat.current
    val textMeasurer = rememberTextMeasurer()

    val labelStyle = remember(colors.chartLabel) {
        TextStyle(
            color = colors.chartLabel,
            fontSize = 10.sp,
            fontFamily = GoogleSansFlexRounded,
            fontFeatureSettings = "tnum",
        )
    }

    val riseColor = if (isLunar) colors.moonPath else colors.warmWave
    val setColor = colors.coolWave
    val curHourBin = data.currentHour.toInt().coerceIn(0, 23)

    Canvas(modifier = modifier.fillMaxSize()) {
        val leftPad = 34.dp.toPx()
        val rightPad = 10.dp.toPx()
        val topPad = 12.dp.toPx()
        val bottomPad = 20.dp.toPx()
        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

        val maxAbs = (data.hourlyDeltaBars.maxOfOrNull { abs(it) } ?: 15f).coerceAtLeast(2f) * 1.15f
        val zeroY = topPad + plotH * 0.5f

        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
        for (v in listOf(-maxAbs, 0f, maxAbs)) {
            val yPx = topPad + (1f - ((v + maxAbs) / (2f * maxAbs))) * plotH
            drawLine(
                color = colorScheme.onSurfaceVariant.copy(alpha = if (v == 0f) 0.5f else 0.2f),
                start = Offset(leftPad, yPx),
                end = Offset(leftPad + plotW, yPx),
                strokeWidth = if (v == 0f) 1.dp.toPx() else 0.75.dp.toPx(),
                pathEffect = if (v == 0f) null else dash,
            )
            val txt = if (v == 0f) "0°" else "${if (v > 0) "+" else "\u2212"}${abs(v).roundToInt()}°"
            val m = textMeasurer.measure(txt, labelStyle)
            drawText(
                textLayoutResult = m,
                topLeft = Offset(
                    (leftPad - m.size.width - 4.dp.toPx()).coerceAtLeast(0f),
                    (yPx - m.size.height / 2f).coerceIn(0f, size.height - m.size.height),
                ),
            )
        }

        val slotW = plotW / 24f
        val barW = (slotW * 0.72f).coerceAtLeast(2f)
        val barPad = (slotW - barW) * 0.5f
        val radius = CornerRadius(3.dp.toPx(), 3.dp.toPx())

        for (h in 0 until 24) {
            val v = data.hourlyDeltaBars[h]
            val barH = (abs(v) / maxAbs) * (plotH * 0.5f)
            val x = leftPad + h * slotW + barPad
            val yTop = if (v >= 0f) zeroY - barH else zeroY
            val baseColor = if (v >= 0f) riseColor else setColor
            val isNow = h == curHourBin
            drawRoundRect(
                color = if (isNow) baseColor else baseColor.copy(alpha = 0.65f),
                topLeft = Offset(x, yTop),
                size = Size(barW, barH.coerceAtLeast(1.5f)),
                cornerRadius = radius,
            )
            if (isNow) {
                drawRoundRect(
                    color = colorScheme.onSurface,
                    topLeft = Offset(x, yTop),
                    size = Size(barW, barH.coerceAtLeast(1.5f)),
                    cornerRadius = radius,
                    style = Stroke(width = 1.4.dp.toPx()),
                )
            }
        }

        for (h in listOf(0, 6, 12, 18, 24)) {
            val xPx = leftPad + (h / 24f) * plotW
            val m = textMeasurer.measure(formatAxisHourTick(h, is24Hour), labelStyle)
            drawText(
                textLayoutResult = m,
                topLeft = Offset(
                    (xPx - m.size.width / 2f).coerceIn(leftPad, size.width - m.size.width - 2.dp.toPx()),
                    topPad + plotH + 4.dp.toPx(),
                ),
            )
        }
    }
}

// =========================================================================
// 6. EQUATION OF TIME — ICONIC 4-SEGMENTED YEARLY CHART
// =========================================================================

@Composable
fun YearlyEquationOfTimeChart(
    data: YearlyEotData?,
    modifier: Modifier = Modifier,
) {
    if (data == null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val colors = LocalCustomColors.current
    val colorScheme = MaterialTheme.colorScheme
    val textMeasurer = rememberTextMeasurer()

    val labelStyle = remember(colors.chartLabel) {
        TextStyle(
            color = colors.chartLabel,
            fontSize = 10.sp,
            fontFamily = GoogleSansFlexRounded,
            fontFeatureSettings = "tnum",
        )
    }

    val monthLetters = "JFMAMJJASOND"

    Canvas(modifier = modifier.fillMaxSize()) {
        val leftPad = 38.dp.toPx()
        val rightPad = 10.dp.toPx()
        val topPad = 14.dp.toPx()
        val bottomPad = 20.dp.toPx()
        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

        val minY = -18f
        val maxY = 18f
        val dayMax = (data.dayCount - 1).coerceAtLeast(1).toFloat()

        fun mapX(day: Float): Float = leftPad + (day / dayMax).coerceIn(0f, 1f) * plotW
        fun mapY(m: Float): Float = topPad + (1f - ((m - minY) / (maxY - minY)).coerceIn(0f, 1f)) * plotH

        val zeroY = mapY(0f)
        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))

        for (m in listOf(-15, -10, -5, 0, 5, 10, 15)) {
            val yPx = mapY(m.toFloat())
            val isZero = m == 0
            drawLine(
                color = colorScheme.onSurfaceVariant.copy(alpha = if (isZero) 0.55f else 0.2f),
                start = Offset(leftPad, yPx),
                end = Offset(leftPad + plotW, yPx),
                strokeWidth = if (isZero) 1.2.dp.toPx() else 0.75.dp.toPx(),
                pathEffect = if (isZero) null else dash,
            )
            val txt = when {
                m > 0 -> "+${m}m"
                m < 0 -> "\u2212${abs(m)}m"
                else -> "0m"
            }
            val meas = textMeasurer.measure(txt, labelStyle)
            drawText(
                textLayoutResult = meas,
                topLeft = Offset(
                    (leftPad - meas.size.width - 4.dp.toPx()).coerceAtLeast(0f),
                    yPx - meas.size.height / 2f,
                ),
            )
        }

        for (zcDay in data.zeroCrossingDays) {
            val xPx = mapX(zcDay)
            drawLine(
                color = colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                start = Offset(xPx, topPad),
                end = Offset(xPx, topPad + plotH),
                strokeWidth = 1.dp.toPx(),
                pathEffect = dash,
            )
        }

        val strokePath = Path()
        val fillPath = Path()
        for (d in 0 until data.dayCount) {
            val x = mapX(d.toFloat())
            val y = mapY(data.eotMinutes[d])
            if (d == 0) {
                strokePath.moveTo(x, y)
                fillPath.moveTo(x, zeroY)
                fillPath.lineTo(x, y)
            } else {
                strokePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(mapX(dayMax), zeroY)
        fillPath.close()

        clipRect(left = leftPad, top = topPad, right = leftPad + plotW, bottom = zeroY) {
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    0f to EOT_FAST_COLOR.copy(alpha = 0.45f),
                    1f to EOT_FAST_COLOR.copy(alpha = 0.08f),
                    startY = topPad,
                    endY = zeroY,
                ),
            )
            drawPath(
                path = strokePath,
                color = EOT_FAST_COLOR,
                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }

        clipRect(left = leftPad, top = zeroY, right = leftPad + plotW, bottom = topPad + plotH) {
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    0f to EOT_SLOW_COLOR.copy(alpha = 0.08f),
                    1f to EOT_SLOW_COLOR.copy(alpha = 0.45f),
                    startY = zeroY,
                    endY = topPad + plotH,
                ),
            )
            drawPath(
                path = strokePath,
                color = EOT_SLOW_COLOR,
                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }

        for (zcDay in data.zeroCrossingDays) {
            drawCircle(
                color = colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                radius = 2.8.dp.toPx(),
                center = Offset(mapX(zcDay), zeroY),
            )
        }

        for (m in 0 until 12) {
            val xPx = mapX(m * (data.dayCount / 12f))
            val lbl = textMeasurer.measure(monthLetters[m].toString(), labelStyle)
            drawText(
                textLayoutResult = lbl,
                topLeft = Offset(
                    (xPx + (plotW / 24f) - lbl.size.width / 2f).coerceIn(leftPad, size.width - lbl.size.width),
                    topPad + plotH + 4.dp.toPx(),
                ),
            )
        }

        val curX = mapX(data.currentDayIndex.toFloat())
        val curY = mapY(data.currentEotMinutes)
        val dotColor = if (data.currentEotMinutes >= 0f) EOT_FAST_COLOR else EOT_SLOW_COLOR
        drawLine(
            color = colors.dropLine.copy(alpha = 0.55f),
            start = Offset(curX, topPad),
            end = Offset(curX, topPad + plotH),
            strokeWidth = 1.dp.toPx(),
            pathEffect = dash,
        )
        drawCircle(color = colorScheme.surface, radius = 5.5.dp.toPx(), center = Offset(curX, curY))
        drawCircle(color = dotColor, radius = 4.dp.toPx(), center = Offset(curX, curY))
    }
}

// =========================================================================
// 7. LUNAR ILLUMINATION D / W / M / Y CHART (WITH PHASE MARKERS)
// =========================================================================

@Composable
fun LunarIlluminationChart(
    data: LunarIlluminationData?,
    modifier: Modifier = Modifier,
) {
    if (data == null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val colors = LocalCustomColors.current
    val colorScheme = MaterialTheme.colorScheme
    val textMeasurer = rememberTextMeasurer()

    val labelStyle = remember(colors.chartLabel) {
        TextStyle(
            color = colors.chartLabel,
            fontSize = 10.sp,
            fontFamily = GoogleSansFlexRounded,
            fontFeatureSettings = "tnum",
        )
    }
    val tagStyle = remember(colorScheme.onSurface) {
        TextStyle(
            color = colorScheme.onSurface,
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = GoogleSansFlexRounded,
        )
    }

    val series = data.series

    Canvas(modifier = modifier.fillMaxSize()) {
        val leftPad = 36.dp.toPx()
        val rightPad = 12.dp.toPx()
        val topPad = 16.dp.toPx()
        val bottomPad = 20.dp.toPx()
        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

        val xRange = (series.maxX - series.minX).coerceAtLeast(1e-4f)
        fun mapX(x: Float): Float = leftPad + ((x - series.minX) / xRange).coerceIn(0f, 1f) * plotW
        fun mapY(pct: Float): Float = topPad + (1f - (pct / 100f).coerceIn(0f, 1f)) * plotH

        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
        for (pct in listOf(0, 25, 50, 75, 100)) {
            val yPx = mapY(pct.toFloat())
            drawLine(
                color = colorScheme.onSurfaceVariant.copy(alpha = 0.2f),
                start = Offset(leftPad, yPx),
                end = Offset(leftPad + plotW, yPx),
                strokeWidth = 0.75.dp.toPx(),
                pathEffect = dash,
            )
            if (pct % 50 == 0) {
                val m = textMeasurer.measure("$pct%", labelStyle)
                drawText(
                    textLayoutResult = m,
                    topLeft = Offset(
                        (leftPad - m.size.width - 4.dp.toPx()).coerceAtLeast(0f),
                        yPx - m.size.height / 2f,
                    ),
                )
            }
        }

        for ((tx, label) in series.xTicks) {
            val xPx = mapX(tx)
            drawLine(
                color = colorScheme.onSurfaceVariant.copy(alpha = ChartAlphas.GRID_VERTICAL),
                start = Offset(xPx, topPad),
                end = Offset(xPx, topPad + plotH),
                strokeWidth = 0.75.dp.toPx(),
            )
            val m = textMeasurer.measure(label, labelStyle)
            drawText(
                textLayoutResult = m,
                topLeft = Offset(
                    (xPx - m.size.width / 2f).coerceIn(leftPad, size.width - m.size.width - 2.dp.toPx()),
                    topPad + plotH + 4.dp.toPx(),
                ),
            )
        }

        val strokePath = Path()
        val fillPath = Path()
        val baseline = mapY(0f)
        for (i in series.xValues.indices) {
            val px = mapX(series.xValues[i])
            val py = mapY(series.yValues[i])
            if (i == 0) {
                strokePath.moveTo(px, py)
                fillPath.moveTo(px, baseline)
                fillPath.lineTo(px, py)
            } else {
                strokePath.lineTo(px, py)
                fillPath.lineTo(px, py)
            }
        }
        fillPath.lineTo(mapX(series.xValues.last()), baseline)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                0f to colors.moonPath.copy(alpha = 0.42f),
                1f to colors.moonPath.copy(alpha = 0.04f),
                startY = topPad,
                endY = topPad + plotH,
            ),
        )
        drawPath(
            path = strokePath,
            color = colors.moonPath,
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        for (marker in data.markers) {
            val mx = mapX(marker.x)
            val my = mapY(marker.y)
            drawCircle(color = colorScheme.surface, radius = 4.dp.toPx(), center = Offset(mx, my))
            drawCircle(color = colors.moon, radius = 2.8.dp.toPx(), center = Offset(mx, my))
            val lbl = textMeasurer.measure(marker.label, tagStyle)
            val ly = if (marker.y > 75f) my - lbl.size.height - 4.dp.toPx() else my - lbl.size.height - 6.dp.toPx()
            drawText(
                textLayoutResult = lbl,
                topLeft = Offset(
                    (mx - lbl.size.width / 2f).coerceIn(leftPad, size.width - lbl.size.width - 4.dp.toPx()),
                    ly.coerceIn(1.dp.toPx(), topPad + plotH - lbl.size.height),
                ),
            )
        }

        val cx = mapX(series.currentX)
        val cy = mapY(series.currentY)
        drawLine(
            color = colors.dropLine.copy(alpha = 0.6f),
            start = Offset(cx, topPad),
            end = Offset(cx, topPad + plotH),
            strokeWidth = 1.dp.toPx(),
            pathEffect = dash,
        )
        drawCircle(color = colorScheme.surface, radius = 5.5.dp.toPx(), center = Offset(cx, cy))
        drawCircle(color = colors.moonPath, radius = 4.dp.toPx(), center = Offset(cx, cy))
    }
}

internal fun formatSmartNumber(v: Float): String {
    if (!v.isFinite()) return "—"
    val a = abs(v)
    return when {
        a >= 1_000_000f -> "${"%.1f".format(v / 1_000_000f)}M"
        a >= 10_000f -> "${"%.0f".format(v / 1_000f)}k"
        a >= 1_000f -> "${"%.1f".format(v / 1_000f)}k"
        a >= 100f -> "${v.roundToInt()}"
        a >= 10f -> "%.1f".format(v)
        a >= 1f -> "%.2f".format(v)
        a >= 0.01f -> "%.2f".format(v)
        a == 0f -> "0"
        else -> "%.3f".format(v)
    }
}

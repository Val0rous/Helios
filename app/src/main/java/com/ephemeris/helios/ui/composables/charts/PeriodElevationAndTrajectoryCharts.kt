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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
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
import com.ephemeris.helios.utils.charts.transformApparentElevation
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val APPARENT_DEGREE_TICKS = listOf(-90, -56, -41, -30, -20, -10, 0, 10, 20, 30, 41, 56, 90)
private val APPARENT_TRAJECTORY_TICKS = listOf(-56, -30, -10, 0, 10, 30, 56)

/**
 * Renders Monthly or Yearly peak elevation curves for Sun, Moon, or Sun+Moon Combo.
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
    val calloutStyle = remember(colorScheme.onSurface) {
        TextStyle(
            color = colorScheme.onSurface,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = GoogleSansFlexRounded,
            fontFeatureSettings = "tnum",
        )
    }

    val primaryStroke = if (isPrimaryMoon) colors.moonPath else colors.sunPath
    val primaryFill = if (isPrimaryMoon) colors.fills.moonBackground else colors.fills.dayBackground
    val secondaryStroke = colors.moonPath
    val secondaryFill = colors.fills.moonBackground

    Canvas(modifier = modifier.fillMaxSize()) {
        val leftPad = 30.dp.toPx()
        val rightPad = 12.dp.toPx()
        val topPad = 14.dp.toPx()
        val bottomPad = 20.dp.toPx()
        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

        // Account for the full planetary solar/lunar noon range down to polar-night winter solstice
        // (-23.44° Sun, -28.6° Moon standstill -> fixed -30° floor up to +90° zenith) in both lin & sin modes.
        var dataMinDeg = -30f
        var dataMaxDeg = 90f
        for (v in primarySeries.yValues) if (v.isFinite()) {
            dataMinDeg = min(dataMinDeg, v)
            dataMaxDeg = max(dataMaxDeg, v)
        }
        secondarySeries?.yValues?.forEach { v ->
            if (v.isFinite()) {
                dataMinDeg = min(dataMinDeg, v)
                dataMaxDeg = max(dataMaxDeg, v)
            }
        }
        val minDeg = (floor(dataMinDeg / 10f) * 10f).coerceIn(-90f, -30f)
        val maxDeg = (ceil(dataMaxDeg / 10f) * 10f).coerceIn(90f, 90f)

        fun projectY(deg: Float): Float = if (isApparentElevation) transformApparentElevation(deg) else deg
        val minY = projectY(minDeg)
        val maxY = projectY(maxDeg)
        val ySpan = (maxY - minY).coerceAtLeast(1f)

        val xRange = (primarySeries.maxX - primarySeries.minX).coerceAtLeast(1f)
        fun mapX(x: Float): Float = leftPad + ((x - primarySeries.minX) / xRange).coerceIn(0f, 1f) * plotW
        fun mapYDeg(deg: Float): Float = topPad + (1f - ((projectY(deg) - minY) / ySpan).coerceIn(0f, 1f)) * plotH

        val horizonY = mapYDeg(horizonAltDeg)
        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))

        // Horizontal degree gridlines (apparent sin-spaced or uniform 30° across -30°..+90°)
        val ticks: List<Int> = if (isApparentElevation) {
            APPARENT_DEGREE_TICKS.filter { it >= minDeg.roundToInt() && it <= maxDeg.roundToInt() }
        } else {
            val yStep = 30
            val out = mutableListOf<Int>()
            var deg = (ceil(minDeg / yStep) * yStep).toInt()
            while (deg <= maxDeg.toInt()) {
                out.add(deg)
                deg += yStep
            }
            out
        }

        var lastLabelY = Float.NEGATIVE_INFINITY
        val minLabelSpacing = 12.dp.toPx()
        for (deg in ticks.asReversed()) {
            val yPx = mapYDeg(deg.toFloat())
            val isZero = deg == 0
            drawLine(
                color = colorScheme.onSurfaceVariant.copy(
                    alpha = if (isZero) 0.45f else ChartAlphas.GRID_HORIZONTAL * 0.7f,
                ),
                start = Offset(leftPad, yPx),
                end = Offset(leftPad + plotW, yPx),
                strokeWidth = if (isZero) 1.dp.toPx() else 0.75.dp.toPx(),
                pathEffect = if (isZero) null else dashEffect,
            )
            if (isZero || abs(yPx - lastLabelY) >= minLabelSpacing) {
                val txt = textMeasurer.measure("${deg}°", labelStyle)
                drawText(
                    textLayoutResult = txt,
                    topLeft = Offset(
                        (leftPad - txt.size.width - 4.dp.toPx()).coerceAtLeast(2.dp.toPx()),
                        (yPx - txt.size.height / 2f).coerceIn(0f, size.height - txt.size.height),
                    ),
                )
                lastLabelY = yPx
            }
        }

        // Subtle below-horizon night band
        if (horizonY < topPad + plotH) {
            drawRect(
                color = colors.fills.nightBackground.copy(alpha = 0.22f),
                topLeft = Offset(leftPad, horizonY),
                size = androidx.compose.ui.geometry.Size(plotW, (topPad + plotH - horizonY).coerceAtLeast(0f)),
            )
        }

        // X-axis ticks & labels
        for ((tx, label) in primarySeries.xTicks) {
            val xPx = mapX(tx)
            drawLine(
                color = colorScheme.onSurfaceVariant.copy(alpha = ChartAlphas.GRID_VERTICAL),
                start = Offset(xPx, topPad),
                end = Offset(xPx, topPad + plotH),
                strokeWidth = 0.75.dp.toPx(),
            )
            val measured = textMeasurer.measure(label, labelStyle)
            val lx = (xPx - measured.size.width / 2f).coerceIn(leftPad, size.width - measured.size.width - 2.dp.toPx())
            drawText(
                textLayoutResult = measured,
                topLeft = Offset(lx, topPad + plotH + 4.dp.toPx()),
            )
        }

        // Secondary series (Moon in Combo mode) drawn first so Sun stays crisp on top
        if (secondarySeries != null) {
            drawSeriesCurve(
                series = secondarySeries,
                strokeColor = secondaryStroke.copy(alpha = 0.85f),
                fillTopColor = secondaryFill.copy(alpha = 0.24f),
                baselineY = horizonY.coerceIn(topPad, topPad + plotH),
                strokeWidthPx = 1.75.dp.toPx(),
                mapX = ::mapX,
                mapY = ::mapYDeg,
            )
        }

        // Primary series
        drawSeriesCurve(
            series = primarySeries,
            strokeColor = primaryStroke,
            fillTopColor = primaryFill.copy(alpha = 0.42f),
            baselineY = horizonY.coerceIn(topPad, topPad + plotH),
            strokeWidthPx = 2.25.dp.toPx(),
            mapX = ::mapX,
            mapY = ::mapYDeg,
        )

        // Current date vertical marker + live dot
        val curX = mapX(primarySeries.currentX)
        drawLine(
            color = colors.dropLine.copy(alpha = 0.55f),
            start = Offset(curX, topPad),
            end = Offset(curX, topPad + plotH),
            strokeWidth = 1.dp.toPx(),
            pathEffect = dashEffect,
        )

        if (secondarySeries != null && secondarySeries.currentY.isFinite()) {
            val secY = mapYDeg(secondarySeries.currentY)
            drawCircle(color = colorScheme.surface, radius = 4.5.dp.toPx(), center = Offset(curX, secY))
            drawCircle(color = secondaryStroke, radius = 3.2.dp.toPx(), center = Offset(curX, secY))
        }

        if (primarySeries.currentY.isFinite()) {
            val curY = mapYDeg(primarySeries.currentY)
            drawCircle(color = colorScheme.surface, radius = 5.5.dp.toPx(), center = Offset(curX, curY))
            drawCircle(color = primaryStroke, radius = 4.dp.toPx(), center = Offset(curX, curY))

            // Compact value callout near the top
            val labelText = "${if (isPrimaryMoon) "Peak" else "Noon"} ${primarySeries.currentY.roundToInt()}°"
            val measured = textMeasurer.measure(labelText, calloutStyle)
            val badgeX = (curX + 6.dp.toPx()).let { candidate ->
                if (candidate + measured.size.width > size.width - rightPad) {
                    (curX - measured.size.width - 6.dp.toPx()).coerceAtLeast(leftPad)
                } else {
                    candidate
                }
            }
            drawText(
                textLayoutResult = measured,
                topLeft = Offset(badgeX, topPad + 1.dp.toPx()),
            )
        }
    }
}

/**
 * Renders Monthly or Yearly Trajectory (Elevation vs. Azimuth) showing Solstices / Lunistices,
 * Equinox / Equatorial path, a subtle shaded band between extremes, and Today's trajectory on top.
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
    val primary = sunData ?: moonData
    if (primary == null) {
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
    val legendStyle = remember(colors.chartLabel) {
        TextStyle(
            color = colors.chartLabel.copy(alpha = 0.85f),
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = GoogleSansFlexRounded,
        )
    }

    val shiftNorth = primary.shiftToNorthCenter

    Canvas(modifier = modifier.fillMaxSize()) {
        val leftPad = 30.dp.toPx()
        val rightPad = 12.dp.toPx()
        val topPad = 14.dp.toPx()
        val bottomPad = 20.dp.toPx()
        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

        val minY = -90f
        val maxY = 90f

        fun shiftAz(az: Float): Float = if (shiftNorth) (az + 180f) % 360f else ((az % 360f) + 360f) % 360f
        fun mapX(shiftedAz: Float): Float = leftPad + (shiftedAz / 360f).coerceIn(0f, 1f) * plotW
        fun mapY(alt: Float): Float {
            val projected = if (isApparentElevation) transformApparentElevation(alt) else alt
            return topPad + (1f - ((projected - minY) / (maxY - minY)).coerceIn(0f, 1f)) * plotH
        }

        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
        val horizonY = mapY(primary.horizonAltDeg)

        // Subtle below-horizon band
        drawRect(
            color = colors.fills.nightBackground.copy(alpha = 0.22f),
            topLeft = Offset(leftPad, horizonY),
            size = androidx.compose.ui.geometry.Size(plotW, (topPad + plotH - horizonY).coerceAtLeast(0f)),
        )

        // Altitude gridlines
        val degTicks = if (isApparentElevation) APPARENT_TRAJECTORY_TICKS else listOf(-60, -30, 0, 30, 60)
        for (deg in degTicks) {
            val yPx = mapY(deg.toFloat())
            val isZero = deg == 0
            drawLine(
                color = colorScheme.onSurfaceVariant.copy(
                    alpha = if (isZero) 0.45f else ChartAlphas.GRID_HORIZONTAL * 0.65f,
                ),
                start = Offset(leftPad, yPx),
                end = Offset(leftPad + plotW, yPx),
                strokeWidth = if (isZero) 1.dp.toPx() else 0.75.dp.toPx(),
                pathEffect = if (isZero) null else dashEffect,
            )
            val txt = textMeasurer.measure("${deg}°", labelStyle)
            drawText(
                textLayoutResult = txt,
                topLeft = Offset(
                    (leftPad - txt.size.width - 4.dp.toPx()).coerceAtLeast(2.dp.toPx()),
                    yPx - txt.size.height / 2f,
                ),
            )
        }

        // Compass ticks along X axis
        val compassTicks = if (shiftNorth) {
            listOf(0f to "S", 90f to "W", 180f to "N", 270f to "E", 360f to "S")
        } else {
            listOf(0f to "N", 90f to "E", 180f to "S", 270f to "W", 360f to "N")
        }
        for ((az, dir) in compassTicks) {
            val xPx = mapX(az)
            drawLine(
                color = colorScheme.onSurfaceVariant.copy(alpha = ChartAlphas.GRID_VERTICAL),
                start = Offset(xPx, topPad),
                end = Offset(xPx, topPad + plotH),
                strokeWidth = 0.75.dp.toPx(),
            )
            val txt = textMeasurer.measure(dir, labelStyle)
            val lx = (xPx - txt.size.width / 2f).coerceIn(leftPad, size.width - txt.size.width - 2.dp.toPx())
            drawText(
                textLayoutResult = txt,
                topLeft = Offset(lx, topPad + plotH + 4.dp.toPx()),
            )
        }

        clipRect(left = leftPad, top = topPad, right = leftPad + plotW, bottom = topPad + plotH) {
            if (moonData != null) {
                drawTrajectoryBundle(
                    data = moonData,
                    bandColor = colors.fills.moonBackground.copy(alpha = if (sunData != null) 0.14f else 0.24f),
                    extremeColor = colors.moonPath.copy(alpha = 0.45f),
                    equinoxColor = colors.moonPath.copy(alpha = 0.30f),
                    todayColor = colors.moonPath,
                    shiftAz = ::shiftAz,
                    mapX = ::mapX,
                    mapY = ::mapY,
                    textMeasurer = if (sunData == null) textMeasurer else null,
                    legendStyle = legendStyle,
                )
            }

            if (sunData != null) {
                drawTrajectoryBundle(
                    data = sunData,
                    bandColor = colors.fills.dayBackground.copy(alpha = 0.22f),
                    extremeColor = colors.sunPath.copy(alpha = 0.55f),
                    equinoxColor = colors.sunPath.copy(alpha = 0.38f),
                    todayColor = colors.sunPath,
                    shiftAz = ::shiftAz,
                    mapX = ::mapX,
                    mapY = ::mapY,
                    textMeasurer = textMeasurer,
                    legendStyle = legendStyle,
                )
            }
        }

        // Live body markers on today's trajectory
        if (moonData != null && currentMoonAzimuth != null && currentMoonAltitude != null) {
            val mx = mapX(shiftAz(currentMoonAzimuth))
            val my = mapY(currentMoonAltitude)
            drawCircle(color = colorScheme.surface, radius = 5.5.dp.toPx(), center = Offset(mx, my))
            drawCircle(color = colors.moonPath, radius = 4.dp.toPx(), center = Offset(mx, my))
        }
        if (sunData != null && currentSunAzimuth != null && currentSunAltitude != null) {
            val sx = mapX(shiftAz(currentSunAzimuth))
            val sy = mapY(currentSunAltitude)
            drawCircle(color = colorScheme.surface, radius = 6.dp.toPx(), center = Offset(sx, sy))
            drawCircle(color = colors.sun, radius = 4.5.dp.toPx(), center = Offset(sx, sy))
        }
    }
}

private fun DrawScope.drawTrajectoryBundle(
    data: PeriodTrajectoryData,
    bandColor: Color,
    extremeColor: Color,
    equinoxColor: Color,
    todayColor: Color,
    shiftAz: (Float) -> Float,
    mapX: (Float) -> Float,
    mapY: (Float) -> Float,
    textMeasurer: TextMeasurer?,
    legendStyle: TextStyle,
) {
    val bins = 90
    val maxAltPerBin = FloatArray(bins) { Float.NEGATIVE_INFINITY }
    val minAltPerBin = FloatArray(bins) { Float.POSITIVE_INFINITY }

    fun accumulate(curve: TrajectoryCurve) {
        for (i in curve.azimuths.indices) {
            val sAz = shiftAz(curve.azimuths[i])
            val alt = curve.altitudes[i]
            val b = ((sAz / 360f) * (bins - 1)).roundToInt().coerceIn(0, bins - 1)
            if (alt > maxAltPerBin[b]) maxAltPerBin[b] = alt
            if (alt < minAltPerBin[b]) minAltPerBin[b] = alt
        }
    }
    accumulate(data.highExtreme)
    accumulate(data.lowExtreme)
    data.middleCurve?.let { accumulate(it) }

    val validBins = (0 until bins).filter { maxAltPerBin[it].isFinite() && minAltPerBin[it].isFinite() }
    if (validBins.size >= 2) {
        val bandPath = Path().apply {
            val firstB = validBins.first()
            moveTo(mapX(firstB * (360f / (bins - 1))), mapY(maxAltPerBin[firstB]))
            for (b in validBins.drop(1)) {
                lineTo(mapX(b * (360f / (bins - 1))), mapY(maxAltPerBin[b]))
            }
            for (b in validBins.asReversed()) {
                lineTo(mapX(b * (360f / (bins - 1))), mapY(minAltPerBin[b]))
            }
            close()
        }
        drawPath(path = bandPath, color = bandColor)
    }

    val dashThin = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
    val dotThin = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx()))

    drawWrappedTrajectory(data.highExtreme, extremeColor, 1.3.dp.toPx(), dashThin, shiftAz, mapX, mapY)
    drawWrappedTrajectory(data.lowExtreme, extremeColor, 1.3.dp.toPx(), dashThin, shiftAz, mapX, mapY)

    data.middleCurve?.let {
        drawWrappedTrajectory(it, equinoxColor, 1.1.dp.toPx(), dotThin, shiftAz, mapX, mapY)
    }

    drawWrappedTrajectory(data.todayCurve, todayColor, 2.3.dp.toPx(), null, shiftAz, mapX, mapY)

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
                    (x - m.size.width / 2f).coerceIn(32.dp.toPx(), size.width - m.size.width - 14.dp.toPx()),
                    y.coerceIn(14.dp.toPx(), size.height - 26.dp.toPx() - m.size.height),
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
    fillTopColor: Color,
    baselineY: Float,
    strokeWidthPx: Float,
    mapX: (Float) -> Float,
    mapY: (Float) -> Float,
) {
    val n = series.xValues.size
    if (n < 2) return
    val strokePath = Path()
    val fillPath = Path()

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
        fillPath.moveTo(startX, baselineY)
        fillPath.lineTo(startX, startY)

        for (k in segStart + 1..segEnd) {
            val px = mapX(series.xValues[k])
            val py = mapY(series.yValues[k])
            strokePath.lineTo(px, py)
            fillPath.lineTo(px, py)
        }
        fillPath.lineTo(mapX(series.xValues[segEnd]), baselineY)
        fillPath.close()
    }

    drawPath(
        path = fillPath,
        brush = Brush.verticalGradient(
            0f to fillTopColor,
            1f to fillTopColor.copy(alpha = 0.03f),
        ),
    )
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

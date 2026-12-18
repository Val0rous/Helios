package com.ephemeris.helios.ui.composables.charts

import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ephemeris.helios.ui.theme.GoogleSansFlexRounded
import com.ephemeris.helios.ui.theme.LocalCustomColors
import com.ephemeris.helios.utils.Charts
import com.ephemeris.helios.utils.charts.ChartData
import com.ephemeris.helios.utils.charts.IS_APPARENT_ELEVATION_DEFAULT
import com.ephemeris.helios.utils.charts.buildDynamicPath
import com.ephemeris.helios.utils.charts.buildNightVerticalTwilightBands
import com.ephemeris.helios.utils.charts.buildUVSliceBands
import com.ephemeris.helios.utils.charts.createHorizontalBrush
import com.ephemeris.helios.utils.charts.drawCurvePath
import com.ephemeris.helios.utils.charts.drawDayNightAreaFill
import com.ephemeris.helios.utils.charts.drawDayNightBackground
import com.ephemeris.helios.utils.charts.drawDayNightHorizontalTwilights
import com.ephemeris.helios.utils.charts.drawElapsedPath
import com.ephemeris.helios.utils.charts.drawElapsedTimePath
import com.ephemeris.helios.utils.charts.drawHorizonLine
import com.ephemeris.helios.utils.charts.drawNightVerticalTwilights
import com.ephemeris.helios.utils.charts.drawPreparedXLabels
import com.ephemeris.helios.utils.charts.drawPreparedYLabels
import com.ephemeris.helios.utils.charts.drawUVSlices
import com.ephemeris.helios.utils.charts.drawVerticalDropLine
import com.ephemeris.helios.utils.charts.getColorTemperatureBrushGradient
import com.ephemeris.helios.utils.charts.getMapX
import com.ephemeris.helios.utils.charts.getMapY
import com.ephemeris.helios.utils.charts.getMaxX
import com.ephemeris.helios.utils.charts.getMaxY
import com.ephemeris.helios.utils.charts.getMinX
import com.ephemeris.helios.utils.charts.getMinY
import com.ephemeris.helios.utils.charts.getZeroYPixel
import com.ephemeris.helios.utils.charts.interpolateYAtHour
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import com.ephemeris.helios.utils.LocalIs24HourFormat
import com.ephemeris.helios.utils.calc.EclipseEphemeris.InstantEclipseState
import com.ephemeris.helios.utils.charts.LocalTrajectoryCenterMode
import com.ephemeris.helios.utils.charts.prepareXLabels
import com.ephemeris.helios.utils.charts.prepareYLabels
import com.ephemeris.helios.utils.charts.transformApparentElevation
import com.ephemeris.helios.utils.location.Coordinates
import kotlin.math.abs

private class DailyChartStaticData(
    val isTrajectory: Boolean,
    val shouldTransform: Boolean,
    val shiftTrajectory: Boolean,
    val drawXValues: FloatArray,
    val drawYValues: FloatArray,
    val drawSecondaryXValues: FloatArray?,
    val drawSecondaryYValues: FloatArray?,
    val minX: Float,
    val maxX: Float,
    val minY: Float,
    val maxY: Float,
)

private fun buildNaNAwarePaths(
    xValues: FloatArray,
    drawYValues: FloatArray,
    zeroYPixel: Float,
    mapX: (Float) -> Float,
    mapY: (Float) -> Float,
): Pair<Path, Path> {
    val curvePath = Path().apply {
        var inSegment = false
        for (i in xValues.indices) {
            val y = drawYValues[i]
            if (!y.isNaN()) {
                if (!inSegment) {
                    moveTo(mapX(xValues[i]), mapY(y))
                    inSegment = true
                } else {
                    lineTo(mapX(xValues[i]), mapY(y))
                }
            } else {
                inSegment = false
            }
        }
    }
    val fillPath = Path().apply {
        var i = 0
        val n = xValues.size
        while (i < n) {
            while (i < n && drawYValues[i].isNaN()) i++
            if (i >= n) break
            val segStart = i
            while (i < n && !drawYValues[i].isNaN()) i++
            val segEnd = i - 1

            moveTo(mapX(xValues[segStart]), zeroYPixel)
            lineTo(mapX(xValues[segStart]), mapY(drawYValues[segStart]))
            for (k in segStart + 1..segEnd) {
                lineTo(mapX(xValues[k]), mapY(drawYValues[k]))
            }
            lineTo(mapX(xValues[segEnd]), zeroYPixel)
            close()
        }
    }
    return curvePath to fillPath
}

/**
 * Unified daily chart supporting single-body (Sun or Moon) and dual-body Combo (Sun primary +
 * Moon secondary) Elevation & Trajectory plots without duplicating geometry, twilight bands,
 * label caching, or scrubbing logic.
 */
@Composable
fun DailyChart(
    xValues: FloatArray,
    yValues: FloatArray,
    chartType: Charts,
    currentHour: Float,
    currentAzimuth: Float,
    currentAltitude: Float,
    coordinates: Coordinates?,
    modifier: Modifier = Modifier,
    isApparentElevation: Boolean = IS_APPARENT_ELEVATION_DEFAULT,
    liveHour: Float = currentHour,
    moonPhase: MoonPhaseAppearance = MoonPhaseAppearance.Full,
    collapseFraction: Float = 0f,
    secondaryXValues: FloatArray? = null,
    secondaryYValues: FloatArray? = null,
    currentSecondaryAzimuth: Float = 0f,
    currentSecondaryAltitude: Float = 0f,
    secondaryChartType: Charts? = null,
    eclipseMarkers: List<EclipseContactMarker> = emptyList(),
    liveEclipse: InstantEclipseState? = null,
) {
    val hasSecondary = secondaryXValues != null &&
        secondaryYValues != null &&
        secondaryXValues.isNotEmpty() &&
        secondaryYValues.isNotEmpty() &&
        secondaryChartType != null

    val primaryIconChartType = when (chartType) {
        is Charts.SunMoonCombo -> Charts.Sun.Daily.Elevation
        else -> chartType
    }
    val primaryStrokeChartType = when (chartType) {
        is Charts.SunMoonCombo.Daily.Elevation -> Charts.Sun.Daily.Elevation
        is Charts.SunMoonCombo.Daily.Trajectory -> Charts.Sun.Daily.Trajectory
        else -> chartType
    }
    val secondaryIconChartType = secondaryChartType ?: Charts.Moon.Daily.Elevation

    val drawChartIcon = rememberChartIconDrawer(
        chartType = primaryIconChartType,
        moonPhase = moonPhase,
        applyMoonTilt = true,
    )
    val drawSecondaryIcon = rememberChartIconDrawer(
        chartType = secondaryIconChartType,
        moonPhase = moonPhase,
        applyMoonTilt = true,
    )

    val colors = LocalCustomColors.current
    val colorScheme = MaterialTheme.colorScheme
    val fills = colors.fills
    val dayFill = fills.dayBackground
    val elapsedDayFill = when (primaryStrokeChartType) {
        Charts.Sun.Daily.Elevation -> fills.elapsedDay
        Charts.Moon.Daily.Elevation -> fills.elapsedMoon
        else -> fills.elapsedOther
    }
    val elapsedMoonFill = fills.elapsedMoon
    val elapsedNightFill = fills.elapsedNight
    val moonBelowHorizonFill = fills.nightBackground

    val context = LocalContext.current
    val textMeasurer = rememberTextMeasurer(cacheSize = 32)
    val baseLabelStyle = MaterialTheme.typography.labelSmall
    val labelStyle = remember(colors.chartLabel, baseLabelStyle) {
        baseLabelStyle.copy(
            fontFamily = GoogleSansFlexRounded,
            color = colors.chartLabel,
            fontSize = (9.5).sp,
            fontFeatureSettings = "tnum",
        )
    }

    val trajectoryCenterMode = LocalTrajectoryCenterMode.current

    // 1. Cache day-level array transforms, bounds, and trajectory shift
    val staticData = remember(
        xValues,
        yValues,
        secondaryXValues,
        secondaryYValues,
        chartType,
        isApparentElevation,
        trajectoryCenterMode,
    ) {
        if (xValues.isEmpty() || yValues.isEmpty()) return@remember null

        val className = chartType.javaClass.simpleName
        val isTrajectory = className.contains("Trajectory")
        val isElevationOrTrajectory = className.contains("Elevation") || isTrajectory
        val shouldTransform = isApparentElevation && isElevationOrTrajectory

        val drawYValues = if (shouldTransform) transformApparentElevation(yValues) else yValues

        // Trajectory shift dictated by Settings (default fixed 180° South center; optional 0° North or Auto)
        val shiftTrajectory = if (isTrajectory) {
            val peakIndex = yValues.indices.maxByOrNull { yValues[it] } ?: 0
            val autoShiftNorth = xValues[peakIndex] !in 90f..270f
            trajectoryCenterMode.shouldShiftToNorth(autoShiftNorth)
        } else {
            false
        }

        val drawXValues = if (isTrajectory) {
            FloatArray(xValues.size) { i ->
                if (shiftTrajectory) (xValues[i] + 180f) % 360f else xValues[i]
            }
        } else {
            xValues
        }

        val drawSecondaryY = if (hasSecondary) {
            if (shouldTransform) transformApparentElevation(secondaryYValues) else secondaryYValues
        } else {
            null
        }
        val drawSecondaryX = if (hasSecondary) {
            if (isTrajectory) {
                FloatArray(secondaryXValues.size) { i ->
                    if (shiftTrajectory) (secondaryXValues[i] + 180f) % 360f else secondaryXValues[i]
                }
            } else {
                secondaryXValues
            }
        } else {
            null
        }

        DailyChartStaticData(
            isTrajectory = isTrajectory,
            shouldTransform = shouldTransform,
            shiftTrajectory = shiftTrajectory,
            drawXValues = drawXValues,
            drawYValues = drawYValues,
            drawSecondaryXValues = drawSecondaryX,
            drawSecondaryYValues = drawSecondaryY,
            minX = getMinX(xValues, chartType),
            maxX = getMaxX(xValues, chartType),
            minY = if (hasSecondary) -90f else getMinY(yValues, chartType),
            maxY = if (hasSecondary) 90f else getMaxY(yValues, chartType),
        )
    }

    // 2. Keep per-frame scrubbing values in stable State holders so onDrawBehind redraws
    //    without invalidating cached paths, bands, labels, & gradient brushes in drawWithCache
    val currentHourState = rememberUpdatedState(currentHour)
    val liveHourState = rememberUpdatedState(liveHour)
    val currentAzimuthState = rememberUpdatedState(currentAzimuth)
    val currentAltitudeState = rememberUpdatedState(currentAltitude)
    val currentSecondaryAzimuthState = rememberUpdatedState(currentSecondaryAzimuth)
    val currentSecondaryAltitudeState = rememberUpdatedState(currentSecondaryAltitude)
    val drawChartIconState = rememberUpdatedState(drawChartIcon)
    val drawSecondaryIconState = rememberUpdatedState(drawSecondaryIcon)
    val moonPhaseState = rememberUpdatedState(moonPhase)
    val collapseFractionState = rememberUpdatedState(collapseFraction)
    val liveEclipseState = rememberUpdatedState(liveEclipse)
    val eclipseMarkersState = rememberUpdatedState(eclipseMarkers)

    // 3. Cache size-dependent Paths, bands, labels & gradient Brushes inside Modifier.drawWithCache
    val is24Hour = LocalIs24HourFormat.current
    val drawModifier = remember(
        staticData,
        xValues,
        yValues,
        secondaryXValues,
        secondaryYValues,
        chartType,
        primaryStrokeChartType,
        secondaryChartType,
        hasSecondary,
        coordinates,
        colors,
        colorScheme,
        dayFill,
        elapsedDayFill,
        elapsedNightFill,
        labelStyle,
        textMeasurer,
        context,
        is24Hour,
        eclipseMarkers,
    ) {
        Modifier.drawWithCache {
            if (staticData == null) return@drawWithCache onDrawBehind { }

            val fullHeightPx = 140.dp.toPx()
            val compactHeightPx = 58.dp.toPx()
            val heightFraction = ((size.height - compactHeightPx) / (fullHeightPx - compactHeightPx))
                .coerceIn(0f, 1f)
            val topPaddingPx = if (hasSecondary) 18.dp.toPx() else (13.dp.toPx() + 5.dp.toPx() * heightFraction)
            val bottomPaddingPx = if (hasSecondary) 16.dp.toPx() else (5.dp.toPx() + 11.dp.toPx() * heightFraction)

            val params = ChartData(
                xValues = xValues,
                yValues = staticData.drawYValues,
                minX = staticData.minX,
                maxX = staticData.maxX,
                minY = staticData.minY,
                maxY = staticData.maxY,
                width = size.width,
                height = size.height,
                verticalPaddingPx = topPaddingPx,
                topPaddingPx = topPaddingPx,
                bottomPaddingPx = bottomPaddingPx,
            )

            fun mapX(x: Float) = getMapX(x, params)
            fun mapY(y: Float) = getMapY(y, params, chartType)
            val zeroYPixel = getZeroYPixel(chartType, ::mapY, coordinates, staticData.shouldTransform)

            fun buildDynPath(start: Int, end: Int, isFill: Boolean, xs: FloatArray, ys: FloatArray) =
                buildDynamicPath(start, end, isFill, xs, ys, zeroYPixel, ::mapX, ::mapY)

            val primaryCurvePath: Path
            val primaryFillPath: Path
            if (staticData.isTrajectory) {
                primaryCurvePath = buildDynPath(0, staticData.drawXValues.size - 1, false, staticData.drawXValues, staticData.drawYValues)
                primaryFillPath = buildDynPath(0, staticData.drawXValues.size - 1, true, staticData.drawXValues, staticData.drawYValues)
            } else {
                val (c, f) = buildNaNAwarePaths(xValues, staticData.drawYValues, zeroYPixel, ::mapX, ::mapY)
                primaryCurvePath = c
                primaryFillPath = f
            }

            val secondaryCurvePath: Path?
            val secondaryFillPath: Path?
            if (hasSecondary && staticData.drawSecondaryXValues != null && staticData.drawSecondaryYValues != null && secondaryXValues != null) {
                if (staticData.isTrajectory) {
                    secondaryCurvePath = buildDynPath(0, staticData.drawSecondaryXValues.size - 1, false, staticData.drawSecondaryXValues, staticData.drawSecondaryYValues)
                    secondaryFillPath = buildDynPath(0, staticData.drawSecondaryXValues.size - 1, true, staticData.drawSecondaryXValues, staticData.drawSecondaryYValues)
                } else {
                    val (c, f) = buildNaNAwarePaths(secondaryXValues, staticData.drawSecondaryYValues, zeroYPixel, ::mapX, ::mapY)
                    secondaryCurvePath = c
                    secondaryFillPath = f
                }
            } else {
                secondaryCurvePath = null
                secondaryFillPath = null
            }

            val nightTwilightBands = if (staticData.isTrajectory) {
                emptyList()
            } else {
                buildNightVerticalTwilightBands(
                    colors = colors,
                    params = params,
                    mapX = ::mapX,
                    chartType = primaryStrokeChartType,
                    isApparentElevation = staticData.shouldTransform,
                )
            }
            val uvSliceBands = if (!staticData.isTrajectory && chartType == Charts.Sun.Daily.UvIntensity) {
                buildUVSliceBands(params = params, mapX = ::mapX, colors = colors)
            } else {
                emptyList()
            }

            val shouldPrepareLabels = hasSecondary || (heightFraction > 0.2f && collapseFractionState.value < 0.42f)
            val preparedYLabels = if (shouldPrepareLabels) {
                prepareYLabels(
                    chartType = chartType,
                    materialTheme = colorScheme,
                    params = params,
                    mapY = ::mapY,
                    textMeasurer = textMeasurer,
                    labelStyle = labelStyle,
                    isApparentElevation = staticData.shouldTransform,
                )
            } else {
                null
            }
            val preparedXLabels = if (shouldPrepareLabels) {
                prepareXLabels(
                    chartType = chartType,
                    materialTheme = colorScheme,
                    params = params,
                    mapX = ::mapX,
                    textMeasurer = textMeasurer,
                    labelStyle = labelStyle,
                    context = context,
                    isShiftTrajectory = if (staticData.isTrajectory) staticData.shiftTrajectory else false,
                    is24HourOverride = is24Hour,
                )
            } else {
                null
            }

            val dayBrush: Brush? = if (staticData.isTrajectory || hasSecondary) {
                null
            } else {
                when (chartType) {
                    Charts.Sun.Daily.ColorTemperature, Charts.Moon.Daily.ColorTemperature -> {
                        getColorTemperatureBrushGradient(false, ::mapY, params, colors)
                    }

                    Charts.Sun.Daily.AirMass, Charts.Moon.Daily.AirMass -> {
                        createHorizontalBrush({ i, value ->
                            val isNight = value == 0f && (
                                i == 0 ||
                                i == params.xValues.lastIndex ||
                                params.yValues.getOrNull(i - 5) == 0f ||
                                params.yValues.getOrNull(i + 5) == 0f
                            )
                            if (isNight) fills.amHorizon
                            else lerp(fills.amZenith, fills.amHorizon, (value.coerceIn(1f, 10f) - 1f) / 9f)
                        }, params)
                    }

                    Charts.Sun.Daily.Shadows, Charts.Moon.Daily.Shadows -> {
                        createHorizontalBrush({ i, value ->
                            val isNight = value == 0f && (
                                i == 0 ||
                                i == params.xValues.lastIndex ||
                                params.yValues.getOrNull(i - 5) == 0f ||
                                params.yValues.getOrNull(i + 5) == 0f
                            )
                            if (isNight) fills.shadowLong
                            else lerp(fills.shadowShort, fills.shadowLong, value.coerceIn(0f, 10f) / 10f)
                        }, params)
                    }

                    Charts.Sun.Daily.Illuminance, Charts.Moon.Daily.Illuminance -> {
                        val absoluteMaxLux = if (chartType == Charts.Moon.Daily.Illuminance) 0.3f else 100000f
                        Brush.verticalGradient(
                            0.0f to fills.luxBright,
                            1.0f to fills.luxDim,
                            startY = mapY(absoluteMaxLux),
                            endY = zeroYPixel,
                        )
                    }

                    Charts.Sun.Daily.Irradiance -> {
                        createHorizontalBrush({ _, value ->
                            val fraction = (value / 950f).coerceIn(0f, 1f)
                            if (fraction <= 0.5f) lerp(fills.irrLow, fills.irrMid, fraction * 2f)
                            else lerp(fills.irrMid, fills.irrHigh, (fraction - 0.5f) * 2f)
                        }, params)
                    }

                    else -> null
                }
            }

            var cachedBestIndex = -1
            var cachedElapsedLinePath: Path? = null
            var cachedSecondaryElapsedPath: Path? = null

            onDrawBehind {
                val hour = currentHourState.value
                val liveHr = liveHourState.value

                val drawCurrentX: Float
                val rawCurrentY: Float
                val drawCurrentY: Float

                var drawSecondaryCurrentX = hour
                var rawSecondaryY = Float.NaN
                var drawSecondaryY = Float.NaN

                if (staticData.isTrajectory) {
                    val azimuth = currentAzimuthState.value
                    val altitude = currentAltitudeState.value

                    drawCurrentX = if (staticData.shiftTrajectory) (azimuth + 180f) % 360f else azimuth
                    rawCurrentY = altitude
                    drawCurrentY = if (staticData.shouldTransform && !altitude.isNaN()) {
                        transformApparentElevation(altitude)
                    } else {
                        altitude
                    }

                    if (hasSecondary) {
                        val secAz = currentSecondaryAzimuthState.value
                        val secAlt = currentSecondaryAltitudeState.value
                        drawSecondaryCurrentX = if (staticData.shiftTrajectory) (secAz + 180f) % 360f else secAz
                        rawSecondaryY = secAlt
                        drawSecondaryY = if (staticData.shouldTransform && !secAlt.isNaN()) {
                            transformApparentElevation(secAlt)
                        } else {
                            secAlt
                        }
                    }

                    val bestIndex = ((liveHr / 24f) * (staticData.drawXValues.size - 1))
                        .toInt()
                        .coerceIn(0, staticData.drawXValues.size - 1)
                    if (bestIndex != cachedBestIndex) {
                        cachedBestIndex = bestIndex
                        cachedElapsedLinePath = buildDynPath(0, bestIndex, false, staticData.drawXValues, staticData.drawYValues)
                        if (hasSecondary && staticData.drawSecondaryXValues != null && staticData.drawSecondaryYValues != null) {
                            val secIdx = bestIndex.coerceAtMost(staticData.drawSecondaryXValues.lastIndex)
                            cachedSecondaryElapsedPath = buildDynPath(0, secIdx, false, staticData.drawSecondaryXValues, staticData.drawSecondaryYValues)
                        }
                    }
                } else {
                    drawCurrentX = hour
                    rawCurrentY = interpolateYAtHour(yValues, hour)
                    drawCurrentY = interpolateYAtHour(staticData.drawYValues, hour)

                    if (hasSecondary && secondaryYValues != null && staticData.drawSecondaryYValues != null) {
                        drawSecondaryCurrentX = hour
                        rawSecondaryY = interpolateYAtHour(secondaryYValues, hour)
                        drawSecondaryY = interpolateYAtHour(staticData.drawSecondaryYValues, hour)
                    }
                }

                val currentXPx = mapX(drawCurrentX)
                val currentYPx = if (drawCurrentY.isNaN()) zeroYPixel else mapY(drawCurrentY)
                val secondaryXPx = mapX(drawSecondaryCurrentX)
                val secondaryYPx = if (drawSecondaryY.isNaN()) zeroYPixel else mapY(drawSecondaryY)

                val collapse = collapseFractionState.value.coerceIn(0f, 1f)
                val dayBg = lerp(colorScheme.surface, colorScheme.surfaceContainer, collapse)
                val nightBg = colorScheme.surfaceVariant

                // 1. Backgrounds & Area Fills (dictated by primary body)
                drawDayNightBackground(
                    colorScheme = colorScheme,
                    params = params,
                    zeroYPixel = zeroYPixel,
                    dayBackground = dayBg,
                    nightBackground = nightBg,
                )
                drawDayNightAreaFill(
                    fillPath = primaryFillPath,
                    colorScheme = colorScheme,
                    zeroYPixel = zeroYPixel,
                    dayBackground = dayBg,
                    nightBackground = nightBg,
                )

                if (staticData.isTrajectory) {
                    drawDayNightHorizontalTwilights(
                        primaryFillPath,
                        colors,
                        params,
                        zeroYPixel,
                        ::mapY,
                        primaryStrokeChartType,
                        staticData.shouldTransform,
                    )
                } else {
                    clipPath(primaryFillPath) {
                        clipRect(bottom = zeroYPixel) {
                            when {
                                chartType == Charts.Sun.Daily.UvIntensity -> drawUVSlices(
                                    bands = uvSliceBands,
                                    zeroYPixel = zeroYPixel,
                                )

                                dayBrush != null -> drawRect(
                                    brush = dayBrush,
                                    topLeft = Offset(0f, 0f),
                                    size = Size(params.width, zeroYPixel),
                                )

                                else -> drawRect(
                                    color = dayFill,
                                    topLeft = Offset(0f, 0f),
                                    size = Size(params.width, zeroYPixel),
                                )
                            }
                        }

                        drawNightVerticalTwilights(
                            bands = nightTwilightBands,
                            zeroYPixel = zeroYPixel,
                            canvasHeight = params.height,
                        )

                        if (chartType == Charts.Moon.Daily.Elevation) {
                            clipRect(top = zeroYPixel) {
                                drawRect(
                                    color = moonBelowHorizonFill,
                                    topLeft = Offset(0f, zeroYPixel),
                                    size = Size(params.width, (params.height - zeroYPixel).coerceAtLeast(0f)),
                                )
                            }
                        }

                        clipRect(right = currentXPx) {
                            clipRect(bottom = zeroYPixel) {
                                drawPath(path = primaryFillPath, color = elapsedDayFill)
                            }
                            clipRect(top = zeroYPixel) {
                                drawPath(path = primaryFillPath, color = elapsedNightFill)
                            }
                        }
                    }

                    if (secondaryFillPath != null) {
                        val secondaryAboveElapsedFill = if (secondaryChartType == Charts.Moon.Daily.Elevation) {
                            elapsedMoonFill
                        } else {
                            elapsedNightFill
                        }
                        clipPath(secondaryFillPath) {
                            clipRect(right = secondaryXPx) {
                                clipRect(bottom = zeroYPixel) {
                                    drawPath(path = secondaryFillPath, color = secondaryAboveElapsedFill)
                                }
                                clipRect(top = zeroYPixel) {
                                    drawPath(path = secondaryFillPath, color = elapsedNightFill)
                                }
                            }
                        }
                    }
                }

                // 2. Secondary Body Curve (drawn behind primary)
                if (secondaryCurvePath != null && secondaryChartType != null) {
                    drawCurvePath(secondaryCurvePath, colors)
                    if (staticData.isTrajectory) {
                        cachedSecondaryElapsedPath?.let { drawElapsedPath(it, colors, secondaryChartType) }
                    } else {
                        drawElapsedTimePath(secondaryCurvePath, colors, secondaryChartType, secondaryXPx)
                    }
                }

                // 3. Primary Body Curve (drawn on top)
                drawCurvePath(primaryCurvePath, colors)
                if (staticData.isTrajectory) {
                    cachedElapsedLinePath?.let { drawElapsedPath(it, colors, primaryStrokeChartType) }
                } else {
                    drawElapsedTimePath(primaryCurvePath, colors, primaryStrokeChartType, currentXPx)
                }

                // 4. Eclipse contact markers & pre-measured legends
                val labelAlpha = (1f - collapse * 2.5f).coerceIn(0f, 1f)
                val iconScale = 1f - 0.28f * collapse

                val markers = eclipseMarkersState.value
                if (markers.isNotEmpty()) {
                    val isSolarEclipse = markers.first().isSolar
                    val accentColor = if (isSolarEclipse) Color(0xFFFFB300) else Color(0xFFE5533D)
                    val peakColor = if (isSolarEclipse) Color(0xFFFFD54F) else Color(0xFFFF7043)
                    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f)

                    if (!staticData.isTrajectory) {
                        val onDateMarkers = markers.mapNotNull { m ->
                            m.elapsedHourOnDate?.let { hr -> m to mapX(hr) }
                        }
                        if (onDateMarkers.size >= 2) {
                            val leftX = onDateMarkers.minOf { it.second }
                            val rightX = onDateMarkers.maxOf { it.second }
                            drawRect(
                                color = accentColor.copy(alpha = 0.11f),
                                topLeft = Offset(leftX, 0f),
                                size = Size((rightX - leftX).coerceAtLeast(1f), params.height),
                            )
                            val coreXs = onDateMarkers.filter { it.first.isCoreContact && !it.first.isPeak }
                            if (coreXs.size >= 2) {
                                val coreLeft = coreXs.minOf { it.second }
                                val coreRight = coreXs.maxOf { it.second }
                                drawRect(
                                    color = accentColor.copy(alpha = 0.16f),
                                    topLeft = Offset(coreLeft, 0f),
                                    size = Size((coreRight - coreLeft).coerceAtLeast(1f), params.height),
                                )
                            }
                        }

                        var lastLabelRightX = Float.NEGATIVE_INFINITY
                        val minLabelGapPx = 3.dp.toPx()
                        val contactLabelStyle = labelStyle.copy(
                            fontSize = 8.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = peakColor,
                        )
                        val curveYsForMarker = if (!isSolarEclipse && hasSecondary && staticData.drawSecondaryYValues != null) {
                            staticData.drawSecondaryYValues
                        } else {
                            staticData.drawYValues
                        }

                        // Priority order for labels: Peak first, then outer/umbral contacts
                        val labeledSet = buildSet {
                            onDateMarkers.firstOrNull { it.first.isPeak }?.let { add(it.first.label) }
                            onDateMarkers.firstOrNull()?.let { add(it.first.label) }
                            onDateMarkers.lastOrNull()?.let { add(it.first.label) }
                            onDateMarkers.filter { it.first.isCoreContact }.forEach { add(it.first.label) }
                        }

                        for ((marker, mx) in onDateMarkers) {
                            val lineAlpha = when {
                                marker.isPeak -> 0.80f
                                marker.isCoreContact -> 0.55f
                                marker.isAboveHorizon -> 0.42f
                                else -> 0.24f
                            }
                            drawLine(
                                color = (if (marker.isPeak) peakColor else accentColor).copy(alpha = lineAlpha),
                                start = Offset(mx, topPaddingPx * 0.45f),
                                end = Offset(mx, params.height - bottomPaddingPx * 0.45f),
                                strokeWidth = if (marker.isPeak) 1.35.dp.toPx() else 0.9.dp.toPx(),
                                pathEffect = if (marker.isPeak) null else dashEffect,
                            )

                            val hr = marker.elapsedHourOnDate ?: continue
                            val yVal = interpolateYAtHour(curveYsForMarker, hr)
                            if (!yVal.isNaN()) {
                                val my = mapY(yVal)
                                val dotR = if (marker.isPeak) 3.4.dp.toPx() else 2.2.dp.toPx()
                                drawCircle(
                                    color = if (marker.isPeak) peakColor else accentColor.copy(alpha = if (marker.isAboveHorizon) 0.95f else 0.45f),
                                    radius = dotR,
                                    center = Offset(mx, my),
                                )
                                if (marker.isPeak) {
                                    drawCircle(
                                        color = colorScheme.surface,
                                        radius = dotR + 1.1.dp.toPx(),
                                        center = Offset(mx, my),
                                        style = Stroke(width = 1.dp.toPx()),
                                    )
                                }
                            }

                            if (labelAlpha > 0.1f && marker.label in labeledSet) {
                                val measured = textMeasurer.measure(marker.label, contactLabelStyle)
                                val lx = (mx - measured.size.width / 2f)
                                    .coerceIn(2.dp.toPx(), (params.width - measured.size.width - 2.dp.toPx()).coerceAtLeast(2.dp.toPx()))
                                if (lx >= lastLabelRightX + minLabelGapPx || marker.isPeak) {
                                    if (lx >= lastLabelRightX + minLabelGapPx) {
                                        drawText(
                                            textLayoutResult = measured,
                                            topLeft = Offset(lx, 1.5.dp.toPx()),
                                            alpha = labelAlpha * (if (marker.isAboveHorizon) 0.95f else 0.55f),
                                        )
                                        lastLabelRightX = lx + measured.size.width
                                    }
                                }
                            }
                        }
                    } else {
                        // Trajectory mode: plot above-horizon contact dots & compact labels on the arc
                        val contactLabelStyle = labelStyle.copy(
                            fontSize = 8.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = peakColor,
                        )
                        val placedCenters = mutableListOf<Offset>()
                        for (marker in markers) {
                            if (!marker.isAboveHorizon) continue
                            val az = marker.azimuthDeg.toFloat()
                            val shiftedAz = if (staticData.shiftTrajectory) (az + 180f) % 360f else ((az % 360f) + 360f) % 360f
                            val alt = marker.altitudeDeg.toFloat()
                            val drawAlt = if (staticData.shouldTransform) transformApparentElevation(alt) else alt
                            val mx = mapX(shiftedAz)
                            val my = mapY(drawAlt)
                            val dotR = if (marker.isPeak) 3.6.dp.toPx() else 2.3.dp.toPx()
                            drawCircle(
                                color = if (marker.isPeak) peakColor else accentColor,
                                radius = dotR,
                                center = Offset(mx, my),
                            )
                            if (marker.isPeak) {
                                drawCircle(
                                    color = colorScheme.surface,
                                    radius = dotR + 1.1.dp.toPx(),
                                    center = Offset(mx, my),
                                    style = Stroke(width = 1.dp.toPx()),
                                )
                            }
                            if (labelAlpha > 0.1f && (marker.isPeak || marker.label == "C1" || marker.label == "C4" || marker.label == "U1" || marker.label == "U4")) {
                                val tooClose = placedCenters.any { abs(it.x - mx) < 20.dp.toPx() && abs(it.y - my) < 12.dp.toPx() }
                                if (!tooClose) {
                                    val measured = textMeasurer.measure(marker.label, contactLabelStyle)
                                    val lx = (mx - measured.size.width / 2f)
                                        .coerceIn(2.dp.toPx(), (params.width - measured.size.width - 2.dp.toPx()).coerceAtLeast(2.dp.toPx()))
                                    val ly = (my - measured.size.height - 4.dp.toPx()).coerceAtLeast(1.dp.toPx())
                                    drawText(
                                        textLayoutResult = measured,
                                        topLeft = Offset(lx, ly),
                                        alpha = labelAlpha * 0.95f,
                                    )
                                    placedCenters.add(Offset(mx, my))
                                }
                            }
                        }
                    }
                }

                if (labelAlpha > 0.005f) {
                    if (preparedYLabels != null) {
                        drawPreparedYLabels(preparedYLabels, params.width, alpha = labelAlpha)
                    }
                    if (preparedXLabels != null) {
                        drawPreparedXLabels(preparedXLabels, params.height, alpha = labelAlpha)
                    }
                }

                val currentLiveEclipse = liveEclipseState.value
                val currentMoonPhase = moonPhaseState.value
                val eclipsePrimaryDrawer: DrawScope.(Float, Boolean) -> Unit = when {
                    currentLiveEclipse is InstantEclipseState.Solar && primaryIconChartType is Charts.Sun -> {
                        { iconSize, isBelow ->
                            drawEclipsedSunDisc(
                                center = Offset(iconSize / 2f, iconSize / 2f),
                                radiusPx = iconSize * (10f / 24f),
                                solarState = currentLiveEclipse,
                                sunColor = colors.sun,
                                isDimmed = isBelow,
                                drawCorona = !isBelow,
                            )
                        }
                    }

                    currentLiveEclipse is InstantEclipseState.Lunar && primaryIconChartType is Charts.Moon -> {
                        { iconSize, isBelow ->
                            drawEclipsedMoonDisc(
                                center = Offset(iconSize / 2f, iconSize / 2f),
                                radiusPx = iconSize * (10f / 24f),
                                lunarState = currentLiveEclipse,
                                isDimmed = isBelow,
                                drawBloodGlow = !isBelow,
                                moonPhase = currentMoonPhase,
                                applyRealLifeTilt = true,
                            )
                        }
                    }

                    else -> drawChartIconState.value
                }

                val eclipseSecondaryDrawer: DrawScope.(Float, Boolean) -> Unit = when {
                    currentLiveEclipse is InstantEclipseState.Lunar && secondaryIconChartType is Charts.Moon -> {
                        { iconSize, isBelow ->
                            drawEclipsedMoonDisc(
                                center = Offset(iconSize / 2f, iconSize / 2f),
                                radiusPx = iconSize * (10f / 24f),
                                lunarState = currentLiveEclipse,
                                isDimmed = isBelow,
                                drawBloodGlow = !isBelow,
                                moonPhase = currentMoonPhase,
                                applyRealLifeTilt = true,
                            )
                        }
                    }

                    else -> drawSecondaryIconState.value
                }

                // 5. Secondary drop line & icon (behind primary)
                if (hasSecondary) {
                    drawVerticalDropLine(colors, secondaryXPx, secondaryYPx, zeroYPixel)
                    paintIcon(
                        currentXPx = secondaryXPx,
                        currentY = rawSecondaryY,
                        currentYPx = secondaryYPx,
                        zeroYPixel = zeroYPixel,
                        chartType = secondaryIconChartType,
                        drawChartIcon = eclipseSecondaryDrawer,
                        iconScale = iconScale,
                        coordinates = coordinates,
                    )
                }

                // 6. Primary drop line & icon (on top)
                drawVerticalDropLine(colors, currentXPx, currentYPx, zeroYPixel)
                paintIcon(
                    currentXPx = currentXPx,
                    currentY = rawCurrentY,
                    currentYPx = currentYPx,
                    zeroYPixel = zeroYPixel,
                    chartType = primaryIconChartType,
                    drawChartIcon = eclipsePrimaryDrawer,
                    iconScale = iconScale,
                    coordinates = coordinates,
                )

                // 7. Horizon line drawn last at constant full thickness so rising/setting icons
                // never thin or clip the horizon stroke during transition.
                drawHorizonLine(colorScheme, params, zeroYPixel)
            }
        }
    }

    Spacer(modifier = modifier.then(drawModifier))
}

/**
 * Series descriptor for the unified multi-body [DailyChart] (used by Space's 5 Planets + Milky Way
 * chart and extensible to any multi-body celestial overlay).
 */
data class DailyBodySeries(
    val id: String,
    val xValues: FloatArray,
    val yValues: FloatArray,
    val currentAzimuth: Float,
    val currentAltitude: Float,
    val horizonAltDeg: Float,
    val strokeColor: Color,
    val iconScale: Float = 0.88f,
    val drawIcon: DrawScope.(iconSize: Float, isBelow: Boolean) -> Unit,
)

/**
 * Coordinate-mapping context passed to optional background underlay renderers (such as the
 * rotating Milky Way band) inside the unified [DailyChart].
 */
class DailyChartUnderlayScope(
    val zeroYPixel: Float,
    val isTrajectory: Boolean,
    val currentHour: Float,
    val shiftAz: (Float) -> Float,
    val mapX: (Float) -> Float,
    val mapYDeg: (Float) -> Float,
)

/**
 * Unified multi-body daily chart sharing the exact geometry, apparent-elevation (`sin`/`lin`)
 * transform, South/North trajectory centering, horizon line, and cached axis labels of [DailyChart].
 */
@Composable
fun DailyChart(
    series: List<DailyBodySeries>,
    chartType: Charts,
    currentHour: Float,
    coordinates: Coordinates?,
    modifier: Modifier = Modifier,
    isApparentElevation: Boolean = IS_APPARENT_ELEVATION_DEFAULT,
    liveHour: Float = currentHour,
    backgroundUnderlay: (DrawScope.(DailyChartUnderlayScope) -> Unit)? = null,
) {
    val colors = LocalCustomColors.current
    val colorScheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val textMeasurer = rememberTextMeasurer(cacheSize = 32)
    val baseLabelStyle = MaterialTheme.typography.labelSmall
    val labelStyle = remember(colors.chartLabel, baseLabelStyle) {
        baseLabelStyle.copy(
            fontFamily = GoogleSansFlexRounded,
            color = colors.chartLabel,
            fontSize = (9.5).sp,
            fontFeatureSettings = "tnum",
        )
    }

    val trajectoryCenterMode = LocalTrajectoryCenterMode.current
    val is24Hour = LocalIs24HourFormat.current

    val isTrajectory = chartType.javaClass.simpleName.contains("Trajectory")
    val shouldTransform = isApparentElevation
    val shiftTrajectory = remember(isTrajectory, coordinates?.latitude, trajectoryCenterMode) {
        if (isTrajectory) {
            val autoShiftNorth = (coordinates?.latitude ?: 0.0) < 0.0
            trajectoryCenterMode.shouldShiftToNorth(autoShiftNorth)
        } else {
            false
        }
    }

    val preparedSeries = remember(series, isTrajectory, shouldTransform, shiftTrajectory) {
        series.map { item ->
            val drawY = if (shouldTransform) transformApparentElevation(item.yValues) else item.yValues
            val drawX = if (isTrajectory) {
                FloatArray(item.xValues.size) { i ->
                    if (shiftTrajectory) (item.xValues[i] + 180f) % 360f else ((item.xValues[i] % 360f) + 360f) % 360f
                }
            } else {
                item.xValues
            }
            Triple(item, drawX, drawY)
        }
    }

    val currentHourState = rememberUpdatedState(currentHour)
    val liveHourState = rememberUpdatedState(liveHour)
    val seriesState = rememberUpdatedState(series)
    val backgroundUnderlayState = rememberUpdatedState(backgroundUnderlay)

    val drawModifier = remember(
        preparedSeries,
        chartType,
        isTrajectory,
        shouldTransform,
        shiftTrajectory,
        coordinates,
        colors,
        colorScheme,
        labelStyle,
        textMeasurer,
        context,
        is24Hour,
    ) {
        Modifier.drawWithCache {
            val topPaddingPx = 16.dp.toPx()
            val bottomPaddingPx = 16.dp.toPx()
            val refX = preparedSeries.firstOrNull()?.second ?: floatArrayOf(0f, if (isTrajectory) 360f else 24f)
            val refY = preparedSeries.firstOrNull()?.third ?: floatArrayOf(0f, 0f)

            val params = ChartData(
                xValues = refX,
                yValues = refY,
                minX = if (isTrajectory) 0f else 0f,
                maxX = if (isTrajectory) 360f else 24f,
                minY = -90f,
                maxY = 90f,
                width = size.width,
                height = size.height,
                verticalPaddingPx = topPaddingPx,
                topPaddingPx = topPaddingPx,
                bottomPaddingPx = bottomPaddingPx,
            )

            fun mapX(x: Float) = getMapX(x, params)
            fun mapY(y: Float) = getMapY(y, params, chartType)
            fun mapYDeg(deg: Float): Float {
                val projected = if (shouldTransform && !deg.isNaN()) transformApparentElevation(deg) else deg
                return mapY(projected)
            }
            fun shiftAz(az: Float): Float =
                if (shiftTrajectory) ((az + 180f) % 360f + 360f) % 360f else ((az % 360f) + 360f) % 360f

            val zeroYPixel = getZeroYPixel(chartType, ::mapY, coordinates, shouldTransform)

            val curvePaths = preparedSeries.map { (_, drawX, drawY) ->
                if (drawX.isEmpty() || drawY.isEmpty()) {
                    Path()
                } else if (isTrajectory) {
                    buildDynamicPath(0, drawX.lastIndex, false, drawX, drawY, zeroYPixel, ::mapX, ::mapY)
                } else {
                    buildNaNAwarePaths(drawX, drawY, zeroYPixel, ::mapX, ::mapY).first
                }
            }

            val preparedYLabels = prepareYLabels(
                chartType = chartType,
                materialTheme = colorScheme,
                params = params,
                mapY = ::mapY,
                textMeasurer = textMeasurer,
                labelStyle = labelStyle,
                isApparentElevation = shouldTransform,
            )
            val preparedXLabels = prepareXLabels(
                chartType = chartType,
                materialTheme = colorScheme,
                params = params,
                mapX = ::mapX,
                textMeasurer = textMeasurer,
                labelStyle = labelStyle,
                context = context,
                isShiftTrajectory = isTrajectory && shiftTrajectory,
                is24HourOverride = is24Hour,
            )

            val underlayScopeFactory: (Float) -> DailyChartUnderlayScope = { hr ->
                DailyChartUnderlayScope(
                    zeroYPixel = zeroYPixel,
                    isTrajectory = isTrajectory,
                    currentHour = hr,
                    shiftAz = ::shiftAz,
                    mapX = ::mapX,
                    mapYDeg = ::mapYDeg,
                )
            }

            onDrawBehind {
                val hour = currentHourState.value
                val liveHr = liveHourState.value
                val liveSeries = seriesState.value

                // 1. Standard day / night background split
                drawDayNightBackground(
                    colorScheme = colorScheme,
                    params = params,
                    zeroYPixel = zeroYPixel,
                )

                // 2. Optional realistic background underlay (e.g. rotating Milky Way band)
                backgroundUnderlayState.value?.invoke(this, underlayScopeFactory(hour))

                // 3. Curves for all bodies (muted full path + colored elapsed highlight)
                val curveStrokeBase = 1.4.dp.toPx()
                val curveStrokeElapsed = 1.9.dp.toPx()
                val currentTimePx = mapX(hour)

                for (idx in preparedSeries.indices) {
                    val (item, drawX, drawY) = preparedSeries[idx]
                    val path = curvePaths[idx]
                    drawPath(
                        path = path,
                        color = item.strokeColor.copy(alpha = 0.40f),
                        style = Stroke(width = curveStrokeBase),
                    )
                    if (isTrajectory) {
                        if (drawX.size >= 2) {
                            val bestIdx = ((liveHr / 24f) * drawX.lastIndex).toInt().coerceIn(0, drawX.lastIndex)
                            val elapsedPath = buildDynamicPath(0, bestIdx, false, drawX, drawY, zeroYPixel, ::mapX, ::mapY)
                            drawPath(
                                path = elapsedPath,
                                color = item.strokeColor.copy(alpha = 0.90f),
                                style = Stroke(width = curveStrokeElapsed),
                            )
                        }
                    } else {
                        clipRect(right = currentTimePx) {
                            drawPath(
                                path = path,
                                color = item.strokeColor.copy(alpha = 0.90f),
                                style = Stroke(width = curveStrokeElapsed),
                            )
                        }
                    }
                }

                // 4. Horizon line & pre-measured axis labels
                drawHorizonLine(colorScheme, params, zeroYPixel)
                drawPreparedYLabels(preparedYLabels, params.width, alpha = 1f)
                drawPreparedXLabels(preparedXLabels, params.height, alpha = 1f)

                // 5. Vertical time marker in Elevation mode
                if (!isTrajectory) {
                    drawLine(
                        color = colors.dropLine.copy(alpha = 0.45f),
                        start = Offset(currentTimePx, 0f),
                        end = Offset(currentTimePx, params.height),
                        strokeWidth = 1.dp.toPx(),
                    )
                }

                // 6. Planet icons sorted so above-horizon bodies render cleanly on top
                val drawOrder = liveSeries.indices.sortedBy { i ->
                    val s = liveSeries[i]
                    if (s.currentAltitude >= s.horizonAltDeg) 1 else 0
                }
                for (idx in drawOrder) {
                    val s = liveSeries[idx]
                    val px = if (isTrajectory) mapX(shiftAz(s.currentAzimuth)) else currentTimePx
                    val py = mapYDeg(s.currentAltitude)
                    val isUp = s.currentAltitude >= s.horizonAltDeg
                    if (isTrajectory && isUp) {
                        drawLine(
                            color = s.strokeColor.copy(alpha = 0.35f),
                            start = Offset(px, py),
                            end = Offset(px, zeroYPixel),
                            strokeWidth = 0.9.dp.toPx(),
                        )
                    }
                    val iconSizePx = ((if (isUp) 22f else 12.5f) * s.iconScale).dp.toPx()
                    if (isUp) {
                        clipRect(bottom = zeroYPixel - 1.5f) {
                            translate(
                                left = px - iconSizePx / 2f,
                                top = py - iconSizePx / 2f,
                            ) {
                                s.drawIcon(this, iconSizePx, false)
                            }
                        }
                    } else {
                        translate(
                            left = px - iconSizePx / 2f,
                            top = py - iconSizePx / 2f,
                        ) {
                            s.drawIcon(this, iconSizePx, true)
                        }
                    }
                }
            }
        }
    }

    Spacer(modifier = modifier.then(drawModifier))
}

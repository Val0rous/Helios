package com.ephemeris.helios.ui.composables.maps

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ephemeris.helios.R
import com.ephemeris.helios.ui.composables.LocalBottomDockHeight
import com.ephemeris.helios.ui.composables.cards.ChartArrays
import com.ephemeris.helios.ui.composables.charts.MoonPhaseAppearance
import com.ephemeris.helios.ui.composables.charts.rememberChartIconDrawer
import com.ephemeris.helios.ui.theme.ColorSchemeVariant
import com.ephemeris.helios.ui.theme.LocalCustomColors
import com.ephemeris.helios.ui.theme.MaterialColors
import com.ephemeris.helios.ui.theme.rememberSeedColorScheme
import com.ephemeris.helios.utils.Charts
import com.ephemeris.helios.utils.LocalIs24HourFormat
import com.ephemeris.helios.utils.calc.LunarEphemeris
import com.ephemeris.helios.utils.calc.SolarEphemeris
import com.ephemeris.helios.utils.formatHour
import com.ephemeris.helios.utils.location.Coordinates
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// Colors matching FullscreenAzimuthMap so Maps & 3D Compass share one visual language
private val COMPASS_SUNRISE_LIGHT = Color(0xFFE5B300)
private val COMPASS_SUNSET_LIGHT = Color(0xFFC97B00)
private val COMPASS_SUNRISE_DARK = Color(0xFFFFE04D)
private val COMPASS_SUNSET_DARK = Color(0xFFFFA726)
private val COMPASS_MOONRISE_LIGHT = Color(0xFF6B7C91)
private val COMPASS_MOONSET_LIGHT = Color(0xFF475567)
private val COMPASS_MOONRISE_DARK = Color(0xFFC4D1E0)
private val COMPASS_MOONSET_DARK = Color(0xFF8394AA)
private val COMPASS_SUN_TICK_FILL = Color(0xFFFFEB85)
private val COMPASS_MOON_TICK_FILL = Color(0xFFD6E0EC)
private val COMPASS_TICK_OUTLINE = Color.Black.copy(alpha = 0.82f)
private val COMPASS_DIRECTIONS_16: List<Pair<Double, String>> = listOf(
    0.0 to "N", 22.5 to "NNE", 45.0 to "NE", 67.5 to "ENE",
    90.0 to "E", 112.5 to "ESE", 135.0 to "SE", 157.5 to "SSE",
    180.0 to "S", 202.5 to "SSW", 225.0 to "SW", 247.5 to "WSW",
    270.0 to "W", 292.5 to "WNW", 315.0 to "NW", 337.5 to "NNW",
)

internal data class Compass3DHourlyMark(
    val hour: Int,
    val point: Vec3,
)

internal data class Compass3DTrajectory(
    val aboveSegments: List<List<Vec3>>,
    val belowSegments: List<List<Vec3>>,
    val hourlyMarks: List<Compass3DHourlyMark>,
    val daylightPerimeterAzimuths: List<Double>,
)

private data class Compass3DDirectionLabel(
    val azimuthDeg: Double,
    val color: Color,
    val layout: TextLayoutResult,
)

internal fun precompute3DTrajectory(
    elevations: FloatArray?,
    azimuths: FloatArray?,
    horizonAlt: Float,
    includeDaylightPerimeter: Boolean,
    sunriseAzimuth: Double? = null,
    sunsetAzimuth: Double? = null,
    solarNoonAzimuth: Double? = null,
): Compass3DTrajectory? {
    if (elevations == null || azimuths == null || elevations.isEmpty()) return null

    val aboveSegments = mutableListOf<List<Vec3>>()
    val belowSegments = mutableListOf<List<Vec3>>()
    val hourlyMarks = mutableListOf<Compass3DHourlyMark>()
    var currentSegment = mutableListOf<Vec3>()
    var wasAbove = elevations[0] >= horizonAlt
    var maxEl = -90f
    var minEl = 90f

    val lastIndex = min(elevations.lastIndex, azimuths.lastIndex)
    for (i in 0..lastIndex) {
        val el = elevations[i]
        if (el > maxEl) maxEl = el
        if (el < minEl) minEl = el

        val isAbove = el >= horizonAlt
        val isHour = i % 60 == 0
        val isTransition = isAbove != wasAbove
        if (!isTransition && !isHour && i != 0 && i != lastIndex && i % 3 != 0) {
            continue
        }

        val pt = Compass3DMath.skyToEnu(azimuths[i].toDouble(), el.toDouble(), radius = 1f)
        if (!isTransition) {
            currentSegment.add(pt)
        } else {
            currentSegment.add(pt)
            if (wasAbove) {
                aboveSegments.add(currentSegment)
            } else {
                belowSegments.add(currentSegment)
            }
            currentSegment = mutableListOf(pt)
            wasAbove = isAbove
        }

        if (isHour && isAbove) {
            hourlyMarks.add(Compass3DHourlyMark(hour = i / 60, point = pt))
        }
    }

    if (currentSegment.isNotEmpty()) {
        if (wasAbove) {
            aboveSegments.add(currentSegment)
        } else {
            belowSegments.add(currentSegment)
        }
    }

    val perimeterAzimuths = mutableListOf<Double>()
    if (includeDaylightPerimeter) {
        if (minEl >= horizonAlt) {
            for (deg in 0..360 step 3) {
                perimeterAzimuths.add(deg.toDouble())
            }
        } else if (maxEl >= horizonAlt && sunriseAzimuth != null && sunsetAzimuth != null && solarNoonAzimuth != null) {
            val start = Compass3DMath.normalizeDegrees(sunriseAzimuth)
            val end = Compass3DMath.normalizeDegrees(sunsetAzimuth)
            val noon = Compass3DMath.normalizeDegrees(solarNoonAzimuth)
            val isClockwise = noon in 90.0..270.0
            val step = if (isClockwise) 3.0 else -3.0

            var currentAz = start
            var safety = 0
            while (safety < 150) {
                perimeterAzimuths.add(currentAz)
                val remaining = if (isClockwise) {
                    Compass3DMath.normalizeDegrees(end - currentAz)
                } else {
                    Compass3DMath.normalizeDegrees(currentAz - end)
                }
                if (remaining <= abs(step)) break
                currentAz = Compass3DMath.normalizeDegrees(currentAz + step)
                safety++
            }
            perimeterAzimuths.add(end)
        }
    }

    return Compass3DTrajectory(
        aboveSegments = aboveSegments,
        belowSegments = belowSegments,
        hourlyMarks = hourlyMarks,
        daylightPerimeterAzimuths = perimeterAzimuths,
    )
}

@Composable
internal fun FullscreenCompass3D(
    location: Coordinates,
    currentSolarPosition: SolarEphemeris.SolarPosition,
    currentLunarPosition: LunarEphemeris.LunarPosition,
    solarEvents: SolarEphemeris.DailyEvents,
    lunarEvents: LunarEphemeris.LunarDailyEvents,
    sunChartArrays: ChartArrays?,
    moonChartArrays: ChartArrays?,
    moonPhase: MoonPhaseAppearance,
    sensorState: CompassSensorState,
    useTrueNorth: Boolean,
    onToggleTrueNorth: (Boolean) -> Unit,
    showCalibrationSheet: Boolean,
    onDismissCalibrationSheet: () -> Unit,
    modifier: Modifier = Modifier,
    topContentPadding: Dp = 0.dp,
) {
    val context = LocalContext.current
    val locale = LocalLocale.current.platformLocale
    val isDarkTheme = isSystemInDarkTheme()
    val isLightMode = !isDarkTheme
    val colors = LocalCustomColors.current
    val primary = MaterialTheme.colorScheme.primary
    val surfaceContainer = MaterialTheme.colorScheme.surfaceContainer
    val surfaceContainerLow = MaterialTheme.colorScheme.surfaceContainerLow
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant
    val is24Hour = LocalIs24HourFormat.current
    val bottomDockHeight = LocalBottomDockHeight.current

    // Manual orbit override: dragging lets users inspect the 3D dome freely; double-tap or "Live" snaps back
    var isManualOrbit by remember { mutableStateOf(false) }
    var manualYawDeg by remember { mutableFloatStateOf(0f) }
    var manualPitchDeg by remember { mutableFloatStateOf(Compass3DMath.DEFAULT_ORBIT_PITCH_DEG) }

    val sensorHeadingDeg = if (useTrueNorth) sensorState.trueAzimuthDeg else sensorState.magneticAzimuthDeg
    val activeYawDeg = if (isManualOrbit || !sensorState.hasSensor) manualYawDeg else sensorHeadingDeg
    val activePitchDeg = if (isManualOrbit || !sensorState.hasSensor) {
        manualPitchDeg
    } else {
        sensorState.cameraPitchDeg
    }
    val latestActiveYawDeg by rememberUpdatedState(activeYawDeg)
    val latestActivePitchDeg by rememberUpdatedState(activePitchDeg)

    val sunTrajectory = remember(
        sunChartArrays,
        location.sunApparentHorizonAlt,
        solarEvents.sunriseAzimuth,
        solarEvents.sunsetAzimuth,
        solarEvents.solarNoonAzimuth,
    ) {
        precompute3DTrajectory(
            elevations = sunChartArrays?.yDataSets?.get(Charts.Sun.Daily.Elevation),
            azimuths = sunChartArrays?.xDataSets?.get(Charts.Sun.Daily.Trajectory),
            horizonAlt = location.sunApparentHorizonAlt.toFloat(),
            includeDaylightPerimeter = true,
            sunriseAzimuth = solarEvents.sunriseAzimuth,
            sunsetAzimuth = solarEvents.sunsetAzimuth,
            solarNoonAzimuth = solarEvents.solarNoonAzimuth,
        )
    }

    val moonTrajectory = remember(moonChartArrays, location.moonApparentHorizonAlt) {
        precompute3DTrajectory(
            elevations = moonChartArrays?.yDataSets?.get(Charts.Moon.Daily.Elevation),
            azimuths = moonChartArrays?.xDataSets?.get(Charts.Moon.Daily.Trajectory),
            horizonAlt = location.moonApparentHorizonAlt.toFloat(),
            includeDaylightPerimeter = false,
        )
    }

    // Matching FullscreenAzimuthMap's compass label & tick color harmonization
    val tickScheme = rememberSeedColorScheme(
        seedColor = MaterialColors.Gray50,
        isDark = isDarkTheme,
        variant = ColorSchemeVariant.NEUTRAL,
        harmonizeWith = primary,
    )
    val neutralTickColor = if (isDarkTheme) tickScheme.onSurface else tickScheme.surfaceBright
    val textMeasurer = rememberTextMeasurer()
    val baseLabelStyle = MaterialTheme.typography.labelSmall

    val directionLabels = remember(textMeasurer, baseLabelStyle, neutralTickColor) {
        COMPASS_DIRECTIONS_16.map { (azimuth, label) ->
            val labelColor = when (label.length) {
                1 -> MaterialColors.Red400
                2 -> MaterialColors.LightBlueA100
                else -> neutralTickColor
            }
            val style = baseLabelStyle.copy(
                color = labelColor,
                fontSize = if (label.length == 1) 12.sp else if (label.length == 2) 10.5.sp else 9.5.sp,
                fontWeight = if (label.length <= 2) FontWeight.Bold else FontWeight.SemiBold,
            )
            Compass3DDirectionLabel(
                azimuthDeg = azimuth,
                color = labelColor,
                layout = textMeasurer.measure(label, style),
            )
        }
    }

    val hourlyLayouts = remember(textMeasurer, baseLabelStyle, is24Hour, context) {
        val style = baseLabelStyle.copy(
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
        )
        (0..24).associateWith { hour ->
            textMeasurer.measure(
                text = formatHour(
                    hour = hour,
                    isShortFormat = true,
                    context = context,
                    is24HourOverride = is24Hour,
                ),
                style = style,
            )
        }
    }

    val altLabelStyle = remember(baseLabelStyle, isDarkTheme) {
        baseLabelStyle.copy(
            fontSize = 9.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (isDarkTheme) Color.White.copy(alpha = 0.72f) else Color(0xFF263238).copy(alpha = 0.78f),
        )
    }
    val altitudeLabelLayouts = remember(textMeasurer, altLabelStyle) {
        listOf(15.0, 30.0, 45.0, 60.0, 75.0).associateWith { altDeg ->
            textMeasurer.measure("${altDeg.toInt()}°", altLabelStyle)
        }
    }
    val zenithLayout = remember(textMeasurer, altLabelStyle) {
        textMeasurer.measure("90°", altLabelStyle.copy(fontWeight = FontWeight.Bold))
    }

    val sunDrawer = rememberChartIconDrawer(chartType = Charts.Sun.Daily.Elevation)
    val moonDrawer = rememberChartIconDrawer(
        chartType = Charts.Moon.Daily.Elevation,
        moonPhase = moonPhase,
        applyMoonTilt = true,
    )

    val belowOrbitDotEffect = remember { PathEffect.dashPathEffect(floatArrayOf(2.5f, 9f), 0f) }
    val reusablePath = remember { Path() }
    val bandPath = remember { Path() }

    // Subtle sky atmosphere tint reacting to solar altitude while staying native to Helios theme
    val skyTintColor = when {
        currentSolarPosition.altitude >= 6.0 -> colors.dayBackground
        currentSolarPosition.altitude >= -6.0 -> colors.civilTwilight
        currentSolarPosition.altitude >= -12.0 -> colors.nauticalTwilight
        else -> colors.nightBackground
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to skyTintColor.copy(alpha = if (isDarkTheme) 0.28f else 0.32f),
                    0.55f to surfaceContainer,
                    1f to surfaceContainer,
                ),
            )
            .pointerInput(sensorState.hasSensor) {
                detectDragGestures(
                    onDragStart = {
                        if (!isManualOrbit) {
                            manualYawDeg = latestActiveYawDeg
                            manualPitchDeg = latestActivePitchDeg
                            isManualOrbit = true
                        }
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        manualYawDeg = Compass3DMath.normalizeDegrees(manualYawDeg + dragAmount.x * 0.38f)
                        manualPitchDeg = (manualPitchDeg + dragAmount.y * 0.36f).coerceIn(
                            Compass3DMath.MIN_CAMERA_PITCH_DEG,
                            Compass3DMath.MAX_CAMERA_PITCH_DEG,
                        )
                    },
                )
            }
            .pointerInput(sensorState.hasSensor) {
                detectTapGestures(
                    onDoubleTap = {
                        if (sensorState.hasSensor) {
                            isManualOrbit = false
                        } else {
                            manualYawDeg = 0f
                            manualPitchDeg = Compass3DMath.DEFAULT_ORBIT_PITCH_DEG
                        }
                    },
                )
            },
    ) {
        // --- 60/120 FPS 3D CELESTIAL SKY DOME & COMPASS CANVAS ---
        Canvas(modifier = Modifier.fillMaxSize()) {
            val topPx = topContentPadding.toPx() + 44.dp.toPx()
            val bottomPx = bottomDockHeight.toPx() + 14.dp.toPx()
            val visibleHeight = (size.height - topPx - bottomPx).coerceAtLeast(1f)
            val cx = size.width / 2f
            // Gently frame the dome symmetrically across full +90° (top-down), 0° (horizon), and -90° (from below)
            val tiltShiftFactor = if (activePitchDeg > 0f) {
                sin(Math.toRadians(activePitchDeg.coerceIn(0f, 90f).toDouble() * 2.0)).toFloat() * 0.045f
            } else {
                0f
            }
            val cy = topPx + visibleHeight * (0.50f + tiltShiftFactor)

            val maxRadiusPx = (min(size.width * 0.41f, visibleHeight * 0.43f)).coerceAtLeast(88.dp.toPx())
            val domeRadiusPx = min(maxRadiusPx, 178.dp.toPx())
            val bandInnerNorm = 1.0f
            val bandCenterNorm = 1.072f
            val bandOuterNorm = 1.145f

            val camera = Compass3DMath.DomeCamera(
                yawDeg = activeYawDeg,
                pitchDeg = activePitchDeg,
                centerX = cx,
                centerY = cy,
                domeRadiusPx = domeRadiusPx,
            )

            val centerProj = camera.project(Vec3(0f, 0f, 0f))
            val centerOffset = Offset(centerProj.x, centerProj.y)

            val outlineStroke = Stroke(width = 2.2.dp.toPx(), join = StrokeJoin.Round)
            val tickOutlineExtra = 1.5.dp.toPx()

            fun draw3DPolyline(
                points: List<Vec3>,
                color: Color,
                strokeWidth: Float,
                pathEffect: PathEffect? = null,
                close: Boolean = false,
            ) {
                if (points.size < 2) return
                reusablePath.reset()
                for (i in points.indices) {
                    val p = camera.project(points[i])
                    if (i == 0) reusablePath.moveTo(p.x, p.y) else reusablePath.lineTo(p.x, p.y)
                }
                if (close) reusablePath.close()
                drawPath(
                    path = reusablePath,
                    color = color,
                    style = Stroke(
                        width = strokeWidth,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                        pathEffect = pathEffect,
                    ),
                )
            }

            fun drawHorizonCircle(normRadius: Float, color: Color, strokeWidth: Float) {
                reusablePath.reset()
                val steps = 120
                for (i in 0..steps) {
                    val az = i * (360.0 / steps)
                    val p = camera.projectSky(az, 0.0, normRadius)
                    if (i == 0) reusablePath.moveTo(p.x, p.y) else reusablePath.lineTo(p.x, p.y)
                }
                reusablePath.close()
                drawPath(path = reusablePath, color = color, style = Stroke(width = strokeWidth))
            }

            fun drawAltitudeRing(altitudeDeg: Double, color: Color, strokeWidth: Float) {
                reusablePath.reset()
                val steps = 96
                for (i in 0..steps) {
                    val az = i * (360.0 / steps)
                    val p = camera.projectSky(az, altitudeDeg, 1f)
                    if (i == 0) reusablePath.moveTo(p.x, p.y) else reusablePath.lineTo(p.x, p.y)
                }
                reusablePath.close()
                drawPath(
                    path = reusablePath,
                    color = color,
                    style = Stroke(width = strokeWidth),
                )
            }

            fun drawMeridianArch(azimuthStartDeg: Double, color: Color, strokeWidth: Float) {
                reusablePath.reset()
                val steps = 60
                for (i in 0..steps) {
                    val t = i.toDouble() / steps
                    val alt = if (t <= 0.5) t * 180.0 else (1.0 - t) * 180.0
                    val az = if (t <= 0.5) azimuthStartDeg else (azimuthStartDeg + 180.0) % 360.0
                    val p = camera.projectSky(az, alt, 1f)
                    if (i == 0) reusablePath.moveTo(p.x, p.y) else reusablePath.lineTo(p.x, p.y)
                }
                drawPath(path = reusablePath, color = color, style = Stroke(width = strokeWidth))
            }

            fun drawLowerMeridianArch(azimuthStartDeg: Double, color: Color, strokeWidth: Float) {
                reusablePath.reset()
                val steps = 60
                for (i in 0..steps) {
                    val t = i.toDouble() / steps
                    val alt = if (t <= 0.5) -(t * 180.0) else -((1.0 - t) * 180.0)
                    val az = if (t <= 0.5) azimuthStartDeg else (azimuthStartDeg + 180.0) % 360.0
                    val p = camera.projectSky(az, alt, 1f)
                    if (i == 0) reusablePath.moveTo(p.x, p.y) else reusablePath.lineTo(p.x, p.y)
                }
                drawPath(path = reusablePath, color = color, style = Stroke(width = strokeWidth))
            }

            // Analytical perspective silhouette fill for the lower hemisphere (z <= 0) so below-horizon space reads distinctly dimmer
            fun drawLowerDomeTint(color: Color) {
                val yawRad = Math.toRadians(activeYawDeg.toDouble())
                val pitchRad = Math.toRadians(
                    activePitchDeg.coerceIn(Compass3DMath.MIN_CAMERA_PITCH_DEG, Compass3DMath.MAX_CAMERA_PITCH_DEG).toDouble(),
                )
                val sinY = sin(yawRad).toFloat()
                val cosY = cos(yawRad).toFloat()
                val sinP = sin(pitchRad).toFloat()
                val cosP = cos(pitchRad).toFloat()

                val rx = cosY
                val ry = -sinY
                val ux = sinY * sinP
                val uy = cosY * sinP
                val uz = cosP
                val lx = sinY * cosP
                val ly = cosY * cosP
                val lz = -sinP

                val d = Compass3DMath.DEFAULT_CAMERA_DISTANCE
                val cDist = 1f / d
                val rLimb = sqrt(1f - cDist * cDist)

                fun limbPoint(theta: Double): Vec3 {
                    val c = cos(theta).toFloat()
                    val s = sin(theta).toFloat()
                    return Vec3(
                        x = -cDist * lx + rLimb * (c * rx + s * ux),
                        y = -cDist * ly + rLimb * (c * ry + s * uy),
                        z = -cDist * lz + rLimb * (s * uz),
                    )
                }

                reusablePath.reset()
                val sinThreshold = if (cosP < 1e-4f) {
                    if (sinP > 0f) -2f else 2f
                } else {
                    -sinP / (d * rLimb * cosP)
                }

                when {
                    sinThreshold <= -1f -> return // Completely hidden behind horizon ground disk at pure top-down
                    sinThreshold >= 1f -> {
                        val steps = 96
                        for (i in 0..steps) {
                            val p = camera.project(limbPoint(i * (2.0 * PI / steps)))
                            if (i == 0) reusablePath.moveTo(p.x, p.y) else reusablePath.lineTo(p.x, p.y)
                        }
                        reusablePath.close()
                    }
                    else -> {
                        val alphaRad = asin(sinThreshold.toDouble())
                        val thetaStart = PI - alphaRad
                        val thetaEnd = 2.0 * PI + alphaRad
                        val limbSteps = 64
                        for (i in 0..limbSteps) {
                            val theta = thetaStart + (thetaEnd - thetaStart) * (i.toDouble() / limbSteps)
                            val p = camera.project(limbPoint(theta))
                            if (i == 0) reusablePath.moveTo(p.x, p.y) else reusablePath.lineTo(p.x, p.y)
                        }

                        val pRight = limbPoint(thetaEnd)
                        val pLeft = limbPoint(thetaStart)
                        val azRight = Compass3DMath.normalizeDegrees(Math.toDegrees(atan2(pRight.x.toDouble(), pRight.y.toDouble())))
                        val azLeft = Compass3DMath.normalizeDegrees(Math.toDegrees(atan2(pLeft.x.toDouble(), pLeft.y.toDouble())))

                        // Always close along the front horizon arc (via yaw+180°):
                        // - Looking from above (pitch >= 0°), this arc is the lower edge of the ground disk,
                        //   so the tint fills only the exposed lower-hemisphere crescent below the horizon.
                        // - Looking from below (pitch < 0°), this arc is the upper edge of the ground disk,
                        //   so the tint spans the entire lower-hemisphere dome smoothly all the way to -90°.
                        val sweepDeg = Compass3DMath.normalizeDegrees(azLeft - azRight)
                        val horizonSteps = 48
                        for (i in 1..horizonSteps) {
                            val az = Compass3DMath.normalizeDegrees(azRight + sweepDeg * (i.toDouble() / horizonSteps))
                            val p = camera.projectSky(az, 0.0, 1f)
                            reusablePath.lineTo(p.x, p.y)
                        }
                        reusablePath.close()
                    }
                }
                drawPath(path = reusablePath, color = color, style = Fill)
            }

            fun drawDepthCuedArc(
                segments: List<List<Vec3>>,
                baseColor: Color,
                baseStrokePx: Float,
                minAlpha: Float,
                maxAlpha: Float,
            ) {
                for (seg in segments) {
                    if (seg.size < 2) continue
                    for (i in 0 until seg.lastIndex) {
                        val p0 = camera.project(seg[i])
                        val p1 = camera.project(seg[i + 1])
                        val avgDepth = (p0.depth + p1.depth) * 0.5f // -1 near, +1 far
                        val depthFactor = ((1f - avgDepth) * 0.5f).coerceIn(0f, 1f)
                        val alpha = minAlpha + (maxAlpha - minAlpha) * depthFactor
                        val width = baseStrokePx * (0.78f + 0.36f * depthFactor)
                        drawLine(
                            color = baseColor.copy(alpha = alpha),
                            start = Offset(p0.x, p0.y),
                            end = Offset(p1.x, p1.y),
                            strokeWidth = width,
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }

            val isSunAbove = currentSolarPosition.altitude >= location.sunApparentHorizonAlt
            val isMoonAbove = currentLunarPosition.altitude >= location.moonApparentHorizonAlt
            val sunHorizonProj = camera.projectSky(currentSolarPosition.azimuth, 0.0, 1f)
            val moonHorizonProj = camera.projectSky(currentLunarPosition.azimuth, 0.0, 1f)
            val sunBodyProj = camera.projectSky(currentSolarPosition.azimuth, currentSolarPosition.altitude, 1f)
            val moonBodyProj = camera.projectSky(currentLunarPosition.azimuth, currentLunarPosition.altitude, 1f)
            val sunriseEnd = solarEvents.sunriseAzimuth?.let { camera.projectSky(it, 0.0, 1f) }
            val sunsetEnd = solarEvents.sunsetAzimuth?.let { camera.projectSky(it, 0.0, 1f) }
            val moonriseEnd = lunarEvents.moonriseAzimuth?.let { camera.projectSky(it, 0.0, 1f) }
            val moonsetEnd = lunarEvents.moonsetAzimuth?.let { camera.projectSky(it, 0.0, 1f) }

            fun drawBelowHorizonHemisphere(inFront: Boolean) {
                // Dim shaded area over the lower hemisphere so below-horizon reads clearly darker than the upper sky dome
                val lowerDomeTint = if (isDarkTheme) {
                    Color.Black.copy(alpha = if (inFront) 0.28f else 0.22f)
                } else {
                    Color(0xFF0F172A).copy(alpha = if (inFront) 0.16f else 0.12f)
                }
                drawLowerDomeTint(lowerDomeTint)

                // Mirrored lower-hemisphere grid dome (-15°/-30°/-45°/-60°/-75°, N/NE/E/SE meridians, Nadir crosshair) — dimmer, no labels
                val baseGrid = if (isDarkTheme) Color.White else Color(0xFF1F2937)
                val dimScale = if (inFront) 0.68f else 0.48f
                val majorGridColor = baseGrid.copy(alpha = 0.095f * dimScale)
                val minorGridColor = baseGrid.copy(alpha = 0.065f * dimScale)
                val cardinalMeridianColor = baseGrid.copy(alpha = 0.09f * dimScale)
                val intercardinalMeridianColor = baseGrid.copy(alpha = 0.06f * dimScale)

                for (altDeg in listOf(-15.0, -30.0, -45.0, -60.0, -75.0)) {
                    val isMajor = altDeg == -30.0 || altDeg == -60.0
                    drawAltitudeRing(
                        altitudeDeg = altDeg,
                        color = if (isMajor) majorGridColor else minorGridColor,
                        strokeWidth = if (isMajor) 0.85.dp.toPx() else 0.7.dp.toPx(),
                    )
                }
                drawLowerMeridianArch(0.0, cardinalMeridianColor, 0.85.dp.toPx())
                drawLowerMeridianArch(90.0, cardinalMeridianColor, 0.85.dp.toPx())
                drawLowerMeridianArch(45.0, intercardinalMeridianColor, 0.7.dp.toPx())
                drawLowerMeridianArch(135.0, intercardinalMeridianColor, 0.7.dp.toPx())

                val pNadir = camera.project(Vec3(0f, 0f, -1f))
                val nCrossPx = 3.5.dp.toPx()
                drawLine(baseGrid.copy(alpha = 0.25f * dimScale), Offset(pNadir.x - nCrossPx, pNadir.y), Offset(pNadir.x + nCrossPx, pNadir.y), 1.dp.toPx())
                drawLine(baseGrid.copy(alpha = 0.25f * dimScale), Offset(pNadir.x, pNadir.y - nCrossPx), Offset(pNadir.x, pNadir.y + nCrossPx), 1.dp.toPx())

                // Dotted Sun & Moon below-horizon orbits (always dimmed, even when viewing from below)
                val belowStrokePx = 2.0.dp.toPx()
                val belowAlpha = 0.48f
                moonTrajectory?.belowSegments?.forEach { seg ->
                    draw3DPolyline(seg, colors.moonPath.copy(alpha = belowAlpha), belowStrokePx, belowOrbitDotEffect)
                }
                sunTrajectory?.belowSegments?.forEach { seg ->
                    draw3DPolyline(seg, colors.sunPath.copy(alpha = belowAlpha), belowStrokePx, belowOrbitDotEffect)
                }
            }

            fun drawHorizonPlane() {
                // Fade out the flat compass ring labels near edge-on 0° horizon view so they don't collapse on top of each other
                val absPitch = abs(activePitchDeg)
                val directionRingAlpha = ((absPitch - 1.5f) / 6f).coerceIn(0f, 1f)

                // Translucent Horizon Ground Disk (clearly separates upper sky dome from lower night sphere)
                reusablePath.reset()
                for (i in 0..120) {
                    val p = camera.projectSky(i * 3.0, 0.0, bandInnerNorm)
                    if (i == 0) reusablePath.moveTo(p.x, p.y) else reusablePath.lineTo(p.x, p.y)
                }
                reusablePath.close()
                val groundDiskColor = if (isDarkTheme) {
                    Color(0xFF14181F).copy(alpha = 0.54f)
                } else {
                    Color(0xFFECEFF4).copy(alpha = 0.64f)
                }
                drawPath(path = reusablePath, color = groundDiskColor, style = Fill)

                // Translucent Dark 3D Compass Band (exact FullscreenAzimuthMap look)
                if (directionRingAlpha > 0.02f) {
                    bandPath.reset()
                    val ringSteps = 120
                    for (i in 0..ringSteps) {
                        val p = camera.projectSky(i * (360.0 / ringSteps), 0.0, bandOuterNorm)
                        if (i == 0) bandPath.moveTo(p.x, p.y) else bandPath.lineTo(p.x, p.y)
                    }
                    bandPath.close()
                    for (i in ringSteps downTo 0) {
                        val p = camera.projectSky(i * (360.0 / ringSteps), 0.0, bandInnerNorm)
                        if (i == ringSteps) bandPath.moveTo(p.x, p.y) else bandPath.lineTo(p.x, p.y)
                    }
                    bandPath.close()
                    val bandColor = Color(0xFF181C22).copy(alpha = (if (isLightMode) 0.68f else 0.74f) * directionRingAlpha)
                    drawPath(path = bandPath, color = bandColor, style = Fill)
                }

                // Crisp solid horizon circles
                val innerRingColor = if (isLightMode) Color.Black.copy(alpha = 0.56f) else Color.White.copy(alpha = 0.44f)
                val outerRingColor = (if (isLightMode) Color.Black.copy(alpha = 0.36f) else Color.White.copy(alpha = 0.26f))
                    .copy(alpha = (if (isLightMode) 0.36f else 0.26f) * directionRingAlpha)
                drawHorizonCircle(bandInnerNorm, innerRingColor, 1.5.dp.toPx())
                if (directionRingAlpha > 0.02f) {
                    drawHorizonCircle(bandOuterNorm, outerRingColor, 1.dp.toPx())
                }

                // 32 Radial Compass Degree Ticks inside the Horizon Ring
                if (directionRingAlpha > 0.05f) {
                    for (step in 0 until 32) {
                        val azDeg = step * 11.25
                        val isCardinal = step % 8 == 0
                        val isIntercardinal = !isCardinal && step % 4 == 0
                        val isSecondary16 = !isCardinal && !isIntercardinal && step % 2 == 0

                        val tickFrac = when {
                            isCardinal -> 0.068f
                            isIntercardinal -> 0.052f
                            isSecondary16 -> 0.038f
                            else -> 0.024f
                        }
                        val tickStrokePx = when {
                            isCardinal -> 2.dp.toPx()
                            isIntercardinal -> 1.6.dp.toPx()
                            isSecondary16 -> 1.3.dp.toPx()
                            else -> 1.dp.toPx()
                        }
                        val tickColor = when {
                            isCardinal -> MaterialColors.Red400
                            isIntercardinal -> MaterialColors.LightBlueA100
                            isSecondary16 -> neutralTickColor
                            else -> neutralTickColor.copy(alpha = 0.85f)
                        }

                        val pOuter = camera.projectSky(azDeg, 0.0, bandInnerNorm)
                        val pInner = camera.projectSky(azDeg, 0.0, bandInnerNorm - tickFrac)
                        drawLine(
                            color = COMPASS_TICK_OUTLINE.copy(alpha = COMPASS_TICK_OUTLINE.alpha * directionRingAlpha),
                            start = Offset(pOuter.x, pOuter.y),
                            end = Offset(pInner.x, pInner.y),
                            strokeWidth = tickStrokePx + tickOutlineExtra,
                            cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = tickColor.copy(alpha = tickColor.alpha * directionRingAlpha),
                            start = Offset(pOuter.x, pOuter.y),
                            end = Offset(pInner.x, pInner.y),
                            strokeWidth = tickStrokePx,
                            cap = StrokeCap.Round,
                        )
                    }
                }

                // Horizon Rise/Set Radial Lines & Daylight Perimeter Arc
                val riseSetStrokePx = 2.dp.toPx()
                val sunriseColor = if (isDarkTheme) COMPASS_SUNRISE_DARK else COMPASS_SUNRISE_LIGHT
                val sunsetColor = if (isDarkTheme) COMPASS_SUNSET_DARK else COMPASS_SUNSET_LIGHT
                val moonriseColor = if (isDarkTheme) COMPASS_MOONRISE_DARK else COMPASS_MOONRISE_LIGHT
                val moonsetColor = if (isDarkTheme) COMPASS_MOONSET_DARK else COMPASS_MOONSET_LIGHT
                sunriseEnd?.let {
                    drawLine(sunriseColor, centerOffset, Offset(it.x, it.y), strokeWidth = riseSetStrokePx, cap = StrokeCap.Round)
                }
                sunsetEnd?.let {
                    drawLine(sunsetColor, centerOffset, Offset(it.x, it.y), strokeWidth = riseSetStrokePx, cap = StrokeCap.Round)
                }
                moonriseEnd?.let {
                    drawLine(moonriseColor, centerOffset, Offset(it.x, it.y), strokeWidth = riseSetStrokePx, cap = StrokeCap.Round)
                }
                moonsetEnd?.let {
                    drawLine(moonsetColor, centerOffset, Offset(it.x, it.y), strokeWidth = riseSetStrokePx, cap = StrokeCap.Round)
                }

                sunTrajectory?.daylightPerimeterAzimuths?.takeIf { it.size >= 2 }?.let { arcAz ->
                    val arcPts = arcAz.map { Compass3DMath.skyToEnu(it, 0.0, 1f) }
                    draw3DPolyline(arcPts, Color.Black.copy(alpha = 0.45f), 4.dp.toPx())
                    draw3DPolyline(arcPts, colors.sunPath, 2.5.dp.toPx())
                }

                // Current Sun & Moon Solid Horizon Azimuth Rays
                if (isSunAbove) {
                    drawLine(
                        Color.Black.copy(alpha = 0.35f),
                        centerOffset,
                        Offset(sunHorizonProj.x, sunHorizonProj.y),
                        strokeWidth = 4.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        colors.sunPath,
                        centerOffset,
                        Offset(sunHorizonProj.x, sunHorizonProj.y),
                        strokeWidth = 2.6.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
                if (isMoonAbove) {
                    drawLine(
                        Color.Black.copy(alpha = 0.35f),
                        centerOffset,
                        Offset(moonHorizonProj.x, moonHorizonProj.y),
                        strokeWidth = 4.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        colors.moonPath,
                        centerOffset,
                        Offset(moonHorizonProj.x, moonHorizonProj.y),
                        strokeWidth = 2.6.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }

                // 16-Point Compass Labels around the 3D Horizon Band (temporarily hidden when edge-on at 0°)
                if (directionRingAlpha > 0.05f) {
                    for (item in directionLabels) {
                        val pt = camera.projectSky(item.azimuthDeg, 0.0, bandCenterNorm)
                        val pPrev = camera.projectSky(item.azimuthDeg - 1.5, 0.0, bandCenterNorm)
                        val pNext = camera.projectSky(item.azimuthDeg + 1.5, 0.0, bandCenterNorm)
                        var angleDeg = (atan2(pNext.y - pPrev.y, pNext.x - pPrev.x) * 180.0 / PI).toFloat()
                        if (angleDeg > 90f) angleDeg -= 180f
                        if (angleDeg < -90f) angleDeg += 180f

                        val topLeft = Offset(
                            x = -item.layout.size.width / 2f,
                            y = -item.layout.size.height / 2f,
                        )
                        withTransform({
                            translate(left = pt.x, top = pt.y)
                            rotate(degrees = angleDeg, pivot = Offset.Zero)
                        }) {
                            drawText(
                                textLayoutResult = item.layout,
                                color = COMPASS_TICK_OUTLINE.copy(alpha = COMPASS_TICK_OUTLINE.alpha * directionRingAlpha),
                                topLeft = topLeft,
                                drawStyle = outlineStroke,
                            )
                            drawText(
                                textLayoutResult = item.layout,
                                color = item.color.copy(alpha = item.color.alpha * directionRingAlpha),
                                topLeft = topLeft,
                                drawStyle = Fill,
                            )
                        }
                    }

                    // Forward Facing Sightline / Lubber Pointer
                    val lubberBase = camera.projectSky(activeYawDeg.toDouble(), 0.0, bandOuterNorm + 0.015f)
                    val lubberTip = camera.projectSky(activeYawDeg.toDouble(), 0.0, bandOuterNorm + 0.085f)
                    val lubberLeft = camera.projectSky(activeYawDeg.toDouble() - 3.2, 0.0, bandOuterNorm + 0.015f)
                    val lubberRight = camera.projectSky(activeYawDeg.toDouble() + 3.2, 0.0, bandOuterNorm + 0.015f)
                    reusablePath.reset()
                    reusablePath.moveTo(lubberTip.x, lubberTip.y)
                    reusablePath.lineTo(lubberLeft.x, lubberLeft.y)
                    reusablePath.lineTo(lubberRight.x, lubberRight.y)
                    reusablePath.close()
                    drawPath(
                        reusablePath,
                        COMPASS_TICK_OUTLINE.copy(alpha = COMPASS_TICK_OUTLINE.alpha * directionRingAlpha),
                        style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round),
                    )
                    drawPath(reusablePath, MaterialColors.Red400.copy(alpha = directionRingAlpha), style = Fill)
                    drawCircle(
                        MaterialColors.Red400.copy(alpha = directionRingAlpha),
                        radius = 2.dp.toPx(),
                        center = Offset(lubberBase.x, lubberBase.y),
                    )
                }

                // Perimeter Rise/Set/Current Dots & Observer Center Dot
                val edgeDotRadius = 3.8.dp.toPx()
                val edgeDotOutline = 5.1.dp.toPx()
                fun drawOutlinedDot(p: ProjectedPoint3D, fillColor: Color) {
                    val c = Offset(p.x, p.y)
                    drawCircle(color = COMPASS_TICK_OUTLINE, radius = edgeDotOutline, center = c)
                    drawCircle(color = fillColor, radius = edgeDotRadius, center = c)
                }

                sunriseEnd?.let { drawOutlinedDot(it, sunriseColor) }
                sunsetEnd?.let { drawOutlinedDot(it, sunsetColor) }
                moonriseEnd?.let { drawOutlinedDot(it, moonriseColor) }
                moonsetEnd?.let { drawOutlinedDot(it, moonsetColor) }
                drawOutlinedDot(sunHorizonProj, colors.sunPath)
                drawOutlinedDot(moonHorizonProj, colors.moonPath)

                val centerDotFill = if (isDarkTheme) Color.White else Color(0xFF212121)
                val centerDotHalo = if (isDarkTheme) Color.Black.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.92f)
                drawCircle(color = centerDotHalo, radius = 5.5.dp.toPx(), center = centerOffset)
                drawCircle(color = centerDotFill, radius = 3.8.dp.toPx(), center = centerOffset)
            }

            fun drawAboveHorizonHemisphere(inFront: Boolean) {
                val alphaScale = if (inFront) 1f else 0.58f

                // Subtle solid 3D Sky Dome Wireframe (15°/30°/45°/60°/75° altitude rings, N-S, NE-SW, E-W, SE-NW meridians, 90° Zenith)
                val baseGrid = if (isDarkTheme) Color.White else Color(0xFF1F2937)
                val majorGridColor = baseGrid.copy(alpha = 0.095f * alphaScale)
                val minorGridColor = baseGrid.copy(alpha = 0.065f * alphaScale)
                val cardinalMeridianColor = baseGrid.copy(alpha = 0.09f * alphaScale)
                val intercardinalMeridianColor = baseGrid.copy(alpha = 0.06f * alphaScale)
                for (altDeg in listOf(15.0, 30.0, 45.0, 60.0, 75.0)) {
                    val isMajor = altDeg == 30.0 || altDeg == 60.0
                    drawAltitudeRing(
                        altitudeDeg = altDeg,
                        color = if (isMajor) majorGridColor else minorGridColor,
                        strokeWidth = if (isMajor) 0.9.dp.toPx() else 0.75.dp.toPx(),
                    )
                }
                drawMeridianArch(0.0, cardinalMeridianColor, 0.9.dp.toPx())
                drawMeridianArch(90.0, cardinalMeridianColor, 0.9.dp.toPx())
                drawMeridianArch(45.0, intercardinalMeridianColor, 0.75.dp.toPx())
                drawMeridianArch(135.0, intercardinalMeridianColor, 0.75.dp.toPx())

                // Altitude guide labels at 15°, 30°, 45°, 60°, 75° along the right dome edge + 90° at Zenith
                val rightAzDeg = Compass3DMath.normalizeDegrees(activeYawDeg + 90f).toDouble()
                for ((altDeg, layout) in altitudeLabelLayouts) {
                    val pt = camera.projectSky(rightAzDeg, altDeg, 1f)
                    drawText(
                        textLayoutResult = layout,
                        alpha = alphaScale,
                        topLeft = Offset(pt.x + 4.dp.toPx(), pt.y - layout.size.height / 2f),
                    )
                }
                val pZenith = camera.project(Vec3(0f, 0f, 1f))
                val zCrossPx = 4.dp.toPx()
                drawLine(baseGrid.copy(alpha = 0.45f * alphaScale), Offset(pZenith.x - zCrossPx, pZenith.y), Offset(pZenith.x + zCrossPx, pZenith.y), 1.2.dp.toPx())
                drawLine(baseGrid.copy(alpha = 0.45f * alphaScale), Offset(pZenith.x, pZenith.y - zCrossPx), Offset(pZenith.x, pZenith.y + zCrossPx), 1.2.dp.toPx())
                drawText(
                    textLayoutResult = zenithLayout,
                    alpha = alphaScale,
                    topLeft = Offset(pZenith.x - zenithLayout.size.width / 2f, pZenith.y - zenithLayout.size.height - 4.dp.toPx()),
                )

                // Above-Horizon Solid 3D Sun & Moon Arcs (depth-cued for crisp 3D depth)
                val aboveStrokePx = 2.6.dp.toPx()
                moonTrajectory?.let {
                    drawDepthCuedArc(it.aboveSegments, colors.moonPath, aboveStrokePx, 0.52f * alphaScale, 0.96f * alphaScale)
                }
                sunTrajectory?.let {
                    drawDepthCuedArc(it.aboveSegments, colors.sunPath, aboveStrokePx, 0.52f * alphaScale, 0.96f * alphaScale)
                }

                // Hourly Time Ticks along Above-Horizon 3D Sun & Moon Arcs (collision-culled for clarity)
                val hourDotRadiusPx = 2.6.dp.toPx()
                val hourDotOutlineRadiusPx = 3.7.dp.toPx()
                val hourLabelGapPx = 2.5.dp.toPx()
                val minLabelDistPx = 22.dp.toPx()
                val placedLabelCenters = ArrayList<Offset>(48)

                fun draw3DHourlyMarks(marks: List<Compass3DHourlyMark>, fillColor: Color) {
                    for (mark in marks) {
                        val p = camera.project(mark.point)
                        val pt = Offset(p.x, p.y)
                        val depthFactor = ((1f - p.depth) * 0.5f).coerceIn(0f, 1f)
                        val alpha = (0.58f + 0.42f * depthFactor) * alphaScale
                        drawCircle(color = COMPASS_TICK_OUTLINE.copy(alpha = alpha), radius = hourDotOutlineRadiusPx, center = pt)
                        drawCircle(color = fillColor.copy(alpha = alpha), radius = hourDotRadiusPx, center = pt)

                        val layout = hourlyLayouts[mark.hour] ?: continue
                        val labelCenter = Offset(pt.x, pt.y - hourDotOutlineRadiusPx - hourLabelGapPx - layout.size.height * 0.5f)
                        val collides = placedLabelCenters.any { prev ->
                            hypot(prev.x - labelCenter.x, prev.y - labelCenter.y) < minLabelDistPx
                        }
                        if (!collides) {
                            placedLabelCenters.add(labelCenter)
                            val topLeft = Offset(
                                x = pt.x - layout.size.width / 2f,
                                y = pt.y - hourDotOutlineRadiusPx - hourLabelGapPx - layout.size.height,
                            )
                            drawText(
                                textLayoutResult = layout,
                                color = COMPASS_TICK_OUTLINE.copy(alpha = alpha),
                                topLeft = topLeft,
                                drawStyle = outlineStroke,
                            )
                            drawText(
                                textLayoutResult = layout,
                                color = fillColor.copy(alpha = alpha),
                                topLeft = topLeft,
                                drawStyle = Fill,
                            )
                        }
                    }
                }

                moonTrajectory?.let { draw3DHourlyMarks(it.hourlyMarks, COMPASS_MOON_TICK_FILL) }
                sunTrajectory?.let { draw3DHourlyMarks(it.hourlyMarks, COMPASS_SUN_TICK_FILL) }
            }

            // Render back-to-front relative to the horizon plane so views from above, horizon, and below look naturally 3D
            if (activePitchDeg >= 0f) {
                drawBelowHorizonHemisphere(inFront = false)
                drawHorizonPlane()
                drawAboveHorizonHemisphere(inFront = true)
            } else {
                drawAboveHorizonHemisphere(inFront = false)
                drawHorizonPlane()
                drawBelowHorizonHemisphere(inFront = true)
            }

            // Current Sun & Moon Icons sorted back-to-front by 3D depth
            fun DrawScope.draw3DBodyIcon(
                proj: ProjectedPoint3D,
                isAbove: Boolean,
                glowColor: Color,
                drawer: DrawScope.(Float, Boolean) -> Unit,
            ) {
                val iconSizePx = 25.dp.toPx() * proj.scale.coerceIn(0.78f, 1.25f)
                if (isAbove) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to glowColor.copy(alpha = 0.36f),
                            1f to Color.Transparent,
                            center = Offset(proj.x, proj.y),
                            radius = iconSizePx * 0.95f,
                        ),
                        radius = iconSizePx * 0.95f,
                        center = Offset(proj.x, proj.y),
                    )
                }
                translate(left = proj.x - iconSizePx / 2f, top = proj.y - iconSizePx / 2f) {
                    drawer(iconSizePx, !isAbove)
                }
            }

            if (sunBodyProj.depth > moonBodyProj.depth) {
                draw3DBodyIcon(sunBodyProj, isSunAbove, colors.sunPath, sunDrawer)
                draw3DBodyIcon(moonBodyProj, isMoonAbove, colors.moonPath, moonDrawer)
            } else {
                draw3DBodyIcon(moonBodyProj, isMoonAbove, colors.moonPath, moonDrawer)
                draw3DBodyIcon(sunBodyProj, isSunAbove, colors.sunPath, sunDrawer)
            }
        }

        // --- LIVE HEADING & ORBIT PILL (MATCHES INFOPAGER & BOTTOM DOCK SURFACE) ---
        val displayAzimuth = Compass3DMath.normalizeDegrees(activeYawDeg)
        val cardinal = Compass3DMath.azimuthToCardinal16(displayAzimuth)
        val headingText = String.format(locale, "%03d° %s", displayAzimuth.roundToInt() % 360, cardinal)
        val northModeLabel = if (useTrueNorth) "True N" else "Mag N"

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = topContentPadding + 8.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = surfaceContainerLow,
                border = BorderStroke(1.dp, outlineVariant.copy(alpha = 0.55f)),
                tonalElevation = 0.dp,
                shadowElevation = 6.dp,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isManualOrbit || !sensorState.hasSensor -> MaterialTheme.colorScheme.outline
                                    sensorState.accuracy.needsAttention -> MaterialColors.Amber600
                                    else -> MaterialColors.Red400
                                },
                            ),
                    )
                    Text(
                        text = headingText,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (isManualOrbit) "Orbit" else northModeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            AnimatedVisibility(
                visible = isManualOrbit && sensorState.hasSensor,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(150)),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    border = BorderStroke(1.dp, outlineVariant.copy(alpha = 0.55f)),
                    tonalElevation = 0.dp,
                    shadowElevation = 6.dp,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(role = Role.Button) { isManualOrbit = false }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_explore_filled),
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "Live",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }

    if (showCalibrationSheet) {
        CompassCalibrationBottomSheet(
            sensorState = sensorState,
            useTrueNorth = useTrueNorth,
            onToggleTrueNorth = onToggleTrueNorth,
            onRecalibrate = {
                isManualOrbit = false
                sensorState.recalibrate()
            },
            onDismiss = onDismissCalibrationSheet,
        )
    }
}

/**
 * Floating Compass Calibration FAB placed directly above the GPS FAB on the 3D Compass screen,
 * matching the exact shadow, border, and circular surface styling of Helios's map controls.
 */
@Composable
internal fun FloatingCompassCalibrateButton(
    accuracy: CompassAccuracy,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor by animateColorAsState(
        targetValue = when (accuracy) {
            CompassAccuracy.LOW, CompassAccuracy.UNRELIABLE -> MaterialTheme.colorScheme.errorContainer
            CompassAccuracy.MEDIUM -> MaterialTheme.colorScheme.tertiaryContainer
            CompassAccuracy.HIGH, CompassAccuracy.NO_SENSOR -> MaterialTheme.colorScheme.surfaceContainerLow
        },
        label = "compassCalibrateContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = when (accuracy) {
            CompassAccuracy.LOW, CompassAccuracy.UNRELIABLE -> MaterialTheme.colorScheme.onErrorContainer
            CompassAccuracy.MEDIUM -> MaterialTheme.colorScheme.onTertiaryContainer
            CompassAccuracy.HIGH, CompassAccuracy.NO_SENSOR -> MaterialTheme.colorScheme.onSurface
        },
        label = "compassCalibrateContent",
    )

    Box(
        modifier = modifier.minimumInteractiveComponentSize(),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = containerColor,
            contentColor = contentColor,
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
            ),
            shadowElevation = 6.dp,
            tonalElevation = 0.dp,
            modifier = Modifier.size(52.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_compass_calibration),
                    contentDescription = "Calibrate compass",
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CompassCalibrationBottomSheet(
    sensorState: CompassSensorState,
    useTrueNorth: Boolean,
    onToggleTrueNorth: (Boolean) -> Unit,
    onRecalibrate: () -> Unit,
    onDismiss: () -> Unit,
    title: String = "Calibrate 3D Compass",
    manualAzimuthOffsetDeg: Float = 0f,
    onResetManualAzimuthOffset: (() -> Unit)? = null,
) {
    val locale = LocalLocale.current.platformLocale
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val fieldUt = sensorState.magneticFieldUt
    val isFieldAnomalous = fieldUt > 0.1f && (fieldUt < 20f || fieldUt > 70f)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_compass_calibration),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Move your phone in a smooth figure-8 motion along all axes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Animated Figure-8 Calibration Diagram
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FigureEightCalibrationGraphic(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(112.dp)
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                )
            }

            // Live Sensor Diagnostics
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Magnetometer accuracy",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val pillContainer = when (sensorState.accuracy) {
                            CompassAccuracy.HIGH -> MaterialTheme.colorScheme.secondaryContainer
                            CompassAccuracy.MEDIUM -> MaterialTheme.colorScheme.tertiaryContainer
                            CompassAccuracy.LOW, CompassAccuracy.UNRELIABLE -> MaterialTheme.colorScheme.errorContainer
                            CompassAccuracy.NO_SENSOR -> MaterialTheme.colorScheme.surfaceContainerHigh
                        }
                        val pillContent = when (sensorState.accuracy) {
                            CompassAccuracy.HIGH -> MaterialTheme.colorScheme.onSecondaryContainer
                            CompassAccuracy.MEDIUM -> MaterialTheme.colorScheme.onTertiaryContainer
                            CompassAccuracy.LOW, CompassAccuracy.UNRELIABLE -> MaterialTheme.colorScheme.onErrorContainer
                            CompassAccuracy.NO_SENSOR -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Surface(shape = CircleShape, color = pillContainer, contentColor = pillContent) {
                            Text(
                                text = sensorState.accuracy.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Magnetic field",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = if (fieldUt > 0.1f) {
                                String.format(locale, "%.1f µT", fieldUt) + if (isFieldAnomalous) " (Interference)" else ""
                            } else {
                                "—"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isFieldAnomalous) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Magnetic declination",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val dec = sensorState.declinationDeg
                        val decDir = if (dec >= 0f) "E" else "W"
                        Text(
                            text = String.format(locale, "%+.1f° %s", dec, decDir),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    if (onResetManualAzimuthOffset != null && abs(manualAzimuthOffsetDeg) >= 0.5f) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Manual AR alignment",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = String.format(locale, "%+.1f°", -manualAzimuthOffsetDeg),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }

                    if (isFieldAnomalous) {
                        Text(
                            text = "Earth's normal field is 25–65 µT. Move away from magnetic cases, metal desks, or electronics.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            // True North Toggle (aligns 3D Compass with Maps & astronomical ephemeris)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "Use True North",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Applies local magnetic declination so heading matches Maps & Sun azimuth.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = useTrueNorth,
                        onCheckedChange = onToggleTrueNorth,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FilledTonalButton(
                    onClick = onRecalibrate,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Reset Sensor")
                }
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Done")
                }
            }
        }
    }
}

@Composable
private fun FigureEightCalibrationGraphic(
    modifier: Modifier = Modifier,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "figure8Calibration")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "figure8Phase",
    )
    val trackColor = MaterialTheme.colorScheme.outlineVariant
    val accentColor = LocalCustomColors.current.sunPath
    val dotColor = MaterialTheme.colorScheme.primary
    val path = remember { Path() }

    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val rx = size.width * 0.36f
        val ry = size.height * 0.36f

        path.reset()
        val steps = 96
        for (i in 0..steps) {
            val t = (i.toFloat() / steps) * (2.0 * PI).toFloat()
            val x = cx + rx * sin(t)
            val y = cy + ry * sin(2f * t)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()

        drawPath(
            path = path,
            color = trackColor.copy(alpha = 0.65f),
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        // Glowing trailing arc behind the moving marker
        val trailSteps = 18
        for (k in 0 until trailSteps) {
            val frac = k.toFloat() / trailSteps
            val t0 = phase - frac * 1.1f
            val t1 = phase - (frac + 1f / trailSteps) * 1.1f
            val p0 = Offset(cx + rx * sin(t0), cy + ry * sin(2f * t0))
            val p1 = Offset(cx + rx * sin(t1), cy + ry * sin(2f * t1))
            drawLine(
                color = accentColor.copy(alpha = (1f - frac) * 0.85f),
                start = p0,
                end = p1,
                strokeWidth = (4.5f - frac * 2.5f).dp.toPx(),
                cap = StrokeCap.Round,
            )
        }

        val head = Offset(cx + rx * sin(phase), cy + ry * sin(2f * phase))
        drawCircle(color = dotColor.copy(alpha = 0.25f), radius = 12.dp.toPx(), center = head)
        drawCircle(color = dotColor, radius = 6.dp.toPx(), center = head)
    }
}

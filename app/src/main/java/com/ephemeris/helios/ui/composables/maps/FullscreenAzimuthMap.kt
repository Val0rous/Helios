package com.ephemeris.helios.ui.composables.maps

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ephemeris.helios.ui.composables.LocalBottomDockHeight
import com.ephemeris.helios.ui.composables.cards.ChartArrays
import com.ephemeris.helios.ui.composables.charts.MoonPhaseAppearance
import com.ephemeris.helios.ui.composables.charts.buildEclipseContactMarkers
import com.ephemeris.helios.ui.composables.charts.drawEclipsedMoonDisc
import com.ephemeris.helios.ui.composables.charts.drawEclipsedSunDisc
import com.ephemeris.helios.ui.composables.charts.rememberChartIconDrawer
import com.ephemeris.helios.ui.theme.ColorSchemeVariant
import com.ephemeris.helios.ui.theme.LocalCustomColors
import com.ephemeris.helios.ui.theme.MaterialColors
import com.ephemeris.helios.ui.theme.rememberSeedColorScheme
import com.ephemeris.helios.utils.Charts
import com.ephemeris.helios.utils.LocalIs24HourFormat
import com.ephemeris.helios.utils.calc.EclipseEphemeris.InstantEclipseState
import com.ephemeris.helios.utils.calc.EclipseEphemeris.LocalEclipseEvent
import com.ephemeris.helios.utils.calc.LunarEphemeris
import com.ephemeris.helios.utils.calc.SolarEphemeris
import com.ephemeris.helios.utils.formatHour
import com.ephemeris.helios.utils.location.Coordinates
import java.time.LocalDate
import java.time.ZoneOffset
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapColorScheme
import com.google.maps.android.SphericalUtil
import com.google.maps.android.compose.CameraMoveStartedReason
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.rememberCameraPositionState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private data class UnitPoint(val ux: Float, val uy: Float)

private data class UnitHourlyMark(
    val hour: Int,
    val ux: Float,
    val uy: Float,
)

private data class PrecomputedTrajectory(
    val aboveSegments: List<List<UnitPoint>>,
    val belowSegments: List<List<UnitPoint>>,
    val hourlyMarks: List<UnitHourlyMark>,
    val perimeterArc: List<UnitPoint>,
)

private data class CompassDirectionItem(
    val azimuthDeg: Double,
    val label: String,
    val color: Color,
    val layout: TextLayoutResult,
)

private val COMPASS_DIRECTIONS: List<Pair<Double, String>> = listOf(
    0.0 to "N", 22.5 to "NNE", 45.0 to "NE", 67.5 to "ENE",
    90.0 to "E", 112.5 to "ESE", 135.0 to "SE", 157.5 to "SSE",
    180.0 to "S", 202.5 to "SSW", 225.0 to "SW", 247.5 to "WSW",
    270.0 to "W", 292.5 to "WNW", 315.0 to "NW", 337.5 to "NNW",
)

private val SUNRISE_LIGHT_COLOR = Color(0xFFE5B300)
private val SUNSET_LIGHT_COLOR = Color(0xFFC97B00)
private val SUNRISE_DARK_COLOR = Color(0xFFFFE04D)
private val SUNSET_DARK_COLOR = Color(0xFFFFA726)
private val MOONRISE_LIGHT_COLOR = Color(0xFF6B7C91)
private val MOONSET_LIGHT_COLOR = Color(0xFF475567)
private val MOONRISE_DARK_COLOR = Color(0xFFC4D1E0)
private val MOONSET_DARK_COLOR = Color(0xFF8394AA)
private val SUN_TICK_FILL_COLOR = Color(0xFFFFEB85)
private val MOON_TICK_FILL_COLOR = Color(0xFFD6E0EC)
private val TICK_OUTLINE_COLOR = Color.Black.copy(alpha = 0.82f)

private fun azimuthToUnit(azimuthDeg: Double, distanceNorm: Double = 1.0): UnitPoint {
    val rad = Math.toRadians(azimuthDeg)
    return UnitPoint(
        ux = (distanceNorm * sin(rad)).toFloat(),
        uy = (-distanceNorm * cos(rad)).toFloat(),
    )
}

private fun precomputeTrajectory(
    elevations: FloatArray?,
    azimuths: FloatArray?,
    horizonAlt: Float,
    includeDaylightPerimeter: Boolean,
    sunriseAzimuth: Double? = null,
    sunsetAzimuth: Double? = null,
    solarNoonAzimuth: Double? = null,
): PrecomputedTrajectory? {
    if (elevations == null || azimuths == null || elevations.isEmpty()) return null

    val aboveSegments = mutableListOf<List<UnitPoint>>()
    val belowSegments = mutableListOf<List<UnitPoint>>()
    val hourlyMarks = mutableListOf<UnitHourlyMark>()
    var currentSegment = mutableListOf<UnitPoint>()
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
        // Sample every 2 minutes for smooth curves while preserving exact transitions & hourly ticks
        if (!isTransition && !isHour && i != 0 && i != lastIndex && i % 2 != 0) {
            continue
        }

        val pt = azimuthToUnit(azimuths[i].toDouble(), cos(Math.toRadians(el.toDouble())))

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
            hourlyMarks.add(UnitHourlyMark(hour = i / 60, ux = pt.ux, uy = pt.uy))
        }
    }

    if (currentSegment.isNotEmpty()) {
        if (wasAbove) {
            aboveSegments.add(currentSegment)
        } else {
            belowSegments.add(currentSegment)
        }
    }

    val perimeterArc = mutableListOf<UnitPoint>()
    if (includeDaylightPerimeter) {
        if (minEl >= horizonAlt) {
            for (deg in 0..360 step 2) {
                perimeterArc.add(azimuthToUnit(deg.toDouble()))
            }
        } else if (maxEl >= horizonAlt && sunriseAzimuth != null && sunsetAzimuth != null && solarNoonAzimuth != null) {
            fun normAngle(a: Double) = (a % 360.0 + 360.0) % 360.0
            val start = normAngle(sunriseAzimuth)
            val end = normAngle(sunsetAzimuth)
            val noon = normAngle(solarNoonAzimuth)
            val isClockwise = noon in 90.0..270.0

            var currentAz = start
            val step = if (isClockwise) 2.0 else -2.0
            fun cwDist(a: Double, b: Double) = normAngle(b - a)
            fun ccwDist(a: Double, b: Double) = normAngle(a - b)

            var safetyCounter = 0
            while (safetyCounter < 200) {
                perimeterArc.add(azimuthToUnit(currentAz))
                val remaining = if (isClockwise) cwDist(end, currentAz) else ccwDist(currentAz, end)
                if (remaining <= abs(step)) break
                currentAz = normAngle(currentAz + step)
                safetyCounter++
            }
            perimeterArc.add(azimuthToUnit(end))
        }
    }

    return PrecomputedTrajectory(
        aboveSegments = aboveSegments,
        belowSegments = belowSegments,
        hourlyMarks = hourlyMarks,
        perimeterArc = perimeterArc,
    )
}

@Composable
fun FullscreenAzimuthMap(
    location: Coordinates,
    currentSolarPosition: SolarEphemeris.SolarPosition,
    currentLunarPosition: LunarEphemeris.LunarPosition,
    solarEvents: SolarEphemeris.DailyEvents,
    lunarEvents: LunarEphemeris.LunarDailyEvents,
    modifier: Modifier = Modifier,
    sunChartArrays: ChartArrays?,
    moonChartArrays: ChartArrays?,
    moonPhase: MoonPhaseAppearance = MoonPhaseAppearance.Full,
    eclipseToday: LocalEclipseEvent? = null,
    liveEclipse: InstantEclipseState? = null,
    topContentPadding: Dp = 0.dp,
    mapLayer: GoogleMapLayer = GoogleMapLayer.DEFAULT,
    onMapCenterSettled: (Coordinates) -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val effectiveIsDarkTheme = isSystemInDarkTheme()
    val isLightMode = !effectiveIsDarkTheme && mapLayer != GoogleMapLayer.SATELLITE
    val colors = LocalCustomColors.current
    val primary = MaterialTheme.colorScheme.primary
    val is24Hour = LocalIs24HourFormat.current
    val coroutineScope = rememberCoroutineScope()

    val isPolar = PolarProjectionMath.isPolarLatitude(location.latitude)
    var polarBearingDeg by remember { mutableFloatStateOf(0f) }
    var wasPolar by remember { mutableStateOf(isPolar) }
    // Keep GoogleMap warm in composition so switching Regular <-> Polar never tears down or
    // cold-boots the native MapView / GL surface. If the screen opens directly at a Pole, defer
    // mounting GoogleMap briefly so the first polar frame renders immediately with zero stutter.
    var isGoogleMapMounted by remember { mutableStateOf(!isPolar) }
    LaunchedEffect(Unit) {
        if (!isGoogleMapMounted) {
            delay(180)
            isGoogleMapMounted = true
        }
    }

    val polarOverlayAlpha by animateFloatAsState(
        targetValue = if (isPolar) 1f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "polarOverlayAlpha",
    )

    val initialCenter = remember {
        LatLng(
            location.latitude.coerceIn(-84.9, 84.9),
            location.longitude,
        )
    }
    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(initialCenter, if (isPolar) 6f else 10f)
    }

    val bottomDockHeight = LocalBottomDockHeight.current
    val latestLocation by rememberUpdatedState(location)
    var isProgrammaticMove by remember { mutableStateOf(false) }
    var hasUserPanGesture by remember { mutableStateOf(false) }

    // --- TWO-WAY BINDING: MAP TO VIEWMODEL ---
    // Only commit camera center updates triggered by an actual user gesture so Google Maps'
    // Web Mercator latitude clamp (±85.01°) can never overwrite polar coordinates.
    LaunchedEffect(cameraPositionState.isMoving, isPolar) {
        if (isPolar) {
            hasUserPanGesture = false
            return@LaunchedEffect
        }
        if (cameraPositionState.isMoving) {
            if (!isProgrammaticMove &&
                cameraPositionState.cameraMoveStartedReason == CameraMoveStartedReason.GESTURE
            ) {
                hasUserPanGesture = true
            }
        } else if (hasUserPanGesture && !isProgrammaticMove) {
            delay(500)
            if (isProgrammaticMove || !hasUserPanGesture) return@LaunchedEffect
            hasUserPanGesture = false
            val newTarget = cameraPositionState.position.target
            val currentLoc = latestLocation
            val oldTarget = LatLng(currentLoc.latitude, currentLoc.longitude)

            if (SphericalUtil.computeDistanceBetween(oldTarget, newTarget) > 10.0) {
                onMapCenterSettled(
                    currentLoc.copy(
                        latitude = newTarget.latitude,
                        longitude = newTarget.longitude,
                        locationName = null,
                        timezoneId = null,
                    ),
                )
            }
        }
    }

    // --- TWO-WAY BINDING: VIEWMODEL TO MAP ---
    // Keep GoogleMap smoothly synchronized and pre-positioned for instant polar <-> regular handoff.
    LaunchedEffect(location.latitude, location.longitude, isGoogleMapMounted) {
        val nowPolar = PolarProjectionMath.isPolarLatitude(location.latitude)
        val exitedPolar = wasPolar && !nowPolar
        val enteredPolar = !wasPolar && nowPolar
        if (enteredPolar) {
            polarBearingDeg = cameraPositionState.position.bearing
        }
        wasPolar = nowPolar

        if (!isGoogleMapMounted) {
            hasUserPanGesture = false
            return@LaunchedEffect
        }

        if (nowPolar) {
            // Silently keep the warm GoogleMap parked at the matching meridian near ±84.9°
            // so exiting polar mode reveals loaded tiles immediately without a cross-world glide.
            hasUserPanGesture = false
            val edgeTarget = LatLng(location.latitude.coerceIn(-84.9, 84.9), location.longitude)
            val currentTarget = cameraPositionState.position.target
            if (SphericalUtil.computeDistanceBetween(currentTarget, edgeTarget) > 5_000.0) {
                isProgrammaticMove = true
                try {
                    cameraPositionState.position = CameraPosition.fromLatLngZoom(edgeTarget, 6f)
                } finally {
                    isProgrammaticMove = false
                }
            }
            return@LaunchedEffect
        }

        val currentTarget = cameraPositionState.position.target
        val newTarget = LatLng(location.latitude, location.longitude)
        val distanceMeters = SphericalUtil.computeDistanceBetween(currentTarget, newTarget)
        if (exitedPolar || distanceMeters > 10.0) {
            isProgrammaticMove = true
            hasUserPanGesture = false
            try {
                if (exitedPolar || distanceMeters > 500_000.0) {
                    // Instant camera snap avoids multi-second tile thrash when leaving the poles
                    // or teleporting to a distant continent (also safe before MapsInitializer runs).
                    val targetZoom = if (abs(location.latitude) > 80.0) 6f else 10f
                    cameraPositionState.position = CameraPosition.fromLatLngZoom(newTarget, targetZoom)
                } else {
                    cameraPositionState.animate(CameraUpdateFactory.newLatLng(newTarget))
                }
            } finally {
                isProgrammaticMove = false
            }
        }
    }

    // --- PRE-COMPUTE TRAJECTORIES IN UNIT SPACE (ZERO PER-FRAME ALLOCATION) ---
    val sunTrajectory = remember(
        sunChartArrays,
        location.sunApparentHorizonAlt,
        solarEvents.sunriseAzimuth,
        solarEvents.sunsetAzimuth,
        solarEvents.solarNoonAzimuth,
    ) {
        precomputeTrajectory(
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
        precomputeTrajectory(
            elevations = moonChartArrays?.yDataSets?.get(Charts.Moon.Daily.Elevation),
            azimuths = moonChartArrays?.xDataSets?.get(Charts.Moon.Daily.Trajectory),
            horizonAlt = location.moonApparentHorizonAlt.toFloat(),
            includeDaylightPerimeter = false,
        )
    }

    // --- PRE-COMPUTE HIGH-CONTRAST OUTLINED LABEL LAYOUTS (MATCHING TIMEMACHINE TICKS) ---
    val tickScheme = rememberSeedColorScheme(
        seedColor = MaterialColors.Gray50,
        isDark = effectiveIsDarkTheme,
        variant = ColorSchemeVariant.NEUTRAL,
        harmonizeWith = primary,
    )
    val neutralTickColor = if (effectiveIsDarkTheme) tickScheme.onSurface else tickScheme.surfaceBright
    val textMeasurer = rememberTextMeasurer()
    val baseLabelStyle = MaterialTheme.typography.labelSmall

    val compassDirectionItems = remember(textMeasurer, baseLabelStyle, neutralTickColor) {
        COMPASS_DIRECTIONS.map { (azimuth, label) ->
            val labelColor = when (label.length) {
                1 -> MaterialColors.Red400
                2 -> MaterialColors.LightBlueA100
                else -> neutralTickColor
            }
            val style = baseLabelStyle.copy(
                color = labelColor,
                fontSize = if (label.length == 1) 12.sp else if (label.length == 2) 11.sp else 10.sp,
                fontWeight = if (label.length <= 2) FontWeight.Bold else FontWeight.SemiBold,
            )
            CompassDirectionItem(
                azimuthDeg = azimuth,
                label = label,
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

    val sunDrawer = rememberChartIconDrawer(chartType = Charts.Sun.Daily.Elevation)
    val moonDrawer = rememberChartIconDrawer(
        chartType = Charts.Moon.Daily.Elevation,
        moonPhase = moonPhase,
        applyMoonTilt = true,
    )

    val eclipseMarkers = remember(eclipseToday) {
        buildEclipseContactMarkers(eclipseToday, ZoneOffset.UTC, LocalDate.of(2000, 1, 1))
            .filter { it.isAboveHorizon }
    }
    val eclipseMarkerLayouts = remember(eclipseMarkers, textMeasurer, baseLabelStyle) {
        val style = baseLabelStyle.copy(
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
        )
        eclipseMarkers.associate { m -> m.label to textMeasurer.measure(m.label, style) }
    }

    // Pre-allocated reusable Paths for the draw phase (zero per-frame allocations)
    val reusablePath = remember { Path() }
    val dottedPathEffect = remember(density) {
        with(density) {
            PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 4.dp.toPx()), 0f)
        }
    }

    // Center-locked double-tap & double-tap-drag (one-finger zoom) handler:
    // Google Maps' built-in one-finger zoom ignores asymmetric contentPadding and focuses on the
    // unpadded View center, causing zoom-in to drift down and zoom-out to drift up. Intercepting
    // Tap 2 in PointerEventPass.Initial locks CameraPosition.target strictly to the center dot.
    val doubleTapSlopPx = with(density) { 48.dp.toPx() }
    val dragStartSlopPx = with(density) { 8.dp.toPx() }
    val pxPerZoomLevel = with(density) { 110.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (isPolar) {
                    Modifier
                } else {
                    Modifier.pointerInput(cameraPositionState) {
                var lastTapUpTimeMs = 0L
                var lastTapUpPos = Offset.Zero
                val doubleTapTimeoutMs = viewConfiguration.doubleTapTimeoutMillis
                val touchSlop = viewConfiguration.touchSlop

                awaitPointerEventScope {
                    while (true) {
                        val firstEvent = awaitPointerEvent(PointerEventPass.Initial)
                        val activeChanges = firstEvent.changes
                        if (activeChanges.size != 1) continue

                        val downChange = activeChanges[0]
                        if (!downChange.pressed || downChange.previousPressed) continue

                        val downTimeMs = downChange.uptimeMillis
                        val downPos = downChange.position
                        val pointerId = downChange.id

                        val isDoubleTap = lastTapUpTimeMs > 0L &&
                            (downTimeMs - lastTapUpTimeMs) in 35L..doubleTapTimeoutMs &&
                            (downPos - lastTapUpPos).getDistance() <= doubleTapSlopPx

                        if (isDoubleTap) {
                            // Consume Tap 2 before MapView receives it so native one-finger zoom never starts
                            downChange.consume()
                            lastTapUpTimeMs = 0L

                            val initialCam = cameraPositionState.position
                            val lockedTarget = initialCam.target
                            val baseZoom = initialCam.zoom
                            var isDraggingZoom = false
                            var dragAnchorY = downPos.y

                            while (true) {
                                val nextEvent = awaitPointerEvent(PointerEventPass.Initial)
                                if (nextEvent.changes.count { it.pressed } > 1) {
                                    break
                                }
                                val change = nextEvent.changes.firstOrNull { it.id == pointerId } ?: break
                                change.consume()

                                if (!change.pressed) {
                                    if (!isDraggingZoom) {
                                        val nextZoom = (baseZoom + 1f).coerceIn(2f, 21f)
                                        val targetCam = CameraPosition.Builder(cameraPositionState.position)
                                            .target(lockedTarget)
                                            .zoom(nextZoom)
                                            .build()
                                        coroutineScope.launch {
                                            cameraPositionState.animate(
                                                update = CameraUpdateFactory.newCameraPosition(targetCam),
                                                durationMs = 240,
                                            )
                                        }
                                    }
                                    break
                                } else {
                                    if (!isDraggingZoom && abs(change.position.y - downPos.y) > dragStartSlopPx) {
                                        isDraggingZoom = true
                                        dragAnchorY = change.position.y
                                    }
                                    if (isDraggingZoom) {
                                        // Drag down = zoom in, drag up = zoom out (standard Google Maps direction)
                                        val deltaZoom = (change.position.y - dragAnchorY) / pxPerZoomLevel
                                        val newZoom = (baseZoom + deltaZoom).coerceIn(2f, 21f)
                                        val updatedCam = CameraPosition.Builder(cameraPositionState.position)
                                            .target(lockedTarget)
                                            .zoom(newZoom)
                                            .build()
                                        cameraPositionState.move(CameraUpdateFactory.newCameraPosition(updatedCam))
                                    }
                                }
                            }
                        } else {
                            // Observe Tap 1 passively (never consume) so panning, pinching, rotating,
                            // and tapping the built-in compass button remain 100% native.
                            var isTapCandidate = true
                            while (true) {
                                val nextEvent = awaitPointerEvent(PointerEventPass.Initial)
                                if (nextEvent.changes.size != 1) {
                                    lastTapUpTimeMs = 0L
                                    break
                                }
                                val change = nextEvent.changes[0]
                                if (change.id != pointerId) {
                                    lastTapUpTimeMs = 0L
                                    break
                                }
                                if ((change.position - downPos).getDistance() > touchSlop) {
                                    isTapCandidate = false
                                }
                                if (!change.pressed) {
                                    val duration = change.uptimeMillis - downTimeMs
                                    if (isTapCandidate && duration <= doubleTapTimeoutMs) {
                                        lastTapUpTimeMs = change.uptimeMillis
                                        lastTapUpPos = change.position
                                    } else {
                                        lastTapUpTimeMs = 0L
                                    }
                                    break
                                }
                            }
                        }
                    }
                }
            }
        }),
    ) {
        if (isGoogleMapMounted) {
            GoogleMap(
                modifier = Modifier.fillMaxSize(),
                cameraPositionState = cameraPositionState,
                properties = MapProperties(
                    mapType = mapLayer.googleMapType,
                ),
                contentPadding = PaddingValues(
                    top = topContentPadding,
                    bottom = bottomDockHeight,
                ),
                uiSettings = MapUiSettings(
                    compassEnabled = !isPolar,
                    mapToolbarEnabled = false,
                    myLocationButtonEnabled = false,
                    scrollGesturesEnabled = !isPolar,
                    tiltGesturesEnabled = !isPolar,
                    rotationGesturesEnabled = !isPolar,
                    zoomControlsEnabled = false,
                    zoomGesturesEnabled = !isPolar,
                ),
                googleMapOptionsFactory = {
                    GoogleMapOptions().mapColorScheme(
                        if (effectiveIsDarkTheme) MapColorScheme.DARK else MapColorScheme.LIGHT,
                    )
                },
            )
        }

        if (isPolar || polarOverlayAlpha > 0.001f) {
            PolarAzimuthalMap(
                latitude = location.latitude,
                longitude = location.longitude,
                topContentPadding = topContentPadding,
                bottomContentPadding = bottomDockHeight,
                interactive = isPolar,
                bearingDeg = polarBearingDeg,
                onBearingChange = { polarBearingDeg = it },
                onCenterSettled = { newLat, newLon ->
                    val currentLoc = latestLocation
                    onMapCenterSettled(
                        currentLoc.copy(
                            latitude = newLat,
                            longitude = newLon,
                            locationName = null,
                            timezoneId = null,
                        ),
                    )
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = polarOverlayAlpha },
            )
        }

        // --- 120 FPS SCREEN-SPACE AZIMUTH HUD OVERLAY ---
        // Reads camera bearing/tilt ONLY inside the DrawScope so rotating, panning,
        // zooming, or tilting causes ZERO recompositions and ZERO Binder IPC calls.
        Canvas(modifier = Modifier.fillMaxSize()) {
            val camBearing = if (isPolar) polarBearingDeg else cameraPositionState.position.bearing
            val bearingRad = Math.toRadians(camBearing.toDouble())
            val cosB = cos(bearingRad).toFloat()
            val sinB = sin(bearingRad).toFloat()
            val tiltDeg = if (isPolar) 0f else cameraPositionState.position.tilt
            val isTilted = tiltDeg > 0.1f
            val tiltRad = Math.toRadians(tiltDeg.toDouble())
            val cosTilt = cos(tiltRad).toFloat()
            val sinTilt = sin(tiltRad).toFloat()

            val topPx = topContentPadding.toPx()
            val bottomPx = bottomDockHeight.toPx()
            val visibleHeight = (size.height - topPx - bottomPx).coerceAtLeast(1f)
            val cx = size.width / 2f
            val cy = topPx + visibleHeight / 2f
            val centerOffset = Offset(cx, cy)

            val bandWidthPx = 22.dp.toPx()
            val targetRadiusPx = 167.dp.toPx()
            val maxFitRadiusPx = (min(size.width, visibleHeight) / 2f - bandWidthPx - 6.dp.toPx())
                .coerceAtLeast(72.dp.toPx())
            val radiusPx = min(targetRadiusPx, maxFitRadiusPx)
            val bandCenterRadiusPx = radiusPx + bandWidthPx / 2f
            val bandOuterRadiusPx = radiusPx + bandWidthPx
            val cameraDist = size.height * 1.866f

            fun projectUnit(ux: Float, uy: Float, ringRadius: Float = radiusPx): Offset {
                val gx = ringRadius * (ux * cosB + uy * sinB)
                val gy = ringRadius * (-ux * sinB + uy * cosB)
                if (!isTilted) return Offset(cx + gx, cy + gy)
                val z = -gy * sinTilt
                val scale = cameraDist / (cameraDist + z).coerceAtLeast(cameraDist * 0.25f)
                return Offset(cx + gx * scale, cy + (gy * cosTilt) * scale)
            }

            fun projectAzimuth(azimuthDeg: Double, ringRadius: Float = radiusPx): Offset {
                val u = azimuthToUnit(azimuthDeg)
                return projectUnit(u.ux, u.uy, ringRadius)
            }

            fun drawRingPath(ringRadius: Float, color: Color, strokeWidth: Float) {
                if (!isTilted) {
                    drawCircle(
                        color = color,
                        radius = ringRadius,
                        center = centerOffset,
                        style = Stroke(width = strokeWidth),
                    )
                    return
                }
                reusablePath.reset()
                val steps = 120
                for (i in 0..steps) {
                    val deg = i * (360.0 / steps)
                    val p = projectAzimuth(deg, ringRadius)
                    if (i == 0) reusablePath.moveTo(p.x, p.y) else reusablePath.lineTo(p.x, p.y)
                }
                reusablePath.close()
                drawPath(path = reusablePath, color = color, style = Stroke(width = strokeWidth))
            }

            fun drawUnitSegment(
                points: List<UnitPoint>,
                color: Color,
                strokeWidth: Float,
                pathEffect: PathEffect? = null,
            ) {
                if (points.size < 2) return
                reusablePath.reset()
                for (i in points.indices) {
                    val p = projectUnit(points[i].ux, points[i].uy)
                    if (i == 0) reusablePath.moveTo(p.x, p.y) else reusablePath.lineTo(p.x, p.y)
                }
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

            val outlineStroke = Stroke(width = 2.3.dp.toPx(), join = StrokeJoin.Round)
            val tickOutlineExtra = 1.6.dp.toPx()

            // 1a. Translucent Dark Band for Compass Directions (high contrast in both light & dark)
            val bandColor = Color(0xFF181C22).copy(alpha = if (isLightMode) 0.68f else 0.72f)
            drawRingPath(bandCenterRadiusPx, bandColor, bandWidthPx)

            // 1b. Crisp Inner & Outer Compass Ring Borders
            val innerRingColor = if (isLightMode) {
                Color.Black.copy(alpha = 0.48f)
            } else {
                Color.White.copy(alpha = 0.34f)
            }
            val outerRingColor = if (isLightMode) {
                Color.Black.copy(alpha = 0.36f)
            } else {
                Color.White.copy(alpha = 0.24f)
            }
            drawRingPath(radiusPx, innerRingColor, 1.3.dp.toPx())
            drawRingPath(bandOuterRadiusPx, outerRingColor, 1.dp.toPx())

            // 1c. Radial Compass Degree Ticks inside the Directions Circle (32 ticks: every 11.25°)
            for (step in 0 until 32) {
                val azDeg = step * 11.25
                val isCardinal = step % 8 == 0
                val isIntercardinal = !isCardinal && step % 4 == 0
                val isSecondary16 = !isCardinal && !isIntercardinal && step % 2 == 0

                val tickLenPx = when {
                    isCardinal -> 7.5.dp.toPx()
                    isIntercardinal -> 6.dp.toPx()
                    isSecondary16 -> 4.5.dp.toPx()
                    else -> 2.8.dp.toPx()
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

                val pOuter = projectAzimuth(azDeg, radiusPx)
                val pInner = projectAzimuth(azDeg, radiusPx - tickLenPx)
                // Dark halo behind tick for crisp legibility over light-mode white roads & dark tiles
                drawLine(
                    color = TICK_OUTLINE_COLOR,
                    start = pOuter,
                    end = pInner,
                    strokeWidth = tickStrokePx + tickOutlineExtra,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tickColor,
                    start = pOuter,
                    end = pInner,
                    strokeWidth = tickStrokePx,
                    cap = StrokeCap.Round,
                )
            }

            // 2. Rise & Set Radial Lines
            val riseSetStrokePx = 2.dp.toPx()
            val sunriseEnd = solarEvents.sunriseAzimuth?.let { projectAzimuth(it) }
            val sunsetEnd = solarEvents.sunsetAzimuth?.let { projectAzimuth(it) }
            val moonriseEnd = lunarEvents.moonriseAzimuth?.let { projectAzimuth(it) }
            val moonsetEnd = lunarEvents.moonsetAzimuth?.let { projectAzimuth(it) }

            val sunriseColor = if (effectiveIsDarkTheme) SUNRISE_DARK_COLOR else SUNRISE_LIGHT_COLOR
            val sunsetColor = if (effectiveIsDarkTheme) SUNSET_DARK_COLOR else SUNSET_LIGHT_COLOR
            val moonriseColor = if (effectiveIsDarkTheme) MOONRISE_DARK_COLOR else MOONRISE_LIGHT_COLOR
            val moonsetColor = if (effectiveIsDarkTheme) MOONSET_DARK_COLOR else MOONSET_LIGHT_COLOR
            sunriseEnd?.let { drawLine(sunriseColor, centerOffset, it, strokeWidth = riseSetStrokePx, cap = StrokeCap.Round) }
            sunsetEnd?.let { drawLine(sunsetColor, centerOffset, it, strokeWidth = riseSetStrokePx, cap = StrokeCap.Round) }
            moonriseEnd?.let { drawLine(moonriseColor, centerOffset, it, strokeWidth = riseSetStrokePx, cap = StrokeCap.Round) }
            moonsetEnd?.let { drawLine(moonsetColor, centerOffset, it, strokeWidth = riseSetStrokePx, cap = StrokeCap.Round) }

            // 3a. Curved Sun Path & Daylight Perimeter Arc
            val pathStrokePx = 2.2.dp.toPx()
            val nightStrokePx = 1.8.dp.toPx()
            sunTrajectory?.let { traj ->
                traj.belowSegments.forEach { seg ->
                    drawUnitSegment(seg, Color.Gray.copy(alpha = 0.5f), nightStrokePx, dottedPathEffect)
                }
                traj.aboveSegments.forEach { seg ->
                    drawUnitSegment(seg, colors.sunPath.copy(alpha = 0.7f), pathStrokePx)
                }
                if (traj.perimeterArc.size >= 2) {
                    drawUnitSegment(traj.perimeterArc, Color.Black.copy(alpha = 0.45f), 4.dp.toPx())
                    drawUnitSegment(traj.perimeterArc, colors.sunPath, 2.5.dp.toPx())
                }
            }

            // 3b. Curved Moon Path
            moonTrajectory?.let { traj ->
                traj.belowSegments.forEach { seg ->
                    drawUnitSegment(seg, Color.Gray.copy(alpha = 0.5f), nightStrokePx, dottedPathEffect)
                }
                traj.aboveSegments.forEach { seg ->
                    drawUnitSegment(seg, colors.moonPath.copy(alpha = 0.7f), pathStrokePx)
                }
            }

            // 4. Current Sun & Moon Solid Azimuth Lines
            val isSunAbove = currentSolarPosition.altitude >= location.sunApparentHorizonAlt
            val isMoonAbove = currentLunarPosition.altitude >= location.moonApparentHorizonAlt
            val currentSunEdge = projectAzimuth(currentSolarPosition.azimuth)
            val currentMoonEdge = projectAzimuth(currentLunarPosition.azimuth)

            if (isSunAbove) {
                drawLine(Color.Black.copy(alpha = 0.4f), centerOffset, currentSunEdge, strokeWidth = 4.2.dp.toPx(), cap = StrokeCap.Round)
                drawLine(colors.sunPath, centerOffset, currentSunEdge, strokeWidth = 2.8.dp.toPx(), cap = StrokeCap.Round)
            }
            if (isMoonAbove) {
                drawLine(Color.Black.copy(alpha = 0.4f), centerOffset, currentMoonEdge, strokeWidth = 4.2.dp.toPx(), cap = StrokeCap.Round)
                drawLine(colors.moonPath, centerOffset, currentMoonEdge, strokeWidth = 2.8.dp.toPx(), cap = StrokeCap.Round)
            }

            // 5. Hourly Time Ticks along Sun & Moon Paths (TimeMachine-style dark outline + vivid fill)
            val hourDotRadiusPx = 2.6.dp.toPx()
            val hourDotOutlineRadiusPx = 3.8.dp.toPx()
            val hourLabelGapPx = 2.5.dp.toPx()

            fun drawHourlyMarks(marks: List<UnitHourlyMark>, fillColor: Color) {
                for (mark in marks) {
                    val pt = projectUnit(mark.ux, mark.uy)
                    drawCircle(color = TICK_OUTLINE_COLOR, radius = hourDotOutlineRadiusPx, center = pt)
                    drawCircle(color = fillColor, radius = hourDotRadiusPx, center = pt)

                    val layout = hourlyLayouts[mark.hour] ?: continue
                    val topLeft = Offset(
                        x = pt.x - layout.size.width / 2f,
                        y = pt.y - hourDotOutlineRadiusPx - hourLabelGapPx - layout.size.height,
                    )
                    drawText(
                        textLayoutResult = layout,
                        color = TICK_OUTLINE_COLOR,
                        topLeft = topLeft,
                        drawStyle = outlineStroke,
                    )
                    drawText(
                        textLayoutResult = layout,
                        color = fillColor,
                        topLeft = topLeft,
                        drawStyle = Fill,
                    )
                }
            }

            moonTrajectory?.let { drawHourlyMarks(it.hourlyMarks, MOON_TICK_FILL_COLOR) }
            sunTrajectory?.let { drawHourlyMarks(it.hourlyMarks, SUN_TICK_FILL_COLOR) }

            // 5b. Eclipse Contact Azimuth Rays & Sky-Dome Contact Markers (C1..C4 / P1..P4)
            if (eclipseMarkers.isNotEmpty()) {
                val isSolar = eclipseMarkers.first().isSolar
                val accent = if (isSolar) Color(0xFFFFCA28) else Color(0xFFFF7043)
                val peakCol = if (isSolar) Color(0xFFFFE082) else Color(0xFFFF5252)
                val placedEclipseLabels = ArrayList<Offset>(eclipseMarkers.size)

                for (marker in eclipseMarkers) {
                    val edgePt = projectAzimuth(marker.azimuthDeg)
                    val rayColor = if (marker.isPeak) peakCol else accent
                    if (marker.isPeak || marker.label == "C1" || marker.label == "C4" || marker.label == "U1" || marker.label == "U4") {
                        drawLine(
                            color = rayColor.copy(alpha = if (marker.isPeak) 0.72f else 0.42f),
                            start = centerOffset,
                            end = edgePt,
                            strokeWidth = if (marker.isPeak) 2.dp.toPx() else 1.2.dp.toPx(),
                            cap = StrokeCap.Round,
                            pathEffect = if (marker.isPeak) null else dottedPathEffect,
                        )
                    }

                    val distNorm = cos(Math.toRadians(marker.altitudeDeg))
                    val u = azimuthToUnit(marker.azimuthDeg, distNorm)
                    val pt = projectUnit(u.ux, u.uy)
                    val rOuter = if (marker.isPeak) 5.4.dp.toPx() else 4.dp.toPx()
                    val rInner = if (marker.isPeak) 3.8.dp.toPx() else 2.6.dp.toPx()
                    drawCircle(color = TICK_OUTLINE_COLOR, radius = rOuter, center = pt)
                    drawCircle(color = rayColor, radius = rInner, center = pt)

                    val layout = eclipseMarkerLayouts[marker.label] ?: continue
                    val showLabel = marker.isPeak || marker.label == "C1" || marker.label == "C4" ||
                        marker.label == "U1" || marker.label == "U4"
                    if (showLabel) {
                        val labelCenter = Offset(pt.x, pt.y + rOuter + 2.dp.toPx() + layout.size.height / 2f)
                        val collides = placedEclipseLabels.any { prev ->
                            abs(prev.x - labelCenter.x) < 22.dp.toPx() && abs(prev.y - labelCenter.y) < 14.dp.toPx()
                        }
                        if (!collides || marker.isPeak) {
                            placedEclipseLabels.add(labelCenter)
                            val topLeft = Offset(
                                x = pt.x - layout.size.width / 2f,
                                y = pt.y + rOuter + 2.dp.toPx(),
                            )
                            drawText(
                                textLayoutResult = layout,
                                color = TICK_OUTLINE_COLOR,
                                topLeft = topLeft,
                                drawStyle = outlineStroke,
                            )
                            drawText(
                                textLayoutResult = layout,
                                color = rayColor,
                                topLeft = topLeft,
                                drawStyle = Fill,
                            )
                        }
                    }
                }
            }

            // 6. 16-Point Compass Direction Labels (Silky-Smooth 120 FPS Rotation + Crisp Outline)
            for (item in compassDirectionItems) {
                val pt = projectAzimuth(item.azimuthDeg, bandCenterRadiusPx)
                val textRotation = if (!isTilted) {
                    var screenAngle = (item.azimuthDeg - camBearing).toFloat()
                    screenAngle = (screenAngle % 360f + 360f) % 360f
                    when {
                        screenAngle > 90f && screenAngle < 270f -> screenAngle - 180f
                        screenAngle >= 270f -> screenAngle - 360f
                        else -> screenAngle
                    }
                } else {
                    val pPrev = projectAzimuth(item.azimuthDeg - 1.0, bandCenterRadiusPx)
                    val pNext = projectAzimuth(item.azimuthDeg + 1.0, bandCenterRadiusPx)
                    var angleDeg = (atan2(pNext.y - pPrev.y, pNext.x - pPrev.x) * 180.0 / PI).toFloat()
                    if (angleDeg > 90f) angleDeg -= 180f
                    if (angleDeg < -90f) angleDeg += 180f
                    angleDeg
                }

                val topLeft = Offset(
                    x = -item.layout.size.width / 2f,
                    y = -item.layout.size.height / 2f,
                )
                withTransform({
                    translate(left = pt.x, top = pt.y)
                    rotate(degrees = textRotation, pivot = Offset.Zero)
                }) {
                    drawText(
                        textLayoutResult = item.layout,
                        color = TICK_OUTLINE_COLOR,
                        topLeft = topLeft,
                        drawStyle = outlineStroke,
                    )
                    drawText(
                        textLayoutResult = item.layout,
                        color = item.color,
                        topLeft = topLeft,
                        drawStyle = Fill,
                    )
                }
            }

            // 7. Perimeter Dots & Center Dot
            val edgeDotRadius = 4.dp.toPx()
            val edgeDotOutline = 5.3.dp.toPx()
            fun drawOutlinedDot(center: Offset, fillColor: Color, outlineColor: Color = TICK_OUTLINE_COLOR) {
                drawCircle(color = outlineColor, radius = edgeDotOutline, center = center)
                drawCircle(color = fillColor, radius = edgeDotRadius, center = center)
            }

            sunriseEnd?.let { drawOutlinedDot(it, sunriseColor) }
            sunsetEnd?.let { drawOutlinedDot(it, sunsetColor) }
            moonriseEnd?.let { drawOutlinedDot(it, moonriseColor) }
            moonsetEnd?.let { drawOutlinedDot(it, moonsetColor) }
            drawOutlinedDot(currentSunEdge, colors.sunPath)
            drawOutlinedDot(currentMoonEdge, colors.moonPath)

            // Center dot pinned to exact padded viewport center
            val centerDotFill = if (effectiveIsDarkTheme) Color.White else Color(0xFF212121)
            val centerDotHalo = if (effectiveIsDarkTheme) Color.Black.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.92f)
            drawCircle(color = centerDotHalo, radius = 5.5.dp.toPx(), center = centerOffset)
            drawCircle(color = centerDotFill, radius = 3.8.dp.toPx(), center = centerOffset)

            // 8. Current Moon & Sun Icons
            fun DrawScope.drawBodyIcon(
                azimuthDeg: Double,
                altitudeDeg: Double,
                isAbove: Boolean,
                drawer: DrawScope.(Float, Boolean) -> Unit,
            ) {
                val distNorm = cos(Math.toRadians(altitudeDeg))
                val u = azimuthToUnit(azimuthDeg, distNorm)
                val pt = projectUnit(u.ux, u.uy)
                val iconSizePx = (if (isAbove) 24.dp else 12.dp).toPx()
                translate(left = pt.x - iconSizePx / 2f, top = pt.y - iconSizePx / 2f) {
                    drawer(iconSizePx, !isAbove)
                }
            }

            val activeSolarEclipse = liveEclipse as? InstantEclipseState.Solar
            val activeLunarEclipse = liveEclipse as? InstantEclipseState.Lunar

            if (activeSolarEclipse == null) {
                val effectiveMoonDrawer: DrawScope.(Float, Boolean) -> Unit = if (activeLunarEclipse != null) {
                    { iconSize, isBelow ->
                        drawEclipsedMoonDisc(
                            center = Offset(iconSize / 2f, iconSize / 2f),
                            radiusPx = iconSize * (10f / 24f),
                            lunarState = activeLunarEclipse,
                            isDimmed = isBelow,
                            drawBloodGlow = !isBelow,
                            moonPhase = moonPhase,
                            applyRealLifeTilt = true,
                        )
                    }
                } else {
                    moonDrawer
                }
                drawBodyIcon(
                    azimuthDeg = currentLunarPosition.azimuth,
                    altitudeDeg = currentLunarPosition.altitude,
                    isAbove = isMoonAbove,
                    drawer = effectiveMoonDrawer,
                )
            }
            val effectiveSunDrawer: DrawScope.(Float, Boolean) -> Unit = if (activeSolarEclipse != null) {
                { iconSize, isBelow ->
                    drawEclipsedSunDisc(
                        center = Offset(iconSize / 2f, iconSize / 2f),
                        radiusPx = iconSize * (10f / 24f),
                        solarState = activeSolarEclipse,
                        sunColor = colors.sun,
                        isDimmed = isBelow,
                        drawCorona = !isBelow,
                    )
                }
            } else {
                sunDrawer
            }
            drawBodyIcon(
                azimuthDeg = currentSolarPosition.azimuth,
                altitudeDeg = currentSolarPosition.altitude,
                isAbove = isSunAbove,
                drawer = effectiveSunDrawer,
            )
        }
    }
}

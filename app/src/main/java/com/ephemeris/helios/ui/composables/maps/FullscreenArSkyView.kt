package com.ephemeris.helios.ui.composables.maps

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.camera2.interop.cameraCharacteristics
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ephemeris.helios.R
import com.ephemeris.helios.ui.composables.LocalBottomDockHeight
import com.ephemeris.helios.ui.composables.cards.ChartArrays
import com.ephemeris.helios.ui.composables.charts.MoonPhaseAppearance
import com.ephemeris.helios.ui.composables.charts.buildEclipseContactMarkers
import com.ephemeris.helios.ui.composables.charts.drawEclipsedMoonDisc
import com.ephemeris.helios.ui.composables.charts.drawEclipsedSunDisc
import com.ephemeris.helios.ui.composables.charts.rememberChartIconDrawer
import com.ephemeris.helios.ui.theme.LocalCustomColors
import com.ephemeris.helios.ui.theme.MaterialColors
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
import kotlinx.coroutines.awaitCancellation
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

// Shared Helios Maps / 3D Compass palette so AR Mode stays visually cohesive
private val AR_SUNRISE_COLOR = Color(0xFFFFE04D)
private val AR_SUNSET_COLOR = Color(0xFFFFA726)
private val AR_SUN_PATH_COLOR = Color(0xFFFFD84D)
private val AR_MOONRISE_COLOR = Color(0xFFC4D1E0)
private val AR_MOONSET_COLOR = Color(0xFF8394AA)
private val AR_SUN_TICK_FILL = Color(0xFFFFEB85)
private val AR_MOON_TICK_FILL = Color(0xFFD6E0EC)
private val AR_OUTLINE_COLOR = Color.Black.copy(alpha = 0.84f)
private val AR_DIRECTIONS_16: List<Pair<Double, String>> = listOf(
    0.0 to "N", 22.5 to "NNE", 45.0 to "NE", 67.5 to "ENE",
    90.0 to "E", 112.5 to "ESE", 135.0 to "SE", 157.5 to "SSE",
    180.0 to "S", 202.5 to "SSW", 225.0 to "SW", 247.5 to "WSW",
    270.0 to "W", 292.5 to "WNW", 315.0 to "NW", 337.5 to "NNW",
)

private data class ArOpticalSpec(
    val sensorWidthMm: Float,
    val sensorHeightMm: Float,
    val focalLengthMm: Float,
)

private data class ArDirectionLabel(
    val azimuthDeg: Double,
    val color: Color,
    val layout: TextLayoutResult,
)

private data class ArHorizonEventMarker(
    val azimuthDeg: Double,
    val color: Color,
    val layout: TextLayoutResult,
)

@OptIn(ExperimentalCamera2Interop::class)
private fun extractOpticalSpec(camera: Camera): ArOpticalSpec? {
    return try {
        val characteristics = camera.cameraInfo.cameraCharacteristics
        val sensorSize = characteristics.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val focalLengths = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        val focal = focalLengths?.firstOrNull()
        if (sensorSize != null && focal != null &&
            sensorSize.width > 0f && sensorSize.height > 0f && focal > 0f
        ) {
            ArOpticalSpec(
                sensorWidthMm = sensorSize.width,
                sensorHeightMm = sensorSize.height,
                focalLengthMm = focal,
            )
        } else {
            null
        }
    } catch (_: Exception) {
        null
    }
}

@Composable
internal fun FullscreenArSkyView(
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
    eclipseToday: LocalEclipseEvent? = null,
    liveEclipse: InstantEclipseState? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val locale = LocalLocale.current.platformLocale
    val is24Hour = LocalIs24HourFormat.current
    val colors = LocalCustomColors.current
    val textMeasurer = rememberTextMeasurer()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var hasRequestedPermission by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
        hasRequestedPermission = true
    }

    // Re-check camera permission when returning from system Settings
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasCameraPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var surfaceRequest by remember { mutableStateOf<SurfaceRequest?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var opticalSpec by remember { mutableStateOf<ArOpticalSpec?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var manualAzimuthOffsetDeg by remember { mutableFloatStateOf(0f) }

    // Bind rear camera via CameraX whenever permission is granted
    LaunchedEffect(hasCameraPermission, lifecycleOwner) {
        if (!hasCameraPermission) {
            surfaceRequest = null
            boundCamera = null
            opticalSpec = null
            cameraError = null
            return@LaunchedEffect
        }

        var provider: ProcessCameraProvider? = null
        try {
            cameraError = null
            provider = ProcessCameraProvider.awaitInstance(context)
            val preview = Preview.Builder().build().apply {
                setSurfaceProvider { request ->
                    surfaceRequest = request
                }
            }
            val selector = if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                CameraSelector.DEFAULT_BACK_CAMERA
            } else {
                CameraSelector.DEFAULT_FRONT_CAMERA
            }
            provider.unbindAll()
            val camera = provider.bindToLifecycle(lifecycleOwner, selector, preview)
            boundCamera = camera
            opticalSpec = extractOpticalSpec(camera)
            zoomRatio = camera.cameraInfo.zoomState.value?.zoomRatio ?: 1f
            awaitCancellation()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            cameraError = e.localizedMessage ?: "Unable to start camera preview."
        } finally {
            provider?.unbindAll()
            surfaceRequest = null
            boundCamera = null
        }
    }

    // Precompute 3D sky trajectories once per ephemeris update (shared with 3D Compass)
    val sunTrajectory = remember(sunChartArrays, location.sunApparentHorizonAlt) {
        precompute3DTrajectory(
            elevations = sunChartArrays?.yDataSets?.get(Charts.Sun.Daily.Elevation),
            azimuths = sunChartArrays?.xDataSets?.get(Charts.Sun.Daily.Trajectory),
            horizonAlt = location.sunApparentHorizonAlt.toFloat(),
            includeDaylightPerimeter = false,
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

    // Precompute static 3D unit-sphere grid rings so Canvas DrawScope stays allocation-light
    val horizonRing = remember {
        List(121) { i -> Compass3DMath.skyToEnu(i * 3.0, 0.0, 1f) }
    }
    val altitudeGuideRings = remember {
        listOf(15.0, 30.0, 45.0, 60.0, 75.0).map { altDeg ->
            altDeg to List(73) { i -> Compass3DMath.skyToEnu(i * 5.0, altDeg, 1f) }
        }
    }
    val meridianArches = remember {
        listOf(0.0, 45.0, 90.0, 135.0, 180.0, 225.0, 270.0, 315.0).map { az ->
            val isCardinal = az.toInt() % 90 == 0
            isCardinal to List(19) { step -> Compass3DMath.skyToEnu(az, step * 5.0, 1f) }
        }
    }
    val compassTicks = remember {
        List(72) { i ->
            val az = i * 5.0
            val isMajor = i % 9 == 0 // every 45°
            val isMid = i % 3 == 0   // every 15°
            val halfSpanDeg = when {
                isMajor -> 2.1
                isMid -> 1.35
                else -> 0.75
            }
            Triple(
                Compass3DMath.skyToEnu(az, -halfSpanDeg, 1f),
                Compass3DMath.skyToEnu(az, halfSpanDeg, 1f),
                isMajor,
            )
        }
    }

    // Pre-measured text layouts (zero measurement inside Canvas draw loop)
    val baseLabelStyle = MaterialTheme.typography.labelSmall
    val directionLabels = remember(textMeasurer, baseLabelStyle) {
        AR_DIRECTIONS_16.map { (azDeg, label) ->
            val isCardinal = label.length == 1
            val isIntercardinal = label.length == 2
            val color = when (label.length) {
                1 -> MaterialColors.Red400
                2 -> MaterialColors.LightBlueA100
                else -> Color.White.copy(alpha = 0.85f)
            }
            val style = baseLabelStyle.copy(
                fontSize = when {
                    isCardinal -> 14.sp
                    isIntercardinal -> 11.5.sp
                    else -> 9.5.sp
                },
                fontWeight = when {
                    isCardinal -> FontWeight.Bold
                    isIntercardinal -> FontWeight.Bold
                    else -> FontWeight.SemiBold
                },
            )
            ArDirectionLabel(
                azimuthDeg = azDeg,
                color = color,
                layout = textMeasurer.measure(label, style),
            )
        }
    }

    val hourlyLayouts = remember(textMeasurer, baseLabelStyle, is24Hour, context) {
        val style = baseLabelStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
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

    val horizonEventMarkers = remember(
        textMeasurer,
        baseLabelStyle,
        solarEvents.sunriseAzimuth,
        solarEvents.sunsetAzimuth,
        lunarEvents.moonriseAzimuth,
        lunarEvents.moonsetAzimuth,
    ) {
        val style = baseLabelStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        buildList {
            solarEvents.sunriseAzimuth?.let {
                add(ArHorizonEventMarker(it, AR_SUNRISE_COLOR, textMeasurer.measure("Sunrise", style)))
            }
            solarEvents.sunsetAzimuth?.let {
                add(ArHorizonEventMarker(it, AR_SUNSET_COLOR, textMeasurer.measure("Sunset", style)))
            }
            lunarEvents.moonriseAzimuth?.let {
                add(ArHorizonEventMarker(it, AR_MOONRISE_COLOR, textMeasurer.measure("Moonrise", style)))
            }
            lunarEvents.moonsetAzimuth?.let {
                add(ArHorizonEventMarker(it, AR_MOONSET_COLOR, textMeasurer.measure("Moonset", style)))
            }
        }
    }

    val altitudeLabelLayouts = remember(textMeasurer, baseLabelStyle) {
        val style = baseLabelStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
        listOf(15.0, 30.0, 45.0, 60.0, 75.0).associateWith { altDeg ->
            textMeasurer.measure("${altDeg.toInt()}°", style)
        }
    }
    val zenithLayout = remember(textMeasurer, baseLabelStyle) {
        textMeasurer.measure(
            "90°",
            baseLabelStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
        )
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
        val style = baseLabelStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold)
        eclipseMarkers.associate { m -> m.label to textMeasurer.measure(m.label, style) }
    }

    val activeFov = remember(opticalSpec, viewportSize, zoomRatio) {
        val w = viewportSize.width.toFloat().coerceAtLeast(1f)
        val h = viewportSize.height.toFloat().coerceAtLeast(1f)
        val spec = opticalSpec
        if (spec != null) {
            ArSkyMath.computeViewfinderFov(
                sensorWidthMm = spec.sensorWidthMm,
                sensorHeightMm = spec.sensorHeightMm,
                focalLengthMm = spec.focalLengthMm,
                viewWidthPx = w,
                viewHeightPx = h,
                zoomRatio = zoomRatio,
            )
        } else {
            ArSkyMath.defaultFov(w, h, zoomRatio)
        }
    }

    val latestFov by rememberUpdatedState(activeFov)
    val latestViewportWidth by rememberUpdatedState(viewportSize.width.toFloat().coerceAtLeast(1f))

    val totalWorldOffsetDeg = (if (useTrueNorth) sensorState.declinationDeg else 0f) + manualAzimuthOffsetDeg
    val rWorld = ArSkyMath.applyWorldAzimuthOffset(sensorState.rotationMatrix, totalWorldOffsetDeg)
    val cameraAim = ArSkyMath.extractCameraAim(rWorld)

    val bottomDockHeight = LocalBottomDockHeight.current
    val topSafePx = with(density) { (topContentPadding + 62.dp).toPx() }
    val bottomSafePx = with(density) { (bottomDockHeight + 28.dp).toPx() }
    val sideSafePx = with(density) { 28.dp.toPx() }

    val surfaceContainerLow = MaterialTheme.colorScheme.surfaceContainerLow
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { viewportSize = it }
            // Intercept only single-finger horizontal drags in Initial pass so native CameraX
            // Tap-to-Focus and 2-finger Pinch-to-Zoom pass straight through to CameraXViewfinder.
            .pointerInput(hasCameraPermission) {
                if (!hasCameraPermission) return@pointerInput
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    var totalDx = 0f
                    var totalDy = 0f
                    var isDraggingAzimuth = false

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val activePointers = event.changes.count { it.pressed }
                        if (activePointers == 0) break
                        if (activePointers > 1) {
                            // Yield immediately to CameraX pinch-to-zoom
                            break
                        }
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val delta = change.positionChange()
                        if (!isDraggingAzimuth) {
                            totalDx += delta.x
                            totalDy += delta.y
                            if (abs(totalDx) > touchSlop && abs(totalDx) > abs(totalDy) * 1.25f) {
                                isDraggingAzimuth = true
                            } else if (abs(totalDy) > touchSlop * 1.5f) {
                                break
                            }
                        }
                        if (isDraggingAzimuth && abs(delta.x) > 0f) {
                            change.consume()
                            val degPerPx = latestFov.horizontalFovDeg / latestViewportWidth
                            // Dragging right shifts the AR sky right -> decrease world azimuth offset
                            manualAzimuthOffsetDeg = (manualAzimuthOffsetDeg - delta.x * degPerPx)
                                .coerceIn(-180f, 180f)
                        }
                    }
                }
            },
    ) {
        if (!hasCameraPermission) {
            ArCameraPermissionGate(
                wasPreviouslyRequested = hasRequestedPermission,
                topContentPadding = topContentPadding,
                onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                onOpenSettings = {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null),
                    )
                    context.startActivity(intent)
                },
            )
        } else {
            // 1. Live Rear Camera Feed (CameraX 1.7.0 CameraXViewfinder)
            val currentRequest = surfaceRequest
            if (currentRequest != null) {
                CameraXViewfinder(
                    surfaceRequest = currentRequest,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    isTapToFocusEnabled = true,
                    isPinchToZoomEnabled = true,
                    onZoomRatioChanged = { zoomRatio = it },
                )
            } else if (cameraError != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                ) {
                    Text(
                        text = cameraError ?: "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.85f),
                        textAlign = TextAlign.Center,
                    )
                }
            }

            // 2. Live 6-DOF AR Celestial Overlay Canvas
            val polylinePath = remember { Path() }
            val arrowPath = remember { Path() }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                if (w <= 0f || h <= 0f) return@Canvas

                val projection = ArSkyMath.ArCameraProjection(
                    rWorld = rWorld,
                    fov = activeFov,
                    widthPx = w,
                    heightPx = h,
                )

                val outlineStroke = Stroke(
                    width = 3.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                )

                fun drawPolyline(
                    points: List<Vec3>,
                    color: Color,
                    strokeWidthPx: Float,
                    withOutline: Boolean = false,
                    outlineAlpha: Float = 0.65f,
                ) {
                    if (points.size < 2) return
                    polylinePath.reset()
                    var hasPath = false
                    var prevEndX = Float.NaN
                    var prevEndY = Float.NaN

                    for (i in 0 until points.lastIndex) {
                        val seg = projection.projectClippedSegment(points[i], points[i + 1])
                        if (seg == null) {
                            prevEndX = Float.NaN
                            prevEndY = Float.NaN
                            continue
                        }
                        val connected = !prevEndX.isNaN() &&
                            abs(seg.x0 - prevEndX) < 1.5f &&
                            abs(seg.y0 - prevEndY) < 1.5f
                        if (!connected) {
                            polylinePath.moveTo(seg.x0, seg.y0)
                        }
                        polylinePath.lineTo(seg.x1, seg.y1)
                        prevEndX = seg.x1
                        prevEndY = seg.y1
                        hasPath = true
                    }

                    if (!hasPath) return
                    if (withOutline) {
                        drawPath(
                            path = polylinePath,
                            color = Color.Black.copy(alpha = outlineAlpha),
                            style = Stroke(
                                width = strokeWidthPx + 2.4.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            ),
                        )
                    }
                    drawPath(
                        path = polylinePath,
                        color = color,
                        style = Stroke(
                            width = strokeWidthPx,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }

                // 2a. Solid 3D Sky Dome Grid (15°, 30°, 45°, 60°, 75° altitude rings, N/NE/E/SE/S/SW/W/NW meridians, 90° Zenith)
                val majorGridColor = Color.White.copy(alpha = 0.22f)
                val minorGridColor = Color.White.copy(alpha = 0.14f)
                val cardinalMeridianColor = Color.White.copy(alpha = 0.15f)
                val intercardinalMeridianColor = Color.White.copy(alpha = 0.10f)
                for ((altDeg, ringPoints) in altitudeGuideRings) {
                    val isMajor = altDeg == 30.0 || altDeg == 60.0
                    drawPolyline(
                        points = ringPoints,
                        color = if (isMajor) majorGridColor else minorGridColor,
                        strokeWidthPx = if (isMajor) 1.05.dp.toPx() else 0.85.dp.toPx(),
                    )
                }
                for ((isCardinal, arch) in meridianArches) {
                    drawPolyline(
                        points = arch,
                        color = if (isCardinal) cardinalMeridianColor else intercardinalMeridianColor,
                        strokeWidthPx = if (isCardinal) 0.95.dp.toPx() else 0.8.dp.toPx(),
                    )
                }

                // Altitude labels (15°, 30°, 45°, 60°, 75°) at every 45° azimuth so guides stay labeled in any direction
                val labelAzimuths = listOf(0.0, 45.0, 90.0, 135.0, 180.0, 225.0, 270.0, 315.0)
                for (az in labelAzimuths) {
                    for ((altDeg, layout) in altitudeLabelLayouts) {
                        projection.projectSky(az, altDeg)?.takeIf { it.isOnScreen }?.let { pt ->
                            val topLeft = Offset(pt.x + 4.dp.toPx(), pt.y - layout.size.height * 0.5f)
                            drawText(layout, color = AR_OUTLINE_COLOR, topLeft = topLeft, drawStyle = outlineStroke)
                            drawText(layout, color = Color.White.copy(alpha = 0.78f), topLeft = topLeft, drawStyle = Fill)
                        }
                    }
                }

                // Zenith crosshair + "90°/Z"
                projection.project(Vec3(0f, 0f, 1f))?.takeIf { it.isOnScreen }?.let { zPt ->
                    val crossPx = 7.dp.toPx()
                    drawLine(AR_OUTLINE_COLOR, Offset(zPt.x - crossPx, zPt.y), Offset(zPt.x + crossPx, zPt.y), 3.dp.toPx())
                    drawLine(AR_OUTLINE_COLOR, Offset(zPt.x, zPt.y - crossPx), Offset(zPt.x, zPt.y + crossPx), 3.dp.toPx())
                    drawLine(Color.White.copy(alpha = 0.85f), Offset(zPt.x - crossPx, zPt.y), Offset(zPt.x + crossPx, zPt.y), 1.4.dp.toPx())
                    drawLine(Color.White.copy(alpha = 0.85f), Offset(zPt.x, zPt.y - crossPx), Offset(zPt.x, zPt.y + crossPx), 1.4.dp.toPx())
                    val zTopLeft = Offset(zPt.x - zenithLayout.size.width * 0.5f, zPt.y - zenithLayout.size.height - 6.dp.toPx())
                    drawText(zenithLayout, color = AR_OUTLINE_COLOR, topLeft = zTopLeft, drawStyle = outlineStroke)
                    drawText(zenithLayout, color = Color.White.copy(alpha = 0.9f), topLeft = zTopLeft, drawStyle = Fill)
                }

                // 2b. Horizon Ring + 5° Compass Ticks + 16-Point Compass Labels
                drawPolyline(
                    points = horizonRing,
                    color = Color.White.copy(alpha = 0.78f),
                    strokeWidthPx = 1.6.dp.toPx(),
                    withOutline = true,
                    outlineAlpha = 0.55f,
                )

                for ((lowPt, highPt, isMajor) in compassTicks) {
                    val seg = projection.projectClippedSegment(lowPt, highPt) ?: continue
                    val tickStroke = if (isMajor) 2.dp.toPx() else 1.2.dp.toPx()
                    drawLine(
                        color = Color.Black.copy(alpha = 0.55f),
                        start = Offset(seg.x0, seg.y0),
                        end = Offset(seg.x1, seg.y1),
                        strokeWidth = tickStroke + 1.8.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = Color.White.copy(alpha = if (isMajor) 0.92f else 0.65f),
                        start = Offset(seg.x0, seg.y0),
                        end = Offset(seg.x1, seg.y1),
                        strokeWidth = tickStroke,
                        cap = StrokeCap.Round,
                    )
                }

                val labelOffsetFromHorizonPx = 18.dp.toPx()
                for (item in directionLabels) {
                    val pt = projection.projectSky(item.azimuthDeg, 0.0) ?: continue
                    if (pt.x < -60f || pt.x > w + 60f || pt.y < -60f || pt.y > h + 60f) continue
                    val prev = projection.projectSky(item.azimuthDeg - 1.2, 0.0)
                    val next = projection.projectSky(item.azimuthDeg + 1.2, 0.0)
                    var angleDeg = 0f
                    if (prev != null && next != null) {
                        angleDeg = (atan2(next.y - prev.y, next.x - prev.x) * 180.0 / PI).toFloat()
                        if (angleDeg > 90f) angleDeg -= 180f
                        if (angleDeg < -90f) angleDeg += 180f
                    }
                    val topLeft = Offset(
                        x = -item.layout.size.width * 0.5f,
                        y = -labelOffsetFromHorizonPx - item.layout.size.height * 0.5f,
                    )
                    withTransform({
                        translate(left = pt.x, top = pt.y)
                        rotate(degrees = angleDeg, pivot = Offset.Zero)
                    }) {
                        drawText(item.layout, color = AR_OUTLINE_COLOR, topLeft = topLeft, drawStyle = outlineStroke)
                        drawText(item.layout, color = item.color, topLeft = topLeft, drawStyle = Fill)
                    }
                }

                // 2c. Below-Horizon Solid Sun & Moon Trajectories (softer opacity to distinguish from above-horizon)
                moonTrajectory?.belowSegments?.forEach { seg ->
                    drawPolyline(
                        points = seg,
                        color = colors.moonPath.copy(alpha = 0.50f),
                        strokeWidthPx = 2.2.dp.toPx(),
                        withOutline = true,
                        outlineAlpha = 0.38f,
                    )
                }
                sunTrajectory?.belowSegments?.forEach { seg ->
                    drawPolyline(
                        points = seg,
                        color = AR_SUN_PATH_COLOR.copy(alpha = 0.50f),
                        strokeWidthPx = 2.4.dp.toPx(),
                        withOutline = true,
                        outlineAlpha = 0.38f,
                    )
                }

                // 2d. Above-Horizon Solid Sun & Moon Trajectories
                moonTrajectory?.aboveSegments?.forEach { seg ->
                    drawPolyline(
                        points = seg,
                        color = colors.moonPath.copy(alpha = 0.94f),
                        strokeWidthPx = 2.8.dp.toPx(),
                        withOutline = true,
                        outlineAlpha = 0.62f,
                    )
                }
                sunTrajectory?.aboveSegments?.forEach { seg ->
                    drawPolyline(
                        points = seg,
                        color = AR_SUN_PATH_COLOR.copy(alpha = 0.96f),
                        strokeWidthPx = 3.2.dp.toPx(),
                        withOutline = true,
                        outlineAlpha = 0.65f,
                    )
                }

                val sunVec = Compass3DMath.skyToEnu(currentSolarPosition.azimuth, currentSolarPosition.altitude, 1f)
                val moonVec = Compass3DMath.skyToEnu(currentLunarPosition.azimuth, currentLunarPosition.altitude, 1f)
                val isSunAbove = currentSolarPosition.altitude >= location.sunApparentHorizonAlt
                val isMoonAbove = currentLunarPosition.altitude >= location.moonApparentHorizonAlt

                // 2e. Hourly Time Ticks & Collision-Culled Hour Labels
                val dotOutlineR = 4.2.dp.toPx()
                val dotFillR = 3.dp.toPx()
                val labelGapPx = 3.dp.toPx()
                val minLabelDistPx = 28.dp.toPx()
                val placedLabels = ArrayList<Offset>(48)

                fun drawHourlyMarks(marks: List<Compass3DHourlyMark>, fillColor: Color) {
                    for (mark in marks) {
                        val pt = projection.project(mark.point) ?: continue
                        if (!pt.isOnScreen) continue
                        val c = Offset(pt.x, pt.y)
                        drawCircle(AR_OUTLINE_COLOR, radius = dotOutlineR, center = c)
                        drawCircle(fillColor, radius = dotFillR, center = c)

                        val layout = hourlyLayouts[mark.hour] ?: continue
                        val labelCenter = Offset(pt.x, pt.y - dotOutlineR - labelGapPx - layout.size.height * 0.5f)
                        val collides = placedLabels.any { prev ->
                            hypot(prev.x - labelCenter.x, prev.y - labelCenter.y) < minLabelDistPx
                        }
                        if (!collides) {
                            placedLabels.add(labelCenter)
                            val topLeft = Offset(
                                x = pt.x - layout.size.width * 0.5f,
                                y = pt.y - dotOutlineR - labelGapPx - layout.size.height,
                            )
                            drawText(layout, color = AR_OUTLINE_COLOR, topLeft = topLeft, drawStyle = outlineStroke)
                            drawText(layout, color = fillColor, topLeft = topLeft, drawStyle = Fill)
                        }
                    }
                }

                moonTrajectory?.let { drawHourlyMarks(it.hourlyMarks, AR_MOON_TICK_FILL) }
                sunTrajectory?.let { drawHourlyMarks(it.hourlyMarks, AR_SUN_TICK_FILL) }

                // 2g. Horizon Rise/Set Event Markers (Sunrise, Sunset, Moonrise, Moonset)
                val eventDotOutlineR = 5.4.dp.toPx()
                val eventDotFillR = 4.dp.toPx()
                val placedEventLabels = ArrayList<Offset>(4)
                for (marker in horizonEventMarkers) {
                    val pt = projection.projectSky(marker.azimuthDeg, 0.0) ?: continue
                    if (!pt.isOnScreen) continue
                    val c = Offset(pt.x, pt.y)
                    drawCircle(AR_OUTLINE_COLOR, radius = eventDotOutlineR, center = c)
                    drawCircle(marker.color, radius = eventDotFillR, center = c)

                    val labelCenter = Offset(pt.x, pt.y + eventDotOutlineR + 5.dp.toPx() + marker.layout.size.height * 0.5f)
                    val collides = placedEventLabels.any { prev ->
                        hypot(prev.x - labelCenter.x, prev.y - labelCenter.y) < 30.dp.toPx()
                    }
                    if (!collides) {
                        placedEventLabels.add(labelCenter)
                        val topLeft = Offset(
                            x = pt.x - marker.layout.size.width * 0.5f,
                            y = pt.y + eventDotOutlineR + 4.dp.toPx(),
                        )
                        drawText(marker.layout, color = AR_OUTLINE_COLOR, topLeft = topLeft, drawStyle = outlineStroke)
                        drawText(marker.layout, color = marker.color, topLeft = topLeft, drawStyle = Fill)
                    }
                }

                // 2h. Current Sun & Moon Icons (with soft glow + target ring)
                fun DrawScope.drawArBody(
                    vec: Vec3,
                    isAbove: Boolean,
                    glowColor: Color,
                    drawer: DrawScope.(Float, Boolean) -> Unit,
                ) {
                    val proj = projection.project(vec) ?: return
                    if (proj.x < -80f || proj.x > w + 80f || proj.y < -80f || proj.y > h + 80f) return
                    val iconSizePx = 34.dp.toPx()
                    val center = Offset(proj.x, proj.y)
                    if (isAbove) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                0f to glowColor.copy(alpha = 0.42f),
                                1f to Color.Transparent,
                                center = center,
                                radius = iconSizePx * 1.15f,
                            ),
                            radius = iconSizePx * 1.15f,
                            center = center,
                        )
                        drawCircle(
                            color = glowColor.copy(alpha = 0.72f),
                            radius = iconSizePx * 0.64f,
                            center = center,
                            style = Stroke(width = 1.4.dp.toPx()),
                        )
                    }
                    translate(left = proj.x - iconSizePx * 0.5f, top = proj.y - iconSizePx * 0.5f) {
                        drawer(iconSizePx, !isAbove)
                    }
                }

                // 2g-bis. Eclipse Contact Sky Markers (C1..C4 / P1..P4)
                if (eclipseMarkers.isNotEmpty()) {
                    val isSolar = eclipseMarkers.first().isSolar
                    val accent = if (isSolar) Color(0xFFFFCA28) else Color(0xFFFF7043)
                    val peakCol = if (isSolar) Color(0xFFFFE082) else Color(0xFFFF5252)
                    val placedEclipseLabels = ArrayList<Offset>(eclipseMarkers.size)
                    for (marker in eclipseMarkers) {
                        val pt = projection.projectSky(marker.azimuthDeg, marker.altitudeDeg) ?: continue
                        if (!pt.isOnScreen) continue
                        val col = if (marker.isPeak) peakCol else accent
                        val c = Offset(pt.x, pt.y)
                        val rOut = if (marker.isPeak) 5.8.dp.toPx() else 4.3.dp.toPx()
                        val rIn = if (marker.isPeak) 4.1.dp.toPx() else 2.8.dp.toPx()
                        drawCircle(AR_OUTLINE_COLOR, radius = rOut, center = c)
                        drawCircle(col, radius = rIn, center = c)

                        val layout = eclipseMarkerLayouts[marker.label] ?: continue
                        val labelCenter = Offset(pt.x, pt.y - rOut - 4.dp.toPx() - layout.size.height * 0.5f)
                        val collides = placedEclipseLabels.any { prev ->
                            hypot(prev.x - labelCenter.x, prev.y - labelCenter.y) < 26.dp.toPx()
                        }
                        if (!collides || marker.isPeak) {
                            placedEclipseLabels.add(labelCenter)
                            val topLeft = Offset(
                                x = pt.x - layout.size.width * 0.5f,
                                y = pt.y - rOut - 4.dp.toPx() - layout.size.height,
                            )
                            drawText(layout, color = AR_OUTLINE_COLOR, topLeft = topLeft, drawStyle = outlineStroke)
                            drawText(layout, color = col, topLeft = topLeft, drawStyle = Fill)
                        }
                    }
                }

                val activeSolarEclipse = liveEclipse as? InstantEclipseState.Solar
                val activeLunarEclipse = liveEclipse as? InstantEclipseState.Lunar

                if (activeSolarEclipse == null) {
                    if (activeLunarEclipse != null) {
                        val moonProj = projection.project(moonVec)
                        if (moonProj != null && moonProj.x >= -80f && moonProj.x <= w + 80f && moonProj.y >= -80f && moonProj.y <= h + 80f) {
                            val iconSizePx = 36.dp.toPx()
                            val c = Offset(moonProj.x, moonProj.y)
                            if (isMoonAbove) {
                                val ringColor = if (activeLunarEclipse.bloodMoonIntensity > 0.15) Color(0xFFFF7043) else colors.moonPath
                                drawCircle(
                                    color = ringColor.copy(alpha = 0.78f),
                                    radius = iconSizePx * 0.66f,
                                    center = c,
                                    style = Stroke(width = 1.4.dp.toPx()),
                                )
                            }
                            drawEclipsedMoonDisc(
                                center = c,
                                radiusPx = iconSizePx * 0.52f,
                                lunarState = activeLunarEclipse,
                                isDimmed = !isMoonAbove,
                                drawBloodGlow = isMoonAbove,
                                moonPhase = moonPhase,
                                applyRealLifeTilt = true,
                            )
                        }
                    } else {
                        drawArBody(moonVec, isMoonAbove, colors.moonPath, moonDrawer)
                    }
                }

                if (activeSolarEclipse != null) {
                    val sunProj = projection.project(sunVec)
                    if (sunProj != null && sunProj.x >= -80f && sunProj.x <= w + 80f && sunProj.y >= -80f && sunProj.y <= h + 80f) {
                        val iconSizePx = 38.dp.toPx()
                        val c = Offset(sunProj.x, sunProj.y)
                        drawEclipsedSunDisc(
                            center = c,
                            radiusPx = iconSizePx * 0.54f,
                            solarState = activeSolarEclipse,
                            sunColor = colors.sun,
                            isDimmed = !isSunAbove,
                            drawCorona = isSunAbove,
                        )
                    }
                } else {
                    drawArBody(sunVec, isSunAbove, AR_SUN_PATH_COLOR, sunDrawer)
                }

                // 2i. Off-Screen Directional Edge Pointers for Sun & Moon
                val safeLeft = sideSafePx
                val safeRight = (w - sideSafePx).coerceAtLeast(safeLeft + 1f)
                val safeTop = topSafePx
                val safeBottom = (h - bottomSafePx).coerceAtLeast(safeTop + 1f)

                fun DrawScope.drawEdgePointer(
                    indicator: ArEdgeIndicator,
                    accentColor: Color,
                    isAbove: Boolean,
                    drawer: DrawScope.(Float, Boolean) -> Unit,
                ) {
                    val badgeRadius = 18.dp.toPx()
                    val center = Offset(indicator.x, indicator.y)
                    val alpha = if (isAbove) 1f else 0.62f

                    // Circular badge backdrop
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.68f * alpha),
                        radius = badgeRadius,
                        center = center,
                    )
                    drawCircle(
                        color = accentColor.copy(alpha = 0.92f * alpha),
                        radius = badgeRadius,
                        center = center,
                        style = Stroke(width = 2.dp.toPx()),
                    )

                    // Directional pointer triangle on the outer rim facing the off-screen body
                    val tipDist = badgeRadius + 9.dp.toPx()
                    val baseDist = badgeRadius + 2.dp.toPx()
                    val halfWing = 5.5.dp.toPx()
                    withTransform({
                        translate(left = center.x, top = center.y)
                        rotate(degrees = indicator.angleDeg, pivot = Offset.Zero)
                    }) {
                        arrowPath.reset()
                        arrowPath.moveTo(tipDist, 0f)
                        arrowPath.lineTo(baseDist, -halfWing)
                        arrowPath.lineTo(baseDist, halfWing)
                        arrowPath.close()
                        drawPath(arrowPath, AR_OUTLINE_COLOR.copy(alpha = alpha), style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
                        drawPath(arrowPath, accentColor.copy(alpha = alpha), style = Fill)
                    }

                    // Body icon inside the badge
                    val iconPx = 20.dp.toPx()
                    translate(left = center.x - iconPx * 0.5f, top = center.y - iconPx * 0.5f) {
                        drawer(iconPx, !isAbove)
                    }
                }

                projection.computeEdgeIndicator(moonVec, safeLeft, safeTop, safeRight, safeBottom)?.let { ind ->
                    drawEdgePointer(ind, colors.moonPath, isMoonAbove, moonDrawer)
                }
                projection.computeEdgeIndicator(sunVec, safeLeft, safeTop, safeRight, safeBottom)?.let { ind ->
                    drawEdgePointer(ind, AR_SUN_PATH_COLOR, isSunAbove, sunDrawer)
                }

                // 2j. Minimalist Center Optical Reticle
                val cx = w * 0.5f
                val cy = h * 0.5f
                val innerGap = 7.dp.toPx()
                val outerLen = 14.dp.toPx()
                val reticleStroke = 1.4.dp.toPx()
                val reticleShadow = 3.dp.toPx()
                val reticleColor = Color.White.copy(alpha = 0.72f)
                val reticleOutline = Color.Black.copy(alpha = 0.45f)

                drawLine(reticleOutline, Offset(cx - outerLen, cy), Offset(cx - innerGap, cy), reticleShadow, StrokeCap.Round)
                drawLine(reticleOutline, Offset(cx + innerGap, cy), Offset(cx + outerLen, cy), reticleShadow, StrokeCap.Round)
                drawLine(reticleOutline, Offset(cx, cy - outerLen), Offset(cx, cy - innerGap), reticleShadow, StrokeCap.Round)
                drawLine(reticleOutline, Offset(cx, cy + innerGap), Offset(cx, cy + outerLen), reticleShadow, StrokeCap.Round)

                drawLine(reticleColor, Offset(cx - outerLen, cy), Offset(cx - innerGap, cy), reticleStroke, StrokeCap.Round)
                drawLine(reticleColor, Offset(cx + innerGap, cy), Offset(cx + outerLen, cy), reticleStroke, StrokeCap.Round)
                drawLine(reticleColor, Offset(cx, cy - outerLen), Offset(cx, cy - innerGap), reticleStroke, StrokeCap.Round)
                drawLine(reticleColor, Offset(cx, cy + innerGap), Offset(cx, cy + outerLen), reticleStroke, StrokeCap.Round)
                drawCircle(reticleColor, radius = 1.8.dp.toPx(), center = Offset(cx, cy))
            }

            // 3. Top Live AR Aim Telemetry & Quick Reset Pills (matches 3D Compass & InfoPager)
            val cardinal = Compass3DMath.azimuthToCardinal16(cameraAim.azimuthDeg)
            val aimText = String.format(
                locale,
                "%03d° %s · %+d°",
                cameraAim.azimuthDeg.roundToInt() % 360,
                cardinal,
                cameraAim.altitudeDeg.roundToInt(),
            )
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
                    color = surfaceContainerLow.copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, outlineVariant.copy(alpha = 0.55f)),
                    tonalElevation = 0.dp,
                    shadowElevation = 6.dp,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .semantics(mergeDescendants = true) {}
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        !sensorState.hasSensor -> MaterialTheme.colorScheme.outline
                                        sensorState.accuracy.needsAttention -> MaterialColors.Amber600
                                        else -> MaterialColors.Red400
                                    },
                                ),
                        )
                        Text(
                            text = aimText,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = northModeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                AnimatedVisibility(
                    visible = abs(manualAzimuthOffsetDeg) >= 0.5f,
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
                                .semantics(mergeDescendants = true) {}
                                .clickable(role = Role.Button) { manualAzimuthOffsetDeg = 0f }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_explore_filled),
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = String.format(locale, "%+.0f°", -manualAzimuthOffsetDeg),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = abs(zoomRatio - 1f) >= 0.08f,
                    enter = fadeIn(tween(150)),
                    exit = fadeOut(tween(150)),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = surfaceContainerLow.copy(alpha = 0.92f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, outlineVariant.copy(alpha = 0.55f)),
                        tonalElevation = 0.dp,
                        shadowElevation = 6.dp,
                    ) {
                        Text(
                            text = String.format(locale, "%.1f×", zoomRatio),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(role = Role.Button) {
                                    boundCamera?.cameraControl?.setZoomRatio(1f)
                                    zoomRatio = 1f
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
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
                manualAzimuthOffsetDeg = 0f
                sensorState.recalibrate()
            },
            onDismiss = onDismissCalibrationSheet,
            title = "Calibrate AR Compass",
            manualAzimuthOffsetDeg = manualAzimuthOffsetDeg,
            onResetManualAzimuthOffset = { manualAzimuthOffsetDeg = 0f },
        )
    }
}

@Composable
private fun ArCameraPermissionGate(
    wasPreviouslyRequested: Boolean,
    topContentPadding: Dp,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(
                start = 24.dp,
                end = 24.dp,
                top = 24.dp + topContentPadding,
                bottom = 24.dp + LocalBottomDockHeight.current,
            ),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
            shadowElevation = 6.dp,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(64.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_view_in_ar_filled),
                            contentDescription = null,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Camera Access for AR Sky View",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Allow camera access to project live Sun and Moon trajectories directly onto the sky. Drag horizontally anytime to fine-tune alignment.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Enable Camera")
                }
                if (wasPreviouslyRequested) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Open App Settings")
                    }
                }
            }
        }
    }
}

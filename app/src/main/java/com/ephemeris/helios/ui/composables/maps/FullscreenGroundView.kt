package com.ephemeris.helios.ui.composables.maps

import android.graphics.Bitmap
import android.opengl.GLSurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ephemeris.helios.R
import com.ephemeris.helios.data.HeliosBackendClient
import com.ephemeris.helios.data.StreetImageryItem
import com.ephemeris.helios.data.StreetImageryProvider
import com.ephemeris.helios.data.StreetImageryResponse
import com.ephemeris.helios.data.StreetImagerySelector
import com.ephemeris.helios.data.StreetImagerySourcePreference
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
import com.ephemeris.helios.utils.calc.PlanetaryEphemeris
import com.ephemeris.helios.utils.calc.SolarEphemeris
import com.ephemeris.helios.utils.formatHour
import com.ephemeris.helios.utils.location.Coordinates
import java.time.LocalDate
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapColorScheme
import com.google.maps.android.SphericalUtil
import com.google.maps.android.compose.CameraMoveStartedReason
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapType
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.rememberCameraPositionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

private val GV_SUNRISE_COLOR = Color(0xFFFFE04D)
private val GV_SUNSET_COLOR = Color(0xFFFFA726)
private val GV_SUN_PATH_COLOR = Color(0xFFFFD84D)
private val GV_MOONRISE_COLOR = Color(0xFFC4D1E0)
private val GV_MOONSET_COLOR = Color(0xFF8394AA)
private val GV_SUN_TICK_FILL = Color(0xFFFFEB85)
private val GV_MOON_TICK_FILL = Color(0xFFD6E0EC)
private val GV_OUTLINE_COLOR = Color.Black.copy(alpha = 0.84f)
private val GV_EYE_HEIGHT_PRESETS_M = doubleArrayOf(2.0, 15.0, 100.0, 500.0)
private const val GV_MAX_SEAMLESS_GLIDE_M = 45_000.0
private val GV_DIRECTIONS_16: List<Pair<Double, String>> = listOf(
    0.0 to "N", 22.5 to "NNE", 45.0 to "NE", 67.5 to "ENE",
    90.0 to "E", 112.5 to "ESE", 135.0 to "SE", 157.5 to "SSE",
    180.0 to "S", 202.5 to "SSW", 225.0 to "SW", 247.5 to "WSW",
    270.0 to "W", 292.5 to "WNW", 315.0 to "NW", 337.5 to "NNW",
)

private data class GroundDirectionLabel(
    val azimuthDeg: Double,
    val color: Color,
    val layout: TextLayoutResult,
)

private data class GroundHorizonEventMarker(
    val azimuthDeg: Double,
    val altitudeDeg: Double,
    val color: Color,
    val layout: TextLayoutResult,
)

private data class GroundPlanetMarker(
    val planet: PlanetaryEphemeris.Planet,
    val skyVec: Vec3,
    val azimuthDeg: Double,
    val altitudeDeg: Double,
    val visualMagnitude: Double,
    val color: Color,
)

private fun groundPlanetTint(planet: PlanetaryEphemeris.Planet): Color = when (planet) {
    PlanetaryEphemeris.Planet.MERCURY -> Color(0xFFD8D0C2)
    PlanetaryEphemeris.Planet.VENUS -> Color(0xFFFFF8E6)
    PlanetaryEphemeris.Planet.MARS -> Color(0xFFFF9E72)
    PlanetaryEphemeris.Planet.JUPITER -> Color(0xFFFFE7BE)
    PlanetaryEphemeris.Planet.SATURN -> Color(0xFFF2D89B)
}

private enum class GroundViewSourceMode {
    TERRAIN_3D,
    STREET_PHOTOS,
}

/**
 * Free, zero-API-cost First-Person 3D Ground View:
 * renders a curved-Earth 360° × 62 km topographic terrain skyline from Mapzen Terrarium DEM
 * tiles inside an OpenGL ES 3.0 atmospheric sky dome with sidereal/ecliptic-locked stars,
 * overlaid with a sub-pixel-aligned Compose Canvas displaying terrain-occluded Sun & Moon
 * daily paths, hourly ticks, compass horizon, double-tap 3D terrain flight, live Move Map
 * positioning, view locking, and a switch for Panoramax/Mapillary street-level imagery.
 */
@Composable
internal fun FullscreenGroundView(
    location: Coordinates,
    timestampEpochMillis: Long,
    currentSolarPosition: SolarEphemeris.SolarPosition,
    currentLunarPosition: LunarEphemeris.LunarPosition,
    solarEvents: SolarEphemeris.DailyEvents,
    lunarEvents: LunarEphemeris.LunarDailyEvents,
    sunChartArrays: ChartArrays?,
    moonChartArrays: ChartArrays?,
    moonPhase: MoonPhaseAppearance,
    sensorState: CompassSensorState?,
    isCompassFollow: Boolean,
    onToggleCompassFollow: (Boolean) -> Unit,
    useTrueNorth: Boolean,
    onToggleTrueNorth: (Boolean) -> Unit,
    showCalibrationSheet: Boolean,
    onDismissCalibrationSheet: () -> Unit,
    onMapCenterSettled: (Coordinates) -> Unit,
    modifier: Modifier = Modifier,
    topContentPadding: Dp = 0.dp,
    eclipseToday: LocalEclipseEvent? = null,
    liveEclipse: InstantEclipseState? = null,
) {
    val context = LocalContext.current
    val backendClient: HeliosBackendClient = koinInject()
    val appCacheDir = remember(context) { context.applicationContext.cacheDir }
    val terrainProvider = remember(appCacheDir) { TerrainShadowTileProvider.getShared(appCacheDir) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val locale = LocalLocale.current.platformLocale
    val is24Hour = LocalIs24HourFormat.current
    val colors = LocalCustomColors.current
    val textMeasurer = rememberTextMeasurer()
    val coroutineScope = rememberCoroutineScope()

    // Initial view aims toward the Sun (day/twilight), Moon (night), or equatorial meridian
    var yawDeg by remember {
        mutableFloatStateOf(
            when {
                currentSolarPosition.altitude > -6.0 ->
                    Compass3DMath.normalizeDegrees(currentSolarPosition.azimuth.toFloat())
                currentLunarPosition.altitude > -2.0 ->
                    Compass3DMath.normalizeDegrees(currentLunarPosition.azimuth.toFloat())
                location.latitude >= 0.0 -> 180f
                else -> 0f
            },
        )
    }
    var pitchDeg by remember {
        mutableFloatStateOf(
            when {
                currentSolarPosition.altitude > -6.0 ->
                    currentSolarPosition.altitude.toFloat().coerceIn(4f, 40f)
                currentLunarPosition.altitude > -2.0 ->
                    currentLunarPosition.altitude.toFloat().coerceIn(4f, 40f)
                else -> 8f
            },
        )
    }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var eyeHeightIndex by remember { mutableIntStateOf(0) }
    val eyeHeightMeters = GV_EYE_HEIGHT_PRESETS_M[eyeHeightIndex]
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var aimAnimJob by remember { mutableStateOf<Job?>(null) }
    var flightAnimJob by remember { mutableStateOf<Job?>(null) }

    // Movement, view-lock & source-mode UI state (3D terrain is default; Street = Panoramax/Mapillary)
    var isViewLocked by remember { mutableStateOf(false) }
    var showMapPickerSheet by remember { mutableStateOf(false) }
    var glideLatLng by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var sourceMode by remember { mutableStateOf(GroundViewSourceMode.TERRAIN_3D) }

    // Panoramax + Mapillary street imagery state (fetched via Cloudflare Worker, zero secrets in APK)
    var streetSourcePreference by remember { mutableStateOf(StreetImagerySourcePreference.AUTO) }
    var streetSearchRadiusM by remember { mutableIntStateOf(150) }
    var streetReloadNonce by remember { mutableIntStateOf(0) }
    var streetLastQueryKey by remember { mutableStateOf<String?>(null) }
    var streetResponse by remember { mutableStateOf<StreetImageryResponse?>(null) }
    var isLoadingStreetList by remember { mutableStateOf(false) }
    var streetError by remember { mutableStateOf<String?>(null) }
    var selectedStreetIndex by remember { mutableIntStateOf(0) }
    var loadedStreetPhotoId by remember { mutableStateOf<String?>(null) }
    var isLoadingStreetPhoto by remember { mutableStateOf(false) }
    var streetPhotoError by remember { mutableStateOf<String?>(null) }
    val streetBitmapCache = remember { LinkedHashMap<String, Bitmap>(6, 0.75f, true) }

    val allStreetCandidates = streetResponse?.candidates.orEmpty()
    val panoramaxCount = remember(allStreetCandidates) {
        allStreetCandidates.count { it.provider == StreetImageryProvider.PANORAMAX }
    }
    val mapillaryCount = remember(allStreetCandidates) {
        allStreetCandidates.count { it.provider == StreetImageryProvider.MAPILLARY }
    }
    val rankedStreetCandidates = remember(
        allStreetCandidates,
        location.latitude,
        location.longitude,
        streetSourcePreference,
    ) {
        StreetImagerySelector.rankCandidates(
            candidates = allStreetCandidates,
            latitude = location.latitude,
            longitude = location.longitude,
            preference = streetSourcePreference,
        )
    }

    val selectedStreetItem: StreetImageryItem? = rankedStreetCandidates.getOrNull(selectedStreetIndex)
    val selectedStreetItemKey: String? = selectedStreetItem?.let { "${it.provider.name}:${it.id}" }
    val isShowingStreetPanorama: Boolean =
        sourceMode == GroundViewSourceMode.STREET_PHOTOS &&
            selectedStreetItemKey != null &&
            loadedStreetPhotoId == selectedStreetItemKey

    LaunchedEffect(location.latitude, location.longitude) {
        streetSearchRadiusM = 150
    }

    // Progressive DEM mesh state (Wave 1: z10+z8 coarse -> Wave 2: z12 high-res near)
    var baseTerrainMesh by remember { mutableStateOf<GroundViewTerrainMesh?>(null) }
    var isLoadingTerrain by remember { mutableStateOf(true) }
    var terrainLoadFailed by remember { mutableStateOf(false) }
    var reloadNonce by remember { mutableIntStateOf(0) }

    val latestEyeHeight by rememberUpdatedState(eyeHeightMeters)
    val latestLocation by rememberUpdatedState(location)
    val latestOnMapCenterSettled by rememberUpdatedState(onMapCenterSettled)

    LaunchedEffect(location.latitude, location.longitude, reloadNonce) {
        isLoadingTerrain = true
        terrainLoadFailed = false
        // Keep the existing mesh visible during local moves (< 45 km) so recentering is seamless
        val existing = baseTerrainMesh
        if (existing != null) {
            val (dx, dy) = GroundViewCameraMath.latLngDeltaToEnuMeters(
                existing.originLat,
                existing.originLng,
                location.latitude,
                location.longitude,
            )
            if (hypot(dx, dy) > GV_MAX_SEAMLESS_GLIDE_M) {
                baseTerrainMesh = null
            }
        }
        try {
            var deliveredAny = false
            GroundViewTerrainBuilder.loadProgressiveMeshes(
                provider = terrainProvider,
                lat = location.latitude,
                lng = location.longitude,
                eyeHeightAboveGroundM = latestEyeHeight,
            ) { mesh ->
                deliveredAny = true
                baseTerrainMesh = mesh
                isLoadingTerrain = !mesh.isHighResNear
                if (flightAnimJob?.isActive != true && !showMapPickerSheet) {
                    glideLatLng = null
                }
            }
            if (!deliveredAny && baseTerrainMesh == null) {
                terrainLoadFailed = true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (baseTerrainMesh == null) {
                terrainLoadFailed = true
            }
        } finally {
            isLoadingTerrain = false
        }
    }

    // Instant (<1 ms) eye-height horizon recompute reusing cached terrain vertex geometry
    val activeTerrainMesh = remember(baseTerrainMesh, eyeHeightMeters) {
        baseTerrainMesh?.withEyeHeight(eyeHeightMeters)
    }

    // Live observer world position (seamlessly glides inside the loaded 62 km DEM during movement)
    val visualLat = glideLatLng?.first ?: location.latitude
    val visualLng = glideLatLng?.second ?: location.longitude
    val eyeEnuOffset: Triple<Float, Float, Float> = remember(
        activeTerrainMesh,
        visualLat,
        visualLng,
        eyeHeightMeters,
    ) {
        val mesh = activeTerrainMesh
        if (mesh != null) {
            val (dx, dy) = GroundViewCameraMath.latLngDeltaToEnuMeters(
                originLat = mesh.originLat,
                originLng = mesh.originLng,
                targetLat = visualLat,
                targetLng = visualLng,
            )
            if (hypot(dx, dy) <= GV_MAX_SEAMLESS_GLIDE_M) {
                val groundRel = mesh.sampleGroundRelMeters(dx, dy)
                Triple(dx.toFloat(), dy.toFloat(), (groundRel + eyeHeightMeters).toFloat())
            } else {
                Triple(0f, 0f, eyeHeightMeters.toFloat())
            }
        } else {
            Triple(0f, 0f, eyeHeightMeters.toFloat())
        }
    }
    val eyeOffsetEastM = eyeEnuOffset.first
    val eyeOffsetNorthM = eyeEnuOffset.second
    val eyeElevRelM = eyeEnuOffset.third

    // Shared perspective FOV & orientation matrix used identically by GLES 3.0 and Compose Canvas
    val activeFov = remember(viewportSize, zoomRatio) {
        GroundViewCameraMath.buildSyntheticFov(
            viewWidthPx = viewportSize.width.toFloat().coerceAtLeast(1f),
            viewHeightPx = viewportSize.height.toFloat().coerceAtLeast(1f),
            zoomRatio = zoomRatio,
        )
    }

    val rWorld = if (!isViewLocked && isCompassFollow && sensorState != null && sensorState.hasSensor) {
        val offsetDeg = if (useTrueNorth) sensorState.declinationDeg else 0f
        ArSkyMath.applyWorldAzimuthOffset(sensorState.rotationMatrix, offsetDeg)
    } else {
        GroundViewCameraMath.buildOrientationMatrix(yawDeg, pitchDeg)
    }
    val cameraAim = ArSkyMath.extractCameraAim(rWorld)

    // Latest refs for pointerInput gesture handlers
    val latestCameraAim by rememberUpdatedState(cameraAim)
    val latestFov by rememberUpdatedState(activeFov)
    val latestRWorld by rememberUpdatedState(rWorld)
    val latestViewportSize by rememberUpdatedState(viewportSize)
    val latestCompassFollow by rememberUpdatedState(isCompassFollow)
    val latestViewLocked by rememberUpdatedState(isViewLocked)
    val latestSourceMode by rememberUpdatedState(sourceMode)
    val latestTerrainMesh by rememberUpdatedState(activeTerrainMesh)
    val latestEyeOffset by rememberUpdatedState(eyeEnuOffset)
    val latestVisualLatLng by rememberUpdatedState(visualLat to visualLng)

    // Use the exact same apparent rise/set horizon thresholds as the rest of Helios
    // (standard refraction + upper-limb semidiameter + optional horizon dip & instantaneous radius)
    val sunHorizonAlt = location.sunApparentHorizonAlt(currentSolarPosition.distanceAu)
    val moonHorizonAlt = location.moonApparentHorizonAlt(currentLunarPosition.distanceKm)
    val sunSemiDiameterDeg = if (location.useInstantaneousSemidiameter) {
        SolarEphemeris.calculateSemiDiameterDeg(currentSolarPosition.distanceAu)
    } else {
        SolarEphemeris.MEAN_SEMI_DIAMETER_DEG
    }
    val moonSemiDiameterDeg = if (location.useInstantaneousSemidiameter) {
        LunarEphemeris.calculateSemiDiameterDeg(currentLunarPosition.distanceKm)
    } else {
        LunarEphemeris.MEAN_SEMI_DIAMETER_DEG
    }

    // Precompute Sun & Moon daily paths (terrain-occluded + refraction/semidiameter in 3D DEM mode,
    // apparent horizon in Street View)
    val occlusionMeshForPaths = if (isShowingStreetPanorama) null else activeTerrainMesh
    val sunTrajectory = remember(sunChartArrays, sunHorizonAlt, sunSemiDiameterDeg, occlusionMeshForPaths) {
        GroundViewTerrainBuilder.buildTerrainOccludedTrajectory(
            elevations = sunChartArrays?.yDataSets?.get(Charts.Sun.Daily.Elevation),
            azimuths = sunChartArrays?.xDataSets?.get(Charts.Sun.Daily.Trajectory),
            fallbackHorizonAltDeg = sunHorizonAlt,
            terrainMesh = occlusionMeshForPaths,
            refractionHorizonDeg = SolarEphemeris.REFRACTION_HORIZON_DEG,
            semiDiameterDeg = sunSemiDiameterDeg,
        )
    }
    val moonTrajectory = remember(moonChartArrays, moonHorizonAlt, moonSemiDiameterDeg, occlusionMeshForPaths) {
        GroundViewTerrainBuilder.buildTerrainOccludedTrajectory(
            elevations = moonChartArrays?.yDataSets?.get(Charts.Moon.Daily.Elevation),
            azimuths = moonChartArrays?.xDataSets?.get(Charts.Moon.Daily.Trajectory),
            fallbackHorizonAltDeg = moonHorizonAlt,
            terrainMesh = occlusionMeshForPaths,
            refractionHorizonDeg = LunarEphemeris.REFRACTION_HORIZON_DEG,
            semiDiameterDeg = moonSemiDiameterDeg,
        )
    }

    // Static sky dome grid geometry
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
            val isMajor = i % 9 == 0
            val isMid = i % 3 == 0
            val halfSpanDeg = when {
                isMajor -> 2.0
                isMid -> 1.25
                else -> 0.7
            }
            Triple(
                Compass3DMath.skyToEnu(az, -halfSpanDeg, 1f),
                Compass3DMath.skyToEnu(az, halfSpanDeg, 1f),
                isMajor,
            )
        }
    }

    // Pre-measured text layouts (zero measurement during draw loop)
    val baseLabelStyle = MaterialTheme.typography.labelSmall
    val directionLabels = remember(textMeasurer, baseLabelStyle) {
        GV_DIRECTIONS_16.map { (azDeg, label) ->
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
                fontWeight = if (isCardinal || isIntercardinal) FontWeight.Bold else FontWeight.SemiBold,
            )
            GroundDirectionLabel(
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
        sunHorizonAlt,
        moonHorizonAlt,
    ) {
        val style = baseLabelStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        buildList {
            solarEvents.sunriseAzimuth?.let {
                add(GroundHorizonEventMarker(it, sunHorizonAlt, GV_SUNRISE_COLOR, textMeasurer.measure("Sunrise", style)))
            }
            solarEvents.sunsetAzimuth?.let {
                add(GroundHorizonEventMarker(it, sunHorizonAlt, GV_SUNSET_COLOR, textMeasurer.measure("Sunset", style)))
            }
            lunarEvents.moonriseAzimuth?.let {
                add(GroundHorizonEventMarker(it, moonHorizonAlt, GV_MOONRISE_COLOR, textMeasurer.measure("Moonrise", style)))
            }
            lunarEvents.moonsetAzimuth?.let {
                add(GroundHorizonEventMarker(it, moonHorizonAlt, GV_MOONSET_COLOR, textMeasurer.measure("Moonset", style)))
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
    val planetLabelLayouts = remember(textMeasurer, baseLabelStyle) {
        val style = baseLabelStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        PlanetaryEphemeris.Planet.entries.associateWith { planet ->
            textMeasurer.measure(planet.displayName, style)
        }
    }

    // Current positions of the 5 naked-eye planets (3D ground mode only, zero trails)
    val planetEpochMinute = timestampEpochMillis / 60_000L
    val planetMarkers = remember(sourceMode, planetEpochMinute, location.latitude, location.longitude, location.altitude) {
        if (sourceMode != GroundViewSourceMode.TERRAIN_3D) {
            emptyList()
        } else {
            val utcZdt = ZonedDateTime.ofInstant(
                Instant.ofEpochMilli(planetEpochMinute * 60_000L),
                ZoneOffset.UTC,
            )
            PlanetaryEphemeris.Planet.entries.map { planet ->
                val pos = PlanetaryEphemeris.calculatePosition(planet, utcZdt, location)
                GroundPlanetMarker(
                    planet = planet,
                    skyVec = Compass3DMath.skyToEnu(pos.azimuth, pos.altitude, 1f),
                    azimuthDeg = pos.azimuth,
                    altitudeDeg = pos.altitude,
                    visualMagnitude = pos.visualMagnitude,
                    color = groundPlanetTint(planet),
                )
            }
        }
    }

    val sunDrawer = rememberChartIconDrawer(chartType = Charts.Sun.Daily.Elevation)
    val moonDrawer = rememberChartIconDrawer(
        chartType = Charts.Moon.Daily.Elevation,
        moonPhase = moonPhase,
        applyMoonTilt = true,
    )

    // OpenGL ES 3.0 Renderer & GLSurfaceView lifecycle wiring
    val glRenderer = remember { GlGroundViewRenderer() }
    var glSurfaceView by remember { mutableStateOf<GLSurfaceView?>(null) }

    DisposableEffect(lifecycleOwner, glSurfaceView) {
        val view = glSurfaceView ?: return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            view.onPause()
        }
    }

    // Upload updated terrain mesh whenever wave 1 / wave 2 arrives or eye height changes
    LaunchedEffect(activeTerrainMesh, glSurfaceView) {
        val mesh = activeTerrainMesh ?: return@LaunchedEffect
        glRenderer.updateTerrainMesh(mesh)
        glSurfaceView?.requestRender()
    }

    // Sidereal/ecliptic star & galactic Milky Way matrices synced to observer & TimeMachine
    val enuToEclipticMat3 = remember(visualLat, visualLng, timestampEpochMillis) {
        GroundViewCameraMath.buildEnuToEclipticMatrix(
            latDeg = visualLat,
            lngDeg = visualLng,
            epochMillis = timestampEpochMillis,
        )
    }
    val enuToGalacticMat3 = remember(visualLat, visualLng, timestampEpochMillis) {
        GroundViewCameraMath.buildEnuToGalacticMatrix(
            latDeg = visualLat,
            lngDeg = visualLng,
            epochMillis = timestampEpochMillis,
        )
    }

    val eclipseMarkers = remember(eclipseToday) {
        buildEclipseContactMarkers(eclipseToday, ZoneOffset.UTC, LocalDate.of(2000, 1, 1))
            .filter { it.isAboveHorizon }
    }
    val eclipseMarkerLayouts = remember(eclipseMarkers, textMeasurer, baseLabelStyle) {
        val style = baseLabelStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold)
        eclipseMarkers.associate { m -> m.label to textMeasurer.measure(m.label, style) }
    }

    val solarEclipseDim = (liveEclipse as? InstantEclipseState.Solar)
        ?.skyDimmingFactor
        ?.toFloat()
        ?.coerceIn(0f, 1f)
        ?: 0f
    val lunarEclipseDim = (liveEclipse as? InstantEclipseState.Lunar)?.let { lunar ->
        val penDim = lunar.penumbralMagnitude.coerceIn(0.0, 1.0) * 0.20
        (penDim + lunar.umbralObscuration.coerceIn(0.0, 1.0) * 0.80).toFloat().coerceIn(0f, 1f)
    } ?: 0f
    val bloodMoonIntensity = (liveEclipse as? InstantEclipseState.Lunar)
        ?.bloodMoonIntensity
        ?.toFloat()
        ?.coerceIn(0f, 1f)
        ?: 0f

    // Push frame camera & lighting state on every recomposition and trigger on-demand GL redraw
    val renderState = GroundViewRenderState(
        rWorld = rWorld,
        fov = activeFov,
        eyeHeightAboveGroundM = eyeHeightMeters.toFloat(),
        sunAzimuthDeg = currentSolarPosition.azimuth,
        sunAltitudeDeg = currentSolarPosition.altitude,
        moonAzimuthDeg = currentLunarPosition.azimuth,
        moonAltitudeDeg = currentLunarPosition.altitude,
        moonIlluminationFraction = moonPhase.illuminationFraction,
        eyeOffsetEastM = eyeOffsetEastM,
        eyeOffsetNorthM = eyeOffsetNorthM,
        eyeElevRelM = eyeElevRelM,
        enuToEclipticMat3 = enuToEclipticMat3,
        enuToGalacticMat3 = enuToGalacticMat3,
        showMilkyWay = sourceMode == GroundViewSourceMode.TERRAIN_3D,
        showStreetPanorama = isShowingStreetPanorama,
        solarEclipseDimming = solarEclipseDim,
        lunarEclipseDimming = lunarEclipseDim,
        bloodMoonIntensity = bloodMoonIntensity,
    )
    SideEffect {
        glRenderer.updateRenderState(renderState)
        glSurfaceView?.requestRender()
    }

    fun animateAimTo(targetAzDeg: Double, targetAltDeg: Double) {
        if (isViewLocked) return
        if (isCompassFollow) {
            yawDeg = latestCameraAim.azimuthDeg
            pitchDeg = latestCameraAim.altitudeDeg.coerceIn(
                GroundViewCameraMath.MIN_PITCH_DEG,
                GroundViewCameraMath.MAX_PITCH_DEG,
            )
            onToggleCompassFollow(false)
        }
        val startYaw = yawDeg
        val startPitch = pitchDeg
        val deltaYaw = Compass3DMath.shortestAngleDeltaDeg(
            startYaw,
            Compass3DMath.normalizeDegrees(targetAzDeg.toFloat()),
        )
        val clampedTargetPitch = targetAltDeg.toFloat().coerceIn(
            GroundViewCameraMath.MIN_PITCH_DEG,
            GroundViewCameraMath.MAX_PITCH_DEG,
        )
        aimAnimJob?.cancel()
        aimAnimJob = coroutineScope.launch {
            animate(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = tween(durationMillis = 340, easing = FastOutSlowInEasing),
            ) { progress, _ ->
                yawDeg = Compass3DMath.normalizeDegrees(startYaw + deltaYaw * progress)
                pitchDeg = startPitch + (clampedTargetPitch - startPitch) * progress
            }
        }
    }

    // Query Cloudflare Worker /v1/street-imagery when Street mode is active
    LaunchedEffect(
        sourceMode,
        location.latitude,
        location.longitude,
        streetSearchRadiusM,
        streetReloadNonce,
    ) {
        if (sourceMode != GroundViewSourceMode.STREET_PHOTOS) return@LaunchedEffect
        val queryKey = String.format(
            Locale.US,
            "%.4f,%.4f@%d#%d",
            location.latitude,
            location.longitude,
            streetSearchRadiusM,
            streetReloadNonce,
        )
        if (queryKey == streetLastQueryKey && streetResponse != null) return@LaunchedEffect

        isLoadingStreetList = true
        streetError = null
        streetPhotoError = null
        try {
            val result = backendClient.fetchStreetImagery(
                latitude = location.latitude,
                longitude = location.longitude,
                radiusMeters = streetSearchRadiusM,
            )
            result.onSuccess { resp ->
                streetResponse = resp
                selectedStreetIndex = 0
                streetLastQueryKey = queryKey
                if (resp.candidates.isEmpty()) {
                    loadedStreetPhotoId = null
                    glRenderer.clearStreetPanorama()
                    glSurfaceView?.requestRender()
                }
            }.onFailure { err ->
                streetError = err.message ?: "Unable to reach street imagery service"
                streetResponse = null
                loadedStreetPhotoId = null
                glRenderer.clearStreetPanorama()
                glSurfaceView?.requestRender()
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            isLoadingStreetList = false
        }
    }

    // Download & upload the selected Panoramax / Mapillary street photo into GLES 3.0
    LaunchedEffect(sourceMode, selectedStreetItem, streetReloadNonce) {
        if (sourceMode != GroundViewSourceMode.STREET_PHOTOS) return@LaunchedEffect
        val item = selectedStreetItem ?: return@LaunchedEffect
        val itemKey = "${item.provider.name}:${item.id}"
        val heading = (item.headingDeg ?: 0.0).toFloat()

        val cached = streetBitmapCache[itemKey]
        if (cached != null && !cached.isRecycled) {
            glRenderer.updateStreetPanorama(itemKey, cached, heading, item.isPano)
            loadedStreetPhotoId = itemKey
            streetPhotoError = null
            glSurfaceView?.requestRender()
            if (!item.isPano && item.headingDeg != null && !latestViewLocked && !latestCompassFollow) {
                animateAimTo(item.headingDeg, 4.0)
            }
            return@LaunchedEffect
        }

        isLoadingStreetPhoto = true
        streetPhotoError = null
        try {
            var download = backendClient.downloadStreetImageryBitmap(item.imageUrl)
            if (download.isFailure && item.thumbUrl != null && item.thumbUrl != item.imageUrl) {
                download = backendClient.downloadStreetImageryBitmap(item.thumbUrl)
            }
            download.onSuccess { bitmap ->
                if (streetBitmapCache.size >= 4) {
                    val oldestKey = streetBitmapCache.keys.firstOrNull()
                    if (oldestKey != null) streetBitmapCache.remove(oldestKey)
                }
                streetBitmapCache[itemKey] = bitmap
                glRenderer.updateStreetPanorama(itemKey, bitmap, heading, item.isPano)
                loadedStreetPhotoId = itemKey
                glSurfaceView?.requestRender()
                if (!item.isPano && item.headingDeg != null && !latestViewLocked && !latestCompassFollow) {
                    animateAimTo(item.headingDeg, 4.0)
                }
            }.onFailure { err ->
                streetPhotoError = err.message ?: "Failed to load street image"
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            isLoadingStreetPhoto = false
        }
    }

    fun flyToTappedTerrain(screenPos: Offset) {
        val mesh = latestTerrainMesh ?: return
        val w = latestViewportSize.width.toFloat().coerceAtLeast(1f)
        val h = latestViewportSize.height.toFloat().coerceAtLeast(1f)
        val ray = GroundViewCameraMath.screenPointToWorldRay(
            rWorld = latestRWorld,
            fov = latestFov,
            screenX = screenPos.x,
            screenY = screenPos.y,
            widthPx = w,
            heightPx = h,
        )
        val (curEast, curNorth, curElevRel) = latestEyeOffset
        val hit = mesh.raycastTerrain(
            eyeEastM = curEast.toDouble(),
            eyeNorthM = curNorth.toDouble(),
            eyeElevRelM = curElevRel.toDouble(),
            rayDir = ray,
        ) ?: return
        if (hit.distanceM < 25.0) return

        val (startLat, startLng) = latestVisualLatLng
        val (targetLat, targetLng) = GroundViewCameraMath.offsetLatLngByEnuMeters(
            lat = mesh.originLat,
            lng = mesh.originLng,
            eastM = hit.eastM,
            northM = hit.northM,
        )
        flightAnimJob?.cancel()
        flightAnimJob = coroutineScope.launch {
            animate(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = tween(durationMillis = 440, easing = FastOutSlowInEasing),
            ) { t, _ ->
                val lat = startLat + (targetLat - startLat) * t
                val lng = startLng + (targetLng - startLng) * t
                glideLatLng = lat to lng
            }
            val currentLoc = latestLocation
            latestOnMapCenterSettled(
                currentLoc.copy(
                    latitude = targetLat,
                    longitude = targetLng,
                    locationName = null,
                    timezoneId = null,
                ),
            )
        }
    }

    val bottomDockHeight = LocalBottomDockHeight.current
    val topSafePx = with(density) { (topContentPadding + 62.dp).toPx() }
    val bottomSafePx = with(density) { (bottomDockHeight + 28.dp).toPx() }
    val sideSafePx = with(density) { 28.dp.toPx() }

    val surfaceContainerLow = MaterialTheme.colorScheme.surfaceContainerLow
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0A101C))
            .onSizeChanged { viewportSize = it }
            .pointerInput(Unit) {
                val touchSlop = viewConfiguration.touchSlop
                val doubleTapTimeoutMs = viewConfiguration.doubleTapTimeoutMillis
                var lastTapTimeMs = 0L
                var lastTapPos = Offset.Zero

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downPos = down.position
                    val downTimeMs = down.uptimeMillis
                    var gestureStarted = false
                    var multiPointerSeen = false
                    var accumulatedPan = Offset.Zero
                    var accumulatedZoom = 1f

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount == 0) break
                        if (pressedCount > 1) multiPointerSeen = true

                        if (latestViewLocked) continue

                        val pan = event.calculatePan()
                        val zoom = event.calculateZoom()
                        val centroid = event.calculateCentroid(useCurrent = true)
                        if (centroid == Offset.Unspecified) continue

                        if (!gestureStarted) {
                            accumulatedPan += pan
                            accumulatedZoom *= zoom
                            val movedEnough = hypot(accumulatedPan.x, accumulatedPan.y) > touchSlop
                            val zoomedEnough = abs(1f - accumulatedZoom) > 0.03f
                            if (movedEnough || zoomedEnough) {
                                gestureStarted = true
                                aimAnimJob?.cancel()
                                if (latestCompassFollow && movedEnough && pressedCount == 1) {
                                    // Smooth hand-off from Compass Follow into Free Look
                                    yawDeg = latestCameraAim.azimuthDeg
                                    pitchDeg = latestCameraAim.altitudeDeg.coerceIn(
                                        GroundViewCameraMath.MIN_PITCH_DEG,
                                        GroundViewCameraMath.MAX_PITCH_DEG,
                                    )
                                    onToggleCompassFollow(false)
                                }
                            }
                        }

                        if (gestureStarted) {
                            val w = latestViewportSize.width.toFloat().coerceAtLeast(1f)
                            val h = latestViewportSize.height.toFloat().coerceAtLeast(1f)
                            val fovNow = latestFov

                            if (zoom != 1f) {
                                zoomRatio = (zoomRatio * zoom).coerceIn(
                                    GroundViewCameraMath.MIN_ZOOM,
                                    GroundViewCameraMath.MAX_ZOOM,
                                )
                            }
                            if (!latestCompassFollow && (pan.x != 0f || pan.y != 0f)) {
                                val degPerPxX = fovNow.horizontalFovDeg / w
                                val degPerPxY = fovNow.verticalFovDeg / h
                                yawDeg = Compass3DMath.normalizeDegrees(yawDeg - pan.x * degPerPxX)
                                pitchDeg = (pitchDeg + pan.y * degPerPxY).coerceIn(
                                    GroundViewCameraMath.MIN_PITCH_DEG,
                                    GroundViewCameraMath.MAX_PITCH_DEG,
                                )
                            }
                            event.changes.forEach { change ->
                                if (change.positionChanged()) change.consume()
                            }
                        }
                    }

                    // Clean single-finger double-tap on 3D terrain -> smoothly fly to tapped ridge/valley
                    if (
                        !latestViewLocked &&
                        latestSourceMode == GroundViewSourceMode.TERRAIN_3D &&
                        !gestureStarted &&
                        !multiPointerSeen
                    ) {
                        val dt = downTimeMs - lastTapTimeMs
                        val dist = hypot(downPos.x - lastTapPos.x, downPos.y - lastTapPos.y)
                        if (lastTapTimeMs > 0L && dt <= doubleTapTimeoutMs && dist <= touchSlop * 4f) {
                            lastTapTimeMs = 0L
                            flyToTappedTerrain(downPos)
                        } else {
                            lastTapTimeMs = downTimeMs
                            lastTapPos = downPos
                        }
                    }
                }
            },
    ) {
        // 1. OpenGL ES 3.0 3D Atmospheric Sky & Terrarium Topographic Terrain Surface
        AndroidView(
            factory = { ctx ->
                GLSurfaceView(ctx).apply {
                    setEGLContextClientVersion(3)
                    setEGLConfigChooser(8, 8, 8, 8, 24, 0)
                    setRenderer(glRenderer)
                    renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                    preserveEGLContextOnPause = true
                    glSurfaceView = this
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // 2. Sub-Pixel Aligned Celestial & Horizon Overlay Canvas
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
            val occludedDashEffect = PathEffect.dashPathEffect(
                intervals = floatArrayOf(6.dp.toPx(), 6.dp.toPx()),
                phase = 0f,
            )

            fun drawPolyline(
                points: List<Vec3>,
                color: Color,
                strokeWidthPx: Float,
                withOutline: Boolean = false,
                outlineAlpha: Float = 0.65f,
                pathEffect: PathEffect? = null,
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
                            width = strokeWidthPx + 2.2.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                            pathEffect = pathEffect,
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
                        pathEffect = pathEffect,
                    ),
                )
            }

            // 2a. Subtle 3D Sky Dome Altitude & Azimuth Guide Grid
            val majorGridColor = Color.White.copy(alpha = 0.16f)
            val minorGridColor = Color.White.copy(alpha = 0.10f)
            val cardinalMeridianColor = Color.White.copy(alpha = 0.12f)
            val intercardinalMeridianColor = Color.White.copy(alpha = 0.08f)
            for ((altDeg, ringPoints) in altitudeGuideRings) {
                val isMajor = altDeg == 30.0 || altDeg == 60.0
                drawPolyline(
                    points = ringPoints,
                    color = if (isMajor) majorGridColor else minorGridColor,
                    strokeWidthPx = if (isMajor) 1.dp.toPx() else 0.8.dp.toPx(),
                )
            }
            for ((isCardinal, arch) in meridianArches) {
                drawPolyline(
                    points = arch,
                    color = if (isCardinal) cardinalMeridianColor else intercardinalMeridianColor,
                    strokeWidthPx = if (isCardinal) 0.9.dp.toPx() else 0.75.dp.toPx(),
                )
            }

            val labelAzimuths = listOf(0.0, 45.0, 90.0, 135.0, 180.0, 225.0, 270.0, 315.0)
            for (az in labelAzimuths) {
                for ((altDeg, layout) in altitudeLabelLayouts) {
                    projection.projectSky(az, altDeg)?.takeIf { it.isOnScreen }?.let { pt ->
                        val topLeft = Offset(pt.x + 4.dp.toPx(), pt.y - layout.size.height * 0.5f)
                        drawText(layout, color = GV_OUTLINE_COLOR, topLeft = topLeft, drawStyle = outlineStroke)
                        drawText(layout, color = Color.White.copy(alpha = 0.72f), topLeft = topLeft, drawStyle = Fill)
                    }
                }
            }

            // Zenith crosshair + "90°"
            projection.project(Vec3(0f, 0f, 1f))?.takeIf { it.isOnScreen }?.let { zPt ->
                val crossPx = 7.dp.toPx()
                drawLine(GV_OUTLINE_COLOR, Offset(zPt.x - crossPx, zPt.y), Offset(zPt.x + crossPx, zPt.y), 3.dp.toPx())
                drawLine(GV_OUTLINE_COLOR, Offset(zPt.x, zPt.y - crossPx), Offset(zPt.x, zPt.y + crossPx), 3.dp.toPx())
                drawLine(Color.White.copy(alpha = 0.85f), Offset(zPt.x - crossPx, zPt.y), Offset(zPt.x + crossPx, zPt.y), 1.4.dp.toPx())
                drawLine(Color.White.copy(alpha = 0.85f), Offset(zPt.x, zPt.y - crossPx), Offset(zPt.x, zPt.y + crossPx), 1.4.dp.toPx())
                val zTopLeft = Offset(zPt.x - zenithLayout.size.width * 0.5f, zPt.y - zenithLayout.size.height - 6.dp.toPx())
                drawText(zenithLayout, color = GV_OUTLINE_COLOR, topLeft = zTopLeft, drawStyle = outlineStroke)
                drawText(zenithLayout, color = Color.White.copy(alpha = 0.88f), topLeft = zTopLeft, drawStyle = Fill)
            }

            // 2b. Geometric 0° Horizon Ring + Compass Ticks + 16-Point Bearing Labels
            drawPolyline(
                points = horizonRing,
                color = Color.White.copy(alpha = 0.45f),
                strokeWidthPx = 1.2.dp.toPx(),
                withOutline = true,
                outlineAlpha = 0.40f,
            )

            for ((lowPt, highPt, isMajor) in compassTicks) {
                val seg = projection.projectClippedSegment(lowPt, highPt) ?: continue
                val tickStroke = if (isMajor) 1.8.dp.toPx() else 1.1.dp.toPx()
                drawLine(
                    color = Color.Black.copy(alpha = 0.48f),
                    start = Offset(seg.x0, seg.y0),
                    end = Offset(seg.x1, seg.y1),
                    strokeWidth = tickStroke + 1.6.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color.White.copy(alpha = if (isMajor) 0.86f else 0.55f),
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
                    drawText(item.layout, color = GV_OUTLINE_COLOR, topLeft = topLeft, drawStyle = outlineStroke)
                    drawText(item.layout, color = item.color, topLeft = topLeft, drawStyle = Fill)
                }
            }

            // 2c. Terrain-Occluded (Behind Mountains / Below Horizon) Dashed Trajectories
            moonTrajectory?.occludedSegments?.forEach { seg ->
                drawPolyline(
                    points = seg,
                    color = colors.moonPath.copy(alpha = 0.42f),
                    strokeWidthPx = 2.0.dp.toPx(),
                    withOutline = true,
                    outlineAlpha = 0.30f,
                    pathEffect = occludedDashEffect,
                )
            }
            sunTrajectory?.occludedSegments?.forEach { seg ->
                drawPolyline(
                    points = seg,
                    color = GV_SUN_PATH_COLOR.copy(alpha = 0.44f),
                    strokeWidthPx = 2.2.dp.toPx(),
                    withOutline = true,
                    outlineAlpha = 0.32f,
                    pathEffect = occludedDashEffect,
                )
            }

            // 2d. Unoccluded (Above Real 3D Terrain Skyline) Vivid Solid Trajectories
            moonTrajectory?.visibleSegments?.forEach { seg ->
                drawPolyline(
                    points = seg,
                    color = colors.moonPath.copy(alpha = 0.94f),
                    strokeWidthPx = 2.8.dp.toPx(),
                    withOutline = true,
                    outlineAlpha = 0.62f,
                )
            }
            sunTrajectory?.visibleSegments?.forEach { seg ->
                drawPolyline(
                    points = seg,
                    color = GV_SUN_PATH_COLOR.copy(alpha = 0.96f),
                    strokeWidthPx = 3.2.dp.toPx(),
                    withOutline = true,
                    outlineAlpha = 0.66f,
                )
            }

            // 2e. Hourly Time Ticks & Labels (visible sky marks prioritized over terrain-occluded ones)
            val dotOutlineR = 4.2.dp.toPx()
            val dotFillR = 3.0.dp.toPx()
            val labelGapPx = 3.dp.toPx()
            val minLabelDistPx = 28.dp.toPx()
            val placedLabels = ArrayList<Offset>(48)

            fun drawHourlyMarks(marks: List<GroundViewHourlyMark>, fillColor: Color, drawOccludedPass: Boolean) {
                for (mark in marks) {
                    if (mark.isOccluded != drawOccludedPass) continue
                    val pt = projection.project(mark.point) ?: continue
                    if (!pt.isOnScreen) continue
                    val c = Offset(pt.x, pt.y)
                    val alpha = if (mark.isOccluded) 0.48f else 1f
                    drawCircle(GV_OUTLINE_COLOR.copy(alpha = alpha * 0.84f), radius = dotOutlineR, center = c)
                    drawCircle(fillColor.copy(alpha = alpha), radius = dotFillR, center = c)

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
                        drawText(
                            layout,
                            color = GV_OUTLINE_COLOR.copy(alpha = alpha * 0.84f),
                            topLeft = topLeft,
                            drawStyle = outlineStroke,
                        )
                        drawText(
                            layout,
                            color = fillColor.copy(alpha = alpha),
                            topLeft = topLeft,
                            drawStyle = Fill,
                        )
                    }
                }
            }

            // Draw unoccluded hours first so they never get culled by hidden behind-mountain marks
            sunTrajectory?.let { drawHourlyMarks(it.hourlyMarks, GV_SUN_TICK_FILL, drawOccludedPass = false) }
            moonTrajectory?.let { drawHourlyMarks(it.hourlyMarks, GV_MOON_TICK_FILL, drawOccludedPass = false) }
            sunTrajectory?.let { drawHourlyMarks(it.hourlyMarks, GV_SUN_TICK_FILL, drawOccludedPass = true) }
            moonTrajectory?.let { drawHourlyMarks(it.hourlyMarks, GV_MOON_TICK_FILL, drawOccludedPass = true) }

            // 2f. Horizon Rise/Set Event Markers (placed at true apparent rise/set altitudes)
            val eventDotOutlineR = 5.4.dp.toPx()
            val eventDotFillR = 4.dp.toPx()
            val placedEventLabels = ArrayList<Offset>(4)
            for (marker in horizonEventMarkers) {
                val pt = projection.projectSky(marker.azimuthDeg, marker.altitudeDeg) ?: continue
                if (!pt.isOnScreen) continue
                val c = Offset(pt.x, pt.y)
                drawCircle(GV_OUTLINE_COLOR, radius = eventDotOutlineR, center = c)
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
                    drawText(marker.layout, color = GV_OUTLINE_COLOR, topLeft = topLeft, drawStyle = outlineStroke)
                    drawText(marker.layout, color = marker.color, topLeft = topLeft, drawStyle = Fill)
                }
            }

            // 2f-bis. 5 Naked-Eye Planets (3D ground mode only, twilight/night & solar totality sky-gated, no trails)
            if (sourceMode == GroundViewSourceMode.TERRAIN_3D && planetMarkers.isNotEmpty()) {
                val effectivePlanetSunAlt = if (solarEclipseDim > 0.05f) {
                    currentSolarPosition.altitude - solarEclipseDim * (currentSolarPosition.altitude + 9.0).coerceAtLeast(0.0)
                } else {
                    currentSolarPosition.altitude
                }
                val placedPlanetLabels = ArrayList<Offset>(5)
                for (marker in planetMarkers) {
                    val isOccluded = activeTerrainMesh?.isOccludedByTerrain(
                        marker.azimuthDeg,
                        marker.altitudeDeg,
                    ) ?: false
                    val visAlpha = GroundViewCameraMath.planetVisibilityAlpha(
                        planetAltitudeDeg = marker.altitudeDeg,
                        visualMagnitude = marker.visualMagnitude,
                        sunAltitudeDeg = effectivePlanetSunAlt,
                        isOccludedByTerrain = isOccluded,
                    )
                    if (visAlpha <= 0.02f) continue

                    val pt = projection.project(marker.skyVec) ?: continue
                    if (!pt.isOnScreen) continue

                    // Magnitude-scaled star-like dot (Venus brightest, Saturn/Mercury smaller)
                    val magBoost = ((-marker.visualMagnitude + 1.8) / 6.2).coerceIn(0.0, 1.0).toFloat()
                    val dotRadiusPx = (2.3f + 1.9f * magBoost).dp.toPx()
                    val glowRadiusPx = dotRadiusPx * 3.1f
                    val center = Offset(pt.x, pt.y)

                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to marker.color.copy(alpha = 0.45f * visAlpha),
                            1f to Color.Transparent,
                            center = center,
                            radius = glowRadiusPx,
                        ),
                        radius = glowRadiusPx,
                        center = center,
                    )
                    drawCircle(
                        color = GV_OUTLINE_COLOR.copy(alpha = 0.72f * visAlpha),
                        radius = dotRadiusPx + 1.1.dp.toPx(),
                        center = center,
                    )
                    drawCircle(
                        color = marker.color.copy(alpha = visAlpha),
                        radius = dotRadiusPx,
                        center = center,
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.82f * visAlpha),
                        radius = dotRadiusPx * 0.46f,
                        center = center,
                    )

                    val layout = planetLabelLayouts[marker.planet] ?: continue
                    val labelX = pt.x + dotRadiusPx + 5.dp.toPx()
                    val labelY = pt.y - layout.size.height * 0.5f
                    val labelCenter = Offset(labelX + layout.size.width * 0.5f, pt.y)
                    val collides = placedPlanetLabels.any { prev ->
                        hypot(prev.x - labelCenter.x, prev.y - labelCenter.y) < 26.dp.toPx()
                    }
                    if (!collides) {
                        placedPlanetLabels.add(labelCenter)
                        val topLeft = Offset(labelX, labelY)
                        drawText(
                            layout,
                            color = GV_OUTLINE_COLOR.copy(alpha = 0.78f * visAlpha),
                            topLeft = topLeft,
                            drawStyle = outlineStroke,
                        )
                        drawText(
                            layout,
                            color = marker.color.copy(alpha = 0.92f * visAlpha),
                            topLeft = topLeft,
                            drawStyle = Fill,
                        )
                    }
                }
            }

            // 2g. Current Sun & Moon Discs (vivid when above apparent horizon/ridge, dimmed when below)
            val sunVec = Compass3DMath.skyToEnu(currentSolarPosition.azimuth, currentSolarPosition.altitude, 1f)
            val moonVec = Compass3DMath.skyToEnu(currentLunarPosition.azimuth, currentLunarPosition.altitude, 1f)
            val sunVisibleThreshold = GroundViewCameraMath.apparentHorizonThresholdDeg(
                azimuthDeg = currentSolarPosition.azimuth,
                fallbackHorizonAltDeg = sunHorizonAlt,
                terrainMesh = occlusionMeshForPaths,
                refractionHorizonDeg = SolarEphemeris.REFRACTION_HORIZON_DEG,
                semiDiameterDeg = sunSemiDiameterDeg,
            )
            val moonVisibleThreshold = GroundViewCameraMath.apparentHorizonThresholdDeg(
                azimuthDeg = currentLunarPosition.azimuth,
                fallbackHorizonAltDeg = moonHorizonAlt,
                terrainMesh = occlusionMeshForPaths,
                refractionHorizonDeg = LunarEphemeris.REFRACTION_HORIZON_DEG,
                semiDiameterDeg = moonSemiDiameterDeg,
            )
            val isSunVisible = currentSolarPosition.altitude >= sunVisibleThreshold
            val isMoonVisible = currentLunarPosition.altitude >= moonVisibleThreshold

            fun DrawScope.drawCelestialBody(
                vec: Vec3,
                isVisible: Boolean,
                glowColor: Color,
                drawer: DrawScope.(Float, Boolean) -> Unit,
            ) {
                val proj = projection.project(vec) ?: return
                if (proj.x < -80f || proj.x > w + 80f || proj.y < -80f || proj.y > h + 80f) return
                val iconSizePx = 34.dp.toPx()
                val center = Offset(proj.x, proj.y)
                if (isVisible) {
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
                } else {
                    drawCircle(
                        color = glowColor.copy(alpha = 0.45f),
                        radius = iconSizePx * 0.62f,
                        center = center,
                        style = Stroke(width = 1.2.dp.toPx(), pathEffect = occludedDashEffect),
                    )
                }
                translate(left = proj.x - iconSizePx * 0.5f, top = proj.y - iconSizePx * 0.5f) {
                    drawer(iconSizePx, !isVisible)
                }
            }

            // 2f-ter. Eclipse Contact Sky Markers (C1..C4 / P1..P4)
            if (eclipseMarkers.isNotEmpty()) {
                val isSolar = eclipseMarkers.first().isSolar
                val accent = if (isSolar) Color(0xFFFFCA28) else Color(0xFFFF7043)
                val peakCol = if (isSolar) Color(0xFFFFE082) else Color(0xFFFF5252)
                val placedEclipseLabels = ArrayList<Offset>(eclipseMarkers.size)
                for (marker in eclipseMarkers) {
                    val pt = projection.projectSky(marker.azimuthDeg, marker.altitudeDeg) ?: continue
                    if (!pt.isOnScreen) continue
                    val occluded = occlusionMeshForPaths?.isOccludedByTerrain(
                        marker.azimuthDeg,
                        marker.altitudeDeg,
                    ) ?: false
                    val alpha = if (occluded) 0.52f else 1f
                    val col = (if (marker.isPeak) peakCol else accent).copy(alpha = alpha)
                    val c = Offset(pt.x, pt.y)
                    val rOut = if (marker.isPeak) 5.8.dp.toPx() else 4.3.dp.toPx()
                    val rIn = if (marker.isPeak) 4.1.dp.toPx() else 2.8.dp.toPx()
                    drawCircle(GV_OUTLINE_COLOR.copy(alpha = alpha * 0.85f), radius = rOut, center = c)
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
                        drawText(layout, color = GV_OUTLINE_COLOR.copy(alpha = alpha * 0.85f), topLeft = topLeft, drawStyle = outlineStroke)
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
                        val ringColor = if (activeLunarEclipse.bloodMoonIntensity > 0.15) Color(0xFFFF7043) else colors.moonPath
                        drawCircle(
                            color = ringColor.copy(alpha = if (isMoonVisible) 0.75f else 0.45f),
                            radius = iconSizePx * 0.66f,
                            center = c,
                            style = Stroke(
                                width = 1.4.dp.toPx(),
                                pathEffect = if (isMoonVisible) null else occludedDashEffect,
                            ),
                        )
                        drawEclipsedMoonDisc(
                            center = c,
                            radiusPx = iconSizePx * 0.52f,
                            lunarState = activeLunarEclipse,
                            isDimmed = !isMoonVisible,
                            drawBloodGlow = isMoonVisible,
                            moonPhase = moonPhase,
                            applyRealLifeTilt = true,
                        )
                    }
                } else {
                    drawCelestialBody(moonVec, isMoonVisible, colors.moonPath, moonDrawer)
                }
            }

            if (activeSolarEclipse != null) {
                val sunProj = projection.project(sunVec)
                if (sunProj != null && sunProj.x >= -80f && sunProj.x <= w + 80f && sunProj.y >= -80f && sunProj.y <= h + 80f) {
                    val iconSizePx = 38.dp.toPx()
                    val c = Offset(sunProj.x, sunProj.y)
                    if (!isSunVisible) {
                        drawCircle(
                            color = GV_SUN_PATH_COLOR.copy(alpha = 0.45f),
                            radius = iconSizePx * 0.66f,
                            center = c,
                            style = Stroke(width = 1.2.dp.toPx(), pathEffect = occludedDashEffect),
                        )
                    }
                    drawEclipsedSunDisc(
                        center = c,
                        radiusPx = iconSizePx * 0.54f,
                        solarState = activeSolarEclipse,
                        sunColor = colors.sun,
                        isDimmed = !isSunVisible,
                        drawCorona = isSunVisible,
                    )
                }
            } else {
                drawCelestialBody(sunVec, isSunVisible, GV_SUN_PATH_COLOR, sunDrawer)
            }

            // 2h. Off-Screen Directional Edge Pointers
            val safeLeft = sideSafePx
            val safeRight = (w - sideSafePx).coerceAtLeast(safeLeft + 1f)
            val safeTop = topSafePx
            val safeBottom = (h - bottomSafePx).coerceAtLeast(safeTop + 1f)

            fun DrawScope.drawEdgePointer(
                indicator: ArEdgeIndicator,
                accentColor: Color,
                isVisible: Boolean,
                drawer: DrawScope.(Float, Boolean) -> Unit,
            ) {
                val badgeRadius = 18.dp.toPx()
                val center = Offset(indicator.x, indicator.y)
                val alpha = if (isVisible) 1f else 0.62f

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
                    drawPath(arrowPath, GV_OUTLINE_COLOR.copy(alpha = alpha), style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
                    drawPath(arrowPath, accentColor.copy(alpha = alpha), style = Fill)
                }

                val iconPx = 20.dp.toPx()
                translate(left = center.x - iconPx * 0.5f, top = center.y - iconPx * 0.5f) {
                    drawer(iconPx, !isVisible)
                }
            }

            projection.computeEdgeIndicator(moonVec, safeLeft, safeTop, safeRight, safeBottom)?.let { ind ->
                drawEdgePointer(ind, colors.moonPath, isMoonVisible, moonDrawer)
            }
            projection.computeEdgeIndicator(sunVec, safeLeft, safeTop, safeRight, safeBottom)?.let { ind ->
                drawEdgePointer(ind, GV_SUN_PATH_COLOR, isSunVisible, sunDrawer)
            }

            // 2i. Minimalist Center Optical Reticle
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

        // 3. Top Live Telemetry & Lens Focal-Length Pill
        val cardinal = Compass3DMath.azimuthToCardinal16(cameraAim.azimuthDeg)
        val aimText = String.format(
            locale,
            "%03d° %s · %+d°",
            cameraAim.azimuthDeg.roundToInt() % 360,
            cardinal,
            cameraAim.altitudeDeg.roundToInt(),
        )
        val elevationAslLabel = if (isShowingStreetPanorama) {
            "${selectedStreetItem.provider.displayName} ${if (selectedStreetItem.isPano) "360°" else "Photo"}"
        } else {
            activeTerrainMesh?.let { mesh ->
                val totalAsl = (mesh.observerGroundAslM + eyeElevRelM).roundToInt()
                "${totalAsl}m ASL"
            } ?: if (terrainLoadFailed) "Flat horizon" else "3D DEM"
        }
        val isTopSpinnerActive = when (sourceMode) {
            GroundViewSourceMode.TERRAIN_3D -> isLoadingTerrain
            GroundViewSourceMode.STREET_PHOTOS -> isLoadingStreetList || isLoadingStreetPhoto
        }
        val focalMm = GroundViewCameraMath.equivalentFocalLengthMm(activeFov)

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
                    if (isTopSpinnerActive) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp),
                        )
                    } else if (isViewLocked) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_lock),
                            contentDescription = "View locked",
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(13.dp),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isCompassFollow && sensorState?.accuracy?.needsAttention == true ->
                                            MaterialColors.Amber600
                                        isCompassFollow -> MaterialColors.Red400
                                        activeTerrainMesh?.isHighResNear == true -> Color(0xFF4CAF50)
                                        else -> MaterialTheme.colorScheme.primary
                                    },
                                ),
                        )
                    }
                    Text(
                        text = aimText,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = elevationAslLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            AnimatedVisibility(
                visible = abs(zoomRatio - 1f) >= 0.05f,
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
                        text = "${focalMm}mm",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(enabled = !isViewLocked, role = Role.Button) { zoomRatio = 1f }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            AnimatedVisibility(
                visible = terrainLoadFailed && activeTerrainMesh == null,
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
                    Text(
                        text = "Retry DEM",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(role = Role.Button) { reloadNonce++ }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // 4. Bottom-Left Compact 3D Ground View Control Rail (symmetrical to GPS/Calibrate on right)
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.Start,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(
                    start = 16.dp,
                    bottom = 12.dp + bottomDockHeight,
                ),
        ) {
            // Aim Sun quick snap
            GroundViewIconFab(
                iconRes = R.drawable.ic_wb_sunny_filled,
                contentDesc = "Aim camera at Sun",
                tint = colors.sunPath.copy(alpha = if (isViewLocked) 0.42f else 1f),
                containerColor = surfaceContainerLow.copy(alpha = 0.92f),
                borderColor = outlineVariant.copy(alpha = 0.55f),
                onClick = {
                    animateAimTo(currentSolarPosition.azimuth, currentSolarPosition.altitude)
                },
            )

            // Aim Moon quick snap
            GroundViewIconFab(
                iconRes = R.drawable.ic_moon_stars_filled,
                contentDesc = "Aim camera at Moon",
                tint = colors.moonPath.copy(alpha = if (isViewLocked) 0.42f else 1f),
                containerColor = surfaceContainerLow.copy(alpha = 0.92f),
                borderColor = outlineVariant.copy(alpha = 0.55f),
                onClick = {
                    animateAimTo(currentLunarPosition.azimuth, currentLunarPosition.altitude)
                },
            )

            // Eye Height preset cycle (+2m / +15m / +100m / +500m)
            Surface(
                shape = CircleShape,
                color = if (eyeHeightIndex > 0) {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.94f)
                } else {
                    surfaceContainerLow.copy(alpha = 0.92f)
                },
                contentColor = if (eyeHeightIndex > 0) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                border = BorderStroke(1.dp, outlineVariant.copy(alpha = 0.55f)),
                tonalElevation = 0.dp,
                shadowElevation = 6.dp,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .semantics { contentDescription = "Cycle eye height above ground" }
                        .clickable(role = Role.Button) {
                            eyeHeightIndex = (eyeHeightIndex + 1) % GV_EYE_HEIGHT_PRESETS_M.size
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_altitude),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "+${eyeHeightMeters.roundToInt()}m",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            // Move viewpoint on live 2D map (with live 3D skyline preview above)
            GroundViewIconFab(
                iconRes = R.drawable.ic_map_filled,
                contentDesc = "Move viewpoint on map",
                tint = if (showMapPickerSheet) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                containerColor = if (showMapPickerSheet) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.96f)
                } else {
                    surfaceContainerLow.copy(alpha = 0.92f)
                },
                borderColor = outlineVariant.copy(alpha = 0.55f),
                onClick = {
                    if (isViewLocked) isViewLocked = false
                    showMapPickerSheet = true
                },
            )

            // Lock / Unlock camera framing & position
            GroundViewIconFab(
                iconRes = if (isViewLocked) R.drawable.ic_lock else R.drawable.ic_lock_open,
                contentDesc = if (isViewLocked) "Unlock ground view" else "Lock ground view",
                tint = if (isViewLocked) {
                    MaterialTheme.colorScheme.onTertiaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                containerColor = if (isViewLocked) {
                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.96f)
                } else {
                    surfaceContainerLow.copy(alpha = 0.92f)
                },
                borderColor = outlineVariant.copy(alpha = 0.55f),
                onClick = {
                    if (!isViewLocked) {
                        aimAnimJob?.cancel()
                        flightAnimJob?.cancel()
                        if (isCompassFollow) {
                            yawDeg = latestCameraAim.azimuthDeg
                            pitchDeg = latestCameraAim.altitudeDeg.coerceIn(
                                GroundViewCameraMath.MIN_PITCH_DEG,
                                GroundViewCameraMath.MAX_PITCH_DEG,
                            )
                            onToggleCompassFollow(false)
                        }
                        showMapPickerSheet = false
                        isViewLocked = true
                    } else {
                        isViewLocked = false
                    }
                },
            )

            // Live Compass / Gyro Follow toggle
            GroundViewIconFab(
                iconRes = R.drawable.ic_explore_filled,
                contentDesc = if (isCompassFollow) "Disable live compass follow" else "Enable live compass follow",
                tint = if (isCompassFollow && !isViewLocked) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = if (isViewLocked) 0.42f else 1f)
                },
                containerColor = if (isCompassFollow && !isViewLocked) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.96f)
                } else {
                    surfaceContainerLow.copy(alpha = 0.92f)
                },
                borderColor = outlineVariant.copy(alpha = 0.55f),
                onClick = {
                    if (isViewLocked) isViewLocked = false
                    if (isCompassFollow) {
                        yawDeg = latestCameraAim.azimuthDeg
                        pitchDeg = latestCameraAim.altitudeDeg.coerceIn(
                            GroundViewCameraMath.MIN_PITCH_DEG,
                            GroundViewCameraMath.MAX_PITCH_DEG,
                        )
                    }
                    onToggleCompassFollow(!isCompassFollow)
                },
            )
        }

        // 5. Bottom-Center Mode Switch (3D Terrain [default] vs Panoramax / Mapillary Street Imagery)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp + bottomDockHeight),
        ) {
            AnimatedVisibility(
                visible = sourceMode == GroundViewSourceMode.STREET_PHOTOS,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(150)),
            ) {
                StreetImageryStatusCard(
                    isLoadingList = isLoadingStreetList,
                    isLoadingPhoto = isLoadingStreetPhoto,
                    errorMessage = streetError,
                    photoErrorMessage = streetPhotoError,
                    sourcePreference = streetSourcePreference,
                    panoramaxCount = panoramaxCount,
                    mapillaryCount = mapillaryCount,
                    candidates = rankedStreetCandidates,
                    selectedIndex = selectedStreetIndex,
                    searchRadiusMeters = streetSearchRadiusM,
                    surfaceColor = surfaceContainerLow.copy(alpha = 0.94f),
                    borderColor = outlineVariant.copy(alpha = 0.55f),
                    onSelectSourcePreference = { pref ->
                        if (pref != streetSourcePreference) {
                            streetSourcePreference = pref
                            selectedStreetIndex = 0
                            streetPhotoError = null
                        }
                    },
                    onSelectIndex = { idx -> selectedStreetIndex = idx },
                    onExpandRadius = {
                        streetSearchRadiusM = 450
                        streetReloadNonce++
                    },
                    onRetry = { streetReloadNonce++ },
                )
            }

            GroundViewSourceTogglePill(
                mode = sourceMode,
                onSelectMode = { sourceMode = it },
                surfaceColor = surfaceContainerLow.copy(alpha = 0.92f),
                borderColor = outlineVariant.copy(alpha = 0.55f),
            )
        }
    }

    if (showMapPickerSheet) {
        GroundViewLocationPickerSheet(
            location = location,
            cameraAzimuthDeg = cameraAim.azimuthDeg,
            horizontalFovDeg = activeFov.horizontalFovDeg,
            onPreviewLatLng = { lat, lng ->
                flightAnimJob?.cancel()
                glideLatLng = lat to lng
            },
            onCommitLatLng = { lat, lng ->
                onMapCenterSettled(
                    location.copy(
                        latitude = lat,
                        longitude = lng,
                        locationName = null,
                        timezoneId = null,
                    ),
                )
            },
            onDismiss = {
                showMapPickerSheet = false
                if (flightAnimJob?.isActive != true) {
                    glideLatLng = null
                }
            },
        )
    }

    if (showCalibrationSheet && isCompassFollow && sensorState != null) {
        CompassCalibrationBottomSheet(
            sensorState = sensorState,
            useTrueNorth = useTrueNorth,
            onToggleTrueNorth = onToggleTrueNorth,
            onRecalibrate = { sensorState.recalibrate() },
            onDismiss = onDismissCalibrationSheet,
            title = "Calibrate Ground View Compass",
        )
    }
}

/**
 * Translucent-scrim live Map Picker bottom sheet (separate Window -> zero SurfaceView conflict
 * with [GLSurfaceView]). Panning the map glides the 3D Ground View above in real time and
 * displays a live directional viewing cone matching the camera's azimuth and lens FOV.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GroundViewLocationPickerSheet(
    location: Coordinates,
    cameraAzimuthDeg: Float,
    horizontalFovDeg: Float,
    onPreviewLatLng: (Double, Double) -> Unit,
    onCommitLatLng: (Double, Double) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val locale = LocalLocale.current.platformLocale
    val isDarkTheme = isSystemInDarkTheme()
    val primaryColor = MaterialTheme.colorScheme.primary
    var useSatellite by remember { mutableStateOf(false) }

    val initialTarget = remember {
        LatLng(location.latitude.coerceIn(-84.9, 84.9), location.longitude)
    }
    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(initialTarget, 12.5f)
    }

    var isProgrammaticMove by remember { mutableStateOf(false) }
    var hasUserGesture by remember { mutableStateOf(false) }
    val latestLocation by rememberUpdatedState(location)
    val latestOnPreview by rememberUpdatedState(onPreviewLatLng)
    val latestOnCommit by rememberUpdatedState(onCommitLatLng)

    // Live 60 FPS preview while panning the map + debounced commit when finger settles
    LaunchedEffect(cameraPositionState.position.target) {
        val target = cameraPositionState.position.target
        if (hasUserGesture && !isProgrammaticMove) {
            latestOnPreview(target.latitude, target.longitude)
        }
    }

    LaunchedEffect(cameraPositionState.isMoving) {
        if (cameraPositionState.isMoving) {
            if (!isProgrammaticMove &&
                cameraPositionState.cameraMoveStartedReason == CameraMoveStartedReason.GESTURE
            ) {
                hasUserGesture = true
            }
        } else if (hasUserGesture && !isProgrammaticMove) {
            delay(280)
            if (isProgrammaticMove || !hasUserGesture) return@LaunchedEffect
            hasUserGesture = false
            val target = cameraPositionState.position.target
            val oldTarget = LatLng(latestLocation.latitude, latestLocation.longitude)
            if (SphericalUtil.computeDistanceBetween(oldTarget, target) > 8.0) {
                latestOnCommit(target.latitude, target.longitude)
            }
        }
    }

    // Keep map synced if user taps the GPS button while sheet is open
    LaunchedEffect(location.latitude, location.longitude) {
        if (hasUserGesture) return@LaunchedEffect
        val newTarget = LatLng(location.latitude.coerceIn(-84.9, 84.9), location.longitude)
        if (SphericalUtil.computeDistanceBetween(cameraPositionState.position.target, newTarget) > 15.0) {
            isProgrammaticMove = true
            try {
                cameraPositionState.animate(
                    CameraUpdateFactory.newLatLng(newTarget),
                    durationMs = 260,
                )
            } finally {
                isProgrammaticMove = false
            }
        }
    }

    val currentTarget = cameraPositionState.position.target
    val coordLabel = String.format(
        locale,
        "%.4f°, %.4f°",
        currentTarget.latitude,
        currentTarget.longitude,
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetGesturesEnabled = false,
        scrimColor = Color.Transparent,
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.96f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(top = 14.dp, bottom = 14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Move Viewpoint",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "$coordLabel · Double-tap 3D terrain to fly",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                FilledTonalButton(onClick = onDismiss) {
                    Text("Done")
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Surface(
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp),
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    GoogleMap(
                        modifier = Modifier.fillMaxSize(),
                        cameraPositionState = cameraPositionState,
                        googleMapOptionsFactory = {
                            GoogleMapOptions().mapColorScheme(
                                if (isDarkTheme) MapColorScheme.DARK else MapColorScheme.LIGHT,
                            )
                        },
                        properties = MapProperties(
                            mapType = if (useSatellite) MapType.HYBRID else MapType.TERRAIN,
                        ),
                        uiSettings = MapUiSettings(
                            compassEnabled = false,
                            zoomControlsEnabled = false,
                            myLocationButtonEnabled = false,
                            mapToolbarEnabled = false,
                            tiltGesturesEnabled = false,
                            rotationGesturesEnabled = false,
                        ),
                    )

                    // Center observer pin + live Ground View directional FOV cone
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val cx = size.width * 0.5f
                        val cy = size.height * 0.5f
                        val coneRadius = 56.dp.toPx()
                        val sweep = horizontalFovDeg.coerceIn(18f, 110f)
                        // Canvas 0° is East (+X); North is -90°, clockwise = +azimuth
                        val startAngle = cameraAzimuthDeg - 90f - sweep * 0.5f

                        drawArc(
                            brush = Brush.radialGradient(
                                0f to primaryColor.copy(alpha = 0.48f),
                                1f to primaryColor.copy(alpha = 0.04f),
                                center = Offset(cx, cy),
                                radius = coneRadius,
                            ),
                            startAngle = startAngle,
                            sweepAngle = sweep,
                            useCenter = true,
                            topLeft = Offset(cx - coneRadius, cy - coneRadius),
                            size = Size(coneRadius * 2f, coneRadius * 2f),
                        )

                        // Center observer dot
                        drawCircle(
                            color = Color.Black.copy(alpha = 0.45f),
                            radius = 9.dp.toPx(),
                            center = Offset(cx, cy),
                        )
                        drawCircle(
                            color = Color.White,
                            radius = 7.dp.toPx(),
                            center = Offset(cx, cy),
                        )
                        drawCircle(
                            color = primaryColor,
                            radius = 4.8.dp.toPx(),
                            center = Offset(cx, cy),
                        )
                    }

                    // Terrain / Satellite toggle neatly inside the top-right corner of the map card
                    Surface(
                        shape = CircleShape,
                        color = if (useSatellite) {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.94f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.92f)
                        },
                        contentColor = if (useSatellite) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp),
                    ) {
                        Text(
                            text = if (useSatellite) "Satellite" else "Terrain",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(role = Role.Button) { useSatellite = !useSatellite }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StreetImageryStatusCard(
    isLoadingList: Boolean,
    isLoadingPhoto: Boolean,
    errorMessage: String?,
    photoErrorMessage: String?,
    sourcePreference: StreetImagerySourcePreference,
    panoramaxCount: Int,
    mapillaryCount: Int,
    candidates: List<StreetImageryItem>,
    selectedIndex: Int,
    searchRadiusMeters: Int,
    surfaceColor: Color,
    borderColor: Color,
    onSelectSourcePreference: (StreetImagerySourcePreference) -> Unit,
    onSelectIndex: (Int) -> Unit,
    onExpandRadius: () -> Unit,
    onRetry: () -> Unit,
) {
    val totalAvailable = panoramaxCount + mapillaryCount

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = surfaceColor,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 6.dp,
        modifier = Modifier.widthIn(min = 196.dp, max = 256.dp),
    ) {
        when {
            isLoadingList -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Searching street imagery…",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            errorMessage != null -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(role = Role.Button, onClick = onRetry)
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Retry street imagery",
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "Retry",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            totalAvailable == 0 -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = "No street imagery within ${searchRadiusMeters}m",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (searchRadiusMeters < 450) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            Text(
                                text = "Expand search (450m)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button, onClick = onExpandRadius)
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    } else {
                        Text(
                            text = "Move pin onto a road via Map button",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            else -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .width(244.dp)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    // Provider selector row: Auto (geo-optimal default) / Panoramax / Mapillary
                    // Weighted fixed slots + constant SemiBold weight prevent any horizontal wobble
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        StreetProviderChip(
                            label = "Auto",
                            selected = sourcePreference == StreetImagerySourcePreference.AUTO,
                            enabled = true,
                            onClick = { onSelectSourcePreference(StreetImagerySourcePreference.AUTO) },
                            modifier = Modifier.weight(0.76f),
                        )
                        StreetProviderChip(
                            label = "Panoramax",
                            selected = sourcePreference == StreetImagerySourcePreference.PANORAMAX,
                            enabled = panoramaxCount > 0,
                            onClick = { onSelectSourcePreference(StreetImagerySourcePreference.PANORAMAX) },
                            modifier = Modifier.weight(1.22f),
                        )
                        StreetProviderChip(
                            label = "Mapillary",
                            selected = sourcePreference == StreetImagerySourcePreference.MAPILLARY,
                            enabled = mapillaryCount > 0,
                            onClick = { onSelectSourcePreference(StreetImagerySourcePreference.MAPILLARY) },
                            modifier = Modifier.weight(1.02f),
                        )
                    }

                    if (candidates.isEmpty()) {
                        // Selected provider has 0 captures here, while the other provider does
                        val fallbackPref = if (panoramaxCount > 0) {
                            StreetImagerySourcePreference.PANORAMAX
                        } else {
                            StreetImagerySourcePreference.MAPILLARY
                        }
                        val fallbackCount = if (panoramaxCount > 0) panoramaxCount else mapillaryCount
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(top = 2.dp, bottom = 2.dp),
                        ) {
                            Text(
                                text = "None on ${sourcePreference.displayName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            ) {
                                Text(
                                    text = "Use ${fallbackPref.displayName} ($fallbackCount)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable(role = Role.Button) {
                                            onSelectSourcePreference(fallbackPref)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    } else {
                        val item = candidates.getOrNull(selectedIndex) ?: candidates.first()
                        val captureYm = item.capturedAt?.take(7)
                        val metaSummary = buildString {
                            append(item.provider.displayName)
                            append(" · ")
                            append(if (item.isPano) "360°" else "Photo")
                            append(" · ")
                            append("${item.distanceMeters.roundToInt()}m")
                        }
                        val subLine = when {
                            isLoadingPhoto -> "Loading panorama…"
                            photoErrorMessage != null -> photoErrorMessage
                            captureYm != null -> "$captureYm · ${item.attribution}"
                            else -> item.attribution
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (candidates.size > 1) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .semantics { contentDescription = "Previous street image" }
                                        .clickable(role = Role.Button) {
                                            val prev = if (selectedIndex <= 0) candidates.lastIndex else selectedIndex - 1
                                            onSelectIndex(prev)
                                        },
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = if (candidates.size > 1) 2.dp else 6.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Text(
                                        text = metaSummary,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (candidates.size > 1) {
                                        Text(
                                            text = "${selectedIndex + 1}/${candidates.size}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = if (photoErrorMessage != null) {
                                        Modifier
                                            .clip(CircleShape)
                                            .clickable(role = Role.Button, onClick = onRetry)
                                    } else {
                                        Modifier
                                    },
                                ) {
                                    if (isLoadingPhoto) {
                                        CircularProgressIndicator(
                                            strokeWidth = 1.6.dp,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(10.dp),
                                        )
                                    }
                                    Text(
                                        text = if (photoErrorMessage != null) "$subLine · Tap to retry" else subLine,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            if (candidates.size > 1) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .semantics { contentDescription = "Next street image" }
                                        .clickable(role = Role.Button) {
                                            val next = (selectedIndex + 1) % candidates.size
                                            onSelectIndex(next)
                                        },
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StreetProviderChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgColor = when {
        selected -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = if (enabled) 0.55f else 0.25f)
    }
    val fgColor = when {
        selected -> MaterialTheme.colorScheme.onSecondaryContainer
        enabled -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(CircleShape)
            .background(bgColor)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = fgColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
    }
}

@Composable
private fun GroundViewSourceTogglePill(
    mode: GroundViewSourceMode,
    onSelectMode: (GroundViewSourceMode) -> Unit,
    surfaceColor: Color,
    borderColor: Color,
) {
    Surface(
        shape = CircleShape,
        color = surfaceColor,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 6.dp,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(3.dp),
        ) {
            GroundViewModeSegment(
                label = "3D",
                iconRes = R.drawable.ic_landscape_filled,
                selected = mode == GroundViewSourceMode.TERRAIN_3D,
                onClick = { onSelectMode(GroundViewSourceMode.TERRAIN_3D) },
            )
            GroundViewModeSegment(
                label = "Street",
                iconRes = R.drawable.ic_streetview_filled,
                selected = mode == GroundViewSourceMode.STREET_PHOTOS,
                onClick = { onSelectMode(GroundViewSourceMode.STREET_PHOTOS) },
            )
        }
    }
}

@Composable
private fun GroundViewModeSegment(
    label: String,
    iconRes: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bgColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    val fgColor = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        modifier = Modifier
            .width(88.dp)
            .clip(CircleShape)
            .background(bgColor)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 7.dp),
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = null,
            tint = fgColor,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            color = fgColor,
        )
    }
}

@Composable
private fun GroundViewIconFab(
    iconRes: Int,
    contentDesc: String,
    tint: Color,
    containerColor: Color,
    borderColor: Color,
    onClick: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 6.dp,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .semantics { contentDescription = contentDesc }
                .clickable(role = Role.Button, onClick = onClick),
        ) {
            Icon(
                painter = painterResource(id = iconRes),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

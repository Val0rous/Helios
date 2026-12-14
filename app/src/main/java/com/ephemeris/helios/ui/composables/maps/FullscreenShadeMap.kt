package com.ephemeris.helios.ui.composables.maps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ephemeris.helios.data.MapboxTokenRepository
import com.ephemeris.helios.data.MapboxTokenState
import com.ephemeris.helios.ui.composables.LocalBottomDockHeight
import com.ephemeris.helios.utils.calc.EclipseEphemeris.InstantEclipseState
import com.ephemeris.helios.utils.calc.LunarEphemeris
import com.ephemeris.helios.utils.calc.SolarEphemeris
import com.ephemeris.helios.utils.location.Coordinates
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.SphericalUtil
import com.mapbox.android.gestures.MoveGestureDetector
import com.mapbox.bindgen.Value
import com.mapbox.common.Cancelable
import com.mapbox.common.MapboxOptions
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.CanonicalTileID
import com.mapbox.maps.CustomRasterSourceClient
import com.mapbox.maps.CustomRasterSourceTileData
import com.mapbox.maps.CustomRasterSourceTileStatus
import com.mapbox.maps.CustomRasterSourceTileStatusChangedCallback
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.MapView
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.SourceQueryOptions
import com.mapbox.maps.Style
import com.mapbox.maps.extension.compose.MapEffect
import com.mapbox.maps.extension.compose.MapboxMap
import com.mapbox.maps.extension.compose.animation.viewport.rememberMapViewportState
import com.mapbox.maps.extension.style.expressions.generated.Expression.Companion.eq
import com.mapbox.maps.extension.style.expressions.generated.Expression.Companion.get
import com.mapbox.maps.extension.style.expressions.generated.Expression.Companion.literal
import com.mapbox.maps.extension.style.layers.addLayer
import com.mapbox.maps.extension.style.layers.customLayer
import com.mapbox.maps.extension.style.layers.generated.fillLayer
import com.mapbox.maps.extension.style.layers.generated.hillshadeLayer
import com.mapbox.maps.extension.style.layers.generated.rasterLayer
import com.mapbox.maps.extension.style.layers.properties.generated.ProjectionName
import com.mapbox.maps.extension.style.layers.properties.generated.RasterResampling
import com.mapbox.maps.extension.style.light.generated.ambientLight
import com.mapbox.maps.extension.style.light.generated.directionalLight
import com.mapbox.maps.extension.style.light.setLight
import com.mapbox.maps.extension.style.projection.generated.projection
import com.mapbox.maps.extension.style.projection.generated.setProjection
import com.mapbox.maps.extension.style.sources.addSource
import com.mapbox.maps.extension.style.sources.customRasterSource
import com.mapbox.maps.extension.style.sources.generated.ImageSource
import com.mapbox.maps.extension.style.sources.generated.imageSource
import com.mapbox.maps.extension.style.sources.generated.rasterDemSource
import com.mapbox.maps.extension.style.sources.getSourceAs
import com.mapbox.maps.extension.style.sources.updateImage
import com.mapbox.maps.extension.style.terrain.generated.setTerrain
import com.mapbox.maps.extension.style.terrain.generated.terrain
import com.mapbox.maps.extension.style.types.transitionOptions
import com.mapbox.maps.plugin.gestures.OnMoveListener
import com.mapbox.maps.plugin.gestures.gestures
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

private const val DEM_SOURCE_ID = "mapbox-dem"
private const val HILLSHADE_LAYER_ID = "mountain-shading"
private const val TERRAIN_SHADOW_SOURCE_ID = "helios-terrain-shadow-source"
private const val TERRAIN_SHADOW_LAYER_ID = "helios-terrain-shadow-layer"
private const val BUILDING_SHADOW_SOURCE_ID = "helios-building-shadow-source"
private const val BUILDING_SHADOW_LAYER_ID = "helios-building-shadow-layer"
private const val BUILDING_SOURCE_KEEPALIVE_LAYER_ID = "helios-building-source-keepalive"
private const val BUILDINGS_LAYER_ID = "3d-buildings"
private const val AMBIENT_LIGHT_ID = "helios-ambient"
private const val DIRECTIONAL_LIGHT_ID = "helios-sun"
private const val TERRAIN_EXAGGERATION = 1.2

@OptIn(MapboxExperimental::class)
@Suppress("MapboxMapComposable")
@Composable
fun FullscreenShadeMap(
    location: Coordinates,
    currentSolarPosition: SolarEphemeris.SolarPosition,
    currentLunarPosition: LunarEphemeris.LunarPosition? = null,
    moonIlluminationFraction: Double = 0.0,
    eclipseState: InstantEclipseState? = null,
    topContentPadding: Dp = 0.dp,
    onMapCenterSettled: (Coordinates) -> Unit,
    modifier: Modifier = Modifier,
) {
    val mapboxTokenRepository: MapboxTokenRepository = koinInject()
    val tokenState by mapboxTokenRepository.tokenState.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val bottomDockHeight = LocalBottomDockHeight.current

    // Mint/refresh a 1-hour temporary Mapbox tk.* token via Helios Cloudflare Worker
    LaunchedEffect(Unit) {
        mapboxTokenRepository.ensureValidToken()
    }

    // Keep MapboxOptions.accessToken fresh while ShadeMap stays open across token expiry
    val readyToken = tokenState as? MapboxTokenState.Ready
    LaunchedEffect(readyToken?.expiresAtEpochMs) {
        val state = readyToken ?: return@LaunchedEffect
        MapboxOptions.accessToken = state.token
        if (state.expiresAtEpochMs != Long.MAX_VALUE) {
            val delayMs = (state.expiresAtEpochMs - System.currentTimeMillis() - 5 * 60 * 1000L)
                .coerceAtLeast(30_000L)
            delay(delayMs)
            mapboxTokenRepository.ensureValidToken(forceRefresh = true)
        }
    }

    if (readyToken == null) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            when (val state = tokenState) {
                is MapboxTokenState.Error -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp),
                ) {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Button(
                        onClick = {
                            coroutineScope.launch {
                                mapboxTokenRepository.ensureValidToken(forceRefresh = true)
                            }
                        },
                    ) {
                        Text("Retry")
                    }
                }
                else -> CircularProgressIndicator()
            }
        }
        return
    }

    MapboxOptions.accessToken = readyToken.token

    val topPadPx = with(density) { topContentPadding.toPx().toDouble() }
    val bottomPadPx = with(density) { bottomDockHeight.toPx().toDouble() }
    var mapSizePx by remember { mutableStateOf(IntSize.Zero) }

    val initialPolar = PolarProjectionMath.isPolarLatitude(location.latitude)
    val useGlobeProjection = PolarProjectionMath.isNearPolarLatitude(location.latitude)

    // Initial Camera Setup (use Globe-friendly overview zoom at polar latitudes beyond ±85°)
    val mapViewportState = rememberMapViewportState {
        setCameraOptions {
            center(Point.fromLngLat(location.longitude, location.latitude))
            zoom(if (initialPolar) 3.2 else 16.0)
            pitch(if (initialPolar) 0.0 else 60.0)
            bearing(0.0)
            padding(EdgeInsets(topPadPx, 0.0, bottomPadPx, 0.0))
        }
    }

    val latestLocation by rememberUpdatedState(location)
    val latestSolarPosition by rememberUpdatedState(currentSolarPosition)
    val latestLunarPosition by rememberUpdatedState(currentLunarPosition)
    val latestMoonIllumination by rememberUpdatedState(moonIlluminationFraction)
    val latestEclipseState by rememberUpdatedState(eclipseState)
    var isProgrammaticMove by remember { mutableStateOf(false) }
    var hasUserPanGesture by remember { mutableStateOf(false) }
    var wasPolar by remember { mutableStateOf(initialPolar) }

    // Shadow engines & active state (shared provider preserves RAM + disk DEM caches across visits)
    val appCacheDir = LocalContext.current.applicationContext.cacheDir
    val engineScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    val terrainShadowProvider = remember(appCacheDir) { TerrainShadowTileProvider.getShared(appCacheDir) }
    val buildingShadowRenderer = remember { BuildingShadowRenderer() }
    val buildingShadowLayerHost = remember(terrainShadowProvider) {
        MapboxBuildingShadowLayerHost(
            terrainShadowProvider = terrainShadowProvider,
            terrainExaggeration = TERRAIN_EXAGGERATION,
        )
    }
    val activeTerrainTiles = remember { ConcurrentHashMap<CanonicalTileID, CustomRasterSourceTileStatus>() }
    val pendingTileJobs = remember { ConcurrentHashMap<CanonicalTileID, Job>() }

    var mapViewRef by remember { mutableStateOf<MapView?>(null) }
    var moveListenerRef by remember { mutableStateOf<OnMoveListener?>(null) }
    var appliedProjection by remember { mutableStateOf<ProjectionName?>(null) }
    var styleReadyVersion by remember { mutableIntStateOf(0) }
    var cachedBuildings by remember { mutableStateOf<List<BuildingFootprint>>(emptyList()) }
    var cachedBuildingBounds by remember { mutableStateOf<GeoBounds?>(null) }
    var buildingsVersion by remember { mutableIntStateOf(0) }
    var lastTerrainLightAz by remember { mutableDoubleStateOf(Double.NaN) }
    var lastTerrainLightAlt by remember { mutableDoubleStateOf(Double.NaN) }
    var lastTerrainWasLunar by remember { mutableStateOf(false) }
    var lastTerrainHadShadow by remember { mutableStateOf(false) }
    var mapIdleCancelable by remember { mutableStateOf<Cancelable?>(null) }
    var queryBuildingsCancelable by remember { mutableStateOf<Cancelable?>(null) }

    fun syncProjectionIfNeeded(style: Style?, wantGlobe: Boolean) {
        if (style == null || !style.isValid()) return
        val desired = if (wantGlobe) ProjectionName.GLOBE else ProjectionName.MERCATOR
        if (appliedProjection != desired) {
            style.setProjection(projection(desired))
            appliedProjection = desired
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            moveListenerRef?.let { listener ->
                mapViewRef?.gestures?.removeOnMoveListener(listener)
            }
            moveListenerRef = null
            mapIdleCancelable?.cancel()
            queryBuildingsCancelable?.cancel()
            engineScope.cancel()
            activeTerrainTiles.clear()
            pendingTileJobs.clear()
            buildingShadowRenderer.dispose()
        }
    }

    // --- TWO-WAY BINDING: MAP TO VIEWMODEL ---
    // Only commit camera center updates after an actual user pan gesture so Mapbox's Mercator
    // latitude clamp (±85.05°) never overwrites polar coordinates.
    LaunchedEffect(mapViewportState.cameraState?.center) {
        if (isProgrammaticMove || !hasUserPanGesture) return@LaunchedEffect
        delay(500)
        if (isProgrammaticMove || !hasUserPanGesture) return@LaunchedEffect
        hasUserPanGesture = false
        val center = mapViewportState.cameraState?.center ?: return@LaunchedEffect
        val newTarget = LatLng(center.latitude(), center.longitude())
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

    // --- TWO-WAY BINDING: VIEWMODEL TO MAP ---
    LaunchedEffect(location.latitude, location.longitude) {
        val nowPolar = PolarProjectionMath.isPolarLatitude(location.latitude)
        val wantGlobe = PolarProjectionMath.isNearPolarLatitude(location.latitude)
        val center = mapViewportState.cameraState?.center
        val currentZoom = mapViewportState.cameraState?.zoom ?: 16.0
        val currentTarget = if (center != null) LatLng(center.latitude(), center.longitude()) else null
        val newTarget = LatLng(location.latitude, location.longitude)
        val polarTransition = nowPolar != wasPolar
        val jumpDistance = if (currentTarget != null) {
            SphericalUtil.computeDistanceBetween(currentTarget, newTarget)
        } else {
            Double.MAX_VALUE
        }

        if (currentTarget == null || polarTransition || jumpDistance > 10.0) {
            isProgrammaticMove = true
            hasUserPanGesture = false
            try {
                // Cancel stale DEM/building work immediately on polar entry or long jumps
                if (polarTransition || jumpDistance > 100_000.0) {
                    queryBuildingsCancelable?.cancel()
                    pendingTileJobs.values.forEach { it.cancel() }
                    pendingTileJobs.clear()
                }
                // Apply projection change atomically with the camera jump so Mapbox doesn't
                // render an intermediate frame or rebuild shaders twice.
                syncProjectionIfNeeded(mapViewRef?.mapboxMap?.style, wantGlobe)
                mapViewportState.setCameraOptions {
                    center(Point.fromLngLat(location.longitude, location.latitude))
                    if (nowPolar && (polarTransition || currentZoom > 5.0)) {
                        zoom(3.2)
                        pitch(0.0)
                    } else if (!nowPolar && polarTransition && currentZoom < 6.0) {
                        zoom(12.0)
                        pitch(45.0)
                    }
                }
            } finally {
                wasPolar = nowPolar
                isProgrammaticMove = false
            }
        }
    }

    // Catch projection switches triggered by user panning across ±80° once style is ready
    LaunchedEffect(useGlobeProjection, styleReadyVersion) {
        syncProjectionIfNeeded(mapViewRef?.mapboxMap?.style, useGlobeProjection)
    }

    fun refreshBuildingFootprints(mapView: MapView) {
        val cam = mapView.mapboxMap.cameraState
        if (cam.zoom < BuildingShadowMath.MIN_ZOOM_FOR_BUILDING_SHADOWS ||
            abs(cam.center.latitude()) > 84.5 ||
            PolarProjectionMath.isPolarLatitude(latestLocation.latitude)
        ) {
            if (cachedBuildings.isNotEmpty()) {
                cachedBuildings = emptyList()
                cachedBuildingBounds = null
                buildingsVersion++
                buildingShadowLayerHost.updateBuildings(
                    buildings = emptyList(),
                    originLng = cam.center.longitude(),
                    originLat = cam.center.latitude(),
                    version = buildingsVersion.toLong(),
                )
                mapView.mapboxMap.triggerRepaint()
            }
            return
        }
        val originLng = cam.center.longitude()
        val originLat = cam.center.latitude()
        val bounds = BuildingShadowMath.computeShadowOverlayBounds(
            centerLng = originLng,
            centerLat = originLat,
            zoom = cam.zoom,
        )
        queryBuildingsCancelable?.cancel()
        queryBuildingsCancelable = mapView.mapboxMap.querySourceFeatures(
            "composite",
            SourceQueryOptions(
                listOf("building"),
                eq(get("extrude"), literal("true")),
            ),
        ) { expected ->
            val features = expected.value ?: return@querySourceFeatures
            engineScope.launch(Dispatchers.Default) {
                val parsed = buildingShadowRenderer.parseFeatures(features)
                withContext(Dispatchers.Main.immediate) {
                    cachedBuildings = parsed
                    cachedBuildingBounds = bounds
                    buildingsVersion++
                    buildingShadowLayerHost.updateBuildings(
                        buildings = parsed,
                        originLng = originLng,
                        originLat = originLat,
                        version = buildingsVersion.toLong(),
                    )
                    mapView.mapboxMap.triggerRepaint()
                }
            }
        }
    }

    // Real-time ephemeris & shadow update pipeline (unified across light & dark modes,
    // automatically switching to cool silvery moonlight shadows when sky darkness & lunar phase allow)
    LaunchedEffect(
        currentSolarPosition,
        currentLunarPosition,
        moonIlluminationFraction,
        eclipseState,
        styleReadyVersion,
        buildingsVersion,
    ) {
        val mapView = mapViewRef ?: return@LaunchedEffect
        val style = mapView.mapboxMap.style ?: return@LaunchedEffect
        if (!style.isValid()) return@LaunchedEffect

        val solar = currentSolarPosition
        val lighting = ShadeMapLighting.evaluate(
            solarPosition = solar,
            lunarPosition = currentLunarPosition,
            moonIlluminationFraction = moonIlluminationFraction,
            eclipseState = eclipseState,
        )
        val activeAz = lighting.activeLightAzimuthDeg
        val activeAlt = lighting.activeLightAltitudeDeg
        val cameraZoom = mapView.mapboxMap.cameraState.zoom

        // 1. Apply continuous sky + active light (Sun or Moon) & update 3D shadow-mapped building layer uniforms
        applyLightingToStyle(style, lighting, cameraZoom)
        buildingShadowLayerHost.updateLighting(lighting)
        mapView.mapboxMap.triggerRepaint()

        // 2. Render unified building cast shadows across daytime sun & dark moonlit nights onto ImageSource beneath 3d-buildings
        val showCustomBuildingShadows =
            lighting.customBuildingShadowOpacity > 0.005 &&
                cameraZoom >= BuildingShadowMath.MIN_ZOOM_FOR_BUILDING_SHADOWS
        val bounds = cachedBuildingBounds
        if (bounds != null) {
            if (showCustomBuildingShadows && cachedBuildings.isNotEmpty()) {
                val renderedBitmap = buildingShadowRenderer.render(
                    buildings = cachedBuildings,
                    bounds = bounds,
                    sunAzimuthDeg = activeAz,
                    sunAltitudeDeg = activeAlt,
                    shadowColorArgb = lighting.buildingShadowColor.toArgb(),
                    elevationSampler = { lng, lat ->
                        mapView.mapboxMap.getElevation(Point.fromLngLat(lng, lat))
                            ?: terrainShadowProvider.sampleCachedElevationMeters(lng, lat)?.times(TERRAIN_EXAGGERATION)
                    },
                )
                style.getSourceAs<ImageSource>(BUILDING_SHADOW_SOURCE_ID)?.let { source ->
                    source.coordinates(bounds.toImageSourceCoordinates())
                    source.updateImage(renderedBitmap)
                }
            } else if (!showCustomBuildingShadows) {
                val emptyBitmap = buildingShadowRenderer.render(
                    buildings = emptyList(),
                    bounds = bounds,
                    sunAzimuthDeg = activeAz,
                    sunAltitudeDeg = activeAlt,
                    shadowColorArgb = lighting.buildingShadowColor.toArgb(),
                )
                style.getSourceAs<ImageSource>(BUILDING_SHADOW_SOURCE_ID)?.updateImage(emptyBitmap)
            }
        }

        // 3. Recompute active REQUIRED terrain cast-shadow tiles only (skip off-screen OPTIONAL
        //    tiles and skip completely when zoomed out into Globe/polar overview).
        val hasTerrainShadow = lighting.terrainShadowOpacity > 0.005
        val sourceSwitched = lastTerrainWasLunar != lighting.isLunarShadowActive
        val lightMovedEnough = lastTerrainLightAz.isNaN() ||
            sourceSwitched ||
            (hasTerrainShadow != lastTerrainHadShadow) ||
            abs(activeAz - lastTerrainLightAz) >= 0.08 ||
            abs(activeAlt - lastTerrainLightAlt) >= 0.05
        val requiredTiles = if (cameraZoom < 6.0 || PolarProjectionMath.isPolarLatitude(latestLocation.latitude)) {
            emptyList()
        } else {
            activeTerrainTiles.entries
                .asSequence()
                .filter { it.value == CustomRasterSourceTileStatus.REQUIRED }
                .map { it.key }
                .toList()
        }
        if (lightMovedEnough && requiredTiles.isNotEmpty()) {
            val shadowColorArgb = lighting.terrainShadowColor.toArgb()
            if (!hasTerrainShadow) {
                val clearAlt = ShadeMapLighting.SHADOW_CUTOFF_ALTITUDE_DEG - 1.0
                val emptyData = requiredTiles.map { tileId ->
                    val image = terrainShadowProvider.renderShadowTile(
                        tileId = tileId,
                        sunAzimuthDeg = activeAz,
                        sunAltitudeDeg = clearAlt,
                        shadowColorArgb = shadowColorArgb,
                    )
                    CustomRasterSourceTileData(tileId, image)
                }
                if (style.isValid() && emptyData.isNotEmpty()) {
                    style.setStyleCustomRasterSourceTileData(TERRAIN_SHADOW_SOURCE_ID, emptyData)
                    lastTerrainLightAz = activeAz
                    lastTerrainLightAlt = activeAlt
                    lastTerrainWasLunar = lighting.isLunarShadowActive
                    lastTerrainHadShadow = false
                    mapView.mapboxMap.triggerRepaint()
                }
            } else {
                val allWarmInRam = requiredTiles.all { tileId ->
                    terrainShadowProvider.isQuadrantWarmInRam(tileId, activeAz, activeAlt)
                }
                if (allWarmInRam) {
                    // Fast tear-free atomic batch when DEM quadrants are already hot in RAM
                    val tileData = withContext(Dispatchers.Default) {
                        requiredTiles.map { tileId ->
                            async {
                                val image = terrainShadowProvider.renderShadowTile(
                                    tileId = tileId,
                                    sunAzimuthDeg = activeAz,
                                    sunAltitudeDeg = activeAlt,
                                    shadowColorArgb = shadowColorArgb,
                                )
                                CustomRasterSourceTileData(tileId, image)
                            }
                        }.awaitAll()
                    }
                    if (style.isValid() && tileData.isNotEmpty()) {
                        style.setStyleCustomRasterSourceTileData(TERRAIN_SHADOW_SOURCE_ID, tileData)
                        lastTerrainLightAz = activeAz
                        lastTerrainLightAlt = activeAlt
                        lastTerrainWasLunar = lighting.isLunarShadowActive
                        lastTerrainHadShadow = true
                        mapView.mapboxMap.triggerRepaint()
                    }
                } else {
                    // Avoid briefly flashing stale solar/lunar shadows while a new quadrant streams in
                    if (sourceSwitched && lastTerrainHadShadow) {
                        val clearAlt = ShadeMapLighting.SHADOW_CUTOFF_ALTITUDE_DEG - 1.0
                        val clearedData = requiredTiles.map { tileId ->
                            CustomRasterSourceTileData(
                                tileId,
                                terrainShadowProvider.renderShadowTile(
                                    tileId = tileId,
                                    sunAzimuthDeg = activeAz,
                                    sunAltitudeDeg = clearAlt,
                                    shadowColorArgb = shadowColorArgb,
                                ),
                            )
                        }
                        if (style.isValid() && clearedData.isNotEmpty()) {
                            style.setStyleCustomRasterSourceTileData(TERRAIN_SHADOW_SOURCE_ID, clearedData)
                        }
                    }
                    // Cold load / new light quadrant: stream each tile progressively as soon as it finishes
                    coroutineScope {
                        for (tileId in requiredTiles) {
                            launch {
                                val image = terrainShadowProvider.renderShadowTile(
                                    tileId = tileId,
                                    sunAzimuthDeg = activeAz,
                                    sunAltitudeDeg = activeAlt,
                                    shadowColorArgb = shadowColorArgb,
                                )
                                if (style.isValid() && activeTerrainTiles[tileId] == CustomRasterSourceTileStatus.REQUIRED) {
                                    style.setStyleCustomRasterSourceTileData(
                                        TERRAIN_SHADOW_SOURCE_ID,
                                        listOf(CustomRasterSourceTileData(tileId, image)),
                                    )
                                    mapView.mapboxMap.triggerRepaint()
                                }
                            }
                        }
                    }
                    lastTerrainLightAz = activeAz
                    lastTerrainLightAlt = activeAlt
                    lastTerrainWasLunar = lighting.isLunarShadowActive
                    lastTerrainHadShadow = true
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { mapSizePx = it },
    ) {
        MapboxMap(
            modifier = Modifier.fillMaxSize(),
            mapViewportState = mapViewportState,
        ) {
            // Keep camera padding and gesture focalPoint locked to the exact optical center
            // so double-tap, double-tap-drag (quickZoom), double-touch zoom out, pinch, and
            // rotation never drift vertically away from center.
            MapEffect(topPadPx, bottomPadPx, mapSizePx) { mapView ->
                mapViewRef = mapView
                val insets = EdgeInsets(topPadPx, 0.0, bottomPadPx, 0.0)
                mapView.mapboxMap.setCamera(
                    CameraOptions.Builder()
                        .padding(insets)
                        .build(),
                )
                if (mapSizePx.width > 0 && mapSizePx.height > 0) {
                    val centerX = mapSizePx.width / 2.0
                    val centerY =
                        topPadPx + ((mapSizePx.height - topPadPx - bottomPadPx).coerceAtLeast(0.0) / 2.0)
                    mapView.gestures.updateSettings {
                        focalPoint = ScreenCoordinate(centerX, centerY)
                    }
                }
            }

            // Unified style setup (identical in light & dark mode): 3D terrain + mountain shadows +
            // low-sun building shadows + 3D extruded buildings.
            MapEffect(Unit) { mapView ->
                mapViewRef = mapView
                val moveListener = object : OnMoveListener {
                    override fun onMoveBegin(detector: MoveGestureDetector) {
                        hasUserPanGesture = true
                    }

                    override fun onMove(detector: MoveGestureDetector): Boolean = false

                    override fun onMoveEnd(detector: MoveGestureDetector) = Unit
                }
                moveListenerRef?.let { mapView.gestures.removeOnMoveListener(it) }
                moveListenerRef = moveListener
                mapView.gestures.addOnMoveListener(moveListener)

                mapIdleCancelable?.cancel()
                mapIdleCancelable = mapView.mapboxMap.subscribeMapIdle {
                    refreshBuildingFootprints(mapView)
                }

                mapView.mapboxMap.loadStyle(Style.OUTDOORS) { style ->
                    appliedProjection = null
                    syncProjectionIfNeeded(
                        style,
                        PolarProjectionMath.isNearPolarLatitude(latestLocation.latitude),
                    )
                    val initialLighting = ShadeMapLighting.evaluate(
                        solarPosition = latestSolarPosition,
                        lunarPosition = latestLunarPosition,
                        moonIlluminationFraction = latestMoonIllumination,
                        eclipseState = latestEclipseState,
                    )
                    val instantTransition = transitionOptions {
                        duration(0L)
                        delay(0L)
                    }

                    // 1. 3D terrain mesh (512px logical tile grid for mapbox-terrain-dem-v1)
                    style.addSource(
                        rasterDemSource(DEM_SOURCE_ID) {
                            url("mapbox://mapbox.mapbox-terrain-dem-v1")
                            tileSize(512)
                            maxzoom(14)
                        },
                    )
                    style.setTerrain(
                        terrain(DEM_SOURCE_ID) {
                            exaggeration(TERRAIN_EXAGGERATION)
                        },
                    )

                    // 2. Slope hillshading (subtle relief underneath cast shadows, 0ms transitions)
                    if (style.styleLayerExists(HILLSHADE_LAYER_ID)) {
                        style.removeStyleLayer(HILLSHADE_LAYER_ID)
                    }
                    style.addLayer(
                        hillshadeLayer(HILLSHADE_LAYER_ID, DEM_SOURCE_ID) {
                            hillshadeExaggeration(initialLighting.hillshadeExaggeration)
                            hillshadeExaggerationTransition(instantTransition)
                            hillshadeShadowColor(initialLighting.hillshadeShadowColorHex)
                            hillshadeShadowColorTransition(instantTransition)
                            hillshadeHighlightColor(initialLighting.hillshadeHighlightColorHex)
                            hillshadeHighlightColorTransition(instantTransition)
                            hillshadeIlluminationDirection(initialLighting.activeLightAzimuthDeg)
                        },
                    )

                    // 3. Curved-Earth mountain & valley cast shadows via CustomRasterSource
                    activeTerrainTiles.clear()
                    pendingTileJobs.values.forEach { it.cancel() }
                    pendingTileJobs.clear()

                    val tileStatusCallback = CustomRasterSourceTileStatusChangedCallback { tileId, status ->
                        when (status) {
                            CustomRasterSourceTileStatus.NOT_NEEDED -> {
                                activeTerrainTiles.remove(tileId)
                                pendingTileJobs.remove(tileId)?.cancel()
                            }
                            CustomRasterSourceTileStatus.OPTIONAL -> {
                                // Track status but skip off-screen prefetch work so REQUIRED visible
                                // tiles get 100% of HTTP/2 bandwidth and CPU cores immediately.
                                val prev = activeTerrainTiles.put(tileId, status)
                                if (prev != CustomRasterSourceTileStatus.REQUIRED) {
                                    pendingTileJobs.remove(tileId)?.cancel()
                                }
                            }
                            CustomRasterSourceTileStatus.REQUIRED -> {
                                val prev = activeTerrainTiles.put(tileId, status)
                                if (prev == CustomRasterSourceTileStatus.REQUIRED && pendingTileJobs.containsKey(tileId)) {
                                    return@CustomRasterSourceTileStatusChangedCallback
                                }
                                pendingTileJobs.remove(tileId)?.cancel()
                                val job = engineScope.launch {
                                    val lighting = ShadeMapLighting.evaluate(
                                        solarPosition = latestSolarPosition,
                                        lunarPosition = latestLunarPosition,
                                        moonIlluminationFraction = latestMoonIllumination,
                                        eclipseState = latestEclipseState,
                                    )
                                    val effectiveAlt = if (lighting.terrainShadowOpacity > 0.005) {
                                        lighting.activeLightAltitudeDeg
                                    } else {
                                        ShadeMapLighting.SHADOW_CUTOFF_ALTITUDE_DEG - 1.0
                                    }
                                    val image = terrainShadowProvider.renderShadowTile(
                                        tileId = tileId,
                                        sunAzimuthDeg = lighting.activeLightAzimuthDeg,
                                        sunAltitudeDeg = effectiveAlt,
                                        shadowColorArgb = lighting.terrainShadowColor.toArgb(),
                                    )
                                    if (style.isValid() && activeTerrainTiles[tileId] == CustomRasterSourceTileStatus.REQUIRED) {
                                        style.setStyleCustomRasterSourceTileData(
                                            TERRAIN_SHADOW_SOURCE_ID,
                                            listOf(CustomRasterSourceTileData(tileId, image)),
                                        )
                                    }
                                }
                                pendingTileJobs[tileId] = job
                            }
                        }
                    }

                    style.addSource(
                        customRasterSource(TERRAIN_SHADOW_SOURCE_ID) {
                            clientCallback(CustomRasterSourceClient(tileStatusCallback))
                            minZoom(6)
                            maxZoom(12)
                            tileSize(TerrainShadowMath.TILE_SIZE.toShort())
                        },
                    )
                    style.addLayer(
                        rasterLayer(TERRAIN_SHADOW_LAYER_ID, TERRAIN_SHADOW_SOURCE_ID) {
                            rasterOpacity(initialLighting.terrainShadowOpacity)
                            rasterOpacityTransition(instantTransition)
                            rasterFadeDuration(0.0)
                            rasterResampling(RasterResampling.LINEAR)
                        },
                    )

                    // 4. Unified building cast shadows (0°–90°) placed directly beneath 3D buildings
                    val initialCam = mapView.mapboxMap.cameraState
                    val initialBounds = BuildingShadowMath.computeShadowOverlayBounds(
                        centerLng = initialCam.center.longitude(),
                        centerLat = initialCam.center.latitude(),
                        zoom = initialCam.zoom,
                    )
                    val buildingShadowSource = imageSource(BUILDING_SHADOW_SOURCE_ID) {
                        coordinates(initialBounds.toImageSourceCoordinates())
                    }
                    style.addSource(buildingShadowSource)
                    buildingShadowSource.updateImage(
                        buildingShadowRenderer.render(
                            buildings = emptyList(),
                            bounds = initialBounds,
                            sunAzimuthDeg = initialLighting.activeLightAzimuthDeg,
                            sunAltitudeDeg = initialLighting.activeLightAltitudeDeg,
                            shadowColorArgb = initialLighting.buildingShadowColor.toArgb(),
                        ),
                    )
                    style.addLayer(
                        rasterLayer(BUILDING_SHADOW_LAYER_ID, BUILDING_SHADOW_SOURCE_ID) {
                            rasterOpacity(initialLighting.customBuildingShadowOpacity)
                            rasterOpacityTransition(instantTransition)
                            rasterFadeDuration(0.0)
                            rasterResampling(RasterResampling.LINEAR)
                        },
                    )

                    // 5. Custom GLES 3.0 shadow-mapped 3D buildings (paints cast shadows directly
                    //    onto vertical walls, setbacks, roofs, and pitched surfaces; R2/MapLibre-portable).
                    //    Keep a near-zero-alpha 2D fill layer bound to composite/building from z13.5+
                    //    so Mapbox always decodes extruded building features for querySourceFeatures.
                    if (style.styleLayerExists(BUILDING_SOURCE_KEEPALIVE_LAYER_ID)) {
                        style.removeStyleLayer(BUILDING_SOURCE_KEEPALIVE_LAYER_ID)
                    }
                    style.addLayer(
                        fillLayer(BUILDING_SOURCE_KEEPALIVE_LAYER_ID, "composite") {
                            sourceLayer("building")
                            filter(eq(get("extrude"), literal("true")))
                            minZoom(BuildingShadowMath.MIN_ZOOM_FOR_BUILDING_SHADOWS)
                            fillOpacity(0.001)
                        },
                    )
                    if (style.styleLayerExists(BUILDINGS_LAYER_ID)) {
                        style.removeStyleLayer(BUILDINGS_LAYER_ID)
                    }
                    buildingShadowLayerHost.updateLighting(initialLighting)
                    style.addLayer(customLayer(BUILDINGS_LAYER_ID, buildingShadowLayerHost))

                    // 6. Initialize named PBR lights ONCE (castShadows = false eliminates Mapbox CSM
                    //    19° terrain patchwork and roof shadow acne; updated in-place via setStyleLightProperty)
                    val initialPolar = (90.0 - initialLighting.activeLightAltitudeDeg.coerceAtLeast(1.0))
                        .coerceIn(0.0, 89.0)
                    style.setLight(
                        ambientLight(AMBIENT_LIGHT_ID) {
                            color(initialLighting.ambientColorArgb)
                            colorTransition(instantTransition)
                            intensity(initialLighting.ambientIntensity)
                            intensityTransition(instantTransition)
                        },
                        directionalLight(DIRECTIONAL_LIGHT_ID) {
                            color(initialLighting.sunColorArgb)
                            colorTransition(instantTransition)
                            direction(listOf(initialLighting.activeLightAzimuthDeg, initialPolar))
                            directionTransition(instantTransition)
                            intensity(initialLighting.directIntensity)
                            intensityTransition(instantTransition)
                            castShadows(false)
                            shadowIntensity(0.0)
                        },
                    )

                    applyLightingToStyle(style, initialLighting, initialCam.zoom)
                    lastTerrainLightAz = Double.NaN
                    lastTerrainLightAlt = Double.NaN
                    lastTerrainWasLunar = false
                    lastTerrainHadShadow = false
                    styleReadyVersion++
                    refreshBuildingFootprints(mapView)
                }
            }
        }
    }
}

private fun applyLightingToStyle(
    style: Style,
    lighting: ShadeMapLightingState,
    cameraZoom: Double,
) {
    val activeAz = lighting.activeLightAzimuthDeg
    val polarAngle = (90.0 - lighting.activeLightAltitudeDeg.coerceAtLeast(1.0)).coerceIn(0.0, 89.0)

    // Update named PBR light properties in place (zero shader/light teardown during scrubbing)
    style.setStyleLightProperty(AMBIENT_LIGHT_ID, "color", Value.valueOf(lighting.ambientColorHex))
    style.setStyleLightProperty(AMBIENT_LIGHT_ID, "intensity", Value.valueOf(lighting.ambientIntensity))
    style.setStyleLightProperty(DIRECTIONAL_LIGHT_ID, "color", Value.valueOf(lighting.sunColorHex))
    style.setStyleLightProperty(DIRECTIONAL_LIGHT_ID, "intensity", Value.valueOf(lighting.directIntensity))
    style.setStyleLightProperty(
        DIRECTIONAL_LIGHT_ID,
        "direction",
        Value.valueOf(listOf(Value.valueOf(activeAz), Value.valueOf(polarAngle))),
    )

    if (style.styleLayerExists(HILLSHADE_LAYER_ID)) {
        style.setStyleLayerProperty(
            HILLSHADE_LAYER_ID,
            "hillshade-illumination-direction",
            Value.valueOf(activeAz),
        )
        style.setStyleLayerProperty(
            HILLSHADE_LAYER_ID,
            "hillshade-shadow-color",
            Value.valueOf(lighting.hillshadeShadowColorHex),
        )
        style.setStyleLayerProperty(
            HILLSHADE_LAYER_ID,
            "hillshade-highlight-color",
            Value.valueOf(lighting.hillshadeHighlightColorHex),
        )
        style.setStyleLayerProperty(
            HILLSHADE_LAYER_ID,
            "hillshade-exaggeration",
            Value.valueOf(lighting.hillshadeExaggeration),
        )
    }

    if (style.styleLayerExists(TERRAIN_SHADOW_LAYER_ID)) {
        style.setStyleLayerProperty(
            TERRAIN_SHADOW_LAYER_ID,
            "raster-opacity",
            Value.valueOf(lighting.terrainShadowOpacity),
        )
    }

    if (style.styleLayerExists(BUILDING_SHADOW_LAYER_ID)) {
        val effectiveBuildingOpacity =
            if (cameraZoom >= BuildingShadowMath.MIN_ZOOM_FOR_BUILDING_SHADOWS) {
                lighting.customBuildingShadowOpacity
            } else {
                0.0
            }
        style.setStyleLayerProperty(
            BUILDING_SHADOW_LAYER_ID,
            "raster-opacity",
            Value.valueOf(effectiveBuildingOpacity),
        )
    }
}

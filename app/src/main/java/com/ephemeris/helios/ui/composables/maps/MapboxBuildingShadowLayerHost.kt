package com.ephemeris.helios.ui.composables.maps

import androidx.compose.ui.graphics.toArgb
import com.ephemeris.helios.utils.calc.SolarEphemeris
import com.mapbox.geojson.Point
import com.mapbox.maps.CustomLayerHost
import com.mapbox.maps.CustomLayerRenderParameters
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/**
 * Thin Mapbox SDK v11 adapter implementing [CustomLayerHost] over the map-SDK-agnostic
 * [BuildingMeshBuilder], [ShadowProjectionMath], and [GlBuildingShadowRenderer].
 *
 * When migrating Helios to a self-hosted Cloudflare R2 planetary map (PMTiles + MapLibre Native),
 * this thin adapter is the ONLY file swapped out — all 3D mesh extrusion, pitched-roof support,
 * orthographic sun shadow frustum math, and GLES 3.0 shaders transfer unchanged.
 */
internal class MapboxBuildingShadowLayerHost(
    private val terrainShadowProvider: TerrainShadowTileProvider,
    private val terrainExaggeration: Double = 1.2,
) : CustomLayerHost {

    private data class BuildingSnapshot(
        val buildings: List<BuildingFootprint>,
        val originLng: Double,
        val originLat: Double,
        val version: Long,
    )

    private val renderer = GlBuildingShadowRenderer()
    private val pendingBuildings = AtomicReference<BuildingSnapshot?>(null)
    private val latestLighting = AtomicReference<BuildingLightingUniforms?>(null)

    private var uploadedBuildingsVersion = -1L
    private var uploadedElevationResolved = false
    private var lastElevationRetryMs = 0L
    private var uploadedTerrainShadowVersion = -1L
    private var hasInitialized = false

    // Scratch arrays on the GL render thread (zero per-frame heap churn)
    private val projMatrixDouble = DoubleArray(16)
    private val mvpDouble = DoubleArray(16)
    private val mvpFloat = FloatArray(16)

    fun updateBuildings(
        buildings: List<BuildingFootprint>,
        originLng: Double,
        originLat: Double,
        version: Long,
    ) {
        pendingBuildings.set(
            BuildingSnapshot(
                buildings = buildings,
                originLng = originLng,
                originLat = originLat,
                version = version,
            ),
        )
    }

    fun updateLighting(
        solar: SolarEphemeris.SolarPosition,
        lighting: ShadeMapLightingState,
    ) {
        latestLighting.set(
            BuildingLightingUniforms(
                sunAzimuthDeg = solar.azimuth,
                sunAltitudeDeg = solar.altitude,
                sunColorArgb = lighting.sunColor.toArgb(),
                directIntensity = lighting.directIntensity.toFloat(),
                ambientColorArgb = lighting.ambientColor.toArgb(),
                ambientIntensity = lighting.ambientIntensity.toFloat(),
                buildingColorArgb = lighting.buildingColor.toArgb(),
                shadowColorArgb = lighting.buildingShadowColor.toArgb(),
                buildingShadowOpacity = lighting.customBuildingShadowOpacity.toFloat(),
                terrainShadowOpacity = lighting.terrainShadowOpacity.toFloat(),
            ),
        )
    }

    override fun initialize() {
        renderer.initialize()
        hasInitialized = true
        uploadedBuildingsVersion = -1L
        uploadedElevationResolved = false
        uploadedTerrainShadowVersion = -1L
    }

    override fun render(parameters: CustomLayerRenderParameters) {
        if (!hasInitialized) return
        if (parameters.zoom < BuildingShadowMath.MIN_ZOOM_FOR_BUILDING_SHADOWS ||
            abs(parameters.latitude) > 84.5
        ) {
            return
        }

        val lighting = latestLighting.get() ?: return
        val snapshot = pendingBuildings.get() ?: return
        if (snapshot.buildings.isEmpty()) return

        val nowMs = System.currentTimeMillis()
        val needsMeshRebuild = snapshot.version != uploadedBuildingsVersion ||
            (!uploadedElevationResolved && parameters.elevationData != null && nowMs - lastElevationRetryMs >= 350L)

        if (needsMeshRebuild) {
            val elevationData = parameters.elevationData
            val sampler = TerrainElevationSampler { lng, lat ->
                elevationData?.getElevation(Point.fromLngLat(lng, lat))
                    ?: terrainShadowProvider.sampleCachedElevationMeters(lng, lat)?.times(terrainExaggeration)
            }
            val mesh = BuildingMeshBuilder.build(
                buildings = snapshot.buildings,
                originLng = snapshot.originLng,
                originLat = snapshot.originLat,
                elevationSampler = sampler,
            )
            renderer.uploadMesh(mesh)
            uploadedBuildingsVersion = snapshot.version
            uploadedElevationResolved = mesh.resolvedElevationRatio >= 0.85f
            lastElevationRetryMs = nowMs
            uploadedTerrainShadowVersion = -1L
        }

        val mesh = renderer.mesh
        if (mesh.isEmpty) return

        val currentTerrainVersion = terrainShadowProvider.terrainShadowVersion
        if (currentTerrainVersion != uploadedTerrainShadowVersion) {
            renderer.updateTerrainShadowGrid { lng, lat ->
                terrainShadowProvider.sampleCachedTerrainShadow(lng, lat)
            }
            uploadedTerrainShadowVersion = currentTerrainVersion
        }

        val projList = parameters.projectionMatrix
        if (projList.size < 16) return
        for (i in 0 until 16) {
            projMatrixDouble[i] = projList[i]
        }

        var modelMatrix = ShadowProjectionMath.computeMercatorModelMatrix(
            originLng = mesh.originLng,
            originLat = mesh.originLat,
            originZ = mesh.originZ,
            cameraLat = parameters.latitude,
            zoom = parameters.zoom,
        )

        // Adapt automatically if Globe projection is transitioning or active near high latitudes
        if (parameters.projection.transitionPhase > 0.001f) {
            val converted = parameters.projection.convertMercatorModelMatrix(
                modelMatrix.toList(),
                false,
            )
            if (converted != null && converted.size == 16) {
                modelMatrix = DoubleArray(16) { converted[it] }
            }
        }

        ShadowProjectionMath.multiplyMat4Double(projMatrixDouble, modelMatrix, mvpDouble)
        for (i in 0 until 16) {
            mvpFloat[i] = mvpDouble[i].toFloat()
        }

        val (camLocalX, camLocalY) = ShadowProjectionMath.geoToLocalMeters(
            lng = parameters.longitude,
            lat = parameters.latitude,
            originLng = mesh.originLng,
            originLat = mesh.originLat,
        )

        renderer.render(
            mvpMatrix = mvpFloat,
            depthRangeMin = parameters.depthRange.min,
            depthRangeMax = parameters.depthRange.max,
            cameraLocalX = camLocalX,
            cameraLocalY = camLocalY,
            cameraZoom = parameters.zoom,
            lighting = lighting,
        )
    }

    override fun contextLost() {
        renderer.contextLost()
        hasInitialized = false
        uploadedBuildingsVersion = -1L
        uploadedElevationResolved = false
        uploadedTerrainShadowVersion = -1L
    }

    override fun deinitialize() {
        renderer.deinitialize()
        hasInitialized = false
        uploadedBuildingsVersion = -1L
        uploadedElevationResolved = false
        uploadedTerrainShadowVersion = -1L
    }
}

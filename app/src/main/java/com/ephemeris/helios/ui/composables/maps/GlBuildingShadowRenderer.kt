package com.ephemeris.helios.ui.composables.maps

import android.graphics.Color
import android.opengl.GLES30
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * Plain, map-SDK-agnostic lighting parameters for [GlBuildingShadowRenderer].
 */
internal data class BuildingLightingUniforms(
    val sunAzimuthDeg: Double,
    val sunAltitudeDeg: Double,
    val sunColorArgb: Int,
    val directIntensity: Float,
    val ambientColorArgb: Int,
    val ambientIntensity: Float,
    val buildingColorArgb: Int,
    val shadowColorArgb: Int,
    val buildingShadowOpacity: Float,
    val terrainShadowOpacity: Float,
)

/**
 * Pure OpenGL ES 3.0 two-pass shadow-mapped 3D building renderer with ZERO map-SDK dependencies.
 *
 * - **Pass 1 (Sun Depth FBO):** Renders all building walls, roofs, and pitched surfaces from an
 *   orthographic sun camera into a `2048×2048` `GL_DEPTH_COMPONENT24` hardware-PCF shadow map.
 * - **Pass 2 (Camera Pass):** Draws the 3D buildings into the host map's active framebuffer with:
 *   - Normal-offset shadow coordinates (eliminates acne on vertical walls & diagonal roofs down to <1° sun)
 *   - 9-tap (3×3) hardware PCF soft shadow edges across neighboring walls, setbacks, and roofs
 *   - Dynamic mountain/valley terrain shadow sampling (`64×64` `GL_R8` texture) so buildings in
 *     shaded valleys darken realistically instead of glowing in full direct sun
 *   - Warm/cool PBR sun + hemisphere sky ambient lighting + subtle base-to-eave vertical AO
 * - **100% Portable:** Works identically inside Mapbox v11 `CustomLayerHost` today and inside a
 *   future MapLibre Native + Cloudflare R2 custom layer adapter.
 */
internal class GlBuildingShadowRenderer {

    private var initialized = false
    private var shadowMapSize = DEFAULT_SHADOW_MAP_SIZE

    // GL programs & uniform/attribute locations
    private var shadowProgram = 0
    private var uShadowLightVP = -1

    private var mainProgram = 0
    private var uMainMvp = -1
    private var uMainLightVP = -1
    private var uMainSunDir = -1
    private var uMainSunColor = -1
    private var uMainDirectIntensity = -1
    private var uMainAmbientColor = -1
    private var uMainAmbientIntensity = -1
    private var uMainBuildingColor = -1
    private var uMainShadowColor = -1
    private var uMainShadowOpacity = -1
    private var uMainNormalBiasScale = -1
    private var uMainShadowTexelStep = -1
    private var uMainShadowMap = -1
    private var uMainTerrainShadowMap = -1
    private var uMainTerrainBounds = -1
    private var uMainTerrainShadowOpacity = -1

    // Shadow depth FBO & texture
    private var shadowFbo = 0
    private var shadowDepthTex = 0

    // Terrain shadow map (64x64 GL_R8 covering current mesh AABB)
    private var terrainShadowTex = 0
    private val terrainShadowPixels = ByteArray(TERRAIN_SHADOW_TEX_SIZE * TERRAIN_SHADOW_TEX_SIZE)
    private val terrainShadowBuf: ByteBuffer = ByteBuffer.allocateDirect(terrainShadowPixels.size)
    private var hasTerrainShadowData = false

    // Geometry VAO / VBO
    private var vao = 0
    private var vbo = 0
    private var uploadedVertexCount = 0
    private var currentMesh: BuildingMesh3D = BuildingMesh3D.EMPTY
    private var vertexFloatBuf: FloatBuffer? = null
    private var vertexBufCapacityFloats = 0

    // Pre-allocated scratch arrays (zero per-frame allocations during 60fps TimeMachine scrubbing)
    private val prevFbo = IntArray(1)
    private val prevViewport = IntArray(4)
    private val prevVao = IntArray(1)
    private val prevProgram = IntArray(1)
    private val prevActiveTex = IntArray(1)
    private val prevTex2dUnit0 = IntArray(1)
    private val prevTex2dUnit1 = IntArray(1)
    private val prevArrayBuffer = IntArray(1)
    private val prevDepthFunc = IntArray(1)
    private val prevDepthRange = FloatArray(2)
    private val prevDepthMask = BooleanArray(1)
    private val prevColorMask = BooleanArray(4)
    private val lightVpScratch = FloatArray(16)
    private val trueSunDirScratch = FloatArray(3)

    val mesh: BuildingMesh3D
        get() = currentMesh

    fun initialize() {
        if (initialized) return

        val maxTexSize = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, maxTexSize, 0)
        shadowMapSize = when {
            maxTexSize[0] >= MAX_SHADOW_MAP_SIZE -> MAX_SHADOW_MAP_SIZE
            maxTexSize[0] >= DEFAULT_SHADOW_MAP_SIZE -> DEFAULT_SHADOW_MAP_SIZE
            else -> 1024
        }

        shadowProgram = linkProgram(SHADOW_VERTEX_SHADER, SHADOW_FRAGMENT_SHADER)
        mainProgram = linkProgram(MAIN_VERTEX_SHADER, MAIN_FRAGMENT_SHADER)
        if (shadowProgram == 0 || mainProgram == 0) {
            Log.e(TAG, "Failed to compile/link GLES 3.0 shadow shaders")
            deinitialize()
            return
        }

        uShadowLightVP = GLES30.glGetUniformLocation(shadowProgram, "u_lightVP")

        uMainMvp = GLES30.glGetUniformLocation(mainProgram, "u_mvp")
        uMainLightVP = GLES30.glGetUniformLocation(mainProgram, "u_lightVP")
        uMainSunDir = GLES30.glGetUniformLocation(mainProgram, "u_sunDir")
        uMainSunColor = GLES30.glGetUniformLocation(mainProgram, "u_sunColor")
        uMainDirectIntensity = GLES30.glGetUniformLocation(mainProgram, "u_directIntensity")
        uMainAmbientColor = GLES30.glGetUniformLocation(mainProgram, "u_ambientColor")
        uMainAmbientIntensity = GLES30.glGetUniformLocation(mainProgram, "u_ambientIntensity")
        uMainBuildingColor = GLES30.glGetUniformLocation(mainProgram, "u_buildingColor")
        uMainShadowColor = GLES30.glGetUniformLocation(mainProgram, "u_shadowColor")
        uMainShadowOpacity = GLES30.glGetUniformLocation(mainProgram, "u_shadowOpacity")
        uMainNormalBiasScale = GLES30.glGetUniformLocation(mainProgram, "u_normalBiasScale")
        uMainShadowTexelStep = GLES30.glGetUniformLocation(mainProgram, "u_shadowTexelStep")
        uMainShadowMap = GLES30.glGetUniformLocation(mainProgram, "u_shadowMap")
        uMainTerrainShadowMap = GLES30.glGetUniformLocation(mainProgram, "u_terrainShadowMap")
        uMainTerrainBounds = GLES30.glGetUniformLocation(mainProgram, "u_terrainBounds")
        uMainTerrainShadowOpacity = GLES30.glGetUniformLocation(mainProgram, "u_terrainShadowOpacity")

        initShadowFbo()
        initTerrainShadowTexture()
        initGeometryBuffers()

        initialized = shadowFbo != 0 && shadowDepthTex != 0 && vao != 0 && vbo != 0
    }

    /** Uploads a rebuilt [BuildingMesh3D] into the GPU VBO (must be called on the active GL thread). */
    fun uploadMesh(newMesh: BuildingMesh3D) {
        currentMesh = newMesh
        uploadedVertexCount = newMesh.vertexCount
        if (!initialized || newMesh.isEmpty) return

        val floatCount = newMesh.vertexCount * BuildingMesh3D.STRIDE_FLOATS
        if (vertexFloatBuf == null || vertexBufCapacityFloats < floatCount) {
            val newCap = max(floatCount, 4096)
            vertexFloatBuf = ByteBuffer.allocateDirect(newCap * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
            vertexBufCapacityFloats = newCap
        }
        val buf = vertexFloatBuf!!
        buf.clear()
        buf.put(newMesh.vertices, 0, floatCount)
        buf.position(0)

        GLES30.glGetIntegerv(GLES30.GL_ARRAY_BUFFER_BINDING, prevArrayBuffer, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(
            GLES30.GL_ARRAY_BUFFER,
            floatCount * 4,
            buf,
            GLES30.GL_DYNAMIC_DRAW,
        )
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, prevArrayBuffer[0])
    }

    /**
     * Uploads a `64×64` mountain/valley shadow coverage map over the current [BuildingMesh3D]'s
     * XY AABB so buildings inside shadowed valleys darken cohesively with terrain shadows.
     */
    fun updateTerrainShadowGrid(sampleShadow: (lng: Double, lat: Double) -> Float) {
        if (!initialized || terrainShadowTex == 0 || currentMesh.isEmpty) return

        val originMercX = BuildingMeshBuilder.lngToNormMercatorX(currentMesh.originLng)
        val originMercY = BuildingMeshBuilder.latToNormMercatorY(currentMesh.originLat)
        val metersPerMercator = TerrainShadowMath.EARTH_EQUATORIAL_CIRCUMFERENCE_M *
            kotlin.math.cos(Math.toRadians(currentMesh.originLat)).coerceAtLeast(0.01)

        val minX = currentMesh.minX.toDouble()
        val spanX = max(currentMesh.maxX.toDouble() - minX, 1.0)
        val minY = currentMesh.minY.toDouble()
        val spanY = max(currentMesh.maxY.toDouble() - minY, 1.0)

        var anyShadow = false
        for (row in 0 until TERRAIN_SHADOW_TEX_SIZE) {
            val v = (row + 0.5) / TERRAIN_SHADOW_TEX_SIZE
            val localY = minY + v * spanY
            val mercY = originMercY - localY / metersPerMercator
            for (col in 0 until TERRAIN_SHADOW_TEX_SIZE) {
                val u = (col + 0.5) / TERRAIN_SHADOW_TEX_SIZE
                val localX = minX + u * spanX
                val mercX = originMercX + localX / metersPerMercator
                val geo = BuildingMeshBuilder.normMercatorToLngLat(mercX, mercY)
                val s = sampleShadow(geo.lng, geo.lat).coerceIn(0f, 1f)
                if (s > 0.01f) anyShadow = true
                terrainShadowPixels[row * TERRAIN_SHADOW_TEX_SIZE + col] = (s * 255f + 0.5f).toInt().toByte()
            }
        }
        hasTerrainShadowData = anyShadow

        terrainShadowBuf.clear()
        terrainShadowBuf.put(terrainShadowPixels)
        terrainShadowBuf.position(0)

        GLES30.glGetIntegerv(GLES30.GL_ACTIVE_TEXTURE, prevActiveTex, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glGetIntegerv(GLES30.GL_TEXTURE_BINDING_2D, prevTex2dUnit1, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, terrainShadowTex)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glTexSubImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            0,
            0,
            TERRAIN_SHADOW_TEX_SIZE,
            TERRAIN_SHADOW_TEX_SIZE,
            GLES30.GL_RED,
            GLES30.GL_UNSIGNED_BYTE,
            terrainShadowBuf,
        )
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, prevTex2dUnit1[0])
        GLES30.glActiveTexture(prevActiveTex[0])
    }

    /**
     * Executes both shadow-depth and main 3D building passes while strictly preserving the host
     * map engine's GL state (FBO, viewport, VAO, masks, depth, scissor, textures, program).
     */
    fun render(
        mvpMatrix: FloatArray,
        depthRangeMin: Float,
        depthRangeMax: Float,
        cameraLocalX: Double,
        cameraLocalY: Double,
        cameraZoom: Double,
        lighting: BuildingLightingUniforms,
    ) {
        if (!initialized || uploadedVertexCount <= 0 || currentMesh.isEmpty) return

        // 1. Capture host GL state
        GLES30.glGetIntegerv(GLES30.GL_FRAMEBUFFER_BINDING, prevFbo, 0)
        GLES30.glGetIntegerv(GLES30.GL_VIEWPORT, prevViewport, 0)
        GLES30.glGetIntegerv(GLES30.GL_VERTEX_ARRAY_BINDING, prevVao, 0)
        GLES30.glGetIntegerv(GLES30.GL_CURRENT_PROGRAM, prevProgram, 0)
        GLES30.glGetIntegerv(GLES30.GL_ACTIVE_TEXTURE, prevActiveTex, 0)
        GLES30.glGetIntegerv(GLES30.GL_DEPTH_FUNC, prevDepthFunc, 0)
        GLES30.glGetFloatv(GLES30.GL_DEPTH_RANGE, prevDepthRange, 0)
        GLES30.glGetBooleanv(GLES30.GL_DEPTH_WRITEMASK, prevDepthMask, 0)
        GLES30.glGetBooleanv(GLES30.GL_COLOR_WRITEMASK, prevColorMask, 0)
        val prevScissor = GLES30.glIsEnabled(GLES30.GL_SCISSOR_TEST)
        val prevDepthTest = GLES30.glIsEnabled(GLES30.GL_DEPTH_TEST)
        val prevCullFace = GLES30.glIsEnabled(GLES30.GL_CULL_FACE)
        val prevBlend = GLES30.glIsEnabled(GLES30.GL_BLEND)
        val prevPolyOffset = GLES30.glIsEnabled(GLES30.GL_POLYGON_OFFSET_FILL)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glGetIntegerv(GLES30.GL_TEXTURE_BINDING_2D, prevTex2dUnit0, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glGetIntegerv(GLES30.GL_TEXTURE_BINDING_2D, prevTex2dUnit1, 0)

        // Compute tight sun shadow frustum
        val castShadows = lighting.buildingShadowOpacity > 0.005f &&
            lighting.sunAltitudeDeg > ShadeMapLighting.SHADOW_CUTOFF_ALTITUDE_DEG
        val lightProj = ShadowProjectionMath.computeSunLightVP(
            mesh = currentMesh,
            cameraLocalX = cameraLocalX,
            cameraLocalY = cameraLocalY,
            cameraZoom = cameraZoom,
            sunAzimuthDeg = lighting.sunAzimuthDeg,
            sunAltitudeDeg = lighting.sunAltitudeDeg,
            shadowMapSize = shadowMapSize,
            outMatrix = lightVpScratch,
        )

        // True solar direction for diffuse N·L facade lighting (stays smooth even across 0° -> -18°)
        val clampedDiffuseAlt = lighting.sunAltitudeDeg.coerceIn(1.0, 89.5)
        val azRad = Math.toRadians(lighting.sunAzimuthDeg)
        val altRad = Math.toRadians(clampedDiffuseAlt)
        val cosAlt = kotlin.math.cos(altRad)
        trueSunDirScratch[0] = (kotlin.math.sin(azRad) * cosAlt).toFloat()
        trueSunDirScratch[1] = (kotlin.math.cos(azRad) * cosAlt).toFloat()
        trueSunDirScratch[2] = kotlin.math.sin(altRad).toFloat()

        GLES30.glBindVertexArray(vao)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)

        // 2. Pass 1: Sun-eye orthographic depth pass into shadowFbo
        if (castShadows) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
            GLES30.glViewport(0, 0, shadowMapSize, shadowMapSize)
            GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
            GLES30.glDepthRangef(0f, 1f)
            GLES30.glColorMask(false, false, false, false)
            GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
            GLES30.glPolygonOffset(1.5f, 3.0f)
            GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)

            GLES30.glUseProgram(shadowProgram)
            GLES30.glUniformMatrix4fv(uShadowLightVP, 1, false, lightProj.lightVP, 0)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, uploadedVertexCount)

            GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
        }

        // 3. Pass 2: Main 3D building pass in host map's FBO with crisp rotated-grid hardware PCF
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, prevFbo[0])
        GLES30.glViewport(prevViewport[0], prevViewport[1], prevViewport[2], prevViewport[3])
        if (prevScissor) GLES30.glEnable(GLES30.GL_SCISSOR_TEST) else GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        GLES30.glColorMask(true, true, true, true)
        GLES30.glDepthRangef(depthRangeMin, depthRangeMax)

        GLES30.glUseProgram(mainProgram)
        GLES30.glUniformMatrix4fv(uMainMvp, 1, false, mvpMatrix, 0)
        GLES30.glUniformMatrix4fv(uMainLightVP, 1, false, lightProj.lightVP, 0)
        GLES30.glUniform3f(
            uMainSunDir,
            trueSunDirScratch[0],
            trueSunDirScratch[1],
            trueSunDirScratch[2],
        )
        setRgbUniform(uMainSunColor, lighting.sunColorArgb)
        GLES30.glUniform1f(uMainDirectIntensity, lighting.directIntensity)
        setRgbUniform(uMainAmbientColor, lighting.ambientColorArgb)
        GLES30.glUniform1f(uMainAmbientIntensity, lighting.ambientIntensity)
        setRgbUniform(uMainBuildingColor, lighting.buildingColorArgb)
        setRgbUniform(uMainShadowColor, lighting.shadowColorArgb)
        GLES30.glUniform1f(
            uMainShadowOpacity,
            if (castShadows) lighting.buildingShadowOpacity else 0f,
        )
        // Minimal normal bias on sun-facing walls + 1-texel UV step for crisp RGSS hardware PCF
        val normalBiasScale = min(max(lightProj.texelSizeMeters * 0.45f, 0.02f), 0.22f)
        GLES30.glUniform1f(uMainNormalBiasScale, normalBiasScale)
        GLES30.glUniform1f(uMainShadowTexelStep, 1.0f / shadowMapSize.toFloat())

        val invSpanX = 1f / max(currentMesh.maxX - currentMesh.minX, 1f)
        val invSpanY = 1f / max(currentMesh.maxY - currentMesh.minY, 1f)
        GLES30.glUniform4f(uMainTerrainBounds, currentMesh.minX, currentMesh.minY, invSpanX, invSpanY)
        GLES30.glUniform1f(
            uMainTerrainShadowOpacity,
            if (hasTerrainShadowData && castShadows) lighting.terrainShadowOpacity else 0f,
        )

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowDepthTex)
        GLES30.glUniform1i(uMainShadowMap, 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, terrainShadowTex)
        GLES30.glUniform1i(uMainTerrainShadowMap, 1)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, uploadedVertexCount)

        // 4. Restore host GL state cleanly
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, prevTex2dUnit1[0])
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, prevTex2dUnit0[0])
        GLES30.glActiveTexture(prevActiveTex[0])

        GLES30.glBindVertexArray(prevVao[0])
        GLES30.glUseProgram(prevProgram[0])
        GLES30.glDepthRangef(prevDepthRange[0], prevDepthRange[1])
        GLES30.glDepthFunc(prevDepthFunc[0])
        GLES30.glDepthMask(prevDepthMask[0])
        GLES30.glColorMask(prevColorMask[0], prevColorMask[1], prevColorMask[2], prevColorMask[3])
        if (prevDepthTest) GLES30.glEnable(GLES30.GL_DEPTH_TEST) else GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        if (prevCullFace) GLES30.glEnable(GLES30.GL_CULL_FACE) else GLES30.glDisable(GLES30.GL_CULL_FACE)
        if (prevBlend) GLES30.glEnable(GLES30.GL_BLEND) else GLES30.glDisable(GLES30.GL_BLEND)
        if (prevPolyOffset) GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL) else GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
        if (prevScissor) GLES30.glEnable(GLES30.GL_SCISSOR_TEST) else GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
    }

    /** Resets GL handles without calling `glDelete*` when the OS destroyed the GL context. */
    fun contextLost() {
        initialized = false
        shadowProgram = 0
        mainProgram = 0
        shadowFbo = 0
        shadowDepthTex = 0
        terrainShadowTex = 0
        vao = 0
        vbo = 0
        uploadedVertexCount = 0
        hasTerrainShadowData = false
    }

    /** Deletes all GL resources while the GL context is still active. */
    fun deinitialize() {
        if (shadowFbo != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(shadowFbo), 0)
            shadowFbo = 0
        }
        if (shadowDepthTex != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(shadowDepthTex), 0)
            shadowDepthTex = 0
        }
        if (terrainShadowTex != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(terrainShadowTex), 0)
            terrainShadowTex = 0
        }
        if (vao != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
            vao = 0
        }
        if (vbo != 0) {
            GLES30.glDeleteBuffers(1, intArrayOf(vbo), 0)
            vbo = 0
        }
        if (shadowProgram != 0) {
            GLES30.glDeleteProgram(shadowProgram)
            shadowProgram = 0
        }
        if (mainProgram != 0) {
            GLES30.glDeleteProgram(mainProgram)
            mainProgram = 0
        }
        initialized = false
        uploadedVertexCount = 0
        hasTerrainShadowData = false
    }

    private fun initShadowFbo() {
        val candidateSizes = buildList {
            if (shadowMapSize >= MAX_SHADOW_MAP_SIZE) add(MAX_SHADOW_MAP_SIZE)
            if (shadowMapSize >= DEFAULT_SHADOW_MAP_SIZE) add(DEFAULT_SHADOW_MAP_SIZE)
            add(1024)
        }.distinct()

        GLES30.glGetIntegerv(GLES30.GL_FRAMEBUFFER_BINDING, prevFbo, 0)
        GLES30.glGetIntegerv(GLES30.GL_TEXTURE_BINDING_2D, prevTex2dUnit0, 0)

        for (size in candidateSizes) {
            if (tryCreateShadowFbo(size)) {
                shadowMapSize = size
                break
            }
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, prevFbo[0])
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, prevTex2dUnit0[0])
    }

    private fun tryCreateShadowFbo(size: Int): Boolean {
        val fbos = IntArray(1)
        val texs = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, texs, 0)
        val fbo = fbos[0]
        val tex = texs[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            GLES30.GL_DEPTH_COMPONENT24,
            size,
            size,
            0,
            GLES30.GL_DEPTH_COMPONENT,
            GLES30.GL_UNSIGNED_INT,
            null,
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_COMPARE_MODE, GLES30.GL_COMPARE_REF_TO_TEXTURE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_COMPARE_FUNC, GLES30.GL_LEQUAL)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER,
            GLES30.GL_DEPTH_ATTACHMENT,
            GLES30.GL_TEXTURE_2D,
            tex,
            0,
        )
        GLES30.glDrawBuffers(1, intArrayOf(GLES30.GL_NONE), 0)
        GLES30.glReadBuffer(GLES30.GL_NONE)

        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        if (status == GLES30.GL_FRAMEBUFFER_COMPLETE) {
            shadowFbo = fbo
            shadowDepthTex = tex
            return true
        }
        Log.w(TAG, "Shadow FBO ${size}x$size incomplete: 0x${status.toString(16)}, falling back")
        GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
        GLES30.glDeleteTextures(1, intArrayOf(tex), 0)
        return false
    }

    private fun initTerrainShadowTexture() {
        val texs = IntArray(1)
        GLES30.glGenTextures(1, texs, 0)
        terrainShadowTex = texs[0]

        GLES30.glGetIntegerv(GLES30.GL_TEXTURE_BINDING_2D, prevTex2dUnit0, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, terrainShadowTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        terrainShadowPixels.fill(0)
        terrainShadowBuf.clear()
        terrainShadowBuf.put(terrainShadowPixels)
        terrainShadowBuf.position(0)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            GLES30.GL_R8,
            TERRAIN_SHADOW_TEX_SIZE,
            TERRAIN_SHADOW_TEX_SIZE,
            0,
            GLES30.GL_RED,
            GLES30.GL_UNSIGNED_BYTE,
            terrainShadowBuf,
        )
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, prevTex2dUnit0[0])
    }

    private fun initGeometryBuffers() {
        val vaos = IntArray(1)
        val vbos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(1, vbos, 0)
        vao = vaos[0]
        vbo = vbos[0]

        GLES30.glGetIntegerv(GLES30.GL_VERTEX_ARRAY_BINDING, prevVao, 0)
        GLES30.glGetIntegerv(GLES30.GL_ARRAY_BUFFER_BINDING, prevArrayBuffer, 0)

        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)

        // location 0: vec3 a_pos
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, BuildingMesh3D.STRIDE_BYTES, 0)
        // location 1: vec3 a_normal
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, BuildingMesh3D.STRIDE_BYTES, 3 * 4)
        // location 2: vec2 a_meta (ao, isRoof)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, BuildingMesh3D.STRIDE_BYTES, 6 * 4)

        GLES30.glBindVertexArray(prevVao[0])
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, prevArrayBuffer[0])
    }

    private fun setRgbUniform(location: Int, argb: Int) {
        GLES30.glUniform3f(
            location,
            Color.red(argb) / 255f,
            Color.green(argb) / 255f,
            Color.blue(argb) / 255f,
        )
    }

    private fun linkProgram(vertSrc: String, fragSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertSrc)
        if (vs == 0) return 0
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragSrc)
        if (fs == 0) {
            GLES30.glDeleteShader(vs)
            return 0
        }
        val program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, vs)
        GLES30.glAttachShader(program, fs)
        GLES30.glLinkProgram(program)
        val linked = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, linked, 0)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (linked[0] == 0) {
            Log.e(TAG, "Program link error: ${GLES30.glGetProgramInfoLog(program)}")
            GLES30.glDeleteProgram(program)
            return 0
        }
        return program
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            Log.e(TAG, "Shader compile error: ${GLES30.glGetShaderInfoLog(shader)}")
            GLES30.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    companion object {
        private const val TAG = "GlBuildingShadow"
        private const val MAX_SHADOW_MAP_SIZE = 4096
        private const val DEFAULT_SHADOW_MAP_SIZE = 2048
        private const val TERRAIN_SHADOW_TEX_SIZE = 64

        private const val SHADOW_VERTEX_SHADER = """#version 300 es
precision highp float;

layout(location = 0) in vec3 a_pos;
uniform mat4 u_lightVP;

void main() {
    gl_Position = u_lightVP * vec4(a_pos, 1.0);
}
"""

        private const val SHADOW_FRAGMENT_SHADER = """#version 300 es
precision mediump float;

void main() {
    // Depth-only pass
}
"""

        private const val MAIN_VERTEX_SHADER = """#version 300 es
precision highp float;

layout(location = 0) in vec3 a_pos;
layout(location = 1) in vec3 a_normal;
layout(location = 2) in vec2 a_meta;

uniform mat4 u_mvp;
uniform mat4 u_lightVP;
uniform vec3 u_sunDir;
uniform float u_normalBiasScale;
uniform vec4 u_terrainBounds; // (minX, minY, invSpanX, invSpanY)

out vec3 v_normal;
out vec4 v_lightPos;
out vec2 v_meta;
out vec2 v_terrainUv;

void main() {
    gl_Position = u_mvp * vec4(a_pos, 1.0);
    v_normal = a_normal;
    v_meta = a_meta;

    // Millimeter-scale offset on direct sunlit walls prevents early shadow catch; cubic ramp protects grazing faces
    vec3 N = normalize(a_normal);
    float ndotl = max(dot(N, normalize(u_sunDir)), 0.0);
    float grazing = 1.0 - ndotl;
    float normalOffset = u_normalBiasScale * (0.04 + 0.96 * grazing * grazing * grazing);
    vec3 biasedPos = a_pos + N * normalOffset;
    v_lightPos = u_lightVP * vec4(biasedPos, 1.0);

    v_terrainUv = vec2(
        (a_pos.x - u_terrainBounds.x) * u_terrainBounds.z,
        (a_pos.y - u_terrainBounds.y) * u_terrainBounds.w
    );
}
"""

        private const val MAIN_FRAGMENT_SHADER = """#version 300 es
precision highp float;
precision highp sampler2DShadow;

in vec3 v_normal;
in vec4 v_lightPos;
in vec2 v_meta;
in vec2 v_terrainUv;

uniform vec3 u_sunDir;
uniform vec3 u_sunColor;
uniform float u_directIntensity;
uniform vec3 u_ambientColor;
uniform float u_ambientIntensity;
uniform vec3 u_buildingColor;
uniform vec3 u_shadowColor;
uniform float u_shadowOpacity;
uniform float u_shadowTexelStep;
uniform sampler2DShadow u_shadowMap;
uniform sampler2D u_terrainShadowMap;
uniform float u_terrainShadowOpacity;

out vec4 fragColor;

float sampleShadowPcf(vec3 projCoords, float depthBias) {
    // Smooth border fade near the outer 4% of the shadow frustum to avoid hard cutoffs
    vec2 edge = min(projCoords.xy, 1.0 - projCoords.xy);
    float edgeFade = smoothstep(0.0, 0.04, min(edge.x, edge.y));
    if (edgeFade <= 0.001 || projCoords.z >= 1.0 || projCoords.z <= 0.0) {
        return 1.0;
    }

    float z = clamp(projCoords.z - depthBias, 0.0, 1.0);
    float r1 = 0.35 * u_shadowTexelStep;
    float r2 = 0.15 * u_shadowTexelStep;

    // 4-tap Rotated Grid (RGSS) hardware-PCF eliminates axis-aligned stair-steps while staying razor-sharp
    float lit = 0.0;
    lit += texture(u_shadowMap, vec3(projCoords.xy + vec2( r2,  r1), z));
    lit += texture(u_shadowMap, vec3(projCoords.xy + vec2( r1, -r2), z));
    lit += texture(u_shadowMap, vec3(projCoords.xy + vec2(-r2, -r1), z));
    lit += texture(u_shadowMap, vec3(projCoords.xy + vec2(-r1,  r2), z));
    lit *= 0.25;

    // Crisp anti-aliased threshold keeps walls cleanly sunlit until the shadow edge truly reaches them
    lit = smoothstep(0.18, 0.82, lit);

    return mix(1.0, lit, edgeFade);
}

void main() {
    vec3 N = normalize(v_normal);
    vec3 L = normalize(u_sunDir);
    float ndotl = max(dot(N, L), 0.0);

    float aoFactor = mix(0.84, 1.0, clamp(v_meta.x, 0.0, 1.0));
    float isRoof = v_meta.y;

    // Subtle hemisphere sky-to-ground gradient keeps shadowed facades richly legible
    float hemi = mix(0.76, 1.08, N.z * 0.5 + 0.5);
    float roofLift = mix(1.0, 1.05, isRoof);

    // Building-on-building cast shadow (only modulates sunlit surfaces where ndotl > 0)
    float buildingLit = 1.0;
    if (u_shadowOpacity > 0.005 && ndotl > 0.001) {
        vec3 proj = v_lightPos.xyz / v_lightPos.w;
        proj = proj * 0.5 + 0.5;
        float depthBias = mix(0.0005, 0.0018, 1.0 - ndotl);
        float pcfLit = sampleShadowPcf(proj, depthBias);
        // Scale cast shadow contrast cohesively with ground shadow opacity across twilight fade
        float shadowStrength = clamp(u_shadowOpacity * 1.85, 0.0, 1.0);
        buildingLit = mix(1.0, pcfLit, shadowStrength);
    }

    // Mountain / valley terrain shadow attenuation on building walls & roofs
    float terrainShade = 0.0;
    if (u_terrainShadowOpacity > 0.005) {
        vec2 tuv = clamp(v_terrainUv, 0.0, 1.0);
        terrainShade = texture(u_terrainShadowMap, tuv).r * clamp(u_terrainShadowOpacity * 1.85, 0.0, 1.0);
    }

    float directVis = buildingLit * (1.0 - terrainShade);
    float castOcclusion = clamp(1.0 - directVis, 0.0, 1.0);

    // Warm direct sunlight + cool sky ambient light matching ShadeMapLighting keyframes
    vec3 ambientTerm = u_ambientColor * (u_ambientIntensity * 1.45 * hemi * aoFactor);
    vec3 directTerm = u_sunColor * (u_directIntensity * 1.05 * ndotl * directVis);

    vec3 baseLit = u_buildingColor * roofLift * (ambientTerm + directTerm);

    // Blend subtle cool shadow hue onto cast-shadowed sunlit walls so ground -> wall transition is seamless
    float wallShadowTintAmount = castOcclusion * ndotl * u_shadowOpacity * 0.42;
    vec3 tinted = mix(baseLit, mix(baseLit * 0.62, u_shadowColor, 0.35), wallShadowTintAmount);

    fragColor = vec4(clamp(tinted, 0.0, 1.0), 1.0);
}
"""
    }
}

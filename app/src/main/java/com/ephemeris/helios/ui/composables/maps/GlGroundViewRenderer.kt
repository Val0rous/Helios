package com.ephemeris.helios.ui.composables.maps

import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * Immutable frame state pushed from Compose onto the GL thread with zero synchronization stalls.
 */
internal class GroundViewRenderState(
    val rWorld: FloatArray,
    val fov: ArCameraFov,
    val eyeHeightAboveGroundM: Float,
    val sunAzimuthDeg: Double,
    val sunAltitudeDeg: Double,
    val moonAzimuthDeg: Double,
    val moonAltitudeDeg: Double,
    val moonIlluminationFraction: Float,
    val eyeOffsetEastM: Float = 0f,
    val eyeOffsetNorthM: Float = 0f,
    val eyeElevRelM: Float = eyeHeightAboveGroundM,
    val enuToEclipticMat3: FloatArray = IDENTITY_MAT3,
    val enuToGalacticMat3: FloatArray = IDENTITY_MAT3,
    val showMilkyWay: Boolean = true,
    val showStreetPanorama: Boolean = false,
    val solarEclipseDimming: Float = 0f,
    val lunarEclipseDimming: Float = 0f,
    val bloodMoonIntensity: Float = 0f,
) {
    companion object {
        val IDENTITY_MAT3 = floatArrayOf(
            1f, 0f, 0f,
            0f, 1f, 0f,
            0f, 0f, 1f,
        )
    }
}

private data class PendingStreetPanorama(
    val id: String,
    val bitmap: Bitmap,
    val headingDeg: Float,
    val isPano: Boolean,
)

/**
 * Pure OpenGL ES 3.0 first-person 3D atmospheric sky, topographic terrain, and 360° street
 * panorama renderer with zero paid map SDK dependencies.
 *
 * - **Pass 1 (Sky Dome):** Fullscreen Rayleigh/Mie physically-inspired atmospheric gradient
 *   driven by real-time Sun/Moon positions + twilight glow + ecliptic-locked stars at night.
 * - **Pass 2 (3D Terrain):** Depth-tested radial polar terrain mesh built from Terrarium DEM
 *   tiles with slope/elevation biome shading, subtle `fwidth`-antialiased topographic contours,
 *   real-time Sun & Moon illumination, coastal specular sheen, and azimuth-matched aerial
 *   perspective fog that blends distant mountain ridges seamlessly into the sky horizon.
 * - **Street Panorama Mode (Panoramax / Mapillary):** Fullscreen equirectangular 360° sphere
 *   aligned to True North via capture heading (or perspective-projected directional photo
 *   composited over the 3D terrain backdrop for non-360° captures).
 */
internal class GlGroundViewRenderer : GLSurfaceView.Renderer {

    private val stateRef = AtomicReference<GroundViewRenderState?>(null)
    private val pendingMeshRef = AtomicReference<GroundViewTerrainMesh?>(null)
    private val pendingPanoRef = AtomicReference<PendingStreetPanorama?>(null)

    private var viewportWidth = 1
    private var viewportHeight = 1

    // Sky shader program & uniforms
    private var skyProgram = 0
    private var skyVao = 0
    private var uSkyRight = -1
    private var uSkyUp = -1
    private var uSkyForward = -1
    private var uSkyTanHalfFov = -1
    private var uSkySunDir = -1
    private var uSkyMoonDir = -1
    private var uSkySunAlt = -1
    private var uSkyMoonIllum = -1
    private var uSkyEnuToEcliptic = -1
    private var uSkyEnuToGalactic = -1
    private var uSkyShowMilkyWay = -1
    private var uSkySolarEclipseDim = -1
    private var uSkyLunarEclipseDim = -1
    private var uSkyBloodMoon = -1

    // Street panorama shader program & uniforms
    private var panoProgram = 0
    private var panoTextureId = 0
    private var uPanoRight = -1
    private var uPanoUp = -1
    private var uPanoForward = -1
    private var uPanoTanHalfFov = -1
    private var uPanoHeadingRad = -1
    private var uPanoIsEquirect = -1
    private var uPanoAspect = -1
    private var uPanoTex = -1
    private var uploadedPanoId: String? = null
    private var panoLoaded = false
    private var panoHeadingRadValue = 0f
    private var panoIsEquirectValue = true
    private var panoAspectValue = 1.5f

    // Terrain shader program & uniforms
    private var terrainProgram = 0
    private var uTerrainViewProj = -1
    private var uTerrainEyePos = -1
    private var uTerrainSunDir = -1
    private var uTerrainMoonDir = -1
    private var uTerrainSunAlt = -1
    private var uTerrainMoonIllum = -1
    private var uTerrainSolarEclipseDim = -1
    private var uTerrainLunarEclipseDim = -1
    private var uTerrainBloodMoon = -1

    // Terrain mesh GPU buffers
    private var terrainVao = 0
    private var terrainVbo = 0
    private var terrainIbo = 0
    private var uploadedVertexData: FloatArray? = null
    private var uploadedIndexCount = 0

    // Fallback flat horizon disk while initial DEM tiles load
    private var fallbackVao = 0
    private var fallbackVbo = 0
    private var fallbackIbo = 0
    private var fallbackIndexCount = 0

    // Pre-allocated scratch matrices (zero per-frame allocations)
    private val viewMatrix = FloatArray(16)
    private val projMatrix = FloatArray(16)
    private val viewProjMatrix = FloatArray(16)

    fun updateRenderState(state: GroundViewRenderState) {
        stateRef.set(state)
    }

    fun updateTerrainMesh(mesh: GroundViewTerrainMesh) {
        pendingMeshRef.set(mesh)
    }

    fun updateStreetPanorama(id: String, bitmap: Bitmap, headingDeg: Float, isPano: Boolean) {
        pendingPanoRef.set(
            PendingStreetPanorama(
                id = id,
                bitmap = bitmap,
                headingDeg = headingDeg,
                isPano = isPano,
            ),
        )
    }

    fun clearStreetPanorama() {
        pendingPanoRef.set(null)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0.04f, 0.06f, 0.11f, 1f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        skyProgram = linkProgram(SKY_VERTEX_SHADER, SKY_FRAGMENT_SHADER)
        panoProgram = linkProgram(SKY_VERTEX_SHADER, PANO_FRAGMENT_SHADER)
        terrainProgram = linkProgram(TERRAIN_VERTEX_SHADER, TERRAIN_FRAGMENT_SHADER)

        if (skyProgram != 0) {
            uSkyRight = GLES30.glGetUniformLocation(skyProgram, "uCamRight")
            uSkyUp = GLES30.glGetUniformLocation(skyProgram, "uCamUp")
            uSkyForward = GLES30.glGetUniformLocation(skyProgram, "uCamForward")
            uSkyTanHalfFov = GLES30.glGetUniformLocation(skyProgram, "uTanHalfFov")
            uSkySunDir = GLES30.glGetUniformLocation(skyProgram, "uSunDir")
            uSkyMoonDir = GLES30.glGetUniformLocation(skyProgram, "uMoonDir")
            uSkySunAlt = GLES30.glGetUniformLocation(skyProgram, "uSunAltDeg")
            uSkyMoonIllum = GLES30.glGetUniformLocation(skyProgram, "uMoonIllum")
            uSkyEnuToEcliptic = GLES30.glGetUniformLocation(skyProgram, "uEnuToEcliptic")
            uSkyEnuToGalactic = GLES30.glGetUniformLocation(skyProgram, "uEnuToGalactic")
            uSkyShowMilkyWay = GLES30.glGetUniformLocation(skyProgram, "uShowMilkyWay")
            uSkySolarEclipseDim = GLES30.glGetUniformLocation(skyProgram, "uSolarEclipseDim")
            uSkyLunarEclipseDim = GLES30.glGetUniformLocation(skyProgram, "uLunarEclipseDim")
            uSkyBloodMoon = GLES30.glGetUniformLocation(skyProgram, "uBloodMoon")
        }

        if (panoProgram != 0) {
            uPanoRight = GLES30.glGetUniformLocation(panoProgram, "uCamRight")
            uPanoUp = GLES30.glGetUniformLocation(panoProgram, "uCamUp")
            uPanoForward = GLES30.glGetUniformLocation(panoProgram, "uCamForward")
            uPanoTanHalfFov = GLES30.glGetUniformLocation(panoProgram, "uTanHalfFov")
            uPanoHeadingRad = GLES30.glGetUniformLocation(panoProgram, "uPanoHeadingRad")
            uPanoIsEquirect = GLES30.glGetUniformLocation(panoProgram, "uPanoIsEquirect")
            uPanoAspect = GLES30.glGetUniformLocation(panoProgram, "uPanoAspect")
            uPanoTex = GLES30.glGetUniformLocation(panoProgram, "uPanoTex")
        }

        if (terrainProgram != 0) {
            uTerrainViewProj = GLES30.glGetUniformLocation(terrainProgram, "uViewProj")
            uTerrainEyePos = GLES30.glGetUniformLocation(terrainProgram, "uEyePos")
            uTerrainSunDir = GLES30.glGetUniformLocation(terrainProgram, "uSunDir")
            uTerrainMoonDir = GLES30.glGetUniformLocation(terrainProgram, "uMoonDir")
            uTerrainSunAlt = GLES30.glGetUniformLocation(terrainProgram, "uSunAltDeg")
            uTerrainMoonIllum = GLES30.glGetUniformLocation(terrainProgram, "uMoonIllum")
            uTerrainSolarEclipseDim = GLES30.glGetUniformLocation(terrainProgram, "uSolarEclipseDim")
            uTerrainLunarEclipseDim = GLES30.glGetUniformLocation(terrainProgram, "uLunarEclipseDim")
            uTerrainBloodMoon = GLES30.glGetUniformLocation(terrainProgram, "uBloodMoon")
        }

        val vaos = IntArray(3)
        GLES30.glGenVertexArrays(3, vaos, 0)
        skyVao = vaos[0]
        terrainVao = vaos[1]
        fallbackVao = vaos[2]

        val bufs = IntArray(4)
        GLES30.glGenBuffers(4, bufs, 0)
        terrainVbo = bufs[0]
        terrainIbo = bufs[1]
        fallbackVbo = bufs[2]
        fallbackIbo = bufs[3]

        val texs = IntArray(1)
        GLES30.glGenTextures(1, texs, 0)
        panoTextureId = texs[0]
        uploadedPanoId = null
        panoLoaded = false

        uploadedVertexData = null
        uploadedIndexCount = 0
        buildFallbackGroundPlane()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, viewportWidth, viewportHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        val state = stateRef.get() ?: return

        val pending = pendingMeshRef.get()
        if (pending != null && pending.vertexData !== uploadedVertexData) {
            uploadTerrainMesh(pending)
            uploadedVertexData = pending.vertexData
        }

        val pendingPano = pendingPanoRef.get()
        if (pendingPano == null) {
            panoLoaded = false
            uploadedPanoId = null
        } else if (pendingPano.id != uploadedPanoId && !pendingPano.bitmap.isRecycled) {
            uploadStreetPanoramaTexture(pendingPano)
        }

        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        val r = state.rWorld
        val rx = r[0]; val ry = r[3]; val rz = r[6]
        val ux = r[1]; val uy = r[4]; val uz = r[7]
        val fx = -r[2]; val fy = -r[5]; val fz = -r[8]

        // Fullscreen 360° equirectangular panorama replaces the synthetic sky & terrain
        if (state.showStreetPanorama && panoLoaded && panoIsEquirectValue && panoProgram != 0) {
            drawStreetPanoramaPass(rx, ry, rz, ux, uy, uz, fx, fy, fz, state.fov, blendOverTerrain = false)
            return
        }

        val sunAzRad = Math.toRadians(state.sunAzimuthDeg)
        val sunAltRad = Math.toRadians(state.sunAltitudeDeg)
        val sunX = (cos(sunAltRad) * sin(sunAzRad)).toFloat()
        val sunY = (cos(sunAltRad) * cos(sunAzRad)).toFloat()
        val sunZ = sin(sunAltRad).toFloat()

        val moonAzRad = Math.toRadians(state.moonAzimuthDeg)
        val moonAltRad = Math.toRadians(state.moonAltitudeDeg)
        val moonX = (cos(moonAltRad) * sin(moonAzRad)).toFloat()
        val moonY = (cos(moonAltRad) * cos(moonAzRad)).toFloat()
        val moonZ = sin(moonAltRad).toFloat()

        // 1. Atmospheric Sky Pass (no depth write)
        if (skyProgram != 0) {
            GLES30.glDepthMask(false)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glUseProgram(skyProgram)
            GLES30.glUniform3f(uSkyRight, rx, ry, rz)
            GLES30.glUniform3f(uSkyUp, ux, uy, uz)
            GLES30.glUniform3f(uSkyForward, fx, fy, fz)
            GLES30.glUniform2f(uSkyTanHalfFov, state.fov.tanHalfFovX, state.fov.tanHalfFovY)
            GLES30.glUniform3f(uSkySunDir, sunX, sunY, sunZ)
            GLES30.glUniform3f(uSkyMoonDir, moonX, moonY, moonZ)
            GLES30.glUniform1f(uSkySunAlt, state.sunAltitudeDeg.toFloat())
            GLES30.glUniform1f(uSkyMoonIllum, state.moonIlluminationFraction)
            if (uSkyEnuToEcliptic >= 0 && state.enuToEclipticMat3.size >= 9) {
                GLES30.glUniformMatrix3fv(uSkyEnuToEcliptic, 1, false, state.enuToEclipticMat3, 0)
            }
            if (uSkyEnuToGalactic >= 0 && state.enuToGalacticMat3.size >= 9) {
                GLES30.glUniformMatrix3fv(uSkyEnuToGalactic, 1, false, state.enuToGalacticMat3, 0)
            }
            if (uSkyShowMilkyWay >= 0) {
                GLES30.glUniform1f(uSkyShowMilkyWay, if (state.showMilkyWay) 1f else 0f)
            }
            if (uSkySolarEclipseDim >= 0) {
                GLES30.glUniform1f(uSkySolarEclipseDim, state.solarEclipseDimming)
            }
            if (uSkyLunarEclipseDim >= 0) {
                GLES30.glUniform1f(uSkyLunarEclipseDim, state.lunarEclipseDimming)
            }
            if (uSkyBloodMoon >= 0) {
                GLES30.glUniform1f(uSkyBloodMoon, state.bloodMoonIntensity)
            }

            GLES30.glBindVertexArray(skyVao)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
            GLES30.glBindVertexArray(0)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glDepthMask(true)
        }

        // 2. 3D Topographic Terrain Pass
        if (terrainProgram != 0) {
            val eyeX = state.eyeOffsetEastM
            val eyeY = state.eyeOffsetNorthM
            val eyeZ = state.eyeElevRelM
            GroundViewCameraMath.buildGlViewMatrix(r, eyeX, eyeY, eyeZ, viewMatrix)
            GroundViewCameraMath.buildGlProjectionMatrix(
                fov = state.fov,
                nearM = NEAR_PLANE_M,
                farM = FAR_PLANE_M,
                out = projMatrix,
            )
            multiplyMat4(projMatrix, viewMatrix, viewProjMatrix)

            GLES30.glUseProgram(terrainProgram)
            GLES30.glUniformMatrix4fv(uTerrainViewProj, 1, false, viewProjMatrix, 0)
            GLES30.glUniform3f(uTerrainEyePos, eyeX, eyeY, eyeZ)
            GLES30.glUniform3f(uTerrainSunDir, sunX, sunY, sunZ)
            GLES30.glUniform3f(uTerrainMoonDir, moonX, moonY, moonZ)
            GLES30.glUniform1f(uTerrainSunAlt, state.sunAltitudeDeg.toFloat())
            GLES30.glUniform1f(uTerrainMoonIllum, state.moonIlluminationFraction)
            if (uTerrainSolarEclipseDim >= 0) {
                GLES30.glUniform1f(uTerrainSolarEclipseDim, state.solarEclipseDimming)
            }
            if (uTerrainLunarEclipseDim >= 0) {
                GLES30.glUniform1f(uTerrainLunarEclipseDim, state.lunarEclipseDimming)
            }
            if (uTerrainBloodMoon >= 0) {
                GLES30.glUniform1f(uTerrainBloodMoon, state.bloodMoonIntensity)
            }

            if (uploadedIndexCount > 0) {
                GLES30.glBindVertexArray(terrainVao)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, uploadedIndexCount, GLES30.GL_UNSIGNED_INT, 0)
                GLES30.glBindVertexArray(0)
            } else if (fallbackIndexCount > 0) {
                GLES30.glBindVertexArray(fallbackVao)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, fallbackIndexCount, GLES30.GL_UNSIGNED_INT, 0)
                GLES30.glBindVertexArray(0)
            }
        }

        // 3. Directional (non-360°) street photo composited cleanly onto its real-world bearing
        if (state.showStreetPanorama && panoLoaded && !panoIsEquirectValue && panoProgram != 0) {
            drawStreetPanoramaPass(rx, ry, rz, ux, uy, uz, fx, fy, fz, state.fov, blendOverTerrain = true)
        }
    }

    private fun uploadStreetPanoramaTexture(pano: PendingStreetPanorama) {
        if (panoTextureId == 0) return
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, panoTextureId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(
            GLES30.GL_TEXTURE_2D,
            GLES30.GL_TEXTURE_WRAP_S,
            if (pano.isPano) GLES30.GL_REPEAT else GLES30.GL_CLAMP_TO_EDGE,
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, pano.bitmap, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)

        panoHeadingRadValue = Math.toRadians(pano.headingDeg.toDouble()).toFloat()
        panoIsEquirectValue = pano.isPano
        panoAspectValue = (pano.bitmap.width.toFloat() / pano.bitmap.height.coerceAtLeast(1)).coerceIn(0.45f, 3.0f)
        uploadedPanoId = pano.id
        panoLoaded = true
    }

    private fun drawStreetPanoramaPass(
        rx: Float,
        ry: Float,
        rz: Float,
        ux: Float,
        uy: Float,
        uz: Float,
        fx: Float,
        fy: Float,
        fz: Float,
        fov: ArCameraFov,
        blendOverTerrain: Boolean,
    ) {
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        if (blendOverTerrain) {
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        }

        GLES30.glUseProgram(panoProgram)
        GLES30.glUniform3f(uPanoRight, rx, ry, rz)
        GLES30.glUniform3f(uPanoUp, ux, uy, uz)
        GLES30.glUniform3f(uPanoForward, fx, fy, fz)
        GLES30.glUniform2f(uPanoTanHalfFov, fov.tanHalfFovX, fov.tanHalfFovY)
        GLES30.glUniform1f(uPanoHeadingRad, panoHeadingRadValue)
        GLES30.glUniform1i(uPanoIsEquirect, if (panoIsEquirectValue) 1 else 0)
        GLES30.glUniform1f(uPanoAspect, panoAspectValue)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, panoTextureId)
        GLES30.glUniform1i(uPanoTex, 0)

        GLES30.glBindVertexArray(skyVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glBindVertexArray(0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)

        if (blendOverTerrain) {
            GLES30.glDisable(GLES30.GL_BLEND)
        }
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
    }

    private fun uploadTerrainMesh(mesh: GroundViewTerrainMesh) {
        val vBuf: FloatBuffer = ByteBuffer.allocateDirect(mesh.vertexData.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(mesh.vertexData)
                position(0)
            }
        val iBuf: IntBuffer = ByteBuffer.allocateDirect(mesh.indices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asIntBuffer()
            .apply {
                put(mesh.indices)
                position(0)
            }

        bindTerrainVertexAttributes(terrainVao, terrainVbo, terrainIbo, vBuf, mesh.vertexData.size * 4, iBuf, mesh.indices.size * 4)
        uploadedIndexCount = mesh.indices.size
    }

    private fun buildFallbackGroundPlane() {
        // Lightweight flat horizon disk (72 sectors × 6 rings) shown seamlessly while DEM loads
        val sectors = 72
        val rings = floatArrayOf(40f, 300f, 2_000f, 10_000f, 30_000f, 60_000f)
        val totalVerts = 1 + sectors * rings.size
        val fpv = GroundViewTerrainMesh.FLOATS_PER_VERTEX
        val verts = FloatArray(totalVerts * fpv)

        // Center
        verts[5] = 1f; verts[6] = 120f; verts[7] = 0f

        for (rIdx in rings.indices) {
            val d = rings[rIdx]
            val zDrop = GroundViewCameraMath.curvedEarthDropMeters(d.toDouble()).toFloat()
            for (s in 0 until sectors) {
                val rad = (2.0 * Math.PI * s) / sectors
                val v = 1 + rIdx * sectors + s
                val off = v * fpv
                verts[off] = (d * sin(rad)).toFloat()
                verts[off + 1] = (d * cos(rad)).toFloat()
                verts[off + 2] = zDrop
                verts[off + 3] = 0f
                verts[off + 4] = 0f
                verts[off + 5] = 1f
                verts[off + 6] = 120f
                verts[off + 7] = d
            }
        }

        val triCount = sectors + (rings.size - 1) * sectors * 2
        val idx = IntArray(triCount * 3)
        var p = 0
        for (s in 0 until sectors) {
            val sn = (s + 1) % sectors
            idx[p++] = 0; idx[p++] = 1 + sn; idx[p++] = 1 + s
        }
        for (r in 0 until rings.size - 1) {
            val row0 = 1 + r * sectors
            val row1 = 1 + (r + 1) * sectors
            for (s in 0 until sectors) {
                val sn = (s + 1) % sectors
                idx[p++] = row0 + s; idx[p++] = row0 + sn; idx[p++] = row1 + s
                idx[p++] = row0 + sn; idx[p++] = row1 + sn; idx[p++] = row1 + s
            }
        }

        val vBuf = ByteBuffer.allocateDirect(verts.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(verts); position(0) }
        val iBuf = ByteBuffer.allocateDirect(idx.size * 4)
            .order(ByteOrder.nativeOrder()).asIntBuffer().apply { put(idx); position(0) }

        bindTerrainVertexAttributes(fallbackVao, fallbackVbo, fallbackIbo, vBuf, verts.size * 4, iBuf, idx.size * 4)
        fallbackIndexCount = idx.size
    }

    private fun bindTerrainVertexAttributes(
        vao: Int,
        vbo: Int,
        ibo: Int,
        vBuf: FloatBuffer,
        vBytes: Int,
        iBuf: IntBuffer,
        iBytes: Int,
    ) {
        val stride = GroundViewTerrainMesh.FLOATS_PER_VERTEX * 4
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vBytes, vBuf, GLES30.GL_STATIC_DRAW)

        // location 0: aPos (vec3)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        // location 1: aNormal (vec3)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
        // location 2: aMeta (vec2 = elevAsl, distMeters)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, stride, 6 * 4)

        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, iBytes, iBuf, GLES30.GL_STATIC_DRAW)

        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    private fun multiplyMat4(a: FloatArray, b: FloatArray, out: FloatArray) {
        for (col in 0 until 4) {
            val c = col * 4
            val b0 = b[c]; val b1 = b[c + 1]; val b2 = b[c + 2]; val b3 = b[c + 3]
            out[c] = a[0] * b0 + a[4] * b1 + a[8] * b2 + a[12] * b3
            out[c + 1] = a[1] * b0 + a[5] * b1 + a[9] * b2 + a[13] * b3
            out[c + 2] = a[2] * b0 + a[6] * b1 + a[10] * b2 + a[14] * b3
            out[c + 3] = a[3] * b0 + a[7] * b1 + a[11] * b2 + a[15] * b3
        }
    }

    private fun linkProgram(vertSrc: String, fragSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragSrc)
        if (vs == 0 || fs == 0) return 0
        val program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, vs)
        GLES30.glAttachShader(program, fs)
        GLES30.glLinkProgram(program)
        val status = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (status[0] == 0) {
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
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "Shader compile error: ${GLES30.glGetShaderInfoLog(shader)}")
            GLES30.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    companion object {
        private const val TAG = "GlGroundViewRenderer"
        private const val NEAR_PLANE_M = 1.2f
        private const val FAR_PLANE_M = 80_000.0f

        private const val SKY_VERTEX_SHADER = """#version 300 es
            out vec2 vNdc;
            void main() {
                vec2 pos = vec2(
                    (gl_VertexID == 1) ? 3.0 : -1.0,
                    (gl_VertexID == 2) ? 3.0 : -1.0
                );
                vNdc = pos;
                gl_Position = vec4(pos, 0.9999, 1.0);
            }
        """

        // Shared atmospheric palette helper inlined into both sky & terrain shaders so distant
        // ridges dissolve seamlessly into the exact azimuth-dependent horizon sky color.
        private const val SHARED_SKY_GLSL = """
            vec3 computeSkyColor(
                vec3 rayDir,
                vec3 sunDir,
                vec3 moonDir,
                float sunAltDeg,
                float moonIllum,
                float solarEclipseDim,
                float lunarEclipseDim,
                float bloodMoon
            ) {
                float elev = clamp(rayDir.z, -0.35, 1.0);
                float horizonFactor = pow(1.0 - clamp(elev, 0.0, 1.0), 2.8);

                // Smooth day -> golden -> twilight -> night weights
                float dayW = smoothstep(-2.0, 14.0, sunAltDeg);
                float goldenW = smoothstep(-5.5, 1.5, sunAltDeg) * (1.0 - smoothstep(4.0, 16.0, sunAltDeg));
                float twilightW = smoothstep(-14.0, -4.0, sunAltDeg) * (1.0 - smoothstep(-1.0, 5.0, sunAltDeg));

                vec3 nightZenith = vec3(0.020, 0.032, 0.068);
                vec3 nightHorizon = vec3(0.048, 0.072, 0.135);

                vec3 twilightZenith = vec3(0.055, 0.105, 0.240);
                vec3 twilightHorizon = vec3(0.240, 0.200, 0.340);

                vec3 goldenZenith = vec3(0.115, 0.270, 0.560);
                vec3 goldenHorizon = vec3(0.920, 0.530, 0.310);

                vec3 dayZenith = vec3(0.110, 0.340, 0.690);
                vec3 dayHorizon = vec3(0.600, 0.770, 0.910);

                vec3 zenith = mix(nightZenith, twilightZenith, twilightW);
                zenith = mix(zenith, goldenZenith, goldenW);
                zenith = mix(zenith, dayZenith, dayW);

                vec3 horizon = mix(nightHorizon, twilightHorizon, twilightW);
                horizon = mix(horizon, goldenHorizon, goldenW);
                horizon = mix(horizon, dayHorizon, dayW);

                vec3 sky = mix(zenith, horizon, horizonFactor);

                // Directional solar scattering / sunset warm band
                float sunAlign = max(dot(normalize(rayDir), normalize(sunDir)), 0.0);
                float sunsetBand = (goldenW + twilightW * 0.85) * pow(sunAlign, 3.0) * pow(1.0 - clamp(elev, 0.0, 1.0), 1.6);
                sky += vec3(0.98, 0.42, 0.16) * sunsetBand * 0.55 * (1.0 - solarEclipseDim * 0.85);

                // Subtle Mie solar aureole when sun is above -3° (suppressed in totality so corona shines)
                float sunVis = smoothstep(-3.0, 2.0, sunAltDeg);
                sky += mix(vec3(1.0, 0.62, 0.28), vec3(1.0, 0.96, 0.86), dayW) *
                    pow(sunAlign, 28.0) * sunVis * 0.45 * (1.0 - solarEclipseDim);

                // Solar eclipse twilight & 360° totality sunset ring around the entire horizon
                if (solarEclipseDim > 0.001 && sunAltDeg > -6.0) {
                    vec3 totZenith = vec3(0.024, 0.046, 0.118);
                    vec3 totHorizon = vec3(0.360, 0.215, 0.165);
                    float ringFactor = pow(1.0 - clamp(elev, 0.0, 1.0), 3.3);
                    vec3 totSky = mix(totZenith, totHorizon, ringFactor);
                    float eclipseMask = clamp(solarEclipseDim, 0.0, 1.0) * smoothstep(-6.0, 1.0, sunAltDeg);
                    sky = mix(sky, totSky, eclipseMask);
                }

                // Soft lunar halo at night (dims during umbral eclipse & shifts coppery on Blood Moon)
                float nightness = 1.0 - smoothstep(-8.0, 2.0, sunAltDeg);
                float moonVis = smoothstep(-2.0, 5.0, degrees(asin(clamp(moonDir.z, -1.0, 1.0))));
                float moonAlign = max(dot(normalize(rayDir), normalize(moonDir)), 0.0);
                float silverMoonVis = clamp(1.0 - lunarEclipseDim, 0.0, 1.0);
                sky += vec3(0.42, 0.54, 0.78) * pow(moonAlign, 20.0) * nightness * moonVis * moonIllum * silverMoonVis * 0.24;
                if (bloodMoon > 0.02) {
                    sky += vec3(0.62, 0.18, 0.09) * pow(moonAlign, 18.0) * nightness * moonVis * bloodMoon * 0.22;
                }

                // Soft darkened below-horizon backdrop
                if (elev < 0.0) {
                    sky = mix(sky, sky * 0.35, smoothstep(0.0, -0.25, elev));
                }
                return sky;
            }
        """

        private const val SKY_FRAGMENT_SHADER = """#version 300 es
            precision highp float;

            in vec2 vNdc;
            out vec4 fragColor;

            uniform vec3 uCamRight;
            uniform vec3 uCamUp;
            uniform vec3 uCamForward;
            uniform vec2 uTanHalfFov;
            uniform vec3 uSunDir;
            uniform vec3 uMoonDir;
            uniform float uSunAltDeg;
            uniform float uMoonIllum;
            uniform mat3 uEnuToEcliptic;
            uniform mat3 uEnuToGalactic;
            uniform float uShowMilkyWay;
            uniform float uSolarEclipseDim;
            uniform float uLunarEclipseDim;
            uniform float uBloodMoon;

            $SHARED_SKY_GLSL

            float hash31(vec3 p) {
                p = fract(p * vec3(443.8975, 397.2973, 491.1871));
                p += dot(p, p.yxz + 19.19);
                return fract((p.x + p.y) * p.z);
            }

            float valueNoise3(vec3 p) {
                vec3 i = floor(p);
                vec3 f = fract(p);
                vec3 u = f * f * (3.0 - 2.0 * f);

                float n000 = hash31(i + vec3(0.0, 0.0, 0.0));
                float n100 = hash31(i + vec3(1.0, 0.0, 0.0));
                float n010 = hash31(i + vec3(0.0, 1.0, 0.0));
                float n110 = hash31(i + vec3(1.0, 1.0, 0.0));
                float n001 = hash31(i + vec3(0.0, 0.0, 1.0));
                float n101 = hash31(i + vec3(1.0, 0.0, 1.0));
                float n011 = hash31(i + vec3(0.0, 1.0, 1.0));
                float n111 = hash31(i + vec3(1.0, 1.0, 1.0));

                float nx00 = mix(n000, n100, u.x);
                float nx10 = mix(n010, n110, u.x);
                float nx01 = mix(n001, n101, u.x);
                float nx11 = mix(n011, n111, u.x);

                float nxy0 = mix(nx00, nx10, u.y);
                float nxy1 = mix(nx01, nx11, u.y);
                return mix(nxy0, nxy1, u.z);
            }

            float fbm3(vec3 p) {
                float sum = 0.0;
                float amp = 0.54;
                sum += amp * valueNoise3(p);
                p = p * 2.07 + vec3(11.3, 7.1, 5.9);
                amp *= 0.5;
                sum += amp * valueNoise3(p);
                p = p * 2.03 + vec3(-4.7, 13.1, 2.3);
                amp *= 0.5;
                sum += amp * valueNoise3(p);
                return sum;
            }

            void main() {
                vec3 rayDir = normalize(
                    uCamForward +
                    uCamRight * (vNdc.x * uTanHalfFov.x) +
                    uCamUp * (vNdc.y * uTanHalfFov.y)
                );

                vec3 col = computeSkyColor(
                    rayDir,
                    uSunDir,
                    uMoonDir,
                    uSunAltDeg,
                    uMoonIllum,
                    uSolarEclipseDim,
                    uLunarEclipseDim,
                    uBloodMoon
                );

                // Realistic Milky Way band + Galactic Core + Great Rift (3D ground mode only, dark sky gated)
                if (uShowMilkyWay > 0.5 && rayDir.z > 0.005) {
                    float mwSunDark = 1.0 - smoothstep(-16.5, -7.5, uSunAltDeg);
                    if (mwSunDark > 0.01) {
                        vec3 galDir = normalize(uEnuToGalactic * rayDir);
                        float galLat = asin(clamp(galDir.z, -1.0, 1.0));
                        if (abs(galLat) < 0.62) {
                            float galLon = atan(galDir.y, galDir.x);

                            // Moon washout (bright moon above horizon dims Milky Way; umbral lunar eclipse restores it!)
                            float moonAltDeg = degrees(asin(clamp(uMoonDir.z, -1.0, 1.0)));
                            float moonUp = smoothstep(-2.0, 8.0, moonAltDeg);
                            float moonAlign = max(dot(rayDir, normalize(uMoonDir)), 0.0);
                            float effectiveMoonIllum = clamp(uMoonIllum, 0.0, 1.0) * (1.0 - uLunarEclipseDim * 0.92);
                            float moonWashout = 1.0 - moonUp * effectiveMoonIllum * (0.68 + 0.24 * pow(moonAlign, 4.0));
                            float horizonFade = smoothstep(0.01, 0.16, rayDir.z);
                            float mwVis = mwSunDark * clamp(moonWashout, 0.14, 1.0) * horizonFade;

                            // Galactic Core bulge (l=0°, Sagittarius) + Cygnus (+72°) & Carina (-66°) star clouds
                            float coreBulge = exp(-(galLon * galLon) / 0.26 - (galLat * galLat) / 0.044);
                            float cygnusCloud = exp(-pow(galLon - 1.25, 2.0) / 0.22);
                            float carinaCloud = exp(-pow(galLon + 1.15, 2.0) / 0.24);
                            float lonProfile = 0.42 + 0.46 * cos(galLon) + 0.24 * cygnusCloud + 0.22 * carinaCloud;

                            float bandHalfWidth = mix(0.115, 0.205, 0.5 + 0.5 * cos(galLon));
                            float nBroad = fbm3(galDir * 5.2);
                            float nDetail = fbm3(galDir * 13.0 + vec3(2.3, -1.9, 1.1));
                            float warpedLat = galLat + (nBroad - 0.5) * 0.085;

                            float mainBand = exp(-(warpedLat * warpedLat) / (2.0 * bandHalfWidth * bandHalfWidth));
                            float outerHalo = exp(-(galLat * galLat) / (2.0 * 0.30 * 0.30)) * 0.24;

                            // Iconic Great Rift dark dust lane splitting the bright galactic equator
                            float riftLonMask = smoothstep(-1.15, -0.30, galLon) * (1.0 - smoothstep(1.05, 1.75, galLon));
                            float riftNoise = fbm3(galDir * 9.5 + vec3(-3.1, 4.2, 0.7));
                            float riftOffset = galLat - 0.012 + (riftNoise - 0.5) * 0.055;
                            float dustRift = exp(-(riftOffset * riftOffset) / (2.0 * 0.036 * 0.036)) *
                                riftLonMask * smoothstep(0.32, 0.68, riftNoise);

                            float cloudTex = mix(0.68, 1.32, nDetail);
                            float bandIntensity = (mainBand * lonProfile * cloudTex + outerHalo) * (1.0 - dustRift * 0.74);
                            float coreGlow = coreBulge * (0.72 + 0.42 * nDetail) * (1.0 - dustRift * 0.45);

                            vec3 haloCol = vec3(0.24, 0.31, 0.46);
                            vec3 cloudCol = vec3(0.56, 0.62, 0.74);
                            vec3 coreCol = vec3(0.84, 0.71, 0.54);

                            vec3 mwCol = haloCol * outerHalo * 0.55 +
                                cloudCol * bandIntensity * 0.25 +
                                coreCol * coreGlow * 0.30;

                            // Unresolved faint star-dust shimmer concentrated inside the Milky Way clouds
                            vec3 mwCell = floor(galDir * 340.0);
                            float mwRnd = hash31(mwCell);
                            if (mwRnd > 0.992 && bandIntensity > 0.22) {
                                vec3 mwCenter = normalize(mwCell + 0.5);
                                float md = length(galDir - mwCenter) * 340.0;
                                float dustStar = smoothstep(0.42, 0.06, md) * ((mwRnd - 0.992) / 0.008);
                                mwCol += mix(cloudCol, coreCol, coreBulge) * dustStar * bandIntensity * 0.36;
                            }

                            col += mwCol * mwVis;
                        }
                    }
                }

                // Sidereal/ecliptic-locked procedural starfield (also revealed during solar totality!)
                float nightStarVis = 1.0 - smoothstep(-12.0, -3.5, uSunAltDeg);
                float totalityStarVis = smoothstep(0.75, 1.0, uSolarEclipseDim) * 0.78;
                float starVisibility = max(nightStarVis, totalityStarVis) * smoothstep(0.02, 0.20, rayDir.z);
                if (starVisibility > 0.01) {
                    vec3 eclDir = normalize(uEnuToEcliptic * rayDir);
                    vec3 cell = floor(eclDir * 240.0);
                    float rnd = hash31(cell);
                    if (rnd > 0.9964) {
                        vec3 center = normalize(cell + 0.5);
                        float d = length(eclDir - center) * 240.0;
                        float mag = (rnd - 0.9964) / 0.0036;
                        float brightness = smoothstep(0.42, 0.05, d) * (0.35 + 0.65 * mag * mag);
                        // Subtle natural blue-white to warm-white star temperature tint
                        float temp = fract(rnd * 137.3);
                        vec3 starTint = mix(vec3(0.78, 0.86, 1.0), vec3(1.0, 0.93, 0.82), temp);
                        col += starTint * brightness * starVisibility * 0.92;
                    }
                }

                fragColor = vec4(col, 1.0);
            }
        """

        private const val TERRAIN_VERTEX_SHADER = """#version 300 es
            precision highp float;

            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec3 aNormal;
            layout(location = 2) in vec2 aMeta; // x = elevAsl, y = distMeters

            uniform mat4 uViewProj;

            out vec3 vWorldPos;
            out vec3 vNormal;
            out float vElevAsl;
            out float vDistM;

            void main() {
                vWorldPos = aPos;
                vNormal = aNormal;
                vElevAsl = aMeta.x;
                vDistM = aMeta.y;
                gl_Position = uViewProj * vec4(aPos, 1.0);
            }
        """

        private const val TERRAIN_FRAGMENT_SHADER = """#version 300 es
            precision highp float;

            in vec3 vWorldPos;
            in vec3 vNormal;
            in float vElevAsl;
            in float vDistM;

            out vec4 fragColor;

            uniform vec3 uEyePos;
            uniform vec3 uSunDir;
            uniform vec3 uMoonDir;
            uniform float uSunAltDeg;
            uniform float uMoonIllum;
            uniform float uSolarEclipseDim;
            uniform float uLunarEclipseDim;
            uniform float uBloodMoon;

            $SHARED_SKY_GLSL

            void main() {
                vec3 N = normalize(vNormal);
                vec3 V = normalize(uEyePos - vWorldPos);
                vec3 rayDir = -V;
                vec3 L = normalize(uSunDir);
                vec3 Lm = normalize(uMoonDir);

                float slope = 1.0 - clamp(N.z, 0.0, 1.0);
                bool isWater = vElevAsl <= 0.35;

                // Natural hypsometric + slope-aware topographic albedo
                vec3 albedo;
                if (isWater) {
                    albedo = vec3(0.08, 0.19, 0.31);
                } else {
                    vec3 lowland = vec3(0.24, 0.33, 0.22);
                    vec3 foothills = vec3(0.30, 0.35, 0.24);
                    vec3 alpine = vec3(0.45, 0.41, 0.35);
                    vec3 rock = vec3(0.39, 0.37, 0.36);
                    vec3 snow = vec3(0.84, 0.87, 0.91);

                    albedo = mix(lowland, foothills, smoothstep(50.0, 650.0, vElevAsl));
                    albedo = mix(albedo, alpine, smoothstep(650.0, 1850.0, vElevAsl));
                    // Steep slopes expose granite rock at any elevation
                    float rockMask = smoothstep(0.16, 0.42, slope);
                    albedo = mix(albedo, rock, rockMask * 0.82);
                    // Snow-dusted high ridges (less snow on sheer vertical cliffs)
                    float snowMask = smoothstep(1950.0, 2650.0, vElevAsl) * (1.0 - smoothstep(0.26, 0.55, slope));
                    albedo = mix(albedo, snow, snowMask * 0.88);
                }

                // Subtle anti-aliased topographic contour lines (100m minor, 500m major) for spatial readability
                float eyeDistM = length(uEyePos - vWorldPos);
                if (!isWater) {
                    float dElev = max(fwidth(vElevAsl), 0.25);
                    float minorMod = abs(fract(vElevAsl / 100.0 + 0.5) - 0.5) * 100.0;
                    float majorMod = abs(fract(vElevAsl / 500.0 + 0.5) - 0.5) * 500.0;
                    float minorLine = 1.0 - smoothstep(0.0, dElev * 1.15, minorMod);
                    float majorLine = 1.0 - smoothstep(0.0, dElev * 1.65, majorMod);
                    float contourFade = (1.0 - smoothstep(3500.0, 24000.0, eyeDistM)) * smoothstep(25.0, 90.0, eyeDistM);
                    float contourStrength = max(minorLine * 0.08, majorLine * 0.16) * contourFade;
                    albedo = mix(albedo, albedo * 0.62, contourStrength);
                }

                // Live Sun + Moon + Sky Hemisphere illumination (modulated by solar & lunar eclipses)
                float dayW = smoothstep(-2.0, 12.0, uSunAltDeg);
                float goldenW = smoothstep(-4.5, 1.5, uSunAltDeg) * (1.0 - smoothstep(4.0, 15.0, uSunAltDeg));
                float sunVis = smoothstep(-3.0, 2.5, uSunAltDeg);
                float solarRetain = 1.0 - clamp(uSolarEclipseDim, 0.0, 1.0) * 0.96;

                vec3 sunCol = mix(vec3(1.0, 0.52, 0.22), vec3(1.0, 0.96, 0.90), dayW);
                float ndl = max(dot(N, L), 0.0);
                // Soft terrain wrap-diffuse preserves sculpted ridge detail in twilight
                float wrapNdl = max((dot(N, L) + 0.18) / 1.18, 0.0);
                vec3 directLight = sunCol * mix(wrapNdl, ndl, 0.68) * sunVis * mix(0.85, 1.18, dayW) * solarRetain;

                // Cool moonlight illumination on ridges at night (dims & shifts coppery during Blood Moon)
                float nightness = 1.0 - smoothstep(-6.0, 3.0, uSunAltDeg);
                float moonAlt = degrees(asin(clamp(Lm.z, -1.0, 1.0)));
                float moonVis = smoothstep(-1.0, 6.0, moonAlt);
                float ndm = max(dot(N, Lm), 0.0);
                float moonRetain = 1.0 - clamp(uLunarEclipseDim, 0.0, 1.0) * 0.88;
                vec3 moonCol = mix(vec3(0.40, 0.52, 0.76), vec3(0.58, 0.22, 0.14), clamp(uBloodMoon, 0.0, 1.0));
                vec3 moonLight = moonCol * ndm * nightness * moonVis * (0.12 + 0.34 * uMoonIllum) * moonRetain;

                // Hemisphere sky + ground ambient
                vec3 skyAmb = mix(vec3(0.06, 0.09, 0.16), vec3(0.30, 0.42, 0.60), dayW);
                skyAmb = mix(skyAmb, vec3(0.46, 0.32, 0.28), goldenW * 0.55);
                skyAmb = mix(skyAmb, vec3(0.08, 0.10, 0.18), clamp(uSolarEclipseDim, 0.0, 1.0) * smoothstep(-6.0, 1.0, uSunAltDeg));
                vec3 groundAmb = skyAmb * 0.38;
                float hemi = clamp(N.z * 0.5 + 0.5, 0.0, 1.0);
                vec3 ambient = mix(groundAmb, skyAmb, hemi) * mix(0.42, 0.52, dayW);

                vec3 lit = albedo * (ambient + directLight + moonLight);

                // Subtle specular sun/moon path sheen on ocean/lake water
                if (isWater) {
                    vec3 H = normalize(L + V);
                    float spec = pow(max(dot(N, H), 0.0), 64.0) * sunVis * 0.65 * solarRetain;
                    lit += sunCol * spec;
                }

                // Azimuth-matched aerial perspective fog dissolving distant ridges into the horizon sky
                vec3 horizonRay = normalize(vec3(rayDir.x, rayDir.y, max(rayDir.z, 0.015)));
                vec3 fogColor = computeSkyColor(
                    horizonRay,
                    uSunDir,
                    uMoonDir,
                    uSunAltDeg,
                    uMoonIllum,
                    uSolarEclipseDim,
                    uLunarEclipseDim,
                    uBloodMoon
                );
                float fogAmount = 1.0 - exp(-pow(eyeDistM / 46000.0, 1.45));
                fogAmount = clamp(fogAmount * 0.90, 0.0, 0.92);

                vec3 finalCol = mix(lit, fogColor, fogAmount);

                // Gentle gamma polish
                fragColor = vec4(finalCol, 1.0);
            }
        """

        /**
         * Pure-math mirror of [PANO_FRAGMENT_SHADER]'s equirectangular UV projection for unit testing.
         *
         * In World-ENU (`+X = East`, `+Y = North`, `+Z = Up`), the center of a 360° equirectangular
         * image (`u = 0.5, v = 0.5`) aligns with the photo's True-North `headingDeg` at the horizon.
         */
        internal fun equirectangularUvForRay(
            rayEast: Double,
            rayNorth: Double,
            rayUp: Double,
            headingDeg: Double,
        ): Pair<Double, Double> {
            val len = kotlin.math.sqrt(rayEast * rayEast + rayNorth * rayNorth + rayUp * rayUp)
                .coerceAtLeast(1e-9)
            val rx = rayEast / len
            val ry = rayNorth / len
            val rz = (rayUp / len).coerceIn(-1.0, 1.0)
            val az = atan2(rx, ry)
            val alt = asin(rz)
            val headingRad = Math.toRadians(headingDeg)
            val rawU = (az - headingRad) / (2.0 * PI) + 0.5
            val u = rawU - floor(rawU)
            val v = (0.5 - alt / PI).coerceIn(0.001, 0.999)
            return u to v
        }

        private const val PANO_FRAGMENT_SHADER = """#version 300 es
            precision highp float;

            in vec2 vNdc;
            out vec4 fragColor;

            uniform vec3 uCamRight;
            uniform vec3 uCamUp;
            uniform vec3 uCamForward;
            uniform vec2 uTanHalfFov;
            uniform float uPanoHeadingRad;
            uniform int uPanoIsEquirect;
            uniform float uPanoAspect;
            uniform sampler2D uPanoTex;

            const float PI = 3.14159265359;

            void main() {
                vec3 rayDir = normalize(
                    uCamForward +
                    uCamRight * (vNdc.x * uTanHalfFov.x) +
                    uCamUp * (vNdc.y * uTanHalfFov.y)
                );

                if (uPanoIsEquirect == 1) {
                    float az = atan(rayDir.x, rayDir.y);
                    float alt = asin(clamp(rayDir.z, -1.0, 1.0));
                    float u = fract((az - uPanoHeadingRad) / (2.0 * PI) + 0.5);
                    float v = clamp(0.5 - alt / PI, 0.001, 0.999);
                    vec3 col = texture(uPanoTex, vec2(u, v)).rgb;
                    fragColor = vec4(col, 1.0);
                } else {
                    // Project directional (non-360°) street capture onto its real compass bearing
                    vec3 pFwd = vec3(sin(uPanoHeadingRad), cos(uPanoHeadingRad), 0.0);
                    vec3 pRight = vec3(cos(uPanoHeadingRad), -sin(uPanoHeadingRad), 0.0);
                    vec3 pUp = vec3(0.0, 0.0, 1.0);

                    float z = dot(rayDir, pFwd);
                    if (z <= 0.05) discard;

                    float tanHalfH = 0.809784; // ~78° horizontal FOV
                    float tanHalfV = tanHalfH / max(uPanoAspect, 0.45);
                    float u = 0.5 + 0.5 * ((dot(rayDir, pRight) / z) / tanHalfH);
                    float v = 0.5 - 0.5 * ((dot(rayDir, pUp) / z) / tanHalfV);
                    if (u < 0.0 || u > 1.0 || v < 0.0 || v > 1.0) discard;

                    float edgeX = smoothstep(0.0, 0.025, u) * smoothstep(0.0, 0.025, 1.0 - u);
                    float edgeY = smoothstep(0.0, 0.025, v) * smoothstep(0.0, 0.025, 1.0 - v);
                    vec3 col = texture(uPanoTex, vec2(u, v)).rgb;
                    fragColor = vec4(col, edgeX * edgeY);
                }
            }
        """
    }
}

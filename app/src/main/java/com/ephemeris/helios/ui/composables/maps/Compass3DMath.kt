package com.ephemeris.helios.ui.composables.maps

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * 3D vector in local observer ENU coordinates (`+X` East, `+Y` North, `+Z` Up/Zenith).
 */
internal data class Vec3(
    val x: Float,
    val y: Float,
    val z: Float,
)

/**
 * Projected 2D screen point along with camera-space depth (`depth > 0` = farther into screen,
 * `depth < 0` = closer to observer) and perspective scale factor.
 */
internal data class ProjectedPoint3D(
    val x: Float,
    val y: Float,
    val depth: Float,
    val scale: Float,
)

/**
 * Gimbal-lock-free device heading and tilt extracted from a 3×3 Android rotation matrix.
 */
internal data class CompassOrientationReading(
    val magneticAzimuthDeg: Float,
    val trueAzimuthDeg: Float,
    val devicePitchUpDeg: Float,
    val cameraPitchDeg: Float,
)

/**
 * Pure-Kotlin 3D celestial sphere projection and gimbal-lock-free compass math for
 * [FullscreenCompass3D].
 */
internal object Compass3DMath {

    private val CARDINAL_16 = arrayOf(
        "N", "NNE", "NE", "ENE",
        "E", "ESE", "SE", "SSE",
        "S", "SSW", "SW", "WSW",
        "W", "WNW", "NW", "NNW",
    )

    const val DEFAULT_CAMERA_DISTANCE = 3.55f
    const val MIN_CAMERA_PITCH_DEG = -90f
    const val MAX_CAMERA_PITCH_DEG = 90f
    const val DEFAULT_ORBIT_PITCH_DEG = 34f

    fun normalizeDegrees(deg: Float): Float {
        var r = deg % 360f
        if (r < 0f) r += 360f
        return if (r >= 360f) 0f else r
    }

    fun normalizeDegrees(deg: Double): Double {
        var r = deg % 360.0
        if (r < 0.0) r += 360.0
        return if (r >= 360.0) 0.0 else r
    }

    /** Signed shortest angular difference `target - current` in `(-180°, +180°]`. */
    fun shortestAngleDeltaDeg(currentDeg: Float, targetDeg: Float): Float {
        var diff = (targetDeg - currentDeg) % 360f
        if (diff > 180f) diff -= 360f
        if (diff <= -180f) diff += 360f
        return diff
    }

    /** Circular exponential low-pass filter that handles `359° ↔ 0°` wrap-around cleanly. */
    fun smoothAngleDeg(currentDeg: Float, targetDeg: Float, alpha: Float): Float {
        val clampedAlpha = alpha.coerceIn(0f, 1f)
        val delta = shortestAngleDeltaDeg(currentDeg, targetDeg)
        return normalizeDegrees(currentDeg + delta * clampedAlpha)
    }

    /** Maps azimuth in degrees (`0°=N, 90°=E, 180°=S, 270°=W`) to a 16-point compass label. */
    fun azimuthToCardinal16(azimuthDeg: Float): String {
        val norm = normalizeDegrees(azimuthDeg)
        val index = (((norm + 11.25f) / 22.5f).toInt()) and 15
        return CARDINAL_16[index]
    }

    /**
     * Converts astronomical horizontal coordinates `(azimuthDeg, altitudeDeg)` into a point on
     * a sphere of radius [radius] in observer ENU coordinates (`+X` East, `+Y` North, `+Z` Zenith).
     */
    fun skyToEnu(azimuthDeg: Double, altitudeDeg: Double, radius: Float = 1f): Vec3 {
        val azRad = Math.toRadians(azimuthDeg)
        val altRad = Math.toRadians(altitudeDeg)
        val cosAlt = cos(altRad)
        return Vec3(
            x = (radius * cosAlt * sin(azRad)).toFloat(),
            y = (radius * cosAlt * cos(azRad)).toFloat(),
            z = (radius * sin(altRad)).toFloat(),
        )
    }

    /**
     * Perspective camera orbiting the 3D celestial dome at `(yawDeg, pitchDeg)`:
     * - `yawDeg`: azimuth pointing to the top/back of the dome (matching user's facing heading).
     * - `pitchDeg`: elevation of the camera above the horizon (`90°` = top-down planar compass,
     *   `34°` = 3D dome view, `0°` = level horizon view).
     */
    class DomeCamera(
        yawDeg: Float,
        pitchDeg: Float,
        private val centerX: Float,
        private val centerY: Float,
        private val domeRadiusPx: Float,
        private val cameraDistance: Float = DEFAULT_CAMERA_DISTANCE,
    ) {
        private val rx: Float
        private val ry: Float

        private val ux: Float
        private val uy: Float
        private val uz: Float

        private val lx: Float
        private val ly: Float
        private val lz: Float

        init {
            val yawRad = Math.toRadians(yawDeg.toDouble())
            val pitchRad = Math.toRadians(pitchDeg.coerceIn(MIN_CAMERA_PITCH_DEG, MAX_CAMERA_PITCH_DEG).toDouble())
            val sinY = sin(yawRad).toFloat()
            val cosY = cos(yawRad).toFloat()
            val sinP = sin(pitchRad).toFloat()
            val cosP = cos(pitchRad).toFloat()

            // Screen Right (+X)
            rx = cosY
            ry = -sinY

            // Screen Up (-Y in Canvas coordinates)
            ux = sinY * sinP
            uy = cosY * sinP
            uz = cosP

            // Camera Look vector (points from camera into the scene toward origin)
            lx = sinY * cosP
            ly = cosY * cosP
            lz = -sinP
        }

        fun project(p: Vec3): ProjectedPoint3D {
            val camX = p.x * rx + p.y * ry
            val camY = p.x * ux + p.y * uy + p.z * uz
            val camZ = p.x * lx + p.y * ly + p.z * lz
            val denom = (cameraDistance + camZ).coerceAtLeast(cameraDistance * 0.25f)
            val persp = cameraDistance / denom
            return ProjectedPoint3D(
                x = centerX + camX * domeRadiusPx * persp,
                y = centerY - camY * domeRadiusPx * persp,
                depth = camZ,
                scale = persp,
            )
        }

        fun projectSky(azimuthDeg: Double, altitudeDeg: Double, radius: Float = 1f): ProjectedPoint3D =
            project(skyToEnu(azimuthDeg, altitudeDeg, radius))
    }

    /**
     * Extracts continuous, gimbal-lock-free heading and viewing tilt from a 3×3 row-major Android
     * rotation matrix `R` (mapping device coordinates into world ENU `(East, North, Up)`).
     *
     * Blending device `+Y` (top edge, dominant when flat) with device `-Z` (back camera vector,
     * dominant when held upright) yields a unit-length horizontal forward vector across the full
     * `0°..90°` tilt range with zero 180° flip or pole singularity.
     */
    fun extractOrientationFromRotationMatrix(
        r: FloatArray,
        declinationDeg: Float = 0f,
    ): CompassOrientationReading {
        require(r.size >= 9) { "Rotation matrix must have at least 9 elements" }

        // Column 1 = device +Y in world ENU = (r[1], r[4], r[7])
        // Column 2 = device +Z in world ENU = (r[2], r[5], r[8]) -> back of phone (-Z) is (-r[2], -r[5], -r[8])
        val wFlat = max(r[8], 0f)
        val wUpright = max(r[7], 0f)

        val fwdE: Float
        val fwdN: Float
        if (wFlat + wUpright > 0.05f) {
            fwdE = wFlat * r[1] + wUpright * (-r[2])
            fwdN = wFlat * r[4] + wUpright * (-r[5])
        } else {
            // Fallback if device is tilted far past vertical or inverted
            fwdE = -r[2]
            fwdN = -r[5]
        }

        val magAz = normalizeDegrees(Math.toDegrees(atan2(fwdE.toDouble(), fwdN.toDouble())).toFloat())
        val trueAz = normalizeDegrees(magAz + declinationDeg)

        // Signed tilt up from flat table:
        // 0° = flat screen up, 90° = vertical facing user, 180° = inverted screen down facing sky.
        // Unwrap (-180°, -90°) to (180°, 270°) so tilting past vertical overhead stays smoothly below horizon.
        var devicePitchUp = Math.toDegrees(atan2(r[7].toDouble(), r[8].toDouble())).toFloat()
        if (devicePitchUp < -90f) {
            devicePitchUp += 360f
        }
        val cameraPitch = mapDeviceTiltToCameraPitch(devicePitchUp)

        return CompassOrientationReading(
            magneticAzimuthDeg = magAz,
            trueAzimuthDeg = trueAz,
            devicePitchUpDeg = devicePitchUp,
            cameraPitchDeg = cameraPitch,
        )
    }

    /**
     * Maps physical phone tilt directly onto the full 3D dome camera pitch (`-90°..+90°`):
     * - `0°` (flat horizontal, screen up) → `+90°` (pure top-down view)
     * - `45°` (angled in hand) → `+45°` (3D oblique dome view)
     * - `90°` (vertical upright) → `0°` (edge-on horizon view)
     * - `90°..180°` (tilted past vertical toward sky) → `0°..-90°` (views from below)
     */
    fun mapDeviceTiltToCameraPitch(devicePitchUpDeg: Float): Float {
        return (90f - devicePitchUpDeg).coerceIn(MIN_CAMERA_PITCH_DEG, MAX_CAMERA_PITCH_DEG)
    }
}

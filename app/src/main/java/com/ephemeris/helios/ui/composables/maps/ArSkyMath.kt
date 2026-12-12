package com.ephemeris.helios.ui.composables.maps

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Unit quaternion representing a 3D orientation without gimbal lock.
 */
internal data class Quat(
    val w: Float,
    val x: Float,
    val y: Float,
    val z: Float,
) {
    fun normalized(): Quat {
        val len = sqrt(w * w + x * x + y * y + z * z)
        return if (len > 1e-6f) {
            Quat(w / len, x / len, y / len, z / len)
        } else {
            IDENTITY
        }
    }

    companion object {
        val IDENTITY = Quat(1f, 0f, 0f, 0f)
    }
}

/**
 * Effective optical field-of-view of the rendered camera viewfinder after accounting for
 * physical sensor dimensions, focal length, `ContentScale.Crop` aspect-ratio cropping,
 * and active camera zoom ratio.
 */
internal data class ArCameraFov(
    val tanHalfFovX: Float,
    val tanHalfFovY: Float,
    val horizontalFovDeg: Float,
    val verticalFovDeg: Float,
)

/**
 * Where the rear camera's optical axis is currently aimed in True/Magnetic sky coordinates.
 */
internal data class ArCameraAim(
    val azimuthDeg: Float,
    val altitudeDeg: Float,
    val rollDeg: Float,
)

/**
 * A 3D sky point projected onto the 2D camera viewfinder canvas.
 */
internal data class ArProjectedPoint(
    val x: Float,
    val y: Float,
    val forward: Float,
    val isOnScreen: Boolean,
)

/**
 * A near-plane-clipped 2D line segment ready for Canvas drawing.
 */
internal data class ArScreenSegment(
    val x0: Float,
    val y0: Float,
    val x1: Float,
    val y1: Float,
)

/**
 * On-edge directional pointer guiding the user toward an off-screen Sun or Moon.
 */
internal data class ArEdgeIndicator(
    val x: Float,
    val y: Float,
    val angleDeg: Float,
    val angularDistanceDeg: Float,
)

/**
 * Pure-Kotlin 3D quaternion smoothing, optical FOV math, and perspective AR projection
 * for [FullscreenArSkyView].
 */
internal object ArSkyMath {

    const val NEAR_PLANE = 0.04f
    private const val DEFAULT_LONG_SIDE_FOV_DEG = 64f
    private const val DEFAULT_SENSOR_ASPECT = 4f / 3f

    /**
     * Converts a 3×3 row-major rotation matrix into a unit quaternion using Shepperd's method
     * for full numerical stability across all 3D orientations.
     */
    fun rotationMatrixToQuaternion(r: FloatArray): Quat {
        require(r.size >= 9) { "Rotation matrix must have at least 9 elements" }
        val r00 = r[0]; val r01 = r[1]; val r02 = r[2]
        val r10 = r[3]; val r11 = r[4]; val r12 = r[5]
        val r20 = r[6]; val r21 = r[7]; val r22 = r[8]

        val trace = r00 + r11 + r22
        return when {
            trace > 0f -> {
                val s = sqrt((trace + 1f).coerceAtLeast(1e-6f)) * 2f
                Quat(
                    w = 0.25f * s,
                    x = (r21 - r12) / s,
                    y = (r02 - r20) / s,
                    z = (r10 - r01) / s,
                ).normalized()
            }

            r00 >= r11 && r00 >= r22 -> {
                val s = sqrt((1f + r00 - r11 - r22).coerceAtLeast(1e-6f)) * 2f
                Quat(
                    w = (r21 - r12) / s,
                    x = 0.25f * s,
                    y = (r01 + r10) / s,
                    z = (r02 + r20) / s,
                ).normalized()
            }

            r11 > r22 -> {
                val s = sqrt((1f + r11 - r00 - r22).coerceAtLeast(1e-6f)) * 2f
                Quat(
                    w = (r02 - r20) / s,
                    x = (r01 + r10) / s,
                    y = 0.25f * s,
                    z = (r12 + r21) / s,
                ).normalized()
            }

            else -> {
                val s = sqrt((1f + r22 - r00 - r11).coerceAtLeast(1e-6f)) * 2f
                Quat(
                    w = (r10 - r01) / s,
                    x = (r02 + r20) / s,
                    y = (r12 + r21) / s,
                    z = 0.25f * s,
                ).normalized()
            }
        }
    }

    /**
     * Converts a unit quaternion into a 3×3 row-major rotation matrix.
     */
    fun quaternionToRotationMatrix(q: Quat): FloatArray {
        val u = q.normalized()
        val xx = u.x * u.x
        val yy = u.y * u.y
        val zz = u.z * u.z
        val xy = u.x * u.y
        val xz = u.x * u.z
        val yz = u.y * u.z
        val wx = u.w * u.x
        val wy = u.w * u.y
        val wz = u.w * u.z

        return floatArrayOf(
            1f - 2f * (yy + zz), 2f * (xy - wz), 2f * (xz + wy),
            2f * (xy + wz), 1f - 2f * (xx + zz), 2f * (yz - wx),
            2f * (xz - wy), 2f * (yz + wx), 1f - 2f * (xx + yy),
        )
    }

    /**
     * Shortest-arc spherical linear interpolation (SLERP) between two unit quaternions.
     */
    fun slerp(a: Quat, b: Quat, t: Float): Quat {
        val clampedT = t.coerceIn(0f, 1f)
        var dot = a.w * b.w + a.x * b.x + a.y * b.y + a.z * b.z
        var bw = b.w
        var bx = b.x
        var by = b.y
        var bz = b.z

        if (dot < 0f) {
            dot = -dot
            bw = -bw
            bx = -bx
            by = -by
            bz = -bz
        }

        if (dot > 0.9995f) {
            return Quat(
                w = a.w + clampedT * (bw - a.w),
                x = a.x + clampedT * (bx - a.x),
                y = a.y + clampedT * (by - a.y),
                z = a.z + clampedT * (bz - a.z),
            ).normalized()
        }

        val theta0 = acos(dot.coerceIn(-1f, 1f))
        val sinTheta0 = sin(theta0)
        val s0 = sin((1f - clampedT) * theta0) / sinTheta0
        val s1 = sin(clampedT * theta0) / sinTheta0

        return Quat(
            w = s0 * a.w + s1 * bw,
            x = s0 * a.x + s1 * bx,
            y = s0 * a.y + s1 * by,
            z = s0 * a.z + s1 * bz,
        ).normalized()
    }

    /**
     * Rotates a Device→Magnetic-ENU rotation matrix clockwise around World `+Z` (Up) by
     * [azimuthOffsetDeg] (typically `declinationDeg + manualAzimuthOffsetDeg`).
     *
     * Positive declination (`+E`) means Magnetic North lies east of True North, so a vector
     * pointing to Magnetic North `(0, 1, 0)` maps to True ENU `(sin(d), cos(d), 0)`.
     */
    fun applyWorldAzimuthOffset(r: FloatArray, azimuthOffsetDeg: Float): FloatArray {
        require(r.size >= 9) { "Rotation matrix must have at least 9 elements" }
        if (abs(azimuthOffsetDeg) < 1e-4f) return r.copyOf(9)

        val rad = Math.toRadians(azimuthOffsetDeg.toDouble())
        val cosO = cos(rad).toFloat()
        val sinO = sin(rad).toFloat()

        return floatArrayOf(
            r[0] * cosO + r[3] * sinO,
            r[1] * cosO + r[4] * sinO,
            r[2] * cosO + r[5] * sinO,
            -r[0] * sinO + r[3] * cosO,
            -r[1] * sinO + r[4] * cosO,
            -r[2] * sinO + r[5] * cosO,
            r[6],
            r[7],
            r[8],
        )
    }

    /**
     * Computes exact horizontal & vertical FOV tangents for a camera preview displayed with
     * `ContentScale.Crop` inside a viewport of `[viewWidthPx × viewHeightPx]`.
     */
    fun computeViewfinderFov(
        sensorWidthMm: Float,
        sensorHeightMm: Float,
        focalLengthMm: Float,
        viewWidthPx: Float,
        viewHeightPx: Float,
        zoomRatio: Float = 1f,
    ): ArCameraFov {
        if (sensorWidthMm <= 0f || sensorHeightMm <= 0f || focalLengthMm <= 0f ||
            viewWidthPx <= 0f || viewHeightPx <= 0f
        ) {
            return defaultFov(viewWidthPx, viewHeightPx, zoomRatio)
        }

        val longMm = max(sensorWidthMm, sensorHeightMm)
        val shortMm = min(sensorWidthMm, sensorHeightMm)
        val isPortrait = viewHeightPx >= viewWidthPx

        val uncroppedW = if (isPortrait) shortMm else longMm
        val uncroppedH = if (isPortrait) longMm else shortMm

        val sensorAspect = uncroppedW / uncroppedH
        val viewAspect = viewWidthPx / viewHeightPx

        // ContentScale.Crop matches the tighter axis and center-crops the wider axis
        val visibleW: Float
        val visibleH: Float
        if (viewAspect > sensorAspect) {
            visibleW = uncroppedW
            visibleH = uncroppedW / viewAspect
        } else {
            visibleH = uncroppedH
            visibleW = uncroppedH * viewAspect
        }

        val safeZoom = zoomRatio.coerceAtLeast(0.5f)
        val tanHalfX = ((visibleW / (2f * focalLengthMm)) / safeZoom).coerceIn(0.05f, 3.0f)
        val tanHalfY = ((visibleH / (2f * focalLengthMm)) / safeZoom).coerceIn(0.05f, 3.0f)

        return ArCameraFov(
            tanHalfFovX = tanHalfX,
            tanHalfFovY = tanHalfY,
            horizontalFovDeg = (2.0 * Math.toDegrees(atan(tanHalfX.toDouble()))).toFloat(),
            verticalFovDeg = (2.0 * Math.toDegrees(atan(tanHalfY.toDouble()))).toFloat(),
        )
    }

    /**
     * Reasonable smartphone rear-camera FOV fallback when Camera2 physical characteristics
     * are unavailable (e.g., emulators or restricted devices).
     */
    fun defaultFov(
        viewWidthPx: Float,
        viewHeightPx: Float,
        zoomRatio: Float = 1f,
    ): ArCameraFov {
        val safeW = viewWidthPx.coerceAtLeast(1f)
        val safeH = viewHeightPx.coerceAtLeast(1f)
        val longTan = tan(Math.toRadians(DEFAULT_LONG_SIDE_FOV_DEG * 0.5)).toFloat()
        val shortTan = longTan / DEFAULT_SENSOR_ASPECT
        // Equivalent synthetic sensor with focal length = 1 mm
        return computeViewfinderFov(
            sensorWidthMm = longTan * 2f,
            sensorHeightMm = shortTan * 2f,
            focalLengthMm = 1f,
            viewWidthPx = safeW,
            viewHeightPx = safeH,
            zoomRatio = zoomRatio,
        )
    }

    /**
     * Extracts rear-camera aim azimuth (`0..360°`), altitude (`-90..+90°`), and screen roll
     * (`-180..+180°`) from a Device→World-ENU rotation matrix.
     */
    fun extractCameraAim(rWorld: FloatArray): ArCameraAim {
        require(rWorld.size >= 9) { "Rotation matrix must have at least 9 elements" }
        // Back camera looks along device -Z -> World ENU vector = (-r[2], -r[5], -r[8])
        val lookE = -rWorld[2]
        val lookN = -rWorld[5]
        val lookU = -rWorld[8]

        val altDeg = Math.toDegrees(asin(lookU.coerceIn(-1f, 1f).toDouble())).toFloat()
        val horizLen = hypot(lookE.toDouble(), lookN.toDouble())
        val azDeg = if (horizLen > 0.05) {
            Compass3DMath.normalizeDegrees(Math.toDegrees(atan2(lookE.toDouble(), lookN.toDouble())).toFloat())
        } else {
            // Near zenith/nadir: use device +Y (top of screen) when facing sky, or -Y when facing ground
            val sign = if (lookU >= 0f) -1f else 1f
            Compass3DMath.normalizeDegrees(
                Math.toDegrees(atan2((sign * rWorld[1]).toDouble(), (sign * rWorld[4]).toDouble())).toFloat(),
            )
        }

        // Screen roll relative to horizon (0° when upright portrait/landscape level)
        val rollDeg = Math.toDegrees(atan2(rWorld[6].toDouble(), rWorld[7].toDouble())).toFloat()

        return ArCameraAim(
            azimuthDeg = azDeg,
            altitudeDeg = altDeg,
            rollDeg = rollDeg,
        )
    }

    /**
     * Full 6-DOF perspective projector mapping 3D World ENU celestial points onto the
     * 2D rear-camera viewfinder canvas.
     */
    class ArCameraProjection(
        private val rWorld: FloatArray,
        val fov: ArCameraFov,
        val widthPx: Float,
        val heightPx: Float,
    ) {
        private val halfW = widthPx * 0.5f
        private val halfH = heightPx * 0.5f

        /** Maps World ENU point to Device space `(right +X, up +Y, forward -Z)`. */
        private fun worldToDeviceX(p: Vec3): Float = rWorld[0] * p.x + rWorld[3] * p.y + rWorld[6] * p.z
        private fun worldToDeviceY(p: Vec3): Float = rWorld[1] * p.x + rWorld[4] * p.y + rWorld[7] * p.z
        private fun worldToForward(p: Vec3): Float = -(rWorld[2] * p.x + rWorld[5] * p.y + rWorld[8] * p.z)

        fun project(p: Vec3): ArProjectedPoint? {
            val forward = worldToForward(p)
            if (forward <= NEAR_PLANE) return null

            val devX = worldToDeviceX(p)
            val devY = worldToDeviceY(p)
            val ndcX = (devX / forward) / fov.tanHalfFovX
            val ndcY = (devY / forward) / fov.tanHalfFovY
            val sx = halfW * (1f + ndcX)
            val sy = halfH * (1f - ndcY)
            val onScreen = sx in 0f..widthPx && sy in 0f..heightPx

            return ArProjectedPoint(
                x = sx,
                y = sy,
                forward = forward,
                isOnScreen = onScreen,
            )
        }

        fun projectSky(azimuthDeg: Double, altitudeDeg: Double): ArProjectedPoint? =
            project(Compass3DMath.skyToEnu(azimuthDeg, altitudeDeg, radius = 1f))

        /**
         * Clips a 3D World ENU line segment against the camera near plane before perspective
         * division so horizon lines, sky grids, and Sun/Moon arcs reach cleanly to screen edges.
         */
        fun projectClippedSegment(p0: Vec3, p1: Vec3): ArScreenSegment? {
            var x0 = worldToDeviceX(p0)
            var y0 = worldToDeviceY(p0)
            var f0 = worldToForward(p0)

            var x1 = worldToDeviceX(p1)
            var y1 = worldToDeviceY(p1)
            var f1 = worldToForward(p1)

            if (f0 <= NEAR_PLANE && f1 <= NEAR_PLANE) return null

            if (f0 <= NEAR_PLANE) {
                val t = (NEAR_PLANE - f0) / (f1 - f0)
                x0 += t * (x1 - x0)
                y0 += t * (y1 - y0)
                f0 = NEAR_PLANE
            } else if (f1 <= NEAR_PLANE) {
                val t = (NEAR_PLANE - f0) / (f1 - f0)
                x1 = x0 + t * (x1 - x0)
                y1 = y0 + t * (y1 - y0)
                f1 = NEAR_PLANE
            }

            val sx0 = halfW * (1f + (x0 / f0) / fov.tanHalfFovX)
            val sy0 = halfH * (1f - (y0 / f0) / fov.tanHalfFovY)
            val sx1 = halfW * (1f + (x1 / f1) / fov.tanHalfFovX)
            val sy1 = halfH * (1f - (y1 / f1) / fov.tanHalfFovY)

            // Reject segments completely outside an oversized bounding box to keep Skia fast
            val pad = max(widthPx, heightPx) * 0.5f
            if ((sx0 < -pad && sx1 < -pad) || (sx0 > widthPx + pad && sx1 > widthPx + pad) ||
                (sy0 < -pad && sy1 < -pad) || (sy0 > heightPx + pad && sy1 > heightPx + pad)
            ) {
                return null
            }

            return ArScreenSegment(sx0, sy0, sx1, sy1)
        }

        /**
         * Returns an edge pointer inside `[left, right] × [top, bottom]` when a celestial target
         * is outside the visible frame, or `null` if the target is already visible on screen.
         */
        fun computeEdgeIndicator(
            p: Vec3,
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
        ): ArEdgeIndicator? {
            if (right <= left || bottom <= top) return null

            val devX = worldToDeviceX(p)
            val devY = worldToDeviceY(p)
            val forward = worldToForward(p)

            // Already cleanly inside the visible viewport? No edge indicator needed.
            if (forward > NEAR_PLANE) {
                val sx = halfW * (1f + (devX / forward) / fov.tanHalfFovX)
                val sy = halfH * (1f - (devY / forward) / fov.tanHalfFovY)
                if (sx in left..right && sy in top..bottom) {
                    return null
                }
            }

            // Direction in screen coordinates (+X right, +Y down)
            var dirX = devX
            var dirY = -devY
            val dirLen = hypot(dirX.toDouble(), dirY.toDouble()).toFloat()
            if (dirLen < 1e-4f) {
                // Target is almost directly behind the camera — guide user right
                dirX = 1f
                dirY = 0f
            } else {
                dirX /= dirLen
                dirY /= dirLen
            }

            val cx = (left + right) * 0.5f
            val cy = (top + bottom) * 0.5f
            val halfRectW = (right - left) * 0.5f
            val halfRectH = (bottom - top) * 0.5f

            val tx = if (abs(dirX) > 1e-4f) halfRectW / abs(dirX) else Float.POSITIVE_INFINITY
            val ty = if (abs(dirY) > 1e-4f) halfRectH / abs(dirY) else Float.POSITIVE_INFINITY
            val t = min(tx, ty)

            val edgeX = (cx + dirX * t).coerceIn(left, right)
            val edgeY = (cy + dirY * t).coerceIn(top, bottom)
            val angleDeg = Math.toDegrees(atan2(dirY.toDouble(), dirX.toDouble())).toFloat()
            val angularDistanceDeg = Math.toDegrees(acos(forward.coerceIn(-1f, 1f).toDouble())).toFloat()

            return ArEdgeIndicator(
                x = edgeX,
                y = edgeY,
                angleDeg = angleDeg,
                angularDistanceDeg = angularDistanceDeg,
            )
        }
    }
}

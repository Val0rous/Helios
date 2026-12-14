package com.ephemeris.helios.ui.composables.maps

import com.ephemeris.helios.utils.calc.MilkyWayEphemeris
import com.ephemeris.helios.utils.calc.SolarEphemeris
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pure-Kotlin 3D camera, FOV, and curved-Earth math shared between OpenGL ES 3.0
 * ([GlGroundViewRenderer]) and the Compose Canvas celestial overlay ([FullscreenGroundView])
 * so 3D terrain silhouettes and projected Sun/Moon paths align to sub-pixel precision.
 */
internal object GroundViewCameraMath {

    /** Effective Earth radius (m) including standard atmospheric refraction (k ≈ 0.13). */
    const val EFFECTIVE_EARTH_RADIUS_M = 7_323_000.0
    const val METERS_PER_DEG_LAT = 111_132.92

    const val MIN_PITCH_DEG = -35f
    const val MAX_PITCH_DEG = 85f
    const val MIN_ZOOM = 0.55f
    const val MAX_ZOOM = 3.5f

    /** Baseline vertical/long-side FOV at 1.0× zoom (~28mm full-frame equivalent in portrait). */
    private const val BASE_LONG_SIDE_FOV_DEG = 66f
    private const val BASE_SENSOR_ASPECT = 4f / 3f

    /**
     * Builds the 3×3 row-major Device→World-ENU rotation matrix `rWorld` for a level virtual
     * first-person camera aimed at `(azimuthDeg, altitudeDeg)` with zero screen roll.
     *
     * Columns map device axes `(Right +X, Up +Y, Back +Z)` into World ENU `(East, North, Up)`
     * matching [ArSkyMath.ArCameraProjection] and [buildGlViewMatrix].
     */
    fun buildOrientationMatrix(azimuthDeg: Float, altitudeDeg: Float): FloatArray {
        val azRad = Math.toRadians(Compass3DMath.normalizeDegrees(azimuthDeg).toDouble())
        val altRad = Math.toRadians(altitudeDeg.coerceIn(-89.5f, 89.5f).toDouble())
        val sinAz = sin(azRad).toFloat()
        val cosAz = cos(azRad).toFloat()
        val sinAlt = sin(altRad).toFloat()
        val cosAlt = cos(altRad).toFloat()

        // Forward unit vector in World ENU
        val fx = cosAlt * sinAz
        val fy = cosAlt * cosAz
        val fz = sinAlt

        // Right unit vector (horizontal, perpendicular to Forward)
        val rx = cosAz
        val ry = -sinAz
        val rz = 0f

        // Up unit vector = Right × Forward
        val ux = -sinAlt * sinAz
        val uy = -sinAlt * cosAz
        val uz = cosAlt

        return floatArrayOf(
            rx, ux, -fx,
            ry, uy, -fy,
            rz, uz, -fz,
        )
    }

    /**
     * Builds a column-major 4×4 OpenGL ES view matrix from a 3×3 row-major `rWorld` matrix
     * (either from [buildOrientationMatrix] or live compass sensor fusion) for an observer
     * positioned at `(0, 0, eyeZ)` in local ENU meters.
     */
    fun buildGlViewMatrix(rWorld: FloatArray, eyeZ: Float, out: FloatArray) {
        buildGlViewMatrix(rWorld = rWorld, eyeX = 0f, eyeY = 0f, eyeZ = eyeZ, out = out)
    }

    /**
     * Builds a column-major 4×4 OpenGL ES view matrix for an observer positioned at
     * `(eyeX, eyeY, eyeZ)` in local ENU meters (East, North, Up relative to mesh origin).
     */
    fun buildGlViewMatrix(
        rWorld: FloatArray,
        eyeX: Float,
        eyeY: Float,
        eyeZ: Float,
        out: FloatArray,
    ) {
        require(rWorld.size >= 9 && out.size >= 16)
        // Row 0 = Right, Row 1 = Up, Row 2 = Back (-Forward)
        val rx = rWorld[0]; val ry = rWorld[3]; val rz = rWorld[6]
        val ux = rWorld[1]; val uy = rWorld[4]; val uz = rWorld[7]
        val bx = rWorld[2]; val by = rWorld[5]; val bz = rWorld[8]

        // Column 0
        out[0] = rx; out[1] = ux; out[2] = bx; out[3] = 0f
        // Column 1
        out[4] = ry; out[5] = uy; out[6] = by; out[7] = 0f
        // Column 2
        out[8] = rz; out[9] = uz; out[10] = bz; out[11] = 0f
        // Column 3 = -R^T * eyePos
        out[12] = -(rx * eyeX + ry * eyeY + rz * eyeZ)
        out[13] = -(ux * eyeX + uy * eyeY + uz * eyeZ)
        out[14] = -(bx * eyeX + by * eyeY + bz * eyeZ)
        out[15] = 1f
    }

    /**
     * Builds a column-major 4×4 OpenGL ES perspective projection matrix whose NDC mapping
     * `(ndcX = (devX / forward) / tanHalfFovX, ndcY = (devY / forward) / tanHalfFovY)` matches
     * [ArSkyMath.ArCameraProjection] identically.
     */
    fun buildGlProjectionMatrix(
        fov: ArCameraFov,
        nearM: Float,
        farM: Float,
        out: FloatArray,
    ) {
        require(out.size >= 16)
        out.fill(0f)
        val invDepth = 1f / (farM - nearM)
        out[0] = 1f / fov.tanHalfFovX.coerceAtLeast(1e-4f)
        out[5] = 1f / fov.tanHalfFovY.coerceAtLeast(1e-4f)
        out[10] = -(farM + nearM) * invDepth
        out[11] = -1f
        out[14] = -(2f * farM * nearM) * invDepth
    }

    /**
     * Computes synthetic pinhole FOV for the virtual Ground View camera at [zoomRatio].
     */
    fun buildSyntheticFov(
        viewWidthPx: Float,
        viewHeightPx: Float,
        zoomRatio: Float = 1f,
    ): ArCameraFov {
        val safeW = viewWidthPx.coerceAtLeast(1f)
        val safeH = viewHeightPx.coerceAtLeast(1f)
        val longTan = tan(Math.toRadians(BASE_LONG_SIDE_FOV_DEG * 0.5)).toFloat()
        val shortTan = longTan / BASE_SENSOR_ASPECT
        return ArSkyMath.computeViewfinderFov(
            sensorWidthMm = longTan * 2f,
            sensorHeightMm = shortTan * 2f,
            focalLengthMm = 1f,
            viewWidthPx = safeW,
            viewHeightPx = safeH,
            zoomRatio = zoomRatio.coerceIn(MIN_ZOOM, MAX_ZOOM),
        )
    }

    /**
     * Converts the active virtual FOV to a familiar 35mm full-frame equivalent focal length
     * (based on the 36 mm long side of a full-frame sensor).
     */
    fun equivalentFocalLengthMm(fov: ArCameraFov): Int {
        val longTan = max(fov.tanHalfFovX, fov.tanHalfFovY).coerceAtLeast(0.05f)
        return (18f / longTan).roundToInt().coerceIn(12, 300)
    }

    /**
     * Apparent vertical drop (negative meters) due to Earth curvature + atmospheric refraction
     * at horizontal ground distance [distanceMeters].
     */
    fun curvedEarthDropMeters(distanceMeters: Double): Double =
        -(distanceMeters * distanceMeters) / (2.0 * EFFECTIVE_EARTH_RADIUS_M)

    /**
     * Unprojects a screen pixel `(screenX, screenY)` back into a unit World-ENU direction ray
     * matching [ArSkyMath.ArCameraProjection] and [GlGroundViewRenderer] identically.
     */
    fun screenPointToWorldRay(
        rWorld: FloatArray,
        fov: ArCameraFov,
        screenX: Float,
        screenY: Float,
        widthPx: Float,
        heightPx: Float,
    ): Vec3 {
        val ndcX = (screenX / widthPx.coerceAtLeast(1f)) * 2f - 1f
        val ndcY = 1f - (screenY / heightPx.coerceAtLeast(1f)) * 2f

        val rx = rWorld[0]; val ry = rWorld[3]; val rz = rWorld[6]
        val ux = rWorld[1]; val uy = rWorld[4]; val uz = rWorld[7]
        val fx = -rWorld[2]; val fy = -rWorld[5]; val fz = -rWorld[8]

        val dx = fx + rx * (ndcX * fov.tanHalfFovX) + ux * (ndcY * fov.tanHalfFovY)
        val dy = fy + ry * (ndcX * fov.tanHalfFovX) + uy * (ndcY * fov.tanHalfFovY)
        val dz = fz + rz * (ndcX * fov.tanHalfFovX) + uz * (ndcY * fov.tanHalfFovY)
        val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-6f)
        return Vec3(dx / len, dy / len, dz / len)
    }

    /**
     * Converts a local ENU horizontal offset `(eastM, northM)` from `(lat, lng)` into new
     * WGS84 coordinates (clamped safely inside Web Mercator bounds and wrapped longitude).
     */
    fun offsetLatLngByEnuMeters(
        lat: Double,
        lng: Double,
        eastM: Double,
        northM: Double,
    ): Pair<Double, Double> {
        val newLat = (lat + northM / METERS_PER_DEG_LAT).coerceIn(-84.9, 84.9)
        val cosLat = cos(Math.toRadians((lat + newLat) * 0.5)).coerceAtLeast(0.05)
        val rawLng = lng + eastM / (METERS_PER_DEG_LAT * cosLat)
        val wrappedLng = ((rawLng + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        return newLat to wrappedLng
    }

    /**
     * Computes local ENU horizontal offset `(eastM, northM)` from `(originLat, originLng)`
     * to `(targetLat, targetLng)`.
     */
    fun latLngDeltaToEnuMeters(
        originLat: Double,
        originLng: Double,
        targetLat: Double,
        targetLng: Double,
    ): Pair<Double, Double> {
        val dLat = targetLat - originLat
        var dLng = targetLng - originLng
        if (dLng > 180.0) dLng -= 360.0
        if (dLng < -180.0) dLng += 360.0
        val cosLat = cos(Math.toRadians((originLat + targetLat) * 0.5)).coerceAtLeast(0.05)
        val eastM = dLng * METERS_PER_DEG_LAT * cosLat
        val northM = dLat * METERS_PER_DEG_LAT
        return eastM to northM
    }

    /**
     * Builds a column-major 3×3 orthonormal matrix transforming World-ENU `(East, North, Up)`
     * sky rays into J2000 Ecliptic Cartesian `(X_ecl, Y_ecl, Z_ecl)` coordinates at the given
     * observer `(latDeg, lngDeg)` and UTC [epochMillis].
     *
     * Because the stars are fixed in J2000 ecliptic coordinates, multiplying sky rays by this
     * matrix makes the night starfield rotate authentically with Earth's sidereal rotation and
     * aligns `Z_ecl = 0` with the true ecliptic plane (the path of the Sun and Moon).
     */
    fun buildEnuToEclipticMatrix(
        latDeg: Double,
        lngDeg: Double,
        epochMillis: Long,
    ): FloatArray {
        val jd = epochMillis / 86_400_000.0 + 2_440_587.5
        val d = jd - 2_451_545.0
        val gmstDeg = Compass3DMath.normalizeDegrees(280.46061837 + 360.98564736629 * d)
        val lstRad = Math.toRadians(Compass3DMath.normalizeDegrees(gmstDeg + lngDeg))
        val latRad = Math.toRadians(latDeg.coerceIn(-90.0, 90.0))

        val sinLst = sin(lstRad)
        val cosLst = cos(lstRad)
        val sinLat = sin(latRad)
        val cosLat = cos(latRad)

        // Obliquity of the ecliptic (J2000 mean obliquity ≈ 23.439291°)
        val epsRad = Math.toRadians(23.439291)
        val cosEps = cos(epsRad)
        val sinEps = sin(epsRad)

        // World-ENU basis vectors expressed in Equatorial J2000:
        // East  = (-sinLst,          cosLst,         0)
        // North = (-sinLat*cosLst,  -sinLat*sinLst,  cosLat)
        // Up    = ( cosLat*cosLst,   cosLat*sinLst,  sinLat)
        val exEq = -sinLst
        val eyEq = cosLst
        val ezEq = 0.0

        val nxEq = -sinLat * cosLst
        val nyEq = -sinLat * sinLst
        val nzEq = cosLat

        val uxEq = cosLat * cosLst
        val uyEq = cosLat * sinLst
        val uzEq = sinLat

        // Rotate Equatorial -> Ecliptic around +X (vernal equinox) by +obliquity:
        // x_ecl = x_eq, y_ecl = y_eq*cosEps + z_eq*sinEps, z_ecl = -y_eq*sinEps + z_eq*cosEps
        return floatArrayOf(
            // Column 0: East in Ecliptic
            exEq.toFloat(),
            (eyEq * cosEps + ezEq * sinEps).toFloat(),
            (-eyEq * sinEps + ezEq * cosEps).toFloat(),
            // Column 1: North in Ecliptic
            nxEq.toFloat(),
            (nyEq * cosEps + nzEq * sinEps).toFloat(),
            (-nyEq * sinEps + nzEq * cosEps).toFloat(),
            // Column 2: Up in Ecliptic
            uxEq.toFloat(),
            (uyEq * cosEps + uzEq * sinEps).toFloat(),
            (-uyEq * sinEps + uzEq * cosEps).toFloat(),
        )
    }

    // IAU / Hipparcos J2000 Galactic basis vectors expressed in Equatorial J2000 Cartesian:
    // +X_gal = Galactic Center (l=0°, b=0°), +Y_gal = (l=90°, b=0°), +Z_gal = North Galactic Pole (b=+90°)
    private val galBasisXEq: DoubleArray by lazy {
        val (ra, dec) = MilkyWayEphemeris.galacticToEquatorialJ2000(0.0, 0.0)
        equatorialDegToUnitVec(ra, dec)
    }
    private val galBasisYEq: DoubleArray by lazy {
        val (ra, dec) = MilkyWayEphemeris.galacticToEquatorialJ2000(90.0, 0.0)
        equatorialDegToUnitVec(ra, dec)
    }
    private val galBasisZEq: DoubleArray by lazy {
        val (ra, dec) = MilkyWayEphemeris.galacticToEquatorialJ2000(0.0, 90.0)
        equatorialDegToUnitVec(ra, dec)
    }

    private fun equatorialDegToUnitVec(raDeg: Double, decDeg: Double): DoubleArray {
        val raRad = Math.toRadians(raDeg)
        val decRad = Math.toRadians(decDeg)
        val cosDec = cos(decRad)
        return doubleArrayOf(
            cosDec * cos(raRad),
            cosDec * sin(raRad),
            sin(decRad),
        )
    }

    /**
     * Builds a column-major 3×3 orthonormal matrix transforming World-ENU `(East, North, Up)`
     * sky rays into J2000 Galactic Cartesian `(X_gal, Y_gal, Z_gal)` coordinates where:
     * - `+X_gal` points to the Galactic Center (`l = 0°, b = 0°`, Sagittarius A*)
     * - `+Y_gal` points to `l = 90°, b = 0°` (Cygnus)
     * - `+Z_gal` points to the North Galactic Pole (`b = +90°`)
     */
    fun buildEnuToGalacticMatrix(
        latDeg: Double,
        lngDeg: Double,
        epochMillis: Long,
    ): FloatArray {
        val jd = epochMillis / 86_400_000.0 + 2_440_587.5
        val d = jd - 2_451_545.0
        val gmstDeg = Compass3DMath.normalizeDegrees(280.46061837 + 360.98564736629 * d)
        val lstRad = Math.toRadians(Compass3DMath.normalizeDegrees(gmstDeg + lngDeg))
        val latRad = Math.toRadians(latDeg.coerceIn(-90.0, 90.0))

        val sinLst = sin(lstRad)
        val cosLst = cos(lstRad)
        val sinLat = sin(latRad)
        val cosLat = cos(latRad)

        val exEq = -sinLst; val eyEq = cosLst; val ezEq = 0.0
        val nxEq = -sinLat * cosLst; val nyEq = -sinLat * sinLst; val nzEq = cosLat
        val uxEq = cosLat * cosLst; val uyEq = cosLat * sinLst; val uzEq = sinLat

        val gx = galBasisXEq
        val gy = galBasisYEq
        val gz = galBasisZEq

        fun dot(ax: Double, ay: Double, az: Double, b: DoubleArray): Float =
            (ax * b[0] + ay * b[1] + az * b[2]).toFloat()

        return floatArrayOf(
            // Column 0: East in Galactic
            dot(exEq, eyEq, ezEq, gx),
            dot(exEq, eyEq, ezEq, gy),
            dot(exEq, eyEq, ezEq, gz),
            // Column 1: North in Galactic
            dot(nxEq, nyEq, nzEq, gx),
            dot(nxEq, nyEq, nzEq, gy),
            dot(nxEq, nyEq, nzEq, gz),
            // Column 2: Up in Galactic
            dot(uxEq, uyEq, uzEq, gx),
            dot(uxEq, uyEq, uzEq, gy),
            dot(uxEq, uyEq, uzEq, gz),
        )
    }

    /**
     * Computes realistic naked-eye sky visibility alpha (`0f..1f`) for a planet given its
     * apparent [planetAltitudeDeg], [visualMagnitude], and current [sunAltitudeDeg].
     *
     * Brighter planets (Venus ≈ -4, Jupiter ≈ -2.5) emerge naturally during civil/early
     * nautical twilight, while fainter planets (Saturn, Mercury, distant Mars) emerge as the
     * sky deepens toward nautical/astronomical twilight. Returns `0f` during daytime or when
     * below the horizon / occluded by terrain.
     */
    fun planetVisibilityAlpha(
        planetAltitudeDeg: Double,
        visualMagnitude: Double,
        sunAltitudeDeg: Double,
        isOccludedByTerrain: Boolean,
    ): Float {
        if (isOccludedByTerrain || planetAltitudeDeg <= -0.3) return 0f

        // Onset sun altitude where the planet becomes discernible in twilight sky
        val onsetSunAltDeg = (-5.5 - visualMagnitude * 0.95).coerceIn(-8.5, -1.5)
        val fullSunAltDeg = onsetSunAltDeg - 4.5
        if (sunAltitudeDeg >= onsetSunAltDeg) return 0f

        val skyT = ((onsetSunAltDeg - sunAltitudeDeg) / (onsetSunAltDeg - fullSunAltDeg))
            .coerceIn(0.0, 1.0)
        val skySmooth = skyT * skyT * (3.0 - 2.0 * skyT)

        // Atmospheric extinction near the horizon
        val altT = ((planetAltitudeDeg + 0.3) / 2.8).coerceIn(0.0, 1.0)
        val altSmooth = altT * altT * (3.0 - 2.0 * altT)

        return (skySmooth * altSmooth).toFloat()
    }

    /**
     * Standard atmospheric refraction (degrees) at apparent skyline elevation [apparentAltDeg],
     * normalized so `apparentAltDeg <= 0°` matches [refractionHorizonDeg] (`0.567°` = 34').
     */
    fun atmosphericRefractionDeg(
        apparentAltDeg: Double,
        refractionHorizonDeg: Double = SolarEphemeris.REFRACTION_HORIZON_DEG,
    ): Double {
        if (refractionHorizonDeg <= 0.0) return 0.0
        val h = apparentAltDeg.coerceIn(0.0, 89.9)
        if (h <= 0.0) return refractionHorizonDeg
        val r0 = 1.0 / (60.0 * tan(Math.toRadians(7.31 / 4.4)))
        val rH = 1.0 / (60.0 * tan(Math.toRadians(h + 7.31 / (h + 4.4))))
        return (refractionHorizonDeg * (rH / r0)).coerceAtLeast(0.0)
    }

    /**
     * Effective rise/set center-altitude threshold (degrees) for a celestial body along
     * [azimuthDeg], matching [SolarEphemeris] / [LunarEphemeris] apparent horizon thresholds
     * (`-0.833°` Sun / `-0.825°` Moon, minus optional horizon dip & instantaneous semidiameter)
     * in Street View and across open terrain, while applying altitude-dependent refraction +
     * angular semidiameter across elevated 3D mountain ridges.
     */
    fun apparentHorizonThresholdDeg(
        azimuthDeg: Double,
        fallbackHorizonAltDeg: Double,
        terrainMesh: GroundViewTerrainMesh?,
        refractionHorizonDeg: Double = 0.0,
        semiDiameterDeg: Double = 0.0,
    ): Double {
        if (terrainMesh == null) return fallbackHorizonAltDeg
        val terrainAlt = terrainMesh.sampleHorizonAltDeg(azimuthDeg)
        val offsetDeg = atmosphericRefractionDeg(terrainAlt, refractionHorizonDeg) + semiDiameterDeg
        return if (terrainAlt > 0.0) {
            terrainAlt - offsetDeg
        } else if (offsetDeg > 0.0) {
            min(fallbackHorizonAltDeg, terrainAlt - offsetDeg)
        } else {
            terrainAlt
        }
    }
}

/**
 * 3D intersection result from double-tapping a mountain, ridge, or ground point inside Ground View.
 */
internal data class GroundTerrainHit(
    val eastM: Double,
    val northM: Double,
    val groundRelM: Double,
    val distanceM: Double,
)

/**
 * Abstract elevation sampler returning elevation in meters ASL at `(lat, lng)` and radial
 * distance [distanceMeters] from the observer (allowing multi-zoom LOD selection).
 */
internal fun interface GroundElevationSampler {
    fun sampleElevationAsl(lat: Double, lng: Double, distanceMeters: Double): Double
}

/**
 * Immutable first-person 3D radial terrain mesh centered at observer ground `(0, 0, 0)` in
 * local ENU meters, along with an exact 360° terrain horizon elevation profile.
 *
 * Vertex layout (8 floats = 32 bytes/vertex):
 * `[x, y, z, nx, ny, nz, elevAsl, distMeters]`
 */
internal class GroundViewTerrainMesh(
    val observerGroundAslM: Double,
    val numSectors: Int,
    val numRings: Int,
    val ringDistancesM: FloatArray,
    val ringElevRelM: FloatArray, // size = numRings * numSectors, curved-Earth-adjusted Z rel to observer ground
    val vertexData: FloatArray,
    val indices: IntArray,
    val horizonAltDeg: FloatArray, // size = numSectors
    val eyeHeightAboveGroundM: Double,
    val maxPeakElevAslM: Double,
    val isHighResNear: Boolean,
    val originLat: Double = 0.0,
    val originLng: Double = 0.0,
) {
    /**
     * Recomputes the exact 360° horizon elevation profile for a new observer eye height in < 0.5 ms
     * without re-fetching tiles or rebuilding the GPU vertex buffer.
     */
    fun withEyeHeight(newEyeHeightAboveGroundM: Double): GroundViewTerrainMesh {
        if (abs(newEyeHeightAboveGroundM - eyeHeightAboveGroundM) < 0.05) return this
        val newHorizon = computeHorizonProfile(
            numSectors = numSectors,
            numRings = numRings,
            ringDistancesM = ringDistancesM,
            ringElevRelM = ringElevRelM,
            eyeHeightAboveGroundM = newEyeHeightAboveGroundM,
        )
        return GroundViewTerrainMesh(
            observerGroundAslM = observerGroundAslM,
            numSectors = numSectors,
            numRings = numRings,
            ringDistancesM = ringDistancesM,
            ringElevRelM = ringElevRelM,
            vertexData = vertexData,
            indices = indices,
            horizonAltDeg = newHorizon,
            eyeHeightAboveGroundM = newEyeHeightAboveGroundM,
            maxPeakElevAslM = maxPeakElevAslM,
            isHighResNear = isHighResNear,
            originLat = originLat,
            originLng = originLng,
        )
    }

    /**
     * Smoothly interpolates the real terrain skyline elevation angle (degrees) at [azimuthDeg].
     */
    fun sampleHorizonAltDeg(azimuthDeg: Double): Double {
        if (horizonAltDeg.isEmpty()) return 0.0
        val norm = Compass3DMath.normalizeDegrees(azimuthDeg)
        val f = (norm / 360.0) * numSectors
        val i0 = floor(f).toInt() % numSectors
        val i1 = (i0 + 1) % numSectors
        val t = f - floor(f)
        return horizonAltDeg[i0] * (1.0 - t) + horizonAltDeg[i1] * t
    }

    /**
     * Returns true when a celestial body at `(azimuthDeg, altitudeDeg)` is physically behind
     * the terrain horizon (or below the terrain floor).
     */
    fun isOccludedByTerrain(azimuthDeg: Double, altitudeDeg: Double): Boolean =
        altitudeDeg < sampleHorizonAltDeg(azimuthDeg) - 0.12

    /**
     * Bilinearly samples the curved-Earth-adjusted ground elevation (relative to mesh origin Z=0)
     * at any local ENU coordinate `(eastM, northM)` inside the loaded polar terrain mesh.
     */
    fun sampleGroundRelMeters(eastM: Double, northM: Double): Double {
        if (numRings <= 0 || numSectors <= 0 || ringDistancesM.isEmpty() || ringElevRelM.isEmpty()) {
            return 0.0
        }
        val dist = hypot(eastM, northM)
        if (dist < 1e-3) return 0.0

        val azDeg = Compass3DMath.normalizeDegrees(Math.toDegrees(atan2(eastM, northM)))
        val sf = (azDeg / 360.0) * numSectors
        val s0 = floor(sf).toInt() % numSectors
        val s1 = (s0 + 1) % numSectors
        val st = sf - floor(sf)

        fun ringElevAtSector(ringIdx: Int): Double {
            val base = ringIdx * numSectors
            val z0 = ringElevRelM[base + s0].toDouble()
            val z1 = ringElevRelM[base + s1].toDouble()
            return z0 * (1.0 - st) + z1 * st
        }

        val firstRingD = ringDistancesM[0].toDouble()
        if (dist <= firstRingD) {
            val t = (dist / firstRingD.coerceAtLeast(1.0)).coerceIn(0.0, 1.0)
            return ringElevAtSector(0) * t
        }
        val lastRingIdx = numRings - 1
        if (dist >= ringDistancesM[lastRingIdx].toDouble()) {
            return ringElevAtSector(lastRingIdx)
        }

        // Binary search for bracketing radial rings
        var lo = 0
        var hi = lastRingIdx
        while (lo + 1 < hi) {
            val mid = (lo + hi) ushr 1
            if (ringDistancesM[mid] <= dist) lo = mid else hi = mid
        }
        val d0 = ringDistancesM[lo].toDouble()
        val d1 = ringDistancesM[hi].toDouble()
        val rt = if (d1 > d0) ((dist - d0) / (d1 - d0)).coerceIn(0.0, 1.0) else 0.0
        val z0 = ringElevAtSector(lo)
        val z1 = ringElevAtSector(hi)
        return z0 * (1.0 - rt) + z1 * rt
    }

    /**
     * Ray-marches from observer eye `(eyeEastM, eyeNorthM, eyeElevRelM)` along unit [rayDir]
     * against the 3D terrain mesh to find where the user tapped on a mountain or valley.
     */
    fun raycastTerrain(
        eyeEastM: Double,
        eyeNorthM: Double,
        eyeElevRelM: Double,
        rayDir: Vec3,
        maxDistM: Double = 45_000.0,
    ): GroundTerrainHit? {
        if (numRings <= 0 || ringDistancesM.isEmpty()) return null
        val limitM = min(maxDistM, ringDistancesM[numRings - 1].toDouble() * 0.92)
        var t = 18.0
        var prevT = 0.0
        var prevClearance = eyeElevRelM - sampleGroundRelMeters(eyeEastM, eyeNorthM)

        while (t <= limitM) {
            val px = eyeEastM + rayDir.x * t
            val py = eyeNorthM + rayDir.y * t
            val pz = eyeElevRelM + rayDir.z * t
            val groundZ = sampleGroundRelMeters(px, py)
            val clearance = pz - groundZ

            if (clearance <= 0.0 && prevClearance > 0.0) {
                // Binary search refine exact surface crossing
                var lo = prevT
                var hi = t
                repeat(8) {
                    val mid = 0.5 * (lo + hi)
                    val mx = eyeEastM + rayDir.x * mid
                    val my = eyeNorthM + rayDir.y * mid
                    val mz = eyeElevRelM + rayDir.z * mid
                    if (mz - sampleGroundRelMeters(mx, my) <= 0.0) {
                        hi = mid
                    } else {
                        lo = mid
                    }
                }
                val hitT = 0.5 * (lo + hi)
                val hx = eyeEastM + rayDir.x * hitT
                val hy = eyeNorthM + rayDir.y * hitT
                val hz = sampleGroundRelMeters(hx, hy)
                return GroundTerrainHit(
                    eastM = hx,
                    northM = hy,
                    groundRelM = hz,
                    distanceM = hitT,
                )
            }

            prevT = t
            prevClearance = clearance
            t += max(14.0, t * 0.025)
        }
        return null
    }

    companion object {
        const val FLOATS_PER_VERTEX = 8

        internal fun computeHorizonProfile(
            numSectors: Int,
            numRings: Int,
            ringDistancesM: FloatArray,
            ringElevRelM: FloatArray,
            eyeHeightAboveGroundM: Double,
        ): FloatArray {
            val out = FloatArray(numSectors)
            val eyeZ = eyeHeightAboveGroundM.toFloat()
            for (s in 0 until numSectors) {
                var maxSlope = -10f // ~-84° floor
                for (r in 0 until numRings) {
                    val dist = ringDistancesM[r]
                    if (dist <= 1f) continue
                    val relZ = ringElevRelM[r * numSectors + s] - eyeZ
                    val slope = relZ / dist
                    if (slope > maxSlope) {
                        maxSlope = slope
                    }
                }
                out[s] = Math.toDegrees(atan(maxSlope.toDouble())).toFloat()
            }
            return out
        }
    }
}

/**
 * Multi-zoom bilinear DEM sampler backed by in-memory decoded Terrarium tile patches (`z12`, `z10`, `z8`).
 */
internal class MultiZoomDemSampler(
    private val tilesByZoom: Map<Int, Map<DemTileKey, FloatArray>>,
    private val tileSize: Int = TerrainShadowMath.TILE_SIZE,
) : GroundElevationSampler {

    override fun sampleElevationAsl(lat: Double, lng: Double, distanceMeters: Double): Double {
        val preferredZooms = when {
            distanceMeters < 6_500.0 -> ZOOMS_NEAR
            distanceMeters < 22_000.0 -> ZOOMS_MID
            else -> ZOOMS_FAR
        }
        val clampedLat = lat.coerceIn(-85.05112878, 85.05112878)
        val normX = ((lng + 180.0) / 360.0).let { it - floor(it) }
        val rad = Math.toRadians(clampedLat)
        val normY = ((1.0 - ln(tan(PI / 4.0 + rad / 2.0)) / PI) * 0.5).coerceIn(0.0, 0.9999999)

        for (z in preferredZooms) {
            val zoomMap = tilesByZoom[z] ?: continue
            val n = 1 shl z
            val tx = floor(normX * n).toInt().coerceIn(0, n - 1)
            val ty = floor(normY * n).toInt().coerceIn(0, n - 1)
            val tile = zoomMap[DemTileKey(z, tx, ty)] ?: continue

            val fx = ((normX * n - tx) * tileSize - 0.5).coerceIn(0.0, (tileSize - 1).toDouble())
            val fy = ((normY * n - ty) * tileSize - 0.5).coerceIn(0.0, (tileSize - 1).toDouble())
            val x0 = floor(fx).toInt()
            val y0 = floor(fy).toInt()
            val x1 = (x0 + 1).coerceAtMost(tileSize - 1)
            val y1 = (y0 + 1).coerceAtMost(tileSize - 1)
            val wx = fx - x0
            val wy = fy - y0
            val h00 = tile[y0 * tileSize + x0].toDouble()
            val h10 = tile[y0 * tileSize + x1].toDouble()
            val h01 = tile[y1 * tileSize + x0].toDouble()
            val h11 = tile[y1 * tileSize + x1].toDouble()
            return (h00 * (1.0 - wx) + h10 * wx) * (1.0 - wy) +
                (h01 * (1.0 - wx) + h11 * wx) * wy
        }
        return 0.0
    }

    companion object {
        private val ZOOMS_NEAR = intArrayOf(12, 10, 8)
        private val ZOOMS_MID = intArrayOf(10, 12, 8)
        private val ZOOMS_FAR = intArrayOf(8, 10, 12)
    }
}

/**
 * Trajectory split against the real 3D terrain skyline so unobstructed sky segments render
 * vividly while mountain-occluded segments render softly dashed.
 */
internal data class GroundViewTrajectory3D(
    val visibleSegments: List<List<Vec3>>,
    val occludedSegments: List<List<Vec3>>,
    val hourlyMarks: List<GroundViewHourlyMark>,
)

internal data class GroundViewHourlyMark(
    val hour: Int,
    val point: Vec3,
    val isOccluded: Boolean,
)

/**
 * Builds the 360° × 62 km radial polar terrain mesh from free Terrarium DEM tiles (shared with
 * [TerrainShadowTileProvider]) with zero external paid APIs.
 */
internal object GroundViewTerrainBuilder {

    const val DEFAULT_NUM_SECTORS = 360
    const val DEFAULT_NUM_RINGS = 92
    const val MIN_RING_DISTANCE_M = 20.0
    const val MAX_RING_DISTANCE_M = 62_000.0

    /**
     * Generates a smooth logarithmic-quadratic radial schedule from [minDistM] to [maxDistM]
     * giving tight near-field spacing (~20 m) and crisp distant mountain horizons (~62 km).
     */
    fun buildRingDistances(
        numRings: Int = DEFAULT_NUM_RINGS,
        minDistM: Double = MIN_RING_DISTANCE_M,
        maxDistM: Double = MAX_RING_DISTANCE_M,
    ): FloatArray {
        val out = FloatArray(numRings)
        val denom = (numRings - 1).coerceAtLeast(1).toDouble()
        val ratio = maxDistM / minDistM
        for (i in 0 until numRings) {
            val t = i / denom
            // Blend exponential with a slight power curve so midground (1–15 km) gets extra density
            val d = minDistM * ratio.pow(t.pow(0.92))
            out[i] = d.toFloat()
        }
        return out
    }

    /**
     * Fetches the `3×3` DEM tile grid around `(lat, lng)` at zoom [z] in parallel via the shared
     * [TerrainShadowTileProvider] (reusing RAM & 64 MB binary disk caches).
     */
    private suspend fun fetchPatchAtZoom(
        provider: TerrainShadowTileProvider,
        lat: Double,
        lng: Double,
        z: Int,
        radiusTiles: Int = 1,
    ): Map<DemTileKey, FloatArray> = coroutineScope {
        val clampedLat = lat.coerceIn(-85.05112878, 85.05112878)
        val normX = ((lng + 180.0) / 360.0).let { it - floor(it) }
        val rad = Math.toRadians(clampedLat)
        val normY = ((1.0 - ln(tan(PI / 4.0 + rad / 2.0)) / PI) * 0.5).coerceIn(0.0, 0.9999999)
        val n = 1 shl z
        val cx = floor(normX * n).toInt().coerceIn(0, n - 1)
        val cy = floor(normY * n).toInt().coerceIn(0, n - 1)

        val jobs = ArrayList<kotlinx.coroutines.Deferred<Pair<DemTileKey, FloatArray?>>>()
        for (dy in -radiusTiles..radiusTiles) {
            val ty = (cy + dy).coerceIn(0, n - 1)
            for (dx in -radiusTiles..radiusTiles) {
                val tx = ((cx + dx) % n + n) % n
                val key = DemTileKey(z, tx, ty)
                jobs.add(async(Dispatchers.IO) { key to provider.loadDemTile(z, tx, ty) })
            }
        }
        val result = HashMap<DemTileKey, FloatArray>(jobs.size)
        jobs.awaitAll().forEach { (k, v) ->
            if (v != null) result[k] = v
        }
        result
    }

    /**
     * Progressive 2-wave DEM loader:
     * - Wave 1 loads `z = 10` (3×3) + `z = 8` (3×3) for an immediate full 62 km skyline.
     * - Wave 2 loads `z = 12` (3×3) to sharpen near-field hills & valleys within ~6.5 km.
     */
    suspend fun loadProgressiveMeshes(
        provider: TerrainShadowTileProvider,
        lat: Double,
        lng: Double,
        eyeHeightAboveGroundM: Double,
        onMeshReady: (GroundViewTerrainMesh) -> Unit,
    ) = coroutineScope {
        val z10Job = async { fetchPatchAtZoom(provider, lat, lng, z = 10, radiusTiles = 1) }
        val z8Job = async { fetchPatchAtZoom(provider, lat, lng, z = 8, radiusTiles = 1) }
        val z12Job = async { fetchPatchAtZoom(provider, lat, lng, z = 12, radiusTiles = 1) }

        val z10Tiles = z10Job.await()
        val z8Tiles = z8Job.await()
        if (z10Tiles.isNotEmpty() || z8Tiles.isNotEmpty()) {
            val coarseSampler = MultiZoomDemSampler(
                tilesByZoom = mapOf(10 to z10Tiles, 8 to z8Tiles),
            )
            val coarseMesh = withContext(Dispatchers.Default) {
                buildMesh(
                    lat = lat,
                    lng = lng,
                    sampler = coarseSampler,
                    eyeHeightAboveGroundM = eyeHeightAboveGroundM,
                    isHighResNear = false,
                )
            }
            onMeshReady(coarseMesh)
        }

        val z12Tiles = z12Job.await()
        if (z12Tiles.isNotEmpty()) {
            val fullSampler = MultiZoomDemSampler(
                tilesByZoom = mapOf(12 to z12Tiles, 10 to z10Tiles, 8 to z8Tiles),
            )
            val fineMesh = withContext(Dispatchers.Default) {
                buildMesh(
                    lat = lat,
                    lng = lng,
                    sampler = fullSampler,
                    eyeHeightAboveGroundM = eyeHeightAboveGroundM,
                    isHighResNear = true,
                )
            }
            onMeshReady(fineMesh)
        }
    }

    /**
     * Pure-Kotlin mesh generator — takes any [GroundElevationSampler] and builds a seamless
     * radial polar mesh + central ground cap + smooth vertex normals + exact 360° horizon profile.
     */
    fun buildMesh(
        lat: Double,
        lng: Double,
        sampler: GroundElevationSampler,
        eyeHeightAboveGroundM: Double = 2.0,
        numSectors: Int = DEFAULT_NUM_SECTORS,
        numRings: Int = DEFAULT_NUM_RINGS,
        isHighResNear: Boolean = true,
    ): GroundViewTerrainMesh {
        val ringDistances = buildRingDistances(numRings)
        val observerGroundAsl = sampler.sampleElevationAsl(lat, lng, 0.0)
        val cosLat = cos(Math.toRadians(lat)).coerceAtLeast(0.05)
        val metersPerDegLng = GroundViewCameraMath.METERS_PER_DEG_LAT * cosLat

        // Precompute sector trig tables
        val sinAz = FloatArray(numSectors)
        val cosAz = FloatArray(numSectors)
        val sectorStepRad = (2.0 * PI) / numSectors
        for (s in 0 until numSectors) {
            val rad = s * sectorStepRad
            sinAz[s] = sin(rad).toFloat()
            cosAz[s] = cos(rad).toFloat()
        }

        // Vertex 0 = center point directly beneath observer (0, 0, 0)
        // Vertices 1 .. numRings*numSectors = radial grid (ring r, sector s -> index 1 + r*numSectors + s)
        val totalVertices = 1 + numRings * numSectors
        val posX = FloatArray(totalVertices)
        val posY = FloatArray(totalVertices)
        val posZ = FloatArray(totalVertices)
        val elevAsl = FloatArray(totalVertices)
        val distArr = FloatArray(totalVertices)
        val ringElevRel = FloatArray(numRings * numSectors)

        posX[0] = 0f
        posY[0] = 0f
        posZ[0] = 0f
        elevAsl[0] = observerGroundAsl.toFloat()
        distArr[0] = 0f

        var maxPeakAsl = observerGroundAsl

        for (r in 0 until numRings) {
            val distM = ringDistances[r].toDouble()
            val curveDrop = GroundViewCameraMath.curvedEarthDropMeters(distM)
            val ringBase = r * numSectors
            for (s in 0 until numSectors) {
                val eastM = distM * sinAz[s]
                val northM = distM * cosAz[s]
                val sampleLat = (lat + northM / GroundViewCameraMath.METERS_PER_DEG_LAT).coerceIn(-85.05, 85.05)
                var sampleLng = lng + eastM / metersPerDegLng
                if (sampleLng > 180.0) sampleLng -= 360.0
                if (sampleLng < -180.0) sampleLng += 360.0

                val hAsl = sampler.sampleElevationAsl(sampleLat, sampleLng, distM)
                if (hAsl > maxPeakAsl) maxPeakAsl = hAsl
                val relZ = (hAsl - observerGroundAsl + curveDrop).toFloat()

                val vIdx = 1 + ringBase + s
                posX[vIdx] = eastM.toFloat()
                posY[vIdx] = northM.toFloat()
                posZ[vIdx] = relZ
                elevAsl[vIdx] = hAsl.toFloat()
                distArr[vIdx] = distM.toFloat()
                ringElevRel[ringBase + s] = relZ
            }
        }

        // Pack interleaved vertex buffer with smooth central-difference normals
        val floatsPerVertex = GroundViewTerrainMesh.FLOATS_PER_VERTEX
        val vertexData = FloatArray(totalVertices * floatsPerVertex)

        // Center vertex normal = straight up (0, 0, 1)
        vertexData[0] = 0f; vertexData[1] = 0f; vertexData[2] = 0f
        vertexData[3] = 0f; vertexData[4] = 0f; vertexData[5] = 1f
        vertexData[6] = elevAsl[0]
        vertexData[7] = 0f

        for (r in 0 until numRings) {
            val rPrev = max(0, r - 1)
            val rNext = min(numRings - 1, r + 1)
            val ringBase = r * numSectors
            for (s in 0 until numSectors) {
                val sPrev = if (s == 0) numSectors - 1 else s - 1
                val sNext = if (s == numSectors - 1) 0 else s + 1

                val vIdx = 1 + ringBase + s
                val vIn = if (r == 0) 0 else 1 + rPrev * numSectors + s
                val vOut = 1 + rNext * numSectors + s
                val vLeft = 1 + ringBase + sPrev
                val vRight = 1 + ringBase + sNext

                // Radial tangent (outward)
                val drX = posX[vOut] - posX[vIn]
                val drY = posY[vOut] - posY[vIn]
                val drZ = posZ[vOut] - posZ[vIn]

                // Tangential vector (clockwise around azimuth = +East when facing North)
                val dtX = posX[vRight] - posX[vLeft]
                val dtY = posY[vRight] - posY[vLeft]
                val dtZ = posZ[vRight] - posZ[vLeft]

                // Upward normal = tangent × radial (in right-handed ENU: East × North = +Up!)
                var nx = dtY * drZ - dtZ * drY
                var ny = dtZ * drX - dtX * drZ
                var nz = dtX * drY - dtY * drX
                if (nz < 0f) {
                    nx = -nx; ny = -ny; nz = -nz
                }
                val len = sqrt(nx * nx + ny * ny + nz * nz)
                if (len > 1e-6f) {
                    nx /= len; ny /= len; nz /= len
                } else {
                    nx = 0f; ny = 0f; nz = 1f
                }

                val off = vIdx * floatsPerVertex
                vertexData[off] = posX[vIdx]
                vertexData[off + 1] = posY[vIdx]
                vertexData[off + 2] = posZ[vIdx]
                vertexData[off + 3] = nx
                vertexData[off + 4] = ny
                vertexData[off + 5] = nz
                vertexData[off + 6] = elevAsl[vIdx]
                vertexData[off + 7] = distArr[vIdx]
            }
        }

        // Build triangle index buffer: center fan (numSectors tris) + quads between rings
        val totalTriangles = numSectors + (numRings - 1) * numSectors * 2
        val indices = IntArray(totalTriangles * 3)
        var ptr = 0

        // Center fan (0 -> ring 0)
        for (s in 0 until numSectors) {
            val sNext = if (s == numSectors - 1) 0 else s + 1
            indices[ptr++] = 0
            indices[ptr++] = 1 + sNext
            indices[ptr++] = 1 + s
        }

        // Concentric ring strips
        for (r in 0 until numRings - 1) {
            val row0 = 1 + r * numSectors
            val row1 = 1 + (r + 1) * numSectors
            for (s in 0 until numSectors) {
                val sNext = if (s == numSectors - 1) 0 else s + 1
                val i00 = row0 + s
                val i01 = row0 + sNext
                val i10 = row1 + s
                val i11 = row1 + sNext

                indices[ptr++] = i00
                indices[ptr++] = i01
                indices[ptr++] = i10

                indices[ptr++] = i01
                indices[ptr++] = i11
                indices[ptr++] = i10
            }
        }

        val horizonProfile = GroundViewTerrainMesh.computeHorizonProfile(
            numSectors = numSectors,
            numRings = numRings,
            ringDistancesM = ringDistances,
            ringElevRelM = ringElevRel,
            eyeHeightAboveGroundM = eyeHeightAboveGroundM,
        )

        return GroundViewTerrainMesh(
            observerGroundAslM = observerGroundAsl,
            numSectors = numSectors,
            numRings = numRings,
            ringDistancesM = ringDistances,
            ringElevRelM = ringElevRel,
            vertexData = vertexData,
            indices = indices,
            horizonAltDeg = horizonProfile,
            eyeHeightAboveGroundM = eyeHeightAboveGroundM,
            maxPeakElevAslM = maxPeakAsl,
            isHighResNear = isHighResNear,
            originLat = lat,
            originLng = lng,
        )
    }

    /**
     * Splits a minute-sampled daily Sun or Moon trajectory (`i = 0..1440`) against the real 3D
     * terrain horizon profile so segments above the ridge render vividly while segments behind
     * mountains or below the geometric horizon render softly dashed.
     */
    fun buildTerrainOccludedTrajectory(
        elevations: FloatArray?,
        azimuths: FloatArray?,
        fallbackHorizonAltDeg: Double,
        terrainMesh: GroundViewTerrainMesh?,
        refractionHorizonDeg: Double = 0.0,
        semiDiameterDeg: Double = 0.0,
        radius: Float = 1f,
    ): GroundViewTrajectory3D? {
        if (elevations == null || azimuths == null) return null
        val count = minOf(azimuths.size, elevations.size)
        if (count < 2) return null

        val visibleSegments = mutableListOf<List<Vec3>>()
        val occludedSegments = mutableListOf<List<Vec3>>()
        val hourlyMarks = mutableListOf<GroundViewHourlyMark>()

        fun horizonAt(azDeg: Double): Double = GroundViewCameraMath.apparentHorizonThresholdDeg(
            azimuthDeg = azDeg,
            fallbackHorizonAltDeg = fallbackHorizonAltDeg,
            terrainMesh = terrainMesh,
            refractionHorizonDeg = refractionHorizonDeg,
            semiDiameterDeg = semiDiameterDeg,
        )

        var currentSeg = mutableListOf<Vec3>()
        var currentVisible = elevations[0].toDouble() >= horizonAt(azimuths[0].toDouble())
        val lastIndex = count - 1

        for (i in 0..lastIndex) {
            val az = azimuths[i].toDouble()
            val alt = elevations[i].toDouble()
            val hAlt = horizonAt(az)
            val isVisible = alt >= hAlt
            val isHour = i % 60 == 0
            val isTransition = i > 0 && isVisible != currentVisible

            // Subsample every 3 minutes unless at endpoints, exact hours, or ridge transitions
            if (!isTransition && !isHour && i != lastIndex && i % 3 != 0) {
                continue
            }

            val pt = Compass3DMath.skyToEnu(az, alt, radius)

            if (i == 0) {
                currentSeg.add(pt)
            } else if (!isTransition) {
                currentSeg.add(pt)
            } else {
                // Interpolate exact crossing point on the real terrain ridge crest
                val prevAz = azimuths[i - 1].toDouble()
                val prevAlt = elevations[i - 1].toDouble()
                val prevH = horizonAt(prevAz)
                val d0 = prevAlt - prevH
                val d1 = alt - hAlt
                val t = if (abs(d1 - d0) > 1e-6) {
                    (-d0 / (d1 - d0)).coerceIn(0.0, 1.0)
                } else {
                    0.5
                }
                val azDelta = Compass3DMath.shortestAngleDeltaDeg(prevAz.toFloat(), az.toFloat()).toDouble()
                val crossAz = Compass3DMath.normalizeDegrees(prevAz + azDelta * t)
                val crossAlt = prevAlt + (alt - prevAlt) * t
                val crossPt = Compass3DMath.skyToEnu(crossAz, crossAlt, radius)

                currentSeg.add(crossPt)
                if (currentSeg.size >= 2) {
                    if (currentVisible) visibleSegments.add(currentSeg) else occludedSegments.add(currentSeg)
                }
                currentSeg = mutableListOf(crossPt, pt)
                currentVisible = isVisible
            }

            if (isHour && i / 60 in 0..24) {
                hourlyMarks.add(
                    GroundViewHourlyMark(
                        hour = i / 60,
                        point = pt,
                        isOccluded = !isVisible,
                    ),
                )
            }
        }
        if (currentSeg.size >= 2) {
            if (currentVisible) visibleSegments.add(currentSeg) else occludedSegments.add(currentSeg)
        }

        return GroundViewTrajectory3D(
            visibleSegments = visibleSegments,
            occludedSegments = occludedSegments,
            hourlyMarks = hourlyMarks,
        )
    }
}

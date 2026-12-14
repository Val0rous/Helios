package com.ephemeris.helios.ui.composables.maps

import com.ephemeris.helios.data.HeliosBackendClient
import com.ephemeris.helios.data.StreetImageryItem
import com.ephemeris.helios.data.StreetImageryProvider
import com.ephemeris.helios.data.StreetImagerySelector
import com.ephemeris.helios.data.StreetImagerySourcePreference
import com.ephemeris.helios.utils.calc.LunarEphemeris
import com.ephemeris.helios.utils.calc.MilkyWayEphemeris
import com.ephemeris.helios.utils.calc.SolarEphemeris
import com.ephemeris.helios.utils.location.Coordinates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class GroundViewTerrainEngineTest {

    @Test
    fun buildOrientationMatrix_roundTripsCameraAimAcrossAzimuthAndPitch() {
        val cases = listOf(
            0f to 0f,
            45f to 15f,
            90f to -20f,
            180f to 42f,
            270f to -35f,
            315f to 75f,
        )
        for ((az, pitch) in cases) {
            val rWorld = GroundViewCameraMath.buildOrientationMatrix(az, pitch)
            val aim = ArSkyMath.extractCameraAim(rWorld)
            val azDelta = abs(Compass3DMath.shortestAngleDeltaDeg(az, aim.azimuthDeg))
            assertTrue("Azimuth mismatch for ($az, $pitch): got ${aim.azimuthDeg}", azDelta < 0.01f)
            assertEquals("Pitch mismatch for ($az, $pitch)", pitch, aim.altitudeDeg, 0.01f)
            assertEquals("Level camera should have ~0 roll", 0f, aim.rollDeg, 0.05f)
        }
    }

    @Test
    fun glViewProjection_matchesArCameraProjectionToSubPixelAccuracy() {
        val width = 1080f
        val height = 2400f
        val fov = GroundViewCameraMath.buildSyntheticFov(width, height, zoomRatio = 1.6f)
        val rWorld = GroundViewCameraMath.buildOrientationMatrix(azimuthDeg = 132f, altitudeDeg = 18f)

        val view = FloatArray(16)
        val proj = FloatArray(16)
        val vp = FloatArray(16)
        GroundViewCameraMath.buildGlViewMatrix(rWorld, eyeZ = 0f, out = view)
        GroundViewCameraMath.buildGlProjectionMatrix(fov, nearM = 1.2f, farM = 80_000f, out = proj)
        multiplyColMajorMat4(proj, view, vp)

        val arProj = ArSkyMath.ArCameraProjection(rWorld, fov, width, height)

        val targets = listOf(
            132.0 to 18.0, // screen center
            142.0 to 26.0, // upper-right
            122.0 to 8.0,  // lower-left
            136.0 to 3.0,  // near horizon
        )
        val farDist = 50_000.0
        for ((az, alt) in targets) {
            val canvasPt = arProj.projectSky(az, alt)
            assertNotNull("Expected target ($az, $alt) to project in front of camera", canvasPt)
            canvasPt!!

            val azRad = Math.toRadians(az)
            val altRad = Math.toRadians(alt)
            val wx = (farDist * cos(altRad) * sin(azRad)).toFloat()
            val wy = (farDist * cos(altRad) * cos(azRad)).toFloat()
            val wz = (farDist * sin(altRad)).toFloat()

            val cx = vp[0] * wx + vp[4] * wy + vp[8] * wz + vp[12]
            val cy = vp[1] * wx + vp[5] * wy + vp[9] * wz + vp[13]
            val cw = vp[3] * wx + vp[7] * wy + vp[11] * wz + vp[15]
            assertTrue("Clip w must be positive", cw > 0f)

            val ndcX = cx / cw
            val ndcY = cy / cw
            val glScreenX = (ndcX * 0.5f + 0.5f) * width
            val glScreenY = (0.5f - ndcY * 0.5f) * height

            assertEquals("Screen X mismatch at ($az, $alt)", canvasPt.x, glScreenX, 0.2f)
            assertEquals("Screen Y mismatch at ($az, $alt)", canvasPt.y, glScreenY, 0.2f)
        }
    }

    @Test
    fun curvedEarthDrop_matchesRefractedEarthRadius() {
        assertEquals(0.0, GroundViewCameraMath.curvedEarthDropMeters(0.0), 1e-6)
        // d = 60 km -> -60_000^2 / (2 * 7_323_000) ≈ -245.80 m
        assertEquals(-245.80, GroundViewCameraMath.curvedEarthDropMeters(60_000.0), 0.15)
    }

    @Test
    fun equivalentFocalLengthMm_scalesLinearlyWithZoom() {
        val fov1x = GroundViewCameraMath.buildSyntheticFov(1080f, 2400f, zoomRatio = 1f)
        val fov2x = GroundViewCameraMath.buildSyntheticFov(1080f, 2400f, zoomRatio = 2f)
        val mm1x = GroundViewCameraMath.equivalentFocalLengthMm(fov1x)
        val mm2x = GroundViewCameraMath.equivalentFocalLengthMm(fov2x)
        assertTrue("1x should be wide-angle (~24-30mm), got $mm1x", mm1x in 22..32)
        assertTrue("2x should be roughly double 1x, got $mm2x vs $mm1x", mm2x in (mm1x * 1.8).toInt()..(mm1x * 2.2).toInt())
    }

    @Test
    fun buildMesh_computesExactMountainRidgeHorizonAndFastEyeHeightUpdate() {
        val observerLat = 45.0
        val observerLng = 10.0
        val ridgeDistM = 10_000.0
        val ridgeHeightM = 1_000.0
        val metersPerDegLng = GroundViewCameraMath.METERS_PER_DEG_LAT * cos(Math.toRadians(observerLat))

        // Synthetic DEM: flat sea-level plain with a 1,000 m ridge starting at 10 km due East
        val sampler = GroundElevationSampler { lat, lng, _ ->
            val eastM = (lng - observerLng) * metersPerDegLng
            val northM = (lat - observerLat) * GroundViewCameraMath.METERS_PER_DEG_LAT
            val d = hypot(eastM, northM)
            if (eastM > 0.0 && abs(northM) < 2_500.0 && d in ridgeDistM..(ridgeDistM + 2_000.0)) {
                ridgeHeightM
            } else {
                0.0
            }
        }

        val mesh2m = GroundViewTerrainBuilder.buildMesh(
            lat = observerLat,
            lng = observerLng,
            sampler = sampler,
            eyeHeightAboveGroundM = 2.0,
            numSectors = 180,
            numRings = 64,
            isHighResNear = true,
        )

        val peakRingDistM = mesh2m.ringDistancesM.first { it >= ridgeDistM }.toDouble()
        val expectedDrop = GroundViewCameraMath.curvedEarthDropMeters(peakRingDistM)
        val expectedEastAltDeg = Math.toDegrees(atan((ridgeHeightM - 2.0 + expectedDrop) / peakRingDistM))

        val eastHorizon = mesh2m.sampleHorizonAltDeg(90.0)
        assertEquals("Eastern ridge horizon angle mismatch", expectedEastAltDeg, eastHorizon, 0.05)
        assertTrue("Point behind eastern peak should be occluded", mesh2m.isOccludedByTerrain(90.0, eastHorizon - 1.5))
        assertFalse("Point above eastern peak should be visible", mesh2m.isOccludedByTerrain(90.0, eastHorizon + 1.5))

        // Due West is flat plain -> horizon slightly below 0° due to Earth curvature + eye height
        val westHorizon = mesh2m.sampleHorizonAltDeg(270.0)
        assertTrue("Flat western horizon should be <= 0.1°, got $westHorizon", westHorizon <= 0.1)

        // Raising eye height to +500m lowers angular ridge height AND reuses vertex/index buffers
        val mesh500m = mesh2m.withEyeHeight(500.0)
        assertSame(mesh2m.vertexData, mesh500m.vertexData)
        assertSame(mesh2m.indices, mesh500m.indices)
        val eastHorizon500m = mesh500m.sampleHorizonAltDeg(90.0)
        assertTrue(
            "Higher vantage point must reduce angular ridge elevation ($eastHorizon500m < $eastHorizon)",
            eastHorizon500m < eastHorizon - 2.0,
        )
    }

    @Test
    fun buildTerrainOccludedTrajectory_splitsPathAtMountainRidgeCrest() {
        // Construct a synthetic 15° high ridge across East (60°..120°)
        val numSectors = 360
        val horizonProfile = FloatArray(numSectors) { s ->
            if (s in 60..120) 15f else 0f
        }
        val mesh = GroundViewTerrainMesh(
            observerGroundAslM = 500.0,
            numSectors = numSectors,
            numRings = 1,
            ringDistancesM = floatArrayOf(1000f),
            ringElevRelM = FloatArray(numSectors),
            vertexData = FloatArray(0),
            indices = IntArray(0),
            horizonAltDeg = horizonProfile,
            eyeHeightAboveGroundM = 2.0,
            maxPeakElevAslM = 2000.0,
            isHighResNear = true,
        )

        // 181-minute trajectory due East (az = 90°) climbing linearly from 0° to 30° (10°/hour)
        val elevations = FloatArray(181) { i -> i * (30f / 180f) }
        val azimuths = FloatArray(181) { 90f }

        val trajectory = GroundViewTerrainBuilder.buildTerrainOccludedTrajectory(
            elevations = elevations,
            azimuths = azimuths,
            fallbackHorizonAltDeg = 0.0,
            terrainMesh = mesh,
        )
        assertNotNull(trajectory)
        trajectory!!

        // 0°..15° is occluded behind the eastern mountain; 15°..30° is visible above the ridge
        assertEquals(1, trajectory.occludedSegments.size)
        assertEquals(1, trajectory.visibleSegments.size)

        // Hourly marks: h=0 (0° occluded), h=1 (10° occluded), h=2 (20° visible), h=3 (30° visible)
        val byHour = trajectory.hourlyMarks.associateBy { it.hour }
        assertTrue(byHour[0]!!.isOccluded)
        assertTrue(byHour[1]!!.isOccluded)
        assertFalse(byHour[2]!!.isOccluded)
        assertFalse(byHour[3]!!.isOccluded)

        // Crossing point at end of occluded segment should sit right at 15° altitude (sin 15° ≈ 0.2588)
        val crossing = trajectory.occludedSegments.first().last()
        assertEquals(sin(Math.toRadians(15.0)).toFloat(), crossing.z, 0.005f)
    }

    @Test
    fun screenPointToWorldRay_invertsArCameraProjection() {
        val width = 1080f
        val height = 2400f
        val fov = GroundViewCameraMath.buildSyntheticFov(width, height, zoomRatio = 1.4f)
        val rWorld = GroundViewCameraMath.buildOrientationMatrix(azimuthDeg = 210f, altitudeDeg = 12f)
        val proj = ArSkyMath.ArCameraProjection(rWorld, fov, width, height)

        val targetVec = Compass3DMath.skyToEnu(azimuthDeg = 224.0, altitudeDeg = 19.0, radius = 1f)
        val screenPt = proj.project(targetVec)
        assertNotNull(screenPt)
        screenPt!!

        val ray = GroundViewCameraMath.screenPointToWorldRay(
            rWorld = rWorld,
            fov = fov,
            screenX = screenPt.x,
            screenY = screenPt.y,
            widthPx = width,
            heightPx = height,
        )
        assertEquals(targetVec.x, ray.x, 1e-3f)
        assertEquals(targetVec.y, ray.y, 1e-3f)
        assertEquals(targetVec.z, ray.z, 1e-3f)
    }

    @Test
    fun enuLatLngOffset_roundTripsAccurately() {
        val originLat = 46.5405 // Dolomites
        val originLng = 12.1357
        val eastM = 3_420.0
        val northM = -1_850.0

        val (newLat, newLng) = GroundViewCameraMath.offsetLatLngByEnuMeters(originLat, originLng, eastM, northM)
        val (dx, dy) = GroundViewCameraMath.latLngDeltaToEnuMeters(originLat, originLng, newLat, newLng)

        assertEquals(eastM, dx, 1.0)
        assertEquals(northM, dy, 1.0)
    }

    @Test
    fun raycastTerrain_hitsEasternMountainSlopeAndMissesOpenSky() {
        val observerLat = 45.0
        val observerLng = 10.0
        val ridgeDistM = 10_000.0
        val ridgeHeightM = 1_000.0
        val metersPerDegLng = GroundViewCameraMath.METERS_PER_DEG_LAT * cos(Math.toRadians(observerLat))

        val sampler = GroundElevationSampler { lat, lng, _ ->
            val eastM = (lng - observerLng) * metersPerDegLng
            val northM = (lat - observerLat) * GroundViewCameraMath.METERS_PER_DEG_LAT
            val d = hypot(eastM, northM)
            if (eastM > 0.0 && abs(northM) < 3_000.0 && d in ridgeDistM..(ridgeDistM + 2_500.0)) {
                ridgeHeightM
            } else {
                0.0
            }
        }

        val mesh = GroundViewTerrainBuilder.buildMesh(
            lat = observerLat,
            lng = observerLng,
            sampler = sampler,
            eyeHeightAboveGroundM = 2.0,
            numSectors = 180,
            numRings = 64,
            isHighResNear = true,
        )

        // Aim at +3° East (below the ~5.6° ridge crest) -> must hit the eastern ridge wall around ~10 km
        val hitRay = Compass3DMath.skyToEnu(azimuthDeg = 90.0, altitudeDeg = 3.0, radius = 1f)
        val hit = mesh.raycastTerrain(eyeEastM = 0.0, eyeNorthM = 0.0, eyeElevRelM = 2.0, rayDir = hitRay)
        assertNotNull("Expected ray toward eastern ridge to hit terrain", hit)
        hit!!
        assertTrue("Hit should be due East near 10 km, got east=${hit.eastM}", hit.eastM in 8_500.0..11_500.0)
        assertTrue("Hit north offset should be ~0, got ${hit.northM}", abs(hit.northM) < 250.0)

        // Aim at +20° East (well above the ridge crest) -> open sky, null hit
        val skyRay = Compass3DMath.skyToEnu(azimuthDeg = 90.0, altitudeDeg = 20.0, radius = 1f)
        val skyHit = mesh.raycastTerrain(eyeEastM = 0.0, eyeNorthM = 0.0, eyeElevRelM = 2.0, rayDir = skyRay)
        assertTrue("Open sky ray should not intersect terrain", skyHit == null)
    }

    @Test
    fun enuToEclipticMatrix_isOrthonormalAndKeepsNorthCelestialPoleStationaryAcrossTime() {
        val lat = 45.0
        val lng = 12.0
        val t0 = 1_710_979_200_000L // 2024-03-21T00:00:00Z
        val t6h = t0 + 6L * 3_600_000L

        val m0 = GroundViewCameraMath.buildEnuToEclipticMatrix(lat, lng, t0)
        val m6 = GroundViewCameraMath.buildEnuToEclipticMatrix(lat, lng, t6h)

        // Verify orthonormality of columns of m0
        fun dotCol(m: FloatArray, c1: Int, c2: Int): Float =
            m[c1 * 3] * m[c2 * 3] + m[c1 * 3 + 1] * m[c2 * 3 + 1] + m[c1 * 3 + 2] * m[c2 * 3 + 2]
        assertEquals(1f, dotCol(m0, 0, 0), 1e-4f)
        assertEquals(1f, dotCol(m0, 1, 1), 1e-4f)
        assertEquals(1f, dotCol(m0, 2, 2), 1e-4f)
        assertEquals(0f, dotCol(m0, 0, 1), 1e-4f)
        assertEquals(0f, dotCol(m0, 1, 2), 1e-4f)
        assertEquals(0f, dotCol(m0, 0, 2), 1e-4f)

        // North Celestial Pole sits due North (az=0°) at altitude = observer latitude (+45°)
        // and MUST map to the exact same ecliptic vector 6 hours later
        val ncpEnu = Compass3DMath.skyToEnu(azimuthDeg = 0.0, altitudeDeg = lat, radius = 1f)
        fun mulMat3(m: FloatArray, v: Vec3): Vec3 = Vec3(
            x = m[0] * v.x + m[3] * v.y + m[6] * v.z,
            y = m[1] * v.x + m[4] * v.y + m[7] * v.z,
            z = m[2] * v.x + m[5] * v.y + m[8] * v.z,
        )
        val ncp0 = mulMat3(m0, ncpEnu)
        val ncp6 = mulMat3(m6, ncpEnu)
        assertEquals(ncp0.x, ncp6.x, 1e-4f)
        assertEquals(ncp0.y, ncp6.y, 1e-4f)
        assertEquals(ncp0.z, ncp6.z, 1e-4f)
        // NCP in ecliptic coords is tilted by obliquity 23.439° from ecliptic pole: (0, sin(eps), cos(eps))
        assertEquals(0f, ncp0.x, 1e-4f)
        assertEquals(sin(Math.toRadians(23.439291)).toFloat(), ncp0.y, 1e-3f)
        assertEquals(cos(Math.toRadians(23.439291)).toFloat(), ncp0.z, 1e-3f)

        // Meanwhile, local Zenith rotates ~90° across the celestial sphere in 6 hours!
        val zen0 = mulMat3(m0, Vec3(0f, 0f, 1f))
        val zen6 = mulMat3(m6, Vec3(0f, 0f, 1f))
        val shift = hypot((zen6.x - zen0.x).toDouble(), (zen6.y - zen0.y).toDouble())
        assertTrue("Expected starfield to rotate significantly in 6h, shift=$shift", shift > 0.8)
    }

    @Test
    fun equirectangularUvForRay_alignsHeadingToCenterAndWrapsCleanly() {
        // Photo captured facing East (heading = 90°)
        // Looking East (horizon) -> center of equirectangular texture (u = 0.5, v = 0.5)
        val (uCenter, vCenter) = GlGroundViewRenderer.equirectangularUvForRay(
            rayEast = 1.0,
            rayNorth = 0.0,
            rayUp = 0.0,
            headingDeg = 90.0,
        )
        assertEquals(0.5, uCenter, 1e-4)
        assertEquals(0.5, vCenter, 1e-4)

        // Looking 90° to the right of East (South, az = 180°) -> u = 0.75
        val (uRight, vRight) = GlGroundViewRenderer.equirectangularUvForRay(
            rayEast = 0.0,
            rayNorth = -1.0,
            rayUp = 0.0,
            headingDeg = 90.0,
        )
        assertEquals(0.75, uRight, 1e-4)
        assertEquals(0.5, vRight, 1e-4)

        // Looking 90° to the left of East (North, az = 0°) -> u = 0.25
        val (uLeft, _) = GlGroundViewRenderer.equirectangularUvForRay(
            rayEast = 0.0,
            rayNorth = 1.0,
            rayUp = 0.0,
            headingDeg = 90.0,
        )
        assertEquals(0.25, uLeft, 1e-4)

        // Zenith maps near top of Bitmap (v ≈ 0.0), Nadir maps near bottom (v ≈ 1.0)
        val (_, vZenith) = GlGroundViewRenderer.equirectangularUvForRay(0.0, 0.0, 1.0, 90.0)
        val (_, vNadir) = GlGroundViewRenderer.equirectangularUvForRay(0.0, 0.0, -1.0, 90.0)
        assertEquals(0.001, vZenith, 1e-4)
        assertEquals(0.999, vNadir, 1e-4)
    }

    @Test
    fun parseStreetImageryJson_parsesPanoramaxAndMapillaryCandidates() {
        val json = """
            {
              "best": {
                "provider": "panoramax",
                "id": "pano-1",
                "lat": 45.4642,
                "lon": 9.1900,
                "distanceMeters": 12.4,
                "headingDeg": 135.5,
                "isPano": true,
                "imageUrl": "https://api.panoramax.xyz/pictures/pano-1/hd.jpg",
                "thumbUrl": "https://api.panoramax.xyz/pictures/pano-1/thumb.jpg",
                "capturedAt": "2024-06-15T10:22:00Z",
                "attribution": "© Alice via Panoramax"
              },
              "candidates": [
                {
                  "provider": "panoramax",
                  "id": "pano-1",
                  "lat": 45.4642,
                  "lon": 9.1900,
                  "distanceMeters": 12.4,
                  "headingDeg": 135.5,
                  "isPano": true,
                  "imageUrl": "https://api.panoramax.xyz/pictures/pano-1/hd.jpg",
                  "thumbUrl": "https://api.panoramax.xyz/pictures/pano-1/thumb.jpg",
                  "capturedAt": "2024-06-15T10:22:00Z",
                  "attribution": "© Alice via Panoramax"
                },
                {
                  "provider": "mapillary",
                  "id": "99887766",
                  "lat": 45.4645,
                  "lon": 9.1902,
                  "distanceMeters": 34.0,
                  "headingDeg": null,
                  "isPano": false,
                  "imageUrl": "https://scontent.mapillary.com/img.jpg",
                  "thumbUrl": null,
                  "capturedAt": "2023-11-02T08:00:00.000Z",
                  "attribution": "© Mapillary contributors (CC-BY-SA)"
                },
                {
                  "provider": "mapillary",
                  "id": "bad-http-url",
                  "lat": 45.46,
                  "lon": 9.19,
                  "distanceMeters": 50.0,
                  "headingDeg": 10.0,
                  "isPano": false,
                  "imageUrl": "http://insecure.example.com/img.jpg"
                }
              ],
              "sources": {
                "panoramax": "ok",
                "mapillary": "ok"
              }
            }
        """.trimIndent()

        val parsed = HeliosBackendClient.parseStreetImageryJson(json)
        assertEquals("ok", parsed.panoramaxStatus)
        assertEquals("ok", parsed.mapillaryStatus)
        // Insecure http:// URL candidate must be rejected
        assertEquals(2, parsed.candidates.size)
        val best = parsed.best
        assertNotNull(best)
        best!!
        assertEquals(StreetImageryProvider.PANORAMAX, best.provider)
        assertTrue(best.isPano)
        assertEquals(135.5, best.headingDeg!!, 1e-6)
        assertEquals(StreetImageryProvider.MAPILLARY, parsed.candidates[1].provider)
        assertFalse(parsed.candidates[1].isPano)
        assertEquals(null, parsed.candidates[1].headingDeg)
    }

    @Test
    fun streetImagerySelector_prefersGeoOptimalProviderInAutoAndRespectsManualSelection() {
        // Regional defaults: Panoramax in France/Switzerland/Benelux/Réunion, Mapillary globally elsewhere
        assertEquals(
            StreetImageryProvider.PANORAMAX,
            StreetImagerySelector.preferredAutoProviderForLocation(48.8566, 2.3522), // Paris
        )
        assertEquals(
            StreetImageryProvider.PANORAMAX,
            StreetImagerySelector.preferredAutoProviderForLocation(46.2044, 6.1432), // Geneva
        )
        assertEquals(
            StreetImageryProvider.PANORAMAX,
            StreetImagerySelector.preferredAutoProviderForLocation(-21.1151, 55.5364), // Réunion
        )
        assertEquals(
            StreetImageryProvider.MAPILLARY,
            StreetImagerySelector.preferredAutoProviderForLocation(40.7128, -74.0060), // New York
        )
        assertEquals(
            StreetImageryProvider.MAPILLARY,
            StreetImagerySelector.preferredAutoProviderForLocation(35.6762, 139.6503), // Tokyo
        )
        assertEquals(
            StreetImageryProvider.MAPILLARY,
            StreetImagerySelector.preferredAutoProviderForLocation(41.9028, 12.4964), // Rome
        )

        fun item(provider: StreetImageryProvider, id: String, distM: Double, isPano: Boolean) = StreetImageryItem(
            provider = provider,
            id = id,
            latitude = 0.0,
            longitude = 0.0,
            distanceMeters = distM,
            headingDeg = 0.0,
            isPano = isPano,
            imageUrl = "https://example.com/$id.jpg",
            thumbUrl = null,
            capturedAt = null,
            attribution = "© test",
        )

        val candidates = listOf(
            item(StreetImageryProvider.MAPILLARY, "m-pano", distM = 15.0, isPano = true),
            item(StreetImageryProvider.PANORAMAX, "p-pano", distM = 28.0, isPano = true),
            item(StreetImageryProvider.MAPILLARY, "m-flat", distM = 4.0, isPano = false),
        )

        // In Paris, Auto prefers Panoramax 360° over Mapillary 360° within 35m tolerance
        val parisAuto = StreetImagerySelector.rankCandidates(
            candidates = candidates,
            latitude = 48.8566,
            longitude = 2.3522,
            preference = StreetImagerySourcePreference.AUTO,
        )
        assertEquals("p-pano", parisAuto.first().id)
        assertEquals("m-flat", parisAuto.last().id) // flat photo always trails 360° panos

        // In New York, Auto prefers Mapillary 360° over Panoramax 360°
        val nycAuto = StreetImagerySelector.rankCandidates(
            candidates = candidates,
            latitude = 40.7128,
            longitude = -74.0060,
            preference = StreetImagerySourcePreference.AUTO,
        )
        assertEquals("m-pano", nycAuto.first().id)

        // Explicit Panoramax / Mapillary filters return only that provider
        val onlyPanoramax = StreetImagerySelector.rankCandidates(
            candidates = candidates,
            latitude = 40.7128,
            longitude = -74.0060,
            preference = StreetImagerySourcePreference.PANORAMAX,
        )
        assertEquals(listOf("p-pano"), onlyPanoramax.map { it.id })

        val onlyMapillary = StreetImagerySelector.rankCandidates(
            candidates = candidates,
            latitude = 48.8566,
            longitude = 2.3522,
            preference = StreetImagerySourcePreference.MAPILLARY,
        )
        assertEquals(listOf("m-pano", "m-flat"), onlyMapillary.map { it.id })
    }

    @Test
    fun enuToGalacticMatrix_isOrthonormalAndAlignsGalacticCenterToPositiveX() {
        val lat = 45.4642
        val lng = 9.1900
        // Summer night in northern hemisphere when Galactic Center is well above the horizon
        val utc = ZonedDateTime.of(2025, 7, 15, 22, 0, 0, 0, ZoneOffset.UTC)
        val epochMillis = utc.toInstant().toEpochMilli()

        val m = GroundViewCameraMath.buildEnuToGalacticMatrix(lat, lng, epochMillis)

        // Verify orthonormality of columns
        fun dotCol(c1: Int, c2: Int): Float =
            m[c1 * 3] * m[c2 * 3] + m[c1 * 3 + 1] * m[c2 * 3 + 1] + m[c1 * 3 + 2] * m[c2 * 3 + 2]
        assertEquals(1f, dotCol(0, 0), 1e-4f)
        assertEquals(1f, dotCol(1, 1), 1e-4f)
        assertEquals(1f, dotCol(2, 2), 1e-4f)
        assertEquals(0f, dotCol(0, 1), 1e-4f)
        assertEquals(0f, dotCol(1, 2), 1e-4f)
        assertEquals(0f, dotCol(0, 2), 1e-4f)

        // Check alignment against MilkyWayEphemeris.calculatePosition (Galactic Center Sgr A*)
        val core = MilkyWayEphemeris.calculatePosition(utc, Coordinates(lat, lng))
        val coreEnu = Compass3DMath.skyToEnu(azimuthDeg = core.azimuth, altitudeDeg = core.altitude, radius = 1f)
        val galX = m[0] * coreEnu.x + m[3] * coreEnu.y + m[6] * coreEnu.z
        val galY = m[1] * coreEnu.x + m[4] * coreEnu.y + m[7] * coreEnu.z
        val galZ = m[2] * coreEnu.x + m[5] * coreEnu.y + m[8] * coreEnu.z

        // Galactic Center should map to +X_gal = (1, 0, 0) within < 1° (J2000 vs precession-of-date)
        val angleDeg = Math.toDegrees(acos(galX.toDouble().coerceIn(-1.0, 1.0)))
        assertTrue("Galactic center misalignment: $angleDeg° (vec=($galX, $galY, $galZ))", angleDeg < 1.0)
        assertEquals(0f, galY, 0.02f)
        assertEquals(0f, galZ, 0.02f)
    }

    @Test
    fun planetVisibilityAlpha_gatesBySkyDimnessMagnitudeAndTerrainOcclusion() {
        // Daytime: even Venus (-4.2) is hidden
        assertEquals(
            0f,
            GroundViewCameraMath.planetVisibilityAlpha(
                planetAltitudeDeg = 25.0,
                visualMagnitude = -4.2,
                sunAltitudeDeg = 5.0,
                isOccludedByTerrain = false,
            ),
            1e-6f,
        )

        // Below horizon or occluded behind a mountain: always hidden even at midnight
        assertEquals(
            0f,
            GroundViewCameraMath.planetVisibilityAlpha(
                planetAltitudeDeg = -1.0,
                visualMagnitude = -4.2,
                sunAltitudeDeg = -20.0,
                isOccludedByTerrain = false,
            ),
            1e-6f,
        )
        assertEquals(
            0f,
            GroundViewCameraMath.planetVisibilityAlpha(
                planetAltitudeDeg = 12.0,
                visualMagnitude = -2.5,
                sunAltitudeDeg = -20.0,
                isOccludedByTerrain = true,
            ),
            1e-6f,
        )

        // Civil twilight (sun = -3.5°): bright Venus (-4.2) is already emerging while fainter Saturn (+0.8) is still hidden
        val venusTwilight = GroundViewCameraMath.planetVisibilityAlpha(
            planetAltitudeDeg = 18.0,
            visualMagnitude = -4.2,
            sunAltitudeDeg = -3.5,
            isOccludedByTerrain = false,
        )
        val saturnTwilight = GroundViewCameraMath.planetVisibilityAlpha(
            planetAltitudeDeg = 18.0,
            visualMagnitude = 0.8,
            sunAltitudeDeg = -3.5,
            isOccludedByTerrain = false,
        )
        assertTrue("Venus should be visible at sunAlt=-3.5°, got $venusTwilight", venusTwilight > 0.2f)
        assertEquals("Saturn should still be hidden at sunAlt=-3.5°", 0f, saturnTwilight, 1e-6f)

        // Deep astronomical night (sun = -18°), clear above horizon: all naked-eye planets fully visible
        val saturnNight = GroundViewCameraMath.planetVisibilityAlpha(
            planetAltitudeDeg = 25.0,
            visualMagnitude = 0.8,
            sunAltitudeDeg = -18.0,
            isOccludedByTerrain = false,
        )
        assertEquals(1f, saturnNight, 1e-4f)
    }

    @Test
    fun apparentHorizonThreshold_matchesHeliosRiseSetThresholdsOnFlatAndMountainTerrain() {
        // Street View (no terrain mesh): matches SolarEphemeris / LunarEphemeris thresholds verbatim
        assertEquals(
            SolarEphemeris.ALT_SUNRISE_SUNSET,
            GroundViewCameraMath.apparentHorizonThresholdDeg(
                azimuthDeg = 90.0,
                fallbackHorizonAltDeg = SolarEphemeris.ALT_SUNRISE_SUNSET,
                terrainMesh = null,
                refractionHorizonDeg = SolarEphemeris.REFRACTION_HORIZON_DEG,
                semiDiameterDeg = SolarEphemeris.MEAN_SEMI_DIAMETER_DEG,
            ),
            1e-6,
        )
        assertEquals(
            LunarEphemeris.ALT_MOONRISE_MOONSET,
            GroundViewCameraMath.apparentHorizonThresholdDeg(
                azimuthDeg = 90.0,
                fallbackHorizonAltDeg = LunarEphemeris.ALT_MOONRISE_MOONSET,
                terrainMesh = null,
                refractionHorizonDeg = LunarEphemeris.REFRACTION_HORIZON_DEG,
                semiDiameterDeg = LunarEphemeris.MEAN_SEMI_DIAMETER_DEG,
            ),
            1e-6,
        )

        // Synthetic 3D mesh: flat 0° horizon West (270°), 10° mountain ridge East (90°)
        val horizonProfile = FloatArray(360) { az -> if (az in 80..100) 10f else 0f }
        val mesh = GroundViewTerrainMesh(
            observerGroundAslM = 0.0,
            numSectors = 360,
            numRings = 1,
            ringDistancesM = floatArrayOf(1000f),
            ringElevRelM = FloatArray(360),
            vertexData = FloatArray(0),
            indices = IntArray(0),
            horizonAltDeg = horizonProfile,
            eyeHeightAboveGroundM = 2.0,
            maxPeakElevAslM = 1000.0,
            isHighResNear = true,
        )

        // Flat horizon in 3D Ground Mode matches -0.833° (Sun) / -0.825° (Moon) instead of 0°
        val flatSunThreshold = GroundViewCameraMath.apparentHorizonThresholdDeg(
            azimuthDeg = 270.0,
            fallbackHorizonAltDeg = SolarEphemeris.ALT_SUNRISE_SUNSET,
            terrainMesh = mesh,
            refractionHorizonDeg = SolarEphemeris.REFRACTION_HORIZON_DEG,
            semiDiameterDeg = SolarEphemeris.MEAN_SEMI_DIAMETER_DEG,
        )
        assertEquals(SolarEphemeris.ALT_SUNRISE_SUNSET, flatSunThreshold, 1e-4)

        val flatMoonThreshold = GroundViewCameraMath.apparentHorizonThresholdDeg(
            azimuthDeg = 270.0,
            fallbackHorizonAltDeg = LunarEphemeris.ALT_MOONRISE_MOONSET,
            terrainMesh = mesh,
            refractionHorizonDeg = LunarEphemeris.REFRACTION_HORIZON_DEG,
            semiDiameterDeg = LunarEphemeris.MEAN_SEMI_DIAMETER_DEG,
        )
        assertEquals(LunarEphemeris.ALT_MOONRISE_MOONSET, flatMoonThreshold, 1e-4)

        // Over a 10° mountain ridge, refraction diminishes (~0.09°) + 0.266° semidiameter -> ~9.64°
        val mountainSunThreshold = GroundViewCameraMath.apparentHorizonThresholdDeg(
            azimuthDeg = 90.0,
            fallbackHorizonAltDeg = SolarEphemeris.ALT_SUNRISE_SUNSET,
            terrainMesh = mesh,
            refractionHorizonDeg = SolarEphemeris.REFRACTION_HORIZON_DEG,
            semiDiameterDeg = SolarEphemeris.MEAN_SEMI_DIAMETER_DEG,
        )
        assertTrue(
            "Expected ~9.64° apparent threshold over 10° ridge, got $mountainSunThreshold",
            mountainSunThreshold in 9.55..9.75,
        )
    }

    private fun multiplyColMajorMat4(a: FloatArray, b: FloatArray, out: FloatArray) {
        for (col in 0 until 4) {
            val b0 = b[col * 4]
            val b1 = b[col * 4 + 1]
            val b2 = b[col * 4 + 2]
            val b3 = b[col * 4 + 3]
            out[col * 4] = a[0] * b0 + a[4] * b1 + a[8] * b2 + a[12] * b3
            out[col * 4 + 1] = a[1] * b0 + a[5] * b1 + a[9] * b2 + a[13] * b3
            out[col * 4 + 2] = a[2] * b0 + a[6] * b1 + a[10] * b2 + a[14] * b3
            out[col * 4 + 3] = a[3] * b0 + a[7] * b1 + a[11] * b2 + a[15] * b3
        }
    }
}

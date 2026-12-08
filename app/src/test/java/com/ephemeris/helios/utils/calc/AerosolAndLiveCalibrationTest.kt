package com.ephemeris.helios.utils.calc

import com.ephemeris.helios.data.WeatherCurrent
import com.ephemeris.helios.data.WeatherHourForecast
import com.ephemeris.helios.data.WeatherSnapshot
import com.ephemeris.helios.utils.datastore.IlluminanceMode
import com.ephemeris.helios.utils.datastore.IrradianceMode
import com.ephemeris.helios.utils.location.Coordinates
import com.ephemeris.helios.utils.location.estimateColumnAod550
import com.ephemeris.helios.utils.location.estimateRegionalAod550
import com.ephemeris.helios.utils.location.reverseEngineerOzoneAtElevation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

class AerosolAndLiveCalibrationTest {

    @Test
    fun aodClimatology_regionalSeasonalityAltitudeAndContinuity() {
        val june = LocalDate.of(2026, 6, 15)
        val jan = LocalDate.of(2026, 1, 15)

        // 1. Regional ordering: Indo-Gangetic Plain & Sahara > Europe > Southern Ocean
        val delhiJune = estimateRegionalAod550(28.6, 77.2, june)
        val saharaJune = estimateRegionalAod550(20.0, 5.0, june)
        val romeJune = estimateRegionalAod550(41.9, 12.5, june)
        val ushuaiaJune = estimateRegionalAod550(-54.8, -68.3, june)

        assertTrue("Expected Delhi June AOD in 0.45..0.85, got $delhiJune", delhiJune in 0.45..0.85)
        assertTrue("Expected Sahara June AOD in 0.40..0.80, got $saharaJune", saharaJune in 0.40..0.80)
        assertTrue("Expected Rome June AOD in 0.14..0.30, got $romeJune", romeJune in 0.14..0.30)
        assertTrue("Expected Southern Ocean AOD in 0.035..0.08, got $ushuaiaJune", ushuaiaJune in 0.035..0.08)
        assertTrue("Expected Delhi > Rome > Ushuaia", delhiJune > romeJune && romeJune > ushuaiaJune)

        // 2. Seasonal patterns: Sahara peaks in summer vs winter; Amazon peaks in Sep vs Mar
        val saharaJan = estimateRegionalAod550(20.0, 5.0, jan)
        assertTrue("Expected Sahara June ($saharaJune) > Jan ($saharaJan)", saharaJune > saharaJan + 0.10)

        val amazonSep = estimateRegionalAod550(-11.5, -58.0, LocalDate.of(2026, 9, 15))
        val amazonMar = estimateRegionalAod550(-11.5, -58.0, LocalDate.of(2026, 3, 15))
        assertTrue("Expected Amazon dry-season Sep ($amazonSep) > wet-season Mar ($amazonMar)", amazonSep > amazonMar + 0.10)

        // 3. Altitude decay: high-altitude column AOD drops sharply above boundary layer
        val himalayaSea = estimateColumnAod550(28.0, 86.9, june, altitudeMeters = 0.0)
        val himalaya4km = estimateColumnAod550(28.0, 86.9, june, altitudeMeters = 4000.0)
        assertTrue("Expected 4km column AOD ($himalaya4km) << sea level ($himalayaSea)", himalaya4km < himalayaSea * 0.40)

        // 4. Continuity across Prime Meridian, Date Line, New Year's Eve, and exact poles
        assertTrue(abs(estimateRegionalAod550(45.0, -0.01, june) - estimateRegionalAod550(45.0, 0.01, june)) < 0.002)
        assertTrue(abs(estimateRegionalAod550(45.0, -179.99, june) - estimateRegionalAod550(45.0, 179.99, june)) < 0.002)
        assertTrue(
            abs(
                estimateRegionalAod550(25.0, 77.0, LocalDate.of(2026, 12, 31)) -
                    estimateRegionalAod550(25.0, 77.0, LocalDate.of(2027, 1, 1)),
            ) < 0.005,
        )
        assertEquals(
            estimateRegionalAod550(90.0, 0.0, june),
            estimateRegionalAod550(90.0, 135.0, june),
            1e-9,
        )
        assertEquals(
            estimateRegionalAod550(-90.0, -75.0, june),
            estimateRegionalAod550(-90.0, 110.0, june),
            1e-9,
        )
    }

    @Test
    fun sunMetrics_aodModifiesDirectDiffuseUvSmoothlyAndPreservesBaselineIdentity() {
        // 1. Exact identity at DEFAULT_AOD_550 = 0.15
        val defaultMetrics = SunMetrics.calculateMetrics(sunElevationDeg = 60.0, observerAltitudeMeters = 0.0)
        val explicitBaseline = SunMetrics.calculateMetrics(
            sunElevationDeg = 60.0,
            observerAltitudeMeters = 0.0,
            aod550 = SunMetrics.DEFAULT_AOD_550,
        )
        assertEquals(defaultMetrics.irradiance, explicitBaseline.irradiance, 1e-6)
        assertEquals(defaultMetrics.globalIrradiance, explicitBaseline.globalIrradiance, 1e-6)
        assertEquals(defaultMetrics.diffuseIrradiance, explicitBaseline.diffuseIrradiance, 1e-6)
        assertEquals(defaultMetrics.uvIntensity, explicitBaseline.uvIntensity, 1e-6)

        // 2. Dusty/hazy sky (AOD 0.65) vs pristine marine sky (AOD 0.05)
        val hazy = SunMetrics.calculateMetrics(sunElevationDeg = 60.0, observerAltitudeMeters = 0.0, aod550 = 0.65)
        val pristine = SunMetrics.calculateMetrics(sunElevationDeg = 60.0, observerAltitudeMeters = 0.0, aod550 = 0.05)

        assertTrue("Hazy DNI (${hazy.irradiance}) must be < baseline (${defaultMetrics.irradiance})", hazy.irradiance < defaultMetrics.irradiance * 0.80)
        assertTrue("Pristine DNI (${pristine.irradiance}) must be > baseline (${defaultMetrics.irradiance})", pristine.irradiance > defaultMetrics.irradiance * 1.03)
        assertTrue("Hazy diffuse (${hazy.diffuseIrradiance}) must be > baseline (${defaultMetrics.diffuseIrradiance})", hazy.diffuseIrradiance > defaultMetrics.diffuseIrradiance * 1.30)
        assertTrue("Hazy GHI (${hazy.globalIrradiance}) must be < pristine GHI (${pristine.globalIrradiance})", hazy.globalIrradiance < pristine.globalIrradiance)
        assertTrue("Hazy UVI (${hazy.uvIntensity}) must be < baseline (${defaultMetrics.uvIntensity})", hazy.uvIntensity < defaultMetrics.uvIntensity * 0.90)
        assertTrue("Pristine UVI (${pristine.uvIntensity}) must be > baseline (${defaultMetrics.uvIntensity})", pristine.uvIntensity > defaultMetrics.uvIntensity * 1.02)

        // 3. UVA/UVB consistency with AOD
        val hazyUv = SunMetrics.calculateUvaUvb(60.0, 0.0, aod550 = 0.65)
        val pristineUv = SunMetrics.calculateUvaUvb(60.0, 0.0, aod550 = 0.05)
        assertTrue(hazyUv.uvaWm2 < pristineUv.uvaWm2)
        assertTrue(hazyUv.uvbWm2 < pristineUv.uvbWm2)
        assertEquals(hazy.uvIntensity, hazyUv.uvaUvi + hazyUv.uvbUvi, 0.02)

        // 4. Reverse-engineer ozone accurately with non-default AOD
        val trueOzone = 265.0
        val uviHazy = SunMetrics.calculateClearSkyUvi(55.0, 200.0, 1.0, trueOzone, aod550 = 0.55)
        val recovered = reverseEngineerOzoneAtElevation(
            observedClearSkyUvi = uviHazy,
            sunElevationDeg = 55.0,
            elevationMeters = 200.0,
            distanceAu = 1.0,
            aod550 = 0.55,
        )
        assertNotNull(recovered)
        assertEquals(trueOzone, recovered!!, 0.05)

        // 5. C1 smooth across 0° even at high AOD
        val eps = 0.01
        val uvi0 = SunMetrics.calculateClearSkyUvi(0.0, 0.0, 1.0, 300.0, aod550 = 0.60)
        val slopeL = (uvi0 - SunMetrics.calculateClearSkyUvi(-eps, 0.0, 1.0, 300.0, aod550 = 0.60)) / eps
        val slopeR = (SunMetrics.calculateClearSkyUvi(eps, 0.0, 1.0, 300.0, aod550 = 0.60) - uvi0) / eps
        assertEquals("UV slope kink at 0° with high AOD", slopeR, slopeL, slopeR * 0.03)
    }

    @Test
    fun liveHourlyCalibration_invertsHourlyOzoneAndTracksIntradayUvAndClouds() {
        val zone = ZoneId.of("Europe/Rome")
        val date = LocalDate.of(2026, 6, 21)
        val coords = Coordinates(latitude = 41.9, longitude = 12.5, altitude = 50.0)
        val aod = estimateRegionalAod550(coords.latitude, coords.longitude, date)
        val timeline = LocalDayTimeline(date, zone)
        val anchorOffset = timeline.startUtcAnchorOffsetHours

        // Construct a synthetic WeatherAPI day:
        // - Clear sky all morning (00:00..13:00), ramping to dense overcast (90% rain) in afternoon (15:00..23:00)
        // - True atmospheric ozone = 240 DU (much thinner than ~315 DU June climatology -> noticeably higher UV!)
        val trueOzone = 240.0
        val forecastHours = (0..24).map { h ->
            val zdt = date.atStartOfDay(zone).plusHours(h.toLong())
            val isAfternoonCloudy = h >= 15
            val cloudPct = when {
                h < 13 -> 0
                h == 13 -> 25
                h == 14 -> 60
                else -> 95
            }
            val condCode = if (isAfternoonCloudy) 1189 else 1000
            val precip = if (isAfternoonCloudy) 2.5 else 0.0
            val hourCond = AtmosphericConditions(
                cloudCoverPercent = cloudPct,
                cloudType = if (isAfternoonCloudy) CloudType.LOW_THICK else CloudType.MID_MODERATE,
                groundSurface = GroundSurface.DEFAULT,
            )
            val elapsed = timeline.wallClockHourToElapsedHour(h.toDouble())
            val pos = SolarEphemeris.getPositionAtHour(date, elapsed, coords.latitude, coords.longitude, anchorOffset)
            val trueUvi = SunMetrics.calculateMetrics(
                sunElevationDeg = pos.altitude,
                observerAltitudeMeters = coords.altitude,
                distanceAu = pos.distanceAu,
                ozoneDU = trueOzone,
                conditions = hourCond,
                aod550 = aod,
            ).uvIntensity

            WeatherHourForecast(
                timeEpochSec = zdt.toEpochSecond(),
                tempC = 28.0,
                tempF = 82.4,
                isDay = pos.altitude > 0.0,
                conditionText = if (isAfternoonCloudy) "Moderate rain" else "Sunny",
                conditionCode = condCode,
                windKph = 10.0,
                windMph = 6.2,
                humidityPercent = if (isAfternoonCloudy) 85 else 45,
                cloudCoverPercent = cloudPct,
                chanceOfRain = if (isAfternoonCloudy) 80 else 0,
                chanceOfSnow = 0,
                precipMm = precip,
                uv = trueUvi,
            )
        }

        val noonSlot = forecastHours[12]
        val snapshot = WeatherSnapshot(
            locationName = "Rome",
            tzId = "Europe/Rome",
            fetchedAtEpochMs = noonSlot.timeEpochSec * 1000L,
            latitude = coords.latitude,
            longitude = coords.longitude,
            current = WeatherCurrent(
                lastUpdatedEpochSec = noonSlot.timeEpochSec,
                tempC = 28.0,
                tempF = 82.4,
                isDay = true,
                conditionText = "Sunny",
                conditionCode = 1000,
                windKph = 10.0,
                windMph = 6.2,
                windDir = "SW",
                pressureMb = 1015.0,
                precipMm = 0.0,
                humidityPercent = 45,
                cloudCoverPercent = 0,
                visKm = 10.0,
                uv = noonSlot.uv,
                feelsLikeC = 29.0,
                feelsLikeF = 84.2,
            ),
            hourlyForecast = forecastHours,
        )

        val cal = LiveHourlyCalibration.fromSnapshot(
            snapshot = snapshot,
            date = date,
            zoneId = zone,
            coordinates = coords,
            groundSurface = GroundSurface.DEFAULT,
        )

        assertTrue("Expected ozone to be calibrated from daytime UV slots", cal.hasCalibratedOzone)
        assertTrue("Expected hourly cloud profile to be populated", cal.hasHourlyCloudProfile)
        assertTrue("Calibration must apply to its own date", cal.appliesTo(date, zone))
        assertFalse("Calibration must NOT apply to another date (TimeMachine)", cal.appliesTo(date.plusDays(1), zone))

        // Calibrated noon ozone should closely match synthetic 240 DU (well below ~315 DU climatology)
        assertEquals(trueOzone, cal.ozoneAt(12.0), 4.0)

        val noonTime = ZonedDateTime.of(2026, 6, 21, 12, 0, 0, 0, zone)
        val uncalibratedUv = YearlyChartEngine.computeDailyUvPair(
            currentTime = noonTime,
            coordinates = coords,
            band = YearlyChartEngine.UvBand.UVI,
            conditions = AtmosphericConditions.DEFAULT,
            liveCalibration = null,
        ).uviSeries
        val calibratedUv = YearlyChartEngine.computeDailyUvPair(
            currentTime = noonTime,
            coordinates = coords,
            band = YearlyChartEngine.UvBand.UVI,
            conditions = AtmosphericConditions.DEFAULT,
            liveCalibration = cal,
        ).uviSeries

        // At clear noon (12:00): calibrated UV matches synthetic thin-ozone UV (> uncalibrated climatology!)
        val calNoonUv = calibratedUv.yValues[144] // index 144 = 12.0h in 289-point series
        val rawNoonUv = uncalibratedUv.yValues[144]
        assertEquals(noonSlot.uv, calNoonUv.toDouble(), 0.25)
        assertTrue("Thin-ozone calibrated noon UV ($calNoonUv) should exceed climatological ($rawNoonUv)", calNoonUv > rawNoonUv + 1.5f)

        // At overcast 16:00 (index 192 = 16.0h): calibrated UV drops sharply due to hourly rain clouds
        val calAfternoonUv = calibratedUv.yValues[192]
        val rawAfternoonUv = uncalibratedUv.yValues[192]
        assertTrue("Overcast afternoon UV ($calAfternoonUv) must be << clear-sky ($rawAfternoonUv)", calAfternoonUv < rawAfternoonUv * 0.55f)

        // Irradiance & Illuminance also smoothly reflect clear morning vs overcast afternoon
        val calIrr = YearlyChartEngine.computeDailySunIrradiance(
            currentTime = noonTime,
            coordinates = coords,
            mode = IrradianceMode.GLOBAL,
            conditions = AtmosphericConditions.DEFAULT,
            liveCalibration = cal,
        )
        val calIllum = YearlyChartEngine.computeDailySunIlluminance(
            currentTime = noonTime,
            coordinates = coords,
            mode = IlluminanceMode.GLOBAL,
            conditions = AtmosphericConditions.DEFAULT,
            liveCalibration = cal,
        )
        // Symmetric around ~13:10 solar noon: 10:00 (idx 120) clear vs 16:20 (idx 196) overcast
        assertTrue(
            "Clear morning GHI (${calIrr.yValues[120]}) must strongly exceed overcast afternoon (${calIrr.yValues[196]})",
            calIrr.yValues[120] > calIrr.yValues[196] * 2.0f,
        )
        assertTrue(
            "Clear morning Illuminance (${calIllum.yValues[120]}) must strongly exceed overcast afternoon (${calIllum.yValues[196]})",
            calIllum.yValues[120] > calIllum.yValues[196] * 2.0f,
        )
    }

    @Test
    fun liveHourlyCalibration_heavyStormGuardrailPreventsBogusOzoneHole() {
        val zone = ZoneId.of("Europe/Rome")
        val date = LocalDate.of(2026, 6, 21)
        val coords = Coordinates(latitude = 41.9, longitude = 12.5, altitude = 50.0)

        // Heavy thunderstorm all day (cmf = 0.12 < 0.35 guardrail) with API reporting coarse UV = 3.0
        val stormHours = (0..24).map { h ->
            val zdt = date.atStartOfDay(zone).plusHours(h.toLong())
            WeatherHourForecast(
                timeEpochSec = zdt.toEpochSecond(),
                tempC = 20.0,
                tempF = 68.0,
                isDay = h in 6..20,
                conditionText = "Heavy thunderstorm",
                conditionCode = 1276,
                windKph = 35.0,
                windMph = 21.7,
                humidityPercent = 95,
                cloudCoverPercent = 100,
                chanceOfRain = 100,
                chanceOfSnow = 0,
                precipMm = 12.0,
                uv = if (h in 10..15) 3.0 else 0.0,
            )
        }
        val snapshot = WeatherSnapshot(
            locationName = "Rome",
            tzId = "Europe/Rome",
            fetchedAtEpochMs = stormHours[12].timeEpochSec * 1000L,
            latitude = coords.latitude,
            longitude = coords.longitude,
            current = WeatherCurrent(
                lastUpdatedEpochSec = stormHours[12].timeEpochSec,
                tempC = 20.0,
                tempF = 68.0,
                feelsLikeC = 20.0,
                feelsLikeF = 68.0,
                isDay = true,
                conditionText = "Heavy thunderstorm",
                conditionCode = 1276,
                windKph = 35.0,
                windMph = 21.7,
                windDir = "S",
                pressureMb = 1002.0,
                precipMm = 12.0,
                humidityPercent = 95,
                cloudCoverPercent = 100,
                visKm = 3.0,
                uv = 3.0,
            ),
            hourlyForecast = stormHours,
        )

        val cal = LiveHourlyCalibration.fromSnapshot(
            snapshot = snapshot,
            date = date,
            zoneId = zone,
            coordinates = coords,
            groundSurface = GroundSurface.DEFAULT,
        )

        assertFalse("Heavy storm (cmf < 0.35) should not blindly invert ozone", cal.hasCalibratedOzone)
        assertEquals(cal.baselineOzoneDU, cal.ozoneAt(12.0), 1e-6)
    }
}

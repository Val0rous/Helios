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

    @Test
    fun yearlyUvCurve_forliHasNoMidJulyAngularKink() {
        val forli = Coordinates(latitude = 44.2227, longitude = 12.0407, altitude = 34.0)
        val zone = ZoneId.of("Europe/Rome")
        val now = LocalDate.of(2026, 7, 15).atTime(12, 0).atZone(zone)

        val yearly = YearlyChartEngine.computeYearlyUvMaxPair(
            currentTime = now,
            coordinates = forli,
            band = YearlyChartEngine.UvBand.UVI,
            conditions = AtmosphericConditions.DEFAULT,
        ).uviSeries

        // Check discrete 2nd difference |y[d+1] - 2*y[d] + y[d-1]| across the entire year:
        // Previously piecewise-linear monthly ozone caused a sharp slope jump right around July 15.
        var maxSecondDiff = 0.0
        var maxSecondDiffDay = -1
        for (d in 1 until yearly.yValues.size - 1) {
            val d2 = abs(
                yearly.yValues[d + 1].toDouble() -
                    2.0 * yearly.yValues[d].toDouble() +
                    yearly.yValues[d - 1].toDouble(),
            )
            if (d2 > maxSecondDiff) {
                maxSecondDiff = d2
                maxSecondDiffDay = d
            }
        }
        assertTrue(
            "Yearly UV curve at Forli should be C1-smooth everywhere (max 2nd diff=$maxSecondDiff at dayIdx=$maxSecondDiffDay)",
            maxSecondDiff < 0.015,
        )
    }

    @Test
    fun humidityPrecipitableWater_attenuatesBroadbandIrradianceOnly() {
        // 1. Prata (1996) PWV sanity: cold dry winter < standard (~1.5 cm) < hot humid summer
        val pwvDry = LiveHourlyCalibration.estimatePrecipitableWaterCm(tempC = 2.0, humidityPercent = 35)
        val pwvStd = LiveHourlyCalibration.estimatePrecipitableWaterCm(tempC = 15.0, humidityPercent = 55)
        val pwvHumid = LiveHourlyCalibration.estimatePrecipitableWaterCm(tempC = 32.0, humidityPercent = 80)
        assertTrue("Dry winter PWV should be < 0.6 cm (got $pwvDry)", pwvDry < 0.6)
        assertEquals(SunMetrics.BASELINE_PWV_CM, pwvStd, 0.15)
        assertTrue("Hot humid summer PWV should be > 4.5 cm (got $pwvHumid)", pwvHumid > 4.5)

        // 2. Baseline identity at 1.5 cm
        assertEquals(1.0, SunMetrics.waterVaporBroadbandRatio(SunMetrics.BASELINE_PWV_CM, 1.5), 1e-12)

        // 3. Dry air vs. humid air live snapshots with identical 0% clouds & 0 UV:
        //    broadband W/m² should be higher in dry air than humid air (~5–9% spread),
        //    while visible illuminance (lux) and UV remain invariant to water vapor.
        val coords = Coordinates(latitude = 44.2227, longitude = 12.0407, altitude = 34.0)
        val zone = ZoneId.of("Europe/Rome")
        val date = LocalDate.of(2026, 7, 15)

        fun buildClearSnapshot(tempC: Double, humidity: Int): LiveHourlyCalibration {
            val hours = (0..23).map { h ->
                val zdt = date.atTime(h, 0).atZone(zone)
                WeatherHourForecast(
                    timeEpochSec = zdt.toEpochSecond(),
                    tempC = tempC,
                    tempF = tempC * 9.0 / 5.0 + 32.0,
                    isDay = h in 6..20,
                    conditionText = "Sunny",
                    conditionCode = 1000,
                    windKph = 5.0,
                    windMph = 3.1,
                    humidityPercent = humidity,
                    cloudCoverPercent = 0,
                    chanceOfRain = 0,
                    chanceOfSnow = 0,
                    precipMm = 0.0,
                    uv = 0.0,
                )
            }
            val snap = WeatherSnapshot(
                locationName = "Forli",
                tzId = "Europe/Rome",
                fetchedAtEpochMs = hours[12].timeEpochSec * 1000L,
                latitude = coords.latitude,
                longitude = coords.longitude,
                current = WeatherCurrent(
                    lastUpdatedEpochSec = hours[12].timeEpochSec,
                    tempC = tempC,
                    tempF = tempC * 9.0 / 5.0 + 32.0,
                    feelsLikeC = tempC,
                    feelsLikeF = tempC * 9.0 / 5.0 + 32.0,
                    isDay = true,
                    conditionText = "Sunny",
                    conditionCode = 1000,
                    windKph = 5.0,
                    windMph = 3.1,
                    windDir = "E",
                    pressureMb = 1015.0,
                    precipMm = 0.0,
                    humidityPercent = humidity,
                    cloudCoverPercent = 0,
                    visKm = 15.0,
                    uv = 0.0,
                ),
                hourlyForecast = hours,
            )
            return LiveHourlyCalibration.fromSnapshot(
                snapshot = snap,
                date = date,
                zoneId = zone,
                coordinates = coords,
                groundSurface = GroundSurface.DEFAULT,
            )
        }

        val dryCal = buildClearSnapshot(tempC = 2.0, humidity = 30)
        val humidCal = buildClearSnapshot(tempC = 32.0, humidity = 85)

        val dryMetrics = SunMetrics.calculateMetrics(
            sunElevationDeg = 55.0,
            observerAltitudeMeters = coords.altitude,
            distanceAu = 1.0,
            solarSpeed = 0.25,
            liveCalibration = dryCal,
            wallClockHour = 12.0,
        )
        val humidMetrics = SunMetrics.calculateMetrics(
            sunElevationDeg = 55.0,
            observerAltitudeMeters = coords.altitude,
            distanceAu = 1.0,
            solarSpeed = 0.25,
            liveCalibration = humidCal,
            wallClockHour = 12.0,
        )

        assertTrue(
            "Dry air DNI (${dryMetrics.irradiance}) should exceed humid air DNI (${humidMetrics.irradiance})",
            dryMetrics.irradiance > humidMetrics.irradiance * 1.04,
        )
        assertTrue(
            "Dry air GHI (${dryMetrics.globalIrradiance}) should exceed humid air GHI (${humidMetrics.globalIrradiance})",
            dryMetrics.globalIrradiance > humidMetrics.globalIrradiance * 1.04,
        )
        assertEquals(
            "Visible illuminance (lux) should remain invariant to NIR water vapor absorption",
            dryMetrics.globalIlluminance,
            humidMetrics.globalIlluminance,
            1e-3,
        )
        assertEquals(
            "UV Index should remain invariant to NIR water vapor absorption",
            dryMetrics.uvIntensity,
            humidMetrics.uvIntensity,
            1e-4,
        )
    }

    @Test
    fun manualHumidityTempAndOzoneOverrides_applyPhysicallyInEstimatedMode() {
        val baseline = SunMetrics.calculateMetrics(
            sunElevationDeg = 55.0,
            observerAltitudeMeters = 34.0,
            distanceAu = 1.0,
            ozoneDU = 300.0,
            conditions = AtmosphericConditions.DEFAULT,
        )
        val lowOzone = SunMetrics.calculateMetrics(
            sunElevationDeg = 55.0,
            observerAltitudeMeters = 34.0,
            distanceAu = 1.0,
            ozoneDU = 300.0,
            conditions = AtmosphericConditions(manualOzoneDu = 200.0),
        )
        val highOzone = SunMetrics.calculateMetrics(
            sunElevationDeg = 55.0,
            observerAltitudeMeters = 34.0,
            distanceAu = 1.0,
            ozoneDU = 300.0,
            conditions = AtmosphericConditions(manualOzoneDu = 420.0),
        )

        assertTrue(
            "Lower manual ozone (200 DU -> ${lowOzone.uvIntensity}) should raise UVI above 300 DU (${baseline.uvIntensity})",
            lowOzone.uvIntensity > baseline.uvIntensity * 1.45,
        )
        assertTrue(
            "Higher manual ozone (420 DU -> ${highOzone.uvIntensity}) should lower UVI below 300 DU (${baseline.uvIntensity})",
            highOzone.uvIntensity < baseline.uvIntensity * 0.72,
        )
        // UVA/UVB breakdown also respects manual ozone override
        val uvbBase = SunMetrics.calculateUvaUvb(
            sunElevationDeg = 55.0,
            observerAltitudeMeters = 34.0,
            ozoneDU = 300.0,
            conditions = AtmosphericConditions.DEFAULT,
        )
        val uvbLowO3 = SunMetrics.calculateUvaUvb(
            sunElevationDeg = 55.0,
            observerAltitudeMeters = 34.0,
            ozoneDU = 300.0,
            conditions = AtmosphericConditions(manualOzoneDu = 200.0),
        )
        assertTrue("Manual low ozone should increase UVB (${uvbLowO3.uvbUvi} vs ${uvbBase.uvbUvi})", uvbLowO3.uvbUvi > uvbBase.uvbUvi * 1.4)

        // Manual RH + temperature attenuates broadband W/m² without changing visible lux or UV
        val dryManual = SunMetrics.calculateMetrics(
            sunElevationDeg = 55.0,
            observerAltitudeMeters = 34.0,
            distanceAu = 1.0,
            ozoneDU = 300.0,
            conditions = AtmosphericConditions(manualHumidityPercent = 25, manualTemperatureC = 2.0),
        )
        val humidManual = SunMetrics.calculateMetrics(
            sunElevationDeg = 55.0,
            observerAltitudeMeters = 34.0,
            distanceAu = 1.0,
            ozoneDU = 300.0,
            conditions = AtmosphericConditions(manualHumidityPercent = 85, manualTemperatureC = 34.0),
        )
        assertTrue(
            "Dry manual DNI (${dryManual.irradiance}) should exceed humid manual DNI (${humidManual.irradiance})",
            dryManual.irradiance > humidManual.irradiance * 1.04,
        )
        assertEquals(dryManual.globalIlluminance, humidManual.globalIlluminance, 1e-3)
        assertEquals(dryManual.uvIntensity, humidManual.uvIntensity, 1e-4)
        assertFalse(AtmosphericConditions(manualOzoneDu = 250.0).isDefault)
        assertFalse(AtmosphericConditions(manualHumidityPercent = 70).isDefault)
    }

    @Test
    fun liveCalibration_appliesAcrossAllHoursOfTodayAndNotOtherDates() {
        val coords = Coordinates(latitude = 44.2227, longitude = 12.0407, altitude = 34.0)
        val zone = ZoneId.of("Europe/Rome")
        val today = LocalDate.of(2026, 7, 15)

        val hours = (0..23).map { h ->
            val zdt = today.atTime(h, 0).atZone(zone)
            val isAfternoon = h >= 13
            WeatherHourForecast(
                timeEpochSec = zdt.toEpochSecond(),
                tempC = if (isAfternoon) 30.0 else 18.0,
                tempF = if (isAfternoon) 86.0 else 64.4,
                isDay = h in 6..20,
                conditionText = if (isAfternoon) "Overcast" else "Sunny",
                conditionCode = if (isAfternoon) 1009 else 1000,
                windKph = 8.0,
                windMph = 5.0,
                humidityPercent = if (isAfternoon) 75 else 45,
                cloudCoverPercent = if (isAfternoon) 90 else 10,
                chanceOfRain = 0,
                chanceOfSnow = 0,
                precipMm = 0.0,
                uv = if (h in 8..18) 5.0 else 0.0,
            )
        }
        val snap = WeatherSnapshot(
            locationName = "Forli",
            tzId = "Europe/Rome",
            fetchedAtEpochMs = hours[12].timeEpochSec * 1000L,
            latitude = coords.latitude,
            longitude = coords.longitude,
            current = WeatherCurrent(
                lastUpdatedEpochSec = hours[12].timeEpochSec,
                tempC = 24.0,
                tempF = 75.2,
                feelsLikeC = 24.0,
                feelsLikeF = 75.2,
                isDay = true,
                conditionText = "Sunny",
                conditionCode = 1000,
                windKph = 8.0,
                windMph = 5.0,
                windDir = "E",
                pressureMb = 1015.0,
                precipMm = 0.0,
                humidityPercent = 50,
                cloudCoverPercent = 10,
                visKm = 15.0,
                uv = 7.0,
            ),
            hourlyForecast = hours,
        )
        val cal = LiveHourlyCalibration.fromSnapshot(
            snapshot = snap,
            date = today,
            zoneId = zone,
            coordinates = coords,
            groundSurface = GroundSurface.DEFAULT,
        )

        assertTrue(cal.appliesTo(today, zone))
        assertFalse(cal.appliesTo(today.minusDays(1), zone))
        assertFalse(cal.appliesTo(today.plusDays(1), zone))

        // Morning past hour vs afternoon future hour both reflect live hourly data
        assertEquals(18.0, cal.tempCAt(9.0), 0.1)
        assertEquals(45, cal.humidityPercentAt(9.0))
        assertEquals(10, cal.conditionsAt(9.0).clampedCloudCover)

        assertEquals(30.0, cal.tempCAt(16.0), 0.1)
        assertEquals(75, cal.humidityPercentAt(16.0))
        assertEquals(90, cal.conditionsAt(16.0).clampedCloudCover)

        val slot9 = snap.nearestHourSlot(today.atTime(9, 15).atZone(zone).toEpochSecond())
        val slot16 = snap.nearestHourSlot(today.atTime(16, 10).atZone(zone).toEpochSecond())
        assertEquals("Sunny", slot9?.conditionText)
        assertEquals("Overcast", slot16?.conditionText)
    }
}

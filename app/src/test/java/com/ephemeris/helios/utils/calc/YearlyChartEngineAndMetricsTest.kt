package com.ephemeris.helios.utils.calc

import com.ephemeris.helios.ui.composables.charts.computeTrajectoryAltitudeIntervals
import com.ephemeris.helios.utils.datastore.IrradianceMode
import com.ephemeris.helios.utils.datastore.MeasurementUnitSystem
import com.ephemeris.helios.utils.datastore.ResolvedUnits
import com.ephemeris.helios.utils.datastore.TimeFormatPreference
import com.ephemeris.helios.utils.formatAxisHourTick
import com.ephemeris.helios.utils.formatClockTime
import com.ephemeris.helios.utils.formatDecimalHours
import com.ephemeris.helios.utils.location.Coordinates
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin

class YearlyChartEngineAndMetricsTest {

    private val rome = Coordinates(latitude = 41.9028, longitude = 12.4964, altitude = 20.0)
    private val romeZone = ZoneId.of("Europe/Rome")
    private val equinoxNoon = ZonedDateTime.of(2026, 3, 20, 12, 30, 0, 0, romeZone)

    @Test
    fun uvaUvb_highSun_hasRealisticRatioAndMagnitude() {
        val zenith = SunMetrics.calculateUvaUvb(
            sunElevationDeg = 75.0,
            observerAltitudeMeters = 0.0,
            ozoneDU = 300.0,
        )
        // At 75° elevation clear-sky: UVA ~40-70 W/m², UVB ~1.5-4.5 W/m², UVA >> UVB
        assertTrue("Expected UVA in 30..75 W/m², got ${zenith.uvaWm2}", zenith.uvaWm2 in 30.0..75.0)
        assertTrue("Expected UVB in 1.0..6.0 W/m², got ${zenith.uvbWm2}", zenith.uvbWm2 in 1.0..6.0)
        assertTrue("UVA should greatly exceed UVB", zenith.uvaWm2 > zenith.uvbWm2 * 10.0)

        // Ozone reduction should affect UVB far more strongly than UVA
        val lowOzone = SunMetrics.calculateUvaUvb(sunElevationDeg = 60.0, observerAltitudeMeters = 0.0, ozoneDU = 200.0)
        val highOzone = SunMetrics.calculateUvaUvb(sunElevationDeg = 60.0, observerAltitudeMeters = 0.0, ozoneDU = 400.0)
        val uvbRatio = lowOzone.uvbWm2 / highOzone.uvbWm2
        val uvaRatio = lowOzone.uvaWm2 / highOzone.uvaWm2
        assertTrue("UVB should be strongly ozone sensitive ($uvbRatio vs $uvaRatio)", uvbRatio > uvaRatio * 1.5)

        // Nighttime below nautical twilight (-12°) must be strictly 0
        val night = SunMetrics.calculateUvaUvb(sunElevationDeg = -15.0, observerAltitudeMeters = 0.0)
        assertEquals(0.0, night.uvaWm2, 1e-9)
        assertEquals(0.0, night.uvbWm2, 1e-9)
    }

    @Test
    fun solarPanelPoa_tiltedSouthBeatsFlatInWinterAndIsZeroAtNight() {
        val winterLowSunPoaFlat = SunMetrics.calculateSolarPanelPoa(
            dni = 700.0,
            ghi = 320.0,
            dhi = 80.0,
            sunAltDeg = 22.0,
            sunAzDeg = 180.0,
            panelTiltDeg = 0.0,
            panelAzimuthDeg = 180.0,
        )
        val winterLowSunPoaTilted = SunMetrics.calculateSolarPanelPoa(
            dni = 700.0,
            ghi = 320.0,
            dhi = 80.0,
            sunAltDeg = 22.0,
            sunAzDeg = 180.0,
            panelTiltDeg = 55.0,
            panelAzimuthDeg = 180.0,
        )
        assertTrue(
            "South-facing tilted panel ($winterLowSunPoaTilted) should beat flat panel ($winterLowSunPoaFlat) in winter",
            winterLowSunPoaTilted > winterLowSunPoaFlat * 1.5,
        )

        val nightPoa = SunMetrics.calculateSolarPanelPoa(
            dni = 0.0,
            ghi = 0.0,
            dhi = 0.0,
            sunAltDeg = -10.0,
            sunAzDeg = 350.0,
            panelTiltDeg = 35.0,
            panelAzimuthDeg = 180.0,
        )
        assertEquals(0.0, nightPoa, 1e-9)
    }

    @Test
    fun solarPanelYield_computesPositiveDailyAndAnnualEnergyInBothModes() {
        val panelConfig = SolarPanelConfig(
            tiltDeg = 35f,
            azimuthDeg = 180f,
            panelPowerW = 400f,
            panelCount = 8,
            useAreaMode = false,
            efficiencyPercent = 85f,
        )
        val panelResult = YearlyChartEngine.computeSolarPanelYield(
            currentTime = equinoxNoon,
            coordinates = rome,
            config = panelConfig,
            conditions = AtmosphericConditions.DEFAULT,
        )
        assertTrue("Live output should be positive at noon: ${panelResult.liveOutputW}", panelResult.liveOutputW > 1000.0)
        assertTrue("Daily kWh should be realistic (5..30): ${panelResult.todayYieldKwh}", panelResult.todayYieldKwh in 5.0..30.0)
        assertTrue("Annual kWh should be realistic (3000..9000): ${panelResult.estimatedAnnualKwh}", panelResult.estimatedAnnualKwh in 3000.0..9000.0)

        val areaConfig = panelConfig.copy(useAreaMode = true, totalAreaM2 = 16f, efficiencyPercent = 20f)
        val areaResult = YearlyChartEngine.computeSolarPanelYield(
            currentTime = equinoxNoon,
            coordinates = rome,
            config = areaConfig,
            conditions = AtmosphericConditions.DEFAULT,
        )
        assertTrue("Area mode daily yield should be positive: ${areaResult.todayYieldKwh}", areaResult.todayYieldKwh > 5.0)
        assertTrue("Area mode annual yield should be positive: ${areaResult.estimatedAnnualKwh}", areaResult.estimatedAnnualKwh > 2000.0)
    }

    @Test
    fun yearlySunRiseSet_dayLengthStacksTo24HoursAndSummerExceedsWinter() {
        val data = YearlyChartEngine.computeYearlySunRiseSet(equinoxNoon, rome)
        assertEquals(365, data.dayCount)
        for (i in 0 until data.dayCount) {
            val total = data.daylightHours[i] + data.civilHours[i] + data.nauticalHours[i] +
                data.astroHours[i] + data.nightHours[i]
            assertEquals("Day $i duration bands must sum to 24h", 24f, total, 0.01f)
        }
        val junSolsticeDay = 171 // ~June 21
        val decSolsticeDay = 354 // ~Dec 21
        assertTrue(
            "Summer daylight (${data.daylightHours[junSolsticeDay]}h) should exceed winter (${data.daylightHours[decSolsticeDay]}h)",
            data.daylightHours[junSolsticeDay] > data.daylightHours[decSolsticeDay] + 4.5f,
        )
        // Continuous analytical durations: smooth day-to-day steps (< 0.1h/day at mid-latitude) and not 15-min quantized
        var maxDailyStep = 0f
        var nonQuarterHourCount = 0
        for (i in 0 until data.dayCount - 1) {
            val step = abs(data.daylightHours[i + 1] - data.daylightHours[i])
            if (step > maxDailyStep) maxDailyStep = step
            val modQuarter = abs((data.daylightHours[i] * 4f) - kotlin.math.round(data.daylightHours[i] * 4f))
            if (modQuarter > 0.05f) nonQuarterHourCount++
        }
        assertTrue("Daily daylight change at 42°N should be smooth (< 0.1h/day), was $maxDailyStep", maxDailyStep < 0.1f)
        assertTrue("Analytical daylight durations should be continuous (not 15m quantized)", nonQuarterHourCount > 200)
    }

    @Test
    fun yearlyMoonRiseSet_computesContinuousUptimeAndFullAltitudeGrid() {
        val data = YearlyChartEngine.computeYearlyMoonRiseSet(equinoxNoon, rome)
        assertEquals(365, data.dayCount)
        assertEquals(data.dayCount * data.altitudeRows, data.altitudeGrid.size)
        assertTrue("Altitude grid should have >= 97 vertical samples", data.altitudeRows >= 97)
        assertTrue("All moon uptimes should stay within [0..24]", data.uptimeHours.all { it in 0f..24f })

        // Verify continuous sub-interval uptime (not quantized to 0.5h steps)
        val nonHalfHourCount = data.uptimeHours.count { h ->
            abs((h * 2f) - kotlin.math.round(h * 2f)) > 0.05f
        }
        assertTrue("Moon uptime should be continuous (not 30m quantized), got $nonHalfHourCount non-0.5h days", nonHalfHourCount > 200)
    }

    @Test
    fun yearlyEquationOfTime_hasFourZeroCrossingsAndExpectedExtrema() {
        val eot = YearlyChartEngine.computeYearlyEquationOfTime(equinoxNoon)
        assertEquals(365, eot.dayCount)
        assertEquals("EoT should cross zero exactly 4 times a year", 4, eot.zeroCrossingDays.size)
        assertTrue("Max fast EoT should be ~+16.4m, got ${eot.maxFastMinutes}", eot.maxFastMinutes in 15.5f..17.0f)
        assertTrue("Max slow EoT should be ~-14.3m, got ${eot.maxSlowMinutes}", eot.maxSlowMinutes in -15.0f..-13.5f)
    }

    @Test
    fun orbitSnapshot_earthAndMoonDistancesAndApsidesAreValid() {
        val earthOrbit = YearlyChartEngine.computeOrbitSnapshot(equinoxNoon, isLunar = false)
        assertTrue("Perihelion < Aphelion", earthOrbit.minDistanceKm < earthOrbit.maxDistanceKm)
        assertTrue("Earth perihelion in Jan", earthOrbit.nearDateLabel.startsWith("Jan"))
        assertTrue("Earth aphelion in Jul", earthOrbit.farDateLabel.startsWith("Jul"))
        assertTrue("Current Earth distance within bounds", earthOrbit.currentDistanceKm in (earthOrbit.minDistanceKm - 50_000.0)..(earthOrbit.maxDistanceKm + 50_000.0))

        val moonOrbit = YearlyChartEngine.computeOrbitSnapshot(equinoxNoon, isLunar = true)
        assertTrue("Perigee < Apogee", moonOrbit.minDistanceKm < moonOrbit.maxDistanceKm)
        assertTrue("Moon perigee realistic", moonOrbit.minDistanceKm in 350_000.0..375_000.0)
        assertTrue("Moon apogee realistic", moonOrbit.maxDistanceKm in 400_000.0..410_000.0)
    }

    @Test
    fun dailyVelocity_has24HourlyBarsAndCorrectSignSymmetry() {
        val vel = YearlyChartEngine.computeDailyVelocity(equinoxNoon, rome, isLunar = false)
        assertEquals(24, vel.hourlyDeltaBars.size)
        // Morning (8..9h) rising positively; afternoon (16..17h) setting negatively
        assertTrue("Morning hourly delta should be positive", vel.hourlyDeltaBars[8] > 5f)
        assertTrue("Afternoon hourly delta should be negative", vel.hourlyDeltaBars[16] < -5f)
        // Near solar noon, 2nd derivative (acceleration) is strongly negative (concave down)
        val noonIdx = vel.hours.size / 2
        assertTrue("Acceleration near solar noon should be negative", vel.accelDegPerMin2[noonIdx] < 0f)
    }

    @Test
    fun lunarIllumination_allTimeframesValidAndMonthlyDetectsMajorPhases() {
        for (tf in IlluminationTimeframe.entries) {
            val data = YearlyChartEngine.computeLunarIllumination(equinoxNoon, tf)
            assertTrue("Series $tf should have points", data.series.yValues.isNotEmpty())
            assertTrue("All illumination values in [0..100]", data.series.yValues.all { it in 0f..100.1f })
            if (tf == IlluminationTimeframe.MONTHLY) {
                assertTrue("Monthly view should detect at least 3 major phase markers", data.markers.size >= 3)
            }
        }
    }

    @Test
    fun periodSunElevationAndTrajectory_summerHigherThanWinter() {
        val yearlyElev = YearlyChartEngine.computePeriodSunElevation(equinoxNoon, rome, ChartTimeframe.YEARLY)
        assertEquals(365, yearlyElev.yValues.size)
        val maxAlt = yearlyElev.yValues.maxOrNull() ?: 0f
        val minAlt = yearlyElev.yValues.minOrNull() ?: 0f
        // Rome (41.9°N): max noon alt ~71.5°, min noon alt ~24.6°
        assertTrue("Max noon alt ~71.5°, got $maxAlt", maxAlt in 70f..73f)
        assertTrue("Min noon alt ~24.6°, got $minAlt", minAlt in 23f..26f)

        val yearlyTraj = YearlyChartEngine.computePeriodSunTrajectory(equinoxNoon, rome, ChartTimeframe.YEARLY)
        val highPeak = yearlyTraj.highExtreme.altitudes.maxOrNull() ?: 0f
        val lowPeak = yearlyTraj.lowExtreme.altitudes.maxOrNull() ?: 0f
        assertTrue("Solstice corridor span should be ~46.9°, got ${highPeak - lowPeak}", abs((highPeak - lowPeak) - 46.9f) < 2f)

        val yearlyIrrEnergy = YearlyChartEngine.computeYearlySunIrradiance(
            currentTime = equinoxNoon,
            coordinates = rome,
            mode = IrradianceMode.GLOBAL,
            stat = YearlyChartEngine.IrradianceYearlyStat.DAILY_ENERGY,
            conditions = AtmosphericConditions.DEFAULT,
        )
        assertTrue("Summer clear-sky daily GHI energy should exceed winter", yearlyIrrEnergy.yValues[171] > yearlyIrrEnergy.yValues[354] * 2.5f)
    }

    @Test
    fun uvaUvb_erythemalUviPartitionAndMwPerM2UnitToggleAreConsistent() {
        val sample = SunMetrics.calculateUvaUvb(
            sunElevationDeg = 60.0,
            observerAltitudeMeters = 0.0,
            ozoneDU = 300.0,
        )
        val totalUvi = SunMetrics.calculateClearSkyUvi(
            sunElevationDeg = 60.0,
            observerAltitudeMeters = 0.0,
            ozoneDU = 300.0,
        )
        assertEquals(sample.uvaWm2 * 1000.0, sample.uvaMwPerM2, 1e-6)
        assertEquals(sample.uvbWm2 * 1000.0, sample.uvbMwPerM2, 1e-6)
        assertTrue("Total UVI should be positive", totalUvi > 3.0)
        assertTrue("UVB should dominate erythemal UVI over UVA", sample.uvbUvi > sample.uvaUvi)
        assertEquals("UVA + UVB erythemal UVI should sum to totalUvi", totalUvi, sample.uvaUvi + sample.uvbUvi, 1e-4)

        val dailyUvi = YearlyChartEngine.computeDailyUv(
            currentTime = equinoxNoon,
            coordinates = rome,
            band = YearlyChartEngine.UvBand.UVI,
            conditions = AtmosphericConditions.DEFAULT,
            displayUnit = YearlyChartEngine.UvDisplayUnit.UVI,
        )
        val dailyMw = YearlyChartEngine.computeDailyUv(
            currentTime = equinoxNoon,
            coordinates = rome,
            band = YearlyChartEngine.UvBand.UVI,
            conditions = AtmosphericConditions.DEFAULT,
            displayUnit = YearlyChartEngine.UvDisplayUnit.MW_M2,
        )
        assertEquals("UVI", dailyUvi.unit)
        assertEquals("mW/m²", dailyMw.unit)
        // WHO definition: 1 UVI = 25 mW/m² erythemal irradiance
        val peakUvi = dailyUvi.yValues.maxOrNull() ?: 0f
        val peakMw = dailyMw.yValues.maxOrNull() ?: 0f
        assertEquals(peakUvi * 25f, peakMw, 0.5f)
    }

    @Test
    fun distanceMilesUnit_scalesKilometersByExactFactor() {
        val sunKm = YearlyChartEngine.computeYearlyDistance(
            currentTime = equinoxNoon,
            isLunar = false,
            unit = YearlyChartEngine.DistanceDetailUnit.KM,
        )
        val sunMi = YearlyChartEngine.computeYearlyDistance(
            currentTime = equinoxNoon,
            isLunar = false,
            unit = YearlyChartEngine.DistanceDetailUnit.MI,
        )
        assertEquals("km", sunKm.unit)
        assertEquals("mi", sunMi.unit)
        assertEquals(sunKm.yValues.size, sunMi.yValues.size)
        val expectedMi = sunKm.yValues[0] * ResolvedUnits.KM_TO_MILES.toFloat()
        assertEquals(expectedMi, sunMi.yValues[0], expectedMi * 1e-4f)
    }

    @Test
    fun lunarDeclination_topocentricDiffersFromGeocentricByParallax() {
        val geo = YearlyChartEngine.computeYearlyDeclination(
            currentTime = equinoxNoon,
            isLunar = true,
            coordinates = rome,
            moonMode = YearlyChartEngine.MoonDeclinationMode.GEOCENTRIC,
        )
        val topo = YearlyChartEngine.computeYearlyDeclination(
            currentTime = equinoxNoon,
            isLunar = true,
            coordinates = rome,
            moonMode = YearlyChartEngine.MoonDeclinationMode.TOPOCENTRIC,
        )
        assertEquals(geo.yValues.size, topo.yValues.size)
        val diffs = geo.yValues.indices.map { i -> abs(geo.yValues[i] - topo.yValues[i]) }
        val maxDiff = diffs.maxOrNull() ?: 0f
        // For Rome (41.9°N), lunar horizontal parallax (~0.95°) shifts topocentric declination southward by ~0.3°..0.95°
        assertTrue("Expected measurable lunar parallax difference (0.2°..1.2°), got $maxDiff°", maxDiff in 0.2f..1.2f)
    }

    @Test
    fun measurementUnitSystem_resolvesRegionalUnitsAndRoundTripsConversions() {
        assertEquals(ResolvedUnits.US, MeasurementUnitSystem.SYSTEM.resolve(Locale.US))
        assertEquals(ResolvedUnits.UK, MeasurementUnitSystem.SYSTEM.resolve(Locale.UK))
        assertEquals(ResolvedUnits.CANADA, MeasurementUnitSystem.SYSTEM.resolve(Locale.CANADA))
        assertEquals(ResolvedUnits.METRIC, MeasurementUnitSystem.SYSTEM.resolve(Locale.ITALY))

        assertTrue(ResolvedUnits.US.useMiles)
        assertTrue(ResolvedUnits.US.useFeet)
        assertTrue(ResolvedUnits.US.useFootCandles)
        assertTrue(ResolvedUnits.US.useSquareFeet)

        assertTrue(ResolvedUnits.UK.useMiles)
        assertTrue(ResolvedUnits.UK.useFeet)
        assertFalse(ResolvedUnits.UK.useFootCandles)
        assertFalse(ResolvedUnits.UK.useSquareFeet)

        assertFalse(ResolvedUnits.CANADA.useMiles)
        assertTrue(ResolvedUnits.CANADA.useFeet)

        val altM = 1000.0
        assertEquals(altM, ResolvedUnits.US.altitudeToMeters(ResolvedUnits.US.metersToAltitude(altM)), 1e-6)
        val areaM2 = 25.0
        assertEquals(areaM2, ResolvedUnits.US.areaToM2(ResolvedUnits.US.m2ToArea(areaM2)), 1e-6)

        val mixedCustom = ResolvedUnits(
            useMiles = false,
            useFeet = false,
            useFootCandles = true,
            useSquareFeet = false,
        )
        val resolvedCustom = MeasurementUnitSystem.CUSTOM.resolve(Locale.US, customUnits = mixedCustom)
        assertEquals(mixedCustom, resolvedCustom)
        assertEquals("km", resolvedCustom.distanceShortLabel)
        assertEquals("m", resolvedCustom.altitudeShortLabel)
        assertEquals("fc", resolvedCustom.illuminanceShortLabel)
        assertEquals("mfc", resolvedCustom.lunarIlluminanceShortLabel)
        assertEquals("m²", resolvedCustom.areaShortLabel)
    }

    @Test
    fun timeFormatPreference_resolvesAndFormats12hAnd24h() {
        assertTrue(TimeFormatPreference.SYSTEM.is24Hour(systemIs24Hour = true))
        assertFalse(TimeFormatPreference.SYSTEM.is24Hour(systemIs24Hour = false))
        assertFalse(TimeFormatPreference.H12.is24Hour(systemIs24Hour = true))
        assertTrue(TimeFormatPreference.H24.is24Hour(systemIs24Hour = false))
        assertEquals(TimeFormatPreference.SYSTEM, TimeFormatPreference.fromName(null))
        assertEquals(TimeFormatPreference.H12, TimeFormatPreference.fromName("H12"))
        assertEquals(TimeFormatPreference.H24, TimeFormatPreference.fromName("H24"))

        assertEquals("00", formatAxisHourTick(0, is24Hour = true))
        assertEquals("18", formatAxisHourTick(18, is24Hour = true))
        assertEquals("24", formatAxisHourTick(24, is24Hour = true))
        assertEquals("12a", formatAxisHourTick(0, is24Hour = false))
        assertEquals("6a", formatAxisHourTick(6, is24Hour = false))
        assertEquals("12p", formatAxisHourTick(12, is24Hour = false))
        assertEquals("6p", formatAxisHourTick(18, is24Hour = false))
        assertEquals("12a", formatAxisHourTick(24, is24Hour = false))

        assertEquals("14:05", formatClockTime(LocalTime.of(14, 5), is24Hour = true, locale = Locale.US))
        assertEquals("2:05 PM", formatClockTime(LocalTime.of(14, 5), is24Hour = false, locale = Locale.US))
        assertEquals("06:30", 6.5.formatDecimalHours(is24Hour = true, locale = Locale.US))
        assertEquals("6:30 AM", 6.5.formatDecimalHours(is24Hour = false, locale = Locale.US))
    }

    @Test
    fun trajectoryAltitudeIntervals_equatorialYearlyAndMonthlyExcludeEmptyHorizonGap() {
        val sinMinYear = sin(Math.toRadians(-23.44))
        val sinMaxYear = sin(Math.toRadians(23.44))

        // Equator (0°), Yearly Sun at Due South (180°) & Due North (0°):
        // Sun visits [+66.56°, +90°] and [-90°, -66.56°], NEVER [-66.56°, +66.56°].
        for (azDeg in listOf(0.0, 180.0)) {
            val intervals = computeTrajectoryAltitudeIntervals(0.0, Math.toRadians(azDeg), sinMinYear, sinMaxYear)
            assertEquals("Expected 2 disjoint bands at Equator Az=$azDeg°", 2, intervals.size)
            assertEquals(-90f, intervals[0].first, 0.05f)
            assertEquals(-66.56f, intervals[0].second, 0.05f)
            assertEquals(66.56f, intervals[1].first, 0.05f)
            assertEquals(90f, intervals[1].second, 0.05f)
        }

        // Equator (0°), Yearly Sun at Due East (90°): Sun climbs straight from -90° to +90°
        val eqEast = computeTrajectoryAltitudeIntervals(0.0, Math.toRadians(90.0), sinMinYear, sinMaxYear)
        assertEquals(1, eqEast.size)
        assertEquals(-90f, eqEast[0].first, 0.05f)
        assertEquals(90f, eqEast[0].second, 0.05f)

        // Equator (0°), April Sun (+4.5°..+15.0°): NEVER reaches Due South (180°) or Due East (90°),
        // and splits into daytime [+75°, +85.5°] and nighttime [-85.5°, -75°] at Due North (0°).
        val sinMinApr = sin(Math.toRadians(4.5))
        val sinMaxApr = sin(Math.toRadians(15.0))
        assertTrue(computeTrajectoryAltitudeIntervals(0.0, Math.toRadians(180.0), sinMinApr, sinMaxApr).isEmpty())
        assertTrue(computeTrajectoryAltitudeIntervals(0.0, Math.toRadians(90.0), sinMinApr, sinMaxApr).isEmpty())
        val aprNorth = computeTrajectoryAltitudeIntervals(0.0, 0.0, sinMinApr, sinMaxApr)
        assertEquals(2, aprNorth.size)
        assertEquals(-85.5f, aprNorth[0].first, 0.05f)
        assertEquals(-75.0f, aprNorth[0].second, 0.05f)
        assertEquals(75.0f, aprNorth[1].first, 0.05f)
        assertEquals(85.5f, aprNorth[1].second, 0.05f)

        // Tropics (10°N), Yearly Sun at Due South (180°): [-90°, -76.56°] and [+56.56°, +90°]
        val tropSouth = computeTrajectoryAltitudeIntervals(Math.toRadians(10.0), Math.toRadians(180.0), sinMinYear, sinMaxYear)
        assertEquals(2, tropSouth.size)
        assertEquals(-90f, tropSouth[0].first, 0.05f)
        assertEquals(-76.56f, tropSouth[0].second, 0.05f)
        assertEquals(56.56f, tropSouth[1].first, 0.05f)
        assertEquals(90f, tropSouth[1].second, 0.05f)

        // Mid-latitude (45°N), Yearly Sun at Due South (180°): single band [+21.56°, +68.44°]
        val midSouth = computeTrajectoryAltitudeIntervals(Math.toRadians(45.0), Math.toRadians(180.0), sinMinYear, sinMaxYear)
        assertEquals(1, midSouth.size)
        assertEquals(21.56f, midSouth[0].first, 0.05f)
        assertEquals(68.44f, midSouth[0].second, 0.05f)

        // North Pole (90°N), Yearly Sun: single horizontal band [-23.44°, +23.44°] at any azimuth
        val pole = computeTrajectoryAltitudeIntervals(Math.toRadians(90.0), Math.toRadians(123.0), sinMinYear, sinMaxYear)
        assertEquals(1, pole.size)
        assertEquals(-23.44f, pole[0].first, 0.05f)
        assertEquals(23.44f, pole[0].second, 0.05f)
    }

    @Test
    fun computePeriodSunTrajectory_equatorialAndSolsticeMonthCaptureTrueDeclinationBounds() {
        val equator = Coordinates(latitude = 0.0, longitude = 0.0, altitude = 0.0)
        val utc = ZoneId.of("UTC")

        // June monthly trajectory must include the June 21 solstice (~23.44°), not stop at June 1/30
        val juneData = YearlyChartEngine.computePeriodSunTrajectory(
            currentTime = ZonedDateTime.of(2026, 6, 15, 12, 0, 0, 0, utc),
            coordinates = equator,
            timeframe = ChartTimeframe.MONTHLY,
        )
        assertTrue("Expected June max declination > 23.4°, got ${juneData.maxDeclinationDeg}", juneData.maxDeclinationDeg > 23.4f)
        assertEquals(0f, juneData.latitudeDeg, 1e-4f)

        // Yearly equatorial trajectory spans [-23.44°, +23.44°]
        val yearlyData = YearlyChartEngine.computePeriodSunTrajectory(
            currentTime = ZonedDateTime.of(2026, 3, 20, 12, 0, 0, 0, utc),
            coordinates = equator,
            timeframe = ChartTimeframe.YEARLY,
        )
        assertTrue("Expected minDeclination < -23.4°, got ${yearlyData.minDeclinationDeg}", yearlyData.minDeclinationDeg < -23.4f)
        assertTrue("Expected maxDeclination > +23.4°, got ${yearlyData.maxDeclinationDeg}", yearlyData.maxDeclinationDeg > 23.4f)
    }

    @Test
    fun computePeriodSpaceElevationsAndTrajectories_coverAllFivePlanetsAndMilkyWay() {
        for (timeframe in listOf(ChartTimeframe.MONTHLY, ChartTimeframe.YEARLY)) {
            val elev = YearlyChartEngine.computePeriodSpaceElevations(equinoxNoon, rome, timeframe)
            assertEquals(PlanetaryEphemeris.Planet.entries.size, elev.planetSeries.size)
            for (planet in PlanetaryEphemeris.Planet.entries) {
                val series = elev.planetSeries[planet]!!
                assertTrue("Expected non-empty series for $planet ($timeframe)", series.xValues.isNotEmpty())
                assertEquals(series.xValues.size, series.yValues.size)
                assertTrue("All peak elevations for $planet must be finite in [-90, 90]", series.yValues.all { it.isFinite() && it in -90f..90f })
                assertTrue(series.currentY.isFinite())
            }
            assertEquals(elev.milkyWayPeakSeries.xValues.size, elev.milkyWayDarkSkyFraction.size)
            assertTrue(elev.milkyWayDarkSkyFraction.all { it in 0f..1f })

            val traj = YearlyChartEngine.computePeriodSpaceTrajectories(equinoxNoon, rome, timeframe)
            assertEquals(PlanetaryEphemeris.Planet.entries.size, traj.planetTrajectories.size)
            assertTrue(
                "Ecliptic bounds must be ordered: min=${traj.eclipticMinDecDeg} max=${traj.eclipticMaxDecDeg}",
                traj.eclipticMinDecDeg <= traj.eclipticMaxDecDeg,
            )
            for (planet in PlanetaryEphemeris.Planet.entries) {
                val pt = traj.planetTrajectories[planet]!!
                assertTrue("Today trajectory must be populated for $planet ($timeframe)", pt.todayCurve.azimuths.isNotEmpty())
                assertTrue(pt.todayCurve.altitudes.all { it.isFinite() })
            }
        }

        // Milky Way dark-sky weight must peak around June (~day 172) and trough in December (~day 355)
        val yearly = YearlyChartEngine.computePeriodSpaceElevations(equinoxNoon, rome, ChartTimeframe.YEARLY)
        val juneWeight = yearly.milkyWayDarkSkyFraction[171]
        val decWeight = yearly.milkyWayDarkSkyFraction[354]
        assertTrue("Expected June Milky Way prominence ($juneWeight) >> December ($decWeight)", juneWeight > decWeight + 0.5f)
    }

    @Test
    fun yearlyDistance_andLunarIllumination_cursorUpdatesContinuouslyAcrossSubDaySteps() {
        val t0 = equinoxNoon
        val t1 = equinoxNoon.plusHours(6)

        // Yearly distance X advances by 0.25 day over 6 hours and instantaneous km changes smoothly
        val x0 = YearlyChartEngine.computeYearlyDistanceX(t0)
        val x1 = YearlyChartEngine.computeYearlyDistanceX(t1)
        assertEquals(0.25f, x1 - x0, 1e-3f)

        val sunKm0 = YearlyChartEngine.computeInstantDistanceKm(t0, isLunar = false)
        val sunKm1 = YearlyChartEngine.computeInstantDistanceKm(t1, isLunar = false)
        assertTrue("Solar distance should change continuously over 6 hours", abs(sunKm1 - sunKm0) > 1_000.0)

        val moonKm0 = YearlyChartEngine.computeInstantDistanceKm(t0, isLunar = true)
        val moonKm1 = YearlyChartEngine.computeInstantDistanceKm(t1, isLunar = true)
        assertTrue("Lunar distance should change continuously over 6 hours", abs(moonKm1 - moonKm0) > 100.0)

        // Lunar illumination keeps a fixed calendar window within the same day/week/month/year
        // while cursor X advances continuously over 6 hours across all timeframes
        for (tf in IlluminationTimeframe.entries) {
            val w0 = YearlyChartEngine.lunarIlluminationWindowStart(t0, tf)
            val w1 = YearlyChartEngine.lunarIlluminationWindowStart(t1, tf)
            assertEquals("Window start should stay fixed within the same day for $tf", w0, w1)
            val ix0 = YearlyChartEngine.computeLunarIlluminationX(t0, tf, w0)
            val ix1 = YearlyChartEngine.computeLunarIlluminationX(t1, tf, w0)
            val expectedDelta = if (tf == IlluminationTimeframe.DAILY) 6f else 0.25f
            assertEquals("Continuous X delta for $tf", expectedDelta, ix1 - ix0, 1e-3f)
        }

        val pct0 = YearlyChartEngine.computeInstantLunarIlluminationPct(t0)
        val pct1 = YearlyChartEngine.computeInstantLunarIlluminationPct(t1)
        assertTrue("Lunar illumination % should be in [0, 100]", pct0 in 0f..100f && pct1 in 0f..100f)
        assertTrue("Lunar illumination % should vary continuously over 6 hours", abs(pct1 - pct0) > 0.05f)
    }
}

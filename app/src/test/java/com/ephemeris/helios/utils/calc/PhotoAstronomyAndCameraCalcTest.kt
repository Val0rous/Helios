package com.ephemeris.helios.utils.calc

import com.ephemeris.helios.ui.composables.cards.ChartArrays
import com.ephemeris.helios.ui.composables.cards.X_SIZE
import com.ephemeris.helios.utils.Charts
import com.ephemeris.helios.utils.location.Coordinates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

class PhotoAstronomyAndCameraCalcTest {

    @Test
    fun milkyWay_northernSummer_culminatesSouthAndIsPrimeWhenMoonless() {
        val rome = Coordinates(41.9028, 12.4964, 20.0)
        // New Moon near peak Milky Way season (July 2026)
        val vis = MilkyWayEphemeris.calculateDailyVisibility(
            date = LocalDate.of(2026, 7, 14),
            zoneId = ZoneId.of("Europe/Rome"),
            coordinates = rome,
            moonIlluminationPercent = 1.0,
        )

        assertFalse("Core should rise from Rome", vis.coreNeverRises)
        assertTrue("Rome should have astronomical night in July", vis.hasAstronomicalNight)
        assertTrue("Expected Milky Way dark-sky window(s) in July", vis.windows.isNotEmpty())
        assertEquals(MilkyWayEphemeris.VisibilityQuality.PRIME, vis.overallQuality)

        // Expected culmination altitude: 90 - 41.90 - 29.01 ≈ 19.1°
        assertEquals(19.1, vis.coreCulminationAltitude, 0.8)

        val bestWindow = vis.windows.maxBy { it.peakAltitude }
        assertTrue("Peak azimuth should be near South (~180°), got ${bestWindow.peakAzimuth}", bestWindow.peakAzimuth in 150.0..210.0)
        assertTrue("Window should be fully moonless at 1% Moon", bestWindow.isFullyMoonless)
    }

    @Test
    fun milkyWay_southernHemisphere_culminatesNearZenith() {
        val atacama = Coordinates(-22.9576, -67.7872, 2400.0)
        val vis = MilkyWayEphemeris.calculateDailyVisibility(
            date = LocalDate.of(2026, 7, 14),
            zoneId = ZoneId.of("America/Santiago"),
            coordinates = atacama,
            moonIlluminationPercent = 1.0,
        )

        assertFalse(vis.coreNeverRises)
        assertTrue(vis.windows.isNotEmpty())
        // Expected max altitude: 90 - |(-22.96) - (-29.01)| ≈ 83.95°
        assertEquals(83.95, vis.coreCulminationAltitude, 1.0)
        assertEquals(MilkyWayEphemeris.VisibilityQuality.PRIME, vis.overallQuality)
    }

    @Test
    fun milkyWay_highNorthernLatitude_neverRises() {
        val tromso = Coordinates(69.6492, 18.9553, 10.0)
        val vis = MilkyWayEphemeris.calculateDailyVisibility(
            date = LocalDate.of(2026, 1, 15),
            zoneId = ZoneId.of("Europe/Oslo"),
            coordinates = tromso,
            moonIlluminationPercent = 2.0,
        )

        assertTrue("Sgr A* (-29° dec) never rises at 69.6° N", vis.coreNeverRises)
        assertTrue(vis.windows.isEmpty())
        assertEquals(MilkyWayEphemeris.VisibilityQuality.NEVER_RISES, vis.overallQuality)
    }

    @Test
    fun milkyWay_northernWinter_culminatesInDaylight() {
        val rome = Coordinates(41.9028, 12.4964, 20.0)
        val vis = MilkyWayEphemeris.calculateDailyVisibility(
            date = LocalDate.of(2026, 12, 15),
            zoneId = ZoneId.of("Europe/Rome"),
            coordinates = rome,
            moonIlluminationPercent = 5.0,
        )

        assertFalse(vis.coreNeverRises)
        assertTrue(vis.hasAstronomicalNight)
        assertTrue("Milky Way core should be up in daylight in mid-December", vis.windows.isEmpty())
        assertEquals(MilkyWayEphemeris.VisibilityQuality.NOT_VISIBLE_IN_DARK_SKY, vis.overallQuality)
        val culm = vis.coreCulminationHour
        assertNotNull(culm)
        assertTrue("December culmination should be near midday, got $culm", culm!! in 10.0..15.0)
    }

    @Test
    fun milkyWay_brightRisenMoon_marksWindowMoonlit() {
        val rome = Coordinates(41.9028, 12.4964, 20.0)
        val vis = MilkyWayEphemeris.calculateDailyVisibility(
            date = LocalDate.of(2026, 7, 14),
            zoneId = ZoneId.of("Europe/Rome"),
            coordinates = rome,
            moonIlluminationPercent = 95.0,
            sunAltitudeAtWallHour = { -25.0 }, // Force continuous dark sky
            moonAltitudeAtWallHour = { 35.0 }, // Force bright risen Moon
        )

        assertTrue(vis.windows.isNotEmpty())
        assertEquals(MilkyWayEphemeris.VisibilityQuality.MOONLIT, vis.overallQuality)
        assertTrue(vis.windows.all { it.moonlessStartHour == null })
    }

    @Test
    fun lowMoonWindows_detectsRisingAndSettingAndGoldenOverlap() {
        val coords = Coordinates(41.9028, 12.4964, 0.0)
        // Synthetic smooth Moon arc: rises at 18:00 (0°), peaks at 21:00 (30°), sets at 24:00 (0°)
        val moonAlt: (Double) -> Double = { h ->
            if (h in 18.0..24.0) 30.0 * kotlin.math.sin((h - 18.0) / 6.0 * Math.PI) else -20.0
        }
        val moonAz: (Double) -> Double = { h -> if (h < 21.0) 80.0 else 280.0 }
        // Sun is in Golden Hour (+3°) between 18:00 and 19:00, night afterwards
        val sunAlt: (Double) -> Double = { h -> if (h in 18.0..19.0) 3.0 else -20.0 }

        val windows = PhotoAstronomyEngine.extractLowMoonWindows(
            coordinates = coords,
            sunAltAtHour = sunAlt,
            moonAltAtHour = moonAlt,
            moonAzAtHour = moonAz,
        )

        assertEquals(2, windows.size)
        val rise = windows[0]
        val set = windows[1]
        assertTrue(rise.isRising)
        assertEquals("Golden Hour", rise.lightOverlapLabel)
        assertFalse(set.isRising)
        assertNull(set.lightOverlapLabel)
        // Upper 12° crossing is interpolated accurately for both rising and setting arcs
        assertEquals(12.0, moonAlt(rise.endHour), 0.15)
        assertEquals(12.0, moonAlt(set.startHour), 0.15)
        assertEquals(rise.endHour - rise.startHour, rise.durationHours, 1e-6)
        assertEquals(set.endHour - set.startHour, set.durationHours, 1e-6)
    }

    @Test
    fun lowMoonWindows_realEphemerisAcrossDatesAndCities_stayStrictlyInsideHorizonTo12Deg() {
        val hoursCalc = DoubleArray(X_SIZE) { it / 60.0 }
        val hoursFloat = FloatArray(X_SIZE) { hoursCalc[it].toFloat() }
        val locations = listOf(
            Coordinates(41.9028, 12.4964, 20.0) to ZoneId.of("Europe/Rome"),
            Coordinates(40.7128, -74.0060, 10.0) to ZoneId.of("America/New_York"),
            Coordinates(35.6762, 139.6503, 40.0) to ZoneId.of("Asia/Tokyo"),
            Coordinates(-33.8688, 151.2093, 20.0) to ZoneId.of("Australia/Sydney"),
            Coordinates(78.2232, 15.6267, 10.0) to ZoneId.of("Arctic/Longyearbyen"),
        )
        // Sample across a full lunar month plus DST transitions and winter/summer solstices
        val dates = (0..30).map { LocalDate.of(2026, 12, 1).plusDays(it.toLong()) } + listOf(
            LocalDate.of(2026, 3, 29), // Europe DST spring forward
            LocalDate.of(2026, 6, 21), // Summer solstice
            LocalDate.of(2026, 10, 25), // Europe DST fall back
        )

        var totalRisingChecked = 0
        var totalSettingChecked = 0

        for ((coords, zoneId) in locations) {
            val horizonAlt = coords.moonApparentHorizonAlt
            for (date in dates) {
                val lunarModel = LunarEphemeris.createDailyModel(date, coords, zoneId)
                val elevation = FloatArray(X_SIZE)
                val azimuth = FloatArray(X_SIZE)
                lunarModel.fillDailyCurve(hoursCalc, elevation, azimuth)

                val moonArrays = ChartArrays(
                    timeXValues = hoursFloat,
                    xDataSets = mapOf(Charts.Moon.Daily.Trajectory to azimuth),
                    yDataSets = mapOf(Charts.Moon.Daily.Elevation to elevation),
                )
                val sunArrays = ChartArrays(
                    timeXValues = hoursFloat,
                    xDataSets = emptyMap(),
                    yDataSets = mapOf(Charts.Sun.Daily.Elevation to FloatArray(X_SIZE) { -20f }),
                )
                val sunEvents = SolarEphemeris.calculateDailyEvents(
                    time = date.atTime(12, 0).atZone(zoneId),
                    coordinates = coords,
                )

                val astronomy = PhotoAstronomyEngine.calculateDaily(
                    date = date,
                    zoneId = zoneId,
                    coordinates = coords,
                    sunEvents = sunEvents,
                    sunChartArrays = sunArrays,
                    moonChartArrays = moonArrays,
                    moonDistanceKm = 384_400.0,
                    moonIlluminationPercent = 65.0,
                    moonPhase = MoonMetrics.LunarPhase.WAXING_GIBBOUS,
                )

                val timeline = LocalDayTimeline(date, zoneId)
                for (win in astronomy.lowMoonWindows) {
                    if (win.isRising) totalRisingChecked++ else totalSettingChecked++
                    assertTrue("Window start must precede end: $win", win.startHour < win.endHour)
                    assertEquals(win.endHour - win.startHour, win.durationHours, 1e-6)

                    // Sample 7 points across [startHour, endHour] against live LunarEphemeris.calculatePosition
                    for (step in 0..6) {
                        val wallHour = win.startHour + (win.endHour - win.startHour) * (step / 6.0)
                        val elapsed = timeline.wallClockHourToElapsedHour(wallHour.coerceAtMost(23.999))
                        val zdt = timeline.elapsedHourToZonedDateTime(elapsed)
                        val liveAlt = LunarEphemeris.calculatePosition(zdt, coords).altitude
                        assertTrue(
                            "LowMoon (${if (win.isRising) "rising" else "setting"}) on $date @ $zoneId " +
                                "hour=$wallHour had liveAlt=$liveAlt outside [$horizonAlt, ${PhotoAstronomyEngine.LOW_MOON_MAX_ALT_DEG}]",
                            PhotoAstronomyEngine.isAltitudeInLowMoonBand(
                                altitudeDeg = liveAlt,
                                horizonAltDeg = horizonAlt,
                                toleranceDeg = 0.25,
                            ),
                        )
                    }
                }
            }
        }

        assertTrue("Expected rising low-moon windows checked", totalRisingChecked > 100)
        assertTrue("Expected setting low-moon windows checked", totalSettingChecked > 100)
    }

    @Test
    fun isAltitudeInLowMoonBand_rejectsPlus20AndMinus20Deg() {
        val horizon = LunarEphemeris.ALT_MOONRISE_MOONSET
        assertFalse(PhotoAstronomyEngine.isAltitudeInLowMoonBand(20.0, horizon))
        assertFalse(PhotoAstronomyEngine.isAltitudeInLowMoonBand(-20.0, horizon))
        assertFalse(PhotoAstronomyEngine.isAltitudeInLowMoonBand(13.0, horizon))
        assertFalse(PhotoAstronomyEngine.isAltitudeInLowMoonBand(-2.0, horizon))
        assertTrue(PhotoAstronomyEngine.isAltitudeInLowMoonBand(0.0, horizon))
        assertTrue(PhotoAstronomyEngine.isAltitudeInLowMoonBand(6.5, horizon))
        assertTrue(PhotoAstronomyEngine.isAltitudeInLowMoonBand(12.0, horizon))
        assertTrue(PhotoAstronomyEngine.isAltitudeInLowMoonBand(horizon, horizon))
    }

    @Test
    fun moonExtreme_detectsSupermoonMicromoonAndRejectsQuarter() {
        val supermoon = PhotoAstronomyEngine.evaluateMoonExtreme(
            distanceKm = 357_000.0,
            illuminationPercent = 99.6,
            phase = MoonMetrics.LunarPhase.FULL_MOON,
        )
        assertNotNull(supermoon)
        assertEquals(PhotoAstronomyEngine.MoonExtremeKind.SUPERMOON, supermoon!!.kind)
        assertTrue("Expected +7..8% size boost, got ${supermoon.sizeDeltaPercent}", supermoon.sizeDeltaPercent in 7.0..8.5)
        assertTrue("Expected +14..17% brightness boost", supermoon.brightnessDeltaPercent in 14.0..17.0)

        val micromoon = PhotoAstronomyEngine.evaluateMoonExtreme(
            distanceKm = 406_000.0,
            illuminationPercent = 99.4,
            phase = MoonMetrics.LunarPhase.FULL_MOON,
        )
        assertNotNull(micromoon)
        assertEquals(PhotoAstronomyEngine.MoonExtremeKind.MICROMOON, micromoon!!.kind)
        assertTrue(micromoon.sizeDeltaPercent < -4.5)

        val quarterAtPerigee = PhotoAstronomyEngine.evaluateMoonExtreme(
            distanceKm = 357_000.0,
            illuminationPercent = 50.0,
            phase = MoonMetrics.LunarPhase.FIRST_QUARTER,
        )
        assertNull("Quarter Moon at perigee must not be tagged Supermoon", quarterAtPerigee)
    }

    @Test
    fun cameraExposure_sunny16AndNdAndCompMath() {
        // Sunny-16: EV100 = 15, f/16, ISO 100 -> t = 256 / 32768 = 1/128s -> nearest stop 1/125s
        val sunny = CameraExposureCalculator.solve(
            sceneEv100 = 15.0,
            solveTarget = CameraExposureCalculator.SolveTarget.SHUTTER,
            aperture = 16.0,
            shutterSeconds = 1.0 / 125.0,
            iso = 100,
        )
        assertEquals(1.0 / 128.0, sunny.exactSolvedValue, 1e-5)
        assertEquals(1.0 / 125.0, sunny.shutterSeconds, 1e-5)
        assertFalse(sunny.isBulbShutter)

        // Adding ND1000 (10 stops) multiplies exact shutter by 1024 -> 1024 / 128 = 8.0s
        val nd1000 = CameraExposureCalculator.solve(
            sceneEv100 = 15.0,
            solveTarget = CameraExposureCalculator.SolveTarget.SHUTTER,
            aperture = 16.0,
            shutterSeconds = 1.0 / 125.0,
            iso = 100,
            ndFilter = CameraExposureCalculator.NdFilter.ND1000,
        )
        assertEquals(8.0, nd1000.exactSolvedValue, 1e-4)
        assertEquals(8.0, nd1000.shutterSeconds, 1e-4)

        // +1.0 EV exposure compensation doubles shutter time (1/128s -> 1/64s)
        val plusOne = CameraExposureCalculator.solve(
            sceneEv100 = 15.0,
            solveTarget = CameraExposureCalculator.SolveTarget.SHUTTER,
            aperture = 16.0,
            shutterSeconds = 1.0 / 125.0,
            iso = 100,
            exposureCompEv = 1.0,
        )
        assertEquals(1.0 / 64.0, plusOne.exactSolvedValue, 1e-5)

        // Round-trip solve ISO and Aperture
        val solvedIso = CameraExposureCalculator.solve(
            sceneEv100 = 15.0,
            solveTarget = CameraExposureCalculator.SolveTarget.ISO,
            aperture = 16.0,
            shutterSeconds = 1.0 / 125.0,
            iso = 400,
        )
        assertEquals(100, solvedIso.iso)

        val solvedAperture = CameraExposureCalculator.solve(
            sceneEv100 = 15.0,
            solveTarget = CameraExposureCalculator.SolveTarget.APERTURE,
            aperture = 2.8,
            shutterSeconds = 1.0 / 125.0,
            iso = 100,
        )
        assertTrue(abs(solvedAperture.aperture - 16.0) < 0.1)
    }

    @Test
    fun cameraExposure_looney11MoonAndNpfStarPinpoint() {
        val fullHigh = CameraExposureCalculator.moonSurfaceEv100(
            illuminationPercent = 100.0,
            moonAltitudeDeg = 60.0,
            airMass = 1.15,
        )
        val quarterHigh = CameraExposureCalculator.moonSurfaceEv100(
            illuminationPercent = 50.0,
            moonAltitudeDeg = 60.0,
            airMass = 1.15,
        )
        val fullLow = CameraExposureCalculator.moonSurfaceEv100(
            illuminationPercent = 100.0,
            moonAltitudeDeg = 3.0,
            airMass = 15.0,
        )

        assertTrue("Full Moon high EV should be ~13.4..13.9, got $fullHigh", fullHigh in 13.3..14.0)
        assertTrue("Quarter Moon should be ~2 EV dimmer than Full", (fullHigh - quarterHigh) in 1.7..2.4)
        assertTrue("Low Moon at 3° should be dimmed by atmospheric extinction", fullLow < fullHigh - 2.0)

        // NPF rule at equator for 20mm f/2.8 Full Frame (p = 5.9 µm): (35*2.8 + 30*5.9) / 20 = 13.75s
        val pinpointOk = CameraExposureCalculator.calculateStarPinpointLimit(
            focalLengthMm = 20.0,
            aperture = 2.8,
            sensorFormat = CameraExposureCalculator.SensorFormat.FULL_FRAME,
            currentShutterSeconds = 10.0,
            targetDeclinationDeg = 0.0,
        )
        assertEquals(13.75, pinpointOk.npfMaxSeconds, 0.05)
        assertEquals(25.0, pinpointOk.rule500MaxSeconds, 0.05)
        assertTrue(pinpointOk.isWithinNpf)
        assertTrue(pinpointOk.isWithinRule500)

        val slightTrail = CameraExposureCalculator.calculateStarPinpointLimit(
            focalLengthMm = 20.0,
            aperture = 2.8,
            sensorFormat = CameraExposureCalculator.SensorFormat.FULL_FRAME,
            currentShutterSeconds = 20.0,
            targetDeclinationDeg = 0.0,
        )
        assertFalse(slightTrail.isWithinNpf)
        assertTrue(slightTrail.isWithinRule500)
    }

    @Test
    fun milkyWay_archGeometryAndBandPoints_arePhysicallyConsistent() {
        val rome = Coordinates(41.9028, 12.4964, 20.0)
        // Spring arch night (April 15, 04:00 CEST) when Galactic Center rises in SE and arch spans eastern sky
        val zdt = java.time.ZonedDateTime.of(2026, 4, 15, 4, 0, 0, 0, ZoneId.of("Europe/Rome"))
        val arch = MilkyWayEphemeris.calculateArchGeometry(zdt, rome, bandStepDeg = 5.0)

        assertEquals(72, arch.bandPoints.size)
        assertTrue("Expected core tilt in [0°, 90°], got ${arch.coreTiltDeg}", arch.coreTiltDeg in 0.0..90.0)
        assertTrue("Expected arch apex altitude > 20° in April morning, got ${arch.apexAltitudeDeg}", arch.apexAltitudeDeg in 20.0..85.0)
        assertNotNull("Expected left arch foot azimuth", arch.leftFootAzimuthDeg)
        assertNotNull("Expected right arch foot azimuth", arch.rightFootAzimuthDeg)
        assertNotNull("Expected arch span", arch.archSpanDeg)
        assertTrue("Expected core region points tagged", arch.bandPoints.any { it.isCoreRegion })

        // Verify IAU Galactic origin (l=0, b=0) maps within 0.15° of Sagittarius A*
        val (ra0, dec0) = MilkyWayEphemeris.galacticToEquatorialJ2000(0.0, 0.0)
        assertEquals(MilkyWayEphemeris.GALACTIC_CENTER_RA_J2000_DEG, ra0, 0.15)
        assertEquals(MilkyWayEphemeris.GALACTIC_CENTER_DEC_J2000_DEG, dec0, 0.15)
    }

    @Test
    fun milkyWay_moonAngularSeparation_distinguishesCloseVsFarCrescent() {
        // Exact spherical geometry checks
        assertEquals(0.0, MilkyWayEphemeris.angularSeparationDeg(20.0, 180.0, 20.0, 180.0), 1e-6)
        assertEquals(90.0, MilkyWayEphemeris.angularSeparationDeg(0.0, 90.0, 0.0, 180.0), 1e-6)
        assertEquals(180.0, MilkyWayEphemeris.angularSeparationDeg(30.0, 0.0, -30.0, 180.0), 1e-6)

        val rome = Coordinates(41.9028, 12.4964, 20.0)
        // 14% thin crescent sitting right on top of Sgr A* (~South, 18° alt) -> should mark MOONLIT
        val closeMoon = MilkyWayEphemeris.calculateDailyVisibility(
            date = LocalDate.of(2026, 7, 14),
            zoneId = ZoneId.of("Europe/Rome"),
            coordinates = rome,
            moonIlluminationPercent = 14.0,
            sunAltitudeAtWallHour = { -25.0 },
            moonAltitudeAtWallHour = { 18.0 },
            moonAzimuthAtWallHour = { 180.0 },
        )
        assertTrue(closeMoon.windows.isNotEmpty())
        val closeWin = closeMoon.windows.maxBy { it.peakAltitude }
        assertNotNull(closeWin.minMoonSeparationDeg)
        assertTrue("Close Moon separation should be < 25°, got ${closeWin.minMoonSeparationDeg}", closeWin.minMoonSeparationDeg!! < 25.0)
        assertFalse("14% Moon right next to core should not be fully moonless", closeWin.isFullyMoonless)

        // Same 14% crescent far in the North (~150° away) -> stays PRIME / moonless!
        val farMoon = MilkyWayEphemeris.calculateDailyVisibility(
            date = LocalDate.of(2026, 7, 14),
            zoneId = ZoneId.of("Europe/Rome"),
            coordinates = rome,
            moonIlluminationPercent = 14.0,
            sunAltitudeAtWallHour = { -25.0 },
            moonAltitudeAtWallHour = { 10.0 },
            moonAzimuthAtWallHour = { 0.0 },
        )
        val farWin = farMoon.windows.maxBy { it.peakAltitude }
        assertTrue("Far Moon should stay > 100° away, got ${farWin.minMoonSeparationDeg}", farWin.minMoonSeparationDeg!! > 100.0)
        assertTrue("14% Moon far away should keep window clean", farWin.isFullyMoonless)
    }

    @Test
    fun milkyWay_seasonCalendarAndDailyCurve_matchExpectedSeason() {
        val rome = Coordinates(41.9028, 12.4964, 20.0)
        val season = MilkyWayEphemeris.calculateSeasonInfo(2026, ZoneId.of("Europe/Rome"), rome)

        assertFalse(season.coreNeverRises)
        assertNotNull(season.seasonStartDate)
        assertNotNull(season.seasonEndDate)
        assertNotNull(season.peakSeasonDate)
        // Rome Milky Way season runs roughly Feb–Oct with peak around May–July
        assertTrue("Season should start in Feb/Mar, got ${season.seasonStartDate}", season.seasonStartDate!!.monthValue in 1..3)
        assertTrue("Season should end in Sep/Oct/Nov, got ${season.seasonEndDate}", season.seasonEndDate!!.monthValue in 9..11)
        assertTrue("Peak season should be May–Jul, got ${season.peakSeasonDate}", season.peakSeasonDate!!.monthValue in 5..7)
        assertTrue("Expected multiple best New Moon nights during season, got ${season.bestNewMoonNights.size}", season.bestNewMoonNights.size >= 5)
        assertTrue(season.isInSeason(LocalDate.of(2026, 7, 15)))
        assertFalse(season.isInSeason(LocalDate.of(2026, 12, 15)))

        // Polar check
        val tromso = Coordinates(69.6492, 18.9553, 10.0)
        val polarSeason = MilkyWayEphemeris.calculateSeasonInfo(2026, ZoneId.of("Europe/Oslo"), tromso)
        assertTrue(polarSeason.coreNeverRises)
        assertTrue(polarSeason.bestNewMoonNights.isEmpty())

        // Daily curve check
        val curve = MilkyWayEphemeris.calculateDailyCurve(
            date = LocalDate.of(2026, 7, 14),
            zoneId = ZoneId.of("Europe/Rome"),
            coordinates = rome,
            stepMinutes = 5.0,
        )
        assertEquals(289, curve.timeHours.size)
        assertEquals(curve.timeHours.size, curve.altitudes.size)
        assertEquals(curve.timeHours.size, curve.azimuths.size)
        assertEquals(curve.timeHours.size, curve.coreTilts.size)
        assertEquals(curve.timeHours.size, curve.archApexAltitudes.size)
        assertTrue(curve.isDarkSky.any { it })
        assertTrue(curve.altitudes.max() in 18.0f..20.5f)
    }
}

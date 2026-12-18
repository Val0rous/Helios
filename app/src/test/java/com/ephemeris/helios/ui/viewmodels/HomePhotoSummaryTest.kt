package com.ephemeris.helios.ui.viewmodels

import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.MilkyWayEphemeris
import com.ephemeris.helios.utils.calc.PhotoAstronomyEngine
import com.ephemeris.helios.utils.calc.PlanetaryEphemeris
import com.ephemeris.helios.utils.calc.SolarEphemeris
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class HomePhotoSummaryTest {

    private fun testDailyEvents(
        goldenIntervals: List<SolarEphemeris.PhaseInterval> = emptyList(),
        pinkIntervals: List<SolarEphemeris.PhaseInterval> = emptyList(),
        blueIntervals: List<SolarEphemeris.PhaseInterval> = emptyList(),
        alpenglowIntervals: List<SolarEphemeris.PhaseInterval> = emptyList(),
        dawnAstronomical: Double? = null,
        duskAstronomical: Double? = null,
    ) = SolarEphemeris.DailyEvents(
        solarNoon = 12.0,
        solarNoonAltitude = 60.0,
        solarNoonAzimuth = 180.0,
        sunrise = 6.0,
        sunriseAzimuth = 90.0,
        sunset = 18.0,
        sunsetAzimuth = 270.0,
        dawnCivil = 5.5,
        duskCivil = 18.5,
        dawnNautical = 5.0,
        duskNautical = 19.0,
        dawnAstronomical = dawnAstronomical,
        duskAstronomical = duskAstronomical,
        dayLength = 12.0,
        solarMidnight = 0.0,
        solarMidnightAltitude = -30.0,
        solarMidnightAzimuth = 0.0,
        dawnGoldenLower = null,
        dawnGoldenUpper = null,
        duskGoldenUpper = null,
        duskGoldenLower = null,
        dawnPinkLower = null,
        dawnPinkUpper = null,
        duskPinkUpper = null,
        duskPinkLower = null,
        dawnBlueLower = null,
        dawnBlueUpper = null,
        duskBlueUpper = null,
        duskBlueLower = null,
        dawnAlpenglowLower = null,
        dawnAlpenglowUpper = null,
        duskAlpenglowUpper = null,
        duskAlpenglowLower = null,
        morningPlutoTime = null,
        eveningPlutoTime = null,
        distanceAu = 1.0,
        goldenIntervals = goldenIntervals,
        pinkIntervals = pinkIntervals,
        blueIntervals = blueIntervals,
        alpenglowIntervals = alpenglowIntervals,
    )

    private fun emptyAstronomy(
        milkyWayWindows: List<MilkyWayEphemeris.MilkyWayWindow> = emptyList(),
        lowMoonWindows: List<PhotoAstronomyEngine.LowMoonWindow> = emptyList(),
        moonExtreme: PhotoAstronomyEngine.MoonExtremeStatus? = null,
        twilightPlanets: List<PhotoAstronomyEngine.TwilightPlanetOpportunity> = emptyList(),
    ) = PhotoAstronomyEngine.DailyPhotoAstronomy(
        milkyWay = MilkyWayEphemeris.DailyVisibility(
            windows = milkyWayWindows,
            overallQuality = if (milkyWayWindows.isNotEmpty()) {
                MilkyWayEphemeris.VisibilityQuality.PRIME
            } else {
                MilkyWayEphemeris.VisibilityQuality.NOT_VISIBLE_IN_DARK_SKY
            },
            coreRiseHour = null,
            coreRiseAzimuth = null,
            coreCulminationHour = null,
            coreCulminationAltitude = -10.0,
            coreCulminationAzimuth = null,
            coreSetHour = null,
            coreSetAzimuth = null,
            hasAstronomicalNight = true,
            coreNeverRises = false,
        ),
        lowMoonWindows = lowMoonWindows,
        moonExtreme = moonExtreme,
        twilightPlanets = twilightPlanets,
    )

    private fun phase(
        start: Double?,
        end: Double?,
        dir: SolarEphemeris.PhaseDirection = SolarEphemeris.PhaseDirection.SETTING,
        allDay: Boolean = false,
    ) = SolarEphemeris.PhaseInterval(
        startHour = start,
        endHour = end,
        durationHours = if (start != null && end != null) (end - start).coerceAtLeast(0.0) else 24.0,
        direction = dir,
        isAllDay = allDay,
    )

    private fun timeAt(hour: Int, minute: Int): ZonedDateTime =
        ZonedDateTime.of(2026, 6, 15, hour, minute, 0, 0, ZoneOffset.UTC)

    @Test
    fun goldenHourActive_tintsInnerCardAndCountsDownToEnd() {
        val events = testDailyEvents(
            goldenIntervals = listOf(phase(18.0, 19.0)),
            alpenglowIntervals = listOf(phase(18.5, 19.1)),
        )
        val summary = buildHomePhotoSummary(
            sunEvents = events,
            sunAltitudeDeg = 3.0,
            nightDurationHours = 0.0,
            moonIlluminationPercent = 0.0,
            astronomy = emptyAstronomy(),
            currentTime = timeAt(18, 26),
            atmosphericConditions = AtmosphericConditions.DEFAULT,
        )

        assertEquals(HomePhotoOpportunityKind.GOLDEN_HOUR, summary.activeInnerTintKind)
        assertNotNull(summary.focus)
        assertTrue(summary.focus!!.isActive)
        assertEquals(HomePhotoOpportunityKind.GOLDEN_HOUR, summary.focus!!.kind)
        assertEquals(34, summary.focus!!.deltaMinutes)
        assertEquals(HomeAlpenglowState.UPCOMING, summary.alpenglow.state)
        assertEquals(4, summary.alpenglow.deltaMinutes)
    }

    @Test
    fun alpenglowOnlyActive_neverTintsInnerCard_stillSurfacedInAlpenglowSummary() {
        // Custom user bounds where Alpenglow is active at 18:10 while Golden Hour starts at 18:30
        val events = testDailyEvents(
            goldenIntervals = listOf(phase(18.5, 19.2)),
            alpenglowIntervals = listOf(phase(18.0, 18.4)),
        )
        val summary = buildHomePhotoSummary(
            sunEvents = events,
            sunAltitudeDeg = 5.0,
            nightDurationHours = 0.0,
            moonIlluminationPercent = 0.0,
            astronomy = emptyAstronomy(),
            currentTime = timeAt(18, 10),
            atmosphericConditions = AtmosphericConditions.DEFAULT,
        )

        assertNull("Alpenglow alone must never tint the inner card", summary.activeInnerTintKind)
        assertNotNull(summary.focus)
        assertFalse(summary.focus!!.isActive)
        assertEquals(HomePhotoOpportunityKind.GOLDEN_HOUR, summary.focus!!.kind)
        assertEquals(20, summary.focus!!.deltaMinutes)
        assertEquals(HomeAlpenglowState.ACTIVE, summary.alpenglow.state)
        assertEquals(14, summary.alpenglow.deltaMinutes)
    }

    @Test
    fun goldenHourAndAlpenglowSimultaneous_goldenHourTintsInnerCard_alpenglowShownAsActive() {
        val events = testDailyEvents(
            goldenIntervals = listOf(phase(18.0, 19.0)),
            alpenglowIntervals = listOf(phase(18.5, 19.2)),
        )
        val summary = buildHomePhotoSummary(
            sunEvents = events,
            sunAltitudeDeg = 1.0,
            nightDurationHours = 0.0,
            moonIlluminationPercent = 0.0,
            astronomy = emptyAstronomy(),
            currentTime = timeAt(18, 45),
            atmosphericConditions = AtmosphericConditions.DEFAULT,
        )

        assertEquals(HomePhotoOpportunityKind.GOLDEN_HOUR, summary.activeInnerTintKind)
        assertEquals(15, summary.focus!!.deltaMinutes)
        assertEquals(HomeAlpenglowState.ACTIVE, summary.alpenglow.state)
        assertEquals(27, summary.alpenglow.deltaMinutes)
    }

    @Test
    fun middayInactive_showsNextUpcomingOpportunityWithoutInnerTint() {
        val events = testDailyEvents(
            goldenIntervals = listOf(
                phase(6.0, 7.0, SolarEphemeris.PhaseDirection.RISING),
                phase(18.5, 19.5, SolarEphemeris.PhaseDirection.SETTING),
            ),
            alpenglowIntervals = listOf(
                phase(5.8, 6.2, SolarEphemeris.PhaseDirection.RISING),
                phase(19.2, 19.6, SolarEphemeris.PhaseDirection.SETTING),
            ),
        )
        val summary = buildHomePhotoSummary(
            sunEvents = events,
            sunAltitudeDeg = 55.0,
            nightDurationHours = 0.0,
            moonIlluminationPercent = 0.0,
            astronomy = emptyAstronomy(),
            currentTime = timeAt(17, 56),
            atmosphericConditions = AtmosphericConditions.DEFAULT,
        )

        assertNull(summary.activeInnerTintKind)
        assertEquals(HomeAmbientLightKind.DAYLIGHT, summary.ambientLight)
        assertNotNull(summary.focus)
        assertFalse(summary.focus!!.isActive)
        assertEquals(HomePhotoOpportunityKind.GOLDEN_HOUR, summary.focus!!.kind)
        assertEquals(34, summary.focus!!.deltaMinutes)
        assertEquals(HomeAlpenglowState.UPCOMING, summary.alpenglow.state)
        assertEquals(76, summary.alpenglow.deltaMinutes)
    }

    @Test
    fun milkyWayOverridesDarkSkyForInnerTintAndCountdown() {
        val events = testDailyEvents(
            duskAstronomical = 22.0,
            dawnAstronomical = 4.0,
        )
        val mwWindow = MilkyWayEphemeris.MilkyWayWindow(
            startHour = 23.0,
            endHour = 2.0,
            durationHours = 3.0,
            peakHour = 0.5,
            peakAltitude = 28.0,
            peakAzimuth = 180.0,
            startAzimuth = 150.0,
            endAzimuth = 210.0,
            moonlessStartHour = 23.0,
            moonlessEndHour = 2.0,
            moonlessDurationHours = 3.0,
            quality = MilkyWayEphemeris.VisibilityQuality.PRIME,
            coreTiltAtPeakDeg = 42.0,
            archApexAtPeakDeg = 35.0,
            archShapeAtPeak = MilkyWayEphemeris.ArchShape.IDEAL_ARCH,
        )
        val summary = buildHomePhotoSummary(
            sunEvents = events,
            sunAltitudeDeg = -24.0,
            nightDurationHours = 6.0,
            moonIlluminationPercent = 5.0,
            astronomy = emptyAstronomy(milkyWayWindows = listOf(mwWindow)),
            currentTime = timeAt(23, 30),
            atmosphericConditions = AtmosphericConditions.DEFAULT,
        )

        assertEquals(HomePhotoOpportunityKind.MILKY_WAY, summary.activeInnerTintKind)
        assertTrue(summary.focus!!.isActive)
        assertEquals(150, summary.focus!!.deltaMinutes)
        assertNull("Generic Dark Sky should not duplicate into the bottom pill", summary.bottomPill)
    }

    @Test
    fun blueHourAndPlanetsSimultaneous_surfacesPlanetNamesInDynamicBottomPillAndNextPhase() {
        val events = testDailyEvents(
            blueIntervals = listOf(phase(19.5, 20.0)),
            duskAstronomical = 20.25,
        )
        val planetOpp = PhotoAstronomyEngine.TwilightPlanetOpportunity(
            isEvening = true,
            startHour = 19.4,
            endHour = 20.4,
            sampleHour = 19.75,
            planets = listOf(
                PhotoAstronomyEngine.VisiblePlanetSnapshot(
                    planet = PlanetaryEphemeris.Planet.VENUS,
                    altitude = 18.0,
                    azimuth = 275.0,
                    visualMagnitude = -4.1,
                    elongationDeg = 35.0,
                ),
                PhotoAstronomyEngine.VisiblePlanetSnapshot(
                    planet = PlanetaryEphemeris.Planet.JUPITER,
                    altitude = 42.0,
                    azimuth = 210.0,
                    visualMagnitude = -2.4,
                    elongationDeg = 95.0,
                ),
            ),
        )
        val summary = buildHomePhotoSummary(
            sunEvents = events,
            sunAltitudeDeg = -5.0,
            nightDurationHours = 6.0,
            moonIlluminationPercent = 0.0,
            astronomy = emptyAstronomy(twilightPlanets = listOf(planetOpp)),
            currentTime = timeAt(19, 42),
            atmosphericConditions = AtmosphericConditions.DEFAULT,
        )

        assertEquals(HomePhotoOpportunityKind.BLUE_HOUR, summary.activeInnerTintKind)
        assertEquals(listOf("Venus", "Jupiter"), summary.activePlanetNames)
        val pill = summary.bottomPill
        assertNotNull(pill)
        assertEquals(HomePhotoPillKind.PLANETS, pill!!.kind)
        assertTrue(pill.isActive)
        assertEquals(listOf("Venus", "Jupiter"), pill.planetNames)
        val next = summary.comingUpSoon
        assertNotNull(next)
        assertEquals(HomePhotoOpportunityKind.DARK_SKY, next!!.kind)
        assertEquals(33, next.deltaMinutes)
    }

    @Test
    fun goldenHourActiveWithActiveAlpenglow_putsAlpenglowInPillAndPinkHourInComingUpSoon() {
        val events = testDailyEvents(
            goldenIntervals = listOf(phase(18.0, 19.0)),
            pinkIntervals = listOf(phase(19.0, 19.35)),
            alpenglowIntervals = listOf(phase(18.5, 19.1)),
        )
        val summary = buildHomePhotoSummary(
            sunEvents = events,
            sunAltitudeDeg = 1.5,
            nightDurationHours = 0.0,
            moonIlluminationPercent = 0.0,
            astronomy = emptyAstronomy(),
            currentTime = timeAt(18, 40),
            atmosphericConditions = AtmosphericConditions.DEFAULT,
        )

        assertEquals(HomePhotoOpportunityKind.GOLDEN_HOUR, summary.activeInnerTintKind)
        assertNotNull(summary.bottomPill)
        assertEquals(HomePhotoPillKind.ALPENGLOW, summary.bottomPill!!.kind)
        assertTrue(summary.bottomPill!!.isActive)
        assertNotNull(summary.comingUpSoon)
        assertEquals(HomePhotoOpportunityKind.PINK_HOUR, summary.comingUpSoon!!.kind)
        assertEquals(20, summary.comingUpSoon!!.deltaMinutes)
    }

    @Test
    fun middayInactiveWithNoAlpenglow_surfacesMarqueeHighlightInDynamicPill() {
        val events = testDailyEvents(
            goldenIntervals = listOf(phase(18.5, 19.5)),
        )
        val mwWindow = MilkyWayEphemeris.MilkyWayWindow(
            startHour = 22.5,
            endHour = 2.0,
            durationHours = 3.5,
            peakHour = 0.25,
            peakAltitude = 30.0,
            peakAzimuth = 180.0,
            startAzimuth = 150.0,
            endAzimuth = 210.0,
            moonlessStartHour = 22.5,
            moonlessEndHour = 2.0,
            moonlessDurationHours = 3.5,
            quality = MilkyWayEphemeris.VisibilityQuality.PRIME,
            coreTiltAtPeakDeg = 40.0,
            archApexAtPeakDeg = 35.0,
            archShapeAtPeak = MilkyWayEphemeris.ArchShape.IDEAL_ARCH,
        )
        val summary = buildHomePhotoSummary(
            sunEvents = events,
            sunAltitudeDeg = 55.0,
            nightDurationHours = 6.0,
            moonIlluminationPercent = 0.0,
            astronomy = emptyAstronomy(milkyWayWindows = listOf(mwWindow)),
            currentTime = timeAt(14, 0),
            atmosphericConditions = AtmosphericConditions.DEFAULT,
        )

        assertNull(summary.activeInnerTintKind)
        assertEquals(HomePhotoOpportunityKind.GOLDEN_HOUR, summary.focus!!.kind)
        assertNotNull(summary.bottomPill)
        assertEquals(HomePhotoPillKind.MILKY_WAY, summary.bottomPill!!.kind)
        assertFalse(summary.bottomPill!!.isActive)
        assertNull(summary.comingUpSoon)
    }

    @Test
    fun lateNightAfterAllWindows_wrapsToEarliestMorningWindow() {
        val events = testDailyEvents(
            blueIntervals = listOf(phase(5.0, 5.5, SolarEphemeris.PhaseDirection.RISING)),
            goldenIntervals = listOf(phase(6.0, 7.0, SolarEphemeris.PhaseDirection.RISING)),
            alpenglowIntervals = listOf(phase(5.7, 6.2, SolarEphemeris.PhaseDirection.RISING)),
        )
        val summary = buildHomePhotoSummary(
            sunEvents = events,
            sunAltitudeDeg = -12.0,
            nightDurationHours = 0.0,
            moonIlluminationPercent = 0.0,
            astronomy = emptyAstronomy(),
            currentTime = timeAt(23, 30),
            atmosphericConditions = AtmosphericConditions.DEFAULT,
        )

        assertNull(summary.activeInnerTintKind)
        assertNotNull(summary.focus)
        assertFalse(summary.focus!!.isActive)
        assertTrue(summary.focus!!.isTomorrowApprox)
        assertEquals(HomePhotoOpportunityKind.BLUE_HOUR, summary.focus!!.kind)
        assertEquals(330, summary.focus!!.deltaMinutes)
        assertEquals(HomeAlpenglowState.DONE_TODAY, summary.alpenglow.state)
    }

    @Test
    fun lowMoonActiveState_requiresLiveMoonAltitudeWithinHorizonTo12Deg() {
        val settingWindow = PhotoAstronomyEngine.LowMoonWindow(
            isRising = false,
            startHour = 1.0,
            endHour = 2.0,
            durationHours = 1.0,
            horizonCrossingHour = 2.0,
            azimuthDeg = 285.0,
            lightOverlapLabel = null,
            isPureDaylight = false,
        )
        val astronomy = emptyAstronomy(lowMoonWindows = listOf(settingWindow))
        val events = testDailyEvents()

        // Moon genuinely at +6° inside the setting window -> ACTIVE
        val activeSummary = buildHomePhotoSummary(
            sunEvents = events,
            sunAltitudeDeg = -25.0,
            nightDurationHours = 6.0,
            moonIlluminationPercent = 75.0,
            astronomy = astronomy,
            currentTime = timeAt(1, 30),
            atmosphericConditions = AtmosphericConditions.DEFAULT,
            moonAltitudeDeg = 6.0,
        )
        assertEquals(HomePhotoOpportunityKind.LOW_MOON, activeSummary.activeInnerTintKind)
        assertTrue(activeSummary.focus!!.isActive)

        // Moon actually at +20° (e.g. during a date/location transition) -> MUST NOT be active
        val highMoonSummary = buildHomePhotoSummary(
            sunEvents = events,
            sunAltitudeDeg = -25.0,
            nightDurationHours = 6.0,
            moonIlluminationPercent = 75.0,
            astronomy = astronomy,
            currentTime = timeAt(1, 30),
            atmosphericConditions = AtmosphericConditions.DEFAULT,
            moonAltitudeDeg = 20.0,
        )
        assertFalse(highMoonSummary.activeInnerTintKind == HomePhotoOpportunityKind.LOW_MOON)
        assertFalse(highMoonSummary.focus?.let { it.kind == HomePhotoOpportunityKind.LOW_MOON && it.isActive } == true)

        // Moon actually at -20° (already set below horizon) -> MUST NOT be active
        val lowBelowHorizonSummary = buildHomePhotoSummary(
            sunEvents = events,
            sunAltitudeDeg = -25.0,
            nightDurationHours = 6.0,
            moonIlluminationPercent = 75.0,
            astronomy = astronomy,
            currentTime = timeAt(1, 30),
            atmosphericConditions = AtmosphericConditions.DEFAULT,
            moonAltitudeDeg = -20.0,
        )
        assertFalse(lowBelowHorizonSummary.activeInnerTintKind == HomePhotoOpportunityKind.LOW_MOON)
        assertFalse(lowBelowHorizonSummary.focus?.let { it.kind == HomePhotoOpportunityKind.LOW_MOON && it.isActive } == true)
    }
}

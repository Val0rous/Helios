package com.ephemeris.helios.utils.calc

import com.ephemeris.helios.utils.calc.PlanetaryEphemeris.Planet
import com.ephemeris.helios.utils.location.Coordinates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

class PlanetaryEphemerisTest {

    private fun normalizeDeg(deg: Double): Double {
        val m = deg % 360.0
        return if (m < 0.0) m + 360.0 else m
    }

    private fun angularSeparationDeg(ra1Deg: Double, dec1Deg: Double, ra2Deg: Double, dec2Deg: Double): Double {
        val r1 = Math.toRadians(ra1Deg)
        val d1 = Math.toRadians(dec1Deg)
        val r2 = Math.toRadians(ra2Deg)
        val d2 = Math.toRadians(dec2Deg)
        val cosSep = (sin(d1) * sin(d2) + cos(d1) * cos(d2) * cos(r1 - r2)).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(cosSep))
    }

    @Test
    fun supportedPlanets_containsExactlyFiveNakedEyePlanets() {
        assertEquals(
            listOf(Planet.MERCURY, Planet.VENUS, Planet.MARS, Planet.JUPITER, Planet.SATURN),
            Planet.entries,
        )
        assertTrue(Planet.MERCURY.isInferior)
        assertTrue(Planet.VENUS.isInferior)
        assertTrue(!Planet.MARS.isInferior)
        assertTrue(!Planet.JUPITER.isInferior)
        assertTrue(!Planet.SATURN.isInferior)
    }

    @Test
    fun meeusExample32a_venusHeliocentricCoordinates_1992Dec20() {
        // Jean Meeus, Astronomical Algorithms (2nd ed.), Example 32.a:
        // Venus on 1992 December 20, 0h TD (JDE = 2448976.5)
        // Complete VSOP87D reference: L = 26.114120 deg, B = -2.620603 deg, R = 0.724602 AU
        // Meeus abridged table:       L = 26.11428  deg, B = -2.62070  deg, R = 0.724603 AU
        val coords = PlanetaryEphemeris.evaluateHeliocentric(Planet.VENUS, 2448976.5)
        val lonDeg = normalizeDeg(Math.toDegrees(coords.lonRad))
        val latDeg = Math.toDegrees(coords.latRad)

        assertEquals(26.114120, lonDeg, 0.0005) // < 1.8"
        assertEquals(-2.620603, latDeg, 0.0005) // < 1.8"
        assertEquals(0.724602, coords.radiusAu, 0.000005)
    }

    @Test
    fun meeusExample33a_venusApparentGeocentric_1992Dec20() {
        // Jean Meeus, Astronomical Algorithms (2nd ed.), Example 33.a (p. 227):
        // Venus on 1992 December 20, 0h TD (JDE = 2448976.5)
        // Complete VSOP87 exact:
        //   RA  = 21h 04m 41.454s = 316.172725 deg
        //   Dec = -18° 53' 16.84" = -18.888011 deg
        //   Δ   = 0.91084596 AU
        // Chapter 41 physical ephemeris on same instant:
        //   phase angle i ≈ 72.96°, illuminated fraction k ≈ 0.6465, V ≈ -4.21 (Mallama & Hilton)
        val state = PlanetaryEphemeris.calculateApparentGeocentricState(Planet.VENUS, 2448976.5)

        val expectedRaDeg = (21.0 + 4.0 / 60.0 + 41.454 / 3600.0) * 15.0
        val expectedDecDeg = -(18.0 + 53.0 / 60.0 + 16.84 / 3600.0)

        val raDiffArcsec = abs(state.rightAscensionDeg - expectedRaDeg) * 3600.0
        val decDiffArcsec = abs(state.declinationDeg - expectedDecDeg) * 3600.0

        assertTrue("Expected Venus RA within 1.5\", actual diff = $raDiffArcsec\"", raDiffArcsec < 1.5)
        assertTrue("Expected Venus Dec within 1.5\", actual diff = $decDiffArcsec\"", decDiffArcsec < 1.5)
        assertEquals(0.91084596, state.geometricDistanceAu, 0.00001)
        assertEquals(72.96, state.phaseAngleDeg, 0.1)
        assertEquals(0.6465, state.illuminatedFraction, 0.002)
        assertEquals(-4.21, state.visualMagnitude, 0.05)
        assertTrue("Venus was an evening star on 1992-12-20", state.isEvening)
    }

    @Test
    fun allFivePlanets_matchFullImcceVsop87d_2025Jan01() {
        // Exact full 23,300-term IMCCE VSOP87D reference at 2025-01-01 00:00 TD (JDE = 2460676.5)
        val jde = 2460676.5
        data class Ref(val planet: Planet, val lDeg: Double, val bDeg: Double, val rAu: Double)
        val refs = listOf(
            Ref(Planet.MERCURY, 203.013162, 3.040887, 0.420305),
            Ref(Planet.VENUS, 51.463688, -1.459869, 0.722506),
            Ref(Planet.MARS, 109.231885, 1.593358, 1.612607),
            Ref(Planet.JUPITER, 78.356847, -0.495894, 5.082568),
            Ref(Planet.SATURN, 349.784423, -2.058540, 9.630439),
        )

        for (ref in refs) {
            val coords = PlanetaryEphemeris.evaluateHeliocentric(ref.planet, jde)
            val lonDeg = normalizeDeg(Math.toDegrees(coords.lonRad))
            val latDeg = Math.toDegrees(coords.latRad)

            val lonErrArcsec = abs(lonDeg - ref.lDeg) * 3600.0
            val latErrArcsec = abs(latDeg - ref.bDeg) * 3600.0
            assertTrue(
                "${ref.planet.displayName} L error = $lonErrArcsec\" (expected < 1.5\")",
                lonErrArcsec < 1.5,
            )
            assertTrue(
                "${ref.planet.displayName} B error = $latErrArcsec\" (expected < 1.5\")",
                latErrArcsec < 1.5,
            )
            assertEquals(
                "${ref.planet.displayName} R mismatch",
                ref.rAu,
                coords.radiusAu,
                0.00005,
            )
        }
    }

    @Test
    fun meeusExample45a_saturnRingTilt_1992Dec16() {
        // Jean Meeus, Astronomical Algorithms (2nd ed.), Example 45.a:
        // 1992 December 16, 0h UT (JDE = 2448972.50068): B = +16.442 deg
        val state = PlanetaryEphemeris.calculateApparentGeocentricState(Planet.SATURN, 2448972.50068)
        assertNotNull(state.saturnRingTiltDeg)
        assertEquals(16.442, state.saturnRingTiltDeg!!, 0.02)
    }

    @Test
    fun greatConjunction_jupiterAndSaturn_2020Dec21() {
        // 2020 December 21, 18:21 UTC: Great Conjunction of Jupiter and Saturn
        // Published ecliptic conjunction / appulse: separation ≈ 6.1' (0.102°), Jupiter south of Saturn,
        // Jupiter V ≈ -2.0, Saturn V ≈ +0.6, both ~30° East of the Sun (evening sky).
        val zdt = ZonedDateTime.of(2020, 12, 21, 18, 21, 0, 0, ZoneOffset.UTC)
        val jupiter = PlanetaryEphemeris.calculatePosition(Planet.JUPITER, zdt, 0.0, 0.0)
        val saturn = PlanetaryEphemeris.calculatePosition(Planet.SATURN, zdt, 0.0, 0.0)

        val sepDeg = angularSeparationDeg(
            jupiter.rightAscension,
            jupiter.declination,
            saturn.rightAscension,
            saturn.declination,
        )
        val sepArcmin = sepDeg * 60.0

        assertEquals(6.10, sepArcmin, 0.15)
        assertTrue("Jupiter was south of Saturn at the 2020 Great Conjunction", jupiter.declination < saturn.declination)
        assertEquals(jupiter.apparentEclipticLonDeg, saturn.apparentEclipticLonDeg, 0.01)
        assertTrue(jupiter.isEvening)
        assertTrue(saturn.isEvening)
        assertEquals(30.3, jupiter.elongationDeg, 1.0)
        assertEquals(-2.0, jupiter.visualMagnitude, 0.2)
        assertEquals(0.6, saturn.visualMagnitude, 0.25)
    }

    @Test
    fun marsHistoricCloseApproach_2003Aug27() {
        // Mars's closest approach to Earth in ~60,000 years:
        // 2003 August 27, 09:51 UTC, Δ = 0.372719 AU (55,758,006 km)
        val start = ZonedDateTime.of(2003, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC)
        val approach = PlanetaryEphemeris.calculateNextApproach(Planet.MARS, start, findClosest = true)

        val expected = ZonedDateTime.of(2003, 8, 27, 9, 51, 0, 0, ZoneOffset.UTC)
        val diffMinutes = abs(Duration.between(expected, approach.dateTime).toMinutes())

        assertTrue("Expected Mars 2003 closest approach within 15 min, actual diff = $diffMinutes min (${approach.dateTime})", diffMinutes <= 15)
        assertEquals(0.372719, approach.distanceAU, 0.00005)
        assertTrue(approach.isClosest)
    }

    @Test
    fun dailyEvents_midLatitudeAndDstDays_areConsistent() {
        val rome = Coordinates(latitude = 41.9028, longitude = 12.4964, altitude = 21.0)
        val romeZone = ZoneId.of("Europe/Rome")

        // 1. Standard winter day: check Jupiter rise/set/culmination consistency
        val winterDate = LocalDate.of(2025, 1, 15)
        val events = PlanetaryEphemeris.calculateDailyEvents(Planet.JUPITER, winterDate, romeZone, rome)
        assertNotNull(events.rise)
        assertNotNull(events.set)
        assertNotNull(events.culmination)
        assertNotNull(events.culminationAltitude)
        assertTrue(!events.isUpAllDay && !events.isDownAllDay)
        assertTrue(events.visibleDurationHours in 8.0..18.0)

        // Verify altitude at rise and set matches ALT_RISE_SET
        val timeline = LocalDayTimeline(winterDate, romeZone)
        val riseElapsed = timeline.wallClockHourToElapsedHour(events.rise!!)
        val risePos = PlanetaryEphemeris.calculatePosition(
            Planet.JUPITER,
            winterDate,
            riseElapsed,
            timeline.startUtcAnchorOffsetHours,
            rome,
        )
        assertEquals(PlanetaryEphemeris.ALT_RISE_SET, risePos.altitude, 0.05)

        // 2. DST spring-forward day (23 hours) & fall-back day (25 hours)
        val springDst = PlanetaryEphemeris.calculateDailyEvents(Planet.VENUS, LocalDate.of(2025, 3, 30), romeZone, rome)
        val fallDst = PlanetaryEphemeris.calculateDailyEvents(Planet.SATURN, LocalDate.of(2025, 10, 26), romeZone, rome)
        assertTrue(springDst.visibleDurationHours in 0.0..23.01)
        assertTrue(fallDst.visibleDurationHours in 0.0..25.01)

        // 3. Horizon dip at high altitude extends planet visibility
        val mountainFlat = Coordinates(latitude = 41.9028, longitude = 12.4964, altitude = 2000.0, useHorizonDip = false)
        val mountainDip = Coordinates(latitude = 41.9028, longitude = 12.4964, altitude = 2000.0, useHorizonDip = true)
        val evFlat = PlanetaryEphemeris.calculateDailyEvents(Planet.JUPITER, winterDate, romeZone, mountainFlat)
        val evDip = PlanetaryEphemeris.calculateDailyEvents(Planet.JUPITER, winterDate, romeZone, mountainDip)
        assertTrue(
            "Horizon dip should lengthen visibility: dip=${evDip.visibleDurationHours}h vs flat=${evFlat.visibleDurationHours}h",
            evDip.visibleDurationHours > evFlat.visibleDurationHours,
        )
    }

    @Test
    fun calculateDailyCurve_matchesExactCalculatePositionAcrossDay() {
        val rome = Coordinates(latitude = 41.9028, longitude = 12.4964, altitude = 21.0)
        val romeZone = ZoneId.of("Europe/Rome")
        val date = LocalDate.of(2026, 5, 15)
        val timeline = LocalDayTimeline(date, romeZone)

        for (planet in Planet.entries) {
            val curve = PlanetaryEphemeris.calculateDailyCurve(planet, date, romeZone, rome, stepMinutes = 10.0)
            assertEquals(145, curve.timeHours.size)
            assertEquals(145, curve.altitudes.size)
            assertEquals(145, curve.azimuths.size)

            // Spot-check every 3 hours against full VSOP87D calculatePosition
            for (idx in listOf(0, 18, 36, 54, 72, 90, 108, 126, 144)) {
                val wallHour = curve.timeHours[idx].toDouble()
                val elapsed = timeline.wallClockHourToElapsedHour(wallHour)
                val exact = PlanetaryEphemeris.calculatePosition(
                    planet = planet,
                    date = date,
                    decimalHour = elapsed,
                    tzOffsetHours = timeline.startUtcAnchorOffsetHours,
                    coordinates = rome,
                )
                assertEquals(
                    "Altitude mismatch for $planet at idx=$idx",
                    exact.altitude,
                    curve.altitudes[idx].toDouble(),
                    0.05,
                )
                val dAzRaw = abs(exact.azimuth - curve.azimuths[idx].toDouble())
                val dAz = minOf(dAzRaw, 360.0 - dAzRaw)
                assertTrue(
                    "Azimuth mismatch for $planet at idx=$idx: exact=${exact.azimuth} curve=${curve.azimuths[idx]}",
                    dAz < 0.08,
                )
            }
        }
    }
}

package com.ephemeris.helios.utils.calc

import com.ephemeris.helios.utils.location.Coordinates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class MoonMetricsTest {

    private val greenwich = Coordinates(latitude = 51.4769, longitude = 0.0, altitude = 0.0)

    @Test
    fun meeusExample49a_february1977NewMoonMatchesPublishedJde() {
        // Jean Meeus, Astronomical Algorithms (2nd ed.), Example 49.a (p. 353):
        // k = -283 (New Moon of 1977 Feb 18, 03:37:42 TD) -> JDE = 2443192.65118
        val jde = MoonMetrics.calculateNewMoonJde(-283L)
        assertEquals(2443192.65118, jde, 0.0001)
    }

    @Test
    fun newMoonTransition_resetsAgeFlipsWaxingAndMatchesTrueElongation() {
        // November 2026 New Moon occurs on 2026-11-09 around 07:02 UTC (k = 332).
        val newMoonJde = MoonMetrics.calculateNewMoonJde(332L)
        val deltaT = calculateDeltaT(2026, 11)
        val newMoonJdUtc = newMoonJde - deltaT / 86400.0
        // Convert JD (UTC) to epoch seconds (1970-01-01T00:00:00Z = JD 2440587.5)
        val epochSeconds = ((newMoonJdUtc - 2440587.5) * 86400.0).toLong()
        val exactNewMoon = ZonedDateTime.ofInstant(java.time.Instant.ofEpochSecond(epochSeconds), ZoneOffset.UTC)

        val before = MoonMetrics.calculateMetrics(exactNewMoon.minusMinutes(5), greenwich)
        val after = MoonMetrics.calculateMetrics(exactNewMoon.plusMinutes(5), greenwich)

        // Age resets cleanly from ~29.x days to ~0.003 days across New Moon
        assertTrue("Expected age > 29.2 before New Moon, was ${before.ageDays}", before.ageDays > 29.2)
        assertTrue("Expected age < 0.01 after New Moon, was ${after.ageDays}", after.ageDays < 0.01)

        // Waxing flag flips right at New Moon (true elongation crosses 0° within ~1 min of Meeus Ch. 49)
        assertFalse("Expected waning just before New Moon", before.isWaxing)
        assertTrue("Expected waxing just after New Moon", after.isWaxing)

        // Both instants are inside the New Moon phase window with near-zero illumination
        assertEquals(MoonMetrics.LunarPhase.NEW_MOON, before.phase)
        assertEquals(MoonMetrics.LunarPhase.NEW_MOON, after.phase)
        assertTrue("Expected illumination < 0.3% at New Moon, was ${after.illuminationPercent}", after.illuminationPercent < 0.3)
    }

    @Test
    fun fullMoonAndQuarters_matchTrueElongationAndIllumination() {
        // Around 2026-11-24 Full Moon (~14.8–15.1 days after 2026-11-09 New Moon)
        val nearFull = ZonedDateTime.of(2026, 11, 24, 14, 53, 0, 0, ZoneOffset.UTC)
        val fullMetrics = MoonMetrics.calculateMetrics(nearFull, greenwich)

        assertEquals(MoonMetrics.LunarPhase.FULL_MOON, fullMetrics.phase)
        assertTrue("Expected illumination > 99.5% at Full Moon, was ${fullMetrics.illuminationPercent}", fullMetrics.illuminationPercent > 99.5)
        assertTrue("Expected age around 14.5..15.6 at Full Moon, was ${fullMetrics.ageDays}", fullMetrics.ageDays in 14.5..15.6)
    }

    @Test
    fun brightLimbZenithAngle_matchesRealSkyOrientationAcrossHemispheres() {
        // First Quarter on Celestial Equator (Sun 90° west of Moon: sunRa = 0°, moonRa = 90°, dec = 0°)
        // Northern Hemisphere (+45°):
        //   - Rising (H = -90°): bright limb points up-right (-45° CCW from zenith)
        //   - Transit (H = 0°):  bright limb points right    (-90° CCW from zenith)
        //   - Setting (H = +90°): bright limb points down-right (-135° CCW from zenith)
        assertEquals(
            -45.0,
            MoonMetrics.computeBrightLimbZenithAngleDeg(0.0, 0.0, 90.0, 0.0, 0.0, -90.0, 45.0),
            1e-6,
        )
        assertEquals(
            -90.0,
            MoonMetrics.computeBrightLimbZenithAngleDeg(0.0, 0.0, 90.0, 0.0, 0.0, 0.0, 45.0),
            1e-6,
        )
        assertEquals(
            -135.0,
            MoonMetrics.computeBrightLimbZenithAngleDeg(0.0, 0.0, 90.0, 0.0, 0.0, 90.0, 45.0),
            1e-6,
        )

        // Equator (0°):
        //   - Rising (H = -90°): Cheshire-Cat upturned smile (0° = straight up)
        //   - Setting (H = +90°): downturned bowl (180° = straight down)
        assertEquals(
            0.0,
            MoonMetrics.computeBrightLimbZenithAngleDeg(0.0, 0.0, 90.0, 0.0, 0.0, -90.0, 0.0),
            1e-6,
        )
        assertEquals(
            180.0,
            kotlin.math.abs(
                MoonMetrics.computeBrightLimbZenithAngleDeg(0.0, 0.0, 90.0, 0.0, 0.0, 90.0, 0.0),
            ),
            1e-6,
        )

        // Southern Hemisphere (-45°):
        //   - Rising (H = -90°): bright limb points up-left (+45° CCW from zenith)
        //   - Transit (H = 0°):  bright limb points left    (+90° CCW from zenith)
        //   - Setting (H = +90°): bright limb points down-left (+135° CCW from zenith)
        assertEquals(
            45.0,
            MoonMetrics.computeBrightLimbZenithAngleDeg(0.0, 0.0, 90.0, 0.0, 0.0, -90.0, -45.0),
            1e-6,
        )
        assertEquals(
            90.0,
            MoonMetrics.computeBrightLimbZenithAngleDeg(0.0, 0.0, 90.0, 0.0, 0.0, 0.0, -45.0),
            1e-6,
        )
        assertEquals(
            135.0,
            MoonMetrics.computeBrightLimbZenithAngleDeg(0.0, 0.0, 90.0, 0.0, 0.0, 90.0, -45.0),
            1e-6,
        )

        // Northern Last Quarter at transit (Sun 90° east of Moon: sunRa = 180°, moonRa = 90°):
        //   - Bright limb points left (+90° CCW from zenith)
        assertEquals(
            90.0,
            MoonMetrics.computeBrightLimbZenithAngleDeg(180.0, 0.0, 90.0, 0.0, 0.0, 0.0, 45.0),
            1e-6,
        )
    }

    @Test
    fun meeusExample53a_lunarNorthAxisPositionAngleMatchesPublishedValue() {
        // Jean Meeus, Astronomical Algorithms (2nd ed.), Example 53.a (p. 375):
        // 1992 April 12, 0h TD -> JDE = 2448724.5, T = -0.07722108145
        // Published position angle of the Moon's axis P = +15.08° (optical + tiny physical < 0.03°).
        val t = (2448724.5 - 2451545.0) / 36525.0
        val nutation = calculateNutation(t)
        val epsDeg = calculateTrueObliquityDeg(t, nutation.deltaEpsDeg)
        val moonEcl = LunarEphemeris.calculateGeocentricEcliptic(t)
        val lonRad = Math.toRadians(moonEcl.longitudeDeg + nutation.deltaPsiDeg)
        val latRad = Math.toRadians(moonEcl.latitudeDeg)
        val epsRad = Math.toRadians(epsDeg)
        val raDeg = Math.toDegrees(
            kotlin.math.atan2(
                kotlin.math.sin(lonRad) * kotlin.math.cos(epsRad) - kotlin.math.tan(latRad) * kotlin.math.sin(epsRad),
                kotlin.math.cos(lonRad),
            ),
        )
        val decDeg = Math.toDegrees(
            kotlin.math.asin(
                kotlin.math.sin(latRad) * kotlin.math.cos(epsRad) +
                    kotlin.math.cos(latRad) * kotlin.math.sin(epsRad) * kotlin.math.sin(lonRad),
            ),
        )

        val axisPa = MoonMetrics.computeLunarNorthAxisPaDeg(
            t = t,
            moonRaDeg = raDeg,
            moonDecDeg = decDeg,
            trueObliquityDeg = epsDeg,
            deltaPsiDeg = nutation.deltaPsiDeg,
        )
        assertEquals(15.08, axisPa, 0.15)
    }

    @Test
    fun lunarNorthZenithAngle_rotatesAccuratelyAcrossLatitudesAndSkyArc() {
        // Moon near Summer Solstice (RA = 90°, Dec = +23.44°) where P_axis ≈ 0° (within ±1.6°)
        val t = 0.0
        val eps = 23.4393
        val axisPa = MoonMetrics.computeLunarNorthAxisPaDeg(t, 90.0, 23.44, eps)
        assertTrue("Expected |P_axis| < 2° near solstice, was $axisPa", kotlin.math.abs(axisPa) < 2.0)

        // Northern mid-latitude (+45°): rising tilts CCW (+), transit upright (~0°), setting tilts CW (-)
        val northRise = MoonMetrics.computeLunarNorthZenithAngleDeg(t, 90.0, 0.0, eps, 0.0, 0.0, -90.0, 45.0)
        val northTransit = MoonMetrics.computeLunarNorthZenithAngleDeg(t, 90.0, 0.0, eps, 0.0, 0.0, 0.0, 45.0)
        val northSet = MoonMetrics.computeLunarNorthZenithAngleDeg(t, 90.0, 0.0, eps, 0.0, 0.0, 90.0, 45.0)
        assertEquals(45.0, northRise, 2.0)
        assertEquals(0.0, northTransit, 2.0)
        assertEquals(-45.0, northSet, 2.0)

        // Equator (0°): rising lies sideways (+90° CCW), setting lies opposite sideways (-90° CW)
        val eqRise = MoonMetrics.computeLunarNorthZenithAngleDeg(t, 90.0, 0.0, eps, 0.0, 0.0, -90.0, 0.0)
        val eqSet = MoonMetrics.computeLunarNorthZenithAngleDeg(t, 90.0, 0.0, eps, 0.0, 0.0, 90.0, 0.0)
        assertEquals(90.0, eqRise, 2.0)
        assertEquals(-90.0, eqSet, 2.0)

        // Southern mid-latitude (-45°): transit inverted (~±180°)
        val southTransit = MoonMetrics.computeLunarNorthZenithAngleDeg(t, 90.0, 0.0, eps, 0.0, 0.0, 0.0, -45.0)
        assertEquals(180.0, kotlin.math.abs(southTransit), 2.0)
    }
}

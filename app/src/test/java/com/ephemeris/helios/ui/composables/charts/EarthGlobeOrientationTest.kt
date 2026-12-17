package com.ephemeris.helios.ui.composables.charts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.math.sqrt

class EarthGlobeOrientationTest {

    @Test
    fun utcSpin_centersPrimeMeridianAtNoonUtcAndRotatesWestToEast() {
        val noonUtc = ZonedDateTime.of(2026, 6, 21, 12, 0, 0, 0, ZoneOffset.UTC)
        val eveningUtc = ZonedDateTime.of(2026, 6, 21, 18, 0, 0, 0, ZoneOffset.UTC)
        val morningUtc = ZonedDateTime.of(2026, 6, 21, 6, 0, 0, 0, ZoneOffset.UTC)
        val midnightUtc = ZonedDateTime.of(2026, 6, 21, 0, 0, 0, 0, ZoneOffset.UTC)

        assertEquals(0.0, computeEarthGlobeOrientation(noonUtc).centralLongitudeDeg, 1e-6)
        assertEquals(-90.0, computeEarthGlobeOrientation(eveningUtc).centralLongitudeDeg, 1e-6)
        assertEquals(90.0, computeEarthGlobeOrientation(morningUtc).centralLongitudeDeg, 1e-6)
        assertEquals(180.0, computeEarthGlobeOrientation(midnightUtc).centralLongitudeDeg, 1e-6)
    }

    @Test
    fun utcSpin_isTimezoneInvariantForSameInstant() {
        val utc = ZonedDateTime.of(2026, 7, 4, 15, 30, 0, 0, ZoneOffset.UTC)
        val tokyo = utc.withZoneSameInstant(ZoneOffset.ofHours(9))
        val newYork = utc.withZoneSameInstant(ZoneOffset.ofHours(-4))

        val oUtc = computeEarthGlobeOrientation(utc)
        val oTokyo = computeEarthGlobeOrientation(tokyo)
        val oNy = computeEarthGlobeOrientation(newYork)

        assertEquals(oUtc.centralLongitudeDeg, oTokyo.centralLongitudeDeg, 1e-9)
        assertEquals(oUtc.centralLongitudeDeg, oNy.centralLongitudeDeg, 1e-9)
        assertEquals(oUtc.inPlaneTiltDeg, oTokyo.inPlaneTiltDeg, 1e-9)
        assertEquals(oUtc.inPlaneTiltDeg, oNy.inPlaneTiltDeg, 1e-9)
    }

    @Test
    fun seasonalAxialTilt_tracksSolsticesAndEquinoxesAccurately() {
        // 2026 seasons (UTC) in the Sun-facing (subsolar / DSCOVR EPIC) frame:
        // March Equinox: Mar 20, 14:46 UTC -> solarLon ~ 0°   (equator centered, North Pole leans +23.44° right)
        // June Solstice: Jun 21, 08:24 UTC -> solarLon ~ 90°  (North Pole / Arctic nods +23.44° toward viewer)
        // Sept Equinox:  Sep 23, 00:05 UTC -> solarLon ~ 180° (equator centered, North Pole leans -23.44° left)
        // Dec Solstice:  Dec 21, 20:50 UTC -> solarLon ~ 270° (South Pole / Antarctica nods +23.44° toward viewer)
        val marchEq = computeEarthGlobeOrientation(ZonedDateTime.of(2026, 3, 20, 14, 46, 0, 0, ZoneOffset.UTC))
        val juneSol = computeEarthGlobeOrientation(ZonedDateTime.of(2026, 6, 21, 8, 24, 0, 0, ZoneOffset.UTC))
        val septEq = computeEarthGlobeOrientation(ZonedDateTime.of(2026, 9, 23, 0, 5, 0, 0, ZoneOffset.UTC))
        val decSol = computeEarthGlobeOrientation(ZonedDateTime.of(2026, 12, 21, 20, 50, 0, 0, ZoneOffset.UTC))

        // Unit-length North Pole vector invariant
        listOf(marchEq, juneSol, septEq, decSol).forEach { o ->
            val len = sqrt(
                o.northPoleX * o.northPoleX +
                    o.northPoleY * o.northPoleY +
                    o.northPoleZ * o.northPoleZ,
            )
            assertEquals(1.0, len, 1e-9)
        }

        // March Equinox: equator centered (nz ≈ 0), leaning +23.44° CW
        assertEquals(EARTH_OBLIQUITY_DEG, marchEq.inPlaneTiltDeg, 0.25)
        assertEquals(0.0, marchEq.northPoleZ, 0.01)

        // June Solstice: upright left/right, North Pole / Arctic tilted toward Sun/viewer (+Z)
        assertEquals(0.0, juneSol.inPlaneTiltDeg, 0.25)
        assertTrue("June Solstice North Pole should tilt toward Sun/viewer", juneSol.northPoleZ > 0.39)

        // September Equinox: equator centered (nz ≈ 0), leaning -23.44° CCW
        assertEquals(-EARTH_OBLIQUITY_DEG, septEq.inPlaneTiltDeg, 0.25)
        assertEquals(0.0, septEq.northPoleZ, 0.01)

        // December Solstice: upright left/right, South Pole / Antarctica tilted toward Sun/viewer (-Z)
        assertEquals(0.0, decSol.inPlaneTiltDeg, 0.25)
        assertTrue("December Solstice South Pole / Antarctica should tilt toward Sun/viewer", decSol.northPoleZ < -0.39)
    }
}

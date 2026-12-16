package com.ephemeris.helios.utils.calc

import com.ephemeris.helios.utils.calc.EclipseEphemeris.EclipseFilter
import com.ephemeris.helios.utils.calc.EclipseEphemeris.EclipseKind
import com.ephemeris.helios.utils.calc.EclipseEphemeris.InstantEclipseState
import com.ephemeris.helios.utils.calc.EclipseEphemeris.LocalEclipseEvent
import com.ephemeris.helios.utils.calc.EclipseEphemeris.LocalVisibility
import com.ephemeris.helios.utils.calc.EclipseEphemeris.LunarEclipsePhase
import com.ephemeris.helios.utils.calc.EclipseEphemeris.LunarEclipseType
import com.ephemeris.helios.utils.calc.EclipseEphemeris.SolarEclipsePhase
import com.ephemeris.helios.utils.calc.EclipseEphemeris.SolarEclipseType
import com.ephemeris.helios.utils.location.Coordinates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.math.abs

/**
 * NASA Five Millennium Canon / GSFC reference verification for [EclipseEphemeris].
 *
 * Reference values are taken directly from NASA GSFC (Fred Espenak & Jean Meeus) Besselian
 * Element pages and Five Millennium Canon of Solar & Lunar Eclipses. Note that NASA's published
 * UT times use Canon projected ΔT (~70.3–75.0 s for 2023–2026), whereas Helios uses actual IERS
 * ΔT (~69.2 s for 2020–2028); Terrestrial Dynamical Time (TD / TT) is ΔT-independent and is
 * checked directly alongside ΔT-adjusted UT contacts.
 */
class EclipseEphemerisTest {

    private val dallas = Coordinates(latitude = 32.77912, longitude = -96.80028, altitude = 131.0)
    private val rome = Coordinates(latitude = 41.9028, longitude = 12.4964, altitude = 21.0)
    private val tokyo = Coordinates(latitude = 35.6762, longitude = 139.6503, altitude = 40.0)
    private val mumbai = Coordinates(latitude = 19.0760, longitude = 72.8777, altitude = 14.0)

    private fun jdTtToIsoInstant(jdTt: Double): Instant {
        val millis = Math.round((jdTt - 2_440_587.5) * 86_400_000.0)
        return Instant.ofEpochMilli(millis)
    }

    private fun diffSeconds(actual: Instant, expectedIso: String): Double {
        val expected = Instant.parse(expectedIso)
        return Duration.between(expected, actual).toMillis() / 1000.0
    }

    // =========================================================================
    // 1. NASA GSFC Global Solar Eclipse Benchmarks (Total, Hybrid, Annular, Partial)
    // =========================================================================

    @Test
    fun nasa2024Apr08_totalSolarEclipse_globalCircumstances() {
        // NASA GSFC Besselian Elements (ΔT = 70.6 s):
        //   Greatest Eclipse TD = 18:18:29.0  (UT = 18:17:18.3 at ΔT=70.6s, ~18:17:19.8 at ΔT=69.2s)
        //   Gamma = +0.3431, Magnitude = 1.0566, Lat = +25.29°, Lng = -104.13°
        //   Central Duration = 4m 28.1s (268.1 s), Path Width = 197.5 km, Lunation = 300
        //   Global contacts (NASA ΔT=70.6s): P1=15:42:09, U1=16:38:47, U4=19:55:32, P4=20:52:16
        val e = EclipseEphemeris.computeGlobalSolarEclipseNear(LocalDate.of(2024, 4, 8))
        assertNotNull(e)
        e!!

        val tdDiffSec = diffSeconds(jdTtToIsoInstant(e.greatestEclipseJdTt), "2024-04-08T18:18:29Z")
        val utDiffSec = diffSeconds(e.greatestEclipseUtc, "2024-04-08T18:17:19.8Z")
        println(
            "2024-04-08 Total Solar: type=${e.type}, TD_err=${"%.2f".format(tdDiffSec)}s, " +
                "UT_err=${"%.2f".format(utDiffSec)}s, gamma=${"%.4f".format(e.gamma)}, " +
                "mag=${"%.4f".format(e.magnitude)}, lat=${"%.3f".format(e.greatestEclipseLatDeg)}, " +
                "lng=${"%.3f".format(e.greatestEclipseLngDeg)}, dur=${"%.1f".format(e.centralDurationSeconds)}s, " +
                "width=${"%.1f".format(e.pathWidthKm)}km, lun=${e.lunationNumber}, " +
                "P1=${e.p1Utc}, U1=${e.u1Utc}, U4=${e.u4Utc}, P4=${e.p4Utc}",
        )

        assertEquals(SolarEclipseType.TOTAL, e.type)
        assertEquals(300, e.lunationNumber)
        assertTrue("TD error ${tdDiffSec}s too large", abs(tdDiffSec) < 15.0)
        assertTrue("UT error ${utDiffSec}s too large", abs(utDiffSec) < 15.0)
        assertEquals(0.3431, e.gamma, 0.0015)
        assertEquals(1.0566, e.magnitude, 0.001)
        assertEquals(1.0, e.obscuration, 1e-6)
        assertEquals(25.29, e.greatestEclipseLatDeg, 0.15)
        assertEquals(-104.13, e.greatestEclipseLngDeg, 0.15)
        assertEquals(268.1, e.centralDurationSeconds, 3.0)
        assertEquals(197.5, e.pathWidthKm, 6.0)

        assertNotNull(e.p1Utc)
        assertNotNull(e.u1Utc)
        assertNotNull(e.u4Utc)
        assertNotNull(e.p4Utc)
        assertTrue("P1 err", abs(diffSeconds(e.p1Utc!!, "2024-04-08T15:42:10Z")) < 20.0)
        assertTrue("U1 err", abs(diffSeconds(e.u1Utc!!, "2024-04-08T16:38:48Z")) < 20.0)
        assertTrue("U4 err", abs(diffSeconds(e.u4Utc!!, "2024-04-08T19:55:33Z")) < 20.0)
        assertTrue("P4 err", abs(diffSeconds(e.p4Utc!!, "2024-04-08T20:52:17Z")) < 20.0)
    }

    @Test
    fun nasa2026Aug12_totalSolarEclipse_globalCircumstances() {
        // NASA GSFC:
        //   Greatest Eclipse TD = 17:47:05.2, Gamma = +0.8978, Magnitude = 1.0386
        //   Lat = +65.225°, Lng = -25.228°, Duration = 2m 18.2s (138.2 s), Width = 294.0 km, Lunation = 329
        val e = EclipseEphemeris.computeGlobalSolarEclipseNear(LocalDate.of(2026, 8, 12))
        assertNotNull(e)
        e!!

        val tdDiffSec = diffSeconds(jdTtToIsoInstant(e.greatestEclipseJdTt), "2026-08-12T17:47:05.2Z")
        println(
            "2026-08-12 Total Solar: type=${e.type}, TD_err=${"%.2f".format(tdDiffSec)}s, " +
                "gamma=${"%.4f".format(e.gamma)}, mag=${"%.4f".format(e.magnitude)}, " +
                "lat=${"%.3f".format(e.greatestEclipseLatDeg)}, lng=${"%.3f".format(e.greatestEclipseLngDeg)}, " +
                "dur=${"%.1f".format(e.centralDurationSeconds)}s, width=${"%.1f".format(e.pathWidthKm)}km",
        )

        assertEquals(SolarEclipseType.TOTAL, e.type)
        assertEquals(329, e.lunationNumber)
        assertTrue("TD error ${tdDiffSec}s too large", abs(tdDiffSec) < 15.0)
        assertEquals(0.8978, e.gamma, 0.0015)
        assertEquals(1.0386, e.magnitude, 0.001)
        assertEquals(65.225, e.greatestEclipseLatDeg, 0.25)
        assertEquals(-25.228, e.greatestEclipseLngDeg, 0.40)
        assertEquals(138.2, e.centralDurationSeconds, 3.0)
        assertEquals(294.0, e.pathWidthKm, 12.0)
    }

    @Test
    fun nasa2023Apr20_hybridSolarEclipse_globalCircumstances() {
        // NASA GSFC:
        //   Greatest Eclipse TD = 04:17:55.1, Gamma = -0.3952, Magnitude = 1.0132
        //   Lat = -9.6°, Lng = +125.8°, Duration = 1m 16s (76 s), Width = 49.0 km, Lunation = 288
        val e = EclipseEphemeris.computeGlobalSolarEclipseNear(LocalDate.of(2023, 4, 20))
        assertNotNull(e)
        e!!

        val tdDiffSec = diffSeconds(jdTtToIsoInstant(e.greatestEclipseJdTt), "2023-04-20T04:17:55.1Z")
        println(
            "2023-04-20 Hybrid Solar: type=${e.type}, TD_err=${"%.2f".format(tdDiffSec)}s, " +
                "gamma=${"%.4f".format(e.gamma)}, mag=${"%.4f".format(e.magnitude)}, " +
                "lat=${"%.3f".format(e.greatestEclipseLatDeg)}, lng=${"%.3f".format(e.greatestEclipseLngDeg)}, " +
                "dur=${"%.1f".format(e.centralDurationSeconds)}s, width=${"%.1f".format(e.pathWidthKm)}km",
        )

        assertEquals(SolarEclipseType.HYBRID, e.type)
        assertEquals(288, e.lunationNumber)
        assertTrue("TD error ${tdDiffSec}s too large", abs(tdDiffSec) < 5.0)
        assertEquals(-0.3952, e.gamma, 0.0015)
        assertEquals(1.0132, e.magnitude, 0.001)
        assertEquals(-9.6, e.greatestEclipseLatDeg, 0.2)
        assertEquals(125.8, e.greatestEclipseLngDeg, 0.2)
        assertEquals(76.0, e.centralDurationSeconds, 3.0)
        assertEquals(49.0, e.pathWidthKm, 5.0)
    }

    @Test
    fun nasa2023Oct14_annularSolarEclipse_globalCircumstances() {
        // NASA GSFC:
        //   Greatest Eclipse TD = 18:00:39.9, Gamma = +0.3754, Magnitude = 0.9520
        //   Lat = +11.37°, Lng = -83.10°, Duration = 5m 17.2s (317.2 s), Width = 187.4 km, Lunation = 294
        val e = EclipseEphemeris.computeGlobalSolarEclipseNear(LocalDate.of(2023, 10, 14))
        assertNotNull(e)
        e!!

        val tdDiffSec = diffSeconds(jdTtToIsoInstant(e.greatestEclipseJdTt), "2023-10-14T18:00:39.9Z")
        println(
            "2023-10-14 Annular Solar: type=${e.type}, TD_err=${"%.2f".format(tdDiffSec)}s, " +
                "gamma=${"%.4f".format(e.gamma)}, mag=${"%.4f".format(e.magnitude)}, " +
                "lat=${"%.3f".format(e.greatestEclipseLatDeg)}, lng=${"%.3f".format(e.greatestEclipseLngDeg)}, " +
                "dur=${"%.1f".format(e.centralDurationSeconds)}s, width=${"%.1f".format(e.pathWidthKm)}km",
        )

        assertEquals(SolarEclipseType.ANNULAR, e.type)
        assertEquals(294, e.lunationNumber)
        assertTrue("TD error ${tdDiffSec}s too large", abs(tdDiffSec) < 15.0)
        assertEquals(0.3754, e.gamma, 0.0015)
        assertEquals(0.9520, e.magnitude, 0.001)
        assertEquals(0.9520 * 0.9520, e.obscuration, 0.003)
        assertEquals(11.37, e.greatestEclipseLatDeg, 0.2)
        assertEquals(-83.10, e.greatestEclipseLngDeg, 0.2)
        assertEquals(317.2, e.centralDurationSeconds, 3.0)
        assertEquals(187.4, e.pathWidthKm, 6.0)
    }

    @Test
    fun nasa2025Mar29_partialSolarEclipse_globalCircumstances() {
        // NASA GSFC:
        //   Greatest Eclipse TD = 10:48:35.7, Gamma = +1.0404, Magnitude = 0.9378
        //   Lat = +61.1°, Lng = -77.1°, Lunation = 312
        val e = EclipseEphemeris.computeGlobalSolarEclipseNear(LocalDate.of(2025, 3, 29))
        assertNotNull(e)
        e!!

        val tdDiffSec = diffSeconds(jdTtToIsoInstant(e.greatestEclipseJdTt), "2025-03-29T10:48:35.7Z")
        println(
            "2025-03-29 Partial Solar: type=${e.type}, TD_err=${"%.2f".format(tdDiffSec)}s, " +
                "gamma=${"%.4f".format(e.gamma)}, mag=${"%.4f".format(e.magnitude)}, " +
                "lat=${"%.3f".format(e.greatestEclipseLatDeg)}, lng=${"%.3f".format(e.greatestEclipseLngDeg)}",
        )

        assertEquals(SolarEclipseType.PARTIAL, e.type)
        assertEquals(312, e.lunationNumber)
        assertTrue("TD error ${tdDiffSec}s too large", abs(tdDiffSec) < 18.0)
        assertEquals(1.0404, e.gamma, 0.0015)
        assertEquals(0.9378, e.magnitude, 0.003)
        assertEquals(61.1, e.greatestEclipseLatDeg, 0.4)
        assertEquals(-77.1, e.greatestEclipseLngDeg, 0.6)
        assertEquals(0.0, e.centralDurationSeconds, 1e-6)
        assertNull(e.u1Utc)
        assertNull(e.u4Utc)
    }

    // =========================================================================
    // 2. Local Solar Eclipse Contacts & Horizon Visibility
    // =========================================================================

    @Test
    fun localSolar2024Apr08_dallasTx_matchesNasaContacts() {
        // NASA / TimeAndDate reference for Dallas, TX (32.77912° N, 96.80028° W, elev 131 m):
        //   C1  = 17:23:18 UTC
        //   C2  = 18:40:43 UTC
        //   Max = 18:42:39 UTC (Sun alt ≈ 64.6°, az ≈ 188.0°, mag ≈ 1.056)
        //   C3  = 18:44:34 UTC (totality duration ≈ 231 s = 3m 51s)
        //   C4  = 20:02:41 UTC
        val event = EclipseEphemeris.findEclipseOnDate(
            date = LocalDate.of(2024, 4, 8),
            zoneId = ZoneId.of("America/Chicago"),
            coordinates = dallas,
        )
        assertTrue(event is LocalEclipseEvent.Solar)
        val local = (event as LocalEclipseEvent.Solar).details

        val c1 = local.c1!!
        val c2 = local.c2!!
        val maxContact = local.maxEclipse!!
        val c3 = local.c3!!
        val c4 = local.c4!!

        val c1Err = diffSeconds(c1.instantUtc, "2024-04-08T17:23:18Z")
        val c2Err = diffSeconds(c2.instantUtc, "2024-04-08T18:40:43Z")
        val maxErr = diffSeconds(maxContact.instantUtc, "2024-04-08T18:42:39Z")
        val c3Err = diffSeconds(c3.instantUtc, "2024-04-08T18:44:34Z")
        val c4Err = diffSeconds(c4.instantUtc, "2024-04-08T20:02:41Z")
        println(
            "Dallas 2024-04-08: type=${local.localType}, vis=${local.visibility}, " +
                "C1_err=${"%.2f".format(c1Err)}s, C2_err=${"%.2f".format(c2Err)}s, " +
                "Max_err=${"%.2f".format(maxErr)}s, C3_err=${"%.2f".format(c3Err)}s, " +
                "C4_err=${"%.2f".format(c4Err)}s, dur=${"%.1f".format(local.centralDurationSeconds)}s, " +
                "mag=${"%.4f".format(local.maxMagnitude)}, alt=${"%.2f".format(maxContact.altitudeDeg)}, " +
                "az=${"%.2f".format(maxContact.azimuthDeg)}",
        )

        assertEquals(SolarEclipseType.TOTAL, local.localType)
        assertEquals(LocalVisibility.FULL_VISIBILITY, local.visibility)
        assertTrue("C1 err ${c1Err}s", abs(c1Err) < 12.0)
        assertTrue("C2 err ${c2Err}s", abs(c2Err) < 12.0)
        assertTrue("Max err ${maxErr}s", abs(maxErr) < 12.0)
        assertTrue("C3 err ${c3Err}s", abs(c3Err) < 12.0)
        assertTrue("C4 err ${c4Err}s", abs(c4Err) < 12.0)
        assertEquals(231.0, local.centralDurationSeconds, 5.0)
        assertEquals(1.056, local.maxMagnitude, 0.005)
        assertEquals(1.0, local.maxObscuration, 1e-6)
        assertEquals(64.6, maxContact.altitudeDeg, 0.3)
        assertEquals(188.0, maxContact.azimuthDeg, 0.5)
    }

    @Test
    fun localSolar2026Aug12_romeItaly_partialVisibilityAtSunset() {
        // In Rome on 2026 Aug 12, the solar eclipse begins around ~17:45 UTC (19:45 CEST)
        // and the Sun sets around ~18:10 UTC (20:10 CEST) before maximum eclipse finishes,
        // making it a classic sunset-truncated PARTIAL_VISIBILITY partial solar eclipse.
        val event = EclipseEphemeris.findEclipseOnDate(
            date = LocalDate.of(2026, 8, 12),
            zoneId = ZoneId.of("Europe/Rome"),
            coordinates = rome,
        )
        assertTrue(event is LocalEclipseEvent.Solar)
        val local = (event as LocalEclipseEvent.Solar).details
        println(
            "Rome 2026-08-12: localType=${local.localType}, vis=${local.visibility}, " +
                "C1=${local.c1?.instantUtc} (alt=${"%.2f".format(local.c1?.altitudeDeg)}), " +
                "Max=${local.maxEclipse?.instantUtc} (alt=${"%.2f".format(local.maxEclipse?.altitudeDeg)}), " +
                "C4=${local.c4?.instantUtc} (alt=${"%.2f".format(local.c4?.altitudeDeg)}), " +
                "visMag=${"%.3f".format(local.visibleMaxMagnitude)}, geoMag=${"%.3f".format(local.maxMagnitude)}",
        )

        assertEquals(SolarEclipseType.PARTIAL, local.localType)
        assertEquals(LocalVisibility.PARTIAL_VISIBILITY, local.visibility)
        assertTrue(local.c1!!.isAboveHorizon)
        assertFalse(local.c4!!.isAboveHorizon)
        assertTrue(local.visibleMaxMagnitude > 0.35)
        assertTrue(local.visibleMaxMagnitude < local.maxMagnitude)
    }

    @Test
    fun localSolar2024Apr08_tokyoJapan_notVisible() {
        val visibleOnly = EclipseEphemeris.findEclipseOnDate(
            date = LocalDate.of(2024, 4, 8),
            zoneId = ZoneOffset.UTC,
            coordinates = tokyo,
            includeNotLocallyVisible = false,
        )
        assertNull(visibleOnly)

        val globalIncluded = EclipseEphemeris.findEclipseOnDate(
            date = LocalDate.of(2024, 4, 8),
            zoneId = ZoneOffset.UTC,
            coordinates = tokyo,
            includeNotLocallyVisible = true,
        )
        assertNotNull(globalIncluded)
        assertEquals(LocalVisibility.NONE, globalIncluded!!.visibility)
    }

    // =========================================================================
    // 3. NASA GSFC Global Lunar Eclipse Benchmarks (Total, Partial, Penumbral)
    // =========================================================================

    @Test
    fun nasa2025Mar14_totalLunarEclipse_globalCircumstances() {
        // NASA GSFC (ΔT = 75 s):
        //   Greatest Eclipse TD = 06:59:56.2  (UT = 06:58:41.7 at ΔT=75s, ~06:58:47.0 at ΔT=69.2s)
        //   Gamma = +0.3484, PenMag = 2.2595, UmbMag = 1.1784
        //   P.Radius = 1.1899°, U.Radius = 0.6537°, Axis = 0.3171°
        //   Durations: Penumbral = 06h 02m 37s (21757 s), Umbral = 03h 38m 15s (13095 s), Total = 01h 05m 24s (3924 s)
        //   Contacts (adjusted by +5.8s from NASA ΔT=75s to IERS ΔT=69.2s):
        //     P1=03:57:30, U1=05:09:39, U2=06:26:05, U3=07:31:29, U4=08:47:54, P4=10:00:07
        val e = EclipseEphemeris.computeGlobalLunarEclipseNear(LocalDate.of(2025, 3, 14))
        assertNotNull(e)
        e!!

        val tdDiffSec = diffSeconds(jdTtToIsoInstant(e.greatestEclipseJdTt), "2025-03-14T06:59:56.2Z")
        val p1Err = diffSeconds(e.p1Utc, "2025-03-14T03:57:30Z")
        val u1Err = diffSeconds(e.u1Utc!!, "2025-03-14T05:09:39Z")
        val u2Err = diffSeconds(e.u2Utc!!, "2025-03-14T06:26:05Z")
        val u3Err = diffSeconds(e.u3Utc!!, "2025-03-14T07:31:29Z")
        val u4Err = diffSeconds(e.u4Utc!!, "2025-03-14T08:47:54Z")
        val p4Err = diffSeconds(e.p4Utc, "2025-03-14T10:00:07Z")
        println(
            "2025-03-14 Total Lunar: TD_err=${"%.2f".format(tdDiffSec)}s, gamma=${"%.4f".format(e.gamma)}, " +
                "penMag=${"%.4f".format(e.penumbralMagnitude)}, umbMag=${"%.4f".format(e.umbralMagnitude)}, " +
                "P.Rad=${"%.4f".format(e.penumbralRadiusDeg)}, U.Rad=${"%.4f".format(e.umbralRadiusDeg)}, " +
                "Axis=${"%.4f".format(e.axisSeparationDeg)}, " +
                "errs(s)=[P1:${"%.1f".format(p1Err)}, U1:${"%.1f".format(u1Err)}, U2:${"%.1f".format(u2Err)}, " +
                "U3:${"%.1f".format(u3Err)}, U4:${"%.1f".format(u4Err)}, P4:${"%.1f".format(p4Err)}]",
        )

        assertEquals(LunarEclipseType.TOTAL, e.type)
        assertTrue("TD err ${tdDiffSec}s", abs(tdDiffSec) < 10.0)
        assertEquals(0.3484, e.gamma, 0.002)
        assertEquals(2.2595, e.penumbralMagnitude, 0.003)
        assertEquals(1.1784, e.umbralMagnitude, 0.003)
        assertEquals(1.1899, e.penumbralRadiusDeg, 0.002)
        assertEquals(0.6537, e.umbralRadiusDeg, 0.002)
        assertEquals(0.3171, e.axisSeparationDeg, 0.002)
        assertTrue("P1 err ${p1Err}s", abs(p1Err) < 15.0)
        assertTrue("U1 err ${u1Err}s", abs(u1Err) < 15.0)
        assertTrue("U2 err ${u2Err}s", abs(u2Err) < 15.0)
        assertTrue("U3 err ${u3Err}s", abs(u3Err) < 15.0)
        assertTrue("U4 err ${u4Err}s", abs(u4Err) < 15.0)
        assertTrue("P4 err ${p4Err}s", abs(p4Err) < 15.0)
        assertEquals(21_757.0, e.penumbralDurationSeconds, 25.0)
        assertEquals(13_095.0, e.umbralDurationSeconds, 25.0)
        assertEquals(3_924.0, e.totalDurationSeconds, 25.0)
    }

    @Test
    fun nasa2026Aug28_partialLunarEclipse_globalCircumstances() {
        // NASA GSFC (ΔT = 75 s):
        //   Greatest Eclipse TD = 04:14:04.4, Gamma = +0.4964
        //   PenMag = 1.9645, UmbMag = 0.9299, P.Radius = 1.2117°, U.Radius = 0.6840°, Axis = 0.4647°
        //   Umbral Duration = 03h 18m 07s (11887 s)
        val e = EclipseEphemeris.computeGlobalLunarEclipseNear(LocalDate.of(2026, 8, 28))
        assertNotNull(e)
        e!!

        val tdDiffSec = diffSeconds(jdTtToIsoInstant(e.greatestEclipseJdTt), "2026-08-28T04:14:04.4Z")
        println(
            "2026-08-28 Partial Lunar: TD_err=${"%.2f".format(tdDiffSec)}s, gamma=${"%.4f".format(e.gamma)}, " +
                "penMag=${"%.4f".format(e.penumbralMagnitude)}, umbMag=${"%.4f".format(e.umbralMagnitude)}, " +
                "P.Rad=${"%.4f".format(e.penumbralRadiusDeg)}, U.Rad=${"%.4f".format(e.umbralRadiusDeg)}, " +
                "Axis=${"%.4f".format(e.axisSeparationDeg)}, umbDur=${"%.1f".format(e.umbralDurationSeconds)}s",
        )

        assertEquals(LunarEclipseType.PARTIAL, e.type)
        assertTrue("TD err ${tdDiffSec}s", abs(tdDiffSec) < 15.0)
        assertEquals(0.4964, e.gamma, 0.002)
        assertEquals(1.9645, e.penumbralMagnitude, 0.003)
        assertEquals(0.9299, e.umbralMagnitude, 0.003)
        assertEquals(1.2117, e.penumbralRadiusDeg, 0.002)
        assertEquals(0.6840, e.umbralRadiusDeg, 0.002)
        assertEquals(0.4647, e.axisSeparationDeg, 0.002)
        assertEquals(11_887.0, e.umbralDurationSeconds, 25.0)
        assertEquals(0.0, e.totalDurationSeconds, 1e-6)
        assertNull(e.u2Utc)
        assertNull(e.u3Utc)
    }

    @Test
    fun nasa2024Mar25_penumbralLunarEclipse_globalCircumstances() {
        // NASA GSFC (ΔT = 74 s):
        //   Greatest Eclipse TD = 07:13:59.2, Gamma = +1.0609
        //   PenMag = 0.9557, UmbMag = -0.1325, P.Radius = 1.1803°, U.Radius = 0.6457°, Axis = 0.9564°
        //   Penumbral Duration = 04h 39m 07s (16747 s)
        val e = EclipseEphemeris.computeGlobalLunarEclipseNear(LocalDate.of(2024, 3, 25))
        assertNotNull(e)
        e!!

        val tdDiffSec = diffSeconds(jdTtToIsoInstant(e.greatestEclipseJdTt), "2024-03-25T07:13:59.2Z")
        println(
            "2024-03-25 Penumbral Lunar: TD_err=${"%.2f".format(tdDiffSec)}s, gamma=${"%.4f".format(e.gamma)}, " +
                "penMag=${"%.4f".format(e.penumbralMagnitude)}, umbMag=${"%.4f".format(e.umbralMagnitude)}, " +
                "P.Rad=${"%.4f".format(e.penumbralRadiusDeg)}, U.Rad=${"%.4f".format(e.umbralRadiusDeg)}, " +
                "Axis=${"%.4f".format(e.axisSeparationDeg)}, penDur=${"%.1f".format(e.penumbralDurationSeconds)}s",
        )

        assertEquals(LunarEclipseType.PENUMBRAL, e.type)
        assertTrue("TD err ${tdDiffSec}s", abs(tdDiffSec) < 10.0)
        assertEquals(1.0609, e.gamma, 0.002)
        assertEquals(0.9557, e.penumbralMagnitude, 0.003)
        assertEquals(-0.1325, e.umbralMagnitude, 0.003)
        assertEquals(1.1803, e.penumbralRadiusDeg, 0.002)
        assertEquals(0.6457, e.umbralRadiusDeg, 0.002)
        assertEquals(0.9564, e.axisSeparationDeg, 0.002)
        assertEquals(16_747.0, e.penumbralDurationSeconds, 30.0)
        assertNull(e.u1Utc)
        assertNull(e.u4Utc)
    }

    // =========================================================================
    // 4. Local Lunar Eclipse Horizon Visibility
    // =========================================================================

    @Test
    fun localLunar2025Mar14_visibilityAcrossContinents() {
        // Dallas: Full eclipse visible high in the night sky (22:57–05:00 CDT)
        val dallasEv = EclipseEphemeris.findEclipseOnDate(
            date = LocalDate.of(2025, 3, 14),
            zoneId = ZoneId.of("America/Chicago"),
            coordinates = dallas,
        ) as? LocalEclipseEvent.Lunar
        assertNotNull(dallasEv)
        assertEquals(LocalVisibility.FULL_VISIBILITY, dallasEv!!.visibility)
        assertEquals(LunarEclipseType.TOTAL, dallasEv.details.visibleType)
        assertTrue(dallasEv.details.maxEclipse.isAboveHorizon)

        // Rome: Moon sets around 05:30 UTC (after U1 at 05:09 UTC, before U2 at 06:26 UTC) -> PARTIAL_VISIBILITY
        val romeEv = EclipseEphemeris.findEclipseOnDate(
            date = LocalDate.of(2025, 3, 14),
            zoneId = ZoneId.of("Europe/Rome"),
            coordinates = rome,
        ) as? LocalEclipseEvent.Lunar
        assertNotNull(romeEv)
        assertEquals(LocalVisibility.PARTIAL_VISIBILITY, romeEv!!.visibility)
        assertTrue(romeEv.details.p1.isAboveHorizon)
        assertFalse(romeEv.details.p4.isAboveHorizon)

        // Mumbai: Entire eclipse happens during daytime (09:27–15:30 IST) -> NONE
        val mumbaiEv = EclipseEphemeris.findEclipseOnDate(
            date = LocalDate.of(2025, 3, 14),
            zoneId = ZoneId.of("Asia/Kolkata"),
            coordinates = mumbai,
            includeNotLocallyVisible = false,
        )
        assertNull(mumbaiEv)
    }

    // =========================================================================
    // 5. Real-Time evaluateInstant & Fast Non-Eclipse Performance
    // =========================================================================

    @Test
    fun evaluateInstant_solarTotalityAndPartialAndNonEclipse() {
        // Totality in Dallas
        val totality = EclipseEphemeris.evaluateInstant(
            ZonedDateTime.of(2024, 4, 8, 18, 42, 39, 0, ZoneOffset.UTC),
            dallas,
        )
        assertTrue(totality is InstantEclipseState.Solar)
        totality as InstantEclipseState.Solar
        assertEquals(SolarEclipsePhase.TOTAL, totality.phase)
        assertEquals(1.0, totality.obscuration, 1e-6)
        assertTrue(totality.magnitude > 1.04)
        assertTrue(totality.moonToSunRadiusRatio > 1.04)
        assertTrue(totality.skyDimmingFactor >= 0.95)
        assertTrue(totality.isAboveHorizon)

        // Mid-partial phase in Dallas (18:00 UTC): ~40% obscuration, still bright daylight perceptually
        val partial = EclipseEphemeris.evaluateInstant(
            ZonedDateTime.of(2024, 4, 8, 18, 0, 0, 0, ZoneOffset.UTC),
            dallas,
        ) as? InstantEclipseState.Solar
        assertNotNull(partial)
        assertEquals(SolarEclipsePhase.PARTIAL, partial!!.phase)
        assertTrue(partial.magnitude in 0.40..0.60)
        assertTrue(partial.obscuration in 0.28..0.50)
        assertEquals(0.0, partial.skyDimmingFactor, 1e-6)

        // Deep partial phase in Dallas (18:35 UTC, ~6 min before totality): noticeable twilight dimming
        val deepPartial = EclipseEphemeris.evaluateInstant(
            ZonedDateTime.of(2024, 4, 8, 18, 35, 0, 0, ZoneOffset.UTC),
            dallas,
        ) as? InstantEclipseState.Solar
        assertNotNull(deepPartial)
        assertEquals(SolarEclipsePhase.PARTIAL, deepPartial!!.phase)
        assertTrue(deepPartial.obscuration > 0.85)
        assertTrue(deepPartial.skyDimmingFactor in 0.25..0.85)

        // Normal day with no eclipse -> null
        val normalDay = EclipseEphemeris.evaluateInstant(
            ZonedDateTime.of(2024, 6, 15, 12, 0, 0, 0, ZoneOffset.UTC),
            dallas,
        )
        assertNull(normalDay)
    }

    @Test
    fun evaluateInstant_lunarTotalityBloodMoon() {
        val totalLunar = EclipseEphemeris.evaluateInstant(
            ZonedDateTime.of(2025, 3, 14, 6, 58, 47, 0, ZoneOffset.UTC),
            dallas,
        ) as? InstantEclipseState.Lunar
        assertNotNull(totalLunar)
        assertEquals(LunarEclipsePhase.TOTAL, totalLunar!!.phase)
        assertEquals(1.0, totalLunar.umbralObscuration, 1e-6)
        assertTrue(totalLunar.umbralMagnitude > 1.15)
        assertTrue(totalLunar.bloodMoonIntensity > 0.70)
        assertTrue(totalLunar.umbraRadiusInLunarRadii in 2.4..2.8)
        assertTrue(totalLunar.penumbraRadiusInLunarRadii in 4.4..5.0)
        assertTrue(totalLunar.isAboveHorizon)
    }

    @Test
    fun evaluateInstant_nonEclipseFastPathIsSubMillisecond() {
        // Verify 10,000 non-eclipse timestamps complete rapidly (proving zero impact on scrubbing)
        val base = ZonedDateTime.of(2024, 5, 1, 0, 0, 0, 0, ZoneOffset.UTC)
        // Warm up JIT
        repeat(200) { i ->
            EclipseEphemeris.evaluateInstant(base.plusMinutes(i.toLong()), dallas)
        }
        val t0 = System.nanoTime()
        var activeCount = 0
        for (i in 0 until 10_000) {
            if (EclipseEphemeris.evaluateInstant(base.plusMinutes(i.toLong()), dallas) != null) {
                activeCount++
            }
        }
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
        println("10,000 non-eclipse evaluateInstant calls took ${"%.2f".format(elapsedMs)} ms")
        assertEquals(0, activeCount)
        assertTrue("Non-eclipse fast path took ${elapsedMs}ms (expected < 200ms)", elapsedMs < 200.0)
    }

    // =========================================================================
    // 6. Multi-Year Range Catalog & Upcoming Scanner
    // =========================================================================

    @Test
    fun rangeScan2024to2026_matchesCompleteNasaCatalog() {
        // NASA complete global eclipse list 2024-01-01 .. 2026-12-31 = exactly 12 eclipses (6 solar + 6 lunar):
        //   2024: Mar 25 Lunar, Apr 08 Solar, Sep 18 Lunar, Oct 02 Solar
        //   2025: Mar 14 Lunar, Mar 29 Solar, Sep 07 Lunar, Sep 21 Solar
        //   2026: Feb 17 Solar, Mar 03 Lunar, Aug 12 Solar, Aug 28 Lunar
        val all = EclipseEphemeris.findEclipsesInRange(
            startDate = LocalDate.of(2024, 1, 1),
            endDate = LocalDate.of(2026, 12, 31),
            zoneId = ZoneOffset.UTC,
            coordinates = dallas,
            filter = EclipseFilter.ALL_GLOBAL,
        )
        println("2024–2026 global eclipses (${all.size}):")
        all.forEach { ev ->
            val summary = when (ev) {
                is LocalEclipseEvent.Solar -> "${ev.globalDateUtc()} SOLAR ${ev.details.global.type} (gamma=${"%.3f".format(ev.details.global.gamma)})"
                is LocalEclipseEvent.Lunar -> "${ev.globalDateUtc()} LUNAR ${ev.details.global.type} (gamma=${"%.3f".format(ev.details.global.gamma)})"
            }
            println("  - $summary")
        }

        assertEquals(12, all.size)
        assertEquals(6, all.count { it.kind == EclipseKind.SOLAR })
        assertEquals(6, all.count { it.kind == EclipseKind.LUNAR })

        val expectedDates = listOf(
            LocalDate.of(2024, 3, 25),
            LocalDate.of(2024, 4, 8),
            LocalDate.of(2024, 9, 18),
            LocalDate.of(2024, 10, 2),
            LocalDate.of(2025, 3, 14),
            LocalDate.of(2025, 3, 29),
            LocalDate.of(2025, 9, 7),
            LocalDate.of(2025, 9, 21),
            LocalDate.of(2026, 2, 17),
            LocalDate.of(2026, 3, 3),
            LocalDate.of(2026, 8, 12),
            LocalDate.of(2026, 8, 28),
        )
        assertEquals(expectedDates, all.map { it.globalDateUtc() })
    }

    @Test
    fun findUpcomingEclipses_returnsChronologicalLocallyVisibleList() {
        val from = ZonedDateTime.of(2024, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC)
        val upcoming = EclipseEphemeris.findUpcomingEclipses(
            fromTime = from,
            coordinates = dallas,
            count = 4,
            filter = EclipseFilter.VISIBLE_LOCALLY,
        )
        assertEquals(4, upcoming.size)
        assertTrue(upcoming.all { it.visibility != LocalVisibility.NONE })
        for (i in 1 until upcoming.size) {
            assertTrue(upcoming[i].greatestEclipseUtc.isAfter(upcoming[i - 1].greatestEclipseUtc))
        }
        // First two visible in Dallas in 2024: Mar 25 Penumbral Lunar & Apr 08 Total Solar
        assertEquals(EclipseKind.LUNAR, upcoming[0].kind)
        assertEquals(EclipseKind.SOLAR, upcoming[1].kind)
    }

    @Test
    fun findUpcomingEclipses_earlyExitMatchesFullRangeScanAndIncludesInProgressEclipse() {
        val from = ZonedDateTime.of(2025, 3, 14, 7, 30, 0, 0, ZoneOffset.UTC) // After Mar 14 lunar max (06:58 UTC), before P4 (10:00 UTC)
        val upcoming = EclipseEphemeris.findUpcomingEclipses(
            fromTime = from,
            coordinates = dallas,
            count = 4,
            maxYearsAhead = 6,
            filter = EclipseFilter.VISIBLE_LOCALLY,
        )
        assertEquals(4, upcoming.size)
        // Must include the in-progress Mar 14, 2025 lunar eclipse whose P4 is still after fromTime
        assertEquals(LocalDate.of(2025, 3, 14), upcoming[0].globalDateUtc())

        val fromInstant = from.toInstant()
        val fullRange = EclipseEphemeris.findEclipsesInRange(
            startDate = from.toLocalDate().minusDays(1),
            endDate = from.toLocalDate().plusYears(6),
            zoneId = from.zone,
            coordinates = dallas,
            filter = EclipseFilter.VISIBLE_LOCALLY,
        ).filter { ev ->
            val end = when (ev) {
                is LocalEclipseEvent.Solar -> ev.details.c4?.instantUtc ?: ev.details.global.p4Utc ?: ev.greatestEclipseUtc
                is LocalEclipseEvent.Lunar -> ev.details.p4.instantUtc
            }
            end.isAfter(fromInstant)
        }.take(4)

        assertEquals(fullRange.map { it.greatestEclipseUtc }, upcoming.map { it.greatestEclipseUtc })
    }

    @Test
    fun midnightSpanningLunarEclipse_reusesCachedEclipseAcrossBothDates() {
        // 2025-03-14 Total Lunar Eclipse in Dallas (America/Chicago, CDT = UTC-5):
        // P1 = 22:57 Mar 13 CDT, Max = 01:58 Mar 14 CDT, P4 = 05:00 Mar 14 CDT -> spans local midnight!
        val chicago = ZoneId.of("America/Chicago")
        val dayBefore = LocalDate.of(2025, 3, 13)
        val dayAfter = LocalDate.of(2025, 3, 14)

        val evBefore = EclipseEphemeris.findEclipseOnDate(dayBefore, chicago, dallas, includeNotLocallyVisible = true)
        val evAfter = EclipseEphemeris.findEclipseOnDate(dayAfter, chicago, dallas, includeNotLocallyVisible = true)

        assertNotNull(evBefore)
        assertNotNull(evAfter)
        assertEquals(evBefore!!.greatestEclipseUtc, evAfter!!.greatestEclipseUtc)

        // Repeated midnight crossings must hit the LRU cache in sub-millisecond time
        val startNs = System.nanoTime()
        repeat(20) {
            EclipseEphemeris.findEclipseOnDate(dayBefore, chicago, dallas, includeNotLocallyVisible = true)
            EclipseEphemeris.findEclipseOnDate(dayAfter, chicago, dallas, includeNotLocallyVisible = true)
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        println("40 cached midnight-spanning lunar eclipse lookups took ${"%.2f".format(elapsedMs)} ms")
        assertTrue("Expected < 25 ms for 40 cached lookups, got $elapsedMs ms", elapsedMs < 25.0)
    }

    private fun LocalEclipseEvent.globalDateUtc(): LocalDate = when (this) {
        is LocalEclipseEvent.Solar -> details.global.greatestEclipseUtc.atOffset(ZoneOffset.UTC).toLocalDate()
        is LocalEclipseEvent.Lunar -> details.global.greatestEclipseUtc.atOffset(ZoneOffset.UTC).toLocalDate()
    }
}

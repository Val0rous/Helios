package com.ephemeris.helios.utils.location

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedLocationTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun toCoordinates_preservesFieldsAndName() {
        val saved = SavedLocation(
            id = "rome",
            name = "Rome",
            latitude = 41.9028,
            longitude = 12.4964,
            altitude = 21.5,
            timezoneId = "Europe/Rome",
        )

        val coords = saved.toCoordinates(
            useHorizonDip = true,
            useInstantaneousSemidiameter = true,
        )

        assertEquals(41.9028, coords.latitude, 1e-6)
        assertEquals(12.4964, coords.longitude, 1e-6)
        assertEquals(21.5, coords.altitude, 1e-6)
        assertEquals("Rome", coords.locationName)
        assertEquals("Europe/Rome", coords.timezoneId)
        assertTrue(coords.useHorizonDip)
        assertTrue(coords.useInstantaneousSemidiameter)
    }

    @Test
    fun matchesCoordinates_matchesWithinToleranceAndRejectsDistant() {
        val saved = SavedLocation(
            id = "rome",
            name = "Rome",
            latitude = 41.9028,
            longitude = 12.4964,
            altitude = 21.0,
        )

        assertTrue(saved.matchesCoordinates(Coordinates(41.9030, 12.4966, 50.0)))
        assertFalse(saved.matchesCoordinates(Coordinates(41.9150, 12.4964, 21.0)))
        assertFalse(saved.matchesCoordinates(Coordinates(45.4642, 9.1900, 122.0)))
    }

    @Test
    fun serialization_roundTripsSavedLocationList() {
        val original = listOf(
            SavedLocation(
                id = "1",
                name = "Reykjavik",
                latitude = 64.1466,
                longitude = -21.9426,
                altitude = 14.0,
                timezoneId = "Atlantic/Reykjavik",
                addedAtEpochMillis = 1_700_000_000_000L,
            ),
            SavedLocation(
                id = "2",
                name = "Tokyo",
                latitude = 35.6762,
                longitude = 139.6503,
                altitude = 40.0,
                timezoneId = "Asia/Tokyo",
                addedAtEpochMillis = 1_700_000_001_000L,
            ),
        )

        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<List<SavedLocation>>(encoded)

        assertEquals(original, decoded)
    }
}

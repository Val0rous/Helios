package com.ephemeris.helios.utils.location

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
    fun matchesQuery_matchesNameTimezoneCoordinatesAndMultiToken() {
        val saved = SavedLocation(
            id = "ny",
            name = "Central Park, New York",
            latitude = 40.7829,
            longitude = -73.9654,
            altitude = 36.0,
            timezoneId = "America/New_York",
        )

        assertTrue(saved.matchesQuery("york"))
        assertTrue(saved.matchesQuery("central america"))
        assertTrue(saved.matchesQuery("40.78"))
        assertFalse(saved.matchesQuery("tokyo"))
        assertFalse(saved.matchesQuery("central tokyo"))
    }

    @Test
    fun buildPlaceSearchResult_formatsStreetAddressesLandmarksAndCities() {
        val street = buildPlaceSearchResult(
            featureName = "10",
            thoroughfare = "Via del Corso",
            subThoroughfare = "10",
            subLocality = null,
            locality = "Rome",
            subAdminArea = "Roma",
            adminArea = "Lazio",
            countryName = "Italy",
            postalCode = "00186",
            addressLine0 = "Via del Corso, 10, 00186 Roma RM, Italy",
            latitude = 41.9065,
            longitude = 12.4775,
        )
        assertNotNull(street)
        assertEquals("Via del Corso 10", street!!.displayName)
        assertEquals("Rome, Lazio, Italy", street.secondaryText)
        assertEquals("Via del Corso 10, Rome", street.savedName)

        val landmark = buildPlaceSearchResult(
            featureName = "Colosseum",
            thoroughfare = "Piazza del Colosseo",
            subThoroughfare = "1",
            subLocality = null,
            locality = "Rome",
            subAdminArea = null,
            adminArea = "Lazio",
            countryName = "Italy",
            postalCode = "00184",
            addressLine0 = null,
            latitude = 41.8902,
            longitude = 12.4922,
        )
        assertNotNull(landmark)
        assertEquals("Colosseum", landmark!!.displayName)
        assertEquals("Piazza del Colosseo 1, Rome, Lazio, Italy", landmark.secondaryText)
        assertEquals("Colosseum, Rome", landmark.savedName)

        val city = buildPlaceSearchResult(
            featureName = "Tokyo",
            thoroughfare = null,
            subThoroughfare = null,
            subLocality = null,
            locality = "Tokyo",
            subAdminArea = null,
            adminArea = "Tokyo",
            countryName = "Japan",
            postalCode = null,
            addressLine0 = null,
            latitude = 35.6762,
            longitude = 139.6503,
        )
        assertNotNull(city)
        assertEquals("Tokyo", city!!.displayName)
        assertEquals("Japan", city.secondaryText)
        assertEquals("Tokyo, Japan", city.savedName)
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

package com.ephemeris.helios.ui.viewmodels

import com.ephemeris.helios.utils.location.PlaceSearchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaceSearchCacheTest {

    private fun result(name: String): PlaceSearchResult = PlaceSearchResult(
        displayName = name,
        secondaryText = null,
        latitude = 41.9,
        longitude = 12.5,
        savedName = name,
    )

    @Test
    fun normalize_trimsCollapsesWhitespaceAndLowercasesKey() {
        assertEquals("New York", PlaceSearchPolicy.normalizeForDisplay("  New   York  "))
        assertEquals("new york", PlaceSearchPolicy.normalizeKey("  New   York  "))
        assertEquals(
            PlaceSearchPolicy.normalizeKey("Rome"),
            PlaceSearchPolicy.normalizeKey("rome   "),
        )
    }

    @Test
    fun cache_evictsLeastRecentlyUsedEntryBeyondCapacity() {
        val cache = PlaceSearchCache(maxEntries = 3)
        cache.put("rom", listOf(result("Rome")))
        cache.put("par", listOf(result("Paris")))
        cache.put("lon", listOf(result("London")))

        // Touch "rom" so "par" becomes least recently used
        assertEquals("Rome", cache.get("rom")?.single()?.displayName)

        cache.put("tok", listOf(result("Tokyo")))

        assertEquals(3, cache.size())
        assertNull(cache.get("par"))
        assertEquals("Rome", cache.get("rom")?.single()?.displayName)
        assertEquals("London", cache.get("lon")?.single()?.displayName)
        assertEquals("Tokyo", cache.get("tok")?.single()?.displayName)
    }

    @Test
    fun cache_ignoresEmptyKeyAndCachesEmptyResultList() {
        val cache = PlaceSearchCache(maxEntries = 4)
        cache.put("", listOf(result("Ignored")))
        assertEquals(0, cache.size())

        cache.put("zzzzzz", emptyList())
        assertEquals(emptyList<PlaceSearchResult>(), cache.get("zzzzzz"))
    }
}

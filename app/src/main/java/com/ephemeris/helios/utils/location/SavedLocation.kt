package com.ephemeris.helios.utils.location

import kotlinx.serialization.Serializable
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

/**
 * A user-bookmarked location persisted in DataStore for quick switching and comparison.
 */
@Serializable
data class SavedLocation(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val altitude: Double = 0.0,
    val timezoneId: String? = null,
    val addedAtEpochMillis: Long = System.currentTimeMillis(),
) {
    fun toCoordinates(
        useHorizonDip: Boolean = false,
        useInstantaneousSemidiameter: Boolean = false,
    ): Coordinates = Coordinates(
        latitude = latitude,
        longitude = longitude,
        altitude = altitude,
        locationName = name,
        timezoneId = timezoneId,
        useHorizonDip = useHorizonDip,
        useInstantaneousSemidiameter = useInstantaneousSemidiameter,
    )

    /**
     * True when within ~150 meters of [other], used for deduplication and matching the active
     * observer location against saved entries.
     */
    fun matchesCoordinates(other: Coordinates): Boolean =
        abs(latitude - other.latitude) < 0.0015 &&
            abs(longitude - other.longitude) < 0.0015

    /**
     * Matches user search text against location name, timezone ID, or decimal coordinates.
     * Every whitespace-separated token in [query] must match at least one searchable field.
     */
    fun matchesQuery(query: String): Boolean {
        val tokens = query.trim().lowercase(Locale.ROOT)
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return true
        val haystack = buildString {
            append(name.lowercase(Locale.ROOT))
            timezoneId?.let {
                append(' ')
                append(it.lowercase(Locale.ROOT).replace('_', ' '))
            }
            append(' ')
            append(String.format(Locale.US, "%.4f %.4f", latitude, longitude))
        }
        return tokens.all { token -> haystack.contains(token) }
    }
}

/**
 * Forward-geocoded place or street address suggestion returned by
 * [NativeGeocodingEngine.searchPlaces].
 */
data class PlaceSearchResult(
    val displayName: String,
    val secondaryText: String?,
    val latitude: Double,
    val longitude: Double,
    val savedName: String = displayName,
) {
    fun matchesSavedLocation(saved: SavedLocation): Boolean =
        abs(latitude - saved.latitude) < 0.0015 &&
            abs(longitude - saved.longitude) < 0.0015
}

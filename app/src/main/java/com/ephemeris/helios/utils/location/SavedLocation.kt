package com.ephemeris.helios.utils.location

import kotlinx.serialization.Serializable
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
}

/**
 * Forward-geocoded place suggestion returned by [NativeGeocodingEngine.searchPlaces].
 */
data class PlaceSearchResult(
    val displayName: String,
    val secondaryText: String?,
    val latitude: Double,
    val longitude: Double,
)

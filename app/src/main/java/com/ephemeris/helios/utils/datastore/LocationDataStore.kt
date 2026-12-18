package com.ephemeris.helios.utils.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.ephemeris.helios.utils.location.Coordinates
import com.ephemeris.helios.utils.location.SavedLocation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

// Creates a single instance of DataStore attached to the Context
val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class LocationDataStore(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    // 1. Define the keys to store each property
    private val latitudeKey = doublePreferencesKey("latitude")
    private val longitudeKey = doublePreferencesKey("longitude")
    private val altitudeKey = doublePreferencesKey("altitude")
    private val locationNameKey = stringPreferencesKey("location_name")
    private val timezoneIdKey = stringPreferencesKey("timezone_id")
    private val savedLocationsKey = stringPreferencesKey("saved_locations_json")

    // 2. Expose a Flow to read the active coordinates
    val coordinatesFlow: Flow<Coordinates?> = context.dataStore.data
        .map { preferences ->
            val lat = preferences[latitudeKey]
            val lon = preferences[longitudeKey]
            val alt = preferences[altitudeKey]
            val name = preferences[locationNameKey]
            val tzId = preferences[timezoneIdKey]

            if (lat != null && lon != null && alt != null) {
                Coordinates(lat, lon, alt, name, tzId)
            } else {
                null
            }
        }

    // 3. Expose a Flow to read the user's saved locations list
    val savedLocationsFlow: Flow<List<SavedLocation>> = context.dataStore.data
        .map { preferences ->
            decodeSavedLocations(preferences[savedLocationsKey])
        }

    // 4. Function to save active coordinates
    suspend fun saveCoordinates(coordinates: Coordinates) {
        context.dataStore.edit { preferences ->
            preferences[latitudeKey] = coordinates.latitude
            preferences[longitudeKey] = coordinates.longitude
            preferences[altitudeKey] = coordinates.altitude

            if (coordinates.locationName != null) {
                preferences[locationNameKey] = coordinates.locationName
            } else {
                preferences.remove(locationNameKey)
            }

            if (coordinates.timezoneId != null) {
                preferences[timezoneIdKey] = coordinates.timezoneId
            } else {
                preferences.remove(timezoneIdKey)
            }
        }
    }

    // 5. Saved locations list mutations
    suspend fun addOrUpdateSavedLocation(location: SavedLocation) {
        context.dataStore.edit { preferences ->
            val current = decodeSavedLocations(preferences[savedLocationsKey]).toMutableList()
            val coords = location.toCoordinates()
            val existingIdx = current.indexOfFirst { it.id == location.id || it.matchesCoordinates(coords) }
            if (existingIdx >= 0) {
                val existing = current[existingIdx]
                current[existingIdx] = location.copy(
                    id = existing.id,
                    addedAtEpochMillis = existing.addedAtEpochMillis,
                )
            } else {
                current.add(0, location)
            }
            preferences[savedLocationsKey] = json.encodeToString(current)
        }
    }

    suspend fun removeSavedLocation(id: String) {
        context.dataStore.edit { preferences ->
            val current = decodeSavedLocations(preferences[savedLocationsKey])
            val updated = current.filterNot { it.id == id }
            preferences[savedLocationsKey] = json.encodeToString(updated)
        }
    }

    suspend fun renameSavedLocation(id: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        context.dataStore.edit { preferences ->
            val current = decodeSavedLocations(preferences[savedLocationsKey])
            val updated = current.map { loc ->
                if (loc.id == id) loc.copy(name = trimmed) else loc
            }
            preferences[savedLocationsKey] = json.encodeToString(updated)
        }
    }

    suspend fun restoreSavedLocation(location: SavedLocation, index: Int? = null) {
        context.dataStore.edit { preferences ->
            val current = decodeSavedLocations(preferences[savedLocationsKey]).toMutableList()
            if (current.any { it.id == location.id }) return@edit
            val targetIdx = index?.coerceIn(0, current.size) ?: 0
            current.add(targetIdx, location)
            preferences[savedLocationsKey] = json.encodeToString(current)
        }
    }

    private fun decodeSavedLocations(raw: String?): List<SavedLocation> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<SavedLocation>>(raw)
        }.getOrDefault(emptyList())
    }
}

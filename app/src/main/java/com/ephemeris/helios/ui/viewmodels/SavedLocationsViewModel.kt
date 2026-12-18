package com.ephemeris.helios.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ephemeris.helios.data.LocationRepository
import com.ephemeris.helios.data.TimeRepository
import com.ephemeris.helios.utils.LocationStatus
import com.ephemeris.helios.utils.datastore.AppSettings
import com.ephemeris.helios.utils.datastore.SettingsDataStore
import com.ephemeris.helios.utils.location.Coordinates
import com.ephemeris.helios.utils.location.PlaceSearchResult
import com.ephemeris.helios.utils.location.SavedLocation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

internal object PlaceSearchPolicy {
    const val MIN_INCREMENTAL_QUERY_LENGTH = 3
    const val MIN_SUBMIT_QUERY_LENGTH = 2
    const val INCREMENTAL_DEBOUNCE_MS = 480L
    const val MAX_CACHE_ENTRIES = 48

    private val whitespaceRegex = Regex("\\s+")

    fun normalizeForDisplay(raw: String): String =
        raw.trim().replace(whitespaceRegex, " ")

    fun normalizeKey(raw: String): String =
        normalizeForDisplay(raw).lowercase(Locale.ROOT)
}

internal class PlaceSearchCache(
    private val maxEntries: Int = PlaceSearchPolicy.MAX_CACHE_ENTRIES,
) {
    private val map = object : LinkedHashMap<String, List<PlaceSearchResult>>(maxEntries + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<PlaceSearchResult>>?): Boolean =
            size > maxEntries
    }

    fun get(normalizedKey: String): List<PlaceSearchResult>? = map[normalizedKey]

    fun put(normalizedKey: String, results: List<PlaceSearchResult>) {
        if (normalizedKey.isEmpty()) return
        map[normalizedKey] = results
    }

    fun size(): Int = map.size
}

class SavedLocationsViewModel(
    private val locationRepository: LocationRepository,
    timeRepository: TimeRepository,
    settingsDataStore: SettingsDataStore,
) : ViewModel() {

    val activeCoordinates: StateFlow<Coordinates?> = locationRepository.coordinates
    val savedLocations: StateFlow<List<SavedLocation>> = locationRepository.savedLocations
    val locationStatus: StateFlow<LocationStatus> = locationRepository.locationStatus
    val currentTime: StateFlow<ZonedDateTime> = timeRepository.currentTime

    val appSettings: StateFlow<AppSettings> = settingsDataStore.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AppSettings(),
        )

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchedQuery = MutableStateFlow("")
    val searchedQuery: StateFlow<String> = _searchedQuery.asStateFlow()

    private val _searchResults = MutableStateFlow<List<PlaceSearchResult>>(emptyList())
    val searchResults: StateFlow<List<PlaceSearchResult>> = _searchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val searchCache = PlaceSearchCache()
    private var searchJob: Job? = null

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
        val displayQuery = PlaceSearchPolicy.normalizeForDisplay(query)
        val normalizedKey = PlaceSearchPolicy.normalizeKey(query)

        if (displayQuery.length < PlaceSearchPolicy.MIN_INCREMENTAL_QUERY_LENGTH) {
            searchJob?.cancel()
            _isSearching.value = false
            // Keep explicit 2-char submitted results if query still matches them; otherwise clear.
            if (normalizedKey.isEmpty() || normalizedKey != PlaceSearchPolicy.normalizeKey(_searchedQuery.value)) {
                _searchResults.value = emptyList()
                _searchedQuery.value = ""
            }
            return
        }

        // Deduplicate trailing spaces / repeated identical queries with zero API calls
        if (normalizedKey == PlaceSearchPolicy.normalizeKey(_searchedQuery.value) && !_isSearching.value) {
            searchJob?.cancel()
            return
        }

        // Serve instant session LRU cache hits (e.g. backspacing or retyping) with zero API calls
        val cached = searchCache.get(normalizedKey)
        if (cached != null) {
            searchJob?.cancel()
            _searchResults.value = cached
            _searchedQuery.value = displayQuery
            _isSearching.value = false
            return
        }

        searchJob?.cancel()
        _isSearching.value = false
        searchJob = viewModelScope.launch {
            delay(PlaceSearchPolicy.INCREMENTAL_DEBOUNCE_MS.milliseconds)
            executePlaceSearch(displayQuery = displayQuery, normalizedKey = normalizedKey)
        }
    }

    fun submitSearch() {
        val displayQuery = PlaceSearchPolicy.normalizeForDisplay(_searchQuery.value)
        val normalizedKey = PlaceSearchPolicy.normalizeKey(_searchQuery.value)
        searchJob?.cancel()

        if (displayQuery.length < PlaceSearchPolicy.MIN_SUBMIT_QUERY_LENGTH) {
            _searchResults.value = emptyList()
            _searchedQuery.value = ""
            _isSearching.value = false
            return
        }

        // Reuse non-empty cache hit immediately; allow explicit retry if cached result was empty
        val cached = searchCache.get(normalizedKey)
        if (!cached.isNullOrEmpty()) {
            _searchResults.value = cached
            _searchedQuery.value = displayQuery
            _isSearching.value = false
            return
        }

        searchJob = viewModelScope.launch {
            executePlaceSearch(displayQuery = displayQuery, normalizedKey = normalizedKey)
        }
    }

    private suspend fun executePlaceSearch(
        displayQuery: String,
        normalizedKey: String,
    ) {
        _isSearching.value = true
        try {
            val results = locationRepository.searchPlaces(displayQuery)
            searchCache.put(normalizedKey, results)
            _searchResults.value = results
            _searchedQuery.value = displayQuery
        } catch (ce: CancellationException) {
            throw ce
        } finally {
            _isSearching.value = false
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _searchQuery.value = ""
        _searchedQuery.value = ""
        _searchResults.value = emptyList()
        _isSearching.value = false
    }

    fun addSearchedPlace(place: PlaceSearchResult, selectImmediately: Boolean = false) {
        locationRepository.addSearchedPlace(place, selectImmediately = selectImmediately)
        if (selectImmediately) {
            clearSearch()
        }
    }

    fun saveCurrentLocationToList() {
        locationRepository.saveCurrentLocationToList()
    }

    fun selectSavedLocation(location: SavedLocation) {
        locationRepository.selectSavedLocation(location)
    }

    fun removeSavedLocation(id: String) {
        locationRepository.removeSavedLocation(id)
    }

    fun restoreSavedLocation(location: SavedLocation, index: Int? = null) {
        locationRepository.restoreSavedLocation(location, index)
    }

    fun renameSavedLocation(id: String, newName: String) {
        locationRepository.renameSavedLocation(id, newName)
    }

    fun saveManualLocationToList(coordinates: Coordinates, customName: String?, autoElevation: Boolean) {
        locationRepository.saveCoordinatesToList(
            target = coordinates,
            customName = customName,
            fetchAltitude = autoElevation,
        )
    }

    private val settingsDataStoreRef = settingsDataStore

    fun toggleCoordinateFormat() {
        viewModelScope.launch {
            settingsDataStoreRef.toggleCoordinateFormat()
        }
    }

    fun onLocationRequestStarted() = locationRepository.onLocationRequestStarted()

    fun onLocationRequestFailed() = locationRepository.onLocationRequestFailed()
}

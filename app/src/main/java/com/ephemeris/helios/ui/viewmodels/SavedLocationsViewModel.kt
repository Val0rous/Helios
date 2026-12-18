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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import kotlin.time.Duration.Companion.milliseconds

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

    private val _searchResults = MutableStateFlow<List<PlaceSearchResult>>(emptyList())
    val searchResults: StateFlow<List<PlaceSearchResult>> = _searchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private var searchJob: Job? = null

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
        searchJob?.cancel()
        if (query.trim().length < 2) {
            _searchResults.value = emptyList()
            _isSearching.value = false
            return
        }
        searchJob = viewModelScope.launch {
            _isSearching.value = true
            delay(280.milliseconds)
            _searchResults.value = locationRepository.searchPlaces(query)
            _isSearching.value = false
        }
    }

    fun submitSearch() {
        val trimmed = _searchQuery.value.trim()
        searchJob?.cancel()
        if (trimmed.length < 2) {
            _searchResults.value = emptyList()
            _isSearching.value = false
            return
        }
        searchJob = viewModelScope.launch {
            _isSearching.value = true
            _searchResults.value = locationRepository.searchPlaces(trimmed)
            _isSearching.value = false
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _searchQuery.value = ""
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

package com.ephemeris.helios.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ephemeris.helios.data.EphemerisRepository
import com.ephemeris.helios.data.ExposureSessionRepository
import com.ephemeris.helios.data.ExposureTimerBarState
import com.ephemeris.helios.data.LocationRepository
import com.ephemeris.helios.data.TimeRepository
import com.ephemeris.helios.data.WeatherRepository
import com.ephemeris.helios.data.WeatherState
import com.ephemeris.helios.utils.LightPhasePreferences
import com.ephemeris.helios.utils.LocationStatus
import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.LiveHourlyCalibration
import com.ephemeris.helios.utils.datastore.AppSettings
import com.ephemeris.helios.utils.datastore.CoordinateFormat
import com.ephemeris.helios.utils.datastore.MeasurementUnitSystem
import com.ephemeris.helios.utils.datastore.ResolvedUnits
import com.ephemeris.helios.utils.datastore.SettingsDataStore
import com.ephemeris.helios.utils.datastore.TimeFormatPreference
import com.ephemeris.helios.utils.datastore.TrajectoryCenterMode
import com.ephemeris.helios.utils.location.Coordinates
import com.ephemeris.helios.utils.location.SavedLocation
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

/**
 * Shared app-shell ViewModel powering MainActivity's TopBar, TimeMachine, and loading guards.
 */
class MainViewModel(
    private val locationRepository: LocationRepository,
    private val timeRepository: TimeRepository,
    ephemerisRepository: EphemerisRepository,
    private val weatherRepository: WeatherRepository,
    private val settingsDataStore: SettingsDataStore,
    private val exposureSessionRepository: ExposureSessionRepository,
) : ViewModel() {

    val exposureBarState: StateFlow<ExposureTimerBarState> = exposureSessionRepository.barState

    val coordinates: StateFlow<Coordinates?> = locationRepository.coordinates
    val savedLocations: StateFlow<List<SavedLocation>> = locationRepository.savedLocations
    val isDataStoreLoaded: StateFlow<Boolean> = locationRepository.isLoaded
    val locationStatus: StateFlow<LocationStatus> = locationRepository.locationStatus
    val isContinuousGPSTrackingEnabled: StateFlow<Boolean> = locationRepository.isContinuousTrackingEnabled

    val currentTime: StateFlow<ZonedDateTime> = timeRepository.currentTime
    val isAutoUpdateEnabled: StateFlow<Boolean> = timeRepository.isAutoUpdateEnabled

    val isEphemerisReady: StateFlow<Boolean> = ephemerisRepository.isReady

    val weatherState: StateFlow<WeatherState> = weatherRepository.weatherState
    val effectiveAtmosphericConditions: StateFlow<AtmosphericConditions> = weatherRepository.effectiveAtmosphericConditions
    val isLiveWeatherApplied: StateFlow<Boolean> = weatherRepository.isLiveWeatherApplied
    val isLiveWeatherPausedByTimeMachine: StateFlow<Boolean> = weatherRepository.isLiveWeatherPausedByTimeMachine
    val liveHourlyCalibration: StateFlow<LiveHourlyCalibration?> = weatherRepository.liveHourlyCalibration

    val appSettings: StateFlow<AppSettings> = settingsDataStore.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AppSettings(),
        )

    fun saveCoordinates(
        coordinates: Coordinates,
        isFromGPS: Boolean = false,
        fetchAltitude: Boolean = !isFromGPS,
    ) {
        locationRepository.saveCoordinates(coordinates, isFromGPS, fetchAltitude)
    }

    fun saveCurrentLocationToList() {
        locationRepository.saveCurrentLocationToList()
    }

    fun removeSavedLocation(id: String) {
        locationRepository.removeSavedLocation(id)
    }

    fun toggleCoordinateFormat() {
        viewModelScope.launch {
            settingsDataStore.toggleCoordinateFormat()
        }
    }

    fun setCoordinateFormat(format: CoordinateFormat) {
        viewModelScope.launch {
            settingsDataStore.setCoordinateFormat(format)
        }
    }

    fun setTimeFormat(format: TimeFormatPreference) {
        viewModelScope.launch {
            settingsDataStore.setTimeFormat(format)
        }
    }

    fun setTrajectoryCenterMode(mode: TrajectoryCenterMode) {
        viewModelScope.launch {
            settingsDataStore.setTrajectoryCenterMode(mode)
        }
    }

    fun setUnitSystem(unitSystem: MeasurementUnitSystem) {
        viewModelScope.launch {
            settingsDataStore.setUnitSystem(unitSystem)
        }
    }

    fun setCustomUnits(units: ResolvedUnits) {
        viewModelScope.launch {
            settingsDataStore.setCustomUnits(units)
        }
    }

    fun setUseHorizonDip(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setUseHorizonDip(enabled)
        }
    }

    fun setUseInstantaneousSemidiameter(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setUseInstantaneousSemidiameter(enabled)
        }
    }

    fun setLightPhasePreferences(prefs: LightPhasePreferences) {
        viewModelScope.launch {
            settingsDataStore.setLightPhasePreferences(prefs)
        }
    }

    fun setCustomTimezoneId(timezoneId: String?) {
        viewModelScope.launch {
            settingsDataStore.setCustomTimezoneId(timezoneId)
        }
    }

    fun setAtmosphericConditions(conditions: AtmosphericConditions) {
        viewModelScope.launch {
            settingsDataStore.setAtmosphericConditions(conditions)
        }
    }

    fun setUseLiveWeather(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setUseLiveWeather(enabled)
        }
        if (enabled) {
            weatherRepository.ensureFresh(force = false)
        }
    }

    fun setCombinedColorTempPurkinje(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setCombinedColorTempPurkinje(enabled)
        }
    }

    fun refreshWeather() {
        weatherRepository.ensureFresh(force = true)
    }

    fun onLocationRequestStarted() = locationRepository.onLocationRequestStarted()

    fun onLocationRequestFailed() = locationRepository.onLocationRequestFailed()

    fun setContinuousTracking(enabled: Boolean) = locationRepository.setContinuousTracking(enabled)

    fun setTime(time: ZonedDateTime) = timeRepository.setTime(time)

    fun setAutoUpdateEnabled(enabled: Boolean) = timeRepository.setAutoUpdateEnabled(enabled)

    fun resetToNow() = timeRepository.resetToNow()

    fun toggleExposure() = exposureSessionRepository.toggleExposure()

    fun skipExposureSegment() = exposureSessionRepository.skipToNextSegment()

    fun resetExposure() = exposureSessionRepository.resetExposure()
}

package com.ephemeris.helios.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ephemeris.helios.data.EphemerisRepository
import com.ephemeris.helios.data.LocationRepository
import com.ephemeris.helios.data.TimeRepository
import com.ephemeris.helios.utils.LightPhasePreferences
import com.ephemeris.helios.utils.LocationStatus
import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.datastore.AppSettings
import com.ephemeris.helios.utils.datastore.CoordinateFormat
import com.ephemeris.helios.utils.datastore.MeasurementUnitSystem
import com.ephemeris.helios.utils.datastore.ResolvedUnits
import com.ephemeris.helios.utils.datastore.SettingsDataStore
import com.ephemeris.helios.utils.datastore.TimeFormatPreference
import com.ephemeris.helios.utils.location.Coordinates
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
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
    private val settingsDataStore: SettingsDataStore,
) : ViewModel() {

    val coordinates: StateFlow<Coordinates?> = locationRepository.coordinates
    val isDataStoreLoaded: StateFlow<Boolean> = locationRepository.isLoaded
    val locationStatus: StateFlow<LocationStatus> = locationRepository.locationStatus
    val isContinuousGPSTrackingEnabled: StateFlow<Boolean> = locationRepository.isContinuousTrackingEnabled

    val currentTime: StateFlow<ZonedDateTime> = timeRepository.currentTime
    val isAutoUpdateEnabled: StateFlow<Boolean> = timeRepository.isAutoUpdateEnabled

    val isEphemerisReady: StateFlow<Boolean> = ephemerisRepository.isReady

    val appSettings: StateFlow<AppSettings> = settingsDataStore.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AppSettings(),
        )

    val coordinateFormat: StateFlow<CoordinateFormat> = settingsDataStore.settingsFlow
        .map { it.coordinateFormat }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = CoordinateFormat.DECIMAL,
        )

    val customTimezoneId: StateFlow<String?> = settingsDataStore.settingsFlow
        .map { it.customTimezoneId }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null,
        )

    val atmosphericConditions: StateFlow<AtmosphericConditions> = settingsDataStore.settingsFlow
        .map { it.atmosphericConditions }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AtmosphericConditions.DEFAULT,
        )

    fun saveCoordinates(
        coordinates: Coordinates,
        isFromGPS: Boolean = false,
        fetchAltitude: Boolean = !isFromGPS,
    ) {
        locationRepository.saveCoordinates(coordinates, isFromGPS, fetchAltitude)
    }

    fun toggleCoordinateFormat() {
        val nextFormat = coordinateFormat.value.next()
        viewModelScope.launch {
            settingsDataStore.setCoordinateFormat(nextFormat)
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

    fun onLocationRequestStarted() = locationRepository.onLocationRequestStarted()

    fun onLocationRequestFailed() = locationRepository.onLocationRequestFailed()

    fun setContinuousTracking(enabled: Boolean) = locationRepository.setContinuousTracking(enabled)

    fun setTime(time: ZonedDateTime) = timeRepository.setTime(time)

    fun setAutoUpdateEnabled(enabled: Boolean) = timeRepository.setAutoUpdateEnabled(enabled)

    fun resetToNow() = timeRepository.resetToNow()
}

package com.ephemeris.helios.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ephemeris.helios.data.DailyEphemerisBundle
import com.ephemeris.helios.data.EphemerisRepository
import com.ephemeris.helios.data.LocationRepository
import com.ephemeris.helios.data.MoonUiData
import com.ephemeris.helios.data.SunUiData
import com.ephemeris.helios.data.TimeRepository
import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.LiveUpdatesData
import com.ephemeris.helios.utils.calc.LocalDayTimeline
import com.ephemeris.helios.utils.datastore.AppSettings
import com.ephemeris.helios.utils.datastore.ColorTempMode
import com.ephemeris.helios.utils.datastore.IlluminanceMode
import com.ephemeris.helios.utils.datastore.SettingsDataStore
import com.ephemeris.helios.utils.getSunPhase
import com.ephemeris.helios.utils.location.Coordinates
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

data class PhotoUiState(
    val currentTime: ZonedDateTime,
    val coordinates: Coordinates,
    val sun: SunUiData,
    val moon: MoonUiData,
    val atmosphericConditions: AtmosphericConditions = AtmosphericConditions.DEFAULT,
    val illuminanceMode: IlluminanceMode = IlluminanceMode.GLOBAL,
    val colorTempMode: ColorTempMode = ColorTempMode.DIRECT,
)

class PhotoViewModel(
    locationRepository: LocationRepository,
    private val timeRepository: TimeRepository,
    ephemerisRepository: EphemerisRepository,
    private val settingsDataStore: SettingsDataStore,
) : ViewModel() {

    val uiState: StateFlow<PhotoUiState?> = combine(
        timeRepository.currentTime,
        locationRepository.coordinates,
        ephemerisRepository.dailyData,
        ephemerisRepository.liveUpdates,
        settingsDataStore.settingsFlow,
    ) { time, coords, daily, live, settings ->
        buildState(time, coords, daily, live, settings)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = buildState(
            time = timeRepository.currentTime.value,
            coords = locationRepository.coordinates.value,
            daily = ephemerisRepository.dailyData.value,
            live = ephemerisRepository.liveUpdates.value,
            settings = AppSettings(),
        ),
    )

    fun cycleIlluminanceMode() {
        val current = uiState.value?.illuminanceMode ?: IlluminanceMode.GLOBAL
        viewModelScope.launch {
            settingsDataStore.setIlluminanceMode(current.next())
        }
    }

    fun cycleColorTempMode() {
        val current = uiState.value?.colorTempMode ?: ColorTempMode.DIRECT
        viewModelScope.launch {
            settingsDataStore.setColorTempMode(current.next())
        }
    }

    fun jumpToDecimalHour(hour: Double) {
        val state = uiState.value ?: return
        if (!hour.isFinite()) return
        val normalized = ((hour % 24.0) + 24.0) % 24.0
        val targetTime = LocalDayTimeline(state.currentTime.toLocalDate(), state.currentTime.zone)
            .elapsedHourToZonedDateTime(normalized)
        timeRepository.travelTo(targetTime)
    }

    fun jumpToSolarMidnight(elapsedHours: Double? = null) {
        val state = uiState.value ?: return
        val solarMidnightElapsedHours = elapsedHours ?: state.sun.events.solarMidnightElapsedHours ?: return
        if (!solarMidnightElapsedHours.isFinite()) return

        val targetTime = LocalDayTimeline(state.currentTime.toLocalDate(), state.currentTime.zone)
            .elapsedHourToZonedDateTime(solarMidnightElapsedHours)
        timeRepository.travelTo(targetTime)
    }

    private fun buildState(
        time: ZonedDateTime,
        coords: Coordinates?,
        daily: DailyEphemerisBundle?,
        live: LiveUpdatesData?,
        settings: AppSettings,
    ): PhotoUiState? {
        if (coords == null || daily == null || live == null) return null
        return PhotoUiState(
            currentTime = time,
            coordinates = coords,
            sun = SunUiData(
                live = live.sun,
                daily = daily.sun,
                phase = getSunPhase(live.sun.position.altitude, coords.sunApparentHorizonAlt).desc,
            ),
            moon = MoonUiData(
                live = live.moon,
                daily = daily.moon,
            ),
            atmosphericConditions = settings.atmosphericConditions,
            illuminanceMode = settings.illuminanceMode,
            colorTempMode = settings.colorTempMode,
        )
    }
}

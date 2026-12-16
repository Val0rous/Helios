package com.ephemeris.helios.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ephemeris.helios.data.EphemerisRepository
import com.ephemeris.helios.data.LocationRepository
import com.ephemeris.helios.data.MoonDailyData
import com.ephemeris.helios.data.MoonUiData
import com.ephemeris.helios.data.TimeRepository
import com.ephemeris.helios.data.WeatherRepository
import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.EclipseEphemeris
import com.ephemeris.helios.utils.calc.LocalDayTimeline
import com.ephemeris.helios.utils.calc.MoonLiveSnapshot
import com.ephemeris.helios.utils.datastore.AppSettings
import com.ephemeris.helios.utils.datastore.MeasurementUnitSystem
import com.ephemeris.helios.utils.datastore.MoonColorTempMode
import com.ephemeris.helios.utils.datastore.MoonDeclinationMode
import com.ephemeris.helios.utils.datastore.MoonDistanceUnit
import com.ephemeris.helios.utils.datastore.MoonIlluminanceMode
import com.ephemeris.helios.utils.datastore.ResolvedUnits
import com.ephemeris.helios.utils.datastore.SettingsDataStore
import com.ephemeris.helios.utils.location.Coordinates
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

data class MoonUiState(
    val currentTime: ZonedDateTime,
    val coordinates: Coordinates,
    val moon: MoonUiData,
    val illuminanceMode: MoonIlluminanceMode = MoonIlluminanceMode.GLOBAL,
    val colorTempMode: MoonColorTempMode = MoonColorTempMode.PURKINJE,
    val declinationMode: MoonDeclinationMode = MoonDeclinationMode.GEOCENTRIC,
    val distanceUnit: MoonDistanceUnit = MoonDistanceUnit.KM,
    val atmosphericConditions: AtmosphericConditions = AtmosphericConditions.DEFAULT,
    val unitSystem: MeasurementUnitSystem = MeasurementUnitSystem.SYSTEM,
    val customUnits: ResolvedUnits = ResolvedUnits.METRIC,
    val lunarEclipseToday: EclipseEphemeris.LocalEclipseEvent.Lunar? = null,
    val liveLunarEclipse: EclipseEphemeris.InstantEclipseState.Lunar? = null,
)

class MoonViewModel(
    locationRepository: LocationRepository,
    private val timeRepository: TimeRepository,
    ephemerisRepository: EphemerisRepository,
    weatherRepository: WeatherRepository,
    private val settingsDataStore: SettingsDataStore,
) : ViewModel() {

    val uiState: StateFlow<MoonUiState?> = combine(
        timeRepository.currentTime,
        locationRepository.coordinates,
        ephemerisRepository.dailyData,
        ephemerisRepository.liveUpdates,
        combine(
            ephemerisRepository.eclipseToday,
            settingsDataStore.settingsFlow,
            weatherRepository.effectiveAtmosphericConditions,
        ) { eclipseToday, settings, effectiveConditions -> Triple(eclipseToday, settings, effectiveConditions) },
    ) { time, coords, daily, live, (eclipseToday, settings, effectiveConditions) ->
        buildState(
            time = time,
            coords = coords,
            moonDaily = daily?.moon,
            moonLive = live?.moon,
            eclipseToday = eclipseToday as? EclipseEphemeris.LocalEclipseEvent.Lunar,
            liveEclipse = live?.eclipseState as? EclipseEphemeris.InstantEclipseState.Lunar,
            settings = settings,
            effectiveConditions = effectiveConditions,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = buildState(
            time = timeRepository.currentTime.value,
            coords = locationRepository.coordinates.value,
            moonDaily = ephemerisRepository.dailyData.value?.moon,
            moonLive = ephemerisRepository.liveUpdates.value?.moon,
            eclipseToday = ephemerisRepository.eclipseToday.value as? EclipseEphemeris.LocalEclipseEvent.Lunar,
            liveEclipse = ephemerisRepository.liveUpdates.value?.eclipseState as? EclipseEphemeris.InstantEclipseState.Lunar,
            settings = AppSettings(),
            effectiveConditions = weatherRepository.effectiveAtmosphericConditions.value,
        ),
    )

    fun cycleIlluminanceMode() {
        val current = uiState.value?.illuminanceMode ?: MoonIlluminanceMode.GLOBAL
        viewModelScope.launch {
            settingsDataStore.setMoonIlluminanceMode(current.next())
        }
    }

    fun cycleColorTempMode() {
        val current = uiState.value?.colorTempMode ?: MoonColorTempMode.PURKINJE
        viewModelScope.launch {
            settingsDataStore.setMoonColorTempMode(current.next())
        }
    }

    fun cycleDeclinationMode() {
        val current = uiState.value?.declinationMode ?: MoonDeclinationMode.GEOCENTRIC
        viewModelScope.launch {
            settingsDataStore.setMoonDeclinationMode(current.next())
        }
    }

    fun toggleDistanceUnit() {
        val current = uiState.value?.distanceUnit ?: MoonDistanceUnit.KM
        viewModelScope.launch {
            settingsDataStore.setMoonDistanceUnit(current.next())
        }
    }

    fun jumpToCulmination() {
        val state = uiState.value ?: return
        val culminationElapsedHours = state.moon.events.culminationElapsedHours ?: return
        if (!culminationElapsedHours.isFinite()) return

        val targetTime = LocalDayTimeline(state.currentTime.toLocalDate(), state.currentTime.zone)
            .elapsedHourToZonedDateTime(culminationElapsedHours)
        timeRepository.travelTo(targetTime)
    }

    fun jumpToTime(targetTime: ZonedDateTime) {
        timeRepository.travelTo(targetTime)
    }

    private fun buildState(
        time: ZonedDateTime,
        coords: Coordinates?,
        moonDaily: MoonDailyData?,
        moonLive: MoonLiveSnapshot?,
        eclipseToday: EclipseEphemeris.LocalEclipseEvent.Lunar?,
        liveEclipse: EclipseEphemeris.InstantEclipseState.Lunar?,
        settings: AppSettings,
        effectiveConditions: AtmosphericConditions,
    ): MoonUiState? {
        if (coords == null || moonDaily == null || moonLive == null) return null
        return MoonUiState(
            currentTime = time,
            coordinates = coords,
            moon = MoonUiData(
                live = moonLive,
                daily = moonDaily,
            ),
            illuminanceMode = settings.moonIlluminanceMode,
            colorTempMode = settings.moonColorTempMode,
            declinationMode = settings.moonDeclinationMode,
            distanceUnit = settings.moonDistanceUnit,
            atmosphericConditions = effectiveConditions,
            unitSystem = settings.unitSystem,
            customUnits = settings.customUnits,
            lunarEclipseToday = eclipseToday,
            liveLunarEclipse = liveEclipse,
        )
    }
}

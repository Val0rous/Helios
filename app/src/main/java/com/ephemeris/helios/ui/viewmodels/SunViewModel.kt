package com.ephemeris.helios.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ephemeris.helios.data.EphemerisRepository
import com.ephemeris.helios.data.LocationRepository
import com.ephemeris.helios.data.SunDailyData
import com.ephemeris.helios.data.SunUiData
import com.ephemeris.helios.data.TimeRepository
import com.ephemeris.helios.data.WeatherRepository
import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.EclipseEphemeris
import com.ephemeris.helios.utils.calc.LocalDayTimeline
import com.ephemeris.helios.utils.calc.SunLiveSnapshot
import com.ephemeris.helios.utils.datastore.AppSettings
import com.ephemeris.helios.utils.datastore.ColorTempMode
import com.ephemeris.helios.utils.datastore.DistanceUnit
import com.ephemeris.helios.utils.datastore.IlluminanceMode
import com.ephemeris.helios.utils.datastore.IrradianceMode
import com.ephemeris.helios.utils.datastore.MeasurementUnitSystem
import com.ephemeris.helios.utils.datastore.ResolvedUnits
import com.ephemeris.helios.utils.datastore.SettingsDataStore
import com.ephemeris.helios.utils.getSunPhase
import com.ephemeris.helios.utils.location.Coordinates
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

data class SunUiState(
    val currentTime: ZonedDateTime,
    val coordinates: Coordinates,
    val sun: SunUiData,
    val irradianceMode: IrradianceMode = IrradianceMode.DIRECT,
    val illuminanceMode: IlluminanceMode = IlluminanceMode.GLOBAL,
    val colorTempMode: ColorTempMode = ColorTempMode.DIRECT,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
    val atmosphericConditions: AtmosphericConditions = AtmosphericConditions.DEFAULT,
    val unitSystem: MeasurementUnitSystem = MeasurementUnitSystem.SYSTEM,
    val customUnits: ResolvedUnits = ResolvedUnits.METRIC,
    val solarEclipseToday: EclipseEphemeris.LocalEclipseEvent.Solar? = null,
    val liveSolarEclipse: EclipseEphemeris.InstantEclipseState.Solar? = null,
)

class SunViewModel(
    locationRepository: LocationRepository,
    private val timeRepository: TimeRepository,
    ephemerisRepository: EphemerisRepository,
    weatherRepository: WeatherRepository,
    private val settingsDataStore: SettingsDataStore,
) : ViewModel() {

    val uiState: StateFlow<SunUiState?> = combine(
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
            sunDaily = daily?.sun,
            sunLive = live?.sun,
            eclipseToday = eclipseToday as? EclipseEphemeris.LocalEclipseEvent.Solar,
            liveEclipse = live?.eclipseState as? EclipseEphemeris.InstantEclipseState.Solar,
            settings = settings,
            effectiveConditions = effectiveConditions,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = buildState(
            time = timeRepository.currentTime.value,
            coords = locationRepository.coordinates.value,
            sunDaily = ephemerisRepository.dailyData.value?.sun,
            sunLive = ephemerisRepository.liveUpdates.value?.sun,
            eclipseToday = ephemerisRepository.eclipseToday.value as? EclipseEphemeris.LocalEclipseEvent.Solar,
            liveEclipse = ephemerisRepository.liveUpdates.value?.eclipseState as? EclipseEphemeris.InstantEclipseState.Solar,
            settings = AppSettings(),
            effectiveConditions = weatherRepository.effectiveAtmosphericConditions.value,
        ),
    )

    fun cycleIrradianceMode() {
        val current = uiState.value?.irradianceMode ?: IrradianceMode.DIRECT
        viewModelScope.launch {
            settingsDataStore.setIrradianceMode(current.next())
        }
    }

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

    fun toggleDistanceUnit() {
        val current = uiState.value?.distanceUnit ?: DistanceUnit.KM
        viewModelScope.launch {
            settingsDataStore.setDistanceUnit(current.next())
        }
    }

    fun jumpToSolarNoon() {
        val state = uiState.value ?: return
        val solarNoonElapsedHours = state.sun.events.solarNoonElapsedHours
        if (!solarNoonElapsedHours.isFinite()) return

        val targetTime = LocalDayTimeline(state.currentTime.toLocalDate(), state.currentTime.zone)
            .elapsedHourToZonedDateTime(solarNoonElapsedHours)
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

    fun jumpToTime(targetTime: ZonedDateTime) {
        timeRepository.travelTo(targetTime)
    }

    private fun buildState(
        time: ZonedDateTime,
        coords: Coordinates?,
        sunDaily: SunDailyData?,
        sunLive: SunLiveSnapshot?,
        eclipseToday: EclipseEphemeris.LocalEclipseEvent.Solar?,
        liveEclipse: EclipseEphemeris.InstantEclipseState.Solar?,
        settings: AppSettings,
        effectiveConditions: AtmosphericConditions,
    ): SunUiState? {
        if (coords == null || sunDaily == null || sunLive == null) return null
        return SunUiState(
            currentTime = time,
            coordinates = coords,
            sun = SunUiData(
                live = sunLive,
                daily = sunDaily,
                phase = getSunPhase(sunLive.position.altitude, coords.sunApparentHorizonAlt).desc,
            ),
            irradianceMode = settings.irradianceMode,
            illuminanceMode = settings.illuminanceMode,
            colorTempMode = settings.colorTempMode,
            distanceUnit = settings.distanceUnit,
            atmosphericConditions = effectiveConditions,
            unitSystem = settings.unitSystem,
            customUnits = settings.customUnits,
            solarEclipseToday = eclipseToday,
            liveSolarEclipse = liveEclipse,
        )
    }
}

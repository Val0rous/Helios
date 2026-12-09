package com.ephemeris.helios.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ephemeris.helios.data.EphemerisRepository
import com.ephemeris.helios.data.ExposureSessionRepository
import com.ephemeris.helios.data.ExposureTimerBarState
import com.ephemeris.helios.data.LocationRepository
import com.ephemeris.helios.data.SunUiData
import com.ephemeris.helios.data.SunbathingTimerRuntime
import com.ephemeris.helios.data.TimeRepository
import com.ephemeris.helios.data.VitaminDSessionRuntime
import com.ephemeris.helios.data.WeatherRepository
import com.ephemeris.helios.data.WeatherState
import com.ephemeris.helios.utils.calc.ActivityAdvice
import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.BurnTimeEstimate
import com.ephemeris.helios.utils.calc.ClothingCoverage
import com.ephemeris.helios.utils.calc.CoverageSummary
import com.ephemeris.helios.utils.calc.ExposureEngine
import com.ephemeris.helios.utils.calc.FitzpatrickSkinType
import com.ephemeris.helios.utils.calc.HorizontalSunAlignment
import com.ephemeris.helios.utils.calc.LiveHourlyCalibration
import com.ephemeris.helios.utils.calc.OutdoorActivity
import com.ephemeris.helios.utils.calc.ProtectionAccessory
import com.ephemeris.helios.utils.calc.RotationTimerMode
import com.ephemeris.helios.utils.calc.SpfOption
import com.ephemeris.helios.utils.calc.SunbathingPosition
import com.ephemeris.helios.utils.calc.SunbathingSchedule
import com.ephemeris.helios.utils.calc.TanningEstimate
import com.ephemeris.helios.utils.calc.VitaminDEstimate
import com.ephemeris.helios.utils.datastore.AppSettings
import com.ephemeris.helios.utils.datastore.MeasurementUnitSystem
import com.ephemeris.helios.utils.datastore.ResolvedUnits
import com.ephemeris.helios.utils.datastore.SettingsDataStore
import com.ephemeris.helios.utils.getSunPhase
import com.ephemeris.helios.utils.location.Coordinates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

data class SunbathingTimerConfig(
    val mode: RotationTimerMode = RotationTimerMode.FIXED,
    val alignment: HorizontalSunAlignment = HorizontalSunAlignment.INLINE,
    val fixedMinutesPerSegment: Int = 20,
    val orderedEnabledPositions: List<SunbathingPosition> = SunbathingPosition.entries.toList(),
    val breakEnabled: Boolean = false,
    val breakMinutes: Int = 4,
    val soundAlertEnabled: Boolean = false,
    val soundAlertBeeps: Int = 1,
)

data class ExposureUiState(
    val currentTime: ZonedDateTime,
    val isAutoUpdateEnabled: Boolean,
    val coordinates: Coordinates,
    val sun: SunUiData,
    val effectiveConditions: AtmosphericConditions,
    val useLiveWeather: Boolean,
    val isLiveWeatherApplied: Boolean,
    val isLiveWeatherPausedByTimeMachine: Boolean,
    val weatherState: WeatherState,
    val unitSystem: MeasurementUnitSystem,
    val customUnits: ResolvedUnits,
    val skinType: FitzpatrickSkinType,
    val medMultiplier: Double,
    val spf: SpfOption,
    val clothing: ClothingCoverage,
    val accessories: Set<ProtectionAccessory>,
    val activity: OutdoorActivity,
    val vitaminDGoalIu: Int,
    val burnEstimate: BurnTimeEstimate,
    val tanningEstimate: TanningEstimate,
    val vitaminDEstimate: VitaminDEstimate,
    val timerSessionVitaminDIu: Int,
    val coverage: CoverageSummary,
    val advice: ActivityAdvice,
    val timerConfig: SunbathingTimerConfig,
    val previewSchedule: SunbathingSchedule,
    val skinTypeExpanded: Boolean = true,
    val spfExpanded: Boolean = true,
    val coverageExpanded: Boolean = true,
    val vitaminDGoalExpanded: Boolean = true,
)

private data class BurnCacheKey(
    val minuteEpoch: Long,
    val coords: Coordinates,
    val conditions: AtmosphericConditions,
    val liveCalibration: LiveHourlyCalibration?,
    val skinType: FitzpatrickSkinType,
    val medMultiplier: Double,
    val spf: SpfOption,
    val activity: OutdoorActivity,
)

private data class TanningCacheKey(
    val minuteEpoch: Long,
    val coords: Coordinates,
    val conditions: AtmosphericConditions,
    val liveCalibration: LiveHourlyCalibration?,
    val skinType: FitzpatrickSkinType,
    val medMultiplier: Double,
    val spf: SpfOption,
    val plannedPerSideMinutes: Int?,
    val plannedMedPercentRounded: Int?,
)

private data class VitaminDCacheKey(
    val minuteEpoch: Long,
    val coords: Coordinates,
    val conditions: AtmosphericConditions,
    val liveCalibration: LiveHourlyCalibration?,
    val skinType: FitzpatrickSkinType,
    val spf: SpfOption,
    val exposedPercent: Int,
    val goalIu: Int,
    val protectedBurnMinutes: Int?,
)

private data class ScheduleCacheKey(
    val minuteEpoch: Long,
    val coords: Coordinates,
    val conditions: AtmosphericConditions,
    val liveCalibration: LiveHourlyCalibration?,
    val skinType: FitzpatrickSkinType,
    val medMultiplier: Double,
    val spf: SpfOption,
    val config: SunbathingTimerConfig,
)

private data class TimerVitDCacheKey(
    val minuteEpoch: Long,
    val coords: Coordinates,
    val conditions: AtmosphericConditions,
    val liveCalibration: LiveHourlyCalibration?,
    val skinType: FitzpatrickSkinType,
    val spf: SpfOption,
    val exposedPercent: Int,
    val durationMinutes: Int,
)

private data class WeatherStatusBundle(
    val effectiveConditions: AtmosphericConditions,
    val weatherState: WeatherState,
    val isLiveApplied: Boolean,
    val isPausedByTimeMachine: Boolean,
    val liveCalibration: LiveHourlyCalibration?,
)

private data class EphemerisTimeBundle(
    val currentTime: ZonedDateTime,
    val isAutoUpdate: Boolean,
    val coords: Coordinates?,
    val sun: SunUiData?,
)

class ExposureViewModel(
    locationRepository: LocationRepository,
    timeRepository: TimeRepository,
    ephemerisRepository: EphemerisRepository,
    private val weatherRepository: WeatherRepository,
    private val settingsDataStore: SettingsDataStore,
    private val exposureSessionRepository: ExposureSessionRepository,
) : ViewModel() {

    val timerRuntime: StateFlow<SunbathingTimerRuntime> = exposureSessionRepository.timerRuntime
    val vitaminDSession: StateFlow<VitaminDSessionRuntime> = exposureSessionRepository.vitaminDSession
    val barState: StateFlow<ExposureTimerBarState> = exposureSessionRepository.barState

    @Volatile private var cachedBurnKey: BurnCacheKey? = null
    @Volatile private var cachedBurnValue: BurnTimeEstimate? = null
    @Volatile private var cachedTanningKey: TanningCacheKey? = null
    @Volatile private var cachedTanningValue: TanningEstimate? = null
    @Volatile private var cachedVitaminDKey: VitaminDCacheKey? = null
    @Volatile private var cachedVitaminDValue: VitaminDEstimate? = null
    @Volatile private var cachedScheduleKey: ScheduleCacheKey? = null
    @Volatile private var cachedScheduleValue: SunbathingSchedule? = null
    @Volatile private var cachedTimerVitDKey: TimerVitDCacheKey? = null
    @Volatile private var cachedTimerVitDValue: Int? = null

    private val ephemerisTimeFlow = combine(
        timeRepository.currentTime,
        timeRepository.isAutoUpdateEnabled,
        locationRepository.coordinates,
        ephemerisRepository.dailyData,
        ephemerisRepository.liveUpdates,
    ) { time, isAuto, coords, daily, live ->
        val sun = if (coords != null && daily != null && live != null) {
            SunUiData(
                live = live.sun,
                daily = daily.sun,
                phase = getSunPhase(live.sun.position.altitude, coords.sunApparentHorizonAlt).desc,
            )
        } else {
            null
        }
        EphemerisTimeBundle(time, isAuto, coords, sun)
    }

    private val weatherBundleFlow = combine(
        weatherRepository.effectiveAtmosphericConditions,
        weatherRepository.weatherState,
        weatherRepository.isLiveWeatherApplied,
        weatherRepository.isLiveWeatherPausedByTimeMachine,
        weatherRepository.liveHourlyCalibration,
    ) { conditions, state, applied, paused, liveCal ->
        WeatherStatusBundle(conditions, state, applied, paused, liveCal)
    }

    val uiState: StateFlow<ExposureUiState?> = combine(
        ephemerisTimeFlow,
        weatherBundleFlow,
        settingsDataStore.settingsFlow,
    ) { eph, weather, settings ->
        buildState(eph, weather, settings)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null,
        )

    fun ensureWeatherLoaded(force: Boolean = false) {
        weatherRepository.ensureFresh(force = force)
    }

    fun setSkinType(skinType: FitzpatrickSkinType) {
        viewModelScope.launch {
            settingsDataStore.setExposureSkinType(skinType)
        }
    }

    fun setMedMultiplier(multiplier: Double) {
        val snapped = (kotlin.math.round(multiplier / ExposureEngine.MED_MULTIPLIER_STEP) *
            ExposureEngine.MED_MULTIPLIER_STEP)
            .coerceIn(ExposureEngine.MIN_MED_MULTIPLIER, ExposureEngine.MAX_MED_MULTIPLIER)
        viewModelScope.launch {
            settingsDataStore.setExposureMedMultiplier(snapped)
        }
    }

    fun setSpf(spf: SpfOption) {
        viewModelScope.launch {
            settingsDataStore.setExposureSpf(spf)
        }
    }

    fun setClothing(clothing: ClothingCoverage) {
        viewModelScope.launch {
            settingsDataStore.setExposureClothing(clothing)
        }
    }

    fun setSkinTypeExpanded(expanded: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setExposureSkinTypeExpanded(expanded)
        }
    }

    fun setSpfExpanded(expanded: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setExposureSpfExpanded(expanded)
        }
    }

    fun setCoverageExpanded(expanded: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setExposureCoverageExpanded(expanded)
        }
    }

    fun setVitaminDGoalExpanded(expanded: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setExposureVitaminDGoalExpanded(expanded)
        }
    }

    fun toggleAccessory(accessory: ProtectionAccessory) {
        val current = uiState.value?.accessories ?: setOf(ProtectionAccessory.SUNGLASSES)
        val updated = if (accessory in current) current - accessory else current + accessory
        viewModelScope.launch {
            settingsDataStore.setExposureAccessories(updated)
        }
    }

    fun setActivity(activity: OutdoorActivity) {
        exposureSessionRepository.onActivityChanged(activity, uiState.value?.previewSchedule)
        viewModelScope.launch {
            settingsDataStore.setExposureActivity(activity)
        }
    }

    fun setVitaminDGoalIu(goalIu: Int) {
        val clamped = goalIu.coerceIn(
            ExposureEngine.VITAMIN_D_MIN_GOAL_IU,
            ExposureEngine.VITAMIN_D_MAX_GOAL_IU,
        )
        viewModelScope.launch {
            settingsDataStore.setExposureVitaminDGoalIu(clamped)
        }
    }

    // --- Unified synced Exposure (Vitamin D + Sunbathing) session controls ---

    fun toggleExposure() {
        exposureSessionRepository.toggleExposure(uiState.value?.previewSchedule)
    }

    fun resetExposure() {
        exposureSessionRepository.resetExposure()
    }

    fun skipToNextSegment() {
        exposureSessionRepository.skipToNextSegment(uiState.value?.previewSchedule)
    }

    fun refreshNotification() {
        exposureSessionRepository.refreshNotification()
    }

    // --- Sunbathing rotation timer configuration (persisted to DataStore) ---

    fun setTimerMode(mode: RotationTimerMode) {
        exposureSessionRepository.resetForTimerConfigChange()
        viewModelScope.launch {
            settingsDataStore.setExposureTimerMode(mode)
        }
    }

    fun setHorizontalAlignment(alignment: HorizontalSunAlignment) {
        exposureSessionRepository.onHorizontalAlignmentChanged(alignment)
        viewModelScope.launch {
            settingsDataStore.setExposureSunAlignment(alignment)
        }
    }

    fun setFixedMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(1, 120)
        exposureSessionRepository.resetForTimerConfigChange()
        viewModelScope.launch {
            settingsDataStore.setExposureTimerIntervalMinutes(clamped)
        }
    }

    fun setBreakMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(0, 180)
        exposureSessionRepository.resetForTimerConfigChange()
        viewModelScope.launch {
            settingsDataStore.setExposureBreakMinutes(clamped)
        }
    }

    fun setSoundAlertEnabled(enabled: Boolean) {
        if (enabled) {
            val beeps = uiState.value?.timerConfig?.soundAlertBeeps ?: 1
            exposureSessionRepository.previewSoundAlert(beeps)
        }
        viewModelScope.launch {
            settingsDataStore.setExposureSoundAlertEnabled(enabled)
        }
    }

    fun setSoundAlertBeeps(beeps: Int) {
        val clamped = beeps.coerceIn(1, 3)
        exposureSessionRepository.previewSoundAlert(clamped)
        viewModelScope.launch {
            settingsDataStore.setExposureSoundAlertBeeps(clamped)
        }
    }

    fun togglePosition(position: SunbathingPosition) {
        exposureSessionRepository.resetForTimerConfigChange()
        val current = uiState.value?.timerConfig?.orderedEnabledPositions
            ?: SunbathingPosition.entries.toList()
        val next = if (position in current) current - position else current + position
        viewModelScope.launch {
            settingsDataStore.setExposureTimerPositions(next)
        }
    }

    fun movePositionUp(position: SunbathingPosition) {
        exposureSessionRepository.resetForTimerConfigChange()
        val list = (uiState.value?.timerConfig?.orderedEnabledPositions
            ?: SunbathingPosition.entries.toList()).toMutableList()
        val idx = list.indexOf(position)
        if (idx > 0) {
            val item = list.removeAt(idx)
            list.add(idx - 1, item)
            viewModelScope.launch {
                settingsDataStore.setExposureTimerPositions(list)
            }
        }
    }

    fun movePositionDown(position: SunbathingPosition) {
        exposureSessionRepository.resetForTimerConfigChange()
        val list = (uiState.value?.timerConfig?.orderedEnabledPositions
            ?: SunbathingPosition.entries.toList()).toMutableList()
        val idx = list.indexOf(position)
        if (idx in 0 until list.lastIndex) {
            val item = list.removeAt(idx)
            list.add(idx + 1, item)
            viewModelScope.launch {
                settingsDataStore.setExposureTimerPositions(list)
            }
        }
    }

    private fun buildState(
        eph: EphemerisTimeBundle,
        weather: WeatherStatusBundle,
        settings: AppSettings,
    ): ExposureUiState? {
        val coords = eph.coords ?: return null
        val sun = eph.sun ?: return null
        val timerCfg = SunbathingTimerConfig(
            mode = settings.exposureTimerMode,
            alignment = settings.exposureSunAlignment,
            fixedMinutesPerSegment = settings.exposureTimerIntervalMinutes,
            orderedEnabledPositions = settings.exposureTimerPositions,
            breakEnabled = settings.exposureBreakEnabled,
            breakMinutes = settings.exposureBreakMinutes,
            soundAlertEnabled = settings.exposureSoundAlertEnabled,
            soundAlertBeeps = settings.exposureSoundAlertBeeps,
        )

        val minuteBucket = eph.currentTime.toEpochSecond() / 60L
        val liveCal = weather.liveCalibration?.takeIf {
            it.appliesTo(eph.currentTime.toLocalDate(), eph.currentTime.zone)
        }
        val burnKey = BurnCacheKey(
            minuteEpoch = minuteBucket,
            coords = coords,
            conditions = weather.effectiveConditions,
            liveCalibration = liveCal,
            skinType = settings.exposureSkinType,
            medMultiplier = settings.exposureMedMultiplier,
            spf = settings.exposureSpf,
            activity = settings.exposureActivity,
        )
        val burnEstimate = if (burnKey == cachedBurnKey && cachedBurnValue != null) {
            cachedBurnValue!!
        } else {
            ExposureEngine.calculateBurnTime(
                startTime = eph.currentTime,
                coordinates = coords,
                conditions = weather.effectiveConditions,
                skinType = settings.exposureSkinType,
                spf = settings.exposureSpf,
                activity = settings.exposureActivity,
                currentUviOverride = sun.metrics.uvIntensity,
                medMultiplier = settings.exposureMedMultiplier,
                liveCalibration = liveCal,
            ).also {
                cachedBurnKey = burnKey
                cachedBurnValue = it
            }
        }

        val schedKey = ScheduleCacheKey(
            minuteEpoch = minuteBucket,
            coords = coords,
            conditions = weather.effectiveConditions,
            liveCalibration = liveCal,
            skinType = settings.exposureSkinType,
            medMultiplier = settings.exposureMedMultiplier,
            spf = settings.exposureSpf,
            config = timerCfg.copy(soundAlertEnabled = false, soundAlertBeeps = 1),
        )
        val previewSchedule = if (schedKey == cachedScheduleKey && cachedScheduleValue != null) {
            cachedScheduleValue!!
        } else {
            ExposureEngine.buildSunbathingSchedule(
                mode = timerCfg.mode,
                orderedPositions = timerCfg.orderedEnabledPositions,
                alignment = timerCfg.alignment,
                fixedMinutesPerSegment = timerCfg.fixedMinutesPerSegment,
                startTime = eph.currentTime,
                coordinates = coords,
                conditions = weather.effectiveConditions,
                skinType = settings.exposureSkinType,
                spf = settings.exposureSpf,
                targetMedFraction = null,
                medMultiplier = settings.exposureMedMultiplier,
                breakAfterEachMinutes = if (timerCfg.breakEnabled) timerCfg.breakMinutes else 0,
                liveCalibration = liveCal,
            ).also {
                cachedScheduleKey = schedKey
                cachedScheduleValue = it
            }
        }

        val plannedPerSideMinutes = previewSchedule.peakSideExposureMinutes
            ?: timerCfg.fixedMinutesPerSegment
        val plannedPerSideMedPercent = previewSchedule.peakSideMedPercent
        val tanningKey = TanningCacheKey(
            minuteEpoch = minuteBucket,
            coords = coords,
            conditions = weather.effectiveConditions,
            liveCalibration = liveCal,
            skinType = settings.exposureSkinType,
            medMultiplier = settings.exposureMedMultiplier,
            spf = settings.exposureSpf,
            plannedPerSideMinutes = plannedPerSideMinutes,
            plannedMedPercentRounded = plannedPerSideMedPercent?.let { kotlin.math.round(it * 10.0).toInt() },
        )
        val tanningEstimate = if (tanningKey == cachedTanningKey && cachedTanningValue != null) {
            cachedTanningValue!!
        } else {
            ExposureEngine.calculateTanningWindow(
                startTime = eph.currentTime,
                coordinates = coords,
                conditions = weather.effectiveConditions,
                skinType = settings.exposureSkinType,
                spf = settings.exposureSpf,
                currentUviOverride = sun.metrics.uvIntensity,
                plannedPerSideMinutes = plannedPerSideMinutes,
                plannedPerSideMedPercent = plannedPerSideMedPercent,
                medMultiplier = settings.exposureMedMultiplier,
                liveCalibration = liveCal,
            ).also {
                cachedTanningKey = tanningKey
                cachedTanningValue = it
            }
        }

        val coverage = ExposureEngine.calculateCoverage(
            clothing = settings.exposureClothing,
            accessories = settings.exposureAccessories,
        )

        val vitDKey = VitaminDCacheKey(
            minuteEpoch = minuteBucket,
            coords = coords,
            conditions = weather.effectiveConditions,
            liveCalibration = liveCal,
            skinType = settings.exposureSkinType,
            spf = settings.exposureSpf,
            exposedPercent = coverage.exposedPercent,
            goalIu = settings.exposureVitaminDGoalIu,
            protectedBurnMinutes = burnEstimate.protectedMinutes,
        )
        val vitaminDEstimate = if (vitDKey == cachedVitaminDKey && cachedVitaminDValue != null) {
            cachedVitaminDValue!!
        } else {
            ExposureEngine.calculateVitaminD(
                startTime = eph.currentTime,
                coordinates = coords,
                conditions = weather.effectiveConditions,
                skinType = settings.exposureSkinType,
                spf = settings.exposureSpf,
                exposedPercent = coverage.exposedPercent,
                goalIu = settings.exposureVitaminDGoalIu,
                protectedBurnMinutes = burnEstimate.protectedMinutes,
                liveCalibration = liveCal,
            ).also {
                cachedVitaminDKey = vitDKey
                cachedVitaminDValue = it
            }
        }

        val advice = ExposureEngine.buildActivityAdvice(
            activity = settings.exposureActivity,
            currentUvIndex = sun.metrics.uvIntensity,
            altitudeMeters = coords.altitude,
            conditions = weather.effectiveConditions,
            clothing = settings.exposureClothing,
            accessories = settings.exposureAccessories,
            spf = settings.exposureSpf,
        )

        val timerDurationMin = (previewSchedule.exposureDurationSeconds / 60.0).toInt()
        val timerVitDKey = TimerVitDCacheKey(
            minuteEpoch = minuteBucket,
            coords = coords,
            conditions = weather.effectiveConditions,
            liveCalibration = liveCal,
            skinType = settings.exposureSkinType,
            spf = settings.exposureSpf,
            exposedPercent = coverage.exposedPercent,
            durationMinutes = timerDurationMin,
        )
        val timerSessionVitaminDIu = if (timerVitDKey == cachedTimerVitDKey && cachedTimerVitDValue != null) {
            cachedTimerVitDValue!!
        } else {
            ExposureEngine.estimateVitaminDForDuration(
                startTime = eph.currentTime,
                durationMinutes = timerDurationMin,
                coordinates = coords,
                conditions = weather.effectiveConditions,
                skinType = settings.exposureSkinType,
                spf = settings.exposureSpf,
                exposedPercent = coverage.exposedPercent,
                liveCalibration = liveCal,
            ).also {
                cachedTimerVitDKey = timerVitDKey
                cachedTimerVitDValue = it
            }
        }

        return ExposureUiState(
            currentTime = eph.currentTime,
            isAutoUpdateEnabled = eph.isAutoUpdate,
            coordinates = coords,
            sun = sun,
            effectiveConditions = weather.effectiveConditions,
            useLiveWeather = settings.useLiveWeather,
            isLiveWeatherApplied = weather.isLiveApplied,
            isLiveWeatherPausedByTimeMachine = weather.isPausedByTimeMachine,
            weatherState = weather.weatherState,
            unitSystem = settings.unitSystem,
            customUnits = settings.customUnits,
            skinType = settings.exposureSkinType,
            medMultiplier = settings.exposureMedMultiplier,
            spf = settings.exposureSpf,
            clothing = settings.exposureClothing,
            accessories = settings.exposureAccessories,
            activity = settings.exposureActivity,
            vitaminDGoalIu = settings.exposureVitaminDGoalIu,
            burnEstimate = burnEstimate,
            tanningEstimate = tanningEstimate,
            vitaminDEstimate = vitaminDEstimate,
            timerSessionVitaminDIu = timerSessionVitaminDIu,
            coverage = coverage,
            advice = advice,
            timerConfig = timerCfg,
            previewSchedule = previewSchedule,
            skinTypeExpanded = settings.exposureSkinTypeExpanded,
            spfExpanded = settings.exposureSpfExpanded,
            coverageExpanded = settings.exposureCoverageExpanded,
            vitaminDGoalExpanded = settings.exposureVitaminDGoalExpanded,
        )
    }
}

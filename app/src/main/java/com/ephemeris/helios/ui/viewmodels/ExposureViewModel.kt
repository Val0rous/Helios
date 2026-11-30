package com.ephemeris.helios.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ephemeris.helios.data.EphemerisRepository
import com.ephemeris.helios.data.LocationRepository
import com.ephemeris.helios.data.SunUiData
import com.ephemeris.helios.data.TimeRepository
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import kotlin.time.Duration.Companion.seconds

data class SunbathingTimerConfig(
    val mode: RotationTimerMode = RotationTimerMode.FIXED,
    val alignment: HorizontalSunAlignment = HorizontalSunAlignment.INLINE,
    val fixedMinutesPerSegment: Int = 20,
    val orderedEnabledPositions: List<SunbathingPosition> = SunbathingPosition.entries.toList(),
    val targetTanningFraction: Double? = null,
    val breakEnabled: Boolean = false,
    val breakMinutes: Int = 4,
)

data class SunbathingTimerRuntime(
    val isRunning: Boolean = false,
    val isCompleted: Boolean = false,
    val activeSegmentIndex: Int = 0,
    val remainingSeconds: Int = 0,
    val activeSchedule: SunbathingSchedule? = null,
)

data class VitaminDSessionRuntime(
    val isRunning: Boolean = false,
    val hasStarted: Boolean = false,
    val elapsedSeconds: Int = 0,
    val synthesizedIu: Double = 0.0,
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
)

private data class BurnCacheKey(
    val minuteEpoch: Long,
    val coords: Coordinates,
    val conditions: AtmosphericConditions,
    val skinType: FitzpatrickSkinType,
    val medMultiplier: Double,
    val spf: SpfOption,
    val activity: OutdoorActivity,
)

private data class TanningCacheKey(
    val minuteEpoch: Long,
    val coords: Coordinates,
    val conditions: AtmosphericConditions,
    val skinType: FitzpatrickSkinType,
    val medMultiplier: Double,
    val spf: SpfOption,
    val targetTanningFraction: Double?,
)

private data class VitaminDCacheKey(
    val minuteEpoch: Long,
    val coords: Coordinates,
    val conditions: AtmosphericConditions,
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
    val skinType: FitzpatrickSkinType,
    val medMultiplier: Double,
    val spf: SpfOption,
    val config: SunbathingTimerConfig,
)

private data class TimerVitDCacheKey(
    val minuteEpoch: Long,
    val coords: Coordinates,
    val conditions: AtmosphericConditions,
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
) : ViewModel() {

    private val _timerRuntime = MutableStateFlow(SunbathingTimerRuntime())
    val timerRuntime: StateFlow<SunbathingTimerRuntime> = _timerRuntime.asStateFlow()

    private val _vitaminDSession = MutableStateFlow(VitaminDSessionRuntime())
    val vitaminDSession: StateFlow<VitaminDSessionRuntime> = _vitaminDSession.asStateFlow()

    private var timerJob: Job? = null
    private var vitaminDJob: Job? = null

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
    ) { conditions, state, applied, paused ->
        WeatherStatusBundle(conditions, state, applied, paused)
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

    fun toggleAccessory(accessory: ProtectionAccessory) {
        val current = uiState.value?.accessories ?: setOf(ProtectionAccessory.SUNGLASSES)
        val updated = if (accessory in current) current - accessory else current + accessory
        viewModelScope.launch {
            settingsDataStore.setExposureAccessories(updated)
        }
    }

    fun setActivity(activity: OutdoorActivity) {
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

    // --- Live in-app Vitamin D exposure session tracker (no alarms or notifications) ---

    private fun isSunbathingSessionOngoing(): Boolean {
        val rt = _timerRuntime.value
        return rt.activeSchedule != null && !rt.isCompleted
    }

    fun startOrResumeVitaminDSession() {
        startOrResumeVitaminDSessionInternal()
        if (isSunbathingSessionOngoing() && !_timerRuntime.value.isRunning) {
            startOrResumeTimerInternal()
        }
    }

    fun pauseVitaminDSession() {
        pauseVitaminDSessionInternal()
        if (isSunbathingSessionOngoing()) {
            pauseTimerInternal()
        }
    }

    fun resetVitaminDSession() {
        resetVitaminDSessionInternal()
        if (isSunbathingSessionOngoing()) {
            stopAndResetTimerInternal()
        }
    }

    private fun startOrResumeVitaminDSessionInternal() {
        val current = _vitaminDSession.value
        if (current.isRunning) return
        _vitaminDSession.value = current.copy(isRunning = true, hasStarted = true)
        launchVitaminDTicker()
    }

    private fun pauseVitaminDSessionInternal() {
        vitaminDJob?.cancel()
        vitaminDJob = null
        _vitaminDSession.update { it.copy(isRunning = false) }
    }

    private fun resetVitaminDSessionInternal() {
        vitaminDJob?.cancel()
        vitaminDJob = null
        _vitaminDSession.value = VitaminDSessionRuntime()
    }

    private fun launchVitaminDTicker() {
        vitaminDJob?.cancel()
        vitaminDJob = viewModelScope.launch {
            while (true) {
                delay(1.seconds)
                val rt = _vitaminDSession.value
                if (!rt.isRunning) break
                val timerRt = _timerRuntime.value
                val inShadeBreak = timerRt.isRunning &&
                    timerRt.activeSchedule?.segments
                        ?.getOrNull(timerRt.activeSegmentIndex)
                        ?.isBreak == true
                if (inShadeBreak) continue
                val ratePerMin = uiState.value?.vitaminDEstimate?.currentRateIuPerMin ?: 0.0
                val deltaIu = (ratePerMin / 60.0).coerceAtLeast(0.0)
                _vitaminDSession.value = rt.copy(
                    elapsedSeconds = rt.elapsedSeconds + 1,
                    synthesizedIu = (rt.synthesizedIu + deltaIu)
                        .coerceAtMost(ExposureEngine.VITAMIN_D_DAILY_SYNTHESIS_CAP_IU),
                )
            }
        }
    }

    // --- Sunbathing rotation timer configuration (persisted to DataStore) ---

    fun setTimerMode(mode: RotationTimerMode) {
        resetTimerForConfigChange()
        viewModelScope.launch {
            settingsDataStore.setExposureTimerMode(mode)
        }
    }

    fun setHorizontalAlignment(alignment: HorizontalSunAlignment) {
        // Keep active timer running if user just switches visual alignment label, update schedule metadata
        _timerRuntime.update { rt ->
            rt.activeSchedule?.let { sched ->
                rt.copy(activeSchedule = sched.copy(alignment = alignment))
            } ?: rt
        }
        viewModelScope.launch {
            settingsDataStore.setExposureSunAlignment(alignment)
        }
    }

    fun setFixedMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(5, 60)
        resetTimerForConfigChange()
        viewModelScope.launch {
            settingsDataStore.setExposureTimerIntervalMinutes(clamped)
        }
    }

    fun setTanningTargetFraction(fraction: Double) {
        val snapped = (kotlin.math.round(fraction * 100.0) / 100.0).coerceIn(0.25, 1.0)
        if (uiState.value?.timerConfig?.targetTanningFraction == snapped) return
        viewModelScope.launch {
            settingsDataStore.setExposureTanningTargetFraction(snapped)
        }
    }

    fun setBreakEnabled(enabled: Boolean) {
        resetTimerForConfigChange()
        viewModelScope.launch {
            settingsDataStore.setExposureBreakEnabled(enabled)
        }
    }

    fun setBreakMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(1, 180)
        resetTimerForConfigChange()
        viewModelScope.launch {
            settingsDataStore.setExposureBreakMinutes(clamped)
        }
    }

    fun togglePosition(position: SunbathingPosition) {
        resetTimerForConfigChange()
        val current = uiState.value?.timerConfig?.orderedEnabledPositions
            ?: SunbathingPosition.entries.toList()
        val next = if (position in current) current - position else current + position
        viewModelScope.launch {
            settingsDataStore.setExposureTimerPositions(next)
        }
    }

    fun movePositionUp(position: SunbathingPosition) {
        resetTimerForConfigChange()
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
        resetTimerForConfigChange()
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

    // --- In-app countdown timer controls (no alarms or notifications) ---

    fun startOrResumeTimer() {
        if (startOrResumeTimerInternal()) {
            startOrResumeVitaminDSessionInternal()
        }
    }

    private fun startOrResumeTimerInternal(): Boolean {
        val runtime = _timerRuntime.value
        if (runtime.isRunning) return false

        val schedule = runtime.activeSchedule?.takeIf { !runtime.isCompleted && it.segments.isNotEmpty() }
            ?: uiState.value?.previewSchedule
            ?: return false
        if (schedule.segments.isEmpty()) return false

        val startIndex = if (runtime.activeSchedule == null || runtime.isCompleted) {
            0
        } else {
            runtime.activeSegmentIndex.coerceIn(0, schedule.segments.lastIndex)
        }
        val startRemaining = if (runtime.activeSchedule == null || runtime.isCompleted || runtime.remainingSeconds <= 0) {
            schedule.segments[startIndex].durationSeconds
        } else {
            runtime.remainingSeconds
        }

        _timerRuntime.value = SunbathingTimerRuntime(
            isRunning = true,
            isCompleted = false,
            activeSegmentIndex = startIndex,
            remainingSeconds = startRemaining,
            activeSchedule = schedule,
        )

        launchTicker()
        return true
    }

    fun pauseTimer() {
        pauseTimerInternal()
        pauseVitaminDSessionInternal()
    }

    private fun pauseTimerInternal() {
        timerJob?.cancel()
        timerJob = null
        _timerRuntime.update { it.copy(isRunning = false) }
    }

    fun skipToNextSegment() {
        val runtime = _timerRuntime.value
        val schedule = runtime.activeSchedule ?: uiState.value?.previewSchedule ?: return
        if (schedule.segments.isEmpty()) return

        val nextIdx = runtime.activeSegmentIndex + 1
        if (nextIdx >= schedule.segments.size) {
            timerJob?.cancel()
            timerJob = null
            _timerRuntime.value = runtime.copy(
                isRunning = false,
                isCompleted = true,
                activeSegmentIndex = schedule.segments.lastIndex,
                remainingSeconds = 0,
                activeSchedule = schedule,
            )
            pauseVitaminDSessionInternal()
        } else {
            _timerRuntime.value = runtime.copy(
                isCompleted = false,
                activeSegmentIndex = nextIdx,
                remainingSeconds = schedule.segments[nextIdx].durationSeconds,
                activeSchedule = schedule,
            )
        }
    }

    fun stopAndResetTimer() {
        stopAndResetTimerInternal()
        resetVitaminDSessionInternal()
    }

    private fun resetTimerForConfigChange() {
        val hadActiveSession = _timerRuntime.value.activeSchedule != null
        stopAndResetTimerInternal()
        if (hadActiveSession) {
            resetVitaminDSessionInternal()
        }
    }

    private fun stopAndResetTimerInternal() {
        timerJob?.cancel()
        timerJob = null
        _timerRuntime.value = SunbathingTimerRuntime()
    }

    private fun launchTicker() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (true) {
                delay(1.seconds)
                val rt = _timerRuntime.value
                val schedule = rt.activeSchedule
                if (!rt.isRunning || schedule == null || schedule.segments.isEmpty()) {
                    break
                }
                if (rt.remainingSeconds > 1) {
                    _timerRuntime.value = rt.copy(remainingSeconds = rt.remainingSeconds - 1)
                } else {
                    val nextIdx = rt.activeSegmentIndex + 1
                    if (nextIdx >= schedule.segments.size) {
                        _timerRuntime.value = rt.copy(
                            isRunning = false,
                            isCompleted = true,
                            remainingSeconds = 0,
                        )
                        pauseVitaminDSessionInternal()
                        break
                    } else {
                        _timerRuntime.value = rt.copy(
                            activeSegmentIndex = nextIdx,
                            remainingSeconds = schedule.segments[nextIdx].durationSeconds,
                        )
                    }
                }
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
            targetTanningFraction = settings.exposureTanningTargetFraction,
            breakEnabled = settings.exposureBreakEnabled,
            breakMinutes = settings.exposureBreakMinutes,
        )

        val minuteBucket = eph.currentTime.toEpochSecond() / 60L
        val burnKey = BurnCacheKey(
            minuteEpoch = minuteBucket,
            coords = coords,
            conditions = weather.effectiveConditions,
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
            ).also {
                cachedBurnKey = burnKey
                cachedBurnValue = it
            }
        }

        val tanningKey = TanningCacheKey(
            minuteEpoch = minuteBucket,
            coords = coords,
            conditions = weather.effectiveConditions,
            skinType = settings.exposureSkinType,
            medMultiplier = settings.exposureMedMultiplier,
            spf = settings.exposureSpf,
            targetTanningFraction = timerCfg.targetTanningFraction,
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
                selectedFraction = timerCfg.targetTanningFraction,
                medMultiplier = settings.exposureMedMultiplier,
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

        val schedKey = ScheduleCacheKey(
            minuteEpoch = minuteBucket,
            coords = coords,
            conditions = weather.effectiveConditions,
            skinType = settings.exposureSkinType,
            medMultiplier = settings.exposureMedMultiplier,
            spf = settings.exposureSpf,
            config = timerCfg,
        )
        val previewSchedule = if (schedKey == cachedScheduleKey && cachedScheduleValue != null) {
            cachedScheduleValue!!
        } else {
            val dynamicTargetFraction = tanningEstimate.selectedMedFraction
                .takeIf { tanningEstimate.isAdvisable && it > 0.0 }
                ?: 0.65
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
                targetMedFraction = dynamicTargetFraction,
                medMultiplier = settings.exposureMedMultiplier,
                breakAfterEachMinutes = if (timerCfg.breakEnabled) timerCfg.breakMinutes else 0,
            ).also {
                cachedScheduleKey = schedKey
                cachedScheduleValue = it
            }
        }

        val timerDurationMin = (previewSchedule.exposureDurationSeconds / 60.0).toInt()
        val timerVitDKey = TimerVitDCacheKey(
            minuteEpoch = minuteBucket,
            coords = coords,
            conditions = weather.effectiveConditions,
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
        )
    }

    override fun onCleared() {
        timerJob?.cancel()
        vitaminDJob?.cancel()
    }
}

package com.ephemeris.helios.data

import android.content.Context
import com.ephemeris.helios.service.ExposureTimerNotification
import com.ephemeris.helios.service.ExposureTimerService
import com.ephemeris.helios.utils.calc.AtmosphericConditions
import com.ephemeris.helios.utils.calc.ExposureEngine
import com.ephemeris.helios.utils.calc.FitzpatrickSkinType
import com.ephemeris.helios.utils.calc.HorizontalSunAlignment
import com.ephemeris.helios.utils.calc.OutdoorActivity
import com.ephemeris.helios.utils.calc.SpfOption
import com.ephemeris.helios.utils.calc.SunbathingSchedule
import com.ephemeris.helios.utils.datastore.AppSettings
import com.ephemeris.helios.utils.datastore.SettingsDataStore
import com.ephemeris.helios.utils.location.Coordinates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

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

data class ExposureTimerBarState(
    val activity: OutdoorActivity = OutdoorActivity.EVERYDAY,
    val alignment: HorizontalSunAlignment = HorizontalSunAlignment.INLINE,
    val vitaminDGoalIu: Int = 1000,
    val timerRuntime: SunbathingTimerRuntime = SunbathingTimerRuntime(),
    val vitaminDSession: VitaminDSessionRuntime = VitaminDSessionRuntime(),
) {
    val isActive: Boolean
        get() = vitaminDSession.hasStarted || timerRuntime.activeSchedule != null

    val isRunning: Boolean
        get() = vitaminDSession.isRunning || timerRuntime.isRunning

    val isSunbathingActive: Boolean
        get() = activity == OutdoorActivity.SUNBATHING &&
            timerRuntime.activeSchedule != null &&
            timerRuntime.activeSchedule.segments.isNotEmpty()
}

private data class LiveVitDRateCacheKey(
    val minuteEpoch: Long,
    val coords: Coordinates,
    val conditions: AtmosphericConditions,
    val liveCalibration: com.ephemeris.helios.utils.calc.LiveHourlyCalibration?,
    val skinType: FitzpatrickSkinType,
    val spf: SpfOption,
    val exposedPercent: Int,
    val goalIu: Int,
)

/**
 * App-wide singleton managing the synced Vitamin D exposure and Sunbathing rotation timers so
 * sessions keep running across all screens and in the background via [ExposureTimerService].
 */
class ExposureSessionRepository(
    private val context: Context,
    private val locationRepository: LocationRepository,
    private val timeRepository: TimeRepository,
    private val ephemerisRepository: EphemerisRepository,
    private val weatherRepository: WeatherRepository,
    private val settingsDataStore: SettingsDataStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _timerRuntime = MutableStateFlow(SunbathingTimerRuntime())
    val timerRuntime: StateFlow<SunbathingTimerRuntime> = _timerRuntime.asStateFlow()

    private val _vitaminDSession = MutableStateFlow(VitaminDSessionRuntime())
    val vitaminDSession: StateFlow<VitaminDSessionRuntime> = _vitaminDSession.asStateFlow()

    private val _settings = MutableStateFlow(AppSettings())

    val barState: StateFlow<ExposureTimerBarState> = combine(
        _settings,
        _timerRuntime,
        _vitaminDSession,
    ) { settings, timerRt, vitDSess ->
        ExposureTimerBarState(
            activity = settings.exposureActivity,
            alignment = settings.exposureSunAlignment,
            vitaminDGoalIu = settings.exposureVitaminDGoalIu,
            timerRuntime = timerRt,
            vitaminDSession = vitDSess,
        )
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = ExposureTimerBarState(),
    )

    private var timerJob: Job? = null
    private var vitaminDJob: Job? = null

    @Volatile private var cachedRateKey: LiveVitDRateCacheKey? = null
    @Volatile private var cachedRateIuPerMin: Double = 0.0

    init {
        scope.launch {
            settingsDataStore.settingsFlow.collect { settings ->
                _settings.value = settings
            }
        }
    }

    private fun isSunbathingSessionOngoing(): Boolean {
        val rt = _timerRuntime.value
        return rt.activeSchedule != null && !rt.isCompleted
    }

    fun toggleExposure(preferredSchedule: SunbathingSchedule? = null) {
        if (_vitaminDSession.value.isRunning || _timerRuntime.value.isRunning) {
            pauseExposure()
        } else {
            startOrResumeExposure(preferredSchedule)
        }
    }

    fun startOrResumeExposure(preferredSchedule: SunbathingSchedule? = null) {
        startOrResumeVitaminDSessionInternal()
        val isSunbathing = _settings.value.exposureActivity == OutdoorActivity.SUNBATHING ||
            isSunbathingSessionOngoing()
        if (isSunbathing && !_timerRuntime.value.isRunning) {
            startOrResumeTimerInternal(preferredSchedule)
        }
        ExposureTimerService.start(context)
    }

    fun pauseExposure() {
        pauseVitaminDSessionInternal()
        pauseTimerInternal()
        // ExposureTimerService observes barState -> detaches foreground, posts paused notification, stops itself.
        // If service wasn't active, ensure paused notification reflects latest state.
        val state = barState.value
        if (state.isActive && !state.isRunning) {
            ExposureTimerNotification.notify(context, state)
        }
    }

    fun resetExposure() {
        resetVitaminDSessionInternal()
        stopAndResetTimerInternal()
        ExposureTimerService.stopAndCancelNotification(context)
    }

    fun skipToNextSegment(preferredSchedule: SunbathingSchedule? = null) {
        val runtime = _timerRuntime.value
        val schedule = runtime.activeSchedule ?: preferredSchedule ?: computeLivePreviewSchedule() ?: return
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

        // If skipped while paused (service stopped), update the paused notification immediately.
        val state = barState.value
        if (state.isActive && !state.isRunning) {
            ExposureTimerNotification.notify(context, state)
        }
    }

    fun onActivityChanged(activity: OutdoorActivity, preferredSchedule: SunbathingSchedule? = null) {
        _settings.update { it.copy(exposureActivity = activity) }
        if (activity == OutdoorActivity.SUNBATHING) {
            if (_vitaminDSession.value.isRunning && _timerRuntime.value.activeSchedule == null) {
                startOrResumeTimerInternal(preferredSchedule)
            }
        } else if (_timerRuntime.value.activeSchedule != null) {
            stopAndResetTimerInternal()
        }
        val state = barState.value
        if (state.isActive && !state.isRunning) {
            ExposureTimerNotification.notify(context, state)
        }
    }

    fun onHorizontalAlignmentChanged(alignment: HorizontalSunAlignment) {
        _settings.update { it.copy(exposureSunAlignment = alignment) }
        _timerRuntime.update { rt ->
            rt.activeSchedule?.let { sched ->
                rt.copy(activeSchedule = sched.copy(alignment = alignment))
            } ?: rt
        }
        val state = barState.value
        if (state.isActive && !state.isRunning) {
            ExposureTimerNotification.notify(context, state)
        }
    }

    fun resetForTimerConfigChange() {
        val hadActiveSession = _timerRuntime.value.activeSchedule != null
        if (hadActiveSession) {
            resetExposure()
        } else {
            stopAndResetTimerInternal()
        }
    }

    fun refreshNotification() {
        val state = barState.value
        if (state.isActive) {
            ExposureTimerNotification.notify(context, state)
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
        vitaminDJob = scope.launch {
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
                val ratePerMin = computeCurrentVitaminDRateIuPerMin()
                val deltaIu = (ratePerMin / 60.0).coerceAtLeast(0.0)
                _vitaminDSession.value = rt.copy(
                    elapsedSeconds = rt.elapsedSeconds + 1,
                    synthesizedIu = (rt.synthesizedIu + deltaIu)
                        .coerceAtMost(ExposureEngine.VITAMIN_D_DAILY_SYNTHESIS_CAP_IU),
                )
            }
        }
    }

    private fun startOrResumeTimerInternal(preferredSchedule: SunbathingSchedule? = null): Boolean {
        val runtime = _timerRuntime.value
        if (runtime.isRunning) return false

        val schedule = runtime.activeSchedule?.takeIf { !runtime.isCompleted && it.segments.isNotEmpty() }
            ?: preferredSchedule
            ?: computeLivePreviewSchedule()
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

        launchSunbathingTicker()
        return true
    }

    private fun pauseTimerInternal() {
        timerJob?.cancel()
        timerJob = null
        _timerRuntime.update { it.copy(isRunning = false) }
    }

    private fun stopAndResetTimerInternal() {
        timerJob?.cancel()
        timerJob = null
        _timerRuntime.value = SunbathingTimerRuntime()
    }

    private fun launchSunbathingTicker() {
        timerJob?.cancel()
        timerJob = scope.launch {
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

    private fun computeCurrentVitaminDRateIuPerMin(): Double {
        val coords = locationRepository.coordinates.value ?: return 0.0
        val now = timeRepository.currentTime.value
        val conditions = weatherRepository.effectiveAtmosphericConditions.value
        val liveCalibration = weatherRepository.liveHourlyCalibration.value
            ?.takeIf { it.appliesTo(now.toLocalDate(), now.zone) }
        val settings = _settings.value
        val coverage = ExposureEngine.calculateCoverage(
            clothing = settings.exposureClothing,
            accessories = settings.exposureAccessories,
        )
        val key = LiveVitDRateCacheKey(
            minuteEpoch = now.toEpochSecond() / 60L,
            coords = coords,
            conditions = conditions,
            liveCalibration = liveCalibration,
            skinType = settings.exposureSkinType,
            spf = settings.exposureSpf,
            exposedPercent = coverage.exposedPercent,
            goalIu = settings.exposureVitaminDGoalIu,
        )
        if (key == cachedRateKey) return cachedRateIuPerMin

        val estimate = ExposureEngine.calculateVitaminD(
            startTime = now,
            coordinates = coords,
            conditions = conditions,
            skinType = settings.exposureSkinType,
            spf = settings.exposureSpf,
            exposedPercent = coverage.exposedPercent,
            goalIu = settings.exposureVitaminDGoalIu,
            protectedBurnMinutes = null,
            liveCalibration = liveCalibration,
        )
        cachedRateKey = key
        cachedRateIuPerMin = estimate.currentRateIuPerMin
        return estimate.currentRateIuPerMin
    }

    private fun computeLivePreviewSchedule(): SunbathingSchedule? {
        val coords = locationRepository.coordinates.value ?: return null
        val now = timeRepository.currentTime.value
        val conditions = weatherRepository.effectiveAtmosphericConditions.value
        val liveCalibration = weatherRepository.liveHourlyCalibration.value
            ?.takeIf { it.appliesTo(now.toLocalDate(), now.zone) }
        val settings = _settings.value
        val currentUvi = ephemerisRepository.liveUpdates.value?.sun?.metrics?.uvIntensity

        val tanningEstimate = ExposureEngine.calculateTanningWindow(
            startTime = now,
            coordinates = coords,
            conditions = conditions,
            skinType = settings.exposureSkinType,
            spf = settings.exposureSpf,
            currentUviOverride = currentUvi,
            selectedFraction = settings.exposureTanningTargetFraction,
            medMultiplier = settings.exposureMedMultiplier,
            liveCalibration = liveCalibration,
        )
        val dynamicTargetFraction = tanningEstimate.selectedMedFraction
            .takeIf { tanningEstimate.isAdvisable && it > 0.0 }
            ?: 0.65

        return ExposureEngine.buildSunbathingSchedule(
            mode = settings.exposureTimerMode,
            orderedPositions = settings.exposureTimerPositions,
            alignment = settings.exposureSunAlignment,
            fixedMinutesPerSegment = settings.exposureTimerIntervalMinutes,
            startTime = now,
            coordinates = coords,
            conditions = conditions,
            skinType = settings.exposureSkinType,
            spf = settings.exposureSpf,
            targetMedFraction = dynamicTargetFraction,
            medMultiplier = settings.exposureMedMultiplier,
            breakAfterEachMinutes = if (settings.exposureBreakEnabled) settings.exposureBreakMinutes else 0,
            liveCalibration = liveCalibration,
        )
    }
}

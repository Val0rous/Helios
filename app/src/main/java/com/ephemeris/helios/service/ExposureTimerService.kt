package com.ephemeris.helios.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.ephemeris.helios.data.ExposureSessionRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * Foreground service keeping the synced sun exposure / sunbathing timer running in the background
 * with an ongoing notification mirroring [com.ephemeris.helios.ui.composables.ExposureTimerBar].
 *
 * Automatically stops itself on pause/completion (leaving a dismissible paused notification) and
 * cancels the notification completely on reset.
 */
class ExposureTimerService : Service() {

    private val sessionRepository: ExposureSessionRepository by inject()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectorJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val initialState = sessionRepository.barState.value
        val notification = ExposureTimerNotification.build(this, initialState)
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }

        // Always promote immediately after startForegroundService() to avoid timeout crashes.
        ServiceCompat.startForeground(
            this,
            ExposureTimerNotification.NOTIFICATION_ID,
            notification,
            fgsType,
        )

        if (!initialState.isRunning) {
            handleNonRunningState(initialState.isActive)
            return START_NOT_STICKY
        }

        ensureCollectorRunning()
        return START_NOT_STICKY
    }

    private fun ensureCollectorRunning() {
        if (collectorJob?.isActive == true) return
        collectorJob = serviceScope.launch {
            sessionRepository.barState.collect { state ->
                if (state.isRunning) {
                    ExposureTimerNotification.notify(this@ExposureTimerService, state)
                } else {
                    handleNonRunningState(state.isActive)
                }
            }
        }
    }

    private fun handleNonRunningState(isActive: Boolean) {
        collectorJob?.cancel()
        collectorJob = null
        if (isActive) {
            // Detach foreground so the service can stop cleanly while keeping a dismissible paused card.
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
            ExposureTimerNotification.notify(this, sessionRepository.barState.value)
        } else {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            ExposureTimerNotification.cancel(this)
        }
        stopSelf()
    }

    override fun onDestroy() {
        collectorJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, ExposureTimerService::class.java)
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stopAndCancelNotification(context: Context) {
            runCatching {
                context.stopService(Intent(context, ExposureTimerService::class.java))
            }
            ExposureTimerNotification.cancel(context)
        }
    }
}

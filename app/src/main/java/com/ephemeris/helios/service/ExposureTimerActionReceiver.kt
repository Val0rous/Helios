package com.ephemeris.helios.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ephemeris.helios.data.ExposureSessionRepository
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Handles Play/Resume, Pause, Skip, and Reset button taps directly from the
 * [ExposureTimerNotification].
 */
class ExposureTimerActionReceiver : BroadcastReceiver(), KoinComponent {

    private val sessionRepository: ExposureSessionRepository by inject()

    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            ACTION_PAUSE -> sessionRepository.pauseExposure()
            ACTION_RESUME -> sessionRepository.startOrResumeExposure()
            ACTION_SKIP -> sessionRepository.skipToNextSegment()
            ACTION_RESET -> sessionRepository.resetExposure()
        }
    }

    companion object {
        const val ACTION_PAUSE = "com.ephemeris.helios.action.EXPOSURE_PAUSE"
        const val ACTION_RESUME = "com.ephemeris.helios.action.EXPOSURE_RESUME"
        const val ACTION_SKIP = "com.ephemeris.helios.action.EXPOSURE_SKIP"
        const val ACTION_RESET = "com.ephemeris.helios.action.EXPOSURE_RESET"
    }
}

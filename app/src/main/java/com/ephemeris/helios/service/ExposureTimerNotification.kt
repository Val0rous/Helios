package com.ephemeris.helios.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.ephemeris.helios.ExposureActivity
import com.ephemeris.helios.R
import com.ephemeris.helios.data.ExposureTimerBarState
import com.ephemeris.helios.utils.calc.ExposureEngine
import kotlin.math.roundToInt

object ExposureTimerNotification {
    const val CHANNEL_ID = "exposure_timer_channel"
    const val NOTIFICATION_ID = 4107

    private const val REQ_OPEN_EXPOSURE = 100
    private const val REQ_ACTION_PLAY_PAUSE = 101
    private const val REQ_ACTION_SKIP = 102
    private const val REQ_ACTION_RESET = 103

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Sun Exposure Timer",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Live countdown and Vitamin D progress for active sun exposure sessions"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun build(context: Context, state: ExposureTimerBarState): Notification {
        ensureChannel(context)

        val timerRuntime = state.timerRuntime
        val vitaminDSession = state.vitaminDSession
        val activeSchedule = timerRuntime.activeSchedule
        val isSunbathingActive = state.isSunbathingActive
        val isRunning = state.isRunning
        val synthesizedRounded = vitaminDSession.synthesizedIu.roundToInt()
        val goalIu = state.vitaminDGoalIu
        val goalReached = vitaminDSession.hasStarted && synthesizedRounded >= goalIu

        val progressFraction = if (isSunbathingActive && activeSchedule != null) {
            if (timerRuntime.isCompleted) {
                1f
            } else {
                val activeIdx = timerRuntime.activeSegmentIndex.coerceIn(0, activeSchedule.segments.lastIndex)
                val duration = activeSchedule.segments[activeIdx].durationSeconds
                if (duration > 0) {
                    (1f - timerRuntime.remainingSeconds.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
            }
        } else {
            (vitaminDSession.synthesizedIu / goalIu.coerceAtLeast(1).toDouble()).toFloat().coerceIn(0f, 1f)
        }

        val title: String
        val contentText: String
        if (isSunbathingActive && activeSchedule != null) {
            val positionCount = activeSchedule.segments.count { !it.isBreak }
            if (timerRuntime.isCompleted) {
                title = "All $positionCount positions done"
                contentText = "${ExposureEngine.formatIu(synthesizedRounded)} / ${ExposureEngine.formatIu(goalIu)} · ${ExposureEngine.formatTimerClock(vitaminDSession.elapsedSeconds)}"
            } else {
                val activeIdx = timerRuntime.activeSegmentIndex.coerceIn(0, activeSchedule.segments.lastIndex)
                val seg = activeSchedule.segments[activeIdx]
                val nextExposurePos = activeSchedule.segments
                    .drop(activeIdx + 1)
                    .firstOrNull { !it.isBreak && it.position != null }
                    ?.position
                val stepTitle = if (seg.isBreak) {
                    "${activeIdx + 1}/${activeSchedule.segments.size} Shade Break"
                } else {
                    "${activeIdx + 1}/${activeSchedule.segments.size} ${seg.position!!.shortLabelFor(state.alignment)}"
                }
                title = "${ExposureEngine.formatTimerClock(timerRuntime.remainingSeconds)} · $stepTitle"
                contentText = buildString {
                    append(ExposureEngine.formatIu(synthesizedRounded))
                    append(" / ")
                    append(ExposureEngine.formatIu(goalIu))
                    if (!isRunning) {
                        append(" · Paused")
                    } else if (seg.isBreak && nextExposurePos != null) {
                        append(" · Next: ")
                        append(nextExposurePos.shortLabelFor(state.alignment))
                    }
                }
            }
        } else {
            title = "${ExposureEngine.formatTimerClock(vitaminDSession.elapsedSeconds)} · ${ExposureEngine.formatIu(synthesizedRounded)}"
            contentText = buildString {
                append(if (goalReached) "Daily goal reached" else "of ${ExposureEngine.formatIu(goalIu)}")
                if (!isRunning) append(" · Paused")
            }
        }

        val openIntent = Intent(context, ExposureActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            REQ_OPEN_EXPOSURE,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_wb_sunny)
            .setContentTitle(title)
            .setContentText(contentText)
            .setProgress(1000, (progressFraction * 1000f).roundToInt(), false)
            .setOngoing(isRunning)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(contentPendingIntent)

        // Action 1: Pause / Resume / Restart
        val playPauseAction = if (isRunning) {
            ExposureTimerActionReceiver.ACTION_PAUSE
        } else {
            ExposureTimerActionReceiver.ACTION_RESUME
        }
        val playPauseLabel = when {
            isRunning -> "Pause"
            isSunbathingActive && timerRuntime.isCompleted -> "Restart"
            else -> "Resume"
        }
        builder.addAction(
            0,
            playPauseLabel,
            actionPendingIntent(context, playPauseAction, REQ_ACTION_PLAY_PAUSE),
        )

        // Action 2: Skip (sunbathing with multiple segments only)
        if (isSunbathingActive && activeSchedule != null && !timerRuntime.isCompleted && activeSchedule.segments.size > 1) {
            builder.addAction(
                0,
                "Skip",
                actionPendingIntent(context, ExposureTimerActionReceiver.ACTION_SKIP, REQ_ACTION_SKIP),
            )
        }

        // Action 3: Reset
        builder.addAction(
            0,
            "Reset",
            actionPendingIntent(context, ExposureTimerActionReceiver.ACTION_RESET, REQ_ACTION_RESET),
        )

        return builder.build()
    }

    fun canPostNotifications(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    fun notify(context: Context, state: ExposureTimerBarState) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannel(context)
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, build(context, state))
        } catch (_: SecurityException) {
            // Permission revoked concurrently
        }
    }

    fun cancel(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        }
    }

    private fun actionPendingIntent(
        context: Context,
        action: String,
        requestCode: Int,
    ): PendingIntent {
        val intent = Intent(context, ExposureTimerActionReceiver::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

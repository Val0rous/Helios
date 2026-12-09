package com.ephemeris.helios.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.time.Duration.Companion.milliseconds

/**
 * Plays short, crisp synthesized alarm-stream beep alerts (1, 2, or 3 beeps) for sunbathing
 * rotation and break transitions.
 *
 * Uses [AudioAttributes.USAGE_ALARM] so the alert routes through the Android Alarm stream and
 * reliably bypasses Ringer Silent Mode and Vibrate Mode without requiring Do Not Disturb access.
 */
object ExposureAlertPlayer {
    private const val SAMPLE_RATE_HZ = 44_100
    private const val BEEP_DURATION_MS = 150
    private const val PAUSE_DURATION_MS = 110
    private const val FADE_IN_MS = 12
    private const val FADE_OUT_MS = 25
    private const val FUNDAMENTAL_HZ = 880.0
    private const val HARMONIC_HZ = 1760.0
    private const val PEAK_AMPLITUDE = 0.85

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var activeJob: Job? = null
    private var activeTrack: AudioTrack? = null

    fun playBeeps(context: Context, beepCount: Int) {
        val count = beepCount.coerceIn(1, 3)
        val appContext = context.applicationContext

        val previousJob: Job?
        val previousTrack: AudioTrack?
        synchronized(lock) {
            previousJob = activeJob
            previousTrack = activeTrack
            activeTrack = null
        }
        previousJob?.cancel()
        releaseTrackSafely(previousTrack)

        val job = scope.launch {
            playPatternInternal(appContext, count)
        }
        synchronized(lock) {
            activeJob = job
        }
    }

    private suspend fun playPatternInternal(context: Context, beepCount: Int) {
        val pcm = synthesizeBeepPattern(beepCount)
        val totalDurationMs = (pcm.size * 1000L) / SAMPLE_RATE_HZ

        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE_HZ)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setWillPauseWhenDucked(false)
            .build()

        var track: AudioTrack? = null
        val focusGranted = runCatching {
            audioManager?.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }.getOrDefault(false)

        try {
            val bufferBytes = pcm.size * Short.SIZE_BYTES
            track = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            if (track.state != AudioTrack.STATE_INITIALIZED) return

            synchronized(lock) {
                activeTrack = track
            }

            track.write(pcm, 0, pcm.size)
            track.play()
            delay((totalDurationMs + 80L).milliseconds)
        } catch (_: Throwable) {
            // Swallow cancellation or audio hardware errors cleanly
        } finally {
            synchronized(lock) {
                if (activeTrack === track) {
                    activeTrack = null
                }
            }
            releaseTrackSafely(track)
            if (focusGranted) {
                runCatching { audioManager?.abandonAudioFocusRequest(focusRequest) }
            }
        }
    }

    private fun releaseTrackSafely(track: AudioTrack?) {
        if (track == null) return
        runCatching {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                track.stop()
            }
        }
        runCatching { track.release() }
    }

    private fun synthesizeBeepPattern(beepCount: Int): ShortArray {
        val beepSamples = (SAMPLE_RATE_HZ * BEEP_DURATION_MS) / 1000
        val pauseSamples = (SAMPLE_RATE_HZ * PAUSE_DURATION_MS) / 1000
        val fadeInSamples = (SAMPLE_RATE_HZ * FADE_IN_MS) / 1000
        val fadeOutSamples = (SAMPLE_RATE_HZ * FADE_OUT_MS) / 1000
        val totalSamples = (beepCount * beepSamples) + ((beepCount - 1).coerceAtLeast(0) * pauseSamples)
        val output = ShortArray(totalSamples)

        val twoPi = 2.0 * PI
        var offset = 0
        for (beepIndex in 0 until beepCount) {
            for (i in 0 until beepSamples) {
                val t = i.toDouble() / SAMPLE_RATE_HZ
                val envelope = when {
                    i < fadeInSamples -> 0.5 * (1.0 - cos(PI * i / fadeInSamples))
                    i >= beepSamples - fadeOutSamples -> {
                        val remaining = (beepSamples - 1 - i).coerceAtLeast(0)
                        0.5 * (1.0 - cos(PI * remaining / fadeOutSamples))
                    }
                    else -> 1.0
                }
                val rawWave = (sin(twoPi * FUNDAMENTAL_HZ * t) + 0.22 * sin(twoPi * HARMONIC_HZ * t)) / 1.22
                val sample = (rawWave * envelope * PEAK_AMPLITUDE * Short.MAX_VALUE)
                    .roundToInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                output[offset + i] = sample.toShort()
            }
            offset += beepSamples
            if (beepIndex < beepCount - 1) {
                offset += pauseSamples
            }
        }
        return output
    }
}

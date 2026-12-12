package com.ephemeris.helios.ui.composables.maps

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.view.Surface
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ephemeris.helios.utils.location.Coordinates
import kotlin.math.sqrt

internal enum class CompassAccuracy(val label: String) {
    HIGH("High"),
    MEDIUM("Medium"),
    LOW("Low"),
    UNRELIABLE("Needs Calibration"),
    NO_SENSOR("Unavailable"),
    ;

    val needsAttention: Boolean
        get() = this == LOW || this == UNRELIABLE
}

@Stable
internal class CompassSensorState {
    var trueAzimuthDeg by mutableFloatStateOf(0f)
        internal set
    var magneticAzimuthDeg by mutableFloatStateOf(0f)
        internal set
    var devicePitchUpDeg by mutableFloatStateOf(38f)
        internal set
    var cameraPitchDeg by mutableFloatStateOf(Compass3DMath.DEFAULT_ORBIT_PITCH_DEG)
        internal set
    var declinationDeg by mutableFloatStateOf(0f)
        internal set
    var magneticFieldUt by mutableFloatStateOf(0f)
        internal set
    var accuracy by mutableStateOf(CompassAccuracy.MEDIUM)
        internal set
    var hasSensor by mutableStateOf(false)
        internal set
    var hasReceivedReading by mutableStateOf(false)
        internal set

    /**
     * Quaternion-SLERP-smoothed 3×3 display-remapped Device→Magnetic-ENU rotation matrix
     * for gimbal-lock-free 6-DOF AR sky projection (defaults to upright portrait facing North).
     */
    var rotationMatrix by mutableStateOf(
        floatArrayOf(
            1f, 0f, 0f,
            0f, 0f, -1f,
            0f, 1f, 0f,
        ),
    )
        internal set

    internal var recalibrateTrigger by mutableIntStateOf(0)

    fun recalibrate() {
        hasReceivedReading = false
        recalibrateTrigger++
    }
}

@Composable
internal fun rememberCompassSensorState(
    location: Coordinates,
    referenceTimeMillis: Long = System.currentTimeMillis(),
): CompassSensorState {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state = remember { CompassSensorState() }

    val declination = remember(location.latitude, location.longitude, location.altitude) {
        try {
            GeomagneticField(
                location.latitude.toFloat().coerceIn(-89.9f, 89.9f),
                location.longitude.toFloat().coerceIn(-180f, 180f),
                location.altitude.toFloat().coerceIn(-500f, 100_000f),
                referenceTimeMillis,
            ).declination
        } catch (_: Exception) {
            0f
        }
    }
    state.declinationDeg = declination

    DisposableEffect(context, lifecycleOwner, state.recalibrateTrigger) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val rotationSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val magSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

        val useRotationVector = rotationSensor != null
        val canReadHeading = useRotationVector || (accelSensor != null && magSensor != null)
        state.hasSensor = canReadHeading
        if (!canReadHeading) {
            state.accuracy = CompassAccuracy.NO_SENSOR
        }

        val rawRotMatrix = FloatArray(9)
        val remappedRotMatrix = FloatArray(9)
        val accelValues = FloatArray(3)
        val magValues = FloatArray(3)
        var hasAccel = false
        var hasMag = false
        var initialized = false
        var smoothedQuat = Quat.IDENTITY

        fun displayRotation(): Int {
            return try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    context.display.rotation
                } else {
                    @Suppress("DEPRECATION")
                    (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
                        ?.defaultDisplay?.rotation ?: Surface.ROTATION_0
                }
            } catch (_: Exception) {
                Surface.ROTATION_0
            }
        }

        fun remapForDisplay(src: FloatArray, dst: FloatArray) {
            when (displayRotation()) {
                Surface.ROTATION_90 -> SensorManager.remapCoordinateSystem(
                    src,
                    SensorManager.AXIS_Y,
                    SensorManager.AXIS_MINUS_X,
                    dst,
                )
                Surface.ROTATION_180 -> SensorManager.remapCoordinateSystem(
                    src,
                    SensorManager.AXIS_MINUS_X,
                    SensorManager.AXIS_MINUS_Y,
                    dst,
                )
                Surface.ROTATION_270 -> SensorManager.remapCoordinateSystem(
                    src,
                    SensorManager.AXIS_MINUS_Y,
                    SensorManager.AXIS_X,
                    dst,
                )
                else -> src.copyInto(dst, endIndex = 9)
            }
        }

        fun applyRotationMatrix(rotMatrix: FloatArray) {
            remapForDisplay(rotMatrix, remappedRotMatrix)
            val targetQuat = ArSkyMath.rotationMatrixToQuaternion(remappedRotMatrix)
            val reading = Compass3DMath.extractOrientationFromRotationMatrix(
                r = remappedRotMatrix,
                declinationDeg = state.declinationDeg,
            )
            if (!initialized || !state.hasReceivedReading) {
                smoothedQuat = targetQuat
                state.rotationMatrix = ArSkyMath.quaternionToRotationMatrix(smoothedQuat)
                state.magneticAzimuthDeg = reading.magneticAzimuthDeg
                state.trueAzimuthDeg = reading.trueAzimuthDeg
                state.devicePitchUpDeg = reading.devicePitchUpDeg
                state.cameraPitchDeg = reading.cameraPitchDeg
                initialized = true
                state.hasReceivedReading = true
            } else {
                val azAlpha = 0.18f
                val pitchAlpha = 0.18f
                val arQuatAlpha = 0.24f
                smoothedQuat = ArSkyMath.slerp(smoothedQuat, targetQuat, arQuatAlpha)
                state.rotationMatrix = ArSkyMath.quaternionToRotationMatrix(smoothedQuat)
                state.magneticAzimuthDeg = Compass3DMath.smoothAngleDeg(
                    state.magneticAzimuthDeg,
                    reading.magneticAzimuthDeg,
                    azAlpha,
                )
                state.trueAzimuthDeg = Compass3DMath.smoothAngleDeg(
                    state.trueAzimuthDeg,
                    reading.trueAzimuthDeg,
                    azAlpha,
                )
                state.devicePitchUpDeg += (reading.devicePitchUpDeg - state.devicePitchUpDeg) * pitchAlpha
                state.cameraPitchDeg += (reading.cameraPitchDeg - state.cameraPitchDeg) * pitchAlpha
            }
        }

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                when (event.sensor.type) {
                    Sensor.TYPE_ROTATION_VECTOR -> {
                        SensorManager.getRotationMatrixFromVector(rawRotMatrix, event.values)
                        applyRotationMatrix(rawRotMatrix)
                    }

                    Sensor.TYPE_MAGNETIC_FIELD -> {
                        val bx = event.values[0]
                        val by = event.values[1]
                        val bz = event.values[2]
                        val fieldUt = sqrt(bx * bx + by * by + bz * bz)
                        state.magneticFieldUt = if (state.magneticFieldUt == 0f) {
                            fieldUt
                        } else {
                            state.magneticFieldUt + (fieldUt - state.magneticFieldUt) * 0.15f
                        }
                        if (!useRotationVector) {
                            magValues[0] = bx
                            magValues[1] = by
                            magValues[2] = bz
                            hasMag = true
                            if (hasAccel && SensorManager.getRotationMatrix(rawRotMatrix, null, accelValues, magValues)) {
                                applyRotationMatrix(rawRotMatrix)
                            }
                        }
                    }

                    Sensor.TYPE_ACCELEROMETER -> {
                        if (!useRotationVector) {
                            accelValues[0] = event.values[0]
                            accelValues[1] = event.values[1]
                            accelValues[2] = event.values[2]
                            hasAccel = true
                            if (hasMag && SensorManager.getRotationMatrix(rawRotMatrix, null, accelValues, magValues)) {
                                applyRotationMatrix(rawRotMatrix)
                            }
                        }
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
                if (sensor.type == Sensor.TYPE_MAGNETIC_FIELD ||
                    (magSensor == null && sensor.type == Sensor.TYPE_ROTATION_VECTOR)
                ) {
                    state.accuracy = when (accuracy) {
                        SensorManager.SENSOR_STATUS_ACCURACY_HIGH -> CompassAccuracy.HIGH
                        SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM -> CompassAccuracy.MEDIUM
                        SensorManager.SENSOR_STATUS_ACCURACY_LOW -> CompassAccuracy.LOW
                        else -> CompassAccuracy.UNRELIABLE
                    }
                }
            }
        }

        fun registerSensors() {
            if (sensorManager == null || !canReadHeading) return
            if (useRotationVector) {
                sensorManager.registerListener(listener, rotationSensor, SensorManager.SENSOR_DELAY_GAME)
            } else {
                sensorManager.registerListener(listener, accelSensor, SensorManager.SENSOR_DELAY_GAME)
            }
            if (magSensor != null) {
                sensorManager.registerListener(listener, magSensor, SensorManager.SENSOR_DELAY_UI)
            }
        }

        fun unregisterSensors() {
            sensorManager?.unregisterListener(listener)
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> registerSensors()
                Lifecycle.Event.ON_PAUSE -> unregisterSensors()
                else -> Unit
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            registerSensors()
        }

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            unregisterSensors()
        }
    }

    return state
}

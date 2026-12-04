package com.vrbox.mr

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/**
 * Lightweight 3DoF Head Tracker using Gyroscope / Rotation Vector.
 * Keeps the floating browser anchored in space as the user turns their head.
 */
class HeadTracker(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private val rotationMatrix = FloatArray(9)
    private val remappedMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)

    private var baseYaw = 0f
    private var basePitch = 0f
    private var hasOrigin = false

    @Volatile var yawOffsetRad = 0f
        private set
    @Volatile var pitchOffsetRad = 0f
        private set

    fun start() {
        rotationSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
    }

    fun recenter() {
        hasOrigin = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        // Landscape phone inside VR Box
        SensorManager.remapCoordinateSystem(
            rotationMatrix,
            SensorManager.AXIS_Y,
            SensorManager.AXIS_MINUS_X,
            remappedMatrix
        )
        SensorManager.getOrientation(remappedMatrix, orientationAngles)

        val yaw = orientationAngles[0]
        val pitch = orientationAngles[1]

        if (!hasOrigin) {
            baseYaw = yaw
            basePitch = pitch
            hasOrigin = true
        }

        // Wrap angle delta cleanly to [-PI, PI]
        var dYaw = yaw - baseYaw
        while (dYaw > Math.PI) dYaw -= (2 * Math.PI).toFloat()
        while (dYaw < -Math.PI) dYaw += (2 * Math.PI).toFloat()

        val dPitch = (pitch - basePitch).coerceIn(-0.8f, 0.8f)

        // Exponential smoothing
        yawOffsetRad += (dYaw - yawOffsetRad) * 0.25f
        pitchOffsetRad += (dPitch - pitchOffsetRad) * 0.25f
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

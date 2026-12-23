package com.aismartcamera.coach.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.aismartcamera.coach.data.SensorState
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Tracks real-time device tilt (roll/pitch) and hand stability using hardware accelerometer.
 * Uses gravity-vector math (smoothed) instead of raw getOrientation() to prevent gimbal-lock
 * jitter when the phone is held upright in portrait camera mode.
 */
class StabilitySensor(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private val accelWindow = ArrayDeque<Float>(12)
    private var gx = 0f
    private var gy = 9.8f
    private var gz = 0f
    private var initialized = false

    @Volatile
    var currentState: SensorState = SensorState()
        private set

    fun start() {
        accelSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
        accelWindow.clear()
        initialized = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return

        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]

        // Low-pass filter to isolate smooth gravity vector
        val alpha = 0.18f
        if (!initialized) {
            gx = x; gy = y; gz = z
            initialized = true
        } else {
            gx += alpha * (x - gx)
            gy += alpha * (y - gy)
            gz += alpha * (z - gz)
        }

        val mag = sqrt(x * x + y * y + z * z)
        if (accelWindow.size >= 12) accelWindow.removeFirst()
        accelWindow.addLast(mag)

        val mean = accelWindow.average().toFloat()
        var sumSq = 0f
        for (v in accelWindow) {
            val d = v - mean
            sumSq += d * d
        }
        val variance = if (accelWindow.isNotEmpty()) sumSq / accelWindow.size else 0f
        val isStable = variance < 0.18f

        // Phone is flat parallel to table/floor (Document mode)
        val isFlat = abs(gx) < 2.6f && abs(gy) < 2.6f && abs(gz) > 8.0f

        // Sideways tilt (roll) when holding phone upright in portrait mode
        // Upright phone: gy ≈ +9.8, gx ≈ 0 -> rollDeg ≈ 0
        val rollDeg = if (abs(gy) > 2.0f) {
            Math.toDegrees(atan2(gx.toDouble(), gy.toDouble())).toFloat()
        } else {
            0f
        }

        // Forward/backward tilt pitch
        val horizMag = sqrt((gx * gx + gy * gy).toDouble()).toFloat()
        val pitchDeg = Math.toDegrees(atan2(gz.toDouble(), horizMag.toDouble())).toFloat()

        currentState = SensorState(
            rollDegrees = rollDeg,
            pitchDegrees = pitchDeg,
            stabilityVariance = variance,
            isStable = isStable,
            isLevel = abs(rollDeg) < 7.5f,
            isFlatForDocument = isFlat
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

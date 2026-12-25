package com.aismartcamera.coach.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.aismartcamera.coach.data.SensorState
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Tracks real-time device tilt (roll/pitch), pro-grade flat overhead alignment
 * for documents, and hand stability using a smoothed hardware gravity vector.
 *
 * Thresholds follow professional photography standards:
 * - Horizon / Architecture: <= 2.5°
 * - General portrait level: <= 4.0°
 * - Document strict 90° flat overhead: <= 5.0° total tilt from vertical
 */
class StabilitySensor(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private val accelWindow = ArrayDeque<Float>(14)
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
        val alpha = 0.20f
        if (!initialized) {
            gx = x; gy = y; gz = z
            initialized = true
        } else {
            gx += alpha * (x - gx)
            gy += alpha * (y - gy)
            gz += alpha * (z - gz)
        }

        val mag = sqrt(x * x + y * y + z * z)
        if (accelWindow.size >= 14) accelWindow.removeFirst()
        accelWindow.addLast(mag)

        val mean = accelWindow.average().toFloat()
        var sumSq = 0f
        for (v in accelWindow) {
            val d = v - mean
            sumSq += d * d
        }
        val variance = if (accelWindow.isNotEmpty()) sumSq / accelWindow.size else 0f
        val isStable = variance < 0.14f

        // Compute exact angle away from strict 90° flat overhead (screen facing up, camera facing down)
        val gMag = sqrt((gx * gx + gy * gy + gz * gz).toDouble()).coerceAtLeast(1e-4)
        val cosZ = (gz / gMag).coerceIn(-1.0, 1.0)
        // Only treat phone facing downward (positive gz when flat screen-up) as valid document overhead
        val flatTiltDeg = if (gz > 0f) {
            Math.toDegrees(acos(cosZ)).toFloat()
        } else {
            180f - Math.toDegrees(acos(cosZ)).toFloat()
        }
        val flatRollDeg = Math.toDegrees(atan2(gx.toDouble(), abs(gz).toDouble().coerceAtLeast(0.1))).toFloat()
        val flatPitchDeg = Math.toDegrees(atan2(gy.toDouble(), abs(gz).toDouble().coerceAtLeast(0.1))).toFloat()

        // Strict pro document threshold: <= 5.0° total tilt from overhead (previously ~15-35°!)
        val isFlat = gz > 0f && flatTiltDeg <= 5.0f

        // Sideways tilt (roll) when holding phone upright in portrait mode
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
            flatTiltDegrees = flatTiltDeg,
            flatRollDegrees = flatRollDeg,
            flatPitchDegrees = flatPitchDeg,
            stabilityVariance = variance,
            isStable = isStable,
            isLevel = abs(rollDeg) <= 4.0f,
            isHorizonLevel = abs(rollDeg) <= 2.5f,
            isFlatForDocument = isFlat
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

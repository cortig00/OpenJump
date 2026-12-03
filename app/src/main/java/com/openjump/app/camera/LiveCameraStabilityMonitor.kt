package com.openjump.app.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CameraStabilitySnapshot(
    /** True while active shake/bump warning banner should be shown on screen. */
    val currentlyDisturbed: Boolean = false,
    /** Sticky flag for the active set: true if the tripod/mount moved during the set. */
    val disturbedDuringSet: Boolean = false,
)

/**
 * Pure-JVM threshold & debounce policy for tripod/mount shake detection (Feature #5).
 *
 * Ignores ambient gym-floor vibrations from dropped weights (short single-sample spikes) while
 * reliably flagging a physical bump, slip, or hand-held phone tilt (> ~26 deg/s sustained).
 */
internal class LiveCameraStabilityPolicy(
    private val gyroThresholdRadPerSec: Double = 0.45,
    private val linearAccelThresholdMps2: Double = 1.8,
    private val requiredConsecutiveHits: Int = 2,
    private val bannerHoldMs: Long = 3_500L,
) {
    private var consecutiveHits = 0
    private var lastDisturbedAtMs: Long? = null
    private var everDisturbed = false

    fun reset() {
        consecutiveHits = 0
        lastDisturbedAtMs = null
        everDisturbed = false
    }

    fun onGyroSample(wx: Double, wy: Double, wz: Double, nowMs: Long): CameraStabilitySnapshot {
        val mag = sqrt(wx * wx + wy * wy + wz * wz)
        return ingestMagnitude(mag, gyroThresholdRadPerSec, nowMs)
    }

    fun onLinearAccelSample(ax: Double, ay: Double, az: Double, nowMs: Long): CameraStabilitySnapshot {
        val mag = sqrt(ax * ax + ay * ay + az * az)
        return ingestMagnitude(mag, linearAccelThresholdMps2, nowMs)
    }

    private fun ingestMagnitude(magnitude: Double, threshold: Double, nowMs: Long): CameraStabilitySnapshot {
        if (magnitude.isFinite() && magnitude >= threshold) {
            consecutiveHits++
            if (consecutiveHits >= requiredConsecutiveHits) {
                lastDisturbedAtMs = nowMs
                everDisturbed = true
            }
        } else {
            consecutiveHits = 0
        }
        val active = lastDisturbedAtMs?.let { nowMs - it <= bannerHoldMs } == true
        return CameraStabilitySnapshot(
            currentlyDisturbed = active,
            disturbedDuringSet = everDisturbed,
        )
    }
}

/**
 * Lightweight Android sensor listener monitoring tripod/phone stability ONLY while a live set is
 * actively running. Prefers hardware gyroscope; falls back cleanly to linear acceleration.
 */
internal class LiveCameraStabilityMonitor(context: Context) : SensorEventListener {
    private val sensorManager = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val gyroSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val linearAccelSensor: Sensor? = if (gyroSensor == null) {
        sensorManager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    } else null

    private val policy = LiveCameraStabilityPolicy()
    private var registered = false

    private val _state = MutableStateFlow(CameraStabilitySnapshot())
    val state: StateFlow<CameraStabilitySnapshot> = _state.asStateFlow()

    fun startMonitoring() {
        policy.reset()
        _state.value = CameraStabilitySnapshot()
        if (registered) return
        val sensor = gyroSensor ?: linearAccelSensor ?: return
        registered = runCatching {
            sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME) == true
        }.getOrDefault(false)
    }

    fun stopMonitoring(clearStickyFlag: Boolean = false) {
        if (registered) {
            runCatching { sensorManager?.unregisterListener(this) }
            registered = false
        }
        if (clearStickyFlag) {
            policy.reset()
            _state.value = CameraStabilitySnapshot()
        } else {
            _state.value = _state.value.copy(currentlyDisturbed = false)
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        val e = event ?: return
        if (e.values.size < 3) return
        val nowMs = e.timestamp / 1_000_000L
        val next = when (e.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> policy.onGyroSample(
                e.values[0].toDouble(),
                e.values[1].toDouble(),
                e.values[2].toDouble(),
                nowMs,
            )
            Sensor.TYPE_LINEAR_ACCELERATION -> policy.onLinearAccelSample(
                e.values[0].toDouble(),
                e.values[1].toDouble(),
                e.values[2].toDouble(),
                nowMs,
            )
            else -> return
        }
        if (next != _state.value) {
            _state.value = next
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

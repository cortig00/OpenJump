package com.openjump.app.ui.camera

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.view.Surface
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.camera.JumpCameraState
import com.openjump.app.ui.theme.ShapeTokens
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/** Pure Android-free horizon roll geometry, hysteresis and visibility policy. */
internal object CameraHorizonLevelMath {
    const val ROTATION_0 = 0
    const val ROTATION_90 = 1
    const val ROTATION_180 = 2
    const val ROTATION_270 = 3

    /** Enter leveled state within ±1.3° and leave only past ±1.8° to prevent border flicker. */
    const val LEVEL_ENTER_DEG = 1.3f
    const val LEVEL_EXIT_DEG = 1.8f

    /** Hide the roll indicator when the device is pitched nearly flat (in-plane gravity < 35%). */
    const val MIN_IN_PLANE_RATIO = 0.35f

    /** Only show the numeric angle pill while within a practical framing tilt range. */
    const val MAX_ANGLE_LABEL_DEG = 45f

    /** Subtle warm cue when camera roll is noticeably off-level for perspective rectification. */
    const val WARN_TILT_DEG = 10f

    data class HorizonReading(
        val rollDegrees: Float,
        val isLeveled: Boolean,
        val isFlat: Boolean,
    )

    /** Maps natural device gravity (gx, gy) into the current display's (+right, +up) frame. */
    fun mapGravityToScreen(gx: Float, gy: Float, displayRotation: Int): Pair<Float, Float> =
        when (displayRotation) {
            ROTATION_90 -> -gy to gx
            ROTATION_180 -> -gx to -gy
            ROTATION_270 -> gy to -gx
            else -> gx to gy
        }

    /**
     * Signed clockwise device roll in degrees:
     * 0° = upright/horizontal, +α = top tilted clockwise (right edge lower),
     * -α = top tilted counter-clockwise (left edge lower).
     * Rotating a screen line by `-rollDegrees` keeps it parallel to the real-world horizon.
     */
    fun computeRollDegrees(screenX: Float, screenY: Float): Float =
        Math.toDegrees(atan2(-screenX.toDouble(), screenY.toDouble())).toFloat()

    fun updateLeveledState(absRollDeg: Float, previouslyLeveled: Boolean): Boolean =
        if (previouslyLeveled) absRollDeg <= LEVEL_EXIT_DEG else absRollDeg <= LEVEL_ENTER_DEG

    fun evaluate(
        gx: Float,
        gy: Float,
        gz: Float,
        displayRotation: Int,
        previouslyLeveled: Boolean,
    ): HorizonReading {
        val total = sqrt(gx * gx + gy * gy + gz * gz)
        if (!total.isFinite() || total < 1e-3f) {
            return HorizonReading(rollDegrees = 0f, isLeveled = false, isFlat = true)
        }
        val (sx, sy) = mapGravityToScreen(gx, gy, displayRotation)
        val inPlane = hypot(sx.toDouble(), sy.toDouble()).toFloat()
        if (!inPlane.isFinite() || inPlane / total < MIN_IN_PLANE_RATIO) {
            return HorizonReading(rollDegrees = 0f, isLeveled = false, isFlat = true)
        }
        val rollDeg = computeRollDegrees(sx, sy)
        val leveled = updateLeveledState(abs(rollDeg), previouslyLeveled)
        return HorizonReading(rollDegrees = rollDeg, isLeveled = leveled, isFlat = false)
    }

    fun shouldShowHorizon(
        state: JumpCameraState,
        countdownActive: Boolean,
        permissionsGranted: Boolean,
    ): Boolean = permissionsGranted && state == JumpCameraState.READY && !countdownActive

    /** Exponential low-pass filter on the 3D gravity vector (continuous across all roll angles). */
    class GravitySmoother(private val alpha: Float = 0.22f) {
        private var initialized = false
        private var x = 0f
        private var y = 0f
        private var z = 0f

        fun reset() {
            initialized = false
        }

        fun filter(gx: Float, gy: Float, gz: Float): Triple<Float, Float, Float> {
            if (!initialized) {
                x = gx
                y = gy
                z = gz
                initialized = true
            } else {
                val keep = 1f - alpha
                x = keep * x + alpha * gx
                y = keep * y + alpha * gy
                z = keep * z + alpha * gz
            }
            return Triple(x, y, z)
        }
    }
}

@Composable
internal fun rememberCameraHorizonReading(enabled: Boolean): CameraHorizonLevelMath.HorizonReading? {
    val context = LocalContext.current
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val displayRotation = remember(context, configuration) { context.currentDisplayRotation() }
    val latestDisplayRotation by androidx.compose.runtime.rememberUpdatedState(displayRotation)
    var reading by remember { mutableStateOf<CameraHorizonLevelMath.HorizonReading?>(null) }

    DisposableEffect(context, enabled) {
        if (!enabled) {
            reading = null
            return@DisposableEffect onDispose {}
        }
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sensorManager == null || sensor == null) {
            reading = null
            return@DisposableEffect onDispose {}
        }

        val smoother = CameraHorizonLevelMath.GravitySmoother()
        var lastLeveled = false
        var lastQuantizedRoll = Float.NaN
        var lastFlat = false
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.values.size < 3) return
                val (fx, fy, fz) = smoother.filter(event.values[0], event.values[1], event.values[2])
                val next = CameraHorizonLevelMath.evaluate(
                    gx = fx,
                    gy = fy,
                    gz = fz,
                    displayRotation = latestDisplayRotation,
                    previouslyLeveled = lastLeveled,
                )
                // Quantize roll to 0.2 deg so sub-pixel sensor jitter doesn't trigger 60Hz recompositions.
                val qRoll = (kotlin.math.round(next.rollDegrees * 5f) / 5f)
                if (qRoll != lastQuantizedRoll || next.isLeveled != lastLeveled || next.isFlat != lastFlat) {
                    lastQuantizedRoll = qRoll
                    lastLeveled = next.isLeveled
                    lastFlat = next.isFlat
                    reading = next.copy(rollDegrees = qRoll)
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose {
            sensorManager.unregisterListener(listener)
        }
    }
    return reading
}

private fun Context.currentDisplayRotation(): Int {
    val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        findHorizonActivity()?.display
    } else {
        @Suppress("DEPRECATION")
        (getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay
    }
    return when (display?.rotation) {
        Surface.ROTATION_90 -> CameraHorizonLevelMath.ROTATION_90
        Surface.ROTATION_180 -> CameraHorizonLevelMath.ROTATION_180
        Surface.ROTATION_270 -> CameraHorizonLevelMath.ROTATION_270
        else -> CameraHorizonLevelMath.ROTATION_0
    }
}

private tailrec fun Context.findHorizonActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHorizonActivity()
    else -> null
}

/**
 * Minimal, pointer-transparent horizon level indicator centered in the viewfinder.
 * Aligns green within ±1.3° (with hysteresis to ±1.8°) to protect camera roll ≈ 0°
 * for oblique elliptical perspective rectification and clean jump takeoff framing.
 */
@Composable
internal fun CameraHorizonLevelOverlay(
    reading: CameraHorizonLevelMath.HorizonReading?,
    modifier: Modifier = Modifier,
) {
    if (reading == null || reading.isFlat) return
    val colorblind = com.openjump.app.ui.theme.OpenJumpTheme.colors.colorblindSafe
    val absRoll = abs(reading.rollDegrees)
    val accentColor = when {
        reading.isLeveled -> CameraChrome.accent
        absRoll >= CameraHorizonLevelMath.WARN_TILT_DEG ->
            Color(if (colorblind) com.openjump.app.tracking.TrackingVisualStyle.COLORBLIND_UNCERTAIN_ARGB else 0xFFFBBF24)
        else -> CameraChrome.content.copy(alpha = 0.92f)
    }
    val referenceColor = if (reading.isLeveled) {
        CameraChrome.accent.copy(alpha = 0.95f)
    } else {
        CameraChrome.content.copy(alpha = 0.48f)
    }
    val shadowColor = Color.Black.copy(alpha = 0.55f)
    val showAngleLabel = !reading.isLeveled && absRoll <= CameraHorizonLevelMath.MAX_ANGLE_LABEL_DEG

    Column(
        modifier = modifier
            .testTag("camera-horizon-level")
            .clearAndSetSemantics {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(width = 164.dp, height = 44.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(width = 164.dp, height = 44.dp)) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val outerStart = size.width * 0.04f
                val outerEnd = size.width * 0.14f
                val rightStart = size.width - outerEnd
                val rightEnd = size.width - outerStart
                val refStroke = 2.dp.toPx()
                val shadowStroke = 4.dp.toPx()

                // Fixed left/right horizontal reference ticks (shadow + crisp foreground).
                drawLine(shadowColor, Offset(outerStart, cy), Offset(outerEnd, cy), shadowStroke, StrokeCap.Round)
                drawLine(shadowColor, Offset(rightStart, cy), Offset(rightEnd, cy), shadowStroke, StrokeCap.Round)
                drawLine(referenceColor, Offset(outerStart, cy), Offset(outerEnd, cy), refStroke, StrokeCap.Round)
                drawLine(referenceColor, Offset(rightStart, cy), Offset(rightEnd, cy), refStroke, StrokeCap.Round)

                // Rotating real-world horizon bar (-rollDegrees keeps it horizontal in space).
                val barHalfSpan = size.width * 0.30f
                val centerGap = if (reading.isLeveled) 0f else 5.dp.toPx()
                val visualRotation = if (reading.isLeveled) 0f else -reading.rollDegrees
                val barStroke = if (reading.isLeveled) 2.4.dp.toPx() else 2.dp.toPx()

                rotate(degrees = visualRotation, pivot = Offset(cx, cy)) {
                    if (centerGap <= 0f) {
                        drawLine(
                            shadowColor,
                            Offset(cx - barHalfSpan, cy),
                            Offset(cx + barHalfSpan, cy),
                            shadowStroke,
                            StrokeCap.Round,
                        )
                        drawLine(
                            accentColor,
                            Offset(cx - barHalfSpan, cy),
                            Offset(cx + barHalfSpan, cy),
                            barStroke,
                            StrokeCap.Round,
                        )
                    } else {
                        drawLine(
                            shadowColor,
                            Offset(cx - barHalfSpan, cy),
                            Offset(cx - centerGap, cy),
                            shadowStroke,
                            StrokeCap.Round,
                        )
                        drawLine(
                            shadowColor,
                            Offset(cx + centerGap, cy),
                            Offset(cx + barHalfSpan, cy),
                            shadowStroke,
                            StrokeCap.Round,
                        )
                        drawLine(
                            accentColor,
                            Offset(cx - barHalfSpan, cy),
                            Offset(cx - centerGap, cy),
                            barStroke,
                            StrokeCap.Round,
                        )
                        drawLine(
                            accentColor,
                            Offset(cx + centerGap, cy),
                            Offset(cx + barHalfSpan, cy),
                            barStroke,
                            StrokeCap.Round,
                        )
                    }
                }

                // Subtle center anchor dot.
                drawCircle(shadowColor, radius = 3.dp.toPx(), center = Offset(cx, cy))
                drawCircle(accentColor, radius = 1.8.dp.toPx(), center = Offset(cx, cy))
            }
        }
        Spacer(Modifier.height(2.dp))
        // Reserve stable vertical slot so the level line never jumps vertically when crossing ±1.3°.
        Box(modifier = Modifier.height(24.dp), contentAlignment = Alignment.Center) {
            if (showAngleLabel) {
                Surface(
                    shape = ShapeTokens.full,
                    color = CameraChrome.surface.copy(alpha = 0.72f),
                ) {
                    Text(
                        text = stringResource(R.string.camera_horizon_degrees, absRoll),
                        modifier = Modifier
                            .testTag("camera-horizon-angle")
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        color = accentColor,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFeatureSettings = "tnum",
                            fontWeight = FontWeight.SemiBold,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

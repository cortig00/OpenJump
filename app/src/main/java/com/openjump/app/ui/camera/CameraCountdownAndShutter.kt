package com.openjump.app.ui.camera

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openjump.app.R
import com.openjump.app.camera.JumpCameraState
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing

/** Per-visit recording delay options for solo gym framing on a tripod. */
internal enum class CameraCountdownOption(val seconds: Int) {
    OFF(0),
    THREE(3),
    FIVE(5),
    TEN(10),
    ;

    fun next(): CameraCountdownOption = when (this) {
        OFF -> THREE
        THREE -> FIVE
        FIVE -> TEN
        TEN -> OFF
    }
}

/** Activity contract for routing physical volume / Bluetooth shutter keys while CameraScreen is live. */
interface CameraHardwareShutterHost {
    fun setCameraShutterKeyHandler(handler: ((KeyEvent) -> Boolean)?)
}

internal enum class ShutterKeyDecision {
    /** Do not consume; let Android handle system volume or navigation normally. */
    IGNORE_PASS_THROUGH,

    /** Consume without toggling recording (e.g. ACTION_UP, key hold repeat, or debounce window). */
    CONSUME_ONLY,

    /** Consume and trigger start / stop / cancel countdown. */
    TRIGGER_SHUTTER,
}

/** Pure Android-free policy for volume buttons and Bluetooth camera shutter remotes. */
internal object CameraHardwareShutterPolicy {
    /** Debounce bouncy Bluetooth HID shutter remotes that emit double presses within milliseconds. */
    const val MIN_TRIGGER_INTERVAL_MS = 350L

    fun isShutterKeyCode(keyCode: Int): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_VOLUME_UP,
        KeyEvent.KEYCODE_VOLUME_DOWN,
        KeyEvent.KEYCODE_CAMERA,
        -> true
        else -> false
    }

    fun evaluateKeyEvent(
        keyCode: Int,
        isActionDown: Boolean,
        repeatCount: Int,
        state: JumpCameraState,
        countdownActive: Boolean,
        dialogOpen: Boolean,
        permissionsGranted: Boolean,
        elapsedRealtimeMs: Long,
        lastTriggerMs: Long,
    ): ShutterKeyDecision {
        if (!isShutterKeyCode(keyCode) || !permissionsGranted || dialogOpen) {
            return ShutterKeyDecision.IGNORE_PASS_THROUGH
        }
        if (!countdownActive && (state == JumpCameraState.BLOCKED || state == JumpCameraState.ERROR)) {
            return ShutterKeyDecision.IGNORE_PASS_THROUGH
        }
        if (!isActionDown || repeatCount > 0) {
            return ShutterKeyDecision.CONSUME_ONLY
        }
        if (!countdownActive && (state == JumpCameraState.BINDING || state == JumpCameraState.FINALIZING)) {
            return ShutterKeyDecision.CONSUME_ONLY
        }
        if (lastTriggerMs >= 0L && (elapsedRealtimeMs - lastTriggerMs) < MIN_TRIGGER_INTERVAL_MS) {
            return ShutterKeyDecision.CONSUME_ONLY
        }
        return ShutterKeyDecision.TRIGGER_SHUTTER
    }
}

/** Subtle countdown audio cues; respects device silent mode and degrades safely if audio is unavailable. */
internal class CameraCountdownTonePlayer(context: Context) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val toneGenerator: ToneGenerator? = runCatching {
        ToneGenerator(AudioManager.STREAM_MUSIC, 65)
    }.getOrNull()

    private fun canPlaySound(): Boolean =
        audioManager?.ringerMode != AudioManager.RINGER_MODE_SILENT

    fun playTick() {
        if (!canPlaySound()) return
        runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 60) }
    }

    fun playStart() {
        if (!canPlaySound()) return
        runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP2, 130) }
    }

    fun release() {
        runCatching { toneGenerator?.release() }
    }
}

/** Compact 48dp circular timer selector beside the shutter button (Off -> 3s -> 5s -> 10s). */
@Composable
internal fun CameraCountdownTimerButton(
    option: CameraCountdownOption,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = option != CameraCountdownOption.OFF
    val description = if (active) {
        stringResource(R.string.camera_timer_seconds, option.seconds)
    } else {
        stringResource(R.string.camera_timer_off)
    }
    Surface(
        modifier = modifier
            .size(48.dp)
            .testTag("camera-timer-selector"),
        shape = CircleShape,
        color = CameraChrome.surface,
        contentColor = if (active) CameraChrome.accent else CameraChrome.content,
        border = BorderStroke(1.dp, if (active) CameraChrome.accent else CameraChrome.outline),
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.semantics { contentDescription = description },
        ) {
            if (active) {
                Text(
                    text = stringResource(R.string.camera_timer_short_seconds, option.seconds),
                    color = CameraChrome.accent,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    maxLines = 1,
                )
            } else {
                Icon(
                    painter = painterResource(R.drawable.ic_camera_timer),
                    contentDescription = null,
                    tint = CameraChrome.content,
                )
            }
        }
    }
}

/** High-visibility centered countdown badge readable from across a gym rack. */
@Composable
internal fun CameraCountdownOverlay(
    secondsRemaining: Int,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Intercepts system Back while countdown is visible so pressing Back cancels the timer
    // without leaving the camera or duplicating BackHandlers inside CameraScreen.
    BackHandler(onBack = onCancel)
    val cancelDescription = stringResource(R.string.camera_countdown_cancel)
    Column(
        modifier = modifier
            .testTag("camera-countdown-overlay")
            .clickable(role = Role.Button, onClickLabel = cancelDescription, onClick = onCancel),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Surface(
            modifier = Modifier.size(132.dp),
            shape = CircleShape,
            color = CameraChrome.surface.copy(alpha = 0.86f),
            border = BorderStroke(3.dp, CameraChrome.accent),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = secondsRemaining.toString(),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    color = CameraChrome.content,
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = 68.sp,
                        lineHeight = 72.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    maxLines = 1,
                )
            }
        }
        Surface(
            shape = ShapeTokens.full,
            color = CameraChrome.surface.copy(alpha = 0.82f),
            border = BorderStroke(1.dp, CameraChrome.outline),
        ) {
            Text(
                text = stringResource(R.string.camera_countdown_hint),
                modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
                color = CameraChrome.content,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }
    }
}

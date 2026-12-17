package com.openjump.app.ui.selector

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

@Composable
fun VideoTransportControls(
    isPlaying: Boolean,
    enabled: Boolean,
    onPreviousFrame: () -> Unit,
    onTogglePlayback: () -> Unit,
    onNextFrame: () -> Unit,
    modifier: Modifier = Modifier,
    fps: Double? = null,
    onStepFrames: ((Int) -> Unit)? = null,
    jumpPrecision: Boolean = false,
    playbackSpeed: Float? = null,
    onCyclePlaybackSpeed: (() -> Unit)? = null,
) {
    val playPauseDescription = stringResource(
        if (isPlaying) R.string.selector_pause_video else R.string.selector_play_video,
    )
    Box(modifier = modifier) {
        Row(
            modifier = Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FrameStepButton(
                forward = false,
                description = stringResource(R.string.selector_previous_frame_description),
                enabled = enabled,
                fps = fps,
                onStep = onPreviousFrame,
                onStepFrames = onStepFrames,
                jumpPrecision = jumpPrecision,
            )
            PlayPauseButton(
                isPlaying = isPlaying,
                description = playPauseDescription,
                enabled = enabled,
                onClick = onTogglePlayback,
            )
            FrameStepButton(
                forward = true,
                description = stringResource(R.string.selector_next_frame_description),
                enabled = enabled,
                fps = fps,
                onStep = onNextFrame,
                onStepFrames = onStepFrames,
                jumpPrecision = jumpPrecision,
            )
        }
        if (playbackSpeed != null && onCyclePlaybackSpeed != null) {
            val isCustomSpeed = kotlin.math.abs(playbackSpeed - 1.0f) > 0.01f
            SelectorPlaybackSpeedChip(
                speed = playbackSpeed,
                enabled = enabled,
                containerColor = when {
                    !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                    isCustomSpeed -> MaterialTheme.colorScheme.primaryContainer
                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                },
                contentColor = when {
                    !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    isCustomSpeed -> MaterialTheme.colorScheme.onPrimaryContainer
                    else -> MaterialTheme.colorScheme.onSurface
                },
                border = if (enabled && isCustomSpeed) {
                    BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                } else {
                    null
                },
                minWidth = 56.dp,
                horizontalPadding = 12.dp,
                tag = "jump-transport-speed",
                onClick = onCyclePlaybackSpeed,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
    }
}

/**
 * Compact dark-glass floating transport pill anchored over the video viewport (bottom-center).
 * Shared by Encoder trim/review and Jumps marking so both modes keep identical ergonomics:
 * tap = exact ±1 frame, long-press = FPS-adaptive acceleration.
 */
@Composable
internal fun FloatingVideoTransportOverlay(
    isPlaying: Boolean,
    enabled: Boolean,
    onPreviousFrame: () -> Unit,
    onTogglePlayback: () -> Unit,
    onNextFrame: () -> Unit,
    modifier: Modifier = Modifier,
    fps: Double? = null,
    onStepFrames: ((Int) -> Unit)? = null,
    jumpPrecision: Boolean = false,
    containerTag: String = "video-floating-transport",
    playTag: String = "video-floating-play",
) {
    val playPauseDescription = stringResource(
        if (isPlaying) R.string.selector_pause_video else R.string.selector_play_video,
    )
    Surface(
        color = Color.Black.copy(alpha = 0.72f),
        shape = CircleShape,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        modifier = modifier.testTag(containerTag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CompactOverlayStepButton(
                forward = false,
                description = stringResource(R.string.selector_previous_frame_description),
                enabled = enabled,
                fps = fps,
                onStep = onPreviousFrame,
                onStepFrames = onStepFrames,
                jumpPrecision = jumpPrecision,
            )
            Surface(
                onClick = onTogglePlayback,
                enabled = enabled,
                shape = CircleShape,
                color = if (enabled) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.16f),
                contentColor = if (enabled) MaterialTheme.colorScheme.onPrimary else Color.White.copy(alpha = 0.45f),
                modifier = Modifier
                    .size(48.dp)
                    .semantics { contentDescription = playPauseDescription }
                    .testTag(playTag),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    PlayPauseIcon(isPlaying)
                }
            }
            CompactOverlayStepButton(
                forward = true,
                description = stringResource(R.string.selector_next_frame_description),
                enabled = enabled,
                fps = fps,
                onStep = onNextFrame,
                onStepFrames = onStepFrames,
                jumpPrecision = jumpPrecision,
            )
        }
    }
}

@Composable
private fun SelectorPlaybackSpeedChip(
    speed: Float,
    enabled: Boolean,
    containerColor: Color,
    contentColor: Color,
    border: BorderStroke?,
    minWidth: Dp,
    horizontalPadding: Dp,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val speedLabel = formatSelectorPlaybackSpeed(speed)
    val speedDesc = stringResource(R.string.result_video_speed_option, speedLabel)
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        border = border,
        modifier = modifier
            .heightIn(min = 48.dp)
            .widthIn(min = minWidth)
            .semantics {
                contentDescription = speedDesc
                role = Role.Button
            }
            .testTag(tag),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = horizontalPadding),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = speedLabel,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CompactOverlayStepButton(
    forward: Boolean,
    description: String,
    enabled: Boolean,
    fps: Double?,
    onStep: () -> Unit,
    onStepFrames: ((Int) -> Unit)?,
    jumpPrecision: Boolean,
) {
    val currentOnStep by rememberUpdatedState(onStep)
    var pressed by remember { mutableStateOf(false) }
    var repeating by remember { mutableStateOf(false) }
    RepeatFrameStep(
        active = pressed && enabled,
        forward = forward,
        fps = fps,
        jumpPrecision = jumpPrecision,
        initialDelayMs = if (jumpPrecision) JUMP_REPEAT_START_DELAY_MS else 0L,
        onStep = onStep,
        onStepFrames = onStepFrames,
        stillPressed = { pressed },
        onRepeatingChange = { repeating = it },
    )
    Surface(
        color = when {
            !enabled -> Color.Transparent
            repeating -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            else -> Color.White.copy(alpha = 0.12f)
        },
        contentColor = if (enabled) Color.White else Color.White.copy(alpha = 0.35f),
        shape = CircleShape,
        modifier = Modifier
            .size(48.dp)
            .semantics {
                contentDescription = description
                role = Role.Button
                if (enabled) {
                    onClick {
                        currentOnStep()
                        true
                    }
                } else {
                    disabled()
                }
            }
            .stepHoldPointerInput(
                enabled = enabled,
                jumpPrecision = jumpPrecision,
                onImmediateStep = { currentOnStep() },
                onPressedChange = { pressed = it },
                onRelease = {
                    pressed = false
                    repeating = false
                },
            ),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(R.drawable.ic_arrow_back),
                contentDescription = null,
                modifier = Modifier
                    .size(22.dp)
                    .rotate(if (forward) 180f else 0f),
            )
        }
    }
}

@Composable
internal fun PlayPauseButton(
    isPlaying: Boolean,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val containerColor = if (enabled) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    }
    val contentColor = if (enabled) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(64.dp)
            .semantics { contentDescription = description },
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Box(contentAlignment = Alignment.Center) {
            PlayPauseIcon(isPlaying)
        }
    }
}

@Composable
internal fun PlayPauseIcon(isPlaying: Boolean) {
    val color = LocalContentColor.current
    Canvas(Modifier.size(24.dp)) {
        if (isPlaying) {
            drawRect(
                color,
                topLeft = Offset(size.width / 6f, size.height / 12f),
                size = Size(size.width / 5f, size.height * 5f / 6f),
            )
            drawRect(
                color,
                topLeft = Offset(size.width * 19f / 30f, size.height / 12f),
                size = Size(size.width / 5f, size.height * 5f / 6f),
            )
        } else {
            drawPath(
                path = Path().apply {
                    moveTo(size.width * 5f / 24f, size.height / 12f)
                    lineTo(size.width * 7f / 8f, size.height / 2f)
                    lineTo(size.width * 5f / 24f, size.height * 11f / 12f)
                    close()
                },
                color = color,
            )
        }
    }
}

@Composable
internal fun FrameStepButton(
    forward: Boolean,
    description: String,
    enabled: Boolean,
    fps: Double? = null,
    onStep: () -> Unit,
    onStepFrames: ((Int) -> Unit)? = null,
    jumpPrecision: Boolean = false,
) {
    val currentOnStep by rememberUpdatedState(onStep)
    var pressed by remember { mutableStateOf(false) }
    var repeating by remember { mutableStateOf(false) }
    RepeatFrameStep(
        active = pressed && enabled,
        forward = forward,
        fps = fps,
        jumpPrecision = jumpPrecision,
        initialDelayMs = if (jumpPrecision) JUMP_REPEAT_START_DELAY_MS else 0L,
        onStep = onStep,
        onStepFrames = onStepFrames,
        stillPressed = { pressed },
        onRepeatingChange = { repeating = it },
    )

    // F034 scoped style: idle frame-step uses a neutral container so the only
    // saturated surface in analysis stays the primary play control. Hold
    // repeat keeps the primaryContainer flash, animation/semantics/hold intact.
    val targetContainer = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
        repeating -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val targetContent = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        repeating -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val container by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = tween(durationMillis = 120),
        label = "frameStepContainer",
    )
    val content by animateColorAsState(
        targetValue = targetContent,
        animationSpec = tween(durationMillis = 120),
        label = "frameStepContent",
    )
    Surface(
        color = container,
        contentColor = content,
        shape = CircleShape,
        modifier = Modifier
            .size(56.dp)
            .semantics {
                contentDescription = description
                role = Role.Button
                if (enabled) {
                    onClick {
                        currentOnStep()
                        true
                    }
                } else {
                    disabled()
                }
            }
            .stepHoldPointerInput(
                enabled = enabled,
                jumpPrecision = jumpPrecision,
                onImmediateStep = { currentOnStep() },
                onPressedChange = { pressed = it },
                onRelease = {
                    pressed = false
                    repeating = false
                },
            ),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(R.drawable.ic_arrow_back),
                contentDescription = null,
                modifier = Modifier
                    .size(28.dp)
                    .rotate(if (forward) 180f else 0f),
            )
        }
    }
}

private const val JUMP_REPEAT_START_DELAY_MS = 180L

private fun Modifier.stepHoldPointerInput(
    enabled: Boolean,
    jumpPrecision: Boolean,
    onImmediateStep: () -> Unit,
    onPressedChange: (Boolean) -> Unit,
    onRelease: () -> Unit,
): Modifier = pointerInput(enabled, jumpPrecision) {
    if (!enabled) return@pointerInput
    if (jumpPrecision) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true)
            down.consume()
            onImmediateStep()
            onPressedChange(true)
            try {
                waitForUpOrCancellation()
            } finally {
                onRelease()
            }
        }
    } else {
        detectTapGestures(
            onPress = {
                try {
                    tryAwaitRelease()
                } finally {
                    onRelease()
                }
            },
            onTap = { onImmediateStep() },
            onLongPress = { onPressedChange(true) },
        )
    }
}

@Composable
private fun RepeatFrameStep(
    active: Boolean,
    forward: Boolean,
    fps: Double?,
    jumpPrecision: Boolean,
    initialDelayMs: Long,
    onStep: () -> Unit,
    onStepFrames: ((Int) -> Unit)?,
    stillPressed: () -> Boolean,
    onRepeatingChange: (Boolean) -> Unit,
) {
    val step by rememberUpdatedState(onStep)
    val stepFrames by rememberUpdatedState(onStepFrames)
    val setRepeating by rememberUpdatedState(onRepeatingChange)
    LaunchedEffect(active, forward, fps, jumpPrecision, initialDelayMs) {
        if (!active) {
            setRepeating(false)
            return@LaunchedEffect
        }
        if (initialDelayMs > 0L) {
            delay(initialDelayMs)
            if (!isActive || !stillPressed()) return@LaunchedEffect
        }
        val start = SystemClock.uptimeMillis()
        val jumpRepeat = if (jumpPrecision) JumpFrameRepeat(fps) else null
        setRepeating(true)
        try {
            // Check the press itself too, since effect cancellation waits for recomposition.
            while (isActive && stillPressed()) {
                val elapsed = SystemClock.uptimeMillis() - start
                val pulse = jumpRepeat?.next(elapsed)
                val action = stepFrames
                if (action == null) {
                    step()
                } else {
                    val delta = pulse?.frames ?: adaptiveFrameStep(elapsed, fps)
                    action(if (forward) delta else -delta)
                }
                delay(pulse?.delayMs ?: frameRepeatDelayMs(elapsed))
            }
        } finally {
            setRepeating(false)
        }
    }
}

/** Progressive autorepeat: precise at first, faster after a sustained hold. */
internal fun frameRepeatDelayMs(elapsedSinceRepeatStartedMs: Long): Long = when {
    elapsedSinceRepeatStartedMs < 800L -> 120L
    elapsedSinceRepeatStartedMs < 2_000L -> 70L
    else -> 35L
}

/**
 * Adaptive frame-step size while holding previous/next frame buttons.
 * Stays at 1 frame for the first 500 ms for short micro-adjustments, then scales proportionally
 * to real video FPS (~50 ms/pulse from 0.5–1.4 s, ~120 ms/pulse after 1.4 s) so traversing a
 * jump flight takes under 1 s regardless of 30, 60, 120 or 240 fps capture.
 */
internal fun adaptiveFrameStep(elapsedSinceRepeatStartedMs: Long, fps: Double?): Int {
    val safeFps = fps?.takeIf { it.isFinite() && it >= 10.0 } ?: 30.0
    return when {
        elapsedSinceRepeatStartedMs < 500L -> 1
        elapsedSinceRepeatStartedMs < 1_400L -> (safeFps * 0.05).roundToInt().coerceAtLeast(2)
        else -> (safeFps * 0.12).roundToInt().coerceAtLeast(4)
    }
}

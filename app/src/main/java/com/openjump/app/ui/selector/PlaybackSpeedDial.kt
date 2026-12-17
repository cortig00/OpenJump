package com.openjump.app.ui.selector

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.openjump.app.R
import com.openjump.app.ui.theme.OpenJumpTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin

internal val SELECTOR_PLAYBACK_SPEEDS = listOf(4.0f, 2.0f, 1.0f, 0.5f, 0.25f, 0.1f)
private val DIAL_STOP_ANGLES = listOf(-68f, -41f, -14f, 14f, 41f, 68f)
private const val RAD_PER_DEG = (PI / 180.0).toFloat()

internal fun formatSelectorPlaybackSpeed(speed: Float): String = when {
    speed < 0.18f -> "0.1×"
    speed < 0.35f -> "0.25×"
    speed < 0.75f -> "0.5×"
    speed < 1.5f -> "1×"
    speed < 3.0f -> "2×"
    else -> "4×"
}

internal fun nextSelectorPlaybackSpeed(current: Float): Float = when {
    current > 3.0f -> 1.0f
    current > 1.5f -> 4.0f
    current > 0.75f -> 0.5f
    current > 0.35f -> 0.25f
    current > 0.18f -> 0.1f
    else -> 2.0f
}

internal fun selectorSpeedIndex(speed: Float): Int {
    val safe = speed.takeIf { it.isFinite() && it > 0f } ?: 1.0f
    val targetLog = ln(safe.toDouble())
    return SELECTOR_PLAYBACK_SPEEDS.indices.minByOrNull { idx ->
        abs(ln(SELECTOR_PLAYBACK_SPEEDS[idx].toDouble()) - targetLog)
    } ?: 2
}

internal fun selectorSpeedAtAngle(angleDeg: Float): Float {
    val clamped = angleDeg.coerceIn(DIAL_STOP_ANGLES.first(), DIAL_STOP_ANGLES.last())
    val idx = DIAL_STOP_ANGLES.indices.minByOrNull { abs(DIAL_STOP_ANGLES[it] - clamped) } ?: 2
    return SELECTOR_PLAYBACK_SPEEDS[idx]
}

/** Mini speedometer arc icon whose needle tilts from slow-left (0.1x) to fast-right (4x). */
@Composable
internal fun SpeedometerGlyph(
    speed: Float,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val idx = selectorSpeedIndex(speed)
    // SELECTOR_PLAYBACK_SPEEDS is 4x (idx 0, right) -> 0.1x (idx 5, left).
    val targetSweep = 12f + (1f - idx / 5f) * (206f - 12f)
    val animatedNeedle by animateFloatAsState(
        targetValue = targetSweep,
        animationSpec = spring(stiffness = 480f, dampingRatio = 0.8f),
        label = "speedGlyphNeedle",
    )
    Canvas(modifier.size(18.dp)) {
        val stroke = 1.8.dp.toPx()
        val inset = stroke
        val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
        drawArc(
            color = tint.copy(alpha = 0.42f),
            startAngle = 160f,
            sweepAngle = 220f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        val angleRad = (160f + animatedNeedle) * RAD_PER_DEG
        val radius = arcSize.minDimension * 0.44f
        drawLine(
            color = tint,
            start = center,
            end = Offset(center.x + cos(angleRad) * radius, center.y + sin(angleRad) * radius),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawCircle(color = tint, radius = stroke * 0.72f, center = center)
    }
}

/**
 * Top-left dark-glass speed trigger that expands into a visual semi-circular radial speed dial
 * (`4×` at the top to `0.1×` at the bottom), supporting both tap-to-pick and drag-along-arc.
 */
@Composable
internal fun FloatingPlaybackSpeedDial(
    speed: Float,
    enabled: Boolean,
    onSelectSpeed: (Float) -> Unit,
    modifier: Modifier = Modifier,
    tag: String = "jump-floating-speed",
) {
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(enabled) {
        if (!enabled) expanded = false
    }
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val isFaster = speed > 1.05f
    val isCustom = abs(speed - 1.0f) > 0.01f
    val accentColor = if (isFaster) OpenJumpTheme.colors.warning else MaterialTheme.colorScheme.primary
    val speedLabel = formatSelectorPlaybackSpeed(speed)
    val speedDesc = stringResource(R.string.result_video_speed_option, speedLabel)
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) -90f else 90f,
        animationSpec = spring(stiffness = 500f, dampingRatio = 0.85f),
        label = "speedChevron",
    )

    Box(modifier = modifier) {
        Surface(
            onClick = { if (enabled) expanded = !expanded },
            enabled = enabled,
            shape = CircleShape,
            color = when {
                !enabled -> Color(0xFF141916).copy(alpha = 0.45f)
                expanded || isCustom -> Color(0xFF141916).copy(alpha = 0.92f)
                else -> Color(0xFF141916).copy(alpha = 0.84f)
            },
            contentColor = if (enabled) Color.White else Color.White.copy(alpha = 0.38f),
            border = BorderStroke(
                1.dp,
                when {
                    !enabled -> Color.White.copy(alpha = 0.14f)
                    expanded || isCustom -> accentColor.copy(alpha = 0.85f)
                    else -> Color.White.copy(alpha = 0.28f)
                },
            ),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .semantics {
                    contentDescription = speedDesc
                    role = Role.Button
                }
                .testTag(tag),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SpeedometerGlyph(
                    speed = speed,
                    tint = when {
                        !enabled -> Color.White.copy(alpha = 0.38f)
                        isCustom -> accentColor
                        else -> Color.White
                    },
                )
                Text(
                    text = speedLabel,
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = when {
                        !enabled -> Color.White.copy(alpha = 0.38f)
                        isCustom -> accentColor
                        else -> Color.White
                    },
                    maxLines = 1,
                )
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    modifier = Modifier
                        .size(14.dp)
                        .rotate(chevronRotation),
                )
            }
        }

        if (expanded && enabled) {
            val popupOffsetY = remember(density) { with(density) { 54.dp.roundToPx() } }
            Popup(
                alignment = Alignment.TopStart,
                offset = IntOffset(0, popupOffsetY),
                onDismissRequest = { expanded = false },
                properties = PopupProperties(focusable = true),
            ) {
                SemiCircularSpeedDialMenu(
                    selectedSpeed = speed,
                    onSelectSpeed = { chosen ->
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelectSpeed(chosen)
                    },
                    onDismiss = { expanded = false },
                )
            }
        }
    }
}

@Composable
private fun SemiCircularSpeedDialMenu(
    selectedSpeed: Float,
    onSelectSpeed: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    val latestOnSelect by rememberUpdatedState(onSelectSpeed)
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val selectedIndex = selectorSpeedIndex(selectedSpeed)
    val needleAngle by animateFloatAsState(
        targetValue = DIAL_STOP_ANGLES[selectedIndex],
        animationSpec = spring(stiffness = 480f, dampingRatio = 0.78f),
        label = "dialNeedle",
    )
    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val warningColor = OpenJumpTheme.colors.warning

    val dialWidth = 168.dp
    val dialHeight = 284.dp
    val hubOffset = remember(density) { with(density) { Offset(26.dp.toPx(), 142.dp.toPx()) } }
    val trackRadiusPx = remember(density) { with(density) { 62.dp.toPx() } }
    val pillRadiusPx = remember(density) { with(density) { 106.dp.toPx() } }
    val pillWidthDp = 50.dp
    val pillHeightDp = 30.dp
    val pillHalfWidthPx = remember(density) { with(density) { (pillWidthDp / 2).toPx() } }
    val pillHalfHeightPx = remember(density) { with(density) { (pillHeightDp / 2).toPx() } }

    Surface(
        shape = RoundedCornerShape(
            topStart = 20.dp,
            bottomStart = 20.dp,
            topEnd = 142.dp,
            bottomEnd = 142.dp,
        ),
        color = Color(0xFF141916).copy(alpha = 0.94f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
        shadowElevation = 10.dp,
        modifier = Modifier
            .size(dialWidth, dialHeight)
            .testTag("jump-speed-dial")
            .pointerInput(Unit) {
                var lastPicked: Float? = null
                detectDragGestures(
                    onDragStart = { pos ->
                        val angle = atan2(pos.y - hubOffset.y, pos.x - hubOffset.x) / RAD_PER_DEG
                        val picked = selectorSpeedAtAngle(angle)
                        lastPicked = picked
                        latestOnSelect(picked)
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val angle = atan2(
                            change.position.y - hubOffset.y,
                            change.position.x - hubOffset.x,
                        ) / RAD_PER_DEG
                        val picked = selectorSpeedAtAngle(angle)
                        if (picked != lastPicked) {
                            lastPicked = picked
                            latestOnSelect(picked)
                        }
                    },
                    onDragEnd = { latestOnDismiss() },
                    onDragCancel = { latestOnDismiss() },
                )
            },
    ) {
        Box(Modifier.fillMaxSize()) {
            Canvas(Modifier.fillMaxSize()) {
                val trackDiameter = trackRadiusPx * 2f
                val arcTopLeft = Offset(hubOffset.x - trackRadiusPx, hubOffset.y - trackRadiusPx)
                val arcSize = Size(trackDiameter, trackDiameter)
                drawArc(
                    color = Color.White.copy(alpha = 0.16f),
                    startAngle = DIAL_STOP_ANGLES.first(),
                    sweepAngle = DIAL_STOP_ANGLES.last() - DIAL_STOP_ANGLES.first(),
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                )
                val neutralAngle = DIAL_STOP_ANGLES[2] // 1×
                val sweepFromNeutral = needleAngle - neutralAngle
                val activeColor = if (needleAngle < neutralAngle - 1f) warningColor else primaryColor
                if (abs(sweepFromNeutral) > 0.5f) {
                    drawArc(
                        color = activeColor.copy(alpha = 0.85f),
                        startAngle = neutralAngle,
                        sweepAngle = sweepFromNeutral,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
                DIAL_STOP_ANGLES.forEachIndexed { i, angleDeg ->
                    val rad = angleDeg * RAD_PER_DEG
                    val dotCenter = Offset(
                        hubOffset.x + cos(rad) * trackRadiusPx,
                        hubOffset.y + sin(rad) * trackRadiusPx,
                    )
                    drawCircle(
                        color = if (i == selectedIndex) activeColor else Color.White.copy(alpha = 0.45f),
                        radius = if (i == selectedIndex) 4.dp.toPx() else 2.2.dp.toPx(),
                        center = dotCenter,
                    )
                }
                val needleRad = needleAngle * RAD_PER_DEG
                val needleTip = Offset(
                    hubOffset.x + cos(needleRad) * trackRadiusPx,
                    hubOffset.y + sin(needleRad) * trackRadiusPx,
                )
                drawLine(
                    color = activeColor,
                    start = hubOffset,
                    end = needleTip,
                    strokeWidth = 2.5.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawCircle(color = activeColor, radius = 5.5.dp.toPx(), center = hubOffset)
                drawCircle(color = Color(0xFF141916), radius = 2.2.dp.toPx(), center = hubOffset)
            }

            SELECTOR_PLAYBACK_SPEEDS.forEachIndexed { idx, preset ->
                val rad = DIAL_STOP_ANGLES[idx] * RAD_PER_DEG
                val centerX = hubOffset.x + cos(rad) * pillRadiusPx
                val centerY = hubOffset.y + sin(rad) * pillRadiusPx
                val selected = idx == selectedIndex
                val isFaster = preset > 1.05f
                val label = formatSelectorPlaybackSpeed(preset)
                val pillColor = when {
                    selected && isFaster -> warningColor
                    selected -> primaryColor
                    else -> Color.White.copy(alpha = 0.10f)
                }
                val textColor = when {
                    selected && isFaster -> Color(0xFF1A1400)
                    selected -> onPrimaryColor
                    else -> Color.White
                }
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                (centerX - pillHalfWidthPx).roundToInt(),
                                (centerY - pillHalfHeightPx).roundToInt(),
                            )
                        }
                        .size(pillWidthDp, pillHeightDp)
                        .clip(CircleShape)
                        .background(pillColor)
                        .clickable(role = Role.Button) {
                            latestOnSelect(preset)
                            latestOnDismiss()
                        }
                        .testTag("jump-speed-option-$label"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = textColor,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

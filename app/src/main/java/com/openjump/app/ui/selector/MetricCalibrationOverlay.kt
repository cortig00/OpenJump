package com.openjump.app.ui.selector

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.ui.theme.OpenJumpTheme
import kotlin.math.hypot

/**
 * Manual A/B reference overlay.
 *
 * - Default presentation keeps the shared Saltos look (blue A / orange B).
 * - [encoderEmphasis] switches only the Encoder route to green A/B with labels and halo.
 * - [precisionReticles] switches to hollow precision crosshairs with optional 1-finger
 *   drag-to-adjust via [onMovePoint], yielding immediately to 2-finger pinch zoom.
 */
@Composable
fun MetricCalibrationOverlay(
    mapper: VideoCoordinateMapper,
    pointA: ImagePoint?,
    pointB: ImagePoint?,
    enabled: Boolean,
    onPoint: (ImagePoint) -> Unit,
    modifier: Modifier = Modifier,
    encoderEmphasis: Boolean = false,
    contentLabel: String? = null,
    onMovePoint: ((isPointA: Boolean, point: ImagePoint) -> Unit)? = null,
    precisionReticles: Boolean = false,
) {
    val emphasisColor = OpenJumpTheme.colors.positive
    val pointColorA = if (encoderEmphasis) emphasisColor else Color(0xFF64B5F6)
    val pointColorB = if (encoderEmphasis) emphasisColor else Color(0xFFFFB74D)
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val hitRadiusPx = with(density) { 36.dp.toPx() }
    val labelTextSize = with(density) { 14.sp.toPx() }
    val labelFill = remember(labelTextSize) {
        Paint().apply {
            color = android.graphics.Color.WHITE
            textSize = labelTextSize
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
    }
    val labelHalo = remember(labelTextSize) {
        Paint().apply {
            color = android.graphics.Color.argb(220, 0, 0, 0)
            textSize = labelTextSize
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            style = Paint.Style.STROKE
            strokeWidth = labelTextSize * 0.28f
            strokeJoin = Paint.Join.ROUND
            isAntiAlias = true
        }
    }

    var draggingPointA by remember { mutableStateOf<Boolean?>(null) }
    val latestMapper by rememberUpdatedState(mapper)
    val latestPointA by rememberUpdatedState(pointA)
    val latestPointB by rememberUpdatedState(pointB)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestOnPoint by rememberUpdatedState(onPoint)
    val latestOnMovePoint by rememberUpdatedState(onMovePoint)

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .semantics { if (contentLabel != null) contentDescription = contentLabel }
            .pointerInput(enabled, onMovePoint != null) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    if (!latestEnabled) return@awaitEachGesture
                    val moveHandler = latestOnMovePoint
                    val grabbedIsA = if (moveHandler != null) {
                        val aView = latestPointA?.let(latestMapper::videoToView)
                        val bView = latestPointB?.let(latestMapper::videoToView)
                        val distA = aView?.let { hypot(down.position.x - it.x, down.position.y - it.y) }
                        val distB = bView?.let { hypot(down.position.x - it.x, down.position.y - it.y) }
                        when {
                            distA != null && distA <= hitRadiusPx && (distB == null || distA <= distB) -> true
                            distB != null && distB <= hitRadiusPx -> false
                            else -> null
                        }
                    } else null

                    var dragged = false
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.any { it.isConsumed } || event.changes.count { it.pressed } > 1) {
                            draggingPointA = null
                            return@awaitEachGesture
                        }
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (!dragged) {
                                latestMapper.viewToVideo(
                                    ImagePoint(down.position.x.toDouble(), down.position.y.toDouble()),
                                )?.let(latestOnPoint)
                            }
                            draggingPointA = null
                            return@awaitEachGesture
                        }
                        if (grabbedIsA != null && moveHandler != null) {
                            if (!dragged && (change.position - down.position).getDistance() >= viewConfiguration.touchSlop) {
                                dragged = true
                                draggingPointA = grabbedIsA
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            if (dragged) {
                                change.consume()
                                latestMapper.clampedViewToVideo(change.position)?.let { videoPt ->
                                    moveHandler(grabbedIsA, videoPt)
                                }
                            }
                        }
                    }
                    draggingPointA = null
                }
            },
    ) {
        val a = pointA?.let(mapper::videoToView)
        val b = pointB?.let(mapper::videoToView)
        if (a != null && b != null) {
            val aOff = Offset(a.x.toFloat(), a.y.toFloat())
            val bOff = Offset(b.x.toFloat(), b.y.toFloat())
            if (precisionReticles) {
                drawLine(Color.Black.copy(alpha = 0.55f), aOff, bOff, strokeWidth = 6f, cap = StrokeCap.Round)
            }
            drawLine(
                if (encoderEmphasis) emphasisColor else Color(0xFF64B5F6),
                aOff,
                bOff,
                strokeWidth = if (precisionReticles) 3.5f else 4f,
                cap = StrokeCap.Round,
            )
        }
        val entries = listOfNotNull(
            a?.let { Triple(true, it, pointColorA) },
            b?.let { Triple(false, it, pointColorB) },
        )
        entries.forEach { (isA, point, color) ->
            val center = Offset(point.x.toFloat(), point.y.toFloat())
            val activeDrag = draggingPointA == isA
            if (precisionReticles) {
                drawHollowPrecisionReticle(center = center, color = color, activeDrag = activeDrag)
            } else {
                drawCircle(Color.Black.copy(alpha = 0.75f), 14f, center)
                drawCircle(color, 10f, center)
                drawCircle(Color.White, 10f, center, style = Stroke(2f))
            }
            if (encoderEmphasis || precisionReticles) {
                val label = if (isA) "A" else "B"
                val verticalLift = if (activeDrag) 52f else if (precisionReticles) 34f else 30f
                val labelOffset = Offset(center.x, center.y - verticalLift)
                drawContext.canvas.nativeCanvas.drawText(label, labelOffset.x, labelOffset.y, labelHalo)
                drawContext.canvas.nativeCanvas.drawText(label, labelOffset.x, labelOffset.y, labelFill)
            }
        }
    }
}

/** Converts a touch position to video coordinates clamped to the visible video frame rect. */
internal fun VideoCoordinateMapper.clampedViewToVideo(position: Offset): ImagePoint? {
    val rect = contentRect
    if (rect.width <= 0.0 || rect.height <= 0.0) return null
    val cx = position.x.toDouble().coerceIn(rect.left, rect.right)
    val cy = position.y.toDouble().coerceIn(rect.top, rect.bottom)
    return viewToVideo(ImagePoint(cx, cy))
}

/** Open-center precision crosshair so the exact floor edge/toe/heel pixel stays visible. */
internal fun DrawScope.drawHollowPrecisionReticle(
    center: Offset,
    color: Color,
    activeDrag: Boolean = false,
) {
    val ringRadius = (if (activeDrag) 22.dp else 13.dp).toPx()
    val tickOuter = ringRadius + (if (activeDrag) 10.dp else 6.dp).toPx()
    val tickInner = ringRadius - (if (activeDrag) 4.dp else 2.dp).toPx()
    val shadow = Color.Black.copy(alpha = 0.68f)
    val shadowStroke = (if (activeDrag) 5.dp else 4.dp).toPx()
    val mainStroke = (if (activeDrag) 2.5.dp else 2.dp).toPx()

    // Ring (shadow + colored stroke; hollow interior keeps target pixel unobstructed).
    drawCircle(shadow, radius = ringRadius, center = center, style = Stroke(shadowStroke))
    drawCircle(color, radius = ringRadius, center = center, style = Stroke(mainStroke))

    // Four cardinal precision ticks.
    val ticks = listOf(
        Offset(center.x - tickOuter, center.y) to Offset(center.x - tickInner, center.y),
        Offset(center.x + tickInner, center.y) to Offset(center.x + tickOuter, center.y),
        Offset(center.x, center.y - tickOuter) to Offset(center.x, center.y - tickInner),
        Offset(center.x, center.y + tickInner) to Offset(center.x, center.y + tickOuter),
    )
    ticks.forEach { (start, end) ->
        drawLine(shadow, start, end, strokeWidth = shadowStroke, cap = StrokeCap.Round)
        drawLine(Color.White, start, end, strokeWidth = mainStroke, cap = StrokeCap.Round)
    }

    // Tiny high-contrast center dot.
    drawCircle(shadow, radius = 2.6.dp.toPx(), center = center)
    drawCircle(color, radius = 1.6.dp.toPx(), center = center)
}

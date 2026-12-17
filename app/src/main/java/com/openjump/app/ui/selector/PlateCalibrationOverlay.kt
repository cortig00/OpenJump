package com.openjump.app.ui.selector

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.tracking.TrackingVisualStyle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One effective plate outline (circle when perpendicular, true projected ellipse when oblique).
 *
 * When [onEllipseRotatedChanged] (or [onEllipseChanged]) is supplied, exposes two independent
 * axis handles at all times (even when starting from a circle):
 * - Primary handle on the major-axis rim adjusts that axis length and rotates the ellipse
 *   around its center (with a gentle snap at 0° / 90°).
 * - Secondary handle on the perpendicular axis adjusts width independently and smoothly crosses
 *   1:1 without disappearing.
 * Editing never commits scale or starts tracking.
 */
@Composable
fun PlateCalibrationOverlay(
    mapper: VideoCoordinateMapper,
    proposal: PlateCalibrationProposal,
    onGeometryChanged: (ImagePoint, Double) -> Unit,
    interactive: Boolean = true,
    modifier: Modifier = Modifier,
    onEllipseChanged: ((ImagePoint, Double, Double) -> Unit)? = null,
    onEllipseRotatedChanged: ((ImagePoint, Double, Double, Double) -> Unit)? = null,
) {
    val description = stringResource(R.string.selector_plate_review_overlay_description)
    val colorblind = com.openjump.app.ui.theme.OpenJumpTheme.colors.colorblindSafe
    // High-luminance amber/yellow designed for contrast over dark gym video in both Light and Dark themes.
    val color = Color(TrackingVisualStyle.uncertainArgb(colorblind))
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val hitRadius = with(density) { 24.dp.toPx() }
    var activeDragMode by remember { mutableStateOf<PlateDragMode?>(null) }
    val center = mapper.videoToView(proposal.center)
    val supportsFullEllipse = onEllipseRotatedChanged != null || onEllipseChanged != null
    val elliptical = proposal.isElliptical
    val a = proposal.diameterPx / 2.0
    val b = proposal.minorAxisPx / 2.0
    val cosA = cos(proposal.angleRadians)
    val sinA = sin(proposal.angleRadians)

    // When ellipse editing is enabled, place the primary handle directly on the major-axis endpoint
    // (length + rotation) and the secondary handle on the perpendicular axis endpoint (width),
    // keeping BOTH handles visible even on a 1:1 circle so users can shape an ellipse effortlessly.
    val handleVideo = if (supportsFullEllipse) {
        ImagePoint(
            proposal.center.x + a * cosA,
            proposal.center.y + a * sinA,
        )
    } else {
        val diagonal = proposal.diameterPx / (2.0 * sqrt(2.0))
        ImagePoint(proposal.center.x + diagonal, proposal.center.y + diagonal)
    }
    val handle = mapper.videoToView(handleVideo)
    val screenRadius = hypot(handle.x - center.x, handle.y - center.y)

    val minorHandle = if (supportsFullEllipse) {
        mapper.videoToView(
            ImagePoint(
                proposal.center.x + b * sinA,
                proposal.center.y - b * cosA,
            ),
        )
    } else {
        null
    }

    val majorEdge = mapper.videoToView(
        ImagePoint(proposal.center.x + a * cosA, proposal.center.y + a * sinA),
    )
    val minorEdge = mapper.videoToView(
        ImagePoint(proposal.center.x - b * sinA, proposal.center.y + b * cosA),
    )
    val screenMajorRadius = hypot(majorEdge.x - center.x, majorEdge.y - center.y)
    val screenMinorRadius = hypot(minorEdge.x - center.x, minorEdge.y - center.y)
    val screenAngleDegrees = (atan2(majorEdge.y - center.y, majorEdge.x - center.x) * 180.0 / PI).toFloat()

    val latestMapper = rememberUpdatedState(mapper)
    val latestProposal = rememberUpdatedState(proposal)
    val latestCenter = rememberUpdatedState(center)
    val latestHandle = rememberUpdatedState(handle)
    val latestMinorHandle = rememberUpdatedState(minorHandle)
    val latestRadius = rememberUpdatedState(max(screenMajorRadius, screenMinorRadius))
    val latestChange = rememberUpdatedState(onGeometryChanged)
    val latestEllipseChange = rememberUpdatedState(onEllipseChanged)
    val latestRotatedChange = rememberUpdatedState(onEllipseRotatedChanged)
    val directions = listOf(
        Triple(stringResource(R.string.selector_cursor_left), -1.0, 0.0),
        Triple(stringResource(R.string.selector_cursor_right), 1.0, 0.0),
        Triple(stringResource(R.string.selector_cursor_up), 0.0, -1.0),
        Triple(stringResource(R.string.selector_cursor_down), 0.0, 1.0),
    )
    Box(
        modifier.semantics {
            contentDescription = description
            if (interactive) customActions = directions.map { (label, dx, dy) ->
                CustomAccessibilityAction(label) {
                    val current = latestProposal.value
                    latestChange.value(ImagePoint(current.center.x + dx, current.center.y + dy), current.diameterPx)
                    true
                }
            }
        }.pointerInput(interactive) {
            if (!interactive) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = true)
                val startPt = ImagePoint(down.position.x.toDouble(), down.position.y.toDouble())
                val picked = plateDragModeForEllipse(
                    start = startPt,
                    center = latestCenter.value,
                    handle = latestHandle.value,
                    minorHandle = latestMinorHandle.value,
                    hitRadiusPx = hitRadius.toDouble(),
                    outerRadiusPx = latestRadius.value,
                ) ?: return@awaitEachGesture

                // Snapshot starting geometry so dragging either axis smoothly crosses 1:1 without jump.
                val startProposal = latestProposal.value
                val startVideo = latestMapper.value.viewToVideo(startPt)
                val startCenter = startProposal.center
                val fixedPerpDiameter = startProposal.minorAxisPx
                val fixedMajorDiameter = startProposal.diameterPx
                val fixedStartAngle = startProposal.angleRadians
                val grabRadiusOffset = if (startVideo != null) {
                    (startProposal.diameterPx / 2.0) -
                        hypot(startVideo.x - startCenter.x, startVideo.y - startCenter.y)
                } else {
                    0.0
                }
                val grabAngleOffset = if (startVideo != null) {
                    val rawDownAngle = atan2(startVideo.y - startCenter.y, startVideo.x - startCenter.x)
                    var deltaA = startProposal.angleRadians - rawDownAngle
                    while (deltaA > PI) deltaA -= 2.0 * PI
                    while (deltaA < -PI) deltaA += 2.0 * PI
                    deltaA
                } else {
                    0.0
                }
                val grabMinorOffset = if (startVideo != null) {
                    val cPhi = cos(fixedStartAngle)
                    val sPhi = sin(fixedStartAngle)
                    val proj = abs(-(startVideo.x - startCenter.x) * sPhi + (startVideo.y - startCenter.y) * cPhi)
                    (startProposal.minorAxisPx / 2.0) - proj
                } else {
                    0.0
                }

                var dragged = false
                var previousPos = down.position
                while (true) {
                    val event = awaitPointerEvent()
                    // Yield immediately when a second finger initiates 2-finger pinch/pan zoom.
                    if (event.changes.any { it.isConsumed } || event.changes.count { it.pressed } > 1) {
                        activeDragMode = null
                        return@awaitEachGesture
                    }
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        activeDragMode = null
                        return@awaitEachGesture
                    }
                    if (!dragged) {
                        if ((change.position - down.position).getDistance() < viewConfiguration.touchSlop) {
                            continue
                        }
                        dragged = true
                        activeDragMode = picked
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    val delta = change.position - previousPos
                    previousPos = change.position
                    change.consume()
                    val activeMapper = latestMapper.value
                    val source = activeMapper.viewToVideo(
                        ImagePoint(change.position.x.toDouble(), change.position.y.toDouble()),
                    ) ?: continue
                    val previous = activeMapper.viewToVideo(
                        ImagePoint(
                            (change.position.x - delta.x).toDouble(),
                            (change.position.y - delta.y).toDouble(),
                        ),
                    ) ?: continue
                    val current = latestProposal.value
                    val rotatedCb = latestRotatedChange.value
                    val ellipseCb = latestEllipseChange.value
                    when (picked) {
                        PlateDragMode.HANDLE -> {
                            if (rotatedCb != null) {
                                val vx = source.x - current.center.x
                                val vy = source.y - current.center.y
                                val rawAngle = atan2(vy, vx) + grabAngleOffset
                                val snappedAngle = snapPlateAngleRadians(rawAngle)
                                val minAxisAllowed = max(8.0, fixedPerpDiameter * 0.45)
                                val maxAxisAllowed = fixedPerpDiameter / 0.45
                                val axis1 = (2.0 * (hypot(vx, vy) + grabRadiusOffset))
                                    .coerceIn(minAxisAllowed, maxAxisAllowed)
                                val (maj, minAx, normAngle) = normalizePlateEllipseAxes(
                                    axis1DiameterPx = axis1,
                                    axis2DiameterPx = fixedPerpDiameter,
                                    axis1AngleRadians = snappedAngle,
                                )
                                rotatedCb(current.center, maj, minAx, normAngle)
                            } else if (ellipseCb != null) {
                                val changeInRadius = hypot(source.x - current.center.x, source.y - current.center.y) -
                                    hypot(previous.x - current.center.x, previous.y - current.center.y)
                                val nextMajor = max(current.minorAxisPx, max(8.0, current.diameterPx + 2.0 * changeInRadius))
                                ellipseCb(current.center, nextMajor, current.minorAxisPx)
                            } else {
                                // Legacy circle-only caller: relative radius avoids jump on grab.
                                val changeInRadius = hypot(source.x - current.center.x, source.y - current.center.y) -
                                    hypot(previous.x - current.center.x, previous.y - current.center.y)
                                latestChange.value(current.center, max(8.0, current.diameterPx + 2.0 * changeInRadius))
                            }
                        }
                        PlateDragMode.MINOR_HANDLE -> {
                            val cPhi = cos(fixedStartAngle)
                            val sPhi = sin(fixedStartAngle)
                            val currProj = abs(-(source.x - current.center.x) * sPhi + (source.y - current.center.y) * cPhi)
                            val axis2 = (2.0 * (currProj + grabMinorOffset)).coerceAtLeast(8.0)
                            if (rotatedCb != null) {
                                val minAxisAllowed = max(8.0, fixedMajorDiameter * 0.45)
                                val maxAxisAllowed = fixedMajorDiameter / 0.45
                                val clampedAxis2 = axis2.coerceIn(minAxisAllowed, maxAxisAllowed)
                                val (maj, minAx, normAngle) = normalizePlateEllipseAxes(
                                    axis1DiameterPx = fixedMajorDiameter,
                                    axis2DiameterPx = clampedAxis2,
                                    axis1AngleRadians = fixedStartAngle,
                                )
                                rotatedCb(current.center, maj, minAx, normAngle)
                            } else if (ellipseCb != null) {
                                val nextMinor = axis2.coerceIn(max(8.0, fixedMajorDiameter * 0.45), fixedMajorDiameter)
                                ellipseCb(current.center, fixedMajorDiameter, nextMinor)
                            }
                        }
                        PlateDragMode.CENTER -> {
                            val movedCenter = ImagePoint(
                                current.center.x + source.x - previous.x,
                                current.center.y + source.y - previous.y,
                            )
                            if (rotatedCb != null) {
                                rotatedCb(movedCenter, current.diameterPx, current.minorAxisPx, current.angleRadians)
                            } else {
                                latestChange.value(movedCenter, current.diameterPx)
                            }
                        }
                    }
                }
                activeDragMode = null
            }
        },
    ) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val axisDash = remember(density) {
            with(density) { PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) }
        }
        val outerRingStroke = remember(density) { Stroke(with(density) { 4.dp.toPx() }) }
        val innerRingStroke = remember(density) { Stroke(with(density) { 2.dp.toPx() }) }
        val crosshairCasingStroke = remember(density) { Stroke(with(density) { 2.8.dp.toPx() }) }
        val crosshairLineStroke = remember(density) { Stroke(with(density) { 1.4.dp.toPx() }) }
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(center.x.toFloat(), center.y.toFloat())
            val h = Offset(handle.x.toFloat(), handle.y.toFloat())
            if (elliptical || supportsFullEllipse) {
                val majR = screenMajorRadius.toFloat()
                val minR = screenMinorRadius.toFloat()
                val topLeft = Offset(c.x - majR, c.y - minR)
                val ovalSize = Size(majR * 2f, minR * 2f)
                rotate(screenAngleDegrees, c) {
                    val draggingPrimary = activeDragMode == PlateDragMode.HANDLE
                    val draggingMinor = activeDragMode == PlateDragMode.MINOR_HANDLE
                    if (draggingPrimary || draggingMinor) {
                        drawLine(
                            color = Color.White.copy(alpha = if (draggingPrimary) 0.85f else 0.35f),
                            start = Offset(c.x - majR, c.y),
                            end = Offset(c.x + majR, c.y),
                            strokeWidth = if (draggingPrimary) 1.8.dp.toPx() else 1.dp.toPx(),
                            pathEffect = axisDash,
                        )
                        drawLine(
                            color = Color.White.copy(alpha = if (draggingMinor) 0.85f else 0.35f),
                            start = Offset(c.x, c.y - minR),
                            end = Offset(c.x, c.y + minR),
                            strokeWidth = if (draggingMinor) 1.8.dp.toPx() else 1.dp.toPx(),
                            pathEffect = axisDash,
                        )
                    } else if (supportsFullEllipse) {
                        // Subtle axis cues at rest so the user immediately sees what each handle controls.
                        drawLine(
                            color = Color.White.copy(alpha = 0.28f),
                            start = Offset(c.x, c.y),
                            end = Offset(c.x + majR, c.y),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = axisDash,
                        )
                        drawLine(
                            color = Color.White.copy(alpha = 0.28f),
                            start = Offset(c.x, c.y),
                            end = Offset(c.x, c.y - minR),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = axisDash,
                        )
                    }
                    drawOval(Color.Black.copy(alpha = 0.8f), topLeft, ovalSize, style = outerRingStroke)
                    drawOval(color, topLeft, ovalSize, style = innerRingStroke)
                }
            } else {
                drawCircle(Color.Black.copy(alpha = 0.8f), screenRadius.toFloat(), c, style = outerRingStroke)
                drawCircle(color, screenRadius.toFloat(), c, style = innerRingStroke)
            }
            // Primary handle (major axis + rotation): bold amber core
            val primaryScale = if (activeDragMode == PlateDragMode.HANDLE) 1.18f else 1.0f
            drawCircle(Color.Black.copy(alpha = 0.85f), 10.dp.toPx() * primaryScale, h)
            drawCircle(Color.White, 8.dp.toPx() * primaryScale, h)
            drawCircle(color, 5.2.dp.toPx() * primaryScale, h)
            // Secondary handle (perpendicular axis width): crisp white center with amber ring
            minorHandle?.let { mh ->
                val m = Offset(mh.x.toFloat(), mh.y.toFloat())
                val minorScale = if (activeDragMode == PlateDragMode.MINOR_HANDLE) 1.2f else 1.0f
                drawCircle(Color.Black.copy(alpha = 0.8f), 9.dp.toPx() * minorScale, m)
                drawCircle(color, 7.dp.toPx() * minorScale, m)
                drawCircle(Color.White, 4.dp.toPx() * minorScale, m)
            }
            // Precision hollow crosshair at the center so the actual barbell hub stays visible.
            val ringRadius = 4.dp.toPx()
            val tickInner = 6.dp.toPx()
            val tickOuter = 11.dp.toPx()
            val casing = 2.8.dp.toPx()
            val lineW = 1.4.dp.toPx()
            val black80 = Color.Black.copy(alpha = 0.8f)
            drawCircle(black80, ringRadius, c, style = crosshairCasingStroke)
            drawCircle(Color.White, ringRadius, c, style = crosshairLineStroke)
            // Left, right, top, bottom crosshair ticks (unrolled to avoid 4 Pair + List allocs/frame)
            drawLine(black80, Offset(c.x - tickOuter, c.y), Offset(c.x - tickInner, c.y), strokeWidth = casing, cap = StrokeCap.Round)
            drawLine(Color.White, Offset(c.x - tickOuter, c.y), Offset(c.x - tickInner, c.y), strokeWidth = lineW, cap = StrokeCap.Round)
            drawLine(black80, Offset(c.x + tickInner, c.y), Offset(c.x + tickOuter, c.y), strokeWidth = casing, cap = StrokeCap.Round)
            drawLine(Color.White, Offset(c.x + tickInner, c.y), Offset(c.x + tickOuter, c.y), strokeWidth = lineW, cap = StrokeCap.Round)
            drawLine(black80, Offset(c.x, c.y - tickOuter), Offset(c.x, c.y - tickInner), strokeWidth = casing, cap = StrokeCap.Round)
            drawLine(Color.White, Offset(c.x, c.y - tickOuter), Offset(c.x, c.y - tickInner), strokeWidth = lineW, cap = StrokeCap.Round)
            drawLine(black80, Offset(c.x, c.y + tickInner), Offset(c.x, c.y + tickOuter), strokeWidth = casing, cap = StrokeCap.Round)
            drawLine(Color.White, Offset(c.x, c.y + tickInner), Offset(c.x, c.y + tickOuter), strokeWidth = lineW, cap = StrokeCap.Round)
        }
    }
}

internal enum class PlateDragMode { CENTER, HANDLE, MINOR_HANDLE }

internal fun plateDragModeFor(
    start: ImagePoint,
    center: ImagePoint,
    handle: ImagePoint,
    hitRadiusPx: Double,
    circleRadiusPx: Double = 0.0,
): PlateDragMode? {
    if (!hitRadiusPx.isFinite() || hitRadiusPx < 0.0 || !circleRadiusPx.isFinite() || circleRadiusPx < 0.0) return null
    val handleDistance = hypot(start.x - handle.x, start.y - handle.y)
    val centerDistance = hypot(start.x - center.x, start.y - center.y)
    return when {
        handleDistance <= hitRadiusPx && handleDistance < centerDistance -> PlateDragMode.HANDLE
        centerDistance <= max(hitRadiusPx, circleRadiusPx) -> PlateDragMode.CENTER
        handleDistance <= hitRadiusPx -> PlateDragMode.HANDLE
        else -> null
    }
}

internal fun plateDragModeForEllipse(
    start: ImagePoint,
    center: ImagePoint,
    handle: ImagePoint,
    minorHandle: ImagePoint?,
    hitRadiusPx: Double,
    outerRadiusPx: Double = 0.0,
): PlateDragMode? {
    if (minorHandle != null && hitRadiusPx.isFinite() && hitRadiusPx >= 0.0) {
        val minorDist = hypot(start.x - minorHandle.x, start.y - minorHandle.y)
        val handleDist = hypot(start.x - handle.x, start.y - handle.y)
        val centerDist = hypot(start.x - center.x, start.y - center.y)
        if (minorDist <= hitRadiusPx && minorDist < handleDist && minorDist < centerDist) {
            return PlateDragMode.MINOR_HANDLE
        }
    }
    return plateDragModeFor(start, center, handle, hitRadiusPx, outerRadiusPx)
}

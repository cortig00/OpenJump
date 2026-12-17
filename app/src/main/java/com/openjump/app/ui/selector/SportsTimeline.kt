package com.openjump.app.ui.selector

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.openjump.app.R
import com.openjump.app.ui.Formatting
import com.openjump.app.ui.theme.OpenJumpTheme
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class TrimDragTarget { START, END, PLAYHEAD }

data class TimelineMarker(
    val ptsUs: Long,
    val label: String,
    val color: Color,
)

/** Timeline temporal con snap al índice PTS y una capa extensible de eventos. */
@Composable
fun SportsTimeline(
    mapper: PtsTimelineMapper,
    selectedIndex: Int,
    enabled: Boolean,
    markers: List<TimelineMarker>,
    onPreviewFrame: (Int?) -> Unit,
    onScrubStart: () -> Unit,
    onScrubToFrame: (Int) -> Unit,
    onScrubEnd: () -> Unit,
    modifier: Modifier = Modifier,
    selectedTimeLabel: String = "--",
    highlightedRangePtsUs: Pair<Long, Long>? = null,
    highlightedRangeColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
    onMarkerTap: ((Int) -> Unit)? = null,
    showDragTooltip: Boolean = false,
    darkSurface: Boolean = false,
) {
    var isDragging by remember(mapper) { mutableStateOf(false) }
    var dragFraction by remember(mapper) { mutableStateOf(0f) }
    var lastDragIndex by remember(mapper) { mutableStateOf<Int?>(null) }
    var containerWidthPx by remember { mutableIntStateOf(0) }
    var tooltipWidthPx by remember { mutableIntStateOf(0) }
    val markerDescriptions = remember(markers) { markers.joinToString { it.label } }
    val timelineDescription = stringResource(R.string.selector_timeline_description) +
        if (markerDescriptions.isNotBlank()) {
            stringResource(R.string.selector_timeline_events, markerDescriptions)
        } else {
            ""
        }
    val sliderDescription = stringResource(
        R.string.selector_timeline_slider_description,
        selectedIndex + 1,
        mapper.frameCount,
        selectedTimeLabel,
    )
    val density = LocalDensity.current
    val tickColor = if (darkSurface) {
        Color.White.copy(alpha = 0.28f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    }
    val haptics = LocalHapticFeedback.current
    val markerFrames = remember(markers, mapper) {
        markers.map { mapper.indexAtFraction(mapper.fractionAtPts(it.ptsUs)) }.toSet()
    }

    DisposableEffect(mapper) {
        onDispose {
            if (isDragging) onScrubEnd()
        }
    }

    val tapMarker by rememberUpdatedState(onMarkerTap)
    val markerActions = if (enabled && onMarkerTap != null) {
        markers.mapIndexed { i, marker ->
            CustomAccessibilityAction(stringResource(R.string.selector_event_change_description, marker.label)) {
                onMarkerTap(i)
                true
            }
        }
    } else emptyList()
    val markerInput = if (markerActions.isEmpty()) Modifier else {
        Modifier.pointerInput(markers, mapper) {
            // Observe before Slider, but only claim the up of a tap. Drags still belong to Slider.
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (down.position.y > 24.dp.toPx()) return@awaitEachGesture
                val inset = 10.dp.toPx()
                val width = size.width - 2 * inset
                val nearest = markers.indices.minByOrNull {
                    abs(inset + mapper.fractionAtPts(markers[it].ptsUs) * width - down.position.x)
                } ?: return@awaitEachGesture
                val x = inset + mapper.fractionAtPts(markers[nearest].ptsUs) * width
                if (abs(x - down.position.x) > 14.dp.toPx()) return@awaitEachGesture
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                    if (change.id != down.id || change.isConsumed ||
                        (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                    ) break
                    if (!change.pressed) {
                        change.consume()
                        tapMarker?.invoke(nearest)
                        break
                    }
                }
            }
        }
    }
    Box(modifier = modifier.onSizeChanged { containerWidthPx = it.width }.then(markerInput)) {
        // Isolated backdrop composable so scrubbing selectedIndex at 60Hz does not re-execute
        // the static ruler ticks, range bar, and event markers Canvas.
        SportsTimelineBackdrop(
            mapper = mapper,
            markers = markers,
            highlightedRangePtsUs = highlightedRangePtsUs,
            highlightedRangeColor = highlightedRangeColor,
            tickColor = tickColor,
            modifier = Modifier
                .matchParentSize()
                .padding(horizontal = 10.dp),
        )
        Slider(
            value = if (isDragging) dragFraction else mapper.fractionAtIndex(selectedIndex),
            onValueChange = { fraction ->
                if (!isDragging) {
                    isDragging = true
                    onScrubStart()
                }
                dragFraction = fraction
                val frame = mapper.indexAtFraction(fraction)
                onPreviewFrame(frame)
                if (frame != lastDragIndex) {
                    if (frame in markerFrames) {
                        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                    }
                    lastDragIndex = frame
                    onScrubToFrame(frame)
                }
            },
            onValueChangeFinished = {
                if (isDragging) onScrubEnd()
                isDragging = false
                lastDragIndex = null
                onPreviewFrame(null)
            },
            enabled = enabled,
            valueRange = 0f..1f,
            colors = if (darkSurface) {
                SliderDefaults.colors(
                    thumbColor = Color(0xFF71ECCC),
                    activeTrackColor = Color(0xFF71ECCC),
                    inactiveTrackColor = Color.White.copy(alpha = 0.24f),
                    disabledThumbColor = Color.White.copy(alpha = 0.35f),
                    disabledActiveTrackColor = Color.White.copy(alpha = 0.28f),
                    disabledInactiveTrackColor = Color.White.copy(alpha = 0.14f),
                )
            } else {
                SliderDefaults.colors()
            },
            modifier = Modifier
                .fillMaxWidth()
                // Keep Slider's native adjustable actions; only replace its
                // percentage-oriented announcement with the temporal context.
                .semantics {
                    contentDescription = timelineDescription
                    stateDescription = sliderDescription
                    if (markerActions.isNotEmpty()) customActions = markerActions
                },
        )
        if (showDragTooltip && isDragging && containerWidthPx > 0) {
            val insetPx = remember(density) { with(density) { 10.dp.toPx() } }
            val offsetY = remember(density) { with(density) { (-20).dp.roundToPx() } }
            val dragFrame = (lastDragIndex ?: selectedIndex) + 1
            Surface(
                color = if (darkSurface) Color(0xFF141916).copy(alpha = 0.94f) else MaterialTheme.colorScheme.inverseSurface,
                contentColor = if (darkSurface) Color.White else MaterialTheme.colorScheme.inverseOnSurface,
                border = if (darkSurface) BorderStroke(1.dp, Color(0xFF71ECCC).copy(alpha = 0.55f)) else null,
                shape = CircleShape,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .zIndex(3f)
                    .offset {
                        val trackWidth = (containerWidthPx - insetPx * 2f).coerceAtLeast(1f)
                        val anchorX = insetPx + dragFraction.coerceIn(0f, 1f) * trackWidth
                        val maxOffset = (containerWidthPx - tooltipWidthPx).coerceAtLeast(0)
                        val offsetX = (anchorX - tooltipWidthPx / 2f).roundToInt().coerceIn(0, maxOffset)
                        IntOffset(offsetX, offsetY)
                    }
                    .onSizeChanged { tooltipWidthPx = it.width },
            ) {
                Text(
                    text = "F$dragFrame · $selectedTimeLabel",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun SportsTimelineBackdrop(
    mapper: PtsTimelineMapper,
    markers: List<TimelineMarker>,
    highlightedRangePtsUs: Pair<Long, Long>?,
    highlightedRangeColor: Color,
    tickColor: Color,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val markerTopPx = remember(density) { with(density) { 6.dp.toPx() } }
    val markerBottomPx = remember(density) { with(density) { 24.dp.toPx() } }
    val rangeHalfHeightPx = remember(density) { with(density) { 5.dp.toPx() } }
    val rangeCornerPx = remember(density) { with(density) { 4.dp.toPx() } }
    val markerDotRadiusPx = remember(density) { with(density) { 3.5.dp.toPx() } }
    val markerStrokePx = remember(density) { with(density) { 2.dp.toPx() } }
    val tickStrokePx = remember(density) { with(density) { 1.dp.toPx() } }
    val majorHalfPx = remember(density) { with(density) { 4.dp.toPx() } }
    val minorHalfPx = remember(density) { with(density) { 2.dp.toPx() } }
    Canvas(modifier = modifier) {
        val tickCount = 20
        for (i in 0..tickCount) {
            val tx = size.width * (i.toFloat() / tickCount)
            val halfH = if (i % 5 == 0) majorHalfPx else minorHalfPx
            drawLine(
                color = tickColor,
                start = Offset(tx, center.y - halfH),
                end = Offset(tx, center.y + halfH),
                strokeWidth = tickStrokePx,
            )
        }
        highlightedRangePtsUs?.let { (startPts, endPts) ->
            val startX = mapper.fractionAtPts(startPts) * size.width
            val endX = mapper.fractionAtPts(endPts) * size.width
            val left = minOf(startX, endX)
            val width = (maxOf(startX, endX) - left).coerceAtLeast(4f)
            drawRoundRect(
                color = highlightedRangeColor,
                topLeft = Offset(left, center.y - rangeHalfHeightPx),
                size = Size(width, rangeHalfHeightPx * 2f),
                cornerRadius = CornerRadius(rangeCornerPx, rangeCornerPx),
            )
        }
        for (i in markers.indices) {
            val marker = markers[i]
            val x = mapper.fractionAtPts(marker.ptsUs) * size.width
            drawLine(
                color = marker.color,
                start = Offset(x, markerTopPx),
                end = Offset(x, markerBottomPx),
                strokeWidth = markerStrokePx,
            )
            drawCircle(
                color = marker.color,
                radius = markerDotRadiusPx,
                center = Offset(x, markerTopPx),
            )
        }
    }
}

/**
 * Video-editor style trim timeline for the Encoder pre-tracking workflow.
 *
 * Displays a ruler rail with dimmed excluded edges, a highlighted active window framed by
 * start/end brackets, draggable handle ears (Start optional, End draggable), and a high-contrast
 * playhead needle that smoothly seeks on tap or drag.
 */
@Composable
internal fun EncoderTrimTimeline(
    mapper: PtsTimelineMapper,
    selectedIndex: Int,
    startFrameIndex: Int,
    endFrameIndex: Int,
    enabled: Boolean,
    allowDragStart: Boolean,
    allowDragEnd: Boolean,
    onScrubStart: () -> Unit,
    onScrubToFrame: (Int) -> Unit,
    onScrubEnd: () -> Unit,
    modifier: Modifier = Modifier,
    onDragStartFrame: (Int) -> Unit = {},
    onDragEndFrame: (Int) -> Unit = {},
    selectedTimeLabel: String = "--",
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val surfaceColor = MaterialTheme.colorScheme.surface
    val warningColor = OpenJumpTheme.colors.warning

    val trackInsetPx = with(density) { 16.dp.toPx() }
    val railHeightPx = with(density) { 20.dp.toPx() }
    val railCornerPx = with(density) { 6.dp.toPx() }
    val handleWidthPx = with(density) { 12.dp.toPx() }
    val handleHeightPx = with(density) { 28.dp.toPx() }
    val activeHandleHeightPx = with(density) { 32.dp.toPx() }
    val handleCornerPx = with(density) { 5.dp.toPx() }
    val handleHitSlopPx = with(density) { 24.dp.toPx() }
    val bracketStrokePx = with(density) { 2.dp.toPx() }
    val anchoredBarWidthPx = with(density) { 4.dp.toPx() }
    val needleHeightPx = with(density) { 34.dp.toPx() }
    val needleWidthPx = with(density) { 2.5.dp.toPx() }
    val needleCapRadiusPx = with(density) { 5.dp.toPx() }
    val gripStrokePx = with(density) { 1.5.dp.toPx() }
    val tickHeightPx = with(density) { 8.dp.toPx() }

    var activeDrag by remember { mutableStateOf<TrimDragTarget?>(null) }
    var activeDragFrame by remember { mutableIntStateOf(selectedIndex) }
    var containerWidthPx by remember { mutableIntStateOf(0) }
    var tooltipWidthPx by remember { mutableIntStateOf(0) }

    val latestMapper by rememberUpdatedState(mapper)
    val latestStart by rememberUpdatedState(startFrameIndex)
    val latestEnd by rememberUpdatedState(endFrameIndex)
    val latestAllowDragStart by rememberUpdatedState(allowDragStart)
    val latestAllowDragEnd by rememberUpdatedState(allowDragEnd)
    val latestOnScrubStart by rememberUpdatedState(onScrubStart)
    val latestOnScrubToFrame by rememberUpdatedState(onScrubToFrame)
    val latestOnScrubEnd by rememberUpdatedState(onScrubEnd)
    val latestOnDragStart by rememberUpdatedState(onDragStartFrame)
    val latestOnDragEnd by rememberUpdatedState(onDragEndFrame)

    val timelineDescription = stringResource(R.string.selector_timeline_description)
    val sliderDescription = stringResource(
        R.string.selector_timeline_slider_description,
        selectedIndex + 1,
        mapper.frameCount,
        selectedTimeLabel,
    )

    DisposableEffect(mapper) {
        onDispose {
            if (activeDrag != null) {
                activeDrag = null
                latestOnScrubEnd()
            }
        }
    }

    val safeLast = (mapper.frameCount - 1).coerceAtLeast(0)
    val safeStart = startFrameIndex.coerceIn(0, safeLast)
    val safeEnd = endFrameIndex.coerceIn(safeStart, safeLast)
    val playheadOutside = selectedIndex < safeStart || selectedIndex > safeEnd

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(46.dp)
            .onSizeChanged { containerWidthPx = it.width },
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("encoder-trim-timeline")
                .semantics {
                    contentDescription = timelineDescription
                    stateDescription = sliderDescription
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val trackWidth = (size.width - trackInsetPx * 2f).coerceAtLeast(1f)
                        val m = latestMapper
                        val curLast = (m.frameCount - 1).coerceAtLeast(0)
                        val curStart = latestStart.coerceIn(0, curLast)
                        val curEnd = latestEnd.coerceIn(curStart, curLast)
                        val startX = trackInsetPx + m.fractionAtIndex(curStart) * trackWidth
                        val endX = trackInsetPx + m.fractionAtIndex(curEnd) * trackWidth
                        val startEarX = startX - handleWidthPx * 0.45f
                        val endEarX = endX + handleWidthPx * 0.45f

                        val distStart = if (latestAllowDragStart) abs(down.position.x - startEarX) else Float.MAX_VALUE
                        val distEnd = if (latestAllowDragEnd) abs(down.position.x - endEarX) else Float.MAX_VALUE
                        val target = when {
                            distStart <= handleHitSlopPx && distStart <= distEnd -> TrimDragTarget.START
                            distEnd <= handleHitSlopPx -> TrimDragTarget.END
                            else -> TrimDragTarget.PLAYHEAD
                        }

                        fun frameAtX(xPx: Float): Int {
                            val frac = ((xPx - trackInsetPx) / trackWidth).coerceIn(0f, 1f)
                            return latestMapper.indexAtFraction(frac)
                        }

                        activeDrag = target
                        activeDragFrame = when (target) {
                            TrimDragTarget.START -> curStart
                            TrimDragTarget.END -> curEnd
                            TrimDragTarget.PLAYHEAD -> frameAtX(down.position.x)
                        }
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        latestOnScrubStart()
                        var lastEmitted: Int? = null

                        fun emitAt(xPx: Float) {
                            val raw = frameAtX(xPx)
                            val mNow = latestMapper
                            val lastNow = (mNow.frameCount - 1).coerceAtLeast(0)
                            when (target) {
                                TrimDragTarget.START -> {
                                    val maxStart = (latestEnd - 1).coerceAtLeast(0)
                                    val clamped = raw.coerceIn(0, maxStart)
                                    activeDragFrame = clamped
                                    if (clamped != lastEmitted) {
                                        lastEmitted = clamped
                                        latestOnDragStart(clamped)
                                    }
                                }
                                TrimDragTarget.END -> {
                                    val minEnd = (latestStart + 1).coerceAtMost(lastNow)
                                    val clamped = raw.coerceIn(minEnd, lastNow)
                                    activeDragFrame = clamped
                                    if (clamped != lastEmitted) {
                                        lastEmitted = clamped
                                        latestOnDragEnd(clamped)
                                    }
                                }
                                TrimDragTarget.PLAYHEAD -> {
                                    val clamped = raw.coerceIn(0, lastNow)
                                    activeDragFrame = clamped
                                    if (clamped != lastEmitted) {
                                        lastEmitted = clamped
                                        latestOnScrubToFrame(clamped)
                                    }
                                }
                            }
                        }

                        if (target == TrimDragTarget.PLAYHEAD) {
                            emitAt(down.position.x)
                        }
                        down.consume()
                        try {
                            drag(down.id) { change ->
                                emitAt(change.position.x)
                                change.consume()
                            }
                        } finally {
                            activeDrag = null
                            latestOnScrubEnd()
                        }
                    }
                },
        ) {
        val trackLeft = trackInsetPx
        val trackWidth = (size.width - trackInsetPx * 2f).coerceAtLeast(1f)
        val railTop = center.y - railHeightPx / 2f
        val railBottom = center.y + railHeightPx / 2f

        val startX = trackLeft + mapper.fractionAtIndex(safeStart) * trackWidth
        val endX = trackLeft + mapper.fractionAtIndex(safeEnd) * trackWidth
        val playheadX = trackLeft + mapper.fractionAtIndex(selectedIndex.coerceIn(0, safeLast)) * trackWidth
        val alphaScale = if (enabled) 1f else 0.45f

        // 1. Base filmstrip rail
        drawRoundRect(
            color = onSurfaceColor.copy(alpha = 0.12f * alphaScale),
            topLeft = Offset(trackLeft, railTop),
            size = Size(trackWidth, railHeightPx),
            cornerRadius = CornerRadius(railCornerPx, railCornerPx),
        )

        // Subtle ruler ticks across the rail
        val tickCount = 10
        for (i in 1 until tickCount) {
            val tx = trackLeft + trackWidth * (i.toFloat() / tickCount)
            drawLine(
                color = onSurfaceColor.copy(alpha = 0.14f * alphaScale),
                start = Offset(tx, center.y - tickHeightPx / 2f),
                end = Offset(tx, center.y + tickHeightPx / 2f),
                strokeWidth = 1.5f,
                cap = StrokeCap.Round,
            )
        }

        // 2. Dimmed regions outside the active trim range
        if (startX > trackLeft + 1f) {
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.28f * alphaScale),
                topLeft = Offset(trackLeft, railTop),
                size = Size((startX - trackLeft).coerceAtLeast(0f), railHeightPx),
                cornerRadius = CornerRadius(railCornerPx, railCornerPx),
            )
        }
        val trackRight = trackLeft + trackWidth
        if (endX < trackRight - 1f) {
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.28f * alphaScale),
                topLeft = Offset(endX, railTop),
                size = Size((trackRight - endX).coerceAtLeast(0f), railHeightPx),
                cornerRadius = CornerRadius(railCornerPx, railCornerPx),
            )
        }

        // 3. Highlighted active trim window + top/bottom bracket rails
        val activeWidth = (endX - startX).coerceAtLeast(2f)
        val bracketHighlightAlpha = if (activeDrag == TrimDragTarget.START || activeDrag == TrimDragTarget.END) {
            0.30f
        } else {
            0.20f
        }
        drawRect(
            color = primaryColor.copy(alpha = bracketHighlightAlpha * alphaScale),
            topLeft = Offset(startX, railTop),
            size = Size(activeWidth, railHeightPx),
        )
        drawLine(
            color = primaryColor.copy(alpha = alphaScale),
            start = Offset(startX, railTop + bracketStrokePx / 2f),
            end = Offset(endX, railTop + bracketStrokePx / 2f),
            strokeWidth = bracketStrokePx,
        )
        drawLine(
            color = primaryColor.copy(alpha = alphaScale),
            start = Offset(startX, railBottom - bracketStrokePx / 2f),
            end = Offset(endX, railBottom - bracketStrokePx / 2f),
            strokeWidth = bracketStrokePx,
        )

        // 4. Left bracket (draggable ear pre-calibration, sleek anchor bar in READY)
        if (allowDragStart) {
            val h = if (activeDrag == TrimDragTarget.START) activeHandleHeightPx else handleHeightPx
            val earLeft = (startX - handleWidthPx * 0.9f).coerceAtLeast(2f)
            if (activeDrag == TrimDragTarget.START) {
                drawRoundRect(
                    color = primaryColor.copy(alpha = 0.26f),
                    topLeft = Offset(earLeft - 3f, center.y - h / 2f - 3f),
                    size = Size(handleWidthPx + 6f, h + 6f),
                    cornerRadius = CornerRadius(handleCornerPx + 2f, handleCornerPx + 2f),
                )
            }
            drawRoundRect(
                color = primaryColor.copy(alpha = alphaScale),
                topLeft = Offset(earLeft, center.y - h / 2f),
                size = Size(handleWidthPx, h),
                cornerRadius = CornerRadius(handleCornerPx, handleCornerPx),
            )
            val gripX = earLeft + handleWidthPx / 2f
            drawLine(
                color = onPrimaryColor.copy(alpha = 0.9f * alphaScale),
                start = Offset(gripX, center.y - h * 0.22f),
                end = Offset(gripX, center.y + h * 0.22f),
                strokeWidth = gripStrokePx,
                cap = StrokeCap.Round,
            )
        } else {
            drawRoundRect(
                color = primaryColor.copy(alpha = alphaScale),
                topLeft = Offset(startX - anchoredBarWidthPx / 2f, railTop - 3f),
                size = Size(anchoredBarWidthPx, railHeightPx + 6f),
                cornerRadius = CornerRadius(anchoredBarWidthPx / 2f, anchoredBarWidthPx / 2f),
            )
        }

        // 5. Right bracket (draggable ear in both pre-calibration and READY)
        if (allowDragEnd) {
            val h = if (activeDrag == TrimDragTarget.END) activeHandleHeightPx else handleHeightPx
            val earLeft = (endX - handleWidthPx * 0.1f).coerceAtMost(size.width - handleWidthPx - 2f)
            if (activeDrag == TrimDragTarget.END) {
                drawRoundRect(
                    color = primaryColor.copy(alpha = 0.26f),
                    topLeft = Offset(earLeft - 3f, center.y - h / 2f - 3f),
                    size = Size(handleWidthPx + 6f, h + 6f),
                    cornerRadius = CornerRadius(handleCornerPx + 2f, handleCornerPx + 2f),
                )
            }
            drawRoundRect(
                color = primaryColor.copy(alpha = alphaScale),
                topLeft = Offset(earLeft, center.y - h / 2f),
                size = Size(handleWidthPx, h),
                cornerRadius = CornerRadius(handleCornerPx, handleCornerPx),
            )
            val gripX = earLeft + handleWidthPx / 2f
            drawLine(
                color = onPrimaryColor.copy(alpha = 0.9f * alphaScale),
                start = Offset(gripX, center.y - h * 0.22f),
                end = Offset(gripX, center.y + h * 0.22f),
                strokeWidth = gripStrokePx,
                cap = StrokeCap.Round,
            )
        } else {
            drawRoundRect(
                color = primaryColor.copy(alpha = alphaScale),
                topLeft = Offset(endX - anchoredBarWidthPx / 2f, railTop - 3f),
                size = Size(anchoredBarWidthPx, railHeightPx + 6f),
                cornerRadius = CornerRadius(anchoredBarWidthPx / 2f, anchoredBarWidthPx / 2f),
            )
        }

        // 6. High-contrast playhead needle + top cap (amber when outside active trim window)
        val needleColor = if (playheadOutside) warningColor else onSurfaceColor
        val needleTop = center.y - needleHeightPx / 2f
        val needleBottom = center.y + needleHeightPx / 2f
        drawLine(
            color = surfaceColor.copy(alpha = 0.85f * alphaScale),
            start = Offset(playheadX, needleTop),
            end = Offset(playheadX, needleBottom),
            strokeWidth = needleWidthPx + 3f,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = needleColor.copy(alpha = alphaScale),
            start = Offset(playheadX, needleTop),
            end = Offset(playheadX, needleBottom),
            strokeWidth = needleWidthPx,
            cap = StrokeCap.Round,
        )
        drawCircle(
            color = surfaceColor.copy(alpha = 0.9f * alphaScale),
            radius = needleCapRadiusPx + 1.5f,
            center = Offset(playheadX, needleTop + needleCapRadiusPx * 0.4f),
        )
        drawCircle(
            color = needleColor.copy(alpha = alphaScale),
            radius = needleCapRadiusPx,
            center = Offset(playheadX, needleTop + needleCapRadiusPx * 0.4f),
        )
        }
        val draggingTarget = activeDrag
        if (draggingTarget != null && containerWidthPx > 0) {
            val offsetY = remember(density) { with(density) { (-26).dp.roundToPx() } }
            Surface(
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                shape = CircleShape,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .zIndex(3f)
                    .offset {
                        val trackWidth = (containerWidthPx - trackInsetPx * 2f).coerceAtLeast(1f)
                        val anchorX = trackInsetPx + mapper.fractionAtIndex(activeDragFrame) * trackWidth
                        val maxOffset = (containerWidthPx - tooltipWidthPx).coerceAtLeast(0)
                        val offsetX = (anchorX - tooltipWidthPx / 2f).roundToInt().coerceIn(0, maxOffset)
                        IntOffset(offsetX, offsetY)
                    }
                    .onSizeChanged { tooltipWidthPx = it.width },
            ) {
                Text(
                    text = Formatting.usToClock(mapper.ptsAtIndex(activeDragFrame)),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
    }
}

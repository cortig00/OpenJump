package com.openjump.app.ui.encoder

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openjump.app.R
import com.openjump.app.encoder.EncoderAnalysis
import com.openjump.app.encoder.EncoderRepetition
import com.openjump.app.encoder.EncoderSeriesKind
import com.openjump.app.encoder.EncoderTimeSeriesBuilder
import com.openjump.app.encoder.EncoderTimeSeriesResult
import com.openjump.app.encoder.PhaseKind
import com.openjump.app.encoder.RepetitionQuality
import com.openjump.app.encoder.TimeSeriesUnavailableReason
import com.openjump.app.encoder.nearestTimePoint
import com.openjump.app.encoder.resolveChartCursors
import com.openjump.app.encoder.timeScaleLabels
import com.openjump.app.ui.Formatting
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.video.EncoderPlaybackCoordinator
import kotlin.math.max
import kotlin.math.min

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EncoderTimeCharts(
    analysis: EncoderAnalysis,
    repetition: EncoderRepetition?,
    coordinator: EncoderPlaybackCoordinator? = null,
    modifier: Modifier = Modifier,
    selectedKind: EncoderSeriesKind? = null,
    onSelectedKindChange: ((EncoderSeriesKind) -> Unit)? = null,
    onPointSelected: ((Long) -> Unit)? = null,
) {
    if (repetition == null) return
    var localKind by rememberSaveable { mutableStateOf(EncoderSeriesKind.POSITION) }
    val kind = selectedKind ?: localKind
    fun selectKind(next: EncoderSeriesKind) {
        if (onSelectedKindChange != null) onSelectedKindChange(next) else localKind = next
    }
    val result = remember(analysis, repetition, kind) {
        EncoderTimeSeriesBuilder.build(analysis, repetition, kind)
    }
    val velocityAvailable = remember(analysis, repetition) {
        EncoderTimeSeriesBuilder.build(analysis, repetition, EncoderSeriesKind.VELOCITY) is EncoderTimeSeriesResult.Available
    }
    val title = stringResource(
        if (kind == EncoderSeriesKind.POSITION) R.string.encoder_chart_position
        else R.string.encoder_chart_velocity,
    )
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth(),
            ) {
                SegmentedButton(
                    selected = kind == EncoderSeriesKind.POSITION,
                    onClick = { selectKind(EncoderSeriesKind.POSITION) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    label = { Text(stringResource(R.string.encoder_chart_position), maxLines = 1) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("encoder-chart-position"),
                )
                SegmentedButton(
                    selected = kind == EncoderSeriesKind.VELOCITY,
                    onClick = { selectKind(EncoderSeriesKind.VELOCITY) },
                    enabled = velocityAvailable,
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    label = { Text(stringResource(R.string.encoder_chart_velocity), maxLines = 1) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("encoder-chart-velocity"),
                )
            }
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            when (result) {
                is EncoderTimeSeriesResult.Unavailable -> {
                    val unavailableRes = when (result.reason) {
                        TimeSeriesUnavailableReason.UNKNOWN_TIMEBASE -> R.string.encoder_chart_unknown_timebase
                        TimeSeriesUnavailableReason.PHYSICAL_TIME_UNAVAILABLE -> R.string.encoder_chart_physical_time_unavailable
                        TimeSeriesUnavailableReason.MALFORMED_DATA,
                        TimeSeriesUnavailableReason.NO_POINTS -> R.string.encoder_chart_unavailable
                    }
                    val unavailable = stringResource(unavailableRes)
                    Text(
                        unavailable,
                        modifier = Modifier.semantics { contentDescription = unavailable },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                is EncoderTimeSeriesResult.Available -> TimeSeriesCanvas(result.series, coordinator, onPointSelected)
            }
        }
    }
}

@Composable
private fun TimeSeriesCanvas(
    series: com.openjump.app.encoder.RepetitionTimeSeries,
    coordinator: EncoderPlaybackCoordinator?,
    onPointSelected: ((Long) -> Unit)?,
) {
    val points = series.points
    val coordinatorState = coordinator?.stateFlow?.collectAsStateWithLifecycle()?.value
    var localSourcePtsUs by remember(series) { mutableStateOf<Long?>(null) }
    val confirmedSourcePtsUs = coordinatorState?.renderedSourcePtsUs
    LaunchedEffect(confirmedSourcePtsUs) {
        if (confirmedSourcePtsUs != null && localSourcePtsUs == confirmedSourcePtsUs) localSourcePtsUs = null
    }
    val cursors = resolveChartCursors(points, localSourcePtsUs, confirmedSourcePtsUs)
    val activePoint = cursors.previewPoint ?: cursors.confirmedCursorPoint
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val valueUnit = if (series.kind == EncoderSeriesKind.POSITION) MeasurementQuantity.DISPLACEMENT_M else MeasurementQuantity.SPEED_MPS
    val lineColor = MaterialTheme.colorScheme.primary
    val invalidColor = MaterialTheme.colorScheme.error
    val uncertainColor = OpenJumpTheme.colors.warning
    val eccentricColor = OpenJumpTheme.colors.warning
    val concentricColor = OpenJumpTheme.colors.positive
    val cursorColor = MaterialTheme.colorScheme.onSurface
    val axisLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val zeroLineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
    val gridLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val axisLabelStyle = MaterialTheme.typography.labelSmall
    val textMeasurer = rememberTextMeasurer()
    val quality = stringResource(
        when (series.quality) {
            RepetitionQuality.VALID -> R.string.encoder_quality_valid
            RepetitionQuality.UNCERTAIN -> R.string.encoder_quality_uncertain
            RepetitionQuality.INVALID -> R.string.encoder_quality_invalid
        },
    )
    val phaseSummary = buildString {
        series.phaseBands.forEachIndexed { index, band ->
            if (index > 0) append(" · ")
            append(
                stringResource(
                    if (band.phase == PhaseKind.ECCENTRIC) R.string.encoder_metric_eccentric_time
                    else R.string.encoder_metric_concentric_time,
                ),
            )
            append(" ")
            append(band.pattern)
        }
    }
    val scale = timeScaleLabels(points)
    val startLabel = Formatting.usToClockMs(scale.startUs)
    val endLabel = Formatting.usToClockMs(scale.endUs)
    val minLabel = points.minOfOrNull { it.value }?.let {
        MeasurementFormatting.format(it, valueUnit, unitSystem, locale)
    } ?: "—"
    val maxLabel = points.maxOfOrNull { it.value }?.let {
        MeasurementFormatting.format(it, valueUnit, unitSystem, locale)
    } ?: "—"
    val summary = stringResource(
        R.string.encoder_chart_time_summary,
        startLabel,
        endLabel,
        minLabel,
        maxLabel,
        series.gaps.size,
        phaseSummary,
        quality,
    )
    val cursorStatus = when {
        cursors.previewPoint != null -> stringResource(R.string.encoder_chart_cursor_pending)
        cursors.confirmedCursorPoint != null -> stringResource(R.string.encoder_chart_cursor_confirmed)
        else -> null
    }
    val description = cursorStatus?.let { "$summary · $it" } ?: summary

    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        // Live cursor readout pill so touching/dragging the curve shows exact time, value & phase
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("encoder-time-series-readout"),
            shape = ShapeTokens.medium,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            if (activePoint != null) {
                val activeBand = series.phaseBands.firstOrNull {
                    activePoint.elapsedPhysical in it.startElapsedPhysical..it.endElapsedPhysical
                }
                val phaseLabel = activeBand?.let { band ->
                    stringResource(
                        if (band.phase == PhaseKind.ECCENTRIC) R.string.encoder_tempo_eccentric_short
                        else R.string.encoder_tempo_concentric_short,
                    )
                }
                val valueStr = MeasurementFormatting.format(activePoint.value, valueUnit, unitSystem, locale)
                val timeStr = Formatting.usToClockMs(activePoint.elapsedPhysical)
                val readout = listOfNotNull(timeStr, valueStr, phaseLabel).joinToString(" · ")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.md, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    if (activeBand != null) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(
                                    color = if (activeBand.phase == PhaseKind.CONCENTRIC) concentricColor else eccentricColor,
                                    shape = CircleShape,
                                ),
                        )
                    }
                    Text(
                        text = readout,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.encoder_chart_scrub_hint),
                    modifier = Modifier.padding(horizontal = Spacing.md, vertical = 6.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        val isVelocity = series.kind == EncoderSeriesKind.VELOCITY
        val chartBounds = remember(points, isVelocity) {
            if (points.isEmpty()) {
                null
            } else {
                var rMin = Double.POSITIVE_INFINITY
                var rMax = Double.NEGATIVE_INFINITY
                var mTime = 1L
                for (pt in points) {
                    if (pt.value < rMin) rMin = pt.value
                    if (pt.value > rMax) rMax = pt.value
                    if (pt.elapsedPhysical > mTime) mTime = pt.elapsedPhysical
                }
                val minV = if (isVelocity) min(rMin, 0.0) else rMin
                val maxV = if (isVelocity) max(rMax, 0.0) else rMax
                val rangeV = max(0.000001, maxV - minV)
                Triple(minV, maxV, rangeV) to mTime
            }
        }
        val cachedMaxTime = chartBounds?.second ?: 1L
        val topAxisText = remember(chartBounds, valueUnit, unitSystem, locale) {
            chartBounds?.let { MeasurementFormatting.format(it.first.second, valueUnit, unitSystem, locale) }
        }
        val bottomAxisText = remember(chartBounds, valueUnit, unitSystem, locale) {
            chartBounds?.let { MeasurementFormatting.format(it.first.first, valueUnit, unitSystem, locale) }
        }
        val topMeasured = remember(topAxisText, axisLabelStyle, textMeasurer) {
            topAxisText?.let { textMeasurer.measure(it, style = axisLabelStyle) }
        }
        val bottomMeasured = remember(bottomAxisText, axisLabelStyle, textMeasurer) {
            bottomAxisText?.let { textMeasurer.measure(it, style = axisLabelStyle) }
        }
        val zeroMeasured = remember(isVelocity, axisLabelStyle, textMeasurer) {
            if (isVelocity) textMeasurer.measure("0", style = axisLabelStyle) else null
        }
        val segmentPath = remember { Path() }
        val curveStroke = remember { Stroke(width = 4f, cap = StrokeCap.Round) }
        val dashedLineEffect = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 6f)) }
        val eccentricBandDash = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 6f)) }
        val concentricBandDash = remember { PathEffect.dashPathEffect(floatArrayOf(4f, 6f)) }

        Canvas(
            Modifier
                .fillMaxWidth()
                .height(196.dp)
                .testTag("encoder-time-series-canvas")
                .semantics { contentDescription = description }
                .pointerInput(series, cachedMaxTime) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var horizontalDrag = false
                        var moved = false
                        var current = down.position
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull() ?: break
                            current = change.position
                            if (change.changedToUp()) {
                                if (horizontalDrag || !moved) {
                                    val elapsed = (current.x / size.width * cachedMaxTime.toFloat()).toLong().coerceIn(0L, cachedMaxTime)
                                    nearestTimePoint(points, elapsed)?.let {
                                        localSourcePtsUs = it.sourcePts
                                        if (horizontalDrag || !moved) onPointSelected?.invoke(it.sourcePts)
                                    }
                                }
                                break
                            }
                            val dx = change.position.x - down.position.x
                            val dy = change.position.y - down.position.y
                            if (!moved && kotlin.math.hypot(dx.toDouble(), dy.toDouble()) > viewConfiguration.touchSlop) {
                                moved = true
                                horizontalDrag = kotlin.math.abs(dx) > kotlin.math.abs(dy)
                                if (!horizontalDrag) break
                            }
                            if (horizontalDrag) {
                                change.consume()
                                val elapsed = (change.position.x / size.width * cachedMaxTime.toFloat()).toLong().coerceIn(0L, cachedMaxTime)
                                nearestTimePoint(points, elapsed)?.let { localSourcePtsUs = it.sourcePts }
                            }
                        }
                    }
                },
        ) {
            val bounds = chartBounds ?: return@Canvas
            val (minValue, _, rangeValue) = bounds.first
            val maxTime = bounds.second
            val topPad = 14f
            val bottomPad = 14f
            val plotHeight = (size.height - topPad - bottomPad).coerceAtLeast(12f)
            val scaleX = size.width / maxTime.toFloat()
            val scaleY = plotHeight / rangeValue.toFloat()
            fun yFor(value: Double): Float =
                topPad + plotHeight - ((value - minValue) * scaleY).toFloat()

            series.phaseBands.forEach { band ->
                val x = band.startElapsedPhysical * scaleX
                val width = ((band.endElapsedPhysical - band.startElapsedPhysical) * scaleX).coerceAtLeast(1f)
                val tint = if (band.phase == PhaseKind.CONCENTRIC) {
                    concentricColor.copy(alpha = 0.10f)
                } else {
                    eccentricColor.copy(alpha = 0.07f)
                }
                drawRect(
                    color = tint,
                    topLeft = Offset(x, topPad),
                    size = Size(width, plotHeight),
                )
            }

            drawLine(gridLineColor, Offset(0f, topPad), Offset(size.width, topPad), strokeWidth = 1f)
            drawLine(gridLineColor, Offset(0f, topPad + plotHeight), Offset(size.width, topPad + plotHeight), strokeWidth = 1f)
            val zeroY = if (isVelocity) yFor(0.0) else null
            if (zeroY != null) {
                drawLine(
                    color = zeroLineColor,
                    start = Offset(0f, zeroY),
                    end = Offset(size.width, zeroY),
                    strokeWidth = 1.6f,
                    pathEffect = dashedLineEffect,
                )
            }

            val curveColor = when (series.quality) {
                RepetitionQuality.VALID -> lineColor
                RepetitionQuality.UNCERTAIN -> uncertainColor
                RepetitionQuality.INVALID -> invalidColor
            }
            series.segments.forEach { segment ->
                segmentPath.reset()
                segment.points.forEachIndexed { index, point ->
                    val x = point.elapsedPhysical * scaleX
                    val y = yFor(point.value)
                    if (index == 0) segmentPath.moveTo(x, y) else segmentPath.lineTo(x, y)
                }
                drawPath(
                    segmentPath,
                    color = curveColor,
                    style = curveStroke,
                )
            }
            cursors.confirmedCursorPoint?.let { cursor ->
                val cursorX = cursor.elapsedPhysical * scaleX
                val cursorY = yFor(cursor.value)
                drawLine(
                    color = cursorColor,
                    start = Offset(cursorX, 0f),
                    end = Offset(cursorX, size.height),
                    strokeWidth = 2f,
                )
                drawCircle(color = cursorColor, radius = 5.dp.toPx(), center = Offset(cursorX, cursorY))
            }
            cursors.previewPoint?.let { preview ->
                val cursorX = preview.elapsedPhysical * scaleX
                val cursorY = yFor(preview.value)
                drawLine(
                    color = lineColor,
                    start = Offset(cursorX, 0f),
                    end = Offset(cursorX, size.height),
                    strokeWidth = 2.5f,
                    pathEffect = dashedLineEffect,
                )
                drawCircle(color = lineColor, radius = 5.5.dp.toPx(), center = Offset(cursorX, cursorY))
            }
            series.phaseBands.forEach { band ->
                val x = band.startElapsedPhysical * scaleX
                val width = (band.endElapsedPhysical - band.startElapsedPhysical) * scaleX
                drawLine(
                    color = if (band.phase == PhaseKind.ECCENTRIC) eccentricColor else concentricColor,
                    start = Offset(x, 2f),
                    end = Offset(x + width, 2f),
                    strokeWidth = 5f,
                    pathEffect = if (band.phase == PhaseKind.ECCENTRIC) eccentricBandDash else concentricBandDash,
                )
            }

            val labelPadX = 4.dp.toPx()
            val topLayout = topMeasured ?: return@Canvas
            val bottomLayout = bottomMeasured ?: return@Canvas
            drawText(
                textLayoutResult = topLayout,
                color = axisLabelColor,
                topLeft = Offset(labelPadX, topPad + 2f),
            )
            drawText(
                textLayoutResult = bottomLayout,
                color = axisLabelColor,
                topLeft = Offset(labelPadX, (topPad + plotHeight - bottomLayout.size.height - 2f).coerceAtLeast(topPad)),
            )
            if (zeroY != null && zeroMeasured != null) {
                val minZeroTop = topPad + topLayout.size.height + 2f
                val maxZeroTop = topPad + plotHeight - bottomLayout.size.height - zeroMeasured.size.height - 2f
                val clearOfTop = zeroY - topPad > topLayout.size.height + 6f
                val clearOfBottom = (topPad + plotHeight) - zeroY > bottomLayout.size.height + 6f
                if (clearOfTop && clearOfBottom && maxZeroTop >= minZeroTop) {
                    val zeroLabelTop = (zeroY - zeroMeasured.size.height - 2f).coerceIn(minZeroTop, maxZeroTop)
                    drawText(
                        textLayoutResult = zeroMeasured,
                        color = axisLabelColor,
                        topLeft = Offset(labelPadX, zeroLabelTop),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.encoder_chart_time_scale, startLabel, endLabel),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                quality,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (series.phaseBands.any { it.phase == PhaseKind.ECCENTRIC }) {
                TimePhaseLegendDot(
                    color = eccentricColor,
                    label = stringResource(R.string.encoder_tempo_eccentric_short),
                )
            }
            if (series.phaseBands.any { it.phase == PhaseKind.CONCENTRIC }) {
                TimePhaseLegendDot(
                    color = concentricColor,
                    label = stringResource(R.string.encoder_tempo_concentric_short),
                )
            }
        }
    }
}

@Composable
private fun TimePhaseLegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color = color, shape = CircleShape),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

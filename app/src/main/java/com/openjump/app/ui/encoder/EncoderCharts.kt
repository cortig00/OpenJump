package com.openjump.app.ui.encoder

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.encoder.EncoderAnalysis
import com.openjump.app.encoder.EncoderMetricKey
import com.openjump.app.encoder.EncoderRepetition
import com.openjump.app.encoder.MetricValidity
import com.openjump.app.encoder.RepetitionQuality
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.ui.titleResource
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EncoderMcvChart(
    analysis: EncoderAnalysis,
    modifier: Modifier = Modifier,
    onInspectRepetition: ((Int) -> Unit)? = null,
    onInspectVideo: ((Int) -> Unit)? = null,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val insights = remember(analysis) { EncoderSummaryInsights.summarize(analysis) }
    val metrics = analysis.repetitions.map { it.metric(EncoderMetricKey.MCV) }
    val values = metrics.map { metric ->
        metric?.takeIf { it.validity != MetricValidity.INVALID }?.value
    }
    val best = insights.bestMcvMps
    val bestIndices = analysis.repetitions.mapIndexedNotNull { index, repetition ->
        index.takeIf { isCanonicalBestMcv(repetition, best) }
    }.toSet()
    val defaultSelectedIndex = bestIndices.firstOrNull() ?: 0
    var selectedBarIndex by remember(analysis.repetitions) { mutableIntStateOf(defaultSelectedIndex) }
    var userHasTappedBar by remember(analysis.repetitions) { mutableStateOf(false) }
    val safeSelectedIndex = selectedBarIndex.coerceIn(0, (analysis.repetitions.size - 1).coerceAtLeast(0))

    val summary = values.mapIndexed { index, value ->
        val repetition = analysis.repetitions[index]
        val quality = stringResource(repetition.quality.titleResource())
        if (value != null) {
            val confidence = if (metrics[index]?.validity == MetricValidity.LOW_CONFIDENCE) {
                stringResource(R.string.encoder_low_confidence_suffix)
            } else ""
            val bestLabel = if (index in bestIndices) " · ${stringResource(R.string.encoder_chart_best_marker)}" else ""
            stringResource(
                R.string.encoder_chart_repetition_value,
                repetition.ordinal + 1,
                MeasurementFormatting.format(value, MeasurementQuantity.SPEED_MPS, unitSystem, locale) +
                    " · " + quality + confidence + bestLabel,
            )
        } else {
            stringResource(R.string.encoder_chart_repetition_invalid, repetition.ordinal + 1) + " · " + quality
        }
    }.joinToString(". ")

    val positive = OpenJumpTheme.colors.positive
    val warning = OpenJumpTheme.colors.warning
    val primary = MaterialTheme.colorScheme.primary
    val error = MaterialTheme.colorScheme.error
    val axis = MaterialTheme.colorScheme.outlineVariant
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val textMeasurer = rememberTextMeasurer()
    val bestDash = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f)) }
    val meanDash = remember { PathEffect.dashPathEffect(floatArrayOf(4f, 6f)) }
    val fatigueDash = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 6f)) }
    val barValueStyle = MaterialTheme.typography.labelSmall.copy(
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
    )
    val refLineLabelStyle = MaterialTheme.typography.labelSmall.copy(
        fontFeatureSettings = "tnum",
    )

    val hasUncertain = analysis.repetitions.any { it.quality == RepetitionQuality.UNCERTAIN }
    val hasInvalid = analysis.repetitions.any {
        it.quality == RepetitionQuality.INVALID || it.metric(EncoderMetricKey.MCV)?.validity == MetricValidity.INVALID
    }
    val prevRepActionLabel = stringResource(R.string.encoder_result_previous_repetition)
    val nextRepActionLabel = stringResource(R.string.encoder_result_next_repetition)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            // Clean header: title + single "Best Rn" badge (no duplicate loss % already shown in Hero)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.encoder_chart_mcv_title),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                insights.bestRepOrdinal?.let { bestOrd ->
                    Surface(
                        shape = ShapeTokens.full,
                        color = OpenJumpTheme.colors.positiveContainer,
                    ) {
                        Text(
                            text = stringResource(R.string.encoder_chart_header_summary, bestOrd + 1),
                            modifier = Modifier.padding(horizontal = Spacing.sm, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                        )
                    }
                }
            }

            // Interactive selected-bar detail strip above the chart with 48dp touch targets
            analysis.repetitions.getOrNull(safeSelectedIndex)?.let { focusedRep ->
                val focusedMcv = values.getOrNull(safeSelectedIndex)
                val focusedLoss = EncoderSummaryInsights.repVelocityLossPercent(focusedRep, best)
                val focusedRom = focusedRep.metric(EncoderMetricKey.ROM)
                    ?.takeIf { it.validity != MetricValidity.INVALID }
                    ?.value
                val isFocusedBest = safeSelectedIndex in bestIndices
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("encoder-mcv-selected-detail"),
                    shape = ShapeTokens.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = Spacing.md, end = Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = Spacing.xs),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            val primaryParts = buildList {
                                add(stringResource(R.string.encoder_repetition_short, focusedRep.ordinal + 1))
                                if (focusedMcv != null) {
                                    add(
                                        MeasurementFormatting.format(
                                            focusedMcv,
                                            MeasurementQuantity.SPEED_MPS,
                                            unitSystem,
                                            locale,
                                        ),
                                    )
                                } else {
                                    add(stringResource(focusedRep.quality.titleResource()))
                                }
                                if (!isFocusedBest && focusedLoss != null && focusedLoss > 0.05) {
                                    add(
                                        "−" + MeasurementFormatting.formatValue(
                                            focusedLoss,
                                            MeasurementQuantity.PERCENT,
                                            unitSystem,
                                            locale,
                                        ) + "%",
                                    )
                                }
                                if (focusedRom != null) {
                                    add(
                                        MeasurementFormatting.format(
                                            focusedRom,
                                            MeasurementQuantity.DISPLACEMENT_M,
                                            unitSystem,
                                            locale,
                                        ),
                                    )
                                }
                            }
                            Text(
                                text = primaryParts.joinToString(" · "),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!userHasTappedBar && values.size > 1) {
                                Text(
                                    text = stringResource(R.string.encoder_chart_tap_bar_hint),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (onInspectVideo != null) {
                            IconButton(
                                onClick = { onInspectVideo(focusedRep.ordinal) },
                                modifier = Modifier
                                    .widthIn(min = 48.dp)
                                    .heightIn(min = 48.dp)
                                    .testTag("encoder-mcv-video-selected"),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_videocam),
                                    contentDescription = stringResource(R.string.encoder_view_in_video),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        if (onInspectRepetition != null) {
                            TextButton(
                                onClick = { onInspectRepetition(focusedRep.ordinal) },
                                contentPadding = PaddingValues(horizontal = Spacing.sm),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("encoder-mcv-inspect-selected"),
                            ) {
                                Text(
                                    text = stringResource(R.string.encoder_chart_open_analysis),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }

            // Rounded bar chart with collision-safe value labels, reference lines, and TalkBack actions
            val formattedBarLabels = values.map { v ->
                v?.let {
                    MeasurementFormatting.formatValue(it, MeasurementQuantity.SPEED_MPS, unitSystem, locale)
                }
            }
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .pointerInput(values.size) {
                        if (values.isEmpty()) return@pointerInput
                        detectTapGestures { tap ->
                            val idx = ((tap.x / size.width.coerceAtLeast(1)) * values.size)
                                .toInt()
                                .coerceIn(0, values.lastIndex)
                            selectedBarIndex = idx
                            userHasTappedBar = true
                        }
                    }
                    .semantics {
                        contentDescription = summary
                        if (values.size > 1) {
                            customActions = buildList {
                                if (safeSelectedIndex > 0) {
                                    add(
                                        CustomAccessibilityAction(prevRepActionLabel) {
                                            selectedBarIndex = (safeSelectedIndex - 1).coerceAtLeast(0)
                                            userHasTappedBar = true
                                            true
                                        },
                                    )
                                }
                                if (safeSelectedIndex < values.lastIndex) {
                                    add(
                                        CustomAccessibilityAction(nextRepActionLabel) {
                                            selectedBarIndex = (safeSelectedIndex + 1).coerceAtMost(values.lastIndex)
                                            userHasTappedBar = true
                                            true
                                        },
                                    )
                                }
                            }
                        }
                    },
            ) {
                if (values.isEmpty()) return@Canvas
                val maxValue = max(0.1, values.filterNotNull().maxOrNull() ?: 0.1)
                val topReserve = 22.dp.toPx()
                val plotBottom = size.height - 2.dp.toPx()
                val plotHeight = (plotBottom - topReserve).coerceAtLeast(16f)
                val slot = size.width / values.size
                val barRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())

                fun yFor(v: Double): Float =
                    plotBottom - ((v / maxValue).coerceIn(0.0, 1.0) * plotHeight).toFloat()

                // Collision-safe numeric labels above bars (prioritizing selected, best, first, last)
                val measuredBarWidths = formattedBarLabels.map { label ->
                    if (label == null) 0 else textMeasurer.measure(label, style = barValueStyle, maxLines = 1).size.width
                }
                val labeledIndices = choosePriorityBarLabelIndices(
                    count = values.size,
                    measuredWidths = measuredBarWidths,
                    axisWidth = size.width,
                    gap = 6.dp.toPx(),
                    priorityOrder = buildList {
                        add(safeSelectedIndex)
                        bestIndices.firstOrNull()?.let { if (it != safeSelectedIndex) add(it) }
                        if (0 !in this) add(0)
                        if (values.lastIndex !in this) add(values.lastIndex)
                        for (i in values.indices) if (i !in this) add(i)
                    },
                )

                val bestVal = best?.takeIf { it > 0.0 }
                if (bestVal != null) {
                    val bestY = yFor(bestVal)
                    drawLine(
                        color = positive.copy(alpha = 0.28f),
                        start = Offset(0f, bestY),
                        end = Offset(size.width, bestY),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = bestDash,
                    )
                }
                val meanVal = insights.meanMcvMps?.takeIf { insights.validCount >= 2 && it > 0.0 }
                if (meanVal != null) {
                    val meanY = yFor(meanVal)
                    drawLine(
                        color = onSurfaceVariant.copy(alpha = 0.30f),
                        start = Offset(0f, meanY),
                        end = Offset(size.width, meanY),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = meanDash,
                    )
                }
                val lossPercent = insights.setVelocityLossPercent ?: 0.0
                if (bestVal != null && lossPercent >= 10.0) {
                    val fatigueY = yFor(bestVal * 0.80)
                    drawLine(
                        color = warning.copy(alpha = 0.38f),
                        start = Offset(0f, fatigueY),
                        end = Offset(size.width, fatigueY),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = fatigueDash,
                    )
                    val tagMeasured = textMeasurer.measure("−20%", style = refLineLabelStyle)
                    // Avoid colliding with the last bar's top label.
                    val lastBarY = values.lastOrNull()?.let(::yFor)
                    val collidesWithLastLabel = lastBarY != null &&
                        values.lastIndex in labeledIndices &&
                        abs(fatigueY - (lastBarY - tagMeasured.size.height)) < tagMeasured.size.height + 6.dp.toPx()
                    if (!collidesWithLastLabel) {
                        drawText(
                            textLayoutResult = tagMeasured,
                            color = warning.copy(alpha = 0.90f),
                            topLeft = Offset(
                                size.width - tagMeasured.size.width - 2.dp.toPx(),
                                (fatigueY - tagMeasured.size.height - 1f).coerceAtLeast(0f),
                            ),
                        )
                    }
                }

                values.forEachIndexed { index, value ->
                    val metricInvalid = metrics[index]?.validity == MetricValidity.INVALID
                    val quality = analysis.repetitions[index].quality
                    val isBest = index in bestIndices
                    val isSelected = index == safeSelectedIndex
                    val baseColor = when {
                        quality == RepetitionQuality.INVALID || metricInvalid -> error
                        quality == RepetitionQuality.UNCERTAIN -> warning
                        isBest -> positive
                        else -> primary
                    }
                    val fillAlpha = if (isSelected || values.size <= 1) 0.95f else 0.70f
                    val barFraction = if (values.size <= 4) 0.50f else 0.66f
                    val barW = (slot * barFraction).coerceAtLeast(4.dp.toPx())
                    val left = index * slot + (slot - barW) / 2f

                    if (quality == RepetitionQuality.INVALID || metricInvalid) {
                        val markerY = plotBottom - 8.dp.toPx()
                        val centerX = left + barW / 2f
                        val cross = 5.dp.toPx()
                        drawLine(baseColor, Offset(centerX - cross, markerY - cross), Offset(centerX + cross, markerY + cross), 2.dp.toPx())
                        drawLine(baseColor, Offset(centerX + cross, markerY - cross), Offset(centerX - cross, markerY + cross), 2.dp.toPx())
                    } else {
                        val v = value ?: 0.0
                        val barTop = yFor(v)
                        val barHeight = (plotBottom - barTop).coerceAtLeast(3.dp.toPx())
                        drawRoundRect(
                            color = baseColor.copy(alpha = fillAlpha),
                            topLeft = Offset(left, barTop),
                            size = Size(barW, barHeight),
                            cornerRadius = barRadius,
                        )
                        if (quality == RepetitionQuality.UNCERTAIN) {
                            drawLine(
                                onSurface.copy(alpha = 0.7f),
                                Offset(left + 2f, barTop + barHeight / 2f),
                                Offset(left + barW - 2f, barTop + barHeight / 2f),
                                2.dp.toPx(),
                            )
                        }
                        if (isSelected) {
                            drawRoundRect(
                                color = onSurface.copy(alpha = 0.85f),
                                topLeft = Offset(left, barTop),
                                size = Size(barW, barHeight),
                                cornerRadius = barRadius,
                                style = Stroke(width = 1.8.dp.toPx()),
                            )
                        }
                        val labelStr = formattedBarLabels[index]
                        if (index in labeledIndices && labelStr != null) {
                            val measured = textMeasurer.measure(labelStr, style = barValueStyle, maxLines = 1)
                            val tx = (left + barW / 2f - measured.size.width / 2f)
                                .coerceIn(0f, (size.width - measured.size.width).coerceAtLeast(0f))
                            val ty = (barTop - measured.size.height - 3.dp.toPx()).coerceAtLeast(0f)
                            drawText(
                                textLayoutResult = measured,
                                color = if (isSelected) onSurface else onSurfaceVariant,
                                topLeft = Offset(tx, ty),
                            )
                        }
                    }
                }
                drawLine(axis, Offset(0f, plotBottom), Offset(size.width, plotBottom), 1.5.dp.toPx())
            }

            MCVAxisLabels(analysis.repetitions)

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                ChartLegendDot(color = positive, label = stringResource(R.string.encoder_chart_best_marker))
                ChartLegendDot(color = primary, label = stringResource(R.string.encoder_chart_valid_marker))
                if (hasUncertain) {
                    ChartLegendDot(color = warning, label = stringResource(R.string.encoder_chart_uncertain_marker))
                }
                if (hasInvalid) {
                    ChartLegendDot(color = error, label = stringResource(R.string.encoder_chart_invalid_marker))
                }
            }
        }
    }
}

@Composable
private fun ChartLegendDot(color: Color, label: String) {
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

@Composable
private fun MCVAxisLabels(repetitions: List<EncoderRepetition>) {
    val labels = repetitions.map { stringResource(R.string.encoder_repetition_short, it.ordinal + 1) }
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = MaterialTheme.typography.labelSmall
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 2.dp).testTag("encoder-mcv-axis")) {
        val axisWidthPx = with(density) { maxWidth.toPx() }
        val gapPx = with(density) { 4.dp.toPx() }
        val widths = remember(labels, style, density) {
            labels.map { textMeasurer.measure(it, style = style, maxLines = 1).size.width }
        }
        val shownIndices = remember(labels, widths, axisWidthPx, gapPx) {
            chooseMcvAxisLabelIndices(labels.size, widths, axisWidthPx, gapPx)
        }
        Layout(
            content = {
                shownIndices.forEach { index ->
                    var hasVisualOverflow by remember(labels[index]) { mutableStateOf(false) }
                    Text(
                        text = labels[index],
                        modifier = Modifier.testTag(
                            if (hasVisualOverflow) "encoder-mcv-axis-label-overflow" else "encoder-mcv-axis-label",
                        ),
                        style = style,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        onTextLayout = { hasVisualOverflow = it.hasVisualOverflow },
                    )
                }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp),
        ) { measurables, constraints ->
            val placeables = measurables.map { measurable ->
                measurable.measure(constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth))
            }
            layout(constraints.maxWidth, maxOf(constraints.minHeight, placeables.maxOfOrNull { it.height } ?: 0)) {
                placeables.forEachIndexed { childIndex, placeable ->
                    val index = shownIndices[childIndex]
                    val targetCenter = (index + 0.5f) * constraints.maxWidth / labels.size
                    val x = (targetCenter - placeable.width / 2f)
                        .roundToInt()
                        .coerceIn(0, (constraints.maxWidth - placeable.width).coerceAtLeast(0))
                    placeable.place(x, 0)
                }
            }
        }
    }
}

private fun chooseMcvAxisLabelIndices(
    count: Int,
    measuredWidths: List<Int>,
    axisWidth: Float,
    gap: Float,
): List<Int> {
    if (count <= 0 || measuredWidths.isEmpty()) return emptyList()
    val priority = buildList {
        add(0)
        if (count > 1) add(count - 1)
        for (index in 1 until count - 1) add(index)
    }
    return choosePriorityBarLabelIndices(count, measuredWidths, axisWidth, gap, priority).sorted()
}

internal fun choosePriorityBarLabelIndices(
    count: Int,
    measuredWidths: List<Int>,
    axisWidth: Float,
    gap: Float,
    priorityOrder: List<Int>,
): Set<Int> {
    if (count <= 0 || measuredWidths.isEmpty() || axisWidth <= 0f) return emptySet()
    val slotWidth = axisWidth / count
    fun interval(index: Int): Pair<Float, Float> {
        val width = measuredWidths[index].toFloat().coerceAtMost(axisWidth)
        val center = (index + 0.5f) * slotWidth
        val left = (center - width / 2f).coerceIn(0f, (axisWidth - width).coerceAtLeast(0f))
        return left to left + width
    }
    val selected = mutableListOf<Int>()
    for (candidate in priorityOrder) {
        if (candidate !in 0 until count || measuredWidths[candidate] <= 0) continue
        val (left, right) = interval(candidate)
        if (selected.none { existing ->
                val (otherLeft, otherRight) = interval(existing)
                left < otherRight + gap && otherLeft < right + gap
            }
        ) selected += candidate
    }
    return selected.toSet()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EncoderTrajectoryChart(
    analysis: EncoderAnalysis,
    repetition: EncoderRepetition?,
    modifier: Modifier = Modifier,
    embedded: Boolean = false,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val trajectory = remember(analysis, repetition) {
        EncoderSummaryInsights.phasedTrajectory(analysis, repetition)
    }
    val hasPoints = trajectory.allPointsCount >= 2
    val driftLabel = MeasurementFormatting.format(
        trajectory.horizontalDriftM,
        MeasurementQuantity.DISPLACEMENT_M,
        unitSystem,
        locale,
    )
    val verticalLabel = MeasurementFormatting.format(
        trajectory.verticalRangeM,
        MeasurementQuantity.DISPLACEMENT_M,
        unitSystem,
        locale,
    )
    val summary = if (!hasPoints) {
        stringResource(R.string.encoder_chart_trajectory_empty)
    } else {
        stringResource(R.string.encoder_chart_trajectory_summary, driftLabel, verticalLabel)
    }
    val eccentricColor = OpenJumpTheme.colors.warning
    val concentricColor = OpenJumpTheme.colors.positive
    val otherColor = MaterialTheme.colorScheme.primary
    val plumbColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    val startColor = MaterialTheme.colorScheme.onSurface
    val endColor = MaterialTheme.colorScheme.outline

    val body: @Composable () -> Unit = {
        Column(
            modifier = if (embedded) Modifier.fillMaxWidth() else Modifier.padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!embedded) {
                    Text(
                        if (repetition == null) stringResource(R.string.encoder_chart_trajectory_title)
                        else stringResource(R.string.encoder_chart_trajectory_for_repetition, repetition.ordinal + 1),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (hasPoints) {
                    Surface(
                        shape = ShapeTokens.full,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = stringResource(R.string.encoder_trajectory_drift_badge, driftLabel, verticalLabel),
                            modifier = Modifier.padding(horizontal = Spacing.sm, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                        )
                    }
                }
            }

            val plumbDash = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 6f)) }
            val segmentPath = remember { Path() }
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .padding(top = Spacing.xs)
                    .semantics { contentDescription = summary },
            ) {
                if (!hasPoints) return@Canvas
                var minX = Double.POSITIVE_INFINITY
                var maxX = Double.NEGATIVE_INFINITY
                var minY = Double.POSITIVE_INFINITY
                var maxY = Double.NEGATIVE_INFINITY
                for (segment in trajectory.segments) {
                    for (pt in segment.points) {
                        if (pt.x < minX) minX = pt.x
                        if (pt.x > maxX) maxX = pt.x
                        if (pt.y < minY) minY = pt.y
                        if (pt.y > maxY) maxY = pt.y
                    }
                }
                val rangeX = max(maxX - minX, 0.08)
                val rangeY = max(maxY - minY, 0.08)
                val scale = min(size.width / rangeX.toFloat(), size.height / rangeY.toFloat()) * 0.84f
                val contentWidth = rangeX.toFloat() * scale
                val contentHeight = rangeY.toFloat() * scale
                val offsetX = (size.width - contentWidth) / 2f
                val offsetY = (size.height - contentHeight) / 2f
                fun mapX(x: Double) = offsetX + ((x - minX).toFloat() * scale)
                fun mapY(y: Double) = size.height - offsetY - ((y - minY).toFloat() * scale)

                // Subtle reference box grid (top, middle, bottom horizontal guides)
                val gridStrokePx = 1.dp.toPx()
                drawLine(gridColor, Offset(0f, offsetY), Offset(size.width, offsetY), strokeWidth = gridStrokePx)
                val midY = offsetY + contentHeight * 0.5f
                drawLine(gridColor, Offset(0f, midY), Offset(size.width, midY), strokeWidth = gridStrokePx)
                val botY = offsetY + contentHeight
                drawLine(gridColor, Offset(0f, botY), Offset(size.width, botY), strokeWidth = gridStrokePx)

                // Ideal vertical plumb line anchored at the start X of the repetition
                val plumbX = mapX(trajectory.referencePlumbX)
                drawLine(
                    color = plumbColor,
                    start = Offset(plumbX, 0f),
                    end = Offset(plumbX, size.height),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = plumbDash,
                )

                // Draw phase-colored bar path (eccentric = amber, concentric = green)
                val curveStroke = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                trajectory.segments.forEach { segment ->
                    if (segment.points.size < 2) return@forEach
                    segmentPath.rewind()
                    segment.points.forEachIndexed { index, point ->
                        val px = mapX(point.x)
                        val py = mapY(point.y)
                        if (index == 0) segmentPath.moveTo(px, py) else segmentPath.lineTo(px, py)
                    }
                    val strokeColor = when (segment.phase) {
                        TrajectoryPhaseColor.ECCENTRIC -> eccentricColor
                        TrajectoryPhaseColor.CONCENTRIC -> concentricColor
                        TrajectoryPhaseColor.OTHER -> otherColor
                    }
                    drawPath(
                        path = segmentPath,
                        color = strokeColor,
                        style = curveStroke,
                    )
                }

                trajectory.startPoint?.let { start ->
                    drawCircle(startColor, 5.dp.toPx(), Offset(mapX(start.x), mapY(start.y)))
                }
                trajectory.endPoint?.let { end ->
                    drawCircle(
                        endColor,
                        5.5.dp.toPx(),
                        Offset(mapX(end.x), mapY(end.y)),
                        style = Stroke(width = 2.2.dp.toPx()),
                    )
                }
            }

            if (hasPoints) {
                val hasEcc = trajectory.segments.any { it.phase == TrajectoryPhaseColor.ECCENTRIC }
                val hasConc = trajectory.segments.any { it.phase == TrajectoryPhaseColor.CONCENTRIC }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    if (hasEcc) ChartLegendDot(eccentricColor, stringResource(R.string.encoder_tempo_eccentric_short))
                    if (hasConc) ChartLegendDot(concentricColor, stringResource(R.string.encoder_tempo_concentric_short))
                    ChartLegendDot(plumbColor, stringResource(R.string.encoder_trajectory_vertical_ref))
                }
            }
            Text(
                stringResource(R.string.encoder_chart_trajectory_markers),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (embedded) {
        Box(modifier = modifier.fillMaxWidth()) { body() }
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = ShapeTokens.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) { body() }
    }
}

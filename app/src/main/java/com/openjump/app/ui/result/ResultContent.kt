package com.openjump.app.ui.result

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openjump.app.R
import com.openjump.app.ui.titleResource
import com.openjump.app.ui.titleResourceOrNull
import com.openjump.app.protocol.MeasurementMethod
import com.openjump.app.protocol.MetricKey
import com.openjump.app.protocol.MetricValue
import com.openjump.app.ui.Formatting
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.components.InfoBanner
import com.openjump.app.ui.components.MetricCard
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import kotlin.math.abs

private const val SAYERS_DOI_URL = "https://doi.org/10.1097/00005768-199904000-00013"

/** Shared body for a fresh calculation and a persisted measurement. */
@Composable
fun ResultContent(
    model: ResultUiModel,
    modifier: Modifier = Modifier,
    flowProgress: @Composable () -> Unit = {},
    benchmark: JumpResultBenchmark? = null,
    actions: @Composable () -> Unit = {},
    scrollable: Boolean = true,
    onNoteChange: ((String) -> Unit)? = null,
    noteEnabled: Boolean = true,
    onNoteEdit: (() -> Unit)? = null,
    onNoteDelete: (() -> Unit)? = null,
    showNotes: Boolean = true,
    athleteName: String? = null,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val isWide = maxWidth >= 600.dp
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .let { base -> if (scrollable) base.verticalScroll(rememberScrollState()) else base },
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                flowProgress()

                val headerMeta = listOfNotNull(
                    athleteName?.takeIf { it.isNotBlank() },
                    model.dateTime?.let { Formatting.dateTimeToText(it, locale) },
                ).joinToString(" · ")
                if (headerMeta.isNotBlank()) {
                    Text(
                        text = headerMeta,
                        style = OpenJumpTypes.Secondary,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val (heroValue, heroUnit) = ResultText.formatValueAndUnit(model.primaryMetric, locale, unitSystem)
                val heroBlock: @Composable () -> Unit = {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        MetricCard(
                            label = stringResource(model.primaryMetric.key.titleResource()),
                            value = heroValue,
                            unit = heroUnit.takeIf { it.isNotEmpty() },
                            primary = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        benchmark?.let { currentBenchmark ->
                            ResultBenchmarkPill(
                                benchmark = currentBenchmark,
                                unitSystem = unitSystem,
                                locale = locale,
                            )
                        }
                    }
                }
                if (isWide && model.secondaryMetrics.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(Modifier.weight(1f)) { heroBlock() }
                        Box(Modifier.weight(1.05f)) { MetricGrid(model.secondaryMetrics) }
                    }
                } else {
                    heroBlock()
                }

        model.horizontal?.let { horizontal ->
            InfoBanner(
                title = stringResource(R.string.result_horizontal_title),
                body = stringResource(
                    R.string.result_horizontal_body,
                    horizontal.landingHeel.frameIndex + 1,
                    MeasurementFormatting.format(
                        horizontal.calibration.referenceLengthM,
                        MeasurementQuantity.DISTANCE_M,
                        unitSystem,
                        locale,
                        decimals = 2,
                    ),
                ),
            )
        }

        model.timeline?.takeIf(::shouldDisplayResultTimeline)?.let { ResultTimeline(it) }
        model.warning?.let { warning ->
            val body = stringResource(
                when (warning) {
                    TimelineWarning.UNSUPPORTED_PROTOCOL -> R.string.result_warning_unsupported_timeline
                    TimelineWarning.MISSING_EVENTS -> R.string.result_warning_missing_events
                    TimelineWarning.INVALID_PTS -> R.string.result_warning_invalid_pts
                },
            )
            InfoBanner(
                title = stringResource(R.string.result_temporal_incomplete),
                body = body,
                warning = true,
            )
        }

        if (!isWide && model.secondaryMetrics.isNotEmpty()) {
            Text(
                stringResource(R.string.result_metrics),
                modifier = Modifier.semantics { heading() },
                style = OpenJumpTypes.SectionTitle,
                fontWeight = FontWeight.SemiBold,
            )
            MetricGrid(model.secondaryMetrics)
        }

        if (model.estimatedMetrics.isNotEmpty()) {
            EstimatedMetricsSection(model.estimatedMetrics)
        }

        ResultContext(model)

        model.temporalSensitivity?.let { sensitivity ->
            ResultTemporalSensitivity(sensitivity)
        }

        ResultTechnicalDetails(model)
        if (showNotes) ResultNotesSection(
            note = model.note,
            onNoteChange = onNoteChange,
            enabled = noteEnabled,
            onEdit = onNoteEdit,
            onDelete = onNoteDelete,
        )
        actions()
            }
        }
    }
}

@Composable
private fun MetricGrid(metrics: List<MetricValue>) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val fontScale = LocalDensity.current.fontScale
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ShapeTokens.large,
        // Shared neutral with context/notes sections so the result keeps at most
        // two main surfaces (primary hero + neutral low). See F-022.
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(Spacing.lg)) {
            val singleColumn = maxWidth < 310.dp || fontScale >= 1.3f
            val columns = if (singleColumn) 1 else 2
            Column(Modifier.fillMaxWidth()) {
                metrics.chunked(columns).forEachIndexed { index, rowMetrics ->
                    if (index > 0) {
                        HorizontalDivider(
                            Modifier.padding(vertical = Spacing.md),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
                    ) {
                        rowMetrics.forEach { metric ->
                            val (formattedValue, unitSymbol) = ResultText.formatValueAndUnit(metric, locale, unitSystem)
                            MetricCell(
                                label = stringResource(metric.key.titleResource()),
                                value = formattedValue,
                                unit = unitSymbol.takeIf { it.isNotEmpty() },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (columns == 2 && rowMetrics.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun EstimatedMetricsSection(metrics: List<MetricValue>) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(R.string.result_estimates_title),
                modifier = Modifier.semantics { heading() },
                style = OpenJumpTypes.SectionTitle,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(R.string.result_estimates_banner_title),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        MetricGrid(metrics)
        EstimateMethodology(metrics)
    }
}

@Composable
private fun EstimateMethodology(metrics: List<MetricValue>) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val chevronRotation = animateFloatAsState(if (expanded) 90f else 0f, label = "estimate-method-chevron")
    val uriHandler = LocalUriHandler.current
    val keys = metrics.mapTo(mutableSetOf()) { it.key }
    val hasSayersPower = MetricKey.ESTIMATED_PEAK_POWER_SAYERS_W in keys
    val hasMechanics = MetricKey.ESTIMATED_POTENTIAL_ENERGY_J in keys
    val hasRelativeHeight = MetricKey.RELATIVE_JUMP_HEIGHT_PERCENT in keys
    val hasRelativeDistance = MetricKey.RELATIVE_HORIZONTAL_DISTANCE_PERCENT in keys
    val stateLabel = stringResource(
        if (expanded) R.string.result_temporal_sensitivity_expanded
        else R.string.result_temporal_sensitivity_collapsed,
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .semantics {
                        role = Role.Button
                        stateDescription = stateLabel
                    }
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.result_estimates_method_title),
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = chevronRotation.value },
                )
            }
            AnimatedVisibility(expanded) {
                Column(
                    modifier = Modifier.padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    MethodNote(stringResource(R.string.result_estimates_caveat))
                    if (hasSayersPower) Text(stringResource(R.string.result_estimates_formula_power), style = MaterialTheme.typography.bodySmall)
                    if (hasMechanics) Text(stringResource(R.string.result_estimates_formula_mechanics), style = MaterialTheme.typography.bodySmall)
                    if (hasRelativeHeight) Text(stringResource(R.string.result_estimates_formula_relative_height), style = MaterialTheme.typography.bodySmall)
                    if (hasRelativeDistance) Text(stringResource(R.string.result_estimates_formula_relative_distance), style = MaterialTheme.typography.bodySmall)
                    if (hasRelativeHeight || hasRelativeDistance) {
                        MethodNote(stringResource(R.string.result_estimates_ratio_limitation))
                    }
                    if (hasMechanics) {
                        MethodNote(stringResource(R.string.result_estimates_assumptions))
                    }
                    if (hasSayersPower) {
                        MethodNote(stringResource(R.string.result_estimates_sayers_limitation))
                        TextButton(
                            onClick = { uriHandler.openUri(SAYERS_DOI_URL) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.result_estimates_sayers_source))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MethodNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Value-first metric cell used inside a grouped metrics surface. */
@Composable
private fun MetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
) {
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Text(
            label,
            style = OpenJumpTypes.MetricLabel,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = value,
                style = OpenJumpTypes.MetricValue.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                autoSize = TextAutoSize.StepBased(
                    minFontSize = 16.sp,
                    maxFontSize = 24.sp,
                    stepSize = 1.sp,
                ),
                modifier = Modifier.weight(1f, fill = false),
            )
            if (unit != null) {
                Text(
                    text = unit,
                    style = OpenJumpTypes.MetricUnit,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultContext(model: ResultUiModel) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val items = buildList {
        model.dateTime?.let { add(stringResource(R.string.result_date) to Formatting.dateTimeToText(it, locale)) }
        model.attempt.side?.let {
            add(stringResource(R.string.result_attempt_side) to stringResource(it.titleResource()))
        }
        model.attempt.dropHeightCm?.let {
            add(
                stringResource(R.string.result_box_height) to MeasurementFormatting.format(
                    it,
                    MeasurementQuantity.SHORT_LENGTH_CM,
                    unitSystem,
                    locale,
                ),
            )
        }
        model.attempt.source?.let { source ->
            source.titleResourceOrNull()?.let {
                add(stringResource(R.string.result_source) to stringResource(it))
            }
        }
        if (model.attempt.detectedFps > 0) {
            val frameMs = 1_000.0 / model.attempt.detectedFps
            add(
                stringResource(R.string.result_video_analyzed) to stringResource(
                    R.string.result_video_fps,
                    model.attempt.detectedFps,
                    frameMs,
                ),
            )
        } else {
            add(
                stringResource(R.string.result_video_analyzed) to
                    stringResource(R.string.result_fps_unavailable),
            )
        }
    }
    if (items.isEmpty()) return
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        FlowRow(
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            items.forEach { (label, value) ->
                Column(
                    modifier = Modifier.semantics(mergeDescendants = true) {},
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        value,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun ResultTechnicalDetails(model: ResultUiModel) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val chevronRotation = animateFloatAsState(if (expanded) 90f else 0f, label = "result-tech-chevron")
    val stateLabel = stringResource(
        if (expanded) R.string.result_temporal_sensitivity_expanded
        else R.string.result_temporal_sensitivity_collapsed,
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .semantics {
                        role = Role.Button
                        stateDescription = stateLabel
                    }
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(
                        when (model.method) {
                            MeasurementMethod.MANUAL_CALIBRATED_DISTANCE -> R.string.result_points_method
                            MeasurementMethod.DIRECT_MANUAL_DISTANCE -> R.string.result_method
                            MeasurementMethod.FLIGHT_TIME -> R.string.result_events_method
                        },
                    ),
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = chevronRotation.value },
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    model.events.forEach { event ->
                        DetailRow(stringResource(event.type.titleResource(short = true)), Formatting.usToClockMs(event.ptsUs))
                    }
                    model.horizontal?.let { horizontal ->
                        DetailRow(stringResource(R.string.result_calibration_frame), (horizontal.calibration.frameIndex + 1).toString())
                        DetailRow(stringResource(R.string.result_start_frame), (horizontal.startPoint.frameIndex + 1).toString())
                        DetailRow(stringResource(R.string.result_landing_frame), (horizontal.landingHeel.frameIndex + 1).toString())
                        val scaleUnit = MeasurementFormatting.unit(MeasurementQuantity.DISTANCE_M, unitSystem)
                        DetailRow(
                            stringResource(R.string.result_scale),
                            "${MeasurementFormatting.formatValue(
                                horizontal.calibration.metersPerPixel,
                                MeasurementQuantity.DISTANCE_M,
                                unitSystem,
                                locale,
                                decimals = 6,
                            )} ${scaleUnit.symbol}/px",
                        )
                    }
                    HorizontalDivider(
                        Modifier.padding(vertical = Spacing.sm),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    DetailRow(
                        stringResource(R.string.result_method),
                        stringResource(model.method.titleResource()),
                    )
                    Text(
                        when (model.method) {
                            MeasurementMethod.MANUAL_CALIBRATED_DISTANCE ->
                                stringResource(R.string.result_distance_method_explanation)
                            MeasurementMethod.DIRECT_MANUAL_DISTANCE ->
                                stringResource(R.string.result_direct_distance_method_explanation)
                            MeasurementMethod.FLIGHT_TIME ->
                                stringResource(R.string.result_flight_method_explanation)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Sans tabular figures per the F-013 numeric token; monospace stays
        // reserved for documented legal/code blocks only.
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun ResultBenchmarkPill(
    benchmark: JumpResultBenchmark,
    unitSystem: com.openjump.app.settings.UnitProfile,
    locale: java.util.Locale,
) {
    val quantity = MeasurementFormatting.quantity(benchmark.unit)
    val formatMag: (Double) -> String = { magnitude ->
        MeasurementFormatting.format(abs(magnitude), quantity, unitSystem, locale)
    }
    val text = if (benchmark.isNewRecord) {
        stringResource(R.string.result_benchmark_new_record, formatMag(benchmark.deltaFromBest))
    } else {
        val bestPart = stringResource(
            R.string.result_benchmark_percent_best,
            benchmark.percentOfBest,
            formatMag(benchmark.previousBestValue),
        )
        val delta = benchmark.deltaFromLast
        val minDisplayDelta = if (benchmark.unit == com.openjump.app.protocol.MetricUnit.CENTIMETER) 0.05 else 0.005
        if (delta != null && abs(delta) >= minDisplayDelta) {
            val sign = if (delta >= 0.0) "+" else "−"
            val vsLast = stringResource(R.string.result_benchmark_vs_last, "$sign${formatMag(delta)}")
            "$bestPart · $vsLast"
        } else {
            bestPart
        }
    }
    // WCAG AA/AAA contrast: semantic positiveContainer + onSurface (matches EncoderResultScreen).
    val containerColor = if (benchmark.isNewRecord) {
        OpenJumpTheme.colors.positiveContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (benchmark.isNewRecord) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        shape = ShapeTokens.medium,
        color = containerColor,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = if (benchmark.isNewRecord) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
        )
    }
}

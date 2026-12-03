package com.openjump.app.ui.result

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.openjump.app.R
import com.openjump.app.protocol.BilateralAggregation
import com.openjump.app.data.PersonalRecord
import com.openjump.app.protocol.BilateralComparison
import com.openjump.app.ui.components.InfoBanner
import com.openjump.app.ui.components.MetricCard
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.components.OpenJumpTopAppBar
import com.openjump.app.ui.components.ProtocolFeedbackBanner
import com.openjump.app.ui.components.ProtocolFeedbackLevel
import com.openjump.app.ui.titleResource
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.video.AppSession

@Composable
fun BilateralLiveResultScreen(
    comparison: BilateralComparison,
    completionFeedback: Boolean = false,
    onSaved: (List<PersonalRecord>) -> Unit,
    onDiscard: () -> Unit,
    // F-004: when present, the final save forwards the persisted Room id through
    // this callback instead of the records-only one. Null keeps legacy behavior.
    onBilateralSaved: ((Long, List<PersonalRecord>) -> Unit)? = null,
    viewModel: BilateralResultViewModel = viewModel(factory = BilateralResultViewModel.Factory),
) {
    val model = remember(comparison) { BilateralResultPresenter.presentLive(comparison) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val liveSaveState = viewModel.saveState.collectAsStateWithLifecycle().value
    // F-004 robustness: Discard/toolbar/system-Back never own the exit while a
    // save is in flight or already committed. Idle/Error keep the existing
    // confirmation dialog and retry semantics.
    val discardEnabled = liveSaveState != BilateralSaveState.Saving && liveSaveState != BilateralSaveState.Saved
    BilateralResultContent(
        model = model,
        completionFeedback = completionFeedback,
        saveState = liveSaveState,
        onNoteChange = {
            AppSession.updateBilateralNote(it)
            viewModel.clearError()
        },
        onSave = {
            val current = AppSession.bilateralComparison() ?: comparison
            val finalSave = onBilateralSaved
            if (finalSave != null) viewModel.save(current, finalSave)
            else viewModel.save(current, onSaved)
        },
        onDiscard = { if (discardEnabled) confirmDiscard = true },
        discardEnabled = discardEnabled,
        navigationContentDescription = stringResource(R.string.bilateral_discard_navigation),
    )
    if (confirmDiscard && discardEnabled) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.bilateral_discard_title)) },
            text = { Text(stringResource(R.string.bilateral_discard_body)) },
            confirmButton = {
                TextButton(onClick = { confirmDiscard = false; onDiscard() }) {
                    Text(
                        stringResource(R.string.common_discard),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
fun BilateralSavedResultScreen(
    model: BilateralResultUiModel,
    onBack: () -> Unit,
    onAttemptSelected: ((Int) -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    deleting: Boolean = false,
    noteEnabled: Boolean = true,
    onNoteEdit: (() -> Unit)? = null,
    onNoteDelete: (() -> Unit)? = null,
) {
    BilateralResultContent(
        model = model,
        saveState = null,
        onSave = {},
        onDiscard = onBack,
        onAttemptSelected = onAttemptSelected,
        onDelete = onDelete,
        deleting = deleting,
        noteEnabled = noteEnabled,
        onNoteEdit = onNoteEdit,
        onNoteDelete = onNoteDelete,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BilateralResultContent(
    model: BilateralResultUiModel,
    saveState: BilateralSaveState?,
    completionFeedback: Boolean = false,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onNoteChange: ((String) -> Unit)? = null,
    noteEnabled: Boolean = true,
    onNoteEdit: (() -> Unit)? = null,
    onNoteDelete: (() -> Unit)? = null,
    onAttemptSelected: ((Int) -> Unit)? = null,
    navigationContentDescription: String? = null,
    onDelete: (() -> Unit)? = null,
    deleting: Boolean = false,
    discardEnabled: Boolean = true,
) {
    // System Back never wins over an in-flight or committed save: consuming it
    // here mirrors the disabled toolbar/Discard below. Idle/Error keep normal Back.
    BackHandler(enabled = !discardEnabled) { }
    var aggregation by remember { mutableStateOf(BilateralAggregation.BEST) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    val navDescription = navigationContentDescription ?: stringResource(R.string.common_back)
    val summary = if (aggregation == BilateralAggregation.BEST) model.best else model.mean
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val hasOverflowAction = onDelete != null || saveState != null
    Scaffold(
        topBar = {
            OpenJumpTopAppBar(
                title = stringResource(R.string.protocol_bilateral_title),
                subtitle = model.attempts.firstOrNull()?.let {
                    stringResource(R.string.result_subtitle, stringResource(it.method.titleResource()))
                },
                onNavigationClick = { if (noteEnabled && discardEnabled) onDiscard() },
                navigationContentDescription = navDescription,
                actions = {
                    if (hasOverflowAction) {
                        Box {
                            val moreDescription = stringResource(R.string.encoder_reference_more_options)
                            IconButton(
                                onClick = { showOverflowMenu = true },
                                enabled = if (onDelete != null) !deleting && noteEnabled else discardEnabled,
                            ) {
                                ResultOverflowDotsIcon(contentDescription = moreDescription)
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false },
                            ) {
                                onDelete?.let { delete ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                stringResource(R.string.result_delete_action),
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        },
                                        enabled = !deleting && noteEnabled,
                                        onClick = {
                                            showOverflowMenu = false
                                            delete()
                                        },
                                    )
                                }
                                if (saveState != null) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                stringResource(R.string.common_discard),
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        },
                                        enabled = discardEnabled,
                                        onClick = {
                                            showOverflowMenu = false
                                            onDiscard()
                                        },
                                    )
                                }
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (saveState != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    tonalElevation = 3.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        when (saveState) {
                            BilateralSaveState.Saving -> Text(
                                stringResource(R.string.common_saving),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            BilateralSaveState.Saved -> Text(
                                stringResource(R.string.common_saved),
                                style = MaterialTheme.typography.bodySmall,
                                color = OpenJumpTheme.colors.positive,
                            )
                            BilateralSaveState.Error -> InfoBanner(
                                stringResource(R.string.result_save_error),
                                stringResource(R.string.bilateral_save_error),
                                warning = true,
                            )
                            BilateralSaveState.Idle -> Unit
                        }
                        Button(
                            onClick = onSave,
                            enabled = saveState == BilateralSaveState.Idle || saveState == BilateralSaveState.Error,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        ) {
                            Text(
                                stringResource(
                                    if (saveState == BilateralSaveState.Error) R.string.common_retry
                                    else R.string.result_save_measurement,
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            if (completionFeedback) {
                ProtocolFeedbackBanner(
                    text = stringResource(R.string.bilateral_complete_feedback),
                    accessibilityText = stringResource(R.string.bilateral_complete_feedback),
                    level = ProtocolFeedbackLevel.COMPLETE,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                maxItemsInEachRow = 2,
            ) {
                FilterChip(
                    selected = aggregation == BilateralAggregation.BEST,
                    onClick = { aggregation = BilateralAggregation.BEST },
                    label = { Text(stringResource(R.string.bilateral_best)) },
                )
                FilterChip(
                    selected = aggregation == BilateralAggregation.MEAN,
                    onClick = { aggregation = BilateralAggregation.MEAN },
                    label = { Text(stringResource(R.string.bilateral_mean)) },
                )
            }
            MetricCard(
                label = stringResource(R.string.metric_asymmetry),
                value = MeasurementFormatting.format(
                    summary.asymmetryPercent,
                    MeasurementQuantity.PERCENT,
                    unitSystem,
                    locale,
                    2,
                ),
                primary = true,
                modifier = Modifier.fillMaxWidth(),
            )
            // Left vs Right comparison card with proportional horizontal balance bar
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = ShapeTokens.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(
                    modifier = Modifier.padding(Spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {},
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                MeasurementFormatting.format(summary.leftValue, MeasurementQuantity.SHORT_LENGTH_CM, unitSystem, locale, 2),
                                style = OpenJumpTypes.MetricValue.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                stringResource(R.string.protocol_side_left),
                                style = OpenJumpTypes.MetricLabel,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {},
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                MeasurementFormatting.format(summary.rightValue, MeasurementQuantity.SHORT_LENGTH_CM, unitSystem, locale, 2),
                                style = OpenJumpTypes.MetricValue.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                stringResource(R.string.protocol_side_right),
                                style = OpenJumpTypes.MetricLabel,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    val total = (summary.leftValue + summary.rightValue).coerceAtLeast(0.001)
                    val leftFraction = (summary.leftValue / total).toFloat().coerceIn(0.05f, 0.95f)
                    val leftColor = OpenJumpTheme.colors.dataBlue
                    val rightColor = MaterialTheme.colorScheme.primary
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(ShapeTokens.full),
                    ) {
                        val gap = 3.dp.toPx()
                        val leftW = (size.width * leftFraction - gap / 2f).coerceAtLeast(0f)
                        val rightX = (leftW + gap).coerceAtMost(size.width)
                        drawRect(color = leftColor, topLeft = Offset.Zero, size = Size(leftW, size.height))
                        drawRect(color = rightColor, topLeft = Offset(rightX, 0f), size = Size((size.width - rightX).coerceAtLeast(0f), size.height))
                    }
                    Text(
                        text = summary.higherSide?.let { side ->
                            stringResource(
                                if (side == com.openjump.app.protocol.MeasurementSide.LEFT) {
                                    R.string.bilateral_left_higher
                                } else {
                                    R.string.bilateral_right_higher
                                },
                            )
                        } ?: stringResource(R.string.bilateral_tie),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        stringResource(R.string.bilateral_interpretation_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (model.attempts.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ShapeTokens.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(Modifier.padding(vertical = Spacing.xs)) {
                        model.attempts.forEachIndexed { index, attempt ->
                            if (index > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = Spacing.md),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                )
                            }
                            val isLeft = index < model.attempts.size / 2
                            val visibleOrdinal = if (isLeft) index + 1 else index - model.attempts.size / 2 + 1
                            val expanded = remember(index) { mutableStateOf(false) }
                            val rowModifier = if (saveState != null && onAttemptSelected == null) {
                                val expansionDescription = stringResource(if (expanded.value) R.string.bilateral_expanded else R.string.bilateral_collapsed)
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable(role = Role.Button) { expanded.value = !expanded.value }
                                    .semantics {
                                        role = Role.Button
                                        stateDescription = expansionDescription
                                    }
                                    .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
                            } else {
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable(role = Role.Button) {
                                        if (onAttemptSelected != null) onAttemptSelected(index)
                                        else expanded.value = !expanded.value
                                    }
                                    .semantics { role = Role.Button }
                                    .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
                            }
                            Row(
                                modifier = rowModifier,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(if (isLeft) R.string.protocol_side_left else R.string.protocol_side_right) + " · " + visibleOrdinal,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    MeasurementFormatting.format(attempt.primaryMetric.value, MeasurementQuantity.SHORT_LENGTH_CM, unitSystem, locale, 2) +
                                        if (onAttemptSelected != null) " ›" else if (expanded.value) " ▴" else " ▾",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            if (onAttemptSelected == null && expanded.value) {
                                ResultContent(model = attempt, modifier = Modifier.fillMaxWidth(), scrollable = false, showNotes = false)
                            }
                        }
                    }
                }
            }
            ResultNotesSection(
                note = model.note,
                onNoteChange = onNoteChange,
                enabled = noteEnabled && saveState != BilateralSaveState.Saving && saveState != BilateralSaveState.Saved,
                onEdit = onNoteEdit,
                onDelete = onNoteDelete,
            )
            Spacer(Modifier.height(Spacing.xs))
        }
    }
}

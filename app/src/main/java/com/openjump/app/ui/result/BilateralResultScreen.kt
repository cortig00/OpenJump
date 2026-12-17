package com.openjump.app.ui.result

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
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
import kotlinx.coroutines.launch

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
                TextButton(
                    onClick = { confirmDiscard = false; onDiscard() },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        stringResource(R.string.common_discard),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmDiscard = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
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

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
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
    // Mirror TopAppBar Back on live bilateral results: prompt discard when idle/error
    // and consume system Back while a save is in-flight or committed.
    BackHandler(enabled = saveState != null || !discardEnabled) {
        if (noteEnabled && discardEnabled) onDiscard()
    }
    var aggregation by remember { mutableStateOf(BilateralAggregation.BEST) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showShareStudio by rememberSaveable { mutableStateOf(false) }
    var sharingCard by rememberSaveable { mutableStateOf(false) }
    var shareError by rememberSaveable { mutableStateOf(false) }
    var videoAttemptModal by remember { mutableStateOf<Pair<String, ResultUiModel>?>(null) }
    val context = LocalContext.current
    val resources = LocalResources.current
    val shareScope = rememberCoroutineScope()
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
                    stringResource(it.method.titleResource())
                },
                onNavigationClick = { if (noteEnabled && discardEnabled) onDiscard() },
                navigationContentDescription = navDescription,
                actions = {
                    IconButton(
                        onClick = {
                            shareError = false
                            showShareStudio = true
                        },
                        enabled = !deleting && noteEnabled && !sharingCard && discardEnabled,
                        modifier = Modifier.size(48.dp).testTag("bilateral-share"),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_angle_share),
                            contentDescription = stringResource(R.string.result_share_action),
                        )
                    }
                    if (hasOverflowAction) {
                        Box {
                            val moreDescription = stringResource(R.string.encoder_reference_more_options)
                            IconButton(
                                onClick = { showOverflowMenu = true },
                                enabled = if (onDelete != null) !deleting && noteEnabled else discardEnabled,
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_more_vert),
                                    contentDescription = moreDescription,
                                )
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
                                        leadingIcon = {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_delete_outline),
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(20.dp),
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
                                    when (saveState) {
                                        BilateralSaveState.Saving -> R.string.common_saving
                                        BilateralSaveState.Error -> R.string.common_retry
                                        else -> R.string.result_save_measurement
                                    },
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.TopCenter,
        ) {
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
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
            if (model.attempts.size > 2) {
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
            }
            val asymUnit = MeasurementFormatting.unit(MeasurementQuantity.PERCENT, unitSystem)
            MetricCard(
                label = stringResource(R.string.metric_asymmetry),
                value = MeasurementFormatting.formatValue(
                    summary.asymmetryPercent,
                    MeasurementQuantity.PERCENT,
                    unitSystem,
                    locale,
                ),
                unit = asymUnit.symbol,
                primary = true,
                modifier = Modifier.fillMaxWidth(),
            )
            // Left vs Right comparison card with proportional horizontal balance bar
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = ShapeTokens.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                val fontScale = LocalDensity.current.fontScale
                Column(
                    modifier = Modifier.padding(Spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    val leftFormatted = MeasurementFormatting.format(summary.leftValue, MeasurementQuantity.SHORT_LENGTH_CM, unitSystem, locale)
                    val rightFormatted = MeasurementFormatting.format(summary.rightValue, MeasurementQuantity.SHORT_LENGTH_CM, unitSystem, locale)
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val stackSides = maxWidth < 310.dp || fontScale >= 1.3f
                        if (stackSides) {
                            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        stringResource(R.string.protocol_side_left),
                                        style = OpenJumpTypes.MetricLabel,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        leftFormatted,
                                        style = OpenJumpTypes.MetricValue.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Column(
                                    modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        stringResource(R.string.protocol_side_right),
                                        style = OpenJumpTypes.MetricLabel,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        rightFormatted,
                                        style = OpenJumpTypes.MetricValue.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {},
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        stringResource(R.string.protocol_side_left),
                                        style = OpenJumpTypes.MetricLabel,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        leftFormatted,
                                        style = OpenJumpTypes.MetricValue.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {},
                                    horizontalAlignment = Alignment.End,
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        stringResource(R.string.protocol_side_right),
                                        style = OpenJumpTypes.MetricLabel,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        rightFormatted,
                                        style = OpenJumpTypes.MetricValue.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                    val total = (summary.leftValue + summary.rightValue).coerceAtLeast(0.001)
                    val leftFraction = (summary.leftValue / total).toFloat().coerceIn(0.05f, 0.95f)
                    val leftColor = OpenJumpTheme.colors.dataBlue
                    val rightColor = MaterialTheme.colorScheme.primary
                    val centerTickColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                    val balanceDescription = "${stringResource(R.string.protocol_side_left)}: $leftFormatted, ${stringResource(R.string.protocol_side_right)}: $rightFormatted"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(Modifier.size(8.dp).background(leftColor, CircleShape))
                            Text(
                                stringResource(R.string.protocol_side_left),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                stringResource(R.string.protocol_side_right),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Box(Modifier.size(8.dp).background(rightColor, CircleShape))
                        }
                    }
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .clearAndSetSemantics { contentDescription = balanceDescription },
                    ) {
                        val barHeight = 10.dp.toPx()
                        val barTop = (size.height - barHeight) / 2f
                        val gap = 3.dp.toPx()
                        val leftW = (size.width * leftFraction - gap / 2f).coerceAtLeast(0f)
                        val rightX = (leftW + gap).coerceAtMost(size.width)
                        val corner = androidx.compose.ui.geometry.CornerRadius(barHeight / 2f, barHeight / 2f)
                        drawRoundRect(
                            color = leftColor,
                            topLeft = Offset(0f, barTop),
                            size = Size(leftW, barHeight),
                            cornerRadius = corner,
                        )
                        drawRoundRect(
                            color = rightColor,
                            topLeft = Offset(rightX, barTop),
                            size = Size((size.width - rightX).coerceAtLeast(0f), barHeight),
                            cornerRadius = corner,
                        )
                        // 50% midpoint reference tick so 5-15% asymmetries are visually obvious
                        drawLine(
                            color = centerTickColor,
                            start = Offset(size.width / 2f, 0f),
                            end = Offset(size.width / 2f, size.height),
                            strokeWidth = 2.dp.toPx(),
                        )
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
                Text(
                    text = stringResource(R.string.fvp_attempts),
                    modifier = Modifier.semantics { heading() },
                    style = OpenJumpTypes.SectionTitle,
                    fontWeight = FontWeight.SemiBold,
                )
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
                            val chevronRotation = animateFloatAsState(
                                targetValue = if (onAttemptSelected == null && expanded.value) 90f else 0f,
                                label = "bilateral-row-$index",
                            )
                            val expansionDescription = stringResource(
                                if (expanded.value) R.string.bilateral_expanded else R.string.bilateral_collapsed,
                            )
                            val rowModifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable(role = Role.Button) {
                                    if (onAttemptSelected != null) onAttemptSelected(index)
                                    else expanded.value = !expanded.value
                                }
                                .semantics {
                                    role = Role.Button
                                    if (onAttemptSelected == null) {
                                        stateDescription = expansionDescription
                                    }
                                }
                                .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
                            val attemptLabel = stringResource(if (isLeft) R.string.protocol_side_left else R.string.protocol_side_right) + " · " + visibleOrdinal
                            val attemptValueLabel = MeasurementFormatting.format(attempt.primaryMetric.value, MeasurementQuantity.SHORT_LENGTH_CM, unitSystem, locale)
                            Row(
                                modifier = rowModifier,
                                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    attemptLabel,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    attemptValueLabel,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Icon(
                                    painter = painterResource(R.drawable.ic_chevron_right),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = chevronRotation.value },
                                )
                            }
                            if (onAttemptSelected == null && expanded.value) {
                                BilateralAttemptInlineDetail(
                                    attempt = attempt,
                                    unitSystem = unitSystem,
                                    locale = locale,
                                    onWatchVideo = {
                                        videoAttemptModal = "$attemptLabel — $attemptValueLabel" to attempt
                                    },
                                )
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

    if (showShareStudio) {
        val baseCardData = remember(model, aggregation, resources, locale, unitSystem) {
            buildBilateralJumpShareCardData(model, aggregation, resources, locale, unitSystem)
        }
        val chooserTitle = stringResource(R.string.result_share_chooser_title)
        ResultShareStudioSheet(
            cardData = baseCardData,
            videoUri = null,
            frameRequests = emptyList(),
            sharing = sharingCard,
            shareError = shareError,
            onConfirmShare = { options, photos ->
                sharingCard = true
                shareError = false
                shareScope.launch {
                    val launched = runCatching {
                        JumpResultShareStager.share(context, baseCardData, chooserTitle, options, photos)
                    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(false)
                    sharingCard = false
                    if (launched) showShareStudio = false else shareError = true
                }
            },
            onDismiss = { showShareStudio = false },
            photoLoaderKey = model.attempts.size to aggregation,
            photoLoader = {
                loadBilateralJumpSharePhotos(context, model, resources, locale, unitSystem)
            },
        )
    }

    videoAttemptModal?.let { (attemptTitle, selectedAttempt) ->
        ModalBottomSheet(
            onDismissRequest = { videoAttemptModal = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            contentWindowInsets = { WindowInsets.navigationBars },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Spacing.screenHorizontal)
                    .padding(bottom = Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = attemptTitle,
                        style = OpenJumpTypes.SectionTitle,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    IconButton(
                        onClick = { videoAttemptModal = null },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.video_source_close),
                        )
                    }
                }
                JumpResultVideoPlayer(
                    model = selectedAttempt,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * Flat inline detail for an expanded live bilateral attempt: avoids nesting a second Hero card
 * or card-in-card surfaces inside the attempts container while keeping secondary metrics,
 * estimated metrics, event timestamps, and optional video replay readable.
 */
@Composable
private fun BilateralAttemptInlineDetail(
    attempt: ResultUiModel,
    unitSystem: com.openjump.app.settings.UnitProfile,
    locale: java.util.Locale,
    onWatchVideo: (() -> Unit)? = null,
) {
    val allInlineMetrics = attempt.secondaryMetrics + attempt.estimatedMetrics
    val videoReadable = rememberJumpVideoReadable(attempt.videoUri)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        allInlineMetrics.forEach { metric ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {}
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(metric.key.titleResource()),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = ResultText.formatMetric(metric, locale, unitSystem),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        attempt.events.forEach { event ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {}
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(event.type.titleResource()),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = com.openjump.app.ui.Formatting.usToClockMs(event.ptsUs),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        if (videoReadable && onWatchVideo != null) {
            Spacer(Modifier.height(Spacing.xs))
            FilledTonalButton(
                onClick = onWatchVideo,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_videocam),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(Spacing.xs))
                Text(stringResource(R.string.result_video_watch))
            }
        }
    }
}

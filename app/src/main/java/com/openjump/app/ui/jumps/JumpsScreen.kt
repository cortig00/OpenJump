package com.openjump.app.ui.jumps

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.data.AthleteEntity
import com.openjump.app.protocol.MeasurementSide
import com.openjump.app.protocol.ProtocolCatalog
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.protocol.ProtocolSetup
import com.openjump.app.protocol.SetupField
import com.openjump.app.settings.UnitProfile
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.UnitAwareNumericInputState
import com.openjump.app.ui.components.AthleteHeaderChip
import com.openjump.app.ui.components.TopBarInfoButton
import com.openjump.app.ui.components.DropHeightRulerSheet
import com.openjump.app.ui.components.InfoBanner
import com.openjump.app.ui.components.OpenJumpTopAppBar
import com.openjump.app.ui.components.WeightPickerField
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.descriptionResource
import com.openjump.app.ui.protocol.HorizontalManualDistanceDialog
import com.openjump.app.ui.protocol.ProtocolGuidanceCatalog
import com.openjump.app.ui.selector.PlayPauseIcon
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.ui.titleResource
import kotlinx.coroutines.launch

private val orderedJumpProtocols: List<ProtocolId> = listOf(
    ProtocolId.CMJ,
    ProtocolId.SJ,
    ProtocolId.ABALAKOV,
    ProtocolId.UNILATERAL,
    ProtocolId.ASYMMETRY,
    ProtocolId.DROP_JUMP,
    ProtocolId.HORIZONTAL,
)

@StringRes
private fun categoryTitleResource(protocolId: ProtocolId): Int = when (protocolId) {
    ProtocolId.DROP_JUMP -> R.string.jumps_reactivity
    ProtocolId.HORIZONTAL -> R.string.jumps_distance
    else -> R.string.jumps_vertical_power
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JumpsScreen(
    onBack: () -> Unit,
    onProtocolSelected: (ProtocolId) -> Unit = {},
    initialProtocol: ProtocolId = ProtocolId.CMJ,
    activeAthletes: List<AthleteEntity> = emptyList(),
    athletesLoading: Boolean = false,
    selectedAthleteId: Long? = null,
    onAthleteSelected: (Long) -> Unit = {},
    onImport: (ProtocolId, Uri, ProtocolSetup, Long, Int) -> Unit = { _, _, _, _, _ -> },
    onRecord: (ProtocolId, ProtocolSetup, Long, Int) -> Unit = { _, _, _, _ -> },
    markMovementStart: Boolean = false,
    initialDropHeightCm: Double? = null,
    onTryDemoJump: ((Long) -> Unit)? = null,
    onManualHorizontalDistance: ((Double, Long) -> Unit)? = null,
    onOpenGuide: ((ProtocolId, MeasurementSide?) -> Unit)? = null,
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val heightQuantity = MeasurementQuantity.SHORT_LENGTH_CM
    val heightUnit = MeasurementFormatting.unit(heightQuantity, unitSystem)
    val coroutineScope = rememberCoroutineScope()

    val initialIndex = remember(initialProtocol) {
        orderedJumpProtocols.indexOf(initialProtocol).coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(
        initialPage = initialIndex,
        pageCount = { orderedJumpProtocols.size },
    )
    val chipListState = rememberLazyListState(
        initialFirstVisibleItemIndex = (initialIndex - 1).coerceAtLeast(0),
    )
    val selectedProtocol = orderedJumpProtocols[pagerState.currentPage]
    val definition = remember(selectedProtocol) { ProtocolCatalog.find(selectedProtocol) }

    var lastNotifiedProtocol by rememberSaveable { mutableStateOf(orderedJumpProtocols[initialIndex].storageKey) }
    var sideName by rememberSaveable { mutableStateOf<String?>(null) }
    var dropHeightInput by rememberSaveable(stateSaver = UnitAwareNumericInputState.Saver) {
        val seeded = initialDropHeightCm?.takeIf { it.isFinite() && it > 0.0 }
        mutableStateOf(
            if (seeded != null) {
                UnitAwareNumericInputState.initial(
                    text = MeasurementFormatting.formatInputValue(seeded, heightQuantity, unitSystem, locale),
                    profile = unitSystem,
                    canonicalAnchor = seeded,
                )
            } else {
                UnitAwareNumericInputState.initial("", unitSystem)
            },
        )
    }
    var setupAthleteId by rememberSaveable(selectedAthleteId) { mutableStateOf(selectedAthleteId) }
    var targetAttempts by rememberSaveable { mutableIntStateOf(1) }
    var showDropHeightRuler by rememberSaveable { mutableStateOf(false) }
    var showFullGuide by rememberSaveable { mutableStateOf(false) }
    var showManualDistanceDialog by rememberSaveable { mutableStateOf(false) }
    var startDispatched by remember { mutableStateOf(false) }

    LaunchedEffect(pagerState.settledPage) {
        val settledProtocol = orderedJumpProtocols[pagerState.settledPage]
        chipListState.animateScrollToItem((pagerState.settledPage - 1).coerceAtLeast(0))
        if (settledProtocol.storageKey != lastNotifiedProtocol) {
            lastNotifiedProtocol = settledProtocol.storageKey
            showDropHeightRuler = false
            showManualDistanceDialog = false
            onProtocolSelected(settledProtocol)
        }
    }

    LaunchedEffect(selectedAthleteId, activeAthletes) {
        if (activeAthletes.none { it.id == setupAthleteId }) {
            setupAthleteId = selectedAthleteId?.takeIf { id -> activeAthletes.any { it.id == id } }
        }
    }
    LaunchedEffect(unitSystem) {
        dropHeightInput = UnitAwareNumericInputState.rebase(dropHeightInput, unitSystem, heightQuantity, locale)
    }

    val side = MeasurementSide.fromStorageKey(sideName)
    val dropHeightText = dropHeightInput.text
    val dropHeight = UnitAwareNumericInputState.canonical(dropHeightInput, heightQuantity, locale, unitSystem)
    val dropHeightInvalid = UnitAwareNumericInputState.hasInvalidCurrentValue(dropHeightInput, heightQuantity, locale)
    val setup = remember(selectedProtocol, side, dropHeight) {
        ProtocolSetup(
            side = side.takeIf { SetupField.SIDE in definition.requiredSetup },
            dropHeightCm = dropHeight.takeIf { SetupField.DROP_HEIGHT_CM in definition.requiredSetup },
        )
    }
    val setupError = ProtocolCatalog.validateSetup(definition, setup)
    val athleteSelected = setupAthleteId == selectedAthleteId && activeAthletes.any { it.id == setupAthleteId }
    val canStart = setupError == null && athleteSelected && !startDispatched

    val pickVideo = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        startDispatched = false
        if (uri != null && setupError == null && athleteSelected) {
            setupAthleteId?.let { athleteId ->
                onImport(selectedProtocol, uri, setup, athleteId, targetAttempts)
            }
        }
    }

    val triggerOpenGuide = {
        if (onOpenGuide != null) {
            onOpenGuide(selectedProtocol, side)
        } else {
            showFullGuide = true
        }
    }

    if (showFullGuide) {
        BackHandler { showFullGuide = false }
        JumpsGuideScreen(
            initialProtocol = selectedProtocol,
            selectedSide = side,
            markMovementStart = markMovementStart,
            onBack = { showFullGuide = false },
        )
        return
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            OpenJumpTopAppBar(
                title = stringResource(R.string.jumps_title),
                onNavigationClick = onBack,
                navigationContentDescription = stringResource(R.string.common_back),
                scrollBehavior = scrollBehavior,
                actions = {
                    TopBarInfoButton(
                        onClick = triggerOpenGuide,
                        modifier = Modifier.testTag("jumps-open-guide"),
                        contentDescription = stringResource(R.string.protocol_full_guide),
                    )
                    AthleteHeaderChip(
                        athletes = activeAthletes,
                        selectedAthleteId = setupAthleteId,
                        loading = athletesLoading,
                        modifier = Modifier.testTag("jumps-athlete-selector"),
                        onAthleteSelected = {
                            setupAthleteId = it
                            onAthleteSelected(it)
                        },
                    )
                },
            )
        },
        bottomBar = {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("jumps-footer"),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    Column(
                        modifier = Modifier
                            .widthIn(max = 600.dp)
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        val disabledHint = when {
                            !athleteSelected -> stringResource(R.string.athlete_selector_select)
                            SetupField.SIDE in definition.requiredSetup && side == null ->
                                stringResource(R.string.protocol_select_side_error)
                            SetupField.DROP_HEIGHT_CM in definition.requiredSetup && setupError != null ->
                                stringResource(R.string.protocol_drop_height_required)
                            else -> null
                        }
                        if (!canStart && !startDispatched && disabledHint != null) {
                            Text(
                                text = disabledHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(bottom = 2.dp),
                            )
                        }
                        Button(
                            onClick = {
                                setupAthleteId?.let { athleteId ->
                                    startDispatched = true
                                    onRecord(selectedProtocol, setup, athleteId, targetAttempts)
                                }
                            },
                            enabled = canStart,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("jumps-record"),
                        ) {
                            Text(stringResource(R.string.common_record_camera))
                        }
                        OutlinedButton(
                            onClick = {
                                startDispatched = true
                                pickVideo.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly),
                                )
                            },
                            enabled = canStart,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("jumps-import"),
                        ) {
                            Text(stringResource(R.string.common_import_video))
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = Spacing.sm, bottom = Spacing.lg)
                .testTag("jumps-screen-content"),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            if (!athletesLoading && !athleteSelected) {
                Text(
                    stringResource(
                        if (activeAthletes.isEmpty()) R.string.athlete_selector_empty
                        else R.string.protocol_select_athlete_error,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = Spacing.screenHorizontal + Spacing.xs),
                )
            }

            // Quick protocol pills synchronized with the swipeable visual card below.
            LazyRow(
                state = chipListState,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("jumps-protocol-chips"),
                contentPadding = PaddingValues(horizontal = Spacing.screenHorizontal),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                itemsIndexed(orderedJumpProtocols, key = { _, id -> id.storageKey }) { index, protocolId ->
                    val isSelected = pagerState.currentPage == index
                    JumpProtocolChip(
                        protocolId = protocolId,
                        selected = isSelected,
                        onClick = {
                            coroutineScope.launch { pagerState.animateScrollToPage(index) }
                        },
                    )
                }
            }

            // Swipeable full-width hero card keeping the 4-phase illustrations large and crisp.
            HorizontalPager(
                state = pagerState,
                contentPadding = PaddingValues(horizontal = Spacing.screenHorizontal),
                pageSpacing = Spacing.sm,
                key = { orderedJumpProtocols[it].storageKey },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("jumps-protocol-pager"),
            ) { pageIndex ->
                val pageProtocol = orderedJumpProtocols[pageIndex]
                JumpProtocolShowcaseCard(
                    protocolId = pageProtocol,
                    selectedSide = side,
                    onOpenGuide = triggerOpenGuide,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.screenHorizontal)
                    .animateContentSize(animationSpec = tween(durationMillis = 180)),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                // Protocol-specific required fields come BEFORE attempts so they stay above the fold.
                AnimatedVisibility(
                    visible = SetupField.SIDE in definition.requiredSetup,
                    enter = fadeIn(tween(180)) + expandVertically(tween(180)),
                    exit = fadeOut(tween(140)) + shrinkVertically(tween(160)),
                ) {
                    JumpSideSelectorCard(
                        selectedSide = side,
                        onSideSelected = { sideName = it.storageKey },
                    )
                }

                AnimatedVisibility(
                    visible = SetupField.DROP_HEIGHT_CM in definition.requiredSetup,
                    enter = fadeIn(tween(180)) + expandVertically(tween(180)),
                    exit = fadeOut(tween(140)) + shrinkVertically(tween(160)),
                ) {
                    WeightPickerField(
                        label = stringResource(R.string.protocol_drop_height),
                        valueText = dropHeightText,
                        unitSymbol = heightUnit.symbol,
                        onClick = { showDropHeightRuler = true },
                        compact = true,
                        border = null,
                        isError = dropHeightInput.requiresReview || dropHeightInvalid ||
                            (dropHeightText.isNotBlank() && (dropHeight == null || !dropHeight.isFinite() || dropHeight <= 0.0)),
                        supportingText = when {
                            dropHeightInput.requiresReview -> stringResource(R.string.unit_input_review_required)
                            dropHeightInvalid -> stringResource(R.string.unit_input_invalid)
                            dropHeightText.isBlank() -> stringResource(R.string.protocol_drop_height_required)
                            dropHeight == null || !dropHeight.isFinite() || dropHeight <= 0.0 ->
                                stringResource(R.string.protocol_drop_height_error)
                            else -> null
                        },
                        modifier = Modifier.testTag("jumps-drop-height-picker"),
                    )
                }

                JumpAttemptsStepperRow(
                    protocolId = selectedProtocol,
                    targetAttempts = targetAttempts,
                    onAttemptsSelected = { targetAttempts = it },
                )

                AnimatedVisibility(
                    visible = selectedProtocol == ProtocolId.HORIZONTAL,
                    enter = fadeIn(tween(180)) + expandVertically(tween(180)),
                    exit = fadeOut(tween(140)) + shrinkVertically(tween(160)),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        if (onManualHorizontalDistance != null) {
                            HorizontalManualEntryCard(
                                enabled = canStart,
                                onClick = { showManualDistanceDialog = true },
                            )
                        }
                        InfoBanner(
                            title = stringResource(R.string.protocol_horizontal_position_title),
                            body = stringResource(R.string.protocol_horizontal_position_body),
                        )
                    }
                }

                AnimatedVisibility(
                    visible = selectedProtocol == ProtocolId.CMJ && onTryDemoJump != null,
                    enter = fadeIn(tween(180)) + expandVertically(tween(180)),
                    exit = fadeOut(tween(140)) + shrinkVertically(tween(160)),
                ) {
                    TextButton(
                        onClick = {
                            setupAthleteId?.let { athleteId ->
                                if (!startDispatched) {
                                    startDispatched = true
                                    onTryDemoJump?.invoke(athleteId)
                                }
                            }
                        },
                        enabled = athleteSelected && !startDispatched,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("protocol-setup-demo"),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_jumps),
                            contentDescription = null,
                        )
                        Text(
                            stringResource(R.string.home_try_sample_video),
                            modifier = Modifier.padding(start = Spacing.sm),
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
        }
        }
    }

    if (showDropHeightRuler) {
        DropHeightRulerSheet(
            title = stringResource(R.string.protocol_drop_height),
            initialCanonicalCm = dropHeight,
            unitProfile = unitSystem,
            onDismiss = { showDropHeightRuler = false },
            onConfirmCanonicalCm = { canonicalCm ->
                val formatted = MeasurementFormatting.formatInputValue(
                    canonicalCm,
                    heightQuantity,
                    unitSystem,
                    locale,
                    maximumDecimals = 2,
                )
                dropHeightInput = UnitAwareNumericInputState.initial(formatted, unitSystem, canonicalCm)
                showDropHeightRuler = false
            },
        )
    }

    if (showManualDistanceDialog && selectedProtocol == ProtocolId.HORIZONTAL && onManualHorizontalDistance != null) {
        HorizontalManualDistanceDialog(
            canConfirm = athleteSelected && !startDispatched,
            onDismiss = { showManualDistanceDialog = false },
            onConfirmDistanceMeters = { distanceMeters ->
                val athleteId = setupAthleteId ?: return@HorizontalManualDistanceDialog
                showManualDistanceDialog = false
                startDispatched = true
                onManualHorizontalDistance(distanceMeters, athleteId)
            },
        )
    }
}

@Composable
private fun JumpProtocolChip(
    protocolId: ProtocolId,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = ShapeTokens.small,
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(ShapeTokens.small)
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick,
            )
            .testTag("jump-chip-${protocolId.storageKey}"),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(protocolId.titleResource()),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun JumpProtocolShowcaseCard(
    protocolId: ProtocolId,
    selectedSide: MeasurementSide?,
    onOpenGuide: () -> Unit,
) {
    val illustrationDescription = stringResource(
        ProtocolGuidanceCatalog.forProtocol(protocolId)?.illustrationDescription
            ?: R.string.protocol_unavailable_body,
    )
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("jumps-protocol-card-${protocolId.storageKey}"),
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(
                        text = stringResource(categoryTitleResource(protocolId)),
                        style = OpenJumpTypes.Label,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(protocolId.titleResource()),
                        style = OpenJumpTypes.SectionTitle,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(
                    onClick = onOpenGuide,
                    modifier = Modifier.testTag("${protocolId.storageKey.lowercase()}-open-animation"),
                ) {
                    PlayPauseIcon(isPlaying = false)
                    Text(
                        stringResource(R.string.visual_guide_show),
                        modifier = Modifier.padding(start = Spacing.xs),
                    )
                }
            }
            JumpIllustration(
                protocolId = protocolId,
                selectedSide = selectedSide,
                contentDescription = illustrationDescription,
                singleHeight = 120.dp,
                pairedHeight = 104.dp,
                fixedContainerHeight = 120.dp,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = stringResource(protocolId.descriptionResource()),
                style = OpenJumpTypes.Secondary,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                minLines = 2,
            )
        }
    }
}

@Composable
private fun JumpSideSelectorCard(
    selectedSide: MeasurementSide?,
    onSideSelected: (MeasurementSide) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ShapeTokens.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.md, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Text(
                text = stringResource(R.string.protocol_attempt_side),
                style = OpenJumpTypes.Label,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(
                shape = ShapeTokens.small,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup()
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(
                        MeasurementSide.LEFT to R.string.protocol_side_left,
                        MeasurementSide.RIGHT to R.string.protocol_side_right,
                    ).forEach { (sideOption, labelRes) ->
                        val isSelected = selectedSide == sideOption
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(ShapeTokens.small)
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                )
                                .selectable(
                                    selected = isSelected,
                                    role = Role.RadioButton,
                                    onClick = { onSideSelected(sideOption) },
                                )
                                .testTag("jumps-side-${sideOption.storageKey}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(labelRes),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
            if (selectedSide == null) {
                Text(
                    text = stringResource(R.string.protocol_select_side_error),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun HorizontalManualEntryCard(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("protocol-horizontal-manual-entry"),
        shape = ShapeTokens.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = Spacing.md, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.horizontal_manual_entry_title),
                    style = OpenJumpTypes.Label,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.horizontal_manual_entry_action),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_ruler),
                contentDescription = null,
                tint = if (enabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                },
                modifier = Modifier.size(20.dp),
            )
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun JumpAttemptsStepperRow(
    protocolId: ProtocolId,
    targetAttempts: Int,
    onAttemptsSelected: (Int) -> Unit,
) {
    val canDecrease = targetAttempts > 1
    val canIncrease = targetAttempts < 5
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ShapeTokens.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = stringResource(
                        if (protocolId == ProtocolId.ASYMMETRY) {
                            R.string.bilateral_attempts_per_side
                        } else {
                            R.string.protocol_series_attempts
                        },
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (targetAttempts > 1) {
                    Text(
                        text = pluralStringResource(
                            if (protocolId == ProtocolId.ASYMMETRY) {
                                R.plurals.camera_bilateral_series_before_recording
                            } else {
                                R.plurals.camera_series_before_recording
                            },
                            targetAttempts,
                            targetAttempts,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            val decreaseDescription = stringResource(R.string.jump_attempts_decrease_description)
            val increaseDescription = stringResource(R.string.jump_attempts_increase_description)
            val currentAttemptsState = "$targetAttempts"
            Surface(
                shape = ShapeTokens.small,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    modifier = Modifier.padding(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(ShapeTokens.small)
                            .clickable(
                                enabled = canDecrease,
                                role = Role.Button,
                                onClick = { onAttemptsSelected((targetAttempts - 1).coerceAtLeast(1)) },
                            )
                            .semantics {
                                contentDescription = decreaseDescription
                                stateDescription = currentAttemptsState
                            }
                            .testTag("jumps-attempts-minus"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "−",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (canDecrease) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                            },
                        )
                    }
                    Text(
                        text = targetAttempts.toString(),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .widthIn(min = 32.dp)
                            .testTag("jumps-attempts-value"),
                    )
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(ShapeTokens.small)
                            .clickable(
                                enabled = canIncrease,
                                role = Role.Button,
                                onClick = { onAttemptsSelected((targetAttempts + 1).coerceAtMost(5)) },
                            )
                            .semantics {
                                contentDescription = increaseDescription
                                stateDescription = currentAttemptsState
                            }
                            .testTag("jumps-attempts-plus"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "+",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (canIncrease) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Full jump-protocol reference screen opened from the top-bar guide action or showcase card.
 * Opens on [initialProtocol] and lets the user browse execution, camera, marking, and limits
 * for all 7 jump protocols without leaving the screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JumpsGuideScreen(
    initialProtocol: ProtocolId,
    selectedSide: MeasurementSide?,
    markMovementStart: Boolean,
    onBack: () -> Unit,
) {
    var activeKey by rememberSaveable(initialProtocol) { mutableStateOf(initialProtocol.storageKey) }
    val activeProtocol = orderedJumpProtocols.firstOrNull { it.storageKey == activeKey } ?: ProtocolId.CMJ
    val guide = remember(activeProtocol, markMovementStart) {
        ProtocolGuidanceCatalog.forProtocol(activeProtocol, markMovementStart)
    }
    val chipsState = rememberLazyListState(
        initialFirstVisibleItemIndex = (orderedJumpProtocols.indexOf(activeProtocol) - 1).coerceAtLeast(0),
    )
    val guideScrollState = rememberScrollState()
    LaunchedEffect(activeProtocol) {
        chipsState.animateScrollToItem((orderedJumpProtocols.indexOf(activeProtocol) - 1).coerceAtLeast(0))
        guideScrollState.scrollTo(0)
    }

    Scaffold(
        modifier = Modifier.testTag("jumps-guide-root"),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            OpenJumpTopAppBar(
                title = stringResource(R.string.protocol_full_guide),
                onNavigationClick = onBack,
                navigationContentDescription = stringResource(R.string.common_back),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            LazyRow(
                state = chipsState,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.sm, bottom = Spacing.sm),
                contentPadding = PaddingValues(horizontal = Spacing.screenHorizontal),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                itemsIndexed(orderedJumpProtocols, key = { _, id -> id.storageKey }) { _, protocolId ->
                    JumpProtocolChip(
                        protocolId = protocolId,
                        selected = protocolId == activeProtocol,
                        onClick = { activeKey = protocolId.storageKey },
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            guide?.let { activeGuide ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(guideScrollState)
                        .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.md),
                    verticalArrangement = Arrangement.spacedBy(Spacing.lg),
                ) {
                    JumpProtocolGuideContent(
                        protocolId = activeProtocol,
                        guidance = activeGuide,
                        selectedSide = selectedSide,
                        markMovementStart = markMovementStart,
                    )
                    Spacer(Modifier.height(Spacing.sm))
                }
            }
        }
    }
}

/**
 * Renders the jump sequence illustration(s):
 * - For [ProtocolId.UNILATERAL], displays a single full-size diagram dynamically matching the
 *   chosen leg (left by default, cross-fading smoothly when toggling left/right).
 * - In dark mode, removes any double framing and gently dims the baked-in white backdrop to a
 *   matte cool-stone tone via [BlendMode.Modulate] so it never glares while keeping dark outlines
 *   and green cues razor-sharp.
 */
@Composable
internal fun JumpIllustration(
    protocolId: ProtocolId,
    selectedSide: MeasurementSide?,
    contentDescription: String,
    singleHeight: Dp = 148.dp,
    pairedHeight: Dp = 108.dp,
    fixedContainerHeight: Dp? = null,
    modifier: Modifier = Modifier,
) {
    val illustrations = remember(protocolId, selectedSide) {
        illustrationsFor(protocolId, selectedSide)
    }
    val darkMode = OpenJumpTheme.isDark
    val darkModeFilter = remember(darkMode) {
        if (darkMode) ColorFilter.tint(Color(0xFFC6D0CA), BlendMode.Modulate) else null
    }
    val mediaHeight = if (illustrations.size > 1) pairedHeight else singleHeight
    val containerHeight = fixedContainerHeight ?: mediaHeight
    Box(
        modifier = modifier
            .height(containerHeight)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(
            targetState = illustrations,
            label = "jump-illustration",
            modifier = Modifier
                .fillMaxWidth()
                .height(mediaHeight),
        ) { activeImages ->
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                activeImages.forEach { illustration ->
                    Image(
                        painter = painterResource(illustration),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        colorFilter = darkModeFilter,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(ShapeTokens.small),
                    )
                }
            }
        }
    }
}

/** UI-only asset mapping; domain protocols and calculations remain untouched. */
private fun illustrationsFor(protocolId: ProtocolId, selectedSide: MeasurementSide?): List<Int> = when (protocolId) {
    ProtocolId.CMJ -> listOf(R.drawable.cmj_male)
    ProtocolId.SJ -> listOf(R.drawable.squat_jump_male)
    ProtocolId.ABALAKOV -> listOf(R.drawable.abalakov_jump_male)
    ProtocolId.UNILATERAL -> listOf(
        if (selectedSide == MeasurementSide.RIGHT) R.drawable.unilateral_right_male
        else R.drawable.unilateral_left_male,
    )
    ProtocolId.DROP_JUMP -> listOf(R.drawable.drop_jump_male)
    ProtocolId.HORIZONTAL -> listOf(R.drawable.horizontal_jump_male)
    ProtocolId.ASYMMETRY -> listOf(
        R.drawable.unilateral_left_male,
        R.drawable.unilateral_right_male,
    )
    ProtocolId.REPEATED_10_5 -> emptyList()
}

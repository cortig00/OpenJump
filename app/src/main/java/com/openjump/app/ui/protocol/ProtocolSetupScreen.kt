package com.openjump.app.ui.protocol

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.protocol.HorizontalJumpDraft
import com.openjump.app.protocol.MeasurementSide
import com.openjump.app.protocol.ProtocolAvailability
import com.openjump.app.protocol.ProtocolCatalog
import com.openjump.app.protocol.ProtocolDefinition
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.protocol.ProtocolSetup
import com.openjump.app.protocol.SetupField
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.UnitAwareNumericInputState
import com.openjump.app.ui.components.AthleteSelector
import com.openjump.app.ui.components.DropHeightRulerSheet
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.components.InfoBanner
import com.openjump.app.ui.components.OpenJumpTopAppBar
import com.openjump.app.ui.components.WeightPickerField
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.ui.titleResource
import com.openjump.app.ui.descriptionResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProtocolSetupScreen(
    definition: ProtocolDefinition,
    onBack: () -> Unit,
    activeAthletes: List<com.openjump.app.data.AthleteEntity> = emptyList(),
    athletesLoading: Boolean = false,
    selectedAthleteId: Long? = null,
    onAthleteSelected: (Long) -> Unit,
    onImport: (Uri, ProtocolSetup, Long, Int) -> Unit,
    onRecord: (ProtocolSetup, Long, Int) -> Unit,
    /** Current "mark movement start" preference; it shapes the marking summary before starting. */
    markMovementStart: Boolean = false,
    /** Last Drop Jump box height (cm) persisted across attempts. */
    initialDropHeightCm: Double? = null,
    onTryDemoJump: ((Long) -> Unit)? = null,
    onManualHorizontalDistance: ((Double, Long) -> Unit)? = null,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val heightQuantity = MeasurementQuantity.SHORT_LENGTH_CM
    val heightUnit = MeasurementFormatting.unit(heightQuantity, unitSystem)
    var sideName by rememberSaveable { mutableStateOf<String?>(null) }
    var dropHeightInput by rememberSaveable(stateSaver = UnitAwareNumericInputState.Saver) {
        val seeded = initialDropHeightCm?.takeIf { definition.id == ProtocolId.DROP_JUMP && it.isFinite() && it > 0.0 }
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
    var targetAttempts by rememberSaveable { mutableStateOf(1) }
    var showFullGuide by rememberSaveable { mutableStateOf(false) }
    var showDropHeightRuler by rememberSaveable { mutableStateOf(false) }
    var showManualDistanceDialog by rememberSaveable { mutableStateOf(false) }
    val guidance = remember(definition.id, markMovementStart) {
        ProtocolGuidanceCatalog.forProtocol(definition.id, markMovementStart)
    }
    // Blocks repeated taps only while this setup destination is actively composed.
    // Returning from Camera/Mark creates a fresh unlocked setup state.
    var startDispatched by remember { mutableStateOf(false) }
    LaunchedEffect(selectedAthleteId, activeAthletes) {
        if (activeAthletes.none { it.id == setupAthleteId }) {
            setupAthleteId = selectedAthleteId?.takeIf { id -> activeAthletes.any { it.id == id } }
        }
    }
    val side = MeasurementSide.fromStorageKey(sideName)
    LaunchedEffect(unitSystem) {
        dropHeightInput = UnitAwareNumericInputState.rebase(dropHeightInput, unitSystem, heightQuantity, locale)
    }
    val dropHeightText = dropHeightInput.text
    val dropHeight = UnitAwareNumericInputState.canonical(dropHeightInput, heightQuantity, locale, unitSystem)
    val dropHeightInvalid = UnitAwareNumericInputState.hasInvalidCurrentValue(dropHeightInput, heightQuantity, locale)
    val setup = remember(side, dropHeight) {
        ProtocolSetup(side = side, dropHeightCm = dropHeight)
    }
    val setupError = ProtocolCatalog.validateSetup(definition, setup)
    val athleteSelected = setupAthleteId == selectedAthleteId && activeAthletes.any { it.id == setupAthleteId }
    val canStart = setupError == null && athleteSelected && !startDispatched

    val pickVideo = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        startDispatched = false
        if (uri != null && setupError == null && athleteSelected) {
            onImport(uri, setup, setupAthleteId!!, targetAttempts)
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            OpenJumpTopAppBar(
                title = stringResource(definition.id.titleResource()),
                onNavigationClick = onBack,
                navigationContentDescription = stringResource(R.string.common_back),
                actions = {
                    if (guidance != null) {
                        IconButton(
                            onClick = { showFullGuide = true },
                            modifier = Modifier.testTag("protocol-open-guide"),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_info),
                                contentDescription = stringResource(R.string.protocol_full_guide),
                            )
                        }
                    }
                    Text(
                        stringResource(
                            R.string.selector_mark_flow_progress,
                            1,
                            4,
                            stringResource(R.string.jump_flow_prepare),
                        ),
                        modifier = Modifier.padding(end = Spacing.sm),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
            )
        },
        bottomBar = {
            if (definition.availability == ProtocolAvailability.AVAILABLE) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.md),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    Button(
                        onClick = {
                            setupAthleteId?.let {
                                startDispatched = true
                                onRecord(setup, it, targetAttempts)
                            }
                        },
                        enabled = canStart,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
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
                        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                    ) {
                        Text(stringResource(R.string.common_import_video))
                    }
                    if (definition.id == ProtocolId.HORIZONTAL && onManualHorizontalDistance != null) {
                        TextButton(
                            onClick = { showManualDistanceDialog = true },
                            enabled = canStart,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("protocol-horizontal-manual-entry"),
                        ) {
                            Text(stringResource(R.string.horizontal_manual_entry_action))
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
                .padding(horizontal = Spacing.screenHorizontal)
                .padding(top = Spacing.md, bottom = Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                AthleteSelector(
                    athletes = activeAthletes,
                    selectedAthleteId = setupAthleteId,
                    loading = athletesLoading,
                    compact = true,
                    onAthleteSelected = {
                        setupAthleteId = it
                        onAthleteSelected(it)
                    },
                )
                if (definition.availability == ProtocolAvailability.AVAILABLE && !athletesLoading && !athleteSelected) {
                    Text(
                        stringResource(
                            if (activeAthletes.isEmpty()) R.string.athlete_selector_empty
                            else R.string.protocol_select_athlete_error,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Text(
                stringResource(definition.id.descriptionResource()),
                style = OpenJumpTypes.Body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (SetupField.SIDE in definition.requiredSetup) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Text(stringResource(R.string.protocol_attempt_side), style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        SideButton(
                            text = stringResource(R.string.protocol_side_left),
                            selected = side == MeasurementSide.LEFT,
                            onClick = { sideName = MeasurementSide.LEFT.storageKey },
                            modifier = Modifier.weight(1f),
                        )
                        SideButton(
                            text = stringResource(R.string.protocol_side_right),
                            selected = side == MeasurementSide.RIGHT,
                            onClick = { sideName = MeasurementSide.RIGHT.storageKey },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (definition.id == ProtocolId.UNILATERAL && side == null) {
                        Text(
                            stringResource(R.string.protocol_select_side_error),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            if (SetupField.DROP_HEIGHT_CM in definition.requiredSetup) {
                WeightPickerField(
                    label = stringResource(R.string.protocol_drop_height),
                    valueText = dropHeightText,
                    unitSymbol = heightUnit.symbol,
                    onClick = { showDropHeightRuler = true },
                    isError = dropHeightInput.requiresReview || dropHeightInvalid || dropHeightText.isNotBlank() &&
                        (dropHeight == null || !dropHeight.isFinite() || dropHeight <= 0.0),
                    supportingText = when {
                        dropHeightInput.requiresReview -> stringResource(R.string.unit_input_review_required)
                        dropHeightInvalid -> stringResource(R.string.unit_input_invalid)
                        dropHeightText.isBlank() -> stringResource(R.string.protocol_drop_height_required)
                        dropHeight == null || !dropHeight.isFinite() || dropHeight <= 0.0 ->
                            stringResource(R.string.protocol_drop_height_error)
                        else -> stringResource(R.string.protocol_drop_height_help)
                    },
                    modifier = Modifier.testTag("protocol-drop-height-picker"),
                )
            }

            if (definition.id == ProtocolId.HORIZONTAL) {
                InfoBanner(
                    title = stringResource(R.string.protocol_horizontal_position_title),
                    body = stringResource(R.string.protocol_horizontal_position_body),
                )
            }

            if (definition.availability == ProtocolAvailability.AVAILABLE) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Text(
                        stringResource(if (definition.id == ProtocolId.ASYMMETRY) R.string.bilateral_attempts_per_side else R.string.protocol_series_attempts),
                        style = OpenJumpTypes.Label,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        (1..5).forEach { attempts ->
                            FilterChip(
                                selected = targetAttempts == attempts,
                                onClick = { targetAttempts = attempts },
                                label = {
                                    Text(
                                        attempts.toString(),
                                        fontWeight = if (targetAttempts == attempts) {
                                            FontWeight.Bold
                                        } else {
                                            FontWeight.Normal
                                        },
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                modifier = Modifier.weight(1f).heightIn(min = Spacing.xxxl),
                            )
                        }
                    }
                    Text(
                        text = pluralStringResource(
                            if (definition.id == ProtocolId.ASYMMETRY) {
                                R.plurals.camera_bilateral_series_before_recording
                            } else {
                                R.plurals.camera_series_before_recording
                            },
                            targetAttempts,
                            targetAttempts,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            } else {
                InfoBanner(
                    title = stringResource(R.string.common_coming_soon),
                    body = stringResource(R.string.protocol_unavailable_body),
                )
            }
            if (definition.id == ProtocolId.CMJ && onTryDemoJump != null) {
                OutlinedButton(
                    onClick = {
                        setupAthleteId?.let { athleteId ->
                            if (!startDispatched) {
                                startDispatched = true
                                onTryDemoJump(athleteId)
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
            Spacer(Modifier.height(8.dp))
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
    if (showFullGuide) {
        guidance?.let { guide ->
            JumpProtocolGuideSheet(definition.id, guide, side, markMovementStart) { showFullGuide = false }
        }
    }
    if (showManualDistanceDialog && definition.id == ProtocolId.HORIZONTAL && onManualHorizontalDistance != null) {
        HorizontalManualDistanceDialog(
            canConfirm = athleteSelected && !startDispatched,
            onDismiss = { showManualDistanceDialog = false },
            onConfirmDistanceMeters = { distance ->
                val athleteId = setupAthleteId ?: return@HorizontalManualDistanceDialog
                showManualDistanceDialog = false
                startDispatched = true
                onManualHorizontalDistance(distance, athleteId)
            },
        )
    }
}

@Composable
fun HorizontalManualDistanceDialog(
    canConfirm: Boolean,
    onDismiss: () -> Unit,
    onConfirmDistanceMeters: (Double) -> Unit,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val distanceQuantity = MeasurementQuantity.DISTANCE_M
    val distanceUnit = MeasurementFormatting.unit(distanceQuantity, unitSystem)
    var manualDistanceInput by rememberSaveable(stateSaver = UnitAwareNumericInputState.Saver) {
        mutableStateOf(UnitAwareNumericInputState.initial("", unitSystem))
    }
    LaunchedEffect(unitSystem) {
        manualDistanceInput = UnitAwareNumericInputState.rebase(manualDistanceInput, unitSystem, distanceQuantity, locale)
    }
    val manualText = manualDistanceInput.text
    val manualDistanceM = UnitAwareNumericInputState.canonical(
        manualDistanceInput,
        distanceQuantity,
        locale,
        unitSystem,
    )
    val manualInvalidSyntax = UnitAwareNumericInputState.hasInvalidCurrentValue(
        manualDistanceInput,
        distanceQuantity,
        locale,
    )
    val manualInRange = manualDistanceM != null &&
        manualDistanceM.isFinite() &&
        manualDistanceM in HorizontalJumpDraft.MIN_MANUAL_DISTANCE_M..HorizontalJumpDraft.MAX_MANUAL_DISTANCE_M
    val manualOutOfRange = manualText.isNotBlank() && !manualInvalidSyntax && !manualInRange
    val minLabel = MeasurementFormatting.format(
        HorizontalJumpDraft.MIN_MANUAL_DISTANCE_M,
        distanceQuantity,
        unitSystem,
        locale,
        decimals = 2,
    )
    val maxLabel = MeasurementFormatting.format(
        HorizontalJumpDraft.MAX_MANUAL_DISTANCE_M,
        distanceQuantity,
        unitSystem,
        locale,
        decimals = 2,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.horizontal_manual_entry_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(
                    stringResource(R.string.horizontal_manual_entry_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = manualText,
                    onValueChange = {
                        manualDistanceInput = UnitAwareNumericInputState.edited(
                            it,
                            unitSystem,
                            distanceQuantity,
                            locale,
                        )
                    },
                    label = { Text(stringResource(R.string.horizontal_manual_entry_label)) },
                    suffix = { Text(distanceUnit.symbol) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = manualDistanceInput.requiresReview || manualInvalidSyntax || manualOutOfRange,
                    supportingText = when {
                        manualDistanceInput.requiresReview -> { { Text(stringResource(R.string.unit_input_review_required)) } }
                        manualInvalidSyntax -> { { Text(stringResource(R.string.unit_input_invalid)) } }
                        manualOutOfRange -> {
                            { Text(stringResource(R.string.horizontal_manual_entry_error, minLabel, maxLabel)) }
                        }
                        else -> null
                    },
                    modifier = Modifier.fillMaxWidth().testTag("protocol-horizontal-manual-input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val distance = manualDistanceM ?: return@Button
                    onConfirmDistanceMeters(distance)
                },
                enabled = canConfirm &&
                    !manualDistanceInput.requiresReview && !manualInvalidSyntax && manualInRange,
            ) {
                Text(stringResource(R.string.common_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}

@Composable
private fun SideButton(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (selected) {
        FilledTonalButton(onClick = onClick, modifier = modifier.height(52.dp)) { Text(text) }
    } else {
        OutlinedButton(onClick = onClick, modifier = modifier.height(52.dp)) { Text(text) }
    }
}

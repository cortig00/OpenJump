package com.openjump.app.ui.encoder

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.encoder.EncoderSetup
import com.openjump.app.settings.EncoderSettings
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.UnitAwareNumericInputState
import com.openjump.app.ui.components.AthleteHeaderChip
import com.openjump.app.ui.components.TopBarInfoButton
import com.openjump.app.ui.components.AthleteSelector
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.components.OpenJumpIconBadge
import com.openjump.app.ui.components.OpenJumpTopAppBar
import com.openjump.app.ui.components.WeightPickerField
import com.openjump.app.ui.components.WeightRulerPreset
import com.openjump.app.ui.components.WeightRulerSheet
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.ui.titleResource
import com.openjump.app.video.DemoSampleVideo

private enum class EncoderHubTab { MEASURE, LVP }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EncoderSetupScreen(
    onBack: () -> Unit,
    onHowItWorks: () -> Unit,
    activeAthletes: List<com.openjump.app.data.AthleteEntity> = emptyList(),
    athletesLoading: Boolean = false,
    selectedAthleteId: Long? = null,
    onAthleteSelected: (Long) -> Unit,
    onImport: (Uri, EncoderSetup, Long) -> Unit,
    onRecord: (EncoderSetup, Long) -> Unit,
    onLive: ((EncoderSetup, Long) -> Unit)? = null,
    onTryDemoEncoder: ((Long) -> Unit)? = null,
    onEncoderSessionSelected: ((Long) -> Unit)? = null,
    initialExercise: EncoderExercise? = null,
    initialDefaultLoadsKg: Map<EncoderExercise, Double>? = null,
    onTryDemoPullUp: ((Long) -> Unit)? = null,
) {
    val context = LocalContext.current
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    // Read once for this setup visit, never overwrite a user's session edit on recomposition.
    val encoderSettings = remember(context) { EncoderSettings(context) }
    val defaultsKg = remember(encoderSettings, initialDefaultLoadsKg) {
        initialDefaultLoadsKg ?: EncoderExercise.entries.associateWith(encoderSettings::defaultLoadKg)
    }
    val resolvedInitialExercise = remember(encoderSettings, initialExercise) {
        initialExercise ?: encoderSettings.lastExercise
    }
    var exerciseName by rememberSaveable { mutableStateOf(resolvedInitialExercise.name) }
    fun selectExercise(picked: EncoderExercise) {
        exerciseName = picked.name
        if (initialExercise == null) {
            encoderSettings.lastExercise = picked
        }
    }
    var loadDrafts by rememberSaveable(stateSaver = EncoderLoadDrafts.Saver) {
        mutableStateOf(EncoderLoadDrafts.initial(defaultsKg, unitSystem, locale))
    }
    var setupAthleteId by rememberSaveable(selectedAthleteId) { mutableStateOf(selectedAthleteId) }
    // Blocks repeated taps only while this setup destination is actively composed.
    // Returning from Camera/Mark creates a fresh unlocked setup state.
    var startDispatched by remember { mutableStateOf(false) }
    LaunchedEffect(selectedAthleteId, activeAthletes) {
        if (activeAthletes.none { it.id == setupAthleteId }) {
            setupAthleteId = selectedAthleteId?.takeIf { id -> activeAthletes.any { it.id == id } }
        }
    }
    val exercise = EncoderExercise.valueOf(exerciseName)
    val loadQuantity = MeasurementQuantity.MASS_KG
    LaunchedEffect(unitSystem) {
        loadDrafts = loadDrafts.rebase(unitSystem, locale)
    }
    val loadInput = loadDrafts.input(exercise)
    val loadText = loadInput.text
    val loadUnit = MeasurementFormatting.unit(loadQuantity, unitSystem)
    val load = UnitAwareNumericInputState.canonical(loadInput, loadQuantity, locale, unitSystem)
    val loadInvalid = UnitAwareNumericInputState.hasInvalidCurrentValue(loadInput, loadQuantity, locale)
    val valid = !loadInvalid && load != null && load.isFinite() && load >= 0.0
    val setup = remember(exercise, load) { load?.takeIf { valid }?.let { EncoderSetup(exercise, it) } }
    val athleteSelected = setupAthleteId == selectedAthleteId && activeAthletes.any { it.id == setupAthleteId }
    // Navigation supplies the current encoder/setup NavBackStackEntry as the ViewModelStoreOwner:
    // it survives activity configuration recreation and clears when this destination is popped.
    val importViewModel: EncoderImportHandoffViewModel = viewModel(factory = EncoderImportHandoffViewModel.Factory)
    val handoffState by importViewModel.state.collectAsStateWithLifecycle()
    val currentOnImport = rememberUpdatedState(onImport)
    var pickedExerciseName by rememberSaveable { mutableStateOf<String?>(null) }
    var pickedLoadKg by rememberSaveable { mutableStateOf<Double?>(null) }
    var pickedAthleteId by rememberSaveable { mutableStateOf<Long?>(null) }
    var pickedRequestId by rememberSaveable { mutableStateOf<Long?>(null) }
    var nextRequestId by rememberSaveable { mutableStateOf(0L) }
    val pickerRequestPending = pickedRequestId != null
    val canStart = setup != null && athleteSelected && !startDispatched && !pickerRequestPending &&
        handoffState is EncoderImportHandoffState.Idle
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val pendingRequestId = pickedRequestId
        val request = if (uri != null && pendingRequestId != null) {
            runCatching {
                EncoderImportRequest(
                    requestId = pendingRequestId,
                    uri = uri.toString(),
                    exerciseName = checkNotNull(pickedExerciseName),
                    loadKg = checkNotNull(pickedLoadKg),
                    athleteId = checkNotNull(pickedAthleteId),
                ).also {
                    EncoderExercise.valueOf(it.exerciseName)
                    require(it.loadKg.isFinite() && it.loadKg >= 0.0 && it.athleteId > 0L)
                }
            }.getOrNull()
        } else null
        // Transfer synchronously before clearing the saveable capture. The production resolver ignores
        // duplicate callbacks with no outstanding picker request and only submits captured valid data.
        val disposition = resolveEncoderPickerCallback(
            pendingRequestId = pendingRequestId,
            uri = uri?.toString(),
            request = request,
            submit = importViewModel::acceptPickerResult,
        )
        when (disposition) {
            EncoderPickerCallbackDisposition.Ignore -> Unit
            EncoderPickerCallbackDisposition.Cancel -> {
                importViewModel.abandonPendingImport(pendingRequestId)
                pickedExerciseName = null
                pickedLoadKg = null
                pickedAthleteId = null
                pickedRequestId = null
                startDispatched = false
            }
            EncoderPickerCallbackDisposition.Accepted,
            EncoderPickerCallbackDisposition.Rejected -> {
                pickedExerciseName = null
                pickedLoadKg = null
                pickedAthleteId = null
                pickedRequestId = null
                startDispatched = checkNotNull(disposition.startDispatchedAfterCallback)
            }
        }
    }
    LaunchedEffect(handoffState) {
        val ready = handoffState as? EncoderImportHandoffState.Ready ?: return@LaunchedEffect
        currentOnImport.value(
            Uri.parse(ready.request.uri),
            EncoderSetup(EncoderExercise.valueOf(ready.request.exerciseName), ready.request.loadKg),
            ready.request.athleteId,
        )
        // AppNav's current callback attaches AppSession synchronously; only then may the lease close.
        importViewModel.acknowledge(ready.request.requestId)
        startDispatched = false
    }

    var showExercisePicker by rememberSaveable { mutableStateOf(false) }
    var showScaleReference by rememberSaveable { mutableStateOf(false) }
    var showLoadRuler by rememberSaveable { mutableStateOf(false) }
    var showLvpMethodology by rememberSaveable { mutableStateOf(false) }
    var activeTabName by rememberSaveable { mutableStateOf(EncoderHubTab.MEASURE.name) }
    val showLvpTab = onEncoderSessionSelected != null
    val activeTab = if (showLvpTab) EncoderHubTab.valueOf(activeTabName) else EncoderHubTab.MEASURE

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            OpenJumpTopAppBar(
                title = stringResource(R.string.encoder_setup_title),
                compactTitle = true,
                onNavigationClick = {
                    importViewModel.abandonPendingImport()
                    startDispatched = false
                    onBack()
                },
                navigationContentDescription = stringResource(R.string.common_back),
                actions = {
                    if (activeTab == EncoderHubTab.LVP) {
                        TopBarInfoButton(
                            onClick = { showLvpMethodology = true },
                            modifier = Modifier.testTag("lvp-info"),
                            contentDescription = stringResource(R.string.lvp_methodology_title),
                        )
                    } else {
                        TopBarInfoButton(
                            modifier = Modifier.testTag("encoder-open-guide"),
                            onClick = {
                                importViewModel.abandonPendingImport()
                                startDispatched = false
                                onHowItWorks()
                            },
                            contentDescription = stringResource(R.string.visual_guide_show),
                        )
                    }
                    AthleteHeaderChip(
                        athletes = activeAthletes,
                        selectedAthleteId = setupAthleteId,
                        loading = athletesLoading,
                        modifier = Modifier.testTag("encoder-setup-athlete"),
                        onAthleteSelected = {
                            setupAthleteId = it
                            onAthleteSelected(it)
                        },
                    )
                },
            )
        },
        bottomBar = {
            if (activeTab == EncoderHubTab.MEASURE) {
                Surface(
                    modifier = Modifier.fillMaxWidth().imePadding()
                        .testTag("encoder-setup-footer"),
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        Column(
                            modifier = Modifier.padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.sm),
                            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                        if (!athleteSelected && !athletesLoading && !startDispatched) {
                            Text(
                                text = stringResource(R.string.athlete_selector_select),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(bottom = 2.dp),
                            )
                        }
                        Button(
                            onClick = {
                                setup?.let { setupValue -> setupAthleteId?.let {
                                    startDispatched = true
                                    onRecord(setupValue, it)
                                } }
                            },
                            enabled = canStart,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("encoder-setup-record"),
                        ) { Text(stringResource(R.string.common_record_camera)) }
                        if (onLive != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        setup?.let { setupValue -> setupAthleteId?.let {
                                            startDispatched = true
                                            onLive(setupValue, it)
                                        } }
                                    },
                                    enabled = canStart,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 52.dp)
                                        .testTag("encoder-setup-live"),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_live_sensors),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.encoder_live_action),
                                        modifier = Modifier.padding(start = 6.dp),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        val importSetup = setup
                                        val importAthleteId = setupAthleteId
                                        if (!startDispatched && athleteSelected && importSetup != null && importAthleteId != null) {
                                            // Save only primitive request inputs so picker return cannot redirect an
                                            // import to setup values edited while the external activity was open.
                                            nextRequestId += 1L
                                            pickedRequestId = nextRequestId
                                            pickedExerciseName = importSetup.exercise.name
                                            pickedLoadKg = importSetup.loadKg
                                            pickedAthleteId = importAthleteId
                                            startDispatched = true
                                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                                        }
                                    },
                                    enabled = canStart,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 52.dp)
                                        .testTag("encoder-setup-import"),
                                ) {
                                    Text(
                                        text = stringResource(R.string.common_import_video),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    val importSetup = setup
                                    val importAthleteId = setupAthleteId
                                    if (!startDispatched && athleteSelected && importSetup != null && importAthleteId != null) {
                                        // Save only primitive request inputs so picker return cannot redirect an
                                        // import to setup values edited while the external activity was open.
                                        nextRequestId += 1L
                                        pickedRequestId = nextRequestId
                                        pickedExerciseName = importSetup.exercise.name
                                        pickedLoadKg = importSetup.loadKg
                                        pickedAthleteId = importAthleteId
                                        startDispatched = true
                                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                                    }
                                },
                                enabled = canStart,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("encoder-setup-import"),
                            ) { Text(stringResource(R.string.common_import_video)) }
                        }
                    }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (showLvpTab) {
                EncoderHubTabSelector(
                    selected = activeTab,
                    onSelected = { activeTabName = it.name },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.screenHorizontal)
                        .padding(top = Spacing.sm, bottom = Spacing.xs),
                )
            }
            if (activeTab == EncoderHubTab.MEASURE) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .testTag("encoder-setup-content")
                        .padding(horizontal = Spacing.screenHorizontal)
                        .padding(top = Spacing.md, bottom = Spacing.xl),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    Surface(
                        onClick = { showExercisePicker = true },
                        modifier = Modifier.fillMaxWidth().testTag("encoder-setup-exercise"),
                        shape = ShapeTokens.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Row(
                            modifier = Modifier.heightIn(min = 64.dp).padding(Spacing.md),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                        ) {
                            OpenJumpIconBadge(
                                icon = R.drawable.ic_encoder,
                                size = 38.dp,
                                iconSize = 20.dp,
                            )
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                Text(stringResource(R.string.encoder_exercise), style = OpenJumpTypes.Label,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(stringResource(exercise.titleResource()), style = MaterialTheme.typography.titleMedium)
                            }
                            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    WeightPickerField(
                        label = stringResource(R.string.encoder_total_load),
                        valueText = loadText,
                        unitSymbol = loadUnit.symbol,
                        onClick = { showLoadRuler = true },
                        supportingText = when {
                            loadInput.requiresReview -> stringResource(R.string.unit_input_review_required)
                            loadInvalid -> stringResource(R.string.unit_input_invalid)
                            exercise == EncoderExercise.PULL_UP -> stringResource(
                                R.string.encoder_load_help,
                                MeasurementFormatting.format(0.0, loadQuantity, unitSystem, locale),
                            )
                            else -> stringResource(R.string.encoder_load_help_loaded)
                        },
                        isError = loadInput.requiresReview || (loadText.isNotBlank() && !valid),
                        modifier = Modifier.testTag("encoder-setup-load"),
                    )
                    Surface(
                        onClick = { showScaleReference = true },
                        modifier = Modifier.fillMaxWidth().testTag("encoder-setup-scale-reference"),
                        shape = ShapeTokens.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Row(
                            modifier = Modifier.heightIn(min = 56.dp).padding(Spacing.md),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(painterResource(R.drawable.ic_units), contentDescription = null,
                                modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(stringResource(R.string.encoder_scale_reference_title), Modifier.weight(1f),
                                style = MaterialTheme.typography.titleMedium)
                            Icon(painterResource(R.drawable.ic_info), contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    val pullUpDemo = exercise == EncoderExercise.PULL_UP && onTryDemoPullUp != null
                    val tryDemo = if (pullUpDemo) onTryDemoPullUp else onTryDemoEncoder
                    if (tryDemo != null) {
                        OutlinedButton(
                            onClick = {
                                setupAthleteId?.let { athleteId ->
                                    if (!startDispatched) {
                                        tryDemo(athleteId)
                                    }
                                }
                            },
                            enabled = athleteSelected && !startDispatched,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("encoder-setup-demo"),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_encoder),
                                contentDescription = null,
                            )
                            Text(
                                stringResource(if (pullUpDemo) R.string.home_try_sample_video else R.string.encoder_try_sample_video),
                                modifier = Modifier.padding(start = Spacing.sm),
                            )
                        }
                        if (pullUpDemo) {
                            Text(
                                text = pullUpExampleHint(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    EncoderInfoNote(
                        title = stringResource(R.string.labs_live_warning_title),
                        body = stringResource(R.string.labs_live_warning_body),
                        warning = false,
                    )
                }
            } else {
                val activeId = setupAthleteId?.takeIf { athleteSelected }
                if (activeId != null && onEncoderSessionSelected != null) {
                    LoadVelocityProfileContent(
                        athleteId = activeId,
                        exercise = exercise,
                        onExerciseSelected = { selectExercise(it) },
                        onEncoderSessionSelected = onEncoderSessionSelected,
                        onRecordNewLoad = { picked ->
                            selectExercise(picked)
                            activeTabName = EncoderHubTab.MEASURE.name
                        },
                        showAthleteHeader = false,
                        topSlot = null,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.md),
                        verticalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        AthleteSelector(
                            athletes = activeAthletes,
                            selectedAthleteId = setupAthleteId,
                            loading = athletesLoading,
                            compact = true,
                            softSurface = true,
                            onAthleteSelected = {
                                setupAthleteId = it
                                onAthleteSelected(it)
                            },
                        )
                    }
                }
            }
        }
    }
    if (showLvpMethodology) {
        LvpMethodologyDialog(
            exercise = exercise,
            unitProfile = unitSystem,
            locale = locale,
            onDismiss = { showLvpMethodology = false },
        )
    }
    if (showExercisePicker) {
        EncoderExercisePicker(
            exercise = exercise,
            onDismiss = { showExercisePicker = false },
            onSelected = { selectExercise(it); showExercisePicker = false },
        )
    }
    if (showLoadRuler) {
        WeightRulerSheet(
            title = stringResource(R.string.encoder_total_load),
            initialCanonicalKg = load,
            unitProfile = unitSystem,
            preset = WeightRulerPreset.BARBELL_LOAD,
            onDismiss = { showLoadRuler = false },
            onConfirmCanonicalKg = { canonicalKg ->
                loadDrafts = loadDrafts.setCanonical(exercise, canonicalKg, unitSystem, locale)
                showLoadRuler = false
            },
        )
    }
    if (showScaleReference) {
        AlertDialog(
            onDismissRequest = { showScaleReference = false },
            icon = { Icon(painterResource(R.drawable.ic_units), contentDescription = null) },
            iconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = { Text(stringResource(R.string.encoder_scale_reference_title)) },
            text = { Text(stringResource(R.string.encoder_scale_reference_body)) },
            confirmButton = {
                TextButton(onClick = { showScaleReference = false }) {
                    Text(stringResource(R.string.common_back))
                }
            },
        )
    }
}

@Composable
private fun EncoderHubTabSelector(
    selected: EncoderHubTab,
    onSelected: (EncoderHubTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = ShapeTokens.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            EncoderHubTab.entries.forEach { tab ->
                val isSelected = tab == selected
                val label = stringResource(
                    if (tab == EncoderHubTab.MEASURE) R.string.encoder_tab_measure else R.string.encoder_tab_lvp,
                )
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
                            role = Role.Tab,
                            onClick = { onSelected(tab) },
                        )
                        .testTag("encoder-hub-tab-${tab.name.lowercase()}")
                        .padding(horizontal = Spacing.sm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EncoderExercisePicker(
    exercise: EncoderExercise,
    onDismiss: () -> Unit,
    onSelected: (EncoderExercise) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Text(
                stringResource(R.string.encoder_exercise),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.sm)
                    .semantics { heading() },
            )
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                items(EncoderExercise.entries, key = { it.name }) { option ->
                    ListItem(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)
                            .selectable(selected = option == exercise, role = Role.RadioButton,
                                onClick = { onSelected(option) })
                            .testTag("encoder-exercise-${option.name.lowercase()}"),
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        leadingContent = { RadioButton(selected = option == exercise, onClick = null) },
                        headlineContent = { Text(stringResource(option.titleResource())) },
                    )
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    }
}

@Composable
internal fun pullUpExampleHint(): String {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    return stringResource(
        R.string.encoder_pullup_sample_hint,
        MeasurementFormatting.format(
            DemoSampleVideo.BELT_PIN_DISTANCE_CM, MeasurementQuantity.SHORT_LENGTH_CM,
            unitSystem, locale, decimals = 2,
        ),
        MeasurementFormatting.format(
            DemoSampleVideo.EncoderExample.PULL_UP.setup.loadKg, MeasurementQuantity.MASS_KG,
            unitSystem, locale,
        ),
    )
}

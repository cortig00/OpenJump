package com.openjump.app.ui.testing

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.openjump.app.OpenJumpApp
import com.openjump.app.R
import com.openjump.app.data.GroupEntity
import com.openjump.app.data.TestingFamily
import com.openjump.app.data.TestingParticipantProgress
import com.openjump.app.data.TestingRepository
import com.openjump.app.data.TestingSessionEntity
import com.openjump.app.data.TestingStatus
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.protocol.MeasurementSide
import com.openjump.app.protocol.ProtocolCatalog
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.protocol.SetupField
import com.openjump.app.settings.EncoderSettings
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.UnitAwareNumericInputState
import com.openjump.app.ui.components.DropHeightRulerSheet
import com.openjump.app.ui.components.EmptyState
import com.openjump.app.ui.components.PlateDiameterRulerSheet
import com.openjump.app.ui.components.WeightPickerField
import com.openjump.app.ui.components.WeightRulerPreset
import com.openjump.app.ui.components.WeightRulerSheet
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.components.OpenJumpTopAppBar
import com.openjump.app.ui.components.DiscardConfirmDialog
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.ui.titleResource
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class TestingViewModel(private val repository: TestingRepository, private val groupsRepository: com.openjump.app.data.GroupRepository) : ViewModel() {
    val sessions: StateFlow<List<TestingSessionEntity>> = repository.recent().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val groups: StateFlow<List<GroupEntity>> = groupsRepository.active().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun create(
        groupId: Long?, family: TestingFamily, protocolId: String?, exercise: String?, side: String?,
        dropHeightCm: Double?, loadKg: Double?, plateDiameterCm: Double?, target: Int,
        onCreated: (Long) -> Unit,
    ) = viewModelScope.launch {
        val id = repository.create(groupId, family, protocolId, exercise, side, dropHeightCm, loadKg, plateDiameterCm, target)
        onCreated(id)
    }
    suspend fun detail(id: Long) = repository.detail(id)
    suspend fun progress(id: Long) = repository.progress(id)
    fun next(id: Long, onSelected: (Long?) -> Unit) = viewModelScope.launch { onSelected(repository.next(id)?.athleteId) }
    fun back(id: Long, onSelected: (Long?) -> Unit) = viewModelScope.launch { onSelected(repository.back(id)?.athleteId) }
    fun skip(id: Long, athleteId: Long, onSelected: (Long?) -> Unit) = viewModelScope.launch { onSelected(repository.skip(id, athleteId)?.athleteId) }
    fun setCurrent(id: Long, ordinal: Int, onDone: () -> Unit = {}) = viewModelScope.launch { repository.setCurrentParticipant(id, ordinal); onDone() }
    fun complete(id: Long, onDone: () -> Unit = {}) = viewModelScope.launch { repository.complete(id); onDone() }
    fun cancel(id: Long, onDone: () -> Unit = {}) = viewModelScope.launch { repository.cancel(id); onDone() }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as OpenJumpApp
                TestingViewModel(app.testingRepository, app.groupRepository)
            }
        }
    }
}

@Composable
fun TestingScreen(
    viewModel: TestingViewModel,
    groupId: Long? = null,
    onBack: () -> Unit,
    onSessionSelected: (Long) -> Unit,
) {
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val defaultPlate = remember { EncoderSettings(context).defaultPlateDiameterCm }
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val shortLengthUnit = MeasurementFormatting.unit(MeasurementQuantity.SHORT_LENGTH_CM, unitSystem)
    val massUnit = MeasurementFormatting.unit(MeasurementQuantity.MASS_KG, unitSystem)
    var selectedGroupId by remember(groupId) { mutableStateOf(groupId) }
    var family by remember { mutableStateOf(TestingFamily.JUMP) }
    var protocolName by remember { mutableStateOf(ProtocolId.CMJ.storageKey) }
    var sideName by remember { mutableStateOf<String?>(null) }
    var dropInput by rememberSaveable(stateSaver = UnitAwareNumericInputState.Saver) {
        mutableStateOf(UnitAwareNumericInputState.initial("", unitSystem))
    }
    var exerciseName by remember { mutableStateOf(EncoderExercise.BENCH_PRESS.name) }
    var showDropRuler by rememberSaveable { mutableStateOf(false) }
    var showLoadRuler by rememberSaveable { mutableStateOf(false) }
    var showPlateRuler by rememberSaveable { mutableStateOf(false) }
    var loadInput by rememberSaveable(stateSaver = UnitAwareNumericInputState.Saver) {
        mutableStateOf(UnitAwareNumericInputState.initial("", unitSystem))
    }
    val defaultPlateText = MeasurementFormatting.formatInputValue(
        defaultPlate,
        MeasurementQuantity.SHORT_LENGTH_CM,
        unitSystem,
        locale,
    )
    var plateInput by rememberSaveable(stateSaver = UnitAwareNumericInputState.Saver) {
        mutableStateOf(UnitAwareNumericInputState.initial(defaultPlateText, unitSystem, defaultPlate))
    }
    LaunchedEffect(unitSystem) {
        dropInput = UnitAwareNumericInputState.rebase(dropInput, unitSystem, MeasurementQuantity.SHORT_LENGTH_CM, locale)
        loadInput = UnitAwareNumericInputState.rebase(loadInput, unitSystem, MeasurementQuantity.MASS_KG, locale)
        plateInput = UnitAwareNumericInputState.rebase(plateInput, unitSystem, MeasurementQuantity.SHORT_LENGTH_CM, locale)
    }
    val dropText = dropInput.text
    val loadText = loadInput.text
    val plateText = plateInput.text
    var targetText by remember { mutableStateOf("1") }
    val protocol = ProtocolCatalog.find(protocolName)
    val selectedExercise = EncoderExercise.valueOf(exerciseName)
    val target = targetText.toIntOrNull()
    val drop = UnitAwareNumericInputState.canonical(dropInput, MeasurementQuantity.SHORT_LENGTH_CM, locale, unitSystem)
    val load = UnitAwareNumericInputState.canonical(loadInput, MeasurementQuantity.MASS_KG, locale, unitSystem)
    val plate = UnitAwareNumericInputState.canonical(plateInput, MeasurementQuantity.SHORT_LENGTH_CM, locale, unitSystem)
    val dropInvalid = UnitAwareNumericInputState.hasInvalidCurrentValue(dropInput, MeasurementQuantity.SHORT_LENGTH_CM, locale)
    val loadInvalid = UnitAwareNumericInputState.hasInvalidCurrentValue(loadInput, MeasurementQuantity.MASS_KG, locale)
    val plateInvalid = UnitAwareNumericInputState.hasInvalidCurrentValue(plateInput, MeasurementQuantity.SHORT_LENGTH_CM, locale)
    val validConfig = selectedGroupId != null && target != null && target >= 1 && when (family) {
        TestingFamily.JUMP -> protocol != null && ProtocolCatalog.validateSetup(protocol, com.openjump.app.protocol.ProtocolSetup(MeasurementSide.fromStorageKey(sideName), drop)) == null
        TestingFamily.ENCODER -> load != null && load.isFinite() && load >= 0.0 &&
            plate != null && EncoderSettings.isValidPlateDiameterCm(plate)
    }
    if (showDropRuler) {
        DropHeightRulerSheet(
            title = stringResource(R.string.protocol_drop_height),
            initialCanonicalCm = drop,
            unitProfile = unitSystem,
            onDismiss = { showDropRuler = false },
            onConfirmCanonicalCm = { canonicalCm ->
                val formatted = MeasurementFormatting.formatInputValue(
                    canonicalCm,
                    MeasurementQuantity.SHORT_LENGTH_CM,
                    unitSystem,
                    locale,
                    maximumDecimals = 2,
                )
                dropInput = UnitAwareNumericInputState.initial(formatted, unitSystem, canonicalCm)
                showDropRuler = false
            },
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
                val formatted = MeasurementFormatting.formatInputValue(
                    canonicalKg,
                    MeasurementQuantity.MASS_KG,
                    unitSystem,
                    locale,
                    maximumDecimals = 2,
                )
                loadInput = UnitAwareNumericInputState.initial(formatted, unitSystem, canonicalKg)
                showLoadRuler = false
            },
        )
    }

    if (showPlateRuler) {
        PlateDiameterRulerSheet(
            title = stringResource(R.string.settings_plate_label),
            initialCanonicalCm = plate,
            unitProfile = unitSystem,
            onDismiss = { showPlateRuler = false },
            onConfirmCanonicalCm = { canonicalCm ->
                val formatted = MeasurementFormatting.formatInputValue(
                    canonicalCm,
                    MeasurementQuantity.SHORT_LENGTH_CM,
                    unitSystem,
                    locale,
                    maximumDecimals = 2,
                )
                plateInput = UnitAwareNumericInputState.initial(formatted, unitSystem, canonicalCm)
                showPlateRuler = false
            },
        )
    }

    Scaffold(topBar = {
        OpenJumpTopAppBar(
            title = stringResource(R.string.testing_title),
            onNavigationClick = onBack,
            navigationContentDescription = stringResource(R.string.common_back),
            iconBadge = R.drawable.ic_testing,
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = Spacing.screenHorizontal).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Text(stringResource(R.string.testing_group), style = OpenJumpTypes.SectionTitle)
            if (groups.isEmpty()) Text(stringResource(R.string.testing_no_groups))
            else LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                items(groups, key = { it.id }) { group ->
                    FilterChip(selectedGroupId == group.id, { selectedGroupId = group.id }, label = { Text(group.name) })
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                FilterChip(
                    selected = family == TestingFamily.JUMP,
                    onClick = { family = TestingFamily.JUMP },
                    label = { Text(stringResource(R.string.testing_jump)) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                )
                FilterChip(
                    selected = family == TestingFamily.ENCODER,
                    onClick = { family = TestingFamily.ENCODER },
                    label = {
                        Text(stringResource(R.string.testing_encoder))
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                )
            }
            if (family == TestingFamily.JUMP) {
                Text(stringResource(R.string.testing_protocol), style = OpenJumpTypes.SectionTitle)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    items(ProtocolCatalog.available.filterNot { it.id == ProtocolId.ASYMMETRY }, key = { it.id.storageKey }) { definition ->
                        FilterChip(protocolName == definition.id.storageKey, { protocolName = definition.id.storageKey }, label = { Text(stringResource(definition.id.titleResource())) })
                    }
                }
                if (protocol?.requiredSetup?.contains(SetupField.SIDE) == true) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        FilterChip(sideName == MeasurementSide.LEFT.storageKey, { sideName = MeasurementSide.LEFT.storageKey }, label = { Text(stringResource(R.string.protocol_side_left)) })
                        FilterChip(sideName == MeasurementSide.RIGHT.storageKey, { sideName = MeasurementSide.RIGHT.storageKey }, label = { Text(stringResource(R.string.protocol_side_right)) })
                    }
                }
                if (protocol?.requiredSetup?.contains(SetupField.DROP_HEIGHT_CM) == true) {
                    WeightPickerField(
                        label = stringResource(R.string.protocol_drop_height),
                        valueText = dropText,
                        unitSymbol = shortLengthUnit.symbol,
                        onClick = { showDropRuler = true },
                        supportingText = when {
                            dropInput.requiresReview -> stringResource(R.string.unit_input_review_required)
                            dropInvalid -> stringResource(R.string.unit_input_invalid)
                            dropText.isBlank() -> stringResource(R.string.protocol_drop_height_required)
                            drop == null || !drop.isFinite() || drop <= 0.0 -> stringResource(R.string.protocol_drop_height_error)
                            else -> null
                        },
                        isError = dropInput.requiresReview || dropInvalid || dropText.isNotBlank() && (drop == null || drop <= 0.0),
                        modifier = Modifier.testTag("testing-drop-height-picker"),
                    )
                }
            } else {
                Text(stringResource(R.string.testing_exercise), style = OpenJumpTypes.SectionTitle)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    items(EncoderExercise.entries, key = { it.name }) { exercise ->
                        FilterChip(exerciseName == exercise.name, { exerciseName = exercise.name }, label = { Text(stringResource(exercise.titleResource())) })
                    }
                }
                WeightPickerField(
                    label = stringResource(R.string.encoder_total_load),
                    valueText = loadText,
                    unitSymbol = massUnit.symbol,
                    onClick = { showLoadRuler = true },
                    supportingText = when {
                        loadInput.requiresReview -> stringResource(R.string.unit_input_review_required)
                        loadInvalid -> stringResource(R.string.unit_input_invalid)
                        else -> null
                    },
                    isError = loadInput.requiresReview || loadInvalid || (loadText.isNotBlank() && (load == null || load < 0.0)),
                    modifier = Modifier.testTag("testing-load-picker"),
                )
                WeightPickerField(
                    label = stringResource(R.string.settings_plate_label),
                    valueText = plateText,
                    unitSymbol = shortLengthUnit.symbol,
                    onClick = { showPlateRuler = true },
                    supportingText = when {
                        plateInput.requiresReview -> stringResource(R.string.unit_input_review_required)
                        plateInvalid -> stringResource(R.string.unit_input_invalid)
                        else -> null
                    },
                    isError = plateInput.requiresReview || plateInvalid || (plateText.isNotBlank() && (plate == null || !EncoderSettings.isValidPlateDiameterCm(plate))),
                    modifier = Modifier.testTag("testing-plate-picker"),
                )
            }
            OutlinedTextField(targetText, { targetText = it.filter(Char::isDigit) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.testing_target_attempts)) }, singleLine = true)
            Button(onClick = {
                viewModel.create(selectedGroupId, family, protocolName.takeIf { family == TestingFamily.JUMP }, exerciseName.takeIf { family == TestingFamily.ENCODER }, sideName.takeIf { family == TestingFamily.JUMP }, drop.takeIf { family == TestingFamily.JUMP }, load.takeIf { family == TestingFamily.ENCODER }, plate.takeIf { family == TestingFamily.ENCODER }, target ?: 0, onSessionSelected)
            }, enabled = validConfig, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.testing_create)) }
            if (!validConfig) {
                // Con el CTA deshabilitado se explica qué falta. Ver F-007.
                val requirement = when {
                    selectedGroupId == null -> stringResource(R.string.testing_requires_group)
                    target == null || target < 1 -> stringResource(R.string.testing_requires_attempts)
                    family == TestingFamily.JUMP -> stringResource(R.string.testing_requires_protocol)
                    else -> stringResource(R.string.testing_requires_encoder)
                }
                Text(
                    text = requirement,
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(stringResource(R.string.testing_recent), style = OpenJumpTypes.SectionTitle)
            if (sessions.isEmpty()) EmptyState(stringResource(R.string.testing_title), stringResource(R.string.testing_empty), Modifier.fillMaxWidth())
            else Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                sessions.forEach { session ->
                    val encoderSession = session.family == TestingFamily.ENCODER.name
                    ListItem(
                        modifier = Modifier.fillMaxWidth().clickable {
                            onSessionSelected(session.id)
                        },
                        headlineContent = { Text(session.groupNameSnapshot ?: stringResource(R.string.testing_group)) },
                        supportingContent = {
                            Text(
                                listOf(
                                    if (encoderSession) stringResource(R.string.testing_encoder) else stringResource(R.string.testing_jump),
                                    testingStatusLabel(session.status),
                                ).joinToString(" · "),
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun testingStatusLabel(status: String): String = when (status) {
    TestingStatus.ACTIVE.name -> stringResource(R.string.testing_status_active)
    TestingStatus.COMPLETED.name -> stringResource(R.string.testing_status_completed)
    TestingStatus.CANCELLED.name -> stringResource(R.string.testing_status_cancelled)
    else -> stringResource(R.string.common_value_unavailable)
}

@Composable
fun TestingRunnerScreen(
    sessionId: Long,
    viewModel: TestingViewModel,
    onBack: () -> Unit,
    onMeasure: (TestingSessionEntity, TestingParticipantProgress, Set<Long>) -> Unit,
) {
    var detail by remember(sessionId) { mutableStateOf<com.openjump.app.data.TestingSessionWithParticipants?>(null) }
    var loaded by remember(sessionId) { mutableStateOf(false) }
    var progress by remember(sessionId) { mutableStateOf<List<TestingParticipantProgress>>(emptyList()) }
    var refresh by remember(sessionId) { mutableIntStateOf(0) }
    var showOverflowMenu by remember(sessionId) { mutableStateOf(false) }
    var confirmCancel by remember(sessionId) { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, sessionId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(sessionId, refresh) {
        detail = viewModel.detail(sessionId)
        progress = viewModel.progress(sessionId)
        loaded = true
    }
    if (!loaded) {
        Scaffold(topBar = { OpenJumpTopAppBar(stringResource(R.string.testing_title), onBack, stringResource(R.string.common_back)) }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        return
    }
    val session = detail?.session
    if (session == null) {
        Scaffold(topBar = { OpenJumpTopAppBar(stringResource(R.string.testing_title), onBack, stringResource(R.string.common_back)) }) { padding ->
            EmptyState(
                stringResource(R.string.testing_title),
                stringResource(R.string.error_invalid_measurement),
                Modifier.fillMaxSize().padding(padding),
            )
        }
        return
    }
    val current = progress.firstOrNull { it.participant.ordinal == session.currentOrdinal } ?: progress.firstOrNull()
    val isActive = session.status == TestingStatus.ACTIVE.name
    val nextEnabled = isActive && current != null && progress.any {
        it.participant.ordinal > current.participant.ordinal && !it.isOmitted && !it.isComplete
    }
    val backEnabled = isActive && current != null && progress.any {
        it.participant.ordinal < current.participant.ordinal
    }
    Scaffold(
        topBar = {
            OpenJumpTopAppBar(
                title = session.groupNameSnapshot ?: stringResource(R.string.testing_title),
                onNavigationClick = onBack,
                navigationContentDescription = stringResource(R.string.common_back),
                actions = {
                    if (isActive) {
                        Box {
                            val moreDescription = stringResource(R.string.encoder_reference_more_options)
                            IconButton(
                                onClick = { showOverflowMenu = true },
                                modifier = Modifier.semantics { contentDescription = moreDescription },
                            ) {
                                val color = LocalContentColor.current
                                Canvas(modifier = Modifier.size(20.dp)) {
                                    val radius = 2.dp.toPx()
                                    val cx = size.width / 2f
                                    val cy = size.height / 2f
                                    val step = 6.dp.toPx()
                                    drawCircle(color = color, radius = radius, center = Offset(cx, cy - step))
                                    drawCircle(color = color, radius = radius, center = Offset(cx, cy))
                                    drawCircle(color = color, radius = radius, center = Offset(cx, cy + step))
                                }
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.testing_completed)) },
                                    onClick = {
                                        showOverflowMenu = false
                                        viewModel.complete(sessionId) { onBack() }
                                    },
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            stringResource(R.string.testing_cancel),
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        confirmCancel = true
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (isActive) {
                Surface(modifier = Modifier.fillMaxWidth(), tonalElevation = 3.dp) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.sm),
                            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                OutlinedButton(
                                    onClick = { viewModel.back(sessionId) { refresh++ } },
                                    enabled = backEnabled,
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                ) { Text(stringResource(R.string.testing_previous)) }
                                OutlinedButton(
                                    onClick = { current?.let { viewModel.skip(sessionId, it.participant.athleteId) { refresh++ } } },
                                    enabled = isActive && current != null && !current.isOmitted,
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                ) { Text(stringResource(R.string.testing_skip)) }
                                OutlinedButton(
                                    onClick = { viewModel.next(sessionId) { refresh++ } },
                                    enabled = nextEnabled,
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                ) { Text(stringResource(R.string.testing_next)) }
                            }
                            Button(
                                onClick = {
                                    current?.let {
                                        onMeasure(
                                            session,
                                            it,
                                            progress.filter { row -> !row.isOmitted && !row.isComplete }
                                                .map { row -> row.participant.athleteId }
                                                .toSet(),
                                        )
                                    }
                                },
                                enabled = isActive && current != null && !current.isComplete && !current.isOmitted,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            ) { Text(stringResource(R.string.testing_measure)) }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = Spacing.screenHorizontal), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Text(current?.let { stringResource(R.string.testing_current, it.athleteName) } ?: stringResource(R.string.testing_no_current), style = OpenJumpTypes.ScreenTitle)
            Text(stringResource(R.string.testing_runner_progress, current?.completedAttempts ?: 0, session.targetAttempts))
            Text(testingStatusLabel(session.status))
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                items(progress, key = { it.participant.athleteId }) { item ->
                    val label = when { item.isOmitted -> stringResource(R.string.testing_omitted); item.isComplete -> stringResource(R.string.testing_done); else -> stringResource(R.string.testing_pending) }
                    ListItem(modifier = Modifier.fillMaxWidth().clickable(enabled = isActive) { viewModel.setCurrent(sessionId, item.participant.ordinal) { refresh++ } }, headlineContent = { Text(item.athleteName) }, supportingContent = { Text("${item.completedAttempts}/${item.targetAttempts} · $label") })
                }
            }
            if (confirmCancel) {
                // Cancelar una sesion en curso ya no es un tap accidental: dialogo
                // con el efecto explicado. Ver F-008.
                DiscardConfirmDialog(
                    title = stringResource(R.string.testing_cancel_confirm_title),
                    body = stringResource(R.string.testing_cancel_confirm_body),
                    onConfirm = {
                        confirmCancel = false
                        viewModel.cancel(sessionId) { onBack() }
                    },
                    onDismiss = { confirmCancel = false },
                    confirmLabel = stringResource(R.string.testing_cancel_confirm_action),
                    dismissLabel = stringResource(R.string.common_back),
                )
            }
        }
    }
}

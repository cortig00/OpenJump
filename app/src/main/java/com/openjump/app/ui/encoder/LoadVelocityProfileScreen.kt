package com.openjump.app.ui.encoder

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.openjump.app.OpenJumpApp
import com.openjump.app.R
import com.openjump.app.data.AthleteEncoderRecord
import com.openjump.app.data.AthleteEntity
import com.openjump.app.data.AthleteRepository
import com.openjump.app.data.EncoderRepository
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.encoder.LoadVelocityProfileEngine
import com.openjump.app.encoder.LvpComputationResult
import com.openjump.app.encoder.LvpFailureReason
import com.openjump.app.encoder.LvpLoadPoint
import com.openjump.app.encoder.LvpTimeWindow
import com.openjump.app.encoder.LvpWarning
import com.openjump.app.settings.UnitProfile
import com.openjump.app.ui.Formatting
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.components.OpenJumpTopAppBar
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.ui.titleResource
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class LoadVelocityProfileViewModel(
    athleteId: Long,
    athletes: AthleteRepository,
    encoder: EncoderRepository,
) : ViewModel() {
    val athlete: StateFlow<AthleteEntity?> = athletes.observeById(athleteId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val records: StateFlow<List<AthleteEncoderRecord>?> = encoder.athleteEncoderCandidates(athleteId)
        .map<List<AthleteEncoderRecord>, List<AthleteEncoderRecord>?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    companion object {
        fun factory(athleteId: Long): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as OpenJumpApp
                LoadVelocityProfileViewModel(athleteId, app.athleteRepository, app.encoderRepository)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoadVelocityProfileScreen(
    athleteId: Long,
    initialExercise: EncoderExercise? = null,
    onBack: () -> Unit,
    onEncoderSessionSelected: (Long) -> Unit,
    onRecordNewLoad: ((EncoderExercise) -> Unit)? = null,
    viewModel: LoadVelocityProfileViewModel = viewModel(
        key = "lvp-$athleteId",
        factory = LoadVelocityProfileViewModel.factory(athleteId),
    ),
) {
    val allRecords by viewModel.records.collectAsStateWithLifecycle()
    val athlete by viewModel.athlete.collectAsStateWithLifecycle()
    val unitProfile = LocalUnitSystem.current
    val locale = currentAppLocale()
    val nowMillis = remember { System.currentTimeMillis() }

    var exerciseName by rememberSaveable(athleteId) {
        mutableStateOf((initialExercise ?: EncoderExercise.BENCH_PRESS).name)
    }
    var exerciseInitialized by rememberSaveable(athleteId) { mutableStateOf(initialExercise != null) }
    var showMethodologyDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(allRecords) {
        val loaded = allRecords ?: return@LaunchedEffect
        if (!exerciseInitialized) {
            val bestExercise = EncoderExercise.entries.firstOrNull { ex ->
                LoadVelocityProfileEngine.aggregateByLoad(
                    LoadVelocityProfileEngine.filterByWindow(loaded, ex, LvpTimeWindow.ALL, nowMillis),
                    ex,
                    athlete?.weightKg,
                ).size >= 2
            } ?: EncoderExercise.entries.firstOrNull { ex ->
                loaded.any { it.exercise == ex.name }
            } ?: EncoderExercise.BENCH_PRESS
            exerciseName = bestExercise.name
            exerciseInitialized = true
        }
    }

    val exercise = EncoderExercise.valueOf(exerciseName)
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            OpenJumpTopAppBar(
                title = stringResource(R.string.lvp_title),
                onNavigationClick = onBack,
                navigationContentDescription = stringResource(R.string.common_back),
                scrollBehavior = scrollBehavior,
                actions = {
                    IconButton(
                        onClick = { showMethodologyDialog = true },
                        modifier = Modifier.testTag("lvp-info"),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_info),
                            contentDescription = stringResource(R.string.lvp_methodology_title),
                        )
                    }
                },
            )
        },
    ) { padding ->
        LoadVelocityProfileContent(
            athleteId = athleteId,
            exercise = exercise,
            onExerciseSelected = { exerciseName = it.name },
            onEncoderSessionSelected = onEncoderSessionSelected,
            onRecordNewLoad = onRecordNewLoad,
            showAthleteHeader = true,
            modifier = Modifier.fillMaxSize().padding(padding),
            viewModel = viewModel,
        )
    }

    if (showMethodologyDialog) {
        LvpMethodologyDialog(
            exercise = exercise,
            unitProfile = unitProfile,
            locale = locale,
            onDismiss = { showMethodologyDialog = false },
        )
    }
}

@Composable
internal fun LvpMethodologyDialog(
    exercise: EncoderExercise,
    unitProfile: UnitProfile,
    locale: Locale,
    onDismiss: () -> Unit,
) {
    val defaultMvtDisplay = MeasurementFormatting.format(
        LoadVelocityProfileEngine.defaultMvtMps(exercise),
        MeasurementQuantity.SPEED_MPS,
        unitProfile,
        locale,
        decimals = 2,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.lvp_methodology_title)) },
        text = {
            Text(
                stringResource(
                    R.string.lvp_methodology_body,
                    stringResource(exercise.titleResource()),
                    defaultMvtDisplay,
                ),
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_back))
            }
        },
    )
}

/**
 * Reusable LVP content embedded inside Force & Velocity's "1RM Profile" tab and
 * hosted standalone by [LoadVelocityProfileScreen].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LoadVelocityProfileContent(
    athleteId: Long,
    exercise: EncoderExercise,
    onExerciseSelected: (EncoderExercise) -> Unit,
    onEncoderSessionSelected: (Long) -> Unit,
    onRecordNewLoad: ((EncoderExercise) -> Unit)? = null,
    showAthleteHeader: Boolean = true,
    topSlot: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    viewModel: LoadVelocityProfileViewModel = viewModel(
        key = "lvp-$athleteId",
        factory = LoadVelocityProfileViewModel.factory(athleteId),
    ),
) {
    val athlete by viewModel.athlete.collectAsStateWithLifecycle()
    val allRecords by viewModel.records.collectAsStateWithLifecycle()
    val unitProfile = LocalUnitSystem.current
    val locale = currentAppLocale()
    val nowMillis = remember { System.currentTimeMillis() }

    val exerciseName = exercise.name
    var windowName by rememberSaveable(athleteId, exerciseName) { mutableStateOf(LvpTimeWindow.DAYS_30.name) }
    var windowAutoResolvedFor by rememberSaveable(athleteId) { mutableStateOf<String?>(null) }
    var excludedSessionIds by rememberSaveable(athleteId, exerciseName) { mutableStateOf<List<Long>>(emptyList()) }
    var selectedChartSessionId by rememberSaveable(athleteId, exerciseName) { mutableStateOf<Long?>(null) }
    var showExerciseSheet by rememberSaveable { mutableStateOf(false) }
    var showMvtSheet by rememberSaveable { mutableStateOf(false) }

    var customMvtMps by rememberSaveable(athleteId, exerciseName) {
        mutableDoubleStateOf(LoadVelocityProfileEngine.defaultMvtMps(exercise))
    }

    val window = LvpTimeWindow.valueOf(windowName)

    LaunchedEffect(allRecords, exerciseName) {
        val loaded = allRecords ?: return@LaunchedEffect
        if (windowAutoResolvedFor != exerciseName) {
            val bestWindow = LoadVelocityProfileEngine.bestDefaultWindow(loaded, exercise, nowMillis)
            windowName = bestWindow.name
            excludedSessionIds = emptyList()
            selectedChartSessionId = null
            windowAutoResolvedFor = exerciseName
        }
    }

    val loadedRecords = allRecords
    if (loadedRecords == null) {
        Box(
            modifier = modifier,
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
        return
    }

    val bodyWeightKg = athlete?.weightKg
    val windowRecords = remember(loadedRecords, exercise, window, nowMillis) {
        LoadVelocityProfileEngine.filterByWindow(loadedRecords, exercise, window, nowMillis)
    }
    val windowPoints = remember(windowRecords, exercise, bodyWeightKg) {
        LoadVelocityProfileEngine.aggregateByLoad(windowRecords, exercise, bodyWeightKg)
    }
    val allTimePointsCount = remember(loadedRecords, exercise, bodyWeightKg, nowMillis) {
        LoadVelocityProfileEngine.aggregateByLoad(
            LoadVelocityProfileEngine.filterByWindow(loadedRecords, exercise, LvpTimeWindow.ALL, nowMillis),
            exercise,
            bodyWeightKg,
        ).size
    }
    val includedPoints = remember(windowPoints, excludedSessionIds) {
        windowPoints.filterNot { it.sessionId in excludedSessionIds }
    }
    val result = remember(exercise, includedPoints, customMvtMps, bodyWeightKg) {
        LoadVelocityProfileEngine.compute(
            exercise = exercise,
            points = includedPoints,
            mvtMps = customMvtMps,
            athleteBodyWeightKg = bodyWeightKg,
        )
    }
    val countsByExercise = remember(loadedRecords, nowMillis) {
        EncoderExercise.entries.associateWith { ex ->
            LoadVelocityProfileEngine.aggregateByLoad(
                LoadVelocityProfileEngine.filterByWindow(loadedRecords, ex, LvpTimeWindow.ALL, nowMillis),
                ex,
                null,
            ).size
        }
    }

    LazyColumn(
        modifier = modifier.testTag("lvp-screen-list"),
        contentPadding = PaddingValues(
            horizontal = Spacing.screenHorizontal,
            vertical = Spacing.md,
        ),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                topSlot?.invoke()
                if (showAthleteHeader) {
                    athlete?.let { currentAthlete ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = currentAthlete.displayName,
                                style = OpenJumpTypes.SectionTitle,
                                modifier = Modifier.weight(1f),
                            )
                            if (exercise == EncoderExercise.PULL_UP && currentAthlete.weightKg != null) {
                                Text(
                                    text = MeasurementFormatting.format(
                                        currentAthlete.weightKg,
                                        MeasurementQuantity.MASS_KG,
                                        unitProfile,
                                        locale,
                                    ),
                                    style = OpenJumpTypes.Label,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                // Native card-style exercise picker matching EncoderSetupScreen (opens clean bottom sheet)
                val currentExerciseCount = countsByExercise[exercise] ?: 0
                Surface(
                    onClick = { showExerciseSheet = true },
                    modifier = Modifier.fillMaxWidth().testTag("lvp-exercise-picker"),
                    shape = ShapeTokens.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                ) {
                    Row(
                        modifier = Modifier.heightIn(min = 64.dp).padding(Spacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                            Text(
                                text = stringResource(R.string.encoder_exercise),
                                style = OpenJumpTypes.Label,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = stringResource(exercise.titleResource()),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Text(
                            text = stringResource(R.string.lvp_loads_count_label, currentExerciseCount),
                            style = OpenJumpTypes.Label.copy(fontFeatureSettings = "tnum"),
                            color = if (currentExerciseCount >= 2) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        Icon(
                            painter = painterResource(R.drawable.ic_chevron_right),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                LvpTimeWindowSelector(
                    selected = window,
                    onSelected = { newWindow ->
                        windowName = newWindow.name
                        excludedSessionIds = emptyList()
                        selectedChartSessionId = null
                    },
                )
            }
        }

        when (result) {
            is LvpComputationResult.Valid -> {
                item {
                    LvpHeroSummaryCard(
                        result = result,
                        unitProfile = unitProfile,
                        locale = locale,
                        onEditMvt = { showMvtSheet = true },
                    )
                }

                if (result.warnings.isNotEmpty()) {
                    item {
                        LvpWarningsCard(result.warnings)
                    }
                }

                item {
                    LvpChartCard(
                        result = result,
                        unitProfile = unitProfile,
                        locale = locale,
                        selectedSessionId = selectedChartSessionId,
                        onSelectPoint = { selectedChartSessionId = it },
                        onOpenSession = onEncoderSessionSelected,
                    )
                }

                item {
                    LvpZonesTableCard(
                        result = result,
                        unitProfile = unitProfile,
                        locale = locale,
                    )
                }
            }
            is LvpComputationResult.Unavailable -> {
                item {
                    LvpUnavailableCard(
                        exercise = exercise,
                        reason = result.reason,
                        currentLoadCount = includedPoints.size,
                        hasAllTimeProfile = window != LvpTimeWindow.ALL && allTimePointsCount >= 2,
                        onSwitchToAllTime = {
                            windowName = LvpTimeWindow.ALL.name
                            excludedSessionIds = emptyList()
                        },
                        onRecordNewLoad = onRecordNewLoad?.let { action -> { action(exercise) } },
                    )
                }
            }
        }

        if (windowPoints.isNotEmpty()) {
            item {
                LvpIncludedLoadsCard(
                    exercise = exercise,
                    points = windowPoints,
                    excludedSessionIds = excludedSessionIds.toSet(),
                    unitProfile = unitProfile,
                    locale = locale,
                    onTogglePoint = { sessionId ->
                        excludedSessionIds = if (sessionId in excludedSessionIds) {
                            excludedSessionIds - sessionId
                        } else {
                            excludedSessionIds + sessionId
                        }
                    },
                    onOpenSession = onEncoderSessionSelected,
                )
            }
        }

        if (onRecordNewLoad != null && result is LvpComputationResult.Valid) {
            item {
                OutlinedButton(
                    onClick = { onRecordNewLoad(exercise) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("lvp-record-load"),
                ) {
                    Text(stringResource(R.string.lvp_record_another_load))
                }
            }
        }
    }

    if (showExerciseSheet) {
        LvpExercisePickerSheet(
            selectedExercise = exercise,
            countsByExercise = countsByExercise,
            onDismiss = { showExerciseSheet = false },
            onSelected = { picked ->
                showExerciseSheet = false
                if (picked != exercise) {
                    windowAutoResolvedFor = null
                    onExerciseSelected(picked)
                }
            },
        )
    }

    if (showMvtSheet) {
        MvtAdjustmentSheet(
            exercise = exercise,
            currentMvtMps = customMvtMps,
            unitProfile = unitProfile,
            locale = locale,
            onChangeMvt = { customMvtMps = it },
            onDismiss = { showMvtSheet = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LvpExercisePickerSheet(
    selectedExercise: EncoderExercise,
    countsByExercise: Map<EncoderExercise, Int>,
    onDismiss: () -> Unit,
    onSelected: (EncoderExercise) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Text(
                text = stringResource(R.string.encoder_exercise),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier
                    .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.sm)
                    .semantics { heading() },
            )
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                items(EncoderExercise.entries, key = { it.name }) { option ->
                    val count = countsByExercise[option] ?: 0
                    ListItem(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .selectable(
                                selected = option == selectedExercise,
                                role = Role.RadioButton,
                                onClick = { onSelected(option) },
                            )
                            .testTag("lvp-exercise-${option.name.lowercase()}"),
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        leadingContent = { RadioButton(selected = option == selectedExercise, onClick = null) },
                        headlineContent = { Text(stringResource(option.titleResource())) },
                        trailingContent = {
                            Text(
                                text = stringResource(R.string.lvp_loads_count_label, count),
                                style = OpenJumpTypes.Label.copy(fontFeatureSettings = "tnum"),
                                color = if (count >= 2) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        },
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
private fun LvpTimeWindowSelector(
    selected: LvpTimeWindow,
    onSelected: (LvpTimeWindow) -> Unit,
) {
    Surface(
        shape = ShapeTokens.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            LvpTimeWindow.entries.forEach { option ->
                val isSelected = option == selected
                val label = stringResource(
                    when (option) {
                        LvpTimeWindow.TODAY -> R.string.lvp_window_today
                        LvpTimeWindow.DAYS_7 -> R.string.lvp_window_7d
                        LvpTimeWindow.DAYS_30 -> R.string.lvp_window_30d
                        LvpTimeWindow.ALL -> R.string.lvp_window_all
                    },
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
                            role = Role.RadioButton,
                            onClick = { onSelected(option) },
                        )
                        .testTag("lvp-window-${option.name.lowercase()}")
                        .padding(horizontal = 4.dp),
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

@Composable
private fun LvpHeroSummaryCard(
    result: LvpComputationResult.Valid,
    unitProfile: UnitProfile,
    locale: Locale,
    onEditMvt: () -> Unit,
) {
    val isPullUp = result.exercise == EncoderExercise.PULL_UP
    val heroLoadText = formatExternalLoad(
        kg = result.estimatedExternal1RmKg,
        isPullUp = isPullUp,
        unitProfile = unitProfile,
        locale = locale,
    )
    val totalLoadText = result.bodyWeightUsedKg?.let {
        MeasurementFormatting.format(result.estimatedTotal1RmKg, MeasurementQuantity.MASS_KG, unitProfile, locale, decimals = 1)
    }
    val r2Formatted = result.rSquared?.let { value ->
        NumberFormat.getNumberInstance(locale).apply {
            isGroupingUsed = false
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }.format(value)
    }
    val v0Display = MeasurementFormatting.format(
        result.externalInterceptV0Mps,
        MeasurementQuantity.SPEED_MPS,
        unitProfile,
        locale,
        decimals = 2,
    )
    val mvtDisplay = MeasurementFormatting.format(
        result.mvtMps,
        MeasurementQuantity.SPEED_MPS,
        unitProfile,
        locale,
        decimals = 2,
    )

    Surface(
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth().testTag("lvp-hero-card"),
    ) {
        Column(
            modifier = Modifier.padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(
                    text = stringResource(
                        if (isPullUp) R.string.lvp_estimated_1rm_pull_up else R.string.lvp_estimated_1rm,
                    ),
                    style = OpenJumpTypes.Label,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = heroLoadText,
                    style = OpenJumpTypes.MetricHero,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("lvp-estimated-1rm"),
                )
                if (isPullUp && totalLoadText != null) {
                    Text(
                        text = stringResource(R.string.lvp_pull_up_total_mass, totalLoadText),
                        style = OpenJumpTypes.Secondary,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // R² fit indicator
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.lvp_metric_r2),
                        style = OpenJumpTypes.MetricLabel,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val dotColor = when {
                            result.rSquared == null -> MaterialTheme.colorScheme.onSurfaceVariant
                            result.rSquared >= 0.95 -> OpenJumpTheme.colors.positive
                            result.rSquared >= 0.85 -> OpenJumpTheme.colors.warning
                            else -> MaterialTheme.colorScheme.error
                        }
                        Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                        Text(
                            text = r2Formatted ?: stringResource(R.string.lvp_two_points_short),
                            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                // V0 theoretical unloaded velocity
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.lvp_metric_v0),
                        style = OpenJumpTypes.MetricLabel,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = v0Display,
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                // Editable MVT (V1RM) threshold
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(ShapeTokens.small)
                        .clickable(role = Role.Button, onClick = onEditMvt)
                        .testTag("lvp-edit-mvt")
                        .padding(vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.lvp_metric_v1rm),
                            style = OpenJumpTypes.MetricLabel,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Icon(
                            painter = painterResource(R.drawable.ic_edit),
                            contentDescription = stringResource(R.string.lvp_edit_mvt_title),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                    Text(
                        text = mvtDisplay,
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun LvpWarningsCard(warnings: Set<LvpWarning>) {
    Surface(
        shape = ShapeTokens.medium,
        color = OpenJumpTheme.colors.warningContainer.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, OpenJumpTheme.colors.warning.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            warnings.forEach { warning ->
                val messageRes = when (warning) {
                    LvpWarning.TWO_POINTS_ONLY -> R.string.lvp_warning_two_points
                    LvpWarning.LOW_R_SQUARED -> R.string.lvp_warning_low_r2
                    LvpWarning.NARROW_VELOCITY_RANGE -> R.string.lvp_warning_narrow_range
                    LvpWarning.WIDE_EXTRAPOLATION -> R.string.lvp_warning_wide_extrapolation
                    LvpWarning.PULL_UP_MISSING_BODY_WEIGHT -> R.string.lvp_warning_pull_up_bw
                }
                Text(
                    text = "• ${stringResource(messageRes)}",
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun LvpChartCard(
    result: LvpComputationResult.Valid,
    unitProfile: UnitProfile,
    locale: Locale,
    selectedSessionId: Long?,
    onSelectPoint: (Long?) -> Unit,
    onOpenSession: (Long) -> Unit,
) {
    val massUnit = MeasurementFormatting.unit(MeasurementQuantity.MASS_KG, unitProfile).symbol
    val speedUnit = MeasurementFormatting.unit(MeasurementQuantity.SPEED_MPS, unitProfile).symbol

    val displayPoints = remember(result.points, unitProfile) {
        result.points.map { point ->
            Triple(
                point,
                MeasurementFormatting.toDisplay(point.externalLoadKg, MeasurementQuantity.MASS_KG, unitProfile),
                MeasurementFormatting.toDisplay(point.bestMcvMps, MeasurementQuantity.SPEED_MPS, unitProfile),
            )
        }
    }
    val oneRmDisplay = MeasurementFormatting.toDisplay(result.estimatedExternal1RmKg, MeasurementQuantity.MASS_KG, unitProfile)
    val mvtDisplay = MeasurementFormatting.toDisplay(result.mvtMps, MeasurementQuantity.SPEED_MPS, unitProfile)

    val minLoad = minOf(displayPoints.minOf { it.second }, oneRmDisplay).let { (it - (abs(oneRmDisplay - it) * 0.08 + 2.0)).coerceAtLeast(0.0) }
    val maxLoad = maxOf(displayPoints.maxOf { it.second }, oneRmDisplay).let { it + (abs(it - minLoad) * 0.08 + 2.0) }
    val loadSpan = (maxLoad - minLoad).coerceAtLeast(1.0)

    val maxVel = maxOf(displayPoints.maxOf { it.third }, mvtDisplay) * 1.12
    val minVel = 0.0
    val velSpan = (maxVel - minVel).coerceAtLeast(0.2)

    val primaryColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    val mvtColor = OpenJumpTheme.colors.warning
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLow

    val chartDescription = stringResource(
        R.string.lvp_chart_description,
        result.points.size,
        MeasurementFormatting.format(result.estimatedExternal1RmKg, MeasurementQuantity.MASS_KG, unitProfile, locale, decimals = 1),
    )

    val selectedPoint = result.points.firstOrNull { it.sessionId == selectedSessionId }

    Surface(
        shape = ShapeTokens.medium,
        color = surfaceColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.lvp_chart_title),
                    style = OpenJumpTypes.SectionTitle,
                )
                Text(
                    text = "$speedUnit / $massUnit",
                    style = OpenJumpTypes.Label,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier.width(50.dp).height(200.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(
                        text = String.format(locale, "%.2f", maxVel),
                        style = OpenJumpTypes.Label.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = String.format(locale, "%.2f", mvtDisplay),
                        style = OpenJumpTypes.Label.copy(fontFeatureSettings = "tnum"),
                        color = mvtColor,
                    )
                    Text(
                        text = String.format(locale, "%.2f", minVel),
                        style = OpenJumpTypes.Label.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(Spacing.sm))
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(200.dp)
                        .pointerInput(displayPoints, minLoad, loadSpan, maxVel, velSpan) {
                            detectTapGestures { tap ->
                                val padX = 12.dp.toPx()
                                val padY = 12.dp.toPx()
                                val w = (size.width - padX * 2).coerceAtLeast(1f)
                                val h = (size.height - padY * 2).coerceAtLeast(1f)
                                val closest = displayPoints.minByOrNull { (_, loadD, velD) ->
                                    val px = padX + ((loadD - minLoad) / loadSpan * w).toFloat()
                                    val py = padY + ((maxVel - velD) / velSpan * h).toFloat()
                                    hypot(tap.x - px, tap.y - py)
                                }
                                if (closest != null) {
                                    onSelectPoint(closest.first.sessionId)
                                }
                            }
                        }
                        .semantics { contentDescription = chartDescription },
                ) {
                    val padX = 12.dp.toPx()
                    val padY = 12.dp.toPx()
                    val w = (size.width - padX * 2).coerceAtLeast(1f)
                    val h = (size.height - padY * 2).coerceAtLeast(1f)

                    fun toOffset(loadD: Double, velD: Double): Offset {
                        val x = padX + ((loadD - minLoad) / loadSpan * w).toFloat()
                        val y = padY + ((maxVel - velD) / velSpan * h).toFloat()
                        return Offset(x, y)
                    }

                    // Horizontal subtle gridlines (top, mid, bottom)
                    for (step in 0..3) {
                        val y = padY + h * (step / 3f)
                        drawLine(gridColor, Offset(padX, y), Offset(padX + w, y), strokeWidth = 1.dp.toPx())
                    }

                    // Dashed MVT horizontal threshold line
                    val mvtY = toOffset(minLoad, mvtDisplay).y
                    drawLine(
                        color = mvtColor.copy(alpha = 0.75f),
                        start = Offset(padX, mvtY),
                        end = Offset(padX + w, mvtY),
                        strokeWidth = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                    )

                    // OLS regression line from lightest measured load to estimated 1RM
                    val startExternalKg = result.points.first().externalLoadKg
                    val startLoadD = MeasurementFormatting.toDisplay(startExternalKg, MeasurementQuantity.MASS_KG, unitProfile)
                    val startVelD = MeasurementFormatting.toDisplay(
                        result.predictedVelocityAtExternalLoad(startExternalKg),
                        MeasurementQuantity.SPEED_MPS,
                        unitProfile,
                    )
                    val lineStart = toOffset(startLoadD, startVelD.coerceIn(minVel, maxVel))
                    val lineEnd = toOffset(oneRmDisplay, mvtDisplay)
                    drawLine(
                        color = primaryColor,
                        start = lineStart,
                        end = lineEnd,
                        strokeWidth = 2.5.dp.toPx(),
                        cap = StrokeCap.Round,
                    )

                    // Extrapolated 1RM ring marker on the MVT line
                    drawCircle(
                        color = surfaceColor,
                        radius = 7.dp.toPx(),
                        center = lineEnd,
                    )
                    drawCircle(
                        color = primaryColor,
                        radius = 7.dp.toPx(),
                        center = lineEnd,
                        style = Stroke(width = 2.2.dp.toPx()),
                    )
                    drawCircle(
                        color = mvtColor,
                        radius = 2.5.dp.toPx(),
                        center = lineEnd,
                    )

                    // Measured load points
                    displayPoints.forEach { (point, loadD, velD) ->
                        val center = toOffset(loadD, velD)
                        val isSelected = point.sessionId == selectedSessionId
                        if (isSelected) {
                            drawCircle(
                                color = primaryColor.copy(alpha = 0.22f),
                                radius = 12.dp.toPx(),
                                center = center,
                            )
                        }
                        drawCircle(
                            color = primaryColor,
                            radius = if (isSelected) 6.5.dp.toPx() else 5.dp.toPx(),
                            center = center,
                        )
                    }
                }
            }

            // X-axis labels
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 58.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${String.format(locale, "%.0f", minLoad)} $massUnit",
                    style = OpenJumpTypes.Label.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "1RM: ${String.format(locale, "%.1f", oneRmDisplay)} $massUnit",
                    style = OpenJumpTypes.Label.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (selectedPoint != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "${
                                formatExternalLoad(
                                    selectedPoint.externalLoadKg,
                                    result.exercise == EncoderExercise.PULL_UP,
                                    unitProfile,
                                    locale,
                                )
                            } · ${
                                MeasurementFormatting.format(
                                    selectedPoint.bestMcvMps,
                                    MeasurementQuantity.SPEED_MPS,
                                    unitProfile,
                                    locale,
                                    decimals = 2,
                                )
                            }",
                            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        )
                        Text(
                            text = Formatting.dateTimeToText(selectedPoint.dateTime),
                            style = OpenJumpTypes.Secondary,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { onOpenSession(selectedPoint.sessionId) }) {
                        Text(stringResource(R.string.pr_open_measurement))
                    }
                }
            }
        }
    }
}

@Composable
private fun LvpZonesTableCard(
    result: LvpComputationResult.Valid,
    unitProfile: UnitProfile,
    locale: Locale,
) {
    val isPullUp = result.exercise == EncoderExercise.PULL_UP
    val hasPullUpBw = isPullUp && result.bodyWeightUsedKg != null
    Surface(
        shape = ShapeTokens.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth().testTag("lvp-zones-table"),
    ) {
        Column(modifier = Modifier.padding(Spacing.md)) {
            Text(
                text = stringResource(R.string.lvp_zones_title),
                style = OpenJumpTypes.SectionTitle,
                modifier = Modifier.padding(bottom = Spacing.sm),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.lvp_zones_col_percent),
                    style = OpenJumpTypes.Label,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(0.9f),
                )
                Text(
                    text = stringResource(if (hasPullUpBw) R.string.lvp_zones_col_added_load else R.string.lvp_zones_col_load),
                    style = OpenJumpTypes.Label,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1.2f),
                )
                Text(
                    text = stringResource(R.string.lvp_zones_col_velocity),
                    style = OpenJumpTypes.Label,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1.2f),
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            result.zones.forEachIndexed { index, row ->
                val isMax = row.percent1Rm == 100
                val loadText = if (row.externalLoadKg != null) {
                    formatExternalLoad(
                        kg = row.externalLoadKg,
                        isPullUp = isPullUp,
                        unitProfile = unitProfile,
                        locale = locale,
                    )
                } else {
                    stringResource(R.string.lvp_below_body_weight)
                }
                val velText = MeasurementFormatting.format(
                    row.targetVelocityMps,
                    MeasurementQuantity.SPEED_MPS,
                    unitProfile,
                    locale,
                    decimals = 2,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${row.percent1Rm}%",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = if (isMax) FontWeight.Bold else FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = if (isMax) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(0.9f),
                    )
                    Text(
                        text = loadText,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = if (isMax) FontWeight.Bold else FontWeight.Normal,
                            fontFeatureSettings = "tnum",
                        ),
                        color = if (isMax) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1.2f),
                    )
                    Text(
                        text = velText,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = if (isMax) FontWeight.Bold else FontWeight.Normal,
                            fontFeatureSettings = "tnum",
                        ),
                        color = if (isMax) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1.2f),
                    )
                }
                if (index < result.zones.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f))
                }
            }
        }
    }
}

@Composable
private fun LvpIncludedLoadsCard(
    exercise: EncoderExercise,
    points: List<LvpLoadPoint>,
    excludedSessionIds: Set<Long>,
    unitProfile: UnitProfile,
    locale: Locale,
    onTogglePoint: (Long) -> Unit,
    onOpenSession: (Long) -> Unit,
) {
    val isPullUp = exercise == EncoderExercise.PULL_UP
    Surface(
        shape = ShapeTokens.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth().testTag("lvp-loads-card"),
    ) {
        Column(modifier = Modifier.padding(Spacing.md)) {
            Text(
                text = stringResource(R.string.lvp_included_loads_title),
                style = OpenJumpTypes.SectionTitle,
            )
            Text(
                text = stringResource(R.string.lvp_included_loads_hint),
                style = OpenJumpTypes.Secondary,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.xs, bottom = Spacing.sm),
            )
            points.forEachIndexed { index, point ->
                val included = point.sessionId !in excludedSessionIds
                val loadText = formatExternalLoad(point.externalLoadKg, isPullUp, unitProfile, locale)
                val speedText = MeasurementFormatting.format(
                    point.bestMcvMps,
                    MeasurementQuantity.SPEED_MPS,
                    unitProfile,
                    locale,
                    decimals = 2,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable { onTogglePoint(point.sessionId) }
                        .padding(vertical = Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    Checkbox(
                        checked = included,
                        onCheckedChange = { onTogglePoint(point.sessionId) },
                        modifier = Modifier.testTag("lvp-load-toggle-${point.sessionId}"),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "$loadText · $speedText",
                            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                            color = if (included) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        Text(
                            text = Formatting.dateTimeToText(point.dateTime),
                            style = OpenJumpTypes.Secondary,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onOpenSession(point.sessionId) }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_chevron_right),
                            contentDescription = stringResource(R.string.pr_open_measurement),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (index < points.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f))
                }
            }
        }
    }
}

@Composable
private fun LvpUnavailableCard(
    exercise: EncoderExercise,
    reason: LvpFailureReason,
    currentLoadCount: Int,
    hasAllTimeProfile: Boolean,
    onSwitchToAllTime: () -> Unit,
    onRecordNewLoad: (() -> Unit)?,
) {
    val exerciseTitle = stringResource(exercise.titleResource())
    val (title, body) = when (reason) {
        LvpFailureReason.INSUFFICIENT_LOADS -> Pair(
            stringResource(R.string.lvp_insufficient_title),
            stringResource(R.string.lvp_insufficient_body, exerciseTitle, currentLoadCount),
        )
        LvpFailureReason.NON_NEGATIVE_SLOPE -> Pair(
            stringResource(R.string.lvp_invalid_slope_title),
            stringResource(R.string.lvp_invalid_slope_body),
        )
        LvpFailureReason.UNREALISTIC_ESTIMATE -> Pair(
            stringResource(R.string.lvp_unrealistic_title),
            stringResource(R.string.lvp_unrealistic_body),
        )
    }

    Surface(
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth().testTag("lvp-unavailable-card"),
    ) {
        Column(
            modifier = Modifier.padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Text(text = title, style = OpenJumpTypes.SectionTitle)
            Text(
                text = body,
                style = OpenJumpTypes.Body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hasAllTimeProfile) {
                OutlinedButton(
                    onClick = onSwitchToAllTime,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.lvp_show_all_history))
                }
            }
            if (onRecordNewLoad != null) {
                Button(
                    onClick = onRecordNewLoad,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.lvp_record_new_load))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MvtAdjustmentSheet(
    exercise: EncoderExercise,
    currentMvtMps: Double,
    unitProfile: UnitProfile,
    locale: Locale,
    onChangeMvt: (Double) -> Unit,
    onDismiss: () -> Unit,
) {
    val defaultMvt = LoadVelocityProfileEngine.defaultMvtMps(exercise)
    val displayCurrent = MeasurementFormatting.format(
        currentMvtMps,
        MeasurementQuantity.SPEED_MPS,
        unitProfile,
        locale,
        decimals = 2,
    )
    val displayDefault = MeasurementFormatting.format(
        defaultMvt,
        MeasurementQuantity.SPEED_MPS,
        unitProfile,
        locale,
        decimals = 2,
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = Spacing.screenHorizontal)
                .padding(bottom = Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Text(
                text = stringResource(R.string.lvp_edit_mvt_title),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = stringResource(R.string.lvp_edit_mvt_body, displayDefault),
                style = OpenJumpTypes.Secondary,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OutlinedButton(
                    onClick = { onChangeMvt(LoadVelocityProfileEngine.clampMvtMps(currentMvtMps - 0.01)) },
                    enabled = currentMvtMps > LoadVelocityProfileEngine.MIN_CUSTOM_MVT_MPS + 1e-6,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("−")
                }
                Text(
                    text = displayCurrent,
                    style = OpenJumpTypes.MetricValue,
                    color = MaterialTheme.colorScheme.primary,
                )
                OutlinedButton(
                    onClick = { onChangeMvt(LoadVelocityProfileEngine.clampMvtMps(currentMvtMps + 0.01)) },
                    enabled = currentMvtMps < LoadVelocityProfileEngine.MAX_CUSTOM_MVT_MPS - 1e-6,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("+")
                }
            }
            if (abs(currentMvtMps - defaultMvt) > 1e-6) {
                TextButton(
                    onClick = { onChangeMvt(defaultMvt) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.lvp_reset_mvt_default, displayDefault))
                }
            }
            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.common_confirm))
            }
        }
    }
}

private fun formatExternalLoad(
    kg: Double,
    isPullUp: Boolean,
    unitProfile: UnitProfile,
    locale: Locale,
): String {
    val rounded = (kg * 10.0).roundToLong() / 10.0
    val formatted = MeasurementFormatting.format(abs(rounded), MeasurementQuantity.MASS_KG, unitProfile, locale, decimals = 1)
    return when {
        isPullUp && rounded > 0.05 -> "+$formatted"
        rounded < -0.05 -> "−$formatted"
        else -> formatted
    }
}

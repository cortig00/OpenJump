package com.openjump.app.ui.athletes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.openjump.app.OpenJumpApp
import com.openjump.app.R
import com.openjump.app.data.AthleteEntity
import com.openjump.app.data.AthleteRepository
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.UnitAwareNumericInputState
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.components.AthleteAvatar
import com.openjump.app.ui.components.EmptyState
import com.openjump.app.ui.components.OpenJumpTopAppBar
import com.openjump.app.ui.components.WeightPickerField
import com.openjump.app.ui.components.WeightRulerPreset
import com.openjump.app.ui.components.WeightRulerSheet
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AthletesViewModel(
    private val repository: AthleteRepository,
) : ViewModel() {
    val athletes: StateFlow<List<AthleteEntity>> = repository.all().stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList(),
    )
    fun create(name: String, weightKg: Double?, heightCm: Double?) = viewModelScope.launch {
        repository.create(name, weightKg = weightKg, heightCm = heightCm)
    }

    fun archive(id: Long) = viewModelScope.launch { repository.archive(id) }

    fun restore(id: Long) = viewModelScope.launch { repository.unarchive(id) }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as OpenJumpApp
                AthletesViewModel(app.athleteRepository)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AthletesScreen(
    viewModel: AthletesViewModel,
    onBack: () -> Unit,
    onCompare: () -> Unit = {},
    onAthleteSelected: (Long) -> Unit = {},
    onAthleteEdit: (Long) -> Unit = {},
) {
    val athletes by viewModel.athletes.collectAsStateWithLifecycle()
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val massUnit = MeasurementFormatting.unit(MeasurementQuantity.MASS_KG, unitSystem)
    val heightUnit = MeasurementFormatting.unit(MeasurementQuantity.SHORT_LENGTH_CM, unitSystem)
    var showArchived by remember { mutableStateOf(false) }
    var showCreateSheet by rememberSaveable { mutableStateOf(false) }
    var showWeightRuler by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var weightInput by rememberSaveable(stateSaver = UnitAwareNumericInputState.Saver) {
        mutableStateOf(UnitAwareNumericInputState.initial("", unitSystem))
    }
    var heightInput by rememberSaveable(stateSaver = UnitAwareNumericInputState.Saver) {
        mutableStateOf(UnitAwareNumericInputState.initial("", unitSystem))
    }
    LaunchedEffect(unitSystem) {
        weightInput = UnitAwareNumericInputState.rebase(weightInput, unitSystem, MeasurementQuantity.MASS_KG, locale)
        heightInput = UnitAwareNumericInputState.rebase(heightInput, unitSystem, MeasurementQuantity.SHORT_LENGTH_CM, locale)
    }
    val weight = weightInput.text
    val height = heightInput.text
    var archiveCandidate by remember { mutableStateOf<AthleteEntity?>(null) }
    val visible = remember(athletes, showArchived) {
        athletes.filter { (it.archivedAt != null) == showArchived }
    }
    val weightKg = UnitAwareNumericInputState.canonical(weightInput, MeasurementQuantity.MASS_KG, locale, unitSystem)
    val heightCm = UnitAwareNumericInputState.canonical(heightInput, MeasurementQuantity.SHORT_LENGTH_CM, locale, unitSystem)
    val weightReview = weightInput.requiresReview
    val heightReview = heightInput.requiresReview
    val weightInvalid = UnitAwareNumericInputState.hasInvalidCurrentValue(weightInput, MeasurementQuantity.MASS_KG, locale)
    val heightInvalid = UnitAwareNumericInputState.hasInvalidCurrentValue(heightInput, MeasurementQuantity.SHORT_LENGTH_CM, locale)
    val weightError = weight.isNotBlank() && (weightInvalid || weightKg == null || weightKg <= 0.0)
    val heightError = height.isNotBlank() && (heightInvalid || heightCm == null || heightCm <= 0.0)
    val canCreate = name.isNotBlank() && !weightError && !heightError

    if (showWeightRuler) {
        WeightRulerSheet(
            title = stringResource(R.string.athlete_weight, massUnit.symbol),
            initialCanonicalKg = weightKg,
            unitProfile = unitSystem,
            preset = WeightRulerPreset.BODY_WEIGHT,
            onClear = {
                weightInput = UnitAwareNumericInputState.initial("", unitSystem)
                showWeightRuler = false
            },
            onDismiss = { showWeightRuler = false },
            onConfirmCanonicalKg = { canonicalKg ->
                val formatted = MeasurementFormatting.formatInputValue(
                    canonicalKg,
                    MeasurementQuantity.MASS_KG,
                    unitSystem,
                    locale,
                    maximumDecimals = 2,
                )
                weightInput = UnitAwareNumericInputState.initial(formatted, unitSystem, canonicalKg)
                showWeightRuler = false
            },
        )
    }

    if (showCreateSheet) {
        ModalBottomSheet(
            onDismissRequest = { showCreateSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Spacing.screenHorizontal)
                    .padding(bottom = Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Text(
                    stringResource(R.string.athlete_add),
                    style = MaterialTheme.typography.titleLarge,
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.athlete_name)) },
                )
                WeightPickerField(
                    label = stringResource(R.string.athlete_weight, massUnit.symbol),
                    valueText = weight,
                    unitSymbol = massUnit.symbol,
                    onClick = { showWeightRuler = true },
                    supportingText = when {
                        weightReview -> stringResource(R.string.unit_input_review_required)
                        weightInvalid -> stringResource(R.string.unit_input_invalid)
                        weightError -> stringResource(R.string.athlete_positive_value_error)
                        else -> null
                    },
                    isError = weightError,
                    modifier = Modifier.testTag("athlete-create-weight"),
                )
                OutlinedTextField(
                    value = height,
                    onValueChange = { heightInput = UnitAwareNumericInputState.edited(it, unitSystem, MeasurementQuantity.SHORT_LENGTH_CM, locale) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.athlete_height, heightUnit.symbol)) },
                    supportingText = when {
                        heightReview -> { { Text(stringResource(R.string.unit_input_review_required)) } }
                        heightInvalid -> { { Text(stringResource(R.string.unit_input_invalid)) } }
                        heightError -> { { Text(stringResource(R.string.athlete_positive_value_error)) } }
                        else -> null
                    },
                    isError = heightError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Button(
                    onClick = {
                        viewModel.create(name.trim(), weightKg, heightCm)
                        name = ""
                        weightInput = UnitAwareNumericInputState.initial("", unitSystem)
                        heightInput = UnitAwareNumericInputState.initial("", unitSystem)
                        showCreateSheet = false
                    },
                    enabled = canCreate,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                ) { Text(stringResource(R.string.athlete_add)) }
            }
        }
    }

    if (archiveCandidate != null) {
        AlertDialog(
            onDismissRequest = { archiveCandidate = null },
            title = { Text(stringResource(R.string.athlete_archive_title)) },
            text = { Text(stringResource(R.string.athlete_archive_message)) },
            dismissButton = {
                TextButton(onClick = { archiveCandidate = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    archiveCandidate?.let { viewModel.archive(it.id) }
                    archiveCandidate = null
                }) {
                    Text(
                        stringResource(R.string.common_confirm),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
        )
    }

    Scaffold(topBar = {
        OpenJumpTopAppBar(
            title = stringResource(R.string.athletes_title),
            onNavigationClick = onBack,
            navigationContentDescription = stringResource(R.string.common_back),
            iconBadge = R.drawable.ic_people,
            actions = {
                TextButton(onClick = onCompare) {
                    Text(stringResource(R.string.comparison_title))
                }
                FilledTonalButton(
                    onClick = { showCreateSheet = true },
                    contentPadding = PaddingValues(horizontal = Spacing.md, vertical = 0.dp),
                    modifier = Modifier.padding(end = Spacing.xs).heightIn(min = 40.dp),
                ) {
                    Text("+ ${stringResource(R.string.athlete_add)}")
                }
            },
        )
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding),
        ) {
            PrimaryTabRow(selectedTabIndex = if (showArchived) 1 else 0) {
                Tab(
                    selected = !showArchived,
                    onClick = { showArchived = false },
                    text = { Text(stringResource(R.string.athlete_active)) },
                )
                Tab(
                    selected = showArchived,
                    onClick = { showArchived = true },
                    text = { Text(stringResource(R.string.athlete_archived)) },
                )
            }
            if (visible.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    EmptyState(
                        title = stringResource(R.string.athletes_title),
                        body = stringResource(R.string.athlete_empty_body),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!showArchived) {
                        Button(
                            onClick = { showCreateSheet = true },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.athlete_add))
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(
                        start = Spacing.screenHorizontal,
                        end = Spacing.screenHorizontal,
                        top = Spacing.md,
                        bottom = Spacing.xl,
                    ),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    items(visible, key = { it.id }) { athlete ->
                        var menuOpen by remember(athlete.id) { mutableStateOf(false) }
                        val anthroSummary = remember(athlete.weightKg, athlete.heightCm, unitSystem, locale) {
                            listOfNotNull(
                                athlete.weightKg?.let {
                                    MeasurementFormatting.format(it, MeasurementQuantity.MASS_KG, unitSystem, locale, 1)
                                },
                                athlete.heightCm?.let {
                                    MeasurementFormatting.format(it, MeasurementQuantity.SHORT_LENGTH_CM, unitSystem, locale, 0)
                                },
                            ).joinToString(" · ")
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = ShapeTokens.large,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(role = Role.Button) { onAthleteSelected(athlete.id) },
                                headlineContent = { Text(athlete.displayName) },
                                supportingContent = anthroSummary.takeIf { it.isNotEmpty() }?.let {
                                    { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                },
                                leadingContent = {
                                    AthleteAvatar(athlete.displayName, athlete.avatarKey)
                                },
                                trailingContent = {
                                    Box {
                                        val moreDescription = stringResource(R.string.encoder_reference_more_options)
                                        IconButton(
                                            onClick = { menuOpen = true },
                                            modifier = Modifier.semantics { contentDescription = moreDescription },
                                        ) {
                                            AthletesOverflowDotsIcon()
                                        }
                                        DropdownMenu(
                                            expanded = menuOpen,
                                            onDismissRequest = { menuOpen = false },
                                        ) {
                                            if (showArchived) {
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.athlete_restore)) },
                                                    onClick = {
                                                        menuOpen = false
                                                        viewModel.restore(athlete.id)
                                                    },
                                                )
                                            } else {
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.athlete_edit)) },
                                                    onClick = {
                                                        menuOpen = false
                                                        onAthleteEdit(athlete.id)
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            stringResource(R.string.athlete_archive),
                                                            color = MaterialTheme.colorScheme.error,
                                                        )
                                                    },
                                                    onClick = {
                                                        menuOpen = false
                                                        archiveCandidate = athlete
                                                    },
                                                )
                                            }
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AthletesOverflowDotsIcon() {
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

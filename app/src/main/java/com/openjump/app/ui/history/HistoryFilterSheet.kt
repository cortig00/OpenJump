package com.openjump.app.ui.history

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.data.AthleteEntity
import com.openjump.app.data.GroupEntity
import com.openjump.app.data.mobility.MobilityRegion
import com.openjump.app.data.normalizeForSearch
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.protocol.ProtocolCatalog
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.UnitAwareNumericInputState
import com.openjump.app.ui.components.datePickerMillisToLocalDate
import com.openjump.app.ui.components.toDatePickerMillis
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.jumps.JumpIllustration
import com.openjump.app.ui.mobility.mobilityRegionName
import com.openjump.app.ui.mobility.mobilityTestNameRes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.ui.titleResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HistoryFilterSheet(
    initial: HistoryFilters,
    athletes: List<AthleteEntity>,
    groups: List<GroupEntity>,
    onDismiss: () -> Unit,
    onApply: (HistoryFilters) -> Unit,
    coachMode: Boolean = false,
    start: HistoryFacet = HistoryFacet.MENU,
    viewModel: HistoryViewModel? = null,
) {
    var draft by rememberSaveable(initial) { mutableStateOf(initial) }
    var page by rememberSaveable(start) { mutableStateOf(start) }
    val today = LocalDate.now()
    val quick = start != HistoryFacet.MENU
    val inMenu = page == HistoryFacet.MENU
    fun back() {
        if (quick || inMenu) onDismiss() else page = HistoryFacet.MENU
    }
    fun choose(next: HistoryFilters) {
        if (quick) onApply(next) else {
            draft = next
            page = HistoryFacet.MENU
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        BackHandler(!inMenu && !quick) { back() }
        Column(Modifier.fillMaxWidth().heightIn(max = 720.dp).imePadding().padding(horizontal = Spacing.screenHorizontal)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (!inMenu) {
                    IconButton(onClick = ::back) {
                        Icon(painterResource(if (quick) R.drawable.ic_close else R.drawable.ic_arrow_back),
                            stringResource(if (quick) R.string.common_cancel else R.string.common_back))
                    }
                }
                Text(
                    stringResource(if (inMenu) R.string.history_filters else page.titleFor(draft.family)),
                    style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f),
                )
                if (inMenu) TextButton(onClick = { draft = HistoryFilters() }) {
                    Text(stringResource(R.string.history_reset_filters))
                }
            }
            Spacer(Modifier.height(Spacing.sm))
            key(page) {
                when (page) {
                    HistoryFacet.MENU -> {
                        val count by produceState<Int?>(null, draft) {
                            value = null
                            if (viewModel != null) {
                                delay(200)
                                try {
                                    value = viewModel.previewCount(draft)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    // A preview failure must never prevent applying the filters.
                                }
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            draft.facets(coachMode, athletes.size, groups.isNotEmpty(), quick = false).forEach { facet ->
                                val value = draft.valueLabel(facet, athletes, groups, today)
                                FilterSummaryRow(
                                    title = stringResource(facet.titleFor(draft.family)),
                                    value = value ?: stringResource(R.string.history_family_all),
                                    active = value != null && (facet != HistoryFacet.FAMILY || draft.family != HistoryFamily.ALL),
                                    icon = if (facet == HistoryFacet.SERIES) draft.family.icon else facet.icon,
                                    onClick = { page = facet },
                                    modifier = Modifier.testTag("filter-${facet.name}"),
                                )
                            }
                        }
                        val suffix = count?.let { if (it > PREVIEW_LIMIT) " · $PREVIEW_LIMIT+" else " · $it" }.orEmpty()
                        ApplyButton(stringResource(R.string.history_show_results) + suffix) { onApply(draft) }
                    }
                    HistoryFacet.DATE -> DateChoices(draft, today, ::choose)
                    HistoryFacet.RANGE -> MetricRange(draft, ::choose)
                    HistoryFacet.SERIES -> SeriesChoices(draft, viewModel, ::choose)
                    else -> {
                        val choices = when (page) {
                            HistoryFacet.ATHLETE -> listOf(
                                Pick(stringResource(R.string.history_all_athletes), draft.clear(page)),
                                Pick(stringResource(R.string.athlete_unassigned), draft.copy(athleteId = null, unassignedOnly = true)),
                            ) + athletes.map { Pick(it.displayName, draft.copy(athleteId = it.id, unassignedOnly = false)) }
                            HistoryFacet.GROUP -> listOf(Pick(stringResource(R.string.history_all_groups), draft.clear(page))) +
                                groups.map { Pick(it.name, draft.copy(groupId = it.id)) }
                            HistoryFacet.FAMILY -> HistoryFamily.entries.map { Pick(it.label(), draft.withFamily(it), it.icon) }
                            HistoryFacet.REGION -> listOf(Pick(stringResource(R.string.history_family_all), draft.withRegion(null))) +
                                MobilityRegion.entries.map { Pick(mobilityRegionName(it), draft.withRegion(it)) }
                            HistoryFacet.METHOD -> listOf(
                                Pick(stringResource(R.string.history_family_all), draft.clear(page)),
                                Pick(stringResource(R.string.fvp_method_manual),
                                    (if (draft.protocolOrExercise == FREE_VIDEO) draft.withSeries("") else draft).copy(method = HistoryMethod.MANUAL),
                                    R.drawable.ic_edit),
                                Pick(stringResource(R.string.jump_flow_video), draft.copy(method = HistoryMethod.VIDEO), R.drawable.ic_videocam),
                            )
                            else -> emptyList()
                        }
                        val query = if (page == HistoryFacet.ATHLETE || page == HistoryFacet.GROUP) ChoiceSearch() else ""
                        val matches = choices.filter { it.label.normalizeForSearch().contains(query) }
                        LazyColumn(Modifier.weight(1f, fill = false)) {
                            if (matches.isEmpty()) item { NoOptions() }
                            items(matches) { option -> ChoiceRow(option, draft, ::choose) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(Spacing.md))
        }
    }
}

@Composable
private fun FilterSummaryRow(
    title: String, value: String, active: Boolean, icon: Int, onClick: () -> Unit, modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth().semantics { contentDescription = title },
        onClick = onClick, color = colors.surfaceContainer, shape = ShapeTokens.medium,
    ) {
        Row(
            Modifier.heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Surface(color = if (active) colors.primaryContainer else colors.surfaceContainerHighest, shape = ShapeTokens.small) {
                Icon(painterResource(icon), null, Modifier.padding(8.dp).size(18.dp))
            }
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(value, Modifier.weight(1.15f), style = MaterialTheme.typography.labelLarge,
                color = if (active) colors.primary else colors.onSurfaceVariant, textAlign = TextAlign.End)
            Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(16.dp))
        }
    }
}

private data class Pick(val label: String, val next: HistoryFilters, val icon: Int? = null)

@Composable
private fun ChoiceRow(option: Pick, draft: HistoryFilters, choose: (HistoryFilters) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { choose(option.next) }.padding(horizontal = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        option.icon?.let { Icon(painterResource(it), null, Modifier.size(21.dp)) }
        Text(option.label, Modifier.weight(1f))
        if (option.next == draft) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ChoiceSearch(): String {
    var text by rememberSaveable { mutableStateOf("") }
    OutlinedTextField(
        value = text, onValueChange = { text = it }, singleLine = true,
        placeholder = { Text(stringResource(R.string.history_search_short)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_history_search), null, Modifier.size(20.dp)) },
        trailingIcon = if (text.isBlank()) null else { { ClearSearch { text = "" } } },
        shape = ShapeTokens.medium, modifier = Modifier.fillMaxWidth().padding(bottom = Spacing.xs),
    )
    return text.trim().normalizeForSearch()
}

@Composable
private fun NoOptions() {
    Text(stringResource(R.string.history_no_matches), Modifier.padding(Spacing.md))
}

@Composable
private fun ColumnScope.SeriesChoices(draft: HistoryFilters, viewModel: HistoryViewModel?, choose: (HistoryFilters) -> Unit) {
    val family = draft.family
    val showJumps = family == HistoryFamily.ALL || family == HistoryFamily.JUMP
    val showStrength = family == HistoryFamily.ALL || family == HistoryFamily.ENCODER
    val showMobility = family == HistoryFamily.ALL || family == HistoryFamily.ANGLE
    val recorded by produceState(emptyList<String>(), showStrength) {
        if (showStrength && viewModel != null) {
            try { value = viewModel.recordedExercises() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* Keep catalog order if recency is unavailable. */ }
        }
    }
    val query = if (family == HistoryFamily.JUMP) "" else ChoiceSearch()
    fun matches(label: String) = query in label.normalizeForSearch() || query == label.normalizeForSearch() + "s"
    fun option(label: String, key: String) = Pick(label, if (draft.protocolOrExercise == key) draft else draft.withSeries(key))
    val jumps = if (showJumps) ProtocolCatalog.available.filter {
        matches(stringResource(it.id.titleResource())) || matches(it.shortName) || matches(it.id.storageKey)
    } else emptyList()
    val exercises = if (showStrength) EncoderExercise.entries.sortedBy {
        recorded.indexOf(it.name).takeIf { rank -> rank >= 0 } ?: Int.MAX_VALUE
    }.map { option(stringResource(it.titleResource()), it.name) }.filter { matches(it.label) } else emptyList()
    val regions = if (showMobility) MobilityRegion.entries.filter { draft.region == null || it == draft.region }.map { region ->
        val title = mobilityRegionName(region)
        title to region.tests().map { option(stringResource(mobilityTestNameRes(it)), it.historyKey) }
            .filter { matches(title) || matches(it.label) }
    }.filter { it.second.isNotEmpty() } else emptyList()
    val free = option(stringResource(R.string.angle_chip_free_video), FREE_VIDEO)
        .takeIf { showMobility && draft.region == null && draft.method != HistoryMethod.MANUAL && matches(it.label) }
    LazyColumn(Modifier.weight(1f, fill = false)) {
        if (query.isBlank()) item {
            ChoiceRow(Pick(stringResource(R.string.history_series_all), draft.withSeries("")), draft, choose)
        }
        if (jumps.isNotEmpty()) {
            if (family == HistoryFamily.ALL) item { GroupTitle(HistoryFamily.JUMP.label()) }
            items(jumps.chunked(2)) { pair ->
                Row(Modifier.fillMaxWidth().padding(vertical = Spacing.xs), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    pair.forEach { protocol ->
                        JumpOption(protocol.id, draft.protocolOrExercise == protocol.id.storageKey, Modifier.weight(1f)) {
                            choose(option("", protocol.id.storageKey).next)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        if (exercises.isNotEmpty() && family == HistoryFamily.ALL) item { GroupTitle(HistoryFamily.ENCODER.label()) }
        items(exercises) { ChoiceRow(it, draft, choose) }
        if (free != null) item { ChoiceRow(free, draft, choose) }
        regions.forEach { (region, tests) ->
            item { GroupTitle(region) }
            items(tests) { ChoiceRow(it, draft, choose) }
        }
        if (jumps.isEmpty() && exercises.isEmpty() && regions.isEmpty() && free == null) item { NoOptions() }
    }
}

@Composable
private fun GroupTitle(label: String) {
    Text(label, Modifier.padding(vertical = Spacing.sm), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun JumpOption(protocol: ProtocolId, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val name = stringResource(protocol.titleResource())
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = selected, onClick = onClick, modifier = modifier, shape = ShapeTokens.medium,
        color = if (selected) colors.primaryContainer else colors.surfaceContainer,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(Spacing.sm)) {
            JumpIllustration(protocol, null, name, singleHeight = 76.dp, pairedHeight = 76.dp, modifier = Modifier.fillMaxWidth())
            Text(name, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun ApplyButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth().padding(top = Spacing.sm).heightIn(min = 50.dp)
        .testTag("history-apply"), enabled = enabled, shape = ShapeTokens.medium) { Text(text) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColumnScope.DateChoices(draft: HistoryFilters, today: LocalDate, choose: (HistoryFilters) -> Unit) {
    var custom by rememberSaveable { mutableStateOf(false) }
    val from = draft.dateFrom?.let(::epochDate)
    val to = draft.dateTo?.let(::epochDate)
    if (custom) {
        BackHandler { custom = false }
        val state = rememberDateRangePickerState(
            initialSelectedStartDateMillis = from?.toDatePickerMillis(),
            initialSelectedEndDateMillis = to?.takeIf { from != null }?.toDatePickerMillis(),
            selectableDates = remember(today) {
                object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long) = datePickerMillisToLocalDate(utcTimeMillis) <= today
                    override fun isSelectableYear(year: Int) = year <= today.year
                }
            },
        )
        DateRangePicker(state, Modifier.weight(1f), title = null, showModeToggle = true)
        val start = state.selectedStartDateMillis?.let(::datePickerMillisToLocalDate)
        val end = state.selectedEndDateMillis?.let(::datePickerMillisToLocalDate)
        ApplyButton(stringResource(R.string.common_apply), enabled = start != null && end != null) {
            choose(draft.copy(dateFrom = start?.let(::startOfDay), dateTo = end?.let(::endOfDay)))
        }
    } else {
        val selected = historyPeriod(from, to, today)
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            (HistoryPeriod.entries + listOf<HistoryPeriod?>(null)).chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth().padding(vertical = Spacing.xs), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    pair.forEach { period ->
                        val active = period == selected && (from != null || to != null)
                        Surface(
                            selected = active,
                            onClick = {
                                if (period == null) custom = true else choose(draft.copy(
                                    dateFrom = startOfDay(period.firstDay(today)), dateTo = endOfDay(today),
                                ))
                            },
                            shape = ShapeTokens.medium, modifier = Modifier.weight(1f).heightIn(min = 60.dp),
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            Box(Modifier.padding(Spacing.sm), contentAlignment = Alignment.Center) {
                                Text(stringResource(period?.title ?: R.string.history_custom_dates), textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
            if (from != null || to != null) TextButton(onClick = { choose(draft.clear(HistoryFacet.DATE)) }) {
                Text(stringResource(R.string.history_clear_filters))
            }
        }
    }
}

@Composable
private fun ColumnScope.MetricRange(draft: HistoryFilters, choose: (HistoryFilters) -> Unit) {
    val units = LocalUnitSystem.current
    val locale = currentAppLocale()
    val quantity = historyFilterQuantity(draft.protocolOrExercise) ?: return
    fun initial(value: Double?) = UnitAwareNumericInputState.initial(
        value?.let { MeasurementFormatting.formatInputValue(it, quantity, units, locale) }.orEmpty(), units, value,
    )
    var min by rememberSaveable(stateSaver = UnitAwareNumericInputState.Saver) { mutableStateOf(initial(draft.metricMin)) }
    var max by rememberSaveable(stateSaver = UnitAwareNumericInputState.Saver) { mutableStateOf(initial(draft.metricMax)) }
    LaunchedEffect(units, quantity) {
        min = UnitAwareNumericInputState.rebase(min, units, quantity, locale)
        max = UnitAwareNumericInputState.rebase(max, units, quantity, locale)
    }
    fun invalid(input: UnitAwareNumericInputState) =
        input.requiresReview || UnitAwareNumericInputState.hasInvalidCurrentValue(input, quantity, locale)
    val symbol = MeasurementFormatting.unit(quantity, units).symbol
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            listOf(min to R.string.history_metric_min, max to R.string.history_metric_max).forEachIndexed { index, (input, label) ->
                OutlinedTextField(
                    input.text, { value ->
                        val next = UnitAwareNumericInputState.edited(value, units, quantity, locale)
                        if (index == 0) min = next else max = next
                    },
                    modifier = Modifier.weight(1f), label = { Text(stringResource(label) + " ($symbol)") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = invalid(input),
                    supportingText = when {
                        input.requiresReview -> { { Text(stringResource(R.string.unit_input_review_required)) } }
                        invalid(input) -> { { Text(stringResource(R.string.unit_input_invalid)) } }
                        else -> null
                    },
                )
            }
        }
    }
    ApplyButton(stringResource(R.string.common_apply), enabled = !invalid(min) && !invalid(max)) {
        val low = UnitAwareNumericInputState.canonical(min, quantity, locale, units)
        val high = UnitAwareNumericInputState.canonical(max, quantity, locale, units)
        val swap = low != null && high != null && low > high
        choose(draft.copy(metricMin = if (swap) high else low, metricMax = if (swap) low else high))
    }
}

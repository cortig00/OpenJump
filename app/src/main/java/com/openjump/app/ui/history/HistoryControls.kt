package com.openjump.app.ui.history

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openjump.app.R
import com.openjump.app.data.AthleteEntity
import com.openjump.app.data.GroupEntity
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.protocol.ProtocolCatalog
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.mobility.mobilityRegionName
import com.openjump.app.ui.mobility.mobilityTestNameRes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.ui.titleResource
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal enum class HistoryFacet(val title: Int, val icon: Int) {
    MENU(R.string.history_more_filters, R.drawable.ic_history_filters),
    FAMILY(R.string.history_family, R.drawable.ic_history),
    ATHLETE(R.string.history_athlete, R.drawable.ic_people),
    GROUP(R.string.history_group, R.drawable.ic_group),
    DATE(R.string.history_date, R.drawable.ic_calendar),
    REGION(R.string.history_joint, R.drawable.ic_angles),
    SERIES(R.string.history_protocol_exercise, R.drawable.ic_jumps),
    METHOD(R.string.result_method, R.drawable.ic_videocam),
    RANGE(R.string.result_metrics, R.drawable.ic_ruler),
}

internal val HistoryFamily.icon: Int get() = when (this) {
    HistoryFamily.ALL -> R.drawable.ic_history
    HistoryFamily.JUMP -> R.drawable.ic_jumps
    HistoryFamily.ENCODER -> R.drawable.ic_encoder
    HistoryFamily.ANGLE -> R.drawable.ic_angles
}

internal fun HistoryFacet.titleFor(family: HistoryFamily): Int = if (this != HistoryFacet.SERIES) title else when (family) {
    HistoryFamily.JUMP -> R.string.history_jump_type
    HistoryFamily.ENCODER -> R.string.encoder_exercise
    HistoryFamily.ANGLE -> R.string.history_test
    HistoryFamily.ALL -> title
}

internal fun HistoryFilters.facets(coach: Boolean, rosterSize: Int, hasGroups: Boolean, quick: Boolean) = buildList {
    val athlete = coach || rosterSize > 1 || athleteId != null || unassignedOnly
    if (!quick) add(HistoryFacet.FAMILY)
    if (athlete && coach) add(HistoryFacet.ATHLETE)
    if ((coach && hasGroups) || groupId != null) add(HistoryFacet.GROUP)
    if (family == HistoryFamily.ANGLE) add(HistoryFacet.REGION)
    if (!quick || family != HistoryFamily.ALL || protocolOrExercise.isNotBlank()) add(HistoryFacet.SERIES)
    add(HistoryFacet.DATE)
    if (athlete && !coach) add(HistoryFacet.ATHLETE)
    if (family == HistoryFamily.ANGLE) add(HistoryFacet.METHOD)
    if (historyFilterQuantity(protocolOrExercise) != null && (!quick || metricMin != null || metricMax != null)) add(HistoryFacet.RANGE)
    if (quick && family == HistoryFamily.ALL) add(HistoryFacet.MENU)
}

internal fun HistoryFilters.clear(facet: HistoryFacet): HistoryFilters = when (facet) {
    HistoryFacet.ATHLETE -> copy(athleteId = null, unassignedOnly = false)
    HistoryFacet.GROUP -> copy(groupId = null)
    HistoryFacet.DATE -> copy(dateFrom = null, dateTo = null)
    HistoryFacet.SERIES -> withSeries("")
    HistoryFacet.RANGE -> copy(metricMin = null, metricMax = null)
    HistoryFacet.METHOD -> copy(method = null)
    HistoryFacet.REGION -> withRegion(null)
    HistoryFacet.FAMILY -> withFamily(HistoryFamily.ALL)
    HistoryFacet.MENU -> HistoryFilters()
}

@Composable
internal fun HistoryFilters.valueLabel(
    facet: HistoryFacet, athletes: List<AthleteEntity>, groups: List<GroupEntity>, today: LocalDate,
): String? = when (facet) {
    HistoryFacet.ATHLETE -> if (unassignedOnly) stringResource(R.string.athlete_unassigned)
        else athleteId?.let { id -> athletes.find { it.id == id }?.displayName ?: stringResource(R.string.history_athlete) }
    HistoryFacet.GROUP -> groupId?.let { id -> groups.find { it.id == id }?.name ?: stringResource(R.string.history_group) }
    HistoryFacet.FAMILY -> family.label()
    HistoryFacet.METHOD -> method?.let { stringResource(if (it == HistoryMethod.VIDEO) R.string.jump_flow_video else R.string.fvp_method_manual) }
    HistoryFacet.REGION -> region?.let { mobilityRegionName(it) }
    HistoryFacet.SERIES -> protocolOrExercise.takeIf { it.isNotBlank() }?.let { key ->
        val title = if (key == FREE_VIDEO) R.string.angle_chip_free_video else
            mobilityHistoryTest(key)?.let(::mobilityTestNameRes) ?: ProtocolCatalog.find(key)?.id?.titleResource()
                ?: EncoderExercise.entries.find { it.name == key }?.titleResource()
        title?.let { stringResource(it) } ?: key
    }
    HistoryFacet.DATE -> if (dateFrom == null && dateTo == null) null else {
        val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(currentAppLocale())
        val from = dateFrom?.let(::epochDate)
        val to = dateTo?.let(::epochDate)
        val preset = historyPeriod(from, to, today)
        when {
            preset != null -> stringResource(preset.title)
            from == null -> stringResource(R.string.history_date_to) + " " + format.format(to)
            to == null -> stringResource(R.string.history_date_from) + " " + format.format(from)
            from == to -> format.format(from)
            else -> from.format(format) + " – " + to.format(format)
        }
    }
    HistoryFacet.RANGE -> historyFilterQuantity(protocolOrExercise)?.let { quantity ->
        val units = LocalUnitSystem.current
        val locale = currentAppLocale()
        fun format(v: Double) = MeasurementFormatting.format(v, quantity, units, locale)
        when {
            metricMin != null && metricMax != null -> format(metricMin) + " – " + format(metricMax)
            metricMin != null -> "≥ " + format(metricMin)
            metricMax != null -> "≤ " + format(metricMax)
            else -> null
        }
    }
    HistoryFacet.MENU -> null
}

@Composable
internal fun HistoryFilterButton(filters: HistoryFilters, onClick: () -> Unit) {
    val count = filters.activeCount - if (filters.search.isBlank()) 0 else 1
    val colors = MaterialTheme.colorScheme
    val label = if (count > 0) stringResource(R.string.history_filters_count, count) else stringResource(R.string.history_filters)
    Surface(
        onClick = onClick, shape = ShapeTokens.medium,
        color = if (count > 0) colors.primary else colors.surfaceContainerHigh,
        modifier = Modifier.size(50.dp).testTag("history-filters"),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_history_filters), label, Modifier.size(23.dp))
            if (count > 0) Badge(Modifier.align(Alignment.TopEnd), containerColor = colors.primaryContainer) {
                Text(count.toString())
            }
        }
    }
}

@Composable
internal fun HistoryControls(
    filters: HistoryFilters, today: LocalDate, viewModel: HistoryViewModel, coachMode: Boolean,
    onOpenFilters: (HistoryFacet) -> Unit,
) {
    val athletes by viewModel.athletes.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().testTag("history-controls"), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        val hint = stringResource(R.string.history_search)
        TextField(
            value = filters.search, onValueChange = viewModel::onSearchQueryChanged,
            modifier = Modifier.fillMaxWidth().testTag("history-search").semantics { contentDescription = hint },
            singleLine = true, shape = ShapeTokens.medium,
            leadingIcon = { Icon(painterResource(R.drawable.ic_history_search), null, Modifier.size(21.dp)) },
            placeholder = { Text(stringResource(R.string.history_search_short)) },
            trailingIcon = if (filters.search.isEmpty()) null else {
                { ClearSearch { viewModel.onSearchQueryChanged("") } }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = colors.surfaceContainerHigh, unfocusedContainerColor = colors.surfaceContainer,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            ),
        )
        HistoryFamilies(filters.family) { viewModel.setFilters(filters.withFamily(it)) }
        key(filters.family) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val facets = filters.facets(coachMode, athletes.size, groups.isNotEmpty(), quick = true)
                facets.sortedByDescending { filters != filters.clear(it) && it != HistoryFacet.MENU }.forEach { facet ->
                    val value = filters.valueLabel(facet, athletes, groups, today)
                    val label = stringResource(facet.titleFor(filters.family))
                    Surface(
                        shape = ShapeTokens.full,
                        color = if (value != null) colors.secondaryContainer else colors.surfaceContainer,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                Modifier.clickable(role = Role.Button) { onOpenFilters(facet) }
                                    .heightIn(min = 48.dp).padding(horizontal = 12.dp).testTag("quick-${facet.name}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                val icon = if (facet == HistoryFacet.SERIES) filters.family.icon else facet.icon
                                Icon(painterResource(icon), null, Modifier.size(16.dp))
                                Text(value ?: label, style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 190.dp))
                            }
                            if (value != null) IconButton(onClick = { viewModel.setFilters(filters.clear(facet)) }) {
                                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.common_clear) + " " + value, Modifier.size(17.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun HistoryFamilies(selected: HistoryFamily, onSelected: (HistoryFamily) -> Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        HistoryFamily.entries.forEach { family ->
            val active = family == selected
            val colors = MaterialTheme.colorScheme
            val tint by animateColorAsState(if (active) colors.primaryContainer else Color.Transparent, label = "category")
            val fullName = family.label()
            Surface(
                modifier = Modifier.weight(1f).testTag("history-family-${family.name}")
                    .selectable(active, role = Role.Tab) { onSelected(family) }.semantics { contentDescription = fullName },
                shape = ShapeTokens.medium, color = tint,
                contentColor = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 7.dp)) {
                    Icon(painterResource(family.icon), null, Modifier.size(22.dp))
                    Text(when (family) {
                        HistoryFamily.ANGLE -> stringResource(R.string.mobility_title)
                        HistoryFamily.ENCODER -> stringResource(R.string.history_short_strength)
                        else -> fullName
                    }, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun ClearSearch(onClear: () -> Unit) {
    IconButton(onClick = onClear) {
        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.common_clear), Modifier.size(20.dp))
    }
}

package com.openjump.app.ui.groups

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.openjump.app.OpenJumpApp
import com.openjump.app.R
import com.openjump.app.data.AthleteEntity
import com.openjump.app.data.GroupEntity
import com.openjump.app.data.GroupRepository
import com.openjump.app.ui.components.AthleteAvatar
import com.openjump.app.ui.components.EmptyState
import com.openjump.app.ui.components.OpenJumpTopAppBar
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.Spacing
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class GroupsViewModel(private val groups: GroupRepository, private val athletes: com.openjump.app.data.AthleteRepository) : ViewModel() {
    // Con conteo agregado en SQL: la tarjeta muestra cuantos atletas tiene cada grupo sin cargar entidades Athlete.
    val groupList: StateFlow<List<com.openjump.app.data.GroupWithActiveMemberCount>> = groups.allWithActiveMemberCount().stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList(),
    )
    val activeAthletes: StateFlow<List<AthleteEntity>> = athletes.active().stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList(),
    )

    fun create(name: String, notes: String, athleteIds: Set<Long>) = viewModelScope.launch {
        groups.createWithMemberships(name, notes, athleteIds.toList())
    }

    fun update(group: GroupEntity, name: String, notes: String, athleteIds: Set<Long>) = viewModelScope.launch {
        groups.updateWithMemberships(group, name, notes, athleteIds.toList())
    }

    fun members(groupId: Long, onResult: (List<AthleteEntity>) -> Unit) = viewModelScope.launch {
        onResult(groups.members(groupId))
    }

    fun observeDetail(groupId: Long) = groups.observeDetail(groupId)

    fun archive(id: Long) = viewModelScope.launch { groups.archive(id) }
    fun restore(id: Long) = viewModelScope.launch { groups.restore(id) }
    fun removeMember(groupId: Long, athleteId: Long) = viewModelScope.launch {
        groups.removeMembership(groupId, athleteId)
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as OpenJumpApp
                GroupsViewModel(app.groupRepository, app.athleteRepository)
            }
        }
    }
}

@Composable
fun GroupsScreen(
    viewModel: GroupsViewModel,
    onBack: () -> Unit,
    onGroupSelected: (Long) -> Unit,
) {
    val groups by viewModel.groupList.collectAsStateWithLifecycle()
    val athletes by viewModel.activeAthletes.collectAsStateWithLifecycle()
    var showArchived by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<GroupEntity?>(null) }
    var creating by remember { mutableStateOf(false) }
    var archiveCandidate by remember { mutableStateOf<GroupEntity?>(null) }
    val visible = remember(groups, showArchived) {
        groups.filter { (it.group.archivedAt != null) == showArchived }
    }

    if (archiveCandidate != null) {
        AlertDialog(
            onDismissRequest = { archiveCandidate = null },
            title = { Text(stringResource(R.string.group_archive_title)) },
            text = { Text(stringResource(R.string.group_archive_message)) },
            dismissButton = { TextButton(onClick = { archiveCandidate = null }) { Text(stringResource(R.string.common_cancel)) } },
            confirmButton = {
                TextButton(onClick = {
                    archiveCandidate?.let { viewModel.archive(it.id) }
                    archiveCandidate = null
                }) { Text(stringResource(R.string.common_confirm)) }
            },
        )
    }

    if (creating || editing != null) {
        GroupEditor(
            group = editing,
            athletes = athletes,
            loadMembers = { id, callback -> viewModel.members(id, callback) },
            onCancel = { creating = false; editing = null },
            onSave = { name, notes, selected ->
                editing?.let { viewModel.update(it, name, notes, selected) }
                    ?: viewModel.create(name, notes, selected)
                creating = false
                editing = null
            },
        )
    } else {
        Scaffold(topBar = {
            OpenJumpTopAppBar(
                title = stringResource(R.string.groups_title),
                onNavigationClick = onBack,
                navigationContentDescription = stringResource(R.string.common_back),
                iconBadge = R.drawable.ic_group,
                actions = {
                    TextButton(onClick = { creating = true }) { Text(stringResource(R.string.group_add)) }
                },
            )
        }) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                PrimaryTabRow(selectedTabIndex = if (showArchived) 1 else 0) {
                    Tab(!showArchived, { showArchived = false }, text = { Text(stringResource(R.string.group_active)) })
                    Tab(showArchived, { showArchived = true }, text = { Text(stringResource(R.string.group_archived)) })
                }
                if (visible.isEmpty()) {
                    EmptyState(
                        title = stringResource(R.string.groups_title),
                        body = stringResource(R.string.group_empty_body),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.screenHorizontal),
                    )
                } else {
                    LazyColumn(
                        Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(
                            start = Spacing.screenHorizontal,
                            end = Spacing.screenHorizontal,
                            bottom = Spacing.xl,
                        ),
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        items(visible, key = { it.group.id }) { entry ->
                            val group = entry.group
                            val activeMembers = entry.activeMemberCount
                            var menuOpen by remember(group.id) { mutableStateOf(false) }
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = com.openjump.app.ui.theme.ShapeTokens.large,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                            ) {
                                ListItem(
                                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                    modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { onGroupSelected(group.id) },
                                    headlineContent = { Text(group.name, style = OpenJumpTypes.SectionTitle) },
                                    supportingContent = {
                                        Text(
                                            group.notes ?: pluralStringResource(
                                                R.plurals.group_members_count,
                                                activeMembers,
                                                activeMembers,
                                            ),
                                        )
                                    },
                                    trailingContent = {
                                        Box {
                                            val moreDescription = stringResource(R.string.encoder_reference_more_options)
                                            IconButton(
                                                onClick = { menuOpen = true },
                                                modifier = Modifier.semantics { contentDescription = moreDescription },
                                            ) {
                                                GroupOverflowDotsIcon()
                                            }
                                            DropdownMenu(
                                                expanded = menuOpen,
                                                onDismissRequest = { menuOpen = false },
                                            ) {
                                                if (showArchived) {
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.group_restore)) },
                                                        onClick = {
                                                            menuOpen = false
                                                            viewModel.restore(group.id)
                                                        },
                                                    )
                                                } else {
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.group_edit)) },
                                                        onClick = {
                                                            menuOpen = false
                                                            editing = group
                                                        },
                                                    )
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                stringResource(R.string.group_archive),
                                                                color = MaterialTheme.colorScheme.error,
                                                            )
                                                        },
                                                        onClick = {
                                                            menuOpen = false
                                                            archiveCandidate = group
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
}

@Composable
private fun GroupEditor(
    group: GroupEntity?,
    athletes: List<AthleteEntity>,
    loadMembers: (Long, (List<AthleteEntity>) -> Unit) -> Unit,
    onCancel: () -> Unit,
    onSave: (String, String, Set<Long>) -> Unit,
) {
    var name by remember(group?.id) { mutableStateOf(group?.name.orEmpty()) }
    var notes by remember(group?.id) { mutableStateOf(group?.notes.orEmpty()) }
    var selected by remember(group?.id) { mutableStateOf(emptySet<Long>()) }
    var membersLoaded by remember(group?.id) { mutableStateOf(group == null) }
    LaunchedEffect(group?.id) {
        if (group != null) loadMembers(group.id) { members ->
            selected = members.map { it.id }.toSet()
            membersLoaded = true
        }
    }
    Scaffold(
        topBar = {
            OpenJumpTopAppBar(
                title = stringResource(if (group == null) R.string.group_add_title else R.string.group_edit_title),
                onNavigationClick = onCancel,
                navigationContentDescription = stringResource(R.string.common_back),
            )
        },
        bottomBar = {
            Surface(modifier = Modifier.fillMaxWidth(), tonalElevation = 3.dp) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .imePadding()
                            .navigationBarsPadding()
                            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        OutlinedButton(onClick = onCancel, Modifier.weight(1f).heightIn(min = 52.dp)) {
                            Text(stringResource(R.string.common_cancel))
                        }
                        Button(
                            onClick = { onSave(name.trim(), notes.trim(), selected) },
                            enabled = name.isNotBlank() && membersLoaded,
                            modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                        ) {
                            Text(stringResource(R.string.group_save))
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = Spacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.group_name)) }, singleLine = true)
            OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.group_notes)) }, minLines = 2)
            Text(stringResource(R.string.group_select_athletes), style = OpenJumpTypes.SectionTitle, modifier = Modifier.padding(top = Spacing.md))
            if (athletes.isEmpty()) {
                Text(stringResource(R.string.group_no_active_athletes))
            } else {
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    items(athletes, key = { it.id }) { athlete ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                                selected = if (athlete.id in selected) selected - athlete.id else selected + athlete.id
                            }.semantics { role = Role.Checkbox },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = athlete.id in selected, onCheckedChange = null)
                            AthleteAvatar(athlete.displayName, athlete.avatarKey, size = 40.dp)
                            Text(athlete.displayName, Modifier.padding(start = Spacing.sm))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GroupDetailScreen(
    groupId: Long,
    viewModel: GroupsViewModel,
    onBack: () -> Unit,
    onAthleteSelected: (Long) -> Unit,
    onTesting: (Long) -> Unit = {},
) {
    var detailLoaded by remember(groupId) { mutableStateOf(false) }
    var detail by remember(groupId) { mutableStateOf<com.openjump.app.data.GroupWithMembers?>(null) }
    var showOverflowMenu by remember(groupId) { mutableStateOf(false) }
    var confirmArchive by remember(groupId) { mutableStateOf(false) }
    LaunchedEffect(groupId) {
        viewModel.observeDetail(groupId).collect { value ->
            detail = value
            detailLoaded = true
        }
    }
    val group = detail
    if (!detailLoaded) {
        Scaffold(
            topBar = {
                OpenJumpTopAppBar(
                    title = stringResource(R.string.groups_title),
                    onNavigationClick = onBack,
                    navigationContentDescription = stringResource(R.string.common_back),
                )
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        return
    }
    if (group == null) {
        Scaffold(
            topBar = {
                OpenJumpTopAppBar(
                    title = stringResource(R.string.groups_title),
                    onNavigationClick = onBack,
                    navigationContentDescription = stringResource(R.string.common_back),
                )
            },
        ) { padding ->
            EmptyState(
                stringResource(R.string.group_missing),
                stringResource(R.string.group_missing_body),
                Modifier.fillMaxSize().padding(padding),
            )
        }
        return
    }
    if (confirmArchive) {
        AlertDialog(
            onDismissRequest = { confirmArchive = false },
            title = { Text(stringResource(R.string.group_archive_title)) },
            text = { Text(stringResource(R.string.group_archive_message)) },
            dismissButton = {
                TextButton(onClick = { confirmArchive = false }) { Text(stringResource(R.string.common_cancel)) }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmArchive = false
                    viewModel.archive(groupId)
                }) {
                    Text(stringResource(R.string.common_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
        )
    }
    Scaffold(
        topBar = {
            OpenJumpTopAppBar(
                title = group.group.name,
                onNavigationClick = onBack,
                navigationContentDescription = stringResource(R.string.common_back),
                actions = {
                    if (group.group.archivedAt == null) {
                        Box {
                            val moreDescription = stringResource(R.string.encoder_reference_more_options)
                            IconButton(
                                onClick = { showOverflowMenu = true },
                                modifier = Modifier.semantics { contentDescription = moreDescription },
                            ) {
                                GroupOverflowDotsIcon()
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false },
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            stringResource(R.string.group_archive),
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        confirmArchive = true
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(modifier = Modifier.fillMaxWidth(), tonalElevation = 3.dp) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.sm),
                    ) {
                        if (group.group.archivedAt != null) {
                            Button(
                                onClick = { viewModel.restore(groupId) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            ) { Text(stringResource(R.string.group_restore)) }
                        } else {
                            Button(
                                onClick = { onTesting(groupId) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            ) { Text(stringResource(R.string.testing_create)) }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = Spacing.screenHorizontal)) {
            if (!group.group.notes.isNullOrBlank()) {
                Text(
                    group.group.notes,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = Spacing.sm),
                )
            }
            Text(stringResource(R.string.group_members), style = OpenJumpTypes.SectionTitle, modifier = Modifier.padding(top = Spacing.md, bottom = Spacing.sm))
            if (group.members.isEmpty()) {
                Text(stringResource(R.string.group_no_members))
            } else {
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    items(group.members, key = { it.id }) { athlete ->
                        ListItem(
                            modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { onAthleteSelected(athlete.id) },
                            headlineContent = { Text(athlete.displayName) },
                            leadingContent = { AthleteAvatar(athlete.displayName, athlete.avatarKey) },
                            supportingContent = if (athlete.archivedAt != null) {
                                { Text(stringResource(R.string.group_archived_member)) }
                            } else null,
                            trailingContent = if (group.group.archivedAt == null) {
                                {
                                    TextButton(
                                        onClick = { viewModel.removeMember(groupId, athlete.id) },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) { Text(stringResource(R.string.group_remove_member)) }
                                }
                            } else null,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupOverflowDotsIcon() {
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

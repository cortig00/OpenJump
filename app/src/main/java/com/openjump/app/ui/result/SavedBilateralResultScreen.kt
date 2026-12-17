package com.openjump.app.ui.result

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.openjump.app.R
import com.openjump.app.ui.components.OpenJumpTopAppBar
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.ui.titleResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedBilateralResultRoute(
    assessmentId: Long,
    onBack: () -> Unit,
    onDeleted: (() -> Unit)? = null,
    onAttemptSelected: ((Int) -> Unit)? = null,
    attemptOrdinal: Int? = null,
    viewModel: SavedBilateralResultViewModel = viewModel(factory = SavedBilateralResultViewModel.factory(assessmentId)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val deleting by viewModel.deleting.collectAsStateWithLifecycle()
    val deleteFailed by viewModel.deleteFailed.collectAsStateWithLifecycle()
    val noteState by viewModel.noteState.collectAsStateWithLifecycle()
    var editNote by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = deleting || noteState.saving) {}

    when (val current = state) {
        SavedBilateralState.Loading -> Scaffold(
            topBar = {
                OpenJumpTopAppBar(
                    title = stringResource(R.string.protocol_bilateral_title),
                    onNavigationClick = onBack,
                    navigationContentDescription = stringResource(R.string.common_back),
                )
            },
        ) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator()
                Text(
                    stringResource(R.string.result_loading),
                    modifier = Modifier.padding(top = Spacing.md),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        is SavedBilateralState.Content -> if (attemptOrdinal == null) {
            BilateralSavedResultScreen(
                model = current.model,
                onBack = { if (!deleting && !noteState.saving) onBack() },
                onAttemptSelected = onAttemptSelected,
                onDelete = onDeleted?.let { { confirmDelete = true } },
                deleting = deleting,
                noteEnabled = !deleting && !noteState.saving,
                onNoteEdit = { editNote = true },
                onNoteDelete = { editNote = true },
            )
        } else {
            current.model.attempts.firstOrNull { it.attempt.ordinal == attemptOrdinal }?.let { attemptModel ->
                val sideLabel = attemptModel.attempt.side?.let { stringResource(it.titleResource()) }
                val subtitle = sideLabel?.let { "$it · #${attemptOrdinal + 1}" }
                Scaffold(
                    topBar = {
                        OpenJumpTopAppBar(
                            title = stringResource(attemptModel.protocolId.titleResource()),
                            subtitle = subtitle,
                            onNavigationClick = onBack,
                            navigationContentDescription = stringResource(R.string.common_back),
                        )
                    },
                ) { padding ->
                    JumpResultTabbedContent(
                        model = attemptModel,
                        modifier = Modifier.fillMaxSize().padding(padding),
                        showNotes = false,
                    )
                }
            } ?: BilateralError(R.string.result_not_found, body = R.string.result_not_found_body, onBack = onBack)
        }
        SavedBilateralState.Missing -> BilateralError(
            title = R.string.result_not_found,
            body = R.string.result_not_found_body,
            onBack = onBack,
        )
        SavedBilateralState.Error -> BilateralError(
            title = R.string.result_open_error,
            body = R.string.bilateral_open_error,
            actionLabel = R.string.common_retry,
            onBack = viewModel::load,
            secondaryAction = onBack,
            secondaryLabel = R.string.common_back,
            onNavigateBack = onBack,
        )
    }

    if (editNote) {
        ResultNoteDialog(
            state = noteState,
            onDraftChange = viewModel::editNote,
            onSave = { viewModel.saveNote { editNote = false } },
            onDelete = if ((state as? SavedBilateralState.Content)?.model?.note != null) {{ viewModel.deleteNote { editNote = false } }} else null,
            onRetry = { viewModel.retryNote { editNote = false } },
            onDismiss = { editNote = false },
        )
    }

    if (confirmDelete && onDeleted != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.result_delete_title)) },
            text = { Text(stringResource(R.string.result_delete_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        viewModel.delete(onDeleted)
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        stringResource(R.string.result_delete_action),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmDelete = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    if (deleteFailed && onDeleted != null) {
        AlertDialog(
            onDismissRequest = viewModel::acknowledgeDeleteFailure,
            title = { Text(stringResource(R.string.result_delete_title)) },
            text = { Text(stringResource(R.string.result_delete_error)) },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.delete(onDeleted) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.common_retry))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::acknowledgeDeleteFailure,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BilateralError(
    title: Int,
    message: String? = null,
    body: Int? = null,
    actionLabel: Int = R.string.common_back,
    onBack: () -> Unit,
    secondaryAction: (() -> Unit)? = null,
    secondaryLabel: Int = R.string.common_back,
    onNavigateBack: () -> Unit = secondaryAction ?: onBack,
) {
    Scaffold(
        topBar = {
            OpenJumpTopAppBar(
                title = stringResource(R.string.protocol_bilateral_title),
                onNavigationClick = onNavigateBack,
                navigationContentDescription = stringResource(R.string.common_back),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(Spacing.xl),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(title),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            Text(
                message ?: stringResource(body ?: R.string.result_not_found_body),
                modifier = Modifier.padding(top = Spacing.sm),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Button(
                onClick = onBack,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.lg)
                    .heightIn(min = 52.dp),
            ) { Text(stringResource(actionLabel)) }
            secondaryAction?.let { action ->
                OutlinedButton(
                    onClick = action,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Spacing.sm)
                        .heightIn(min = 48.dp),
                ) {
                    Text(stringResource(secondaryLabel))
                }
            }
        }
    }
}

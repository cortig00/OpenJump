package com.openjump.app.ui.result

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.protocol.NoteNormalizer
import com.openjump.app.ui.theme.Spacing

@Composable
internal fun ResultNoteDialog(
    state: ResultNotesState,
    onDraftChange: (String) -> Unit,
    onSave: () -> Unit,
    onDelete: (() -> Unit)?,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmDeleteNote by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!state.saving) onDismiss() },
        title = { Text(stringResource(R.string.result_notes_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                OutlinedTextField(
                    value = state.draft,
                    onValueChange = { onDraftChange(it.take(NoteNormalizer.MAX_LENGTH)) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.saving,
                    minLines = 3,
                    label = { Text(stringResource(R.string.result_notes_optional)) },
                    placeholder = { Text(stringResource(R.string.result_notes_hint)) },
                    supportingText = {
                        Text(
                            stringResource(R.string.result_notes_counter, state.draft.length, NoteNormalizer.MAX_LENGTH),
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        )
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Text,
                        imeAction = ImeAction.None,
                        capitalization = KeyboardCapitalization.Sentences,
                    ),
                )
                state.error?.let {
                    Text(
                        stringResource(R.string.result_notes_error),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (onDelete != null) {
                    TextButton(
                        onClick = { confirmDeleteNote = true },
                        enabled = !state.saving,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            stringResource(R.string.result_notes_delete),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (state.error != null) {
                TextButton(
                    onClick = onRetry,
                    enabled = !state.saving,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.common_retry)) }
            } else {
                TextButton(
                    onClick = onSave,
                    enabled = !state.saving,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.result_notes_save)) }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.saving,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.common_cancel)) }
        },
    )

    if (confirmDeleteNote && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDeleteNote = false },
            title = { Text(stringResource(R.string.result_notes_delete)) },
            text = { Text(stringResource(R.string.result_notes_delete_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDeleteNote = false
                        onDelete()
                    },
                    enabled = !state.saving,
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
                    onClick = { confirmDeleteNote = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}

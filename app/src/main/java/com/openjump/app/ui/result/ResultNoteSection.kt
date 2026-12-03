package com.openjump.app.ui.result

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.protocol.NoteNormalizer
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing

/**
 * Shared note section. Live results collapse to a compact "+ Add note" row until tapped
 * (or pre-populated), keeping the result screen uncluttered; saved results use an explicit dialog.
 */
@Composable
internal fun ResultNotesSection(
    note: String?,
    onNoteChange: ((String) -> Unit)?,
    enabled: Boolean,
    onEdit: (() -> Unit)?,
    onDelete: (() -> Unit)?,
) {
    if (onNoteChange != null) {
        var expanded by rememberSaveable { mutableStateOf(!note.isNullOrBlank()) }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = ShapeTokens.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            if (!expanded && note.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(enabled = enabled, role = Role.Button) { expanded = true }
                        .semantics { role = Role.Button }
                        .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "+ ${stringResource(R.string.result_notes_add)}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        stringResource(R.string.result_notes_optional),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Column(
                    modifier = Modifier.padding(Spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    Text(stringResource(R.string.result_notes_title), style = OpenJumpTypes.SectionTitle)
                    OutlinedTextField(
                        value = note.orEmpty(),
                        onValueChange = { onNoteChange(it.take(NoteNormalizer.MAX_LENGTH)) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = enabled,
                        minLines = 2,
                        label = { Text(stringResource(R.string.result_notes_optional)) },
                        placeholder = { Text(stringResource(R.string.result_notes_hint)) },
                        supportingText = {
                            Text(stringResource(R.string.result_notes_counter, note.orEmpty().length, NoteNormalizer.MAX_LENGTH))
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.None,
                            capitalization = KeyboardCapitalization.Sentences,
                        ),
                    )
                }
            }
        }
    } else if (note == null && onEdit != null) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = ShapeTokens.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(enabled = enabled, role = Role.Button, onClick = onEdit)
                    .semantics { role = Role.Button }
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "+ ${stringResource(R.string.result_notes_add)}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    stringResource(R.string.result_notes_empty),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    } else {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = ShapeTokens.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier.padding(Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Text(stringResource(R.string.result_notes_title), style = OpenJumpTypes.SectionTitle)
                Text(
                    note ?: stringResource(R.string.result_notes_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (onEdit != null || onDelete != null) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        onEdit?.let { action ->
                            TextButton(onClick = action, enabled = enabled) {
                                Text(stringResource(if (note == null) R.string.result_notes_add else R.string.result_notes_edit))
                            }
                        }
                        if (note != null) {
                            onDelete?.let { action ->
                                TextButton(onClick = action, enabled = enabled) {
                                    Text(stringResource(R.string.result_notes_delete), color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

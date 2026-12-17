package com.openjump.app.ui.result

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.protocol.NoteNormalizer
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing

/**
 * Shared note section. Live results collapse to a compact add-note row until tapped
 * (or pre-populated); saved results expose a single-tap tonal quick card (matching Encoder)
 * that opens the note editor dialog (with confirmed delete inside).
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
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.result_notes_add),
                        modifier = Modifier.weight(1f),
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
                    Text(
                        stringResource(R.string.result_notes_title),
                        modifier = Modifier.semantics { heading() },
                        style = OpenJumpTypes.SectionTitle,
                        fontWeight = FontWeight.SemiBold,
                    )
                    OutlinedTextField(
                        value = note.orEmpty(),
                        onValueChange = { onNoteChange(it.take(NoteNormalizer.MAX_LENGTH)) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = enabled,
                        minLines = 2,
                        label = { Text(stringResource(R.string.result_notes_optional)) },
                        placeholder = { Text(stringResource(R.string.result_notes_hint)) },
                        supportingText = {
                            Text(
                                stringResource(R.string.result_notes_counter, note.orEmpty().length, NoteNormalizer.MAX_LENGTH),
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            )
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
    } else if (onEdit != null) {
        val hasNote = !note.isNullOrBlank()
        Surface(
            onClick = onEdit,
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            shape = ShapeTokens.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.result_notes_title),
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (hasNote) note else stringResource(R.string.encoder_notes_add_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    painter = painterResource(R.drawable.ic_edit),
                    contentDescription = stringResource(
                        if (hasNote) R.string.result_notes_edit else R.string.result_notes_add,
                    ),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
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
                Text(
                    stringResource(R.string.result_notes_title),
                    modifier = Modifier.semantics { heading() },
                    style = OpenJumpTypes.SectionTitle,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    note ?: stringResource(R.string.result_notes_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

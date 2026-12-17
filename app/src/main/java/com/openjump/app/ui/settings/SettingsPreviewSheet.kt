package com.openjump.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.settings.ExperienceMode
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing

@Composable
internal fun ExperienceModeSheet(
    selected: ExperienceMode,
    onDismiss: () -> Unit,
    onSelected: (ExperienceMode) -> Unit,
) {
    SettingsPreviewSheet(
        title = stringResource(R.string.mode_title),
        tag = "settings-mode-sheet",
        onDismiss = onDismiss,
    ) {
        PreviewChoices(
            title = stringResource(R.string.onboarding_mode_prompt),
            options = ExperienceMode.entries,
            selected = selected,
            tag = "settings-mode",
            label = { stringResource(if (it == ExperienceMode.PERSONAL) R.string.mode_personal else R.string.mode_coach) },
            description = { mode ->
                stringResource(
                    if (mode == ExperienceMode.PERSONAL) R.string.onboarding_mode_personal_body
                    else R.string.onboarding_mode_coach_body,
                )
            },
            onSelect = onSelected,
        ) { mode ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Image(
                    painterResource(
                        if (mode == ExperienceMode.PERSONAL) R.drawable.avatar_frog_jump else R.drawable.avatar_frog_coach,
                    ),
                    contentDescription = null,
                    modifier = Modifier.padding(top = Spacing.sm).size(78.dp).clip(CircleShape),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsPreviewSheet(
    title: String,
    tag: String,
    onDismiss: () -> Unit,
    titleTag: String = "$tag-title",
    content: @Composable () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = Spacing.screenHorizontal)
                .padding(bottom = Spacing.lg)
                .testTag(tag),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    modifier = Modifier.weight(1f).testTag(titleTag),
                    style = MaterialTheme.typography.headlineSmall,
                )
                IconButton(onClick = onDismiss) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.video_source_close))
                }
            }
            content()
        }
    }
}

@Composable
internal fun <T : Enum<T>> PreviewChoices(
    title: String,
    options: List<T>,
    selected: T,
    tag: String,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    description: (@Composable (T) -> String)? = null,
    preview: @Composable (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(title, style = OpenJumpTypes.SectionTitle)
        BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
            val stacked = maxWidth < 310.dp || LocalDensity.current.fontScale > 1.3f
            @Composable
            fun Caption(option: T) {
                val alignment = if (stacked) TextAlign.Start else TextAlign.Center
                Column(
                    modifier = if (stacked) Modifier.padding(start = Spacing.sm, end = 36.dp, top = Spacing.sm, bottom = Spacing.sm)
                        else Modifier.padding(horizontal = if (description != null) Spacing.md else Spacing.xs, vertical = Spacing.sm),
                    horizontalAlignment = if (stacked) Alignment.Start else Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Text(
                        label(option),
                        style = if (description != null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
                        textAlign = alignment,
                    )
                    if (description != null) {
                        Text(
                            description(option),
                            style = OpenJumpTypes.Secondary,
                            textAlign = alignment,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            @Composable
            fun Choice(option: T, modifier: Modifier) {
                val active = option == selected
                val colors = MaterialTheme.colorScheme
                Surface(
                    modifier = modifier.testTag("$tag-${option.name.lowercase()}")
                        .selectable(active, role = Role.RadioButton, onClick = { onSelect(option) }),
                    shape = ShapeTokens.medium,
                    color = if (active) colors.primaryContainer.copy(alpha = .45f) else colors.surfaceContainerLow,
                    border = if (active) BorderStroke(2.dp, colors.primary)
                        else BorderStroke(1.dp, colors.outlineVariant),
                ) {
                    Box {
                        if (stacked) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(84.dp, 64.dp)) { preview(option) }
                                Caption(option)
                            }
                        } else {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                val height = if (description != null) 92.dp else 68.dp
                                Box(Modifier.fillMaxWidth().height(height)) { preview(option) }
                                Caption(option)
                            }
                        }
                        if (active) {
                            Icon(
                                painterResource(R.drawable.ic_check),
                                contentDescription = null,
                                modifier = Modifier.align(if (stacked) Alignment.CenterEnd else Alignment.TopEnd)
                                    .padding(6.dp).size(18.dp).background(colors.primary, CircleShape).padding(2.dp),
                                tint = colors.onPrimary,
                            )
                        }
                    }
                }
            }
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    options.forEach { Choice(it, Modifier.fillMaxWidth()) }
                }
            } else {
                Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    options.forEach { Choice(it, Modifier.weight(1f).fillMaxHeight()) }
                }
            }
        }
    }
}

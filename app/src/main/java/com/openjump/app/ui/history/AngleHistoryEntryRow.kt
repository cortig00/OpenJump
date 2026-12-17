package com.openjump.app.ui.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import com.openjump.app.ui.theme.ShapeTokens
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.data.mobility.MobilityEvaluation
import com.openjump.app.ui.mobility.mobilityTestNameRes
import com.openjump.app.ui.Formatting
import com.openjump.app.ui.theme.Spacing

/**
 * Fila de la familia Ángulos en HISTORY con la misma anatomía M3 `ListItem` que Saltos y Encoder:
 * overline de familia, recuento real de marcas como titular, atleta y fecha como soporte y menú
 * secundario `⋯` para borrado cuando [onDelete] no es nulo.
 *
 * No lee miniaturas ni imágenes, no proyecta grados y no inventa recuentos de fotogramas: un
 * análisis guardado no persiste ningún valor derivado y la lista no lo recalcula. La fila navega
 * entera; el menú `⋯` es la única vía de borrado y sólo existe con [onDelete] no nulo.
 *
 * El estado del menú se recuerda por la identidad persistida de la fila (fuente + id) y el callback
 * se lee siempre del último valor compuesto: un menú abierto no puede quedar aplicable a otra
 * entrada ni ejecutar un borrado que ya no corresponde.
 */
@Composable
internal fun AngleHistoryEntryRow(
    entry: AngleAnalysisHistoryEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showDivider: Boolean = false,
    onDelete: (() -> Unit)? = null,
    deleting: Boolean = false,
    timestamp: String = Formatting.dateTimeToText(entry.dateTime),
    recent: Boolean = false,
    onShare: (() -> Unit)? = null,
    onOpenEvaluation: ((MobilityEvaluation) -> Unit)? = null,
) {
    val linked = entry.evaluation
    val reading = linked?.readings?.singleOrNull()
    val rowTag = angleHistoryRowTag(entry)
    var menuExpanded by remember(rowTag) { mutableStateOf(false) }
    val currentOnDelete by rememberUpdatedState(onDelete)
    val currentOnShare by rememberUpdatedState(onShare)
    val currentOnClick by rememberUpdatedState(onClick)
    val optionsLabel = stringResource(R.string.angle_history_options)

    // Sin acciones disponibles no hay menú que ofrecer; con un borrado en vuelo el menú se cierra en
    // vez de quedar abierto sobre una acción ya reclamada.
    LaunchedEffect(onDelete == null && onShare == null, deleting) {
        if ((onDelete == null && onShare == null) || deleting) menuExpanded = false
    }

    Column(modifier = modifier.fillMaxWidth().then(if (recent) Modifier else Modifier.clip(ShapeTokens.medium))) {
        ListItem(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp)
                .clickable(role = Role.Button) {
                    if (linked != null && onOpenEvaluation != null) onOpenEvaluation(linked) else currentOnClick()
                }
                .testTag(rowTag),
            colors = ListItemDefaults.colors(
                containerColor = if (recent) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            overlineContent = {
                val label = if (linked != null) {
                    stringResource(R.string.mobility_title) + " · " + stringResource(R.string.angle_workspace_video_tile)
                } else stringResource(R.string.history_type_angle)
                HistoryRowLabel(label, HistoryFamily.ANGLE, !entry.videoUri.isNullOrBlank(), recent)
            },
            headlineContent = {
                val markCountLabel = pluralStringResource(
                    R.plurals.history_angle_count,
                    entry.markCount,
                    entry.markCount,
                )
                val defaultPrefix = stringResource(R.string.angle_default_name_prefix)
                val exerciseTitle = angleHistoryExerciseTitle(entry.firstMarkName, defaultPrefix)
                val headline = when {
                    reading != null -> stringResource(mobilityTestNameRes(reading.test))
                    exerciseTitle != null -> exerciseTitle
                    entry.firstMarkName != null -> stringResource(R.string.angle_chip_free_video)
                    else -> markCountLabel
                }
                Text(
                    headline,
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            supportingContent = {
                val athleteLabel = entry.athleteName ?: stringResource(R.string.athlete_unassigned)
                val markCountLabel = pluralStringResource(
                    R.plurals.history_angle_count,
                    entry.markCount,
                    entry.markCount,
                )
                Column(Modifier.padding(top = Spacing.xs)) {
                    if (reading != null && onOpenEvaluation != null) {
                        Text(athleteLabel)
                        Text(mobilityReadingSummary(reading), style = MaterialTheme.typography.bodyMedium.copy(
                            fontFeatureSettings = "tnum", fontWeight = FontWeight.SemiBold,
                        ))
                    } else Text(
                        if (entry.firstMarkName != null) {
                            "$athleteLabel · $markCountLabel"
                        } else {
                            athleteLabel
                        },
                    )
                    Text(
                        timestamp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            trailingContent = if (onDelete == null && onShare == null) {
                null
            } else {
                {
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            enabled = !deleting,
                            modifier = Modifier
                                .size(Spacing.xxxl)
                                .testTag(angleHistoryOptionsTag(entry))
                                .semantics { contentDescription = optionsLabel },
                        ) {
                            AngleOverflowGlyph(color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            if (currentOnShare != null) {
                                DropdownMenuItem(
                                    modifier = Modifier
                                        .heightIn(min = Spacing.xxxl)
                                        .testTag(angleHistoryShareOptionTag(entry)),
                                    enabled = !deleting,
                                    text = { Text(stringResource(R.string.result_share_action)) },
                                    leadingIcon = {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_angle_share),
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        currentOnShare?.invoke()
                                    },
                                )
                            }
                            if (currentOnDelete != null) {
                                DropdownMenuItem(
                                    modifier = Modifier
                                        .heightIn(min = Spacing.xxxl)
                                        .testTag(angleHistoryDeleteOptionTag(entry)),
                                    // Un borrado en vuelo deshabilita la acción: no hay segundo toque.
                                    enabled = !deleting,
                                    text = {
                                        Text(
                                            stringResource(R.string.result_delete_action),
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    onClick = {
                                        // Cerrar primero y ejecutar el callback vigente: la acción no
                                        // puede quedar abierta apuntando a otra entrada.
                                        menuExpanded = false
                                        currentOnDelete?.invoke()
                                    },
                                )
                            }
                        }
                    }
                }
            },
        )
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = Spacing.lg),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

/**
 * Puntos verticales del menú secundario.
 *
 * Se dibujan en vez de añadirse como recurso porque el vector de desbordamiento no existe en el set
 * actual y este slice no puede introducir recursos fuera de su lista. Es decorativo: la descripción
 * accesible la pone el propio [IconButton].
 */
@Composable
private fun AngleOverflowGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(width = Spacing.xs, height = Spacing.lg)) {
        val radius = size.width / 2f
        val centerX = size.width / 2f
        drawCircle(color = color, radius = radius, center = Offset(centerX, radius))
        drawCircle(color = color, radius = radius, center = Offset(centerX, size.height / 2f))
        drawCircle(color = color, radius = radius, center = Offset(centerX, size.height - radius))
    }
}

/**
 * Etiquetas estables de fila, menú y acción: contienen fuente persistida + id, no son texto visible
 * y sirven a las pruebas de UI para distinguir dos raíces distintas que comparten número.
 */
internal fun angleHistoryRowTag(entry: AngleAnalysisHistoryEntry): String =
    "angle-history-row-${entry.historyTagKey()}"

internal fun angleHistoryOptionsTag(entry: AngleAnalysisHistoryEntry): String =
    "angle-history-options-${entry.historyTagKey()}"

internal fun angleHistoryDeleteOptionTag(entry: AngleAnalysisHistoryEntry): String =
    "angle-history-delete-${entry.historyTagKey()}"

internal fun angleHistoryShareOptionTag(entry: AngleAnalysisHistoryEntry): String =
    "angle-history-share-${entry.historyTagKey()}"

private val ANGLE_HISTORY_TRAILING_DIGITS = Regex("\\s+\\d+$")
private val ANGLE_HISTORY_GENERIC_NAMES = setOf("ángulo", "angulo", "angle")

internal fun angleHistoryExerciseTitle(
    firstMarkName: String?,
    defaultAnglePrefix: String = "",
): String? {
    val cleaned = firstMarkName
        ?.substringBefore("·")
        ?.trim()
        ?.replace(ANGLE_HISTORY_TRAILING_DIGITS, "")
        ?.trim()
        .orEmpty()
    if (cleaned.isBlank()) return null
    val lower = cleaned.lowercase()
    if (lower in ANGLE_HISTORY_GENERIC_NAMES) return null
    val defaultLower = defaultAnglePrefix.trim().lowercase()
    if (defaultLower.isNotBlank() && lower == defaultLower) return null
    return cleaned
}

private fun AngleAnalysisHistoryEntry.historyTagKey(): String = when (source) {
    AngleHistorySource.LEGACY -> "legacy-$id"
    AngleHistorySource.MULTI_FRAME -> "v2-$id"
}

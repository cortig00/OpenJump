package com.openjump.app.ui.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.draw.clip
import com.openjump.app.ui.theme.ShapeTokens
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
import com.openjump.app.data.mobility.MobilityReading
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.ui.mobility.formatMobilityValue
import com.openjump.app.ui.mobility.mobilityDisplayDecimals
import com.openjump.app.ui.mobility.mobilityTestNameRes
import com.openjump.app.ui.mobility.mobilityUnitLabel
import com.openjump.app.ui.mobility.mobilityUnitSuffix
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.protocol.MeasurementSide
import com.openjump.app.protocol.MetricKey
import com.openjump.app.protocol.MetricUnit
import com.openjump.app.protocol.MetricValue
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.ui.Formatting
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.ui.titleResource

@Composable
fun HistoryEntryRow(
    item: MeasurementHistoryItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showDivider: Boolean = false,
    recent: Boolean = false,
    // F035: non-null only for empty Encoder rows (see isDeletableEmptyEncoderRow).
    // The row stays listed until a confirmed deletion; cancel never calls this.
    onDelete: (() -> Unit)? = null,
    deleting: Boolean = false,
    timestamp: String = Formatting.dateTimeToText(item.dateTime),
    onShare: (() -> Unit)? = null,
    selectedTest: MobilityTest? = null,
    onOpenEvaluation: ((MobilityEvaluation) -> Unit)? = null,
) {
    // Angle items own their source-specific actions and restore guards.
    if (item is MeasurementHistoryItem.Angle) {
        AngleHistoryEntryRow(
            entry = item.entry,
            recent = recent,
            onClick = onClick,
            modifier = modifier,
            showDivider = showDivider,
            onDelete = onDelete,
            deleting = deleting,
            timestamp = timestamp,
            onShare = onShare,
            onOpenEvaluation = onOpenEvaluation,
        )
        return
    }
    val presentation = historyEntryPresentation(item, recent, selectedTest)
    Column(modifier = modifier.fillMaxWidth().then(if (recent) Modifier else Modifier.clip(ShapeTokens.medium))) {
        ListItem(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp)
                .clickable(role = Role.Button, onClick = onClick),
            colors = ListItemDefaults.colors(
                containerColor = if (recent) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            overlineContent = {
                HistoryRowLabel(presentation.type, presentation.family, presentation.video, recent)
            },
            headlineContent = {
                Text(presentation.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            },
            supportingContent = {
                Column(Modifier.padding(top = Spacing.xs)) {
                    if (presentation.context.isNotEmpty()) {
                        Text(presentation.context)
                    }
                    presentation.supportingDetail?.let { detail ->
                        Text(detail, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium.copy(
                            fontFeatureSettings = "tnum", fontWeight = FontWeight.SemiBold,
                        ))
                    }
                    if (presentation.hasNotes) {
                        Text(stringResource(R.string.history_has_notes), color = MaterialTheme.colorScheme.primary, style = OpenJumpTypes.Label)
                    }
                    Text(
                        timestamp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            // El botón de borrado no puede depender del valor de la fila: un análisis de ángulos no
            // proyecta ningún valor y aun así debe ofrecer la acción (con su valor ausente).
            trailingContent = if (presentation.value == null && onDelete == null && onShare == null) {
                null
            } else {
                {
                    Column(horizontalAlignment = Alignment.End) {
                        val value = presentation.value
                        if (value != null && presentation.valuePlaceholder) {
                            // Los estados sin dato no deben competir con las cifras reales:
                            // texto secundario en vez de guion grande y en negrita. Ver F-011.
                            Text(
                                value,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = OpenJumpTypes.Secondary,
                            )
                        } else if (value != null) {
                            Text(value, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"))
                        }
                        if (onDelete != null || onShare != null) {
                            var menuOpen by remember(item) { mutableStateOf(false) }
                            val moreDescription = stringResource(R.string.encoder_reference_more_options)
                            Box {
                                IconButton(
                                    onClick = { menuOpen = true },
                                    enabled = !deleting,
                                    modifier = Modifier.semantics { contentDescription = moreDescription },
                                ) {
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
                                DropdownMenu(
                                    expanded = menuOpen,
                                    onDismissRequest = { menuOpen = false },
                                ) {
                                    if (onShare != null) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.result_share_action)) },
                                            leadingIcon = {
                                                Icon(
                                                    painter = painterResource(R.drawable.ic_angle_share),
                                                    contentDescription = null,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            },
                                            enabled = !deleting,
                                            onClick = {
                                                menuOpen = false
                                                onShare()
                                            },
                                        )
                                    }
                                    if (onDelete != null) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    stringResource(R.string.result_delete_action),
                                                    color = MaterialTheme.colorScheme.error,
                                                )
                                            },
                                            enabled = !deleting,
                                            onClick = {
                                                menuOpen = false
                                                onDelete()
                                            },
                                        )
                                    }
                                }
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

@Composable
internal fun HistoryRowLabel(label: String, family: HistoryFamily, video: Boolean, recent: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!recent) Icon(painterResource(family.icon), null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.primary)
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold,
            style = OpenJumpTypes.Label, modifier = Modifier.weight(1f, fill = false))
        if (video && !recent) Icon(painterResource(R.drawable.ic_videocam), stringResource(R.string.jump_flow_video),
            Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private data class HistoryEntryPresentation(
    val family: HistoryFamily,
    val video: Boolean = false,
    val type: String,
    val title: String,
    val context: String,
    val value: String?,
    val hasNotes: Boolean,
    val supportingDetail: String? = null,
    val valuePlaceholder: Boolean = false,
)

@Composable
internal fun mobilityReadingSummary(reading: MobilityReading): String {
    val locale = currentAppLocale()
    val suffix = mobilityUnitSuffix(reading.test, mobilityUnitLabel(reading.test))
    fun side(value: Double?) = value?.let {
        formatMobilityValue(it, locale, mobilityDisplayDecimals(reading.test)) + suffix
    } ?: "—"
    return stringResource(R.string.mobility_field_left) + " " + side(reading.left) +
        " · " + stringResource(R.string.mobility_field_right) + " " + side(reading.right)
}

@Composable
private fun historyEntryPresentation(
    item: MeasurementHistoryItem, recent: Boolean, selectedTest: MobilityTest?,
): HistoryEntryPresentation = when (item) {
    is MeasurementHistoryItem.Mobility -> {
        val readings = item.evaluation.readings
        val reading = readings.singleOrNull() ?: readings.find { it.test == selectedTest }
        HistoryEntryPresentation(
            family = HistoryFamily.ANGLE,
            type = stringResource(R.string.mobility_title) + " · " + stringResource(R.string.fvp_method_manual),
            title = reading?.let { stringResource(mobilityTestNameRes(it.test)) }
                ?: stringResource(R.string.share_studio_mobility_battery),
            context = item.athleteName,
            supportingDetail = reading?.let { mobilityReadingSummary(it) }
                ?: readings.map { stringResource(mobilityTestNameRes(it.test)) }.joinToString(" · "),
            value = null,
            hasNotes = item.evaluation.notes.isNotBlank(),
        )
    }
    is MeasurementHistoryItem.Jump -> {
        val measurement = item.measurement
        val protocol = ProtocolId.fromStorageKey(measurement.protocolId)
        val side = MeasurementSide.fromStorageKey(measurement.side)
        HistoryEntryPresentation(
            family = HistoryFamily.JUMP, video = measurement.hasVideo,
            type = stringResource(R.string.history_type_jump),
            title = protocol?.let { stringResource(it.titleResource()) } ?: measurement.protocolId,
            context = listOfNotNull(
                measurement.athleteName ?: stringResource(R.string.athlete_unassigned),
                if (protocol == ProtocolId.ASYMMETRY) stringResource(R.string.history_bilateral_best) else when (side) {
                    MeasurementSide.LEFT -> stringResource(R.string.history_side_left)
                    MeasurementSide.RIGHT -> stringResource(R.string.history_side_right)
                    null -> null
                },
            ).joinToString(" · "),
            value = formatJumpValue(
                measurement.primaryMetricValue,
                measurement.primaryMetricKey,
                measurement.primaryMetricUnit,
            ),
            hasNotes = measurement.hasNotes,
        )
    }

    is MeasurementHistoryItem.Encoder -> {
        val session = item.session
        val exercise = runCatching { EncoderExercise.valueOf(session.exercise) }.getOrNull()
        val unitSystem = LocalUnitSystem.current
        val locale = currentAppLocale()
        val load = MeasurementFormatting.format(
            session.loadKg,
            MeasurementQuantity.MASS_KG,
            unitSystem,
            locale,
        )
        val repetitions = pluralStringResource(
            R.plurals.history_valid_repetitions,
            session.validRepetitions,
            session.validRepetitions,
        )
        HistoryEntryPresentation(
            family = HistoryFamily.ENCODER, video = session.hasVideo,
            type = stringResource(R.string.history_type_encoder),
            title = exercise?.let { stringResource(it.titleResource()) } ?: session.exercise,
            context = listOf(
                session.athleteName ?: stringResource(R.string.athlete_unassigned),
                stringResource(
                    R.string.history_encoder_context,
                    load,
                    repetitions,
                ),
            ).joinToString(" · "),
            value = session.bestMcv?.let {
                MeasurementFormatting.format(
                    it,
                    MeasurementQuantity.SPEED_MPS,
                    unitSystem,
                    locale,
                )
            } ?: stringResource(R.string.common_no_valid_reps),
            valuePlaceholder = session.bestMcv == null,
            hasNotes = session.hasNotes,
        )
    }
    // La familia Ángulos NO se presenta aquí: `HistoryEntryRow` delega en `AngleHistoryEntryRow`
    // antes de llegar a este `when`. La rama se mantiene explícita para conservar la exhaustividad
    // del tipo sellado y fallar si alguien rompiera esa delegación.
    is MeasurementHistoryItem.Angle ->
        error("La familia Ángulos se presenta con AngleHistoryEntryRow")
}

/**
 * Diálogos del único camino de borrado de HISTORY: confirmación explícita del objetivo pendiente y
 * reintento tras un fallo.
 *
 * El copy es el ya traducido de borrado de resultado (`result_delete_*`), compartido por las dos
 * familias: describe exactamente lo que ocurre aquí —los datos de análisis se eliminan y el vídeo
 * importado/guardado NO se borra—, así que no se añaden cadenas nuevas ni traducciones.
 *
 * Cancelar no ejecuta ninguna acción sobre la fila: sólo cierra el diálogo. Confirmar entrega el
 * [HistoryDeleteTarget] con su familia, nunca un `Long` suelto.
 */
@Composable
internal fun HistoryDeleteDialogs(
    pending: HistoryDeleteTarget?,
    failed: HistoryDeleteTarget?,
    onConfirm: (HistoryDeleteTarget) -> Unit,
    onCancelPending: () -> Unit,
    onRetry: (HistoryDeleteTarget) -> Unit,
    onDismissFailure: () -> Unit,
) {
    if (pending != null) {
        AlertDialog(
            onDismissRequest = onCancelPending,
            title = { Text(stringResource(R.string.result_delete_title)) },
            text = { Text(stringResource(R.string.result_delete_body)) },
            confirmButton = {
                TextButton(onClick = { onConfirm(pending) }) {
                    Text(
                        stringResource(R.string.result_delete_action),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelPending) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
    if (failed != null) {
        AlertDialog(
            onDismissRequest = onDismissFailure,
            title = { Text(stringResource(R.string.result_delete_title)) },
            text = { Text(stringResource(R.string.result_delete_error)) },
            confirmButton = {
                TextButton(onClick = { onRetry(failed) }) {
                    Text(stringResource(R.string.common_retry))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissFailure) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun formatJumpValue(value: Double, keyValue: String, unitValue: String): String {
    val key = MetricKey.fromStorageKey(keyValue)
    val unit = MetricUnit.fromStorageKey(unitValue)
    if (key == null || unit == null) {
        return MeasurementFormatting.formatRawStoredValue(value, unitValue, currentAppLocale())
    }
    return MeasurementFormatting.format(
        value,
        MeasurementFormatting.quantity(MetricValue(key, value, unit)),
        LocalUnitSystem.current,
        currentAppLocale(),
        decimals = 2,
    )
}

package com.openjump.app.ui.angles

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.angles.Angle
import com.openjump.app.angles.AngleClinicalMath
import com.openjump.app.angles.AngleMarkers
import com.openjump.app.angles.AngleMeasurement
import com.openjump.app.angles.AnglePoint
import com.openjump.app.angles.AngleReadingFormula
import com.openjump.app.ui.selector.VideoCoordinateMapper
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import kotlin.math.hypot

/** Work in the original, rotated image. Zoom and pan only restrict the visible length of BC. */
internal fun referenceEndpoint(
    mapper: VideoCoordinateMapper,
    a: AnglePoint,
    b: AnglePoint,
    horizontal: Boolean,
    reuse: AngleMarkers? = null,
): AnglePoint? {
    val rect = mapper.contentRect
    val sx = (mapper.video.width - 1.0) / rect.width
    val sy = (mapper.video.height - 1.0) / rect.height
    val left = maxOf(0.0, -rect.left) * sx
    val top = maxOf(0.0, -rect.top) * sy
    val right = minOf(rect.width, mapper.viewport.width - rect.left) * sx
    val bottom = minOf(rect.height, mapper.viewport.height - rect.top) * sy
    if (b.x !in left..right || b.y !in top..bottom || a == b || !a.isFinite) return null

    // For an axis, choose the ray giving the acute or right angle. Preserve an explicit ray exactly.
    fun direction(delta: Double, before: Double, after: Double) =
        if (delta < 0 || (delta == 0.0 && before > after)) -1.0 else 1.0
    val dx = when {
        reuse != null -> reuse.c.x - reuse.b.x
        horizontal -> direction(a.x - b.x, b.x - left, right - b.x)
        else -> 0.0
    }
    val dy = when {
        reuse != null -> reuse.c.y - reuse.b.y
        horizontal -> 0.0
        else -> direction(a.y - b.y, b.y - top, bottom - b.y)
    }
    val length = hypot(dx, dy)
    if (!length.isFinite() || length == 0.0) return null
    fun limit(d: Double, before: Double, after: Double) = when {
        d > 0 -> after / d
        d < 0 -> -before / d
        else -> Double.POSITIVE_INFINITY
    }
    val scale = minOf(
        0.30 * minOf(right - left, bottom - top) / length,
        0.90 * limit(dx, b.x - left, right - b.x),
        0.90 * limit(dy, b.y - top, bottom - b.y),
    )
    if (scale * length < 1.0) return null
    return AnglePoint(b.x + dx * scale, b.y + dy * scale)
}

@Composable
private fun referenceLabel(frame: AngleMultiFrameItem, angle: Angle): String =
    stringResource(R.string.angle_multi_frame_frame_label, frame.anchor.frameIndex + 1) + " · " + angle.name

@Composable
internal fun AngleReferenceActions(
    mapper: VideoCoordinateMapper,
    points: List<AnglePoint>,
    others: List<AngleMultiFrameItem>,
    enabled: Boolean,
    onPlace: (AnglePoint) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                @Composable
                fun action(label: String, horizontal: Boolean, reuse: AngleMarkers? = null) {
                    val point = referenceEndpoint(mapper, points[0], points[1], horizontal, reuse)
                    val actionable = enabled && point != null
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        ),
                        modifier = Modifier
                            .heightIn(min = 36.dp)
                            .alpha(if (actionable) 1f else 0.45f)
                            .clip(CircleShape)
                            .clickable(
                                enabled = actionable,
                                role = Role.Button,
                                onClick = { point?.let(onPlace) },
                            )
                            .let {
                                if (reuse == null && horizontal) it.testTag("angle-ref-horizontal") else it
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                action(stringResource(R.string.angle_ref_horizontal), true)
                action(stringResource(R.string.angle_ref_vertical), false)
                for (frame in others) {
                    for (angle in frame.editor.angles) {
                        action(stringResource(R.string.angle_ref_reuse, referenceLabel(frame, angle)), false, angle.markers)
                    }
                }
            }
        }
    }
}

@Composable
internal fun AngleComparisonDialog(
    frame: AngleMultiFrameItem,
    selected: Angle,
    others: List<AngleMultiFrameItem>,
    format: (Double) -> String,
    readingFormula: AngleReadingFormula = AngleReadingFormula.DIRECT,
    formatAngleLabel: ((Angle, Double) -> String)? = null,
    dismiss: () -> Unit,
) {
    val currentRaw = (selected.measurement as AngleMeasurement.Measured).degrees
    val currentClinical = AngleClinicalMath.evaluate(selected.markers, currentRaw, readingFormula).displayDegrees
    AlertDialog(
        modifier = Modifier.testTag("angle-comparison"),
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.angle_ref_compare)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ShapeTokens.medium,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = referenceLabel(frame, selected),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = formatAngleLabel?.invoke(selected, currentRaw) ?: format(currentRaw),
                            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.angle_ref_difference),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                for (other in others) {
                    for (angle in other.editor.angles) {
                        val degrees = (angle.measurement as AngleMeasurement.Measured).degrees
                        val otherClinical = AngleClinicalMath.evaluate(angle.markers, degrees, readingFormula).displayDegrees
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = ShapeTokens.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = referenceLabel(other, angle),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        text = formatAngleLabel?.invoke(angle, degrees) ?: format(degrees),
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    Text(
                                        text = "Δ " + format(currentClinical - otherClinical),
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = dismiss) { Text(stringResource(R.string.angle_template_dialog_close)) }
        },
    )
}

package com.openjump.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.camera.JumpCameraController
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.settings.CameraSettings
import com.openjump.app.settings.WeightRulerStepOption
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.components.WeightRulerMath
import com.openjump.app.ui.components.currentGuideModel
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.jumps.CMJ_CONTACT_MS
import com.openjump.app.ui.jumps.CMJ_START_MS
import com.openjump.app.ui.jumps.CMJ_TAKEOFF_MS
import com.openjump.app.ui.jumps.JumpGuideIllustration
import com.openjump.app.ui.jumps.JumpGuidePalette
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing

private enum class JumpMarking { BASIC, ADVANCED }

@Composable
internal fun JumpMarkingSheet(advanced: Boolean, onDismiss: () -> Unit, onChange: (Boolean) -> Unit) {
    val dark = OpenJumpTheme.isDark
    val model = currentGuideModel().resolve(ProtocolId.CMJ.storageKey)
    val guide = remember(dark, model) { JumpGuideIllustration(dark, ProtocolId.CMJ, model = model) }
    val advancedLabel = stringResource(R.string.settings_jump_advanced)
    val advancedHint = stringResource(R.string.settings_jump_mark_start_description)
    // Show lift-off and impact in distinct poses at thumbnail scale.
    val events = listOf(
        Triple(CMJ_START_MS, JumpGuidePalette.startColor(dark), R.string.event_short_movement_start),
        Triple(CMJ_TAKEOFF_MS + 135f, JumpGuidePalette.takeoffColor(dark), R.string.event_takeoff),
        Triple(CMJ_CONTACT_MS + 110f, JumpGuidePalette.landingColor(dark), R.string.event_landing),
    )
    fun phases(mode: JumpMarking) = if (mode == JumpMarking.BASIC) events.drop(1) else events
    SettingsPreviewSheet(stringResource(R.string.home_jumps_title), "settings-jump-sheet", onDismiss) {
        PreviewChoices(
            title = stringResource(R.string.protocol_guide_marking),
            options = JumpMarking.entries,
            selected = if (advanced) JumpMarking.ADVANCED else JumpMarking.BASIC,
            tag = "settings-jump",
            label = { stringResource(if (it == JumpMarking.BASIC) R.string.settings_jump_basic else R.string.settings_jump_advanced) },
            description = { mode -> phases(mode).map { stringResource(it.third) }.joinToString(" · ") },
            onSelect = { onChange(it == JumpMarking.ADVANCED) },
        ) { mode ->
            val markers = phases(mode)
            Canvas(Modifier.fillMaxSize().padding(start = 4.dp, end = 4.dp, top = 10.dp, bottom = 8.dp)) {
                val slot = size.width / markers.size
                markers.forEachIndexed { index, (time, color) ->
                    val width = minOf(slot, size.height * .45f)
                    val x = slot * (index + .5f)
                    drawIntoCanvas {
                        val canvas = it.nativeCanvas
                        canvas.save()
                        canvas.translate(x - width / 2f, 0f)
                        guide.drawPreview(canvas, time, width, size.height * .94f)
                        canvas.restore()
                    }
                    drawCircle(color, 2.5.dp.toPx(), Offset(x, size.height))
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(advancedLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(advancedHint, style = OpenJumpTypes.Secondary, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun CameraFpsSheet(
    jumpFps: Int,
    encoderFps: Int,
    onJumpFpsSelected: (Int) -> Unit,
    onEncoderFpsSelected: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val known = remember { JumpCameraController.knownFrameRates() }
    SettingsPreviewSheet(stringResource(R.string.settings_camera_fps_title), "settings-camera-fps-sheet", onDismiss,
        titleTag = "settings-fps-picker-title") {
        FrameRateCard(stringResource(R.string.home_jumps_title), "settings-fps-jumps", jumpFps, known, onJumpFpsSelected)
        FrameRateCard(stringResource(R.string.home_encoder_title), "settings-fps-encoder", encoderFps, known, onEncoderFpsSelected)
        val notes = buildList<String> {
            if (jumpFps == CameraSettings.AUTO || encoderFps == CameraSettings.AUTO) {
                add(stringResource(R.string.settings_fps_auto_hint))
            }
            if (known == null) add(stringResource(R.string.settings_fps_pending))
            else CameraSettings.PRODUCT_FPS.filterNot { it in known }.forEach {
                add(stringResource(R.string.settings_fps_unavailable, it))
            }
        }
        if (notes.isNotEmpty()) {
            Text(notes.joinToString("\n"), style = OpenJumpTypes.Secondary, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun FrameRateCard(
    title: String, tag: String, selected: Int, known: Set<Int>?, onSelect: (Int) -> Unit,
) {
    val unavailable = CameraSettings.PRODUCT_FPS.filter { known != null && it !in known }
    Column(Modifier.testTag(tag), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SettingsGroup(title) {
            Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                ChoiceGrid(
                    options = listOf(CameraSettings.AUTO) + CameraSettings.PRODUCT_FPS,
                    selected = selected,
                    tag = tag,
                    enabled = { it !in unavailable },
                    label = { if (it == CameraSettings.AUTO) stringResource(R.string.camera_fps_auto) else it.toString() },
                    onSelect = onSelect,
                )
                if (selected in unavailable) {
                    Text(stringResource(R.string.settings_fps_unavailable, selected), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                } else if (selected != CameraSettings.AUTO) {
                    val accent = MaterialTheme.colorScheme.primary
                    // A fixed 50 ms window keeps the spacing comparable across both rows.
                    Canvas(Modifier.fillMaxWidth().height(16.dp)) {
                        val count = selected / 20
                        val stroke = 3.dp.toPx()
                        repeat(count + 1) { index ->
                            val x = stroke + (size.width - 2 * stroke) * index / count
                            drawLine(accent, Offset(x, 0f), Offset(x, size.height), stroke)
                        }
                    }
                    Text(stringResource(R.string.settings_frame_interval, 1000.0 / selected),
                        style = MaterialTheme.typography.labelLarge, color = accent)
                }
            }
        }
    }
}

@Composable
internal fun WeightStepChoices(selected: WeightRulerStepOption, onSelect: (WeightRulerStepOption) -> Unit) {
    val units = LocalUnitSystem.current
    val symbol = MeasurementFormatting.unit(MeasurementQuantity.MASS_KG, units).symbol
    val locale = currentAppLocale()
    Column(Modifier.padding(Spacing.md).testTag("settings-weight-step"), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(stringResource(R.string.settings_weight_step_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.settings_weight_step_summary), style = OpenJumpTypes.Secondary, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ChoiceGrid(
            options = WeightRulerStepOption.entries, selected = selected, tag = "settings-step",
            label = { "${WeightRulerMath.formatCompactNumber(it.stepFor(units.mass), locale)} $symbol" },
            onSelect = onSelect,
        )
    }
}

@Composable
private fun <T> ChoiceGrid(
    options: List<T>, selected: T, tag: String, enabled: (T) -> Boolean = { true },
    label: @Composable (T) -> String, onSelect: (T) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val labels = options.map { label(it) }
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        val scale = LocalDensity.current.fontScale
        val columns = if (maxWidth < 274.dp * scale || labels.any { it.length > 7 }) 2 else 4
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            options.indices.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    row.forEach { index ->
                        val option = options[index]
                        val active = option == selected
                        val available = enabled(option)
                        Surface(
                            modifier = Modifier.weight(1f).testTag("$tag-$option")
                                .selectable(active, enabled = available, role = Role.RadioButton) { onSelect(option) },
                            shape = ShapeTokens.small,
                            color = if (active) colors.primaryContainer else colors.surface,
                            border = BorderStroke(if (active) 2.dp else 1.dp, if (active) colors.primary else colors.outlineVariant),
                        ) {
                            Row(Modifier.heightIn(min = 48.dp).padding(4.dp), horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(labels[index], textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge,
                                    color = when {
                                        !available -> colors.onSurface.copy(alpha = .38f)
                                        active -> colors.onPrimaryContainer
                                        else -> colors.onSurface
                                    })
                            }
                        }
                    }
                }
            }
        }
    }
}

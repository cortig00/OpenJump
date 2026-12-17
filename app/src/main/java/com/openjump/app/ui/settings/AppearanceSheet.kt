package com.openjump.app.ui.settings

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withSave
import com.openjump.app.R
import com.openjump.app.settings.GuideAthleteModel
import com.openjump.app.settings.ThemeMode
import com.openjump.app.ui.components.AthleteIllustration
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.openJumpColorScheme
import com.openjump.app.ui.titleResource

@Composable
internal fun AppearanceSheet(
    selectedTheme: ThemeMode,
    guideAthleteModel: GuideAthleteModel,
    dynamicColor: Boolean,
    colorblindMode: Boolean,
    onSelectTheme: (ThemeMode) -> Unit,
    onSelectGuideAthleteModel: (GuideAthleteModel) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onColorblindModeChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val dark = OpenJumpTheme.isDark
    SettingsPreviewSheet(
        title = stringResource(R.string.settings_appearance_title),
        tag = "settings-appearance-sheet",
        onDismiss = onDismiss,
    ) {
        ThemeChoices(selectedTheme, dynamicColor, colorblindMode, onSelectTheme)

        SettingsGroup(stringResource(R.string.appearance_colors)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                SettingsSwitchRow(
                    leading = { Swatch(openJumpColorScheme(context, dark, dynamicColor = true, colorblindMode = false)) },
                    title = stringResource(R.string.settings_dynamic_color_title),
                    description = stringResource(R.string.settings_dynamic_color_description),
                    checked = dynamicColor,
                    onCheckedChange = onDynamicColorChange,
                    modifier = Modifier.testTag("settings-dynamic-color"),
                )
                SettingsDivider()
            }
            SettingsSwitchRow(
                leading = { Swatch(openJumpColorScheme(context, dark, dynamicColor = false, colorblindMode = true)) },
                title = stringResource(R.string.settings_colorblind_mode_title),
                description = stringResource(R.string.settings_colorblind_mode_description),
                checked = colorblindMode,
                onCheckedChange = onColorblindModeChange,
                modifier = Modifier.testTag("settings-colorblind-mode"),
            )
        }
        PreviewChoices(
            title = stringResource(R.string.settings_guide_model_title),
            options = listOf(GuideAthleteModel.MIXED, GuideAthleteModel.MALE, GuideAthleteModel.FEMALE),
            selected = guideAthleteModel,
            tag = "settings-guide-model",
            label = { stringResource(it.titleResource()) },
            onSelect = onSelectGuideAthleteModel,
        ) { GuidePreview(it, dark) }
        Text(
            stringResource(R.string.settings_guide_model_description),
            style = OpenJumpTypes.Secondary,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun ThemeChoices(
    selectedTheme: ThemeMode,
    dynamicColor: Boolean,
    colorblindMode: Boolean,
    onSelectTheme: (ThemeMode) -> Unit,
) {
    val context = LocalContext.current
    val lightScheme = openJumpColorScheme(context, false, dynamicColor, colorblindMode)
    val darkScheme = openJumpColorScheme(context, true, dynamicColor, colorblindMode)
    PreviewChoices(
        title = stringResource(R.string.appearance_theme),
        options = ThemeMode.entries,
        selected = selectedTheme,
        tag = "settings-theme",
        label = { stringResource(if (it == ThemeMode.SYSTEM) R.string.settings_language_system else it.titleResource()) },
        onSelect = onSelectTheme,
    ) { ThemePreview(it, lightScheme, darkScheme) }
}

@Composable
private fun Swatch(scheme: ColorScheme) {
    Canvas(Modifier.size(36.dp)) {
        val r = size.width * .26f
        drawCircle(scheme.primary, r, center + Offset(-r * .7f, -r * .5f))
        drawCircle(scheme.tertiary, r, center + Offset(r * .7f, -r * .5f))
        drawCircle(scheme.error, r, center + Offset(0f, r * .65f))
    }
}

@Composable
private fun ThemePreview(mode: ThemeMode, light: ColorScheme, dark: ColorScheme) {
    Canvas(Modifier.fillMaxWidth().fillMaxHeight()) {
        when (mode) {
            ThemeMode.LIGHT -> miniScreen(light)
            ThemeMode.DARK -> miniScreen(dark)
            ThemeMode.SYSTEM -> {
                clipRect(right = center.x) { miniScreen(light) }
                clipRect(left = center.x) { miniScreen(dark) }
            }
        }
    }
}

private fun DrawScope.miniScreen(scheme: ColorScheme) {
    val unit = minOf(size.width / 88f, size.height / 68f)
    val origin = Offset(center.x - 31f * unit, size.height - 55f * unit)
    val shape = CornerRadius(8f * unit)
    val frame = Size(62f * unit, 55f * unit)
    drawRoundRect(scheme.surface, origin, frame, shape)
    drawRoundRect(scheme.outlineVariant, origin, frame, shape, style = Stroke(unit))
    drawRoundRect(scheme.primary, origin + Offset(7f, 7f) * unit, Size(22f, 4f) * unit, CornerRadius(2f * unit))
    for (index in 0..2) {
        val y = 20f + index * 12f
        drawCircle(scheme.primary, 3f * unit, origin + Offset(10f, y) * unit)
        drawRoundRect(
            scheme.onSurface.copy(alpha = .32f),
            origin + Offset(17f, y - 1.5f) * unit,
            Size(if (index == 1) 28f else 37f, 3f) * unit,
            CornerRadius(1.5f * unit),
        )
    }
}

@Composable
private fun GuidePreview(model: GuideAthleteModel, dark: Boolean) {
    val portraits = remember(model, dark) {
        val models = if (model == GuideAthleteModel.MIXED) listOf(GuideAthleteModel.MALE, GuideAthleteModel.FEMALE)
            else listOf(model)
        models.map { GuidePortrait(it, dark) }
    }
    Canvas(Modifier.fillMaxWidth().fillMaxHeight()) {
        val pair = portraits.size == 2
        val scale = minOf(size.width / (if (pair) 135f else 105f), size.height / 108f)
        clipRect {
            portraits.forEachIndexed { index, portrait ->
                val x = center.x + (if (!pair) 0f else if (index == 0) -29f else 30f) * scale
                portrait.draw(drawContext.canvas.nativeCanvas, x, size.height, scale)
            }
        }
    }
}

/** Draw the same head, shirt and sleeve as the exercise guides, cropped at chest height. */
private class GuidePortrait(model: GuideAthleteModel, dark: Boolean) : AthleteIllustration(dark, model) {
    fun draw(canvas: android.graphics.Canvas, x: Float, bottom: Float, factor: Float) = canvas.withSave {
        translate(x, bottom)
        scale(factor, factor)
        val shoulder = Offset(-4f, -19f)
        torso(Offset(-7f, 92f), shoulder, Offset(4f, -62f), 0f)
        arm(shoulder, Offset(-8f, 43f), Offset(8f, 94f), 75f)
    }
}

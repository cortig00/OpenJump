package com.openjump.app.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val LightColors = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = LightSecondary,
    onSecondary = LightOnSecondary,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    tertiary = LightTertiary,
    onTertiary = LightOnTertiary,
    tertiaryContainer = LightTertiaryContainer,
    onTertiaryContainer = LightOnTertiaryContainer,
    error = LightError,
    onError = LightOnError,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLowest = LightSurfaceContainerLowest,
    surfaceContainerLow = LightSurfaceContainerLow,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = LightSurfaceContainerHighest,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    inverseSurface = LightInverseSurface,
    inverseOnSurface = LightInverseOnSurface,
    inversePrimary = LightInversePrimary,
    scrim = LightScrim,
)

private val DarkColors = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    tertiary = DarkTertiary,
    onTertiary = DarkOnTertiary,
    tertiaryContainer = DarkTertiaryContainer,
    onTertiaryContainer = DarkOnTertiaryContainer,
    error = DarkError,
    onError = DarkOnError,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkOnErrorContainer,
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceVariant = DarkSurfaceVariant,
    surfaceContainerLowest = DarkSurfaceContainerLowest,
    surfaceContainerLow = DarkSurfaceContainerLow,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = DarkSurfaceContainerHighest,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    inverseSurface = DarkInverseSurface,
    inverseOnSurface = DarkInverseOnSurface,
    inversePrimary = DarkInversePrimary,
    scrim = DarkScrim,
)

/**
 * Product-specific semantic colors that do not map cleanly to Material roles.
 * Never use color as the only carrier of information.
 */
data class OpenJumpColors(
    val positive: Color,
    val positiveContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val dataBlue: Color,
    val dataBlueContainer: Color,
    val navigationSelectedContainer: Color,
    val navigationSelectedContent: Color,
    val progressCompletedContainer: Color,
    val progressCompletedContent: Color,
    val isDark: Boolean,
    val colorblindSafe: Boolean = false,
)

private val LightOpenJumpColors = OpenJumpColors(
    positive = LightPositive,
    positiveContainer = LightPositiveContainer,
    warning = LightWarning,
    warningContainer = LightWarningContainer,
    dataBlue = LightDataBlue,
    dataBlueContainer = LightDataBlueContainer,
    navigationSelectedContainer = LightNavigationSelectedContainer,
    navigationSelectedContent = LightNavigationSelectedContent,
    progressCompletedContainer = LightProgressCompletedContainer,
    progressCompletedContent = LightProgressCompletedContent,
    isDark = false,
)

private val DarkOpenJumpColors = OpenJumpColors(
    positive = DarkPositive,
    positiveContainer = DarkPositiveContainer,
    warning = DarkWarning,
    warningContainer = DarkWarningContainer,
    dataBlue = DarkDataBlue,
    dataBlueContainer = DarkDataBlueContainer,
    navigationSelectedContainer = DarkNavigationSelectedContainer,
    navigationSelectedContent = DarkNavigationSelectedContent,
    progressCompletedContainer = DarkProgressCompletedContainer,
    progressCompletedContent = DarkProgressCompletedContent,
    isDark = true,
)

private val LocalOpenJumpColors = staticCompositionLocalOf { LightOpenJumpColors }

/** Access point for OpenJump product colors: `OpenJumpTheme.colors.positive`. */
object OpenJumpTheme {
    val colors: OpenJumpColors
        @Composable
        @ReadOnlyComposable
        get() = LocalOpenJumpColors.current

    val isDark: Boolean
        @Composable
        @ReadOnlyComposable
        get() = colors.isDark
}

/** Shared by the app and the theme previews, without applying window or tracking side effects. */
internal fun openJumpColorScheme(
    context: Context,
    darkTheme: Boolean,
    dynamicColor: Boolean,
    colorblindMode: Boolean,
): ColorScheme {
    val useDynamicColor = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val baseMaterialColors = when {
        useDynamicColor && darkTheme -> dynamicDarkColorScheme(context)
        useDynamicColor -> dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }
    return if (colorblindMode) {
        if (darkTheme) {
            baseMaterialColors.copy(
                primary = ColorblindDarkPrimary,
                onPrimary = ColorblindDarkOnPrimary,
                primaryContainer = ColorblindDarkPrimaryContainer,
                onPrimaryContainer = ColorblindDarkOnPrimaryContainer,
                tertiary = ColorblindDarkWarning,
                tertiaryContainer = ColorblindDarkWarningContainer,
                error = ColorblindDarkError,
                onError = ColorblindDarkOnError,
                errorContainer = ColorblindDarkErrorContainer,
                onErrorContainer = ColorblindDarkOnErrorContainer,
            )
        } else {
            baseMaterialColors.copy(
                primary = ColorblindLightPrimary,
                primaryContainer = ColorblindLightPrimaryContainer,
                onPrimaryContainer = ColorblindLightOnPrimaryContainer,
                tertiary = ColorblindLightWarning,
                tertiaryContainer = ColorblindLightWarningContainer,
                error = ColorblindLightError,
                errorContainer = ColorblindLightErrorContainer,
                onErrorContainer = ColorblindLightOnErrorContainer,
            )
        }
    } else {
        baseMaterialColors
    }
}

@Composable
fun OpenJumpTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    colorblindMode: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val useDynamicColor = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val colors = openJumpColorScheme(context, darkTheme, useDynamicColor, colorblindMode)
    val baseOpenJumpColors = if (darkTheme) DarkOpenJumpColors else LightOpenJumpColors
    val openJumpColors = when {
        colorblindMode && darkTheme -> baseOpenJumpColors.copy(
            positive = ColorblindDarkPositive,
            positiveContainer = ColorblindDarkPositiveContainer,
            warning = ColorblindDarkWarning,
            warningContainer = ColorblindDarkWarningContainer,
            dataBlue = ColorblindDarkDataAccent,
            dataBlueContainer = ColorblindDarkDataAccentContainer,
            navigationSelectedContainer = ColorblindDarkPrimaryContainer,
            navigationSelectedContent = ColorblindDarkOnPrimaryContainer,
            progressCompletedContainer = ColorblindDarkPrimaryContainer,
            progressCompletedContent = ColorblindDarkOnPrimaryContainer,
            colorblindSafe = true,
        )
        colorblindMode -> baseOpenJumpColors.copy(
            positive = ColorblindLightPositive,
            positiveContainer = ColorblindLightPositiveContainer,
            warning = ColorblindLightWarning,
            warningContainer = ColorblindLightWarningContainer,
            dataBlue = ColorblindLightDataAccent,
            dataBlueContainer = ColorblindLightDataAccentContainer,
            navigationSelectedContainer = ColorblindLightPrimaryContainer,
            navigationSelectedContent = ColorblindLightOnPrimaryContainer,
            progressCompletedContainer = ColorblindLightPrimaryContainer,
            progressCompletedContent = ColorblindLightOnPrimaryContainer,
            colorblindSafe = true,
        )
        useDynamicColor -> baseOpenJumpColors.copy(
            navigationSelectedContainer = colors.primaryContainer,
            navigationSelectedContent = colors.onPrimaryContainer,
            progressCompletedContainer = colors.primaryContainer,
            progressCompletedContent = colors.onPrimaryContainer,
        )
        else -> baseOpenJumpColors
    }
    // Keep non-Compose Canvas renderers (MP4 overlays, HUD, share card) in sync with theme mode.
    com.openjump.app.tracking.TrackingVisualStyle.colorblindSafe = colorblindMode
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    CompositionLocalProvider(LocalOpenJumpColors provides openJumpColors) {
        MaterialTheme(
            colorScheme = colors,
            typography = OpenJumpTypography,
            shapes = OpenJumpShapes,
            content = content,
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
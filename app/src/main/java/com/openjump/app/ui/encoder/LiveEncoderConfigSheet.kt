package com.openjump.app.ui.encoder

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.encoder.LiveAdvancedMetricsMode
import com.openjump.app.encoder.LiveBarPathMode
import com.openjump.app.encoder.LiveEncoderAlertConfig
import com.openjump.app.encoder.LiveVelocityZonePreset
import com.openjump.app.encoder.LiveVoiceMode
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class LiveConfigTab {
    AUDIO_LIMITS,
    TECHNIQUE,
    DISPLAY,
}

/**
 * Shared persistent configuration sheet for Live Encoder.
 *
 * UX & accessibility architecture:
 * - Sticky header with semantic heading, one-tap Reset to defaults, and 3-tab segmented switcher
 *   separating frequent gym controls (Audio & limits) from biomechanical coaching (Technique)
 *   and HUD/workflow preferences (Display).
 * - Tonal grouped cards matching OpenJump's Settings grammar (`surfaceContainerLow` + icon badges).
 * - Every interactive target meets >= 48 dp touch minimums, switches use full-row `toggleable`
 *   with `Role.Switch`, and steppers carry explicit localized `contentDescription`s.
 * - Sticky footer keeps "Test sound & voice" and "Confirm" always within thumb reach.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LiveEncoderConfigSheet(
    initial: LiveEncoderAlertConfig,
    onTestAudio: ((LiveEncoderAlertConfig) -> Unit)? = null,
    onDismiss: () -> Unit,
    onApply: (LiveEncoderAlertConfig) -> Unit,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val haptics = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var activeTab by rememberSaveable { mutableStateOf(LiveConfigTab.AUDIO_LIMITS) }

    var voiceEnabled by remember { mutableStateOf(initial.voiceEnabled) }
    var voiceMode by remember { mutableStateOf(initial.voiceMode) }
    var beepsEnabled by remember { mutableStateOf(initial.beepsEnabled) }
    var minVelocity by remember { mutableStateOf(initial.minVelocityMps) }
    var targetMaxVelocity by remember { mutableStateOf(initial.targetMaxVelocityMps) }
    var maxLoss by remember { mutableStateOf(initial.maxVelocityLossPercent) }
    var autoStopIdleSeconds by remember { mutableStateOf(initial.autoStopIdleSeconds) }
    var showHorizonLevel by remember { mutableStateOf(initial.showHorizonLevel) }
    var showTodaySessionStrip by remember { mutableStateOf(initial.showTodaySessionStrip) }
    var barPathMode by remember { mutableStateOf(initial.barPathMode) }
    var romDropThresholdPercent by remember { mutableStateOf(initial.romDropThresholdPercent) }
    var speakRomAlerts by remember { mutableStateOf(initial.speakRomAlerts) }
    var eccentricPauseCueSeconds by remember { mutableStateOf(initial.eccentricPauseCueSeconds) }
    var advancedMetricsMode by remember { mutableStateOf(initial.advancedMetricsMode) }
    var recordVideo by remember { mutableStateOf(initial.recordVideo) }

    fun currentConfig(): LiveEncoderAlertConfig {
        val safeMax = targetMaxVelocity?.takeIf { maxV ->
            val minV = minVelocity
            minV != null && maxV > minV
        }
        return LiveEncoderAlertConfig(
            minVelocityMps = minVelocity,
            targetMaxVelocityMps = safeMax,
            maxVelocityLossPercent = maxLoss,
            voiceEnabled = voiceEnabled,
            voiceMode = voiceMode,
            beepsEnabled = beepsEnabled,
            autoStopIdleSeconds = autoStopIdleSeconds,
            showHorizonLevel = showHorizonLevel,
            showTodaySessionStrip = showTodaySessionStrip,
            barPathMode = barPathMode,
            romDropThresholdPercent = romDropThresholdPercent,
            speakRomAlerts = speakRomAlerts,
            eccentricPauseCueSeconds = eccentricPauseCueSeconds,
            advancedMetricsMode = advancedMetricsMode,
            recordVideo = recordVideo,
        )
    }

    fun applyConfig() {
        onApply(currentConfig())
    }

    fun resetToDefaults() {
        val defaults = LiveEncoderAlertConfig()
        voiceEnabled = defaults.voiceEnabled
        voiceMode = defaults.voiceMode
        beepsEnabled = defaults.beepsEnabled
        minVelocity = defaults.minVelocityMps
        targetMaxVelocity = defaults.targetMaxVelocityMps
        maxLoss = defaults.maxVelocityLossPercent
        autoStopIdleSeconds = defaults.autoStopIdleSeconds
        showHorizonLevel = defaults.showHorizonLevel
        showTodaySessionStrip = defaults.showTodaySessionStrip
        barPathMode = defaults.barPathMode
        romDropThresholdPercent = defaults.romDropThresholdPercent
        speakRomAlerts = defaults.speakRomAlerts
        eccentricPauseCueSeconds = defaults.eccentricPauseCueSeconds
        advancedMetricsMode = defaults.advancedMetricsMode
        recordVideo = defaults.recordVideo
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onApply(defaults)
    }

    val isDefault = currentConfig() == LiveEncoderAlertConfig()
    val velocityPresets = remember { listOf<Double?>(null, 0.30, 0.40, 0.50, 0.60, 0.75, 0.90, 1.00) }
    val lossPresets = remember { listOf<Double?>(null, 10.0, 15.0, 20.0, 30.0, 40.0) }
    val autoStopPresets = remember { listOf<Int?>(null, 5, 8, 10) }
    val romDropPresets = remember { listOf<Int?>(null, 10, 15, 20) }
    val pauseCuePresets = remember { listOf<Int?>(null, 1, 2, 3) }
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    // Fixed height across all 3 tabs so switching tabs never makes the sheet jump vertically.
    val fixedSheetHeight = minOf(620.dp, (screenHeightDp * 0.82f).dp).coerceAtLeast(280.dp)

    ModalBottomSheet(
        onDismissRequest = {
            applyConfig()
            onDismiss()
        },
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(fixedSheetHeight)
                .navigationBarsPadding()
                .testTag("live-encoder-config-sheet"),
        ) {
            // Sticky Header: title + conditional Reset + 3-tab segmented switcher
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.screenHorizontal)
                    .padding(bottom = Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.encoder_live_alerts_sheet_title),
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier
                            .weight(1f)
                            .semantics { heading() },
                    )
                    if (!isDefault) {
                        TextButton(
                            onClick = ::resetToDefaults,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.encoder_live_config_reset),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }

                LiveConfigTabBar(
                    selected = activeTab,
                    onSelect = { tab ->
                        activeTab = tab
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    },
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            // Scrollable tab content inside fixed-height viewport (independent scroll state per tab)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                key(activeTab) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.md),
                        verticalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                when (activeTab) {
                    LiveConfigTab.AUDIO_LIMITS -> {
                        // Group 1: Voice & tones
                        ConfigSectionHeading(stringResource(R.string.encoder_live_config_audio_section))
                        ConfigGroupCard {
                            ConfigToggleRow(
                                icon = if (voiceEnabled) R.drawable.ic_volume_up else R.drawable.ic_volume_off,
                                title = stringResource(R.string.encoder_live_voice_label),
                                body = stringResource(R.string.encoder_live_voice_body),
                                checked = voiceEnabled,
                                onCheckedChange = {
                                    voiceEnabled = it
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    applyConfig()
                                },
                            )
                            AnimatedVisibility(visible = voiceEnabled) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = Spacing.md, end = Spacing.md, bottom = Spacing.md),
                                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                                ) {
                                    Text(
                                        text = stringResource(R.string.encoder_live_voice_mode_label),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    SegmentedOptionRow(
                                        options = LiveVoiceMode.entries,
                                        selected = voiceMode,
                                        labelFor = { mode ->
                                            when (mode) {
                                                LiveVoiceMode.VELOCITY_ONLY -> stringResource(R.string.encoder_live_voice_mode_velocity)
                                                LiveVoiceMode.VELOCITY_AND_LOSS -> stringResource(R.string.encoder_live_voice_mode_velocity_loss)
                                                LiveVoiceMode.LIMIT_ONLY -> stringResource(R.string.encoder_live_voice_mode_limit_only)
                                            }
                                        },
                                        onSelect = { mode ->
                                            voiceMode = mode
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            applyConfig()
                                        },
                                    )
                                }
                            }
                            ConfigCardDivider()
                            ConfigToggleRow(
                                icon = R.drawable.ic_live_sensors,
                                title = stringResource(R.string.encoder_live_beeps_label),
                                body = stringResource(R.string.encoder_live_beeps_body),
                                checked = beepsEnabled,
                                onCheckedChange = {
                                    beepsEnabled = it
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    applyConfig()
                                },
                            )
                        }

                        // Group 2: Velocity zones & cutoffs
                        ConfigSectionHeading(stringResource(R.string.encoder_live_config_cutoffs_section))
                        ConfigGroupCard {
                            // VBT Zone Presets as crisp 2-line selectable tiles
                            Column(
                                modifier = Modifier.padding(Spacing.md),
                                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                            ) {
                                Text(
                                    text = stringResource(R.string.encoder_live_zone_presets_label),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                                ) {
                                    LiveVelocityZonePreset.entries.forEach { preset ->
                                        val isSelected = minVelocity != null && targetMaxVelocity != null &&
                                            abs(minVelocity!! - preset.minMps) < 0.005 &&
                                            abs(targetMaxVelocity!! - preset.maxMps) < 0.005
                                        val zoneTitleRes = when (preset) {
                                            LiveVelocityZonePreset.SPEED_STRENGTH -> R.string.encoder_live_zone_speed_strength
                                            LiveVelocityZonePreset.STRENGTH_SPEED -> R.string.encoder_live_zone_strength_speed
                                            LiveVelocityZonePreset.MAX_STRENGTH -> R.string.encoder_live_zone_max_strength
                                        }
                                        val rangeLabel = "${
                                            MeasurementFormatting.formatValue(preset.minMps, MeasurementQuantity.SPEED_MPS, unitSystem, locale)
                                        }–${
                                            MeasurementFormatting.formatValue(preset.maxMps, MeasurementQuantity.SPEED_MPS, unitSystem, locale)
                                        }"
                                        Surface(
                                            shape = ShapeTokens.medium,
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerHigh
                                            },
                                            border = BorderStroke(
                                                width = if (isSelected) 1.5.dp else 1.dp,
                                                color = if (isSelected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                                },
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 56.dp)
                                                .clip(ShapeTokens.medium)
                                                .selectable(
                                                    selected = isSelected,
                                                    role = Role.Checkbox,
                                                    onClick = {
                                                        if (isSelected) {
                                                            minVelocity = null
                                                            targetMaxVelocity = null
                                                        } else {
                                                            minVelocity = preset.minMps
                                                            targetMaxVelocity = preset.maxMps
                                                        }
                                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        applyConfig()
                                                    },
                                                ),
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center,
                                            ) {
                                                Text(
                                                    text = stringResource(zoneTitleRes),
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = if (isSelected) {
                                                        MaterialTheme.colorScheme.onPrimaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurface
                                                    },
                                                    textAlign = TextAlign.Center,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = rangeLabel,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                    color = if (isSelected) {
                                                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            ConfigCardDivider()

                            // Minimum velocity cutoff with >= 48dp accessible −/+ steppers + single-row presets
                            Column(
                                modifier = Modifier.padding(Spacing.md),
                                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(R.string.encoder_live_min_velocity_label),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        modifier = Modifier.weight(1f),
                                    )
                                    val activeMin = minVelocity
                                    if (activeMin != null) {
                                        val decCd = stringResource(R.string.encoder_live_min_velocity_decrease_cd)
                                        val incCd = stringResource(R.string.encoder_live_min_velocity_increase_cd)
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            StepperCircleButton(
                                                symbol = "−",
                                                contentDescription = decCd,
                                                enabled = activeMin > 0.105,
                                                onClick = {
                                                    minVelocity = (activeMin - 0.05).coerceAtLeast(0.10)
                                                    targetMaxVelocity = null
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    applyConfig()
                                                },
                                            )
                                            Text(
                                                text = MeasurementFormatting.format(
                                                    activeMin,
                                                    MeasurementQuantity.SPEED_MPS,
                                                    unitSystem,
                                                    locale,
                                                ),
                                                style = MaterialTheme.typography.titleSmall.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontFeatureSettings = "tnum",
                                                ),
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                            StepperCircleButton(
                                                symbol = "+",
                                                contentDescription = incCd,
                                                enabled = activeMin < 1.995,
                                                onClick = {
                                                    minVelocity = (activeMin + 0.05).coerceAtMost(2.00)
                                                    targetMaxVelocity = null
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    applyConfig()
                                                },
                                            )
                                        }
                                    }
                                }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                    items(velocityPresets, key = { it?.toString() ?: "off" }) { preset ->
                                        val selected = targetMaxVelocity == null && (
                                            (preset == null && minVelocity == null) ||
                                                (preset != null && minVelocity != null && abs(minVelocity!! - preset) < 0.005)
                                            )
                                        FilterChip(
                                            selected = selected,
                                            onClick = {
                                                minVelocity = preset
                                                targetMaxVelocity = null
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                applyConfig()
                                            },
                                            label = {
                                                Text(
                                                    text = if (preset == null) {
                                                        stringResource(R.string.encoder_live_off)
                                                    } else {
                                                        MeasurementFormatting.formatValue(
                                                            preset,
                                                            MeasurementQuantity.SPEED_MPS,
                                                            unitSystem,
                                                            locale,
                                                        )
                                                    },
                                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                )
                                            },
                                        )
                                    }
                                }
                            }

                            ConfigCardDivider()

                            // Max velocity loss % cutoff
                            Column(
                                modifier = Modifier.padding(Spacing.md),
                                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                            ) {
                                Text(
                                    text = stringResource(R.string.encoder_live_max_loss_label),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                    items(lossPresets, key = { it?.toString() ?: "off" }) { preset ->
                                        val selected = (preset == null && maxLoss == null) ||
                                            (preset != null && maxLoss != null && abs(maxLoss!! - preset) < 0.1)
                                        FilterChip(
                                            selected = selected,
                                            onClick = {
                                                maxLoss = preset
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                applyConfig()
                                            },
                                            label = {
                                                Text(
                                                    text = if (preset == null) {
                                                        stringResource(R.string.encoder_live_off)
                                                    } else {
                                                        "${preset.roundToInt()}%"
                                                    },
                                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    LiveConfigTab.TECHNIQUE -> {
                        ConfigSectionHeading(stringResource(R.string.encoder_live_config_technique_section))

                        // Bar Path card
                        ConfigGroupCard {
                            Column(
                                modifier = Modifier.padding(Spacing.md),
                                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                            ) {
                                ConfigCardHeaderRow(
                                    icon = R.drawable.ic_encoder,
                                    title = stringResource(R.string.encoder_live_bar_path_label),
                                    body = stringResource(R.string.encoder_live_bar_path_body),
                                )
                                SegmentedOptionRow(
                                    options = LiveBarPathMode.entries,
                                    selected = barPathMode,
                                    labelFor = { mode ->
                                        when (mode) {
                                            LiveBarPathMode.OFF -> stringResource(R.string.encoder_live_off)
                                            LiveBarPathMode.SUMMARY_ONLY -> stringResource(R.string.encoder_live_bar_path_summary_only)
                                            LiveBarPathMode.LIVE_AND_SUMMARY -> stringResource(R.string.encoder_live_bar_path_live_and_summary)
                                        }
                                    },
                                    onSelect = { mode ->
                                        barPathMode = mode
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        applyConfig()
                                    },
                                )
                            }

                            ConfigCardDivider()

                            // ROM / depth consistency card section
                            Column(
                                modifier = Modifier.padding(Spacing.md),
                                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                            ) {
                                ConfigCardHeaderRow(
                                    icon = R.drawable.ic_ruler,
                                    title = stringResource(R.string.encoder_live_rom_drop_label),
                                    body = stringResource(R.string.encoder_live_rom_drop_body),
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    romDropPresets.forEach { pct ->
                                        FilterChip(
                                            selected = romDropThresholdPercent == pct,
                                            onClick = {
                                                romDropThresholdPercent = pct
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                applyConfig()
                                            },
                                            label = {
                                                Text(
                                                    text = if (pct == null) {
                                                        stringResource(R.string.encoder_live_off)
                                                    } else {
                                                        "−$pct%"
                                                    },
                                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                            AnimatedVisibility(visible = romDropThresholdPercent != null && voiceEnabled) {
                                Column {
                                    ConfigCardDivider()
                                    ConfigToggleRow(
                                        icon = R.drawable.ic_volume_up,
                                        title = stringResource(R.string.encoder_live_rom_voice_label),
                                        body = stringResource(R.string.encoder_live_rom_voice_body),
                                        checked = speakRomAlerts,
                                        onCheckedChange = {
                                            speakRomAlerts = it
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            applyConfig()
                                        },
                                    )
                                }
                            }

                            ConfigCardDivider()

                            // Assisted eccentric pause cue section
                            Column(
                                modifier = Modifier.padding(Spacing.md),
                                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                            ) {
                                ConfigCardHeaderRow(
                                    icon = R.drawable.ic_camera_timer,
                                    title = stringResource(R.string.encoder_live_pause_cue_label),
                                    body = stringResource(R.string.encoder_live_pause_cue_body),
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    pauseCuePresets.forEach { sec ->
                                        FilterChip(
                                            selected = eccentricPauseCueSeconds == sec,
                                            onClick = {
                                                eccentricPauseCueSeconds = sec
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                applyConfig()
                                            },
                                            label = {
                                                Text(
                                                    text = if (sec == null) {
                                                        stringResource(R.string.encoder_live_off)
                                                    } else {
                                                        stringResource(R.string.encoder_live_auto_stop_seconds, sec)
                                                    },
                                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    LiveConfigTab.DISPLAY -> {
                        ConfigSectionHeading(stringResource(R.string.encoder_live_config_display_section))

                        ConfigGroupCard {
                            ConfigToggleRow(
                                icon = R.drawable.ic_videocam,
                                title = stringResource(R.string.encoder_live_record_video_label),
                                body = stringResource(R.string.encoder_live_record_video_body),
                                checked = recordVideo,
                                onCheckedChange = {
                                    recordVideo = it
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    applyConfig()
                                },
                            )

                            ConfigCardDivider()

                            // Smart hands-free auto-stop
                            Column(
                                modifier = Modifier.padding(Spacing.md),
                                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                            ) {
                                ConfigCardHeaderRow(
                                    icon = R.drawable.ic_camera_timer,
                                    title = stringResource(R.string.encoder_live_auto_stop_label),
                                    body = stringResource(R.string.encoder_live_auto_stop_body),
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    autoStopPresets.forEach { sec ->
                                        FilterChip(
                                            selected = autoStopIdleSeconds == sec,
                                            onClick = {
                                                autoStopIdleSeconds = sec
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                applyConfig()
                                            },
                                            label = {
                                                Text(
                                                    text = if (sec == null) {
                                                        stringResource(R.string.encoder_live_off)
                                                    } else {
                                                        stringResource(R.string.encoder_live_auto_stop_seconds, sec)
                                                    },
                                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                )
                                            },
                                        )
                                    }
                                }
                            }

                            ConfigCardDivider()

                            ConfigToggleRow(
                                icon = R.drawable.ic_camera_reference,
                                title = stringResource(R.string.encoder_live_horizon_label),
                                body = stringResource(R.string.encoder_live_horizon_body),
                                checked = showHorizonLevel,
                                onCheckedChange = {
                                    showHorizonLevel = it
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    applyConfig()
                                },
                            )

                            ConfigCardDivider()

                            ConfigToggleRow(
                                icon = R.drawable.ic_history,
                                title = stringResource(R.string.encoder_live_today_strip_label),
                                body = stringResource(R.string.encoder_live_today_strip_body),
                                checked = showTodaySessionStrip,
                                onCheckedChange = {
                                    showTodaySessionStrip = it
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    applyConfig()
                                },
                            )
                        }

                        ConfigSectionHeading(stringResource(R.string.encoder_live_config_advanced_section))

                        ConfigGroupCard {
                            Column(
                                modifier = Modifier.padding(Spacing.md),
                                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                            ) {
                                ConfigCardHeaderRow(
                                    icon = R.drawable.ic_progress,
                                    title = stringResource(R.string.encoder_live_advanced_metrics_label),
                                    body = stringResource(R.string.encoder_live_advanced_metrics_body),
                                )
                                SegmentedOptionRow(
                                    options = LiveAdvancedMetricsMode.entries,
                                    selected = advancedMetricsMode,
                                    labelFor = { mode ->
                                        when (mode) {
                                            LiveAdvancedMetricsMode.OFF -> stringResource(R.string.encoder_live_off)
                                            LiveAdvancedMetricsMode.SUMMARY_ONLY -> stringResource(R.string.encoder_live_bar_path_summary_only)
                                            LiveAdvancedMetricsMode.HUD_AND_SUMMARY -> stringResource(R.string.encoder_live_bar_path_live_and_summary)
                                        }
                                    },
                                    onSelect = { mode ->
                                        advancedMetricsMode = mode
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        applyConfig()
                                    },
                                )
                            }
                        }
                    }
                }
                    }
                }
            }

            // Sticky Footer: always within thumb reach from any tab
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.md),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onTestAudio != null) {
                    OutlinedButton(
                        onClick = { onTestAudio(currentConfig()) },
                        enabled = voiceEnabled || beepsEnabled,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_volume_up),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.encoder_live_test_audio),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Button(
                    onClick = {
                        applyConfig()
                        onDismiss()
                    },
                    modifier = Modifier
                        .let { if (onTestAudio == null) it.fillMaxWidth() else it }
                        .heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.common_confirm))
                }
            }
        }
    }
}

@Composable
private fun LiveConfigTabBar(
    selected: LiveConfigTab,
    onSelect: (LiveConfigTab) -> Unit,
) {
    Surface(
        shape = ShapeTokens.full,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            LiveConfigTab.entries.forEach { tab ->
                val isSelected = tab == selected
                val labelRes = when (tab) {
                    LiveConfigTab.AUDIO_LIMITS -> R.string.encoder_live_config_tab_audio
                    LiveConfigTab.TECHNIQUE -> R.string.encoder_live_config_tab_technique
                    LiveConfigTab.DISPLAY -> R.string.encoder_live_config_tab_display
                }
                Surface(
                    shape = ShapeTokens.full,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .clip(ShapeTokens.full)
                        .selectable(
                            selected = isSelected,
                            role = Role.Tab,
                            onClick = { onSelect(tab) },
                        ),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfigSectionHeading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(horizontal = Spacing.xs)
            .semantics { heading() },
    )
}

@Composable
private fun ConfigGroupCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = ShapeTokens.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun ConfigCardDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = Spacing.md),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
    )
}

@Composable
private fun ConfigIconBadge(@DrawableRes icon: Int) {
    Surface(
        modifier = Modifier.size(36.dp),
        shape = ShapeTokens.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            modifier = Modifier.padding(Spacing.sm),
            tint = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun ConfigCardHeaderRow(
    @DrawableRes icon: Int,
    title: String,
    body: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        ConfigIconBadge(icon)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = body,
                style = OpenJumpTypes.Secondary,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ConfigToggleRow(
    @DrawableRes icon: Int,
    title: String,
    body: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(ShapeTokens.medium)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = Spacing.md, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        ConfigIconBadge(icon)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = body,
                style = OpenJumpTypes.Secondary,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun <T> SegmentedOptionRow(
    options: List<T>,
    selected: T,
    labelFor: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    Surface(
        shape = ShapeTokens.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                Surface(
                    shape = ShapeTokens.small,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .clip(ShapeTokens.small)
                        .selectable(
                            selected = isSelected,
                            role = Role.RadioButton,
                            onClick = { onSelect(option) },
                        ),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = labelFor(option),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StepperCircleButton(
    symbol: String,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = ShapeTokens.full,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier
            .size(48.dp)
            .clip(ShapeTokens.full)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = symbol,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                },
            )
        }
    }
}

package com.openjump.app.ui.settings

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.openjump.app.OpenJumpApp
import com.openjump.app.R
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.settings.AppLanguage
import com.openjump.app.settings.AppLanguageManager
import com.openjump.app.settings.CameraSettings
import com.openjump.app.settings.RecordingUse
import com.openjump.app.settings.EncoderSettings
import com.openjump.app.settings.JumpSettings
import com.openjump.app.settings.ThemeMode
import com.openjump.app.settings.UnitProfile
import com.openjump.app.settings.WeightRulerStepOption
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.components.OpenJumpTopAppBar
import com.openjump.app.ui.components.PlateDiameterRulerSheet
import com.openjump.app.ui.components.WeightRulerMath
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.encoder.LiveEncoderConfigSheet
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.ui.titleResource
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private enum class SettingsPicker { LANGUAGE, APPEARANCE, CAMERA_FPS, WEIGHT_STEP, LIVE_ENCODER, DATA_BACKUP }

private val exportFileDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)

/**
 * MIME del backup manual. Es fijo porque el contenido tambien lo es: el export siempre es un
 * contenedor ZIP (con o sin imagenes), y el documento SAF se crea con este tipo antes de escribir
 * un solo byte. Un MIME elegido mirando si hay imagenes volveria a desalinearse con el contenido.
 */
private const val BACKUP_EXPORT_MIME_TYPE = "application/zip"
private const val BACKUP_EXPORT_FILE_SUFFIX = ".ojbackup.zip"

/**
 * Tipos que el selector de restauracion admite. El ZIP se ofrece como ZIP y como octet-stream
 * porque muchos proveedores SAF (Descargas, gestores de archivos, nubes) sirven el mismo fichero
 * con `application/octet-stream` o lo renombran; los tipos JSON se conservan para las copias
 * anteriores, que siguen siendo legibles. El formato real lo decide el contenido (cabecera ZIP o
 * JSON), nunca el MIME declarado por el proveedor.
 */
private val BACKUP_IMPORT_MIME_TYPES = arrayOf(
    BACKUP_EXPORT_MIME_TYPE,
    "application/octet-stream",
    "application/json",
    "text/json",
)

private fun exportFileTimestamp(): String = exportFileDateFormatter.format(Instant.now())

private data class SettingsOption<T>(
    val value: T,
    val title: String,
    val description: String? = null,
    val enabled: Boolean = true,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onPrivacySelected: () -> Unit,
    onAboutSelected: () -> Unit,
    onUnitsSelected: () -> Unit,
    onOnboardingSelected: () -> Unit = {},
    onTryDemoJump: (() -> Unit)? = null,
    onTryDemoEncoder: (() -> Unit)? = null,
    cameraSettingsOverride: CameraSettings? = null,
    jumpSettingsOverride: JumpSettings? = null,
) {
    val context = LocalContext.current
    val app = context.applicationContext as OpenJumpApp
    val displayPreferences by app.displayPreferencesStore.state.collectAsStateWithLifecycle()
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val cameraSettings = cameraSettingsOverride ?: remember(context) { CameraSettings(context) }
    val encoderSettings = remember(context) { EncoderSettings(context) }
    // Tests inject sandboxed preferences so the production file is never read or written.
    val jumpSettings = jumpSettingsOverride ?: remember(context) { JumpSettings(context) }
    var markMovementStart by remember { mutableStateOf(jumpSettings.markMovementStart) }
    // Settings exposes product profiles only; CameraX validates the selected profile before READY.
    val availableFps = CameraSettings.PRODUCT_FPS
    var jumpFps by remember {
        mutableStateOf(CameraSettings.normalizePreferredFps(cameraSettings.jumpPreferredFps, availableFps))
    }
    var encoderFps by remember {
        mutableStateOf(CameraSettings.normalizePreferredFps(cameraSettings.encoderPreferredFps, availableFps))
    }
    var language by remember { mutableStateOf(AppLanguageManager.current()) }
    var picker by rememberSaveable { mutableStateOf<SettingsPicker?>(null) }
    var showSampleVideos by rememberSaveable { mutableStateOf(false) }
    var editPlateDiameter by rememberSaveable { mutableStateOf(false) }
    var plateDiameterCm by remember { mutableStateOf(encoderSettings.defaultPlateDiameterCm) }
    var editDefaultLoads by rememberSaveable { mutableStateOf(false) }
    var defaultLoadsKg by remember { mutableStateOf(EncoderExercise.entries.associateWith(encoderSettings::defaultLoadKg)) }
    var weightStepOption by remember { mutableStateOf(encoderSettings.weightRulerStepOption) }
    var liveEncoderConfig by remember { mutableStateOf(encoderSettings.liveAlertConfig) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val exportViewModel: DataExportViewModel = viewModel(factory = DataExportViewModel.Factory)
    val exportState by exportViewModel.state.collectAsStateWithLifecycle()
    val backupViewModel: ManualBackupViewModel = viewModel(factory = ManualBackupViewModel.Factory)
    val backupState by backupViewModel.state.collectAsStateWithLifecycle()
    var backupPrivacy by rememberSaveable { mutableStateOf(false) }
    val backupBusy = backupState is ManualBackupState.Creating || backupState is ManualBackupState.Reading || backupState is ManualBackupState.Restoring
    BackHandler(enabled = backupState is ManualBackupState.Restoring) { }
    val backupCreateLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BACKUP_EXPORT_MIME_TYPE)) { uri ->
        if (uri != null) backupViewModel.create(uri)
    }
    val backupOpenLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) backupViewModel.read(uri)
    }
    val exportFormat = (exportState as? DataExportState.Exporting)?.format
    var privacyFormat by rememberSaveable { mutableStateOf<DataExportFormat?>(null) }
    val jsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(DataExportFormat.JSON.mimeType)) { uri ->
        if (uri != null) exportViewModel.export(DataExportFormat.JSON, uri)
    }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(DataExportFormat.CSV.mimeType)) { uri ->
        if (uri != null) exportViewModel.export(DataExportFormat.CSV, uri)
    }

    androidx.compose.runtime.LaunchedEffect(backupState) {
        when (val state = backupState) {
            is ManualBackupState.CreateSuccess -> { snackbarHostState.showSnackbar(context.getString(R.string.settings_backup_created)); backupViewModel.acknowledge() }
            is ManualBackupState.RestoreSuccess -> {
                val message = if (state.housekeepingFailed) {
                    context.getString(R.string.settings_backup_restored_warning)
                } else {
                    context.getString(R.string.settings_backup_restored)
                }
                snackbarHostState.showSnackbar(message)
                backupViewModel.acknowledge()
            }
            is ManualBackupState.Error -> {
                val message = when (state.kind) {
                    ManualBackupError.INVALID_CONTRACT -> R.string.settings_backup_error_invalid_contract
                    ManualBackupError.UNSUPPORTED_VERSION -> R.string.settings_backup_error_unsupported_version
                    ManualBackupError.CORRUPT_OR_INCOHERENT -> R.string.settings_backup_error_corrupt
                    ManualBackupError.TOO_LARGE -> R.string.settings_backup_error_too_large
                    ManualBackupError.READ_FAILED -> R.string.settings_backup_error_read
                    ManualBackupError.WRITE_FAILED -> R.string.settings_backup_error_write
                    ManualBackupError.PARTIAL -> R.string.settings_backup_error_partial
                    ManualBackupError.REVERTED -> R.string.settings_backup_error_reverted
                    ManualBackupError.STATE_UNVERIFIED -> R.string.settings_backup_error_state_unverified
                }
                snackbarHostState.showSnackbar(context.getString(message)); backupViewModel.acknowledge()
            }
            is ManualBackupState.RestoreOrphans -> {
                // Rechazo posterior a la preparacion: no se sustituyo ninguna fila y las imagenes
                // publicadas se conservan sin fila. Se informa del numero, nunca de las claves.
                snackbarHostState.showSnackbar(context.getString(R.string.settings_backup_restore_orphans, state.imageCount))
                backupViewModel.acknowledge()
            }
            else -> Unit
        }
    }

    androidx.compose.runtime.LaunchedEffect(exportState) {
        when (val state = exportState) {
            is DataExportState.Success -> {
                snackbarHostState.showSnackbar(context.getString(R.string.settings_export_success))
                exportViewModel.acknowledge()
            }
            is DataExportState.Error -> {
                snackbarHostState.showSnackbar(context.getString(R.string.settings_export_error))
                exportViewModel.acknowledge()
            }
            else -> Unit
        }
    }

    val jumpSummary = if (jumpFps == CameraSettings.AUTO) {
        stringResource(R.string.settings_fps_auto)
    } else {
        stringResource(R.string.settings_fps_value, jumpFps)
    }
    val encoderSummary = if (encoderFps == CameraSettings.AUTO) {
        stringResource(R.string.settings_fps_auto)
    } else {
        stringResource(R.string.settings_fps_value, encoderFps)
    }
    val plateSummary = MeasurementFormatting.format(
        plateDiameterCm,
        MeasurementQuantity.SHORT_LENGTH_CM,
        unitSystem,
        locale,
    )
    val massUnitSymbol = MeasurementFormatting.unit(MeasurementQuantity.MASS_KG, unitSystem).symbol
    val weightStepSummary = "${WeightRulerMath.formatCompactNumber(weightStepOption.stepFor(unitSystem.mass), locale)} $massUnitSymbol"
    val themeTitle = stringResource(displayPreferences.themeMode.titleResource())
    val appearanceSummary = buildList {
        add(themeTitle)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && displayPreferences.dynamicColor) {
            add(stringResource(R.string.settings_dynamic_color_title))
        }
        if (displayPreferences.colorblindMode) {
            add(stringResource(R.string.settings_colorblind_mode_title))
        }
    }.joinToString(" · ")
    val cameraFpsSummary = stringResource(R.string.settings_camera_fps_summary, jumpSummary, encoderSummary)
    val liveEncoderSummary = buildList {
        if (liveEncoderConfig.voiceEnabled) add(stringResource(R.string.encoder_live_voice_label))
        liveEncoderConfig.minVelocityMps?.let { minV ->
            val minFmt = MeasurementFormatting.format(minV, MeasurementQuantity.SPEED_MPS, unitSystem, locale)
            val maxV = liveEncoderConfig.targetMaxVelocityMps
            if (maxV != null) {
                val maxFmt = MeasurementFormatting.formatValue(maxV, MeasurementQuantity.SPEED_MPS, unitSystem, locale)
                add("$minFmt–$maxFmt")
            } else {
                add(stringResource(R.string.encoder_live_alert_below_min, minFmt))
            }
        }
        liveEncoderConfig.maxVelocityLossPercent?.let { loss ->
            add(stringResource(R.string.encoder_live_alert_loss_reached, kotlin.math.round(loss).toInt()))
        }
        liveEncoderConfig.autoStopIdleSeconds?.let { sec ->
            add("Auto ${stringResource(R.string.encoder_live_auto_stop_seconds, sec)}")
        }
    }.joinToString(" · ").ifEmpty { stringResource(R.string.settings_live_encoder_summary) }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            OpenJumpTopAppBar(
                title = stringResource(R.string.settings_title),
                showBrandLogo = true,
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).testTag("settings-screen-list"),
            contentPadding = PaddingValues(
                horizontal = Spacing.screenHorizontal,
                vertical = Spacing.md,
            ),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            item {
                SettingsGroup(stringResource(R.string.settings_general_section)) {
                    SettingsRow(
                        icon = R.drawable.ic_language,
                        title = stringResource(R.string.settings_app_language),
                        summary = stringResource(language.titleResource()),
                        onClick = { picker = SettingsPicker.LANGUAGE },
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = R.drawable.ic_palette,
                        title = stringResource(R.string.settings_appearance_title),
                        summary = appearanceSummary,
                        onClick = { picker = SettingsPicker.APPEARANCE },
                        modifier = Modifier.testTag("settings-appearance"),
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = R.drawable.ic_units,
                        title = stringResource(R.string.settings_units_title),
                        summary = stringResource(displayPreferences.unitProfile.preset().titleResource()),
                        onClick = onUnitsSelected,
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = R.drawable.ic_people,
                        title = stringResource(R.string.onboarding_settings_title),
                        summary = stringResource(R.string.onboarding_settings_summary),
                        onClick = onOnboardingSelected,
                    )
                }
            }

            item {
                SettingsGroup(stringResource(R.string.settings_measurement_section)) {
                    SettingsRow(
                        icon = R.drawable.ic_videocam,
                        title = stringResource(R.string.settings_camera_fps_title),
                        summary = cameraFpsSummary,
                        onClick = { picker = SettingsPicker.CAMERA_FPS },
                        modifier = Modifier.testTag("settings-camera-fps"),
                    )
                    SettingsDivider()
                    SettingsSwitchRow(
                        icon = R.drawable.ic_jumps,
                        title = stringResource(R.string.settings_jump_mark_start_title),
                        description = stringResource(R.string.settings_jump_mark_start_description),
                        checked = markMovementStart,
                        onCheckedChange = { checked ->
                            markMovementStart = checked
                            jumpSettings.markMovementStart = checked
                        },
                        modifier = Modifier.testTag("settings-jump-mark-start"),
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = R.drawable.ic_encoder,
                        title = stringResource(R.string.settings_plate_short_title),
                        summary = plateSummary,
                        onClick = { editPlateDiameter = true },
                        modifier = Modifier.testTag("settings-plate-diameter"),
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = R.drawable.ic_encoder,
                        title = stringResource(R.string.settings_default_loads_title),
                        summary = stringResource(R.string.settings_default_loads_summary),
                        onClick = {
                            defaultLoadsKg = EncoderExercise.entries.associateWith(encoderSettings::defaultLoadKg)
                            editDefaultLoads = true
                        },
                        modifier = Modifier.testTag("settings-default-loads"),
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = R.drawable.ic_ruler,
                        title = stringResource(R.string.settings_weight_step_title),
                        summary = weightStepSummary,
                        onClick = { picker = SettingsPicker.WEIGHT_STEP },
                        modifier = Modifier.testTag("settings-weight-step"),
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = R.drawable.ic_live_sensors,
                        title = stringResource(R.string.settings_live_encoder_title),
                        summary = liveEncoderSummary,
                        onClick = {
                            liveEncoderConfig = encoderSettings.liveAlertConfig
                            picker = SettingsPicker.LIVE_ENCODER
                        },
                        modifier = Modifier.testTag("settings-live-encoder"),
                    )
                }
            }

            item {
                SettingsGroup(stringResource(R.string.settings_data_section)) {
                    SettingsRow(
                        icon = R.drawable.ic_export,
                        title = stringResource(R.string.settings_data_backup_title),
                        summary = stringResource(R.string.settings_data_backup_summary),
                        enabled = exportFormat == null && !backupBusy,
                        onClick = { picker = SettingsPicker.DATA_BACKUP },
                        modifier = Modifier.testTag("settings-data-backup"),
                    )
                    exportFormat?.let { format ->
                        val formatTitle = when (format) {
                            DataExportFormat.JSON -> stringResource(R.string.settings_export_json)
                            DataExportFormat.CSV -> stringResource(R.string.settings_export_csv)
                        }
                        Text(
                            text = stringResource(R.string.settings_export_in_progress, formatTitle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
                                .semantics { liveRegion = LiveRegionMode.Polite },
                            style = OpenJumpTypes.Secondary,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                        )
                    }
                    if (backupBusy) {
                        Text(
                            text = stringResource(R.string.settings_backup_in_progress),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.sm).semantics { liveRegion = LiveRegionMode.Polite },
                            style = OpenJumpTypes.Secondary,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.sm))
                    }
                    SettingsDivider()
                    SettingsRow(
                        icon = R.drawable.ic_privacy,
                        title = stringResource(R.string.settings_privacy_title),
                        summary = stringResource(R.string.settings_privacy_summary),
                        onClick = onPrivacySelected,
                    )
                }
            }

            item {
                val installedVersion = remember(context) {
                    runCatching {
                        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
                    }.getOrDefault("")
                }
                SettingsGroup(stringResource(R.string.settings_about_section)) {
                    if (onTryDemoJump != null || onTryDemoEncoder != null) {
                        SettingsRow(
                            icon = R.drawable.ic_videocam,
                            title = stringResource(R.string.settings_sample_videos_title),
                            summary = stringResource(R.string.settings_sample_videos_summary),
                            onClick = { showSampleVideos = true },
                            modifier = Modifier.testTag("settings-sample-videos"),
                        )
                        SettingsDivider()
                    }
                    SettingsRow(
                        icon = R.drawable.ic_info,
                        title = stringResource(R.string.settings_about_title),
                        summary = installedVersion.takeIf { it.isNotBlank() }?.let {
                            stringResource(R.string.about_version, it)
                        } ?: stringResource(R.string.settings_about_summary),
                        onClick = onAboutSelected,
                    )
                }
            }
        }
    }

    when (picker) {
        SettingsPicker.LANGUAGE -> SettingsSelectionSheet(
            title = stringResource(R.string.settings_app_language),
            description = stringResource(R.string.settings_language_description),
            options = AppLanguage.entries.map { option ->
                SettingsOption(option, stringResource(option.titleResource()))
            },
            selected = language,
            onDismiss = { picker = null },
            onSelected = { selected ->
                picker = null
                language = selected
                AppLanguageManager.apply(selected)
            },
        )
        SettingsPicker.APPEARANCE -> AppearanceSheet(
            selectedTheme = displayPreferences.themeMode,
            dynamicColor = displayPreferences.dynamicColor,
            colorblindMode = displayPreferences.colorblindMode,
            onSelectTheme = app.displayPreferencesStore::setThemeMode,
            onDynamicColorChange = app.displayPreferencesStore::setDynamicColor,
            onColorblindModeChange = app.displayPreferencesStore::setColorblindMode,
            onDismiss = { picker = null },
        )
        SettingsPicker.CAMERA_FPS -> CameraFpsSheet(
            availableFps = availableFps,
            jumpFps = jumpFps,
            encoderFps = encoderFps,
            onJumpFpsSelected = { selected ->
                jumpFps = selected
                cameraSettings.setPreferredFps(RecordingUse.JUMPS, selected)
            },
            onEncoderFpsSelected = { selected ->
                encoderFps = selected
                cameraSettings.setPreferredFps(RecordingUse.ENCODER, selected)
            },
            onDismiss = { picker = null },
        )
        SettingsPicker.WEIGHT_STEP -> SettingsSelectionSheet(
            title = stringResource(R.string.settings_weight_step_title),
            description = stringResource(R.string.settings_weight_step_summary),
            options = WeightRulerStepOption.entries.map { option ->
                val formatted = "${WeightRulerMath.formatCompactNumber(option.stepFor(unitSystem.mass), locale)} $massUnitSymbol"
                SettingsOption(option, formatted)
            },
            selected = weightStepOption,
            onDismiss = { picker = null },
            onSelected = { selected ->
                weightStepOption = selected
                encoderSettings.weightRulerStepOption = selected
                picker = null
            },
        )
        SettingsPicker.LIVE_ENCODER -> LiveEncoderConfigSheet(
            initial = liveEncoderConfig,
            onTestAudio = null,
            onDismiss = { picker = null },
            onApply = { updated ->
                liveEncoderConfig = updated
                encoderSettings.liveAlertConfig = updated
            },
        )
        SettingsPicker.DATA_BACKUP -> DataBackupSheet(
            onExportJson = { picker = null; privacyFormat = DataExportFormat.JSON },
            onExportCsv = { picker = null; privacyFormat = DataExportFormat.CSV },
            onCreateBackup = { picker = null; backupPrivacy = true },
            onRestoreBackup = {
                picker = null
                backupOpenLauncher.launch(BACKUP_IMPORT_MIME_TYPES)
            },
            onDismiss = { picker = null },
        )
        null -> Unit
    }

    if (showSampleVideos) {
        SampleVideosSheet(
            onTryDemoJump = onTryDemoJump?.let { action ->
                {
                    showSampleVideos = false
                    action()
                }
            },
            onTryDemoEncoder = onTryDemoEncoder?.let { action ->
                {
                    showSampleVideos = false
                    action()
                }
            },
            onDismiss = { showSampleVideos = false },
        )
    }

    if (backupPrivacy) {
        AlertDialog(
            onDismissRequest = { if (!backupBusy) backupPrivacy = false },
            title = { Text(stringResource(R.string.settings_backup_privacy_title)) },
            text = { Text(stringResource(R.string.settings_backup_privacy_message)) },
            confirmButton = {
                TextButton(onClick = { backupPrivacy = false; backupCreateLauncher.launch("openjump_backup_${exportFileTimestamp()}$BACKUP_EXPORT_FILE_SUFFIX") }) { Text(stringResource(R.string.settings_export_choose_location)) }
            },
            dismissButton = { TextButton(onClick = { backupPrivacy = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    (backupState as? ManualBackupState.ReadyToRestore)?.let { ready ->
        val angleV2Warning = ready.angleV2Warning
        // La advertencia de perdida de analisis V2 es un **segundo dialogo** con su propia
        // confirmacion: la primera confirmacion solo describe la copia, y aceptarla no autoriza a
        // borrar analisis que la restauracion va a sustituir (JSON v1 o ZIP, con o sin analisis
        // dentro). El flag se reinicia con cada carga pendiente.
        var discardAngleV2 by remember(ready) { mutableStateOf(false) }
        if (angleV2Warning != null && discardAngleV2) {
            AlertDialog(
                onDismissRequest = { backupViewModel.cancelRestore() },
                modifier = Modifier.testTag("settings-backup-angle-v2-warning"),
                title = { Text(stringResource(R.string.settings_backup_restore_angle_v2_title)) },
                text = {
                    Text(
                        stringResource(
                            R.string.settings_backup_restore_angle_v2_message,
                            angleV2Warning.rootCount,
                            angleV2Warning.frameCount,
                            angleV2Warning.markCount,
                        ),
                    )
                },
                confirmButton = {
                    TextButton(onClick = { backupViewModel.confirmRestore() }) {
                        Text(stringResource(R.string.settings_backup_restore_angle_v2_confirm))
                    }
                },
                dismissButton = { TextButton(onClick = { backupViewModel.cancelRestore() }) { Text(stringResource(R.string.common_cancel)) } },
            )
        } else {
            AlertDialog(
                onDismissRequest = { backupViewModel.cancelRestore() },
                title = { Text(stringResource(R.string.settings_backup_restore_confirm_title)) },
                text = { Text(stringResource(R.string.settings_backup_restore_confirm_message, ready.summary.athleteCount, ready.summary.assessmentCount, ready.summary.encoderSessionCount)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            // Con advertencia V2 pendiente, este boton solo avanza al segundo dialogo;
                            // nunca restaura por si mismo.
                            if (angleV2Warning == null) backupViewModel.confirmRestore() else discardAngleV2 = true
                        },
                    ) { Text(stringResource(R.string.settings_backup_restore_confirm)) }
                },
                dismissButton = { TextButton(onClick = { backupViewModel.cancelRestore() }) { Text(stringResource(R.string.common_cancel)) } },
            )
        }
    }
    if (backupState is ManualBackupState.Restoring) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.settings_backup_restore_confirm_title)) },
            text = { Text(stringResource(R.string.settings_backup_in_progress)) },
            confirmButton = {},
        )
    }

    if (privacyFormat != null) {
        val format = requireNotNull(privacyFormat)
        AlertDialog(
            onDismissRequest = { privacyFormat = null },
            title = { Text(stringResource(R.string.settings_export_privacy_title)) },
            text = { Text(stringResource(R.string.settings_export_privacy_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        privacyFormat = null
                        val fileName = "openjump_data_${exportFileTimestamp()}.${format.extension}"
                        when (format) {
                            DataExportFormat.JSON -> jsonLauncher.launch(fileName)
                            DataExportFormat.CSV -> csvLauncher.launch(fileName)
                        }
                    },
                ) { Text(stringResource(R.string.settings_export_choose_location)) }
            },
            dismissButton = {
                TextButton(onClick = { privacyFormat = null }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }

    if (editDefaultLoads) {
        EncoderDefaultLoadsSheet(
            defaultsKg = defaultLoadsKg,
            unitProfile = unitSystem,
            onDismiss = { editDefaultLoads = false },
            onSave = { exercise, loadKg ->
                encoderSettings.setDefaultLoadKg(exercise, loadKg)
                defaultLoadsKg = defaultLoadsKg + (exercise to loadKg)
            },
            onReset = {
                encoderSettings.resetDefaultLoads()
                defaultLoadsKg = EncoderExercise.entries.associateWith { EncoderSettings.DEFAULT_LOAD_KG }
            },
        )
    }

    if (editPlateDiameter) {
        PlateDiameterRulerSheet(
            title = stringResource(R.string.settings_plate_label),
            initialCanonicalCm = plateDiameterCm,
            unitProfile = unitSystem,
            confirmLabel = stringResource(R.string.common_save),
            dismissLabel = stringResource(R.string.common_cancel),
            onDismiss = { editPlateDiameter = false },
            onConfirmCanonicalCm = { canonicalCm ->
                encoderSettings.defaultPlateDiameterCm = canonicalCm
                plateDiameterCm = canonicalCm
                editPlateDiameter = false
                scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.settings_default_saved)) }
            },
        )
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(title, style = OpenJumpTypes.SectionTitle)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = ShapeTokens.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
            ),
        ) {
            Column(content = content)
        }
    }
}

@Composable
private fun SettingsRow(
    @DrawableRes icon: Int,
    title: String,
    summary: String,
    onClick: () -> Unit,
    supporting: String? = null,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val semanticsLabel = listOfNotNull(title, summary, supporting).joinToString(". ")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = semanticsLabel
                stateDescription = summary
            }
            .padding(horizontal = Spacing.md, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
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
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                summary,
                style = OpenJumpTypes.Secondary,
                color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            supporting?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Row plus switch as one toggleable target. The switch itself is not clickable, so a single tap
 * always fires exactly one state change and the whole 72 dp row stays the accessible hit area.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SampleVideosSheet(
    onTryDemoJump: (() -> Unit)?,
    onTryDemoEncoder: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = Spacing.screenHorizontal)
                .padding(bottom = Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Text(
                stringResource(R.string.settings_sample_videos_title),
                style = OpenJumpTypes.ScreenTitle,
            )
            Text(
                stringResource(R.string.settings_sample_videos_summary),
                style = OpenJumpTypes.Secondary,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(
                shape = ShapeTokens.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                ),
            ) {
                Column {
                    if (onTryDemoJump != null) {
                        SettingsRow(
                            icon = R.drawable.ic_jumps,
                            title = stringResource(R.string.home_jumps_title),
                            summary = stringResource(R.string.home_try_sample_video),
                            onClick = onTryDemoJump,
                            modifier = Modifier.testTag("settings-sample-video-jump"),
                        )
                    }
                    if (onTryDemoJump != null && onTryDemoEncoder != null) {
                        SettingsDivider()
                    }
                    if (onTryDemoEncoder != null) {
                        SettingsRow(
                            icon = R.drawable.ic_encoder,
                            title = stringResource(R.string.home_encoder_title),
                            summary = stringResource(R.string.encoder_try_sample_video),
                            onClick = onTryDemoEncoder,
                            modifier = Modifier.testTag("settings-sample-video-encoder"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    @DrawableRes icon: Int,
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(MaterialTheme.shapes.medium)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = Spacing.md, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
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
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                description,
                style = OpenJumpTypes.Secondary,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 64.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppearanceSheet(
    selectedTheme: ThemeMode,
    dynamicColor: Boolean,
    colorblindMode: Boolean,
    onSelectTheme: (ThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onColorblindModeChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = Spacing.screenHorizontal)
                .padding(bottom = Spacing.lg)
                .testTag("settings-appearance-sheet"),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(
                    stringResource(R.string.settings_appearance_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    stringResource(R.string.settings_theme_description),
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Surface(
                shape = ShapeTokens.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            ) {
                Column {
                    ThemeMode.entries.forEachIndexed { index, mode ->
                        if (index > 0) SettingsDivider()
                        ListItem(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .selectable(
                                    selected = mode == selectedTheme,
                                    role = Role.RadioButton,
                                    onClick = { onSelectTheme(mode) },
                                ),
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                            leadingContent = { RadioButton(selected = mode == selectedTheme, onClick = null) },
                            headlineContent = { Text(stringResource(mode.titleResource())) },
                        )
                    }
                }
            }
            Surface(
                shape = ShapeTokens.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            ) {
                Column {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        SettingsSwitchRow(
                            icon = R.drawable.ic_palette,
                            title = stringResource(R.string.settings_dynamic_color_title),
                            description = stringResource(R.string.settings_dynamic_color_description),
                            checked = dynamicColor,
                            onCheckedChange = onDynamicColorChange,
                            modifier = Modifier.testTag("settings-dynamic-color"),
                        )
                        SettingsDivider()
                    }
                    SettingsSwitchRow(
                        icon = R.drawable.ic_palette,
                        title = stringResource(R.string.settings_colorblind_mode_title),
                        description = stringResource(R.string.settings_colorblind_mode_description),
                        checked = colorblindMode,
                        onCheckedChange = onColorblindModeChange,
                        modifier = Modifier.testTag("settings-colorblind-mode"),
                    )
                }
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.common_back)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CameraFpsSheet(
    availableFps: List<Int>,
    jumpFps: Int,
    encoderFps: Int,
    onJumpFpsSelected: (Int) -> Unit,
    onEncoderFpsSelected: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val fpsOptions = remember(availableFps) { listOf(CameraSettings.AUTO) + availableFps }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = Spacing.screenHorizontal)
                .padding(bottom = Spacing.lg)
                .testTag("settings-camera-fps-sheet"),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(
                    stringResource(R.string.settings_camera_fps_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.testTag("settings-fps-picker-title"),
                )
                Text(
                    stringResource(R.string.settings_fps_description),
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Surface(
                shape = ShapeTokens.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            ) {
                Column {
                    CameraFpsSegmentedRow(
                        icon = R.drawable.ic_jumps,
                        title = stringResource(R.string.settings_fps_title_jumps),
                        options = fpsOptions,
                        selectedFps = jumpFps,
                        tagPrefix = "settings-fps-jumps",
                        onSelected = onJumpFpsSelected,
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )
                    CameraFpsSegmentedRow(
                        icon = R.drawable.ic_encoder,
                        title = stringResource(R.string.settings_fps_title_encoder),
                        options = fpsOptions,
                        selectedFps = encoderFps,
                        tagPrefix = "settings-fps-encoder",
                        onSelected = onEncoderFpsSelected,
                    )
                }
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.common_back)) }
        }
    }
}

@Composable
private fun CameraFpsSegmentedRow(
    @DrawableRes icon: Int,
    title: String,
    options: List<Int>,
    selectedFps: Int,
    tagPrefix: String,
    onSelected: (Int) -> Unit,
) {
    val selectedSummary = if (selectedFps == CameraSettings.AUTO) {
        stringResource(R.string.settings_fps_auto)
    } else {
        stringResource(R.string.settings_fps_value, selectedFps)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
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
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .weight(1f)
                    .testTag(tagPrefix),
            )
            Text(
                text = selectedSummary,
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Surface(
            shape = ShapeTokens.small,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                options.forEach { fps ->
                    val accessibleLabel = if (fps == CameraSettings.AUTO) {
                        stringResource(R.string.settings_fps_auto)
                    } else {
                        stringResource(R.string.settings_fps_value, fps)
                    }
                    val compactLabel = if (fps == CameraSettings.AUTO) {
                        stringResource(R.string.settings_fps_auto)
                    } else {
                        fps.toString()
                    }
                    val isSelected = fps == selectedFps
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(ShapeTokens.small)
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primary
                                else androidx.compose.ui.graphics.Color.Transparent,
                            )
                            .selectable(
                                selected = isSelected,
                                role = Role.RadioButton,
                                onClick = { onSelected(fps) },
                            )
                            .semantics { contentDescription = accessibleLabel }
                            .testTag("$tagPrefix-$fps")
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = compactLabel,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                fontFeatureSettings = "tnum",
                            ),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DataBackupSheet(
    onExportJson: () -> Unit,
    onExportCsv: () -> Unit,
    onCreateBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = Spacing.screenHorizontal)
                .padding(bottom = Spacing.lg)
                .testTag("settings-data-backup-sheet"),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(
                    stringResource(R.string.settings_data_backup_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    stringResource(R.string.settings_data_description),
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Surface(
                shape = ShapeTokens.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            ) {
                Column {
                    SettingsRow(
                        icon = R.drawable.ic_export,
                        title = stringResource(R.string.settings_export_json),
                        summary = stringResource(R.string.settings_export_json_description),
                        onClick = onExportJson,
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = R.drawable.ic_export,
                        title = stringResource(R.string.settings_export_csv),
                        summary = stringResource(R.string.settings_export_csv_description),
                        onClick = onExportCsv,
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = R.drawable.ic_export,
                        title = stringResource(R.string.settings_backup_create),
                        summary = stringResource(R.string.settings_backup_create_description),
                        onClick = onCreateBackup,
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = R.drawable.ic_export,
                        title = stringResource(R.string.settings_backup_restore),
                        summary = stringResource(R.string.settings_backup_restore_description),
                        onClick = onRestoreBackup,
                    )
                }
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.common_cancel)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> SettingsSelectionSheet(
    title: String,
    description: String,
    options: List<SettingsOption<T>>,
    selected: T,
    onDismiss: () -> Unit,
    onSelected: (T) -> Unit,
    titleTestTag: String? = null,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Column(
                modifier = Modifier.padding(horizontal = Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = if (titleTestTag != null) Modifier.testTag(titleTestTag) else Modifier,
                )
                Text(
                    description,
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn(
                contentPadding = PaddingValues(vertical = Spacing.md),
                modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp),
            ) {
                items(options) { option ->
                    ListItem(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .selectable(
                                selected = option.value == selected,
                                enabled = option.enabled,
                                role = Role.RadioButton,
                                onClick = { onSelected(option.value) },
                            ),
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        leadingContent = {
                            RadioButton(
                                selected = option.value == selected,
                                onClick = null,
                                enabled = option.enabled,
                            )
                        },
                        headlineContent = { Text(option.title) },
                        supportingContent = option.description?.let { descriptionText ->
                            {
                                Text(
                                    descriptionText,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                    )
                }
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.common_cancel)) }
        }
    }
}

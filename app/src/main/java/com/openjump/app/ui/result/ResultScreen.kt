package com.openjump.app.ui.result

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.openjump.app.R
import com.openjump.app.data.PersonalRecord
import com.openjump.app.ui.Formatting
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.components.DiscardConfirmDialog
import com.openjump.app.ui.components.InfoBanner
import com.openjump.app.ui.components.OpenJumpTopAppBar
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.ui.titleResource
import com.openjump.app.video.AppSession
import com.openjump.app.video.BilateralFeedbackKind
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultScreen(
    onHome: () -> Unit,
    onCorrect: () -> Unit,
    onSaved: ((List<PersonalRecord>) -> Unit)? = null,
    // F-004: final bilateral save lands on the persisted detail via this
    // callback. Null preserves the legacy records-only behavior for callers
    // that do not navigate to a saved detail.
    onBilateralSaved: ((Long, List<PersonalRecord>) -> Unit)? = null,
    athleteName: String? = null,
    viewModel: ResultViewModel = viewModel(factory = ResultViewModel.Factory),
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val shareScope = rememberCoroutineScope()
    var showShareDialog by rememberSaveable { mutableStateOf(false) }
    var sharingCard by rememberSaveable { mutableStateOf(false) }
    var shareError by rememberSaveable { mutableStateOf(false) }
    val draft by AppSession.draft.collectAsStateWithLifecycle()
    val bilateral by AppSession.bilateral.collectAsStateWithLifecycle()
    val frameIndex by AppSession.frameIndex.collectAsStateWithLifecycle()
    val seriesAttempt by AppSession.seriesAttempt.collectAsStateWithLifecycle()
    val seriesTargetAttempts by AppSession.seriesTargetAttempts.collectAsStateWithLifecycle()
    val saveState by viewModel.saveState.collectAsStateWithLifecycle()
    val benchmark by viewModel.benchmark.collectAsStateWithLifecycle()
    // Dismissing only clears this flag; the draft stays intact for Correct/Save.
    // Dialog intent must not reappear for a different draft after process death.
    var confirmDiscard by remember { mutableStateOf(false) }
    // Saving/Saved never confirm: the save-navigation owns the exit, never a duplicate save.
    val discardEnabled = shouldConfirmResultDiscard(saveState)
    // Claim-once guard for the bilateral Accept: the synchronous claim below drops a
    // rapid second tap before recomposition disables the button. Scoped to the active
    // attempt/session so the next attempt recomposes with a fresh guard; the completed
    // bilateral route above is untouched.
    var bilateralAcceptInFlight by remember(draft?.sessionKey, bilateral?.sessionKey) {
        mutableStateOf(false)
    }
    val detectedFps = frameIndex?.detectedFps ?: 0
    val completedBilateral = remember(bilateral) { AppSession.bilateralComparison() }
    if (completedBilateral != null) {
        var showCompletedFeedback by rememberSaveable(completedBilateral.sessionKey) { mutableStateOf(false) }
        LaunchedEffect(completedBilateral.sessionKey) {
            if (AppSession.takeBilateralFeedback(completedBilateral.sessionKey)?.kind == BilateralFeedbackKind.COMPLETE) {
                showCompletedFeedback = true
            }
        }
        BilateralLiveResultScreen(
            comparison = completedBilateral,
            completionFeedback = showCompletedFeedback,
            onSaved = { records ->
                if (onSaved != null) onSaved(records) else { AppSession.reset(); onHome() }
            },
            onBilateralSaved = onBilateralSaved ?: { _, records ->
                if (onSaved != null) onSaved(records) else { AppSession.reset(); onHome() }
            },
            onDiscard = { AppSession.reset(); onHome() },
        )
        return
    }
    val presentationAttempt = remember(draft, detectedFps) {
        runCatching {
            viewModel.presentLive(requireNotNull(draft) { "No hay una medición completa." }, detectedFps)
        }
    }
    val presentation = presentationAttempt.getOrNull()

    if (draft == null || presentation == null) {
        InvalidResultScreen(
            message = stringResource(R.string.result_invalid_body),
            onCorrect = onCorrect,
            onHome = {
                AppSession.reset()
                onHome()
            },
        )
        return
    }

    LaunchedEffect(
        draft?.athleteId,
        presentation.result.protocolId,
        draft?.setup?.side,
        presentation.result.primaryMetric,
        bilateral,
    ) {
        if (bilateral == null) {
            val activeDraft = draft ?: return@LaunchedEffect
            viewModel.loadBenchmark(
                athleteId = activeDraft.athleteId,
                protocolId = presentation.result.protocolId,
                side = activeDraft.setup.side,
                currentMetric = presentation.result.primaryMetric,
            )
        }
    }

    var showOverflowMenu by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            OpenJumpTopAppBar(
                title = if (bilateral != null) stringResource(R.string.protocol_bilateral_title)
                    else stringResource(presentation.uiModel.protocolId.titleResource()),
                subtitle = if (bilateral != null && bilateral!!.currentSide != null) {
                    val side = stringResource(if (bilateral!!.currentSide == com.openjump.app.protocol.MeasurementSide.LEFT)
                        R.string.protocol_side_left else R.string.protocol_side_right)
                    if (bilateral!!.targetAttempts == 1) side else stringResource(
                        R.string.bilateral_progress, side, bilateral!!.currentSideAttempt, bilateral!!.targetAttempts,
                    )
                } else stringResource(presentation.uiModel.method.titleResource()),
                onNavigationClick = onCorrect,
                navigationContentDescription = stringResource(R.string.result_correct),
                actions = {
                    if (bilateral == null) {
                        IconButton(
                            onClick = {
                                shareError = false
                                showShareDialog = true
                            },
                            enabled = !sharingCard,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_angle_share),
                                contentDescription = stringResource(R.string.result_share_action),
                            )
                        }
                    }
                    Box {
                        val moreDescription = stringResource(R.string.encoder_reference_more_options)
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            enabled = discardEnabled,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_more_vert),
                                contentDescription = moreDescription,
                            )
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(R.string.common_discard),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_delete_outline),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(20.dp),
                                    )
                                },
                                enabled = discardEnabled,
                                onClick = {
                                    showOverflowMenu = false
                                    confirmDiscard = true
                                },
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                tonalElevation = 3.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    when (saveState) {
                        is SaveState.Error -> InfoBanner(
                            title = stringResource(R.string.result_save_error),
                            body = stringResource(R.string.result_save_error_body),
                            warning = true,
                        )
                        SaveState.Saved -> InfoBanner(
                            stringResource(R.string.common_saved),
                            stringResource(R.string.result_saved_body),
                        )
                        SaveState.Idle, SaveState.Saving -> Unit
                    }
                    val primaryAction = {
                        val activeBilateral = AppSession.bilateral.value
                        if (activeBilateral != null) {
                            if (!bilateralAcceptInFlight) {
                                bilateralAcceptInFlight = true
                                try {
                                    val advance = AppSession.acceptBilateralAttempt(draft!!.sessionKey, presentation.result, detectedFps)
                                    if (advance == com.openjump.app.video.BilateralAdvance.CONTINUE) onSaved?.invoke(emptyList())
                                } catch (error: Exception) {
                                    bilateralAcceptInFlight = false
                                    throw error
                                }
                            }
                        } else {
                            if (saveState is SaveState.Error) viewModel.clearError()
                            viewModel.save(draft!!, presentation.result, detectedFps, frameIndex = frameIndex) { records ->
                                if (onSaved != null) onSaved(records) else {
                                    AppSession.reset()
                                    onHome()
                                }
                            }
                        }
                    }
                    val primaryEnabled = resultAcceptEnabled(
                        bilateralActive = bilateral != null,
                        bilateralAcceptInFlight = bilateralAcceptInFlight,
                        saveState = saveState,
                    )
                    val primaryLabel = if (saveState == SaveState.Saving) {
                        stringResource(R.string.common_saving)
                    } else if (bilateral != null) {
                        if (bilateral!!.attempts.size + 1 == bilateral!!.targetAttempts * 2)
                            stringResource(R.string.bilateral_view_results)
                        else stringResource(R.string.bilateral_accept_continue)
                    } else if (seriesAttempt < seriesTargetAttempts) {
                        stringResource(R.string.result_save_and_mark_jump, seriesAttempt + 1)
                    } else {
                        stringResource(R.string.result_save_measurement)
                    }
                    val fontScale = LocalDensity.current.fontScale
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val stackActions = maxWidth < 340.dp || fontScale >= 1.3f
                        if (stackActions) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                            ) {
                                Button(
                                    onClick = primaryAction,
                                    enabled = primaryEnabled,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                                ) { Text(primaryLabel) }
                                OutlinedButton(
                                    onClick = onCorrect,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                ) { Text(stringResource(R.string.result_correct)) }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedButton(
                                    onClick = onCorrect,
                                    modifier = Modifier.heightIn(min = 52.dp),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                ) {
                                    Text(stringResource(R.string.result_correct))
                                }
                                Button(
                                    onClick = primaryAction,
                                    enabled = primaryEnabled,
                                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                                ) {
                                    Text(primaryLabel)
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        JumpResultTabbedContent(
            model = presentation.uiModel,
            knownVideoIndex = frameIndex,
            modifier = Modifier.fillMaxSize().padding(padding),
            benchmark = if (bilateral == null) benchmark else null,
            athleteName = athleteName,
            onNoteChange = if (showMeasurementNotesForResult(bilateral != null)) {
                {
                    AppSession.updateMeasurementNote(it)
                    viewModel.clearError()
                }
            } else null,
            noteEnabled = bilateral == null && saveState != SaveState.Saving && saveState != SaveState.Saved,
            showNotes = showMeasurementNotesForResult(bilateral != null),
        )
    }
    if (showShareDialog && bilateral == null) {
        val model = presentation.uiModel
        val protocolTitle = jumpShareTitle(resources, model.protocolId, model.attempt.side)
        val methodLabel = stringResource(model.method.titleResource())
        val primaryLabel = stringResource(model.primaryMetric.key.titleResource())
        val primaryValue = ResultText.formatMetric(model.primaryMetric, locale, unitSystem)
        val secondaryMetrics = model.secondaryMetrics.map { metric ->
            JumpResultShareMetric(
                label = stringResource(metric.key.titleResource()),
                value = ResultText.formatMetric(metric, locale, unitSystem),
            )
        }
        val estPeakPowerLabel = stringResource(R.string.share_studio_est_peak_power_short)
        val estRelPowerLabel = stringResource(R.string.share_studio_est_rel_power_short)
        val estPowerNote = stringResource(R.string.share_studio_est_sayers_note)
        val estimatedPowerMetrics = remember(model.estimatedMetrics, estPeakPowerLabel, estRelPowerLabel, locale, unitSystem) {
            extractJumpEstimatedPowerMetrics(
                estimatedMetrics = model.estimatedMetrics,
                peakPowerLabel = estPeakPowerLabel,
                relativePowerLabel = estRelPowerLabel,
                locale = locale,
                unitSystem = unitSystem,
            )
        }
        val chooserTitle = stringResource(R.string.result_share_chooser_title)
        val footerLabel = stringResource(R.string.result_share_footer)
        val baseCardData = remember(
            protocolTitle,
            methodLabel,
            primaryLabel,
            primaryValue,
            secondaryMetrics,
            estimatedPowerMetrics,
            estPowerNote,
            athleteName,
            footerLabel,
        ) {
            JumpResultShareCardData(
                protocolTitle = protocolTitle,
                methodLabel = methodLabel,
                primaryLabel = primaryLabel,
                primaryValue = primaryValue,
                secondaryMetrics = secondaryMetrics,
                estimatedPowerMetrics = estimatedPowerMetrics,
                estimatedPowerNote = if (estimatedPowerMetrics.isNotEmpty()) estPowerNote else null,
                dateLabel = Formatting.dateTimeToText(System.currentTimeMillis(), locale),
                athleteName = athleteName,
                footerLabel = footerLabel,
            )
        }
        val frameRequests = remember(draft, resources) {
            selectJumpShareFrameRequests(draft?.orderedMarks().orEmpty()) { mark ->
                resources.getString(mark.key.type.titleResource(short = true))
            }
        }
        val readyLabel = stringResource(R.string.video_hud_phase_ready)
        val inFlightLabel = stringResource(R.string.video_hud_phase_flight)
        val landedLabel = stringResource(R.string.video_hud_phase_landed)
        val videoExportSource = remember(draft, frameIndex, baseCardData, readyLabel, inFlightLabel, landedLabel) {
            val marks = draft?.orderedMarks().orEmpty()
            val takeoffPts = marks.firstOrNull { it.key.type == com.openjump.app.protocol.EventType.TAKEOFF }?.ptsUs
            val landingPts = marks.lastOrNull { it.key.type == com.openjump.app.protocol.EventType.LANDING }?.ptsUs
            val firstEventPts = marks.minOfOrNull { it.ptsUs } ?: takeoffPts
            val lastEventPts = marks.maxOfOrNull { it.ptsUs } ?: landingPts ?: takeoffPts
            buildJumpVideoExportSource(
                videoUri = draft?.videoUri,
                videoIndex = frameIndex,
                cardData = baseCardData,
                takeoffPtsUs = takeoffPts,
                landingPtsUs = landingPts,
                firstEventPtsUs = firstEventPts,
                lastEventPtsUs = lastEventPts,
                readyLabel = readyLabel,
                inFlightLabel = inFlightLabel,
                landedLabel = landedLabel,
            )
        }
        ResultShareStudioSheet(
            cardData = baseCardData,
            videoUri = draft?.videoUri,
            frameRequests = frameRequests,
            sharing = sharingCard,
            shareError = shareError,
            onConfirmShare = { options, photos ->
                sharingCard = true
                shareError = false
                shareScope.launch {
                    val launched = runCatching {
                        JumpResultShareStager.share(context, baseCardData, chooserTitle, options, photos)
                    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(false)
                    sharingCard = false
                    if (launched) showShareDialog = false else shareError = true
                }
            },
            onDismiss = { showShareDialog = false },
            videoExportSource = videoExportSource,
        )
    }
    if (confirmDiscard && discardEnabled) {
        DiscardConfirmDialog(
            title = stringResource(R.string.result_discard_title),
            body = stringResource(R.string.result_discard_body),
            onConfirm = {
                confirmDiscard = false
                AppSession.reset()
                onHome()
            },
            onDismiss = { confirmDiscard = false },
        )
    }
}

/**
 * The non-bilateral Discard button asks for confirmation before [AppSession.reset].
 * Saving/Saved never confirm (the save-navigation owns the exit). The bilateral live
 * route, [InvalidResultScreen] and onCorrect keep their previous semantics.
 */
internal fun shouldConfirmResultDiscard(saveState: SaveState): Boolean =
    saveState != SaveState.Saving && saveState != SaveState.Saved

/**
 * Accept-button enabled state. The bilateral branch ignores [SaveState] (that flow
 * has no async save; [AppSession.acceptBilateralAttempt] is synchronous and
 * idempotent by sessionKey) and renders disabled once the in-flight claim is held,
 * so a rapid second tap cannot queue a duplicate accept. The unilateral branch
 * keeps its Saving/Saved guard unchanged.
 */
internal fun resultAcceptEnabled(
    bilateralActive: Boolean,
    bilateralAcceptInFlight: Boolean,
    saveState: SaveState,
): Boolean = if (bilateralActive) {
    !bilateralAcceptInFlight
} else {
    saveState != SaveState.Saving && saveState != SaveState.Saved
}

@Composable
private fun InvalidResultScreen(
    message: String,
    onCorrect: () -> Unit,
    onHome: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.result_review_markers), style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))
        Button(onClick = onCorrect, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.result_correct))
        }
        TextButton(onClick = onHome, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.result_back_home))
        }
    }
}

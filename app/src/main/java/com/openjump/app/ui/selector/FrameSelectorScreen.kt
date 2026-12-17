package com.openjump.app.ui.selector

import android.content.Intent
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import com.openjump.app.R
import com.openjump.app.OpenJumpApp
import com.openjump.app.ui.components.PlateDiameterRulerSheet
import com.openjump.app.data.anthropometricsSnapshotFor
import com.openjump.app.encoder.EncoderDraft
import com.openjump.app.math.ProtocolCalculator
import com.openjump.app.protocol.EventKey
import com.openjump.app.protocol.EventMark
import com.openjump.app.protocol.EventType
import com.openjump.app.protocol.HorizontalJumpStage
import com.openjump.app.protocol.MeasurementDraft
import com.openjump.app.protocol.MeasurementSide
import com.openjump.app.protocol.MetricKey
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.protocol.ProtocolResult
import com.openjump.app.protocol.VideoSource
import com.openjump.app.settings.EncoderSettings
import com.openjump.app.settings.HorizontalDistanceUnit
import com.openjump.app.settings.ShortLengthUnit
import com.openjump.app.settings.UnitProfile
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.tracking.TrackingFrameResult
import com.openjump.app.tracking.TrackingStatus
import com.openjump.app.tracking.VideoPresentationGeometry
import com.openjump.app.ui.Formatting
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.UnitAwareNumericInputState
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.components.JumpFlowStep
import com.openjump.app.ui.components.OpenJumpTopAppBar
import com.openjump.app.ui.components.ProtocolFeedbackBanner
import com.openjump.app.data.PersonalRecord
import com.openjump.app.ui.angles.AngleSourceZoomControls
import com.openjump.app.ui.athletes.PersonalRecordFeedbackBanner
import com.openjump.app.ui.components.ProtocolFeedbackLevel
import com.openjump.app.ui.components.QuickAthletePicker
import com.openjump.app.ui.components.VideoPreparationOverlay
import com.openjump.app.ui.components.VideoSourceInfoAction
import com.openjump.app.ui.components.VideoSourceInfoRow
import com.openjump.app.ui.components.remainingVideoPreparationFeedbackDelayMs
import java.util.Locale
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.titleResource
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.video.AppSession
import com.openjump.app.video.BilateralFeedback
import com.openjump.app.video.BilateralFeedbackKind
import com.openjump.app.video.SeriesFeedback
import com.openjump.app.video.completedCount
import com.openjump.app.video.VideoFrameIndex
import kotlin.math.roundToInt

private data class SelectorDisplayMode(
    val isPlaying: Boolean,
    val isSeeking: Boolean,
    val canMark: Boolean,
    val hasRenderedFrame: Boolean,
)

private data class VisibleProtocolFeedback(
    val event: java.io.Serializable,
    val expiresAtElapsedMs: Long,
) : java.io.Serializable

internal fun shouldDelayInitialRecordingSpinner(source: VideoSource?, hasCachedIndex: Boolean): Boolean =
    source == VideoSource.RECORDED && !hasCachedIndex

@Composable
private fun bilateralFeedbackText(feedback: BilateralFeedback): Pair<String, String> {
    val side = stringResource(if (feedback.side == MeasurementSide.LEFT) R.string.protocol_side_left else R.string.protocol_side_right)
    val next = feedback.nextSide?.let {
        stringResource(if (it == MeasurementSide.LEFT) R.string.protocol_side_left else R.string.protocol_side_right)
    }
    val count = feedback.completedCount
    val target = feedback.targetAttempts
    return when (feedback.kind) {
        BilateralFeedbackKind.ATTEMPT -> stringResource(R.string.bilateral_attempt_saved, side, count, target) to
            stringResource(R.string.bilateral_attempt_saved_accessibility, side, count, target)
        BilateralFeedbackKind.SIDE_COMPLETE -> when {
            target == 1 && next != null -> stringResource(R.string.bilateral_side_finished_next_single, side, next) to
                stringResource(R.string.bilateral_side_finished_single_accessibility, side, next)
            next != null -> stringResource(R.string.bilateral_side_finished_next, side, count, target, next) to
                stringResource(R.string.bilateral_side_finished_accessibility, side, count, target, next)
            target == 1 -> stringResource(R.string.bilateral_side_finished_single, side) to side
            else -> stringResource(R.string.bilateral_side_finished, side, count, target) to side
        }
        BilateralFeedbackKind.COMPLETE -> stringResource(R.string.bilateral_complete_feedback) to
            stringResource(R.string.bilateral_complete_feedback)
    }
}

/**
 * Pantalla de análisis manual: navegación frame a frame (PTS reales) con
 * barra de navegación (seekbar) y el flujo de marcadores.
 *
 * El frame se muestra en un PlayerView con SurfaceView y ajuste FIT/CROP:
 * Media3 aplica rotación/aspecto y el codec renderiza directamente por GPU. La
 * etiqueta muestra el frame en base 1 ("Frame 1" para el índice 0).
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalFoundationApi::class)
@Composable
fun FrameSelectorScreen(
    onBack: () -> Unit,
    onCompute: () -> Unit,
    recordFeedback: List<PersonalRecord> = emptyList(),
    onRecordFeedbackConsumed: () -> Unit = {},
    recordedVideoStopElapsedMs: Long? = null,
    viewModel: FrameSelectorViewModel = viewModel(factory = FrameSelectorViewModel.Factory),
) {
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val player by viewModel.player.collectAsStateWithLifecycle()
    val initialDisplay = remember(viewModel) { viewModel.displayState.value }
    val displayMode by remember(viewModel) {
        viewModel.displayState
            .map {
                SelectorDisplayMode(
                    isPlaying = it.isPlaying,
                    isSeeking = it.isSeeking,
                    canMark = it.canMark,
                    hasRenderedFrame = it.renderedIndex != null,
                )
            }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = SelectorDisplayMode(
            isPlaying = initialDisplay.isPlaying,
            isSeeking = initialDisplay.isSeeking,
            canMark = initialDisplay.canMark,
            hasRenderedFrame = initialDisplay.renderedIndex != null,
        ),
    )
    val renderedIndexFlow = remember(viewModel) {
        viewModel.displayState
            .map { it.renderedIndex }
            .distinctUntilChanged()
    }
    val playbackSpeed by viewModel.playbackSpeed.collectAsStateWithLifecycle()
    val trackingState by viewModel.trackingState.collectAsStateWithLifecycle()
    val plateDetectionState by viewModel.plateDetectionState.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val androidContext = LocalContext.current
    val resources = LocalResources.current
    val app = androidContext.applicationContext as OpenJumpApp
    val activeAthletes by remember(app) { app.athleteRepository.active() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val roster by AppSession.testingParticipantIds.collectAsStateWithLifecycle()
    val shareTrajectoryTitle = stringResource(R.string.selector_share_trajectory)
    val localizedEventLabels = remember(resources) {
        EventType.entries.associateWith { resources.getString(it.titleResource()) }
    }
    val saveExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("video/mp4"),
    ) { destination ->
        destination?.let(viewModel::saveTrajectoryExport)
    }

    val index by AppSession.frameIndex.collectAsStateWithLifecycle()
    val videoUri by AppSession.videoUri.collectAsStateWithLifecycle()
    val draft by AppSession.draft.collectAsStateWithLifecycle()
    val bilateralSession by AppSession.bilateral.collectAsStateWithLifecycle()
    val encoderDraft by AppSession.encoderDraft.collectAsStateWithLifecycle()
    val seriesAttempt by AppSession.seriesAttempt.collectAsStateWithLifecycle()
    val seriesTargetAttempts by AppSession.seriesTargetAttempts.collectAsStateWithLifecycle()
    // Snapshot at entry: indexing may finish before the first frame is rendered.
    // Reusing a video keeps AppSession.frameIndex, so later visits retain the usual UI.
    val firstRecordedPreparation = remember(videoUri) {
        shouldDelayInitialRecordingSpinner(
            source = draft?.source ?: encoderDraft?.source,
            hasCachedIndex = index != null,
        )
    }
    val preparationFeedbackDelayMs = remember(videoUri) {
        remainingVideoPreparationFeedbackDelayMs(recordedVideoStopElapsedMs, SystemClock.elapsedRealtime())
    }
    var firstPreparationComplete by remember(videoUri) { mutableStateOf(false) }

    LaunchedEffect(loading) {
        if (!loading) firstPreparationComplete = true
    }
    val preparingFirstRecording = loading && firstRecordedPreparation && !firstPreparationComplete
    val bilateralProgressText = bilateralSession?.currentSide?.let { side ->
        val sideName = stringResource(if (side == MeasurementSide.LEFT) R.string.protocol_side_left else R.string.protocol_side_right)
        if (bilateralSession!!.targetAttempts == 1) sideName else stringResource(
            R.string.bilateral_progress, sideName, bilateralSession!!.currentSideAttempt, bilateralSession!!.targetAttempts,
        )
    }
    // One consumed event, with a real expiry: rotation preserves only its remaining
    // lifetime. A recomposition cannot synthesize an event from progress counters.
    var visibleFeedback by rememberSaveable(bilateralSession?.sessionKey ?: draft?.sessionKey) {
        mutableStateOf<VisibleProtocolFeedback?>(null)
    }
    fun showFeedback(event: java.io.Serializable) {
        visibleFeedback = VisibleProtocolFeedback(
            event, SystemClock.elapsedRealtime() +
                if (event is BilateralFeedback && event.kind == BilateralFeedbackKind.SIDE_COMPLETE) 3200L else 2200L,
        )
    }
    val visible = visibleFeedback?.takeIf { it.expiresAtElapsedMs > SystemClock.elapsedRealtime() }
    val feedback = visible?.event
    LaunchedEffect(visibleFeedback?.event) {
        visibleFeedback?.let { shown ->
            delay((shown.expiresAtElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            if (visibleFeedback == shown) visibleFeedback = null
        }
    }
    var shownRecords by remember { mutableStateOf<List<PersonalRecord>>(emptyList()) }
    LaunchedEffect(recordFeedback) {
        if (recordFeedback.isNotEmpty()) {
            shownRecords = recordFeedback
            onRecordFeedbackConsumed()
            delay(4_000L)
            if (shownRecords == recordFeedback) shownRecords = emptyList()
        }
    }
    val feedbackText = when (feedback) {
        is BilateralFeedback -> bilateralFeedbackText(feedback)
        is SeriesFeedback -> stringResource(R.string.series_attempt_saved, feedback.savedAttempt, feedback.targetAttempts).let { it to it }
        else -> null
    }
    val seriesPresentation = remember(seriesAttempt, seriesTargetAttempts, bilateralProgressText) {
        seriesPresentationFor(seriesAttempt, seriesTargetAttempts).copy(
            showProgress = bilateralSession != null || seriesPresentationFor(seriesAttempt, seriesTargetAttempts).showProgress,
            progressResource = R.string.camera_jump_progress.takeIf { bilateralSession != null } ?: seriesPresentationFor(seriesAttempt, seriesTargetAttempts).progressResource,
            progressArgs = if (bilateralSession != null) emptyList() else seriesPresentationFor(seriesAttempt, seriesTargetAttempts).progressArgs,
            progressTextOverride = bilateralProgressText,
        )
    }
    val isEncoder = encoderDraft != null
    // F034 scoped orientation covers the whole analysis entry (selector review
    // and encoder reference): FULL_SENSOR while visible, PORTRAIT on dispose.
    // Manifest keeps portrait + configChanges, so rotation never recreates.
    val analysisActivityEntry = remember(androidContext) { androidContext.findAnalysisActivity() }
    DisposableEffect(analysisActivityEntry) {
        analysisActivityEntry?.applyAnalysisOrientation(AnalysisOrientationPolicy.onEnter())
        onDispose {
            analysisActivityEntry?.applyAnalysisOrientation(AnalysisOrientationPolicy.onExit())
        }
    }
    // Encoder preparation has a fixed viewport/action pane. The shared selector
    // remains unchanged for jumps and for canonical trajectory review.
    if (encoderDraft != null && !EncoderReviewPolicy.resolve(
            EncoderReviewInput(trackingState.phase, trackingState.results, encoderDraft!!.tracking, exportState.blocksViewer),
        ).visible
    ) {
        EncoderReferenceScreen(
            viewModel = viewModel,
            draft = requireNotNull(encoderDraft),
            athleteName = remember(activeAthletes, encoderDraft?.athleteId) {
                activeAthletes.firstOrNull { it.id == encoderDraft?.athleteId }?.displayName
            },
            onBack = onBack,
            preparingFirstRecording = preparingFirstRecording,
            preparationFeedbackDelayMs = preparationFeedbackDelayMs,
        )
        return
    }
    val isHorizontal = draft?.protocolId == ProtocolId.HORIZONTAL
    val screenScope = rememberCoroutineScope()
    // Claim-once guard shared by encoder/jump/horizontal result navigation. The
    // synchronous check drops a repeated onCompute callback before recomposition
    // disables the button; the remember keys reset it for a new session and the
    // ON_RESUME observer below rearms it on Correct-return (same composition,
    // same session keys).
    var resultNavigationInFlight by remember(encoderDraft?.sessionKey, draft?.sessionKey) { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    // If navigation creates this destination after ON_RESUME, the observer below
    // misses that edge. Consume once on entry as well, but never while hidden.
    fun consumeFeedback() {
        val event = bilateralSession?.sessionKey?.let(AppSession::takeBilateralFeedback)
            ?: draft?.sessionKey?.let(AppSession::takeSeriesFeedback)
        event?.let(::showFeedback)
    }
    LaunchedEffect(lifecycleOwner, bilateralSession?.sessionKey, draft?.sessionKey) {
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) consumeFeedback()
    }
    DisposableEffect(lifecycleOwner, viewModel, bilateralSession?.sessionKey, draft?.sessionKey) {
        // Pause only on background: resume stays manual and export/tracking jobs
        // are untouched, so this never interferes with them or with navigation.
        // ON_RESUME rearms the claim-once guard above: Correct pops back to this
        // same composition with identical session keys, so without this Compute
        // would stay disabled forever. Resume only fires when this entry becomes
        // current again, and it cannot interleave the synchronous
        // claim-then-navigate tap handler, so it never re-arms before the push.
        val observer = selectorResultNavigationObserver(
            onBackground = viewModel::pausePlayback,
            onSelectorResumed = {
                if (resultNavigationInFlight) resultNavigationInFlight = false
                consumeFeedback()
            },
        )
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var confirmTargetReselection by remember { mutableStateOf(false) }
    var confirmCalibrationReset by remember { mutableStateOf(false) }
    val horizontalDraft = draft?.horizontalJump
    val horizontalPanelRequester = remember { BringIntoViewRequester() }
    var accessibleCursor by remember(encoderDraft?.sessionKey, draft?.sessionKey, horizontalDraft?.stage, index) { mutableStateOf<ImagePoint?>(null) }
    LaunchedEffect(horizontalDraft?.stage) {
        if (isHorizontal && horizontalDraft != null) horizontalPanelRequester.bringIntoView()
    }

    LaunchedEffect(encoderDraft?.timingDecision, encoderDraft?.calibration, plateDetectionState.phase, trackingState.phase) {
        accessibleCursor = null
    }
    val requiredEvents = draft?.markingEvents.orEmpty()
    val completedEvents = requiredEvents.count { EventKey(it) in draft?.events.orEmpty() }
    val frameCount = index?.frameCount ?: 0
    val hasVideoIndex = frameCount > 0
    val testingPickerVisible = roster.isNotEmpty() &&
        (draft?.testingSessionId != null || encoderDraft?.testingSessionId != null)
    val terminalErrorWithoutIndex = error != null && !hasVideoIndex && player == null
    val targetAthleteId = draft?.athleteId ?: encoderDraft?.athleteId
    val athleteName = remember(activeAthletes, targetAthleteId) {
        activeAthletes.firstOrNull { it.id == targetAthleteId }?.displayName
    }
    val isTemporalJump = draft != null && !isHorizontal && requiredEvents.isNotEmpty()
    var videoViewport by remember { mutableStateOf(IntSize.Zero) }
    var scaleMode by remember(index) { mutableStateOf(VideoScaleMode.FIT) }
    var cropAlignment by remember(index) { mutableStateOf(CropAlignment.Centered) }
    var cropZoom by remember(index) { mutableStateOf(MIN_CROP_ZOOM) }
    var isCropFraming by remember(index) { mutableStateOf(false) }
    // 1.3: solo el borrador TEMPORAL de Saltos adopta zoom local sobre la imagen completa. La
    // política es pura y se prueba en JumpFitZoomTest; Horizontal y Encoder (referencia, revisión
    // de placa, A-B) conservan su flujo FIT/CROP completo sin cambios.
    val jumpFitZoomEligible = isJumpFitZoomEligible(
        protocolId = draft?.protocolId,
        temporalMarkingEventCount = requiredEvents.size,
        encoderDraftPresent = encoderDraft != null,
    )
    // Estado visual por FUENTE, nunca por fotograma: avanzar/retroceder dentro del mismo vídeo
    // conserva el encuadre y cambiar de vídeo, protocolo o sesión de encoder vuelve a 1x centrado.
    var jumpFitZoomState by remember(videoUri, draft?.protocolId, encoderDraft?.sessionKey) {
        mutableStateOf(CropViewportState())
    }
    LaunchedEffect(trackingState.phase) {
        if (trackingState.phase == TrackingPhase.PROCESSING && jumpFitZoomState != CropViewportState()) {
            jumpFitZoomState = CropViewportState()
        }
    }
    val reviewActive = plateDetectionState.phase == PlateDetectionPhase.REVIEW
    // Review uses a synchronous effective viewport so the PlayerView and mapper
    // cannot expose one composition of the previous CROP transform. The user's
    // framing state remains intact and is used again after review.
    val effectiveScaleMode = if (reviewActive) VideoScaleMode.FIT else scaleMode
    val effectiveCropZoom = if (reviewActive) MIN_CROP_ZOOM else cropZoom
    val effectiveCropAlignment = if (reviewActive) CropAlignment.Centered else cropAlignment
    val effectiveIsCropFraming = isCropFraming && !reviewActive
    val plateProposalVisible = plateDetectionState.proposal != null &&
        plateDetectionState.phase !in setOf(PlateDetectionPhase.IDLE, PlateDetectionPhase.MANUAL, PlateDetectionPhase.DETECTED)
    val framingEnabled = !loading && !trackingState.isBusy &&
        !plateDetectionState.isBusy && !exportState.blocksViewer && !reviewActive
    val navigationEnabled = player != null && displayMode.hasRenderedFrame && !trackingState.isBusy &&
        !plateDetectionState.isBusy && !exportState.blocksViewer && !effectiveIsCropFraming && !reviewActive
    val markingEnabled = displayMode.canMark && !trackingState.isBusy &&
        !plateDetectionState.isBusy && !exportState.blocksViewer && !effectiveIsCropFraming
    var editingEvent by remember(index, draft?.sessionKey, requiredEvents) { mutableStateOf<EventType?>(null) }
    val editTarget = editingEvent
    androidx.activity.compose.BackHandler(enabled = editTarget != null) { editingEvent = null }
    val haptics = LocalHapticFeedback.current
    var lastEdit by remember(index, draft?.sessionKey, requiredEvents) { mutableStateOf<JumpMarkEdit?>(null) }
    val undoable = lastEdit?.takeIf { it.updated == draft }
    val canEdit = navigationEnabled && editTarget == null && !resultNavigationInFlight
    // Keep the edit state for the whole attempt. A local function reference can compare
    // equal across recompositions while still capturing the disabled state from loading.
    val beginEdit: (EventType) -> Unit = { type ->
        if (canEdit && type in requiredEvents && draft?.events?.get(EventKey(type)) != null) {
            viewModel.pausePlayback()
            viewModel.jumpTo(type)
            editingEvent = type
        }
    }
    fun markEvent(type: EventType, original: EventMark? = null) {
        if (resultNavigationInFlight || !viewModel.mark(type)) return
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        editingEvent = null
        lastEdit = if (original == null) null else AppSession.draft.value?.let { JumpMarkEdit(it, original) }
    }
    val markingAction = JumpMarkingActionPolicy.resolve(
        draft = draft,
        markingEnabled = markingEnabled,
        isPlaying = displayMode.isPlaying,
        isCropFraming = effectiveIsCropFraming,
    )
    // While result navigation is in flight the jump Compute button mirrors the
    // encoder guard and renders disabled; the synchronous claim in onCompute
    // already drops a second tap before this recomposes.
    val effectiveMarkingAction = withResultNavigationInFlight(markingAction, resultNavigationInFlight)
    val coordinateMapper = remember(
        index, videoViewport, effectiveScaleMode, effectiveCropAlignment, effectiveCropZoom,
        jumpFitZoomEligible, jumpFitZoomState,
    ) {
        val frameIndex = index
        if (frameIndex != null && frameIndex.width > 0 && frameIndex.height > 0 &&
            videoViewport.width > 0 && videoViewport.height > 0
        ) {
            VideoCoordinateMapper(
                video = VideoPresentationGeometry.fromEncoded(
                    frameIndex.width,
                    frameIndex.height,
                    frameIndex.rotationDegrees,
                ),
                viewport = ViewportSize(videoViewport.width.toDouble(), videoViewport.height.toDouble()),
                // Opt-in SOLO en la rama elegible: FIT con zoom relativo a la imagen completa. El
                // resto de ramas y consumidores conservan los valores por defecto de siempre.
                scaleMode = if (jumpFitZoomEligible) VideoScaleMode.FIT else effectiveScaleMode,
                cropAlignment = if (jumpFitZoomEligible) {
                    jumpFitZoomState.alignment
                } else {
                    effectiveCropAlignment
                },
                zoom = if (jumpFitZoomEligible) jumpFitZoomState.zoom else effectiveCropZoom,
                allowFitZoom = jumpFitZoomEligible,
            )
        } else {
            null
        }
    }
    // Guardas de seguridad de ESTA rama: botones y gesto exigen fuente real, fotograma ya
    // renderizado, índice y mapper válidos, además de los gates heredados (carga, tracking y
    // exportación). En FIT zoom el modo REVIEW también permite ampliar para afinar el disco.
    val jumpFitZoomControlsEnabled = jumpFitZoomEligible && !loading && !trackingState.isBusy &&
        !plateDetectionState.isBusy && !exportState.blocksViewer &&
        player != null && hasVideoIndex && videoUri != null &&
        coordinateMapper != null && (displayMode.canMark || (displayMode.isPlaying && displayMode.hasRenderedFrame))
    val jumpFitZoomGestureEnabled = jumpFitZoomControlsEnabled
    val basePlateMapper = remember(index, videoViewport) {
        val frameIndex = index
        if (frameIndex != null && frameIndex.width > 0 && frameIndex.height > 0 &&
            videoViewport.width > 0 && videoViewport.height > 0
        ) {
            VideoCoordinateMapper(
                video = VideoPresentationGeometry.fromEncoded(
                    frameIndex.width,
                    frameIndex.height,
                    frameIndex.rotationDegrees,
                ),
                viewport = ViewportSize(videoViewport.width.toDouble(), videoViewport.height.toDouble()),
            )
        } else null
    }
    val jumpFitZoomGeometry = remember(index) {
        index?.takeIf { it.width > 0 && it.height > 0 }?.let {
            VideoPresentationGeometry.fromEncoded(it.width, it.height, it.rotationDegrees)
        }
    }
    // Reconstruye el mapper con la geometría, el viewport y el estado ACUMULADO en el instante de
    // cada evento (no el de la composición previa), así varios deltas antes de recomponer se suman
    // sobre lo ya aplicado. El zoom es estado visual: no marca, no busca, no pausa ni escribe datos.
    fun applyJumpFitZoomGesture(centroid: ImagePoint, zoomChange: Double, panDx: Double, panDy: Double) {
        jumpFitZoomState = jumpFitZoomStateAfterGesture(
            geometry = jumpFitZoomGeometry,
            viewportWidth = videoViewport.width.toDouble(),
            viewportHeight = videoViewport.height.toDouble(),
            state = jumpFitZoomState,
            centroid = centroid,
            zoomChange = zoomChange,
            panDx = panDx,
            panDy = panDy,
        )
    }

    fun stepJumpFitZoom(delta: Double) {
        jumpFitZoomState = jumpFitZoomStateAfterStep(
            geometry = jumpFitZoomGeometry,
            viewportWidth = videoViewport.width.toDouble(),
            viewportHeight = videoViewport.height.toDouble(),
            state = jumpFitZoomState,
            delta = delta,
        )
    }
    val reviewMapperReady = isPlateReviewMapperReady(plateDetectionState.phase, basePlateMapper)
    val plateProposalVisibleInViewport = basePlateMapper?.let { mapper ->
        plateDetectionState.proposal?.let { proposal ->
            mapper.isPlateEllipseVisible(proposal.center, proposal.diameterPx, proposal.minorAxisPx, proposal.angleRadians)
        }
    } == true
    val reviewPolicy = EncoderReviewPolicy.resolve(
        EncoderReviewInput(
            phase = trackingState.phase,
            results = trackingState.results,
            canonicalResults = encoderDraft?.tracking.orEmpty(),
            exportBlocksViewer = exportState.blocksViewer,
        ),
    )
    val encoderPanelPolicy = encoderDraft?.let {
        resolveEncoderPanelPolicy(
            hasCalibration = it.calibration != null,
            platePhase = plateDetectionState.phase,
            trackingPhase = trackingState.phase,
            reviewVisible = reviewPolicy.visible,
        )
    }
    val targetSelectionEnabled = markingEnabled && navigationEnabled &&
        encoderPanelPolicy?.mode == EncoderPanelMode.MANUAL_TARGET_SELECTION && !reviewPolicy.visible
    var resumeAfterLossActive by remember(trackingState.phase, trackingState.results.size) {
        mutableStateOf(false)
    }
    val lostFrameIdx = trackingState.lostFrameIndex
    val encoderStepPresentation = encoderDraft?.let {
        encoderStepPresentationFor(
            hasCalibration = it.calibration != null,
            trackingPhase = trackingState.phase,
            hasUsablePoint = reviewPolicy.visible,
            fontScale = LocalDensity.current.fontScale,
        )
    }

    // Durante el drag Media3 conserva el último seek solicitado; al soltar se
    // exige el target exacto final. Los marcadores siguen deshabilitados hasta
    // confirmar ese mismo frame.
    var dragIndex by remember { mutableStateOf<Int?>(null) }
    val timelineMapper = remember(index) { index?.let { PtsTimelineMapper(it.frameTimesUs) } }
    val markerColor = MaterialTheme.colorScheme.primary
    val visibleMarks = remember(draft) { visibleTimelineMarks(draft) }
    val editColor = MaterialTheme.colorScheme.tertiary
    val timelineMarkers = remember(visibleMarks, editTarget, markerColor, editColor, localizedEventLabels) {
        visibleMarks.map { mark ->
            val type = mark.key.type
            TimelineMarker(mark.ptsUs, localizedEventLabels.getValue(type), if (type == editTarget) editColor else markerColor)
        }
    }
    val dockTimelineMarkers = remember(visibleMarks, editTarget, localizedEventLabels) {
        val dockMarked = Color(0xFF71ECCC)
        val dockEditing = Color(0xFFFFD277)
        visibleMarks.map { mark ->
            val type = mark.key.type
            TimelineMarker(mark.ptsUs, localizedEventLabels.getValue(type), if (type == editTarget) dockEditing else dockMarked)
        }
    }
    val presentationAspectRatio = remember(index) {
        index?.takeIf { it.width > 0 && it.height > 0 }?.let { frameIndex ->
            val geometry = VideoPresentationGeometry.fromEncoded(
                frameIndex.width,
                frameIndex.height,
                frameIndex.rotationDegrees,
            )
            (geometry.width / geometry.height).toFloat().coerceIn(0.75f, 16f / 9f)
        } ?: (16f / 9f)
    }

    fun timeLabel(i: Int): String =
        if (i in 0 until frameCount) index?.timeOf(i)?.let(Formatting::usToClockMs) ?: "--" else "--"

    val screenScrollState = rememberScrollState()
    val landscapeControlsScrollState = rememberScrollState()
    // Layout mode comes from actual BoxWithConstraints dimensions via
    // forDimensions (wired in the Scaffold content below); retention lives
    // in the ViewModel + rememberSaveable (configChanges avoids recreation).
    val jumpTitleResource = draft?.protocolId?.titleResource()
    val encoderTitleResource = encoderDraft?.setup?.exercise?.titleResource()
    val screenTitle = when {
        bilateralSession != null -> stringResource(R.string.protocol_bilateral_title)
        jumpTitleResource != null -> stringResource(jumpTitleResource)
        encoderTitleResource != null -> stringResource(encoderTitleResource)
        else -> stringResource(R.string.selector_review_video_title)
    }
    val screenSubtitle = when {
        // Bilateral progress already contains the side and attempt context; do
        // not prepend the athlete a second time in Testing.
        bilateralSession != null && testingPickerVisible -> bilateralProgressText
        testingPickerVisible && seriesPresentation.showProgress -> stringResource(
            R.string.selector_series_context,
            seriesAttempt,
            seriesTargetAttempts,
        )
        testingPickerVisible -> null
        bilateralSession != null && athleteName != null -> stringResource(
            R.string.bilateral_athlete_context, athleteName, bilateralProgressText.orEmpty(),
        )
        // Keep bilateral context useful even if the athlete is no longer in the
        // active roster.
        bilateralSession != null -> bilateralProgressText
        seriesPresentation.showProgress && athleteName != null -> stringResource(
            R.string.selector_series_subtitle,
            athleteName,
            seriesAttempt,
            seriesTargetAttempts,
        )
        seriesPresentation.showProgress -> stringResource(
            R.string.selector_series_context,
            seriesAttempt,
            seriesTargetAttempts,
        )
        else -> athleteName
    }
    val navigateBack = {
        if (exportState.blocksViewer) viewModel.cancelTrajectoryExport()
        viewModel.pausePlayback()
        onBack()
    }
    if (confirmTargetReselection) {
        AlertDialog(
            onDismissRequest = { confirmTargetReselection = false },
            title = { Text(stringResource(R.string.selector_change_target_title)) },
            text = { Text(stringResource(R.string.selector_change_target_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmTargetReselection = false
                    viewModel.reselectEncoderTarget()
                }) { Text(stringResource(R.string.common_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmTargetReselection = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
    if (confirmCalibrationReset) {
        AlertDialog(
            onDismissRequest = { confirmCalibrationReset = false },
            title = { Text(stringResource(R.string.selector_change_scale_title)) },
            text = { Text(stringResource(R.string.selector_change_scale_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmCalibrationReset = false
                    viewModel.recalibrateEncoder()
                }) { Text(stringResource(R.string.common_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmCalibrationReset = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    // F034 single production slots: one video implementation + one header +
    // one controls implementation shared by portrait and landscape. They are
    // plain recomposed lambdas (not movableContentOf) so they always capture
    // fresh player/mapper/marks/calibration state; retention itself lives in
    // the ViewModel + rememberSaveable with configChanges (no recreation).
    // Landscape video is fit-within via plain aspectRatio in the bounded pane;
    // FIT/CROP mapping from the existing videoViewport stays untouched.
    val immersiveJumpHeader = isTemporalJump || isEncoder
    val analysisHeaderPane: @Composable () -> Unit = {
            if (testingPickerVisible) {
                QuickAthletePicker(
                    athletes = activeAthletes,
                    currentAthleteId = draft?.athleteId ?: encoderDraft?.athleteId,
                    allowedAthleteIds = roster,
                    enabled = true,
                    singleLine = true,
                    onAthleteSelected = { athleteId ->
                        screenScope.launch {
                            val testingId = draft?.testingSessionId ?: encoderDraft?.testingSessionId
                            if (testingId != null && app.testingRepository.setCurrentAthlete(testingId, athleteId)) {
                                AppSession.reassignActiveAthlete(
                                    athleteId,
                                    activeAthletes.anthropometricsSnapshotFor(athleteId),
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (immersiveJumpHeader) Spacing.xs else 0.dp, bottom = Spacing.xs),
                )
            }
            bilateralSession?.let { session ->
                val currentSide = session.currentSide
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (immersiveJumpHeader && !testingPickerVisible) Spacing.xs else 0.dp),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    MeasurementSide.entries.forEach { side ->
                        val count = session.completedCount(side)
                        val sideName = stringResource(if (side == MeasurementSide.LEFT) R.string.protocol_side_left else R.string.protocol_side_right)
                        val label = when {
                            count == session.targetAttempts && session.targetAttempts == 1 -> stringResource(R.string.bilateral_side_complete_single, sideName)
                            count == session.targetAttempts -> stringResource(R.string.bilateral_side_complete_count, sideName, count, session.targetAttempts)
                            session.targetAttempts == 1 -> sideName
                            else -> stringResource(R.string.bilateral_side_count, sideName, count, session.targetAttempts)
                        }
                        val description = if (currentSide == side) stringResource(R.string.bilateral_side_active_accessibility, label) else label
                        FilterChip(
                            selected = currentSide == side,
                            onClick = { AppSession.selectBilateralSide(side) },
                            enabled = count < session.targetAttempts,
                            label = { Text(label, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
                            modifier = Modifier.weight(1f).heightIn(min = Spacing.xxxl).semantics {
                                contentDescription = description
                            },
                        )
                    }
                }
                Spacer(Modifier.height(Spacing.xs))
            }
            if (draft != null && encoderDraft == null) {
                if (immersiveJumpHeader && !testingPickerVisible && bilateralSession == null &&
                    (shownRecords.isNotEmpty() || feedbackText != null)
                ) {
                    Spacer(Modifier.height(Spacing.xs))
                }
                shownRecords.forEach { record ->
                    PersonalRecordFeedbackBanner(record)
                    Spacer(Modifier.height(Spacing.xs))
                }
                ProtocolFeedbackBanner(
                    text = feedbackText?.first,
                    accessibilityText = feedbackText?.second,
                    level = if (feedback is BilateralFeedback && feedback.kind == BilateralFeedbackKind.SIDE_COMPLETE)
                        ProtocolFeedbackLevel.MILESTONE else ProtocolFeedbackLevel.ATTEMPT,
                )
                if (feedbackText != null) Spacer(Modifier.height(Spacing.xs))
            }
            if (draft != null && encoderDraft == null && isHorizontal) {
                Spacer(Modifier.height(Spacing.sm))
            }
    }
    val videoFps = index?.detectedFps?.takeIf { it > 0 }?.toDouble()
    val analysisVideoPane: @Composable (Modifier, Boolean) -> Unit = { paneModifier, showFloatingTransport ->
        Box(
            modifier = paneModifier
                .background(Color.Black)
                .clipToBounds()
                .onSizeChanged { videoViewport = it }
                .testTag(AnalysisLayout.VIDEO_PANE_TAG),
            contentAlignment = Alignment.Center,
        ) {
            // Superficie compartida: misma creación/re-bind del PlayerView que
            // antes vivía aquí, ahora reutilizable por otros visores.
            // 1.3: en el borrador temporal de Saltos el vídeo se compone DENTRO de la arena de
            // encuadre, de modo que solo una pinza de 2+ dedos sobre la imagen cambia el zoom. La
            // superficie sigue siendo la misma Media3/SurfaceView y el mismo mapper (no una imagen),
            // y el resto de ramas (Horizontal, Encoder, revisión) no cambia ni un nodo.
            if (jumpFitZoomEligible) {
                JumpFitZoomGestureArena(
                    mapperProvider = { coordinateMapper },
                    interactionKey = videoUri,
                    enabled = jumpFitZoomGestureEnabled,
                    onGesture = { centroid, zoomChange, panDx, panDy ->
                        applyJumpFitZoomGesture(centroid, zoomChange, panDx, panDy)
                    },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    AnalysisVideoSurface(
                        player = player,
                        coordinateMapper = coordinateMapper,
                        // En esta rama el zoom es siempre relativo a la imagen completa: FIT
                        // explícito, sin heredar un CROP residual del estado heredado.
                        scaleMode = VideoScaleMode.FIT,
                        onRefreshFrame = viewModel::refreshCurrentFrame,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (isEncoder) {
                        coordinateMapper?.let { mapper ->
                            accessibleCursor?.let { cursor ->
                                AccessibleVideoPointOverlay(mapper, cursor)
                            }
                            val assistedPlateTap = plateDetectionState.acceptsAssistedTap
                            val manualTargetTap = targetSelectionEnabled
                            if (plateProposalVisible) {
                                plateDetectionState.proposal?.let { proposal ->
                                    PlateCalibrationOverlay(
                                        mapper = mapper,
                                        proposal = proposal,
                                        onGeometryChanged = viewModel::updatePlateProposal,
                                        interactive = reviewActive && !plateDetectionState.confirming,
                                        modifier = Modifier.fillMaxSize().zIndex(2f),
                                        onEllipseChanged = viewModel::updatePlateEllipse,
                                        onEllipseRotatedChanged = viewModel::updatePlateEllipse,
                                    )
                                }
                            }
                            SelectorTrackingOverlayHost(
                                renderedIndexFlow = renderedIndexFlow,
                                initialRenderedIndex = remember(viewModel) { viewModel.currentRenderedIndex() },
                                results = trackingState.results,
                                mapper = mapper,
                                trackingPhase = trackingState.phase,
                                plateDetection = plateDetectionState.detection.takeUnless { reviewActive },
                                canResumeAfterLoss = trackingState.canResumeAfterLoss,
                                resumeAfterLossActive = resumeAfterLossActive,
                                lostFrameIndex = lostFrameIdx,
                                markingEnabled = markingEnabled,
                                navigationEnabled = navigationEnabled,
                                reviewActive = reviewActive,
                                reviewVisible = reviewPolicy.visible,
                                assistedPlateTap = assistedPlateTap,
                                manualTargetTap = manualTargetTap,
                                onConsumeResumeAfterLoss = { resumeAfterLossActive = false },
                                onResumeTrackingAfterLoss = viewModel::resumeTrackingAfterLoss,
                                onDetectPlateNear = viewModel::detectPlateNear,
                                onSelectTrackingTarget = viewModel::selectTrackingTarget,
                                modifier = Modifier.fillMaxSize(),
                                trackedPerspective = if (trackingState.targetsPlate) encoderDraft?.calibration?.perspective else null,
                            )
                            val manualPlateCalibration = encoderDraft?.timingDecision != null &&
                                encoderDraft?.calibration == null &&
                                (plateDetectionState.phase == PlateDetectionPhase.MANUAL ||
                                    (plateDetectionState.phase == PlateDetectionPhase.DETECTED &&
                                        (plateDetectionState.detection?.autoCalibrationAccepted != true ||
                                            plateDetectionState.manualCalibrationRequested)))
                            if (manualPlateCalibration) {
                                MetricCalibrationOverlay(
                                    mapper = mapper,
                                    pointA = encoderDraft?.calibrationPointA,
                                    pointB = encoderDraft?.calibrationPointB,
                                    enabled = markingEnabled,
                                    onPoint = viewModel::markCalibrationPoint,
                                    onMovePoint = viewModel::moveCalibrationPoint,
                                    precisionReticles = true,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                    if (isHorizontal && horizontalDraft != null) {
                        coordinateMapper?.let { mapper ->
                            accessibleCursor?.let { cursor ->
                                AccessibleVideoPointOverlay(mapper, cursor)
                            }
                            if (horizontalDraft.calibration == null) {
                                MetricCalibrationOverlay(
                                    mapper = mapper,
                                    pointA = horizontalDraft.calibrationPointA,
                                    pointB = horizontalDraft.calibrationPointB,
                                    enabled = markingEnabled,
                                    onPoint = viewModel::markHorizontalCalibrationPoint,
                                    onMovePoint = viewModel::moveHorizontalCalibrationPoint,
                                    precisionReticles = true,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                HorizontalJumpOverlay(
                                    mapper = mapper,
                                    draft = horizontalDraft,
                                    enabled = markingEnabled,
                                    onPoint = viewModel::markHorizontalPoint,
                                    onMoveStart = viewModel::moveHorizontalStartPoint,
                                    onMoveLanding = viewModel::moveHorizontalLandingHeel,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            } else {
                AnalysisVideoSurface(
                    player = player,
                    coordinateMapper = coordinateMapper,
                    scaleMode = effectiveScaleMode,
                    onRefreshFrame = viewModel::refreshCurrentFrame,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            coordinateMapper?.let { mapper ->
                // Non-fitZoom fallback only; active fit-zoom branches render overlays inside JumpFitZoomGestureArena.
                if (isEncoder && !jumpFitZoomEligible) {
                    accessibleCursor?.let { cursor ->
                        AccessibleVideoPointOverlay(mapper, cursor)
                    }
                    val assistedPlateTap = plateDetectionState.acceptsAssistedTap
                    val manualTargetTap = targetSelectionEnabled
                    if (plateProposalVisible) {
                        plateDetectionState.proposal?.let { proposal ->
                            PlateCalibrationOverlay(
                                mapper = mapper,
                                proposal = proposal,
                                onGeometryChanged = viewModel::updatePlateProposal,
                                interactive = reviewActive && !plateDetectionState.confirming,
                                modifier = Modifier.fillMaxSize().zIndex(2f),
                                onEllipseChanged = viewModel::updatePlateEllipse,
                                onEllipseRotatedChanged = viewModel::updatePlateEllipse,
                            )
                        }
                    }
                    SelectorTrackingOverlayHost(
                        renderedIndexFlow = renderedIndexFlow,
                        initialRenderedIndex = remember(viewModel) { viewModel.currentRenderedIndex() },
                        results = trackingState.results,
                        mapper = mapper,
                        trackingPhase = trackingState.phase,
                        plateDetection = plateDetectionState.detection.takeUnless { reviewActive },
                        canResumeAfterLoss = trackingState.canResumeAfterLoss,
                        resumeAfterLossActive = resumeAfterLossActive,
                        lostFrameIndex = lostFrameIdx,
                        markingEnabled = markingEnabled,
                        navigationEnabled = navigationEnabled,
                        reviewActive = reviewActive,
                        reviewVisible = reviewPolicy.visible,
                        assistedPlateTap = assistedPlateTap,
                        manualTargetTap = manualTargetTap,
                        onConsumeResumeAfterLoss = { resumeAfterLossActive = false },
                        onResumeTrackingAfterLoss = viewModel::resumeTrackingAfterLoss,
                        onDetectPlateNear = viewModel::detectPlateNear,
                        onSelectTrackingTarget = viewModel::selectTrackingTarget,
                        modifier = Modifier.fillMaxSize(),
                        trackedPerspective = if (trackingState.targetsPlate) encoderDraft?.calibration?.perspective else null,
                    )
                }
                val manualPlateCalibration = isEncoder && !jumpFitZoomEligible &&
                    encoderDraft?.timingDecision != null &&
                    encoderDraft?.calibration == null &&
                    (plateDetectionState.phase == PlateDetectionPhase.MANUAL ||
                        (plateDetectionState.phase == PlateDetectionPhase.DETECTED &&
                            (plateDetectionState.detection?.autoCalibrationAccepted != true ||
                                plateDetectionState.manualCalibrationRequested)))
                if (manualPlateCalibration) {
                    MetricCalibrationOverlay(
                        mapper = mapper,
                        pointA = encoderDraft?.calibrationPointA,
                        pointB = encoderDraft?.calibrationPointB,
                        enabled = markingEnabled,
                        onPoint = viewModel::markCalibrationPoint,
                        onMovePoint = viewModel::moveCalibrationPoint,
                        precisionReticles = true,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (isHorizontal && !jumpFitZoomEligible && horizontalDraft != null) {
                    accessibleCursor?.let { cursor ->
                        AccessibleVideoPointOverlay(mapper, cursor)
                    }
                    if (horizontalDraft.calibration == null) {
                        MetricCalibrationOverlay(
                            mapper = mapper,
                            pointA = horizontalDraft.calibrationPointA,
                            pointB = horizontalDraft.calibrationPointB,
                            enabled = markingEnabled,
                            onPoint = viewModel::markHorizontalCalibrationPoint,
                            onMovePoint = viewModel::moveHorizontalCalibrationPoint,
                            precisionReticles = true,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        HorizontalJumpOverlay(
                            mapper = mapper,
                            draft = horizontalDraft,
                            enabled = markingEnabled,
                            onPoint = viewModel::markHorizontalPoint,
                            onMoveStart = viewModel::moveHorizontalStartPoint,
                            onMoveLanding = viewModel::moveHorizontalLandingHeel,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                if (isCropFraming && framingEnabled) {
                    CropFramingOverlay(
                        onGesture = { centroid, zoomChange, panDelta ->
                            val next = mapper.stateAfterGesture(
                                centroid = ImagePoint(centroid.x.toDouble(), centroid.y.toDouble()),
                                zoomChange = zoomChange.toDouble(),
                                panDeltaX = panDelta.x.toDouble(),
                                panDeltaY = panDelta.y.toDouble(),
                            )
                            cropZoom = next.zoom
                            cropAlignment = next.alignment
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(1f),
                    )
                }
            }
            if (loading && !preparingFirstRecording) {
                CircularProgressIndicator(color = Color.White)
            } else if (terminalErrorWithoutIndex) {
                Text(
                    error.orEmpty(),
                    modifier = Modifier
                        .padding(Spacing.lg)
                        .background(Color.Black.copy(alpha = 0.72f), ShapeTokens.medium)
                        .padding(Spacing.md),
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
            }
            VideoPreparationOverlay(active = preparingFirstRecording, delayMillis = preparationFeedbackDelayMs)
            // Keep the in-video seek indicator unobstructed while its frame is pending.
            if (jumpFitZoomEligible && hasVideoIndex && videoUri != null &&
                !terminalErrorWithoutIndex && !(displayMode.isSeeking && !displayMode.isPlaying && displayMode.hasRenderedFrame)
            ) {
                val videoWidthDp = with(LocalDensity.current) { videoViewport.width.toDp() }
                val useVerticalZoom = videoWidthDp > 0.dp && videoWidthDp < 320.dp
                AngleSourceZoomControls(
                    zoom = jumpFitZoomState.zoom,
                    enabled = jumpFitZoomControlsEnabled,
                    resetEnabled = jumpFitZoomState.zoom != MIN_CROP_ZOOM ||
                        jumpFitZoomState.alignment != CropAlignment.Centered,
                    onZoomOut = { stepJumpFitZoom(-JUMP_FIT_ZOOM_STEP) },
                    onZoomIn = { stepJumpFitZoom(JUMP_FIT_ZOOM_STEP) },
                    onReset = { jumpFitZoomState = CropViewportState() },
                    vertical = useVerticalZoom,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(Spacing.sm)
                        .zIndex(2f)
                        .testTag(JUMP_FIT_ZOOM_OVERLAY_TAG),
                )
            }
            if (!terminalErrorWithoutIndex && !jumpFitZoomEligible) Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .zIndex(2f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    isCropFraming && framingEnabled -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        VideoOverlayButton(
                            text = "−",
                            contentDescription = stringResource(R.string.selector_zoom_out_description),
                            enabled = cropZoom > MIN_CROP_ZOOM,
                            onClick = {
                                coordinateMapper?.let { mapper ->
                                    val next = mapper.stateAfterGesture(
                                        centroid = ImagePoint(mapper.viewport.width / 2.0, mapper.viewport.height / 2.0),
                                        zoomChange = 0.8,
                                    )
                                    cropZoom = next.zoom
                                    cropAlignment = next.alignment
                                }
                            },
                            compactSymbol = true,
                        )
                        VideoOverlayButton(
                            text = "+",
                            contentDescription = stringResource(R.string.selector_zoom_in_description),
                            enabled = cropZoom < MAX_CROP_ZOOM,
                            onClick = {
                                coordinateMapper?.let { mapper ->
                                    val next = mapper.stateAfterGesture(
                                        centroid = ImagePoint(mapper.viewport.width / 2.0, mapper.viewport.height / 2.0),
                                        zoomChange = 1.25,
                                    )
                                    cropZoom = next.zoom
                                    cropAlignment = next.alignment
                                }
                            },
                            compactSymbol = true,
                        )
                        VideoOverlayButton(
                            text = "↺",
                            contentDescription = stringResource(R.string.selector_reset_zoom_description),
                            enabled = cropZoom != MIN_CROP_ZOOM || cropAlignment != CropAlignment.Centered,
                            onClick = {
                                cropZoom = MIN_CROP_ZOOM
                                cropAlignment = CropAlignment.Centered
                            },
                            compactSymbol = true,
                        )
                        VideoOverlayButton(
                            text = "⌾",
                            contentDescription = stringResource(R.string.selector_center_crop_description),
                            enabled = cropAlignment != CropAlignment.Centered,
                            onClick = { cropAlignment = CropAlignment.Centered },
                            compactSymbol = true,
                        )
                        VideoOverlayButton(
                            text = "✓",
                            contentDescription = stringResource(R.string.selector_done_crop_description),
                            onClick = { isCropFraming = false },
                            compactSymbol = true,
                        )
                    }

                    effectiveScaleMode == VideoScaleMode.CROP -> {
                        VideoOverlayButton(
                            text = stringResource(R.string.selector_frame_crop),
                            contentDescription = stringResource(R.string.selector_adjust_crop_description),
                            enabled = coordinateMapper != null && framingEnabled,
                            onClick = {
                                viewModel.pausePlayback()
                                isCropFraming = true
                            },
                        )
                        VideoOverlayButton(
                            text = "CROP",
                            contentDescription = stringResource(R.string.selector_crop_to_fit_description),
                            enabled = framingEnabled,
                            onClick = {
                                scaleMode = VideoScaleMode.FIT
                                cropZoom = MIN_CROP_ZOOM
                                cropAlignment = CropAlignment.Centered
                                isCropFraming = false
                            },
                        )
                    }

                    else -> VideoOverlayButton(
                        text = "FIT",
                        contentDescription = stringResource(R.string.selector_fit_to_crop_description),
                        enabled = framingEnabled,
                        onClick = {
                            scaleMode = VideoScaleMode.CROP
                            cropZoom = MIN_CROP_ZOOM
                            cropAlignment = CropAlignment.Centered
                        },
                    )
                }
            }
            if (displayMode.isSeeking && displayMode.hasRenderedFrame) {
                SelectorSeekingBadgeHost(
                    currentIndexFlow = AppSession.currentFrameIndex,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(8.dp),
                )
            }
            if (hasVideoIndex && !isCropFraming && !(showFloatingTransport && isTemporalJump && requiredEvents.isNotEmpty())) {
                SelectorFrameReadoutChipHost(
                    renderedIndexFlow = renderedIndexFlow,
                    initialRenderedIndex = remember(viewModel) { viewModel.currentRenderedIndex() },
                    currentIndexFlow = AppSession.currentFrameIndex,
                    dragIndex = dragIndex,
                    isPlaying = displayMode.isPlaying,
                    isSeeking = displayMode.isSeeking,
                    frameCount = frameCount,
                    showFloatingTransport = showFloatingTransport,
                    timeLabel = ::timeLabel,
                    modifier = Modifier
                        .align(if (showFloatingTransport) Alignment.TopStart else Alignment.BottomStart)
                        .padding(8.dp)
                        .zIndex(2f),
                )
            }
            val showTopStartSpeedDial = showFloatingTransport && hasVideoIndex &&
                !isCropFraming && !terminalErrorWithoutIndex && !isEncoder
            val showImmersiveProgressPill = immersiveJumpHeader &&
                !(displayMode.isSeeking && displayMode.hasRenderedFrame) &&
                seriesPresentation.showProgress
            if (immersiveJumpHeader || showTopStartSpeedDial) {
                Column(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(Spacing.sm)
                        .zIndex(3f),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (immersiveJumpHeader) {
                            ImmersiveBackButton(
                                onClick = { if (editingEvent != null) editingEvent = null else navigateBack() },
                            )
                        }
                        if (isEncoder && encoderStepPresentation != null) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF141916).copy(alpha = 0.78f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.20f)),
                            ) {
                                Text(
                                    text = "${encoderStepPresentation.step.number}/$ENCODER_STEP_COUNT",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                        }
                        if (showTopStartSpeedDial) {
                            FloatingPlaybackSpeedDial(
                                speed = playbackSpeed,
                                enabled = navigationEnabled,
                                onSelectSpeed = viewModel::setPlaybackSpeed,
                            )
                        }
                    }
                    if (showImmersiveProgressPill) {
                        val contextLabel = seriesPresentation.progressTextOverride
                            ?: seriesPresentation.progressResource?.let { res ->
                                stringResource(res, *seriesPresentation.progressArgs.toTypedArray())
                            }
                        if (contextLabel != null) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF141916).copy(alpha = 0.78f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.20f)),
                            ) {
                                Text(
                                    text = contextLabel,
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                }
            }
            if (showFloatingTransport && hasVideoIndex && !isCropFraming && !terminalErrorWithoutIndex) {
                FloatingVideoTransportOverlay(
                    isPlaying = displayMode.isPlaying,
                    enabled = navigationEnabled,
                    onPreviousFrame = { viewModel.stepFrames(-1) },
                    onTogglePlayback = viewModel::togglePlayback,
                    onNextFrame = { viewModel.stepFrames(1) },
                    fps = videoFps,
                    onStepFrames = viewModel::stepFrames,
                    jumpPrecision = !isEncoder,
                    containerTag = "jump-floating-transport",
                    playTag = "jump-floating-play",
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = Spacing.sm)
                        .zIndex(2f),
                )
            }

        }
    }
    val analysisControlsPane: @Composable (Boolean, Boolean) -> Unit = { showFloatingTransport, timelineInVideoDock ->
        // Source metadata lives in the TopAppBar `ℹ` action for jumps; keep the legacy row only
        // for non-jump fallback flows that do not render the TopAppBar info icon.
        if (hasVideoIndex && videoUri != null && !immersiveJumpHeader && !isHorizontal) {
            Spacer(Modifier.height(Spacing.xs))
            VideoSourceInfoRow(
                videoUri = videoUri?.toString(),
                index = index,
            )
        }
        if (isCropFraming && framingEnabled) {
            Text(
                text = stringResource(R.string.selector_drag_or_pinch_to_frame),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
            )
        }

        error?.takeUnless { terminalErrorWithoutIndex }?.let {
            Spacer(Modifier.height(Spacing.xs))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = ShapeTokens.medium,
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Text(
                    it,
                    Modifier.padding(12.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
        // Timing quality warnings appear on affected repetitions after analysis,
        // rather than inferring repetition quality from the video index alone.
        if (!showFloatingTransport) {
            Spacer(Modifier.height(Spacing.sm))
        }

        if (!terminalErrorWithoutIndex) {
            // ── Timeline temporal por PTS ───────────────────────────────────────
            if (!timelineInVideoDock && frameCount > 1 && timelineMapper != null) {
                SelectorTimelineHost(
                    mapper = timelineMapper,
                    renderedIndexFlow = renderedIndexFlow,
                    initialRenderedIndex = remember(viewModel) { viewModel.currentRenderedIndex() },
                    currentIndexFlow = AppSession.currentFrameIndex,
                    dragIndex = dragIndex,
                    timeLabel = ::timeLabel,
                    enabled = navigationEnabled,
                    markers = timelineMarkers,
                    onMarkerTap = if (isTemporalJump && canEdit) {
                        { position -> beginEdit(visibleMarks[position].key.type) }
                    } else null,
                    onPreviewFrame = { dragIndex = it },
                    onScrubStart = viewModel::beginScrubbing,
                    onScrubToFrame = viewModel::scrubToFrame,
                    onScrubEnd = viewModel::endScrubbing,
                    showDragTooltip = showFloatingTransport && isTemporalJump,
                    darkSurface = false,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (hasVideoIndex && !showFloatingTransport) {
                Spacer(Modifier.height(Spacing.xs))

                VideoTransportControls(
                    isPlaying = displayMode.isPlaying,
                    enabled = navigationEnabled,
                    onPreviousFrame = { viewModel.stepFrames(-1) },
                    onTogglePlayback = viewModel::togglePlayback,
                    onNextFrame = { viewModel.stepFrames(1) },
                    fps = videoFps,
                    onStepFrames = viewModel::stepFrames,
                    jumpPrecision = !isEncoder,
                    playbackSpeed = if (!isEncoder) playbackSpeed else null,
                    onCyclePlaybackSpeed = if (!isEncoder) viewModel::cyclePlaybackSpeed else null,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(Spacing.sm))
            } else if (hasVideoIndex && !timelineInVideoDock) {
                Spacer(Modifier.height(Spacing.xs))
            }

            // ── Flujo de eventos definido por el protocolo ─────────────────────
            if (requiredEvents.isNotEmpty()) {
                EventSection(
                    markingEvents = requiredEvents,
                    events = draft?.events.orEmpty(),
                    completedEvents = completedEvents,
                    labels = localizedEventLabels,
                    editing = editTarget,
                    canEdit = canEdit,
                    onEdit = beginEdit,
                    lastEdited = undoable?.original?.key?.type,
                    showHeader = !(showFloatingTransport && isTemporalJump),
                    frameReadout = null,
                    onUndo = {
                        if (undoable != null && editingEvent == null && !resultNavigationInFlight &&
                            AppSession.undoMark(undoable.updated, undoable.original)
                        ) {
                            lastEdit = null
                            viewModel.pausePlayback()
                            viewModel.jumpTo(undoable.original.key.type)
                        }
                    },
                )
            }

            if (!showFloatingTransport) {
                Spacer(Modifier.height(Spacing.lg))
            }

            when {
            isEncoder && encoderDraft != null -> SelectorEncoderControlsHost(
                draft = requireNotNull(encoderDraft),
                index = index,
                renderedIndexFlow = renderedIndexFlow,
                initialRenderedIndex = remember(viewModel) { viewModel.currentRenderedIndex() },
                state = trackingState,
                plateState = plateDetectionState,
                onStart = viewModel::startTracking,
                onSetEndFrame = viewModel::setTrackingEndFrame,
                onClearEndFrame = viewModel::clearTrackingEndFrame,
                resumeAfterLossActive = resumeAfterLossActive,
                onToggleResumeAfterLoss = { resumeAfterLossActive = !resumeAfterLossActive },
                onConfirmProposal = viewModel::confirmPlateProposal,
                onAdjustDiameter = viewModel::adjustPlateDiameter,
                onResetTracking = viewModel::resetTracking,
                onPlateDiameterChange = viewModel::setSessionPlateDiameterCm,
                onConfirmManualCalibration = viewModel::confirmManualEncoderCalibration,
                onUseManualSelection = viewModel::useManualEncoderSelection,
                onManualCalibration = viewModel::requestManualPlateCalibration,
                onResetAutomation = viewModel::resetPlateDetectionAutomation,
                onRequestTargetReselection = { confirmTargetReselection = true },
                onRequestRecalibration = { confirmCalibrationReset = true },
                accessibleCursor = accessibleCursor,
                onAccessibleCursorChanged = { accessibleCursor = it },
                markingEnabled = markingEnabled,
                targetSelectionEnabled = targetSelectionEnabled,
                panelPolicy = requireNotNull(encoderPanelPolicy),
                plateProposalVisibleInViewport = plateProposalVisibleInViewport,
                reviewMapperReady = reviewMapperReady,
                navigationEnabled = navigationEnabled,
                onAccessibleTarget = viewModel::selectTrackingTarget,
                onAccessiblePlate = viewModel::detectPlateNear,
                onUpdateProposal = viewModel::updatePlateProposal,
                onAccessibleCalibrationPoint = viewModel::markCalibrationPoint,
                exportState = exportState,
                onExport = viewModel::exportTrajectoryVideo,
                onCancelExport = viewModel::cancelTrajectoryExport,
                onSaveExport = {
                    val suggestedName = exportState.file?.name ?: resources.getString(R.string.selector_export_filename)
                    saveExportLauncher.launch(suggestedName)
                },
                onShareExport = {
                    viewModel.createTrajectoryShareIntent()?.let { shareIntent ->
                        androidContext.startActivity(
                            Intent.createChooser(shareIntent, shareTrajectoryTitle),
                        )
                    }
                },
            )
            isHorizontal && horizontalDraft != null -> {
                HorizontalJumpControls(
                    draft = horizontalDraft,
                    seriesPresentation = seriesPresentation,
                    markingEnabled = markingEnabled,
                    onConfirmCalibration = AppSession::confirmHorizontalCalibration,
                    onRecalibrate = AppSession::clearHorizontalCalibration,
                    onClearStart = AppSession::clearHorizontalStartPoint,
                    onClearLanding = AppSession::clearHorizontalLandingHeel,
                    onJumpToStart = viewModel::jumpToHorizontalStart,
                    onJumpToLanding = viewModel::jumpToLanding,
                    onCompute = {
                        if (!resultNavigationInFlight) {
                            resultNavigationInFlight = true
                            viewModel.pausePlayback()
                            onCompute()
                        }
                    },
                    showInlineComputeButton = false,
                    modifier = Modifier.bringIntoViewRequester(horizontalPanelRequester),
                )
                AccessibleVideoPointControls(
                    index = index,
                    initial = when (horizontalDraft.stage) {
                        HorizontalJumpStage.CALIBRATION -> horizontalDraft.calibrationPointB ?: horizontalDraft.calibrationPointA
                        HorizontalJumpStage.START_POINT -> horizontalDraft.startPoint?.point
                        HorizontalJumpStage.LANDING_HEEL, HorizontalJumpStage.COMPLETE -> horizontalDraft.landingHeel?.point
                    },
                    cursor = accessibleCursor,
                    enabled = markingEnabled && navigationEnabled,
                    onCursorChanged = { accessibleCursor = it },
                    onConfirm = { point ->
                        when (horizontalDraft.stage) {
                            HorizontalJumpStage.CALIBRATION -> viewModel.markHorizontalCalibrationPoint(point)
                            HorizontalJumpStage.START_POINT,
                            HorizontalJumpStage.LANDING_HEEL -> viewModel.markHorizontalPoint(point)
                            HorizontalJumpStage.COMPLETE -> false
                        }
                    },
                )
            }
            else -> {
                // Plain jump protocols mark events only (no visual tracking UI).
            }
            }

            if (!(showFloatingTransport && isTemporalJump)) {
                Spacer(Modifier.height(Spacing.md))
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (!immersiveJumpHeader) {
                OpenJumpTopAppBar(
                    title = screenTitle,
                    subtitle = screenSubtitle,
                    onNavigationClick = { if (editingEvent != null) editingEvent = null else navigateBack() },
                    navigationContentDescription = stringResource(R.string.common_back),
                    actions = {
                        when {
                            encoderStepPresentation != null -> {
                                val step = encoderStepPresentation.step
                                val label = stringResource(
                                    when (step) {
                                        EncoderProgressStep.CALIBRATE -> R.string.selector_encoder_progress_calibrate
                                        EncoderProgressStep.TRACK -> R.string.selector_encoder_progress_track
                                        EncoderProgressStep.REVIEW -> R.string.selector_encoder_progress_review
                                    },
                                )
                                val progressText = if (encoderStepPresentation.compact) {
                                    stringResource(
                                        R.string.selector_encoder_progress_compact,
                                        step.number,
                                        ENCODER_STEP_COUNT,
                                    )
                                } else {
                                    stringResource(
                                        R.string.selector_encoder_progress,
                                        step.number,
                                        ENCODER_STEP_COUNT,
                                        label,
                                    )
                                }
                                val progressDescription = stringResource(
                                    R.string.selector_encoder_progress_accessibility,
                                    step.number,
                                    ENCODER_STEP_COUNT,
                                    label,
                                )
                                Text(
                                    progressText,
                                    modifier = Modifier
                                        .padding(end = Spacing.sm)
                                        .semantics {
                                            contentDescription = progressDescription
                                            liveRegion = LiveRegionMode.Polite
                                        },
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }

                            isHorizontal -> {
                                if (hasVideoIndex && videoUri != null) {
                                    VideoSourceInfoAction(
                                        videoUri = videoUri?.toString(),
                                        index = index,
                                    )
                                }
                            }
                        }
                    },
                )
            }
        },
        bottomBar = {
            if (isEncoder && reviewPolicy.visible) {
                Button(
                    onClick = {
                        if (!resultNavigationInFlight && viewModel.commitEncoderTracking()) {
                            resultNavigationInFlight = true
                            viewModel.suspendViewerForResult()
                            onCompute()
                        }
                    },
                    enabled = reviewPolicy.canAnalyze && !resultNavigationInFlight,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Spacing.md, vertical = Spacing.xs).heightIn(min = 54.dp),
                ) { Text(stringResource(R.string.selector_analyze_trajectory)) }
            } else if (isHorizontal && horizontalDraft != null && horizontalDraft.stage == HorizontalJumpStage.COMPLETE && !terminalErrorWithoutIndex) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    tonalElevation = 3.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = Spacing.md, vertical = Spacing.xs),
                    ) {
                        Button(
                            onClick = {
                                if (!resultNavigationInFlight) {
                                    resultNavigationInFlight = true
                                    viewModel.pausePlayback()
                                    onCompute()
                                }
                            },
                            enabled = horizontalDraft.validationIssue() == null && !resultNavigationInFlight,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        ) {
                            Text(
                                stringResource(
                                    seriesPresentation.computeResource,
                                    *seriesPresentation.computeArgs.toTypedArray(),
                                ),
                            )
                        }
                    }
                }
            } else if (!terminalErrorWithoutIndex && editTarget != null) {
                val original = draft?.events?.get(EventKey(editTarget))
                if (original != null) {
                    SelectorEventEditBarHost(
                        label = localizedEventLabels.getValue(editTarget),
                        original = original,
                        index = index,
                        renderedIndexFlow = renderedIndexFlow,
                        initialRenderedIndex = remember(viewModel) { viewModel.currentRenderedIndex() },
                        currentIndexFlow = AppSession.currentFrameIndex,
                        dragIndex = dragIndex,
                        markingEnabled = markingEnabled,
                        isPlaying = displayMode.isPlaying,
                        onSave = { markEvent(editTarget, original) },
                        onCancel = { editingEvent = null },
                    )
                }
            } else if (!terminalErrorWithoutIndex) {
                val unitProfile = LocalUnitSystem.current
                val locale = currentAppLocale()
                val jumpPreviewLabel = remember(draft, unitProfile, locale) {
                    computeJumpPreviewLabel(draft, unitProfile, locale)
                }
                JumpMarkingActionBar(
                    action = effectiveMarkingAction,
                    seriesPresentation = seriesPresentation,
                    onMark = { markEvent(it) },
                    onCompute = {
                        if (!resultNavigationInFlight) {
                            lastEdit = null
                            resultNavigationInFlight = true
                            viewModel.pausePlayback()
                            onCompute()
                        }
                    },
                    contextText = null,
                    previewLabel = jumpPreviewLabel,
                )
            }
        },
    ) { contentPadding ->
        // F034: mode from actual window dimensions (foldables/tablets/
        // multi-window follow the real BoxWithConstraints, not configuration
        // orientation). AnalysisPaneLayout holds the exact production
        // portrait/landscape branches; slots stay fresh lambdas above.
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .then(if (immersiveJumpHeader) Modifier.statusBarsPadding() else Modifier),
        ) {
            val layoutMode = AnalysisLayout.forDimensions(maxWidth.value, maxHeight.value)
            val showFloatingJumpControls = layoutMode == AnalysisLayoutMode.PORTRAIT && (isTemporalJump || isHorizontal)
            val fixedPortraitJump = layoutMode == AnalysisLayoutMode.PORTRAIT && isTemporalJump
            val dockContent: (@Composable () -> Unit)? = if (fixedPortraitJump &&
                !terminalErrorWithoutIndex && frameCount > 1 && timelineMapper != null
            ) {
                {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF101311)),
                    ) {
                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                        SelectorTimelineHost(
                            mapper = timelineMapper,
                            renderedIndexFlow = renderedIndexFlow,
                            initialRenderedIndex = remember(viewModel) { viewModel.currentRenderedIndex() },
                            currentIndexFlow = AppSession.currentFrameIndex,
                            dragIndex = dragIndex,
                            timeLabel = ::timeLabel,
                            enabled = navigationEnabled,
                            markers = dockTimelineMarkers,
                            onMarkerTap = if (canEdit) {
                                { position -> beginEdit(visibleMarks[position].key.type) }
                            } else null,
                            onPreviewFrame = { dragIndex = it },
                            onScrubStart = viewModel::beginScrubbing,
                            onScrubToFrame = viewModel::scrubToFrame,
                            onScrubEnd = viewModel::endScrubbing,
                            showDragTooltip = true,
                            darkSurface = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Spacing.sm),
                        )
                    }
                }
            } else {
                null
            }
            AnalysisPaneLayout(
                mode = layoutMode,
                aspectRatio = presentationAspectRatio,
                portraitScrollState = screenScrollState,
                landscapeControlsScrollState = landscapeControlsScrollState,
                controlsScrollEnabled = !effectiveIsCropFraming,
                header = analysisHeaderPane,
                video = { paneModifier -> analysisVideoPane(paneModifier, showFloatingJumpControls) },
                controls = { analysisControlsPane(showFloatingJumpControls, fixedPortraitJump) },
                fixedPortraitVideo = fixedPortraitJump,
                videoDock = dockContent,
            )
        }
    }

}

internal fun findTrackingAtFrame(
    results: List<TrackingFrameResult>,
    frameIndex: Int?,
): TrackingFrameResult? {
    if (frameIndex == null || results.isEmpty()) return null
    var low = 0
    var high = results.lastIndex
    var answer = -1
    while (low <= high) {
        val mid = (low + high).ushr(1)
        if (results[mid].frameIndex <= frameIndex) {
            answer = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return if (answer >= 0 && results[answer].frameIndex == frameIndex) results[answer] else null
}

internal fun recentTrackingUpToFrame(
    results: List<TrackingFrameResult>,
    frameIndex: Int?,
    maxCount: Int = 60,
): List<TrackingFrameResult> {
    if (frameIndex == null || results.isEmpty() || maxCount <= 0) return emptyList()
    var low = 0
    var high = results.lastIndex
    var upper = -1
    while (low <= high) {
        val mid = (low + high).ushr(1)
        if (results[mid].frameIndex <= frameIndex) {
            upper = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    if (upper < 0) return emptyList()
    val collected = ArrayList<TrackingFrameResult>(minOf(maxCount, upper + 1))
    for (i in upper downTo 0) {
        val item = results[i]
        if (item.result.sample.point != null) {
            collected.add(item)
            if (collected.size >= maxCount) break
        }
    }
    if (collected.isEmpty()) return emptyList()
    collected.reverse()
    return collected
}

@Composable
private fun SelectorSeekingBadgeHost(
    currentIndexFlow: StateFlow<Int>,
    modifier: Modifier = Modifier,
) {
    val currentIdx by currentIndexFlow.collectAsStateWithLifecycle()
    Text(
        stringResource(R.string.selector_seeking_frame, currentIdx + 1),
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.65f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        color = Color.White,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun SelectorFrameReadoutChipHost(
    renderedIndexFlow: Flow<Int?>,
    initialRenderedIndex: Int?,
    currentIndexFlow: StateFlow<Int>,
    dragIndex: Int?,
    isPlaying: Boolean,
    isSeeking: Boolean,
    frameCount: Int,
    showFloatingTransport: Boolean,
    timeLabel: (Int) -> String,
    modifier: Modifier = Modifier,
) {
    val renderedIdx by renderedIndexFlow.collectAsStateWithLifecycle(initialValue = initialRenderedIndex)
    val currentIdx by currentIndexFlow.collectAsStateWithLifecycle()
    val labelIndex = dragIndex ?: renderedIdx ?: currentIdx
    val displayIndex = if (frameCount > 0) labelIndex + 1 else 0
    val frameLabel = when {
        dragIndex != null -> stringResource(R.string.selector_target_frame, displayIndex, frameCount)
        isPlaying -> stringResource(R.string.selector_playing_frame, displayIndex, frameCount)
        isSeeking -> stringResource(R.string.selector_visible_frame, displayIndex, frameCount)
        else -> stringResource(R.string.selector_frame, displayIndex, frameCount)
    }
    VideoInfoChip(
        text = if (showFloatingTransport) {
            "F$displayIndex · ${timeLabel(displayIndex - 1)}"
        } else {
            "$frameLabel · ${timeLabel(displayIndex - 1)}"
        },
        modifier = modifier,
    )
}

@Composable
private fun SelectorTimelineHost(
    mapper: PtsTimelineMapper,
    renderedIndexFlow: Flow<Int?>,
    initialRenderedIndex: Int?,
    currentIndexFlow: StateFlow<Int>,
    dragIndex: Int?,
    timeLabel: (Int) -> String,
    enabled: Boolean,
    markers: List<TimelineMarker>,
    onMarkerTap: ((Int) -> Unit)?,
    onPreviewFrame: (Int?) -> Unit,
    onScrubStart: () -> Unit,
    onScrubToFrame: (Int) -> Unit,
    onScrubEnd: () -> Unit,
    showDragTooltip: Boolean,
    darkSurface: Boolean,
    modifier: Modifier = Modifier,
) {
    val renderedIdx by renderedIndexFlow.collectAsStateWithLifecycle(initialValue = initialRenderedIndex)
    val currentIdx by currentIndexFlow.collectAsStateWithLifecycle()
    val labelIndex = dragIndex ?: renderedIdx ?: currentIdx
    SportsTimeline(
        mapper = mapper,
        selectedIndex = labelIndex,
        selectedTimeLabel = timeLabel(labelIndex),
        enabled = enabled,
        markers = markers,
        onMarkerTap = onMarkerTap,
        onPreviewFrame = onPreviewFrame,
        onScrubStart = onScrubStart,
        onScrubToFrame = onScrubToFrame,
        onScrubEnd = onScrubEnd,
        showDragTooltip = showDragTooltip,
        darkSurface = darkSurface,
        modifier = modifier,
    )
}

@Composable
private fun SelectorEventEditBarHost(
    label: String,
    original: EventMark,
    index: VideoFrameIndex?,
    renderedIndexFlow: Flow<Int?>,
    initialRenderedIndex: Int?,
    currentIndexFlow: StateFlow<Int>,
    dragIndex: Int?,
    markingEnabled: Boolean,
    isPlaying: Boolean,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    val renderedIdx by renderedIndexFlow.collectAsStateWithLifecycle(initialValue = initialRenderedIndex)
    val currentIdx by currentIndexFlow.collectAsStateWithLifecycle()
    val labelIndex = dragIndex ?: renderedIdx ?: currentIdx
    EventEditBar(
        label = label,
        originalUs = original.ptsUs,
        selectedUs = index?.takeIf { labelIndex in 0 until it.frameCount }?.timeOf(labelIndex),
        canSave = markingEnabled && !isPlaying && renderedIdx == currentIdx &&
            currentIdx != original.frameIndex && dragIndex == null,
        onSave = onSave,
        onCancel = onCancel,
    )
}

@Composable
private fun SelectorTrackingOverlayHost(
    renderedIndexFlow: Flow<Int?>,
    initialRenderedIndex: Int?,
    results: List<TrackingFrameResult>,
    mapper: VideoCoordinateMapper,
    trackingPhase: TrackingPhase,
    plateDetection: com.openjump.app.encoder.PlateDetection?,
    canResumeAfterLoss: Boolean,
    resumeAfterLossActive: Boolean,
    lostFrameIndex: Int?,
    markingEnabled: Boolean,
    navigationEnabled: Boolean,
    reviewActive: Boolean,
    reviewVisible: Boolean,
    assistedPlateTap: Boolean,
    manualTargetTap: Boolean,
    onConsumeResumeAfterLoss: () -> Unit,
    onResumeTrackingAfterLoss: (ImagePoint) -> Unit,
    onDetectPlateNear: (ImagePoint) -> Unit,
    onSelectTrackingTarget: (ImagePoint) -> Unit,
    modifier: Modifier = Modifier,
    trackedPerspective: com.openjump.app.measurement.PlanePerspectiveModel? = null,
) {
    val renderedIdx by renderedIndexFlow.collectAsStateWithLifecycle(initialValue = initialRenderedIndex)
    val currentTrackingResult = remember(results, renderedIdx) {
        findTrackingAtFrame(results, renderedIdx)
    }
    val recentTrackingResults = remember(results, renderedIdx) {
        recentTrackingUpToFrame(results, renderedIdx)
    }
    val visibleFrame = renderedIdx
    val canResumeAfterLossHere = resumeAfterLossActive &&
        canResumeAfterLoss &&
        visibleFrame != null &&
        lostFrameIndex != null &&
        visibleFrame >= lostFrameIndex
    TrackingOverlay(
        mapper = mapper,
        current = currentTrackingResult,
        recent = recentTrackingResults,
        trackingPhase = trackingPhase,
        showStatusLabel = !reviewVisible,
        plateDetection = plateDetection,
        selectionEnabled = markingEnabled && navigationEnabled &&
            (canResumeAfterLossHere ||
                (!reviewActive && !reviewVisible && (assistedPlateTap || manualTargetTap))),
        onTargetSelected = when {
            canResumeAfterLossHere -> { point ->
                onConsumeResumeAfterLoss()
                onResumeTrackingAfterLoss(point)
            }
            assistedPlateTap -> onDetectPlateNear
            else -> onSelectTrackingTarget
        },
        modifier = modifier,
        trackedPerspective = trackedPerspective,
    )
}

@Composable
private fun SelectorEncoderControlsHost(
    draft: EncoderDraft,
    index: VideoFrameIndex?,
    renderedIndexFlow: Flow<Int?>,
    initialRenderedIndex: Int?,
    state: TrackingUiState,
    plateState: PlateDetectionUiState,
    onStart: () -> Unit,
    onSetEndFrame: () -> Unit,
    onClearEndFrame: () -> Unit,
    resumeAfterLossActive: Boolean,
    onToggleResumeAfterLoss: () -> Unit,
    onConfirmProposal: () -> Unit,
    onAdjustDiameter: (Double) -> Unit,
    onResetTracking: () -> Unit,
    onPlateDiameterChange: (Double) -> Unit,
    onConfirmManualCalibration: (Double) -> Unit,
    onUseManualSelection: () -> Unit,
    onManualCalibration: () -> Unit,
    onResetAutomation: () -> Unit,
    onRequestTargetReselection: () -> Unit,
    onRequestRecalibration: () -> Unit,
    accessibleCursor: ImagePoint?,
    onAccessibleCursorChanged: (ImagePoint?) -> Unit,
    markingEnabled: Boolean,
    targetSelectionEnabled: Boolean,
    panelPolicy: EncoderPanelPolicy,
    plateProposalVisibleInViewport: Boolean,
    reviewMapperReady: Boolean,
    navigationEnabled: Boolean,
    onAccessibleTarget: (ImagePoint) -> Unit,
    onAccessiblePlate: (ImagePoint) -> Unit,
    onUpdateProposal: (ImagePoint, Double) -> Unit,
    onAccessibleCalibrationPoint: (ImagePoint) -> Boolean,
    exportState: TrajectoryExportUiState,
    onExport: () -> Unit,
    onCancelExport: () -> Unit,
    onSaveExport: () -> Unit,
    onShareExport: () -> Unit,
) {
    val renderedIdx by renderedIndexFlow.collectAsStateWithLifecycle(initialValue = initialRenderedIndex)
    val currentTrackingResult = remember(state.results, renderedIdx) {
        findTrackingAtFrame(state.results, renderedIdx)
    }
    EncoderControls(
        draft = draft,
        index = index,
        renderedFrameIndex = renderedIdx,
        state = state,
        plateState = plateState,
        current = currentTrackingResult,
        onStart = onStart,
        onSetEndFrame = onSetEndFrame,
        onClearEndFrame = onClearEndFrame,
        resumeAfterLossActive = resumeAfterLossActive,
        onToggleResumeAfterLoss = onToggleResumeAfterLoss,
        onConfirmProposal = onConfirmProposal,
        onAdjustDiameter = onAdjustDiameter,
        onResetTracking = onResetTracking,
        onPlateDiameterChange = onPlateDiameterChange,
        onConfirmManualCalibration = onConfirmManualCalibration,
        onUseManualSelection = onUseManualSelection,
        onManualCalibration = onManualCalibration,
        onResetAutomation = onResetAutomation,
        onRequestTargetReselection = onRequestTargetReselection,
        onRequestRecalibration = onRequestRecalibration,
        accessibleCursor = accessibleCursor,
        onAccessibleCursorChanged = onAccessibleCursorChanged,
        markingEnabled = markingEnabled,
        targetSelectionEnabled = targetSelectionEnabled,
        panelPolicy = panelPolicy,
        plateProposalVisibleInViewport = plateProposalVisibleInViewport,
        reviewMapperReady = reviewMapperReady,
        navigationEnabled = navigationEnabled,
        onAccessibleTarget = onAccessibleTarget,
        onAccessiblePlate = onAccessiblePlate,
        onUpdateProposal = onUpdateProposal,
        onAccessibleCalibrationPoint = onAccessibleCalibrationPoint,
        exportState = exportState,
        onExport = onExport,
        onCancelExport = onCancelExport,
        onSaveExport = onSaveExport,
        onShareExport = onShareExport,
    )
}

/**
 * Lifecycle observer for the selector entry: pauses playback when backgrounded
 * and rearms the result-navigation claim-once guard when the entry becomes
 * current again (Correct-return pops back to the same composition with
 * identical session keys). Other events are ignored; export/tracking jobs are
 * never touched. Factored out so the real observer wiring is unit-testable.
 */
internal fun selectorResultNavigationObserver(
    onBackground: () -> Unit,
    onSelectorResumed: () -> Unit,
): LifecycleEventObserver = LifecycleEventObserver { _, event ->
    if (event == Lifecycle.Event.ON_STOP) {
        onBackground()
    } else if (event == Lifecycle.Event.ON_RESUME) {
        onSelectorResumed()
    }
}

/**
 * Mirrors the encoder in-flight guard for the temporal-jump Compute action:
 * while result navigation is in flight the button renders disabled so a second
 * tap cannot queue another `result` destination. Other actions pass through
 * unchanged. The synchronous `if (!inFlight) { inFlight = true; ... }` claim in
 * the screen's `onCompute` lambdas already drops a repeated callback before
 * this recomposes; this helper only drives the disabled visual state.
 */
internal fun withResultNavigationInFlight(
    action: JumpMarkingAction,
    resultNavigationInFlight: Boolean,
): JumpMarkingAction {
    if (action is JumpMarkingAction.Compute && resultNavigationInFlight) {
        return action.copy(enabled = false)
    }
    return action
}

@Composable
private fun VideoOverlayButton(
    text: String,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    compactSymbol: Boolean = false,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Black.copy(alpha = 0.78f),
            contentColor = Color.White,
            disabledContainerColor = Color.Black.copy(alpha = 0.48f),
            disabledContentColor = Color.White.copy(alpha = 0.62f),
        ),
        border = BorderStroke(1.dp, Color.White.copy(alpha = if (enabled) 0.9f else 0.45f)),
        contentPadding = if (compactSymbol) PaddingValues(0.dp) else {
            PaddingValues(horizontal = 12.dp, vertical = 8.dp)
        },
        modifier = (if (compactSymbol) Modifier.size(48.dp) else Modifier.heightIn(min = 48.dp))
            .semantics { this.contentDescription = contentDescription },
    ) {
        Text(text, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun ImmersiveBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescriptionText: String? = null,
) {
    val backDescription = contentDescriptionText ?: stringResource(R.string.common_back)
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color(0xFF141916).copy(alpha = 0.84f),
        contentColor = Color.White,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
        modifier = modifier
            .size(48.dp)
            .semantics {
                contentDescription = backDescription
                role = Role.Button
            }
            .testTag("selector-immersive-back"),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(R.drawable.ic_arrow_back),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** Frame caption chip over the video surface. Sans tabular figures per F-013. */
@Composable
private fun VideoInfoChip(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        color = Color.White,
        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.65f), ShapeTokens.extraSmall)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
private fun EncoderControls(
    draft: EncoderDraft,
    index: VideoFrameIndex?,
    renderedFrameIndex: Int?,
    state: TrackingUiState,
    plateState: PlateDetectionUiState,
    current: TrackingFrameResult?,
    onStart: () -> Unit,
    onSetEndFrame: () -> Unit,
    onClearEndFrame: () -> Unit,
    resumeAfterLossActive: Boolean,
    onToggleResumeAfterLoss: () -> Unit,
    onConfirmProposal: () -> Unit,
    onAdjustDiameter: (Double) -> Unit,
    onResetTracking: () -> Unit,
    onPlateDiameterChange: (Double) -> Unit,
    onConfirmManualCalibration: (Double) -> Unit,
    onUseManualSelection: () -> Unit,
    onManualCalibration: () -> Unit,
    onResetAutomation: () -> Unit,
    onRequestTargetReselection: () -> Unit,
    onRequestRecalibration: () -> Unit,
    accessibleCursor: ImagePoint?,
    onAccessibleCursorChanged: (ImagePoint?) -> Unit,
    markingEnabled: Boolean,
    targetSelectionEnabled: Boolean,
    panelPolicy: EncoderPanelPolicy,
    plateProposalVisibleInViewport: Boolean,
    reviewMapperReady: Boolean,
    navigationEnabled: Boolean,
    onAccessibleTarget: (ImagePoint) -> Unit,
    onAccessiblePlate: (ImagePoint) -> Unit,
    onUpdateProposal: (ImagePoint, Double) -> Unit,
    onAccessibleCalibrationPoint: (ImagePoint) -> Boolean,
    exportState: TrajectoryExportUiState,
    onExport: () -> Unit,
    onCancelExport: () -> Unit,
    onSaveExport: () -> Unit,
    onShareExport: () -> Unit,
) {
    val policy = panelPolicy
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = ShapeTokens.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(Spacing.surface),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            if (policy.showsPlateDiameter) {
                PlateDiameterSummary(
                    draft = draft,
                    enabled = !plateState.isBusy,
                    onChange = onPlateDiameterChange,
                )
            }

            when (policy.mode) {
                EncoderPanelMode.PLATE_DETECTING -> {
                    Text(stringResource(R.string.selector_detecting_plate), fontWeight = FontWeight.SemiBold)
                    Text(
                        plateState.message ?: stringResource(R.string.selector_detecting_plate_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                }

                EncoderPanelMode.PLATE_ASSISTED, EncoderPanelMode.PLATE_BUSY -> {
                    Text(stringResource(R.string.selector_tap_plate), fontWeight = FontWeight.SemiBold)
                    Text(
                        plateState.message ?: stringResource(R.string.selector_tap_plate_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (plateState.isBusy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = Spacing.xs))
                    } else {
                        AccessibleVideoPointControls(
                            index = index,
                            initial = plateState.proposal?.center,
                            cursor = accessibleCursor,
                            enabled = markingEnabled && navigationEnabled,
                            onCursorChanged = onAccessibleCursorChanged,
                            onConfirm = { point -> onAccessiblePlate(point); true },
                        )
                    }
                    TextButton(onClick = onUseManualSelection, enabled = !plateState.isBusy, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.selector_use_manual))
                    }
                }

                EncoderPanelMode.PLATE_REVIEW -> {
                    Text(stringResource(R.string.selector_plate_review_title), fontWeight = FontWeight.SemiBold)
                    Text(
                        plateState.message ?: stringResource(R.string.selector_plate_review_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    AccessibleVideoPointControls(
                        index = index,
                        initial = plateState.proposal?.center,
                        cursor = accessibleCursor,
                        enabled = !plateState.confirming && markingEnabled && navigationEnabled,
                        onCursorChanged = onAccessibleCursorChanged,
                        onConfirm = { point ->
                            plateState.proposal?.let { proposal ->
                                onUpdateProposal(point, proposal.diameterPx)
                                true
                            } ?: false
                        },
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        OutlinedButton(
                            onClick = { onAdjustDiameter(-2.0) },
                            enabled = plateState.proposal != null && !plateState.confirming,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.selector_plate_fine_minus)) }
                        OutlinedButton(
                            onClick = { onAdjustDiameter(2.0) },
                            enabled = plateState.proposal != null && !plateState.confirming,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.selector_plate_fine_plus)) }
                    }
                    Button(
                        onClick = onConfirmProposal,
                        enabled = plateState.canConfirm && reviewMapperReady && plateProposalVisibleInViewport && markingEnabled,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.selector_plate_confirm)) }
                    TextButton(onClick = onResetAutomation, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.selector_plate_retry))
                    }
                    TextButton(onClick = onManualCalibration, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.selector_calibrate_manually))
                    }
                }

                EncoderPanelMode.PLATE_ASSISTED_FAILED -> {
                    Text(stringResource(R.string.selector_plate_failed), color = MaterialTheme.colorScheme.error)
                    Text(
                        stringResource(R.string.selector_plate_failed_body),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    AccessibleVideoPointControls(
                        index = index,
                        initial = plateState.proposal?.center,
                        cursor = accessibleCursor,
                        enabled = markingEnabled && navigationEnabled,
                        onCursorChanged = onAccessibleCursorChanged,
                        onConfirm = { point -> onAccessiblePlate(point); true },
                    )
                    TextButton(onClick = onUseManualSelection, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.selector_use_manual))
                    }
                }

                EncoderPanelMode.MANUAL_CALIBRATION -> {
                    ManualEncoderCalibration(
                        draft = draft,
                        title = stringResource(R.string.selector_manual_ab_title),
                        onConfirm = onConfirmManualCalibration,
                    )
                    AccessibleVideoPointControls(
                        index = index,
                        initial = draft.calibrationPointB ?: draft.calibrationPointA,
                        cursor = accessibleCursor,
                        enabled = markingEnabled && navigationEnabled,
                        onCursorChanged = onAccessibleCursorChanged,
                        onConfirm = { onAccessibleCalibrationPoint(it) },
                    )
                }

                EncoderPanelMode.MANUAL_TARGET_SELECTION -> {
                    Text(stringResource(R.string.selector_select_track_target), fontWeight = FontWeight.SemiBold)
                    AccessibleVideoPointControls(
                        index = index,
                        initial = current?.result?.sample?.point,
                        cursor = accessibleCursor,
                        enabled = targetSelectionEnabled,
                        onCursorChanged = onAccessibleCursorChanged,
                        onConfirm = { point -> onAccessibleTarget(point); true },
                    )
                }

                EncoderPanelMode.NEEDS_MANUAL_CALIBRATION -> {
                    Text(stringResource(R.string.selector_plate_identified), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                    Text(
                        plateState.message ?: stringResource(R.string.selector_plate_perspective),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                    ManualEncoderCalibration(
                        draft = draft,
                        title = stringResource(R.string.selector_manual_scale_title),
                        onConfirm = onConfirmManualCalibration,
                    )
                    AccessibleVideoPointControls(
                        index = index,
                        initial = draft.calibrationPointB ?: draft.calibrationPointA,
                        cursor = accessibleCursor,
                        enabled = markingEnabled && navigationEnabled,
                        onCursorChanged = onAccessibleCursorChanged,
                        onConfirm = { onAccessibleCalibrationPoint(it) },
                    )
                }

                EncoderPanelMode.TRACKING_INITIALIZING -> {
                    TrackingStatusContent(state)
                }

                EncoderPanelMode.TRACKING_READY -> {
                    TrackingStatusContent(state)
                    val endIdx = state.endFrameIndex
                    val seedIdx = state.seedFrameIndex
                    if (endIdx != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.selector_tracking_end_frame_set, endIdx + 1),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = onClearEndFrame,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text(stringResource(R.string.selector_tracking_clear_end_frame)) }
                        }
                    } else if (renderedFrameIndex != null && seedIdx != null && renderedFrameIndex > seedIdx) {
                        OutlinedButton(
                            onClick = onSetEndFrame,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.selector_tracking_set_end_frame)) }
                    }
                    Button(
                        onClick = onStart,
                        enabled = state.canStart,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.selector_track_from_here)) }
                    OutlinedButton(
                        onClick = onResetTracking,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.selector_new_selection)) }
                }

                EncoderPanelMode.TRACKING_PROCESSING -> {
                    TrackingStatusContent(state)
                    OutlinedButton(
                        onClick = onResetTracking,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.selector_cancel_tracking)) }
                }

                EncoderPanelMode.TRACKING_RECOVERY -> {
                    TrackingStatusContent(state)
                    OutlinedButton(
                        onClick = onResetTracking,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.selector_new_selection)) }
                }

                EncoderPanelMode.REVIEW -> {
                    EncoderCompletedActions(
                        state, exportState, onExport, onCancelExport, onSaveExport, onShareExport,
                        onRequestTargetReselection, onRequestRecalibration,
                        resumeAfterLossActive = resumeAfterLossActive,
                        onToggleResumeAfterLoss = onToggleResumeAfterLoss,
                        sampleStatus = current?.result?.sample?.status,
                    )
                    TechnicalDetailsDisclosure(state, plateState, current)
                }
            }
        }
    }
}

@Composable
internal fun PlateDiameterSummary(
    draft: EncoderDraft,
    enabled: Boolean,
    onChange: (Double) -> Unit,
    valueStyle: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyLarge,
    compact: Boolean = false,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val quantity = MeasurementQuantity.SHORT_LENGTH_CM
    val displayUnit = MeasurementFormatting.unit(quantity, unitSystem)
    val displayValue = MeasurementFormatting.formatInputValue(
        draft.sessionPlateDiameterCm,
        quantity,
        unitSystem,
        locale,
    )
    var dialogOpen by remember(draft.sessionKey) { mutableStateOf(false) }
    if (compact) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Surface(
                onClick = { dialogOpen = true },
                enabled = enabled,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = CircleShape,
                modifier = Modifier.heightIn(min = 40.dp).testTag("reference-plate-diameter-chip"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.selector_plate_diameter_summary),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "$displayValue ${displayUnit.symbol}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "·",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    Text(
                        text = stringResource(R.string.selector_plate_diameter_change),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.selector_plate_diameter_summary), style = MaterialTheme.typography.labelMedium)
                Text(
                    "$displayValue ${displayUnit.symbol}",
                    style = valueStyle,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            TextButton(
                onClick = { dialogOpen = true },
                enabled = enabled,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.selector_plate_diameter_change)) }
        }
    }
    if (dialogOpen) {
        PlateDiameterRulerSheet(
            title = stringResource(R.string.selector_plate_diameter_dialog_title),
            initialCanonicalCm = draft.sessionPlateDiameterCm,
            unitProfile = unitSystem,
            confirmLabel = stringResource(R.string.common_apply),
            dismissLabel = stringResource(R.string.common_cancel),
            onDismiss = { dialogOpen = false },
            onConfirmCanonicalCm = { canonicalCm ->
                onChange(canonicalCm)
                dialogOpen = false
            },
        )
    }
}

@Composable
internal fun ManualEncoderCalibration(
    draft: EncoderDraft,
    title: String,
    onConfirm: (Double) -> Unit,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val longUnit = MeasurementFormatting.unit(MeasurementQuantity.DISTANCE_M, unitSystem)
    val shortUnit = MeasurementFormatting.unit(MeasurementQuantity.SHORT_LENGTH_CM, unitSystem)
    var useShortUnit by rememberSaveable(draft.sessionKey, title) { mutableStateOf(false) }
    val activeQuantity = if (useShortUnit) MeasurementQuantity.SHORT_LENGTH_CM else MeasurementQuantity.DISTANCE_M
    val displayUnit = if (useShortUnit) shortUnit else longUnit
    // P1 first use: explicit blank distance. No 0.45 m or diameter-derived preload;
    // confirmation stays disabled until the user enters a valid explicit value.
    var lengthInput by rememberSaveable(draft.sessionKey, title, stateSaver = UnitAwareNumericInputState.Saver) {
        mutableStateOf(UnitAwareNumericInputState.initial("", unitSystem, null))
    }
    LaunchedEffect(unitSystem) {
        lengthInput = UnitAwareNumericInputState.rebase(lengthInput, unitSystem, activeQuantity, locale)
    }
    var calibrationError by remember { mutableStateOf<String?>(null) }
    val lengthText = lengthInput.text
    val rawCanonical = UnitAwareNumericInputState.canonical(lengthInput, activeQuantity, locale, unitSystem)
    val length = rawCanonical?.let { if (useShortUnit) it / 100.0 else it }
    val lengthInvalid = UnitAwareNumericInputState.hasInvalidCurrentValue(lengthInput, activeQuantity, locale)
    val likelyCentimetersInMeters = !useShortUnit &&
        unitSystem.horizontalDistance == HorizontalDistanceUnit.METER &&
        unitSystem.shortLength == ShortLengthUnit.CENTIMETER &&
        length != null && length > 4.0 && length <= 400.0
    fun switchUnit(targetShort: Boolean) {
        if (targetShort == useShortUnit) return
        val currentMeters = length
        useShortUnit = targetShort
        calibrationError = null
        val targetQuantity = if (targetShort) MeasurementQuantity.SHORT_LENGTH_CM else MeasurementQuantity.DISTANCE_M
        lengthInput = when {
            currentMeters != null && currentMeters > 0.0 -> {
                val targetCanonical = if (targetShort) currentMeters * 100.0 else currentMeters
                val formatted = MeasurementFormatting.formatValue(targetCanonical, targetQuantity, unitSystem, locale)
                UnitAwareNumericInputState.initial(formatted, unitSystem, targetCanonical)
            }
            lengthInput.text.isBlank() -> UnitAwareNumericInputState.initial("", unitSystem, null)
            else -> UnitAwareNumericInputState.edited(lengthInput.text, unitSystem, targetQuantity, locale)
        }
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            FilterChip(
                selected = !useShortUnit,
                onClick = { switchUnit(false) },
                label = { Text(longUnit.symbol) },
                modifier = Modifier.testTag("manual-unit-long"),
            )
            FilterChip(
                selected = useShortUnit,
                onClick = { switchUnit(true) },
                label = { Text(shortUnit.symbol) },
                modifier = Modifier.testTag("manual-unit-short"),
            )
        }
    }
    Text(
        when {
            draft.calibrationPointA == null -> stringResource(R.string.selector_touch_reference_a)
            draft.calibrationPointB == null -> stringResource(R.string.selector_touch_reference_b)
            else -> stringResource(R.string.selector_enter_reference_length)
        },
        style = MaterialTheme.typography.bodySmall,
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 360.dp || LocalDensity.current.fontScale > 1.2f
        val field: @Composable (Modifier) -> Unit = { modifier ->
            OutlinedTextField(
                value = lengthText,
                onValueChange = { value -> lengthInput = UnitAwareNumericInputState.edited(value, unitSystem, activeQuantity, locale); calibrationError = null },
                // A blank, unfocused Material field hides its suffix; keep units visible in the label.
                label = { Text("${stringResource(R.string.selector_length)} (${displayUnit.symbol})") },
                suffix = { Text(displayUnit.symbol) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = modifier,
                isError = lengthInput.requiresReview || lengthInvalid,
                supportingText = when {
                    lengthInput.requiresReview -> { { Text(stringResource(R.string.unit_input_review_required)) } }
                    lengthInvalid -> { { Text(stringResource(R.string.unit_input_invalid)) } }
                    else -> null
                },
            )
        }
        val confirm: @Composable (Modifier) -> Unit = { modifier ->
            Button(
                onClick = {
                    try {
                        onConfirm(requireNotNull(length))
                    } catch (error: Exception) {
                        calibrationError = error.message
                    }
                },
                enabled = draft.calibrationPointA != null && draft.calibrationPointB != null && length != null && length > 0.0,
                modifier = modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.common_confirm)) }
        }
        if (stacked) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            field(Modifier.fillMaxWidth()); confirm(Modifier.fillMaxWidth())
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            field(Modifier.weight(1f)); confirm(Modifier)
        }
    }
    val cmCandidate = length?.takeIf { likelyCentimetersInMeters }
    if (cmCandidate != null) {
        val largeLabel = MeasurementFormatting.format(cmCandidate, MeasurementQuantity.DISTANCE_M, unitSystem, locale)
        val metersLabel = MeasurementFormatting.format(cmCandidate / 100.0, MeasurementQuantity.DISTANCE_M, unitSystem, locale)
        val cmLabel = MeasurementFormatting.format(cmCandidate, MeasurementQuantity.SHORT_LENGTH_CM, unitSystem, locale)
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = ShapeTokens.medium,
            modifier = Modifier.fillMaxWidth().testTag("manual-cm-warning"),
        ) {
            Column(
                Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Text(
                    stringResource(R.string.encoder_reference_ab_large_warning, largeLabel, metersLabel),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                TextButton(
                    onClick = {
                        val formattedCm = MeasurementFormatting.formatValue(cmCandidate, MeasurementQuantity.SHORT_LENGTH_CM, unitSystem, locale)
                        useShortUnit = true
                        lengthInput = UnitAwareNumericInputState.initial(formattedCm, unitSystem, cmCandidate)
                        calibrationError = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("manual-use-cm"),
                ) {
                    Text(stringResource(R.string.encoder_reference_ab_use_centimeters, cmLabel))
                }
            }
        }
    }
    calibrationError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun TechnicalDetailsDisclosure(
    tracking: TrackingUiState,
    plate: PlateDetectionUiState,
    current: TrackingFrameResult?,
) {
    var expanded by remember { mutableStateOf(false) }
    TextButton(
        onClick = { expanded = !expanded },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text(stringResource(if (expanded) R.string.selector_hide_technical_details else R.string.selector_show_technical_details))
    }
    if (expanded) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = ShapeTokens.medium,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                plate.detection?.let { detection ->
                    Text(
                        stringResource(
                            R.string.selector_technical_plate,
                            detection.center.x,
                            detection.center.y,
                            detection.diameterPx,
                            (detection.confidence * 100).roundToInt(),
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    )
                }
                current?.let { frame ->
                    val point = frame.result.sample.point
                    Text(
                        stringResource(
                            R.string.selector_technical_sample,
                            Formatting.usToClock(frame.result.sample.timestampUs),
                            point?.x ?: Double.NaN,
                            point?.y ?: Double.NaN,
                            (frame.result.sample.confidence * 100).roundToInt(),
                            frame.result.diagnostics.inlierFeatures,
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    )
                }
                if (current == null && plate.detection == null) {
                    Text(stringResource(R.string.selector_technical_empty), style = MaterialTheme.typography.bodySmall)
                }
                if (tracking.results.isNotEmpty()) {
                    Text(
                        stringResource(R.string.selector_technical_samples, tracking.results.size),
                        style = MaterialTheme.typography.labelSmall,
                    )
                    // F010/F037: raw visible-point count lives here (collapsed), not in
                    // the main overlay semantics. Graphical trajectory stays on canvas.
                    val visibleValid = tracking.results.count { it.result.sample.point != null }
                    Text(
                        if (visibleValid == 0) {
                            stringResource(R.string.selector_tracking_trajectory_empty)
                        } else {
                            stringResource(R.string.selector_tracking_trajectory_description, visibleValid)
                        },
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}

@Composable
internal fun EncoderCompletedActions(
    state: TrackingUiState,
    exportState: TrajectoryExportUiState,
    onExport: () -> Unit,
    onCancelExport: () -> Unit,
    onSaveExport: () -> Unit,
    onShareExport: () -> Unit,
    onRequestTargetReselection: () -> Unit,
    onRequestRecalibration: () -> Unit,
    resumeAfterLossActive: Boolean = false,
    onToggleResumeAfterLoss: (() -> Unit)? = null,
    sampleStatus: TrackingStatus? = null,
) {
    if (state.phase != TrackingPhase.COMPLETED && state.phase != TrackingPhase.LOST) return
    // Keep the frame-specific warning next to the controls, clear of the video and back button.
    val lost = state.phase == TrackingPhase.LOST || sampleStatus == TrackingStatus.LOST
    val uncertain = sampleStatus == TrackingStatus.UNCERTAIN
    val statusColor = when {
        lost -> MaterialTheme.colorScheme.error
        uncertain -> OpenJumpTheme.colors.warning
        else -> OpenJumpTheme.colors.positive
    }
    Row(
        modifier = Modifier.fillMaxWidth().testTag("review-tracking-status"),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(statusColor, CircleShape))
        Text(
            text = when {
                state.phase == TrackingPhase.LOST -> state.message ?: stringResource(R.string.selector_tracking_status_review)
                lost -> stringResource(R.string.selector_tracking_status_lost)
                uncertain -> stringResource(R.string.selector_tracking_status_uncertain)
                else -> state.message ?: stringResource(R.string.selector_tracking_completed_plain)
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (lost || uncertain) statusColor else MaterialTheme.colorScheme.onSurface,
        )
    }
    // LOST partial stays always visible above the export disclosure: only the
    // tracked portion is available. Existing review instruction below still
    // requires verifying the SAME chosen zone; no recovery/stitch claim.
    if (state.phase == TrackingPhase.LOST) {
        Text(
            stringResource(R.string.selector_review_lost_partial),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.fillMaxWidth().padding(top = Spacing.xs)
                .testTag("review-lost-partial")
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (onToggleResumeAfterLoss != null && state.canResumeAfterLoss) {
            if (resumeAfterLossActive) {
                val lostFrameNumber = (state.lostFrameIndex ?: state.results.lastIndex) + 1
                Text(
                    stringResource(R.string.selector_tracking_resume_hint, lostFrameNumber),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth().padding(top = Spacing.xs),
                )
            }
            OutlinedButton(
                onClick = onToggleResumeAfterLoss,
                modifier = Modifier.fillMaxWidth().padding(top = Spacing.xs).heightIn(min = 48.dp),
            ) {
                Text(
                    stringResource(
                        if (resumeAfterLossActive) {
                            R.string.selector_tracking_resume_cancel
                        } else {
                            R.string.selector_tracking_resume_action
                        },
                    ),
                )
            }
        }
    }
    Text(
        stringResource(R.string.selector_review_instruction),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
    )
    // Narrow viewports and large fonts stack the two corrections so neither truncates:
    // same callbacks/confirmations, Row otherwise. Matches ManualEncoderCalibration
    // (<360dp||font>1.2) and reference/analysis stacking without a new guard.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 300.dp || LocalDensity.current.fontScale > 1.2f
        val targetAction: @Composable (Modifier) -> Unit = { modifier ->
            TextButton(onClick = onRequestTargetReselection, modifier = modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.selector_change_target))
            }
        }
        val scaleAction: @Composable (Modifier) -> Unit = { modifier ->
            TextButton(onClick = onRequestRecalibration, modifier = modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.selector_change_scale))
            }
        }
        if (stacked) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            targetAction(Modifier.fillMaxWidth())
            scaleAction(Modifier.fillMaxWidth())
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            targetAction(Modifier.weight(1f))
            scaleAction(Modifier.weight(1f))
        }
    }
    TrajectoryExportControls(
        state = exportState,
        hasTrajectory = state.results.any { it.result.sample.point != null },
        onExport = onExport,
        onCancel = onCancelExport,
        onSave = onSaveExport,
        onShare = onShareExport,
    )
}

@Composable
internal fun TrajectoryExportControls(
    state: TrajectoryExportUiState,
    hasTrajectory: Boolean,
    onExport: () -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
) {
    Spacer(Modifier.height(8.dp))
    // IDLE export stays collapsed by default behind a TextButton disclosure so
    // review warnings keep visual priority. Every other phase (exporting,
    // validating, saving, error, READY, SAVED) renders directly regardless of
    // the disclosure so progress, critical errors and save/share/regenerate
    // are never hidden.
    var exportExpanded by rememberSaveable { mutableStateOf(false) }
    when (state.phase) {
        TrajectoryExportPhase.IDLE -> {
            val showText = stringResource(R.string.selector_export_show_options)
            val hideText = stringResource(R.string.selector_export_hide_options)
            val disclosureText = if (exportExpanded) hideText else showText
            TextButton(
                onClick = { exportExpanded = !exportExpanded },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .testTag("export-disclosure")
                    .semantics { stateDescription = disclosureText },
            ) {
                Text(disclosureText)
            }
            if (exportExpanded) {
                OutlinedButton(
                    onClick = onExport,
                    enabled = hasTrajectory,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("export-action"),
                ) {
                    Text(stringResource(R.string.selector_export_trajectory))
                }
            }
        }

        TrajectoryExportPhase.ERROR -> {
            state.message?.let { message ->
                Text(
                    message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            OutlinedButton(
                onClick = onExport,
                enabled = hasTrajectory,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.selector_export_trajectory))
            }
        }

        TrajectoryExportPhase.EXPORTING, TrajectoryExportPhase.VALIDATING -> {
            Text(
                state.message.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val progress = state.progressPercent
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0, 100) / 100f },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                )
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 6.dp))
            }
            OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.selector_cancel_export))
            }
        }

        TrajectoryExportPhase.READY,
        TrajectoryExportPhase.SAVING,
        TrajectoryExportPhase.SAVED,
        -> {
            Text(
                state.message.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                OutlinedButton(
                    onClick = onSave,
                    enabled = state.phase != TrajectoryExportPhase.SAVING,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(
                        stringResource(
                            if (state.phase == TrajectoryExportPhase.SAVING) {
                                R.string.common_saving
                            } else {
                                R.string.selector_save_mp4
                            },
                        ),
                    )
                }
                OutlinedButton(
                    onClick = onShare,
                    enabled = state.canUseFile && state.phase != TrajectoryExportPhase.SAVING,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.common_share)) }
            }
            TextButton(
                onClick = onExport,
                enabled = state.phase != TrajectoryExportPhase.SAVING,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.selector_regenerate)) }
        }
    }
}

@Composable
private fun TrackingStatusContent(state: TrackingUiState) {
    Text(stringResource(R.string.selector_tracking_title), fontWeight = FontWeight.SemiBold)
    Text(
        when (state.phase) {
            TrackingPhase.IDLE -> stringResource(R.string.selector_tracking_idle)
            TrackingPhase.INITIALIZING -> stringResource(R.string.selector_tracking_initializing)
            TrackingPhase.READY -> state.message ?: stringResource(R.string.selector_tracking_ready)
            TrackingPhase.PROCESSING -> stringResource(
                R.string.selector_tracking_progress_plain,
                (state.progress * 100).roundToInt(),
            )
            TrackingPhase.COMPLETED, TrackingPhase.LOST, TrackingPhase.ERROR -> state.message.orEmpty()
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (state.phase == TrackingPhase.PROCESSING) {
        LinearProgressIndicator(
            progress = { state.progress.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().padding(top = Spacing.xs),
        )
    }
}

private enum class EventRowState { MARKED, NEXT, PENDING }

/**
 * Marks drawn on the video timeline. While the mode captured by the draft does not request the
 * optional movement start, a leftover start mark is hidden so the timeline matches the event list.
 * Protocols whose start is mandatory keep every mark.
 */
internal fun visibleTimelineMarks(draft: MeasurementDraft?): List<EventMark> {
    draft ?: return emptyList()
    val hidesOptionalStart = !draft.markMovementStart &&
        EventType.MOVEMENT_START in draft.definition.optionalEvents
    return draft.events.values
        .filterNot { hidesOptionalStart && it.key.type == EventType.MOVEMENT_START }
        .sortedBy { it.ptsUs }
}

internal fun computeJumpPreviewLabel(
    draft: MeasurementDraft?,
    unitProfile: UnitProfile,
    locale: Locale,
): String? {
    val active = draft ?: return null
    if (active.protocolId == ProtocolId.HORIZONTAL || active.markingEvents.isEmpty()) return null
    if (active.nextRequiredEvent() != null || active.validationError() != null) return null
    val result = runCatching { ProtocolCalculator.compute(active) }.getOrNull() ?: return null
    return formatJumpPreviewMetric(result, unitProfile, locale)
}

internal fun formatJumpPreviewMetric(
    result: ProtocolResult,
    unitProfile: UnitProfile,
    locale: Locale,
): String {
    if (result.protocolId == ProtocolId.DROP_JUMP) {
        val heightCm = result.secondaryMetrics.firstOrNull { it.key == MetricKey.HEIGHT_CM }?.value
        val rsi = result.primaryMetric.value
        val rsiText = String.format(locale, "%.2f", rsi)
        return if (heightCm != null && heightCm.isFinite()) {
            val heightText = MeasurementFormatting.format(heightCm, MeasurementQuantity.SHORT_LENGTH_CM, unitProfile, locale)
            "~$heightText · RSI $rsiText"
        } else {
            "~RSI $rsiText"
        }
    }
    val heightText = MeasurementFormatting.format(
        result.primaryMetric.value,
        MeasurementQuantity.SHORT_LENGTH_CM,
        unitProfile,
        locale,
    )
    return "~$heightText"
}

@Composable
internal fun EventEditBar(
    label: String,
    originalUs: Long,
    selectedUs: Long?,
    canSave: Boolean,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surface, modifier = Modifier.fillMaxWidth()) {
        Column {
            androidx.compose.material3.HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.45f))
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.selector_event_editing, label),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (selectedUs != null) {
                            Text(
                                "${Formatting.usToClockMs(originalUs)} → ${Formatting.usToClockMs(selectedUs)}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                    if (selectedUs != null && selectedUs != originalUs) {
                        val delta = ((selectedUs - originalUs) / 1000.0).roundToInt()
                        val change = if (delta > 0) "+$delta" else delta.toString()
                        Surface(shape = ShapeTokens.medium, color = colors.primaryContainer) {
                            Text(
                                "$change ms",
                                modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.common_cancel))
                    }
                    Button(
                        enabled = canSave && selectedUs != null && selectedUs != originalUs,
                        onClick = onSave,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.selector_event_save))
                    }
                }
            }
        }
    }
}

private data class JumpMarkEdit(val updated: MeasurementDraft, val original: EventMark)

@Composable
internal fun EventSection(
    markingEvents: List<EventType>,
    events: Map<EventKey, EventMark>,
    completedEvents: Int,
    labels: Map<EventType, String>,
    editing: EventType?,
    canEdit: Boolean,
    onEdit: (EventType) -> Unit,
    lastEdited: EventType? = null,
    showHeader: Boolean = true,
    frameReadout: String? = null,
    frameReadoutActive: Boolean = false,
    onUndo: () -> Unit = {},
) {
    val showUndo = lastEdited != null && editing == null
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        if (showHeader || showUndo || frameReadout != null) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showHeader) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.selector_events_title),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            stringResource(R.string.selector_events_count, completedEvents, markingEvents.size),
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                            maxLines = 1,
                        )
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (lastEdited != null && editing == null) {
                    val updated = stringResource(R.string.selector_event_updated, labels.getValue(lastEdited))
                    Row(
                        modifier = Modifier
                            .clip(ShapeTokens.medium)
                            .clickable(enabled = canEdit, role = Role.Button, onClick = onUndo)
                            .semantics { stateDescription = updated }
                            .heightIn(min = 32.dp)
                            .padding(horizontal = Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_undo),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            stringResource(R.string.selector_event_undo),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                        )
                    }
                }
                if (frameReadout != null) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = frameReadout,
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = if (frameReadoutActive) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val minCardWidth = 136.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            val scrollable = maxWidth < minCardWidth * markingEvents.size + Spacing.xs * (markingEvents.size - 1)
            val rowScroll = rememberScrollState()
            LaunchedEffect(completedEvents, scrollable, editing) {
                if (scrollable && rowScroll.maxValue > 0) {
                    val target = when {
                        editing != null -> rowScroll.maxValue * markingEvents.indexOf(editing) / markingEvents.lastIndex.coerceAtLeast(1)
                        markingEvents.size <= 2 -> return@LaunchedEffect
                        completedEvents <= 0 -> 0
                        completedEvents >= markingEvents.lastIndex -> rowScroll.maxValue
                        else -> (rowScroll.maxValue * completedEvents) / markingEvents.lastIndex
                    }
                    rowScroll.animateScrollTo(target)
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (scrollable) Modifier.horizontalScroll(rowScroll) else Modifier),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                markingEvents.forEachIndexed { index, type ->
                    val mark = events[EventKey(type)]
                    val state = when {
                        mark != null -> EventRowState.MARKED
                        index == completedEvents -> EventRowState.NEXT
                        else -> EventRowState.PENDING
                    }
                    CompactEventPill(
                        label = labels.getValue(type),
                        state = state,
                        timeUs = mark?.ptsUs,
                        editing = editing == type,
                        wasEdited = lastEdited == type,
                        canEdit = canEdit,
                        onEdit = { onEdit(type) },
                        modifier = if (scrollable) Modifier.widthIn(min = minCardWidth) else Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactEventPill(
    label: String,
    state: EventRowState,
    timeUs: Long?,
    editing: Boolean,
    wasEdited: Boolean,
    canEdit: Boolean,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val timestamp = timeUs?.let(Formatting::usToClockMs)
    val marked = state == EventRowState.MARKED && timestamp != null
    val editDescription = stringResource(R.string.selector_event_change_description, label)
    val colors = MaterialTheme.colorScheme
    val flash = remember { Animatable(0f) }
    LaunchedEffect(wasEdited, timeUs) {
        if (wasEdited) {
            flash.snapTo(1f)
            flash.animateTo(0f, tween(400))
        } else flash.snapTo(0f)
    }
    val containerColor = when {
        editing -> colors.primaryContainer
        marked -> colors.primaryContainer.copy(alpha = 0.45f + 0.55f * flash.value)
        state == EventRowState.NEXT -> colors.surfaceContainerHigh
        else -> colors.surfaceContainerLow
    }
    val border = when {
        editing -> BorderStroke(2.dp, colors.primary)
        state == EventRowState.NEXT -> BorderStroke(1.dp, colors.primary.copy(alpha = 0.65f))
        else -> null
    }
    val action = if (marked) {
        Modifier.clip(ShapeTokens.medium)
            .clickable(enabled = canEdit, role = Role.Button, onClickLabel = editDescription, onClick = onEdit)
            .semantics { selected = editing }
    } else Modifier
    Surface(
        modifier = modifier.heightIn(min = 52.dp).then(action),
        color = containerColor,
        shape = ShapeTokens.medium,
        border = border,
    ) {
        if (marked) {
            Row(
                modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelMedium)
                    Text(
                        timestamp.orEmpty(),
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (canEdit) {
                    Icon(
                        painter = painterResource(R.drawable.ic_edit),
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (state == EventRowState.NEXT) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(
                        if (state == EventRowState.NEXT) {
                            R.string.selector_event_next
                        } else {
                            R.string.selector_event_pending
                        },
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state == EventRowState.NEXT) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    fontWeight = if (state == EventRowState.NEXT) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

package com.openjump.app.ui.selector

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.R as Media3UiR
import com.openjump.app.R
import com.openjump.app.encoder.EncoderDraft
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.tracking.VideoPresentationGeometry
import com.openjump.app.ui.Formatting
import com.openjump.app.ui.angles.AngleSourceZoomControls
import com.openjump.app.ui.encoder.encoderToolButtonColors
import com.openjump.app.tracking.TrackingStatus
import com.openjump.app.ui.components.VideoPreparationOverlay
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.ui.titleResource
import com.openjump.app.video.AppSession
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Encoder-only preparation. No scrolling page can separate the disk from its CTA. */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EncoderReferenceScreen(
    viewModel: FrameSelectorViewModel,
    draft: EncoderDraft,
    athleteName: String?,
    onBack: () -> Unit,
    preparingFirstRecording: Boolean,
    preparationFeedbackDelayMs: Long,
) {
    val player by viewModel.player.collectAsStateWithLifecycle()
    val index by AppSession.frameIndex.collectAsStateWithLifecycle()
    val display by viewModel.displayState.collectAsStateWithLifecycle()
    val playbackSpeed by viewModel.playbackSpeed.collectAsStateWithLifecycle()
    val plate by viewModel.plateDetectionState.collectAsStateWithLifecycle()
    val tracking by viewModel.trackingState.collectAsStateWithLifecycle()
    val trimDraft by viewModel.trimDraft.collectAsStateWithLifecycle()
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val liveVideoUri by AppSession.videoUri.collectAsStateWithLifecycle()
    var chosen by rememberSaveable(draft.sessionKey) { mutableStateOf(plate.phase != PlateDetectionPhase.IDLE) }
    var trimStepCompleted by rememberSaveable(draft.sessionKey) {
        mutableStateOf(plate.phase != PlateDetectionPhase.IDLE || draft.calibration != null)
    }
    var pendingAutoDetectPlate by rememberSaveable(draft.sessionKey) { mutableStateOf(false) }
    var showMoreOptionsSheet by rememberSaveable(draft.sessionKey) { mutableStateOf(false) }
    var reviewFineOpen by rememberSaveable(draft.sessionKey) { mutableStateOf(false) }
    var readyTrimExpanded by rememberSaveable(draft.sessionKey) { mutableStateOf(false) }
    var moments by rememberSaveable(draft.sessionKey) { mutableStateOf(false) }
    var fourPointMode by rememberSaveable(draft.sessionKey) { mutableStateOf(false) }
    var fourPoints by remember(draft.sessionKey) { mutableStateOf<List<ImagePoint>>(emptyList()) }
    var fourPointDegenerate by remember(draft.sessionKey) { mutableStateOf(false) }
    var pendingAbEnlargeAfterZoomReset by remember(draft.sessionKey) { mutableStateOf(false) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var surface by remember { mutableStateOf<SurfaceView?>(null) }
    var renderedView by remember { mutableStateOf<PlayerView?>(null) }
    var precisionBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var precisionProposal by remember { mutableStateOf<PlateCalibrationProposal?>(null) }
    var captureJob by remember { mutableStateOf<Job?>(null) }
    var precisionFailure by remember { mutableStateOf(false) }
    var abBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var abAnchor by remember { mutableStateOf<AbEditorAnchor?>(null) }
    var abCaptureJob by remember { mutableStateOf<Job?>(null) }
    var abBusy by remember { mutableStateOf(false) }
    var abFailure by remember { mutableStateOf(false) }
    // AB-local native-buffer generation: bumped on every SurfaceHolder callback
    // (created/changed/destroyed) without altering the existing refresh behavior.
    // Pinned at capture click and re-checked before/after the copy so a relayout
    // that empties the native buffer cannot be published as a valid snapshot.
    val abSurfaceGeneration = remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    DisposableEffect(precisionBitmap) {
        val owned = precisionBitmap
        onDispose { owned?.recycle() }
    }
    DisposableEffect(abBitmap) {
        val owned = abBitmap
        onDispose { owned?.recycle() }
    }
    val keepScreenOnView = LocalView.current
    val haptics = LocalHapticFeedback.current
    val trackingActive = tracking.isBusy
    LaunchedEffect(plate.phase, plate.proposal?.generation) {
        if (plate.phase == PlateDetectionPhase.REVIEW && plate.proposal?.originalDetection != null) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    DisposableEffect(keepScreenOnView, trackingActive) {
        keepScreenOnView.keepScreenOn = trackingActive
        onDispose { keepScreenOnView.keepScreenOn = false }
    }
    val life = LocalLifecycleOwner.current
    DisposableEffect(life, viewModel) {
        viewModel.setTrackingPreviewVisible(life.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) viewModel.setTrackingPreviewVisible(true)
            if (event == Lifecycle.Event.ON_STOP) {
                viewModel.setTrackingPreviewVisible(false)
                captureJob?.cancel()
                precisionBitmap = null
                precisionProposal = null
                abCaptureJob?.cancel()
                abBitmap = null
                abAnchor = null
                abBusy = false
                viewModel.pausePlayback()
            }
        }
        life.lifecycle.addObserver(observer)
        onDispose {
            viewModel.setTrackingPreviewVisible(false)
            life.lifecycle.removeObserver(observer)
        }
    }
    LaunchedEffect(pendingAutoDetectPlate, chosen, display.canMark, plate.phase, draft.timingDecision) {
        if (pendingAutoDetectPlate && chosen && display.canMark && draft.timingDecision != null &&
            plate.phase in setOf(PlateDetectionPhase.IDLE, PlateDetectionPhase.ASSISTED_REQUIRED)
        ) {
            pendingAutoDetectPlate = false
            viewModel.detectPlateAutomatically()
        } else if (!pendingAutoDetectPlate && chosen && display.canMark &&
            plate.phase == PlateDetectionPhase.IDLE && draft.timingDecision != null
        ) {
            viewModel.requestPlateTap()
        }
    }
    LaunchedEffect(plate.phase) {
        if (plate.phase != PlateDetectionPhase.REVIEW) {
            reviewFineOpen = false
        }
    }
    LaunchedEffect(display.renderedIndex, plate.phase, draft.calibration != null) {
        if (fourPointMode && (draft.calibration != null || plate.phase == PlateDetectionPhase.MANUAL)) {
            fourPointMode = false
            fourPoints = emptyList()
            fourPointDegenerate = false
        } else if (fourPointMode && fourPoints.isNotEmpty()) {
            fourPoints = emptyList()
            fourPointDegenerate = false
        }
    }
    val geometry = index?.let { VideoPresentationGeometry.fromEncoded(it.width, it.height, it.rotationDegrees) }
    // Drift guard: an open A/B editor is anchored to one exact frame. Any seek
    // (including seek-away-and-back, which already closed the dialog here),
    // source/timing/geometry/pair change, calibration confirmation, or
    // lifecycle/canMark loss invalidates instead of publishing stale points;
    // the anchored snapshot is recycled by its DisposableEffect. The anchor is
    // pinned at capture click (before launch), so this same guard also cancels
    // a pending capture whose frame moved mid-copy.
    LaunchedEffect(
        display.renderedIndex, display.renderedPtsUs, display.requestedIndex, display.canMark,
        plate.phase, draft.sessionKey, draft.timingDecision, draft.calibration,
        draft.calibrationPointA, draft.calibrationPointB, draft.source, draft.videoUri,
        liveVideoUri, geometry?.width, geometry?.height,
    ) {
        val anchored = abAnchor
        if (anchored != null) {
            val canonical = try { index?.timeOf(anchored.renderedIndex) } catch (_: Exception) { null }
            val stillValid = isAbAnchorStillValid(
                anchor = anchored,
                sessionKey = draft.sessionKey,
                timing = draft.timingDecision,
                calibrationPresent = draft.calibration != null,
                liveA = draft.calibrationPointA,
                liveB = draft.calibrationPointB,
                videoUri = liveVideoUri?.toString(),
                source = draft.source,
                renderedIndex = display.renderedIndex,
                renderedPtsUs = display.renderedPtsUs,
                requestedIndex = display.requestedIndex,
                canMark = display.canMark,
                phaseIsManual = plate.phase == PlateDetectionPhase.MANUAL,
                videoWidth = geometry?.width?.toDouble(),
                videoHeight = geometry?.height?.toDouble(),
                canonicalPtsUs = canonical,
            )
            if (!stillValid) {
                // An invalid anchor also stops a pending AB capture: without this,
                // a seek-away-and-back could land on matching values again while
                // the native buffer was disturbed mid-copy, laundering the pending
                // capture. The stale job's finally only clears abCaptureJob/abBusy
                // while it is still the current job, so it can never clear a newer
                // capture. Silent, like the existing open-editor drift close.
                abCaptureJob?.cancel()
                abCaptureJob = null
                abBusy = false
                abBitmap = null
                abAnchor = null
            }
        }
    }
    var fitZoomState by remember(liveVideoUri, draft.sessionKey) { mutableStateOf(CropViewportState()) }
    LaunchedEffect(tracking.phase) {
        if (tracking.phase == TrackingPhase.PROCESSING && fitZoomState != CropViewportState()) {
            fitZoomState = CropViewportState()
        }
    }
    val baseMapper = remember(geometry, viewport) {
        if (geometry != null && viewport.width > 0 && viewport.height > 0)
            VideoCoordinateMapper(geometry, ViewportSize(viewport.width.toDouble(), viewport.height.toDouble())) else null
    }
    val mapper = remember(geometry, viewport, fitZoomState) {
        jumpFitZoomMapper(geometry, viewport.width.toDouble(), viewport.height.toDouble(), fitZoomState)
    }
    val fitZoomControlsEnabled = !loading && !plate.isBusy && !tracking.isBusy && !abBusy &&
        index != null && liveVideoUri != null && mapper != null && isJumpFitZoomFrameReady(display) &&
        precisionBitmap == null && abBitmap == null
    fun applyFitZoomGesture(centroid: ImagePoint, zoomChange: Double, panDx: Double, panDy: Double) {
        fitZoomState = jumpFitZoomStateAfterGesture(
            geometry = geometry,
            viewportWidth = viewport.width.toDouble(),
            viewportHeight = viewport.height.toDouble(),
            state = fitZoomState,
            centroid = centroid,
            zoomChange = zoomChange,
            panDx = panDx,
            panDy = panDy,
        )
    }
    fun stepFitZoom(delta: Double) {
        fitZoomState = jumpFitZoomStateAfterStep(
            geometry = geometry,
            viewportWidth = viewport.width.toDouble(),
            viewportHeight = viewport.height.toDouble(),
            state = fitZoomState,
            delta = delta,
        )
    }
    val editable = display.canMark && !plate.isBusy && !tracking.isBusy && !tracking.reanchoringStart && draft.timingDecision != null
    val reviewing = plate.phase == PlateDetectionPhase.REVIEW
    val minimumTouchDiameter = with(LocalDensity.current) { 48.dp.toPx() }
    val smallReference = reviewing && plate.proposal?.let { p ->
        mapper?.let { p.diameterPx * it.contentRect.width / (p.presentationWidth - 1.0).coerceAtLeast(1.0) < minimumTouchDiameter }
    } == true
    val manualAB = plate.phase == PlateDetectionPhase.MANUAL && draft.calibration == null
    val selectingTarget = draft.calibration != null && tracking.phase in setOf(
        TrackingPhase.IDLE, TrackingPhase.READY, TrackingPhase.ERROR, TrackingPhase.LOST,
    ) && !reviewing
    val processingPreview = tracking.processingPreview.takeIf { tracking.phase == TrackingPhase.PROCESSING }
    val current = processingPreview?.result ?: visibleTrackingResult(tracking.results, display.renderedIndex, display.renderedPtsUs)
    // Pre-calibration optional trim window (Step 1 when the video has >= 2 frames).
    val preTrimRange = remember(trimDraft, index) {
        resolvePreCalibrationTrimRange(trimDraft, index?.frameTimesUs)
    }
    val trimStepActive = !trimStepCompleted && !chosen && preTrimRange != null
    // READY pre-tracking range: the start is the seed frame of the selected target and the end
    // defaults to the last indexed frame (or inherits any pre-calibration end).
    val trackingRange = remember(tracking.phase, tracking.seedFrameIndex, tracking.endFrameIndex, index) {
        if (tracking.phase == TrackingPhase.READY) {
            resolveEncoderTrackingRange(
                seedFrameIndex = tracking.seedFrameIndex,
                endFrameIndex = tracking.endFrameIndex,
                frameTimesUs = index?.frameTimesUs,
            )
        } else null
    }
    val effectiveReadyTrimExpanded = readyTrimExpanded || tracking.awaitingManualStartTap || tracking.reanchoringStart
    val activeTrimRange = trackingRange ?: preTrimRange
    val renderedForRange = display.renderedIndex
    val indexForRange = index
    val canonicalRenderedPts = if (indexForRange != null && renderedForRange != null) {
        try { indexForRange.timeOf(renderedForRange) } catch (_: Exception) { null }
    } else null
    val canSetStartFrame = canCommitEncoderTrackingStart(
        readyPhase = tracking.phase == TrackingPhase.READY,
        busy = tracking.reanchoringStart,
        seedFrameIndex = tracking.seedFrameIndex,
        renderedFrameIndex = renderedForRange,
        requestedFrameIndex = display.requestedIndex,
        canMark = display.canMark,
        renderedPtsUs = display.renderedPtsUs,
        canonicalPtsUs = canonicalRenderedPts,
        lastFrameIndex = indexForRange?.frameCount?.minus(1),
    )
    val canSetEndFrame = canCommitEncoderTrackingEnd(
        readyPhase = tracking.phase == TrackingPhase.READY && !tracking.reanchoringStart,
        seedFrameIndex = tracking.seedFrameIndex,
        renderedFrameIndex = renderedForRange,
        requestedFrameIndex = display.requestedIndex,
        canMark = display.canMark,
        renderedPtsUs = display.renderedPtsUs,
        canonicalPtsUs = canonicalRenderedPts,
        lastFrameIndex = indexForRange?.frameCount?.minus(1),
    )
    val preTrimCanSetStart = preTrimRange != null && display.canMark &&
        renderedForRange != null && renderedForRange < preTrimRange.endFrameIndex &&
        renderedForRange != preTrimRange.startFrameIndex
    val preTrimCanSetEnd = preTrimRange != null && display.canMark &&
        renderedForRange != null && renderedForRange > preTrimRange.startFrameIndex &&
        renderedForRange != preTrimRange.endFrameIndex
    val currentTimeLabel = remember(indexForRange, display.requestedIndex) {
        indexForRange?.let { Formatting.usToClock(it.timeOf(display.requestedIndex)) } ?: "--"
    }
    val playheadOutsideActiveRange = (trimStepActive || tracking.phase == TrackingPhase.READY) &&
        activeTrimRange != null && !tracking.isBusy &&
        (display.requestedIndex < activeTrimRange.startFrameIndex || display.requestedIndex > activeTrimRange.endFrameIndex)
    val instruction = when {
        tracking.isBusy -> R.string.encoder_reference_processing
        tracking.phase == TrackingPhase.READY -> R.string.encoder_reference_ready
        manualAB -> if (draft.calibrationPointA == null) R.string.selector_touch_reference_a else R.string.selector_touch_reference_b
        selectingTarget -> R.string.encoder_reference_target_instruction
        // Initial overlay must not name a plate before a method is chosen.
        !chosen -> R.string.encoder_reference_method_title
        plate.isBusy -> R.string.encoder_reference_searching
        fourPointMode -> R.string.encoder_reference_four_points
        reviewing -> if (plate.proposal?.originalDetection == null && plate.proposal?.adjusted == false)
            R.string.encoder_reference_manual_hint else R.string.encoder_reference_review_hint
        else -> R.string.encoder_reference_tap
    }
    fun launchAbEnlargeCapture() {
        val sv = surface
        val pv = renderedView
        val m = baseMapper
        val frame = index
        val renderedIndex = display.renderedIndex
        val liveDraft = AppSession.encoderDraft.value
        val clickUri = AppSession.videoUri.value?.toString()
        val clickRenderedPts = display.renderedPtsUs
        val clickRequested = display.requestedIndex
        val clickCanMark = display.canMark
        val clickTiming = liveDraft?.timingDecision
        val clickLiveA = liveDraft?.calibrationPointA
        val clickLiveB = liveDraft?.calibrationPointB
        val clickSource = liveDraft?.source
        val clickDraftUri = liveDraft?.videoUri
        val clickGeoW = geometry?.width?.toDouble()
        val clickGeoH = geometry?.height?.toDouble()
        val clickCanonical = if (frame != null && renderedIndex != null) {
            try { frame.timeOf(renderedIndex) } catch (_: Exception) { null }
        } else null
        val clickSvW = sv?.width
        val clickSvH = sv?.height
        val clickPvW = pv?.width
        val clickPvH = pv?.height
        val clickSvOrigin = sv?.let { IntArray(2).also(it::getLocationInWindow) }
        val clickPvOrigin = pv?.let { IntArray(2).also(it::getLocationInWindow) }
        val clickGeneration = abSurfaceGeneration.intValue
        if (abCaptureJob?.isActive != true && abAnchor == null && sv != null && pv != null && m != null &&
            frame != null && renderedIndex != null && liveDraft != null &&
            geometry != null && clickTiming != null && clickRenderedPts != null &&
            clickGeoW != null && clickGeoH != null &&
            liveDraft.calibration == null &&
            clickCanMark && clickRequested == renderedIndex &&
            clickRenderedPts == clickCanonical &&
            viewModel.plateDetectionState.value.phase == PlateDetectionPhase.MANUAL
        ) {
            val clickSession = liveDraft.sessionKey
            val clickAnchor = AbEditorAnchor(
                sessionKey = clickSession,
                videoUri = clickUri,
                renderedIndex = renderedIndex,
                renderedPtsUs = clickRenderedPts,
                videoWidth = clickGeoW,
                videoHeight = clickGeoH,
                liveA = clickLiveA,
                liveB = clickLiveB,
                requestedIndex = clickRequested,
                timing = clickTiming,
                source = clickSource,
            )
            abAnchor = clickAnchor
            abBusy = true
            abCaptureJob = scope.launch {
                try {
                    val hasFrameClock = coroutineContext[MonotonicFrameClock] != null
                    if (hasFrameClock) {
                        withFrameNanos { }
                        withFrameNanos { }
                    }
                    fun surfacesPinned(): Boolean =
                        hasFrameClock &&
                        sv.width == clickSvW && sv.height == clickSvH &&
                        pv.width == clickPvW && pv.height == clickPvH &&
                        sv.holder.surface.isValid &&
                        abSurfaceGeneration.intValue == clickGeneration &&
                        clickSvOrigin != null &&
                        IntArray(2).also(sv::getLocationInWindow).contentEquals(clickSvOrigin) &&
                        clickPvOrigin != null &&
                        IntArray(2).also(pv::getLocationInWindow).contentEquals(clickPvOrigin) &&
                        abAnchor == clickAnchor
                    val snapshot = if (surfacesPinned()) capturePlateSnapshot(sv, pv, m) else null
                    val live = viewModel.plateDetectionState.value
                    val nowDraft = AppSession.encoderDraft.value
                    val nowDisplay = viewModel.displayState.value
                    val nowUri = AppSession.videoUri.value?.toString()
                    val nowFrame = AppSession.frameIndex.value
                    val nowGeo = nowFrame?.let {
                        try {
                            VideoPresentationGeometry.fromEncoded(it.width, it.height, it.rotationDegrees)
                        } catch (_: Exception) { null }
                    }
                    val nowCanonical = if (nowFrame != null) {
                        try { nowFrame.timeOf(renderedIndex) } catch (_: Exception) { null }
                    } else null
                    if (snapshot != null && surfacesPinned() &&
                        live.phase == PlateDetectionPhase.MANUAL &&
                        nowDraft?.sessionKey == clickSession &&
                        nowDraft?.calibration == null &&
                        nowDraft?.timingDecision == clickTiming &&
                        nowDraft?.calibrationPointA == clickLiveA &&
                        nowDraft?.calibrationPointB == clickLiveB &&
                        nowDraft?.source == clickSource &&
                        nowDraft?.videoUri == clickDraftUri &&
                        nowUri == clickUri &&
                        nowDisplay.renderedIndex == renderedIndex &&
                        nowDisplay.renderedPtsUs == clickRenderedPts &&
                        nowDisplay.requestedIndex == clickRequested &&
                        nowDisplay.canMark &&
                        nowGeo?.width?.toDouble() == clickGeoW &&
                        nowGeo?.height?.toDouble() == clickGeoH &&
                        nowCanonical == clickRenderedPts &&
                        life.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                    ) {
                        abAnchor = clickAnchor
                        abBitmap = snapshot
                    } else {
                        snapshot?.recycle()
                        abAnchor = null
                        if (life.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) abFailure = true
                    }
                } finally {
                    if (abCaptureJob === coroutineContext[Job]) {
                        abCaptureJob = null
                        abBusy = false
                    }
                }
            }
        } else if (abCaptureJob?.isActive != true &&
            life.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        ) {
            abFailure = true
        }
    }
    LaunchedEffect(pendingAbEnlargeAfterZoomReset, fitZoomState.zoom) {
        if (pendingAbEnlargeAfterZoomReset && fitZoomState.zoom == MIN_CROP_ZOOM) {
            pendingAbEnlargeAfterZoomReset = false
            withFrameNanos { }
            launchAbEnlargeCapture()
        }
    }
    val headerTitleRes = when {
        tracking.isBusy -> R.string.encoder_reference_processing
        tracking.phase == TrackingPhase.READY -> R.string.encoder_reference_step_ready_title
        trimStepActive -> R.string.encoder_reference_step_trim_title
        else -> R.string.encoder_reference_step_calibrate_title
    }
    val headerStepTotal = 2
    val headerStepNumber = if (trimStepActive) 1 else 2
    val headerStepLabel = stringResource(
        R.string.selector_encoder_progress,
        headerStepNumber,
        headerStepTotal,
        stringResource(headerTitleRes),
    )
    val showMoreOptionsAction = chosen && !plate.isBusy && !tracking.isBusy && !fourPointMode &&
        (reviewing || plate.acceptsAssistedTap || manualAB || tracking.phase == TrackingPhase.READY)
    val handleBack: () -> Unit = {
        viewModel.pausePlayback()
        when {
            !tracking.isBusy && preTrimRange != null && !chosen && trimStepCompleted -> {
                trimStepCompleted = false
            }
            !tracking.isBusy && preTrimRange != null && chosen && draft.calibration == null &&
                plate.phase in setOf(
                    PlateDetectionPhase.ASSISTED_REQUIRED,
                    PlateDetectionPhase.ASSISTED_FAILED,
                    PlateDetectionPhase.REVIEW,
                    PlateDetectionPhase.MANUAL,
                ) -> {
                pendingAutoDetectPlate = false
                fourPointMode = false
                fourPoints = emptyList()
                fourPointDegenerate = false
                reviewFineOpen = false
                chosen = false
                trimStepCompleted = false
                viewModel.resetPlateDetectionAutomation()
            }
            else -> onBack()
        }
    }
    Scaffold { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val wide = maxWidth > maxHeight || maxWidth >= 840.dp
            val paneWidth = (maxWidth * 0.42f).coerceIn(192.dp, 400.dp)
            // Keep the video dominant (~70-78%) across trim, plate tap, review, READY and
            // live tracking preview; expand only when fine controls or A-B manual form are open.
            val paneHeight = when {
                tracking.isBusy -> (maxHeight * 0.22f).coerceIn(156.dp, 204.dp)
                trimStepActive -> (maxHeight * 0.30f).coerceIn(228.dp, 268.dp)
                tracking.phase == TrackingPhase.READY && trackingRange != null && !effectiveReadyTrimExpanded ->
                    (maxHeight * 0.29f).coerceIn(208.dp, 248.dp)
                tracking.phase == TrackingPhase.READY && trackingRange != null ->
                    (maxHeight * 0.40f).coerceIn(272.dp, 326.dp)
                fourPointMode -> (maxHeight * 0.26f).coerceIn(196.dp, 236.dp)
                plate.isBusy && !plate.confirming -> (maxHeight * 0.26f).coerceIn(196.dp, 236.dp)
                reviewing && !reviewFineOpen -> (maxHeight * 0.29f).coerceIn(216.dp, 260.dp)
                plate.acceptsAssistedTap -> (maxHeight * 0.26f).coerceIn(196.dp, 236.dp)
                !chosen -> (maxHeight * 0.34f).coerceIn(244.dp, 288.dp)
                reviewFineOpen || manualAB || moments -> maxHeight * 0.45f
                else -> (maxHeight * 0.34f).coerceAtMost(268.dp)
            }
            val proposalVisible = baseMapper?.let { m ->
                plate.proposal?.let {
                    m.isPlateEllipseVisible(it.center, it.diameterPx, it.minorAxisPx, it.angleRadians)
                }
            } == true
            val canConfirmNow = plate.canConfirm && editable && proposalVisible
            val canAcceptUnadjustedNow = editable && !plate.canConfirm && proposalVisible &&
                plate.phase == PlateDetectionPhase.REVIEW && !plate.confirming &&
                plate.proposal?.let { it.isWithinPresentationBounds && it.requiresAdjustment && !it.adjusted } == true
            val canEditConfirmedPlateNow = draft.calibration != null && !reviewing &&
                plate.phase == PlateDetectionPhase.DETECTED && plate.proposal != null
            val openPlatePrecisionEditor: () -> Unit = {
                val sv = surface
                val pv = renderedView
                val m = baseMapper
                val anchored = viewModel.plateDetectionState.value.proposal
                if (fitZoomState.zoom == MIN_CROP_ZOOM && captureJob?.isActive != true &&
                    sv != null && pv != null && m != null && anchored != null
                ) {
                    captureJob = scope.launch {
                        try {
                            val snapshot = capturePlateSnapshot(sv, pv, m)
                            val live = viewModel.plateDetectionState.value
                            if (live.phase == PlateDetectionPhase.REVIEW && live.proposal?.requestIdentity == anchored.requestIdentity &&
                                live.proposal?.generation == anchored.generation && viewModel.displayState.value.canMark &&
                                life.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                            ) {
                                if (snapshot != null) { precisionProposal = live.proposal; precisionBitmap = snapshot }
                                else precisionFailure = true
                            } else snapshot?.recycle()
                        } finally { captureJob = null }
                    }
                }
            }
            val openAbPrecisionEditor: () -> Unit = {
                if (fitZoomState.zoom != MIN_CROP_ZOOM) {
                    fitZoomState = CropViewportState()
                    pendingAbEnlargeAfterZoomReset = true
                } else {
                    launchAbEnlargeCapture()
                }
            }
            val pane: @Composable (Modifier) -> Unit = { modifier ->
                EncoderReferencePane(
                    modifier = modifier,
                    smallReference = smallReference,
                    draft = draft, plate = plate, tracking = tracking,
                    chosen = chosen, editable = editable,
                    canConfirm = canConfirmNow,
                    onChoose = {
                        viewModel.jumpToPreCalibrationStartIfNeeded()
                        chosen = true
                        viewModel.requestPlateTap()
                    },
                    onConfirm = {
                        fitZoomState = CropViewportState()
                        // Step 1 already let the user trim start/end, so confirming the plate
                        // launches tracking directly over that range without a redundant stop.
                        viewModel.confirmPlateProposal(autoStartTracking = true, trackPlate = true)
                    },
                    onConfirmScaleOnly = {
                        fitZoomState = CropViewportState()
                        viewModel.confirmPlateProposal(autoStartTracking = false, trackPlate = false)
                    },
                    canAcceptUnadjusted = canAcceptUnadjustedNow,
                    onAcceptUnadjusted = {
                        fitZoomState = CropViewportState()
                        // Same as onConfirm: launch tracking directly over the trimmed range.
                        viewModel.acceptUnadjustedPlateProposal(autoStartTracking = true, trackPlate = true)
                    },
                    showScaleOnlyAction = true,
                    fourPointMode = fourPointMode,
                    fourPointCount = fourPoints.size,
                    fourPointDegenerate = fourPointDegenerate,
                    onToggleFourPoints = {
                        fourPointMode = !fourPointMode
                        fourPoints = emptyList()
                        fourPointDegenerate = false
                    },
                    canEditConfirmedPlate = canEditConfirmedPlateNow,
                    onEditPlate = {
                        fourPointMode = false
                        fourPoints = emptyList()
                        viewModel.reopenPlateProposalForEdit()
                    },
                    onEllipseGeometry = viewModel::updatePlateEllipse,
                    onDiameter = viewModel::setSessionPlateDiameterCm,
                    onAuto = viewModel::detectPlateAutomatically,
                    onManual = {
                        fourPointMode = false
                        fourPoints = emptyList()
                        viewModel.startManualPlateCircle()
                    },
                    onRetry = {
                        fourPointMode = false
                        fourPoints = emptyList()
                        viewModel.requestPlateTap()
                    },
                    onOtherReference = {
                        fourPointMode = false
                        fourPoints = emptyList()
                        viewModel.jumpToPreCalibrationStartIfNeeded()
                        chosen = true
                        viewModel.useManualEncoderSelection()
                    },
                    onGeometry = viewModel::updatePlateProposal,
                    onEnlargeAb = openAbPrecisionEditor,
                    abEnlargeReady = editable &&
                        surface != null && renderedView != null && baseMapper != null &&
                        geometry != null && index != null && display.renderedIndex != null,
                    abBusy = abBusy,
                    onEnlarge = openPlatePrecisionEditor,
                    onStart = viewModel::startTracking,
                    onCancel = viewModel::resetTracking,
                    trimStepActive = trimStepActive,
                    onContinueFromTrim = {
                        viewModel.jumpToPreCalibrationStartIfNeeded()
                        trimStepCompleted = true
                        // Barbell exercises almost always calibrate with an Olympic plate: jump
                        // straight into Step 2 with a quick silent auto-detect (falling back
                        // cleanly to "Tap the plate" if ambiguous/not found).
                        if (draft.setup.exercise != EncoderExercise.PULL_UP) {
                            chosen = true
                            pendingAutoDetectPlate = true
                        }
                    },
                    onBackToTrim = if (preTrimRange != null) {
                        {
                            pendingAutoDetectPlate = false
                            fourPointMode = false
                            fourPoints = emptyList()
                            reviewFineOpen = false
                            chosen = false
                            trimStepCompleted = false
                            viewModel.resetPlateDetectionAutomation()
                        }
                    } else null,
                    preTrimRange = preTrimRange,
                    preTrimCanSetStart = preTrimCanSetStart,
                    preTrimCanSetEnd = preTrimCanSetEnd,
                    onPreTrimSetStart = { viewModel.setPreCalibrationStartFrame() },
                    onPreTrimSetEnd = { viewModel.setPreCalibrationEndFrame() },
                    onPreTrimClear = viewModel::clearPreCalibrationTrim,
                    trackingRange = trackingRange,
                    readyTrimExpanded = effectiveReadyTrimExpanded,
                    onToggleReadyTrim = { readyTrimExpanded = !readyTrimExpanded },
                    canSetStartFrame = canSetStartFrame,
                    canSetEndFrame = canSetEndFrame,
                    onSetStartFrame = viewModel::reanchorTrackingStartAtCurrentFrame,
                    onSetEndFrame = viewModel::setTrackingEndFrame,
                    onClearEndFrame = viewModel::clearTrackingEndFrame,
                    onCancelManualStartTap = viewModel::cancelManualStartReanchor,
                    onJumpToFrame = viewModel::jumpToFrame,
                    currentTimeLabel = currentTimeLabel,
                    showStepHeading = false,
                    stepAccessibilityDescription = headerStepLabel,
                    compactCalibrationChrome = true,
                    fineExpanded = reviewFineOpen,
                    onFineExpandedChange = { reviewFineOpen = it },
                    wrapContentHeight = !wide && trimStepActive,
                    onMoment = {
                        if (reviewing) viewModel.requestPlateTap()
                        else if (draft.calibration != null) {
                            // Preserve the chosen scale method: MANUAL stays manual,
                            // plate stays plate. Both clear the confirmed scale and
                            // tracking via existing callbacks; no new capability and
                            // no bypass of confirmed-frame/reset guards.
                            if (plate.phase == PlateDetectionPhase.MANUAL) viewModel.useManualEncoderSelection()
                            else viewModel.requestPlateTap()
                        }
                        moments = !moments
                    },
                    showMoments = moments,
                    trimTimeline = { range, allowDragStart, allowDragEnd ->
                        val activeIndex = index
                        if (activeIndex != null) {
                            val timeline = remember(activeIndex) { PtsTimelineMapper(activeIndex.frameTimesUs) }
                            val timelineEnabled = !plate.isBusy && !tracking.isBusy && !tracking.reanchoringStart
                            EncoderTrimTimeline(
                                mapper = timeline,
                                selectedIndex = display.requestedIndex,
                                startFrameIndex = range.startFrameIndex,
                                endFrameIndex = range.endFrameIndex,
                                enabled = timelineEnabled,
                                allowDragStart = allowDragStart,
                                allowDragEnd = allowDragEnd,
                                onScrubStart = viewModel::beginScrubbing,
                                onScrubToFrame = viewModel::scrubToFrame,
                                onScrubEnd = viewModel::endScrubbing,
                                onDragStartFrame = { frame -> viewModel.setPreCalibrationStartFrame(frame) },
                                onDragEndFrame = { frame ->
                                    if (tracking.phase == TrackingPhase.READY) {
                                        viewModel.setTrackingEndFrameAt(frame)
                                    } else {
                                        viewModel.setPreCalibrationEndFrame(frame)
                                    }
                                },
                                selectedTimeLabel = currentTimeLabel,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    },
                    temporalControls = {
                        val activeIndex = index
                        if (activeIndex != null) {
                            val timeline = remember(activeIndex) { PtsTimelineMapper(activeIndex.frameTimesUs) }
                            SportsTimeline(
                                mapper = timeline, selectedIndex = display.requestedIndex,
                                selectedTimeLabel = currentTimeLabel,
                                enabled = !plate.isBusy && !tracking.isBusy,
                                onPreviewFrame = {}, onScrubStart = viewModel::beginScrubbing,
                                onScrubToFrame = viewModel::scrubToFrame, onScrubEnd = viewModel::endScrubbing,
                                markers = emptyList(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            VideoTransportControls(
                                isPlaying = display.isPlaying, enabled = !plate.isBusy && !tracking.isBusy,
                                onPreviousFrame = { viewModel.stepFrames(-1) }, onTogglePlayback = viewModel::togglePlayback,
                                onNextFrame = { viewModel.stepFrames(1) },
                            )
                        }
                    },
                    manualControls = {
                        ManualEncoderCalibration(draft, stringResource(R.string.encoder_reference_other), viewModel::confirmManualEncoderCalibration)
                    },
                )
            }
            val video: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier) {
                    // Shared source row sits below the viewport, never over the
                    // video; the viewport keeps its size callback and FIT render.
                    Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black).clipToBounds().onSizeChanged { viewport = it }.testTag("reference-video")) {
                    JumpFitZoomGestureArena(
                        mapperProvider = { mapper },
                        interactionKey = liveVideoUri,
                        enabled = fitZoomControlsEnabled,
                        onGesture = { centroid, zoomChange, panDx, panDy ->
                            applyFitZoomGesture(centroid, zoomChange, panDx, panDy)
                        },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        AndroidView(
                            factory = { context ->
                                PlayerView(context).apply {
                                    useController = false
                                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                                    setKeepContentOnPlayerReset(true)
                                    tag = findViewById<View>(Media3UiR.id.exo_content_frame)
                                    this.player = player
                                    val pv = this
                                    renderedView = pv
                                    (videoSurfaceView as? SurfaceView)?.let { sv ->
                                        surface = sv
                                        sv.holder.addCallback(object : SurfaceHolder.Callback {
                                            override fun surfaceCreated(holder: SurfaceHolder) { abSurfaceGeneration.intValue++; pv.post { viewModel.refreshCurrentFrame() } }
                                            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) { abSurfaceGeneration.intValue++ }
                                            override fun surfaceDestroyed(holder: SurfaceHolder) { abSurfaceGeneration.intValue++ }
                                        })
                                    }
                                }
                            },
                            update = { pv ->
                                val contentFrame = (pv.tag as? View)
                                    ?: pv.findViewById<View>(Media3UiR.id.exo_content_frame)?.also { pv.tag = it }
                                val translation = mapper?.contentTranslation
                                val desiredScale = mapper?.nativeScale?.toFloat() ?: 1f
                                val desiredTx = translation?.x?.toFloat() ?: 0f
                                val desiredTy = translation?.y?.toFloat() ?: 0f
                                contentFrame?.apply {
                                    if (scaleX != desiredScale) scaleX = desiredScale
                                    if (scaleY != desiredScale) scaleY = desiredScale
                                    if (translationX != desiredTx) translationX = desiredTx
                                    if (translationY != desiredTy) translationY = desiredTy
                                }
                                if (pv.player !== player) { pv.player = player; pv.post { viewModel.refreshCurrentFrame() } }
                            },
                            onRelease = { pv -> pv.player = null; surface = null; renderedView = null },
                            modifier = Modifier.fillMaxSize(),
                        )
                        mapper?.let { m ->
                            processingPreview?.let { preview ->
                                val image = remember(preview.bitmap) { preview.bitmap.asImageBitmap() }
                                Canvas(Modifier.fillMaxSize().testTag("tracking-preview")) {
                                    drawImage(image,
                                        dstOffset = IntOffset(m.contentRect.left.roundToInt(), m.contentRect.top.roundToInt()),
                                        dstSize = IntSize(m.contentRect.width.roundToInt(), m.contentRect.height.roundToInt()),
                                    )
                                }
                            }
                            if (fourPointMode) {
                                PlateFourPointOverlay(
                                    mapper = m,
                                    points = fourPoints,
                                    enabled = editable,
                                    onTapPoint = { pt ->
                                        val next = fourPoints + pt
                                        if (next.size < 4) {
                                            fourPoints = next
                                            fourPointDegenerate = false
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        } else {
                                            val ok = viewModel.applyPlateBoundaryPoints(next)
                                            if (ok) {
                                                fourPointMode = false
                                                fourPoints = emptyList()
                                                fourPointDegenerate = false
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            } else {
                                                fourPoints = emptyList()
                                                fourPointDegenerate = true
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else if (reviewing) plate.proposal?.let { proposal ->
                                PlateCalibrationOverlay(
                                    mapper = m,
                                    proposal = proposal,
                                    onGeometryChanged = viewModel::updatePlateProposal,
                                    interactive = editable,
                                    modifier = Modifier.fillMaxSize(),
                                    onEllipseChanged = viewModel::updatePlateEllipse,
                                    onEllipseRotatedChanged = viewModel::updatePlateEllipse,
                                )
                            }
                            if (!reviewing && !fourPointMode) TrackingOverlay(
                                mapper = m,
                                current = current,
                                recent = if (tracking.phase == TrackingPhase.PROCESSING) tracking.results.takeLast(45) else emptyList(),
                                trackingPhase = tracking.phase,
                                showStatusLabel = false, // The reference pane already describes each phase.
                                // Once scale is confirmed the reference oval would compete with the
                                // followed ROI: hide it and keep the ROI primary. Scale geometry
                                // stays in the draft/technical details; no data change.
                                plateDetection = if (draft.calibration != null) null else plate.detection,
                                selectionEnabled = editable && chosen && (plate.acceptsAssistedTap || selectingTarget),
                                onTargetSelected = if (selectingTarget) viewModel::selectTrackingTarget else viewModel::detectPlateNear,
                                modifier = Modifier.fillMaxSize(),
                                trackedPerspective = if (tracking.targetsPlate) draft.calibration?.perspective else null,
                            )
                            if (manualAB) MetricCalibrationOverlay(
                                mapper = m,
                                pointA = draft.calibrationPointA,
                                pointB = draft.calibrationPointB,
                                enabled = editable,
                                onPoint = { viewModel.markCalibrationPoint(it) },
                                modifier = Modifier.fillMaxSize(),
                                encoderEmphasis = true,
                                contentLabel = stringResource(R.string.encoder_reference_ab_overlay_description),
                                onMovePoint = viewModel::moveCalibrationPoint,
                                precisionReticles = true,
                            )
                        }
                    }
                    // Only show playback transport over the video while the user is actively
                    // trimming (Step 1, or when they explicitly expand "Adjust trim" in READY).
                    // Never show Play on collapsed READY, where it invites scrubbing an unanalyzed ROI.
                    val showFloatingVideoTransport = index != null && !loading &&
                        !plate.isBusy && !tracking.isBusy && !tracking.reanchoringStart &&
                        precisionBitmap == null && abBitmap == null &&
                        !reviewing && !fourPointMode && !manualAB &&
                        !tracking.awaitingManualStartTap &&
                        (trimStepActive || (tracking.phase == TrackingPhase.READY && effectiveReadyTrimExpanded))
                    if (precisionBitmap == null && abBitmap == null) {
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
                                ImmersiveBackButton(onClick = handleBack)
                                Surface(
                                    shape = CircleShape,
                                    color = Color(0xFF141916).copy(alpha = 0.78f),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.20f)),
                                ) {
                                    Text(
                                        text = "$headerStepNumber/$headerStepTotal",
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    )
                                }
                                if (showMoreOptionsAction) {
                                    Surface(
                                        onClick = { showMoreOptionsSheet = true },
                                        shape = CircleShape,
                                        color = Color(0xFF141916).copy(alpha = 0.84f),
                                        contentColor = Color.White,
                                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("reference-more-options"),
                                    ) {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            MoreOptionsDotsIcon(
                                                contentDescription = stringResource(R.string.encoder_reference_more_options),
                                            )
                                        }
                                    }
                                }
                            }
                            if (showFloatingVideoTransport) {
                                FloatingPlaybackSpeedDial(
                                    speed = playbackSpeed,
                                    enabled = !plate.isBusy && !tracking.isBusy && !tracking.reanchoringStart,
                                    onSelectSpeed = viewModel::setPlaybackSpeed,
                                    tag = "encoder-playback-speed",
                                )
                            }
                            if (playheadOutsideActiveRange && !loading) {
                                Surface(
                                    color = Color.Black.copy(alpha = 0.76f),
                                    shape = CircleShape,
                                    modifier = Modifier.testTag("reference-outside-range-badge"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Box(
                                            Modifier
                                                .size(7.dp)
                                                .background(OpenJumpTheme.colors.warning, CircleShape),
                                        )
                                        Text(
                                            text = stringResource(R.string.encoder_reference_outside_range),
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (index != null && liveVideoUri != null && !loading && !tracking.isBusy &&
                        precisionBitmap == null && abBitmap == null
                    ) {
                        val viewportWidthDp = with(LocalDensity.current) { viewport.width.toDp() }
                        val verticalZoom = viewportWidthDp > 0.dp && viewportWidthDp < 360.dp
                        AngleSourceZoomControls(
                            zoom = fitZoomState.zoom,
                            enabled = fitZoomControlsEnabled,
                            resetEnabled = fitZoomState.zoom != MIN_CROP_ZOOM ||
                                fitZoomState.alignment != CropAlignment.Centered,
                            onZoomOut = { stepFitZoom(-JUMP_FIT_ZOOM_STEP) },
                            onZoomIn = { stepFitZoom(JUMP_FIT_ZOOM_STEP) },
                            onReset = { fitZoomState = CropViewportState() },
                            vertical = verticalZoom,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(Spacing.sm)
                                .zIndex(2f)
                                .testTag(JUMP_FIT_ZOOM_OVERLAY_TAG),
                        )
                    }
                    if (loading && !preparingFirstRecording) CircularProgressIndicator(Modifier.align(Alignment.Center))
                    VideoPreparationOverlay(active = preparingFirstRecording, delayMillis = preparationFeedbackDelayMs)
                    // El aviso se mantiene dentro del área visible del vídeo a 1x: el
                    // contentRect del baseMapper marca el cuadro base, así no se sale
                    // fuera de pantalla al hacer zoom. Ver F-017.
                    val contentLeftDp = with(LocalDensity.current) {
                        (baseMapper?.contentRect?.left ?: 0.0).toFloat().toDp()
                    }
                    val contentWidthDp = with(LocalDensity.current) {
                        (baseMapper?.contentRect?.width ?: 0.0).toFloat().toDp()
                    }
                    val inVideoInset = baseMapper != null && contentWidthDp > Spacing.xxl
                    Column(
                        Modifier.align(Alignment.BottomStart)
                            .padding(
                                start = if (inVideoInset) contentLeftDp + Spacing.sm else Spacing.sm,
                                end = Spacing.sm,
                                bottom = Spacing.sm,
                            )
                            .then(
                                if (inVideoInset) Modifier.widthIn(max = contentWidthDp - Spacing.md)
                                else Modifier,
                            ),
                    ) {
                        error?.let { Text(it, color = Color.White, modifier = Modifier.background(Color.Black.copy(alpha = 0.8f)).padding(Spacing.sm)) }
                        if (index != null && !loading && tracking.phase == TrackingPhase.READY && tracking.awaitingManualStartTap) {
                            Text(
                                text = stringResource(
                                    if (tracking.targetsPlate) R.string.encoder_reference_range_tap_plate_start
                                    else R.string.encoder_reference_range_tap_target_start,
                                    currentTimeLabel,
                                ),
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier
                                    .background(Color.Black.copy(alpha = 0.84f), ShapeTokens.small)
                                    .padding(horizontal = Spacing.md, vertical = Spacing.sm)
                                    .semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        } else if (index != null && !loading && chosen &&
                            tracking.phase != TrackingPhase.READY &&
                            !reviewing && !plate.acceptsAssistedTap && !tracking.isBusy
                        ) Text(
                            stringResource(instruction),
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.background(Color.Black.copy(alpha = 0.8f), ShapeTokens.small)
                                .padding(Spacing.md).semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    if (showFloatingVideoTransport) {
                        FloatingVideoTransportOverlay(
                            isPlaying = display.isPlaying,
                            enabled = !plate.isBusy && !tracking.isBusy && !tracking.reanchoringStart,
                            onPreviousFrame = { viewModel.stepFrames(-1) },
                            onTogglePlayback = viewModel::togglePlayback,
                            onNextFrame = { viewModel.stepFrames(1) },
                            fps = index?.detectedFps?.takeIf { it > 0 }?.toDouble(),
                            onStepFrames = viewModel::stepFrames,
                            jumpPrecision = true,
                            containerTag = "reference-video-transport",
                            playTag = "reference-video-play",
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = Spacing.sm)
                                .zIndex(2f),
                        )
                        Surface(
                            color = Color.Black.copy(alpha = 0.72f),
                            shape = CircleShape,
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(Spacing.sm)
                                .zIndex(2f)
                                .testTag("reference-video-time"),
                        ) {
                            Text(
                                text = currentTimeLabel,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (playheadOutsideActiveRange) OpenJumpTheme.colors.warning else Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                    }
                }
            }
            if (wide) Row(Modifier.fillMaxSize()) {
                video(Modifier.weight(1f).fillMaxHeight())
                pane(Modifier.width(paneWidth).fillMaxHeight())
            } else Column(Modifier.fillMaxSize()) {
                video(Modifier.weight(1f).fillMaxWidth())
                pane(
                    Modifier
                        .fillMaxWidth()
                        .then(if (trimStepActive) Modifier.heightIn(max = paneHeight) else Modifier.height(paneHeight)),
                )
            }
            if (showMoreOptionsSheet && showMoreOptionsAction) {
                ModalBottomSheet(
                    onDismissRequest = { showMoreOptionsSheet = false },
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(bottom = Spacing.lg)
                            .testTag("reference-more-options-sheet"),
                    ) {
                        Text(
                            text = stringResource(R.string.encoder_reference_more_options),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.sm),
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        if (reviewing) {
                            ReferenceSheetOption(
                                label = stringResource(R.string.encoder_reference_enlarge),
                                enabled = editable,
                                onClick = { showMoreOptionsSheet = false; openPlatePrecisionEditor() },
                            )
                            if (canConfirmNow) {
                                ReferenceSheetOption(
                                    label = stringResource(R.string.encoder_reference_scale_only_pick_point),
                                    enabled = editable,
                                    testTag = "reference-scale-only",
                                    onClick = {
                                        showMoreOptionsSheet = false
                                        fitZoomState = CropViewportState()
                                        viewModel.confirmPlateProposal(autoStartTracking = false, trackPlate = false)
                                    },
                                )
                            }
                            ReferenceSheetOption(
                                label = stringResource(R.string.encoder_reference_retry),
                                enabled = editable,
                                onClick = {
                                    showMoreOptionsSheet = false
                                    fourPointMode = false
                                    fourPoints = emptyList()
                                    reviewFineOpen = false
                                    viewModel.requestPlateTap()
                                },
                            )
                            ReferenceSheetOption(
                                label = stringResource(R.string.encoder_reference_other),
                                enabled = editable,
                                onClick = {
                                    showMoreOptionsSheet = false
                                    fourPointMode = false
                                    fourPoints = emptyList()
                                    reviewFineOpen = false
                                    viewModel.useManualEncoderSelection()
                                },
                            )
                        }
                        if (plate.acceptsAssistedTap) {
                            ReferenceSheetOption(
                                label = stringResource(R.string.encoder_reference_manual),
                                enabled = editable,
                                onClick = {
                                    showMoreOptionsSheet = false
                                    fourPointMode = false
                                    fourPoints = emptyList()
                                    viewModel.startManualPlateCircle()
                                },
                            )
                            ReferenceSheetOption(
                                label = stringResource(R.string.encoder_reference_other),
                                enabled = editable,
                                onClick = {
                                    showMoreOptionsSheet = false
                                    fourPointMode = false
                                    fourPoints = emptyList()
                                    viewModel.useManualEncoderSelection()
                                },
                            )
                        }
                        if (manualAB) {
                            ReferenceSheetOption(
                                label = stringResource(R.string.encoder_reference_enlarge),
                                enabled = editable && !abBusy,
                                onClick = { showMoreOptionsSheet = false; openAbPrecisionEditor() },
                            )
                            ReferenceSheetOption(
                                label = stringResource(R.string.encoder_reference_method_plate),
                                enabled = editable,
                                onClick = {
                                    showMoreOptionsSheet = false
                                    viewModel.requestPlateTap()
                                },
                            )
                        }
                        if (tracking.phase == TrackingPhase.READY) {
                            if (canEditConfirmedPlateNow) {
                                ReferenceSheetOption(
                                    label = stringResource(R.string.encoder_reference_edit_ellipse),
                                    enabled = editable && !tracking.reanchoringStart,
                                    onClick = {
                                        showMoreOptionsSheet = false
                                        fourPointMode = false
                                        fourPoints = emptyList()
                                        viewModel.reopenPlateProposalForEdit()
                                    },
                                )
                            }
                            ReferenceSheetOption(
                                label = stringResource(R.string.encoder_reference_moment),
                                enabled = editable,
                                onClick = {
                                    showMoreOptionsSheet = false
                                    if (plate.phase == PlateDetectionPhase.MANUAL) viewModel.useManualEncoderSelection()
                                    else viewModel.requestPlateTap()
                                    moments = true
                                },
                            )
                        }
                        if (preTrimRange != null && draft.calibration == null) {
                            ReferenceSheetOption(
                                label = stringResource(R.string.encoder_reference_trim_adjust),
                                enabled = editable,
                                onClick = {
                                    showMoreOptionsSheet = false
                                    pendingAutoDetectPlate = false
                                    fourPointMode = false
                                    fourPoints = emptyList()
                                    reviewFineOpen = false
                                    chosen = false
                                    trimStepCompleted = false
                                    viewModel.resetPlateDetectionAutomation()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
    // A/B enlarge dialog: works from empty, A-only and A+B. Cancel (top-bar or
    // dialog dismiss) drops the local copy; only Volver publishes, and only via
    // the existing mark/reset callbacks below. Never confirms scale, never
    // touches the distance input, never writes Room. Reuses the honest
    // precision-unavailable dialog on drift/failure (tiny justified reuse of the
    // plate path's failure copy; the plate editor behavior itself is untouched).
    val abShot = abBitmap
    val abAnchored = abAnchor
    if (abShot != null && abAnchored != null) EncoderAbPrecisionEditor(
        bitmap = abShot,
        anchor = abAnchored,
        initialA = draft.calibrationPointA,
        initialB = draft.calibrationPointB,
        onDismiss = { abBitmap = null; abAnchor = null },
        onReturn = { a, b ->
            val live = viewModel.plateDetectionState.value
            val nowDraft = AppSession.encoderDraft.value
            val nowDisplay = viewModel.displayState.value
            val nowFrame = AppSession.frameIndex.value
            val nowGeo = nowFrame?.let {
                try { VideoPresentationGeometry.fromEncoded(it.width, it.height, it.rotationDegrees) } catch (_: Exception) { null }
            }
            val nowCanonical = if (nowFrame != null) {
                try { nowFrame.timeOf(abAnchored.renderedIndex) } catch (_: Exception) { null }
            } else null
            // Never clear a confirmed scale: calibration must still be null,
            // and every pinned immutable (URI/source/index/actual PTS/timing/
            // pair/geometry) must still match. Drift rejects honestly.
            val stillAnchored = isAbAnchorStillValid(
                anchor = abAnchored,
                sessionKey = nowDraft?.sessionKey,
                timing = nowDraft?.timingDecision,
                calibrationPresent = nowDraft?.calibration != null,
                liveA = nowDraft?.calibrationPointA,
                liveB = nowDraft?.calibrationPointB,
                videoUri = AppSession.videoUri.value?.toString(),
                source = nowDraft?.source,
                renderedIndex = nowDisplay.renderedIndex,
                renderedPtsUs = nowDisplay.renderedPtsUs,
                requestedIndex = nowDisplay.requestedIndex,
                canMark = nowDisplay.canMark,
                phaseIsManual = live.phase == PlateDetectionPhase.MANUAL,
                videoWidth = nowGeo?.width?.toDouble(),
                videoHeight = nowGeo?.height?.toDouble(),
                canonicalPtsUs = nowCanonical,
            )
            abBitmap = null
            abAnchor = null
            if (!stillAnchored || !life.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                abFailure = true
            } else {
                val plan = planAbPublish(nowDraft?.calibrationPointA, nowDraft?.calibrationPointB, a, b)
                if (plan.resetFirst) viewModel.useManualEncoderSelection()
                for (point in plan.marks) {
                    if (!viewModel.markCalibrationPoint(point)) {
                        abFailure = true
                        break
                    }
                }
            }
        },
    )
    val snapshot = precisionBitmap
    val anchored = precisionProposal
    if (snapshot != null && anchored != null) PlateReferencePrecisionEditor(
        snapshot, anchored,
        onDismiss = { precisionBitmap = null; precisionProposal = null },
        onApply = { center, diameter ->
            val live = viewModel.plateDetectionState.value.proposal
            if (live?.requestIdentity == anchored.requestIdentity && live?.generation == anchored.generation) {
                viewModel.updatePlateProposal(center, diameter)
            }
        },
        onApplyEllipse = { center, major, minor ->
            val live = viewModel.plateDetectionState.value.proposal
            if (live?.requestIdentity == anchored.requestIdentity && live?.generation == anchored.generation) {
                viewModel.updatePlateEllipse(center, major, minor)
            }
        },
        onApplyEllipseRotated = { center, major, minor, angle ->
            val live = viewModel.plateDetectionState.value.proposal
            if (live?.requestIdentity == anchored.requestIdentity && live?.generation == anchored.generation) {
                viewModel.updatePlateEllipse(center, major, minor, angle)
            }
        },
    )
    if (abFailure) AlertDialog(
        onDismissRequest = { abFailure = false },
        title = { Text(stringResource(R.string.encoder_reference_enlarge)) },
        text = { Text(stringResource(R.string.encoder_reference_ab_unavailable)) },
        confirmButton = { TextButton(onClick = { abFailure = false }) { Text(stringResource(R.string.common_back)) } },
    )
    if (precisionFailure) AlertDialog(
        onDismissRequest = { precisionFailure = false },
        title = { Text(stringResource(R.string.encoder_reference_enlarge)) },
        text = { Text(stringResource(R.string.encoder_reference_precision_unavailable)) },
        confirmButton = { TextButton(onClick = { precisionFailure = false }) { Text(stringResource(R.string.common_back)) } },
    )
}

/** Kept stateless so the actual fixed actions can be tested independently of video decoding. */
@kotlin.OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun EncoderReferencePane(
    modifier: Modifier,
    draft: EncoderDraft,
    plate: PlateDetectionUiState,
    tracking: TrackingUiState,
    chosen: Boolean,
    editable: Boolean,
    canConfirm: Boolean,
    onChoose: () -> Unit,
    onConfirm: () -> Unit,
    onDiameter: (Double) -> Unit,
    onAuto: () -> Unit,
    onManual: () -> Unit,
    onRetry: () -> Unit,
    onOtherReference: () -> Unit,
    onGeometry: (ImagePoint, Double) -> Unit,
    onEnlarge: () -> Unit,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onMoment: () -> Unit,
    showMoments: Boolean,
    temporalControls: @Composable () -> Unit = {},
    manualControls: @Composable () -> Unit = {},
    smallReference: Boolean = false,
    onEnlargeAb: () -> Unit = {},
    abEnlargeReady: Boolean = false,
    abBusy: Boolean = false,
    onConfirmScaleOnly: () -> Unit = {},
    canAcceptUnadjusted: Boolean = false,
    onAcceptUnadjusted: () -> Unit = {},
    showScaleOnlyAction: Boolean = false,
    fourPointMode: Boolean = false,
    fourPointCount: Int = 0,
    fourPointDegenerate: Boolean = false,
    onToggleFourPoints: () -> Unit = {},
    canEditConfirmedPlate: Boolean = false,
    onEditPlate: () -> Unit = {},
    onEllipseGeometry: ((ImagePoint, Double, Double, Double) -> Unit)? = null,
    trimStepActive: Boolean = false,
    onContinueFromTrim: () -> Unit = {},
    onBackToTrim: (() -> Unit)? = null,
    preTrimRange: EncoderTrackingRange? = null,
    preTrimCanSetStart: Boolean = false,
    preTrimCanSetEnd: Boolean = false,
    onPreTrimSetStart: () -> Unit = {},
    onPreTrimSetEnd: () -> Unit = {},
    onPreTrimClear: () -> Unit = {},
    trackingRange: EncoderTrackingRange? = null,
    readyTrimExpanded: Boolean = false,
    onToggleReadyTrim: () -> Unit = {},
    canSetStartFrame: Boolean = false,
    canSetEndFrame: Boolean = false,
    onSetStartFrame: () -> Unit = {},
    onSetEndFrame: () -> Unit = {},
    onClearEndFrame: () -> Unit = {},
    onCancelManualStartTap: () -> Unit = {},
    onJumpToFrame: (Int) -> Unit = {},
    currentTimeLabel: String = "--",
    showStepHeading: Boolean = true,
    stepAccessibilityDescription: String? = null,
    compactCalibrationChrome: Boolean = false,
    fineExpanded: Boolean? = null,
    onFineExpandedChange: ((Boolean) -> Unit)? = null,
    wrapContentHeight: Boolean = false,
    trimTimeline: @Composable (range: EncoderTrackingRange, allowDragStart: Boolean, allowDragEnd: Boolean) -> Unit = { _, _, _ -> },
) {
    val review = plate.phase == PlateDetectionPhase.REVIEW
    val manualAB = plate.phase == PlateDetectionPhase.MANUAL && draft.calibration == null
    var localFine by remember { mutableStateOf(false) }
    val fine = fineExpanded ?: localFine
    val setFine: (Boolean) -> Unit = { next ->
        localFine = next
        onFineExpandedChange?.invoke(next)
    }
    val fineRequester = remember { BringIntoViewRequester() }
    LaunchedEffect(fine) { if (fine) fineRequester.bringIntoView() }
    val step = resolveEncoderProgressStep(draft.calibration != null, tracking.phase, tracking.results.any { it.result.sample.point != null })
    val stepTitle = stringResource(when (step) {
        EncoderProgressStep.CALIBRATE -> R.string.selector_encoder_progress_calibrate
        EncoderProgressStep.TRACK -> R.string.selector_encoder_progress_track
        EncoderProgressStep.REVIEW -> R.string.selector_encoder_progress_review
    })
    val stepDescription = stepAccessibilityDescription
        ?: stringResource(R.string.selector_encoder_progress_accessibility, step.number, ENCODER_STEP_COUNT, stepTitle)
    Column(modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)
        .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.sm).testTag("reference-pane")) {
        // Only the primary action is pinned. Even the summary may scroll on a compact side pane.
        Column(
            modifier = Modifier.weight(1f, fill = !wrapContentHeight).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            if (showStepHeading) {
                Text(
                    stringResource(R.string.selector_encoder_progress, step.number, ENCODER_STEP_COUNT, stepTitle),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { contentDescription = stepDescription },
                )
            }
            // Diameter only for the plate method before scale confirmation;
            // hidden once calibrated and never on initial choice or A/B.
            if (chosen && !manualAB && draft.calibration == null) Box(
                Modifier.fillMaxWidth().padding(vertical = if (compactCalibrationChrome) 0.dp else Spacing.xs),
            ) {
                PlateDiameterSummary(
                    draft = draft,
                    enabled = !plate.isBusy && !tracking.isBusy,
                    onChange = onDiameter,
                    valueStyle = OpenJumpTypes.MetricValue,
                    compact = compactCalibrationChrome,
                )
            }
            when {
                tracking.phase == TrackingPhase.INITIALIZING -> {
                    // Preparing the selected target: no percent/ETA yet, plain
                    // actionable title plus an indeterminate bar while the
                    // decoder spins up. No cause invented, no confidence claim.
                    Text(stringResource(R.string.encoder_reference_processing))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                tracking.phase == TrackingPhase.PROCESSING -> {
                    // Following the movement: real percent, ETA and cancel stay.
                    // The paired frame/PTS preview renders large above while active.
                    if (tracking.progress <= 0f) {
                        Text(
                            text = stringResource(R.string.encoder_reference_processing),
                            textAlign = if (compactCalibrationChrome) TextAlign.Center else TextAlign.Start,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        val percent = (tracking.progress * 100f).roundToInt().coerceIn(0, 100)
                        val remainingMs = tracking.estimatedRemainingMs
                        val etaText = if (remainingMs == null) {
                            stringResource(R.string.encoder_reference_processing_estimating)
                        } else if (remainingMs < 90_000L) {
                            stringResource(
                                R.string.encoder_reference_processing_seconds,
                                ((remainingMs + 500L) / 1_000L).toInt().coerceAtLeast(1),
                            )
                        } else {
                            stringResource(
                                R.string.encoder_reference_processing_minutes,
                                ((remainingMs + 30_000L) / 60_000L).toInt().coerceAtLeast(2),
                            )
                        }
                        if (compactCalibrationChrome) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.encoder_reference_processing_percent, percent),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = etaText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { tracking.progress },
                                modifier = Modifier.fillMaxWidth(),
                                drawStopIndicator = {},
                            )
                        } else {
                            Text(stringResource(R.string.encoder_reference_processing_percent, percent))
                            LinearProgressIndicator(
                                progress = { tracking.progress },
                                modifier = Modifier.fillMaxWidth(),
                                drawStopIndicator = {},
                            )
                            Text(
                                text = etaText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                tracking.phase == TrackingPhase.READY -> {
                    if (trackingRange == null) {
                        Text(
                            text = stringResource(R.string.encoder_reference_ready),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val seedResult = tracking.results.firstOrNull()?.result
                    val lowTextureFreeSeed = !tracking.targetsPlate && seedResult != null && (
                        seedResult.sample.status == TrackingStatus.UNCERTAIN ||
                            seedResult.sample.confidence < 0.72 ||
                            seedResult.featurePoints.size < 8
                        )
                    if (lowTextureFreeSeed) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = ShapeTokens.medium,
                            modifier = Modifier.fillMaxWidth().testTag("reference-free-low-texture"),
                        ) {
                            Text(
                                text = stringResource(R.string.encoder_reference_free_low_texture_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                            )
                        }
                    }
                    if (tracking.awaitingManualStartTap) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = ShapeTokens.medium,
                            modifier = Modifier.fillMaxWidth().testTag("reference-start-tap-banner"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = Spacing.md, end = Spacing.xs, top = Spacing.xs, bottom = Spacing.xs),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                            ) {
                                Text(
                                    text = stringResource(
                                        if (tracking.targetsPlate) R.string.encoder_reference_range_tap_plate_start
                                        else R.string.encoder_reference_range_tap_target_start,
                                        currentTimeLabel,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = onCancelManualStartTap,
                                    modifier = Modifier.heightIn(min = 40.dp),
                                ) {
                                    Text(stringResource(R.string.common_cancel))
                                }
                            }
                        }
                    }
                    trackingRange?.let { range ->
                        if (readyTrimExpanded) {
                            EncoderTrimSection(
                                range = range,
                                editable = editable && !tracking.reanchoringStart,
                                allowDragStart = false,
                                allowDragEnd = true,
                                canSetStart = canSetStartFrame,
                                canSetEnd = canSetEndFrame,
                                canReset = range.customEnd,
                                reanchoringStart = tracking.reanchoringStart,
                                sectionTestTag = "reference-tracking-range",
                                setStartTestTag = "reference-range-set-start",
                                setEndTestTag = "reference-range-set-end",
                                clearTestTag = "reference-range-clear-end",
                                onJumpToFrame = onJumpToFrame,
                                onSetStart = onSetStartFrame,
                                onSetEnd = onSetEndFrame,
                                onClear = onClearEndFrame,
                                onDone = if (!tracking.awaitingManualStartTap && !tracking.reanchoringStart) {
                                    onToggleReadyTrim
                                } else null,
                                trimTimeline = trimTimeline,
                            )
                        } else {
                            EncoderCollapsedTrimSummary(
                                range = range,
                                editable = editable && !tracking.reanchoringStart,
                                sectionTestTag = "reference-tracking-range",
                                onJumpToFrame = onJumpToFrame,
                                onAdjust = onToggleReadyTrim,
                            )
                        }
                    } ?: run {
                        // Single-frame video fallback: still offer non-destructive timeline controls.
                        temporalControls()
                    }
                }
                tracking.phase in setOf(TrackingPhase.ERROR, TrackingPhase.LOST) -> {
                    // resetTracking only clears state for a fresh zone pick; it does
                    // not retry automatically. Keep the real failure message and
                    // label the action as a new selection, not a retry.
                    Text(tracking.message ?: stringResource(R.string.encoder_reference_uncertain), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.selector_new_selection))
                    }
                    if (canEditConfirmedPlate) {
                        OutlinedButton(
                            onClick = onEditPlate,
                            enabled = editable,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("reference-edit-plate"),
                        ) {
                            Text(stringResource(R.string.encoder_reference_edit_ellipse))
                        }
                    }
                }
                manualAB -> {
                    manualControls()
                    if (draft.calibrationPointA != null) {
                        Text(
                            stringResource(R.string.encoder_reference_ab_drag_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // Enlarge from the start of the manual route, even with no
                    // points yet: zoom/pan editing of the A/B pair happens on an
                    // anchored snapshot, never on live scale state.
                    if (abBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    TextButton(
                        onClick = onEnlargeAb,
                        enabled = editable && abEnlargeReady && !abBusy,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("reference-ab-enlarge"),
                    ) {
                        Text(stringResource(R.string.encoder_reference_enlarge))
                    }
                    // Pre-calibration escape: the manual form must not trap a novice.
                    // Reuses the existing plate route (requestPlateTap), no new capability.
                    TextButton(
                        onClick = onChoose,
                        enabled = editable,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("reference-method-switch-plate"),
                    ) {
                        Text(stringResource(R.string.encoder_reference_method_plate))
                    }
                }
                trimStepActive && preTrimRange != null -> {
                    EncoderTrimSection(
                        range = preTrimRange,
                        editable = editable,
                        allowDragStart = true,
                        allowDragEnd = true,
                        canSetStart = preTrimCanSetStart,
                        canSetEnd = preTrimCanSetEnd,
                        canReset = preTrimRange.isTrimmed,
                        reanchoringStart = false,
                        sectionTestTag = "reference-pretrim-range",
                        setStartTestTag = "reference-pretrim-set-start",
                        setEndTestTag = "reference-pretrim-set-end",
                        clearTestTag = "reference-pretrim-clear",
                        onJumpToFrame = onJumpToFrame,
                        onSetStart = onPreTrimSetStart,
                        onSetEnd = onPreTrimSetEnd,
                        onClear = onPreTrimClear,
                        onDone = null,
                        trimTimeline = trimTimeline,
                    )
                }
                !chosen -> {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(top = Spacing.xs),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Text(
                            text = stringResource(R.string.encoder_reference_method_title),
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val stacked = maxWidth < 300.dp || (LocalDensity.current.fontScale > 1.3f && maxWidth < 360.dp)
                            val plateBtn: @Composable (Modifier) -> Unit = { btnMod ->
                                FilledTonalButton(
                                    onClick = onChoose,
                                    enabled = editable,
                                    colors = encoderToolButtonColors(),
                                    contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs),
                                    modifier = btnMod.heightIn(min = 52.dp).testTag("reference-method-plate"),
                                ) {
                                    Text(
                                        stringResource(R.string.encoder_reference_method_plate),
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            val distBtn: @Composable (Modifier) -> Unit = { btnMod ->
                                FilledTonalButton(
                                    onClick = onOtherReference,
                                    enabled = editable,
                                    colors = encoderToolButtonColors(),
                                    contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs),
                                    modifier = btnMod.heightIn(min = 52.dp).testTag("reference-method-distance"),
                                ) {
                                    Text(
                                        stringResource(R.string.encoder_reference_method_distance),
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (stacked) {
                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                    plateBtn(Modifier.fillMaxWidth())
                                    distBtn(Modifier.fillMaxWidth())
                                }
                            } else {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                    plateBtn(Modifier.weight(1f))
                                    distBtn(Modifier.weight(1f))
                                }
                            }
                        }
                        Text(
                            text = stringResource(R.string.encoder_reference_method_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (onBackToTrim != null && preTrimRange != null) {
                            TextButton(
                                onClick = onBackToTrim,
                                enabled = editable,
                                modifier = Modifier.heightIn(min = 44.dp).testTag("reference-back-to-trim"),
                            ) {
                                Text(
                                    text = "${stringResource(R.string.encoder_reference_trim_adjust)} · ${Formatting.usToClockMs(preTrimRange.durationUs)}",
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }
                }
                plate.isBusy -> {
                    Text(stringResource(R.string.encoder_reference_searching))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                fourPointMode -> {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        shape = ShapeTokens.medium,
                        modifier = Modifier.fillMaxWidth().testTag("reference-four-points-card"),
                    ) {
                        Column(
                            Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                stringResource(R.string.encoder_reference_four_points),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                stringResource(R.string.encoder_reference_four_points_hint, fourPointCount),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (fourPointDegenerate) {
                                Text(
                                    stringResource(R.string.encoder_reference_four_points_retry),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpenJumpTheme.colors.warning,
                                )
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = onToggleFourPoints,
                        enabled = editable,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.common_cancel))
                    }
                }
                review -> {
                    val p = plate.proposal
                    val warning = when {
                        p?.isWithinPresentationBounds == false -> R.string.encoder_reference_bounds
                        p?.originalDetection?.let { it.perspectiveRatio > 0.0 && !it.autoCalibrationAccepted } == true -> R.string.encoder_reference_oblique
                        p?.requiresAdjustment == true && !p.adjusted -> R.string.encoder_reference_uncertain
                        else -> null
                    }
                    val perspectiveDeg = if (warning == null && p != null && p.isElliptical &&
                        (p.adjusted || p.originalDetection?.autoCalibrationAccepted == true)
                    ) {
                        obliquePerspectiveDegrees(p.perspectiveRatio)
                    } else {
                        null
                    }
                    val notice = warning ?: if (smallReference) R.string.encoder_reference_small else null
                    if (compactCalibrationChrome) {
                        // Clean, centered review chrome: status line, 2 lightweight precision
                        // tools (Adjust + 4 edges), and power-user actions in the top-bar ⋯ sheet.
                        perspectiveDeg?.let { deg ->
                            Text(
                                text = stringResource(R.string.encoder_reference_perspective_corrected, deg),
                                style = MaterialTheme.typography.labelMedium,
                                color = OpenJumpTheme.colors.positive,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }
                        plate.confirmError?.let { confirmError ->
                            Text(
                                text = confirmError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }
                        notice?.let {
                            Text(
                                text = stringResource(it),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (warning != null) OpenJumpTheme.colors.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            TextButton(
                                onClick = { setFine(!fine) },
                                enabled = editable,
                                colors = if (fine) {
                                    ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                                } else {
                                    ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
                                },
                                modifier = Modifier.heightIn(min = 48.dp).semantics { selected = fine },
                            ) {
                                Text(stringResource(R.string.encoder_reference_adjust))
                            }
                            if (onEllipseGeometry != null) {
                                TextButton(
                                    onClick = onToggleFourPoints,
                                    enabled = editable,
                                    colors = ButtonDefaults.textButtonColors(
                                        contentColor = if (warning == R.string.encoder_reference_oblique) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    ),
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("reference-four-points"),
                                ) {
                                    Text(stringResource(R.string.encoder_reference_four_points))
                                }
                            }
                        }
                        if (!canConfirm && canAcceptUnadjusted) {
                            OutlinedButton(
                                onClick = onAcceptUnadjusted,
                                enabled = editable,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("reference-accept-unadjusted"),
                            ) {
                                Text(stringResource(R.string.encoder_reference_confirm_current_edge))
                            }
                        }
                        if (fine && p != null) {
                            PlateReferenceFineControls(
                                proposal = p,
                                enabled = editable,
                                onGeometry = onGeometry,
                                modifier = Modifier.bringIntoViewRequester(fineRequester),
                                onEllipseChanged = onEllipseGeometry,
                            )
                            TextButton(
                                onClick = onEnlarge,
                                enabled = editable,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                            ) {
                                Text(stringResource(R.string.encoder_reference_enlarge))
                            }
                        }
                    } else {
                        perspectiveDeg?.let { deg ->
                            Text(
                                stringResource(R.string.encoder_reference_perspective_corrected, deg),
                                style = MaterialTheme.typography.labelMedium,
                                color = OpenJumpTheme.colors.positive,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }
                        plate.confirmError?.let { confirmError ->
                            Text(
                                confirmError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }
                        notice?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall,
                            color = if (warning != null) OpenJumpTheme.colors.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                        ReferenceToolActions(fine, editable, { setFine(!fine) }, onEnlarge)
                        if (onEllipseGeometry != null) {
                            OutlinedButton(
                                onClick = onToggleFourPoints,
                                enabled = editable,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("reference-four-points"),
                            ) {
                                Text(stringResource(R.string.encoder_reference_four_points))
                            }
                        }
                        if (!canConfirm && canAcceptUnadjusted) {
                            OutlinedButton(
                                onClick = onAcceptUnadjusted,
                                enabled = editable,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("reference-accept-unadjusted"),
                            ) {
                                Text(stringResource(R.string.encoder_reference_confirm_current_edge))
                            }
                        }
                        if (canConfirm && showScaleOnlyAction) {
                            TextButton(
                                onClick = onConfirmScaleOnly,
                                enabled = editable,
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("reference-scale-only"),
                            ) {
                                Text(stringResource(R.string.encoder_reference_scale_only_pick_point))
                            }
                        }
                        if (fine && p != null) {
                            PlateReferenceFineControls(
                                proposal = p,
                                enabled = editable,
                                onGeometry = onGeometry,
                                modifier = Modifier.bringIntoViewRequester(fineRequester),
                                onEllipseChanged = onEllipseGeometry,
                            )
                        }
                    }
                }
                draft.calibration != null && !review && tracking.phase == TrackingPhase.IDLE -> {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        shape = ShapeTokens.medium,
                        modifier = Modifier.fillMaxWidth().testTag("reference-free-target-card"),
                    ) {
                        Column(
                            Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                stringResource(R.string.encoder_reference_target_instruction),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                stringResource(R.string.encoder_reference_free_target_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (canEditConfirmedPlate) {
                        OutlinedButton(
                            onClick = onEditPlate,
                            enabled = editable,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("reference-edit-plate"),
                        ) {
                            Text(stringResource(R.string.encoder_reference_edit_ellipse))
                        }
                    }
                }
                plate.acceptsAssistedTap -> {
                    if (compactCalibrationChrome) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(top = Spacing.xs),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.encoder_reference_tap),
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(
                                    if (plate.phase == PlateDetectionPhase.ASSISTED_FAILED) R.string.encoder_reference_uncertain
                                    else R.string.selector_tap_plate_body,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center,
                                color = if (plate.phase == PlateDetectionPhase.ASSISTED_FAILED) {
                                    OpenJumpTheme.colors.warning
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.Center,
                            ) {
                                if (onEllipseGeometry != null) {
                                    TextButton(
                                        onClick = onToggleFourPoints,
                                        enabled = editable,
                                        modifier = Modifier.heightIn(min = 48.dp).testTag("reference-four-points"),
                                    ) {
                                        Text(stringResource(R.string.encoder_reference_four_points))
                                    }
                                }
                                TextButton(
                                    onClick = onManual,
                                    enabled = editable,
                                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text(stringResource(R.string.encoder_reference_manual))
                                }
                            }
                        }
                    } else {
                        if (plate.phase == PlateDetectionPhase.ASSISTED_FAILED) {
                            Text(
                                stringResource(R.string.encoder_reference_uncertain),
                                style = MaterialTheme.typography.bodySmall,
                                color = OpenJumpTheme.colors.warning,
                            )
                        } else {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                shape = ShapeTokens.medium,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        stringResource(R.string.encoder_reference_tap),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        stringResource(R.string.selector_tap_plate_body),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        FilledTonalButton(
                            onClick = onManual,
                            enabled = editable,
                            colors = encoderToolButtonColors(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.encoder_reference_manual))
                        }
                        if (onEllipseGeometry != null) {
                            OutlinedButton(
                                onClick = onToggleFourPoints,
                                enabled = editable,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("reference-four-points"),
                            ) {
                                Text(stringResource(R.string.encoder_reference_four_points))
                            }
                        }
                    }
                }
            }
            val showLegacyFooterTools = chosen && !plate.isBusy && !tracking.isBusy &&
                (!compactCalibrationChrome || (draft.calibration != null && tracking.phase == TrackingPhase.IDLE))
            if (showLegacyFooterTools) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                // Consequence first: changing the moment clears the confirmed scale via the
                // existing callbacks. Hide the loud warning in READY when the non-destructive
                // trim controls are active so the two controls do not contradict each other.
                if (draft.calibration != null && (tracking.phase != TrackingPhase.READY || trackingRange == null)) {
                    Text(
                        stringResource(R.string.selector_change_scale_message),
                        style = MaterialTheme.typography.bodySmall,
                        color = OpenJumpTheme.colors.warning,
                    )
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(
                        Spacing.sm,
                        if (tracking.phase == TrackingPhase.READY) Alignment.CenterHorizontally else Alignment.Start,
                    ),
                ) {
                    if (tracking.phase == TrackingPhase.READY && canEditConfirmedPlate) {
                        TextButton(
                            onClick = onEditPlate,
                            enabled = editable && !tracking.reanchoringStart,
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("reference-edit-plate"),
                        ) {
                            Text(stringResource(R.string.encoder_reference_edit_ellipse))
                        }
                    }
                    if (review) TextButton(onClick = onRetry, enabled = editable,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.encoder_reference_retry))
                    }
                    // READY has the non-destructive range controls above; the destructive moment
                    // action stays available below as a discreet recalibration escape hatch.
                    TextButton(onClick = onMoment, enabled = editable || !displayEditingBlocked(plate, tracking),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.encoder_reference_moment))
                    }
                    if (draft.calibration == null && !manualAB) TextButton(onClick = onOtherReference, enabled = editable,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.encoder_reference_other))
                    }
                }
                // The READY branch already renders the trim timeline; never duplicate them
                // when a stale moments toggle is still set.
                if (showMoments && tracking.phase != TrackingPhase.READY) {
                    temporalControls()
                }
            }
        }
        val primaryLabel = when {
            fourPointMode -> null
            trimStepActive && preTrimRange != null ->
                if (preTrimRange.isTrimmed) R.string.encoder_reference_trim_continue
                else R.string.encoder_reference_trim_use_full
            tracking.isBusy -> R.string.selector_cancel_tracking
            tracking.phase == TrackingPhase.READY -> R.string.encoder_reference_follow
            // Plate confirmation now launches tracking directly over the trimmed window.
            review -> R.string.encoder_reference_confirm_and_track
            else -> null
        }
        val primaryBadgeDurationUs = when {
            trimStepActive && preTrimRange != null -> preTrimRange.durationUs
            tracking.phase == TrackingPhase.READY && trackingRange != null -> trackingRange.durationUs
            review && preTrimRange != null -> preTrimRange.durationUs
            else -> null
        }
        // A READY state with a resolved seed but no frame after it (single-frame video) has no
        // runnable range: keep the CTA disabled instead of publishing an empty tracking result.
        val readyRangeRunnable = tracking.phase != TrackingPhase.READY ||
            trackingRange != null || tracking.seedFrameIndex == null
        primaryLabel?.let { label ->
            Spacer(Modifier.height(Spacing.sm))
            Button(
                onClick = when {
                    trimStepActive && preTrimRange != null -> onContinueFromTrim
                    tracking.isBusy -> onCancel
                    tracking.phase == TrackingPhase.READY -> onStart
                    else -> onConfirm
                },
                enabled = (trimStepActive && preTrimRange != null && editable) ||
                    tracking.isBusy || (tracking.canStart && readyRangeRunnable) || canConfirm,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .testTag(if (trimStepActive && preTrimRange != null) "reference-pretrim-continue" else "reference-primary"),
            ) {
                if (primaryBadgeDurationUs != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Text(stringResource(label))
                        Surface(
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.18f),
                            shape = ShapeTokens.small,
                        ) {
                            Text(
                                text = Formatting.usToClockMs(primaryBadgeDurationUs),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                } else {
                    Text(stringResource(label))
                }
            }
        }
    }
}

/**
 * Compact, centered, single-line trim summary shown by default in Step 3 (`READY`) so the screen
 * stays serene unless the user taps "Adjust trim".
 */
@Composable
private fun EncoderCollapsedTrimSummary(
    range: EncoderTrackingRange,
    editable: Boolean,
    sectionTestTag: String,
    onJumpToFrame: (Int) -> Unit,
    onAdjust: () -> Unit,
) {
    val startA11y = stringResource(R.string.encoder_reference_range_start, range.startFrameIndex + 1)
    val endA11y = if (range.customEnd) {
        stringResource(R.string.encoder_reference_range_end, range.endFrameIndex + 1)
    } else {
        stringResource(R.string.encoder_reference_range_end_last, range.lastFrameIndex + 1)
    }
    val durationA11y = stringResource(
        R.string.encoder_reference_range_duration,
        Formatting.usToClockMs(range.durationUs),
    )
    Column(
        modifier = Modifier.fillMaxWidth().testTag(sectionTestTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = Formatting.usToClock(range.startPtsUs),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clickable(enabled = editable) { onJumpToFrame(range.startFrameIndex) }
                    .semantics { contentDescription = "$startA11y · ${Formatting.usToClock(range.startPtsUs)}" }
                    .padding(horizontal = 4.dp, vertical = 4.dp)
                    .testTag("reference-range-jump-start"),
            )
            Text(
                text = "→",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = Formatting.usToClock(range.endPtsUs),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clickable(enabled = editable) { onJumpToFrame(range.endFrameIndex) }
                    .semantics { contentDescription = "$endA11y · ${Formatting.usToClock(range.endPtsUs)}" }
                    .padding(horizontal = 4.dp, vertical = 4.dp)
                    .testTag("reference-range-jump-end"),
            )
            Text(
                text = "·",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = Formatting.usToClockMs(range.durationUs),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .semantics { contentDescription = durationA11y }
                    .testTag("reference-range-duration"),
            )
        }
        TextButton(
            onClick = onAdjust,
            enabled = editable,
            modifier = Modifier.heightIn(min = 44.dp).testTag("reference-range-toggle-edit"),
        ) {
            Text(
                text = stringResource(R.string.encoder_reference_trim_adjust),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

/**
 * Flat, centered trim editor used in Step 1 (`Trim your set`) and when expanded in Step 3 (`READY`).
 * Zero nested card boxes: centered time span, visual scrubber with handles, and lightweight centered
 * start/end actions.
 */
@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EncoderTrimSection(
    range: EncoderTrackingRange,
    editable: Boolean,
    allowDragStart: Boolean,
    allowDragEnd: Boolean,
    canSetStart: Boolean,
    canSetEnd: Boolean,
    canReset: Boolean,
    reanchoringStart: Boolean,
    sectionTestTag: String,
    setStartTestTag: String,
    setEndTestTag: String,
    clearTestTag: String,
    onJumpToFrame: (Int) -> Unit,
    onSetStart: () -> Unit,
    onSetEnd: () -> Unit,
    onClear: () -> Unit,
    onDone: (() -> Unit)?,
    trimTimeline: @Composable (range: EncoderTrackingRange, allowDragStart: Boolean, allowDragEnd: Boolean) -> Unit,
) {
    val startA11y = stringResource(R.string.encoder_reference_range_start, range.startFrameIndex + 1)
    val endA11y = if (range.customEnd) {
        stringResource(R.string.encoder_reference_range_end, range.endFrameIndex + 1)
    } else {
        stringResource(R.string.encoder_reference_range_end_last, range.lastFrameIndex + 1)
    }
    val durationA11y = stringResource(
        R.string.encoder_reference_range_duration,
        Formatting.usToClockMs(range.durationUs),
    )
    Column(
        modifier = Modifier.fillMaxWidth().testTag(sectionTestTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = { onJumpToFrame(range.startFrameIndex) },
                    enabled = editable,
                    shape = ShapeTokens.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .semantics { contentDescription = "$startA11y · ${Formatting.usToClock(range.startPtsUs)}" }
                        .testTag("reference-range-jump-start"),
                ) {
                    Text(
                        text = Formatting.usToClock(range.startPtsUs),
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                Text(
                    text = "→",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    onClick = { onJumpToFrame(range.endFrameIndex) },
                    enabled = editable,
                    shape = ShapeTokens.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .semantics { contentDescription = "$endA11y · ${Formatting.usToClock(range.endPtsUs)}" }
                        .testTag("reference-range-jump-end"),
                ) {
                    Text(
                        text = Formatting.usToClock(range.endPtsUs),
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                Text(
                    text = "·",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = Formatting.usToClockMs(range.durationUs),
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .semantics { contentDescription = durationA11y }
                        .testTag("reference-range-duration"),
                )
            }
            if (onDone != null) {
                TextButton(
                    onClick = onDone,
                    enabled = editable,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .testTag("reference-range-done"),
                ) {
                    Text(
                        text = stringResource(R.string.encoder_reference_trim_done),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
            } else if (canReset) {
                TextButton(
                    onClick = onClear,
                    enabled = editable,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.heightIn(min = 36.dp).testTag(clearTestTag),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_refresh),
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.encoder_reference_range_reset),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
            }
        }
        trimTimeline(range, allowDragStart, allowDragEnd)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(
                onClick = onSetStart,
                enabled = canSetStart && !reanchoringStart,
                colors = encoderToolButtonColors(),
                contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag(setStartTestTag),
            ) {
                if (reanchoringStart) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    Text(
                        text = "⇤ ${stringResource(R.string.encoder_reference_range_set_start)}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            FilledTonalButton(
                onClick = onSetEnd,
                enabled = canSetEnd && !reanchoringStart,
                colors = encoderToolButtonColors(),
                contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag(setEndTestTag),
            ) {
                Text(
                    text = "${stringResource(R.string.encoder_reference_range_set_end)} ⇥",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onDone != null && canReset) {
            TextButton(
                onClick = onClear,
                enabled = editable,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs),
                modifier = Modifier.heightIn(min = 40.dp).testTag(clearTestTag),
            ) {
                Text(
                    text = stringResource(R.string.encoder_reference_range_reset),
                    maxLines = 1,
                )
            }
        }
    }
}

private fun displayEditingBlocked(plate: PlateDetectionUiState, tracking: TrackingUiState) = plate.isBusy || tracking.isBusy

@Composable
private fun MoreOptionsDotsIcon(contentDescription: String) {
    val tint = LocalContentColor.current
    Canvas(
        modifier = Modifier
            .size(24.dp)
            .semantics { this.contentDescription = contentDescription },
    ) {
        val r = 2.2.dp.toPx()
        val cy = size.height / 2f
        val spacing = 6.5.dp.toPx()
        val cx = size.width / 2f
        drawCircle(tint, r, Offset(cx - spacing, cy))
        drawCircle(tint, r, Offset(cx, cy))
        drawCircle(tint, r, Offset(cx + spacing, cy))
    }
}

@Composable
private fun ReferenceSheetOption(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String? = null,
) {
    ListItem(
        headlineContent = {
            Text(
                text = label,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            )
        },
        modifier = Modifier
            .fillMaxWidth()
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .clickable(enabled = enabled, onClick = onClick),
    )
}

@Composable
private fun ReferenceToolActions(fine: Boolean, editable: Boolean, onFine: () -> Unit, onEnlarge: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 280.dp || (LocalDensity.current.fontScale > 1.3f && maxWidth < 340.dp)
        val adjust: @Composable (Modifier) -> Unit = { modifier ->
            FilledTonalButton(onClick = onFine, enabled = editable, colors = encoderToolButtonColors(fine),
                modifier = modifier.heightIn(min = 48.dp).semantics { selected = fine }) {
                Text(stringResource(R.string.encoder_reference_adjust))
            }
        }
        val enlarge: @Composable (Modifier) -> Unit = { modifier ->
            // Mismo nivel y mismo contenedor que Adjust: antes era solo texto y
            // parecia una jerarquia distinta. Ver F-023.
            FilledTonalButton(onClick = onEnlarge, enabled = editable, colors = encoderToolButtonColors(),
                modifier = modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.encoder_reference_enlarge))
            }
        }
        if (stacked) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            adjust(Modifier.fillMaxWidth()); enlarge(Modifier.fillMaxWidth())
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            adjust(Modifier.weight(1f)); enlarge(Modifier.weight(1f))
        }
    }
}

@Composable
internal fun PlateFourPointOverlay(
    mapper: VideoCoordinateMapper,
    points: List<ImagePoint>,
    enabled: Boolean,
    onTapPoint: (ImagePoint) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorblind = com.openjump.app.ui.theme.OpenJumpTheme.colors.colorblindSafe
    val amber = Color(com.openjump.app.tracking.TrackingVisualStyle.uncertainArgb(colorblind))
    val density = LocalDensity.current
    val labelSizePx = with(density) { 13.sp.toPx() }
    val fillPaint = remember(labelSizePx) {
        Paint().apply {
            color = android.graphics.Color.WHITE
            textSize = labelSizePx
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
    }
    val haloPaint = remember(labelSizePx) {
        Paint().apply {
            color = android.graphics.Color.argb(220, 0, 0, 0)
            textSize = labelSizePx
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            style = Paint.Style.STROKE
            strokeWidth = labelSizePx * 0.28f
            strokeJoin = Paint.Join.ROUND
            isAntiAlias = true
        }
    }
    val latestMapper by rememberUpdatedState(mapper)
    val latestOnTap by rememberUpdatedState(onTapPoint)
    Canvas(
        modifier = modifier
            .fillMaxSize()
            .testTag("plate-four-point-overlay")
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    latestMapper.viewToVideo(ImagePoint(offset.x.toDouble(), offset.y.toDouble()))
                        ?.let(latestOnTap)
                }
            },
    ) {
        val mapped = points.map { pt ->
            val v = mapper.videoToView(pt)
            Offset(v.x.toFloat(), v.y.toFloat())
        }
        for (i in 0 until mapped.size - 1) {
            drawLine(Color.Black.copy(alpha = 0.55f), mapped[i], mapped[i + 1], strokeWidth = 4f, cap = StrokeCap.Round)
            drawLine(amber.copy(alpha = 0.7f), mapped[i], mapped[i + 1], strokeWidth = 2f, cap = StrokeCap.Round)
        }
        mapped.forEachIndexed { idx, c ->
            drawHollowPrecisionReticle(center = c, color = amber, activeDrag = false)
            val label = "${idx + 1}"
            val y = c.y - 32f
            drawContext.canvas.nativeCanvas.drawText(label, c.x, y, haloPaint)
            drawContext.canvas.nativeCanvas.drawText(label, c.x, y, fillPaint)
        }
    }
}

package com.openjump.app.ui.selector

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.openjump.app.OpenJumpApp
import com.openjump.app.R
import com.openjump.app.benchmark.PreviewMmrPrefetchFrameSource
import com.openjump.app.encoder.EncoderDraft
import com.openjump.app.encoder.GeometricPlateDetector
import com.openjump.app.encoder.PlateDetection
import com.openjump.app.encoder.PlateDetectionMode
import com.openjump.app.encoder.PlateDetectionOutcome
import com.openjump.app.encoder.PlateDetectionSource
import com.openjump.app.encoder.PlateDetectorConfig
import com.openjump.app.encoder.VideoTimingDecision
import com.openjump.app.protocol.EventType
import com.openjump.app.tracking.DecodedTrackingFrame
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.tracking.OfflineVideoTracker
import com.openjump.app.tracking.PlateEllipseTarget
import com.openjump.app.tracking.PyramidalKltMotionTracker
import com.openjump.app.tracking.TrackingFrameResult
import com.openjump.app.tracking.TrackingPerformanceProfiler
import com.openjump.app.tracking.TrackingStatus
import com.openjump.app.tracking.TrackingFrameSource
import com.openjump.app.video.AppSession
import com.openjump.app.video.MediaCodecTrackingFrameSource
import com.openjump.app.video.TrackingDeviceProfile
import com.openjump.app.video.VideoFrameIndex
import com.openjump.app.video.VideoFrameIndexer
import com.openjump.app.video.VideoFrameSafety
import com.openjump.app.video.isPlateEllipseWithinFrame
import com.openjump.app.video.VideoTrackingFrameSource
import com.openjump.app.video.toPresentation
import com.openjump.app.video.export.TrajectoryVideoExporter
import com.openjump.app.video.export.formatExportFailureForUi
import com.openjump.app.video.export.VideoExportValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.hypot

enum class TrackingPhase { IDLE, INITIALIZING, READY, PROCESSING, COMPLETED, LOST, ERROR }

enum class PlateDetectionPhase {
    IDLE,
    DETECTING_AUTO,
    ASSISTED_REQUIRED,
    DETECTING_ASSISTED,
    REVIEW,
    DETECTED,
    ASSISTED_FAILED,
    MANUAL,
}

data class PlateDetectionRequestIdentity(
    val sessionKey: String,
    val videoUri: String,
    /** Stable URI object identity in production; kept as Any so pure JVM policy tests avoid Android Uri stubs. */
    val videoUriObject: Any,
    val frameIndex: Int,
    val ptsUs: Long,
    val timingDecision: VideoTimingDecision,
    val sessionPlateDiameterCm: Double,
    val sessionGeneration: Long,
    val displayRequestGeneration: Long,
)

internal fun plateDetectionRequestIsCurrent(
    expected: PlateDetectionRequestIdentity,
    current: PlateDetectionRequestIdentity?,
): Boolean = expected == current

internal fun canUseConfirmedPlateCalibration(
    phase: PlateDetectionPhase,
    draft: EncoderDraft?,
): Boolean = draft != null &&
    phase in setOf(PlateDetectionPhase.DETECTED, PlateDetectionPhase.MANUAL) &&
    draft.calibration != null && draft.calibrationPointA != null &&
    draft.calibrationPointB != null && draft.calibrationFrameIndex != null

data class PlateCalibrationProposal(
    val sessionKey: String,
    val videoUri: String,
    val generation: Long,
    val frameIndex: Int,
    val ptsUs: Long,
    val presentationWidth: Int,
    val presentationHeight: Int,
    val originalDetection: PlateDetection?,
    val center: ImagePoint,
    val diameterPx: Double,
    val angleRadians: Double,
    val provenance: String?,
    val adjusted: Boolean,
    val requiresAdjustment: Boolean,
    val requestIdentity: PlateDetectionRequestIdentity? = null,
    val minorAxisPx: Double = diameterPx,
    val perspectiveRatio: Double = if (diameterPx.isFinite() && diameterPx > 0.0 && minorAxisPx.isFinite()) {
        (minorAxisPx / diameterPx).coerceIn(0.0, 1.0)
    } else {
        1.0
    },
) {
    val isElliptical: Boolean
        get() = isFinite && minorAxisPx < diameterPx - 0.5 && perspectiveRatio in 0.01..0.985

    val isFinite: Boolean
        get() = center.x.isFinite() && center.y.isFinite() && diameterPx.isFinite() &&
            diameterPx > 0.0 && minorAxisPx.isFinite() && minorAxisPx > 0.0 &&
            minorAxisPx <= diameterPx + 1e-6 && angleRadians.isFinite() &&
            presentationWidth > 0 && presentationHeight > 0

    val isWithinPresentationBounds: Boolean
        get() = isFinite && isPlateEllipseWithinFrame(
            center = center,
            majorAxisPx = diameterPx,
            minorAxisPx = minorAxisPx,
            angleRadians = angleRadians,
            frameWidth = presentationWidth,
            frameHeight = presentationHeight,
        )
}

data class PlateDetectionDebug(
    val detectionMode: PlateDetectionMode,
    val plateDetected: Boolean,
    val tapX: Double? = null,
    val tapY: Double? = null,
    val centerX: Double? = null,
    val centerY: Double? = null,
    val diameterPx: Double? = null,
    val diameterCm: Double,
    val confidence: Double? = null,
    val perspectiveRatio: Double? = null,
    val cmPerPixel: Double? = null,
    val autoCalibrationAccepted: Boolean = false,
    val fallbackReason: String? = null,
)

@Immutable
data class PlateDetectionUiState(
    val phase: PlateDetectionPhase = PlateDetectionPhase.IDLE,
    val detection: PlateDetection? = null,
    val proposal: PlateCalibrationProposal? = null,
    val message: String? = null,
    val debug: PlateDetectionDebug? = null,
    val manualCalibrationRequested: Boolean = false,
    val confirming: Boolean = false,
    val confirmError: String? = null,
) {
    val isBusy: Boolean get() = phase == PlateDetectionPhase.DETECTING_AUTO || phase == PlateDetectionPhase.DETECTING_ASSISTED || confirming
    val acceptsAssistedTap: Boolean get() = phase == PlateDetectionPhase.ASSISTED_REQUIRED || phase == PlateDetectionPhase.ASSISTED_FAILED
    val canConfirm: Boolean get() = phase == PlateDetectionPhase.REVIEW && !confirming && proposal?.let {
        it.isWithinPresentationBounds && (!it.requiresAdjustment || it.adjusted || isObliquePlateOverrideEligible(it))
    } == true
}

/**
 * Genuine oblique override: an untouched detector proposal whose contour-ellipse
 * perspective fell below the automatic-calibration threshold. The user may
 * explicitly confirm it with a precision warning; the commit still uses the
 * manual branch (no automatic detection is invented). Provisional proposals
 * without detector provenance (USER_CIRCLE/ASSISTED_TAP) and gradient-circle
 * fallbacks never qualify. Thresholds live in the detector; this only reads
 * the existing source/perspective/acceptance outcome with finite guards.
 */
internal fun isObliquePlateOverrideEligible(proposal: PlateCalibrationProposal): Boolean {
    if (proposal.adjusted) return false
    if (!proposal.requiresAdjustment) return false
    val detection = proposal.originalDetection ?: return false
    if (detection.source != PlateDetectionSource.CONTOUR_ELLIPSE &&
        detection.source != PlateDetectionSource.ARC_ELLIPSE
    ) return false
    if (detection.mode == PlateDetectionMode.MANUAL) return false
    if (detection.autoCalibrationAccepted) return false
    if (!detection.perspectiveRatio.isFinite() || !detection.confidence.isFinite()) return false
    if (detection.perspectiveRatio <= 0.0) return false
    if (!detection.ellipseMajorAxisPx.isFinite() || !detection.ellipseMinorAxisPx.isFinite() ||
        !detection.ellipseAngleRadians.isFinite()
    ) return false
    val provenance = proposal.provenance
    if (provenance != null && provenance != detection.source.name) return false
    return true
}

/**
 * Effective viewing obliquity angle (degrees) estimated from the projected ellipse axis ratio
 * `b / a = cos(θ)` when the plate is meaningfully oblique (`>= ~16°`, `ratio <= 0.96`), or `null`
 * for near-perpendicular views where isotropic scaling already applies.
 */
internal fun obliquePerspectiveDegrees(perspectiveRatio: Double): Int? {
    if (!perspectiveRatio.isFinite() || perspectiveRatio <= 0.45 || perspectiveRatio > 0.96) return null
    val degrees = kotlin.math.round(kotlin.math.acos(perspectiveRatio.coerceIn(0.0, 1.0)) * 180.0 / kotlin.math.PI).toInt()
    return degrees.takeIf { it >= 16 }
}

/**
 * Mirrors the confirm branch: only the accepted untouched detector path keeps
 * detector provenance. Any manual commit (adjusted geometry or a
 * requiresAdjustment proposal, including the explicit oblique override) commits
 * with manual provenance and no invented automatic detection/confidence.
 */
internal fun committedPlateDetectionForConfirm(proposal: PlateCalibrationProposal): PlateDetection? =
    if (proposal.adjusted || proposal.requiresAdjustment) null else proposal.originalDetection

@Immutable
data class TrackingUiState(
    val phase: TrackingPhase = TrackingPhase.IDLE,
    val results: List<TrackingFrameResult> = emptyList(),
    val progress: Float = 0f,
    val estimatedRemainingMs: Long? = null,
    val message: String? = null,
    val processingPreview: TrackingProcessingPreview? = null,
    val endFrameIndex: Int? = null,
    val targetsPlate: Boolean = false,
    val awaitingManualStartTap: Boolean = false,
    val reanchoringStart: Boolean = false,
) {
    val isBusy: Boolean get() = phase == TrackingPhase.INITIALIZING || phase == TrackingPhase.PROCESSING
    val canStart: Boolean get() = phase == TrackingPhase.READY && !reanchoringStart
    val seedFrameIndex: Int? get() = results.firstOrNull()?.frameIndex
    val lostFrameIndex: Int?
        get() = results.lastOrNull()?.takeIf { it.result.sample.status == TrackingStatus.LOST }?.frameIndex
    val canResumeAfterLoss: Boolean
        get() = phase == TrackingPhase.LOST && results.any { it.result.sample.point != null }
}

/**
 * Remaining-time estimate for offline tracking, from observed throughput only.
 *
 * Returns null while there is not enough signal (start, first frames, complete
 * or degenerate input) so the UI can honestly show "estimating" instead of a
 * made-up number. Pure function, no clock access: tested on JVM.
 */
internal fun trackingRemainingMs(progress: Float, elapsedSinceFirstFrameMs: Long): Long? {
    if (!progress.isFinite() || progress < 0.03f || progress >= 1f) return null
    if (elapsedSinceFirstFrameMs < 2_000L) return null
    val remaining = elapsedSinceFirstFrameMs * (1f - progress) / progress
    if (!remaining.isFinite()) return null
    return remaining.toLong().coerceAtLeast(0L)
}

/**
 * Smooth, anchor-correct ETA estimator for offline tracking.
 *
 * Measures throughput strictly from frames processed after the first published frame (so decoder
 * startup does not bias the rate and the anchor frame count is properly subtracted), combining an
 * EWMA over recent batch ms/frame with cumulative post-anchor throughput. Pure and deterministic
 * (no clock access): tested on JVM.
 */
internal class TrackingEtaEstimator(
    private val alpha: Double = 0.28,
    private val minFramesAfterAnchor: Int = 10,
    private val minElapsedAfterAnchorMs: Long = 700L,
) {
    private var anchorProcessed: Int = -1
    private var anchorElapsedMs: Long = 0L
    private var lastProcessed: Int = -1
    private var lastElapsedMs: Long = 0L
    private var ewmaMsPerFrame: Double? = null
    private var lastReportedMs: Long? = null

    fun update(processed: Int, total: Int, elapsedMs: Long): Long? {
        if (total <= 0 || processed <= 0 || processed >= total) return null
        if (anchorProcessed < 0) {
            anchorProcessed = processed
            anchorElapsedMs = elapsedMs
            lastProcessed = processed
            lastElapsedMs = elapsedMs
            return null
        }
        val deltaFrames = processed - lastProcessed
        val deltaMs = elapsedMs - lastElapsedMs
        if (deltaFrames > 0 && deltaMs > 0L) {
            val instantMsPerFrame = deltaMs.toDouble() / deltaFrames.toDouble()
            val prev = ewmaMsPerFrame
            val clamped = if (prev != null) {
                instantMsPerFrame.coerceIn(prev * 0.25, prev * 4.0)
            } else {
                instantMsPerFrame
            }
            ewmaMsPerFrame = if (prev == null) clamped else alpha * clamped + (1.0 - alpha) * prev
            lastProcessed = processed
            lastElapsedMs = elapsedMs
        }
        val framesSinceAnchor = processed - anchorProcessed
        val elapsedSinceAnchor = elapsedMs - anchorElapsedMs
        if (framesSinceAnchor < minFramesAfterAnchor || elapsedSinceAnchor < minElapsedAfterAnchorMs) {
            return null
        }
        val overallMsPerFrame = elapsedSinceAnchor.toDouble() / framesSinceAnchor.toDouble()
        val rateMsPerFrame = ewmaMsPerFrame?.let { 0.75 * it + 0.25 * overallMsPerFrame } ?: overallMsPerFrame
        if (!rateMsPerFrame.isFinite() || rateMsPerFrame <= 0.0) return null
        val remainingFrames = (total - processed).coerceAtLeast(0)
        val rawRemainingMs = (remainingFrames * rateMsPerFrame).toLong().coerceAtLeast(0L)
        val prevReported = lastReportedMs
        val smoothed = if (
            prevReported != null &&
            rawRemainingMs > prevReported &&
            rawRemainingMs <= (prevReported * 1.15).toLong()
        ) {
            prevReported
        } else {
            rawRemainingMs
        }
        lastReportedMs = smoothed
        return smoothed
    }
}

/**
 * UI prefetch canary seam (approved slice only). Nullable factory default null = usual route.
 * Applies ONLY to initializeTrackingTarget and only when FLAG_DEBUGGABLE; never touches
 * preview callback, calibration, PTS, KLT, algorithm, close/generation/navigation logic.
 *
 * When no explicit factory is injected (the normal app path) AND the build is debuggable,
 * the tracking source defaults to [PreviewMmrPrefetchFrameSource] (prefetch ON for this
 * build). An explicit factory still wins (canary instrumentation). Reverting the
 * production route is one line: set [PREFETCH_DEFAULT_ON] to false.
 */
internal const val PREFETCH_DEFAULT_ON = true
fun interface SelectorTrackingSourceFactory {
    fun create(
        context: Context,
        uri: Uri,
        index: VideoFrameIndex,
        profiler: TrackingPerformanceProfiler,
        seedFrameIndex: Int,
        previewObserver: ((frameIndex: Int, ptsUs: Long, borrowedBitmap: Bitmap, rotationDegrees: Int) -> Unit)?,
    ): TrackingFrameSource
}

/** Visor frame a frame del selector. El transporte (player, alineación PTS, scrubbing,
 * reproducción y suspensión) vive en [ViewerTransport]; este ViewModel conserva la API
 * pública por delegación y mantiene aquí la política de placas, tracking, exportación y el
 * lease de URI del vídeo.
 */
@OptIn(UnstableApi::class)
class FrameSelectorViewModel(
    private val context: Context,
    private val trackingSourceFactory: SelectorTrackingSourceFactory? = null,
) : ViewModel() {

    // El transporte (ExoPlayer + alineación PTS + scrubbing) se extrajo a [ViewerTransport]
    // para reutilizarlo en otros visores. El ViewModel conserva la misma API por delegación.
    private val sessionPort: ViewerSessionPort = AppSessionViewerSessionPort

    val player: StateFlow<ExoPlayer?> get() = transport.player
    val displayState: StateFlow<FrameDisplayState> get() = transport.displayState
    fun currentRenderedIndex(): Int? = displayState.value.renderedIndex
    val loading: StateFlow<Boolean> get() = transport.loading
    val error: StateFlow<String?> get() = transport.error
    val playbackSpeed: StateFlow<Float> get() = transport.playbackSpeed

    private val _trackingState = MutableStateFlow(TrackingUiState())
    val trackingState: StateFlow<TrackingUiState> = _trackingState.asStateFlow()

    private val _trimDraft = MutableStateFlow(EncoderTrimDraft())
    val trimDraft: StateFlow<EncoderTrimDraft> = _trimDraft.asStateFlow()

    private val _plateDetectionState = MutableStateFlow(PlateDetectionUiState())
    val plateDetectionState: StateFlow<PlateDetectionUiState> = _plateDetectionState.asStateFlow()

    private val _exportState = MutableStateFlow(TrajectoryExportUiState())
    val exportState: StateFlow<TrajectoryExportUiState> = _exportState.asStateFlow()

    private val app = context.applicationContext as OpenJumpApp
    private val retainedVideoUri = AppSession.videoUri.value?.toString()
    private val videoUriLease = retainedVideoUri?.let { app.videoUriGrantReconciler.registerOwner(setOf(it)) }
    private val debugLoggingEnabled = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    private val trajectoryExporter = TrajectoryVideoExporter(context)
    private var exportValidationJob: Job? = null
    private var trackingJob: Job? = null
    private var plateDetectionJob: Job? = null
    private var offlineTracker: OfflineVideoTracker? = null
    private var trackingGeneration = 0L
    private var trackingSessionKey: String? = null
    private var trackingVideoUri: String? = null
    @Volatile private var trackingPreviewVisible = false
    @Volatile private var pendingTrackingPreview: PendingTrackingPreview? = null
    private data class PendingTrackingPreview(val generation: Long, val frameIndex: Int, val ptsUs: Long, val bitmap: Bitmap)

    fun setTrackingPreviewVisible(visible: Boolean) {
        trackingPreviewVisible = visible
        if (!visible) {
            pendingTrackingPreview = null
            _trackingState.update { it.copy(processingPreview = null) }
        }
    }

    private val trackingCompletionCoordinator = EncoderTrackingCompletionCoordinator()
    private var plateDetectionGeneration = 0L
    private var plateSessionGeneration = 0L
    private var plateDisplayRequestGeneration = 0L
    private val plateDetectorConfig = PlateDetectorConfig()
    private val plateDetector = GeometricPlateDetector(plateDetectorConfig)
    /**
     * Transporte del visor. Recibe el scope del ViewModel (mismo despachador y cancelación) y
     * el callback de invalidación de placas en el punto exacto en que lo ejecutaba requestFrame.
     */
    private val transport = ViewerTransport(
        context = context,
        scope = viewModelScope,
        session = sessionPort,
        onFrameRequested = {
            plateDisplayRequestGeneration++
            invalidatePlateWork(resetPendingState = true)
        },
    )

    init {
        transport.start()
        viewModelScope.launch {
            var observedSessionKey: String? = null
            var observedVideoUri: String? = null
            var observedTiming: VideoTimingDecision? = null
            AppSession.encoderDraft.collect { draft ->
                val contextChanged = observedSessionKey != null &&
                    (draft?.sessionKey != observedSessionKey || draft?.videoUri != observedVideoUri ||
                        draft?.timingDecision != observedTiming)
                if (contextChanged) {
                    plateSessionGeneration++
                    invalidatePlateWork(resetPendingState = true)
                    _trimDraft.value = EncoderTrimDraft()
                }
                observedSessionKey = draft?.sessionKey
                observedVideoUri = draft?.videoUri
                observedTiming = draft?.timingDecision
            }
        }
        transport.startSessionCollection()
    }

    // --- API del visor: delegación estable en [ViewerTransport] (mismo orden y semántica) ---

    /** Starts a short Media3 scrubbing interaction. Playback is always paused first. */
    fun beginScrubbing() = transport.beginScrubbing()

    /** Seeks to an indexed PTS while Media3 coalesces intermediate scrub requests. */
    fun scrubToFrame(frameIndex: Int) = transport.scrubToFrame(frameIndex)

    /** Jumps directly to a settled frame index (paused exact seek). */
    fun jumpToFrame(frameIndex: Int) = transport.requestFrame(frameIndex, ViewerTransportMode.SEEKING)

    /** Performs an exact frame step; a burst shares one short scrubbing session. */
    fun stepFrames(delta: Int) = transport.stepFrames(delta)

    fun jumpTo(type: EventType) {
        AppSession.jumpTo(type)
        transport.requestFrame(AppSession.currentFrameIndex.value, ViewerTransportMode.SEEKING)
    }

    /** Requires the final scrub target to render before precision-sensitive actions are enabled. */
    fun endScrubbing() = transport.endScrubbing()

    fun togglePlayback() = transport.togglePlayback()

    fun pausePlayback() = transport.pausePlayback()

    fun setPlaybackSpeed(speed: Float) = transport.setPlaybackSpeed(speed)

    fun cyclePlaybackSpeed() {
        transport.setPlaybackSpeed(nextSelectorPlaybackSpeed(transport.playbackSpeed.value))
    }

    /**
     * PlayerView crea una superficie nueva al volver desde Resultados. ExoPlayer
     * puede presentar entonces el siguiente buffer ya decodificado; repetir el
     * seek exacto mantiene superficie, etiqueta y PTS sincronizados.
     */
    fun refreshCurrentFrame() = transport.refreshCurrentFrame()

    /** A user chooses the reference before any optional detection runs. */
    fun requestPlateTap() {
        if (_plateDetectionState.value.isBusy || _trackingState.value.isBusy) return
        invalidatePlateWork(resetPendingState = false)
        resetTracking()
        AppSession.clearDetectedPlateCalibration()
        _plateDetectionState.value = PlateDetectionUiState(phase = PlateDetectionPhase.ASSISTED_REQUIRED)
    }

    fun detectPlateAutomatically() {
        if (_plateDetectionState.value.phase !in setOf(
                PlateDetectionPhase.IDLE, PlateDetectionPhase.ASSISTED_REQUIRED, PlateDetectionPhase.ASSISTED_FAILED,
            )) return
        runPlateDetection(PlateDetectionMode.AUTO, null)
    }

    /** Manual geometry has the same frame/identity guards as a detector proposal. */
    fun startManualPlateCircle() {
        if (_plateDetectionState.value.isBusy || _trackingState.value.isBusy) return
        val display = displayState.value
        val frame = display.renderedIndex ?: return
        if (!display.canMark) return
        val index = AppSession.frameIndex.value ?: return
        val identity = currentPlateRequestIdentity(frame) ?: return
        val geometry = com.openjump.app.tracking.VideoPresentationGeometry.fromEncoded(
            index.width, index.height, index.rotationDegrees,
        )
        val existing = _plateDetectionState.value.proposal?.takeIf {
            it.frameIndex == frame && it.ptsUs == display.renderedPtsUs && it.requestIdentity == identity
        }
        invalidatePlateWork(resetPendingState = false)
        resetTracking()
        AppSession.clearDetectedPlateCalibration()
        val proposal = existing?.copy(
            generation = plateDetectionGeneration, originalDetection = null, provenance = "USER_CIRCLE",
            adjusted = false, requiresAdjustment = true,
        ) ?: provisionalProposal(
            center = ImagePoint(geometry.width / 2.0, geometry.height / 2.0),
            generation = plateDetectionGeneration, frameIndex = frame, ptsUs = index.timeOf(frame),
            width = geometry.width, height = geometry.height, requestIdentity = identity,
        )
        _plateDetectionState.value = PlateDetectionUiState(
            phase = PlateDetectionPhase.REVIEW,
            proposal = proposal,
            message = context.getString(R.string.selector_plate_review_body),
        )
    }

    fun detectPlateNear(approximateTap: ImagePoint) {
        if (!_plateDetectionState.value.acceptsAssistedTap) return
        runPlateDetection(PlateDetectionMode.ASSISTED, approximateTap)
    }

    /** Updates only the ephemeral review proposal; no session calibration is changed here. */
    fun updatePlateProposal(center: ImagePoint, diameterPx: Double) {
        val proposal = _plateDetectionState.value.proposal ?: return
        val ratio = (proposal.minorAxisPx / proposal.diameterPx.coerceAtLeast(1e-6)).coerceIn(0.45, 1.0)
        updatePlateEllipse(center, diameterPx, diameterPx * ratio)
    }

    /** Updates center, elliptical axes, and orientation of the ephemeral review proposal without committing scale. */
    fun updatePlateEllipse(
        center: ImagePoint,
        majorAxisPx: Double,
        minorAxisPx: Double,
        angleRadians: Double = _plateDetectionState.value.proposal?.angleRadians ?: 0.0,
    ) {
        val state = _plateDetectionState.value
        val proposal = state.proposal ?: return
        if (state.confirming) return
        if (state.phase !in setOf(
                PlateDetectionPhase.REVIEW,
                PlateDetectionPhase.ASSISTED_FAILED,
                PlateDetectionPhase.ASSISTED_REQUIRED,
            ) || !center.x.isFinite() || !center.y.isFinite() ||
            !majorAxisPx.isFinite() || majorAxisPx <= 0.0 ||
            !minorAxisPx.isFinite() || minorAxisPx <= 0.0 ||
            !angleRadians.isFinite()
        ) return
        val (normMajor, normMinor, normAngle) = normalizePlateEllipseAxes(majorAxisPx, minorAxisPx, angleRadians)
        val clamped = boundedPlateEllipseGeometry(
            center = center,
            requestedMajorAxisPx = normMajor,
            requestedMinorAxisPx = normMinor,
            angleRadians = normAngle,
            width = proposal.presentationWidth,
            height = proposal.presentationHeight,
        ) ?: return
        val (clampedCenter, clampedMajor, clampedMinor) = clamped
        if (!proposal.adjusted) {
            resetTracking()
            AppSession.clearDetectedPlateCalibration()
        }
        _plateDetectionState.update {
            it.copy(
                phase = PlateDetectionPhase.REVIEW,
                confirmError = null,
                proposal = proposal.copy(
                    center = clampedCenter,
                    diameterPx = clampedMajor,
                    minorAxisPx = clampedMinor,
                    angleRadians = normAngle,
                    perspectiveRatio = (clampedMinor / clampedMajor).coerceIn(0.0, 1.0),
                    adjusted = true,
                ),
                message = context.getString(R.string.selector_plate_adjusted),
            )
        }
    }

    /**
     * Fits a rotated plate ellipse directly from 4+ user-tapped points on the plate rim and opens
     * it in REVIEW for immediate confirmation or fine-tuning. Returns false if the tapped points
     * are degenerate (e.g. collinear) or the frame is not markable.
     */
    fun applyPlateBoundaryPoints(points: List<ImagePoint>): Boolean {
        val state = _plateDetectionState.value
        if (state.isBusy || _trackingState.value.isBusy) return false
        val display = displayState.value
        val frame = display.renderedIndex ?: return false
        if (!display.canMark) return false
        val index = AppSession.frameIndex.value ?: return false
        val identity = currentPlateRequestIdentity(frame) ?: return false
        val geometry = com.openjump.app.tracking.VideoPresentationGeometry.fromEncoded(
            index.width, index.height, index.rotationDegrees,
        )
        val fitted = fitPlateEllipseFromBoundaryPoints(points, geometry.width, geometry.height) ?: return false
        val existing = state.proposal?.takeIf {
            it.frameIndex == frame && it.ptsUs == display.renderedPtsUs && it.requestIdentity == identity
        }
        resetTracking()
        AppSession.clearDetectedPlateCalibration()
        val draft = AppSession.encoderDraft.value
        val proposal = (existing ?: PlateCalibrationProposal(
            sessionKey = draft?.sessionKey.orEmpty(),
            videoUri = AppSession.videoUri.value.toString(),
            generation = plateDetectionGeneration,
            frameIndex = frame,
            ptsUs = index.timeOf(frame),
            presentationWidth = geometry.width,
            presentationHeight = geometry.height,
            originalDetection = null,
            center = fitted.center,
            diameterPx = fitted.majorAxisPx,
            angleRadians = fitted.angleRadians,
            provenance = "USER_BOUNDARY_POINTS",
            adjusted = true,
            requiresAdjustment = true,
            requestIdentity = identity,
            minorAxisPx = fitted.minorAxisPx,
            perspectiveRatio = (fitted.minorAxisPx / fitted.majorAxisPx).coerceIn(0.0, 1.0),
        )).copy(
            generation = plateDetectionGeneration,
            originalDetection = null,
            center = fitted.center,
            diameterPx = fitted.majorAxisPx,
            minorAxisPx = fitted.minorAxisPx,
            angleRadians = fitted.angleRadians,
            perspectiveRatio = (fitted.minorAxisPx / fitted.majorAxisPx).coerceIn(0.0, 1.0),
            provenance = "USER_BOUNDARY_POINTS",
            adjusted = true,
            requiresAdjustment = true,
            requestIdentity = identity,
        )
        _plateDetectionState.value = PlateDetectionUiState(
            phase = PlateDetectionPhase.REVIEW,
            proposal = proposal,
            message = context.getString(R.string.selector_plate_adjusted),
        )
        return true
    }

    /**
     * Reopens an already confirmed plate ellipse in REVIEW preserving its exact center, axes, and
     * angle so the user can tweak it without starting over from scratch.
     */
    fun reopenPlateProposalForEdit() {
        val state = _plateDetectionState.value
        if (state.isBusy || _trackingState.value.isBusy) return
        val display = displayState.value
        val frame = display.renderedIndex ?: return
        if (!display.canMark) return
        val index = AppSession.frameIndex.value ?: return
        val identity = currentPlateRequestIdentity(frame) ?: return
        val draft = AppSession.encoderDraft.value ?: return
        val existing = state.proposal ?: return
        val geometry = com.openjump.app.tracking.VideoPresentationGeometry.fromEncoded(
            index.width, index.height, index.rotationDegrees,
        )
        invalidatePlateWork(resetPendingState = false)
        resetTracking()
        AppSession.clearDetectedPlateCalibration()
        val reopened = existing.copy(
            sessionKey = draft.sessionKey,
            videoUri = AppSession.videoUri.value.toString(),
            generation = plateDetectionGeneration,
            frameIndex = frame,
            ptsUs = index.timeOf(frame),
            presentationWidth = geometry.width,
            presentationHeight = geometry.height,
            adjusted = true,
            requiresAdjustment = true,
            requestIdentity = identity,
        )
        _plateDetectionState.value = PlateDetectionUiState(
            phase = PlateDetectionPhase.REVIEW,
            proposal = reopened,
            message = context.getString(R.string.selector_plate_adjusted),
        )
    }

    fun adjustPlateDiameter(deltaPx: Double) {
        val proposal = _plateDetectionState.value.proposal ?: return
        updatePlateProposal(proposal.center, proposal.diameterPx + deltaPx)
    }

    /**
     * Explicit human confirmation of an unadjusted proposal that requested adjustment
     * (e.g. a gradient-circle fallback or manual circle that already sits on the plate rim).
     * Commits through the manual provenance branch without inventing automatic confidence.
     */
    fun acceptUnadjustedPlateProposal(
        autoStartTracking: Boolean = true,
        trackPlate: Boolean = true,
    ) {
        val state = _plateDetectionState.value
        val proposal = state.proposal ?: return
        if (state.phase != PlateDetectionPhase.REVIEW || state.confirming ||
            !proposal.isWithinPresentationBounds || !proposal.requiresAdjustment || proposal.adjusted ||
            _trackingState.value.isBusy || _exportState.value.blocksViewer
        ) return
        _plateDetectionState.update {
            it.copy(proposal = proposal.copy(adjusted = true))
        }
        confirmPlateProposal(autoStartTracking = autoStartTracking, trackPlate = trackPlate)
    }

    /**
     * Commits only after the exact anchored frame is rendered again and the proposal is valid.
     *
     * When [trackPlate] is true (default), initializes tracking on the confirmed plate center;
     * when [autoStartTracking] is also true, launches tracking immediately.
     * When [trackPlate] is false, commits only the metric scale so the user can tap any free
     * point in the video (e.g. an empty barbell sleeve, pull-up hip/belt, or dumbbell).
     */
    fun confirmPlateProposal(
        autoStartTracking: Boolean = false,
        trackPlate: Boolean = true,
    ) {
        val state = _plateDetectionState.value
        val proposal = state.proposal ?: return
        if (!state.canConfirm || _trackingState.value.isBusy || _exportState.value.blocksViewer) return
        val display = displayState.value
        val uri = AppSession.videoUri.value ?: return
        val index = AppSession.frameIndex.value ?: return
        val draft = AppSession.encoderDraft.value ?: return
        if (proposal.sessionKey != draft.sessionKey || proposal.videoUri != uri.toString() ||
            proposal.generation != plateDetectionGeneration || proposal.frameIndex != display.renderedIndex ||
            proposal.ptsUs != display.renderedPtsUs || !display.canMark ||
            proposal.frameIndex !in 0 until index.frameCount || proposal.ptsUs != index.timeOf(proposal.frameIndex)
        ) {
            invalidatePlateProposal()
            return
        }
        if (!trackPlate) {
            val requestIdentity = proposal.requestIdentity
            if (requestIdentity != null && !isCurrentRequest(requestIdentity)) {
                invalidatePlateProposal()
                return
            }
            if (proposal.adjusted || proposal.requiresAdjustment) {
                AppSession.applyManualPlateCircle(
                    center = proposal.center,
                    diameterPx = proposal.diameterPx,
                    angleRadians = proposal.angleRadians,
                    visibleFrameIndex = proposal.frameIndex,
                    minorAxisPx = proposal.minorAxisPx,
                )
            } else {
                val detection = proposal.originalDetection ?: return
                AppSession.applyPlateDetection(detection, proposal.frameIndex)
            }
            val committedDetection = committedPlateDetectionForConfirm(proposal)
            _plateDetectionState.value = stateAfterCommit(proposal, committedDetection)
            resetTracking()
            return
        }
        _plateDetectionState.update { it.copy(confirming = true, confirmError = null) }
        val generation = proposal.generation
        val requestIdentity = proposal.requestIdentity
        plateDetectionJob?.cancel()
        plateDetectionJob = viewModelScope.launch {
            var source: TrackingFrameSource? = null
            var committed = false
            try {
                val activeSource = MediaCodecTrackingFrameSource(
                    context = context,
                    uri = uri,
                    index = index,
                    maximumTrackingDimension = TrackingDeviceProfile.recommendedTrackingDimension(context),
                )
                source = activeSource
                val decoded = withContext(Dispatchers.IO) { activeSource.frameAt(proposal.frameIndex) }
                if (!isCurrentProposal(proposal, generation, decoded.frameIndex, requestIdentity)) return@launch
                if (proposal.adjusted || proposal.requiresAdjustment) {
                    AppSession.applyManualPlateCircle(
                        center = proposal.center,
                        diameterPx = proposal.diameterPx,
                        angleRadians = proposal.angleRadians,
                        visibleFrameIndex = proposal.frameIndex,
                        minorAxisPx = proposal.minorAxisPx,
                    )
                } else {
                    val detection = proposal.originalDetection ?: return@launch
                    AppSession.applyPlateDetection(detection, proposal.frameIndex)
                }
                val committedDetection = committedPlateDetectionForConfirm(proposal)
                _plateDetectionState.value = stateAfterCommit(proposal, committedDetection)
                committed = true
                initializeTrackingTarget(
                    point = proposal.center,
                    decodedSeedFrame = decoded,
                    autoStartTracking = autoStartTracking,
                    usePlateEllipse = true,
                )
            } catch (_: CancellationException) {
                // A newer proposal owns the state.
            } catch (error: Exception) {
                if (debugLoggingEnabled) Log.w(PLATE_DETECTION_TAG, "Plate confirmation failed", error)
                if (isCurrentProposal(proposal, generation, proposal.frameIndex, requestIdentity)) {
                    val baseMessage = context.getString(R.string.selector_plate_confirm_error)
                    val displayError = if (debugLoggingEnabled) {
                        val detail = "${error.javaClass.simpleName}: ${error.message ?: "(sin mensaje)"}"
                        "$baseMessage\n[DEBUG] ${detail.take(160)}"
                    } else {
                        baseMessage
                    }
                    _plateDetectionState.update {
                        it.copy(
                            phase = PlateDetectionPhase.REVIEW,
                            confirming = false,
                            message = baseMessage,
                            confirmError = displayError,
                        )
                    }
                }
            } finally {
                source?.close()
                if (!committed && generation == plateDetectionGeneration && _plateDetectionState.value.confirming) {
                    _plateDetectionState.update { it.copy(confirming = false) }
                }
                if (generation == plateDetectionGeneration) plateDetectionJob = null
            }
        }
    }

    private fun stateAfterCommit(proposal: PlateCalibrationProposal, detection: PlateDetection?): PlateDetectionUiState {
        val draft = AppSession.encoderDraft.value
        return PlateDetectionUiState(
            phase = PlateDetectionPhase.DETECTED,
            detection = detection,
            proposal = proposal,
            message = context.getString(R.string.selector_plate_confirmed),
            debug = PlateDetectionDebug(
                detectionMode = detection?.mode ?: PlateDetectionMode.MANUAL,
                plateDetected = detection != null,
                tapX = proposal.center.x,
                tapY = proposal.center.y,
                centerX = proposal.center.x,
                centerY = proposal.center.y,
                diameterPx = proposal.diameterPx,
                diameterCm = draft?.sessionPlateDiameterCm ?: 45.0,
                confidence = detection?.confidence,
                perspectiveRatio = detection?.perspectiveRatio,
                cmPerPixel = draft?.calibration?.metersPerPixel?.times(100.0),
                autoCalibrationAccepted = detection != null && !proposal.adjusted && !proposal.requiresAdjustment,
            ),
        )
    }

    private fun isCurrentProposal(
        proposal: PlateCalibrationProposal,
        generation: Long,
        frameIndex: Int,
        requestIdentity: PlateDetectionRequestIdentity?,
    ): Boolean {
        val display = displayState.value
        val currentIdentity = currentPlateRequestIdentity(frameIndex)
        return generation == plateDetectionGeneration && proposal.generation == generation &&
            proposal.frameIndex == frameIndex && proposal.frameIndex == display.renderedIndex &&
            proposal.ptsUs == display.renderedPtsUs && display.canMark &&
            requestIdentity != null && requestIdentity == currentIdentity &&
            proposal.requestIdentity == requestIdentity
    }

    private fun invalidatePlateWork(resetPendingState: Boolean) {
        plateDetectionGeneration++
        plateDetectionJob?.cancel()
        plateDetectionJob = null
        if (resetPendingState && _plateDetectionState.value.phase in setOf(
                PlateDetectionPhase.DETECTING_AUTO,
                PlateDetectionPhase.ASSISTED_REQUIRED,
                PlateDetectionPhase.DETECTING_ASSISTED,
                PlateDetectionPhase.REVIEW,
                PlateDetectionPhase.ASSISTED_FAILED,
            )
        ) {
            _plateDetectionState.value = PlateDetectionUiState(
                phase = PlateDetectionPhase.IDLE,
                message = context.getString(R.string.selector_plate_review_stale),
            )
        }
    }

    private fun currentPlateRequestIdentity(frameIndex: Int): PlateDetectionRequestIdentity? {
        val draft = AppSession.encoderDraft.value ?: return null
        val uri = AppSession.videoUri.value ?: return null
        val index = AppSession.frameIndex.value ?: return null
        if (frameIndex !in 0 until index.frameCount || draft.timingDecision == null) return null
        return PlateDetectionRequestIdentity(
            sessionKey = draft.sessionKey,
            videoUri = uri.toString(),
            videoUriObject = uri,
            frameIndex = frameIndex,
            ptsUs = index.timeOf(frameIndex),
            timingDecision = draft.timingDecision,
            sessionPlateDiameterCm = draft.sessionPlateDiameterCm,
            sessionGeneration = plateSessionGeneration,
            displayRequestGeneration = plateDisplayRequestGeneration,
        )
    }

    private fun isCurrentRequest(identity: PlateDetectionRequestIdentity): Boolean =
        plateDetectionRequestIsCurrent(identity, currentPlateRequestIdentity(identity.frameIndex)) &&
            displayState.value.renderedIndex == identity.frameIndex &&
            displayState.value.renderedPtsUs == identity.ptsUs && displayState.value.canMark

    private fun invalidatePlateProposal() = invalidatePlateWork(resetPendingState = true)

    fun setSessionPlateDiameterCm(value: Double) {
        if (!com.openjump.app.settings.EncoderSettings.isValidPlateDiameterCm(value)) return
        val before = _plateDetectionState.value
        if (before.confirming || _trackingState.value.isBusy) return
        val phaseBefore = before.phase
        val reviewing = phaseBefore == PlateDetectionPhase.REVIEW && before.proposal?.let {
            it.requestIdentity != null && isCurrentRequest(it.requestIdentity)
        } == true
        if (!reviewing) {
            plateDisplayRequestGeneration++
            invalidatePlateWork(resetPendingState = true)
        }
        AppSession.setSessionPlateDiameterCm(value)
        if (phaseBefore == PlateDetectionPhase.DETECTED ||
            (phaseBefore == PlateDetectionPhase.MANUAL && AppSession.encoderDraft.value?.calibration != null)
        ) {
            resetTracking()
        }
        val draft = AppSession.encoderDraft.value ?: return
        _plateDetectionState.update { state ->
            state.copy(
                proposal = if (reviewing) state.proposal?.withReferenceDiameter(value) else state.proposal,
                debug = state.debug?.copy(
                    diameterCm = draft.sessionPlateDiameterCm,
                    cmPerPixel = draft.calibration?.metersPerPixel?.times(100.0),
                    autoCalibrationAccepted = draft.automaticPlateCalibration,
                ),
            )
        }
    }

    fun confirmManualEncoderCalibration(referenceLengthM: Double) {
        AppSession.confirmCalibration(referenceLengthM)
        val draft = AppSession.encoderDraft.value ?: return
        _plateDetectionState.update { state ->
            state.copy(
                debug = state.debug?.copy(
                    cmPerPixel = draft.calibration?.metersPerPixel?.times(100.0),
                    autoCalibrationAccepted = false,
                ),
            )
        }
    }

    fun requestManualPlateCalibration() {
        if (_plateDetectionState.value.phase !in setOf(PlateDetectionPhase.DETECTED, PlateDetectionPhase.REVIEW)) return
        plateDetectionGeneration++
        plateDetectionJob?.cancel()
        AppSession.clearDetectedPlateCalibration()
        _plateDetectionState.update {
            it.copy(
                phase = PlateDetectionPhase.MANUAL,
                proposal = null,
                message = context.getString(R.string.selector_manual_mark_ab),
                manualCalibrationRequested = true,
                debug = it.debug?.copy(cmPerPixel = null, autoCalibrationAccepted = false),
            )
        }
    }

    fun useManualEncoderSelection() {
        plateDetectionGeneration++
        plateDetectionJob?.cancel()
        plateDetectionJob = null
        resetTracking()
        AppSession.useManualEncoderSelection()
        val diameterCm = AppSession.encoderDraft.value?.sessionPlateDiameterCm ?: 45.0
        _plateDetectionState.value = PlateDetectionUiState(
            phase = PlateDetectionPhase.MANUAL,
            message = context.getString(R.string.selector_manual_existing),
            debug = PlateDetectionDebug(
                detectionMode = PlateDetectionMode.MANUAL,
                plateDetected = false,
                diameterCm = diameterCm,
                fallbackReason = "manual_user_selected",
            ),
        )
    }

    fun resetPlateDetectionAutomation() {
        plateDetectionGeneration++
        plateDetectionJob?.cancel()
        plateDetectionJob = null
        resetTracking()
        _plateDetectionState.value = PlateDetectionUiState()
    }

    private fun runPlateDetection(
        mode: PlateDetectionMode,
        approximateTap: ImagePoint?,
    ) {
        val display = displayState.value
        val renderedIndex = display.renderedIndex ?: return
        if (!display.canMark || _trackingState.value.isBusy || _exportState.value.blocksViewer) return
        if (AppSession.encoderDraft.value?.timingDecision == null) return
        val uri = AppSession.videoUri.value ?: return
        val index = AppSession.frameIndex.value ?: return
        val generation = ++plateDetectionGeneration
        val requestIdentity = currentPlateRequestIdentity(renderedIndex) ?: return
        plateDetectionJob?.cancel()
        val provisional = approximateTap?.let {
            provisionalProposal(
                center = it,
                generation = generation,
                frameIndex = renderedIndex,
                ptsUs = index.timeOf(renderedIndex),
                width = if (index.rotationDegrees == 90 || index.rotationDegrees == 270) index.height else index.width,
                height = if (index.rotationDegrees == 90 || index.rotationDegrees == 270) index.width else index.height,
                requestIdentity = requestIdentity,
            )
        }
        _plateDetectionState.value = PlateDetectionUiState(
            phase = if (mode == PlateDetectionMode.AUTO) PlateDetectionPhase.DETECTING_AUTO else PlateDetectionPhase.DETECTING_ASSISTED,
            proposal = provisional,
            message = context.getString(
                if (mode == PlateDetectionMode.AUTO) {
                    R.string.selector_searching_plate
                } else {
                    R.string.selector_refining_plate
                },
            ),
        )
        plateDetectionJob = viewModelScope.launch {
            val source = MediaCodecTrackingFrameSource(
                context = context,
                uri = uri,
                index = index,
                maximumTrackingDimension = 720,
            )
            val startedNs = System.nanoTime()
            try {
                val decoded = source.frameAt(renderedIndex)
                val outcome = withContext(Dispatchers.Default) {
                    when (mode) {
                        PlateDetectionMode.AUTO -> plateDetector.detectAutomatic(decoded.image)
                        PlateDetectionMode.ASSISTED -> plateDetector.detectAssisted(
                            decoded.image,
                            decoded.toTracking(requireNotNull(approximateTap)),
                        )
                        PlateDetectionMode.MANUAL -> error("Manual mode does not invoke detection.")
                    }
                }
                if (generation != plateDetectionGeneration) return@launch
                if (!isCurrentRequest(requestIdentity)) {
                    _plateDetectionState.value = PlateDetectionUiState()
                    return@launch
                }
                handlePlateDetectionOutcome(
                    outcome = outcome,
                    mode = mode,
                    approximateTap = approximateTap,
                    decoded = decoded,
                    frameIndex = renderedIndex,
                    elapsedMs = (System.nanoTime() - startedNs) / 1_000_000.0,
                    requestIdentity = requestIdentity,
                )
            } catch (_: CancellationException) {
                // A newer attempt owns the state.
            } catch (error: Exception) {
                if (generation == plateDetectionGeneration) {
                    publishPlateFallback(
                        mode = mode,
                        approximateTap = approximateTap,
                        reason = error.message ?: context.getString(R.string.selector_geometry_error),
                        assistedFailure = mode == PlateDetectionMode.ASSISTED,
                        requestIdentity = requestIdentity,
                        frameIndex = renderedIndex,
                        presentationWidth = if (index.rotationDegrees == 90 || index.rotationDegrees == 270) index.height else index.width,
                        presentationHeight = if (index.rotationDegrees == 90 || index.rotationDegrees == 270) index.width else index.height,
                    )
                }
            } finally {
                source.close()
                if (generation == plateDetectionGeneration) plateDetectionJob = null
            }
        }
    }

    private fun handlePlateDetectionOutcome(
        outcome: PlateDetectionOutcome,
        mode: PlateDetectionMode,
        approximateTap: ImagePoint?,
        decoded: DecodedTrackingFrame,
        frameIndex: Int,
        elapsedMs: Double,
        requestIdentity: PlateDetectionRequestIdentity,
    ) {
        val currentDisplay = displayState.value
        if (!isCurrentRequest(requestIdentity) || !currentDisplay.canMark || currentDisplay.renderedIndex != frameIndex) {
            _plateDetectionState.value = PlateDetectionUiState()
            return
        }
        if (debugLoggingEnabled) {
            Log.d(
                PLATE_DETECTION_TAG,
                "mode=$mode totalMs=${String.format(Locale.US, "%.1f", elapsedMs)} " +
                    "contourScanMs=${String.format(Locale.US, "%.1f", outcome.diagnostics.contourScanMs)} " +
                    "geometricRefinementMs=${String.format(Locale.US, "%.1f", outcome.diagnostics.geometricRefinementMs)}",
            )
        }
        when (outcome) {
            is PlateDetectionOutcome.Found -> {
                val rawDetection = outcome.detection.toPresentation(
                    decoded,
                    plateDetectorConfig.minimumPerspectiveRatioForCalibration,
                )
                val rawMinorAxis = if (rawDetection.source == PlateDetectionSource.GRADIENT_CIRCLE) {
                    rawDetection.diameterPx
                } else {
                    rawDetection.ellipseMinorAxisPx.coerceAtMost(rawDetection.diameterPx)
                }
                val outOfBounds = !isPlateEllipseWithinFrame(
                    center = rawDetection.center,
                    majorAxisPx = rawDetection.diameterPx,
                    minorAxisPx = rawMinorAxis,
                    angleRadians = rawDetection.ellipseAngleRadians,
                    frameWidth = decoded.presentationWidth,
                    frameHeight = decoded.presentationHeight,
                )
                val clamped = if (outOfBounds) {
                    boundedPlateEllipseGeometry(
                        center = rawDetection.center,
                        requestedMajorAxisPx = rawDetection.diameterPx,
                        requestedMinorAxisPx = rawMinorAxis,
                        angleRadians = rawDetection.ellipseAngleRadians,
                        width = decoded.presentationWidth,
                        height = decoded.presentationHeight,
                    )
                } else {
                    null
                }
                val center = clamped?.first ?: rawDetection.center
                val diameterPx = clamped?.second ?: rawDetection.diameterPx
                val minorAxisPx = clamped?.third ?: rawMinorAxis
                val perspectiveRatio = if (rawDetection.source == PlateDetectionSource.GRADIENT_CIRCLE) {
                    1.0
                } else if (clamped != null) {
                    (minorAxisPx / diameterPx).coerceIn(0.0, 1.0)
                } else {
                    rawDetection.perspectiveRatio
                }
                val clampShiftRatio = if (clamped != null && rawDetection.diameterPx > 0.0) {
                    maxOf(
                        hypot(center.x - rawDetection.center.x, center.y - rawDetection.center.y),
                        kotlin.math.abs(diameterPx - rawDetection.diameterPx),
                    ) / rawDetection.diameterPx
                } else {
                    0.0
                }
                val significantBorderClamp = clamped != null && clampShiftRatio >= 0.08
                val detection = if (clamped != null) {
                    rawDetection.copy(
                        center = center,
                        diameterPx = diameterPx,
                        ellipseMajorAxisPx = diameterPx,
                        ellipseMinorAxisPx = minorAxisPx,
                        perspectiveRatio = perspectiveRatio,
                        autoCalibrationAccepted = rawDetection.autoCalibrationAccepted && !significantBorderClamp,
                    )
                } else {
                    rawDetection
                }
                val draft = checkNotNull(AppSession.encoderDraft.value)
                val proposal = PlateCalibrationProposal(
                    sessionKey = draft.sessionKey,
                    videoUri = AppSession.videoUri.value.toString(),
                    generation = plateDetectionGeneration,
                    frameIndex = frameIndex,
                    ptsUs = AppSession.frameIndex.value?.timeOf(frameIndex) ?: 0L,
                    presentationWidth = decoded.presentationWidth,
                    presentationHeight = decoded.presentationHeight,
                    originalDetection = detection,
                    center = detection.center,
                    diameterPx = detection.diameterPx,
                    angleRadians = detection.ellipseAngleRadians,
                    provenance = detection.source.name,
                    adjusted = false,
                    requiresAdjustment = !detection.autoCalibrationAccepted,
                    requestIdentity = requestIdentity,
                    minorAxisPx = minorAxisPx,
                    perspectiveRatio = perspectiveRatio,
                )
                val debug = PlateDetectionDebug(
                    detectionMode = mode,
                    plateDetected = true,
                    tapX = approximateTap?.x,
                    tapY = approximateTap?.y,
                    centerX = detection.center.x,
                    centerY = detection.center.y,
                    diameterPx = detection.diameterPx,
                    diameterCm = draft.sessionPlateDiameterCm,
                    confidence = detection.confidence,
                    perspectiveRatio = detection.perspectiveRatio,
                    cmPerPixel = draft.calibration?.metersPerPixel?.times(100.0),
                    autoCalibrationAccepted = detection.autoCalibrationAccepted,
                )
                _plateDetectionState.value = PlateDetectionUiState(
                    phase = PlateDetectionPhase.REVIEW,
                    detection = detection,
                    proposal = proposal,
                    message = context.getString(
                        if (detection.autoCalibrationAccepted) {
                            R.string.selector_plate_review_ready
                        } else if (isObliquePlateOverrideEligible(proposal)) {
                            R.string.encoder_reference_oblique
                        } else {
                            R.string.selector_plate_manual_needed
                        },
                    ),
                    debug = debug,
                )
                if (debugLoggingEnabled) {
                    Log.d(
                        PLATE_DETECTION_TAG,
                        "mode=$mode elapsedMs=${String.format(Locale.US, "%.1f", elapsedMs)} " +
                            "candidates=${outcome.candidateCount} center=${detection.center} " +
                            "diameterPx=${String.format(Locale.US, "%.1f", detection.diameterPx)} " +
                            "confidence=${String.format(Locale.US, "%.3f", detection.confidence)} " +
                            "perspectiveRatio=${String.format(Locale.US, "%.3f", detection.perspectiveRatio)} " +
                            "autoCalibrationAccepted=${detection.autoCalibrationAccepted}",
                    )
                }
                // Detection is review-only. Calibration and tracking start only after confirmation.
            }

            is PlateDetectionOutcome.Ambiguous -> publishPlateFallback(
                mode = mode,
                approximateTap = approximateTap,
                reason = "Hay varios candidatos similares (${outcome.candidateCount}).",
                assistedFailure = mode == PlateDetectionMode.ASSISTED,
                requestIdentity = requestIdentity,
                decoded = decoded,
                frameIndex = frameIndex,
            )

            is PlateDetectionOutcome.NotFound -> publishPlateFallback(
                mode = mode,
                approximateTap = approximateTap,
                reason = outcome.reason,
                assistedFailure = mode == PlateDetectionMode.ASSISTED,
                requestIdentity = requestIdentity,
                decoded = decoded,
                frameIndex = frameIndex,
            )
        }
    }

    private fun publishPlateFallback(
        mode: PlateDetectionMode,
        approximateTap: ImagePoint?,
        reason: String,
        assistedFailure: Boolean,
        requestIdentity: PlateDetectionRequestIdentity,
        decoded: DecodedTrackingFrame? = null,
        frameIndex: Int? = null,
        presentationWidth: Int? = null,
        presentationHeight: Int? = null,
    ) {
        val diameterCm = AppSession.encoderDraft.value?.sessionPlateDiameterCm ?: 45.0
        val proposal = approximateTap?.let {
            provisionalProposal(
                center = it,
                generation = plateDetectionGeneration,
                frameIndex = frameIndex ?: AppSession.currentFrameIndex.value,
                ptsUs = AppSession.frameIndex.value?.timeOf(frameIndex ?: AppSession.currentFrameIndex.value) ?: 0L,
                width = decoded?.presentationWidth ?: presentationWidth ?: 1,
                height = decoded?.presentationHeight ?: presentationHeight ?: 1,
                requestIdentity = requestIdentity,
            )
        }
        _plateDetectionState.value = PlateDetectionUiState(
            phase = if (assistedFailure) PlateDetectionPhase.ASSISTED_FAILED else PlateDetectionPhase.ASSISTED_REQUIRED,
            proposal = proposal,
            message = context.getString(
                if (assistedFailure) {
                    R.string.selector_plate_failed
                } else {
                    R.string.selector_plate_tap_needed
                },
            ),
            debug = PlateDetectionDebug(
                detectionMode = mode,
                plateDetected = false,
                tapX = approximateTap?.x,
                tapY = approximateTap?.y,
                diameterCm = diameterCm,
                fallbackReason = reason,
            ),
        )
        if (debugLoggingEnabled) Log.d(PLATE_DETECTION_TAG, "mode=$mode plateDetected=false")
    }

    private fun provisionalProposal(
        center: ImagePoint,
        generation: Long,
        frameIndex: Int,
        ptsUs: Long,
        width: Int,
        height: Int,
        requestIdentity: PlateDetectionRequestIdentity? = null,
    ): PlateCalibrationProposal {
        val safeWidth = width.coerceAtLeast(1)
        val safeHeight = height.coerceAtLeast(1)
        val (safeCenter, diameter) = boundedPlateProposalGeometry(
            center, minOf(safeWidth, safeHeight) * 0.18, safeWidth, safeHeight,
        ) ?: (ImagePoint(safeWidth / 2.0, safeHeight / 2.0) to 8.0)
        val draft = AppSession.encoderDraft.value
        return PlateCalibrationProposal(
            sessionKey = draft?.sessionKey.orEmpty(),
            videoUri = AppSession.videoUri.value.toString(),
            generation = generation,
            frameIndex = frameIndex,
            ptsUs = ptsUs,
            presentationWidth = safeWidth,
            presentationHeight = safeHeight,
            originalDetection = null,
            center = safeCenter,
            diameterPx = diameter,
            angleRadians = 0.0,
            provenance = "ASSISTED_TAP",
            adjusted = false,
            requiresAdjustment = true,
            requestIdentity = requestIdentity,
        )
    }

    /**
     * Initializes from the exact frame confirmed on the SurfaceView. [point] is expressed in
     * full-resolution presentation coordinates, never in Compose or reduced tracking pixels.
     * Normally treated as a universal free tracking target, except when completing a plate-mode
     * start re-anchor fallback ([TrackingUiState.awaitingManualStartTap] with `targetsPlate = true`),
     * which preserves the calibrated plate ellipse tracker.
     */
    fun selectTrackingTarget(point: ImagePoint) {
        val state = _trackingState.value
        val preservePlate = state.phase == TrackingPhase.READY && state.targetsPlate && state.awaitingManualStartTap
        initializeTrackingTarget(point = point, decodedSeedFrame = null, usePlateEllipse = preservePlate)
    }

    private fun calibratedPlateEllipseInTrackingPx(
        trackingWidth: Int,
        trackingHeight: Int,
        presentationWidth: Int,
        presentationHeight: Int,
        usePlateEllipse: Boolean,
    ): PlateEllipseTarget? {
        if (!usePlateEllipse) return null
        val draft = AppSession.encoderDraft.value ?: return null
        if (presentationWidth <= 1 || presentationHeight <= 1 || trackingWidth <= 1 || trackingHeight <= 1) {
            return null
        }
        val scaleX = (trackingWidth - 1.0) / (presentationWidth - 1.0)
        val scaleY = (trackingHeight - 1.0) / (presentationHeight - 1.0)

        val perspective = draft.calibration?.perspective ?: draft.plateDetection?.perspectiveModel()
        if (perspective != null) {
            val scaled = perspective.scaled(scaleX, scaleY)
            return PlateEllipseTarget(
                semiMajorPx = scaled.semiMajorPx,
                semiMinorPx = scaled.semiMinorPx,
                angleRadians = scaled.angleRadians,
            )
        }

        val presentationDiameter = draft.plateDetection?.diameterPx ?: return null
        if (!presentationDiameter.isFinite() || presentationDiameter <= 0.0) return null
        return PlateEllipseTarget.circular(presentationDiameter * 0.5 * (scaleX + scaleY))
    }

    private fun createTrackingSource(
        uri: Uri,
        index: VideoFrameIndex,
        performanceProfiler: TrackingPerformanceProfiler,
        seedFrameIndex: Int,
        originalPreviewObserver: (Int, Long, Bitmap, Int) -> Unit,
    ): TrackingFrameSource {
        val debugFactory = trackingSourceFactory?.takeIf { debugLoggingEnabled }
        if (debugFactory != null) {
            return debugFactory.create(
                context, uri, index, performanceProfiler, seedFrameIndex, originalPreviewObserver,
            )
        }
        return MediaCodecTrackingFrameSource(
            context = context,
            uri = uri,
            index = index,
            maximumTrackingDimension = TrackingDeviceProfile.recommendedTrackingDimension(context),
            performanceProfiler = performanceProfiler,
            previewObserver = originalPreviewObserver,
        )
    }

    /** Sets the optional pre-calibration start bound (by handle drag or at the current frame). */
    fun setPreCalibrationStartFrame(frameIndex: Int? = null) {
        val index = AppSession.frameIndex.value ?: return
        val last = index.frameCount - 1
        if (last <= 0) return
        val target = frameIndex ?: run {
            if (!displayState.value.canMark) return
            displayState.value.renderedIndex ?: return
        }
        val currentEnd = _trimDraft.value.endFrameIndex?.coerceIn(1, last) ?: last
        val clampedStart = target.coerceIn(0, (currentEnd - 1).coerceAtLeast(0))
        _trimDraft.update { it.copy(startFrameIndex = clampedStart) }
        if (frameIndex != null) {
            scrubToFrame(clampedStart)
        }
    }

    /** Sets the optional pre-calibration end bound (by handle drag or at the current frame). */
    fun setPreCalibrationEndFrame(frameIndex: Int? = null) {
        val index = AppSession.frameIndex.value ?: return
        val last = index.frameCount - 1
        if (last <= 0) return
        val target = frameIndex ?: run {
            if (!displayState.value.canMark) return
            displayState.value.renderedIndex ?: return
        }
        val currentStart = _trimDraft.value.startFrameIndex.coerceIn(0, (last - 1).coerceAtLeast(0))
        val clampedEnd = target.coerceIn((currentStart + 1).coerceAtMost(last), last)
        _trimDraft.update { it.copy(endFrameIndex = if (clampedEnd >= last) null else clampedEnd) }
        if (frameIndex != null) {
            scrubToFrame(clampedEnd)
        }
    }

    /** Resets optional pre-calibration trim bounds back to the full video. */
    fun clearPreCalibrationTrim() {
        _trimDraft.value = EncoderTrimDraft()
    }

    /**
     * When moving from Step 1 (trim) to Step 2 (calibration), jump to the configured start frame
     * (including frame 0 if the user scrubbed/played ahead to preview or mark the end frame) so
     * calibration always anchors at the opening frame of the selected window.
     */
    fun jumpToPreCalibrationStartIfNeeded() {
        val start = _trimDraft.value.startFrameIndex
        val index = AppSession.frameIndex.value ?: return
        if (start in 0 until index.frameCount && displayState.value.requestedIndex != start) {
            jumpToFrame(start)
        }
    }

    /**
     * Stops the READY range at the frame the user is actually seeing.
     *
     * Only a paused, settled, canonical frame strictly after the seed is accepted: a seeking or
     * stale render, a mismatched PTS or an empty window cannot be committed. Replacing an existing
     * end is the same call; the default end (last indexed frame) is represented by null.
     */
    fun setTrackingEndFrame() {
        val state = _trackingState.value
        if (state.phase != TrackingPhase.READY || state.reanchoringStart) return
        val display = displayState.value
        val rendered = display.renderedIndex ?: return
        val index = AppSession.frameIndex.value ?: return
        val canonicalPtsUs = try { index.timeOf(rendered) } catch (_: Exception) { null }
        if (!canCommitEncoderTrackingEnd(
                readyPhase = true,
                seedFrameIndex = state.seedFrameIndex,
                renderedFrameIndex = rendered,
                requestedFrameIndex = display.requestedIndex,
                canMark = display.canMark,
                renderedPtsUs = display.renderedPtsUs,
                canonicalPtsUs = canonicalPtsUs,
                lastFrameIndex = index.frameCount - 1,
            )
        ) return
        _trackingState.update { it.copy(endFrameIndex = rendered) }
    }

    /** Live handle drag for the READY end bound: clamps strictly after seed and scrubs preview. */
    fun setTrackingEndFrameAt(frameIndex: Int) {
        val state = _trackingState.value
        if (state.phase != TrackingPhase.READY || state.reanchoringStart) return
        val seed = state.seedFrameIndex ?: return
        val last = (AppSession.frameIndex.value?.frameCount ?: return) - 1
        if (last <= seed) return
        val clamped = frameIndex.coerceIn(seed + 1, last)
        _trackingState.update { it.copy(endFrameIndex = if (clamped >= last) null else clamped) }
        scrubToFrame(clamped)
    }

    fun clearTrackingEndFrame() {
        if (_trackingState.value.phase != TrackingPhase.READY) return
        _trimDraft.update { it.copy(endFrameIndex = null) }
        _trackingState.update { it.copy(endFrameIndex = null) }
    }

    fun cancelManualStartReanchor() {
        _trackingState.update {
            if (it.phase == TrackingPhase.READY && it.awaitingManualStartTap) {
                it.copy(awaitingManualStartTap = false)
            } else it
        }
    }

    /**
     * Moves the READY start frame to the currently settled frame.
     *
     * For plate-tracked sessions, tries to automatically re-lock the calibrated plate in this
     * frame (assisted near the previous position, then full-frame fallback) while preserving
     * `usePlateEllipse = true`. If automatic re-lock is not confident, or in free-point mode,
     * enters [TrackingUiState.awaitingManualStartTap] so the user can finish with a single tap
     * on the video without losing their end bound or plate mode.
     */
    fun reanchorTrackingStartAtCurrentFrame() {
        val state = _trackingState.value
        if (state.phase != TrackingPhase.READY || state.reanchoringStart || _exportState.value.blocksViewer) return
        val display = displayState.value
        val rendered = display.renderedIndex ?: return
        val index = AppSession.frameIndex.value ?: return
        val uri = AppSession.videoUri.value ?: return
        val canonicalPtsUs = try { index.timeOf(rendered) } catch (_: Exception) { null }
        if (!canCommitEncoderTrackingStart(
                readyPhase = true,
                busy = state.reanchoringStart,
                seedFrameIndex = state.seedFrameIndex,
                renderedFrameIndex = rendered,
                requestedFrameIndex = display.requestedIndex,
                canMark = display.canMark,
                renderedPtsUs = display.renderedPtsUs,
                canonicalPtsUs = canonicalPtsUs,
                lastFrameIndex = index.frameCount - 1,
            )
        ) return

        if (!state.targetsPlate) {
            _trackingState.update { it.copy(awaitingManualStartTap = true) }
            return
        }

        val previousSeedPoint = state.results.firstOrNull()?.result?.sample?.point
        val referenceDiameterPx = AppSession.encoderDraft.value?.plateDetection?.diameterPx
            ?: _plateDetectionState.value.proposal?.diameterPx
        val startGeneration = trackingGeneration
        _trackingState.update { it.copy(reanchoringStart = true, awaitingManualStartTap = false) }
        viewModelScope.launch {
            var source: TrackingFrameSource? = null
            try {
                val activeSource = MediaCodecTrackingFrameSource(
                    context = context,
                    uri = uri,
                    index = index,
                    maximumTrackingDimension = TrackingDeviceProfile.recommendedTrackingDimension(context),
                )
                source = activeSource
                val decoded = withContext(Dispatchers.IO) { activeSource.frameAt(rendered) }
                val matchedPoint = withContext(Dispatchers.Default) {
                    fun acceptOutcome(outcome: PlateDetectionOutcome): ImagePoint? {
                        val found = (outcome as? PlateDetectionOutcome.Found)?.detection ?: return null
                        val presentation = found.toPresentation(
                            decoded,
                            plateDetectorConfig.minimumPerspectiveRatioForCalibration,
                        )
                        return if (isAutoRelockPlateConsistent(
                                detectedDiameterPx = presentation.diameterPx,
                                referenceDiameterPx = referenceDiameterPx,
                                confidence = presentation.confidence,
                            )
                        ) {
                            presentation.center
                        } else {
                            null
                        }
                    }
                    val assisted = previousSeedPoint?.let { prev ->
                        acceptOutcome(plateDetector.detectAssisted(decoded.image, decoded.toTracking(prev)))
                    }
                    assisted ?: acceptOutcome(plateDetector.detectAutomatic(decoded.image))
                }
                val liveState = _trackingState.value
                val liveDisplay = displayState.value
                if (startGeneration != trackingGeneration ||
                    liveState.phase != TrackingPhase.READY ||
                    liveDisplay.renderedIndex != rendered ||
                    !liveDisplay.canMark
                ) {
                    _trackingState.update { it.copy(reanchoringStart = false) }
                    return@launch
                }
                if (matchedPoint != null) {
                    _trackingState.update { it.copy(reanchoringStart = false, awaitingManualStartTap = false) }
                    initializeTrackingTarget(
                        point = matchedPoint,
                        decodedSeedFrame = decoded,
                        autoStartTracking = false,
                        usePlateEllipse = true,
                    )
                } else {
                    _trackingState.update { it.copy(reanchoringStart = false, awaitingManualStartTap = true) }
                }
            } catch (_: CancellationException) {
                _trackingState.update { it.copy(reanchoringStart = false) }
            } catch (_: Exception) {
                if (startGeneration == trackingGeneration && _trackingState.value.phase == TrackingPhase.READY) {
                    _trackingState.update { it.copy(reanchoringStart = false, awaitingManualStartTap = true) }
                }
            } finally {
                source?.close()
            }
        }
    }

    fun resumeTrackingAfterLoss(point: ImagePoint) {
        val currentState = _trackingState.value
        if (!currentState.canResumeAfterLoss) return
        val display = displayState.value
        val renderedIndex = display.renderedIndex ?: return
        if (!display.canMark || currentState.isBusy || _exportState.value.blocksViewer) return
        val lostIndex = currentState.lostFrameIndex ?: return
        if (renderedIndex < lostIndex) return
        val uri = AppSession.videoUri.value ?: return
        val index = AppSession.frameIndex.value ?: return
        val priorResults = currentState.results

        disposeOfflineTracker()
        val generation = ++trackingGeneration
        trackingSessionKey = AppSession.encoderDraft.value?.sessionKey
        trackingVideoUri = uri.toString()
        _trackingState.value = currentState.copy(
            phase = TrackingPhase.INITIALIZING,
            message = context.getString(R.string.selector_tracking_initializing),
            processingPreview = null,
        )
        trackingJob = viewModelScope.launch {
            try {
                val performanceProfiler = TrackingPerformanceProfiler()
                var lastPreviewCopyMs = 0L
                val originalPreviewObserver: (Int, Long, Bitmap, Int) -> Unit = { frame, pts, borrowed, rotation ->
                    val now = SystemClock.uptimeMillis()
                    val shouldCopy = frame == index.frameCount - 1 ||
                        ((frame - renderedIndex) % PROGRESS_UPDATE_INTERVAL == 0 &&
                            now - lastPreviewCopyMs >= PREVIEW_COPY_MIN_INTERVAL_MS)
                    if (shouldCopy && trackingPreviewVisible && generation == trackingGeneration &&
                        _trackingState.value.phase == TrackingPhase.PROCESSING
                    ) {
                        lastPreviewCopyMs = now
                        val owned = copyTrackingPreview(borrowed, rotation)
                        if (trackingPreviewVisible && generation == trackingGeneration &&
                            _trackingState.value.phase == TrackingPhase.PROCESSING
                        ) {
                            pendingTrackingPreview = PendingTrackingPreview(generation, frame, pts, owned)
                        } else owned.recycle()
                    }
                }
                val trackingSource = createTrackingSource(
                    uri = uri,
                    index = index,
                    performanceProfiler = performanceProfiler,
                    seedFrameIndex = renderedIndex,
                    originalPreviewObserver = originalPreviewObserver,
                )
                val trackingDimension = TrackingDeviceProfile.recommendedTrackingDimension(context)
                val presentation = com.openjump.app.tracking.VideoPresentationGeometry.fromEncoded(
                    index.width,
                    index.height,
                    index.rotationDegrees,
                )
                val (expectedWidth, expectedHeight) = VideoFrameSafety.checkedGraySize(
                    presentation.width,
                    presentation.height,
                    trackingDimension,
                )
                val plateEllipseTracking = calibratedPlateEllipseInTrackingPx(
                    trackingWidth = expectedWidth,
                    trackingHeight = expectedHeight,
                    presentationWidth = presentation.width,
                    presentationHeight = presentation.height,
                    usePlateEllipse = currentState.targetsPlate,
                )
                val runner = OfflineVideoTracker(
                    source = trackingSource,
                    tracker = PyramidalKltMotionTracker(
                        config = PyramidalKltMotionTracker.Config(
                            targetDiameterPx = plateEllipseTracking?.majorDiameterPx,
                            targetEllipse = plateEllipseTracking,
                            enableCircularReanchor = plateEllipseTracking != null,
                        ),
                        performanceProfiler = performanceProfiler,
                    ),
                    performanceProfiler = performanceProfiler,
                )
                offlineTracker = runner
                val resumed = withContext(Dispatchers.Default) {
                    runner.resumeFrom(renderedIndex, point, priorResults)
                }
                if (generation != trackingGeneration) return@launch
                if (resumed.result.sample.status == TrackingStatus.LOST) {
                    runner.close()
                    if (offlineTracker === runner) offlineTracker = null
                    trackingJob = null
                    _trackingState.value = currentState.copy(
                        message = context.getString(R.string.selector_tracking_no_valid_point),
                    )
                } else {
                    _trackingState.value = TrackingUiState(
                        phase = TrackingPhase.READY,
                        results = runner.results,
                        message = context.getString(R.string.selector_tracking_initialized),
                        endFrameIndex = currentState.endFrameIndex?.takeIf { it > renderedIndex },
                        targetsPlate = plateEllipseTracking != null,
                    )
                }
            } catch (_: CancellationException) {
                // A new selection/reset owns the next state.
            } catch (_: Exception) {
                if (generation == trackingGeneration) {
                    offlineTracker?.close()
                    offlineTracker = null
                    trackingJob = null
                    _trackingState.value = currentState.copy(
                        message = context.getString(R.string.selector_tracking_init_error),
                    )
                }
            }
        }
    }

    private fun initializeTrackingTarget(
        point: ImagePoint,
        decodedSeedFrame: DecodedTrackingFrame?,
        autoStartTracking: Boolean = false,
        usePlateEllipse: Boolean = false,
    ) {
        val display = displayState.value
        val renderedIndex = display.renderedIndex ?: return
        if (!display.canMark || _trackingState.value.isBusy || _exportState.value.blocksViewer) return
        val uri = AppSession.videoUri.value ?: return
        val index = AppSession.frameIndex.value ?: return

        disposeOfflineTracker()
        val generation = ++trackingGeneration
        // Capture the current end BEFORE the transition to INITIALIZING: that transition replaces
        // the state (and its endFrameIndex), so reading it inside the coroutine always saw null.
        // The captured end is reused only for the same session/video, never across a reseed target.
        val previousTrackingState = _trackingState.value
        val previousSessionKey = trackingSessionKey
        val previousVideoUri = trackingVideoUri
        trackingSessionKey = AppSession.encoderDraft.value?.sessionKey
        trackingVideoUri = AppSession.videoUri.value?.toString()
        _trackingState.value = TrackingUiState(phase = TrackingPhase.INITIALIZING, targetsPlate = usePlateEllipse)
        trackingJob = viewModelScope.launch {
            try {
                val performanceProfiler = TrackingPerformanceProfiler()
                var lastPreviewCopyMs = 0L
                val originalPreviewObserver: (Int, Long, Bitmap, Int) -> Unit = { frame, pts, borrowed, rotation ->
                    val now = SystemClock.uptimeMillis()
                    val shouldCopy = frame == index.frameCount - 1 ||
                        ((frame - renderedIndex) % PROGRESS_UPDATE_INTERVAL == 0 &&
                            now - lastPreviewCopyMs >= PREVIEW_COPY_MIN_INTERVAL_MS)
                    if (shouldCopy && trackingPreviewVisible && generation == trackingGeneration &&
                        _trackingState.value.phase == TrackingPhase.PROCESSING
                    ) {
                        lastPreviewCopyMs = now
                        val owned = copyTrackingPreview(borrowed, rotation)
                        if (trackingPreviewVisible && generation == trackingGeneration &&
                            _trackingState.value.phase == TrackingPhase.PROCESSING
                        ) {
                            pendingTrackingPreview = PendingTrackingPreview(generation, frame, pts, owned)
                        } else owned.recycle() // Never published/drawn.
                    }
                }
                val trackingSource = createTrackingSource(
                    uri = uri,
                    index = index,
                    performanceProfiler = performanceProfiler,
                    seedFrameIndex = renderedIndex,
                    originalPreviewObserver = originalPreviewObserver,
                )
                val trackingDimension = TrackingDeviceProfile.recommendedTrackingDimension(context)
                val presentation = com.openjump.app.tracking.VideoPresentationGeometry.fromEncoded(
                    index.width,
                    index.height,
                    index.rotationDegrees,
                )
                val (expectedWidth, expectedHeight) = VideoFrameSafety.checkedGraySize(
                    presentation.width,
                    presentation.height,
                    trackingDimension,
                )
                val plateEllipseTracking = calibratedPlateEllipseInTrackingPx(
                    trackingWidth = expectedWidth,
                    trackingHeight = expectedHeight,
                    presentationWidth = presentation.width,
                    presentationHeight = presentation.height,
                    usePlateEllipse = usePlateEllipse,
                )
                val runner = OfflineVideoTracker(
                    source = trackingSource,
                    tracker = PyramidalKltMotionTracker(
                        config = PyramidalKltMotionTracker.Config(
                            targetDiameterPx = plateEllipseTracking?.majorDiameterPx,
                            targetEllipse = plateEllipseTracking,
                            enableCircularReanchor = plateEllipseTracking != null,
                        ),
                        performanceProfiler = performanceProfiler,
                    ),
                    performanceProfiler = performanceProfiler,
                )
                offlineTracker = runner
                val initial = withContext(Dispatchers.Default) {
                    val reusableSeed = decodedSeedFrame?.takeIf {
                        it.frameIndex == renderedIndex &&
                            it.image.width == expectedWidth &&
                            it.image.height == expectedHeight
                    }
                    if (reusableSeed != null) {
                        runner.initialize(reusableSeed, point)
                    } else {
                        runner.initialize(renderedIndex, point)
                    }
                }
                if (generation != trackingGeneration) return@launch
                val lost = initial.result.sample.status == TrackingStatus.LOST
                if (lost) {
                    // A seed without any valid point is recoverable, not a completed/lost
                    // trajectory: keep step 3 and its review actions unavailable.
                    val results = runner.results
                    runner.close()
                    if (offlineTracker === runner) offlineTracker = null
                    trackingJob = null
                    _trackingState.value = TrackingUiState(
                        phase = TrackingPhase.ERROR,
                        results = results,
                        message = context.getString(R.string.selector_tracking_no_valid_point),
                        targetsPlate = plateEllipseTracking != null,
                    )
                } else {
                    // Keep a custom end from either the previous READY state or the optional
                    // pre-calibration trim when the new start still leaves a valid, non-empty
                    // window in this same video; otherwise the default (last frame) applies.
                    val sameSession = previousSessionKey == trackingSessionKey && previousVideoUri == trackingVideoUri
                    val previousEnd = if (sameSession && previousTrackingState.phase == TrackingPhase.READY) {
                        previousTrackingState.endFrameIndex
                    } else {
                        previousTrackingState.endFrameIndex?.takeIf { sameSession } ?: _trimDraft.value.endFrameIndex
                    }
                    _trackingState.value = TrackingUiState(
                        phase = TrackingPhase.READY,
                        results = runner.results,
                        message = context.getString(R.string.selector_tracking_initialized),
                        endFrameIndex = previousEnd?.takeIf {
                            it > renderedIndex && it < index.frameCount
                        },
                        targetsPlate = plateEllipseTracking != null,
                    )
                    if (autoStartTracking) {
                        startTracking()
                    }
                }
            } catch (_: CancellationException) {
                // A new selection/reset owns the next state.
            } catch (error: Exception) {
                if (debugLoggingEnabled) Log.w(TRACKING_PERFORMANCE_TAG, "Tracking processing failed", error)
                if (generation == trackingGeneration) {
                    offlineTracker?.close()
                    offlineTracker = null
                    trackingJob = null
                    _trackingState.value = TrackingUiState(
                        phase = TrackingPhase.ERROR,
                        message = context.getString(R.string.selector_tracking_init_error),
                    )
                }
            }
        }
    }

    fun startTracking() {
        val runner = offlineTracker ?: return
        if (!canUseConfirmedPlateCalibration(_plateDetectionState.value.phase, AppSession.encoderDraft.value)) return
        if (!_trackingState.value.canStart) return
        val index = AppSession.frameIndex.value ?: return
        // Resolve the inclusive READY range from the canonical PTS: the end defaults to the last
        // frame and must be strictly after the seed, so a single-frame video can never publish an
        // empty tracking run that only contains the seed.
        val range = resolveEncoderTrackingRange(
            seedFrameIndex = _trackingState.value.seedFrameIndex,
            endFrameIndex = _trackingState.value.endFrameIndex,
            frameTimesUs = index.frameTimesUs,
        ) ?: return
        val generation = trackingGeneration
        val endFrameIndex = range.endFrameIndex
        trackingJob = viewModelScope.launch {
            pendingTrackingPreview = null
            pausePlayback()
            val trackingStartNs = System.nanoTime()
            // ETA estimator lives in this coroutine only and is updated outside _trackingState.update
            // so CAS retries can never double-advance state and cancelled runs never leak into the next.
            val etaEstimator = TrackingEtaEstimator()
            _trackingState.update { it.copy(phase = TrackingPhase.PROCESSING, progress = 0f, estimatedRemainingMs = null, message = null, processingPreview = null) }
            try {
                val finalResults = withContext(Dispatchers.Default) {
                    runner.trackRemaining(endFrameIndex = endFrameIndex) { result, processed, total ->
                        val shouldPublish = processed == total || processed % PROGRESS_UPDATE_INTERVAL == 0 ||
                            result.result.sample.status == TrackingStatus.LOST
                        if (shouldPublish && generation == trackingGeneration) {
                            val results = runner.results
                            val pending = pendingTrackingPreview?.takeIf {
                                it.generation == generation && it.frameIndex == result.frameIndex && it.ptsUs == result.result.sample.timestampUs
                            }
                            val elapsedMs = (System.nanoTime() - trackingStartNs) / 1_000_000L
                            val etaMs = etaEstimator.update(processed = processed, total = total, elapsedMs = elapsedMs)
                            _trackingState.update { state ->
                                if (generation != trackingGeneration || state.phase != TrackingPhase.PROCESSING) state else state.copy(
                                    results = results,
                                    progress = if (total == 0) 1f else processed.toFloat() / total,
                                    estimatedRemainingMs = etaMs,
                                    processingPreview = if (!trackingPreviewVisible) null else pending?.let {
                                        TrackingProcessingPreview(it.bitmap, result)
                                    } ?: state.processingPreview,
                                )
                            }
                        }
                    }
                }
                if (generation != trackingGeneration) return@launch
                pendingTrackingPreview = null
                if (debugLoggingEnabled) Log.d(TRACKING_PERFORMANCE_TAG, runner.performanceSummary())
                runner.close()
                if (offlineTracker === runner) offlineTracker = null
                trackingJob = null
                val terminalPhase = if (finalResults.lastOrNull()?.result?.sample?.status == TrackingStatus.LOST) {
                    TrackingPhase.LOST
                } else {
                    TrackingPhase.COMPLETED
                }
                val message = if (terminalPhase == TrackingPhase.LOST) {
                    context.getString(
                        R.string.selector_tracking_lost,
                        finalResults.last().frameIndex + 1,
                    )
                } else {
                    context.getString(R.string.selector_tracking_completed_plain)
                }
                val currentSessionKey = AppSession.encoderDraft.value?.sessionKey
                val currentVideoUri = AppSession.videoUri.value?.toString()
                val committed = trackingCompletionCoordinator.complete(
                    sessionKey = trackingSessionKey ?: currentSessionKey.orEmpty(),
                    expectedGeneration = generation,
                    currentGeneration = trackingGeneration,
                    phase = terminalPhase,
                    results = finalResults,
                    calibrationConfirmed = canUseConfirmedPlateCalibration(
                        _plateDetectionState.value.phase,
                        AppSession.encoderDraft.value,
                    ) && currentSessionKey == trackingSessionKey && currentVideoUri == trackingVideoUri,
                    commit = AppSession::setEncoderTracking,
                    publish = { phase ->
                        val wasPlateTarget = _trackingState.value.targetsPlate
                        _trackingState.value = TrackingUiState(
                            phase = phase,
                            results = finalResults,
                            progress = 1f,
                            message = message,
                            targetsPlate = wasPlateTarget,
                        )
                    },
                    currentSessionKey = currentSessionKey.orEmpty(),
                )
                if (!committed && generation == trackingGeneration) {
                    _trackingState.value = if (finalResults.none { it.result.sample.point != null }) {
                        TrackingUiState(
                            phase = TrackingPhase.ERROR,
                            results = finalResults,
                            message = context.getString(R.string.selector_tracking_no_valid_point),
                        )
                    } else {
                        TrackingUiState()
                    }
                }
            } catch (_: CancellationException) {
                // Reset/re-selection owns the next state.
            } catch (error: Exception) {
                if (debugLoggingEnabled) Log.w(TRACKING_PERFORMANCE_TAG, "Tracking processing failed", error)
                if (generation == trackingGeneration) {
                    offlineTracker?.close()
                    offlineTracker = null
                    trackingJob = null
                    pendingTrackingPreview = null
                    _trackingState.value = _trackingState.value.copy(
                        phase = TrackingPhase.ERROR,
                        processingPreview = null,
                        message = context.getString(R.string.selector_tracking_process_error),
                    )
                }
            }
        }
    }

    fun markCalibrationPoint(point: ImagePoint): Boolean {
        val display = displayState.value
        val renderedIndex = display.renderedIndex ?: return false
        if (!display.canMark || _trackingState.value.isBusy || _exportState.value.blocksViewer) return false
        AppSession.markCalibrationPoint(point, renderedIndex)
        return true
    }

    fun moveCalibrationPoint(isPointA: Boolean, point: ImagePoint) {
        val display = displayState.value
        val renderedIndex = display.renderedIndex ?: return
        if (!display.canMark || _trackingState.value.isBusy || _exportState.value.blocksViewer) return
        AppSession.moveCalibrationPoint(isPointA, point, renderedIndex)
    }

    fun markHorizontalCalibrationPoint(point: ImagePoint): Boolean {
        val display = displayState.value
        val renderedIndex = display.renderedIndex ?: return false
        if (!display.canMark || _trackingState.value.isBusy || _exportState.value.blocksViewer) return false
        AppSession.markHorizontalCalibrationPoint(point, renderedIndex)
        return true
    }

    fun markHorizontalPoint(point: ImagePoint): Boolean {
        val display = displayState.value
        val renderedIndex = display.renderedIndex ?: return false
        if (!display.canMark || _trackingState.value.isBusy || _exportState.value.blocksViewer) return false
        AppSession.markHorizontalPoint(point, renderedIndex)
        return true
    }

    fun moveHorizontalCalibrationPoint(isPointA: Boolean, point: ImagePoint) {
        val display = displayState.value
        if (!display.canMark || _trackingState.value.isBusy || _exportState.value.blocksViewer) return
        AppSession.moveHorizontalCalibrationPoint(isPointA, point)
    }

    fun moveHorizontalStartPoint(point: ImagePoint) {
        val display = displayState.value
        if (!display.canMark || _trackingState.value.isBusy || _exportState.value.blocksViewer) return
        AppSession.moveHorizontalStartPoint(point)
    }

    fun moveHorizontalLandingHeel(point: ImagePoint) {
        val display = displayState.value
        if (!display.canMark || _trackingState.value.isBusy || _exportState.value.blocksViewer) return
        AppSession.moveHorizontalLandingHeel(point)
    }

    fun jumpToHorizontalStart() {
        val frame = AppSession.draft.value?.horizontalJump?.startPoint?.frameIndex ?: return
        AppSession.setFrameIndex(frame)
        transport.requestFrame(AppSession.currentFrameIndex.value, ViewerTransportMode.SEEKING)
    }

    fun jumpToLanding() {
        jumpTo(EventType.LANDING)
    }

    fun exportTrajectoryVideo() {
        val tracking = _trackingState.value
        if (tracking.phase !in setOf(TrackingPhase.COMPLETED, TrackingPhase.LOST) || tracking.results.isEmpty()) return
        if (!_exportState.value.canExport || trajectoryExporter.isExporting) return
        val uri = AppSession.videoUri.value ?: return
        val index = AppSession.frameIndex.value ?: return

        _exportState.value.file?.delete()
        suspendViewerForExport()
        _exportState.value = TrajectoryExportUiState(
            phase = TrajectoryExportPhase.EXPORTING,
            progressPercent = 0,
            message = context.getString(R.string.selector_preparing_encoder),
        )
        try {
            trajectoryExporter.start(
                sourceUri = uri,
                sourceIndex = index,
                trackingResults = tracking.results,
                listener = object : TrajectoryVideoExporter.Listener {
                    override fun onProgress(percent: Int?) {
                        _exportState.update {
                            it.copy(
                                progressPercent = percent,
                                message = percent?.let { value ->
                                    context.getString(R.string.selector_encoding_progress, value)
                                } ?: context.getString(R.string.selector_encoding),
                            )
                        }
                    }

                    override fun onCompleted(file: File, result: androidx.media3.transformer.ExportResult) {
                        validateExport(file, index)
                    }

                    override fun onCancelled() {
                        _exportState.value = TrajectoryExportUiState(
                            message = context.getString(R.string.selector_export_cancelled),
                        )
                        resumeViewerAfterExport()
                    }

                    override fun onError(message: String, cause: Throwable?) {
                        _exportState.value = TrajectoryExportUiState(
                            phase = TrajectoryExportPhase.ERROR,
                            message = formatExportFailureForUi(
                                context,
                                context.getString(R.string.selector_export_start_error),
                                cause,
                            ),
                        )
                        resumeViewerAfterExport()
                    }
                },
            )
        } catch (error: Exception) {
            android.util.Log.e("OpenJumpExport", "Trajectory export failed to start", error)
            _exportState.value = TrajectoryExportUiState(
                phase = TrajectoryExportPhase.ERROR,
                message = formatExportFailureForUi(
                    context,
                    context.getString(R.string.selector_export_start_error),
                    error,
                ),
            )
            resumeViewerAfterExport()
        }
    }

    private fun validateExport(file: File, sourceIndex: VideoFrameIndex) {
        _exportState.value = TrajectoryExportUiState(
            phase = TrajectoryExportPhase.VALIDATING,
            progressPercent = 100,
            message = context.getString(R.string.selector_export_validating),
        )
        exportValidationJob = viewModelScope.launch {
            try {
                val validation = withContext(Dispatchers.IO) {
                    val indexingContext = coroutineContext
                    val outputIndex = VideoFrameIndexer.indexFromPath(file.absolutePath) {
                        indexingContext.ensureActive()
                    }
                    VideoExportValidator.validate(
                        source = sourceIndex,
                        output = outputIndex,
                        ptsToleranceUs = VideoExportValidator.studioPtsToleranceUs(sourceIndex),
                        allowEncoderResolutionFallback = trajectoryExporter.lastExportUsedResolutionFallback,
                        allowHdrFallback = trajectoryExporter.lastExportUsedHdrFallback,
                    )
                }
                val sizeMb = file.length().toDouble() / (1024.0 * 1024.0)
                _exportState.value = TrajectoryExportUiState(
                    phase = TrajectoryExportPhase.READY,
                    file = file,
                    message = context.getString(
                        R.string.selector_export_verified,
                        validation.presentationGeometry.width,
                        validation.presentationGeometry.height,
                        validation.detectedFps,
                        sizeMb,
                    ),
                )
            } catch (_: CancellationException) {
                file.delete()
            } catch (error: Exception) {
                Log.w("OpenJumpExport", "Selector export validation failed: ${error.message}")
                file.delete()
                _exportState.value = TrajectoryExportUiState(
                    phase = TrajectoryExportPhase.ERROR,
                    message = context.getString(R.string.selector_export_invalid_copy),
                )
            } finally {
                exportValidationJob = null
                resumeViewerAfterExport()
            }
        }
    }

    fun cancelTrajectoryExport() {
        exportValidationJob?.cancel()
        exportValidationJob = null
        if (trajectoryExporter.isExporting) {
            trajectoryExporter.cancel()
            return
        }
        _exportState.value.file?.delete()
        _exportState.value = TrajectoryExportUiState(
            message = context.getString(R.string.selector_export_cancelled),
        )
        resumeViewerAfterExport()
    }

    fun saveTrajectoryExport(destination: Uri) {
        val file = _exportState.value.file?.takeIf(File::isFile) ?: return
        if (_exportState.value.phase !in setOf(TrajectoryExportPhase.READY, TrajectoryExportPhase.SAVED)) return
        _exportState.update {
            it.copy(
                phase = TrajectoryExportPhase.SAVING,
                message = context.getString(R.string.selector_saving_mp4),
            )
        }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(destination, "w").use { output ->
                        requireNotNull(output) { context.getString(R.string.selector_destination_error) }
                        file.inputStream().buffered().use { input -> input.copyTo(output) }
                    }
                }
                _exportState.update {
                    it.copy(
                        phase = TrajectoryExportPhase.SAVED,
                        savedUri = destination,
                        message = context.getString(R.string.selector_video_saved),
                    )
                }
            } catch (error: CancellationException) {
                withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { context.contentResolver.delete(destination, null, null) }
                }
                throw error
            } catch (error: Exception) {
                withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { context.contentResolver.delete(destination, null, null) }
                }
                _exportState.update {
                    it.copy(
                        phase = TrajectoryExportPhase.READY,
                        message = context.getString(R.string.selector_save_error),
                    )
                }
            }
        }
    }

    fun createTrajectoryShareIntent(): Intent? {
        val file = _exportState.value.file?.takeIf(File::isFile) ?: return null
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newRawUri(
                context.getString(R.string.selector_openjump_video),
                uri,
            )
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun suspendViewerForResult() = transport.suspendViewerForResult()

    private fun suspendViewerForExport() = transport.suspendViewerForExport()

    private fun resumeViewerAfterExport() = transport.resumeViewerAfterExport()

    /** The terminal worker already committed the canonical snapshot; this only validates it. */
    fun commitEncoderTracking(): Boolean {
        val state = _trackingState.value
        val canonical = AppSession.encoderDraft.value?.tracking
        return canUseConfirmedPlateCalibration(_plateDetectionState.value.phase, AppSession.encoderDraft.value) &&
            state.results.isNotEmpty() && state.phase in setOf(TrackingPhase.COMPLETED, TrackingPhase.LOST) &&
            canonical == state.results && state.results.any { it.result.sample.point != null }
    }

    fun reselectEncoderTarget() {
        resetTracking()
        AppSession.reselectEncoderTarget()
        _plateDetectionState.value = PlateDetectionUiState(
            phase = PlateDetectionPhase.MANUAL,
            message = context.getString(R.string.selector_manual_existing),
            debug = PlateDetectionDebug(
                detectionMode = PlateDetectionMode.MANUAL,
                plateDetected = false,
                diameterCm = AppSession.encoderDraft.value?.sessionPlateDiameterCm ?: 45.0,
                fallbackReason = "manual_user_selected",
            ),
        )
    }

    fun recalibrateEncoder() {
        resetTracking()
        AppSession.clearEncoderCalibration()
        _plateDetectionState.value = PlateDetectionUiState(
            phase = PlateDetectionPhase.MANUAL,
            message = context.getString(R.string.selector_manual_mark_ab),
        )
    }

    fun resetTracking() {
        cancelTrajectoryExport()
        trackingGeneration++
        pendingTrackingPreview = null
        disposeOfflineTracker()
        AppSession.clearEncoderTracking()
        _trackingState.value = TrackingUiState()
    }

    private fun disposeOfflineTracker() {
        val job = trackingJob
        val runner = offlineTracker
        trackingJob = null
        offlineTracker = null
        // ViewModel.clear cancels the scope BEFORE onCleared, so a cancelled job reports
        // isActive == false while its cleanup/join may still run. Gate on !isCompleted so
        // runner.close stays ordered after actual job completion instead of racing it.
        if (job != null && !job.isCompleted) {
            job.cancel()
            job.invokeOnCompletion { runner?.close() }
        } else {
            runner?.close()
        }
    }

    /** Marca únicamente el frame que ExoPlayer ya confirmó en la superficie. */
    fun mark(type: EventType): Boolean {
        val renderedIndex = transport.confirmedFrameIndex ?: return false
        if (_exportState.value.blocksViewer) return false
        return AppSession.markAt(type, renderedIndex)
    }

    override fun onCleared() {
        transport.cancelPendingScrubRelease()
        plateDetectionJob?.cancel()
        exportValidationJob?.cancel()
        trajectoryExporter.cancel(notifyListener = false)
        _exportState.value.file?.delete()
        trackingPreviewVisible = false
        pendingTrackingPreview = null
        disposeOfflineTracker()
        _trackingState.value = TrackingUiState()
        transport.release()
        val jobsToFinish = viewModelScope.coroutineContext[Job]?.children?.toList().orEmpty()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            jobsToFinish.joinAll()
            videoUriLease?.close()
            app.requestVideoUriReconciliation()
        }
    }

    companion object {
        private const val PROGRESS_UPDATE_INTERVAL = 5
        private const val PREVIEW_COPY_MIN_INTERVAL_MS = 150L
        private const val TRACKING_PERFORMANCE_TAG = "OpenJumpTrackingPerf"
        private const val PLATE_DETECTION_TAG = "OpenJumpPlateDetection"
        /** Ephemeral DEBUG-only override; null/OFF = usual route. Cleared in test finally. */
        @Volatile
        internal var debugTrackingSourceFactory: SelectorTrackingSourceFactory? = null

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val applicationContext =
                    (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Context).applicationContext
                val debugOverride = if (applicationContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                    debugTrackingSourceFactory
                } else {
                    null
                }
                FrameSelectorViewModel(applicationContext, debugOverride)
            }
        }
    }
}

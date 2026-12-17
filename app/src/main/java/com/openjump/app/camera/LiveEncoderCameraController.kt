package com.openjump.app.camera

import android.annotation.SuppressLint
import android.content.Context
import android.util.Range
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.MirrorMode
import androidx.camera.core.Preview
import androidx.camera.core.SessionConfig
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.openjump.app.encoder.EncoderAnalysis
import com.openjump.app.encoder.EncoderAnalyzer
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.encoder.EncoderSetup
import com.openjump.app.encoder.GeometricPlateDetector
import com.openjump.app.encoder.LiveEncoderAlertConfig
import com.openjump.app.encoder.LiveEncoderEngine
import com.openjump.app.encoder.LiveEncoderFrameUpdate
import com.openjump.app.encoder.LiveEncoderRep
import com.openjump.app.encoder.LiveMovementPhase
import com.openjump.app.encoder.LiveRecordedVideoAligner
import com.openjump.app.encoder.MetricCalibrator
import com.openjump.app.encoder.PlateDetection
import com.openjump.app.encoder.PlateDetectionOutcome
import com.openjump.app.measurement.MetricCalibration
import com.openjump.app.measurement.PlanePerspectiveModel
import com.openjump.app.tracking.GrayFrame
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.tracking.PlateEllipseTarget
import com.openjump.app.tracking.PyramidalKltMotionTracker
import com.openjump.app.tracking.TrackingFrameResult
import com.openjump.app.tracking.TrackingStatus
import com.openjump.app.ui.encoder.LiveBarPathSnapshot
import com.openjump.app.ui.selector.fitPlateEllipseFromBoundaryPoints
import com.openjump.app.video.MediaCodecYPlaneExtractor
import com.openjump.app.video.TrackingDeviceProfile
import com.openjump.app.video.VideoFrameIndex
import com.openjump.app.video.VideoFrameIndexer
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal data class AspectCropRect(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
)

/**
 * Pure-JVM center-crop policy aligning CameraX [ImageAnalysis] sensor crops to [Preview]'s
 * actual post-rotation aspect ratio whenever an OEM HAL picks different ratios (e.g. 16:9 preview
 * with 4:3 analysis on front cameras). Guarantees 1:1 tap and overlay alignment across devices.
 */
internal object LiveAspectCrop {
    fun alignCropToAspect(
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int,
        rotationDegrees: Int,
        previewOrientedWidth: Int,
        previewOrientedHeight: Int,
    ): AspectCropRect {
        if (cropWidth <= 16 || cropHeight <= 16 || previewOrientedWidth <= 0 || previewOrientedHeight <= 0) {
            return AspectCropRect(cropLeft, cropTop, cropWidth, cropHeight)
        }
        val rot = ((rotationDegrees % 360) + 360) % 360
        val swaps = rot == 90 || rot == 270
        val analysisOrientedW = if (swaps) cropHeight else cropWidth
        val analysisOrientedH = if (swaps) cropWidth else cropHeight
        val analysisAspect = analysisOrientedW.toDouble() / analysisOrientedH.toDouble()
        val previewAspect = previewOrientedWidth.toDouble() / previewOrientedHeight.toDouble()
        if (abs(analysisAspect - previewAspect) / previewAspect <= 0.02) {
            return AspectCropRect(cropLeft, cropTop, cropWidth, cropHeight)
        }
        return if (analysisAspect > previewAspect) {
            // Analysis is wider in display orientation -> trim display width symmetrically.
            val targetOrientedW = (analysisOrientedH * previewAspect).roundToInt().coerceIn(16, analysisOrientedW)
            if (!swaps) {
                val delta = cropWidth - targetOrientedW
                AspectCropRect(cropLeft + delta / 2, cropTop, targetOrientedW, cropHeight)
            } else {
                val delta = cropHeight - targetOrientedW
                AspectCropRect(cropLeft, cropTop + delta / 2, cropWidth, targetOrientedW)
            }
        } else {
            // Analysis is taller in display orientation -> trim display height symmetrically.
            val targetOrientedH = (analysisOrientedW / previewAspect).roundToInt().coerceIn(16, analysisOrientedH)
            if (!swaps) {
                val delta = cropHeight - targetOrientedH
                AspectCropRect(cropLeft, cropTop + delta / 2, cropWidth, targetOrientedH)
            } else {
                val delta = cropWidth - targetOrientedH
                AspectCropRect(cropLeft + delta / 2, cropTop, targetOrientedH, cropHeight)
            }
        }
    }
}

enum class LiveCalibrationMode {
    PLATE,
    FREE_POINT,
}

enum class LiveEncoderStage {
    BINDING,
    /** Camera streaming; user taps plate/Auto or sets A-B + free point to calibrate. */
    CALIBRATING,
    /** Target calibrated and ready; user can still fine-tune or start the live set. */
    READY,
    /** Actively tracking target and detecting repetitions in real time. */
    TRACKING,
    /** Set finished; showing summary while keeping camera bound for instant next set. */
    SUMMARY,
    ERROR,
}

data class LivePlateCalibrationState(
    val center: ImagePoint,
    val majorAxisPx: Double,
    val minorAxisPx: Double,
    val angleRadians: Double,
    val calibration: MetricCalibration,
    val isAutoDetected: Boolean,
    val obliqueWarning: Boolean,
    val isFreePoint: Boolean = false,
    val referenceLengthCm: Double = 45.0,
) {
    val perspective: PlanePerspectiveModel
        get() = PlanePerspectiveModel(
            majorAxisPx = max(majorAxisPx, minorAxisPx),
            minorAxisPx = min(majorAxisPx, minorAxisPx),
            angleRadians = angleRadians,
        )

    val ellipseTarget: PlateEllipseTarget
        get() = PlateEllipseTarget(
            semiMajorPx = max(majorAxisPx, minorAxisPx) / 2.0,
            semiMinorPx = min(majorAxisPx, minorAxisPx) / 2.0,
            angleRadians = angleRadians,
        )
}

data class LiveEncoderStreamState(
    val stage: LiveEncoderStage = LiveEncoderStage.BINDING,
    val lensFacing: Int = CameraSelector.LENS_FACING_BACK,
    val calibrationMode: LiveCalibrationMode = LiveCalibrationMode.PLATE,
    val freePointA: ImagePoint? = null,
    val freePointB: ImagePoint? = null,
    val freeReferenceLengthCm: Double = 100.0,
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
    val targetFps: Int = 30,
    val observedFps: Double = 0.0,
    val focusLocked: Boolean = false,
    val isLowLightScene: Boolean = false,
    val hasFlashUnit: Boolean = false,
    val torchEnabled: Boolean = false,
    val plate: LivePlateCalibrationState? = null,
    val detectingPlate: Boolean = false,
    val detectionMessage: String? = null,
    val trackingStatus: TrackingStatus? = null,
    val currentCenter: ImagePoint? = null,
    val recentTrail: List<ImagePoint> = emptyList(),
    val phase: LiveMovementPhase = LiveMovementPhase.IDLE,
    val currentVelocityMps: Double? = null,
    val repetitions: List<LiveEncoderRep> = emptyList(),
    val bestMcvMps: Double? = null,
    val latestVelocityLossPercent: Double? = null,
    /** Countdown seconds (3..1) before hands-free auto-stop closes the set (Feature #2). */
    val autoStopCountdownSec: Int? = null,
    /** Elapsed seconds held steady at the bottom during eccentric pause cue mode (Phase B). */
    val bottomPauseElapsedSec: Double? = null,
    /** Live X–Y barbell path when LIVE_AND_SUMMARY mode is selected (Phase B). */
    val liveBarPath: LiveBarPathSnapshot? = null,
    val isRecordingVideo: Boolean = false,
    val videoRecordingUnavailable: Boolean = false,
    val errorMessage: String? = null,
)

/** High-frequency 30–60 Hz tracking overlay state collected only by the Canvas overlay leaf. */
data class LiveTrackingOverlayState(
    val trackingStatus: TrackingStatus? = null,
    val currentCenter: ImagePoint? = null,
    val recentTrail: List<ImagePoint> = emptyList(),
)

data class LiveCompletedSetResult(
    val calibration: MetricCalibration,
    val tracking: List<TrackingFrameResult>,
    val analysis: EncoderAnalysis?,
    val liveReps: List<LiveEncoderRep>,
    val observedFps: Double,
    val isFreePoint: Boolean = false,
    val recordedVideoFile: File? = null,
    val recordedVideoIndex: VideoFrameIndex? = null,
)

/**
 * Real-time CameraX `Preview` + `ImageAnalysis` pipeline for live barbell velocity tracking.
 *
 * Key gym-hardened properties:
 * - Aligns `ImageAnalysis` crop to `Preview`'s exact post-rotation aspect ratio (1:1 tap/overlay).
 * - Locks AF/AE onto the barbell plate once calibrated so background gym traffic cannot hunt focus.
 * - Guards all cross-thread state publications with a monotonic generation token under `stateLock`.
 * - Recovers automatically if the lifter walks out during countdown or gets briefly occluded mid-set.
 */
class LiveEncoderCameraController(
    private val context: Context,
    private val onRepCompleted: (LiveEncoderRep) -> Unit,
    private val onPlateLocked: () -> Unit,
    private val onTrackingLost: () -> Unit,
    private val onAutoStopRequested: () -> Unit = {},
    private val onEccentricPauseCue: () -> Unit = {},
) {
    private val _surfaceRequest = MutableStateFlow<SurfaceRequest?>(null)
    val surfaceRequest: StateFlow<SurfaceRequest?> = _surfaceRequest.asStateFlow()

    @Volatile
    private var currentDisplayRotation: Int? = null

    fun updateDisplayRotation(rotation: Int?) {
        currentDisplayRotation = rotation
    }

    private val mainExecutor: Executor = ContextCompat.getMainExecutor(context)
    private val analyzerExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "openjump-live-encoder").apply { priority = Thread.NORM_PRIORITY + 1 }
    }
    private val maxTrackingDim: Int = TrackingDeviceProfile.recommendedTrackingDimension(context)
    private val detector = GeometricPlateDetector()
    private val disposed = AtomicBoolean(false)

    private val _state = MutableStateFlow(LiveEncoderStreamState())
    val state: StateFlow<LiveEncoderStreamState> = _state.asStateFlow()

    private val _trackingOverlayState = MutableStateFlow(LiveTrackingOverlayState())
    val trackingOverlayState: StateFlow<LiveTrackingOverlayState> = _trackingOverlayState.asStateFlow()

    /**
     * Serializes active `tracker` and `engine` frame execution against stop/reset/unbind.
     * Lock ordering invariant: ALWAYS acquire [trackingExecutionLock] before [stateLock].
     */
    private val trackingExecutionLock = Any()
    private val stateLock = Any()
    private var activeGeneration: Long = 0L
    private var provider: ProcessCameraProvider? = null
    private var boundCamera: Camera? = null
    private var boundPreview: Preview? = null
    private var boundAnalysis: ImageAnalysis? = null
    private var boundRecorder: Recorder? = null
    private var boundVideoCapture: VideoCapture<Recorder>? = null
    private var lastBoundRecordVideo: Boolean = false
    private var activeRecording: Recording? = null
    private var activeRecordingFile: File? = null
    private var recordingFinalizedDeferred: CompletableDeferred<Boolean>? = null
    private var recordingStartSensorTsUs: Long? = null
    @Volatile
    private var lastAnalyzedSensorTsUs: Long = -1L

    private var activeLensFacing: Int = CameraSelector.LENS_FACING_BACK
    private var plateDiameterCm: Double = 45.0
    private var activeExercise: EncoderExercise = EncoderExercise.BENCH_PRESS
    private var alertConfig: LiveEncoderAlertConfig = LiveEncoderAlertConfig()
    private var rowScratch: ByteArray? = null
    private var yOutputScratch: ByteArray? = null

    private var lastIdleExtractUs: Long = 0L
    private var lastLumaSampleUs: Long = 0L
    private var lastTrackingTimestampUs: Long = -1L
    private var freeReferenceLengthCm: Double = 100.0

    private var tracker: PyramidalKltMotionTracker? = null
    private var trackerWidth: Int = 0
    private var trackerHeight: Int = 0
    private var engine: LiveEncoderEngine? = null
    private var activePlate: LivePlateCalibrationState? = null
    private var isTrackingActive: Boolean = false
    private var needsTrackerInit: Boolean = false
    private var autoRecenterOnStart: Boolean = false
    private var lastKnownCenter: ImagePoint? = null
    private var lastReacquireAttemptUs: Long = 0L
    private var lostNotifiedInStreak: Boolean = false
    private val trailBuffer = ArrayDeque<ImagePoint>(48)

    private var pendingTapPoint: ImagePoint? = null
    private var pendingAutoDetect: Boolean = false
    private var pendingRelockTap: ImagePoint? = null
    private var lastCompletedSet: LiveCompletedSetResult? = null

    fun configure(
        owner: LifecycleOwner,
        exercise: EncoderExercise,
        plateDiameterCm: Double,
        alerts: LiveEncoderAlertConfig,
        lensFacing: Int = activeLensFacing,
    ) {
        if (disposed.get()) return
        val myGen: Long
        synchronized(trackingExecutionLock) {
            synchronized(stateLock) {
                myGen = ++activeGeneration
                this.activeExercise = exercise
                this.plateDiameterCm = plateDiameterCm
                this.alertConfig = alerts
                this.activeLensFacing = lensFacing
                this.isTrackingActive = false
                this.needsTrackerInit = false
                this.pendingTapPoint = null
                this.pendingAutoDetect = false
                this.tracker?.reset()
                this.tracker = null
                this.trackerWidth = 0
                this.trackerHeight = 0
                this.engine = null
                this.activePlate = null
                this.lastTrackingTimestampUs = -1L
                this.lastLumaSampleUs = 0L
                this.trailBuffer.clear()
                this.recordingStartSensorTsUs = null
                _trackingOverlayState.value = LiveTrackingOverlayState()
                cleanupCompletedVideoFileLocked()
                val preservedMode = _state.value.calibrationMode
                _state.value = LiveEncoderStreamState(
                    stage = LiveEncoderStage.BINDING,
                    lensFacing = lensFacing,
                    calibrationMode = preservedMode,
                    freeReferenceLengthCm = freeReferenceLengthCm,
                )
            }
        }

        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (disposed.get()) return@addListener
            val isStillCurrent = synchronized(stateLock) { activeGeneration == myGen }
            if (!isStillCurrent) return@addListener
            val cameraProvider = runCatching { future.get() }.getOrNull()
            if (cameraProvider == null) {
                synchronized(stateLock) {
                    if (activeGeneration == myGen) {
                        _state.value = _state.value.copy(
                            stage = LiveEncoderStage.ERROR,
                            errorMessage = "camera_init_failed",
                        )
                    }
                }
                return@addListener
            }
            provider = cameraProvider
            bindCamera(owner, cameraProvider, lensFacing, myGen)
        }, mainExecutor)
    }

    @SuppressLint("RestrictedApi")
    private fun bindCamera(
        owner: LifecycleOwner,
        cameraProvider: ProcessCameraProvider,
        lensFacing: Int,
        expectedGen: Long,
    ) {
        runCatching { cameraProvider.unbindAll() }
        boundCamera = null
        boundPreview = null
        boundAnalysis = null
        boundRecorder = null
        boundVideoCapture = null
        _surfaceRequest.value = null

        val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
        val hasLens = runCatching { cameraProvider.hasCamera(selector) }.getOrDefault(false)
        val effectiveSelector = if (hasLens) selector else CameraSelector.DEFAULT_BACK_CAMERA
        val effectiveLens = if (hasLens) lensFacing else CameraSelector.LENS_FACING_BACK
        val wantVideo: Boolean
        synchronized(stateLock) {
            if (activeGeneration != expectedGen) return
            activeLensFacing = effectiveLens
            wantVideo = alertConfig.recordVideo
            lastBoundRecordVideo = wantVideo
        }

        val previewSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .build()
        val analysisSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(
                ResolutionStrategy(
                    Size(maxTrackingDim, (maxTrackingDim * 9) / 16),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                ),
            )
            .build()

        val preview = Preview.Builder()
            .setResolutionSelector(previewSelector)
            .build()
            .also { p ->
                p.setSurfaceProvider(mainExecutor) { request ->
                    _surfaceRequest.value = request
                }
            }

        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(analysisSelector)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
            .build()
            .also { it.setAnalyzer(analyzerExecutor, ::analyzeImage) }

        var candidateRecorder: Recorder? = null
        var candidateVideoCapture: VideoCapture<Recorder>? = null
        if (wantVideo) {
            val qualitySelector = QualitySelector.fromOrderedList(
                listOf(Quality.HD, Quality.SD),
                FallbackStrategy.lowerQualityOrHigherThan(Quality.SD),
            )
            candidateRecorder = Recorder.Builder()
                .setQualitySelector(qualitySelector)
                .build()
            candidateVideoCapture = VideoCapture.Builder(candidateRecorder)
                .setMirrorMode(MirrorMode.MIRROR_MODE_ON_FRONT_ONLY)
                .build()
        }

        var camera: Camera? = null
        var negotiatedRange: Range<Int>? = null
        var activeRecorder: Recorder? = null
        var activeVideoCapture: VideoCapture<Recorder>? = null
        var videoUnavailable = false

        if (candidateRecorder != null && candidateVideoCapture != null) {
            val threeUseCases: List<UseCase> = listOf(preview, analysis, candidateVideoCapture)
            val threeRange = negotiateBestFpsRange(cameraProvider, effectiveSelector, threeUseCases)
            camera = if (threeRange != null) {
                runCatching {
                    val config = SessionConfig(threeUseCases, null, emptyList(), threeRange)
                    cameraProvider.bindToLifecycle(owner, effectiveSelector, config)
                }.getOrNull()
            } else {
                null
            }
            if (camera != null) {
                negotiatedRange = threeRange
                activeRecorder = candidateRecorder
                activeVideoCapture = candidateVideoCapture
            } else {
                camera = runCatching {
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(owner, effectiveSelector, preview, analysis, candidateVideoCapture)
                }.getOrNull()
                if (camera != null) {
                    activeRecorder = candidateRecorder
                    activeVideoCapture = candidateVideoCapture
                } else {
                    videoUnavailable = true
                }
            }
        }

        if (camera == null) {
            val twoUseCases: List<UseCase> = listOf(preview, analysis)
            val twoRange = negotiateBestFpsRange(cameraProvider, effectiveSelector, twoUseCases)
            camera = if (twoRange != null) {
                runCatching {
                    cameraProvider.unbindAll()
                    val config = SessionConfig(twoUseCases, null, emptyList(), twoRange)
                    cameraProvider.bindToLifecycle(owner, effectiveSelector, config)
                }.getOrNull()
            } else {
                null
            }
            if (camera != null) {
                negotiatedRange = twoRange
            } else {
                camera = runCatching {
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(owner, effectiveSelector, preview, analysis)
                }.getOrNull()
            }
        }

        if (camera == null) {
            synchronized(stateLock) {
                if (activeGeneration == expectedGen) {
                    _state.value = _state.value.copy(
                        stage = LiveEncoderStage.ERROR,
                        lensFacing = effectiveLens,
                        isRecordingVideo = false,
                        videoRecordingUnavailable = videoUnavailable,
                        errorMessage = "camera_bind_failed",
                    )
                }
            }
            return
        }

        boundCamera = camera
        boundPreview = preview
        boundAnalysis = analysis
        boundRecorder = activeRecorder
        boundVideoCapture = activeVideoCapture

        val hasFlash = effectiveLens == CameraSelector.LENS_FACING_BACK &&
            runCatching { camera.cameraInfo.hasFlashUnit() }.getOrDefault(false)

        val lockedPlate: LivePlateCalibrationState?
        val lockedW: Int
        val lockedH: Int
        synchronized(stateLock) {
            if (activeGeneration != expectedGen) return
            lockedPlate = activePlate
            lockedW = _state.value.frameWidth
            lockedH = _state.value.frameHeight
            _state.value = _state.value.copy(
                stage = if (lockedPlate != null) LiveEncoderStage.READY else LiveEncoderStage.CALIBRATING,
                lensFacing = effectiveLens,
                targetFps = negotiatedRange?.upper ?: 30,
                focusLocked = false,
                hasFlashUnit = hasFlash,
                torchEnabled = false,
                isRecordingVideo = false,
                videoRecordingUnavailable = videoUnavailable,
                errorMessage = null,
            )
        }
        if (lockedPlate != null && lockedW > 1 && lockedH > 1) {
            lockFocusOnFramePoint(lockedPlate.center, lockedW, lockedH)
        }
    }

    @SuppressLint("RestrictedApi")
    private fun negotiateBestFpsRange(
        cameraProvider: ProcessCameraProvider,
        selector: CameraSelector,
        useCases: List<UseCase>,
    ): Range<Int>? {
        val info = runCatching { cameraProvider.getCameraInfo(selector) }.getOrNull() ?: return null
        // Prefer 30-60 adaptive range first so bright gyms run 60 fps while dim gyms can lengthen
        // shutter exposure up to 33 ms instead of starving exposure at a hard-locked 60 fps floor.
        val preferred = listOf(Range(30, 60), Range(60, 60), Range(30, 30))
        for (range in preferred) {
            val supported = runCatching {
                val cfg = SessionConfig(useCases, null, emptyList(), range)
                info.isSessionConfigSupported(cfg) && info.getSupportedFrameRateRanges(cfg).contains(range)
            }.getOrDefault(false)
            if (supported) return range
        }
        return null
    }

    /**
     * Locks camera autofocus (and auto-exposure in normal lighting) on the calibrated target so
     * gym passersby or background rack structure never hijack focus mid-set. In dim scenes or
     * free-point mode, keeps AE automatic so dark plates/clothing do not skew scene exposure.
     */
    private fun lockFocusOnFramePoint(framePoint: ImagePoint, frameWidth: Int, frameHeight: Int) {
        if (frameWidth <= 1 || frameHeight <= 1) return
        val afOnly = synchronized(stateLock) {
            _state.value.isLowLightScene || activePlate?.isFreePoint == true
        }
        mainExecutor.execute {
            if (disposed.get()) return@execute
            val cam = boundCamera ?: return@execute
            val activePreview = boundPreview
            val started = runCatching {
                val meteringFactory = if (activePreview != null) {
                    SurfaceOrientedMeteringPointFactory(
                        frameWidth.toFloat(),
                        frameHeight.toFloat(),
                        activePreview,
                    )
                } else {
                    SurfaceOrientedMeteringPointFactory(
                        frameWidth.toFloat(),
                        frameHeight.toFloat(),
                    )
                }
                val meteringPoint = meteringFactory.createPoint(
                    framePoint.x.toFloat().coerceIn(0f, (frameWidth - 1).toFloat()),
                    framePoint.y.toFloat().coerceIn(0f, (frameHeight - 1).toFloat()),
                )
                val flags = if (afOnly) {
                    FocusMeteringAction.FLAG_AF
                } else {
                    FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                }
                val action = FocusMeteringAction.Builder(meteringPoint, flags)
                    .disableAutoCancel()
                    .build()
                cam.cameraControl.startFocusAndMetering(action)
                true
            }.getOrDefault(false)

            if (started) {
                synchronized(stateLock) {
                    if (activePlate != null) {
                        _state.value = _state.value.copy(focusLocked = true)
                    }
                }
            }
        }
    }

    fun setTorchEnabled(enabled: Boolean) {
        val effective = synchronized(stateLock) {
            val allowed = enabled && _state.value.hasFlashUnit && activeLensFacing == CameraSelector.LENS_FACING_BACK
            _state.value = _state.value.copy(torchEnabled = allowed)
            allowed
        }
        mainExecutor.execute {
            if (disposed.get()) return@execute
            runCatching { boundCamera?.cameraControl?.enableTorch(effective) }
        }
    }

    private fun releaseFocusLock() {
        mainExecutor.execute {
            runCatching { boundCamera?.cameraControl?.cancelFocusAndMetering() }
        }
    }

    fun updateAlertConfig(updated: LiveEncoderAlertConfig) {
        synchronized(stateLock) {
            alertConfig = updated
            engine?.updateAlertConfig(updated)
        }
    }

    /** Rebinds CameraX use cases seamlessly when toggling [recordVideo] while idle. */
    fun setVideoRecordingEnabled(owner: LifecycleOwner, enabled: Boolean) {
        val camProvider: ProcessCameraProvider?
        val lens: Int
        val gen: Long
        synchronized(stateLock) {
            alertConfig = alertConfig.copy(recordVideo = enabled)
            if (disposed.get() || isTrackingActive || _state.value.stage == LiveEncoderStage.SUMMARY) return
            if (lastBoundRecordVideo == enabled && (boundRecorder != null || !enabled)) return
            camProvider = provider
            lens = activeLensFacing
            gen = activeGeneration
        }
        if (camProvider != null) {
            mainExecutor.execute {
                if (disposed.get()) return@execute
                val stillValid = synchronized(stateLock) {
                    !isTrackingActive && activeGeneration == gen && _state.value.stage != LiveEncoderStage.SUMMARY
                }
                if (stillValid) {
                    bindCamera(owner, camProvider, lens, gen)
                }
            }
        }
    }

    fun updateExercise(exercise: EncoderExercise) {
        synchronized(stateLock) {
            activeExercise = exercise
        }
    }

    fun updatePlateDiameterCm(diameterCm: Double) {
        synchronized(stateLock) {
            plateDiameterCm = diameterCm
            val current = activePlate ?: return
            if (current.isFreePoint) return
            val lengthM = diameterCm / 100.0
            val recalibrated = current.calibration.copy(
                referenceLengthM = lengthM,
                metersPerPixel = lengthM / (current.calibration.perspective?.effectiveVerticalDiameterPx
                    ?: (current.majorAxisPx)),
            )
            val updated = current.copy(calibration = recalibrated)
            activePlate = updated
            _state.value = _state.value.copy(plate = updated)
        }
    }

    fun requestTapCalibration(framePoint: ImagePoint) {
        synchronized(stateLock) {
            if (isTrackingActive) {
                pendingRelockTap = framePoint
                return
            }
            pendingTapPoint = framePoint
            pendingAutoDetect = false
            _state.value = _state.value.copy(detectingPlate = true, detectionMessage = null)
        }
    }

    fun requestAutoCalibration() {
        synchronized(stateLock) {
            if (isTrackingActive) return
            pendingAutoDetect = true
            pendingTapPoint = null
            _state.value = _state.value.copy(detectingPlate = true, detectionMessage = null)
        }
    }

    /** Updates manual/adjusted plate geometry when user drags/rotates the calibration ellipse on screen. */
    fun updateManualPlateGeometry(
        center: ImagePoint,
        majorAxisPx: Double,
        minorAxisPx: Double = majorAxisPx,
        angleRadians: Double? = null,
    ) {
        val lockW: Int
        val lockH: Int
        val lockCenter: ImagePoint
        synchronized(stateLock) {
            if (isTrackingActive) return
            val frameW = _state.value.frameWidth
            val frameH = _state.value.frameHeight
            if (frameW <= 0 || frameH <= 0) return
            val rawAngle = angleRadians?.takeIf { it.isFinite() } ?: activePlate?.angleRadians ?: 0.0
            val swap = minorAxisPx > majorAxisPx
            val effectiveMajor = max(majorAxisPx, minorAxisPx)
            val effectiveMinor = min(majorAxisPx, minorAxisPx)
            var effectiveAngle = if (swap) rawAngle + kotlin.math.PI / 2.0 else rawAngle
            effectiveAngle %= kotlin.math.PI
            if (effectiveAngle <= -kotlin.math.PI / 2.0) effectiveAngle += kotlin.math.PI
            if (effectiveAngle > kotlin.math.PI / 2.0) effectiveAngle -= kotlin.math.PI
            val clampedMajor = effectiveMajor.coerceIn(24.0, min(frameW, frameH) * 0.85)
            val clampedMinor = effectiveMinor.coerceIn(clampedMajor * 0.45, clampedMajor)
            val clampedCenter = ImagePoint(
                center.x.coerceIn(4.0, frameW - 5.0),
                center.y.coerceIn(4.0, frameH - 5.0),
            )
            val perspective = PlanePerspectiveModel(
                majorAxisPx = clampedMajor,
                minorAxisPx = clampedMinor,
                angleRadians = effectiveAngle,
            )
            val calibration = MetricCalibrator.createFromEllipse(
                frameIndex = 0,
                center = clampedCenter,
                perspective = perspective,
                referenceLengthM = plateDiameterCm / 100.0,
                endpointAngleRadians = effectiveAngle,
            )
            val updated = LivePlateCalibrationState(
                center = clampedCenter,
                majorAxisPx = clampedMajor,
                minorAxisPx = clampedMinor,
                angleRadians = effectiveAngle,
                calibration = calibration,
                isAutoDetected = false,
                obliqueWarning = perspective.perspectiveRatio < 0.68,
            )
            activePlate = updated
            lockW = frameW
            lockH = frameH
            lockCenter = clampedCenter
            _state.value = _state.value.copy(
                stage = LiveEncoderStage.READY,
                plate = updated,
                detectingPlate = false,
                detectionMessage = null,
            )
        }
        lockFocusOnFramePoint(lockCenter, lockW, lockH)
    }

    /**
     * Fits a rotated calibration ellipse from 4+ tapped plate boundary points in frame coordinates
     * and applies it immediately as the active live plate calibration.
     */
    fun applyManualPlateBoundaryPoints(points: List<ImagePoint>): Boolean {
        val (frameW, frameH) = synchronized(stateLock) {
            if (isTrackingActive) return false
            _state.value.frameWidth to _state.value.frameHeight
        }
        if (frameW <= 0 || frameH <= 0) return false
        val fitted = fitPlateEllipseFromBoundaryPoints(points, frameW, frameH) ?: return false
        updateManualPlateGeometry(
            center = fitted.center,
            majorAxisPx = fitted.majorAxisPx,
            minorAxisPx = fitted.minorAxisPx,
            angleRadians = fitted.angleRadians,
        )
        return true
    }

    fun setCalibrationMode(mode: LiveCalibrationMode) {
        synchronized(stateLock) {
            if (isTrackingActive || _state.value.calibrationMode == mode) return
            activePlate = null
            pendingTapPoint = null
            pendingAutoDetect = false
            _state.value = _state.value.copy(
                stage = LiveEncoderStage.CALIBRATING,
                calibrationMode = mode,
                freePointA = null,
                freePointB = null,
                plate = null,
                currentCenter = null,
                focusLocked = false,
                detectingPlate = false,
                detectionMessage = null,
            )
        }
        releaseFocusLock()
    }

    fun setFreeReferenceLengthCm(lengthCm: Double) {
        if (!lengthCm.isFinite() || lengthCm !in 10.0..300.0) return
        synchronized(stateLock) {
            freeReferenceLengthCm = lengthCm
            val current = activePlate
            if (current != null && current.isFreePoint) {
                val recal = MetricCalibrator.create(
                    frameIndex = 0,
                    pointA = current.calibration.pointA,
                    pointB = current.calibration.pointB,
                    referenceLengthM = lengthCm / 100.0,
                )
                val updated = current.copy(calibration = recal, referenceLengthCm = lengthCm)
                activePlate = updated
                _state.value = _state.value.copy(
                    freeReferenceLengthCm = lengthCm,
                    plate = updated,
                )
            } else {
                _state.value = _state.value.copy(freeReferenceLengthCm = lengthCm)
            }
        }
    }

    fun markFreeCalibrationTap(framePoint: ImagePoint) {
        var lockCenter: ImagePoint? = null
        var lockW = 0
        var lockH = 0
        var lockedNow = false
        synchronized(stateLock) {
            if (isTrackingActive) {
                pendingRelockTap = framePoint
                return
            }
            if (_state.value.calibrationMode != LiveCalibrationMode.FREE_POINT) return
            val w = _state.value.frameWidth
            val h = _state.value.frameHeight
            if (w <= 4 || h <= 4) return
            val clamped = ImagePoint(
                framePoint.x.coerceIn(2.0, w - 3.0),
                framePoint.y.coerceIn(2.0, h - 3.0),
            )
            val a = _state.value.freePointA
            val b = _state.value.freePointB
            when {
                a == null -> {
                    _state.value = _state.value.copy(
                        freePointA = clamped,
                        freePointB = null,
                        detectionMessage = null,
                    )
                }

                b == null -> {
                    if (hypot(clamped.x - a.x, clamped.y - a.y) < 16.0) {
                        _state.value = _state.value.copy(detectionMessage = "free_points_too_close")
                        return
                    }
                    _state.value = _state.value.copy(
                        freePointB = clamped,
                        detectionMessage = null,
                    )
                }

                else -> {
                    val cal = MetricCalibrator.create(
                        frameIndex = 0,
                        pointA = a,
                        pointB = b,
                        referenceLengthM = freeReferenceLengthCm / 100.0,
                    )
                    val reticlePx = (min(w, h) * 0.10).coerceIn(20.0, 56.0)
                    val freeState = LivePlateCalibrationState(
                        center = clamped,
                        majorAxisPx = reticlePx,
                        minorAxisPx = reticlePx,
                        angleRadians = 0.0,
                        calibration = cal,
                        isAutoDetected = false,
                        obliqueWarning = false,
                        isFreePoint = true,
                        referenceLengthCm = freeReferenceLengthCm,
                    )
                    activePlate = freeState
                    lockCenter = clamped
                    lockW = w
                    lockH = h
                    lockedNow = true
                    _state.value = _state.value.copy(
                        stage = LiveEncoderStage.READY,
                        plate = freeState,
                        currentCenter = clamped,
                        detectingPlate = false,
                        detectionMessage = null,
                    )
                }
            }
        }
        if (lockedNow && lockCenter != null) {
            lockFocusOnFramePoint(lockCenter!!, lockW, lockH)
            mainExecutor.execute(onPlateLocked)
        }
    }

    fun repositionFreeTarget(framePoint: ImagePoint) {
        val lockCenter: ImagePoint
        val lockW: Int
        val lockH: Int
        synchronized(stateLock) {
            if (isTrackingActive) return
            val current = activePlate ?: return
            if (!current.isFreePoint) return
            val w = _state.value.frameWidth
            val h = _state.value.frameHeight
            if (w <= 4 || h <= 4) return
            val clamped = ImagePoint(
                framePoint.x.coerceIn(2.0, w - 3.0),
                framePoint.y.coerceIn(2.0, h - 3.0),
            )
            val updated = current.copy(center = clamped)
            activePlate = updated
            lockCenter = clamped
            lockW = w
            lockH = h
            _state.value = _state.value.copy(
                plate = updated,
                currentCenter = clamped,
                detectionMessage = null,
            )
        }
        lockFocusOnFramePoint(lockCenter, lockW, lockH)
    }

    fun clearFreeCalibrationPoints() {
        synchronized(stateLock) {
            if (isTrackingActive) return
            activePlate = null
            _state.value = _state.value.copy(
                stage = LiveEncoderStage.CALIBRATING,
                freePointA = null,
                freePointB = null,
                plate = null,
                currentCenter = null,
                focusLocked = false,
                detectionMessage = null,
            )
        }
        releaseFocusLock()
    }

    fun clearCalibration() {
        synchronized(stateLock) {
            if (isTrackingActive) return
            activePlate = null
            pendingTapPoint = null
            pendingAutoDetect = false
            _state.value = _state.value.copy(
                stage = LiveEncoderStage.CALIBRATING,
                freePointA = null,
                freePointB = null,
                plate = null,
                currentCenter = null,
                focusLocked = false,
                detectingPlate = false,
                detectionMessage = null,
            )
        }
        releaseFocusLock()
    }

    /**
     * Begins live barbell tracking and real-time repetition detection.
     * When [recenterAfterCountdown] is true (solo countdown start), attempts one fast plate
     * re-center around the current frame while preserving the already-calibrated scale.
     */
    fun startLiveSet(recenterAfterCountdown: Boolean = false): Boolean {
        val lockPlate: LivePlateCalibrationState
        val lockW: Int
        val lockH: Int
        val rec: Recorder?
        val vidCap: VideoCapture<Recorder>?
        val wantRecordVideo: Boolean
        val startedGen: Long
        synchronized(trackingExecutionLock) {
            synchronized(stateLock) {
                val plate = activePlate ?: return false
                if (!LiveEncoderEngine.isCalibrationUsable(plate.calibration)) return false
                cleanupCompletedVideoFileLocked()
                startedGen = ++activeGeneration
                trailBuffer.clear()
                lastTrackingTimestampUs = -1L
                lastReacquireAttemptUs = 0L
                lostNotifiedInStreak = false
                lastKnownCenter = plate.center
                pendingRelockTap = null
                pendingTapPoint = null
                pendingAutoDetect = false
                lastCompletedSet = null

                val newTracker = if (plate.isFreePoint) {
                    PyramidalKltMotionTracker(
                        config = PyramidalKltMotionTracker.Config(
                            targetEllipse = null,
                            enableCircularReanchor = false,
                            emitFeaturePoints = false,
                        ),
                    )
                } else {
                    PyramidalKltMotionTracker(
                        config = PyramidalKltMotionTracker.Config(
                            targetEllipse = plate.ellipseTarget,
                            enableCircularReanchor = true,
                            reanchorIntervalFrames = 2,
                            emitFeaturePoints = false,
                        ),
                    )
                }
                val newEngine = LiveEncoderEngine(
                    exercise = activeExercise,
                    calibration = plate.calibration,
                    origin = plate.center,
                    alertConfig = alertConfig,
                )
                tracker = newTracker
                trackerWidth = 0
                trackerHeight = 0
                engine = newEngine
                needsTrackerInit = true
                autoRecenterOnStart = recenterAfterCountdown && !plate.isFreePoint
                isTrackingActive = true

                rec = boundRecorder
                vidCap = boundVideoCapture
                wantRecordVideo = alertConfig.recordVideo

                lockPlate = plate
                lockW = _state.value.frameWidth
                lockH = _state.value.frameHeight

                _trackingOverlayState.value = LiveTrackingOverlayState(
                    trackingStatus = TrackingStatus.TRACKING,
                    currentCenter = plate.center,
                    recentTrail = emptyList(),
                )
                _state.value = _state.value.copy(
                    stage = LiveEncoderStage.TRACKING,
                    trackingStatus = TrackingStatus.TRACKING,
                    currentCenter = null,
                    recentTrail = emptyList(),
                    phase = LiveMovementPhase.IDLE,
                    currentVelocityMps = null,
                    repetitions = emptyList(),
                    bestMcvMps = null,
                    latestVelocityLossPercent = null,
                    autoStopCountdownSec = null,
                    bottomPauseElapsedSec = null,
                    liveBarPath = null,
                    isRecordingVideo = false,
                    detectingPlate = false,
                    detectionMessage = null,
                )
            }
        }
        // Freeze ImageAnalysis target rotation to the current display rotation for the whole set.
        currentDisplayRotation?.let { rot ->
            runCatching { boundAnalysis?.targetRotation = rot }
            runCatching { vidCap?.targetRotation = rot }
        }
        if (wantRecordVideo && rec != null && vidCap != null) {
            startConcurrentRecordingLockedOut(rec, startedGen)
        }
        if (!_state.value.focusLocked) {
            lockFocusOnFramePoint(lockPlate.center, lockW, lockH)
        }
        return true
    }

    private fun startConcurrentRecordingLockedOut(recorder: Recorder, expectedGen: Long) {
        val outDir = File(context.cacheDir, LIVE_RECORDINGS_DIR).apply { mkdirs() }
        val file = File(outDir, "live_${System.currentTimeMillis()}.mp4")
        val deferred = CompletableDeferred<Boolean>()
        val startSensorTs = AtomicLong(-1L)
        val startedRecording = runCatching {
            val pending = recorder.prepareRecording(context, FileOutputOptions.Builder(file).build())
            pending.start(mainExecutor) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> {
                        startSensorTs.compareAndSet(-1L, lastAnalyzedSensorTsUs)
                        synchronized(stateLock) {
                            if (activeGeneration == expectedGen && isTrackingActive) {
                                _state.value = _state.value.copy(isRecordingVideo = true)
                            }
                        }
                    }

                    is VideoRecordEvent.Finalize -> {
                        val ok = event.error == VideoRecordEvent.Finalize.ERROR_NONE &&
                            file.isFile && file.length() > 0L
                        synchronized(stateLock) {
                            if (activeGeneration == expectedGen) {
                                _state.value = _state.value.copy(isRecordingVideo = false)
                            }
                        }
                        deferred.complete(ok)
                    }
                }
            }
        }.getOrNull()

        if (startedRecording == null) {
            runCatching { file.delete() }
            deferred.complete(false)
            return
        }

        val obsoleteNow: Boolean
        synchronized(stateLock) {
            obsoleteNow = activeGeneration != expectedGen || !isTrackingActive || disposed.get()
            if (!obsoleteNow) {
                activeRecording = startedRecording
                activeRecordingFile = file
                recordingFinalizedDeferred = deferred
                recordingStartSensorTsUs = startSensorTs.get().takeIf { it >= 0L }
                // Capture start sensor ref via holder callback on finalize/stop as well
                recordingStartSensorAtomic = startSensorTs
            }
        }
        if (obsoleteNow) {
            runCatching { startedRecording.stop() }
            runCatching { startedRecording.close() }
        }
    }

    private var recordingStartSensorAtomic: AtomicLong? = null

    private data class DetachedTrackingSnapshot(
        val stopGeneration: Long,
        val engine: LiveEncoderEngine?,
        val plate: LivePlateCalibrationState?,
        val trackingWidth: Int,
        val trackingHeight: Int,
        val recording: Recording?,
        val recordingFile: File?,
        val recordingDeferred: CompletableDeferred<Boolean>?,
        val startSensorTsAtomic: AtomicLong?,
    )

    private fun detachActiveTrackingForStop(): DetachedTrackingSnapshot? {
        synchronized(trackingExecutionLock) {
            synchronized(stateLock) {
                if (!isTrackingActive) return null
                val stopGen = ++activeGeneration
                isTrackingActive = false
                needsTrackerInit = false
                pendingTapPoint = null
                pendingAutoDetect = false
                val activeEngine = engine
                val plate = activePlate
                val tw = trackerWidth
                val th = trackerHeight
                val rec = activeRecording
                val recFile = activeRecordingFile
                val recDef = recordingFinalizedDeferred
                val startAtom = recordingStartSensorAtomic
                activeRecording = null
                activeRecordingFile = null
                recordingFinalizedDeferred = null
                recordingStartSensorTsUs = null
                recordingStartSensorAtomic = null
                tracker?.reset()
                tracker = null
                trackerWidth = 0
                trackerHeight = 0
                engine = null
                _trackingOverlayState.value = LiveTrackingOverlayState()
                return DetachedTrackingSnapshot(
                    stopGeneration = stopGen,
                    engine = activeEngine,
                    plate = plate,
                    trackingWidth = tw,
                    trackingHeight = th,
                    recording = rec,
                    recordingFile = recFile,
                    recordingDeferred = recDef,
                    startSensorTsAtomic = startAtom,
                )
            }
        }
    }

    private fun buildCompletedResult(
        detached: DetachedTrackingSnapshot,
        setup: EncoderSetup,
        recordingFinalizedOk: Boolean = false,
    ): LiveCompletedSetResult? {
        val activeEngine = detached.engine ?: return null
        val plate = detached.plate ?: return null
        val snapshotTracking = activeEngine.snapshotTracking()
        val liveReps = activeEngine.repetitions

        var alignedFile: File? = null
        var alignedIndex: VideoFrameIndex? = null
        var finalCalibration = plate.calibration
        var finalTracking = snapshotTracking
        var finalAnalysis: EncoderAnalysis? = null

        val candidateFile = detached.recordingFile
        if (recordingFinalizedOk && candidateFile != null && candidateFile.isFile && candidateFile.length() > 0L) {
            val videoIndex = runCatching { VideoFrameIndexer.indexFromPath(candidateFile.absolutePath) }.getOrNull()
            val startSensorTs = detached.startSensorTsAtomic?.get()?.takeIf { it >= 0L }
            val aligned = if (videoIndex != null) {
                LiveRecordedVideoAligner.align(
                    calibration = plate.calibration,
                    tracking = snapshotTracking,
                    trackingWidth = detached.trackingWidth,
                    trackingHeight = detached.trackingHeight,
                    videoIndex = videoIndex,
                    recordingStartSensorTsUs = startSensorTs,
                )
            } else {
                null
            }
            if (videoIndex != null && aligned != null) {
                val alignedAnalysis = activeEngine.buildFinalAnalysisFromAligned(
                    setup = setup,
                    alignedCalibration = aligned.calibration,
                    alignedTracking = aligned.tracking,
                )
                if (alignedAnalysis != null) {
                    alignedFile = candidateFile
                    alignedIndex = videoIndex
                    finalCalibration = aligned.calibration
                    finalTracking = aligned.tracking
                    finalAnalysis = alignedAnalysis
                }
            }
        }

        if (alignedFile == null && candidateFile != null) {
            runCatching { candidateFile.delete() }
        }
        val effectiveAnalysis = finalAnalysis ?: activeEngine.buildFinalAnalysis(setup)
        val hasAnyReps = liveReps.isNotEmpty() || (effectiveAnalysis?.repetitions?.isNotEmpty() == true)
        if (!hasAnyReps && alignedFile != null) {
            runCatching { alignedFile.delete() }
            alignedFile = null
            alignedIndex = null
        }

        return LiveCompletedSetResult(
            calibration = finalCalibration,
            tracking = finalTracking,
            analysis = effectiveAnalysis,
            liveReps = liveReps,
            observedFps = activeEngine.observedFps,
            isFreePoint = plate.isFreePoint,
            recordedVideoFile = alignedFile,
            recordedVideoIndex = alignedIndex,
        )
    }

    private fun publishCompletedSet(stopGen: Long, result: LiveCompletedSetResult?): LiveCompletedSetResult? {
        synchronized(stateLock) {
            if (activeGeneration != stopGen || disposed.get()) {
                result?.recordedVideoFile?.let { file -> runCatching { file.delete() } }
                return null
            }
            val hasReps = result != null &&
                (result.liveReps.isNotEmpty() || (result.analysis?.repetitions?.isNotEmpty() == true))
            val sanitizedResult = if (hasReps) {
                result
            } else {
                result?.recordedVideoFile?.let { file -> runCatching { file.delete() } }
                result?.copy(recordedVideoFile = null, recordedVideoIndex = null)
            }
            lastCompletedSet = sanitizedResult
            _trackingOverlayState.value = LiveTrackingOverlayState()
            _state.value = _state.value.copy(
                stage = if (hasReps) LiveEncoderStage.SUMMARY else LiveEncoderStage.READY,
                phase = LiveMovementPhase.IDLE,
                currentVelocityMps = null,
                currentCenter = if (!hasReps) activePlate?.center else null,
                recentTrail = emptyList(),
                autoStopCountdownSec = null,
                bottomPauseElapsedSec = null,
                liveBarPath = null,
                isRecordingVideo = false,
            )
            return sanitizedResult
        }
    }

    /** Stops the live set synchronously (prefer [stopLiveSetAsync] from UI callers). */
    fun stopLiveSet(setup: EncoderSetup): LiveCompletedSetResult? {
        val detached = detachActiveTrackingForStop() ?: return synchronized(stateLock) { lastCompletedSet }
        detached.recording?.let { rec ->
            runCatching { rec.stop() }
            runCatching { rec.close() }
        }
        val result = buildCompletedResult(detached, setup, recordingFinalizedOk = false)
        return publishCompletedSet(detached.stopGeneration, result)
    }

    /**
     * Detaches real-time tracking immediately on the caller thread, waits briefly for any active
     * MP4 recording to finalize, aligns timestamps/coordinates, and runs canonical smoothing,
     * segmentation, and idle-margin trimming on background dispatchers so the UI never stutters.
     */
    suspend fun stopLiveSetAsync(setup: EncoderSetup): LiveCompletedSetResult? {
        val detached = detachActiveTrackingForStop() ?: return synchronized(stateLock) { lastCompletedSet }
        detached.recording?.let { rec -> runCatching { rec.stop() } }
        val result = withContext(Dispatchers.IO) {
            val finalizedOk = if (detached.recordingDeferred != null) {
                withTimeoutOrNull(RECORDING_FINALIZE_TIMEOUT_MS) {
                    detached.recordingDeferred.await()
                } == true
            } else {
                false
            }
            runCatching { detached.recording?.close() }
            buildCompletedResult(detached, setup, recordingFinalizedOk = finalizedOk)
        }
        return publishCompletedSet(detached.stopGeneration, result)
    }

    fun currentCompletedSet(): LiveCompletedSetResult? = synchronized(stateLock) { lastCompletedSet }

    /** Transfers ownership of the completed temporary MP4 file so later resets do not delete it. */
    fun consumeCompletedVideoFile(): File? = synchronized(stateLock) {
        val current = lastCompletedSet ?: return@synchronized null
        val file = current.recordedVideoFile ?: return@synchronized null
        lastCompletedSet = current.copy(recordedVideoFile = null)
        file
    }

    private fun cleanupCompletedVideoFileLocked() {
        val current = lastCompletedSet ?: return
        current.recordedVideoFile?.let { file -> runCatching { file.delete() } }
        lastCompletedSet = current.copy(recordedVideoFile = null, recordedVideoIndex = null)
    }

    /**
     * Removes one outlier repetition directly from the completed Summary snapshot (Feature #5),
     * recomputing ROM quality & velocity loss consistently across both live preview and saved analysis.
     */
    fun removeSummaryRepetition(repIndex: Int): LiveCompletedSetResult? {
        synchronized(stateLock) {
            val current = lastCompletedSet ?: return null
            val currentAnalysis = current.analysis
            val updatedAnalysis = if (currentAnalysis != null &&
                currentAnalysis.repetitions.size > 1 &&
                repIndex in currentAnalysis.repetitions.indices
            ) {
                val targetOrdinal = currentAnalysis.repetitions[repIndex].ordinal
                EncoderAnalyzer.removeRepetition(currentAnalysis, targetOrdinal)
            } else {
                currentAnalysis
            }

            val updatedLiveReps = if (current.liveReps.size > 1 && repIndex in current.liveReps.indices) {
                val filtered = current.liveReps.filterIndexed { idx, _ -> idx != repIndex }
                var runningBest = 0.0
                val baselineRom = filtered.firstOrNull()?.romMeters
                val romThreshold = alertConfig.romDropThresholdPercent
                filtered.mapIndexed { idx, rep ->
                    runningBest = max(runningBest, rep.mcvMps)
                    val vl = if (runningBest > 0.0) {
                        (100.0 * (runningBest - rep.mcvMps) / runningBest).coerceAtLeast(0.0)
                    } else 0.0
                    val romDrop = if (idx == 0 || baselineRom == null || baselineRom <= 1e-6) {
                        null
                    } else {
                        ((baselineRom - rep.romMeters) / baselineRom * 100.0).coerceAtLeast(0.0)
                    }
                    val shortRom = romDrop != null && romThreshold != null && romDrop >= romThreshold.toDouble()
                    rep.copy(
                        repNumber = idx + 1,
                        velocityLossPercent = vl,
                        romDropPercent = romDrop,
                        shortRomAlert = shortRom,
                    )
                }
            } else {
                current.liveReps
            }

            val updated = current.copy(
                analysis = updatedAnalysis,
                liveReps = updatedLiveReps,
            )
            lastCompletedSet = updated
            return updated
        }
    }

    /** Returns from SUMMARY to READY keeping the current tripod & plate calibration intact. */
    fun prepareNextSet() {
        synchronized(trackingExecutionLock) {
            synchronized(stateLock) {
                activeGeneration++
                isTrackingActive = false
                needsTrackerInit = false
                pendingTapPoint = null
                pendingAutoDetect = false
                tracker?.reset()
                tracker = null
                trackerWidth = 0
                trackerHeight = 0
                engine = null
                cleanupCompletedVideoFileLocked()
                lastCompletedSet = null
                trailBuffer.clear()
                _trackingOverlayState.value = LiveTrackingOverlayState()
                _state.value = _state.value.copy(
                    stage = if (activePlate != null) LiveEncoderStage.READY else LiveEncoderStage.CALIBRATING,
                    trackingStatus = null,
                    currentCenter = activePlate?.center,
                    recentTrail = emptyList(),
                    phase = LiveMovementPhase.IDLE,
                    currentVelocityMps = null,
                    repetitions = emptyList(),
                    bestMcvMps = null,
                    latestVelocityLossPercent = null,
                    isRecordingVideo = false,
                    detectingPlate = false,
                )
            }
        }
    }

    fun unbind() {
        val recToStop: Recording?
        val fileToDelete: File?
        synchronized(trackingExecutionLock) {
            synchronized(stateLock) {
                activeGeneration++
                isTrackingActive = false
                needsTrackerInit = false
                pendingTapPoint = null
                pendingAutoDetect = false
                recToStop = activeRecording
                fileToDelete = activeRecordingFile
                activeRecording = null
                activeRecordingFile = null
                recordingFinalizedDeferred?.complete(false)
                recordingFinalizedDeferred = null
                recordingStartSensorTsUs = null
                recordingStartSensorAtomic = null
                tracker?.reset()
                tracker = null
                trackerWidth = 0
                trackerHeight = 0
                engine = null
                cleanupCompletedVideoFileLocked()
                _trackingOverlayState.value = LiveTrackingOverlayState()
                _state.value = _state.value.copy(torchEnabled = false, detectingPlate = false, isRecordingVideo = false)
            }
        }
        recToStop?.let { rec ->
            runCatching { rec.stop() }
            runCatching { rec.close() }
        }
        fileToDelete?.let { f -> runCatching { f.delete() } }
        runCatching { boundCamera?.cameraControl?.enableTorch(false) }
        boundCamera = null
        boundPreview = null
        boundAnalysis = null
        boundRecorder = null
        boundVideoCapture = null
        _surfaceRequest.value = null
        runCatching { provider?.unbindAll() }
    }

    fun dispose() {
        if (!disposed.compareAndSet(false, true)) return
        unbind()
        provider = null
        runCatching { analyzerExecutor.shutdownNow() }
        runCatching { File(context.cacheDir, LIVE_RECORDINGS_DIR).deleteRecursively() }
    }

    private fun previewOrientedSize(): Pair<Int, Int>? {
        val info = boundPreview?.resolutionInfo ?: return null
        val res = info.resolution
        val rot = ((info.rotationDegrees % 360) + 360) % 360
        return if (rot == 90 || rot == 270) res.height to res.width else res.width to res.height
    }

    private fun analyzeImage(imageProxy: ImageProxy) {
        try {
            if (disposed.get()) return
            val tsUs = imageProxy.imageInfo.timestamp / 1_000L
            lastAnalyzedSensorTsUs = tsUs
            val trackingNow: Boolean
            val hasPendingCalib: Boolean
            val needDimensions: Boolean
            val mirrorX: Boolean
            val snapshotGen: Long
            synchronized(stateLock) {
                trackingNow = isTrackingActive
                hasPendingCalib = pendingTapPoint != null || pendingAutoDetect
                needDimensions = _state.value.frameWidth == 0
                mirrorX = activeLensFacing == CameraSelector.LENS_FACING_FRONT
                snapshotGen = activeGeneration
            }

            // When idle and no calibration tap is queued, throttle extraction to ~6 fps to keep CPU cool.
            if (!trackingNow && !hasPendingCalib && !needDimensions && tsUs - lastIdleExtractUs < 160_000L) {
                return
            }

            val yPlane = imageProxy.planes.firstOrNull() ?: return
            val rawCrop = imageProxy.cropRect
            val rotDeg = imageProxy.imageInfo.rotationDegrees
            val previewSize = previewOrientedSize()
            val alignedCrop = if (previewSize != null) {
                LiveAspectCrop.alignCropToAspect(
                    cropLeft = rawCrop.left,
                    cropTop = rawCrop.top,
                    cropWidth = rawCrop.width(),
                    cropHeight = rawCrop.height(),
                    rotationDegrees = rotDeg,
                    previewOrientedWidth = previewSize.first,
                    previewOrientedHeight = previewSize.second,
                )
            } else {
                AspectCropRect(rawCrop.left, rawCrop.top, rawCrop.width(), rawCrop.height())
            }

            val neededRow = (alignedCrop.width - 1) * yPlane.pixelStride + 1
            val scratch = rowScratch?.takeIf { it.size >= neededRow } ?: ByteArray(neededRow).also { rowScratch = it }
            // Both idle calibration and active tracking consume `gray` synchronously inside
            // analyzeImage() without retaining references across frames, so reuse yOutputScratch always.
            val gray = MediaCodecYPlaneExtractor.extractFromByteBuffer(
                buffer = yPlane.buffer,
                rowStride = yPlane.rowStride,
                pixelStride = yPlane.pixelStride,
                cropLeft = alignedCrop.left,
                cropTop = alignedCrop.top,
                cropWidth = alignedCrop.width,
                cropHeight = alignedCrop.height,
                rotationDegrees = rotDeg,
                maximumDimension = maxTrackingDim,
                rowScratch = scratch,
                outputScratch = yOutputScratch,
                mirrorHorizontal = mirrorX,
            ).also {
                yOutputScratch = it.pixels
            }

            if (!trackingNow) {
                lastIdleExtractUs = tsUs
                if (tsUs - lastLumaSampleUs >= 500_000L) {
                    lastLumaSampleUs = tsUs
                    val meanLuma = estimateMeanLuma(gray)
                    synchronized(stateLock) {
                        if (activeGeneration == snapshotGen) {
                            val wasLow = _state.value.isLowLightScene
                            val nowLow = if (wasLow) meanLuma < 62.0 else meanLuma < 50.0
                            if (nowLow != wasLow) {
                                _state.value = _state.value.copy(isLowLightScene = nowLow)
                            }
                        }
                    }
                }
            }

            synchronized(stateLock) {
                if (activeGeneration != snapshotGen) return
                if (_state.value.frameWidth != gray.width || _state.value.frameHeight != gray.height) {
                    _state.value = _state.value.copy(frameWidth = gray.width, frameHeight = gray.height)
                }
            }

            if (!trackingNow) {
                handleIdleCalibrationRequests(gray, snapshotGen)
            } else {
                handleActiveTrackingFrame(gray, tsUs, snapshotGen)
            }
        } catch (_: Throwable) {
            // Never allow an analyzer exception to kill the CameraX ImageAnalysis pipeline.
        } finally {
            imageProxy.close()
        }
    }

    private fun handleIdleCalibrationRequests(frame: GrayFrame, expectedGen: Long) {
        val tap: ImagePoint?
        val runAuto: Boolean
        val diameterCm: Double
        synchronized(stateLock) {
            if (activeGeneration != expectedGen || isTrackingActive) return
            tap = pendingTapPoint
            runAuto = pendingAutoDetect
            pendingTapPoint = null
            pendingAutoDetect = false
            diameterCm = plateDiameterCm
        }
        if (tap == null && !runAuto) return

        try {
            val clampedTap = tap?.let {
                ImagePoint(
                    it.x.coerceIn(0.0, frame.width - 1.0),
                    it.y.coerceIn(0.0, frame.height - 1.0),
                )
            }
            val outcome = if (clampedTap != null) {
                detector.detectAssisted(frame, clampedTap)
            } else {
                detector.detectAutomatic(frame)
            }

            when (outcome) {
                is PlateDetectionOutcome.Found -> {
                    val det = outcome.detection
                    val plateState = buildCalibrationFromDetection(det, diameterCm)
                    synchronized(stateLock) {
                        if (activeGeneration != expectedGen || isTrackingActive) return
                        activePlate = plateState
                        _state.value = _state.value.copy(
                            stage = LiveEncoderStage.READY,
                            plate = plateState,
                            currentCenter = plateState.center,
                            detectingPlate = false,
                            detectionMessage = null,
                        )
                    }
                    lockFocusOnFramePoint(plateState.center, frame.width, frame.height)
                    mainExecutor.execute(onPlateLocked)
                }

                is PlateDetectionOutcome.Ambiguous,
                is PlateDetectionOutcome.NotFound,
                -> {
                    if (clampedTap != null) {
                        val fallbackDiameter = (min(frame.width, frame.height) * 0.22)
                            .coerceIn(36.0, min(frame.width, frame.height) * 0.55)
                        val perspective = PlanePerspectiveModel(
                            majorAxisPx = fallbackDiameter,
                            minorAxisPx = fallbackDiameter,
                            angleRadians = 0.0,
                        )
                        val cal = MetricCalibrator.createFromEllipse(
                            frameIndex = 0,
                            center = clampedTap,
                            perspective = perspective,
                            referenceLengthM = diameterCm / 100.0,
                            endpointAngleRadians = 0.0,
                        )
                        val fallbackPlate = LivePlateCalibrationState(
                            center = clampedTap,
                            majorAxisPx = fallbackDiameter,
                            minorAxisPx = fallbackDiameter,
                            angleRadians = 0.0,
                            calibration = cal,
                            isAutoDetected = false,
                            obliqueWarning = false,
                        )
                        synchronized(stateLock) {
                            if (activeGeneration != expectedGen || isTrackingActive) return
                            activePlate = fallbackPlate
                            _state.value = _state.value.copy(
                                stage = LiveEncoderStage.READY,
                                plate = fallbackPlate,
                                currentCenter = fallbackPlate.center,
                                detectingPlate = false,
                                detectionMessage = "manual_adjust",
                            )
                        }
                        lockFocusOnFramePoint(fallbackPlate.center, frame.width, frame.height)
                        mainExecutor.execute(onPlateLocked)
                    } else {
                        synchronized(stateLock) {
                            if (activeGeneration != expectedGen || isTrackingActive) return
                            _state.value = _state.value.copy(
                                detectingPlate = false,
                                detectionMessage = "auto_not_found",
                            )
                        }
                    }
                }
            }
        } finally {
            synchronized(stateLock) {
                if (activeGeneration == expectedGen && _state.value.detectingPlate) {
                    _state.value = _state.value.copy(detectingPlate = false)
                }
            }
        }
    }

    private fun handleActiveTrackingFrame(frame: GrayFrame, rawTsUs: Long, expectedGen: Long) {
        val shouldNotifyLost: Boolean
        val update: LiveEncoderFrameUpdate
        synchronized(trackingExecutionLock) {
            val activeTracker: PyramidalKltMotionTracker
            val activeEngine: LiveEncoderEngine
            val plate: LivePlateCalibrationState
            val shouldInit: Boolean
            val shouldRecenter: Boolean
            val relockTap: ImagePoint?
            synchronized(stateLock) {
                if (!isTrackingActive || activeGeneration != expectedGen) return
                activeTracker = tracker ?: return
                activeEngine = engine ?: return
                plate = activePlate ?: return
                shouldInit = needsTrackerInit
                shouldRecenter = autoRecenterOnStart
                relockTap = pendingRelockTap
                needsTrackerInit = false
                autoRecenterOnStart = false
                pendingRelockTap = null
            }

            // Guard against any unexpected HAL frame dimension change during an active set.
            if (!shouldInit && trackerWidth > 0 && (frame.width != trackerWidth || frame.height != trackerHeight)) {
                return
            }

            val tsUs = if (lastTrackingTimestampUs >= 0L && rawTsUs <= lastTrackingTimestampUs) {
                lastTrackingTimestampUs + 1_000L
            } else {
                rawTsUs
            }
            lastTrackingTimestampUs = tsUs

            val trackingResult = when {
                shouldInit -> {
                    trackerWidth = frame.width
                    trackerHeight = frame.height
                    val seedCenter = if (shouldRecenter) {
                        findRecenteredPlateCenter(frame, plate) ?: plate.center
                    } else {
                        plate.center
                    }
                    val clamped = ImagePoint(
                        seedCenter.x.coerceIn(1.0, frame.width - 2.0),
                        seedCenter.y.coerceIn(1.0, frame.height - 2.0),
                    )
                    activeTracker.initialize(frame, tsUs, clamped)
                }

                relockTap != null -> {
                    trackerWidth = frame.width
                    trackerHeight = frame.height
                    val clampedTap = ImagePoint(
                        relockTap.x.coerceIn(1.0, frame.width - 2.0),
                        relockTap.y.coerceIn(1.0, frame.height - 2.0),
                    )
                    val seed = if (plate.isFreePoint) {
                        clampedTap
                    } else {
                        val assisted = detector.detectAssisted(frame, clampedTap)
                        if (assisted is PlateDetectionOutcome.Found) assisted.detection.center else clampedTap
                    }
                    lostNotifiedInStreak = false
                    activeTracker.initialize(frame, tsUs, seed)
                }

                else -> {
                    val tracked = activeTracker.track(frame, tsUs)
                    if (tracked.sample.status == TrackingStatus.LOST) {
                        if (!plate.isFreePoint) {
                            tryAutoReacquire(frame, tsUs, activeTracker, plate) ?: tracked
                        } else {
                            tracked
                        }
                    } else {
                        lostNotifiedInStreak = false
                        tracked
                    }
                }
            }

            val currentPt = trackingResult.sample.point
            if (currentPt != null) {
                lastKnownCenter = currentPt
                trailBuffer.addLast(currentPt)
                while (trailBuffer.size > 40) trailBuffer.removeFirst()
            }

            shouldNotifyLost = trackingResult.sample.status == TrackingStatus.LOST && !lostNotifiedInStreak
            if (shouldNotifyLost) lostNotifiedInStreak = true

            update = activeEngine.processFrame(tsUs, trackingResult)

            // Publish 60Hz overlay coordinates only to the Canvas host so root UI stays quiet.
            _trackingOverlayState.value = LiveTrackingOverlayState(
                trackingStatus = update.trackingStatus,
                currentCenter = currentPt,
                recentTrail = trailBuffer.toList(),
            )

            // Publish low-frequency telemetry strictly under stateLock + generation guard so root HUD
            // recomposes only when integer FPS, phase, reps, or countdowns actually change.
            val roundedFps = update.observedFps.roundToInt().toDouble()
            val roundedPauseSec = update.bottomPauseElapsedSec?.let { (it * 10.0).roundToInt() / 10.0 }
            synchronized(stateLock) {
                if (!isTrackingActive || activeGeneration != expectedGen) return
                val cur = _state.value
                if (cur.stage != LiveEncoderStage.TRACKING ||
                    cur.observedFps != roundedFps ||
                    cur.trackingStatus != update.trackingStatus ||
                    cur.phase != update.phase ||
                    cur.repetitions != update.repetitions ||
                    cur.bestMcvMps != update.bestMcvMps ||
                    cur.latestVelocityLossPercent != update.latestVelocityLossPercent ||
                    cur.autoStopCountdownSec != update.autoStopCountdownSec ||
                    cur.bottomPauseElapsedSec != roundedPauseSec ||
                    cur.liveBarPath !== update.liveBarPath
                ) {
                    _state.value = cur.copy(
                        stage = LiveEncoderStage.TRACKING,
                        observedFps = roundedFps,
                        trackingStatus = update.trackingStatus,
                        phase = update.phase,
                        repetitions = update.repetitions,
                        bestMcvMps = update.bestMcvMps,
                        latestVelocityLossPercent = update.latestVelocityLossPercent,
                        autoStopCountdownSec = update.autoStopCountdownSec,
                        bottomPauseElapsedSec = roundedPauseSec,
                        liveBarPath = update.liveBarPath,
                    )
                }
            }
        }

        if (shouldNotifyLost) {
            mainExecutor.execute(onTrackingLost)
        }
        if (update.eccentricPauseCueTriggered) {
            mainExecutor.execute(onEccentricPauseCue)
        }
        update.newlyCompletedRep?.let { rep ->
            mainExecutor.execute { onRepCompleted(rep) }
        }
        if (update.autoStopTriggered) {
            mainExecutor.execute(onAutoStopRequested)
        }
    }

    /**
     * Re-locates the barbell plate after a solo countdown (unrack/walkout): prefers local assisted
     * detection around the calibrated position (immune to background plate trees), then falls back
     * to diameter-matched automatic detection if the lifter stepped farther back.
     */
    private fun findRecenteredPlateCenter(
        frame: GrayFrame,
        plate: LivePlateCalibrationState,
    ): ImagePoint? {
        val anchor = ImagePoint(
            plate.center.x.coerceIn(1.0, frame.width - 2.0),
            plate.center.y.coerceIn(1.0, frame.height - 2.0),
        )
        val assisted = detector.detectAssisted(frame, anchor)
        if (assisted is PlateDetectionOutcome.Found && isDiameterConsistent(assisted.detection.diameterPx, plate.majorAxisPx)) {
            return assisted.detection.center
        }
        val auto = detector.detectAutomatic(frame)
        if (auto is PlateDetectionOutcome.Found && isDiameterConsistent(auto.detection.diameterPx, plate.majorAxisPx)) {
            return auto.detection.center
        }
        return null
    }

    private fun tryAutoReacquire(
        frame: GrayFrame,
        tsUs: Long,
        activeTracker: PyramidalKltMotionTracker,
        plate: LivePlateCalibrationState,
    ) = if (tsUs - lastReacquireAttemptUs >= 350_000L) {
        lastReacquireAttemptUs = tsUs
        val anchor = lastKnownCenter ?: plate.center
        val clampedAnchor = ImagePoint(
            anchor.x.coerceIn(1.0, frame.width - 2.0),
            anchor.y.coerceIn(1.0, frame.height - 2.0),
        )
        val assisted = detector.detectAssisted(frame, clampedAnchor)
        val foundCenter = when {
            assisted is PlateDetectionOutcome.Found &&
                assisted.detection.confidence >= 0.68 &&
                isDiameterConsistent(assisted.detection.diameterPx, plate.majorAxisPx) ->
                assisted.detection.center
            else -> {
                val auto = detector.detectAutomatic(frame)
                if (auto is PlateDetectionOutcome.Found &&
                    auto.detection.confidence >= 0.78 &&
                    isDiameterConsistent(auto.detection.diameterPx, plate.majorAxisPx)
                ) {
                    auto.detection.center
                } else null
            }
        }
        if (foundCenter != null) {
            lostNotifiedInStreak = false
            activeTracker.initialize(frame, tsUs, foundCenter)
        } else null
    } else {
        null
    }

    private fun estimateMeanLuma(frame: GrayFrame): Double {
        val w = frame.width
        val h = frame.height
        if (w <= 0 || h <= 0) return 128.0
        val step = 8
        var sum = 0L
        var count = 0
        var y = 0
        while (y < h) {
            val row = y * w
            var x = 0
            while (x < w) {
                sum += frame.pixels[row + x].toInt() and 0xFF
                count++
                x += step
            }
            y += step
        }
        return if (count > 0) sum.toDouble() / count else 128.0
    }

    private fun isDiameterConsistent(detectedPx: Double, calibratedPx: Double): Boolean {
        val ratio = detectedPx / calibratedPx.coerceAtLeast(1.0)
        return ratio in 0.75..1.28
    }

    private fun buildCalibrationFromDetection(
        detection: PlateDetection,
        diameterCm: Double,
    ): LivePlateCalibrationState {
        val major = max(detection.ellipseMajorAxisPx, detection.ellipseMinorAxisPx)
        val minor = min(detection.ellipseMajorAxisPx, detection.ellipseMinorAxisPx)
        val perspective = detection.perspectiveModel() ?: PlanePerspectiveModel(
            majorAxisPx = major,
            minorAxisPx = minor,
            angleRadians = detection.ellipseAngleRadians,
        )
        val calibration = MetricCalibrator.createFromEllipse(
            frameIndex = 0,
            center = detection.center,
            perspective = perspective,
            referenceLengthM = diameterCm / 100.0,
            endpointAngleRadians = detection.ellipseAngleRadians,
        )
        return LivePlateCalibrationState(
            center = detection.center,
            majorAxisPx = major,
            minorAxisPx = minor,
            angleRadians = detection.ellipseAngleRadians,
            calibration = calibration,
            isAutoDetected = true,
            obliqueWarning = !detection.autoCalibrationAccepted,
        )
    }

    private companion object {
        const val LIVE_RECORDINGS_DIR = "live-encoder-recordings"
        const val RECORDING_FINALIZE_TIMEOUT_MS = 4_000L
    }
}

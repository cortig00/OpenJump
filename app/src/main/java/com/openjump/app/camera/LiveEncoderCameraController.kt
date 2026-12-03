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
import androidx.camera.core.Preview
import androidx.camera.core.SessionConfig
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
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
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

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
        val swaps = (((rotationDegrees % 360) + 360) % 360) in setOf(90, 270)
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
    val errorMessage: String? = null,
)

data class LiveCompletedSetResult(
    val calibration: MetricCalibration,
    val tracking: List<TrackingFrameResult>,
    val analysis: EncoderAnalysis?,
    val liveReps: List<LiveEncoderRep>,
    val observedFps: Double,
    val isFreePoint: Boolean = false,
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
    val previewView: PreviewView = PreviewView(context).apply {
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        scaleType = PreviewView.ScaleType.FIT_CENTER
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

    private var activeLensFacing: Int = CameraSelector.LENS_FACING_BACK
    private var plateDiameterCm: Double = 45.0
    private var activeExercise: EncoderExercise = EncoderExercise.BENCH_PRESS
    private var alertConfig: LiveEncoderAlertConfig = LiveEncoderAlertConfig()
    private var rowScratch: ByteArray? = null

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

        val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
        val hasLens = runCatching { cameraProvider.hasCamera(selector) }.getOrDefault(false)
        val effectiveSelector = if (hasLens) selector else CameraSelector.DEFAULT_BACK_CAMERA
        val effectiveLens = if (hasLens) lensFacing else CameraSelector.LENS_FACING_BACK
        synchronized(stateLock) {
            if (activeGeneration != expectedGen) return
            activeLensFacing = effectiveLens
        }

        val previewSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .build()
        val analysisSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(
                ResolutionStrategy(
                    Size(640, 360),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                ),
            )
            .build()

        val preview = Preview.Builder()
            .setResolutionSelector(previewSelector)
            .build()
            .also { it.surfaceProvider = previewView.surfaceProvider }

        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(analysisSelector)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
            .build()
            .also { it.setAnalyzer(analyzerExecutor, ::analyzeImage) }

        val negotiatedRange = negotiateBestFpsRange(cameraProvider, effectiveSelector, preview, analysis)
        var camera: Camera? = if (negotiatedRange != null) {
            runCatching {
                val config = SessionConfig(listOf(preview, analysis), null, emptyList(), negotiatedRange)
                cameraProvider.bindToLifecycle(owner, effectiveSelector, config)
            }.getOrNull()
        } else {
            null
        }

        if (camera == null) {
            camera = runCatching {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(owner, effectiveSelector, preview, analysis)
            }.getOrNull()
        }

        if (camera == null) {
            synchronized(stateLock) {
                if (activeGeneration == expectedGen) {
                    _state.value = _state.value.copy(
                        stage = LiveEncoderStage.ERROR,
                        lensFacing = effectiveLens,
                        errorMessage = "camera_bind_failed",
                    )
                }
            }
            return
        }

        boundCamera = camera
        boundPreview = preview
        boundAnalysis = analysis

        val hasFlash = effectiveLens == CameraSelector.LENS_FACING_BACK &&
            runCatching { camera.cameraInfo.hasFlashUnit() }.getOrDefault(false)

        synchronized(stateLock) {
            if (activeGeneration != expectedGen) return
            _state.value = _state.value.copy(
                stage = LiveEncoderStage.CALIBRATING,
                lensFacing = effectiveLens,
                targetFps = negotiatedRange?.upper ?: 30,
                focusLocked = false,
                hasFlashUnit = hasFlash,
                torchEnabled = false,
                errorMessage = null,
            )
        }
    }

    @SuppressLint("RestrictedApi")
    private fun negotiateBestFpsRange(
        cameraProvider: ProcessCameraProvider,
        selector: CameraSelector,
        preview: Preview,
        analysis: ImageAnalysis,
    ): Range<Int>? {
        val info = runCatching { cameraProvider.getCameraInfo(selector) }.getOrNull() ?: return null
        // Prefer 30-60 adaptive range first so bright gyms run 60 fps while dim gyms can lengthen
        // shutter exposure up to 33 ms instead of starving exposure at a hard-locked 60 fps floor.
        val preferred = listOf(Range(30, 60), Range(60, 60), Range(30, 30))
        for (range in preferred) {
            val supported = runCatching {
                val cfg = SessionConfig(listOf(preview, analysis), null, emptyList(), range)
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
            val vw = previewView.width.toFloat()
            val vh = previewView.height.toFloat()
            if (vw <= 1f || vh <= 1f) return@execute

            val scale = min(vw / frameWidth.toFloat(), vh / frameHeight.toFloat())
            val contentW = frameWidth * scale
            val contentH = frameHeight * scale
            val left = (vw - contentW) * 0.5f
            val top = (vh - contentH) * 0.5f
            val screenX = left + (framePoint.x.toFloat() / (frameWidth - 1f)) * contentW
            val screenY = top + (framePoint.y.toFloat() / (frameHeight - 1f)) * contentH

            val started = runCatching {
                val meteringPoint = previewView.meteringPointFactory.createPoint(screenX, screenY)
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
        synchronized(trackingExecutionLock) {
            synchronized(stateLock) {
                val plate = activePlate ?: return false
                if (!LiveEncoderEngine.isCalibrationUsable(plate.calibration)) return false
                activeGeneration++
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
                        ),
                    )
                } else {
                    PyramidalKltMotionTracker(
                        config = PyramidalKltMotionTracker.Config(
                            targetEllipse = plate.ellipseTarget,
                            enableCircularReanchor = true,
                            reanchorIntervalFrames = 2,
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

                lockPlate = plate
                lockW = _state.value.frameWidth
                lockH = _state.value.frameHeight

                _state.value = _state.value.copy(
                    stage = LiveEncoderStage.TRACKING,
                    trackingStatus = TrackingStatus.TRACKING,
                    currentCenter = plate.center,
                    recentTrail = emptyList(),
                    phase = LiveMovementPhase.IDLE,
                    currentVelocityMps = 0.0,
                    repetitions = emptyList(),
                    bestMcvMps = null,
                    latestVelocityLossPercent = null,
                    autoStopCountdownSec = null,
                    bottomPauseElapsedSec = null,
                    liveBarPath = null,
                    detectingPlate = false,
                    detectionMessage = null,
                )
            }
        }
        // Freeze ImageAnalysis target rotation to the current display rotation for the whole set.
        previewView.display?.rotation?.let { rot ->
            runCatching { boundAnalysis?.targetRotation = rot }
        }
        if (!_state.value.focusLocked) {
            lockFocusOnFramePoint(lockPlate.center, lockW, lockH)
        }
        return true
    }

    private data class DetachedTrackingSnapshot(
        val stopGeneration: Long,
        val engine: LiveEncoderEngine?,
        val plate: LivePlateCalibrationState?,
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
                tracker?.reset()
                tracker = null
                trackerWidth = 0
                trackerHeight = 0
                engine = null
                return DetachedTrackingSnapshot(stopGen, activeEngine, plate)
            }
        }
    }

    private fun buildCompletedResult(
        detached: DetachedTrackingSnapshot,
        setup: EncoderSetup,
    ): LiveCompletedSetResult? {
        val activeEngine = detached.engine ?: return null
        val plate = detached.plate ?: return null
        return LiveCompletedSetResult(
            calibration = plate.calibration,
            tracking = activeEngine.snapshotTracking(),
            analysis = activeEngine.buildFinalAnalysis(setup),
            liveReps = activeEngine.repetitions,
            observedFps = activeEngine.observedFps,
            isFreePoint = plate.isFreePoint,
        )
    }

    private fun publishCompletedSet(stopGen: Long, result: LiveCompletedSetResult?): LiveCompletedSetResult? {
        synchronized(stateLock) {
            if (activeGeneration != stopGen || disposed.get()) return null
            lastCompletedSet = result
            val hasReps = result != null &&
                (result.liveReps.isNotEmpty() || (result.analysis?.repetitions?.isNotEmpty() == true))
            _state.value = _state.value.copy(
                stage = if (hasReps) LiveEncoderStage.SUMMARY else LiveEncoderStage.READY,
                phase = LiveMovementPhase.IDLE,
                currentVelocityMps = null,
                recentTrail = emptyList(),
                autoStopCountdownSec = null,
                bottomPauseElapsedSec = null,
                liveBarPath = null,
            )
            return result
        }
    }

    /** Stops the live set synchronously (prefer [stopLiveSetAsync] from UI callers). */
    fun stopLiveSet(setup: EncoderSetup): LiveCompletedSetResult? {
        val detached = detachActiveTrackingForStop() ?: return synchronized(stateLock) { lastCompletedSet }
        val result = buildCompletedResult(detached, setup)
        return publishCompletedSet(detached.stopGeneration, result)
    }

    /**
     * Detaches real-time tracking immediately on the caller thread, then runs canonical smoothing,
     * segmentation, and idle-margin trimming on [Dispatchers.Default] so the UI never stutters.
     */
    suspend fun stopLiveSetAsync(setup: EncoderSetup): LiveCompletedSetResult? {
        val detached = detachActiveTrackingForStop() ?: return synchronized(stateLock) { lastCompletedSet }
        val result = withContext(Dispatchers.Default) {
            buildCompletedResult(detached, setup)
        }
        return publishCompletedSet(detached.stopGeneration, result)
    }

    fun currentCompletedSet(): LiveCompletedSetResult? = synchronized(stateLock) { lastCompletedSet }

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
                lastCompletedSet = null
                trailBuffer.clear()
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
                    detectingPlate = false,
                )
            }
        }
    }

    fun unbind() {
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
                _state.value = _state.value.copy(torchEnabled = false, detectingPlate = false)
            }
        }
        runCatching { boundCamera?.cameraControl?.enableTorch(false) }
        boundCamera = null
        boundPreview = null
        boundAnalysis = null
        runCatching { provider?.unbindAll() }
    }

    fun dispose() {
        if (!disposed.compareAndSet(false, true)) return
        unbind()
        provider = null
        runCatching { analyzerExecutor.shutdownNow() }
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
                mirrorHorizontal = mirrorX,
            )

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

            // Publish strictly under stateLock + generation guard so stopLiveSet can never be overwritten.
            synchronized(stateLock) {
                if (!isTrackingActive || activeGeneration != expectedGen) return
                _state.value = _state.value.copy(
                    stage = LiveEncoderStage.TRACKING,
                    observedFps = update.observedFps,
                    trackingStatus = update.trackingStatus,
                    currentCenter = currentPt,
                    recentTrail = trailBuffer.toList(),
                    phase = update.phase,
                    currentVelocityMps = update.currentVelocityMps,
                    repetitions = update.repetitions,
                    bestMcvMps = update.bestMcvMps,
                    latestVelocityLossPercent = update.latestVelocityLossPercent,
                    autoStopCountdownSec = update.autoStopCountdownSec,
                    bottomPauseElapsedSec = update.bottomPauseElapsedSec,
                    liveBarPath = update.liveBarPath,
                )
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
}

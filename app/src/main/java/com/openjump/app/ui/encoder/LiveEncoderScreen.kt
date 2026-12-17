package com.openjump.app.ui.encoder

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.CameraSelector
import androidx.camera.viewfinder.core.ImplementationMode
import androidx.compose.ui.layout.ContentScale
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openjump.app.OpenJumpApp
import com.openjump.app.R
import com.openjump.app.camera.CameraStabilitySnapshot
import com.openjump.app.camera.LiveCalibrationMode
import com.openjump.app.camera.LiveCameraStabilityMonitor
import com.openjump.app.camera.LiveCompletedSetResult
import com.openjump.app.camera.LiveEncoderCameraController
import com.openjump.app.camera.LiveEncoderStage
import com.openjump.app.camera.LiveEncoderStreamState
import com.openjump.app.camera.LivePlateCalibrationState
import com.openjump.app.camera.LiveTrackingOverlayState
import com.openjump.app.encoder.EncoderDraft
import com.openjump.app.encoder.EncoderSetup
import com.openjump.app.encoder.LiveAdvancedMetricsMode
import com.openjump.app.encoder.LiveBarPathMode
import com.openjump.app.encoder.LiveEncoderAlertConfig
import com.openjump.app.encoder.LiveEncoderRep
import com.openjump.app.encoder.LiveGuided1RmEngine
import com.openjump.app.encoder.LiveGuided1RmStatus
import com.openjump.app.encoder.LiveLvpContext
import com.openjump.app.encoder.LiveMovementPhase
import com.openjump.app.encoder.LiveReadinessEstimate
import com.openjump.app.encoder.LiveReadinessStatus
import com.openjump.app.encoder.LiveRepAlertKind
import com.openjump.app.encoder.LiveRepPowerEstimate
import com.openjump.app.encoder.LiveRirEstimate
import com.openjump.app.encoder.LiveTodayProfileEstimate
import com.openjump.app.encoder.LiveTodaySessionSummary
import com.openjump.app.encoder.LiveVbtMetrics
import com.openjump.app.encoder.LiveVoiceMode
import com.openjump.app.encoder.LiveZoneCueKind
import com.openjump.app.protocol.VideoSource
import com.openjump.app.settings.EncoderSettings
import com.openjump.app.settings.MassUnit
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.tracking.TrackingStatus
import com.openjump.app.tracking.TrackingVisualStyle
import com.openjump.app.tracking.VideoPresentationGeometry
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.camera.CameraCountdownOption
import com.openjump.app.ui.camera.CameraCountdownOverlay
import com.openjump.app.ui.camera.CameraCountdownTimerButton
import com.openjump.app.ui.camera.CameraHardwareShutterHost
import com.openjump.app.ui.camera.CameraHardwareShutterPolicy
import com.openjump.app.ui.camera.CameraHorizonLevelOverlay
import com.openjump.app.ui.camera.CameraOrientationHost
import com.openjump.app.ui.camera.CameraOrientationLease
import com.openjump.app.ui.camera.CameraOrientationMode
import com.openjump.app.ui.camera.rememberCameraHorizonReading
import com.openjump.app.ui.components.PlateDiameterRulerSheet
import com.openjump.app.ui.components.WeightRulerPreset
import com.openjump.app.ui.components.WeightRulerSheet
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.selector.PlateCalibrationOverlay
import com.openjump.app.ui.selector.PlateCalibrationProposal
import com.openjump.app.ui.selector.PlateFourPointOverlay
import com.openjump.app.ui.selector.VideoCoordinateMapper
import com.openjump.app.ui.selector.VideoScaleMode
import com.openjump.app.ui.selector.ViewportSize
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.ui.titleResource
import com.openjump.app.video.AppSession
import com.openjump.app.video.RecordedVideoPublisher
import java.util.UUID
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val LiveChromeSurface = Color.Black.copy(alpha = 0.72f)
private val LiveChromeBorder = Color.White.copy(alpha = 0.22f)
private val LiveGreen: Color get() = Color(TrackingVisualStyle.trackingArgb())
private val LiveAmber: Color get() = Color(TrackingVisualStyle.uncertainArgb())
private val LiveRed: Color get() = Color(TrackingVisualStyle.lostArgb())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveEncoderScreen(
    onBack: () -> Unit,
    onOpenFullAnalysis: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val app = context.applicationContext as OpenJumpApp
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val scope = rememberCoroutineScope()

    val activeDraft by AppSession.encoderDraft.collectAsStateWithLifecycle()
    val initialDraft = activeDraft
    if (initialDraft == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val encoderSettings = remember(context) { EncoderSettings(context) }
    var currentLoadKg by rememberSaveable { mutableDoubleStateOf(initialDraft.setup.loadKg) }
    var currentPlateDiameterCm by rememberSaveable { mutableDoubleStateOf(initialDraft.sessionPlateDiameterCm) }
    val exercise = initialDraft.setup.exercise
    val activeSetup = remember(exercise, currentLoadKg) { EncoderSetup(exercise, currentLoadKg) }

    var alertConfig by remember { mutableStateOf(encoderSettings.liveAlertConfig) }
    val latestAlerts by rememberUpdatedState(alertConfig)
    val latestUnitSystem by rememberUpdatedState(unitSystem)

    var lensFacing by rememberSaveable { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var countdownOption by rememberSaveable { mutableStateOf(CameraCountdownOption.OFF) }
    var countdownRemaining by remember { mutableStateOf<Int?>(null) }
    var countdownRunId by remember { mutableIntStateOf(0) }

    var showAlertsSheet by rememberSaveable { mutableStateOf(false) }
    var showLoadRuler by rememberSaveable { mutableStateOf(false) }
    var showPlateRuler by rememberSaveable { mutableStateOf(false) }
    var showFreeLengthDialog by rememberSaveable { mutableStateOf(false) }
    var guided1RmMode by rememberSaveable { mutableStateOf(false) }
    var fourPointMode by remember { mutableStateOf(false) }
    var fourPoints by remember { mutableStateOf<List<ImagePoint>>(emptyList()) }
    var fourPointDegenerate by remember { mutableStateOf(false) }

    var finalizingSet by remember { mutableStateOf(false) }
    var savingSet by remember { mutableStateOf(false) }
    var savedBannerVisible by remember { mutableStateOf(false) }
    var saveErrorMessage by remember { mutableStateOf<String?>(null) }
    var noRepsNotice by remember { mutableStateOf(false) }
    var alertFlashNonce by remember { mutableIntStateOf(0) }
    var alertFlashActive by remember { mutableStateOf(false) }

    val spokenLimitWord = stringResource(R.string.encoder_live_spoken_limit)
    val spokenShortRomWord = stringResource(R.string.encoder_live_spoken_short_rom)
    val audioFeedback = remember(context, locale, spokenLimitWord, spokenShortRomWord) {
        LiveEncoderAudioFeedback(
            context = context,
            speechLocale = locale,
            limitSpokenWord = spokenLimitWord,
            romShortSpokenWord = spokenShortRomWord,
            lossPercentSpokenTemplate = { pct ->
                resources.getString(R.string.encoder_live_spoken_loss_percent, pct)
            },
        )
    }

    // Feature #1: Athlete LVP history + bodyweight for live readiness & today's 1RM estimation.
    val savedEncoderCandidates by remember(app, initialDraft.athleteId) {
        app.encoderRepository.athleteEncoderCandidates(initialDraft.athleteId)
    }.collectAsStateWithLifecycle(emptyList())
    val athleteEntity by remember(app, initialDraft.athleteId) {
        app.athleteRepository.observeById(initialDraft.athleteId)
    }.collectAsStateWithLifecycle(null)
    val athleteBodyWeightKg = athleteEntity?.weightKg

    // Feature #5: Hardware gyroscope/accelerometer tripod bump monitor (active only during TRACKING).
    val stabilityMonitor = remember(context) { LiveCameraStabilityMonitor(context) }
    val stabilityState by stabilityMonitor.state.collectAsStateWithLifecycle()

    // Triggers summary recomposition after 1-tap rep removal (Feature #5).
    var summaryVersion by remember { mutableIntStateOf(0) }

    // Forward-referenced auto-stop handler (Feature #2) updated once stopActiveSet is declared.
    // Stored in AtomicReference (not Compose State) so SideEffect never triggers an infinite
    // full-screen recomposition loop.
    val autoStopCallbackRef = remember { java.util.concurrent.atomic.AtomicReference<() -> Unit>({}) }

    val controller = remember(context) {
        LiveEncoderCameraController(
            context = context,
            onRepCompleted = { rep ->
                audioFeedback.onRepCompleted(rep, latestAlerts, latestUnitSystem)
                if (rep.alertKind.isTriggered) {
                    alertFlashNonce += 1
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                } else {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            },
            onPlateLocked = {
                audioFeedback.onPlateLocked(latestAlerts)
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            },
            onTrackingLost = {
                audioFeedback.onTrackingLost(latestAlerts)
            },
            onAutoStopRequested = {
                autoStopCallbackRef.get().invoke()
            },
            onEccentricPauseCue = {
                audioFeedback.onEccentricPauseCue(latestAlerts)
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            },
        )
    }

    val streamState by controller.state.collectAsStateWithLifecycle()
    val surfaceRequest by controller.surfaceRequest.collectAsStateWithLifecycle()
    SideEffect {
        controller.updateDisplayRotation(view.display?.rotation)
    }

    // Feature #1: Live readiness estimate (expected velocity pre-set + delta after Rep 1).
    val readinessEstimate = remember(
        exercise,
        currentLoadKg,
        streamState.repetitions.firstOrNull()?.mcvMps,
        savedEncoderCandidates,
        athleteBodyWeightKg,
    ) {
        LiveLvpContext.evaluateReadiness(
            exercise = exercise,
            currentLoadKg = currentLoadKg,
            firstRepMcvMps = streamState.repetitions.firstOrNull()?.mcvMps,
            savedRecords = savedEncoderCandidates,
            bodyWeightKg = athleteBodyWeightKg,
        )
    }

    // Phase A: Today's completed sets strip & inter-set fatigue for READY view.
    val todaySessionSummary = remember(exercise, currentLoadKg, savedEncoderCandidates) {
        LiveLvpContext.summarizeTodaySets(
            exercise = exercise,
            savedRecords = savedEncoderCandidates,
            currentLoadKg = currentLoadKg,
        )
    }

    // Phase C: Guided 1RM progressive ramp status (computed live from today's saved sets).
    val guided1RmStatus = remember(
        guided1RmMode,
        exercise,
        currentLoadKg,
        savedEncoderCandidates,
        athleteBodyWeightKg,
        unitSystem.mass,
    ) {
        if (guided1RmMode) {
            LiveGuided1RmEngine.evaluate(
                exercise = exercise,
                savedRecords = savedEncoderCandidates,
                currentLoadKg = currentLoadKg,
                bodyWeightKg = athleteBodyWeightKg,
                massUnit = unitSystem.mass,
            )
        } else {
            null
        }
    }

    // Phase C: Optional live HUD Power (W) & estimated RIR for latest rep
    val lastTrackedRep = streamState.repetitions.lastOrNull()
    val liveHudPower = remember(
        alertConfig.advancedMetricsMode,
        exercise,
        currentLoadKg,
        athleteBodyWeightKg,
        lastTrackedRep,
    ) {
        if (alertConfig.advancedMetricsMode == LiveAdvancedMetricsMode.HUD_AND_SUMMARY && lastTrackedRep != null) {
            LiveVbtMetrics.estimatePower(
                exercise = exercise,
                loadKg = currentLoadKg,
                bodyWeightKg = athleteBodyWeightKg,
                mcvMps = lastTrackedRep.mcvMps,
                peakVelocityMps = lastTrackedRep.peakVelocityMps,
            )
        } else {
            null
        }
    }
    val liveHudRir = remember(alertConfig.advancedMetricsMode, exercise, lastTrackedRep) {
        if (alertConfig.advancedMetricsMode == LiveAdvancedMetricsMode.HUD_AND_SUMMARY && lastTrackedRep != null) {
            LiveVbtMetrics.estimateRir(exercise, lastTrackedRep.mcvMps)
        } else {
            null
        }
    }

    // Feature #5: Activate tripod stability sensor strictly while TRACKING.
    LaunchedEffect(streamState.stage) {
        when (streamState.stage) {
            LiveEncoderStage.TRACKING -> stabilityMonitor.startMonitoring()
            LiveEncoderStage.SUMMARY -> stabilityMonitor.stopMonitoring(clearStickyFlag = false)
            else -> stabilityMonitor.stopMonitoring(clearStickyFlag = true)
        }
    }

    // Lock screen orientation as soon as the plate is calibrated or a set/countdown is active so a
    // bump on the gym bench or tripod tilt can never recreate the Activity and wipe the live set.
    val hostingActivity = remember(context) { context.findHostingActivity() }
    val orientationLease = remember(hostingActivity) {
        hostingActivity?.let { CameraOrientationLease(LiveActivityOrientationHost(it)) }
    }
    val desiredOrientation by rememberUpdatedState(
        when {
            countdownRemaining != null -> CameraOrientationMode.LOCKED
            streamState.stage == LiveEncoderStage.READY ||
                streamState.stage == LiveEncoderStage.TRACKING ||
                streamState.stage == LiveEncoderStage.SUMMARY -> CameraOrientationMode.LOCKED
            else -> CameraOrientationMode.FULL_SENSOR
        },
    )
    SideEffect { orientationLease?.update(desiredOrientation) }

    // Keep screen awake while in the live gym view.
    DisposableEffect(view) {
        val prev = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = prev }
    }

    DisposableEffect(controller, audioFeedback, orientationLease, stabilityMonitor) {
        onDispose {
            stabilityMonitor.stopMonitoring(clearStickyFlag = true)
            orientationLease?.release()
            controller.dispose()
            audioFeedback.release()
        }
    }

    LaunchedEffect(alertFlashNonce) {
        if (alertFlashNonce > 0) {
            alertFlashActive = true
            delay(900L)
            alertFlashActive = false
        }
    }

    LaunchedEffect(savedBannerVisible) {
        if (savedBannerVisible) {
            delay(3_200L)
            savedBannerVisible = false
        }
    }

    LaunchedEffect(noRepsNotice) {
        if (noRepsNotice) {
            delay(2_800L)
            noRepsNotice = false
        }
    }

    // Camera permission handling.
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> hasCameraPermission = granted }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    var lifecycleStarted by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner, orientationLease) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> lifecycleStarted = true
                Lifecycle.Event.ON_RESUME -> {
                    orientationLease?.acquire()
                    orientationLease?.update(desiredOrientation)
                }
                Lifecycle.Event.ON_PAUSE -> orientationLease?.release()
                Lifecycle.Event.ON_STOP -> {
                    lifecycleStarted = false
                    countdownRemaining = null
                    controller.unbind()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            orientationLease?.acquire()
            orientationLease?.update(desiredOrientation)
        }
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(hasCameraPermission, lifecycleStarted, lensFacing) {
        if (hasCameraPermission && lifecycleStarted) {
            controller.configure(
                owner = lifecycleOwner,
                exercise = exercise,
                plateDiameterCm = currentPlateDiameterCm,
                alerts = latestAlerts,
                lensFacing = lensFacing,
            )
        }
    }

    fun startOrCountdown() {
        if (streamState.stage != LiveEncoderStage.READY) return
        saveErrorMessage = null
        noRepsNotice = false
        if (countdownOption == CameraCountdownOption.OFF) {
            if (controller.startLiveSet(recenterAfterCountdown = false)) {
                audioFeedback.onSetStarted(latestAlerts)
            }
        } else {
            countdownRunId += 1
            countdownRemaining = countdownOption.seconds
        }
    }

    fun stopActiveSet(triggeredByAutoStop: Boolean = false) {
        if (finalizingSet || streamState.stage != LiveEncoderStage.TRACKING) return
        countdownRemaining = null
        finalizingSet = true
        if (triggeredByAutoStop) {
            audioFeedback.onAutoStopCompleted(latestAlerts)
        }
        val setupSnapshot = activeSetup
        scope.launch {
            try {
                val completed = controller.stopLiveSetAsync(setupSnapshot)
                summaryVersion += 1
                if (completed == null || (completed.liveReps.isEmpty() && completed.analysis?.repetitions.isNullOrEmpty())) {
                    noRepsNotice = true
                }
            } finally {
                finalizingSet = false
            }
        }
    }
    SideEffect {
        autoStopCallbackRef.set { stopActiveSet(triggeredByAutoStop = true) }
    }

    LaunchedEffect(countdownRunId) {
        val initialSeconds = countdownRemaining ?: return@LaunchedEffect
        for (sec in initialSeconds downTo 1) {
            countdownRemaining = sec
            audioFeedback.onCountdownTick(latestAlerts)
            delay(1_000L)
            if (countdownRemaining == null) return@LaunchedEffect
        }
        countdownRemaining = null
        if (controller.startLiveSet(recenterAfterCountdown = true)) {
            audioFeedback.onSetStarted(latestAlerts)
        }
    }

    // Physical volume / Bluetooth shutter button hands-free control.
    val latestStage by rememberUpdatedState(streamState.stage)
    val latestCountdown by rememberUpdatedState(countdownRemaining != null)
    val latestModalOpen by rememberUpdatedState(
        showAlertsSheet || showLoadRuler || showPlateRuler || showFreeLengthDialog,
    )
    val latestStart by rememberUpdatedState<() -> Unit>({ startOrCountdown() })
    val latestStop by rememberUpdatedState<() -> Unit>({ stopActiveSet() })
    val shutterHost = remember(context) {
        var ctx = context
        while (ctx is android.content.ContextWrapper) {
            if (ctx is CameraHardwareShutterHost) break
            ctx = ctx.baseContext
        }
        ctx as? CameraHardwareShutterHost
    }
    DisposableEffect(shutterHost) {
        var lastTriggerMs = -1L
        shutterHost?.setCameraShutterKeyHandler { event ->
            if (!CameraHardwareShutterPolicy.isShutterKeyCode(event.keyCode) || latestModalOpen) {
                return@setCameraShutterKeyHandler false
            }
            if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) {
                return@setCameraShutterKeyHandler true
            }
            val now = SystemClock.elapsedRealtime()
            if (lastTriggerMs >= 0L && now - lastTriggerMs < CameraHardwareShutterPolicy.MIN_TRIGGER_INTERVAL_MS) {
                return@setCameraShutterKeyHandler true
            }
            lastTriggerMs = now
            when {
                latestCountdown -> countdownRemaining = null
                latestStage == LiveEncoderStage.READY -> latestStart()
                latestStage == LiveEncoderStage.TRACKING -> latestStop()
            }
            true
        }
        onDispose { shutterHost?.setCameraShutterKeyHandler(null) }
    }

    BackHandler {
        if (savingSet || finalizingSet) return@BackHandler
        when {
            countdownRemaining != null -> countdownRemaining = null
            streamState.stage == LiveEncoderStage.TRACKING -> stopActiveSet()
            streamState.stage == LiveEncoderStage.SUMMARY -> controller.prepareNextSet()
            else -> onBack()
        }
    }

    fun persistAndPrepareNext(completed: LiveCompletedSetResult) {
        val analysis = completed.analysis ?: return
        if (savingSet) return
        savingSet = true
        saveErrorMessage = null
        scope.launch {
            val saved = runCatching {
                withContext(Dispatchers.IO) {
                    val tempVideo = completed.recordedVideoFile
                    val videoIndex = completed.recordedVideoIndex
                    val publishedUri = if (tempVideo != null && videoIndex != null && tempVideo.isFile && tempVideo.length() > 0L) {
                        val claimed = controller.consumeCompletedVideoFile() ?: tempVideo
                        val galleryUri = RecordedVideoPublisher.publish(context, claimed)
                        (galleryUri ?: Uri.fromFile(claimed)).toString()
                    } else {
                        null
                    }
                    val persistDraft = EncoderDraft(
                        sessionKey = UUID.randomUUID().toString(),
                        athleteId = initialDraft.athleteId,
                        testingSessionId = initialDraft.testingSessionId,
                        setup = activeSetup,
                        sessionPlateDiameterCm = currentPlateDiameterCm,
                        source = VideoSource.RECORDED,
                        videoUri = publishedUri,
                        timingDecision = analysis.timingDecision,
                        calibrationPointA = completed.calibration.pointA,
                        calibrationPointB = completed.calibration.pointB,
                        calibrationFrameIndex = completed.calibration.frameIndex,
                        calibration = completed.calibration,
                        automaticPlateCalibration = !completed.isFreePoint,
                        tracking = completed.tracking,
                    )
                    app.encoderRepository.save(
                        persistDraft,
                        analysis,
                        index = if (publishedUri != null) videoIndex else null,
                    )
                }
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.isSuccess
            savingSet = false
            if (saved) {
                savedBannerVisible = true
                controller.prepareNextSet()
            } else {
                saveErrorMessage = resources.getString(R.string.encoder_live_save_error)
            }
        }
    }

    fun openFullAnalysis(completed: LiveCompletedSetResult) {
        val analysis = completed.analysis ?: return
        val tempVideo = completed.recordedVideoFile
        val videoIndex = completed.recordedVideoIndex
        if (tempVideo != null && videoIndex != null && tempVideo.isFile && tempVideo.length() > 0L) {
            if (savingSet) return
            savingSet = true
            scope.launch {
                val publishedUri = runCatching {
                    withContext(Dispatchers.IO) {
                        val claimed = controller.consumeCompletedVideoFile() ?: tempVideo
                        RecordedVideoPublisher.publish(context, claimed) ?: Uri.fromFile(claimed)
                    }
                }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
                savingSet = false
                AppSession.attachLiveEncoderResult(
                    setup = activeSetup,
                    plateDiameterCm = currentPlateDiameterCm,
                    calibration = completed.calibration,
                    tracking = completed.tracking,
                    analysis = analysis,
                    videoUri = publishedUri,
                    videoIndex = if (publishedUri != null) videoIndex else null,
                )
                onOpenFullAnalysis()
            }
        } else {
            AppSession.attachLiveEncoderResult(
                setup = activeSetup,
                plateDiameterCm = currentPlateDiameterCm,
                calibration = completed.calibration,
                tracking = completed.tracking,
                analysis = analysis,
            )
            onOpenFullAnalysis()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("encoder-live-screen"),
    ) {
        val isLandscape = maxWidth > maxHeight
        if (!hasCameraPermission) {
            LiveCameraPermissionPrompt(
                onRequest = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                onBack = onBack,
            )
        } else {
            // Camera preview + coordinate-aligned plate/tracking canvas
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val viewportW = constraints.maxWidth.toDouble().coerceAtLeast(1.0)
                val viewportH = constraints.maxHeight.toDouble().coerceAtLeast(1.0)
                val mapper = remember(streamState.frameWidth, streamState.frameHeight, viewportW, viewportH) {
                    if (streamState.frameWidth > 0 && streamState.frameHeight > 0) {
                        VideoCoordinateMapper(
                            video = VideoPresentationGeometry(streamState.frameWidth, streamState.frameHeight),
                            viewport = ViewportSize(viewportW, viewportH),
                            scaleMode = VideoScaleMode.FIT,
                        )
                    } else null
                }

                surfaceRequest?.let { request ->
                    CameraXViewfinder(
                        surfaceRequest = request,
                        modifier = Modifier.fillMaxSize(),
                        implementationMode = ImplementationMode.EMBEDDED,
                        contentScale = ContentScale.Fit,
                    )
                }

                val liveFourPointEligible = streamState.calibrationMode == LiveCalibrationMode.PLATE &&
                    countdownRemaining == null &&
                    (streamState.stage == LiveEncoderStage.CALIBRATING ||
                        (streamState.stage == LiveEncoderStage.READY && streamState.plate?.isFreePoint != true))
                LaunchedEffect(liveFourPointEligible) {
                    if (!liveFourPointEligible && fourPointMode) {
                        fourPointMode = false
                        fourPoints = emptyList()
                        fourPointDegenerate = false
                    }
                }

                // 4-point rim tap overlay in CALIBRATING or READY (PLATE mode)
                if (mapper != null && liveFourPointEligible && fourPointMode) {
                    PlateFourPointOverlay(
                        mapper = mapper,
                        points = fourPoints,
                        enabled = true,
                        onTapPoint = { pt ->
                            val next = fourPoints + pt
                            if (next.size < 4) {
                                fourPoints = next
                                fourPointDegenerate = false
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            } else {
                                val ok = controller.applyManualPlateBoundaryPoints(next)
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
                }

                // Tap-to-calibrate (plate or free A-B + target), free target reposition in READY, or tap-to-relock when LOST
                if (mapper != null && countdownRemaining == null && !fourPointMode &&
                    (streamState.stage == LiveEncoderStage.CALIBRATING ||
                        streamState.stage == LiveEncoderStage.READY ||
                        (streamState.stage == LiveEncoderStage.TRACKING && streamState.trackingStatus == TrackingStatus.LOST))
                ) {
                    val latestMapper by rememberUpdatedState(mapper)
                    val latestStream by rememberUpdatedState(streamState)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(streamState.stage, streamState.trackingStatus, streamState.calibrationMode) {
                                detectTapGestures { offset ->
                                    val pt = latestMapper.viewToVideo(
                                        ImagePoint(offset.x.toDouble(), offset.y.toDouble()),
                                    ) ?: return@detectTapGestures
                                    when {
                                        latestStream.stage == LiveEncoderStage.CALIBRATING &&
                                            latestStream.calibrationMode == LiveCalibrationMode.FREE_POINT ->
                                            controller.markFreeCalibrationTap(pt)
                                        latestStream.stage == LiveEncoderStage.READY &&
                                            latestStream.plate?.isFreePoint == true ->
                                            controller.repositionFreeTarget(pt)
                                        latestStream.stage == LiveEncoderStage.TRACKING &&
                                            latestStream.plate?.isFreePoint == true ->
                                            controller.markFreeCalibrationTap(pt)
                                        else -> controller.requestTapCalibration(pt)
                                    }
                                }
                            },
                    )
                }

                // Live A-B calibration overlay in CALIBRATING stage (FREE_POINT mode)
                if (mapper != null &&
                    streamState.stage == LiveEncoderStage.CALIBRATING &&
                    streamState.calibrationMode == LiveCalibrationMode.FREE_POINT &&
                    countdownRemaining == null
                ) {
                    LiveFreeCalibrationOverlay(
                        mapper = mapper,
                        pointA = streamState.freePointA,
                        pointB = streamState.freePointB,
                        targetCenter = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                // Interactive plate calibration ellipse OR free-point reticle in READY stage
                if (mapper != null && streamState.stage == LiveEncoderStage.READY && streamState.plate != null && countdownRemaining == null && !fourPointMode) {
                    val plate = streamState.plate!!
                    if (plate.isFreePoint) {
                        LiveFreeCalibrationOverlay(
                            mapper = mapper,
                            pointA = plate.calibration.pointA,
                            pointB = plate.calibration.pointB,
                            targetCenter = plate.center,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        val proposal = remember(plate, streamState.frameWidth, streamState.frameHeight) {
                            PlateCalibrationProposal(
                                sessionKey = initialDraft.sessionKey,
                                videoUri = "",
                                generation = 0L,
                                frameIndex = 0,
                                ptsUs = 0L,
                                presentationWidth = streamState.frameWidth,
                                presentationHeight = streamState.frameHeight,
                                originalDetection = null,
                                center = plate.center,
                                diameterPx = plate.majorAxisPx,
                                angleRadians = plate.angleRadians,
                                provenance = null,
                                adjusted = !plate.isAutoDetected,
                                requiresAdjustment = false,
                                minorAxisPx = plate.minorAxisPx,
                            )
                        }
                        PlateCalibrationOverlay(
                            mapper = mapper,
                            proposal = proposal,
                            interactive = true,
                            onGeometryChanged = { newCenter, newDiameter ->
                                val ratio = (plate.minorAxisPx / plate.majorAxisPx.coerceAtLeast(1.0)).coerceIn(0.50, 1.0)
                                controller.updateManualPlateGeometry(
                                    center = newCenter,
                                    majorAxisPx = newDiameter,
                                    minorAxisPx = newDiameter * ratio,
                                )
                            },
                            onEllipseChanged = { newCenter, newMajor, newMinor ->
                                controller.updateManualPlateGeometry(
                                    center = newCenter,
                                    majorAxisPx = newMajor,
                                    minorAxisPx = newMinor,
                                )
                            },
                            onEllipseRotatedChanged = { newCenter, newMajor, newMinor, newAngle ->
                                controller.updateManualPlateGeometry(
                                    center = newCenter,
                                    majorAxisPx = newMajor,
                                    minorAxisPx = newMinor,
                                    angleRadians = newAngle,
                                )
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                // Live tracking ellipse & motion trail during TRACKING (isolated 60Hz Flow leaf)
                if (mapper != null && streamState.stage == LiveEncoderStage.TRACKING) {
                    LiveTrackingCanvasOverlayHost(
                        controller = controller,
                        mapper = mapper,
                        plate = streamState.plate,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // Top overlay bar
            val isFreeMode = streamState.calibrationMode == LiveCalibrationMode.FREE_POINT ||
                streamState.plate?.isFreePoint == true
            val referenceBadgeLabel = if (isFreeMode) {
                stringResource(
                    R.string.encoder_live_ref_badge,
                    MeasurementFormatting.format(
                        streamState.freeReferenceLengthCm,
                        MeasurementQuantity.SHORT_LENGTH_CM,
                        unitSystem,
                        locale,
                    ),
                )
            } else {
                stringResource(
                    R.string.encoder_live_plate_badge,
                    MeasurementFormatting.format(currentPlateDiameterCm, MeasurementQuantity.SHORT_LENGTH_CM, unitSystem, locale),
                )
            }
            LiveTopOverlayBar(
                exerciseTitle = stringResource(exercise.titleResource()),
                loadLabel = MeasurementFormatting.format(currentLoadKg, MeasurementQuantity.MASS_KG, unitSystem, locale),
                plateDiameterLabel = referenceBadgeLabel,
                fps = if (streamState.stage == LiveEncoderStage.TRACKING && streamState.observedFps >= 5.0) {
                    streamState.observedFps.roundToInt()
                } else {
                    streamState.targetFps
                },
                focusLocked = streamState.focusLocked,
                editable = streamState.stage != LiveEncoderStage.TRACKING && countdownRemaining == null,
                alertsActive = alertConfig.minVelocityMps != null || alertConfig.maxVelocityLossPercent != null,
                recordVideoEnabled = alertConfig.recordVideo,
                isRecordingVideo = streamState.isRecordingVideo,
                videoRecordingUnavailable = streamState.videoRecordingUnavailable,
                hasFlashUnit = streamState.hasFlashUnit && lensFacing == CameraSelector.LENS_FACING_BACK,
                torchEnabled = streamState.torchEnabled,
                onBack = {
                    if (savingSet || finalizingSet) return@LiveTopOverlayBar
                    if (streamState.stage == LiveEncoderStage.TRACKING) stopActiveSet() else onBack()
                },
                onEditLoad = { showLoadRuler = true },
                onEditPlate = {
                    if (isFreeMode) showFreeLengthDialog = true else showPlateRuler = true
                },
                onToggleRecordVideo = {
                    val next = alertConfig.copy(recordVideo = !alertConfig.recordVideo)
                    alertConfig = next
                    encoderSettings.liveAlertConfig = next
                    controller.setVideoRecordingEnabled(lifecycleOwner, next.recordVideo)
                },
                onToggleTorch = { controller.setTorchEnabled(!streamState.torchEnabled) },
                onFlipCamera = {
                    if (streamState.stage != LiveEncoderStage.TRACKING) {
                        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                            CameraSelector.LENS_FACING_FRONT
                        } else {
                            CameraSelector.LENS_FACING_BACK
                        }
                    }
                },
                onOpenAlerts = { showAlertsSheet = true },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .displayCutoutPadding()
                    .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
            )

            // Saved confirmation banner
            AnimatedVisibility(
                visible = savedBannerVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 60.dp),
            ) {
                Surface(
                    shape = ShapeTokens.full,
                    color = LiveGreen.copy(alpha = 0.92f),
                    contentColor = Color.Black,
                ) {
                    Text(
                        text = stringResource(R.string.encoder_live_saved_banner),
                        modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    )
                }
            }

            // No reps detected notice
            AnimatedVisibility(
                visible = noRepsNotice && streamState.stage == LiveEncoderStage.READY,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 60.dp),
            ) {
                Surface(
                    shape = ShapeTokens.full,
                    color = LiveChromeSurface,
                    border = BorderStroke(1.dp, LiveAmber),
                ) {
                    Text(
                        text = stringResource(R.string.encoder_live_no_reps_hint),
                        modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
                        color = LiveAmber,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            // Camera HAL 3-stream fallback notice when concurrent video capture isn't supported
            AnimatedVisibility(
                visible = streamState.videoRecordingUnavailable &&
                    alertConfig.recordVideo &&
                    streamState.stage != LiveEncoderStage.TRACKING &&
                    streamState.stage != LiveEncoderStage.SUMMARY &&
                    !noRepsNotice &&
                    !savedBannerVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 60.dp),
            ) {
                Surface(
                    shape = ShapeTokens.full,
                    color = LiveChromeSurface,
                    border = BorderStroke(1.dp, LiveAmber),
                ) {
                    Text(
                        text = stringResource(R.string.encoder_live_video_unavailable_hint),
                        modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
                        color = LiveAmber,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            // Giant gym-readable HUD while actively tracking:
            // Portrait -> TopCenter; Landscape -> Right side rail so the central barbell path stays unobstructed.
            if (streamState.stage == LiveEncoderStage.TRACKING) {
                if (!isLandscape) {
                    LiveTrackingTelemetryHud(
                        state = streamState,
                        alerts = alertConfig,
                        readiness = readinessEstimate,
                        stability = stabilityState,
                        livePower = liveHudPower,
                        liveRir = liveHudRir,
                        flashAlert = alertFlashActive,
                        compact = false,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(top = 62.dp, start = Spacing.md, end = Spacing.md),
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .displayCutoutPadding()
                            .padding(top = 50.dp, end = Spacing.sm, bottom = Spacing.xs)
                            .width(248.dp),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        LiveTrackingTelemetryHud(
                            state = streamState,
                            alerts = alertConfig,
                            readiness = readinessEstimate,
                            stability = stabilityState,
                            livePower = liveHudPower,
                            liveRir = liveHudRir,
                            flashAlert = alertFlashActive,
                            compact = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        LiveTrackingActionRow(
                            audioEnabled = alertConfig.voiceEnabled || alertConfig.beepsEnabled,
                            finalizing = finalizingSet,
                            onToggleAudio = {
                                val currentlyOn = alertConfig.voiceEnabled || alertConfig.beepsEnabled
                                val next = if (currentlyOn) {
                                    alertConfig.copy(voiceEnabled = false, beepsEnabled = false)
                                } else {
                                    alertConfig.copy(voiceEnabled = true, beepsEnabled = true)
                                }
                                alertConfig = next
                                encoderSettings.liveAlertConfig = next
                                controller.updateAlertConfig(next)
                            },
                            onStopSet = { stopActiveSet() },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            // Binding spinner / Error card
            when (streamState.stage) {
                LiveEncoderStage.BINDING -> {
                    CircularProgressIndicator(
                        color = LiveGreen,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                LiveEncoderStage.ERROR -> {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(Spacing.lg),
                        shape = ShapeTokens.large,
                        color = LiveChromeSurface,
                        border = BorderStroke(1.dp, LiveRed),
                    ) {
                        Column(
                            modifier = Modifier.padding(Spacing.lg),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(Spacing.md),
                        ) {
                            Text(
                                text = stringResource(R.string.encoder_live_camera_error),
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center,
                            )
                            Button(onClick = {
                                controller.configure(
                                    owner = lifecycleOwner,
                                    exercise = exercise,
                                    plateDiameterCm = currentPlateDiameterCm,
                                    alerts = latestAlerts,
                                    lensFacing = lensFacing,
                                )
                            }) {
                                Text(stringResource(R.string.common_retry))
                            }
                        }
                    }
                }

                else -> Unit
            }

            // Phase A: Tripod horizon leveling guide while framing in CALIBRATING.
            // Isolated in a leaf composable so sensor updates do not recompose the full camera HUD.
            val horizonActive = alertConfig.showHorizonLevel &&
                streamState.stage == LiveEncoderStage.CALIBRATING &&
                countdownRemaining == null
            LiveHorizonLevelHost(
                enabled = horizonActive,
                modifier = Modifier.align(Alignment.Center),
            )

            // Countdown overlay
            countdownRemaining?.let { sec ->
                CameraCountdownOverlay(
                    secondsRemaining = sec,
                    onCancel = { countdownRemaining = null },
                    modifier = Modifier.align(Alignment.Center),
                )
            }

            // Bottom docks per stage
            when (streamState.stage) {
                LiveEncoderStage.CALIBRATING -> {
                    LiveCalibratingDock(
                        calibrationMode = streamState.calibrationMode,
                        detecting = streamState.detectingPlate,
                        detectionMessage = streamState.detectionMessage,
                        freePointA = streamState.freePointA,
                        freePointB = streamState.freePointB,
                        freeReferenceLengthCm = streamState.freeReferenceLengthCm,
                        isLowLightScene = streamState.isLowLightScene,
                        hasFlashUnit = streamState.hasFlashUnit && lensFacing == CameraSelector.LENS_FACING_BACK,
                        torchEnabled = streamState.torchEnabled,
                        fourPointMode = fourPointMode,
                        fourPointCount = fourPoints.size,
                        fourPointDegenerate = fourPointDegenerate,
                        onToggleFourPointMode = {
                            fourPointMode = !fourPointMode
                            fourPoints = emptyList()
                            fourPointDegenerate = false
                        },
                        onSelectMode = { mode ->
                            fourPointMode = false
                            fourPoints = emptyList()
                            fourPointDegenerate = false
                            controller.setCalibrationMode(mode)
                        },
                        onAutoDetect = {
                            fourPointMode = false
                            fourPoints = emptyList()
                            fourPointDegenerate = false
                            controller.requestAutoCalibration()
                        },
                        onSelectFreeReferenceLength = controller::setFreeReferenceLengthCm,
                        onEditCustomFreeLength = { showFreeLengthDialog = true },
                        onResetFreePoints = controller::clearFreeCalibrationPoints,
                        onEnableTorch = { controller.setTorchEnabled(true) },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(Spacing.md),
                    )
                }

                LiveEncoderStage.READY -> {
                    if (countdownRemaining == null) {
                        LiveReadyDock(
                            plate = streamState.plate,
                            detectionMessage = streamState.detectionMessage,
                            alerts = alertConfig,
                            readiness = readinessEstimate,
                            todaySession = todaySessionSummary,
                            guided1RmStatus = guided1RmStatus,
                            currentLoadKg = currentLoadKg,
                            countdownOption = countdownOption,
                            fourPointMode = fourPointMode,
                            fourPointCount = fourPoints.size,
                            fourPointDegenerate = fourPointDegenerate,
                            onToggleFourPointMode = {
                                fourPointMode = !fourPointMode
                                fourPoints = emptyList()
                                fourPointDegenerate = false
                            },
                            onToggleGuided1Rm = { guided1RmMode = !guided1RmMode },
                            onApplySuggestedLoad = { suggestedKg -> currentLoadKg = suggestedKg },
                            onCycleCountdown = { countdownOption = countdownOption.next() },
                            onRecalibrate = {
                                fourPointMode = false
                                fourPoints = emptyList()
                                fourPointDegenerate = false
                                controller.clearCalibration()
                            },
                            onEditAlerts = { showAlertsSheet = true },
                            onStartSet = {
                                fourPointMode = false
                                fourPoints = emptyList()
                                fourPointDegenerate = false
                                startOrCountdown()
                            },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(Spacing.md),
                        )
                    }
                }

                LiveEncoderStage.TRACKING -> {
                    if (!isLandscape) {
                        LiveTrackingBottomDock(
                            reps = streamState.repetitions,
                            audioEnabled = alertConfig.voiceEnabled || alertConfig.beepsEnabled,
                            finalizing = finalizingSet,
                            onToggleAudio = {
                                val currentlyOn = alertConfig.voiceEnabled || alertConfig.beepsEnabled
                                val next = if (currentlyOn) {
                                    alertConfig.copy(voiceEnabled = false, beepsEnabled = false)
                                } else {
                                    alertConfig.copy(voiceEnabled = true, beepsEnabled = true)
                                }
                                alertConfig = next
                                encoderSettings.liveAlertConfig = next
                                controller.updateAlertConfig(next)
                            },
                            onStopSet = { stopActiveSet() },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(Spacing.md),
                        )
                    } else if (streamState.repetitions.isNotEmpty()) {
                        LiveRepPillsStrip(
                            reps = streamState.repetitions,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .navigationBarsPadding()
                                .displayCutoutPadding()
                                .padding(start = Spacing.sm, bottom = Spacing.sm, end = 264.dp),
                        )
                    }
                }

                LiveEncoderStage.SUMMARY -> {
                    val completed = remember(summaryVersion, streamState.stage) {
                        controller.currentCompletedSet()
                    }
                    if (completed != null) {
                        val summaryBestMcv = completed.analysis?.bestMcv
                            ?: completed.liveReps.maxOfOrNull { it.mcvMps }
                        val todayLive1Rm = remember(
                            exercise,
                            savedEncoderCandidates,
                            currentLoadKg,
                            summaryBestMcv,
                            athleteBodyWeightKg,
                        ) {
                            LiveLvpContext.evaluateTodayLive1Rm(
                                exercise = exercise,
                                savedRecords = savedEncoderCandidates,
                                pendingLoadKg = currentLoadKg,
                                pendingBestMcvMps = summaryBestMcv,
                                bodyWeightKg = athleteBodyWeightKg,
                            )
                        }
                        val zoneCue = remember(summaryBestMcv, alertConfig) {
                            LiveLvpContext.evaluateZoneCue(
                                bestMcvMps = summaryBestMcv,
                                minVelocityMps = alertConfig.minVelocityMps,
                                maxVelocityMps = alertConfig.targetMaxVelocityMps,
                            )
                        }
                        val summaryPower = remember(
                            alertConfig.advancedMetricsMode,
                            completed,
                            exercise,
                            currentLoadKg,
                            athleteBodyWeightKg,
                        ) {
                            if (alertConfig.advancedMetricsMode != LiveAdvancedMetricsMode.OFF) {
                                LiveVbtMetrics.estimateSetBestPower(
                                    analysis = completed.analysis,
                                    fallbackReps = completed.liveReps,
                                    exercise = exercise,
                                    loadKg = currentLoadKg,
                                    bodyWeightKg = athleteBodyWeightKg,
                                )
                            } else {
                                null
                            }
                        }
                        val summaryLastMcv = completed.analysis?.validRepetitions
                            ?.lastOrNull()
                            ?.metric(com.openjump.app.encoder.EncoderMetricKey.MCV)
                            ?.value
                            ?: completed.liveReps.lastOrNull()?.mcvMps
                        val summaryRir = remember(alertConfig.advancedMetricsMode, exercise, summaryLastMcv) {
                            if (alertConfig.advancedMetricsMode != LiveAdvancedMetricsMode.OFF) {
                                LiveVbtMetrics.estimateRir(exercise, summaryLastMcv)
                            } else {
                                null
                            }
                        }
                        LiveSetSummaryOverlay(
                            exerciseTitle = stringResource(exercise.titleResource()),
                            loadLabel = MeasurementFormatting.format(currentLoadKg, MeasurementQuantity.MASS_KG, unitSystem, locale),
                            completed = completed,
                            alerts = alertConfig,
                            todayLive1Rm = todayLive1Rm,
                            zoneCue = zoneCue,
                            summaryPower = summaryPower,
                            summaryRir = summaryRir,
                            cameraMovedDuringSet = stabilityState.disturbedDuringSet,
                            saving = savingSet,
                            saveError = saveErrorMessage,
                            onRemoveRepetition = { repIndex ->
                                controller.removeSummaryRepetition(repIndex)
                                summaryVersion += 1
                            },
                            onSaveAndNext = { persistAndPrepareNext(completed) },
                            onViewAnalysis = { openFullAnalysis(completed) },
                            onDiscard = {
                                saveErrorMessage = null
                                controller.prepareNextSet()
                            },
                            modifier = Modifier
                                .align(if (isLandscape) Alignment.Center else Alignment.BottomCenter)
                                .widthIn(max = 460.dp)
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(Spacing.md),
                        )
                    }
                }

                else -> Unit
            }
        }
    }

    if (showAlertsSheet) {
        LiveEncoderConfigSheet(
            initial = alertConfig,
            onTestAudio = { cfg -> audioFeedback.onTestAlert(cfg, latestUnitSystem) },
            onDismiss = { showAlertsSheet = false },
            onApply = { updated ->
                val videoChanged = updated.recordVideo != alertConfig.recordVideo
                alertConfig = updated
                encoderSettings.liveAlertConfig = updated
                if (videoChanged) {
                    controller.setVideoRecordingEnabled(lifecycleOwner, updated.recordVideo)
                } else {
                    controller.updateAlertConfig(updated)
                }
            },
        )
    }

    if (showLoadRuler) {
        val quickLoadDeltas = remember(unitSystem.mass) {
            when (unitSystem.mass) {
                MassUnit.KILOGRAM -> listOf(-5.0, -2.5, 2.5, 5.0, 10.0)
                MassUnit.POUND -> listOf(-10.0, -5.0, 5.0, 10.0, 25.0)
            }
        }
        WeightRulerSheet(
            title = stringResource(R.string.encoder_total_load),
            initialCanonicalKg = currentLoadKg,
            unitProfile = unitSystem,
            preset = WeightRulerPreset.BARBELL_LOAD,
            quickDeltaSteps = quickLoadDeltas,
            onDismiss = { showLoadRuler = false },
            onConfirmCanonicalKg = { newKg ->
                currentLoadKg = newKg
                showLoadRuler = false
            },
        )
    }

    if (showPlateRuler) {
        PlateDiameterRulerSheet(
            title = stringResource(R.string.selector_plate_diameter),
            initialCanonicalCm = currentPlateDiameterCm,
            unitProfile = unitSystem,
            onDismiss = { showPlateRuler = false },
            onConfirmCanonicalCm = { newCm ->
                currentPlateDiameterCm = newCm
                controller.updatePlateDiameterCm(newCm)
                showPlateRuler = false
            },
        )
    }

    if (showFreeLengthDialog) {
        LiveFreeReferenceLengthDialog(
            currentCm = streamState.freeReferenceLengthCm,
            onDismiss = { showFreeLengthDialog = false },
            onApplyCm = { cm ->
                controller.setFreeReferenceLengthCm(cm)
                showFreeLengthDialog = false
            },
        )
    }
}

@Composable
private fun LiveCameraPermissionPrompt(
    onRequest: () -> Unit,
    onBack: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(Spacing.xl),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = ShapeTokens.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier.padding(Spacing.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Text(
                    text = stringResource(R.string.camera_state_no_permission),
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.encoder_live_permission_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Button(onClick = onRequest, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.camera_retry_permission))
                }
                TextButton(onClick = onBack) {
                    Text(stringResource(R.string.common_back))
                }
            }
        }
    }
}

@Composable
private fun LiveTopOverlayBar(
    exerciseTitle: String,
    loadLabel: String,
    plateDiameterLabel: String,
    fps: Int,
    focusLocked: Boolean,
    editable: Boolean,
    alertsActive: Boolean,
    recordVideoEnabled: Boolean,
    isRecordingVideo: Boolean,
    videoRecordingUnavailable: Boolean,
    hasFlashUnit: Boolean,
    torchEnabled: Boolean,
    onBack: () -> Unit,
    onEditLoad: () -> Unit,
    onEditPlate: () -> Unit,
    onToggleRecordVideo: () -> Unit,
    onToggleTorch: () -> Unit,
    onFlipCamera: () -> Unit,
    onOpenAlerts: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Surface(
            shape = CircleShape,
            color = LiveChromeSurface,
            border = BorderStroke(1.dp, LiveChromeBorder),
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = stringResource(R.string.common_back),
                    tint = Color.White,
                )
            }
        }

        // Exercise + Load chip (tappable to change weight between sets!)
        Box(modifier = Modifier.weight(1f)) {
            Surface(
                shape = ShapeTokens.full,
                color = LiveChromeSurface,
                border = BorderStroke(1.dp, LiveChromeBorder),
                modifier = Modifier
                    .clip(ShapeTokens.full)
                    .clickable(enabled = editable, onClick = onEditLoad),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = Spacing.sm, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "$exerciseTitle · $loadLabel",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Plate diameter chip
        if (editable) {
            Surface(
                shape = ShapeTokens.full,
                color = LiveChromeSurface,
                border = BorderStroke(1.dp, LiveChromeBorder),
                modifier = Modifier
                    .clip(ShapeTokens.full)
                    .clickable(onClick = onEditPlate),
            ) {
                Text(
                    text = plateDiameterLabel,
                    modifier = Modifier.padding(horizontal = Spacing.sm, vertical = 8.dp),
                    color = Color.White.copy(alpha = 0.9f),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                )
            }
        } else {
            Surface(
                shape = ShapeTokens.full,
                color = LiveChromeSurface,
                border = BorderStroke(
                    1.dp,
                    when {
                        isRecordingVideo -> LiveRed.copy(alpha = 0.85f)
                        focusLocked -> LiveGreen.copy(alpha = 0.7f)
                        else -> LiveChromeBorder
                    },
                ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = Spacing.sm, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (isRecordingVideo) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(LiveRed),
                        )
                    }
                    Text(
                        text = if (focusLocked) {
                            "${stringResource(R.string.encoder_live_fps_badge, fps)} · AF"
                        } else {
                            stringResource(R.string.encoder_live_fps_badge, fps)
                        },
                        color = LiveGreen,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                        maxLines = 1,
                    )
                }
            }
        }

        if (editable) {
            Surface(
                shape = CircleShape,
                color = if (recordVideoEnabled) LiveRed.copy(alpha = 0.28f) else LiveChromeSurface,
                border = BorderStroke(
                    1.dp,
                    when {
                        videoRecordingUnavailable -> LiveAmber
                        recordVideoEnabled -> LiveRed
                        else -> LiveChromeBorder
                    },
                ),
            ) {
                IconButton(
                    onClick = onToggleRecordVideo,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("encoder-live-record-video-button"),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_videocam),
                        contentDescription = stringResource(R.string.encoder_live_record_video_toggle),
                        tint = when {
                            videoRecordingUnavailable -> LiveAmber
                            recordVideoEnabled -> LiveRed
                            else -> Color.White
                        },
                    )
                }
            }
        }

        if (hasFlashUnit) {
            Surface(
                shape = CircleShape,
                color = LiveChromeSurface,
                border = BorderStroke(1.dp, if (torchEnabled) LiveAmber else LiveChromeBorder),
            ) {
                IconButton(
                    onClick = onToggleTorch,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("encoder-live-torch-button"),
                ) {
                    Icon(
                        painter = painterResource(if (torchEnabled) R.drawable.ic_flash_on else R.drawable.ic_flash_off),
                        contentDescription = stringResource(R.string.encoder_live_torch_toggle),
                        tint = if (torchEnabled) LiveAmber else Color.White,
                    )
                }
            }
        }

        if (editable) {
            Surface(
                shape = CircleShape,
                color = LiveChromeSurface,
                border = BorderStroke(1.dp, LiveChromeBorder),
            ) {
                IconButton(onClick = onFlipCamera, modifier = Modifier.size(40.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_cameraswitch),
                        contentDescription = stringResource(R.string.encoder_live_flip_camera),
                        tint = Color.White,
                    )
                }
            }
        }

        Surface(
            shape = CircleShape,
            color = LiveChromeSurface,
            border = BorderStroke(1.dp, if (alertsActive) LiveGreen else LiveChromeBorder),
        ) {
            IconButton(
                onClick = onOpenAlerts,
                modifier = Modifier
                    .size(40.dp)
                    .testTag("encoder-live-alerts-button"),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_volume_up),
                    contentDescription = stringResource(R.string.encoder_live_alerts_action),
                    tint = if (alertsActive) LiveGreen else Color.White,
                )
            }
        }
    }
}

@Composable
private fun LiveFreeCalibrationOverlay(
    mapper: VideoCoordinateMapper,
    pointA: ImagePoint?,
    pointB: ImagePoint?,
    targetCenter: ImagePoint?,
    modifier: Modifier = Modifier,
) {
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f) }
    Canvas(modifier = modifier) {
        val viewA = pointA?.let(mapper::videoToView)?.let { Offset(it.x.toFloat(), it.y.toFloat()) }
        val viewB = pointB?.let(mapper::videoToView)?.let { Offset(it.x.toFloat(), it.y.toFloat()) }
        val lineAlpha = if (targetCenter != null) 0.55f else 0.92f
        if (viewA != null && viewB != null) {
            drawLine(
                color = Color.Black.copy(alpha = 0.65f * lineAlpha),
                start = viewA,
                end = viewB,
                strokeWidth = 5.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = LiveAmber.copy(alpha = lineAlpha),
                start = viewA,
                end = viewB,
                strokeWidth = 2.4.dp.toPx(),
                cap = StrokeCap.Round,
                pathEffect = if (targetCenter != null) dashEffect else null,
            )
        }
        val markerR = 7.dp.toPx()
        viewA?.let { a ->
            drawCircle(Color.Black.copy(alpha = 0.8f * lineAlpha), markerR + 2.dp.toPx(), a)
            drawCircle(LiveAmber.copy(alpha = lineAlpha), markerR, a, style = Stroke(2.4.dp.toPx()))
        }
        viewB?.let { b ->
            drawCircle(Color.Black.copy(alpha = 0.8f * lineAlpha), markerR + 2.dp.toPx(), b)
            drawCircle(LiveAmber.copy(alpha = lineAlpha), markerR, b, style = Stroke(2.4.dp.toPx()))
        }
        targetCenter?.let { target ->
            val mapped = mapper.videoToView(target)
            val c = Offset(mapped.x.toFloat(), mapped.y.toFloat())
            val boxHalf = 18.dp.toPx()
            val topLeft = Offset(c.x - boxHalf, c.y - boxHalf)
            val boxSize = Size(boxHalf * 2f, boxHalf * 2f)
            val corner = CornerRadius(8.dp.toPx(), 8.dp.toPx())
            drawRoundRect(Color.Black.copy(alpha = 0.72f), topLeft, boxSize, corner, style = Stroke(4.5.dp.toPx()))
            drawRoundRect(LiveGreen, topLeft, boxSize, corner, style = Stroke(2.2.dp.toPx()))
            val ringR = 5.dp.toPx()
            drawCircle(Color.Black.copy(alpha = 0.8f), ringR, c, style = Stroke(3.dp.toPx()))
            drawCircle(LiveGreen, ringR, c, style = Stroke(1.6.dp.toPx()))
        }
    }
}

@Composable
private fun LiveTrackingCanvasOverlayHost(
    controller: LiveEncoderCameraController,
    mapper: VideoCoordinateMapper,
    plate: LivePlateCalibrationState?,
    modifier: Modifier = Modifier,
) {
    val overlayState by controller.trackingOverlayState.collectAsStateWithLifecycle()
    LiveTrackingCanvasOverlay(
        mapper = mapper,
        overlayState = overlayState,
        plate = plate,
        modifier = modifier,
    )
}

@Composable
private fun LiveTrackingCanvasOverlay(
    mapper: VideoCoordinateMapper,
    overlayState: LiveTrackingOverlayState,
    plate: LivePlateCalibrationState?,
    modifier: Modifier = Modifier,
) {
    val color = when (overlayState.trackingStatus) {
        TrackingStatus.LOST -> LiveRed
        TrackingStatus.UNCERTAIN -> LiveAmber
        else -> LiveGreen
    }
    val isFreePoint = plate?.isFreePoint == true
    val perspective = if (isFreePoint) null else plate?.perspective
    val density = LocalDensity.current
    val trailPath = remember { Path() }
    val trailOutlineStroke = remember { Stroke(width = 6f, cap = StrokeCap.Round) }
    val trailFillStroke = remember { Stroke(width = 3.5f, cap = StrokeCap.Round) }
    val targetHaloStroke = remember(density) { Stroke(width = with(density) { 4.5.dp.toPx() }) }
    val targetMainStroke = remember(density) { Stroke(width = with(density) { 2.2.dp.toPx() }) }
    val reticleHaloStroke = remember(density) { Stroke(width = with(density) { 3.dp.toPx() }) }
    val reticleMainStroke = remember(density) { Stroke(width = with(density) { 1.6.dp.toPx() }) }
    Canvas(modifier = modifier) {
        // Motion trail
        val trail = overlayState.recentTrail
        if (trail.size >= 2) {
            trailPath.rewind()
            for (i in trail.indices) {
                val v = mapper.videoToView(trail[i])
                if (i == 0) trailPath.moveTo(v.x.toFloat(), v.y.toFloat())
                else trailPath.lineTo(v.x.toFloat(), v.y.toFloat())
            }
            drawPath(trailPath, Color.Black.copy(alpha = 0.45f), style = trailOutlineStroke)
            drawPath(trailPath, color.copy(alpha = 0.85f), style = trailFillStroke)
        }

        val centerPt = overlayState.currentCenter ?: return@Canvas
        val mappedCenter = mapper.videoToView(centerPt)
        val c = Offset(mappedCenter.x.toFloat(), mappedCenter.y.toFloat())

        if (isFreePoint) {
            val boxHalf = 18.dp.toPx()
            val topLeft = Offset(c.x - boxHalf, c.y - boxHalf)
            val boxSize = Size(boxHalf * 2f, boxHalf * 2f)
            val corner = CornerRadius(8.dp.toPx(), 8.dp.toPx())
            drawRoundRect(Color.Black.copy(alpha = 0.7f), topLeft, boxSize, corner, style = targetHaloStroke)
            drawRoundRect(color, topLeft, boxSize, corner, style = targetMainStroke)
        } else if (perspective != null) {
            val cosPhi = cos(perspective.angleRadians)
            val sinPhi = sin(perspective.angleRadians)
            val majPt = mapper.videoToView(
                ImagePoint(
                    centerPt.x + cosPhi * perspective.semiMajorPx,
                    centerPt.y + sinPhi * perspective.semiMajorPx,
                ),
            )
            val minPt = mapper.videoToView(
                ImagePoint(
                    centerPt.x - sinPhi * perspective.semiMinorPx,
                    centerPt.y + cosPhi * perspective.semiMinorPx,
                ),
            )
            val majR = (Offset(majPt.x.toFloat(), majPt.y.toFloat()) - c).getDistance()
            val minR = (Offset(minPt.x.toFloat(), minPt.y.toFloat()) - c).getDistance()
            val angleDeg = (atan2(majPt.y - mappedCenter.y, majPt.x - mappedCenter.x) * 180.0 / PI).toFloat()
            rotate(angleDeg, c) {
                val topLeft = Offset(c.x - majR, c.y - minR)
                val ovalSize = Size(majR * 2f, minR * 2f)
                drawOval(Color.Black.copy(alpha = 0.7f), topLeft, ovalSize, style = targetHaloStroke)
                drawOval(color, topLeft, ovalSize, style = targetMainStroke)
            }
        }

        // Precision hollow center reticle
        val ringR = 5.dp.toPx()
        drawCircle(Color.Black.copy(alpha = 0.8f), ringR, c, style = reticleHaloStroke)
        drawCircle(color, ringR, c, style = reticleMainStroke)
    }
}

@Composable
private fun LiveTrackingTelemetryHud(
    state: LiveEncoderStreamState,
    alerts: LiveEncoderAlertConfig,
    readiness: LiveReadinessEstimate?,
    stability: CameraStabilitySnapshot,
    livePower: LiveRepPowerEstimate?,
    liveRir: LiveRirEstimate?,
    flashAlert: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val lastRep = state.repetitions.lastOrNull()
    val isLost = state.trackingStatus == TrackingStatus.LOST

    val accentColor by animateColorAsState(
        targetValue = when {
            isLost -> LiveRed
            flashAlert || lastRep?.alertKind?.isTriggered == true -> LiveRed
            lastRep != null && alerts.maxVelocityLossPercent != null &&
                lastRep.velocityLossPercent >= alerts.maxVelocityLossPercent * 0.75 -> LiveAmber
            else -> LiveGreen
        },
        label = "live-hud-accent",
    )

    val phaseText = when (state.phase) {
        LiveMovementPhase.IDLE -> stringResource(R.string.encoder_live_status_ready)
        LiveMovementPhase.ECCENTRIC -> stringResource(R.string.encoder_live_status_lowering)
        LiveMovementPhase.CONCENTRIC -> stringResource(R.string.encoder_live_status_lifting)
    }

    val mcvDisplay = lastRep?.let {
        MeasurementFormatting.formatValue(it.mcvMps, MeasurementQuantity.SPEED_MPS, unitSystem, locale)
    } ?: "—"
    val velocityUnit = MeasurementFormatting.unit(MeasurementQuantity.SPEED_MPS, unitSystem).symbol

    Surface(
        modifier = modifier
            .widthIn(max = 360.dp)
            .fillMaxWidth()
            .testTag("encoder-live-hud"),
        shape = ShapeTokens.large,
        color = Color.Black.copy(alpha = if (flashAlert) 0.88f else 0.76f),
        border = BorderStroke(if (flashAlert || isLost) 2.5.dp else 1.2.dp, accentColor),
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = if (compact) Spacing.sm else Spacing.md,
                vertical = Spacing.sm,
            ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else Spacing.xs),
        ) {
            // Top telemetry row: Rep count + Phase pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (lastRep != null) {
                        stringResource(R.string.encoder_live_rep_short, lastRep.repNumber)
                    } else {
                        stringResource(R.string.encoder_live_title)
                    },
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                )
                Surface(
                    shape = ShapeTokens.full,
                    color = accentColor.copy(alpha = 0.2f),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.7f)),
                ) {
                    Text(
                        text = phaseText,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        color = accentColor,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    )
                }
            }

            // Giant gym-readable MCV readout
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = mcvDisplay,
                    color = accentColor,
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = if (compact) 48.sp else 62.sp,
                        lineHeight = if (compact) 50.sp else 64.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFeatureSettings = "tnum",
                    ),
                    maxLines = 1,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = velocityUnit,
                    modifier = Modifier.padding(bottom = if (compact) 6.dp else 10.dp),
                    color = Color.White.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                )
            }

            // Secondary row: Best MCV + ROM + Velocity Loss %
            if (state.bestMcvMps != null) {
                val bestFormatted = MeasurementFormatting.format(
                    state.bestMcvMps,
                    MeasurementQuantity.SPEED_MPS,
                    unitSystem,
                    locale,
                )
                val lossInt = (state.latestVelocityLossPercent ?: 0.0).roundToInt()
                val romFormatted = lastRep?.let {
                    "${stringResource(R.string.encoder_metric_rom_short)} ${
                        MeasurementFormatting.format(
                            it.romMeters * 100.0,
                            MeasurementQuantity.SHORT_LENGTH_CM,
                            unitSystem,
                            locale,
                        )
                    }"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.encoder_live_best_short, bestFormatted),
                        color = Color.White.copy(alpha = 0.82f),
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                    )
                    if (romFormatted != null && !compact) {
                        Text(
                            text = romFormatted,
                            color = Color.White.copy(alpha = 0.75f),
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = stringResource(R.string.encoder_live_loss_short, lossInt),
                        color = if (lastRep?.alertKind == LiveRepAlertKind.VELOCITY_LOSS_EXCEEDED ||
                            lastRep?.alertKind == LiveRepAlertKind.BOTH
                        ) LiveRed else Color.White.copy(alpha = 0.88f),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                        maxLines = 1,
                    )
                }

                // Phase C: Optional unobtrusive secondary readout for Power (W) & estimated RIR in HUD
                if (livePower != null || liveRir != null) {
                    val parts = buildList {
                        livePower?.let { p ->
                            add(stringResource(R.string.encoder_live_power_watts, p.meanPowerWatts.roundToInt()))
                        }
                        liveRir?.let { r ->
                            add(
                                if (r.cappedPlus) {
                                    stringResource(R.string.encoder_live_rir_plus)
                                } else {
                                    stringResource(R.string.encoder_live_rir_value, r.rirCount)
                                },
                            )
                        }
                    }.joinToString(" · ")
                    Text(
                        text = parts,
                        modifier = Modifier.fillMaxWidth(),
                        color = Color.White.copy(alpha = 0.78f),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "tnum",
                        ),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }

                // Velocity loss visual progress bar toward threshold
                val lossCeiling = alerts.maxVelocityLossPercent ?: 40.0
                val progress = ((state.latestVelocityLossPercent ?: 0.0) / lossCeiling).toFloat().coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(ShapeTokens.full),
                    color = accentColor,
                    trackColor = Color.White.copy(alpha = 0.18f),
                )

                // Feature #3: Gym-distance readable vertical velocity bar chart per rep
                if (state.repetitions.isNotEmpty()) {
                    LiveVelocityBarChart(
                        reps = state.repetitions,
                        bestMcvMps = state.bestMcvMps,
                        alerts = alerts,
                        height = if (compact) 38.dp else 52.dp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }

            // Phase B: Live barbell X–Y trajectory when user opted into LIVE_AND_SUMMARY
            if (alerts.barPathMode == LiveBarPathMode.LIVE_AND_SUMMARY && state.liveBarPath != null) {
                LiveBarPathCard(
                    snapshot = state.liveBarPath,
                    minVelocityCutoffMps = alerts.minVelocityMps,
                    darkHudStyle = true,
                    height = if (compact) 54.dp else 72.dp,
                )
            }

            // Phase B: Assisted eccentric pause timer & GO badge
            val pauseTargetSec = alerts.eccentricPauseCueSeconds
            val pauseElapsed = state.bottomPauseElapsedSec
            if (pauseTargetSec != null && pauseElapsed != null) {
                val reached = pauseElapsed >= pauseTargetSec.toDouble()
                val pauseText = if (reached) {
                    stringResource(R.string.encoder_live_pause_go)
                } else {
                    stringResource(
                        R.string.encoder_live_pause_holding,
                        String.format(locale, "%.1f", pauseElapsed),
                        pauseTargetSec,
                    )
                }
                Text(
                    text = pauseText,
                    modifier = Modifier.fillMaxWidth(),
                    color = if (reached) LiveGreen else LiveAmber,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    textAlign = TextAlign.Center,
                )
            }

            // Phase B: Short ROM / depth consistency warning banner
            if (lastRep?.shortRomAlert == true && lastRep.romDropPercent != null) {
                Text(
                    text = stringResource(
                        R.string.encoder_live_short_rom_banner,
                        lastRep.romDropPercent.roundToInt(),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    color = LiveAmber,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Center,
                )
            }

            // Feature #1: Readiness delta pill once Rep 1 completes
            if (readiness?.status != null && readiness.deltaMps != null) {
                val deltaAbsFormatted = MeasurementFormatting.format(
                    kotlin.math.abs(readiness.deltaMps),
                    MeasurementQuantity.SPEED_MPS,
                    unitSystem,
                    locale,
                )
                val (readinessText, readinessColor) = when (readiness.status) {
                    LiveReadinessStatus.FAST ->
                        stringResource(R.string.encoder_live_readiness_fast, deltaAbsFormatted) to LiveGreen
                    LiveReadinessStatus.NORMAL ->
                        stringResource(R.string.encoder_live_readiness_normal) to Color.White.copy(alpha = 0.8f)
                    LiveReadinessStatus.FATIGUED ->
                        stringResource(R.string.encoder_live_readiness_fatigued, deltaAbsFormatted) to LiveAmber
                }
                Text(
                    text = readinessText,
                    modifier = Modifier.fillMaxWidth(),
                    color = readinessColor,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }

            // Feature #2: Hands-free auto-stop countdown banner
            state.autoStopCountdownSec?.let { secs ->
                Text(
                    text = stringResource(R.string.encoder_live_auto_stop_closing, secs),
                    modifier = Modifier.fillMaxWidth(),
                    color = LiveAmber,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    textAlign = TextAlign.Center,
                )
            }

            // Feature #5: Tripod / camera shake warning banner
            if (stability.currentlyDisturbed) {
                Text(
                    text = stringResource(R.string.encoder_live_camera_moved_warning),
                    modifier = Modifier.fillMaxWidth(),
                    color = LiveAmber,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Center,
                )
            }

            // Cutoff alert or Tracking Lost banner
            if (isLost) {
                Text(
                    text = stringResource(
                        if (state.plate?.isFreePoint == true) {
                            R.string.encoder_live_tracking_lost_free
                        } else {
                            R.string.encoder_live_tracking_lost
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    color = LiveRed,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Center,
                )
            } else if (lastRep != null && lastRep.alertKind.isTriggered) {
                val belowMinText = alerts.minVelocityMps?.let {
                    stringResource(
                        R.string.encoder_live_alert_below_min,
                        MeasurementFormatting.format(it, MeasurementQuantity.SPEED_MPS, unitSystem, locale),
                    )
                }
                val lossText = alerts.maxVelocityLossPercent?.let {
                    stringResource(R.string.encoder_live_alert_loss_reached, it.roundToInt())
                }
                val detail = when (lastRep.alertKind) {
                    LiveRepAlertKind.VELOCITY_BELOW_MIN -> belowMinText.orEmpty()
                    LiveRepAlertKind.VELOCITY_LOSS_EXCEEDED -> lossText.orEmpty()
                    LiveRepAlertKind.BOTH -> listOfNotNull(belowMinText, lossText).joinToString(" · ")
                    LiveRepAlertKind.NONE -> ""
                }
                val bannerText = if (detail.isNotBlank()) {
                    "${stringResource(R.string.encoder_live_alert_limit_reached)} · $detail"
                } else {
                    stringResource(R.string.encoder_live_alert_limit_reached)
                }
                Text(
                    text = bannerText,
                    modifier = Modifier.fillMaxWidth(),
                    color = LiveRed,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun LiveCalibratingDock(
    calibrationMode: LiveCalibrationMode,
    detecting: Boolean,
    detectionMessage: String?,
    freePointA: ImagePoint?,
    freePointB: ImagePoint?,
    freeReferenceLengthCm: Double,
    isLowLightScene: Boolean,
    hasFlashUnit: Boolean,
    torchEnabled: Boolean,
    fourPointMode: Boolean,
    fourPointCount: Int,
    fourPointDegenerate: Boolean,
    onToggleFourPointMode: () -> Unit,
    onSelectMode: (LiveCalibrationMode) -> Unit,
    onAutoDetect: () -> Unit,
    onSelectFreeReferenceLength: (Double) -> Unit,
    onEditCustomFreeLength: () -> Unit,
    onResetFreePoints: () -> Unit,
    onEnableTorch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        // Compact 2-mode pill selector: Plate vs Free point (works for empty bar, pull-ups, dumbbells, cables)
        Surface(
            shape = ShapeTokens.full,
            color = LiveChromeSurface,
            border = BorderStroke(1.dp, LiveChromeBorder),
        ) {
            Row(
                modifier = Modifier.padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val isPlate = calibrationMode == LiveCalibrationMode.PLATE
                Surface(
                    shape = ShapeTokens.full,
                    color = if (isPlate) LiveGreen else Color.Transparent,
                    modifier = Modifier
                        .clip(ShapeTokens.full)
                        .clickable(enabled = !detecting) { onSelectMode(LiveCalibrationMode.PLATE) }
                        .testTag("encoder-live-mode-plate"),
                ) {
                    Text(
                        text = stringResource(R.string.encoder_live_mode_plate),
                        modifier = Modifier.padding(horizontal = Spacing.md, vertical = 7.dp),
                        color = if (isPlate) Color.Black else Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (isPlate) FontWeight.Bold else FontWeight.Medium,
                        ),
                    )
                }
                Surface(
                    shape = ShapeTokens.full,
                    color = if (!isPlate) LiveGreen else Color.Transparent,
                    modifier = Modifier
                        .clip(ShapeTokens.full)
                        .clickable(enabled = !detecting) { onSelectMode(LiveCalibrationMode.FREE_POINT) }
                        .testTag("encoder-live-mode-free"),
                ) {
                    Text(
                        text = stringResource(R.string.encoder_live_mode_free_point),
                        modifier = Modifier.padding(horizontal = Spacing.md, vertical = 7.dp),
                        color = if (!isPlate) Color.Black else Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (!isPlate) FontWeight.Bold else FontWeight.Medium,
                        ),
                    )
                }
            }
        }

        if (isLowLightScene) {
            Surface(
                shape = ShapeTokens.full,
                color = LiveChromeSurface,
                border = BorderStroke(1.dp, LiveAmber.copy(alpha = 0.85f)),
                modifier = if (hasFlashUnit && !torchEnabled) {
                    Modifier
                        .clip(ShapeTokens.full)
                        .clickable(onClick = onEnableTorch)
                } else {
                    Modifier
                },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = Spacing.md, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (hasFlashUnit) {
                        Icon(
                            painter = painterResource(if (torchEnabled) R.drawable.ic_flash_on else R.drawable.ic_flash_off),
                            contentDescription = null,
                            tint = LiveAmber,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = stringResource(R.string.encoder_live_low_light_hint),
                        color = LiveAmber,
                        style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        if (calibrationMode == LiveCalibrationMode.PLATE) {
            if (fourPointMode) {
                Surface(
                    shape = ShapeTokens.large,
                    color = LiveChromeSurface,
                    border = BorderStroke(1.dp, if (fourPointDegenerate) LiveAmber else LiveAmber.copy(alpha = 0.75f)),
                ) {
                    Text(
                        text = if (fourPointDegenerate) {
                            stringResource(R.string.encoder_reference_four_points_retry)
                        } else {
                            stringResource(R.string.encoder_reference_four_points_hint, fourPointCount)
                        },
                        modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                        color = if (fourPointDegenerate) LiveAmber else Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                }
                OutlinedButton(
                    onClick = onToggleFourPointMode,
                    shape = ShapeTokens.full,
                    border = BorderStroke(1.dp, LiveChromeBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = LiveChromeSurface,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("encoder-live-four-points-cancel"),
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
            } else {
                Surface(
                    shape = ShapeTokens.large,
                    color = LiveChromeSurface,
                    border = BorderStroke(1.dp, LiveChromeBorder),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        if (detecting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = LiveGreen,
                            )
                            Text(
                                text = stringResource(R.string.encoder_live_detecting),
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        } else {
                            Text(
                                text = if (detectionMessage == "auto_not_found") {
                                    stringResource(R.string.encoder_live_auto_not_found)
                                } else {
                                    stringResource(R.string.encoder_live_tap_plate_hint)
                                },
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = onAutoDetect,
                        enabled = !detecting,
                        shape = ShapeTokens.full,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LiveGreen,
                            contentColor = Color.Black,
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("encoder-live-auto-button"),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_live_sensors),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(Spacing.xs))
                        Text(
                            text = stringResource(R.string.encoder_live_auto_detect),
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    OutlinedButton(
                        onClick = onToggleFourPointMode,
                        enabled = !detecting,
                        shape = ShapeTokens.full,
                        border = BorderStroke(1.dp, LiveAmber.copy(alpha = 0.8f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = LiveChromeSurface,
                            contentColor = Color.White,
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("encoder-live-four-points"),
                    ) {
                        Text(stringResource(R.string.encoder_reference_four_points))
                    }
                }
            }
        } else {
            val stepText = when {
                detectionMessage == "free_points_too_close" ->
                    stringResource(R.string.encoder_live_free_points_too_close)
                freePointA == null ->
                    stringResource(R.string.encoder_live_free_step_a)
                freePointB == null ->
                    stringResource(R.string.encoder_live_free_step_b)
                else ->
                    stringResource(R.string.encoder_live_free_step_target)
            }
            val isWarning = detectionMessage == "free_points_too_close"
            Surface(
                shape = ShapeTokens.large,
                color = LiveChromeSurface,
                border = BorderStroke(1.dp, if (isWarning) LiveAmber else LiveChromeBorder),
            ) {
                Text(
                    text = stepText,
                    modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                    color = if (isWarning) LiveAmber else Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val presets = listOf(45.0, 50.0, 100.0)
                presets.forEach { presetCm ->
                    val selected = kotlin.math.abs(freeReferenceLengthCm - presetCm) < 0.5
                    Surface(
                        shape = ShapeTokens.full,
                        color = if (selected) LiveAmber.copy(alpha = 0.25f) else LiveChromeSurface,
                        border = BorderStroke(1.dp, if (selected) LiveAmber else LiveChromeBorder),
                        modifier = Modifier
                            .clip(ShapeTokens.full)
                            .clickable { onSelectFreeReferenceLength(presetCm) },
                    ) {
                        Text(
                            text = MeasurementFormatting.format(
                                presetCm,
                                MeasurementQuantity.SHORT_LENGTH_CM,
                                unitSystem,
                                locale,
                            ),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            color = if (selected) LiveAmber else Color.White.copy(alpha = 0.9f),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontFeatureSettings = "tnum",
                            ),
                        )
                    }
                }
                val isCustom = presets.none { kotlin.math.abs(freeReferenceLengthCm - it) < 0.5 }
                Surface(
                    shape = ShapeTokens.full,
                    color = if (isCustom) LiveAmber.copy(alpha = 0.25f) else LiveChromeSurface,
                    border = BorderStroke(1.dp, if (isCustom) LiveAmber else LiveChromeBorder),
                    modifier = Modifier
                        .clip(ShapeTokens.full)
                        .clickable(onClick = onEditCustomFreeLength),
                ) {
                    Text(
                        text = if (isCustom) {
                            MeasurementFormatting.format(
                                freeReferenceLengthCm,
                                MeasurementQuantity.SHORT_LENGTH_CM,
                                unitSystem,
                                locale,
                            )
                        } else {
                            "…"
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        color = if (isCustom) LiveAmber else Color.White.copy(alpha = 0.9f),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    )
                }
                if (freePointA != null) {
                    Surface(
                        shape = ShapeTokens.full,
                        color = LiveChromeSurface,
                        border = BorderStroke(1.dp, LiveChromeBorder),
                        modifier = Modifier
                            .clip(ShapeTokens.full)
                            .clickable(onClick = onResetFreePoints),
                    ) {
                        Text(
                            text = stringResource(R.string.encoder_live_free_reset_ab),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            color = Color.White.copy(alpha = 0.9f),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveFreeReferenceLengthDialog(
    currentCm: Double,
    onDismiss: () -> Unit,
    onApplyCm: (Double) -> Unit,
) {
    var text by remember(currentCm) { mutableStateOf(currentCm.roundToInt().toString()) }
    val parsed = text.replace(',', '.').toDoubleOrNull()
    val valid = parsed != null && parsed in 10.0..300.0
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.encoder_live_ref_length_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(
                    text = stringResource(R.string.encoder_live_ref_length_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { next ->
                        if (next.length <= 6) text = next
                    },
                    singleLine = true,
                    suffix = { Text("cm") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = text.isNotBlank() && !valid,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { parsed?.let(onApplyCm) },
                enabled = valid,
            ) {
                Text(stringResource(R.string.common_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}

@Composable
private fun LiveReadyDock(
    plate: com.openjump.app.camera.LivePlateCalibrationState?,
    detectionMessage: String?,
    alerts: LiveEncoderAlertConfig,
    readiness: LiveReadinessEstimate?,
    todaySession: LiveTodaySessionSummary,
    guided1RmStatus: LiveGuided1RmStatus?,
    currentLoadKg: Double,
    countdownOption: CameraCountdownOption,
    fourPointMode: Boolean,
    fourPointCount: Int,
    fourPointDegenerate: Boolean,
    onToggleFourPointMode: () -> Unit,
    onToggleGuided1Rm: () -> Unit,
    onApplySuggestedLoad: (Double) -> Unit,
    onCycleCountdown: () -> Unit,
    onRecalibrate: () -> Unit,
    onEditAlerts: () -> Unit,
    onStartSet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        // Phase C: Guided progressive 1RM ramp coach card when active
        if (guided1RmStatus != null) {
            LiveGuided1RmCard(
                status = guided1RmStatus,
                currentLoadKg = currentLoadKg,
                onApplySuggestedLoad = onApplySuggestedLoad,
                onClose = onToggleGuided1Rm,
            )
        }
        // Phase A: Compact today's sets strip & inter-set fatigue (no rest timer)
        if (alerts.showTodaySessionStrip && todaySession.sets.isNotEmpty()) {
            val todayPrefix = stringResource(R.string.encoder_live_today_strip_prefix)
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                items(todaySession.sets, key = { it.setNumber }) { entry ->
                    val loadFmt = MeasurementFormatting.format(
                        entry.loadKg,
                        MeasurementQuantity.MASS_KG,
                        unitSystem,
                        locale,
                    )
                    val velFmt = MeasurementFormatting.formatValue(
                        entry.bestMcvMps,
                        MeasurementQuantity.SPEED_MPS,
                        unitSystem,
                        locale,
                    )
                    val deltaStr = entry.deltaVsFirstSameLoadPercent?.let { d ->
                        val rounded = d.roundToInt()
                        val sign = if (rounded > 0) "+" else ""
                        " ($sign$rounded%)"
                    }.orEmpty()
                    val deltaTint = when {
                        entry.deltaVsFirstSameLoadPercent == null -> Color.White.copy(alpha = 0.88f)
                        entry.deltaVsFirstSameLoadPercent <= -8.0 -> LiveAmber
                        entry.deltaVsFirstSameLoadPercent >= 3.0 -> LiveGreen
                        else -> Color.White.copy(alpha = 0.88f)
                    }
                    Surface(
                        shape = ShapeTokens.full,
                        color = LiveChromeSurface,
                        border = BorderStroke(1.dp, LiveChromeBorder),
                    ) {
                        Text(
                            text = if (entry.setNumber == 1) {
                                "$todayPrefix · S1 · $loadFmt · $velFmt"
                            } else {
                                "S${entry.setNumber} · $loadFmt · $velFmt$deltaStr"
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            color = deltaTint,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum",
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        // Feature #1: Pre-set expected velocity & ~%1RM from athlete's saved LVP profile
        if (readiness != null) {
            Surface(
                shape = ShapeTokens.full,
                color = LiveChromeSurface,
                border = BorderStroke(1.dp, LiveGreen.copy(alpha = 0.65f)),
            ) {
                Text(
                    text = stringResource(
                        R.string.encoder_live_expected_speed,
                        MeasurementFormatting.format(
                            readiness.expectedVelocityMps,
                            MeasurementQuantity.SPEED_MPS,
                            unitSystem,
                            locale,
                        ),
                        readiness.estimatedPercent1Rm,
                    ),
                    modifier = Modifier.padding(horizontal = Spacing.md, vertical = 6.dp),
                    color = LiveGreen,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    maxLines = 1,
                )
            }
        }
        if (fourPointMode && plate?.isFreePoint != true) {
            Surface(
                shape = ShapeTokens.large,
                color = LiveChromeSurface,
                border = BorderStroke(1.dp, LiveAmber),
            ) {
                Text(
                    text = if (fourPointDegenerate) {
                        stringResource(R.string.encoder_reference_four_points_retry)
                    } else {
                        stringResource(R.string.encoder_reference_four_points_hint, fourPointCount)
                    },
                    modifier = Modifier.padding(horizontal = Spacing.md, vertical = 6.dp),
                    color = if (fourPointDegenerate) LiveAmber else Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                )
            }
        } else if (plate?.isFreePoint == true) {
            Surface(
                shape = ShapeTokens.full,
                color = LiveChromeSurface,
                border = BorderStroke(1.dp, LiveGreen.copy(alpha = 0.7f)),
            ) {
                Text(
                    text = stringResource(R.string.encoder_live_free_ready_hint),
                    modifier = Modifier.padding(horizontal = Spacing.md, vertical = 6.dp),
                    color = LiveGreen,
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                )
            }
        } else if (plate?.obliqueWarning == true) {
            Surface(
                shape = ShapeTokens.full,
                color = LiveChromeSurface,
                border = BorderStroke(1.dp, LiveAmber),
            ) {
                Text(
                    text = stringResource(R.string.encoder_live_oblique_warning),
                    modifier = Modifier.padding(horizontal = Spacing.md, vertical = 6.dp),
                    color = LiveAmber,
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                )
            }
        } else if (detectionMessage == "manual_adjust") {
            Surface(
                shape = ShapeTokens.full,
                color = LiveChromeSurface,
                border = BorderStroke(1.dp, LiveAmber),
            ) {
                Text(
                    text = stringResource(R.string.encoder_live_manual_adjust_hint),
                    modifier = Modifier.padding(horizontal = Spacing.md, vertical = 6.dp),
                    color = LiveAmber,
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                )
            }
        }

        // Quick-glance alerts summary pill (tappable to edit)
        val alertSummary = buildList {
            if (alerts.voiceEnabled) {
                add(
                    when (alerts.voiceMode) {
                        LiveVoiceMode.LIMIT_ONLY -> stringResource(R.string.encoder_live_voice_mode_limit_only)
                        else -> stringResource(R.string.encoder_live_voice_label)
                    },
                )
            }
            alerts.minVelocityMps?.let { minV ->
                val minFmt = MeasurementFormatting.format(minV, MeasurementQuantity.SPEED_MPS, unitSystem, locale)
                val maxV = alerts.targetMaxVelocityMps
                if (maxV != null) {
                    val maxFmt = MeasurementFormatting.formatValue(maxV, MeasurementQuantity.SPEED_MPS, unitSystem, locale)
                    add("$minFmt–$maxFmt")
                } else {
                    add(stringResource(R.string.encoder_live_alert_below_min, minFmt))
                }
            }
            alerts.maxVelocityLossPercent?.let {
                add(stringResource(R.string.encoder_live_alert_loss_reached, it.roundToInt()))
            }
            alerts.autoStopIdleSeconds?.let { sec ->
                add("Auto ${stringResource(R.string.encoder_live_auto_stop_seconds, sec)}")
            }
        }.joinToString(" · ")

        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (alertSummary.isNotEmpty()) {
                Surface(
                    shape = ShapeTokens.full,
                    color = LiveChromeSurface,
                    border = BorderStroke(1.dp, LiveChromeBorder),
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(ShapeTokens.full)
                        .clickable(onClick = onEditAlerts),
                ) {
                    Text(
                        text = alertSummary,
                        modifier = Modifier.padding(horizontal = Spacing.md, vertical = 6.dp),
                        color = Color.White.copy(alpha = 0.9f),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (plate != null && !plate.isFreePoint) {
                Surface(
                    shape = ShapeTokens.full,
                    color = LiveChromeSurface,
                    border = BorderStroke(1.dp, if (fourPointMode) LiveAmber else LiveChromeBorder),
                    modifier = Modifier
                        .clip(ShapeTokens.full)
                        .clickable(onClick = onToggleFourPointMode)
                        .testTag("encoder-live-ready-four-points"),
                ) {
                    Text(
                        text = stringResource(if (fourPointMode) R.string.common_cancel else R.string.encoder_reference_four_points),
                        modifier = Modifier.padding(horizontal = Spacing.sm, vertical = 6.dp),
                        color = if (fourPointMode) LiveAmber else Color.White.copy(alpha = 0.9f),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                    )
                }
            }
            if (guided1RmStatus == null) {
                Surface(
                    shape = ShapeTokens.full,
                    color = LiveChromeSurface,
                    border = BorderStroke(1.dp, LiveAmber.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .clip(ShapeTokens.full)
                        .clickable(onClick = onToggleGuided1Rm),
                ) {
                    Text(
                        text = stringResource(R.string.encoder_live_guided_1rm_action),
                        modifier = Modifier.padding(horizontal = Spacing.sm, vertical = 6.dp),
                        color = LiveAmber,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                    )
                }
            }
        }

        // Primary controls row: Countdown | Start Set | Recalibrate
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            CameraCountdownTimerButton(
                option = countdownOption,
                onClick = onCycleCountdown,
            )

            Button(
                onClick = onStartSet,
                shape = ShapeTokens.full,
                colors = ButtonDefaults.buttonColors(
                    containerColor = LiveGreen,
                    contentColor = Color.Black,
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
                    .testTag("encoder-live-start-button"),
            ) {
                Text(
                    text = stringResource(R.string.encoder_live_start_set),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
            }

            OutlinedButton(
                onClick = onRecalibrate,
                shape = ShapeTokens.full,
                border = BorderStroke(1.dp, LiveChromeBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = LiveChromeSurface,
                    contentColor = Color.White,
                ),
                contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = 12.dp),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    text = stringResource(R.string.encoder_live_recalibrate),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun LiveRepPillsStrip(
    reps: List<LiveEncoderRep>,
    modifier: Modifier = Modifier,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val listState = rememberLazyListState()
    LaunchedEffect(reps.size) {
        if (reps.isNotEmpty()) {
            listState.animateScrollToItem(reps.lastIndex)
        }
    }
    LazyRow(
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        modifier = modifier,
    ) {
        items(reps, key = { it.repNumber }) { rep ->
            val chipColor = if (rep.alertKind.isTriggered) LiveRed else LiveGreen
            Surface(
                shape = ShapeTokens.full,
                color = LiveChromeSurface,
                border = BorderStroke(1.dp, chipColor),
            ) {
                Text(
                    text = "#${rep.repNumber} · ${
                        MeasurementFormatting.formatValue(
                            rep.mcvMps,
                            MeasurementQuantity.SPEED_MPS,
                            unitSystem,
                            locale,
                        )
                    }",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    color = chipColor,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                )
            }
        }
    }
}

@Composable
private fun LiveTrackingActionRow(
    audioEnabled: Boolean,
    finalizing: Boolean,
    onToggleAudio: () -> Unit,
    onStopSet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Surface(
            shape = CircleShape,
            color = LiveChromeSurface,
            border = BorderStroke(1.dp, if (audioEnabled) LiveGreen else LiveChromeBorder),
        ) {
            IconButton(onClick = onToggleAudio, enabled = !finalizing, modifier = Modifier.size(52.dp)) {
                Icon(
                    painter = painterResource(
                        if (audioEnabled) R.drawable.ic_volume_up else R.drawable.ic_volume_off,
                    ),
                    contentDescription = stringResource(R.string.encoder_live_mute_toggle),
                    tint = if (audioEnabled) LiveGreen else Color.White.copy(alpha = 0.6f),
                )
            }
        }

        Button(
            onClick = onStopSet,
            enabled = !finalizing,
            shape = ShapeTokens.full,
            colors = ButtonDefaults.buttonColors(
                containerColor = LiveRed,
                contentColor = Color.White,
            ),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 52.dp)
                .testTag("encoder-live-stop-button"),
        ) {
            if (finalizing) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp),
                )
            } else {
                Text(
                    text = stringResource(R.string.encoder_live_stop_set),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun LiveTrackingBottomDock(
    reps: List<LiveEncoderRep>,
    audioEnabled: Boolean,
    finalizing: Boolean,
    onToggleAudio: () -> Unit,
    onStopSet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        if (reps.isNotEmpty()) {
            LiveRepPillsStrip(
                reps = reps,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        LiveTrackingActionRow(
            audioEnabled = audioEnabled,
            finalizing = finalizing,
            onToggleAudio = onToggleAudio,
            onStopSet = onStopSet,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun LiveSetSummaryOverlay(
    exerciseTitle: String,
    loadLabel: String,
    completed: LiveCompletedSetResult,
    alerts: LiveEncoderAlertConfig,
    todayLive1Rm: LiveTodayProfileEstimate?,
    zoneCue: LiveZoneCueKind,
    summaryPower: LiveRepPowerEstimate?,
    summaryRir: LiveRirEstimate?,
    cameraMovedDuringSet: Boolean,
    saving: Boolean,
    saveError: String?,
    onRemoveRepetition: (Int) -> Unit,
    onSaveAndNext: () -> Unit,
    onViewAnalysis: () -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val reps = completed.liveReps
    val bestMcv = completed.analysis?.bestMcv ?: reps.maxOfOrNull { it.mcvMps }
    val velocityLoss = completed.analysis?.setVelocityLoss
        ?: reps.lastOrNull()?.velocityLossPercent?.takeIf { reps.size >= 2 }
    val repCount = completed.analysis?.validRepetitions?.size?.takeIf { it > 0 } ?: reps.size

    Surface(
        modifier = modifier.testTag("encoder-live-summary"),
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.encoder_live_summary_title),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    )
                    Text(
                        text = "$exerciseTitle · $loadLabel · ${stringResource(R.string.encoder_live_fps_badge, completed.observedFps.roundToInt())}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    shape = ShapeTokens.full,
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = stringResource(R.string.encoder_live_rep_short, repCount),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    )
                }
            }

            // Key summary metrics
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                SummaryMetricTile(
                    label = stringResource(R.string.encoder_best_mcv),
                    value = bestMcv?.let {
                        MeasurementFormatting.format(it, MeasurementQuantity.SPEED_MPS, unitSystem, locale)
                    } ?: "—",
                    modifier = Modifier.weight(1f),
                )
                SummaryMetricTile(
                    label = stringResource(R.string.encoder_velocity_loss),
                    value = velocityLoss?.let { "${it.roundToInt()}%" } ?: "—",
                    modifier = Modifier.weight(1f),
                )
            }

            // Phase C: Compact Power (W) & estimated RIR row in Summary when enabled
            if (summaryPower != null || summaryRir != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    if (summaryPower != null) {
                        val powerLabel = if (summaryPower.peakPowerWatts != null) {
                            stringResource(
                                R.string.encoder_live_power_with_peak,
                                summaryPower.meanPowerWatts.roundToInt(),
                                summaryPower.peakPowerWatts.roundToInt(),
                            )
                        } else {
                            stringResource(
                                R.string.encoder_live_power_watts,
                                summaryPower.meanPowerWatts.roundToInt(),
                            )
                        }
                        SummaryMetricTile(
                            label = stringResource(R.string.encoder_live_power_label),
                            value = powerLabel,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (summaryRir != null) {
                        val rirLabel = if (summaryRir.cappedPlus) {
                            stringResource(R.string.encoder_live_rir_plus)
                        } else {
                            stringResource(R.string.encoder_live_rir_value, summaryRir.rirCount)
                        }
                        SummaryMetricTile(
                            label = stringResource(R.string.encoder_live_rir_label),
                            value = rirLabel,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Feature #1: Today's live 1RM profile card when >=2 loads exist today
            if (todayLive1Rm != null) {
                val formatted1Rm = MeasurementFormatting.format(
                    todayLive1Rm.estimated1RmKg,
                    MeasurementQuantity.MASS_KG,
                    unitSystem,
                    locale,
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ShapeTokens.medium,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.encoder_live_today_1rm, formatted1Rm),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        todayLive1Rm.rSquared?.let { r2 ->
                            Text(
                                text = stringResource(
                                    R.string.encoder_live_today_1rm_r2,
                                    String.format(locale, "%.2f", r2),
                                    todayLive1Rm.loadCount,
                                ),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Feature #4: Target velocity zone load-coaching cue
            if (zoneCue != LiveZoneCueKind.NONE) {
                val cueText = when (zoneCue) {
                    LiveZoneCueKind.IN_ZONE -> {
                        val minV = alerts.minVelocityMps
                        val maxV = alerts.targetMaxVelocityMps
                        if (minV != null && maxV != null) {
                            stringResource(
                                R.string.encoder_live_zone_cue_in_zone,
                                MeasurementFormatting.formatValue(minV, MeasurementQuantity.SPEED_MPS, unitSystem, locale),
                                MeasurementFormatting.format(maxV, MeasurementQuantity.SPEED_MPS, unitSystem, locale),
                            )
                        } else null
                    }
                    LiveZoneCueKind.TOO_FAST_ADD_LOAD -> stringResource(R.string.encoder_live_zone_cue_add_load)
                    LiveZoneCueKind.TOO_SLOW_REDUCE_LOAD -> stringResource(R.string.encoder_live_zone_cue_reduce_load)
                    LiveZoneCueKind.NONE -> null
                }
                if (cueText != null) {
                    val cueTint = if (zoneCue == LiveZoneCueKind.IN_ZONE) LiveGreen else LiveAmber
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = ShapeTokens.small,
                        color = cueTint.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, cueTint.copy(alpha = 0.45f)),
                    ) {
                        Text(
                            text = cueText,
                            modifier = Modifier.padding(horizontal = Spacing.sm, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            // Phase B: Barbell X–Y trajectory plot in Summary when enabled
            if (alerts.barPathMode != LiveBarPathMode.OFF) {
                val summaryBarPath = remember(completed.analysis) {
                    completed.analysis?.let { LiveBarPathAnalyzer.fromAnalysis(it) }
                }
                if (summaryBarPath != null) {
                    LiveBarPathCard(
                        snapshot = summaryBarPath,
                        minVelocityCutoffMps = alerts.minVelocityMps,
                        darkHudStyle = false,
                        height = 104.dp,
                    )
                }
            }

            // Feature #5: Sticky tripod-bump notice
            if (cameraMovedDuringSet) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ShapeTokens.small,
                    color = LiveAmber.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, LiveAmber.copy(alpha = 0.55f)),
                ) {
                    Text(
                        text = stringResource(R.string.encoder_live_camera_moved_summary),
                        modifier = Modifier.padding(horizontal = Spacing.sm, vertical = 6.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            if (completed.recordedVideoFile != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ShapeTokens.small,
                    color = LiveGreen.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, LiveGreen.copy(alpha = 0.45f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = Spacing.sm, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_videocam),
                            contentDescription = null,
                            tint = LiveGreen,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.encoder_live_video_ready_badge),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            // Feature #5: Per-rep chips with 1-tap outlier removal when >1 rep
            if (reps.isNotEmpty()) {
                val canRemove = reps.size > 1 && !saving
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        itemsIndexed(reps, key = { _, rep -> rep.repNumber }) { index, rep ->
                            Surface(
                                shape = ShapeTokens.small,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = if (rep.shortRomAlert) BorderStroke(1.dp, LiveAmber) else null,
                                modifier = if (canRemove) {
                                    Modifier
                                        .clip(ShapeTokens.small)
                                        .clickable { onRemoveRepetition(index) }
                                } else {
                                    Modifier
                                },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = "#${rep.repNumber}  ${
                                            MeasurementFormatting.format(
                                                rep.mcvMps,
                                                MeasurementQuantity.SPEED_MPS,
                                                unitSystem,
                                                locale,
                                            )
                                        }",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    )
                                    if (canRemove) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_close),
                                            contentDescription = stringResource(
                                                R.string.encoder_live_remove_rep_cd,
                                                rep.repNumber,
                                            ),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (reps.size > 1) {
                        Text(
                            text = stringResource(R.string.encoder_live_remove_rep_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            saveError?.let { err ->
                Text(
                    text = err,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            Button(
                onClick = onSaveAndNext,
                enabled = !saving && completed.analysis != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("encoder-live-save-next"),
            ) {
                if (saving) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.encoder_live_save_and_next))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                OutlinedButton(
                    onClick = onViewAnalysis,
                    enabled = !saving && completed.analysis != null,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.encoder_live_view_analysis),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(
                    onClick = onDiscard,
                    enabled = !saving,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.common_discard))
                }
            }
        }
    }
}

@Composable
private fun SummaryMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = ShapeTokens.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun LiveHorizonLevelHost(
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!enabled) return
    val horizonReading = rememberCameraHorizonReading(enabled = true)
    CameraHorizonLevelOverlay(
        reading = horizonReading,
        modifier = modifier,
    )
}

private fun Context.findHostingActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostingActivity()
    else -> null
}

private class LiveActivityOrientationHost(private val activity: Activity) : CameraOrientationHost {
    override val currentRequestedOrientation: Int get() = activity.requestedOrientation

    override fun requestOrientation(requested: Int) {
        if (activity.requestedOrientation != requested) {
            activity.requestedOrientation = requested
        }
    }
}

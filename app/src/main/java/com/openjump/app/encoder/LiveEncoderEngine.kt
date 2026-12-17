package com.openjump.app.encoder

import com.openjump.app.measurement.MetricCalibration
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.tracking.TrackingFrameResult
import com.openjump.app.tracking.TrackingResult
import com.openjump.app.tracking.TrackingStatus
import com.openjump.app.ui.encoder.LiveBarPathAnalyzer
import com.openjump.app.ui.encoder.LiveBarPathPoint
import com.openjump.app.ui.encoder.LiveBarPathSnapshot
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Selects what device TextToSpeech announces during a live VBT set (Feature #4). */
enum class LiveVoiceMode(val storageKey: String) {
    /** Speak MCV on every rep ("0.64"). */
    VELOCITY_ONLY("velocity_only"),
    /** Speak MCV + velocity loss % from rep 2 onward ("0.58, minus 15 percent"). */
    VELOCITY_AND_LOSS("velocity_and_loss"),
    /** Stay quiet on normal reps; speak and beep only when a cutoff limit is reached. */
    LIMIT_ONLY("limit_only"),
    ;

    companion object {
        fun decode(raw: String?): LiveVoiceMode =
            entries.firstOrNull { it.storageKey == raw } ?: VELOCITY_ONLY
    }
}

/** Sports-science VBT target velocity zone presets (Feature #4). */
enum class LiveVelocityZonePreset(
    val minMps: Double,
    val maxMps: Double,
) {
    SPEED_STRENGTH(0.75, 1.00),
    STRENGTH_SPEED(0.55, 0.75),
    MAX_STRENGTH(0.35, 0.55),
}

/** Controls where the X–Y barbell trajectory plot is displayed (Phase B). */
enum class LiveBarPathMode(val storageKey: String) {
    OFF("off"),
    SUMMARY_ONLY("summary_only"),
    LIVE_AND_SUMMARY("live_and_summary"),
    ;

    companion object {
        fun decode(raw: String?): LiveBarPathMode =
            entries.firstOrNull { it.storageKey == raw } ?: SUMMARY_ONLY
    }
}

/** Controls where Power (W) and estimated RIR are displayed (Phase C). */
enum class LiveAdvancedMetricsMode(val storageKey: String) {
    OFF("off"),
    SUMMARY_ONLY("summary_only"),
    HUD_AND_SUMMARY("hud_and_summary"),
    ;

    companion object {
        fun decode(raw: String?): LiveAdvancedMetricsMode =
            entries.firstOrNull { it.storageKey == raw } ?: SUMMARY_ONLY
    }
}

/** Audio/visual alert configuration for a live VBT set. */
data class LiveEncoderAlertConfig(
    /** Trigger cutoff alert when a repetition's MCV drops strictly below this threshold (m/s). */
    val minVelocityMps: Double? = null,
    /** Optional upper bound of a target VBT velocity zone (m/s) for live band + load coaching. */
    val targetMaxVelocityMps: Double? = null,
    /** Trigger stop-set alert when velocity loss vs best rep reaches or exceeds this % (e.g. 20.0). */
    val maxVelocityLossPercent: Double? = 20.0,
    /** Speak completed reps aloud using device TextToSpeech. */
    val voiceEnabled: Boolean = true,
    /** Controls verbosity of live voice feedback (Feature #4). */
    val voiceMode: LiveVoiceMode = LiveVoiceMode.VELOCITY_ONLY,
    /** Play crisp audio tones on rep completion, threshold alerts, and tracking loss. */
    val beepsEnabled: Boolean = true,
    /** Hands-free auto-stop idle timeout in seconds after >=1 rep (null = manual stop, Feature #2). */
    val autoStopIdleSeconds: Int? = null,
    /** Show the tripod horizon leveling guide during CALIBRATING (Phase A). */
    val showHorizonLevel: Boolean = true,
    /** Show compact strip of today's completed sets & inter-set fatigue in READY (Phase A). */
    val showTodaySessionStrip: Boolean = true,
    /** Barbell trajectory X–Y plot visibility (Phase B). */
    val barPathMode: LiveBarPathMode = LiveBarPathMode.SUMMARY_ONLY,
    /** Flag reps whose ROM drops by >= this % vs Rep 1 (null = Off, Phase B). */
    val romDropThresholdPercent: Int? = null,
    /** Speak a short depth cue when a rep triggers a short-ROM alert (Phase B). */
    val speakRomAlerts: Boolean = false,
    /** Assisted eccentric bottom-pause cue in seconds (null = Off; 1..3 s, Phase B). */
    val eccentricPauseCueSeconds: Int? = null,
    /** Controls visibility of Power (W) and estimated RIR (Phase C). */
    val advancedMetricsMode: LiveAdvancedMetricsMode = LiveAdvancedMetricsMode.SUMMARY_ONLY,
    /** Also record & store the MP4 video during Live Encoder sets for post-set review and HUD export. */
    val recordVideo: Boolean = false,
) {
    init {
        require(minVelocityMps == null || (minVelocityMps.isFinite() && minVelocityMps > 0.0)) {
            "minVelocityMps must be positive when set."
        }
        require(
            targetMaxVelocityMps == null ||
                (targetMaxVelocityMps.isFinite() && targetMaxVelocityMps > (minVelocityMps ?: 0.0)),
        ) {
            "targetMaxVelocityMps must exceed minVelocityMps when set."
        }
        require(maxVelocityLossPercent == null || (maxVelocityLossPercent.isFinite() && maxVelocityLossPercent in 1.0..95.0)) {
            "maxVelocityLossPercent must be in 1..95 when set."
        }
        require(autoStopIdleSeconds == null || autoStopIdleSeconds in 3..30) {
            "autoStopIdleSeconds must be in 3..30 when set."
        }
        require(romDropThresholdPercent == null || romDropThresholdPercent in 5..40) {
            "romDropThresholdPercent must be in 5..40 when set."
        }
        require(eccentricPauseCueSeconds == null || eccentricPauseCueSeconds in 1..5) {
            "eccentricPauseCueSeconds must be in 1..5 when set."
        }
    }
}

enum class LiveRepAlertKind {
    NONE,
    VELOCITY_BELOW_MIN,
    VELOCITY_LOSS_EXCEEDED,
    BOTH,
    ;

    val isTriggered: Boolean get() = this != NONE
}

enum class LiveMovementPhase {
    IDLE,
    ECCENTRIC,
    CONCENTRIC,
}

data class LiveEncoderRep(
    val repNumber: Int,
    val mcvMps: Double,
    val peakVelocityMps: Double?,
    val romMeters: Double,
    val concentricTimeSec: Double,
    val eccentricTimeSec: Double?,
    val velocityLossPercent: Double,
    val alertKind: LiveRepAlertKind,
    val completedTimestampUs: Long,
    val startSampleOrdinal: Int,
    val endSampleOrdinal: Int,
    val concentricStartOrdinal: Int,
    val concentricEndOrdinal: Int,
    /** % drop in ROM relative to Rep 1 (null on Rep 1, Phase B). */
    val romDropPercent: Double? = null,
    /** True when [romDropPercent] meets or exceeds configured ROM drop threshold (Phase B). */
    val shortRomAlert: Boolean = false,
)

data class LiveEncoderConfig(
    val enterVelocityMps: Double = 0.08,
    val exitRatio: Double = 0.5,
    val directionHoldUs: Long = 60_000L,
    val concentricSettleUs: Long = 160_000L,
    /**
     * Extended settle grace period while an eccentric-first lift is still deep in the sticking-point
     * zone (< [stickingPointRomFraction] of eccentric depth recovered), preventing heavy grinding
     * reps from truncating mid-concentric.
     */
    val stickingPointSettleUs: Long = 650_000L,
    val stickingPointRomFraction: Double = 0.72,
    val minimumPhaseDurationUs: Long = 150_000L,
    /**
     * Optional override for minimum vertical displacement per phase (meters). When null (default),
     * uses [minimumDisplacementFor] per exercise (12 cm Bench Press, 18 cm Squat/Deadlift/Pull-Up)
     * so barbell unracking/walkout dips (6–11 cm) never trigger phantom repetitions.
     */
    val minimumPhaseDisplacementM: Double? = null,
    val maxEccentricPauseUs: Long = 5_000_000L,
    val maximumGapUs: Long = 250_000L,
    val minFpsForPeakVelocity: Double = 55.0,
    val minValidMcvMps: Double = 0.05,
    val maxValidMcvMps: Double = 3.5,
    /**
     * Consecutive camera frames without a measurement (explicit LOST/null or simply not delivered)
     * that the online state machine bridges before discarding the in-flight repetition.
     * 2 frames covers one/two-frame drops at ~60 fps; a longer streak restarts the phase.
     */
    val maximumBridgedMissingFrames: Int = 2,
) {
    val exitVelocityMps: Double get() = enterVelocityMps * exitRatio

    fun effectiveMinDisplacementM(exercise: EncoderExercise): Double =
        minimumPhaseDisplacementM ?: minimumDisplacementFor(exercise)

    init {
        require(enterVelocityMps > 0.0 && enterVelocityMps.isFinite())
        require(exitRatio in 0.1..0.9)
        require(directionHoldUs > 0L && concentricSettleUs > 0L && stickingPointSettleUs >= concentricSettleUs)
        require(stickingPointRomFraction in 0.0..1.0)
        require(minimumPhaseDurationUs > 0L)
        require(minimumPhaseDisplacementM == null || (minimumPhaseDisplacementM.isFinite() && minimumPhaseDisplacementM > 0.0))
        require(maximumBridgedMissingFrames in 0..8)
    }

    companion object {
        fun minimumDisplacementFor(exercise: EncoderExercise): Double = when (exercise) {
            EncoderExercise.BENCH_PRESS -> 0.12
            EncoderExercise.SQUAT -> 0.18
            EncoderExercise.DEADLIFT -> 0.18
            EncoderExercise.PULL_UP -> 0.18
            EncoderExercise.CLEAN -> 0.30
            EncoderExercise.SNATCH -> 0.40
        }
    }
}

/** Snapshot emitted after each analyzed camera frame during a live set. */
data class LiveEncoderFrameUpdate(
    val frameIndex: Int,
    val observedFps: Double,
    val trackingStatus: TrackingStatus,
    val phase: LiveMovementPhase,
    val currentVelocityMps: Double?,
    val currentDisplacementM: Double?,
    val repetitions: List<LiveEncoderRep>,
    val bestMcvMps: Double?,
    val latestVelocityLossPercent: Double?,
    /** Non-null on the exact frame a new repetition is confirmed. */
    val newlyCompletedRep: LiveEncoderRep?,
    /** Visible countdown (3..1 s) right before hands-free auto-stop ends the set (Feature #2). */
    val autoStopCountdownSec: Int? = null,
    /** True on the frame hands-free auto-stop idle timeout expires (Feature #2). */
    val autoStopTriggered: Boolean = false,
    /** Elapsed seconds held steady at the bottom during eccentric pause cue mode (Phase B). */
    val bottomPauseElapsedSec: Double? = null,
    /** True on the exact frame the assisted eccentric pause target is reached (Phase B). */
    val eccentricPauseCueTriggered: Boolean = false,
    /** Active or last-completed barbell X–Y trajectory snapshot (Phase B). */
    val liveBarPath: LiveBarPathSnapshot? = null,
)

/**
 * Pure-JVM causal velocity & repetition detector for live VBT camera tracking.
 *
 * Uses a sliding weighted quadratic polynomial fit evaluated at the window midpoint (2 frames lag
 * at 30 fps ≈ 66 ms, 3 frames lag at 60 fps ≈ 50 ms) for low-noise zero-phase velocity estimation,
 * followed by an online finite-state machine matching [RepetitionSegmenter] semantics while
 * emitting repetitions immediately upon concentric completion.
 */
class LiveEncoderEngine(
    val exercise: EncoderExercise,
    val calibration: MetricCalibration,
    private val origin: ImagePoint,
    alertConfig: LiveEncoderAlertConfig = LiveEncoderAlertConfig(),
    private val config: LiveEncoderConfig = LiveEncoderConfig(),
) {
    private val minDisplacementM: Double = config.effectiveMinDisplacementM(exercise)

    @Volatile
    private var currentAlertConfig: LiveEncoderAlertConfig = alertConfig

    fun updateAlertConfig(updated: LiveEncoderAlertConfig) {
        currentAlertConfig = updated
    }

    private data class RawObservation(
        val ordinal: Int,
        val timeUs: Long,
        val point: MetricPoint,
        val confidence: Double,
    )

    private data class SmoothedSample(
        val ordinal: Int,
        val timeUs: Long,
        val point: MetricPoint,
        val velocityXMps: Double,
        val velocityYMps: Double,
        val confidence: Double,
    )

    private val recordedTracking = ArrayList<TrackingFrameResult>(512)
    private val smootherBuffer = ArrayDeque<RawObservation>(9)
    private val recentSmoothed = ArrayDeque<SmoothedSample>(24)
    private val completedReps = ArrayList<LiveEncoderRep>(32)
    private var completedRepsSnapshot: List<LiveEncoderRep> = emptyList()
    private val fitTaus = DoubleArray(16)
    private val fitNormal = Array(3) { DoubleArray(3) }
    private val fitRhsX = DoubleArray(3)
    private val fitRhsY = DoubleArray(3)
    private val fitAug = Array(3) { DoubleArray(4) }
    private val fitCoeffX = DoubleArray(3)
    private val fitCoeffY = DoubleArray(3)

    private var frameCounter = 0
    private var lastRawTimestampUs: Long? = null
    private var emaDtUs: Double = 33_333.0
    private var dtSampleCount = 0

    /** Bounded continuity state: consecutive missing frames inside an otherwise live streak. */
    private var bridgedMissingFrames = 0

    // Online FSM state
    private var phase: LiveMovementPhase = LiveMovementPhase.IDLE
    private var pendingDirection: MovementDirection? = null
    private var pendingStartOrdinal: Int = -1
    private var pendingStartTimeUs: Long = 0L
    private var pendingStartY: Double = 0.0

    // Eccentric tracking (used for eccentric-first lifts)
    private var eccStartOrdinal: Int = -1
    private var eccStartTimeUs: Long = 0L
    private var eccStartY: Double = 0.0
    private var eccLastActiveTimeUs: Long = 0L
    private var eccLastActiveY: Double = 0.0
    private var eccMinY: Double = 0.0

    // Concentric tracking
    private var concStartOrdinal: Int = -1
    private var concStartTimeUs: Long = 0L
    private var concStartY: Double = 0.0
    private var concLastActiveOrdinal: Int = -1
    private var concLastActiveTimeUs: Long = 0L
    private var concLastActiveY: Double = 0.0
    private var concMaxY: Double = 0.0
    private var concPeakVy: Double = 0.0
    private var concPeakVyTimeUs: Long = 0L
    private var concSettleStartUs: Long? = null

    // Olympic pull recovery guard: prevents squat stand-up after catch and floor-drop bounces from emitting phantom reps.
    private var olympicWaitingForReturn: Boolean = false
    private var olympicLastStartY: Double = 0.0
    private var olympicLastApexY: Double = 0.0
    private var olympicLastRom: Double = 0.0
    private var olympicLastEndTimeUs: Long = 0L
    private var olympicRecentFreeFallTimeUs: Long = Long.MIN_VALUE

    private var bestMcvMps: Double? = null
    private var latestSmoothedVy: Double? = null
    private var latestSmoothedY: Double? = null

    // Feature #2: Smart hands-free auto-stop tracking after >= 1 completed rep
    private var idleSinceLastRepUs: Long? = null
    private var autoStopFired: Boolean = false

    // Phase B: ROM baseline (Rep 1), assisted eccentric pause cue, and live bar path points
    private var baselineRomMeters: Double? = null
    private var bottomPauseStartUs: Long? = null
    private var bottomPauseCueFiredForRep: Boolean = false
    private var bottomPauseElapsedSec: Double? = null
    private var bottomPauseCueTriggeredThisFrame: Boolean = false
    private val activeRepPath = ArrayList<LiveBarPathPoint>(256)
    private var lastCompletedBarPath: LiveBarPathSnapshot? = null
    private var cachedActiveBarPath: LiveBarPathSnapshot? = null
    private var cachedActiveBarPathSize: Int = 0

    val observedFps: Double
        get() = if (emaDtUs > 0.0) (1_000_000.0 / emaDtUs).coerceIn(1.0, 240.0) else 30.0

    val repetitions: List<LiveEncoderRep>
        get() = completedReps.toList()

    val recordedFrameCount: Int
        get() = recordedTracking.size

    fun snapshotTracking(): List<TrackingFrameResult> = recordedTracking.toList()

    /**
     * Ingests one live tracking frame and returns the updated set telemetry.
     * Timestamps must be monotonically increasing microseconds.
     */
    fun processFrame(timestampUs: Long, trackingResult: TrackingResult): LiveEncoderFrameUpdate {
        val ordinal = frameCounter++
        // Final offline analysis only reads trackingResult.sample; drop per-frame featurePoints
        // so long live sets do not retain hundreds of thousands of ImagePoint objects in RAM.
        val compactResult = if (trackingResult.featurePoints.isEmpty()) {
            trackingResult
        } else {
            trackingResult.copy(featurePoints = emptyList())
        }
        recordedTracking += TrackingFrameResult(frameIndex = ordinal, result = compactResult)

        val prevTs = lastRawTimestampUs
        var missingStreak = bridgedMissingFrames
        if (prevTs != null && timestampUs > prevTs) {
            val gapUs = timestampUs - prevTs
            val dt = gapUs.toDouble()
            val priorIntervalUs = emaDtUs
            if (dt in 2_000.0..200_000.0) {
                emaDtUs = if (dtSampleCount < 5) {
                    (emaDtUs * dtSampleCount + dt) / (dtSampleCount + 1)
                } else {
                    emaDtUs * 0.85 + dt * 0.15
                }
                dtSampleCount++
            }
            if (gapUs > config.maximumGapUs) {
                smootherBuffer.clear()
                recentSmoothed.clear()
                resetPendingDirection()
            }
            // Frames that never arrived (no explicit LOST sample) are detected from the time step and
            // accumulated into the same consecutive-missing budget used by explicit LOST frames, so a
            // mixed loss cannot hide behind two separate thresholds.
            missingStreak += impliedMissingFrames(gapUs, priorIntervalUs)
        }
        lastRawTimestampUs = timestampUs

        val sample = trackingResult.sample
        val rawPoint = sample.point
        if (rawPoint == null || sample.status == TrackingStatus.LOST) {
            missingStreak += 1
            if (missingStreak > config.maximumBridgedMissingFrames) {
                discardInFlightRepetition()
                missingStreak = 0
            } else {
                resetPendingDirection()
            }
            bridgedMissingFrames = missingStreak
            return buildUpdate(
                frameIndex = ordinal,
                status = sample.status,
                newRep = null,
            )
        }
        if (missingStreak > config.maximumBridgedMissingFrames) discardInFlightRepetition()
        // A measured frame closes the hole: the bounded budget restarts from zero.
        bridgedMissingFrames = 0

        val metricPoint = MetricCalibrator.transform(rawPoint, origin, calibration)
        val targetWindow = if (observedFps >= 48.0) 7 else 5
        smootherBuffer.addLast(
            RawObservation(
                ordinal = ordinal,
                timeUs = timestampUs,
                point = metricPoint,
                confidence = sample.confidence,
            ),
        )
        while (smootherBuffer.size > targetWindow) {
            smootherBuffer.removeFirst()
        }

        var completedRep: LiveEncoderRep? = null
        bottomPauseCueTriggeredThisFrame = false
        if (smootherBuffer.size >= min(5, targetWindow)) {
            val smoothed = fitQuadraticMidpoint(smootherBuffer)
            if (smoothed != null) {
                recentSmoothed.addLast(smoothed)
                while (recentSmoothed.size > 24) recentSmoothed.removeFirst()
                latestSmoothedVy = smoothed.velocityYMps
                latestSmoothedY = smoothed.point.y
                completedRep = stepStateMachine(smoothed)
                if (phase == LiveMovementPhase.ECCENTRIC || phase == LiveMovementPhase.CONCENTRIC) {
                    if (activeRepPath.size < 300) {
                        activeRepPath += LiveBarPathPoint(
                            xMeters = smoothed.point.x,
                            yMeters = smoothed.point.y,
                            velocityYMps = smoothed.velocityYMps,
                            phase = phase,
                        )
                    }
                }
            }
        }

        val (countdownSec, triggeredNow) = evaluateAutoStop(timestampUs)

        return buildUpdate(
            frameIndex = ordinal,
            status = sample.status,
            newRep = completedRep,
            autoStopCountdownSec = countdownSec,
            autoStopTriggered = triggeredNow,
            bottomPauseElapsedSec = bottomPauseElapsedSec,
            eccentricPauseCueTriggered = bottomPauseCueTriggeredThisFrame,
        )
    }

    /** Infers how many camera frames were not delivered across [gapUs] at [frameIntervalUs]. */
    private fun impliedMissingFrames(gapUs: Long, frameIntervalUs: Double): Int {
        if (frameIntervalUs <= 0.0) return 0
        val intervals = (gapUs / frameIntervalUs).roundToInt()
        return (intervals - 1).coerceAtLeast(0)
    }

    /**
     * Drops the in-flight repetition after a sustained tracking loss while keeping completed
     * repetitions, the ROM baseline and set-level telemetry intact so the next rep starts clean.
     */
    private fun discardInFlightRepetition() {
        smootherBuffer.clear()
        recentSmoothed.clear()
        resetPendingDirection()
        idleSinceLastRepUs = null
        if (phase != LiveMovementPhase.IDLE) {
            phase = LiveMovementPhase.IDLE
            concSettleStartUs = null
            resetBottomPauseState()
            activeRepPath.clear()
        }
    }

    private fun evaluateAutoStop(timestampUs: Long): Pair<Int?, Boolean> {
        val idleLimitSec = currentAlertConfig.autoStopIdleSeconds ?: run {
            idleSinceLastRepUs = null
            return null to false
        }
        if (autoStopFired || completedReps.isEmpty()) {
            idleSinceLastRepUs = null
            return null to false
        }
        val vy = latestSmoothedVy ?: 0.0
        val resting = phase == LiveMovementPhase.IDLE && abs(vy) < config.exitVelocityMps
        if (!resting) {
            idleSinceLastRepUs = null
            return null to false
        }
        val anchor = idleSinceLastRepUs ?: timestampUs.also { idleSinceLastRepUs = it }
        val elapsedSec = (timestampUs - anchor) / 1_000_000.0
        val remainingSec = idleLimitSec - elapsedSec
        return when {
            remainingSec <= 0.0 -> {
                autoStopFired = true
                null to true
            }
            remainingSec <= 3.0 -> ceil(remainingSec).toInt().coerceIn(1, 3) to false
            else -> null to false
        }
    }

    /**
     * Produces the final [EncoderAnalysis] for persistence and full post-set review.
     * Runs the canonical offline [EncoderAnalyzer] over the captured real-time trajectory so saved
     * sessions match offline quality & smoothing standards. If a concentric-first lift (e.g.
     * deadlift or pull-up) ended at lockout before lowering and offline pairing found 0 reps while
     * live mode confirmed valid concentric reps, preserves those live repetitions transparently.
     */
    fun buildFinalAnalysis(setup: EncoderSetup): EncoderAnalysis? =
        buildFinalAnalysisFor(setup, calibration, recordedTracking)

    /**
     * Variant of [buildFinalAnalysis] operating on coordinates and PTS aligned to a concurrently
     * recorded MP4 video so saved video overlays and velocity curves match 1:1.
     */
    fun buildFinalAnalysisFromAligned(
        setup: EncoderSetup,
        alignedCalibration: MetricCalibration,
        alignedTracking: List<TrackingFrameResult>,
    ): EncoderAnalysis? = buildFinalAnalysisFor(setup, alignedCalibration, alignedTracking)

    private fun buildFinalAnalysisFor(
        setup: EncoderSetup,
        targetCalibration: MetricCalibration,
        targetTracking: List<TrackingFrameResult>,
    ): EncoderAnalysis? {
        if (targetTracking.size < 5) return null
        val timing = VideoTimingDecision(VideoTimingMode.REAL_TIME, 1.0)
        val offlineConfig = EncoderAnalysisConfig(
            minimumPhaseDisplacementM = minDisplacementM,
        )
        val offline = runCatching {
            EncoderAnalyzer.analyze(
                setup = setup,
                timingDecision = timing,
                calibration = targetCalibration,
                tracking = targetTracking,
                config = offlineConfig,
                maximumBridgedMissingFrames = config.maximumBridgedMissingFrames,
            )
        }.getOrNull() ?: return null

        if (offline.repetitions.isNotEmpty() || completedReps.isEmpty()) {
            return trimAnalysisToActiveWindow(offline)
        }
        // Concentric-only fallback (e.g. deadlift stopped right at lockout without descent).
        val fps = offline.effectiveFps ?: observedFps
        val peakValidityBase = when {
            fps >= 119.5 -> MetricValidity.VALID
            fps >= 59.5 -> MetricValidity.LOW_CONFIDENCE
            else -> MetricValidity.INVALID
        }
        val synthesized = completedReps.mapNotNull { rep ->
            val lastIdx = offline.samples.lastIndex
            if (lastIdx < 1) return@mapNotNull null
            var start = rep.startSampleOrdinal.coerceIn(0, lastIdx)
            var end = rep.endSampleOrdinal.coerceIn(start, lastIdx)
            var cStart = rep.concentricStartOrdinal.coerceIn(start, end)
            var cEnd = rep.concentricEndOrdinal.coerceIn(cStart, end)

            val (eccPhase, concPhase) = if (setup.exercise.eccentricFirst) {
                // Invariant: start <= eccStart <= eccEnd < cStart <= cEnd <= end
                if (cStart <= start) {
                    if (cEnd > start) {
                        cStart = start + 1
                    } else if (end < lastIdx) {
                        end = start + 1
                        cStart = end
                        cEnd = end
                    } else {
                        return@mapNotNull null
                    }
                }
                MovementPhase(MovementDirection.DOWN, start, cStart - 1) to
                    MovementPhase(MovementDirection.UP, cStart, cEnd)
            } else {
                // Invariant: start <= cStart <= cEnd < eccStart <= eccEnd <= end
                if (cEnd >= end) {
                    if (end < lastIdx) {
                        end += 1
                    } else if (cEnd > cStart) {
                        cEnd -= 1
                    } else {
                        return@mapNotNull null
                    }
                }
                MovementPhase(MovementDirection.DOWN, cEnd + 1, end) to
                    MovementPhase(MovementDirection.UP, cStart, cEnd)
            }
            val metrics = buildList {
                add(EncoderMetric(EncoderMetricKey.MCV, rep.mcvMps, EncoderMetricUnit.METER_PER_SECOND, MetricValidity.VALID))
                val peak = rep.peakVelocityMps.takeIf { peakValidityBase != MetricValidity.INVALID }
                add(
                    EncoderMetric(
                        key = EncoderMetricKey.PEAK_VELOCITY,
                        value = peak,
                        unit = EncoderMetricUnit.METER_PER_SECOND,
                        validity = if (peak == null) MetricValidity.INVALID else peakValidityBase,
                        reason = if (peak == null) QualityReason.INSUFFICIENT_SAMPLING_RATE else null,
                    ),
                )
                add(EncoderMetric(EncoderMetricKey.ROM, rep.romMeters, EncoderMetricUnit.METER, MetricValidity.VALID))
                add(EncoderMetric(EncoderMetricKey.CONCENTRIC_TIME, rep.concentricTimeSec, EncoderMetricUnit.SECOND, MetricValidity.VALID))
                if (rep.eccentricTimeSec != null && rep.eccentricTimeSec > 0.0) {
                    add(EncoderMetric(EncoderMetricKey.ECCENTRIC_TIME, rep.eccentricTimeSec, EncoderMetricUnit.SECOND, MetricValidity.VALID))
                }
                add(EncoderMetric(EncoderMetricKey.VELOCITY_LOSS, rep.velocityLossPercent, EncoderMetricUnit.PERCENT, MetricValidity.VALID))
            }
            EncoderRepetition(
                ordinal = 0, // Re-indexed sequentially below.
                startSample = start,
                endSample = end,
                eccentricPhase = eccPhase,
                concentricPhase = concPhase,
                quality = RepetitionQuality.VALID,
                reasons = emptySet(),
                metrics = metrics,
            )
        }.mapIndexed { idx, rep -> rep.copy(ordinal = idx) }
        val withFallback = offline.copy(
            repetitions = synthesized,
            warnings = EncoderAnalysisWarnings.derive(timing, offline.samples, synthesized),
        )
        return trimAnalysisToActiveWindow(withFallback)
    }

    private fun buildUpdate(
        frameIndex: Int,
        status: TrackingStatus,
        newRep: LiveEncoderRep?,
        autoStopCountdownSec: Int? = null,
        autoStopTriggered: Boolean = false,
        bottomPauseElapsedSec: Double? = null,
        eccentricPauseCueTriggered: Boolean = false,
    ): LiveEncoderFrameUpdate {
        val lastRep = completedReps.lastOrNull()
        val livePath = if (currentAlertConfig.barPathMode == LiveBarPathMode.LIVE_AND_SUMMARY) {
            val size = activeRepPath.size
            if (size >= 3) {
                if (cachedActiveBarPath == null || size < cachedActiveBarPathSize || size - cachedActiveBarPathSize >= 3 || newRep != null) {
                    cachedActiveBarPath = LiveBarPathAnalyzer.fromPoints(activeRepPath)
                    cachedActiveBarPathSize = size
                }
                cachedActiveBarPath
            } else {
                cachedActiveBarPath = null
                cachedActiveBarPathSize = 0
                lastCompletedBarPath
            }
        } else {
            null
        }
        return LiveEncoderFrameUpdate(
            frameIndex = frameIndex,
            observedFps = observedFps,
            trackingStatus = status,
            phase = phase,
            currentVelocityMps = latestSmoothedVy,
            currentDisplacementM = latestSmoothedY,
            repetitions = completedRepsSnapshot,
            bestMcvMps = bestMcvMps,
            latestVelocityLossPercent = lastRep?.velocityLossPercent,
            newlyCompletedRep = newRep,
            autoStopCountdownSec = autoStopCountdownSec,
            autoStopTriggered = autoStopTriggered,
            bottomPauseElapsedSec = bottomPauseElapsedSec,
            eccentricPauseCueTriggered = eccentricPauseCueTriggered,
            liveBarPath = livePath,
        )
    }

    private fun resetBottomPauseState() {
        bottomPauseStartUs = null
        bottomPauseCueFiredForRep = false
        bottomPauseElapsedSec = null
    }

    private fun stepStateMachine(sample: SmoothedSample): LiveEncoderRep? {
        val enter = config.enterVelocityMps
        val exit = config.exitVelocityMps
        val vy = sample.velocityYMps
        val strongDir = when {
            vy >= enter -> MovementDirection.UP
            vy <= -enter -> MovementDirection.DOWN
            else -> null
        }

        // Track sustained directional hold before transitioning phases.
        val confirmedDir: MovementDirection? = if (strongDir == null) {
            resetPendingDirection()
            null
        } else {
            if (pendingDirection != strongDir) {
                pendingDirection = strongDir
                pendingStartOrdinal = sample.ordinal
                pendingStartTimeUs = sample.timeUs
                pendingStartY = sample.point.y
            }
            if (sample.timeUs - pendingStartTimeUs >= config.directionHoldUs) strongDir else null
        }

        return when (exercise.movementPattern) {
            EncoderMovementPattern.ECCENTRIC_FIRST -> stepEccentricFirst(sample, vy, exit, confirmedDir)
            EncoderMovementPattern.CONCENTRIC_FIRST -> stepConcentricFirst(sample, vy, exit, confirmedDir)
            EncoderMovementPattern.OLYMPIC_PULL -> stepOlympicPull(sample, vy, exit, confirmedDir)
        }
    }

    private fun stepEccentricFirst(
        sample: SmoothedSample,
        vy: Double,
        exit: Double,
        confirmedDir: MovementDirection?,
    ): LiveEncoderRep? {
        when (phase) {
            LiveMovementPhase.IDLE -> {
                if (confirmedDir == MovementDirection.DOWN) {
                    beginEccentricFromPending(sample)
                }
                return null
            }

            LiveMovementPhase.ECCENTRIC -> {
                if (sample.point.y < eccMinY) eccMinY = sample.point.y
                if (vy <= -exit) {
                    eccLastActiveTimeUs = sample.timeUs
                    eccLastActiveY = sample.point.y
                    resetBottomPauseState()
                } else {
                    // Phase B: Assisted eccentric bottom-pause cue when stopped at valid depth
                    val pauseTargetSec = currentAlertConfig.eccentricPauseCueSeconds
                    val eccDispSoFar = eccStartY - eccMinY
                    if (pauseTargetSec != null && eccDispSoFar >= minDisplacementM && abs(vy) < exit) {
                        val anchor = bottomPauseStartUs ?: sample.timeUs.also { bottomPauseStartUs = it }
                        val elapsed = (sample.timeUs - anchor) / 1_000_000.0
                        bottomPauseElapsedSec = elapsed
                        if (!bottomPauseCueFiredForRep && elapsed >= pauseTargetSec.toDouble()) {
                            bottomPauseCueFiredForRep = true
                            bottomPauseCueTriggeredThisFrame = true
                        }
                    }
                }
                if (confirmedDir == MovementDirection.UP) {
                    resetBottomPauseState()
                    val eccDur = eccLastActiveTimeUs - eccStartTimeUs
                    val eccDisp = eccStartY - eccMinY
                    if (eccDur >= config.minimumPhaseDurationUs && eccDisp >= minDisplacementM) {
                        beginConcentricFromPending(sample)
                    } else {
                        phase = LiveMovementPhase.IDLE
                        activeRepPath.clear()
                    }
                    return null
                }
                val maxPauseUs = max(
                    config.maxEccentricPauseUs,
                    ((currentAlertConfig.eccentricPauseCueSeconds ?: 0) + 3) * 1_000_000L,
                )
                if (sample.timeUs - eccLastActiveTimeUs > maxPauseUs) {
                    phase = LiveMovementPhase.IDLE
                    resetBottomPauseState()
                    activeRepPath.clear()
                }
                return null
            }

            LiveMovementPhase.CONCENTRIC -> {
                if (sample.point.y > concMaxY) concMaxY = sample.point.y
                if (vy > concPeakVy) concPeakVy = vy
                if (vy >= exit) {
                    concLastActiveOrdinal = sample.ordinal
                    concLastActiveTimeUs = sample.timeUs
                    concLastActiveY = sample.point.y
                    concSettleStartUs = null
                } else if (concSettleStartUs == null) {
                    concSettleStartUs = sample.timeUs
                }

                val eccDepth = (eccStartY - eccMinY).coerceAtLeast(minDisplacementM)
                val recoveredFraction = (concMaxY - eccMinY) / eccDepth
                val effectiveSettleUs = if (recoveredFraction < config.stickingPointRomFraction) {
                    config.stickingPointSettleUs
                } else {
                    config.concentricSettleUs
                }

                val reversedDown = confirmedDir == MovementDirection.DOWN
                val settledAtTop = concSettleStartUs?.let { sample.timeUs - it >= effectiveSettleUs } == true
                if (!reversedDown && !settledAtTop) return null

                val rep = tryCompleteRepetition(
                    sampleTimeUs = sample.timeUs,
                    eccentricDurationSec = ((eccLastActiveTimeUs - eccStartTimeUs) / 1_000_000.0).takeIf { it > 0.0 },
                    repStartOrdinal = eccStartOrdinal,
                    romReferenceMinY = min(eccMinY, concStartY),
                )
                concSettleStartUs = null
                if (reversedDown) {
                    beginEccentricFromPending(sample)
                } else {
                    phase = LiveMovementPhase.IDLE
                }
                return rep
            }
        }
    }

    private fun stepConcentricFirst(
        sample: SmoothedSample,
        vy: Double,
        exit: Double,
        confirmedDir: MovementDirection?,
    ): LiveEncoderRep? {
        when (phase) {
            LiveMovementPhase.IDLE, LiveMovementPhase.ECCENTRIC -> {
                if (confirmedDir == MovementDirection.UP) {
                    beginConcentricFromPending(sample)
                }
                return null
            }

            LiveMovementPhase.CONCENTRIC -> {
                if (sample.point.y > concMaxY) concMaxY = sample.point.y
                if (vy > concPeakVy) concPeakVy = vy
                if (vy >= exit) {
                    concLastActiveOrdinal = sample.ordinal
                    concLastActiveTimeUs = sample.timeUs
                    concLastActiveY = sample.point.y
                    concSettleStartUs = null
                } else if (concSettleStartUs == null) {
                    concSettleStartUs = sample.timeUs
                }

                val liftedSoFarM = concMaxY - concStartY
                val effectiveSettleUs = if (liftedSoFarM < 0.25) {
                    max(config.concentricSettleUs, 320_000L)
                } else {
                    config.concentricSettleUs
                }

                val reversedDown = confirmedDir == MovementDirection.DOWN
                val settledAtTop = concSettleStartUs?.let { sample.timeUs - it >= effectiveSettleUs } == true
                if (!reversedDown && !settledAtTop) return null

                val rep = tryCompleteRepetition(
                    sampleTimeUs = sample.timeUs,
                    eccentricDurationSec = null,
                    repStartOrdinal = concStartOrdinal,
                    romReferenceMinY = concStartY,
                )
                concSettleStartUs = null
                phase = LiveMovementPhase.IDLE
                return rep
            }
        }
    }

    /**
     * Online state machine for Olympic lifts (Clean / Snatch):
     * emits a rep on the explosive upward pull, then waits until the bar genuinely returns toward
     * the starting zone (absorbing catch dip + overhead/front-squat stand-up recovery).
     */
    private fun stepOlympicPull(
        sample: SmoothedSample,
        vy: Double,
        exit: Double,
        confirmedDir: MovementDirection?,
    ): LiveEncoderRep? {
        if (vy <= -2.6) {
            olympicRecentFreeFallTimeUs = sample.timeUs
        }
        when (phase) {
            LiveMovementPhase.IDLE, LiveMovementPhase.ECCENTRIC -> {
                if (olympicWaitingForReturn) {
                    val returnedNearStart = sample.point.y <= olympicLastStartY + olympicLastRom * 0.35
                    val descentFromApex = olympicLastApexY - sample.point.y
                    val elapsedSincePullUs = sample.timeUs - olympicLastEndTimeUs
                    val veryLargeDescent = descentFromApex >= olympicLastRom * 0.72
                    val settledResetDescent = elapsedSincePullUs >= 1_000_000L &&
                        descentFromApex >= olympicLastRom * 0.55
                    if (returnedNearStart || veryLargeDescent || settledResetDescent) {
                        olympicWaitingForReturn = false
                    } else {
                        return null
                    }
                }
                if (confirmedDir == MovementDirection.UP) {
                    beginConcentricFromPending(sample)
                }
                return null
            }

            LiveMovementPhase.CONCENTRIC -> {
                if (sample.point.y > concMaxY) concMaxY = sample.point.y
                if (vy > concPeakVy) {
                    concPeakVy = vy
                    concPeakVyTimeUs = sample.timeUs
                }
                if (vy >= exit) {
                    concLastActiveOrdinal = sample.ordinal
                    concLastActiveTimeUs = sample.timeUs
                    concLastActiveY = sample.point.y
                    concSettleStartUs = null
                } else if (concSettleStartUs == null) {
                    concSettleStartUs = sample.timeUs
                }

                val reversedDown = confirmedDir == MovementDirection.DOWN
                val settledAtTop = concSettleStartUs?.let { sample.timeUs - it >= config.concentricSettleUs } == true
                if (!reversedDown && !settledAtTop) return null

                val concDurationUs = (concLastActiveTimeUs - concStartTimeUs).coerceAtLeast(1L)
                val timeSinceFreeFallUs = if (olympicRecentFreeFallTimeUs != Long.MIN_VALUE) {
                    concStartTimeUs - olympicRecentFreeFallTimeUs
                } else {
                    Long.MAX_VALUE
                }
                val peakFraction = (concPeakVyTimeUs - concStartTimeUs).toDouble() / concDurationUs.toDouble()
                val isFloorDropBounce = timeSinceFreeFallUs in 0L..250_000L &&
                    (concPeakVy > 3.2 || peakFraction <= 0.30)

                val rep = if (!isFloorDropBounce && concPeakVy >= 0.55) {
                    tryCompleteRepetition(
                        sampleTimeUs = sample.timeUs,
                        eccentricDurationSec = null,
                        repStartOrdinal = concStartOrdinal,
                        romReferenceMinY = concStartY,
                    )
                } else {
                    null
                }
                if (rep != null) {
                    olympicWaitingForReturn = true
                    olympicLastStartY = concStartY
                    olympicLastApexY = concMaxY
                    olympicLastRom = (concMaxY - concStartY).coerceAtLeast(minDisplacementM)
                    olympicLastEndTimeUs = concLastActiveTimeUs
                }
                concSettleStartUs = null
                phase = LiveMovementPhase.IDLE
                return rep
            }
        }
    }

    private fun beginEccentricFromPending(current: SmoothedSample) {
        phase = LiveMovementPhase.ECCENTRIC
        eccStartOrdinal = pendingStartOrdinal
        eccStartTimeUs = pendingStartTimeUs
        eccStartY = pendingStartY
        eccLastActiveTimeUs = current.timeUs
        eccLastActiveY = current.point.y
        eccMinY = min(pendingStartY, current.point.y)
        resetBottomPauseState()
        activeRepPath.clear()
    }

    private fun beginConcentricFromPending(current: SmoothedSample) {
        // Backtrack onset to the exact sample where upward velocity first crossed exitVelocityMps
        // so slow/heavy reps do not suffer positive MCV bias from trimming the bottom acceleration ramp.
        var onsetOrdinal = pendingStartOrdinal
        var onsetTimeUs = pendingStartTimeUs
        var onsetY = pendingStartY
        val exit = config.exitVelocityMps
        val maxBacktrackUs = 250_000L
        for (i in recentSmoothed.lastIndex downTo 0) {
            val s = recentSmoothed[i]
            if (s.ordinal > pendingStartOrdinal) continue
            if (pendingStartTimeUs - s.timeUs > maxBacktrackUs) break
            if (s.velocityYMps >= exit) {
                onsetOrdinal = s.ordinal
                onsetTimeUs = s.timeUs
                onsetY = s.point.y
            } else {
                break
            }
        }
        val wasIdle = phase == LiveMovementPhase.IDLE
        phase = LiveMovementPhase.CONCENTRIC
        concStartOrdinal = onsetOrdinal
        concStartTimeUs = onsetTimeUs
        concStartY = onsetY
        concLastActiveOrdinal = current.ordinal
        concLastActiveTimeUs = current.timeUs
        concLastActiveY = current.point.y
        concMaxY = max(onsetY, current.point.y)
        concPeakVy = max(0.0, current.velocityYMps)
        concPeakVyTimeUs = current.timeUs
        concSettleStartUs = null
        resetBottomPauseState()
        if (wasIdle) activeRepPath.clear()
    }

    private fun tryCompleteRepetition(
        sampleTimeUs: Long,
        eccentricDurationSec: Double?,
        repStartOrdinal: Int,
        romReferenceMinY: Double,
    ): LiveEncoderRep? {
        val concDurationUs = concLastActiveTimeUs - concStartTimeUs
        if (concDurationUs < config.minimumPhaseDurationUs) return null
        val concDisplacementM = concLastActiveY - concStartY
        if (concDisplacementM < minDisplacementM) return null

        val concTimeSec = concDurationUs / 1_000_000.0
        val mcv = concDisplacementM / concTimeSec
        if (!mcv.isFinite() || mcv < config.minValidMcvMps || mcv > config.maxValidMcvMps) return null

        val romM = max(concDisplacementM, concMaxY - romReferenceMinY)
        val best = max(bestMcvMps ?: mcv, mcv)
        bestMcvMps = best
        val velocityLossPct = if (best > 0.0) {
            (100.0 * (best - mcv) / best).coerceAtLeast(0.0)
        } else {
            0.0
        }

        val alerts = currentAlertConfig
        val belowMin = alerts.minVelocityMps?.let { mcv < it } == true
        // Velocity loss can only exceed threshold from rep 2 onward (rep 1 always has 0% loss).
        val lossExceeded = completedReps.isNotEmpty() &&
            alerts.maxVelocityLossPercent?.let { velocityLossPct >= it } == true
        val alertKind = when {
            belowMin && lossExceeded -> LiveRepAlertKind.BOTH
            belowMin -> LiveRepAlertKind.VELOCITY_BELOW_MIN
            lossExceeded -> LiveRepAlertKind.VELOCITY_LOSS_EXCEEDED
            else -> LiveRepAlertKind.NONE
        }

        val peakVelocity = concPeakVy.takeIf {
            observedFps >= config.minFpsForPeakVelocity && it.isFinite() && it >= mcv
        }

        // Phase B: ROM consistency check relative to Rep 1 baseline
        val romBaseline = baselineRomMeters
        val romDropPct: Double?
        if (romBaseline == null) {
            baselineRomMeters = romM
            romDropPct = null
        } else {
            romDropPct = if (romBaseline > 1e-6) {
                ((romBaseline - romM) / romBaseline * 100.0).coerceAtLeast(0.0)
            } else {
                0.0
            }
        }
        val shortRom = romDropPct != null &&
            alerts.romDropThresholdPercent != null &&
            romDropPct >= alerts.romDropThresholdPercent.toDouble()

        if (activeRepPath.size >= 3) {
            lastCompletedBarPath = LiveBarPathAnalyzer.fromPoints(activeRepPath)
        }
        activeRepPath.clear()

        val rep = LiveEncoderRep(
            repNumber = completedReps.size + 1,
            mcvMps = mcv,
            peakVelocityMps = peakVelocity,
            romMeters = romM,
            concentricTimeSec = concTimeSec,
            eccentricTimeSec = eccentricDurationSec,
            velocityLossPercent = velocityLossPct,
            alertKind = alertKind,
            completedTimestampUs = sampleTimeUs,
            startSampleOrdinal = repStartOrdinal,
            endSampleOrdinal = concLastActiveOrdinal,
            concentricStartOrdinal = concStartOrdinal,
            concentricEndOrdinal = concLastActiveOrdinal,
            romDropPercent = romDropPct,
            shortRomAlert = shortRom,
        )
        completedReps += rep
        completedRepsSnapshot = completedReps.toList()
        return rep
    }

    private fun resetPendingDirection() {
        pendingDirection = null
        pendingStartOrdinal = -1
        pendingStartTimeUs = 0L
        pendingStartY = 0.0
    }

    private fun fitQuadraticMidpoint(buffer: ArrayDeque<RawObservation>): SmoothedSample? {
        val count = buffer.size
        if (count < 4) return null
        val midIdx = count / 2
        val mid = buffer[midIdx]
        val centerTime = mid.timeUs
        var scale = 0.0
        val taus = if (count <= fitTaus.size) fitTaus else DoubleArray(count)
        for (i in 0 until count) {
            val tau = (buffer[i].timeUs - centerTime) / 1_000_000.0
            taus[i] = tau
            val a = abs(tau)
            if (a > scale) scale = a
        }
        if (!scale.isFinite() || scale <= 1e-6) return null

        val normal = fitNormal
        val rhsX = fitRhsX
        val rhsY = fitRhsY
        for (r in 0..2) {
            rhsX[r] = 0.0
            rhsY[r] = 0.0
            normal[r][0] = 0.0
            normal[r][1] = 0.0
            normal[r][2] = 0.0
        }
        for (i in 0 until count) {
            val obs = buffer[i]
            val z = taus[i] / scale
            val z2 = z * z
            val cConf = obs.confidence.coerceIn(0.05, 1.0)
            val w = cConf * cConf
            val wx = w * obs.point.x
            val wy = w * obs.point.y
            rhsX[0] += wx
            rhsX[1] += wx * z
            rhsX[2] += wx * z2
            rhsY[0] += wy
            rhsY[1] += wy * z
            rhsY[2] += wy * z2
            val wz = w * z
            val wz2 = w * z2
            val wz3 = wz2 * z
            val wz4 = wz2 * z2
            normal[0][0] += w
            normal[0][1] += wz
            normal[0][2] += wz2
            normal[1][0] += wz
            normal[1][1] += wz2
            normal[1][2] += wz3
            normal[2][0] += wz2
            normal[2][1] += wz3
            normal[2][2] += wz4
        }
        if (!solve3x3Into(normal, rhsX, fitCoeffX)) return null
        if (!solve3x3Into(normal, rhsY, fitCoeffY)) return null
        val px = fitCoeffX[0]
        val py = fitCoeffY[0]
        val vx = fitCoeffX[1] / scale
        val vy = fitCoeffY[1] / scale
        if (!px.isFinite() || !py.isFinite() || !vx.isFinite() || !vy.isFinite()) return null
        return SmoothedSample(
            ordinal = mid.ordinal,
            timeUs = mid.timeUs,
            point = MetricPoint(px, py),
            velocityXMps = vx,
            velocityYMps = vy,
            confidence = mid.confidence,
        )
    }

    private fun solve3x3Into(matrix: Array<DoubleArray>, rhs: DoubleArray, out: DoubleArray): Boolean {
        val aug = fitAug
        for (r in 0..2) {
            val dst = aug[r]
            val src = matrix[r]
            dst[0] = src[0]
            dst[1] = src[1]
            dst[2] = src[2]
            dst[3] = rhs[r]
        }
        for (pivot in 0..2) {
            var best = pivot
            for (row in pivot + 1..2) {
                if (abs(aug[row][pivot]) > abs(aug[best][pivot])) best = row
            }
            if (abs(aug[best][pivot]) < 1e-10) return false
            if (best != pivot) {
                val tmp = aug[pivot]
                aug[pivot] = aug[best]
                aug[best] = tmp
            }
            val div = aug[pivot][pivot]
            for (col in pivot..3) aug[pivot][col] /= div
            for (row in 0..2) {
                if (row == pivot) continue
                val factor = aug[row][pivot]
                for (col in pivot..3) aug[row][col] -= factor * aug[pivot][col]
            }
        }
        out[0] = aug[0][3]
        out[1] = aug[1][3]
        out[2] = aug[2][3]
        return true
    }

    companion object {
        /** Idle padding retained before Rep 1 and after the final rep (1.0 s) when trimming live sets. */
        const val IDLE_TRIM_MARGIN_US: Long = 1_000_000L

        /** Computes the vertical error between a raw pixel point and a reference calibration scale. */
        fun isCalibrationUsable(calibration: MetricCalibration): Boolean =
            calibration.metersPerPixel.isFinite() && calibration.metersPerPixel > 0.0 &&
                calibration.referenceLengthM.isFinite() && calibration.referenceLengthM > 0.0 &&
                hypot(
                    calibration.pointB.x - calibration.pointA.x,
                    calibration.pointB.y - calibration.pointA.y,
                ) >= MetricCalibrator.MINIMUM_REFERENCE_PIXELS

        /**
         * Trims dead idle frames before the first repetition and after the final repetition,
         * keeping [marginUs] of context on each side. Runs AFTER canonical smoothing/segmentation
         * so all metrics, smoothing, and phase boundaries stay 100% identical while cutting
         * SQLite sample-row writes and history hydration time dramatically.
         */
        internal fun trimAnalysisToActiveWindow(
            analysis: EncoderAnalysis,
            marginUs: Long = IDLE_TRIM_MARGIN_US,
        ): EncoderAnalysis {
            val samples = analysis.samples
            val reps = analysis.repetitions
            if (samples.isEmpty() || reps.isEmpty()) return analysis

            val firstRepStart = reps.minOf { rep ->
                min(rep.startSample, min(rep.eccentricPhase.startSample, rep.concentricPhase.startSample))
            }.coerceIn(0, samples.lastIndex)
            val lastRepEnd = reps.maxOf { rep ->
                max(rep.endSample, max(rep.eccentricPhase.endSample, rep.concentricPhase.endSample))
            }.coerceIn(firstRepStart, samples.lastIndex)

            fun sampleTimeUs(sample: EncoderSample): Long = sample.physicalTimeUs ?: sample.sourcePtsUs
            val startAnchorUs = sampleTimeUs(samples[firstRepStart])
            val endAnchorUs = sampleTimeUs(samples[lastRepEnd])

            var keepStart = firstRepStart
            while (keepStart > 0 && startAnchorUs - sampleTimeUs(samples[keepStart - 1]) <= marginUs) {
                keepStart--
            }
            var keepEnd = lastRepEnd
            while (keepEnd < samples.lastIndex && sampleTimeUs(samples[keepEnd + 1]) - endAnchorUs <= marginUs) {
                keepEnd++
            }
            if (keepStart == 0 && keepEnd == samples.lastIndex) return analysis

            val trimmedSamples = samples.subList(keepStart, keepEnd + 1).mapIndexed { newOrdinal, sample ->
                sample.copy(
                    ordinal = newOrdinal,
                    gapBeforeUs = if (newOrdinal == 0) null else sample.gapBeforeUs,
                )
            }
            val maxIdx = trimmedSamples.lastIndex
            val shiftedReps = reps.map { rep ->
                rep.copy(
                    startSample = (rep.startSample - keepStart).coerceIn(0, maxIdx),
                    endSample = (rep.endSample - keepStart).coerceIn(0, maxIdx),
                    eccentricPhase = rep.eccentricPhase.copy(
                        startSample = (rep.eccentricPhase.startSample - keepStart).coerceIn(0, maxIdx),
                        endSample = (rep.eccentricPhase.endSample - keepStart).coerceIn(0, maxIdx),
                    ),
                    concentricPhase = rep.concentricPhase.copy(
                        startSample = (rep.concentricPhase.startSample - keepStart).coerceIn(0, maxIdx),
                        endSample = (rep.concentricPhase.endSample - keepStart).coerceIn(0, maxIdx),
                    ),
                )
            }
            return analysis.copy(
                samples = trimmedSamples,
                repetitions = shiftedReps,
                warnings = EncoderAnalysisWarnings.derive(analysis.timingDecision, trimmedSamples, shiftedReps),
            )
        }
    }
}

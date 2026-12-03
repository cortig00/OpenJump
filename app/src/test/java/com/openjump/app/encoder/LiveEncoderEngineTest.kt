package com.openjump.app.encoder

import com.openjump.app.measurement.MetricCalibration
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.tracking.TrackingDiagnostics
import com.openjump.app.tracking.TrackingResult
import com.openjump.app.tracking.TrackingSample
import com.openjump.app.tracking.TrackingStatus
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveEncoderEngineTest {

    // 45 cm plate = 90 px -> 0.005 m/px (200 px per meter)
    private val origin = ImagePoint(320.0, 200.0)
    private val calibration = MetricCalibrator.create(
        frameIndex = 0,
        pointA = ImagePoint(275.0, 200.0),
        pointB = ImagePoint(365.0, 200.0),
        referenceLengthM = 0.45,
    )

    private fun trackingAtMeters(timestampUs: Long, heightMeters: Double, status: TrackingStatus = TrackingStatus.TRACKING): TrackingResult {
        // Screen Y points downward, so positive heightMeters subtracts pixels from origin.y
        val pixelY = origin.y - heightMeters / calibration.metersPerPixel
        val pt = if (status == TrackingStatus.LOST) null else ImagePoint(origin.x, pixelY)
        return TrackingResult(
            sample = TrackingSample(
                timestampUs = timestampUs,
                point = pt,
                confidence = if (status == TrackingStatus.LOST) 0.0 else 0.92,
                status = status,
            ),
            region = null,
            featurePoints = emptyList(),
            diagnostics = TrackingDiagnostics(
                attemptedFeatures = 30,
                validFeatures = 28,
                inlierFeatures = 26,
                medianResidualPx = 0.2,
                spatialCoverage = 0.6,
            ),
        )
    }

    /** Generates a smooth cosine-eased segment from yStart to yEnd over durationSec. */
    private fun appendSegment(
        samples: MutableList<Pair<Long, Double>>,
        startUs: Long,
        fps: Int,
        durationSec: Double,
        yStart: Double,
        yEnd: Double,
    ): Long {
        val dtUs = 1_000_000L / fps
        val steps = (durationSec * fps).toInt().coerceAtLeast(1)
        var ts = startUs
        for (i in 1..steps) {
            ts += dtUs
            val u = i.toDouble() / steps
            val eased = 0.5 - 0.5 * cos(PI * u)
            val y = yStart + (yEnd - yStart) * eased
            samples += ts to y
        }
        return ts
    }

    @Test
    fun benchPressAt30FpsDetectsMultipleRepsVelocityLossAndCutoffAlerts() {
        // 3 reps of 0.40 m ROM with progressively slower concentric durations:
        // Rep 1: 0.50 s -> ~0.80 m/s
        // Rep 2: 0.62 s -> ~0.65 m/s (~19% loss)
        // Rep 3: 0.85 s -> ~0.47 m/s (>20% loss AND <0.50 m/s min velocity!)
        val fps = 30
        val timeline = mutableListOf<Pair<Long, Double>>()
        var ts = 0L
        ts = appendSegment(timeline, ts, fps, 0.4, 0.0, 0.0)
        // Rep 1
        ts = appendSegment(timeline, ts, fps, 0.9, 0.0, -0.40)
        ts = appendSegment(timeline, ts, fps, 0.50, -0.40, 0.0)
        ts = appendSegment(timeline, ts, fps, 0.4, 0.0, 0.0)
        // Rep 2
        ts = appendSegment(timeline, ts, fps, 0.9, 0.0, -0.40)
        ts = appendSegment(timeline, ts, fps, 0.62, -0.40, 0.0)
        ts = appendSegment(timeline, ts, fps, 0.4, 0.0, 0.0)
        // Rep 3
        ts = appendSegment(timeline, ts, fps, 0.9, 0.0, -0.40)
        ts = appendSegment(timeline, ts, fps, 0.85, -0.40, 0.0)
        appendSegment(timeline, ts, fps, 0.6, 0.0, 0.0)

        val engine = LiveEncoderEngine(
            exercise = EncoderExercise.BENCH_PRESS,
            calibration = calibration,
            origin = origin,
            alertConfig = LiveEncoderAlertConfig(
                minVelocityMps = 0.55,
                maxVelocityLossPercent = 20.0,
            ),
        )

        val emitted = mutableListOf<LiveEncoderRep>()
        for ((t, y) in timeline) {
            val update = engine.processFrame(t, trackingAtMeters(t, y))
            update.newlyCompletedRep?.let(emitted::add)
        }

        assertEquals(3, emitted.size)
        assertEquals(1, emitted[0].repNumber)
        assertEquals(2, emitted[1].repNumber)
        assertEquals(3, emitted[2].repNumber)

        // Velocities should be strictly decreasing and accurate within ~12% (threshold-cropped edges)
        assertTrue("Rep 1 MCV should be > 0.70, was ${emitted[0].mcvMps}", emitted[0].mcvMps in 0.72..0.95)
        assertTrue("Rep 2 MCV should be slower than Rep 1", emitted[1].mcvMps < emitted[0].mcvMps)
        assertTrue("Rep 3 MCV should be < 0.55, was ${emitted[2].mcvMps}", emitted[2].mcvMps < 0.55)

        // Rep 1 never triggers velocity loss; Rep 3 triggers BOTH velocity loss and min velocity
        assertEquals(0.0, emitted[0].velocityLossPercent, 1e-6)
        assertEquals(LiveRepAlertKind.NONE, emitted[0].alertKind)
        assertTrue("Rep 3 loss should exceed 20%, was ${emitted[2].velocityLossPercent}", emitted[2].velocityLossPercent >= 20.0)
        assertEquals(LiveRepAlertKind.BOTH, emitted[2].alertKind)

        // At 30 fps, peak velocity stays null honestly (below 55 fps threshold)
        assertNull(emitted[0].peakVelocityMps)

        // Offline handoff analysis should succeed with 3 repetitions
        val analysis = engine.buildFinalAnalysis(EncoderSetup(EncoderExercise.BENCH_PRESS, 80.0))
        assertNotNull(analysis)
        assertEquals(3, analysis!!.repetitions.size)
    }

    @Test
    fun deadliftAt60FpsEmitsRepImmediatelyAtLockoutAndComputesPeakVelocity() {
        val fps = 60
        val timeline = mutableListOf<Pair<Long, Double>>()
        var ts = 0L
        ts = appendSegment(timeline, ts, fps, 0.3, 0.0, 0.0)
        // Pull up 0.50 m in 0.65 s (~0.77 m/s MCV)
        ts = appendSegment(timeline, ts, fps, 0.65, 0.0, 0.50)
        // Pause at lockout 0.35 s (no descent yet!)
        appendSegment(timeline, ts, fps, 0.35, 0.50, 0.50)

        val engine = LiveEncoderEngine(
            exercise = EncoderExercise.DEADLIFT,
            calibration = calibration,
            origin = origin,
            alertConfig = LiveEncoderAlertConfig(minVelocityMps = 0.50, maxVelocityLossPercent = 20.0),
        )

        val emitted = mutableListOf<LiveEncoderRep>()
        for ((t, y) in timeline) {
            val update = engine.processFrame(t, trackingAtMeters(t, y))
            update.newlyCompletedRep?.let(emitted::add)
        }

        assertEquals(1, emitted.size)
        assertTrue("Deadlift MCV should be realistic, was ${emitted[0].mcvMps}", emitted[0].mcvMps in 0.70..0.95)
        assertNotNull("At 60 fps peak velocity should be populated", emitted[0].peakVelocityMps)
        assertTrue(emitted[0].peakVelocityMps!! >= emitted[0].mcvMps)
        assertEquals(LiveRepAlertKind.NONE, emitted[0].alertKind)

        // Even when stopped at lockout before descent, final analysis preserves the rep cleanly
        val analysis = engine.buildFinalAnalysis(EncoderSetup(EncoderExercise.DEADLIFT, 140.0))
        assertNotNull(analysis)
        assertEquals(1, analysis!!.repetitions.size)
        assertNotNull(analysis.bestMcv)
    }

    @Test
    fun touchAndGoSquatsDoNotMissConsecutiveReps() {
        val fps = 30
        val timeline = mutableListOf<Pair<Long, Double>>()
        var ts = 0L
        ts = appendSegment(timeline, ts, fps, 0.3, 0.0, 0.0)
        // Two continuous touch-and-go squats (zero pause between rep 1 top and rep 2 descent)
        ts = appendSegment(timeline, ts, fps, 0.8, 0.0, -0.55)
        ts = appendSegment(timeline, ts, fps, 0.65, -0.55, 0.0)
        ts = appendSegment(timeline, ts, fps, 0.8, 0.0, -0.55)
        ts = appendSegment(timeline, ts, fps, 0.75, -0.55, 0.0)
        appendSegment(timeline, ts, fps, 0.5, 0.0, 0.0)

        val engine = LiveEncoderEngine(
            exercise = EncoderExercise.SQUAT,
            calibration = calibration,
            origin = origin,
        )

        val emitted = mutableListOf<LiveEncoderRep>()
        for ((t, y) in timeline) {
            engine.processFrame(t, trackingAtMeters(t, y)).newlyCompletedRep?.let(emitted::add)
        }

        assertEquals(2, emitted.size)
        assertTrue(emitted[0].romMeters >= 0.45)
        assertTrue(emitted[1].romMeters >= 0.45)
    }

    @Test
    fun tinyWalkoutJitterDoesNotTriggerFalseRepetitions() {
        val fps = 30
        val timeline = mutableListOf<Pair<Long, Double>>()
        var ts = 0L
        // 3 cm vertical wobble back and forth (below 6 cm min displacement)
        repeat(4) {
            ts = appendSegment(timeline, ts, fps, 0.3, 0.0, -0.03)
            ts = appendSegment(timeline, ts, fps, 0.3, -0.03, 0.0)
        }
        appendSegment(timeline, ts, fps, 0.4, 0.0, 0.0)

        val engine = LiveEncoderEngine(
            exercise = EncoderExercise.SQUAT,
            calibration = calibration,
            origin = origin,
        )

        val emitted = mutableListOf<LiveEncoderRep>()
        for ((t, y) in timeline) {
            engine.processFrame(t, trackingAtMeters(t, y)).newlyCompletedRep?.let(emitted::add)
        }

        assertEquals(0, emitted.size)
    }

    @Test
    fun sustainedTrackingLossResetsActivePhaseWithoutEmittingPhantomRep() {
        val fps = 30
        val timeline = mutableListOf<Pair<Long, Double>>()
        var ts = 0L
        ts = appendSegment(timeline, ts, fps, 0.8, 0.0, -0.45)
        ts = appendSegment(timeline, ts, fps, 0.3, -0.45, -0.15)

        val engine = LiveEncoderEngine(
            exercise = EncoderExercise.SQUAT,
            calibration = calibration,
            origin = origin,
        )
        for ((t, y) in timeline) {
            engine.processFrame(t, trackingAtMeters(t, y))
        }
        // Four consecutive lost frames (133 ms at 30 fps) exceed the bounded bridge budget.
        var lostUpdate = engine.processFrame(ts + 33_333L, trackingAtMeters(ts + 33_333L, 0.0, TrackingStatus.LOST))
        engine.processFrame(ts + 66_666L, trackingAtMeters(ts + 66_666L, 0.0, TrackingStatus.LOST))
        engine.processFrame(ts + 99_999L, trackingAtMeters(ts + 99_999L, 0.0, TrackingStatus.LOST))
        lostUpdate = engine.processFrame(ts + 133_332L, trackingAtMeters(ts + 133_332L, 0.0, TrackingStatus.LOST))
        assertEquals(TrackingStatus.LOST, lostUpdate.trackingStatus)
        assertEquals(LiveMovementPhase.IDLE, lostUpdate.phase)
        assertNull(lostUpdate.newlyCompletedRep)
        assertEquals(0, lostUpdate.repetitions.size)
    }

    private data class LiveFrame(
        val timestampUs: Long,
        val heightMeters: Double,
        val status: TrackingStatus = TrackingStatus.TRACKING,
        /** False models a camera frame that never reached the engine (absent input). */
        val delivered: Boolean = true,
    )

    private fun timelineOf(
        fps: Int,
        vararg segments: Triple<Double, Double, Double>,
    ): MutableList<LiveFrame> {
        val pairs = mutableListOf<Pair<Long, Double>>()
        var ts = 0L
        for ((durationSec, from, to) in segments) {
            ts = appendSegment(pairs, ts, fps, durationSec, from, to)
        }
        return pairs.mapTo(mutableListOf()) { (t, y) -> LiveFrame(t, y) }
    }

    private fun runFrames(
        engine: LiveEncoderEngine,
        frames: List<LiveFrame>,
    ): Pair<List<LiveEncoderRep>, List<LiveEncoderFrameUpdate>> {
        val reps = mutableListOf<LiveEncoderRep>()
        val updates = mutableListOf<LiveEncoderFrameUpdate>()
        for (frame in frames) {
            if (!frame.delivered) {
                updates.lastOrNull()?.let(updates::add)
                continue
            }
            val update = engine.processFrame(
                frame.timestampUs,
                trackingAtMeters(frame.timestampUs, frame.heightMeters, frame.status),
            )
            updates += update
            update.newlyCompletedRep?.let(reps::add)
        }
        return reps to updates
    }

    @Test
    fun boundedOneTwoFrameLossMidPhaseAndTurnaroundRetainsRepsAt60Fps() {
        val fps = 60
        // idle | rep 1 (down 0.8 s, up 0.65 s) | pause | rep 2 (down 0.8 s, up 0.75 s) | idle
        val segments = arrayOf(
            Triple(0.3, 0.0, 0.0),
            Triple(0.8, 0.0, -0.55),
            Triple(0.65, -0.55, 0.0),
            Triple(0.1, 0.0, 0.0),
            Triple(0.8, 0.0, -0.55),
            Triple(0.75, -0.55, 0.0),
            Triple(0.5, 0.0, 0.0),
        )
        // Frame indices: idle 0-17, down1 18-65, up1 66-104, pause 105-110,
        // down2 111-158, up2 159-203, idle 204-233.
        val cleanEngine = LiveEncoderEngine(EncoderExercise.SQUAT, calibration, origin)
        val (cleanReps, _) = runFrames(cleanEngine, timelineOf(fps, *segments))
        assertEquals(2, cleanReps.size)

        val lossyFrames = timelineOf(fps, *segments).also { frames ->
            frames[40] = frames[40].copy(status = TrackingStatus.LOST) // mid-eccentric, rep 1
            frames[85] = frames[85].copy(delivered = false) // two absent frames mid-concentric, rep 1
            frames[86] = frames[86].copy(delivered = false)
            frames[158] = frames[158].copy(status = TrackingStatus.LOST) // turnaround, rep 2
        }
        val lossyEngine = LiveEncoderEngine(EncoderExercise.SQUAT, calibration, origin)
        val (lossyReps, updates) = runFrames(lossyEngine, lossyFrames)

        assertEquals("A 1-frame loss mid-eccentric must not discard the phase", LiveMovementPhase.ECCENTRIC, updates[40].phase)
        assertEquals("A 2-frame absent gap mid-concentric must not discard the phase", LiveMovementPhase.CONCENTRIC, updates[86].phase)
        assertEquals("A 1-frame loss at the turnaround must not discard the phase", LiveMovementPhase.ECCENTRIC, updates[158].phase)
        assertEquals(2, lossyReps.size)
        cleanReps.zip(lossyReps).forEach { (clean, lossy) ->
            val deviation = abs(lossy.mcvMps - clean.mcvMps) / clean.mcvMps
            assertTrue("MCV should stay within 15% of the clean run, was ${lossy.mcvMps} vs ${clean.mcvMps}", deviation < 0.15)
        }

        // Negative control: disabling the bounded bridge restores the old behaviour (immediate
        // restart on loss), so the assertions above really exercise the continuity change.
        val strictEngine = LiveEncoderEngine(
            exercise = EncoderExercise.SQUAT,
            calibration = calibration,
            origin = origin,
            config = LiveEncoderConfig(maximumBridgedMissingFrames = 0),
        )
        val (strictReps, strictUpdates) = runFrames(strictEngine, lossyFrames)
        assertEquals(LiveMovementPhase.IDLE, strictUpdates[40].phase)
        assertEquals(0, strictReps.size)

        val setup = EncoderSetup(EncoderExercise.SQUAT, 80.0)
        val cleanAnalysis = cleanEngine.buildFinalAnalysis(setup)!!
        val lossyAnalysis = lossyEngine.buildFinalAnalysis(setup)!!
        assertEquals(2, lossyAnalysis.repetitions.size)
        assertEquals(cleanAnalysis.repetitions.size, lossyAnalysis.repetitions.size)
        assertEquals("The clean 60 fps run must summarise both reps as usable", 2, cleanAnalysis.validRepetitions.size)
        assertEquals(
            "Bounded losses must not remove reps from the summary, reasons=${lossyAnalysis.repetitions.map { it.reasons }}",
            cleanAnalysis.validRepetitions.size,
            lossyAnalysis.validRepetitions.size,
        )
        lossyAnalysis.repetitions.forEach { rep ->
            assertEquals(
                "Bounded mid-phase loss must keep the finished repetition usable, reasons=${rep.reasons}",
                RepetitionQuality.VALID,
                rep.quality,
            )
            assertTrue(QualityReason.TRACKING_LOST !in rep.reasons)
            assertTrue(QualityReason.TURNAROUND_GAP !in rep.reasons)
        }
        val cleanMcv = cleanAnalysis.repetitions.first().metric(EncoderMetricKey.MCV)!!.value!!
        val lossyMcv = lossyAnalysis.repetitions.first().metric(EncoderMetricKey.MCV)!!.value!!
        assertTrue(
            "Finished MCV should stay within 15% of the clean run, was $lossyMcv vs $cleanMcv",
            abs(lossyMcv - cleanMcv) / cleanMcv < 0.15,
        )
    }

    @Test
    fun mixedExplicitAndAbsentFramesShareOneBoundedBudgetAt60Fps() {
        val fps = 60
        // idle 0-17 | down1 18-65 | up1 66-104 | pause 105-110 | down2 111-158 | up2 159-203 | idle 204-233
        val segments = arrayOf(
            Triple(0.3, 0.0, 0.0),
            Triple(0.8, 0.0, -0.55),
            Triple(0.65, -0.55, 0.0),
            Triple(0.1, 0.0, 0.0),
            Triple(0.8, 0.0, -0.55),
            Triple(0.75, -0.55, 0.0),
            Triple(0.5, 0.0, 0.0),
        )

        // 1 explicit LOST frame (40) + 1 undelivered frame (41) = 2 missing, within the budget.
        val withinBudget = timelineOf(fps, *segments).also { frames ->
            frames[40] = frames[40].copy(status = TrackingStatus.LOST)
            frames[41] = frames[41].copy(delivered = false)
        }
        val boundedEngine = LiveEncoderEngine(EncoderExercise.SQUAT, calibration, origin)
        val (boundedReps, boundedUpdates) = runFrames(boundedEngine, withinBudget)
        assertEquals(
            "1 explicit + 1 undelivered frame must keep the in-flight phase",
            LiveMovementPhase.ECCENTRIC,
            boundedUpdates[42].phase,
        )
        assertEquals(2, boundedReps.size)

        // 1 explicit LOST frame (40) + 2 undelivered frames (41-42) = 3 missing, over the budget.
        val overBudget = timelineOf(fps, *segments).also { frames ->
            frames[40] = frames[40].copy(status = TrackingStatus.LOST)
            frames[41] = frames[41].copy(delivered = false)
            frames[42] = frames[42].copy(delivered = false)
        }
        val restartEngine = LiveEncoderEngine(EncoderExercise.SQUAT, calibration, origin)
        val (restartedReps, restartedUpdates) = runFrames(restartEngine, overBudget)
        assertEquals(
            "3 mixed missing frames must restart the phase instead of bridging",
            LiveMovementPhase.IDLE,
            restartedUpdates[43].phase,
        )
        assertTrue(
            "The discarded repetition must not be kept: ${restartedReps.map { it.startSampleOrdinal }}",
            restartedReps.all { it.startSampleOrdinal > 40 },
        )

        // Final summary: the bounded mixed loss stays analysable, the discarded one is not invented.
        val setup = EncoderSetup(EncoderExercise.SQUAT, 80.0)
        val boundedAnalysis = boundedEngine.buildFinalAnalysis(setup)!!
        assertTrue(
            "A bounded mixed loss must stay usable, reasons=${boundedAnalysis.repetitions.map { it.reasons }}",
            boundedAnalysis.validRepetitions.isNotEmpty(),
        )
    }

    @Test
    fun sustainedTrackingLossMidConcentricRestartsAndNextRepStillRecoversAt60Fps() {
        val fps = 60
        // up1 spans indices 66-104; four consecutive lost frames at 99-102 model a sustained loss.
        val segments = arrayOf(
            Triple(0.3, 0.0, 0.0),
            Triple(0.8, 0.0, -0.55),
            Triple(0.65, -0.55, 0.0),
            Triple(0.3, 0.0, 0.0),
            Triple(0.8, 0.0, -0.55),
            Triple(0.65, -0.55, 0.0),
            Triple(0.5, 0.0, 0.0),
        )
        val frames = timelineOf(fps, *segments).also { list ->
            (99..102).forEach { index -> list[index] = list[index].copy(status = TrackingStatus.LOST) }
        }
        val engine = LiveEncoderEngine(EncoderExercise.SQUAT, calibration, origin)
        val (reps, updates) = runFrames(engine, frames)

        assertEquals("Sustained loss must restart, not complete, the in-flight rep", 1, reps.size)
        assertEquals(LiveMovementPhase.CONCENTRIC, updates[100].phase)
        assertEquals(LiveMovementPhase.IDLE, updates[101].phase)
        assertEquals(LiveMovementPhase.IDLE, updates[102].phase)
        assertNull(updates[101].newlyCompletedRep)
    }

    @Test
    fun autoStopIgnoresIdleBeforeFirstRepCountsDownResetsOnNewRepAndTriggersOnce() {
        val fps = 30
        val timeline = mutableListOf<Pair<Long, Double>>()
        var ts = 0L
        // 1) 7 seconds idle BEFORE any rep -> must NEVER count down or auto-stop
        ts = appendSegment(timeline, ts, fps, 7.0, 0.0, 0.0)
        val idleBeforeFirstRepEnd = ts
        // 2) Rep 1 (bench press 40 cm)
        ts = appendSegment(timeline, ts, fps, 0.8, 0.0, -0.40)
        ts = appendSegment(timeline, ts, fps, 0.55, -0.40, 0.0)
        // 3) Pause 3.6 s (within 5 s timeout -> enters 3..2 countdown, does NOT trigger yet)
        ts = appendSegment(timeline, ts, fps, 3.6, 0.0, 0.0)
        val midPauseEnd = ts
        // 4) Start Rep 2 before timeout expires -> must reset countdown cleanly
        ts = appendSegment(timeline, ts, fps, 0.8, 0.0, -0.40)
        ts = appendSegment(timeline, ts, fps, 0.60, -0.40, 0.0)
        // 5) Full 6.0 s idle after Rep 2 -> counts down 3..2..1 and triggers once at 5 s
        appendSegment(timeline, ts, fps, 6.0, 0.0, 0.0)

        val engine = LiveEncoderEngine(
            exercise = EncoderExercise.BENCH_PRESS,
            calibration = calibration,
            origin = origin,
            alertConfig = LiveEncoderAlertConfig(autoStopIdleSeconds = 5),
        )

        val seenCountdownsDuringPause1 = mutableSetOf<Int>()
        val seenCountdownsDuringPause2 = mutableSetOf<Int>()
        var triggerCount = 0
        var triggerTimestampUs: Long? = null
        var repCount = 0

        for ((t, y) in timeline) {
            val update = engine.processFrame(t, trackingAtMeters(t, y))
            if (update.newlyCompletedRep != null) repCount += 1
            if (t <= idleBeforeFirstRepEnd) {
                assertNull("Must not count down before Rep 1", update.autoStopCountdownSec)
                assertTrue("Must not trigger before Rep 1", !update.autoStopTriggered)
            } else if (t <= midPauseEnd) {
                update.autoStopCountdownSec?.let(seenCountdownsDuringPause1::add)
                assertTrue("Must not trigger before 5 s elapsed", !update.autoStopTriggered)
            } else {
                update.autoStopCountdownSec?.let(seenCountdownsDuringPause2::add)
                if (update.autoStopTriggered) {
                    triggerCount += 1
                    triggerTimestampUs = t
                }
            }
        }

        assertEquals(2, repCount)
        assertTrue("Expected countdown tick 3 or 2 during pause 1, saw $seenCountdownsDuringPause1", seenCountdownsDuringPause1.contains(3))
        assertEquals(setOf(3, 2, 1), seenCountdownsDuringPause2)
        assertEquals("Auto-stop must fire exactly once", 1, triggerCount)
        assertNotNull(triggerTimestampUs)
    }

    @Test
    fun buildFinalAnalysisTrimsDeadIdleMarginsPreservingExactMetricsAndTimeSeries() {
        val fps = 60
        val timeline = mutableListOf<Pair<Long, Double>>()
        var ts = 0L
        // 10 s dead walkout idle before Rep 1 (600 frames)
        ts = appendSegment(timeline, ts, fps, 10.0, 0.0, 0.0)
        // 2 clean bench press reps (~3.0 s total)
        ts = appendSegment(timeline, ts, fps, 0.85, 0.0, -0.40)
        ts = appendSegment(timeline, ts, fps, 0.52, -0.40, 0.0)
        ts = appendSegment(timeline, ts, fps, 0.30, 0.0, 0.0)
        ts = appendSegment(timeline, ts, fps, 0.85, 0.0, -0.40)
        ts = appendSegment(timeline, ts, fps, 0.65, -0.40, 0.0)
        // 10 s dead rest after Rep 2 (600 frames), with a walk-in-front-of-camera LOST frame at +5 s
        val postStart = ts
        ts = appendSegment(timeline, ts, fps, 10.0, 0.0, 0.0)

        val engine = LiveEncoderEngine(
            exercise = EncoderExercise.BENCH_PRESS,
            calibration = calibration,
            origin = origin,
        )
        for ((t, y) in timeline) {
            val status = if (t > postStart + 5_000_000L && t < postStart + 5_500_000L) {
                TrackingStatus.LOST
            } else {
                TrackingStatus.TRACKING
            }
            engine.processFrame(t, trackingAtMeters(t, y, status))
        }

        val setup = EncoderSetup(EncoderExercise.BENCH_PRESS, 80.0)
        val untrimmed = EncoderAnalyzer.analyze(
            setup = setup,
            timingDecision = VideoTimingDecision(VideoTimingMode.REAL_TIME, 1.0),
            calibration = calibration,
            tracking = engine.snapshotTracking(),
            config = EncoderAnalysisConfig(
                minimumPhaseDisplacementM = LiveEncoderConfig.minimumDisplacementFor(EncoderExercise.BENCH_PRESS),
            ),
        )
        val trimmed = engine.buildFinalAnalysis(setup)
        assertNotNull(trimmed)
        trimmed!!

        // At least 60% of dead idle rows eliminated
        assertTrue(
            "Expected trimmed samples (${trimmed.samples.size}) to be < 45% of untrimmed (${untrimmed.samples.size})",
            trimmed.samples.size < (untrimmed.samples.size * 0.45).toInt(),
        )
        assertEquals(untrimmed.repetitions.size, trimmed.repetitions.size)
        assertEquals(2, trimmed.repetitions.size)
        assertEquals(untrimmed.bestMcv!!, trimmed.bestMcv!!, 1e-9)
        assertEquals(untrimmed.setVelocityLoss!!, trimmed.setVelocityLoss!!, 1e-9)

        // Contiguous sample ordinals & clean head gap
        trimmed.samples.forEachIndexed { idx, sample ->
            assertEquals(idx, sample.ordinal)
        }
        assertNull(trimmed.samples.first().gapBeforeUs)

        // Spurious post-set LOST walkout warning removed cleanly
        assertTrue(
            "Dead walkout LOST frames 5 s after Rep 2 should not pollute warnings",
            EncoderAnalysisWarnings.TRACKING_LOST !in trimmed.warnings,
        )

        // Every rep remains 100% compatible with EncoderTimeSeries & removeRepetition
        trimmed.repetitions.forEachIndexed { idx, rep ->
            assertEquals(
                untrimmed.repetitions[idx].metric(EncoderMetricKey.MCV)!!.value!!,
                rep.metric(EncoderMetricKey.MCV)!!.value!!,
                1e-9,
            )
            assertTrue(rep.startSample in trimmed.samples.indices)
            assertTrue(rep.endSample in trimmed.samples.indices)
            val series = EncoderTimeSeriesBuilder.build(trimmed, rep, EncoderSeriesKind.VELOCITY)
            assertTrue("Expected available chart series for rep $idx, got $series", series is EncoderTimeSeriesResult.Available)
        }

        val afterRemove = EncoderAnalyzer.removeRepetition(trimmed, 0)
        assertEquals(1, afterRemove.repetitions.size)
    }

    @Test
    fun romConsistencyAlertFlagsShallowRepAndEccentricPauseCueFiresOnceAtTarget() {
        val fps = 30
        val timeline = mutableListOf<Pair<Long, Double>>()
        var ts = 0L
        ts = appendSegment(timeline, ts, fps, 0.3, 0.0, 0.0)
        // Rep 1: Full 55 cm squat with 2.3 s pause at the bottom
        ts = appendSegment(timeline, ts, fps, 0.9, 0.0, -0.55)
        ts = appendSegment(timeline, ts, fps, 2.3, -0.55, -0.55)
        ts = appendSegment(timeline, ts, fps, 0.65, -0.55, 0.0)
        ts = appendSegment(timeline, ts, fps, 0.4, 0.0, 0.0)
        // Rep 2: Shallow 40 cm squat (~27% drop vs Rep 1) with no long pause
        ts = appendSegment(timeline, ts, fps, 0.8, 0.0, -0.40)
        ts = appendSegment(timeline, ts, fps, 0.55, -0.40, 0.0)
        appendSegment(timeline, ts, fps, 0.5, 0.0, 0.0)

        val engine = LiveEncoderEngine(
            exercise = EncoderExercise.SQUAT,
            calibration = calibration,
            origin = origin,
            alertConfig = LiveEncoderAlertConfig(
                romDropThresholdPercent = 15,
                eccentricPauseCueSeconds = 2,
                barPathMode = LiveBarPathMode.LIVE_AND_SUMMARY,
            ),
        )

        val reps = mutableListOf<LiveEncoderRep>()
        var pauseCueCount = 0
        var maxPauseElapsed = 0.0
        var sawLiveBarPath = false
        for ((t, y) in timeline) {
            val update = engine.processFrame(t, trackingAtMeters(t, y))
            update.newlyCompletedRep?.let(reps::add)
            if (update.eccentricPauseCueTriggered) pauseCueCount += 1
            update.bottomPauseElapsedSec?.let { if (it > maxPauseElapsed) maxPauseElapsed = it }
            if (update.liveBarPath != null) sawLiveBarPath = true
        }

        assertEquals(2, reps.size)
        assertNull("Rep 1 establishes baseline ROM", reps[0].romDropPercent)
        assertTrue(!reps[0].shortRomAlert)
        assertNotNull(reps[1].romDropPercent)
        assertTrue("Rep 2 ROM drop should exceed 20%, was ${reps[1].romDropPercent}", reps[1].romDropPercent!! >= 20.0)
        assertTrue("Rep 2 should flag shortRomAlert", reps[1].shortRomAlert)
        assertEquals("Eccentric pause cue should fire once for the 2.3 s pause", 1, pauseCueCount)
        assertTrue("Observed pause elapsed should exceed 2.0 s, was $maxPauseElapsed", maxPauseElapsed >= 2.0)
        assertTrue("LIVE_AND_SUMMARY mode should publish live bar path", sawLiveBarPath)
    }

    @Test
    fun liveOlympicSnatchAbsorbsCatchSquatStandUpAndCountsTwoTruePulls() {
        val fps = 60
        val timeline = mutableListOf<Pair<Long, Double>>()
        var ts = 0L
        ts = appendSegment(timeline, ts, fps, 0.4, 0.0, 0.0)
        repeat(2) {
            // Pull: 0.0 -> +1.15 m in 0.75 s (~1.53 m/s)
            ts = appendSegment(timeline, ts, fps, 0.75, 0.0, 1.15)
            // Catch dip: 1.15 -> 0.85 m in 0.25 s
            ts = appendSegment(timeline, ts, fps, 0.25, 1.15, 0.85)
            ts = appendSegment(timeline, ts, fps, 0.15, 0.85, 0.85)
            // Squat stand-up recovery: 0.85 -> 1.50 m in 0.85 s (must NOT emit phantom rep!)
            ts = appendSegment(timeline, ts, fps, 0.85, 0.85, 1.50)
            ts = appendSegment(timeline, ts, fps, 0.25, 1.50, 1.50)
            // Drop back to floor: 1.50 -> 0.0 m
            ts = appendSegment(timeline, ts, fps, 0.55, 1.50, 0.0)
            // Plate bounce: 0.0 -> 0.16 -> 0.0 m (must NOT emit phantom rep!)
            ts = appendSegment(timeline, ts, fps, 0.18, 0.0, 0.16)
            ts = appendSegment(timeline, ts, fps, 0.18, 0.16, 0.0)
            ts = appendSegment(timeline, ts, fps, 0.4, 0.0, 0.0)
        }

        val engine = LiveEncoderEngine(
            exercise = EncoderExercise.SNATCH,
            calibration = calibration,
            origin = origin,
        )
        val reps = mutableListOf<LiveEncoderRep>()
        for ((t, y) in timeline) {
            engine.processFrame(t, trackingAtMeters(t, y)).newlyCompletedRep?.let(reps::add)
        }

        assertEquals("Live Snatch must count exactly 2 pulls without stand-up or bounce phantoms", 2, reps.size)
        val finalAnalysis = engine.buildFinalAnalysis(EncoderSetup(EncoderExercise.SNATCH, 70.0))!!
        assertEquals("Final Snatch analysis must also match 2 pulls", 2, finalAnalysis.repetitions.size)
        assertNull("RIR-to-failure must not be estimated for Snatch", LiveVbtMetrics.estimateRir(EncoderExercise.SNATCH, 1.35))
        assertNull("RIR-to-failure must not be estimated for Clean", LiveVbtMetrics.estimateRir(EncoderExercise.CLEAN, 1.15))
    }

    @Test
    fun liveHangFullSquatCleanAbsorbsDeepCatchDropAndStandUpRecovery() {
        val fps = 60
        val timeline = mutableListOf<Pair<Long, Double>>()
        var ts = 0L
        ts = appendSegment(timeline, ts, fps, 0.4, 0.25, 0.25)
        // Hang Squat Clean pull: 0.25 -> 0.97 m (+0.72 m in 0.70 s)
        ts = appendSegment(timeline, ts, fps, 0.70, 0.25, 0.97)
        // Deep front-squat catch: 0.97 -> 0.59 m (53% of pull ROM drop in 0.50 s)
        ts = appendSegment(timeline, ts, fps, 0.50, 0.97, 0.59)
        // Stand-up recovery out of full front squat: 0.59 -> 1.35 m (+0.76 m in 1.00 s)
        ts = appendSegment(timeline, ts, fps, 1.00, 0.59, 1.35)
        ts = appendSegment(timeline, ts, fps, 0.40, 1.35, 1.35)
        // Lower/drop to floor
        ts = appendSegment(timeline, ts, fps, 0.60, 1.35, 0.0)
        appendSegment(timeline, ts, fps, 0.40, 0.0, 0.0)

        val engine = LiveEncoderEngine(
            exercise = EncoderExercise.CLEAN,
            calibration = calibration,
            origin = origin,
        )
        val reps = mutableListOf<LiveEncoderRep>()
        for ((t, y) in timeline) {
            engine.processFrame(t, trackingAtMeters(t, y)).newlyCompletedRep?.let(reps::add)
        }

        assertEquals("Live Hang Full Squat Clean must count 1 pull and ignore stand-up recovery", 1, reps.size)
        val finalAnalysis = engine.buildFinalAnalysis(EncoderSetup(EncoderExercise.CLEAN, 80.0))!!
        assertEquals("Offline final analysis must also count 1 pull", 1, finalAnalysis.repetitions.size)
    }

    @Test
    fun liveOlympicCleanRejectsHighOverheadFloorDropBounce() {
        val fps = 60
        val timeline = mutableListOf<Pair<Long, Double>>()
        var ts = 0L
        ts = appendSegment(timeline, ts, fps, 0.35, 0.25, 0.25)
        // Genuine Clean pull: 0.25 -> 0.98 m in 0.70 s
        ts = appendSegment(timeline, ts, fps, 0.70, 0.25, 0.98)
        // Catch + stand up to overhead/rack: 0.98 -> 0.70 -> 1.75 m
        ts = appendSegment(timeline, ts, fps, 0.30, 0.98, 0.70)
        ts = appendSegment(timeline, ts, fps, 0.80, 0.70, 1.75)
        ts = appendSegment(timeline, ts, fps, 0.35, 1.75, 1.75)
        // Free-fall drop from overhead to floor (1.75 -> 0.0 m in 0.45 s, ~-3.9 m/s)
        ts = appendSegment(timeline, ts, fps, 0.45, 1.75, 0.0)
        // High elastic rubber-floor bounce (0.0 -> 0.62 m in 0.33 s, ballistic deceleration: fast at liftoff!)
        val bounceFrames = 20
        val stepUs = 1_000_000L / fps
        for (i in 1..bounceFrames) {
            val u = i.toDouble() / bounceFrames.toDouble()
            // Ballistic parabola y(u) = 0.62 * (2u - u^2): peak velocity right at u = 0 (~3.76 m/s)
            val y = 0.62 * (2.0 * u - u * u)
            timeline += ts to y
            ts += stepUs
        }
        ts = appendSegment(timeline, ts, fps, 0.30, 0.62, 0.0)
        appendSegment(timeline, ts, fps, 0.40, 0.0, 0.0)

        val engine = LiveEncoderEngine(
            exercise = EncoderExercise.CLEAN,
            calibration = calibration,
            origin = origin,
        )
        val reps = mutableListOf<LiveEncoderRep>()
        for ((t, y) in timeline) {
            engine.processFrame(t, trackingAtMeters(t, y)).newlyCompletedRep?.let(reps::add)
        }

        assertEquals("Live Clean must reject high floor-drop bounce after overhead drop", 1, reps.size)
    }
}

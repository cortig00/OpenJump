package com.openjump.app.encoder

import com.openjump.app.tracking.ImagePoint
import com.openjump.app.tracking.ImageRegion
import com.openjump.app.tracking.TrackingDiagnostics
import com.openjump.app.tracking.TrackingFrameResult
import com.openjump.app.tracking.TrackingResult
import com.openjump.app.tracking.TrackingSample
import com.openjump.app.tracking.TrackingStatus
import kotlin.math.abs
import kotlin.math.cos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EncoderAnalyzerTest {
    private val calibration = MetricCalibrator.create(
        0,
        ImagePoint(0.0, 0.0),
        ImagePoint(100.0, 0.0),
        0.5,
    )

    @Test
    fun `bench reps use eccentric then concentric and velocity loss ignores no valid data`() {
        val q = buildList {
            stationary(0.35, 0.50)
            motion(0.50, 0.50, 0.0)
            stationary(0.20, 0.0)
            motion(0.50, 0.0, 0.50)
            stationary(0.35, 0.50)
            motion(0.50, 0.50, 0.0)
            stationary(0.20, 0.0)
            motion(0.75, 0.0, 0.50)
            stationary(0.35, 0.50)
        }

        val analysis = EncoderAnalyzer.analyze(
            setup = EncoderSetup(EncoderExercise.BENCH_PRESS, 80.0),
            timingDecision = VideoTimingDecision(VideoTimingMode.REAL_TIME),
            calibration = calibration,
            tracking = tracking(q, fps = 120),
        )

        assertEquals(2, analysis.repetitions.size)
        assertEquals(MovementDirection.DOWN, analysis.repetitions[0].eccentricPhase.direction)
        assertEquals(MovementDirection.UP, analysis.repetitions[0].concentricPhase.direction)
        assertTrue(analysis.repetitions.all { it.quality == RepetitionQuality.VALID })
        val firstMcv = analysis.repetitions[0].metric(EncoderMetricKey.MCV)!!.value!!
        val secondMcv = analysis.repetitions[1].metric(EncoderMetricKey.MCV)!!.value!!
        assertTrue(firstMcv > secondMcv)
        assertEquals(0.0, analysis.repetitions[0].metric(EncoderMetricKey.VELOCITY_LOSS)!!.value!!, 1e-6)
        assertTrue(analysis.repetitions[1].metric(EncoderMetricKey.VELOCITY_LOSS)!!.value!! > 20.0)
        assertEquals(MetricValidity.VALID, analysis.repetitions[0].metric(EncoderMetricKey.PEAK_VELOCITY)!!.validity)
    }

    @Test
    fun `peak velocity validity follows physical sampling rate`() {
        val q = buildList {
            stationary(0.35, 0.50)
            motion(0.50, 0.50, 0.0)
            stationary(0.20, 0.0)
            motion(0.50, 0.0, 0.50)
            stationary(0.35, 0.50)
        }

        val at60 = EncoderAnalyzer.analyze(
            EncoderSetup(EncoderExercise.BENCH_PRESS, 60.0),
            VideoTimingDecision(VideoTimingMode.REAL_TIME),
            calibration,
            tracking(q, 60),
        )
        val at30 = EncoderAnalyzer.analyze(
            EncoderSetup(EncoderExercise.BENCH_PRESS, 60.0),
            VideoTimingDecision(VideoTimingMode.REAL_TIME),
            calibration,
            tracking(q, 30),
        )

        assertEquals(MetricValidity.LOW_CONFIDENCE, at60.repetitions.single().metric(EncoderMetricKey.PEAK_VELOCITY)!!.validity)
        assertEquals(MetricValidity.INVALID, at30.repetitions.single().metric(EncoderMetricKey.PEAK_VELOCITY)!!.validity)
        assertNull(at30.repetitions.single().metric(EncoderMetricKey.PEAK_VELOCITY)!!.value)
    }

    @Test
    fun `uncertain repetition is excluded from set velocity loss`() {
        val q = buildList {
            stationary(0.35, 0.50)
            motion(0.50, 0.50, 0.0)
            stationary(0.20, 0.0)
            motion(0.50, 0.0, 0.50)
            stationary(0.35, 0.50)
            motion(0.50, 0.50, 0.0)
            stationary(0.20, 0.0)
            motion(0.60, 0.0, 0.50)
            stationary(0.35, 0.50)
        }
        val base = tracking(q, 120)
        val uncertain = base.mapIndexed { index, frame ->
            if (index < base.size / 2) frame else frame.copy(
                result = frame.result.copy(
                    sample = frame.result.sample.copy(confidence = 0.4, status = TrackingStatus.UNCERTAIN),
                ),
            )
        }

        val analysis = EncoderAnalyzer.analyze(
            EncoderSetup(EncoderExercise.BENCH_PRESS, 80.0),
            VideoTimingDecision(VideoTimingMode.REAL_TIME),
            calibration,
            uncertain,
        )

        assertEquals(2, analysis.repetitions.size)
        assertEquals(RepetitionQuality.VALID, analysis.repetitions.first().quality)
        assertEquals(RepetitionQuality.UNCERTAIN, analysis.repetitions.last().quality)
        assertNull(analysis.repetitions.last().metric(EncoderMetricKey.VELOCITY_LOSS)!!.value)
        assertNull(analysis.setVelocityLoss)
    }

    @Test
    fun `lost during final phase cannot produce a valid partial repetition`() {
        val q = buildList {
            stationary(0.35, 0.50)
            motion(0.50, 0.50, 0.0)
            stationary(0.20, 0.0)
            motion(0.80, 0.0, 0.50)
        }
        val lostAt = 180
        val base = tracking(q, 120).take(lostAt + 1)
        val lost = base.mapIndexed { index, frame ->
            if (index != lostAt) frame else frame.copy(
                result = frame.result.copy(
                    sample = frame.result.sample.copy(point = null, confidence = 0.0, status = TrackingStatus.LOST),
                    region = null,
                    featurePoints = emptyList(),
                ),
            )
        }

        val analysis = EncoderAnalyzer.analyze(
            EncoderSetup(EncoderExercise.BENCH_PRESS, 80.0),
            VideoTimingDecision(VideoTimingMode.REAL_TIME),
            calibration,
            lost,
        )

        assertEquals(1, analysis.repetitions.size)
        assertEquals(RepetitionQuality.INVALID, analysis.repetitions.single().quality)
        assertTrue(QualityReason.TRACKING_LOST in analysis.repetitions.single().reasons)
    }

    @Test
    fun `rom outlier is uncertain and excluded after provisional quality`() {
        val q = buildList {
            stationary(0.35, 0.50)
            repeat(2) {
                motion(0.50, 0.50, 0.0)
                stationary(0.20, 0.0)
                motion(0.50, 0.0, 0.50)
                stationary(0.35, 0.50)
            }
            motion(0.40, 0.50, 0.20)
            stationary(0.20, 0.20)
            motion(0.40, 0.20, 0.50)
            stationary(0.35, 0.50)
        }

        val analysis = EncoderAnalyzer.analyze(
            EncoderSetup(EncoderExercise.SQUAT, 100.0),
            VideoTimingDecision(VideoTimingMode.REAL_TIME),
            calibration,
            tracking(q, 120),
        )

        assertEquals(3, analysis.repetitions.size)
        assertEquals(RepetitionQuality.UNCERTAIN, analysis.repetitions.last().quality)
        assertTrue(QualityReason.ROM_OUTLIER in analysis.repetitions.last().reasons)
        assertEquals(2, analysis.validRepetitions.size)
    }

    @Test
    fun `removing repetition renumbers and recalculates derived quality and velocity loss`() {
        val q = buildList {
            stationary(0.35, 0.50)
            repeat(2) {
                motion(0.50, 0.50, 0.0)
                stationary(0.20, 0.0)
                motion(0.50, 0.0, 0.50)
                stationary(0.35, 0.50)
            }
            motion(0.40, 0.50, 0.20)
            stationary(0.20, 0.20)
            motion(0.40, 0.20, 0.50)
            stationary(0.35, 0.50)
        }
        val original = EncoderAnalyzer.analyze(
            EncoderSetup(EncoderExercise.SQUAT, 100.0),
            VideoTimingDecision(VideoTimingMode.REAL_TIME),
            calibration,
            tracking(q, 120),
        )
        val corrected = EncoderAnalyzer.removeRepetition(original, ordinal = 2)

        assertEquals(original.samples.size, corrected.samples.size)
        assertEquals(listOf(0, 1), corrected.repetitions.map { it.ordinal })
        assertTrue(corrected.repetitions.all { QualityReason.ROM_OUTLIER !in it.reasons })
        assertTrue(corrected.repetitions.all { it.metric(EncoderMetricKey.VELOCITY_LOSS) != null })
        assertEquals(corrected.repetitions.size, corrected.repetitions.sumOf {
            it.metrics.count { metric -> metric.key == EncoderMetricKey.VELOCITY_LOSS }
        })
        assertEquals(0.0, corrected.repetitions.first().metric(EncoderMetricKey.VELOCITY_LOSS)!!.value!!, 1e-6)
        assertTrue(corrected.repetitions.all { it.quality == RepetitionQuality.VALID })
        assertTrue(corrected.warnings.isEmpty())
        assertEquals(original.repetitions[0].startSample, corrected.repetitions[0].startSample)
        assertEquals(original.repetitions[1].endSample, corrected.repetitions[1].endSample)

        val one = EncoderAnalyzer.removeRepetition(corrected, ordinal = 0)
        assertEquals(listOf(0), one.repetitions.map { it.ordinal })
        assertEquals(0.0, one.repetitions.single().metric(EncoderMetricKey.VELOCITY_LOSS)!!.value!!, 1e-6)
        val empty = EncoderAnalyzer.removeRepetition(one, ordinal = 0)
        assertTrue(empty.repetitions.isEmpty())
        assertEquals(listOf(EncoderAnalysisWarnings.NO_REPETITIONS), empty.warnings)
    }

    @Test
    fun `removal recalculates exact velocity loss from the retained mcv sequence`() {
        val original = mcvAnalysis(mcv = listOf(0.9, 0.6, 0.5, 0.4))

        // Removing the fastest repetition makes the next one the velocity-loss reference.
        val withoutFastest = EncoderAnalyzer.removeRepetition(original, ordinal = 0)

        assertSame(original.samples, withoutFastest.samples)
        assertEquals(listOf(0, 1, 2), withoutFastest.repetitions.map { it.ordinal })
        assertEquals(listOf(0.6, 0.5, 0.4), withoutFastest.repetitions.map { it.mcv() })
        assertLosses(listOf(0.0, 100.0 / 6.0, 100.0 / 3.0), withoutFastest)
        assertEquals(100.0 * (0.6 - 0.4) / 0.6, withoutFastest.setVelocityLoss!!, 1e-9)
        assertEquals(0.6, withoutFastest.bestMcv!!, 1e-9)

        // Removing the last repetition keeps the original reference and yields a different loss.
        val withoutLast = EncoderAnalyzer.removeRepetition(original, ordinal = 3)

        assertSame(original.samples, withoutLast.samples)
        assertEquals(listOf(0, 1, 2), withoutLast.repetitions.map { it.ordinal })
        assertEquals(listOf(0.9, 0.6, 0.5), withoutLast.repetitions.map { it.mcv() })
        assertLosses(listOf(0.0, 100.0 / 3.0, 100.0 * 4.0 / 9.0), withoutLast)
        assertEquals(100.0 * (0.9 - 0.5) / 0.9, withoutLast.setVelocityLoss!!, 1e-9)
        assertEquals(0.9, withoutLast.bestMcv!!, 1e-9)
        assertTrue(original.repetitions.flatMap { it.metrics }.all { it.value?.isNaN() != true })
    }

    @Test
    fun `a single retained repetition has no set loss and removing it leaves an empty set`() {
        var analysis = mcvAnalysis(mcv = listOf(0.9, 0.6, 0.5, 0.4))
        repeat(3) { analysis = EncoderAnalyzer.removeRepetition(analysis, ordinal = 0) }

        assertEquals(listOf(0), analysis.repetitions.map { it.ordinal })
        assertEquals(0.4, analysis.bestMcv!!, 1e-9)
        assertNull(analysis.setVelocityLoss)
        assertEquals(0.0, analysis.repetitions.single().loss()!!, 1e-9)

        val empty = EncoderAnalyzer.removeRepetition(analysis, ordinal = 0)

        assertSame(analysis.samples, empty.samples)
        assertTrue(empty.repetitions.isEmpty())
        assertTrue(empty.validRepetitions.isEmpty())
        assertNull(empty.bestMcv)
        assertNull(empty.setVelocityLoss)
        assertEquals(listOf(EncoderAnalysisWarnings.NO_REPETITIONS), empty.warnings)
    }

    @Test
    fun `removing nonexistent repetition ordinal is rejected`() {
        val analysis = EncoderAnalyzer.analyze(
            EncoderSetup(EncoderExercise.BENCH_PRESS, 80.0),
            VideoTimingDecision(VideoTimingMode.REAL_TIME),
            calibration,
            tracking(listOf(0.0, 0.5, 0.0, 0.5), 120),
        )
        assertThrows(IllegalArgumentException::class.java) {
            EncoderAnalyzer.removeRepetition(analysis, ordinal = 42)
        }
    }

    @Test
    fun `severe pts gap invalidates affected repetition without interpolation`() {
        val q = buildList {
            stationary(0.35, 0.50)
            motion(0.50, 0.50, 0.0)
            stationary(0.20, 0.0)
            motion(0.70, 0.0, 0.50)
            stationary(0.35, 0.50)
        }
        val gapAt = 150
        val withGap = tracking(q, 120).mapIndexed { index, frame ->
            if (index < gapAt) frame else frame.copy(
                result = frame.result.copy(
                    sample = frame.result.sample.copy(timestampUs = frame.result.sample.timestampUs + 200_000L),
                ),
            )
        }

        val analysis = EncoderAnalyzer.analyze(
            EncoderSetup(EncoderExercise.BENCH_PRESS, 80.0),
            VideoTimingDecision(VideoTimingMode.REAL_TIME),
            calibration,
            withGap,
        )

        assertEquals(1, analysis.repetitions.size)
        assertEquals(RepetitionQuality.INVALID, analysis.repetitions.single().quality)
        assertTrue(QualityReason.PTS_GAP in analysis.repetitions.single().reasons)
        assertTrue(analysis.samples.none { it.observationKind.name == "INTERPOLATED" })
    }

    @Test
    fun `deadlift pairs concentric before eccentric`() {
        val q = buildList {
            stationary(0.35, 0.0)
            motion(0.60, 0.0, 0.55)
            stationary(0.25, 0.55)
            motion(0.65, 0.55, 0.0)
            stationary(0.35, 0.0)
        }

        val analysis = EncoderAnalyzer.analyze(
            EncoderSetup(EncoderExercise.DEADLIFT, 120.0),
            VideoTimingDecision(VideoTimingMode.REAL_TIME),
            calibration,
            tracking(q, 120),
        )

        assertEquals(1, analysis.repetitions.size)
        val rep = analysis.repetitions.single()
        assertTrue(rep.concentricPhase.startSample < rep.eccentricPhase.startSample)
        assertTrue(rep.metric(EncoderMetricKey.MEAN_ECCENTRIC_VELOCITY)!!.value!! < 0.0)
    }

    @Test
    fun `deadlift keeps concentric valid when tracking drops during fast descent`() {
        val q = buildList {
            stationary(0.35, 0.0)
            motion(0.60, 0.0, 0.55)
            stationary(0.25, 0.55)
            motion(0.50, 0.55, 0.0)
            stationary(0.35, 0.0)
        }
        val base = tracking(q, 120)
        // Drop tracking strictly in the middle of the descent (after concentric lockout).
        val dropStart = ((0.35 + 0.60 + 0.25 + 0.25) * 120).toInt()
        val withDescentDrop = base.mapIndexed { idx, frame ->
            if (idx !in dropStart..(dropStart + 4)) {
                frame
            } else {
                frame.copy(
                    result = frame.result.copy(
                        sample = frame.result.sample.copy(point = null, confidence = 0.0, status = TrackingStatus.LOST),
                        region = null,
                        featurePoints = emptyList(),
                    ),
                )
            }
        }

        val analysis = EncoderAnalyzer.analyze(
            EncoderSetup(EncoderExercise.DEADLIFT, 140.0),
            VideoTimingDecision(VideoTimingMode.REAL_TIME),
            calibration,
            withDescentDrop,
        )

        assertEquals(1, analysis.repetitions.size)
        val rep = analysis.repetitions.single()
        assertEquals(RepetitionQuality.VALID, rep.quality)
        assertEquals(MetricValidity.VALID, rep.metric(EncoderMetricKey.MCV)!!.validity)
        assertTrue(rep.metric(EncoderMetricKey.MCV)!!.value!! > 0.5)
        assertEquals(MetricValidity.VALID, rep.metric(EncoderMetricKey.ROM)!!.validity)
        assertEquals(MetricValidity.INVALID, rep.metric(EncoderMetricKey.MEAN_ECCENTRIC_VELOCITY)!!.validity)
        assertEquals(MetricValidity.INVALID, rep.metric(EncoderMetricKey.ECCENTRIC_TIME)!!.validity)
    }

    @Test
    fun `bench press still invalidates repetition when tracking drops during eccentric`() {
        val q = buildList {
            stationary(0.35, 0.50)
            motion(0.50, 0.50, 0.0)
            stationary(0.20, 0.0)
            motion(0.50, 0.0, 0.50)
            stationary(0.35, 0.50)
        }
        val base = tracking(q, 120)
        val dropAt = ((0.35 + 0.25) * 120).toInt()
        val withEccDrop = base.mapIndexed { idx, frame ->
            if (idx != dropAt) {
                frame
            } else {
                frame.copy(
                    result = frame.result.copy(
                        sample = frame.result.sample.copy(point = null, confidence = 0.0, status = TrackingStatus.LOST),
                        region = null,
                        featurePoints = emptyList(),
                    ),
                )
            }
        }

        val analysis = EncoderAnalyzer.analyze(
            EncoderSetup(EncoderExercise.BENCH_PRESS, 80.0),
            VideoTimingDecision(VideoTimingMode.REAL_TIME),
            calibration,
            withEccDrop,
        )

        assertEquals(1, analysis.repetitions.size)
        assertEquals(RepetitionQuality.INVALID, analysis.repetitions.single().quality)
        assertTrue(QualityReason.TRACKING_LOST in analysis.repetitions.single().reasons)
    }

    @Test
    fun `warnings can be reconstructed from persisted domain data`() {
        val samples = listOf(
            EncoderSample(
                ordinal = 0,
                frameIndex = 0,
                sourcePtsUs = 0L,
                physicalTimeUs = null,
                rawPixelPoint = null,
                rawMetricPoint = null,
                smoothedMetricPoint = null,
                velocityXMps = null,
                velocityYMps = null,
                confidence = 0.0,
                trackingStatus = TrackingStatus.LOST,
                observationKind = ObservationKind.MISSING,
                fitResidualM = null,
                gapBeforeUs = null,
            ),
        )
        val warnings = EncoderAnalysisWarnings.derive(
            VideoTimingDecision(VideoTimingMode.UNKNOWN),
            samples,
            emptyList(),
        )
        assertEquals(
            listOf(
                EncoderAnalysisWarnings.UNRELIABLE_TIMELINE,
                EncoderAnalysisWarnings.TRACKING_LOST,
            ),
            warnings,
        )
    }

    @Test
    fun `no valid repetitions warning is reconstructed without blocking persistence`() {
        val repetition = EncoderRepetition(
            ordinal = 0,
            startSample = 0,
            endSample = 1,
            eccentricPhase = MovementPhase(MovementDirection.DOWN, 0, 0),
            concentricPhase = MovementPhase(MovementDirection.UP, 1, 1),
            quality = RepetitionQuality.UNCERTAIN,
            reasons = setOf(QualityReason.LOW_CONFIDENCE),
            metrics = emptyList(),
        )
        assertEquals(
            listOf(EncoderAnalysisWarnings.NO_VALID_REPETITIONS),
            EncoderAnalysisWarnings.derive(
                VideoTimingDecision(VideoTimingMode.REAL_TIME),
                emptyList(),
                listOf(repetition),
            ),
        )
    }

    @Test
    fun `unknown chronology keeps calibrated path but publishes no kinematics`() {
        val q = buildList { motion(0.5, 0.0, 0.5) }
        val analysis = EncoderAnalyzer.analyze(
            EncoderSetup(EncoderExercise.PULL_UP, 0.0),
            VideoTimingDecision(VideoTimingMode.UNKNOWN),
            calibration,
            tracking(q, 30),
        )

        assertTrue(analysis.samples.any { it.rawMetricPoint != null })
        assertTrue(analysis.samples.all { it.physicalTimeUs == null && it.velocityYMps == null })
        assertTrue(analysis.repetitions.isEmpty())
        assertNull(analysis.effectiveFps)
        assertFalse(analysis.warnings.isEmpty())
    }

    private fun MutableList<Double>.stationary(seconds: Double, q: Double) {
        repeat((seconds * 120).toInt()) { add(q) }
    }

    /** Bench press positions sampled at exactly [fps]: idle, 0.40 m eccentric, hold, concentric, idle. */
    private fun benchAt(fps: Int, reps: Int = 1): List<Double> {
        val positions = mutableListOf<Double>()
        fun hold(seconds: Double, height: Double) {
            repeat((seconds * fps).toInt()) { positions += height }
        }
        fun ease(seconds: Double, from: Double, to: Double) {
            val count = (seconds * fps).toInt()
            repeat(count) { index ->
                val u = (index + 1.0) / count
                positions += from + (to - from) * ((1.0 - cos(Math.PI * u)) / 2.0)
            }
        }
        hold(0.4, 0.0)
        repeat(reps) {
            ease(0.8, 0.0, -0.40)
            hold(0.2, -0.40)
            ease(0.6, -0.40, 0.0)
            hold(0.4, 0.0)
        }
        return positions
    }

    private fun trackingAt(
        timestampsUs: List<Long>,
        positions: List<Double>,
        lostAt: Set<Int> = emptySet(),
    ): List<TrackingFrameResult> = positions.mapIndexed { index, verticalMeters ->
        val point = ImagePoint(500.0, 500.0 - verticalMeters / calibration.metersPerPixel)
        val lost = index in lostAt
        TrackingFrameResult(
            frameIndex = index,
            result = TrackingResult(
                sample = TrackingSample(
                    timestampUs = timestampsUs[index],
                    point = if (lost) null else point,
                    confidence = if (lost) 0.0 else 1.0,
                    status = if (lost) TrackingStatus.LOST else TrackingStatus.TRACKING,
                ),
                region = if (lost) null else ImageRegion(point, 20.0, 20.0),
                featurePoints = if (lost) emptyList() else listOf(point),
                diagnostics = TrackingDiagnostics(10, 10, 10, 0.1, 0.8),
            ),
        )
    }

    private fun analyzeBench(
        tracking: List<TrackingFrameResult>,
        maximumBridgedMissingFrames: Int = 0,
    ): EncoderAnalysis = EncoderAnalyzer.analyze(
        setup = EncoderSetup(EncoderExercise.BENCH_PRESS, 80.0),
        timingDecision = VideoTimingDecision(VideoTimingMode.REAL_TIME),
        calibration = calibration,
        tracking = tracking,
        maximumBridgedMissingFrames = maximumBridgedMissingFrames,
    )

    @Test
    fun `bounded lost frames are bridged for live capture but stay severe offline`() {
        val positions = benchAt(60)
        val timestamps = positions.indices.map { it * 16_666L }
        // 0.4 s idle (0-23), 0.8 s eccentric (24-71), 0.2 s hold (72-83), 0.6 s concentric (84-119).
        val midConcentric = 100
        val clean = analyzeBench(trackingAt(timestamps, positions))
        assertEquals(1, clean.repetitions.size)
        assertEquals(RepetitionQuality.VALID, clean.repetitions.single().quality)
        assertEquals(1, clean.validRepetitions.size)
        val cleanMcv = clean.repetitions.single().metric(EncoderMetricKey.MCV)!!.value!!

        val twoLost = trackingAt(timestamps, positions, lostAt = setOf(midConcentric, midConcentric + 1))
        val bridged = analyzeBench(twoLost, maximumBridgedMissingFrames = 2)
        val bridgedRep = bridged.repetitions.single()
        assertEquals(1, bridged.repetitions.size)
        assertEquals(
            "A bounded recovered loss must stay usable, reasons=${bridgedRep.reasons}",
            RepetitionQuality.VALID,
            bridgedRep.quality,
        )
        assertEquals(1, bridged.validRepetitions.size)
        assertFalse(QualityReason.TRACKING_LOST in bridgedRep.reasons)
        val bridgedMcv = bridgedRep.metric(EncoderMetricKey.MCV)!!.value!!
        assertTrue("Bridged MCV should stay within 10% of clean, was $bridgedMcv vs $cleanMcv", abs(bridgedMcv - cleanMcv) / cleanMcv < 0.10)

        // Offline default stays strict: the same trace is a real tracking loss.
        val offline = analyzeBench(twoLost)
        assertEquals(1, offline.repetitions.size)
        assertEquals(RepetitionQuality.INVALID, offline.repetitions.single().quality)
        assertTrue(QualityReason.TRACKING_LOST in offline.repetitions.single().reasons)

        // Sustained loss is not bridged even when the bounded budget is enabled.
        val sustained = trackingAt(timestamps, positions, lostAt = (midConcentric..(midConcentric + 4)).toSet())
        val sustainedAnalysis = analyzeBench(sustained, maximumBridgedMissingFrames = 2)
        assertTrue(
            "Sustained loss must not leave a usable repetition, got ${sustainedAnalysis.repetitions.map { it.quality }}",
            sustainedAnalysis.repetitions.none {
                it.quality == RepetitionQuality.VALID || it.quality == RepetitionQuality.UNCERTAIN
            },
        )
        assertTrue(sustainedAnalysis.validRepetitions.isEmpty())
    }

    @Test
    fun `explicit and undelivered losses accumulate against one bounded budget`() {
        val positions = benchAt(60)
        val timestamps = positions.indices.map { it * 16_666L }
        val midConcentric = 100

        // One explicit LOST frame plus one frame that never arrived: 2 missing in total.
        val withinBudget = trackingAt(
            timestamps.filterIndexed { index, _ -> index != midConcentric + 1 },
            positions.filterIndexed { index, _ -> index != midConcentric + 1 },
            lostAt = setOf(midConcentric),
        )
        val bridged = analyzeBench(withinBudget, maximumBridgedMissingFrames = 2)
        assertEquals(1, bridged.repetitions.size)
        val bridgedRep = bridged.repetitions.single()
        assertEquals(
            "1 explicit + 1 undelivered loss is within the budget, reasons=${bridgedRep.reasons}",
            RepetitionQuality.VALID,
            bridgedRep.quality,
        )
        assertEquals(1, bridged.validRepetitions.size)

        // Same explicit loss plus two undelivered frames: 3 missing in total, over the budget.
        val overBudget = trackingAt(
            timestamps.filterIndexed { index, _ -> index != midConcentric + 1 && index != midConcentric + 2 },
            positions.filterIndexed { index, _ -> index != midConcentric + 1 && index != midConcentric + 2 },
            lostAt = setOf(midConcentric),
        )
        val unrecovered = analyzeBench(overBudget, maximumBridgedMissingFrames = 2)
        assertEquals(1, unrecovered.repetitions.size)
        val unrecoveredRep = unrecovered.repetitions.single()
        assertTrue(
            "3 missing frames must not be reported as recovered, reasons=${unrecoveredRep.reasons}",
            QualityReason.TRACKING_LOST in unrecoveredRep.reasons,
        )
        assertEquals(RepetitionQuality.INVALID, unrecoveredRep.quality)
        assertTrue(unrecovered.validRepetitions.isEmpty())
    }

    @Test
    fun `sustained sub 100 ms timestamp hole invalidates only with live bridging`() {
        val positions = benchAt(60)
        val timestamps = positions.indices.map { it * 16_666L }
        // Four undelivered frames mid-concentric: an 83 ms hole, below the 100 ms severe threshold.
        val hole = (100..103).toSet()
        val holedTracking = trackingAt(
            timestamps.filterIndexed { index, _ -> index !in hole },
            positions.filterIndexed { index, _ -> index !in hole },
        )

        val live = analyzeBench(holedTracking, maximumBridgedMissingFrames = 2)
        assertEquals(1, live.repetitions.size)
        val liveRep = live.repetitions.single()
        assertTrue(
            "A sustained timestamp hole must be severe for live capture, reasons=${liveRep.reasons}",
            QualityReason.TRACKING_LOST in liveRep.reasons,
        )
        assertEquals(RepetitionQuality.INVALID, liveRep.quality)
        assertTrue(live.validRepetitions.isEmpty())

        // The default offline path keeps its legacy classification: a PTS gap, not a tracking loss.
        val offline = analyzeBench(holedTracking)
        assertEquals(1, offline.repetitions.size)
        val offlineRep = offline.repetitions.single()
        assertTrue(QualityReason.PTS_GAP in offlineRep.reasons)
        assertFalse(QualityReason.TRACKING_LOST in offlineRep.reasons)
        assertEquals(RepetitionQuality.UNCERTAIN, offlineRep.quality)
    }

    @Test
    fun `bounded turnaround timestamp gap is bridged while a sustained gap is not`() {
        val positions = benchAt(60)
        val allTimestamps = positions.indices.map { it * 16_666L }
        // Turnaround sample dropped without an explicit LOST result (absent input, 1 frame).
        val turnaround = 83
        val gapPositions = positions.filterIndexed { index, _ -> index != turnaround }
        val gapTimestamps = allTimestamps.filterIndexed { index, _ -> index != turnaround }

        val bridged = analyzeBench(
            trackingAt(gapTimestamps, gapPositions),
            maximumBridgedMissingFrames = 2,
        )
        assertEquals(1, bridged.repetitions.size)
        val bridgedRep = bridged.repetitions.single()
        assertEquals(
            "One absent frame at the turnaround must stay usable, reasons=${bridgedRep.reasons}",
            RepetitionQuality.VALID,
            bridgedRep.quality,
        )
        assertEquals(1, bridged.validRepetitions.size)
        assertTrue(QualityReason.TURNAROUND_GAP !in bridgedRep.reasons)
        assertTrue(QualityReason.PTS_GAP !in bridgedRep.reasons)

        val offline = analyzeBench(trackingAt(gapTimestamps, gapPositions))
        assertTrue(
            "Offline default must keep flagging the turnaround gap, got ${offline.repetitions.singleOrNull()?.reasons}",
            offline.repetitions.singleOrNull()?.quality == RepetitionQuality.INVALID,
        )

        // Sustained absent input (0.4 s hole) invalidates even with the bounded budget enabled.
        val shifted = allTimestamps.mapIndexed { index, ts -> if (index >= 84) ts + 400_000L else ts }
        val sustained = analyzeBench(trackingAt(shifted, positions), maximumBridgedMissingFrames = 2)
        val sustainedReps = sustained.repetitions
        assertTrue(
            "Sustained timestamp hole must invalidate, got ${sustainedReps.map { it.quality }}",
            sustainedReps.all { it.quality == RepetitionQuality.INVALID },
        )
        if (sustainedReps.isNotEmpty()) {
            assertTrue(QualityReason.PTS_GAP in sustainedReps.single().reasons)
        }
        assertTrue(sustained.validRepetitions.isEmpty())
    }

    @Test
    fun `two absent frames at turnaround downgrade live rep to uncertain instead of valid`() {
        val positions = benchAt(60)
        val allTimestamps = positions.indices.map { it * 16_666L }
        // Two consecutive turnaround samples dropped (~50 ms gap > 45 ms turnaround cap, <= 72 ms mid-phase cap).
        val dropped = setOf(83, 84)
        val gapPositions = positions.filterIndexed { index, _ -> index !in dropped }
        val gapTimestamps = allTimestamps.filterIndexed { index, _ -> index !in dropped }

        val live = analyzeBench(
            trackingAt(gapTimestamps, gapPositions),
            maximumBridgedMissingFrames = 2,
        )
        assertEquals(1, live.repetitions.size)
        val rep = live.repetitions.single()
        assertEquals(
            "2 missing turnaround frames must downgrade to UNCERTAIN, reasons=${rep.reasons}",
            RepetitionQuality.UNCERTAIN,
            rep.quality,
        )
        assertTrue(QualityReason.PTS_GAP in rep.reasons)
        assertFalse(QualityReason.TURNAROUND_GAP in rep.reasons)
    }

    @Test
    fun `live bridging enforces wall clock cap at 30 fps`() {
        val positions = benchAt(30)
        val timestamps = positions.indices.map { it * 33_333L }
        // 0.4 s idle (0-11), 0.8 s eccentric (12-35), 0.2 s hold (36-41), 0.6 s concentric (42-59).
        val midConcentric = 50

        // 1 explicit lost frame at 30 fps (~67 ms <= 72 ms): still bridged.
        val oneLost = trackingAt(timestamps, positions, lostAt = setOf(midConcentric))
        val bridged = analyzeBench(oneLost, maximumBridgedMissingFrames = 2)
        assertEquals(1, bridged.repetitions.size)
        assertEquals(RepetitionQuality.VALID, bridged.repetitions.single().quality)

        // 2 explicit lost frames at 30 fps (~100 ms > 72 ms cap): must NOT be silently bridged as VALID.
        val twoLost = trackingAt(timestamps, positions, lostAt = setOf(midConcentric, midConcentric + 1))
        val rejected = analyzeBench(twoLost, maximumBridgedMissingFrames = 2)
        assertEquals(1, rejected.repetitions.size)
        assertEquals(RepetitionQuality.INVALID, rejected.repetitions.single().quality)
        assertTrue(QualityReason.TRACKING_LOST in rejected.repetitions.single().reasons)
    }

    @Test
    fun `repeated micro cuts exceeding cumulative budget downgrade live rep to uncertain`() {
        val positions = benchAt(60)
        val timestamps = positions.indices.map { it * 16_666L }
        // Seven isolated 2-frame bursts (14 lost frames out of ~96 rep frames > 12% cumulative cap).
        val choppy = setOf(30, 31, 40, 41, 50, 51, 60, 61, 90, 91, 98, 99, 106, 107)
        val tracking = trackingAt(timestamps, positions, lostAt = choppy)

        val live = analyzeBench(tracking, maximumBridgedMissingFrames = 2)
        assertEquals(1, live.repetitions.size)
        val rep = live.repetitions.single()
        assertEquals(
            "Excessive cumulative bridged frames must downgrade to UNCERTAIN, reasons=${rep.reasons}",
            RepetitionQuality.UNCERTAIN,
            rep.quality,
        )
        assertTrue(QualityReason.PTS_GAP in rep.reasons)
    }

    @Test
    fun `single clean uncertain flicker at turnaround stays valid while real turnaround issue degrades`() {
        val q = buildList {
            stationary(0.35, 0.50)
            motion(0.50, 0.50, 0.0)
            stationary(0.20, 0.0)
            motion(0.50, 0.0, 0.50)
            stationary(0.35, 0.50)
        }
        val base = tracking(q, 120)
        val baseline = EncoderAnalyzer.analyze(
            EncoderSetup(EncoderExercise.BENCH_PRESS, 80.0),
            VideoTimingDecision(VideoTimingMode.REAL_TIME),
            calibration,
            base,
        )
        val turnaroundIdx = baseline.repetitions.single().concentricPhase.startSample

        // 1) Lone 1-frame UNCERTAIN flicker at turnaround with clean position and good confidence -> VALID
        val singleCleanFlicker = base.mapIndexed { idx, frame ->
            if (idx != turnaroundIdx) frame else frame.copy(
                result = frame.result.copy(
                    sample = frame.result.sample.copy(confidence = 0.72, status = TrackingStatus.UNCERTAIN),
                ),
            )
        }
        val cleanAnalysis = EncoderAnalyzer.analyze(
            EncoderSetup(EncoderExercise.BENCH_PRESS, 80.0),
            VideoTimingDecision(VideoTimingMode.REAL_TIME),
            calibration,
            singleCleanFlicker,
        )
        assertEquals(RepetitionQuality.VALID, cleanAnalysis.repetitions.single().quality)
        assertFalse(QualityReason.UNCERTAIN_TRACKING in cleanAnalysis.repetitions.single().reasons)

        // 2) Two consecutive UNCERTAIN frames at turnaround -> UNCERTAIN (UNCERTAIN_TRACKING)
        val twoFrameTurnaround = base.mapIndexed { idx, frame ->
            if (idx != turnaroundIdx && idx != turnaroundIdx - 1) frame else frame.copy(
                result = frame.result.copy(
                    sample = frame.result.sample.copy(confidence = 0.72, status = TrackingStatus.UNCERTAIN),
                ),
            )
        }
        val twoFrameAnalysis = EncoderAnalyzer.analyze(
            EncoderSetup(EncoderExercise.BENCH_PRESS, 80.0),
            VideoTimingDecision(VideoTimingMode.REAL_TIME),
            calibration,
            twoFrameTurnaround,
        )
        assertEquals(RepetitionQuality.UNCERTAIN, twoFrameAnalysis.repetitions.single().quality)
        assertTrue(QualityReason.UNCERTAIN_TRACKING in twoFrameAnalysis.repetitions.single().reasons)

        // 3) Single UNCERTAIN frame at turnaround with low confidence (< 0.50) -> UNCERTAIN (UNCERTAIN_TRACKING)
        val lowConfTurnaround = base.mapIndexed { idx, frame ->
            if (idx != turnaroundIdx) frame else frame.copy(
                result = frame.result.copy(
                    sample = frame.result.sample.copy(confidence = 0.35, status = TrackingStatus.UNCERTAIN),
                ),
            )
        }
        val lowConfAnalysis = EncoderAnalyzer.analyze(
            EncoderSetup(EncoderExercise.BENCH_PRESS, 80.0),
            VideoTimingDecision(VideoTimingMode.REAL_TIME),
            calibration,
            lowConfTurnaround,
        )
        assertEquals(RepetitionQuality.UNCERTAIN, lowConfAnalysis.repetitions.single().quality)
        assertTrue(QualityReason.UNCERTAIN_TRACKING in lowConfAnalysis.repetitions.single().reasons)
    }

    private fun EncoderRepetition.mcv(): Double? = metric(EncoderMetricKey.MCV)?.value
    private fun EncoderRepetition.loss(): Double? = metric(EncoderMetricKey.VELOCITY_LOSS)?.value

    /** JUnit 4 has no List overload with a delta, so check the running loss element by element. */
    private fun assertLosses(expected: List<Double>, analysis: EncoderAnalysis) {
        assertEquals(expected.size, analysis.repetitions.size)
        analysis.repetitions.forEachIndexed { index, repetition ->
            assertEquals("velocity loss of R${index + 1}", expected[index], repetition.loss()!!, 1e-9)
        }
    }

    /**
     * Handcrafted analysis with an explicit MCV sequence. [EncoderAnalyzer.removeRepetition] only
     * reuses these metrics, which makes the expected velocity loss exact instead of kinematic.
     */
    private fun mcvAnalysis(mcv: List<Double>): EncoderAnalysis = EncoderAnalysis(
        setup = EncoderSetup(EncoderExercise.SQUAT, 100.0),
        timingDecision = VideoTimingDecision(VideoTimingMode.REAL_TIME),
        calibration = calibration,
        samples = listOf(
            EncoderSample(
                ordinal = 0,
                frameIndex = 0,
                sourcePtsUs = 0L,
                physicalTimeUs = 0L,
                rawPixelPoint = ImagePoint(0.0, 0.0),
                rawMetricPoint = MetricPoint(0.0, 0.0),
                smoothedMetricPoint = MetricPoint(0.0, 0.0),
                velocityXMps = 0.0,
                velocityYMps = 0.5,
                confidence = 0.9,
                trackingStatus = TrackingStatus.TRACKING,
                observationKind = ObservationKind.MEASURED,
                fitResidualM = 0.001,
                gapBeforeUs = null,
            ),
        ),
        repetitions = mcv.mapIndexed { index, value ->
            EncoderRepetition(
                ordinal = index,
                startSample = 0,
                endSample = 0,
                eccentricPhase = MovementPhase(MovementDirection.DOWN, 0, 0),
                concentricPhase = MovementPhase(MovementDirection.UP, 0, 0),
                quality = RepetitionQuality.VALID,
                reasons = emptySet(),
                metrics = listOf(
                    EncoderMetric(EncoderMetricKey.MCV, value, EncoderMetricUnit.METER_PER_SECOND, MetricValidity.VALID),
                    EncoderMetric(EncoderMetricKey.ROM, 0.4, EncoderMetricUnit.METER, MetricValidity.VALID),
                ),
            )
        },
        effectiveFps = 120.0,
        smoothingWindowSamples = 3,
        velocityEnterMps = null,
        velocityExitMps = null,
        warnings = emptyList(),
    )

    private fun MutableList<Double>.motion(seconds: Double, from: Double, to: Double) {
        val count = (seconds * 120).toInt()
        repeat(count) { index ->
            val progress = (index + 1.0) / count
            val eased = (1.0 - cos(Math.PI * progress)) / 2.0
            add(from + (to - from) * eased)
        }
    }

    private fun tracking(q: List<Double>, fps: Int): List<TrackingFrameResult> {
        val dt = 1_000_000L / fps
        return q.mapIndexed { index, verticalMeters ->
            val point = ImagePoint(500.0, 500.0 - verticalMeters / calibration.metersPerPixel)
            TrackingFrameResult(
                frameIndex = index,
                result = TrackingResult(
                    sample = TrackingSample(index * dt, point, 1.0, TrackingStatus.TRACKING),
                    region = ImageRegion(point, 20.0, 20.0),
                    featurePoints = listOf(point),
                    diagnostics = TrackingDiagnostics(10, 10, 10, 0.1, 0.8),
                ),
            )
        }
    }
}

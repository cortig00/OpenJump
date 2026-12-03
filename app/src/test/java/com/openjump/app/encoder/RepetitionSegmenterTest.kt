package com.openjump.app.encoder

import com.openjump.app.tracking.ImagePoint
import com.openjump.app.tracking.TrackingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RepetitionSegmenterTest {
    @Test
    fun `explicit stationary intervals and stall do not invent extra reps`() {
        val samples = mutableListOf<EncoderSample>()
        var position = 0.0
        fun append(count: Int, velocity: Double) {
            repeat(count) {
                position += velocity / 120.0
                val ordinal = samples.size
                samples += EncoderSample(
                    ordinal = ordinal,
                    frameIndex = ordinal,
                    sourcePtsUs = ordinal * 8_333L,
                    physicalTimeUs = ordinal * 8_333L,
                    rawPixelPoint = ImagePoint(0.0, 0.0),
                    rawMetricPoint = MetricPoint(0.0, position),
                    smoothedMetricPoint = MetricPoint(0.0, position),
                    velocityXMps = 0.0,
                    velocityYMps = velocity,
                    confidence = 1.0,
                    trackingStatus = TrackingStatus.TRACKING,
                    observationKind = ObservationKind.MEASURED,
                    fitResidualM = 0.0,
                    gapBeforeUs = if (ordinal == 0) null else 8_333L,
                )
            }
        }
        append(40, 0.0)
        append(35, 0.8)
        append(12, 0.0) // stall breve dentro del ascenso
        append(35, 0.8)
        append(40, 0.0)
        append(70, -0.8)
        append(40, 0.0)

        val result = RepetitionSegmenter.segment(
            EncoderExercise.DEADLIFT,
            samples,
            EncoderAnalysisConfig(),
        )

        assertEquals(1, result.repetitions.size)
        assertTrue(result.stationaryIntervals.size >= 2)
        assertTrue(result.repetitions.single().second.startSample < result.repetitions.single().first.startSample)
    }

    @Test
    fun `continuous multi-rep set without pauses still detects fatigued slow reps`() {
        // Simulate 10 continuous bench press reps with zero pause between reps where concentric
        // velocity fatigues from 0.65 m/s down to 0.18 m/s (realistic failure set).
        val samples = mutableListOf<EncoderSample>()
        var position = 0.35
        val dt = 1.0 / 60.0
        var idx = 0
        fun addPhase(durationSec: Double, displacementM: Double) {
            val steps = (durationSec * 60.0).toInt().coerceAtLeast(1)
            for (s in 0 until steps) {
                val u = (s + 0.5) / steps
                val v = (kotlin.math.PI / 2.0) * (displacementM / durationSec) * kotlin.math.sin(kotlin.math.PI * u)
                position += v * dt
                samples += EncoderSample(
                    ordinal = idx,
                    frameIndex = idx,
                    sourcePtsUs = (idx * 16_667L),
                    physicalTimeUs = (idx * 16_667L),
                    rawPixelPoint = ImagePoint(0.0, 0.0),
                    rawMetricPoint = MetricPoint(0.0, position),
                    smoothedMetricPoint = MetricPoint(0.0, position),
                    velocityXMps = 0.0,
                    velocityYMps = v,
                    confidence = 1.0,
                    trackingStatus = TrackingStatus.TRACKING,
                    observationKind = ObservationKind.MEASURED,
                    fitResidualM = 0.0,
                    gapBeforeUs = if (idx == 0) null else 16_667L,
                )
                idx++
            }
        }
        val concentricDurations = listOf(0.55, 0.58, 0.62, 0.68, 0.75, 0.85, 1.00, 1.20, 1.50, 1.90)
        for (concDur in concentricDurations) {
            addPhase(durationSec = 0.70, displacementM = -0.35)
            addPhase(durationSec = concDur, displacementM = 0.35)
        }

        val result = RepetitionSegmenter.segment(
            EncoderExercise.BENCH_PRESS,
            samples,
            EncoderAnalysisConfig(),
        )

        assertTrue("vEnter (${result.velocityEnterMps}) must stay low on continuous sets", result.velocityEnterMps <= 0.10)
        assertEquals("All 10 reps including slow fatigued reps must be detected", 10, result.repetitions.size)
    }

    @Test
    fun `deadlift ignores bar slack and floor bounce and keeps final rep with partial descent`() {
        val samples = mutableListOf<EncoderSample>()
        var position = 0.0
        fun append(count: Int, velocity: Double) {
            repeat(count) {
                position += velocity / 120.0
                val ordinal = samples.size
                samples += EncoderSample(
                    ordinal = ordinal,
                    frameIndex = ordinal,
                    sourcePtsUs = ordinal * 8_333L,
                    physicalTimeUs = ordinal * 8_333L,
                    rawPixelPoint = ImagePoint(0.0, 0.0),
                    rawMetricPoint = MetricPoint(0.0, position),
                    smoothedMetricPoint = MetricPoint(0.0, position),
                    velocityXMps = 0.0,
                    velocityYMps = velocity,
                    confidence = 1.0,
                    trackingStatus = TrackingStatus.TRACKING,
                    observationKind = ObservationKind.MEASURED,
                    fitResidualM = 0.0,
                    gapBeforeUs = if (ordinal == 0) null else 8_333L,
                )
            }
        }
        // Small bar slack pull (5 cm up, 5 cm down) before rep 1
        append(30, 0.0)
        append(24, 0.25) // +0.05 m
        append(24, -0.25) // -0.05 m
        append(24, 0.0)
        // Rep 1: full lift (0.50 m) + descent + small 6 cm floor bounce
        append(60, 1.0)
        append(20, 0.0)
        append(60, -1.0)
        append(24, 0.30) // +0.06 m bounce
        append(24, -0.30) // -0.06 m settle
        append(30, 0.0)
        // Rep 2: full lift (0.50 m) + clip cuts off after partial 6 cm descent
        append(60, 1.0)
        append(20, 0.0)
        append(24, -0.30) // -0.06 m partial descent

        val result = RepetitionSegmenter.segment(
            EncoderExercise.DEADLIFT,
            samples,
            EncoderAnalysisConfig(),
        )

        assertEquals(2, result.repetitions.size)
        result.repetitions.forEach { (eccentric, concentric) ->
            assertTrue(concentric.startSample < eccentric.startSample)
        }
    }

    @Test
    fun `bench press keeps default config displacement threshold unchanged for DOWN-UP`() {
        val samples = mutableListOf<EncoderSample>()
        var position = 0.20
        fun append(count: Int, velocity: Double) {
            repeat(count) {
                position += velocity / 120.0
                val ordinal = samples.size
                samples += EncoderSample(
                    ordinal = ordinal,
                    frameIndex = ordinal,
                    sourcePtsUs = ordinal * 8_333L,
                    physicalTimeUs = ordinal * 8_333L,
                    rawPixelPoint = ImagePoint(0.0, 0.0),
                    rawMetricPoint = MetricPoint(0.0, position),
                    smoothedMetricPoint = MetricPoint(0.0, position),
                    velocityXMps = 0.0,
                    velocityYMps = velocity,
                    confidence = 1.0,
                    trackingStatus = TrackingStatus.TRACKING,
                    observationKind = ObservationKind.MEASURED,
                    fitResidualM = 0.0,
                    gapBeforeUs = if (ordinal == 0) null else 8_333L,
                )
            }
        }
        // Short 8 cm board-press rep: must still be detected for DOWN->UP (eccentricFirst = true).
        append(30, 0.0)
        append(32, -0.30) // -0.08 m
        append(20, 0.0)
        append(32, 0.30) // +0.08 m
        append(30, 0.0)

        val result = RepetitionSegmenter.segment(
            EncoderExercise.BENCH_PRESS,
            samples,
            EncoderAnalysisConfig(),
        )

        assertEquals(1, result.repetitions.size)
        assertTrue(result.repetitions.single().first.startSample < result.repetitions.single().second.startSample)
    }

    @Test
    fun `squat snatch absorbs catch dip, stand-up recovery, and bumper bounce into one repetition`() {
        val samples = mutableListOf<EncoderSample>()
        var position = 0.22
        fun append(count: Int, velocity: Double) {
            repeat(count) {
                position += velocity / 120.0
                val ordinal = samples.size
                samples += EncoderSample(
                    ordinal = ordinal,
                    frameIndex = ordinal,
                    sourcePtsUs = ordinal * 8_333L,
                    physicalTimeUs = ordinal * 8_333L,
                    rawPixelPoint = ImagePoint(0.0, 0.0),
                    rawMetricPoint = MetricPoint(0.0, position),
                    smoothedMetricPoint = MetricPoint(0.0, position),
                    velocityXMps = 0.0,
                    velocityYMps = velocity,
                    confidence = 1.0,
                    trackingStatus = TrackingStatus.TRACKING,
                    observationKind = ObservationKind.MEASURED,
                    fitResidualM = 0.0,
                    gapBeforeUs = if (ordinal == 0) null else 8_333L,
                )
            }
        }
        // Stationary on floor (0.22 m)
        append(36, 0.0)
        // UP1: Explosive Snatch pull (+1.13 m over 0.70 s, peak ~1.6 m/s) -> apex 1.35 m
        append(84, 1.61)
        // DOWN1: Deep Squat Snatch catch dip (-0.30 m over 0.25 s) -> 1.05 m
        append(30, -1.20)
        append(18, 0.0)
        // UP2: Overhead squat stand-up recovery (+0.65 m over 0.85 s, slower ~0.76 m/s) -> 1.70 m
        append(102, 0.76)
        append(30, 0.0)
        // DOWN2: Bar drop to floor (-1.48 m) -> 0.22 m
        append(60, -2.96)
        // Bumper plate bounce (+0.18 m, -0.18 m) -> must NOT count as a rep
        append(20, 1.08)
        append(20, -1.08)
        append(36, 0.0)

        val result = RepetitionSegmenter.segment(
            EncoderExercise.SNATCH,
            samples,
            EncoderAnalysisConfig(),
        )

        assertEquals(1, result.repetitions.size)
        val (eccentric, concentric) = result.repetitions.single()
        assertTrue(concentric.endSample < eccentric.startSample)
        // Concentric must capture the explosive pull (UP1), not the recovery stand-up (UP2).
        assertTrue(concentric.startSample in 30..45)
        assertTrue(concentric.endSample in 110..125)
    }

    @Test
    fun `power snatch with shallow catch dip keeps the real pull and does not drop it`() {
        val samples = mutableListOf<EncoderSample>()
        var position = 0.22
        fun append(count: Int, velocity: Double) {
            repeat(count) {
                position += velocity / 120.0
                val ordinal = samples.size
                samples += EncoderSample(
                    ordinal = ordinal,
                    frameIndex = ordinal,
                    sourcePtsUs = ordinal * 8_333L,
                    physicalTimeUs = ordinal * 8_333L,
                    rawPixelPoint = ImagePoint(0.0, 0.0),
                    rawMetricPoint = MetricPoint(0.0, position),
                    smoothedMetricPoint = MetricPoint(0.0, position),
                    velocityXMps = 0.0,
                    velocityYMps = velocity,
                    confidence = 1.0,
                    trackingStatus = TrackingStatus.TRACKING,
                    observationKind = ObservationKind.MEASURED,
                    fitResidualM = 0.0,
                    gapBeforeUs = if (ordinal == 0) null else 8_333L,
                )
            }
        }
        append(30, 0.0)
        // UP1: Explosive Power Snatch pull (+1.25 m)
        append(75, 2.00)
        // DOWN1: Shallow 9 cm catch dip (< 12 cm!)
        append(14, -0.77)
        // UP2: Short stand-up (+0.18 m)
        append(36, 0.60)
        append(24, 0.0)
        // DOWN2: Drop to floor
        append(60, -3.00)
        append(30, 0.0)

        val result = RepetitionSegmenter.segment(
            EncoderExercise.SNATCH,
            samples,
            EncoderAnalysisConfig(),
        )

        assertEquals(1, result.repetitions.size)
        val (eccentric, concentric) = result.repetitions.single()
        assertTrue(concentric.endSample < eccentric.startSample)
        // Must preserve UP1 (the actual Power Snatch pull, ending around sample 105).
        assertTrue(concentric.startSample in 25..40)
        assertTrue(concentric.endSample in 98..112)
    }

    @Test
    fun `hang power clean chained 4-rep set detects all four pulls cleanly`() {
        val samples = mutableListOf<EncoderSample>()
        var position = 0.85 // Starts standing holding bar at hip
        fun append(count: Int, velocity: Double) {
            repeat(count) {
                position += velocity / 120.0
                val ordinal = samples.size
                samples += EncoderSample(
                    ordinal = ordinal,
                    frameIndex = ordinal,
                    sourcePtsUs = ordinal * 8_333L,
                    physicalTimeUs = ordinal * 8_333L,
                    rawPixelPoint = ImagePoint(0.0, 0.0),
                    rawMetricPoint = MetricPoint(0.0, position),
                    smoothedMetricPoint = MetricPoint(0.0, position),
                    velocityXMps = 0.0,
                    velocityYMps = velocity,
                    confidence = 1.0,
                    trackingStatus = TrackingStatus.TRACKING,
                    observationKind = ObservationKind.MEASURED,
                    fitResidualM = 0.0,
                    gapBeforeUs = if (ordinal == 0) null else 8_333L,
                )
            }
        }
        append(30, 0.0)
        // Lower from hip to knees (0.85 -> 0.45 m)
        append(60, -0.80)
        repeat(4) { rep ->
            // Explosive Hang Clean pull (0.45 -> 1.45 m, +1.00 m)
            append(72, 1.67)
            // Catch dip on shoulders (-0.12 m)
            append(18, -0.80)
            // Small stand-up extension (+0.10 m)
            append(24, 0.50)
            append(24, 0.0)
            // Lower bar back to knees (or floor on final rep)
            if (rep < 3) {
                append(96, -1.22)
            } else {
                append(110, -1.32)
            }
            append(18, 0.0)
        }

        val result = RepetitionSegmenter.segment(
            EncoderExercise.CLEAN,
            samples,
            EncoderAnalysisConfig(),
        )

        assertEquals(4, result.repetitions.size)
        result.repetitions.forEach { (eccentric, concentric) ->
            assertTrue(concentric.endSample < eccentric.startSample)
        }
    }

    @Test
    fun `olympic pull merges brief scoop micro-dip into one continuous pull`() {
        val samples = mutableListOf<EncoderSample>()
        var position = 0.22
        fun append(count: Int, velocity: Double) {
            repeat(count) {
                position += velocity / 120.0
                val ordinal = samples.size
                samples += EncoderSample(
                    ordinal = ordinal,
                    frameIndex = ordinal,
                    sourcePtsUs = ordinal * 8_333L,
                    physicalTimeUs = ordinal * 8_333L,
                    rawPixelPoint = ImagePoint(0.0, 0.0),
                    rawMetricPoint = MetricPoint(0.0, position),
                    smoothedMetricPoint = MetricPoint(0.0, position),
                    velocityXMps = 0.0,
                    velocityYMps = velocity,
                    confidence = 1.0,
                    trackingStatus = TrackingStatus.TRACKING,
                    observationKind = ObservationKind.MEASURED,
                    fitResidualM = 0.0,
                    gapBeforeUs = if (ordinal == 0) null else 8_333L,
                )
            }
        }
        append(30, 0.0)
        // First pull (+0.45 m)
        append(48, 1.125)
        // Brief scoop micro-dip (-0.03 m over 75 ms)
        append(9, -0.40)
        // Explosive second pull (+0.75 m, higher apex!)
        append(48, 1.875)
        append(18, 0.0)
        // Drop to floor
        append(60, -2.40)
        append(30, 0.0)

        val result = RepetitionSegmenter.segment(
            EncoderExercise.SNATCH,
            samples,
            EncoderAnalysisConfig(),
        )

        assertEquals(1, result.repetitions.size)
        val (_, concentric) = result.repetitions.single()
        // Merged pull starts at first pull (~sample 30) and ends at second pull apex (~sample 135).
        assertTrue("Pull should start near first pull, was ${concentric.startSample}", concentric.startSample in 25..40)
        assertTrue("Pull should end near second pull apex, was ${concentric.endSample}", concentric.endSample in 125..142)
    }

    @Test
    fun `power clean brief catch dip and slow stand-up is not merged into the explosive pull`() {
        val samples = mutableListOf<EncoderSample>()
        var position = 0.45
        fun append(count: Int, velocity: Double) {
            repeat(count) {
                position += velocity / 120.0
                val ordinal = samples.size
                samples += EncoderSample(
                    ordinal = ordinal,
                    frameIndex = ordinal,
                    sourcePtsUs = ordinal * 8_333L,
                    physicalTimeUs = ordinal * 8_333L,
                    rawPixelPoint = ImagePoint(0.0, 0.0),
                    rawMetricPoint = MetricPoint(0.0, position),
                    smoothedMetricPoint = MetricPoint(0.0, position),
                    velocityXMps = 0.0,
                    velocityYMps = velocity,
                    confidence = 1.0,
                    trackingStatus = TrackingStatus.TRACKING,
                    observationKind = ObservationKind.MEASURED,
                    fitResidualM = 0.0,
                    gapBeforeUs = if (ordinal == 0) null else 8_333L,
                )
            }
        }
        append(24, 0.0)
        // Explosive Hang Power Clean pull (+0.72 m in 0.60 s, peakVy = 2.0 m/s)
        append(36, 0.60)
        append(36, 1.80)
        // Very brief high-catch dip (-0.02 m over 80 ms)
        append(10, -0.24)
        // Slow stand-up out of quarter-squat catch (+0.18 m at 0.50 m/s -> higher apex than pull!)
        append(44, 0.50)
        append(24, 0.0)
        // Return to hang
        append(96, -1.10)
        append(24, 0.0)

        val result = RepetitionSegmenter.segment(
            EncoderExercise.CLEAN,
            samples,
            EncoderAnalysisConfig(),
        )

        assertEquals(1, result.repetitions.size)
        val (_, concentric) = result.repetitions.single()
        // Must end at the pull apex (~sample 96), NOT include the slow stand-up (~sample 150).
        assertTrue("Pull must not absorb slow power-catch stand-up; endSample=${concentric.endSample}", concentric.endSample in 90..102)
    }

    @Test
    fun `hang full squat clean absorbs deep 53 percent catch drop and stand-up recovery`() {
        val samples = mutableListOf<EncoderSample>()
        var position = 0.25
        fun append(count: Int, velocity: Double) {
            repeat(count) {
                position += velocity / 120.0
                val ordinal = samples.size
                samples += EncoderSample(
                    ordinal = ordinal,
                    frameIndex = ordinal,
                    sourcePtsUs = ordinal * 8_333L,
                    physicalTimeUs = ordinal * 8_333L,
                    rawPixelPoint = ImagePoint(0.0, 0.0),
                    rawMetricPoint = MetricPoint(0.0, position),
                    smoothedMetricPoint = MetricPoint(0.0, position),
                    velocityXMps = 0.0,
                    velocityYMps = velocity,
                    confidence = 1.0,
                    trackingStatus = TrackingStatus.TRACKING,
                    observationKind = ObservationKind.MEASURED,
                    fitResidualM = 0.0,
                    gapBeforeUs = if (ordinal == 0) null else 8_333L,
                )
            }
        }
        append(30, 0.0)
        // Hang Squat Clean pull: 0.25 -> 0.97 m (+0.72 m in 0.70 s)
        append(84, 1.03)
        // Deep front-squat catch: drops 0.38 m (53% of pull ROM) in 0.50 s -> 0.59 m
        append(60, -0.76)
        // Stand-up recovery out of rock-bottom front squat: 0.59 -> 1.35 m (+0.76 m)
        append(120, 0.76)
        append(36, 0.0)
        // Drop bar back to floor
        append(60, -2.50)
        append(30, 0.0)

        val result = RepetitionSegmenter.segment(
            EncoderExercise.CLEAN,
            samples,
            EncoderAnalysisConfig(),
        )

        assertEquals("Deep squat catch + stand-up must be absorbed as 1 single Clean rep", 1, result.repetitions.size)
        val (_, concentric) = result.repetitions.single()
        assertTrue("Detected rep must be the pull (ending around sample 114), was ${concentric.endSample}", concentric.endSample in 106..120)
    }
}

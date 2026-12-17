package com.openjump.app.ui.encoder

import com.openjump.app.encoder.EncoderAnalysis
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.encoder.EncoderMetric
import com.openjump.app.encoder.EncoderMetricKey
import com.openjump.app.encoder.EncoderMetricUnit
import com.openjump.app.encoder.EncoderRepetition
import com.openjump.app.encoder.EncoderSample
import com.openjump.app.encoder.EncoderSetup
import com.openjump.app.encoder.MetricPoint
import com.openjump.app.encoder.MetricValidity
import com.openjump.app.encoder.MovementDirection
import com.openjump.app.encoder.MovementPhase
import com.openjump.app.encoder.ObservationKind
import com.openjump.app.encoder.RepetitionQuality
import com.openjump.app.encoder.VideoTimingDecision
import com.openjump.app.encoder.VideoTimingMode
import com.openjump.app.measurement.MetricCalibration
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.tracking.TrackingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EncoderSummaryInsightsTest {

    @Test
    fun `summarize computes mean mcv best peak rom loss and orientative rir on strength set`() {
        val reps = listOf(
            rep(ordinal = 0, mcv = 0.72, pv = 1.24, rom = 0.50, loss = 0.0, eccSec = 1.8, pauseSec = 0.2, concSec = 0.70),
            rep(ordinal = 1, mcv = 0.66, pv = 1.15, rom = 0.48, loss = 8.3, eccSec = 1.9, pauseSec = 0.2, concSec = 0.74),
            rep(ordinal = 2, mcv = 0.58, pv = 1.02, rom = 0.46, loss = 19.4, eccSec = 2.0, pauseSec = 0.25, concSec = 0.82),
        )
        val analysis = analysis(EncoderExercise.SQUAT, loadKg = 100.0, reps = reps)

        val insights = EncoderSummaryInsights.summarize(analysis)

        assertEquals(0.72, insights.bestMcvMps!!, 1e-6)
        assertEquals(0, insights.bestRepOrdinal)
        assertEquals((0.72 + 0.66 + 0.58) / 3.0, insights.meanMcvMps!!, 1e-6)
        assertEquals(0.72, insights.firstValidMcvMps!!, 1e-6)
        assertEquals(0.58, insights.lastValidMcvMps!!, 1e-6)
        assertEquals(1.24, insights.bestPeakVelocityMps!!, 1e-6)
        assertEquals(0.48, insights.meanRomM!!, 1e-6)
        assertEquals((0.70 + 0.74 + 0.82) / 3.0, insights.meanConcentricTimeSec!!, 1e-6)
        assertEquals(19.4, insights.setVelocityLossPercent!!, 1e-6)
        assertEquals(3, insights.validCount)
        assertEquals(0, insights.uncertainCount)
        assertEquals(0, insights.invalidCount)
        assertNotNull("Strength set with valid reps should expose orientative RIR", insights.rirEstimate)
    }

    @Test
    fun `summarize omits rir on olympic lifts and when no valid reps exist`() {
        val cleanAnalysis = analysis(
            exercise = EncoderExercise.CLEAN,
            loadKg = 80.0,
            reps = listOf(rep(ordinal = 0, mcv = 1.15, pv = 1.80, rom = 0.90, loss = 0.0)),
        )
        assertNull(EncoderSummaryInsights.summarize(cleanAnalysis).rirEstimate)

        val invalidOnly = analysis(
            exercise = EncoderExercise.BENCH_PRESS,
            loadKg = 60.0,
            reps = listOf(rep(ordinal = 0, mcv = 0.50, pv = 0.80, rom = 0.35, loss = 0.0, quality = RepetitionQuality.INVALID)),
        )
        val emptyInsights = EncoderSummaryInsights.summarize(invalidOnly)
        assertFalse(emptyInsights.hasValidRepetitions)
        assertNull(emptyInsights.bestMcvMps)
        assertNull(emptyInsights.meanMcvMps)
        assertNull(emptyInsights.rirEstimate)
    }

    @Test
    fun `velocity loss severity tiers match vbt thresholds`() {
        assertEquals(VelocityLossSeverity.LOW, classifyVelocityLoss(0.0))
        assertEquals(VelocityLossSeverity.LOW, classifyVelocityLoss(14.9))
        assertEquals(VelocityLossSeverity.MODERATE, classifyVelocityLoss(15.0))
        assertEquals(VelocityLossSeverity.MODERATE, classifyVelocityLoss(24.9))
        assertEquals(VelocityLossSeverity.HIGH, classifyVelocityLoss(25.0))
        assertEquals(VelocityLossSeverity.HIGH, classifyVelocityLoss(40.0))
    }

    @Test
    fun `tempo snapshot computes proportional phase fractions cleanly`() {
        val r = rep(ordinal = 0, mcv = 0.65, pv = 1.10, rom = 0.45, loss = 0.0, eccSec = 2.0, pauseSec = 0.5, concSec = 1.5)
        val tempo = EncoderSummaryInsights.tempoFor(r)

        assertTrue(tempo.hasAnyPhase)
        assertEquals(4.0, tempo.totalSec, 1e-6)
        assertEquals(0.5f, tempo.eccentricFraction, 1e-4f)
        assertEquals(0.125f, tempo.pauseFraction, 1e-4f)
        assertEquals(0.375f, tempo.concentricFraction, 1e-4f)
    }

    @Test
    fun `repVelocityLossPercent falls back to best mcv ratio and ignores invalid reps`() {
        val validWithoutStoredLoss = EncoderRepetition(
            ordinal = 1,
            startSample = 10,
            endSample = 20,
            eccentricPhase = MovementPhase(MovementDirection.DOWN, 10, 14),
            concentricPhase = MovementPhase(MovementDirection.UP, 15, 20),
            quality = RepetitionQuality.VALID,
            reasons = emptySet(),
            metrics = listOf(
                EncoderMetric(EncoderMetricKey.MCV, 0.60, EncoderMetricUnit.METER_PER_SECOND, MetricValidity.VALID),
            ),
        )
        assertEquals(20.0, EncoderSummaryInsights.repVelocityLossPercent(validWithoutStoredLoss, 0.75)!!, 1e-6)

        val invalidRep = validWithoutStoredLoss.copy(quality = RepetitionQuality.INVALID)
        assertNull(EncoderSummaryInsights.repVelocityLossPercent(invalidRep, 0.75))
    }

    @Test
    fun `phasedTrajectory splits eccentric and concentric phases and measures drift and plumb`() {
        val samples = listOf(
            sample(0, x = 0.00, y = 0.60),
            sample(1, x = 0.02, y = 0.40),
            sample(2, x = 0.04, y = 0.20),
            sample(3, x = 0.06, y = 0.00),
            sample(4, x = 0.05, y = 0.00),
            sample(5, x = 0.03, y = 0.25),
            sample(6, x = 0.01, y = 0.50),
            sample(7, x = -0.02, y = 0.65),
        )
        val r = rep(ordinal = 0, mcv = 0.70, pv = 1.15, rom = 0.65, loss = 0.0).copy(
            startSample = 0,
            endSample = 7,
            eccentricPhase = MovementPhase(MovementDirection.DOWN, 0, 3),
            concentricPhase = MovementPhase(MovementDirection.UP, 4, 7),
        )
        val metrics = EncoderSummaryInsights.phasedTrajectory(
            analysis = analysis(EncoderExercise.SQUAT, loadKg = 100.0, reps = listOf(r), samples = samples),
            repetition = r,
        )

        assertTrue(metrics.segments.any { it.phase == TrajectoryPhaseColor.ECCENTRIC })
        assertTrue(metrics.segments.any { it.phase == TrajectoryPhaseColor.CONCENTRIC })
        assertEquals(0.08, metrics.horizontalDriftM, 1e-6)
        assertEquals(0.65, metrics.verticalRangeM, 1e-6)
        assertEquals(0.00, metrics.referencePlumbX, 1e-6)
        assertEquals(MetricPoint(0.00, 0.60), metrics.startPoint)
        assertEquals(MetricPoint(-0.02, 0.65), metrics.endPoint)
    }

    @Test
    fun `choosePriorityBarLabelIndices preserves high priority bars and drops overlapping neighbors`() {
        val count = 10
        val widths = List(count) { 44 }
        // Total axis width 200px cannot fit 10 labels of 44px + 6px gap,
        // but selected (4), best (0), and last (9) must win over crowded neighbors.
        val priority = listOf(4, 0, 9, 1, 2, 3, 5, 6, 7, 8)
        val chosen = choosePriorityBarLabelIndices(
            count = count,
            measuredWidths = widths,
            axisWidth = 200f,
            gap = 6f,
            priorityOrder = priority,
        )

        assertTrue(4 in chosen)
        assertTrue(0 in chosen)
        assertTrue(9 in chosen)
        // Neighboring bar 3 overlaps with prioritized bar 4 in a 200px axis (20px slots).
        assertFalse(3 in chosen)
        assertFalse(5 in chosen)
    }

    private fun sample(index: Int, x: Double, y: Double): EncoderSample = EncoderSample(
        ordinal = index,
        frameIndex = index,
        sourcePtsUs = index * 16_667L,
        physicalTimeUs = index * 16_667L,
        rawPixelPoint = ImagePoint(x * 100.0, y * 100.0),
        rawMetricPoint = MetricPoint(x, y),
        smoothedMetricPoint = MetricPoint(x, y),
        velocityXMps = 0.0,
        velocityYMps = 0.0,
        confidence = 0.95,
        trackingStatus = TrackingStatus.TRACKING,
        observationKind = ObservationKind.MEASURED,
        fitResidualM = 0.0,
        gapBeforeUs = if (index == 0) null else 16_667L,
    )

    private fun rep(
        ordinal: Int,
        mcv: Double,
        pv: Double,
        rom: Double,
        loss: Double,
        eccSec: Double = 1.5,
        pauseSec: Double = 0.2,
        concSec: Double = 0.7,
        quality: RepetitionQuality = RepetitionQuality.VALID,
    ): EncoderRepetition = EncoderRepetition(
        ordinal = ordinal,
        startSample = ordinal * 10,
        endSample = ordinal * 10 + 9,
        eccentricPhase = MovementPhase(MovementDirection.DOWN, ordinal * 10, ordinal * 10 + 4),
        concentricPhase = MovementPhase(MovementDirection.UP, ordinal * 10 + 5, ordinal * 10 + 9),
        quality = quality,
        reasons = emptySet(),
        metrics = listOf(
            EncoderMetric(EncoderMetricKey.MCV, mcv, EncoderMetricUnit.METER_PER_SECOND, MetricValidity.VALID),
            EncoderMetric(EncoderMetricKey.PEAK_VELOCITY, pv, EncoderMetricUnit.METER_PER_SECOND, MetricValidity.VALID),
            EncoderMetric(EncoderMetricKey.ROM, rom, EncoderMetricUnit.METER, MetricValidity.VALID),
            EncoderMetric(EncoderMetricKey.CONCENTRIC_TIME, concSec, EncoderMetricUnit.SECOND, MetricValidity.VALID),
            EncoderMetric(EncoderMetricKey.ECCENTRIC_TIME, eccSec, EncoderMetricUnit.SECOND, MetricValidity.VALID),
            EncoderMetric(EncoderMetricKey.PAUSE_TIME, pauseSec, EncoderMetricUnit.SECOND, MetricValidity.VALID),
            EncoderMetric(EncoderMetricKey.VELOCITY_LOSS, loss, EncoderMetricUnit.PERCENT, MetricValidity.VALID),
        ),
    )

    private fun analysis(
        exercise: EncoderExercise,
        loadKg: Double,
        reps: List<EncoderRepetition>,
        samples: List<EncoderSample> = emptyList(),
    ): EncoderAnalysis = EncoderAnalysis(
        setup = EncoderSetup(exercise, loadKg),
        timingDecision = VideoTimingDecision(VideoTimingMode.REAL_TIME),
        calibration = MetricCalibration(
            frameIndex = 0,
            pointA = ImagePoint(0.0, 0.0),
            pointB = ImagePoint(0.0, 100.0),
            referenceLengthM = 0.45,
            metersPerPixel = 0.0045,
        ),
        samples = samples,
        repetitions = reps,
        effectiveFps = 60.0,
        smoothingWindowSamples = 5,
        velocityEnterMps = 0.04,
        velocityExitMps = 0.02,
        warnings = emptyList(),
    )
}

package com.openjump.app.encoder

import com.openjump.app.data.AthleteEncoderRecord
import com.openjump.app.encoder.MetricCalibrator
import com.openjump.app.tracking.ImagePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guard for the load-edit path of an encoder result: a load correction must reuse the already
 * analysed kinematics (no retracking/reanalysis) while instantly re-deriving power and the LVP 1RM.
 */
class EncoderResultLoadMetricsTest {

    @Test
    fun `load edit copies only the setup load and reuses samples and repetitions`() {
        val analysis = analysis(mcvValues = listOf(0.50, 0.60))

        val edited = EncoderResultLoadMetrics.withLoad(analysis, 100.0)

        assertEquals(100.0, edited.setup.loadKg, 0.0)
        assertEquals(EncoderExercise.SQUAT, edited.setup.exercise)
        // Same kinematic payload instances: no analysis, no re-segmentation, no metric rewrite.
        assertSame(analysis.samples, edited.samples)
        assertSame(analysis.repetitions, edited.repetitions)
        assertSame(analysis.calibration, edited.calibration)
        assertSame(analysis.timingDecision, edited.timingDecision)
        assertEquals(analysis.bestMcv, edited.bestMcv)
        assertEquals(analysis.repetitions.first().metrics, edited.repetitions.first().metrics)
        // An invalid or unchanged load is a no-op that returns the very same snapshot.
        assertSame(analysis, EncoderResultLoadMetrics.withLoad(analysis, 80.0))
        assertSame(analysis, EncoderResultLoadMetrics.withLoad(analysis, Double.NaN))
        assertSame(analysis, EncoderResultLoadMetrics.withLoad(analysis, -5.0))
    }

    @Test
    fun `power follows the declared load without touching the measured velocity`() {
        val analysis = analysis(mcvValues = listOf(0.50))

        val light = EncoderResultLoadMetrics.power(analysis, 20.0, bodyWeightKg = null)
        val heavy = EncoderResultLoadMetrics.power(EncoderResultLoadMetrics.withLoad(analysis, 40.0), 40.0, null)

        assertNotNull(light)
        assertNotNull(heavy)
        assertEquals(20.0 * LiveVbtMetrics.GRAVITY_MPS2 * 0.50, light!!.meanPowerWatts, 1e-9)
        assertEquals(heavy!!.meanPowerWatts, light.meanPowerWatts * 2.0, 1e-9)
    }

    @Test
    fun `no valid repetition or invalid load yields no power`() {
        assertNull(EncoderResultLoadMetrics.power(analysis(mcvValues = emptyList()), 60.0, null))
        assertNull(
            EncoderResultLoadMetrics.power(
                analysis(mcvValues = listOf(0.50), quality = RepetitionQuality.UNCERTAIN),
                60.0,
                null,
            ),
        )
        assertNull(EncoderResultLoadMetrics.power(analysis(mcvValues = listOf(0.50)), Double.NaN, null))
        assertNull(EncoderResultLoadMetrics.power(analysis(mcvValues = listOf(0.50)), -1.0, null))
        assertNull(EncoderResultLoadMetrics.power(analysis(mcvValues = listOf(0.50)), Double.POSITIVE_INFINITY, null))
    }

    @Test
    fun `extreme valid load never publishes non finite watts`() {
        val derived = EncoderResultLoadMetrics.estimate(
            analysis = analysis(mcvValues = listOf(0.50)),
            loadKg = 1e308,
            bodyWeightKg = null,
            athleteRecords = emptyList(),
        )

        assertNull(derived.power)
        assertFalse(derived.hasPower)
    }

    @Test
    fun `pull-up power uses body weight as part of the moved mass`() {
        val analysis = analysis(mcvValues = listOf(0.40), exercise = EncoderExercise.PULL_UP)

        val withBodyWeight = EncoderResultLoadMetrics.power(analysis, 10.0, bodyWeightKg = 70.0)
        val withoutBodyWeight = EncoderResultLoadMetrics.power(analysis, 10.0, bodyWeightKg = null)

        assertEquals(80.0 * LiveVbtMetrics.GRAVITY_MPS2 * 0.40, withBodyWeight!!.meanPowerWatts, 1e-9)
        assertEquals(10.0 * LiveVbtMetrics.GRAVITY_MPS2 * 0.40, withoutBodyWeight!!.meanPowerWatts, 1e-9)
    }

    @Test
    fun `estimated 1RM changes when the current set load changes`() {
        val records = listOf(
            record(sessionId = 1L, loadKg = 100.0, bestMcv = 0.55),
            record(sessionId = 2L, loadKg = 80.0, bestMcv = 0.70),
        )
        val analysis = analysis(mcvValues = listOf(0.85))
        val heavyAnalysis = analysis(mcvValues = listOf(0.60))

        val lightSet = EncoderResultLoadMetrics.estimate(analysis, 60.0, null, records)
        val heavySet = EncoderResultLoadMetrics.estimate(heavyAnalysis, 110.0, null, records)

        assertNotNull(lightSet.estimated1RmKg)
        assertNotNull(heavySet.estimated1RmKg)
        assertNotEquals(lightSet.estimated1RmKg!!, heavySet.estimated1RmKg!!, 1e-9)
        assertEquals(3, lightSet.lvpLoadCount)
        assertEquals(3, heavySet.lvpLoadCount)
    }

    @Test
    fun `a single distinct load yields no 1RM estimate`() {
        val derived = EncoderResultLoadMetrics.estimate(
            analysis = analysis(mcvValues = listOf(0.85)),
            loadKg = 60.0,
            bodyWeightKg = null,
            athleteRecords = emptyList(),
        )

        assertNull(derived.estimated1RmKg)
        assertEquals(1, derived.lvpLoadCount)
        assertNotNull(derived.power)
    }

    @Test
    fun `no valid rep yields no estimate even with athlete history`() {
        val records = listOf(
            record(sessionId = 1L, loadKg = 100.0, bestMcv = 0.55),
            record(sessionId = 2L, loadKg = 80.0, bestMcv = 0.70),
        )

        val derived = EncoderResultLoadMetrics.estimate(
            analysis = analysis(mcvValues = emptyList()),
            loadKg = 60.0,
            bodyWeightKg = null,
            athleteRecords = records,
        )

        assertNull(derived.power)
        assertNull(derived.estimated1RmKg)
        assertEquals(0, derived.lvpLoadCount)
    }

    @Test
    fun `saved row is replaced by stable id instead of duplicated while Room catches up`() {
        val stale = record(sessionId = 5L, loadKg = 60.0, bestMcv = 0.85)
        val other = record(sessionId = 2L, loadKg = 100.0, bestMcv = 0.55)
        val records = listOf(stale, other)

        val merged = EncoderResultLoadMetrics.mergeCurrentSet(
            records = records,
            exercise = EncoderExercise.SQUAT,
            loadKg = 90.0,
            bestMcvMps = 0.85,
            dateTime = 999L,
            sessionId = 5L,
        )

        assertEquals(2, merged.size)
        assertEquals(1, merged.count { it.sessionId == 5L })
        assertEquals(90.0, merged.first { it.sessionId == 5L }.loadKg, 0.0)
        assertFalse(merged.any { it.sessionId == 5L && it.loadKg == 60.0 })
    }

    @Test
    fun `unsaved current set is appended with the synthetic id and foreign exercises are filtered`() {
        val merged = EncoderResultLoadMetrics.mergeCurrentSet(
            records = listOf(
                record(sessionId = 1L, loadKg = 100.0, bestMcv = 0.55),
                AthleteEncoderRecord(
                    sessionId = 3L,
                    exercise = EncoderExercise.DEADLIFT.name,
                    loadKg = 120.0,
                    bestMcv = 0.45,
                    dateTime = 1L,
                ),
            ),
            exercise = EncoderExercise.SQUAT,
            loadKg = 60.0,
            bestMcvMps = 0.85,
            dateTime = 5L,
            sessionId = null,
        )

        assertEquals(2, merged.size)
        assertTrue(merged.any { it.sessionId == EncoderResultLoadMetrics.UNSAVED_SESSION_ID && it.loadKg == 60.0 })
        assertFalse(merged.any { it.exercise == EncoderExercise.DEADLIFT.name })
    }

    @Test
    fun `derived power and 1RM use only the retained repetitions after removal`() {
        val records = listOf(
            record(sessionId = 1L, loadKg = 120.0, bestMcv = 0.35),
            record(sessionId = 2L, loadKg = 80.0, bestMcv = 0.75),
        )
        val original = analysis(mcvValues = listOf(0.9, 0.6, 0.5, 0.4))
        val corrected = EncoderAnalyzer.removeRepetition(original, ordinal = 0)

        val before = EncoderResultLoadMetrics.estimate(original, 100.0, null, records, sessionId = 5L, dateTime = 7L)
        val after = EncoderResultLoadMetrics.estimate(corrected, 100.0, null, records, sessionId = 5L, dateTime = 7L)

        assertEquals(100.0 * LiveVbtMetrics.GRAVITY_MPS2 * 0.9, before.power!!.meanPowerWatts, 1e-9)
        assertEquals(100.0 * LiveVbtMetrics.GRAVITY_MPS2 * 0.6, after.power!!.meanPowerWatts, 1e-9)
        assertNotNull(after.estimated1RmKg)
        assertNotEquals(before.estimated1RmKg!!, after.estimated1RmKg!!, 1e-9)
        // Two athlete loads plus the current 100 kg set, which keeps its stable session id.
        assertEquals(3, after.lvpLoadCount)

        var empty = corrected
        while (empty.repetitions.isNotEmpty()) {
            empty = EncoderAnalyzer.removeRepetition(empty, empty.repetitions.first().ordinal)
        }
        val noValid = EncoderResultLoadMetrics.estimate(empty, 100.0, null, records, sessionId = 5L, dateTime = 7L)

        assertTrue(empty.repetitions.isEmpty())
        assertNull(empty.bestMcv)
        assertNull(empty.setVelocityLoss)
        assertNull(noValid.power)
        assertNull(noValid.estimated1RmKg)
        assertEquals(0, noValid.lvpLoadCount)
    }

    private fun record(sessionId: Long, loadKg: Double, bestMcv: Double) = AthleteEncoderRecord(
        sessionId = sessionId,
        exercise = EncoderExercise.SQUAT.name,
        loadKg = loadKg,
        bestMcv = bestMcv,
        dateTime = sessionId,
    )

    private fun analysis(
        mcvValues: List<Double>,
        quality: RepetitionQuality = RepetitionQuality.VALID,
        exercise: EncoderExercise = EncoderExercise.SQUAT,
    ): EncoderAnalysis = EncoderAnalysis(
        setup = EncoderSetup(exercise, 80.0),
        timingDecision = VideoTimingDecision(VideoTimingMode.REAL_TIME),
        calibration = MetricCalibrator.create(
            frameIndex = 0,
            pointA = ImagePoint(0.0, 0.0),
            pointB = ImagePoint(100.0, 0.0),
            referenceLengthM = 0.5,
        ),
        samples = emptyList(),
        repetitions = mcvValues.mapIndexed { index, mcv ->
            EncoderRepetition(
                ordinal = index,
                startSample = index,
                endSample = index + 1,
                eccentricPhase = MovementPhase(MovementDirection.DOWN, index, index),
                concentricPhase = MovementPhase(MovementDirection.UP, index + 1, index + 1),
                quality = quality,
                reasons = emptySet(),
                metrics = listOf(
                    EncoderMetric(
                        key = EncoderMetricKey.MCV,
                        value = mcv,
                        unit = EncoderMetricUnit.METER_PER_SECOND,
                        validity = MetricValidity.VALID,
                    ),
                ),
            )
        },
        effectiveFps = 120.0,
        smoothingWindowSamples = 3,
        velocityEnterMps = null,
        velocityExitMps = null,
        warnings = emptyList(),
    )
}

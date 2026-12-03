package com.openjump.app.encoder

import com.openjump.app.data.AthleteEncoderRecord
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoadVelocityProfileEngineTest {

    @Test
    fun exactLinearBenchPressProducesExact1RmAndUnitR2() {
        // Synthetic exact bench press line: v(L) = 1.37 - 0.01 * L
        // At MVT = 0.17 m/s -> 1RM = (0.17 - 1.37) / -0.01 = 120.0 kg
        val points = listOf(
            LvpLoadPoint(1L, 60.0, 60.0, 0.77, 1000L, 1),
            LvpLoadPoint(2L, 80.0, 80.0, 0.57, 2000L, 1),
            LvpLoadPoint(3L, 100.0, 100.0, 0.37, 3000L, 1),
        )

        val result = LoadVelocityProfileEngine.compute(EncoderExercise.BENCH_PRESS, points)
        assertTrue(result is LvpComputationResult.Valid)
        val valid = result as LvpComputationResult.Valid

        assertEquals(-0.01, valid.slopeMpsPerKg, 1e-9)
        assertEquals(1.37, valid.interceptV0Mps, 1e-9)
        assertEquals(120.0, valid.estimatedExternal1RmKg, 1e-6)
        assertEquals(120.0, valid.estimatedTotal1RmKg, 1e-6)
        assertEquals(1.0, valid.rSquared!!, 1e-9)
        assertEquals(0.0, valid.standardErrorMps!!, 1e-9)
        assertTrue("Clean 3-point curve should have no warnings, got ${valid.warnings}", valid.warnings.isEmpty())

        val zone80 = valid.zones.first { it.percent1Rm == 80 }
        assertEquals(96.0, zone80.externalLoadKg!!, 1e-6)
        assertEquals(0.41, zone80.targetVelocityMps, 1e-6)
    }

    @Test
    fun twoPointMethodWorksAndFlagsTwoPointsOnly() {
        val points = listOf(
            LvpLoadPoint(1L, 70.0, 70.0, 0.80, 1000L, 1),
            LvpLoadPoint(2L, 110.0, 110.0, 0.40, 2000L, 1),
        )
        // Squat MVT = 0.30 -> 1RM = 120 kg
        val valid = LoadVelocityProfileEngine.compute(EncoderExercise.SQUAT, points) as LvpComputationResult.Valid
        assertEquals(120.0, valid.estimatedExternal1RmKg, 1e-6)
        assertNull("R² is undefined/trivial for 2 points", valid.rSquared)
        assertNull(valid.standardErrorMps)
        assertTrue(LvpWarning.TWO_POINTS_ONLY in valid.warnings)
    }

    @Test
    fun pullUpComputesSystemMassZonesWhenBodyWeightIsAvailable() {
        val bodyWeight = 80.0
        val records = listOf(
            AthleteEncoderRecord(1L, EncoderExercise.PULL_UP.name, 0.0, 0.62, 1000L),
            AthleteEncoderRecord(2L, EncoderExercise.PULL_UP.name, 15.0, 0.38, 2000L),
            AthleteEncoderRecord(3L, EncoderExercise.PULL_UP.name, 20.0, 0.30, 3000L),
        )
        val points = LoadVelocityProfileEngine.aggregateByLoad(records, EncoderExercise.PULL_UP, bodyWeight)
        val valid = LoadVelocityProfileEngine.compute(
            exercise = EncoderExercise.PULL_UP,
            points = points,
            athleteBodyWeightKg = bodyWeight,
        ) as LvpComputationResult.Valid

        // Slope = -0.016 m/s per kg; MVT = 0.23 -> added 1RM = (0.23 - 0.62) / -0.016 = 24.375 kg; total = 104.375 kg
        assertEquals(24.375, valid.estimatedExternal1RmKg, 1e-6)
        assertEquals(104.375, valid.estimatedTotal1RmKg, 1e-6)
        assertEquals(80.0, valid.bodyWeightUsedKg!!, 0.0)
        assertFalse(LvpWarning.PULL_UP_MISSING_BODY_WEIGHT in valid.warnings)

        val zone80 = valid.zones.first { it.percent1Rm == 80 }
        assertEquals(104.375 * 0.80, zone80.effectiveLoadKg, 1e-6)
        assertEquals(104.375 * 0.80 - 80.0, zone80.externalLoadKg!!, 1e-6)

        val zone70 = valid.zones.first { it.percent1Rm == 70 }
        assertNull("70% of 104.375 kg is below 80 kg bodyweight", zone70.externalLoadKg)

        // Without body weight, flags warning cleanly
        val pointsNoBw = LoadVelocityProfileEngine.aggregateByLoad(records, EncoderExercise.PULL_UP, null)
        val noBwResult = LoadVelocityProfileEngine.compute(EncoderExercise.PULL_UP, pointsNoBw, athleteBodyWeightKg = null) as LvpComputationResult.Valid
        assertTrue(LvpWarning.PULL_UP_MISSING_BODY_WEIGHT in noBwResult.warnings)
    }

    @Test
    fun rejectsInsufficientPointsAndInvertedNonNegativeSlope() {
        val single = listOf(LvpLoadPoint(1L, 60.0, 60.0, 0.80, 1000L, 1))
        val resSingle = LoadVelocityProfileEngine.compute(EncoderExercise.BENCH_PRESS, single)
        assertEquals(LvpFailureReason.INSUFFICIENT_LOADS, (resSingle as LvpComputationResult.Unavailable).reason)

        // Heavier load moved FASTER -> non-negative slope rejected cleanly
        val inverted = listOf(
            LvpLoadPoint(1L, 60.0, 60.0, 0.50, 1000L, 1),
            LvpLoadPoint(2L, 80.0, 80.0, 0.70, 2000L, 1),
        )
        val resInverted = LoadVelocityProfileEngine.compute(EncoderExercise.BENCH_PRESS, inverted)
        assertEquals(LvpFailureReason.NON_NEGATIVE_SLOPE, (resInverted as LvpComputationResult.Unavailable).reason)
    }

    @Test
    fun flagsLowRSquaredAndNarrowSpreadAndWideExtrapolation() {
        // Noisy / low R² and narrow velocity range on light loads
        val noisy = listOf(
            LvpLoadPoint(1L, 40.0, 40.0, 0.90, 1000L, 1),
            LvpLoadPoint(2L, 50.0, 50.0, 0.94, 2000L, 1),
            LvpLoadPoint(3L, 60.0, 60.0, 0.85, 3000L, 1),
        )
        val valid = LoadVelocityProfileEngine.compute(EncoderExercise.BENCH_PRESS, noisy) as LvpComputationResult.Valid
        assertNotNull(valid.rSquared)
        assertTrue(LvpWarning.LOW_R_SQUARED in valid.warnings)
        assertTrue(LvpWarning.NARROW_VELOCITY_RANGE in valid.warnings)
        assertTrue(LvpWarning.WIDE_EXTRAPOLATION in valid.warnings)
    }

    @Test
    fun aggregatesFastestMcvPerLoadAndSelectsTightestValidWindow() {
        val now = ZonedDateTime.of(2026, 11, 27, 15, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
        val twoHoursAgo = now - 2L * 3_600_000L
        val fiveDaysAgo = now - 5L * 86_400_000L
        val twentyDaysAgo = now - 20L * 86_400_000L

        val records = listOf(
            AthleteEncoderRecord(1L, EncoderExercise.DEADLIFT.name, 100.0, 0.65, twoHoursAgo),
            AthleteEncoderRecord(2L, EncoderExercise.DEADLIFT.name, 100.0, 0.72, twoHoursAgo + 10_000L), // faster at same load
            AthleteEncoderRecord(3L, EncoderExercise.DEADLIFT.name, 140.0, 0.45, fiveDaysAgo),
            AthleteEncoderRecord(4L, EncoderExercise.DEADLIFT.name, 160.0, 0.30, twentyDaysAgo),
        )

        assertEquals(
            LvpTimeWindow.DAYS_7,
            LoadVelocityProfileEngine.bestDefaultWindow(records, EncoderExercise.DEADLIFT, now, ZoneOffset.UTC),
        )

        val filtered7d = LoadVelocityProfileEngine.filterByWindow(records, EncoderExercise.DEADLIFT, LvpTimeWindow.DAYS_7, now, ZoneOffset.UTC)
        val points = LoadVelocityProfileEngine.aggregateByLoad(filtered7d, EncoderExercise.DEADLIFT, null)
        assertEquals(2, points.size)
        assertEquals(0.72, points.first { it.externalLoadKg == 100.0 }.bestMcvMps, 0.0)
        assertEquals(2, points.first { it.externalLoadKg == 100.0 }.sessionCountAtLoad)
    }
}

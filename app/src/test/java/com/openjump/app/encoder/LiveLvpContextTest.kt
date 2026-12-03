package com.openjump.app.encoder

import com.openjump.app.data.AthleteEncoderRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class LiveLvpContextTest {

    private val nowMs = 1_760_000_000_000L
    private val zone = ZoneOffset.UTC

    // Bench Press linear profile: v(load) = 1.40 - 0.01 * load -> 60kg=0.80, 80kg=0.60, 100kg=0.40, 1RM=123kg
    private val historyRecords = listOf(
        AthleteEncoderRecord(1L, EncoderExercise.BENCH_PRESS.name, 60.0, 0.80, nowMs - 86_400_000L * 5),
        AthleteEncoderRecord(2L, EncoderExercise.BENCH_PRESS.name, 80.0, 0.60, nowMs - 86_400_000L * 3),
        AthleteEncoderRecord(3L, EncoderExercise.BENCH_PRESS.name, 100.0, 0.40, nowMs - 86_400_000L * 2),
    )

    @Test
    fun readinessComputesExpectedSpeedPercent1RmAndDayState() {
        val preSet = LiveLvpContext.evaluateReadiness(
            exercise = EncoderExercise.BENCH_PRESS,
            currentLoadKg = 80.0,
            firstRepMcvMps = null,
            savedRecords = historyRecords,
            nowMs = nowMs,
            zoneId = zone,
        )
        assertNotNull(preSet)
        assertEquals(0.60, preSet!!.expectedVelocityMps, 0.01)
        assertEquals(65, preSet.estimatedPercent1Rm) // 80 / 123 ≈ 65%
        assertNull(preSet.status)

        val fastDay = LiveLvpContext.evaluateReadiness(
            exercise = EncoderExercise.BENCH_PRESS,
            currentLoadKg = 80.0,
            firstRepMcvMps = 0.67,
            savedRecords = historyRecords,
            nowMs = nowMs,
            zoneId = zone,
        )
        assertEquals(LiveReadinessStatus.FAST, fastDay!!.status)
        assertEquals(0.07, fastDay.deltaMps!!, 0.01)

        val fatiguedDay = LiveLvpContext.evaluateReadiness(
            exercise = EncoderExercise.BENCH_PRESS,
            currentLoadKg = 80.0,
            firstRepMcvMps = 0.52,
            savedRecords = historyRecords,
            nowMs = nowMs,
            zoneId = zone,
        )
        assertEquals(LiveReadinessStatus.FATIGUED, fatiguedDay!!.status)
    }

    @Test
    fun todayLive1RmUpdatesImmediatelyWhenSecondDistinctLoadCompletes() {
        val todayOneLoad = listOf(
            AthleteEncoderRecord(10L, EncoderExercise.BENCH_PRESS.name, 60.0, 0.80, nowMs - 180_000L),
        )
        // Before second load: not enough loads today
        assertNull(
            LiveLvpContext.evaluateTodayLive1Rm(
                exercise = EncoderExercise.BENCH_PRESS,
                savedRecords = todayOneLoad,
                pendingLoadKg = null,
                pendingBestMcvMps = null,
                nowMs = nowMs,
                zoneId = zone,
            ),
        )
        // Pending second load (100 kg @ 0.40 m/s) -> instant live 1RM = 123.0 kg!
        val live = LiveLvpContext.evaluateTodayLive1Rm(
            exercise = EncoderExercise.BENCH_PRESS,
            savedRecords = todayOneLoad,
            pendingLoadKg = 100.0,
            pendingBestMcvMps = 0.40,
            nowMs = nowMs,
            zoneId = zone,
        )
        assertNotNull(live)
        assertEquals(2, live!!.loadCount)
        assertEquals(123.0, live.estimated1RmKg, 0.5)
    }

    @Test
    fun targetZoneCoachingCueClassifiesFastInZoneAndSlow() {
        assertEquals(LiveZoneCueKind.TOO_FAST_ADD_LOAD, LiveLvpContext.evaluateZoneCue(0.85, 0.55, 0.75))
        assertEquals(LiveZoneCueKind.IN_ZONE, LiveLvpContext.evaluateZoneCue(0.66, 0.55, 0.75))
        assertEquals(LiveZoneCueKind.TOO_SLOW_REDUCE_LOAD, LiveLvpContext.evaluateZoneCue(0.46, 0.55, 0.75))
        assertEquals(LiveZoneCueKind.NONE, LiveLvpContext.evaluateZoneCue(0.66, 0.55, null))
    }

    @Test
    fun summarizeTodaySetsOrdersChronologicallyAndComputesInterSetFatigue() {
        val mixed = listOf(
            // Yesterday -> ignored
            AthleteEncoderRecord(1L, EncoderExercise.BENCH_PRESS.name, 80.0, 0.70, nowMs - 86_400_000L),
            // Different exercise today -> ignored
            AthleteEncoderRecord(2L, EncoderExercise.SQUAT.name, 100.0, 0.65, nowMs - 600_000L),
            // Today Bench sets (out of order in input)
            AthleteEncoderRecord(4L, EncoderExercise.BENCH_PRESS.name, 80.0, 0.60, nowMs - 300_000L),
            AthleteEncoderRecord(3L, EncoderExercise.BENCH_PRESS.name, 60.0, 0.80, nowMs - 500_000L),
            AthleteEncoderRecord(5L, EncoderExercise.BENCH_PRESS.name, 80.0, 0.54, nowMs - 100_000L),
        )
        val summary = LiveLvpContext.summarizeTodaySets(
            exercise = EncoderExercise.BENCH_PRESS,
            savedRecords = mixed,
            currentLoadKg = 80.0,
            nowMs = nowMs,
            zoneId = zone,
        )
        assertEquals(3, summary.sets.size)
        assertEquals(1, summary.sets[0].setNumber)
        assertEquals(60.0, summary.sets[0].loadKg, 1e-6)
        assertNull(summary.sets[0].deltaVsFirstSameLoadPercent)

        assertEquals(2, summary.sets[1].setNumber)
        assertEquals(80.0, summary.sets[1].loadKg, 1e-6)
        assertNull(summary.sets[1].deltaVsFirstSameLoadPercent)

        assertEquals(3, summary.sets[2].setNumber)
        assertEquals(-10.0, summary.sets[2].deltaVsFirstSameLoadPercent!!, 0.05)
        assertEquals(-10.0, summary.interSetDeltaPercentAtCurrentLoad!!, 0.05)
    }
}

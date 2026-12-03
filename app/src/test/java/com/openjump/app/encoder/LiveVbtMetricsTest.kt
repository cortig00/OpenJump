package com.openjump.app.encoder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveVbtMetricsTest {

    @Test
    fun powerUsesEffectiveMassAndRespectsPeakAvailability() {
        // 100 kg @ 0.80 m/s -> 100 * 9.80665 * 0.80 ≈ 784.5 W
        val bench = LiveVbtMetrics.estimatePower(
            exercise = EncoderExercise.BENCH_PRESS,
            loadKg = 100.0,
            bodyWeightKg = 80.0,
            mcvMps = 0.80,
            peakVelocityMps = 1.15,
        )
        assertNotNull(bench)
        assertEquals(784.5, bench!!.meanPowerWatts, 1.0)
        assertEquals(1127.8, bench.peakPowerWatts!!, 1.0)

        // Pull-up includes bodyweight (80 kg BW + 20 kg added = 100 kg total)
        val pullUp = LiveVbtMetrics.estimatePower(
            exercise = EncoderExercise.PULL_UP,
            loadKg = 20.0,
            bodyWeightKg = 80.0,
            mcvMps = 0.60,
            peakVelocityMps = null,
        )
        assertNotNull(pullUp)
        assertEquals(588.4, pullUp!!.meanPowerWatts, 1.0)
        assertNull(pullUp.peakPowerWatts)

        // 0 kg barbell load -> honest null
        assertNull(
            LiveVbtMetrics.estimatePower(
                exercise = EncoderExercise.SQUAT,
                loadKg = 0.0,
                bodyWeightKg = 75.0,
                mcvMps = 0.90,
                peakVelocityMps = null,
            ),
        )
    }

    @Test
    fun rirEstimatesZeroNearMvtModerateInWorkingZoneAndCapsAtFivePlus() {
        // Bench MVT = 0.17, step = 0.06 m/s
        val failure = LiveVbtMetrics.estimateRir(EncoderExercise.BENCH_PRESS, 0.18)!!
        assertEquals(0, failure.rirCount)
        assertFalse(failure.cappedPlus)

        val rir2 = LiveVbtMetrics.estimateRir(EncoderExercise.BENCH_PRESS, 0.29)!!
        assertEquals(2, rir2.rirCount)
        assertFalse(rir2.cappedPlus)

        val easy = LiveVbtMetrics.estimateRir(EncoderExercise.BENCH_PRESS, 0.80)!!
        assertEquals(5, easy.rirCount)
        assertTrue(easy.cappedPlus)
    }
}

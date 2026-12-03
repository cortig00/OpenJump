package com.openjump.app.ui.selector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackingProgressEstimateTest {
    @Test
    fun `no estimate without enough signal`() {
        assertNull(trackingRemainingMs(0f, 5_000L))
        assertNull(trackingRemainingMs(0.02f, 5_000L))
        assertNull(trackingRemainingMs(0.5f, 1_999L))
        assertNull(trackingRemainingMs(1f, 5_000L))
        assertNull(trackingRemainingMs(Float.NaN, 5_000L))
    }

    @Test
    fun `estimate follows observed throughput since the first frame`() {
        // Halfway after 10 s of actual tracking: about 10 s remain.
        assertEquals(10_000L, trackingRemainingMs(0.5f, 10_000L))
        // 90 % after 90 s of actual tracking: about 10 s remain.
        assertEquals(10_000L, trackingRemainingMs(0.9f, 90_000L))
    }

    @Test
    fun `eta estimator subtracts anchor frames accurately on constant throughput`() {
        val estimator = TrackingEtaEstimator()
        // First publish at frame 5 after 1_500 ms decoder spin-up: anchor only, no ETA yet.
        assertNull(estimator.update(processed = 5, total = 100, elapsedMs = 1_500L))
        // Still < 10 frames after anchor (5 frames) -> still estimating.
        assertNull(estimator.update(processed = 10, total = 100, elapsedMs = 2_000L))
        // Steady 100 ms/frame after anchor: at frame 15 (10 frames, 1_000 ms after anchor),
        // 85 frames remain -> exact 8_500 ms (the old formula under-reported ~5_666 ms).
        val eta = requireNotNull(estimator.update(processed = 15, total = 100, elapsedMs = 2_500L))
        assertEquals(8_500L, eta)
        // Continues smoothly at constant pace: at frame 55 (45 frames left) -> 4_500 ms.
        assertEquals(4_500L, requireNotNull(estimator.update(processed = 55, total = 100, elapsedMs = 6_500L)))
        // Terminal frame clears ETA.
        assertNull(estimator.update(processed = 100, total = 100, elapsedMs = 11_000L))
    }

    @Test
    fun `eta estimator adapts to thermal slowdown while damping single batch jitter`() {
        val estimator = TrackingEtaEstimator()
        // Establish steady 50 ms/frame baseline (anchor at 5, updates every 5 frames).
        assertNull(estimator.update(processed = 5, total = 200, elapsedMs = 500L))
        var t = 500L
        for (f in 10..40 step 5) {
            t += 250L
            estimator.update(processed = f, total = 200, elapsedMs = t)
        }
        val baseline = requireNotNull(estimator.update(processed = 45, total = 200, elapsedMs = t + 250L))
        t += 250L
        assertEquals(155 * 50L, baseline)

        // Single brief jitter batch (5 frames in 290 ms = 58 ms/frame, small <15% tick) does not bounce upward.
        val afterJitter = requireNotNull(estimator.update(processed = 50, total = 200, elapsedMs = t + 290L))
        t += 290L
        assertTrue("Minor jitter must not jump ETA upward: $afterJitter vs $baseline", afterJitter <= baseline)

        // Genuine sustained thermal slowdown (150 ms/frame for several batches) DOES raise ETA honestly.
        var slowed: Long? = null
        for (f in 55..85 step 5) {
            t += 750L
            slowed = estimator.update(processed = f, total = 200, elapsedMs = t)
        }
        assertNotNull(slowed)
        // 115 frames left at ~125-150 ms/frame -> must clearly exceed the old 50 ms/frame pace (5_750 ms).
        assertTrue("Sustained slowdown must raise ETA honestly, got $slowed", slowed!! > 10_000L)
    }
}

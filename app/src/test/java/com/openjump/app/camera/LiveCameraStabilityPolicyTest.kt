package com.openjump.app.camera

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveCameraStabilityPolicyTest {

    @Test
    fun singleFloorVibrationSpikeIsIgnoredWhileRealTripodBumpTriggersAndAutoClearsBanner() {
        val policy = LiveCameraStabilityPolicy(bannerHoldMs = 3_000L)

        // Single brief vibration spike (1 sample) should NOT false-alarm
        val singleSpike = policy.onGyroSample(0.60, 0.0, 0.0, nowMs = 1_000L)
        assertFalse(singleSpike.currentlyDisturbed)
        assertFalse(singleSpike.disturbedDuringSet)

        // Back to calm resets streak
        policy.onGyroSample(0.02, 0.01, 0.0, nowMs = 1_020L)

        // Sustained bump (2+ consecutive samples > 0.45 rad/s) triggers alert + sticky set flag
        policy.onGyroSample(0.55, 0.10, 0.0, nowMs = 2_000L)
        val bumped = policy.onGyroSample(0.70, 0.15, 0.0, nowMs = 2_020L)
        assertTrue(bumped.currentlyDisturbed)
        assertTrue(bumped.disturbedDuringSet)

        // After 3.5s of stillness, active banner auto-clears while sticky set warning remains
        val settled = policy.onGyroSample(0.01, 0.01, 0.01, nowMs = 5_600L)
        assertFalse(settled.currentlyDisturbed)
        assertTrue(settled.disturbedDuringSet)

        // Reset clears both
        policy.reset()
        val afterReset = policy.onGyroSample(0.0, 0.0, 0.0, nowMs = 6_000L)
        assertFalse(afterReset.currentlyDisturbed)
        assertFalse(afterReset.disturbedDuringSet)
    }
}

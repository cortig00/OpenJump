package com.openjump.app.ui.selector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoReviewControlsTest {
    @Test
    fun `jump hold starts with individual frames and accelerates without a speed discontinuity`() {
        for (fps in listOf(30.0, 60.0, 120.0, 240.0, 960.0, null, Double.NaN)) {
            val hold = JumpFrameRepeat(fps)
            var lastDelay = 95L
            for (elapsed in 0L..4000L step 10) {
                val pulse = hold.next(elapsed)
                if (elapsed <= 250) assertEquals(JumpFrameRepeat.Pulse(1, 95L), pulse)
                assertTrue(pulse.frames in 1..11)
                assertTrue(pulse.delayMs in 50L..lastDelay)
                assertTrue(lastDelay - pulse.delayMs <= 6L)
                lastDelay = pulse.delayMs
            }
        }
    }

    @Test
    fun `jump hold caps the sustained rate and resets fractional steps on a new press`() {
        for ((fps, expected) in listOf(30.0 to 25.5, 60.0 to 51.0, 120.0 to 102.0, 240.0 to 204.0,
            960.0 to 210.0, null to 25.5, Double.NaN to 25.5)) {
            val hold = JumpFrameRepeat(fps)
            val pulses = List(100) { hold.next(1500L + it * 50L) }
            val speed = pulses.sumOf { it.frames } * 1000.0 / pulses.sumOf { it.delayMs }
            assertEquals(expected, speed, 0.25)
            assertEquals(JumpFrameRepeat.Pulse(1, 95L), JumpFrameRepeat(fps).next(0))
        }
    }

    @Test
    fun `selector playback speed cycles cleanly between 1x, 0_5x, 0_25x, 0_1x, 2x and 4x`() {
        assertEquals(0.5f, nextSelectorPlaybackSpeed(1.0f), 0.001f)
        assertEquals(0.25f, nextSelectorPlaybackSpeed(0.5f), 0.001f)
        assertEquals(0.1f, nextSelectorPlaybackSpeed(0.25f), 0.001f)
        assertEquals(2.0f, nextSelectorPlaybackSpeed(0.1f), 0.001f)
        assertEquals(4.0f, nextSelectorPlaybackSpeed(2.0f), 0.001f)
        assertEquals(1.0f, nextSelectorPlaybackSpeed(4.0f), 0.001f)
        assertEquals("0.1×", formatSelectorPlaybackSpeed(0.1f))
        assertEquals("0.25×", formatSelectorPlaybackSpeed(0.25f))
        assertEquals("0.5×", formatSelectorPlaybackSpeed(0.5f))
        assertEquals("1×", formatSelectorPlaybackSpeed(1.0f))
        assertEquals("2×", formatSelectorPlaybackSpeed(2.0f))
        assertEquals("4×", formatSelectorPlaybackSpeed(4.0f))
        assertEquals(4.0f, selectorSpeedAtAngle(-68f), 0.001f)
        assertEquals(1.0f, selectorSpeedAtAngle(-14f), 0.001f)
        assertEquals(0.1f, selectorSpeedAtAngle(68f), 0.001f)
    }

    @Test
    fun `frame repeat accelerates after sustained hold`() {
        assertEquals(120L, frameRepeatDelayMs(0L))
        assertEquals(120L, frameRepeatDelayMs(799L))
        assertEquals(70L, frameRepeatDelayMs(800L))
        assertEquals(70L, frameRepeatDelayMs(1_999L))
        assertEquals(35L, frameRepeatDelayMs(2_000L))
        assertEquals(35L, frameRepeatDelayMs(10_000L))
    }

    @Test
    fun `adaptive frame step stays 1f briefly then scales with real video fps`() {
        // First 500 ms stays exact 1f regardless of capture FPS.
        assertEquals(1, adaptiveFrameStep(0L, 30.0))
        assertEquals(1, adaptiveFrameStep(499L, 240.0))

        // Mid hold (0.5–1.4 s): ~50 ms per pulse.
        assertEquals(2, adaptiveFrameStep(500L, 30.0))
        assertEquals(3, adaptiveFrameStep(500L, 60.0))
        assertEquals(6, adaptiveFrameStep(500L, 120.0))
        assertEquals(12, adaptiveFrameStep(500L, 240.0))

        // Sustained hold (>= 1.4 s): ~120 ms per pulse.
        assertEquals(4, adaptiveFrameStep(1_400L, 30.0))
        assertEquals(7, adaptiveFrameStep(1_400L, 60.0))
        assertEquals(14, adaptiveFrameStep(1_400L, 120.0))
        assertEquals(29, adaptiveFrameStep(1_400L, 240.0))

        // Missing or corrupt FPS falls back safely to 30 fps profile.
        assertEquals(2, adaptiveFrameStep(600L, null))
        assertEquals(4, adaptiveFrameStep(2_000L, Double.NaN))
    }
}

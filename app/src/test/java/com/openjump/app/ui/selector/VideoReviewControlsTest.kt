package com.openjump.app.ui.selector

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoReviewControlsTest {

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

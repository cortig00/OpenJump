package com.openjump.app.ui.selector

import com.openjump.app.tracking.ImagePoint
import com.openjump.app.tracking.TrackingDiagnostics
import com.openjump.app.tracking.TrackingFrameResult
import com.openjump.app.tracking.TrackingResult
import com.openjump.app.tracking.TrackingSample
import com.openjump.app.tracking.TrackingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectorTrackingLookupTest {

    @Test
    fun `binary search lookup matches exact frame and recent up-to-60 trail in chronological order`() {
        val results = List(100) { i ->
            val frameIdx = i * 2
            val isLost = i % 15 == 0 && i > 0
            TrackingFrameResult(
                frameIndex = frameIdx,
                result = TrackingResult(
                    sample = TrackingSample(
                        timestampUs = i * 16_667L,
                        point = if (isLost) null else ImagePoint(frameIdx.toDouble(), 100.0),
                        confidence = if (isLost) 0.0 else 0.9,
                        status = if (isLost) TrackingStatus.LOST else TrackingStatus.TRACKING,
                    ),
                    region = null,
                    featurePoints = emptyList(),
                    diagnostics = TrackingDiagnostics.EMPTY,
                ),
            )
        }

        assertNull(findTrackingAtFrame(results, null))
        assertNull(findTrackingAtFrame(results, 3))
        assertEquals(64, findTrackingAtFrame(results, 64)?.frameIndex)
        assertEquals(198, findTrackingAtFrame(results, 198)?.frameIndex)

        // i=75 (frameIdx=150) has isLost = true (point == null), so last valid point <= 150 is frame 148
        val recent = recentTrackingUpToFrame(results, 150, maxCount = 60)
        assertEquals(60, recent.size)
        assertEquals(148, recent.last().frameIndex)
        assertTrue(recent.all { it.frameIndex <= 150 && it.result.sample.point != null })
        assertTrue(recent.zipWithNext().all { (a, b) -> a.frameIndex < b.frameIndex })
        assertEquals(152, recentTrackingUpToFrame(results, 152, maxCount = 60).last().frameIndex)
        assertTrue(recentTrackingUpToFrame(results, null).isEmpty())
    }
}

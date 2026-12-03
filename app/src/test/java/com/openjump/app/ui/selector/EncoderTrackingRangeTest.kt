package com.openjump.app.ui.selector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EncoderTrackingRangeTest {

    private val times = longArrayOf(0L, 33_000L, 66_000L, 100_000L, 133_000L)

    @Test
    fun `default end is the last indexed frame and duration uses real PTS`() {
        val range = requireNotNull(resolveEncoderTrackingRange(2, null, times))
        assertEquals(2, range.startFrameIndex)
        assertEquals(4, range.endFrameIndex)
        assertEquals(4, range.lastFrameIndex)
        assertEquals(66_000L, range.startPtsUs)
        assertEquals(133_000L, range.endPtsUs)
        assertEquals(67_000L, range.durationUs)
        assertFalse(range.customEnd)
    }

    @Test
    fun `custom end is inclusive and replaces the default`() {
        val range = requireNotNull(resolveEncoderTrackingRange(1, 3, times))
        assertEquals(1, range.startFrameIndex)
        assertEquals(3, range.endFrameIndex)
        assertEquals(33_000L, range.startPtsUs)
        assertEquals(100_000L, range.endPtsUs)
        assertEquals(67_000L, range.durationUs)
        assertTrue(range.customEnd)
    }

    @Test
    fun `end at or before the seed falls back to the last frame`() {
        val atSeed = requireNotNull(resolveEncoderTrackingRange(2, 2, times))
        assertEquals(4, atSeed.endFrameIndex)
        assertFalse(atSeed.customEnd)
        val beforeSeed = requireNotNull(resolveEncoderTrackingRange(2, 0, times))
        assertEquals(4, beforeSeed.endFrameIndex)
        assertFalse(beforeSeed.customEnd)
    }

    @Test
    fun `end beyond the indexed video is not accepted`() {
        val range = requireNotNull(resolveEncoderTrackingRange(1, 99, times))
        assertEquals(4, range.endFrameIndex)
        assertFalse(range.customEnd)
    }

    @Test
    fun `no seed or a seed outside the index has no range`() {
        assertNull(resolveEncoderTrackingRange(null, null, times))
        assertNull(resolveEncoderTrackingRange(-1, null, times))
        assertNull(resolveEncoderTrackingRange(5, null, times))
        assertNull(resolveEncoderTrackingRange(0, null, LongArray(0)))
        assertNull(resolveEncoderTrackingRange(0, null, null))
    }

    @Test
    fun `a single indexed frame cannot produce an empty tracking run`() {
        assertNull(resolveEncoderTrackingRange(0, null, longArrayOf(0L)))
        assertNull(resolveEncoderTrackingRange(0, 0, longArrayOf(0L)))
    }

    @Test
    fun `end commit requires the settled canonical frame strictly after the seed`() {
        assertTrue(canCommit(
            rendered = 3, requested = 3, canMark = true, renderedPts = 100_000L, canonicalPts = 100_000L,
        ))
        // Seeking / not settled.
        assertFalse(canCommit(rendered = 3, requested = 2, canMark = true))
        assertFalse(canCommit(rendered = 3, requested = 3, canMark = false))
        // Stale rendered PTS for that frame.
        assertFalse(canCommit(rendered = 3, requested = 3, canMark = true, renderedPts = 99_000L))
        // Empty or out-of-index window.
        assertFalse(canCommit(rendered = 2, requested = 2, canMark = true, renderedPts = 66_000L))
        assertFalse(canCommit(rendered = 4, requested = 4, canMark = true, renderedPts = 133_000L, last = 3))
        // No seed, no render or not READY.
        assertFalse(canCommit(rendered = 3, requested = 3, canMark = true, seed = null))
        assertFalse(canCommit(rendered = null, requested = 3, canMark = true))
        assertFalse(canCommit(rendered = 3, requested = 3, canMark = true, ready = false))
    }

    @Test
    fun `pre calibration trim resolves full default and custom start or end bounds`() {
        val full = requireNotNull(resolvePreCalibrationTrimRange(EncoderTrimDraft(), times))
        assertEquals(0, full.startFrameIndex)
        assertEquals(4, full.endFrameIndex)
        assertFalse(full.customStart)
        assertFalse(full.customEnd)
        assertFalse(full.isTrimmed)
        assertEquals(133_000L, full.durationUs)

        val trimmed = requireNotNull(
            resolvePreCalibrationTrimRange(EncoderTrimDraft(startFrameIndex = 1, endFrameIndex = 3), times),
        )
        assertEquals(1, trimmed.startFrameIndex)
        assertEquals(3, trimmed.endFrameIndex)
        assertTrue(trimmed.customStart)
        assertTrue(trimmed.customEnd)
        assertTrue(trimmed.isTrimmed)
        assertEquals(67_000L, trimmed.durationUs)

        // Single-frame video has no pre-trim range.
        assertNull(resolvePreCalibrationTrimRange(EncoderTrimDraft(), longArrayOf(0L)))
        assertNull(resolvePreCalibrationTrimRange(EncoderTrimDraft(), null))
    }

    @Test
    fun `start reanchor commit requires a settled non-seed frame before the last frame`() {
        assertTrue(canCommitStart(rendered = 2, requested = 2, seed = 1, last = 4))
        assertTrue(canCommitStart(rendered = 0, requested = 0, seed = 2, last = 4))
        // Same as current seed -> disabled.
        assertFalse(canCommitStart(rendered = 1, requested = 1, seed = 1, last = 4))
        // Last frame leaves no frames to track -> disabled.
        assertFalse(canCommitStart(rendered = 4, requested = 4, seed = 1, last = 4))
        // Busy or seeking -> disabled.
        assertFalse(canCommitStart(rendered = 2, requested = 2, seed = 1, last = 4, busy = true))
        assertFalse(canCommitStart(rendered = 2, requested = 3, seed = 1, last = 4))
        assertFalse(canCommitStart(rendered = 2, requested = 2, seed = 1, last = 4, canMark = false))
    }

    @Test
    fun `auto relock plate consistency enforces confidence and diameter tolerance`() {
        assertTrue(isAutoRelockPlateConsistent(detectedDiameterPx = 120.0, referenceDiameterPx = 115.0, confidence = 0.72))
        assertTrue(isAutoRelockPlateConsistent(detectedDiameterPx = 150.0, referenceDiameterPx = 120.0, confidence = 0.45))
        // Too small / too large relative to calibrated diameter.
        assertFalse(isAutoRelockPlateConsistent(detectedDiameterPx = 60.0, referenceDiameterPx = 120.0, confidence = 0.90))
        assertFalse(isAutoRelockPlateConsistent(detectedDiameterPx = 200.0, referenceDiameterPx = 120.0, confidence = 0.90))
        // Confidence below floor.
        assertFalse(isAutoRelockPlateConsistent(detectedDiameterPx = 120.0, referenceDiameterPx = 120.0, confidence = 0.30))
        // No reference diameter still checks confidence and positive size.
        assertTrue(isAutoRelockPlateConsistent(detectedDiameterPx = 120.0, referenceDiameterPx = null, confidence = 0.55))
        assertFalse(isAutoRelockPlateConsistent(detectedDiameterPx = 0.0, referenceDiameterPx = null, confidence = 0.80))
    }

    private fun canCommitStart(
        rendered: Int?,
        requested: Int?,
        seed: Int? = 1,
        last: Int = 4,
        busy: Boolean = false,
        canMark: Boolean = true,
    ): Boolean = canCommitEncoderTrackingStart(
        readyPhase = true,
        busy = busy,
        seedFrameIndex = seed,
        renderedFrameIndex = rendered,
        requestedFrameIndex = requested,
        canMark = canMark,
        renderedPtsUs = 66_000L,
        canonicalPtsUs = 66_000L,
        lastFrameIndex = last,
    )

    private fun canCommit(
        rendered: Int?,
        requested: Int?,
        canMark: Boolean,
        renderedPts: Long? = 100_000L,
        canonicalPts: Long? = 100_000L,
        seed: Int? = 1,
        last: Int = 4,
        ready: Boolean = true,
    ): Boolean = canCommitEncoderTrackingEnd(
        readyPhase = ready,
        seedFrameIndex = seed,
        renderedFrameIndex = rendered,
        requestedFrameIndex = requested,
        canMark = canMark,
        renderedPtsUs = renderedPts,
        canonicalPtsUs = canonicalPts,
        lastFrameIndex = last,
    )
}

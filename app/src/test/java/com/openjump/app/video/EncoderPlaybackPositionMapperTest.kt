package com.openjump.app.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EncoderPlaybackPositionMapperTest {
    @Test
    fun `maps actual source position and duration without frame rate`() {
        assertEquals(0.25f, EncoderPlaybackPositionMapper.fraction(positionUs = 625L, durationUs = 2_500L), 0.0001f)
        assertEquals(625L, EncoderPlaybackPositionMapper.positionUs(fraction = 0.25f, durationUs = 2_500L))
    }

    @Test
    fun `normalizes a nonzero source PTS origin for Media3`() {
        assertEquals(250L, EncoderPlaybackPositionMapper.presentationPtsUs(1_250L, 1_000L))
        assertEquals(0L, EncoderPlaybackPositionMapper.presentationPtsUs(900L, 1_000L))
    }

    @Test
    fun `uses VFR PTS with nonzero origin and duration after last frame`() {
        val index = VideoFrameIndex(
            frameTimesUs = longArrayOf(100_000L, 150_000L, 275_000L),
            durationUs = 400_000L,
            width = 100,
            height = 100,
            rotationDegrees = 0,
            mimeType = "video/avc",
            nominalFrameRate = 30.0,
        )
        val samePtsDifferentFps = index.copy(nominalFrameRate = 120.0)
        assertEquals(300_000L, EncoderPlaybackPositionMapper.playbackDurationUs(index))
        assertEquals(0.5f, EncoderPlaybackPositionMapper.fraction(250_000L, index), 0.0001f)
        assertEquals(275_000L, EncoderPlaybackPositionMapper.sourcePtsForFraction(0.5f, index))
        assertEquals(
            EncoderPlaybackPositionMapper.sourcePtsForFraction(0.5f, index),
            EncoderPlaybackPositionMapper.sourcePtsForFraction(0.5f, samePtsDifferentFps),
        )
    }

    @Test
    fun `snaps fraction ties to the previous real PTS`() {
        val index = VideoFrameIndex(longArrayOf(100_000L, 150_000L, 275_000L), 325_000L, 100, 100, 0, "video/avc")
        // 212,500µs is exactly midway between 150,000 and 275,000.
        assertEquals(150_000L, EncoderPlaybackPositionMapper.sourcePtsForFraction(0.5f, index))
    }

    @Test
    fun `clamps slider values and handles unavailable duration`() {
        assertEquals(0f, EncoderPlaybackPositionMapper.fraction(positionUs = -1L, durationUs = 2_500L), 0f)
        assertEquals(1f, EncoderPlaybackPositionMapper.fraction(positionUs = 3_000L, durationUs = 2_500L), 0f)
        assertEquals(0L, EncoderPlaybackPositionMapper.positionUs(fraction = Float.NaN, durationUs = 2_500L))
        assertEquals(2_500L, EncoderPlaybackPositionMapper.positionUs(fraction = 2f, durationUs = 2_500L))
        assertEquals(0L, EncoderPlaybackPositionMapper.positionUs(fraction = 0.5f, durationUs = 0L))
    }

    @Test
    fun `scopes playback index and maps slider and repetition rail across trimmed window`() {
        val times = LongArray(100) { it * 10_000L } // 0..990ms (1.0s)
        val fullIndex = VideoFrameIndex(times, 1_000_000L, 1920, 1080, 0, "video/avc")

        val scoped = EncoderPlaybackPositionMapper.scopedPlaybackIndex(fullIndex, 30, 79)

        assertEquals(50, scoped.frameCount)
        assertEquals(300_000L, EncoderPlaybackPositionMapper.firstSourcePtsUs(scoped))
        assertEquals(500_000L, EncoderPlaybackPositionMapper.playbackDurationUs(scoped))
        assertEquals(0f, EncoderPlaybackPositionMapper.fraction(300_000L, scoped), 0.0001f)
        assertEquals(0.5f, EncoderPlaybackPositionMapper.fraction(550_000L, scoped), 0.0001f)
        assertEquals(300_000L, EncoderPlaybackPositionMapper.sourcePtsForFraction(0f, scoped))
        assertEquals(790_000L, EncoderPlaybackPositionMapper.sourcePtsForFraction(1f, scoped))

        val segments = listOf(
            EncoderRepetitionPlaybackSegment(ordinal = 0, startSourcePtsUs = 300_000L, endSourcePtsUs = 550_000L),
            EncoderRepetitionPlaybackSegment(ordinal = 1, startSourcePtsUs = 560_000L, endSourcePtsUs = 790_000L),
        )
        val geometry = encoderRepetitionRailGeometry(segments, scoped, railWidthPx = 200f)
        assertEquals(0f, geometry[0].startPx, 0.01f)
        assertEquals(100f, geometry[0].endPx, 0.01f)
        assertTrue(geometry[1].endPx > 190f)
    }

    @Test
    fun `returns source index unchanged when analysis spans full video or fewer than two frames`() {
        val times = LongArray(50) { it * 10_000L }
        val fullIndex = VideoFrameIndex(times, 500_000L, 1920, 1080, 0, "video/avc")

        assertSame(fullIndex, EncoderPlaybackPositionMapper.scopedPlaybackIndex(fullIndex, 0, 49))
        assertSame(fullIndex, EncoderPlaybackPositionMapper.scopedPlaybackIndex(fullIndex, 10, 10))
    }

    @Test
    fun `restarts from window start when rendered frame reaches window end or precedes start`() {
        assertFalse(EncoderPlaybackPositionMapper.shouldRestartFromWindowStart(null, 300_000L, 790_000L))
        assertFalse(EncoderPlaybackPositionMapper.shouldRestartFromWindowStart(300_000L, 300_000L, 790_000L))
        assertFalse(EncoderPlaybackPositionMapper.shouldRestartFromWindowStart(500_000L, 300_000L, 790_000L))
        assertTrue(EncoderPlaybackPositionMapper.shouldRestartFromWindowStart(790_000L, 300_000L, 790_000L))
        assertTrue(EncoderPlaybackPositionMapper.shouldRestartFromWindowStart(810_000L, 300_000L, 790_000L))
        assertTrue(EncoderPlaybackPositionMapper.shouldRestartFromWindowStart(250_000L, 300_000L, 790_000L))
    }
}

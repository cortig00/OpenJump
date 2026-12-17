package com.openjump.app.ui.selector

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JumpFitZoomPlaybackTest {
    @Test
    fun zoomReadyWhenPausedOnConfirmedFrame() {
        val state = FrameDisplayState(
            requestedIndex = 10,
            renderedIndex = 10,
            renderedPtsUs = 40_000L,
            mode = ViewerTransportMode.PAUSED,
        )
        assertTrue(isJumpFitZoomFrameReady(state))
    }

    @Test
    fun zoomStaysReadyWhilePlayingWithRenderedFrame() {
        val state = FrameDisplayState(
            requestedIndex = 12,
            renderedIndex = 12,
            renderedPtsUs = 48_000L,
            mode = ViewerTransportMode.PLAYING,
        )
        assertFalse(state.canMark)
        assertTrue(isJumpFitZoomFrameReady(state))
    }

    @Test
    fun zoomDisabledWhilePlayingWithoutRenderedFrameOrWhileSeeking() {
        val playingNoFrame = FrameDisplayState(
            requestedIndex = 0,
            renderedIndex = null,
            renderedPtsUs = null,
            mode = ViewerTransportMode.PLAYING,
        )
        val seeking = FrameDisplayState(
            requestedIndex = 20,
            renderedIndex = 12,
            renderedPtsUs = 48_000L,
            mode = ViewerTransportMode.SEEKING,
        )
        val scrubbing = FrameDisplayState(
            requestedIndex = 20,
            renderedIndex = 20,
            renderedPtsUs = 80_000L,
            mode = ViewerTransportMode.SCRUBBING,
        )
        assertFalse(isJumpFitZoomFrameReady(playingNoFrame))
        assertFalse(isJumpFitZoomFrameReady(seeking))
        assertFalse(isJumpFitZoomFrameReady(scrubbing))
    }
}

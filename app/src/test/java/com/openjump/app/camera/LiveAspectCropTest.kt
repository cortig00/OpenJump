package com.openjump.app.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveAspectCropTest {

    @Test
    fun portraitFrontCamera4x3AnalysisCropsSymmetricallyToMatch9x16Preview() {
        // Sensor 640x480 rotated 90 deg -> oriented 480x640 (3:4) vs Preview 720x1280 (9:16).
        // Must trim sensor height (which becomes oriented width) from 480 -> 360 symmetrically.
        val aligned = LiveAspectCrop.alignCropToAspect(
            cropLeft = 0,
            cropTop = 0,
            cropWidth = 640,
            cropHeight = 480,
            rotationDegrees = 90,
            previewOrientedWidth = 720,
            previewOrientedHeight = 1280,
        )
        assertEquals(0, aligned.left)
        assertEquals(60, aligned.top)
        assertEquals(640, aligned.width)
        assertEquals(360, aligned.height)
    }

    @Test
    fun landscape4x3AnalysisCropsHeightSymmetricallyToMatch16x9Preview() {
        val aligned = LiveAspectCrop.alignCropToAspect(
            cropLeft = 0,
            cropTop = 0,
            cropWidth = 640,
            cropHeight = 480,
            rotationDegrees = 0,
            previewOrientedWidth = 1280,
            previewOrientedHeight = 720,
        )
        assertEquals(0, aligned.left)
        assertEquals(60, aligned.top)
        assertEquals(640, aligned.width)
        assertEquals(360, aligned.height)
    }

    @Test
    fun matchingAspectLeavesCropUntouched() {
        val aligned = LiveAspectCrop.alignCropToAspect(
            cropLeft = 8,
            cropTop = 4,
            cropWidth = 640,
            cropHeight = 360,
            rotationDegrees = 90,
            previewOrientedWidth = 720,
            previewOrientedHeight = 1280,
        )
        assertEquals(AspectCropRect(8, 4, 640, 360), aligned)
    }
}

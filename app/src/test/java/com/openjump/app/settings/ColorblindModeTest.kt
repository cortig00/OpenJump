package com.openjump.app.settings

import com.openjump.app.tracking.TrackingStatus
import com.openjump.app.tracking.TrackingVisualStyle
import com.openjump.app.video.export.ColorblindDarkVideoHudPalette
import com.openjump.app.video.export.ColorblindLightVideoHudPalette
import com.openjump.app.video.export.DarkVideoHudPalette
import com.openjump.app.video.export.LightVideoHudPalette
import com.openjump.app.video.export.videoHudPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorblindModeTest {

    @Test
    fun `decodeColorblindMode defaults to false and accepts true`() {
        assertFalse(DisplayPreferencesCodec.decodeColorblindMode(null))
        assertFalse(DisplayPreferencesCodec.decodeColorblindMode("false"))
        assertFalse(DisplayPreferencesCodec.decodeColorblindMode("invalid"))
        assertTrue(DisplayPreferencesCodec.decodeColorblindMode("true"))
    }

    @Test
    fun `TrackingVisualStyle switches to distinct Okabe-Ito palette when colorblindSafe is enabled`() {
        val previous = TrackingVisualStyle.colorblindSafe
        try {
            TrackingVisualStyle.colorblindSafe = false
            assertEquals(TrackingVisualStyle.TRACKING_ARGB, TrackingVisualStyle.colorFor(TrackingStatus.TRACKING))
            assertEquals(TrackingVisualStyle.UNCERTAIN_ARGB, TrackingVisualStyle.colorFor(TrackingStatus.UNCERTAIN))
            assertEquals(TrackingVisualStyle.LOST_ARGB, TrackingVisualStyle.colorFor(TrackingStatus.LOST))

            TrackingVisualStyle.colorblindSafe = true
            val cbTrack = TrackingVisualStyle.colorFor(TrackingStatus.TRACKING)
            val cbUncertain = TrackingVisualStyle.colorFor(TrackingStatus.UNCERTAIN)
            val cbLost = TrackingVisualStyle.colorFor(TrackingStatus.LOST)
            assertEquals(TrackingVisualStyle.COLORBLIND_TRACKING_ARGB, cbTrack)
            assertEquals(TrackingVisualStyle.COLORBLIND_UNCERTAIN_ARGB, cbUncertain)
            assertEquals(TrackingVisualStyle.COLORBLIND_LOST_ARGB, cbLost)
            assertEquals(3, setOf(cbTrack, cbUncertain, cbLost).size)
            assertNotEquals(TrackingVisualStyle.TRACKING_ARGB, cbTrack)
            assertNotEquals(TrackingVisualStyle.LOST_ARGB, cbLost)
        } finally {
            TrackingVisualStyle.colorblindSafe = previous
        }
    }

    @Test
    fun `videoHudPalette resolves Okabe-Ito palettes for dark and light themes`() {
        assertEquals(DarkVideoHudPalette, videoHudPalette(lightTheme = false, colorblindSafe = false))
        assertEquals(LightVideoHudPalette, videoHudPalette(lightTheme = true, colorblindSafe = false))
        assertEquals(ColorblindDarkVideoHudPalette, videoHudPalette(lightTheme = false, colorblindSafe = true))
        assertEquals(ColorblindLightVideoHudPalette, videoHudPalette(lightTheme = true, colorblindSafe = true))
        assertNotEquals(DarkVideoHudPalette.chartVelLine, ColorblindDarkVideoHudPalette.chartVelLine)
        assertNotEquals(LightVideoHudPalette.chartVelLine, ColorblindLightVideoHudPalette.chartVelLine)
    }
}

package com.openjump.app.ui.components

import androidx.compose.ui.graphics.Color
import com.openjump.app.ui.jumps.CMJ_APEX_MS
import com.openjump.app.ui.jumps.CMJ_CONTACT_MS
import com.openjump.app.ui.jumps.CMJ_START_MS
import com.openjump.app.ui.jumps.CMJ_TAKEOFF_MS
import com.openjump.app.ui.jumps.DROP_CONTACT_MS
import com.openjump.app.ui.jumps.DROP_LANDING_MS
import com.openjump.app.ui.jumps.LONG_JUMP_MS
import com.openjump.app.ui.jumps.LONG_LANDING_MS
import com.openjump.app.ui.jumps.REBOUND_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuidePlayerMarkerTest {
    private val markers = listOf(
        GuideMarker(
            id = "start",
            timeMs = CMJ_START_MS,
            shortLabel = "Inicio",
            calloutLabel = "Marca Inicio",
            hint = "Primer frame de movimiento",
            accent = Color.Cyan,
            windowStartMs = 460f,
            windowEndMs = 1150f,
        ),
        GuideMarker(
            id = "takeoff",
            timeMs = CMJ_TAKEOFF_MS,
            shortLabel = "Despegue",
            calloutLabel = "Marca Despegue",
            hint = "Primer frame sin contacto",
            accent = Color.Green,
            windowStartMs = 2160f,
            windowEndMs = 2820f,
        ),
        GuideMarker(
            id = "landing",
            timeMs = CMJ_CONTACT_MS,
            shortLabel = "Aterrizaje",
            calloutLabel = "Marca Aterrizaje",
            hint = "Primer frame de nuevo contacto",
            accent = Color.Yellow,
            windowStartMs = 3420f,
            windowEndMs = 4200f,
        ),
    )

    @Test
    fun activeMarkerIsNullAtStandingAndEndFrames() {
        assertNull(activeGuideMarker(markers, 0f))
        assertNull(activeGuideMarker(markers, 459f))
        assertNull(activeGuideMarker(markers, 1500f))
        assertNull(activeGuideMarker(markers, CMJ_APEX_MS))
        assertNull(activeGuideMarker(markers, 6000f))
    }

    @Test
    fun activeMarkerMatchesExactCmjKeyframes() {
        assertEquals("start", activeGuideMarker(markers, CMJ_START_MS)?.id)
        assertEquals("takeoff", activeGuideMarker(markers, CMJ_TAKEOFF_MS)?.id)
        assertEquals("landing", activeGuideMarker(markers, CMJ_CONTACT_MS)?.id)
    }

    @Test
    fun overlappingWindowsResolveToLatestStartedMarker() {
        val overlapping = listOf(
            GuideMarker("first", 1000f, "A", "A", "A", Color.Red, windowStartMs = 800f, windowEndMs = 1500f),
            GuideMarker("second", 1400f, "B", "B", "B", Color.Blue, windowStartMs = 1200f, windowEndMs = 1900f),
        )
        assertEquals("first", activeGuideMarker(overlapping, 1100f)?.id)
        assertEquals("second", activeGuideMarker(overlapping, 1300f)?.id)
    }

    @Test
    fun dropJumpMarkersResolveWithoutCollidingAcrossPhases() {
        val dropMarkers = listOf(
            GuideMarker("initial_contact", DROP_CONTACT_MS, "Contacto", "Contacto", "Contacto", Color.Cyan, 2100f, 2670f),
            GuideMarker("takeoff", REBOUND_MS, "Despegue", "Despegue", "Despegue", Color.Green, 2680f, 3320f),
            GuideMarker("landing", DROP_LANDING_MS, "Aterrizaje", "Aterrizaje", "Aterrizaje", Color.Yellow, 3740f, 4500f),
        )
        assertNull(activeGuideMarker(dropMarkers, 0f))
        assertEquals("initial_contact", activeGuideMarker(dropMarkers, DROP_CONTACT_MS)?.id)
        assertEquals("takeoff", activeGuideMarker(dropMarkers, REBOUND_MS)?.id)
        assertEquals("landing", activeGuideMarker(dropMarkers, DROP_LANDING_MS)?.id)
        assertNull(activeGuideMarker(dropMarkers, 6000f))
    }

    @Test
    fun horizontalMarkersMatchTakeoffAndLandingAndStayIdleAtEnds() {
        val horizontalMarkers = listOf(
            GuideMarker("takeoff", LONG_JUMP_MS, "Despegue", "Despegue", "Salida", Color.Green, 1940f, 2640f),
            GuideMarker("landing", LONG_LANDING_MS, "Aterrizaje", "Aterrizaje", "Talón", Color.Yellow, 3540f, 4400f),
        )
        assertNull(activeGuideMarker(horizontalMarkers, 0f))
        assertEquals("takeoff", activeGuideMarker(horizontalMarkers, LONG_JUMP_MS)?.id)
        assertEquals("landing", activeGuideMarker(horizontalMarkers, LONG_LANDING_MS)?.id)
        assertNull(activeGuideMarker(horizontalMarkers, 6000f))
    }
}

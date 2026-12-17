package com.openjump.app.ui.mobility

import com.openjump.app.angles.AngleAutoAxis
import com.openjump.app.angles.AngleMarker
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.ui.angles.AnglePlacementTemplate
import com.openjump.app.ui.angles.activeGuideMarkerForPlacement
import com.openjump.app.ui.angles.anglePlacementTemplateForMobility
import com.openjump.app.ui.angles.mobilityTestForAnglePlacementTemplate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class MobilityLandmarkGuideTest {

    @Test
    fun `template and mobility test mapping round-trips across all 17 exercises`() {
        for (test in MobilityTest.entries) {
            val template = anglePlacementTemplateForMobility(test)
            assertEquals(test, mobilityTestForAnglePlacementTemplate(template))
        }
        assertNull(mobilityTestForAnglePlacementTemplate(AnglePlacementTemplate.FREE))
        assertNull(mobilityTestForAnglePlacementTemplate(AnglePlacementTemplate.CERVICAL_FLEXION))
        assertNull(mobilityTestForAnglePlacementTemplate(AnglePlacementTemplate.CERVICAL_EXTENSION))
    }

    @Test
    fun `every mobility test exposes finite well-separated peak landmarks inside 600x330 viewport`() {
        for (test in MobilityTest.entries) {
            val coords = MobilityIllustration.peakLandmarks(test)
            val template = anglePlacementTemplateForMobility(test)
            assertEquals(template.autoAxis != AngleAutoAxis.NONE, coords.autoAxisA)

            for (pt in listOf(coords.a, coords.b, coords.c)) {
                assertTrue("${test.name} x out of bounds: ${pt.x}", pt.x.isFinite() && pt.x in 0f..600f)
                assertTrue("${test.name} y out of bounds: ${pt.y}", pt.y.isFinite() && pt.y in 0f..330f)
            }
            val ab = hypot((coords.a.x - coords.b.x).toDouble(), (coords.a.y - coords.b.y).toDouble())
            val bc = hypot((coords.c.x - coords.b.x).toDouble(), (coords.c.y - coords.b.y).toDouble())
            val ac = hypot((coords.a.x - coords.c.x).toDouble(), (coords.a.y - coords.c.y).toDouble())
            assertTrue("${test.name} AB too short: $ab", ab >= 18.0)
            assertTrue("${test.name} BC too short: $bc", bc >= 18.0)
            assertTrue("${test.name} AC too short: $ac", ac >= 18.0)
        }
    }

    @Test
    fun `active guide marker advances A-B-C on 3-tap tests and B-C on auto-axis tests`() {
        assertEquals(AngleMarker.A, activeGuideMarkerForPlacement(AnglePlacementTemplate.KNEE_FLEXION, 0))
        assertEquals(AngleMarker.B, activeGuideMarkerForPlacement(AnglePlacementTemplate.KNEE_FLEXION, 1))
        assertEquals(AngleMarker.C, activeGuideMarkerForPlacement(AnglePlacementTemplate.KNEE_FLEXION, 2))

        assertEquals(AngleMarker.B, activeGuideMarkerForPlacement(AnglePlacementTemplate.MODIFIED_THOMAS, 0))
        assertEquals(AngleMarker.C, activeGuideMarkerForPlacement(AnglePlacementTemplate.MODIFIED_THOMAS, 2))
        assertEquals(AngleMarker.B, activeGuideMarkerForPlacement(AnglePlacementTemplate.HIP_INTERNAL_ROTATION, 0))
        assertEquals(AngleMarker.C, activeGuideMarkerForPlacement(AnglePlacementTemplate.HIP_INTERNAL_ROTATION, 2))
    }
}

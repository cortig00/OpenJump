package com.openjump.app.ui.angles

import com.openjump.app.angles.AngleGeometry
import com.openjump.app.angles.AngleMarkers
import com.openjump.app.angles.AngleMeasurement
import com.openjump.app.angles.AnglePoint
import com.openjump.app.tracking.VideoPresentationGeometry
import com.openjump.app.ui.selector.CropViewportState
import org.junit.Assert.*
import org.junit.Test

class AngleReferencesTest {
    private val video = VideoPresentationGeometry(1201, 801)
    private val b = AnglePoint(600.0, 400.0)
    private val fit = angleWorkspaceMapper(video, 300, 600, CropViewportState())!!

    @Test fun freeAxesMeasureInclinationInEveryQuadrant() {
        for (x in listOf(-40, 40)) for (y in listOf(-30, 30)) {
            val a = AnglePoint(b.x + x, b.y + y)
            for (horizontal in listOf(true, false)) {
                val c = referenceEndpoint(fit, a, b, horizontal)!!
                val angle = AngleGeometry.measure(a, b, c) as AngleMeasurement.Measured
                assertEquals(if (horizontal) 36.869898 else 53.130102, angle.degrees, 0.00001)
            }
        }
    }

    @Test fun reusedRayKeepsItsDirectionAtZoomAndCannotLeaveTheCrop() {
        val zoom = angleWorkspaceMapper(video, 300, 600, CropViewportState(zoom = 4.0))!!
        val a = AnglePoint(530.0, 400.0)
        val ray = AngleMarkers(a, AnglePoint(10.0, 10.0), AnglePoint(70.0, 70.0))
        val c = referenceEndpoint(zoom, a, b, false, ray)!!
        assertEquals(135.0, (AngleGeometry.measure(a, b, c) as AngleMeasurement.Measured).degrees, 1e-8)
        assertTrue(c.x in 600.0..750.0)
        assertNull(referenceEndpoint(zoom, a, AnglePoint(0.0, 0.0), true))
        assertNull(referenceEndpoint(fit, a, a, false))
        assertNull(referenceEndpoint(fit, a, b, true, ray.copy(c = ray.b)))
    }
}

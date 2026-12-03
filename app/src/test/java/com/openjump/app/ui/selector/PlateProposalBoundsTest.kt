package com.openjump.app.ui.selector

import com.openjump.app.tracking.ImagePoint
import org.junit.Assert.*
import org.junit.Test

class PlateProposalBoundsTest {
    @Test fun `maximum circle never inverts center clamp bounds`() {
        val (center, diameter) = boundedPlateProposalGeometry(ImagePoint(0.0, 999.0), 1080.0, 1080, 1920)!!
        assertEquals(1079.0, diameter, 0.0)
        assertEquals(539.5, center.x, 0.0)
        assertTrue(center.y in diameter / 2.0..1919.0 - diameter / 2.0)
    }
    @Test fun `invalid geometry is rejected and minimum valid frame stays bounded`() {
        assertNull(boundedPlateProposalGeometry(ImagePoint(2.0, 2.0), 0.0, 100, 100))
        assertNull(boundedPlateProposalGeometry(ImagePoint(2.0, 2.0), Double.POSITIVE_INFINITY, 100, 100))
        assertNull(boundedPlateProposalGeometry(ImagePoint(2.0, 2.0), 1.0, 8, 8))
        assertEquals(ImagePoint(4.0, 4.0), boundedPlateProposalGeometry(ImagePoint(-1.0, 20.0), 1.0, 9, 9)!!.first)
    }

    @Test fun `small oblique rotated ellipse never throws inverted coerceIn bounds`() {
        val result = boundedPlateEllipseGeometry(
            center = ImagePoint(7.0, 7.0),
            requestedMajorAxisPx = 50.0,
            requestedMinorAxisPx = 22.5, // ratio = 0.45
            angleRadians = kotlin.math.PI / 2.0,
            width = 15,
            height = 15,
        )
        assertNotNull(result)
        val (center, major, minor) = result!!
        assertTrue(center.x in 0.0..14.0)
        assertTrue(center.y in 0.0..14.0)
        assertTrue(major >= 8.0)
        assertTrue(minor in 8.0..major)
    }

    @Test fun `rotated ellipse bounds clamp inside frame while preserving perspective ratio`() {
        // Vertical oblique yaw ellipse (major=200 vertical, minor=140 horizontal, ratio=0.7) near left edge
        val (center, major, minor) = boundedPlateEllipseGeometry(
            center = ImagePoint(10.0, 500.0),
            requestedMajorAxisPx = 200.0,
            requestedMinorAxisPx = 140.0,
            angleRadians = kotlin.math.PI / 2.0,
            width = 1000,
            height = 1000,
        )!!
        assertEquals(200.0, major, 1e-6)
        assertEquals(140.0, minor, 1e-6)
        // Horizontal half-extent is minor/2 = 70, NOT major/2 = 100!
        assertEquals(70.0, center.x, 1e-6)
        assertEquals(500.0, center.y, 1e-6)
    }

    @Test fun `ellipse angle normalization and soft axis snap work across quadrants`() {
        // Normalization keeps angles in (-PI/2, PI/2]
        assertEquals(0.0, normalizeEllipseAngleRadians(0.0), 1e-9)
        assertEquals(0.0, normalizeEllipseAngleRadians(kotlin.math.PI), 1e-9)
        assertEquals(kotlin.math.PI / 2.0, normalizeEllipseAngleRadians(-kotlin.math.PI / 2.0), 1e-9)
        assertEquals(-kotlin.math.PI / 4.0, normalizeEllipseAngleRadians(3.0 * kotlin.math.PI / 4.0), 1e-9)

        // Within 3.5 deg snaps cleanly to 0 or +PI/2; oblique 30 deg stays untouched
        assertEquals(0.0, snapPlateAngleRadians(Math.toRadians(2.5)), 1e-9)
        assertEquals(0.0, snapPlateAngleRadians(Math.toRadians(-3.0)), 1e-9)
        assertEquals(kotlin.math.PI / 2.0, snapPlateAngleRadians(Math.toRadians(87.5)), 1e-9)
        assertEquals(kotlin.math.PI / 2.0, snapPlateAngleRadians(Math.toRadians(-88.0)), 1e-9)
        val thirtyDeg = Math.toRadians(30.0)
        assertEquals(thirtyDeg, snapPlateAngleRadians(thirtyDeg), 1e-9)
    }

    @Test fun `normalizing swapped axes promotes longer axis to major and shifts angle by 90 degrees`() {
        val (major, minor, angle) = normalizePlateEllipseAxes(
            axis1DiameterPx = 100.0,
            axis2DiameterPx = 160.0,
            axis1AngleRadians = Math.toRadians(15.0),
        )
        assertEquals(160.0, major, 1e-9)
        assertEquals(100.0, minor, 1e-9)
        // 15 deg + 90 deg = 105 deg -> normalized to -75 deg
        assertEquals(Math.toRadians(-75.0), angle, 1e-9)
    }

    @Test fun `four boundary points fit axis aligned and tilted oblique ellipses via conjugate diameters`() {
        // 1. Axis-aligned oblique plate (vertical major=220, horizontal minor=130)
        val aligned = fitPlateEllipseFromBoundaryPoints(
            points = listOf(
                ImagePoint(500.0, 390.0),
                ImagePoint(500.0, 610.0),
                ImagePoint(435.0, 500.0),
                ImagePoint(565.0, 500.0),
            ),
            frameWidth = 1000,
            frameHeight = 1000,
        )!!
        assertEquals(500.0, aligned.center.x, 1e-4)
        assertEquals(500.0, aligned.center.y, 1e-4)
        assertEquals(220.0, aligned.majorAxisPx, 1e-4)
        assertEquals(130.0, aligned.minorAxisPx, 1e-4)
        assertEquals(kotlin.math.PI / 2.0, aligned.angleRadians, 1e-4)

        // 2. Rotated 35 deg oblique ellipse (major=240, minor=140) sampled at 4 conjugate rim points
        val cx = 520.0
        val cy = 480.0
        val a = 120.0
        val b = 70.0
        val theta = Math.toRadians(35.0)
        val c = kotlin.math.cos(theta)
        val s = kotlin.math.sin(theta)
        fun rimAt(t: Double): ImagePoint {
            val lx = a * kotlin.math.cos(t)
            val ly = b * kotlin.math.sin(t)
            return ImagePoint(cx + lx * c - ly * s, cy + lx * s + ly * c)
        }
        // Pass points in arbitrary shuffled order (0, 90, 180, 270 deg shifted by 20 deg)
        val tilted = fitPlateEllipseFromBoundaryPoints(
            points = listOf(
                rimAt(Math.toRadians(20.0)),
                rimAt(Math.toRadians(200.0)),
                rimAt(Math.toRadians(290.0)),
                rimAt(Math.toRadians(110.0)),
            ),
            frameWidth = 1200,
            frameHeight = 1200,
        )!!
        assertEquals(cx, tilted.center.x, 1e-3)
        assertEquals(cy, tilted.center.y, 1e-3)
        assertEquals(240.0, tilted.majorAxisPx, 1e-3)
        assertEquals(140.0, tilted.minorAxisPx, 1e-3)
        assertEquals(theta, tilted.angleRadians, 1e-3)

        // 3. 5+ boundary points use algebraic fit accurately
        val fivePt = fitPlateEllipseFromBoundaryPoints(
            points = (0 until 5).map { i -> rimAt(i * 2.0 * kotlin.math.PI / 5.0) },
            frameWidth = 1200,
            frameHeight = 1200,
        )!!
        assertEquals(cx, fivePt.center.x, 1e-2)
        assertEquals(cy, fivePt.center.y, 1e-2)
        assertEquals(240.0, fivePt.majorAxisPx, 1e-2)
        assertEquals(140.0, fivePt.minorAxisPx, 1e-2)
        assertEquals(theta, fivePt.angleRadians, 1e-2)

        // 4. Collinear / degenerate points are rejected cleanly
        val collinear = fitPlateEllipseFromBoundaryPoints(
            points = listOf(
                ImagePoint(100.0, 200.0),
                ImagePoint(200.0, 200.0),
                ImagePoint(300.0, 200.0),
                ImagePoint(400.0, 200.0),
            ),
            frameWidth = 1000,
            frameHeight = 1000,
        )
        assertNull(collinear)
    }
}

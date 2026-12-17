package com.openjump.app.angles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class AngleClinicalReadingTest {

    private fun triangleWithInterior(degrees: Double): AngleMarkers {
        val b = AnglePoint(200.0, 200.0)
        val a = AnglePoint(300.0, 200.0)
        val rad = Math.toRadians(degrees)
        val c = AnglePoint(200.0 + 100.0 * cos(rad), 200.0 - 100.0 * sin(rad))
        return AngleMarkers(a, b, c)
    }

    @Test
    fun `evaluates direct supplementary and 90-offset formulas across all realistic tests`() {
        // Shoulder flexion (direct): 160 -> 160
        val shoulder = AngleClinicalMath.evaluate(triangleWithInterior(160.0), 160.0, AngleReadingFormula.DIRECT)
        assertEquals(160.0, shoulder.displayDegrees, 1e-6)
        assertEquals(160.0, shoulder.mobilityValue, 1e-6)

        // Knee flexion / Hip flexion / Elbow flexion / AKE / Ely (supplementary 180 - theta)
        assertEquals(132.0, AngleClinicalMath.evaluate(triangleWithInterior(48.0), 48.0, AngleReadingFormula.SUPPLEMENTARY_180).mobilityValue, 1e-6)
        assertEquals(115.0, AngleClinicalMath.evaluate(triangleWithInterior(65.0), 65.0, AngleReadingFormula.SUPPLEMENTARY_180).mobilityValue, 1e-6)
        assertEquals(142.0, AngleClinicalMath.evaluate(triangleWithInterior(38.0), 38.0, AngleReadingFormula.SUPPLEMENTARY_180).mobilityValue, 1e-6)
        assertEquals(20.0, AngleClinicalMath.evaluate(triangleWithInterior(160.0), 160.0, AngleReadingFormula.SUPPLEMENTARY_180).mobilityValue, 1e-6)
        assertEquals(127.0, AngleClinicalMath.evaluate(triangleWithInterior(53.0), 53.0, AngleReadingFormula.SUPPLEMENTARY_180).mobilityValue, 1e-6)

        // Ankle plantarflexion (fixed C) & Hip abduction (fixed A) (excess over 90)
        assertEquals(46.0, AngleClinicalMath.evaluate(triangleWithInterior(136.0), 136.0, AngleReadingFormula.EXCESS_OVER_90_FROM_C).mobilityValue, 1e-6)
        assertEquals(0.0, AngleClinicalMath.evaluate(triangleWithInterior(82.0), 82.0, AngleReadingFormula.EXCESS_OVER_90_FROM_C).mobilityValue, 1e-6)
        assertEquals(46.0, AngleClinicalMath.evaluate(triangleWithInterior(136.0), 136.0, AngleReadingFormula.EXCESS_OVER_90).mobilityValue, 1e-6)
        assertEquals(34.0, AngleClinicalMath.evaluate(triangleWithInterior(124.0), 124.0, AngleReadingFormula.EXCESS_OVER_90).mobilityValue, 1e-6)
        assertEquals(0.0, AngleClinicalMath.evaluate(triangleWithInterior(82.0), 82.0, AngleReadingFormula.EXCESS_OVER_90).mobilityValue, 1e-6)

        // Ankle dorsiflexion (deficit below 90)
        assertEquals(30.0, AngleClinicalMath.evaluate(triangleWithInterior(60.0), 60.0, AngleReadingFormula.DEFICIT_BELOW_90).mobilityValue, 1e-6)
        assertEquals(0.0, AngleClinicalMath.evaluate(triangleWithInterior(95.0), 95.0, AngleReadingFormula.DEFICIT_BELOW_90).mobilityValue, 1e-6)
    }

    @Test
    fun `knee extension distinguishes flexion deficit from hyperextension in both left and right orientations`() {
        // Right-facing: hip left, ankle right
        val deficitRight = AngleMarkers(AnglePoint(100.0, 200.0), AnglePoint(200.0, 185.0), AnglePoint(300.0, 200.0))
        val rawDeficitR = (AngleGeometry.measure(deficitRight) as AngleMeasurement.Measured).degrees
        val resDeficitR = AngleClinicalMath.evaluate(deficitRight, rawDeficitR, AngleReadingFormula.KNEE_EXTENSION_SIGNED)
        assertEquals(AngleClinicalQualifier.NONE, resDeficitR.qualifier)
        assertTrue(resDeficitR.displayDegrees > 10.0)
        assertEquals(resDeficitR.displayDegrees, resDeficitR.mobilityValue, 1e-6)

        val hyperRight = AngleMarkers(AnglePoint(100.0, 200.0), AnglePoint(200.0, 215.0), AnglePoint(300.0, 200.0))
        val rawHyperR = (AngleGeometry.measure(hyperRight) as AngleMeasurement.Measured).degrees
        val resHyperR = AngleClinicalMath.evaluate(hyperRight, rawHyperR, AngleReadingFormula.KNEE_EXTENSION_SIGNED)
        assertEquals(AngleClinicalQualifier.HYPEREXTENSION, resHyperR.qualifier)
        assertTrue(resHyperR.displayDegrees < -10.0)
        assertEquals(0.0, resHyperR.mobilityValue, 1e-6)

        // Left-facing: hip right, ankle left
        val deficitLeft = AngleMarkers(AnglePoint(300.0, 200.0), AnglePoint(200.0, 185.0), AnglePoint(100.0, 200.0))
        val resDeficitL = AngleClinicalMath.evaluate(deficitLeft, rawDeficitR, AngleReadingFormula.KNEE_EXTENSION_SIGNED)
        assertEquals(AngleClinicalQualifier.NONE, resDeficitL.qualifier)
        assertEquals(resDeficitR.displayDegrees, resDeficitL.displayDegrees, 1e-6)

        val hyperLeft = AngleMarkers(AnglePoint(300.0, 200.0), AnglePoint(200.0, 215.0), AnglePoint(100.0, 200.0))
        val resHyperL = AngleClinicalMath.evaluate(hyperLeft, rawHyperR, AngleReadingFormula.KNEE_EXTENSION_SIGNED)
        assertEquals(AngleClinicalQualifier.HYPEREXTENSION, resHyperL.qualifier)
        assertEquals(resHyperR.displayDegrees, resHyperL.displayDegrees, 1e-6)
        assertEquals(0.0, resHyperL.mobilityValue, 1e-6)
    }

    @Test
    fun `modified thomas evaluates signed thigh elevation in both orientations and handles flipped horizontal A`() {
        val aboveRight = AngleMarkers(AnglePoint(400.0, 200.0), AnglePoint(200.0, 200.0), AnglePoint(300.0, 173.205))
        val rawAboveR = (AngleGeometry.measure(aboveRight) as AngleMeasurement.Measured).degrees
        val resAboveR = AngleClinicalMath.evaluate(aboveRight, rawAboveR, AngleReadingFormula.MODIFIED_THOMAS_SIGNED)
        assertEquals(AngleClinicalQualifier.ABOVE_HORIZONTAL, resAboveR.qualifier)
        assertEquals(15.0, resAboveR.displayDegrees, 0.05)
        assertEquals(15.0, resAboveR.mobilityValue, 0.05)

        val belowRight = AngleMarkers(AnglePoint(400.0, 200.0), AnglePoint(200.0, 200.0), AnglePoint(300.0, 217.633))
        val rawBelowR = (AngleGeometry.measure(belowRight) as AngleMeasurement.Measured).degrees
        val resBelowR = AngleClinicalMath.evaluate(belowRight, rawBelowR, AngleReadingFormula.MODIFIED_THOMAS_SIGNED)
        assertEquals(AngleClinicalQualifier.BELOW_HORIZONTAL, resBelowR.qualifier)
        assertEquals(-10.0, resBelowR.displayDegrees, 0.05)
        assertEquals(0.0, resBelowR.mobilityValue, 1e-6)

        val aboveLeft = AngleMarkers(AnglePoint(100.0, 200.0), AnglePoint(300.0, 200.0), AnglePoint(200.0, 173.205))
        val rawAboveL = (AngleGeometry.measure(aboveLeft) as AngleMeasurement.Measured).degrees
        val resAboveL = AngleClinicalMath.evaluate(aboveLeft, rawAboveL, AngleReadingFormula.MODIFIED_THOMAS_SIGNED)
        assertEquals(AngleClinicalQualifier.ABOVE_HORIZONTAL, resAboveL.qualifier)
        assertEquals(15.0, resAboveL.displayDegrees, 0.05)

        val belowLeft = AngleMarkers(AnglePoint(100.0, 200.0), AnglePoint(300.0, 200.0), AnglePoint(200.0, 217.633))
        val rawBelowL = (AngleGeometry.measure(belowLeft) as AngleMeasurement.Measured).degrees
        val resBelowL = AngleClinicalMath.evaluate(belowLeft, rawBelowL, AngleReadingFormula.MODIFIED_THOMAS_SIGNED)
        assertEquals(AngleClinicalQualifier.BELOW_HORIZONTAL, resBelowL.qualifier)
        assertEquals(-10.0, resBelowL.displayDegrees, 0.05)
        assertEquals(0.0, resBelowL.mobilityValue, 1e-6)

        // Even if A was placed toward the head instead of feet, magnitude must still be acute +15 (not 165)
        val flippedHeadA = AngleMarkers(AnglePoint(100.0, 200.0), AnglePoint(300.0, 200.0), AnglePoint(400.0, 173.205))
        val rawFlipped = (AngleGeometry.measure(flippedHeadA) as AngleMeasurement.Measured).degrees
        val resFlipped = AngleClinicalMath.evaluate(flippedHeadA, rawFlipped, AngleReadingFormula.MODIFIED_THOMAS_SIGNED)
        assertEquals(AngleClinicalQualifier.ABOVE_HORIZONTAL, resFlipped.qualifier)
        assertEquals(15.0, resFlipped.displayDegrees, 0.05)
        assertEquals(15.0, resFlipped.mobilityValue, 0.05)
    }

    @Test
    fun `auto axis placement aligns with vertical or horizontal and avoids coincident vertices near borders`() {
        val downB = AnglePoint(500.0, 300.0)
        val downA = requireNotNull(AngleClinicalMath.computeAutoAxisPoint(AngleAutoAxis.VERTICAL_DOWN, downB, AnglePoint(550.0, 420.0), 1080.0, 1920.0))
        assertEquals(downB.x, downA.x, 1e-6)
        assertTrue(downA.y > downB.y + 30.0)
        assertTrue(AngleClinicalMath.isAlignedWithAutoAxis(downA, downB, AngleAutoAxis.VERTICAL_DOWN))
        assertFalse(AngleClinicalMath.isAlignedWithAutoAxis(AnglePoint(downB.x + 20.0, downB.y + 100.0), downB, AngleAutoAxis.VERTICAL_DOWN))

        val upB = AnglePoint(400.0, 500.0)
        val upA = requireNotNull(AngleClinicalMath.computeAutoAxisPoint(AngleAutoAxis.VERTICAL_UP, upB, null, 1080.0, 1920.0))
        assertEquals(upB.x, upA.x, 1e-6)
        assertTrue(upA.y < upB.y - 30.0)
        assertTrue(AngleClinicalMath.isAlignedWithAutoAxis(upA, upB, AngleAutoAxis.VERTICAL_UP))

        val thomasB = AnglePoint(400.0, 600.0)
        val thomasCLeft = AnglePoint(260.0, 620.0)
        val thomasA = requireNotNull(AngleClinicalMath.computeAutoAxisPoint(AngleAutoAxis.HORIZONTAL_TOWARD_C, thomasB, thomasCLeft, 1080.0, 1920.0))
        assertEquals(thomasB.y, thomasA.y, 1e-6)
        assertTrue(thomasA.x < thomasB.x - 30.0)
        assertTrue(AngleClinicalMath.isAlignedWithAutoAxis(thomasA, thomasB, AngleAutoAxis.HORIZONTAL_TOWARD_C))

        // Border clamping still guarantees A != B
        val nearBottom = AnglePoint(500.0, 1915.0)
        val nearBottomA = AngleClinicalMath.computeAutoAxisPoint(AngleAutoAxis.VERTICAL_DOWN, nearBottom, null, 1080.0, 1920.0)
        assertNotNull(nearBottomA)
        assertNotEquals(nearBottom, nearBottomA)
        assertTrue(hypot(nearBottomA!!.x - nearBottom.x, nearBottomA.y - nearBottom.y) >= 24.0)
    }
}

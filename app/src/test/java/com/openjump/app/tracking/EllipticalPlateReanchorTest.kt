package com.openjump.app.tracking

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EllipticalPlateReanchorTest {

    @Test
    fun `learns oblique yaw ellipse signature and recovers subpixel center from offset`() {
        val target = PlateEllipseTarget(semiMajorPx = 42.0, semiMinorPx = 33.0, angleRadians = PI / 2.0)
        val frame = syntheticEllipseFrame(
            width = 240,
            height = 240,
            cx = 120.4,
            cy = 118.7,
            target = target,
        )
        val sig = EllipticalPlateReanchor.learnSignature(frame, ImagePoint(120.0, 119.0), target)
        assertNotNull("Expected oblique ellipse signature to be learned", sig)

        val estimate = EllipticalPlateReanchor.refineCenter(frame, ImagePoint(124.2, 115.2), requireNotNull(sig))
        assertNotNull("Expected oblique rim re-anchor to recover center", estimate)
        assertEquals(120.4, estimate!!.center.x, 0.4)
        assertEquals(118.7, estimate.center.y, 0.4)
        assertTrue("Expected well-conditioned 2D info matrix, got ${estimate.conditioningRatio}", estimate.conditioningRatio >= 0.40)
        assertTrue("Expected high rim support", estimate.supportFraction >= 0.80)
    }

    @Test
    fun `learns tilted oblique ellipse and recovers subpixel center`() {
        val target = PlateEllipseTarget(semiMajorPx = 44.0, semiMinorPx = 31.0, angleRadians = 0.62)
        val frame = syntheticEllipseFrame(
            width = 240,
            height = 240,
            cx = 118.3,
            cy = 122.6,
            target = target,
        )
        val sig = requireNotNull(EllipticalPlateReanchor.learnSignature(frame, ImagePoint(118.0, 123.0), target))
        val estimate = requireNotNull(EllipticalPlateReanchor.refineCenter(frame, ImagePoint(121.8, 119.1), sig))

        assertEquals(118.3, estimate.center.x, 0.45)
        assertEquals(122.6, estimate.center.y, 0.45)
    }

    @Test
    fun `unilateral rack occlusion fuses anisotropically without corrupting Y or diverging in X`() {
        val target = PlateEllipseTarget(semiMajorPx = 42.0, semiMinorPx = 34.0, angleRadians = PI / 2.0)
        val clean = syntheticEllipseFrame(240, 240, cx = 120.0, cy = 120.0, target = target)
        val sig = requireNotNull(EllipticalPlateReanchor.learnSignature(clean, ImagePoint(120.0, 120.0), target))

        // Occlude the entire right half (x >= 126) with a foreground rack upright/frame
        val occluded = syntheticEllipseFrame(
            width = 240,
            height = 240,
            cx = 121.2,
            cy = 116.3,
            target = target,
            occludeRightFromX = 126.0,
        )
        // KLT prediction has 2.4 px vertical drift and 0.6 px horizontal drift
        val kltPrediction = ImagePoint(121.8, 118.7)
        val estimate = requireNotNull(EllipticalPlateReanchor.refineCenter(occluded, kltPrediction, sig))
        val fused = estimate.fuseWithPrediction(
            predictedCenter = kltPrediction,
            kltPrecision = 4.0,
            maxStepPx = 6.0,
            frameWidth = 240,
            frameHeight = 240,
        )

        // Vertical axis (top + bottom arcs visible) snaps accurately onto true Y; X stays stable
        assertEquals(116.3, fused.y, 0.75)
        assertEquals(121.2, fused.x, 1.5)
        assertTrue("Vertical error must shrink substantially vs raw KLT", abs(fused.y - 116.3) < 0.75)
    }

    @Test
    fun `complete occlusion returns null`() {
        val target = PlateEllipseTarget(semiMajorPx = 40.0, semiMinorPx = 32.0, angleRadians = PI / 2.0)
        val clean = syntheticEllipseFrame(240, 240, cx = 120.0, cy = 120.0, target = target)
        val sig = requireNotNull(EllipticalPlateReanchor.learnSignature(clean, ImagePoint(120.0, 120.0), target))
        val blank = GrayFrame(240, 240, ByteArray(240 * 240) { 90 })

        assertNull(EllipticalPlateReanchor.refineCenter(blank, ImagePoint(120.0, 120.0), sig))
        assertNull(EllipticalPlateReanchor.learnSignature(blank, ImagePoint(120.0, 120.0), target))
    }

    @Test
    fun `learns and refines low light dim plate rim accurately`() {
        val target = PlateEllipseTarget(semiMajorPx = 42.0, semiMinorPx = 34.0, angleRadians = PI / 2.0)
        val frame = syntheticEllipseFrame(
            width = 240,
            height = 240,
            cx = 119.6,
            cy = 121.3,
            target = target,
            insideLuma = 18,
            outsideLuma = 38,
        )
        val sig = EllipticalPlateReanchor.learnSignature(frame, ImagePoint(120.0, 121.0), target)
        assertNotNull("Expected low-light signature to be learned", sig)

        val estimate = EllipticalPlateReanchor.refineCenter(frame, ImagePoint(123.0, 118.2), requireNotNull(sig))
        assertNotNull("Expected low-light rim re-anchor to succeed", estimate)
        assertEquals(119.6, estimate!!.center.x, 0.6)
        assertEquals(121.3, estimate.center.y, 0.6)
    }

    @Test
    fun `learns and tracks plate across split bright and dark gym background`() {
        val target = PlateEllipseTarget(semiMajorPx = 42.0, semiMinorPx = 34.0, angleRadians = PI / 2.0)
        val frame = syntheticSplitBackgroundFrame(
            width = 240,
            height = 240,
            cx = 120.5,
            cy = 119.4,
            target = target,
        )
        val sig = EllipticalPlateReanchor.learnSignature(frame, ImagePoint(120.0, 120.0), target)
        assertNotNull("Expected split-background signature to be learned", sig)
        assertNotNull("Expected per-sector polarities on split background", sig!!.sectorPolarities)

        val estimate = EllipticalPlateReanchor.refineCenter(frame, ImagePoint(124.0, 116.0), sig)
        assertNotNull("Expected split-background refinement to succeed", estimate)
        assertTrue("Expected high coverage across both halves, got ${estimate!!.coveredSectors}", estimate.coveredSectors >= 10)
        assertEquals(120.5, estimate.center.x, 0.5)
        assertEquals(119.4, estimate.center.y, 0.5)
    }

    private fun syntheticSplitBackgroundFrame(
        width: Int,
        height: Int,
        cx: Double,
        cy: Double,
        target: PlateEllipseTarget,
    ): GrayFrame {
        val pixels = ByteArray(width * height)
        val c = cos(target.angleRadians)
        val s = sin(target.angleRadians)
        val a = target.semiMajorPx
        val b = target.semiMinorPx
        for (y in 0 until height) {
            val outside = if (y < height / 2) 205 else 22
            for (x in 0 until width) {
                val dx = x - cx
                val dy = y - cy
                val u = dx * c + dy * s
                val v = -dx * s + dy * c
                val normR = sqrt((u * u) / (a * a) + (v * v) / (b * b))
                val gradNorm = sqrt((u * u) / (a * a * a * a) + (v * v) / (b * b * b * b)).coerceAtLeast(1e-6)
                val signedDistPx = (normR - 1.0) / gradNorm
                val intensity = when {
                    signedDistPx <= -0.75 -> 115
                    signedDistPx >= 0.75 -> outside
                    else -> (115 + ((signedDistPx + 0.75) / 1.5) * (outside - 115)).toInt()
                }
                pixels[y * width + x] = intensity.coerceIn(0, 255).toByte()
            }
        }
        return GrayFrame(width, height, pixels)
    }

    private fun syntheticEllipseFrame(
        width: Int,
        height: Int,
        cx: Double,
        cy: Double,
        target: PlateEllipseTarget,
        occludeRightFromX: Double? = null,
        insideLuma: Int = 35,
        outsideLuma: Int = 195,
    ): GrayFrame {
        val pixels = ByteArray(width * height)
        val c = cos(target.angleRadians)
        val s = sin(target.angleRadians)
        val a = target.semiMajorPx
        val b = target.semiMinorPx
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (occludeRightFromX != null && x >= occludeRightFromX) {
                    pixels[y * width + x] = 190.toByte()
                    continue
                }
                val dx = x - cx
                val dy = y - cy
                val u = dx * c + dy * s
                val v = -dx * s + dy * c
                val normR = sqrt((u * u) / (a * a) + (v * v) / (b * b))
                val gradNorm = sqrt((u * u) / (a * a * a * a) + (v * v) / (b * b * b * b)).coerceAtLeast(1e-6)
                // Approximate signed pixel distance to ellipse boundary for clean sub-pixel anti-aliasing
                val signedDistPx = (normR - 1.0) / gradNorm
                val intensity = when {
                    signedDistPx <= -0.75 -> insideLuma
                    signedDistPx >= 0.75 -> outsideLuma
                    else -> (insideLuma + ((signedDistPx + 0.75) / 1.5) * (outsideLuma - insideLuma)).toInt()
                }
                pixels[y * width + x] = intensity.coerceIn(0, 255).toByte()
            }
        }
        return GrayFrame(width, height, pixels)
    }
}

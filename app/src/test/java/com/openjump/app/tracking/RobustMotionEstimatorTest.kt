package com.openjump.app.tracking

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RobustMotionEstimatorTest {

    @Test
    fun `median displacement rejects a single extreme feature`() {
        val coherent = listOf(
            motion(10.0, 10.0, 4.0, -2.0),
            motion(30.0, 10.0, 4.2, -2.1),
            motion(10.0, 30.0, 3.9, -1.8),
            motion(30.0, 30.0, 4.1, -2.0),
            motion(20.0, 20.0, 4.0, -2.2),
            motion(25.0, 35.0, 3.8, -1.9),
        )
        val outlier = motion(40.0, 40.0, -25.0, 30.0)

        val estimate = RobustMotionEstimator.estimate(
            attemptedFeatures = 7,
            motions = coherent + outlier,
            region = ImageRegion(ImagePoint(25.0, 25.0), 50.0, 50.0),
            minimumSupport = 4,
        )

        assertNotNull(estimate)
        assertEquals(4.0, estimate!!.dx, 0.15)
        assertEquals(-2.0, estimate.dy, 0.15)
        assertEquals(6, estimate.inliers.size)
        assertTrue(estimate.confidence > 0.5)
    }

    @Test
    fun `coverage reports a tiny cluster as weak evidence`() {
        val region = ImageRegion(ImagePoint(50.0, 50.0), 80.0, 80.0)
        val clustered = listOf(ImagePoint(49.0, 49.0), ImagePoint(51.0, 51.0))
        val spread = listOf(ImagePoint(20.0, 20.0), ImagePoint(80.0, 80.0))

        assertTrue(
            RobustMotionEstimator.spatialCoverage(clustered, region) <
                RobustMotionEstimator.spatialCoverage(spread, region),
        )
    }

    @Test
    fun `elliptical rigid 3-DOF estimator removes rotation bias on half-occluded spinning plate`() {
        // Plate centered at (100, 100), oblique yaw (a=40 vertical, b=32 horizontal), translating (0.5, -5.0)
        // while spinning omega = +0.10 rad/frame. All visible features sit on the LEFT half only!
        // Under pure translation median, left-half features have extra dy = -omega * (a/b) * rx > 0 (~ +2.5 px bias).
        val center = ImagePoint(100.0, 100.0)
        val ellipse = PlateEllipseTarget(semiMajorPx = 40.0, semiMinorPx = 32.0, angleRadians = PI / 2.0)
        val trueDx = 0.5
        val trueDy = -5.0
        val omega = 0.10
        val c = cos(ellipse.angleRadians)
        val s = sin(ellipse.angleRadians)
        val a = ellipse.semiMajorPx
        val b = ellipse.semiMinorPx

        val motions = mutableListOf<FeatureMotion>()
        for (i in 0 until 14) {
            // Normalized plate-disk points strictly on the left hemisphere (px < 0)
            val angle = PI * 0.58 + (i.toDouble() / 13.0) * (PI * 0.84)
            val rad = 0.35 + (i % 3) * 0.20
            val p1 = rad * cos(angle) // local major axis (vertical)
            val p2 = rad * sin(angle) // local minor axis (horizontal; note cos(90)=0, sin(90)=1)
            // Ensure points are on the left side in image coordinates (rx < 0)
            val localU = p1 * a
            val localV = -kotlin.math.abs(p2) * b
            val rx = localU * c - localV * s
            val ry = localU * s + localV * c
            // Exact elliptical spin velocity: du = -omega * (a/b) * v, dv = omega * (b/a) * u
            val du = -omega * (a / b) * localV
            val dv = omega * (b / a) * localU
            val spinDx = du * c - dv * s
            val spinDy = du * s + dv * c
            motions += motion(center.x + rx, center.y + ry, trueDx + spinDx, trueDy + spinDy)
        }

        val region = ImageRegion(center, 64.0, 80.0)
        val translationOnly = requireNotNull(
            RobustMotionEstimator.estimate(
                attemptedFeatures = motions.size,
                motions = motions,
                region = region,
                minimumSupport = 4,
                plateEllipse = null,
            ),
        )
        val rigid = requireNotNull(
            RobustMotionEstimator.estimate(
                attemptedFeatures = motions.size,
                motions = motions,
                region = region,
                minimumSupport = 4,
                plateEllipse = ellipse,
            ),
        )

        // Translation-only is visibly biased by spinning left-hemisphere features, while 3-DOF recovers true center
        assertTrue("Expected translation-only dy bias > 0.8 px, got ${translationOnly.dy - trueDy}", kotlin.math.abs(translationOnly.dy - trueDy) > 0.8)
        assertEquals(trueDx, rigid.dx, 0.25)
        assertEquals(trueDy, rigid.dy, 0.25)
        assertEquals(omega, rigid.spinRadians, 0.02)
    }

    @Test
    fun `static occluder anti-capture ignores newly spawned zero-motion rack features`() {
        val region = ImageRegion(ImagePoint(100.0, 100.0), 80.0, 80.0)
        // 7 newly spawned static features on a foreground rack upright (dx=0, dy=0, mature=false)
        val staticRack = List(7) { i ->
            motion(95.0 + (i % 3) * 4.0, 75.0 + i * 7.0, 0.0, 0.0)
        }
        // 5 mature moving plate features (dx=0.3, dy=-6.2, mature=true)
        val movingPlate = listOf(
            motion(75.0, 82.0, 0.3, -6.1),
            motion(80.0, 115.0, 0.2, -6.3),
            motion(122.0, 86.0, 0.4, -6.2),
            motion(124.0, 118.0, 0.3, -6.0),
            motion(112.0, 128.0, 0.3, -6.2),
        )
        val all = staticRack + movingPlate
        val matureMask = BooleanArray(all.size) { it >= staticRack.size }

        val estimate = requireNotNull(
            RobustMotionEstimator.estimate(
                attemptedFeatures = all.size,
                motions = all,
                region = region,
                minimumSupport = 4,
                predictedDx = 0.2,
                predictedDy = -6.0,
                hasVelocityPrediction = true,
                matureMask = matureMask,
            ),
        )

        assertEquals(0.3, estimate.dx, 0.3)
        assertEquals(-6.2, estimate.dy, 0.3)
    }

    @Test
    fun `narrow bare barbell free target retains usable confidence despite tiny 2D area`() {
        val region = ImageRegion(ImagePoint(100.0, 100.0), 64.0, 64.0)
        // 8 coherent KLT points along a narrow 4px-tall bare barbell bar moving upward by 4.5 px
        val barMotions = List(8) { i ->
            motion(76.0 + i * 6.5, 99.0 + (i % 2) * 2.0, 0.1, -4.5)
        }

        val estimate = requireNotNull(
            RobustMotionEstimator.estimate(
                attemptedFeatures = 8,
                motions = barMotions,
                region = region,
                minimumSupport = 8,
                plateEllipse = null,
            ),
        )

        assertEquals(8, estimate.inliers.size)
        assertEquals(-4.5, estimate.dy, 0.15)
        assertTrue(
            "Narrow bare barbell must retain confidence well above LOST threshold, got ${estimate.confidence}",
            estimate.confidence >= 0.65,
        )
    }

    @Test
    fun `reused scratch buffers isolate consecutive calls across sizes and weighted plate inputs`() {
        val region = ImageRegion(ImagePoint(100.0, 100.0), 80.0, 80.0)
        // Call 1: large set (> default 64 scratch capacity) with weighted free points
        val largeMotions = List(96) { i ->
            motion(70.0 + (i % 12) * 5.0, 70.0 + (i / 12) * 5.0, 1.8, -3.4)
        }
        val weights = DoubleArray(largeMotions.size) { i -> 0.5 + (i % 4) * 0.25 }
        val firstLarge = requireNotNull(
            RobustMotionEstimator.estimate(
                attemptedFeatures = largeMotions.size,
                motions = largeMotions,
                region = region,
                minimumSupport = 8,
                featureWeights = weights,
            ),
        )

        // Call 2: small set with plate ellipse
        val ellipse = PlateEllipseTarget(semiMajorPx = 36.0, semiMinorPx = 30.0, angleRadians = 0.2)
        val smallMotions = List(8) { i ->
            motion(82.0 + i * 5.0, 92.0 + (i % 2) * 14.0, -0.4, 2.5)
        }
        val secondSmall = requireNotNull(
            RobustMotionEstimator.estimate(
                attemptedFeatures = 8,
                motions = smallMotions,
                region = region,
                minimumSupport = 4,
                plateEllipse = ellipse,
            ),
        )
        assertEquals(-0.4, secondSmall.dx, 0.1)
        assertEquals(2.5, secondSmall.dy, 0.1)

        // Call 3: repeat large call and verify bit-identical numerical output
        val repeatLarge = requireNotNull(
            RobustMotionEstimator.estimate(
                attemptedFeatures = largeMotions.size,
                motions = largeMotions,
                region = region,
                minimumSupport = 8,
                featureWeights = weights,
            ),
        )
        assertEquals(firstLarge.dx, repeatLarge.dx, 0.0)
        assertEquals(firstLarge.dy, repeatLarge.dy, 0.0)
        assertEquals(firstLarge.confidence, repeatLarge.confidence, 0.0)
        assertEquals(firstLarge.inliers.size, repeatLarge.inliers.size)
    }

    private fun motion(x: Double, y: Double, dx: Double, dy: Double) = FeatureMotion(
        from = ImagePoint(x, y),
        to = ImagePoint(x + dx, y + dy),
    )
}

package com.openjump.app.tracking

import boofcv.abst.tracker.PointTrackerKltPyramid
import boofcv.struct.image.GrayS16
import boofcv.struct.image.GrayU8
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PyramidalKltMotionTrackerTest {

    @Test
    fun `tracks a textured region translated in x and y`() {
        val tracker = PyramidalKltMotionTracker()
        val first = texturedFrame(centerX = 70, centerY = 65)
        val initialized = tracker.initialize(first, 100_000L, ImagePoint(70.0, 65.0))
        assertNotEquals(TrackingStatus.LOST, initialized.sample.status)

        val result = tracker.track(texturedFrame(centerX = 75, centerY = 62), 133_333L)

        assertNotEquals("$result", TrackingStatus.LOST, result.sample.status)
        val point = requireNotNull(result.sample.point)
        assertEquals(75.0, point.x, 1.25)
        assertEquals(62.0, point.y, 1.25)
        assertTrue(result.diagnostics.inlierFeatures >= 4)
        assertTrue(result.sample.confidence > 0.0)
    }

    @Test
    fun `replenished ROI features remain valid over a sequence`() {
        val tracker = PyramidalKltMotionTracker()
        tracker.initialize(texturedFrame(60, 70), 0L, ImagePoint(60.0, 70.0))

        var result: TrackingResult? = null
        for (frameIndex in 1..12) {
            result = tracker.track(
                texturedFrame(60 + frameIndex * 2, 70 - frameIndex),
                frameIndex * 33_333L,
            )
            assertNotEquals("frame $frameIndex: $result", TrackingStatus.LOST, result.sample.status)
        }

        val finalResult = requireNotNull(result)
        assertEquals(84.0, finalResult.sample.point!!.x, 1.5)
        assertEquals(58.0, finalResult.sample.point!!.y, 1.5)
    }

    @Test
    fun `successful update retains validated feature identities`() {
        val tracker = PyramidalKltMotionTracker()
        tracker.initialize(texturedFrame(70, 65), 0L, ImagePoint(70.0, 65.0))
        val initialIds = activeFeatureIds(tracker)

        val result = tracker.track(texturedFrame(73, 63), 33_333L)
        val updatedIds = activeFeatureIds(tracker)

        assertNotEquals(TrackingStatus.LOST, result.sample.status)
        assertTrue("At least one mature KLT track must survive replenishment", (initialIds intersect updatedIds).isNotEmpty())
    }

    @Test
    fun `accelerating target remains stable near a static distractor`() {
        val tracker = PyramidalKltMotionTracker()
        var centerX = 62
        var centerY = 92
        tracker.initialize(
            texturedFrameWithDistractor(centerX, centerY),
            0L,
            ImagePoint(centerX.toDouble(), centerY.toDouble()),
        )

        var result: TrackingResult? = null
        for (frameIndex in 1..10) {
            centerX += if (frameIndex < 5) 1 else 2
            centerY -= frameIndex.coerceAtMost(7)
            result = tracker.track(
                texturedFrameWithDistractor(centerX, centerY),
                frameIndex * 33_333L,
            )
            assertNotEquals("frame $frameIndex: $result", TrackingStatus.LOST, result.sample.status)
        }

        val point = requireNotNull(requireNotNull(result).sample.point)
        assertEquals(centerX.toDouble(), point.x, 2.5)
        assertEquals(centerY.toDouble(), point.y, 2.5)
    }

    @Test
    fun `a flat seed is rejected explicitly`() {
        val tracker = PyramidalKltMotionTracker()
        val blank = GrayFrame(160, 120, ByteArray(160 * 120) { 80 })

        val result = tracker.initialize(blank, 0L, ImagePoint(80.0, 60.0))

        assertEquals(TrackingStatus.LOST, result.sample.status)
        assertNull(result.sample.point)
        assertEquals(0.0, result.sample.confidence, 0.0)
    }

    @Test
    fun `complete occlusion becomes lost and never extrapolates`() {
        val tracker = PyramidalKltMotionTracker()
        tracker.initialize(texturedFrame(70, 65), 0L, ImagePoint(70.0, 65.0))
        val blank = GrayFrame(160, 120, ByteArray(160 * 120) { 15 })

        var result = tracker.track(blank, 33_333L)
        if (result.sample.status != TrackingStatus.LOST) {
            result = tracker.track(blank, 66_666L)
        }
        if (result.sample.status != TrackingStatus.LOST) {
            result = tracker.track(blank, 99_999L)
        }

        assertEquals(TrackingStatus.LOST, result.sample.status)
        assertNull(result.sample.point)
        val afterLoss = tracker.track(texturedFrame(90, 65), 133_332L)
        assertEquals(TrackingStatus.LOST, afterLoss.sample.status)
        assertNull(afterLoss.sample.point)
    }

    @Test
    fun `rejects non increasing timestamps and changing frame dimensions`() {
        val tracker = PyramidalKltMotionTracker()
        tracker.initialize(texturedFrame(70, 65), 10_000L, ImagePoint(70.0, 65.0))

        assertThrows(IllegalArgumentException::class.java) {
            tracker.track(texturedFrame(72, 64), 10_000L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            tracker.track(GrayFrame(80, 80, ByteArray(80 * 80)), 20_000L)
        }
    }

    @Test
    fun `reset permits initialization at another timestamp`() {
        val tracker = PyramidalKltMotionTracker()
        tracker.initialize(texturedFrame(60, 55), 0L, ImagePoint(60.0, 55.0))
        tracker.reset()

        val result = tracker.initialize(texturedFrame(100, 70), 900_000L, ImagePoint(100.0, 70.0))

        assertNotEquals(TrackingStatus.LOST, result.sample.status)
        assertTrue(abs(requireNotNull(result.sample.point).x - 100.0) < 0.01)
    }

    @Test
    fun `roi feature replenishment tracks accurately on larger frames with distant texture`() {
        val width = 320
        val height = 240
        fun largeFrame(cx: Int, cy: Int): GrayFrame {
            val pixels = ByteArray(width * height) { 20 }
            // Add high-contrast distant background texture far from the target ROI
            for (y in 10..60) {
                for (x in 10..70) {
                    pixels[y * width + x] = if ((x / 3 + y / 3) % 2 == 0) 240.toByte() else 10.toByte()
                }
            }
            for (y in -24..24) {
                for (x in -24..24) {
                    val px = cx + x
                    val py = cy + y
                    if (px !in 0 until width || py !in 0 until height) continue
                    val checker = if (((x + 24) / 4 + (y + 24) / 4) % 2 == 0) 225 else 45
                    val detail = (x * 13 + y * 7).and(15)
                    pixels[py * width + px] = (checker - detail).toByte()
                }
            }
            return GrayFrame(width, height, pixels)
        }

        val tracker = PyramidalKltMotionTracker()
        val init = tracker.initialize(largeFrame(180, 150), 0L, ImagePoint(180.0, 150.0))
        assertNotEquals(TrackingStatus.LOST, init.sample.status)

        var last = init
        for (i in 1..15) {
            last = tracker.track(largeFrame(180 + i * 2, 150 - i * 2), i * 16_667L)
            assertNotEquals("frame $i lost", TrackingStatus.LOST, last.sample.status)
        }
        val pt = requireNotNull(last.sample.point)
        assertEquals(210.0, pt.x, 2.0)
        assertEquals(120.0, pt.y, 2.0)
    }

    @Test
    fun `tracks dim low contrast free point across frames without losing lock`() {
        fun dimTargetFrame(cx: Int, cy: Int): GrayFrame {
            val width = 180
            val height = 140
            val pixels = ByteArray(width * height) { 18 }
            for (y in -20..20) {
                for (x in -20..20) {
                    val px = cx + x
                    val py = cy + y
                    if (px !in 0 until width || py !in 0 until height) continue
                    val checker = if (((x + 20) / 4 + (y + 20) / 4) % 2 == 0) 44 else 22
                    val detail = (x * 13 + y * 7).and(7)
                    pixels[py * width + px] = (checker - detail).toByte()
                }
            }
            return GrayFrame(width, height, pixels)
        }

        val tracker = PyramidalKltMotionTracker(
            PyramidalKltMotionTracker.Config(targetEllipse = null, enableCircularReanchor = false),
        )
        val init = tracker.initialize(dimTargetFrame(80, 90), 0L, ImagePoint(80.0, 90.0))
        assertNotEquals("Dim free point should initialize cleanly: $init", TrackingStatus.LOST, init.sample.status)

        var last = init
        for (i in 1..8) {
            last = tracker.track(dimTargetFrame(80 + i, 90 - i * 2), i * 16_667L)
            assertNotEquals("Frame $i lost on dim free point", TrackingStatus.LOST, last.sample.status)
        }
        val pt = requireNotNull(last.sample.point)
        assertEquals(88.0, pt.x, 2.5)
        assertEquals(74.0, pt.y, 2.5)
    }

    @Test
    fun `uniform matte black plate initializes via rim signature instead of returning lost`() {
        val target = PlateEllipseTarget.circular(diameterPx = 72.0)
        fun mattePlateFrame(cx: Double, cy: Double): GrayFrame {
            val width = 200
            val height = 180
            val pixels = ByteArray(width * height) { 195.toByte() }
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val dx = x - cx
                    val dy = y - cy
                    if (dx * dx + dy * dy <= 36.0 * 36.0) {
                        pixels[y * width + x] = 24.toByte()
                    }
                }
            }
            return GrayFrame(width, height, pixels)
        }

        val tracker = PyramidalKltMotionTracker(
            PyramidalKltMotionTracker.Config(
                targetDiameterPx = 72.0,
                targetEllipse = target,
                enableCircularReanchor = true,
            ),
        )
        val init = tracker.initialize(mattePlateFrame(100.0, 100.0), 0L, ImagePoint(100.0, 100.0))
        assertNotEquals("Matte black plate with clean rim must not fail init", TrackingStatus.LOST, init.sample.status)

        var last = init
        for (i in 1..6) {
            last = tracker.track(mattePlateFrame(100.0, 100.0 - i * 3.0), i * 16_667L)
            assertNotEquals("Frame $i lost on matte plate", TrackingStatus.LOST, last.sample.status)
        }
        val pt = requireNotNull(last.sample.point)
        assertEquals(100.0, pt.x, 2.5)
        assertEquals(82.0, pt.y, 2.5)
    }

    @Test
    fun `free point survives brief 60fps weak frames within physical uncertainty budget`() {
        // Simulate partial occlusion / motion blur where the right third of the target is obscured
        // so surviving inliers stay above absoluteMinimumFeatures=4 yet below minimumFeatures ->
        // UNCERTAIN for 7 frames at 60 fps (~117 ms < 250 ms physical uncertainty budget), then
        // full visibility returns and recovers cleanly.
        fun partiallyOccludedFrame(cx: Int, cy: Int): GrayFrame {
            val full = texturedFrame(cx, cy)
            val masked = full.pixels.copyOf()
            for (y in 0 until 120) {
                for (x in 0 until 160) {
                    if (x > cx + 6) {
                        masked[y * 160 + x] = 24.toByte()
                    }
                }
            }
            return GrayFrame(160, 120, masked)
        }

        val partialTracker = PyramidalKltMotionTracker(
            PyramidalKltMotionTracker.Config(
                targetEllipse = null,
                enableCircularReanchor = false,
                minimumFeatures = 28,
                maximumUncertainFrames = 5,
                maximumUncertainDurationUs = 250_000L,
            ),
        )
        val pInit = partialTracker.initialize(texturedFrame(70, 65), 0L, ImagePoint(70.0, 65.0))
        assertNotEquals(TrackingStatus.LOST, pInit.sample.status)
        val pFirst = partialTracker.track(texturedFrame(72, 64), 16_667L)
        assertNotEquals(TrackingStatus.LOST, pFirst.sample.status)

        var last = pFirst
        var uncertainCount = 0
        for (step in 2..8) {
            last = partialTracker.track(partiallyOccludedFrame(72, 64), step * 16_667L)
            assertNotEquals("Frame $step should remain uncertain within 250ms budget: $last", TrackingStatus.LOST, last.sample.status)
            if (last.sample.status == TrackingStatus.UNCERTAIN) uncertainCount++
        }
        assertTrue("Expected >5 UNCERTAIN frames at 60fps within 250ms, got $uncertainCount", uncertainCount >= 6)
        val recovered = partialTracker.track(texturedFrame(74, 63), 9 * 16_667L)
        assertNotEquals("Should recover cleanly once full texture returns: $recovered", TrackingStatus.LOST, recovered.sample.status)
    }

    @Test
    fun `dark low contrast garment against bright cluttered background resists static background capture`() {
        // Reproduces the general real-world gym pattern: dark clothing with subtle folds (luma ~30..50)
        // moving in front of a bright high-contrast static gym background (luma ~190..240).
        val width = 200
        val height = 220
        fun garmentAgainstBrightGym(centerY: Int): GrayFrame {
            val pixels = ByteArray(width * height)
            // Bright static gym background with strong window/rack stripes
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val grid = if ((x / 6 + y / 6) % 2 == 0) 232 else 178
                    pixels[y * width + x] = grid.toByte()
                }
            }
            // Dark torso (width 56, height 80) with subtle non-periodic cloth folds (luma ~26..52)
            val left = 72
            val right = 128
            val top = centerY - 40
            val bottom = centerY + 40
            for (y in top..bottom) {
                if (y !in 0 until height) continue
                val ly = y - top
                for (x in left..right) {
                    val lx = x - left
                    val wave1 = kotlin.math.sin(lx * 0.23 + ly * 0.17) * 7.0
                    val wave2 = kotlin.math.cos(lx * 0.41 - ly * 0.31) * 5.0
                    val seam = if (lx in 25..29 || ly in 36..40) 9.0 else 0.0
                    pixels[y * width + x] = (36.0 + wave1 + wave2 + seam).toInt().coerceIn(22, 56).toByte()
                }
            }
            return GrayFrame(width, height, pixels)
        }

        val tracker = PyramidalKltMotionTracker(
            PyramidalKltMotionTracker.Config(targetEllipse = null, enableCircularReanchor = false),
        )
        val init = tracker.initialize(garmentAgainstBrightGym(140), 0L, ImagePoint(96.0, 140.0))
        assertNotEquals("Dark garment seed must initialize", TrackingStatus.LOST, init.sample.status)

        var last = init
        for (step in 1..20) {
            val expectedY = 140 - step * 3
            last = tracker.track(garmentAgainstBrightGym(expectedY), step * 16_667L)
            assertNotEquals("Step $step must not drop to LOST", TrackingStatus.LOST, last.sample.status)
        }
        val finalPt = requireNotNull(last.sample.point)
        // True upward travel is 60 px (140 -> 80); tracker must follow cleanly without sticking to background.
        assertEquals(80.0, finalPt.y, 4.0)
    }

    @Test
    fun `zncc template reanchor locks vertically on 1D horizontal border without sideways slide and rejects blank occlusion`() {
        val width = 160
        val height = 160
        fun horizontalBorderGray(borderY: Int): boofcv.struct.image.GrayU8 {
            val img = boofcv.struct.image.GrayU8(width, height)
            for (y in 0 until height) {
                val row = y * width
                val luma = if (y < borderY) 38 else 185
                for (x in 0 until width) {
                    img.data[row + x] = luma.toByte()
                }
            }
            return img
        }

        val seedImg = horizontalBorderGray(borderY = 90)
        val template = requireNotNull(FreePointTemplate.capture(seedImg, ImagePoint(80.0, 90.0)))

        // Border moved up by 5 px (90 -> 85); prediction is stale at y = 89.
        val movedImg = horizontalBorderGray(borderY = 85)
        val match = requireNotNull(template.refineCenter(movedImg, ImagePoint(80.0, 89.0), searchRadiusPx = 8, minScore = 0.80))
        assertTrue("Vertical sharpness weight must be high on horizontal edge: ${match.weightY}", match.weightY >= 0.8)
        assertTrue("Horizontal sharpness weight must be low on 1D horizontal edge: ${match.weightX}", match.weightX <= 0.15)
        assertEquals(85.0, match.refinedCenter.y, 0.75)

        val fused = match.fuseWithPrediction(ImagePoint(80.0, 89.0), baseBlend = 1.0, maxStepPx = 6.0, frameWidth = width, frameHeight = height)
        assertEquals("Should not slide horizontally along 1D edge", 80.0, fused.x, 0.25)
        assertTrue("Should pull vertically toward y=85, got ${fused.y}", fused.y < 86.5)

        // Blank/occluded frame must return null cleanly (never hallucinate a match).
        val blank = boofcv.struct.image.GrayU8(width, height)
        blank.data.fill(20)
        assertNull(template.refineCenter(blank, ImagePoint(80.0, 85.0), searchRadiusPx = 8, minScore = 0.72))
    }

    @Suppress("UNCHECKED_CAST")
    private fun activeFeatureIds(tracker: PyramidalKltMotionTracker): Set<Long> {
        val field = PyramidalKltMotionTracker::class.java.getDeclaredField("klt").apply { isAccessible = true }
        val engine = field.get(tracker) as PointTrackerKltPyramid<GrayU8, GrayS16>
        return engine.getActiveTracks(null).map { it.featureId }.toSet()
    }

    private fun texturedFrameWithDistractor(centerX: Int, centerY: Int): GrayFrame {
        val width = 160
        val height = 120
        val pixels = ByteArray(width * height) { 18 }
        for (y in 66..112) {
            for (x in 84..112) {
                pixels[y * width + x] = if ((x / 3 + y / 3) % 2 == 0) 205.toByte() else 35.toByte()
            }
        }
        return texturedFrame(centerX, centerY, pixels)
    }

    private fun texturedFrame(
        centerX: Int,
        centerY: Int,
        pixels: ByteArray = ByteArray(160 * 120) { 18 },
    ): GrayFrame {
        val width = 160
        val height = 120
        for (y in -20..20) {
            for (x in -20..20) {
                val px = centerX + x
                val py = centerY + y
                if (px !in 0 until width || py !in 0 until height) continue
                val checker = if (((x + 20) / 4 + (y + 20) / 4) % 2 == 0) 225 else 45
                val detail = (x * 13 + y * 7).and(15)
                pixels[py * width + px] = (checker - detail).toByte()
            }
        }
        return GrayFrame(width, height, pixels)
    }
}

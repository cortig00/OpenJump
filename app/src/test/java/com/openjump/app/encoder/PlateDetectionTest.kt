package com.openjump.app.encoder

import com.openjump.app.tracking.GrayFrame
import com.openjump.app.tracking.ImagePoint
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlateDetectionTest {
    private val detector = GeometricPlateDetector()

    @Test
    fun `assisted tap is refined to center and diameter`() {
        val frame = syntheticFrame(
            width = 320,
            height = 240,
            ellipses = listOf(TestEllipse(190.0, 118.0, 58.0, 56.0, 35)),
        )

        val outcome = detector.detectAssisted(frame, ImagePoint(155.0, 105.0))
        assertTrue(outcome is PlateDetectionOutcome.Found)
        val detection = (outcome as PlateDetectionOutcome.Found).detection
        assertEquals(PlateDetectionMode.ASSISTED, detection.mode)
        assertEquals(190.0, detection.center.x, 3.0)
        assertEquals(118.0, detection.center.y, 3.0)
        assertEquals(
            "source=${detection.source} ratio=${detection.perspectiveRatio} axes=${detection.ellipseMajorAxisPx}/${detection.ellipseMinorAxisPx}",
            114.0,
            detection.diameterPx,
            7.0,
        )
        assertTrue(detection.confidence >= PlateDetectorConfig().minimumAssistedConfidence)
        assertTrue(detection.autoCalibrationAccepted)
    }

    @Test
    fun `assisted detection is polarity independent for a bright colored plate`() {
        val darkPixels = ByteArray(320 * 240) { 35.toByte() }
        for (y in 0 until 240) for (x in 0 until 320) {
            val dx = x - 175.0
            val dy = y - 120.0
            if (dx * dx / (58.0 * 58.0) + dy * dy / (56.0 * 56.0) <= 1.0) {
                darkPixels[y * 320 + x] = 205.toByte()
            }
        }

        val outcome = detector.detectAssisted(GrayFrame(320, 240, darkPixels), ImagePoint(195.0, 130.0))

        assertTrue(outcome is PlateDetectionOutcome.Found)
        assertEquals(175.0, (outcome as PlateDetectionOutcome.Found).detection.center.x, 4.0)
    }

    @Test
    fun `tap near edge still finds full plate`() {
        val frame = syntheticFrame(
            320,
            240,
            listOf(TestEllipse(160.0, 120.0, 62.0, 60.0, 50)),
        )

        val outcome = detector.detectAssisted(frame, ImagePoint(215.0, 120.0))
        assertTrue(outcome is PlateDetectionOutcome.Found)
        val detection = (outcome as PlateDetectionOutcome.Found).detection
        assertEquals(160.0, detection.center.x, 3.0)
        assertEquals(
            "source=${detection.source} ratio=${detection.perspectiveRatio} axes=${detection.ellipseMajorAxisPx}/${detection.ellipseMinorAxisPx}",
            122.0,
            detection.diameterPx,
            7.0,
        )
    }

    @Test
    fun `assisted mode chooses largest concentric geometry`() {
        val frame = syntheticFrame(
            360,
            280,
            listOf(
                TestEllipse(180.0, 140.0, 78.0, 76.0, 45),
                TestEllipse(180.0, 140.0, 45.0, 44.0, 115),
                TestEllipse(180.0, 140.0, 18.0, 18.0, 35),
            ),
        )

        val outcome = detector.detectAssisted(frame, ImagePoint(170.0, 130.0))
        assertTrue(outcome is PlateDetectionOutcome.Found)
        val detection = (outcome as PlateDetectionOutcome.Found).detection
        assertEquals(
            "source=${detection.source} ratio=${detection.perspectiveRatio} axes=${detection.ellipseMajorAxisPx}/${detection.ellipseMinorAxisPx}",
            154.0,
            detection.diameterPx,
            9.0,
        )
    }

    @Test
    fun `automatic mode chooses largest plate in a concentric mixed diameter stack`() {
        val frame = syntheticFrame(
            400,
            300,
            listOf(
                // Approximate 20 kg vs 5 kg diameter ratio, sharing the same bar axis.
                TestEllipse(205.0, 150.0, 86.0, 84.0, 35),
                TestEllipse(205.0, 150.0, 41.0, 40.0, 120),
                TestEllipse(205.0, 150.0, 13.0, 13.0, 30),
            ),
        )

        val outcome = detector.detectAutomatic(frame)

        assertTrue(outcome.toString(), outcome is PlateDetectionOutcome.Found)
        assertEquals(170.0, (outcome as PlateDetectionOutcome.Found).detection.diameterPx, 10.0)
    }

    @Test
    fun `arc ellipse recovers center and calibration on an interrupted outer contour`() {
        val base = syntheticFrame(
            360,
            280,
            listOf(TestEllipse(180.0, 140.0, 74.0, 72.0, 40)),
        )
        val interrupted = base.pixels.copyOf()
        for (y in 45 until 235) {
            for (x in 173..187) interrupted[y * base.width + x] = 220.toByte()
        }

        val outcome = detector.detectAssisted(
            GrayFrame(base.width, base.height, interrupted),
            ImagePoint(150.0, 140.0),
        )

        assertTrue(outcome.toString(), outcome is PlateDetectionOutcome.Found)
        val detection = (outcome as PlateDetectionOutcome.Found).detection
        assertEquals(180.0, detection.center.x, 3.0)
        assertEquals(140.0, detection.center.y, 3.0)
        assertEquals(148.0, detection.diameterPx, 6.0)
        assertEquals(PlateDetectionSource.ARC_ELLIPSE, detection.source)
        assertTrue("Expected real perspectiveRatio, got ${detection.perspectiveRatio}", detection.perspectiveRatio >= 0.90)
        assertTrue(detection.autoCalibrationAccepted)
    }

    @Test
    fun `arc ellipse recovers oblique plate cut by a foreground vertical rack upright`() {
        // ~35 deg yaw: vertical major axis 144 px, horizontal minor axis 116 px (ratio ~0.806)
        val base = syntheticFrame(
            360,
            280,
            listOf(TestEllipse(180.0, 140.0, 72.0, 58.0, 38, angleRadians = kotlin.math.PI / 2.0)),
        )
        // Bright foreground rack upright slicing right through the plate off-center
        val occluded = base.pixels.copyOf()
        for (y in 20 until 260) {
            for (x in 196..214) occluded[y * base.width + x] = 215.toByte()
        }

        val outcome = detector.detectAssisted(
            GrayFrame(base.width, base.height, occluded),
            ImagePoint(162.0, 140.0),
        )

        assertTrue(outcome.toString(), outcome is PlateDetectionOutcome.Found)
        val detection = (outcome as PlateDetectionOutcome.Found).detection
        assertEquals(PlateDetectionSource.ARC_ELLIPSE, detection.source)
        assertEquals(180.0, detection.center.x, 3.5)
        assertEquals(140.0, detection.center.y, 3.5)
        assertEquals(144.0, detection.ellipseMajorAxisPx, 6.0)
        assertEquals(116.0, detection.ellipseMinorAxisPx, 6.0)
        assertEquals(116.0 / 144.0, detection.perspectiveRatio, 0.06)
        assertTrue(detection.autoCalibrationAccepted)
    }

    @Test
    fun `arc ellipse recovers center on oblique plate with heavy lateral occlusion`() {
        // Oblique yaw plate where ~38% of the right side is occluded by a vertical upright/bench frame
        val base = syntheticFrame(
            360,
            280,
            listOf(TestEllipse(175.0, 140.0, 70.0, 56.0, 35, angleRadians = kotlin.math.PI / 2.0)),
        )
        val occluded = base.pixels.copyOf()
        for (y in 20 until 260) {
            for (x in 205 until 270) occluded[y * base.width + x] = 220.toByte()
        }

        val outcome = detector.detectAssisted(
            GrayFrame(base.width, base.height, occluded),
            ImagePoint(155.0, 140.0),
        )

        assertTrue(outcome.toString(), outcome is PlateDetectionOutcome.Found)
        val detection = (outcome as PlateDetectionOutcome.Found).detection
        assertEquals(PlateDetectionSource.ARC_ELLIPSE, detection.source)
        assertEquals(175.0, detection.center.x, 4.5)
        assertEquals(140.0, detection.center.y, 4.0)
        assertEquals(140.0, detection.ellipseMajorAxisPx, 8.0)
        assertTrue(detection.perspectiveRatio in 0.68..0.90)
        assertTrue(detection.autoCalibrationAccepted)
    }

    @Test
    fun `oblique yaw plate reports major axis as diameter and exact effective vertical diameter`() {
        // 35 deg yaw: major = 152 px (vertical), minor = 122 px (horizontal, ratio ~0.80)
        val frame = syntheticFrame(
            360,
            280,
            listOf(TestEllipse(180.0, 140.0, 76.0, 61.0, 38, angleRadians = kotlin.math.PI / 2.0)),
        )

        val outcome = detector.detectAutomatic(frame)
        assertTrue(outcome.toString(), outcome is PlateDetectionOutcome.Found)
        val detection = (outcome as PlateDetectionOutcome.Found).detection
        assertEquals(180.0, detection.center.x, 2.5)
        assertEquals(140.0, detection.center.y, 2.5)
        // Must report major axis (~152 px), NOT (major+minor)/2 (~137 px)
        assertEquals(152.0, detection.diameterPx, 4.5)
        assertEquals(122.0, detection.ellipseMinorAxisPx, 4.5)
        assertTrue(detection.autoCalibrationAccepted)
        val perspective = detection.perspectiveModel()
        assertTrue("Expected non-null perspective model", perspective != null)
        assertEquals(152.0, perspective!!.effectiveVerticalDiameterPx, 4.5)
    }

    @Test
    fun `stacked oblique plates with concentric hub prefer front plate center`() {
        // Rear plate slightly shifted to the right (perspective stack), front plate has crisp chrome hub
        val frame = syntheticFrame(
            380,
            280,
            listOf(
                TestEllipse(200.0, 140.0, 72.0, 58.0, 55, angleRadians = kotlin.math.PI / 2.0),
                TestEllipse(182.0, 140.0, 72.0, 58.0, 32, angleRadians = kotlin.math.PI / 2.0),
                TestEllipse(182.0, 140.0, 13.0, 11.0, 185, angleRadians = kotlin.math.PI / 2.0),
            ),
        )

        val outcome = detector.detectAssisted(frame, ImagePoint(182.0, 140.0))
        assertTrue(outcome.toString(), outcome is PlateDetectionOutcome.Found)
        val detection = (outcome as PlateDetectionOutcome.Found).detection
        assertEquals(182.0, detection.center.x, 4.5)
        assertEquals(140.0, detection.center.y, 3.5)
        assertEquals(144.0, detection.ellipseMajorAxisPx, 7.0)
    }

    @Test
    fun `gradient circle detection contract keeps zero perspective and disables auto calibration`() {
        val gradient = PlateDetection(
            center = ImagePoint(180.0, 140.0),
            diameterPx = 146.0,
            confidence = 0.72,
            perspectiveRatio = 0.0,
            mode = PlateDetectionMode.ASSISTED,
            ellipseMajorAxisPx = 146.0,
            ellipseMinorAxisPx = 146.0,
            ellipseAngleRadians = 0.0,
            autoCalibrationAccepted = false,
            source = PlateDetectionSource.GRADIENT_CIRCLE,
        )
        assertFalse(gradient.autoCalibrationAccepted)
        assertEquals(0.0, gradient.perspectiveRatio, 0.0)
        assertEquals(null, gradient.perspectiveModel())
    }

    @Test
    fun `plate near top border stays within frame bounds instead of drifting outside`() {
        // Plate sitting 4 px below the top border, with a vertical rack post behind it
        val base = syntheticFrame(
            360,
            280,
            listOf(TestEllipse(180.0, 62.0, 58.0, 44.0, 35, angleRadians = kotlin.math.PI / 2.0)),
        )
        val withRack = base.pixels.copyOf()
        for (y in 0 until 280) {
            for (x in 196..206) {
                val idx = y * base.width + x
                if ((withRack[idx].toInt() and 0xFF) > 100) withRack[idx] = 65.toByte()
            }
        }
        val outcome = detector.detectAssisted(GrayFrame(base.width, base.height, withRack), ImagePoint(180.0, 62.0))
        assertTrue(outcome.toString(), outcome is PlateDetectionOutcome.Found)
        val detection = (outcome as PlateDetectionOutcome.Found).detection
        val model = requireNotNull(detection.perspectiveModel())
        val (_, extentY) = model.axisAlignedHalfExtents()
        assertTrue(
            "Top edge ${detection.center.y - extentY} must remain within frame tolerance",
            detection.center.y - extentY >= -2.5,
        )
        assertEquals(62.0, detection.center.y, 4.5)
    }

    @Test
    fun `assisted fallback rejects non-plate rack T-junction instead of hallucinating a displaced circle`() {
        val width = 360
        val height = 280
        val pixels = ByteArray(width * height) { 185.toByte() }
        // Vertical rack upright + horizontal barbell + bright shirt patch — no circular plate!
        for (y in 0 until height) {
            for (x in 188..204) pixels[y * width + x] = 52.toByte()
        }
        for (y in 126..136) {
            for (x in 40 until 320) pixels[y * width + x] = 235.toByte()
        }
        for (y in 140 until 240) {
            for (x in 110..175) pixels[y * width + x] = 245.toByte()
        }
        val outcome = detector.detectAssisted(GrayFrame(width, height, pixels), ImagePoint(196.0, 131.0))
        assertTrue("Expected NotFound on pure rack+barbell junction, got $outcome", outcome is PlateDetectionOutcome.NotFound)
    }

    @Test
    fun `automatic mode refuses two similarly credible plates`() {
        val frame = syntheticFrame(
            480,
            280,
            listOf(
                TestEllipse(135.0, 140.0, 60.0, 59.0, 35),
                TestEllipse(345.0, 140.0, 61.0, 60.0, 50),
            ),
        )

        val outcome = detector.detectAutomatic(frame)
        assertTrue(outcome is PlateDetectionOutcome.Ambiguous)
    }

    @Test
    fun `automatic mode accepts one clear plate`() {
        val frame = syntheticFrame(
            360,
            280,
            listOf(TestEllipse(205.0, 145.0, 70.0, 68.0, 45)),
        )

        val outcome = detector.detectAutomatic(frame)
        assertTrue(outcome is PlateDetectionOutcome.Found)
        val detection = (outcome as PlateDetectionOutcome.Found).detection
        assertEquals(PlateDetectionMode.AUTO, detection.mode)
        assertEquals(205.0, detection.center.x, 3.0)
    }

    @Test
    fun `strong ellipse permits target but rejects automatic calibration`() {
        val frame = syntheticFrame(
            360,
            280,
            listOf(TestEllipse(180.0, 140.0, 72.0, 42.0, 40, angleRadians = 0.25)),
        )

        val outcome = detector.detectAssisted(frame, ImagePoint(180.0, 140.0))
        assertTrue(outcome is PlateDetectionOutcome.Found)
        val detection = (outcome as PlateDetectionOutcome.Found).detection
        assertTrue(detection.perspectiveRatio < PlateDetectorConfig().minimumPerspectiveRatioForCalibration)
        assertFalse(detection.autoCalibrationAccepted)
    }

    @Test
    fun `detected diameter feeds existing metric calibrator exactly`() {
        val detection = PlateDetection(
            center = ImagePoint(200.0, 120.0),
            diameterPx = 150.0,
            confidence = 0.9,
            perspectiveRatio = 0.95,
            mode = PlateDetectionMode.ASSISTED,
            ellipseMajorAxisPx = 154.0,
            ellipseMinorAxisPx = 146.0,
            ellipseAngleRadians = 0.4,
            autoCalibrationAccepted = true,
        )
        val (pointA, pointB) = detection.calibrationEndpoints()
        val calibration = MetricCalibrator.create(7, pointA, pointB, 0.45)

        assertEquals(0.45 / 150.0, calibration.metersPerPixel, 1e-12)
        assertEquals(7, calibration.frameIndex)
    }

    @Test
    fun `contour clipped by assisted ROI is never reported as ellipse`() {
        val frame = syntheticFrame(
            320,
            240,
            listOf(TestEllipse(24.0, 120.0, 42.0, 40.0, 40)),
        )
        val outcome = detector.detectAssisted(frame, ImagePoint(24.0, 120.0))
        if (outcome is PlateDetectionOutcome.Found) {
            assertTrue(outcome.detection.source != PlateDetectionSource.CONTOUR_ELLIPSE)
        }
    }

    @Test
    fun `flat frame falls back cleanly`() {
        val frame = GrayFrame(240, 180, ByteArray(240 * 180) { 90.toByte() })

        assertTrue(detector.detectAutomatic(frame) is PlateDetectionOutcome.NotFound)
        assertTrue(detector.detectAssisted(frame, ImagePoint(120.0, 90.0)) is PlateDetectionOutcome.NotFound)
    }

    @Test
    fun `assisted tap picks tapped plate and ignores larger adjacent curved shape`() {
        val frame = syntheticFrame(
            360,
            240,
            listOf(
                TestEllipse(140.0, 120.0, 42.0, 40.0, 35),
                TestEllipse(255.0, 120.0, 62.0, 58.0, 65),
            ),
        )

        val outcome = detector.detectAssisted(frame, ImagePoint(140.0, 120.0))

        assertTrue(outcome.toString(), outcome is PlateDetectionOutcome.Found)
        val detection = (outcome as PlateDetectionOutcome.Found).detection
        assertEquals(140.0, detection.center.x, 5.0)
        assertTrue("Expected tapped plate, got Ø ${detection.diameterPx}", detection.diameterPx < 105.0)
    }

    @Test
    fun `assisted tap rejects distant object when tap lands on empty background`() {
        val frame = syntheticFrame(
            360,
            240,
            listOf(TestEllipse(240.0, 120.0, 46.0, 44.0, 35)),
        )

        val outcome = detector.detectAssisted(frame, ImagePoint(170.0, 120.0))

        assertTrue("Expected NotFound when tapping outside the ellipse, got $outcome", outcome is PlateDetectionOutcome.NotFound)
    }

    @Test
    fun `wide second pass still detects large close-up plate under tap`() {
        val frame = syntheticFrame(
            640,
            480,
            listOf(TestEllipse(320.0, 240.0, 148.0, 144.0, 35)),
        )

        val outcome = detector.detectAssisted(frame, ImagePoint(320.0, 240.0))

        assertTrue(outcome.toString(), outcome is PlateDetectionOutcome.Found)
        assertEquals(296.0, (outcome as PlateDetectionOutcome.Found).detection.diameterPx, 14.0)
    }

    @Test
    fun `low light dim plate with subtle contrast is detected as an ellipse`() {
        val width = 360
        val height = 240
        val pixels = ByteArray(width * height) { 36.toByte() }
        for (y in 0 until height) {
            for (x in 0 until width) {
                val dx = x - 180.0
                val dy = y - 120.0
                if (dx * dx / (56.0 * 56.0) + dy * dy / (48.0 * 48.0) <= 1.0) {
                    pixels[y * width + x] = 18.toByte()
                }
            }
        }
        val frame = GrayFrame(width, height, pixels)

        val outcome = detector.detectAssisted(frame, ImagePoint(180.0, 120.0))

        assertTrue("Expected dim plate detection, got $outcome", outcome is PlateDetectionOutcome.Found)
        val detection = (outcome as PlateDetectionOutcome.Found).detection
        assertTrue(
            "Expected ellipse source in low light, got ${detection.source}",
            detection.source != PlateDetectionSource.GRADIENT_CIRCLE,
        )
        assertEquals(180.0, detection.center.x, 4.0)
        assertEquals(120.0, detection.center.y, 4.0)
        assertEquals(112.0, detection.diameterPx, 8.0)
    }

    @Test
    fun `low light plate next to bright ceiling spotlight is still detected`() {
        val width = 360
        val height = 240
        val pixels = ByteArray(width * height) { 38.toByte() }
        // Bright overhead LED lamp in top-left corner that would crush global linear stretching
        for (y in 8..34) {
            for (x in 10..60) {
                pixels[y * width + x] = 250.toByte()
            }
        }
        for (y in 0 until height) {
            for (x in 0 until width) {
                val dx = x - 190.0
                val dy = y - 130.0
                if (dx * dx / (54.0 * 54.0) + dy * dy / (48.0 * 48.0) <= 1.0) {
                    pixels[y * width + x] = 18.toByte()
                }
            }
        }
        val frame = GrayFrame(width, height, pixels)

        val outcome = detector.detectAssisted(frame, ImagePoint(190.0, 130.0))

        assertTrue("Expected dim plate detection despite spotlight, got $outcome", outcome is PlateDetectionOutcome.Found)
        val detection = (outcome as PlateDetectionOutcome.Found).detection
        assertTrue(detection.source != PlateDetectionSource.GRADIENT_CIRCLE)
        assertEquals(190.0, detection.center.x, 4.0)
        assertEquals(130.0, detection.center.y, 4.0)
    }

    @Test
    fun `split background polarity plate is verified with high edge support`() {
        val width = 360
        val height = 240
        val pixels = ByteArray(width * height)
        for (y in 0 until height) {
            val bg = if (y < 120) 215 else 20
            for (x in 0 until width) {
                val dx = x - 180.0
                val dy = y - 120.0
                val inside = dx * dx / (52.0 * 52.0) + dy * dy / (46.0 * 46.0) <= 1.0
                pixels[y * width + x] = (if (inside) 115 else bg).toByte()
            }
        }
        val frame = GrayFrame(width, height, pixels)

        val outcome = detector.detectAssisted(frame, ImagePoint(180.0, 120.0))

        assertTrue("Expected split-background plate detection, got $outcome", outcome is PlateDetectionOutcome.Found)
        val detection = (outcome as PlateDetectionOutcome.Found).detection
        assertTrue(detection.source != PlateDetectionSource.GRADIENT_CIRCLE)
        assertTrue("Expected autoCalibrationAccepted on split-polarity plate", detection.autoCalibrationAccepted)
        assertTrue("Expected >= 8 covered sectors, got ${detection.coveredSectors}", detection.coveredSectors >= 8)
        assertEquals(180.0, detection.center.x, 4.0)
        assertEquals(120.0, detection.center.y, 4.0)
    }

    private fun syntheticFrame(
        width: Int,
        height: Int,
        ellipses: List<TestEllipse>,
    ): GrayFrame {
        val pixels = ByteArray(width * height) { 220.toByte() }
        ellipses.forEach { ellipse ->
            val cosine = cos(ellipse.angleRadians)
            val sine = sin(ellipse.angleRadians)
            val invRxSq = 1.0 / (ellipse.radiusX * ellipse.radiusX)
            val invRySq = 1.0 / (ellipse.radiusY * ellipse.radiusY)
            val bound = maxOf(ellipse.radiusX, ellipse.radiusY) + 1.0
            val minY = (ellipse.centerY - bound).toInt().coerceIn(0, height - 1)
            val maxY = (ellipse.centerY + bound).toInt().coerceIn(0, height - 1)
            val minX = (ellipse.centerX - bound).toInt().coerceIn(0, width - 1)
            val maxX = (ellipse.centerX + bound).toInt().coerceIn(0, width - 1)
            val grayByte = ellipse.gray.toByte()
            for (y in minY..maxY) {
                val dy = y - ellipse.centerY
                val row = y * width
                for (x in minX..maxX) {
                    val dx = x - ellipse.centerX
                    val localX = dx * cosine + dy * sine
                    val localY = -dx * sine + dy * cosine
                    if (localX * localX * invRxSq + localY * localY * invRySq <= 1.0) {
                        pixels[row + x] = grayByte
                    }
                }
            }
        }
        return GrayFrame(width, height, pixels)
    }

    private data class TestEllipse(
        val centerX: Double,
        val centerY: Double,
        val radiusX: Double,
        val radiusY: Double,
        val gray: Int,
        val angleRadians: Double = 0.0,
    )
}

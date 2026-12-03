package com.openjump.app.encoder

import com.openjump.app.measurement.MetricScale
import com.openjump.app.measurement.PlanePerspectiveModel
import com.openjump.app.tracking.ImagePoint
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MetricCalibrationTest {
    @Test
    fun `calibration maps pixels to meters with ascent positive`() {
        val calibration = MetricCalibrator.create(4, ImagePoint(0.0, 0.0), ImagePoint(100.0, 0.0), 0.5)
        val point = MetricCalibrator.transform(ImagePoint(120.0, 80.0), ImagePoint(100.0, 100.0), calibration)

        assertEquals(0.005, calibration.metersPerPixel, 1e-9)
        assertEquals(0.10, point.x, 1e-9)
        assertEquals(0.10, point.y, 1e-9)
    }

    @Test
    fun `shared scale projects onto A B instead of using euclidean offset`() {
        val calibration = MetricCalibrator.create(0, ImagePoint(0.0, 0.0), ImagePoint(100.0, 0.0), 0.5)

        assertEquals(
            2.43,
            MetricScale.projectedDistanceMeters(ImagePoint(10.0, 30.0), ImagePoint(496.0, 80.0), calibration),
            1e-9,
        )
    }

    @Test
    fun `projection follows an angled calibration axis`() {
        val calibration = MetricCalibrator.create(0, ImagePoint(0.0, 0.0), ImagePoint(100.0, 100.0), 1.0)

        assertEquals(
            1.0,
            MetricScale.projectedDistanceMeters(ImagePoint(0.0, 0.0), ImagePoint(50.0, 150.0), calibration),
            1e-9,
        )
    }

    @Test
    fun `calibration rejects coincident reference points`() {
        assertThrows(IllegalArgumentException::class.java) {
            MetricCalibrator.create(0, ImagePoint(10.0, 10.0), ImagePoint(12.0, 10.0), 0.45)
        }
    }

    @Test
    fun `pure yaw perspective uses vertical major axis and rectifies horizontal foreshortening`() {
        val yawRad = Math.toRadians(30.0)
        val diameterPx = 100.0
        val plateDiameterM = 0.45
        val model = PlanePerspectiveModel(
            majorAxisPx = diameterPx,
            minorAxisPx = diameterPx * cos(yawRad),
            angleRadians = PI / 2.0,
        )
        val calibration = MetricCalibrator.createFromEllipse(
            frameIndex = 0,
            center = ImagePoint(200.0, 200.0),
            perspective = model,
            referenceLengthM = plateDiameterM,
        )

        assertEquals(diameterPx, model.effectiveVerticalDiameterPx, 1e-9)
        assertEquals(plateDiameterM / diameterPx, calibration.metersPerPixel, 1e-12)

        // Pure vertical ascent by 100 px == 0.45 m
        val up = MetricCalibrator.transform(ImagePoint(200.0, 100.0), ImagePoint(200.0, 200.0), calibration)
        assertEquals(0.0, up.x, 1e-9)
        assertEquals(plateDiameterM, up.y, 1e-9)

        // Pure horizontal move by 100 * cos(30 deg) px == 0.45 m in plate plane, zero vertical leak
        val side = MetricCalibrator.transform(
            ImagePoint(200.0 + diameterPx * cos(yawRad), 200.0),
            ImagePoint(200.0, 200.0),
            calibration,
        )
        assertEquals(plateDiameterM, side.x, 1e-9)
        assertEquals(0.0, side.y, 1e-9)
    }

    @Test
    fun `pure pitch perspective uses foreshortened vertical minor axis`() {
        val pitchRad = Math.toRadians(25.0)
        val diameterPx = 120.0
        val plateDiameterM = 0.45
        val model = PlanePerspectiveModel(
            majorAxisPx = diameterPx,
            minorAxisPx = diameterPx * cos(pitchRad),
            angleRadians = 0.0,
        )
        val calibration = MetricCalibrator.createFromEllipse(
            frameIndex = 0,
            center = ImagePoint(200.0, 200.0),
            perspective = model,
            referenceLengthM = plateDiameterM,
        )

        assertEquals(diameterPx * cos(pitchRad), model.effectiveVerticalDiameterPx, 1e-9)
        // Moving up by 120 * cos(25 deg) px corresponds to a true 0.45 m vertical ascent
        val up = MetricCalibrator.transform(
            ImagePoint(200.0, 200.0 - diameterPx * cos(pitchRad)),
            ImagePoint(200.0, 200.0),
            calibration,
        )
        assertEquals(0.0, up.x, 1e-9)
        assertEquals(plateDiameterM, up.y, 1e-9)
    }

    @Test
    fun `combined yaw and pitch decouples horizontal J-curve shear for both yaw signs`() {
        val scalePxPerM = 200.0
        val plateDiameterM = 0.45
        val radiusM = plateDiameterM / 2.0
        val pitchRad = Math.toRadians(20.0)

        for (yawDeg in listOf(30.0, -30.0)) {
            val yawRad = Math.toRadians(yawDeg)
            // Weak-perspective Jacobian of vertical barbell plane under roll=0 camera (yaw, pitch):
            // dx = s * cos(yaw) * dX
            // dy = -s * sin(pitch) * sin(yaw) * dX - s * cos(pitch) * dY
            val l11 = scalePxPerM * radiusM * cos(yawRad)
            val l21 = -scalePxPerM * radiusM * sin(pitchRad) * sin(yawRad)
            val l22 = scalePxPerM * radiusM * cos(pitchRad)
            val sXX = l11 * l11
            val sXY = l11 * l21
            val sYY = l21 * l21 + l22 * l22
            val traceHalf = 0.5 * (sXX + sYY)
            val disc = hypot(0.5 * (sXX - sYY), sXY)
            val major = 2.0 * sqrt(traceHalf + disc)
            val minor = 2.0 * sqrt(traceHalf - disc)
            val phi = 0.5 * atan2(2.0 * sXY, sXX - sYY)

            val model = PlanePerspectiveModel(major, minor, phi)
            val calibration = MetricCalibrator.createFromEllipse(0, ImagePoint(300.0, 300.0), model, plateDiameterM)

            fun project(dX: Double, dY: Double): ImagePoint = ImagePoint(
                x = 300.0 + scalePxPerM * cos(yawRad) * dX,
                y = 300.0 - scalePxPerM * sin(pitchRad) * sin(yawRad) * dX - scalePxPerM * cos(pitchRad) * dY,
            )

            // Pure horizontal 0.25 m displacement (bench J-curve) must yield ZERO vertical error
            val horiz = MetricCalibrator.transform(project(0.25, 0.0), ImagePoint(300.0, 300.0), calibration)
            assertEquals("yaw=$yawDeg horizontal dX", 0.25, horiz.x, 1e-9)
            assertEquals("yaw=$yawDeg horizontal dY leak", 0.0, horiz.y, 1e-9)

            // Pure vertical 1.0 m ascent
            val vert = MetricCalibrator.transform(project(0.0, 1.0), ImagePoint(300.0, 300.0), calibration)
            assertEquals("yaw=$yawDeg vertical dX", 0.0, vert.x, 1e-9)
            assertEquals("yaw=$yawDeg vertical dY", 1.0, vert.y, 1e-9)

            // Combined J-curve point (0.12 m horizontal, 0.65 m vertical)
            val combined = MetricCalibrator.transform(project(0.12, 0.65), ImagePoint(300.0, 300.0), calibration)
            assertEquals("yaw=$yawDeg combined dX", 0.12, combined.x, 1e-9)
            assertEquals("yaw=$yawDeg combined dY", 0.65, combined.y, 1e-9)
        }
    }

    @Test
    fun `circular perspective model is angle independent and matches isotropic calibration`() {
        val isotropic = MetricCalibrator.create(2, ImagePoint(100.0, 200.0), ImagePoint(200.0, 200.0), 0.45)
        for (angle in listOf(0.0, 0.4, 1.1, -0.8, PI / 2.0)) {
            val elliptical = MetricCalibrator.createFromEllipse(
                frameIndex = 2,
                center = ImagePoint(150.0, 200.0),
                perspective = PlanePerspectiveModel.circular(100.0, angle),
                referenceLengthM = 0.45,
                endpointAngleRadians = angle,
            )
            val isoPt = MetricCalibrator.transform(ImagePoint(185.0, 123.0), ImagePoint(150.0, 200.0), isotropic)
            val ellPt = MetricCalibrator.transform(ImagePoint(185.0, 123.0), ImagePoint(150.0, 200.0), elliptical)
            assertEquals(isoPt.x, ellPt.x, 1e-12)
            assertEquals(isoPt.y, ellPt.y, 1e-12)
            assertEquals(isotropic.metersPerPixel, elliptical.metersPerPixel, 1e-12)
        }
    }

    @Test
    fun `anisotropic scaling transforms perspective covariance accurately`() {
        val original = PlanePerspectiveModel(majorAxisPx = 120.0, minorAxisPx = 88.0, angleRadians = 0.55)
        val scaled = original.scaled(scaleX = 1.5, scaleY = 0.75)
        val roundTrip = scaled.scaled(scaleX = 1.0 / 1.5, scaleY = 1.0 / 0.75)

        assertEquals(original.majorAxisPx, roundTrip.majorAxisPx, 1e-9)
        assertEquals(original.minorAxisPx, roundTrip.minorAxisPx, 1e-9)
        assertEquals(original.effectiveVerticalDiameterPx, roundTrip.effectiveVerticalDiameterPx, 1e-9)
        assertEquals(original.effectiveHorizontalDiameterPx, roundTrip.effectiveHorizontalDiameterPx, 1e-9)
    }
}

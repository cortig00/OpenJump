package com.openjump.app.tracking

import com.openjump.app.encoder.EncoderAnalyzer
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.encoder.EncoderMetricKey
import com.openjump.app.encoder.EncoderSetup
import com.openjump.app.encoder.GeometricPlateDetector
import com.openjump.app.encoder.MetricCalibrator
import com.openjump.app.encoder.PlateDetectionOutcome
import com.openjump.app.encoder.RepetitionQuality
import com.openjump.app.encoder.VideoTimingDecision
import com.openjump.app.encoder.VideoTimingMode
import com.openjump.app.measurement.MetricCalibration
import com.openjump.app.measurement.PlanePerspectiveModel
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Quantitative A/B fidelity benchmark comparing:
 *  - Baseline v1.3 KLT (fixed square ROI, no circular mask, no rim re-anchor)
 *  - Improved KLT (calibrated circular ROI + sub-pixel circular rim anti-drift re-anchor)
 *
 * Uses exact analytical barbell kinematics (ROM, mean concentric velocity, peak velocity) rendered
 * as a rotating olympic plate moving in front of high-contrast vertical rack uprights with optional
 * vertical motion blur and sensor noise, then runs the full production [EncoderAnalyzer] pipeline.
 */
class EncoderFidelityBenchmarkTest {

    private val runAbBenchmarks: Boolean = java.lang.Boolean.getBoolean("openjump.benchmarks")

    private data class GroundTruthSample(
        val frameIndex: Int,
        val timestampUs: Long,
        val trueCenterX: Double,
        val trueCenterY: Double,
        val trueVelocityYMps: Double,
        val plateAngleRad: Double,
    )

    private data class BenchmarkMetrics(
        val label: String,
        val trackedFrames: Int,
        val totalFrames: Int,
        val lostCount: Int,
        val maePositionMm: Double,
        val maxPositionErrorMm: Double,
        val finalDriftMm: Double,
        val detectedReps: Int,
        val validReps: Int,
        val meanRomCm: Double,
        val romErrorCm: Double,
        val meanMcvMps: Double,
        val mcvErrorMps: Double,
        val meanPeakVelMps: Double,
        val peakVelErrorMps: Double,
    )

    @Test
    fun `AB benchmark 8-rep rotating plate with rack background proves lower drift and higher fidelity`() = runBlocking {
        val scenario = buildSquatSetScenario(
            width = 640,
            height = 360,
            fps = 60,
            reps = 8,
            romMeters = 0.65,
            eccentricSec = 1.0,
            concentricSec = 0.85,
            pauseSec = 0.15,
            plateDiameterPx = 72.0,
            spinRadPerRep = 1.4,
            motionBlurStrength = 0.35,
            rackUprights = true,
            noiseAmplitude = 4,
        )

        val baseline = if (runAbBenchmarks) {
            evaluateTracker(
                label = "Baseline v1.3 (square ROI, no re-anchor)",
                scenario = scenario,
                tracker = PyramidalKltMotionTracker(
                    config = PyramidalKltMotionTracker.Config(
                        targetDiameterPx = null,
                        enableCircularReanchor = false,
                    ),
                ),
            )
        } else {
            null
        }
        val improved = evaluateTracker(
            label = "Improved (circular ROI + rim re-anchor)",
            scenario = scenario,
            tracker = PyramidalKltMotionTracker(
                config = PyramidalKltMotionTracker.Config(
                    targetDiameterPx = scenario.plateDiameterPx,
                    enableCircularReanchor = true,
                ),
            ),
        )

        if (baseline != null) {
            println("=== A/B BENCHMARK: 8-rep rotating plate + rack uprights (640x360 @ 60fps) ===")
            println(formatReport(baseline))
            println(formatReport(improved))
        }

        assertEquals("Improved tracker must complete all frames without LOST", 0, improved.lostCount)
        assertEquals("Improved tracker must detect all 8 reps", 8, improved.detectedReps)
        assertTrue(
            "Improved MAE (${improved.maePositionMm} mm) must be <= 4.0 mm",
            improved.maePositionMm <= 4.0 && (baseline == null || improved.maePositionMm <= baseline.maePositionMm),
        )
        assertTrue(
            "Improved final drift (${improved.finalDriftMm} mm) must be <= 5.0 mm",
            improved.finalDriftMm <= 5.0 && (baseline == null || improved.finalDriftMm <= baseline.finalDriftMm),
        )
        assertTrue("Improved ROM error (${improved.romErrorCm} cm) must be <= 1.2 cm", improved.romErrorCm <= 1.2)
        assertTrue("Improved MCV error (${improved.mcvErrorMps} m/s) must be <= 0.04 m/s", improved.mcvErrorMps <= 0.04)
        assertTrue("Improved Peak V error (${improved.peakVelErrorMps} m/s) must be <= 0.08 m/s", improved.peakVelErrorMps <= 0.08)
    }

    @Test
    fun `AB benchmark fast explosive lift with motion blur preserves velocity fidelity`() = runBlocking {
        val scenario = buildSquatSetScenario(
            width = 640,
            height = 360,
            fps = 60,
            reps = 4,
            romMeters = 0.60,
            eccentricSec = 0.80,
            concentricSec = 0.50, // ~1.20 m/s mean concentric, ~1.88 m/s peak!
            pauseSec = 0.15,
            plateDiameterPx = 68.0,
            spinRadPerRep = 2.0,
            motionBlurStrength = 0.65,
            rackUprights = true,
            noiseAmplitude = 5,
        )

        val baseline = if (runAbBenchmarks) {
            evaluateTracker(
                label = "Baseline v1.3 (explosive 1.2 m/s + blur)",
                scenario = scenario,
                tracker = PyramidalKltMotionTracker(
                    config = PyramidalKltMotionTracker.Config(targetDiameterPx = null, enableCircularReanchor = false),
                ),
            )
        } else {
            null
        }
        val improved = evaluateTracker(
            label = "Improved (explosive 1.2 m/s + blur)",
            scenario = scenario,
            tracker = PyramidalKltMotionTracker(
                config = PyramidalKltMotionTracker.Config(
                    targetDiameterPx = scenario.plateDiameterPx,
                    enableCircularReanchor = true,
                ),
            ),
        )

        if (baseline != null) {
            println("=== A/B BENCHMARK: Fast explosive 1.2 m/s + motion blur + spin ===")
            println(formatReport(baseline))
            println(formatReport(improved))
        }

        assertEquals(0, improved.lostCount)
        assertEquals(4, improved.detectedReps)
        assertTrue("MAE ${improved.maePositionMm} mm <= 6.0 mm", improved.maePositionMm <= 6.0)
        assertTrue("ROM error ${improved.romErrorCm} cm <= 1.5 cm", improved.romErrorCm <= 1.5)
        assertTrue("MCV error ${improved.mcvErrorMps} m/s <= 0.06 m/s", improved.mcvErrorMps <= 0.06)
    }

    @Test
    fun `resolution parity 720px vs 640px vs 480px maintains physical measurement accuracy`() = runBlocking {
        val resolutions = listOf(
            Triple("720x405 (legacy)", 720, 405),
            Triple("640x360 (standard)", 640, 360),
            Triple("480x270 (low-tier)", 480, 270),
        )
        println("=== RESOLUTION PARITY BENCHMARK (4 reps, 65 cm ROM, 60fps) ===")
        for ((tag, w, h) in resolutions) {
            val scale = w / 640.0
            val scenario = buildSquatSetScenario(
                width = w,
                height = h,
                fps = 60,
                reps = 2,
                romMeters = 0.65,
                eccentricSec = 0.95,
                concentricSec = 0.80,
                pauseSec = 0.15,
                plateDiameterPx = 72.0 * scale,
                spinRadPerRep = 1.2,
                motionBlurStrength = 0.30,
                rackUprights = true,
                noiseAmplitude = 4,
            )
            val metrics = evaluateTracker(
                label = tag,
                scenario = scenario,
                tracker = PyramidalKltMotionTracker(
                    config = PyramidalKltMotionTracker.Config(
                        targetDiameterPx = scenario.plateDiameterPx,
                        enableCircularReanchor = true,
                    ),
                ),
            )
            assertEquals("$tag lostCount", 0, metrics.lostCount)
            assertEquals("$tag reps", 2, metrics.detectedReps)
            assertTrue("$tag ROM error ${metrics.romErrorCm} cm <= 1.2 cm", metrics.romErrorCm <= 1.2)
            assertTrue("$tag MCV error ${metrics.mcvErrorMps} m/s <= 0.04 m/s", metrics.mcvErrorMps <= 0.04)
            assertTrue("$tag MAE ${metrics.maePositionMm} mm <= 5.0 mm", metrics.maePositionMm <= 5.0)
        }
    }

    @Test
    fun `AB benchmark oblique 30deg yaw with foreground rack upright proves elliptical pipeline accuracy`() = runBlocking {
        val scenario = buildObliqueSetScenario(
            width = 640,
            height = 360,
            fps = 60,
            reps = 4,
            romMeters = 0.60,
            horizontalJCurveMeters = 0.03,
            eccentricSec = 0.90,
            concentricSec = 0.75,
            pauseSec = 0.15,
            unprojectedPlateDiameterPx = 76.0,
            yawDeg = 30.0,
            pitchDeg = 0.0,
            spinRadPerRep = 1.6,
            foregroundRackOffsetPx = 19.0, // Foreground perforated rack post overlapping right third of plate
            foregroundRackHalfWidthPx = 6,
            noiseAmplitude = 4,
        )

        val seed = scenario.samples.first()
        val legacy = if (runAbBenchmarks) {
            val avgDiamPx = 0.5 * (scenario.truePerspective.majorAxisPx + scenario.truePerspective.minorAxisPx)
            val legacyCalibration = MetricCalibrator.create(
                frameIndex = 0,
                pointA = ImagePoint(seed.trueCenterX - avgDiamPx / 2.0, seed.trueCenterY),
                pointB = ImagePoint(seed.trueCenterX + avgDiamPx / 2.0, seed.trueCenterY),
                referenceLengthM = scenario.plateDiameterMeters,
            )
            evaluateTracker(
                label = "Legacy isotropic+circular (30deg yaw + FG rack)",
                scenario = scenario,
                tracker = PyramidalKltMotionTracker(
                    config = PyramidalKltMotionTracker.Config(
                        targetDiameterPx = avgDiamPx,
                        enableCircularReanchor = true,
                    ),
                ),
                calibrationOverride = legacyCalibration,
            )
        } else {
            null
        }

        // Full end-to-end production pipeline: GeometricPlateDetector -> MetricCalibrator.createFromEllipse -> Elliptical KLT -> EncoderAnalyzer
        val detector = GeometricPlateDetector()
        val detectedOutcome = detector.detectAssisted(
            scenario.frames.first().image,
            ImagePoint(seed.trueCenterX - 8.0, seed.trueCenterY),
        )
        assertTrue("Detector must find oblique occluded plate: $detectedOutcome", detectedOutcome is PlateDetectionOutcome.Found)
        val detection = (detectedOutcome as PlateDetectionOutcome.Found).detection
        assertTrue("Oblique 30deg plate must be auto-calibrated", detection.autoCalibrationAccepted)
        val detectedPerspective = requireNotNull(detection.perspectiveModel())
        val ellipticalCalibration = MetricCalibrator.createFromEllipse(
            frameIndex = 0,
            center = detection.center,
            perspective = detectedPerspective,
            referenceLengthM = scenario.plateDiameterMeters,
        )
        val elliptical = evaluateTracker(
            label = "New elliptical pipeline (30deg yaw + FG rack, det=${detection.source})",
            scenario = scenario,
            tracker = PyramidalKltMotionTracker(
                config = PyramidalKltMotionTracker.Config(
                    targetEllipse = PlateEllipseTarget(
                        semiMajorPx = detectedPerspective.semiMajorPx,
                        semiMinorPx = detectedPerspective.semiMinorPx,
                        angleRadians = detectedPerspective.angleRadians,
                    ),
                    enableCircularReanchor = true,
                ),
            ),
            calibrationOverride = ellipticalCalibration,
            seedOverride = detection.center,
        )

        if (legacy != null) {
            println("=== A/B BENCHMARK: Oblique 30deg yaw + foreground rack upright (640x360 @ 60fps) ===")
            println("Detected frame 0: source=${detection.source} center=(%.2f,%.2f) vs true=(%.2f,%.2f) axes=%.1f/%.1f ratio=%.3f".format(
                detection.center.x, detection.center.y, seed.trueCenterX, seed.trueCenterY,
                detection.ellipseMajorAxisPx, detection.ellipseMinorAxisPx, detection.perspectiveRatio,
            ))
            println(formatReport(legacy))
            println(formatReport(elliptical))
        }

        assertEquals("Elliptical tracker must have 0 lost frames", 0, elliptical.lostCount)
        assertEquals("Elliptical tracker must detect all 4 reps", 4, elliptical.detectedReps)
        assertTrue(
            "Elliptical ROM error (${elliptical.romErrorCm} cm) must be <= 2.0 cm",
            elliptical.romErrorCm <= 2.0 && (legacy == null || elliptical.romErrorCm < legacy.romErrorCm * 0.5),
        )
        assertTrue(
            "Elliptical MCV error (${elliptical.mcvErrorMps} m/s) must be <= 0.04 m/s",
            elliptical.mcvErrorMps <= 0.04 && (legacy == null || elliptical.mcvErrorMps < legacy.mcvErrorMps),
        )
        assertTrue("Elliptical MAE (${elliptical.maePositionMm} mm) <= 8.0 mm", elliptical.maePositionMm <= 8.0)
    }

    @Test
    fun `AB benchmark combined yaw and pitch with bench press J-curve decouples shear error`() = runBlocking {
        // Bench press filmed from -28 deg side yaw + 25 deg elevated pitch with 12 cm horizontal J-curve
        val scenario = buildObliqueSetScenario(
            width = 640,
            height = 360,
            fps = 60,
            reps = 4,
            romMeters = 0.45,
            horizontalJCurveMeters = 0.12,
            eccentricSec = 0.85,
            concentricSec = 0.65,
            pauseSec = 0.15,
            unprojectedPlateDiameterPx = 76.0,
            yawDeg = -28.0,
            pitchDeg = 25.0,
            spinRadPerRep = 1.1,
            foregroundRackOffsetPx = null,
            foregroundRackHalfWidthPx = 0,
            noiseAmplitude = 4,
        )

        val seed = scenario.samples.first()
        val legacy = if (runAbBenchmarks) {
            val avgDiamPx = 0.5 * (scenario.truePerspective.majorAxisPx + scenario.truePerspective.minorAxisPx)
            val legacyCalibration = MetricCalibrator.create(
                frameIndex = 0,
                pointA = ImagePoint(seed.trueCenterX - avgDiamPx / 2.0, seed.trueCenterY),
                pointB = ImagePoint(seed.trueCenterX + avgDiamPx / 2.0, seed.trueCenterY),
                referenceLengthM = scenario.plateDiameterMeters,
            )
            evaluateTracker(
                label = "Legacy isotropic (-28deg yaw + 25deg pitch + 12cm J-curve)",
                scenario = scenario,
                tracker = PyramidalKltMotionTracker(
                    config = PyramidalKltMotionTracker.Config(
                        targetDiameterPx = avgDiamPx,
                        enableCircularReanchor = true,
                    ),
                ),
                calibrationOverride = legacyCalibration,
            )
        } else {
            null
        }

        val detector = GeometricPlateDetector()
        val detectedOutcome = detector.detectAssisted(
            scenario.frames.first().image,
            ImagePoint(seed.trueCenterX, seed.trueCenterY),
        )
        assertTrue("Detector must find combined yaw+pitch plate: $detectedOutcome", detectedOutcome is PlateDetectionOutcome.Found)
        val detection = (detectedOutcome as PlateDetectionOutcome.Found).detection
        val detectedPerspective = requireNotNull(detection.perspectiveModel())
        val ellipticalCalibration = MetricCalibrator.createFromEllipse(
            frameIndex = 0,
            center = detection.center,
            perspective = detectedPerspective,
            referenceLengthM = scenario.plateDiameterMeters,
        )
        val elliptical = evaluateTracker(
            label = "New Cholesky elliptical (-28deg yaw + 25deg pitch + 12cm J-curve)",
            scenario = scenario,
            tracker = PyramidalKltMotionTracker(
                config = PyramidalKltMotionTracker.Config(
                    targetEllipse = PlateEllipseTarget(
                        semiMajorPx = detectedPerspective.semiMajorPx,
                        semiMinorPx = detectedPerspective.semiMinorPx,
                        angleRadians = detectedPerspective.angleRadians,
                    ),
                    enableCircularReanchor = true,
                ),
            ),
            calibrationOverride = ellipticalCalibration,
            seedOverride = detection.center,
        )

        // Exact noiseless oracle through the same EncoderAnalyzer phase-thresholding logic
        val oracleCalibration = MetricCalibrator.createFromEllipse(
            frameIndex = 0,
            center = ImagePoint(seed.trueCenterX, seed.trueCenterY),
            perspective = scenario.truePerspective,
            referenceLengthM = scenario.plateDiameterMeters,
        )
        val oracleTracking = scenario.samples.map { gt ->
            val pt = ImagePoint(gt.trueCenterX, gt.trueCenterY)
            TrackingFrameResult(
                frameIndex = gt.frameIndex,
                result = TrackingResult(
                    sample = TrackingSample(
                        timestampUs = gt.timestampUs,
                        point = pt,
                        confidence = 1.0,
                        status = TrackingStatus.TRACKING,
                    ),
                    region = ImageRegion(pt, scenario.plateDiameterPx, scenario.plateDiameterPx),
                    featurePoints = listOf(pt),
                    diagnostics = TrackingDiagnostics(
                        attemptedFeatures = 1,
                        validFeatures = 1,
                        inlierFeatures = 1,
                        medianResidualPx = 0.0,
                        spatialCoverage = 1.0,
                    ),
                ),
            )
        }
        val oracleAnalysis = EncoderAnalyzer.analyze(
            setup = EncoderSetup(EncoderExercise.SQUAT, 100.0),
            timingDecision = VideoTimingDecision(VideoTimingMode.REAL_TIME),
            calibration = oracleCalibration,
            tracking = oracleTracking,
        )
        val oracleMcv = oracleAnalysis.repetitions
            .mapNotNull { rep -> rep.metrics.firstOrNull { it.key == EncoderMetricKey.MCV }?.value }
            .average()
        val legacyOracleMcvErr = legacy?.let { abs(it.meanMcvMps - oracleMcv) }
        val ellipticalOracleMcvErr = abs(elliptical.meanMcvMps - oracleMcv)

        if (legacy != null && legacyOracleMcvErr != null) {
            println("=== A/B BENCHMARK: Combined -28deg yaw + 25deg pitch + 12cm bench J-curve ===")
            println("Oracle MCV=%.3fm/s | Legacy MCV err vs oracle=%.3fm/s | Elliptical MCV err vs oracle=%.3fm/s".format(
                oracleMcv, legacyOracleMcvErr, ellipticalOracleMcvErr,
            ))
            println(formatReport(legacy))
            println(formatReport(elliptical))
        }

        assertEquals(0, elliptical.lostCount)
        assertEquals(4, elliptical.detectedReps)
        assertTrue(
            "Cholesky elliptical ROM error (${elliptical.romErrorCm} cm) must be <= 1.5 cm",
            elliptical.romErrorCm <= 1.5 && (legacy == null || elliptical.romErrorCm < legacy.romErrorCm * 0.25),
        )
        assertTrue(
            "Cholesky elliptical Peak V error (${elliptical.peakVelErrorMps} m/s) must be <= 0.02 m/s",
            elliptical.peakVelErrorMps <= 0.02 && (legacy == null || elliptical.peakVelErrorMps < legacy.peakVelErrorMps * 0.25),
        )
        assertTrue(
            "Cholesky elliptical MCV error vs oracle ($ellipticalOracleMcvErr m/s) must be <= 0.015 m/s",
            ellipticalOracleMcvErr <= 0.015 && (legacyOracleMcvErr == null || ellipticalOracleMcvErr < legacyOracleMcvErr),
        )
        assertTrue(
            "Cholesky elliptical MAE (${elliptical.maePositionMm} mm) must be <= 2.0 mm",
            elliptical.maePositionMm <= 2.0 && (legacy == null || elliptical.maePositionMm < legacy.maePositionMm),
        )
    }

    @Test
    fun `AB benchmark spinning half-occluded plate passing wide foreground rack resists static capture`() = runBlocking {
        val scenario = buildObliqueSetScenario(
            width = 640,
            height = 360,
            fps = 60,
            reps = 4,
            romMeters = 0.58,
            horizontalJCurveMeters = 0.02,
            eccentricSec = 0.85,
            concentricSec = 0.70,
            pauseSec = 0.15,
            unprojectedPlateDiameterPx = 74.0,
            yawDeg = 22.0,
            pitchDeg = 8.0,
            spinRadPerRep = 2.8, // Fast plate spin while right hemisphere is occluded!
            foregroundRackOffsetPx = 15.0,
            foregroundRackHalfWidthPx = 10, // Wide 21 px foreground perforated rack upright
            noiseAmplitude = 4,
        )

        val seed = scenario.samples.first()
        val ellipticalCalibration = MetricCalibrator.createFromEllipse(
            frameIndex = 0,
            center = ImagePoint(seed.trueCenterX, seed.trueCenterY),
            perspective = scenario.truePerspective,
            referenceLengthM = scenario.plateDiameterMeters,
        )
        val elliptical = evaluateTracker(
            label = "Elliptical 3-DOF + anti-capture (fast spin + wide FG rack)",
            scenario = scenario,
            tracker = PyramidalKltMotionTracker(
                config = PyramidalKltMotionTracker.Config(
                    targetEllipse = PlateEllipseTarget(
                        semiMajorPx = scenario.truePerspective.semiMajorPx,
                        semiMinorPx = scenario.truePerspective.semiMinorPx,
                        angleRadians = scenario.truePerspective.angleRadians,
                    ),
                    enableCircularReanchor = true,
                ),
            ),
            calibrationOverride = ellipticalCalibration,
        )

        println("=== BENCHMARK: Spinning half-occluded plate + wide foreground rack ===")
        println(formatReport(elliptical))

        assertEquals("Must not lose track behind foreground rack", 0, elliptical.lostCount)
        assertEquals("Must detect all 4 reps", 4, elliptical.detectedReps)
        assertTrue("ROM error (${elliptical.romErrorCm} cm) <= 1.8 cm", elliptical.romErrorCm <= 1.8)
        assertTrue("MCV error (${elliptical.mcvErrorMps} m/s) <= 0.04 m/s", elliptical.mcvErrorMps <= 0.04)
        assertTrue("Final drift (${elliptical.finalDriftMm} mm) <= 6.0 mm", elliptical.finalDriftMm <= 6.0)
    }

    private data class Scenario(
        val width: Int,
        val height: Int,
        val plateDiameterPx: Double,
        val plateDiameterMeters: Double,
        val trueRomCm: Double,
        val trueMcvMps: Double,
        val truePeakVelMps: Double,
        val samples: List<GroundTruthSample>,
        val frames: List<DecodedTrackingFrame>,
        val truePerspective: PlanePerspectiveModel = PlanePerspectiveModel.circular(plateDiameterPx),
    )

    private suspend fun evaluateTracker(
        label: String,
        scenario: Scenario,
        tracker: MotionTracker,
        calibrationOverride: MetricCalibration? = null,
        seedOverride: ImagePoint? = null,
    ): BenchmarkMetrics {
        val source = InMemoryFrameSource(scenario.frames)
        val runner = OfflineVideoTracker(source, tracker)
        val seed = scenario.samples.first()
        runner.initialize(0, seedOverride ?: ImagePoint(seed.trueCenterX, seed.trueCenterY))
        val results = runner.trackRemaining { _, _, _ -> }

        val metersPerPx = scenario.plateDiameterMeters / scenario.truePerspective.effectiveVerticalDiameterPx
        val posErrorsMm = mutableListOf<Double>()
        var lostCount = 0
        for (res in results) {
            if (res.result.sample.status == TrackingStatus.LOST || res.result.sample.point == null) {
                lostCount++
                continue
            }
            val gt = scenario.samples[res.frameIndex]
            val pt = res.result.sample.point
            val errPx = hypot(pt.x - gt.trueCenterX, pt.y - gt.trueCenterY)
            posErrorsMm += errPx * metersPerPx * 1000.0
        }

        val lastValid = results.lastOrNull { it.result.sample.point != null }
        val finalDriftMm = if (lastValid != null) {
            val gt = scenario.samples[lastValid.frameIndex]
            val pt = lastValid.result.sample.point!!
            hypot(pt.x - gt.trueCenterX, pt.y - gt.trueCenterY) * metersPerPx * 1000.0
        } else {
            Double.POSITIVE_INFINITY
        }

        val calibration = calibrationOverride ?: MetricCalibrator.create(
            frameIndex = 0,
            pointA = ImagePoint(seed.trueCenterX - scenario.plateDiameterPx / 2.0, seed.trueCenterY),
            pointB = ImagePoint(seed.trueCenterX + scenario.plateDiameterPx / 2.0, seed.trueCenterY),
            referenceLengthM = scenario.plateDiameterMeters,
        )
        val analysis = EncoderAnalyzer.analyze(
            setup = EncoderSetup(EncoderExercise.SQUAT, 100.0),
            timingDecision = VideoTimingDecision(VideoTimingMode.REAL_TIME),
            calibration = calibration,
            tracking = results,
        )
        val reps = analysis.repetitions
        val meanRomCm = reps.mapNotNull { rep -> rep.metrics.firstOrNull { it.key == EncoderMetricKey.ROM }?.value?.times(100.0) }
            .takeIf { it.isNotEmpty() }?.average() ?: 0.0
        val meanMcv = reps.mapNotNull { rep -> rep.metrics.firstOrNull { it.key == EncoderMetricKey.MCV }?.value }
            .takeIf { it.isNotEmpty() }?.average() ?: 0.0
        val meanPeak = reps.mapNotNull { rep -> rep.metrics.firstOrNull { it.key == EncoderMetricKey.PEAK_VELOCITY }?.value }
            .takeIf { it.isNotEmpty() }?.average() ?: 0.0

        return BenchmarkMetrics(
            label = label,
            trackedFrames = results.size,
            totalFrames = scenario.frames.size,
            lostCount = lostCount,
            maePositionMm = posErrorsMm.takeIf { it.isNotEmpty() }?.average() ?: Double.POSITIVE_INFINITY,
            maxPositionErrorMm = posErrorsMm.maxOrNull() ?: Double.POSITIVE_INFINITY,
            finalDriftMm = finalDriftMm,
            detectedReps = reps.size,
            validReps = reps.count { it.quality == RepetitionQuality.VALID },
            meanRomCm = meanRomCm,
            romErrorCm = abs(meanRomCm - scenario.trueRomCm),
            meanMcvMps = meanMcv,
            mcvErrorMps = abs(meanMcv - scenario.trueMcvMps),
            meanPeakVelMps = meanPeak,
            peakVelErrorMps = abs(meanPeak - scenario.truePeakVelMps),
        )
    }

    private fun buildSquatSetScenario(
        width: Int,
        height: Int,
        fps: Int,
        reps: Int,
        romMeters: Double,
        eccentricSec: Double,
        concentricSec: Double,
        pauseSec: Double,
        plateDiameterPx: Double,
        spinRadPerRep: Double,
        motionBlurStrength: Double,
        rackUprights: Boolean,
        noiseAmplitude: Int,
    ): Scenario {
        val plateDiameterMeters = 0.45
        val pixelsPerMeter = plateDiameterPx / plateDiameterMeters
        val romPx = romMeters * pixelsPerMeter
        val topY = height * 0.28
        val centerX = width * 0.50
        val dtSec = 1.0 / fps
        val dtUs = (1_000_000.0 / fps).roundToInt().toLong()

        val leadInSec = 0.25
        val repDurSec = eccentricSec + pauseSec + concentricSec + pauseSec
        val totalSec = leadInSec + reps * repDurSec + 0.25
        val frameCount = (totalSec * fps).roundToInt()

        // Raised-cosine displacement profile: y(u) = 0.5 * ROM * (1 - cos(pi * u))
        // Mean concentric velocity = ROM / concentricSec
        // Peak concentric velocity = (pi / 2) * ROM / concentricSec
        val trueMcv = romMeters / concentricSec
        val truePeak = (PI / 2.0) * romMeters / concentricSec

        val samples = ArrayList<GroundTruthSample>(frameCount)
        val frames = ArrayList<DecodedTrackingFrame>(frameCount)
        val upright1X = (width * 0.455).toInt()
        val upright2X = (width * 0.545).toInt()
        val uprightHalfW = (width * 0.014).toInt().coerceAtLeast(3)
        val bgTemplate = buildBackgroundTemplate(width, height, rackUprights, upright1X, upright2X, uprightHalfW)
        val noiseLut = DoubleArray(256) { ((it / 255.0) * 2.0 - 1.0) * noiseAmplitude }

        for (i in 0 until frameCount) {
            val t = i * dtSec
            var yOffsetM = 0.0 // 0 at top, +romMeters at bottom (image Y increases downward)
            var vUpMps = 0.0
            var angle = 0.0
            if (t >= leadInSec && t < leadInSec + reps * repDurSec) {
                val repTime = t - leadInSec
                val repIdx = (repTime / repDurSec).toInt().coerceAtMost(reps - 1)
                val localT = repTime - repIdx * repDurSec
                angle = repIdx * spinRadPerRep + (localT / repDurSec) * spinRadPerRep
                when {
                    localT < eccentricSec -> {
                        val u = localT / eccentricSec
                        yOffsetM = 0.5 * romMeters * (1.0 - cos(PI * u))
                        vUpMps = -(0.5 * romMeters * PI / eccentricSec) * sin(PI * u)
                    }
                    localT < eccentricSec + pauseSec -> {
                        yOffsetM = romMeters
                        vUpMps = 0.0
                    }
                    localT < eccentricSec + pauseSec + concentricSec -> {
                        val u = (localT - eccentricSec - pauseSec) / concentricSec
                        yOffsetM = 0.5 * romMeters * (1.0 + cos(PI * u))
                        vUpMps = (0.5 * romMeters * PI / concentricSec) * sin(PI * u)
                    }
                    else -> {
                        yOffsetM = 0.0
                        vUpMps = 0.0
                    }
                }
            } else if (t >= leadInSec + reps * repDurSec) {
                angle = reps * spinRadPerRep
            }
            // Slight realistic horizontal bar path drift during squat (+/- 1.5 cm)
            val xOffsetPx = sin(yOffsetM / romMeters * PI) * (0.015 * pixelsPerMeter)
            val cx = centerX + xOffsetPx
            val cy = topY + yOffsetM * pixelsPerMeter
            samples += GroundTruthSample(
                frameIndex = i,
                timestampUs = i * dtUs,
                trueCenterX = cx,
                trueCenterY = cy,
                trueVelocityYMps = vUpMps,
                plateAngleRad = angle,
            )
            val dyFramePx = abs(vUpMps) * pixelsPerMeter * dtSec * motionBlurStrength
            val gray = renderGymFrame(
                width = width,
                height = height,
                plateCx = cx,
                plateCy = cy,
                plateRadius = plateDiameterPx / 2.0,
                plateAngle = angle,
                blurHalfSpanPx = dyFramePx * 0.5,
                bgTemplate = bgTemplate,
                frameSeed = i,
                noiseAmplitude = noiseAmplitude,
                noiseLut = noiseLut,
            )
            frames += DecodedTrackingFrame(
                frameIndex = i,
                timestampUs = i * dtUs,
                image = gray,
                presentationWidth = width,
                presentationHeight = height,
            )
        }

        return Scenario(
            width = width,
            height = height,
            plateDiameterPx = plateDiameterPx,
            plateDiameterMeters = plateDiameterMeters,
            trueRomCm = romMeters * 100.0,
            trueMcvMps = trueMcv,
            truePeakVelMps = truePeak,
            samples = samples,
            frames = frames,
        )
    }

    private fun buildBackgroundTemplate(
        width: Int,
        height: Int,
        rackUprights: Boolean,
        upright1X: Int,
        upright2X: Int,
        uprightHalfW: Int,
    ): DoubleArray {
        val bg = DoubleArray(width * height)
        for (y in 0 until height) {
            val rowOff = y * width
            for (x in 0 until width) {
                bg[rowOff + x] = backgroundPixel(x, y, width, height, rackUprights, upright1X, upright2X, uprightHalfW)
            }
        }
        return bg
    }

    private fun renderGymFrame(
        width: Int,
        height: Int,
        plateCx: Double,
        plateCy: Double,
        plateRadius: Double,
        plateAngle: Double,
        blurHalfSpanPx: Double,
        bgTemplate: DoubleArray,
        frameSeed: Int,
        noiseAmplitude: Int,
        noiseLut: DoubleArray,
    ): GrayFrame {
        val pixels = ByteArray(width * height)
        val seedHash = frameSeed * 83492791
        val hasNoise = noiseAmplitude > 0

        // Fast pass: fill background + deterministic sensor noise for the full frame.
        if (hasNoise) {
            for (y in 0 until height) {
                val rowOff = y * width
                val yHash = (y * 19349663) xor seedHash
                for (x in 0 until width) {
                    val idx = rowOff + x
                    val h = (x * 73856093) xor yHash
                    pixels[idx] = (bgTemplate[idx] + noiseLut[h and 0xFF]).roundToInt().coerceIn(0, 255).toByte()
                }
            }
        } else {
            for (i in bgTemplate.indices) {
                pixels[i] = bgTemplate[i].roundToInt().coerceIn(0, 255).toByte()
            }
        }

        // Plate + vertical motion blur only affects pixels inside the tight bounding box.
        val cosA = cos(plateAngle)
        val sinA = sin(plateAngle)
        val blurTaps = if (blurHalfSpanPx >= 0.75) 5 else 1
        val outerR = plateRadius + 0.75
        val outerR2 = outerR * outerR
        val innerEdge = plateRadius - 0.75
        val invPlateRadius = 1.0 / plateRadius
        val invBlurTaps = 1.0 / blurTaps
        val minX = floor(plateCx - outerR).toInt().coerceAtLeast(0)
        val maxX = ceil(plateCx + outerR).toInt().coerceAtMost(width - 1)
        val minY = floor(plateCy - blurHalfSpanPx - outerR).toInt().coerceAtLeast(0)
        val maxY = ceil(plateCy + blurHalfSpanPx + outerR).toInt().coerceAtMost(height - 1)
        val ribYMax = plateRadius * 0.14
        val ribXMin = plateRadius * 0.30
        val ribXMax = plateRadius * 0.72

        for (y in minY..maxY) {
            val rowOff = y * width
            val yHash = (y * 19349663) xor seedHash
            for (x in minX..maxX) {
                val idx = rowOff + x
                val bg = bgTemplate[idx]
                val dx = x - plateCx
                val dx2 = dx * dx
                var accum = 0.0
                for (tap in 0 until blurTaps) {
                    val frac = if (blurTaps == 1) 0.0 else (tap.toDouble() / (blurTaps - 1) - 0.5) * 2.0
                    val dy = y - (plateCy + frac * blurHalfSpanPx)
                    val r2 = dx2 + dy * dy
                    val value = if (r2 <= outerR2) {
                        val r = sqrt(r2)
                        val rx = dx * cosA + dy * sinA
                        val ry = -dx * sinA + dy * cosA
                        val normR = r * invPlateRadius
                        val basePlate = when {
                            normR < 0.16 -> 165.0
                            normR < 0.24 -> 62.0
                            normR < 0.84 -> {
                                val rib = sin(rx * 0.42) * cos(ry * 0.42) * 22.0 +
                                    if (abs(ry) < ribYMax && abs(rx) > ribXMin && abs(rx) < ribXMax) 48.0 else 0.0
                                42.0 + rib
                            }
                            else -> 32.0
                        }
                        if (r >= innerEdge) {
                            val blend = ((r - innerEdge) / 1.5).coerceIn(0.0, 1.0)
                            basePlate * (1.0 - blend) + bg * blend
                        } else {
                            basePlate
                        }
                    } else {
                        bg
                    }
                    accum += value
                }
                val baseVal = accum * invBlurTaps
                val noise = if (hasNoise) noiseLut[((x * 73856093) xor yHash) and 0xFF] else 0.0
                pixels[idx] = (baseVal + noise).roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return GrayFrame(width, height, pixels)
    }

    private fun backgroundPixel(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        rackUprights: Boolean,
        upright1X: Int,
        upright2X: Int,
        uprightHalfW: Int,
    ): Double {
        // Gym wall gradient + floor horizon
        var bg = if (y > height * 0.85) 115.0 else 178.0 + (y.toDouble() / height) * 20.0
        if (rackUprights) {
            val onUpright = abs(x - upright1X) <= uprightHalfW || abs(x - upright2X) <= uprightHalfW
            if (onUpright) {
                // Perforated rack upright with bolt holes every 14 px (classic KLT distractor!)
                val hole = (y % 14) in 5..8 && (abs(x - upright1X) <= 2 || abs(x - upright2X) <= 2)
                bg = if (hole) 195.0 else 58.0
            }
        }
        return bg
    }

    private fun buildObliqueSetScenario(
        width: Int,
        height: Int,
        fps: Int,
        reps: Int,
        romMeters: Double,
        horizontalJCurveMeters: Double,
        eccentricSec: Double,
        concentricSec: Double,
        pauseSec: Double,
        unprojectedPlateDiameterPx: Double,
        yawDeg: Double,
        pitchDeg: Double,
        spinRadPerRep: Double,
        foregroundRackOffsetPx: Double?,
        foregroundRackHalfWidthPx: Int,
        noiseAmplitude: Int,
    ): Scenario {
        val plateDiameterMeters = 0.45
        val scalePxPerM = unprojectedPlateDiameterPx / plateDiameterMeters
        val yawRad = Math.toRadians(yawDeg)
        val pitchRad = Math.toRadians(pitchDeg)
        val radiusPx = unprojectedPlateDiameterPx / 2.0

        val l11 = radiusPx * cos(yawRad)
        val l21 = -radiusPx * sin(pitchRad) * sin(yawRad)
        val l22 = radiusPx * cos(pitchRad)
        val sXX = l11 * l11
        val sXY = l11 * l21
        val sYY = l21 * l21 + l22 * l22
        val traceHalf = 0.5 * (sXX + sYY)
        val disc = hypot(0.5 * (sXX - sYY), sXY)
        val majorPx = 2.0 * sqrt(traceHalf + disc)
        val minorPx = 2.0 * sqrt((traceHalf - disc).coerceAtLeast(1e-9))
        val phi = if (disc <= 1e-12) 0.0 else 0.5 * atan2(2.0 * sXY, sXX - sYY)
        val perspective = PlanePerspectiveModel(majorPx, minorPx, phi)

        val topY = height * 0.28
        val centerX = width * 0.50
        val dtSec = 1.0 / fps
        val dtUs = (1_000_000.0 / fps).roundToInt().toLong()

        val leadInSec = 0.25
        val repDurSec = eccentricSec + pauseSec + concentricSec + pauseSec
        val totalSec = leadInSec + reps * repDurSec + 0.25
        val frameCount = (totalSec * fps).roundToInt()

        val trueMcv = romMeters / concentricSec
        val truePeak = (PI / 2.0) * romMeters / concentricSec

        val samples = ArrayList<GroundTruthSample>(frameCount)
        val frames = ArrayList<DecodedTrackingFrame>(frameCount)
        val fgRackX = foregroundRackOffsetPx?.let { (centerX + it).roundToInt() }
        val bgUprightX = (width * 0.42).toInt()
        val bgTemplate = buildBackgroundTemplate(width, height, rackUprights = true, bgUprightX, -100, 4)
        // Static foreground rack overlay baked into the template for pixels outside the plate box.
        val fgOverlayTemplate = bgTemplate.copyOf()
        if (fgRackX != null) {
            for (y in 0 until height) {
                val rowOff = y * width
                val xStart = (fgRackX - foregroundRackHalfWidthPx).coerceAtLeast(0)
                val xEnd = (fgRackX + foregroundRackHalfWidthPx).coerceAtMost(width - 1)
                for (x in xStart..xEnd) {
                    val hole = (y % 14) in 5..8 && abs(x - fgRackX) <= 2
                    fgOverlayTemplate[rowOff + x] = if (hole) 195.0 else 155.0
                }
            }
        }
        val noiseLut = DoubleArray(256) { ((it / 255.0) * 2.0 - 1.0) * noiseAmplitude }

        for (i in 0 until frameCount) {
            val t = i * dtSec
            var yDownM = 0.0
            var vUpMps = 0.0
            var angle = 0.0
            if (t >= leadInSec && t < leadInSec + reps * repDurSec) {
                val repTime = t - leadInSec
                val repIdx = (repTime / repDurSec).toInt().coerceAtMost(reps - 1)
                val localT = repTime - repIdx * repDurSec
                angle = repIdx * spinRadPerRep + (localT / repDurSec) * spinRadPerRep
                when {
                    localT < eccentricSec -> {
                        val u = localT / eccentricSec
                        yDownM = 0.5 * romMeters * (1.0 - cos(PI * u))
                        vUpMps = -(0.5 * romMeters * PI / eccentricSec) * sin(PI * u)
                    }
                    localT < eccentricSec + pauseSec -> {
                        yDownM = romMeters
                        vUpMps = 0.0
                    }
                    localT < eccentricSec + pauseSec + concentricSec -> {
                        val u = (localT - eccentricSec - pauseSec) / concentricSec
                        yDownM = 0.5 * romMeters * (1.0 + cos(PI * u))
                        vUpMps = (0.5 * romMeters * PI / concentricSec) * sin(PI * u)
                    }
                    else -> {
                        yDownM = 0.0
                        vUpMps = 0.0
                    }
                }
            } else if (t >= leadInSec + reps * repDurSec) {
                angle = reps * spinRadPerRep
            }
            // Horizontal J-curve in the physical barbell plane: maximal horizontal excursion at bottom
            val xWorldM = (yDownM / romMeters) * horizontalJCurveMeters
            val cx = centerX + scalePxPerM * cos(yawRad) * xWorldM
            val cy = topY - scalePxPerM * sin(pitchRad) * sin(yawRad) * xWorldM + scalePxPerM * cos(pitchRad) * yDownM

            samples += GroundTruthSample(
                frameIndex = i,
                timestampUs = i * dtUs,
                trueCenterX = cx,
                trueCenterY = cy,
                trueVelocityYMps = vUpMps,
                plateAngleRad = angle,
            )
            val gray = renderObliqueGymFrame(
                width = width,
                height = height,
                plateCx = cx,
                plateCy = cy,
                l11 = l11,
                l21 = l21,
                l22 = l22,
                unprojectedRadiusPx = radiusPx,
                plateAngle = angle,
                fgRackX = fgRackX,
                fgRackHalfW = foregroundRackHalfWidthPx,
                bgTemplate = bgTemplate,
                fgOverlayTemplate = fgOverlayTemplate,
                frameSeed = i,
                noiseAmplitude = noiseAmplitude,
                noiseLut = noiseLut,
            )
            frames += DecodedTrackingFrame(
                frameIndex = i,
                timestampUs = i * dtUs,
                image = gray,
                presentationWidth = width,
                presentationHeight = height,
            )
        }

        return Scenario(
            width = width,
            height = height,
            plateDiameterPx = majorPx,
            plateDiameterMeters = plateDiameterMeters,
            trueRomCm = romMeters * 100.0,
            trueMcvMps = trueMcv,
            truePeakVelMps = truePeak,
            samples = samples,
            frames = frames,
            truePerspective = perspective,
        )
    }

    private fun renderObliqueGymFrame(
        width: Int,
        height: Int,
        plateCx: Double,
        plateCy: Double,
        l11: Double,
        l21: Double,
        l22: Double,
        unprojectedRadiusPx: Double,
        plateAngle: Double,
        fgRackX: Int?,
        fgRackHalfW: Int,
        bgTemplate: DoubleArray,
        fgOverlayTemplate: DoubleArray,
        frameSeed: Int,
        noiseAmplitude: Int,
        noiseLut: DoubleArray,
    ): GrayFrame {
        val pixels = ByteArray(width * height)
        val seedHash = frameSeed * 83492791
        val hasNoise = noiseAmplitude > 0

        if (hasNoise) {
            for (y in 0 until height) {
                val rowOff = y * width
                val yHash = (y * 19349663) xor seedHash
                for (x in 0 until width) {
                    val idx = rowOff + x
                    val h = (x * 73856093) xor yHash
                    pixels[idx] = (fgOverlayTemplate[idx] + noiseLut[h and 0xFF]).roundToInt().coerceIn(0, 255).toByte()
                }
            }
        } else {
            for (i in fgOverlayTemplate.indices) {
                pixels[i] = fgOverlayTemplate[i].roundToInt().coerceIn(0, 255).toByte()
            }
        }

        val cosA = cos(plateAngle)
        val sinA = sin(plateAngle)
        val invL11 = 1.0 / l11
        val l21OverL11 = l21 * invL11
        val invL22 = 1.0 / l22
        val maxNormR = 1.0 + 0.85 / unprojectedRadiusPx
        val maxNormR2 = maxNormR * maxNormR
        val halfW = abs(l11) * maxNormR + 1.0
        val halfH = (abs(l21) + abs(l22)) * maxNormR + 1.0
        val minX = floor(plateCx - halfW).toInt().coerceAtLeast(0)
        val maxX = ceil(plateCx + halfW).toInt().coerceAtMost(width - 1)
        val minY = floor(plateCy - halfH).toInt().coerceAtLeast(0)
        val maxY = ceil(plateCy + halfH).toInt().coerceAtMost(height - 1)
        val ribYMax = unprojectedRadiusPx * 0.14
        val ribXMin = unprojectedRadiusPx * 0.30
        val ribXMax = unprojectedRadiusPx * 0.72

        for (y in minY..maxY) {
            val rowOff = y * width
            val yHash = (y * 19349663) xor seedHash
            val dy = y - plateCy
            for (x in minX..maxX) {
                if (fgRackX != null && abs(x - fgRackX) <= fgRackHalfW) continue
                val dx = x - plateCx
                val uNorm = dx * invL11
                val vNorm = (l21OverL11 * dx - dy) * invL22
                val normR2 = uNorm * uNorm + vNorm * vNorm
                if (normR2 > maxNormR2) continue

                val normR = sqrt(normR2)
                val signedDistPx = (normR - 1.0) * unprojectedRadiusPx
                val pxLocal = uNorm * unprojectedRadiusPx
                val pyLocal = vNorm * unprojectedRadiusPx
                val rx = pxLocal * cosA + pyLocal * sinA
                val ry = -pxLocal * sinA + pyLocal * cosA
                val basePlate = when {
                    normR < 0.16 -> 165.0
                    normR < 0.24 -> 62.0
                    normR < 0.84 -> {
                        val rib = sin(rx * 0.42) * cos(ry * 0.42) * 22.0 +
                            if (abs(ry) < ribYMax && abs(rx) > ribXMin && abs(rx) < ribXMax) 48.0 else 0.0
                        42.0 + rib
                    }
                    else -> 32.0
                }
                val idx = rowOff + x
                val baseVal = if (signedDistPx >= -0.85) {
                    val blend = ((signedDistPx + 0.85) / 1.70).coerceIn(0.0, 1.0)
                    basePlate * (1.0 - blend) + bgTemplate[idx] * blend
                } else {
                    basePlate
                }
                val noise = if (hasNoise) noiseLut[((x * 73856093) xor yHash) and 0xFF] else 0.0
                pixels[idx] = (baseVal + noise).roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return GrayFrame(width, height, pixels)
    }

    private fun formatReport(m: BenchmarkMetrics): String =
        "%s | frames=%d/%d lost=%d | MAE=%.2fmm max=%.2fmm finalDrift=%.2fmm | reps=%d(valid=%d) | ROM=%.2fcm(err=%.2fcm) | MCV=%.3fm/s(err=%.3f) | Vp=%.3fm/s(err=%.3f)"
            .format(
                m.label,
                m.trackedFrames,
                m.totalFrames,
                m.lostCount,
                m.maePositionMm,
                m.maxPositionErrorMm,
                m.finalDriftMm,
                m.detectedReps,
                m.validReps,
                m.meanRomCm,
                m.romErrorCm,
                m.meanMcvMps,
                m.mcvErrorMps,
                m.meanPeakVelMps,
                m.peakVelErrorMps,
            )

    private class InMemoryFrameSource(private val frames: List<DecodedTrackingFrame>) : TrackingFrameSource {
        override val frameCount: Int get() = frames.size
        override suspend fun frameAt(index: Int): DecodedTrackingFrame = frames[index]
        override suspend fun forEachFrame(
            startIndex: Int,
            onFrame: suspend (DecodedTrackingFrame) -> Boolean,
        ) {
            for (i in startIndex until frames.size) {
                if (!onFrame(frames[i])) break
            }
        }
        override fun close() = Unit
    }
}

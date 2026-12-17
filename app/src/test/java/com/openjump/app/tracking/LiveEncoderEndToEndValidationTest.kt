package com.openjump.app.tracking

import com.openjump.app.encoder.EncoderAnalyzer
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.encoder.EncoderMetricKey
import com.openjump.app.encoder.EncoderSetup
import com.openjump.app.encoder.GeometricPlateDetector
import com.openjump.app.encoder.LiveEncoderAlertConfig
import com.openjump.app.encoder.LiveEncoderEngine
import com.openjump.app.encoder.LiveEncoderRep
import com.openjump.app.encoder.LiveRepAlertKind
import com.openjump.app.encoder.LvpComputationResult
import com.openjump.app.encoder.LvpLoadPoint
import com.openjump.app.encoder.LoadVelocityProfileEngine
import com.openjump.app.encoder.MetricCalibrator
import com.openjump.app.encoder.PlateDetectionOutcome
import com.openjump.app.encoder.RepetitionQuality
import com.openjump.app.encoder.VideoTimingDecision
import com.openjump.app.encoder.VideoTimingMode
import com.openjump.app.measurement.PlanePerspectiveModel
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * End-to-end validation & stress-test suite for the Live VBT Encoder pipeline:
 * `GeometricPlateDetector` -> `PyramidalKltMotionTracker(reanchorIntervalFrames = 2)` -> `LiveEncoderEngine`.
 *
 * Tests the bundled squat and pull-up clips at 60 fps and 30 fps, CMJ contact timing,
 * heavy sticking-point grinding reps,
 * explosive touch-and-go sets with motion blur, VFR dropped-frame jitter, oblique rack occlusion,
 * concentric-first deadlifts, and full live progressive 1RM profiling.
 */
class LiveEncoderEndToEndValidationTest {

    private fun resolveDemoMp4(fileName: String): File {
        val candidates = listOf(
            File("src/main/res/raw/$fileName"),
            File("app/src/main/res/raw/$fileName"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: throw AssertionError("Bundled $fileName not found")
    }

    private fun decodeDemoFrames(mp4: File): List<Pair<Long, GrayFrame>> {
        val ffmpegAvailable = runCatching {
            ProcessBuilder("ffmpeg", "-version").start().waitFor() == 0
        }.getOrDefault(false)
        assumeTrue("ffmpeg not installed in this test environment", ffmpegAvailable)

        val width = 360
        val height = 640
        val fps = 60.0
        val frameSize = width * height
        val rawBytes = ProcessBuilder(
            "ffmpeg", "-v", "error", "-i", mp4.absolutePath,
            "-f", "rawvideo", "-pix_fmt", "gray", "-",
        ).start().let { proc ->
            val bytes = proc.inputStream.readBytes()
            assertEquals("ffmpeg decode exit code", 0, proc.waitFor())
            bytes
        }
        assertEquals("Unexpected sample dimensions", 0, rawBytes.size % frameSize)
        val frameCount = rawBytes.size / frameSize
        return List(frameCount) { i ->
            val tsUs = ((i * 1_000_000.0) / fps).toLong()
            val slice = rawBytes.copyOfRange(i * frameSize, (i + 1) * frameSize)
            tsUs to GrayFrame(width, height, slice)
        }
    }

    @Test
    fun `1_bundled_squat_video_live_60fps_and_30fps_vs_offline_analyzer`() {
        val mp4 = resolveDemoMp4("demo_encoder_squat_sample.mp4")
        assertTrue("Demo video should stay lightweight (<300 KB)", mp4.length() in 20_000L..300_000L)
        val allFrames = decodeDemoFrames(mp4)
        assertEquals("Expected 420 frames (7 s @ 60 fps)", 420, allFrames.size)
        val detector = GeometricPlateDetector()
        val autoOutcome = detector.detectAutomatic(allFrames.first().second)
        val assistedOutcome = detector.detectAssisted(allFrames.first().second, ImagePoint(186.0, 259.0))
        assertTrue("Expected AUTO plate detection on demo squat frame 0, got $autoOutcome", autoOutcome is PlateDetectionOutcome.Found)
        assertTrue("Expected ASSISTED plate detection on demo squat frame 0, got $assistedOutcome", assistedOutcome is PlateDetectionOutcome.Found)
        val det = (autoOutcome as PlateDetectionOutcome.Found).detection
        assertTrue("Detected diameter should be close to 79.2 px, got ${det.diameterPx}", abs(det.diameterPx - 79.2) <= 5.0)
        // A user may trim the start of the clip to the bottom of the first squat.
        val bottom = detector.detectAutomatic(allFrames[84].second)
        assertTrue("Expected plate at the bottom of the squat, got $bottom", bottom is PlateDetectionOutcome.Found)
        val bottomPlate = (bottom as PlateDetectionOutcome.Found).detection
        assertEquals(186.0, bottomPlate.center.x, 3.0)
        assertEquals(355.0, bottomPlate.center.y, 3.0)
        assertEquals(79.2, bottomPlate.diameterPx, 5.0)

        val ellipseTarget = PlateEllipseTarget(
            semiMajorPx = max(det.ellipseMajorAxisPx, det.ellipseMinorAxisPx) / 2.0,
            semiMinorPx = min(det.ellipseMajorAxisPx, det.ellipseMinorAxisPx) / 2.0,
            angleRadians = det.ellipseAngleRadians,
        )
        val perspective = det.perspectiveModel() ?: PlanePerspectiveModel(
            majorAxisPx = ellipseTarget.majorDiameterPx,
            minorAxisPx = ellipseTarget.minorDiameterPx,
            angleRadians = det.ellipseAngleRadians,
        )
        val calibration = MetricCalibrator.createFromEllipse(
            frameIndex = 0,
            center = det.center,
            perspective = perspective,
            referenceLengthM = 0.45,
            endpointAngleRadians = det.ellipseAngleRadians,
        )

        println("=== TEST 1: BUNDLED SQUAT VIDEO (demo_encoder_squat_sample.mp4) LIVE vs OFFLINE ===")
        for (stride in listOf(1, 2)) {
            val fpsLabel = if (stride == 1) "60fps" else "30fps"
            val stream = allFrames.filterIndexed { idx, _ -> idx % stride == 0 }

            val tracker = PyramidalKltMotionTracker(
                config = PyramidalKltMotionTracker.Config(
                    targetEllipse = ellipseTarget,
                    enableCircularReanchor = true,
                    reanchorIntervalFrames = 2,
                ),
            )
            val engine = LiveEncoderEngine(
                exercise = EncoderExercise.SQUAT,
                calibration = calibration,
                origin = det.center,
                alertConfig = LiveEncoderAlertConfig(
                    minVelocityMps = 0.55,
                    maxVelocityLossPercent = 15.0,
                ),
            )

            val frameTimesMs = ArrayList<Double>(stream.size)
            val emittedReps = mutableListOf<LiveEncoderRep>()
            var lostCount = 0

            stream.forEachIndexed { idx, (tsUs, gray) ->
                val t0 = System.nanoTime()
                val res = if (idx == 0) {
                    tracker.initialize(gray, tsUs, det.center)
                } else {
                    tracker.track(gray, tsUs)
                }
                val update = engine.processFrame(tsUs, res)
                val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
                frameTimesMs += elapsedMs
                if (res.sample.status == TrackingStatus.LOST) lostCount++
                update.newlyCompletedRep?.let(emittedReps::add)
            }

            val offline = engine.buildFinalAnalysis(EncoderSetup(EncoderExercise.SQUAT, 80.0))!!
            val offlineValid = offline.repetitions.filter { it.quality == RepetitionQuality.VALID }
            val offlineMcvs = offlineValid.mapNotNull { it.metric(EncoderMetricKey.MCV)?.value }
            val offlineRoms = offlineValid.mapNotNull { it.metric(EncoderMetricKey.ROM)?.value }
            val offlineLoss = offline.setVelocityLoss

            frameTimesMs.sort()
            val meanMs = frameTimesMs.average()
            val p95Ms = frameTimesMs[(frameTimesMs.size * 0.95).toInt().coerceAtMost(frameTimesMs.lastIndex)]
            val maxMs = frameTimesMs.last()

            println("[$fpsLabel] frames=${stream.size} lost=$lostCount | cpu mean=${"%.2f".format(meanMs)}ms p95=${"%.2f".format(p95Ms)}ms max=${"%.2f".format(maxMs)}ms | obsFps=${"%.1f".format(engine.observedFps)}")
            println("  LIVE    reps=${emittedReps.size}: " + emittedReps.joinToString { r ->
                "#${r.repNumber} MCV=${"%.3f".format(r.mcvMps)} ROM=${"%.1f".format(r.romMeters * 100)}cm VL=${"%.1f".format(r.velocityLossPercent)}% alert=${r.alertKind}"
            })
            println("  OFFLINE reps=${offlineValid.size}: " + offlineMcvs.indices.joinToString { i ->
                "#${i + 1} MCV=${"%.3f".format(offlineMcvs[i])} ROM=${"%.1f".format(offlineRoms[i] * 100)}cm"
            } + " | setVL=${offlineLoss?.let { "%.1f%%".format(it) }}")

            assertEquals("$fpsLabel lost frames", 0, lostCount)
            assertEquals("$fpsLabel live rep count", 3, emittedReps.size)
            assertEquals("$fpsLabel offline rep count", 3, offlineValid.size)

            // Check live vs offline MCV agreement on every single rep
            for (i in 0 until 3) {
                val deltaMcv = abs(emittedReps[i].mcvMps - offlineMcvs[i])
                val relPct = (deltaMcv / offlineMcvs[i]) * 100.0
                println("  Rep ${i + 1} delta MCV = ${"%.4f".format(deltaMcv)} m/s (${"%.1f".format(relPct)}%)")
                assertTrue(
                    "[$fpsLabel] Rep ${i + 1} live MCV (${emittedReps[i].mcvMps}) vs offline (${offlineMcvs[i]}) diff=$deltaMcv",
                    deltaMcv <= 0.05,
                )
            }
            // Progressive fatigue ordering preserved
            assertTrue("[$fpsLabel] progressive slowdown", emittedReps[0].mcvMps > emittedReps[1].mcvMps && emittedReps[1].mcvMps > emittedReps[2].mcvMps)
        }
    }

    @Test
    fun bundledPullUpTracksTheBuckleUsingTheTwoBeltMarkers() {
        val frames = decodeDemoFrames(resolveDemoMp4("demo_encoder_pullup_sample.mp4"))
        assertEquals(420, frames.size)
        val calibration = MetricCalibrator.create(0, ImagePoint(155.0, 315.0), ImagePoint(205.0, 315.0), 0.25)
        val origin = ImagePoint(180.0, 315.0)
        for (stride in listOf(1, 2)) {
            val tracker = PyramidalKltMotionTracker()
            val engine = LiveEncoderEngine(EncoderExercise.PULL_UP, calibration, origin)
            for (index in frames.indices step stride) {
                val (time, frame) = frames[index]
                val result = if (index == 0) tracker.initialize(frame, time, origin) else tracker.track(frame, time)
                assertTrue("Lost buckle at frame $index", result.sample.status != TrackingStatus.LOST)
                engine.processFrame(time, result)
            }
            val analysis = engine.buildFinalAnalysis(EncoderSetup(EncoderExercise.PULL_UP, 10.0))!!
            val reps = analysis.repetitions.filter { it.quality == RepetitionQuality.VALID }
            assertEquals("Pull-up reps at ${60 / stride} fps", 3, reps.size)
            for (rep in reps) assertEquals(0.54, requireNotNull(rep.metric(EncoderMetricKey.ROM)?.value), 0.025)
        }
    }

    @Test
    fun bundledCmjHasOneClearFlightBetweenToeContacts() {
        val frames = decodeDemoFrames(resolveDemoMp4("demo_cmj_sample.mp4"))
        assertEquals(120, frames.size)
        // The dark outsole touches the pale platform at y=534, including during toe-off.
        val airborne = frames.indices.filter { index ->
            val frame = frames[index].second
            (530..533).all { y ->
                (125..245).all { x -> (frame.pixels[y * frame.width + x].toInt() and 0xff) > 85 }
            }
        }
        assertEquals((50..78).toList(), airborne)
    }

    @Test
    fun `2_grinding_heavy_rep_with_mid_concentric_sticking_point`() {
        println("=== TEST 2: HEAVY GRINDING SQUAT WITH MID-CONCENTRIC STICKING POINT ===")
        val fps = 30
        val dtUs = 1_000_000L / fps
        val origin = ImagePoint(320.0, 120.0)
        val cal = MetricCalibrator.create(0, ImagePoint(275.0, 120.0), ImagePoint(365.0, 120.0), 0.45)

        // Build a heavy 95% 1RM squat:
        // Descent: 0 -> -0.60 m in 1.2 s
        // Pause: 0.2 s at -0.60 m
        // Concentric part 1: -0.60 -> -0.35 m in 0.60 s (~0.42 m/s)
        // STICKING POINT: bar barely inches up from -0.35 -> -0.34 m over 0.25 s (~0.04 m/s -> below exit 0.04 m/s!)
        // Concentric part 2 (lockout): -0.34 -> 0.0 m in 0.75 s (~0.45 m/s)
        // Lockout hold: 0.50 s at 0.0 m
        val samples = mutableListOf<Pair<Long, Double>>()
        var ts = 0L
        fun addCosine(durSec: Double, y0: Double, y1: Double) {
            val steps = (durSec * fps).roundToInt().coerceAtLeast(1)
            for (k in 1..steps) {
                ts += dtUs
                val u = k.toDouble() / steps
                val y = y0 + (y1 - y0) * (0.5 - 0.5 * cos(PI * u))
                samples += ts to y
            }
        }
        fun addLinear(durSec: Double, y0: Double, y1: Double) {
            val steps = (durSec * fps).roundToInt().coerceAtLeast(1)
            for (k in 1..steps) {
                ts += dtUs
                val u = k.toDouble() / steps
                samples += ts to (y0 + (y1 - y0) * u)
            }
        }

        addLinear(0.3, 0.0, 0.0)
        addCosine(1.2, 0.0, -0.60)
        addLinear(0.2, -0.60, -0.60)
        addCosine(0.55, -0.60, -0.35)
        addLinear(0.26, -0.35, -0.342) // Sticking point (~0.03 m/s for 260 ms!)
        addCosine(0.70, -0.342, 0.0)
        addLinear(0.6, 0.0, 0.0)

        // True total concentric duration = 0.55 + 0.26 + 0.70 = 1.51 s over 0.60 m -> true MCV ≈ 0.397 m/s!
        val trueMcv = 0.60 / 1.51

        val engine = LiveEncoderEngine(
            exercise = EncoderExercise.SQUAT,
            calibration = cal,
            origin = origin,
            alertConfig = LiveEncoderAlertConfig(minVelocityMps = 0.45, maxVelocityLossPercent = 20.0),
        )
        val emitted = mutableListOf<LiveEncoderRep>()
        for ((t, y) in samples) {
            val pxY = origin.y - y / cal.metersPerPixel
            val tr = fakeTrackingResult(t, ImagePoint(origin.x, pxY))
            engine.processFrame(t, tr).newlyCompletedRep?.let(emitted::add)
        }
        val offline = engine.buildFinalAnalysis(EncoderSetup(EncoderExercise.SQUAT, 150.0))!!

        println("  True grinding MCV=${"%.3f".format(trueMcv)} m/s, ROM=60.0cm")
        println("  LIVE    emitted=${emitted.size}: " + emitted.joinToString { r ->
            "#${r.repNumber} MCV=${"%.3f".format(r.mcvMps)} ROM=${"%.1f".format(r.romMeters * 100)}cm concT=${"%.2f".format(r.concentricTimeSec)}s alert=${r.alertKind}"
        })
        println("  OFFLINE reps=${offline.repetitions.size}: " + offline.repetitions.joinToString { r ->
            "#${r.ordinal + 1} MCV=${"%.3f".format(r.metric(EncoderMetricKey.MCV)?.value ?: -1.0)} ROM=${"%.1f".format((r.metric(EncoderMetricKey.ROM)?.value ?: 0.0) * 100)}cm"
        })

        assertEquals("Sticking point must NOT split 1 grinding rep into multiple or truncate it", 1, emitted.size)
        assertTrue(
            "Grinding rep ROM should be full ~60cm (not truncated at sticking point ~25cm!), got ${emitted[0].romMeters * 100}cm",
            emitted[0].romMeters >= 0.50,
        )
        assertTrue(
            "Grinding rep MCV should be close to true ${"%.3f".format(trueMcv)} m/s, got ${emitted[0].mcvMps}",
            abs(emitted[0].mcvMps - trueMcv) <= 0.08,
        )
    }

    @Test
    fun `3_explosive_touch_and_go_bench_press_with_blur_30fps_and_60fps`() {
        println("=== TEST 3: EXPLOSIVE TOUCH-AND-GO BENCH PRESS (1.15 m/s + MOTION BLUR) ===")
        for (fps in listOf(60, 30)) {
            val frames = renderSyntheticSet(
                width = 640,
                height = 360,
                fps = fps,
                romMeters = 0.42,
                repSpecs = listOf(
                    0.70 to 0.36, // 1.17 m/s
                    0.70 to 0.38, // 1.11 m/s
                    0.72 to 0.42, // 1.00 m/s
                    0.75 to 0.48, // 0.88 m/s
                    0.78 to 0.55, // 0.76 m/s
                ),
                bottomPauseSec = 0.04,
                topPauseSec = 0.0, // True touch-and-go!
                plateDiameterPx = 74.0,
                motionBlurStrength = 0.55,
            )
            val det = (GeometricPlateDetector().detectAutomatic(frames.first().frame) as PlateDetectionOutcome.Found).detection
            val cal = MetricCalibrator.createFromEllipse(
                frameIndex = 0,
                center = det.center,
                perspective = det.perspectiveModel() ?: PlanePerspectiveModel(det.diameterPx, det.diameterPx, 0.0),
                referenceLengthM = 0.45,
                endpointAngleRadians = det.ellipseAngleRadians,
            )
            val tracker = PyramidalKltMotionTracker(
                config = PyramidalKltMotionTracker.Config(
                    targetEllipse = PlateEllipseTarget(
                        max(det.ellipseMajorAxisPx, det.ellipseMinorAxisPx) / 2.0,
                        min(det.ellipseMajorAxisPx, det.ellipseMinorAxisPx) / 2.0,
                        det.ellipseAngleRadians,
                    ),
                    enableCircularReanchor = true,
                    reanchorIntervalFrames = 2,
                ),
            )
            val engine = LiveEncoderEngine(
                exercise = EncoderExercise.BENCH_PRESS,
                calibration = cal,
                origin = det.center,
                alertConfig = LiveEncoderAlertConfig(minVelocityMps = 0.85, maxVelocityLossPercent = 20.0),
            )
            val emitted = mutableListOf<LiveEncoderRep>()
            var lost = 0
            frames.forEachIndexed { idx, f ->
                val res = if (idx == 0) tracker.initialize(f.frame, f.tsUs, det.center) else tracker.track(f.frame, f.tsUs)
                if (res.sample.status == TrackingStatus.LOST) lost++
                engine.processFrame(f.tsUs, res).newlyCompletedRep?.let(emitted::add)
            }
            val expectedMcvs = listOf(0.42 / 0.36, 0.42 / 0.38, 0.42 / 0.42, 0.42 / 0.48, 0.42 / 0.55)
            println("  [${fps}fps] lost=$lost reps=${emitted.size}/5: " + emitted.mapIndexed { i, r ->
                "#${r.repNumber}=${"%.2f".format(r.mcvMps)}(true=${"%.2f".format(expectedMcvs.getOrElse(i) { 0.0 })},VL=${"%.0f".format(r.velocityLossPercent)}%,${r.alertKind})"
            }.joinToString(" | "))
            assertEquals("${fps}fps lost frames", 0, lost)
            assertEquals("${fps}fps all 5 touch-and-go reps detected", 5, emitted.size)
            emitted.forEachIndexed { i, rep ->
                val err = abs(rep.mcvMps - expectedMcvs[i])
                assertTrue("${fps}fps rep ${i + 1} MCV err=$err (live=${rep.mcvMps}, true=${expectedMcvs[i]})", err <= 0.14)
            }
            // Rep 4 or 5 must trigger velocity loss >= 20% and Rep 5 must trigger below minVelocity 0.85
            assertTrue("${fps}fps rep 5 alert triggered", emitted.last().alertKind == LiveRepAlertKind.BOTH)
        }
    }

    @Test
    fun `4_vfr_frame_drops_and_jitter_at_30fps_stays_accurate`() {
        println("=== TEST 4: VFR JITTER & 15% RANDOM FRAME DROPS AT 30 FPS ===")
        val baseFrames = renderSyntheticSet(
            width = 640,
            height = 360,
            fps = 30,
            romMeters = 0.55,
            repSpecs = listOf(
                0.90 to 0.65, // 0.85 m/s
                0.90 to 0.78, // 0.71 m/s
                0.95 to 1.00, // 0.55 m/s (>20% loss)
                1.00 to 1.25, // 0.44 m/s (<0.50 m/s & >20% loss)
            ),
            bottomPauseSec = 0.12,
            topPauseSec = 0.35,
            plateDiameterPx = 72.0,
            motionBlurStrength = 0.35,
        )
        // Drop ~14% of frames deterministically (never frame 0) and add +/- 4 ms timestamp jitter
        val jittered = baseFrames.filterIndexed { idx, _ -> idx == 0 || (idx % 7 != 3) }
            .mapIndexed { i, f ->
                val jitterUs = if (i == 0) 0L else ((i * 19937 % 7) - 3) * 1_000L
                f.copy(tsUs = (f.tsUs + jitterUs).coerceAtLeast(i.toLong() * 1_000L))
            }

        val det = (GeometricPlateDetector().detectAutomatic(jittered.first().frame) as PlateDetectionOutcome.Found).detection
        val cal = MetricCalibrator.createFromEllipse(
            frameIndex = 0,
            center = det.center,
            perspective = det.perspectiveModel() ?: PlanePerspectiveModel(det.diameterPx, det.diameterPx, 0.0),
            referenceLengthM = 0.45,
            endpointAngleRadians = det.ellipseAngleRadians,
        )
        val tracker = PyramidalKltMotionTracker(
            config = PyramidalKltMotionTracker.Config(
                targetEllipse = PlateEllipseTarget(det.diameterPx / 2.0, det.diameterPx / 2.0, det.ellipseAngleRadians),
                enableCircularReanchor = true,
                reanchorIntervalFrames = 2,
            ),
        )
        val engine = LiveEncoderEngine(
            exercise = EncoderExercise.SQUAT,
            calibration = cal,
            origin = det.center,
            alertConfig = LiveEncoderAlertConfig(minVelocityMps = 0.50, maxVelocityLossPercent = 20.0),
        )
        val emitted = mutableListOf<LiveEncoderRep>()
        var lost = 0
        jittered.forEachIndexed { idx, f ->
            val res = if (idx == 0) tracker.initialize(f.frame, f.tsUs, det.center) else tracker.track(f.frame, f.tsUs)
            if (res.sample.status == TrackingStatus.LOST) lost++
            engine.processFrame(f.tsUs, res).newlyCompletedRep?.let(emitted::add)
        }
        println("  dropped=${baseFrames.size - jittered.size}/${baseFrames.size} lost=$lost reps=${emitted.size}/4 | " +
            emitted.joinToString { "#${it.repNumber}=${"%.2f".format(it.mcvMps)}(VL=${"%.0f".format(it.velocityLossPercent)}%,${it.alertKind})" })

        assertEquals(0, lost)
        assertEquals(4, emitted.size)
        assertEquals(LiveRepAlertKind.NONE, emitted[0].alertKind)
        assertTrue("Rep 3 should trigger velocity loss alert", emitted[2].alertKind == LiveRepAlertKind.VELOCITY_LOSS_EXCEEDED || emitted[2].alertKind == LiveRepAlertKind.BOTH)
        assertEquals("Rep 4 should trigger BOTH cutoff alerts", LiveRepAlertKind.BOTH, emitted[3].alertKind)
    }

    @Test
    fun `5_oblique_angle_partial_rack_occlusion_and_front_camera_mirror`() {
        println("=== TEST 5: OBLIQUE 30deg + RACK OCCLUSION + FRONT-CAMERA MIRROR (30fps) ===")
        val width = 640
        val height = 360
        val fps = 30
        val romMeters = 0.55
        val concSec = 0.72 // true MCV = 0.764 m/s
        val eccSec = 0.90
        val trueMcv = romMeters / concSec
        val frames = renderObliqueFrames(
            width = width,
            height = height,
            fps = fps,
            reps = 3,
            romMeters = romMeters,
            eccSec = eccSec,
            concSec = concSec,
            yawDeg = 30.0,
            pitchDeg = 12.0,
            fgRackOffsetPx = 22.0,
            mirrorHorizontal = true,
        )

        val detOutcome = GeometricPlateDetector().detectAutomatic(frames.first().frame)
        val det = (detOutcome as? PlateDetectionOutcome.Found)?.detection
            ?: (GeometricPlateDetector().detectAssisted(frames.first().frame, ImagePoint(width * 0.5, height * 0.28)) as PlateDetectionOutcome.Found).detection

        val cal = MetricCalibrator.createFromEllipse(
            frameIndex = 0,
            center = det.center,
            perspective = det.perspectiveModel() ?: PlanePerspectiveModel(det.ellipseMajorAxisPx, det.ellipseMinorAxisPx, det.ellipseAngleRadians),
            referenceLengthM = 0.45,
            endpointAngleRadians = det.ellipseAngleRadians,
        )
        val tracker = PyramidalKltMotionTracker(
            config = PyramidalKltMotionTracker.Config(
                targetEllipse = PlateEllipseTarget(
                    max(det.ellipseMajorAxisPx, det.ellipseMinorAxisPx) / 2.0,
                    min(det.ellipseMajorAxisPx, det.ellipseMinorAxisPx) / 2.0,
                    det.ellipseAngleRadians,
                ),
                enableCircularReanchor = true,
                reanchorIntervalFrames = 2,
            ),
        )
        val engine = LiveEncoderEngine(EncoderExercise.SQUAT, cal, det.center)
        val emitted = mutableListOf<LiveEncoderRep>()
        var lost = 0
        frames.forEachIndexed { idx, f ->
            val res = if (idx == 0) tracker.initialize(f.frame, f.tsUs, det.center) else tracker.track(f.frame, f.tsUs)
            if (res.sample.status == TrackingStatus.LOST) lost++
            engine.processFrame(f.tsUs, res).newlyCompletedRep?.let(emitted::add)
        }
        val meanMcv = emitted.map { it.mcvMps }.average()
        val mcvErr = abs(meanMcv - trueMcv)
        println("  det persp=${"%.2f".format(det.perspectiveRatio)} lost=$lost reps=${emitted.size}/3 | meanMCV=${"%.3f".format(meanMcv)} vs true=${"%.3f".format(trueMcv)} (err=${"%.3f".format(mcvErr)} m/s)")
        assertEquals(0, lost)
        assertEquals(3, emitted.size)
        assertTrue("Oblique+occluded+mirrored MCV error $mcvErr should be <= 0.08 m/s", mcvErr <= 0.08)
    }

    @Test
    fun `6_live_progressive_3_load_ramp_into_1RM_profile_accuracy`() {
        println("=== TEST 6: LIVE 3-LOAD PROGRESSIVE RAMP -> LVP 1RM ESTIMATION ===")
        // True Bench Press linear L-V relationship: v(load) = 1.40 - 0.01 * load
        // At MVT = 0.17 m/s -> True 1RM = (1.40 - 0.17) / 0.01 = 123.0 kg
        val true1RmKg = 123.0
        val loads = listOf(60.0 to 0.80, 80.0 to 0.60, 100.0 to 0.40)
        val observations = mutableListOf<LvpLoadPoint>()
        val rom = 0.40

        for ((idx, pair) in loads.withIndex()) {
            val (loadKg, targetVel) = pair
            val concSec = rom / targetVel
            val frames = renderSyntheticSet(
                width = 640,
                height = 360,
                fps = 30,
                romMeters = rom,
                repSpecs = listOf(0.80 to concSec, 0.85 to (concSec * 1.08)),
                bottomPauseSec = 0.10,
                topPauseSec = 0.35,
                plateDiameterPx = 74.0,
                motionBlurStrength = 0.30,
            )
            val det = (GeometricPlateDetector().detectAutomatic(frames.first().frame) as PlateDetectionOutcome.Found).detection
            val cal = MetricCalibrator.createFromEllipse(
                frameIndex = 0,
                center = det.center,
                perspective = det.perspectiveModel() ?: PlanePerspectiveModel(det.diameterPx, det.diameterPx, 0.0),
                referenceLengthM = 0.45,
                endpointAngleRadians = det.ellipseAngleRadians,
            )
            val tracker = PyramidalKltMotionTracker(
                config = PyramidalKltMotionTracker.Config(
                    targetEllipse = PlateEllipseTarget(det.diameterPx / 2.0, det.diameterPx / 2.0, det.ellipseAngleRadians),
                    enableCircularReanchor = true,
                    reanchorIntervalFrames = 2,
                ),
            )
            val engine = LiveEncoderEngine(EncoderExercise.BENCH_PRESS, cal, det.center)
            frames.forEachIndexed { fIdx, f ->
                val res = if (fIdx == 0) tracker.initialize(f.frame, f.tsUs, det.center) else tracker.track(f.frame, f.tsUs)
                engine.processFrame(f.tsUs, res)
            }
            val finalAnalysis = engine.buildFinalAnalysis(EncoderSetup(EncoderExercise.BENCH_PRESS, loadKg))!!
            val bestMcv = finalAnalysis.bestMcv
            assertNotNull("Expected valid bestMcv for $loadKg kg", bestMcv)
            println("  Load=${loadKg.toInt()}kg -> liveBestMcv=${"%.3f".format(bestMcv)} m/s (target=${"%.3f".format(targetVel)})")
            observations += LvpLoadPoint(
                sessionId = idx + 1L,
                externalLoadKg = loadKg,
                effectiveLoadKg = loadKg,
                bestMcvMps = bestMcv!!,
                dateTime = 1_000_000L + idx * 120_000L,
                sessionCountAtLoad = 1,
            )
        }

        val profile = LoadVelocityProfileEngine.compute(
            exercise = EncoderExercise.BENCH_PRESS,
            points = observations,
            mvtMps = 0.17,
        )
        assertTrue("Expected Valid LVP profile, got $profile", profile is LvpComputationResult.Valid)
        val valid = profile as LvpComputationResult.Valid
        println("  LVP result: est1RM=${"%.1f".format(valid.estimatedExternal1RmKg)}kg (true=${true1RmKg}kg) R2=${valid.rSquared?.let { "%.4f".format(it) }}")
        val errKg = abs(valid.estimatedExternal1RmKg - true1RmKg)
        assertTrue("Estimated 1RM error should be <= 6 kg, got $errKg kg", errKg <= 6.0)
        assertTrue("R² should be >= 0.97, got ${valid.rSquared}", (valid.rSquared ?: 0.0) >= 0.97)
    }

    @Test
    fun `7_deadlift_concentric_first_with_knee_sticking_point_emits_at_lockout`() {
        println("=== TEST 7: HEAVY DEADLIFT WITH KNEE-HEIGHT STICKING POINT (30fps) ===")
        val fps = 30
        val dtUs = 1_000_000L / fps
        val origin = ImagePoint(320.0, 280.0)
        val cal = MetricCalibrator.create(0, ImagePoint(275.0, 280.0), ImagePoint(365.0, 280.0), 0.45)

        val samples = mutableListOf<Pair<Long, Double>>()
        var ts = 0L
        fun addCosine(durSec: Double, y0: Double, y1: Double) {
            val steps = (durSec * fps).roundToInt().coerceAtLeast(1)
            for (k in 1..steps) {
                ts += dtUs
                val u = k.toDouble() / steps
                samples += ts to (y0 + (y1 - y0) * (0.5 - 0.5 * cos(PI * u)))
            }
        }
        fun addLinear(durSec: Double, y0: Double, y1: Double) {
            val steps = (durSec * fps).roundToInt().coerceAtLeast(1)
            for (k in 1..steps) {
                ts += dtUs
                val u = k.toDouble() / steps
                samples += ts to (y0 + (y1 - y0) * u)
            }
        }

        // Rest -> pull 0..0.22 m (knee) -> 220 ms sticking grind -> pull 0.22..0.52 m (lockout) -> hold 300 ms -> lower
        addLinear(0.3, 0.0, 0.0)
        addCosine(0.45, 0.0, 0.22)
        addLinear(0.22, 0.22, 0.226)
        val lockoutTimeBeforeHoldUs: Long
        addCosine(0.50, 0.226, 0.52)
        lockoutTimeBeforeHoldUs = ts
        addLinear(0.35, 0.52, 0.52)
        addCosine(0.70, 0.52, 0.0)
        addLinear(0.3, 0.0, 0.0)

        val trueMcv = 0.52 / (0.45 + 0.22 + 0.50) // ~0.444 m/s
        val engine = LiveEncoderEngine(EncoderExercise.DEADLIFT, cal, origin)
        val emitted = mutableListOf<LiveEncoderRep>()
        for ((t, y) in samples) {
            val pxY = origin.y - y / cal.metersPerPixel
            engine.processFrame(t, fakeTrackingResult(t, ImagePoint(origin.x, pxY))).newlyCompletedRep?.let(emitted::add)
        }
        val lagMs = emitted.firstOrNull()?.let { (it.completedTimestampUs - lockoutTimeBeforeHoldUs) / 1_000.0 }
        println("  Deadlift trueMCV=${"%.3f".format(trueMcv)} | emitted=${emitted.size}: " + emitted.joinToString { r ->
            "#${r.repNumber} MCV=${"%.3f".format(r.mcvMps)} ROM=${"%.1f".format(r.romMeters * 100)}cm lagAfterLockout=${"%.0f".format(lagMs ?: -1.0)}ms"
        })
        assertEquals(1, emitted.size)
        assertTrue("Deadlift ROM should be full ~52cm, got ${emitted[0].romMeters * 100}cm", emitted[0].romMeters >= 0.45)
        assertTrue("Deadlift MCV err <= 0.06 m/s (live=${emitted[0].mcvMps}, true=$trueMcv)", abs(emitted[0].mcvMps - trueMcv) <= 0.06)
        assertTrue("Announcement should happen right at lockout (<350ms), got ${lagMs}ms", lagMs != null && lagMs in 0.0..350.0)
    }

    @Test
    fun `8_squat_unrack_walkout_and_rerack_do_not_trigger_false_reps_live_or_saved`() {
        println("=== TEST 8: SQUAT UNRACK (10cm DIP + 11cm LIFT) + 3 REAL 55cm REPS + RERACK ===")
        val fps = 30
        val dtUs = 1_000_000L / fps
        val origin = ImagePoint(320.0, 120.0)
        val cal = MetricCalibrator.create(0, ImagePoint(275.0, 120.0), ImagePoint(365.0, 120.0), 0.45)

        val samples = mutableListOf<Pair<Long, Double>>()
        var ts = 0L
        fun addCos(durSec: Double, y0: Double, y1: Double) {
            val steps = (durSec * fps).roundToInt().coerceAtLeast(1)
            for (k in 1..steps) {
                ts += dtUs
                val u = k.toDouble() / steps
                samples += ts to (y0 + (y1 - y0) * (0.5 - 0.5 * cos(PI * u)))
            }
        }
        fun addHold(durSec: Double, y: Double) {
            val steps = (durSec * fps).roundToInt().coerceAtLeast(1)
            repeat(steps) {
                ts += dtUs
                samples += ts to y
            }
        }

        // Unrack from J-cups: dip 10 cm under bar, stand up 11 cm, walkout bounce 5 cm
        addHold(0.3, 0.0)
        addCos(0.35, 0.0, -0.10)
        addCos(0.30, -0.10, 0.01)
        addHold(0.5, 0.01)
        addCos(0.25, 0.01, -0.04)
        addCos(0.25, -0.04, 0.0)
        addHold(0.4, 0.0)
        // 3 real squats (55 cm ROM, progressively fatiguing)
        for (conc in listOf(0.65, 0.78, 0.95)) {
            addCos(0.90, 0.0, -0.55)
            addHold(0.10, -0.55)
            addCos(conc, -0.55, 0.0)
            addHold(0.40, 0.0)
        }
        // Re-rack drop 9 cm into J-cups
        addCos(0.35, 0.0, -0.09)
        addHold(0.5, -0.09)

        val engine = LiveEncoderEngine(EncoderExercise.SQUAT, cal, origin)
        val emitted = mutableListOf<LiveEncoderRep>()
        for ((t, y) in samples) {
            val pxY = origin.y - y / cal.metersPerPixel
            engine.processFrame(t, fakeTrackingResult(t, ImagePoint(origin.x, pxY))).newlyCompletedRep?.let(emitted::add)
        }
        val finalAnalysis = engine.buildFinalAnalysis(EncoderSetup(EncoderExercise.SQUAT, 100.0))!!
        println("  LIVE reps=${emitted.size}/3: " + emitted.joinToString { "#${it.repNumber}=${"%.2f".format(it.mcvMps)}(ROM=${"%.0f".format(it.romMeters * 100)}cm)" })
        println("  SAVED offline reps=${finalAnalysis.repetitions.size}/3 | bestMcv=${finalAnalysis.bestMcv?.let { "%.3f".format(it) }}")

        assertEquals("Unrack & rerack must NOT create phantom live reps", 3, emitted.size)
        assertEquals("Saved offline analysis must also ignore unrack (live/saved parity)", 3, finalAnalysis.repetitions.size)
        assertTrue("Rep 1 must be real 55cm squat (not unrack)", emitted[0].romMeters >= 0.48)
    }

    @Test
    fun `9_short_rom_arched_bench_press_16cm_accepted_while_8cm_unrack_ignored`() {
        println("=== TEST 9: SHORT-ROM ARCHED BENCH PRESS (16cm) + 8cm UNRACK ===")
        val fps = 30
        val dtUs = 1_000_000L / fps
        val origin = ImagePoint(320.0, 140.0)
        val cal = MetricCalibrator.create(0, ImagePoint(275.0, 140.0), ImagePoint(365.0, 140.0), 0.45)

        val samples = mutableListOf<Pair<Long, Double>>()
        var ts = 0L
        fun addCos(durSec: Double, y0: Double, y1: Double) {
            val steps = (durSec * fps).roundToInt().coerceAtLeast(1)
            for (k in 1..steps) {
                ts += dtUs
                val u = k.toDouble() / steps
                samples += ts to (y0 + (y1 - y0) * (0.5 - 0.5 * cos(PI * u)))
            }
        }
        fun addHold(durSec: Double, y: Double) {
            repeat((durSec * fps).roundToInt().coerceAtLeast(1)) {
                ts += dtUs
                samples += ts to y
            }
        }

        // 8 cm unrack dip+lift
        addHold(0.3, 0.0)
        addCos(0.30, 0.0, -0.08)
        addCos(0.30, -0.08, 0.0)
        addHold(0.4, 0.0)
        // 3 valid arched bench press reps with 16 cm ROM
        repeat(3) {
            addCos(0.55, 0.0, -0.16)
            addHold(0.10, -0.16)
            addCos(0.35, -0.16, 0.0)
            addHold(0.35, 0.0)
        }

        val engine = LiveEncoderEngine(EncoderExercise.BENCH_PRESS, cal, origin)
        val emitted = mutableListOf<LiveEncoderRep>()
        for ((t, y) in samples) {
            val pxY = origin.y - y / cal.metersPerPixel
            engine.processFrame(t, fakeTrackingResult(t, ImagePoint(origin.x, pxY))).newlyCompletedRep?.let(emitted::add)
        }
        println("  Bench arched 16cm reps=${emitted.size}/3: " + emitted.joinToString { "#${it.repNumber}=${"%.2f".format(it.mcvMps)}(ROM=${"%.1f".format(it.romMeters * 100)}cm)" })
        assertEquals(3, emitted.size)
        emitted.forEach { assertTrue(it.romMeters in 0.13..0.20) }
    }

    @Test
    fun `10_mid_set_passerby_occlusion_loss_and_recovery_continues_counting_cleanly`() {
        println("=== TEST 10: MID-SET OCCLUSION (TRACKING LOST) + RECOVERY ===")
        val fps = 30
        val dtUs = 1_000_000L / fps
        val origin = ImagePoint(320.0, 120.0)
        val cal = MetricCalibrator.create(0, ImagePoint(275.0, 120.0), ImagePoint(365.0, 120.0), 0.45)

        val engine = LiveEncoderEngine(EncoderExercise.SQUAT, cal, origin)
        val emitted = mutableListOf<LiveEncoderRep>()
        var ts = 0L
        fun feedCos(durSec: Double, y0: Double, y1: Double, lost: Boolean = false) {
            val steps = (durSec * fps).roundToInt().coerceAtLeast(1)
            for (k in 1..steps) {
                ts += dtUs
                val u = k.toDouble() / steps
                val y = y0 + (y1 - y0) * (0.5 - 0.5 * cos(PI * u))
                val tr = if (lost) {
                    TrackingResult(
                        sample = TrackingSample(ts, null, 0.0, TrackingStatus.LOST),
                        region = null,
                        featurePoints = emptyList(),
                        diagnostics = TrackingDiagnostics(0, 0, 0, 0.0, 0.0),
                    )
                } else {
                    fakeTrackingResult(ts, ImagePoint(origin.x, origin.y - y / cal.metersPerPixel))
                }
                engine.processFrame(ts, tr).newlyCompletedRep?.let(emitted::add)
            }
        }

        // Rep 1 clean
        feedCos(0.3, 0.0, 0.0)
        feedCos(0.85, 0.0, -0.50)
        feedCos(0.65, -0.50, 0.0)
        feedCos(0.35, 0.0, 0.0)
        // Passerby blocks camera for 0.30 s (9 frames LOST) while bar is resting at top
        feedCos(0.30, 0.0, 0.0, lost = true)
        // Tracking re-acquired -> Rep 2 & Rep 3 continue seamlessly!
        feedCos(0.30, 0.0, 0.0)
        feedCos(0.85, 0.0, -0.50)
        feedCos(0.75, -0.50, 0.0)
        feedCos(0.35, 0.0, 0.0)
        feedCos(0.90, 0.0, -0.50)
        feedCos(0.90, -0.50, 0.0)
        feedCos(0.40, 0.0, 0.0)

        println("  After mid-set occlusion recovery reps=${emitted.size}/3: " + emitted.joinToString { "#${it.repNumber}=${"%.2f".format(it.mcvMps)}" })
        assertEquals(3, emitted.size)
        assertTrue(emitted[0].mcvMps > emitted[1].mcvMps && emitted[1].mcvMps > emitted[2].mcvMps)
    }

    // --- Helpers ---------------------------------------------------------------------------------

    private data class RenderedFrame(val tsUs: Long, val frame: GrayFrame)

    private fun fakeTrackingResult(tsUs: Long, pt: ImagePoint): TrackingResult = TrackingResult(
        sample = TrackingSample(tsUs, pt, 0.94, TrackingStatus.TRACKING),
        region = null,
        featurePoints = emptyList(),
        diagnostics = TrackingDiagnostics(32, 30, 28, 0.2, 0.6),
    )

    private fun renderSyntheticSet(
        width: Int,
        height: Int,
        fps: Int,
        romMeters: Double,
        repSpecs: List<Pair<Double, Double>>, // (eccentricSec, concentricSec)
        bottomPauseSec: Double,
        topPauseSec: Double,
        plateDiameterPx: Double,
        motionBlurStrength: Double,
    ): List<RenderedFrame> {
        val pxPerM = plateDiameterPx / 0.45
        val topY = height * 0.28
        val centerX = width * 0.50
        val dtSec = 1.0 / fps
        val dtUs = (1_000_000.0 / fps).roundToInt().toLong()

        data class PhaseSeg(val durSec: Double, val y0: Double, val y1: Double, val cosine: Boolean)
        val segs = mutableListOf<PhaseSeg>()
        segs += PhaseSeg(0.30, 0.0, 0.0, false)
        repSpecs.forEachIndexed { idx, (ecc, conc) ->
            segs += PhaseSeg(ecc, 0.0, romMeters, true)
            if (bottomPauseSec > 0.0) segs += PhaseSeg(bottomPauseSec, romMeters, romMeters, false)
            segs += PhaseSeg(conc, romMeters, 0.0, true)
            if (topPauseSec > 0.0 && idx < repSpecs.lastIndex) segs += PhaseSeg(topPauseSec, 0.0, 0.0, false)
        }
        segs += PhaseSeg(0.45, 0.0, 0.0, false)

        val totalSec = segs.sumOf { it.durSec }
        val count = (totalSec * fps).roundToInt()
        val out = ArrayList<RenderedFrame>(count)
        for (i in 0 until count) {
            var t = i * dtSec
            var seg = segs.last()
            for (s in segs) {
                if (t <= s.durSec) {
                    seg = s
                    break
                }
                t -= s.durSec
            }
            val u = (t / seg.durSec.coerceAtLeast(1e-6)).coerceIn(0.0, 1.0)
            val yDownM = if (seg.cosine) seg.y0 + (seg.y1 - seg.y0) * (0.5 - 0.5 * cos(PI * u)) else seg.y0
            val vMps = if (seg.cosine) abs(seg.y1 - seg.y0) * (0.5 * PI / seg.durSec) * sin(PI * u) else 0.0
            val cx = centerX + sin(yDownM / romMeters * PI) * (0.012 * pxPerM)
            val cy = topY + yDownM * pxPerM
            val blurHalf = vMps * pxPerM * dtSec * motionBlurStrength * 0.5
            out += RenderedFrame(
                tsUs = i * dtUs,
                frame = renderPlateFrame(width, height, cx, cy, plateDiameterPx / 2.0, i * 0.04, blurHalf, i),
            )
        }
        return out
    }

    private fun renderPlateFrame(
        width: Int,
        height: Int,
        plateCx: Double,
        plateCy: Double,
        plateRadius: Double,
        plateAngle: Double,
        blurHalfSpanPx: Double,
        seed: Int,
    ): GrayFrame {
        val pixels = ByteArray(width * height)
        val cosA = cos(plateAngle)
        val sinA = sin(plateAngle)
        val taps = if (blurHalfSpanPx >= 0.75) 5 else 1
        val u1 = (width * 0.455).toInt()
        val u2 = (width * 0.545).toInt()
        val hw = 4
        val rOuter = plateRadius + 0.75
        val rOuterSq = rOuter * rOuter
        val rInnerEdge = plateRadius - 0.75
        val minPlateX = (plateCx - rOuter).toInt() - 1
        val maxPlateX = (plateCx + rOuter).toInt() + 1
        val minPlateY = (plateCy - rOuter - blurHalfSpanPx).toInt() - 1
        val maxPlateY = (plateCy + rOuter + blurHalfSpanPx).toInt() + 1
        val invTaps = 1.0 / taps
        for (y in 0 until height) {
            val row = y * width
            val baseBg = if (y > height * 0.85) 115.0 else 182.0 + (y.toDouble() / height) * 18.0
            val yInHole = (y % 14) in 5..8
            val yNearPlate = y in minPlateY..maxPlateY
            for (x in 0 until width) {
                val bg = if (abs(x - u1) <= hw || abs(x - u2) <= hw) {
                    if (yInHole && (abs(x - u1) <= 2 || abs(x - u2) <= 2)) 195.0 else 58.0
                } else {
                    baseBg
                }
                val avgVal = if (!yNearPlate || x < minPlateX || x > maxPlateX) {
                    bg
                } else {
                    var acc = 0.0
                    val dx = x - plateCx
                    val dxSq = dx * dx
                    for (t in 0 until taps) {
                        val f = if (taps == 1) 0.0 else (t.toDouble() / (taps - 1) - 0.5) * 2.0
                        val dy = y - (plateCy + f * blurHalfSpanPx)
                        val rSq = dxSq + dy * dy
                        val v = if (rSq <= rOuterSq) {
                            val r = sqrt(rSq)
                            val rx = dx * cosA + dy * sinA
                            val ry = -dx * sinA + dy * cosA
                            val nr = r / plateRadius
                            val plateV = when {
                                nr < 0.16 -> 168.0
                                nr < 0.24 -> 62.0
                                nr < 0.84 -> 42.0 + sin(rx * 0.42) * cos(ry * 0.42) * 22.0 +
                                    if (abs(ry) < plateRadius * 0.14 && abs(rx) in (plateRadius * 0.30)..(plateRadius * 0.72)) 48.0 else 0.0
                                else -> 32.0
                            }
                            if (r >= rInnerEdge) {
                                val blend = ((r - rInnerEdge) / 1.5).coerceIn(0.0, 1.0)
                                plateV * (1.0 - blend) + bg * blend
                            } else plateV
                        } else bg
                        acc += v
                    }
                    acc * invTaps
                }
                val h = ((x * 73856093) xor (y * 19349663) xor (seed * 83492791))
                val noise = ((h and 0xFF) * (2.0 / 255.0) - 1.0) * 4.0
                pixels[row + x] = (avgVal + noise).roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return GrayFrame(width, height, pixels)
    }

    private fun renderObliqueFrames(
        width: Int,
        height: Int,
        fps: Int,
        reps: Int,
        romMeters: Double,
        eccSec: Double,
        concSec: Double,
        yawDeg: Double,
        pitchDeg: Double,
        fgRackOffsetPx: Double,
        mirrorHorizontal: Boolean,
    ): List<RenderedFrame> {
        val unprojDiam = 80.0
        val radiusPx = unprojDiam / 2.0
        val scalePxPerM = unprojDiam / 0.45
        val yaw = Math.toRadians(yawDeg)
        val pitch = Math.toRadians(pitchDeg)
        val l11 = radiusPx * cos(yaw)
        val l21 = -radiusPx * sin(pitch) * sin(yaw)
        val l22 = radiusPx * cos(pitch)

        val topY = height * 0.28
        val centerX = width * 0.50
        val fgRackX = (centerX + fgRackOffsetPx).roundToInt()
        val dtSec = 1.0 / fps
        val dtUs = (1_000_000.0 / fps).roundToInt().toLong()
        val pause = 0.15
        val repDur = eccSec + pause + concSec + pause
        val leadIn = 0.30
        val totalSec = leadIn + reps * repDur + 0.40
        val count = (totalSec * fps).roundToInt()
        val out = ArrayList<RenderedFrame>(count)

        for (i in 0 until count) {
            val t = i * dtSec
            var yDownM = 0.0
            if (t >= leadIn && t < leadIn + reps * repDur) {
                val rt = (t - leadIn) % repDur
                yDownM = when {
                    rt < eccSec -> 0.5 * romMeters * (1.0 - cos(PI * rt / eccSec))
                    rt < eccSec + pause -> romMeters
                    rt < eccSec + pause + concSec -> 0.5 * romMeters * (1.0 + cos(PI * (rt - eccSec - pause) / concSec))
                    else -> 0.0
                }
            }
            val cx = centerX
            val cy = topY + scalePxPerM * cos(pitch) * yDownM
            val angle = i * 0.03
            val cosA = cos(angle)
            val sinA = sin(angle)
            val pixels = ByteArray(width * height)
            val boundPad = radiusPx + 4.0
            val minX = (cx - boundPad).toInt()
            val maxX = (cx + boundPad).toInt()
            val minY = (cy - boundPad).toInt()
            val maxY = (cy + boundPad).toInt()
            val invL11 = 1.0 / l11
            val invL22 = 1.0 / l22
            val l21OverL11 = l21 * invL11
            val maxNormRSq = (1.0 + 0.85 / radiusPx).let { it * it }
            for (y in 0 until height) {
                val row = y * width
                val bg = if (y > height * 0.85) 115.0 else 184.0
                val yInHole = (y % 14) in 5..8
                val yNear = y in minY..maxY
                for (x in 0 until width) {
                    val baseVal = if (abs(x - fgRackX) <= 4) {
                        if (yInHole && abs(x - fgRackX) <= 2) 195.0 else 155.0
                    } else if (!yNear || x < minX || x > maxX) {
                        bg
                    } else {
                        val dx = x - cx
                        val dy = y - cy
                        val uN = dx * invL11
                        val vN = (l21OverL11 * dx - dy) * invL22
                        val nrSq = uN * uN + vN * vN
                        if (nrSq <= maxNormRSq) {
                            val nr = sqrt(nrSq)
                            val sd = (nr - 1.0) * radiusPx
                            val pxL = uN * radiusPx
                            val pyL = vN * radiusPx
                            val rx = pxL * cosA + pyL * sinA
                            val ry = -pxL * sinA + pyL * cosA
                            val pV = when {
                                nr < 0.16 -> 165.0
                                nr < 0.24 -> 62.0
                                nr < 0.84 -> 42.0 + sin(rx * 0.42) * cos(ry * 0.42) * 22.0 +
                                    if (abs(ry) < radiusPx * 0.14 && abs(rx) in (radiusPx * 0.30)..(radiusPx * 0.72)) 48.0 else 0.0
                                else -> 32.0
                            }
                            if (sd >= -0.85) {
                                val blend = ((sd + 0.85) / 1.70).coerceIn(0.0, 1.0)
                                pV * (1.0 - blend) + bg * blend
                            } else pV
                        } else bg
                    }
                    val destX = if (mirrorHorizontal) width - 1 - x else x
                    val h = ((x * 73856093) xor (y * 19349663) xor (i * 83492791))
                    val noise = ((h and 0xFF) * (2.0 / 255.0) - 1.0) * 4.0
                    pixels[row + destX] = (baseVal + noise).roundToInt().coerceIn(0, 255).toByte()
                }
            }
            out += RenderedFrame(i * dtUs, GrayFrame(width, height, pixels))
        }
        return out
    }
}

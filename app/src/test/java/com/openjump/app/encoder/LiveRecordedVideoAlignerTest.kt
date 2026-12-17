package com.openjump.app.encoder

import com.openjump.app.measurement.MetricScale
import com.openjump.app.measurement.PlanePerspectiveModel
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.tracking.ImageRegion
import com.openjump.app.tracking.TrackingDiagnostics
import com.openjump.app.tracking.TrackingFrameResult
import com.openjump.app.tracking.TrackingResult
import com.openjump.app.tracking.TrackingSample
import com.openjump.app.tracking.TrackingStatus
import com.openjump.app.video.VideoFrameIndex
import com.openjump.app.video.export.TrajectoryTimeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveRecordedVideoAlignerTest {

    @Test
    fun `scales portrait tracking geometry to rotated 1080x1920 MP4 while keeping physical displacement invariant`() {
        // Live tracking frame: portrait 270x480
        // Recorded MP4: encoded 1920x1080 with rotationDegrees=90 -> presentation 1080x1920 (4x scale)
        val liveWidth = 270
        val liveHeight = 480
        val plateCenterLive = ImagePoint(135.0, 240.0)
        val perspectiveLive = PlanePerspectiveModel(majorAxisPx = 50.0, minorAxisPx = 40.0, angleRadians = 0.35)
        val liveCal = MetricScale.createFromEllipse(
            frameIndex = 0,
            center = plateCenterLive,
            perspective = perspectiveLive,
            referenceLengthM = 0.45,
        )

        val mp4FrameTimesUs = LongArray(20) { i -> i * 33_333L }
        val videoIndex = VideoFrameIndex(
            frameTimesUs = mp4FrameTimesUs,
            durationUs = mp4FrameTimesUs.last(),
            width = 1920,
            height = 1080,
            rotationDegrees = 90,
            mimeType = "video/avc",
        )

        val baseSensorUs = 1_000_000L
        val liveTracking = List(10) { i ->
            val y = 240.0 - i * 4.5
            sample(frameIndex = i, tsUs = baseSensorUs + i * 33_333L, x = 135.0, y = y)
        }

        val aligned = requireNotNull(
            LiveRecordedVideoAligner.align(
                calibration = liveCal,
                tracking = liveTracking,
                trackingWidth = liveWidth,
                trackingHeight = liveHeight,
                videoIndex = videoIndex,
                recordingStartSensorTsUs = baseSensorUs,
            ),
        )

        assertEquals(4.0, aligned.calibration.pointA.x / liveCal.pointA.x, 1e-6)
        assertEquals(4.0, aligned.calibration.pointA.y / liveCal.pointA.y, 1e-6)
        assertEquals(liveCal.metersPerPixel / 4.0, aligned.calibration.metersPerPixel, 1e-6)

        // Verify physical displacement magnitude matches bit-for-bit across spaces
        val liveStart = liveTracking.first().result.sample.point!!
        val liveEnd = liveTracking.last().result.sample.point!!
        val liveDisp = requireNotNull(liveCal.perspective).displacementToMeters(
            dxPx = liveEnd.x - liveStart.x,
            dyPx = liveEnd.y - liveStart.y,
            referenceLengthM = liveCal.referenceLengthM,
        )
        val alignedStart = aligned.tracking.first().result.sample.point!!
        val alignedEnd = aligned.tracking.last().result.sample.point!!
        val alignedDisp = requireNotNull(aligned.calibration.perspective).displacementToMeters(
            dxPx = alignedEnd.x - alignedStart.x,
            dyPx = alignedEnd.y - alignedStart.y,
            referenceLengthM = aligned.calibration.referenceLengthM,
        )
        assertEquals(liveDisp.first, alignedDisp.first, 1e-5)
        assertEquals(liveDisp.second, alignedDisp.second, 1e-5)

        // Verify TrajectoryTimeline invariants hold cleanly on aligned output
        val timeline = TrajectoryTimeline(videoIndex, aligned.tracking)
        assertEquals(10, timeline.samples.size)
        assertTrue(aligned.tracking.zipWithNext().all { (a, b) -> a.frameIndex < b.frameIndex })
        assertTrue(aligned.tracking.zipWithNext().all { (a, b) -> a.result.sample.timestampUs < b.result.sample.timestampUs })
    }

    @Test
    fun `drops pre-recording frames cleanly and preserves strict monotonicity under timestamp jitter`() {
        val cal = MetricScale.create(
            frameIndex = 0,
            pointA = ImagePoint(100.0, 50.0),
            pointB = ImagePoint(100.0, 150.0),
            referenceLengthM = 1.0,
        )
        val mp4Times = LongArray(15) { i -> 50_000L + i * 16_667L }
        val videoIndex = VideoFrameIndex(
            frameTimesUs = mp4Times,
            durationUs = mp4Times.last(),
            width = 1280,
            height = 720,
            rotationDegrees = 0,
            mimeType = "video/avc",
        )
        // First 2 frames occurred 60ms & 30ms before VideoRecordEvent.Start (sensor ts = 500_000)
        val tracking = listOf(
            sample(0, 440_000L, 100.0, 100.0),
            sample(1, 470_000L, 100.0, 100.0),
            sample(2, 500_000L, 100.0, 99.0),
            sample(3, 502_000L, 100.0, 97.0), // tight delta -> would hit same MP4 frame without monotonic step
            sample(4, 533_334L, 100.0, 95.0),
            sample(5, 550_000L, 100.0, 93.0),
            sample(6, 566_667L, 100.0, 91.0),
            sample(7, 583_334L, 100.0, 89.0),
        )

        val aligned = requireNotNull(
            LiveRecordedVideoAligner.align(
                calibration = cal,
                tracking = tracking,
                trackingWidth = 640,
                trackingHeight = 360,
                videoIndex = videoIndex,
                recordingStartSensorTsUs = 500_000L,
            ),
        )

        assertEquals(6, aligned.tracking.size)
        assertEquals(0, aligned.tracking.first().frameIndex)
        assertEquals(mp4Times[0], aligned.tracking.first().result.sample.timestampUs)
        assertEquals(200.0, aligned.tracking.first().result.sample.point!!.x, 1e-6)
        assertTrue(aligned.tracking.zipWithNext().all { (a, b) -> a.frameIndex < b.frameIndex })
        assertNotNull(TrajectoryTimeline(videoIndex, aligned.tracking))
    }

    private fun sample(frameIndex: Int, tsUs: Long, x: Double, y: Double) = TrackingFrameResult(
        frameIndex = frameIndex,
        result = TrackingResult(
            sample = TrackingSample(tsUs, ImagePoint(x, y), 0.9, TrackingStatus.TRACKING),
            region = ImageRegion(ImagePoint(x, y), 32.0, 32.0),
            featurePoints = emptyList(),
            diagnostics = TrackingDiagnostics.EMPTY,
        ),
    )
}

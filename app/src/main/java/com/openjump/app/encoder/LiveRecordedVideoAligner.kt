package com.openjump.app.encoder

import com.openjump.app.measurement.MetricCalibration
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.tracking.ImageRegion
import com.openjump.app.tracking.TrackingFrameResult
import com.openjump.app.tracking.VideoPresentationGeometry
import com.openjump.app.video.VideoFrameIndex
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

internal data class AlignedLiveVideoData(
    val calibration: MetricCalibration,
    val tracking: List<TrackingFrameResult>,
)

/**
 * Pure-JVM alignment between Live Encoder camera analysis coordinates/timestamps and the MP4
 * file recorded concurrently via CameraX `VideoCapture`.
 *
 * Guarantees every invariant required by [EncoderAnalyzer], [com.openjump.app.video.export.TrajectoryTimeline],
 * and [com.openjump.app.video.EncoderPlaybackCoordinator]:
 * - Pixel coordinates and [MetricCalibration] scale proportionally from `(trackingWidth, trackingHeight)`
 *   to the MP4's post-rotation presentation dimensions while preserving physical meters-per-pixel ratios.
 * - `frameIndex` is strictly increasing within `0 until videoIndex.frameCount`.
 * - Each aligned sample's `timestampUs` equals `videoIndex.timeOf(frameIndex)` so HUD playback,
 *   trajectory overlays, and saved kinematic traces match 1:1.
 */
internal object LiveRecordedVideoAligner {

    private const val MIN_ALIGNED_SAMPLES = 5
    private const val PRE_START_GRACE_US = 8_000L

    fun align(
        calibration: MetricCalibration,
        tracking: List<TrackingFrameResult>,
        trackingWidth: Int,
        trackingHeight: Int,
        videoIndex: VideoFrameIndex,
        recordingStartSensorTsUs: Long? = null,
    ): AlignedLiveVideoData? {
        if (trackingWidth <= 0 || trackingHeight <= 0 || tracking.size < MIN_ALIGNED_SAMPLES) return null
        if (videoIndex.frameCount < MIN_ALIGNED_SAMPLES) return null

        val presentation = runCatching {
            VideoPresentationGeometry.fromEncoded(videoIndex.width, videoIndex.height, videoIndex.rotationDegrees)
        }.getOrNull() ?: return null

        val scaleX = presentation.width.toDouble() / trackingWidth.toDouble()
        val scaleY = presentation.height.toDouble() / trackingHeight.toDouble()
        if (!scaleX.isFinite() || scaleX <= 0.0 || !scaleY.isFinite() || scaleY <= 0.0) return null

        val scaledA = clampPoint(calibration.pointA, scaleX, scaleY, presentation.width, presentation.height)
        val scaledB = clampPoint(calibration.pointB, scaleX, scaleY, presentation.width, presentation.height)
        val scaledPerspective = calibration.perspective?.scaled(scaleX, scaleY)
        val scaledMetersPerPixel = if (scaledPerspective != null) {
            calibration.referenceLengthM / scaledPerspective.effectiveVerticalDiameterPx
        } else {
            val oldSpan = hypot(calibration.pointB.x - calibration.pointA.x, calibration.pointB.y - calibration.pointA.y)
            val newSpan = hypot(scaledB.x - scaledA.x, scaledB.y - scaledA.y)
            if (oldSpan > 1e-6 && newSpan > 1e-6) {
                calibration.metersPerPixel * (oldSpan / newSpan)
            } else {
                calibration.metersPerPixel / scaleY
            }
        }
        if (!scaledMetersPerPixel.isFinite() || scaledMetersPerPixel <= 0.0) return null

        val frameTimesUs = videoIndex.frameTimesUs
        val firstMp4PtsUs = frameTimesUs.first()
        val startOffset = if (recordingStartSensorTsUs != null) {
            val firstOnOrAfterStart = tracking.indexOfFirst {
                it.result.sample.timestampUs >= recordingStartSensorTsUs - PRE_START_GRACE_US
            }
            if (firstOnOrAfterStart >= 0 && tracking.size - firstOnOrAfterStart >= MIN_ALIGNED_SAMPLES) {
                firstOnOrAfterStart
            } else {
                0
            }
        } else {
            0
        }
        val anchorSensorUs = if (startOffset == 0 && recordingStartSensorTsUs != null) {
            minOf(recordingStartSensorTsUs, tracking[0].result.sample.timestampUs)
        } else {
            recordingStartSensorTsUs ?: tracking[startOffset].result.sample.timestampUs
        }

        val alignedTracking = ArrayList<TrackingFrameResult>(tracking.size - startOffset)
        var prevFrameIndex = -1
        for (i in startOffset until tracking.size) {
            val item = tracking[i]
            val sensorDeltaUs = max(0L, item.result.sample.timestampUs - anchorSensorUs)
            val targetPtsUs = firstMp4PtsUs + sensorDeltaUs
            var mappedFrameIndex = nearestFrameIndex(frameTimesUs, targetPtsUs)
            if (mappedFrameIndex <= prevFrameIndex) {
                mappedFrameIndex = prevFrameIndex + 1
            }
            if (mappedFrameIndex >= videoIndex.frameCount) {
                break
            }
            prevFrameIndex = mappedFrameIndex
            val canonicalPtsUs = frameTimesUs[mappedFrameIndex]
            val origSample = item.result.sample
            val scaledPoint = origSample.point?.let {
                clampPoint(it, scaleX, scaleY, presentation.width, presentation.height)
            }
            val scaledRegion = item.result.region?.let { region ->
                ImageRegion(
                    center = clampPoint(region.center, scaleX, scaleY, presentation.width, presentation.height),
                    width = (region.width * scaleX).coerceAtLeast(1.0),
                    height = (region.height * scaleY).coerceAtLeast(1.0),
                )
            }
            val scaledFeatures = if (item.result.featurePoints.isEmpty()) {
                emptyList()
            } else {
                item.result.featurePoints.map { pt ->
                    clampPoint(pt, scaleX, scaleY, presentation.width, presentation.height)
                }
            }
            alignedTracking += item.copy(
                frameIndex = mappedFrameIndex,
                result = item.result.copy(
                    sample = origSample.copy(
                        timestampUs = canonicalPtsUs,
                        point = scaledPoint,
                    ),
                    region = scaledRegion,
                    featurePoints = scaledFeatures,
                ),
            )
        }

        if (alignedTracking.size < MIN_ALIGNED_SAMPLES) return null
        if (alignedTracking.none { it.result.sample.point != null }) return null

        val alignedCalibration = calibration.copy(
            frameIndex = alignedTracking.first().frameIndex,
            pointA = scaledA,
            pointB = scaledB,
            metersPerPixel = scaledMetersPerPixel,
            perspective = scaledPerspective,
        )
        return AlignedLiveVideoData(
            calibration = alignedCalibration,
            tracking = alignedTracking,
        )
    }

    private fun clampPoint(
        point: ImagePoint,
        scaleX: Double,
        scaleY: Double,
        width: Int,
        height: Int,
    ): ImagePoint = ImagePoint(
        x = (point.x * scaleX).coerceIn(0.0, (width - 1).toDouble()),
        y = (point.y * scaleY).coerceIn(0.0, (height - 1).toDouble()),
    )

    private fun nearestFrameIndex(frameTimesUs: LongArray, targetPtsUs: Long): Int {
        val last = frameTimesUs.lastIndex
        if (targetPtsUs <= frameTimesUs[0]) return 0
        if (targetPtsUs >= frameTimesUs[last]) return last
        var low = 0
        var high = last
        while (low <= high) {
            val mid = (low + high).ushr(1)
            val midVal = frameTimesUs[mid]
            when {
                midVal < targetPtsUs -> low = mid + 1
                midVal > targetPtsUs -> high = mid - 1
                else -> return mid
            }
        }
        val prev = high.coerceIn(0, last)
        val next = low.coerceIn(0, last)
        return if (abs(targetPtsUs - frameTimesUs[prev]) <= abs(frameTimesUs[next] - targetPtsUs)) {
            prev
        } else {
            next
        }
    }
}

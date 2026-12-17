package com.openjump.app.video.export

import com.openjump.app.tracking.VideoPresentationGeometry
import com.openjump.app.video.VideoFrameIndex
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToLong

/** Summary returned only after the encoded MP4 satisfies the compatible export contract. */
data class VideoExportValidation(
    val frameCount: Int,
    val maxPtsDriftUs: Long,
    val durationDriftUs: Long,
    val presentationGeometry: VideoPresentationGeometry,
    val detectedFps: Int,
    val averageBitrate: Int?,
)

object VideoExportValidator {
    const val DEFAULT_PTS_TOLERANCE_US = 250L
    private const val MAX_ASPECT_ERROR = 0.02
    private const val MIN_TARGET_SCALE = 0.75
    private const val MIN_FALLBACK_TARGET_SCALE = 0.48
    private const val ENCODER_ALIGNMENT_TOLERANCE_PX = 16
    private const val MIN_FRAMES_FOR_PRE_ROLL_TRIM = 30
    private const val MAX_PRE_ROLL_TRIM_FRAMES = 120

    /**
     * Frame-proportional PTS tolerance for user-facing studio exports: absorbs 1 ms hardware
     * encoder timestamp quantization on 30/60 fps clips while staying ~8x tighter than a single
     * dropped frame.
     */
    fun studioPtsToleranceUs(source: VideoFrameIndex): Long {
        val medianDeltaUs = source.temporalContinuity.medianDeltaUs
        if (medianDeltaUs <= 0L) return DEFAULT_PTS_TOLERANCE_US
        return max(DEFAULT_PTS_TOLERANCE_US, minOf(2_000L, medianDeltaUs / 8L))
    }

    /**
     * Validates a **clipped** export (best repetition scope).
     *
     * The generic [validate] intentionally tolerates leading/trailing edit-list pre-roll trim on
     * long videos, so a clip that lost two contiguous tail frames can still pass there (51 → 49
     * frames is inside the pre-roll allowance, 51/5 = 10). A clip has no pre-roll to forgive: it
     * must contain exactly the selected frames and start at t≈0, so a starved B-frame group or a
     * shifted window cannot be accepted as a valid clip.
     *
     * [expectedFrameCount] is the inclusive resolved clip frame count. Full-scope exports keep
     * using [validate] unchanged.
     */
    fun validateClip(
        source: VideoFrameIndex,
        output: VideoFrameIndex,
        expectedFrameCount: Int,
        ptsToleranceUs: Long = DEFAULT_PTS_TOLERANCE_US,
        allowEncoderResolutionFallback: Boolean = false,
        allowHdrFallback: Boolean = false,
        playbackSpeed: Float = 1f,
    ): VideoExportValidation {
        require(expectedFrameCount > 0) { "El recorte debe contener al menos un frame." }
        require(ptsToleranceUs >= 0L)
        require(playbackSpeed.isFinite() && playbackSpeed > 0f) {
            "Velocidad de exportación inválida ($playbackSpeed)."
        }
        val timeScale = 1.0 / playbackSpeed.toDouble()
        val effectivePtsToleranceUs = max(ptsToleranceUs, (ptsToleranceUs * max(1.0, timeScale)).roundToLong())
        require(output.frameCount == expectedFrameCount) {
            "El recorte perdió frames (${expectedFrameCount} → ${output.frameCount})."
        }
        val firstOutputPtsUs = output.frameTimesUs.first()
        require(abs(firstOutputPtsUs) <= effectivePtsToleranceUs) {
            "El recorte no arranca en el origen temporal (${firstOutputPtsUs} µs)."
        }
        return validate(
            source = source,
            output = output,
            ptsToleranceUs = ptsToleranceUs,
            allowEncoderResolutionFallback = allowEncoderResolutionFallback,
            allowHdrFallback = allowHdrFallback,
            playbackSpeed = playbackSpeed,
        )
    }

    fun validate(
        source: VideoFrameIndex,
        output: VideoFrameIndex,
        ptsToleranceUs: Long = DEFAULT_PTS_TOLERANCE_US,
        allowEncoderResolutionFallback: Boolean = false,
        allowHdrFallback: Boolean = false,
        playbackSpeed: Float = 1f,
    ): VideoExportValidation {
        require(ptsToleranceUs >= 0L)
        require(playbackSpeed.isFinite() && playbackSpeed > 0f) {
            "Velocidad de exportación inválida ($playbackSpeed)."
        }
        val timeScale = 1.0 / playbackSpeed.toDouble()
        val effectivePtsToleranceUs = max(ptsToleranceUs, (ptsToleranceUs * max(1.0, timeScale)).roundToLong())
        require(output.mimeType == "video/avc") {
            "La salida no usa H.264/AVC compatible (${output.mimeType ?: "codec desconocido"})."
        }
        if (!allowHdrFallback) {
            require(
                output.colorTransfer !in setOf(
                    CompatibleExportProfile.COLOR_TRANSFER_ST2084,
                    CompatibleExportProfile.COLOR_TRANSFER_HLG,
                ),
            ) { "La salida continúa marcada como HDR." }
        }

        val overlap = minOf(source.frameCount, output.frameCount)
        val frameDiff = abs(output.frameCount - source.frameCount)
        // QuickTime .MOV files (e.g. iPhone 4K/60fps HEVC) often include a 0.5-1.0 s GOP of edit-list
        // (`elst`) pre-roll frames that platform MediaExtractor exposes while Media3 Transformer
        // properly discards. Permit leading/trailing pre-roll trim on real clips (>= 30 frames)
        // ONLY when 100% of overlapping frames align contiguously within ptsToleranceUs.
        val allowedPreRollTrim = if (overlap >= MIN_FRAMES_FOR_PRE_ROLL_TRIM) {
            minOf(MAX_PRE_ROLL_TRIM_FRAMES, overlap / 5)
        } else {
            0
        }
        require(frameDiff <= allowedPreRollTrim) {
            "La exportación cambió el número de frames (${source.frameCount} → ${output.frameCount})."
        }

        val profile = CompatibleExportProfile.from(source)
        val expectedGeometry = profile.targetGeometry
        val outputGeometry = VideoPresentationGeometry.fromEncoded(
            output.width,
            output.height,
            output.rotationDegrees,
        )
        validateGeometry(
            expected = expectedGeometry,
            output = outputGeometry,
            minTargetScale = if (allowEncoderResolutionFallback) MIN_FALLBACK_TARGET_SCALE else MIN_TARGET_SCALE,
        )

        val scaledSourceStepUs = (source.temporalContinuity.medianDeltaUs * timeScale).roundToLong()
        val medianStepUs = max(scaledSourceStepUs, output.temporalContinuity.medianDeltaUs)
        var bestMaxDriftUs = Long.MAX_VALUE
        var bestWorstFrame = 0
        var bestSrcOffset = 0
        var bestUsedZeroAnchoredFirstFrame = false
        for (shift in 0..frameDiff) {
            val srcOffset = if (source.frameCount >= output.frameCount) shift else 0
            val outOffset = if (output.frameCount > source.frameCount) shift else 0
            val srcOriginUs = source.frameTimesUs[srcOffset]
            val outOriginUs = output.frameTimesUs[outOffset]
            var shiftMaxDriftUs = 0L
            var shiftWorstFrame = 0
            for (i in 0 until overlap) {
                val expectedPtsUs = ((source.frameTimesUs[srcOffset + i] - srcOriginUs) * timeScale).roundToLong()
                val outPtsUs = output.frameTimesUs[outOffset + i] - outOriginUs
                val driftUs = abs(expectedPtsUs - outPtsUs)
                if (driftUs > shiftMaxDriftUs) {
                    shiftMaxDriftUs = driftUs
                    shiftWorstFrame = i
                }
            }
            var shiftUsedZeroAnchor = false
            // QuickTime .MOV / MP4 files with audio whose first video sample starts at a positive
            // PTS (whether a sub-frame `elst` offset like 8333 µs or a larger audio-lead offset)
            // trigger Media3 MuxerWrapper's zero-shift: sample 0 is anchored to 0 while samples
            // 1..N-1 keep their exact original timestamps.
            if (overlap >= 2 && outOriginUs == 0L && srcOriginUs > 0L) {
                var anchoredMaxDriftUs = 0L
                var anchoredWorstFrame = 0
                for (i in 1 until overlap) {
                    val expectedAnchoredUs = (source.frameTimesUs[srcOffset + i] * timeScale).roundToLong()
                    val driftUs = abs(expectedAnchoredUs - output.frameTimesUs[outOffset + i])
                    if (driftUs > anchoredMaxDriftUs) {
                        anchoredMaxDriftUs = driftUs
                        anchoredWorstFrame = i
                    }
                }
                if (anchoredMaxDriftUs < shiftMaxDriftUs) {
                    shiftMaxDriftUs = anchoredMaxDriftUs
                    shiftWorstFrame = anchoredWorstFrame
                    shiftUsedZeroAnchor = true
                }
            }
            if (shiftMaxDriftUs < bestMaxDriftUs) {
                bestMaxDriftUs = shiftMaxDriftUs
                bestWorstFrame = shiftWorstFrame
                bestSrcOffset = srcOffset
                bestUsedZeroAnchoredFirstFrame = shiftUsedZeroAnchor
            }
        }
        require(bestMaxDriftUs <= effectivePtsToleranceUs) {
            "PTS desincronizado en el frame ${bestWorstFrame + 1}: $bestMaxDriftUs µs."
        }

        val expectedPlaybackDurationUs = (source.playbackDurationUs * timeScale).roundToLong()
        val directDurationDriftUs = abs(expectedPlaybackDurationUs - output.playbackDurationUs)
        val alignedSourceSpanUs = if (bestUsedZeroAnchoredFirstFrame) {
            (source.frameTimesUs[bestSrcOffset + overlap - 1] * timeScale).roundToLong() + medianStepUs
        } else {
            ((source.frameTimesUs[bestSrcOffset + overlap - 1] - source.frameTimesUs[bestSrcOffset]) * timeScale).roundToLong() +
                medianStepUs
        }
        val alignedDurationDriftUs = abs(alignedSourceSpanUs - output.playbackDurationUs)
        val sourceHasInflatedContainerDuration =
            source.temporalContinuity.medianDeltaUs > 0L &&
                source.durationUs > source.frameTimesUs.last() + source.temporalContinuity.medianDeltaUs * 2L
        val useAlignedDurationFallback =
            frameDiff > 0 || sourceHasInflatedContainerDuration || bestUsedZeroAnchoredFirstFrame
        val effectiveDurationDriftUs = if (useAlignedDurationFallback) {
            minOf(directDurationDriftUs, alignedDurationDriftUs)
        } else {
            directDurationDriftUs
        }
        val durationToleranceUs = if (useAlignedDurationFallback) {
            max(1_000L, medianStepUs * 2L)
        } else {
            max(1_000L, medianStepUs)
        }
        require(effectiveDurationDriftUs <= durationToleranceUs) {
            "La duración cambió $effectiveDurationDriftUs µs " +
                "($expectedPlaybackDurationUs → ${output.playbackDurationUs})."
        }

        return VideoExportValidation(
            frameCount = output.frameCount,
            maxPtsDriftUs = bestMaxDriftUs,
            durationDriftUs = effectiveDurationDriftUs,
            presentationGeometry = outputGeometry,
            detectedFps = output.detectedFps,
            averageBitrate = output.averageBitrate,
        )
    }

    private fun validateGeometry(
        expected: VideoPresentationGeometry,
        output: VideoPresentationGeometry,
        minTargetScale: Double,
    ) {
        val expectedAspect = expected.width.toDouble() / expected.height
        val outputAspect = output.width.toDouble() / output.height
        val aspectError = abs(outputAspect / expectedAspect - 1.0)
        require(aspectError <= MAX_ASPECT_ERROR) {
            "La exportación cambió el aspecto (${expected.width}×${expected.height} → " +
                "${output.width}×${output.height})."
        }

        val expectedShort = minOf(expected.width, expected.height)
        val outputShort = minOf(output.width, output.height)
        require(outputShort <= expectedShort + ENCODER_ALIGNMENT_TOLERANCE_PX) {
            "La exportación hizo upscale (${expected.width}×${expected.height} → " +
                "${output.width}×${output.height})."
        }
        require(outputShort >= expectedShort * minTargetScale) {
            "El encoder redujo demasiado la resolución (${expected.width}×${expected.height} → " +
                "${output.width}×${output.height})."
        }
    }
}

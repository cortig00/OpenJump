package com.openjump.app.video.export

import com.openjump.app.video.VideoFrameIndex

/**
 * Pure policy for the video deadline (`setVideoDurationUs`) of a **full** (unclipped) export.
 *
 * Media3 applies that value through `InAppMp4Muxer`, which
 *  - drops every *video* sample whose presentation timestamp is strictly greater than the
 *    deadline, and
 *  - writes the end-of-stream marker exactly at the deadline, so the last accepted sample gets
 *    `deadline - lastPtsUs` of duration.
 *
 * The deadline is compared against the timestamps the muxer actually receives. A clipped export
 * is rebased to the clip origin by `ClippingMediaPeriod` + `ExoAssetLoaderVideoRenderer`, so the
 * elapsed [VideoFrameIndex.playbackDurationUs] span is a valid bound there. A full export is not
 * clipped: the samples keep their **source PTS** (measured on Android with the
 * `export_pts_offset.mp4` fixture, whose frame times 500000…666666 µs reach `InAppMp4Muxer`
 * unchanged). On a stream whose first frame starts after 0, [VideoFrameIndex.playbackDurationUs]
 * is the elapsed span `durationUs - firstPtsUs`, which can be *shorter* than the last source PTS:
 * every sample is then dropped and Transformer finishes without a playable MP4.
 *
 * The rules below keep the existing behaviour for canonical and `elst`-inflated QuickTime .MOV
 * sources and only correct the case where the chosen deadline falls before the last indexed
 * sample: the export then ends one frame step after that sample (never at the last PTS itself,
 * which would leave the last sample with zero duration).
 */
internal object FullExportMuxerEnd {

    /** Fallback step for a single-frame index, which has no inter-frame delta to reuse. */
    private const val SINGLE_FRAME_STEP_US = 1_000L

    fun durationUs(index: VideoFrameIndex): Long {
        val firstPtsUs = index.frameTimesUs.first()
        val lastPtsUs = index.frameTimesUs.last()
        val medianStepUs = index.temporalContinuity.medianDeltaUs.coerceAtLeast(0L)
        // QuickTime .MOV files with `elst` pre-roll can expose raw `mdhd` duration ~0.5 s longer
        // than the playable frame span; cap muxer duration to playable frames so the last frame
        // does not freeze at the end of the exported MP4.
        val containerInflated = medianStepUs > 0L && index.durationUs > lastPtsUs + medianStepUs * 2L
        val deadlineUs = if (containerInflated) {
            if (firstPtsUs in 1L..medianStepUs) lastPtsUs + medianStepUs else (lastPtsUs - firstPtsUs) + medianStepUs
        } else {
            index.playbackDurationUs
        }
        if (deadlineUs > lastPtsUs) return deadlineUs
        // Never hand the muxer a deadline before the last indexed sample: trailing frames would
        // be skipped outright. One step past that sample keeps it, with a full frame of duration,
        // in the same source-PTS domain the muxer compares against.
        val stepUs = if (medianStepUs > 0L) medianStepUs else SINGLE_FRAME_STEP_US
        return lastPtsUs + stepUs
    }
}

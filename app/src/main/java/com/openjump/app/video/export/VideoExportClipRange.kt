package com.openjump.app.video.export

import com.openjump.app.video.VideoFrameIndex

/**
 * One VALID repetition that is a candidate for a clipped "best repetition" export.
 *
 * Times are the repetition bounds carried by the HUD segments (source PTS). They are
 * resolved against the real [VideoFrameIndex] before exporting, so a candidate never
 * assumes a fixed frame rate or an index of a different trim.
 */
data class VideoExportRepClipSelection(
    val repNumber: Int,
    val startPtsUs: Long,
    val endPtsUs: Long,
    val mcvMps: Double?,
)

/**
 * Repetition repeated by the "Best rep" export scope, resolved to real indexed frames.
 *
 * [lastFrameIndex] is inclusive; the exported clip ends on the next real frame boundary
 * so the last frame keeps its full display duration.
 */
data class VideoExportClipRange(
    val firstFrameIndex: Int,
    val lastFrameIndex: Int,
    val repNumber: Int,
    val mcvMps: Double,
) {
    val frameCount: Int get() = lastFrameIndex - firstFrameIndex + 1
}

/**
 * Pure selection/normalization of the "Best rep" clip scope (#9 v1).
 *
 * Contract:
 * - only VALID repetitions with a finite, strictly positive MCV are eligible;
 * - the highest MCV wins, and the earlier ordinal wins exact ties;
 * - a single eligible repetition is enough (the clip still has to shorten the video);
 * - padding is applied in source PTS and snapped outward to real frames, clipped to the
 *   video boundaries;
 * - a range that would not shorten the video, or that cannot hold two frames, is rejected
 *   instead of silently exporting the full video.
 */
object VideoExportClipSelector {
    /** Padding added before the repetition start, clipped to the video boundaries. */
    const val PRE_ROLL_US = 300_000L

    /** Padding added after the repetition end, clipped to the video boundaries. */
    const val POST_ROLL_US = 250_000L

    /** Padding added before the first marked jump event for "Jump only" exports. */
    const val JUMP_PRE_ROLL_US = 1_000_000L

    /** Padding added after the last marked jump event for "Jump only" exports. */
    const val JUMP_POST_ROLL_US = 1_000_000L

    /** A clip must keep at least two real frames to be a meaningful export. */
    const val MIN_CLIP_FRAMES = 2

    /** Highest MCV among eligible repetitions; earlier [VideoExportRepClipSelection.repNumber] wins ties. */
    fun bestRep(repetitions: List<VideoExportRepClipSelection>): VideoExportRepClipSelection? {
        var best: VideoExportRepClipSelection? = null
        for (candidate in repetitions.sortedBy { it.repNumber }) {
            val mcv = candidate.eligibleMcv() ?: continue
            val bestMcv = best?.eligibleMcv()
            if (best == null || bestMcv == null || mcv > bestMcv) {
                best = candidate
            }
        }
        return best
    }

    /**
     * Resolves [selection] onto [index] using real frame PTS.
     *
     * Returns null when the repetition is not eligible, when its bounds do not map onto a
     * usable frame span, or when the padded range covers the whole video (nothing to trim).
     */
    fun resolve(index: VideoFrameIndex, selection: VideoExportRepClipSelection): VideoExportClipRange? {
        val mcv = selection.eligibleMcv() ?: return null
        if (index.frameCount < MIN_CLIP_FRAMES) return null

        val startPtsUs = index.timeOf(index.indexOfNearest(selection.startPtsUs))
        val endPtsUs = index.timeOf(index.indexOfNearest(selection.endPtsUs))
        if (endPtsUs < startPtsUs) return null

        val paddedStartUs = (startPtsUs - PRE_ROLL_US).coerceAtLeast(index.frameTimesUs.first())
        val paddedEndUs = (endPtsUs + POST_ROLL_US).coerceAtMost(index.frameTimesUs.last())
        val firstFrameIndex = index.frameTimesUs.indexOfFirst { it >= paddedStartUs }
        val lastFrameIndex = index.frameTimesUs.indexOfLast { it <= paddedEndUs }
        if (firstFrameIndex < 0 || lastFrameIndex < 0) return null
        if (lastFrameIndex - firstFrameIndex + 1 < MIN_CLIP_FRAMES) return null
        if (firstFrameIndex == 0 && lastFrameIndex == index.frameCount - 1) return null

        return VideoExportClipRange(
            firstFrameIndex = firstFrameIndex,
            lastFrameIndex = lastFrameIndex,
            repNumber = selection.repNumber,
            mcvMps = mcv,
        )
    }

    /**
     * Resolves an analyzed frame window (`firstFrameIndex..lastFrameIndex`) to a
     * [VideoExportClipRange] when tracking ran on a trimmed subset of [index].
     *
     * Returns `null` when the tracked span already covers the full video (`0..frameCount-1`)
     * or cannot hold [MIN_CLIP_FRAMES] real frames, keeping untrimmed exports unclipped.
     */
    fun resolveTrackedRange(
        index: VideoFrameIndex,
        firstFrameIndex: Int,
        lastFrameIndex: Int,
    ): VideoExportClipRange? {
        if (index.frameCount < MIN_CLIP_FRAMES) return null
        val first = firstFrameIndex.coerceIn(0, index.frameCount - 1)
        val last = lastFrameIndex.coerceIn(first, index.frameCount - 1)
        if (last - first + 1 < MIN_CLIP_FRAMES) return null
        if (first == 0 && last == index.frameCount - 1) return null
        return VideoExportClipRange(
            firstFrameIndex = first,
            lastFrameIndex = last,
            repNumber = 0,
            mcvMps = 0.0,
        )
    }

    /**
     * Resolves a jump event window (`firstEventPtsUs..lastEventPtsUs`) padded by
     * [JUMP_PRE_ROLL_US] before and [JUMP_POST_ROLL_US] after onto real indexed frames.
     *
     * Returns `null` when the padded window already spans the full video (nothing to trim)
     * or cannot hold [MIN_CLIP_FRAMES] real frames.
     */
    fun resolveJumpClip(
        index: VideoFrameIndex,
        firstEventPtsUs: Long,
        lastEventPtsUs: Long,
    ): VideoExportClipRange? {
        if (index.frameCount < MIN_CLIP_FRAMES) return null
        val loPts = minOf(firstEventPtsUs, lastEventPtsUs)
        val hiPts = maxOf(firstEventPtsUs, lastEventPtsUs)
        val startPtsUs = index.timeOf(index.indexOfNearest(loPts))
        val endPtsUs = index.timeOf(index.indexOfNearest(hiPts))
        val paddedStartUs = (startPtsUs - JUMP_PRE_ROLL_US).coerceAtLeast(index.frameTimesUs.first())
        val paddedEndUs = (endPtsUs + JUMP_POST_ROLL_US).coerceAtMost(index.frameTimesUs.last())
        val firstFrameIndex = index.frameTimesUs.indexOfFirst { it >= paddedStartUs }
        val lastFrameIndex = index.frameTimesUs.indexOfLast { it <= paddedEndUs }
        if (firstFrameIndex < 0 || lastFrameIndex < 0) return null
        if (lastFrameIndex - firstFrameIndex + 1 < MIN_CLIP_FRAMES) return null
        if (firstFrameIndex == 0 && lastFrameIndex == index.frameCount - 1) return null
        return VideoExportClipRange(
            firstFrameIndex = firstFrameIndex,
            lastFrameIndex = lastFrameIndex,
            repNumber = 0,
            mcvMps = 0.0,
        )
    }

    /** Source PTS where the clipped export starts, used to anchor HUD and trajectory overlays. */
    fun clipStartPtsUs(index: VideoFrameIndex, range: VideoExportClipRange): Long =
        index.timeOf(range.firstFrameIndex)

    /**
     * Source PTS where the clipped export ends, exclusive: the next real frame after
     * [VideoExportClipRange.lastFrameIndex], or the container end estimate for the last frame.
     */
    fun clipEndPtsUsExclusive(index: VideoFrameIndex, range: VideoExportClipRange): Long =
        index.frameTimesUs.getOrNull(range.lastFrameIndex + 1)
            ?: (index.timeOf(range.lastFrameIndex) + index.temporalContinuity.medianDeltaUs.coerceAtLeast(0L))

    /**
     * Input window handed to `MediaItem.ClippingConfiguration` for a resolved clip.
     *
     * [VideoExportClipInputWindow.outputEndPtsUsExclusive] is the exact presentation boundary of
     * the clip: the output must not contain any frame at or after it. The input end can be later
     * because Media3 1.9.4 `ClippingMediaPeriod.ClippingSampleStream.readData` stops feeding the
     * decoder at the first sample whose PTS is >= the clipping end **in decode order**. With
     * B-frames the samples that display last are decoded before their display time, so ending the
     * input exactly at the output boundary starves them and drops them from the export.
     *
     * A `null` input end means "no upper bound": the extension already reaches the last indexed
     * frame, so bounding it again would recreate the same starvation at the source tail.
     */
    fun clipInputWindow(index: VideoFrameIndex, range: VideoExportClipRange): VideoExportClipInputWindow {
        val outputEndUs = clipEndPtsUsExclusive(index, range)
        val spanUs = index.maxBackwardPtsSpanUs
        val lastPtsUs = index.frameTimesUs.last()
        if (spanUs <= 0L) {
            return VideoExportClipInputWindow(outputEndUs, outputEndUs)
        }
        // Guard the addition against overflow and keep the bound inside the indexed timeline.
        val extendedUs = if (spanUs > Long.MAX_VALUE - outputEndUs) Long.MAX_VALUE else outputEndUs + spanUs
        // Unbounded as soon as the reorder window reaches the last indexed frame, equality
        // included: bounding at `lastPtsUs` still stops feeding the samples that a future frame
        // displayed exactly there must carry in decode order, so the included B-frames before it
        // would starve exactly like the original RED case.
        return if (extendedUs >= lastPtsUs) {
            VideoExportClipInputWindow(outputEndUs, null)
        } else {
            VideoExportClipInputWindow(outputEndUs, extendedUs)
        }
    }

    private fun VideoExportRepClipSelection.eligibleMcv(): Double? =
        mcvMps?.takeIf { it.isFinite() && it > 0.0 }
}

/** Clip boundaries: exact output end plus the transient input end; see [VideoExportClipSelector.clipInputWindow]. */
data class VideoExportClipInputWindow(
    val outputEndPtsUsExclusive: Long,
    val inputEndPtsUsExclusive: Long?,
)

/** Source PTS where the preview of this repetition clip starts (pre-index approximation). */
internal fun VideoExportRepClipSelection.estimatedClipStartPtsUs(): Long =
    (startPtsUs - VideoExportClipSelector.PRE_ROLL_US).coerceAtLeast(0L)

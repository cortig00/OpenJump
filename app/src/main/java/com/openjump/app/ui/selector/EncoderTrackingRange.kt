package com.openjump.app.ui.selector

import androidx.compose.runtime.Immutable

/**
 * Optional pre-calibration trim bounds chosen before the scale/target seed is locked.
 * [startFrameIndex] defaults to 0 (first frame), [endFrameIndex] defaults to null (last frame).
 */
@Immutable
data class EncoderTrimDraft(
    val startFrameIndex: Int = 0,
    val endFrameIndex: Int? = null,
) {
    val isCustomized: Boolean get() = startFrameIndex > 0 || endFrameIndex != null
}

/**
 * Inclusive frame window the pre-tracking READY step (or pre-calibration trim) will process.
 *
 * Resolved only from the canonical [VideoFrameIndex.frameTimesUs] so the shown start/end and the
 * duration are the real indexed PTS, never a nominal FPS guess. [startFrameIndex] is the seed
 * frame produced by the selected target (or the pre-calibration start); tracking always starts
 * one frame after the seed. [endFrameIndex] defaults to the last indexed frame and can be
 * replaced by any frame strictly after start.
 */
@Immutable
data class EncoderTrackingRange(
    val startFrameIndex: Int,
    val endFrameIndex: Int,
    val lastFrameIndex: Int,
    val startPtsUs: Long,
    val endPtsUs: Long,
    val customEnd: Boolean,
) {
    /** True when start was moved past the opening frame. */
    val customStart: Boolean get() = startFrameIndex > 0

    /** True when either start or end differs from the full video span. */
    val isTrimmed: Boolean get() = customStart || customEnd

    /** PTS span between the start and the last processed frame. */
    val durationUs: Long get() = (endPtsUs - startPtsUs).coerceAtLeast(0L)
}

/**
 * Resolves the pre-calibration trim draft against canonical indexed timestamps.
 * Returns null for empty or single-frame videos.
 */
internal fun resolvePreCalibrationTrimRange(
    draft: EncoderTrimDraft,
    frameTimesUs: LongArray?,
): EncoderTrackingRange? {
    val times = frameTimesUs ?: return null
    if (times.size < 2) return null
    val last = times.lastIndex
    val start = draft.startFrameIndex.coerceIn(0, last - 1)
    val customEnd = draft.endFrameIndex != null && draft.endFrameIndex > start && draft.endFrameIndex < last
    val end = if (customEnd) draft.endFrameIndex!! else last
    if (end <= start) return null
    return EncoderTrackingRange(
        startFrameIndex = start,
        endFrameIndex = end,
        lastFrameIndex = last,
        startPtsUs = times[start],
        endPtsUs = times[end],
        customEnd = customEnd,
    )
}

/**
 * Resolves the READY range without inventing frames.
 *
 * Returns null when there is no usable seed or the video has no frame after it, so the caller can
 * never launch an empty final-frame tracking run. A stored end that is not strictly after the seed
 * or not inside the indexed video falls back to the last frame (the default).
 */
internal fun resolveEncoderTrackingRange(
    seedFrameIndex: Int?,
    endFrameIndex: Int?,
    frameTimesUs: LongArray?,
): EncoderTrackingRange? {
    val times = frameTimesUs ?: return null
    if (times.isEmpty()) return null
    val seed = seedFrameIndex ?: return null
    if (seed !in times.indices) return null
    val last = times.lastIndex
    val custom = endFrameIndex != null && endFrameIndex > seed && endFrameIndex <= last
    val end = if (custom) endFrameIndex else last
    if (end <= seed) return null
    return EncoderTrackingRange(
        startFrameIndex = seed,
        endFrameIndex = end,
        lastFrameIndex = last,
        startPtsUs = times[seed],
        endPtsUs = times[end],
        customEnd = custom,
    )
}

/**
 * True only when the currently rendered frame is a settled, canonical frame different from the
 * current seed and strictly before the last indexed frame, so "start here" can safely re-anchor.
 */
internal fun canCommitEncoderTrackingStart(
    readyPhase: Boolean,
    busy: Boolean,
    seedFrameIndex: Int?,
    renderedFrameIndex: Int?,
    requestedFrameIndex: Int?,
    canMark: Boolean,
    renderedPtsUs: Long?,
    canonicalPtsUs: Long?,
    lastFrameIndex: Int?,
): Boolean {
    if (!readyPhase || busy || !canMark) return false
    val seed = seedFrameIndex ?: return false
    val rendered = renderedFrameIndex ?: return false
    val last = lastFrameIndex ?: return false
    if (rendered == seed || rendered < 0 || rendered >= last) return false
    if (requestedFrameIndex != rendered) return false
    if (renderedPtsUs == null || canonicalPtsUs == null) return false
    return renderedPtsUs == canonicalPtsUs
}

/**
 * True only when the currently rendered frame is the settled, canonical frame the user sees, so
 * "stop at this frame" can never commit a seeking/stale frame or an empty window. The caller
 * supplies [readyPhase] explicitly to keep this policy independent from the ViewModel.
 */
internal fun canCommitEncoderTrackingEnd(
    readyPhase: Boolean,
    seedFrameIndex: Int?,
    renderedFrameIndex: Int?,
    requestedFrameIndex: Int?,
    canMark: Boolean,
    renderedPtsUs: Long?,
    canonicalPtsUs: Long?,
    lastFrameIndex: Int?,
): Boolean {
    if (!readyPhase || !canMark) return false
    val seed = seedFrameIndex ?: return false
    val rendered = renderedFrameIndex ?: return false
    val last = lastFrameIndex ?: return false
    if (rendered <= seed || rendered > last) return false
    if (requestedFrameIndex != rendered) return false
    if (renderedPtsUs == null || canonicalPtsUs == null) return false
    return renderedPtsUs == canonicalPtsUs
}

/**
 * Guard for automatic plate re-lock when moving the start frame in READY: accepts only a
 * detection whose diameter stays within ±35% of the calibrated plate and meets a minimum
 * geometric confidence, avoiding false locks on unrelated gym objects.
 */
internal fun isAutoRelockPlateConsistent(
    detectedDiameterPx: Double,
    referenceDiameterPx: Double?,
    confidence: Double,
): Boolean {
    if (!detectedDiameterPx.isFinite() || detectedDiameterPx <= 0.0) return false
    if (!confidence.isFinite() || confidence < 0.40) return false
    val ref = referenceDiameterPx ?: return true
    if (!ref.isFinite() || ref <= 0.0) return true
    val ratio = detectedDiameterPx / ref
    return ratio in 0.65..1.35
}

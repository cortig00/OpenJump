package com.openjump.app.video.export

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.muxer.BufferInfo
import androidx.media3.muxer.Muxer
import androidx.media3.transformer.DefaultMuxer
import java.nio.ByteBuffer

/**
 * Pure (JVM-testable) decision of the clip output window.
 *
 * A frame belongs to the exported clip only while its presentation timestamp is inside
 * `[0, outputDurationUs)`. Negative timestamps are allowed (edit-list priming, which the delegate
 * muxer advertises through `supportsWritingNegativeTimestampsInEditList`); the upper bound is
 * exclusive so the frame after the last selected one never reaches the output.
 */
internal object ClipOutputWindow {
    fun shouldWriteSample(presentationTimeUs: Long, outputDurationUs: Long): Boolean =
        outputDurationUs <= 0L || presentationTimeUs < outputDurationUs
}

/**
 * [Muxer.Factory] used only by clipped exports. It delegates every capability (tracks, metadata,
 * fMP4 edit-list support, supported mime types) to the real factory and wraps each created muxer
 * in [ClipWindowMuxer].
 *
 * Why a wrapper: `DefaultMuxer` only applies `setVideoDurationUs` through
 * `InAppMp4Muxer`, which drops *video* samples with `presentationTimeUs > duration` (the sample
 * exactly at the boundary is kept) and does not trim audio at all. A clip whose input decoding was
 * extended to feed B-frames therefore needs an exact, exclusive upper bound over both tracks.
 */
@OptIn(UnstableApi::class)
internal class ClipWindowMuxerFactory(
    private val delegate: Muxer.Factory,
    private val outputDurationUs: Long,
) : Muxer.Factory {
    override fun create(path: String): Muxer = ClipWindowMuxer(delegate.create(path), outputDurationUs)

    override fun getSupportedSampleMimeTypes(trackType: Int): com.google.common.collect.ImmutableList<String> =
        delegate.getSupportedSampleMimeTypes(trackType)

    override fun supportsWritingNegativeTimestampsInEditList(): Boolean =
        delegate.supportsWritingNegativeTimestampsInEditList()
}

/** Muxer that writes only the samples of the clip output window; everything else is delegated. */
@OptIn(UnstableApi::class)
internal class ClipWindowMuxer(
    private val delegate: Muxer,
    private val outputDurationUs: Long,
) : Muxer {
    override fun addTrack(format: Format): Int = delegate.addTrack(format)

    override fun writeSampleData(trackId: Int, data: ByteBuffer, bufferInfo: BufferInfo) {
        // Data is not transformed: the delegate receives the same buffer/format it would have
        // received without this wrapper; only out-of-window samples are skipped.
        if (!ClipOutputWindow.shouldWriteSample(bufferInfo.presentationTimeUs, outputDurationUs)) return
        delegate.writeSampleData(trackId, data, bufferInfo)
    }

    override fun addMetadataEntry(entry: Metadata.Entry) = delegate.addMetadataEntry(entry)

    override fun close() = delegate.close()
}

/** Factory helper: the same [DefaultMuxer] settings plus the clip output window. */
@OptIn(UnstableApi::class)
internal fun clipWindowMuxerFactory(
    videoDurationUs: Long,
    outputDurationUs: Long,
): Muxer.Factory =
    ClipWindowMuxerFactory(
        delegate = DefaultMuxer.Factory().setVideoDurationUs(videoDurationUs),
        outputDurationUs = outputDurationUs,
    )

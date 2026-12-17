package com.openjump.app.video

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.FileDataSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.inspector.MediaExtractorCompat
import com.openjump.app.tracking.DecodedTrackingFrame
import com.openjump.app.tracking.TrackingFrameSource
import com.openjump.app.tracking.TrackingPerformanceProfiler
import com.openjump.app.tracking.VideoPresentationGeometry
import java.io.File
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Hardware sequential [MediaCodec] luma-plane decoder for offline Encoder tracking.
 *
 * Performs a single forward pass with [MediaExtractor] + [MediaCodec], reading only the Y (luma)
 * plane directly into a downsampled [com.openjump.app.tracking.GrayFrame] and overlapping hardware
 * decode with KLT tracking via a bounded channel. If a device's decoder cannot supply usable YUV
 * frames for a given clip, it transparently falls back to [VideoTrackingFrameSource] starting at
 * the exact remaining frame index.
 */
class MediaCodecTrackingFrameSource(
    private val context: Context,
    private val uri: Uri,
    private val index: VideoFrameIndex,
    private val maximumTrackingDimension: Int = TrackingDeviceProfile.recommendedTrackingDimension(context),
    private val performanceProfiler: TrackingPerformanceProfiler = TrackingPerformanceProfiler(enabled = false),
    private val previewObserver: ((frameIndex: Int, ptsUs: Long, borrowedBitmap: Bitmap, rotationDegrees: Int) -> Unit)? = null,
    private val decoderDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val previewMinIntervalMs: Long = DEFAULT_PREVIEW_MIN_INTERVAL_MS,
) : TrackingFrameSource {

    override val frameCount: Int get() = index.frameCount

    private val presentation = VideoPresentationGeometry.fromEncoded(
        index.width,
        index.height,
        index.rotationDegrees,
    )

    private val targetDimensions: Pair<Int, Int> = VideoFrameSafety.checkedGraySize(
        presentation.width,
        presentation.height,
        maximumTrackingDimension,
    )
    private val targetWidth: Int get() = targetDimensions.first
    private val targetHeight: Int get() = targetDimensions.second

    private var fallbackSource: VideoTrackingFrameSource? = null
    @Volatile private var cachedHdrTrack: Boolean? = null
    @Volatile private var preferFallbackForSequence: Boolean = false

    private fun fallback(): VideoTrackingFrameSource = fallbackSource ?: VideoTrackingFrameSource(
        context = context,
        uri = uri,
        index = index,
        maximumTrackingDimension = maximumTrackingDimension,
        performanceProfiler = performanceProfiler,
        previewObserver = previewObserver,
        decoderDispatcher = decoderDispatcher,
    ).also { fallbackSource = it }

    private fun normalizeFrame(frame: DecodedTrackingFrame): DecodedTrackingFrame {
        val normalized = MediaCodecYPlaneExtractor.normalizeSize(frame.image, targetWidth, targetHeight)
        return if (normalized === frame.image) frame else frame.copy(image = normalized)
    }

    private fun isHdrTrack(): Boolean {
        cachedHdrTrack?.let { return it }
        // Fast path using VideoFrameIndex metadata already parsed during indexing.
        val idxTransfer = index.colorTransfer
        val idxMime = index.mimeType
        if (idxTransfer != null && isHdrColorTransfer(idxTransfer)) {
            cachedHdrTrack = true
            return true
        }
        if (idxMime == MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION) {
            cachedHdrTrack = true
            return true
        }
        if (idxTransfer != null && idxMime != null && idxMime != MediaFormat.MIMETYPE_VIDEO_HEVC) {
            cachedHdrTrack = false
            return false
        }
        val detected = runCatching {
            val extractor = openSampleExtractor()
            try {
                val trackIndex = selectVideoTrack(extractor) ?: return@runCatching false
                isHdrFormat(extractor.getTrackFormat(trackIndex))
            } finally {
                runCatching { extractor.release() }
            }
        }.getOrDefault(false)
        cachedHdrTrack = detected
        return detected
    }

    override suspend fun frameAt(index: Int): DecodedTrackingFrame {
        require(index in 0 until frameCount)
        // For 10-bit HDR (HLG/PQ, e.g. iPhone Dolby Vision), decode the seed frame through the
        // exact same MediaCodec pipeline used by forEachFrame() so luma curve parity between
        // frame 0 and frame 1 is guaranteed; if MediaCodec fails, lock fallback for both.
        if (isHdrTrack()) {
            val codecFrame = withContext(decoderDispatcher) {
                try {
                    decodeSingleFrameWithCodec(index)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
            if (codecFrame != null) {
                preferFallbackForSequence = false
                return codecFrame
            }
            preferFallbackForSequence = true
            return normalizeFrame(fallback().frameAt(index))
        }
        // Normal 8-bit SDR clips try MediaMetadataRetriever first (anti-aliased RGB_565 decode).
        // If MediaMetadataRetriever cannot open or decode a container (e.g. QuickTime .MOV with
        // B-pyramid / edit lists on some OEMs), fall back to hardware MediaCodec + Media3.
        return try {
            normalizeFrame(fallback().frameAt(index))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (mmrError: Exception) {
            val codecFrame = withContext(decoderDispatcher) {
                try {
                    decodeSingleFrameWithCodec(index)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (codecError: Exception) {
                    mmrError.addSuppressed(codecError)
                    null
                }
            }
            codecFrame ?: throw mmrError
        }
    }

    override suspend fun forEachFrame(
        startIndex: Int,
        onFrame: suspend (DecodedTrackingFrame) -> Boolean,
    ) {
        require(startIndex in 0..frameCount)
        if (startIndex == frameCount) return
        if (preferFallbackForSequence) {
            fallback().forEachFrame(startIndex) { fallbackFrame ->
                onFrame(normalizeFrame(fallbackFrame))
            }
            return
        }

        // Release any MediaMetadataRetriever opened for the seed frame before starting hardware
        // MediaCodec sequential decode so budget 3-4 GB devices don't keep two decoders in RAM.
        fallbackSource?.let {
            runCatching { it.close() }
            fallbackSource = null
        }

        var nextIndexToDeliver = startIndex
        var stoppedByConsumer = false
        var hardwareFailed = false
        val expectedBytes = targetWidth * targetHeight

        try {
            coroutineScope {
                val channel = Channel<DecodedTrackingFrame>(capacity = PIPELINE_CAPACITY)
                val freeBuffers = Channel<ByteArray>(capacity = PIPELINE_CAPACITY + 2)
                val producer = launch(decoderDispatcher) {
                    try {
                        decodeSequentialIntoChannel(startIndex, channel, freeBuffers)
                        channel.close()
                    } catch (cancelled: CancellationException) {
                        channel.close(cancelled)
                        throw cancelled
                    } catch (failure: Throwable) {
                        channel.close(failure)
                    }
                }

                var lastPreviewUptimeMs = 0L
                var previewPixelScratch: IntArray? = null
                try {
                    for (decoded in channel) {
                        coroutineContext.ensureActive()
                        if (decoded.frameIndex != nextIndexToDeliver) {
                            hardwareFailed = true
                            break
                        }
                        val observer = previewObserver
                        if (observer != null) {
                            val now = SystemClock.uptimeMillis()
                            val isLast = decoded.frameIndex == frameCount - 1
                            if (isLast || lastPreviewUptimeMs == 0L || now - lastPreviewUptimeMs >= previewMinIntervalMs) {
                                lastPreviewUptimeMs = now
                                val preview = MediaCodecYPlaneExtractor.toPreviewBitmap(
                                    frame = decoded.image,
                                    pixelScratch = previewPixelScratch,
                                )
                                if (previewPixelScratch == null || previewPixelScratch.size < preview.width * preview.height) {
                                    previewPixelScratch = IntArray(preview.width * preview.height)
                                }
                                try {
                                    observer(decoded.frameIndex, decoded.timestampUs, preview, 0)
                                } finally {
                                    preview.recycle()
                                }
                            }
                        }
                        val keepGoing = onFrame(decoded)
                        if (decoded.image.pixels.size == expectedBytes) {
                            freeBuffers.trySend(decoded.image.pixels)
                        }
                        nextIndexToDeliver++
                        if (!keepGoing) {
                            stoppedByConsumer = true
                            break
                        }
                    }
                } catch (cancelled: CancellationException) {
                    producer.cancel()
                    throw cancelled
                } catch (_: Throwable) {
                    hardwareFailed = true
                } finally {
                    producer.cancel()
                    freeBuffers.close()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            hardwareFailed = true
        }

        if (!stoppedByConsumer && (hardwareFailed || nextIndexToDeliver < frameCount)) {
            fallback().forEachFrame(nextIndexToDeliver) { fallbackFrame ->
                onFrame(normalizeFrame(fallbackFrame))
            }
        }
    }

    private suspend fun decodeSingleFrameWithCodec(targetIndex: Int): DecodedTrackingFrame? {
        var captured: DecodedTrackingFrame? = null
        decodeRangeWithCodec(startIndex = targetIndex, endIndexInclusive = targetIndex) { frame ->
            captured = frame
        }
        return captured
    }

    private suspend fun decodeSequentialIntoChannel(
        startIndex: Int,
        channel: Channel<DecodedTrackingFrame>,
        freeBuffers: Channel<ByteArray>? = null,
    ) {
        decodeRangeWithCodec(
            startIndex = startIndex,
            endIndexInclusive = frameCount - 1,
            freeBuffers = freeBuffers,
        ) { frame ->
            channel.send(frame)
        }
    }

    private suspend fun decodeRangeWithCodec(
        startIndex: Int,
        endIndexInclusive: Int,
        freeBuffers: Channel<ByteArray>? = null,
        emit: suspend (DecodedTrackingFrame) -> Unit,
    ) {
        val extractor = openSampleExtractor()
        var codec: MediaCodec? = null
        try {
            val trackIndex = selectVideoTrack(extractor)
                ?: throw IllegalStateException("No video track found.")
            extractor.selectTrack(trackIndex)
            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalStateException("Missing video MIME.")
            val hdrSource = isHdrFormat(format)
            format.setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
            )
            if (hdrSource && Build.VERSION.SDK_INT >= 31) {
                format.setInteger(
                    MediaFormat.KEY_COLOR_TRANSFER_REQUEST,
                    MediaFormat.COLOR_TRANSFER_SDR_VIDEO,
                )
            }

            codec = MediaCodec.createDecoderByType(mime).also { decoder ->
                decoder.configure(format, null, null, 0)
                decoder.start()
            }

            val startPtsUs = index.timeOf(startIndex)
            extractor.seekTo(startPtsUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var eosDrainRetries = 0
            var nextExpected = startIndex
            var rowScratch: ByteArray? = null
            var expandLimitedRange = isLimitedColorRange(format)
            var activeOutputFormat: MediaFormat = format

            while (nextExpected <= endIndexInclusive) {
                coroutineContext.ensureActive()

                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(DEQUEUE_TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                )
                                inputDone = true
                            } else {
                                val pts = extractor.sampleTime
                                val codecFlags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                                } else {
                                    0
                                }
                                codec.queueInputBuffer(inIdx, 0, sampleSize, pts, codecFlags)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, DEQUEUE_TIMEOUT_US)
                when {
                    outIdx >= 0 -> {
                        eosDrainRetries = 0
                        val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        val hasData = bufferInfo.size > 0
                        var emitted: DecodedTrackingFrame? = null
                        try {
                            if (hasData) {
                                val pts = bufferInfo.presentationTimeUs
                                val targetPts = index.timeOf(nextExpected)
                                val toleranceUs = ptsToleranceUs(nextExpected)
                                if (pts + toleranceUs >= targetPts) {
                                    // Match exact target index (allowing minor codec PTS rounding)
                                    val matched = matchFrameIndex(pts, nextExpected, toleranceUs)
                                    if (matched == nextExpected) {
                                        val image = codec.getOutputImage(outIdx)
                                            ?: throw IllegalStateException("Decoder did not expose YUV output Image.")
                                        try {
                                            val plane = image.planes.firstOrNull()
                                                ?: throw IllegalStateException("Missing Y plane.")
                                            val crop = resolveCropRect(image, activeOutputFormat)
                                            val cropL = crop[0]
                                            val cropT = crop[1]
                                            val cropW = crop[2]
                                            val cropH = crop[3]
                                            val rotationToApply = rotationStillRequired(cropW, cropH)
                                            val sampleByteOffset = MediaCodecYPlaneExtractor.lumaSampleByteOffset(
                                                imageFormat = image.format,
                                                pixelStride = plane.pixelStride,
                                                isHdr10Bit = hdrSource || isHdrFormat(activeOutputFormat),
                                            )
                                            val needed = (cropW - 1) * plane.pixelStride + sampleByteOffset + 1
                                            if (rowScratch == null || rowScratch.size < needed) {
                                                rowScratch = ByteArray(needed)
                                            }
                                            val gray = performanceProfiler.measure(TrackingPerformanceProfiler.Stage.BITMAP_TO_GRAY) {
                                                MediaCodecYPlaneExtractor.extractFromByteBuffer(
                                                    buffer = plane.buffer,
                                                    rowStride = plane.rowStride,
                                                    pixelStride = plane.pixelStride,
                                                    cropLeft = cropL,
                                                    cropTop = cropT,
                                                    cropWidth = cropW,
                                                    cropHeight = cropH,
                                                    rotationDegrees = rotationToApply,
                                                    maximumDimension = maximumTrackingDimension,
                                                    rowScratch = rowScratch,
                                                    outputScratch = freeBuffers?.tryReceive()?.getOrNull(),
                                                    targetWidth = targetWidth,
                                                    targetHeight = targetHeight,
                                                    expandLimitedRange = expandLimitedRange,
                                                    sampleByteOffset = sampleByteOffset,
                                                )
                                            }
                                            emitted = DecodedTrackingFrame(
                                                frameIndex = nextExpected,
                                                timestampUs = targetPts,
                                                image = gray,
                                                presentationWidth = presentation.width,
                                                presentationHeight = presentation.height,
                                            )
                                            performanceProfiler.count(TrackingPerformanceProfiler.Metric.DELIVERED_FRAMES)
                                            nextExpected++
                                        } finally {
                                            image.close()
                                        }
                                    } else if (matched > nextExpected) {
                                        // Decoder skipped an indexed frame -> bail out to exact fallback
                                        throw IllegalStateException("Hardware decoder skipped frame $nextExpected.")
                                    }
                                }
                            }
                        } finally {
                            codec.releaseOutputBuffer(outIdx, false)
                        }
                        if (emitted != null) {
                            emit(emitted)
                        }
                        if (isEos) break
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        activeOutputFormat = codec.outputFormat
                        expandLimitedRange = isLimitedColorRange(activeOutputFormat)
                    }
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (inputDone && ++eosDrainRetries >= MAX_EOS_DRAIN_RETRIES) break
                    }
                }
            }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun isHdrFormat(format: MediaFormat): Boolean {
        if (format.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
            val transfer = runCatching { format.getInteger(MediaFormat.KEY_COLOR_TRANSFER) }.getOrNull()
            if (transfer != null && isHdrColorTransfer(transfer)) return true
        }
        val mime = format.getString(MediaFormat.KEY_MIME)
        if (mime == MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION) return true
        if (format.containsKey(MediaFormat.KEY_PROFILE)) {
            val profile = runCatching { format.getInteger(MediaFormat.KEY_PROFILE) }.getOrNull()
            if (mime == MediaFormat.MIMETYPE_VIDEO_HEVC && profile != null &&
                (profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 ||
                    profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 ||
                    (Build.VERSION.SDK_INT >= 29 &&
                        profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus))
            ) {
                return true
            }
        }
        return false
    }

    private fun isLimitedColorRange(format: MediaFormat): Boolean {
        if (!format.containsKey(MediaFormat.KEY_COLOR_RANGE)) return true
        return runCatching { format.getInteger(MediaFormat.KEY_COLOR_RANGE) }
            .getOrDefault(MediaFormat.COLOR_RANGE_LIMITED) != MediaFormat.COLOR_RANGE_FULL
    }

    private fun resolveCropRect(image: android.media.Image, format: MediaFormat): IntArray {
        val imgW = image.width
        val imgH = image.height
        val crop = image.cropRect
        var left = if (crop.width() > 0 && crop.height() > 0) crop.left.coerceIn(0, imgW - 1) else 0
        var top = if (crop.width() > 0 && crop.height() > 0) crop.top.coerceIn(0, imgH - 1) else 0
        var width = if (crop.width() > 0 && crop.height() > 0) crop.width().coerceIn(1, imgW - left) else imgW
        var height = if (crop.width() > 0 && crop.height() > 0) crop.height().coerceIn(1, imgH - top) else imgH

        if (width == imgW && height == imgH &&
            format.containsKey("crop-left") && format.containsKey("crop-right") &&
            format.containsKey("crop-top") && format.containsKey("crop-bottom")
        ) {
            val fLeft = format.getInteger("crop-left").coerceIn(0, imgW - 1)
            val fTop = format.getInteger("crop-top").coerceIn(0, imgH - 1)
            val fWidth = (format.getInteger("crop-right") - fLeft + 1).coerceIn(1, imgW - fLeft)
            val fHeight = (format.getInteger("crop-bottom") - fTop + 1).coerceIn(1, imgH - fTop)
            left = fLeft
            top = fTop
            width = fWidth
            height = fHeight
        }
        // Trim uncropped 16px macroblock padding when dimensions exceed the container's encoded size.
        if (left == 0 && width > index.width && width - index.width <= 32) width = index.width
        if (top == 0 && height > index.height && height - index.height <= 32) height = index.height
        return intArrayOf(left, top, width, height)
    }

    private fun rotationStillRequired(cropWidth: Int, cropHeight: Int): Int {
        val rotation = ((index.rotationDegrees % 360) + 360) % 360
        if (rotation == 0 || rotation == 180) return rotation
        val decodedAspect = cropWidth.toDouble() / cropHeight
        val presentationAspect = presentation.width.toDouble() / presentation.height
        val encodedAspect = index.width.toDouble() / index.height
        return if (abs(decodedAspect - presentationAspect) < abs(decodedAspect - encodedAspect)) 0 else rotation
    }

    private fun ptsToleranceUs(expectedIndex: Int): Long {
        val stepUs = when {
            expectedIndex + 1 < frameCount -> index.timeOf(expectedIndex + 1) - index.timeOf(expectedIndex)
            expectedIndex > 0 -> index.timeOf(expectedIndex) - index.timeOf(expectedIndex - 1)
            else -> 16_667L
        }.coerceAtLeast(1_000L)
        return (stepUs / 3L).coerceIn(MIN_PTS_TOLERANCE_US, MAX_PTS_TOLERANCE_US)
    }

    private fun matchFrameIndex(ptsUs: Long, expectedIndex: Int, toleranceUs: Long): Int {
        val expectedPts = index.timeOf(expectedIndex)
        if (abs(ptsUs - expectedPts) <= toleranceUs) return expectedIndex
        if (ptsUs < expectedPts) return -1
        var probe = expectedIndex + 1
        while (probe < frameCount && probe <= expectedIndex + 4) {
            if (abs(ptsUs - index.timeOf(probe)) <= toleranceUs) return probe
            probe++
        }
        return if (ptsUs > expectedPts) expectedIndex + 1 else -1
    }

    private interface TrackingSampleExtractor {
        val trackCount: Int
        fun getTrackFormat(trackIndex: Int): MediaFormat
        fun selectTrack(trackIndex: Int)
        fun seekTo(timeUs: Long, mode: Int)
        fun readSampleData(byteBuf: ByteBuffer, offset: Int): Int
        val sampleTime: Long
        val sampleFlags: Int
        fun advance(): Boolean
        fun release()
    }

    private class PlatformTrackingExtractor(private val delegate: MediaExtractor) : TrackingSampleExtractor {
        override val trackCount: Int get() = delegate.trackCount
        override fun getTrackFormat(trackIndex: Int): MediaFormat = delegate.getTrackFormat(trackIndex)
        override fun selectTrack(trackIndex: Int) = delegate.selectTrack(trackIndex)
        override fun seekTo(timeUs: Long, mode: Int) = delegate.seekTo(timeUs, mode)
        override fun readSampleData(byteBuf: ByteBuffer, offset: Int): Int = delegate.readSampleData(byteBuf, offset)
        override val sampleTime: Long get() = delegate.sampleTime
        override val sampleFlags: Int get() = delegate.sampleFlags
        override fun advance(): Boolean = delegate.advance()
        override fun release() = delegate.release()
    }

    @OptIn(UnstableApi::class)
    private class Media3TrackingExtractor(
        private val delegate: MediaExtractorCompat,
        private val tempFileToDelete: File? = null,
    ) : TrackingSampleExtractor {
        override val trackCount: Int get() = delegate.trackCount
        override fun getTrackFormat(trackIndex: Int): MediaFormat = delegate.getTrackFormat(trackIndex)
        override fun selectTrack(trackIndex: Int) = delegate.selectTrack(trackIndex)
        override fun seekTo(timeUs: Long, mode: Int) = delegate.seekTo(timeUs, mode)
        override fun readSampleData(byteBuf: ByteBuffer, offset: Int): Int = delegate.readSampleData(byteBuf, offset)
        override val sampleTime: Long get() = delegate.sampleTime
        override val sampleFlags: Int get() = delegate.sampleFlags
        override fun advance(): Boolean = delegate.advance()
        override fun release() {
            try {
                delegate.release()
            } finally {
                tempFileToDelete?.let { runCatching { it.delete() } }
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun openSampleExtractor(): TrackingSampleExtractor {
        var primaryFailure: Exception? = null
        // Tier 1: Platform MediaExtractor via FileDescriptor
        run {
            val platform = MediaExtractor()
            try {
                val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                if (pfd != null) {
                    pfd.use { descriptor ->
                        platform.setDataSource(descriptor.fileDescriptor)
                    }
                    return PlatformTrackingExtractor(platform)
                }
                platform.release()
                primaryFailure = IllegalStateException("Unable to open video descriptor.")
            } catch (cancelled: CancellationException) {
                runCatching { platform.release() }
                throw cancelled
            } catch (error: Exception) {
                runCatching { platform.release() }
                primaryFailure = error
            }
        }
        // Tier 2: Platform MediaExtractor via ContentResolver URI
        run {
            val platform = MediaExtractor()
            try {
                platform.setDataSource(context, uri, null)
                return PlatformTrackingExtractor(platform)
            } catch (cancelled: CancellationException) {
                runCatching { platform.release() }
                throw cancelled
            } catch (error: Exception) {
                runCatching { platform.release() }
                primaryFailure?.let { error.addSuppressed(it) }
                primaryFailure = error
            }
        }
        // Tier 3: Media3 MediaExtractorCompat via URI (handles iPhone .MOV / OEM content URIs)
        run {
            val compat = MediaExtractorCompat(context)
            try {
                compat.setDataSource(uri, 0L)
                return Media3TrackingExtractor(compat)
            } catch (cancelled: CancellationException) {
                runCatching { compat.release() }
                throw cancelled
            } catch (error: Exception) {
                runCatching { compat.release() }
                primaryFailure?.let { error.addSuppressed(it) }
                primaryFailure = error
            }
        }
        // Tier 4: Media3 MediaExtractorCompat via temporary cache copy (matches VideoFrameIndexer)
        val tempFile = File.createTempFile("oj_trk_", ".tmp", context.cacheDir)
        val compat = MediaExtractorCompat(DefaultExtractorsFactory(), FileDataSource.Factory())
        try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Unable to open video stream.")
            stream.use { input ->
                tempFile.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var copied = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        copied += read
                        require(copied <= MAX_FALLBACK_COPY_BYTES) {
                            "Video exceeds temporary decode cache limit."
                        }
                        output.write(buffer, 0, read)
                    }
                }
            }
            compat.setDataSource(Uri.fromFile(tempFile), 0L)
            return Media3TrackingExtractor(compat, tempFileToDelete = tempFile)
        } catch (cancelled: CancellationException) {
            runCatching { compat.release() }
            runCatching { tempFile.delete() }
            throw cancelled
        } catch (fallbackError: Exception) {
            runCatching { compat.release() }
            runCatching { tempFile.delete() }
            primaryFailure?.let { fallbackError.addSuppressed(it) }
            throw fallbackError
        }
    }

    private fun selectVideoTrack(extractor: TrackingSampleExtractor): Int? =
        VideoIndexerFallback.selectPreferredVideoTrackIndex(
            List(extractor.trackCount) { i ->
                extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
            },
        ).takeIf { it >= 0 }

    override fun close() {
        fallbackSource?.close()
        fallbackSource = null
    }

    private companion object {
        const val PIPELINE_CAPACITY = 3
        const val DEQUEUE_TIMEOUT_US = 10_000L
        const val MAX_EOS_DRAIN_RETRIES = 50
        const val MIN_PTS_TOLERANCE_US = 1_500L
        const val MAX_PTS_TOLERANCE_US = 6_000L
        const val DEFAULT_PREVIEW_MIN_INTERVAL_MS = 150L
        const val MAX_FALLBACK_COPY_BYTES = 512L * 1024L * 1024L

        fun isHdrColorTransfer(transfer: Int): Boolean =
            transfer == MediaFormat.COLOR_TRANSFER_HLG || transfer == MediaFormat.COLOR_TRANSFER_ST2084
    }
}

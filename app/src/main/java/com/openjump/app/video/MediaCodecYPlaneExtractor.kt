package com.openjump.app.video

import android.graphics.Bitmap
import com.openjump.app.tracking.GrayFrame
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Extracts a downsampled, presentation-oriented [GrayFrame] directly from a MediaCodec YUV420
 * luma (Y) plane without allocating intermediate RGB bitmaps or performing RGB-to-gray math.
 */
object MediaCodecYPlaneExtractor {

    /**
     * Maps studio/limited-range luma [16..235] to full-range [0..255] so MediaCodec Y-plane frames
     * match MediaMetadataRetriever RGB-converted luminance and preserve KLT brightness constancy.
     */
    internal val LIMITED_RANGE_TO_FULL_LUT: ByteArray = ByteArray(256) { y ->
        (((y - 16) * 255 + 109) / 219).coerceIn(0, 255).toByte()
    }

    /** Android [android.graphics.ImageFormat.YCBCR_P010] constant (API 33+, value 54). */
    internal const val IMAGE_FORMAT_YCBCR_P010 = 54

    /**
     * Returns the byte offset of the 8-bit MSB luma byte inside each [pixelStride]-byte sample.
     *
     * On 8-bit YUV420 planes (`pixelStride == 1`, or interleaved 8-bit buffers), luma lives at
     * offset `0`. On 10-bit little-endian P010 planes (`ImageFormat.YCBCR_P010` or 10-bit HDR
     * planes with `pixelStride == 2`), each 16-bit word stores the 10-bit sample in bits `[15:6]`,
     * so byte `1` holds the 8 most-significant luma bits while byte `0` holds only the 2 LSB noise
     * bits.
     */
    internal fun lumaSampleByteOffset(
        imageFormat: Int,
        pixelStride: Int,
        isHdr10Bit: Boolean = false,
    ): Int = if (pixelStride >= 2 && (imageFormat == IMAGE_FORMAT_YCBCR_P010 || (isHdr10Bit && pixelStride == 2))) {
        1
    } else {
        0
    }

    /**
     * Pure JVM-testable extraction from a byte array backing a luma (Y) plane.
     */
    fun extractFromByteArray(
        yBytes: ByteArray,
        bufferOffset: Int = 0,
        rowStride: Int,
        pixelStride: Int,
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int,
        rotationDegrees: Int,
        maximumDimension: Int,
        targetWidth: Int? = null,
        targetHeight: Int? = null,
        expandLimitedRange: Boolean = false,
        sampleByteOffset: Int = 0,
    ): GrayFrame {
        require(cropWidth > 0 && cropHeight > 0)
        require(rowStride > 0 && pixelStride > 0)
        require(sampleByteOffset in 0 until pixelStride)
        require(maximumDimension >= 1)
        val rot = ((rotationDegrees % 360) + 360) % 360
        require(rot == 0 || rot == 90 || rot == 180 || rot == 270)

        val swaps = rot == 90 || rot == 270
        val orientedW = if (swaps) cropHeight else cropWidth
        val orientedH = if (swaps) cropWidth else cropHeight
        val (outW, outH) = if (targetWidth != null && targetHeight != null) {
            require(targetWidth > 0 && targetHeight > 0)
            targetWidth to targetHeight
        } else {
            outputSize(orientedW, orientedH, maximumDimension)
        }
        val output = ByteArray(Math.multiplyExact(outW, outH))
        val lut = if (expandLimitedRange) LIMITED_RANGE_TO_FULL_LUT else null
        val xMap = IntArray(outW) { sampleCoord(it, orientedW, outW) }
        val yMap = IntArray(outH) { sampleCoord(it, orientedH, outH) }

        for (y in 0 until outH) {
            val oy = yMap[y]
            val rowOut = y * outW
            for (x in 0 until outW) {
                val ox = xMap[x]
                val sx: Int
                val sy: Int
                when (rot) {
                    0 -> { sx = ox; sy = oy }
                    90 -> { sx = oy; sy = cropHeight - 1 - ox }
                    180 -> { sx = cropWidth - 1 - ox; sy = cropHeight - 1 - oy }
                    270 -> { sx = cropWidth - 1 - oy; sy = ox }
                    else -> { sx = ox; sy = oy }
                }
                val idx = bufferOffset + (cropTop + sy) * rowStride + (cropLeft + sx) * pixelStride + sampleByteOffset
                val raw = yBytes[idx]
                output[rowOut + x] = if (lut != null) lut[raw.toInt() and 0xFF] else raw
            }
        }
        return GrayFrame(outW, outH, output)
    }

    private class YPlaneScratch {
        private var cachedRot = -1
        private var cachedCropW = -1
        private var cachedCropH = -1
        private var cachedOutW = -1
        private var cachedOutH = -1
        private var cachedPixelStride = -1
        private var cachedSampleOffset = -1
        var primarySrcOffsets = IntArray(0)
            private set
        var rowSourceCoords = IntArray(0)
            private set

        fun ensureExtractMaps(
            rot: Int,
            cropWidth: Int,
            cropHeight: Int,
            outW: Int,
            outH: Int,
            pixelStride: Int,
            sampleByteOffset: Int,
        ) {
            if (cachedRot == rot &&
                cachedCropW == cropWidth &&
                cachedCropH == cropHeight &&
                cachedOutW == outW &&
                cachedOutH == outH &&
                cachedPixelStride == pixelStride &&
                cachedSampleOffset == sampleByteOffset
            ) {
                return
            }
            cachedRot = rot
            cachedCropW = cropWidth
            cachedCropH = cropHeight
            cachedOutW = outW
            cachedOutH = outH
            cachedPixelStride = pixelStride
            cachedSampleOffset = sampleByteOffset

            val swaps = rot == 90 || rot == 270
            val orientedW = if (swaps) cropHeight else cropWidth
            val orientedH = if (swaps) cropWidth else cropHeight
            if (!swaps) {
                if (primarySrcOffsets.size < outW) primarySrcOffsets = IntArray(outW)
                if (rowSourceCoords.size < outH) rowSourceCoords = IntArray(outH)
                for (x in 0 until outW) {
                    val ox = sampleCoord(x, orientedW, outW)
                    val sx = if (rot == 180) cropWidth - 1 - ox else ox
                    primarySrcOffsets[x] = sx * pixelStride + sampleByteOffset
                }
                for (y in 0 until outH) {
                    val oy = sampleCoord(y, orientedH, outH)
                    rowSourceCoords[y] = if (rot == 180) cropHeight - 1 - oy else oy
                }
            } else {
                if (primarySrcOffsets.size < outH) primarySrcOffsets = IntArray(outH)
                if (rowSourceCoords.size < outW) rowSourceCoords = IntArray(outW)
                for (y in 0 until outH) {
                    val oy = sampleCoord(y, orientedH, outH)
                    val sx = if (rot == 90) oy else cropWidth - 1 - oy
                    primarySrcOffsets[y] = sx * pixelStride + sampleByteOffset
                }
                for (x in 0 until outW) {
                    val ox = sampleCoord(x, orientedW, outW)
                    rowSourceCoords[x] = if (rot == 90) cropHeight - 1 - ox else ox
                }
            }
        }

        private var cachedPreviewSrcW = -1
        private var cachedPreviewSrcH = -1
        private var cachedPreviewOutW = -1
        private var cachedPreviewOutH = -1
        var previewXMap = IntArray(0)
            private set
        var previewYOffsets = IntArray(0)
            private set

        fun ensurePreviewMaps(srcW: Int, srcH: Int, w: Int, h: Int) {
            if (cachedPreviewSrcW == srcW &&
                cachedPreviewSrcH == srcH &&
                cachedPreviewOutW == w &&
                cachedPreviewOutH == h
            ) {
                return
            }
            cachedPreviewSrcW = srcW
            cachedPreviewSrcH = srcH
            cachedPreviewOutW = w
            cachedPreviewOutH = h
            if (previewXMap.size < w) previewXMap = IntArray(w)
            if (previewYOffsets.size < h) previewYOffsets = IntArray(h)
            for (x in 0 until w) previewXMap[x] = sampleCoord(x, srcW, w)
            for (y in 0 until h) previewYOffsets[y] = sampleCoord(y, srcH, h) * srcW
        }
    }

    private val scratchLocal = ThreadLocal.withInitial { YPlaneScratch() }

    /**
     * Direct extraction from a MediaCodec [ByteBuffer] (luma plane `image.planes[0].buffer`).
     * Reads row-by-row into a tiny reusable row buffer when possible, avoiding full-frame copies.
     */
    fun extractFromByteBuffer(
        buffer: ByteBuffer,
        rowStride: Int,
        pixelStride: Int,
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int,
        rotationDegrees: Int,
        maximumDimension: Int,
        rowScratch: ByteArray? = null,
        outputScratch: ByteArray? = null,
        targetWidth: Int? = null,
        targetHeight: Int? = null,
        expandLimitedRange: Boolean = false,
        mirrorHorizontal: Boolean = false,
        sampleByteOffset: Int = 0,
    ): GrayFrame {
        require(cropWidth > 0 && cropHeight > 0)
        require(rowStride > 0 && pixelStride > 0)
        require(sampleByteOffset in 0 until pixelStride)
        require(maximumDimension >= 1)
        val rot = ((rotationDegrees % 360) + 360) % 360
        require(rot == 0 || rot == 90 || rot == 180 || rot == 270)

        val basePos = buffer.position()
        val swaps = rot == 90 || rot == 270
        val orientedW = if (swaps) cropHeight else cropWidth
        val orientedH = if (swaps) cropWidth else cropHeight
        val (outW, outH) = if (targetWidth != null && targetHeight != null) {
            require(targetWidth > 0 && targetHeight > 0)
            targetWidth to targetHeight
        } else {
            outputSize(orientedW, orientedH, maximumDimension)
        }
        val outPixelCount = Math.multiplyExact(outW, outH)
        val output = if (outputScratch != null && outputScratch.size == outPixelCount) {
            outputScratch
        } else {
            ByteArray(outPixelCount)
        }
        val lut = if (expandLimitedRange) LIMITED_RANGE_TO_FULL_LUT else null

        val neededRowBytes = (cropWidth - 1) * pixelStride + sampleByteOffset + 1
        val scratch = if (rowScratch != null && rowScratch.size >= neededRowBytes) {
            rowScratch
        } else {
            ByteArray(neededRowBytes)
        }
        val tlScratch = scratchLocal.get()!!
        tlScratch.ensureExtractMaps(rot, cropWidth, cropHeight, outW, outH, pixelStride, sampleByteOffset)
        val primaryOffsets = tlScratch.primarySrcOffsets
        val rowCoords = tlScratch.rowSourceCoords

        try {
            if (!swaps) {
                for (y in 0 until outH) {
                    val sy = rowCoords[y]
                    val rowStart = basePos + (cropTop + sy) * rowStride + cropLeft * pixelStride
                    buffer.position(rowStart)
                    buffer.get(scratch, 0, neededRowBytes)
                    val outRow = y * outW
                    if (!mirrorHorizontal) {
                        if (lut != null) {
                            for (x in 0 until outW) {
                                output[outRow + x] = lut[scratch[primaryOffsets[x]].toInt() and 0xFF]
                            }
                        } else {
                            for (x in 0 until outW) {
                                output[outRow + x] = scratch[primaryOffsets[x]]
                            }
                        }
                    } else {
                        val lastCol = outW - 1
                        if (lut != null) {
                            for (x in 0 until outW) {
                                output[outRow + lastCol - x] = lut[scratch[primaryOffsets[x]].toInt() and 0xFF]
                            }
                        } else {
                            for (x in 0 until outW) {
                                output[outRow + lastCol - x] = scratch[primaryOffsets[x]]
                            }
                        }
                    }
                }
            } else {
                for (x in 0 until outW) {
                    val sy = rowCoords[x]
                    val rowStart = basePos + (cropTop + sy) * rowStride + cropLeft * pixelStride
                    buffer.position(rowStart)
                    buffer.get(scratch, 0, neededRowBytes)
                    val destX = if (mirrorHorizontal) outW - 1 - x else x
                    if (lut != null) {
                        var outIdx = destX
                        for (y in 0 until outH) {
                            output[outIdx] = lut[scratch[primaryOffsets[y]].toInt() and 0xFF]
                            outIdx += outW
                        }
                    } else {
                        var outIdx = destX
                        for (y in 0 until outH) {
                            output[outIdx] = scratch[primaryOffsets[y]]
                            outIdx += outW
                        }
                    }
                }
            }
        } finally {
            buffer.position(basePos)
        }
        return GrayFrame(outW, outH, output)
    }

    /** Guarantees exact [targetWidth]×[targetHeight] dimensions without copying when already matched. */
    fun normalizeSize(frame: GrayFrame, targetWidth: Int, targetHeight: Int): GrayFrame {
        require(targetWidth > 0 && targetHeight > 0)
        if (frame.width == targetWidth && frame.height == targetHeight) return frame
        val output = ByteArray(Math.multiplyExact(targetWidth, targetHeight))
        val src = frame.pixels
        val srcW = frame.width
        val srcH = frame.height
        val xMap = IntArray(targetWidth) { sampleCoord(it, srcW, targetWidth) }
        for (y in 0 until targetHeight) {
            val sy = sampleCoord(y, srcH, targetHeight) * srcW
            val outRow = y * targetWidth
            for (x in 0 until targetWidth) {
                output[outRow + x] = src[sy + xMap[x]]
            }
        }
        return GrayFrame(targetWidth, targetHeight, output)
    }

    /** Builds a compact RGB_565 preview bitmap directly from a [GrayFrame] (already oriented). */
    fun toPreviewBitmap(
        frame: GrayFrame,
        maxSide: Int = 384,
        pixelScratch: IntArray? = null,
    ): Bitmap {
        val (w, h) = outputSize(frame.width, frame.height, maxSide)
        val count = w * h
        val pixels = if (pixelScratch != null && pixelScratch.size >= count) pixelScratch else IntArray(count)
        val src = frame.pixels
        val srcW = frame.width
        val srcH = frame.height
        val tlScratch = scratchLocal.get()!!
        tlScratch.ensurePreviewMaps(srcW, srcH, w, h)
        val xMap = tlScratch.previewXMap
        val yOffsets = tlScratch.previewYOffsets
        for (y in 0 until h) {
            val sy = yOffsets[y]
            val outRow = y * w
            for (x in 0 until w) {
                val luma = src[sy + xMap[x]].toInt() and 0xFF
                pixels[outRow + x] = (0xFF shl 24) or (luma shl 16) or (luma shl 8) or luma
            }
        }
        return Bitmap.createBitmap(pixels, 0, w, w, h, Bitmap.Config.RGB_565)
    }

    private fun outputSize(width: Int, height: Int, maxDim: Int): Pair<Int, Int> {
        val scale = minOf(1.0, maxDim.toDouble() / max(width, height))
        return (width * scale).roundToInt().coerceAtLeast(1) to
            (height * scale).roundToInt().coerceAtLeast(1)
    }

    private fun sampleCoord(index: Int, sourceExtent: Int, outputExtent: Int): Int =
        (index.toLong() * sourceExtent / outputExtent).toInt()

    private fun mapToEncoded(
        ox: Int,
        oy: Int,
        cropWidth: Int,
        cropHeight: Int,
        rot: Int,
    ): Pair<Int, Int> = when (rot) {
        0 -> ox to oy
        90 -> oy to (cropHeight - 1 - ox)
        180 -> (cropWidth - 1 - ox) to (cropHeight - 1 - oy)
        270 -> (cropWidth - 1 - oy) to ox
        else -> ox to oy
    }
}

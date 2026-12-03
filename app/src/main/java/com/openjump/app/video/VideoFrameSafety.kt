package com.openjump.app.video

import com.openjump.app.tracking.GrayFrame
import kotlin.math.max
import kotlin.math.roundToInt

/** Fixed resource envelope for video metadata and temporary tracking-frame conversion. */
internal object VideoFrameSafety {
    const val MAX_FRAME_COUNT = 250_000
    const val MAX_TRACK_COUNT = 64
    const val MAX_DIMENSION = 16_384
    const val MAX_FRAME_AREA = 12_000_000L
    const val MAX_WORKING_BYTES = 64L * 1024L * 1024L
    private const val PREVIEW_COPY_ALLOWANCE_BYTES = 384L * 384L * 4L
    const val MAX_INDEXED_BATCH = 8

    fun checkedArea(width: Int, height: Int): Long {
        require(width in 1..MAX_DIMENSION && height in 1..MAX_DIMENSION) {
            "Video dimensions exceed the processing limit."
        }
        val area = Math.multiplyExact(width.toLong(), height.toLong())
        require(area <= MAX_FRAME_AREA) { "Video frame exceeds the processing limit." }
        return area
    }

    fun checkedGraySize(width: Int, height: Int, maximumDimension: Int): Pair<Int, Int> {
        require(maximumDimension >= 1)
        checkedArea(width, height)
        val scale = minOf(1.0, maximumDimension.toDouble() / max(width, height))
        val grayWidth = (width * scale).roundToInt().coerceAtLeast(1)
        val grayHeight = (height * scale).roundToInt().coerceAtLeast(1)
        Math.multiplyExact(grayWidth, grayHeight)
        return grayWidth to grayHeight
    }

    /** Conservative pre-decode count: padded ARGB_8888 storage + grayscale output + row scratch. */
    fun indexedBatchSize(width: Int, height: Int, maximumDimension: Int): Int {
        val area = checkedArea(width, height)
        val (grayWidth, grayHeight) = checkedGraySize(width, height, maximumDimension)
        val grayBytes = Math.multiplyExact(grayWidth.toLong(), grayHeight.toLong())
        val bitmapUpperBound = Math.addExact(
            Math.multiplyExact(area, 4L),
            Math.multiplyExact(max(width, height).toLong(), 64L),
        )
        val perFrame = Math.addExact(bitmapUpperBound, grayBytes)
        val rowScratch = Math.multiplyExact(max(width, height).toLong(), 4L)
        val available = MAX_WORKING_BYTES - rowScratch - PREVIEW_COPY_ALLOWANCE_BYTES
        require(available >= perFrame) { "Video frame exceeds the processing budget." }
        return (available / perFrame).coerceIn(1L, MAX_INDEXED_BATCH.toLong()).toInt()
    }

    /** Validate actual decoded storage before grayscale or row scratch arrays are allocated. */
    fun validateDecodedBatch(
        dimensionsAndAllocations: List<Triple<Int, Int, Int>>,
        maximumDimension: Int,
    ) {
        require(dimensionsAndAllocations.isNotEmpty())
        var total = 0L
        var widest = 0
        dimensionsAndAllocations.forEach { (width, height, allocationBytes) ->
            val area = checkedArea(width, height)
            require(allocationBytes > 0) { "Decoded frame has no allocated pixel storage." }
            val allocation = allocationBytes.toLong()
            require(allocation <= MAX_WORKING_BYTES) { "Decoded frame exceeds the processing budget." }
            val (grayWidth, grayHeight) = checkedGraySize(width, height, maximumDimension)
            val grayBytes = Math.multiplyExact(grayWidth.toLong(), grayHeight.toLong())
            total = Math.addExact(total, Math.addExact(allocation, grayBytes))
            widest = max(widest, width)
        }
        total = Math.addExact(total, Math.multiplyExact(widest.toLong(), 4L))
        total = Math.addExact(total, PREVIEW_COPY_ALLOWANCE_BYTES)
        require(total <= MAX_WORKING_BYTES) { "Decoded frame batch exceeds the processing budget." }
    }

    /**
     * Exact coordinate sampling with bounded row scratch, including post-rotation geometry.
     *
     * When [antiAlias] is true and downscaling is active, averages each source pixel block using a
     * box filter so high-contrast plate rims do not alias and fragment edge/arc detection.
     */
    fun toGray(
        sourceWidth: Int,
        sourceHeight: Int,
        rotationDegrees: Int,
        maximumDimension: Int,
        antiAlias: Boolean = false,
        readRow: (y: Int, destination: IntArray) -> Unit,
    ): GrayFrame {
        checkedArea(sourceWidth, sourceHeight)
        require(rotationDegrees in setOf(0, 90, 180, 270))
        val swaps = rotationDegrees == 90 || rotationDegrees == 270
        val orientedWidth = if (swaps) sourceHeight else sourceWidth
        val orientedHeight = if (swaps) sourceWidth else sourceHeight
        val (outputWidth, outputHeight) = checkedGraySize(orientedWidth, orientedHeight, maximumDimension)
        val output = ByteArray(Math.multiplyExact(outputWidth, outputHeight))
        val row = IntArray(sourceWidth)
        val useBoxFilter = antiAlias && (orientedWidth > outputWidth || orientedHeight > outputHeight)

        if (!useBoxFilter) {
            if (!swaps) {
                for (y in 0 until outputHeight) {
                    val orientedY = sampleCoordinate(y, orientedHeight, outputHeight)
                    val sourceY = if (rotationDegrees == 180) sourceHeight - 1 - orientedY else orientedY
                    readRow(sourceY, row)
                    for (x in 0 until outputWidth) {
                        val orientedX = sampleCoordinate(x, orientedWidth, outputWidth)
                        val sourceX = if (rotationDegrees == 180) sourceWidth - 1 - orientedX else orientedX
                        output[y * outputWidth + x] = luminance(row[sourceX])
                    }
                }
            } else {
                for (x in 0 until outputWidth) {
                    val orientedX = sampleCoordinate(x, orientedWidth, outputWidth)
                    val sourceY = if (rotationDegrees == 90) sourceHeight - 1 - orientedX else orientedX
                    readRow(sourceY, row)
                    for (y in 0 until outputHeight) {
                        val orientedY = sampleCoordinate(y, orientedHeight, outputHeight)
                        val sourceX = if (rotationDegrees == 90) orientedY else sourceWidth - 1 - orientedY
                        output[y * outputWidth + x] = luminance(row[sourceX])
                    }
                }
            }
            return GrayFrame(outputWidth, outputHeight, output)
        }

        if (!swaps) {
            val xStart = IntArray(outputWidth) { sampleCoordinate(it, orientedWidth, outputWidth) }
            val xEnd = IntArray(outputWidth) { x ->
                max(xStart[x] + 1, sampleCoordinate(x + 1, orientedWidth, outputWidth))
            }
            val rowSums = IntArray(outputWidth)
            for (y in 0 until outputHeight) {
                val oy0 = sampleCoordinate(y, orientedHeight, outputHeight)
                val oy1 = max(oy0 + 1, sampleCoordinate(y + 1, orientedHeight, outputHeight))
                val yCount = oy1 - oy0
                rowSums.fill(0)
                for (oy in oy0 until oy1) {
                    val sourceY = if (rotationDegrees == 180) sourceHeight - 1 - oy else oy
                    readRow(sourceY, row)
                    for (x in 0 until outputWidth) {
                        var sum = rowSums[x]
                        val ox0 = xStart[x]
                        val ox1 = xEnd[x]
                        if (rotationDegrees == 180) {
                            for (ox in ox0 until ox1) {
                                sum += luminanceUnsigned(row[sourceWidth - 1 - ox])
                            }
                        } else {
                            for (ox in ox0 until ox1) {
                                sum += luminanceUnsigned(row[ox])
                            }
                        }
                        rowSums[x] = sum
                    }
                }
                val outRow = y * outputWidth
                for (x in 0 until outputWidth) {
                    val count = yCount * (xEnd[x] - xStart[x])
                    output[outRow + x] = ((rowSums[x] + count / 2) / count).coerceIn(0, 255).toByte()
                }
            }
        } else {
            val yStart = IntArray(outputHeight) { sampleCoordinate(it, orientedHeight, outputHeight) }
            val yEnd = IntArray(outputHeight) { y ->
                max(yStart[y] + 1, sampleCoordinate(y + 1, orientedHeight, outputHeight))
            }
            val colSums = IntArray(outputHeight)
            for (x in 0 until outputWidth) {
                val ox0 = sampleCoordinate(x, orientedWidth, outputWidth)
                val ox1 = max(ox0 + 1, sampleCoordinate(x + 1, orientedWidth, outputWidth))
                val xCount = ox1 - ox0
                colSums.fill(0)
                for (ox in ox0 until ox1) {
                    val sourceY = if (rotationDegrees == 90) sourceHeight - 1 - ox else ox
                    readRow(sourceY, row)
                    for (y in 0 until outputHeight) {
                        var sum = colSums[y]
                        val oy0 = yStart[y]
                        val oy1 = yEnd[y]
                        if (rotationDegrees == 90) {
                            for (oy in oy0 until oy1) {
                                sum += luminanceUnsigned(row[oy])
                            }
                        } else {
                            for (oy in oy0 until oy1) {
                                sum += luminanceUnsigned(row[sourceWidth - 1 - oy])
                            }
                        }
                        colSums[y] = sum
                    }
                }
                for (y in 0 until outputHeight) {
                    val count = xCount * (yEnd[y] - yStart[y])
                    output[y * outputWidth + x] = ((colSums[y] + count / 2) / count).coerceIn(0, 255).toByte()
                }
            }
        }
        return GrayFrame(outputWidth, outputHeight, output)
    }

    private fun sampleCoordinate(index: Int, sourceExtent: Int, outputExtent: Int): Int =
        (index.toLong() * sourceExtent / outputExtent).toInt()

    private fun luminanceUnsigned(color: Int): Int {
        val red = color shr 16 and 0xFF
        val green = color shr 8 and 0xFF
        val blue = color and 0xFF
        return (77 * red + 150 * green + 29 * blue) shr 8
    }

    private fun luminance(color: Int): Byte = luminanceUnsigned(color).toByte()
}

package com.openjump.app.video

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoFrameSafetyTest {

    @Test
    fun `dimension and area validation uses bounded checked geometry`() {
        assertEquals(8_294_400L, VideoFrameSafety.checkedArea(3840, 2160))
        assertThrows(IllegalArgumentException::class.java) {
            VideoFrameSafety.checkedArea(16_385, 100)
        }
        assertThrows(IllegalArgumentException::class.java) {
            VideoFrameSafety.checkedArea(4000, 4000)
        }
    }

    @Test
    fun `indexed batch budget includes conservative bitmap storage and gray output`() {
        assertEquals(1, VideoFrameSafety.indexedBatchSize(4000, 3000, 720))
        val hdBatch = VideoFrameSafety.indexedBatchSize(1920, 1080, 720)
        assertTrue(hdBatch in 1..VideoFrameSafety.MAX_INDEXED_BATCH)
    }

    @Test
    fun `actual allocation batch is rejected before conversion when total exceeds budget`() {
        assertThrows(IllegalArgumentException::class.java) {
            VideoFrameSafety.validateDecodedBatch(
                List(3) { Triple(1920, 1080, 30 * 1024 * 1024) },
                maximumDimension = 720,
            )
        }
    }

    @Test
    fun `bounded nearest sampling preserves non-multiple dimensions and 0 90 180 270 rotations`() {
        fun frame(rotation: Int) = VideoFrameSafety.toGray(
            sourceWidth = 5,
            sourceHeight = 3,
            rotationDegrees = rotation,
            maximumDimension = 4,
            readRow = { y, row ->
                for (x in row.indices) {
                    val value = y * 10 + x
                    row[x] = (value shl 16) or (value shl 8) or value
                }
            },
        )

        val normal = frame(0)
        assertEquals(4, normal.width)
        assertEquals(2, normal.height)
        assertArrayEquals(byteArrayOf(0, 1, 2, 3, 10, 11, 12, 13), normal.pixels)

        val clockwise = frame(90)
        assertEquals(2, clockwise.width)
        assertEquals(4, clockwise.height)
        assertArrayEquals(byteArrayOf(20, 10, 21, 11, 22, 12, 23, 13), clockwise.pixels)

        val upsideDown = frame(180)
        assertArrayEquals(byteArrayOf(24, 23, 22, 21, 14, 13, 12, 11), upsideDown.pixels)

        val counterClockwise = frame(270)
        assertArrayEquals(byteArrayOf(4, 14, 3, 13, 2, 12, 1, 11), counterClockwise.pixels)
    }

    @Test
    fun `anti-aliased box downsampling averages source blocks and respects all four rotations`() {
        fun frame(rotation: Int) = VideoFrameSafety.toGray(
            sourceWidth = 4,
            sourceHeight = 4,
            rotationDegrees = rotation,
            maximumDimension = 2,
            antiAlias = true,
            readRow = { y, row ->
                for (x in row.indices) {
                    // Top-left 2x2 quadrant has avg 20, top-right 60, bottom-left 100, bottom-right 140
                    val base = (if (y < 2) 0 else 80) + (if (x < 2) 0 else 40)
                    val delta = ((x and 1) + (y and 1)) * 10 // 0, 10, 10, 20 -> avg +10, so +20 = 20, 60, 100, 140
                    val value = base + 10 + delta
                    row[x] = (value shl 16) or (value shl 8) or value
                }
            },
        )

        val r0 = frame(0)
        assertEquals(2, r0.width)
        assertEquals(2, r0.height)
        assertArrayEquals(byteArrayOf(20, 60, 100, 140.toByte()), r0.pixels)

        val r90 = frame(90)
        assertArrayEquals(byteArrayOf(100, 20, 140.toByte(), 60), r90.pixels)

        val r180 = frame(180)
        assertArrayEquals(byteArrayOf(140.toByte(), 100, 60, 20), r180.pixels)

        val r270 = frame(270)
        assertArrayEquals(byteArrayOf(60, 140.toByte(), 20, 100), r270.pixels)
    }
}

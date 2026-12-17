package com.openjump.app.video

import android.media.MediaFormat
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class Mp4FastFrameIndexerTest {
    @Test
    fun `indexes 240fps mp4 with rotation, audio track and capture fps metadata`() {
        val stts = sttsBox(240 to 1000)
        val stsz = stszFixedBox(sampleSize = 2048, sampleCount = 240)
        val mp4 = buildMp4(
            ftyp(),
            box("moov",
                mvhdBox(timescale = 240_000),
                captureFpsMetaBox(240.0f),
                videoTrak(
                    rotation = 90,
                    mediaTimescale = 240_000,
                    mediaDuration = 240_000L,
                    codec = "avc1",
                    width = 1920,
                    height = 1080,
                    stts = stts,
                    stsz = stsz,
                    colr = nclxColrBox(primaries = 1, transfer = 1, fullRange = false),
                ),
                audioTrak(),
            ),
            box("mdat", ByteArray(64)),
        )

        val index = Mp4FastFrameIndexer.indexFromBytes(mp4)
        assertNotNull(index)
        index!!
        assertEquals(240, index.frameCount)
        assertEquals(0L, index.timeOf(0))
        assertEquals(4_166L, index.timeOf(1))
        assertEquals(995_833L, index.timeOf(239))
        assertEquals(1_000_000L, index.durationUs)
        assertEquals(90, index.rotationDegrees)
        assertEquals(1920, index.width)
        assertEquals(1080, index.height)
        assertEquals("video/avc", index.mimeType)
        assertTrue(index.hasAudio)
        assertEquals(240.0, index.metadataCaptureFrameRate!!, 0.01)
        assertEquals(MediaFormat.COLOR_STANDARD_BT709, index.colorStandard)
        assertEquals(MediaFormat.COLOR_TRANSFER_SDR_VIDEO, index.colorTransfer)
        assertEquals(MediaFormat.COLOR_RANGE_LIMITED, index.colorRange)
        assertEquals(0L, index.maxBackwardPtsSpanUs)
    }

    @Test
    fun `sorts b-frame ctts into presentation order and skips elst pre-roll frames`() {
        // 4 samples at timescale 1000, delta 100: decode ticks = 0, 100, 200, 300.
        // ctts offsets: +200, -100, 0, +100 -> presentation ticks = 200, 0, 200? Wait:
        // Use distinct pts: decode 0+100=100, 100+200=300, 200-100=100? Let's make them distinct:
        // decode: 0, 100, 200, 300; ctts: +100 -> 100, +200 -> 300, 0 -> 200, +100 -> 400
        // elst mediaTime=150 shifts by -150_000 us -> ptsUs = -50_000, +150_000, +50_000, +250_000.
        // Pre-roll (-50_000) is skipped; remaining sorted = [50_000, 150_000, 250_000].
        val mp4 = buildMp4(
            ftyp(),
            box("moov",
                mvhdBox(timescale = 1000),
                videoTrak(
                    rotation = 0,
                    mediaTimescale = 1000,
                    mediaDuration = 400L,
                    codec = "hvc1",
                    width = 1280,
                    height = 720,
                    elst = elstBox(segmentDuration = 250, mediaTime = 150),
                    stts = sttsBox(4 to 100),
                    ctts = cttsV1Box(1 to 100, 1 to 200, 1 to 0, 1 to 100),
                ),
            ),
        )

        val index = Mp4FastFrameIndexer.indexFromBytes(mp4)!!
        assertEquals(3, index.frameCount)
        assertEquals(listOf(50_000L, 150_000L, 250_000L), index.frameTimesUs.toList())
        assertEquals(100_000L, index.maxBackwardPtsSpanUs)
    }

    @Test
    fun `prefers hevc base track over dolby vision track`() {
        val mp4 = buildMp4(
            ftyp(),
            box("moov",
                mvhdBox(timescale = 1000),
                videoTrak(0, 1000, 100L, "dvh1", 1920, 1080, stts = sttsBox(2 to 50)),
                videoTrak(0, 1000, 100L, "hvc1", 1920, 1080, stts = sttsBox(3 to 33)),
            ),
        )

        val index = Mp4FastFrameIndexer.indexFromBytes(mp4)!!
        assertEquals("video/hevc", index.mimeType)
        assertEquals(3, index.frameCount)
    }

    @Test
    fun `returns null for fragmented mp4 and non-mp4 data so extractor fallback runs`() {
        val fragmented = buildMp4(
            ftyp(),
            box("moov",
                mvhdBox(timescale = 1000),
                box("mvex", ByteArray(8)),
                videoTrak(0, 1000, 100L, "avc1", 640, 480, stts = sttsBox(2 to 50)),
            ),
        )
        assertNull(Mp4FastFrameIndexer.indexFromBytes(fragmented))
        assertNull(Mp4FastFrameIndexer.indexFromBytes("not an mp4".toByteArray()))
    }

    @Test
    fun `propagates max frame count limit error instead of silently falling back`() {
        val oversized = buildMp4(
            ftyp(),
            box("moov",
                mvhdBox(timescale = 1000),
                videoTrak(
                    0, 1000, 1000L, "avc1", 640, 480,
                    stts = sttsBox((VideoFrameSafety.MAX_FRAME_COUNT + 1) to 1),
                ),
            ),
        )
        try {
            Mp4FastFrameIndexer.indexFromBytes(oversized)
            fail("Expected IllegalArgumentException for oversized stts")
        } catch (expected: IllegalArgumentException) {
            assertEquals(VideoIndexerFallback.MAX_FRAMES_EXCEEDED_MESSAGE, expected.message)
        }
    }

    // --- Synthetic MP4 box builders ---

    private fun buildMp4(vararg boxes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        boxes.forEach { out.write(it) }
        return out.toByteArray()
    }

    private fun box(type: String, vararg children: ByteArray): ByteArray {
        val body = ByteArrayOutputStream()
        children.forEach { body.write(it) }
        val payload = body.toByteArray()
        return ByteBuffer.allocate(8 + payload.size).apply {
            putInt(8 + payload.size)
            put(type.toByteArray(StandardCharsets.US_ASCII))
            put(payload)
        }.array()
    }

    private fun ftyp(): ByteArray = box("ftyp", "isom\u0000\u0000\u0002\u0000isommp41".toByteArray(StandardCharsets.US_ASCII))

    private fun mvhdBox(timescale: Int): ByteArray {
        val b = ByteBuffer.allocate(100)
        b.putInt(0) // ver/flags
        b.putInt(0); b.putInt(0)
        b.putInt(timescale)
        b.putInt(timescale)
        return box("mvhd", b.array())
    }

    private fun videoTrak(
        rotation: Int,
        mediaTimescale: Int,
        mediaDuration: Long,
        codec: String,
        width: Int,
        height: Int,
        elst: ByteArray? = null,
        stts: ByteArray,
        ctts: ByteArray? = null,
        stsz: ByteArray? = null,
        colr: ByteArray? = null,
    ): ByteArray {
        val sampleEntry = ByteBuffer.allocate(78 + (colr?.size ?: 0)).apply {
            position(24)
            putShort(width.toShort())
            putShort(height.toShort())
            position(78)
            colr?.let { put(it) }
        }.array()
        val stsd = box("stsd", ByteBuffer.allocate(8).apply { putInt(0); putInt(1) }.array(), box(codec, sampleEntry))
        val stblChildren = listOfNotNull(stsd, stts, ctts, stsz).toTypedArray()
        val mdhd = ByteBuffer.allocate(24).apply {
            putInt(0)
            putInt(0); putInt(0)
            putInt(mediaTimescale)
            putInt(mediaDuration.toInt())
        }.array()
        val hdlr = ByteBuffer.allocate(24).apply {
            putInt(0); putInt(0)
            put("vide".toByteArray(StandardCharsets.US_ASCII))
        }.array()
        val tkhd = ByteBuffer.allocate(84).apply {
            putInt(0) // ver 0
            position(40)
            val f = 0x00010000
            when (rotation) {
                90 -> { putInt(0); putInt(f); putInt(0); putInt(-f); putInt(0) }
                180 -> { putInt(-f); putInt(0); putInt(0); putInt(0); putInt(-f) }
                270 -> { putInt(0); putInt(-f); putInt(0); putInt(f); putInt(0) }
                else -> { putInt(f); putInt(0); putInt(0); putInt(0); putInt(f) }
            }
        }.array()
        val trakChildren = listOfNotNull(
            box("tkhd", tkhd),
            elst?.let { box("edts", it) },
            box("mdia", box("mdhd", mdhd), box("hdlr", hdlr), box("minf", box("stbl", *stblChildren))),
        ).toTypedArray()
        return box("trak", *trakChildren)
    }

    private fun audioTrak(): ByteArray {
        val hdlr = ByteBuffer.allocate(24).apply {
            putInt(0); putInt(0)
            put("soun".toByteArray(StandardCharsets.US_ASCII))
        }.array()
        return box("trak", box("mdia", box("hdlr", hdlr)))
    }

    private fun elstBox(segmentDuration: Int, mediaTime: Int): ByteArray =
        box("elst", ByteBuffer.allocate(20).apply {
            putInt(0) // ver/flags
            putInt(1) // entryCount
            putInt(segmentDuration)
            putInt(mediaTime)
            putShort(1)
            putShort(0)
        }.array())

    private fun sttsBox(vararg pairs: Pair<Int, Int>): ByteArray =
        box("stts", ByteBuffer.allocate(8 + pairs.size * 8).apply {
            putInt(0); putInt(pairs.size)
            for ((count, delta) in pairs) { putInt(count); putInt(delta) }
        }.array())

    private fun cttsV1Box(vararg pairs: Pair<Int, Int>): ByteArray =
        box("ctts", ByteBuffer.allocate(8 + pairs.size * 8).apply {
            putInt(1 shl 24) // version 1 signed
            putInt(pairs.size)
            for ((count, offset) in pairs) { putInt(count); putInt(offset) }
        }.array())

    private fun stszFixedBox(sampleSize: Int, sampleCount: Int): ByteArray =
        box("stsz", ByteBuffer.allocate(12).apply {
            putInt(0); putInt(sampleSize); putInt(sampleCount)
        }.array())

    private fun nclxColrBox(primaries: Int, transfer: Int, fullRange: Boolean): ByteArray =
        box("colr", ByteBuffer.allocate(11).apply {
            put("nclx".toByteArray(StandardCharsets.US_ASCII))
            putShort(primaries.toShort())
            putShort(transfer.toShort())
            putShort(1)
            put(if (fullRange) 0x80.toByte() else 0)
        }.array())

    private fun captureFpsMetaBox(fps: Float): ByteArray {
        val hdlr = box("hdlr", ByteBuffer.allocate(24).apply {
            putInt(0); putInt(0); put("mdta".toByteArray(StandardCharsets.US_ASCII))
        }.array())
        val keyName = "com.android.capture.fps".toByteArray(StandardCharsets.US_ASCII)
        val keys = box("keys", ByteBuffer.allocate(8 + 8 + keyName.size).apply {
            putInt(0); putInt(1)
            putInt(8 + keyName.size)
            put("mdta".toByteArray(StandardCharsets.US_ASCII))
            put(keyName)
        }.array())
        val data = box("data", ByteBuffer.allocate(12).apply {
            putInt(23) // Float32 BE
            putInt(0)
            putFloat(fps)
        }.array())
        val ilstEntry = ByteBuffer.allocate(8 + data.size).apply {
            putInt(8 + data.size)
            putInt(1) // 1-based key index
            put(data)
        }.array()
        val ilst = box("ilst", ilstEntry)
        return box("meta", ByteArray(4), hdlr, keys, ilst)
    }
}

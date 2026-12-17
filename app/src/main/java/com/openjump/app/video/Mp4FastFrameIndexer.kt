package com.openjump.app.video

import android.media.MediaFormat
import android.os.ParcelFileDescriptor
import java.io.FileDescriptor
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.util.concurrent.CancellationException

/**
 * In-process ISO BMFF (`ftyp` + `moov`) frame-index fast path.
 *
 * Reads only container headers (`moov`) with positioned I/O (`FileChannel.read(buf, pos)`) so
 * the caller's file descriptor offset is untouched, and avoids per-frame `MediaExtractor` Binder
 * IPC and `MediaMetadataRetriever` startup on standard MP4/MOV clips. Any unsupported layout
 * (fragmented MP4, complex edit lists, non-axis transforms, unknown sample entries, or malformed
 * boxes) returns `null` so [VideoFrameIndexer] falls back transparently to `MediaExtractor`.
 */
internal object Mp4FastFrameIndexer {
    private const val MAX_MOOV_BYTES = 16 * 1024 * 1024
    private const val MAX_TOP_LEVEL_BOXES = 512

    fun indexFromFd(fd: FileDescriptor, cancellationCheck: () -> Unit = {}): VideoFrameIndex? {
        cancellationCheck()
        return ParcelFileDescriptor.dup(fd).use { duped ->
            FileInputStream(duped.fileDescriptor).use { input ->
                indexFromChannel(input.channel, cancellationCheck)
            }
        }
    }

    fun indexFromBytes(bytes: ByteArray, cancellationCheck: () -> Unit = {}): VideoFrameIndex? {
        cancellationCheck()
        return indexFromSource(
            totalSize = bytes.size.toLong(),
            readAt = { pos, dst, count ->
                System.arraycopy(bytes, pos.toInt(), dst, 0, count)
            },
            cancellationCheck = cancellationCheck,
        )
    }

    private fun indexFromChannel(channel: FileChannel, cancellationCheck: () -> Unit): VideoFrameIndex? {
        val totalSize = channel.size()
        return indexFromSource(
            totalSize = totalSize,
            readAt = { pos, dst, count ->
                val buffer = ByteBuffer.wrap(dst, 0, count)
                var currentPos = pos
                while (buffer.hasRemaining()) {
                    val read = channel.read(buffer, currentPos)
                    if (read <= 0) throw IllegalStateException("Unexpected EOF while reading MP4 box")
                    currentPos += read
                }
            },
            cancellationCheck = cancellationCheck,
        )
    }

    private fun indexFromSource(
        totalSize: Long,
        readAt: (pos: Long, dst: ByteArray, count: Int) -> Unit,
        cancellationCheck: () -> Unit,
    ): VideoFrameIndex? {
        if (totalSize < 8L) return null
        val headerScratch = ByteArray(16)
        var pos = 0L
        var boxCount = 0
        var sawFtyp = false
        var moovBytes: ByteArray? = null

        try {
            while (pos + 8L <= totalSize && boxCount < MAX_TOP_LEVEL_BOXES) {
                cancellationCheck()
                boxCount++
                val headerLen = minOf(16L, totalSize - pos).toInt()
                readAt(pos, headerScratch, headerLen)
                val box = parseBoxHeader(headerScratch, headerLen, pos, totalSize) ?: return null

                if (boxCount == 1) {
                    if (box.type != BOX_FTYP) return null
                    sawFtyp = true
                }
                when (box.type) {
                    BOX_MOOF -> return null // Fragmented MP4 requires full MediaExtractor scan.
                    BOX_MOOV -> {
                        if (!sawFtyp || moovBytes != null) return null
                        if (box.payloadSize <= 0L || box.payloadSize > MAX_MOOV_BYTES) return null
                        val size = box.payloadSize.toInt()
                        val data = ByteArray(size)
                        readAt(box.payloadOffset, data, size)
                        moovBytes = data
                    }
                }
                pos += box.size
            }
            val moov = moovBytes ?: return null
            return parseMoov(moov, cancellationCheck)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (limit: IllegalArgumentException) {
            if (limit.message == VideoIndexerFallback.MAX_FRAMES_EXCEEDED_MESSAGE) throw limit
            return null
        } catch (_: Exception) {
            return null
        }
    }

    private fun parseMoov(moov: ByteArray, cancellationCheck: () -> Unit): VideoFrameIndex? {
        var movieTimescale = 0L
        var captureRate: Double? = null
        val parsedTracks = ArrayList<ParsedTrack>(4)

        var pos = 0
        while (pos + 8 <= moov.size) {
            cancellationCheck()
            val box = parseBoxHeader(moov, pos, moov.size) ?: return null
            when (box.type) {
                BOX_MVEX -> return null // Fragmented MP4 indicator.
                BOX_MVHD -> movieTimescale = parseMvhdTimescale(moov, box.payloadOffset, box.end) ?: return null
                BOX_META -> captureRate = captureRate ?: parseMetaCaptureFps(moov, box.payloadOffset, box.end)
                BOX_UDTA -> captureRate = captureRate ?: parseUdtaCaptureFps(moov, box.payloadOffset, box.end)
                BOX_TRAK -> parsedTracks += parseTrak(moov, box.payloadOffset, box.end, cancellationCheck) ?: return null
            }
            pos = box.end
        }

        if (movieTimescale <= 0L || parsedTracks.isEmpty()) return null
        val hasAudio = parsedTracks.any { it.handlerType == HANDLER_SOUN }
        val videoTrackIndex = VideoIndexerFallback.selectPreferredVideoTrackIndex(
            parsedTracks.map { if (it.handlerType == HANDLER_VIDE) it.mimeType else null },
        )
        if (videoTrackIndex < 0) return null

        val track = parsedTracks[videoTrackIndex]
        val sampleEntry = track.sampleEntry ?: return null
        val stts = track.stts ?: return null
        val totalSamples = stts.totalSamples
        if (totalSamples <= 0) return null
        require(totalSamples <= VideoFrameSafety.MAX_FRAME_COUNT) {
            VideoIndexerFallback.MAX_FRAMES_EXCEEDED_MESSAGE
        }
        val ctts = track.ctts
        if (ctts != null && ctts.totalSamples != totalSamples) return null

        VideoFrameSafety.checkedArea(sampleEntry.width, sampleEntry.height)

        val editShiftUs = computeEditShiftUs(track.elst, movieTimescale, track.mediaTimescale)
            ?: return null

        val collector = BoundedTimestampCollector(VideoFrameSafety.MAX_FRAME_COUNT)
        val decodeOrderTracker = DecodeOrderPtsTracker()
        var decodeTicks = 0L
        var sttsIdx = 0
        var sttsRemaining = if (stts.counts.isNotEmpty()) stts.counts[0] else 0
        var cttsIdx = 0
        var cttsRemaining = if (ctts != null && ctts.counts.isNotEmpty()) ctts.counts[0] else 0

        for (sampleIndex in 0 until totalSamples) {
            if ((sampleIndex and 127) == 0) cancellationCheck()
            while (sttsRemaining == 0) {
                sttsIdx++
                if (sttsIdx >= stts.counts.size) return null
                sttsRemaining = stts.counts[sttsIdx]
            }
            val delta = stts.deltas[sttsIdx]
            sttsRemaining--

            val ctsOffset = if (ctts != null) {
                while (cttsRemaining == 0) {
                    cttsIdx++
                    if (cttsIdx >= ctts.counts.size) return null
                    cttsRemaining = ctts.counts[cttsIdx]
                }
                cttsRemaining--
                ctts.offsets[cttsIdx].toLong()
            } else {
                0L
            }

            val ptsTicks = decodeTicks + ctsOffset
            val ptsUs = scaleTicksToUs(ptsTicks, track.mediaTimescale) + editShiftUs
            if (ptsUs >= 0L) {
                collector.add(ptsUs)
                decodeOrderTracker.accept(ptsUs)
            }
            decodeTicks += delta.toLong()
        }

        cancellationCheck()
        val frameTimes = collector.sortedUnique()
        val mediaDurationUs = if (track.mediaDuration > 0L) {
            scaleTicksToUs(track.mediaDuration, track.mediaTimescale)
        } else {
            frameTimes.last()
        }
        val bitrate = sampleEntry.avgBitrate ?: run {
            val totalBytes = track.totalSampleBytes
            if (totalBytes > 0L && mediaDurationUs > 0L) {
                ((totalBytes * 8_000_000L) / mediaDurationUs).takeIf { it in 1L..Int.MAX_VALUE }?.toInt()
            } else {
                null
            }
        }
        val nominalFps = if (totalSamples > 1 && mediaDurationUs > 0L) {
            (totalSamples.toDouble() * 1_000_000.0) / mediaDurationUs.toDouble()
        } else {
            null
        }

        return VideoFrameIndex(
            frameTimesUs = frameTimes,
            durationUs = mediaDurationUs,
            width = sampleEntry.width,
            height = sampleEntry.height,
            rotationDegrees = track.rotationDegrees,
            mimeType = sampleEntry.mimeType,
            nominalFrameRate = nominalFps?.takeIf { it.isFinite() && it > 0.0 },
            metadataCaptureFrameRate = captureRate?.takeIf { it.isFinite() && it > 0.0 },
            averageBitrate = bitrate,
            colorStandard = sampleEntry.colorStandard,
            colorTransfer = sampleEntry.colorTransfer,
            colorRange = sampleEntry.colorRange,
            hasAudio = hasAudio,
            maxBackwardPtsSpanUs = decodeOrderTracker.maxBackwardSpanUs,
        )
    }

    private fun parseTrak(
        buf: ByteArray,
        start: Int,
        end: Int,
        cancellationCheck: () -> Unit,
    ): ParsedTrack? {
        var rotation = 0
        var handlerType = 0
        var mediaTimescale = 0L
        var mediaDuration = 0L
        var elst: List<ElstEntry>? = null
        var sampleEntry: ParsedSampleEntry? = null
        var stts: SttsTable? = null
        var ctts: CttsTable? = null
        var totalSampleBytes = 0L

        var pos = start
        while (pos + 8 <= end) {
            val box = parseBoxHeader(buf, pos, end) ?: return null
            when (box.type) {
                BOX_TKHD -> rotation = parseTkhdRotation(buf, box.payloadOffset, box.end) ?: return null
                BOX_EDTS -> {
                    var ePos = box.payloadOffset
                    while (ePos + 8 <= box.end) {
                        val child = parseBoxHeader(buf, ePos, box.end) ?: return null
                        if (child.type == BOX_ELST) {
                            elst = parseElst(buf, child.payloadOffset, child.end) ?: return null
                        }
                        ePos = child.end
                    }
                }
                BOX_MDIA -> {
                    var mPos = box.payloadOffset
                    while (mPos + 8 <= box.end) {
                        val mChild = parseBoxHeader(buf, mPos, box.end) ?: return null
                        when (mChild.type) {
                            BOX_MDHD -> {
                                val mdhd = parseMdhd(buf, mChild.payloadOffset, mChild.end) ?: return null
                                mediaTimescale = mdhd.first
                                mediaDuration = mdhd.second
                            }
                            BOX_HDLR -> {
                                if (mChild.end - mChild.payloadOffset < 12) return null
                                handlerType = readInt(buf, mChild.payloadOffset + 8)
                            }
                            BOX_MINF -> {
                                var minfPos = mChild.payloadOffset
                                while (minfPos + 8 <= mChild.end) {
                                    val minfChild = parseBoxHeader(buf, minfPos, mChild.end) ?: return null
                                    if (minfChild.type == BOX_STBL) {
                                        var sPos = minfChild.payloadOffset
                                        while (sPos + 8 <= minfChild.end) {
                                            cancellationCheck()
                                            val sChild = parseBoxHeader(buf, sPos, minfChild.end) ?: return null
                                            when (sChild.type) {
                                                BOX_STSD -> sampleEntry = parseStsd(buf, sChild.payloadOffset, sChild.end)
                                                BOX_STTS -> stts = parseStts(buf, sChild.payloadOffset, sChild.end) ?: return null
                                                BOX_CTTS -> ctts = parseCtts(buf, sChild.payloadOffset, sChild.end) ?: return null
                                                BOX_STSZ -> totalSampleBytes = parseStszTotalBytes(buf, sChild.payloadOffset, sChild.end)
                                            }
                                            sPos = sChild.end
                                        }
                                    }
                                    minfPos = minfChild.end
                                }
                            }
                        }
                        mPos = mChild.end
                    }
                }
            }
            pos = box.end
        }
        if (handlerType == HANDLER_VIDE && mediaTimescale <= 0L) return null
        return ParsedTrack(
            handlerType = handlerType,
            rotationDegrees = rotation,
            mediaTimescale = mediaTimescale,
            mediaDuration = mediaDuration,
            elst = elst,
            sampleEntry = sampleEntry,
            mimeType = sampleEntry?.mimeType,
            stts = stts,
            ctts = ctts,
            totalSampleBytes = totalSampleBytes,
        )
    }

    private fun parseMvhdTimescale(buf: ByteArray, start: Int, end: Int): Long? {
        if (end - start < 16) return null
        val version = buf[start].toInt() and 0xFF
        val timescaleOffset = when (version) {
            0 -> start + 12
            1 -> start + 20
            else -> return null
        }
        if (timescaleOffset + 4 > end) return null
        return readUInt32(buf, timescaleOffset).takeIf { it > 0L }
    }

    private fun parseMdhd(buf: ByteArray, start: Int, end: Int): Pair<Long, Long>? {
        if (end - start < 20) return null
        val version = buf[start].toInt() and 0xFF
        return when (version) {
            0 -> {
                if (start + 20 > end) return null
                val timescale = readUInt32(buf, start + 12)
                val duration = readUInt32(buf, start + 16)
                if (timescale <= 0L) null else timescale to duration
            }
            1 -> {
                if (start + 32 > end) return null
                val timescale = readUInt32(buf, start + 20)
                val duration = readLong64(buf, start + 24)
                if (timescale <= 0L || duration < 0L) null else timescale to duration
            }
            else -> null
        }
    }

    private fun parseTkhdRotation(buf: ByteArray, start: Int, end: Int): Int? {
        if (end - start < 4) return null
        val version = buf[start].toInt() and 0xFF
        val matrixOffset = when (version) {
            0 -> start + 40
            1 -> start + 52
            else -> return null
        }
        if (matrixOffset + 36 > end) return null
        val a = readInt(buf, matrixOffset)
        val b = readInt(buf, matrixOffset + 4)
        val u = readInt(buf, matrixOffset + 8)
        val c = readInt(buf, matrixOffset + 12)
        val d = readInt(buf, matrixOffset + 16)
        val v = readInt(buf, matrixOffset + 20)
        if (u != 0 || v != 0) return null
        return when {
            a > 0 && b == 0 && c == 0 && d > 0 -> 0
            a == 0 && b > 0 && c < 0 && d == 0 -> 90
            a < 0 && b == 0 && c == 0 && d < 0 -> 180
            a == 0 && b < 0 && c > 0 && d == 0 -> 270
            else -> null
        }
    }

    private fun parseElst(buf: ByteArray, start: Int, end: Int): List<ElstEntry>? {
        if (end - start < 8) return null
        val version = buf[start].toInt() and 0xFF
        val count = readUInt32(buf, start + 4)
        if (count > 2L) return null
        val entryCount = count.toInt()
        val entrySize = if (version == 1) 20 else if (version == 0) 12 else return null
        if (start + 8 + entryCount * entrySize > end) return null
        val entries = ArrayList<ElstEntry>(entryCount)
        var offset = start + 8
        for (i in 0 until entryCount) {
            val segDur: Long
            val mediaTime: Long
            if (version == 1) {
                segDur = readLong64(buf, offset)
                mediaTime = readLong64(buf, offset + 8)
                offset += 16
            } else {
                segDur = readUInt32(buf, offset)
                mediaTime = readInt(buf, offset + 4).toLong()
                offset += 8
            }
            val rateInt = readShort16(buf, offset)
            val rateFrac = readUShort16(buf, offset + 2)
            offset += 4
            entries += ElstEntry(segDur, mediaTime, rateInt, rateFrac)
        }
        return entries
    }

    private fun computeEditShiftUs(
        elst: List<ElstEntry>?,
        movieTimescale: Long,
        mediaTimescale: Long,
    ): Long? {
        if (elst.isNullOrEmpty()) return 0L
        if (elst.size == 1) {
            val entry = elst[0]
            if (entry.mediaTime < 0L || entry.rateInt != 1 || entry.rateFrac != 0) return null
            return -scaleTicksToUs(entry.mediaTime, mediaTimescale)
        }
        if (elst.size == 2) {
            val empty = elst[0]
            val play = elst[1]
            if (empty.mediaTime != -1L || empty.segmentDuration < 0L) return null
            if (play.mediaTime < 0L || play.rateInt != 1 || play.rateFrac != 0) return null
            return scaleTicksToUs(empty.segmentDuration, movieTimescale) -
                scaleTicksToUs(play.mediaTime, mediaTimescale)
        }
        return null
    }

    private fun parseStsd(buf: ByteArray, start: Int, end: Int): ParsedSampleEntry? {
        if (end - start < 8) return null
        val entryCount = readUInt32(buf, start + 4)
        if (entryCount != 1L) return null
        val entryBox = parseBoxHeader(buf, start + 8, end) ?: return null
        val mime = when (entryBox.type) {
            CODEC_AVC1, CODEC_AVC3 -> "video/avc"
            CODEC_HVC1, CODEC_HEV1 -> "video/hevc"
            CODEC_DVH1, CODEC_DVHE -> "video/dolby-vision"
            CODEC_VP09 -> "video/x-vnd.on2.vp9"
            CODEC_AV01 -> "video/av01"
            CODEC_MP4V -> "video/mp4v-es"
            else -> return null
        }
        val payload = entryBox.payloadOffset
        if (entryBox.end - payload < 78) return null
        val width = readUShort16(buf, payload + 24)
        val height = readUShort16(buf, payload + 26)
        var colorStandard: Int? = null
        var colorTransfer: Int? = null
        var colorRange: Int? = null
        var avgBitrate: Int? = null

        var childPos = payload + 78
        while (childPos + 8 <= entryBox.end) {
            val child = parseBoxHeader(buf, childPos, entryBox.end) ?: break
            when (child.type) {
                BOX_COLR -> if (child.end - child.payloadOffset >= 11 &&
                    readInt(buf, child.payloadOffset) == COLR_NCLX
                ) {
                    val primaries = readUShort16(buf, child.payloadOffset + 4)
                    val transfer = readUShort16(buf, child.payloadOffset + 6)
                    val fullRange = (buf[child.payloadOffset + 10].toInt() and 0x80) != 0
                    colorStandard = mapColorStandard(primaries)
                    colorTransfer = mapColorTransfer(transfer)
                    colorRange = if (fullRange) MediaFormat.COLOR_RANGE_FULL else MediaFormat.COLOR_RANGE_LIMITED
                }
                BOX_BTRT -> if (child.end - child.payloadOffset >= 12) {
                    val avg = readUInt32(buf, child.payloadOffset + 8)
                    if (avg in 1L..Int.MAX_VALUE) avgBitrate = avg.toInt()
                }
            }
            childPos = child.end
        }
        return ParsedSampleEntry(mime, width, height, colorStandard, colorTransfer, colorRange, avgBitrate)
    }

    private fun parseStts(buf: ByteArray, start: Int, end: Int): SttsTable? {
        if (end - start < 8) return null
        val entryCountLong = readUInt32(buf, start + 4)
        if (entryCountLong <= 0L || entryCountLong > VideoFrameSafety.MAX_FRAME_COUNT) return null
        val entryCount = entryCountLong.toInt()
        if (start + 8 + entryCount * 8 > end) return null
        val counts = IntArray(entryCount)
        val deltas = IntArray(entryCount)
        var total = 0L
        var offset = start + 8
        for (i in 0 until entryCount) {
            val c = readUInt32(buf, offset)
            val d = readUInt32(buf, offset + 4)
            if (c <= 0L || c > Int.MAX_VALUE || d > Int.MAX_VALUE) return null
            counts[i] = c.toInt()
            deltas[i] = d.toInt()
            total += c
            require(total <= VideoFrameSafety.MAX_FRAME_COUNT) {
                VideoIndexerFallback.MAX_FRAMES_EXCEEDED_MESSAGE
            }
            offset += 8
        }
        return SttsTable(counts, deltas, total.toInt())
    }

    private fun parseCtts(buf: ByteArray, start: Int, end: Int): CttsTable? {
        if (end - start < 8) return null
        val version = buf[start].toInt() and 0xFF
        if (version != 0 && version != 1) return null
        val entryCountLong = readUInt32(buf, start + 4)
        if (entryCountLong < 0L || entryCountLong > VideoFrameSafety.MAX_FRAME_COUNT) return null
        val entryCount = entryCountLong.toInt()
        if (start + 8 + entryCount * 8 > end) return null
        val counts = IntArray(entryCount)
        val offsets = IntArray(entryCount)
        var total = 0L
        var offset = start + 8
        for (i in 0 until entryCount) {
            val c = readUInt32(buf, offset)
            val off = readInt(buf, offset + 4)
            if (c <= 0L || c > Int.MAX_VALUE) return null
            counts[i] = c.toInt()
            offsets[i] = off
            total += c
            if (total > VideoFrameSafety.MAX_FRAME_COUNT) return null
            offset += 8
        }
        return CttsTable(counts, offsets, total.toInt())
    }

    private fun parseStszTotalBytes(buf: ByteArray, start: Int, end: Int): Long {
        if (end - start < 12) return 0L
        val fixedSize = readUInt32(buf, start + 4)
        val count = readUInt32(buf, start + 8)
        if (count <= 0L || count > VideoFrameSafety.MAX_FRAME_COUNT) return 0L
        if (fixedSize > 0L) return fixedSize * count
        val n = count.toInt()
        if (start + 12 + n * 4 > end) return 0L
        var sum = 0L
        var offset = start + 12
        for (i in 0 until n) {
            sum += readUInt32(buf, offset)
            offset += 4
        }
        return sum
    }

    private fun parseUdtaCaptureFps(buf: ByteArray, start: Int, end: Int): Double? {
        var pos = start
        while (pos + 8 <= end) {
            val box = parseBoxHeader(buf, pos, end) ?: break
            if (box.type == BOX_META) {
                parseMetaCaptureFps(buf, box.payloadOffset, box.end)?.let { return it }
            }
            pos = box.end
        }
        return null
    }

    private fun parseMetaCaptureFps(buf: ByteArray, start: Int, end: Int): Double? {
        if (end - start < 12) return null
        // QuickTime `.mov` sometimes omits FullBox 4-byte version/flags on `meta`.
        val childStart = when {
            isMetaChildTag(readInt(buf, start + 4)) -> start
            end - start >= 16 && isMetaChildTag(readInt(buf, start + 8)) -> start + 4
            else -> return null
        }
        var targetKeyIndex = -1
        var ilstStart = -1
        var ilstEnd = -1
        var pos = childStart
        while (pos + 8 <= end) {
            val box = parseBoxHeader(buf, pos, end) ?: break
            when (box.type) {
                BOX_KEYS -> targetKeyIndex = findCaptureFpsKeyIndex(buf, box.payloadOffset, box.end)
                BOX_ILST -> {
                    ilstStart = box.payloadOffset
                    ilstEnd = box.end
                }
            }
            pos = box.end
        }
        if (targetKeyIndex <= 0 || ilstStart < 0) return null
        pos = ilstStart
        while (pos + 8 <= ilstEnd) {
            val item = parseBoxHeader(buf, pos, ilstEnd) ?: break
            if (item.type == targetKeyIndex) {
                var dPos = item.payloadOffset
                while (dPos + 8 <= item.end) {
                    val dataBox = parseBoxHeader(buf, dPos, item.end) ?: break
                    if (dataBox.type == BOX_DATA && dataBox.end - dataBox.payloadOffset >= 8) {
                        val typeIndicator = readInt(buf, dataBox.payloadOffset) and 0x00FFFFFF
                        val valStart = dataBox.payloadOffset + 8
                        val valLen = dataBox.end - valStart
                        val parsed = when {
                            typeIndicator == 23 && valLen >= 4 ->
                                java.lang.Float.intBitsToFloat(readInt(buf, valStart)).toDouble()
                            typeIndicator == 1 && valLen > 0 ->
                                String(buf, valStart, valLen, StandardCharsets.UTF_8).trim().toDoubleOrNull()
                            else -> null
                        }
                        if (parsed != null && parsed.isFinite() && parsed > 0.0) return parsed
                    }
                    dPos = dataBox.end
                }
            }
            pos = item.end
        }
        return null
    }

    private fun findCaptureFpsKeyIndex(buf: ByteArray, start: Int, end: Int): Int {
        if (end - start < 8) return -1
        val count = readUInt32(buf, start + 4)
        if (count <= 0L || count > 4096L) return -1
        var pos = start + 8
        for (i in 1..count.toInt()) {
            if (pos + 8 > end) return -1
            val keySize = readUInt32(buf, pos)
            if (keySize < 8L || pos + keySize > end) return -1
            val namespace = readInt(buf, pos + 4)
            val nameLen = keySize.toInt() - 8
            if (namespace == KEY_NAMESPACE_MDTA && nameLen == CAPTURE_FPS_KEY.length) {
                val keyName = String(buf, pos + 8, nameLen, StandardCharsets.US_ASCII)
                if (keyName == CAPTURE_FPS_KEY) return i
            }
            pos += keySize.toInt()
        }
        return -1
    }

    private fun isMetaChildTag(tag: Int): Boolean =
        tag == BOX_HDLR || tag == BOX_KEYS || tag == BOX_ILST

    private fun mapColorStandard(primaries: Int): Int? = when (primaries) {
        1 -> MediaFormat.COLOR_STANDARD_BT709
        5 -> MediaFormat.COLOR_STANDARD_BT601_PAL
        6 -> MediaFormat.COLOR_STANDARD_BT601_NTSC
        9 -> MediaFormat.COLOR_STANDARD_BT2020
        else -> null
    }

    private fun mapColorTransfer(transfer: Int): Int? = when (transfer) {
        1, 6, 14, 15 -> MediaFormat.COLOR_TRANSFER_SDR_VIDEO
        8 -> MediaFormat.COLOR_TRANSFER_LINEAR
        16 -> MediaFormat.COLOR_TRANSFER_ST2084
        18 -> MediaFormat.COLOR_TRANSFER_HLG
        else -> null
    }

    private fun scaleTicksToUs(ticks: Long, timescale: Long): Long {
        val whole = (ticks / timescale) * 1_000_000L
        val rem = ((ticks % timescale) * 1_000_000L) / timescale
        return whole + rem
    }

    private fun parseBoxHeader(
        header: ByteArray,
        avail: Int,
        pos: Long,
        containerEnd: Long,
    ): TopBox? {
        if (avail < 8) return null
        val size32 = readUInt32(header, 0)
        val type = readInt(header, 4)
        val headerSize: Long
        val size: Long
        when (size32) {
            0L -> {
                headerSize = 8L
                size = containerEnd - pos
            }
            1L -> {
                if (avail < 16) return null
                headerSize = 16L
                size = readLong64(header, 8)
            }
            else -> {
                headerSize = 8L
                size = size32
            }
        }
        if (size < headerSize || pos + size > containerEnd) return null
        return TopBox(type, size, pos + headerSize, size - headerSize)
    }

    private fun parseBoxHeader(buf: ByteArray, pos: Int, end: Int): MemBox? {
        if (pos + 8 > end) return null
        val size32 = readUInt32(buf, pos)
        val type = readInt(buf, pos + 4)
        val headerSize: Int
        val sizeLong: Long
        when (size32) {
            0L -> {
                headerSize = 8
                sizeLong = (end - pos).toLong()
            }
            1L -> {
                if (pos + 16 > end) return null
                headerSize = 16
                sizeLong = readLong64(buf, pos + 8)
            }
            else -> {
                headerSize = 8
                sizeLong = size32
            }
        }
        if (sizeLong < headerSize || pos + sizeLong > end) return null
        val boxEnd = pos + sizeLong.toInt()
        return MemBox(type, pos + headerSize, boxEnd)
    }

    private fun readUInt32(buf: ByteArray, offset: Int): Long =
        readInt(buf, offset).toLong() and 0xFFFF_FFFFL

    private fun readLong64(buf: ByteArray, offset: Int): Long =
        ((buf[offset].toLong() and 0xFF) shl 56) or
            ((buf[offset + 1].toLong() and 0xFF) shl 48) or
            ((buf[offset + 2].toLong() and 0xFF) shl 40) or
            ((buf[offset + 3].toLong() and 0xFF) shl 32) or
            ((buf[offset + 4].toLong() and 0xFF) shl 24) or
            ((buf[offset + 5].toLong() and 0xFF) shl 16) or
            ((buf[offset + 6].toLong() and 0xFF) shl 8) or
            (buf[offset + 7].toLong() and 0xFF)

    private fun readInt(buf: ByteArray, offset: Int): Int =
        ((buf[offset].toInt() and 0xFF) shl 24) or
            ((buf[offset + 1].toInt() and 0xFF) shl 16) or
            ((buf[offset + 2].toInt() and 0xFF) shl 8) or
            (buf[offset + 3].toInt() and 0xFF)

    private fun readUShort16(buf: ByteArray, offset: Int): Int =
        ((buf[offset].toInt() and 0xFF) shl 8) or (buf[offset + 1].toInt() and 0xFF)

    private fun readShort16(buf: ByteArray, offset: Int): Int =
        readUShort16(buf, offset).toShort().toInt()

    private fun fourCc(tag: String): Int {
        require(tag.length == 4)
        return ((tag[0].code and 0xFF) shl 24) or
            ((tag[1].code and 0xFF) shl 16) or
            ((tag[2].code and 0xFF) shl 8) or
            (tag[3].code and 0xFF)
    }

    private class TopBox(val type: Int, val size: Long, val payloadOffset: Long, val payloadSize: Long)
    private class MemBox(val type: Int, val payloadOffset: Int, val end: Int)
    private class ElstEntry(val segmentDuration: Long, val mediaTime: Long, val rateInt: Int, val rateFrac: Int)
    private class SttsTable(val counts: IntArray, val deltas: IntArray, val totalSamples: Int)
    private class CttsTable(val counts: IntArray, val offsets: IntArray, val totalSamples: Int)
    private class ParsedSampleEntry(
        val mimeType: String,
        val width: Int,
        val height: Int,
        val colorStandard: Int?,
        val colorTransfer: Int?,
        val colorRange: Int?,
        val avgBitrate: Int?,
    )
    private class ParsedTrack(
        val handlerType: Int,
        val rotationDegrees: Int,
        val mediaTimescale: Long,
        val mediaDuration: Long,
        val elst: List<ElstEntry>?,
        val sampleEntry: ParsedSampleEntry?,
        val mimeType: String?,
        val stts: SttsTable?,
        val ctts: CttsTable?,
        val totalSampleBytes: Long,
    )

    private const val CAPTURE_FPS_KEY = "com.android.capture.fps"
    private val BOX_FTYP = fourCc("ftyp")
    private val BOX_MOOV = fourCc("moov")
    private val BOX_MOOF = fourCc("moof")
    private val BOX_MVEX = fourCc("mvex")
    private val BOX_MVHD = fourCc("mvhd")
    private val BOX_TRAK = fourCc("trak")
    private val BOX_TKHD = fourCc("tkhd")
    private val BOX_EDTS = fourCc("edts")
    private val BOX_ELST = fourCc("elst")
    private val BOX_MDIA = fourCc("mdia")
    private val BOX_MDHD = fourCc("mdhd")
    private val BOX_HDLR = fourCc("hdlr")
    private val BOX_MINF = fourCc("minf")
    private val BOX_STBL = fourCc("stbl")
    private val BOX_STSD = fourCc("stsd")
    private val BOX_STTS = fourCc("stts")
    private val BOX_CTTS = fourCc("ctts")
    private val BOX_STSZ = fourCc("stsz")
    private val BOX_COLR = fourCc("colr")
    private val BOX_BTRT = fourCc("btrt")
    private val BOX_UDTA = fourCc("udta")
    private val BOX_META = fourCc("meta")
    private val BOX_KEYS = fourCc("keys")
    private val BOX_ILST = fourCc("ilst")
    private val BOX_DATA = fourCc("data")
    private val KEY_NAMESPACE_MDTA = fourCc("mdta")
    private val HANDLER_VIDE = fourCc("vide")
    private val HANDLER_SOUN = fourCc("soun")
    private val COLR_NCLX = fourCc("nclx")
    private val CODEC_AVC1 = fourCc("avc1")
    private val CODEC_AVC3 = fourCc("avc3")
    private val CODEC_HVC1 = fourCc("hvc1")
    private val CODEC_HEV1 = fourCc("hev1")
    private val CODEC_DVH1 = fourCc("dvh1")
    private val CODEC_DVHE = fourCc("dvhe")
    private val CODEC_VP09 = fourCc("vp09")
    private val CODEC_AV01 = fourCc("av01")
    private val CODEC_MP4V = fourCc("mp4v")
}

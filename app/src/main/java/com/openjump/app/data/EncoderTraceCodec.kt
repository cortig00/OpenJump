package com.openjump.app.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Codec binario columnar sin pérdida (`Double` bit-exacto + zigzag varint para enteros/timestamps
 * delta + tabla de cadenas + Deflate) para comprimir las muestras de una sesión del encoder en
 * una sola fila BLOB (~80–90 % menos espacio en `openjump.db` e I/O único al guardar/leer).
 */
internal object EncoderTraceCodec {
    const val CODEC_COLUMNAR_ZLIB_V1: Int = 1

    private const val BIT_PHYSICAL_TIME_US = 1 shl 0
    private const val BIT_RAW_PIXEL_X = 1 shl 1
    private const val BIT_RAW_PIXEL_Y = 1 shl 2
    private const val BIT_RAW_METRIC_X = 1 shl 3
    private const val BIT_RAW_METRIC_Y = 1 shl 4
    private const val BIT_SMOOTHED_METRIC_X = 1 shl 5
    private const val BIT_SMOOTHED_METRIC_Y = 1 shl 6
    private const val BIT_VELOCITY_X_MPS = 1 shl 7
    private const val BIT_VELOCITY_Y_MPS = 1 shl 8
    private const val BIT_FIT_RESIDUAL_M = 1 shl 9
    private const val BIT_GAP_BEFORE_US = 1 shl 10

    fun encode(sessionId: Long, samples: List<EncoderSampleEntity>): EncoderSessionTraceEntity {
        val sorted = if (samples.size <= 1) samples else samples.sortedBy { it.ordinal }
        val count = sorted.size

        val stringIndexMap = LinkedHashMap<String, Int>(8)
        val strings = ArrayList<String>(8)
        fun intern(value: String): Int = stringIndexMap.getOrPut(value) {
            strings.add(value)
            strings.size - 1
        }
        sorted.forEach { sample ->
            intern(sample.trackingStatus)
            intern(sample.observationKind)
        }

        val rawOut = ByteArrayOutputStream(maxOf(64, count * 24))
        DataOutputStream(rawOut).use { out ->
            writeVarUInt(out, count)
            writeVarUInt(out, strings.size)
            for (text in strings) {
                val utf8 = text.toByteArray(Charsets.UTF_8)
                writeVarUInt(out, utf8.size)
                out.write(utf8)
            }

            if (count > 0) {
                // Columnas delta ordenadas por ordinal.
                var prevOrdinal = 0L
                for (s in sorted) {
                    writeZigZagVarLong(out, s.ordinal.toLong() - prevOrdinal)
                    prevOrdinal = s.ordinal.toLong()
                }
                var prevFrame = 0L
                for (s in sorted) {
                    writeZigZagVarLong(out, s.frameIndex.toLong() - prevFrame)
                    prevFrame = s.frameIndex.toLong()
                }
                var prevPts = 0L
                for (s in sorted) {
                    writeZigZagVarLong(out, s.sourcePtsUs - prevPts)
                    prevPts = s.sourcePtsUs
                }

                // Estados y confianza.
                for (s in sorted) writeVarUInt(out, stringIndexMap.getValue(s.trackingStatus))
                for (s in sorted) writeVarUInt(out, stringIndexMap.getValue(s.observationKind))
                for (s in sorted) out.writeLong(java.lang.Double.doubleToRawLongBits(s.confidence))

                // Máscaras de nulidad + valores no nulos columnares.
                val masks = IntArray(count)
                for (i in 0 until count) {
                    val s = sorted[i]
                    var m = 0
                    if (s.physicalTimeUs != null) m = m or BIT_PHYSICAL_TIME_US
                    if (s.rawPixelX != null) m = m or BIT_RAW_PIXEL_X
                    if (s.rawPixelY != null) m = m or BIT_RAW_PIXEL_Y
                    if (s.rawMetricX != null) m = m or BIT_RAW_METRIC_X
                    if (s.rawMetricY != null) m = m or BIT_RAW_METRIC_Y
                    if (s.smoothedMetricX != null) m = m or BIT_SMOOTHED_METRIC_X
                    if (s.smoothedMetricY != null) m = m or BIT_SMOOTHED_METRIC_Y
                    if (s.velocityXMps != null) m = m or BIT_VELOCITY_X_MPS
                    if (s.velocityYMps != null) m = m or BIT_VELOCITY_Y_MPS
                    if (s.fitResidualM != null) m = m or BIT_FIT_RESIDUAL_M
                    if (s.gapBeforeUs != null) m = m or BIT_GAP_BEFORE_US
                    masks[i] = m
                    out.writeShort(m)
                }

                var prevPhysical = 0L
                for (i in 0 until count) {
                    if ((masks[i] and BIT_PHYSICAL_TIME_US) != 0) {
                        val v = sorted[i].physicalTimeUs!!
                        writeZigZagVarLong(out, v - prevPhysical)
                        prevPhysical = v
                    }
                }
                writeOptionalDoubleColumn(out, sorted, masks, BIT_RAW_PIXEL_X) { it.rawPixelX }
                writeOptionalDoubleColumn(out, sorted, masks, BIT_RAW_PIXEL_Y) { it.rawPixelY }
                writeOptionalDoubleColumn(out, sorted, masks, BIT_RAW_METRIC_X) { it.rawMetricX }
                writeOptionalDoubleColumn(out, sorted, masks, BIT_RAW_METRIC_Y) { it.rawMetricY }
                writeOptionalDoubleColumn(out, sorted, masks, BIT_SMOOTHED_METRIC_X) { it.smoothedMetricX }
                writeOptionalDoubleColumn(out, sorted, masks, BIT_SMOOTHED_METRIC_Y) { it.smoothedMetricY }
                writeOptionalDoubleColumn(out, sorted, masks, BIT_VELOCITY_X_MPS) { it.velocityXMps }
                writeOptionalDoubleColumn(out, sorted, masks, BIT_VELOCITY_Y_MPS) { it.velocityYMps }
                writeOptionalDoubleColumn(out, sorted, masks, BIT_FIT_RESIDUAL_M) { it.fitResidualM }
                for (i in 0 until count) {
                    if ((masks[i] and BIT_GAP_BEFORE_US) != 0) {
                        writeZigZagVarLong(out, sorted[i].gapBeforeUs!!)
                    }
                }
            }
        }

        return EncoderSessionTraceEntity(
            sessionId = sessionId,
            codec = CODEC_COLUMNAR_ZLIB_V1,
            sampleCount = count,
            payload = deflateBytes(rawOut.toByteArray()),
        )
    }

    fun decode(trace: EncoderSessionTraceEntity): List<EncoderSampleEntity> {
        require(trace.codec == CODEC_COLUMNAR_ZLIB_V1) {
            "Codec de traza de encoder no soportado: ${trace.codec}"
        }
        val raw = inflateBytes(trace.payload)
        DataInputStream(ByteArrayInputStream(raw)).use { input ->
            val count = readVarUInt(input)
            require(count == trace.sampleCount) {
                "Conteo inconsistente en traza de encoder: $count != ${trace.sampleCount}"
            }
            val stringCount = readVarUInt(input)
            val strings = ArrayList<String>(stringCount)
            repeat(stringCount) {
                val len = readVarUInt(input)
                val utf8 = ByteArray(len)
                input.readFully(utf8)
                strings.add(String(utf8, Charsets.UTF_8))
            }
            if (count == 0) return emptyList()

            val ordinals = IntArray(count)
            var curOrdinal = 0L
            for (i in 0 until count) {
                curOrdinal += readZigZagVarLong(input)
                ordinals[i] = curOrdinal.toInt()
            }
            val frameIndices = IntArray(count)
            var curFrame = 0L
            for (i in 0 until count) {
                curFrame += readZigZagVarLong(input)
                frameIndices[i] = curFrame.toInt()
            }
            val sourcePts = LongArray(count)
            var curPts = 0L
            for (i in 0 until count) {
                curPts += readZigZagVarLong(input)
                sourcePts[i] = curPts
            }

            val trackingStatuses = Array(count) { strings[readVarUInt(input)] }
            val observationKinds = Array(count) { strings[readVarUInt(input)] }
            val confidences = DoubleArray(count) { java.lang.Double.longBitsToDouble(input.readLong()) }
            val masks = IntArray(count) { input.readUnsignedShort() }

            val physicalTimes = arrayOfNulls<Long>(count)
            var curPhysical = 0L
            for (i in 0 until count) {
                if ((masks[i] and BIT_PHYSICAL_TIME_US) != 0) {
                    curPhysical += readZigZagVarLong(input)
                    physicalTimes[i] = curPhysical
                }
            }
            val rawPixelX = readOptionalDoubleColumn(input, count, masks, BIT_RAW_PIXEL_X)
            val rawPixelY = readOptionalDoubleColumn(input, count, masks, BIT_RAW_PIXEL_Y)
            val rawMetricX = readOptionalDoubleColumn(input, count, masks, BIT_RAW_METRIC_X)
            val rawMetricY = readOptionalDoubleColumn(input, count, masks, BIT_RAW_METRIC_Y)
            val smoothedMetricX = readOptionalDoubleColumn(input, count, masks, BIT_SMOOTHED_METRIC_X)
            val smoothedMetricY = readOptionalDoubleColumn(input, count, masks, BIT_SMOOTHED_METRIC_Y)
            val velocityX = readOptionalDoubleColumn(input, count, masks, BIT_VELOCITY_X_MPS)
            val velocityY = readOptionalDoubleColumn(input, count, masks, BIT_VELOCITY_Y_MPS)
            val fitResiduals = readOptionalDoubleColumn(input, count, masks, BIT_FIT_RESIDUAL_M)
            val gapsBefore = Array<Long?>(count) { i ->
                if ((masks[i] and BIT_GAP_BEFORE_US) != 0) readZigZagVarLong(input) else null
            }

            return List(count) { i ->
                EncoderSampleEntity(
                    sessionId = trace.sessionId,
                    ordinal = ordinals[i],
                    frameIndex = frameIndices[i],
                    sourcePtsUs = sourcePts[i],
                    physicalTimeUs = physicalTimes[i],
                    rawPixelX = rawPixelX[i],
                    rawPixelY = rawPixelY[i],
                    rawMetricX = rawMetricX[i],
                    rawMetricY = rawMetricY[i],
                    smoothedMetricX = smoothedMetricX[i],
                    smoothedMetricY = smoothedMetricY[i],
                    velocityXMps = velocityX[i],
                    velocityYMps = velocityY[i],
                    confidence = confidences[i],
                    trackingStatus = trackingStatuses[i],
                    observationKind = observationKinds[i],
                    fitResidualM = fitResiduals[i],
                    gapBeforeUs = gapsBefore[i],
                )
            }
        }
    }

    private inline fun writeOptionalDoubleColumn(
        out: DataOutputStream,
        samples: List<EncoderSampleEntity>,
        masks: IntArray,
        bit: Int,
        selector: (EncoderSampleEntity) -> Double?,
    ) {
        for (i in samples.indices) {
            if ((masks[i] and bit) != 0) {
                out.writeLong(java.lang.Double.doubleToRawLongBits(selector(samples[i])!!))
            }
        }
    }

    private fun readOptionalDoubleColumn(
        input: DataInputStream,
        count: Int,
        masks: IntArray,
        bit: Int,
    ): Array<Double?> = Array(count) { i ->
        if ((masks[i] and bit) != 0) java.lang.Double.longBitsToDouble(input.readLong()) else null
    }

    private fun writeVarUInt(out: DataOutputStream, value: Int) {
        var v = value
        while ((v and 0x7F.inv()) != 0) {
            out.writeByte((v and 0x7F) or 0x80)
            v = v ushr 7
        }
        out.writeByte(v and 0x7F)
    }

    private fun readVarUInt(input: DataInputStream): Int {
        var result = 0
        var shift = 0
        while (shift < 32) {
            val b = input.readUnsignedByte()
            result = result or ((b and 0x7F) shl shift)
            if ((b and 0x80) == 0) return result
            shift += 7
        }
        throw IllegalArgumentException("VarUInt inválido en traza de encoder")
    }

    private fun writeZigZagVarLong(out: DataOutputStream, value: Long) {
        var v = (value shl 1) xor (value shr 63)
        while ((v and 0x7FL.inv()) != 0L) {
            out.writeByte(((v and 0x7FL) or 0x80L).toInt())
            v = v ushr 7
        }
        out.writeByte((v and 0x7FL).toInt())
    }

    private fun readZigZagVarLong(input: DataInputStream): Long {
        var raw = 0L
        var shift = 0
        while (shift < 64) {
            val b = input.readUnsignedByte().toLong()
            raw = raw or ((b and 0x7FL) shl shift)
            if ((b and 0x80L) == 0L) {
                return (raw ushr 1) xor -(raw and 1L)
            }
            shift += 7
        }
        throw IllegalArgumentException("ZigZagVarLong inválido en traza de encoder")
    }

    private fun deflateBytes(input: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION)
        return try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream(maxOf(32, input.size / 4))
            val buffer = ByteArray(4096)
            while (!deflater.finished()) {
                val n = deflater.deflate(buffer)
                if (n > 0) out.write(buffer, 0, n)
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun inflateBytes(compressed: ByteArray): ByteArray {
        val inflater = Inflater()
        return try {
            inflater.setInput(compressed)
            val out = ByteArrayOutputStream(maxOf(64, compressed.size * 4))
            val buffer = ByteArray(4096)
            while (!inflater.finished()) {
                val n = inflater.inflate(buffer)
                if (n > 0) {
                    out.write(buffer, 0, n)
                } else if (inflater.needsInput()) {
                    throw IllegalArgumentException("Payload comprimido truncado en traza de encoder")
                } else if (inflater.needsDictionary()) {
                    throw IllegalArgumentException("Diccionario inesperado en traza de encoder")
                }
            }
            out.toByteArray()
        } finally {
            inflater.end()
        }
    }
}

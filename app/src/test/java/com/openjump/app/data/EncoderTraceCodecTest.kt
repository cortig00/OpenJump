package com.openjump.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EncoderTraceCodecTest {

    @Test
    fun `encode y decode preservan lista vacia`() {
        val trace = EncoderTraceCodec.encode(7L, emptyList())
        assertEquals(7L, trace.sessionId)
        assertEquals(0, trace.sampleCount)
        assertEquals(emptyList<EncoderSampleEntity>(), EncoderTraceCodec.decode(trace))
    }

    @Test
    fun `round-trip bit-exacto con nulos mixtos y cadenas arbitrarias`() {
        val original = listOf(
            EncoderSampleEntity(
                sessionId = 42L,
                ordinal = 0,
                frameIndex = 12,
                sourcePtsUs = 50_000L,
                physicalTimeUs = 50_000L,
                rawPixelX = 512.75,
                rawPixelY = 980.125,
                rawMetricX = 0.0,
                rawMetricY = -0.0,
                smoothedMetricX = 0.145,
                smoothedMetricY = 0.912,
                velocityXMps = -0.015,
                velocityYMps = 1.234567890123,
                confidence = 0.985,
                trackingStatus = "TRACKING",
                observationKind = "OBSERVED",
                fitResidualM = 0.0012,
                gapBeforeUs = null,
            ),
            EncoderSampleEntity(
                sessionId = 42L,
                ordinal = 1,
                frameIndex = 14,
                sourcePtsUs = 58_333L,
                physicalTimeUs = null,
                rawPixelX = null,
                rawPixelY = null,
                rawMetricX = null,
                rawMetricY = null,
                smoothedMetricX = null,
                smoothedMetricY = null,
                velocityXMps = null,
                velocityYMps = null,
                confidence = 0.0,
                trackingStatus = "GAP",
                observationKind = "CUSTOM_INTERPOLATED",
                fitResidualM = null,
                gapBeforeUs = 8_333L,
            ),
        )
        val trace = EncoderTraceCodec.encode(42L, original)
        val decoded = EncoderTraceCodec.decode(trace)
        assertEquals(original, decoded)
    }

    @Test
    fun `traza cinematica de 2400 muestras a 240fps comprime mas del 65 por ciento sin perdidas`() {
        val samples = List(2_400) { i ->
            EncoderSampleEntity(
                sessionId = 99L,
                ordinal = i,
                frameIndex = 100 + i,
                sourcePtsUs = (100 + i) * 4_167L,
                physicalTimeUs = (100 + i) * 4_167L,
                rawPixelX = 540.0 + (i % 7) * 0.1,
                rawPixelY = 800.0 + kotlin.math.sin(i * 0.05) * 180.0,
                rawMetricX = 0.0,
                rawMetricY = 0.4 + kotlin.math.sin(i * 0.05) * 0.35,
                smoothedMetricX = 0.0,
                smoothedMetricY = 0.4 + kotlin.math.sin(i * 0.05) * 0.35,
                velocityXMps = 0.0,
                velocityYMps = kotlin.math.cos(i * 0.05) * 1.1,
                confidence = 0.99,
                trackingStatus = "TRACKED",
                observationKind = "OBSERVED",
                fitResidualM = 0.0005,
                gapBeforeUs = null,
            )
        }
        val trace = EncoderTraceCodec.encode(99L, samples)
        val approxUncompressedRowBytes = samples.size * 120
        assertTrue(
            "Se esperaba compresión significativa (< 35 % de ~${approxUncompressedRowBytes}B), fue ${trace.payload.size}B",
            trace.payload.size * 100 < approxUncompressedRowBytes * 35,
        )
        assertEquals(samples, EncoderTraceCodec.decode(trace))
    }
}

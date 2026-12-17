package com.openjump.app.data.export

import com.openjump.app.encoder.EncoderSample
import com.openjump.app.encoder.MetricPoint
import com.openjump.app.encoder.ObservationKind
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.tracking.TrackingStatus
import java.io.StringWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EncoderSamplesCsvWriterTest {

    private fun sample(
        ordinal: Int,
        frameIndex: Int = ordinal,
        sourcePtsUs: Long = 1_000_000L + ordinal * 33_333L,
        physicalTimeUs: Long? = 1_000_000L + ordinal * 33_333L,
        rawPixel: ImagePoint? = ImagePoint(120.5, 240.25),
        smoothed: MetricPoint? = MetricPoint(0.125, -0.75),
        velocityX: Double? = 0.5,
        velocityY: Double? = -1.25,
        confidence: Double = 0.9,
        trackingStatus: TrackingStatus = TrackingStatus.TRACKING,
        observationKind: ObservationKind = ObservationKind.MEASURED,
        fitResidualM: Double? = 0.0015,
        gapBeforeUs: Long? = null,
    ) = EncoderSample(
        ordinal = ordinal,
        frameIndex = frameIndex,
        sourcePtsUs = sourcePtsUs,
        physicalTimeUs = physicalTimeUs,
        rawPixelPoint = rawPixel,
        rawMetricPoint = smoothed,
        smoothedMetricPoint = smoothed,
        velocityXMps = velocityX,
        velocityYMps = velocityY,
        confidence = confidence,
        trackingStatus = trackingStatus,
        observationKind = observationKind,
        fitResidualM = fitResidualM,
        gapBeforeUs = gapBeforeUs,
    )

    private fun csv(samples: List<EncoderSample>): String =
        StringBuilder().also { EncoderSamplesCsvWriter.write(samples, it) }.toString()

    private fun rows(samples: List<EncoderSample>): List<String> =
        csv(samples).removeSuffix("\r\n").split("\r\n")

    private fun dataRows(samples: List<EncoderSample>): List<String> = rows(samples).drop(1)

    private val headerLine: String
        get() = EncoderSamplesCsvWriter.header.joinToString(",")

    @Test
    fun `header is the exact approved ordinal contract`() {
        assertEquals(
            listOf(
                "ordinal", "frame_index", "source_pts_us", "physical_time_us",
                "raw_pixel_x", "raw_pixel_y", "smoothed_metric_x_m", "smoothed_metric_y_m",
                "velocity_x_mps", "velocity_y_mps", "confidence", "tracking_status",
                "observation_kind", "fit_residual_m", "gap_before_us",
            ),
            EncoderSamplesCsvWriter.header,
        )
    }

    @Test
    fun `one row per stored sample in canonical ordinal order with exact column positions`() {
        val outOfOrder = listOf(sample(2), sample(0), sample(1))
        assertEquals(
            headerLine + "\r\n" +
                "0,0,1000000,1000000,120.5,240.25,0.125,-0.75,0.5,-1.25,0.9,TRACKING,MEASURED,0.0015,\r\n" +
                "1,1,1033333,1033333,120.5,240.25,0.125,-0.75,0.5,-1.25,0.9,TRACKING,MEASURED,0.0015,\r\n" +
                "2,2,1066666,1066666,120.5,240.25,0.125,-0.75,0.5,-1.25,0.9,TRACKING,MEASURED,0.0015,\r\n",
            csv(outOfOrder),
        )
    }

    @Test
    fun `missing sample keeps its row with derived fields empty and stored enums by name`() {
        val missing = sample(
            ordinal = 7,
            sourcePtsUs = 2_500_000L,
            physicalTimeUs = null,
            rawPixel = null,
            smoothed = null,
            velocityX = null,
            velocityY = null,
            trackingStatus = TrackingStatus.LOST,
            observationKind = ObservationKind.MISSING,
            fitResidualM = null,
            gapBeforeUs = 400_000L,
        )
        val row = dataRows(listOf(missing)).single()
        assertEquals(
            listOf("7", "7", "2500000", "", "", "", "", "", "", "", "0.9", "LOST", "MISSING", "", "400000").joinToString(","),
            row,
        )
        assertEquals(EncoderSamplesCsvWriter.header.size, row.split(",").size)
    }

    @Test
    fun `time fields stay exact Long values above 2^53 and keep signed source PTS`() {
        val huge = 9_007_199_254_740_993L // 2^53 + 1: exacto como Long, con pérdida como Double
        val aboveInt53 = sample(0, sourcePtsUs = huge, physicalTimeUs = huge + 1, gapBeforeUs = huge + 2)
        val signed = sample(1, sourcePtsUs = -4_000_000L, physicalTimeUs = -3_999_999L)

        val rows = dataRows(listOf(aboveInt53, signed))
        assertEquals(
            "0,0,9007199254740993,9007199254740994,120.5,240.25,0.125,-0.75,0.5,-1.25,0.9,TRACKING,MEASURED,0.0015,9007199254740995",
            rows[0],
        )
        assertEquals(
            "1,1,-4000000,-3999999,120.5,240.25,0.125,-0.75,0.5,-1.25,0.9,TRACKING,MEASURED,0.0015,",
            rows[1],
        )
        // Un Double habría perdido el último dígito (9007199254740992.0).
        assertEquals(9_007_199_254_740_993L.toString(), rows[0].split(",")[2])
    }

    @Test
    fun `decimals use a dot and are not rounded or locale formatted`() {
        val precise = sample(
            0,
            rawPixel = ImagePoint(0.1 + 0.2, 1e-7),
            smoothed = MetricPoint(-0.000123456789, 1.2345678901234),
            velocityX = 1.0 / 3.0,
            velocityY = 1e-9,
            confidence = 0.30000000000000004,
            fitResidualM = -0.0000015,
        )
        val cells = dataRows(listOf(precise)).single().split(",")
        assertEquals("0.30000000000000004", cells[4])
        assertEquals("1.0E-7", cells[5])
        assertEquals("-1.23456789E-4", cells[6])
        assertEquals("1.2345678901234", cells[7])
        assertEquals("0.3333333333333333", cells[8])
        assertEquals("1.0E-9", cells[9])
        assertEquals("0.30000000000000004", cells[10])
        assertEquals("-1.5E-6", cells[13])
        // Punto decimal independiente del locale: con coma decimal la fila tendría más columnas.
        assertEquals(EncoderSamplesCsvWriter.header.size, cells.size)
        assertTrue(cells.drop(4).take(7).all { it.contains('.') })
    }

    @Test
    fun `non finite fields fail the whole operation instead of zero filling`() {
        val velocity = listOf(sample(0), sample(1, velocityY = Double.NaN))
        assertThrows(IllegalArgumentException::class.java) { csv(velocity) }
        assertThrows(IllegalArgumentException::class.java) {
            EncoderSamplesCsvWriter.write(velocity, StringWriter())
        }
        assertThrows(IllegalArgumentException::class.java) {
            EncoderSamplesCsvWriter.write(listOf(sample(0, confidence = Double.POSITIVE_INFINITY)), StringBuilder())
        }
        assertThrows(IllegalArgumentException::class.java) {
            csv(listOf(sample(0, fitResidualM = Double.NEGATIVE_INFINITY)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            csv(listOf(sample(0, velocityX = Double.NEGATIVE_INFINITY)))
        }
    }

    @Test
    fun `a failing validation never emits a partial document`() {
        val invalid = listOf(sample(0), sample(1), sample(2, fitResidualM = Double.NEGATIVE_INFINITY))
        val writer = StringWriter()
        assertThrows(IllegalArgumentException::class.java) {
            EncoderSamplesCsvWriter.write(invalid, writer)
        }
        assertEquals("", writer.toString())
    }

    @Test
    fun `writer output equals the appendable output and ends with a single CRLF per row`() {
        val samples = listOf(sample(1), sample(0), sample(2))
        val writer = StringWriter()
        EncoderSamplesCsvWriter.write(samples, writer)
        assertEquals(csv(samples), writer.toString())
        val lines = writer.toString().split("\r\n")
        assertEquals(samples.size + 2, lines.size)
        assertEquals("", lines.last())
        assertEquals(headerLine, lines.first())
    }

    @Test
    fun `empty session writes only the header and never invents rows`() {
        assertEquals(headerLine + "\r\n", csv(emptyList()))
    }

    @Test
    fun `no athlete notes video uri or private metadata leaves the writer`() {
        val lower = csv(listOf(sample(0))).lowercase()
        for (forbidden in listOf("athlete", "video", "notes", "uri", "content://", "session")) {
            assertTrue("CSV leaked '$forbidden'", !lower.contains(forbidden))
        }
    }

    @Test
    fun `canonical order holds for a long reversed list`() {
        val samples = (0 until 500).reversed().map { sample(it) }
        val rows = dataRows(samples)
        assertEquals(500, rows.size)
        assertEquals((0 until 500).toList(), rows.map { it.substringBefore(',').toInt() })
    }
}

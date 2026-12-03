package com.openjump.app.video.export

import com.openjump.app.video.VideoFrameIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FullExportMuxerEndTest {

    private fun index(
        times: LongArray,
        durationUs: Long = (times.lastOrNull() ?: 0L) + 33_333L,
    ) = VideoFrameIndex(
        frameTimesUs = times,
        durationUs = durationUs,
        width = 1920,
        height = 1080,
        rotationDegrees = 0,
        mimeType = "video/avc",
    )

    private fun cfr30(count: Int, firstPtsUs: Long) = LongArray(count) { firstPtsUs + it * 33_333L }

    /** PTS reales del fixture `export_pts_offset.mp4` (seis frames a 30 fps desde 0.5 s). */
    private val offsetFixturePtsUs = longArrayOf(500_000L, 533_333L, 566_666L, 600_000L, 633_333L, 666_666L)

    @Test
    fun `no termina antes del ultimo PTS con origen positivo`() {
        // Regresión real: export_pts_offset.mp4 son seis frames a 30 fps con PTS 0.500…0.666 s y
        // duración declarada 0.200 s. `playbackDurationUs` es el span transcurrido (200000 µs),
        // que queda antes del último sample: InAppMp4Muxer descartaba los seis frames.
        val offset = index(offsetFixturePtsUs, durationUs = 200_000L)

        val deadlineUs = FullExportMuxerEnd.durationUs(offset)

        // Un paso de frame después del último PTS: el último sample conserva duración real.
        assertEquals(699_999L, deadlineUs)
        assertTrue(deadlineUs > offset.frameTimesUs.last())
    }

    @Test
    fun `conserva la duracion del contenedor en un video canonico`() {
        val canonical = index(cfr30(count = 12, firstPtsUs = 0L), durationUs = 400_000L)

        assertEquals(400_000L, FullExportMuxerEnd.durationUs(canonical))
    }

    @Test
    fun `mantiene la proteccion de MOV inflado por elst`() {
        // iPhone .MOV: primer PTS de sub-frame (8333 µs) y `mdhd` ~0.5 s más largo que el span
        // jugable. El deadline sigue siendo el último PTS más un paso, como antes del arreglo.
        val lastPtsUs = 8_333L + 29 * 16_666L
        val inflatedMov = index(
            LongArray(30) { 8_333L + it * 16_666L },
            durationUs = lastPtsUs + 500_000L,
        )

        assertEquals(lastPtsUs + 16_666L, FullExportMuxerEnd.durationUs(inflatedMov))
    }

    @Test
    fun `no rebasa el deadline cuando el MOV inflado tambien tiene origen positivo`() {
        // Mismo contenedor inflado, pero con origen de 0.5 s: el span rebasado del contenedor
        // (199999 µs) quedaría otra vez antes del último PTS de origen (666666 µs).
        val offsetInflated = index(offsetFixturePtsUs, durationUs = 1_166_666L)

        assertEquals(699_999L, FullExportMuxerEnd.durationUs(offsetInflated))
    }

    @Test
    fun `usa un paso positivo cuando el indice tiene un solo frame`() {
        // Sin delta entre frames no hay paso mediano: el deadline debe seguir siendo positivo y
        // posterior al único sample para no anularlo.
        val singleFrame = index(longArrayOf(500_000L), durationUs = 200_000L)

        val deadlineUs = FullExportMuxerEnd.durationUs(singleFrame)

        assertEquals(500_000L, singleFrame.frameTimesUs.last())
        // Paso de reserva positivo (1 ms) en vez del PTS solo, que anularía el sample.
        assertEquals(501_000L, deadlineUs)
    }

    @Test
    fun `nunca devuelve exactamente el ultimo PTS cuando playbackDurationUs coincide con lastPtsUs`() {
        // 60 fps clip with 1-frame positive start PTS (16667 us) and durationUs = lastPts + 16667:
        // playbackDurationUs == lastPtsUs; deadline must stay strictly > lastPtsUs so the last frame
        // keeps a full frame duration and is never dropped on +1 us encoder quantization.
        val stepUs = 16_667L
        val times = LongArray(60) { stepUs + it * stepUs }
        val oneFrameOffset = index(times, durationUs = times.last() + stepUs)

        val deadlineUs = FullExportMuxerEnd.durationUs(oneFrameOffset)
        assertTrue(
            "Expected deadline ($deadlineUs) strictly > lastPts (${times.last()})",
            deadlineUs > times.last(),
        )
        assertEquals(times.last() + stepUs, deadlineUs)
    }
}

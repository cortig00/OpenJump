package com.openjump.app.video.export

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import com.openjump.app.video.VideoFrameIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoExportClipRangeTest {

    private fun index(times: LongArray, durationUs: Long = (times.lastOrNull() ?: 0L) + 10_000L) = VideoFrameIndex(
        frameTimesUs = times,
        durationUs = durationUs,
        width = 1920,
        height = 1080,
        rotationDegrees = 0,
        mimeType = "video/avc",
    )

    private fun cfr100(count: Int = 200, stepUs: Long = 10_000L, firstPtsUs: Long = 0L) =
        index(LongArray(count) { firstPtsUs + it * stepUs })

    private fun rep(number: Int, startPtsUs: Long, endPtsUs: Long, mcv: Double?) =
        VideoExportRepClipSelection(repNumber = number, startPtsUs = startPtsUs, endPtsUs = endPtsUs, mcvMps = mcv)

    @Test
    fun `extiende la entrada por el span de reordenacion sin mover el fin de salida`() {
        val base = cfr100(count = 200)
        val reordered = base.copy(maxBackwardPtsSpanUs = 66_667L)
        val range = VideoExportClipSelector.resolve(reordered, rep(1, 500_000L, 990_000L, 0.9))!!

        val window = VideoExportClipSelector.clipInputWindow(reordered, range)
        val exactEnd = VideoExportClipSelector.clipEndPtsUsExclusive(reordered, range)

        // El fin *visible* sigue siendo el siguiente PTS real; solo la ventana de input crece.
        assertEquals(exactEnd, window.outputEndPtsUsExclusive)
        assertEquals(exactEnd + 66_667L, window.inputEndPtsUsExclusive)
        assertTrue(window.inputEndPtsUsExclusive!! < reordered.frameTimesUs.last())
    }

    @Test
    fun `no acota la entrada cuando la extension alcanza el ultimo frame real`() {
        val reordered = cfr100(count = 200).copy(maxBackwardPtsSpanUs = 66_667L)
        // Recorte resuelto que termina dos frames antes del final: la extensión lo alcanza.
        val range = VideoExportClipRange(firstFrameIndex = 20, lastFrameIndex = 197, repNumber = 1, mcvMps = 0.9)
        val exactEnd = VideoExportClipSelector.clipEndPtsUsExclusive(reordered, range)
        assertTrue(exactEnd + 66_667L >= reordered.frameTimesUs.last())

        val window = VideoExportClipSelector.clipInputWindow(reordered, range)

        assertEquals(exactEnd, window.outputEndPtsUsExclusive)
        // Con el final del vídeo dentro de la ventana de reordenación no se acota el input.
        assertNull(window.inputEndPtsUsExclusive)
    }

    @Test
    fun `no acota la entrada cuando el fin de salida cae exactamente en el ultimo PTS`() {
        val reordered = cfr100(count = 200).copy(maxBackwardPtsSpanUs = 66_667L)
        // El frame posterior al recorte es el último indexado: el fin de salida coincide con
        // lastPts (el caso que antes devolvía una cota exacta en ese PTS).
        val range = VideoExportClipRange(firstFrameIndex = 20, lastFrameIndex = 198, repNumber = 1, mcvMps = 0.9)
        val exactEnd = VideoExportClipSelector.clipEndPtsUsExclusive(reordered, range)

        assertEquals(reordered.frameTimesUs.last(), exactEnd)

        val window = VideoExportClipSelector.clipInputWindow(reordered, range)

        assertEquals(exactEnd, window.outputEndPtsUsExclusive)
        // Un frame futuro exactamente en lastPts también arrastra los B previos en orden de
        // decode: acotar ahí vuelve a matar de hambre al decoder.
        assertNull(window.inputEndPtsUsExclusive)

        // Incluso cuando el recorte incluye el último frame (fin de salida estimado con el paso
        // mediano) la ventana no puede acotarse contra el final del timeline.
        val lastFrameRange = range.copy(lastFrameIndex = 199)
        val lastWindow = VideoExportClipSelector.clipInputWindow(reordered, lastFrameRange)

        assertTrue(lastWindow.outputEndPtsUsExclusive > reordered.frameTimesUs.last())
        assertNull(lastWindow.inputEndPtsUsExclusive)
    }

    @Test
    fun `un video sin reordenacion B conserva la ventana exacta ya validada`() {
        val index = cfr100(count = 200)
        val range = VideoExportClipSelector.resolve(index, rep(1, 500_000L, 990_000L, 0.9))!!

        val window = VideoExportClipSelector.clipInputWindow(index, range)

        assertEquals(VideoExportClipSelector.clipEndPtsUsExclusive(index, range), window.inputEndPtsUsExclusive)
        assertEquals(window.outputEndPtsUsExclusive, window.inputEndPtsUsExclusive)
    }

    @Test
    fun `la ventana de input usa los PTS reales de un VFR con origen no cero`() {
        // Cadencia alterna como en un clip real: el span de reordenación no depende del FPS.
        val steps = longArrayOf(33_000L, 10_000L, 8_000L)
        val times = LongArray(160) { position ->
            if (position == 0) 0L else (1..position).sumOf { steps[(it - 1) % steps.size] }
        }.also { require(it.asList() == it.sorted() && it.toSet().size == it.size) }
        val vfr = index(times = times, durationUs = times.last() + 8_000L).copy(maxBackwardPtsSpanUs = 41_000L)
        val range = VideoExportClipSelector.resolve(vfr, rep(3, times[40], times[90], 0.7))!!
        val exactEnd = times[range.lastFrameIndex + 1]

        val window = VideoExportClipSelector.clipInputWindow(vfr, range)

        assertEquals(exactEnd, window.outputEndPtsUsExclusive)
        assertEquals(exactEnd + 41_000L, window.inputEndPtsUsExclusive)
    }

    @Test
    fun `la ventana de muxing descarta el frame del limite y conserva los negativos de priming`() {
        val clipDurationUs = 1_700_000L

        // Incluido: cualquier PTS estrictamente menor que la duración exacta del clip.
        assertTrue(ClipOutputWindow.shouldWriteSample(0L, clipDurationUs))
        assertTrue(ClipOutputWindow.shouldWriteSample(1_699_999L, clipDurationUs))
        // Negativos (edit list / priming AAC) siguen permitidos por el muxer delegado.
        assertTrue(ClipOutputWindow.shouldWriteSample(-23_220L, clipDurationUs))
        // Excluido: el primer frame posterior al recorte y todo lo que venga detrás.
        assertFalse(ClipOutputWindow.shouldWriteSample(clipDurationUs, clipDurationUs))
        assertFalse(ClipOutputWindow.shouldWriteSample(clipDurationUs + 33_333L, clipDurationUs))
        // Sin duración conocida no se filtra nada (comportamiento del muxer por defecto).
        assertTrue(ClipOutputWindow.shouldWriteSample(9_999_999L, 0L))
    }

    @Test
    fun `solo repeticiones con MCV finito y positivo son elegibles`() {
        val ineligible = listOf(
            rep(1, 0L, 10_000L, null),
            rep(2, 0L, 10_000L, 0.0),
            rep(3, 0L, 10_000L, -0.4),
            rep(4, 0L, 10_000L, Double.NaN),
            rep(5, 0L, 10_000L, Double.POSITIVE_INFINITY),
            rep(6, 0L, 10_000L, Double.NEGATIVE_INFINITY),
        )

        assertNull(VideoExportClipSelector.bestRep(ineligible))
        assertNull(VideoExportClipSelector.resolve(cfr100(), ineligible.first()))
        assertEquals(7, VideoExportClipSelector.bestRep(ineligible + rep(7, 0L, 10_000L, 1.2))?.repNumber)
    }

    @Test
    fun `elige el MCV valido mayor y desempata por el ordinal anterior`() {
        val reps = listOf(
            rep(3, 30_000L, 60_000L, 0.55),
            rep(1, 0L, 10_000L, 0.91),
            rep(2, 10_000L, 20_000L, 0.97),
            rep(4, 60_000L, 90_000L, 0.91),
        )

        assertEquals(2, VideoExportClipSelector.bestRep(reps)?.repNumber)
        // Exact tie on MCV keeps the earlier ordinal even when the list is not sorted.
        val tied = listOf(rep(4, 60_000L, 90_000L, 0.97), rep(2, 10_000L, 20_000L, 0.97))
        assertEquals(2, VideoExportClipSelector.bestRep(tied)?.repNumber)
    }

    @Test
    fun `una unica repeticion valida puede recortar el video`() {
        val onlyRep = rep(1, 1_000_000L, 1_400_000L, 0.83)
        val range = VideoExportClipSelector.resolve(cfr100(), onlyRep)

        assertEquals(1, range?.repNumber)
        assertEquals(0.83, range?.mcvMps ?: 0.0, 0.0)
        // 200 frames de 10 ms: el recorte no puede cubrir el video completo.
        assertEquals(70, range?.firstFrameIndex)
        assertEquals(165, range?.lastFrameIndex)
        assertEquals(96, range?.frameCount)
    }

    @Test
    fun `aplica padding de 300 y 250 ms redondeando a frames reales`() {
        val range = VideoExportClipSelector.resolve(cfr100(), rep(2, 500_000L, 990_000L, 1.01))

        // start 500 ms - 300 ms = frame 20; end 990 ms + 250 ms = 1.240 ms -> frame 124.
        assertEquals(20, range?.firstFrameIndex)
        assertEquals(124, range?.lastFrameIndex)
    }

    @Test
    fun `recorta el padding en los limites del video y respeta PTS inicial no cero`() {
        val index = cfr100(count = 120, stepUs = 10_000L, firstPtsUs = 900_000L)
        val atStart = VideoExportClipSelector.resolve(index, rep(1, 900_000L, 950_000L, 0.7))
        val atEnd = VideoExportClipSelector.resolve(index, rep(1, 2_020_000L, 2_080_000L, 0.7))

        assertEquals(0, atStart?.firstFrameIndex)
        assertEquals(900_000L, atStart?.let { index.timeOf(it.firstFrameIndex) })
        assertEquals(119, atEnd?.lastFrameIndex)
        assertEquals(2_090_000L, atEnd?.let { index.timeOf(it.lastFrameIndex) })
    }

    @Test
    fun `rechaza rangos degenerados que no recortan el video`() {
        val index = cfr100(count = 40)
        assertNull(VideoExportClipSelector.resolve(index, rep(1, 0L, 390_000L, 0.9)))
    }

    @Test
    fun `no redondea a FPS fijo y usa los PTS reales de un video VFR`() {
        // Cadencia alterna 30 fps / 100 fps / 125 fps: el padding debe caer en frames existentes.
        val steps = longArrayOf(33_000L, 10_000L, 8_000L)
        val times = LongArray(120) { position ->
            if (position == 0) 0L else (1..position).sumOf { steps[(it - 1) % steps.size] }
        }.also { require(it.asList() == it.sorted() && it.toSet().size == it.size) }
        val repStartPts = times[40]
        val repEndPts = times[70]
        val range = VideoExportClipSelector.resolve(index(times), rep(5, repStartPts, repEndPts, 0.62))!!

        val paddedStartUs = repStartPts - VideoExportClipSelector.PRE_ROLL_US
        val paddedEndUs = repEndPts + VideoExportClipSelector.POST_ROLL_US
        assertEquals(times.indexOfFirst { it >= paddedStartUs }, range.firstFrameIndex)
        assertEquals(times.indexOfLast { it <= paddedEndUs }, range.lastFrameIndex)
        // Padding real incluido: empieza antes de la rep y termina después, sin cubrir el video.
        assert(range.firstFrameIndex < 40 && range.lastFrameIndex > 70)
        assert(range.firstFrameIndex > 0 && range.lastFrameIndex < times.lastIndex)
    }

    @Test
    fun `usa el siguiente frame real como fin exclusivo y el paso mediano en el ultimo frame`() {
        val index = cfr100(count = 100)
        val range = VideoExportClipSelector.resolve(index, rep(1, 0L, 20_000L, 0.6))!!

        assertEquals(0, range.firstFrameIndex)
        assertEquals(index.timeOf(range.lastFrameIndex + 1), VideoExportClipSelector.clipEndPtsUsExclusive(index, range))
        val lastOnly = VideoExportClipRange(range.lastFrameIndex, 9, 1, 0.6)
        assertEquals(
            index.timeOf(9) + index.temporalContinuity.medianDeltaUs,
            VideoExportClipSelector.clipEndPtsUsExclusive(index, lastOnly),
        )
        assertEquals(index.timeOf(range.firstFrameIndex), VideoExportClipSelector.clipStartPtsUs(index, range))
    }

    @Test
    fun `rechaza bounds invertidos y una repeticion sin frames utilizables`() {
        val index = cfr100()
        assertNull(VideoExportClipSelector.resolve(index, rep(1, 900_000L, 100_000L, 0.8)))
        assertNull(VideoExportClipSelector.resolve(index(0L.let { longArrayOf(it) }), rep(1, 0L, 0L, 0.8)))
    }

    @Test
    fun `resolveTrackedRange devuelve el tramo exacto cuando la serie esta recortada`() {
        val index = cfr100(count = 200)

        val trimmedBoth = VideoExportClipSelector.resolveTrackedRange(index, 50, 140)
        assertEquals(50, trimmedBoth?.firstFrameIndex)
        assertEquals(140, trimmedBoth?.lastFrameIndex)
        assertEquals(91, trimmedBoth?.frameCount)

        val trimmedStartOnly = VideoExportClipSelector.resolveTrackedRange(index, 30, 199)
        assertEquals(30, trimmedStartOnly?.firstFrameIndex)
        assertEquals(199, trimmedStartOnly?.lastFrameIndex)

        val trimmedEndOnly = VideoExportClipSelector.resolveTrackedRange(index, 0, 120)
        assertEquals(0, trimmedEndOnly?.firstFrameIndex)
        assertEquals(120, trimmedEndOnly?.lastFrameIndex)
    }

    @Test
    fun `resolveTrackedRange devuelve null si cubre el video completo o menos de dos frames`() {
        val index = cfr100(count = 200)

        assertNull(VideoExportClipSelector.resolveTrackedRange(index, 0, 199))
        assertNull(VideoExportClipSelector.resolveTrackedRange(index, 50, 50))
        assertNull(VideoExportClipSelector.resolveTrackedRange(index, 120, 80))
        assertNull(VideoExportClipSelector.resolveTrackedRange(index(longArrayOf(0L)), 0, 0))
    }

    @Test
    fun `resolveJumpClip recorta con margen de 1 s antes y despues de los eventos del salto`() {
        // 10 s video at 100 fps (1000 frames, 10 ms/frame). Jump at 5.0 s .. 5.5 s.
        val longClip = cfr100(count = 1000)
        val range = VideoExportClipSelector.resolveJumpClip(longClip, 5_000_000L, 5_500_000L)

        // Expected window: 4.0 s (frame 400) .. 6.5 s (frame 650)
        assertEquals(400, range?.firstFrameIndex)
        assertEquals(650, range?.lastFrameIndex)
        assertEquals(251, range?.frameCount)

        // Short 2 s video where ±1 s padding already covers the entire file -> returns null (no clip needed).
        val shortClip = cfr100(count = 200)
        assertNull(VideoExportClipSelector.resolveJumpClip(shortClip, 700_000L, 1_200_000L))
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Test
    fun `buildExportClippingConfiguration usa TIME_END_OF_SOURCE cuando el recorte con B-frames llega al final`() {
        // Mirrors a real 60 fps QuickTime .MOV with B-frames (e.g. antrod - arranada.MOV: 1517 frames,
        // maxBackwardPtsSpanUs = 50_000 us) whose tracked range starts after frame 0 and runs to EOF.
        val times = LongArray(1517) { (it * 1_000_000L) / 60L }
        val movIndex = VideoFrameIndex(
            frameTimesUs = times,
            durationUs = times.last() + 16_667L,
            width = 1072,
            height = 1920,
            rotationDegrees = 0,
            mimeType = "video/avc",
            maxBackwardPtsSpanUs = 50_000L,
        )
        val trimmedRange = VideoExportClipSelector.resolveTrackedRange(movIndex, 20, 1516)!!

        // Previously passed C.TIME_UNSET (Long.MIN_VALUE + 1) to ClippingConfiguration.Builder.setEndPositionUs,
        // throwing IllegalArgumentException synchronously before Transformer ever started.
        val clipping = buildExportClippingConfiguration(movIndex, trimmedRange)
        assertEquals(movIndex.timeOf(20), clipping.startPositionUs)
        assertEquals(C.TIME_END_OF_SOURCE, clipping.endPositionUs)
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Test
    fun `buildExportClippingConfiguration conserva el fin extendido cuando queda margen antes del EOF`() {
        val reordered = cfr100(count = 200).copy(maxBackwardPtsSpanUs = 50_000L)
        val range = VideoExportClipSelector.resolve(reordered, rep(1, 500_000L, 990_000L, 0.9))!!
        val expectedWindow = VideoExportClipSelector.clipInputWindow(reordered, range)

        val clipping = buildExportClippingConfiguration(reordered, range)
        assertEquals(VideoExportClipSelector.clipStartPtsUs(reordered, range), clipping.startPositionUs)
        assertEquals(expectedWindow.inputEndPtsUsExclusive, clipping.endPositionUs)
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Test
    fun `computeClipOutputDurationUs usa el limite exacto del siguiente frame real para no filtrar frame extra en 60fps`() {
        // 60.000 fps produces alternating 16666/16667/16667 us deltas (median 16667).
        // Pick lastFrameIndex where frameTimes[last+1] - frameTimes[last] == 16666 < median (16667).
        val times = LongArray(120) { (it * 1_000_000L) / 60L }
        val lastIdx = (20..90).first { (times[it + 1] - times[it]) == 16_666L }
        val movIndex = VideoFrameIndex(
            frameTimesUs = times,
            durationUs = times.last() + 16_667L,
            width = 1072,
            height = 1920,
            rotationDegrees = 0,
            mimeType = "video/avc",
            maxBackwardPtsSpanUs = 50_000L,
        )
        val range = VideoExportClipRange(firstFrameIndex = 10, lastFrameIndex = lastIdx, repNumber = 1, mcvMps = 1.0)
        val outputDurationUs = computeClipOutputDurationUs(movIndex, range)
        val rebasedLastIncluded = times[lastIdx] - times[10]
        val rebasedFirstExcluded = times[lastIdx + 1] - times[10]

        assertTrue(ClipOutputWindow.shouldWriteSample(rebasedLastIncluded, outputDurationUs))
        assertFalse(ClipOutputWindow.shouldWriteSample(rebasedFirstExcluded, outputDurationUs))
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Test
    fun `summarizeExportThrowable incluye nombre y causa raiz`() {
        val root = IllegalArgumentException("endPositionUs invalid")
        val wrapped = RuntimeException("wrapper", root)
        val summary = summarizeExportThrowable(wrapped)
        assertTrue(summary.contains("RuntimeException"))
        assertTrue(summary.contains("IllegalArgumentException"))
        assertTrue(summary.contains("endPositionUs invalid"))
    }
}

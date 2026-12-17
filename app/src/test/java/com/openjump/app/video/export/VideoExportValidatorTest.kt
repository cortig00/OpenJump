package com.openjump.app.video.export

import com.openjump.app.video.VideoFrameIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VideoExportValidatorTest {

    @Test
    fun `acepta PTS normalizados con pequeno redondeo y rotacion equivalente`() {
        val source = index(
            times = longArrayOf(900_000L, 904_167L, 908_333L, 912_500L),
            duration = 916_667L,
            width = 1920,
            height = 1080,
            rotation = 90,
        )
        val output = index(
            times = longArrayOf(0L, 4_160L, 8_340L, 12_505L),
            duration = 16_600L,
            width = 1080,
            height = 1920,
            rotation = 0,
        )

        val result = VideoExportValidator.validate(source, output)

        assertEquals(4, result.frameCount)
        assertEquals(7L, result.maxPtsDriftUs)
        assertEquals(67L, result.durationDriftUs)
    }

    @Test
    fun `acepta downscale 4K proporcional al perfil 1080`() {
        val source = index(
            times = longArrayOf(0L, 33_333L, 66_667L),
            duration = 100_000L,
            width = 3840,
            height = 2160,
        )
        val output = index(
            times = longArrayOf(0L, 33_333L, 66_667L),
            duration = 100_000L,
            width = 1920,
            height = 1080,
        )

        val result = VideoExportValidator.validate(source, output)

        assertEquals(1920, result.presentationGeometry.width)
        assertEquals(1080, result.presentationGeometry.height)
    }

    @Test
    fun `rechaza frame perdido drift aspecto resolucion excesiva HDR y duracion`() {
        val source = index(longArrayOf(0L, 4_167L, 8_333L), 12_500L)

        assertThrows(IllegalArgumentException::class.java) {
            VideoExportValidator.validate(source, index(longArrayOf(0L, 4_167L), 12_500L))
        }
        assertThrows(IllegalArgumentException::class.java) {
            VideoExportValidator.validate(
                source,
                index(longArrayOf(0L, 4_167L, 9_000L), 12_500L),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            VideoExportValidator.validate(
                source,
                index(longArrayOf(0L, 4_167L, 8_333L), 12_500L, width = 1280, height = 720),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            VideoExportValidator.validate(
                source,
                index(longArrayOf(0L, 4_167L, 8_333L), 12_500L, width = 1920, height = 900),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            VideoExportValidator.validate(
                source,
                index(longArrayOf(0L, 4_167L, 8_333L), 12_500L, colorTransfer = 7),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            VideoExportValidator.validate(
                source,
                index(longArrayOf(0L, 4_167L, 8_333L), 50_000L),
            )
        }
    }

    @Test
    fun `acepta recorte de 1 a 2 frames de borde por edit-list elst pero rechaza perdida intermedia`() {
        val stepUs = 16_667L
        val sourceTimes = LongArray(60) { it * stepUs }
        val source = index(sourceTimes, duration = 60 * stepUs)

        // Trailing 2-frame elst trim -> valid
        val trailingTrim = index(LongArray(58) { it * stepUs }, duration = 58 * stepUs)
        val trailingResult = VideoExportValidator.validate(source, trailingTrim)
        assertEquals(58, trailingResult.frameCount)
        assertEquals(0L, trailingResult.maxPtsDriftUs)

        // Leading 1-frame elst trim (normalized to t=0) -> valid
        val leadingTrim = index(LongArray(59) { it * stepUs }, duration = 59 * stepUs)
        val leadingResult = VideoExportValidator.validate(source, leadingTrim)
        assertEquals(59, leadingResult.frameCount)
        assertEquals(0L, leadingResult.maxPtsDriftUs)

        // Single dropped frame in the middle -> MUST still fail PTS alignment!
        val midDropTimes = sourceTimes.filterIndexed { idx, _ -> idx != 30 }.toLongArray()
        assertThrows(IllegalArgumentException::class.java) {
            VideoExportValidator.validate(source, index(midDropTimes, duration = 60 * stepUs))
        }

        // More than 20% of frames missing -> MUST fail!
        val hugeTrim = index(LongArray(40) { it * stepUs }, duration = 40 * stepUs)
        assertThrows(IllegalArgumentException::class.java) {
            VideoExportValidator.validate(source, hugeTrim)
        }
    }

    @Test
    fun `acepta pre-roll elst de iPhone MOV 16 frames 60fps y fallback de resolucion o 1ms solo cuando procede`() {
        val step60Us = 16_667L
        val preRollCount = 16
        val playableCount = 120
        // Replicate iPhone .MOV: 16 pre-roll frames at ~33.3ms (516.7ms) followed by 60fps playable frames
        val sourceTimes = LongArray(preRollCount + playableCount) { idx ->
            if (idx < preRollCount) idx * 32_291L else 516_667L + (idx - preRollCount) * step60Us
        }
        val source = index(
            times = sourceTimes,
            duration = 516_667L + playableCount * step60Us,
            width = 3840,
            height = 2160,
            rotation = 270,
            colorTransfer = 7,
        )

        // Transformer honors elst -> outputs 120 playable 1080x1920 SDR frames with 1ms HW encoder rounding
        val roundedOutTimes = LongArray(playableCount) { idx ->
            ((idx * step60Us) / 1_000L) * 1_000L
        }
        val output1080 = index(
            times = roundedOutTimes,
            duration = playableCount * step60Us,
            width = 1080,
            height = 1920,
            rotation = 0,
        )
        val result = VideoExportValidator.validate(
            source = source,
            output = output1080,
            ptsToleranceUs = VideoExportValidator.studioPtsToleranceUs(source),
        )
        assertEquals(playableCount, result.frameCount)
        assertEquals(1080, result.presentationGeometry.width)
        assertEquals(1920, result.presentationGeometry.height)

        // Resolution fallback 1080x1920 -> 720x1280 rejected unless Transformer reported fallback
        val output720 = index(
            times = roundedOutTimes,
            duration = playableCount * step60Us,
            width = 720,
            height = 1280,
            rotation = 0,
        )
        assertThrows(IllegalArgumentException::class.java) {
            VideoExportValidator.validate(
                source = source,
                output = output720,
                ptsToleranceUs = VideoExportValidator.studioPtsToleranceUs(source),
                allowEncoderResolutionFallback = false,
            )
        }
        val fallbackResult = VideoExportValidator.validate(
            source = source,
            output = output720,
            ptsToleranceUs = VideoExportValidator.studioPtsToleranceUs(source),
            allowEncoderResolutionFallback = true,
        )
        assertEquals(720, fallbackResult.presentationGeometry.width)

        // Mid-video dropped frame STILL rejected even with studioPtsToleranceUs!
        val droppedMid = roundedOutTimes.filterIndexed { idx, _ -> idx != 60 }.toLongArray()
        assertThrows(IllegalArgumentException::class.java) {
            VideoExportValidator.validate(
                source = source,
                output = index(droppedMid, duration = playableCount * step60Us, width = 1080, height = 1920),
                ptsToleranceUs = VideoExportValidator.studioPtsToleranceUs(source),
            )
        }
    }

    @Test
    fun `acepta primer frame anclado a cero por Mp4Muxer en MOV con elst y duracion mdhd inflada`() {
        val step60Us = 16_667L
        val count = 1018
        // Exact IMG_2906-4k-hevc60.MOV pattern: firstPts=8333 µs, mdhd duration=17_540_000 µs
        val sourceTimes = LongArray(count) { idx -> 8_333L + idx * step60Us }
        val source = index(
            times = sourceTimes,
            duration = 17_540_000L,
            width = 3840,
            height = 2160,
            rotation = 90,
            colorTransfer = 7,
        )

        // Media3 Mp4Muxer anchors sample 0 to 0 while keeping samples 1..N-1 on original timestamps
        val outputTimes = LongArray(count) { idx -> if (idx == 0) 0L else sourceTimes[idx] }
        val output = index(
            times = outputTimes,
            duration = sourceTimes.last() + step60Us,
            width = 1080,
            height = 1920,
            rotation = 0,
        )

        val result = VideoExportValidator.validate(
            source = source,
            output = output,
            ptsToleranceUs = VideoExportValidator.studioPtsToleranceUs(source),
        )
        assertEquals(count, result.frameCount)
        assertEquals(0L, result.maxPtsDriftUs)

        // Dropping a frame in the middle must still be rejected
        val droppedMid = outputTimes.filterIndexed { idx, _ -> idx != 500 }.toLongArray()
        assertThrows(IllegalArgumentException::class.java) {
            VideoExportValidator.validate(
                source = source,
                output = index(droppedMid, duration = sourceTimes.last() + step60Us, width = 1080, height = 1920),
                ptsToleranceUs = VideoExportValidator.studioPtsToleranceUs(source),
            )
        }
    }

    @Test
    fun `valida un recorte contra el subrango y rechaza la salida sin recortar`() {
        val stepUs = 10_000L
        val sourceTimes = LongArray(100) { 500_000L + it * stepUs }
        val source = index(times = sourceTimes, duration = sourceTimes.last() + stepUs)
        val clipSource = source.subRange(20, 64)
        val outputTimes = LongArray(clipSource.frameCount) { it * stepUs }
        val output = index(times = outputTimes, duration = outputTimes.last() + stepUs)

        val result = VideoExportValidator.validate(
            source = clipSource,
            output = output,
            ptsToleranceUs = VideoExportValidator.studioPtsToleranceUs(clipSource),
        )
        assertEquals(45, result.frameCount)
        assertEquals(0L, result.maxPtsDriftUs)
        assertEquals(0L, result.durationDriftUs)

        // Un MP4 completo (sin recorte) no puede pasar por el recorte seleccionado.
        val fullOutput = index(
            times = LongArray(100) { it * stepUs },
            duration = 100 * stepUs,
        )
        assertThrows(IllegalArgumentException::class.java) {
            VideoExportValidator.validate(
                source = clipSource,
                output = fullOutput,
                ptsToleranceUs = VideoExportValidator.studioPtsToleranceUs(clipSource),
            )
        }
    }

    @Test
    fun `rechaza un recorte con un frame perdido en medio`() {
        val stepUs = 10_000L
        val sourceTimes = LongArray(100) { 500_000L + it * stepUs }
        val clipSource = index(times = sourceTimes, duration = sourceTimes.last() + stepUs).subRange(20, 64)
        val droppedTimes = LongArray(clipSource.frameCount) { it * stepUs }
            .filterIndexed { position, _ -> position != 20 }
            .toLongArray()

        assertThrows(IllegalArgumentException::class.java) {
            VideoExportValidator.validate(
                source = clipSource,
                output = index(times = droppedTimes, duration = droppedTimes.last() + stepUs),
            )
        }
    }

    @Test
    fun `validateClip rechaza una perdida de dos frames finales aunque la duracion coincida`() {
        val stepUs = 33_333L
        val sourceTimes = LongArray(200) { 500_000L + it * stepUs }
        val clipSource = index(times = sourceTimes, duration = sourceTimes.last() + stepUs).subRange(40, 90)
        val exact = LongArray(clipSource.frameCount) { it * stepUs }
        val exactOutput = index(times = exact, duration = exact.last() + stepUs)

        assertEquals(clipSource.frameCount, VideoExportValidator.validateClip(
            source = clipSource,
            output = exactOutput,
            expectedFrameCount = clipSource.frameCount,
        ).frameCount)

        // RED del MP4 real #9: 51 frames esperados, 49 en la salida, con la duración forzada al
        // span completo. El validador genérico tolera el hueco como pre-roll; el clip no.
        val tailLost = LongArray(clipSource.frameCount - 2) { it * stepUs }
        val forcedDurationOutput = index(times = tailLost, duration = clipSource.playbackDurationUs)
        VideoExportValidator.validate(source = clipSource, output = forcedDurationOutput)
        assertThrows(IllegalArgumentException::class.java) {
            VideoExportValidator.validateClip(
                source = clipSource,
                output = forcedDurationOutput,
                expectedFrameCount = clipSource.frameCount,
            )
        }

        // Un recorte que no arranca en el origen temporal tampoco es válido.
        val shifted = LongArray(clipSource.frameCount) { 3_000L + it * stepUs }
        assertThrows(IllegalArgumentException::class.java) {
            VideoExportValidator.validateClip(
                source = clipSource,
                output = index(times = shifted, duration = shifted.last() + stepUs),
                expectedFrameCount = clipSource.frameCount,
            )
        }
    }

    @Test
    fun `acepta primer frame anclado a cero cuando firstPtsUs supera un paso de frame`() {
        val stepUs = 16_667L
        val count = 60
        // Audio-led container where video starts at 150 ms (> medianStepUs).
        val sourceTimes = LongArray(count) { idx -> 150_000L + idx * stepUs }
        val source = index(times = sourceTimes, duration = sourceTimes.last() + stepUs)
        // Media3 MuxerWrapper shifts only sample 0 to 0 while keeping samples 1..N-1 exact.
        val outputTimes = LongArray(count) { idx -> if (idx == 0) 0L else sourceTimes[idx] }
        val output = index(times = outputTimes, duration = sourceTimes.last() + stepUs)

        val result = VideoExportValidator.validate(
            source = source,
            output = output,
            ptsToleranceUs = VideoExportValidator.studioPtsToleranceUs(source),
        )
        assertEquals(count, result.frameCount)
        assertEquals(0L, result.maxPtsDriftUs)
    }

    @Test
    fun `valida exportacion en camara lenta 0_5x y 0_25x y rechaza velocidad desajustada`() {
        val step120Us = 8_333L
        val count = 60
        val sourceTimes = LongArray(count) { it * step120Us }
        val source = index(times = sourceTimes, duration = count * step120Us)

        // 0.5x doubles every PTS and duration (120 fps -> 60 fps real-time playback).
        val slowHalfTimes = LongArray(count) { it * step120Us * 2L }
        val slowHalfOut = index(times = slowHalfTimes, duration = count * step120Us * 2L)
        val halfValidation = VideoExportValidator.validate(
            source = source,
            output = slowHalfOut,
            ptsToleranceUs = VideoExportValidator.studioPtsToleranceUs(source),
            playbackSpeed = VideoExportPlaybackSpeed.SLOW_0_5X.multiplier,
        )
        assertEquals(count, halfValidation.frameCount)
        assertEquals(0L, halfValidation.maxPtsDriftUs)
        assertEquals(0L, halfValidation.durationDriftUs)

        // 0.25x quadruples every PTS and duration (120 fps -> 30 fps real-time playback).
        val slowQuarterTimes = LongArray(count) { it * step120Us * 4L }
        val slowQuarterOut = index(times = slowQuarterTimes, duration = count * step120Us * 4L)
        val quarterValidation = VideoExportValidator.validate(
            source = source,
            output = slowQuarterOut,
            ptsToleranceUs = VideoExportValidator.studioPtsToleranceUs(source),
            playbackSpeed = VideoExportPlaybackSpeed.SLOW_0_25X.multiplier,
        )
        assertEquals(count, quarterValidation.frameCount)
        assertEquals(0L, quarterValidation.maxPtsDriftUs)
        assertEquals(0L, quarterValidation.durationDriftUs)

        // A 1x output MUST fail validation when 0.5x was requested.
        assertThrows(IllegalArgumentException::class.java) {
            VideoExportValidator.validate(
                source = source,
                output = source,
                playbackSpeed = VideoExportPlaybackSpeed.SLOW_0_5X.multiplier,
            )
        }

        // Invalid speeds must fail loudly.
        assertThrows(IllegalArgumentException::class.java) {
            VideoExportValidator.validate(source = source, output = source, playbackSpeed = 0f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            VideoExportValidator.validate(source = source, output = source, playbackSpeed = Float.NaN)
        }
    }

    @Test
    fun `validateClip y computeClipOutputDurationUs escalan exactamente en camara lenta`() {
        val stepUs = 10_000L
        val sourceTimes = LongArray(100) { 200_000L + it * stepUs }
        val fullSource = index(times = sourceTimes, duration = sourceTimes.last() + stepUs)
        val clipRange = VideoExportClipRange(firstFrameIndex = 20, lastFrameIndex = 59, repNumber = 1, mcvMps = 0.85)
        val clipSource = fullSource.subRange(clipRange.firstFrameIndex, clipRange.lastFrameIndex)

        val baseDurationUs = computeClipOutputDurationUs(fullSource, clipRange, VideoExportPlaybackSpeed.NORMAL_1X)
        assertEquals(400_000L, baseDurationUs)
        assertEquals(800_000L, computeClipOutputDurationUs(fullSource, clipRange, VideoExportPlaybackSpeed.SLOW_0_5X))
        assertEquals(1_600_000L, computeClipOutputDurationUs(fullSource, clipRange, VideoExportPlaybackSpeed.SLOW_0_25X))

        val slowClipTimes = LongArray(clipSource.frameCount) { it * stepUs * 2L }
        val slowClipOutput = index(times = slowClipTimes, duration = clipSource.frameCount * stepUs * 2L)
        val validation = VideoExportValidator.validateClip(
            source = clipSource,
            output = slowClipOutput,
            expectedFrameCount = clipRange.frameCount,
            playbackSpeed = VideoExportPlaybackSpeed.SLOW_0_5X.multiplier,
        )
        assertEquals(clipRange.frameCount, validation.frameCount)
        assertEquals(0L, validation.maxPtsDriftUs)
    }

    private fun index(
        times: LongArray,
        duration: Long,
        width: Int = 1920,
        height: Int = 1080,
        rotation: Int = 0,
        colorTransfer: Int? = null,
    ) = VideoFrameIndex(
        frameTimesUs = times,
        durationUs = duration,
        width = width,
        height = height,
        rotationDegrees = rotation,
        mimeType = "video/avc",
        colorTransfer = colorTransfer,
    )
}

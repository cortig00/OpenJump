package com.openjump.app.video

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VideoFrameIndexTest {

    private fun index(times: LongArray) = VideoFrameIndex(
        frameTimesUs = times,
        durationUs = times.lastOrNull() ?: 0L,
        width = 1920,
        height = 1080,
        rotationDegrees = 0,
        mimeType = "video/avc",
    )

    @Test
    fun `detecta 240 fps desde PTS reales`() {
        val value = index(longArrayOf(0L, 4_167L, 8_333L, 12_500L, 16_667L))
        assertEquals(240, value.detectedFps)
    }

    @Test
    fun `detecta huecos temporales aunque la mediana indique 240 fps`() {
        // Seis frames a 240 fps seguidos de un hueco de 104 ms, patrón observado
        // en la grabación HS interna del OnePlus. La métrica principal sigue
        // usando PTS, pero el archivo debe declararse no continuo.
        val value = index(longArrayOf(
            0L, 4_167L, 8_333L, 12_500L, 16_667L, 20_833L, 25_000L, 129_122L,
        ))

        assertEquals(240, value.detectedFps)
        assertEquals(1, value.temporalContinuity.gapCount)
        assertEquals(104_122L, value.temporalContinuity.largestGapUs)
        assertEquals(8_334L, value.temporalContinuity.gapThresholdUs)
    }

    @Test
    fun `elige el PTS mas cercano y desempata hacia el anterior`() {
        val value = index(longArrayOf(0L, 10_000L, 20_000L))
        assertEquals(0, value.indexOfNearest(4_999L))
        assertEquals(0, value.indexOfNearest(5_000L))
        assertEquals(1, value.indexOfNearest(5_001L))
        assertEquals(2, value.indexOfNearest(99_000L))
    }

    @Test
    fun `normaliza duracion cuando el primer PTS no es cero`() {
        val absoluteDuration = index(longArrayOf(500_000L, 533_333L, 566_667L)).copy(durationUs = 600_000L)
        val alreadyRelative = absoluteDuration.copy(durationUs = 100_000L)

        assertEquals(100_000L, absoluteDuration.playbackDurationUs)
        assertEquals(100_000L, alreadyRelative.playbackDurationUs)
    }

    @Test
    fun `subrango conserva PTS absolutos metadatos y duracion del span`() {
        val source = index(longArrayOf(900_000L, 933_333L, 966_666L, 999_999L)).copy(
            durationUs = 1_500_000L,
            nominalFrameRate = 30.0,
            metadataCaptureFrameRate = 30.0,
            averageBitrate = 8_000_000,
            colorStandard = 1,
            colorTransfer = 2,
            colorRange = 3,
            hasAudio = true,
        )

        val clip = source.subRange(1, 3)

        assertArrayEquals(longArrayOf(933_333L, 966_666L, 999_999L), clip.frameTimesUs)
        assertEquals(3, clip.frameCount)
        // span (66_666) + un paso mediano (33_333), sin normalizar los PTS a cero.
        assertEquals(99_999L, clip.playbackDurationUs)
        assertEquals(30.0, clip.nominalFrameRate ?: 0.0, 0.0)
        assertEquals(30.0, clip.metadataCaptureFrameRate ?: 0.0, 0.0)
        assertEquals(8_000_000, clip.averageBitrate)
        assertEquals(1, clip.colorStandard)
        assertEquals(2, clip.colorTransfer)
        assertEquals(3, clip.colorRange)
        assertEquals(true, clip.hasAudio)
        assertEquals(1920, clip.width)
        assertEquals("video/avc", clip.mimeType)
    }

    @Test
    fun `subrango rechaza limites fuera de rango o invertidos`() {
        val source = index(longArrayOf(0L, 10_000L, 20_000L))

        assertThrows(IllegalArgumentException::class.java) { source.subRange(-1, 1) }
        assertThrows(IllegalArgumentException::class.java) { source.subRange(0, 3) }
        assertThrows(IllegalArgumentException::class.java) { source.subRange(2, 1) }
        assertEquals(1, source.subRange(2, 2).frameCount)
    }

    @Test
    fun `normaliza orden de presentacion para B frames y rechaza PTS duplicados`() {
        assertArrayEquals(
            longArrayOf(10L, 20L, 30L),
            PresentationTimestampNormalizer.normalize(listOf(30L, 10L, 20L)),
        )
        assertThrows(IllegalArgumentException::class.java) {
            PresentationTimestampNormalizer.normalize(listOf(10L, 20L, 10L))
        }
    }

    @Test
    fun `normalizador rechaza coleccion declarada demasiado grande antes de iterarla`() {
        val oversized = object : AbstractCollection<Long>() {
            override val size: Int get() = VideoFrameSafety.MAX_FRAME_COUNT + 1
            override fun iterator(): Iterator<Long> = error("oversized collection must not be iterated")
        }
        assertThrows(IllegalArgumentException::class.java) {
            PresentationTimestampNormalizer.normalize(oversized)
        }
    }

    @Test
    fun `normalizador detiene iterables no acotados en el limite`() {
        var visited = 0
        val unbounded = Iterable {
            object : Iterator<Long> {
                override fun hasNext() = true
                override fun next(): Long = (++visited).toLong()
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            PresentationTimestampNormalizer.normalize(unbounded)
        }
        assertEquals(VideoFrameSafety.MAX_FRAME_COUNT + 1, visited)
    }

    @Test
    fun `acepta bitrate positivo y rechaza bitrate invalido`() {
        val value = index(longArrayOf(0L, 10_000L)).copy(averageBitrate = 12_000_000)
        assertEquals(12_000_000, value.averageBitrate)
        assertThrows(IllegalArgumentException::class.java) { value.copy(averageBitrate = 0) }
    }

    @Test
    fun `rechaza indices vacios duplicados o desordenados`() {
        assertThrows(IllegalArgumentException::class.java) { index(longArrayOf()) }
        assertThrows(IllegalArgumentException::class.java) { index(longArrayOf(0L, 0L)) }
        assertThrows(IllegalArgumentException::class.java) { index(longArrayOf(10L, 0L)) }
    }

    @Test
    fun `fallback devuelve el primer nivel si tiene exito sin probar los siguientes`() {
        val invoked = mutableListOf<String>()
        val result = VideoIndexerFallback.run(
            tiers = listOf(
                "platform-fd" to {
                    invoked += "platform-fd"
                    "ok"
                },
                "platform-uri" to {
                    invoked += "platform-uri"
                    "fallback-1"
                },
                "media3-uri" to {
                    invoked += "media3-uri"
                    "fallback-2"
                },
            ),
        )
        assertEquals("ok", result)
        assertEquals(listOf("platform-fd"), invoked)
    }

    @Test
    fun `fallback escala del extractor de plataforma a uri y a media3 cuando fallan los previos`() {
        val invoked = mutableListOf<String>()
        val failedTiers = mutableListOf<String>()
        val result = VideoIndexerFallback.run(
            tiers = listOf(
                "platform-fd" to {
                    invoked += "platform-fd"
                    throw java.io.IOException("fd rejected")
                },
                "platform-uri" to {
                    invoked += "platform-uri"
                    throw IllegalStateException("oem mov parser failed")
                },
                "media3-uri" to {
                    invoked += "media3-uri"
                    42
                },
            ),
            onTierFailure = { tier, _ -> failedTiers += tier },
        )
        assertEquals(42, result)
        assertEquals(listOf("platform-fd", "platform-uri", "media3-uri"), invoked)
        assertEquals(listOf("platform-fd", "platform-uri"), failedTiers)
    }

    @Test
    fun `fallback conserva el error primario y adjunta los errores de respaldo como suppressed`() {
        val primary = java.io.IOException("tier-1")
        val secondary = IllegalStateException("tier-2")
        val tertiary = IllegalArgumentException("tier-3")

        val thrown = assertThrows(java.io.IOException::class.java) {
            VideoIndexerFallback.run<Unit>(
                tiers = listOf(
                    "t1" to { throw primary },
                    "t2" to { throw secondary },
                    "t3" to { throw tertiary },
                ),
            )
        }
        assertEquals("tier-1", thrown.message)
        assertEquals(listOf(secondary, tertiary), thrown.suppressed.toList())
    }

    @Test
    fun `fallback propaga cancelacion inmediatamente sin intentar niveles posteriores`() {
        val invoked = mutableListOf<String>()
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            VideoIndexerFallback.run<Unit>(
                tiers = listOf(
                    "t1" to {
                        invoked += "t1"
                        throw java.util.concurrent.CancellationException("cancelled")
                    },
                    "t2" to {
                        invoked += "t2"
                    },
                ),
            )
        }
        assertEquals(listOf("t1"), invoked)
    }

    @Test
    fun `fallback no reintenta otro extractor cuando el video supera el limite de frames`() {
        val invoked = mutableListOf<String>()
        assertThrows(IllegalArgumentException::class.java) {
            VideoIndexerFallback.run<Unit>(
                tiers = listOf(
                    "t1" to {
                        invoked += "t1"
                        throw IllegalArgumentException(VideoIndexerFallback.MAX_FRAMES_EXCEEDED_MESSAGE)
                    },
                    "t2" to {
                        invoked += "t2"
                    },
                ),
            )
        }
        assertEquals(listOf("t1"), invoked)
    }

    @Test
    fun `normaliza rotaciones negativas o equivalentes sin aceptar angulos arbitrarios`() {
        assertEquals(0, VideoIndexerFallback.normalizeRotationDegrees(0))
        assertEquals(90, VideoIndexerFallback.normalizeRotationDegrees(90))
        assertEquals(180, VideoIndexerFallback.normalizeRotationDegrees(180))
        assertEquals(270, VideoIndexerFallback.normalizeRotationDegrees(270))
        assertEquals(270, VideoIndexerFallback.normalizeRotationDegrees(-90))
        assertEquals(0, VideoIndexerFallback.normalizeRotationDegrees(360))
        assertEquals(45, VideoIndexerFallback.normalizeRotationDegrees(45))
    }

    @Test
    fun `prefiere capa base HEVC sobre Dolby Vision cuando el contenedor expone ambas`() {
        assertEquals(
            1,
            VideoIndexerFallback.selectPreferredVideoTrackIndex(
                listOf("video/dolby-vision", "video/hevc", "application/octet-stream", "audio/mp4a-latm"),
            ),
        )
        assertEquals(
            0,
            VideoIndexerFallback.selectPreferredVideoTrackIndex(
                listOf("video/dolby-vision", "audio/mp4a-latm"),
            ),
        )
        assertEquals(
            0,
            VideoIndexerFallback.selectPreferredVideoTrackIndex(
                listOf("video/avc", "audio/mp4a-latm"),
            ),
        )
        assertEquals(
            -1,
            VideoIndexerFallback.selectPreferredVideoTrackIndex(
                listOf("audio/mp4a-latm", "application/octet-stream"),
            ),
        )
    }

    @Test
    fun `mide el span de reordenacion B sobre el orden de decode`() {
        // Orden de decode típico con B-frames: I P B B → los PTS retroceden hasta 2 pasos.
        val tracker = DecodeOrderPtsTracker()
        listOf(0L, 100_000L, 33_333L, 66_667L, 200_000L, 133_333L, 166_667L).forEach(tracker::accept)

        assertEquals(66_667L, tracker.maxBackwardSpanUs)
    }

    @Test
    fun `un video en orden de presentacion no tiene span de reordenacion`() {
        val tracker = DecodeOrderPtsTracker()
        listOf(0L, 33_333L, 66_667L, 100_000L).forEach(tracker::accept)

        assertEquals(0L, tracker.maxBackwardSpanUs)
    }

    @Test
    fun `el span de reordenacion sobrevive al subrango de un recorte`() {
        val reordered = VideoFrameIndex(
            frameTimesUs = LongArray(100) { it * 33_333L },
            durationUs = 100 * 33_333L,
            width = 1920,
            height = 1080,
            rotationDegrees = 0,
            mimeType = "video/avc",
            maxBackwardPtsSpanUs = 66_667L,
        )

        val clip = reordered.subRange(10, 60)

        assertEquals(66_667L, clip.maxBackwardPtsSpanUs)
        assertEquals(10 * 33_333L, clip.frameTimesUs.first())
    }
}

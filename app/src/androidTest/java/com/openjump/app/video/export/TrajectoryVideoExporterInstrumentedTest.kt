package com.openjump.app.video.export

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.MimeTypes
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.tracking.TrackingDiagnostics
import com.openjump.app.tracking.TrackingFrameResult
import com.openjump.app.tracking.TrackingResult
import com.openjump.app.tracking.TrackingSample
import com.openjump.app.tracking.TrackingStatus
import com.openjump.app.tracking.VideoPresentationGeometry
import com.openjump.app.video.VideoFrameIndex
import com.openjump.app.video.VideoFrameIndexer
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TrajectoryVideoExporterInstrumentedTest {

    @Test fun exportsTrueCfr30() = exportCfr(30)
    @Test fun exportsTrueCfr60WhenCodecSupportsIt() = exportCfr(60)
    @Test fun exportsTrueCfr120WhenCodecSupportsIt() = exportCfr(120)
    @Test fun exportsTrueCfr240WhenCodecSupportsIt() = exportCfr(240)

    @Test
    fun downscales4kToCompatible1080WithoutLosingFrames() {
        exportAsset("export_4k.mp4", expectedFps = 30, expectCompatibleVideo = true)
    }

    @Test
    fun exportsHlgMain10AsCompatibleH264Sdr() {
        exportAsset("export_hdr_hlg.mp4", expectedFps = 30, expectCompatibleVideo = true)
    }

    @Test
    fun keepsRotationAndAudioTrack() {
        exportAsset("export_rotated_90.mp4", expectedFps = 30)
        exportAsset("export_rotated_180.mp4", expectedFps = 30)
        exportAsset("export_rotated_270.mp4", expectedFps = 30)
        exportAsset("export_audio.mp4", expectedFps = 30, expectAudio = true)
    }

    @Test
    fun keepsMuxableAacTrackBehindUnmuxableAlacPrimary() {
        // .MOV con ALAC como audio #1 (mime que el muxer MP4 in-app no escribe, como el APAC
        // espacial de iPhone) y AAC #2 con otro tono: debe exportarse el AAC tal cual.
        exportAsset(
            assetName = "export_alac_aac.mov",
            expectedFps = 30,
            expectAudio = true,
            expectedAudioSourceMime = MimeTypes.AUDIO_AAC,
            expectedOutputAudioMimes = listOf(MimeTypes.AUDIO_AAC),
        )
    }

    @Test
    fun keepsVideoOnlyWhenOnlyAudioTrackIsNotMuxable() {
        exportAsset(
            assetName = "export_alac_only.mov",
            expectedFps = 30,
            expectedOutputAudioMimes = emptyList(),
        )
    }

    @Test
    fun preservesVariableFramePts() {
        exportAsset("export_vfr.mp4", expectedFps = null, expectVariablePts = true)
    }

    @Test
    fun normalizesNonZeroInitialPtsWithoutChangingCadence() {
        exportAsset("export_pts_offset.mp4", expectedFps = 30)
    }

    @Test
    fun drawsOnlyAccumulatedPathAndIncludesLastPoint() {
        exportAsset("export_black_path.mp4", expectedFps = 30, verifyPathPixels = true)
    }

    @Test
    fun exportsBestRepClipOnRealMp4WithoutKeyframeStart() {
        // 3 s / 90 frames 30 fps + AAC with a 0.5 s GOP: frames 40..74 start on a non-sync frame.
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val assetName = "export_clip_3s.mp4"
        val source = File(context.cacheDir, assetName)
        instrumentation.context.assets.open(assetName).use { input ->
            source.outputStream().use(input::copyTo)
        }
        var output: File? = null
        try {
            val index = VideoFrameIndexer.indexFromPath(source.absolutePath)
            assertEquals(90, index.frameCount)
            assertTrue(trackMimes(source).any { it.startsWith("audio/") })
            val selection = VideoExportRepClipSelection(
                repNumber = 2,
                startPtsUs = index.timeOf(40),
                endPtsUs = index.timeOf(74),
                mcvMps = 0.84,
            )
            val range = requireNotNull(VideoExportClipSelector.resolve(index, selection)) {
                "El recorte de la repetición no se pudo resolver"
            }
            assertTrue("El recorte debe empezar después del inicio", range.firstFrameIndex > 0)
            assertTrue("El recorte debe terminar antes del final", range.lastFrameIndex < index.frameCount - 1)
            val expectedSource = index.subRange(range.firstFrameIndex, range.lastFrameIndex)
            val timeline = TrajectoryTimeline(
                sourceIndex = index,
                results = trackingResults(index),
                anchorPtsUs = VideoExportClipSelector.clipStartPtsUs(index, range),
            )
            val latch = CountDownLatch(1)
            var failure: String? = null
            val exporter = TrajectoryVideoExporter(context)
            instrumentation.runOnMainSync {
                exporter.startWithOverlays(
                    sourceUri = Uri.fromFile(source),
                    sourceIndex = index,
                    timeline = timeline,
                    hudSpec = null,
                    exportOptions = VideoExportOptions(showLogo = false, showHud = false, showTrajectory = true),
                    logoBitmap = null,
                    clipRange = range,
                    listener = object : TrajectoryVideoExporter.Listener {
                        override fun onProgress(percent: Int?) = Unit

                        override fun onCompleted(
                            file: File,
                            result: androidx.media3.transformer.ExportResult,
                        ) {
                            output = file
                            latch.countDown()
                        }

                        override fun onCancelled() {
                            failure = "Exportación cancelada"
                            latch.countDown()
                        }

                        override fun onError(message: String, cause: Throwable?) {
                            failure = message
                            latch.countDown()
                        }
                    },
                )
            }

            assertTrue("Timeout exportando el recorte de $assetName", latch.await(90, TimeUnit.SECONDS))
            assertNull(failure, failure)
            val encoded = requireNotNull(output)
            assertTrue(encoded.length() > 0L)
            val outputIndex = VideoFrameIndexer.indexFromPath(encoded.absolutePath)
            val toleranceUs = VideoExportValidator.studioPtsToleranceUs(expectedSource)

            // Base temporal del recorte: el MP4 no puede conservar los ~1.3 s del origen.
            assertTrue(
                "La salida conserva el origen temporal: ${outputIndex.frameTimesUs.first()} µs",
                outputIndex.frameTimesUs.first() <= toleranceUs,
            )
            assertEquals("Frames del recorte", expectedSource.frameCount, outputIndex.frameCount)
            // Un clip debe contener exactamente los frames seleccionados: el validador genérico
            // toleraba 51 → 49 como si fuera pre-roll del contenedor.
            VideoExportValidator.validateClip(
                source = expectedSource,
                output = outputIndex,
                expectedFrameCount = range.frameCount,
                ptsToleranceUs = toleranceUs,
            )
            assertTrue(
                "Duración ${outputIndex.playbackDurationUs} fuera del recorte ${expectedSource.playbackDurationUs}",
                outputIndex.playbackDurationUs <= expectedSource.playbackDurationUs + 100_000L,
            )
            // El AAC del origen sobrevive al recorte y arranca junto al vídeo. Se comprueban PTS
            // crudos: la firma normalizada empezaba siempre en 0 y no demostraba nada.
            assertTrue(trackMimes(encoded).any { it.startsWith("audio/") })
            val audioPtsUs = audioRawPtsRange(encoded)
            assertTrue(
                "El AAC debe arrancar en ~0 (${audioPtsUs.first} µs)",
                abs(audioPtsUs.first) <= AAC_FRAME_US,
            )
            val clipDurationUs = expectedSource.playbackDurationUs
            assertTrue(
                "El AAC debe terminar en el recorte (${audioPtsUs.second} µs vs $clipDurationUs)",
                abs(audioPtsUs.second - clipDurationUs) <= AAC_FRAME_US * 2,
            )
        } finally {
            output?.delete()
            source.delete()
        }
    }

    @Test
    fun exportsBestRepClipOnNonZeroOriginVfrWithBFrames() {
        // Fixture VFR con PTS inicial de 500 ms, B-frames y cambio de cadencia 30 ms → 50 ms en
        // ~1.75 s, sin audio. El recorte cruza ese cambio: la ventana debe resolverse con los PTS
        // reales (nunca con un FPS fijo) y conservar exactamente los frames resueltos.
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val assetName = "export_nonzero_vfr.mp4"
        assertTrue(
            "Falta app/src/androidTest/assets/$assetName: regenéralo con tools/video-fixtures/generate-export-fixtures.sh",
            instrumentation.context.assets.list("").orEmpty().contains(assetName),
        )
        val source = File(context.cacheDir, assetName)
        instrumentation.context.assets.open(assetName).use { input ->
            source.outputStream().use(input::copyTo)
        }
        var output: File? = null
        try {
            val index = VideoFrameIndexer.indexFromPath(source.absolutePath)
            assertEquals(77, index.frameCount)
            assertTrue(
                "El fixture debe empezar después de 100 ms (${index.frameTimesUs.first()} µs)",
                index.frameTimesUs.first() > 100_000L,
            )
            assertTrue("El fixture debe traer B-frames", index.maxBackwardPtsSpanUs > 0L)
            assertTrue("El fixture no debe traer audio", trackMimes(source).none { it.startsWith("audio/") })
            val selection = VideoExportRepClipSelection(
                repNumber = 1,
                startPtsUs = index.timeOf(36),
                endPtsUs = index.timeOf(48),
                mcvMps = 0.88,
            )
            val range = requireNotNull(VideoExportClipSelector.resolve(index, selection)) {
                "El recorte de la repetición no se pudo resolver"
            }
            assertTrue("El recorte debe empezar después del inicio", range.firstFrameIndex > 0)
            assertTrue("El recorte debe terminar antes del final", range.lastFrameIndex < index.frameCount - 1)
            // El rango tiene que atravesar el cambio de cadencia del fixture, no una zona CFR.
            val stepsUs = (range.firstFrameIndex until range.lastFrameIndex)
                .map { index.frameTimesUs[it + 1] - index.frameTimesUs[it] }
                .distinct()
            assertTrue(
                "El rango no atravesó el cambio de cadencia: $stepsUs",
                30_000L in stepsUs && 50_000L in stepsUs,
            )
            val expectedSource = index.subRange(range.firstFrameIndex, range.lastFrameIndex)
            val timeline = TrajectoryTimeline(
                sourceIndex = index,
                results = trackingResults(index),
                anchorPtsUs = VideoExportClipSelector.clipStartPtsUs(index, range),
            )
            val latch = CountDownLatch(1)
            var failure: String? = null
            val exporter = TrajectoryVideoExporter(context)
            instrumentation.runOnMainSync {
                exporter.startWithOverlays(
                    sourceUri = Uri.fromFile(source),
                    sourceIndex = index,
                    timeline = timeline,
                    hudSpec = null,
                    exportOptions = VideoExportOptions(showLogo = false, showHud = false, showTrajectory = true),
                    logoBitmap = null,
                    clipRange = range,
                    listener = object : TrajectoryVideoExporter.Listener {
                        override fun onProgress(percent: Int?) = Unit

                        override fun onCompleted(
                            file: File,
                            result: androidx.media3.transformer.ExportResult,
                        ) {
                            output = file
                            latch.countDown()
                        }

                        override fun onCancelled() {
                            failure = "Exportación cancelada"
                            latch.countDown()
                        }

                        override fun onError(message: String, cause: Throwable?) {
                            failure = message
                            latch.countDown()
                        }
                    },
                )
            }

            assertTrue("Timeout exportando el recorte de $assetName", latch.await(90, TimeUnit.SECONDS))
            assertNull(failure, failure)
            val encoded = requireNotNull(output)
            assertTrue(encoded.length() > 0L)
            val outputIndex = VideoFrameIndexer.indexFromPath(encoded.absolutePath)
            val toleranceUs = VideoExportValidator.studioPtsToleranceUs(expectedSource)

            // La base temporal se normaliza a 0 aunque el origen empiece en 500 ms.
            assertTrue(
                "La salida conserva el origen temporal: ${outputIndex.frameTimesUs.first()} µs",
                abs(outputIndex.frameTimesUs.first()) <= toleranceUs,
            )
            // Exactamente los frames resueltos: en esta cadencia VFR un FPS fijo o un input
            // acotado contra el reordenamiento pierden frames y aquí no se tolera.
            VideoExportValidator.validateClip(
                source = expectedSource,
                output = outputIndex,
                expectedFrameCount = range.frameCount,
                ptsToleranceUs = toleranceUs,
            )
            assertTrue(
                "Duración ${outputIndex.playbackDurationUs} fuera del recorte ${expectedSource.playbackDurationUs}",
                outputIndex.playbackDurationUs <= expectedSource.playbackDurationUs + 100_000L,
            )
            assertTrue(
                "El recorte no debe inventar audio",
                trackMimes(encoded).none { it.startsWith("audio/") },
            )
        } finally {
            output?.delete()
            source.delete()
        }
    }

    @Test
    fun disablesBestRepClipWhenPaddingCoversTheWholeFixture() {
        // Los fixtures cortos (100 ms VFR, 200 ms con PTS inicial 500 ms) no admiten un recorte
        // con padding: el selector debe devolver null en vez de exportar el vídeo completo.
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        for (assetName in listOf("export_vfr.mp4", "export_pts_offset.mp4")) {
            val source = File(context.cacheDir, assetName)
            instrumentation.context.assets.open(assetName).use { input ->
                source.outputStream().use(input::copyTo)
            }
            try {
                val index = VideoFrameIndexer.indexFromPath(source.absolutePath)
                val selection = VideoExportRepClipSelection(
                    repNumber = 1,
                    startPtsUs = index.timeOf(1),
                    endPtsUs = index.timeOf(index.frameCount - 2),
                    mcvMps = 0.9,
                )
                assertNull(assetName, VideoExportClipSelector.resolve(index, selection))
            } finally {
                source.delete()
            }
        }
    }

    private fun exportCfr(fps: Int) {
        exportAsset("export_cfr_$fps.mp4", expectedFps = fps, requireCodecSupport = true)
    }

    private fun exportAsset(
        assetName: String,
        expectedFps: Int?,
        expectAudio: Boolean = false,
        requireCodecSupport: Boolean = false,
        verifyPathPixels: Boolean = false,
        expectVariablePts: Boolean = false,
        expectCompatibleVideo: Boolean = false,
        /** Mime del track de audio del origen que debe conservarse bit a bit. */
        expectedAudioSourceMime: String? = null,
        /** Mimes de audio esperados en la salida; `null` = los mismos tracks que el origen. */
        expectedOutputAudioMimes: List<String>? = null,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val source = File(context.cacheDir, assetName)
        instrumentation.context.assets.open(assetName).use { input ->
            source.outputStream().use(input::copyTo)
        }
        var output: File? = null
        try {
            val index = VideoFrameIndexer.indexFromPath(source.absolutePath)
            expectedFps?.let { assertEquals(it, index.detectedFps) }
            if (expectVariablePts) {
                assertTrue(index.frameTimesUs.asSequence().zipWithNext { a, b -> b - a }.distinct().count() > 1)
            }
            if (requireCodecSupport) {
                assumeTrue("Encoder exacto no anunciado para $expectedFps fps", supportsEncoding(index))
            }
            val results = trackingResults(index)
            val latch = CountDownLatch(1)
            var failure: String? = null
            val exporter = TrajectoryVideoExporter(context)

            instrumentation.runOnMainSync {
                exporter.start(
                    Uri.fromFile(source),
                    index,
                    results,
                    object : TrajectoryVideoExporter.Listener {
                        override fun onProgress(percent: Int?) = Unit
                        override fun onCompleted(
                            file: File,
                            result: androidx.media3.transformer.ExportResult,
                        ) {
                            output = file
                            latch.countDown()
                        }

                        override fun onCancelled() {
                            failure = "Exportación cancelada"
                            latch.countDown()
                        }

                        override fun onError(message: String, cause: Throwable?) {
                            failure = message
                            latch.countDown()
                        }
                    },
                )
            }

            assertTrue("Timeout exportando $assetName", latch.await(60, TimeUnit.SECONDS))
            assertNull(failure, failure)
            val encoded = requireNotNull(output)
            assertTrue(encoded.length() > 0L)
            val outputIndex = VideoFrameIndexer.indexFromPath(encoded.absolutePath)
            VideoExportValidator.validate(index, outputIndex)
            expectedFps?.let { assertEquals(it, outputIndex.detectedFps) }
            if (expectCompatibleVideo) {
                val profile = CompatibleExportProfile.from(index)
                assertEquals("video/avc", outputIndex.mimeType)
                assertTrue(
                    "La salida sigue siendo HDR",
                    outputIndex.colorTransfer !in setOf(
                        CompatibleExportProfile.COLOR_TRANSFER_ST2084,
                        CompatibleExportProfile.COLOR_TRANSFER_HLG,
                    ),
                )
                outputIndex.averageBitrate?.let { bitrate ->
                    assertTrue(
                        "Bitrate mayor al perfil compatible: $bitrate",
                        bitrate <= (profile.targetVideoBitrate * 1.25).toInt(),
                    )
                }
            }

            val sourceAudio = trackMimes(source).filter { it.startsWith("audio/") }
            val outputAudio = trackMimes(encoded).filter { it.startsWith("audio/") }
            if (expectAudio) {
                assertTrue(sourceAudio.isNotEmpty())
                val referenceOrdinal = expectedAudioSourceMime?.let { mime ->
                    sourceAudio.indexOf(mime).also { ordinal ->
                        assertTrue("Falta el audio $mime en $assetName", ordinal >= 0)
                    }
                } ?: 0
                assertEquals(audioSignature(source, referenceOrdinal), audioSignature(encoded))
            }
            assertEquals(expectedOutputAudioMimes ?: sourceAudio, outputAudio)
            if (verifyPathPixels) verifyAccumulatedPath(encoded, outputIndex)
            if (InstrumentationRegistry.getArguments().getString("preserveExport") == "true") {
                val smokeFile = File(requireNotNull(context.getExternalFilesDir(null)), "smoke_$assetName")
                encoded.copyTo(smokeFile, overwrite = true)
            }
        } finally {
            output?.delete()
            source.delete()
        }
    }

    private fun trackingResults(index: VideoFrameIndex): List<TrackingFrameResult> {
        val geometry = VideoPresentationGeometry.fromEncoded(index.width, index.height, index.rotationDegrees)
        return index.frameTimesUs.indices.map { frame ->
            val progress = frame.toDouble() / index.frameTimesUs.lastIndex.coerceAtLeast(1)
            val point = ImagePoint(
                x = 12.0 + progress * (geometry.width - 24.0),
                y = geometry.height * 0.5,
            )
            TrackingFrameResult(
                frameIndex = frame,
                result = TrackingResult(
                    sample = TrackingSample(index.timeOf(frame), point, 1.0, TrackingStatus.TRACKING),
                    region = null,
                    featurePoints = emptyList(),
                    diagnostics = TrackingDiagnostics.EMPTY,
                ),
            )
        }
    }

    private fun verifyAccumulatedPath(file: File, index: VideoFrameIndex) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            val first = requireNotNull(
                retriever.getFrameAtTime(index.timeOf(0), MediaMetadataRetriever.OPTION_CLOSEST),
            )
            val last = requireNotNull(
                retriever.getFrameAtTime(index.timeOf(index.frameCount - 1), MediaMetadataRetriever.OPTION_CLOSEST),
            )
            try {
                assertTrue("Falta el punto inicial", hasGreenNear(first, 12, 120))
                assertTrue("Se dibujó un punto futuro", !hasGreenNear(first, 308, 120))
                assertTrue("Falta el último punto", hasGreenNear(last, 308, 120))
                assertTrue("Falta la trayectoria acumulada", hasGreenNear(last, 160, 120))
            } finally {
                first.recycle()
                last.recycle()
            }
        } finally {
            retriever.release()
        }
    }

    private fun hasGreenNear(bitmap: android.graphics.Bitmap, centerX: Int, centerY: Int): Boolean {
        val left = (centerX - 18).coerceAtLeast(0)
        val right = (centerX + 18).coerceAtMost(bitmap.width - 1)
        val top = (centerY - 18).coerceAtLeast(0)
        val bottom = (centerY + 18).coerceAtMost(bitmap.height - 1)
        for (y in top..bottom) {
            for (x in left..right) {
                val color = bitmap.getPixel(x, y)
                val red = android.graphics.Color.red(color)
                val green = android.graphics.Color.green(color)
                val blue = android.graphics.Color.blue(color)
                if (green > 100 && green > red + 35 && green > blue + 20) return true
            }
        }
        return false
    }

    private fun supportsEncoding(index: VideoFrameIndex): Boolean {
        val format = MediaFormat.createVideoFormat(index.mimeType ?: "video/avc", index.width, index.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, index.averageBitrate ?: 1_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, index.detectedFps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        return MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(format) != null
    }

    private data class AudioSignature(
        val mime: String,
        val normalizedPtsUs: List<Long>,
        val payloadSha256: String,
    )

    private fun audioSignature(file: File, audioTrackOrdinal: Int = 0): AudioSignature {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val audioTracks = (0 until extractor.trackCount).filter { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")
            }
            val track = audioTracks[audioTrackOrdinal]
            val mime = requireNotNull(extractor.getTrackFormat(track).getString(MediaFormat.KEY_MIME))
            extractor.selectTrack(track)
            val buffer = ByteBuffer.allocate(1 shl 20)
            val digest = MessageDigest.getInstance("SHA-256")
            val pts = mutableListOf<Long>()
            var firstPtsUs: Long? = null
            while (true) {
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val samplePtsUs = extractor.sampleTime
                if (firstPtsUs == null) firstPtsUs = samplePtsUs
                pts += samplePtsUs - requireNotNull(firstPtsUs)
                val bytes = ByteArray(size)
                buffer.position(0)
                buffer.get(bytes)
                digest.update(bytes)
                extractor.advance()
            }
            return AudioSignature(
                mime = mime,
                normalizedPtsUs = pts,
                payloadSha256 = digest.digest().joinToString("") { "%02x".format(it) },
            )
        } finally {
            extractor.release()
        }
    }

    private companion object {
        /** One AAC packet at 44.1 kHz (1024 samples): la tolerancia real del audio del recorte. */
        const val AAC_FRAME_US = 23_220L
    }

    /** PTS crudos del primer y último paquete de audio (sin normalizar) del primer track de audio. */
    private fun audioRawPtsRange(file: File): Pair<Long, Long> {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val track = (0 until extractor.trackCount).first { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")
            }
            extractor.selectTrack(track)
            var firstPtsUs: Long? = null
            var lastPtsUs: Long? = null
            while (true) {
                if (extractor.readSampleData(ByteBuffer.allocate(1 shl 16), 0) < 0) break
                val samplePtsUs = extractor.sampleTime
                if (firstPtsUs == null) firstPtsUs = samplePtsUs
                lastPtsUs = samplePtsUs
                if (!extractor.advance()) break
            }
            return requireNotNull(firstPtsUs) to requireNotNull(lastPtsUs)
        } finally {
            extractor.release()
        }
    }

    private fun trackMimes(file: File): List<String> {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            (0 until extractor.trackCount).mapNotNull { track ->
                extractor.getTrackFormat(track).getString(MediaFormat.KEY_MIME)
            }
        } finally {
            extractor.release()
        }
    }
}

package com.openjump.app.video

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.FileDataSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.inspector.MediaExtractorCompat
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

/**
 * Índice de frames de un vídeo basado en los **presentation timestamps reales** de cada muestra.
 * No depende del FPS nominal: la medición se hará siempre sobre estos timestamps.
 */
data class VideoFrameIndex(
    /** Timestamps de presentación (µs), ordenados ascendentemente. */
    val frameTimesUs: LongArray,
    val durationUs: Long,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val mimeType: String?,
    /** FPS declarado por el track. Solo informa/sugiere; nunca sustituye a los PTS. */
    val nominalFrameRate: Double? = null,
    /** FPS de captura original expuesto por Android cuando el contenedor lo conserva. */
    val metadataCaptureFrameRate: Double? = null,
    /** Bitrate medio declarado por el track; solo informa, no obliga al encoder de exportación. */
    val averageBitrate: Int? = null,
    val colorStandard: Int? = null,
    val colorTransfer: Int? = null,
    val colorRange: Int? = null,
    val hasAudio: Boolean = false,
    /**
     * Mayor desplazamiento hacia atrás entre el orden de decodificación y el de presentación:
     * `max(highWatermark - pts)` sobre las muestras leídas en orden de decode. Es el ancho
     * máximo de una ventana de reordenación (B-frames) y, por tanto, la cota de frames que
     * deben seguir entrando al decoder después del último frame visible de un recorte.
     * Cero cuando el contenedor ya entrega los PTS en orden de presentación.
     */
    val maxBackwardPtsSpanUs: Long = 0L,
) {

    init {
        require(maxBackwardPtsSpanUs >= 0L) { "El desplazamiento de reordenación no puede ser negativo." }
        require(frameTimesUs.isNotEmpty()) { "El vídeo no contiene frames analizables." }
        require(frameTimesUs.size <= VideoFrameSafety.MAX_FRAME_COUNT) {
            "El vídeo supera el límite de frames procesables."
        }
        VideoFrameSafety.checkedArea(width, height)
        require(rotationDegrees == 0 || rotationDegrees == 90 || rotationDegrees == 180 || rotationDegrees == 270) {
            "Rotación de vídeo no compatible."
        }
        for (i in 1 until frameTimesUs.size) {
            require(frameTimesUs[i - 1] < frameTimesUs[i]) {
                "Los PTS deben estar ordenados y sin duplicados."
            }
        }
        require(nominalFrameRate == null || nominalFrameRate.isFinite() && nominalFrameRate > 0.0)
        require(metadataCaptureFrameRate == null || metadataCaptureFrameRate.isFinite() && metadataCaptureFrameRate > 0.0)
        require(averageBitrate == null || averageBitrate > 0)
    }

    val frameCount: Int get() = frameTimesUs.size

    /** Playback duration after removing a non-zero media timeline origin, when present. */
    val playbackDurationUs: Long
        get() {
            val firstPtsUs = frameTimesUs.first()
            return if (firstPtsUs > 0L && durationUs >= frameTimesUs.last()) {
                (durationUs - firstPtsUs).coerceAtLeast(0L)
            } else {
                durationUs
            }
        }

    /**
     * Continuidad observada exclusivamente en PTS. Un hueco supera dos veces la
     * mediana del delta: no invalida los cálculos (que siguen usando PTS reales),
     * pero advierte de que una grabación interna no entregó cadencia continua.
     */
    val temporalContinuity: TemporalContinuity by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (frameTimesUs.size < 2) {
            TemporalContinuity(0L, 0L, 0, 0L)
        } else {
            val deltas = deltasUs()
            val median = medianOfSorted(deltas)
            val threshold = median * 2L
            var gaps = 0
            for (d in deltas) {
                if (d > threshold) gaps++
            }
            TemporalContinuity(
                medianDeltaUs = median,
                gapThresholdUs = threshold,
                gapCount = gaps,
                largestGapUs = deltas.last(),
            )
        }
    }

    /** FPS detectado desde la mediana PTS; información, nunca fuente de la medida. */
    val detectedFps: Int
        get() {
            val median = temporalContinuity.medianDeltaUs
            if (median <= 0) return 0
            return (1_000_000.0 / median).roundToInt()
        }

    private fun deltasUs(): LongArray = LongArray(frameTimesUs.size - 1) {
        frameTimesUs[it + 1] - frameTimesUs[it]
    }.also { it.sort() }

    private fun medianOfSorted(values: LongArray): Long = if (values.size % 2 == 1) {
        values[values.size / 2]
    } else {
        (values[values.size / 2 - 1] + values[values.size / 2]) / 2
    }

    fun timeOf(index: Int): Long = frameTimesUs[index]

    /** Returns the adjacent real PTS values for an exact indexed frame. */
    fun previousPtsUs(frameIndex: Int, ptsUs: Long): Long? {
        require(frameIndex in frameTimesUs.indices && frameTimesUs[frameIndex] == ptsUs) {
            "El evento no coincide con un frame del índice PTS."
        }
        return frameTimesUs.getOrNull(frameIndex - 1)
    }

    fun nextPtsUs(frameIndex: Int, ptsUs: Long): Long? {
        require(frameIndex in frameTimesUs.indices && frameTimesUs[frameIndex] == ptsUs) {
            "El evento no coincide con un frame del índice PTS."
        }
        return frameTimesUs.getOrNull(frameIndex + 1)
    }

    /**
     * Sub-rango de frames `[firstFrameInclusive, lastFrameInclusive]` conservando los PTS
     * absolutos y los metadatos del track. La duración del contenedor se recalcula al
     * último frame del rango más un paso, de modo que [playbackDurationUs] sea el span real.
     *
     * Se usa como "fuente" acotada al validar una exportación recortada; no altera el índice
     * original ni normaliza los PTS a cero.
     */
    fun subRange(firstFrameInclusive: Int, lastFrameInclusive: Int): VideoFrameIndex {
        require(firstFrameInclusive >= 0 && firstFrameInclusive < frameCount)
        require(lastFrameInclusive in firstFrameInclusive until frameCount)
        val slice = frameTimesUs.copyOfRange(firstFrameInclusive, lastFrameInclusive + 1)
        val stepUs = if (slice.size >= 2) {
            val deltas = LongArray(slice.size - 1) { slice[it + 1] - slice[it] }.apply { sort() }
            medianOfSorted(deltas)
        } else {
            temporalContinuity.medianDeltaUs.coerceAtLeast(0L)
        }
        return copy(
            frameTimesUs = slice,
            durationUs = slice.last() + stepUs,
        )
    }

    /** Índice del frame cuyo timestamp está más cerca de [timeUs]. */
    fun indexOfNearest(timeUs: Long): Int {
        var lo = 0
        var hi = frameTimesUs.size - 1
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (frameTimesUs[mid] < timeUs) lo = mid + 1 else hi = mid
        }
        // lo es el primer índice con tiempo >= timeUs; compara con el anterior
        return when {
            lo == 0 -> 0
            timeUs - frameTimesUs[lo - 1] <= frameTimesUs[lo] - timeUs -> lo - 1
            else -> lo
        }
    }
}

/**
 * Converts extractor iteration order (which may be decode order for B-frames) into
 * presentation order. Duplicate PTS are invalid and are rejected rather than hidden.
 */
object PresentationTimestampNormalizer {
    fun normalize(rawTimestampsUs: Iterable<Long>): LongArray {
        (rawTimestampsUs as? Collection<Long>)?.let {
            require(it.size <= VideoFrameSafety.MAX_FRAME_COUNT) { "El vídeo supera el límite de frames procesables." }
        }
        val values = BoundedTimestampCollector(VideoFrameSafety.MAX_FRAME_COUNT)
        rawTimestampsUs.forEach(values::add)
        return values.sortedUnique()
    }
}

internal class BoundedTimestampCollector(private val maximumCount: Int) {
    private var values = LongArray(minOf(1024, maximumCount))
    private var size = 0

    fun add(value: Long) {
        require(size < maximumCount) { "El vídeo supera el límite de frames procesables." }
        if (size == values.size) {
            val nextSize = minOf(maximumCount, maxOf(1, values.size * 2))
            values = values.copyOf(nextSize)
        }
        values[size++] = value
    }

    fun sortedUnique(): LongArray {
        require(size > 0) { "El track de vídeo no contiene frames." }
        val sorted = values.copyOf(size)
        sorted.sort()
        for (index in 1 until sorted.size) {
            require(sorted[index - 1] < sorted[index]) { "Los PTS duplicados no son válidos." }
        }
        return sorted
    }
}

/**
 * Acumula la mayor diferencia negativa entre el PTS y el máximo ya visto mientras se leen
 * muestras en orden de decodificación. Es puro y se puede probar en JVM: el barrido del
 * contenedor lo alimenta con los PTS reales, sin reescanear ni tocar la base de datos.
 */
internal class DecodeOrderPtsTracker {
    private var highWatermarkUs = 0L

    var maxBackwardSpanUs = 0L
        private set

    fun accept(presentationTimeUs: Long) {
        require(presentationTimeUs >= 0L) { "Los PTS de reproducción no pueden ser negativos." }
        val backwardSpanUs = highWatermarkUs - presentationTimeUs
        if (backwardSpanUs > maxBackwardSpanUs) maxBackwardSpanUs = backwardSpanUs
        if (presentationTimeUs > highWatermarkUs) highWatermarkUs = presentationTimeUs
    }
}

data class TemporalContinuity(
    val medianDeltaUs: Long,
    val gapThresholdUs: Long,
    val gapCount: Int,
    val largestGapUs: Long,
) {
    val hasGaps: Boolean get() = gapCount > 0
}

/**
 * Construye un [VideoFrameIndex] leyendo los timestamps reales del track de vídeo con [MediaExtractor]
 * y respaldo progresivo (URI directa y `MediaExtractorCompat` de Media3 para contenedores `.MOV` /
 * proveedores externos con peculiaridades de OEM). Es una pasada de metadatos sin decode.
 */
object VideoFrameIndexer {

    private const val TAG = "VideoFrameIndexer"
    private const val MAX_FALLBACK_COPY_BYTES = 512L * 1024L * 1024L
    private const val COPY_BUFFER_BYTES = 64 * 1024
    private const val URI_CACHE_MAX_ENTRIES = 12

    private data class UriIndexCacheKey(
        val uri: String,
        val sizeBytes: Long,
        val lastModifiedMs: Long,
    )

    private val uriIndexCache = object : LinkedHashMap<UriIndexCacheKey, VideoFrameIndex>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<UriIndexCacheKey, VideoFrameIndex>?): Boolean =
            size > URI_CACHE_MAX_ENTRIES
    }

    private fun resolveUriCacheKey(context: Context, uri: Uri): UriIndexCacheKey? {
        if (uri.scheme == "file") {
            val file = uri.path?.let(::File)?.takeIf { it.isFile } ?: return null
            val len = file.length()
            if (len <= 0L) return null
            return UriIndexCacheKey(uri.toString(), len, file.lastModified())
        }
        return runCatching {
            val projection = arrayOf(
                android.provider.OpenableColumns.SIZE,
                android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            )
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val sizeIdx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                if (sizeIdx < 0 || cursor.isNull(sizeIdx)) return@use null
                val size = cursor.getLong(sizeIdx)
                if (size <= 0L) return@use null
                val modIdx = cursor.getColumnIndex(android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val lastMod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                UriIndexCacheKey(uri.toString(), size, lastMod)
            }
        }.getOrNull()
    }

    fun indexFromUri(
        context: Context,
        uri: Uri,
        cancellationCheck: () -> Unit = {},
    ): VideoFrameIndex {
        cancellationCheck()
        val cacheKey = resolveUriCacheKey(context, uri)
        if (cacheKey != null) {
            synchronized(uriIndexCache) { uriIndexCache[cacheKey] }?.let { return it }
        }
        val sharedPfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
        val indexed = sharedPfd.use { pfd ->
            if (pfd != null) {
                Mp4FastFrameIndexer.indexFromFd(pfd.fileDescriptor, cancellationCheck)?.let { fast ->
                    if (cacheKey != null) {
                        synchronized(uriIndexCache) { uriIndexCache[cacheKey] = fast }
                    }
                    return fast
                }
            }
            // Probe capture-rate metadata concurrently on its own file descriptor so MediaMetadataRetriever
            // never stalls container indexing (and skip waiting if MediaFormat already exposes it).
            val captureRateFuture = CompletableFuture.supplyAsync(
                {
                    val probePfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
                    if (probePfd != null) {
                        probePfd.use { readCaptureRate(cancellationCheck) { r -> r.setDataSource(it.fileDescriptor) } }
                    } else {
                        readCaptureRate(cancellationCheck) { r -> r.setDataSource(context, uri) }
                    }
                },
                Dispatchers.IO.asExecutor(),
            )
            try {
                cancellationCheck()
                val rawIndexed = VideoIndexerFallback.run(
                    tiers = listOf(
                        "platform-fd" to {
                            requireNotNull(pfd) { "No se pudo abrir el vídeo (URI inaccesible)." }
                            indexWithPlatformFd(pfd.fileDescriptor, null, cancellationCheck)
                        },
                        "platform-uri" to {
                            indexWithPlatformUri(context, uri, null, cancellationCheck)
                        },
                        "media3-uri" to {
                            indexWithMedia3Uri(context, uri, null, cancellationCheck)
                        },
                        "media3-cache-copy" to {
                            indexWithMedia3CacheCopy(context, uri, null, cancellationCheck)
                        },
                    ),
                    cancellationCheck = cancellationCheck,
                    onTierFailure = { tier, error ->
                        Log.w(TAG, "Video indexing tier '$tier' failed for uri=$uri; trying fallback.", error)
                    },
                )
                if (rawIndexed.metadataCaptureFrameRate != null) {
                    rawIndexed
                } else {
                    cancellationCheck()
                    val probeRate = runCatching { captureRateFuture.get() }.getOrNull()
                        ?.takeIf { it.isFinite() && it > 0.0 }
                    if (probeRate != null) rawIndexed.copy(metadataCaptureFrameRate = probeRate) else rawIndexed
                }
            } finally {
                if (!captureRateFuture.isDone) captureRateFuture.cancel(true)
            }
        }
        if (cacheKey != null) {
            synchronized(uriIndexCache) { uriIndexCache[cacheKey] = indexed }
        }
        return indexed
    }

    fun indexFromPath(
        path: String,
        includeCaptureRate: Boolean = true,
        cancellationCheck: () -> Unit = {},
    ): VideoFrameIndex {
        runCatching {
            FileInputStream(path).use { input ->
                Mp4FastFrameIndexer.indexFromFd(input.fd, cancellationCheck)
            }
        }.onFailure { err ->
            if (err is CancellationException) throw err
            if (err is IllegalArgumentException && err.message == VideoIndexerFallback.MAX_FRAMES_EXCEEDED_MESSAGE) throw err
        }.getOrNull()?.let { fast ->
            return if (includeCaptureRate) fast else fast.copy(metadataCaptureFrameRate = null)
        }
        val captureRate = if (includeCaptureRate) {
            readCaptureRate(cancellationCheck) { it.setDataSource(path) }
        } else {
            null
        }
        cancellationCheck()
        return VideoIndexerFallback.run(
            tiers = listOf(
                "platform-path" to {
                    indexWithPlatformPath(path, captureRate, cancellationCheck)
                },
                "media3-path" to {
                    indexWithMedia3Path(path, captureRate, cancellationCheck)
                },
            ),
            cancellationCheck = cancellationCheck,
            onTierFailure = { tier, error ->
                Log.w(TAG, "Video indexing tier '$tier' failed for path=$path; trying fallback.", error)
            },
        )
    }

    fun indexFromFd(fd: FileDescriptor, cancellationCheck: () -> Unit = {}): VideoFrameIndex {
        Mp4FastFrameIndexer.indexFromFd(fd, cancellationCheck)?.let { return it }
        val captureRate = readCaptureRate(cancellationCheck) { it.setDataSource(fd) }
        cancellationCheck()
        return VideoIndexerFallback.run(
            tiers = listOf(
                "platform-fd" to {
                    indexWithPlatformFd(fd, captureRate, cancellationCheck)
                },
                "media3-fd" to {
                    indexWithMedia3Fd(fd, captureRate, cancellationCheck)
                },
            ),
            cancellationCheck = cancellationCheck,
            onTierFailure = { tier, error ->
                Log.w(TAG, "Video indexing tier '$tier' failed for FileDescriptor; trying fallback.", error)
            },
        )
    }

    private fun indexWithPlatformFd(
        fd: FileDescriptor,
        captureRate: Double?,
        cancellationCheck: () -> Unit,
    ): VideoFrameIndex {
        val extractor = MediaExtractor()
        try {
            cancellationCheck()
            extractor.setDataSource(fd)
            return build(PlatformSampleSource(extractor), captureRate, cancellationCheck)
        } finally {
            extractor.release()
        }
    }

    private fun indexWithPlatformUri(
        context: Context,
        uri: Uri,
        captureRate: Double?,
        cancellationCheck: () -> Unit,
    ): VideoFrameIndex {
        val extractor = MediaExtractor()
        try {
            cancellationCheck()
            extractor.setDataSource(context, uri, null)
            return build(PlatformSampleSource(extractor), captureRate, cancellationCheck)
        } finally {
            extractor.release()
        }
    }

    private fun indexWithPlatformPath(
        path: String,
        captureRate: Double?,
        cancellationCheck: () -> Unit,
    ): VideoFrameIndex {
        val extractor = MediaExtractor()
        try {
            cancellationCheck()
            extractor.setDataSource(path)
            return build(PlatformSampleSource(extractor), captureRate, cancellationCheck)
        } finally {
            extractor.release()
        }
    }

    @OptIn(UnstableApi::class)
    private fun indexWithMedia3Uri(
        context: Context,
        uri: Uri,
        captureRate: Double?,
        cancellationCheck: () -> Unit,
    ): VideoFrameIndex {
        val extractor = MediaExtractorCompat(context)
        try {
            cancellationCheck()
            extractor.setDataSource(uri, 0L)
            return build(Media3SampleSource(extractor), captureRate, cancellationCheck)
        } finally {
            extractor.release()
        }
    }

    @OptIn(UnstableApi::class)
    private fun indexWithMedia3CacheCopy(
        context: Context,
        uri: Uri,
        captureRate: Double?,
        cancellationCheck: () -> Unit,
    ): VideoFrameIndex {
        val tempFile = File.createTempFile("oj_idx_", ".tmp", context.cacheDir)
        try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("No se pudo abrir el stream del vídeo (URI inaccesible).")
            stream.use { input ->
                tempFile.outputStream().use { output ->
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    var copied = 0L
                    while (true) {
                        cancellationCheck()
                        val read = input.read(buffer)
                        if (read < 0) break
                        copied += read
                        require(copied <= MAX_FALLBACK_COPY_BYTES) {
                            "El vídeo supera el límite de tamaño para indexación temporal."
                        }
                        output.write(buffer, 0, read)
                    }
                }
            }
            cancellationCheck()
            return indexWithMedia3Path(tempFile.absolutePath, captureRate, cancellationCheck)
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    @OptIn(UnstableApi::class)
    private fun indexWithMedia3Path(
        path: String,
        captureRate: Double?,
        cancellationCheck: () -> Unit,
    ): VideoFrameIndex {
        val extractor = MediaExtractorCompat(
            DefaultExtractorsFactory(),
            FileDataSource.Factory(),
        )
        try {
            cancellationCheck()
            extractor.setDataSource(Uri.fromFile(File(path)), 0L)
            return build(Media3SampleSource(extractor), captureRate, cancellationCheck)
        } finally {
            extractor.release()
        }
    }

    @OptIn(UnstableApi::class)
    private fun indexWithMedia3Fd(
        fd: FileDescriptor,
        captureRate: Double?,
        cancellationCheck: () -> Unit,
    ): VideoFrameIndex = ParcelFileDescriptor.dup(fd).use { duped ->
        val extractor = MediaExtractorCompat(
            DefaultExtractorsFactory(),
            FileDataSource.Factory(),
        )
        try {
            cancellationCheck()
            extractor.setDataSource(duped.fileDescriptor)
            build(Media3SampleSource(extractor), captureRate, cancellationCheck)
        } finally {
            extractor.release()
        }
    }

    private interface SampleSource {
        val trackCount: Int
        fun getTrackFormat(trackIndex: Int): MediaFormat
        fun selectTrack(trackIndex: Int)
        val sampleTime: Long
        fun advance(): Boolean
    }

    private class PlatformSampleSource(private val extractor: MediaExtractor) : SampleSource {
        override val trackCount: Int get() = extractor.trackCount
        override fun getTrackFormat(trackIndex: Int): MediaFormat = extractor.getTrackFormat(trackIndex)
        override fun selectTrack(trackIndex: Int) = extractor.selectTrack(trackIndex)
        override val sampleTime: Long get() = extractor.sampleTime
        override fun advance(): Boolean = extractor.advance()
    }

    @OptIn(UnstableApi::class)
    private class Media3SampleSource(private val extractor: MediaExtractorCompat) : SampleSource {
        override val trackCount: Int get() = extractor.trackCount
        override fun getTrackFormat(trackIndex: Int): MediaFormat = extractor.getTrackFormat(trackIndex)
        override fun selectTrack(trackIndex: Int) = extractor.selectTrack(trackIndex)
        override val sampleTime: Long get() = extractor.sampleTime
        override fun advance(): Boolean = extractor.advance()
    }

    private fun build(
        extractor: SampleSource,
        captureRate: Double?,
        cancellationCheck: () -> Unit,
    ): VideoFrameIndex {
        require(extractor.trackCount in 1..VideoFrameSafety.MAX_TRACK_COUNT) {
            "El vídeo supera el límite de tracks procesables."
        }
        val trackMimes = ArrayList<String?>(extractor.trackCount)
        var hasAudio = false
        for (trackIndex in 0 until extractor.trackCount) {
            cancellationCheck()
            val mime = extractor.getTrackFormat(trackIndex).getString(MediaFormat.KEY_MIME)
            trackMimes += mime
            if (mime != null && mime.startsWith("audio/")) hasAudio = true
        }
        val videoTrackIndex = VideoIndexerFallback.selectPreferredVideoTrackIndex(trackMimes)
        require(videoTrackIndex >= 0) { "El archivo no contiene un track de vídeo." }

        val format = extractor.getTrackFormat(videoTrackIndex)
        val width = if (format.containsKey(MediaFormat.KEY_WIDTH)) format.getInteger(MediaFormat.KEY_WIDTH) else 0
        val height = if (format.containsKey(MediaFormat.KEY_HEIGHT)) format.getInteger(MediaFormat.KEY_HEIGHT) else 0
        val rawRotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
        val rotation = VideoIndexerFallback.normalizeRotationDegrees(rawRotation)
        VideoFrameSafety.checkedArea(width, height)
        val mime = format.getString(MediaFormat.KEY_MIME)
        val colorStandard = format.intValueOrNull(MediaFormat.KEY_COLOR_STANDARD)
        val colorTransfer = format.intValueOrNull(MediaFormat.KEY_COLOR_TRANSFER)
        val colorRange = format.intValueOrNull(MediaFormat.KEY_COLOR_RANGE)
        val averageBitrate = if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
            runCatching { format.getInteger(MediaFormat.KEY_BIT_RATE) }.getOrNull()?.takeIf { it > 0 }
        } else {
            null
        }
        val nominalFrameRate = if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
            val value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                format.getNumber(MediaFormat.KEY_FRAME_RATE)?.toDouble()
            } else {
                runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE).toDouble() }
                    .getOrElse { runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE).toDouble() }.getOrNull() }
            }
            value?.takeIf { it.isFinite() && it > 0.0 }
        } else {
            null
        }

        val formatCaptureRate = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            format.containsKey(MediaFormat.KEY_CAPTURE_RATE)
        ) {
            format.getNumber(MediaFormat.KEY_CAPTURE_RATE)?.toDouble()?.takeIf { it.isFinite() && it > 0.0 }
        } else {
            null
        }

        extractor.selectTrack(videoTrackIndex)

        // MediaExtractor can expose decode order (for example with B-frames) and negative
        // presentation timestamps for edit-list (`elst`) pre-roll frames before playback t=0
        // (standard in iPhone 4K/HDR .MOV files). Skip pre-roll frames (`timestampUs < 0L`) so
        // the index matches playable frames presented by ExoPlayer and hardware decoders, while
        // sorting playable timestamps into presentation order and rejecting duplicates.
        val raw = BoundedTimestampCollector(VideoFrameSafety.MAX_FRAME_COUNT)
        val decodeOrderTracker = DecodeOrderPtsTracker()
        var scannedSamples = 0
        cancellationCheck()
        while (true) {
            val timestampUs = extractor.sampleTime
            if (timestampUs == -1L) break
            scannedSamples++
            if ((scannedSamples and 63) == 0) cancellationCheck()
            require(scannedSamples <= VideoFrameSafety.MAX_FRAME_COUNT) {
                VideoIndexerFallback.MAX_FRAMES_EXCEEDED_MESSAGE
            }
            if (timestampUs >= 0L) {
                raw.add(timestampUs)
                // Muestras en orden de decode: un B-frame aparece después de un PTS mayor.
                // La mayor diferencia observada acota la ventana de reordenación real del clip.
                decodeOrderTracker.accept(timestampUs)
            }
            if (!extractor.advance()) break
        }
        cancellationCheck()
        val frameTimes = raw.sortedUnique()
        cancellationCheck()

        val duration =
            if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(0L)
            } else {
                frameTimes.last()
            }

        return VideoFrameIndex(
            frameTimesUs = frameTimes,
            durationUs = duration,
            width = width,
            height = height,
            rotationDegrees = rotation,
            mimeType = mime,
            nominalFrameRate = nominalFrameRate,
            metadataCaptureFrameRate = (captureRate ?: formatCaptureRate)?.takeIf { it.isFinite() && it > 0.0 },
            averageBitrate = averageBitrate,
            colorStandard = colorStandard,
            colorTransfer = colorTransfer,
            colorRange = colorRange,
            hasAudio = hasAudio,
            maxBackwardPtsSpanUs = decodeOrderTracker.maxBackwardSpanUs,
        )
    }

    private fun readCaptureRate(
        cancellationCheck: () -> Unit,
        setDataSource: (MediaMetadataRetriever) -> Unit,
    ): Double? = try {
        cancellationCheck()
        MediaMetadataRetriever().useCompat { retriever ->
            setDataSource(retriever)
            cancellationCheck()
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toDoubleOrNull()
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private fun MediaFormat.intValueOrNull(key: String): Int? =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrNull() else null

    private inline fun <T> MediaMetadataRetriever.useCompat(block: (MediaMetadataRetriever) -> T): T =
        try {
            block(this)
        } finally {
            release()
        }
}

/**
 * Pure fallback coordinator for multi-tier video container indexing, isolated for JVM unit tests.
 */
internal object VideoIndexerFallback {
    const val MAX_FRAMES_EXCEEDED_MESSAGE = "El vídeo supera el límite de frames procesables."

    fun normalizeRotationDegrees(rawRotation: Int): Int = ((rawRotation % 360) + 360) % 360

    /**
     * Prefers a backward-compatible video track (e.g., HEVC base layer alongside Dolby Vision
     * Profile 8.4 in iPhone HDR `.MOV` clips) so devices without a Dolby Vision decoder still use
     * hardware HEVC decode. Falls back to Dolby Vision only if no other video track exists.
     */
    fun selectPreferredVideoTrackIndex(mimeTypes: List<String?>): Int {
        var dolbyVisionFallback = -1
        for ((index, rawMime) in mimeTypes.withIndex()) {
            val mime = rawMime?.trim()?.lowercase(java.util.Locale.ROOT) ?: continue
            if (!mime.startsWith("video/")) continue
            if (mime == "video/dolby-vision") {
                if (dolbyVisionFallback < 0) dolbyVisionFallback = index
            } else {
                return index
            }
        }
        return dolbyVisionFallback
    }

    fun <T> run(
        tiers: List<Pair<String, () -> T>>,
        cancellationCheck: () -> Unit = {},
        onTierFailure: (tierName: String, error: Exception) -> Unit = { _, _ -> },
    ): T {
        require(tiers.isNotEmpty()) { "At least one indexing tier is required." }
        var primaryFailure: Exception? = null
        for ((index, entry) in tiers.withIndex()) {
            val (tierName, attempt) = entry
            cancellationCheck()
            try {
                return attempt()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (isHardFrameLimitFailure(error)) {
                    if (primaryFailure != null && primaryFailure !== error) {
                        error.addSuppressed(primaryFailure)
                    }
                    throw error
                }
                if (primaryFailure == null) {
                    primaryFailure = error
                } else if (primaryFailure !== error) {
                    primaryFailure.addSuppressed(error)
                }
                if (index < tiers.lastIndex) {
                    onTierFailure(tierName, error)
                }
            }
        }
        throw checkNotNull(primaryFailure)
    }

    private fun isHardFrameLimitFailure(error: Exception): Boolean =
        error is IllegalArgumentException && error.message == MAX_FRAMES_EXCEEDED_MESSAGE
}

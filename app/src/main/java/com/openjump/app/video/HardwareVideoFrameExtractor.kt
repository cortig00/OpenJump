package com.openjump.app.video

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.inspector.frame.FrameExtractor
import com.openjump.app.tracking.VideoPresentationGeometry
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Hardware-accelerated video frame extraction powered by Media3's [FrameExtractor]
 * (`media3-inspector-frame`). Handles exact timestamps and HDR-to-SDR tone mapping natively on
 * GPU, returning `null` on any codec/IO/timeout error so callers can fall back to
 * `MediaMetadataRetriever` seamlessly.
 */
@OptIn(UnstableApi::class)
internal object HardwareVideoFrameExtractor {

    private const val FRAME_TIMEOUT_MS = 4_000L

    suspend fun extractFrame(
        context: Context,
        uri: Uri,
        ptsUs: Long,
        maxDimensionPx: Int,
        knownGeometry: VideoPresentationGeometry? = null,
    ): Bitmap? = extractFrames(
        context = context,
        uri = uri,
        ptsUsList = listOf(ptsUs),
        maxDimensionPx = maxDimensionPx,
        knownGeometry = knownGeometry,
    ).firstOrNull()

    suspend fun extractFrames(
        context: Context,
        uri: Uri,
        ptsUsList: List<Long>,
        maxDimensionPx: Int,
        knownGeometry: VideoPresentationGeometry? = null,
    ): List<Bitmap?> {
        if (ptsUsList.isEmpty() || maxDimensionPx <= 0) return emptyList()
        return withContext(Dispatchers.IO) {
            val builder = FrameExtractor.Builder(context.applicationContext, MediaItem.fromUri(uri))
                .setSeekParameters(SeekParameters.EXACT)
            if (knownGeometry != null && minOf(knownGeometry.width, knownGeometry.height) > maxDimensionPx) {
                builder.setEffects(listOf(Presentation.createForShortSide(maxDimensionPx)))
            }
            var extractor: FrameExtractor? = null
            val extracted = MutableList<Bitmap?>(ptsUsList.size) { null }
            try {
                extractor = builder.build()
                for (i in ptsUsList.indices) {
                    val positionMs = ptsUsList[i].coerceAtLeast(0L) / 1_000L
                    val frame = extractor.getFrame(positionMs).get(FRAME_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                    extracted[i] = normalizeSoftwareBitmap(frame.bitmap, maxDimensionPx)
                }
                extracted
            } catch (cancelled: CancellationException) {
                extracted.forEach { if (it != null && !it.isRecycled) it.recycle() }
                throw cancelled
            } catch (_: Throwable) {
                extracted.forEach { if (it != null && !it.isRecycled) it.recycle() }
                List(ptsUsList.size) { null }
            } finally {
                runCatching { extractor?.close() }
            }
        }
    }

    private fun normalizeSoftwareBitmap(raw: Bitmap, maxDimensionPx: Int): Bitmap {
        val software = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && raw.config == Bitmap.Config.HARDWARE) {
            val copied = raw.copy(Bitmap.Config.ARGB_8888, false)
            raw.recycle()
            copied
        } else {
            raw
        }
        val longest = maxOf(software.width, software.height)
        if (longest <= maxDimensionPx) return software
        val scale = maxDimensionPx.toFloat() / longest.toFloat()
        val dstW = (software.width * scale).roundToInt().coerceAtLeast(1)
        val dstH = (software.height * scale).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(software, dstW, dstH, true)
        if (scaled !== software) software.recycle()
        return scaled
    }
}

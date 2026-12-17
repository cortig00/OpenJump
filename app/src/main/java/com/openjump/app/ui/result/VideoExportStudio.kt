package com.openjump.app.ui.result

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.openjump.app.R
import com.openjump.app.encoder.EncoderAnalysis
import com.openjump.app.encoder.EncoderMetricKey
import com.openjump.app.encoder.EncoderSample
import com.openjump.app.encoder.MetricValidity
import com.openjump.app.encoder.ObservationKind
import com.openjump.app.settings.UnitProfile
import com.openjump.app.tracking.TrackingStatus
import com.openjump.app.tracking.TrackingVisualStyle
import com.openjump.app.tracking.VideoPresentationGeometry
import com.openjump.app.ui.Formatting
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.video.HardwareVideoFrameExtractor
import com.openjump.app.video.MediaCodecTrackingFrameSource
import com.openjump.app.video.MediaCodecYPlaneExtractor
import com.openjump.app.video.VideoFrameIndex
import com.openjump.app.video.VideoFrameIndexer
import com.openjump.app.video.export.TrajectoryTimeline
import com.openjump.app.video.export.TrajectoryVideoExporter
import com.openjump.app.video.export.formatExportFailureForUi
import com.openjump.app.video.export.VideoExportClipSelector
import com.openjump.app.video.export.VideoExportOptions
import com.openjump.app.video.export.VideoExportPlaybackSpeed
import com.openjump.app.video.export.VideoExportRepClipSelection
import com.openjump.app.video.export.VideoExportValidator
import com.openjump.app.video.export.VideoHudCanvasRenderer
import com.openjump.app.video.export.VideoHudEncoderRepSegment
import com.openjump.app.video.export.VideoHudEncoderVelocitySample
import com.openjump.app.video.export.VideoHudJumpTimeline
import com.openjump.app.video.export.VideoHudMetric
import com.openjump.app.video.export.VideoHudRepTelemetryPoint
import com.openjump.app.video.export.VideoHudSpec
import com.openjump.app.video.export.VideoOverlayCorner
import com.openjump.app.video.export.VideoTrajectoryMode
import com.openjump.app.video.export.estimatedClipStartPtsUs
import com.openjump.app.video.export.resolveVideoHudFrameState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Input bundle describing everything needed to preview & export an annotated MP4 from a result screen.
 */
internal data class VideoExportSource(
    val videoUri: String,
    val videoIndex: VideoFrameIndex? = null,
    val hudSpec: VideoHudSpec,
    val previewTimeUs: Long? = null,
    val encoderSamples: List<EncoderSample> = emptyList(),
    val suggestedFileName: String = "openjump_video.mp4",
) {
    val hasTrajectory: Boolean get() = encoderSamples.any { it.rawPixelPoint != null }
}

private enum class VideoStudioPhase {
    IDLE,
    INDEXING,
    EXPORTING,
    VALIDATING,
    READY,
    SAVING,
    SAVED,
    ERROR,
}

private data class VideoStudioExportState(
    val phase: VideoStudioPhase = VideoStudioPhase.IDLE,
    val progressPercent: Int? = null,
    val message: String? = null,
    val file: File? = null,
) {
    val isBusy: Boolean
        get() = phase == VideoStudioPhase.INDEXING ||
            phase == VideoStudioPhase.EXPORTING ||
            phase == VideoStudioPhase.VALIDATING ||
            phase == VideoStudioPhase.SAVING
}

internal data class ExtractedVideoPreviewFrame(
    val bitmap: Bitmap,
    val sourceGeometry: VideoPresentationGeometry?,
)

internal fun computePreviewTrajectoryScale(
    previewWidth: Int,
    previewHeight: Int,
    sourceGeometry: VideoPresentationGeometry?,
): Pair<Float, Float>? {
    if (previewWidth <= 0 || previewHeight <= 0 || sourceGeometry == null) return null
    if (sourceGeometry.width <= 0 || sourceGeometry.height <= 0) return null
    return (previewWidth.toFloat() / sourceGeometry.width.toFloat()) to
        (previewHeight.toFloat() / sourceGeometry.height.toFloat())
}

internal object VideoExportShareHelper {

    suspend fun shareVideoAsync(context: Context, file: File, chooserTitle: String): Boolean {
        val uri = withContext(Dispatchers.IO) {
            if (!file.isFile || file.length() == 0L) return@withContext null
            runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }.getOrNull()
        } ?: return false
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, chooserTitle, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(chooser)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    fun shareVideo(context: Context, file: File, chooserTitle: String): Boolean {
        if (!file.isFile || file.length() == 0L) return false
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, chooserTitle, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(chooser)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    suspend fun saveVideo(context: Context, sourceFile: File, destination: Uri): Boolean =
        withContext(Dispatchers.IO) {
            if (!sourceFile.isFile || sourceFile.length() == 0L) return@withContext false
            runCatching {
                context.contentResolver.openOutputStream(destination)?.use { output ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(output)
                    }
                } ?: error("OutputStream unavailable")
                true
            }.getOrDefault(false)
        }

    suspend fun isSourceReadable(
        context: Context,
        videoUriString: String,
    ): Boolean = withContext(Dispatchers.IO) {
        val uri = runCatching { Uri.parse(videoUriString) }.getOrNull() ?: return@withContext false
        if (uri.scheme == "file") {
            val path = uri.path ?: return@withContext false
            val file = File(path)
            return@withContext file.isFile && file.canRead()
        }
        val viaFd = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { true } == true
        }.getOrDefault(false)
        if (viaFd) return@withContext true
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { true } == true
        }.getOrDefault(false)
    }

    suspend fun extractPreviewFrame(
        context: Context,
        videoUriString: String,
        targetTimeUs: Long?,
        knownIndex: VideoFrameIndex? = null,
        maxDimensionPx: Int = 960,
    ): ExtractedVideoPreviewFrame? = withContext(Dispatchers.IO) {
        val uri = runCatching { Uri.parse(videoUriString) }.getOrNull() ?: return@withContext null
        val timeUs = (targetTimeUs ?: 0L).coerceAtLeast(0L)
        val knownGeometry = knownIndex?.let {
            runCatching { VideoPresentationGeometry.fromEncoded(it.width, it.height, it.rotationDegrees) }.getOrNull()
        }

        // Tier 0 (Media3 hardware FrameExtractor when source geometry is already known): fast
        // GPU-backed exact-PTS extraction with native HDR-to-SDR tone mapping.
        if (knownGeometry != null) {
            val fromHw = HardwareVideoFrameExtractor.extractFrame(
                context = context,
                uri = uri,
                ptsUs = timeUs,
                maxDimensionPx = maxDimensionPx,
                knownGeometry = knownGeometry,
            )
            if (fromHw != null) {
                return@withContext ExtractedVideoPreviewFrame(
                    bitmap = fromHw,
                    sourceGeometry = knownGeometry,
                )
            }
        }

        // Tier 1 (content:// via FileDescriptor): handles .MOV and external storage providers
        // where MediaMetadataRetriever.setDataSource(context, uri) fails on OEM devices.
        if (uri.scheme != "file") {
            val fromFd = runCatching {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    extractWithRetriever(timeUs, maxDimensionPx) { it.setDataSource(pfd.fileDescriptor) }
                }
            }.getOrNull()
            if (fromFd != null) return@withContext fromFd
        }

        // Tier 2 (direct path or context+URI MediaMetadataRetriever).
        val fromDirect = runCatching {
            if (uri.scheme == "file") {
                val path = uri.path ?: return@runCatching null
                if (!File(path).isFile) return@runCatching null
                extractWithRetriever(timeUs, maxDimensionPx) { it.setDataSource(path) }
            } else {
                extractWithRetriever(timeUs, maxDimensionPx) { it.setDataSource(context, uri) }
            }
        }.getOrNull()
        if (fromDirect != null) return@withContext fromDirect

        // Tier 3 (Media3 hardware FrameExtractor fallback when MediaMetadataRetriever fails on
        // 4K 10-bit HDR / Dolby Vision .MOV clips without a pre-built VideoFrameIndex).
        if (knownGeometry == null) {
            val fromHwFallback = HardwareVideoFrameExtractor.extractFrame(
                context = context,
                uri = uri,
                ptsUs = timeUs,
                maxDimensionPx = maxDimensionPx,
            )
            if (fromHwFallback != null) {
                return@withContext ExtractedVideoPreviewFrame(
                    bitmap = fromHwFallback,
                    sourceGeometry = null,
                )
            }
        }

        // Tier 4 (MediaCodec fallback for 4K 10-bit HDR / Dolby Vision .MOV when Stagefright
        // MediaMetadataRetriever returns null despite the source being readable and indexed).
        if (knownIndex != null && knownIndex.frameCount > 0) {
            return@withContext runCatching {
                val targetIndex = knownIndex.frameTimesUs.indexOfFirst { it >= timeUs }
                    .let { if (it < 0) 0 else it }
                    .coerceIn(0, knownIndex.frameCount - 1)
                MediaCodecTrackingFrameSource(
                    context = context,
                    uri = uri,
                    index = knownIndex,
                    maximumTrackingDimension = maxDimensionPx.coerceAtMost(960),
                ).use { source ->
                    val decoded = source.frameAt(targetIndex)
                    val preview565 = MediaCodecYPlaneExtractor.toPreviewBitmap(decoded.image, maxSide = maxDimensionPx)
                    val software = preview565.copy(Bitmap.Config.ARGB_8888, false)
                    preview565.recycle()
                    val geometry = VideoPresentationGeometry.fromEncoded(
                        knownIndex.width,
                        knownIndex.height,
                        knownIndex.rotationDegrees,
                    )
                    ExtractedVideoPreviewFrame(
                        bitmap = scaleDownIfNeeded(software, maxDimensionPx),
                        sourceGeometry = geometry,
                    )
                }
            }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        }
        null
    }

    private fun extractWithRetriever(
        timeUs: Long,
        maxDimensionPx: Int,
        configure: (MediaMetadataRetriever) -> Unit,
    ): ExtractedVideoPreviewFrame? {
        val retriever = MediaMetadataRetriever()
        return try {
            configure(retriever)
            val metaWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            val metaHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            val metaRotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val geometry = if (metaWidth != null && metaHeight != null && metaWidth > 0 && metaHeight > 0) {
                runCatching { VideoPresentationGeometry.fromEncoded(metaWidth, metaHeight, metaRotation) }.getOrNull()
            } else {
                null
            }

            val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST,
                    maxDimensionPx,
                    maxDimensionPx,
                ) ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } else {
                retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    runCatching { retriever.getFrameAtIndex(0) }.getOrNull()
                } else {
                    null
                }

            raw?.let { frame ->
                val software = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && frame.config == Bitmap.Config.HARDWARE) {
                    val copied = frame.copy(Bitmap.Config.ARGB_8888, false)
                    frame.recycle()
                    copied
                } else {
                    frame
                }
                ExtractedVideoPreviewFrame(
                    bitmap = scaleDownIfNeeded(software, maxDimensionPx),
                    sourceGeometry = geometry,
                )
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxDim) return bitmap
        val scale = maxDim.toFloat() / longest.toFloat()
        val dstW = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val dstH = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, dstW, dstH, true)
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }

    fun renderPreviewComposite(
        baseFrame: ExtractedVideoPreviewFrame,
        source: VideoExportSource,
        options: VideoExportOptions,
        logoBitmap: Bitmap?,
        previewPtsUsOverride: Long? = null,
        previewAnchorPtsUsOverride: Long? = null,
    ): Bitmap {
        val out = baseFrame.bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)

        // Draw preview trajectory path scaled accurately from authoritative video presentation geometry.
        if (options.showTrajectory && source.hasTrajectory) {
            val authoritativeGeometry = source.videoIndex?.let {
                VideoPresentationGeometry.fromEncoded(it.width, it.height, it.rotationDegrees)
            } ?: baseFrame.sourceGeometry
            drawPreviewTrajectory(
                canvas = canvas,
                previewW = out.width,
                previewH = out.height,
                source = source,
                trajectoryMode = options.trajectoryMode,
                sourceGeometry = authoritativeGeometry,
                clipStartPtsUs = previewAnchorPtsUsOverride,
                cutoffPtsUs = previewPtsUsOverride,
            )
        }

        val firstPtsUs = previewAnchorPtsUsOverride
            ?: source.videoIndex?.frameTimesUs?.firstOrNull()
            ?: source.encoderSamples.firstOrNull()?.sourcePtsUs
            ?: 0L
        val previewPtsUs = previewPtsUsOverride ?: source.previewTimeUs ?: firstPtsUs
        val relPtsUs = (previewPtsUs - firstPtsUs).coerceAtLeast(0L)
        val frameState = resolveVideoHudFrameState(source.hudSpec, relPtsUs, firstPtsUs)
        VideoHudCanvasRenderer.draw(
            canvas = canvas,
            videoWidth = out.width,
            videoHeight = out.height,
            spec = source.hudSpec,
            options = options,
            frameState = frameState,
            logoBitmap = logoBitmap,
        )
        return out
    }

    private fun drawPreviewTrajectory(
        canvas: Canvas,
        previewW: Int,
        previewH: Int,
        source: VideoExportSource,
        trajectoryMode: VideoTrajectoryMode,
        sourceGeometry: VideoPresentationGeometry?,
        clipStartPtsUs: Long? = null,
        cutoffPtsUs: Long? = null,
    ) {
        val (scaleX, scaleY) = computePreviewTrajectoryScale(previewW, previewH, sourceGeometry) ?: return
        val samples = source.encoderSamples
        val strokeScale = (min(previewW, previewH) / 720f).coerceAtLeast(0.6f)

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = 3f * strokeScale
            alpha = 215
        }
        var prevX: Float? = null
        var prevY: Float? = null
        var prevFrameIndex: Int? = null
        var lastX: Float? = null
        var lastY: Float? = null
        var lastStatus = TrackingStatus.TRACKING
        val cutoffPts = cutoffPtsUs ?: source.previewTimeUs ?: Long.MAX_VALUE
        val perRepStartPts = if (
            trajectoryMode == VideoTrajectoryMode.PER_REP && source.hudSpec.encoderReps.size >= 2
        ) {
            source.hudSpec.encoderReps.lastOrNull { it.startPtsUs <= cutoffPts }?.startPtsUs ?: Long.MIN_VALUE
        } else {
            Long.MIN_VALUE
        }
        val minStartPts = if (clipStartPtsUs != null) {
            maxOf(clipStartPtsUs, perRepStartPts)
        } else {
            perRepStartPts
        }

        for (sample in samples) {
            if (sample.sourcePtsUs < minStartPts) continue
            if (sample.sourcePtsUs > cutoffPts) break
            val pt = sample.rawPixelPoint
            val unusable = pt == null ||
                sample.trackingStatus == TrackingStatus.LOST ||
                sample.observationKind == ObservationKind.MISSING
            if (unusable) {
                prevX = null
                prevY = null
                prevFrameIndex = null
                continue
            }
            val x = pt!!.x.toFloat() * scaleX
            val y = pt.y.toFloat() * scaleY
            val continuous = prevFrameIndex != null && sample.frameIndex == prevFrameIndex + 1
            if (continuous && prevX != null && prevY != null) {
                linePaint.color = TrackingVisualStyle.colorFor(sample.trackingStatus).toInt()
                linePaint.alpha = 215
                canvas.drawLine(prevX, prevY, x, y, linePaint)
            }
            prevX = x
            prevY = y
            prevFrameIndex = sample.frameIndex
            lastX = x
            lastY = y
            lastStatus = sample.trackingStatus
        }

        if (lastX != null && lastY != null) {
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
            fill.color = TrackingVisualStyle.OUTLINE_ARGB.toInt()
            fill.alpha = 190
            canvas.drawCircle(lastX, lastY, 13f * strokeScale, fill)
            fill.color = TrackingVisualStyle.colorFor(lastStatus).toInt()
            fill.alpha = 255
            canvas.drawCircle(lastX, lastY, 9f * strokeScale, fill)
        }
    }
}

/**
 * Helper to build a Jump [VideoExportSource] from live or persisted jump results.
 */
internal fun buildJumpVideoExportSource(
    videoUri: String?,
    videoIndex: VideoFrameIndex?,
    cardData: JumpResultShareCardData,
    takeoffPtsUs: Long?,
    landingPtsUs: Long?,
    readyLabel: String,
    inFlightLabel: String,
    landedLabel: String,
    firstEventPtsUs: Long? = takeoffPtsUs,
    lastEventPtsUs: Long? = landingPtsUs ?: takeoffPtsUs,
): VideoExportSource? {
    if (videoUri.isNullOrBlank()) return null
    val previewPts = when {
        takeoffPtsUs != null && landingPtsUs != null && landingPtsUs > takeoffPtsUs ->
            takeoffPtsUs + (landingPtsUs - takeoffPtsUs) / 2L
        takeoffPtsUs != null -> takeoffPtsUs
        landingPtsUs != null -> landingPtsUs
        else -> null
    }
    return VideoExportSource(
        videoUri = videoUri,
        videoIndex = videoIndex,
        hudSpec = VideoHudSpec(
            title = cardData.protocolTitle,
            subtitle = cardData.methodLabel,
            primaryLabel = cardData.primaryLabel,
            primaryValue = cardData.primaryValue,
            secondaryMetrics = cardData.secondaryMetrics.take(3).map { VideoHudMetric(it.label, it.value) },
            estimatedPowerMetrics = cardData.estimatedPowerMetrics.take(2).map { VideoHudMetric(it.label, it.value) },
            estimatedPowerNote = cardData.estimatedPowerNote,
            athleteName = cardData.athleteName,
            dateLabel = cardData.dateLabel,
            jumpTimeline = if (takeoffPtsUs != null) {
                VideoHudJumpTimeline(
                    takeoffPtsUs = takeoffPtsUs,
                    landingPtsUs = landingPtsUs,
                    readyLabel = readyLabel,
                    inFlightLabel = inFlightLabel,
                    landedLabel = landedLabel,
                    firstEventPtsUs = firstEventPtsUs ?: takeoffPtsUs,
                    lastEventPtsUs = lastEventPtsUs ?: landingPtsUs ?: takeoffPtsUs,
                )
            } else {
                null
            },
        ),
        previewTimeUs = previewPts,
        suggestedFileName = "openjump_jump_${System.currentTimeMillis()}.mp4",
    )
}

/**
 * Helper to build an Encoder [VideoExportSource] with live per-rep progression, velocity readout,
 * and barbell trajectory overlay.
 */
internal fun buildEncoderVideoExportSource(
    videoUri: String?,
    videoIndex: VideoFrameIndex?,
    cardData: JumpResultShareCardData,
    analysis: EncoderAnalysis,
    unitSystem: UnitProfile,
    locale: Locale,
    repPrefix: String,
    peakVelocityLabel: String,
    velocityLossLabel: String,
    romLabel: String,
): VideoExportSource? {
    if (videoUri.isNullOrBlank()) return null
    val samples = analysis.samples
    val validReps = analysis.validRepetitions

    // Compute fixed velocity & position bounds across all valid repetitions so fatigue is comparable visually.
    val repSampleSliceValues = validReps.flatMap { rep ->
        val lo = rep.startSample.coerceIn(0, samples.lastIndex.coerceAtLeast(0))
        val hi = rep.endSample.coerceIn(lo, samples.lastIndex.coerceAtLeast(0))
        if (samples.isEmpty()) emptyList() else samples.subList(lo, hi + 1)
    }
    val allVelocities = repSampleSliceValues.mapNotNull { it.verticalVelocityMps?.takeIf(Double::isFinite) }
    val allPositions = repSampleSliceValues.mapNotNull { it.verticalPositionM?.takeIf(Double::isFinite) }
    val bestPeakVel = validReps.mapNotNull { it.metric(EncoderMetricKey.PEAK_VELOCITY)?.value?.takeIf(Double::isFinite) }.maxOrNull()
        ?: allVelocities.maxOrNull()?.coerceAtLeast(0.0)
        ?: 0.0
    val rawMaxVel = maxOf(allVelocities.maxOrNull() ?: 0.0, bestPeakVel, 0.25)
    val rawMinVel = if (analysis.setup.exercise.eccentricFirst) {
        minOf(allVelocities.minOrNull() ?: 0.0, -0.15)
    } else {
        // Keep the positive concentric pull prominent on Deadlift / Pull-up when the bar drops fast.
        val observedMin = minOf(allVelocities.minOrNull() ?: 0.0, -0.15)
        maxOf(observedMin, -rawMaxVel * 0.85)
    }
    val chartMaxVel = rawMaxVel * 1.12
    val chartMinVel = rawMinVel * 1.12
    val minPos = allPositions.minOrNull() ?: 0.0
    val posSpan = ((allPositions.maxOrNull() ?: 0.0) - minPos).coerceAtLeast(0.05)
    val velUnitSymbol = MeasurementFormatting.unit(MeasurementQuantity.SPEED_MPS, unitSystem).symbol
    val posUnitSymbol = MeasurementFormatting.unit(MeasurementQuantity.DISPLACEMENT_M, unitSystem).symbol
    val chartMaxVelLabel = String.format(
        locale,
        "%.2f",
        MeasurementFormatting.toDisplay(chartMaxVel, MeasurementQuantity.SPEED_MPS, unitSystem),
    )
    val chartBestPeakVelLabel = bestPeakVel.takeIf { it > 0.05 }?.let {
        String.format(
            locale,
            "%.2f",
            MeasurementFormatting.toDisplay(it, MeasurementQuantity.SPEED_MPS, unitSystem),
        )
    }
    val chartPosRangeLabel = if (allPositions.size >= 2) {
        MeasurementFormatting.format(posSpan, MeasurementQuantity.DISPLACEMENT_M, unitSystem, locale)
    } else {
        null
    }

    val repSegments = validReps.mapNotNull { rep ->
        val startSample = samples.getOrNull(rep.startSample) ?: return@mapNotNull null
        val endSample = samples.getOrNull(rep.endSample) ?: return@mapNotNull null
        val mcv = rep.metric(EncoderMetricKey.MCV)?.value
        val mcvLabel = mcv?.let {
            MeasurementFormatting.format(it, MeasurementQuantity.SPEED_MPS, unitSystem, locale)
        } ?: cardData.primaryValue
        val vlossMetric = rep.metric(EncoderMetricKey.VELOCITY_LOSS)
        val vlossLabel = if (vlossMetric != null && vlossMetric.validity != MetricValidity.INVALID && vlossMetric.value != null && validReps.size >= 2) {
            String.format(locale, "%.0f%%", -kotlin.math.abs(vlossMetric.value))
        } else {
            null
        }
        val repSecondary = buildList {
            rep.metric(EncoderMetricKey.PEAK_VELOCITY)?.value?.let { pv ->
                add(
                    VideoHudMetric(
                        label = peakVelocityLabel,
                        value = MeasurementFormatting.format(pv, MeasurementQuantity.SPEED_MPS, unitSystem, locale),
                    ),
                )
            }
            if (vlossMetric != null && vlossMetric.validity != MetricValidity.INVALID && vlossMetric.value != null && validReps.size >= 2) {
                add(
                    VideoHudMetric(
                        label = velocityLossLabel,
                        value = String.format(locale, "%.1f %%", vlossMetric.value),
                    ),
                )
            }
            rep.metric(EncoderMetricKey.ROM)?.value?.let { rom ->
                add(
                    VideoHudMetric(
                        label = romLabel,
                        value = MeasurementFormatting.format(rom, MeasurementQuantity.DISPLACEMENT_M, unitSystem, locale),
                    ),
                )
            }
        }
        val repDurationUs = (endSample.sourcePtsUs - startSample.sourcePtsUs).coerceAtLeast(1L)
        val rawRepPoints = (rep.startSample..rep.endSample).mapNotNull { idx ->
            val s = samples.getOrNull(idx) ?: return@mapNotNull null
            val v = s.verticalVelocityMps?.takeIf(Double::isFinite) ?: return@mapNotNull null
            val p = s.verticalPositionM?.takeIf(Double::isFinite)
            val progress = ((s.sourcePtsUs - startSample.sourcePtsUs).toFloat() / repDurationUs.toFloat()).coerceIn(0f, 1f)
            val normPos = if (p != null) ((p - minPos) / posSpan).toFloat().coerceIn(0f, 1f) else 0.5f
            VideoHudRepTelemetryPoint(progress = progress, velocityMps = v, normalizedPosition = normPos)
        }
        val telemetryPoints = downsampleTelemetryPoints(rawRepPoints, maxPoints = 72)

        VideoHudEncoderRepSegment(
            repNumber = rep.ordinal + 1,
            startPtsUs = startSample.sourcePtsUs,
            endPtsUs = endSample.sourcePtsUs,
            mcvLabel = mcvLabel,
            mcvMps = mcv?.takeIf { it.isFinite() && it > 0.0 },
            velocityLossLabel = vlossLabel,
            secondaryMetrics = repSecondary,
            telemetryPoints = telemetryPoints,
        )
    }

    val velocitySamples = samples.mapNotNull { sample ->
        val v = sample.verticalVelocityMps ?: return@mapNotNull null
        if (!v.isFinite()) return@mapNotNull null
        VideoHudEncoderVelocitySample(
            ptsUs = sample.sourcePtsUs,
            speedLabel = MeasurementFormatting.format(kotlin.math.abs(v), MeasurementQuantity.SPEED_MPS, unitSystem, locale),
            verticalVelocityMps = v,
        )
    }

    val previewPts = validReps.firstOrNull()?.let { firstRep ->
        if (analysis.setup.exercise.eccentricFirst) {
            val startPts = samples.getOrNull(firstRep.startSample)?.sourcePtsUs
            val endPts = samples.getOrNull(firstRep.endSample)?.sourcePtsUs
            if (startPts != null && endPts != null) startPts + ((endPts - startPts) * 0.75).toLong() else null
        } else {
            // Concentric-first lifts (Deadlift / Pull-up): preview mid-ascent instead of bar descent.
            val concStart = samples.getOrNull(firstRep.concentricPhase.startSample)?.sourcePtsUs
            val concEnd = samples.getOrNull(firstRep.concentricPhase.endSample)?.sourcePtsUs
            if (concStart != null && concEnd != null) concStart + ((concEnd - concStart) * 0.55).toLong() else null
        }
    } ?: samples.getOrNull(samples.size / 2)?.sourcePtsUs

    return VideoExportSource(
        videoUri = videoUri,
        videoIndex = videoIndex,
        hudSpec = VideoHudSpec(
            title = cardData.protocolTitle,
            subtitle = cardData.methodLabel,
            primaryLabel = cardData.primaryLabel,
            primaryValue = cardData.primaryValue,
            secondaryMetrics = cardData.secondaryMetrics.take(3).map { VideoHudMetric(it.label, it.value) },
            estimatedPowerMetrics = cardData.estimatedPowerMetrics.take(2).map { VideoHudMetric(it.label, it.value) },
            estimatedPowerNote = cardData.estimatedPowerNote,
            athleteName = cardData.athleteName,
            dateLabel = cardData.dateLabel,
            encoderReps = repSegments,
            encoderVelocitySamples = velocitySamples,
            repPrefix = repPrefix,
            totalReps = validReps.size,
            chartMaxVelMps = chartMaxVel,
            chartMinVelMps = chartMinVel,
            chartBestPeakVelMps = bestPeakVel,
            chartVelUnit = velUnitSymbol,
            chartPosUnit = posUnitSymbol,
            chartPosRangeLabel = chartPosRangeLabel,
            chartMaxVelLabel = chartMaxVelLabel,
            chartBestPeakVelLabel = chartBestPeakVelLabel,
        ),
        previewTimeUs = previewPts,
        encoderSamples = samples,
        suggestedFileName = "openjump_encoder_${System.currentTimeMillis()}.mp4",
    )
}

private fun downsampleTelemetryPoints(
    points: List<VideoHudRepTelemetryPoint>,
    maxPoints: Int,
): List<VideoHudRepTelemetryPoint> {
    if (points.size <= maxPoints || maxPoints < 2) return points
    val step = (points.size - 1).toDouble() / (maxPoints - 1).toDouble()
    return List(maxPoints) { i ->
        val index = (i * step).roundToInt().coerceIn(0, points.lastIndex)
        points[index]
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun VideoExportStudioSection(
    source: VideoExportSource,
    lightTheme: Boolean,
    onLightThemeChange: (Boolean) -> Unit,
    onBusyChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()

    var showLogo by rememberSaveable { mutableStateOf(true) }
    var logoCorner by rememberSaveable { mutableStateOf(VideoOverlayCorner.TOP_LEFT) }
    var showHud by rememberSaveable { mutableStateOf(true) }
    var hudCorner by rememberSaveable { mutableStateOf(VideoOverlayCorner.BOTTOM_LEFT) }
    var showLiveChart by rememberSaveable { mutableStateOf(true) }
    var includeEstimatedPower by rememberSaveable { mutableStateOf(true) }
    var showTrajectory by rememberSaveable { mutableStateOf(source.hasTrajectory) }
    var trajectoryMode by rememberSaveable { mutableStateOf(VideoTrajectoryMode.PER_REP) }
    var playbackSpeed by rememberSaveable { mutableStateOf(VideoExportPlaybackSpeed.NORMAL_1X) }
    var includeAthleteName by rememberSaveable { mutableStateOf(false) }
    // Scope defaults to Full; single-rep clipping is offered whenever at least one VALID rep has
    // a usable MCV and shortens the video. When enabled, defaults to the best MCV rep and lets
    // the user pick any eligible repetition in the set.
    var repClipEnabled by rememberSaveable { mutableStateOf(false) }
    var selectedClipRepNumber by rememberSaveable { mutableStateOf<Int?>(null) }
    val repSegmentsByNumber = remember(source) {
        source.hudSpec.encoderReps.associateBy { it.repNumber }
    }
    var cachedVideoIndex by remember(source.videoUri, source.videoIndex) {
        mutableStateOf(source.videoIndex)
    }
    val trackedSampleBounds = remember(source.encoderSamples) {
        if (source.encoderSamples.isEmpty()) {
            null
        } else {
            source.encoderSamples.minOf { it.frameIndex } to source.encoderSamples.maxOf { it.frameIndex }
        }
    }
    val analyzedSetClipRange = remember(cachedVideoIndex, trackedSampleBounds) {
        val idx = cachedVideoIndex ?: return@remember null
        val (firstFrame, lastFrame) = trackedSampleBounds ?: return@remember null
        VideoExportClipSelector.resolveTrackedRange(idx, firstFrame, lastFrame)
    }
    val eligibleRepClips = remember(source) {
        val allCandidates = source.hudSpec.encoderReps
            .sortedBy { it.repNumber }
            .mapNotNull { rep ->
                val mcv = rep.mcvMps?.takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
                VideoExportRepClipSelection(
                    repNumber = rep.repNumber,
                    startPtsUs = rep.startPtsUs,
                    endPtsUs = rep.endPtsUs,
                    mcvMps = mcv,
                )
            }
        val knownIndex = source.videoIndex
        if (knownIndex != null) {
            allCandidates.filter { VideoExportClipSelector.resolve(knownIndex, it) != null }
        } else {
            allCandidates
        }
    }
    val bestRepClip = remember(eligibleRepClips) {
        VideoExportClipSelector.bestRep(eligibleRepClips)
    }
    val repClipAvailable = eligibleRepClips.isNotEmpty() && bestRepClip != null
    val repClipSelection = if (repClipEnabled && repClipAvailable) {
        eligibleRepClips.firstOrNull { it.repNumber == selectedClipRepNumber } ?: bestRepClip
    } else {
        null
    }
    val jumpClipBounds = remember(source.hudSpec.jumpTimeline) {
        val jt = source.hudSpec.jumpTimeline ?: return@remember null
        val lo = jt.firstEventPtsUs ?: jt.takeoffPtsUs ?: return@remember null
        val hi = jt.lastEventPtsUs ?: jt.landingPtsUs ?: lo
        minOf(lo, hi) to maxOf(lo, hi)
    }
    val jumpClipRange = remember(cachedVideoIndex, jumpClipBounds) {
        val idx = cachedVideoIndex ?: return@remember null
        val (lo, hi) = jumpClipBounds ?: return@remember null
        VideoExportClipSelector.resolveJumpClip(idx, lo, hi)
    }
    val jumpClipAvailable = !repClipAvailable && jumpClipBounds != null &&
        (cachedVideoIndex == null || jumpClipRange != null)
    var jumpClipEnabled by rememberSaveable(source.videoUri) { mutableStateOf(true) }
    val activeJumpClipEnabled = jumpClipEnabled && jumpClipAvailable

    val previewPtsUs = repClipSelection?.let { (it.startPtsUs + it.endPtsUs) / 2 } ?: source.previewTimeUs
    val previewAnchorPtsUs = repClipSelection?.estimatedClipStartPtsUs()
        ?: if (activeJumpClipEnabled) {
            jumpClipRange?.let { range ->
                cachedVideoIndex?.let { VideoExportClipSelector.clipStartPtsUs(it, range) }
            } ?: jumpClipBounds?.let { (lo, _) ->
                (lo - VideoExportClipSelector.JUMP_PRE_ROLL_US).coerceAtLeast(0L)
            }
        } else {
            analyzedSetClipRange?.let { range ->
                cachedVideoIndex?.let { VideoExportClipSelector.clipStartPtsUs(it, range) }
            } ?: source.encoderSamples.firstOrNull()?.takeIf { it.frameIndex > 0 }?.sourcePtsUs
        }
    val isTrimmedSet = analyzedSetClipRange != null ||
        (trackedSampleBounds != null && trackedSampleBounds.first > 0)

    val options = VideoExportOptions(
        showLogo = showLogo,
        logoCorner = logoCorner,
        showHud = showHud,
        hudCorner = hudCorner,
        showTrajectory = showTrajectory && source.hasTrajectory,
        trajectoryMode = trajectoryMode,
        showLiveChart = showLiveChart && showHud && source.hudSpec.hasLiveTelemetryChart,
        includeEstimatedPower = includeEstimatedPower && showHud && source.hudSpec.hasEstimatedPower,
        includeAthleteName = includeAthleteName,
        lightTheme = lightTheme,
        repClipSelection = repClipSelection,
        clipJumpToEvents = activeJumpClipEnabled,
        playbackSpeed = playbackSpeed,
    )
    val hasAnyLayer = options.showLogo || options.showHud || (options.showTrajectory && source.hasTrajectory)

    var exportState by remember { mutableStateOf(VideoStudioExportState()) }
    LaunchedEffect(exportState.isBusy) {
        onBusyChange(exportState.isBusy)
    }

    val exporter = remember(context) { TrajectoryVideoExporter(context) }
    var activeExportJob by remember { mutableStateOf<Job?>(null) }
    val logoBitmap by androidx.compose.runtime.produceState<Bitmap?>(initialValue = null, key1 = context) {
        value = withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeResource(context.resources, R.drawable.ic_openjump_logo) }.getOrNull()
        }
    }
    var baseFrame by remember(source.videoUri) { mutableStateOf<ExtractedVideoPreviewFrame?>(null) }
    // PTS the current base frame was decoded for. Kept across scope toggles so the decoded bitmap is
    // reused instead of leaking when the preview time changes, and so a frame for another time is
    // never used as the template of the current preview.
    var baseFramePtsUs by remember(source.videoUri) { mutableStateOf<Long?>(null) }
    var loadingFrame by remember(source.videoUri) { mutableStateOf(true) }
    var frameUnavailable by remember(source.videoUri) { mutableStateOf(false) }
    var sourceUnavailable by remember(source.videoUri) { mutableStateOf(false) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(source.videoUri, previewPtsUs) {
        loadingFrame = true
        frameUnavailable = false
        val extracted = VideoExportShareHelper.extractPreviewFrame(
            context = context,
            videoUriString = source.videoUri,
            targetTimeUs = previewPtsUs,
            knownIndex = cachedVideoIndex,
        )
        if (extracted != null) {
            sourceUnavailable = false
            baseFrame = extracted
            baseFramePtsUs = previewPtsUs
            frameUnavailable = false
        } else {
            val readable = VideoExportShareHelper.isSourceReadable(context, source.videoUri)
            baseFrame = null
            baseFramePtsUs = null
            sourceUnavailable = !readable
            frameUnavailable = true
        }
        loadingFrame = false
    }

    // Playback speed does not affect the static preview composite, so normalize it out of the key.
    val previewRenderOptions = remember(options) {
        options.copy(playbackSpeed = VideoExportPlaybackSpeed.NORMAL_1X)
    }
    LaunchedEffect(baseFrame, baseFramePtsUs, previewRenderOptions, logoBitmap, source) {
        val frame = baseFrame?.takeIf { baseFramePtsUs == previewPtsUs } ?: return@LaunchedEffect
        val rendered = withContext(Dispatchers.Default) {
            runCatching {
                VideoExportShareHelper.renderPreviewComposite(
                    baseFrame = frame,
                    source = source,
                    options = previewRenderOptions,
                    logoBitmap = logoBitmap,
                    previewPtsUsOverride = previewPtsUs,
                    previewAnchorPtsUsOverride = previewAnchorPtsUs,
                )
            }.getOrNull()
        }
        previewBitmap = rendered
    }

    // If options change after an export completed, let the user re-export seamlessly.
    LaunchedEffect(options) {
        if (exportState.phase in setOf(VideoStudioPhase.READY, VideoStudioPhase.SAVED)) {
            exportState = VideoStudioExportState()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activeExportJob?.cancel()
            activeExportJob = null
            exporter.cancel(notifyListener = false)
            onBusyChange(false)
            // Let Android's NativeAllocationRegistry/GC reclaim Compose-bound and worker-shared
            // bitmaps safely instead of calling recycle() while RenderThread or Dispatchers.Default
            // may still draw from them.
            previewBitmap = null
            baseFrame = null
        }
    }

    val shareTitle = stringResource(R.string.video_export_share_title)
    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("video/mp4"),
    ) { destination ->
        val readyFile = exportState.file ?: return@rememberLauncherForActivityResult
        if (destination == null) return@rememberLauncherForActivityResult
        exportState = exportState.copy(phase = VideoStudioPhase.SAVING)
        scope.launch {
            val saved = VideoExportShareHelper.saveVideo(context, readyFile, destination)
            exportState = if (saved) {
                exportState.copy(
                    phase = VideoStudioPhase.SAVED,
                    message = resources.getString(R.string.video_export_saved_ok),
                )
            } else {
                exportState.copy(
                    phase = VideoStudioPhase.READY,
                    message = resources.getString(R.string.video_export_save_error),
                )
            }
        }
    }

    fun cancelActiveExport() {
        activeExportJob?.cancel()
        activeExportJob = null
        if (exporter.isExporting) {
            exporter.cancel(notifyListener = true)
        } else if (exportState.isBusy) {
            exportState = VideoStudioExportState(
                phase = VideoStudioPhase.IDLE,
                message = resources.getString(R.string.selector_export_cancelled),
            )
        }
    }

    fun startExport() {
        if (exportState.isBusy || !hasAnyLayer) return
        activeExportJob?.cancel()
        val staleExportFile = exportState.file
        exportState = VideoStudioExportState(
            phase = VideoStudioPhase.INDEXING,
            progressPercent = null,
            message = resources.getString(R.string.selector_preparing_encoder),
        )
        activeExportJob = scope.launch {
            if (staleExportFile != null) {
                withContext(Dispatchers.IO) { runCatching { staleExportFile.delete() } }
            }
            val uri = runCatching { Uri.parse(source.videoUri) }.getOrNull()
            if (uri == null) {
                exportState = VideoStudioExportState(
                    phase = VideoStudioPhase.ERROR,
                    message = resources.getString(R.string.video_export_unavailable),
                )
                return@launch
            }
            var indexError: Throwable? = null
            val index = cachedVideoIndex ?: runCatching {
                withContext(Dispatchers.IO) {
                    val jobCtx = coroutineContext
                    VideoFrameIndexer.indexFromUri(context, uri) { jobCtx.ensureActive() }
                }
            }.onFailure {
                if (it is CancellationException) throw it
                indexError = it
                android.util.Log.w("OpenJumpExport", "Video studio indexing failed", it)
            }
                .getOrNull()
                ?.also { cachedVideoIndex = it }

            if (index == null) {
                val stillReadable = VideoExportShareHelper.isSourceReadable(context, source.videoUri)
                sourceUnavailable = !stillReadable
                val baseMsg = resources.getString(
                    if (stillReadable) R.string.selector_export_start_error else R.string.video_export_unavailable,
                )
                exportState = VideoStudioExportState(
                    phase = VideoStudioPhase.ERROR,
                    message = formatExportFailureForUi(context, baseMsg, indexError),
                )
                return@launch
            }

            val clipSelection = options.repClipSelection
            val clipRange = when {
                clipSelection != null -> VideoExportClipSelector.resolve(index, clipSelection)
                options.clipJumpToEvents && jumpClipBounds != null ->
                    VideoExportClipSelector.resolveJumpClip(index, jumpClipBounds.first, jumpClipBounds.second)
                else -> trackedSampleBounds?.let { (firstFrame, lastFrame) ->
                    VideoExportClipSelector.resolveTrackedRange(index, firstFrame, lastFrame)
                }
            }
            if (clipSelection != null && clipRange == null) {
                // Selected scope cannot be represented on this video/index: fail loudly instead of
                // silently shipping a full-length export with a different scope than shown.
                exportState = VideoStudioExportState(
                    phase = VideoStudioPhase.ERROR,
                    message = resources.getString(R.string.video_export_range_unavailable),
                )
                return@launch
            }

            val timeline = if (options.showTrajectory && source.hasTrajectory) {
                TrajectoryTimeline.fromEncoderSamples(
                    sourceIndex = index,
                    encoderSamples = source.encoderSamples,
                    anchorPtsUs = clipRange?.let { VideoExportClipSelector.clipStartPtsUs(index, it) } ?: 0L,
                )
            } else {
                null
            }

            exportState = VideoStudioExportState(
                phase = VideoStudioPhase.EXPORTING,
                progressPercent = 0,
                message = resources.getString(R.string.selector_encoding_progress, 0),
            )
            try {
                exporter.startWithOverlays(
                    sourceUri = uri,
                    sourceIndex = index,
                    timeline = timeline,
                    hudSpec = source.hudSpec,
                    exportOptions = options,
                    logoBitmap = logoBitmap,
                    clipRange = clipRange,
                    listener = object : TrajectoryVideoExporter.Listener {
                        override fun onProgress(percent: Int?) {
                            exportState = VideoStudioExportState(
                                phase = VideoStudioPhase.EXPORTING,
                                progressPercent = percent,
                                message = percent?.let {
                                    resources.getString(R.string.selector_encoding_progress, it)
                                } ?: resources.getString(R.string.selector_encoding),
                            )
                        }

                        @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
                        override fun onCompleted(file: File, result: androidx.media3.transformer.ExportResult) {
                            exportState = VideoStudioExportState(
                                phase = VideoStudioPhase.VALIDATING,
                                progressPercent = 100,
                                message = resources.getString(R.string.selector_export_validating),
                            )
                            activeExportJob = scope.launch {
                                try {
                                    val (validation, sizeMb) = withContext(Dispatchers.IO) {
                                        val jobCtx = coroutineContext
                                        val outIndex = VideoFrameIndexer.indexFromPath(
                                            file.absolutePath,
                                            includeCaptureRate = false,
                                        ) {
                                            jobCtx.ensureActive()
                                        }
                                        val expectedSource = clipRange?.let {
                                            index.subRange(it.firstFrameIndex, it.lastFrameIndex)
                                        } ?: index
                                        val toleranceUs = VideoExportValidator.studioPtsToleranceUs(expectedSource)
                                        // A clip must keep exactly the selected frames; the generic
                                        // validator would forgive a 2-frame tail loss as pre-roll.
                                        val validated = if (clipRange != null) {
                                            VideoExportValidator.validateClip(
                                                source = expectedSource,
                                                output = outIndex,
                                                expectedFrameCount = clipRange.frameCount,
                                                ptsToleranceUs = toleranceUs,
                                                allowEncoderResolutionFallback = exporter.lastExportUsedResolutionFallback,
                                                allowHdrFallback = exporter.lastExportUsedHdrFallback,
                                                playbackSpeed = options.playbackSpeed.multiplier,
                                            )
                                        } else {
                                            VideoExportValidator.validate(
                                                source = expectedSource,
                                                output = outIndex,
                                                ptsToleranceUs = toleranceUs,
                                                allowEncoderResolutionFallback = exporter.lastExportUsedResolutionFallback,
                                                allowHdrFallback = exporter.lastExportUsedHdrFallback,
                                                playbackSpeed = options.playbackSpeed.multiplier,
                                            )
                                        }
                                        validated to (file.length().toDouble() / (1024.0 * 1024.0))
                                    }
                                    exportState = VideoStudioExportState(
                                        phase = VideoStudioPhase.READY,
                                        file = file,
                                        message = resources.getString(
                                            R.string.selector_export_verified,
                                            validation.presentationGeometry.width,
                                            validation.presentationGeometry.height,
                                            validation.detectedFps,
                                            sizeMb,
                                        ),
                                    )
                                } catch (_: CancellationException) {
                                    withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                                        runCatching { file.delete() }
                                    }
                                } catch (error: Exception) {
                                    android.util.Log.w("OpenJumpExport", "Video studio export validation failed: ${error.message}")
                                    withContext(Dispatchers.IO) { runCatching { file.delete() } }
                                    exportState = VideoStudioExportState(
                                        phase = VideoStudioPhase.ERROR,
                                        message = formatExportFailureForUi(
                                            context,
                                            resources.getString(R.string.selector_export_invalid_copy),
                                            error,
                                        ),
                                    )
                                }
                            }
                        }

                        override fun onCancelled() {
                            exportState = VideoStudioExportState(
                                phase = VideoStudioPhase.IDLE,
                                message = resources.getString(R.string.selector_export_cancelled),
                            )
                        }

                        override fun onError(message: String, cause: Throwable?) {
                            exportState = VideoStudioExportState(
                                phase = VideoStudioPhase.ERROR,
                                message = formatExportFailureForUi(
                                    context,
                                    resources.getString(R.string.selector_export_start_error),
                                    cause,
                                ),
                            )
                        }
                    },
                )
            } catch (error: Exception) {
                android.util.Log.e("OpenJumpExport", "Video studio export failed to start", error)
                exportState = VideoStudioExportState(
                    phase = VideoStudioPhase.ERROR,
                    message = formatExportFailureForUi(
                        context,
                        resources.getString(R.string.selector_export_start_error),
                        error,
                    ),
                )
            }
        }
    }

    // 1. Live video overlay preview
    val previewBmp = previewBitmap
    val frameAspect = if (previewBmp != null && previewBmp.height > 0) {
        (previewBmp.width.toFloat() / previewBmp.height.toFloat()).coerceIn(0.45f, 2.2f)
    } else {
        9f / 16f
    }

    val verticalPreviewHeight = (LocalConfiguration.current.screenHeightDp * 0.48f).dp.coerceIn(280.dp, 420.dp)
    val previewModifier = if (frameAspect >= 1f) {
        Modifier
            .fillMaxWidth()
            .aspectRatio(frameAspect)
            .testTag("video-studio-preview")
    } else {
        Modifier
            .height(verticalPreviewHeight)
            .aspectRatio(frameAspect, matchHeightConstraintsFirst = true)
            .testTag("video-studio-preview")
    }

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = previewModifier,
            shape = ShapeTokens.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                if (previewBmp != null && !previewBmp.isRecycled) {
                    val imageBitmap = remember(previewBmp) { previewBmp.asImageBitmap() }
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = stringResource(R.string.video_export_preview_cd),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(ShapeTokens.large),
                    )
                } else if (sourceUnavailable) {
                    Text(
                        text = stringResource(R.string.video_export_unavailable),
                        style = OpenJumpTypes.Secondary,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(Spacing.md),
                    )
                } else if (frameUnavailable) {
                    Text(
                        text = stringResource(R.string.video_export_unavailable),
                        style = OpenJumpTypes.Secondary,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(Spacing.md),
                    )
                }
                if (loadingFrame) {
                    Box(
                        modifier = Modifier
                            .clip(ShapeTokens.full)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f))
                            .padding(Spacing.sm),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                }
            }
        }
    }

    // 2. Unified overlay toggles, theme & corner pickers card
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column {
            ShareStudioThemeRow(
                lightTheme = lightTheme,
                enabled = !exportState.isBusy,
                onLightThemeChange = onLightThemeChange,
                tagPrefix = "video-studio-theme",
            )
            ShareStudioDivider()
            ShareStudioSwitchRow(
                label = stringResource(R.string.video_export_show_logo),
                checked = showLogo,
                enabled = !exportState.isBusy,
                onCheckedChange = { showLogo = it },
                modifier = Modifier.testTag("video-studio-toggle-logo"),
            )
            if (showLogo) {
                OverlayCornerPickerRow(
                    label = stringResource(R.string.video_export_logo_position),
                    selected = logoCorner,
                    enabled = !exportState.isBusy,
                    onSelect = { logoCorner = it },
                    tagPrefix = "video-studio-logo",
                )
            }
            ShareStudioDivider()
            ShareStudioSwitchRow(
                label = stringResource(R.string.video_export_show_hud),
                checked = showHud,
                enabled = !exportState.isBusy,
                onCheckedChange = { showHud = it },
                modifier = Modifier.testTag("video-studio-toggle-hud"),
            )
            if (showHud) {
                OverlayCornerPickerRow(
                    label = stringResource(R.string.video_export_hud_position),
                    selected = hudCorner,
                    enabled = !exportState.isBusy,
                    onSelect = { hudCorner = it },
                    tagPrefix = "video-studio-hud",
                )
                if (source.hudSpec.hasLiveTelemetryChart) {
                    ShareStudioDivider()
                    ShareStudioSwitchRow(
                        label = stringResource(R.string.video_export_show_live_chart),
                        checked = showLiveChart,
                        enabled = !exportState.isBusy,
                        onCheckedChange = { showLiveChart = it },
                        modifier = Modifier.testTag("video-studio-toggle-live-chart"),
                    )
                }
                if (source.hudSpec.hasEstimatedPower) {
                    ShareStudioDivider()
                    ShareStudioSwitchRow(
                        label = stringResource(R.string.share_studio_include_estimated_power),
                        checked = includeEstimatedPower,
                        enabled = !exportState.isBusy,
                        onCheckedChange = { includeEstimatedPower = it },
                        modifier = Modifier.testTag("video-studio-toggle-estimated-power"),
                    )
                }
            }
            if (source.hasTrajectory) {
                ShareStudioDivider()
                ShareStudioSwitchRow(
                    label = stringResource(R.string.video_export_show_trajectory),
                    checked = showTrajectory,
                    enabled = !exportState.isBusy,
                    onCheckedChange = { showTrajectory = it },
                    modifier = Modifier.testTag("video-studio-toggle-trajectory"),
                )
                if (showTrajectory && source.hudSpec.encoderReps.size >= 2 && !repClipEnabled) {
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.sm),
                    ) {
                        SegmentedButton(
                            selected = trajectoryMode == VideoTrajectoryMode.PER_REP,
                            onClick = { trajectoryMode = VideoTrajectoryMode.PER_REP },
                            enabled = !exportState.isBusy,
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            label = { Text(stringResource(R.string.video_export_trajectory_per_rep), maxLines = 1) },
                            modifier = Modifier.testTag("video-studio-trajectory-per-rep"),
                        )
                        SegmentedButton(
                            selected = trajectoryMode == VideoTrajectoryMode.FULL_SET,
                            onClick = { trajectoryMode = VideoTrajectoryMode.FULL_SET },
                            enabled = !exportState.isBusy,
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            label = { Text(stringResource(R.string.video_export_trajectory_full_set), maxLines = 1) },
                            modifier = Modifier.testTag("video-studio-trajectory-full-set"),
                        )
                    }
                }
            }
            if (repClipAvailable) {
                ShareStudioDivider()
                val fullSetDurationUs = cachedVideoIndex?.let { idx ->
                    analyzedSetClipRange?.let { range ->
                        idx.subRange(range.firstFrameIndex, range.lastFrameIndex).playbackDurationUs
                    } ?: idx.playbackDurationUs
                } ?: source.encoderSamples.takeIf { it.size >= 2 }?.let { samples ->
                    (samples.last().sourcePtsUs - samples.first().sourcePtsUs).coerceAtLeast(0L)
                }
                val clipDurationUs = repClipSelection?.let { sel ->
                    cachedVideoIndex?.let { idx ->
                        VideoExportClipSelector.resolve(idx, sel)?.let { resolved ->
                            idx.subRange(resolved.firstFrameIndex, resolved.lastFrameIndex).playbackDurationUs
                        }
                    } ?: (
                        (sel.endPtsUs - sel.startPtsUs).coerceAtLeast(0L) +
                            VideoExportClipSelector.PRE_ROLL_US +
                            VideoExportClipSelector.POST_ROLL_US
                        )
                } ?: fullSetDurationUs
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.video_export_clip_scope_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        clipDurationUs?.takeIf { it > 0L }?.let { durUs ->
                            Text(
                                text = Formatting.usToClockMs(playbackSpeed.scaleDurationUs(durUs)),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.testTag("video-studio-range-duration"),
                            )
                        }
                    }
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        SegmentedButton(
                            selected = !repClipEnabled,
                            onClick = { repClipEnabled = false },
                            enabled = !exportState.isBusy,
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            label = {
                                Text(
                                    stringResource(
                                        if (isTrimmedSet) {
                                            R.string.video_export_trajectory_full_set
                                        } else {
                                            R.string.video_export_range_full
                                        },
                                    ),
                                    maxLines = 1,
                                )
                            },
                            modifier = Modifier.testTag("video-studio-range-full"),
                        )
                        SegmentedButton(
                            selected = repClipEnabled,
                            onClick = {
                                repClipEnabled = true
                                if (selectedClipRepNumber == null || eligibleRepClips.none { it.repNumber == selectedClipRepNumber }) {
                                    selectedClipRepNumber = bestRepClip?.repNumber
                                }
                            },
                            enabled = !exportState.isBusy,
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            label = {
                                Text(
                                    stringResource(
                                        if (eligibleRepClips.size >= 2) {
                                            R.string.video_export_range_choose_rep
                                        } else {
                                            R.string.video_export_range_best_rep
                                        },
                                    ),
                                    maxLines = 1,
                                )
                            },
                            modifier = Modifier.testTag("video-studio-range-best-rep"),
                        )
                    }
                    if (repClipEnabled) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .testTag("video-studio-rep-picker"),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            eligibleRepClips.forEach { candidate ->
                                val isBest = candidate.repNumber == bestRepClip?.repNumber
                                val isSelected = repClipSelection?.repNumber == candidate.repNumber
                                val mcvLabel = repSegmentsByNumber[candidate.repNumber]?.mcvLabel
                                val chipLabel = buildString {
                                    if (isBest) append("★ ")
                                    append(source.hudSpec.repPrefix)
                                    append(" ")
                                    append(candidate.repNumber)
                                    if (!mcvLabel.isNullOrBlank()) {
                                        append(" · ")
                                        append(mcvLabel)
                                    }
                                }
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { selectedClipRepNumber = candidate.repNumber },
                                    enabled = !exportState.isBusy,
                                    label = { Text(chipLabel) },
                                    modifier = Modifier.testTag("video-studio-range-rep-${candidate.repNumber}"),
                                )
                            }
                        }
                    }
                }
            } else if (jumpClipAvailable) {
                ShareStudioDivider()
                val jumpClipDurationUs = if (activeJumpClipEnabled) {
                    cachedVideoIndex?.let { idx ->
                        jumpClipRange?.let { range ->
                            idx.subRange(range.firstFrameIndex, range.lastFrameIndex).playbackDurationUs
                        } ?: idx.playbackDurationUs
                    } ?: jumpClipBounds?.let { (lo, hi) ->
                        (hi - lo).coerceAtLeast(0L) +
                            VideoExportClipSelector.JUMP_PRE_ROLL_US +
                            VideoExportClipSelector.JUMP_POST_ROLL_US
                    }
                } else {
                    cachedVideoIndex?.playbackDurationUs
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.video_export_clip_scope_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        jumpClipDurationUs?.takeIf { it > 0L }?.let { durUs ->
                            Text(
                                text = Formatting.usToClockMs(playbackSpeed.scaleDurationUs(durUs)),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.testTag("video-studio-range-duration"),
                            )
                        }
                    }
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        SegmentedButton(
                            selected = jumpClipEnabled,
                            onClick = { jumpClipEnabled = true },
                            enabled = !exportState.isBusy,
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            label = { Text(stringResource(R.string.video_export_range_jump_only), maxLines = 1) },
                            modifier = Modifier.testTag("video-studio-range-jump-only"),
                        )
                        SegmentedButton(
                            selected = !jumpClipEnabled,
                            onClick = { jumpClipEnabled = false },
                            enabled = !exportState.isBusy,
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            label = { Text(stringResource(R.string.video_export_range_full), maxLines = 1) },
                            modifier = Modifier.testTag("video-studio-range-jump-full"),
                        )
                    }
                }
            }
            ShareStudioDivider()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Text(
                    text = stringResource(R.string.video_export_speed_title),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SegmentedButton(
                        selected = playbackSpeed == VideoExportPlaybackSpeed.NORMAL_1X,
                        onClick = { playbackSpeed = VideoExportPlaybackSpeed.NORMAL_1X },
                        enabled = !exportState.isBusy,
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3),
                        label = { Text(stringResource(R.string.video_export_speed_1x), maxLines = 1) },
                        modifier = Modifier.testTag("video-studio-speed-1x"),
                    )
                    SegmentedButton(
                        selected = playbackSpeed == VideoExportPlaybackSpeed.SLOW_0_5X,
                        onClick = { playbackSpeed = VideoExportPlaybackSpeed.SLOW_0_5X },
                        enabled = !exportState.isBusy,
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3),
                        label = { Text(stringResource(R.string.video_export_speed_0_5x), maxLines = 1) },
                        modifier = Modifier.testTag("video-studio-speed-0_5x"),
                    )
                    SegmentedButton(
                        selected = playbackSpeed == VideoExportPlaybackSpeed.SLOW_0_25X,
                        onClick = { playbackSpeed = VideoExportPlaybackSpeed.SLOW_0_25X },
                        enabled = !exportState.isBusy,
                        shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3),
                        label = { Text(stringResource(R.string.video_export_speed_0_25x), maxLines = 1) },
                        modifier = Modifier.testTag("video-studio-speed-0_25x"),
                    )
                }
                if (playbackSpeed.isSlowMotion) {
                    Text(
                        text = stringResource(R.string.video_export_speed_no_audio_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (!source.hudSpec.athleteName.isNullOrBlank()) {
                ShareStudioDivider()
                ShareStudioSwitchRow(
                    label = stringResource(R.string.result_share_include_athlete),
                    checked = includeAthleteName,
                    enabled = !exportState.isBusy,
                    onCheckedChange = { includeAthleteName = it },
                    modifier = Modifier.testTag("video-studio-toggle-athlete"),
                )
            }
        }
    }

    // 4. Export progress / actions
    when (exportState.phase) {
        VideoStudioPhase.IDLE, VideoStudioPhase.ERROR -> {
            exportState.message?.let { msg ->
                Text(
                    text = msg,
                    style = OpenJumpTypes.Secondary,
                    color = if (exportState.phase == VideoStudioPhase.ERROR) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Button(
                onClick = ::startExport,
                enabled = hasAnyLayer && !sourceUnavailable && !loadingFrame,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("video-studio-export-btn"),
            ) {
                Text(stringResource(R.string.video_export_action))
            }
        }

        VideoStudioPhase.INDEXING, VideoStudioPhase.EXPORTING, VideoStudioPhase.VALIDATING -> {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Text(
                    text = exportState.message.orEmpty(),
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val progress = exportState.progressPercent
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0, 100) / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                OutlinedButton(
                    onClick = ::cancelActiveExport,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("video-studio-cancel-btn"),
                ) {
                    Text(stringResource(R.string.selector_cancel_export))
                }
            }
        }

        VideoStudioPhase.READY, VideoStudioPhase.SAVING, VideoStudioPhase.SAVED -> {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                exportState.message?.let { msg ->
                    Text(
                        text = msg,
                        style = OpenJumpTypes.Secondary,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(
                    onClick = {
                        exportState.file?.let { file ->
                            scope.launch {
                                val launched = VideoExportShareHelper.shareVideoAsync(context, file, shareTitle)
                                if (!launched) {
                                    exportState = exportState.copy(
                                        message = resources.getString(R.string.result_share_error),
                                    )
                                }
                            }
                        }
                    },
                    enabled = exportState.file != null && exportState.phase != VideoStudioPhase.SAVING,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("video-studio-share-btn"),
                ) {
                    Text(stringResource(R.string.video_export_share_action))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    OutlinedButton(
                        onClick = { saveLauncher.launch(source.suggestedFileName) },
                        enabled = exportState.file != null && exportState.phase != VideoStudioPhase.SAVING,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("video-studio-save-btn"),
                    ) {
                        Text(
                            stringResource(
                                if (exportState.phase == VideoStudioPhase.SAVING) {
                                    R.string.common_saving
                                } else {
                                    R.string.selector_save_mp4
                                },
                            ),
                        )
                    }
                    TextButton(
                        onClick = ::startExport,
                        enabled = exportState.phase != VideoStudioPhase.SAVING,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.selector_regenerate))
                    }
                }
            }
        }
    }
}

@Composable
private fun OverlayCornerPickerRow(
    label: String,
    selected: VideoOverlayCorner,
    enabled: Boolean,
    onSelect: (VideoOverlayCorner) -> Unit,
    tagPrefix: String,
) {
    val corners = listOf(
        VideoOverlayCorner.TOP_LEFT to Pair("↖", R.string.video_export_corner_top_left),
        VideoOverlayCorner.TOP_RIGHT to Pair("↗", R.string.video_export_corner_top_right),
        VideoOverlayCorner.BOTTOM_LEFT to Pair("↙", R.string.video_export_corner_bottom_left),
        VideoOverlayCorner.BOTTOM_RIGHT to Pair("↘", R.string.video_export_corner_bottom_right),
    )
    val stackPicker = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.3f
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.sm),
    ) {
        val stacked = stackPicker || maxWidth < 340.dp
        val chipsContent: @Composable () -> Unit = {
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                corners.forEach { (corner, pair) ->
                    val (glyph, labelRes) = pair
                    val cd = stringResource(labelRes)
                    FilterChip(
                        selected = selected == corner,
                        onClick = { onSelect(corner) },
                        enabled = enabled,
                        label = { Text(glyph) },
                        modifier = Modifier
                            .testTag("$tagPrefix-${corner.name.lowercase()}")
                            .semantics { contentDescription = cd },
                    )
                }
            }
        }
        if (stacked) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Text(
                    text = label,
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                chipsContent()
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Text(
                    text = label,
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                chipsContent()
            }
        }
    }
}

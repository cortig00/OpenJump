package com.openjump.app.video.export

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.MainThread
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.Clock
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.effect.TextureOverlay
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.DefaultMuxer
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.EncoderSelector
import androidx.media3.transformer.EncoderUtil
import androidx.media3.transformer.ExoPlayerAssetLoader
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.TransformationRequest
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.common.collect.ImmutableList
import com.openjump.app.tracking.TrackingFrameResult
import com.openjump.app.video.VideoFrameIndex
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Main-looper wrapper around one compatible, cancellable Media3 Transformer export. */
@OptIn(UnstableApi::class)
class TrajectoryVideoExporter(context: Context) {
    interface Listener {
        fun onProgress(percent: Int?)
        fun onCompleted(file: File, result: ExportResult)
        fun onCancelled()
        fun onError(message: String, cause: Throwable? = null)
    }

    private data class ActiveExport(
        val transformer: Transformer,
        val output: File,
        val listener: Listener,
        var finished: Boolean = false,
        var resolutionFallbackApplied: Boolean = false,
        var hdrFallbackApplied: Boolean = false,
        val cachedSourceFile: File? = null,
    )

    private val appContext = context.applicationContext
    private val debugLoggingEnabled = appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    private val handler = Handler(Looper.getMainLooper())
    private val exportDirectory = File(appContext.cacheDir, EXPORT_DIRECTORY)
    private var active: ActiveExport? = null
    private var pendingSourceCopyCancelled: AtomicBoolean? = null
    private var pendingSourceCopyListener: Listener? = null

    val isExporting: Boolean get() = active != null || pendingSourceCopyCancelled != null

    /** Whether the most recent completed export had Transformer step down output resolution. */
    var lastExportUsedResolutionFallback: Boolean = false
        private set

    /** Whether the most recent completed export had Transformer fall back from GL HDR tone-mapping. */
    var lastExportUsedHdrFallback: Boolean = false
        private set

    @MainThread
    fun start(
        sourceUri: Uri,
        sourceIndex: VideoFrameIndex,
        trackingResults: List<TrackingFrameResult>,
        listener: Listener,
    ) {
        // Full (unclipped) exports do not pass ClippingConfiguration, so Media3's
        // ExoAssetLoaderVideoRenderer keeps streamStartPositionUs = 0 and delivers raw source PTS
        // to OverlayEffect / CanvasOverlay.onDraw. Anchor at 0L to avoid double-offsetting.
        val timeline = TrajectoryTimeline(sourceIndex, trackingResults, anchorPtsUs = 0L)
        startWithOverlays(
            sourceUri = sourceUri,
            sourceIndex = sourceIndex,
            timeline = timeline,
            hudSpec = null,
            exportOptions = VideoExportOptions(showLogo = false, showHud = false, showTrajectory = true),
            logoBitmap = null,
            listener = listener,
        )
    }

    @MainThread
    fun startWithOverlays(
        sourceUri: Uri,
        sourceIndex: VideoFrameIndex,
        timeline: TrajectoryTimeline? = null,
        hudSpec: VideoHudSpec? = null,
        exportOptions: VideoExportOptions = VideoExportOptions(),
        logoBitmap: Bitmap? = null,
        clipRange: VideoExportClipRange? = null,
        listener: Listener,
    ) {
        check(Looper.myLooper() == Looper.getMainLooper()) { "La exportación debe iniciarse en main." }
        check(!isExporting) { "Ya hay una exportación en curso." }

        // Media3's ExoAssetLoaderVideoRenderer passes `pts - streamStartPositionUs` to overlays:
        // clipped exports rebase to clipStartPtsUs, whereas unclipped exports keep streamStart = 0
        // and pass raw source PTS. Match that exact clock so HUD and rep boundaries stay aligned
        // even when a source video starts at firstPtsUs > 0.
        val overlayAnchorPtsUs = clipRange
            ?.let { VideoExportClipSelector.clipStartPtsUs(sourceIndex, it) }
            ?: 0L
        val profile = CompatibleExportProfile.from(sourceIndex)
        val overlays = mutableListOf<TextureOverlay>()
        if (exportOptions.showTrajectory && timeline != null) {
            val repStarts = if (
                exportOptions.trajectoryMode == VideoTrajectoryMode.PER_REP &&
                hudSpec != null &&
                hudSpec.encoderReps.size >= 2
            ) {
                hudSpec.encoderReps.map { (it.startPtsUs - overlayAnchorPtsUs).coerceAtLeast(0L) }
            } else {
                emptyList()
            }
            overlays += TrajectoryLineOverlay(timeline, repStarts, profile.sourceGeometry)
            overlays += CurrentTrajectoryPointOverlay(timeline, profile.sourceGeometry)
        }
        if (hudSpec != null && exportOptions.hasAnyCanvasHud) {
            overlays += VideoHudCanvasOverlay(
                spec = hudSpec,
                options = exportOptions,
                firstSourcePtsUs = overlayAnchorPtsUs,
                logoBitmap = logoBitmap,
            )
        }
        require(overlays.isNotEmpty()) { "Debe activarse al menos una capa visual para exportar el vídeo." }

        exportDirectory.mkdirs()
        require(exportDirectory.isDirectory) { "No se pudo preparar la caché de exportación." }
        pruneOldExports()

        val videoEffects = mutableListOf<Effect>()
        if (profile.shouldDownscale) {
            // Downscale before drawing overlays: cuts 4K overlay bitmap RAM & GPU upload 4x
            // while Trajectory overlays project cleanly via profile.sourceGeometry and HUD scales natively.
            videoEffects += Presentation.createForShortSide(CompatibleExportProfile.MAX_SHORT_SIDE_PX)
        }
        videoEffects += OverlayEffect(overlays)
        val playbackSpeed = exportOptions.playbackSpeed
        if (playbackSpeed.isSlowMotion) {
            // Apply AFTER OverlayEffect so HUD flight timers, live telemetry curves, and barbell
            // trajectories render at exact physical source PTS before timestamps stretch cleanly.
            val constantSpeed = object : SpeedProvider {
                override fun getSpeed(timeUs: Long): Float = playbackSpeed.multiplier
                override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
            }
            videoEffects += SpeedChangeEffect(constantSpeed)
        }
        val wantAudio = sourceIndex.hasAudio && !playbackSpeed.isSlowMotion

        launchTransformer(
            sourceUri = sourceUri,
            sourceIndex = sourceIndex,
            profile = profile,
            videoEffects = videoEffects,
            includeAudio = wantAudio,
            allowAudioFallback = wantAudio,
            clipRange = clipRange,
            playbackSpeed = playbackSpeed,
            listener = listener,
        )
    }

    @MainThread
    private fun launchTransformer(
        sourceUri: Uri,
        sourceIndex: VideoFrameIndex,
        profile: CompatibleExportProfile,
        videoEffects: List<Effect>,
        includeAudio: Boolean,
        allowAudioFallback: Boolean,
        hdrMode: Int = Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL,
        preferSoftwareDecoder: Boolean = false,
        force720pFallback: Boolean = false,
        preferSoftwareEncoder: Boolean = false,
        cachedSourceFile: File? = null,
        clipRange: VideoExportClipRange? = null,
        playbackSpeed: VideoExportPlaybackSpeed = VideoExportPlaybackSpeed.NORMAL_1X,
        listener: Listener,
    ) {
        val output = File(exportDirectory, "openjump_trayectoria_${System.currentTimeMillis()}.mp4")
        val effectiveSourceUri = cachedSourceFile?.let(Uri::fromFile) ?: sourceUri
        val effectiveVideoEffects = if (force720pFallback) {
            listOf(Presentation.createForShortSide(FALLBACK_SHORT_SIDE_PX)) +
                videoEffects.filterNot { it is Presentation }
        } else {
            videoEffects
        }
        val editedMediaItem = EditedMediaItem.Builder(exportMediaItem(effectiveSourceUri, sourceIndex, clipRange))
            .setRemoveAudio(!includeAudio)
            .setEffects(Effects(emptyList(), effectiveVideoEffects))
            .build()
        val sequence = if (includeAudio) {
            // Media3 1.9.4: withAudioAndVideoFrom() declara la secuencia como AUDIO+VIDEO y eso
            // activa forceAudioTrack=true. Si el clip no tiene pista de audio decodificable (p. ej.
            // ALAC), Transformer sintetiza silencio y el MP4 acaba con una pista AAC falsa en vez de
            // quedarse solo con vídeo. El Builder sin tipos (deprecado) deja TRACK_TYPE_UNSET, así que
            // usa las pistas realmente seleccionadas del item: los clips AAC conservan su audio
            // original y los que no tienen audio compatible quedan de verdad solo con vídeo.
            @Suppress("DEPRECATION")
            val tracksFromSelectedItems =
                EditedMediaItemSequence.Builder(listOf(editedMediaItem)).build()
            tracksFromSelectedItems
        } else {
            EditedMediaItemSequence.withVideoFrom(listOf(editedMediaItem))
        }
        val composition = Composition.Builder(sequence)
            .setHdrMode(hdrMode)
            .build()

        val decoderFactory = DefaultDecoderFactory.Builder(appContext)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
                val available = MediaCodecSelector.DEFAULT.getDecoderInfos(
                    mimeType,
                    requiresSecureDecoder,
                    requiresTunnelingDecoder,
                )
                if (preferSoftwareDecoder && mimeType.startsWith("video/")) {
                    available.filter { it.softwareOnly }.ifEmpty { available }
                } else {
                    available
                }
            }
            .build()

        val effectiveBitrate = if (force720pFallback) {
            if (profile.effectiveFrameRate > 30) FALLBACK_720P_HIGH_FPS_BITRATE else FALLBACK_720P_BITRATE
        } else {
            profile.targetVideoBitrate
        }
        val encoderSettings = VideoEncoderSettings.Builder()
            .setBitrate(effectiveBitrate)
            .build()
        val encoderFactory = DefaultEncoderFactory.Builder(appContext)
            .setRequestedVideoEncoderSettings(encoderSettings)
            .setEnableFallback(true)
            .apply {
                if (preferSoftwareEncoder) {
                    setVideoEncoderSelector { mimeType ->
                        val available = EncoderSelector.DEFAULT.selectEncoderInfos(mimeType)
                        val software = available.filter { info -> !EncoderUtil.isHardwareAccelerated(info, mimeType) }
                        ImmutableList.copyOf(software.ifEmpty { available })
                    }
                }
            }
            .build()

        val clipOutputDurationUs = clipOutputDurationUs(sourceIndex, clipRange, playbackSpeed)
        // A clipped export decodes a slightly longer input window so reordered B-frames can be
        // presented; the output muxing window still ends exactly at the clip boundary (scaled by
        // 1 / playbackSpeed when slow-motion is enabled). The unclipped path keeps using
        // DefaultMuxer with the equivalently scaled video duration.
        val muxerFactory = if (clipOutputDurationUs != null) {
            clipWindowMuxerFactory(
                videoDurationUs = clipOutputDurationUs,
                outputDurationUs = clipOutputDurationUs,
            )
        } else {
            DefaultMuxer.Factory().setVideoDurationUs(
                muxerVideoDurationUs(sourceIndex, null, playbackSpeed),
            )
        }
        // El audio se muxea sin recomprimir, así que solo sobreviven los mime que el muxer MP4 de la
        // app sabe escribir. El selector descarta el resto (p. ej. el APAC espacial de un .MOV de
        // iPhone) antes de Transformer y deja la exportación solo con vídeo en vez de fallar.
        val trackSelectorFactory = ExportAudioTrackSelector.Factory(
            muxerFactory.getSupportedSampleMimeTypes(C.TRACK_TYPE_AUDIO),
        )

        lateinit var created: ActiveExport
        val transformer = Transformer.Builder(appContext)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAssetLoaderFactory(
                ExoPlayerAssetLoader.Factory(
                    appContext,
                    decoderFactory,
                    Clock.DEFAULT,
                    /* mediaSourceFactory= */ null,
                    trackSelectorFactory,
                    /* logSessionId= */ null,
                    /* loadControl= */ null,
                ),
            )
            .setEncoderFactory(encoderFactory)
            .setMuxerFactory(muxerFactory)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    if (!finish(created)) return
                    cachedSourceFile?.delete()
                    if (!output.isFile || output.length() == 0L) {
                        output.delete()
                        listener.onError("Transformer terminó sin producir un MP4 válido.")
                    } else {
                        lastExportUsedResolutionFallback = created.resolutionFallbackApplied
                        lastExportUsedHdrFallback = created.hdrFallbackApplied
                        listener.onCompleted(output, exportResult)
                    }
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    if (!finish(created)) return
                    output.delete()
                    val isHdrSource = sourceIndex.colorTransfer in setOf(
                        CompatibleExportProfile.COLOR_TRANSFER_ST2084,
                        CompatibleExportProfile.COLOR_TRANSFER_HLG,
                    )
                    val nextHdr = nextHdrModeFallback(hdrMode, isHdrSource)
                    val isAudioError = exportException.errorCode in setOf(
                        ExportException.ERROR_CODE_AUDIO_PROCESSING_FAILED,
                        ExportException.ERROR_CODE_MUXING_FAILED,
                    ) || exportException.message?.contains("Audio", ignoreCase = true) == true
                    val isVideoDecodeError = !isAudioError && exportException.errorCode in setOf(
                        ExportException.ERROR_CODE_DECODER_INIT_FAILED,
                        ExportException.ERROR_CODE_DECODING_FAILED,
                        ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                    )
                    val isVideoEncodeOrProcessingError = !isAudioError && exportException.errorCode in setOf(
                        ExportException.ERROR_CODE_ENCODER_INIT_FAILED,
                        ExportException.ERROR_CODE_ENCODING_FAILED,
                        ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED,
                        ExportException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED,
                    )
                    val isIoError = exportException.errorCode in setOf(
                        ExportException.ERROR_CODE_IO_UNSPECIFIED,
                        ExportException.ERROR_CODE_IO_FILE_NOT_FOUND,
                        ExportException.ERROR_CODE_IO_NO_PERMISSION,
                        ExportException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                    )
                    val canStepDownTo720p = !force720pFallback &&
                        minOf(profile.targetGeometry.width, profile.targetGeometry.height) > FALLBACK_SHORT_SIDE_PX

                    fun retry(
                        reason: String,
                        nextIncludeAudio: Boolean = includeAudio,
                        nextAllowAudioFallback: Boolean = allowAudioFallback,
                        nextHdrMode: Int = hdrMode,
                        nextPreferSoftwareDecoder: Boolean = preferSoftwareDecoder,
                        nextForce720pFallback: Boolean = force720pFallback,
                        nextPreferSoftwareEncoder: Boolean = preferSoftwareEncoder,
                        nextCachedSourceFile: File? = cachedSourceFile,
                    ) {
                        val msg = "${SafeVideoLog.exportFailure(exportException.errorCode)} ($reason)"
                        if (debugLoggingEnabled) Log.w(TAG, msg, exportException) else Log.w(TAG, msg)
                        launchTransformer(
                            sourceUri = sourceUri,
                            sourceIndex = sourceIndex,
                            profile = profile,
                            videoEffects = videoEffects,
                            includeAudio = nextIncludeAudio,
                            allowAudioFallback = nextAllowAudioFallback,
                            hdrMode = nextHdrMode,
                            preferSoftwareDecoder = nextPreferSoftwareDecoder,
                            force720pFallback = nextForce720pFallback,
                            preferSoftwareEncoder = nextPreferSoftwareEncoder,
                            cachedSourceFile = nextCachedSourceFile,
                            clipRange = clipRange,
                            playbackSpeed = playbackSpeed,
                            listener = listener,
                        )
                    }

                    when {
                        exportException.errorCode == ExportException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED && nextHdr != null -> {
                            retry(reason = "retrying with hdrMode=$nextHdr", nextHdrMode = nextHdr)
                            return
                        }
                        isAudioError && includeAudio && allowAudioFallback -> {
                            // Containers such as iPhone .MOV often carry Apple Spatial Audio (apac) as
                            // track #1, which Android Media3 Transformer cannot decode/mux into MP4.
                            // Retry cleanly once without audio while keeping normal AAC/MP4 clips untouched.
                            retry(
                                reason = "retrying without audio",
                                nextIncludeAudio = false,
                                nextAllowAudioFallback = false,
                            )
                            return
                        }
                        isIoError && sourceUri.scheme == "content" && cachedSourceFile == null -> {
                            // Photo Picker / cloud-backed content:// URIs for .MOV containers whose
                            // moov atom sits after mdat can fail random seeks in ExoPlayerAssetLoader.
                            // Copy to local export cache once on a background thread and retry.
                            val msg = "${SafeVideoLog.exportFailure(exportException.errorCode)} (retrying via local cache copy)"
                            if (debugLoggingEnabled) Log.w(TAG, msg, exportException) else Log.w(TAG, msg)
                            retryWithCachedSourceCopy(
                                sourceUri = sourceUri,
                                originalError = exportException,
                                listener = listener,
                            ) { copiedFile ->
                                launchTransformer(
                                    sourceUri = sourceUri,
                                    sourceIndex = sourceIndex,
                                    profile = profile,
                                    videoEffects = videoEffects,
                                    includeAudio = includeAudio,
                                    allowAudioFallback = allowAudioFallback,
                                    hdrMode = hdrMode,
                                    preferSoftwareDecoder = preferSoftwareDecoder,
                                    force720pFallback = force720pFallback,
                                    preferSoftwareEncoder = preferSoftwareEncoder,
                                    cachedSourceFile = copiedFile,
                                    clipRange = clipRange,
                                    playbackSpeed = playbackSpeed,
                                    listener = listener,
                                )
                            }
                            return
                        }
                        isVideoDecodeError &&
                            hdrMode == Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_MEDIACODEC &&
                            nextHdr != null -> {
                            retry(reason = "retrying with hdrMode=$nextHdr", nextHdrMode = nextHdr)
                            return
                        }
                        isVideoDecodeError && !preferSoftwareDecoder -> {
                            retry(reason = "retrying with software video decoder", nextPreferSoftwareDecoder = true)
                            return
                        }
                        isVideoDecodeError && nextHdr != null -> {
                            retry(reason = "retrying with hdrMode=$nextHdr", nextHdrMode = nextHdr)
                            return
                        }
                        isVideoEncodeOrProcessingError && canStepDownTo720p -> {
                            // Some OEM hardware H.264 encoders (e.g. non-32-aligned 1072x1920@60fps)
                            // reject native short-side encoding; step down cleanly to 720p.
                            retry(
                                reason = "retrying with 720p downscale fallback",
                                nextForce720pFallback = true,
                            )
                            return
                        }
                        isVideoEncodeOrProcessingError && !preferSoftwareEncoder -> {
                            retry(
                                reason = "retrying with software video encoder",
                                nextPreferSoftwareEncoder = true,
                            )
                            return
                        }
                        includeAudio && allowAudioFallback -> {
                            retry(
                                reason = "retrying without audio",
                                nextIncludeAudio = false,
                                nextAllowAudioFallback = false,
                            )
                            return
                        }
                    }

                    cachedSourceFile?.delete()
                    if (debugLoggingEnabled) {
                        Log.e(TAG, SafeVideoLog.exportFailure(exportException.errorCode), exportException)
                    } else {
                        Log.e(TAG, SafeVideoLog.exportFailure(exportException.errorCode))
                    }
                    listener.onError("No se pudo generar un MP4 compatible en este dispositivo.", exportException)
                }

                override fun onFallbackApplied(
                    composition: Composition,
                    originalTransformationRequest: TransformationRequest,
                    fallbackTransformationRequest: TransformationRequest,
                ) {
                    if (fallbackTransformationRequest.outputHeight != originalTransformationRequest.outputHeight) {
                        created.resolutionFallbackApplied = true
                    }
                    if (fallbackTransformationRequest.hdrMode != originalTransformationRequest.hdrMode) {
                        created.hdrFallbackApplied = true
                    }
                    if (debugLoggingEnabled) {
                        Log.w(
                            TAG,
                            SafeVideoLog.exportFallback(
                                originalTransformationRequest.outputHeight,
                                fallbackTransformationRequest.outputHeight,
                                originalTransformationRequest.hdrMode,
                                fallbackTransformationRequest.hdrMode,
                            ),
                        )
                    }
                }
            })
            .build()
        created = ActiveExport(
            transformer = transformer,
            output = output,
            listener = listener,
            resolutionFallbackApplied = force720pFallback,
            cachedSourceFile = cachedSourceFile,
        )
        active = created

        try {
            transformer.start(composition, output.absolutePath)
            pollProgress(created)
        } catch (error: Exception) {
            if (finish(created)) {
                output.delete()
                if (debugLoggingEnabled) Log.w(TAG, "transformer.start failed", error)
                if (includeAudio && allowAudioFallback) {
                    launchTransformer(
                        sourceUri = sourceUri,
                        sourceIndex = sourceIndex,
                        profile = profile,
                        videoEffects = videoEffects,
                        includeAudio = false,
                        allowAudioFallback = false,
                        hdrMode = hdrMode,
                        preferSoftwareDecoder = preferSoftwareDecoder,
                        force720pFallback = force720pFallback,
                        preferSoftwareEncoder = preferSoftwareEncoder,
                        cachedSourceFile = cachedSourceFile,
                        clipRange = clipRange,
                        playbackSpeed = playbackSpeed,
                        listener = listener,
                    )
                } else {
                    cachedSourceFile?.delete()
                    listener.onError("No se pudo iniciar la exportación.", error)
                }
            }
        }
    }

    private fun retryWithCachedSourceCopy(
        sourceUri: Uri,
        originalError: ExportException,
        listener: Listener,
        onReady: (File) -> Unit,
    ) {
        val cancelled = AtomicBoolean(false)
        pendingSourceCopyCancelled = cancelled
        pendingSourceCopyListener = listener
        val targetFile = File(exportDirectory, "${SOURCE_COPY_PREFIX}${System.currentTimeMillis()}.tmp")
        Thread(
            {
                val copyResult = runCatching {
                    appContext.contentResolver.openInputStream(sourceUri)?.use { input ->
                        targetFile.outputStream().use { output ->
                            val buffer = ByteArray(COPY_BUFFER_BYTES)
                            var copiedBytes = 0L
                            while (true) {
                                if (cancelled.get()) {
                                    throw InterruptedException("Cancelled")
                                }
                                val read = input.read(buffer)
                                if (read < 0) break
                                copiedBytes += read
                                require(copiedBytes <= MAX_FALLBACK_COPY_BYTES) {
                                    "Source video exceeds local export copy limit."
                                }
                                output.write(buffer, 0, read)
                            }
                        }
                    } ?: error("InputStream unavailable")
                    targetFile
                }
                handler.post {
                    val wasCancelled = cancelled.get()
                    if (pendingSourceCopyCancelled === cancelled) {
                        pendingSourceCopyCancelled = null
                        pendingSourceCopyListener = null
                    }
                    if (wasCancelled) {
                        targetFile.delete()
                        return@post
                    }
                    val file = copyResult.getOrNull()
                    if (file != null && file.isFile && file.length() > 0L) {
                        onReady(file)
                    } else {
                        targetFile.delete()
                        if (debugLoggingEnabled) {
                            Log.e(TAG, "Local cache copy fallback failed", copyResult.exceptionOrNull() ?: originalError)
                        }
                        listener.onError("No se pudo generar un MP4 compatible en este dispositivo.", originalError)
                    }
                }
            },
            "OpenJumpExportCopy",
        ).start()
    }

    /**
     * Media item handed to Transformer. A selected repetition clip is applied with
     * [MediaItem.ClippingConfiguration] over the SOURCE PTS timeline, not over the zero-based
     * timeline the overlays use. They are two different clocks:
     *
     * - `ClippingConfiguration` is resolved by `ClippingMediaPeriod` against the source sample
     *   PTS of the progressive period, and that period starts at container time 0, which may
     *   precede the first indexed video frame (e.g. a stream whose first frame starts at 0.5 s).
     *   The bounds are therefore handed over as-is, in source PTS.
     * - The overlays/repetition boundaries keep `pts - clipStartPtsUs` (see [startWithOverlays]);
     *   the output timeline is zeroed separately (`ExoAssetLoaderVideoRenderer` subtracts the
     *   stream start position), so no offset has to be baked into the clipping here.
     *
     * Subtracting the first indexed frame would move the decoded window back by that offset and
     * select frames that belong before the clip. The exclusive end keeps the last frame displayed.
     */
    private fun exportMediaItem(
        sourceUri: Uri,
        sourceIndex: VideoFrameIndex,
        clipRange: VideoExportClipRange?,
    ): MediaItem {
        val baseItem = MediaItem.fromUri(sourceUri)
        if (clipRange == null) return baseItem
        return baseItem.buildUpon()
            .setClippingConfiguration(buildExportClippingConfiguration(sourceIndex, clipRange))
            .build()
    }

    /** Exact clip output duration: from the first selected frame to the exact next real frame boundary. */
    private fun clipOutputDurationUs(
        sourceIndex: VideoFrameIndex,
        clipRange: VideoExportClipRange?,
        playbackSpeed: VideoExportPlaybackSpeed = VideoExportPlaybackSpeed.NORMAL_1X,
    ): Long? = clipRange?.let { computeClipOutputDurationUs(sourceIndex, it, playbackSpeed) }

    private fun muxerVideoDurationUs(
        sourceIndex: VideoFrameIndex,
        clipRange: VideoExportClipRange?,
        playbackSpeed: VideoExportPlaybackSpeed = VideoExportPlaybackSpeed.NORMAL_1X,
    ): Long {
        val baseDurationUs = if (clipRange != null) {
            // Clipped output only carries the selected frames: advertise exactly that span so the
            // muxed duration matches the clip-aware validation source.
            sourceIndex.subRange(clipRange.firstFrameIndex, clipRange.lastFrameIndex).playbackDurationUs
        } else {
            // A full export is not clipped, so the muxer compares this deadline against SOURCE PTS:
            // the policy keeps the .MOV `elst` protection but never ends before the last indexed
            // sample (see FullExportMuxerEnd).
            FullExportMuxerEnd.durationUs(sourceIndex)
        }
        return playbackSpeed.scaleDurationUs(baseDurationUs)
    }

    @OptIn(ExperimentalApi::class)
    private fun nextHdrModeFallback(currentHdrMode: Int, isHdrSource: Boolean): Int? {
        if (!isHdrSource) return null
        return when (currentHdrMode) {
            Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_MEDIACODEC
                } else {
                    Composition.HDR_MODE_EXPERIMENTAL_FORCE_INTERPRET_HDR_AS_SDR
                }
            Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_MEDIACODEC ->
                Composition.HDR_MODE_EXPERIMENTAL_FORCE_INTERPRET_HDR_AS_SDR
            else -> null
        }
    }

    @MainThread
    fun cancel(notifyListener: Boolean = true) {
        val pendingCopy = pendingSourceCopyCancelled
        if (pendingCopy != null) {
            pendingCopy.set(true)
            val copyListener = pendingSourceCopyListener
            pendingSourceCopyCancelled = null
            pendingSourceCopyListener = null
            if (notifyListener) copyListener?.onCancelled()
            return
        }
        val current = active ?: return
        if (!finish(current)) return
        current.transformer.cancel()
        current.output.delete()
        current.cachedSourceFile?.delete()
        if (notifyListener) current.listener.onCancelled()
    }

    private fun pollProgress(export: ActiveExport) {
        if (active !== export || export.finished) return
        val holder = ProgressHolder()
        val state = export.transformer.getProgress(holder)
        export.listener.onProgress(
            if (state == Transformer.PROGRESS_STATE_AVAILABLE) holder.progress.coerceIn(0, 99) else null,
        )
        handler.postDelayed({ pollProgress(export) }, PROGRESS_INTERVAL_MS)
    }

    private fun finish(export: ActiveExport): Boolean {
        if (export.finished) return false
        export.finished = true
        if (active === export) active = null
        handler.removeCallbacksAndMessages(null)
        return true
    }

    private fun pruneOldExports() {
        val files = exportDirectory.listFiles().orEmpty()
        files
            .filter { it.isFile && it.name.startsWith("openjump_trayectoria_") }
            .sortedByDescending(File::lastModified)
            .drop(MAX_RETAINED_EXPORTS - 1)
            .forEach(File::delete)
        files
            .filter { it.isFile && it.name.startsWith(SOURCE_COPY_PREFIX) }
            .forEach(File::delete)
    }

    private companion object {
        const val EXPORT_DIRECTORY = "trajectory_exports"
        const val SOURCE_COPY_PREFIX = "openjump_source_copy_"
        const val PROGRESS_INTERVAL_MS = 250L
        const val MAX_RETAINED_EXPORTS = 3
        const val FALLBACK_SHORT_SIDE_PX = 720
        const val FALLBACK_720P_BITRATE = 4_000_000
        const val FALLBACK_720P_HIGH_FPS_BITRATE = 6_000_000
        const val MAX_FALLBACK_COPY_BYTES = 512L * 1024L * 1024L
        const val COPY_BUFFER_BYTES = 64 * 1024
        const val TAG = "OpenJumpExport"
    }
}

/**
 * Exact clip output duration in the zero-based clipped clock: the exclusive PTS of the real
 * frame immediately after [VideoExportClipRange.lastFrameIndex] (or `lastPts + medianDelta` at EOF)
 * minus the first selected frame's PTS.
 *
 * Using the real next frame boundary instead of `medianDelta` prevents `ClipWindowMuxer` from
 * letting frame `lastFrameIndex + 1` leak into the output on 60 fps (`16666/16667 µs`), 29.97 fps,
 * or VFR streams with B-frames where the following frame delta is smaller than the median step.
 */
internal fun computeClipOutputDurationUs(
    sourceIndex: VideoFrameIndex,
    clipRange: VideoExportClipRange,
    playbackSpeed: VideoExportPlaybackSpeed = VideoExportPlaybackSpeed.NORMAL_1X,
): Long {
    val startPtsUs = VideoExportClipSelector.clipStartPtsUs(sourceIndex, clipRange)
    val endPtsUsExclusive = VideoExportClipSelector.clipEndPtsUsExclusive(sourceIndex, clipRange)
    return playbackSpeed.scaleDurationUs((endPtsUsExclusive - startPtsUs).coerceAtLeast(1L))
}

/**
 * Builds the [MediaItem.ClippingConfiguration] handed to Media3 Transformer for a clipped export.
 *
 * Extracted so JVM tests exercise the real `ClippingConfiguration.Builder` contract directly:
 * an unbounded end MUST pass [C.TIME_END_OF_SOURCE] (`Long.MIN_VALUE`), never [C.TIME_UNSET]
 * (`Long.MIN_VALUE + 1`), which fails `Preconditions.checkArgument` synchronously.
 */
@OptIn(UnstableApi::class)
internal fun buildExportClippingConfiguration(
    sourceIndex: VideoFrameIndex,
    clipRange: VideoExportClipRange,
): MediaItem.ClippingConfiguration {
    val window = VideoExportClipSelector.clipInputWindow(sourceIndex, clipRange)
    val startPositionUs = VideoExportClipSelector.clipStartPtsUs(sourceIndex, clipRange)
        .coerceAtLeast(0L)
    val endPositionUs = window.inputEndPtsUsExclusive
        ?.coerceAtLeast(startPositionUs)
        ?: C.TIME_END_OF_SOURCE
    return MediaItem.ClippingConfiguration.Builder()
        .setStartPositionUs(startPositionUs)
        .setEndPositionUs(endPositionUs)
        .build()
}

/**
 * Formats an export error for UI display: returns [baseMessage] verbatim in release builds and
 * appends a compact `[DEBUG]` diagnostic summary in debuggable builds so device-only OEM issues
 * never surface as an opaque black box during testing.
 */
@OptIn(UnstableApi::class)
internal fun formatExportFailureForUi(
    context: Context,
    baseMessage: String,
    cause: Throwable?,
): String {
    val isDebug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    if (!isDebug || cause == null) return baseMessage
    val summary = summarizeExportThrowable(cause)
    return if (summary.isBlank()) baseMessage else "$baseMessage\n[DEBUG] $summary"
}

@OptIn(UnstableApi::class)
internal fun summarizeExportThrowable(cause: Throwable): String {
    val root = generateSequence(cause) { it.cause }.last()
    val prefix = if (cause is ExportException) {
        "${cause.errorCodeName}(${cause.errorCode})"
    } else {
        cause.javaClass.simpleName
    }
    val detail = if (root !== cause) {
        "${root.javaClass.simpleName}: ${root.message.orEmpty()}"
    } else {
        cause.message.orEmpty()
    }.trim()
    val combined = if (detail.isNotEmpty()) "$prefix — $detail" else prefix
    return combined.take(220)
}

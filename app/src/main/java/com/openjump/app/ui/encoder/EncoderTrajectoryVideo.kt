package com.openjump.app.ui.encoder

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.layout.ContentScale
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.openjump.app.OpenJumpApp
import com.openjump.app.R
import com.openjump.app.encoder.EncoderAnalysis
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.tracking.TrackingStatus
import com.openjump.app.ui.Formatting
import com.openjump.app.ui.selector.AnalysisExoPlayerFactory
import com.openjump.app.ui.selector.PlayPauseIcon
import com.openjump.app.ui.selector.VideoCoordinateMapper
import com.openjump.app.ui.selector.ViewportSize
import com.openjump.app.ui.selector.shouldPublishPlayingFrameUi
import com.openjump.app.tracking.VideoPresentationGeometry
import com.openjump.app.video.EncoderPlaybackPositionMapper
import com.openjump.app.video.EncoderPlaybackCoordinator
import com.openjump.app.video.EncoderPlaybackAvailability
import com.openjump.app.video.EncoderPlaybackTimeline
import com.openjump.app.video.EncoderRepetitionPlaybackSegment
import com.openjump.app.video.activeEncoderRepetitionOrdinal
import com.openjump.app.video.buildEncoderRepetitionPlaybackSegments
import com.openjump.app.video.VideoFrameIndex
import com.openjump.app.video.VideoFrameIndexer
import com.openjump.app.video.checkEncoderPlaybackCompatibility
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.Spacing
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext

enum class EncoderVideoUnavailableReason {
    MISSING_URI,
    INVALID_URI,
    INCOMPATIBLE,
    TRANSIENT,
}

sealed interface EncoderVideoPlaybackState {
    data object Loading : EncoderVideoPlaybackState
    data class Playable(
        val uri: Uri,
        val index: VideoFrameIndex,
        val timeline: EncoderPlaybackTimeline,
        val repetitionSegments: List<EncoderRepetitionPlaybackSegment>,
    ) : EncoderVideoPlaybackState
    data class Unavailable(
        val reason: EncoderVideoUnavailableReason,
        val detail: String? = null,
    ) : EncoderVideoPlaybackState
}

@Composable
fun EncoderTrajectoryVideo(
    analysis: EncoderAnalysis,
    videoUri: String?,
    knownIndex: VideoFrameIndex? = null,
    onIndexReady: ((VideoFrameIndex) -> Unit)? = null,
    coordinator: EncoderPlaybackCoordinator? = null,
    selectedOrdinal: Int? = null,
    onRepetitionSelected: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
    videoHeightCap: Dp = Dp.Infinity,
    onPlaybackPlayerLifecycleChanged: ((Boolean) -> Unit)? = null,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val app = remember(context.applicationContext) { context.applicationContext as? OpenJumpApp }
    val playbackCoordinator = coordinator ?: remember { EncoderPlaybackCoordinator() }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(app, videoUri) {
        val compositionLease = videoUri?.let { app?.videoUriGrantReconciler?.registerOwner(setOf(it)) }
        onDispose {
            if (compositionLease != null) {
                compositionLease.close()
                app?.requestVideoUriReconciliation()
            }
        }
    }
    var retry by remember(videoUri, knownIndex, analysis) { mutableIntStateOf(0) }
    val synchronousState = remember(videoUri, knownIndex, analysis) {
        resolveEncoderPlaybackSynchronously(analysis, videoUri, knownIndex)
    }
    var state by remember(videoUri, knownIndex, analysis, retry) {
        mutableStateOf(synchronousState ?: EncoderVideoPlaybackState.Loading)
    }
    val aspectRatio = remember(knownIndex) {
        knownIndex?.let {
            val geometry = com.openjump.app.tracking.VideoPresentationGeometry.fromEncoded(
                it.width,
                it.height,
                it.rotationDegrees,
            )
            (geometry.width.toFloat() / geometry.height.toFloat()).takeIf { ratio -> ratio.isFinite() && ratio > 0f }
        } ?: (16f / 9f)
    }
    LaunchedEffect(videoUri, knownIndex, analysis, retry) {
        if (synchronousState != null && retry == 0) {
            state = synchronousState
            return@LaunchedEffect
        }
        val uriText = videoUri?.trim()
        if (uriText.isNullOrEmpty()) {
            state = EncoderVideoPlaybackState.Unavailable(EncoderVideoUnavailableReason.MISSING_URI)
            return@LaunchedEffect
        }
        state = EncoderVideoPlaybackState.Loading
        // Keep an independent owner until indexing has returned and closed any native descriptors,
        // even if this LaunchedEffect is cancelled because the result screen leaves composition.
        val indexingLease = app?.videoUriGrantReconciler?.registerOwner(setOf(uriText))
        try {
            val resolved = withContext(Dispatchers.IO) {
                runCatching {
                    Uri.parse(uriText).also { uri ->
                        check(!uri.scheme.isNullOrBlank()) { "invalid video URI" }
                    }
                }.fold(
                    onSuccess = { uri ->
                        runCatching {
                            val index = knownIndex ?: VideoFrameIndexer.indexFromUri(context, uri)
                            buildEncoderPlayableState(analysis, uri, index)
                        }.getOrElse { error ->
                            if (error is CancellationException) throw error
                            EncoderVideoPlaybackState.Unavailable(
                                EncoderVideoUnavailableReason.TRANSIENT,
                                error.message,
                            )
                        }
                    },
                    onFailure = { error ->
                        if (error is CancellationException) throw error
                        EncoderVideoPlaybackState.Unavailable(
                            EncoderVideoUnavailableReason.INVALID_URI,
                            error.message,
                        )
                    },
                )
            }
            if (resolved is EncoderVideoPlaybackState.Playable) {
                onIndexReady?.invoke(resolved.index)
            }
            state = resolved
        } finally {
            indexingLease?.close()
            if (indexingLease != null) app?.requestVideoUriReconciliation()
        }
    }
    when (val current = state) {
        EncoderVideoPlaybackState.Loading -> {
            PlaybackPlaceholder(
                aspectRatio = aspectRatio,
                description = stringResource(R.string.selector_video_loading),
                showProgress = true,
                videoHeightCap = videoHeightCap,
            )
        }
        is EncoderVideoPlaybackState.Unavailable -> {
            Column(
                modifier = modifier.fillMaxWidth().testTag("encoder-result-video"),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                LaunchedEffect(current) { playbackCoordinator.setAvailability(EncoderPlaybackAvailability.UNAVAILABLE) }
                PlaybackPlaceholder(
                    aspectRatio = aspectRatio,
                    description = stringResource(R.string.selector_video_unavailable),
                    showProgress = false,
                    videoHeightCap = videoHeightCap,
                    testTag = "encoder-video-placeholder",
                )
                if (current.reason == EncoderVideoUnavailableReason.TRANSIENT) {
                    OutlinedButton(onClick = { retry++ }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.selector_video_retry))
                    }
                }
            }
        }
        is EncoderVideoPlaybackState.Playable ->
            EncoderTrajectoryPlayer(
                playable = current,
                lifecycleOwner = lifecycleOwner,
                coordinator = playbackCoordinator,
                app = app,
                selectedOrdinal = selectedOrdinal,
                onRepetitionSelected = onRepetitionSelected,
                modifier = modifier,
                videoHeightCap = videoHeightCap,
                onPlaybackPlayerLifecycleChanged = onPlaybackPlayerLifecycleChanged,
                onPlaybackError = { state = EncoderVideoPlaybackState.Unavailable(EncoderVideoUnavailableReason.TRANSIENT) },
            )
    }
}

/** Explicit height avoids aspectRatio overriding a max-height constraint in a lazy item. */
@Composable
private fun EncoderVideoViewport(
    aspectRatio: Float,
    heightCap: Dp,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        Box(
            modifier.fillMaxWidth().height(minOf(maxWidth / aspectRatio, heightCap)),
            content = content,
        )
    }
}

@Composable
private fun PlaybackPlaceholder(
    aspectRatio: Float,
    description: String,
    showProgress: Boolean,
    videoHeightCap: Dp,
    testTag: String = "encoder-result-video",
) {
    // Avoid flashing "Preparing video..." for sub-250ms indexing; only reveal spinner if genuinely waiting.
    var revealProgress by remember(showProgress) { mutableStateOf(!showProgress) }
    LaunchedEffect(showProgress) {
        if (showProgress) {
            delay(250L)
            revealProgress = true
        }
    }
    EncoderVideoViewport(
        aspectRatio = aspectRatio,
        heightCap = videoHeightCap,
        modifier = Modifier
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .testTag(testTag)
            .semantics {
                contentDescription = description
                liveRegion = LiveRegionMode.Polite
            },
    ) {
        if (revealProgress) {
            Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
            ) {
                if (showProgress) CircularProgressIndicator()
                Text(description)
            }
        }
    }
}

private fun resolveEncoderPlaybackSynchronously(
    analysis: EncoderAnalysis,
    videoUri: String?,
    knownIndex: VideoFrameIndex?,
): EncoderVideoPlaybackState? {
    val uriText = videoUri?.trim()
    if (uriText.isNullOrEmpty()) {
        return EncoderVideoPlaybackState.Unavailable(EncoderVideoUnavailableReason.MISSING_URI)
    }
    if (knownIndex == null) return null
    val uri = runCatching {
        Uri.parse(uriText).also { parsed ->
            check(!parsed.scheme.isNullOrBlank()) { "invalid video URI" }
        }
    }.getOrElse { error ->
        return EncoderVideoPlaybackState.Unavailable(EncoderVideoUnavailableReason.INVALID_URI, error.message)
    }
    return buildEncoderPlayableState(analysis, uri, knownIndex)
}

private fun buildEncoderPlayableState(
    analysis: EncoderAnalysis,
    uri: Uri,
    index: VideoFrameIndex,
): EncoderVideoPlaybackState {
    val compatibility = checkEncoderPlaybackCompatibility(index, analysis.samples, analysis.calibration)
    return if (!compatibility.compatible) {
        EncoderVideoPlaybackState.Unavailable(
            EncoderVideoUnavailableReason.INCOMPATIBLE,
            compatibility.reason,
        )
    } else {
        EncoderVideoPlaybackState.Playable(
            uri = uri,
            index = index,
            timeline = EncoderPlaybackTimeline(index, analysis.samples, analysis.calibration),
            repetitionSegments = buildEncoderRepetitionPlaybackSegments(
                analysis.repetitions,
                analysis.samples,
            ),
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun EncoderTrajectoryPlayer(
    playable: EncoderVideoPlaybackState.Playable,
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    coordinator: EncoderPlaybackCoordinator,
    app: OpenJumpApp?,
    selectedOrdinal: Int?,
    onRepetitionSelected: (Int) -> Unit,
    modifier: Modifier,
    videoHeightCap: Dp,
    onPlaybackPlayerLifecycleChanged: ((Boolean) -> Unit)?,
    onPlaybackError: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val playbackIndex = remember(playable.index, playable.timeline) {
        EncoderPlaybackPositionMapper.scopedPlaybackIndex(
            sourceIndex = playable.index,
            firstSampleFrameIndex = playable.timeline.samples.first().frameIndex,
            lastSampleFrameIndex = playable.timeline.samples.last().frameIndex,
        )
    }
    val windowStartSourcePtsUs = playbackIndex.frameTimesUs.first()
    val windowEndSourcePtsUs = playbackIndex.frameTimesUs.last()
    val isTrimmedWindow = windowStartSourcePtsUs > playable.index.frameTimesUs.first() ||
        windowEndSourcePtsUs < playable.index.frameTimesUs.last()
    val player = remember(playable.uri, playable.index, coordinator) {
        AnalysisExoPlayerFactory.create(context, disableAudio = true).apply {
            playWhenReady = false
        }
    }
    val lifecycleChanged = rememberUpdatedState(onPlaybackPlayerLifecycleChanged)
    val bindingGeneration = remember(player, coordinator) {
        coordinator.bind(
            EncoderPlaybackAvailability.AVAILABLE,
            playable.index.frameTimesUs.first(),
        )
    }
    val windowStartPositionMs = remember(windowStartSourcePtsUs, bindingGeneration) {
        val presentationUs = coordinator.presentationPtsFromSource(windowStartSourcePtsUs)
        if (presentationUs > 0L) (presentationUs + 999L) / 1_000L else 0L
    }
    // Prepare ExoPlayer directly at the requested repetition's start frame instead of decoding
    // frame 0 and performing a second seek after a polling delay.
    val initialStartPositionMs = remember(bindingGeneration, windowStartPositionMs) {
        val targetSourcePtsUs = coordinator.state.pendingSeek?.sourcePtsUs
            ?: selectedOrdinal?.let { ordinal ->
                playable.repetitionSegments.firstOrNull { it.ordinal == ordinal }?.startSourcePtsUs
            }
        val clampedTargetPtsUs = targetSourcePtsUs?.coerceIn(windowStartSourcePtsUs, windowEndSourcePtsUs)
        if (clampedTargetPtsUs != null) {
            coordinator.presentationPtsFromSource(clampedTargetPtsUs) / 1_000L
        } else {
            windowStartPositionMs
        }
    }
    var isPlaying by remember(player) { mutableStateOf(player.isPlaying) }
    var isPlayerReady by remember(player) { mutableStateOf(player.playbackState == Player.STATE_READY) }
    var renderedSourcePtsUs by remember(player) { mutableStateOf<Long?>(null) }
    var isDragging by remember(player) { mutableStateOf(false) }
    var dragFraction by remember(player) { mutableFloatStateOf(0f) }
    val pathColor = OpenJumpTheme.colors.positive.toArgb()
    val pointColor = MaterialTheme.colorScheme.error.toArgb()
    val overlay = remember(playable, pathColor, pointColor) {
        EncoderPlaybackOverlayView(
            context = context,
            index = playable.index,
            timeline = playable.timeline,
            pathColor = pathColor,
            pointColor = pointColor,
        )
    }
    DisposableEffect(player, lifecycleOwner, coordinator, bindingGeneration, app, initialStartPositionMs, windowEndSourcePtsUs, isTrimmedWindow) {
        // This player owns the source independently of the parent composition lease. Release only
        // after ExoPlayer has dropped its source during dispose.
        val playerLease = app?.videoUriGrantReconciler?.registerOwner(setOf(playable.uri.toString()))
        val mainHandler = Handler(Looper.getMainLooper())
        val isPlayingRef = java.util.concurrent.atomic.AtomicBoolean(false)
        val lastUiPublishMs = java.util.concurrent.atomic.AtomicLong(0L)
        val latestRenderedSourcePtsUs = java.util.concurrent.atomic.AtomicLong(Long.MIN_VALUE)
        val listener = VideoFrameMetadataListener { pts, _, _, _ ->
            mainHandler.post {
                val sourcePtsUs = coordinator.sourcePtsFromPresentation(pts)
                val reachedWindowEnd = isTrimmedWindow && sourcePtsUs >= windowEndSourcePtsUs
                if (reachedWindowEnd && player.isPlaying) {
                    player.pause()
                    isPlayingRef.set(false)
                    isPlaying = false
                }
                val effectiveSourcePtsUs = if (reachedWindowEnd) windowEndSourcePtsUs else sourcePtsUs
                val effectivePresentationPtsUs = if (reachedWindowEnd) {
                    coordinator.presentationPtsFromSource(windowEndSourcePtsUs)
                } else {
                    pts
                }
                if (coordinator.onFrameRendered(bindingGeneration, effectiveSourcePtsUs)) {
                    latestRenderedSourcePtsUs.set(effectiveSourcePtsUs)
                    overlay.setPlayerPts(effectivePresentationPtsUs)
                    val shouldUpdateCompose = if (!isPlayingRef.get() || reachedWindowEnd) {
                        lastUiPublishMs.set(0L)
                        true
                    } else {
                        val nowMs = SystemClock.elapsedRealtime()
                        shouldPublishPlayingFrameUi(nowMs, lastUiPublishMs.get()).also { publish ->
                            if (publish) lastUiPublishMs.set(nowMs)
                        }
                    }
                    if (shouldUpdateCompose) {
                        renderedSourcePtsUs = effectiveSourcePtsUs
                    }
                }
            }
        }
        val playbackListener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlayingRef.set(playing)
                isPlaying = playing
                if (!playing) {
                    lastUiPublishMs.set(0L)
                    val latest = latestRenderedSourcePtsUs.get()
                    if (latest != Long.MIN_VALUE && renderedSourcePtsUs != latest) {
                        renderedSourcePtsUs = latest
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isPlayerReady = playbackState == Player.STATE_READY
                if (playbackState == Player.STATE_ENDED) isPlaying = false
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                isPlayerReady = false
                isPlaying = false
                onPlaybackError()
            }
        }
        player.addListener(playbackListener)
        player.setVideoFrameMetadataListener(listener)
        // Install metadata observation before preparing a paused player. A very short
        // cached clip can otherwise produce its only initial frame before registration.
        if (initialStartPositionMs > 0L) {
            player.setMediaItem(MediaItem.fromUri(playable.uri), initialStartPositionMs)
        } else {
            player.setMediaItem(MediaItem.fromUri(playable.uri))
        }
        player.prepare()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                player.pause()
                isPlaying = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        lifecycleChanged.value?.invoke(true)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            player.clearVideoFrameMetadataListener(listener)
            mainHandler.removeCallbacksAndMessages(null)
            player.removeListener(playbackListener)
            player.pause()
            coordinator.unbind(bindingGeneration)
            player.release()
            playerLease?.close()
            if (playerLease != null) app?.requestVideoUriReconciliation()
            lifecycleChanged.value?.invoke(false)
        }
    }
    // Reactive seek dispatcher: reacts immediately to coordinator seek intents and initial frame
    // readiness without a 250ms polling sleep.
    LaunchedEffect(player, coordinator, bindingGeneration) {
        combine(
            coordinator.stateFlow,
            snapshotFlow { isPlayerReady to renderedSourcePtsUs },
        ) { _, readiness -> readiness }.collect { (ready, confirmedPts) ->
            if (ready && confirmedPts != null) {
                coordinator.consumePendingSeek()?.let { request ->
                    player.pause()
                    if (confirmedPts == request.sourcePtsUs) {
                        // Reuse actual metadata from this binding for a no-op seek.
                        coordinator.onFrameRendered(bindingGeneration, confirmedPts)
                    } else {
                        val presentationUs = coordinator.presentationPtsFromSource(request.sourcePtsUs)
                        player.seekTo(presentationUs / 1_000L)
                    }
                    isPlaying = false
                }
            }
        }
    }
    Column(
        modifier.fillMaxWidth().testTag("encoder-result-video"),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        val geometry = remember(playable.index) {
            VideoPresentationGeometry.fromEncoded(
                playable.index.width,
                playable.index.height,
                playable.index.rotationDegrees,
            )
        }
        val validTrackedSamples = remember(playable.timeline) {
            playable.timeline.samples.count { it.point != null }
        }
        val videoDescription = stringResource(
            R.string.encoder_result_video_description,
            validTrackedSamples,
        )
        EncoderVideoViewport(
            aspectRatio = (geometry.width.toFloat() / geometry.height.toFloat()).coerceIn(0.75f, 1.78f),
            heightCap = videoHeightCap,
            modifier = Modifier.semantics {
                    contentDescription = videoDescription
                }
                .testTag("encoder-video-player-surface"),
        ) {
            ContentFrame(
                player = player,
                modifier = Modifier.fillMaxSize(),
                surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
                contentScale = ContentScale.Fit,
                keepContentOnReset = true,
            )
            AndroidView(
                factory = { overlay },
                modifier = Modifier.fillMaxSize(),
            )
        }
        val playbackDurationUs = remember(playbackIndex) {
            EncoderPlaybackPositionMapper.playbackDurationUs(playbackIndex)
        }
        val displayedPositionUs = if (isDragging) {
            EncoderPlaybackPositionMapper.positionUs(dragFraction, playbackDurationUs)
        } else {
            renderedSourcePtsUs?.let {
                EncoderPlaybackPositionMapper.presentationPtsUs(
                    it,
                    EncoderPlaybackPositionMapper.firstSourcePtsUs(playbackIndex),
                )
            } ?: 0L
        }
        val elapsedLabel = Formatting.usToClockMs(displayedPositionUs)
        val totalLabel = remember(playbackDurationUs) {
            playbackDurationUs.takeIf { it > 0L }
                ?.let(Formatting::usToClockMs)
                ?: "—"
        }
        val positionDescription = stringResource(
            R.string.encoder_video_position,
            elapsedLabel,
            totalLabel,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val playPauseDescription = stringResource(
                if (isPlaying) R.string.selector_video_pause else R.string.selector_video_play,
            )
            FilledIconButton(
                onClick = {
                    if (isPlaying) {
                        player.pause()
                    } else {
                        val restartAtWindowStart = player.playbackState == Player.STATE_ENDED ||
                            EncoderPlaybackPositionMapper.shouldRestartFromWindowStart(
                                renderedSourcePtsUs = renderedSourcePtsUs,
                                windowStartSourcePtsUs = windowStartSourcePtsUs,
                                windowEndSourcePtsUs = windowEndSourcePtsUs,
                            )
                        if (restartAtWindowStart) {
                            player.seekTo(windowStartPositionMs)
                        }
                        if (player.isScrubbingModeEnabled) {
                            player.setScrubbingModeEnabled(false)
                        }
                        player.play()
                    }
                },
                modifier = Modifier
                    .size(48.dp)
                    .semantics { contentDescription = playPauseDescription },
            ) {
                PlayPauseIcon(isPlaying)
            }
            val timelineDescription = stringResource(R.string.encoder_video_timeline_description)
            Slider(
                value = if (isDragging) {
                    dragFraction
                } else {
                    renderedSourcePtsUs?.let {
                        EncoderPlaybackPositionMapper.fraction(it, playbackIndex)
                    } ?: 0f
                },
                onValueChange = { fraction ->
                    if (!isDragging) {
                        player.pause()
                        isPlaying = false
                        if (!player.isScrubbingModeEnabled) {
                            player.setScrubbingModeEnabled(true)
                        }
                    }
                    isDragging = true
                    val snappedSourcePtsUs = EncoderPlaybackPositionMapper.sourcePtsForFraction(fraction, playbackIndex)
                    dragFraction = EncoderPlaybackPositionMapper.fraction(snappedSourcePtsUs, playbackIndex)
                    val presentationUs = coordinator.presentationPtsFromSource(snappedSourcePtsUs)
                    player.seekTo(presentationUs / 1_000L)
                },
                onValueChangeFinished = {
                    if (player.isScrubbingModeEnabled) {
                        player.setScrubbingModeEnabled(false)
                    }
                    EncoderPlaybackPositionMapper.sourcePtsForFraction(dragFraction, playbackIndex)
                        .let(coordinator::requestSeek)
                    isDragging = false
                },
                enabled = playbackDurationUs > 0L,
                colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                valueRange = 0f..1f,
                modifier = Modifier
                    .weight(1f)
                    .semantics {
                        contentDescription = timelineDescription
                        stateDescription = positionDescription
                    },
            )
        }
        val activeOrdinal by remember(playable.repetitionSegments) {
            androidx.compose.runtime.derivedStateOf {
                activeEncoderRepetitionOrdinal(
                    playable.repetitionSegments,
                    renderedSourcePtsUs,
                )
            }
        }
        EncoderRepetitionRail(
            segments = playable.repetitionSegments,
            index = playbackIndex,
            selectedOrdinal = selectedOrdinal,
            activeOrdinal = activeOrdinal,
            onSelected = { ordinal ->
                onRepetitionSelected(ordinal)
            },
        )
        Text(
            positionDescription,
            modifier = Modifier.align(Alignment.End).testTag("encoder-video-position"),
            style = OpenJumpTypes.Timestamp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EncoderRepetitionRail(
    segments: List<EncoderRepetitionPlaybackSegment>,
    index: VideoFrameIndex,
    selectedOrdinal: Int?,
    activeOrdinal: Int?,
    onSelected: (Int) -> Unit,
) {
    val playbackDurationUs = EncoderPlaybackPositionMapper.playbackDurationUs(index)
    if (segments.isEmpty() || playbackDurationUs <= 0L) return
    val railDescription = stringResource(R.string.encoder_video_repetition_timeline_description)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .semantics { contentDescription = railDescription },
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        segments.forEach { segment ->
            val selected = segment.ordinal == selectedOrdinal
            val active = segment.ordinal == activeOrdinal
            val label = stringResource(R.string.encoder_video_repetition_label, segment.ordinal + 1)
            val accessibleLabel = stringResource(R.string.encoder_video_repetition_accessibility, segment.ordinal + 1)
            val stateLabel = listOfNotNull(
                stringResource(R.string.encoder_video_repetition_selected).takeIf { selected },
                stringResource(R.string.encoder_video_repetition_active).takeIf { active },
            ).joinToString(", ")
            FilterChip(
                selected = selected,
                onClick = { onSelected(segment.ordinal) },
                label = {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelMedium,
                        textDecoration = if (active) TextDecoration.Underline else TextDecoration.None,
                    )
                },
                colors = encoderSelectionColors(),
                border = if (active) BorderStroke(1.dp, MaterialTheme.colorScheme.onSurfaceVariant) else null,
                leadingIcon = if (selected) {
                    { Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(18.dp)) }
                } else null,
                modifier = Modifier
                    .widthIn(min = 48.dp)
                    .heightIn(min = 48.dp)
                    .testTag("encoder-video-repetition-${segment.ordinal + 1}")
                    .semantics {
                        role = Role.Tab
                        contentDescription = accessibleLabel
                        stateDescription = stateLabel
                    },
            )
        }
    }
}

private class EncoderPlaybackOverlayView(
    context: Context,
    index: VideoFrameIndex,
    private val timeline: EncoderPlaybackTimeline,
    pathColor: Int,
    pointColor: Int,
) : View(context) {
    private val pathPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = pathColor }
    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = pointColor }
    private val geometry = VideoPresentationGeometry.fromEncoded(index.width, index.height, index.rotationDegrees)
    private val sampleCount = timeline.samples.size
    private val projectedX = FloatArray(sampleCount)
    private val projectedY = FloatArray(sampleCount)
    private val usable = BooleanArray(sampleCount) { timeline.samples[it].hasUsablePoint }
    private val breaksBefore = BooleanArray(sampleCount) { timeline.samples[it].breaksPathBefore }
    private var projectedWidth: Int = -1
    private var projectedHeight: Int = -1
    private var playerPtsUs: Long = Long.MIN_VALUE

    /** Media3 presentation PTS is already normalized against the index origin. */
    fun setPlayerPts(presentationPtsUs: Long) {
        if (playerPtsUs == presentationPtsUs) return
        playerPtsUs = presentationPtsUs
        postInvalidateOnAnimation()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        ensureProjected(w, h)
    }

    private fun ensureProjected(w: Int, h: Int) {
        if (w <= 0 || h <= 0 || (w == projectedWidth && h == projectedHeight)) return
        val mapper = VideoCoordinateMapper(geometry, ViewportSize(w.toDouble(), h.toDouble()))
        val samples = timeline.samples
        for (i in 0 until sampleCount) {
            val pt = if (usable[i]) samples[i].point else null
            if (pt != null) {
                val mapped = mapper.videoToView(pt)
                projectedX[i] = mapped.x.toFloat()
                projectedY[i] = mapped.y.toFloat()
            }
        }
        projectedWidth = w
        projectedHeight = h
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (playerPtsUs == Long.MIN_VALUE || width <= 0 || height <= 0) return
        ensureProjected(width, height)
        val end = timeline.indexAtOrBefore(playerPtsUs)
        if (end < 0) return
        var hasPrev = false
        var prevX = 0f
        var prevY = 0f
        for (i in 0..end) {
            if (breaksBefore[i] || !usable[i]) {
                hasPrev = false
                continue
            }
            val cx = projectedX[i]
            val cy = projectedY[i]
            if (hasPrev) {
                canvas.drawLine(prevX, prevY, cx, cy, pathPaint)
            }
            prevX = cx
            prevY = cy
            hasPrev = true
        }
        if (usable[end]) {
            canvas.drawCircle(projectedX[end], projectedY[end], 10f, pointPaint)
        }
    }
}

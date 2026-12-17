package com.openjump.app.ui.result

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.openjump.app.OpenJumpApp
import com.openjump.app.R
import com.openjump.app.protocol.EventType
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.tracking.VideoPresentationGeometry
import com.openjump.app.ui.Formatting
import com.openjump.app.ui.selector.AnalysisExoPlayerFactory
import com.openjump.app.ui.selector.PlayPauseIcon
import com.openjump.app.ui.selector.PtsTimelineMapper
import com.openjump.app.ui.selector.SportsTimeline
import com.openjump.app.ui.selector.TimelineMarker
import com.openjump.app.ui.selector.adaptiveFrameStep
import com.openjump.app.ui.selector.frameRepeatDelayMs
import com.openjump.app.ui.selector.shouldPublishPlayingFrameUi
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.ui.titleResource
import com.openjump.app.video.VideoFrameIndex
import com.openjump.app.video.VideoFrameIndexer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

internal enum class JumpResultTab {
    SUMMARY,
    VIDEO,
}

internal enum class JumpVideoMarkerKind {
    MOVEMENT_START,
    INITIAL_CONTACT,
    TAKEOFF,
    LANDING,
    HORIZONTAL_CALIBRATION,
    HORIZONTAL_START,
    HORIZONTAL_LANDING,
}

internal data class JumpVideoMarker(
    val kind: JumpVideoMarkerKind,
    val ordinal: Int,
    val ptsUs: Long,
    val frameIndex: Int,
)

internal data class JumpVideoLoopWindow(
    val startIndex: Int,
    val endIndex: Int,
    val startPtsUs: Long,
    val endPtsUs: Long,
) {
    val durationUs: Long get() = (endPtsUs - startPtsUs).coerceAtLeast(0L)
}

internal enum class JumpVideoPhase {
    READY,
    PREPARATION,
    CONTACT,
    IN_FLIGHT,
    LANDED,
}

internal object JumpVideoPlaybackLogic {
    val SPEEDS = listOf(0.25f, 0.5f, 1.0f)
    const val DEFAULT_PAD_BEFORE_US = 350_000L
    const val DEFAULT_PAD_AFTER_US = 450_000L

    fun nearestFrameIndex(frameTimesUs: LongArray, targetPtsUs: Long): Int {
        if (frameTimesUs.isEmpty()) return 0
        var low = 0
        var high = frameTimesUs.lastIndex
        while (low < high) {
            val mid = (low + high) ushr 1
            if (frameTimesUs[mid] < targetPtsUs) low = mid + 1 else high = mid
        }
        return when {
            low == 0 -> 0
            targetPtsUs - frameTimesUs[low - 1] <= frameTimesUs[low] - targetPtsUs -> low - 1
            else -> low
        }
    }

    fun buildMarkers(model: ResultUiModel, frameTimesUs: LongArray): List<JumpVideoMarker> {
        if (frameTimesUs.isEmpty()) return emptyList()
        val horizontal = model.horizontal
        if (model.protocolId == ProtocolId.HORIZONTAL && horizontal != null) {
            val calIdx = horizontal.calibration.frameIndex.coerceIn(frameTimesUs.indices)
            val startIdx = nearestFrameIndex(frameTimesUs, horizontal.startPoint.ptsUs)
            val landIdx = nearestFrameIndex(frameTimesUs, horizontal.landingHeel.ptsUs)
            return listOf(
                JumpVideoMarker(
                    kind = JumpVideoMarkerKind.HORIZONTAL_CALIBRATION,
                    ordinal = 0,
                    ptsUs = frameTimesUs[calIdx],
                    frameIndex = calIdx,
                ),
                JumpVideoMarker(
                    kind = JumpVideoMarkerKind.HORIZONTAL_START,
                    ordinal = 0,
                    ptsUs = frameTimesUs[startIdx],
                    frameIndex = startIdx,
                ),
                JumpVideoMarker(
                    kind = JumpVideoMarkerKind.HORIZONTAL_LANDING,
                    ordinal = 0,
                    ptsUs = frameTimesUs[landIdx],
                    frameIndex = landIdx,
                ),
            ).sortedWith(compareBy<JumpVideoMarker> { it.ptsUs }.thenBy { it.kind.ordinal })
        }
        return model.events
            .map { event ->
                val idx = nearestFrameIndex(frameTimesUs, event.ptsUs)
                JumpVideoMarker(
                    kind = event.type.toMarkerKind(),
                    ordinal = event.ordinal,
                    ptsUs = frameTimesUs[idx],
                    frameIndex = idx,
                )
            }
            .sortedWith(compareBy<JumpVideoMarker> { it.ptsUs }.thenBy { it.ordinal }.thenBy { it.kind.ordinal })
    }

    fun computeLoopWindow(
        markers: List<JumpVideoMarker>,
        frameTimesUs: LongArray,
        padBeforeUs: Long = DEFAULT_PAD_BEFORE_US,
        padAfterUs: Long = DEFAULT_PAD_AFTER_US,
    ): JumpVideoLoopWindow? {
        if (markers.isEmpty() || frameTimesUs.size < 2) return null
        val jumpAnchors = markers
            .filterNot { it.kind == JumpVideoMarkerKind.HORIZONTAL_CALIBRATION }
            .ifEmpty { markers }
        val firstAnchorPts = jumpAnchors.minOf { it.ptsUs }
        val lastAnchorPts = jumpAnchors.maxOf { it.ptsUs }
        val startTarget = (firstAnchorPts - padBeforeUs).coerceAtLeast(frameTimesUs.first())
        val endTarget = (lastAnchorPts + padAfterUs).coerceAtMost(frameTimesUs.last())
        val startIndex = nearestFrameIndex(frameTimesUs, startTarget)
        val rawEndIndex = nearestFrameIndex(frameTimesUs, endTarget)
        val endIndex = if (rawEndIndex <= startIndex) {
            (startIndex + 1).coerceAtMost(frameTimesUs.lastIndex)
        } else {
            rawEndIndex
        }
        return JumpVideoLoopWindow(
            startIndex = startIndex,
            endIndex = endIndex,
            startPtsUs = frameTimesUs[startIndex],
            endPtsUs = frameTimesUs[endIndex],
        )
    }

    fun initialFocusFrameIndex(markers: List<JumpVideoMarker>, frameTimesUs: LongArray): Int {
        if (frameTimesUs.isEmpty()) return 0
        val primary = markers.firstOrNull {
            it.kind == JumpVideoMarkerKind.TAKEOFF || it.kind == JumpVideoMarkerKind.HORIZONTAL_START
        } ?: markers.firstOrNull()
        return primary?.frameIndex?.coerceIn(frameTimesUs.indices) ?: 0
    }

    fun resolvePhase(currentPtsUs: Long, markers: List<JumpVideoMarker>): JumpVideoPhase? {
        if (markers.isEmpty()) return null
        val hStart = markers.firstOrNull { it.kind == JumpVideoMarkerKind.HORIZONTAL_START }
        val hLand = markers.firstOrNull { it.kind == JumpVideoMarkerKind.HORIZONTAL_LANDING }
        if (hStart != null && hLand != null) {
            return when {
                currentPtsUs < hStart.ptsUs -> JumpVideoPhase.READY
                currentPtsUs < hLand.ptsUs -> JumpVideoPhase.IN_FLIGHT
                else -> JumpVideoPhase.LANDED
            }
        }
        val relevant = markers.filter {
            it.kind == JumpVideoMarkerKind.MOVEMENT_START ||
                it.kind == JumpVideoMarkerKind.INITIAL_CONTACT ||
                it.kind == JumpVideoMarkerKind.TAKEOFF ||
                it.kind == JumpVideoMarkerKind.LANDING
        }
        if (relevant.isEmpty()) return null
        if (currentPtsUs < relevant.first().ptsUs) return JumpVideoPhase.READY
        var lastPassedIndex = -1
        for (i in relevant.indices) {
            if (relevant[i].ptsUs <= currentPtsUs) {
                lastPassedIndex = i
            } else {
                break
            }
        }
        if (lastPassedIndex < 0) return JumpVideoPhase.READY
        val lastPassed = relevant[lastPassedIndex]
        val hasLaterTakeoff = relevant.drop(lastPassedIndex + 1).any { it.kind == JumpVideoMarkerKind.TAKEOFF }
        return when (lastPassed.kind) {
            JumpVideoMarkerKind.MOVEMENT_START -> JumpVideoPhase.PREPARATION
            JumpVideoMarkerKind.INITIAL_CONTACT -> JumpVideoPhase.CONTACT
            JumpVideoMarkerKind.TAKEOFF -> JumpVideoPhase.IN_FLIGHT
            JumpVideoMarkerKind.LANDING -> if (hasLaterTakeoff) JumpVideoPhase.CONTACT else JumpVideoPhase.LANDED
            else -> null
        }
    }

    fun presentationPositionMs(sourcePtsUs: Long, firstSourcePtsUs: Long): Long =
        ((sourcePtsUs - firstSourcePtsUs).coerceAtLeast(0L)) / 1_000L

    fun sourcePtsFromPresentation(presentationPtsUs: Long, firstSourcePtsUs: Long): Long =
        firstSourcePtsUs + presentationPtsUs.coerceAtLeast(0L)

    /** Cycles playback speed cleanly from real time into deeper slow-motion: 1× -> 0.5× -> 0.25× -> 1×. */
    fun nextSpeed(current: Float): Float = when {
        abs(current - 1.0f) < 0.01f -> 0.5f
        abs(current - 0.5f) < 0.01f -> 0.25f
        else -> 1.0f
    }

    fun formatSpeedLabel(speed: Float): String = when {
        abs(speed - 0.25f) < 0.01f -> "0.25×"
        abs(speed - 0.5f) < 0.01f -> "0.5×"
        abs(speed - 1.0f) < 0.01f -> "1×"
        else -> "${speed}×"
    }

    fun formatLoopDurationShort(durationUs: Long, locale: Locale = Locale.getDefault()): String {
        val seconds = durationUs.coerceAtLeast(0L) / 1_000_000.0
        return String.format(locale, "%.2f s", seconds)
    }

    private fun EventType.toMarkerKind(): JumpVideoMarkerKind = when (this) {
        EventType.MOVEMENT_START -> JumpVideoMarkerKind.MOVEMENT_START
        EventType.INITIAL_CONTACT -> JumpVideoMarkerKind.INITIAL_CONTACT
        EventType.TAKEOFF -> JumpVideoMarkerKind.TAKEOFF
        EventType.LANDING -> JumpVideoMarkerKind.LANDING
    }
}

/**
 * Checks on [Dispatchers.IO] whether [videoUri] still resolves to a readable video source while
 * retaining a temporary grant lease. Returns `false` synchronously when [videoUri] is blank.
 */
@Composable
internal fun rememberJumpVideoReadable(
    videoUri: String?,
    knownIndex: VideoFrameIndex? = null,
): Boolean {
    val context = LocalContext.current
    val app = context.applicationContext as? OpenJumpApp
    var readable by remember(videoUri, knownIndex) {
        mutableStateOf(knownIndex != null && !videoUri.isNullOrBlank())
    }
    LaunchedEffect(videoUri, knownIndex, app) {
        val uriText = videoUri?.trim()
        if (uriText.isNullOrEmpty()) {
            readable = false
            return@LaunchedEffect
        }
        // When we already hold an in-memory VideoFrameIndex from the active session, skip the
        // redundant ContentResolver probe and avoid triggering a 3-table grant reconciliation.
        if (knownIndex != null) {
            readable = true
            return@LaunchedEffect
        }
        val lease = app?.videoUriGrantReconciler?.registerOwner(setOf(uriText))
        try {
            readable = VideoExportShareHelper.isSourceReadable(context, uriText)
        } finally {
            lease?.close()
        }
    }
    return readable
}

/**
 * Shared result body that automatically upgrades to a `Summary | Video` tabbed layout whenever
 * the jump's source video is available and readable on the device. Pre-indexes the video in the
 * background while the user inspects Summary so entering Video is instant.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JumpResultTabbedContent(
    model: ResultUiModel,
    modifier: Modifier = Modifier,
    knownVideoIndex: VideoFrameIndex? = null,
    flowProgress: @Composable () -> Unit = {},
    benchmark: JumpResultBenchmark? = null,
    actions: @Composable () -> Unit = {},
    onNoteChange: ((String) -> Unit)? = null,
    noteEnabled: Boolean = true,
    onNoteEdit: (() -> Unit)? = null,
    onNoteDelete: (() -> Unit)? = null,
    showNotes: Boolean = true,
    athleteName: String? = null,
) {
    val context = LocalContext.current
    val app = remember(context.applicationContext) { context.applicationContext as? OpenJumpApp }
    val videoReadable = rememberJumpVideoReadable(model.videoUri, knownVideoIndex)
    if (!videoReadable) {
        ResultContent(
            model = model,
            modifier = modifier,
            flowProgress = flowProgress,
            benchmark = benchmark,
            actions = actions,
            onNoteChange = onNoteChange,
            noteEnabled = noteEnabled,
            onNoteEdit = onNoteEdit,
            onNoteDelete = onNoteDelete,
            showNotes = showNotes,
            athleteName = athleteName,
        )
        return
    }

    var selectedTab by rememberSaveable(model.videoUri) { mutableStateOf(JumpResultTab.SUMMARY) }
    var retainedVideoIndex by remember(model.videoUri, knownVideoIndex) { mutableStateOf(knownVideoIndex) }

    // Silently pre-index on IO while the user views Summary so opening Video has zero loading flash.
    LaunchedEffect(model.videoUri, knownVideoIndex, videoReadable) {
        if (!videoReadable || retainedVideoIndex != null) return@LaunchedEffect
        val uriText = model.videoUri?.trim()
        if (uriText.isNullOrEmpty()) return@LaunchedEffect
        val lease = app?.videoUriGrantReconciler?.registerOwner(setOf(uriText))
        try {
            val preloaded = withContext(Dispatchers.IO) {
                runCatching {
                    val uri = Uri.parse(uriText)
                    check(!uri.scheme.isNullOrBlank()) { "Invalid video URI" }
                    VideoFrameIndexer.indexFromUri(context, uri)
                }.getOrElse { error ->
                    if (error is CancellationException) throw error
                    null
                }
            }
            if (preloaded != null && retainedVideoIndex == null) {
                retainedVideoIndex = preloaded
            }
        } finally {
            lease?.close()
            if (lease != null) app.requestVideoUriReconciliation()
        }
    }

    val pagerState = rememberPagerState(
        initialPage = selectedTab.ordinal,
        pageCount = { JumpResultTab.entries.size },
    )
    var programmaticTargetPage by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(selectedTab) {
        val target = selectedTab.ordinal
        if (pagerState.currentPage != target || pagerState.currentPageOffsetFraction != 0f) {
            programmaticTargetPage = target
            try {
                pagerState.animateScrollToPage(target)
            } finally {
                if (programmaticTargetPage == target) programmaticTargetPage = null
            }
        }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage to pagerState.isScrollInProgress }
            .collect { (settled, scrolling) ->
                if (scrolling) return@collect
                val pending = programmaticTargetPage
                if (pending != null && settled != pending) return@collect
                val settledTab = JumpResultTab.entries.getOrElse(settled) { JumpResultTab.SUMMARY }
                if (settledTab != selectedTab) {
                    selectedTab = settledTab
                }
            }
    }

    Column(modifier = modifier.fillMaxSize()) {
        PrimaryTabRow(
            selectedTabIndex = selectedTab.ordinal,
            containerColor = MaterialTheme.colorScheme.surface,
            modifier = Modifier.testTag("jump-result-tabs"),
        ) {
            Tab(
                selected = selectedTab == JumpResultTab.SUMMARY,
                onClick = { selectedTab = JumpResultTab.SUMMARY },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("jump-result-tab-summary"),
                text = {
                    Text(
                        stringResource(R.string.encoder_result_tab_summary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
            Tab(
                selected = selectedTab == JumpResultTab.VIDEO,
                onClick = { selectedTab = JumpResultTab.VIDEO },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("jump-result-tab-video"),
                text = {
                    Text(
                        stringResource(R.string.encoder_result_tab_video),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            // Keep swipe on Summary -> Video, but disable horizontal pager drag on Video so
            // scrubbing SportsTimeline or scrolling event pills never fights the pager.
            userScrollEnabled = selectedTab == JumpResultTab.SUMMARY,
        ) { page ->
            when (JumpResultTab.entries[page]) {
                JumpResultTab.SUMMARY -> ResultContent(
                    model = model,
                    modifier = Modifier.fillMaxSize(),
                    flowProgress = flowProgress,
                    benchmark = benchmark,
                    actions = actions,
                    onNoteChange = onNoteChange,
                    noteEnabled = noteEnabled,
                    onNoteEdit = onNoteEdit,
                    onNoteDelete = onNoteDelete,
                    showNotes = showNotes,
                    athleteName = athleteName,
                )

                JumpResultTab.VIDEO -> {
                    val mountPlayer = selectedTab == JumpResultTab.VIDEO || pagerState.currentPage == JumpResultTab.VIDEO.ordinal
                    if (mountPlayer) {
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            // Give portrait jump footage generous height while keeping the unified
                            // control deck + event dock visible without vertical scrolling on typical phones.
                            val videoHeightCap = (maxHeight - 252.dp).coerceIn(220.dp, 460.dp)
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState()),
                                contentAlignment = Alignment.TopCenter,
                            ) {
                                JumpResultVideoPlayer(
                                    model = model,
                                    knownIndex = retainedVideoIndex,
                                    onIndexReady = { retainedVideoIndex = it },
                                    videoHeightCap = videoHeightCap,
                                    modifier = Modifier
                                        .widthIn(max = 760.dp)
                                        .fillMaxWidth()
                                        .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.sm),
                                )
                            }
                        }
                    } else {
                        Box(Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

private sealed interface JumpVideoLoadState {
    data object Loading : JumpVideoLoadState
    data class Ready(
        val uri: Uri,
        val index: VideoFrameIndex,
        val mapper: PtsTimelineMapper,
        val markers: List<JumpVideoMarker>,
        val loopWindow: JumpVideoLoopWindow?,
    ) : JumpVideoLoadState

    data object Unavailable : JumpVideoLoadState
}

/**
 * Unified pro-grade Media3 jump video inspector:
 * - Responsive cinema viewport (tap-to-play/pause, non-obstructive phase & telemetry HUD)
 * - Tactile [SportsTimeline] with colored event pins and highlighted jump loop span
 * - Single-row centered transport: Speed cycle pill (1× / 0.5× / 0.25×), FPS-adaptive
 *   long-press ±1 frame steppers, Play/Pause hero button, and Jump Loop toggle
 * - Integrated timestamped quick-jump buttons for every marked protocol event
 */
@Composable
internal fun JumpResultVideoPlayer(
    model: ResultUiModel,
    modifier: Modifier = Modifier,
    knownIndex: VideoFrameIndex? = null,
    onIndexReady: ((VideoFrameIndex) -> Unit)? = null,
    videoHeightCap: Dp = 320.dp,
) {
    val context = LocalContext.current
    val app = context.applicationContext as? OpenJumpApp
    val videoUri = model.videoUri?.trim()
    var retryToken by remember(videoUri) { mutableIntStateOf(0) }

    val synchronousPair = remember(videoUri, knownIndex) {
        if (knownIndex == null || videoUri.isNullOrEmpty()) {
            null
        } else {
            runCatching {
                Uri.parse(videoUri).also { uri ->
                    check(!uri.scheme.isNullOrBlank()) { "Invalid video URI" }
                } to knownIndex
            }.getOrNull()
        }
    }
    var indexedPair by remember(videoUri, knownIndex, retryToken) {
        mutableStateOf(if (retryToken == 0) synchronousPair else null)
    }
    var indexingFailed by remember(videoUri, knownIndex, retryToken) { mutableStateOf(false) }

    LaunchedEffect(videoUri, knownIndex, retryToken) {
        if (synchronousPair != null && retryToken == 0) {
            indexedPair = synchronousPair
            indexingFailed = false
            return@LaunchedEffect
        }
        indexingFailed = false
        if (videoUri.isNullOrEmpty()) {
            indexedPair = null
            indexingFailed = true
            return@LaunchedEffect
        }
        val lease = app?.videoUriGrantReconciler?.registerOwner(setOf(videoUri))
        try {
            val resolved = withContext(Dispatchers.IO) {
                val parsedUri = runCatching {
                    Uri.parse(videoUri).also { uri ->
                        check(!uri.scheme.isNullOrBlank()) { "Invalid video URI" }
                    }
                }.getOrNull() ?: return@withContext null

                runCatching {
                    val index = knownIndex ?: VideoFrameIndexer.indexFromUri(context, parsedUri)
                    parsedUri to index
                }.getOrElse { error ->
                    if (error is CancellationException) throw error
                    null
                }
            }
            if (resolved == null) {
                indexedPair = null
                indexingFailed = true
            } else {
                indexedPair = resolved
                onIndexReady?.invoke(resolved.second)
            }
        } finally {
            lease?.close()
            if (lease != null) app.requestVideoUriReconciliation()
        }
    }

    val loadState: JumpVideoLoadState = remember(indexedPair, indexingFailed, model.events, model.horizontal) {
        when {
            indexingFailed -> JumpVideoLoadState.Unavailable
            indexedPair == null -> JumpVideoLoadState.Loading
            else -> {
                val (uri, index) = indexedPair!!
                val mapper = PtsTimelineMapper(index.frameTimesUs)
                val markers = JumpVideoPlaybackLogic.buildMarkers(model, index.frameTimesUs)
                val loopWindow = JumpVideoPlaybackLogic.computeLoopWindow(markers, index.frameTimesUs)
                JumpVideoLoadState.Ready(
                    uri = uri,
                    index = index,
                    mapper = mapper,
                    markers = markers,
                    loopWindow = loopWindow,
                )
            }
        }
    }

    when (val current = loadState) {
        JumpVideoLoadState.Loading -> {
            // Delay spinner 250ms so fast local indexing never flashes "Preparing video…".
            var revealSpinner by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                delay(250L)
                revealSpinner = true
            }
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .height(videoHeightCap.coerceAtMost(320.dp)),
                shape = ShapeTokens.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                if (revealSpinner) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(Spacing.lg),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(Spacing.sm))
                        Text(
                            text = stringResource(R.string.selector_video_loading),
                            style = OpenJumpTypes.Secondary,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        JumpVideoLoadState.Unavailable -> {
            Surface(
                modifier = modifier.fillMaxWidth(),
                shape = ShapeTokens.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(Spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stringResource(R.string.result_video_unavailable),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = { retryToken++ },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.common_retry))
                    }
                }
            }
        }

        is JumpVideoLoadState.Ready -> {
            JumpReadyVideoPlayer(
                ready = current,
                videoHeightCap = videoHeightCap,
                modifier = modifier,
                onPlaybackError = { indexingFailed = true },
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun JumpReadyVideoPlayer(
    ready: JumpVideoLoadState.Ready,
    videoHeightCap: Dp,
    modifier: Modifier = Modifier,
    onPlaybackError: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as? OpenJumpApp
    val lifecycleOwner = LocalLifecycleOwner.current
    val frameTimesUs = ready.index.frameTimesUs
    val firstSourcePtsUs = frameTimesUs.first()
    val totalDurationUs = (frameTimesUs.last() - firstSourcePtsUs).coerceAtLeast(0L)
    val videoFps = remember(ready.index) {
        ready.index.detectedFps.takeIf { it > 0 }?.toDouble()
    }
    val initialFrameIndex = remember(ready) {
        JumpVideoPlaybackLogic.initialFocusFrameIndex(ready.markers, frameTimesUs)
    }

    var currentFrameIndex by remember(ready) { mutableIntStateOf(initialFrameIndex) }
    var previewFrameIndex by remember(ready) { mutableStateOf<Int?>(null) }
    var isPlaying by remember(ready) { mutableStateOf(false) }
    var playbackSpeed by rememberSaveable(ready.uri.toString()) { mutableFloatStateOf(1.0f) }
    var loopJumpOnly by rememberSaveable(ready.uri.toString()) {
        mutableStateOf(ready.loopWindow != null)
    }

    val player = remember(ready.uri) {
        AnalysisExoPlayerFactory.create(context, disableAudio = false).apply {
            playWhenReady = false
            repeatMode = Player.REPEAT_MODE_OFF
        }
    }

    val loopJumpState = rememberUpdatedState(loopJumpOnly)
    val loopWindowState = rememberUpdatedState(ready.loopWindow)

    fun seekToFrame(targetIndex: Int, pauseFirst: Boolean) {
        val clamped = targetIndex.coerceIn(frameTimesUs.indices)
        if (pauseFirst) {
            player.pause()
            isPlaying = false
        }
        currentFrameIndex = clamped
        val posMs = JumpVideoPlaybackLogic.presentationPositionMs(frameTimesUs[clamped], firstSourcePtsUs)
        player.seekTo(posMs)
    }

    fun togglePlayback() {
        if (player.isPlaying) {
            player.pause()
        } else {
            val activeLoop = ready.loopWindow
            val activeIndex = previewFrameIndex ?: currentFrameIndex
            if (loopJumpOnly && activeLoop != null) {
                val outsideLoop = activeIndex < activeLoop.startIndex || activeIndex >= activeLoop.endIndex
                if (outsideLoop) {
                    seekToFrame(activeLoop.startIndex, pauseFirst = false)
                }
            } else if (activeIndex >= frameTimesUs.lastIndex || player.playbackState == Player.STATE_ENDED) {
                seekToFrame(0, pauseFirst = false)
            }
            player.playbackParameters = PlaybackParameters(playbackSpeed)
            player.play()
        }
    }

    LaunchedEffect(player, playbackSpeed) {
        player.playbackParameters = PlaybackParameters(playbackSpeed)
    }

    DisposableEffect(player, lifecycleOwner, ready, app) {
        val playerLease = app?.videoUriGrantReconciler?.registerOwner(setOf(ready.uri.toString()))
        val mainHandler = Handler(Looper.getMainLooper())
        val latestRenderedIdx = java.util.concurrent.atomic.AtomicInteger(initialFrameIndex)
        val isPlayingRef = java.util.concurrent.atomic.AtomicBoolean(false)
        val lastUiPublishMs = java.util.concurrent.atomic.AtomicLong(0L)
        val frameListener = VideoFrameMetadataListener { presentationPtsUs, _, _, _ ->
            val sourcePtsUs = JumpVideoPlaybackLogic.sourcePtsFromPresentation(presentationPtsUs, firstSourcePtsUs)
            val idx = JumpVideoPlaybackLogic.nearestFrameIndex(frameTimesUs, sourcePtsUs)
            val activeLoop = loopWindowState.value
            val needsLoopWrap = loopJumpState.value && activeLoop != null && sourcePtsUs >= activeLoop.endPtsUs
            val prevIdx = latestRenderedIdx.getAndSet(idx)
            if (needsLoopWrap) {
                lastUiPublishMs.set(SystemClock.elapsedRealtime())
                mainHandler.post {
                    if (currentFrameIndex != idx) currentFrameIndex = idx
                    if (activeLoop != null && player.isPlaying) {
                        val startMs = JumpVideoPlaybackLogic.presentationPositionMs(activeLoop.startPtsUs, firstSourcePtsUs)
                        player.seekTo(startMs)
                    }
                }
            } else if (idx != prevIdx) {
                val shouldPost = if (isPlayingRef.get()) {
                    val nowMs = SystemClock.elapsedRealtime()
                    shouldPublishPlayingFrameUi(nowMs, lastUiPublishMs.get()).also { publish ->
                        if (publish) lastUiPublishMs.set(nowMs)
                    }
                } else {
                    lastUiPublishMs.set(0L)
                    true
                }
                if (shouldPost) {
                    mainHandler.post {
                        if (currentFrameIndex != idx) currentFrameIndex = idx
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
                    val latest = latestRenderedIdx.get()
                    if (currentFrameIndex != latest) currentFrameIndex = latest
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    val activeLoop = loopWindowState.value
                    if (loopJumpState.value && activeLoop != null) {
                        val startMs = JumpVideoPlaybackLogic.presentationPositionMs(activeLoop.startPtsUs, firstSourcePtsUs)
                        player.seekTo(startMs)
                        player.play()
                    } else {
                        isPlaying = false
                    }
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                isPlaying = false
                onPlaybackError()
            }
        }
        player.addListener(playbackListener)
        player.setVideoFrameMetadataListener(frameListener)
        val initialPosMs = JumpVideoPlaybackLogic.presentationPositionMs(frameTimesUs[initialFrameIndex], firstSourcePtsUs)
        player.setMediaItem(MediaItem.fromUri(ready.uri), initialPosMs)
        player.playbackParameters = PlaybackParameters(playbackSpeed)
        player.prepare()

        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                player.pause()
                isPlaying = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            player.clearVideoFrameMetadataListener(frameListener)
            mainHandler.removeCallbacksAndMessages(null)
            player.removeListener(playbackListener)
            player.pause()
            player.release()
            playerLease?.close()
            if (playerLease != null) app.requestVideoUriReconciliation()
        }
    }

    // Low-frequency fallback loop guard (only active while playing with jump loop ON).
    LaunchedEffect(player, isPlaying, loopJumpOnly, ready.loopWindow) {
        val activeLoop = ready.loopWindow
        if (!isPlaying || !loopJumpOnly || activeLoop == null) return@LaunchedEffect
        while (isActive && player.isPlaying) {
            val sourcePtsUs = JumpVideoPlaybackLogic.sourcePtsFromPresentation(
                player.currentPosition * 1_000L,
                firstSourcePtsUs,
            )
            if (sourcePtsUs >= activeLoop.endPtsUs) {
                val startMs = JumpVideoPlaybackLogic.presentationPositionMs(activeLoop.startPtsUs, firstSourcePtsUs)
                player.seekTo(startMs)
            }
            delay(60L)
        }
    }

    val displayedIndex = previewFrameIndex ?: currentFrameIndex
    val displayedPtsUs = frameTimesUs[displayedIndex.coerceIn(frameTimesUs.indices)]
    val elapsedUs = (displayedPtsUs - firstSourcePtsUs).coerceAtLeast(0L)
    val activePhase = remember(displayedPtsUs, ready.markers) {
        JumpVideoPlaybackLogic.resolvePhase(displayedPtsUs, ready.markers)
    }

    val markerCountsByKind = remember(ready.markers) {
        ready.markers.groupingBy { it.kind }.eachCount()
    }
    val warningColor = OpenJumpTheme.colors.warning
    val dataBlueColor = OpenJumpTheme.colors.dataBlue
    val primaryColor = MaterialTheme.colorScheme.primary
    val positiveColor = OpenJumpTheme.colors.positive
    val markerColors = remember(warningColor, dataBlueColor, primaryColor, positiveColor) {
        mapOf(
            JumpVideoMarkerKind.MOVEMENT_START to warningColor,
            JumpVideoMarkerKind.HORIZONTAL_CALIBRATION to warningColor,
            JumpVideoMarkerKind.INITIAL_CONTACT to dataBlueColor,
            JumpVideoMarkerKind.TAKEOFF to primaryColor,
            JumpVideoMarkerKind.HORIZONTAL_START to primaryColor,
            JumpVideoMarkerKind.LANDING to positiveColor,
            JumpVideoMarkerKind.HORIZONTAL_LANDING to positiveColor,
        )
    }
    val resolvedLabels = ready.markers.map { marker ->
        markerDisplayLabel(marker, markerCountsByKind[marker.kind] ?: 1)
    }
    val timelineMarkers = remember(ready.markers, resolvedLabels, markerColors) {
        ready.markers.mapIndexed { i, marker ->
            TimelineMarker(
                ptsUs = marker.ptsUs,
                label = resolvedLabels[i],
                color = markerColors[marker.kind] ?: primaryColor,
            )
        }
    }

    val geometry = remember(ready.index) {
        VideoPresentationGeometry.fromEncoded(
            ready.index.width,
            ready.index.height,
            ready.index.rotationDegrees,
        )
    }
    val aspectRatio = (geometry.width.toFloat() / geometry.height.toFloat()).coerceIn(0.56f, 1.78f)
    val speedLabel = JumpVideoPlaybackLogic.formatSpeedLabel(playbackSpeed)
    val isSlowMo = playbackSpeed < 0.99f
    val playPauseDesc = stringResource(
        if (isPlaying) R.string.selector_pause_video else R.string.selector_play_video,
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("jump-result-video-player"),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        // 1. Cinema Viewport — generous responsive framing, tap-to-play/pause, clean top HUD scrim.
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = ShapeTokens.large,
            color = Color.Black,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClickLabel = playPauseDesc,
                        onClick = ::togglePlayback,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                val naturalHeight = maxWidth / aspectRatio
                val frameModifier = if (naturalHeight > videoHeightCap) {
                    Modifier.height(videoHeightCap).aspectRatio(aspectRatio)
                } else {
                    Modifier.fillMaxWidth().aspectRatio(aspectRatio)
                }
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(modifier = frameModifier) {
                        ContentFrame(
                            player = player,
                            modifier = Modifier.fillMaxSize(),
                            surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
                            contentScale = ContentScale.Fit,
                            keepContentOnReset = true,
                        )
                    }

                    // Top gradient scrim keeps HUD legible over bright skies or gym windows.
                    val topScrimBrush = remember {
                        Brush.verticalGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.52f), Color.Transparent),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(52.dp)
                            .background(topScrimBrush),
                    )

                    // Top-left: live biomechanical phase pill with colored semantic dot.
                    activePhase?.let { phase ->
                        val phaseTint = when (phase) {
                            JumpVideoPhase.IN_FLIGHT -> Color(0xFF7BE3C7)
                            JumpVideoPhase.LANDED -> Color(0xFF9DE8A6)
                            JumpVideoPhase.CONTACT -> Color(0xFF8CC8FF)
                            JumpVideoPhase.PREPARATION -> Color(0xFFFFD180)
                            JumpVideoPhase.READY -> Color.White.copy(alpha = 0.85f)
                        }
                        Surface(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(Spacing.sm),
                            shape = ShapeTokens.full,
                            color = Color.Black.copy(alpha = 0.62f),
                            contentColor = Color.White,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(phaseTint),
                                )
                                Text(
                                    text = phaseDisplayLabel(phase),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = phaseTint,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    // Top-right: crisp tabular frame & clock telemetry (+ slow-mo indicator when < 1×).
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(Spacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isSlowMo) {
                            Surface(
                                shape = ShapeTokens.full,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.90f),
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ) {
                                Text(
                                    text = speedLabel,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                )
                            }
                        }
                        Surface(
                            shape = ShapeTokens.full,
                            color = Color.Black.copy(alpha = 0.62f),
                            contentColor = Color.White,
                        ) {
                            Text(
                                text = "F${displayedIndex + 1}/${frameTimesUs.size} · ${Formatting.usToClockMs(elapsedUs)}",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = Color.White.copy(alpha = 0.92f),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // 2. Unified Pro Control Deck — timeline, centered transport, and event quick-jump dock in one surface.
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = ShapeTokens.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                // 2A. Attached SportsTimeline + slim tabular time/loop readout
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val elapsedLabel = Formatting.usToClockMs(elapsedUs)
                    val totalDurationLabel = remember(totalDurationUs) { Formatting.usToClockMs(totalDurationUs) }
                    val highlightedLoopRange = remember(loopJumpOnly, ready.loopWindow) {
                        val win = ready.loopWindow
                        if (loopJumpOnly && win != null) win.startPtsUs to win.endPtsUs else null
                    }
                    val loopDurationShort = remember(ready.loopWindow) {
                        ready.loopWindow?.let { JumpVideoPlaybackLogic.formatLoopDurationShort(it.durationUs) }
                    }
                    SportsTimeline(
                        mapper = ready.mapper,
                        selectedIndex = displayedIndex,
                        enabled = true,
                        markers = timelineMarkers,
                        onPreviewFrame = { previewFrameIndex = it },
                        onScrubStart = {
                            if (player.isPlaying) {
                                player.pause()
                                isPlaying = false
                            }
                        },
                        onScrubToFrame = { idx -> seekToFrame(idx, pauseFirst = false) },
                        onScrubEnd = { previewFrameIndex = null },
                        selectedTimeLabel = elapsedLabel,
                        highlightedRangePtsUs = highlightedLoopRange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .testTag("jump-result-video-timeline"),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = elapsedLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (loopJumpOnly && loopDurationShort != null) {
                            Text(
                                text = "${stringResource(R.string.result_video_loop_jump)} · $loopDurationShort",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Medium,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Text(
                                text = totalDurationLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // 2B. Single-row balanced transport: [Speed]  [←  ▶  →]  [Loop]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Left: compact 1-tap slow-motion speed pill
                    val speedDesc = stringResource(R.string.result_video_speed_option, speedLabel)
                    Surface(
                        onClick = { playbackSpeed = JumpVideoPlaybackLogic.nextSpeed(playbackSpeed) },
                        shape = ShapeTokens.full,
                        color = if (isSlowMo) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = if (isSlowMo) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        border = if (isSlowMo) {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                        } else {
                            null
                        },
                        modifier = Modifier
                            .widthIn(min = 56.dp)
                            .heightIn(min = 48.dp)
                            .semantics {
                                contentDescription = speedDesc
                                role = Role.Button
                            }
                            .testTag("jump-result-video-speed"),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = speedLabel,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum",
                                ),
                            )
                        }
                    }

                    // Center: frame-accurate transport cluster (tap = ±1 frame, long-press = FPS-adaptive repeat)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val prevDesc = stringResource(R.string.selector_previous_frame_description)
                        val nextDesc = stringResource(R.string.selector_next_frame_description)
                        val canStepBack = displayedIndex > 0
                        val canStepForward = displayedIndex < frameTimesUs.lastIndex

                        JumpFrameStepButton(
                            forward = false,
                            contentDescription = prevDesc,
                            enabled = canStepBack,
                            fps = videoFps,
                            onStepFrames = { delta ->
                                seekToFrame(currentFrameIndex + delta, pauseFirst = true)
                            },
                        )
                        FilledIconButton(
                            onClick = ::togglePlayback,
                            modifier = Modifier
                                .size(52.dp)
                                .semantics { contentDescription = playPauseDesc }
                                .testTag("jump-result-video-play-pause"),
                        ) {
                            PlayPauseIcon(isPlaying)
                        }
                        JumpFrameStepButton(
                            forward = true,
                            contentDescription = nextDesc,
                            enabled = canStepForward,
                            fps = videoFps,
                            onStepFrames = { delta ->
                                seekToFrame(currentFrameIndex + delta, pauseFirst = true)
                            },
                        )
                    }

                    // Right: compact Jump Loop toggle pill (or symmetric spacer if no markers)
                    if (ready.loopWindow != null) {
                        val loopLabel = stringResource(
                            if (loopJumpOnly) R.string.result_video_loop_jump else R.string.result_video_full_clip,
                        )
                        Surface(
                            onClick = { loopJumpOnly = !loopJumpOnly },
                            shape = ShapeTokens.full,
                            color = if (loopJumpOnly) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            contentColor = if (loopJumpOnly) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            border = if (loopJumpOnly) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                            } else {
                                null
                            },
                            modifier = Modifier
                                .widthIn(min = 56.dp)
                                .heightIn(min = 48.dp)
                                .semantics {
                                    contentDescription = loopLabel
                                    stateDescription = loopLabel
                                    role = Role.Switch
                                }
                                .testTag("jump-result-video-loop"),
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_refresh),
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    } else {
                        Spacer(Modifier.width(56.dp))
                    }
                }

                // 2C. Integrated Timestamped Event Quick-Jump Dock (no extra scroll needed!)
                if (ready.markers.isNotEmpty()) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    )
                    if (ready.markers.size <= 3) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("jump-result-video-markers"),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            ready.markers.forEachIndexed { i, marker ->
                                JumpMarkerQuickButton(
                                    label = resolvedLabels[i],
                                    timestampLabel = Formatting.usToClockMs(
                                        (marker.ptsUs - firstSourcePtsUs).coerceAtLeast(0L),
                                    ),
                                    dotColor = markerColors[marker.kind] ?: primaryColor,
                                    active = abs(displayedIndex - marker.frameIndex) <= 1,
                                    onClick = { seekToFrame(marker.frameIndex, pauseFirst = true) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    } else {
                        LazyRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("jump-result-video-markers"),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                            contentPadding = PaddingValues(vertical = 1.dp),
                        ) {
                            items(
                                items = ready.markers,
                                key = { "${it.kind.name}-${it.ordinal}-${it.frameIndex}" },
                            ) { marker ->
                                val label = markerDisplayLabel(marker, markerCountsByKind[marker.kind] ?: 1)
                                JumpMarkerQuickButton(
                                    label = label,
                                    timestampLabel = Formatting.usToClockMs(
                                        (marker.ptsUs - firstSourcePtsUs).coerceAtLeast(0L),
                                    ),
                                    dotColor = markerColors[marker.kind] ?: primaryColor,
                                    active = abs(displayedIndex - marker.frameIndex) <= 1,
                                    onClick = { seekToFrame(marker.frameIndex, pauseFirst = true) },
                                    modifier = Modifier.widthIn(min = 104.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JumpMarkerQuickButton(
    label: String,
    timestampLabel: String,
    dotColor: Color,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val actionDesc = stringResource(R.string.result_video_jump_to_event, label)
    val container by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = tween(durationMillis = 120),
        label = "jumpMarkerContainer",
    )
    Surface(
        onClick = onClick,
        shape = ShapeTokens.medium,
        color = container,
        border = BorderStroke(
            width = if (active) 1.5.dp else 1.dp,
            color = if (active) dotColor else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
        ),
        modifier = modifier
            .heightIn(min = 48.dp)
            .semantics {
                contentDescription = "$actionDesc, $timestampLabel"
                selected = active
                role = Role.Button
            },
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = timestampLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = if (active) {
                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun JumpFrameStepButton(
    forward: Boolean,
    contentDescription: String,
    enabled: Boolean,
    fps: Double?,
    onStepFrames: (Int) -> Unit,
) {
    val currentOnStepFrames by rememberUpdatedState(onStepFrames)
    val currentFps by rememberUpdatedState(fps)
    var repeating by remember { mutableStateOf(false) }

    LaunchedEffect(repeating, enabled) {
        if (!repeating || !enabled) return@LaunchedEffect
        val repeatStartedAt = SystemClock.uptimeMillis()
        while (isActive) {
            val elapsed = SystemClock.uptimeMillis() - repeatStartedAt
            val delta = adaptiveFrameStep(elapsed, currentFps)
            currentOnStepFrames(if (forward) delta else -delta)
            delay(frameRepeatDelayMs(elapsed))
        }
    }

    val container by animateColorAsState(
        targetValue = when {
            !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
            repeating -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = tween(durationMillis = 120),
        label = "jumpFrameStepContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.36f)
            repeating -> MaterialTheme.colorScheme.onPrimaryContainer
            else -> MaterialTheme.colorScheme.onSurface
        },
        animationSpec = tween(durationMillis = 120),
        label = "jumpFrameStepContent",
    )

    Surface(
        shape = CircleShape,
        color = container,
        contentColor = contentColor,
        modifier = Modifier
            .size(48.dp)
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Button
                if (enabled) {
                    onClick {
                        currentOnStepFrames(if (forward) 1 else -1)
                        true
                    }
                } else {
                    disabled()
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        try {
                            tryAwaitRelease()
                        } finally {
                            repeating = false
                        }
                    },
                    onTap = { currentOnStepFrames(if (forward) 1 else -1) },
                    onLongPress = { repeating = true },
                )
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(R.drawable.ic_arrow_back),
                contentDescription = null,
                modifier = Modifier
                    .size(22.dp)
                    .rotate(if (forward) 180f else 0f),
            )
        }
    }
}

@Composable
private fun markerDisplayLabel(marker: JumpVideoMarker, sameKindCount: Int): String {
    val base = when (marker.kind) {
        JumpVideoMarkerKind.MOVEMENT_START -> stringResource(EventType.MOVEMENT_START.titleResource(short = true))
        JumpVideoMarkerKind.INITIAL_CONTACT -> stringResource(EventType.INITIAL_CONTACT.titleResource(short = true))
        JumpVideoMarkerKind.TAKEOFF -> stringResource(EventType.TAKEOFF.titleResource(short = true))
        JumpVideoMarkerKind.LANDING -> stringResource(EventType.LANDING.titleResource(short = true))
        JumpVideoMarkerKind.HORIZONTAL_CALIBRATION -> stringResource(R.string.result_calibration_frame)
        JumpVideoMarkerKind.HORIZONTAL_START -> stringResource(R.string.result_start_frame)
        JumpVideoMarkerKind.HORIZONTAL_LANDING -> stringResource(R.string.result_landing_frame)
    }
    return if (sameKindCount > 1) "$base ${marker.ordinal + 1}" else base
}

@Composable
private fun phaseDisplayLabel(phase: JumpVideoPhase): String = when (phase) {
    JumpVideoPhase.READY -> stringResource(R.string.video_hud_phase_ready)
    JumpVideoPhase.PREPARATION -> stringResource(R.string.timeline_preparation)
    JumpVideoPhase.CONTACT -> stringResource(R.string.timeline_contact)
    JumpVideoPhase.IN_FLIGHT -> stringResource(R.string.video_hud_phase_flight)
    JumpVideoPhase.LANDED -> stringResource(R.string.video_hud_phase_landed)
}

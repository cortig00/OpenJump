package com.openjump.app.ui.components

import android.animation.ValueAnimator
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.openjump.app.OpenJumpApp
import com.openjump.app.R
import com.openjump.app.settings.GuideAthleteModel
import com.openjump.app.ui.selector.PlayPauseIcon

/**
 * Timed marking cue synced with a [GuidePlayer] sequence.
 */
internal data class GuideMarker(
    val id: String,
    val timeMs: Float,
    val shortLabel: String,
    val calloutLabel: String,
    val hint: String,
    val accent: Color,
    val windowStartMs: Float = timeMs - 140f,
    val windowEndMs: Float = timeMs + 680f,
)

internal fun activeGuideMarker(markers: List<GuideMarker>, timeMs: Float): GuideMarker? =
    markers.lastOrNull { timeMs in it.windowStartMs..it.windowEndMs }

@Composable
private fun guidePreferences() = (LocalContext.current.applicationContext as OpenJumpApp).displayPreferencesStore

@Composable
internal fun currentGuideModel(): GuideAthleteModel {
    val preferences by guidePreferences().state.collectAsStateWithLifecycle()
    return preferences.guideAthleteModel
}

@Composable
internal fun GuidePlayer(
    tagPrefix: String,
    scene: String,
    durationMs: Float = 6000f,
    reducedMotionFrameMs: Float = durationMs,
    description: String? = null,
    markers: List<GuideMarker> = emptyList(),
    drawFrame: DrawScope.(timeMs: Float) -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var showingPreview by rememberSaveable { mutableStateOf(!ValueAnimator.areAnimatorsEnabled()) }
    var playing by rememberSaveable { mutableStateOf(!showingPreview) }
    var position by rememberSaveable { mutableFloatStateOf(if (showingPreview) reducedMotionFrameMs else 0f) }
    var restart by remember { mutableStateOf(false) }

    // Only the visible step owns a frame clock. A trip to the background must not skip the gesture.
    val playback = restart
    LaunchedEffect(lifecycle, playing, playback) {
        if (!playing) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val start = withFrameNanos { it }
            val initial = position
            while (position < durationMs && playing && playback == restart) {
                withFrameNanos { frame ->
                    // Replay can happen between posting a frame and running its callback.
                    if (playing && playback == restart) {
                        position = (initial + (frame - start) / 1_000_000f).coerceAtMost(durationMs)
                    }
                }
            }
            if (position >= durationMs) playing = false
        }
    }

    fun replay() {
        showingPreview = false
        position = 0f
        restart = !restart
        playing = true
    }

    fun jumpTo(targetMs: Float) {
        showingPreview = false
        playing = false
        position = targetMs.coerceIn(0f, durationMs)
    }

    val activeMarker by remember(markers) {
        derivedStateOf {
            if (markers.isNotEmpty()) activeGuideMarker(markers, position) else null
        }
    }
    val passedMarkerMask by remember(markers) {
        derivedStateOf {
            var mask = 0L
            for (i in markers.indices) {
                if (i >= 64) break
                if (position > markers[i].windowEndMs) mask = mask or (1L shl i)
            }
            mask
        }
    }

    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 440.dp).fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Box(Modifier.fillMaxWidth()) {
                GuideAnimationCanvas(
                    positionProvider = { position },
                    drawFrame = drawFrame,
                    modifier = Modifier.fillMaxWidth().aspectRatio(600f / 330f).testTag("$tagPrefix-$scene")
                        .semantics { if (description != null) contentDescription = description },
                )
                if (markers.isNotEmpty()) {
                    GuideMarkerCalloutOverlay(
                        activeMarker = activeMarker,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp),
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val playLabel = stringResource(if (playing) R.string.selector_pause_video else R.string.selector_play_video)
                val icons = IconButtonDefaults.iconButtonColors(contentColor = accent)
                IconButton(
                    onClick = {
                        if (showingPreview || position >= durationMs) replay() else playing = !playing
                    },
                    modifier = Modifier.testTag("$tagPrefix-play").semantics { contentDescription = playLabel },
                    colors = icons,
                ) { PlayPauseIcon(playing) }
                val seekLabel = stringResource(R.string.visual_guide_position)
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (markers.isNotEmpty()) {
                        GuideSliderTicks(
                            markers = markers,
                            activeMarker = activeMarker,
                            durationMs = durationMs,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(28.dp)
                                .padding(horizontal = 10.dp),
                        )
                    }
                    GuidePositionSlider(
                        positionProvider = { position },
                        durationMs = durationMs,
                        onValueChange = {
                            showingPreview = false
                            playing = false
                            position = it
                        },
                        tagPrefix = tagPrefix,
                        seekLabel = seekLabel,
                        accent = accent,
                    )
                }
                IconButton(
                    onClick = ::replay,
                    modifier = Modifier.testTag("$tagPrefix-replay"),
                    colors = icons,
                ) {
                    Icon(painterResource(R.drawable.ic_refresh), stringResource(R.string.visual_guide_replay))
                }
            }
            if (markers.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                GuideMarkerPillsRow(
                    tagPrefix = tagPrefix,
                    markers = markers,
                    activeMarker = activeMarker,
                    passedMarkerMask = passedMarkerMask,
                    onJumpTo = ::jumpTo,
                )
            }
        }
    }
}

@Composable
private fun GuideAnimationCanvas(
    positionProvider: () -> Float,
    drawFrame: DrawScope.(timeMs: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        drawFrame(positionProvider())
    }
}

@Composable
private fun GuidePositionSlider(
    positionProvider: () -> Float,
    durationMs: Float,
    onValueChange: (Float) -> Unit,
    tagPrefix: String,
    seekLabel: String,
    accent: Color,
) {
    Slider(
        value = positionProvider(),
        valueRange = 0f..durationMs,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth().testTag("$tagPrefix-seek")
            .semantics { contentDescription = seekLabel },
        colors = SliderDefaults.colors(
            thumbColor = accent,
            activeTrackColor = accent,
            inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant,
        ),
    )
}

@Composable
private fun GuideMarkerCalloutOverlay(
    activeMarker: GuideMarker?,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = activeMarker != null,
        enter = fadeIn() + slideInVertically { -it / 4 },
        exit = fadeOut() + slideOutVertically { -it / 4 },
        modifier = modifier,
    ) {
        AnimatedContent(
            targetState = activeMarker,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "guide-marker-callout",
        ) { marker ->
            if (marker != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xD9101E1D),
                    border = BorderStroke(1.dp, marker.accent.copy(alpha = 0.55f)),
                    modifier = Modifier.widthIn(max = 225.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(marker.accent),
                            )
                            Text(
                                text = marker.calloutLabel,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = marker.hint,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFE0ECE8),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideSliderTicks(
    markers: List<GuideMarker>,
    activeMarker: GuideMarker?,
    durationMs: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        if (durationMs <= 0f) return@Canvas
        val centerY = size.height / 2f
        markers.forEach { marker ->
            val fraction = (marker.timeMs / durationMs).coerceIn(0f, 1f)
            val x = fraction * size.width
            val isActive = marker.id == activeMarker?.id
            drawLine(
                color = marker.accent.copy(alpha = if (isActive) 0.95f else 0.55f),
                start = Offset(x, centerY - 7.dp.toPx()),
                end = Offset(x, centerY + 7.dp.toPx()),
                strokeWidth = (if (isActive) 3.dp else 2.dp).toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun GuideMarkerPillsRow(
    tagPrefix: String,
    markers: List<GuideMarker>,
    activeMarker: GuideMarker?,
    passedMarkerMask: Long,
    onJumpTo: (Float) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        markers.forEachIndexed { idx, marker ->
            val isActive = marker.id == activeMarker?.id
            val isPassed = idx < 64 && (passedMarkerMask and (1L shl idx)) != 0L
            val bgColor = when {
                isActive -> marker.accent.copy(alpha = 0.16f)
                isPassed -> marker.accent.copy(alpha = 0.06f)
                else -> MaterialTheme.colorScheme.surfaceContainer
            }
            val border = when {
                isActive -> BorderStroke(1.2.dp, marker.accent)
                isPassed -> BorderStroke(1.dp, marker.accent.copy(alpha = 0.35f))
                else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
            Surface(
                onClick = { onJumpTo(marker.timeMs) },
                shape = RoundedCornerShape(999.dp),
                color = bgColor,
                border = border,
                modifier = Modifier
                    .weight(1f)
                    .testTag("$tagPrefix-marker-${marker.id}"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                ) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(
                                if (isActive || isPassed) marker.accent
                                else marker.accent.copy(alpha = 0.55f),
                            ),
                    )
                    Text(
                        text = marker.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                        color = if (isActive) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

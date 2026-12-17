package com.openjump.app.ui.selector

import android.content.Context
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters

/**
 * Shared local-video ExoPlayer configuration across Selector, Results, and Encoder playback:
 * enables decode-only buffer skipping, late decoder input dropping, async MediaCodec queueing
 * (API 31+), LTPO refresh stability, and low-latency local buffering.
 */
@OptIn(UnstableApi::class, ExperimentalApi::class)
internal object AnalysisExoPlayerFactory {
    fun create(
        context: Context,
        disableAudio: Boolean,
    ): ExoPlayer {
        val renderersFactory = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
            .experimentalSetLateThresholdToDropDecoderInputUs(30_000L)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    experimentalSetEnableMediaCodecBufferDecodeOnlyFlag(true)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    forceEnableMediaCodecAsynchronousQueueing()
                }
            }
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(1_500, 5_000, 100, 250)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        return ExoPlayer.Builder(context, renderersFactory)
            .setLoadControl(loadControl)
            .setSeekParameters(SeekParameters.EXACT)
            .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
            .build()
            .apply {
                if (disableAudio) {
                    trackSelectionParameters = trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                        .build()
                    volume = 0f
                }
            }
    }
}

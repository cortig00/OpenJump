package com.openjump.app.ui.encoder

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.openjump.app.encoder.LiveEncoderAlertConfig
import com.openjump.app.encoder.LiveEncoderRep
import com.openjump.app.encoder.LiveVoiceMode
import com.openjump.app.settings.UnitProfile
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Low-latency voice (TextToSpeech) + tone feedback for live VBT sessions.
 *
 * Gym-hardened details:
 * - Requests transient ducking audio focus (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`) while speaking
 *   so Spotify / background gym music dips briefly and returns smoothly after each rep readout.
 * - Speaks velocities in the user's active [UnitProfile] (`m/s` or `ft/s`) matching the HUD 1:1.
 * - Supports configurable [LiveVoiceMode]: velocity only, velocity + loss %, or limit-only quiet mode.
 */
internal class LiveEncoderAudioFeedback(
    context: Context,
    private val speechLocale: Locale = Locale.getDefault(),
    private val limitSpokenWord: String = "límite",
    private val romShortSpokenWord: String = "profundidad",
    private val lossPercentSpokenTemplate: (Int) -> String = { pct -> "menos $pct por ciento" },
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val toneGenerator: ToneGenerator? = runCatching {
        ToneGenerator(AudioManager.STREAM_MUSIC, 88)
    }.getOrNull()

    private val speechAudioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val duckFocusRequest: AudioFocusRequest = AudioFocusRequest.Builder(
        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
    )
        .setAudioAttributes(speechAudioAttributes)
        .setOnAudioFocusChangeListener { }
        .build()

    private val abandonFocusRunnable = Runnable { abandonDuckFocus() }

    @Volatile
    private var ttsReady = false
    @Volatile
    private var released = false
    @Volatile
    private var holdingFocus = false
    private var lastLostToneAtMs = 0L

    private var tts: TextToSpeech? = null

    init {
        val created = runCatching {
            TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS && !released) {
                    // Post to mainHandler so `this.tts` is always assigned even if an engine calls
                    // OnInitListener synchronously inside the constructor.
                    mainHandler.post {
                        if (released) return@post
                        val engine = tts ?: return@post
                        runCatching {
                            engine.setAudioAttributes(speechAudioAttributes)
                            val res = engine.setLanguage(speechLocale)
                            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                                engine.setLanguage(Locale.getDefault())
                            }
                            engine.setSpeechRate(1.12f)
                            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                                override fun onStart(utteranceId: String?) = Unit
                                override fun onDone(utteranceId: String?) {
                                    mainHandler.post { abandonDuckFocus() }
                                }
                                @Deprecated("Required override for API < 21 compatibility")
                                override fun onError(utteranceId: String?) {
                                    mainHandler.post { abandonDuckFocus() }
                                }
                                override fun onError(utteranceId: String?, errorCode: Int) {
                                    mainHandler.post { abandonDuckFocus() }
                                }
                            })
                        }
                        ttsReady = true
                    }
                }
            }
        }.getOrNull()
        tts = created
    }

    private fun hasAudibleMediaVolume(): Boolean {
        val am = audioManager ?: return true
        return runCatching { am.getStreamVolume(AudioManager.STREAM_MUSIC) > 0 }.getOrDefault(true)
    }

    private fun requestDuckFocus(timeoutMs: Long = 2_500L) {
        if (released) return
        mainHandler.removeCallbacks(abandonFocusRunnable)
        if (!holdingFocus) {
            val granted = runCatching {
                audioManager?.requestAudioFocus(duckFocusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }.getOrDefault(false)
            holdingFocus = granted
        }
        mainHandler.postDelayed(abandonFocusRunnable, timeoutMs)
    }

    private fun abandonDuckFocus() {
        mainHandler.removeCallbacks(abandonFocusRunnable)
        if (!holdingFocus) return
        holdingFocus = false
        runCatching { audioManager?.abandonAudioFocusRequest(duckFocusRequest) }
    }

    fun onRepCompleted(
        rep: LiveEncoderRep,
        alerts: LiveEncoderAlertConfig,
        unitProfile: UnitProfile = UnitProfile.METRIC,
    ) {
        if (released || !hasAudibleMediaVolume()) return
        val triggered = rep.alertKind.isTriggered
        val romSpokenAlert = rep.shortRomAlert && alerts.speakRomAlerts
        // Feature #4: LIMIT_ONLY mode stays silent on normal reps and only cues when a limit fires.
        if (alerts.voiceMode == LiveVoiceMode.LIMIT_ONLY && !triggered && !romSpokenAlert) return

        val willSpeak = alerts.voiceEnabled && ttsReady
        if (alerts.beepsEnabled || willSpeak) {
            requestDuckFocus(if (willSpeak) 2_600L else 550L)
        }
        if (alerts.beepsEnabled) {
            if (triggered) {
                playAlertDoubleBeep()
            } else {
                runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_ACK, 95) }
            }
        }
        if (willSpeak) {
            val formatted = MeasurementFormatting.formatValue(
                rep.mcvMps,
                MeasurementQuantity.SPEED_MPS,
                unitProfile,
                speechLocale,
            )
            val lossRounded = rep.velocityLossPercent.roundToInt()
            val includeLoss = alerts.voiceMode == LiveVoiceMode.VELOCITY_AND_LOSS &&
                rep.repNumber >= 2 && lossRounded >= 1
            val utterance = buildString {
                append(formatted)
                if (includeLoss) {
                    append(", ")
                    append(lossPercentSpokenTemplate(lossRounded))
                }
                if (triggered) {
                    append(", ")
                    append(limitSpokenWord)
                }
                if (romSpokenAlert) {
                    append(", ")
                    append(romShortSpokenWord)
                }
            }
            val delayMs = if (alerts.beepsEnabled && triggered) 220L else if (alerts.beepsEnabled) 90L else 0L
            mainHandler.postDelayed({
                if (!released && ttsReady) {
                    runCatching {
                        tts?.speak(utterance, TextToSpeech.QUEUE_FLUSH, null, "live_rep_${rep.repNumber}")
                    }
                }
            }, delayMs)
        }
    }

    fun onAutoStopCompleted(alerts: LiveEncoderAlertConfig) {
        if (released || !alerts.beepsEnabled || !hasAudibleMediaVolume()) return
        requestDuckFocus(500L)
        runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP2, 180) }
    }

    /** Crisp explosive GO cue once the configured eccentric bottom pause is reached (Phase B). */
    fun onEccentricPauseCue(alerts: LiveEncoderAlertConfig) {
        if (released || !alerts.beepsEnabled || !hasAudibleMediaVolume()) return
        requestDuckFocus(450L)
        runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP2, 140) }
    }

    fun onPlateLocked(alerts: LiveEncoderAlertConfig) {
        if (released || !alerts.beepsEnabled || !hasAudibleMediaVolume()) return
        runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 70) }
    }

    fun onCountdownTick(alerts: LiveEncoderAlertConfig) {
        if (released || !alerts.beepsEnabled || !hasAudibleMediaVolume()) return
        runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 60) }
    }

    fun onSetStarted(alerts: LiveEncoderAlertConfig) {
        if (released || !alerts.beepsEnabled || !hasAudibleMediaVolume()) return
        requestDuckFocus(450L)
        runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP2, 140) }
    }

    fun onTrackingLost(alerts: LiveEncoderAlertConfig) {
        if (released || !alerts.beepsEnabled || !hasAudibleMediaVolume()) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastLostToneAtMs < 3_000L) return
        lastLostToneAtMs = now
        requestDuckFocus(500L)
        runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_NACK, 180) }
    }

    fun onTestAlert(
        alerts: LiveEncoderAlertConfig,
        unitProfile: UnitProfile = UnitProfile.METRIC,
    ) {
        if (released || !hasAudibleMediaVolume()) return
        val willSpeak = alerts.voiceEnabled && ttsReady
        if (alerts.beepsEnabled || willSpeak) {
            requestDuckFocus(if (willSpeak) 2_600L else 550L)
        }
        if (alerts.beepsEnabled) playAlertDoubleBeep()
        if (willSpeak) {
            val sampleText = MeasurementFormatting.formatValue(
                0.65,
                MeasurementQuantity.SPEED_MPS,
                unitProfile,
                speechLocale,
            )
            mainHandler.postDelayed({
                if (!released && ttsReady) {
                    runCatching { tts?.speak(sampleText, TextToSpeech.QUEUE_FLUSH, null, "live_test") }
                }
            }, if (alerts.beepsEnabled) 220L else 0L)
        }
    }

    private fun playAlertDoubleBeep() {
        runCatching { toneGenerator?.startTone(ToneGenerator.TONE_CDMA_ABBR_ALERT, 260) }
    }

    fun release() {
        if (released) return
        released = true
        ttsReady = false
        mainHandler.removeCallbacksAndMessages(null)
        abandonDuckFocus()
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        runCatching { toneGenerator?.release() }
    }
}

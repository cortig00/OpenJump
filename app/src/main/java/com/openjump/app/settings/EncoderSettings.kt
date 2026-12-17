package com.openjump.app.settings

import android.content.Context
import android.content.SharedPreferences
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.encoder.LiveAdvancedMetricsMode
import com.openjump.app.encoder.LiveBarPathMode
import com.openjump.app.encoder.LiveEncoderAlertConfig
import com.openjump.app.encoder.LiveVoiceMode

/** Configurable tick increment for the sliding weight ruler, adapted naturally per mass unit. */
enum class WeightRulerStepOption(
    val storageKey: String,
    val kgStep: Double,
    val lbStep: Double,
) {
    FINE("0.5", kgStep = 0.5, lbStep = 1.0),
    MEDIUM("1.0", kgStep = 1.0, lbStep = 2.5),
    STANDARD("2.5", kgStep = 2.5, lbStep = 5.0),
    COARSE("5.0", kgStep = 5.0, lbStep = 10.0),
    ;

    fun stepFor(massUnit: MassUnit): Double = when (massUnit) {
        MassUnit.KILOGRAM -> kgStep
        MassUnit.POUND -> lbStep
    }

    companion object {
        val DEFAULT: WeightRulerStepOption = FINE

        fun decode(raw: String?): WeightRulerStepOption =
            entries.firstOrNull { it.storageKey == raw } ?: DEFAULT
    }
}

/** Persistent Encoder defaults. Per-analysis overrides live only in EncoderDraft. */
class EncoderSettings internal constructor(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE))

    /** Exact canonical kilograms. Unit preferences affect presentation only. */
    fun defaultLoadKg(exercise: EncoderExercise): Double {
        val key = loadKey(exercise)
        val raw = if (!prefs.contains(key)) {
            null
        } else {
            try {
                prefs.getString(key, null)
            } catch (_: ClassCastException) {
                null
            }
        }
        return decodeDefaultLoadKg(raw)
    }

    fun setDefaultLoadKg(exercise: EncoderExercise, value: Double) {
        require(isValidLoadKg(value)) { "La carga debe ser finita y mayor o igual que cero." }
        // SharedPreferences has no Double type: a round-trip decimal string avoids Float loss.
        prefs.edit().putString(loadKey(exercise), value.toString()).apply()
    }

    fun resetDefaultLoads() {
        val editor = prefs.edit()
        EncoderExercise.entries.forEach { editor.remove(loadKey(it)) }
        editor.apply()
    }

    var defaultPlateDiameterCm: Double
        get() = prefs.getFloat(KEY_DEFAULT_PLATE_DIAMETER_CM, DEFAULT_PLATE_DIAMETER_CM.toFloat()).toDouble()
        set(value) {
            require(isValidPlateDiameterCm(value)) {
                "El diámetro debe estar entre ${MINIMUM_PLATE_DIAMETER_CM.toInt()} y ${MAXIMUM_PLATE_DIAMETER_CM.toInt()} cm."
            }
            prefs.edit().putFloat(KEY_DEFAULT_PLATE_DIAMETER_CM, value.toFloat()).apply()
        }

    var weightRulerStepOption: WeightRulerStepOption
        get() = WeightRulerStepOption.decode(prefs.getString(KEY_WEIGHT_RULER_STEP, null))
        set(value) {
            prefs.edit().putString(KEY_WEIGHT_RULER_STEP, value.storageKey).apply()
        }

    var lastExercise: EncoderExercise
        get() = decodeLastExercise(prefs.getString(KEY_LAST_EXERCISE, null))
        set(value) {
            prefs.edit().putString(KEY_LAST_EXERCISE, value.name).apply()
        }

    var liveAlertConfig: LiveEncoderAlertConfig
        get() {
            val minVel = prefs.getString(KEY_LIVE_MIN_VELOCITY_MPS, null)
                ?.toDoubleOrNull()
                ?.takeIf { it.isFinite() && it > 0.0 }
            val maxVel = prefs.getString(KEY_LIVE_TARGET_MAX_VELOCITY_MPS, null)
                ?.toDoubleOrNull()
                ?.takeIf { it.isFinite() && it > (minVel ?: 0.0) }
            val maxLoss = if (prefs.contains(KEY_LIVE_MAX_VELOCITY_LOSS_PCT)) {
                prefs.getString(KEY_LIVE_MAX_VELOCITY_LOSS_PCT, null)
                    ?.toDoubleOrNull()
                    ?.takeIf { it.isFinite() && it in 1.0..95.0 }
            } else {
                DEFAULT_LIVE_MAX_VELOCITY_LOSS_PCT
            }
            val voice = prefs.getBoolean(KEY_LIVE_VOICE_ENABLED, true)
            val voiceMode = LiveVoiceMode.decode(prefs.getString(KEY_LIVE_VOICE_MODE, null))
            val beeps = prefs.getBoolean(KEY_LIVE_BEEPS_ENABLED, true)
            val autoStopSec = prefs.getInt(KEY_LIVE_AUTO_STOP_IDLE_SEC, 0)
                .takeIf { it in 3..30 }
            val showHorizon = prefs.getBoolean(KEY_LIVE_SHOW_HORIZON_LEVEL, true)
            val showTodayStrip = prefs.getBoolean(KEY_LIVE_SHOW_TODAY_SESSION_STRIP, true)
            val barPathMode = LiveBarPathMode.decode(prefs.getString(KEY_LIVE_BAR_PATH_MODE, null))
            val romDropPct = prefs.getInt(KEY_LIVE_ROM_DROP_THRESHOLD_PCT, 0).takeIf { it in 5..40 }
            val speakRom = prefs.getBoolean(KEY_LIVE_SPEAK_ROM_ALERTS, false)
            val pauseCueSec = prefs.getInt(KEY_LIVE_ECCENTRIC_PAUSE_CUE_SEC, 0).takeIf { it in 1..5 }
            val advancedMode = LiveAdvancedMetricsMode.decode(prefs.getString(KEY_LIVE_ADVANCED_METRICS_MODE, null))
            val recordVideo = prefs.getBoolean(KEY_LIVE_RECORD_VIDEO, false)
            return LiveEncoderAlertConfig(
                minVelocityMps = minVel,
                targetMaxVelocityMps = maxVel,
                maxVelocityLossPercent = maxLoss,
                voiceEnabled = voice,
                voiceMode = voiceMode,
                beepsEnabled = beeps,
                autoStopIdleSeconds = autoStopSec,
                showHorizonLevel = showHorizon,
                showTodaySessionStrip = showTodayStrip,
                barPathMode = barPathMode,
                romDropThresholdPercent = romDropPct,
                speakRomAlerts = speakRom,
                eccentricPauseCueSeconds = pauseCueSec,
                advancedMetricsMode = advancedMode,
                recordVideo = recordVideo,
            )
        }
        set(value) {
            prefs.edit()
                .putString(KEY_LIVE_MIN_VELOCITY_MPS, value.minVelocityMps?.toString() ?: "")
                .putString(KEY_LIVE_TARGET_MAX_VELOCITY_MPS, value.targetMaxVelocityMps?.toString() ?: "")
                .putString(KEY_LIVE_MAX_VELOCITY_LOSS_PCT, value.maxVelocityLossPercent?.toString() ?: "")
                .putBoolean(KEY_LIVE_VOICE_ENABLED, value.voiceEnabled)
                .putString(KEY_LIVE_VOICE_MODE, value.voiceMode.storageKey)
                .putBoolean(KEY_LIVE_BEEPS_ENABLED, value.beepsEnabled)
                .putInt(KEY_LIVE_AUTO_STOP_IDLE_SEC, value.autoStopIdleSeconds ?: 0)
                .putBoolean(KEY_LIVE_SHOW_HORIZON_LEVEL, value.showHorizonLevel)
                .putBoolean(KEY_LIVE_SHOW_TODAY_SESSION_STRIP, value.showTodaySessionStrip)
                .putString(KEY_LIVE_BAR_PATH_MODE, value.barPathMode.storageKey)
                .putInt(KEY_LIVE_ROM_DROP_THRESHOLD_PCT, value.romDropThresholdPercent ?: 0)
                .putBoolean(KEY_LIVE_SPEAK_ROM_ALERTS, value.speakRomAlerts)
                .putInt(KEY_LIVE_ECCENTRIC_PAUSE_CUE_SEC, value.eccentricPauseCueSeconds ?: 0)
                .putString(KEY_LIVE_ADVANCED_METRICS_MODE, value.advancedMetricsMode.storageKey)
                .putBoolean(KEY_LIVE_RECORD_VIDEO, value.recordVideo)
                .apply()
        }

    companion object {
        const val DEFAULT_LOAD_KG = 0.0
        const val DEFAULT_PLATE_DIAMETER_CM = 45.0
        const val MINIMUM_PLATE_DIAMETER_CM = 10.0
        const val MAXIMUM_PLATE_DIAMETER_CM = 60.0
        const val DEFAULT_LIVE_MAX_VELOCITY_LOSS_PCT = 20.0
        private const val PREFERENCES_NAME = "openjump_settings"
        private const val KEY_DEFAULT_PLATE_DIAMETER_CM = "encoder_default_plate_diameter_cm"
        private const val KEY_WEIGHT_RULER_STEP = "weight_ruler_step_option"
        private const val KEY_LAST_EXERCISE = "encoder_last_exercise"
        private const val KEY_LIVE_MIN_VELOCITY_MPS = "encoder_live_min_velocity_mps"
        private const val KEY_LIVE_TARGET_MAX_VELOCITY_MPS = "encoder_live_target_max_velocity_mps"
        private const val KEY_LIVE_MAX_VELOCITY_LOSS_PCT = "encoder_live_max_velocity_loss_pct"
        private const val KEY_LIVE_VOICE_ENABLED = "encoder_live_voice_enabled"
        private const val KEY_LIVE_VOICE_MODE = "encoder_live_voice_mode"
        private const val KEY_LIVE_BEEPS_ENABLED = "encoder_live_beeps_enabled"
        private const val KEY_LIVE_AUTO_STOP_IDLE_SEC = "encoder_live_auto_stop_idle_sec"
        private const val KEY_LIVE_SHOW_HORIZON_LEVEL = "encoder_live_show_horizon_level"
        private const val KEY_LIVE_SHOW_TODAY_SESSION_STRIP = "encoder_live_show_today_session_strip"
        private const val KEY_LIVE_BAR_PATH_MODE = "encoder_live_bar_path_mode"
        private const val KEY_LIVE_ROM_DROP_THRESHOLD_PCT = "encoder_live_rom_drop_threshold_pct"
        private const val KEY_LIVE_SPEAK_ROM_ALERTS = "encoder_live_speak_rom_alerts"
        private const val KEY_LIVE_ECCENTRIC_PAUSE_CUE_SEC = "encoder_live_eccentric_pause_cue_sec"
        private const val KEY_LIVE_ADVANCED_METRICS_MODE = "encoder_live_advanced_metrics_mode"
        private const val KEY_LIVE_RECORD_VIDEO = "encoder_live_record_video"

        private fun loadKey(exercise: EncoderExercise) = "encoder_default_load_kg_${exercise.name}"

        fun isValidLoadKg(value: Double): Boolean = value.isFinite() && value >= 0.0

        internal fun decodeDefaultLoadKg(value: String?): Double =
            value?.toDoubleOrNull()?.takeIf(::isValidLoadKg) ?: DEFAULT_LOAD_KG

        internal fun decodeLastExercise(value: String?): EncoderExercise =
            EncoderExercise.entries.firstOrNull { it.name == value } ?: EncoderExercise.BENCH_PRESS

        fun isValidPlateDiameterCm(value: Double): Boolean =
            value.isFinite() && value in MINIMUM_PLATE_DIAMETER_CM..MAXIMUM_PLATE_DIAMETER_CM
    }
}

package com.openjump.app.settings

import android.content.Context
import androidx.annotation.StringRes
import com.openjump.app.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Concrete presentation unit for short lengths (canonical value is centimetres). */
enum class ShortLengthUnit(val id: String) {
    CENTIMETER("cm"), INCH("in");
    companion object { fun decode(id: String?) = entries.firstOrNull { it.id == id } }
}

enum class HorizontalDistanceUnit(val id: String) {
    METER("m"), FOOT("ft");
    companion object { fun decode(id: String?) = entries.firstOrNull { it.id == id } }
}

enum class EncoderDisplacementUnit(val id: String) {
    METER("m"), MILLIMETER("mm"), CENTIMETER("cm"), INCH("in");
    companion object { fun decode(id: String?) = entries.firstOrNull { it.id == id } }
}

enum class MassUnit(val id: String) {
    KILOGRAM("kg"), POUND("lb");
    companion object { fun decode(id: String?) = entries.firstOrNull { it.id == id } }
}

enum class SpeedUnit(val id: String) {
    METERS_PER_SECOND("m/s"), FEET_PER_SECOND("ft/s");
    companion object { fun decode(id: String?) = entries.firstOrNull { it.id == id } }
}

enum class JumpTimingUnit(val id: String) {
    MILLISECOND("ms"), SECOND("s");
    companion object { fun decode(id: String?) = entries.firstOrNull { it.id == id } }
}

data class UnitProfile(
    val shortLength: ShortLengthUnit = ShortLengthUnit.CENTIMETER,
    val horizontalDistance: HorizontalDistanceUnit = HorizontalDistanceUnit.METER,
    val encoderDisplacement: EncoderDisplacementUnit = EncoderDisplacementUnit.METER,
    val mass: MassUnit = MassUnit.KILOGRAM,
    val speed: SpeedUnit = SpeedUnit.METERS_PER_SECOND,
    val jumpTiming: JumpTimingUnit = JumpTimingUnit.MILLISECOND,
) {
    fun preset(): UnitPreset = when (this) {
        METRIC -> UnitPreset.METRIC
        UNITED_STATES -> UnitPreset.UNITED_STATES
        else -> UnitPreset.CUSTOM
    }

    companion object {
        val METRIC = UnitProfile()
        val UNITED_STATES = UnitProfile(
            shortLength = ShortLengthUnit.INCH,
            horizontalDistance = HorizontalDistanceUnit.FOOT,
            encoderDisplacement = EncoderDisplacementUnit.INCH,
            mass = MassUnit.POUND,
            speed = SpeedUnit.FEET_PER_SECOND,
            jumpTiming = JumpTimingUnit.MILLISECOND,
        )
    }
}

enum class UnitPreset { METRIC, UNITED_STATES, CUSTOM }

/** Legacy binary enum retained only for source compatibility and old preference decoding. */
enum class UnitSystem { METRIC, US_CUSTOMARY }

/** User override for the existing light/dark OpenJump themes. */
enum class ThemeMode {
    SYSTEM, LIGHT, DARK;
    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }
    companion object {
        internal fun decode(value: String?): ThemeMode =
            value?.let { stored -> entries.firstOrNull { it.name == stored } } ?: SYSTEM
    }
}

/** Visual guide preference, independent of the selected athlete and their measurements. */
enum class GuideAthleteModel {
    MALE, FEMALE, MIXED;

    /** Resolves deterministically to a concrete character artwork ([MALE] or [FEMALE]) for a scene. */
    fun resolve(sceneKey: String): GuideAthleteModel = when (this) {
        MALE -> MALE
        FEMALE -> FEMALE
        MIXED -> if (sceneKey in MIXED_FEMALE_SCENES) FEMALE else MALE
    }

    @StringRes
    fun titleResource(): Int = when (this) {
        MALE -> R.string.visual_guide_model_male
        FEMALE -> R.string.visual_guide_model_female
        MIXED -> R.string.visual_guide_model_mixed
    }

    companion object {
        // Fixed, non-random assignment balanced across jumps, encoder, angles, and each mobility region.
        private val MIXED_FEMALE_SCENES = setOf(
            // Jumps (4 female / 4 male)
            "CMJ",
            "ABALAKOV",
            "UNILATERAL",
            "REPEATED_10_5",
            // Encoder (1 female / 1 male)
            "PLATE",
            // Angles
            "angle-squat",
            // Mobility (balanced inside each anatomical region)
            "ANKLE_PLANTARFLEXION",
            "KNEE_FLEXION",
            "KNEE_AKE_90_90",
            "HIP_FLEXION",
            "HIP_EXTERNAL_ROTATION",
            "MODIFIED_THOMAS",
            "SHOULDER_ABDUCTION",
            "SHOULDER_EXTERNAL_ROTATION",
            "ELBOW_FLEXION",
        )

        internal fun decode(raw: String?) = entries.firstOrNull { it.name == raw } ?: MIXED
    }
}

data class DisplayPreferences(
    val unitProfile: UnitProfile = UnitProfile.METRIC,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val colorblindMode: Boolean = false,
    val guideAthleteModel: GuideAthleteModel = GuideAthleteModel.MIXED,
    val lastCustomUnits: UnitProfile? = null,
) {
    /** Compatibility projection for callers not yet migrated. */
    val unitSystem: UnitSystem
        get() = if (unitProfile == UnitProfile.UNITED_STATES) UnitSystem.US_CUSTOMARY else UnitSystem.METRIC
}

/** Pure, versioned codec for the complete profile. */
object DisplayPreferencesCodec {
    const val VERSION = 1
    const val KEY_VERSION = "display_unit_profile_version"
    const val KEY_SHORT_LENGTH = "display_unit_short_length"
    const val KEY_HORIZONTAL_DISTANCE = "display_unit_horizontal_distance"
    const val KEY_ENCODER_DISPLACEMENT = "display_unit_encoder_displacement"
    const val KEY_MASS = "display_unit_mass"
    const val KEY_SPEED = "display_unit_speed"
    const val KEY_JUMP_TIMING = "display_unit_jump_timing"
    const val KEY_LEGACY_SYSTEM = "display_unit_system"
    const val KEY_GUIDE_ATHLETE = "display_guide_athlete"
    const val KEY_THEME = "display_theme_mode"
    const val KEY_DYNAMIC_COLOR = "display_dynamic_color"
    const val KEY_COLORBLIND_MODE = "display_colorblind_mode"

    fun decodeDynamicColor(raw: String?): Boolean = raw == "true"

    fun decodeColorblindMode(raw: String?): Boolean = raw == "true"

    data class Snapshot(val values: Map<String, String?>) {
        operator fun get(key: String): String? = values[key]
    }

    fun decode(snapshot: Snapshot): UnitProfile {
        val marker = snapshot[KEY_VERSION]
        if (marker == null) {
            return when (snapshot[KEY_LEGACY_SYSTEM]) {
                UnitSystem.US_CUSTOMARY.name -> UnitProfile.UNITED_STATES
                else -> UnitProfile.METRIC
            }
        }
        if (marker != VERSION.toString()) return UnitProfile.METRIC
        val short = ShortLengthUnit.decode(snapshot[KEY_SHORT_LENGTH]) ?: return UnitProfile.METRIC
        val distance = HorizontalDistanceUnit.decode(snapshot[KEY_HORIZONTAL_DISTANCE]) ?: return UnitProfile.METRIC
        val displacement = EncoderDisplacementUnit.decode(snapshot[KEY_ENCODER_DISPLACEMENT]) ?: return UnitProfile.METRIC
        val mass = MassUnit.decode(snapshot[KEY_MASS]) ?: return UnitProfile.METRIC
        val speed = SpeedUnit.decode(snapshot[KEY_SPEED]) ?: return UnitProfile.METRIC
        val timing = JumpTimingUnit.decode(snapshot[KEY_JUMP_TIMING]) ?: return UnitProfile.METRIC
        return UnitProfile(short, distance, displacement, mass, speed, timing)
    }

    fun encode(profile: UnitProfile): Map<String, String> = mapOf(
        KEY_VERSION to VERSION.toString(),
        KEY_SHORT_LENGTH to profile.shortLength.id,
        KEY_HORIZONTAL_DISTANCE to profile.horizontalDistance.id,
        KEY_ENCODER_DISPLACEMENT to profile.encoderDisplacement.id,
        KEY_MASS to profile.mass.id,
        KEY_SPEED to profile.speed.id,
        KEY_JUMP_TIMING to profile.jumpTiming.id,
        KEY_LEGACY_SYSTEM to if (profile == UnitProfile.UNITED_STATES) UnitSystem.US_CUSTOMARY.name else UnitSystem.METRIC.name,
    )
}

class DisplayPreferencesStore(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<DisplayPreferences> = _state.asStateFlow()

    @Synchronized
    fun setUnitProfile(profile: UnitProfile) {
        val current = _state.value
        val custom = profile.takeIf { it.preset() == UnitPreset.CUSTOM } ?: current.lastCustomUnits
        val editor = preferences.edit()
        DisplayPreferencesCodec.encode(profile).forEach { (key, value) -> editor.putString(key, value) }
        // A custom selection from older installs may only exist in the active profile.
        if (custom != null && custom != profile && current.unitProfile == custom) {
            DisplayPreferencesCodec.encode(custom).forEach { (key, value) ->
                editor.putString(CUSTOM_PREFIX + key, value)
            }
        }
        editor.apply()
        _state.value = current.copy(unitProfile = profile, lastCustomUnits = custom)
    }

    /** Atomically transforms the latest complete tuple, avoiding stale Compose callbacks. */
    @Synchronized
    fun updateUnitProfile(transform: (UnitProfile) -> UnitProfile) {
        setUnitProfile(transform(_state.value.unitProfile))
    }

    /** Compatibility entry point; new UI always writes complete profiles. */
    fun setUnitSystem(unitSystem: UnitSystem) = setUnitProfile(
        if (unitSystem == UnitSystem.US_CUSTOMARY) UnitProfile.UNITED_STATES else UnitProfile.METRIC,
    )

    fun setGuideAthleteModel(model: GuideAthleteModel) {
        preferences.edit().putString(DisplayPreferencesCodec.KEY_GUIDE_ATHLETE, model.name).apply()
        _state.value = _state.value.copy(guideAthleteModel = model)
    }

    fun setThemeMode(themeMode: ThemeMode) {
        preferences.edit().putString(DisplayPreferencesCodec.KEY_THEME, themeMode.name).apply()
        _state.value = _state.value.copy(themeMode = themeMode)
    }

    fun setDynamicColor(enabled: Boolean) {
        preferences.edit().putString(DisplayPreferencesCodec.KEY_DYNAMIC_COLOR, enabled.toString()).apply()
        _state.value = _state.value.copy(dynamicColor = enabled)
    }

    fun setColorblindMode(enabled: Boolean) {
        preferences.edit().putString(DisplayPreferencesCodec.KEY_COLORBLIND_MODE, enabled.toString()).apply()
        com.openjump.app.tracking.TrackingVisualStyle.colorblindSafe = enabled
        _state.value = _state.value.copy(colorblindMode = enabled)
    }

    private fun read(): DisplayPreferences {
        val snapshot = DisplayPreferencesCodec.Snapshot(
            listOf(
                DisplayPreferencesCodec.KEY_VERSION,
                DisplayPreferencesCodec.KEY_SHORT_LENGTH,
                DisplayPreferencesCodec.KEY_HORIZONTAL_DISTANCE,
                DisplayPreferencesCodec.KEY_ENCODER_DISPLACEMENT,
                DisplayPreferencesCodec.KEY_MASS,
                DisplayPreferencesCodec.KEY_SPEED,
                DisplayPreferencesCodec.KEY_JUMP_TIMING,
                DisplayPreferencesCodec.KEY_LEGACY_SYSTEM,
                DisplayPreferencesCodec.KEY_THEME,
                DisplayPreferencesCodec.KEY_GUIDE_ATHLETE,
                DisplayPreferencesCodec.KEY_DYNAMIC_COLOR,
                DisplayPreferencesCodec.KEY_COLORBLIND_MODE,
            ).associateWith { preferences.getString(it, null) },
        )
        val colorblind = DisplayPreferencesCodec.decodeColorblindMode(snapshot[DisplayPreferencesCodec.KEY_COLORBLIND_MODE])
        com.openjump.app.tracking.TrackingVisualStyle.colorblindSafe = colorblind
        val active = DisplayPreferencesCodec.decode(snapshot)
        val custom = if (active.preset() == UnitPreset.CUSTOM) active else {
            val saved = DisplayPreferencesCodec.Snapshot(
                DisplayPreferencesCodec.encode(active).keys.associateWith { preferences.getString(CUSTOM_PREFIX + it, null) },
            )
            DisplayPreferencesCodec.decode(saved).takeIf { it.preset() == UnitPreset.CUSTOM }
        }
        return DisplayPreferences(
            unitProfile = active,
            lastCustomUnits = custom,
            themeMode = ThemeMode.decode(snapshot[DisplayPreferencesCodec.KEY_THEME]),
            dynamicColor = DisplayPreferencesCodec.decodeDynamicColor(snapshot[DisplayPreferencesCodec.KEY_DYNAMIC_COLOR]),
            colorblindMode = colorblind,
            guideAthleteModel = GuideAthleteModel.decode(snapshot[DisplayPreferencesCodec.KEY_GUIDE_ATHLETE]),
        )
    }

    companion object {
        private const val PREFERENCES_NAME = "openjump_settings"
        private const val CUSTOM_PREFIX = "custom_"
    }
}

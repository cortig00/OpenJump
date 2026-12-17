package com.openjump.app.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.openjump.app.encoder.EncoderExercise
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Consolidated Android SharedPreferences persistence tests for all settings stores:
 * [CameraSettings], [DisplayPreferencesStore], [EncoderSettings], [ExperienceModeStore],
 * [JumpSettings], and [OnboardingPreferencesStore].
 */
@RunWith(AndroidJUnit4::class)
class SettingsStoresInstrumentedTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val cameraPrefs get() = context.getSharedPreferences(CAMERA_SANDBOX, Context.MODE_PRIVATE)
    private val encoderPrefs get() = context.getSharedPreferences(ENCODER_SANDBOX, Context.MODE_PRIVATE)
    private val jumpPrefs get() = context.getSharedPreferences(JUMP_SANDBOX, Context.MODE_PRIVATE)
    private val appPrefs get() = context.getSharedPreferences("openjump_settings", Context.MODE_PRIVATE)

    @Before
    @After
    fun resetAllSandboxes() {
        cameraPrefs.edit().clear().commit()
        encoderPrefs.edit().clear().commit()
        jumpPrefs.edit().clear().commit()
        appPrefs.edit().clear().commit()
    }

    // --- CameraSettings split recording FPS -----------------------------------------------------

    @Test
    fun cameraLegacyValuesCopyToBothModesOnceAndPreserveLegacy() {
        listOf(CameraSettings.AUTO, 60, 120, 240).forEach { legacy ->
            cameraPrefs.edit().clear().commit()
            cameraPrefs.edit().putInt(RecordingFpsPolicy.LEGACY_KEY, legacy).commit()
            assertFalse(cameraPrefs.contains(RecordingFpsPolicy.SPLIT_DONE_KEY))

            val fresh = CameraSettings(cameraPrefs)
            assertEquals(legacy, fresh.getPreferredFps(RecordingUse.JUMPS))
            assertEquals(legacy, fresh.getPreferredFps(RecordingUse.ENCODER))
            assertEquals(legacy, fresh.jumpPreferredFps)
            assertEquals(legacy, fresh.encoderPreferredFps)
            assertEquals(legacy, cameraPrefs.getInt(RecordingFpsPolicy.JUMPS_KEY, MISSING))
            assertEquals(legacy, cameraPrefs.getInt(RecordingFpsPolicy.ENCODER_KEY, MISSING))
            assertTrue(cameraPrefs.getBoolean(RecordingFpsPolicy.SPLIT_DONE_KEY, false))
            assertEquals(legacy, cameraPrefs.getInt(RecordingFpsPolicy.LEGACY_KEY, MISSING))

            val reopened = CameraSettings(cameraPrefs)
            assertEquals(legacy, reopened.jumpPreferredFps)
            assertEquals(legacy, reopened.encoderPreferredFps)
            assertEquals(legacy, reopened.preferredFps)
        }
    }

    @Test
    fun cameraFreshInstallFirstWriteIndependenceAndInvalidNormalization() {
        // Fresh install defaults to Auto/Auto
        val fresh = CameraSettings(cameraPrefs)
        assertEquals(CameraSettings.AUTO, fresh.getPreferredFps(RecordingUse.JUMPS))
        assertEquals(CameraSettings.AUTO, fresh.getPreferredFps(RecordingUse.ENCODER))
        assertTrue(cameraPrefs.getBoolean(RecordingFpsPolicy.SPLIT_DONE_KEY, false))

        // First write snapshots legacy to both before overwriting only selected mode
        cameraPrefs.edit().clear().putInt(RecordingFpsPolicy.LEGACY_KEY, 120).commit()
        CameraSettings(cameraPrefs).setPreferredFps(RecordingUse.JUMPS, 60)
        assertEquals(60, CameraSettings(cameraPrefs).jumpPreferredFps)
        assertEquals(120, CameraSettings(cameraPrefs).encoderPreferredFps)
        assertEquals(120, cameraPrefs.getInt(RecordingFpsPolicy.LEGACY_KEY, MISSING))

        cameraPrefs.edit().clear().putInt(RecordingFpsPolicy.LEGACY_KEY, 120).commit()
        CameraSettings(cameraPrefs).setPreferredFps(RecordingUse.ENCODER, 240)
        assertEquals(120, CameraSettings(cameraPrefs).jumpPreferredFps)
        assertEquals(240, CameraSettings(cameraPrefs).encoderPreferredFps)

        // Independent resets & unrelated preferences preserved
        cameraPrefs.edit().clear()
            .putInt(RecordingFpsPolicy.LEGACY_KEY, 60)
            .putBoolean("jump_recording_guide_seen", true)
            .putString("unrelated_probe", "retain")
            .commit()
        CameraSettings(cameraPrefs).setPreferredFps(RecordingUse.JUMPS, 240)
        CameraSettings(cameraPrefs).setPreferredFps(RecordingUse.JUMPS, CameraSettings.AUTO)
        assertEquals(CameraSettings.AUTO, CameraSettings(cameraPrefs).jumpPreferredFps)
        assertEquals(60, CameraSettings(cameraPrefs).encoderPreferredFps)
        assertEquals(60, cameraPrefs.getInt(RecordingFpsPolicy.LEGACY_KEY, MISSING))
        assertTrue(cameraPrefs.getBoolean("jump_recording_guide_seen", false))
        assertEquals("retain", cameraPrefs.getString("unrelated_probe", null))

        // Invalid raw 480 is preserved in storage but normalizes to Auto
        cameraPrefs.edit().clear().putInt(RecordingFpsPolicy.LEGACY_KEY, 480).commit()
        val rawSettings = CameraSettings(cameraPrefs)
        assertEquals(480, rawSettings.jumpPreferredFps)
        assertEquals(480, rawSettings.encoderPreferredFps)
        assertEquals(CameraSettings.AUTO, CameraSettings.normalizePreferredFps(480, CameraSettings.PRODUCT_FPS))
        assertEquals(CameraSettings.AUTO, CameraSettings.normalizePreferredFps(480, listOf(60, 120, 240)))
    }

    @Test
    fun cameraConcurrentFirstWritesPreserveBothSelections() {
        repeat(10) {
            cameraPrefs.edit().clear().putInt(RecordingFpsPolicy.LEGACY_KEY, 60).commit()
            val start = CountDownLatch(1)
            val failure = AtomicReference<Throwable?>(null)
            val threads = listOf(RecordingUse.JUMPS to 120, RecordingUse.ENCODER to 240).map { (use, fps) ->
                Thread {
                    try {
                        check(start.await(5, TimeUnit.SECONDS))
                        CameraSettings(cameraPrefs).setPreferredFps(use, fps)
                    } catch (error: Throwable) {
                        failure.compareAndSet(null, error)
                    }
                }.apply { start() }
            }
            start.countDown()
            threads.forEach { it.join(5_000); assertFalse("Writer must terminate", it.isAlive) }
            failure.get()?.let { throw AssertionError("Concurrent write failed", it) }
            assertEquals(120, CameraSettings(cameraPrefs).jumpPreferredFps)
            assertEquals(240, CameraSettings(cameraPrefs).encoderPreferredFps)
            assertEquals(60, cameraPrefs.getInt(RecordingFpsPolicy.LEGACY_KEY, MISSING))
        }
    }

    // --- DisplayPreferencesStore ----------------------------------------------------------------

    @Test
    fun displayPreferencesAtomicProfileTransformsAndMarkedPartialFallback() {
        val profile = UnitProfile(
            ShortLengthUnit.INCH,
            HorizontalDistanceUnit.FOOT,
            EncoderDisplacementUnit.MILLIMETER,
            MassUnit.POUND,
            SpeedUnit.FEET_PER_SECOND,
            JumpTimingUnit.SECOND,
        )
        DisplayPreferencesStore(context).setUnitProfile(profile)
        assertEquals(profile, DisplayPreferencesStore(context).state.value.unitProfile)
        assertEquals("1", appPrefs.getString(DisplayPreferencesCodec.KEY_VERSION, null))
        listOf(
            DisplayPreferencesCodec.KEY_SHORT_LENGTH,
            DisplayPreferencesCodec.KEY_HORIZONTAL_DISTANCE,
            DisplayPreferencesCodec.KEY_ENCODER_DISPLACEMENT,
            DisplayPreferencesCodec.KEY_MASS,
            DisplayPreferencesCodec.KEY_SPEED,
            DisplayPreferencesCodec.KEY_JUMP_TIMING,
        ).forEach { requireNotNull(appPrefs.getString(it, null)) }

        appPrefs.edit().clear().commit()
        val store = DisplayPreferencesStore(context)
        store.updateUnitProfile { it.copy(shortLength = ShortLengthUnit.INCH) }
        store.updateUnitProfile { it.copy(mass = MassUnit.POUND) }
        assertEquals(ShortLengthUnit.INCH, store.state.value.unitProfile.shortLength)
        assertEquals(MassUnit.POUND, store.state.value.unitProfile.mass)

        appPrefs.edit().clear()
            .putString(DisplayPreferencesCodec.KEY_VERSION, "1")
            .putString(DisplayPreferencesCodec.KEY_LEGACY_SYSTEM, "US_CUSTOMARY")
            .putString(DisplayPreferencesCodec.KEY_SHORT_LENGTH, "in")
            .commit()
        assertEquals(UnitProfile.METRIC, DisplayPreferencesStore(context).state.value.unitProfile)
    }

    // --- EncoderSettings default loads ----------------------------------------------------------

    @Test
    fun encoderDefaultLoadsPersistResetValidateAndRecoverFromCorruptValues() {
        val settings = EncoderSettings(encoderPrefs)
        EncoderExercise.entries.forEach { assertEquals(0.0, settings.defaultLoadKg(it), 0.0) }
        val values = listOf(131.54, 80.25, 45.359237, 0.12345678912345678, 92.5, 67.25)
        EncoderExercise.entries.zip(values).forEach { (exercise, value) -> settings.setDefaultLoadKg(exercise, value) }
        EncoderExercise.entries.zip(values).forEach { (exercise, value) ->
            assertEquals(value.toRawBits(), EncoderSettings(encoderPrefs).defaultLoadKg(exercise).toRawBits())
        }

        // Reset preserves plate diameter and unrelated keys
        settings.defaultPlateDiameterCm = 40.0
        encoderPrefs.edit().putString("unrelated", "retain").commit()
        settings.resetDefaultLoads()
        EncoderExercise.entries.forEach { assertEquals(0.0, EncoderSettings(encoderPrefs).defaultLoadKg(it), 0.0) }
        assertEquals(40.0, settings.defaultPlateDiameterCm, 0.0)
        assertEquals("retain", encoderPrefs.getString("unrelated", null))

        // Invalid writes rejected without changing existing values
        val bench = EncoderExercise.BENCH_PRESS
        settings.setDefaultLoadKg(bench, 80.25)
        for (value in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) { settings.setDefaultLoadKg(bench, value) }
            assertEquals(80.25, settings.defaultLoadKg(bench), 0.0)
        }
        assertEquals(0.0, settings.defaultLoadKg(EncoderExercise.SQUAT), 0.0)

        // Wrongly typed / corrupt entries fall back safely
        val key = "encoder_default_load_kg_BENCH_PRESS"
        encoderPrefs.edit().putFloat(key, 80f).commit()
        assertEquals(0.0, settings.defaultLoadKg(bench), 0.0)
        encoderPrefs.edit().putString(key, "NaN").commit()
        assertEquals(0.0, settings.defaultLoadKg(bench), 0.0)
    }

    // --- ExperienceModeStore --------------------------------------------------------------------

    @Test
    fun experienceModeDefaultsPersistsReversiblyAndMigratesLegacyBoth() {
        assertEquals(ExperienceMode.PERSONAL, ExperienceModeStore(context).mode.value)
        ExperienceModeStore(context).set(ExperienceMode.COACH)
        assertEquals(ExperienceMode.COACH, ExperienceModeStore(context).mode.value)
        ExperienceModeStore(context).set(ExperienceMode.PERSONAL)
        assertEquals(ExperienceMode.PERSONAL, ExperienceModeStore(context).mode.value)

        appPrefs.edit().clear().putString("experience_mode", "BOTH").putLong("selected_athlete_id", 7L).commit()
        assertEquals(ExperienceMode.COACH, ExperienceModeStore(context).mode.value)
        assertEquals(ExperienceMode.COACH.name, appPrefs.getString("experience_mode", null))
        assertEquals(7L, appPrefs.getLong("selected_athlete_id", -1L))
    }

    // --- JumpSettings ---------------------------------------------------------------------------

    @Test
    fun jumpSettingsDefaultsPersistsHandlesCorruptionAndPreservesUnrelatedKeys() {
        assertFalse(JumpSettings.DEFAULT_MARK_MOVEMENT_START)
        assertFalse(JumpSettings(jumpPrefs).markMovementStart)
        assertTrue(jumpPrefs.all.isEmpty())

        JumpSettings(jumpPrefs).markMovementStart = true
        assertTrue(JumpSettings(jumpPrefs).markMovementStart)
        assertTrue(jumpPrefs.getBoolean(JumpSettings.KEY_MARK_MOVEMENT_START, false))

        val settings = JumpSettings(jumpPrefs)
        JumpSettings(jumpPrefs).markMovementStart = false
        assertFalse(settings.markMovementStart)
        assertFalse(JumpSettings(jumpPrefs).markMovementStart)

        jumpPrefs.edit().putString(JumpSettings.KEY_MARK_MOVEMENT_START, "true").commit()
        assertFalse(JumpSettings(jumpPrefs).markMovementStart)
        jumpPrefs.edit().putInt(JumpSettings.KEY_MARK_MOVEMENT_START, 1).commit()
        assertFalse(JumpSettings(jumpPrefs).markMovementStart)
        JumpSettings(jumpPrefs).markMovementStart = true
        assertTrue(JumpSettings(jumpPrefs).markMovementStart)

        jumpPrefs.edit().clear()
            .putString("unrelated_string", "retain")
            .putInt("unrelated_int", 7)
            .putBoolean("another_flag", true)
            .commit()
        settings.markMovementStart = true
        settings.markMovementStart = false
        assertEquals("retain", jumpPrefs.getString("unrelated_string", null))
        assertEquals(7, jumpPrefs.getInt("unrelated_int", -1))
        assertTrue(jumpPrefs.getBoolean("another_flag", false))
        assertEquals(
            setOf("unrelated_string", "unrelated_int", "another_flag", JumpSettings.KEY_MARK_MOVEMENT_START),
            jumpPrefs.all.keys,
        )
    }

    // --- OnboardingPreferencesStore -------------------------------------------------------------

    @Test
    fun onboardingLifecycleMigratesExistingDataAndPreservesPendingAcrossRestarts() {
        val suffix = UUID.randomUUID().toString()
        val prefs = context.getSharedPreferences("onboarding_test_$suffix", Context.MODE_PRIVATE)
        val dbFile = File(context.cacheDir, "onboarding_test_$suffix.db")
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = prefs
            override fun getDatabasePath(name: String): File = dbFile
        }
        try {
            // Fresh install persists PENDING synchronously before Room bootstrap
            prefs.edit().clear().commit()
            assertFalse(dbFile.exists())
            val firstLaunch = OnboardingPreferencesStore(isolated)
            assertEquals(OnboardingCompletion.PENDING, firstLaunch.completion.value)
            assertEquals("PENDING", prefs.getString("onboarding_completion", null))
            assertFalse(dbFile.exists())

            // Pending partial flow survives restart even after DB exists, then completes cleanly
            dbFile.createNewFile()
            val restarted = OnboardingPreferencesStore(isolated)
            assertEquals(OnboardingCompletion.PENDING, restarted.completion.value)
            restarted.completeOnboarding()
            assertEquals(OnboardingCompletion.COMPLETED, OnboardingPreferencesStore(isolated).completion.value)

            // Existing database migrates fresh preferences to COMPLETED
            prefs.edit().clear().commit()
            assertEquals(OnboardingCompletion.COMPLETED, OnboardingPreferencesStore(isolated).completion.value)
            assertEquals("COMPLETED", prefs.getString("onboarding_completion", null))

            // Existing settings or old tool selection keys migrate to COMPLETED
            prefs.edit().clear().commit()
            dbFile.delete()
            prefs.edit().putBoolean("display_units_us", true).commit()
            assertEquals(OnboardingCompletion.COMPLETED, OnboardingPreferencesStore(isolated).completion.value)

            prefs.edit().clear().putBoolean("onboarding_tool_jumps", false)
                .putBoolean("onboarding_tool_encoder", false).commit()
            assertEquals(OnboardingCompletion.COMPLETED, OnboardingPreferencesStore(isolated).completion.value)
        } finally {
            prefs.edit().clear().commit()
            dbFile.delete()
        }
    }

    private companion object {
        const val CAMERA_SANDBOX = "camera-recording-sandbox-storage"
        const val ENCODER_SANDBOX = "encoder-default-loads-storage-test"
        const val JUMP_SANDBOX = "jump-marking-settings-sandbox"
        const val MISSING = -999
    }
}

package com.openjump.app.ui.settings

import android.content.Context
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.openjump.app.R
import com.openjump.app.settings.CameraSettings
import com.openjump.app.settings.RecordingUse
import com.openjump.app.ui.theme.OpenJumpTheme
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Sandbox UI coverage for the unified Camera FPS bottom sheet (Jumps & Encoder independent chips).
 * Renders the real SettingsScreen with an isolated [CameraSettings] override;
 * never clears production `openjump_settings`.
 */
@RunWith(AndroidJUnit4::class)
class RecordingModeSettingsInstrumentedTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val appContext: Context = ApplicationProvider.getApplicationContext()
    private val prefs get() =
        appContext.getSharedPreferences(SANDBOX_NAME, Context.MODE_PRIVATE)
    private lateinit var strings: Context
    private data class RenderSpec(
        val settings: CameraSettings,
        val context: Context,
        val config: Configuration,
        val dark: Boolean,
        val fontScale: Float,
        val generation: Int,
    )
    private val rendered = mutableStateOf<RenderSpec?>(null)
    private var contentInstalled = false
    private var generation = 0

    @Before
    @After
    fun resetSandbox() {
        appContext.getSharedPreferences(SANDBOX_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun render(
        cameraSettings: CameraSettings,
        language: String = "en",
        dark: Boolean = false,
        fontScale: Float = 1f,
    ) {
        val config = Configuration(appContext.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(language))
        }
        strings = appContext.createConfigurationContext(config)
        val spec = RenderSpec(cameraSettings, strings, config, dark, fontScale, ++generation)
        compose.runOnIdle { rendered.value = spec }
        if (!contentInstalled) {
            compose.setContent {
                rendered.value?.let { current ->
                    key(current.generation) {
                        CompositionLocalProvider(
                            LocalContext provides current.context,
                            LocalActivityResultRegistryOwner provides compose.activity,
                            LocalConfiguration provides current.config,
                            LocalDensity provides Density(LocalDensity.current.density, current.fontScale),
                        ) {
                            OpenJumpTheme(darkTheme = current.dark) {
                                SettingsScreen(
                                    onPrivacySelected = {},
                                    onAboutSelected = {},
                                    onUnitsSelected = {},
                                    cameraSettingsOverride = current.settings,
                                )
                            }
                        }
                    }
                }
            }
            contentInstalled = true
        }
        compose.waitForIdle()
    }

    private fun openCameraFpsSheet() {
        compose.onNodeWithTag("settings-screen-list")
            .performScrollToNode(hasTestTag("settings-camera-fps"))
        compose.onNodeWithTag("settings-camera-fps").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("settings-fps-picker-title")
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun dismissPicker() {
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
            .sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("settings-fps-picker-title")
                .fetchSemanticsNodes().isEmpty()
        }
        compose.waitForIdle()
    }

    @Test
    fun bothModesPickIndependentlyInUnifiedSheetAndPersistAcrossFreshRender() {
        render(CameraSettings(prefs))

        openCameraFpsSheet()
        compose.onNodeWithTag("settings-fps-picker-title")
            .assertIsDisplayed()
            .assertTextEquals(strings.getString(R.string.settings_camera_fps_title))
        compose.onNodeWithTag("settings-fps-jumps").assertIsDisplayed()
        compose.onNodeWithTag("settings-fps-encoder").assertIsDisplayed()

        // Choose 120 fps for Jumps and verify Encoder stays Auto.
        compose.onNodeWithTag("settings-fps-jumps-120").performClick()
        assertEquals(120, CameraSettings(prefs).getPreferredFps(RecordingUse.JUMPS))
        assertEquals(CameraSettings.AUTO, CameraSettings(prefs).getPreferredFps(RecordingUse.ENCODER))

        // Choose 60 fps for Encoder and verify Jumps stays 120 fps.
        compose.onNodeWithTag("settings-fps-encoder-60").performClick()
        assertEquals(120, CameraSettings(prefs).getPreferredFps(RecordingUse.JUMPS))
        assertEquals(60, CameraSettings(prefs).getPreferredFps(RecordingUse.ENCODER))

        compose.onNodeWithTag("settings-fps-jumps-120").assertIsSelected()
        compose.onNodeWithTag("settings-fps-encoder-60").assertIsSelected()
        compose.onNodeWithText(strings.getString(R.string.settings_frame_interval, 1000.0 / 120)).assertExists()
        compose.onNodeWithText(strings.getString(R.string.settings_frame_interval, 1000.0 / 60)).assertExists()
        dismissPicker()

        // Fresh render with a fresh CameraSettings instance persists both selections.
        render(CameraSettings(prefs))
        assertEquals(120, CameraSettings(prefs).getPreferredFps(RecordingUse.JUMPS))
        assertEquals(60, CameraSettings(prefs).getPreferredFps(RecordingUse.ENCODER))

        openCameraFpsSheet()
        compose.onNodeWithTag("settings-fps-jumps-120").assertIsSelected()
        compose.onNodeWithTag("settings-fps-encoder-60").assertIsSelected()
        dismissPicker()
    }

    @Test
    fun largeFontDarkSpanishKeepsUnifiedFpsSheetAndBothGroupsReachable() {
        render(CameraSettings(prefs), language = "es", dark = true, fontScale = 1.5f)

        openCameraFpsSheet()
        compose.onNodeWithTag("settings-fps-picker-title")
            .assertIsDisplayed()
            .assertTextEquals(strings.getString(R.string.settings_camera_fps_title))
        compose.onNodeWithTag("settings-fps-jumps").assertIsDisplayed()
        compose.onNodeWithTag("settings-fps-jumps-120").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings-fps-encoder-60").performScrollTo().assertIsDisplayed()
        dismissPicker()
    }

    @Test
    fun unsupportedRatesAreDisabledWithoutReplacingTheStoredPreference() {
        compose.setContent {
            OpenJumpTheme {
                FrameRateCard("Test", "fps", 240, setOf(30, 60)) { error("No automatic replacement") }
            }
        }
        compose.onNodeWithTag("fps-120").assertIsNotEnabled()
        compose.onNodeWithTag("fps-240").assertIsSelected().assertIsNotEnabled()
        compose.onNodeWithTag("fps-60").assertIsDisplayed()
    }

    private companion object {
        const val SANDBOX_NAME = "camera-recording-sandbox-ui"
    }
}

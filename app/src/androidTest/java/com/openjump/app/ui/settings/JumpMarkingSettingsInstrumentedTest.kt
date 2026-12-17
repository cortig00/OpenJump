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
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.openjump.app.R
import com.openjump.app.settings.CameraSettings
import com.openjump.app.settings.JumpSettings
import com.openjump.app.ui.theme.OpenJumpTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

/**
 * Renders the real SettingsScreen with sandboxed [JumpSettings] (and sandboxed camera settings),
 * so the production `openjump_settings` file is only ever read to prove it was not modified.
 */
@RunWith(AndroidJUnit4::class)
class JumpMarkingSettingsInstrumentedTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val appContext: Context = ApplicationProvider.getApplicationContext()
    private val prefs get() = appContext.getSharedPreferences(SANDBOX_NAME, Context.MODE_PRIVATE)
    private val cameraPrefs get() = appContext.getSharedPreferences(CAMERA_SANDBOX_NAME, Context.MODE_PRIVATE)
    private lateinit var strings: Context
    private data class RenderSpec(
        val settings: JumpSettings,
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
        prefs.edit().clear().commit()
        cameraPrefs.edit().clear().commit()
    }

    private fun productionSettingsSnapshot(): Map<String, *> =
        appContext.getSharedPreferences(JumpSettings.PREFERENCES_NAME, Context.MODE_PRIVATE).all.toMap()

    private fun render(
        settings: JumpSettings,
        language: String = "en",
        dark: Boolean = false,
        fontScale: Float = 1f,
    ) {
        val config = Configuration(appContext.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(language))
        }
        strings = appContext.createConfigurationContext(config)
        val spec = RenderSpec(settings, strings, config, dark, fontScale, ++generation)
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
                                    cameraSettingsOverride = CameraSettings(cameraPrefs),
                                    jumpSettingsOverride = current.settings,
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

    private fun openMarking() {
        compose.onNodeWithTag("settings-screen-list").performScrollToNode(hasTestTag(ENTRY_TAG))
        compose.onNodeWithTag(ENTRY_TAG).assertHeightIsAtLeast(48.dp).performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag(BASIC).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
    }

    @Test
    fun selectingAnAnalysisModePersistsAcrossFreshCompositions() {
        val productionBefore = productionSettingsSnapshot()
        render(JumpSettings(prefs))
        openMarking()
        compose.onNodeWithTag(BASIC).assertIsSelected()
        assertFalse(JumpSettings(prefs).markMovementStart)
        compose.onNodeWithTag(ADVANCED).performClick()
        compose.waitForIdle()
        assertTrue(JumpSettings(prefs).markMovementStart)

        render(JumpSettings(prefs))
        openMarking()
        compose.onNodeWithTag(ADVANCED).assertIsSelected()
        compose.onNodeWithTag(BASIC).performClick()
        compose.waitForIdle()
        assertFalse(JumpSettings(prefs).markMovementStart)
        assertEquals(productionBefore, productionSettingsSnapshot())
    }

    @Test
    fun largeFontDarkAndLightKeepBothEventSequencesReachable() {
        for (dark in listOf(true, false)) {
            render(JumpSettings(prefs), language = "es", dark = dark, fontScale = 1.5f)
            openMarking()
            compose.onNodeWithText(strings.getString(R.string.settings_jump_mark_start_description))
                .performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag(BASIC).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            compose.onNodeWithTag(ADVANCED).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            compose.onNodeWithTag(if (dark) ADVANCED else BASIC).performScrollTo().performClick()
            compose.waitForIdle()
            assertEquals(dark, JumpSettings(prefs).markMovementStart)
        }
    }

    private companion object {
        const val SANDBOX_NAME = "jump-marking-sandbox-ui"
        const val CAMERA_SANDBOX_NAME = "jump-marking-camera-sandbox-ui"
        const val BASIC = "settings-jump-basic"
        const val ADVANCED = "settings-jump-advanced"
        const val ENTRY_TAG = "settings-jump-mark-start"
    }
}

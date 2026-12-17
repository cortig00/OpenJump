package com.openjump.app.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.openjump.app.R
import com.openjump.app.settings.WeightRulerStepOption
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.video.DemoSampleVideo.EncoderExample
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VisualSettingsInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun galleryOpensTheCorrectExampleAndClosesOnce() {
        val events = mutableListOf<String>()
        compose.setContent {
            OpenJumpTheme {
                SampleVideosSheet(
                    onTryDemoJump = { events.add("jump") },
                    onTryDemoEncoder = { events.add(it.name) },
                    onDismiss = { events.add("dismiss") },
                )
            }
        }
        for (tag in listOf("jump", "encoder", "pull-up")) {
            compose.onNodeWithTag("settings-sample-video-$tag").performScrollTo().assertIsDisplayed().performClick()
        }
        compose.runOnIdle {
            assertEquals(listOf("dismiss", "jump", "dismiss", EncoderExample.SQUAT.name, "dismiss", EncoderExample.PULL_UP.name), events)
        }
    }

    @Test fun stepCardsAreMutuallyExclusive() {
        compose.setContent {
            OpenJumpTheme {
                var selected by remember { mutableStateOf(WeightRulerStepOption.FINE) }
                WeightStepChoices(selected) { selected = it }
            }
        }
        WeightRulerStepOption.entries.forEach {
            compose.onNodeWithTag("settings-step-$it").performClick().assertIsSelected()
        }
    }

    @Test fun exportAndBackupStillRequireSeparatePrivacyConfirmations() {
        compose.setContent {
            OpenJumpTheme {
                SettingsScreen(onAboutSelected = {}, onPrivacySelected = {}, onUnitsSelected = {})
            }
        }
        val choices = listOf(
            R.string.settings_export_csv to R.string.settings_export_privacy_title,
            R.string.settings_export_json to R.string.settings_export_privacy_title,
            R.string.settings_backup_create to R.string.settings_backup_privacy_title,
        )
        choices.forEach { (action, confirmation) ->
            compose.onNodeWithTag("settings-screen-list").performScrollToNode(hasTestTag("settings-data-backup"))
            compose.onNodeWithTag("settings-data-backup").performClick()
            compose.onNodeWithText(compose.activity.getString(action)).performScrollTo().performClick()
            compose.onNodeWithText(compose.activity.getString(confirmation)).assertIsDisplayed()
            compose.onNodeWithText(compose.activity.getString(R.string.common_cancel)).performClick()
        }
    }
}

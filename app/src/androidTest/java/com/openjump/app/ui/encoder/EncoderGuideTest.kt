package com.openjump.app.ui.encoder

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.openjump.app.ui.theme.OpenJumpTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EncoderGuideTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun setupOpensGuideWithTwelveSecondPlayback() {
        val help = mutableStateOf(false)
        rule.setContent {
            OpenJumpTheme(darkTheme = true) {
                if (help.value) {
                    EncoderMethodologyScreen { help.value = false }
                } else {
                    EncoderSetupScreen(
                        onBack = {}, onHowItWorks = { help.value = true }, onAthleteSelected = {},
                        onImport = { _, _, _ -> }, onRecord = { _, _ -> },
                    )
                }
            }
        }
        rule.onNodeWithTag("encoder-open-guide").assertIsDisplayed().performClick()
        rule.onNodeWithTag("encoder-guide-squat").assertIsDisplayed()
        val slider = rule.onNodeWithTag("encoder-guide-seek").assertIsDisplayed()
        fun progress() = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(12000f, progress().range.endInclusive, 0f)
        if (!ValueAnimator.areAnimatorsEnabled()) assertEquals(12000f, progress().current, 0f)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(8500f) }
        assertEquals(8500f, progress().current, 1f)
        rule.mainClock.autoAdvance = false
        try {
            rule.onNodeWithTag("encoder-guide-replay").performClick()
            rule.mainClock.advanceTimeBy(400)
            assertTrue(progress().current in 1f..500f)
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    @Test fun switchingToDistanceReplacesTheExampleAndResetsPlayback() {
        rule.setContent {
            OpenJumpTheme(darkTheme = false) { EncoderMethodologyScreen {} }
        }
        val squat = rule.onNodeWithTag("encoder-guide-select-squat")
        val pullup = rule.onNodeWithTag("encoder-guide-select-pullup")
        val seek = rule.onNodeWithTag("encoder-guide-seek")
        squat.assertIsSelected()
        seek.performSemanticsAction(SemanticsActions.SetProgress) { it(4500f) }
        pullup.assertIsDisplayed().performClick().assertIsSelected()
        rule.onNodeWithTag("encoder-guide-squat").assertDoesNotExist()
        rule.onNodeWithTag("encoder-guide-pullup").assertIsDisplayed()
        val progress = seek.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
        if (!ValueAnimator.areAnimatorsEnabled()) assertEquals(12000f, progress, 0f)
        seek.performSemanticsAction(SemanticsActions.SetProgress) { it(8500f) }
        assertEquals(8500f, seek.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current, 1f)
        squat.performClick().assertIsSelected()
        rule.onNodeWithTag("encoder-guide-pullup").assertDoesNotExist()
        rule.onNodeWithTag("encoder-guide-squat").assertIsDisplayed()
    }

    @Test fun returningFromCalculationsRestoresResultsAndPausedPullUp() {
        rule.setContent {
            OpenJumpTheme(darkTheme = true) { EncoderMethodologyScreen {} }
        }
        fun tap(tag: String) = rule.onNodeWithTag(tag).performScrollTo().performClick()
        fun back() = rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        tap("encoder-guide-select-pullup")
        val slider = rule.onNodeWithTag("encoder-guide-seek")
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(4500f) }
        tap("encoder-guide-open-RESULTS")
        tap("encoder-help-loss")
        tap("encoder-guide-open-CALCULATIONS")
        rule.onNodeWithTag("encoder-help-formula-MCV").assertExists()
        back()
        rule.onNodeWithTag("encoder-help-loss").assertExists()
        back()
        rule.onNodeWithTag("encoder-guide-select-pullup").assertIsSelected()
        assertEquals(4500f, slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current, 1f)
    }

    @Test fun calibrationTargetAndVelocityTraceAreVisibleInBothThemes() {
        for (method in EncoderGuideMethod.entries) verifyExample(method)
    }

    private fun verifyExample(method: EncoderGuideMethod) {
        val export = InstrumentationRegistry.getArguments().getString("encoderEvidence") == "true"
        for (dark in listOf(false, true)) {
            val illustration = EncoderIllustration(dark, method)
            val bitmap = Bitmap.createBitmap(1000, 550, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            fun draw(time: Float) = illustration.draw(canvas, time, 1000f, 550f)
            fun pixel(x: Int, y: Int) = bitmap.getPixel(x * 5 / 3, y * 5 / 3)
            draw(4500f)
            val scaleLine = pixel(300, 165)
            assertTrue(Color.red(scaleLine) > Color.blue(scaleLine) + 60)
            if (method == EncoderGuideMethod.DISTANCE) {
                for (x in listOf(170, 430)) {
                    val pin = pixel(x, 165)
                    assertTrue(Color.red(pin) > Color.blue(pin) + 60)
                }
                // The first half of a pull-up moves upward. Its velocity is above the baseline.
                draw(7750f)
                val peak = pixel(376, 101)
                assertTrue(Color.blue(peak) > Color.red(peak) + 50)
            }
            draw(5800f)
            val center = pixel(300, 165)
            assertTrue(Color.green(center) > Color.red(center) + 60)
            draw(12000f)
            assertEquals(dark, Color.luminance(pixel(20, 20)) < .4f)
            val crossing = pixel(431, 166)
            assertTrue(Color.blue(crossing) > Color.red(crossing) + 50)
            if (export) {
                val theme = if (dark) "dark" else "light"
                val directory = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
                    .resolve("encoder-guide/${method.scene}/$theme").apply { mkdirs() }
                for (i in 0 until 240) {
                    draw(i * 50f)
                    directory.resolve("$i.png").outputStream().use {
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                    }
                }
            }
            bitmap.recycle()
        }
    }
}

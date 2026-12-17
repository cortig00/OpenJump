package com.openjump.app.ui.jumps

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.ui.protocol.JumpProtocolGuideSheet
import com.openjump.app.ui.protocol.ProtocolGuidanceCatalog
import com.openjump.app.ui.theme.OpenJumpTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CmjGuideTest {
    @get:Rule val rule = createComposeRule()

    @Test fun lightJumpCardOpensAnimationAndSwitchingProtocolRemovesIt() {
        rule.setContent {
            OpenJumpTheme(darkTheme = false) { JumpsScreen(onBack = {}) }
        }
        rule.onNodeWithTag("cmj-open-animation").performScrollTo().performClick()
        rule.onNodeWithTag("cmj-guide-CMJ").assertIsDisplayed()
        rule.onNodeWithTag("cmj-guide-seek").performSemanticsAction(SemanticsActions.SetProgress) { it(CMJ_APEX_MS) }
        rule.onNodeWithTag("cmj-guide-play").assertIsDisplayed()
        // The sheet and underlying screen both have a row of tabs.
        rule.onAllNodesWithTag("jump-chip-${ProtocolId.SJ.storageKey}").onLast().performClick()
        rule.onNodeWithTag("cmj-guide-CMJ").assertDoesNotExist()
        rule.onNodeWithTag("sj-guide-SJ").assertIsDisplayed()
    }

    @Test fun darkProtocolSetupGuideSupportsPlayback() {
        rule.setContent {
            OpenJumpTheme(darkTheme = true) {
                val guide = checkNotNull(ProtocolGuidanceCatalog.forProtocol(ProtocolId.CMJ))
                JumpProtocolGuideSheet(ProtocolId.CMJ, guide) {}
            }
        }
        rule.onNodeWithTag("cmj-guide-CMJ").assertIsDisplayed()
        val slider = rule.onNodeWithTag("cmj-guide-seek")
        if (ValueAnimator.areAnimatorsEnabled()) {
            rule.onNodeWithTag("cmj-guide-replay").performScrollTo().performClick()
        } else {
            fun position() = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
            assertEquals(CMJ_APEX_MS, position(), 1f)
            rule.mainClock.autoAdvance = false
            try {
                rule.onNodeWithTag("cmj-guide-play").performClick()
                rule.mainClock.advanceTimeBy(400)
                assertTrue(position() in 1f..500f)
            } finally {
                rule.mainClock.autoAdvance = true
            }
        }
        slider.assertIsDisplayed()
    }

    @Test fun bothThemesShowAVisibleFloorAndDifferentPoses() {
        val export = InstrumentationRegistry.getArguments().getString("cmjEvidence") == "true"
        for (dark in listOf(false, true)) {
            val illustration = JumpGuideIllustration(dark, ProtocolId.CMJ)
            val bitmap = Bitmap.createBitmap(800, 440, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            fun draw(time: Float) = illustration.draw(canvas, time, 800f, 440f)
            draw(0f)
            val background = Color.luminance(bitmap.getPixel(40, 40))
            assertEquals(dark, background < .4f)
            val floor = Color.luminance(bitmap.getPixel(128, 392))
            assertTrue(kotlin.math.abs(floor - background) > .25f)
            val standing = bitmap.copy(Bitmap.Config.ARGB_8888, false)
            draw(CMJ_APEX_MS)
            assertFalse(standing.sameAs(bitmap))
            draw(6000f)
            assertTrue(standing.sameAs(bitmap))
            if (export) {
                val name = if (dark) "dark" else "light"
                val directory = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir.resolve("cmj-$name")
                directory.mkdirs()
                for (frame in 0 until 120) {
                    draw(frame * 50f)
                    directory.resolve("$frame.png").outputStream().use {
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                    }
                }
            }
        }
    }
}

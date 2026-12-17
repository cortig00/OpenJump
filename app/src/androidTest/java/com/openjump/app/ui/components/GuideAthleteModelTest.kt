package com.openjump.app.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.openjump.app.OpenJumpApp
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.settings.DisplayPreferencesStore
import com.openjump.app.settings.GuideAthleteModel
import com.openjump.app.ui.angles.AngleAnimationGuide
import com.openjump.app.ui.angles.AngleGuideIllustration
import com.openjump.app.ui.encoder.EncoderAnimationGuide
import com.openjump.app.ui.encoder.EncoderGuideMethod
import com.openjump.app.ui.encoder.EncoderIllustration
import com.openjump.app.ui.jumps.JumpAnimationGuide
import com.openjump.app.ui.jumps.JumpGuideIllustration
import com.openjump.app.ui.mobility.MobilityIllustration
import com.openjump.app.ui.mobility.MobilityVisualGuide
import com.openjump.app.ui.theme.OpenJumpTheme
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GuideAthleteModelTest {
    @get:Rule val rule = createComposeRule()

    @Test fun changingModelKeepsFrameAndFollowsTheUserAcrossGuides() {
        val app = ApplicationProvider.getApplicationContext<OpenJumpApp>()
        val store = app.displayPreferencesStore
        val initial = store.state.value
        val screen = mutableStateOf(0)
        try {
            store.setGuideAthleteModel(GuideAthleteModel.MALE)
            rule.setContent {
                OpenJumpTheme(darkTheme = false) {
                    when (screen.value) {
                        0 -> AngleAnimationGuide()
                        1 -> EncoderAnimationGuide()
                        2 -> JumpAnimationGuide(ProtocolId.CMJ, null, "CMJ")
                        else -> MobilityVisualGuide(MobilityTest.HIP_FLEXION, "1", true, {}, "")
                    }
                }
            }
            val seek = rule.onNodeWithTag("angle-guide-seek")
            fun time() = seek.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
            fun assertNoPlayerSelector(prefix: String) {
                for (option in GuideAthleteModel.entries) {
                    rule.onNodeWithTag("$prefix-model-${option.name.lowercase()}").assertDoesNotExist()
                }
            }
            assertNoPlayerSelector("angle-guide")
            seek.performSemanticsAction(SemanticsActions.SetProgress) { it(8450f) }
            store.setGuideAthleteModel(GuideAthleteModel.FEMALE)
            rule.waitForIdle()
            assertEquals(8450f, time(), 1f)
            assertEquals(GuideAthleteModel.FEMALE, DisplayPreferencesStore(app).state.value.guideAthleteModel)
            rule.mainClock.autoAdvance = false
            try {
                rule.onNodeWithTag("angle-guide-play").performClick()
                rule.mainClock.advanceTimeBy(300)
                val before = time()
                store.setGuideAthleteModel(GuideAthleteModel.MALE)
                rule.mainClock.advanceTimeBy(300)
                assertTrue(before > 8450f && time() > before)
            } finally {
                rule.mainClock.autoAdvance = true
            }
            rule.runOnIdle { screen.value = 1 }
            assertNoPlayerSelector("encoder-guide")
            rule.onNodeWithTag("encoder-guide-select-pullup").performClick()
            store.setGuideAthleteModel(GuideAthleteModel.FEMALE)
            rule.onNodeWithTag("encoder-guide-pullup").assertExists()
            rule.runOnIdle { screen.value = 2 }
            assertNoPlayerSelector("cmj-guide")
            rule.onNodeWithTag("cmj-guide-CMJ").assertExists()
            rule.runOnIdle { screen.value = 3 }
            assertNoPlayerSelector("mobility-guide")
            rule.onNodeWithTag("mobility-guide-HIP_FLEXION").assertExists()
            assertEquals(initial.copy(guideAthleteModel = GuideAthleteModel.FEMALE), store.state.value)
        } finally {
            store.setGuideAthleteModel(initial.guideAthleteModel)
        }
    }

    @Test fun everyGuideRendersDistinctModelsInBothThemes() {
        fun compare(draw: (Canvas, GuideAthleteModel) -> Unit) {
            fun render(model: GuideAthleteModel) = Bitmap.createBitmap(600, 330, Bitmap.Config.ARGB_8888)
                .also { draw(Canvas(it), model) }
            val original = render(GuideAthleteModel.MALE)
            val alternative = render(GuideAthleteModel.FEMALE)
            assertFalse(original.sameAs(alternative))
            original.recycle()
            alternative.recycle()
        }
        for (dark in listOf(false, true)) {
            for (method in EncoderGuideMethod.entries) compare { canvas, model ->
                EncoderIllustration(dark, method, model).draw(canvas, 1000f, 600f, 330f)
            }
            for (protocol in ProtocolId.entries) compare { canvas, model ->
                JumpGuideIllustration(dark, protocol, model = model).draw(canvas, 2000f, 600f, 330f)
            }
            for (test in MobilityTest.entries) compare { canvas, model ->
                MobilityIllustration(dark, model).draw(canvas, test, 6000f, 600f, 330f)
            }
            for (time in listOf(1000f, 12000f)) compare { canvas, model ->
                AngleGuideIllustration(dark, model, Locale.US).draw(canvas, time, 600f, 330f)
            }
        }
    }
}

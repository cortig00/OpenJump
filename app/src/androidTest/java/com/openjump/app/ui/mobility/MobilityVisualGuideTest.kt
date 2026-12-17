package com.openjump.app.ui.mobility

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.openjump.app.data.AthleteEntity
import com.openjump.app.data.JumpDatabase
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.ui.theme.OpenJumpTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MobilityVisualGuideTest {
    @get:Rule val rule = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database = Room.inMemoryDatabaseBuilder(context, JumpDatabase::class.java).build()

    @After fun close() = database.close()

    private fun node(tag: String) = rule.onNodeWithTag("mobility-$tag")

    private fun openRoutine() {
        val athlete = AthleteEntity(id = 1L, displayName = "Ana")
        rule.setContent {
            OpenJumpTheme {
                MobilityScreen(
                    activeAthletes = listOf(athlete),
                    selectedAthleteId = athlete.id,
                    initialAthleteId = athlete.id,
                    store = database.mobilityDao(),
                    onBack = {},
                )
            }
        }
        node("new").performClick()
        node("guide-toggle").assertDoesNotExist()
        node("step-continue").performClick()
    }

    @Test fun visibilityFollowsTheRoutineAndNeverChangesReadings() {
        openRoutine()
        node("guide-ANKLE_LUNGE").assertExists()
        node("field-ANKLE_LUNGE-left").performScrollTo().performTextInput("12")
        node("guide-toggle").performScrollTo().performClick()
        node("guide-ANKLE_LUNGE").assertDoesNotExist()
        node("field-ANKLE_LUNGE-left").assertTextContains("12")
        node("step-continue").performClick()
        node("guide-HIP_FLEXION").assertDoesNotExist()
        node("guide-toggle").performClick()
        node("guide-HIP_FLEXION").assertExists()
        node("step-continue").performClick()
        node("guide-SHOULDER_FLEXION").assertExists()
        node("guide-HIP_FLEXION").assertDoesNotExist()
        node("step-continue").performClick()
        node("guide-toggle").assertDoesNotExist()
        node("step-continue").assertIsEnabled()
    }

    @Test fun seekingPausesReplayStartsAtZeroAndStopsAtMeasurement() {
        openRoutine()
        val slider = node("guide-seek")
        // Finish the transition from setup before taking control of the Compose clock.
        slider.assertExists()
        fun position() = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
        rule.mainClock.autoAdvance = false
        try {
            slider.performSemanticsAction(SemanticsActions.SetProgress) { it(2600f) }
            rule.mainClock.advanceTimeBy(600)
            assertEquals(2600f, position(), 1f)
            node("guide-replay").performClick()
            rule.mainClock.advanceTimeBy(350)
            assertTrue(position() in 1f..500f)
            node("guide-play").performClick()
            rule.mainClock.advanceTimeBy(100)
            val pausedAt = position()
            rule.mainClock.advanceTimeBy(450)
            assertEquals(pausedAt, position(), 1f)
            node("guide-play").performClick()
            rule.mainClock.advanceTimeBy(7100)
            assertEquals(6000f, position(), 1f)
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    @Test fun eachDrawingMovesAndSettlesWithTheMeasurementVisible() {
        val guide = MobilityIllustration()
        fun render(test: MobilityTest, time: Float): Bitmap {
            val bitmap = Bitmap.createBitmap(300, 165, Bitmap.Config.ARGB_8888)
            guide.draw(Canvas(bitmap), test, time, 300f, 165f)
            return bitmap
        }
        for (test in MobilityTest.entries) {
            val start = render(test, 0f)
            val moving = render(test, 2000f)
            val end = render(test, 6000f)
            assertFalse(start.sameAs(moving))
            assertFalse(end.sameAs(moving))
            assertTrue(end.sameAs(render(test, 5000f)))
            val pixels = IntArray(300 * 165)
            end.getPixels(pixels, 0, 300, 0, 0, 300, 165)
            assertTrue(test.name, pixels.any { it == 0xffffd277.toInt() })
        }
    }
}

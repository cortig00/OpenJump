package com.openjump.app.ui.selector

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.openjump.app.R
import com.openjump.app.ui.theme.OpenJumpTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class JumpEditUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun tapMarkerEditsButDraggingFromMarkerScrubs() {
        val mapper = PtsTimelineMapper(LongArray(101) { it * 1000L })
        val taps = mutableListOf<Int>()
        val frames = mutableListOf<Int>()
        compose.setContent {
            OpenJumpTheme {
                SportsTimeline(
                    mapper = mapper,
                    selectedIndex = 0,
                    enabled = true,
                    markers = listOf(TimelineMarker(50_000L, "Takeoff", Color.Red)),
                    onPreviewFrame = {},
                    onScrubStart = {},
                    onScrubToFrame = { frames.add(it) },
                    onScrubEnd = {},
                    modifier = Modifier.testTag("timeline"),
                    onMarkerTap = { taps.add(it) },
                )
            }
        }
        val timeline = compose.onNodeWithTag("timeline")
        timeline.performTouchInput { click(Offset(centerX, height * 0.15f)) }
        compose.runOnIdle {
            assertEquals(listOf(0), taps)
            assertTrue(frames.isEmpty())
        }
        timeline.performTouchInput {
            swipe(Offset(centerX, height * 0.15f), Offset(width * 0.8f, height * 0.15f))
        }
        compose.runOnIdle {
            assertEquals(listOf(0), taps)
            assertTrue(frames.last() > 70)
        }
    }

    @Test
    fun editBarShowsSignedChangeAndOnlySavesExplicitly() {
        val selected = mutableStateOf(14_000_000L)
        var saves = 0
        var cancels = 0
        compose.setContent {
            OpenJumpTheme {
                EventEditBar("Takeoff", 14_000_000L, selected.value, true, { saves++ }, { cancels++ })
            }
        }
        val save = compose.onNodeWithText(compose.activity.getString(R.string.selector_event_save))
        save.assertIsNotEnabled()
        compose.runOnIdle { selected.value = 14_500_000L }
        compose.onNodeWithText("+500 ms", substring = true).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.common_cancel)).performClick()
        compose.runOnIdle {
            assertEquals(0, saves)
            assertEquals(1, cancels)
            selected.value = 13_975_000L
        }
        compose.onNodeWithText("-25 ms", substring = true).assertIsDisplayed()
        save.performClick()
        compose.runOnIdle { assertEquals(1, saves) }
    }
}

package com.openjump.app.ui.angles

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.openjump.app.data.mobility.MobilityReading
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.ui.theme.OpenJumpTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AngleSaveCompletionTest {
    @get:Rule val rule = createComposeRule()

    @Test fun retryAfterRecreationKeepsBothSidesAndOpensTheOriginalAnalysisOnce() {
        val restore = StateRestorationTester(rule)
        val writes = mutableListOf<Pair<Long, MobilityReading>>()
        val opened = mutableListOf<Long>()
        val state = mutableStateOf<AngleMultiFrameSaveState>(AngleMultiFrameSaveState.Saved(7, 2))
        restore.setContent {
            OpenJumpTheme(darkTheme = false) {
                AngleSaveCompletion(
                    state.value, MobilityTest.HIP_FLEXION, 0.0, 98.5,
                    saveMobility = { root, reading ->
                        writes.add(root to reading)
                        if (writes.size == 1) error("Storage unavailable")
                    },
                    openAnalysis = { opened.add(it) },
                )
            }
        }
        rule.onNodeWithTag("mobility-save-retry").assertIsDisplayed()
        rule.runOnIdle { state.value = AngleMultiFrameSaveState.Idle }
        restore.emulateSavedInstanceStateRestore()
        rule.onNodeWithTag("mobility-save-retry").assertIsDisplayed()
        rule.runOnIdle {
            assertTrue(opened.isEmpty())
            assertEquals(1, writes.size)
        }
        rule.onNodeWithTag("mobility-save-retry").performClick()
        rule.runOnIdle {
            val expected = 7L to MobilityReading(MobilityTest.HIP_FLEXION, 0.0, 98.5)
            assertEquals(listOf(expected, expected), writes)
            assertEquals(listOf(7L), opened)
        }
    }

    @Test fun canExplicitlyOpenAlreadySavedAnalysisWithoutRetrying() {
        var attempts = 0
        val opened = mutableListOf<Long>()
        rule.setContent {
            OpenJumpTheme(darkTheme = true) {
                AngleSaveCompletion(
                    AngleMultiFrameSaveState.AlreadySaved(8), MobilityTest.SHOULDER_FLEXION, null, 126.0,
                    saveMobility = { _, _ -> attempts++; error("Athlete unavailable") },
                    openAnalysis = { opened.add(it) },
                )
            }
        }
        rule.onNodeWithTag("mobility-save-open-analysis").assertIsDisplayed()
        rule.runOnIdle { assertTrue(opened.isEmpty()) }
        rule.onNodeWithTag("mobility-save-open-analysis").performClick()
        rule.runOnIdle {
            assertEquals(1, attempts)
            assertEquals(listOf(8L), opened)
        }
    }

    @Test fun videoOnlyDoesNotWriteMobilityOrNavigateBeforeTheAnalysisIsSaved() {
        val state = mutableStateOf<AngleMultiFrameSaveState>(AngleMultiFrameSaveState.Saving)
        val opened = mutableListOf<Long>()
        rule.setContent {
            AngleSaveCompletion(
                state.value, MobilityTest.HIP_FLEXION, null, null,
                saveMobility = { _, _ -> throw AssertionError("Unexpected mobility write") },
                openAnalysis = { opened.add(it) },
            )
        }
        rule.runOnIdle {
            assertTrue(opened.isEmpty())
            state.value = AngleMultiFrameSaveState.Saved(9L, 1)
        }
        rule.runOnIdle { assertEquals(listOf(9L), opened) }
    }
}

package com.openjump.app.ui.fvp

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.openjump.app.R
import com.openjump.app.data.AthleteEntity
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.components.JumpFlowProgress
import com.openjump.app.ui.components.JumpFlowStep
import com.openjump.app.ui.theme.OpenJumpTheme
import java.io.FileInputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Consolidated instrumented tests for F-V-P shared flow progress timeline and setup protocol picker.
 */
@RunWith(AndroidJUnit4::class)
class FvpSetupAndProgressInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var restoration: StateRestorationTester
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val fvpLabels get() = listOf(R.string.fvp_step_data, R.string.fvp_step_measurement, R.string.fvp_step_saltos)
    private val jumpLabels get() = listOf(R.string.jump_flow_prepare, R.string.jump_flow_video, R.string.jump_flow_mark, R.string.jump_flow_result)

    @Before fun before() { FvpDraftSession.reset() }
    @After fun after() { FvpDraftSession.reset() }

    // --- Shared flow progress indicator ---------------------------------------------------------

    @Test
    fun saltosRetainsItsFourLabelsAndStatesAtEveryPosition() {
        val current = mutableStateOf(JumpFlowStep.PREPARE)
        compose.setContent { OpenJumpTheme { JumpFlowProgress(current.value) } }
        JumpFlowStep.entries.forEachIndexed { index, step ->
            compose.runOnIdle { current.value = step }
            assertProgressStates(jumpLabels, index)
        }
    }

    @Test
    fun fvpUsesThreeStepsAndFitsAt150PercentInBothThemes() {
        val dark = mutableStateOf(false)
        val current = mutableStateOf(FvpFlowStep.SETUP)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.5f)) {
                OpenJumpTheme(darkTheme = dark.value) { FvpFlowProgress(current.value) }
            }
        }
        assertEquals(listOf("SETUP", "MEASUREMENT", "CONDITIONS", "RESULT"), FvpFlowStep.entries.map { it.name })
        listOf(FvpFlowStep.SETUP to 0, FvpFlowStep.MEASUREMENT to 1, FvpFlowStep.CONDITIONS to 2, FvpFlowStep.RESULT to 2)
            .forEach { (step, index) -> assertEquals(index, step.progressIndex) }

        listOf(false, true).forEach { night ->
            listOf(FvpFlowStep.SETUP, FvpFlowStep.MEASUREMENT, FvpFlowStep.CONDITIONS).forEach { step ->
                compose.runOnIdle { dark.value = night; current.value = step }
                compose.onNodeWithTag("fvp-flow-progress").assertIsDisplayed()
                assertProgressStates(fvpLabels, step.progressIndex)
                val root = compose.onNodeWithTag("fvp-flow-progress").fetchSemanticsNode().boundsInRoot
                fvpLabels.forEach { resource ->
                    val node = compose.onNodeWithText(context.getString(resource)).assertIsDisplayed()
                    val layouts = mutableListOf<TextLayoutResult>()
                    node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                    val layout = layouts.single()
                    assertFalse("Label must not lose lines", layout.didOverflowHeight)
                    (0 until layout.lineCount).forEach { line ->
                        val span = layout.getLineRight(line) - layout.getLineLeft(line)
                        assertTrue("Line fits its label: $span / ${layout.size.width}", span <= layout.size.width + 1f)
                        assertFalse("No ellipsis", layout.isLineEllipsized(line))
                    }
                    assertEquals(layout.layoutInput.text.length, layout.getLineEnd(layout.lineCount - 1))
                    val bounds = node.fetchSemanticsNode().boundsInRoot
                    assertTrue(bounds.top >= root.top && bounds.bottom <= root.bottom && bounds.left >= root.left && bounds.right <= root.right)
                }
            }
        }
    }

    private fun assertProgressStates(labels: List<Int>, current: Int) {
        compose.onNodeWithContentDescription(context.getString(R.string.jump_flow_progress, current + 1, labels.size)).assertIsDisplayed()
        labels.forEachIndexed { index, label ->
            val state = when {
                index == current -> R.string.jump_flow_state_active
                index < current -> R.string.jump_flow_state_completed
                else -> R.string.jump_flow_state_pending
            }
            val description = context.getString(R.string.jump_flow_step, index + 1, context.getString(label), context.getString(state))
            val node = compose.onNodeWithContentDescription(description).assertIsDisplayed().fetchSemanticsNode()
            assertFalse("Timeline is an indicator, not a navigation bypass", node.config.contains(SemanticsActions.OnClick))
        }
    }

    // --- FVP Setup protocol picker (encoder-style sheet) ----------------------------------------

    @Test
    fun exerciseSheetBackCancelAndReselectPreservePartialMassWithoutCommitting() {
        showSetup()
        compose.onNodeWithText(context.getString(R.string.fvp_body_mass_from_profile)).assertExists()
        typePartialMass()
        compose.onAllNodesWithText(context.getString(R.string.fvp_body_mass_from_profile)).assertCountEquals(0)
        openPicker()
        compose.onNodeWithTag("fvp-protocol-SJ").assertIsSelected().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("fvp-protocol-CMJ").assertIsNotSelected().assertHeightIsAtLeast(48.dp)
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("input keyevent 4").use { descriptor ->
            FileInputStream(descriptor.fileDescriptor).use { it.readBytes() }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("fvp-protocol-picker").fetchSemanticsNodes().isEmpty()
        }
        assertPartialDataUnchanged()
        openPicker()
        compose.onNodeWithTag("fvp-protocol-cancel").performClick()
        assertPartialDataUnchanged()
        openPicker()
        compose.onNodeWithTag("fvp-protocol-SJ").performClick()
        assertPartialDataUnchanged()
        compose.onNodeWithTag("fvp-setup-protocol-value", useUnmergedTree = true).assertTextContains("SJ", substring = true)
    }

    @Test
    fun cmjChoiceStaysConditionalAndRestoredOpenSheetKeepsUnparseableField() {
        showSetup()
        openPicker()
        compose.onNodeWithText(context.getString(R.string.protocol_sj_description)).assertExists()
        compose.onNodeWithText(context.getString(R.string.protocol_cmj_description)).assertExists()
        compose.onNodeWithTag("fvp-protocol-CMJ").performClick()
        compose.onNodeWithTag("fvp-protocol-picker").assertDoesNotExist()
        compose.onNodeWithTag("fvp-setup-protocol-value", useUnmergedTree = true)
            .assertTextEquals(context.getString(R.string.fvp_protocol_cmj_conditional))
        assertNull(FvpDraftSession.draft.value)

        typePartialMass()
        openPicker()
        compose.onNodeWithTag("fvp-protocol-CMJ").assertIsSelected()
        compose.onNodeWithTag("fvp-protocol-SJ").assertIsNotSelected()
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithTag("fvp-protocol-picker").assertExists()
        compose.onNodeWithTag("fvp-protocol-CMJ").assertIsSelected()
        compose.onNodeWithTag("fvp-protocol-cancel").performClick()
        assertPartialDataUnchanged()
    }

    private fun showSetup() {
        restoration = StateRestorationTester(compose)
        restoration.setContent {
            OpenJumpTheme {
                CompositionLocalProvider(LocalUnitSystem provides guidedEvidenceProfile()) {
                    FvpSetupScreen(
                        activeAthletes = listOf(
                            AthleteEntity(id = 7L, displayName = "Encoder style QA", weightKg = 80.0, createdAt = 1L, updatedAt = 1L),
                        ),
                        athletesLoading = false,
                        selectedAthleteId = 7L,
                        onAthleteSelected = {},
                        onBack = {},
                        onContinue = {},
                        onHistory = {},
                        introductionStore = FvpTestIntroductionStore(),
                    )
                }
            }
        }
    }

    private fun typePartialMass() {
        compose.onNodeWithTag("fvp-setup-mass").performScrollTo().performTextClearance()
        compose.onNodeWithTag("fvp-setup-mass").performTextInput("82.")
        compose.waitForIdle()
    }

    private fun openPicker() {
        compose.onNodeWithTag("fvp-setup-protocol").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("fvp-protocol-picker").assertExists()
    }

    private fun assertPartialDataUnchanged() {
        compose.waitForIdle()
        compose.onNodeWithTag("fvp-protocol-picker").assertDoesNotExist()
        compose.onNodeWithTag("fvp-page-data").assertIsDisplayed()
        compose.onNodeWithTag("fvp-setup-mass").assertTextContains("82.")
        compose.onNodeWithTag("fvp-setup-continue-data").assertIsNotEnabled()
        assertNull(FvpDraftSession.draft.value)
    }
}

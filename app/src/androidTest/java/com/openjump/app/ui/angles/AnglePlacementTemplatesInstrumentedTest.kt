package com.openjump.app.ui.angles

import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.openjump.app.R
import com.openjump.app.angles.AngleMarker
import com.openjump.app.angles.AnglePoint
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.ui.theme.OpenJumpTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Comprueba el contrato limpio de [AngleEditorWorkspace] tras retirar el selector de velocidad y la
 * lista de plantillas dentro del editor:
 * 1. En Vídeo libre no aparecen velocidad, píldora de plantilla ni entrada de plantillas en `⋯`.
 * 2. En un test de movilidad guiado la guía A/B/C sigue el progreso anatómico del test sin abrir
 *    selector de plantillas y sin persistir raíces ni imágenes por sí sola.
 */
@RunWith(AndroidJUnit4::class)
class AnglePlacementTemplatesInstrumentedTest {

    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private lateinit var harness: AngleMultiFrameFlowHarness

    @Before
    fun setUp() {
        harness = AngleMultiFrameFlowHarness(productionRenderer = true)
        harness.openVideo()
    }

    @After
    fun tearDown() {
        if (::harness.isInitialized) harness.close()
    }

    @Test
    fun videoLibreNoMuestraPlantillasNiSelectorDeVelocidad() {
        rule.setContent {
            OpenJumpTheme {
                AngleEditorWorkspace(
                    viewModel = harness.viewModel,
                    onCloseRequest = {},
                    placementTemplate = AnglePlacementTemplate.FREE,
                )
            }
        }

        rule.waitUntil(timeoutMillis = 20_000) {
            harness.viewModel.multiFrameState.value is AngleMultiFrameState.Ready
        }
        harness.pauseViewerAt(0)
        rule.waitForIdle()

        rule.onNodeWithTag("angle-playback-speed").assertDoesNotExist()
        rule.onNodeWithTag("angle-workspace-template-pill").assertDoesNotExist()
        rule.onNodeWithTag(ANGLE_WORKSPACE_SOURCE_ZOOM_IN_TAG).assertDoesNotExist()

        rule.onNodeWithTag(ANGLE_WORKSPACE_CAPTURE_TAG).performScrollTo().performClick()
        rule.waitUntil(timeoutMillis = 20_000) {
            (harness.viewModel.multiFrameState.value as? AngleMultiFrameState.Ready)?.state?.frames?.size == 1
        }
        val frameId = harness.sessionState().frames.single().frameId
        rule.waitUntil(timeoutMillis = 20_000) { harness.frame(frameId).canEdit }

        rule.onNodeWithTag(ANGLE_WORKSPACE_OVERFLOW_TAG).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag(ANGLE_PLACEMENT_TEMPLATE_MENU_TAG).assertDoesNotExist()
    }

    @Test
    fun testGuiadoConservaGuiaDePuntosSinSelectorDePlantillas() {
        rule.setContent {
            OpenJumpTheme {
                AngleEditorWorkspace(
                    viewModel = harness.viewModel,
                    onCloseRequest = {},
                    placementTemplate = AnglePlacementTemplate.KNEE_FLEXION,
                    mobilityContext = MobilityTest.KNEE_FLEXION,
                )
            }
        }

        rule.waitUntil(timeoutMillis = 20_000) {
            harness.viewModel.multiFrameState.value is AngleMultiFrameState.Ready
        }
        harness.pauseViewerAt(0)
        rule.waitForIdle()

        rule.onNodeWithTag("angle-playback-speed").assertDoesNotExist()
        rule.onNodeWithTag("angle-workspace-template-pill").assertDoesNotExist()
        rule.onNodeWithTag("angle-live-landmark-guide").assertExists()

        rule.onNodeWithTag(ANGLE_WORKSPACE_CAPTURE_TAG).performScrollTo().performClick()
        rule.waitUntil(timeoutMillis = 20_000) {
            (harness.viewModel.multiFrameState.value as? AngleMultiFrameState.Ready)?.state?.frames?.size == 1
        }
        val frameId = harness.sessionState().frames.single().frameId
        rule.waitUntil(timeoutMillis = 20_000) { harness.frame(frameId).canEdit }
        rule.waitForIdle()

        rule.onNodeWithTag(ANGLE_WORKSPACE_GUIDANCE_TAG)
            .assertTextEquals(workspaceGuidance(AngleMarker.A, R.string.angle_template_knee_a))

        val pointA = AnglePoint(60.0, 60.0)
        rule.runOnIdle { harness.viewModel.placeMultiFramePoint(frameId, pointA) }
        rule.waitUntil(timeoutMillis = 20_000) {
            harness.frame(frameId).editor.draft.points.size == 1
        }
        rule.waitForIdle()

        rule.onNodeWithTag(ANGLE_WORKSPACE_GUIDANCE_TAG)
            .assertTextEquals(workspaceGuidance(AngleMarker.B, R.string.angle_template_knee_b))
        assertEquals(0L, harness.v2RootCount())
        assertEquals(0, harness.publishedImageFileCount())

        rule.onNodeWithTag(ANGLE_WORKSPACE_OVERFLOW_TAG).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag(ANGLE_PLACEMENT_TEMPLATE_MENU_TAG).assertDoesNotExist()
        rule.onNodeWithTag(ANGLE_WORKSPACE_ADD_ANGLE_TAG).assertExists()
    }

    private fun workspaceGuidance(marker: AngleMarker, landmarkRes: Int): String =
        context.getString(
            R.string.angle_workspace_guidance_guided,
            marker.name,
            context.getString(landmarkRes),
        )
}

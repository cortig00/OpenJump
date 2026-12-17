package com.openjump.app.ui.selector

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.openjump.app.R
import com.openjump.app.encoder.EncoderDraft
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.encoder.EncoderSetup
import com.openjump.app.measurement.MetricCalibration
import com.openjump.app.settings.UnitProfile
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.ui.LocalUnitSystem
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

/** No settings, Room, or media are mutated by these layout/interaction tests. */
@RunWith(AndroidJUnit4::class)
class EncoderReferencePaneInstrumentedTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val draft = EncoderDraft(sessionKey = "reference-ui-test", athleteId = 1L,
        setup = EncoderSetup(EncoderExercise.SQUAT, 40.0), sessionPlateDiameterCm = 45.0)
    private var chosen = mutableStateOf(false)
    private var manualReference = mutableStateOf(false)
    private var proposal = mutableStateOf<PlateCalibrationProposal?>(null)
    private var chooseCount = 0
    private var confirmCount = 0
    private var autoCount = 0
    private var manualCount = 0
    private var otherCount = 0
    private var diameter = 0.0
    private lateinit var strings: Context

    private fun show(width: Int = 360, height: Int = 350, font: Float = 1f,
                     language: String = "en", dark: Boolean = true, units: UnitProfile = UnitProfile.METRIC) {
        val config = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }
        strings = context.createConfigurationContext(config)
        compose.setContent {
            CompositionLocalProvider(LocalContext provides strings, LocalConfiguration provides config,
                LocalDensity provides Density(LocalDensity.current.density, font), LocalUnitSystem provides units) {
                MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                    Box(Modifier.size(width.dp, height.dp)) {
                        val plate = if (proposal.value != null) PlateDetectionUiState(PlateDetectionPhase.REVIEW, proposal = proposal.value)
                            else PlateDetectionUiState(when {
                                manualReference.value -> PlateDetectionPhase.MANUAL
                                chosen.value -> PlateDetectionPhase.ASSISTED_REQUIRED
                                else -> PlateDetectionPhase.IDLE
                            })
                        EncoderReferencePane(Modifier.size(width.dp, height.dp), draft, plate, TrackingUiState(),
                            chosen.value, true, plate.canConfirm,
                            onChoose = { chooseCount++; manualReference.value = false; chosen.value = true }, onConfirm = { confirmCount++ },
                            onDiameter = { diameter = it }, onAuto = { autoCount++ }, onManual = { manualCount++ },
                            onRetry = {}, onOtherReference = { otherCount++; manualReference.value = true; chosen.value = true }, onGeometry = { c, d -> proposal.value = proposal.value?.copy(center = c, diameterPx = d, adjusted = true) },
                            onEnlarge = {}, onStart = {}, onCancel = {}, onMoment = {}, showMoments = false)
                    }
                }
            }
        }
    }
    private fun label(id: Int) = strings.getString(id)
    private fun manualProposal() = PlateCalibrationProposal("reference-ui-test", "fixture", 1, 0, 0,
        640, 480, null, ImagePoint(320.0, 240.0), 120.0, 0.0, null, false, true)

    @Test fun initialOffersTwoPeerMethodsWithoutDiameterPreload() {
        show()
        // No generic choose-in-video primary before a method is chosen.
        compose.onNodeWithTag("reference-primary").assertDoesNotExist()
        // Diameter stays hidden on the initial choice.
        compose.onNodeWithText(label(R.string.selector_plate_diameter_summary)).assertDoesNotExist()
        compose.onNodeWithTag("reference-method-plate").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithTag("reference-method-distance").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText(label(R.string.encoder_reference_method_hint)).assertIsDisplayed()
        // Plate route keeps the same callback/guard and reveals method-specific controls.
        compose.onNodeWithTag("reference-method-plate").performClick()
        assertEquals(1, chooseCount)
        assertEquals(0, otherCount)
        compose.onNodeWithText(label(R.string.encoder_reference_manual)).assertIsEnabled().performClick()
        assertEquals(1, manualCount)
        assertEquals(0, autoCount)
        assertEquals(0, confirmCount)
        // Diameter appears only after the plate method is chosen.
        compose.onNodeWithText(label(R.string.selector_plate_diameter_summary)).assertIsDisplayed()
    }

    @Test fun distanceRouteUsesExistingManualCallbackWithoutDiameter() {
        show()
        compose.onNodeWithTag("reference-method-distance").performClick()
        assertEquals(1, otherCount)
        assertEquals(0, chooseCount)
        assertEquals(0, confirmCount)
        compose.onNodeWithText(label(R.string.selector_plate_diameter_summary)).assertDoesNotExist()
    }

    @Test fun manualRequiresAdjustmentAndNeverConfirmsImplicitly() {
        chosen.value = true; proposal.value = manualProposal()
        show(height = 440)
        compose.onNodeWithTag("reference-primary").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText(label(R.string.encoder_reference_adjust)).performClick()
        compose.onNodeWithText(label(R.string.encoder_reference_bigger)).performScrollTo().performClick()
        assertEquals(122.0, requireNotNull(proposal.value).diameterPx, 0.0)
        compose.onNodeWithTag("reference-primary").assertIsEnabled()
        assertEquals(0, confirmCount)
        compose.onNodeWithTag("reference-primary").performClick()
        assertEquals(1, confirmCount)
    }

    @Test fun diameterRemainsEditableDuringReviewWithoutMovingCircle() {
        chosen.value = true; proposal.value = manualProposal().copy(adjusted = true)
        show()
        val before = proposal.value
        compose.onNodeWithText(label(R.string.selector_plate_diameter_change)).performClick()
        compose.onNodeWithTag("weight-ruler-toggle-mode").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("50")
        compose.onNodeWithText(label(R.string.common_apply)).performClick()
        assertEquals(50.0, diameter, 0.0)
        assertEquals(before, proposal.value)
        assertEquals(0, confirmCount)
    }

    @Test fun smallSpanishLightPaneAtLargeFontKeepsPrimaryInsidePane() {
        chosen.value = true; proposal.value = manualProposal().copy(adjusted = true)
        show(width = 320, height = 300, font = 1.5f, language = "es", dark = false)
        compose.onNodeWithTag("reference-primary").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText(label(R.string.selector_plate_diameter_summary)).assertIsDisplayed()
        val pane = compose.onNodeWithTag("reference-pane").fetchSemanticsNode().boundsInRoot
        val button = compose.onNodeWithTag("reference-primary").fetchSemanticsNode().boundsInRoot
        assertTrue(button.top >= pane.top && button.bottom <= pane.bottom)
        compose.onNodeWithTag("reference-primary").performClick()
        assertEquals(1, confirmCount)
    }

    @Test fun narrowSidePaneWrapsSecondaryActionsInsteadOfClippingThem() {
        chosen.value = true; proposal.value = manualProposal().copy(adjusted = true)
        show(width = 180, height = 360, font = 1.3f)
        compose.onNodeWithTag("reference-primary").assertIsDisplayed()
        compose.onNodeWithText(label(R.string.encoder_reference_adjust)).performScrollTo().performClick()
        compose.onNodeWithContentDescription(label(R.string.selector_cursor_right)).performScrollTo().assertIsDisplayed().performClick()
        assertEquals(321.0, requireNotNull(proposal.value).center.x, 0.0)
        compose.onNodeWithTag("reference-primary").assertIsDisplayed()
    }

    @Test fun imperialDiameterUsesInchesAndConvertsToCanonicalCm() {
        // Diameter only appears after the plate method is chosen (P1/P2); initial choice shows no diameter.
        chosen.value = true
        show(units = UnitProfile.UNITED_STATES)
        compose.onNode(SemanticsMatcher("reference diameter in inches") { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text.endsWith(" in") } == true
        }).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.selector_plate_diameter_change)).performClick()
        compose.onNodeWithTag("weight-ruler-toggle-mode").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("20")
        compose.onNodeWithText(label(R.string.common_apply)).performClick()
        assertEquals(50.8, diameter, 0.001)
        assertEquals(0, confirmCount)
    }

    @Test fun englishDarkPaneAtFont130KeepsReferenceAndCTAVisible() {
        chosen.value = true; proposal.value = manualProposal().copy(adjusted = true)
        show(width = 320, height = 300, font = 1.3f)
        compose.onNodeWithTag("reference-primary").assertIsDisplayed()
        compose.onNodeWithText(label(R.string.selector_plate_diameter_summary)).assertIsDisplayed()
        assertEquals(0, autoCount)
    }

    // --- First-use manual A/B & neutral READY contract ------------------------------------------

    @Test fun manualDistanceStartsBlankAndConfirmsOnlyExplicitValidInput() {
        val abDraft = EncoderDraft(
            sessionKey = "first-use-ab", athleteId = 1L,
            setup = EncoderSetup(EncoderExercise.SQUAT, 40.0), sessionPlateDiameterCm = 45.0,
            calibrationPointA = ImagePoint(10.0, 20.0), calibrationPointB = ImagePoint(10.0, 200.0),
        )
        var length = 0.0
        var calls = 0
        val config = Configuration(context.resources.configuration).apply { setLocale(Locale.ENGLISH) }
        strings = context.createConfigurationContext(config)
        compose.setContent {
            CompositionLocalProvider(
                LocalContext provides strings,
                LocalConfiguration provides config,
                LocalDensity provides Density(LocalDensity.current.density, 1f),
                LocalUnitSystem provides UnitProfile.METRIC,
            ) {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    Column(Modifier.size(360.dp, 400.dp)) {
                        ManualEncoderCalibration(abDraft, label(R.string.encoder_reference_other)) { length = it; calls++ }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertIsDisplayed().assert(
            SemanticsMatcher("blank EditableText") { node ->
                node.config.getOrNull(SemanticsProperties.EditableText)?.text == ""
            },
        )
        compose.onNodeWithText("${label(R.string.selector_length)} (m)").assertIsDisplayed()
        compose.onNodeWithText(label(R.string.common_confirm)).assertIsDisplayed().assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("abc")
        compose.onNodeWithText(label(R.string.common_confirm)).assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("0.60")
        compose.onNodeWithText(label(R.string.common_confirm)).assertIsEnabled().performClick()
        assertEquals(1, calls)
        assertEquals(0.6, length, 0.000001)
    }

    @Test fun readyPrimaryIsNeutralStartTrackingAndTargetInstructionIsDistinct() {
        val calibrated = EncoderDraft(
            sessionKey = "first-use-ready", athleteId = 1L,
            setup = EncoderSetup(EncoderExercise.SQUAT, 40.0), sessionPlateDiameterCm = 45.0,
            calibrationPointA = ImagePoint(10.0, 20.0), calibrationPointB = ImagePoint(10.0, 200.0),
            calibrationFrameIndex = 0,
            calibration = MetricCalibration(0, ImagePoint(10.0, 20.0), ImagePoint(10.0, 200.0), 0.5, 0.005),
        )
        var starts = 0
        val config = Configuration(context.resources.configuration).apply { setLocale(Locale.ENGLISH) }
        strings = context.createConfigurationContext(config)
        compose.setContent {
            CompositionLocalProvider(
                LocalContext provides strings,
                LocalConfiguration provides config,
                LocalDensity provides Density(LocalDensity.current.density, 1f),
                LocalUnitSystem provides UnitProfile.METRIC,
            ) {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    Box(Modifier.size(360.dp, 420.dp)) {
                        EncoderReferencePane(
                            Modifier.size(360.dp, 420.dp), calibrated,
                            PlateDetectionUiState(PlateDetectionPhase.IDLE),
                            TrackingUiState(phase = TrackingPhase.READY),
                            true, true, false,
                            onChoose = {}, onConfirm = {}, onDiameter = {},
                            onAuto = {}, onManual = {}, onRetry = {}, onOtherReference = {},
                            onGeometry = { _, _ -> }, onEnlarge = {},
                            onStart = { starts++ }, onCancel = {}, onMoment = {}, showMoments = false,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText(label(R.string.encoder_reference_ready)).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.encoder_reference_follow)).assertIsDisplayed()
        compose.onNodeWithTag("reference-primary").assertIsDisplayed().assertIsEnabled().performClick()
        assertEquals("Start tracking", label(R.string.encoder_reference_follow))
        assertEquals(1, starts)
        assertEquals(
            "Tap a textured visible zone you want to track. The zone inside the rectangle will be followed. You can change it without altering the scale.",
            label(R.string.encoder_reference_target_instruction),
        )
    }

    // --- Plate fine controls spatial & accessibility layout -------------------------------------

    private fun renderFineControls(
        state: androidx.compose.runtime.MutableState<PlateCalibrationProposal>,
        onCall: () -> Unit,
        width: Int = 360,
        height: Int = 500,
        font: Float = 1f,
        language: String = "en",
        enabled: Boolean = true,
    ): Float {
        var capturedDensity = 1f
        val config = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }
        strings = context.createConfigurationContext(config)
        compose.setContent {
            capturedDensity = LocalDensity.current.density
            CompositionLocalProvider(
                LocalContext provides strings,
                LocalConfiguration provides config,
                LocalDensity provides Density(capturedDensity, font),
            ) {
                MaterialTheme(colorScheme = if (language == "es") lightColorScheme() else darkColorScheme()) {
                    Box(Modifier.size(width.dp, height.dp).testTag("fine-host")) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                            PlateReferenceFineControls(
                                proposal = state.value,
                                enabled = enabled,
                                onGeometry = { center, diam ->
                                    onCall()
                                    state.value = state.value.copy(center = center, diameterPx = diam)
                                },
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        return capturedDensity
    }

    private fun fineProposal() = mutableStateOf(
        PlateCalibrationProposal(
            "fine-ui", "fixture", 1, 0, 0, 640, 480, null,
            ImagePoint(320.0, 240.0), 120.0, 0.0, null, true, false,
        ),
    )

    @Test fun fineControlsPositionPadTargetsNudgesSizeFloorAndDisabledGuard() {
        val directions = listOf(
            R.string.selector_cursor_left, R.string.selector_cursor_up,
            R.string.selector_cursor_down, R.string.selector_cursor_right,
        )
        val fine = fineProposal()
        var calls = 0
        val density = renderFineControls(fine, { calls++ })
        val left = compose.onNodeWithContentDescription(label(R.string.selector_cursor_left)).fetchSemanticsNode().boundsInRoot
        val up = compose.onNodeWithContentDescription(label(R.string.selector_cursor_up)).fetchSemanticsNode().boundsInRoot
        val down = compose.onNodeWithContentDescription(label(R.string.selector_cursor_down)).fetchSemanticsNode().boundsInRoot
        val right = compose.onNodeWithContentDescription(label(R.string.selector_cursor_right)).fetchSemanticsNode().boundsInRoot
        assertTrue(up.center.y < left.center.y && down.center.y > left.center.y)
        assertEquals(left.center.y, right.center.y, 1f)
        assertEquals(up.center.x, down.center.x, 1f)
        assertTrue(left.center.x < up.center.x && right.center.x > up.center.x)
        val host = compose.onNodeWithTag("fine-host").fetchSemanticsNode().boundsInRoot
        val pad = compose.onNodeWithTag("reference-position-pad").fetchSemanticsNode().boundsInRoot
        assertEquals(host.center.x, pad.center.x, 1f)
        for (bounds in listOf(left, up, down, right)) {
            assertTrue(bounds.width >= 48 * density - 1 && bounds.height >= 48 * density - 1)
            assertTrue(bounds.left >= host.left + 16 * density && bounds.right <= host.right - 16 * density)
        }
        compose.onAllNodes(hasAnyAncestor(hasTestTag("reference-position-pad")) and hasClickAction()).assertCountEquals(4)

        compose.onNodeWithContentDescription(label(R.string.selector_cursor_up)).performClick()
        assertEquals(ImagePoint(320.0, 239.0), fine.value.center)
        compose.onNodeWithContentDescription(label(R.string.selector_cursor_left)).performClick()
        assertEquals(ImagePoint(319.0, 239.0), fine.value.center)
        compose.onNodeWithContentDescription(label(R.string.selector_cursor_down)).performClick()
        compose.onNodeWithContentDescription(label(R.string.selector_cursor_right)).performClick()
        assertEquals(ImagePoint(320.0, 240.0), fine.value.center)
        compose.onNodeWithContentDescription(label(R.string.encoder_reference_smaller)).performScrollTo().performClick()
        assertEquals(118.0, fine.value.diameterPx, 0.0)
        compose.onNodeWithContentDescription(label(R.string.encoder_reference_bigger)).performScrollTo().performClick()
        assertEquals(120.0, fine.value.diameterPx, 0.0)
        assertEquals(6, calls)

        // Size floor stays at 8 px
        fine.value = fine.value.copy(diameterPx = 8.0)
        compose.onNodeWithContentDescription(label(R.string.encoder_reference_smaller)).performScrollTo().performClick()
        assertEquals(8.0, fine.value.diameterPx, 0.0)
        assertEquals(7, calls)
    }

    @Test fun disabledFineControlsDispatchNothing() {
        val directions = listOf(
            R.string.selector_cursor_left, R.string.selector_cursor_up,
            R.string.selector_cursor_down, R.string.selector_cursor_right,
        )
        val fine = fineProposal()
        var calls = 0
        renderFineControls(fine, { calls++ }, enabled = false)
        for (id in directions) compose.onNodeWithContentDescription(label(id)).assertIsNotEnabled().performTouchInput { click() }
        compose.onNodeWithContentDescription(label(R.string.encoder_reference_smaller)).performScrollTo().assertIsNotEnabled().performTouchInput { click() }
        compose.onNodeWithContentDescription(label(R.string.encoder_reference_bigger)).performScrollTo().assertIsNotEnabled().performTouchInput { click() }
        assertEquals(0, calls)
    }

    @Test fun compactAndNarrowLargeFontFineControlsKeepFullTargetsVisible() {
        val directions = listOf(
            R.string.selector_cursor_left, R.string.selector_cursor_up,
            R.string.selector_cursor_down, R.string.selector_cursor_right,
        )
        val fine = fineProposal()
        val density = renderFineControls(fine, {}, width = 312, height = 195, font = 1.5f)
        val host = compose.onNodeWithTag("fine-host").fetchSemanticsNode().boundsInRoot
        for (id in directions + listOf(R.string.encoder_reference_smaller, R.string.encoder_reference_bigger)) {
            val node = compose.onNodeWithContentDescription(label(id)).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue("Entire target must fit in compact tool viewport: $node within $host", node.top >= host.top && node.bottom <= host.bottom)
            assertTrue(node.width >= 48 * density - 1 && node.height >= 48 * density - 1)
        }
        compose.onNodeWithContentDescription(label(R.string.encoder_reference_bigger)).performClick()
        assertEquals(122.0, fine.value.diameterPx, 0.0)
    }

    @Test fun narrowSidePaneAndSpanishLargeFontFineControlsAndManualAbStackCleanly() {
        val fine = fineProposal()
        renderFineControls(fine, {}, width = 320, height = 420, font = 1.5f, language = "es")
        compose.onNodeWithText(label(R.string.encoder_reference_position)).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.encoder_reference_position_step)).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.encoder_reference_size)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(label(R.string.encoder_reference_size_step)).assertIsDisplayed()
        compose.onNodeWithContentDescription(label(R.string.encoder_reference_bigger)).performScrollTo().performClick()
        assertEquals(122.0, fine.value.diameterPx, 0.0)
    }

    @Test fun manualABLargeFontStacksFullWidthInput() {
        val config = Configuration(context.resources.configuration).apply { setLocale(Locale.ENGLISH) }
        strings = context.createConfigurationContext(config)
        val abDraft = EncoderDraft(
            sessionKey = "manual-ui", athleteId = 1L,
            setup = EncoderSetup(EncoderExercise.SQUAT, 40.0), sessionPlateDiameterCm = 45.0,
        ).copy(calibrationPointA = ImagePoint(10.0, 20.0), calibrationPointB = ImagePoint(10.0, 200.0))
        var length = 0.0
        compose.setContent {
            CompositionLocalProvider(
                LocalContext provides strings, LocalConfiguration provides config,
                LocalUnitSystem provides UnitProfile.METRIC,
                LocalDensity provides Density(LocalDensity.current.density, 1.5f),
            ) {
                MaterialTheme {
                    Column(Modifier.size(320.dp, 340.dp).testTag("manual-host")) {
                        ManualEncoderCalibration(abDraft, label(R.string.encoder_reference_other), { length = it })
                    }
                }
            }
        }
        val field = compose.onNode(hasSetTextAction())
        val host = compose.onNodeWithTag("manual-host").fetchSemanticsNode().boundsInRoot
        assertTrue(field.fetchSemanticsNode().boundsInRoot.width >= host.width * 0.95)
        field.performTextReplacement("0.60")
        compose.onNodeWithText(label(R.string.common_confirm)).assertIsDisplayed().assertIsEnabled().performClick()
        assertEquals(0.6, length, 0.000001)
    }
}

package com.openjump.app.ui.selector

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import com.openjump.app.tracking.TrackingDiagnostics
import com.openjump.app.tracking.TrackingFrameResult
import com.openjump.app.tracking.TrackingResult
import com.openjump.app.tracking.TrackingSample
import com.openjump.app.tracking.TrackingStatus
import com.openjump.app.ui.Formatting
import com.openjump.app.ui.LocalUnitSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

/**
 * READY pre-tracking range UI: start/end/duration from indexed PTS, replace/clear end at the
 * confirmed frame, and no start CTA for a video without a frame after the seed. No media, Room or
 * settings are touched; the end-to-end range on a real video lives in
 * EncoderReferenceVideoInstrumentedTest (opt-in fixture argument).
 */
@RunWith(AndroidJUnit4::class)
class EncoderReferenceTrackingRangeInstrumentedTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var strings: Context

    private val draft = EncoderDraft(
        sessionKey = "tracking-range-ui", athleteId = 1L,
        setup = EncoderSetup(EncoderExercise.SQUAT, 40.0), sessionPlateDiameterCm = 45.0,
        calibrationPointA = ImagePoint(10.0, 20.0), calibrationPointB = ImagePoint(10.0, 200.0),
        calibrationFrameIndex = 0,
        calibration = MetricCalibration(0, ImagePoint(10.0, 20.0), ImagePoint(10.0, 200.0), 0.5, 0.005),
    )
    private val times = longArrayOf(0L, 20_000L, 40_000L, 66_000L)

    private fun readyState(seed: Int = 1): TrackingUiState {
        val point = ImagePoint(100.0, 80.0)
        val sample = TrackingSample(times[seed], point, 0.9, TrackingStatus.TRACKING)
        val result = TrackingFrameResult(
            seed,
            TrackingResult(sample, null, listOf(point), TrackingDiagnostics(1, 1, 1, 0.5, 0.5)),
        )
        return TrackingUiState(phase = TrackingPhase.READY, results = listOf(result))
    }

    private fun wrap(
        tracking: TrackingUiState,
        range: EncoderTrackingRange?,
        canSetEndFrame: Boolean,
        canSetStartFrame: Boolean = false,
        onSetStart: () -> Unit = {},
        onSetEnd: () -> Unit = {},
        onClearEnd: () -> Unit = {},
        onStart: () -> Unit = {},
        temporalControls: @Composable () -> Unit = {},
        chosen: Boolean = true,
        trimStepActive: Boolean = false,
        onContinueFromTrim: () -> Unit = {},
        readyTrimExpanded: Boolean = false,
        onToggleReadyTrim: () -> Unit = {},
        preTrimRange: EncoderTrackingRange? = null,
        preTrimCanSetStart: Boolean = false,
        preTrimCanSetEnd: Boolean = false,
        onPreTrimSetStart: () -> Unit = {},
        onPreTrimSetEnd: () -> Unit = {},
        onPreTrimClear: () -> Unit = {},
    ) {
        val config = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag("en")) }
        strings = context.createConfigurationContext(config)
        compose.setContent {
            CompositionLocalProvider(
                LocalContext provides strings,
                LocalConfiguration provides config,
                LocalDensity provides Density(LocalDensity.current.density, 1f),
                LocalUnitSystem provides UnitProfile.METRIC,
            ) {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    Box(Modifier.size(360.dp, 520.dp)) {
                        EncoderReferencePane(
                            Modifier.size(360.dp, 520.dp), draft,
                            PlateDetectionUiState(if (chosen) PlateDetectionPhase.DETECTED else PlateDetectionPhase.IDLE),
                            tracking, chosen, true, false,
                            onChoose = {}, onConfirm = {}, onDiameter = {},
                            onAuto = {}, onManual = {}, onRetry = {}, onOtherReference = {},
                            onGeometry = { _, _ -> }, onEnlarge = {},
                            onStart = onStart, onCancel = {}, onMoment = {}, showMoments = false,
                            trimStepActive = trimStepActive,
                            onContinueFromTrim = onContinueFromTrim,
                            preTrimRange = preTrimRange,
                            preTrimCanSetStart = preTrimCanSetStart,
                            preTrimCanSetEnd = preTrimCanSetEnd,
                            onPreTrimSetStart = onPreTrimSetStart,
                            onPreTrimSetEnd = onPreTrimSetEnd,
                            onPreTrimClear = onPreTrimClear,
                            trackingRange = range,
                            readyTrimExpanded = readyTrimExpanded,
                            onToggleReadyTrim = onToggleReadyTrim,
                            canSetStartFrame = canSetStartFrame,
                            canSetEndFrame = canSetEndFrame,
                            onSetStartFrame = onSetStart,
                            onSetEndFrame = onSetEnd,
                            onClearEndFrame = onClearEnd,
                            temporalControls = temporalControls,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun label(id: Int) = strings.getString(id)

    @Test fun collapsedReadySummaryIsMinimalAndExpandsToTrimControls() {
        val range = requireNotNull(resolveEncoderTrackingRange(1, null, times))
        var toggles = 0
        var starts = 0
        wrap(
            readyState(),
            range,
            canSetEndFrame = true,
            readyTrimExpanded = false,
            onToggleReadyTrim = { toggles++ },
            onStart = { starts++ },
        )

        compose.onNodeWithTag("reference-tracking-range").assertIsDisplayed()
        compose.onNodeWithTag("reference-range-duration").assertIsDisplayed()
        compose.onNodeWithTag("reference-range-set-end").assertDoesNotExist()
        compose.onNodeWithTag("reference-range-toggle-edit").assertIsDisplayed().performClick()
        assertEquals(1, toggles)
        compose.onNodeWithTag("reference-primary").assertIsDisplayed().assertIsEnabled().performClick()
        assertEquals(1, starts)
    }

    @Test fun expandedReadyShowsTwinButtonsAndPtsDuration() {
        val range = requireNotNull(resolveEncoderTrackingRange(1, null, times))
        var setStart = 0
        var setEnd = 0
        var starts = 0
        wrap(
            readyState(),
            range,
            canSetEndFrame = true,
            canSetStartFrame = true,
            readyTrimExpanded = true,
            onSetStart = { setStart++ },
            onSetEnd = { setEnd++ },
            onStart = { starts++ },
        )

        compose.onNodeWithTag("reference-tracking-range").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("reference-range-jump-start").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("reference-range-jump-end").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("reference-range-duration").assertIsDisplayed()
        compose.onNodeWithTag("reference-range-clear-end").assertDoesNotExist()
        compose.onNodeWithTag("reference-range-set-start").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        assertEquals(1, setStart)
        compose.onNodeWithTag("reference-range-set-end").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        assertEquals(1, setEnd)
        val minTarget = with(compose.density) { 48.dp.toPx() }
        val setBounds = compose.onNodeWithTag("reference-range-set-end").fetchSemanticsNode().boundsInRoot
        assertTrue(setBounds.height >= minTarget - 1)
        compose.onNodeWithTag("reference-primary").assertIsDisplayed().assertIsEnabled().performClick()
        assertEquals(1, starts)
    }

    @Test fun customRangeOffersReplaceAndClearWhenExpanded() {
        val range = requireNotNull(resolveEncoderTrackingRange(1, 3, times))
        var cleared = 0
        wrap(readyState(), range, canSetEndFrame = false, readyTrimExpanded = true, onClearEnd = { cleared++ })

        compose.onNodeWithTag("reference-range-jump-end").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("reference-range-duration").assertIsDisplayed()
        compose.onNodeWithTag("reference-range-set-end").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("reference-range-clear-end").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(1, cleared)
    }

    @Test fun dedicatedTrimStepFocusesOnRangeAndContinueWithoutMethodClutter() {
        val preTrim = requireNotNull(resolvePreCalibrationTrimRange(EncoderTrimDraft(1, 2), times))
        var startClicks = 0
        var endClicks = 0
        var clears = 0
        var continues = 0
        wrap(
            TrackingUiState(),
            range = null,
            canSetEndFrame = false,
            chosen = false,
            trimStepActive = true,
            onContinueFromTrim = { continues++ },
            preTrimRange = preTrim,
            preTrimCanSetStart = true,
            preTrimCanSetEnd = true,
            onPreTrimSetStart = { startClicks++ },
            onPreTrimSetEnd = { endClicks++ },
            onPreTrimClear = { clears++ },
        )

        compose.onNodeWithTag("reference-pretrim-range").assertIsDisplayed()
        compose.onNodeWithTag("reference-pretrim-set-start").assertIsDisplayed().assertIsEnabled().performClick()
        compose.onNodeWithTag("reference-pretrim-set-end").assertIsDisplayed().assertIsEnabled().performClick()
        compose.onNodeWithTag("reference-pretrim-clear").assertIsDisplayed().assertIsEnabled().performClick()
        compose.onNodeWithTag("reference-pretrim-continue").assertIsDisplayed().assertIsEnabled().performClick()
        assertEquals(1, startClicks)
        assertEquals(1, endClicks)
        assertEquals(1, clears)
        assertEquals(1, continues)
        // Step 1 stays uncluttered: calibration methods live in Step 2.
        compose.onNodeWithTag("reference-method-plate").assertDoesNotExist()
        compose.onNodeWithTag("reference-method-distance").assertDoesNotExist()
    }

    @Test fun singleFrameVideoKeepsStartDisabled() {
        val single = longArrayOf(0L)
        val state = readyState(seed = 0)
        val range = resolveEncoderTrackingRange(0, null, single)
        assertEquals(null, range)
        wrap(state, range, canSetEndFrame = false,
            temporalControls = { Box(Modifier.testTag("ready-range-transport")) })
        compose.onNodeWithTag("reference-primary").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithTag("reference-tracking-range").assertDoesNotExist()
        // No range resolves, but READY still exposes the non-destructive way to move.
        compose.onNodeWithTag("ready-range-transport").assertExists()
        compose.onNodeWithText(label(R.string.encoder_reference_range_start_hint))
            .performScrollTo().assertIsDisplayed()
    }
}

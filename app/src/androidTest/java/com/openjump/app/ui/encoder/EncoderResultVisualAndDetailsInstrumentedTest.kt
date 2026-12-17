package com.openjump.app.ui.encoder

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.openjump.app.R
import com.openjump.app.encoder.EncoderAnalysis
import com.openjump.app.encoder.EncoderMetricKey
import com.openjump.app.settings.UnitProfile
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.components.OpenJumpTopAppBar
import com.openjump.app.ui.theme.OpenJumpTheme
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Consolidated instrumented UI tests for encoder result visual tabs, technical details disclosure,
 * and encoder help/methodology surfaces.
 */
@RunWith(AndroidJUnit4::class)
class EncoderResultVisualAndDetailsInstrumentedTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private var originalOrientation: Int? = null
    private val args get() = InstrumentationRegistry.getArguments()
    private lateinit var localized: Context

    @After
    fun restoreOrientation() {
        originalOrientation?.let { orientation ->
            compose.runOnUiThread {
                ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .firstOrNull()?.requestedOrientation = orientation
            }
        }
    }

    private fun localizedContext(language: String = "en"): Pair<Configuration, Context> {
        val config = Configuration(context.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(language))
        }
        val ctx = context.createConfigurationContext(config)
        localized = ctx
        return config to ctx
    }

    // --- Visual tabs & saved/empty host ---------------------------------------------------------

    @OptIn(ExperimentalMaterial3Api::class)
    private fun renderScaffold(saved: Boolean = false, empty: Boolean = false) {
        if (args.getString("encoderResultsOrientation") == "landscape") {
            compose.runOnUiThread {
                val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).single()
                originalOrientation = activity.requestedOrientation
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            }
            compose.waitUntil(10_000) {
                context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            }
        }
        val (config, strings) = localizedContext(args.getString("encoderResultsLanguage") ?: "en")
        val analysis = encoderResultUiFixture(
            repetitionCount = if (empty) 0 else 18,
            uncertainAt = setOf(1),
            invalidQualityAt = setOf(3),
            lowConfidencePvAt = setOf(0),
            allInvalid = empty,
        )
        compose.setContent {
            CompositionLocalProvider(
                LocalContext provides strings,
                LocalConfiguration provides config,
                LocalUnitSystem provides UnitProfile.METRIC,
            ) {
                OpenJumpTheme(darkTheme = args.getString("encoderResultsDark") == "true") {
                    Scaffold(topBar = {
                        OpenJumpTopAppBar(title = strings.getString(R.string.encoder_result_title))
                    }) { padding ->
                        EncoderResultContent(
                            analysis = analysis,
                            modifier = Modifier.fillMaxSize().padding(padding),
                            saved = saved,
                            onSave = if (saved) null else ({}),
                            noteDraft = if (empty) null else "Optional note; details stay available without dominating the result.",
                            onNoteChange = {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        if (args.getString("encoderResultsOrientation") == "landscape") {
            val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
            assertTrue("Host must be genuinely wide, not an orientation label", root.width > root.height)
        }
    }

    @Test
    fun fourViewsKeepSaveVisibleAndDetailsReachableAtNativeFontAndWindow() {
        renderScaffold()
        compose.onNodeWithTag("encoder-result-summary-hero").assertIsDisplayed()
        compose.onNodeWithTag("encoder-tab-repetitions").performClick()
        compose.onNodeWithTag("encoder-result-content").performScrollToIndex(18)
        compose.onNodeWithTag("encoder-repetition-row-18").assertIsDisplayed()
        compose.onNodeWithTag("encoder-repetition-row-18").performClick()
        compose.onNodeWithTag("encoder-analysis-header").assertIsDisplayed()
        compose.onNodeWithTag("encoder-result-content").performScrollToNode(hasTestTag("encoder-show-details"))
        compose.onNodeWithTag("encoder-show-details").performClick()
        EncoderMetricKey.entries.forEach { key ->
            compose.onNodeWithTag("encoder-metric-detail-${key.name.lowercase()}")
                .performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithTag("encoder-tab-video").performClick()
        compose.waitUntil(15_000) {
            compose.onAllNodesWithTag("encoder-video-placeholder").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("encoder-video-placeholder").assertIsDisplayed()
        compose.onNodeWithTag("encoder-tab-analysis").performClick()
        compose.onNodeWithTag("encoder-analysis-chip-18").assertIsSelected()
    }

    @Test
    fun savedAndEmptyResultsKeepRecoveryViewsAvailableWithoutSaveAction() {
        renderScaffold(saved = true, empty = true)
        compose.onNodeWithTag("encoder-save-footer").assertDoesNotExist()
        for (view in listOf("repetitions", "analysis", "video", "summary")) {
            compose.onNodeWithTag("encoder-tab-$view").performClick()
            compose.onNodeWithTag("encoder-result-content").assertIsDisplayed()
        }
    }

    // --- Technical details disclosure -----------------------------------------------------------

    private fun renderTechnical(analysis: EncoderAnalysis = encoderResultUiFixture()) {
        val (config, strings) = localizedContext("en")
        compose.setContent {
            CompositionLocalProvider(
                LocalContext provides strings,
                LocalConfiguration provides config,
                LocalDensity provides Density(LocalDensity.current.density, 1f),
                LocalUnitSystem provides UnitProfile.METRIC,
            ) {
                OpenJumpTheme(darkTheme = false) {
                    Box(Modifier.size(360.dp, 760.dp)) {
                        EncoderResultContent(
                            analysis = analysis,
                            modifier = Modifier.size(360.dp, 760.dp),
                            onSave = {},
                            noteDraft = "",
                            onNoteChange = {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun technicalDisclosureIsCollapsedByDefault() {
        renderTechnical()
        compose.onNodeWithTag("encoder-disclosure-technical").assertIsDisplayed()
        compose.onNodeWithTag("encoder-technical-fps").assertDoesNotExist()
        compose.onNodeWithTag("encoder-technical-version").assertDoesNotExist()
        compose.onNodeWithTag("encoder-technical-no-reasons").assertDoesNotExist()
    }

    @Test
    fun expandedDisclosureShowsRealVersionAndMeasuredReasonsForInvalidReps() {
        renderTechnical(encoderResultUiFixture(repetitionCount = 3, allInvalid = true))
        compose.onNodeWithTag("encoder-result-content")
            .performScrollToNode(hasTestTag("encoder-disclosure-technical"))
        compose.onNodeWithTag("encoder-disclosure-technical").performClick()
        compose.onNodeWithText(localized.getString(R.string.encoder_technical_version, 1)).assertIsDisplayed()
        compose.onNodeWithTag("encoder-technical-version").assertIsDisplayed()
        compose.onNodeWithTag("encoder-technical-reason-low_confidence").assertIsDisplayed()
        compose.onNodeWithText(localized.getString(R.string.encoder_technical_reasons_overlap)).assertIsDisplayed()
        compose.onNodeWithTag("encoder-technical-no-reasons").assertDoesNotExist()
        compose.onNodeWithTag("encoder-technical-fps").assertIsDisplayed()
    }

    @Test
    fun expandedDisclosureWithNoRepsStatesNoClassifiedReasons() {
        renderTechnical(encoderResultUiFixture(repetitionCount = 0))
        compose.onNodeWithTag("encoder-result-content")
            .performScrollToNode(hasTestTag("encoder-disclosure-technical"))
        compose.onNodeWithTag("encoder-disclosure-technical").performClick()
        compose.onNodeWithText(localized.getString(R.string.encoder_technical_version, 1)).assertIsDisplayed()
        compose.onNodeWithText(localized.getString(R.string.encoder_technical_no_reasons)).assertIsDisplayed()
    }

    // --- Encoder methodology & metrics help sheet -----------------------------------------------

    private fun renderHelp(sheet: Boolean) {
        val (config, strings) = localizedContext(args.getString("encoderSetupLanguage") ?: "en")
        compose.setContent {
            CompositionLocalProvider(LocalContext provides strings, LocalConfiguration provides config) {
                OpenJumpTheme(darkTheme = args.getString("encoderSetupDark") == "true") {
                    if (sheet) EncoderMetricsHelpSheet({}) else EncoderMethodologyScreen({})
                }
            }
        }
    }

    private fun assertHelpVisible(id: Int) =
        compose.onNodeWithText(localized.getString(id)).performScrollTo().assertIsDisplayed()

    private fun captureGuide(name: String) {
        if (args.getString("guideEvidence") != "true") return
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val image = instrumentation.uiAutomation.takeScreenshot()
        val directory = context.cacheDir.resolve("guide-evidence").apply { mkdirs() }
        directory.resolve("$name.png").outputStream().use {
            check(image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
        }
        image.recycle()
    }

    @Test
    fun guideResultsShowQualityAndEstimatesBeforeOpeningFormulas() {
        renderHelp(sheet = false)
        compose.onNodeWithTag("encoder-guide-squat").assertIsDisplayed()
        captureGuide("guide")
        val results = compose.onNodeWithTag("encoder-guide-open-RESULTS")
        compose.onNodeWithTag("encoder-guide-open-CALCULATIONS").performScrollTo()
        captureGuide("links")
        results.performScrollTo().performClick()
        assertHelpVisible(R.string.encoder_help_quality_title)
        captureGuide("results")
        openHelpRow("loss")
        assertHelpVisible(R.string.encoder_help_loss_caveat)
        captureGuide("loss")
        assertHelpVisible(R.string.encoder_guide_estimates)
        compose.onNodeWithTag("encoder-guide-open-CALCULATIONS").performScrollTo().performClick()
        assertHelpVisible(R.string.encoder_method_conversion_title)
        captureGuide("calculations")
    }

    private fun openHelpRow(tag: String) {
        compose.onNodeWithTag("encoder-help-$tag").performScrollTo().performClick()
    }

    @Test
    fun guideSeparatesTroubleshootingFromAllFormulasAndTechnicalDetails() {
        renderHelp(sheet = false)
        compose.onNodeWithText(localized.getString(R.string.encoder_method_conversion_title)).assertDoesNotExist()
        openHelpRow("troubleshooting")
        listOf(
            R.string.encoder_guide_lost, R.string.encoder_guide_speed,
            R.string.encoder_guide_excluded, R.string.encoder_guide_peak,
        ).forEach { assertHelpVisible(it) }
        compose.onNodeWithTag("encoder-guide-open-CALCULATIONS").performScrollTo().performClick()
        assertHelpVisible(R.string.encoder_method_conversion_title)
        for (formula in encoderFormulaCatalog) {
            val text = localized.getString(formula.explanationResource)
            compose.onNodeWithText(text).assertDoesNotExist()
            openHelpRow("formula-${formula.id.name}")
            assertHelpVisible(formula.explanationResource)
            val equation = compose.onNodeWithContentDescription(localized.getString(formula.spokenEquationResource))
            equation.performScrollTo().assertIsDisplayed()
            if (formula.id == EncoderFormulaId.PEAK_VELOCITY) {
                // A short equation should follow the text scale, not stretch to the card edges.
                val width = equation.fetchSemanticsNode().size.width
                assertTrue("Oversized peak formula ($width px)", width <= with(compose.density) { 17.sp.toPx() * 7 })
            }
            captureGuide("formula-${formula.id.name}")
            openHelpRow("formula-${formula.id.name}")
            compose.onNodeWithText(text).assertDoesNotExist()
        }
        openHelpRow("arc_ellipse")
        assertHelpVisible(R.string.encoder_tech_arc_body)
        openHelpRow("cholesky_rectification")
        assertHelpVisible(R.string.encoder_tech_cholesky_body)
        openHelpRow("klt_3dof_map")
        assertHelpVisible(R.string.encoder_tech_tracking_body)
        assertHelpVisible(R.string.encoder_method_limits_body)
    }

    @Test
    fun metricsSheetKeepsDescriptionsQualityAndLossCaveatReachable() {
        renderHelp(sheet = true)
        assertHelpVisible(R.string.encoder_help_metrics_title)
        assertHelpVisible(R.string.encoder_help_valid_description)
        assertHelpVisible(R.string.encoder_help_uncertain_description)
        assertHelpVisible(R.string.encoder_help_invalid_description)
        for (tag in listOf("loss", "motion", "speeds")) openHelpRow(tag)
        encoderMetricHelp.forEach { assertHelpVisible(it.shortDescriptionResource) }
        assertHelpVisible(R.string.encoder_help_loss_caveat)
        openHelpRow("power")
        assertHelpVisible(R.string.encoder_help_power_description)
        openHelpRow("1rm")
        assertHelpVisible(R.string.encoder_help_1rm_description)
        openHelpRow("rir")
        assertHelpVisible(R.string.encoder_help_rir_description)
    }
}

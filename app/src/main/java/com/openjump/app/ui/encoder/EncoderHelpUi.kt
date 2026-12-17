package com.openjump.app.ui.encoder

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openjump.app.R
import com.openjump.app.encoder.EncoderMetricKey
import com.openjump.app.encoder.RepetitionQuality
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.components.OpenJumpTopAppBar
import com.openjump.app.ui.components.StatusPill
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EncoderMetricsHelpSheet(onDismiss: () -> Unit) {
    // The dialog creates its own platform locals; retain the invoking screen's language/font.
    val callerContext = LocalContext.current
    val callerConfiguration = LocalConfiguration.current
    val callerDensity = LocalDensity.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        contentWindowInsets = { WindowInsets.safeDrawing },
    ) {
        CompositionLocalProvider(
            LocalContext provides callerContext,
            LocalConfiguration provides callerConfiguration,
            LocalDensity provides callerDensity,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(start = Spacing.screenHorizontal, end = Spacing.screenHorizontal, bottom = Spacing.xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Text(stringResource(R.string.encoder_help_metrics_title), style = MaterialTheme.typography.titleLarge)
                HelpText(R.string.encoder_help_metrics_intro)
                ResultsHelp()
            }
        }
    }
}

@Composable
private fun HelpMetricItem(title: String, description: String) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun QualityHelp(quality: RepetitionQuality, description: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.Top) {
        QualityPill(quality)
        Text(description, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

private enum class GuidePage(@StringRes val title: Int) {
    GUIDE(R.string.encoder_method_title),
    RESULTS(R.string.encoder_guide_results),
    CALCULATIONS(R.string.encoder_guide_calculations),
}

@Composable
fun EncoderMethodologyScreen(onBack: () -> Unit) {
    var page by rememberSaveable { mutableStateOf(GuidePage.GUIDE) }
    var calculationsParent by rememberSaveable { mutableStateOf(GuidePage.GUIDE) }
    val pages = rememberSaveableStateHolder()

    fun back() {
        when (page) {
            GuidePage.GUIDE -> onBack()
            GuidePage.RESULTS -> page = GuidePage.GUIDE
            GuidePage.CALCULATIONS -> page = calculationsParent
        }
    }

    fun showCalculations() {
        calculationsParent = page
        page = GuidePage.CALCULATIONS
    }

    BackHandler(enabled = page != GuidePage.GUIDE, onBack = ::back)
    Scaffold(
        topBar = {
            OpenJumpTopAppBar(
                title = stringResource(page.title),
                onNavigationClick = ::back,
                navigationContentDescription = stringResource(R.string.common_back),
            )
        },
    ) { padding ->
        // Removing the player stops its clock. Keep each page's scroll, selection and playback position.
        pages.SaveableStateProvider(page.name) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Spacing.screenHorizontal)
                    .padding(top = Spacing.md, bottom = Spacing.xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                when (page) {
                    GuidePage.GUIDE -> {
                        EncoderAnimationGuide()
                        Disclosure(R.string.encoder_guide_problems, "troubleshooting") {
                            HelpText(R.string.encoder_guide_lost)
                            HelpText(R.string.encoder_guide_speed)
                            HelpText(R.string.encoder_guide_excluded)
                            HelpText(R.string.encoder_guide_peak)
                        }
                        Surface(shape = ShapeTokens.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Column {
                                GuideLink(GuidePage.RESULTS, R.string.encoder_guide_results_hint) {
                                    page = GuidePage.RESULTS
                                }
                                HorizontalDivider(Modifier.padding(horizontal = Spacing.md))
                                GuideLink(GuidePage.CALCULATIONS, R.string.encoder_guide_calculations_hint, ::showCalculations)
                            }
                        }
                    }
                    GuidePage.RESULTS -> {
                        ResultsHelp()
                        Surface(shape = ShapeTokens.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            GuideLink(GuidePage.CALCULATIONS, R.string.encoder_guide_calculations_hint, ::showCalculations)
                        }
                    }
                    GuidePage.CALCULATIONS -> CalculationsHelp()
                }
            }
        }
    }
}

@Composable
private fun GuideLink(page: GuidePage, @StringRes hint: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().testTag("encoder-guide-open-${page.name}")
            .clickable(role = Role.Button, onClick = onClick).padding(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        if (page == GuidePage.RESULTS) {
            Icon(painterResource(R.drawable.ic_progress), null, tint = MaterialTheme.colorScheme.primary)
        } else {
            Text(
                "∑",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.width(24.dp).clearAndSetSemantics {},
            )
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(page.title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(painterResource(R.drawable.ic_chevron_right), null)
    }
}

@Composable
private fun Disclosure(@StringRes title: Int, tag: String, content: @Composable () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val action = stringResource(
        if (expanded) R.string.encoder_result_disclosure_collapse else R.string.encoder_result_disclosure_expand,
    )
    Surface(shape = ShapeTokens.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().testTag("encoder-help-$tag")
                    .clickable(role = Role.Button, onClickLabel = action) { expanded = !expanded }
                    .heightIn(min = 48.dp).padding(horizontal = Spacing.md, vertical = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(
                    if (expanded) "−" else "+",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
            if (expanded) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = Spacing.md).padding(bottom = Spacing.md),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) { content() }
            }
        }
    }
}

@Composable
private fun HelpText(@StringRes text: Int, modifier: Modifier = Modifier) {
    Text(
        stringResource(text),
        modifier = modifier,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun HelpHeading(@StringRes title: Int) {
    Text(
        stringResource(title), style = OpenJumpTypes.SectionTitle, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = Spacing.sm).semantics { heading() },
    )
}

@Composable
private fun ResultsHelp() {
    val profile = LocalUnitSystem.current
    val locale = currentAppLocale()
    val duration = 0.8
    val displacement = 0.48
    val mcv = displacement / duration
    val best = 0.75
    fun speed(value: Double) = MeasurementFormatting.format(value, MeasurementQuantity.SPEED_MPS, profile, locale, 2)

    Surface(shape = ShapeTokens.large, color = MaterialTheme.colorScheme.primaryContainer) {
        Column(Modifier.fillMaxWidth().padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(
                stringResource(R.string.encoder_guide_example, stringResource(R.string.encoder_metric_mcv)),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(speed(mcv), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            Text(
                stringResource(
                    R.string.encoder_guide_ascent,
                    MeasurementFormatting.format(
                        displacement, MeasurementQuantity.DISPLACEMENT_M, profile, locale,
                        decimals = MeasurementFormatting.unit(MeasurementQuantity.DISPLACEMENT_M, profile).decimals.coerceAtMost(2),
                    ),
                    MeasurementFormatting.format(duration, MeasurementQuantity.DURATION_S, profile, locale, 2),
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(stringResource(R.string.encoder_help_mcv_description), style = MaterialTheme.typography.bodyMedium)
        }
    }
    HelpHeading(R.string.encoder_help_quality_title)
    Surface(shape = ShapeTokens.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            QualityHelp(RepetitionQuality.VALID, stringResource(R.string.encoder_help_valid_description))
            QualityHelp(RepetitionQuality.UNCERTAIN, stringResource(R.string.encoder_help_uncertain_description))
            QualityHelp(RepetitionQuality.INVALID, stringResource(R.string.encoder_help_invalid_description))
        }
    }
    Disclosure(R.string.encoder_velocity_loss, "loss") {
        HelpText(R.string.encoder_help_loss_description)
        Text(
            stringResource(
                R.string.encoder_guide_loss_example, speed(best), speed(mcv),
                MeasurementFormatting.format(100 * (best - mcv) / best, MeasurementQuantity.PERCENT, profile, locale, 0),
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        EncoderInfoNote(stringResource(R.string.encoder_help_important), stringResource(R.string.encoder_help_loss_caveat))
    }
    Disclosure(R.string.encoder_guide_range_times, "motion") {
        MetricDefinition(EncoderMetricKey.ROM)
        MetricDefinition(EncoderMetricKey.CONCENTRIC_TIME)
        MetricDefinition(EncoderMetricKey.ECCENTRIC_TIME)
        MetricDefinition(EncoderMetricKey.PAUSE_TIME)
    }
    Disclosure(R.string.encoder_guide_speeds, "speeds") {
        MetricDefinition(EncoderMetricKey.PEAK_VELOCITY)
        HelpText(R.string.encoder_guide_peak)
        MetricDefinition(EncoderMetricKey.MEAN_ECCENTRIC_VELOCITY)
    }
    HelpHeading(R.string.encoder_help_estimates_title)
    HelpText(R.string.encoder_guide_estimates)
    Disclosure(R.string.encoder_help_power_title, "power") { HelpText(R.string.encoder_help_power_description) }
    Disclosure(R.string.encoder_help_1rm_title, "1rm") { HelpText(R.string.encoder_help_1rm_description) }
    Disclosure(R.string.encoder_help_rir_title, "rir") { HelpText(R.string.encoder_help_rir_description) }
}

@Composable
private fun MetricDefinition(key: EncoderMetricKey) {
    val metric = metricHelpFor(key)
    HelpMetricItem(stringResource(metric.titleResource), stringResource(metric.shortDescriptionResource))
}

@Composable
private fun CalculationsHelp() {
    HelpText(R.string.encoder_guide_calculations_intro)
    EncoderInfoNote(stringResource(R.string.encoder_method_units_note_title), stringResource(R.string.encoder_method_units_note))
    HelpHeading(R.string.encoder_method_conversion_title)
    FormulaReferenceGroup(EncoderFormulaGroup.CONVERSION)
    HelpHeading(R.string.encoder_method_metrics_title)
    FormulaReferenceGroup(EncoderFormulaGroup.METRICS)
    HelpHeading(R.string.encoder_guide_trajectory)
    FormulaReferenceGroup(EncoderFormulaGroup.TECHNICAL)
    HelpHeading(R.string.encoder_guide_plate_processing)
    HelpText(R.string.encoder_guide_plate_note)
    for (spec in encoderTechnicalDeepDives) {
        Disclosure(spec.titleResource, spec.id) {
            HelpText(spec.summaryResource)
            Surface(shape = ShapeTokens.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Text(
                    spec.equation,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth().padding(Spacing.md),
                )
            }
            HelpText(spec.bodyResource)
        }
    }
    EncoderInfoNote(
        title = stringResource(R.string.encoder_method_limits_title),
        body = stringResource(R.string.encoder_method_limits_body),
        warning = true,
    )
}

@Composable
private fun FormulaReferenceGroup(group: EncoderFormulaGroup) {
    for (formula in formulasFor(group)) {
        Disclosure(formula.titleResource, "formula-${formula.id.name}") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                HelpText(formula.summaryResource, Modifier.weight(1f))
                formula.unit?.let { StatusPill(it) }
            }
            LatexFormulaImage(formula)
            HelpText(formula.explanationResource)
            Text(
                stringResource(formula.symbolsResource),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LatexFormulaImage(formula: EncoderFormulaSpec) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
        contentAlignment = Alignment.Center,
    ) {
        val density = LocalDensity.current
        val painter = painterResource(formula.drawableFor(maxWidth.value, density.fontScale))
        val intrinsic = painter.intrinsicSize
        // The vectors share a 10 pt LaTeX base. Size the glyphs consistently, even for short equations.
        val preferredWidth = with(density) { 17.sp.toDp() * (intrinsic.width / 10.dp.toPx()) }
        Image(
            painter = painter,
            contentDescription = stringResource(formula.spokenEquationResource),
            modifier = Modifier
                .width(preferredWidth.coerceAtMost(maxWidth))
                .aspectRatio(intrinsic.width / intrinsic.height),
            contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurface),
            alignment = Alignment.Center,
        )
    }
}

private data class TechnicalMethodSpec(
    val id: String,
    @param:StringRes val titleResource: Int,
    @param:StringRes val summaryResource: Int,
    val equation: String,
    @param:StringRes val bodyResource: Int,
)

private val encoderTechnicalDeepDives: List<TechnicalMethodSpec> = listOf(
    TechnicalMethodSpec(
        id = "arc_ellipse",
        titleResource = R.string.encoder_tech_arc_title,
        summaryResource = R.string.encoder_tech_arc_summary,
        equation = "Canny → Δθ(k) & straight-run strip → LM fit → 48-ray ∇I·n̂",
        bodyResource = R.string.encoder_tech_arc_body,
    ),
    TechnicalMethodSpec(
        id = "cholesky_rectification",
        titleResource = R.string.encoder_tech_cholesky_title,
        summaryResource = R.string.encoder_tech_cholesky_summary,
        equation = "Σ = R(φ)·diag(a², b²)·R(φ)ᵀ = L·Lᵀ\nΔX = R·dx / L₁₁   ·   ΔY = R·((L₂₁/L₁₁)·dx − dy) / L₂₂",
        bodyResource = R.string.encoder_tech_cholesky_body,
    ),
    TechnicalMethodSpec(
        id = "klt_3dof_map",
        titleResource = R.string.encoder_tech_tracking_title,
        summaryResource = R.string.encoder_tech_tracking_summary,
        equation = "(dx, dy, ω) Schur 3×3 IRLS   ·   (p_KLT·I + H_rim)·Δ = b_rim",
        bodyResource = R.string.encoder_tech_tracking_body,
    ),
)

package com.openjump.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openjump.app.R
import com.openjump.app.settings.EncoderSettings
import com.openjump.app.settings.MassUnit
import com.openjump.app.settings.ShortLengthUnit
import com.openjump.app.settings.UnitProfile
import com.openjump.app.settings.WeightRulerStepOption
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.UnitAwareNumericInputState
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** Preset ranges for OpenJump weight/load rulers. */
enum class WeightRulerPreset {
    BARBELL_LOAD,
    BODY_WEIGHT,
}

data class WeightRulerSpec(
    val minDisplay: Double,
    val maxDisplay: Double,
    val allowZero: Boolean,
    val defaultInitialDisplay: Double,
)

enum class RulerTickKind {
    MAJOR,
    MEDIUM,
    MINOR,
}

/**
 * Pure, Android-free math for the minimalist GymMane-style sliding weight ruler.
 * Operates in the user's active display mass unit (kg or lb) so ticks land on
 * natural scale increments while converting cleanly to/from canonical kg.
 */
object WeightRulerMath {
    private const val SCALE_FACTOR = 10_000.0

    fun specFor(preset: WeightRulerPreset, massUnit: MassUnit): WeightRulerSpec = when (preset) {
        WeightRulerPreset.BARBELL_LOAD -> when (massUnit) {
            MassUnit.KILOGRAM -> WeightRulerSpec(
                minDisplay = 0.0,
                maxDisplay = 400.0,
                allowZero = true,
                defaultInitialDisplay = 20.0,
            )
            MassUnit.POUND -> WeightRulerSpec(
                minDisplay = 0.0,
                maxDisplay = 880.0,
                allowZero = true,
                defaultInitialDisplay = 45.0,
            )
        }
        WeightRulerPreset.BODY_WEIGHT -> when (massUnit) {
            MassUnit.KILOGRAM -> WeightRulerSpec(
                minDisplay = 20.0,
                maxDisplay = 220.0,
                allowZero = false,
                defaultInitialDisplay = 70.0,
            )
            MassUnit.POUND -> WeightRulerSpec(
                minDisplay = 40.0,
                maxDisplay = 480.0,
                allowZero = false,
                defaultInitialDisplay = 155.0,
            )
        }
    }

    /**
     * Dynamically expands bounds if an existing weight falls outside the default
     * range so opening the ruler never silently clamps a valid stored weight.
     */
    fun effectiveBounds(spec: WeightRulerSpec, currentDisplay: Double?, step: Double = 0.5): Pair<Double, Double> {
        if (currentDisplay == null || !currentDisplay.isFinite() || currentDisplay < 0.0) {
            return spec.minDisplay to spec.maxDisplay
        }
        val minBound = if (currentDisplay < spec.minDisplay) {
            val floored = floor(currentDisplay / 10.0) * 10.0
            if (spec.allowZero) floored.coerceAtLeast(0.0) else floored.coerceAtLeast(step)
        } else {
            spec.minDisplay
        }
        val maxBound = if (currentDisplay > spec.maxDisplay) {
            ceil((currentDisplay + 20.0) / 20.0) * 20.0
        } else {
            spec.maxDisplay
        }
        return minBound to maxBound
    }

    data class PlateDiameterSpec(
        val minDisplay: Double,
        val maxDisplay: Double,
        val step: Double,
        val defaultInitialDisplay: Double,
    )

    /**
     * Plate diameter ruler bounds strictly inside EncoderSettings [10..60 cm] in both cm and in:
     * - cm: 10.0..60.0 cm in 0.5 cm ticks (major labeled ticks every 5 cm, whole cm medium).
     * - in: 4.0..23.5 in (10.16..59.69 cm) in 0.25 in ticks (major every 1 in, half-inch medium).
     */
    fun plateDiameterSpecFor(shortLengthUnit: ShortLengthUnit): PlateDiameterSpec = when (shortLengthUnit) {
        ShortLengthUnit.CENTIMETER -> PlateDiameterSpec(
            minDisplay = EncoderSettings.MINIMUM_PLATE_DIAMETER_CM,
            maxDisplay = EncoderSettings.MAXIMUM_PLATE_DIAMETER_CM,
            step = 0.5,
            defaultInitialDisplay = EncoderSettings.DEFAULT_PLATE_DIAMETER_CM,
        )
        ShortLengthUnit.INCH -> PlateDiameterSpec(
            minDisplay = 4.0,
            maxDisplay = 23.5,
            step = 0.25,
            defaultInitialDisplay = 17.75,
        )
    }

    /**
     * Drop Jump box-height ruler bounds in cm and in:
     * - cm: 10..100 cm in 1 cm ticks (major labeled ticks every 10 cm, 5 cm medium).
     * - in: 5..40 in in 0.5 in ticks (major labeled ticks every 5 in, whole-inch medium).
     * Bounds expand dynamically for custom manual heights so any positive box height works.
     */
    fun dropHeightSpecFor(shortLengthUnit: ShortLengthUnit): PlateDiameterSpec = when (shortLengthUnit) {
        ShortLengthUnit.CENTIMETER -> PlateDiameterSpec(
            minDisplay = 10.0,
            maxDisplay = 100.0,
            step = 1.0,
            defaultInitialDisplay = 30.0,
        )
        ShortLengthUnit.INCH -> PlateDiameterSpec(
            minDisplay = 5.0,
            maxDisplay = 40.0,
            step = 0.5,
            defaultInitialDisplay = 12.0,
        )
    }

    fun majorEveryForStep(step: Double): Int = when {
        step <= 0.25 + 1e-9 -> 4 // every 1 unit (4, 5, 6... in)
        step <= 0.5 + 1e-9 -> 10 // every 5 units (0, 5, 10...)
        step <= 1.0 + 1e-9 -> 10 // every 10 units (0, 10, 20...)
        step <= 2.0 + 1e-9 -> 5  // every 10 units
        step <= 2.5 + 1e-9 -> 4  // every 10 units (0, 10, 20...)
        step <= 5.0 + 1e-9 -> 4  // every 20 units (0, 20, 40...)
        else -> 5                // every 50 units (0, 50, 100...)
    }

    fun tickCount(min: Double, max: Double, step: Double): Int {
        require(step > 0.0 && step.isFinite()) { "Step must be positive and finite." }
        if (max <= min) return 1
        return ((max - min) / step).roundToInt().coerceAtLeast(1) + 1
    }

    fun indexOf(value: Double, min: Double, max: Double, step: Double): Int {
        val count = tickCount(min, max, step)
        if (!value.isFinite() || max <= min) return 0
        val clamped = value.coerceIn(min, max)
        return ((clamped - min) / step).roundToInt().coerceIn(0, count - 1)
    }

    fun valueAt(index: Int, min: Double, max: Double, step: Double): Double {
        val count = tickCount(min, max, step)
        if (max <= min) return cleanDecimal(min)
        val clampedIndex = index.coerceIn(0, count - 1)
        return cleanDecimal(min + clampedIndex * step).coerceIn(min, max)
    }

    /**
     * 3-level visual cadence tuned for immediate scanability:
     * - For 0.5 step: every 5 units is MAJOR (labeled), every whole unit (1, 2, 3, 4) is MEDIUM,
     *   and half units (0.5, 1.5, 2.5...) are MINOR — just like a precision metric scale.
     * - For other steps: every [majorEvery] is MAJOR, midpoint is MEDIUM, others are MINOR.
     */
    fun tickKind(index: Int, step: Double, majorEvery: Int = majorEveryForStep(step)): RulerTickKind {
        require(majorEvery >= 2) { "majorEvery must be at least 2." }
        val mod = index % majorEvery
        if (mod == 0) return RulerTickKind.MAJOR
        if (abs(step - 0.5) < 1e-6) {
            return if (index % 2 == 0) RulerTickKind.MEDIUM else RulerTickKind.MINOR
        }
        return if (majorEvery % 2 == 0 && mod == majorEvery / 2) RulerTickKind.MEDIUM else RulerTickKind.MINOR
    }

    /** Progressive repeat multiplier for press-and-hold −/+ acceleration. */
    fun holdStepMultiplier(repeatCount: Int): Int = when {
        repeatCount < 6 -> 1
        repeatCount < 16 -> 2
        else -> 5
    }

    fun hasFractionalPart(value: Double): Boolean = abs(value - value.roundToLong()) > 1e-4

    fun hasHundredthsPart(value: Double): Boolean = abs(value * 10.0 - (value * 10.0).roundToLong()) > 1e-3

    fun heroDecimalsFor(step: Double, value: Double): Int = when {
        hasHundredthsPart(step) || hasHundredthsPart(value) -> 2
        hasFractionalPart(step) || hasFractionalPart(value) -> 1
        else -> 0
    }

    private data class RulerFormatKey(val locale: Locale, val minDecimals: Int, val maxDecimals: Int)
    private val formatCache = ThreadLocal.withInitial { HashMap<RulerFormatKey, NumberFormat>() }

    private fun cachedFormat(locale: Locale, minDecimals: Int, maxDecimals: Int): NumberFormat =
        formatCache.get()!!.getOrPut(RulerFormatKey(locale, minDecimals, maxDecimals)) {
            NumberFormat.getNumberInstance(locale).apply {
                isGroupingUsed = false
                minimumFractionDigits = minDecimals
                maximumFractionDigits = maxDecimals
            }
        }

    fun formatHeroNumber(value: Double, step: Double, locale: Locale): String {
        val decimals = heroDecimalsFor(step, value)
        return cachedFormat(locale, decimals, decimals).format(cleanDecimal(value))
    }

    fun formatCompactNumber(value: Double, locale: Locale): String =
        cachedFormat(locale, 0, 2).format(cleanDecimal(value))

    fun isValidManualDisplay(value: Double?, allowZero: Boolean): Boolean =
        value != null && value.isFinite() && if (allowZero) value >= 0.0 else value > 0.0

    fun cleanDecimal(value: Double): Double = (value * SCALE_FACTOR).roundToLong() / SCALE_FACTOR
}

/**
 * Clean, card-style weight selector matching OpenJump's Exercise picker.
 * Tapping anywhere opens the minimalist sliding ruler sheet directly (with
 * one-tap manual keyboard entry inside the sheet).
 */
@Composable
fun WeightPickerField(
    label: String,
    valueText: String,
    unitSymbol: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    isError: Boolean = false,
    compact: Boolean = false,
    border: BorderStroke? = null,
    placeholder: String = stringResource(R.string.weight_ruler_tap_to_select),
) {
    val openDescription = stringResource(R.string.weight_ruler_open)
    val hasValue = valueText.isNotBlank()
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = ShapeTokens.medium,
            color = if (isError) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
            border = border,
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = if (compact) 56.dp else 64.dp)
                    .padding(horizontal = Spacing.md, vertical = if (compact) Spacing.sm else Spacing.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else Spacing.xs),
                ) {
                    Text(
                        text = label,
                        style = OpenJumpTypes.Label,
                        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (hasValue) {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = valueText,
                                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = unitSymbol,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Icon(
                    painter = painterResource(R.drawable.ic_ruler),
                    contentDescription = openDescription,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (!supportingText.isNullOrBlank()) {
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.md),
            )
        }
    }
}

/**
 * Minimalist, high-visibility GymMane-inspired weight picker modal bottom sheet:
 * - Edge-to-edge snapping horizontal ruler directly on the sheet surface (no inner box).
 * - Uses the user's configured step from Settings (default 0.5 kg / 1 lb).
 * - Tapping the big hero number OR the top-right keyboard button switches smoothly into
 *   auto-focused manual numeric keyboard entry (with current value pre-selected).
 * - Light − / + buttons with single-tap fine nudge and press-and-hold acceleration.
 * - Preserves exact canonical kg anchor if confirmed without modification.
 */
@Composable
fun WeightRulerSheet(
    title: String,
    initialCanonicalKg: Double?,
    unitProfile: UnitProfile,
    preset: WeightRulerPreset = WeightRulerPreset.BARBELL_LOAD,
    stepOptionOverride: WeightRulerStepOption? = null,
    quickDeltaSteps: List<Double> = emptyList(),
    confirmLabel: String = stringResource(R.string.common_confirm),
    dismissLabel: String? = null,
    confirmTestTag: String = "weight-ruler-confirm",
    dismissTestTag: String = "weight-ruler-cancel",
    manualInputTestTag: String = "weight-ruler-manual-input",
    onClear: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onConfirmCanonicalKg: (Double) -> Unit,
) {
    val context = LocalContext.current
    val massUnit = unitProfile.mass
    val stepOption = remember(context, stepOptionOverride) {
        stepOptionOverride ?: EncoderSettings(context).weightRulerStepOption
    }
    val step = remember(stepOption, massUnit) { stepOption.stepFor(massUnit) }
    val spec = remember(preset, massUnit) { WeightRulerMath.specFor(preset, massUnit) }
    val errorMessage = stringResource(
        if (spec.allowZero) R.string.weight_ruler_error_non_negative else R.string.weight_ruler_error_positive,
    )
    MeasurementRulerSheet(
        title = title,
        quantity = MeasurementQuantity.MASS_KG,
        initialCanonicalValue = initialCanonicalKg,
        unitProfile = unitProfile,
        minDisplay = spec.minDisplay,
        maxDisplay = spec.maxDisplay,
        step = step,
        defaultInitialDisplay = spec.defaultInitialDisplay,
        quickDeltaSteps = quickDeltaSteps,
        expandBoundsDynamically = true,
        allowZeroWhenExpanding = spec.allowZero,
        isValidCanonical = { WeightRulerMath.isValidManualDisplay(it, spec.allowZero) },
        manualErrorMessage = errorMessage,
        confirmLabel = confirmLabel,
        dismissLabel = dismissLabel,
        confirmTestTag = confirmTestTag,
        dismissTestTag = dismissTestTag,
        manualInputTestTag = manualInputTestTag,
        onClear = onClear,
        onDismiss = onDismiss,
        onConfirmCanonical = onConfirmCanonicalKg,
    )
}

/**
 * Minimalist sliding ruler bottom sheet for barbell plate diameters (10..60 cm / 4..23.5 in),
 * sharing the exact edge-to-edge ruler, haptics, accelerated −/+, and one-tap keyboard mode.
 */
@Composable
fun PlateDiameterRulerSheet(
    title: String,
    initialCanonicalCm: Double?,
    unitProfile: UnitProfile,
    confirmLabel: String = stringResource(R.string.common_confirm),
    dismissLabel: String? = null,
    confirmTestTag: String = "plate-ruler-confirm",
    dismissTestTag: String = "plate-ruler-cancel",
    manualInputTestTag: String = "plate-ruler-manual-input",
    onDismiss: () -> Unit,
    onConfirmCanonicalCm: (Double) -> Unit,
) {
    val locale = currentAppLocale()
    val quantity = MeasurementQuantity.SHORT_LENGTH_CM
    val spec = remember(unitProfile.shortLength) { WeightRulerMath.plateDiameterSpecFor(unitProfile.shortLength) }
    val rangeDecimals = MeasurementFormatting.unit(quantity, unitProfile).decimals
    val minimum = MeasurementFormatting.format(
        EncoderSettings.MINIMUM_PLATE_DIAMETER_CM,
        quantity,
        unitProfile,
        locale,
        decimals = rangeDecimals,
    )
    val maximum = MeasurementFormatting.format(
        EncoderSettings.MAXIMUM_PLATE_DIAMETER_CM,
        quantity,
        unitProfile,
        locale,
        decimals = rangeDecimals,
    )
    MeasurementRulerSheet(
        title = title,
        quantity = quantity,
        initialCanonicalValue = initialCanonicalCm,
        unitProfile = unitProfile,
        minDisplay = spec.minDisplay,
        maxDisplay = spec.maxDisplay,
        step = spec.step,
        defaultInitialDisplay = spec.defaultInitialDisplay,
        expandBoundsDynamically = false,
        allowZeroWhenExpanding = false,
        isValidCanonical = { it != null && EncoderSettings.isValidPlateDiameterCm(it) },
        manualErrorMessage = stringResource(R.string.settings_plate_range_error_values, minimum, maximum),
        confirmLabel = confirmLabel,
        dismissLabel = dismissLabel,
        confirmTestTag = confirmTestTag,
        dismissTestTag = dismissTestTag,
        manualInputTestTag = manualInputTestTag,
        onClear = null,
        onDismiss = onDismiss,
        onConfirmCanonical = onConfirmCanonicalCm,
    )
}

/**
 * Minimalist sliding ruler bottom sheet for Drop Jump box heights (10..100 cm / 5..40 in),
 * sharing the exact edge-to-edge ruler, haptics, accelerated −/+, and one-tap keyboard mode.
 */
@Composable
fun DropHeightRulerSheet(
    title: String,
    initialCanonicalCm: Double?,
    unitProfile: UnitProfile,
    confirmLabel: String = stringResource(R.string.common_confirm),
    dismissLabel: String? = null,
    confirmTestTag: String = "drop-height-ruler-confirm",
    dismissTestTag: String = "drop-height-ruler-cancel",
    manualInputTestTag: String = "drop-height-ruler-manual-input",
    onDismiss: () -> Unit,
    onConfirmCanonicalCm: (Double) -> Unit,
) {
    val quantity = MeasurementQuantity.SHORT_LENGTH_CM
    val spec = remember(unitProfile.shortLength) { WeightRulerMath.dropHeightSpecFor(unitProfile.shortLength) }
    MeasurementRulerSheet(
        title = title,
        quantity = quantity,
        initialCanonicalValue = initialCanonicalCm,
        unitProfile = unitProfile,
        minDisplay = spec.minDisplay,
        maxDisplay = spec.maxDisplay,
        step = spec.step,
        defaultInitialDisplay = spec.defaultInitialDisplay,
        expandBoundsDynamically = true,
        allowZeroWhenExpanding = false,
        isValidCanonical = { it != null && it.isFinite() && it > 0.0 },
        manualErrorMessage = stringResource(R.string.protocol_drop_height_error),
        confirmLabel = confirmLabel,
        dismissLabel = dismissLabel,
        confirmTestTag = confirmTestTag,
        dismissTestTag = dismissTestTag,
        manualInputTestTag = manualInputTestTag,
        onClear = null,
        onDismiss = onDismiss,
        onConfirmCanonical = onConfirmCanonicalCm,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MeasurementRulerSheet(
    title: String,
    quantity: MeasurementQuantity,
    initialCanonicalValue: Double?,
    unitProfile: UnitProfile,
    minDisplay: Double,
    maxDisplay: Double,
    step: Double,
    defaultInitialDisplay: Double,
    quickDeltaSteps: List<Double> = emptyList(),
    expandBoundsDynamically: Boolean,
    allowZeroWhenExpanding: Boolean,
    isValidCanonical: (Double?) -> Boolean,
    manualErrorMessage: String,
    confirmLabel: String,
    dismissLabel: String?,
    confirmTestTag: String,
    dismissTestTag: String,
    manualInputTestTag: String,
    onClear: (() -> Unit)?,
    onDismiss: () -> Unit,
    onConfirmCanonical: (Double) -> Unit,
) {
    val locale = currentAppLocale()
    val unitSymbol = MeasurementFormatting.unit(quantity, unitProfile).symbol
    val unitKey = unitSymbol

    val validInitialCanonical = remember(initialCanonicalValue) {
        initialCanonicalValue?.takeIf { isValidCanonical(it) }
    }
    val initialDisplay = remember(validInitialCanonical, unitProfile, defaultInitialDisplay) {
        val converted = validInitialCanonical?.let {
            MeasurementFormatting.toDisplay(it, quantity, unitProfile)
        }
        WeightRulerMath.cleanDecimal(converted ?: defaultInitialDisplay)
    }

    val expansionSpec = remember(minDisplay, maxDisplay, allowZeroWhenExpanding, defaultInitialDisplay) {
        WeightRulerSpec(minDisplay, maxDisplay, allowZeroWhenExpanding, defaultInitialDisplay)
    }

    var manualMode by rememberSaveable { mutableStateOf(false) }
    var userEdited by rememberSaveable { mutableStateOf(false) }
    var boundsReference by rememberSaveable(unitKey) { mutableDoubleStateOf(initialDisplay) }
    val (effectiveMin, effectiveMax) = remember(expansionSpec, boundsReference, step, expandBoundsDynamically) {
        if (expandBoundsDynamically) {
            WeightRulerMath.effectiveBounds(expansionSpec, boundsReference, step)
        } else {
            minDisplay to maxDisplay
        }
    }
    var selectedDisplay by rememberSaveable(unitKey) {
        mutableDoubleStateOf(initialDisplay.coerceIn(effectiveMin, effectiveMax))
    }
    var manualInput by rememberSaveable(stateSaver = UnitAwareNumericInputState.Saver) {
        val text = validInitialCanonical?.let {
            MeasurementFormatting.formatInputValue(it, quantity, unitProfile, locale, maximumDecimals = 2)
        } ?: WeightRulerMath.formatCompactNumber(initialDisplay, locale)
        mutableStateOf(UnitAwareNumericInputState.initial(text, unitProfile, validInitialCanonical))
    }
    var manualFieldSelection by remember {
        mutableStateOf(TextRange(0, manualInput.text.length))
    }
    var programmaticSyncToken by remember { mutableIntStateOf(0) }

    // Keep live unit profile changes accurate even while the sheet is open.
    LaunchedEffect(unitProfile) {
        if (manualInput.profile == unitProfile) return@LaunchedEffect
        manualInput = UnitAwareNumericInputState.rebase(manualInput, unitProfile, quantity, locale)
        manualFieldSelection = TextRange(manualInput.text.length)
        val rebasedCanonical = UnitAwareNumericInputState.canonical(
            manualInput,
            quantity,
            locale,
            unitProfile,
        )
        if (rebasedCanonical != null) {
            val rebasedDisplay = WeightRulerMath.cleanDecimal(
                MeasurementFormatting.toDisplay(rebasedCanonical, quantity, unitProfile),
            )
            boundsReference = rebasedDisplay
            val (newMin, newMax) = if (expandBoundsDynamically) {
                WeightRulerMath.effectiveBounds(expansionSpec, rebasedDisplay, step)
            } else {
                minDisplay to maxDisplay
            }
            selectedDisplay = rebasedDisplay.coerceIn(newMin, newMax)
            programmaticSyncToken += 1
        }
    }

    val manualCanonical = UnitAwareNumericInputState.canonical(
        manualInput,
        quantity,
        locale,
        unitProfile,
    )
    val manualInvalidSyntax = UnitAwareNumericInputState.hasInvalidCurrentValue(
        manualInput,
        quantity,
        locale,
    )
    val manualValid = !manualInput.requiresReview &&
        !manualInvalidSyntax &&
        isValidCanonical(manualCanonical)

    fun enterManualMode() {
        val seedCanonical = if (!userEdited && validInitialCanonical != null) {
            validInitialCanonical
        } else {
            MeasurementFormatting.toCanonical(selectedDisplay, quantity, unitProfile)
        }
        val text = if (!userEdited && validInitialCanonical != null) {
            MeasurementFormatting.formatInputValue(validInitialCanonical, quantity, unitProfile, locale, maximumDecimals = 2)
        } else {
            WeightRulerMath.formatCompactNumber(selectedDisplay, locale)
        }
        manualInput = UnitAwareNumericInputState.initial(text, unitProfile, seedCanonical)
        manualFieldSelection = TextRange(0, text.length)
        manualMode = true
    }

    fun exitManualModeToRuler() {
        if (manualValid && manualCanonical != null) {
            val display = WeightRulerMath.cleanDecimal(
                MeasurementFormatting.toDisplay(manualCanonical, quantity, unitProfile),
            )
            boundsReference = display
            val (expandedMin, expandedMax) = if (expandBoundsDynamically) {
                WeightRulerMath.effectiveBounds(expansionSpec, display, step)
            } else {
                minDisplay to maxDisplay
            }
            selectedDisplay = display.coerceIn(expandedMin, expandedMax)
            programmaticSyncToken += 1
        }
        manualMode = false
    }

    fun confirmFromRuler() {
        val canonical = if (!userEdited && validInitialCanonical != null) {
            validInitialCanonical
        } else {
            MeasurementFormatting.toCanonical(selectedDisplay, quantity, unitProfile)
        }
        if (isValidCanonical(canonical)) {
            onConfirmCanonical(canonical)
        }
    }

    fun confirmFromManual() {
        if (manualValid && manualCanonical != null) {
            onConfirmCanonical(manualCanonical)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(bottom = Spacing.lg)
                .testTag("weight-ruler-sheet"),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            // Minimalist header: title on left, single keyboard/ruler switch on right
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.screenHorizontal),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                val toggleDescription = stringResource(
                    if (manualMode) R.string.weight_ruler_switch_ruler else R.string.weight_ruler_switch_manual,
                )
                IconButton(
                    onClick = { if (manualMode) exitManualModeToRuler() else enterManualMode() },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("weight-ruler-toggle-mode")
                        .semantics { contentDescription = toggleDescription },
                ) {
                    Icon(
                        painter = painterResource(if (manualMode) R.drawable.ic_ruler else R.drawable.ic_keyboard),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            if (!manualMode) {
                val totalTicks = WeightRulerMath.tickCount(effectiveMin, effectiveMax, step)
                val currentIndex = WeightRulerMath.indexOf(selectedDisplay, effectiveMin, effectiveMax, step)
                val decreaseLabel = stringResource(R.string.weight_ruler_decrease)
                val increaseLabel = stringResource(R.string.weight_ruler_increase)
                val tapToEditLabel = stringResource(R.string.weight_ruler_switch_manual)
                val haptics = LocalHapticFeedback.current

                fun nudgeByTicks(deltaTicks: Int) {
                    val idx = WeightRulerMath.indexOf(selectedDisplay, effectiveMin, effectiveMax, step)
                    val nextIdx = (idx + deltaTicks).coerceIn(0, totalTicks - 1)
                    if (nextIdx != idx) {
                        selectedDisplay = WeightRulerMath.valueAt(nextIdx, effectiveMin, effectiveMax, step)
                        userEdited = true
                        programmaticSyncToken += 1
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }

                // Clean hero readout flanked by light − / + press-and-hold accelerated buttons.
                // Tapping the big number itself jumps straight into manual keyboard entry.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.screenHorizontal),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    RepeatingStepIconButton(
                        symbol = "−",
                        contentDescription = decreaseLabel,
                        enabled = currentIndex > 0,
                        onStepTicks = { ticks -> nudgeByTicks(-ticks) },
                        modifier = Modifier.testTag("weight-ruler-decrement"),
                    )

                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(ShapeTokens.medium)
                            .clickable(role = Role.Button, onClickLabel = tapToEditLabel) { enterManualMode() }
                            .padding(horizontal = Spacing.md, vertical = Spacing.xs)
                            .testTag("weight-ruler-value"),
                    ) {
                        Text(
                            text = WeightRulerMath.formatHeroNumber(selectedDisplay, step, locale),
                            style = TextStyle(
                                fontSize = 56.sp,
                                lineHeight = 60.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-1).sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = unitSymbol,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }

                    RepeatingStepIconButton(
                        symbol = "+",
                        contentDescription = increaseLabel,
                        enabled = currentIndex < totalTicks - 1,
                        onStepTicks = { ticks -> nudgeByTicks(ticks) },
                        modifier = Modifier.testTag("weight-ruler-increment"),
                    )
                }

                // Edge-to-edge high-visibility ruler directly on the bottom sheet surface (no inner box)
                HorizontalRulerPicker(
                    min = effectiveMin,
                    max = effectiveMax,
                    step = step,
                    value = selectedDisplay,
                    locale = locale,
                    syncToken = programmaticSyncToken,
                    onValueChange = { updated ->
                        selectedDisplay = updated
                        userEdited = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                // Phase A: Optional quick-delta load buttons (e.g. -5 / -2.5 / +2.5 / +5 / +10)
                if (quickDeltaSteps.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.screenHorizontal),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        quickDeltaSteps.forEach { delta ->
                            val sign = if (delta > 0.0) "+" else "−"
                            val formattedDelta = "$sign${WeightRulerMath.formatCompactNumber(abs(delta), locale)}"
                            val candidate = WeightRulerMath.cleanDecimal(selectedDisplay + delta)
                            val canApply = if (delta < 0.0) {
                                candidate >= effectiveMin - 1e-9
                            } else {
                                expandBoundsDynamically || candidate <= effectiveMax + 1e-9
                            }
                            Surface(
                                shape = ShapeTokens.full,
                                color = if (delta > 0.0) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 38.dp)
                                    .clip(ShapeTokens.full)
                                    .clickable(enabled = canApply) {
                                        val nextVal = if (expandBoundsDynamically) {
                                            val clamped = if (allowZeroWhenExpanding) {
                                                candidate.coerceAtLeast(0.0)
                                            } else {
                                                candidate.coerceAtLeast(step)
                                            }
                                            if (clamped > effectiveMax || clamped < effectiveMin) {
                                                boundsReference = clamped
                                            }
                                            clamped
                                        } else {
                                            candidate.coerceIn(effectiveMin, effectiveMax)
                                        }
                                        selectedDisplay = WeightRulerMath.cleanDecimal(nextVal)
                                        userEdited = true
                                        programmaticSyncToken += 1
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    },
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = formattedDelta,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = if (canApply) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                        },
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(Spacing.xs))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.screenHorizontal),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Button(
                        onClick = ::confirmFromRuler,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag(confirmTestTag),
                    ) {
                        Text(confirmLabel)
                    }
                    if (onClear != null && validInitialCanonical != null) {
                        TextButton(
                            onClick = onClear,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .testTag("weight-ruler-clear"),
                        ) {
                            Text(
                                text = stringResource(R.string.weight_ruler_clear),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else if (dismissLabel != null) {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .testTag(dismissTestTag),
                        ) {
                            Text(dismissLabel)
                        }
                    }
                }
            } else {
                // Auto-focused manual keyboard entry with pre-selected text
                val focusRequester = remember { FocusRequester() }
                val keyboardController = LocalSoftwareKeyboardController.current
                LaunchedEffect(Unit) {
                    focusRequester.requestFocus()
                    keyboardController?.show()
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.screenHorizontal),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    Text(
                        text = stringResource(R.string.weight_ruler_manual_hint),
                        style = OpenJumpTypes.Secondary,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = TextFieldValue(text = manualInput.text, selection = manualFieldSelection),
                        onValueChange = { fieldValue ->
                            manualFieldSelection = fieldValue.selection
                            if (fieldValue.text != manualInput.text) {
                                userEdited = true
                                manualInput = UnitAwareNumericInputState.edited(
                                    fieldValue.text,
                                    unitProfile,
                                    quantity,
                                    locale,
                                )
                            }
                        },
                        label = { Text(title) },
                        suffix = { Text(unitSymbol) },
                        singleLine = true,
                        isError = manualInput.requiresReview || (manualInput.text.isNotBlank() && !manualValid),
                        supportingText = when {
                            manualInput.requiresReview -> { { Text(stringResource(R.string.unit_input_review_required)) } }
                            manualInput.text.isNotBlank() && !manualValid -> { { Text(manualErrorMessage) } }
                            else -> null
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { confirmFromManual() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .testTag(manualInputTestTag),
                    )
                    Button(
                        onClick = ::confirmFromManual,
                        enabled = manualValid,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag(confirmTestTag),
                    ) {
                        Text(confirmLabel)
                    }
                    if (onClear != null && validInitialCanonical != null) {
                        TextButton(
                            onClick = onClear,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .testTag("weight-ruler-clear"),
                        ) {
                            Text(
                                text = stringResource(R.string.weight_ruler_clear),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else if (dismissLabel != null) {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .testTag(dismissTestTag),
                        ) {
                            Text(dismissLabel)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Light −/+ button supporting single-tap fine nudges AND smooth press-and-hold acceleration.
 */
@Composable
private fun RepeatingStepIconButton(
    symbol: String,
    contentDescription: String,
    enabled: Boolean,
    onStepTicks: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val currentOnStep by rememberUpdatedState(onStepTicks)
    var repeatedByHold by remember { mutableStateOf(false) }

    LaunchedEffect(isPressed, enabled) {
        if (!isPressed || !enabled) return@LaunchedEffect
        repeatedByHold = false
        delay(360L)
        var repeatCount = 0
        while (true) {
            repeatedByHold = true
            val multiplier = WeightRulerMath.holdStepMultiplier(repeatCount)
            currentOnStep(multiplier)
            repeatCount += 1
            val intervalMs = when {
                repeatCount < 6 -> 95L
                repeatCount < 16 -> 70L
                else -> 52L
            }
            delay(intervalMs)
        }
    }

    IconButton(
        onClick = {
            if (repeatedByHold) {
                repeatedByHold = false
            } else {
                onStepTicks(1)
            }
        },
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .semantics { this.contentDescription = contentDescription },
    ) {
        Text(
            text = symbol,
            style = TextStyle(fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.Medium),
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f),
        )
    }
}

@Composable
fun HorizontalRulerPicker(
    min: Double,
    max: Double,
    step: Double,
    value: Double,
    locale: Locale,
    syncToken: Int,
    onValueChange: (Double) -> Unit,
    modifier: Modifier = Modifier,
    tickGap: Dp = 13.dp,
    height: Dp = 108.dp,
) {
    val totalTicks = remember(min, max, step) { WeightRulerMath.tickCount(min, max, step) }
    val majorEvery = remember(step) { WeightRulerMath.majorEveryForStep(step) }
    val initialIndex = remember(min, max, step) { WeightRulerMath.indexOf(value, min, max, step) }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState, snapPosition = SnapPosition.Center)
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var activeIndex by remember(min, max, step) { mutableIntStateOf(initialIndex) }
    var isProgrammaticSync by remember { mutableStateOf(false) }

    LaunchedEffect(step, min, max) {
        val targetIndex = WeightRulerMath.indexOf(value, min, max, step)
        isProgrammaticSync = true
        activeIndex = targetIndex
        listState.scrollToItem(targetIndex)
        isProgrammaticSync = false
    }

    LaunchedEffect(syncToken) {
        if (syncToken == 0) return@LaunchedEffect
        val targetIndex = WeightRulerMath.indexOf(value, min, max, step)
        if (targetIndex != activeIndex || listState.firstVisibleItemIndex != targetIndex) {
            isProgrammaticSync = true
            activeIndex = targetIndex
            if (abs(listState.firstVisibleItemIndex - targetIndex) <= 6) {
                listState.animateScrollToItem(targetIndex)
            } else {
                listState.scrollToItem(targetIndex)
            }
            isProgrammaticSync = false
        }
    }

    LaunchedEffect(listState, min, max, step) {
        snapshotFlow {
            val layoutInfo = listState.layoutInfo
            val visible = layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) {
                null
            } else {
                val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f
                visible.minByOrNull { abs((it.offset + it.size / 2f) - viewportCenter) }?.index
            }
        }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { centerIndex ->
                if (!isProgrammaticSync && centerIndex != activeIndex) {
                    activeIndex = centerIndex
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onValueChange(WeightRulerMath.valueAt(centerIndex, min, max, step))
                }
            }
    }

    val majorColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f)
    val mediumColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f)
    val minorColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.34f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val activeLabelColor = MaterialTheme.colorScheme.onSurface
    val baselineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val needleColor = MaterialTheme.colorScheme.primary

    BoxWithConstraints(
        modifier = modifier.height(height),
        contentAlignment = Alignment.TopCenter,
    ) {
        val sidePadding = ((maxWidth - tickGap) / 2).coerceAtLeast(0.dp)

        // Subtle full-width precision top hairline along the tick baseline
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 18.dp)
                .height(1.dp)
                .background(baselineColor),
        )

        LazyRow(
            state = listState,
            flingBehavior = flingBehavior,
            contentPadding = PaddingValues(horizontal = sidePadding),
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0.0f to Color.Transparent,
                            0.14f to Color.Black,
                            0.86f to Color.Black,
                            1.0f to Color.Transparent,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                },
        ) {
            items(
                count = totalTicks,
                key = { it },
                contentType = { WeightRulerMath.tickKind(it, step, majorEvery) },
            ) { index ->
                val kind = WeightRulerMath.tickKind(index, step, majorEvery)
                val tickHeight = when (kind) {
                    RulerTickKind.MAJOR -> 42.dp
                    RulerTickKind.MEDIUM -> 28.dp
                    RulerTickKind.MINOR -> 17.dp
                }
                val tickWidth = when (kind) {
                    RulerTickKind.MAJOR -> 2.4.dp
                    RulerTickKind.MEDIUM -> 1.6.dp
                    RulerTickKind.MINOR -> 1.1.dp
                }
                val tickColor = when (kind) {
                    RulerTickKind.MAJOR -> majorColor
                    RulerTickKind.MEDIUM -> mediumColor
                    RulerTickKind.MINOR -> minorColor
                }
                val isNearCenter = abs(index - activeIndex) <= 1
                val interactionSource = remember { MutableInteractionSource() }

                Column(
                    modifier = Modifier
                        .width(tickGap)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                        ) {
                            scope.launch { listState.animateScrollToItem(index) }
                        }
                        .padding(top = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .width(tickWidth)
                            .height(tickHeight)
                            .background(tickColor, RoundedCornerShape(bottomStart = 1.5.dp, bottomEnd = 1.5.dp)),
                    )
                    if (kind == RulerTickKind.MAJOR) {
                        Spacer(Modifier.height(10.dp))
                        val tickValue = WeightRulerMath.valueAt(index, min, max, step)
                        Text(
                            text = WeightRulerMath.formatCompactNumber(tickValue, locale),
                            style = TextStyle(
                                fontSize = 13.sp,
                                lineHeight = 16.sp,
                                fontWeight = if (isNearCenter) FontWeight.SemiBold else FontWeight.Medium,
                                fontFeatureSettings = "tnum",
                            ),
                            color = if (isNearCenter) activeLabelColor else labelColor,
                            maxLines = 1,
                            softWrap = false,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.wrapContentWidth(unbounded = true),
                        )
                    }
                }
            }
        }

        // High-visibility center indicator: crisp downward pointer triangle + solid accent needle
        Column(
            modifier = Modifier.padding(top = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val needlePath = remember { Path() }
            Canvas(modifier = Modifier.size(width = 12.dp, height = 7.dp)) {
                needlePath.reset()
                needlePath.moveTo(0f, 0f)
                needlePath.lineTo(size.width, 0f)
                needlePath.lineTo(size.width / 2f, size.height)
                needlePath.close()
                drawPath(needlePath, color = needleColor)
            }
            Spacer(Modifier.height(3.dp))
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(50.dp)
                    .background(needleColor, RoundedCornerShape(1.5.dp)),
            )
        }
    }
}

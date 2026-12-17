package com.openjump.app.ui.settings

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openjump.app.OpenJumpApp
import com.openjump.app.R
import com.openjump.app.settings.DisplayPreferences
import com.openjump.app.settings.DisplayPreferencesStore
import com.openjump.app.settings.EncoderDisplacementUnit
import com.openjump.app.settings.HorizontalDistanceUnit
import com.openjump.app.settings.JumpTimingUnit
import com.openjump.app.settings.MassUnit
import com.openjump.app.settings.ShortLengthUnit
import com.openjump.app.settings.SpeedUnit
import com.openjump.app.settings.UnitPreset
import com.openjump.app.settings.UnitProfile
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.components.OpenJumpTopAppBar
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.ui.titleResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnitPreferencesScreen(
    onBack: () -> Unit,
    preferencesStore: DisplayPreferencesStore? = null,
) {
    val app = LocalContext.current.applicationContext as? OpenJumpApp
    val store = preferencesStore ?: requireNotNull(app).displayPreferencesStore
    val preferences by store.state.collectAsStateWithLifecycle()
    val profile = preferences.unitProfile
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val list = rememberLazyListState()
    var customizing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(customizing) {
        if (customizing) list.animateScrollToItem(2)
    }
    fun change(transform: (UnitProfile) -> UnitProfile) {
        customizing = false
        store.updateUnitProfile(transform)
    }
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            OpenJumpTopAppBar(
                title = stringResource(R.string.settings_units_title),
                onNavigationClick = onBack,
                navigationContentDescription = stringResource(R.string.common_back),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().padding(padding).testTag("unit-preferences-list"),
            contentPadding = PaddingValues(horizontal = Spacing.screenHorizontal, vertical = Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            item {
                UnitPresetChoices(preferences, customizing) { target ->
                    // A first visit to Custom starts from the current values, without inventing a mix.
                    customizing = target == null
                    if (target != null) store.setUnitProfile(target)
                }
            }
            item { SportsPreview(profile) }
            item {
                SettingsGroup(stringResource(R.string.settings_units_customize)) {
                    if (customizing) {
                        Text(
                            stringResource(R.string.settings_units_first_custom),
                            modifier = Modifier.padding(Spacing.md),
                            style = OpenJumpTypes.Secondary,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    UnitOptions(profile, ::change)
                }
            }
            item {
                Text(
                    stringResource(R.string.settings_units_description),
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun UnitPresetChoices(
    preferences: DisplayPreferences,
    customizing: Boolean = false,
    onSelected: (UnitProfile?) -> Unit,
) {
    PreviewChoices(
        title = stringResource(R.string.settings_units_system),
        options = UnitPreset.entries,
        selected = if (customizing) UnitPreset.CUSTOM else preferences.unitProfile.preset(),
        tag = "unit-preset",
        label = { stringResource(it.titleResource()) },
        onSelect = { preset ->
            onSelected(
                when (preset) {
                    UnitPreset.METRIC -> UnitProfile.METRIC
                    UnitPreset.UNITED_STATES -> UnitProfile.UNITED_STATES
                    UnitPreset.CUSTOM -> preferences.lastCustomUnits
                },
            )
        },
    ) { UnitPresetIllustration(it) }
}

@Composable
internal fun CustomUnitsSheet(
    profile: UnitProfile,
    onChange: ((UnitProfile) -> UnitProfile) -> Unit,
    onDismiss: () -> Unit,
) {
    SettingsPreviewSheet(
        title = stringResource(R.string.settings_units_customize),
        tag = "custom-units-sheet",
        onDismiss = onDismiss,
    ) {
        SportsPreview(profile)
        Surface(shape = ShapeTokens.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column { UnitOptions(profile, onChange) }
        }
    }
}

@Composable
private fun UnitOptions(profile: UnitProfile, change: ((UnitProfile) -> UnitProfile) -> Unit) {
    val locale = currentAppLocale()
    UnitRow(stringResource(R.string.settings_units_short_length), ShortLengthUnit.entries, profile.shortLength, { it.id }) { unit ->
        change { it.copy(shortLength = unit) }
    }
    UnitDivider()
    UnitRow(
        stringResource(R.string.settings_units_horizontal_distance),
        HorizontalDistanceUnit.entries, profile.horizontalDistance, { it.id },
        example = MeasurementFormatting.format(2.4, MeasurementQuantity.DISTANCE_M, profile, locale),
    ) { unit -> change { it.copy(horizontalDistance = unit) } }
    UnitDivider()
    UnitRow(stringResource(R.string.settings_units_mass), MassUnit.entries, profile.mass, { it.id }) { unit ->
        change { it.copy(mass = unit) }
    }
    UnitDivider()
    UnitRow(stringResource(R.string.settings_units_speed), SpeedUnit.entries, profile.speed, { it.id }) { unit ->
        change { it.copy(speed = unit) }
    }
    UnitDivider()
    UnitRow(stringResource(R.string.settings_units_jump_timing), JumpTimingUnit.entries, profile.jumpTiming, { it.id }) { unit ->
        change { it.copy(jumpTiming = unit) }
    }
    UnitDivider()
    UnitRow(
        stringResource(R.string.settings_units_encoder_displacement),
        EncoderDisplacementUnit.entries, profile.encoderDisplacement, { it.id },
        example = MeasurementFormatting.format(0.45, MeasurementQuantity.DISPLACEMENT_M, profile, locale),
    ) { unit -> change { it.copy(encoderDisplacement = unit) } }
}

@Composable
internal fun SportsPreview(profile: UnitProfile) {
    val locale = currentAppLocale()
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(stringResource(R.string.settings_units_preview_title), style = OpenJumpTypes.SectionTitle)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stacked = maxWidth < 310.dp || LocalDensity.current.fontScale > 1.3f
            @Composable
            fun Jump(modifier: Modifier) {
                ResultSample(
                    modifier,
                    R.drawable.ic_jumps,
                    stringResource(R.string.protocol_cmj_title),
                    MeasurementFormatting.format(42.5, MeasurementQuantity.SHORT_LENGTH_CM, profile, locale),
                    stringResource(R.string.timeline_flight),
                    MeasurementFormatting.format(589.0, MeasurementQuantity.DURATION_MS, profile, locale),
                )
            }
            @Composable
            fun Squat(modifier: Modifier) {
                ResultSample(
                    modifier,
                    R.drawable.ic_encoder,
                    stringResource(R.string.exercise_squat),
                    MeasurementFormatting.format(0.85, MeasurementQuantity.SPEED_MPS, profile, locale),
                    MeasurementFormatting.format(80.0, MeasurementQuantity.MASS_KG, profile, locale),
                    "× 5",
                )
            }
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Jump(Modifier.fillMaxWidth())
                    Squat(Modifier.fillMaxWidth())
                }
            } else {
                Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Jump(Modifier.weight(1f).fillMaxHeight())
                    Squat(Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
private fun ResultSample(
    modifier: Modifier,
    @DrawableRes icon: Int,
    title: String,
    value: String,
    context: String,
    detail: String,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .45f)),
        shape = ShapeTokens.medium,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Icon(painterResource(icon), null, modifier = Modifier.size(18.dp), tint = colors.primary)
                Text(title, style = MaterialTheme.typography.labelLarge)
            }
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = colors.primary)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(context, style = OpenJumpTypes.Secondary, color = colors.onSurfaceVariant)
                Text(detail, style = OpenJumpTypes.Secondary, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun UnitDivider() {
    HorizontalDivider(Modifier.padding(horizontal = Spacing.md), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f))
}

@Composable
private fun <T> UnitRow(
    title: String,
    options: List<T>,
    selected: T,
    symbol: (T) -> String,
    example: String? = null,
    onSelect: (T) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = 2.dp)) {
        val width = 54.dp * options.size
        val stacked = maxWidth - width < 130.dp || LocalDensity.current.fontScale > 1.2f
        @Composable
        fun Label(modifier: Modifier) {
            Column(modifier) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                if (example != null) Text(example, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        @Composable
        fun Choices(modifier: Modifier) {
            Box(modifier.selectableGroup(), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxWidth().height(36.dp).background(colors.surfaceContainerHigh, ShapeTokens.small))
                Row {
                    for (unit in options) {
                        val active = unit == selected
                        val label = symbol(unit)
                        val state = stringResource(if (active) R.string.settings_units_selected else R.string.settings_units_not_selected)
                        Box(
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                .testTag("unit-option-$label")
                                .semantics { stateDescription = state }
                                .selectable(active, role = Role.RadioButton, onClick = { onSelect(unit) }),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                color = if (active) colors.onPrimary else colors.onSurfaceVariant,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp)
                                    .background(if (active) colors.primary else Color.Transparent, ShapeTokens.small)
                                    .padding(vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
        if (stacked) {
            Column(Modifier.padding(top = Spacing.sm)) {
                Label(Modifier.fillMaxWidth())
                Choices(Modifier.fillMaxWidth())
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Label(Modifier.weight(1f))
                Choices(Modifier.width(width))
            }
        }
    }
}

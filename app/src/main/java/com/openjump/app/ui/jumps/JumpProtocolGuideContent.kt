package com.openjump.app.ui.jumps

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.protocol.MeasurementSide
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.ui.descriptionResource
import com.openjump.app.ui.protocol.ProtocolGuidance
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.ui.titleResource

private data class JumpMarkingStep(
    @StringRes val titleRes: Int,
    @StringRes val hintRes: Int,
    val accent: Color,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun JumpProtocolGuideContent(
    protocolId: ProtocolId,
    guidance: ProtocolGuidance,
    selectedSide: MeasurementSide?,
    markMovementStart: Boolean,
) {
    val dark = OpenJumpTheme.isDark
    val markingSteps = markingStepsFor(protocolId, dark, markMovementStart)
    val metricChips = metricChipsFor(protocolId, markMovementStart)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        JumpProtocolHeroHeader(protocolId)

        JumpAnimationGuide(
            protocol = protocolId,
            selectedSide = selectedSide,
            description = stringResource(guidance.illustrationDescription),
            markMovementStart = markMovementStart,
        )

        JumpGuideCard(
            titleRes = R.string.protocol_guide_marking,
            iconRes = R.drawable.ic_testing,
        ) {
            if (markingSteps.isEmpty()) {
                Text(
                    text = stringResource(guidance.markingSummary),
                    style = OpenJumpTypes.Body,
                )
            } else {
                markingSteps.forEachIndexed { index, step ->
                    JumpTimelineStepRow(
                        stepNumber = index + 1,
                        badgeColor = step.accent,
                        badgeContentColor = if (dark) Color(0xFF0E1D1B) else Color.White,
                        showConnector = index < markingSteps.lastIndex,
                    ) {
                        Text(
                            text = stringResource(step.titleRes),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(step.hintRes),
                            style = OpenJumpTypes.Secondary,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (protocolId == ProtocolId.ASYMMETRY) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    Text(
                        text = stringResource(guidance.markingSummary),
                        style = OpenJumpTypes.Secondary,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        JumpGuideCard(
            titleRes = R.string.protocol_guide_execution,
            iconRes = R.drawable.ic_jumps,
        ) {
            guidance.executionCues.forEachIndexed { index, cue ->
                JumpTimelineStepRow(
                    stepNumber = index + 1,
                    badgeColor = MaterialTheme.colorScheme.primaryContainer,
                    badgeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    showConnector = index < guidance.executionCues.lastIndex,
                ) {
                    Text(
                        text = stringResource(cue),
                        style = OpenJumpTypes.Body,
                    )
                }
            }
        }

        JumpGuideCard(
            titleRes = R.string.protocol_guide_camera,
            iconRes = R.drawable.ic_videocam,
        ) {
            Text(
                text = stringResource(guidance.cameraCue),
                style = OpenJumpTypes.Body,
            )
        }

        JumpGuideCard(
            titleRes = R.string.protocol_guide_limits,
            iconRes = R.drawable.ic_progress,
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                metricChips.forEach { metricRes ->
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = stringResource(metricRes),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_info),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(16.dp),
                )
                Text(
                    text = stringResource(guidance.limits),
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun markingStepsFor(
    protocolId: ProtocolId,
    dark: Boolean,
    markMovementStart: Boolean,
): List<JumpMarkingStep> = when (protocolId) {
    ProtocolId.CMJ,
    ProtocolId.ABALAKOV,
    ProtocolId.UNILATERAL,
    ProtocolId.ASYMMETRY -> buildList {
        if (markMovementStart) {
            add(
                JumpMarkingStep(
                    titleRes = R.string.event_movement_start,
                    hintRes = R.string.protocol_instruction_movement_start,
                    accent = JumpGuidePalette.startColor(dark),
                ),
            )
        }
        add(
            JumpMarkingStep(
                titleRes = R.string.event_takeoff,
                hintRes = R.string.protocol_instruction_takeoff,
                accent = JumpGuidePalette.takeoffColor(dark),
            ),
        )
        add(
            JumpMarkingStep(
                titleRes = R.string.event_landing,
                hintRes = R.string.protocol_instruction_landing,
                accent = JumpGuidePalette.landingColor(dark),
            ),
        )
    }

    ProtocolId.SJ -> listOf(
        JumpMarkingStep(
            titleRes = R.string.event_takeoff,
            hintRes = R.string.protocol_instruction_takeoff,
            accent = JumpGuidePalette.takeoffColor(dark),
        ),
        JumpMarkingStep(
            titleRes = R.string.event_landing,
            hintRes = R.string.protocol_instruction_landing,
            accent = JumpGuidePalette.landingColor(dark),
        ),
    )

    ProtocolId.DROP_JUMP -> listOf(
        JumpMarkingStep(
            titleRes = R.string.event_initial_contact,
            hintRes = R.string.protocol_instruction_initial_contact,
            accent = JumpGuidePalette.startColor(dark),
        ),
        JumpMarkingStep(
            titleRes = R.string.event_takeoff,
            hintRes = R.string.protocol_instruction_takeoff,
            accent = JumpGuidePalette.takeoffColor(dark),
        ),
        JumpMarkingStep(
            titleRes = R.string.event_landing,
            hintRes = R.string.protocol_instruction_landing,
            accent = JumpGuidePalette.landingColor(dark),
        ),
    )

    ProtocolId.HORIZONTAL -> listOf(
        JumpMarkingStep(
            titleRes = R.string.horizontal_reference,
            hintRes = R.string.protocol_instruction_horizontal_calibrate,
            accent = JumpGuidePalette.startColor(dark),
        ),
        JumpMarkingStep(
            titleRes = R.string.event_takeoff,
            hintRes = R.string.protocol_instruction_horizontal_start,
            accent = JumpGuidePalette.takeoffColor(dark),
        ),
        JumpMarkingStep(
            titleRes = R.string.event_landing,
            hintRes = R.string.protocol_instruction_horizontal_heel,
            accent = JumpGuidePalette.landingColor(dark),
        ),
    )

    ProtocolId.REPEATED_10_5 -> emptyList()
}

private fun metricChipsFor(protocolId: ProtocolId, markMovementStart: Boolean): List<Int> = when (protocolId) {
    ProtocolId.CMJ,
    ProtocolId.ABALAKOV,
    ProtocolId.UNILATERAL -> buildList {
        add(R.string.metric_height)
        add(R.string.metric_flight_time)
        add(R.string.metric_takeoff_velocity)
        if (markMovementStart) {
            add(R.string.metric_time_to_takeoff)
            add(R.string.metric_rsi_mod)
        }
    }

    ProtocolId.SJ -> listOf(
        R.string.metric_height,
        R.string.metric_flight_time,
        R.string.metric_takeoff_velocity,
    )

    ProtocolId.ASYMMETRY -> buildList {
        add(R.string.metric_asymmetry)
        add(R.string.metric_height)
        add(R.string.metric_flight_time)
        if (markMovementStart) {
            add(R.string.metric_rsi_mod)
        }
    }

    ProtocolId.DROP_JUMP -> listOf(
        R.string.metric_rsi,
        R.string.metric_height,
        R.string.metric_contact_time,
        R.string.metric_flight_time,
    )

    ProtocolId.HORIZONTAL -> listOf(
        R.string.metric_horizontal_distance,
        R.string.metric_relative_horizontal_distance,
    )

    ProtocolId.REPEATED_10_5 -> listOf(
        R.string.metric_best_five_rsi,
        R.string.metric_rsi,
        R.string.metric_contact_time,
        R.string.metric_flight_time,
    )
}

@Composable
private fun JumpProtocolHeroHeader(protocolId: ProtocolId) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Text(
                text = stringResource(protocolId.titleResource()),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        Text(
            text = stringResource(protocolId.descriptionResource()),
            style = OpenJumpTypes.Secondary,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun JumpGuideCard(
    @StringRes titleRes: Int,
    @DrawableRes iconRes: Int,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier.padding(Spacing.surface),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = stringResource(titleRes),
                    style = OpenJumpTypes.SectionTitle,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { heading() },
                )
            }
            content()
        }
    }
}

@Composable
private fun JumpTimelineStepRow(
    stepNumber: Int,
    badgeColor: Color,
    badgeContentColor: Color,
    showConnector: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxHeight(),
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(badgeColor),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "$stepNumber",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = badgeContentColor,
                )
            }
            if (showConnector) {
                Box(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .width(2.dp)
                        .weight(1f)
                        .background(badgeColor.copy(alpha = 0.28f)),
                )
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (showConnector) Spacing.sm else 0.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content,
        )
    }
}

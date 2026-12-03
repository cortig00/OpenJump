package com.openjump.app.ui.encoder

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.encoder.Guided1RmStage
import com.openjump.app.encoder.LiveGuided1RmStatus
import com.openjump.app.tracking.TrackingVisualStyle
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import kotlin.math.abs

private val GuidedChromeBg = Color.Black.copy(alpha = 0.80f)
private val GuidedGreen: Color get() = Color(TrackingVisualStyle.trackingArgb())
private val GuidedAmber: Color get() = Color(TrackingVisualStyle.uncertainArgb())

/**
 * Compact, live progressive 1RM ramp coach displayed in READY when Guided 1RM mode is active (Phase C).
 * Shows real-time load-velocity scatter + OLS regression line, recommended next load with 1-tap
 * apply, and completion badge once >=3 loads, >=0.20 m/s spread, and R² >= 0.90 are achieved.
 */
@Composable
internal fun LiveGuided1RmCard(
    status: LiveGuided1RmStatus,
    currentLoadKg: Double,
    onApplySuggestedLoad: (Double) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val borderColor = if (status.stage == Guided1RmStage.READY_PROFILE) GuidedGreen else GuidedAmber.copy(alpha = 0.8f)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = ShapeTokens.large,
        color = GuidedChromeBg,
        border = BorderStroke(1.2.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (status.stage == Guided1RmStage.READY_PROFILE && status.profile != null) {
                        val oneRmFmt = MeasurementFormatting.format(
                            status.profile.estimatedExternal1RmKg,
                            MeasurementQuantity.MASS_KG,
                            unitSystem,
                            locale,
                        )
                        stringResource(R.string.encoder_live_guided_1rm_ready, oneRmFmt)
                    } else {
                        stringResource(R.string.encoder_live_guided_1rm_step, status.points.size.coerceAtMost(3))
                    },
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = if (status.stage == Guided1RmStage.READY_PROFILE) GuidedGreen else Color.White,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.common_cancel),
                        tint = Color.White.copy(alpha = 0.75f),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            // Live mini LVP regression plot once >= 2 loads are logged today
            if (status.points.size >= 2 && status.profile != null) {
                val profile = status.profile
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                ) {
                    val padX = 10.dp.toPx()
                    val padY = 6.dp.toPx()
                    val drawW = (size.width - padX * 2f).coerceAtLeast(1f)
                    val drawH = (size.height - padY * 2f).coerceAtLeast(1f)

                    val minLoad = status.points.minOf { it.externalLoadKg }
                    val maxLoad = maxOf(
                        status.points.maxOf { it.externalLoadKg },
                        profile.estimatedExternal1RmKg,
                    )
                    val loadSpan = (maxLoad - minLoad).coerceAtLeast(10.0)
                    val maxV = (status.points.maxOf { it.bestMcvMps } * 1.10).coerceAtLeast(0.60)
                    val minV = 0.0

                    fun pt(load: Double, vel: Double): Offset = Offset(
                        x = padX + (((load - minLoad) / loadSpan).toFloat().coerceIn(0f, 1f)) * drawW,
                        y = padY + (1f - ((vel - minV) / (maxV - minV)).toFloat().coerceIn(0f, 1f)) * drawH,
                    )

                    // MVT dashed floor line
                    val mvtY = pt(minLoad, profile.mvtMps).y
                    drawLine(
                        color = GuidedAmber.copy(alpha = 0.55f),
                        start = Offset(padX, mvtY),
                        end = Offset(size.width - padX, mvtY),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f),
                    )

                    // OLS regression line from minLoad to estimated 1RM
                    val startP = pt(minLoad, profile.predictedVelocityAtExternalLoad(minLoad))
                    val endP = pt(profile.estimatedExternal1RmKg, profile.mvtMps)
                    drawLine(
                        color = GuidedGreen.copy(alpha = 0.85f),
                        start = startP,
                        end = endP,
                        strokeWidth = 2.dp.toPx(),
                    )

                    // Observed today load points
                    status.points.forEach { p ->
                        drawCircle(
                            color = Color.White,
                            radius = 4.dp.toPx(),
                            center = pt(p.externalLoadKg, p.bestMcvMps),
                        )
                    }
                    // Estimated 1RM endpoint marker
                    drawCircle(
                        color = GuidedGreen,
                        radius = 4.5.dp.toPx(),
                        center = endP,
                    )
                }

                profile.rSquared?.let { r2 ->
                    Text(
                        text = stringResource(
                            R.string.encoder_live_today_1rm_r2,
                            String.format(locale, "%.2f", r2),
                            status.points.size,
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = Color.White.copy(alpha = 0.72f),
                    )
                }
            }

            // Guidance text + 1-tap Apply Load button
            val suggested = status.suggestedNextLoadKg
            if (suggested != null) {
                val suggestedFmt = MeasurementFormatting.format(
                    suggested,
                    MeasurementQuantity.MASS_KG,
                    unitSystem,
                    locale,
                )
                val alreadyMatches = abs(currentLoadKg - suggested) < 0.25
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (status.stage == Guided1RmStage.NEED_FIRST_LOAD) {
                            stringResource(R.string.encoder_live_guided_1rm_first_hint)
                        } else {
                            stringResource(
                                R.string.encoder_live_guided_1rm_next_hint,
                                suggestedFmt,
                                status.recommendedRepsText,
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.weight(1f),
                    )
                    if (!alreadyMatches) {
                        Button(
                            onClick = { onApplySuggestedLoad(suggested) },
                            shape = ShapeTokens.full,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = GuidedAmber,
                                contentColor = Color.Black,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.heightIn(min = 34.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.encoder_live_guided_1rm_apply_load, suggestedFmt),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

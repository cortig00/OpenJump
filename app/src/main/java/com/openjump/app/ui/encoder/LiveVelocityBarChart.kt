package com.openjump.app.ui.encoder

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.encoder.LiveEncoderAlertConfig
import com.openjump.app.encoder.LiveEncoderRep
import com.openjump.app.tracking.TrackingVisualStyle
import kotlin.math.max

/**
 * Gym-distance readable live vertical bar chart per repetition (Feature #3).
 *
 * Displays up to the latest 12 reps as high-contrast bars with:
 * - Optional target VBT zone band (`minVelocityMps..targetMaxVelocityMps`) shaded in soft green.
 * - Dashed red cutoff line for `minVelocityMps` and/or dashed amber/red line for the dynamic
 *   velocity-loss cutoff (`bestMcv * (1 - maxVelocityLossPercent / 100)`).
 * - Per-bar color coding matching the live HUD (green normal, amber approaching limit, red limit).
 */
@Composable
internal fun LiveVelocityBarChart(
    reps: List<LiveEncoderRep>,
    bestMcvMps: Double?,
    alerts: LiveEncoderAlertConfig,
    modifier: Modifier = Modifier,
    height: Dp = 56.dp,
) {
    if (reps.isEmpty()) return
    val chartDescription = stringResource(R.string.encoder_live_chart_description)
    val visibleReps = reps.takeLast(12)
    val colorblind = com.openjump.app.ui.theme.OpenJumpTheme.colors.colorblindSafe
    val green = Color(TrackingVisualStyle.trackingArgb(colorblind))
    val amber = Color(TrackingVisualStyle.uncertainArgb(colorblind))
    val red = Color(TrackingVisualStyle.lostArgb(colorblind))

    val lossCutoffMps = if (bestMcvMps != null && alerts.maxVelocityLossPercent != null) {
        bestMcvMps * (1.0 - alerts.maxVelocityLossPercent / 100.0)
    } else null

    val maxScaleMps = max(
        visibleReps.maxOf { it.mcvMps },
        max(
            alerts.targetMaxVelocityMps ?: 0.0,
            max(alerts.minVelocityMps ?: 0.0, lossCutoffMps ?: 0.0),
        ),
    ).coerceAtLeast(0.40) * 1.12

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .semantics { contentDescription = chartDescription },
    ) {
        val w = size.width
        val h = size.height
        if (w <= 4f || h <= 4f) return@Canvas

        fun yForVel(v: Double): Float {
            val frac = (v / maxScaleMps).coerceIn(0.0, 1.0)
            return h - (frac.toFloat() * h)
        }

        // Target VBT zone shaded band (Feature #4)
        val zoneMin = alerts.minVelocityMps
        val zoneMax = alerts.targetMaxVelocityMps
        if (zoneMin != null && zoneMax != null && zoneMax > zoneMin) {
            val topY = yForVel(zoneMax)
            val botY = yForVel(zoneMin)
            drawRect(
                color = green.copy(alpha = 0.14f),
                topLeft = Offset(0f, topY),
                size = Size(w, (botY - topY).coerceAtLeast(1f)),
            )
        }

        // Baseline floor
        drawLine(
            color = Color.White.copy(alpha = 0.22f),
            start = Offset(0f, h - 1f),
            end = Offset(w, h - 1f),
            strokeWidth = 1.dp.toPx(),
        )

        // Vertical velocity bars
        val count = visibleReps.size
        val slotCount = max(count, 6)
        val gap = 5.dp.toPx()
        val barWidth = ((w - gap * (slotCount - 1)) / slotCount).coerceIn(8.dp.toPx(), 30.dp.toPx())
        val totalBarsWidth = count * barWidth + (count - 1) * gap
        val startX = ((w - totalBarsWidth) * 0.5f).coerceAtLeast(0f)
        val corner = CornerRadius(4.dp.toPx(), 4.dp.toPx())

        visibleReps.forEachIndexed { idx, rep ->
            val topY = yForVel(rep.mcvMps).coerceAtMost(h - 4.dp.toPx())
            val barH = (h - topY).coerceAtLeast(4.dp.toPx())
            val x = startX + idx * (barWidth + gap)
            val isLatest = idx == visibleReps.lastIndex
            val barColor = when {
                rep.alertKind.isTriggered -> red
                alerts.maxVelocityLossPercent != null &&
                    rep.velocityLossPercent >= alerts.maxVelocityLossPercent * 0.75 -> amber
                else -> green
            }
            drawRoundRect(
                color = barColor.copy(alpha = if (isLatest) 0.96f else 0.72f),
                topLeft = Offset(x, topY),
                size = Size(barWidth, barH),
                cornerRadius = corner,
            )
        }

        val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))

        // Dynamic velocity-loss cutoff dashed line
        if (lossCutoffMps != null && lossCutoffMps > 0.05) {
            val ly = yForVel(lossCutoffMps)
            drawLine(
                color = amber.copy(alpha = 0.85f),
                start = Offset(0f, ly),
                end = Offset(w, ly),
                strokeWidth = 1.4.dp.toPx(),
                pathEffect = dash,
            )
        }

        // Fixed minimum velocity cutoff dashed line
        if (zoneMin != null && zoneMin > 0.0) {
            val my = yForVel(zoneMin)
            drawLine(
                color = red.copy(alpha = 0.9f),
                start = Offset(0f, my),
                end = Offset(w, my),
                strokeWidth = 1.6.dp.toPx(),
                pathEffect = dash,
            )
        }
    }
}

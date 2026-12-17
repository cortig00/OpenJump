package com.openjump.app.ui.encoder

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.encoder.EncoderAnalysis
import com.openjump.app.encoder.LiveMovementPhase
import com.openjump.app.tracking.TrackingVisualStyle
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import kotlin.math.abs
import kotlin.math.max

/** One metric sample along a single repetition's barbell trajectory (Phase B). */
data class LiveBarPathPoint(
    val xMeters: Double,
    val yMeters: Double,
    val velocityYMps: Double,
    val phase: LiveMovementPhase,
)

/** Compact, render-ready X–Y bar path snapshot centered on rep start X = 0 (Phase B). */
data class LiveBarPathSnapshot(
    val points: List<LiveBarPathPoint>,
    /** Total horizontal peak-to-peak excursion across the repetition (meters). */
    val horizontalDriftMeters: Double,
    val maxPositiveXMeters: Double,
    val maxNegativeXMeters: Double,
)

/** Pure-JVM extractor & normalizer for barbell X–Y paths (Phase B). */
object LiveBarPathAnalyzer {

    /** Normalizes raw metric points around the first sample's X origin and computes drift metrics. */
    fun fromPoints(raw: List<LiveBarPathPoint>): LiveBarPathSnapshot? {
        if (raw.size < 3) return null
        val originX = raw.first().xMeters
        val originY = raw.first().yMeters
        var minX = 0.0
        var maxX = 0.0
        val normalized = raw.map { pt ->
            val rx = pt.xMeters - originX
            val ry = pt.yMeters - originY
            if (rx < minX) minX = rx
            if (rx > maxX) maxX = rx
            pt.copy(xMeters = rx, yMeters = ry)
        }
        return LiveBarPathSnapshot(
            points = normalized,
            horizontalDriftMeters = (maxX - minX).coerceAtLeast(0.0),
            maxPositiveXMeters = maxX.coerceAtLeast(0.0),
            maxNegativeXMeters = abs(minX.coerceAtMost(0.0)),
        )
    }

    /** Extracts the last valid repetition's X–Y trajectory from a canonical [EncoderAnalysis]. */
    fun fromAnalysis(analysis: EncoderAnalysis): LiveBarPathSnapshot? {
        val targetRep = analysis.validRepetitions.lastOrNull()
            ?: analysis.repetitions.lastOrNull()
            ?: return null
        val start = targetRep.startSample.coerceIn(0, analysis.samples.lastIndex)
        val end = targetRep.endSample.coerceIn(start, analysis.samples.lastIndex)
        val concStart = targetRep.concentricPhase.startSample
        val concEnd = targetRep.concentricPhase.endSample
        val raw = buildList {
            for (idx in start..end) {
                val sample = analysis.samples[idx]
                val pt = sample.smoothedMetricPoint ?: sample.rawMetricPoint ?: continue
                val phase = if (idx in concStart..concEnd) {
                    LiveMovementPhase.CONCENTRIC
                } else {
                    LiveMovementPhase.ECCENTRIC
                }
                add(
                    LiveBarPathPoint(
                        xMeters = pt.x,
                        yMeters = pt.y,
                        velocityYMps = sample.velocityYMps ?: 0.0,
                        phase = phase,
                    ),
                )
            }
        }
        return fromPoints(raw)
    }
}

private val BarPathEccentricColor: Color
    get() = Color(if (TrackingVisualStyle.colorblindSafe) TrackingVisualStyle.COLORBLIND_ECCENTRIC_ARGB else 0xFF38BDF8)
private val BarPathFastColor: Color get() = Color(TrackingVisualStyle.trackingArgb())
private val BarPathMidColor: Color get() = Color(TrackingVisualStyle.uncertainArgb())
private val BarPathSlowColor: Color get() = Color(TrackingVisualStyle.lostArgb())

/**
 * Clean barbell X–Y trajectory plot with vertical plumb line, eccentric descent in cyan,
 * concentric ascent velocity-graded (green -> amber -> red), and horizontal drift readout.
 */
@Composable
internal fun LiveBarPathCard(
    snapshot: LiveBarPathSnapshot,
    minVelocityCutoffMps: Double?,
    darkHudStyle: Boolean,
    height: Dp = 104.dp,
    modifier: Modifier = Modifier,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val driftCm = snapshot.horizontalDriftMeters * 100.0
    val driftFormatted = MeasurementFormatting.format(
        driftCm,
        MeasurementQuantity.SHORT_LENGTH_CM,
        unitSystem,
        locale,
    )
    val description = stringResource(R.string.encoder_live_bar_path_description)

    val containerColor = if (darkHudStyle) {
        Color.Black.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val borderColor = if (darkHudStyle) {
        Color.White.copy(alpha = 0.18f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    }
    val titleColor = if (darkHudStyle) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurface
    val subColor = if (darkHudStyle) Color.White.copy(alpha = 0.65f) else MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = description },
        shape = ShapeTokens.medium,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = Spacing.sm, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.encoder_live_bar_path_label),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = titleColor,
                )
                Text(
                    text = stringResource(R.string.encoder_live_bar_path_drift, driftFormatted),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = subColor,
                )
            }

            val dash = androidx.compose.runtime.remember {
                PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height),
            ) {
                val pts = snapshot.points
                if (pts.size < 2) return@Canvas

                var minY = Double.POSITIVE_INFINITY
                var maxY = Double.NEGATIVE_INFINITY
                var minX = Double.POSITIVE_INFINITY
                var maxX = Double.NEGATIVE_INFINITY
                var rawMaxConcV = Double.NEGATIVE_INFINITY
                for (i in pts.indices) {
                    val p = pts[i]
                    if (p.yMeters < minY) minY = p.yMeters
                    if (p.yMeters > maxY) maxY = p.yMeters
                    if (p.xMeters < minX) minX = p.xMeters
                    if (p.xMeters > maxX) maxX = p.xMeters
                    if (p.phase == LiveMovementPhase.CONCENTRIC && p.velocityYMps > rawMaxConcV) {
                        rawMaxConcV = p.velocityYMps
                    }
                }
                val ySpan = (maxY - minY).coerceAtLeast(0.12)
                val xHalfSpan = max(max(abs(minX), abs(maxX)), ySpan * 0.45).coerceAtLeast(0.08)

                val padX = 12.dp.toPx()
                val padY = 8.dp.toPx()
                val drawW = (size.width - padX * 2f).coerceAtLeast(1f)
                val drawH = (size.height - padY * 2f).coerceAtLeast(1f)

                // Keep true 1:1 metric aspect ratio so horizontal drift is never visually distorted.
                val scale = kotlin.math.min(drawW / (xHalfSpan * 2.0), drawH / ySpan).toFloat()
                val centerX = size.width / 2f
                val midY = (minY + maxY) / 2.0
                val centerY = size.height / 2f

                fun toOffset(xM: Double, yM: Double): Offset = Offset(
                    x = centerX + (xM * scale).toFloat(),
                    y = centerY - ((yM - midY) * scale).toFloat(),
                )

                // Vertical plumb line at X = 0
                drawLine(
                    color = if (darkHudStyle) Color.White.copy(alpha = 0.28f) else Color.Gray.copy(alpha = 0.4f),
                    start = Offset(centerX, padY),
                    end = Offset(centerX, size.height - padY),
                    strokeWidth = 1.2.dp.toPx(),
                    pathEffect = dash,
                )

                val maxConcV = if (rawMaxConcV.isFinite()) rawMaxConcV.coerceAtLeast(0.35) else 0.80

                val strokePx = if (darkHudStyle) 2.5.dp.toPx() else 3.dp.toPx()
                for (i in 1 until pts.size) {
                    val a = pts[i - 1]
                    val b = pts[i]
                    val segColor = when (b.phase) {
                        LiveMovementPhase.ECCENTRIC, LiveMovementPhase.IDLE -> BarPathEccentricColor.copy(alpha = 0.8f)
                        LiveMovementPhase.CONCENTRIC -> {
                            val v = b.velocityYMps.coerceAtLeast(0.0)
                            val slowLimit = minVelocityCutoffMps ?: (maxConcV * 0.40)
                            val midLimit = max(slowLimit * 1.35, maxConcV * 0.72)
                            when {
                                v < slowLimit -> BarPathSlowColor
                                v < midLimit -> BarPathMidColor
                                else -> BarPathFastColor
                            }
                        }
                    }
                    drawLine(
                        color = segColor,
                        start = toOffset(a.xMeters, a.yMeters),
                        end = toOffset(b.xMeters, b.yMeters),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round,
                    )
                }

                // Start & end markers
                val startOff = toOffset(pts.first().xMeters, pts.first().yMeters)
                val endOff = toOffset(pts.last().xMeters, pts.last().yMeters)
                drawCircle(color = BarPathEccentricColor, radius = 3.5.dp.toPx(), center = startOff)
                drawCircle(color = BarPathFastColor, radius = 4.dp.toPx(), center = endOff)
            }
        }
    }
}

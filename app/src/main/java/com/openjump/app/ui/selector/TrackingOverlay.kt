package com.openjump.app.ui.selector

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.encoder.PlateDetection
import com.openjump.app.measurement.PlanePerspectiveModel
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.tracking.TrackingFrameResult
import com.openjump.app.tracking.TrackingStatus
import com.openjump.app.tracking.TrackingVisualStyle

@Composable
fun TrackingOverlay(
    mapper: VideoCoordinateMapper,
    current: TrackingFrameResult?,
    recent: List<TrackingFrameResult>,
    trackingPhase: TrackingPhase,
    plateDetection: PlateDetection? = null,
    selectionEnabled: Boolean,
    onTargetSelected: (ImagePoint) -> Unit,
    modifier: Modifier = Modifier,
    trackedPerspective: PlanePerspectiveModel? = null,
    showStatusLabel: Boolean = true,
) {
    val status = current?.result?.sample?.status
    // Phase-aware: READY (and other non-IDLE phases) must read as the phase,
    // never as a stale sample status (READY says phase-ready, not SEGUIMIENTO).
    // COMPLETED is the only phase that yields to a live per-sample UNCERTAIN/
    // LOST so review keeps the current sample visible instead of hiding it
    // behind the whole-session COMPLETED status. No new logic or data.
    val statusLabel = stringResource(
        when (trackingPhase) {
            TrackingPhase.IDLE -> when (status) {
                TrackingStatus.TRACKING -> R.string.selector_tracking_status_tracking
                TrackingStatus.UNCERTAIN -> R.string.selector_tracking_status_uncertain
                TrackingStatus.LOST -> R.string.selector_tracking_status_lost
                // IDLE with no sample is not target-ready: describe the idle action
                // instead of claiming READY. READY stays the explicit phase text.
                null -> R.string.selector_tracking_idle
            }
            TrackingPhase.INITIALIZING -> R.string.selector_tracking_status_initializing
            TrackingPhase.READY -> R.string.selector_tracking_status_ready
            TrackingPhase.PROCESSING -> R.string.selector_tracking_status_processing
            TrackingPhase.COMPLETED -> when (status) {
                TrackingStatus.UNCERTAIN -> R.string.selector_tracking_status_uncertain
                TrackingStatus.LOST -> R.string.selector_tracking_status_lost
                else -> R.string.selector_tracking_status_completed
            }
            TrackingPhase.LOST -> R.string.selector_tracking_status_review
            TrackingPhase.ERROR -> R.string.selector_tracking_status_error
        },
    )
    val colorblind = com.openjump.app.ui.theme.OpenJumpTheme.colors.colorblindSafe
    val trackingGreen = Color(TrackingVisualStyle.trackingArgb(colorblind))
    val uncertainAmber = Color(TrackingVisualStyle.uncertainArgb(colorblind))
    val lostRed = Color(TrackingVisualStyle.lostArgb(colorblind))
    val neutralWhite = Color(TrackingVisualStyle.NEUTRAL_ARGB)
    // High-contrast video-overlay palette (independent of Light/Dark UI theme) so the
    // tracked plate, trajectory and status badge match the exported result video and stay
    // crisp over dark gym footage.
    val color = when (trackingPhase) {
        TrackingPhase.LOST, TrackingPhase.ERROR -> lostRed
        TrackingPhase.PROCESSING, TrackingPhase.COMPLETED -> when (status) {
            TrackingStatus.UNCERTAIN -> uncertainAmber
            TrackingStatus.LOST -> lostRed
            else -> trackingGreen
        }
        TrackingPhase.READY -> trackingGreen
        TrackingPhase.INITIALIZING -> neutralWhite
        TrackingPhase.IDLE -> when (status) {
            TrackingStatus.TRACKING -> trackingGreen
            TrackingStatus.UNCERTAIN -> uncertainAmber
            TrackingStatus.LOST -> lostRed
            null -> neutralWhite
        }
    }
    // Reference oval uses a clean neutral tone over video, separate from the active tracking color.
    val referenceColor = neutralWhite.copy(alpha = 0.72f)
    val latestMapper by rememberUpdatedState(mapper)
    val latestOnTargetSelected by rememberUpdatedState(onTargetSelected)
    // F010/F037: main overlay stays plain (phase only). The graphical trajectory
    // path below remains visible; raw visible-point counts live in the collapsed
    // technical details (TechnicalDetailsDisclosure), not in this semantics.
    Box(
        modifier = modifier
            .semantics {
                contentDescription = statusLabel
            }
            .pointerInput(selectionEnabled) {
                if (selectionEnabled) {
                    detectTapGestures { offset ->
                        latestMapper.viewToVideo(ImagePoint(offset.x.toDouble(), offset.y.toDouble()))
                            ?.let(latestOnTargetSelected)
                    }
                }
            },
    ) {
        val trailPath = remember { Path() }
        val trailHaloStroke = remember { Stroke(width = 5f, cap = StrokeCap.Round) }
        val trailMainStroke = remember { Stroke(width = 3f, cap = StrokeCap.Round) }
        val referenceOvalStroke = remember { Stroke(width = 4f) }
        val density = LocalDensity.current
        val ellipseHaloStroke = remember(density) { Stroke(width = with(density) { 4.dp.toPx() }) }
        val ellipseMainStroke = remember(density) { Stroke(width = with(density) { 2.dp.toPx() }) }
        val roiRectStroke = remember { Stroke(width = 5f) }
        val reticleHaloStroke = remember(density) { Stroke(width = with(density) { 3.dp.toPx() }) }
        val reticleMainStroke = remember(density) { Stroke(width = with(density) { 1.5.dp.toPx() }) }
        val mappedTrail = remember(recent, mapper) {
            val pts = ArrayList<Offset>(minOf(recent.size, 60))
            val start = (recent.size - 60).coerceAtLeast(0)
            for (i in start until recent.size) {
                recent[i].result.sample.point?.let { pts.add(mapper.videoToView(it).offset()) }
            }
            pts
        }
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val n = mappedTrail.size
            if (n >= 2) {
                trailPath.rewind()
                trailPath.moveTo(mappedTrail[0].x, mappedTrail[0].y)
                for (i in 1 until n) {
                    trailPath.lineTo(mappedTrail[i].x, mappedTrail[i].y)
                }
                drawPath(trailPath, Color.Black.copy(alpha = 0.45f), style = trailHaloStroke)
                drawPath(trailPath, color.copy(alpha = 0.78f), style = trailMainStroke)
            }
            for (i in 0 until n) {
                val frac = (i + 1).toFloat() / n.coerceAtLeast(1)
                drawCircle(color.copy(alpha = 0.18f + 0.42f * frac), radius = 2.5f, center = mappedTrail[i])
            }

            plateDetection?.let { plate ->
                val center = mapper.videoToView(plate.center).offset()
                val majorEdge = mapper.videoToView(
                    ImagePoint(
                        plate.center.x + kotlin.math.cos(plate.ellipseAngleRadians) * plate.ellipseMajorAxisPx / 2.0,
                        plate.center.y + kotlin.math.sin(plate.ellipseAngleRadians) * plate.ellipseMajorAxisPx / 2.0,
                    ),
                ).offset()
                val minorAngle = plate.ellipseAngleRadians + kotlin.math.PI / 2.0
                val minorEdge = mapper.videoToView(
                    ImagePoint(
                        plate.center.x + kotlin.math.cos(minorAngle) * plate.ellipseMinorAxisPx / 2.0,
                        plate.center.y + kotlin.math.sin(minorAngle) * plate.ellipseMinorAxisPx / 2.0,
                    ),
                ).offset()
                val majorRadius = (majorEdge - center).getDistance()
                val minorRadius = (minorEdge - center).getDistance()
                val angleDegrees = kotlin.math.atan2(
                    (majorEdge.y - center.y).toDouble(),
                    (majorEdge.x - center.x).toDouble(),
                ).toFloat() * 180f / kotlin.math.PI.toFloat()
                rotate(angleDegrees, center) {
                    // Reference stays visually separate from the ROI: neutral tone,
                    // while the followed zone uses the phase/status color below.
                    drawOval(
                        color = referenceColor,
                        topLeft = Offset(center.x - majorRadius, center.y - minorRadius),
                        size = Size(majorRadius * 2f, minorRadius * 2f),
                        style = referenceOvalStroke,
                    )
                }
            }

            val livePoint = current?.result?.sample?.point
            if (trackedPerspective != null && livePoint != null) {
                // Draw the real calibrated plate ellipse centered on the tracked barbell axle.
                val center = mapper.videoToView(livePoint).offset()
                val cosPhi = kotlin.math.cos(trackedPerspective.angleRadians)
                val sinPhi = kotlin.math.sin(trackedPerspective.angleRadians)
                val majorEdge = mapper.videoToView(
                    ImagePoint(
                        livePoint.x + cosPhi * trackedPerspective.semiMajorPx,
                        livePoint.y + sinPhi * trackedPerspective.semiMajorPx,
                    ),
                ).offset()
                val minorEdge = mapper.videoToView(
                    ImagePoint(
                        livePoint.x - sinPhi * trackedPerspective.semiMinorPx,
                        livePoint.y + cosPhi * trackedPerspective.semiMinorPx,
                    ),
                ).offset()
                val majorRadius = (majorEdge - center).getDistance()
                val minorRadius = (minorEdge - center).getDistance()
                val angleDegrees = kotlin.math.atan2(
                    (majorEdge.y - center.y).toDouble(),
                    (majorEdge.x - center.x).toDouble(),
                ).toFloat() * 180f / kotlin.math.PI.toFloat()
                rotate(angleDegrees, center) {
                    val topLeft = Offset(center.x - majorRadius, center.y - minorRadius)
                    val ovalSize = Size(majorRadius * 2f, minorRadius * 2f)
                    drawOval(Color.Black.copy(alpha = 0.65f), topLeft, ovalSize, style = ellipseHaloStroke)
                    drawOval(color, topLeft, ovalSize, style = ellipseMainStroke)
                }
            } else {
                // Non-plate ROI rectangle stays prominent for manual A–B / arbitrary zones.
                current?.result?.region?.let { region ->
                    val topLeft = mapper.videoToView(ImagePoint(region.left, region.top))
                    val bottomRight = mapper.videoToView(ImagePoint(region.right, region.bottom))
                    drawRect(
                        color = color,
                        topLeft = topLeft.offset(),
                        size = Size(
                            (bottomRight.x - topLeft.x).toFloat(),
                            (bottomRight.y - topLeft.y).toFloat(),
                        ),
                        style = roiRectStroke,
                    )
                }
            }
            // Micro-features subdued: diagnostic data retained in technical details.
            current?.result?.featurePoints?.forEach { feature ->
                drawCircle(color.copy(alpha = 0.30f), radius = 2f, center = mapper.videoToView(feature).offset())
            }
            livePoint?.let { point ->
                // Precision hollow center reticle so the actual barbell hub remains visible inside.
                val mapped = mapper.videoToView(point).offset()
                val ringRadius = 5.dp.toPx()
                val innerGap = 7.dp.toPx()
                val outerTick = 12.dp.toPx()
                val casing = 3.dp.toPx()
                val stroke = 1.5.dp.toPx()
                drawCircle(Color.Black.copy(alpha = 0.78f), radius = ringRadius, center = mapped, style = reticleHaloStroke)
                drawCircle(color, radius = ringRadius, center = mapped, style = reticleMainStroke)
                val haloColor = Color.Black.copy(alpha = 0.78f)
                drawLine(haloColor, Offset(mapped.x - outerTick, mapped.y), Offset(mapped.x - innerGap, mapped.y), strokeWidth = casing, cap = StrokeCap.Round)
                drawLine(Color.White, Offset(mapped.x - outerTick, mapped.y), Offset(mapped.x - innerGap, mapped.y), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(haloColor, Offset(mapped.x + innerGap, mapped.y), Offset(mapped.x + outerTick, mapped.y), strokeWidth = casing, cap = StrokeCap.Round)
                drawLine(Color.White, Offset(mapped.x + innerGap, mapped.y), Offset(mapped.x + outerTick, mapped.y), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(haloColor, Offset(mapped.x, mapped.y - outerTick), Offset(mapped.x, mapped.y - innerGap), strokeWidth = casing, cap = StrokeCap.Round)
                drawLine(Color.White, Offset(mapped.x, mapped.y - outerTick), Offset(mapped.x, mapped.y - innerGap), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(haloColor, Offset(mapped.x, mapped.y + innerGap), Offset(mapped.x, mapped.y + outerTick), strokeWidth = casing, cap = StrokeCap.Round)
                drawLine(Color.White, Offset(mapped.x, mapped.y + innerGap), Offset(mapped.x, mapped.y + outerTick), strokeWidth = stroke, cap = StrokeCap.Round)
            }
        }

        if (showStatusLabel && trackingPhase != TrackingPhase.IDLE) {
            Text(
                text = statusLabel,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                color = color,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

private fun ImagePoint.offset() = Offset(x.toFloat(), y.toFloat())

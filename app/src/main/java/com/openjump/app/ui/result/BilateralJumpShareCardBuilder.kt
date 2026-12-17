package com.openjump.app.ui.result

import android.content.Context
import android.content.res.Resources
import com.openjump.app.R
import com.openjump.app.protocol.BilateralAggregation
import com.openjump.app.protocol.MeasurementSide
import com.openjump.app.protocol.MetricKey
import com.openjump.app.settings.UnitProfile
import com.openjump.app.ui.Formatting
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.titleResource
import java.util.Locale

internal fun buildBilateralJumpShareCardData(
    model: BilateralResultUiModel,
    aggregation: BilateralAggregation,
    resources: Resources,
    locale: Locale,
    unitSystem: UnitProfile,
): JumpResultShareCardData {
    val summary = if (aggregation == BilateralAggregation.BEST) model.best else model.mean
    val firstAttempt = model.attempts.firstOrNull()
    val methodText = firstAttempt?.let { resources.getString(it.method.titleResource()) }.orEmpty()
    val aggText = resources.getString(
        if (aggregation == BilateralAggregation.BEST) R.string.bilateral_best else R.string.bilateral_mean,
    )
    val methodLabel = listOf(methodText, aggText).filter { it.isNotBlank() }.joinToString(" · ")

    val leftLabel = resources.getString(R.string.protocol_side_left)
    val rightLabel = resources.getString(R.string.protocol_side_right)
    val leftFormatted = MeasurementFormatting.format(summary.leftValue, MeasurementQuantity.SHORT_LENGTH_CM, unitSystem, locale)
    val rightFormatted = MeasurementFormatting.format(summary.rightValue, MeasurementQuantity.SHORT_LENGTH_CM, unitSystem, locale)
    val asymValue = MeasurementFormatting.format(summary.asymmetryPercent, MeasurementQuantity.PERCENT, unitSystem, locale)
    val asymSubtext = when (summary.higherSide) {
        MeasurementSide.LEFT -> resources.getString(R.string.share_studio_higher_side, leftLabel)
        MeasurementSide.RIGHT -> resources.getString(R.string.share_studio_higher_side, rightLabel)
        null -> resources.getString(R.string.share_studio_balanced)
    }

    val leftAttempts = model.attempts.filter { it.attempt.side == MeasurementSide.LEFT }
    val rightAttempts = model.attempts.filter { it.attempt.side == MeasurementSide.RIGHT }
    val bestLeft = leftAttempts.maxByOrNull { it.primaryMetric.value }
    val bestRight = rightAttempts.maxByOrNull { it.primaryMetric.value }
    val flightTitle = resources.getString(MetricKey.FLIGHT_TIME_MS.titleResource())
    val secondaryMetrics = buildList {
        bestLeft?.secondaryMetrics?.firstOrNull { it.key == MetricKey.FLIGHT_TIME_MS }?.let { flight ->
            add(
                JumpResultShareMetric(
                    label = "$leftLabel · $flightTitle",
                    value = ResultText.formatMetric(flight, locale, unitSystem),
                ),
            )
        }
        bestRight?.secondaryMetrics?.firstOrNull { it.key == MetricKey.FLIGHT_TIME_MS }?.let { flight ->
            add(
                JumpResultShareMetric(
                    label = "$rightLabel · $flightTitle",
                    value = ResultText.formatMetric(flight, locale, unitSystem),
                ),
            )
        }
    }

    val dateMs = model.dateTime ?: System.currentTimeMillis()
    return JumpResultShareCardData(
        protocolTitle = resources.getString(R.string.protocol_bilateral_title),
        methodLabel = methodLabel,
        primaryLabel = resources.getString(R.string.metric_asymmetry),
        primaryValue = asymValue,
        secondaryMetrics = secondaryMetrics,
        dateLabel = Formatting.dateTimeToText(dateMs, locale),
        athleteName = model.athleteName,
        footerLabel = resources.getString(R.string.result_share_footer),
        bilateral = ShareCardBilateralBlock(
            leftLabel = leftLabel,
            leftValue = leftFormatted,
            leftNumeric = summary.leftValue,
            rightLabel = rightLabel,
            rightValue = rightFormatted,
            rightNumeric = summary.rightValue,
            asymmetryLabel = resources.getString(R.string.metric_asymmetry),
            asymmetryValue = asymValue,
            asymmetrySubtext = asymSubtext,
            isWarning = summary.asymmetryPercent >= 10.0,
        ),
    )
}

internal suspend fun loadBilateralJumpSharePhotos(
    context: Context,
    model: BilateralResultUiModel,
    resources: Resources,
    locale: Locale,
    unitSystem: UnitProfile,
): List<ShareCardPhotoFrame> {
    suspend fun bestSideFrame(side: MeasurementSide, sideLabelRes: Int): ShareCardPhotoFrame? {
        val best = model.attempts
            .filter { it.attempt.side == side && !it.videoUri.isNullOrBlank() && it.events.isNotEmpty() }
            .maxByOrNull { it.primaryMetric.value }
            ?: return null
        val targetEvent = best.events.firstOrNull { it.type == com.openjump.app.protocol.EventType.TAKEOFF }
            ?: best.events.first()
        val heightText = ResultText.formatMetric(best.primaryMetric, locale, unitSystem)
        val badge = "${resources.getString(sideLabelRes)} · $heightText"
        val extracted = ShareCardFrameExtractor.extract(
            context = context,
            videoUriString = best.videoUri,
            requests = listOf(ShareCardFrameRequest(badge, targetEvent.ptsUs)),
        )
        return extracted.firstOrNull()?.copy(id = "bilateral-${side.name}")
    }

    return listOfNotNull(
        bestSideFrame(MeasurementSide.LEFT, R.string.protocol_side_left),
        bestSideFrame(MeasurementSide.RIGHT, R.string.protocol_side_right),
    )
}

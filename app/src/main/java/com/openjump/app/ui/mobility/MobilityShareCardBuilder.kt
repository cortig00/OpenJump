package com.openjump.app.ui.mobility

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import com.openjump.app.R
import com.openjump.app.data.mobility.MobilityEvaluation
import com.openjump.app.data.mobility.MobilityReading
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.settings.GuideAthleteModel
import com.openjump.app.ui.result.JumpResultShareCardData
import com.openjump.app.ui.result.JumpResultShareMetric
import com.openjump.app.ui.result.ShareCardBilateralBlock
import com.openjump.app.ui.result.ShareCardPhotoFrame
import com.openjump.app.ui.result.ShareCardSummaryRow
import java.util.Locale
import kotlin.math.abs

private fun MobilityReading.formatSideValue(
    value: Double?,
    resources: Resources,
    locale: Locale,
): String {
    if (value == null) return "—"
    val unit = resources.getString(mobilityUnitRes(test))
    val suffix = mobilityUnitSuffix(test, unit)
    val decimals = mobilityDisplayDecimals(test)
    return formatMobilityValue(value, locale, decimals) + suffix
}

internal fun buildMobilityShareCardData(
    evaluation: MobilityEvaluation,
    athleteName: String?,
    resources: Resources,
    locale: Locale,
): JumpResultShareCardData {
    val dateLabel = formatMobilityDate(evaluation.createdAt, locale)
        .ifBlank { resources.getString(R.string.mobility_date_unknown) }
    val footerLabel = resources.getString(R.string.result_share_footer)
    val leftHeader = resources.getString(R.string.mobility_field_left)
    val rightHeader = resources.getString(R.string.mobility_field_right)
    val compareLabel = resources.getString(R.string.mobility_side_difference)
    val methodBase = resources.getString(R.string.share_studio_mobility_method)

    val single = evaluation.readings.singleOrNull()
    if (single != null) {
        val testName = resources.getString(mobilityTestNameRes(single.test))
        val equipment = resources.getString(mobilityEquipmentRes(single.test))
        val unit = resources.getString(mobilityUnitRes(single.test))
        val suffix = mobilityUnitSuffix(single.test, unit)
        val decimals = mobilityDisplayDecimals(single.test)
        val leftFormatted = single.formatSideValue(single.left, resources, locale)
        val rightFormatted = single.formatSideValue(single.right, resources, locale)
        val delta = mobilityBilateralDelta(single.left, single.right, locale, decimals, suffix) ?: "—"
        val leftVal = single.left
        val rightVal = single.right
        val higherSideHint = if (leftVal != null && rightVal != null) {
            val diff = abs(leftVal - rightVal)
            val eps = if (decimals == 1) 0.05 else 0.5
            when {
                diff < eps -> resources.getString(R.string.share_studio_balanced)
                leftVal > rightVal -> resources.getString(R.string.share_studio_higher_side, leftHeader)
                else -> resources.getString(R.string.share_studio_higher_side, rightHeader)
            }
        } else {
            null
        }
        return JumpResultShareCardData(
            protocolTitle = testName,
            methodLabel = "$methodBase · $equipment",
            primaryLabel = when {
                rightVal == null -> leftHeader
                leftVal == null -> rightHeader
                else -> compareLabel
            },
            primaryValue = when {
                rightVal == null -> leftFormatted
                leftVal == null -> rightFormatted
                else -> delta
            },
            secondaryMetrics = evaluation.notes.takeIf { it.isNotBlank() }?.let { note ->
                listOf(JumpResultShareMetric(resources.getString(R.string.mobility_detail_notes), note))
            } ?: emptyList(),
            dateLabel = dateLabel,
            athleteName = athleteName,
            footerLabel = footerLabel,
            bilateral = if (leftVal == null || rightVal == null) null else ShareCardBilateralBlock(
                leftLabel = leftHeader,
                leftValue = leftFormatted,
                leftNumeric = single.left,
                rightLabel = rightHeader,
                rightValue = rightFormatted,
                rightNumeric = single.right,
                asymmetryLabel = compareLabel,
                asymmetryValue = delta,
                asymmetrySubtext = higherSideHint,
            ),
        )
    }

    val testsCountLabel = resources.getQuantityString(
        R.plurals.mobility_tests_count,
        evaluation.readings.size,
        evaluation.readings.size,
    )
    val rows = evaluation.readings.map { reading ->
        val title = resources.getString(mobilityTestNameRes(reading.test))
        val unit = resources.getString(mobilityUnitRes(reading.test))
        val suffix = mobilityUnitSuffix(reading.test, unit)
        val decimals = mobilityDisplayDecimals(reading.test)
        val leftText = reading.formatSideValue(reading.left, resources, locale)
        val rightText = reading.formatSideValue(reading.right, resources, locale)
        val delta = mobilityBilateralDelta(reading.left, reading.right, locale, decimals, suffix)
            ?.removePrefix("Δ ")
            ?: "—"
        ShareCardSummaryRow(
            title = title,
            leftValue = leftText,
            rightValue = rightText,
            deltaValue = delta,
        )
    }
    return JumpResultShareCardData(
        protocolTitle = resources.getString(R.string.share_studio_mobility_battery),
        methodLabel = "$testsCountLabel · $methodBase",
        primaryLabel = "",
        primaryValue = "",
        secondaryMetrics = emptyList(),
        dateLabel = dateLabel,
        athleteName = athleteName,
        footerLabel = footerLabel,
        summaryRows = rows,
        summaryLeftHeader = leftHeader,
        summaryRightHeader = rightHeader,
        summaryDeltaHeader = "Δ",
    )
}

internal fun renderMobilityShareIllustration(
    test: MobilityTest,
    lightTheme: Boolean,
    guideModel: GuideAthleteModel,
    label: String,
): ShareCardPhotoFrame {
    val width = 960
    val height = 528
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(if (lightTheme) 0xFFF6FCF9.toInt() else 0xFF142828.toInt())
    val sampleTimeMs = if (test == MobilityTest.ANKLE_LUNGE) 2800f else 3900f
    val illustration = MobilityIllustration(dark = !lightTheme, model = guideModel.resolve(test.name))
    illustration.draw(canvas, test, sampleTimeMs, width.toFloat(), height.toFloat())
    return ShareCardPhotoFrame(
        label = label,
        bitmap = bitmap,
        useFit = true,
        id = "mobility-${test.name}",
    )
}

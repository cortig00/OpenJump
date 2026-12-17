package com.openjump.app.ui.angles

import android.content.res.Resources
import com.openjump.app.R
import com.openjump.app.angles.AngleClinicalMath
import com.openjump.app.angles.AngleMarkers
import com.openjump.app.ui.Formatting
import com.openjump.app.ui.history.angleHistoryExerciseTitle
import com.openjump.app.ui.mobility.formatMobilityValue
import com.openjump.app.ui.result.JumpResultShareCardData
import com.openjump.app.ui.result.JumpResultShareMetric
import com.openjump.app.ui.result.ShareCardBilateralBlock
import com.openjump.app.ui.result.ShareCardPhotoFrame
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

private fun numberFormatOneDecimal(locale: Locale): NumberFormat =
    NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = 1
        maximumFractionDigits = 1
    }

internal fun AngleV2SavedDetailFrame.framePhotoId(): String = "frame-$frameId"

internal fun buildAngleV2ShareCardData(
    content: AngleV2SavedDetailContent,
    resources: Resources,
    locale: Locale,
    selectedPhotos: List<ShareCardPhotoFrame> = emptyList(),
): JumpResultShareCardData {
    val templateTitles = angleTemplateTitles(resources)
    val degreesFormat = resources.getString(R.string.angle_degrees_value)
    val numFormat = numberFormatOneDecimal(locale)
    val defaultPrefix = resources.getString(R.string.angle_default_name_prefix)
    val firstMarkName = content.frames.firstNotNullOfOrNull { frame -> frame.marks.firstOrNull()?.name }
    val exerciseTitle = angleHistoryExerciseTitle(firstMarkName, defaultPrefix)
    val protocolTitle = exerciseTitle ?: resources.getString(R.string.angle_chip_free_video)
    val methodLabel = resources.getString(R.string.share_studio_angle_method)
    val compareLabel = resources.getString(R.string.angle_ref_compare)
    val footerLabel = resources.getString(R.string.result_share_footer)
    val unitSuffix = resources.getString(R.string.mobility_unit_degrees)

    val summariesByFrameId = content.frames.associate { frame ->
        frame.frameId to frame.primaryClinicalSummary(templateTitles, numFormat, degreesFormat)
    }

    val measuredFrames = content.frames.filter { summariesByFrameId[it.frameId] != null }
    val frameByPhotoId = content.frames.associateBy { it.framePhotoId() }
    val selectedFrames = selectedPhotos.mapNotNull { frameByPhotoId[it.id] }
        .filter { summariesByFrameId[it.frameId] != null }
    val pairFrames = when {
        selectedFrames.size >= 2 -> selectedFrames.take(2)
        measuredFrames.size >= 2 -> measuredFrames.take(2)
        else -> emptyList()
    }

    val singleTarget = selectedFrames.singleOrNull() ?: measuredFrames.firstOrNull() ?: content.frames.firstOrNull()
    val singleSummary = singleTarget?.let { summariesByFrameId[it.frameId] }

    val bilateral = if (pairFrames.size >= 2) {
        val leftFrame = pairFrames[0]
        val rightFrame = pairFrames[1]
        val leftSummary = summariesByFrameId.getValue(leftFrame.frameId)!!
        val rightSummary = summariesByFrameId.getValue(rightFrame.frameId)!!
        val delta = abs(leftSummary.displayDegrees - rightSummary.displayDegrees)
        val deltaText = "${formatMobilityValue(delta, locale, 1)}$unitSuffix"
        val higherSideHint = when {
            delta < 0.05 -> resources.getString(R.string.share_studio_balanced)
            leftSummary.displayDegrees > rightSummary.displayDegrees ->
                resources.getString(R.string.share_studio_higher_side, leftSummary.markName)
            else ->
                resources.getString(R.string.share_studio_higher_side, rightSummary.markName)
        }
        ShareCardBilateralBlock(
            leftLabel = leftSummary.markName,
            leftValue = leftSummary.formatted,
            leftNumeric = leftSummary.displayDegrees,
            rightLabel = rightSummary.markName,
            rightValue = rightSummary.formatted,
            rightNumeric = rightSummary.displayDegrees,
            asymmetryLabel = compareLabel,
            asymmetryValue = "Δ $deltaText",
            asymmetrySubtext = higherSideHint,
        )
    } else {
        null
    }

    val secondaryMetrics = if (bilateral != null) {
        emptyList()
    } else {
        singleTarget?.marks.orEmpty()
            .drop(1)
            .mapNotNull { mark ->
                val raw = mark.degrees ?: return@mapNotNull null
                val template = resolveTemplateForMarkName(mark.name, templateTitles) ?: AnglePlacementTemplate.FREE
                val reading = AngleClinicalMath.evaluate(
                    AngleMarkers(mark.pointA, mark.pointB, mark.pointC),
                    raw,
                    template.readingFormula,
                )
                JumpResultShareMetric(
                    label = mark.name,
                    value = formatClinicalDegrees(reading, template.readingFormula, numFormat, degreesFormat),
                )
            }
            .take(4)
    }

    return JumpResultShareCardData(
        protocolTitle = protocolTitle,
        methodLabel = methodLabel,
        primaryLabel = singleSummary?.markName ?: protocolTitle,
        primaryValue = singleSummary?.formatted ?: "—",
        secondaryMetrics = secondaryMetrics,
        dateLabel = Formatting.dateTimeToText(content.createdAt, locale),
        athleteName = content.athleteName,
        footerLabel = footerLabel,
        bilateral = bilateral,
    )
}

internal suspend fun loadAngleV2SharePhotos(
    content: AngleV2SavedDetailContent,
    resources: Resources,
    locale: Locale,
    imageLoader: suspend (AngleV2SavedDetailFrame) -> AngleV2SavedImage,
): List<ShareCardPhotoFrame> {
    val templateTitles = angleTemplateTitles(resources)
    val degreesFormat = resources.getString(R.string.angle_degrees_value)
    val numFormat = numberFormatOneDecimal(locale)
    return content.frames.mapIndexedNotNull { index, frame ->
        val img = imageLoader(frame)
        val bitmap = (img as? AngleV2SavedImage.Available)?.bitmap ?: return@mapIndexedNotNull null
        val summary = frame.primaryClinicalSummary(templateTitles, numFormat, degreesFormat)
        val badge = if (summary != null) {
            val baseName = summary.markName.takeIf { it.isNotBlank() } ?: "#${index + 1}"
            "$baseName · ${summary.formatted}"
        } else {
            resources.getString(R.string.angle_saved_frame, frame.displayFrameNumber)
        }
        ShareCardPhotoFrame(
            label = badge,
            bitmap = bitmap,
            useFit = true,
            id = frame.framePhotoId(),
        )
    }
}

internal fun buildLegacyAngleShareCardData(
    content: AngleSavedDetailContent,
    athleteName: String?,
    resources: Resources,
    locale: Locale,
): JumpResultShareCardData {
    val templateTitles = angleTemplateTitles(resources)
    val degreesFormat = resources.getString(R.string.angle_degrees_value)
    val numFormat = numberFormatOneDecimal(locale)
    val defaultPrefix = resources.getString(R.string.angle_default_name_prefix)
    val exerciseTitle = angleHistoryExerciseTitle(content.marks.firstOrNull()?.name, defaultPrefix)
    val protocolTitle = exerciseTitle ?: resources.getString(R.string.angle_chip_free_video)
    val measuredMarks = content.marks.mapNotNull { mark ->
        val raw = mark.degrees ?: return@mapNotNull null
        val template = resolveTemplateForMarkName(mark.name, templateTitles) ?: AnglePlacementTemplate.FREE
        val reading = AngleClinicalMath.evaluate(
            AngleMarkers(mark.pointA, mark.pointB, mark.pointC),
            raw,
            template.readingFormula,
        )
        Triple(mark.name, formatClinicalDegrees(reading, template.readingFormula, numFormat, degreesFormat), reading.displayDegrees)
    }
    val bilateral = if (measuredMarks.size == 2) {
        val (lName, lFormatted, lDeg) = measuredMarks[0]
        val (rName, rFormatted, rDeg) = measuredMarks[1]
        val delta = abs(lDeg - rDeg)
        val unitSuffix = resources.getString(R.string.mobility_unit_degrees)
        ShareCardBilateralBlock(
            leftLabel = lName,
            leftValue = lFormatted,
            leftNumeric = lDeg,
            rightLabel = rName,
            rightValue = rFormatted,
            rightNumeric = rDeg,
            asymmetryLabel = resources.getString(R.string.angle_ref_compare),
            asymmetryValue = "Δ ${formatMobilityValue(delta, locale, 1)}$unitSuffix",
            asymmetrySubtext = null,
        )
    } else {
        null
    }
    val first = measuredMarks.firstOrNull()
    val secondary = if (bilateral == null) {
        measuredMarks.drop(1).take(4).map { JumpResultShareMetric(it.first, it.second) }
    } else {
        emptyList()
    }
    return JumpResultShareCardData(
        protocolTitle = protocolTitle,
        methodLabel = resources.getString(R.string.share_studio_angle_method),
        primaryLabel = first?.first ?: protocolTitle,
        primaryValue = first?.second ?: "—",
        secondaryMetrics = secondary,
        dateLabel = Formatting.dateTimeToText(content.createdAt, locale),
        athleteName = athleteName,
        footerLabel = resources.getString(R.string.result_share_footer),
        bilateral = bilateral,
    )
}

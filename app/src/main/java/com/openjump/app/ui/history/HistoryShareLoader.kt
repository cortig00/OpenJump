package com.openjump.app.ui.history

import android.content.Context
import android.content.res.Resources
import com.openjump.app.OpenJumpApp
import com.openjump.app.R
import com.openjump.app.encoder.EncoderMetricKey
import com.openjump.app.encoder.MetricValidity
import com.openjump.app.protocol.BilateralAggregation
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.settings.GuideAthleteModel
import com.openjump.app.settings.UnitProfile
import com.openjump.app.ui.Formatting
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.angles.AngleSavedDetailState
import com.openjump.app.ui.angles.AngleV2SavedDetailState
import com.openjump.app.ui.angles.angleSavedDetailState
import com.openjump.app.ui.angles.angleV2SavedDetailState
import com.openjump.app.ui.angles.buildAngleV2ShareCardData
import com.openjump.app.ui.angles.buildLegacyAngleShareCardData
import com.openjump.app.ui.angles.loadAngleV2SharePhotos
import com.openjump.app.ui.mobility.buildMobilityShareCardData
import com.openjump.app.ui.mobility.mobilityTestNameRes
import com.openjump.app.ui.mobility.renderMobilityShareIllustration
import com.openjump.app.ui.result.BilateralResultPresenter
import com.openjump.app.ui.result.jumpShareTitle
import com.openjump.app.ui.result.JumpResultShareCardData
import com.openjump.app.ui.result.JumpResultShareMetric
import com.openjump.app.ui.result.ResultPresenter
import com.openjump.app.ui.result.ResultText
import com.openjump.app.ui.result.ShareCardFrameRequest
import com.openjump.app.ui.result.ShareCardPhotoFrame
import com.openjump.app.ui.result.ShareCardRepetitionBar
import com.openjump.app.ui.result.buildBilateralJumpShareCardData
import com.openjump.app.ui.result.extractJumpEstimatedPowerMetrics
import com.openjump.app.ui.result.loadBilateralJumpSharePhotos
import com.openjump.app.ui.result.selectStoredJumpShareFrameRequests
import com.openjump.app.ui.titleResource
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class HistorySharePayload(
    val key: String,
    val cardData: JumpResultShareCardData,
    val chooserTitle: String,
    val videoUri: String? = null,
    val frameRequests: List<ShareCardFrameRequest> = emptyList(),
    val photoLoader: (suspend (Boolean) -> List<ShareCardPhotoFrame>)? = null,
    val reloadPhotoLoaderOnThemeChange: Boolean = false,
    val cardDataTransform: ((JumpResultShareCardData, List<ShareCardPhotoFrame>) -> JumpResultShareCardData)? = null,
)

internal suspend fun loadHistorySharePayload(
    context: Context,
    app: OpenJumpApp,
    item: MeasurementHistoryItem,
    resources: Resources,
    locale: Locale,
    unitSystem: UnitProfile,
    guideModel: GuideAthleteModel = GuideAthleteModel.MIXED,
): HistorySharePayload? = withContext(Dispatchers.IO) {
    when (item) {
        is MeasurementHistoryItem.Mobility -> {
            val singleReading = item.evaluation.readings.singleOrNull()
            HistorySharePayload(
                key = item.historyRowKey(),
                cardData = buildMobilityShareCardData(
                    item.evaluation, item.athleteName, resources, locale,
                ),
                chooserTitle = resources.getString(R.string.result_share_chooser_title),
                reloadPhotoLoaderOnThemeChange = singleReading != null,
                photoLoader = singleReading?.let { reading ->
                    { light ->
                        listOf(
                            renderMobilityShareIllustration(
                                test = reading.test,
                                lightTheme = light,
                                guideModel = guideModel,
                                label = resources.getString(mobilityTestNameRes(reading.test)),
                            ),
                        )
                    }
                },
            )
        }

        is MeasurementHistoryItem.Jump -> {
            val measurement = app.repository.measurementById(item.id) ?: return@withContext null
            val chooserTitle = resources.getString(R.string.result_share_chooser_title)
            if (measurement.protocolId == ProtocolId.ASYMMETRY) {
                val model = BilateralResultPresenter.presentStored(measurement)
                val cardData = buildBilateralJumpShareCardData(
                    model = model,
                    aggregation = BilateralAggregation.BEST,
                    resources = resources,
                    locale = locale,
                    unitSystem = unitSystem,
                )
                HistorySharePayload(
                    key = item.historyRowKey(),
                    cardData = cardData,
                    chooserTitle = chooserTitle,
                    photoLoader = {
                        loadBilateralJumpSharePhotos(context, model, resources, locale, unitSystem)
                    },
                )
            } else {
                val model = ResultPresenter.presentStored(measurement)
                val primaryAttempt = measurement.attempts.minByOrNull { it.ordinal }
                val estimatedPowerMetrics = extractJumpEstimatedPowerMetrics(
                    estimatedMetrics = model.estimatedMetrics,
                    peakPowerLabel = resources.getString(R.string.share_studio_est_peak_power_short),
                    relativePowerLabel = resources.getString(R.string.share_studio_est_rel_power_short),
                    locale = locale,
                    unitSystem = unitSystem,
                )
                val cardData = JumpResultShareCardData(
                    protocolTitle = jumpShareTitle(resources, model.protocolId, model.attempt.side),
                    methodLabel = resources.getString(model.method.titleResource()),
                    primaryLabel = resources.getString(model.primaryMetric.key.titleResource()),
                    primaryValue = ResultText.formatMetric(model.primaryMetric, locale, unitSystem),
                    secondaryMetrics = model.secondaryMetrics.map { metric ->
                        JumpResultShareMetric(
                            label = resources.getString(metric.key.titleResource()),
                            value = ResultText.formatMetric(metric, locale, unitSystem),
                        )
                    },
                    estimatedPowerMetrics = estimatedPowerMetrics,
                    estimatedPowerNote = if (estimatedPowerMetrics.isNotEmpty()) {
                        resources.getString(R.string.share_studio_est_sayers_note)
                    } else {
                        null
                    },
                    dateLabel = model.dateTime?.let { Formatting.dateTimeToText(it, locale) },
                    athleteName = measurement.athleteName,
                    footerLabel = resources.getString(R.string.result_share_footer),
                )
                val frameRequests = selectStoredJumpShareFrameRequests(primaryAttempt?.events.orEmpty()) { event ->
                    resources.getString(event.type.titleResource(short = true))
                }
                HistorySharePayload(
                    key = item.historyRowKey(),
                    cardData = cardData,
                    chooserTitle = chooserTitle,
                    videoUri = primaryAttempt?.videoUri,
                    frameRequests = frameRequests,
                )
            }
        }

        is MeasurementHistoryItem.Encoder -> {
            val session = app.encoderRepository.sessionById(item.id) ?: return@withContext null
            val analysis = session.analysis
            val exerciseTitle = resources.getString(analysis.setup.exercise.titleResource())
            val loadLabel = MeasurementFormatting.format(
                analysis.setup.loadKg,
                MeasurementQuantity.MASS_KG,
                unitSystem,
                locale,
            )
            val validReps = analysis.validRepetitions
            val repsLabel = resources.getQuantityString(
                R.plurals.history_valid_repetitions,
                validReps.size,
                validReps.size,
            )
            val methodLabel = resources.getString(R.string.history_encoder_context, loadLabel, repsLabel)
            val primaryValue = analysis.bestMcv?.let {
                MeasurementFormatting.format(it, MeasurementQuantity.SPEED_MPS, unitSystem, locale)
            } ?: resources.getString(R.string.common_value_unavailable)
            val peakVelocityLabel = resources.getString(R.string.encoder_metric_peak_velocity_short)
            val romLabel = resources.getString(R.string.encoder_metric_rom_short)
            val velocityLossLabel = resources.getString(EncoderMetricKey.VELOCITY_LOSS.titleResource())
            val concentricTimeLabel = resources.getString(R.string.encoder_metric_concentric_time)
            val secondaryMetrics = buildList {
                validReps.mapNotNull { it.metric(EncoderMetricKey.PEAK_VELOCITY)?.value }.maxOrNull()?.let { pv ->
                    add(
                        JumpResultShareMetric(
                            label = peakVelocityLabel,
                            value = MeasurementFormatting.format(pv, MeasurementQuantity.SPEED_MPS, unitSystem, locale),
                        ),
                    )
                }
                val vloss = validReps.lastOrNull()?.metric(EncoderMetricKey.VELOCITY_LOSS)
                if (vloss != null && vloss.validity != MetricValidity.INVALID && validReps.size >= 2) {
                    add(
                        JumpResultShareMetric(
                            label = velocityLossLabel,
                            value = String.format(locale, "%.1f %%", vloss.value),
                        ),
                    )
                }
                validReps.mapNotNull { it.metric(EncoderMetricKey.ROM)?.value }.average().takeIf { it.isFinite() }?.let { avgRom ->
                    add(
                        JumpResultShareMetric(
                            label = romLabel,
                            value = MeasurementFormatting.format(avgRom, MeasurementQuantity.DISPLACEMENT_M, unitSystem, locale),
                        ),
                    )
                }
                validReps.firstOrNull()?.metric(EncoderMetricKey.CONCENTRIC_TIME)?.value?.let { ct ->
                    add(
                        JumpResultShareMetric(
                            label = concentricTimeLabel,
                            value = String.format(locale, "%.2f s", ct),
                        ),
                    )
                }
            }
            val repBars = validReps.mapNotNull { rep ->
                val mcv = rep.metric(EncoderMetricKey.MCV)?.value ?: return@mapNotNull null
                val displayNum = MeasurementFormatting.toDisplay(mcv, MeasurementQuantity.SPEED_MPS, unitSystem)
                ShareCardRepetitionBar(
                    repNumber = rep.ordinal + 1,
                    value = displayNum,
                    displayValue = String.format(locale, "%.2f", displayNum),
                )
            }
            val cardData = JumpResultShareCardData(
                protocolTitle = exerciseTitle,
                methodLabel = methodLabel,
                primaryLabel = resources.getString(R.string.encoder_metric_mcv),
                primaryValue = primaryValue,
                secondaryMetrics = secondaryMetrics,
                dateLabel = Formatting.dateTimeToText(session.dateTime, locale),
                athleteName = session.athleteName,
                footerLabel = resources.getString(R.string.result_share_footer),
                repetitionChartTitle = resources.getString(R.string.share_studio_rep_chart_title, unitSystem.speed.id),
                repetitionBars = repBars,
                repetitionChartLegendBest = resources.getString(R.string.share_studio_chart_legend_best),
                repetitionChartLegendFatigue = resources.getString(R.string.share_studio_chart_legend_fatigue, 25),
            )
            HistorySharePayload(
                key = item.historyRowKey(),
                cardData = cardData,
                chooserTitle = resources.getString(R.string.result_share_chooser_title),
            )
        }

        is MeasurementHistoryItem.Angle -> when (item.entry.source) {
            AngleHistorySource.MULTI_FRAME -> {
                val aggregate = app.database.angleAnalysisV2Dao().aggregateByRootId(item.entry.id)
                val loaded = angleV2SavedDetailState(aggregate) as? AngleV2SavedDetailState.Loaded
                    ?: return@withContext null
                val athleteName = loaded.content.athleteId?.let { id ->
                    app.athleteRepository.byId(id)?.displayName
                } ?: item.entry.athleteName
                val content = loaded.content.copy(athleteName = athleteName)
                val cardData = buildAngleV2ShareCardData(content, resources, locale)
                HistorySharePayload(
                    key = item.historyRowKey(),
                    cardData = cardData,
                    chooserTitle = resources.getString(R.string.result_share_dialog_title),
                    photoLoader = {
                        withContext(Dispatchers.IO) {
                            loadAngleV2SharePhotos(content, resources, locale) { frame ->
                                com.openjump.app.ui.angles.angleV2SavedImage(
                                    app.readVerifiedAngleImageBytes(frame.imageKey, frame.integrity),
                                    frame,
                                )
                            }
                        }
                    },
                    cardDataTransform = { _, selectedPhotos ->
                        buildAngleV2ShareCardData(content, resources, locale, selectedPhotos)
                    },
                )
            }

            AngleHistorySource.LEGACY -> {
                val snapshot = app.angleRepository.snapshot(item.entry.id)
                val loaded = angleSavedDetailState(snapshot) as? AngleSavedDetailState.Loaded
                    ?: return@withContext null
                val athleteName = loaded.content.athleteId?.let { id ->
                    app.athleteRepository.byId(id)?.displayName
                } ?: item.entry.athleteName
                val cardData = buildLegacyAngleShareCardData(loaded.content, athleteName, resources, locale)
                val frameRequests = if (!loaded.content.videoUri.isNullOrBlank()) {
                    listOf(
                        ShareCardFrameRequest(
                            label = resources.getString(
                                R.string.angle_saved_frame,
                                loaded.content.frameIndex + 1,
                            ),
                            ptsUs = loaded.content.sourcePtsUs,
                        ),
                    )
                } else {
                    emptyList()
                }
                HistorySharePayload(
                    key = item.historyRowKey(),
                    cardData = cardData,
                    chooserTitle = resources.getString(R.string.result_share_dialog_title),
                    videoUri = loaded.content.videoUri,
                    frameRequests = frameRequests,
                )
            }
        }
    }
}

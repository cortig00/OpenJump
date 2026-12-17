package com.openjump.app.encoder

import com.openjump.app.measurement.MetricCalibration
import com.openjump.app.tracking.TrackingFrameResult
import com.openjump.app.tracking.TrackingStatus
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

object EncoderAnalyzer {
    private const val MAX_BRIDGED_GAP_US = 72_000L
    private const val MAX_BRIDGED_TURNAROUND_GAP_US = 45_000L
    private const val MAX_BRIDGED_MISSING_FRACTION = 0.12
    private const val TURNAROUND_UNCERTAIN_RESIDUAL_M = 0.005
    /**
     * Removes one detected repetition from an active analysis without touching the source samples.
     * Quality and set metrics are derived again because removing a repetition can change the ROM
     * baseline and the velocity-loss reference.
     */
    fun removeRepetition(analysis: EncoderAnalysis, ordinal: Int): EncoderAnalysis {
        require(analysis.repetitions.any { it.ordinal == ordinal }) {
            "No existe la repetición $ordinal."
        }
        val retained = analysis.repetitions
            .filterNot { it.ordinal == ordinal }
            .mapIndexed { index, repetition ->
                val reasons = repetition.reasons - QualityReason.ROM_OUTLIER
                repetition.copy(
                    ordinal = index,
                    quality = if (repetition.quality == RepetitionQuality.UNCERTAIN && reasons.isEmpty()) {
                        RepetitionQuality.VALID
                    } else {
                        repetition.quality
                    },
                    reasons = reasons,
                    metrics = repetition.metrics.filterNot { it.key == EncoderMetricKey.VELOCITY_LOSS },
                )
            }
        val recalculated = applyRomQuality(retained, analysis.config)
        val withVelocityLoss = applyVelocityLoss(recalculated)
        return analysis.copy(
            repetitions = withVelocityLoss,
            warnings = EncoderAnalysisWarnings.derive(analysis.timingDecision, analysis.samples, withVelocityLoss),
        )
    }

    fun analyze(
        setup: EncoderSetup,
        timingDecision: VideoTimingDecision,
        calibration: MetricCalibration,
        tracking: List<TrackingFrameResult>,
        config: EncoderAnalysisConfig = EncoderAnalysisConfig(),
        /**
         * Consecutive unmeasured frames (~1–2 drops at 60 fps) that are treated as recovered
         * instead of invalidating the repetition. Defaults to 0 so offline video analysis keeps
         * treating every missing frame as a real tracking loss; live capture opts in with the
         * same bounded budget its online state machine uses.
         */
        maximumBridgedMissingFrames: Int = 0,
    ): EncoderAnalysis {
        require(maximumBridgedMissingFrames in 0..8)
        require(tracking.isNotEmpty()) { "El tracking no contiene muestras." }
        val ordered = tracking.sortedBy { it.frameIndex }
        val pts = ordered.map { it.result.sample.timestampUs }
        val timeline = PhysicalTimeline.resolve(pts, timingDecision)
        val origin = ordered.firstNotNullOfOrNull { it.result.sample.point }
            ?: throw IllegalArgumentException("El tracking no contiene posiciones válidas.")
        val rawMetric = ordered.map { frame ->
            frame.result.sample.point?.let { MetricCalibrator.transform(it, origin, calibration) }
        }
        val window = LocalPolynomialKinematics.windowForFps(timeline.effectiveFps)
        val medianDelta = timeline.medianDeltaUs
        var block = 0
        val validOrdinals = mutableListOf<Int>()
        val observations = mutableListOf<LocalPolynomialKinematics.Observation>()
        ordered.indices.forEach { ordinal ->
            val time = timeline.timesUs[ordinal]
            val point = rawMetric[ordinal]
            if (ordinal > 0 && medianDelta != null) {
                val gap = timeline.gapsBeforeUs[ordinal]
                // Live capture bridges a bounded number of unmeasured/undelivered frames; the default
                // offline path keeps the original strict comparison untouched.
                val splitsBlock = if (maximumBridgedMissingFrames == 0) {
                    gap != null && gap * 2L > 3L * medianDelta
                } else {
                    gap != null && impliedMissingFrames(gap, medianDelta) > maximumBridgedMissingFrames
                }
                if (splitsBlock) block += 1
            }
            if (time != null && point != null) {
                validOrdinals += ordinal
                observations += LocalPolynomialKinematics.Observation(
                    timeUs = time,
                    point = point,
                    confidence = ordered[ordinal].result.sample.confidence,
                    block = block,
                )
            }
        }
        val estimates = LocalPolynomialKinematics.estimateAll(observations, window)
        val estimateByOrdinal = validOrdinals.zip(estimates).toMap()
        val samples = ordered.mapIndexed { ordinal, frame ->
            val trackingSample = frame.result.sample
            val estimate = estimateByOrdinal[ordinal]
            EncoderSample(
                ordinal = ordinal,
                frameIndex = frame.frameIndex,
                sourcePtsUs = trackingSample.timestampUs,
                physicalTimeUs = timeline.timesUs[ordinal],
                rawPixelPoint = trackingSample.point,
                rawMetricPoint = rawMetric[ordinal],
                smoothedMetricPoint = estimate?.point,
                velocityXMps = estimate?.velocityX,
                velocityYMps = estimate?.velocityY,
                confidence = trackingSample.confidence,
                trackingStatus = trackingSample.status,
                observationKind = if (trackingSample.point == null) ObservationKind.MISSING else ObservationKind.MEASURED,
                fitResidualM = estimate?.residualM,
                gapBeforeUs = timeline.gapsBeforeUs[ordinal],
            )
        }
        if (!timingDecision.isReliable) {
            return EncoderAnalysis(
                setup = setup,
                timingDecision = timingDecision,
                calibration = calibration,
                samples = samples,
                repetitions = emptyList(),
                effectiveFps = null,
                smoothingWindowSamples = 0,
                velocityEnterMps = null,
                velocityExitMps = null,
                warnings = EncoderAnalysisWarnings.derive(timingDecision, samples, emptyList()),
                config = config,
            )
        }

        val segmentation = RepetitionSegmenter.segment(setup.exercise, samples, config)
        val unrecoveredMissing = if (maximumBridgedMissingFrames == 0) {
            emptySet()
        } else {
            unrecoveredMissingOrdinals(samples, maximumBridgedMissingFrames, timeline.medianDeltaUs)
        }
        var repetitions = segmentation.repetitions.mapIndexed { index, (eccentric, concentric) ->
            buildRepetition(
                index,
                setup.exercise,
                eccentric,
                concentric,
                samples,
                timeline.medianDeltaUs,
                timeline.effectiveFps,
                config,
                unrecoveredMissing,
                maximumBridgedMissingFrames,
            )
        }
        repetitions = applyRomQuality(repetitions, config)
        repetitions = applyVelocityLoss(repetitions)
        val warnings = EncoderAnalysisWarnings.derive(timingDecision, samples, repetitions)
        return EncoderAnalysis(
            setup = setup,
            timingDecision = timingDecision,
            calibration = calibration,
            samples = samples,
            repetitions = repetitions,
            effectiveFps = timeline.effectiveFps,
            smoothingWindowSamples = window,
            velocityEnterMps = segmentation.velocityEnterMps,
            velocityExitMps = segmentation.velocityExitMps,
            warnings = warnings,
            config = config,
        )
    }

    private fun buildRepetition(
        ordinal: Int,
        exercise: EncoderExercise,
        eccentric: MovementPhase,
        concentric: MovementPhase,
        samples: List<EncoderSample>,
        medianDeltaUs: Long?,
        knownEffectiveFps: Double?,
        config: EncoderAnalysisConfig,
        unrecoveredMissing: Set<Int>,
        maximumBridgedMissingFrames: Int,
    ): EncoderRepetition {
        val start = min(eccentric.startSample, concentric.startSample)
        val end = max(eccentric.endSample, concentric.endSample)
        val reasons = linkedSetOf<QualityReason>()
        val slice = samples.subList(start, end + 1)
        val concentricSlice = samples.subList(concentric.startSample, concentric.endSample + 1)
        val eccentricSlice = samples.subList(eccentric.startSample, eccentric.endSample + 1)
        // Eccentric-first lifts (Bench Press, Squat) keep the full-rep quality audit unchanged.
        // Concentric-first lifts (Deadlift, Pull-up) complete the effort phase before the descent,
        // so a fast bar drop or bounce during descent must not invalidate a clean concentric pull.
        val qualitySlice = if (exercise.eccentricFirst) slice else concentricSlice
        val qualityEnd = if (exercise.eccentricFirst) end else concentric.endSample
        // A bounded, recovered hole inside the rep is bridged (the polynomial fit spans it); an
        // unrecovered loss, a sustained timestamp hole, or the legacy offline path keeps the
        // original severe TRACKING_LOST treatment.
        val sustainedUndeliveredGap = maximumBridgedMissingFrames > 0 && medianDeltaUs != null &&
            (1..qualitySlice.lastIndex).any { index ->
                // Gaps strictly inside the rep: a hole that ends right before the rep starts does not
                // break the continuity of the samples this repetition is measured from.
                val gap = qualitySlice[index].gapBeforeUs ?: return@any false
                impliedMissingFrames(gap, medianDeltaUs) > maximumBridgedMissingFrames
            }
        val trackingLost = if (maximumBridgedMissingFrames == 0) {
            qualitySlice.any { it.trackingStatus == TrackingStatus.LOST || it.rawMetricPoint == null } ||
                (exercise.eccentricFirst && samples.getOrNull(qualityEnd + 1)?.trackingStatus == TrackingStatus.LOST)
        } else {
            qualitySlice.any { it.ordinal in unrecoveredMissing } ||
                (exercise.eccentricFirst && samples.getOrNull(qualityEnd + 1)?.let { it.ordinal in unrecoveredMissing } == true) ||
                sustainedUndeliveredGap
        }
        val eccentricTrackingLost = !exercise.eccentricFirst && if (maximumBridgedMissingFrames == 0) {
            eccentricSlice.any { it.trackingStatus == TrackingStatus.LOST || it.rawMetricPoint == null }
        } else {
            eccentricSlice.any { it.ordinal in unrecoveredMissing }
        }
        if (trackingLost) reasons += QualityReason.TRACKING_LOST
        val severeGap = medianDeltaUs?.let { median -> max(3L * median, 100_000L) }
        val moderateGap = medianDeltaUs?.let { (it * 3L) / 2L }
        val transitionStart = max(eccentric.startSample, concentric.startSample)
        val transitionEnd = min(eccentric.endSample, concentric.endSample)
        var bridgedExplicitInRep = 0
        var bridgedUndeliveredInRep = 0
        qualitySlice.forEachIndexed { sliceIndex, sample ->
            if (maximumBridgedMissingFrames > 0 &&
                (sample.trackingStatus == TrackingStatus.LOST || sample.rawMetricPoint == null) &&
                sample.ordinal !in unrecoveredMissing
            ) {
                bridgedExplicitInRep += 1
            }
            val gap = sample.gapBeforeUs ?: return@forEachIndexed
            val isTurnaround = exercise.eccentricFirst && sample.ordinal in (transitionEnd - 1)..(transitionStart + 1)
            // The default offline path keeps the original loop untouched (no extra work per sample).
            if (maximumBridgedMissingFrames > 0 && medianDeltaUs != null) {
                val impliedMissing = impliedMissingFrames(gap, medianDeltaUs)
                if (sliceIndex > 0 && impliedMissing > 0) {
                    bridgedUndeliveredInRep += impliedMissing
                }
                val withinMidPhaseBudget =
                    impliedMissing <= maximumBridgedMissingFrames && gap <= MAX_BRIDGED_GAP_US
                val withinTurnaroundBudget =
                    impliedMissing <= min(1, maximumBridgedMissingFrames) && gap <= MAX_BRIDGED_TURNAROUND_GAP_US
                if (if (isTurnaround) withinTurnaroundBudget else withinMidPhaseBudget) {
                    return@forEachIndexed
                }
                // A 2-frame turnaround drop (~50 ms at 60 fps) or 1-frame turnaround drop at 30 fps
                // (~67 ms) stays within the mid-phase budget: downgrade to UNCERTAIN (PTS_GAP)
                // rather than INVALID, reserving TURNAROUND_GAP for larger cuts.
                if (isTurnaround && withinMidPhaseBudget) {
                    reasons += QualityReason.PTS_GAP
                    return@forEachIndexed
                }
            }
            if (severeGap != null && gap > severeGap) reasons += QualityReason.PTS_GAP
            else if (moderateGap != null && gap > moderateGap) reasons += QualityReason.PTS_GAP
            if (isTurnaround && moderateGap != null && gap > moderateGap) {
                reasons += QualityReason.TURNAROUND_GAP
            }
        }
        val totalBridgedMissing = bridgedExplicitInRep + bridgedUndeliveredInRep
        if (maximumBridgedMissingFrames > 0 && totalBridgedMissing > 0) {
            val totalExpectedFrames = qualitySlice.size + bridgedUndeliveredInRep
            if (totalBridgedMissing.toDouble() / totalExpectedFrames > MAX_BRIDGED_MISSING_FRACTION) {
                reasons += QualityReason.PTS_GAP
            }
        }
        val uncertainFraction = qualitySlice.count { it.trackingStatus == TrackingStatus.UNCERTAIN }.toDouble() / qualitySlice.size
        val turnaroundUncertainSamples = if (exercise.eccentricFirst) {
            qualitySlice.filter {
                it.trackingStatus == TrackingStatus.UNCERTAIN &&
                    abs(it.ordinal - transitionStart) <= 1
            }
        } else {
            emptyList()
        }
        // Require either sustained turnaround uncertainty (>= 2 frames) or a single frame that
        // actually deviates from the fitted trajectory (> 5 mm) or has low confidence; a lone
        // 1-frame flicker whose position stays tightly on the curve does not degrade the rep.
        val meaningfulTurnaroundUncertainty = turnaroundUncertainSamples.size >= 2 ||
            turnaroundUncertainSamples.any { sample ->
                val residual = sample.fitResidualM
                residual == null ||
                    residual > TURNAROUND_UNCERTAIN_RESIDUAL_M ||
                    sample.confidence < config.minimumMedianConfidence
            }
        if (uncertainFraction > config.maximumUncertainFraction || meaningfulTurnaroundUncertainty) {
            reasons += QualityReason.UNCERTAIN_TRACKING
        }
        if (median(qualitySlice.map { it.confidence }) < config.minimumMedianConfidence) reasons += QualityReason.LOW_CONFIDENCE
        val residuals = qualitySlice.mapNotNull { it.fitResidualM }
        if (residuals.isNotEmpty()) {
            val threshold = max(0.01, 6.0 * median(residuals))
            if (residuals.any { it > threshold }) reasons += QualityReason.DISCONTINUITY
        }
        val severe = QualityReason.TRACKING_LOST in reasons || QualityReason.TURNAROUND_GAP in reasons ||
            (severeGap != null && qualitySlice.any { (it.gapBeforeUs ?: 0L) > severeGap })
        val quality = when {
            severe -> RepetitionQuality.INVALID
            reasons.isNotEmpty() -> RepetitionQuality.UNCERTAIN
            else -> RepetitionQuality.VALID
        }
        val metricValidity = if (quality == RepetitionQuality.INVALID) MetricValidity.INVALID else MetricValidity.VALID
        val eccentricMetricValidity = if (eccentricTrackingLost) MetricValidity.INVALID else metricValidity
        val eccentricReason = if (eccentricTrackingLost) QualityReason.TRACKING_LOST else reasons.firstOrNull()
        val reason = reasons.firstOrNull()
        val concentricTime = durationSeconds(concentric, samples)
        val eccentricTime = durationSeconds(eccentric, samples)
        val concentricStart = samples[concentric.startSample].verticalPositionM
        val concentricEnd = samples[concentric.endSample].verticalPositionM
        val eccentricStart = samples[eccentric.startSample].verticalPositionM
        val eccentricEnd = samples[eccentric.endSample].verticalPositionM
        val mcv = if (concentricTime > 0.0 && concentricStart != null && concentricEnd != null) {
            ((concentricEnd - concentricStart) / concentricTime).takeIf { it.isFinite() && it > 0.0 }
        } else null
        val mev = if (eccentricTime > 0.0 && eccentricStart != null && eccentricEnd != null) {
            (eccentricEnd - eccentricStart) / eccentricTime
        } else null
        val positions = (if (exercise.eccentricFirst) slice else concentricSlice).mapNotNull { it.verticalPositionM }
            .ifEmpty { slice.mapNotNull { it.verticalPositionM } }
        val rom = if (positions.isNotEmpty()) positions.max() - positions.min() else null
        val peak = samples.subList(concentric.startSample, concentric.endSample + 1)
            .mapNotNull { it.verticalVelocityMps }.maxOrNull()
        val fps = knownEffectiveFps ?: effectiveFps(samples)
        val peakValidity = when {
            quality == RepetitionQuality.INVALID || peak == null -> MetricValidity.INVALID
            fps != null && fps >= 119.5 -> MetricValidity.VALID
            fps != null && fps >= 59.5 -> MetricValidity.LOW_CONFIDENCE
            else -> MetricValidity.INVALID
        }
        val firstPhase = if (eccentric.startSample < concentric.startSample) eccentric else concentric
        val secondPhase = if (firstPhase === eccentric) concentric else eccentric
        val pauseSeconds = pauseSeconds(firstPhase, secondPhase, samples, medianDeltaUs)
        val metrics = buildList {
            add(metric(EncoderMetricKey.MCV, mcv, EncoderMetricUnit.METER_PER_SECOND, metricValidity, reason))
            add(metric(
                EncoderMetricKey.PEAK_VELOCITY,
                if (peakValidity == MetricValidity.INVALID) null else peak,
                EncoderMetricUnit.METER_PER_SECOND,
                peakValidity,
                if (peakValidity == MetricValidity.INVALID) {
                    reason ?: QualityReason.INSUFFICIENT_SAMPLING_RATE
                } else null,
            ))
            add(metric(EncoderMetricKey.ROM, rom, EncoderMetricUnit.METER, if (rom == null) MetricValidity.INVALID else metricValidity, reason))
            add(metric(EncoderMetricKey.CONCENTRIC_TIME, concentricTime.takeIf { it > 0.0 }, EncoderMetricUnit.SECOND, metricValidity, reason))
            add(metric(EncoderMetricKey.ECCENTRIC_TIME, eccentricTime.takeIf { it > 0.0 }, EncoderMetricUnit.SECOND, eccentricMetricValidity, eccentricReason))
            add(metric(EncoderMetricKey.MEAN_ECCENTRIC_VELOCITY, mev, EncoderMetricUnit.METER_PER_SECOND, eccentricMetricValidity, eccentricReason))
            if (pauseSeconds * 1_000_000.0 >= config.pauseDurationUs) {
                add(metric(EncoderMetricKey.PAUSE_TIME, pauseSeconds, EncoderMetricUnit.SECOND, metricValidity, reason))
            }
        }
        return EncoderRepetition(
            ordinal = ordinal,
            startSample = start,
            endSample = end,
            eccentricPhase = eccentric,
            concentricPhase = concentric,
            quality = quality,
            reasons = reasons,
            metrics = metrics,
        )
    }

    private fun applyRomQuality(
        repetitions: List<EncoderRepetition>,
        config: EncoderAnalysisConfig,
    ): List<EncoderRepetition> {
        val provisional = repetitions.filter { it.quality == RepetitionQuality.VALID }
        if (provisional.size < 3) return repetitions
        val medianRom = median(provisional.mapNotNull { it.metric(EncoderMetricKey.ROM)?.value })
        if (medianRom <= 0.0) return repetitions
        return repetitions.map { repetition ->
            val rom = repetition.metric(EncoderMetricKey.ROM)?.value
            if (repetition.quality == RepetitionQuality.VALID && rom != null && abs(rom - medianRom) / medianRom > config.romOutlierFraction) {
                repetition.copy(
                    quality = RepetitionQuality.UNCERTAIN,
                    reasons = repetition.reasons + QualityReason.ROM_OUTLIER,
                )
            } else repetition
        }
    }

    private fun applyVelocityLoss(repetitions: List<EncoderRepetition>): List<EncoderRepetition> {
        var best: Double? = null
        return repetitions.map { repetition ->
            val mcv = repetition.metric(EncoderMetricKey.MCV)?.value
            val eligible = repetition.quality == RepetitionQuality.VALID && mcv != null && mcv > 0.0
            val velocityLoss = if (eligible) {
                best = max(best ?: mcv, mcv)
                100.0 * ((best ?: mcv) - mcv) / (best ?: mcv)
            } else null
            repetition.copy(
                metrics = repetition.metrics + EncoderMetric(
                    key = EncoderMetricKey.VELOCITY_LOSS,
                    value = velocityLoss,
                    unit = EncoderMetricUnit.PERCENT,
                    validity = if (velocityLoss == null) MetricValidity.INVALID else MetricValidity.VALID,
                    reason = if (velocityLoss == null) repetition.reasons.firstOrNull() else null,
                ),
            )
        }
    }

    private fun metric(
        key: EncoderMetricKey,
        value: Double?,
        unit: EncoderMetricUnit,
        desiredValidity: MetricValidity,
        reason: QualityReason?,
    ): EncoderMetric {
        val validity = if (value == null) MetricValidity.INVALID else desiredValidity
        return EncoderMetric(key, if (validity == MetricValidity.INVALID) null else value, unit, validity, reason)
    }

    private fun durationSeconds(phase: MovementPhase, samples: List<EncoderSample>): Double {
        val start = samples[phase.startSample].physicalTimeUs ?: return 0.0
        val end = samples[phase.endSample].physicalTimeUs ?: return 0.0
        return (end - start) / 1_000_000.0
    }

    private fun pauseSeconds(
        first: MovementPhase,
        second: MovementPhase,
        samples: List<EncoderSample>,
        medianDeltaUs: Long?,
    ): Double {
        val firstEnd = samples[first.endSample].physicalTimeUs ?: return 0.0
        val secondStart = samples[second.startSample].physicalTimeUs ?: return 0.0
        return ((secondStart - firstEnd - (medianDeltaUs ?: 0L)).coerceAtLeast(0L)) / 1_000_000.0
    }

    private fun effectiveFps(samples: List<EncoderSample>): Double? {
        val times = samples.mapNotNull { it.physicalTimeUs }
        if (times.size < 2) return null
        val medianDelta = medianLong(times.zipWithNext { a, b -> b - a }) ?: return null
        return if (medianDelta > 0L) 1_000_000.0 / medianDelta else null
    }

    /**
     * Ordinals of unmeasured samples (explicit LOST or absent position) whose loss is not a bounded,
     * recovered hole: the run exceeds [maximumBridgedMissingFrames] once the frames implied by the
     * physical timestamps of the bounding measured samples are counted, or tracking never resumes.
     */
    private fun unrecoveredMissingOrdinals(
        samples: List<EncoderSample>,
        maximumBridgedMissingFrames: Int,
        medianDeltaUs: Long?,
    ): Set<Int> {
        val missing = samples.indices.filter { index ->
            val sample = samples[index]
            sample.trackingStatus == TrackingStatus.LOST || sample.rawMetricPoint == null
        }
        if (missing.isEmpty()) return emptySet()
        val unrecovered = HashSet<Int>()
        var runStart = 0
        while (runStart < missing.size) {
            var runEnd = runStart
            while (runEnd + 1 < missing.size && missing[runEnd + 1] == missing[runEnd] + 1) runEnd++
            val firstMissing = missing[runStart]
            val lastMissing = missing[runEnd]
            val totalMissing = missingFramesAcrossRun(samples, firstMissing, lastMissing, medianDeltaUs)
            val spanUs = runSpanUs(samples, firstMissing, lastMissing)
            if (totalMissing == null ||
                totalMissing > maximumBridgedMissingFrames ||
                (spanUs != null && spanUs > MAX_BRIDGED_GAP_US)
            ) {
                for (index in runStart..runEnd) unrecovered += missing[index]
            }
            runStart = runEnd + 1
        }
        return unrecovered
    }

    private fun runSpanUs(
        samples: List<EncoderSample>,
        firstMissingOrdinal: Int,
        lastMissingOrdinal: Int,
    ): Long? {
        val previousTime = samples.getOrNull(firstMissingOrdinal - 1)?.physicalTimeUs ?: return null
        val nextTime = samples.getOrNull(lastMissingOrdinal + 1)?.physicalTimeUs ?: return null
        return (nextTime - previousTime).takeIf { it > 0L }
    }

    /**
     * Explicit missing samples in the run plus the camera frames that were never delivered, derived
     * from the physical timestamps of the measured samples bounding the run. `null` means tracking
     * never resumed after the loss.
     */
    private fun missingFramesAcrossRun(
        samples: List<EncoderSample>,
        firstMissingOrdinal: Int,
        lastMissingOrdinal: Int,
        medianDeltaUs: Long?,
    ): Int? {
        val runLength = lastMissingOrdinal - firstMissingOrdinal + 1
        val previous = samples.getOrNull(firstMissingOrdinal - 1) ?: return runLength
        // The run is maximal, so the adjacent sample is measured when it exists at all.
        val next = samples.getOrNull(lastMissingOrdinal + 1) ?: return null
        val previousTime = previous.physicalTimeUs ?: return runLength
        val nextTime = next.physicalTimeUs ?: return runLength
        if (medianDeltaUs == null || medianDeltaUs <= 0L || nextTime <= previousTime) return runLength
        val intervals = ((nextTime - previousTime).toDouble() / medianDeltaUs).roundToInt()
        return max(runLength, intervals - 1)
    }

    private fun impliedMissingFrames(gapUs: Long, frameIntervalUs: Long): Int {
        if (frameIntervalUs <= 0L) return 0
        return ((gapUs.toDouble() / frameIntervalUs).roundToInt() - 1).coerceAtLeast(0)
    }

    private fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        return if (sorted.size % 2 == 1) sorted[sorted.size / 2]
        else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
    }

    private fun medianLong(values: List<Long>): Long? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        return if (sorted.size % 2 == 1) sorted[sorted.size / 2]
        else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2L
    }
}

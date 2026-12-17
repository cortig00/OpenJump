package com.openjump.app.ui.encoder

import com.openjump.app.encoder.EncoderAnalysis
import com.openjump.app.encoder.EncoderMetricKey
import com.openjump.app.encoder.EncoderRepetition
import com.openjump.app.encoder.LiveRirEstimate
import com.openjump.app.encoder.LiveVbtMetrics
import com.openjump.app.encoder.MetricPoint
import com.openjump.app.encoder.MetricValidity
import com.openjump.app.encoder.ObservationKind
import com.openjump.app.encoder.RepetitionQuality
import com.openjump.app.tracking.TrackingStatus

/**
 * Pure-JVM visual fatigue tier for velocity loss percentages.
 *
 * Mirrors standard VBT training thresholds:
 * - `< 15%` low fatigue (power / speed-strength zone)
 * - `15%..<25%` moderate fatigue (strength / hypertrophy balance)
 * - `>= 25%` high fatigue (metabolic / near-failure zone)
 */
internal enum class VelocityLossSeverity {
    LOW,
    MODERATE,
    HIGH,
}

internal fun classifyVelocityLoss(lossPercent: Double): VelocityLossSeverity = when {
    lossPercent >= 25.0 -> VelocityLossSeverity.HIGH
    lossPercent >= 15.0 -> VelocityLossSeverity.MODERATE
    else -> VelocityLossSeverity.LOW
}

/** Aggregated, honest summary metrics derived strictly from measured [EncoderAnalysis] data. */
internal data class EncoderSetInsights(
    val bestMcvMps: Double?,
    val bestRepOrdinal: Int?,
    val meanMcvMps: Double?,
    val firstValidMcvMps: Double?,
    val lastValidMcvMps: Double?,
    val bestPeakVelocityMps: Double?,
    val meanRomM: Double?,
    val meanConcentricTimeSec: Double?,
    val setVelocityLossPercent: Double?,
    val rirEstimate: LiveRirEstimate?,
    val validCount: Int,
    val uncertainCount: Int,
    val invalidCount: Int,
) {
    val totalCount: Int get() = validCount + uncertainCount + invalidCount
    val hasValidRepetitions: Boolean get() = validCount > 0
}

/** Proportional timing breakdown for one repetition's eccentric / pause / concentric phases. */
internal data class RepetitionTempoSnapshot(
    val eccentricSec: Double?,
    val pauseSec: Double?,
    val concentricSec: Double?,
) {
    private val safeEcc: Double get() = eccentricSec?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
    private val safePause: Double get() = pauseSec?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
    private val safeConc: Double get() = concentricSec?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0

    val totalSec: Double get() = safeEcc + safePause + safeConc
    val hasAnyPhase: Boolean get() = totalSec > 0.0

    val eccentricFraction: Float get() = if (totalSec > 0.0) (safeEcc / totalSec).toFloat() else 0f
    val pauseFraction: Float get() = if (totalSec > 0.0) (safePause / totalSec).toFloat() else 0f
    val concentricFraction: Float get() = if (totalSec > 0.0) (safeConc / totalSec).toFloat() else 0f
}

internal enum class TrajectoryPhaseColor {
    ECCENTRIC,
    CONCENTRIC,
    OTHER,
}

internal data class PhasedTrajectorySegment(
    val phase: TrajectoryPhaseColor,
    val points: List<MetricPoint>,
)

internal data class TrajectoryMetrics(
    val segments: List<PhasedTrajectorySegment>,
    val horizontalDriftM: Double,
    val verticalRangeM: Double,
    val referencePlumbX: Double,
    val startPoint: MetricPoint?,
    val endPoint: MetricPoint?,
) {
    val allPointsCount: Int get() = segments.sumOf { it.points.size }
}

internal object EncoderSummaryInsights {

    fun summarize(analysis: EncoderAnalysis): EncoderSetInsights {
        val reps = analysis.repetitions
        val validReps = reps.filter { it.quality == RepetitionQuality.VALID }
        val uncertainCount = reps.count { it.quality == RepetitionQuality.UNCERTAIN }
        val invalidCount = reps.count { it.quality == RepetitionQuality.INVALID }

        val canonicalBest = analysis.bestMcv?.takeIf { value ->
            reps.any { isCanonicalBestMcv(it, value) }
        }
        val bestRepOrdinal = canonicalBest?.let { best ->
            reps.firstOrNull { isCanonicalBestMcv(it, best) }?.ordinal
        }

        val validMcvs = validReps.mapNotNull { rep ->
            rep.metric(EncoderMetricKey.MCV)
                ?.takeIf { it.validity != MetricValidity.INVALID }
                ?.value
                ?.takeIf { it.isFinite() && it > 0.0 }
        }
        val meanMcv = validMcvs.takeIf { it.isNotEmpty() }?.average()
        val firstValidMcv = validMcvs.firstOrNull()
        val lastValidMcv = validMcvs.lastOrNull()

        val bestPeak = validReps.mapNotNull { rep ->
            rep.metric(EncoderMetricKey.PEAK_VELOCITY)
                ?.takeIf { it.validity != MetricValidity.INVALID }
                ?.value
                ?.takeIf { it.isFinite() && it > 0.0 }
        }.maxOrNull()

        val validRoms = validReps.mapNotNull { rep ->
            rep.metric(EncoderMetricKey.ROM)
                ?.takeIf { it.validity != MetricValidity.INVALID }
                ?.value
                ?.takeIf { it.isFinite() && it > 0.0 }
        }
        val meanRom = validRoms.takeIf { it.isNotEmpty() }?.average()

        val validConcTimes = validReps.mapNotNull { rep ->
            rep.metric(EncoderMetricKey.CONCENTRIC_TIME)
                ?.takeIf { it.validity != MetricValidity.INVALID }
                ?.value
                ?.takeIf { it.isFinite() && it > 0.0 }
        }
        val meanConcTime = validConcTimes.takeIf { it.isNotEmpty() }?.average()

        val setVelocityLoss = analysis.setVelocityLoss?.takeIf {
            it.isFinite() &&
                validReps.lastOrNull()?.metric(EncoderMetricKey.VELOCITY_LOSS)?.validity != MetricValidity.INVALID
        }

        val rirEstimate = LiveVbtMetrics.estimateRir(
            exercise = analysis.setup.exercise,
            lastRepMcvMps = lastValidMcv,
        )

        return EncoderSetInsights(
            bestMcvMps = canonicalBest,
            bestRepOrdinal = bestRepOrdinal,
            meanMcvMps = meanMcv,
            firstValidMcvMps = firstValidMcv,
            lastValidMcvMps = lastValidMcv,
            bestPeakVelocityMps = bestPeak,
            meanRomM = meanRom,
            meanConcentricTimeSec = meanConcTime,
            setVelocityLossPercent = setVelocityLoss,
            rirEstimate = rirEstimate,
            validCount = validReps.size,
            uncertainCount = uncertainCount,
            invalidCount = invalidCount,
        )
    }

    fun repVelocityLossPercent(repetition: EncoderRepetition, bestMcvMps: Double?): Double? {
        if (repetition.quality != RepetitionQuality.VALID) return null
        val stored = repetition.metric(EncoderMetricKey.VELOCITY_LOSS)
            ?.takeIf { it.validity != MetricValidity.INVALID }
            ?.value
            ?.takeIf { it.isFinite() }
        if (stored != null) return stored.coerceAtLeast(0.0)
        val best = bestMcvMps?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        val mcv = repetition.metric(EncoderMetricKey.MCV)
            ?.takeIf { it.validity != MetricValidity.INVALID }
            ?.value
            ?.takeIf { it.isFinite() && it > 0.0 }
            ?: return null
        return (((best - mcv) / best) * 100.0).coerceAtLeast(0.0)
    }

    fun tempoFor(repetition: EncoderRepetition): RepetitionTempoSnapshot {
        fun usable(key: EncoderMetricKey): Double? = repetition.metric(key)
            ?.takeIf { it.validity != MetricValidity.INVALID }
            ?.value
            ?.takeIf { it.isFinite() && it > 0.0 }

        return RepetitionTempoSnapshot(
            eccentricSec = usable(EncoderMetricKey.ECCENTRIC_TIME),
            pauseSec = usable(EncoderMetricKey.PAUSE_TIME),
            concentricSec = usable(EncoderMetricKey.CONCENTRIC_TIME),
        )
    }

    fun repMeanPowerWatts(
        analysis: EncoderAnalysis,
        repetition: EncoderRepetition,
        bodyWeightKg: Double? = null,
    ): Double? {
        if (repetition.quality == RepetitionQuality.INVALID) return null
        val mcv = repetition.metric(EncoderMetricKey.MCV)
            ?.takeIf { it.validity != MetricValidity.INVALID }
            ?.value
            ?: return null
        val pv = repetition.metric(EncoderMetricKey.PEAK_VELOCITY)
            ?.takeIf { it.validity != MetricValidity.INVALID }
            ?.value
        return LiveVbtMetrics.estimatePower(
            exercise = analysis.setup.exercise,
            loadKg = analysis.setup.loadKg,
            bodyWeightKg = bodyWeightKg,
            mcvMps = mcv,
            peakVelocityMps = pv,
        )?.meanPowerWatts?.takeIf { it.isFinite() && it > 0.0 }
    }

    /**
     * Builds phase-colored 2D bar-path segments along with horizontal drift and vertical plumb
     * reference line so lifters can inspect eccentric vs concentric bar path symmetry.
     */
    fun phasedTrajectory(
        analysis: EncoderAnalysis,
        repetition: EncoderRepetition?,
    ): TrajectoryMetrics {
        val all = analysis.samples
        val range = if (repetition == null) {
            all.indices
        } else if (
            repetition.startSample in all.indices &&
            repetition.endSample in all.indices &&
            repetition.startSample <= repetition.endSample
        ) {
            repetition.startSample..repetition.endSample
        } else {
            return TrajectoryMetrics(emptyList(), 0.0, 0.0, 0.0, null, null)
        }
        val indexedSamples = range.map { sampleIndex -> sampleIndex to all[sampleIndex] }
        val medianDelta = indexedSamples.zipWithNext().map { (_, nextPair) ->
            val prev = nextPair.first - 1
            val current = nextPair.second
            val prevSample = all.getOrNull(prev)
            current.gapBeforeUs ?: if (prevSample != null) current.sourcePtsUs - prevSample.sourcePtsUs else 0L
        }.sorted().let { values ->
            if (values.isEmpty()) Double.POSITIVE_INFINITY
            else if (values.size % 2 == 1) values[values.size / 2].toDouble()
            else (values[values.size / 2 - 1] + values[values.size / 2]) / 2.0
        }
        val threshold = medianDelta * 1.5

        fun phaseFor(sampleIndex: Int): TrajectoryPhaseColor {
            if (repetition == null) return TrajectoryPhaseColor.OTHER
            return when {
                sampleIndex in repetition.concentricPhase.startSample..repetition.concentricPhase.endSample ->
                    TrajectoryPhaseColor.CONCENTRIC
                sampleIndex in repetition.eccentricPhase.startSample..repetition.eccentricPhase.endSample ->
                    TrajectoryPhaseColor.ECCENTRIC
                else -> TrajectoryPhaseColor.OTHER
            }
        }

        val segments = mutableListOf<PhasedTrajectorySegment>()
        var currentPhase: TrajectoryPhaseColor? = null
        var currentPoints = mutableListOf<MetricPoint>()
        var allPoints = mutableListOf<MetricPoint>()

        fun flush() {
            val phase = currentPhase
            if (phase != null && currentPoints.isNotEmpty()) {
                segments += PhasedTrajectorySegment(phase, currentPoints.toList())
            }
            currentPoints = mutableListOf()
            currentPhase = null
        }

        indexedSamples.forEachIndexed { listIdx, (sampleIndex, sample) ->
            val point = sample.smoothedMetricPoint ?: sample.rawMetricPoint
            val previous = indexedSamples.getOrNull(listIdx - 1)?.second
            val cut = previous != null && (
                previous.frameIndex + 1 != sample.frameIndex ||
                    (sample.gapBeforeUs ?: (sample.sourcePtsUs - previous.sourcePtsUs)) > threshold ||
                    previous.trackingStatus == TrackingStatus.LOST ||
                    sample.trackingStatus == TrackingStatus.LOST ||
                    previous.observationKind == ObservationKind.MISSING ||
                    sample.observationKind == ObservationKind.MISSING ||
                    point == null
                )
            if (cut) flush()
            if (sample.trackingStatus != TrackingStatus.LOST &&
                sample.observationKind != ObservationKind.MISSING &&
                point != null
            ) {
                val nextPhase = phaseFor(sampleIndex)
                if (currentPhase != null && currentPhase != nextPhase) {
                    // Connect the phase transition point cleanly so eccentric -> concentric has no gap.
                    val anchor = currentPoints.lastOrNull()
                    flush()
                    currentPhase = nextPhase
                    if (anchor != null) currentPoints += anchor
                    currentPoints += point
                } else {
                    currentPhase = nextPhase
                    currentPoints += point
                }
                allPoints += point
            } else {
                flush()
            }
        }
        flush()

        if (allPoints.isEmpty()) {
            return TrajectoryMetrics(emptyList(), 0.0, 0.0, 0.0, null, null)
        }
        val minX = allPoints.minOf { it.x }
        val maxX = allPoints.maxOf { it.x }
        val minY = allPoints.minOf { it.y }
        val maxY = allPoints.maxOf { it.y }
        return TrajectoryMetrics(
            segments = segments,
            horizontalDriftM = (maxX - minX).coerceAtLeast(0.0),
            verticalRangeM = (maxY - minY).coerceAtLeast(0.0),
            referencePlumbX = allPoints.first().x,
            startPoint = allPoints.first(),
            endPoint = allPoints.last(),
        )
    }
}

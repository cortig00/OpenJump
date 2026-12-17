package com.openjump.app.encoder

import kotlin.math.roundToInt

/** Mean and optional peak vertical mechanical power in Watts (Phase C). */
data class LiveRepPowerEstimate(
    val meanPowerWatts: Double,
    val peakPowerWatts: Double?,
)

/** Honest velocity-based Reps-In-Reserve estimate (Phase C). */
data class LiveRirEstimate(
    val rirCount: Int,
    val cappedPlus: Boolean,
)

/**
 * Pure-JVM biomechanical estimators for live VBT Power (W) and Reps-In-Reserve (RIR) (Phase C).
 *
 * - Power uses canonical vertical gravitational work rate `m * g * v` (robust against optical
 *   2nd-derivative noise at 30–60 fps; peak power is only emitted when >=55 fps peak velocity exists).
 * - RIR estimates remaining reps from `(lastMcv - MVT) / dvPerRep`, anchored to literature MVTs
 *   from [LoadVelocityProfileEngine] and exercise-specific per-rep velocity decrements.
 */
object LiveVbtMetrics {
    const val GRAVITY_MPS2: Double = 9.80665

    fun effectiveMassKg(
        exercise: EncoderExercise,
        loadKg: Double,
        bodyWeightKg: Double?,
    ): Double? {
        if (!loadKg.isFinite() || loadKg < 0.0) return null
        val validBw = bodyWeightKg?.takeIf { it.isFinite() && it > 0.0 }
        val mass = when (exercise) {
            EncoderExercise.PULL_UP -> if (validBw != null) validBw + loadKg else return null
            else -> loadKg
        }
        return mass.takeIf { it.isFinite() && it > 0.0 }
    }

    fun estimatePower(
        exercise: EncoderExercise,
        loadKg: Double,
        bodyWeightKg: Double?,
        mcvMps: Double?,
        peakVelocityMps: Double?,
    ): LiveRepPowerEstimate? {
        val mcv = mcvMps?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        val mass = effectiveMassKg(exercise, loadKg, bodyWeightKg) ?: return null
        val meanW = mass * GRAVITY_MPS2 * mcv
        val peakW = peakVelocityMps
            ?.takeIf { it.isFinite() && it >= mcv }
            ?.let { mass * GRAVITY_MPS2 * it }
        return LiveRepPowerEstimate(meanPowerWatts = meanW, peakPowerWatts = peakW)
    }

    fun estimateSetBestPower(
        analysis: EncoderAnalysis?,
        fallbackReps: List<LiveEncoderRep>,
        exercise: EncoderExercise,
        loadKg: Double,
        bodyWeightKg: Double?,
    ): LiveRepPowerEstimate? {
        val bestMcv = analysis?.bestMcv ?: fallbackReps.maxOfOrNull { it.mcvMps }
        val bestPeakV = analysis?.validRepetitions
            ?.mapNotNull { it.metric(EncoderMetricKey.PEAK_VELOCITY)?.takeIf { m -> m.validity != MetricValidity.INVALID }?.value }
            ?.maxOrNull()
            ?: fallbackReps.mapNotNull { it.peakVelocityMps }.maxOrNull()
        return estimatePower(
            exercise = exercise,
            loadKg = loadKg,
            bodyWeightKg = bodyWeightKg,
            mcvMps = bestMcv,
            peakVelocityMps = bestPeakV,
        )
    }

    /** Velocity decrement per repetition near failure per exercise (m/s per rep). */
    fun velocityStepPerRep(exercise: EncoderExercise): Double = when (exercise) {
        EncoderExercise.BENCH_PRESS -> 0.060
        EncoderExercise.SQUAT -> 0.070
        EncoderExercise.DEADLIFT -> 0.055
        EncoderExercise.PULL_UP -> 0.065
        EncoderExercise.CLEAN -> 0.080
        EncoderExercise.SNATCH -> 0.085
    }

    fun estimateRir(
        exercise: EncoderExercise,
        lastRepMcvMps: Double?,
        customMvtMps: Double? = null,
    ): LiveRirEstimate? {
        // Olympic lifts (Clean / Snatch) are ballistic/technical pulls rather than reps-to-failure
        // grinds, so linear RIR-to-failure estimates do not apply.
        if (exercise.movementPattern == EncoderMovementPattern.OLYMPIC_PULL) return null
        val mcv = lastRepMcvMps?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        val mvt = customMvtMps?.takeIf { it.isFinite() && it > 0.0 }
            ?: LoadVelocityProfileEngine.defaultMvtMps(exercise)
        val dv = velocityStepPerRep(exercise)
        val raw = ((mcv - mvt) / dv).coerceAtLeast(0.0)
        return when {
            raw < 0.45 -> LiveRirEstimate(rirCount = 0, cappedPlus = false)
            raw >= 5.0 -> LiveRirEstimate(rirCount = 5, cappedPlus = true)
            else -> LiveRirEstimate(rirCount = raw.roundToInt().coerceIn(1, 4), cappedPlus = false)
        }
    }
}

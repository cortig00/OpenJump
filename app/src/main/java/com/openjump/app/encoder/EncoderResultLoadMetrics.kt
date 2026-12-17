package com.openjump.app.encoder

import com.openjump.app.data.AthleteEncoderRecord
import com.openjump.app.settings.EncoderSettings

/**
 * Instant readouts that depend only on the declared load of an already-analysed set.
 *
 * Power and the estimated 1RM are derived kinematics: they never re-track, re-analyse or mutate the
 * samples/repetitions of [EncoderAnalysis]. Everything here is pure JVM so the load-edit path can be
 * tested without Room, Compose or a device.
 */
data class EncoderResultDerivedMetrics(
    val power: LiveRepPowerEstimate? = null,
    /** Estimated external 1RM in kg (barbell load, or added load for PULL_UP with body weight). */
    val estimated1RmKg: Double? = null,
    /** Distinct loads that actually fed the Load–Velocity profile (0 when unavailable). */
    val lvpLoadCount: Int = 0,
    val lvpWarnings: Set<LvpWarning> = emptySet(),
    /** Resolved positive athlete body weight in kg used for PULL_UP effective mass, or null when unknown. */
    val bodyWeightKg: Double? = null,
) {
    val hasPower: Boolean get() = power != null
    val hasEstimate: Boolean get() = estimated1RmKg != null
}

object EncoderResultLoadMetrics {
    /** Same rule enforced by [EncoderSetup] and the setup screen: finite, non-negative kg. */
    fun isValidLoad(loadKg: Double): Boolean = EncoderSettings.isValidLoadKg(loadKg)

    /**
     * Copies only the setup load. Samples, repetitions, metrics, calibration and timing stay the
     * very same instances, so no analysis step can be triggered by a load correction.
     */
    fun withLoad(analysis: EncoderAnalysis, loadKg: Double): EncoderAnalysis {
        if (!isValidLoad(loadKg) || analysis.setup.loadKg == loadKg) return analysis
        return analysis.copy(setup = analysis.setup.copy(loadKg = loadKg))
    }

    /**
     * Best valid concentric power from the analysed set: `mass * g * MCV` (peak only when a valid
     * peak velocity exists). Returns null when there is no valid rep, no usable load, or the
     * athlete-specific mass cannot be resolved (PULL_UP without body weight and 0 kg).
     */
    fun power(
        analysis: EncoderAnalysis?,
        loadKg: Double,
        bodyWeightKg: Double?,
    ): LiveRepPowerEstimate? {
        if (analysis == null || !isValidLoad(loadKg)) return null
        if (analysis.bestMcv == null) return null
        // Extreme-but-valid loads can overflow the pure estimator arithmetic: drop the readout
        // instead of publishing Infinity/NaN Watts.
        return LiveVbtMetrics.estimateSetBestPower(
            analysis = analysis,
            fallbackReps = emptyList(),
            exercise = analysis.setup.exercise,
            loadKg = loadKg,
            bodyWeightKg = bodyWeightKg,
        )?.takeIf { estimate ->
            estimate.meanPowerWatts.isFinite() && (estimate.peakPowerWatts?.isFinite() != false)
        }
    }

    /**
     * Athlete records for [exercise] plus the current set at its (possibly edited) load.
     *
     * When [sessionId] is known the persisted row is replaced by stable id, not appended: Room's
     * invalidation of the athlete Flow is asynchronous, so the stale row would otherwise be counted
     * twice and keep the old load in the profile.
     */
    fun mergeCurrentSet(
        records: List<AthleteEncoderRecord>,
        exercise: EncoderExercise,
        loadKg: Double,
        bestMcvMps: Double,
        dateTime: Long,
        sessionId: Long?,
    ): List<AthleteEncoderRecord> {
        val others = records.filter { it.exercise == exercise.name && it.sessionId != sessionId }
        return others + AthleteEncoderRecord(
            sessionId = sessionId ?: UNSAVED_SESSION_ID,
            exercise = exercise.name,
            loadKg = loadKg,
            bestMcv = bestMcvMps,
            dateTime = dateTime,
        )
    }

    /**
     * Full instant derivation for a result screen: power plus the estimated 1RM from the athlete's
     * saved loads and the current set. No valid rep, an invalid load or a single distinct load all
     * degrade to "no estimate" instead of inventing a number.
     */
    fun estimate(
        analysis: EncoderAnalysis?,
        loadKg: Double,
        bodyWeightKg: Double?,
        athleteRecords: List<AthleteEncoderRecord>,
        sessionId: Long? = null,
        dateTime: Long = 0L,
    ): EncoderResultDerivedMetrics {
        val resolvedBodyWeight = bodyWeightKg?.takeIf { it.isFinite() && it > 0.0 }
        if (analysis == null || !isValidLoad(loadKg)) return EncoderResultDerivedMetrics(bodyWeightKg = resolvedBodyWeight)
        val bestMcv = analysis.bestMcv?.takeIf { it.isFinite() && it > 0.0 }
            ?: return EncoderResultDerivedMetrics(bodyWeightKg = resolvedBodyWeight)
        val exercise = analysis.setup.exercise
        val power = power(analysis, loadKg, bodyWeightKg)
        val points = LoadVelocityProfileEngine.aggregateByLoad(
            records = mergeCurrentSet(athleteRecords, exercise, loadKg, bestMcv, dateTime, sessionId),
            exercise = exercise,
            athleteBodyWeightKg = bodyWeightKg,
        )
        return when (
            val profile = LoadVelocityProfileEngine.compute(
                exercise = exercise,
                points = points,
                athleteBodyWeightKg = bodyWeightKg,
            )
        ) {
            is LvpComputationResult.Valid -> EncoderResultDerivedMetrics(
                power = power,
                estimated1RmKg = profile.estimatedExternal1RmKg.takeIf { it.isFinite() && it > 0.0 },
                lvpLoadCount = profile.points.size,
                lvpWarnings = profile.warnings,
                bodyWeightKg = resolvedBodyWeight,
            )
            is LvpComputationResult.Unavailable -> EncoderResultDerivedMetrics(
                power = power,
                lvpLoadCount = profile.points.size,
                bodyWeightKg = resolvedBodyWeight,
            )
        }
    }

    /** Synthetic id for a set that has not been persisted yet (mirrors LiveLvpContext). */
    const val UNSAVED_SESSION_ID: Long = -1L
}

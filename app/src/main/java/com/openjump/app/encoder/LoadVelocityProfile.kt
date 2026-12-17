package com.openjump.app.encoder

import com.openjump.app.data.AthleteEncoderRecord
import com.openjump.app.data.sameEncoderLoad
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.math.sqrt

/** Time window options for building an athlete's Load–Velocity Profile from saved Encoder sessions. */
enum class LvpTimeWindow {
    TODAY,
    DAYS_7,
    DAYS_30,
    ALL,
}

/** Transparent biomechanical confidence flags shown alongside an estimated Load–Velocity Profile. */
enum class LvpWarning {
    TWO_POINTS_ONLY,
    LOW_R_SQUARED,
    NARROW_VELOCITY_RANGE,
    WIDE_EXTRAPOLATION,
    PULL_UP_MISSING_BODY_WEIGHT,
}

enum class LvpFailureReason {
    INSUFFICIENT_LOADS,
    NON_NEGATIVE_SLOPE,
    UNREALISTIC_ESTIMATE,
}

/** One representative load–velocity point (fastest valid MCV for that load inside the window). */
data class LvpLoadPoint(
    val sessionId: Long,
    val externalLoadKg: Double,
    /** Total system load used for percentage zones (= externalLoadKg, or bodyWeight + externalLoadKg for PULL_UP). */
    val effectiveLoadKg: Double,
    val bestMcvMps: Double,
    val dateTime: Long,
    val sessionCountAtLoad: Int,
)

data class LvpZoneRow(
    val percent1Rm: Int,
    /** Target external/barbell load (or added load for PULL_UP when bodyWeightKg is known; null if below bodyweight). */
    val externalLoadKg: Double?,
    /** Target total system load (= externalLoadKg for barbell lifts, total system mass for PULL_UP with BW). */
    val effectiveLoadKg: Double,
    val targetVelocityMps: Double,
)

sealed interface LvpComputationResult {
    data class Valid(
        val exercise: EncoderExercise,
        val points: List<LvpLoadPoint>,
        /** Linear regression slope dv/dLoad in (m/s) per kg (strictly negative). */
        val slopeMpsPerKg: Double,
        /** Velocity intercept at 0 effective load (m/s). */
        val interceptV0Mps: Double,
        /** Velocity intercept at 0 external load (for plotting against externalLoadKg axis). */
        val externalInterceptV0Mps: Double,
        /** Coefficient of determination R² (null when n == 2, where a line passes exactly through both points). */
        val rSquared: Double?,
        /** Standard Error of Estimate in m/s (null when n <= 2). */
        val standardErrorMps: Double?,
        /** Minimum Velocity Threshold (MCV at 1RM) used for estimation (m/s). */
        val mvtMps: Double,
        /** Estimated 1RM in external load units (barbell total load, or added load for PULL_UP). */
        val estimatedExternal1RmKg: Double,
        /** Estimated 1RM in total system mass (= estimatedExternal1RmKg, or BW + added load for PULL_UP with BW). */
        val estimatedTotal1RmKg: Double,
        val bodyWeightUsedKg: Double?,
        val zones: List<LvpZoneRow>,
        val warnings: Set<LvpWarning>,
    ) : LvpComputationResult {
        fun predictedVelocityAtExternalLoad(externalLoadKg: Double): Double =
            externalInterceptV0Mps + slopeMpsPerKg * externalLoadKg
    }

    data class Unavailable(
        val exercise: EncoderExercise,
        val points: List<LvpLoadPoint>,
        val reason: LvpFailureReason,
    ) : LvpComputationResult
}

/**
 * Pure, Android-free sports-science Load–Velocity Profile (LVP) & 1RM estimation engine.
 *
 * Uses Ordinary Least Squares (OLS) linear regression on Mean Concentric Velocity (MCV, m/s)
 * versus load (kg), with literature-backed default Minimum Velocity Thresholds (V1RM / MVT):
 * - Bench Press: 0.17 m/s (González-Badillo & Sánchez-Medina, 2010)
 * - Back Squat:  0.30 m/s (Sánchez-Medina et al., 2017; Banyard et al., 2018)
 * - Deadlift:    0.15 m/s (Benavides-Ubric et al., 2020; Ruf et al., 2018)
 * - Pull-Up:     0.23 m/s (Muñoz-López et al., 2017; Sánchez-Moreno et al., 2017)
 */
object LoadVelocityProfileEngine {
    const val MIN_CUSTOM_MVT_MPS = 0.08
    const val MAX_CUSTOM_MVT_MPS = 1.50
    private const val MIN_SLOPE_MAGNITUDE = 1e-4
    private const val MIN_RELIABLE_R_SQUARED = 0.85
    private const val MIN_RECOMMENDED_VELOCITY_SPREAD_MPS = 0.15
    private const val MAX_REASONABLE_EXTRAPOLATION_RATIO = 2.2
    private const val HARD_MAX_1RM_KG = 600.0
    private val ZONE_PERCENTAGES = listOf(100, 95, 90, 85, 80, 75, 70, 60, 50)

    fun defaultMvtMps(exercise: EncoderExercise): Double = when (exercise) {
        EncoderExercise.BENCH_PRESS -> 0.17
        EncoderExercise.SQUAT -> 0.30
        EncoderExercise.DEADLIFT -> 0.15
        EncoderExercise.PULL_UP -> 0.23
        EncoderExercise.CLEAN -> 0.90
        EncoderExercise.SNATCH -> 1.10
    }

    fun clampMvtMps(value: Double): Double {
        if (!value.isFinite()) return 0.20
        val clamped = value.coerceIn(MIN_CUSTOM_MVT_MPS, MAX_CUSTOM_MVT_MPS)
        return (clamped * 100.0).roundToLong() / 100.0
    }

    /** Filters valid athlete records for [exercise] within [window] relative to [nowMillis]. */
    fun filterByWindow(
        records: List<AthleteEncoderRecord>,
        exercise: EncoderExercise,
        window: LvpTimeWindow,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<AthleteEncoderRecord> {
        val exerciseRecords = records.filter {
            it.exercise == exercise.name &&
                it.loadKg.isFinite() &&
                it.loadKg >= 0.0 &&
                it.bestMcv.isFinite() &&
                it.bestMcv > 0.0
        }
        val cutoffMillis = when (window) {
            LvpTimeWindow.TODAY -> Instant.ofEpochMilli(nowMillis)
                .atZone(zoneId)
                .toLocalDate()
                .atStartOfDay(zoneId)
                .toInstant()
                .toEpochMilli()
            LvpTimeWindow.DAYS_7 -> nowMillis - 7L * 24L * 60L * 60L * 1000L
            LvpTimeWindow.DAYS_30 -> nowMillis - 30L * 24L * 60L * 60L * 1000L
            LvpTimeWindow.ALL -> Long.MIN_VALUE
        }
        return exerciseRecords.filter { it.dateTime >= cutoffMillis }
    }

    /** Picks the tightest window that already has at least 2 distinct loads so the screen opens ready. */
    fun bestDefaultWindow(
        records: List<AthleteEncoderRecord>,
        exercise: EncoderExercise,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): LvpTimeWindow {
        for (window in LvpTimeWindow.entries) {
            val points = aggregateByLoad(
                records = filterByWindow(records, exercise, window, nowMillis, zoneId),
                exercise = exercise,
                athleteBodyWeightKg = null,
            )
            if (points.size >= 2) return window
        }
        return LvpTimeWindow.ALL
    }

    /**
     * Aggregates sessions at identical loads (using OpenJump's canonical tolerance) by selecting
     * the fastest valid MCV per load — standard maximal-intent VBT protocol.
     */
    fun aggregateByLoad(
        records: List<AthleteEncoderRecord>,
        exercise: EncoderExercise,
        athleteBodyWeightKg: Double?,
    ): List<LvpLoadPoint> {
        val validBodyWeight = athleteBodyWeightKg?.takeIf { it.isFinite() && it > 0.0 }
        val sorted = records
            .filter { it.loadKg.isFinite() && it.loadKg >= 0.0 && it.bestMcv.isFinite() && it.bestMcv > 0.0 }
            .sortedWith(compareBy<AthleteEncoderRecord> { it.loadKg }.thenBy { it.dateTime }.thenBy { it.sessionId })

        val clusters = mutableListOf<MutableList<AthleteEncoderRecord>>()
        for (record in sorted) {
            val current = clusters.lastOrNull()
            val anchor = current?.firstOrNull()
            if (anchor != null && sameEncoderLoad(anchor.loadKg, record.loadKg)) {
                current.add(record)
            } else {
                clusters += mutableListOf(record)
            }
        }

        return clusters.map { cluster ->
            val best = cluster.reduce { acc, candidate ->
                when {
                    candidate.bestMcv > acc.bestMcv -> candidate
                    candidate.bestMcv < acc.bestMcv -> acc
                    candidate.dateTime < acc.dateTime -> candidate
                    candidate.dateTime > acc.dateTime -> acc
                    candidate.sessionId < acc.sessionId -> candidate
                    else -> acc
                }
            }
            val externalLoad = cluster.first().loadKg
            val effectiveLoad = if (exercise == EncoderExercise.PULL_UP && validBodyWeight != null) {
                validBodyWeight + externalLoad
            } else {
                externalLoad
            }
            LvpLoadPoint(
                sessionId = best.sessionId,
                externalLoadKg = externalLoad,
                effectiveLoadKg = effectiveLoad,
                bestMcvMps = best.bestMcv,
                dateTime = best.dateTime,
                sessionCountAtLoad = cluster.size,
            )
        }
    }

    /** Computes the Load–Velocity OLS regression, 1RM estimate, training zones, and honest quality flags. */
    fun compute(
        exercise: EncoderExercise,
        points: List<LvpLoadPoint>,
        mvtMps: Double = defaultMvtMps(exercise),
        athleteBodyWeightKg: Double? = null,
    ): LvpComputationResult {
        val ordered = points.sortedBy { it.externalLoadKg }
        if (ordered.size < 2) {
            return LvpComputationResult.Unavailable(exercise, ordered, LvpFailureReason.INSUFFICIENT_LOADS)
        }

        val validBodyWeight = if (exercise == EncoderExercise.PULL_UP) {
            athleteBodyWeightKg?.takeIf { it.isFinite() && it > 0.0 }
        } else {
            null
        }
        val effectiveMvt = clampMvtMps(mvtMps)

        val n = ordered.size
        val xs = ordered.map { it.effectiveLoadKg }
        val vs = ordered.map { it.bestMcvMps }
        val meanX = xs.average()
        val meanV = vs.average()

        var sxx = 0.0
        var svv = 0.0
        var sxv = 0.0
        for (i in 0 until n) {
            val dx = xs[i] - meanX
            val dv = vs[i] - meanV
            sxx += dx * dx
            svv += dv * dv
            sxv += dx * dv
        }

        if (sxx <= 1e-9) {
            return LvpComputationResult.Unavailable(exercise, ordered, LvpFailureReason.INSUFFICIENT_LOADS)
        }

        val slope = sxv / sxx // m/s per kg; must be strictly negative
        if (!slope.isFinite() || slope >= -MIN_SLOPE_MAGNITUDE) {
            return LvpComputationResult.Unavailable(exercise, ordered, LvpFailureReason.NON_NEGATIVE_SLOPE)
        }

        val interceptEffective = meanV - slope * meanX
        val externalMeanX = ordered.map { it.externalLoadKg }.average()
        val interceptExternal = meanV - slope * externalMeanX

        val estimatedTotal1Rm = (effectiveMvt - interceptEffective) / slope
        val estimatedExternal1Rm = (effectiveMvt - interceptExternal) / slope
        val maxTestedEffective = xs.maxOrNull() ?: 0.0

        if (!estimatedTotal1Rm.isFinite() ||
            !estimatedExternal1Rm.isFinite() ||
            estimatedTotal1Rm <= 0.0 ||
            estimatedTotal1Rm > HARD_MAX_1RM_KG ||
            estimatedTotal1Rm < maxTestedEffective - 1e-6 ||
            estimatedExternal1Rm < 0.0
        ) {
            return LvpComputationResult.Unavailable(exercise, ordered, LvpFailureReason.UNREALISTIC_ESTIMATE)
        }
        // For non-pullup barbell exercises, 1RM must also be strictly positive.
        if (exercise != EncoderExercise.PULL_UP && estimatedExternal1Rm <= 0.0) {
            return LvpComputationResult.Unavailable(exercise, ordered, LvpFailureReason.UNREALISTIC_ESTIMATE)
        }

        val rSquared: Double?
        val standardError: Double?
        if (n >= 3) {
            var ssRes = 0.0
            for (i in 0 until n) {
                val predicted = interceptEffective + slope * xs[i]
                val residual = vs[i] - predicted
                ssRes += residual * residual
            }
            rSquared = if (svv > 1e-12) (1.0 - ssRes / svv).coerceIn(0.0, 1.0) else 0.0
            standardError = sqrt(ssRes / (n - 2))
        } else {
            rSquared = null
            standardError = null
        }

        val warnings = linkedSetOf<LvpWarning>()
        if (n == 2) warnings += LvpWarning.TWO_POINTS_ONLY
        if (rSquared != null && rSquared < MIN_RELIABLE_R_SQUARED) warnings += LvpWarning.LOW_R_SQUARED

        val velocitySpread = (vs.maxOrNull() ?: 0.0) - (vs.minOrNull() ?: 0.0)
        if (velocitySpread < MIN_RECOMMENDED_VELOCITY_SPREAD_MPS) {
            warnings += LvpWarning.NARROW_VELOCITY_RANGE
        }

        if (maxTestedEffective > 0.0 && estimatedTotal1Rm > maxTestedEffective * MAX_REASONABLE_EXTRAPOLATION_RATIO) {
            warnings += LvpWarning.WIDE_EXTRAPOLATION
        }

        if (exercise == EncoderExercise.PULL_UP && validBodyWeight == null) {
            warnings += LvpWarning.PULL_UP_MISSING_BODY_WEIGHT
        }

        val zones = ZONE_PERCENTAGES.map { pct ->
            val targetEffective = estimatedTotal1Rm * (pct / 100.0)
            val targetExternal = if (exercise == EncoderExercise.PULL_UP && validBodyWeight != null) {
                val added = targetEffective - validBodyWeight
                if (added >= -0.05) added.coerceAtLeast(0.0) else null
            } else {
                targetEffective.coerceAtLeast(0.0)
            }
            val targetVel = (interceptEffective + slope * targetEffective).coerceAtLeast(effectiveMvt)
            LvpZoneRow(
                percent1Rm = pct,
                externalLoadKg = targetExternal,
                effectiveLoadKg = targetEffective,
                targetVelocityMps = targetVel,
            )
        }

        return LvpComputationResult.Valid(
            exercise = exercise,
            points = ordered,
            slopeMpsPerKg = slope,
            interceptV0Mps = interceptEffective,
            externalInterceptV0Mps = interceptExternal,
            rSquared = rSquared,
            standardErrorMps = standardError,
            mvtMps = effectiveMvt,
            estimatedExternal1RmKg = estimatedExternal1Rm,
            estimatedTotal1RmKg = estimatedTotal1Rm,
            bodyWeightUsedKg = validBodyWeight,
            zones = zones,
            warnings = warnings,
        )
    }

    /** Formats a signed delta or pull-up added load cleanly (e.g. "+25 kg"). */
    fun isPullUpWithBodyWeight(result: LvpComputationResult.Valid): Boolean =
        result.exercise == EncoderExercise.PULL_UP && result.bodyWeightUsedKg != null

    fun hasMeaningfulVelocitySpread(points: List<LvpLoadPoint>): Boolean {
        if (points.size < 2) return false
        val maxV = points.maxOf { it.bestMcvMps }
        val minV = points.minOf { it.bestMcvMps }
        return abs(maxV - minV) >= MIN_RECOMMENDED_VELOCITY_SPREAD_MPS
    }
}

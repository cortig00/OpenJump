package com.openjump.app.encoder

import com.openjump.app.data.AthleteEncoderRecord
import com.openjump.app.data.sameEncoderLoad
import com.openjump.app.settings.MassUnit
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

enum class Guided1RmStage {
    NEED_FIRST_LOAD,
    NEED_MORE_LOADS,
    READY_PROFILE,
}

data class LiveGuided1RmStatus(
    val stage: Guided1RmStage,
    val points: List<LvpLoadPoint>,
    val profile: LvpComputationResult.Valid?,
    val velocitySpreadMps: Double,
    val suggestedNextLoadKg: Double?,
    val recommendedRepsText: String,
    val meetsQualityCriteria: Boolean,
)

/**
 * Pure-JVM state machine guiding an athlete through a scientific progressive Load–Velocity 1RM
 * ramp directly inside Live Encoder (Phase C).
 *
 * Quality criteria for completion:
 * - >= 3 distinct loads recorded today
 * - velocity spread >= 0.20 m/s across loads
 * - valid negative OLS slope with R² >= 0.90
 */
object LiveGuided1RmEngine {

    private const val MIN_QUALITY_LOADS = 3
    private const val MIN_QUALITY_SPREAD_MPS = 0.20
    private const val MIN_QUALITY_R2 = 0.90
    private const val KG_PER_LB = 0.45359237

    fun evaluate(
        exercise: EncoderExercise,
        savedRecords: List<AthleteEncoderRecord>,
        currentLoadKg: Double,
        bodyWeightKg: Double? = null,
        massUnit: MassUnit = MassUnit.KILOGRAM,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): LiveGuided1RmStatus {
        val todayPoints = LoadVelocityProfileEngine.aggregateByLoad(
            records = LoadVelocityProfileEngine.filterByWindow(
                records = savedRecords,
                exercise = exercise,
                window = LvpTimeWindow.TODAY,
                nowMillis = nowMs,
                zoneId = zoneId,
            ),
            exercise = exercise,
            athleteBodyWeightKg = bodyWeightKg,
        ).sortedBy { it.externalLoadKg }

        val spread = if (todayPoints.size >= 2) {
            (todayPoints.maxOf { it.bestMcvMps } - todayPoints.minOf { it.bestMcvMps }).coerceAtLeast(0.0)
        } else {
            0.0
        }

        val todayProfile = if (todayPoints.size >= 2) {
            LoadVelocityProfileEngine.compute(
                exercise = exercise,
                points = todayPoints,
                athleteBodyWeightKg = bodyWeightKg,
            ) as? LvpComputationResult.Valid
        } else {
            null
        }

        val meetsQuality = todayProfile != null &&
            todayPoints.size >= MIN_QUALITY_LOADS &&
            spread >= MIN_QUALITY_SPREAD_MPS &&
            (todayProfile.rSquared == null || todayProfile.rSquared >= MIN_QUALITY_R2)

        if (todayPoints.isEmpty()) {
            val historical = findHistoricalBaseline(exercise, savedRecords, bodyWeightKg, nowMs, zoneId)
            val suggested = if (historical != null && historical.estimatedExternal1RmKg > 0.0) {
                roundToPracticalLoad(historical.estimatedExternal1RmKg * 0.45, massUnit, exercise)
            } else {
                val safeLoad = currentLoadKg.takeIf { it.isFinite() } ?: 0.0
                val base = if (exercise == EncoderExercise.PULL_UP) {
                    safeLoad.coerceAtLeast(0.0)
                } else {
                    safeLoad.coerceAtLeast(20.0)
                }
                roundToPracticalLoad(base, massUnit, exercise)
            }
            return LiveGuided1RmStatus(
                stage = Guided1RmStage.NEED_FIRST_LOAD,
                points = emptyList(),
                profile = null,
                velocitySpreadMps = 0.0,
                suggestedNextLoadKg = suggested,
                recommendedRepsText = "2–3",
                meetsQualityCriteria = false,
            )
        }

        if (meetsQuality) {
            return LiveGuided1RmStatus(
                stage = Guided1RmStage.READY_PROFILE,
                points = todayPoints,
                profile = todayProfile,
                velocitySpreadMps = spread,
                suggestedNextLoadKg = null,
                recommendedRepsText = "",
                meetsQualityCriteria = true,
            )
        }

        val nextLoad = suggestNextRampLoad(
            exercise = exercise,
            points = todayPoints,
            profile = todayProfile,
            bodyWeightKg = bodyWeightKg,
            massUnit = massUnit,
        )
        val repsText = when {
            todayPoints.size == 1 -> "2"
            else -> "1–2"
        }
        return LiveGuided1RmStatus(
            stage = Guided1RmStage.NEED_MORE_LOADS,
            points = todayPoints,
            profile = todayProfile,
            velocitySpreadMps = spread,
            suggestedNextLoadKg = nextLoad,
            recommendedRepsText = repsText,
            meetsQualityCriteria = false,
        )
    }

    private fun suggestNextRampLoad(
        exercise: EncoderExercise,
        points: List<LvpLoadPoint>,
        profile: LvpComputationResult.Valid?,
        bodyWeightKg: Double?,
        massUnit: MassUnit,
    ): Double {
        val minStepKg = if (massUnit == MassUnit.KILOGRAM) 2.5 else 5.0 * KG_PER_LB
        if (points.size == 1) {
            val p1 = points.first()
            val rawNext = when {
                p1.bestMcvMps >= 0.85 -> {
                    val delta = (p1.externalLoadKg * 0.25).coerceAtLeast(if (exercise == EncoderExercise.PULL_UP) 5.0 else 10.0)
                    p1.externalLoadKg + delta
                }
                p1.bestMcvMps >= 0.58 -> {
                    val delta = (p1.externalLoadKg * 0.16).coerceAtLeast(if (exercise == EncoderExercise.PULL_UP) 5.0 else 7.5)
                    p1.externalLoadKg + delta
                }
                else -> {
                    // Athlete started heavy -> step down cleanly to capture fast end without risky maxing
                    (p1.externalLoadKg * 0.75).coerceAtLeast(if (exercise == EncoderExercise.PULL_UP) 0.0 else 20.0)
                }
            }
            val rounded = roundToPracticalLoad(rawNext, massUnit, exercise)
            return if (sameEncoderLoad(rounded, p1.externalLoadKg)) {
                roundToPracticalLoad(p1.externalLoadKg + minStepKg * 2.0, massUnit, exercise)
            } else {
                rounded
            }
        }

        if (profile != null && profile.estimatedTotal1RmKg > 0.0) {
            val estTotal = profile.estimatedTotal1RmKg
            val bwOffset = if (exercise == EncoderExercise.PULL_UP && bodyWeightKg != null && bodyWeightKg > 0.0) {
                bodyWeightKg
            } else {
                0.0
            }
            // Safe submaximal target ladder: 55%, 70%, 80%, 85% 1RM — pick first untested bracket
            val candidatesPct = listOf(0.80, 0.70, 0.55, 0.85)
            for (pct in candidatesPct) {
                val targetExternal = (estTotal * pct - bwOffset).coerceAtLeast(
                    if (exercise == EncoderExercise.PULL_UP) 0.0 else 20.0,
                )
                val rounded = roundToPracticalLoad(targetExternal, massUnit, exercise)
                val distinctEnough = points.none { abs(it.externalLoadKg - rounded) < minStepKg * 1.5 }
                if (distinctEnough) return rounded
            }
        }

        // Fallback: step cleanly above current max load
        val maxLoad = points.maxOf { it.externalLoadKg }
        val step = (maxLoad * 0.12).coerceAtLeast(if (exercise == EncoderExercise.PULL_UP) 5.0 else 7.5)
        return roundToPracticalLoad(maxLoad + step, massUnit, exercise)
    }

    private fun findHistoricalBaseline(
        exercise: EncoderExercise,
        savedRecords: List<AthleteEncoderRecord>,
        bodyWeightKg: Double?,
        nowMs: Long,
        zoneId: ZoneId,
    ): LvpComputationResult.Valid? {
        for (window in listOf(LvpTimeWindow.DAYS_30, LvpTimeWindow.ALL)) {
            val pts = LoadVelocityProfileEngine.aggregateByLoad(
                records = LoadVelocityProfileEngine.filterByWindow(savedRecords, exercise, window, nowMs, zoneId),
                exercise = exercise,
                athleteBodyWeightKg = bodyWeightKg,
            )
            if (pts.size < 2) continue
            val res = LoadVelocityProfileEngine.compute(exercise, pts, athleteBodyWeightKg = bodyWeightKg)
            if (res is LvpComputationResult.Valid) return res
        }
        return null
    }

    internal fun roundToPracticalLoad(
        loadKg: Double,
        massUnit: MassUnit,
        exercise: EncoderExercise,
    ): Double {
        val minLoad = if (exercise == EncoderExercise.PULL_UP) 0.0 else 20.0
        if (!loadKg.isFinite()) return minLoad
        val clamped = loadKg.coerceAtLeast(minLoad)
        return when (massUnit) {
            MassUnit.KILOGRAM -> ((clamped / 2.5).roundToInt() * 2.5).coerceAtLeast(minLoad)
            MassUnit.POUND -> {
                val lb = clamped / KG_PER_LB
                val roundedLb = (lb / 5.0).roundToInt() * 5.0
                (roundedLb * KG_PER_LB).coerceAtLeast(minLoad)
            }
        }
    }
}

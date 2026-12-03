package com.openjump.app.encoder

import com.openjump.app.data.AthleteEncoderRecord
import com.openjump.app.data.sameEncoderLoad
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

enum class LiveReadinessStatus {
    FAST,
    NORMAL,
    FATIGUED,
}

data class LiveReadinessEstimate(
    val expectedVelocityMps: Double,
    val estimatedPercent1Rm: Int,
    val baseline1RmKg: Double,
    val deltaMps: Double?,
    val status: LiveReadinessStatus?,
)

data class LiveTodayProfileEstimate(
    val estimated1RmKg: Double,
    val rSquared: Double?,
    val loadCount: Int,
)

enum class LiveZoneCueKind {
    NONE,
    IN_ZONE,
    TOO_FAST_ADD_LOAD,
    TOO_SLOW_REDUCE_LOAD,
}

/** One completed set saved earlier today for the active exercise (Phase A). */
data class LiveTodaySetEntry(
    val setNumber: Int,
    val loadKg: Double,
    val bestMcvMps: Double,
    /** Signed % change vs the first set today at the same load (null on first set at this load). */
    val deltaVsFirstSameLoadPercent: Double?,
)

/** Compact summary of today's completed sets for the active exercise (Phase A). */
data class LiveTodaySessionSummary(
    val sets: List<LiveTodaySetEntry>,
    /** Signed % change between the latest and first set today at [currentLoadKg] (when >=2 sets). */
    val interSetDeltaPercentAtCurrentLoad: Double?,
)

/**
 * Pure-JVM bridge connecting live VBT sets with the athlete's saved Load–Velocity Profile
 * ([LoadVelocityProfileEngine]).
 *
 * Feature #1 (Live 1RM Context) & Feature #4 (Target Zone Coaching Cue) live here so they are
 * 100% unit-testable and cleanly isolatable.
 */
object LiveLvpContext {

    private const val READINESS_THRESHOLD_MPS = 0.04
    private const val ZONE_OVER_MARGIN_MPS = 0.05
    private const val ZONE_UNDER_MARGIN_MPS = 0.04

    /**
     * Computes expected velocity & ~%1RM for [currentLoadKg] from the athlete's recent 30-day
     * profile (or ALL history if 30-day is unavailable), and evaluates today's readiness delta once
     * [firstRepMcvMps] is observed.
     */
    fun evaluateReadiness(
        exercise: EncoderExercise,
        currentLoadKg: Double,
        firstRepMcvMps: Double?,
        savedRecords: List<AthleteEncoderRecord>,
        bodyWeightKg: Double? = null,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): LiveReadinessEstimate? {
        val baseline = computeBestBaselineProfile(exercise, savedRecords, bodyWeightKg, nowMs, zoneId)
            ?: return null
        val expectedVel = baseline.predictedVelocityAtExternalLoad(currentLoadKg)
        if (!expectedVel.isFinite() || expectedVel <= 0.05) return null
        val effectiveLoad = if (exercise == EncoderExercise.PULL_UP && bodyWeightKg != null && bodyWeightKg > 0.0) {
            bodyWeightKg + currentLoadKg
        } else {
            currentLoadKg
        }
        val pct1Rm = if (baseline.estimatedTotal1RmKg > 0.0) {
            ((effectiveLoad / baseline.estimatedTotal1RmKg) * 100.0).roundToInt().coerceIn(20, 120)
        } else {
            return null
        }

        val delta = firstRepMcvMps?.let { it - expectedVel }
        val status = delta?.let { d ->
            when {
                d >= READINESS_THRESHOLD_MPS -> LiveReadinessStatus.FAST
                d <= -READINESS_THRESHOLD_MPS -> LiveReadinessStatus.FATIGUED
                else -> LiveReadinessStatus.NORMAL
            }
        }
        return LiveReadinessEstimate(
            expectedVelocityMps = expectedVel,
            estimatedPercent1Rm = pct1Rm,
            baseline1RmKg = baseline.estimatedExternal1RmKg,
            deltaMps = delta,
            status = status,
        )
    }

    /**
     * Computes today's live 1RM estimate combining today's saved sets with an optional unsaved
     * in-progress [pendingLoadKg] / [pendingBestMcvMps] (so the athlete sees their 1RM curve update
     * live on the Summary card during a progressive ramp test before even tapping Save).
     */
    fun evaluateTodayLive1Rm(
        exercise: EncoderExercise,
        savedRecords: List<AthleteEncoderRecord>,
        pendingLoadKg: Double?,
        pendingBestMcvMps: Double?,
        bodyWeightKg: Double? = null,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): LiveTodayProfileEstimate? {
        val combined = buildList {
            addAll(savedRecords)
            if (pendingLoadKg != null && pendingBestMcvMps != null &&
                pendingLoadKg.isFinite() && pendingBestMcvMps.isFinite() && pendingBestMcvMps > 0.0
            ) {
                add(
                    AthleteEncoderRecord(
                        sessionId = -1L,
                        exercise = exercise.name,
                        loadKg = pendingLoadKg,
                        bestMcv = pendingBestMcvMps,
                        dateTime = nowMs,
                    ),
                )
            }
        }
        val todayPoints = selectPoints(
            records = combined,
            exercise = exercise,
            window = LvpTimeWindow.TODAY,
            bodyWeightKg = bodyWeightKg,
            nowMs = nowMs,
            zoneId = zoneId,
        )
        if (todayPoints.size < 2) return null
        val result = LoadVelocityProfileEngine.compute(
            exercise = exercise,
            points = todayPoints,
            athleteBodyWeightKg = bodyWeightKg,
        ) as? LvpComputationResult.Valid ?: return null
        return LiveTodayProfileEstimate(
            estimated1RmKg = result.estimatedExternal1RmKg,
            rSquared = result.rSquared,
            loadCount = result.points.size,
        )
    }

    /** Evaluates whether the set's best rep landed inside, above, or below a configured VBT velocity zone. */
    fun evaluateZoneCue(
        bestMcvMps: Double?,
        minVelocityMps: Double?,
        maxVelocityMps: Double?,
    ): LiveZoneCueKind {
        if (bestMcvMps == null || minVelocityMps == null || maxVelocityMps == null) return LiveZoneCueKind.NONE
        if (maxVelocityMps <= minVelocityMps) return LiveZoneCueKind.NONE
        return when {
            bestMcvMps > maxVelocityMps + ZONE_OVER_MARGIN_MPS -> LiveZoneCueKind.TOO_FAST_ADD_LOAD
            bestMcvMps < minVelocityMps - ZONE_UNDER_MARGIN_MPS -> LiveZoneCueKind.TOO_SLOW_REDUCE_LOAD
            else -> LiveZoneCueKind.IN_ZONE
        }
    }

    private fun computeBestBaselineProfile(
        exercise: EncoderExercise,
        savedRecords: List<AthleteEncoderRecord>,
        bodyWeightKg: Double?,
        nowMs: Long,
        zoneId: ZoneId,
    ): LvpComputationResult.Valid? {
        for (window in listOf(LvpTimeWindow.DAYS_30, LvpTimeWindow.ALL)) {
            val pts = selectPoints(
                records = savedRecords,
                exercise = exercise,
                window = window,
                bodyWeightKg = bodyWeightKg,
                nowMs = nowMs,
                zoneId = zoneId,
            )
            if (pts.size < 2) continue
            val computed = LoadVelocityProfileEngine.compute(
                exercise = exercise,
                points = pts,
                athleteBodyWeightKg = bodyWeightKg,
            )
            if (computed is LvpComputationResult.Valid &&
                abs(computed.slopeMpsPerKg) > 1e-4 &&
                computed.estimatedExternal1RmKg > 0.0
            ) {
                return computed
            }
        }
        return null
    }

    private fun selectPoints(
        records: List<AthleteEncoderRecord>,
        exercise: EncoderExercise,
        window: LvpTimeWindow,
        bodyWeightKg: Double?,
        nowMs: Long,
        zoneId: ZoneId,
    ): List<LvpLoadPoint> = LoadVelocityProfileEngine.aggregateByLoad(
        records = LoadVelocityProfileEngine.filterByWindow(
            records = records,
            exercise = exercise,
            window = window,
            nowMillis = nowMs,
            zoneId = zoneId,
        ),
        exercise = exercise,
        athleteBodyWeightKg = bodyWeightKg,
    )

    /** True if today's records already contain a distinct load from [currentLoadKg]. */
    fun hasDistinctLoadToday(
        exercise: EncoderExercise,
        currentLoadKg: Double,
        savedRecords: List<AthleteEncoderRecord>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        val pts = selectPoints(
            records = savedRecords,
            exercise = exercise,
            window = LvpTimeWindow.TODAY,
            bodyWeightKg = null,
            nowMs = nowMs,
            zoneId = zoneId,
        )
        return pts.any { !sameEncoderLoad(it.externalLoadKg, currentLoadKg) }
    }

    /**
     * Builds the chronological strip of sets saved today for [exercise] and computes signed
     * inter-set velocity fatigue (%) whenever the athlete repeats the same load (Phase A).
     */
    fun summarizeTodaySets(
        exercise: EncoderExercise,
        savedRecords: List<AthleteEncoderRecord>,
        currentLoadKg: Double,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): LiveTodaySessionSummary {
        val todayRecords = LoadVelocityProfileEngine.filterByWindow(
            records = savedRecords,
            exercise = exercise,
            window = LvpTimeWindow.TODAY,
            nowMillis = nowMs,
            zoneId = zoneId,
        ).sortedWith(compareBy<AthleteEncoderRecord> { it.dateTime }.thenBy { it.sessionId })

        if (todayRecords.isEmpty()) {
            return LiveTodaySessionSummary(sets = emptyList(), interSetDeltaPercentAtCurrentLoad = null)
        }

        val firstMcvPerLoad = mutableListOf<Pair<Double, Double>>()
        val entries = todayRecords.mapIndexed { idx, record ->
            val baselineMcv = firstMcvPerLoad.firstOrNull { (load, _) ->
                sameEncoderLoad(load, record.loadKg)
            }?.second
            val deltaPct = if (baselineMcv != null && baselineMcv > 1e-6) {
                ((record.bestMcv - baselineMcv) / baselineMcv) * 100.0
            } else {
                firstMcvPerLoad += record.loadKg to record.bestMcv
                null
            }
            LiveTodaySetEntry(
                setNumber = idx + 1,
                loadKg = record.loadKg,
                bestMcvMps = record.bestMcv,
                deltaVsFirstSameLoadPercent = deltaPct,
            )
        }

        val sameAsCurrent = todayRecords.filter { sameEncoderLoad(it.loadKg, currentLoadKg) }
        val interSetDelta = if (sameAsCurrent.size >= 2 && sameAsCurrent.first().bestMcv > 1e-6) {
            ((sameAsCurrent.last().bestMcv - sameAsCurrent.first().bestMcv) / sameAsCurrent.first().bestMcv) * 100.0
        } else {
            null
        }
        return LiveTodaySessionSummary(
            sets = entries,
            interSetDeltaPercentAtCurrentLoad = interSetDelta,
        )
    }
}

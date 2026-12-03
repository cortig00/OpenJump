package com.openjump.app.encoder

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object RepetitionSegmenter {
    private const val MAXIMUM_VELOCITY_ENTER_MPS = 0.15

    /**
     * Minimum phase displacement for concentric-first lifts (Deadlift, Pull-up) so bar-slack
     * pre-tensioning and floor-drop plate bounces (2–8 cm) do not create phantom phases or shift
     * UP→DOWN pairing. Eccentric-first lifts (Bench Press, Squat) keep `config.minimumPhaseDisplacementM`.
     */
    private const val CONCENTRIC_FIRST_MIN_DISPLACEMENT_M = 0.12

    /** Minimum vertical pull displacement for Olympic lifts (Clean / Snatch) to reject plate bounces & setup fidgets. */
    private const val OLYMPIC_CLEAN_MIN_PULL_DISPLACEMENT_M = 0.30
    private const val OLYMPIC_SNATCH_MIN_PULL_DISPLACEMENT_M = 0.40

    /** Minimum peak vertical velocity (m/s) required for an explosive Olympic pull. */
    private const val OLYMPIC_MIN_PULL_PEAK_VELOCITY_MPS = 0.55

    /** Maximum brief scoop/transition dip merged into a single continuous Olympic pull. */
    private const val OLYMPIC_SCOOP_MAX_DIP_DURATION_US = 120_000L
    private const val OLYMPIC_SCOOP_MAX_GAP_US = 180_000L
    private const val OLYMPIC_SCOOP_MAX_DIP_DISPLACEMENT_M = 0.06
    private const val OLYMPIC_SCOOP_MIN_HIGHER_APEX_M = 0.05
    private const val OLYMPIC_SCOOP_MIN_SECOND_PULL_VELOCITY_RATIO = 0.75

    /**
     * Bar must return near the previous pull's starting zone (or descend deeply enough after the
     * catch window) before a subsequent upward movement can be counted as a new Olympic pull.
     * This absorbs deep full-squat catches (~40–55% ROM drop within ~0.5–0.9 s) and their stand-up
     * recovery without blocking chained reps or floor-to-hang transitions.
     */
    private const val OLYMPIC_RETURN_DESCENT_ROM_FRACTION = 0.55
    private const val OLYMPIC_RETURN_LARGE_DESCENT_ROM_FRACTION = 0.72
    private const val OLYMPIC_RETURN_DESCENT_MIN_ELAPSED_US = 1_000_000L
    private const val OLYMPIC_START_ZONE_ROM_FRACTION = 0.35

    data class StationaryInterval(val startSample: Int, val endSample: Int)

    data class Segmentation(
        val repetitions: List<Pair<MovementPhase, MovementPhase>>,
        val stationaryIntervals: List<StationaryInterval>,
        val velocityEnterMps: Double,
        val velocityExitMps: Double,
    )

    private data class Run(
        val direction: MovementDirection,
        val start: Int,
        val end: Int,
    )

    fun segment(
        exercise: EncoderExercise,
        samples: List<EncoderSample>,
        config: EncoderAnalysisConfig,
    ): Segmentation {
        val velocities = samples.mapNotNull { it.verticalVelocityMps }
        if (velocities.isEmpty()) return Segmentation(
            emptyList(),
            emptyList(),
            config.minimumVelocityMps,
            config.minimumVelocityMps * config.exitRatio,
        )
        val lowMotionLimit = percentile(velocities.map(::abs), 0.25)
        val lowMotion = velocities.filter { abs(it) <= lowMotionLimit }
        val sigmaLowMotion = 1.4826 * mad(lowMotion)
        // In continuous multi-rep sets with little or no rest between reps, the lowest 25% of |v|
        // contains genuine movement near turnarounds rather than stationary noise. Estimate
        // high-frequency noise from second differences (which cancel both velocity and constant
        // acceleration) and take the smaller estimate so fatigued grinding reps are never masked.
        val sigmaHighFreq = if (velocities.size >= 5) {
            val secondDiffs = List(velocities.size - 2) { i ->
                velocities[i + 2] - 2.0 * velocities[i + 1] + velocities[i]
            }
            1.4826 * mad(secondDiffs) / sqrt(6.0)
        } else {
            sigmaLowMotion
        }
        val sigmaNoise = min(sigmaLowMotion, sigmaHighFreq)
        val enter = max(config.minimumVelocityMps, config.noiseMultiplier * sigmaNoise)
            .coerceAtMost(max(config.minimumVelocityMps, MAXIMUM_VELOCITY_ENTER_MPS))
        val exit = enter * config.exitRatio
        val medianDelta = medianLong(
            samples.mapNotNull { it.physicalTimeUs }.zipWithNext { a, b -> b - a },
        ) ?: config.minimumDirectionHoldUs
        val holdUs = max(config.minimumDirectionHoldUs, 2L * medianDelta)
        val rawRuns = directionalRuns(samples, enter, exit, holdUs)
        val stationary = stationaryIntervals(samples, exit, config.stationaryDurationUs)
        if (exercise.movementPattern == EncoderMovementPattern.OLYMPIC_PULL) {
            val olympicPairs = segmentOlympicPull(exercise, samples, rawRuns, config)
            return Segmentation(olympicPairs, stationary, enter, exit)
        }
        val minPhaseDisplacementM = if (exercise.eccentricFirst) {
            config.minimumPhaseDisplacementM
        } else {
            max(config.minimumPhaseDisplacementM, CONCENTRIC_FIRST_MIN_DISPLACEMENT_M)
        }
        val runs = rawRuns.filter { phaseIsLargeEnough(it, samples, config, minPhaseDisplacementM) }

        val expectedFirst = if (exercise.eccentricFirst) MovementDirection.DOWN else MovementDirection.UP
        val expectedSecond = if (exercise.eccentricFirst) MovementDirection.UP else MovementDirection.DOWN
        val pairs = mutableListOf<Pair<MovementPhase, MovementPhase>>()
        var index = 0
        while (index < runs.size - 1) {
            val first = runs[index]
            val second = runs[index + 1]
            if (first.direction == expectedFirst && second.direction == expectedSecond) {
                val firstPhase = MovementPhase(first.direction, first.start, first.end)
                val secondPhase = MovementPhase(second.direction, second.start, second.end)
                pairs += if (exercise.eccentricFirst) {
                    firstPhase to secondPhase
                } else {
                    secondPhase to firstPhase
                }
                index += 2
            } else {
                index += 1
            }
        }
        // For concentric-first lifts (Deadlift / Pull-up), if the final rep's ascent completed
        // cleanly but the clip ended or tracking dropped mid-descent (partial DOWN >= config min),
        // close the final repetition with that partial descent instead of discarding the rep.
        if (!exercise.eccentricFirst && index == runs.size - 1) {
            val trailing = runs[index]
            if (trailing.direction == MovementDirection.UP) {
                val partialDescent = rawRuns.firstOrNull { candidate ->
                    candidate.direction == MovementDirection.DOWN &&
                        candidate.start > trailing.end &&
                        phaseIsLargeEnough(candidate, samples, config, config.minimumPhaseDisplacementM)
                }
                if (partialDescent != null) {
                    val eccentricPhase = MovementPhase(partialDescent.direction, partialDescent.start, partialDescent.end)
                    val concentricPhase = MovementPhase(trailing.direction, trailing.start, trailing.end)
                    pairs += eccentricPhase to concentricPhase
                }
            }
        }
        return Segmentation(pairs, stationary, enter, exit)
    }

    /**
     * Generic Olympic pull segmentation (Clean / Snatch — floor or hang, power or squat catch,
     * single drop or chained reps).
     *
     * Identifies genuine explosive upward pulls (`concentricPhase`) while:
     * 1. Merging brief scoop / double-knee-bend micro-dips that lead into a higher second-pull apex.
     * 2. Absorbing catch dips (`DOWN₁`) and overhead/front-squat stand-up recoveries (`UP₂`) without
     *    emitting phantom repetitions until the bar genuinely returns toward the starting zone.
     * 3. Rejecting bumper-plate bounces and slow repositioning moves via displacement + peak velocity.
     * 4. Pairing each pull with the main subsequent descent (`eccentricPhase`) so every repetition
     *    satisfies the canonical non-overlapping `concentricEnd < eccentricStart` contract.
     */
    private fun segmentOlympicPull(
        exercise: EncoderExercise,
        samples: List<EncoderSample>,
        rawRuns: List<Run>,
        config: EncoderAnalysisConfig,
    ): List<Pair<MovementPhase, MovementPhase>> {
        if (rawRuns.isEmpty()) return emptyList()
        val mergedRuns = mergeScoopInterruptions(rawRuns, samples)
        val minPullDisplacementM = max(
            config.minimumPhaseDisplacementM,
            if (exercise == EncoderExercise.SNATCH) {
                OLYMPIC_SNATCH_MIN_PULL_DISPLACEMENT_M
            } else {
                OLYMPIC_CLEAN_MIN_PULL_DISPLACEMENT_M
            },
        )

        val acceptedPulls = mutableListOf<Run>()
        var lastPullStartY = 0.0
        var lastPullApexY = 0.0
        var lastPullRom = 0.0
        var lastPullEndTimeUs: Long? = null
        var returnedToStartZone = true

        for (run in mergedRuns) {
            if (run.direction == MovementDirection.DOWN) {
                if (acceptedPulls.isNotEmpty() && !returnedToStartZone) {
                    val runMinY = minPositionInRun(run, samples)
                    val runStartY = maxPositionInRun(run, samples)
                    val runEndTimeUs = samples[run.end].physicalTimeUs
                    val elapsedSincePullUs = if (runEndTimeUs != null && lastPullEndTimeUs != null) {
                        runEndTimeUs - lastPullEndTimeUs
                    } else {
                        Long.MAX_VALUE
                    }
                    val descentFromApex = if (runMinY != null) lastPullApexY - runMinY else 0.0
                    val runDrop = if (runMinY != null && runStartY != null) runStartY - runMinY else 0.0
                    val reachedStartZone = runMinY != null &&
                        runMinY <= lastPullStartY + lastPullRom * OLYMPIC_START_ZONE_ROM_FRACTION
                    val veryLargeDescent = descentFromApex >= lastPullRom * OLYMPIC_RETURN_LARGE_DESCENT_ROM_FRACTION &&
                        runDrop >= lastPullRom * OLYMPIC_RETURN_DESCENT_ROM_FRACTION
                    val settledResetDescent = elapsedSincePullUs >= OLYMPIC_RETURN_DESCENT_MIN_ELAPSED_US &&
                        descentFromApex >= lastPullRom * OLYMPIC_RETURN_DESCENT_ROM_FRACTION &&
                        runDrop >= lastPullRom * (OLYMPIC_RETURN_DESCENT_ROM_FRACTION * 0.85)
                    if (reachedStartZone || veryLargeDescent || settledResetDescent) {
                        returnedToStartZone = true
                    }
                }
                continue
            }

            // UP run: only consider as a new Olympic pull once the bar has returned to the start zone.
            if (!returnedToStartZone) {
                // Also verify whether samples between the previous pull apex and this UP dipped into start zone
                // even if no explicit DOWN run was emitted (e.g. brief tracking dropout during bar drop).
                val startY = minPositionInRun(run, samples)
                if (startY != null && startY <= lastPullStartY + lastPullRom * OLYMPIC_START_ZONE_ROM_FRACTION) {
                    returnedToStartZone = true
                } else {
                    continue
                }
            }

            if (isOlympicPullCandidate(run, samples, config, minPullDisplacementM)) {
                val startY = minPositionInRun(run, samples) ?: continue
                val apexY = maxPositionInRun(run, samples) ?: continue
                acceptedPulls += run
                lastPullStartY = startY
                lastPullApexY = apexY
                lastPullRom = (apexY - startY).coerceAtLeast(minPullDisplacementM)
                lastPullEndTimeUs = samples[run.end].physicalTimeUs
                returnedToStartZone = false
            }
        }

        if (acceptedPulls.isEmpty()) return emptyList()

        val pairs = mutableListOf<Pair<MovementPhase, MovementPhase>>()
        for (i in acceptedPulls.indices) {
            val pull = acceptedPulls[i]
            val nextPullStart = acceptedPulls.getOrNull(i + 1)?.start ?: samples.size
            val concentricPhase = MovementPhase(MovementDirection.UP, pull.start, pull.end)

            // Choose the largest valid DOWN run between this pull's apex and the next pull's start
            // (typically the full bar drop/lowering, or the catch dip if the clip stops overhead).
            val candidateDowns = rawRuns.filter { candidate ->
                candidate.direction == MovementDirection.DOWN &&
                    candidate.start > pull.end &&
                    candidate.end < nextPullStart &&
                    phaseIsLargeEnough(candidate, samples, config, config.minimumPhaseDisplacementM)
            }
            val bestDown = candidateDowns.maxByOrNull { runDisplacementM(it, samples) }
                ?: rawRuns.firstOrNull { candidate ->
                    candidate.direction == MovementDirection.DOWN &&
                        candidate.start > pull.end &&
                        candidate.end < nextPullStart
                }

            val eccentricPhase = when {
                bestDown != null -> MovementPhase(MovementDirection.DOWN, bestDown.start, bestDown.end)
                pull.end + 1 < nextPullStart -> MovementPhase(
                    MovementDirection.DOWN,
                    pull.end + 1,
                    (nextPullStart - 1).coerceAtLeast(pull.end + 1),
                )
                else -> null
            }
            if (eccentricPhase != null) {
                // Returned pair is always eccentric to concentric, matching segment()'s contract.
                pairs += eccentricPhase to concentricPhase
            }
        }
        return pairs
    }

    private fun mergeScoopInterruptions(runs: List<Run>, samples: List<EncoderSample>): List<Run> {
        if (runs.size < 3) return runs
        val result = mutableListOf<Run>()
        var i = 0
        while (i < runs.size) {
            var current = runs[i]
            while (current.direction == MovementDirection.UP && i + 2 < runs.size) {
                val dip = runs[i + 1]
                val nextUp = runs[i + 2]
                if (dip.direction == MovementDirection.DOWN && nextUp.direction == MovementDirection.UP) {
                    val currentEndTime = samples[current.end].physicalTimeUs
                    val dipStartTime = samples[dip.start].physicalTimeUs
                    val dipEndTime = samples[dip.end].physicalTimeUs
                    val nextUpStartTime = samples[nextUp.start].physicalTimeUs
                    val dipDurationUs = if (dipStartTime != null && dipEndTime != null) dipEndTime - dipStartTime else Long.MAX_VALUE
                    val totalGapUs = if (currentEndTime != null && nextUpStartTime != null) nextUpStartTime - currentEndTime else Long.MAX_VALUE
                    val dipDisp = runDisplacementM(dip, samples)
                    val prevApex = maxPositionInRun(current, samples)
                    val nextApex = maxPositionInRun(nextUp, samples)
                    val currentPeakVy = peakVelocityInRun(current, samples)
                    val nextPeakVy = peakVelocityInRun(nextUp, samples)
                    val isBriefScoop = totalGapUs <= OLYMPIC_SCOOP_MAX_GAP_US &&
                        dipDurationUs <= OLYMPIC_SCOOP_MAX_DIP_DURATION_US &&
                        dipDisp <= OLYMPIC_SCOOP_MAX_DIP_DISPLACEMENT_M &&
                        prevApex != null && nextApex != null &&
                        nextApex > prevApex + OLYMPIC_SCOOP_MIN_HIGHER_APEX_M &&
                        currentPeakVy != null && nextPeakVy != null &&
                        nextPeakVy >= max(
                            OLYMPIC_MIN_PULL_PEAK_VELOCITY_MPS,
                            currentPeakVy * OLYMPIC_SCOOP_MIN_SECOND_PULL_VELOCITY_RATIO,
                        )
                    if (isBriefScoop) {
                        current = Run(MovementDirection.UP, current.start, nextUp.end)
                        i += 2
                        continue
                    }
                }
                break
            }
            result += current
            i += 1
        }
        return result
    }

    private fun isOlympicPullCandidate(
        run: Run,
        samples: List<EncoderSample>,
        config: EncoderAnalysisConfig,
        minPullDisplacementM: Double,
    ): Boolean {
        val startTime = samples[run.start].physicalTimeUs ?: return false
        val endTime = samples[run.end].physicalTimeUs ?: return false
        if (endTime - startTime < config.minimumPhaseDurationUs) return false
        val startPos = minPositionInRun(run, samples) ?: return false
        val endPos = maxPositionInRun(run, samples) ?: return false
        if (endPos - startPos < minPullDisplacementM) return false
        val peakVy = (run.start..run.end).mapNotNull { samples[it].verticalVelocityMps }.maxOrNull() ?: return false
        return peakVy >= OLYMPIC_MIN_PULL_PEAK_VELOCITY_MPS
    }

    private fun runDisplacementM(run: Run, samples: List<EncoderSample>): Double {
        val minY = minPositionInRun(run, samples) ?: return 0.0
        val maxY = maxPositionInRun(run, samples) ?: return 0.0
        return (maxY - minY).coerceAtLeast(0.0)
    }

    private fun minPositionInRun(run: Run, samples: List<EncoderSample>): Double? =
        (run.start..run.end).mapNotNull { samples[it].verticalPositionM }.minOrNull()

    private fun maxPositionInRun(run: Run, samples: List<EncoderSample>): Double? =
        (run.start..run.end).mapNotNull { samples[it].verticalPositionM }.maxOrNull()

    private fun peakVelocityInRun(run: Run, samples: List<EncoderSample>): Double? =
        (run.start..run.end).mapNotNull { samples[it].verticalVelocityMps }.maxOrNull()

    private fun stationaryIntervals(
        samples: List<EncoderSample>,
        velocityExitMps: Double,
        minimumDurationUs: Long,
    ): List<StationaryInterval> {
        val result = mutableListOf<StationaryInterval>()
        var start = -1
        fun close(end: Int) {
            if (start < 0 || end < start) return
            val startTime = samples[start].physicalTimeUs
            val endTime = samples[end].physicalTimeUs
            val positions = samples.subList(start, end + 1).mapNotNull { it.verticalPositionM }
            if (startTime != null && endTime != null && endTime - startTime >= minimumDurationUs &&
                positions.isNotEmpty() && positions.max() - positions.min() <= 0.01) {
                result += StationaryInterval(start, end)
            }
            start = -1
        }
        samples.indices.forEach { index ->
            val velocity = samples[index].verticalVelocityMps
            val stationary = velocity != null && abs(velocity) <= velocityExitMps
            if (stationary && start < 0) start = index
            if (!stationary && start >= 0) close(index - 1)
        }
        if (start >= 0) close(samples.lastIndex)
        return result
    }

    /** Returned pair is always eccentric to concentric, independent of exercise order. */
    private fun directionalRuns(
        samples: List<EncoderSample>,
        enter: Double,
        exit: Double,
        holdUs: Long,
    ): List<Run> {
        val runs = mutableListOf<Run>()
        var current: MovementDirection? = null
        var currentStart = -1
        var lastActive = -1
        var candidate: MovementDirection? = null
        var candidateStart = -1

        fun directionAt(index: Int): MovementDirection? {
            val velocity = samples[index].verticalVelocityMps ?: return null
            return when {
                velocity >= enter -> MovementDirection.UP
                velocity <= -enter -> MovementDirection.DOWN
                else -> null
            }
        }

        for (index in samples.indices) {
            val time = samples[index].physicalTimeUs ?: continue
            val strong = directionAt(index)
            if (current == null) {
                if (strong == null) {
                    candidate = null
                    continue
                }
                if (candidate != strong) {
                    candidate = strong
                    candidateStart = index
                }
                val startTime = samples[candidateStart].physicalTimeUs ?: time
                if (time - startTime >= holdUs) {
                    current = strong
                    currentStart = candidateStart
                    lastActive = index
                    candidate = null
                }
                continue
            }

            val velocity = samples[index].verticalVelocityMps
            if (velocity != null && ((current == MovementDirection.UP && velocity >= exit) ||
                    (current == MovementDirection.DOWN && velocity <= -exit))) {
                lastActive = index
            }

            if (strong == null || strong == current) {
                candidate = null
                continue
            }
            if (candidate != strong) {
                candidate = strong
                candidateStart = index
            }
            val candidateTime = samples[candidateStart].physicalTimeUs ?: time
            if (time - candidateTime >= holdUs) {
                if (lastActive >= currentStart) runs += Run(current, currentStart, lastActive)
                current = strong
                currentStart = candidateStart
                lastActive = index
                candidate = null
            }
        }
        if (current != null && lastActive >= currentStart) runs += Run(current, currentStart, lastActive)
        return runs
    }

    private fun phaseIsLargeEnough(
        run: Run,
        samples: List<EncoderSample>,
        config: EncoderAnalysisConfig,
        minimumDisplacementM: Double = config.minimumPhaseDisplacementM,
    ): Boolean {
        val startTime = samples[run.start].physicalTimeUs ?: return false
        val endTime = samples[run.end].physicalTimeUs ?: return false
        val startPosition = samples[run.start].verticalPositionM ?: return false
        val endPosition = samples[run.end].verticalPositionM ?: return false
        return endTime - startTime >= config.minimumPhaseDurationUs &&
            abs(endPosition - startPosition) >= minimumDisplacementM
    }

    private fun percentile(values: List<Double>, fraction: Double): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        return sorted[((sorted.lastIndex * fraction).toInt()).coerceIn(0, sorted.lastIndex)]
    }

    private fun mad(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val center = median(values)
        return median(values.map { abs(it - center) })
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

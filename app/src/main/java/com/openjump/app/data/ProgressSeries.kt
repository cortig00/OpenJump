package com.openjump.app.data

/** A point refers to its root and (for bilateral comparisons) the exact child attempt. */
data class ProgressPoint(
    val assessmentId: Long,
    val attemptOrdinal: Int,
    val dateTime: Long,
    val value: Double,
    val fromBilateral: Boolean,
)

/** PR spans all eligible history; only the latest [points] are plotted. */
data class ProgressSeries(
    val condition: PersonalRecordSeries,
    val points: List<ProgressPoint>,
    val totalCount: Int,
    val personalBest: PersonalRecord,
)

const val PROGRESS_POINT_LIMIT = 50

/**
 * Variability of exactly the plotted points: the latest `min(total, PROGRESS_POINT_LIMIT)` ones.
 * It is deliberately not the all-time history, and it never touches the all-time personal best.
 */
fun progressVariability(points: List<ProgressPoint>): SeriesVariability? =
    seriesVariability(points.map { it.value })

/** Normalize elapsed time to [0, 1] without overflowing Long subtraction. */
fun progressXPositions(times: List<Long>): List<Float> {
    if (times.isEmpty()) return emptyList()
    val first = times.first().toDouble()
    val span = times.last().toDouble() - first
    return if (span == 0.0) List(times.size) { 0.5f }
    else times.map { ((it.toDouble() - first) / span).toFloat().coerceIn(0f, 1f) }
}

/** The same eligibility, grouping and chronological tie-break as Personal Records (single-pass). */
fun buildProgressSeries(
    candidates: List<PersonalRecordCandidate>,
    pointLimit: Int = PROGRESS_POINT_LIMIT,
): List<ProgressSeries> {
    require(pointLimit > 0)
    if (candidates.isEmpty()) return emptyList()
    // Skip O(N log N) copy/sort when candidates arrive already sorted by Room.
    var alreadySorted = true
    for (i in 1 until candidates.size) {
        val prev = candidates[i - 1]
        val curr = candidates[i]
        val cmp = when {
            prev.dateTime != curr.dateTime -> prev.dateTime.compareTo(curr.dateTime)
            prev.assessmentId != curr.assessmentId -> prev.assessmentId.compareTo(curr.assessmentId)
            else -> prev.attemptOrdinal.compareTo(curr.attemptOrdinal)
        }
        if (cmp > 0) {
            alreadySorted = false
            break
        }
    }
    val ordered = if (alreadySorted) {
        candidates
    } else {
        candidates.sortedWith(
            compareBy<PersonalRecordCandidate> { it.dateTime }
                .thenBy { it.assessmentId }.thenBy { it.attemptOrdinal },
        )
    }
    val grouped = linkedMapOf<PersonalRecordSeries, MutableList<PersonalRecordCandidate>>()
    val winners = linkedMapOf<PersonalRecordSeries, PersonalRecord>()
    for (candidate in ordered) {
        val series = personalRecordSeries(candidate) ?: continue
        grouped.getOrPut(series) { ArrayList() }.add(candidate)
        val previous = winners[series]
        if (previous == null || candidate.value > previous.value) {
            winners[series] = PersonalRecord(
                series, candidate.value, candidate.dateTime, candidate.assessmentId,
                candidate.attemptOrdinal, candidate.fromBilateral, previous?.value,
            )
        }
    }
    val sortedWinners = winners.values.sortedWith(
        compareBy<PersonalRecord> { it.series.protocolId.ordinal }
            .thenBy { it.series.side?.ordinal ?: -1 }
            .thenBy { it.series.dropHeightCm ?: 0.0 },
    )
    return sortedWinners.mapNotNull { best ->
        val chronological = grouped[best.series] ?: return@mapNotNull null
        val startIdx = (chronological.size - pointLimit).coerceAtLeast(0)
        val plotted = ArrayList<ProgressPoint>(chronological.size - startIdx)
        for (i in startIdx until chronological.size) {
            val it = chronological[i]
            plotted.add(ProgressPoint(it.assessmentId, it.attemptOrdinal, it.dateTime, it.value, it.fromBilateral))
        }
        ProgressSeries(
            condition = best.series,
            points = plotted,
            totalCount = chronological.size,
            personalBest = best,
        )
    }
}

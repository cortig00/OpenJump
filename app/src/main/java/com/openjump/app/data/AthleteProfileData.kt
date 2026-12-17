package com.openjump.app.data

/** The only tolerance allowed when comparing canonical Encoder loads. */
const val ENCODER_LOAD_TOLERANCE_KG = 0.000001

fun sameEncoderLoad(leftKg: Double, rightKg: Double): Boolean =
    kotlin.math.abs(leftKg - rightKg) < ENCODER_LOAD_TOLERANCE_KG

/** Greedy, non-overlapping clusters anchored at the smallest load. */
fun encoderRecordClusters(records: List<AthleteEncoderRecord>): List<List<AthleteEncoderRecord>> {
    records.forEach { require(it.loadKg.isFinite() && it.loadKg >= 0.0) { "Encoder loads must be finite and non-negative." } }
    val sorted = records.sortedWith(
        compareBy<AthleteEncoderRecord> { it.exercise }
            .thenBy { it.loadKg }
            .thenBy { it.dateTime }
            .thenBy { it.sessionId },
    )
    val clusters = mutableListOf<MutableList<AthleteEncoderRecord>>()
    sorted.forEach { record ->
        val current = clusters.lastOrNull()
        val anchor = current?.firstOrNull()
        if (anchor != null &&
            anchor.exercise == record.exercise &&
            sameEncoderLoad(anchor.loadKg, record.loadKg)
        ) {
            current!!.add(record)
        } else {
            clusters += mutableListOf(record)
        }
    }
    return clusters
}

/** Representatives used for options; membership does not depend on MCV. */
fun encoderSeriesRepresentatives(records: List<AthleteEncoderRecord>): List<AthleteEncoderRecord> =
    encoderRecordClusters(records).map { cluster -> cluster.first().copy(loadKg = cluster.first().loadKg) }

/** Best session in each load cluster, preserving the historical tie-break. */
fun bestEncoderRecords(records: List<AthleteEncoderRecord>): List<AthleteEncoderRecord> =
    encoderRecordClusters(records).map { cluster ->
        cluster.reduce { best, candidate ->
            when {
                candidate.bestMcv > best.bestMcv -> candidate
                candidate.bestMcv < best.bestMcv -> best
                candidate.dateTime < best.dateTime -> candidate
                candidate.dateTime > best.dateTime -> best
                candidate.sessionId < best.sessionId -> candidate
                else -> best
            }
        }.copy(loadKg = cluster.first().loadKg)
    }

/**
 * Greedy cluster anchor for [exercise] that contains [loadKg], or [loadKg] itself when no stored
 * cluster matches. Cluster membership never depends on MCV or on the requested representation.
 */
fun encoderClusterAnchorLoad(records: List<AthleteEncoderRecord>, exercise: String, loadKg: Double): Double {
    if (!loadKg.isFinite() || loadKg < 0.0) return loadKg
    val candidates = records.filter { it.exercise == exercise }
    if (candidates.isEmpty()) return loadKg
    return encoderRecordClusters(candidates)
        .firstOrNull { cluster -> cluster.any { sameEncoderLoad(it.loadKg, loadKg) } }
        ?.first()
        ?.loadKg
        ?: loadKg
}

/**
 * Full-history stats for the resolved anchor of [loadKg], using exactly the rows the SQL aggregate
 * counts: same exercise, `loadKg >= anchor` and the strict load tolerance. [AthleteSeriesStats.count],
 * recent/best/mean and the coefficient of variation all come from that identical eligible subset, so
 * the CV can never describe a different snapshot than `n` and the mean. The anchor policy itself is
 * unchanged: it is the smallest load of the greedy cluster that contains the requested load.
 */
fun encoderSeriesStats(
    records: List<AthleteEncoderRecord>,
    exercise: String,
    loadKg: Double,
): AthleteSeriesStats {
    val anchor = encoderClusterAnchorLoad(records, exercise, loadKg)
    val eligible = records.filter { record ->
        record.exercise == exercise && record.loadKg >= anchor && sameEncoderLoad(record.loadKg, anchor)
    }
    val latest = eligible.maxWithOrNull(
        compareBy<AthleteEncoderRecord> { it.dateTime }.thenBy { it.sessionId },
    )
    val values = eligible.map { it.bestMcv }
    return AthleteSeriesStats(
        count = eligible.size,
        recent = latest?.bestMcv,
        best = values.maxOrNull(),
        average = values.takeIf { it.isNotEmpty() }?.average(),
        recentDateTime = latest?.dateTime,
        recentId = latest?.sessionId,
        coefficientOfVariationPercent = seriesVariability(values)?.coefficientOfVariationPercent,
    )
}

/** Stable exact representation for an already deduplicated in-memory series. */
fun encoderLoadIdentity(loadKg: Double): String = loadKg.toBits().toString(16)

/** Small, query-backed shapes used by the athlete profile. */
data class AthleteJumpSummary(
    val total: Int,
    val lastDateTime: Long?,
)

data class AthleteEncoderSummary(
    val total: Int,
    val lastDateTime: Long?,
)

data class AthleteProtocolCount(
    val protocolId: String,
    val count: Int,
)

data class AthleteJumpRecord(
    val assessmentId: Long,
    val protocolId: String,
    val side: String?,
    val value: Double,
    val unit: String,
    val dateTime: Long,
    val dropHeightCm: Double? = null,
)

data class AthleteEncoderRecord(
    val sessionId: Long,
    val exercise: String,
    val loadKg: Double,
    val bestMcv: Double,
    val dateTime: Long,
)

data class AthleteSeriesAggregateRow(
    val count: Int,
    val average: Double?,
    val best: Double?,
)

data class AthleteSeriesRecentRow(
    val recent: Double?,
    val recentDateTime: Long?,
    val recentId: Long?,
)

/** A complete, query-backed summary of a homogeneous series. */
data class AthleteSeriesStats(
    val count: Int,
    val recent: Double?,
    val best: Double?,
    val average: Double?,
    /** The timestamp/id pair used to choose [recent] deterministically. */
    val recentDateTime: Long? = null,
    val recentId: Long? = null,
    /**
     * Coefficient of variation (percent) of the same eligible subset that produced [count] and
     * [average]; `null` when the series has fewer than two values, a non-positive mean or an
     * unrepresentable ratio. Room projections keep their columns and read the default `null`.
     */
    val coefficientOfVariationPercent: Double? = null,
)

/** A point in a homogeneous longitudinal series. */
data class AthleteEvolutionPoint(
    val id: Long,
    val dateTime: Long,
    val value: Double,
    val unit: String,
    val kind: String,
)

data class AthleteHistoryPage(
    val id: Long,
    val dateTime: Long,
    val kind: String,
    val athleteId: Long?,
    val athleteName: String?,
    val protocolId: String? = null,
    val side: String? = null,
    val primaryMetricKey: String? = null,
    val primaryMetricValue: Double? = null,
    val primaryMetricUnit: String? = null,
    val exercise: String? = null,
    val loadKg: Double? = null,
    val validRepetitions: Int? = null,
    val bestMcv: Double? = null,
    val hasNotes: Boolean = false,
    val hasVideo: Boolean = false,
)

data class AthleteHistoryCursor(
    val dateTime: Long,
    val id: Long,
    /**
     * Discriminador de FUENTE para desempatar timestamps e ids iguales.
     *
     * No es sólo una etiqueta de familia visual: `id` pertenece a una tabla concreta y dos fuentes
     * distintas pueden compartir número. Por eso `'ANGLE'` (raíz legacy de `angle_analyses`) y
     * `'ANGLE_V2'` (raíz multi-fotograma de `angle_analysis_v2_roots`) son posiciones distintas del
     * orden global y una no puede consumir la página de la otra. El orden es
     * `ENCODER` < `JUMP` < `ANGLE` < `ANGLE_V2` < `MOBILITY` y debe coincidir con los literales de las fronteras
     * SQL de `JumpDao`.
     */
    val kind: String,
)

/** SQL-side filters shared by the global history and comparison data sources. */
data class HistoryQuery(
    val search: String? = null,
    val athleteId: Long? = null,
    val unassignedOnly: Boolean = false,
    val groupId: Long? = null,
    val protocolOrExercise: String? = null,
    val dateFrom: Long? = null,
    val dateTo: Long? = null,
    val metricMin: Double? = null,
    val metricMax: Double? = null,
    val matchingSeries: List<String> = emptyList(),
)

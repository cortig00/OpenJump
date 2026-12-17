package com.openjump.app.ui.history

import android.content.Context
import com.openjump.app.R
import com.openjump.app.data.mobility.MobilityRegion
import com.openjump.app.data.normalizeForSearch
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.protocol.ProtocolCatalog
import com.openjump.app.ui.mobility.mobilityRegionRes
import com.openjump.app.ui.mobility.mobilityTestNameRes
import com.openjump.app.ui.titleResource
import android.content.res.Configuration
import androidx.room.withTransaction
import com.openjump.app.data.ANGLE_ANALYSIS_V2_FORMAT
import com.openjump.app.data.AngleV2HistoryPage
import com.openjump.app.data.AthleteHistoryCursor
import com.openjump.app.data.HistoryQuery
import com.openjump.app.data.JumpDatabase
import com.openjump.app.data.JumpRepository
import com.openjump.app.data.angles.observeAngleHistoryAtomically
import com.openjump.app.data.mobility.MobilityEvaluation
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.data.mobility.angleMobilityId
import com.openjump.app.data.normalizeForSqlLikeSearch
import com.openjump.app.settings.AppLanguage
import com.openjump.app.ui.angles.angleTemplateTitles
import com.openjump.app.ui.angles.mobilityTestForAnglePlacementTemplate
import com.openjump.app.ui.angles.resolveTemplateForMarkName
import java.util.Locale

internal val MobilityTest.historyKey: String get() = "mobility:$name"
internal fun mobilityHistoryTest(key: String) = MobilityTest.entries.firstOrNull { it.historyKey == key }

internal data class MobilityPage(
    val standalone: List<MeasurementHistoryItem.Mobility>,
    val videos: List<AngleAnalysisHistoryEntry>,
)

/** Read both sides from the same snapshot. The root owns the cursor for a linked pair. */
class MobilityHistoryReader(
    private val database: JumpDatabase,
    private val repository: JumpRepository,
    private val context: Context,
) {
    private val mobility = database.mobilityDao()
    // Older video-only results carry localized landmark names, not an exercise id.
    private val titles by lazy {
        AppLanguage.entries.filterNot { it == AppLanguage.SYSTEM }.flatMap { language ->
            val config = Configuration(context.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(language.languageTag))
            }
            angleTemplateTitles(context.createConfigurationContext(config).resources)
        }.distinct()
    }

    internal fun matchingSeries(search: String): List<String> {
        val term = search.normalizeForSearch()
        fun matches(label: String): Boolean {
            val name = label.normalizeForSearch()
            return term in name || term == name + "s"
        }
        return buildList {
            ProtocolCatalog.available.forEach {
                if (matches(context.getString(it.id.titleResource())) || matches(it.shortName)) add(it.id.storageKey)
            }
            EncoderExercise.entries.forEach {
                if (matches(context.getString(it.titleResource()))) add(it.name)
            }
            MobilityTest.entries.forEach {
                if (matches(context.getString(mobilityTestNameRes(it))) ||
                    matches(context.getString(mobilityRegionRes(it.region)))) add(it.historyKey)
            }
            if (matches(context.getString(R.string.angle_chip_free_video))) add(FREE_VIDEO)
        }
    }

    private class Selection(val query: HistoryQuery, val region: MobilityRegion?) {
        val free = query.protocolOrExercise == FREE_VIDEO
        private val test = mobilityHistoryTest(query.protocolOrExercise.orEmpty())
        private val search = query.search?.normalizeForSearch()
        private val terms = query.matchingSeries.filter { it.startsWith("mobility:") }.toSet()
        // Only widen the SQL athlete search when an exercise or region can also match.
        val sql = if (terms.isEmpty()) query else query.copy(search = null)
        val needsMarks = free || test != null || region != null || terms.isNotEmpty()

        fun accepts(athlete: String?, tests: List<MobilityTest>): Boolean {
            if (free && tests.isNotEmpty()) return false
            if (test != null && test !in tests) return false
            if (region != null && tests.none { it.region == region }) return false
            return terms.isEmpty() || search == null || athlete?.normalizeForSearch()?.contains(search) == true ||
                tests.any { it.historyKey in terms } || (tests.isEmpty() && FREE_VIDEO in terms)
        }
    }

    internal suspend fun page(
        query: HistoryQuery, cursor: AthleteHistoryCursor?, limit: Int,
        region: MobilityRegion? = null, method: HistoryMethod? = null,
    ): MobilityPage {
        val selection = Selection(query, region)
        val observation = observeAngleHistoryAtomically {
            database.withTransaction {
                val manual = if (method == HistoryMethod.VIDEO || selection.free || query.unassignedOnly || mobility.importPending()) emptyList()
                    else standalone(selection, cursor, limit)
                manual to if (method == HistoryMethod.MANUAL) emptyList() else videos(selection, cursor, limit)
            }
        }
        val (manual, videos) = observation.value
        return MobilityPage(manual, videos.map { (row, evaluation) ->
            row.toMultiFrameAngleEntry(observation.restoreToken).copy(evaluation = evaluation)
        })
    }

    // Always refill after filtering. A page may contain only paired rows or other tests.
    private suspend fun standalone(
        selection: Selection, cursor: AthleteHistoryCursor?, limit: Int,
    ): List<MeasurementHistoryItem.Mobility> {
        val result = mutableListOf<MeasurementHistoryItem.Mobility>()
        var after = cursor
        val query = selection.sql
        val search = query.search?.normalizeForSqlLikeSearch()
        while (result.size < limit) {
            val rows = mobility.historyPage(
                query.athleteId, query.groupId, search, query.dateFrom, query.dateTo,
                after?.dateTime, after?.id ?: 0L, after?.kind != "MOBILITY", CHUNK,
            )
            if (rows.isEmpty()) break
            val linked = mobility.videoKeys(rows.map { it.row.createdAt }.distinct(), ANGLE_ANALYSIS_V2_FORMAT)
                .associateBy { angleMobilityId(it.sessionKey) }
            for (record in rows) {
                val row = record.row
                val root = linked[row.id]
                if (root != null && root.athleteId == row.athleteId && root.createdAt == row.createdAt) continue
                val evaluation = row.evaluation()
                if (!selection.accepts(record.athleteName, evaluation.measuredTests())) continue
                result += MeasurementHistoryItem.Mobility(record.position, evaluation, record.athleteName)
                if (result.size == limit) break
            }
            if (rows.size < CHUNK) break
            after = AthleteHistoryCursor(rows.last().row.createdAt, rows.last().position, "MOBILITY")
        }
        return result
    }

    private suspend fun videos(
        selection: Selection, cursor: AthleteHistoryCursor?, limit: Int,
    ): List<Pair<AngleV2HistoryPage, MobilityEvaluation?>> {
        val result = mutableListOf<Pair<AngleV2HistoryPage, MobilityEvaluation?>>()
        var after = cursor
        while (result.size < limit) {
            val rows = repository.angleV2HistoryPage(selection.sql, after, CHUNK)
            if (rows.isEmpty()) break
            val ids = rows.mapNotNull { row ->
                row.sessionKey?.takeIf { it.isNotBlank() }?.let { row.id to angleMobilityId(it) }
            }.toMap()
            val evaluations = if (ids.isEmpty()) {
                emptyMap()
            } else {
                mobility.evaluationsById(ids.values.distinct()).associateBy { it.id }
            }
            val unlinked = rows.filter { ids[it.id] !in evaluations }.map { it.id }
            val marks = if (selection.needsMarks && unlinked.isNotEmpty()) {
                database.angleAnalysisV2Dao().markRowsForRoots(unlinked).groupBy { it.rootId }
            } else emptyMap()
            for (row in rows) {
                val evaluation = evaluations[ids[row.id]]
                    ?.takeIf { it.athleteId == row.athleteId && it.createdAt == row.dateTime }?.evaluation()
                if (selection.needsMarks) {
                    val tests = evaluation?.measuredTests() ?: marks[row.id].orEmpty().mapNotNull { mark ->
                        resolveTemplateForMarkName(mark.name, titles)?.let(::mobilityTestForAnglePlacementTemplate)
                    }
                    if (!selection.accepts(row.athleteName, tests)) continue
                }
                result += row to evaluation
                if (result.size == limit) break
            }
            if (rows.size < CHUNK) break
            after = AthleteHistoryCursor(rows.last().dateTime, rows.last().id, "ANGLE_V2")
        }
        return result
    }

    private fun MobilityEvaluation.measuredTests() =
        readings.filter { it.left != null || it.right != null }.map { it.test }

    private companion object { const val CHUNK = 64 }
}

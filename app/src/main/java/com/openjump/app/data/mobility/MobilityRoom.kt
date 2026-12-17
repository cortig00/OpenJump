package com.openjump.app.data.mobility

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.openjump.app.data.AthleteEntity
import com.openjump.app.data.JumpDatabase
import java.io.File
import java.util.UUID
import kotlinx.serialization.json.Json

private val rowJson = Json { encodeDefaults = false; ignoreUnknownKeys = true }

// Keep the immutable, versioned protocol together. Only owner and identity need indexing.
@Entity(
    tableName = "mobility_evaluations",
    foreignKeys = [ForeignKey(
        entity = AthleteEntity::class, parentColumns = ["id"], childColumns = ["athleteId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index(value = ["athleteId", "athleteCreatedAt", "createdAt"])],
)
data class MobilityRow(
    @PrimaryKey val id: String,
    val athleteId: Long,
    val athleteCreatedAt: Long,
    val payload: String,
    @ColumnInfo(defaultValue = "0") val createdAt: Long = 0L,
) {
    fun evaluation(): MobilityEvaluation {
        val value = rowJson.decodeFromString(MobilityEvaluation.serializer(), payload).validate()
        require(value.id == id && value.owner == MobilityOwner(athleteId, athleteCreatedAt))
        return value
    }
}

internal fun MobilityEvaluation.row() = MobilityRow(
    id, owner.athleteId, owner.athleteCreatedAt,
    rowJson.encodeToString(MobilityEvaluation.serializer(), validate()),
    createdAt,
)

// Device-local migration state. Never restored from another installation.
@Entity(tableName = "mobility_import")
data class MobilityImportState(@PrimaryKey val id: Int, val complete: Boolean)

internal const val IMPORT_PENDING = "SELECT EXISTS(SELECT 1 FROM mobility_import WHERE complete = 0)"

data class MobilityHistoryRow(
    @Embedded val row: MobilityRow,
    val position: Long,
    val athleteName: String,
)

data class MobilityVideoKey(val rootId: Long, val athleteId: Long, val createdAt: Long, val sessionKey: String)

internal fun angleMobilityId(sessionKey: String): String =
    UUID.nameUUIDFromBytes("angle-mobility:$sessionKey".toByteArray()).toString()

@Dao
interface MobilityDao {
    @Query(IMPORT_PENDING) suspend fun importPending(): Boolean
    @Query("SELECT * FROM mobility_evaluations WHERE athleteId = :id AND athleteCreatedAt = :createdAt ORDER BY createdAt DESC, id ASC")
    suspend fun rows(id: Long, createdAt: Long): List<MobilityRow>

    @Query("SELECT EXISTS(SELECT 1 FROM athletes WHERE id = :id AND createdAt = :createdAt AND archivedAt IS NULL)")
    suspend fun active(id: Long, createdAt: Long): Boolean

    @Query("SELECT * FROM mobility_evaluations WHERE id = :id")
    suspend fun find(id: String): MobilityRow?

    // rowid only orders ties within the current database. Navigation and mutations use the UUID.
    @Query("""
        SELECT m.*, m.rowid AS position, a.displayName AS athleteName
        FROM mobility_evaluations m
        JOIN athletes a ON a.id = m.athleteId AND a.createdAt = m.athleteCreatedAt
        WHERE (:athleteId IS NULL OR m.athleteId = :athleteId)
          AND (:groupId IS NULL OR EXISTS (SELECT 1 FROM athlete_group_cross_ref g
              WHERE g.athleteId = m.athleteId AND g.groupId = :groupId))
          AND (:search IS NULL OR a.normalizedDisplayName LIKE '%' || :search || '%' ESCAPE '\' COLLATE NOCASE)
          AND (:dateFrom IS NULL OR m.createdAt >= :dateFrom)
          AND (:dateTo IS NULL OR m.createdAt <= :dateTo)
          AND (:cursorTime IS NULL OR m.createdAt < :cursorTime OR
              (m.createdAt = :cursorTime AND (m.rowid < :cursorId OR (:includeTie AND m.rowid = :cursorId))))
        ORDER BY m.createdAt DESC, m.rowid DESC LIMIT :limit
    """)
    suspend fun historyPage(
        athleteId: Long?, groupId: Long?, search: String?, dateFrom: Long?, dateTo: Long?,
        cursorTime: Long?, cursorId: Long, includeTie: Boolean, limit: Int,
    ): List<MobilityHistoryRow>

    @Query("""SELECT id AS rootId, athleteId, createdAt, sessionKey FROM angle_analysis_v2_roots
        WHERE athleteId IS NOT NULL AND analysisFormat = :format AND createdAt IN (:timestamps)""")
    suspend fun videoKeys(timestamps: List<Long>, format: String): List<MobilityVideoKey>

    @Query("""SELECT m.* FROM mobility_evaluations m JOIN athletes a
        ON a.id = m.athleteId AND a.createdAt = m.athleteCreatedAt WHERE m.id IN (:ids)""")
    suspend fun evaluationsById(ids: List<String>): List<MobilityRow>

    @Insert suspend fun insert(row: MobilityRow)
    @Query("DELETE FROM mobility_evaluations WHERE id = :id AND athleteId = :ownerId AND athleteCreatedAt = :createdAt")
    suspend fun remove(id: String, ownerId: Long, createdAt: Long): Int

    @Transaction
    suspend fun save(evaluation: MobilityEvaluation) {
        check(!importPending())
        val row = evaluation.row()
        check(active(row.athleteId, row.athleteCreatedAt))
        val existing = find(row.id)
        if (existing == null) insert(row) else require(existing.evaluation() == evaluation)
    }

    @Transaction
    suspend fun history(owner: MobilityOwner): List<MobilityEvaluation> {
        check(!importPending())
        return rows(owner.athleteId, owner.athleteCreatedAt).map { it.evaluation() }
    }

    @Transaction
    suspend fun delete(owner: MobilityOwner, id: String): Boolean {
        check(!importPending())
        return remove(id, owner.athleteId, owner.athleteCreatedAt) == 1
    }
}

/**
 * A retry (including after a lost commit acknowledgement) must reproduce the exact same row.
 * Resolve both identities in the write transaction so a restore cannot redirect the reading.
 */
internal suspend fun JumpDatabase.saveAngleMobility(
    rootId: Long,
    athleteId: Long,
    analysisSessionKey: String,
    reading: MobilityReading,
) = withTransaction {
    val root = checkNotNull(angleAnalysisV2Dao().rootById(rootId))
    check(root.athleteId == athleteId && root.sessionKey.substringBefore('#') == analysisSessionKey)
    val athlete = checkNotNull(athleteDao().activeById(athleteId))
    mobilityDao().save(
        MobilityEvaluation(
            id = angleMobilityId(root.sessionKey),
            owner = MobilityOwner(athlete.id, athlete.createdAt),
            createdAt = root.createdAt,
            readings = listOf(reading),
        ),
    )
}

/**
 * Runs on database open, before the first query (including a backup). A commit marker prevents
 * replay after a crash between committing and removing the legacy file, even after a restore.
 */
internal class ImportMobilityV1(private val file: File) : RoomDatabase.Callback() {
    override fun onOpen(db: SupportSQLiteDatabase) {
        if (!file.exists()) {
            db.execSQL("DELETE FROM mobility_import WHERE complete = 0")
            return
        }
        val committed = db.query("SELECT complete FROM mobility_import WHERE id = 1").use {
            it.moveToFirst() && it.getInt(0) == 1
        }
        if (!committed) {
            db.execSQL("INSERT OR REPLACE INTO mobility_import(id, complete) VALUES (1, 0)")
            try {
                val rows = MobilityEvaluationStore(file).load().evaluations.map { it.row() }
                db.beginTransaction()
                try {
                    for (row in rows) {
                        // An old, permanently removed athlete must not be reattached by numeric ID.
                        db.execSQL(
                            "INSERT INTO mobility_evaluations(id, athleteId, athleteCreatedAt, createdAt, payload) " +
                                "SELECT ?, id, createdAt, ?, ? FROM athletes WHERE id = ? AND createdAt = ?",
                            arrayOf<Any>(row.id, row.createdAt, row.payload, row.athleteId, row.athleteCreatedAt),
                        )
                    }
                    db.execSQL("UPDATE mobility_import SET complete = 1 WHERE id = 1")
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            } catch (_: Exception) {
                // Preserve the original and retry on next open. Do not disable unrelated screens.
                return
            }
        }
        file.delete()
    }
}

package com.openjump.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface EncoderDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSession(session: EncoderSessionEntity): Long

    @Insert
    suspend fun insertSamples(samples: List<EncoderSampleEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrace(trace: EncoderSessionTraceEntity)

    @Insert
    suspend fun insertRepetition(repetition: EncoderRepetitionEntity): Long

    @Insert
    suspend fun insertRepetitions(repetitions: List<EncoderRepetitionEntity>): List<Long>

    @Insert
    suspend fun insertMetrics(metrics: List<EncoderRepMetricEntity>)

    @Query("SELECT id FROM encoder_sessions WHERE sessionKey = :sessionKey LIMIT 1")
    suspend fun sessionIdForKey(sessionKey: String): Long?

    @Query("UPDATE encoder_sessions SET notes = :notes WHERE id = :sessionId")
    suspend fun updateNotes(sessionId: Long, notes: String?): Int

    /**
     * Load-only correction of a persisted session. `testingSessionId IS NULL` keeps protocol-linked
     * sessions immutable: their load is fixed by the testing session and by manual-backup validation.
     */
    @Query("UPDATE encoder_sessions SET loadKg = :loadKg WHERE id = :sessionId AND testingSessionId IS NULL")
    suspend fun updateLoadKg(sessionId: Long, loadKg: Double): Int

    @Query("SELECT weightKg FROM athletes WHERE id = :athleteId LIMIT 1")
    suspend fun athleteBodyWeightKg(athleteId: Long): Double?

    @Query("SELECT id FROM encoder_sessions WHERE id = :sessionId LIMIT 1")
    suspend fun encoderSessionId(sessionId: Long): Long?

    /** Metrics disappear through the foreign-key cascade, exactly like a session delete. */
    @Query("DELETE FROM encoder_repetitions WHERE sessionId = :sessionId")
    suspend fun deleteRepetitionsForSession(sessionId: Long): Int

    @Query(
        """
        UPDATE encoder_sessions
        SET totalRepetitions = :totalRepetitions, validRepetitions = :validRepetitions,
            bestMcv = :bestMcv, setVelocityLoss = :setVelocityLoss
        WHERE id = :sessionId
        """,
    )
    suspend fun updateRepetitionSummary(
        sessionId: Long,
        totalRepetitions: Int,
        validRepetitions: Int,
        bestMcv: Double?,
        setVelocityLoss: Double?,
    ): Int

    /**
     * Replaces the repetition tree of a persisted session after a repetition removal.
     *
     * The canonical ids are regenerated because `(sessionId, ordinal)` is unique: rewriting the
     * surviving ordinals in place would collide with the row that still holds the new value. Only
     * repetition/metric rows and the derived summary columns are written; load, notes, athlete,
     * media, samples, timing and the protocol link keep their identity. Removing every repetition
     * persists an empty result instead of deleting the session.
     */
    @Transaction
    suspend fun replaceRepetitions(
        sessionId: Long,
        repetitions: List<PersistableEncoderRepetition>,
        totalRepetitions: Int,
        validRepetitions: Int,
        bestMcv: Double?,
        setVelocityLoss: Double?,
    ): Boolean {
        if (encoderSessionId(sessionId) == null) return false
        deleteRepetitionsForSession(sessionId)
        insertRepetitionsAndMetrics(sessionId, repetitions)
        return updateRepetitionSummary(sessionId, totalRepetitions, validRepetitions, bestMcv, setVelocityLoss) == 1
    }

    @Query("SELECT athleteId, testingSessionId FROM encoder_sessions WHERE sessionKey = :sessionKey LIMIT 1")
    suspend fun ownershipForKey(sessionKey: String): AssessmentOwnership?

    @Query("SELECT displayName FROM athletes WHERE id = :athleteId LIMIT 1")
    suspend fun athleteName(athleteId: Long): String?

    @Query("SELECT id FROM athletes WHERE id = :athleteId AND archivedAt IS NULL LIMIT 1")
    suspend fun activeAthleteId(athleteId: Long): Long?

    /** Testing context is validated atomically because root testingSessionId has no physical FK. */
    @Query(
        """
        SELECT COUNT(*) FROM testing_sessions AS s
        INNER JOIN testing_participants AS p ON p.sessionId = s.id
        WHERE s.id = :testingSessionId AND s.family = 'ENCODER' AND s.status = 'ACTIVE'
          AND s.exercise = :exercise
          AND ABS(s.loadKg - :loadKg) < 0.000001
          AND ABS(s.plateDiameterCm - :plateDiameterCm) < 0.000001
          AND p.athleteId = :athleteId AND p.skippedAt IS NULL
          AND (SELECT COUNT(*) FROM encoder_sessions AS existing
               WHERE existing.testingSessionId = s.id AND existing.athleteId = p.athleteId) < s.targetAttempts
        """,
    )
    suspend fun activeTestingParticipant(
        testingSessionId: Long,
        athleteId: Long,
        exercise: String,
        loadKg: Double,
        plateDiameterCm: Double,
    ): Int

    @Query("UPDATE testing_sessions SET status = 'COMPLETED', completedAt = :completedAt, updatedAt = :completedAt WHERE id = :testingSessionId AND family = 'ENCODER' AND status = 'ACTIVE' AND NOT EXISTS (SELECT 1 FROM testing_participants p WHERE p.sessionId = :testingSessionId AND p.skippedAt IS NULL AND (SELECT COUNT(*) FROM encoder_sessions e WHERE e.testingSessionId = :testingSessionId AND e.athleteId = p.athleteId) < testing_sessions.targetAttempts)")
    suspend fun autoCompleteTestingSession(testingSessionId: Long, completedAt: Long = System.currentTimeMillis())

    @Transaction
    suspend fun save(record: PersistableEncoderSession): Long {
        val existingId = sessionIdForKey(record.session.sessionKey)
        if (existingId != null) {
            val existing = ownershipForKey(record.session.sessionKey)
                ?: error("The encoder session exists but its ownership could not be read.")
            check(existing.athleteId == record.session.athleteId &&
                existing.testingSessionId == record.session.testingSessionId) {
                "Encoder sessionKey conflict: athleteId/testingSessionId differ."
            }
            return existingId
        }
        val athleteId = requireNotNull(record.session.athleteId) {
            "A new encoder session requires an athlete."
        }
        check(activeAthleteId(athleteId) != null) { "The selected athlete is not active." }
        record.session.testingSessionId?.let { testingSessionId ->
            check(
                activeTestingParticipant(
                    testingSessionId,
                    athleteId,
                    record.session.exercise,
                    record.session.loadKg,
                    requireNotNull(record.sessionPlateDiameterCm) {
                        "An encoder testing session requires its plate diameter snapshot."
                    },
                ) == 1,
            ) {
                "The testing session or participant is not active."
            }
        }
        val sessionId = insertSession(record.session)
        check(sessionId != -1L) { "The encoder session could not be inserted." }
        if (record.samples.isNotEmpty()) {
            insertTrace(EncoderTraceCodec.encode(sessionId, record.samples))
        }
        insertRepetitionsAndMetrics(sessionId, record.repetitions)
        record.session.testingSessionId?.let { testingId -> autoCompleteTestingSession(testingId) }
        return sessionId
    }

    private suspend fun insertRepetitionsAndMetrics(
        sessionId: Long,
        repetitions: List<PersistableEncoderRepetition>,
    ) {
        if (repetitions.isEmpty()) return
        val repetitionIds = insertRepetitions(
            repetitions.map { it.repetition.copy(id = 0, sessionId = sessionId) },
        )
        val allMetrics = ArrayList<EncoderRepMetricEntity>()
        repetitions.forEachIndexed { index, child ->
            val repetitionId = repetitionIds[index]
            child.metrics.forEach { metric -> allMetrics.add(metric.copy(repetitionId = repetitionId)) }
        }
        if (allMetrics.isNotEmpty()) insertMetrics(allMetrics)
    }

    @Transaction
    @Query("SELECT * FROM encoder_sessions WHERE id = :sessionId LIMIT 1")
    suspend fun sessionSummaryWithRepetitions(sessionId: Long): EncoderSessionSummaryWithRepetitions?

    @Query("SELECT * FROM encoder_samples WHERE sessionId = :sessionId ORDER BY ordinal")
    suspend fun samplesForSession(sessionId: Long): List<EncoderSampleEntity>

    @Query("SELECT * FROM encoder_session_traces WHERE sessionId = :sessionId LIMIT 1")
    suspend fun traceForSession(sessionId: Long): EncoderSessionTraceEntity?

    @Transaction
    suspend fun sessionWithData(sessionId: Long): EncoderSessionWithData? {
        val summary = sessionSummaryWithRepetitions(sessionId) ?: return null
        val samples = traceForSession(sessionId)?.let(EncoderTraceCodec::decode)
            ?: samplesForSession(sessionId)
        return EncoderSessionWithData(
            session = summary.session,
            samples = samples,
            repetitions = summary.repetitions,
        )
    }

    @Query("SELECT testingSessionId FROM encoder_sessions WHERE id = :sessionId LIMIT 1")
    suspend fun testingSessionIdForEncoderSession(sessionId: Long): Long?

    @Query("DELETE FROM encoder_sessions WHERE id = :sessionId")
    suspend fun deleteSessionById(sessionId: Long): Int

    @Query(
        """
        UPDATE testing_sessions
        SET status = 'ACTIVE', completedAt = NULL, updatedAt = :updatedAt
        WHERE id = :testingSessionId AND family = 'ENCODER' AND status = 'COMPLETED'
          AND EXISTS (
            SELECT 1 FROM testing_participants AS p
            WHERE p.sessionId = :testingSessionId AND p.skippedAt IS NULL
              AND (SELECT COUNT(*) FROM encoder_sessions AS s
                   WHERE s.testingSessionId = :testingSessionId AND s.athleteId = p.athleteId) < testing_sessions.targetAttempts
          )
        """,
    )
    suspend fun reopenTestingSessionAfterDeletion(testingSessionId: Long, updatedAt: Long)

    /** Deletes the root and all sample/repetition children through Room foreign-key cascades. */
    @Transaction
    suspend fun deleteSession(sessionId: Long, updatedAt: Long = System.currentTimeMillis()): Boolean {
        val testingSessionId = testingSessionIdForEncoderSession(sessionId)
        val deleted = deleteSessionById(sessionId) == 1
        if (deleted && testingSessionId != null) {
            reopenTestingSessionAfterDeletion(testingSessionId, updatedAt)
        }
        return deleted
    }

    @Query("SELECT EXISTS(SELECT 1 FROM encoder_sessions)")
    fun hasAnySessions(): Flow<Boolean>

    @Query(
        """
        SELECT s.id, s.dateTime, s.athleteId, a.displayName AS athleteName,
               s.exercise, s.loadKg, s.validRepetitions, s.bestMcv,
               s.notes IS NOT NULL AS hasNotes, COALESCE(TRIM(s.videoUri), '') <> '' AS hasVideo
        FROM encoder_sessions AS s
        LEFT JOIN athletes AS a ON a.id = s.athleteId
        ORDER BY s.dateTime DESC, s.id DESC
        LIMIT 5
        """,
    )
    fun recentFive(): Flow<List<RecentEncoderSession>>

    /** Personal/active-athlete home feed. The athlete predicate is evaluated before LIMIT. */
    @Query(
        """
        SELECT s.id, s.dateTime, s.athleteId, a.displayName AS athleteName,
               s.exercise, s.loadKg, s.validRepetitions, s.bestMcv,
               s.notes IS NOT NULL AS hasNotes, COALESCE(TRIM(s.videoUri), '') <> '' AS hasVideo
        FROM encoder_sessions AS s
        LEFT JOIN athletes AS a ON a.id = s.athleteId
        WHERE s.athleteId = :athleteId
        ORDER BY s.dateTime DESC, s.id DESC
        LIMIT 5
        """,
    )
    fun recentFiveForAthlete(athleteId: Long): Flow<List<RecentEncoderSession>>

    @Query(
        """
        SELECT s.id, s.dateTime, s.athleteId, a.displayName AS athleteName,
               s.exercise, s.loadKg, s.validRepetitions, s.bestMcv,
               s.notes IS NOT NULL AS hasNotes, COALESCE(TRIM(s.videoUri), '') <> '' AS hasVideo
        FROM encoder_sessions AS s
        LEFT JOIN athletes AS a ON a.id = s.athleteId
        ORDER BY s.dateTime DESC, s.id DESC
        """,
    )
    fun history(): Flow<List<RecentEncoderSession>>

    /** Bounded keyset page. All filters are evaluated by SQLite before LIMIT. */
    @Query(
        """
        SELECT s.id AS id, s.dateTime, 'ENCODER' AS kind, s.athleteId,
               ath.displayName AS athleteName, NULL AS protocolId, NULL AS side,
               NULL AS primaryMetricKey, NULL AS primaryMetricValue, NULL AS primaryMetricUnit,
               s.exercise, s.loadKg, s.validRepetitions, s.bestMcv,
               s.notes IS NOT NULL AS hasNotes, COALESCE(TRIM(s.videoUri), '') <> '' AS hasVideo
        FROM encoder_sessions AS s
        LEFT JOIN athletes AS ath ON ath.id = s.athleteId
        WHERE ((:unassignedOnly = 1 AND s.athleteId IS NULL)
          OR (:unassignedOnly = 0 AND (:athleteId IS NULL OR s.athleteId = :athleteId)))
          AND (:groupId IS NULL OR EXISTS (
              SELECT 1 FROM athlete_group_cross_ref AS membership
              WHERE membership.athleteId = s.athleteId AND membership.groupId = :groupId
          ))
          AND (:search IS NULL OR
               ath.normalizedDisplayName LIKE '%' || :search || '%' ESCAPE '\' COLLATE NOCASE
               OR s.exercise IN (:matchingSeries)
               OR s.exercise LIKE '%' || :search || '%' ESCAPE '\' COLLATE NOCASE)
          AND (:protocolOrExercise IS NULL OR s.exercise = :protocolOrExercise)
          AND (:dateFrom IS NULL OR s.dateTime >= :dateFrom)
          AND (:dateTo IS NULL OR s.dateTime <= :dateTo)
          AND (:metricMin IS NULL OR s.bestMcv >= :metricMin)
          AND (:metricMax IS NULL OR s.bestMcv <= :metricMax)
          AND (:cursorDateTime IS NULL OR s.dateTime < :cursorDateTime
            OR (s.dateTime = :cursorDateTime AND s.id < :cursorId))
        ORDER BY s.dateTime DESC, s.id DESC
        LIMIT :limit
        """,
    )
    suspend fun historyPage(
        search: String?, athleteId: Long?, unassignedOnly: Boolean, groupId: Long?, protocolOrExercise: String?,
        dateFrom: Long?, dateTo: Long?, metricMin: Double?, metricMax: Double?,
        cursorDateTime: Long?, cursorId: Long, limit: Int, matchingSeries: List<String> = emptyList(),
    ): List<AthleteHistoryPage>

    @Query("SELECT exercise FROM encoder_sessions GROUP BY exercise ORDER BY MAX(dateTime) DESC")
    suspend fun recordedExercises(): List<String>

    @Query("SELECT COUNT(*) AS total, MAX(dateTime) AS lastDateTime FROM encoder_sessions WHERE athleteId = :athleteId")
    fun athleteSummary(athleteId: Long): Flow<AthleteEncoderSummary>

    /** Valid candidates; non-overlapping load clusters and best selection belong to the repository. */
    @Query(
        """
        SELECT s.id AS sessionId, s.exercise, s.loadKg, s.bestMcv, s.dateTime
        FROM encoder_sessions AS s
        WHERE s.athleteId = :athleteId AND s.bestMcv IS NOT NULL
        ORDER BY s.exercise, s.loadKg, s.dateTime, s.id
        """,
    )
    fun athleteEncoderRecordCandidates(athleteId: Long): Flow<List<AthleteEncoderRecord>>

    /** Scoped candidate lookup hitting `(athleteId, exercise, loadKg, dateTime, id)` directly. */
    @Query(
        """
        SELECT s.id AS sessionId, s.exercise, s.loadKg, s.bestMcv, s.dateTime
        FROM encoder_sessions AS s
        WHERE s.athleteId = :athleteId AND s.exercise = :exercise AND s.bestMcv IS NOT NULL
        ORDER BY s.loadKg, s.dateTime, s.id
        """,
    )
    suspend fun athleteEncoderRecordCandidatesForExercise(
        athleteId: Long,
        exercise: String,
    ): List<AthleteEncoderRecord>

    @Query(
        """
        SELECT COUNT(*) AS count,
               AVG(s.bestMcv) AS average,
               MAX(s.bestMcv) AS best
        FROM encoder_sessions AS s
        WHERE s.athleteId = :athleteId AND s.exercise = :exercise
          AND s.loadKg >= :loadKg
          AND ABS(s.loadKg - :loadKg) < 0.000001
          AND s.bestMcv IS NOT NULL
        """,
    )
    suspend fun athleteEncoderStatsAggregate(
        athleteId: Long,
        exercise: String,
        loadKg: Double,
    ): AthleteSeriesAggregateRow

    @Query(
        """
        SELECT latest.bestMcv AS recent,
               latest.dateTime AS recentDateTime,
               latest.id AS recentId
        FROM encoder_sessions AS latest
        WHERE latest.athleteId = :athleteId AND latest.exercise = :exercise
          AND latest.loadKg >= :loadKg
          AND ABS(latest.loadKg - :loadKg) < 0.000001
          AND latest.bestMcv IS NOT NULL
        ORDER BY latest.dateTime DESC, latest.id DESC
        LIMIT 1
        """,
    )
    suspend fun athleteEncoderStatsRecent(
        athleteId: Long,
        exercise: String,
        loadKg: Double,
    ): AthleteSeriesRecentRow?

    /** Full-history aggregate for a greedy load-cluster anchor. The lower-bound
     * loadKg >= :loadKg is intentional: removing it makes nearby anchors overlap
     * and double-count sessions in stats/evolution. Invalid sessions are excluded. */
    @Transaction
    suspend fun athleteEncoderStats(athleteId: Long, exercise: String, loadKg: Double): AthleteSeriesStats {
        val aggregate = athleteEncoderStatsAggregate(athleteId, exercise, loadKg)
        val latest = if (aggregate.count > 0) {
            athleteEncoderStatsRecent(athleteId, exercise, loadKg)
        } else {
            null
        }
        return AthleteSeriesStats(
            count = aggregate.count,
            recent = latest?.recent,
            best = aggregate.best,
            average = aggregate.average,
            recentDateTime = latest?.recentDateTime,
            recentId = latest?.recentId,
        )
    }

    @Query(
        """
        SELECT s.id AS id, s.dateTime, s.bestMcv AS value,
               'METER_PER_SECOND' AS unit, 'ENCODER' AS kind
        FROM encoder_sessions AS s
        WHERE s.athleteId = :athleteId AND s.exercise = :exercise
          AND s.loadKg >= :loadKg
          AND ABS(s.loadKg - :loadKg) < 0.000001
          AND s.bestMcv IS NOT NULL
        ORDER BY s.dateTime DESC, s.id DESC
        LIMIT 50
        """,
    )
    suspend fun athleteEncoderEvolution(athleteId: Long, exercise: String, loadKg: Double): List<AthleteEvolutionPoint>

    @Query(
        """
        SELECT s.id AS id, s.dateTime, 'ENCODER' AS kind, s.athleteId,
               ath.displayName AS athleteName, NULL AS protocolId, NULL AS side,
               NULL AS primaryMetricKey, NULL AS primaryMetricValue, NULL AS primaryMetricUnit,
               s.exercise, s.loadKg, s.validRepetitions, s.bestMcv,
               s.notes IS NOT NULL AS hasNotes, COALESCE(TRIM(s.videoUri), '') <> '' AS hasVideo
        FROM encoder_sessions AS s
        LEFT JOIN athletes AS ath ON ath.id = s.athleteId
        WHERE s.athleteId = :athleteId
          AND (:cursorDateTime IS NULL OR s.dateTime < :cursorDateTime
            OR (s.dateTime = :cursorDateTime AND s.id < :cursorId))
        ORDER BY s.dateTime DESC, s.id DESC
        LIMIT 20
        """,
    )
    suspend fun athleteHistoryPage(
        athleteId: Long,
        cursorDateTime: Long?,
        cursorId: Long,
    ): List<AthleteHistoryPage>
}

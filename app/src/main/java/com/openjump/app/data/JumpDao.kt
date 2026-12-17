package com.openjump.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * Fila cruda de un intento de salto reutilizable como medicion de una condicion F-V-P.
 *
 * `heightCm` es el valor canonico persistido de `attempt_metrics.HEIGHT_CM`; `detectedFps` son los
 * fps efectivos detectados del video origen. `flightTimeMs` es el valor persistido de
 * `attempt_metrics.FLIGHT_TIME_MS` del MISMO intento, o `null` si esa metrica no existe: la
 * ausencia se propaga como ausencia (nunca se fabrica un tiempo de vuelo). El mapeo a dominio vive
 * en `JumpRepository.reusableMeasurementsFor`.
 */
data class ReusableJumpMeasurementRow(
    val assessmentId: Long,
    val attemptOrdinal: Int,
    val dateTime: Long,
    val heightCm: Double,
    val flightTimeMs: Double?,
    val detectedFps: Int,
    val side: String?,
    val protocolId: String,
    val hasVideoUri: Boolean,
    val notes: String?,
)

/**
 * Fila de la familia Ángulos en HISTORY: una raíz de análisis guardada, sin valores derivados.
 *
 * `dateTime` es `angle_analyses.createdAt` (no existe fecha de edición en la proyección: HISTORY
 * ordena por creación, igual que `AngleDao.observeAnalyses`). `markCount` es el número de marcas
 * persistidas de la raíz, que es lo que HISTORY muestra como número de medidas. `videoUri` es la
 * única vía para reabrir el análisis en el editor, así que se proyecta tal cual (puede ser NULL).
 *
 * Vive junto a [JumpDao.historyPage] porque HISTORY lee las tres familias con el mismo cursor
 * keyset y el mismo contrato de página acotada; el agregado de escritura sigue siendo
 * [AngleRepository] y esta proyección es de solo lectura.
 */
data class AngleHistoryPage(
    val id: Long,
    val dateTime: Long,
    val athleteId: Long?,
    val athleteName: String?,
    val markCount: Int,
    val videoUri: String?,
    val firstMarkName: String? = null,
)

/**
 * Fila de la familia Ángulos en HISTORY para una raíz MULTI-FOTOGRAMA (V2).
 *
 * Es un tipo distinto de [AngleHistoryPage] a propósito: `angle_analysis_v2_roots.id` y
 * `angle_analyses.id` son secuencias independientes y pueden coincidir, así que una fila V2 no puede
 * viajar como si fuera legacy ni compartir destino de navegación o de borrado.
 *
 * [markCount] cuenta las marcas de TODOS los fotogramas de la raíz (una raíz V2 agrupa varias
 * imágenes) y es lo que HISTORY muestra como número de medidas. [videoUri] no existe por diseño: la
 * raíz V2 no persiste la URI del vídeo, sólo las imágenes anotadas de sus fotogramas.
 */
data class AngleV2HistoryPage(
    val id: Long,
    val dateTime: Long,
    val athleteId: Long?,
    val athleteName: String?,
    val markCount: Int,
    val firstMarkName: String? = null,
    val sessionKey: String? = null,
)

@Dao
interface JumpDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAssessment(assessment: AssessmentEntity): Long

    @Insert
    suspend fun insertAttempt(attempt: AttemptEntity): Long

    @Insert
    suspend fun insertAttempts(attempts: List<AttemptEntity>): List<Long>

    @Insert
    suspend fun insertEvents(events: List<AttemptEventEntity>)

    @Insert
    suspend fun insertMetrics(metrics: List<AttemptMetricEntity>)

    @Insert
    suspend fun insertCalibration(calibration: AttemptCalibrationEntity)

    @Insert
    suspend fun insertCalibrations(calibrations: List<AttemptCalibrationEntity>)

    @Insert
    suspend fun insertSpatialMarks(marks: List<AttemptSpatialMarkEntity>)

    @Query("SELECT id FROM assessments WHERE sessionKey = :sessionKey LIMIT 1")
    suspend fun assessmentIdForSession(sessionKey: String): Long?

    @Query("SELECT protocolId FROM assessments WHERE id = :assessmentId LIMIT 1")
    suspend fun protocolIdForAssessment(assessmentId: Long): String?

    @Query("UPDATE assessments SET notes = :notes WHERE id = :assessmentId")
    suspend fun updateNotes(assessmentId: Long, notes: String?): Int

    @Query("SELECT athleteId, testingSessionId FROM assessments WHERE sessionKey = :sessionKey LIMIT 1")
    suspend fun ownershipForSession(sessionKey: String): AssessmentOwnership?

    /**
     * All saved video references across jump attempts, encoder sessions and angle analyses,
     * independent of selected athlete.
     *
     * An angle analysis owns its video reference exactly like an attempt or an encoder session: if
     * it is missing here, the grant reconciler would release a persisted URI still needed to reopen
     * the analysis. NULL and blank URIs are not references and stay excluded.
     */
    @Query(
        """
        SELECT videoUri FROM attempts WHERE videoUri IS NOT NULL AND TRIM(videoUri) <> ''
        UNION
        SELECT videoUri FROM encoder_sessions WHERE videoUri IS NOT NULL AND TRIM(videoUri) <> ''
        UNION
        SELECT videoUri FROM angle_analyses WHERE videoUri IS NOT NULL AND TRIM(videoUri) <> ''
        """,
    )
    suspend fun savedVideoUris(): List<String>

    @Query("SELECT displayName FROM athletes WHERE id = :athleteId LIMIT 1")
    suspend fun athleteName(athleteId: Long): String?

    @Query("SELECT id FROM athletes WHERE id = :athleteId AND archivedAt IS NULL LIMIT 1")
    suspend fun activeAthleteId(athleteId: Long): Long?

    /** Testing context is validated atomically because root testingSessionId has no physical FK. */
    @Query(
        """
        SELECT COUNT(*) FROM testing_sessions AS s
        INNER JOIN testing_participants AS p ON p.sessionId = s.id
        WHERE s.id = :testingSessionId AND s.family = 'JUMP' AND s.status = 'ACTIVE'
          AND s.protocolId = :protocolId
          AND (s.side = :side OR (s.side IS NULL AND :side IS NULL))
          AND (s.dropHeightCm = :dropHeightCm OR (s.dropHeightCm IS NULL AND :dropHeightCm IS NULL))
          AND p.athleteId = :athleteId AND p.skippedAt IS NULL
          AND (SELECT COUNT(*) FROM assessments AS existing
               WHERE existing.testingSessionId = s.id AND existing.athleteId = p.athleteId) < s.targetAttempts
        """,
    )
    suspend fun activeTestingParticipant(
        testingSessionId: Long,
        athleteId: Long,
        protocolId: String,
        side: String?,
        dropHeightCm: Double?,
    ): Int

    @Query("UPDATE testing_sessions SET status = 'COMPLETED', completedAt = :completedAt, updatedAt = :completedAt WHERE id = :testingSessionId AND family = 'JUMP' AND status = 'ACTIVE' AND NOT EXISTS (SELECT 1 FROM testing_participants p WHERE p.sessionId = :testingSessionId AND p.skippedAt IS NULL AND (SELECT COUNT(*) FROM assessments a WHERE a.testingSessionId = :testingSessionId AND a.athleteId = p.athleteId) < testing_sessions.targetAttempts)")
    suspend fun autoCompleteTestingSession(testingSessionId: Long, completedAt: Long = System.currentTimeMillis())

    /** A unique session key makes retries and accidental double taps idempotent. */
    @Transaction
    suspend fun save(record: PersistableAssessment): Long {
        val existingId = assessmentIdForSession(record.assessment.sessionKey)
        if (existingId != null) {
            val existing = ownershipForSession(record.assessment.sessionKey)
                ?: error("The assessment exists but its ownership could not be read.")
            check(existing.athleteId == record.assessment.athleteId &&
                existing.testingSessionId == record.assessment.testingSessionId) {
                "Assessment sessionKey conflict: athleteId/testingSessionId differ."
            }
            return existingId
        }
        val athleteId = requireNotNull(record.assessment.athleteId) {
            "A new assessment requires an athlete."
        }
        val children = record.children()
        check(children.isNotEmpty()) { "An assessment requires at least one attempt." }
        check(children.map { it.attempt.ordinal }.sorted() == children.indices.toList()) {
            "Attempt ordinals must be contiguous and unique."
        }
        children.flatMap { it.events }.forEach { event ->
            check(event.frameIndex == null || event.frameIndex >= 0) { "Event frameIndex must be non-negative." }
            if (event.frameIndex == null) {
                check(event.previousPtsUs == null && event.nextPtsUs == null) {
                    "PTS neighborhood requires a frameIndex."
                }
            }
            check(event.previousPtsUs == null || event.previousPtsUs < event.ptsUs) {
                "Event previousPtsUs must precede ptsUs."
            }
            check(event.nextPtsUs == null || event.ptsUs < event.nextPtsUs) {
                "Event nextPtsUs must follow ptsUs."
            }
        }
        if (record.assessment.protocolId == com.openjump.app.protocol.ProtocolId.ASYMMETRY.storageKey) {
            check(record.assessment.testingSessionId == null) { "ASYMMETRY no está disponible en Testing." }
            check(children.size % 2 == 0 && children.size in 2..10) { "La comparación bilateral no contiene 2N intentos." }
            val half = children.size / 2
            children.forEachIndexed { index, child ->
                val expected = if (index < half) "LEFT" else "RIGHT"
                check(child.attempt.side == expected) { "Los lados bilaterales no están ordenados." }
                check(child.attempt.ordinal == index) { "Los ordinales bilaterales no son válidos." }
            }
        }
        check(activeAthleteId(athleteId) != null) { "The selected athlete is not active." }
        record.assessment.testingSessionId?.let { testingSessionId ->
            check(
                activeTestingParticipant(
                    testingSessionId,
                    athleteId,
                    record.assessment.protocolId,
                    children.single().attempt.side,
                    children.single().attempt.dropHeightCm,
                ) == 1,
            ) {
                "The testing session or participant is not active."
            }
        }
        val assessmentId = insertAssessment(record.assessment)
        check(assessmentId != -1L) { "The assessment could not be inserted." }
        val attemptIds = insertAttempts(children.map { it.attempt.copy(assessmentId = assessmentId) })
        val allEvents = ArrayList<AttemptEventEntity>()
        val allMetrics = ArrayList<AttemptMetricEntity>()
        val allCalibrations = ArrayList<AttemptCalibrationEntity>()
        val allSpatialMarks = ArrayList<AttemptSpatialMarkEntity>()
        children.forEachIndexed { index, child ->
            val attemptId = attemptIds[index]
            child.events.forEach { allEvents.add(it.copy(attemptId = attemptId)) }
            child.metrics.forEach { allMetrics.add(it.copy(attemptId = attemptId)) }
            child.calibration?.let { allCalibrations.add(it.copy(attemptId = attemptId)) }
            child.spatialMarks.forEach { allSpatialMarks.add(it.copy(attemptId = attemptId)) }
        }
        if (allEvents.isNotEmpty()) insertEvents(allEvents)
        if (allMetrics.isNotEmpty()) insertMetrics(allMetrics)
        if (allCalibrations.isNotEmpty()) insertCalibrations(allCalibrations)
        if (allSpatialMarks.isNotEmpty()) insertSpatialMarks(allSpatialMarks)
        record.assessment.testingSessionId?.let { testingId -> autoCompleteTestingSession(testingId) }
        return assessmentId
    }

    @Transaction
    @Query("SELECT * FROM assessments WHERE id = :assessmentId LIMIT 1")
    suspend fun assessmentWithAttempts(assessmentId: Long): AssessmentWithAttempts?

    @Query("SELECT testingSessionId FROM assessments WHERE id = :assessmentId LIMIT 1")
    suspend fun testingSessionIdForAssessment(assessmentId: Long): Long?

    @Query("DELETE FROM assessments WHERE id = :assessmentId")
    suspend fun deleteAssessmentById(assessmentId: Long): Int

    @Query(
        """
        UPDATE testing_sessions
        SET status = 'ACTIVE', completedAt = NULL, updatedAt = :updatedAt
        WHERE id = :testingSessionId AND family = 'JUMP' AND status = 'COMPLETED'
          AND EXISTS (
            SELECT 1 FROM testing_participants AS p
            WHERE p.sessionId = :testingSessionId AND p.skippedAt IS NULL
              AND (SELECT COUNT(*) FROM assessments AS a
                   WHERE a.testingSessionId = :testingSessionId AND a.athleteId = p.athleteId) < testing_sessions.targetAttempts
          )
        """,
    )
    suspend fun reopenTestingSessionAfterDeletion(testingSessionId: Long, updatedAt: Long)

    /** Deletes the root and all attempt children through Room foreign-key cascades. */
    @Transaction
    suspend fun deleteAssessment(assessmentId: Long, updatedAt: Long = System.currentTimeMillis()): Boolean {
        val testingSessionId = testingSessionIdForAssessment(assessmentId)
        val deleted = deleteAssessmentById(assessmentId) == 1
        if (deleted && testingSessionId != null) {
            reopenTestingSessionAfterDeletion(testingSessionId, updatedAt)
        }
        return deleted
    }

    @Query("SELECT EXISTS(SELECT 1 FROM assessments)")
    fun hasAnyMeasurements(): Flow<Boolean>

    @Query(
        """
        SELECT a.id, a.dateTime, a.athleteId, ath.displayName AS athleteName,
               a.protocolId, a.primaryMetricKey, a.primaryMetricValue,
               a.primaryMetricUnit, CASE WHEN a.protocolId = 'ASYMMETRY' THEN NULL ELSE t.side END AS side,
               a.notes IS NOT NULL AS hasNotes, COALESCE(TRIM(t.videoUri), '') <> '' AS hasVideo
        FROM assessments AS a
        LEFT JOIN athletes AS ath ON ath.id = a.athleteId
        LEFT JOIN attempts AS t ON t.assessmentId = a.id AND t.ordinal = 0
        ORDER BY a.dateTime DESC, a.id DESC
        LIMIT 5
        """,
    )
    fun recentFive(): Flow<List<RecentMeasurement>>

    /** Personal/active-athlete home feed. The athlete predicate is evaluated before LIMIT. */
    @Query(
        """
        SELECT a.id, a.dateTime, a.athleteId, ath.displayName AS athleteName,
               a.protocolId, a.primaryMetricKey, a.primaryMetricValue,
               a.primaryMetricUnit, CASE WHEN a.protocolId = 'ASYMMETRY' THEN NULL ELSE t.side END AS side,
               a.notes IS NOT NULL AS hasNotes, COALESCE(TRIM(t.videoUri), '') <> '' AS hasVideo
        FROM assessments AS a
        LEFT JOIN athletes AS ath ON ath.id = a.athleteId
        LEFT JOIN attempts AS t ON t.assessmentId = a.id AND t.ordinal = 0
        WHERE a.athleteId = :athleteId
        ORDER BY a.dateTime DESC, a.id DESC
        LIMIT 5
        """,
    )
    fun recentFiveForAthlete(athleteId: Long): Flow<List<RecentMeasurement>>

    @Query(
        """
        SELECT a.id, a.dateTime, a.athleteId, ath.displayName AS athleteName,
               a.protocolId, a.primaryMetricKey, a.primaryMetricValue,
               a.primaryMetricUnit, CASE WHEN a.protocolId = 'ASYMMETRY' THEN NULL ELSE t.side END AS side,
               a.notes IS NOT NULL AS hasNotes, COALESCE(TRIM(t.videoUri), '') <> '' AS hasVideo
        FROM assessments AS a
        LEFT JOIN athletes AS ath ON ath.id = a.athleteId
        LEFT JOIN attempts AS t ON t.assessmentId = a.id AND t.ordinal = 0
        ORDER BY a.dateTime DESC, a.id DESC
        """,
    )
    fun history(): Flow<List<RecentMeasurement>>

    /** Bounded keyset page. All filters are evaluated by SQLite before LIMIT. */
    @Query(
        """
        SELECT a.id AS id, a.dateTime, 'JUMP' AS kind, a.athleteId,
               ath.displayName AS athleteName, a.protocolId, CASE WHEN a.protocolId = 'ASYMMETRY' THEN NULL ELSE t.side END AS side,
               a.primaryMetricKey, a.primaryMetricValue, a.primaryMetricUnit,
               NULL AS exercise, NULL AS loadKg, NULL AS validRepetitions,
               NULL AS bestMcv, a.notes IS NOT NULL AS hasNotes, COALESCE(TRIM(t.videoUri), '') <> '' AS hasVideo
        FROM assessments AS a
        LEFT JOIN athletes AS ath ON ath.id = a.athleteId
        LEFT JOIN attempts AS t ON t.assessmentId = a.id AND t.ordinal = 0
        WHERE ((:unassignedOnly = 1 AND a.athleteId IS NULL)
          OR (:unassignedOnly = 0 AND (:athleteId IS NULL OR a.athleteId = :athleteId)))
          AND (:groupId IS NULL OR EXISTS (
              SELECT 1 FROM athlete_group_cross_ref AS membership
              WHERE membership.athleteId = a.athleteId AND membership.groupId = :groupId
          ))
          AND (:search IS NULL OR
               ath.normalizedDisplayName LIKE '%' || :search || '%' ESCAPE '\' COLLATE NOCASE
               OR a.protocolId IN (:matchingSeries)
               OR a.protocolId LIKE '%' || :search || '%' ESCAPE '\' COLLATE NOCASE)
          AND (:protocolOrExercise IS NULL OR a.protocolId = :protocolOrExercise)
          AND (:dateFrom IS NULL OR a.dateTime >= :dateFrom)
          AND (:dateTo IS NULL OR a.dateTime <= :dateTo)
          AND (:metricMin IS NULL OR a.primaryMetricValue >= :metricMin)
          AND (:metricMax IS NULL OR a.primaryMetricValue <= :metricMax)
          AND (:cursorDateTime IS NULL OR a.dateTime < :cursorDateTime
            OR (a.dateTime = :cursorDateTime AND
                (a.id < :cursorId OR (:cursorKind = 'ENCODER' AND a.id = :cursorId))))
        ORDER BY a.dateTime DESC, a.id DESC
        LIMIT :limit
        """,
    )
    suspend fun historyPage(
        search: String?, athleteId: Long?, unassignedOnly: Boolean, groupId: Long?, protocolOrExercise: String?,
        dateFrom: Long?, dateTo: Long?, metricMin: Double?, metricMax: Double?,
        cursorDateTime: Long?, cursorId: Long, cursorKind: String, limit: Int, matchingSeries: List<String> = emptyList(),
    ): List<AthleteHistoryPage>

    /**
     * Página keyset acotada de la familia Ángulos. Todos los filtros se evalúan en SQLite antes del
     * LIMIT, igual que [historyPage].
     *
     * No acepta `protocolOrExercise` ni métrica: una raíz de ángulos no tiene protocolo ni métrica
     * primaria, y el llamante debe excluir la familia cuando esos filtros están activos en vez de
     * ignorarlos (ver `HistoryViewModel.historyIncludesAngles`).
     *
     * Orden compartido con las otras familias: `dateTime DESC, id DESC` y, para empates
     * exactos, Ángulos legacy va ÚLTIMA de las tres familias de esta consulta (ENCODER, JUMP,
     * ANGLE). Por eso la frontera del cursor incluye `id = :cursorId` cuando el cursor es de otra
     * familia: esa fila de ángulos todavía no se emitió. Con `cursorKind = 'ANGLE'` la frontera es
     * estricta y no se repite la fila ya leída.
     *
     * La fuente multi-fotograma (`ANGLE_V2`) se lee en [angleV2HistoryPage] y va DESPUÉS de esta
     * familia en el orden global. Eso no cambia el predicado de aquí: si el cursor es
     * `'ANGLE_V2'`, la fila legacy de igual `(createdAt, id)` ya se emitió antes, así que queda
     * excluida por `id < :cursorId`.
     */
    @Query(
        """
        SELECT an.id AS id, an.createdAt AS dateTime, an.athleteId AS athleteId,
               ath.displayName AS athleteName,
               (SELECT COUNT(*) FROM angle_marks AS mark WHERE mark.analysisId = an.id) AS markCount,
               an.videoUri AS videoUri,
               (SELECT mark.name FROM angle_marks AS mark
                  WHERE mark.analysisId = an.id
                  ORDER BY mark.ordinal ASC, mark.id ASC LIMIT 1) AS firstMarkName
        FROM angle_analyses AS an
        LEFT JOIN athletes AS ath ON ath.id = an.athleteId
        WHERE ((:unassignedOnly = 1 AND an.athleteId IS NULL)
          OR (:unassignedOnly = 0 AND (:athleteId IS NULL OR an.athleteId = :athleteId)))
          AND (:groupId IS NULL OR EXISTS (
              SELECT 1 FROM athlete_group_cross_ref AS membership
              WHERE membership.athleteId = an.athleteId AND membership.groupId = :groupId
          ))
          AND (:search IS NULL OR ath.normalizedDisplayName LIKE '%' || :search || '%' ESCAPE '\' COLLATE NOCASE)
          AND (:dateFrom IS NULL OR an.createdAt >= :dateFrom)
          AND (:dateTo IS NULL OR an.createdAt <= :dateTo)
          AND (:cursorDateTime IS NULL OR an.createdAt < :cursorDateTime
            OR (an.createdAt = :cursorDateTime AND
                (an.id < :cursorId OR (:cursorKind IN ('ENCODER', 'JUMP') AND an.id = :cursorId))))
        ORDER BY an.createdAt DESC, an.id DESC
        LIMIT :limit
        """,
    )
    suspend fun angleHistoryPage(
        search: String?, athleteId: Long?, unassignedOnly: Boolean, groupId: Long?,
        dateFrom: Long?, dateTo: Long?,
        cursorDateTime: Long?, cursorId: Long, cursorKind: String, limit: Int,
    ): List<AngleHistoryPage>

    /**
     * Página keyset acotada de las raíces Ángulos multi-fotograma (V2).
     *
     * Comparte contrato con [angleHistoryPage] —filtros evaluados en SQLite antes del LIMIT, misma
     * búsqueda normalizada sobre el nombre del atleta y el MISMO cursor global— pero lee otra tabla y
     * emite una familia de cursor distinta.
     *
     * **Identidad.** El `id` devuelto aquí pertenece a `angle_analysis_v2_roots` y NUNCA se puede
     * interpretar contra `angle_analyses` (ni al revés): son secuencias independientes que pueden
     * coincidir numéricamente. El llamante lo etiqueta con su fuente
     * (`MeasurementHistory.AngleHistorySource.MULTI_FRAME`), y esa fuente es la que hace única la
     * clave de lista y el `kind` del cursor.
     *
     * Los empates se ordenan ENCODER, JUMP, ANGLE, ANGLE_V2 y MOBILITY.
     * Solo se incluye el id del cursor cuando este pertenece a una fuente anterior.
     *
     * **Formato.** Sólo se listan raíces de un formato que este lector sepa interpretar
     * ([analysisFormat], hoy `ANGLE_ANALYSIS_V2_FORMAT`): una raíz de un formato futuro no se
     * presenta como si fuera ésta y no se ofrece un destino que no pudiera leerla.
     *
     * Como [angleHistoryPage], no acepta `protocolOrExercise` ni métrica: una raíz de ángulos no
     * tiene ninguna de las dos, y el llamante excluye la familia cuando esos filtros están activos
     * en vez de ignorarlos (ver `HistoryViewModel.historyIncludesAngles`).
     */
    @Query(
        """
        SELECT root.id AS id, root.createdAt AS dateTime, root.athleteId AS athleteId, root.sessionKey AS sessionKey,
               ath.displayName AS athleteName,
               (SELECT COUNT(*) FROM angle_analysis_v2_frames AS frame
                  JOIN angle_analysis_v2_marks AS mark ON mark.frameId = frame.id
                 WHERE frame.rootId = root.id) AS markCount,
               (SELECT mark.name FROM angle_analysis_v2_frames AS frame
                  JOIN angle_analysis_v2_marks AS mark ON mark.frameId = frame.id
                 WHERE frame.rootId = root.id
                 ORDER BY frame.ordinal ASC, frame.id ASC, mark.ordinal ASC, mark.id ASC LIMIT 1) AS firstMarkName
        FROM angle_analysis_v2_roots AS root
        LEFT JOIN athletes AS ath ON ath.id = root.athleteId
        WHERE root.analysisFormat = :analysisFormat
          AND ((:unassignedOnly = 1 AND root.athleteId IS NULL)
            OR (:unassignedOnly = 0 AND (:athleteId IS NULL OR root.athleteId = :athleteId)))
          AND (:groupId IS NULL OR EXISTS (
              SELECT 1 FROM athlete_group_cross_ref AS membership
              WHERE membership.athleteId = root.athleteId AND membership.groupId = :groupId
          ))
          AND (:search IS NULL OR ath.normalizedDisplayName LIKE '%' || :search || '%' ESCAPE '\' COLLATE NOCASE)
          AND (:dateFrom IS NULL OR root.createdAt >= :dateFrom)
          AND (:dateTo IS NULL OR root.createdAt <= :dateTo)
          AND (:cursorDateTime IS NULL OR root.createdAt < :cursorDateTime
            OR (root.createdAt = :cursorDateTime AND
                (root.id < :cursorId OR (:cursorKind IN ('ENCODER', 'JUMP', 'ANGLE') AND root.id = :cursorId))))
        ORDER BY root.createdAt DESC, root.id DESC
        LIMIT :limit
        """,
    )
    suspend fun angleV2HistoryPage(
        analysisFormat: String,
        search: String?, athleteId: Long?, unassignedOnly: Boolean, groupId: Long?,
        dateFrom: Long?, dateTo: Long?,
        cursorDateTime: Long?, cursorId: Long, cursorKind: String, limit: Int,
    ): List<AngleV2HistoryPage>

    /** Small, reactive PR projection: ordinary roots plus each unilateral attempt in a bilateral root. */
    @Query(
        """
        SELECT a.id AS assessmentId, t.ordinal AS attemptOrdinal, a.dateTime,
               a.protocolId, t.side, t.dropHeightCm, a.primaryMetricKey AS metricKey,
               a.primaryMetricValue AS value, a.primaryMetricUnit AS unit, 0 AS fromBilateral
        FROM assessments a JOIN attempts t ON t.assessmentId = a.id AND t.ordinal = 0
        WHERE a.athleteId = :athleteId AND a.protocolId IN
              ('CMJ', 'SJ', 'ABALAKOV', 'UNILATERAL', 'DROP_JUMP', 'HORIZONTAL')
        UNION ALL
        SELECT a.id AS assessmentId, t.ordinal AS attemptOrdinal, a.dateTime,
               'UNILATERAL' AS protocolId, t.side, t.dropHeightCm,
               m.`key` AS metricKey, m.value, m.unit, 1 AS fromBilateral
        FROM assessments a JOIN attempts t ON t.assessmentId = a.id
             JOIN attempt_metrics m ON m.attemptId = t.id AND m.`key` = 'HEIGHT_CM' AND m.ordinal = 0
        WHERE a.athleteId = :athleteId AND a.protocolId = 'ASYMMETRY'
        ORDER BY dateTime, assessmentId, attemptOrdinal
        """,
    )
    fun personalRecordCandidates(athleteId: Long): Flow<List<PersonalRecordCandidate>>

    /** Protocol-scoped PR candidates (hitting `(athleteId, protocolId, dateTime, id)`). */
    @Query(
        """
        SELECT a.id AS assessmentId, t.ordinal AS attemptOrdinal, a.dateTime,
               a.protocolId, t.side, t.dropHeightCm, a.primaryMetricKey AS metricKey,
               a.primaryMetricValue AS value, a.primaryMetricUnit AS unit, 0 AS fromBilateral
        FROM assessments a JOIN attempts t ON t.assessmentId = a.id AND t.ordinal = 0
        WHERE a.athleteId = :athleteId
          AND (a.protocolId = :protocolId OR (:protocolId = 'ASYMMETRY' AND a.protocolId = 'UNILATERAL'))
          AND a.protocolId IN ('CMJ', 'SJ', 'ABALAKOV', 'UNILATERAL', 'DROP_JUMP', 'HORIZONTAL')
        UNION ALL
        SELECT a.id AS assessmentId, t.ordinal AS attemptOrdinal, a.dateTime,
               'UNILATERAL' AS protocolId, t.side, t.dropHeightCm,
               m.`key` AS metricKey, m.value, m.unit, 1 AS fromBilateral
        FROM assessments a JOIN attempts t ON t.assessmentId = a.id
             JOIN attempt_metrics m ON m.attemptId = t.id AND m.`key` = 'HEIGHT_CM' AND m.ordinal = 0
        WHERE :protocolId IN ('UNILATERAL', 'ASYMMETRY')
          AND a.athleteId = :athleteId AND a.protocolId = 'ASYMMETRY'
        ORDER BY dateTime, assessmentId, attemptOrdinal
        """,
    )
    suspend fun personalRecordCandidatesForProtocol(
        athleteId: Long,
        protocolId: String,
    ): List<PersonalRecordCandidate>

    @Query("SELECT COUNT(*) AS total, MAX(dateTime) AS lastDateTime FROM assessments WHERE athleteId = :athleteId")
    fun athleteSummary(athleteId: Long): Flow<AthleteJumpSummary>

    @Query("SELECT protocolId, COUNT(*) AS count FROM assessments WHERE athleteId = :athleteId GROUP BY protocolId ORDER BY protocolId")
    fun athleteProtocolCounts(athleteId: Long): Flow<List<AthleteProtocolCount>>

    /** Linear scan projection reduced in O(N) Kotlin instead of an O(N^2) NOT EXISTS anti-join. */
    @Query(
        """
        SELECT a.id AS assessmentId, a.protocolId, t.side, a.primaryMetricValue AS value,
               a.primaryMetricUnit AS unit, a.dateTime, t.dropHeightCm
        FROM assessments AS a
        JOIN attempts AS t ON t.assessmentId = a.id AND t.ordinal = 0
        WHERE a.athleteId = :athleteId
          AND a.protocolId != 'ASYMMETRY'
        """,
    )
    fun athleteJumpRecordCandidates(athleteId: Long): Flow<List<AthleteJumpRecord>>

    /** One deterministic maximum per protocol, side, and (for DROP_JUMP) dropHeightCm. */
    fun athleteJumpRecords(athleteId: Long): Flow<List<AthleteJumpRecord>> =
        athleteJumpRecordCandidates(athleteId).let { candidatesFlow ->
            kotlinx.coroutines.flow.flow {
                candidatesFlow.collect { candidates ->
                    val bestByKey = LinkedHashMap<Triple<String, String?, Double?>, AthleteJumpRecord>()
                    for (candidate in candidates) {
                        if (!candidate.value.isFinite() || candidate.value <= 0.0) continue
                        val dropHeight = if (candidate.protocolId == "DROP_JUMP") candidate.dropHeightCm else null
                        val key = Triple(candidate.protocolId, candidate.side, dropHeight)
                        val current = bestByKey[key]
                        if (current == null || isBetterJumpRecord(candidate, current)) {
                            bestByKey[key] = candidate
                        }
                    }
                    emit(
                        bestByKey.values.sortedWith(
                            compareBy<AthleteJumpRecord>({ it.protocolId }, { it.side }, { it.dropHeightCm }, { it.dateTime }, { it.assessmentId }),
                        ),
                    )
                }
            }
        }

    @Query(
        """
        SELECT COUNT(*) AS count,
               AVG(a.primaryMetricValue) AS average,
               MAX(a.primaryMetricValue) AS best
        FROM assessments AS a
        JOIN attempts AS t ON t.assessmentId = a.id AND t.ordinal = 0
        WHERE a.athleteId = :athleteId AND a.protocolId = :protocolId
          AND a.protocolId != 'ASYMMETRY'
          AND a.primaryMetricUnit = :unit
          AND (t.side = :side OR (t.side IS NULL AND :side IS NULL))
        """,
    )
    suspend fun athleteJumpStatsAggregate(
        athleteId: Long,
        protocolId: String,
        side: String?,
        unit: String,
    ): AthleteSeriesAggregateRow

    @Query(
        """
        SELECT latest.primaryMetricValue AS recent,
               latest.dateTime AS recentDateTime,
               latest.id AS recentId
        FROM assessments AS latest
        JOIN attempts AS latestAttempt
          ON latestAttempt.assessmentId = latest.id AND latestAttempt.ordinal = 0
        WHERE latest.athleteId = :athleteId AND latest.protocolId = :protocolId
          AND latest.protocolId != 'ASYMMETRY'
          AND latest.primaryMetricUnit = :unit
          AND (latestAttempt.side = :side OR (latestAttempt.side IS NULL AND :side IS NULL))
        ORDER BY latest.dateTime DESC, latest.id DESC
        LIMIT 1
        """,
    )
    suspend fun athleteJumpStatsRecent(
        athleteId: Long,
        protocolId: String,
        side: String?,
        unit: String,
    ): AthleteSeriesRecentRow?

    /** Full-history aggregate; recent is selected by dateTime and id, not by a bounded evolution page. */
    @Transaction
    suspend fun athleteJumpStats(
        athleteId: Long,
        protocolId: String,
        side: String?,
        unit: String,
    ): AthleteSeriesStats {
        val aggregate = athleteJumpStatsAggregate(athleteId, protocolId, side, unit)
        val latest = if (aggregate.count > 0) {
            athleteJumpStatsRecent(athleteId, protocolId, side, unit)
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
        SELECT a.id AS id, a.dateTime, a.primaryMetricValue AS value,
               a.primaryMetricUnit AS unit, 'JUMP' AS kind
        FROM assessments AS a
        JOIN attempts AS t ON t.assessmentId = a.id AND t.ordinal = 0
        WHERE a.athleteId = :athleteId AND a.protocolId = :protocolId
          AND a.protocolId != 'ASYMMETRY'
          AND (t.side = :side OR (t.side IS NULL AND :side IS NULL))
        ORDER BY a.dateTime DESC, a.id DESC
        LIMIT 50
        """,
    )
    suspend fun athleteJumpEvolution(athleteId: Long, protocolId: String, side: String?): List<AthleteEvolutionPoint>

    @Query(
        """
        SELECT a.id AS id, a.dateTime, 'JUMP' AS kind, a.athleteId,
               ath.displayName AS athleteName, a.protocolId, CASE WHEN a.protocolId = 'ASYMMETRY' THEN NULL ELSE t.side END AS side,
               a.primaryMetricKey, a.primaryMetricValue, a.primaryMetricUnit,
               NULL AS exercise, NULL AS loadKg, NULL AS validRepetitions,
               NULL AS bestMcv, a.notes IS NOT NULL AS hasNotes, COALESCE(TRIM(t.videoUri), '') <> '' AS hasVideo
        FROM assessments AS a
        LEFT JOIN athletes AS ath ON ath.id = a.athleteId
        LEFT JOIN attempts AS t ON t.assessmentId = a.id AND t.ordinal = 0
        WHERE a.athleteId = :athleteId
          AND (:cursorDateTime IS NULL OR a.dateTime < :cursorDateTime
            OR (a.dateTime = :cursorDateTime AND
                (a.id < :cursorId OR (:cursorKind = 'ENCODER' AND a.id = :cursorId))))
        ORDER BY a.dateTime DESC, a.id DESC
        LIMIT 20
        """,
    )
    suspend fun athleteHistoryPage(
        athleteId: Long,
        cursorDateTime: Long?,
        cursorId: Long,
        cursorKind: String,
    ): List<AthleteHistoryPage>

    /**
     * Intentos de salto de un protocolo reutilizables como medicion de una condicion F-V-P.
     *
     * Una fila por intento con metrica de altura (`HEIGHT_CM`, ordinal 0); se ordena por fecha
     * descendente y se acota con `limit` (nunca se lee el historial completo). `protocolId` filtra
     * el protocolo (SJ canonico para F-V-P); la altura se devuelve en cm tal como se persistio.
     *
     * El tiempo de vuelo del mismo intento (`FLIGHT_TIME_MS`, ordinal 0) se lee con un LEFT JOIN:
     * un intento sin esa metrica devuelve `flightTimeMs = null`, nunca un valor inventado ni el de
     * otro intento.
     */
    @Query(
        """
        SELECT a.id AS assessmentId, t.ordinal AS attemptOrdinal, a.dateTime AS dateTime,
               m.value AS heightCm, t.detectedFps AS detectedFps, t.side AS side,
               a.protocolId AS protocolId,
               CASE WHEN t.videoUri IS NOT NULL AND TRIM(t.videoUri) <> '' THEN 1 ELSE 0 END AS hasVideoUri,
               a.notes AS notes,
               ft.value AS flightTimeMs
        FROM assessments AS a
        INNER JOIN attempts AS t ON t.assessmentId = a.id
        INNER JOIN attempt_metrics AS m ON m.attemptId = t.id AND m.`key` = 'HEIGHT_CM' AND m.ordinal = 0
        LEFT JOIN attempt_metrics AS ft ON ft.attemptId = t.id AND ft.`key` = 'FLIGHT_TIME_MS' AND ft.ordinal = 0
        WHERE a.athleteId = :athleteId AND a.protocolId = :protocolId
        ORDER BY a.dateTime DESC, a.id DESC, t.ordinal ASC
        LIMIT :limit
        """,
    )
    suspend fun reusableMeasurementsFor(athleteId: Long, protocolId: String, limit: Int): List<ReusableJumpMeasurementRow>
}

private fun isBetterJumpRecord(candidate: AthleteJumpRecord, current: AthleteJumpRecord): Boolean =
    candidate.value > current.value ||
        (candidate.value == current.value && candidate.dateTime < current.dateTime) ||
        (candidate.value == current.value && candidate.dateTime == current.dateTime && candidate.assessmentId < current.assessmentId)

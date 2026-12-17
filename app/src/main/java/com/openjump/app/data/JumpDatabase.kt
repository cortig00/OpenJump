package com.openjump.app.data

import android.content.Context
import com.openjump.app.data.mobility.ImportMobilityV1
import com.openjump.app.data.mobility.MobilityDao
import com.openjump.app.data.mobility.MobilityEvaluation
import com.openjump.app.data.mobility.MobilityImportState
import com.openjump.app.data.mobility.MobilityRow
import kotlinx.serialization.json.Json
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AssessmentEntity::class,
        AttemptEntity::class,
        AttemptEventEntity::class,
        AttemptMetricEntity::class,
        AttemptCalibrationEntity::class,
        AttemptSpatialMarkEntity::class,
        EncoderSessionEntity::class,
        EncoderSampleEntity::class,
        EncoderSessionTraceEntity::class,
        EncoderRepetitionEntity::class,
        EncoderRepMetricEntity::class,
        AthleteEntity::class,
        MobilityRow::class,
        MobilityImportState::class,
        GroupEntity::class,
        AthleteGroupCrossRef::class,
        TestingSessionEntity::class,
        TestingParticipantEntity::class,
        FvpAssessmentEntity::class,
        FvpConditionEntity::class,
        FvpAttemptEntity::class,
        AngleAnalysisEntity::class,
        AngleMarkEntity::class,
        AngleAnalysisV2RootEntity::class,
        AngleAnalysisV2FrameEntity::class,
        AngleAnalysisV2MarkEntity::class,
    ],
    version = 17,
    exportSchema = true,
)
abstract class JumpDatabase : RoomDatabase() {

    abstract fun jumpDao(): JumpDao
    abstract fun encoderDao(): EncoderDao
    abstract fun mobilityDao(): MobilityDao
    abstract fun athleteDao(): AthleteDao
    abstract fun groupDao(): GroupDao
    abstract fun testingDao(): TestingDao
    abstract fun fvpDao(): FvpDao
    abstract fun angleDao(): AngleDao
    /** Sólo lectura a propósito: el escritor multi-fotograma llega con imágenes y backup. */
    abstract fun angleAnalysisV2Dao(): AngleAnalysisV2Dao
    abstract fun dataExportDao(): com.openjump.app.data.export.DataExportDao
    abstract fun manualBackupDao(): com.openjump.app.data.backup.ManualBackupDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS assessments (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        sessionKey TEXT NOT NULL,
                        protocolId TEXT NOT NULL,
                        dateTime INTEGER NOT NULL,
                        primaryMetricKey TEXT NOT NULL,
                        primaryMetricValue REAL NOT NULL,
                        primaryMetricUnit TEXT NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_assessments_sessionKey " +
                        "ON assessments (sessionKey)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS attempts (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        assessmentId INTEGER NOT NULL,
                        ordinal INTEGER NOT NULL,
                        side TEXT,
                        source TEXT NOT NULL,
                        videoUri TEXT,
                        detectedFps INTEGER NOT NULL,
                        dropHeightCm REAL,
                        distanceCm REAL,
                        FOREIGN KEY (assessmentId) REFERENCES assessments (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_attempts_assessmentId ON attempts (assessmentId)",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_attempts_assessmentId_ordinal " +
                        "ON attempts (assessmentId, ordinal)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS attempt_events (
                        attemptId INTEGER NOT NULL,
                        type TEXT NOT NULL,
                        ordinal INTEGER NOT NULL,
                        ptsUs INTEGER NOT NULL,
                        PRIMARY KEY (attemptId, type, ordinal),
                        FOREIGN KEY (attemptId) REFERENCES attempts (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_attempt_events_attemptId " +
                        "ON attempt_events (attemptId)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS attempt_metrics (
                        attemptId INTEGER NOT NULL,
                        `key` TEXT NOT NULL,
                        ordinal INTEGER NOT NULL,
                        value REAL NOT NULL,
                        unit TEXT NOT NULL,
                        PRIMARY KEY (attemptId, `key`, ordinal),
                        FOREIGN KEY (attemptId) REFERENCES attempts (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_attempt_metrics_attemptId " +
                        "ON attempt_metrics (attemptId)",
                )

                db.execSQL(
                    """
                    INSERT INTO assessments (
                        id, sessionKey, protocolId, dateTime,
                        primaryMetricKey, primaryMetricValue, primaryMetricUnit
                    )
                    SELECT id, 'legacy-' || id, testType, dateTime,
                           'HEIGHT_CM', jumpHeightCm, 'CENTIMETER'
                    FROM jump_measurements
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO attempts (
                        id, assessmentId, ordinal, side, source, videoUri,
                        detectedFps, dropHeightCm, distanceCm
                    )
                    SELECT id, id, 0, NULL, 'UNKNOWN', videoUri,
                           detectedFps, NULL, NULL
                    FROM jump_measurements
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO attempt_events (attemptId, type, ordinal, ptsUs)
                    SELECT id, 'MOVEMENT_START', 0, movementStartTimestampUs FROM jump_measurements
                    UNION ALL
                    SELECT id, 'TAKEOFF', 0, takeoffTimestampUs FROM jump_measurements
                    UNION ALL
                    SELECT id, 'LANDING', 0, landingTimestampUs FROM jump_measurements
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO attempt_metrics (attemptId, `key`, ordinal, value, unit)
                    SELECT id, 'HEIGHT_CM', 0, jumpHeightCm, 'CENTIMETER' FROM jump_measurements
                    UNION ALL
                    SELECT id, 'FLIGHT_TIME_MS', 0, flightTimeMs, 'MILLISECOND' FROM jump_measurements
                    UNION ALL
                    SELECT id, 'TAKEOFF_VELOCITY_MPS', 0, takeoffVelocity, 'METER_PER_SECOND'
                        FROM jump_measurements
                    UNION ALL
                    SELECT id, 'TIME_TO_TAKEOFF_MS', 0, timeToTakeoffMs, 'MILLISECOND'
                        FROM jump_measurements
                    UNION ALL
                    SELECT id, 'RSI_MOD', 0, rsiMod, 'METER_PER_SECOND' FROM jump_measurements
                    """.trimIndent(),
                )
                db.execSQL("DROP TABLE jump_measurements")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS encoder_sessions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        sessionKey TEXT NOT NULL,
                        exercise TEXT NOT NULL,
                        loadKg REAL NOT NULL,
                        dateTime INTEGER NOT NULL,
                        source TEXT NOT NULL,
                        videoUri TEXT,
                        observedFps REAL,
                        nominalFps REAL,
                        captureFps REAL,
                        timingMode TEXT NOT NULL,
                        slowMotionFactor REAL NOT NULL,
                        calibrationFrameIndex INTEGER NOT NULL,
                        calibrationAX REAL NOT NULL,
                        calibrationAY REAL NOT NULL,
                        calibrationBX REAL NOT NULL,
                        calibrationBY REAL NOT NULL,
                        referenceLengthM REAL NOT NULL,
                        metersPerPixel REAL NOT NULL,
                        analysisVersion INTEGER NOT NULL,
                        minimumVelocityMps REAL NOT NULL,
                        noiseMultiplier REAL NOT NULL,
                        exitRatio REAL NOT NULL,
                        minimumDirectionHoldUs INTEGER NOT NULL,
                        stationaryDurationUs INTEGER NOT NULL,
                        pauseDurationUs INTEGER NOT NULL,
                        minimumPhaseDurationUs INTEGER NOT NULL,
                        minimumPhaseDisplacementM REAL NOT NULL,
                        romOutlierFraction REAL NOT NULL,
                        minimumMedianConfidence REAL NOT NULL,
                        maximumUncertainFraction REAL NOT NULL,
                        smoothingWindowSamples INTEGER NOT NULL,
                        velocityEnterMps REAL,
                        velocityExitMps REAL,
                        totalRepetitions INTEGER NOT NULL,
                        validRepetitions INTEGER NOT NULL,
                        bestMcv REAL,
                        setVelocityLoss REAL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_encoder_sessions_sessionKey " +
                        "ON encoder_sessions (sessionKey)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS encoder_samples (
                        sessionId INTEGER NOT NULL,
                        ordinal INTEGER NOT NULL,
                        frameIndex INTEGER NOT NULL,
                        sourcePtsUs INTEGER NOT NULL,
                        physicalTimeUs INTEGER,
                        rawPixelX REAL,
                        rawPixelY REAL,
                        rawMetricX REAL,
                        rawMetricY REAL,
                        smoothedMetricX REAL,
                        smoothedMetricY REAL,
                        velocityXMps REAL,
                        velocityYMps REAL,
                        confidence REAL NOT NULL,
                        trackingStatus TEXT NOT NULL,
                        observationKind TEXT NOT NULL,
                        fitResidualM REAL,
                        gapBeforeUs INTEGER,
                        PRIMARY KEY (sessionId, ordinal),
                        FOREIGN KEY (sessionId) REFERENCES encoder_sessions (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_encoder_samples_sessionId ON encoder_samples (sessionId)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS encoder_repetitions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        sessionId INTEGER NOT NULL,
                        ordinal INTEGER NOT NULL,
                        startSample INTEGER NOT NULL,
                        endSample INTEGER NOT NULL,
                        eccentricStartSample INTEGER NOT NULL,
                        eccentricEndSample INTEGER NOT NULL,
                        concentricStartSample INTEGER NOT NULL,
                        concentricEndSample INTEGER NOT NULL,
                        quality TEXT NOT NULL,
                        reasons TEXT NOT NULL,
                        FOREIGN KEY (sessionId) REFERENCES encoder_sessions (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_encoder_repetitions_sessionId ON encoder_repetitions (sessionId)")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_encoder_repetitions_sessionId_ordinal " +
                        "ON encoder_repetitions (sessionId, ordinal)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS encoder_rep_metrics (
                        repetitionId INTEGER NOT NULL,
                        `key` TEXT NOT NULL,
                        value REAL,
                        unit TEXT NOT NULL,
                        validity TEXT NOT NULL,
                        reason TEXT,
                        PRIMARY KEY (repetitionId, `key`),
                        FOREIGN KEY (repetitionId) REFERENCES encoder_repetitions (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_encoder_rep_metrics_repetitionId " +
                        "ON encoder_rep_metrics (repetitionId)",
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS attempt_calibrations (
                        attemptId INTEGER NOT NULL,
                        frameIndex INTEGER NOT NULL,
                        pointAX REAL NOT NULL,
                        pointAY REAL NOT NULL,
                        pointBX REAL NOT NULL,
                        pointBY REAL NOT NULL,
                        referenceLengthM REAL NOT NULL,
                        metersPerPixel REAL NOT NULL,
                        PRIMARY KEY (attemptId),
                        FOREIGN KEY (attemptId) REFERENCES attempts (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS attempt_spatial_marks (
                        attemptId INTEGER NOT NULL,
                        type TEXT NOT NULL,
                        frameIndex INTEGER NOT NULL,
                        ptsUs INTEGER NOT NULL,
                        pointX REAL NOT NULL,
                        pointY REAL NOT NULL,
                        PRIMARY KEY (attemptId, type),
                        FOREIGN KEY (attemptId) REFERENCES attempts (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_attempt_spatial_marks_attemptId " +
                        "ON attempt_spatial_marks (attemptId)",
                )
            }
        }

        /**
         * v5 adds nullable ownership columns for legacy rows and physical NO ACTION FKs for
         * all future writes. SQLite cannot add a FK with ALTER TABLE, and Room invokes this
         * migration inside a transaction where changing PRAGMA foreign_keys is unsafe. Back up
         * both complete ownership trees, rebuild the roots, then recreate and restore children.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS athletes (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        displayName TEXT NOT NULL,
                        birthDate INTEGER,
                        sex TEXT,
                        notes TEXT,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        archivedAt INTEGER
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_athletes_archivedAt_displayName ON athletes (archivedAt, displayName)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_athletes_displayName ON athletes (displayName)")

                val jumpChildren = listOf(
                    "attempt_events", "attempt_metrics", "attempt_calibrations", "attempt_spatial_marks", "attempts",
                )
                val encoderChildren = listOf("encoder_rep_metrics", "encoder_repetitions", "encoder_samples")
                listOf("assessments", "encoder_sessions") .forEach { table ->
                    db.execSQL("CREATE TABLE ${table}_backup AS SELECT * FROM $table")
                }
                (jumpChildren + encoderChildren).forEach { table ->
                    db.execSQL("CREATE TABLE ${table}_backup AS SELECT * FROM $table")
                }
                (jumpChildren + encoderChildren).forEach { table -> db.execSQL("DROP TABLE $table") }
                db.execSQL("DROP TABLE assessments")
                db.execSQL("DROP TABLE encoder_sessions")

                db.execSQL(
                    """
                    CREATE TABLE assessments (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        sessionKey TEXT NOT NULL,
                        athleteId INTEGER,
                        testingSessionId INTEGER,
                        protocolId TEXT NOT NULL,
                        dateTime INTEGER NOT NULL,
                        primaryMetricKey TEXT NOT NULL,
                        primaryMetricValue REAL NOT NULL,
                        primaryMetricUnit TEXT NOT NULL,
                        FOREIGN KEY (athleteId) REFERENCES athletes (id)
                            ON UPDATE NO ACTION ON DELETE NO ACTION
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE encoder_sessions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        sessionKey TEXT NOT NULL,
                        athleteId INTEGER,
                        testingSessionId INTEGER,
                        exercise TEXT NOT NULL,
                        loadKg REAL NOT NULL,
                        dateTime INTEGER NOT NULL,
                        source TEXT NOT NULL,
                        videoUri TEXT,
                        observedFps REAL,
                        nominalFps REAL,
                        captureFps REAL,
                        timingMode TEXT NOT NULL,
                        slowMotionFactor REAL NOT NULL,
                        calibrationFrameIndex INTEGER NOT NULL,
                        calibrationAX REAL NOT NULL,
                        calibrationAY REAL NOT NULL,
                        calibrationBX REAL NOT NULL,
                        calibrationBY REAL NOT NULL,
                        referenceLengthM REAL NOT NULL,
                        metersPerPixel REAL NOT NULL,
                        analysisVersion INTEGER NOT NULL,
                        minimumVelocityMps REAL NOT NULL,
                        noiseMultiplier REAL NOT NULL,
                        exitRatio REAL NOT NULL,
                        minimumDirectionHoldUs INTEGER NOT NULL,
                        stationaryDurationUs INTEGER NOT NULL,
                        pauseDurationUs INTEGER NOT NULL,
                        minimumPhaseDurationUs INTEGER NOT NULL,
                        minimumPhaseDisplacementM REAL NOT NULL,
                        romOutlierFraction REAL NOT NULL,
                        minimumMedianConfidence REAL NOT NULL,
                        maximumUncertainFraction REAL NOT NULL,
                        smoothingWindowSamples INTEGER NOT NULL,
                        velocityEnterMps REAL,
                        velocityExitMps REAL,
                        totalRepetitions INTEGER NOT NULL,
                        validRepetitions INTEGER NOT NULL,
                        bestMcv REAL,
                        setVelocityLoss REAL,
                        FOREIGN KEY (athleteId) REFERENCES athletes (id)
                            ON UPDATE NO ACTION ON DELETE NO ACTION
                    )
                    """.trimIndent(),
                )
                db.execSQL("INSERT INTO assessments SELECT id, sessionKey, NULL, NULL, protocolId, dateTime, primaryMetricKey, primaryMetricValue, primaryMetricUnit FROM assessments_backup")
                db.execSQL("INSERT INTO encoder_sessions SELECT id, sessionKey, NULL, NULL, exercise, loadKg, dateTime, source, videoUri, observedFps, nominalFps, captureFps, timingMode, slowMotionFactor, calibrationFrameIndex, calibrationAX, calibrationAY, calibrationBX, calibrationBY, referenceLengthM, metersPerPixel, analysisVersion, minimumVelocityMps, noiseMultiplier, exitRatio, minimumDirectionHoldUs, stationaryDurationUs, pauseDurationUs, minimumPhaseDurationUs, minimumPhaseDisplacementM, romOutlierFraction, minimumMedianConfidence, maximumUncertainFraction, smoothingWindowSamples, velocityEnterMps, velocityExitMps, totalRepetitions, validRepetitions, bestMcv, setVelocityLoss FROM encoder_sessions_backup")

                db.execSQL("CREATE UNIQUE INDEX index_assessments_sessionKey ON assessments (sessionKey)")
                db.execSQL("CREATE INDEX index_assessments_athleteId_dateTime_id ON assessments (athleteId, dateTime, id)")
                db.execSQL("CREATE INDEX index_assessments_testingSessionId_dateTime_id ON assessments (testingSessionId, dateTime, id)")
                db.execSQL("CREATE INDEX index_assessments_dateTime_id ON assessments (dateTime, id)")
                db.execSQL("CREATE UNIQUE INDEX index_encoder_sessions_sessionKey ON encoder_sessions (sessionKey)")
                db.execSQL("CREATE INDEX index_encoder_sessions_athleteId_dateTime_id ON encoder_sessions (athleteId, dateTime, id)")
                db.execSQL("CREATE INDEX index_encoder_sessions_testingSessionId_dateTime_id ON encoder_sessions (testingSessionId, dateTime, id)")
                db.execSQL("CREATE INDEX index_encoder_sessions_dateTime_id ON encoder_sessions (dateTime, id)")

                db.execSQL(
                    """
                    CREATE TABLE attempts (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        assessmentId INTEGER NOT NULL,
                        ordinal INTEGER NOT NULL,
                        side TEXT,
                        source TEXT NOT NULL,
                        videoUri TEXT,
                        detectedFps INTEGER NOT NULL,
                        dropHeightCm REAL,
                        distanceCm REAL,
                        FOREIGN KEY (assessmentId) REFERENCES assessments (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX index_attempts_assessmentId ON attempts (assessmentId)")
                db.execSQL("CREATE UNIQUE INDEX index_attempts_assessmentId_ordinal ON attempts (assessmentId, ordinal)")
                db.execSQL(
                    """
                    CREATE TABLE attempt_events (
                        attemptId INTEGER NOT NULL,
                        type TEXT NOT NULL,
                        ordinal INTEGER NOT NULL,
                        ptsUs INTEGER NOT NULL,
                        PRIMARY KEY (attemptId, type, ordinal),
                        FOREIGN KEY (attemptId) REFERENCES attempts (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX index_attempt_events_attemptId ON attempt_events (attemptId)")
                db.execSQL(
                    """
                    CREATE TABLE attempt_metrics (
                        attemptId INTEGER NOT NULL,
                        `key` TEXT NOT NULL,
                        ordinal INTEGER NOT NULL,
                        value REAL NOT NULL,
                        unit TEXT NOT NULL,
                        PRIMARY KEY (attemptId, `key`, ordinal),
                        FOREIGN KEY (attemptId) REFERENCES attempts (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX index_attempt_metrics_attemptId ON attempt_metrics (attemptId)")
                db.execSQL(
                    """
                    CREATE TABLE attempt_calibrations (
                        attemptId INTEGER NOT NULL,
                        frameIndex INTEGER NOT NULL,
                        pointAX REAL NOT NULL,
                        pointAY REAL NOT NULL,
                        pointBX REAL NOT NULL,
                        pointBY REAL NOT NULL,
                        referenceLengthM REAL NOT NULL,
                        metersPerPixel REAL NOT NULL,
                        PRIMARY KEY (attemptId),
                        FOREIGN KEY (attemptId) REFERENCES attempts (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE attempt_spatial_marks (
                        attemptId INTEGER NOT NULL,
                        type TEXT NOT NULL,
                        frameIndex INTEGER NOT NULL,
                        ptsUs INTEGER NOT NULL,
                        pointX REAL NOT NULL,
                        pointY REAL NOT NULL,
                        PRIMARY KEY (attemptId, type),
                        FOREIGN KEY (attemptId) REFERENCES attempts (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX index_attempt_spatial_marks_attemptId ON attempt_spatial_marks (attemptId)")
                db.execSQL("INSERT INTO attempts SELECT * FROM attempts_backup")
                db.execSQL("INSERT INTO attempt_events SELECT * FROM attempt_events_backup")
                db.execSQL("INSERT INTO attempt_metrics SELECT * FROM attempt_metrics_backup")
                db.execSQL("INSERT INTO attempt_calibrations SELECT * FROM attempt_calibrations_backup")
                db.execSQL("INSERT INTO attempt_spatial_marks SELECT * FROM attempt_spatial_marks_backup")

                db.execSQL(
                    """
                    CREATE TABLE encoder_samples (
                        sessionId INTEGER NOT NULL,
                        ordinal INTEGER NOT NULL,
                        frameIndex INTEGER NOT NULL,
                        sourcePtsUs INTEGER NOT NULL,
                        physicalTimeUs INTEGER,
                        rawPixelX REAL,
                        rawPixelY REAL,
                        rawMetricX REAL,
                        rawMetricY REAL,
                        smoothedMetricX REAL,
                        smoothedMetricY REAL,
                        velocityXMps REAL,
                        velocityYMps REAL,
                        confidence REAL NOT NULL,
                        trackingStatus TEXT NOT NULL,
                        observationKind TEXT NOT NULL,
                        fitResidualM REAL,
                        gapBeforeUs INTEGER,
                        PRIMARY KEY (sessionId, ordinal),
                        FOREIGN KEY (sessionId) REFERENCES encoder_sessions (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX index_encoder_samples_sessionId ON encoder_samples (sessionId)")
                db.execSQL(
                    """
                    CREATE TABLE encoder_repetitions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        sessionId INTEGER NOT NULL,
                        ordinal INTEGER NOT NULL,
                        startSample INTEGER NOT NULL,
                        endSample INTEGER NOT NULL,
                        eccentricStartSample INTEGER NOT NULL,
                        eccentricEndSample INTEGER NOT NULL,
                        concentricStartSample INTEGER NOT NULL,
                        concentricEndSample INTEGER NOT NULL,
                        quality TEXT NOT NULL,
                        reasons TEXT NOT NULL,
                        FOREIGN KEY (sessionId) REFERENCES encoder_sessions (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX index_encoder_repetitions_sessionId ON encoder_repetitions (sessionId)")
                db.execSQL("CREATE UNIQUE INDEX index_encoder_repetitions_sessionId_ordinal ON encoder_repetitions (sessionId, ordinal)")
                db.execSQL(
                    """
                    CREATE TABLE encoder_rep_metrics (
                        repetitionId INTEGER NOT NULL,
                        `key` TEXT NOT NULL,
                        value REAL,
                        unit TEXT NOT NULL,
                        validity TEXT NOT NULL,
                        reason TEXT,
                        PRIMARY KEY (repetitionId, `key`),
                        FOREIGN KEY (repetitionId) REFERENCES encoder_repetitions (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX index_encoder_rep_metrics_repetitionId ON encoder_rep_metrics (repetitionId)")
                db.execSQL("INSERT INTO encoder_samples SELECT * FROM encoder_samples_backup")
                db.execSQL("INSERT INTO encoder_repetitions SELECT * FROM encoder_repetitions_backup")
                db.execSQL("INSERT INTO encoder_rep_metrics SELECT * FROM encoder_rep_metrics_backup")

                (jumpChildren + encoderChildren + listOf("assessments", "encoder_sessions")).forEach { table ->
                    db.execSQL("DROP TABLE ${table}_backup")
                }
            }
        }

        /** v5→v6 is strictly additive: groups and memberships do not touch existing data. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS athlete_groups (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        notes TEXT,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        archivedAt INTEGER
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_athlete_groups_archivedAt_name ON athlete_groups (archivedAt, name)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_athlete_groups_name ON athlete_groups (name)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS athlete_group_cross_ref (
                        groupId INTEGER NOT NULL,
                        athleteId INTEGER NOT NULL,
                        PRIMARY KEY (groupId, athleteId),
                        FOREIGN KEY (groupId) REFERENCES athlete_groups (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY (athleteId) REFERENCES athletes (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_athlete_group_cross_ref_groupId ON athlete_group_cross_ref (groupId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_athlete_group_cross_ref_athleteId ON athlete_group_cross_ref (athleteId)")
            }
        }

        /** v6→v7 is additive; root testingSessionId columns deliberately remain nullable and are validated transactionally by each root DAO. */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS testing_sessions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        groupId INTEGER,
                        groupNameSnapshot TEXT,
                        family TEXT NOT NULL,
                        protocolId TEXT,
                        exercise TEXT,
                        side TEXT,
                        dropHeightCm REAL,
                        loadKg REAL,
                        plateDiameterCm REAL,
                        targetAttempts INTEGER NOT NULL,
                        status TEXT NOT NULL,
                        currentOrdinal INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        completedAt INTEGER,
                        FOREIGN KEY (groupId) REFERENCES athlete_groups (id)
                            ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_testing_sessions_groupId ON testing_sessions (groupId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_testing_sessions_status_updatedAt ON testing_sessions (status, updatedAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_testing_sessions_createdAt ON testing_sessions (createdAt)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS testing_participants (
                        sessionId INTEGER NOT NULL,
                        athleteId INTEGER NOT NULL,
                        ordinal INTEGER NOT NULL,
                        skippedAt INTEGER,
                        PRIMARY KEY (sessionId, athleteId),
                        FOREIGN KEY (sessionId) REFERENCES testing_sessions (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY (athleteId) REFERENCES athletes (id)
                            ON UPDATE NO ACTION ON DELETE NO ACTION
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_testing_participants_sessionId_ordinal ON testing_participants (sessionId, ordinal)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_testing_participants_athleteId ON testing_participants (athleteId)")
            }
        }

        /** v7→v8 adds an optional bundled-avatar key without changing athlete identity. */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE athletes ADD COLUMN avatarKey TEXT")
            }
        }

        /** v8→v9 stores optional anthropometric data in canonical metric units. */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE athletes ADD COLUMN weightKg REAL")
                db.execSQL("ALTER TABLE athletes ADD COLUMN heightCm REAL")
            }
        }

        /** v9→v10 is strictly additive; all new values are nullable for legacy rows. */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE assessments ADD COLUMN notes TEXT")
                db.execSQL("ALTER TABLE encoder_sessions ADD COLUMN notes TEXT")
                db.execSQL("ALTER TABLE attempt_events ADD COLUMN frameIndex INTEGER")
                db.execSQL("ALTER TABLE attempt_events ADD COLUMN previousPtsUs INTEGER")
                db.execSQL("ALTER TABLE attempt_events ADD COLUMN nextPtsUs INTEGER")
            }
        }

        /** v10→v11 is strictly additive: the three F-V-P tables plus their indices, no legacy data touched. */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS fvp_assessments (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        sessionKey TEXT NOT NULL,
                        athleteId INTEGER,
                        testingSessionId INTEGER,
                        protocolId TEXT NOT NULL,
                        dateTime INTEGER NOT NULL,
                        bodyMassKg REAL NOT NULL,
                        bodyMassSource TEXT NOT NULL,
                        pushOffMode TEXT NOT NULL,
                        pushOffM REAL NOT NULL,
                        pushOffSource TEXT NOT NULL,
                        pushOffLandmark TEXT,
                        pushOffLandmarkHeightCm REAL,
                        pushOffProtocol TEXT,
                        pushOffMeasuredAt INTEGER,
                        pushOffCrouchCm REAL,
                        pushOffExtendedCm REAL,
                        sourceFps REAL,
                        algorithmVersion TEXT NOT NULL,
                        methodVersion TEXT NOT NULL,
                        notes TEXT,
                        f0N REAL NOT NULL,
                        slopeFv REAL NOT NULL,
                        sfvNsPerM REAL NOT NULL,
                        v0Mps REAL,
                        pmaxW REAL,
                        r2 REAL,
                        conditionCount INTEGER NOT NULL,
                        vMinMps REAL NOT NULL,
                        vMaxMps REAL NOT NULL,
                        fMinN REAL NOT NULL,
                        fMaxN REAL NOT NULL,
                        f0RelNPerKg REAL,
                        pmaxRelWPerKg REAL,
                        warningsCsv TEXT NOT NULL,
                        FOREIGN KEY (athleteId) REFERENCES athletes (id)
                            ON UPDATE NO ACTION ON DELETE NO ACTION
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_fvp_assessments_sessionKey " +
                        "ON fvp_assessments (sessionKey)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_fvp_assessments_athleteId_dateTime_id " +
                        "ON fvp_assessments (athleteId, dateTime, id)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_fvp_assessments_testingSessionId_dateTime_id " +
                        "ON fvp_assessments (testingSessionId, dateTime, id)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_fvp_assessments_dateTime_id " +
                        "ON fvp_assessments (dateTime, id)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS fvp_conditions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        assessmentId INTEGER NOT NULL,
                        ordinal INTEGER NOT NULL,
                        conditionKey TEXT NOT NULL,
                        addedLoadKg REAL NOT NULL,
                        totalMassKg REAL NOT NULL,
                        pushOffM REAL NOT NULL,
                        selectedHeightM REAL NOT NULL,
                        selectedAttemptOrdinal INTEGER,
                        FOREIGN KEY (assessmentId) REFERENCES fvp_assessments (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_fvp_conditions_assessmentId " +
                        "ON fvp_conditions (assessmentId)",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_fvp_conditions_assessmentId_ordinal " +
                        "ON fvp_conditions (assessmentId, ordinal)",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_fvp_conditions_assessmentId_conditionKey " +
                        "ON fvp_conditions (assessmentId, conditionKey)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS fvp_attempts (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        conditionId INTEGER NOT NULL,
                        ordinal INTEGER NOT NULL,
                        heightM REAL NOT NULL,
                        method TEXT NOT NULL,
                        flightTimeS REAL,
                        sourceFps REAL,
                        sourceAssessmentId INTEGER,
                        sourceAttemptOrdinal INTEGER,
                        sourceProtocolId TEXT,
                        valid INTEGER NOT NULL,
                        exclusionReason TEXT,
                        notes TEXT,
                        FOREIGN KEY (conditionId) REFERENCES fvp_conditions (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_fvp_attempts_conditionId " +
                        "ON fvp_attempts (conditionId)",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_fvp_attempts_conditionId_ordinal " +
                        "ON fvp_attempts (conditionId, ordinal)",
                )
            }
        }

        /**
         * v11→v12 is strictly additive: provenance/acquisition columns on the three F-V-P tables.
         * Existing rows keep NULL on the optional columns and the 'UNKNOWN' literal on the four
         * enum-like TEXT columns; no legacy row, index or foreign key is touched.
         */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE fvp_assessments ADD COLUMN acquiredAt INTEGER")
                db.execSQL(
                    "ALTER TABLE fvp_assessments ADD COLUMN acquisitionContextKind " +
                        "TEXT NOT NULL DEFAULT 'UNKNOWN'",
                )
                db.execSQL("ALTER TABLE fvp_assessments ADD COLUMN acquisitionContextKey TEXT")
                db.execSQL(
                    "ALTER TABLE fvp_assessments ADD COLUMN bodyMassMeasurement " +
                        "TEXT NOT NULL DEFAULT 'UNKNOWN'",
                )
                db.execSQL("ALTER TABLE fvp_assessments ADD COLUMN bodyMassMeasuredAt INTEGER")
                db.execSQL(
                    "ALTER TABLE fvp_conditions ADD COLUMN addedLoadSource " +
                        "TEXT NOT NULL DEFAULT 'UNKNOWN'",
                )
                db.execSQL("ALTER TABLE fvp_conditions ADD COLUMN addedLoadMeasuredAt INTEGER")
                db.execSQL("ALTER TABLE fvp_attempts ADD COLUMN sourceRecordedAt INTEGER")
                db.execSQL("ALTER TABLE fvp_attempts ADD COLUMN sourceAthleteId INTEGER")
                db.execSQL("ALTER TABLE fvp_attempts ADD COLUMN acquiredAt INTEGER")
                db.execSQL("ALTER TABLE fvp_attempts ADD COLUMN reuseConfirmedAt INTEGER")
                db.execSQL("ALTER TABLE fvp_attempts ADD COLUMN reuseConfirmationVersion TEXT")
                db.execSQL("ALTER TABLE fvp_attempts ADD COLUMN takeoffPtsUs INTEGER")
                db.execSQL("ALTER TABLE fvp_attempts ADD COLUMN takeoffPreviousPtsUs INTEGER")
                db.execSQL("ALTER TABLE fvp_attempts ADD COLUMN takeoffNextPtsUs INTEGER")
                db.execSQL("ALTER TABLE fvp_attempts ADD COLUMN landingPtsUs INTEGER")
                db.execSQL("ALTER TABLE fvp_attempts ADD COLUMN landingPreviousPtsUs INTEGER")
                db.execSQL("ALTER TABLE fvp_attempts ADD COLUMN landingNextPtsUs INTEGER")
                db.execSQL(
                    "ALTER TABLE fvp_attempts ADD COLUMN timeMapping " +
                        "TEXT NOT NULL DEFAULT 'UNKNOWN'",
                )
                db.execSQL("ALTER TABLE fvp_attempts ADD COLUMN timeMappingEvidenceKey TEXT")
            }
        }

        /**
         * v12→v13 is strictly additive: the two angle-tool tables plus their indices.
         * No existing table, column, index or row is touched, and the new tables are created
         * empty, so legacy installs keep their measurements untouched.
         */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS angle_analyses (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        sessionKey TEXT NOT NULL,
                        athleteId INTEGER,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        revision INTEGER NOT NULL,
                        videoUri TEXT,
                        sourceIdentity TEXT,
                        sourceHash TEXT,
                        encodedWidth INTEGER NOT NULL,
                        encodedHeight INTEGER NOT NULL,
                        presentationWidth INTEGER NOT NULL,
                        presentationHeight INTEGER NOT NULL,
                        rotationDegrees INTEGER NOT NULL,
                        frameIndex INTEGER NOT NULL,
                        sourcePtsUs INTEGER NOT NULL,
                        geometryVersion INTEGER NOT NULL,
                        FOREIGN KEY (athleteId) REFERENCES athletes (id)
                            ON UPDATE NO ACTION ON DELETE NO ACTION
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_angle_analyses_sessionKey " +
                        "ON angle_analyses (sessionKey)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_angle_analyses_athleteId_createdAt_id " +
                        "ON angle_analyses (athleteId, createdAt, id)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_angle_analyses_createdAt_id " +
                        "ON angle_analyses (createdAt, id)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS angle_marks (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        analysisId INTEGER NOT NULL,
                        ordinal INTEGER NOT NULL,
                        name TEXT NOT NULL,
                        colorArgb INTEGER NOT NULL,
                        visible INTEGER NOT NULL,
                        pointAX REAL NOT NULL,
                        pointAY REAL NOT NULL,
                        pointBX REAL NOT NULL,
                        pointBY REAL NOT NULL,
                        pointCX REAL NOT NULL,
                        pointCY REAL NOT NULL,
                        FOREIGN KEY (analysisId) REFERENCES angle_analyses (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_angle_marks_analysisId " +
                        "ON angle_marks (analysisId)",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_angle_marks_analysisId_ordinal " +
                        "ON angle_marks (analysisId, ordinal)",
                )
            }
        }

        /**
         * v13→v14 es estrictamente aditiva: crea las tres tablas del agregado multi-fotograma y
         * sus índices, vacías, con FK en cascada raíz→fotograma→marca y FK del atleta NO_ACTION
         * igual que el agregado legacy. No altera `angle_analyses`/`angle_marks` ni ninguna otra
         * tabla: las filas, IDs, referencias y datos legacy siguen intactos y el nuevo agregado
         * puede tener IDs colisionantes porque vive en tablas e identidad de tipo distintas.
         *
         * Los escritores de este agregado **no** se conectan aquí: el backup actual (`replaceAll`)
         * ignora estas tablas y restaurar una copia antigua las vaciaría. Ver [AngleAnalysisV2Dao].
         */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS angle_analysis_v2_roots (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        analysisFormat TEXT NOT NULL,
                        sessionKey TEXT NOT NULL,
                        athleteId INTEGER,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        revision INTEGER NOT NULL,
                        FOREIGN KEY (athleteId) REFERENCES athletes (id)
                            ON UPDATE NO ACTION ON DELETE NO ACTION
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS " +
                        "index_angle_analysis_v2_roots_sessionKey " +
                        "ON angle_analysis_v2_roots (sessionKey)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS " +
                        "index_angle_analysis_v2_roots_athleteId_createdAt_id " +
                        "ON angle_analysis_v2_roots (athleteId, createdAt, id)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS " +
                        "index_angle_analysis_v2_roots_createdAt_id " +
                        "ON angle_analysis_v2_roots (createdAt, id)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS angle_analysis_v2_frames (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        rootId INTEGER NOT NULL,
                        ordinal INTEGER NOT NULL,
                        assignedFrameIndex INTEGER NOT NULL,
                        reportedFrameIndex INTEGER,
                        assignedPtsUs INTEGER NOT NULL,
                        reportedPtsUs INTEGER,
                        encodedWidth INTEGER NOT NULL,
                        encodedHeight INTEGER NOT NULL,
                        presentationWidth INTEGER NOT NULL,
                        presentationHeight INTEGER NOT NULL,
                        rotationDegrees INTEGER NOT NULL,
                        geometryVersion INTEGER NOT NULL,
                        imageKey TEXT NOT NULL,
                        imageWidth INTEGER NOT NULL,
                        imageHeight INTEGER NOT NULL,
                        imageByteCount INTEGER NOT NULL,
                        imageSha256 TEXT NOT NULL,
                        imageMimeType TEXT NOT NULL,
                        FOREIGN KEY (rootId) REFERENCES angle_analysis_v2_roots (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_angle_analysis_v2_frames_rootId " +
                        "ON angle_analysis_v2_frames (rootId)",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS " +
                        "index_angle_analysis_v2_frames_rootId_ordinal " +
                        "ON angle_analysis_v2_frames (rootId, ordinal)",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_angle_analysis_v2_frames_imageKey " +
                        "ON angle_analysis_v2_frames (imageKey)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS angle_analysis_v2_marks (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        frameId INTEGER NOT NULL,
                        ordinal INTEGER NOT NULL,
                        name TEXT NOT NULL,
                        colorArgb INTEGER NOT NULL,
                        visible INTEGER NOT NULL,
                        pointAX REAL NOT NULL,
                        pointAY REAL NOT NULL,
                        pointBX REAL NOT NULL,
                        pointBY REAL NOT NULL,
                        pointCX REAL NOT NULL,
                        pointCY REAL NOT NULL,
                        FOREIGN KEY (frameId) REFERENCES angle_analysis_v2_frames (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_angle_analysis_v2_marks_frameId " +
                        "ON angle_analysis_v2_marks (frameId)",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS " +
                        "index_angle_analysis_v2_marks_frameId_ordinal " +
                        "ON angle_analysis_v2_marks (frameId, ordinal)",
                )
            }
        }

        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE mobility_evaluations (id TEXT NOT NULL PRIMARY KEY, " +
                        "athleteId INTEGER NOT NULL, athleteCreatedAt INTEGER NOT NULL, payload TEXT NOT NULL, " +
                        "FOREIGN KEY(athleteId) REFERENCES athletes(id) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL("CREATE INDEX index_mobility_evaluations_athleteId ON mobility_evaluations(athleteId)")
                db.execSQL("CREATE TABLE mobility_import (id INTEGER NOT NULL PRIMARY KEY, complete INTEGER NOT NULL)")
            }
        }

        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Retirar 14 índices redundantes que ya quedan cubiertos por PK compuestas / índices únicos
                // o que pasan a ser sustituidos por índices compuestos más específicos.
                listOf(
                    "index_attempts_assessmentId",
                    "index_attempt_events_attemptId",
                    "index_attempt_metrics_attemptId",
                    "index_attempt_spatial_marks_attemptId",
                    "index_encoder_samples_sessionId",
                    "index_encoder_repetitions_sessionId",
                    "index_encoder_rep_metrics_repetitionId",
                    "index_angle_marks_analysisId",
                    "index_angle_analysis_v2_frames_rootId",
                    "index_angle_analysis_v2_marks_frameId",
                    "index_athlete_group_cross_ref_groupId",
                    "index_fvp_conditions_assessmentId",
                    "index_fvp_attempts_conditionId",
                    "index_mobility_evaluations_athleteId",
                ).forEach { indexName ->
                    db.execSQL("DROP INDEX IF EXISTS $indexName")
                }

                // 2. Columna normalizada indexada en athletes (elimina las 4 CTEs ath_norm en historial).
                db.execSQL("ALTER TABLE athletes ADD COLUMN normalizedDisplayName TEXT NOT NULL DEFAULT ''")
                db.query("SELECT id, displayName FROM athletes").use { cursor ->
                    val stmt = db.compileStatement("UPDATE athletes SET normalizedDisplayName = ? WHERE id = ?")
                    try {
                        while (cursor.moveToNext()) {
                            val id = cursor.getLong(0)
                            val normalized = cursor.getString(1).normalizeForSearch()
                            stmt.clearBindings()
                            stmt.bindString(1, normalized)
                            stmt.bindLong(2, id)
                            stmt.executeUpdateDelete()
                        }
                    } finally {
                        stmt.close()
                    }
                }

                // 3. Columna createdAt indexada en mobility_evaluations + backfill desde el JSON existente.
                db.execSQL("ALTER TABLE mobility_evaluations ADD COLUMN createdAt INTEGER NOT NULL DEFAULT 0")
                val migrationJson = Json { ignoreUnknownKeys = true }
                val createdAtRegex = Regex("\"createdAt\"\\s*:\\s*(-?\\d+)")
                db.query("SELECT id, payload FROM mobility_evaluations").use { cursor ->
                    val stmt = db.compileStatement("UPDATE mobility_evaluations SET createdAt = ? WHERE id = ?")
                    try {
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0)
                            val payload = cursor.getString(1)
                            val createdAt = runCatching {
                                migrationJson.decodeFromString(MobilityEvaluation.serializer(), payload).createdAt
                            }.getOrElse {
                                createdAtRegex.find(payload)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                            }
                            stmt.clearBindings()
                            stmt.bindLong(1, createdAt)
                            stmt.bindString(2, id)
                            stmt.executeUpdateDelete()
                        }
                    } finally {
                        stmt.close()
                    }
                }

                // 4. Crear los 11 índices compuestos y de búsqueda específicos.
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_assessments_athleteId_protocolId_dateTime_id " +
                        "ON assessments (athleteId, protocolId, dateTime, id)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_assessments_testingSessionId_athleteId " +
                        "ON assessments (testingSessionId, athleteId)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_attempts_videoUri ON attempts (videoUri)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_encoder_sessions_athleteId_exercise_loadKg_dateTime_id " +
                        "ON encoder_sessions (athleteId, exercise, loadKg, dateTime, id)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_encoder_sessions_testingSessionId_athleteId " +
                        "ON encoder_sessions (testingSessionId, athleteId)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_encoder_sessions_videoUri " +
                        "ON encoder_sessions (videoUri)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_angle_analyses_videoUri " +
                        "ON angle_analyses (videoUri)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_angle_analysis_v2_roots_analysisFormat_athleteId_createdAt_id " +
                        "ON angle_analysis_v2_roots (analysisFormat, athleteId, createdAt, id)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_angle_analysis_v2_roots_analysisFormat_createdAt_id " +
                        "ON angle_analysis_v2_roots (analysisFormat, createdAt, id)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_athletes_normalizedDisplayName " +
                        "ON athletes (normalizedDisplayName)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_mobility_evaluations_athleteId_athleteCreatedAt_createdAt " +
                        "ON mobility_evaluations (athleteId, athleteCreatedAt, createdAt)",
                )
                db.execSQL("ANALYZE")
            }
        }

        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS encoder_session_traces (
                        sessionId INTEGER NOT NULL PRIMARY KEY,
                        codec INTEGER NOT NULL,
                        sampleCount INTEGER NOT NULL,
                        payload BLOB NOT NULL,
                        FOREIGN KEY (sessionId) REFERENCES encoder_sessions (id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                val sessionIds = ArrayList<Long>()
                db.query("SELECT DISTINCT sessionId FROM encoder_samples ORDER BY sessionId").use { cursor ->
                    while (cursor.moveToNext()) {
                        sessionIds.add(cursor.getLong(0))
                    }
                }
                if (sessionIds.isNotEmpty()) {
                    val insertStmt = db.compileStatement(
                        "INSERT OR REPLACE INTO encoder_session_traces (sessionId, codec, sampleCount, payload) VALUES (?, ?, ?, ?)",
                    )
                    try {
                        for (sessionId in sessionIds) {
                            val samples = ArrayList<EncoderSampleEntity>()
                            db.query(
                                "SELECT sessionId, ordinal, frameIndex, sourcePtsUs, physicalTimeUs, " +
                                    "rawPixelX, rawPixelY, rawMetricX, rawMetricY, smoothedMetricX, smoothedMetricY, " +
                                    "velocityXMps, velocityYMps, confidence, trackingStatus, observationKind, " +
                                    "fitResidualM, gapBeforeUs " +
                                    "FROM encoder_samples WHERE sessionId = ? ORDER BY ordinal ASC",
                                arrayOf(sessionId.toString()),
                            ).use { c ->
                                while (c.moveToNext()) {
                                    samples.add(
                                        EncoderSampleEntity(
                                            sessionId = c.getLong(0),
                                            ordinal = c.getInt(1),
                                            frameIndex = c.getInt(2),
                                            sourcePtsUs = c.getLong(3),
                                            physicalTimeUs = if (c.isNull(4)) null else c.getLong(4),
                                            rawPixelX = if (c.isNull(5)) null else c.getDouble(5),
                                            rawPixelY = if (c.isNull(6)) null else c.getDouble(6),
                                            rawMetricX = if (c.isNull(7)) null else c.getDouble(7),
                                            rawMetricY = if (c.isNull(8)) null else c.getDouble(8),
                                            smoothedMetricX = if (c.isNull(9)) null else c.getDouble(9),
                                            smoothedMetricY = if (c.isNull(10)) null else c.getDouble(10),
                                            velocityXMps = if (c.isNull(11)) null else c.getDouble(11),
                                            velocityYMps = if (c.isNull(12)) null else c.getDouble(12),
                                            confidence = c.getDouble(13),
                                            trackingStatus = c.getString(14),
                                            observationKind = c.getString(15),
                                            fitResidualM = if (c.isNull(16)) null else c.getDouble(16),
                                            gapBeforeUs = if (c.isNull(17)) null else c.getLong(17),
                                        ),
                                    )
                                }
                            }
                            if (samples.isNotEmpty()) {
                                val trace = EncoderTraceCodec.encode(sessionId, samples)
                                insertStmt.clearBindings()
                                insertStmt.bindLong(1, trace.sessionId)
                                insertStmt.bindLong(2, trace.codec.toLong())
                                insertStmt.bindLong(3, trace.sampleCount.toLong())
                                insertStmt.bindBlob(4, trace.payload)
                                insertStmt.executeInsert()
                            }
                        }
                    } finally {
                        insertStmt.close()
                    }
                    db.execSQL("DELETE FROM encoder_samples")
                }
                db.execSQL("ANALYZE")
            }
        }

        @Volatile
        private var instance: JumpDatabase? = null

        fun get(context: Context): JumpDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    JumpDatabase::class.java,
                    "openjump.db",
                ).addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                    MIGRATION_9_10,
                    MIGRATION_10_11,
                    MIGRATION_11_12,
                    MIGRATION_12_13,
                    MIGRATION_13_14,
                    MIGRATION_14_15,
                    MIGRATION_15_16,
                    MIGRATION_16_17,
                )
                    .addCallback(ImportMobilityV1(context.noBackupFilesDir.resolve("mobility-evaluations-v1.json")))
                    .addCallback(PERFORMANCE_PRAGMA_CALLBACK)
                    .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                    .build()
                    .also { instance = it }
            }

        private val PERFORMANCE_PRAGMA_CALLBACK = object : RoomDatabase.Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
                db.query("PRAGMA synchronous = NORMAL").use { it.moveToFirst() }
                db.query("PRAGMA temp_store = MEMORY").use { it.moveToFirst() }
                db.query("PRAGMA busy_timeout = 5000").use { it.moveToFirst() }
            }
        }
    }
}

/** Mantenimiento fuera de transacción tras borrados masivos o restauraciones. */
internal object DatabaseMaintenance {
    fun compactAfterBulkMutation(db: SupportSQLiteDatabase) {
        if (db.inTransaction()) return
        val autoVacuumMode = db.query("PRAGMA auto_vacuum").use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
        if (autoVacuumMode != 2) {
            // 2 = INCREMENTAL; un único VACUUM lo activa permanentemente sin reescribir la BD en futuros borrados.
            db.execSQL("PRAGMA auto_vacuum = INCREMENTAL")
            db.execSQL("VACUUM")
        } else {
            val freelist = db.query("PRAGMA freelist_count").use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else 0
            }
            if (freelist > 32) {
                db.query("PRAGMA incremental_vacuum(128)").use { it.moveToFirst() }
            }
        }
        db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        db.query("PRAGMA optimize").use { it.moveToFirst() }
    }
}

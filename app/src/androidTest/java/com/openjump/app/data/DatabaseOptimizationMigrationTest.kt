package com.openjump.app.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.openjump.app.data.mobility.MobilityEvaluation
import com.openjump.app.data.mobility.MobilityOwner
import com.openjump.app.data.mobility.MobilityReading
import com.openjump.app.data.mobility.MobilityTest
import java.util.UUID
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DatabaseOptimizationMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val dbName = "db-opt-migration-${UUID.randomUUID()}"

    @get:Rule
    val helper = MigrationTestHelper(instrumentation, JumpDatabase::class.java)

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    @Test
    fun migration15To16PreservesDataBackfillsDerivedColumnsAndUpdatesIndices() {
        val eval = MobilityEvaluation(
            id = "mob-1",
            owner = MobilityOwner(7L, 100L),
            createdAt = 1_700_000_005_000L,
            readings = listOf(MobilityReading(MobilityTest.HIP_FLEXION, left = 110.0, right = 112.0)),
        )
        val evalPayload = Json { encodeDefaults = true }.encodeToString(MobilityEvaluation.serializer(), eval)

        helper.createDatabase(dbName, 15).use { db ->
            db.execSQL(
                "INSERT INTO athletes(id, displayName, createdAt, updatedAt) " +
                    "VALUES (7, 'José Ángel', 100, 100)",
            )
            db.execSQL(
                "INSERT INTO mobility_evaluations(id, athleteId, athleteCreatedAt, payload) " +
                    "VALUES (?, 7, 100, ?)",
                arrayOf<Any>(eval.id, evalPayload),
            )
            db.execSQL(
                "INSERT INTO assessments(id, sessionKey, athleteId, protocolId, dateTime, primaryMetricKey, primaryMetricValue, primaryMetricUnit) " +
                    "VALUES (11, 'jump-k1', 7, 'CMJ', 5000, 'HEIGHT_CM', 34.5, 'CENTIMETER')",
            )
            db.execSQL(
                "INSERT INTO attempts(id, assessmentId, ordinal, side, source, videoUri, detectedFps) " +
                    "VALUES (21, 11, 0, NULL, 'IMPORTED', 'content://video/jump', 120)",
            )
            db.execSQL(
                "INSERT INTO encoder_sessions(id, sessionKey, athleteId, exercise, loadKg, dateTime, source, videoUri, " +
                    "calibrationFrameIndex, calibrationAX, calibrationAY, calibrationBX, calibrationBY, referenceLengthM, metersPerPixel, " +
                    "analysisVersion, timingMode, slowMotionFactor, minimumVelocityMps, noiseMultiplier, exitRatio, minimumDirectionHoldUs, " +
                    "stationaryDurationUs, pauseDurationUs, minimumPhaseDurationUs, minimumPhaseDisplacementM, romOutlierFraction, " +
                    "minimumMedianConfidence, maximumUncertainFraction, smoothingWindowSamples, totalRepetitions, validRepetitions) " +
                    "VALUES (31, 'enc-k1', 7, 'SQUAT', 60.0, 6000, 'IMPORTED', 'content://video/enc', " +
                    "0, 0.0, 0.0, 1.0, 1.0, 1.0, 1.0, 1, 'REAL_TIME', 1.0, 0.04, 4.0, 0.5, 50000, 300000, 150000, 150000, 0.02, 0.2, 0.5, 0.15, 5, 1, 1)",
            )
            db.execSQL(
                "INSERT INTO encoder_samples(sessionId, ordinal, frameIndex, sourcePtsUs, confidence, trackingStatus, observationKind) " +
                    "VALUES (31, 0, 10, 100000, 0.99, 'TRACKED', 'OBSERVED')",
            )
            db.execSQL(
                "INSERT INTO angle_analysis_v2_roots(id, analysisFormat, sessionKey, athleteId, createdAt, updatedAt, revision) " +
                    "VALUES (41, 'ANGLE_MULTI_FRAME_V1', 'v2-k1', 7, 7000, 7000, 0)",
            )
        }

        val migrated = helper.runMigrationsAndValidate(dbName, 16, true, JumpDatabase.MIGRATION_15_16)
        migrated.use { db ->
            db.query("PRAGMA user_version").use {
                assertTrue(it.moveToFirst())
                assertEquals(16, it.getInt(0))
            }
            db.query("SELECT displayName, normalizedDisplayName FROM athletes WHERE id = 7").use {
                assertTrue(it.moveToFirst())
                assertEquals("José Ángel", it.getString(0))
                assertEquals("jose angel", it.getString(1))
            }
            db.query("SELECT createdAt, payload FROM mobility_evaluations WHERE id = 'mob-1'").use {
                assertTrue(it.moveToFirst())
                assertEquals(1_700_000_005_000L, it.getLong(0))
                assertEquals(evalPayload, it.getString(1))
            }
            db.query("SELECT COUNT(*) FROM encoder_samples WHERE sessionId = 31").use {
                assertTrue(it.moveToFirst())
                assertEquals(1, it.getInt(0))
            }

            val indexNames = hashSetOf<String>()
            db.query("SELECT name FROM sqlite_master WHERE type = 'index'").use { cursor ->
                while (cursor.moveToNext()) {
                    indexNames += cursor.getString(0)
                }
            }
            val dropped = listOf(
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
            )
            dropped.forEach { name -> assertFalse("Redundant index should be dropped: $name", name in indexNames) }

            val created = listOf(
                "index_assessments_athleteId_protocolId_dateTime_id",
                "index_assessments_testingSessionId_athleteId",
                "index_attempts_videoUri",
                "index_encoder_sessions_athleteId_exercise_loadKg_dateTime_id",
                "index_encoder_sessions_testingSessionId_athleteId",
                "index_encoder_sessions_videoUri",
                "index_angle_analyses_videoUri",
                "index_angle_analysis_v2_roots_analysisFormat_athleteId_createdAt_id",
                "index_angle_analysis_v2_roots_analysisFormat_createdAt_id",
                "index_athletes_normalizedDisplayName",
                "index_mobility_evaluations_athleteId_athleteCreatedAt_createdAt",
            )
            created.forEach { name -> assertTrue("Optimized index missing: $name", name in indexNames) }
        }
    }

    @Test
    fun migration16To17CompressesEncoderSamplesLosslesslyIntoTraces() {
        helper.createDatabase(dbName, 16).use { db ->
            db.execSQL(
                "INSERT INTO athletes(id, displayName, createdAt, updatedAt, normalizedDisplayName) " +
                    "VALUES (7, 'José Ángel', 100, 100, 'jose angel')",
            )
            db.execSQL(
                "INSERT INTO encoder_sessions(id, sessionKey, athleteId, exercise, loadKg, dateTime, source, videoUri, " +
                    "calibrationFrameIndex, calibrationAX, calibrationAY, calibrationBX, calibrationBY, referenceLengthM, metersPerPixel, " +
                    "analysisVersion, timingMode, slowMotionFactor, minimumVelocityMps, noiseMultiplier, exitRatio, minimumDirectionHoldUs, " +
                    "stationaryDurationUs, pauseDurationUs, minimumPhaseDurationUs, minimumPhaseDisplacementM, romOutlierFraction, " +
                    "minimumMedianConfidence, maximumUncertainFraction, smoothingWindowSamples, totalRepetitions, validRepetitions) " +
                    "VALUES (31, 'enc-k1', 7, 'SQUAT', 60.0, 6000, 'IMPORTED', 'content://video/enc', " +
                    "0, 0.0, 0.0, 1.0, 1.0, 1.0, 1.0, 1, 'REAL_TIME', 1.0, 0.04, 4.0, 0.5, 50000, 300000, 150000, 150000, 0.02, 0.2, 0.5, 0.15, 5, 1, 1)",
            )
            db.execSQL(
                "INSERT INTO encoder_samples(sessionId, ordinal, frameIndex, sourcePtsUs, physicalTimeUs, rawPixelX, rawPixelY, " +
                    "rawMetricX, rawMetricY, smoothedMetricX, smoothedMetricY, velocityXMps, velocityYMps, confidence, trackingStatus, " +
                    "observationKind, fitResidualM, gapBeforeUs) " +
                    "VALUES (31, 0, 10, 100000, 100000, 120.5, 340.25, 0.12, 0.34, 0.11, 0.35, 0.05, 0.85, 0.99, 'TRACKED', 'OBSERVED', 0.002, NULL)",
            )
            db.execSQL(
                "INSERT INTO encoder_samples(sessionId, ordinal, frameIndex, sourcePtsUs, physicalTimeUs, rawPixelX, rawPixelY, " +
                    "rawMetricX, rawMetricY, smoothedMetricX, smoothedMetricY, velocityXMps, velocityYMps, confidence, trackingStatus, " +
                    "observationKind, fitResidualM, gapBeforeUs) " +
                    "VALUES (31, 1, 11, 104167, 104167, NULL, NULL, NULL, NULL, 0.12, 0.38, 0.04, 0.91, 0.0, 'LOST', 'GAP', NULL, 4167)",
            )
        }

        val migrated = helper.runMigrationsAndValidate(dbName, 17, true, JumpDatabase.MIGRATION_16_17)
        migrated.use { db ->
            db.query("PRAGMA user_version").use {
                assertTrue(it.moveToFirst())
                assertEquals(17, it.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM encoder_samples").use {
                assertTrue(it.moveToFirst())
                assertEquals(0, it.getInt(0))
            }
            db.query("SELECT sessionId, codec, sampleCount, payload FROM encoder_session_traces WHERE sessionId = 31").use {
                assertTrue(it.moveToFirst())
                val trace = EncoderSessionTraceEntity(
                    sessionId = it.getLong(0),
                    codec = it.getInt(1),
                    sampleCount = it.getInt(2),
                    payload = it.getBlob(3),
                )
                assertEquals(2, trace.sampleCount)
                val decoded = EncoderTraceCodec.decode(trace)
                assertEquals(2, decoded.size)
                assertEquals(120.5, decoded[0].rawPixelX!!, 0.0)
                assertEquals(0.85, decoded[0].velocityYMps!!, 0.0)
                assertEquals("TRACKED", decoded[0].trackingStatus)
                assertEquals(null, decoded[1].rawPixelX)
                assertEquals(4167L, decoded[1].gapBeforeUs)
                assertEquals("GAP", decoded[1].observationKind)
            }
        }
    }
}

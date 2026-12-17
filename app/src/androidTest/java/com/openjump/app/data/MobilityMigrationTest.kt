package com.openjump.app.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.openjump.app.data.backup.ManualBackupCodec
import com.openjump.app.data.backup.MediaBackupManifestCodec
import com.openjump.app.data.mobility.ImportMobilityV1
import com.openjump.app.data.mobility.MobilityEvaluation
import com.openjump.app.data.mobility.MobilityEvaluationStore
import com.openjump.app.data.mobility.MobilityOwner
import com.openjump.app.data.mobility.MobilityReading
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.data.mobility.saveAngleMobility
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MobilityMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val name = "mobility-test-${UUID.randomUUID()}"
    private val file = context.cacheDir.resolve("$name.json")
    private val evaluation = MobilityEvaluation(
        UUID.randomUUID().toString(), MobilityOwner(7, 100), 200,
        listOf(MobilityReading(MobilityTest.ANKLE_LUNGE, left = 0.0)), "Antes de calentar",
    )

    @get:Rule val helper = MigrationTestHelper(instrumentation, JumpDatabase::class.java)

    @Before fun seed() {
        helper.createDatabase(name, 14).use {
            it.execSQL("INSERT INTO athletes(id, displayName, createdAt, updatedAt) VALUES (7, 'Ana', 100, 100)")
        }
    }

    private fun open() = Room.databaseBuilder(context, JumpDatabase::class.java, name)
        .addMigrations(JumpDatabase.MIGRATION_14_15, JumpDatabase.MIGRATION_15_16, JumpDatabase.MIGRATION_16_17)
        .addCallback(ImportMobilityV1(file))
        .build()

    private suspend fun withDatabase(block: suspend (JumpDatabase) -> Unit) {
        val db = open()
        try {
            block(db)
        } finally {
            db.close()
        }
    }

    @After fun cleanup() {
        context.deleteDatabase(name)
        file.delete()
    }

    @Test fun angleRetryRequiresTheOriginalSessionAndWritesOnlyOneEvaluation() = runBlocking {
        withDatabase { db ->
            val session = UUID.randomUUID().toString()
            val rootId = db.angleAnalysisV2Dao().insertRoot(
                AngleAnalysisV2RootEntity(
                    sessionKey = "$session#multi-frame-2", athleteId = 7, createdAt = 300, updatedAt = 300,
                ),
            )
            val reading = MobilityReading(MobilityTest.SHOULDER_FLEXION, right = 140.0)
            val owner = MobilityOwner(7, 100)
            val sql = db.openHelper.writableDatabase
            sql.execSQL("UPDATE athletes SET archivedAt = 200 WHERE id = 7")
            assertTrue(runCatching { db.saveAngleMobility(rootId, 7, session, reading) }.isFailure)
            sql.execSQL("UPDATE athletes SET archivedAt = NULL WHERE id = 7")
            assertTrue(runCatching { db.saveAngleMobility(rootId, 7, "another-session", reading) }.isFailure)
            assertTrue(db.mobilityDao().history(owner).isEmpty())
            repeat(2) { db.saveAngleMobility(rootId, 7, session, reading) }
            val saved = db.mobilityDao().history(owner).single()
            assertEquals(300L, saved.createdAt)
            assertEquals(listOf(reading), saved.readings)
            assertTrue(runCatching { db.saveAngleMobility(rootId, 7, session, reading.copy(right = 150.0)) }.isFailure)
            assertEquals(saved, db.mobilityDao().history(owner).single())
        }
    }

    @Test fun upgradeRestoreAndDelete() = runBlocking {
        val store = MobilityEvaluationStore(file)
        store.save(evaluation)
        store.save(evaluation.copy(id = UUID.randomUUID().toString(), owner = MobilityOwner(7, 99)))
        val oldFile = file.readBytes()
        withDatabase { db ->
            val backups = db.manualBackupDao()
            val document = ManualBackupCodec.decode(ManualBackupCodec.encode(backups.snapshot()))
            assertEquals(listOf(evaluation), document.tables.mobilityEvaluations)
            assertFalse(file.exists())
            val dao = db.mobilityDao()
            dao.save(evaluation)
            assertTrue(runCatching { dao.save(evaluation.copy(notes = "Conflict")) }.isFailure)
            assertFalse(dao.delete(MobilityOwner(7, 99), evaluation.id))
            val media = MediaBackupManifestCodec.decode(MediaBackupManifestCodec.encode(backups.snapshotWithAngleMedia()))
            val previous = document.copy(
                sourceRoomSchemaVersion = 14,
                tables = document.tables.copy(mobilityEvaluations = emptyList()),
            )
            backups.replaceAll(ManualBackupCodec.decode(ManualBackupCodec.encode(previous)))
            assertEquals(0, backups.mobilityCount())
            backups.replaceAllWithAngleMedia(media)
            assertEquals(listOf(evaluation), dao.history(evaluation.owner))
            assertTrue(dao.delete(evaluation.owner, evaluation.id))
            backups.replaceAll(document)
            assertEquals(listOf(evaluation), dao.history(evaluation.owner))
            db.openHelper.writableDatabase.execSQL("DELETE FROM athletes WHERE id = 7")
            assertEquals(0, backups.mobilityCount())
            assertTrue(runCatching { dao.save(evaluation) }.isFailure)
            backups.replaceAll(previous)
        }
        // Simulate process death after committing the import but before deleting the file.
        file.writeBytes(oldFile)
        withDatabase {
            assertEquals(0, it.manualBackupDao().mobilityCount())
            assertFalse(file.exists())
        }
    }

    @Test fun failedImportPreservesSourceAndRetriesWithoutPartialBackups() = runBlocking {
        file.writeText("{")
        withDatabase {
            assertTrue(it.mobilityDao().importPending())
            assertEquals(1, it.manualBackupDao().athleteCount())
            assertTrue(runCatching { it.manualBackupDao().snapshot() }.isFailure)
            assertEquals("{", file.readText())
        }
        file.delete()
        MobilityEvaluationStore(file).save(evaluation)
        withDatabase {
            assertEquals(listOf(evaluation), it.mobilityDao().history(evaluation.owner))
            assertFalse(file.exists())
        }
    }
}

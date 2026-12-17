package com.openjump.app.data.angles

import com.openjump.app.data.AngleAnalysisV2Dao
import com.openjump.app.data.AngleAnalysisV2DeleteOutcome
import com.openjump.app.data.AngleAnalysisV2FrameEntity
import com.openjump.app.data.AngleAnalysisV2MarkEntity
import com.openjump.app.data.AngleAnalysisV2RootEntity
import com.openjump.app.data.AngleAnalysisV2RootFrameCount
import com.openjump.app.data.AngleAnalysisV2RootMarkRow
import com.openjump.app.data.AngleAnalysisV2StoredAggregate
import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AngleV2OrphanImageReclaimerTest {

    @get:Rule
    val folder = TemporaryFolder()

    private class ReferencedKeysDao(
        private val referencedKeys: List<String>,
    ) : AngleAnalysisV2Dao {
        override suspend fun allReferencedImageKeys(): List<String> = referencedKeys
        override suspend fun rootById(rootId: Long): AngleAnalysisV2RootEntity? = null
        override suspend fun rootBySessionKey(sessionKey: String): AngleAnalysisV2RootEntity? = null
        override suspend fun recentRootsForAthlete(athleteId: Long, analysisFormat: String, limit: Int): List<AngleAnalysisV2RootEntity> = emptyList()
        override suspend fun framesForRoot(rootId: Long): List<AngleAnalysisV2FrameEntity> = emptyList()
        override suspend fun frameById(rootId: Long, frameId: Long): AngleAnalysisV2FrameEntity? = null
        override suspend fun marksForFrame(frameId: Long): List<AngleAnalysisV2MarkEntity> = emptyList()
        override suspend fun marksForRoot(rootId: Long): List<AngleAnalysisV2MarkEntity> = emptyList()
        override suspend fun markRowsForRoots(rootIds: List<Long>): List<AngleAnalysisV2RootMarkRow> = emptyList()
        override suspend fun frameCount(rootId: Long): Int = 0
        override suspend fun frameCountsForRoots(rootIds: List<Long>): List<AngleAnalysisV2RootFrameCount> = emptyList()
        override suspend fun frameImageReferenceCount(imageKey: String): Int = 0
        override suspend fun insertRoot(root: AngleAnalysisV2RootEntity): Long = 0L
        override suspend fun insertFrame(frame: AngleAnalysisV2FrameEntity): Long = 0L
        override suspend fun insertMarks(marks: List<AngleAnalysisV2MarkEntity>) = Unit
        override suspend fun deleteRootRow(rootId: Long): Int = 0
        override suspend fun deleteConfirmedAggregate(proof: AngleAnalysisV2StoredAggregate): AngleAnalysisV2DeleteOutcome =
            error("unused")
    }

    @Test
    fun `reclama huerfanos canonicos y preserva claves referenciadas y ficheros ajenos`() = runBlocking {
        val root = folder.newFolder("gc")
        val keys = listOf(
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
        )
        var next = 0
        val store = PrivateAngleImageStore(
            rootDirectory = root,
            generateKey = { keys[next++] },
            fileIo = NioAngleImageFileIo(),
        )
        val bytes = ByteArray(1024) { it.toByte() }
        assertTrue(store.write(ByteArrayInputStream(bytes), expectedByteCount = bytes.size.toLong()) is AngleImageWriteResult.Stored)
        assertTrue(store.write(ByteArrayInputStream(bytes), expectedByteCount = bytes.size.toLong()) is AngleImageWriteResult.Stored)

        val imagesDir = File(root, PrivateAngleImageStore.IMAGE_DIRECTORY_NAME)
        val alienDir = File(imagesDir, "not-a-canonical-key").apply { mkdirs() }
        val alienFile = File(alienDir, "keep.txt").apply { writeText("keep") }

        // Only key[0] is still referenced in Room; key[1] is orphaned.
        val reclaimer = AngleV2OrphanImageReclaimer(
            dao = ReferencedKeysDao(listOf(keys[0])),
            imageStore = store,
        )
        val reclaimed = reclaimer.reclaimOrphans()

        assertEquals(1, reclaimed)
        assertTrue(File(File(imagesDir, keys[0]), AngleImageFileIo.FINAL_FILE_NAME).isFile)
        assertFalse(File(imagesDir, keys[1]).exists())
        assertTrue(alienFile.isFile)
    }
}

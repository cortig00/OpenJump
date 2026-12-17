package com.openjump.app.data.angles

import com.openjump.app.data.AngleAnalysisV2Dao
import com.openjump.app.data.AngleAnalysisV2DeleteOutcome
import com.openjump.app.data.AngleAnalysisV2FrameEntity
import com.openjump.app.data.AngleAnalysisV2MarkEntity
import com.openjump.app.data.AngleAnalysisV2OwnedImage
import com.openjump.app.data.AngleAnalysisV2RootEntity
import com.openjump.app.data.AngleAnalysisV2RootFrameCount
import com.openjump.app.data.AngleAnalysisV2RootMarkRow
import com.openjump.app.data.AngleAnalysisV2StoredAggregate
import com.openjump.app.data.AngleAnalysisV2StoredFrame

/**
 * Shared configurable fake [AngleAnalysisV2Dao] for JVM tests (delete coordination,
 * history lifecycle, and saved-detail cache). Does not simulate Room transactions.
 */
internal class FakeAngleAnalysisV2Dao(
    private val matchRootId: Boolean = false,
) : AngleAnalysisV2Dao {
    var aggregate: AngleAnalysisV2StoredAggregate? = null
    var aggregateReads: Int = 0
    var readFailure: RuntimeException? = null
    var deleteCalls: Int = 0
    var lastProof: AngleAnalysisV2StoredAggregate? = null
    var deleteAction: suspend () -> AngleAnalysisV2DeleteOutcome = {
        error("deleteConfirmedAggregate not scripted by test")
    }
    val referenceCounts = HashMap<String, Int>()
    val referenceFailures = HashMap<String, RuntimeException>()
    val referenceQueries = ArrayList<String>()

    override suspend fun aggregateByRootId(rootId: Long): AngleAnalysisV2StoredAggregate? {
        aggregateReads += 1
        readFailure?.let { throw it }
        return if (matchRootId) aggregate?.takeIf { it.root.id == rootId } else aggregate
    }

    override suspend fun deleteConfirmedAggregate(proof: AngleAnalysisV2StoredAggregate): AngleAnalysisV2DeleteOutcome {
        deleteCalls += 1
        lastProof = proof
        return deleteAction()
    }

    override suspend fun frameImageReferenceCount(imageKey: String): Int {
        referenceQueries += imageKey
        referenceFailures[imageKey]?.let { throw it }
        return referenceCounts[imageKey] ?: 0
    }

    override suspend fun rootById(rootId: Long): AngleAnalysisV2RootEntity? = null
    override suspend fun rootBySessionKey(sessionKey: String): AngleAnalysisV2RootEntity? = null
    override suspend fun recentRootsForAthlete(
        athleteId: Long,
        analysisFormat: String,
        limit: Int,
    ): List<AngleAnalysisV2RootEntity> = emptyList()
    override suspend fun framesForRoot(rootId: Long): List<AngleAnalysisV2FrameEntity> = emptyList()
    override suspend fun frameById(rootId: Long, frameId: Long): AngleAnalysisV2FrameEntity? = null
    override suspend fun marksForFrame(frameId: Long): List<AngleAnalysisV2MarkEntity> = emptyList()
    override suspend fun marksForRoot(rootId: Long): List<AngleAnalysisV2MarkEntity> = emptyList()
    override suspend fun markRowsForRoots(rootIds: List<Long>): List<AngleAnalysisV2RootMarkRow> = emptyList()
    override suspend fun frameCount(rootId: Long): Int = 0
    override suspend fun frameCountsForRoots(rootIds: List<Long>): List<AngleAnalysisV2RootFrameCount> = emptyList()
    override suspend fun allReferencedImageKeys(): List<String> = emptyList()
    override suspend fun insertRoot(root: AngleAnalysisV2RootEntity): Long = 0L
    override suspend fun insertFrame(frame: AngleAnalysisV2FrameEntity): Long = 0L
    override suspend fun insertMarks(marks: List<AngleAnalysisV2MarkEntity>) = Unit
    override suspend fun deleteRootRow(rootId: Long): Int = 0
}

internal class FakeAngleImageReclaimer(
    defaultSha: String = ANGLE_V2_TEST_SHA_A,
) {
    val calls = ArrayList<Pair<String, AngleImageIntegrity>>()
    var action: suspend (String, AngleImageIntegrity) -> AngleImageReclaimResult = { key, _ ->
        AngleImageReclaimResult.Removed(
            image = StoredAngleImage(imageKey = key, byteCount = 600L, sha256Hex = defaultSha),
            directoryRetained = false,
            durability = AngleImageReclaimDurability(
                keyDirectory = AngleImageDirectorySync.SYNCED,
                imagesDirectory = AngleImageDirectorySync.SYNCED,
            ),
        )
    }

    suspend fun reclaim(imageKey: String, integrity: AngleImageIntegrity): AngleImageReclaimResult {
        calls += imageKey to integrity
        return action(imageKey, integrity)
    }
}

internal const val ANGLE_V2_TEST_ROOT_ID: Long = 7L
internal const val ANGLE_V2_TEST_SESSION_KEY: String = "session-angles-v2"
internal const val ANGLE_V2_TEST_KEY_A: String = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
internal const val ANGLE_V2_TEST_KEY_B: String = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
internal const val ANGLE_V2_TEST_SHA_A: String = "1111111111111111111111111111111111111111111111111111111111111111"
internal const val ANGLE_V2_TEST_SHA_B: String = "2222222222222222222222222222222222222222222222222222222222222222"

internal fun sampleAngleV2Aggregate(
    rootId: Long = ANGLE_V2_TEST_ROOT_ID,
    sessionKey: String = ANGLE_V2_TEST_SESSION_KEY,
    secondByteCount: Long = 700L,
    secondSha: String = ANGLE_V2_TEST_SHA_B,
): AngleAnalysisV2StoredAggregate = AngleAnalysisV2StoredAggregate(
    root = AngleAnalysisV2RootEntity(
        id = rootId,
        sessionKey = sessionKey,
        athleteId = 3L,
        createdAt = 1_000L,
        updatedAt = 2_000L,
    ),
    frames = listOf(
        sampleAngleV2StoredFrame(rootId, ordinal = 0, frameId = 101L, imageKey = ANGLE_V2_TEST_KEY_A, byteCount = 600L, sha = ANGLE_V2_TEST_SHA_A),
        sampleAngleV2StoredFrame(rootId, ordinal = 1, frameId = 102L, imageKey = ANGLE_V2_TEST_KEY_B, byteCount = secondByteCount, sha = secondSha),
    ),
)

internal fun sampleAngleV2StoredFrame(
    rootId: Long = ANGLE_V2_TEST_ROOT_ID,
    ordinal: Int,
    frameId: Long,
    imageKey: String,
    byteCount: Long = 600L,
    sha: String = ANGLE_V2_TEST_SHA_A,
): AngleAnalysisV2StoredFrame = AngleAnalysisV2StoredFrame(
    frame = AngleAnalysisV2FrameEntity(
        id = frameId,
        rootId = rootId,
        ordinal = ordinal,
        assignedFrameIndex = ordinal * 10,
        reportedFrameIndex = ordinal * 10,
        assignedPtsUs = ordinal * 33_333L,
        reportedPtsUs = ordinal * 33_333L,
        encodedWidth = 1_920,
        encodedHeight = 1_080,
        presentationWidth = 1_920,
        presentationHeight = 1_080,
        rotationDegrees = 0,
        geometryVersion = 1,
        imageKey = imageKey,
        imageWidth = 1_920,
        imageHeight = 1_080,
        imageByteCount = byteCount,
        imageSha256 = sha,
        imageMimeType = "image/png",
    ),
    marks = listOf(
        AngleAnalysisV2MarkEntity(
            id = frameId * 10,
            frameId = frameId,
            ordinal = 0,
            name = "cadera",
            colorArgb = 0xFF00FF00.toInt(),
            visible = true,
            pointAX = 1.0,
            pointAY = 2.0,
            pointBX = 3.0,
            pointBY = 4.0,
            pointCX = 5.0,
            pointCY = 6.0,
        ),
    ),
)

internal fun ownedImagesOf(stored: AngleAnalysisV2StoredAggregate): List<AngleAnalysisV2OwnedImage> =
    stored.frames.map { storedFrame ->
        val frame = storedFrame.frame
        AngleAnalysisV2OwnedImage(
            imageKey = frame.imageKey,
            imageWidth = frame.imageWidth,
            imageHeight = frame.imageHeight,
            imageByteCount = frame.imageByteCount,
            imageSha256 = frame.imageSha256,
            imageMimeType = frame.imageMimeType,
        )
    }

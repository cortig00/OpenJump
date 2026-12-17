package com.openjump.app.ui.history

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.openjump.app.data.AngleAnalysisV2RootEntity
import com.openjump.app.data.AthleteEntity
import com.openjump.app.data.AthleteHistoryCursor
import com.openjump.app.data.HistoryQuery
import com.openjump.app.data.JumpDatabase
import com.openjump.app.data.JumpRepository
import com.openjump.app.data.mobility.MobilityRegion
import com.openjump.app.data.mobility.MobilityEvaluation
import com.openjump.app.data.mobility.MobilityOwner
import com.openjump.app.data.mobility.MobilityReading
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.data.mobility.saveAngleMobility
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MobilityHistoryInstrumentedTest {
    @Test fun sameInstantKeepsIndependentMeasurementsAndPaginatesEachPairOnce() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, JumpDatabase::class.java).build()
        try {
            val reader = MobilityHistoryReader(db, JumpRepository(db.jumpDao()), context)
            val hip = MobilityReading(MobilityTest.HIP_FLEXION, left = 80.0)
            val ankle = MobilityReading(MobilityTest.ANKLE_LUNGE, right = 9.0)
            val battery = MobilityEvaluation(
                UUID.randomUUID().toString(), MobilityOwner(7, 100), 300, listOf(ankle, hip),
            )
            for (id in 7L..8L) {
                db.athleteDao().insert(AthleteEntity(id = id, displayName = "Ana $id", createdAt = 100))
            }
            db.mobilityDao().save(battery)
            db.mobilityDao().save(battery.copy(id = UUID.randomUUID().toString(), owner = MobilityOwner(8, 100)))
            val session = UUID.randomUUID().toString()
            val root = db.angleAnalysisV2Dao().insertRoot(
                AngleAnalysisV2RootEntity(sessionKey = "$session#multi-frame-2", athleteId = 7, createdAt = 300, updatedAt = 300),
            )
            db.saveAngleMobility(root, 7, session, hip)
            // More than one chunk of later readings must not hide a matching evaluation.
            repeat(65) {
                db.mobilityDao().save(battery.copy(
                    id = UUID.randomUUID().toString(), createdAt = 301L + it, readings = listOf(ankle),
                ))
            }
            val query = HistoryQuery(athleteId = 7, protocolOrExercise = hip.test.historyKey)
            val first = reader.page(query, null, 30)
            assertEquals(battery, first.standalone.single().evaluation)
            assertEquals(listOf(hip), first.videos.single().evaluation?.readings)
            val localized = context.getString(com.openjump.app.R.string.mobility_region_hip).uppercase()
            val search = HistoryQuery(athleteId = 7, search = localized, matchingSeries = reader.matchingSeries(localized))
            val manual = reader.page(search, null, 30, method = HistoryMethod.MANUAL)
            assertEquals(battery, manual.standalone.single().evaluation)
            assertTrue(manual.videos.isEmpty())
            val video = reader.page(search, null, 30, MobilityRegion.HIP, HistoryMethod.VIDEO)
            assertTrue(video.standalone.isEmpty())
            assertEquals(listOf(hip), video.videos.single().evaluation?.readings)
            assertTrue(reader.page(search, null, 30, MobilityRegion.ANKLE).videos.isEmpty())
            val second = reader.page(query, AthleteHistoryCursor(300, root, "ANGLE_V2"), 30)
            assertTrue(second.videos.isEmpty())
            assertEquals(battery, second.standalone.single().evaluation)
            val last = reader.page(query, AthleteHistoryCursor(300, 1, "MOBILITY"), 30)
            assertTrue(last.videos.isEmpty() && last.standalone.isEmpty())
        } finally {
            db.close()
        }
    }
}

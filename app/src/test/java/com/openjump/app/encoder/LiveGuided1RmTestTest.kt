package com.openjump.app.encoder

import com.openjump.app.data.AthleteEncoderRecord
import com.openjump.app.settings.MassUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class LiveGuided1RmTestTest {

    private val nowMs = 1_760_000_000_000L
    private val zone = ZoneOffset.UTC

    @Test
    fun guidedRampAdvancesFromEmptyToReadyProfileAcrossThreeLoads() {
        // Step 0: no sets today -> suggests light start
        val s0 = LiveGuided1RmEngine.evaluate(
            exercise = EncoderExercise.SQUAT,
            savedRecords = emptyList(),
            currentLoadKg = 60.0,
            massUnit = MassUnit.KILOGRAM,
            nowMs = nowMs,
            zoneId = zone,
        )
        assertEquals(Guided1RmStage.NEED_FIRST_LOAD, s0.stage)
        assertEquals(60.0, s0.suggestedNextLoadKg!!, 0.01)
        assertFalse(s0.meetsQualityCriteria)

        // Step 1: 1 light load logged today (60 kg @ 0.95 m/s) -> suggests stepping up cleanly
        val oneLoad = listOf(
            AthleteEncoderRecord(1L, EncoderExercise.SQUAT.name, 60.0, 0.95, nowMs - 120_000L),
        )
        val s1 = LiveGuided1RmEngine.evaluate(
            exercise = EncoderExercise.SQUAT,
            savedRecords = oneLoad,
            currentLoadKg = 60.0,
            massUnit = MassUnit.KILOGRAM,
            nowMs = nowMs,
            zoneId = zone,
        )
        assertEquals(Guided1RmStage.NEED_MORE_LOADS, s1.stage)
        assertTrue("Expected jump above 60 kg, got ${s1.suggestedNextLoadKg}", s1.suggestedNextLoadKg!! >= 75.0)
        assertFalse(s1.meetsQualityCriteria)

        // Step 2: 2 loads today (60 kg @ 0.95, 90 kg @ 0.72) -> has live profile, asks for 3rd load
        val twoLoads = oneLoad + AthleteEncoderRecord(2L, EncoderExercise.SQUAT.name, 90.0, 0.72, nowMs - 60_000L)
        val s2 = LiveGuided1RmEngine.evaluate(
            exercise = EncoderExercise.SQUAT,
            savedRecords = twoLoads,
            currentLoadKg = 90.0,
            massUnit = MassUnit.KILOGRAM,
            nowMs = nowMs,
            zoneId = zone,
        )
        assertEquals(Guided1RmStage.NEED_MORE_LOADS, s2.stage)
        assertNotNull(s2.profile)
        assertNotNull(s2.suggestedNextLoadKg)
        assertFalse(s2.meetsQualityCriteria)

        // Step 3: 3 clean loads today spanning 0.95 -> 0.50 m/s (R² ≈ 1.0) -> READY_PROFILE!
        val threeLoads = twoLoads + AthleteEncoderRecord(3L, EncoderExercise.SQUAT.name, 120.0, 0.50, nowMs - 10_000L)
        val s3 = LiveGuided1RmEngine.evaluate(
            exercise = EncoderExercise.SQUAT,
            savedRecords = threeLoads,
            currentLoadKg = 120.0,
            massUnit = MassUnit.KILOGRAM,
            nowMs = nowMs,
            zoneId = zone,
        )
        assertEquals(Guided1RmStage.READY_PROFILE, s3.stage)
        assertTrue(s3.meetsQualityCriteria)
        assertNull(s3.suggestedNextLoadKg)
        assertNotNull(s3.profile)
        assertTrue("Expected R² >= 0.98, was ${s3.profile!!.rSquared}", s3.profile!!.rSquared!! >= 0.98)
    }
}

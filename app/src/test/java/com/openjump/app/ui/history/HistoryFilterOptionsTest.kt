package com.openjump.app.ui.history

import com.openjump.app.data.mobility.MobilityRegion
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.protocol.ProtocolId
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HistoryFilterOptionsTest {
    @Test
    fun presetsIncludeTodayAndCrossYearBoundaries() {
        val today = LocalDate.of(2026, 1, 3)
        assertEquals(today, HistoryPeriod.TODAY.firstDay(today))
        assertEquals(LocalDate.of(2025, 12, 28), HistoryPeriod.WEEK.firstDay(today))
        assertEquals(LocalDate.of(2025, 12, 5), HistoryPeriod.MONTH_ROLLING.firstDay(today))
        assertEquals(LocalDate.of(2026, 1, 1), HistoryPeriod.THIS_MONTH.firstDay(today))
        assertEquals(HistoryPeriod.THIS_MONTH, historyPeriod(HistoryPeriod.YEAR.firstDay(today), today, today))
        val april = LocalDate.of(2026, 4, 17)
        HistoryPeriod.entries.forEach {
            assertEquals(it, historyPeriod(it.firstDay(april), april, april))
        }
        assertNull(historyPeriod(null, today, today))
        assertNull(historyPeriod(today.minusDays(6), today.minusDays(1), today))
    }

    @Test
    fun mobilityFiltersRespectTheirScopeAndCountEachIntervalOnce() {
        val ankle = HistoryFilters(
            family = HistoryFamily.ANGLE, protocolOrExercise = MobilityTest.ANKLE_LUNGE.historyKey,
            region = MobilityRegion.ANKLE, method = HistoryMethod.MANUAL, dateFrom = 100L, dateTo = 200L,
        )
        assertEquals(5, ankle.activeCount)
        assertEquals("", ankle.withRegion(MobilityRegion.HIP).protocolOrExercise)
        assertNull(ankle.withSeries(FREE_VIDEO).method)
        assertNull(ankle.withSeries(FREE_VIDEO).region)
        assertEquals(HistoryFilters(family = HistoryFamily.JUMP, dateFrom = 100L, dateTo = 200L),
            ankle.withFamily(HistoryFamily.JUMP))
        assertEquals(false, sameHistoryQuery(ankle, ankle.copy(method = HistoryMethod.VIDEO)))
    }

    @Test
    fun localDayIncludesLastMillisecondAcrossBothClockChanges() {
        val madrid = ZoneId.of("Europe/Madrid")
        for ((day, hours) in listOf(LocalDate.of(2026, 3, 29) to 23L, LocalDate.of(2026, 10, 25) to 25L)) {
            val end = endOfDay(day, madrid)
            assertEquals(hours * 3_600_000, end - startOfDay(day, madrid) + 1)
            assertEquals(day, epochDate(end, madrid))
            assertEquals(day.plusDays(1), epochDate(end + 1, madrid))
        }
    }

    @Test
    fun changingFamilyOrRemovingExerciseOnlyClearsDependentCriteria() {
        val common = HistoryFilters(search = "ana", athleteId = 4, groupId = 7, dateFrom = 100L, dateTo = 200L)
        val jump = common.copy(protocolOrExercise = ProtocolId.CMJ.storageKey, metricMin = 10.0, metricMax = 50.0)
        val encoder = common.copy(protocolOrExercise = EncoderExercise.BENCH_PRESS.name, metricMin = 0.3)
        assertEquals(jump, jump.withFamily(HistoryFamily.JUMP).withFamily(HistoryFamily.ALL))
        assertEquals(encoder, encoder.withFamily(HistoryFamily.ENCODER).withFamily(HistoryFamily.ALL))
        assertEquals(common, jump.withSeries(""))
        assertEquals(common.copy(family = HistoryFamily.ANGLE), jump.withFamily(HistoryFamily.ANGLE))
        assertEquals(common.copy(family = HistoryFamily.ENCODER), jump.withFamily(HistoryFamily.ENCODER))
        assertEquals(common.copy(family = HistoryFamily.JUMP), encoder.withFamily(HistoryFamily.JUMP))
    }
}

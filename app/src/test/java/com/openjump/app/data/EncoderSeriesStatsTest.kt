package com.openjump.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Independent checks for the in-memory Encoder aggregate used by Comparación. */
class EncoderSeriesStatsTest {

    private fun record(
        id: Long,
        load: Double,
        mcv: Double,
        date: Long,
        exercise: String = "SQUAT",
    ) = AthleteEncoderRecord(id, exercise, load, mcv, date)

    @Test
    fun eligibleSubsetIsTheAnchorClusterWithTheLowerBoundAndStrictTolerance() {
        val records = listOf(
            record(1, 60.0, 0.8, 100),
            record(2, 60.0000005, 1.0, 200),
            record(3, 59.999, 0.5, 300),
            record(4, 60.0001, 0.6, 400),
            record(5, 60.0, 2.0, 500, exercise = "BENCH_PRESS"),
            record(6, 100.0, 3.0, 600),
        )

        val stats = encoderSeriesStats(records, "SQUAT", 60.0)

        assertEquals("59.999 is below the anchor and 60.0001 is outside the tolerance", 2, stats.count)
        assertEquals(1.0, stats.best!!, 0.0)
        assertEquals(0.9, stats.average!!, 1e-15)
        assertEquals(1.0, stats.recent!!, 0.0)
        assertEquals(200L, stats.recentDateTime)
        assertEquals(2L, stats.recentId)
        assertEquals(15.713484026367722, stats.coefficientOfVariationPercent!!, 1e-9)
    }

    @Test
    fun requestingAnyRepresentationResolvesTheSameAnchorAndNumbers() {
        val records = listOf(
            record(1, 60.0, 0.8, 100),
            record(2, 60.0000005, 1.0, 200),
        )
        val canonical = encoderSeriesStats(records, "SQUAT", 60.0)
        val representation = encoderSeriesStats(records, "SQUAT", 60.0000004)
        assertEquals(60.0, encoderClusterAnchorLoad(records, "SQUAT", 60.0000004), 0.0)
        assertEquals(canonical, representation)
    }

    @Test
    fun latestDateThenSessionIdBreaksTies() {
        val records = listOf(
            record(7, 60.0, 0.7, 500),
            record(9, 60.0, 0.9, 500),
            record(8, 60.0, 0.8, 400),
        )
        val stats = encoderSeriesStats(records, "SQUAT", 60.0)
        assertEquals(3, stats.count)
        assertEquals(0.9, stats.recent!!, 0.0)
        assertEquals(500L, stats.recentDateTime)
        assertEquals(9L, stats.recentId)
    }

    @Test
    fun singleEligibleRowKeepsCountAndMeanWithoutACoefficient() {
        val stats = encoderSeriesStats(listOf(record(1, 60.0, 0.8, 100)), "SQUAT", 60.0)
        assertEquals(1, stats.count)
        assertEquals(0.8, stats.recent!!, 0.0)
        assertEquals(0.8, stats.best!!, 0.0)
        assertEquals(0.8, stats.average!!, 0.0)
        assertNull(stats.coefficientOfVariationPercent)
    }

    @Test
    fun zeroMeanKeepsCountAndBestButNoCoefficient() {
        val stats = encoderSeriesStats(
            listOf(record(1, 60.0, 0.0, 100), record(2, 60.0, 0.0, 200)),
            "SQUAT",
            60.0,
        )
        assertEquals(2, stats.count)
        assertEquals(0.0, stats.average!!, 0.0)
        assertNull(stats.coefficientOfVariationPercent)
    }

    @Test
    fun invalidRequestedLoadKeepsTheOriginalGuardAndMatchesTheSqlFilters() {
        val records = listOf(record(1, 60.0, 0.8, 100))
        val negative = encoderSeriesStats(records, "SQUAT", -1.0)
        assertEquals(-1.0, encoderClusterAnchorLoad(records, "SQUAT", -1.0), 0.0)
        assertEquals(0, negative.count)
        assertNull(negative.recent)
        assertNull(negative.average)
        assertNull(negative.coefficientOfVariationPercent)
        val notFinite = encoderSeriesStats(records, "SQUAT", Double.NaN)
        assertEquals(0, notFinite.count)
    }

    @Test
    fun exerciseAndToleranceBoundariesNeverBleedAcrossSeries() {
        val records = listOf(
            record(1, 60.0, 0.8, 100),
            record(2, 60.0, 1.2, 200, exercise = "squat"),
            record(3, 60.0 + 5e-7, 1.0, 300),
        )
        assertTrue(sameEncoderLoad(60.0 + 5e-7, 60.0))
        assertEquals(2, encoderSeriesStats(records, "SQUAT", 60.0).count)
        assertEquals(1, encoderSeriesStats(records, "squat", 60.0).count)
    }

    @Test
    fun absentClusterAnchorsAtTheRequestedLoadAndCountsNothing() {
        val stats = encoderSeriesStats(listOf(record(1, 60.0, 0.8, 100)), "SQUAT", 80.0)
        assertEquals(0, stats.count)
        assertNull(stats.best)
        assertNull(stats.coefficientOfVariationPercent)
    }
}

package com.openjump.app.ui.result

import com.openjump.app.data.AthleteEvolutionPoint
import com.openjump.app.protocol.MetricUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultBenchmarkTest {

    @Test
    fun `returns null when history is empty or contains no compatible positive units`() {
        assertNull(computeJumpResultBenchmark(40.0, MetricUnit.CENTIMETER, emptyList()))
        assertNull(
            computeJumpResultBenchmark(
                currentValue = 40.0,
                unit = MetricUnit.CENTIMETER,
                history = listOf(
                    point(id = 1L, value = 2.1, unit = MetricUnit.METER_PER_SECOND.storageKey),
                    point(id = 2L, value = 0.0, unit = MetricUnit.CENTIMETER.storageKey),
                    point(id = 3L, value = Double.NaN, unit = MetricUnit.CENTIMETER.storageKey),
                ),
            ),
        )
        assertNull(
            computeJumpResultBenchmark(
                currentValue = 0.0,
                unit = MetricUnit.CENTIMETER,
                history = listOf(point(id = 1L, value = 38.0, unit = MetricUnit.CENTIMETER.storageKey)),
            ),
        )
    }

    @Test
    fun `detects new personal record against previous best`() {
        val benchmark = computeJumpResultBenchmark(
            currentValue = 44.5,
            unit = MetricUnit.CENTIMETER,
            history = listOf(
                point(id = 1L, value = 40.0, unit = MetricUnit.CENTIMETER.storageKey),
                point(id = 2L, value = 42.0, unit = MetricUnit.CENTIMETER.storageKey),
                point(id = 3L, value = 41.0, unit = MetricUnit.CENTIMETER.storageKey),
            ),
        )

        assertNotNull(benchmark)
        benchmark!!
        assertTrue(benchmark.isNewRecord)
        assertEquals(42.0, benchmark.previousBestValue, 1e-6)
        assertEquals(41.0, benchmark.previousLastValue!!, 1e-6)
        assertEquals(2.5, benchmark.deltaFromBest, 1e-6)
        assertEquals(3.5, benchmark.deltaFromLast!!, 1e-6)
        assertEquals(106, benchmark.percentOfBest)
    }

    @Test
    fun `reports percentage of best and signed delta versus last when below record`() {
        val benchmark = computeJumpResultBenchmark(
            currentValue = 40.5,
            unit = MetricUnit.CENTIMETER,
            history = listOf(
                point(id = 1L, value = 45.0, unit = MetricUnit.CENTIMETER.storageKey),
                point(id = 2L, value = 39.0, unit = MetricUnit.CENTIMETER.storageKey),
            ),
        )

        assertNotNull(benchmark)
        benchmark!!
        assertFalse(benchmark.isNewRecord)
        assertEquals(45.0, benchmark.previousBestValue, 1e-6)
        assertEquals(39.0, benchmark.previousLastValue!!, 1e-6)
        assertEquals(-4.5, benchmark.deltaFromBest, 1e-6)
        assertEquals(1.5, benchmark.deltaFromLast!!, 1e-6)
        assertEquals(90, benchmark.percentOfBest)
    }

    @Test
    fun `matching existing best is not flagged as a new record and negative delta vs last is preserved`() {
        val benchmark = computeJumpResultBenchmark(
            currentValue = 42.0,
            unit = MetricUnit.CENTIMETER,
            history = listOf(
                point(id = 1L, value = 42.0, unit = MetricUnit.CENTIMETER.storageKey),
            ),
        )

        assertNotNull(benchmark)
        benchmark!!
        assertFalse(benchmark.isNewRecord)
        assertEquals(100, benchmark.percentOfBest)
        assertEquals(0.0, benchmark.deltaFromLast!!, 1e-6)

        val lowerThanLast = computeJumpResultBenchmark(
            currentValue = 1.80,
            unit = MetricUnit.METER_PER_SECOND,
            history = listOf(
                point(id = 1L, value = 2.00, unit = MetricUnit.METER_PER_SECOND.storageKey),
                point(id = 2L, value = 1.95, unit = MetricUnit.METER_PER_SECOND.storageKey),
            ),
        )

        assertNotNull(lowerThanLast)
        lowerThanLast!!
        assertFalse(lowerThanLast.isNewRecord)
        assertEquals(90, lowerThanLast.percentOfBest)
        assertEquals(-0.15, lowerThanLast.deltaFromLast!!, 1e-6)
    }

    private fun point(id: Long, value: Double, unit: String) = AthleteEvolutionPoint(
        id = id,
        dateTime = id * 1_000L,
        value = value,
        unit = unit,
        kind = "JUMP",
    )
}

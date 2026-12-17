package com.openjump.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** Independent, hand-derived and property checks for the shared SD/CV seam. */
class SeriesVariabilityTest {

    private fun assertPositiveZero(value: Double?) {
        assertEquals("expected +0.0", 0L, java.lang.Double.doubleToRawLongBits(value!!))
    }

    @Test
    fun twoValuesUseTheNMinusOneSampleDeviationAndItsCoefficient() {
        val variability = seriesVariability(listOf(1.0, 3.0))!!
        // mean 2, sample variance 2, SD sqrt(2), CV 100*sqrt(2)/2
        assertEquals(1.4142135623730951, variability.standardDeviation!!, 1e-15)
        assertEquals(70.71067811865476, variability.coefficientOfVariationPercent!!, 1e-13)
    }

    @Test
    fun handDerivedEightValueSeriesMatchesTheTextbookDefinition() {
        // mean 5, sum of squared deviations 32, sample variance 32/7
        val variability = seriesVariability(listOf(2.0, 4.0, 4.0, 4.0, 5.0, 5.0, 7.0, 9.0))!!
        assertEquals(2.1380899352993947, variability.standardDeviation!!, 1e-14)
        assertEquals(42.7617987059879, variability.coefficientOfVariationPercent!!, 1e-12)
    }

    @Test
    fun adjacentDoublesKeepTheTrueVarianceInsteadOfSqrtTwoInflation() {
        val low = 1.0
        val high = Math.nextUp(1.0)
        val expected = Math.abs(high - low) / kotlin.math.sqrt(2.0)
        val variability = seriesVariability(listOf(low, high))!!
        assertEquals(expected, variability.standardDeviation!!, expected * 1e-15)
        assertEquals(100.0 * expected, variability.coefficientOfVariationPercent!!, expected * 1e-13)
    }

    @Test
    fun nearlyEqualInputsKeepTheirExactSpread() {
        val step = Math.scalb(1.0, -52)
        val variability = seriesVariability(listOf(1.0, 1.0 + step, 1.0 + 2 * step))!!
        // deviations -step, 0, +step -> sample variance step^2 -> SD step
        assertEquals(step, variability.standardDeviation!!, step * 1e-15)
        assertEquals(100.0 * step / (1.0 + step), variability.coefficientOfVariationPercent!!, 1e-18)
    }

    @Test
    fun constantSeriesAreExactlyPositiveZeroInBothStatistics() {
        val positive = seriesVariability(listOf(2.5, 2.5, 2.5))!!
        assertPositiveZero(positive.standardDeviation)
        assertPositiveZero(positive.coefficientOfVariationPercent)
        val negative = seriesVariability(listOf(-2.5, -2.5))!!
        assertPositiveZero(negative.standardDeviation)
        assertNull("a non-positive mean has no coefficient", negative.coefficientOfVariationPercent)
        val zeros = seriesVariability(listOf(0.0, 0.0, -0.0))!!
        assertPositiveZero(zeros.standardDeviation)
        assertNull(zeros.coefficientOfVariationPercent)
    }

    @Test
    fun fewerThanTwoValuesOrNonFiniteInputFailsClosed() {
        assertNull(seriesVariability(emptyList()))
        assertNull(seriesVariability(listOf(3.0)))
        assertNull(seriesVariability(listOf(1.0, Double.NaN)))
        assertNull(seriesVariability(listOf(Double.POSITIVE_INFINITY, 2.0)))
        assertNull(seriesVariability(listOf(1.0, Double.NEGATIVE_INFINITY)))
    }

    @Test
    fun signedOrZeroMeanKeepsTheDeviationAndDropsOnlyTheCoefficient() {
        val zeroMean = seriesVariability(listOf(-1.0, 1.0))!!
        assertEquals(kotlin.math.sqrt(2.0), zeroMean.standardDeviation!!, 1e-15)
        assertNull(zeroMean.coefficientOfVariationPercent)
        val negative = seriesVariability(listOf(-2.0, -4.0))!!
        assertEquals(kotlin.math.sqrt(2.0), negative.standardDeviation!!, 1e-15)
        assertNull(negative.coefficientOfVariationPercent)
    }

    @Test
    fun cancellationResidualSurvivesInsideAValidCoefficient() {
        // (1 + -1 + 1e-20) / 3 = 3.33e-21 is the mean; SD ~ 1.0 and the CV is ~3e22 percent.
        val variability = seriesVariability(listOf(1.0, -1.0, 1e-20))!!
        assertEquals(1.0, variability.standardDeviation!!, 1e-12)
        val expected = 100.0 * 1.0 / (1e-20 / 3.0)
        assertEquals(expected, variability.coefficientOfVariationPercent!!, expected * 1e-12)
    }

    @Test
    fun hugeValuesKeepARepresentableCoefficientWhenTheRawDeviationOverflows() {
        // Mean Double.MAX_VALUE / 3; the raw SD is ~2.08e308 (not representable) but the CV is ~346%.
        val variability = seriesVariability(
            listOf(-Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE),
        )!!
        assertNull("raw SD overflows, so it is reported as unavailable", variability.standardDeviation)
        assertEquals(346.4101615137754, variability.coefficientOfVariationPercent!!, 1e-9)
    }

    @Test
    fun coefficientIsFormedInTheScaledDomainSoRawOverflowDoesNotHideIt() {
        val variability = seriesVariability(listOf(1e307, 2e307))!!
        val deviation = variability.standardDeviation!!
        assertEquals(7.071067811865475e306, deviation, 1e293)
        assertTrue("the raw 100*SD intermediate overflows", (100.0 * deviation).isInfinite())
        assertEquals(47.14045207910317, variability.coefficientOfVariationPercent!!, 1e-9)
    }

    @Test
    fun tinyValuesDoNotUnderflowTheirSquaredDeviations() {
        val variability = seriesVariability(listOf(1e-300, 3e-300))!!
        assertEquals(1.4142135623730951e-300, variability.standardDeviation!!, 1e-313)
        assertEquals(70.71067811865476, variability.coefficientOfVariationPercent!!, 1e-12)
    }

    @Test
    fun unrepresentableDeviationAndCoefficientFailClosed() {
        // Mean 0 leaves no CV, and the +-MAX sample SD is ~2.54e308, so nothing is representable.
        assertNull(seriesVariability(listOf(-Double.MAX_VALUE, Double.MAX_VALUE)))
    }

    @Test
    fun fixedSeedPropertiesHoldPositiveScaleInvarianceConstantsAndShortSeries() {
        val random = Random(20260109L)
        repeat(200) {
            val size = 2 + random.nextInt(24)
            val values = List(size) { 1.0 + random.nextDouble() * 100.0 }
            val reference = seriesVariability(values)!!
            val coefficient = reference.coefficientOfVariationPercent!!
            val referenceDeviation = reference.standardDeviation!!
            for (exponent in intArrayOf(-40, -1, 0, 1, 40)) {
                val scaledValues = values.map { Math.scalb(it, exponent) }
                val scaled = seriesVariability(scaledValues)!!
                val scaledDeviation = Math.scalb(referenceDeviation, exponent)
                assertEquals(
                    scaledDeviation,
                    scaled.standardDeviation!!,
                    Math.abs(scaledDeviation) * 1e-12,
                )
                assertEquals(
                    "CV must not depend on a representable positive scale",
                    coefficient,
                    scaled.coefficientOfVariationPercent!!,
                    0.0,
                )
            }
            val shuffled = values.toMutableList().also { java.util.Collections.shuffle(it, random) }
            assertEquals(
                coefficient,
                seriesVariability(shuffled)!!.coefficientOfVariationPercent!!,
                coefficient * 1e-10,
            )
        }
        repeat(50) {
            val constant = 0.5 + random.nextDouble() * 1e6
            val variability = seriesVariability(List(2 + random.nextInt(10)) { constant })!!
            assertPositiveZero(variability.standardDeviation)
            assertPositiveZero(variability.coefficientOfVariationPercent)
        }
        repeat(50) {
            val value = (random.nextDouble() - 0.5) * 1e6
            assertNull(seriesVariability(listOf(value)))
            assertNull(seriesVariability(emptyList()))
        }
    }
}

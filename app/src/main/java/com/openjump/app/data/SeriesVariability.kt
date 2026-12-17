package com.openjump.app.data

/**
 * Sample variability of a homogeneous, already eligible series.
 *
 * [standardDeviation] is the unbiased (n-1) sample standard deviation and is `null` only when it is
 * not representable; it is never negative or non-finite, and a constant series yields exactly `+0.0`.
 * [coefficientOfVariationPercent] is `100 * SD / mean` formed in the scaled domain, so it stays
 * available even when the raw SD is not representable; it is `null` only when the mean is not
 * strictly positive or when the ratio itself is not representable. Both statistics come from the
 * same canonical, unrounded inputs, never from display-rounded values.
 */
data class SeriesVariability(
    val standardDeviation: Double?,
    val coefficientOfVariationPercent: Double?,
)

/**
 * Computes the sample SD (n-1) and the coefficient of variation (CV, in percent) of [values].
 *
 * Fails closed with `null` when there are fewer than two values, when any input is not finite, when
 * the mean would not be representable or when neither statistic is representable. A valid constant
 * series keeps `+0.0` SD and `+0.0` CV, and a positive mean is required only for the CV, so the SD
 * can stay valid with no CV, and a representable CV survives even when the raw SD overflows.
 *
 * Numerics: values are scaled by an exact power of two so the largest magnitude sits in `[1, 2)`
 * (subnormal inputs are the only exception),
 * the mean is the Neumaier-compensated sum of the scaled values divided by `n`, and the squared
 * deviations never involve the raw magnitudes. That keeps nearly equal inputs, huge values whose
 * squared deviations would overflow and tiny values whose squared deviations would underflow inside
 * the representable range. The second pass uses the corrected two-pass form
 * `sum(d^2) - sum(d)^2 / n` (with `d` measured from the approximate scaled mean), so an approximate
 * mean that rounds to one end of a two-adjacent-value series still yields the true variance instead
 * of a value inflated by `sqrt(2)`. The CV is formed in the scaled domain, so an intermediate
 * `100 * SD` that would overflow the raw domain cannot hide a representable CV, and it survives a
 * canonical mean that would round down to zero.
 */
fun seriesVariability(values: List<Double>): SeriesVariability? {
    if (values.size < 2) return null
    var maxAbs = 0.0
    for (value in values) {
        if (!value.isFinite()) return null
        val magnitude = kotlin.math.abs(value)
        if (magnitude > maxAbs) maxAbs = magnitude
    }
    // Exact power-of-two scaling: scalb only touches the exponent, so relative structure survives.
    val scaleExponent = Math.getExponent(maxAbs)
    val scaled = DoubleArray(values.size) { Math.scalb(values[it], -scaleExponent) }
    // Constant series are exact by construction: the mean is the value itself and the SD is +0.0,
    // even though rounding of a compensated sum could otherwise leave a one-ulp residual.
    var constant = true
    for (index in 1 until scaled.size) {
        if (scaled[index] != scaled[0]) {
            constant = false
            break
        }
    }
    if (constant) {
        val mean = Math.scalb(scaled[0], scaleExponent)
        if (!mean.isFinite()) return null
        return SeriesVariability(0.0, if (mean > 0.0) 0.0 else null)
    }
    val meanScaled = compensatedSum(scaled) / values.size
    if (!meanScaled.isFinite()) return null
    var deviationSum = 0.0
    var deviationCompensation = 0.0
    var squaredSum = 0.0
    var squaredCompensation = 0.0
    for (value in scaled) {
        val deviation = value - meanScaled
        val nextDeviation = deviationSum + deviation
        deviationCompensation += if (kotlin.math.abs(deviationSum) >= kotlin.math.abs(deviation)) {
            (deviationSum - nextDeviation) + deviation
        } else {
            (deviation - nextDeviation) + deviationSum
        }
        deviationSum = nextDeviation
        val square = deviation * deviation
        val nextSquare = squaredSum + square
        squaredCompensation += if (kotlin.math.abs(squaredSum) >= kotlin.math.abs(square)) {
            (squaredSum - nextSquare) + square
        } else {
            (square - nextSquare) + squaredSum
        }
        squaredSum = nextSquare
    }
    val totalDeviations = deviationSum + deviationCompensation
    // Corrected two-pass variance: removes the error the approximate mean would otherwise add.
    val corrected = (squaredSum + squaredCompensation) - (totalDeviations * totalDeviations) / values.size
    val variance = if (corrected > 0.0) corrected / (values.size - 1) else 0.0
    val scaledDeviation = kotlin.math.sqrt(variance)
    if (!scaledDeviation.isFinite()) return null
    // A raw SD that overflows is reported as unavailable; the CV is still formed in scaled space.
    val standardDeviation = Math.scalb(scaledDeviation, scaleExponent).takeIf { it.isFinite() }
    val coefficient = if (meanScaled > 0.0) {
        (100.0 * (scaledDeviation / meanScaled)).takeIf { it.isFinite() && it >= 0.0 }
    } else {
        null
    }
    if (standardDeviation == null && coefficient == null) return null
    return SeriesVariability(standardDeviation, coefficient)
}

/** Neumaier-compensated sum: keeps the residual of cancellations such as `1.0 + (-1.0) + 1e-20`. */
private fun compensatedSum(values: DoubleArray): Double {
    var sum = 0.0
    var compensation = 0.0
    for (value in values) {
        val next = sum + value
        compensation += if (kotlin.math.abs(sum) >= kotlin.math.abs(value)) {
            (sum - next) + value
        } else {
            (value - next) + sum
        }
        sum = next
    }
    return sum + compensation
}

package com.openjump.app.encoder

import kotlin.math.abs
import kotlin.math.hypot

object LocalPolynomialKinematics {
    data class Observation(
        val timeUs: Long,
        val point: MetricPoint,
        val confidence: Double,
        val block: Int,
    )

    data class Estimate(
        val point: MetricPoint,
        val velocityX: Double,
        val velocityY: Double,
        val residualM: Double,
    )

    private class FitScratch(windowSize: Int) {
        val timeSeconds = DoubleArray(windowSize)
        val powers = DoubleArray(4)
        val normal = Array(4) { DoubleArray(4) }
        val rhsX = DoubleArray(4)
        val rhsY = DoubleArray(4)
        val augmented = Array(4) { DoubleArray(5) }
        val coeffX = DoubleArray(4)
        val coeffY = DoubleArray(4)
    }

    fun windowForFps(effectiveFps: Double?): Int = when {
        effectiveFps == null -> 0
        effectiveFps >= 180.0 -> 19
        effectiveFps >= 90.0 -> 11
        effectiveFps >= 45.0 -> 7
        else -> 5
    }

    fun estimateAll(observations: List<Observation>, windowSize: Int): List<Estimate?> {
        if (windowSize < 5 || windowSize % 2 == 0) return List(observations.size) { null }
        // Group once per call, keeping original indices ascending even for interleaved block IDs.
        val indicesByBlock = HashMap<Int, ArrayList<Int>>()
        val positionInBlock = IntArray(observations.size)
        for (index in observations.indices) {
            val observation = observations[index]
            val indices = indicesByBlock.getOrPut(observation.block) { ArrayList() }
            positionInBlock[index] = indices.size
            indices.add(index)
        }
        val scratch = FitScratch(minOf(windowSize, observations.size))
        val out = ArrayList<Estimate?>(observations.size)
        for (center in observations.indices) {
            val sameBlock = indicesByBlock.getValue(observations[center].block)
            val position = positionInBlock[center]
            var left = position - 1
            var right = position + 1
            val count = minOf(windowSize, sameBlock.size)
            // The nearest indices form a contiguous slice within this sorted block. On equal
            // distances choose the lower original index, matching the old stable distance sort.
            repeat(count - 1) {
                if (left >= 0 && (right == sameBlock.size ||
                        center - sameBlock[left] <= sameBlock[right] - center)) {
                    left -= 1
                } else {
                    right += 1
                }
            }
            // Already ascending: preserve the numerical accumulation order in estimate verbatim.
            out.add(estimate(observations, center, sameBlock, left + 1, right, scratch))
        }
        return out
    }

    private fun estimate(
        observations: List<Observation>,
        center: Int,
        sameBlock: ArrayList<Int>,
        fromInclusive: Int,
        toExclusive: Int,
        scratch: FitScratch,
    ): Estimate? {
        val count = toExclusive - fromInclusive
        if (count < 4) return null
        val centerTime = observations[center].timeUs
        val timeSeconds = scratch.timeSeconds
        var scale = 0.0
        for (i in 0 until count) {
            val dt = (observations[sameBlock[fromInclusive + i]].timeUs - centerTime) / 1_000_000.0
            timeSeconds[i] = dt
            val adt = abs(dt)
            if (adt > scale) scale = adt
        }
        if (!scale.isFinite() || scale <= 0.0) return null

        val normal = scratch.normal
        val rhsX = scratch.rhsX
        val rhsY = scratch.rhsY
        val powers = scratch.powers
        for (r in 0..3) {
            rhsX[r] = 0.0
            rhsY[r] = 0.0
            val row = normal[r]
            row[0] = 0.0; row[1] = 0.0; row[2] = 0.0; row[3] = 0.0
        }
        // Preserve exact IEEE-754 division and multiplication associativity bit-for-bit while
        // keeping zero per-sample heap allocations via scratch buffers.
        for (localIndex in 0 until count) {
            val observation = observations[sameBlock[fromInclusive + localIndex]]
            val z = timeSeconds[localIndex] / scale
            powers[0] = 1.0
            powers[1] = z
            powers[2] = z * z
            powers[3] = z * z * z
            val conf = observation.confidence.coerceIn(0.01, 1.0)
            val weight = conf * conf
            val px = observation.point.x
            val py = observation.point.y
            for (row in 0..3) {
                val wp = weight * powers[row]
                rhsX[row] += wp * px
                rhsY[row] += wp * py
                val normalRow = normal[row]
                normalRow[0] += wp * powers[0]
                normalRow[1] += wp * powers[1]
                normalRow[2] += wp * powers[2]
                normalRow[3] += wp * powers[3]
            }
        }
        if (!solveInto(normal, rhsX, scratch.augmented, scratch.coeffX)) return null
        if (!solveInto(normal, rhsY, scratch.augmented, scratch.coeffY)) return null
        val point = MetricPoint(scratch.coeffX[0], scratch.coeffY[0])
        val raw = observations[center].point
        return Estimate(
            point = point,
            velocityX = scratch.coeffX[1] / scale,
            velocityY = scratch.coeffY[1] / scale,
            residualM = hypot(point.x - raw.x, point.y - raw.y),
        )
    }

    private fun solveInto(
        matrix: Array<DoubleArray>,
        rhs: DoubleArray,
        augmented: Array<DoubleArray>,
        out: DoubleArray,
    ): Boolean {
        for (row in 0..3) {
            val dst = augmented[row]
            val src = matrix[row]
            dst[0] = src[0]
            dst[1] = src[1]
            dst[2] = src[2]
            dst[3] = src[3]
            dst[4] = rhs[row]
        }
        for (pivot in 0..3) {
            var best = pivot
            for (row in pivot + 1..3) {
                if (abs(augmented[row][pivot]) > abs(augmented[best][pivot])) best = row
            }
            if (abs(augmented[best][pivot]) < 1e-10) return false
            if (best != pivot) {
                val temporary = augmented[pivot]
                augmented[pivot] = augmented[best]
                augmented[best] = temporary
            }
            val divisor = augmented[pivot][pivot]
            val pivotRow = augmented[pivot]
            for (column in pivot..4) pivotRow[column] /= divisor
            for (row in 0..3) {
                if (row == pivot) continue
                val targetRow = augmented[row]
                val factor = targetRow[pivot]
                for (column in pivot..4) targetRow[column] -= factor * pivotRow[column]
            }
        }
        out[0] = augmented[0][4]
        out[1] = augmented[1][4]
        out[2] = augmented[2][4]
        out[3] = augmented[3][4]
        return true
    }
}

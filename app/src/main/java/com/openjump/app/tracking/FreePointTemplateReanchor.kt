package com.openjump.app.tracking

import boofcv.struct.image.GrayU8
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Lightweight zero-mean normalized cross-correlation (ZNCC) template re-anchor for universal
 * free-point tracking (pull-ups, bare barbells, belts, garment borders, anatomical landmarks).
 *
 * Unlike differential frame-to-frame KLT alone, ZNCC anchors the tracked center against the
 * reference appearance pattern around the user's seed point, eliminating cumulative drift on long
 * sets and locking cleanly onto 1D high-contrast edges (such as a dark-hoodie / light-shorts waist
 * border) via anisotropic curvature weighting: only axes with genuine template sharpness pull the
 * KLT prediction, so 1D edges lock vertically without sliding laterally.
 *
 * Completely inactive on flat/blank regions and complete occlusions (returns `null` so the
 * tracker reports LOST honestly without hallucinating).
 */
internal class FreePointTemplate(
    val halfSize: Int,
    val step: Int,
    val gridSide: Int,
    private val anchorZeroMean: FloatArray,
    private val anchorNorm: Double,
    val initialStdDev: Double,
) {
    internal data class Match(
        val refinedCenter: ImagePoint,
        val score: Double,
        val weightX: Double,
        val weightY: Double,
    ) {
        fun fuseWithPrediction(
            predictedCenter: ImagePoint,
            baseBlend: Double,
            maxStepPx: Double,
            frameWidth: Int,
            frameHeight: Int,
        ): ImagePoint {
            val scoreGain = ((score - 0.74) / 0.22).coerceIn(0.0, 1.0) * baseBlend
            val stepX = ((refinedCenter.x - predictedCenter.x) * scoreGain * weightX)
                .coerceIn(-maxStepPx, maxStepPx)
            val stepY = ((refinedCenter.y - predictedCenter.y) * scoreGain * weightY)
                .coerceIn(-maxStepPx, maxStepPx)
            return ImagePoint(
                x = (predictedCenter.x + stepX).coerceIn(0.0, (frameWidth - 1).toDouble()),
                y = (predictedCenter.y + stepY).coerceIn(0.0, (frameHeight - 1).toDouble()),
            )
        }
    }

    /**
     * Searches around [predictedCenter] within `±[searchRadiusPx]` for the highest ZNCC match
     * against the immutable initial anchor template. Using a single immutable anchor eliminates
     * both long-set cumulative template drift and dual-template switching jitter.
     */
    fun refineCenter(
        gray: GrayU8,
        predictedCenter: ImagePoint,
        searchRadiusPx: Int = 8,
        minScore: Double = 0.82,
    ): Match? {
        val baseX = predictedCenter.x.roundToInt()
        val baseY = predictedCenter.y.roundToInt()
        if (baseX - halfSize < 1 || baseX + halfSize >= gray.width - 1 ||
            baseY - halfSize < 1 || baseY + halfSize >= gray.height - 1
        ) {
            return null
        }
        return searchWithTemplate(
            gray = gray,
            baseX = baseX,
            baseY = baseY,
            searchRadiusPx = searchRadiusPx,
            minScore = minScore,
            templateZm = anchorZeroMean,
            templateNorm = anchorNorm,
        )
    }

    private fun searchWithTemplate(
        gray: GrayU8,
        baseX: Int,
        baseY: Int,
        searchRadiusPx: Int,
        minScore: Double,
        templateZm: FloatArray,
        templateNorm: Double,
    ): Match? {
        val minCx = halfSize + 2
        val maxCx = gray.width - 1 - halfSize - 2
        val minCy = halfSize + 2
        val maxCy = gray.height - 1 - halfSize - 2
        if (minCx > maxCx || minCy > maxCy) return null

        val xStart = (baseX - searchRadiusPx).coerceIn(minCx, maxCx)
        val xEnd = (baseX + searchRadiusPx).coerceIn(minCx, maxCx)
        val yStart = (baseY - searchRadiusPx).coerceIn(minCy, maxCy)
        val yEnd = (baseY + searchRadiusPx).coerceIn(minCy, maxCy)

        // Stage 1: coarse 2-px grid search
        var bestX = baseX.coerceIn(minCx, maxCx)
        var bestY = baseY.coerceIn(minCy, maxCy)
        var bestScore = scoreAt(gray, bestX, bestY, templateZm, templateNorm)
        var cy = yStart
        while (cy <= yEnd) {
            var cx = xStart
            while (cx <= xEnd) {
                val s = scoreAt(gray, cx, cy, templateZm, templateNorm)
                if (s > bestScore) {
                    bestScore = s
                    bestX = cx
                    bestY = cy
                }
                cx += 2
            }
            cy += 2
        }

        // Stage 2: fine 1-px refinement around coarse peak
        val fineX0 = (bestX - 2).coerceIn(minCx, maxCx)
        val fineX1 = (bestX + 2).coerceIn(minCx, maxCx)
        val fineY0 = (bestY - 2).coerceIn(minCy, maxCy)
        val fineY1 = (bestY + 2).coerceIn(minCy, maxCy)
        for (fy in fineY0..fineY1) {
            for (fx in fineX0..fineX1) {
                val s = scoreAt(gray, fx, fy, templateZm, templateNorm)
                if (s > bestScore) {
                    bestScore = s
                    bestX = fx
                    bestY = fy
                }
            }
        }

        if (!bestScore.isFinite() || bestScore < minScore) return null

        // Stage 3: anisotropic sharpness + parabolic sub-pixel refinement per axis
        val zL = scoreAt(gray, bestX - 1, bestY, templateZm, templateNorm)
        val zR = scoreAt(gray, bestX + 1, bestY, templateZm, templateNorm)
        val zL2 = scoreAt(gray, bestX - 2, bestY, templateZm, templateNorm)
        val zR2 = scoreAt(gray, bestX + 2, bestY, templateZm, templateNorm)

        val zU = scoreAt(gray, bestX, bestY - 1, templateZm, templateNorm)
        val zD = scoreAt(gray, bestX, bestY + 1, templateZm, templateNorm)
        val zU2 = scoreAt(gray, bestX, bestY - 2, templateZm, templateNorm)
        val zD2 = scoreAt(gray, bestX, bestY + 2, templateZm, templateNorm)

        val curvX1 = (bestScore - 0.5 * (zL + zR)).coerceAtLeast(0.0)
        val curvX2 = (bestScore - 0.5 * (zL2 + zR2)).coerceAtLeast(0.0)
        val sharpX = max(curvX1 * 3.5, curvX2)

        val curvY1 = (bestScore - 0.5 * (zU + zD)).coerceAtLeast(0.0)
        val curvY2 = (bestScore - 0.5 * (zU2 + zD2)).coerceAtLeast(0.0)
        val sharpY = max(curvY1 * 3.5, curvY2)

        val weightX = ((sharpX - MIN_AXIS_SHARPNESS) / FULL_AXIS_SHARPNESS).coerceIn(0.0, 1.0)
        val weightY = ((sharpY - MIN_AXIS_SHARPNESS) / FULL_AXIS_SHARPNESS).coerceIn(0.0, 1.0)
        if (max(weightX, weightY) < 0.20) return null

        val subX = parabolicOffset(zL, bestScore, zR)
        val subY = parabolicOffset(zU, bestScore, zD)
        return Match(
            refinedCenter = ImagePoint(bestX + subX, bestY + subY),
            score = bestScore,
            weightX = weightX,
            weightY = weightY,
        )
    }

    private fun scoreAt(
        gray: GrayU8,
        cx: Int,
        cy: Int,
        templateZm: FloatArray,
        templateNorm: Double,
    ): Double {
        val data = gray.data
        val stride = gray.stride
        val n = templateZm.size
        var sum = 0.0
        var sumSq = 0.0
        var dotTp = 0.0
        var idx = 0
        var dy = -halfSize
        while (dy <= halfSize) {
            val row = (cy + dy) * stride + cx
            var dx = -halfSize
            while (dx <= halfSize) {
                val p = (data[row + dx].toInt() and 0xFF).toDouble()
                sum += p
                sumSq += p * p
                dotTp += templateZm[idx] * p
                idx++
                dx += step
            }
            dy += step
        }
        val variance = (sumSq - (sum * sum) / n).coerceAtLeast(0.0)
        if (variance / n < MIN_PATCH_STDDEV * MIN_PATCH_STDDEV) return -1.0
        val denom = templateNorm * sqrt(variance)
        if (denom <= 1e-6) return -1.0
        // Since sum(templateZm) == 0, dot(templateZm, p - mean(p)) == dot(templateZm, p).
        return (dotTp / denom).coerceIn(-1.0, 1.0)
    }

    private fun parabolicOffset(left: Double, center: Double, right: Double): Double {
        if (center < left || center < right) return 0.0
        val denom = left - 2.0 * center + right
        if (abs(denom) < 1e-6) return 0.0
        return (0.5 * (left - right) / denom).coerceIn(-0.5, 0.5)
    }

    companion object {
        private const val DEFAULT_HALF_SIZE = 14
        private const val DEFAULT_STEP = 2
        private const val MIN_TEMPLATE_STDDEV = 8.0
        private const val MIN_PATCH_STDDEV = 6.0
        private const val MIN_AXIS_SHARPNESS = 0.015
        private const val FULL_AXIS_SHARPNESS = 0.080

        /**
         * Builds a ZNCC template centered at [seed] on [gray], or returns `null` when the patch is
         * too close to the image edge or too flat to carry meaningful appearance structure.
         */
        fun capture(
            gray: GrayU8,
            seed: ImagePoint,
            halfSize: Int = DEFAULT_HALF_SIZE,
            step: Int = DEFAULT_STEP,
        ): FreePointTemplate? {
            val cx = seed.x.roundToInt()
            val cy = seed.y.roundToInt()
            if (cx - halfSize < 2 || cx + halfSize >= gray.width - 2 ||
                cy - halfSize < 2 || cy + halfSize >= gray.height - 2
            ) {
                return null
            }
            val gridSide = (2 * halfSize) / step + 1
            val n = gridSide * gridSide
            val values = FloatArray(n)
            val data = gray.data
            val stride = gray.stride
            var sum = 0.0
            var idx = 0
            var dy = -halfSize
            while (dy <= halfSize) {
                val row = (cy + dy) * stride + cx
                var dx = -halfSize
                while (dx <= halfSize) {
                    val v = (data[row + dx].toInt() and 0xFF).toFloat()
                    values[idx++] = v
                    sum += v
                    dx += step
                }
                dy += step
            }
            val mean = (sum / n).toFloat()
            var normSq = 0.0
            for (i in 0 until n) {
                val zm = values[i] - mean
                values[i] = zm
                normSq += zm * zm
            }
            val norm = sqrt(normSq)
            val stdDev = norm / sqrt(n.toDouble())
            if (!stdDev.isFinite() || stdDev < MIN_TEMPLATE_STDDEV) return null
            return FreePointTemplate(
                halfSize = halfSize,
                step = step,
                gridSide = gridSide,
                anchorZeroMean = values,
                anchorNorm = norm,
                initialStdDev = stdDev,
            )
        }
    }
}

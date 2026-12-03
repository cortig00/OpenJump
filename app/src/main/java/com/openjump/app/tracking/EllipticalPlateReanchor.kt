package com.openjump.app.tracking

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Calibrated barbell plate ellipse geometry in tracking-frame pixel coordinates.
 * Used for elliptical interior feature masking, rotation-aware rigid KLT estimation, and
 * sub-pixel elliptical rim re-anchoring.
 */
data class PlateEllipseTarget(
    val semiMajorPx: Double,
    val semiMinorPx: Double,
    val angleRadians: Double = 0.0,
) {
    init {
        require(semiMajorPx.isFinite() && semiMajorPx > 0.0) { "semiMajorPx must be finite and positive." }
        require(semiMinorPx.isFinite() && semiMinorPx > 0.0) { "semiMinorPx must be finite and positive." }
        require(semiMinorPx <= semiMajorPx + 1e-6) { "semiMinorPx cannot exceed semiMajorPx." }
        require(angleRadians.isFinite()) { "angleRadians must be finite." }
    }

    val majorDiameterPx: Double get() = semiMajorPx * 2.0
    val minorDiameterPx: Double get() = semiMinorPx * 2.0
    val perspectiveRatio: Double get() = (semiMinorPx / semiMajorPx).coerceIn(0.0, 1.0)

    fun axisAlignedBoundingSize(): Pair<Double, Double> {
        val c = cos(angleRadians)
        val s = sin(angleRadians)
        return (2.0 * hypot(semiMajorPx * c, semiMinorPx * s)) to
            (2.0 * hypot(semiMajorPx * s, semiMinorPx * c))
    }

    fun normalizedDistance(point: ImagePoint, center: ImagePoint): Double {
        val dx = point.x - center.x
        val dy = point.y - center.y
        val c = cos(angleRadians)
        val s = sin(angleRadians)
        val u = dx * c + dy * s
        val v = -dx * s + dy * c
        return sqrt((u * u) / (semiMajorPx * semiMajorPx) + (v * v) / (semiMinorPx * semiMinorPx))
    }

    companion object {
        fun circular(diameterPx: Double): PlateEllipseTarget =
            PlateEllipseTarget(semiMajorPx = diameterPx / 2.0, semiMinorPx = diameterPx / 2.0, angleRadians = 0.0)
    }
}

/**
 * Learned elliptical rim signature of a barbell plate at initialization time.
 * Only created when the seed frame exhibits strong, polarity-consistent edges aligned with the
 * true outward normals of the calibrated ellipse; non-plate targets keep signature = null.
 */
internal data class EllipticalRimSignature(
    val semiMajorPx: Double,
    val semiMinorPx: Double,
    val angleRadians: Double,
    /** +1.0 when rim transitions dark-inside -> bright-outside; -1.0 when bright-inside -> dark-outside. */
    val expectedPolarity: Double,
    val baselineGradient: Double,
    /** Adaptive per-plate gradient floor lowered cleanly on low-light scenes while still rejecting blank frames. */
    val minGradientThreshold: Double = 12.0,
    /** Optional 12-sector learned polarity (+1.0 / -1.0) supporting split bright/dark gym backgrounds. */
    val sectorPolarities: List<Double>? = null,
) {
    val meanRadiusPx: Double get() = 0.5 * (semiMajorPx + semiMinorPx)
}

internal data class EllipticalReanchorEstimate(
    val center: ImagePoint,
    val correctionPx: Double,
    val supportFraction: Double,
    val coveredSectors: Int,
    val medianResidualPx: Double,
    /** 2x2 symmetric Gauss-Newton information matrix H from final IRLS inliers around predictedCenter. */
    val infoXX: Double,
    val infoXY: Double,
    val infoYY: Double,
    /** Right-hand side b = H * (center_rim - predictedCenter) for direct MAP covariance fusion. */
    val rhsX: Double,
    val rhsY: Double,
    /** Eigenvalue ratio λ_min / λ_max of H in [0, 1]; measures 2D geometric conditioning. */
    val conditioningRatio: Double,
) {
    /**
     * Anisotropic MAP fusion of KLT prediction [predictedCenter] (isotropic precision [kltPrecision])
     * with the rim observation (H, b):
     *     (kltPrecision * I + H) * Δ = b
     *
     * Directions strongly constrained by visible rim arcs (e.g., Y even when a vertical rack upright
     * occludes one side) snap tightly onto the sub-pixel rim, while occluded directions smoothly rely
     * on KLT without noise amplification or bias.
     */
    fun fuseWithPrediction(
        predictedCenter: ImagePoint,
        kltPrecision: Double,
        maxStepPx: Double,
        frameWidth: Int,
        frameHeight: Int,
    ): ImagePoint {
        val mXX = infoXX + kltPrecision
        val mXY = infoXY
        val mYY = infoYY + kltPrecision
        val det = mXX * mYY - mXY * mXY
        if (!det.isFinite() || det < 1e-9) return predictedCenter
        var dx = (mYY * rhsX - mXY * rhsY) / det
        var dy = (-mXY * rhsX + mXX * rhsY) / det
        if (!dx.isFinite() || !dy.isFinite()) return predictedCenter
        val step = hypot(dx, dy)
        if (step > maxStepPx && step > 1e-9) {
            val scale = maxStepPx / step
            dx *= scale
            dy *= scale
        }
        return ImagePoint(
            x = (predictedCenter.x + dx).coerceIn(0.0, frameWidth - 1.0),
            y = (predictedCenter.y + dy).coerceIn(0.0, frameHeight - 1.0),
        )
    }
}

/**
 * Fast, sub-pixel normal-aligned elliptical rim refiner.
 *
 * Generalizes circular rim re-anchoring to arbitrary oblique plate ellipses (a, b, φ). Samples 48
 * points along the ellipse perimeter, searches along each point's TRUE outward ellipse normal
 * R(φ)·normalize(b cos t, a sin t), and solves a 3-pass Huber/Tukey IRLS system for center shift
 * (dx, dy) while exporting the 2x2 information matrix H for occlusion-safe covariance fusion with KLT.
 */
internal object EllipticalPlateReanchor {

    private const val RAY_COUNT = 48
    private const val SECTOR_COUNT = 12
    private const val MIN_SEMI_MINOR_PX = 10.0
    private const val MIN_GRADIENT_STRENGTH = 12.0
    private const val LOW_LIGHT_MIN_GRADIENT = 5.0
    private const val MIN_RIM_LUMA_SPAN = 10.0
    private const val MIN_NORMAL_ALIGNMENT = 0.68
    private const val MIN_SEED_SUPPORT = 0.36
    private const val MIN_SEED_SECTORS = 5
    private const val MIN_TRACK_SUPPORT = 0.28
    private const val MIN_TRACK_SECTORS = 4

    private val cosTable = DoubleArray(RAY_COUNT) { i -> cos(2.0 * PI * i / RAY_COUNT) }
    private val sinTable = DoubleArray(RAY_COUNT) { i -> sin(2.0 * PI * i / RAY_COUNT) }

    fun learnSignature(
        frame: GrayFrame,
        seedCenter: ImagePoint,
        target: PlateEllipseTarget,
    ): EllipticalRimSignature? {
        val a = target.semiMajorPx
        val b = target.semiMinorPx
        if (!a.isFinite() || !b.isFinite() || b < MIN_SEMI_MINOR_PX || a < b) return null
        val phi = target.angleRadians
        val cosPhi = cos(phi)
        val sinPhi = sin(phi)
        val band = max(2.5, min(5.5, b * 0.10))

        // Estimate local rim luminance span first so dim plates lower the gradient floor safely
        // while flat/blank frames are rejected immediately.
        var minRimLuma = Double.POSITIVE_INFINITY
        var maxRimLuma = Double.NEGATIVE_INFINITY
        val probeOffset = max(2.5, min(5.0, b * 0.08))
        for (i in 0 until RAY_COUNT) {
            val cosT = cosTable[i]
            val sinT = sinTable[i]
            val px = seedCenter.x + (a * cosT) * cosPhi - (b * sinT) * sinPhi
            val py = seedCenter.y + (a * cosT) * sinPhi + (b * sinT) * cosPhi
            val nLocalX = b * cosT
            val nLocalY = a * sinT
            val nLen = hypot(nLocalX, nLocalY).coerceAtLeast(1e-9)
            val nx = (nLocalX / nLen) * cosPhi - (nLocalY / nLen) * sinPhi
            val ny = (nLocalX / nLen) * sinPhi + (nLocalY / nLen) * cosPhi
            sampleBilinear(frame, px - probeOffset * nx, py - probeOffset * ny)?.let { v ->
                if (v < minRimLuma) minRimLuma = v
                if (v > maxRimLuma) maxRimLuma = v
            }
            sampleBilinear(frame, px + probeOffset * nx, py + probeOffset * ny)?.let { v ->
                if (v < minRimLuma) minRimLuma = v
                if (v > maxRimLuma) maxRimLuma = v
            }
        }
        val rimSpan = if (minRimLuma.isFinite() && maxRimLuma.isFinite()) maxRimLuma - minRimLuma else 0.0
        if (rimSpan < MIN_RIM_LUMA_SPAN) return null
        val effectiveMinGrad = if (rimSpan >= 80.0) {
            MIN_GRADIENT_STRENGTH
        } else {
            (rimSpan * 0.14).coerceIn(LOW_LIGHT_MIN_GRADIENT, MIN_GRADIENT_STRENGTH)
        }

        var posSum = 0.0
        var negSum = 0.0
        val sectorPosCount = IntArray(SECTOR_COUNT)
        val sectorNegCount = IntArray(SECTOR_COUNT)
        val sectorPosSum = DoubleArray(SECTOR_COUNT)
        val sectorNegSum = DoubleArray(SECTOR_COUNT)

        for (i in 0 until RAY_COUNT) {
            val cosT = cosTable[i]
            val sinT = sinTable[i]
            val px = seedCenter.x + (a * cosT) * cosPhi - (b * sinT) * sinPhi
            val py = seedCenter.y + (a * cosT) * sinPhi + (b * sinT) * cosPhi
            val nLocalX = b * cosT
            val nLocalY = a * sinT
            val nLen = hypot(nLocalX, nLocalY).coerceAtLeast(1e-9)
            val nx = (nLocalX / nLen) * cosPhi - (nLocalY / nLen) * sinPhi
            val ny = (nLocalX / nLen) * sinPhi + (nLocalY / nLen) * cosPhi

            val best = bestNormalEdge(
                frame = frame,
                px = px,
                py = py,
                nx = nx,
                ny = ny,
                searchBand = band,
                requiredPolarity = 0.0,
                minGradThreshold = effectiveMinGrad,
            ) ?: continue
            val sector = (i * SECTOR_COUNT) / RAY_COUNT
            if (best.signedGradient > 0.0) {
                posSum += abs(best.signedGradient)
                sectorPosCount[sector]++
                sectorPosSum[sector] += abs(best.signedGradient)
            } else {
                negSum += abs(best.signedGradient)
                sectorNegCount[sector]++
                sectorNegSum[sector] += abs(best.signedGradient)
            }
        }

        val globalPolarity = if (posSum >= negSum) 1.0 else -1.0
        val learnedSectorPolarities = MutableList(SECTOR_COUNT) { globalPolarity }
        var hasMixedPolarity = false
        var coherentCount = 0
        var coherentGradSum = 0.0
        var coherentSectors = 0

        for (s in 0 until SECTOR_COUNT) {
            val pCount = sectorPosCount[s]
            val nCount = sectorNegCount[s]
            val pSum = sectorPosSum[s]
            val nSum = sectorNegSum[s]
            val pol = when {
                pCount >= 2 && pSum >= nSum * 1.5 -> 1.0
                nCount >= 2 && nSum >= pSum * 1.5 -> -1.0
                else -> globalPolarity
            }
            learnedSectorPolarities[s] = pol
            if (pol != globalPolarity) hasMixedPolarity = true
            val matchedCount = if (pol > 0.0) pCount else nCount
            val matchedSum = if (pol > 0.0) pSum else nSum
            if (matchedCount > 0) {
                coherentCount += matchedCount
                coherentGradSum += matchedSum
                coherentSectors++
            }
        }

        val coherentMeanGrad = if (coherentCount > 0) coherentGradSum / coherentCount else 0.0
        val support = coherentCount.toDouble() / RAY_COUNT

        if (support < MIN_SEED_SUPPORT || coherentSectors < MIN_SEED_SECTORS || coherentMeanGrad < effectiveMinGrad) {
            return null
        }

        val candidateSig = EllipticalRimSignature(
            semiMajorPx = a,
            semiMinorPx = b,
            angleRadians = phi,
            expectedPolarity = globalPolarity,
            baselineGradient = coherentMeanGrad,
            minGradientThreshold = effectiveMinGrad,
            sectorPolarities = if (hasMixedPolarity) learnedSectorPolarities else null,
        )
        val verify = refineCenter(
            frame = frame,
            predictedCenter = seedCenter,
            signature = candidateSig,
            maxCorrectionPx = max(4.5, b * 0.16),
            requireWellConditioned = false,
        ) ?: return null
        if (verify.correctionPx > max(4.0, b * 0.14)) return null
        return candidateSig
    }

    /**
     * Refines [predictedCenter] against the elliptical rim in [frame] with fixed axes and angle.
     * Returns null if the rim is occluded beyond minimum support, weak, or geometrically incoherent.
     */
    fun refineCenter(
        frame: GrayFrame,
        predictedCenter: ImagePoint,
        signature: EllipticalRimSignature,
        maxCorrectionPx: Double = max(6.5, signature.semiMajorPx * 0.26),
        searchBandOverride: Double? = null,
        minSupportOverride: Double = MIN_TRACK_SUPPORT,
        minSectorsOverride: Int = MIN_TRACK_SECTORS,
        requireWellConditioned: Boolean = false,
    ): EllipticalReanchorEstimate? {
        val a = signature.semiMajorPx
        val b = signature.semiMinorPx
        val phi = signature.angleRadians
        val cosPhi = cos(phi)
        val sinPhi = sin(phi)
        val searchBand = searchBandOverride ?: max(4.0, min(15.0, a * 0.24))
        val minGrad = max(signature.minGradientThreshold, signature.baselineGradient * 0.14)

        val rayIndices = IntArray(RAY_COUNT)
        val normalXs = DoubleArray(RAY_COUNT)
        val normalYs = DoubleArray(RAY_COUNT)
        val normalOffsets = DoubleArray(RAY_COUNT)
        val rayWeights = DoubleArray(RAY_COUNT)
        var validCount = 0

        for (i in 0 until RAY_COUNT) {
            val cosT = cosTable[i]
            val sinT = sinTable[i]
            val px = predictedCenter.x + (a * cosT) * cosPhi - (b * sinT) * sinPhi
            val py = predictedCenter.y + (a * cosT) * sinPhi + (b * sinT) * cosPhi
            val nLocalX = b * cosT
            val nLocalY = a * sinT
            val nLen = hypot(nLocalX, nLocalY).coerceAtLeast(1e-9)
            val nx = (nLocalX / nLen) * cosPhi - (nLocalY / nLen) * sinPhi
            val ny = (nLocalX / nLen) * sinPhi + (nLocalY / nLen) * cosPhi
            val sector = (i * SECTOR_COUNT) / RAY_COUNT
            val requiredPolarity = signature.sectorPolarities?.getOrNull(sector) ?: signature.expectedPolarity

            val best = bestNormalEdge(
                frame = frame,
                px = px,
                py = py,
                nx = nx,
                ny = ny,
                searchBand = searchBand,
                requiredPolarity = requiredPolarity,
                minGradThreshold = minGrad,
            ) ?: continue
            val mag = abs(best.signedGradient)
            if (mag < minGrad) continue
            rayIndices[validCount] = i
            normalXs[validCount] = nx
            normalYs[validCount] = ny
            // First-order normal residual: s_obs ≈ dx * nx + dy * ny
            normalOffsets[validCount] = best.offsetPx
            rayWeights[validCount] = (mag / signature.baselineGradient).coerceIn(0.25, 2.0)
            validCount++
        }

        if (validCount < (RAY_COUNT * minSupportOverride).toInt().coerceAtLeast(6)) return null

        // 3-pass Huber/Tukey IRLS solving min sum w_i * (dx * nx_i + dy * ny_i - offset_i)^2
        // with tiny ridge regularization so unilateral occlusions never blow up the occluded axis.
        var dx = 0.0
        var dy = 0.0
        val inlierTol = max(1.75, b * 0.055)
        val workingWeights = DoubleArray(validCount) { rayWeights[it] }
        val ridge = 1e-3

        for (pass in 0 until 3) {
            var sxx = ridge
            var sxy = 0.0
            var syy = ridge
            var bx = 0.0
            var by = 0.0
            for (k in 0 until validCount) {
                val w = workingWeights[k]
                if (w <= 0.0) continue
                val nx = normalXs[k]
                val ny = normalYs[k]
                val o = normalOffsets[k]
                sxx += w * nx * nx
                sxy += w * nx * ny
                syy += w * ny * ny
                bx += w * nx * o
                by += w * ny * o
            }
            val det = sxx * syy - sxy * sxy
            if (det < 1e-6) return null
            dx = (syy * bx - sxy * by) / det
            dy = (-sxy * bx + sxx * by) / det
            if (!dx.isFinite() || !dy.isFinite()) return null

            if (pass < 2) {
                for (k in 0 until validCount) {
                    val residual = abs(dx * normalXs[k] + dy * normalYs[k] - normalOffsets[k])
                    workingWeights[k] = when {
                        residual <= inlierTol -> rayWeights[k]
                        residual <= inlierTol * 2.0 -> rayWeights[k] * (inlierTol / residual) * 0.5
                        else -> 0.0
                    }
                }
            }
        }

        val correction = hypot(dx, dy)
        if (correction > maxCorrectionPx) return null

        val inlierResiduals = mutableListOf<Double>()
        val sectors = BooleanArray(SECTOR_COUNT)
        var infoXX = 0.0
        var infoXY = 0.0
        var infoYY = 0.0
        var rhsX = 0.0
        var rhsY = 0.0
        for (k in 0 until validCount) {
            val nx = normalXs[k]
            val ny = normalYs[k]
            val o = normalOffsets[k]
            val residual = abs(dx * nx + dy * ny - o)
            if (residual <= inlierTol) {
                inlierResiduals += residual
                sectors[(rayIndices[k] * SECTOR_COUNT) / RAY_COUNT] = true
                val w = rayWeights[k]
                infoXX += w * nx * nx
                infoXY += w * nx * ny
                infoYY += w * ny * ny
                rhsX += w * nx * o
                rhsY += w * ny * o
            }
        }

        val supportFraction = inlierResiduals.size.toDouble() / RAY_COUNT
        val coveredSectors = sectors.count { it }
        if (supportFraction < minSupportOverride || coveredSectors < minSectorsOverride) return null

        inlierResiduals.sort()
        val medianResidual = inlierResiduals[inlierResiduals.size / 2]
        if (medianResidual > max(1.6, b * 0.05)) return null

        val traceHalf = 0.5 * (infoXX + infoYY)
        val disc = hypot(0.5 * (infoXX - infoYY), infoXY)
        val lamMax = (traceHalf + disc).coerceAtLeast(1e-9)
        val lamMin = (traceHalf - disc).coerceAtLeast(0.0)
        val conditioningRatio = lamMin / lamMax
        if (requireWellConditioned && conditioningRatio < 0.10) return null

        val refinedX = (predictedCenter.x + dx).coerceIn(0.0, frame.width - 1.0)
        val refinedY = (predictedCenter.y + dy).coerceIn(0.0, frame.height - 1.0)
        return EllipticalReanchorEstimate(
            center = ImagePoint(refinedX, refinedY),
            correctionPx = correction,
            supportFraction = supportFraction,
            coveredSectors = coveredSectors,
            medianResidualPx = medianResidual,
            infoXX = infoXX,
            infoXY = infoXY,
            infoYY = infoYY,
            rhsX = rhsX,
            rhsY = rhsY,
            conditioningRatio = conditioningRatio,
        )
    }

    private data class NormalPeak(val offsetPx: Double, val signedGradient: Double)

    private fun bestNormalEdge(
        frame: GrayFrame,
        px: Double,
        py: Double,
        nx: Double,
        ny: Double,
        searchBand: Double,
        requiredPolarity: Double,
        minGradThreshold: Double = MIN_GRADIENT_STRENGTH,
    ): NormalPeak? {
        val steps = (2.0 * searchBand).roundToInt().coerceAtLeast(2)
        val stepSize = (2.0 * searchBand) / steps

        var bestOff = Double.NaN
        var bestScore = 0.0
        var bestSigned = 0.0
        var bestIdx = -1
        val grads = DoubleArray(steps + 1)
        val offsets = DoubleArray(steps + 1)

        for (s in 0..steps) {
            val off = -searchBand + s * stepSize
            offsets[s] = off
            val sx = px + off * nx
            val sy = py + off * ny
            val left = sampleBilinear(frame, sx - 1.0, sy) ?: continue
            val right = sampleBilinear(frame, sx + 1.0, sy) ?: continue
            val up = sampleBilinear(frame, sx, sy - 1.0) ?: continue
            val down = sampleBilinear(frame, sx, sy + 1.0) ?: continue
            val gx = right - left
            val gy = down - up
            val gradMag = hypot(gx, gy)
            if (gradMag < minGradThreshold) continue
            val g = gx * nx + gy * ny
            val alignment = abs(g) / gradMag
            if (alignment < MIN_NORMAL_ALIGNMENT) continue
            grads[s] = g
            val polarityOk = requiredPolarity == 0.0 || g * requiredPolarity > 0.0
            if (!polarityOk) continue
            val mag = abs(g)
            val normDist = off / searchBand
            val weighted = mag * alignment * (1.0 - 0.15 * normDist * normDist)
            if (weighted > bestScore) {
                bestScore = weighted
                bestSigned = g
                bestOff = off
                bestIdx = s
            }
        }
        if (bestIdx < 0 || abs(bestSigned) < minGradThreshold) return null

        var refinedOff = bestOff
        if (bestIdx in 1 until steps) {
            val g0 = abs(grads[bestIdx - 1])
            val g1 = abs(grads[bestIdx])
            val g2 = abs(grads[bestIdx + 1])
            val denom = g0 - 2.0 * g1 + g2
            if (denom < -1e-6) {
                val shift = (0.5 * (g0 - g2) / denom).coerceIn(-0.5, 0.5) * stepSize
                refinedOff = offsets[bestIdx] + shift
            }
        }
        return NormalPeak(refinedOff, bestSigned)
    }

    private fun sampleBilinear(frame: GrayFrame, x: Double, y: Double): Double? {
        if (x < 0.0 || y < 0.0 || x > frame.width - 1.001 || y > frame.height - 1.001) return null
        val x0 = x.toInt()
        val y0 = y.toInt()
        val fx = x - x0
        val fy = y - y0
        val w = frame.width
        val data = frame.pixels
        val row0 = y0 * w + x0
        val row1 = row0 + w
        val v00 = data[row0].toInt() and 0xFF
        val v10 = data[row0 + 1].toInt() and 0xFF
        val v01 = data[row1].toInt() and 0xFF
        val v11 = data[row1 + 1].toInt() and 0xFF
        val top = v00 + (v10 - v00) * fx
        val bottom = v01 + (v11 - v01) * fx
        return top + (bottom - top) * fy
    }
}

package com.openjump.app.tracking

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal data class FeatureMotion(
    val from: ImagePoint,
    val to: ImagePoint,
)

internal data class MotionEstimate(
    val dx: Double,
    val dy: Double,
    val confidence: Double,
    val inliers: List<FeatureMotion>,
    val diagnostics: TrackingDiagnostics,
    val spinRadians: Double = 0.0,
)

/**
 * Robust motion estimator for barbell plates and general regions.
 *
 * Supports:
 * - Pure translation (median + MAD inlier gating) for general non-plate targets.
 * - Static-occluder anti-capture: prevents newly spawned features on a static rack upright from
 *   hijacking the median to (0, 0) while a coherent mature/moving plate cluster exists.
 * - 3-DOF elliptical-spin rigid IRLS (dx, dy, ω) around the plate center so partial occlusion of
 *   one hemisphere during plate rotation does not bias vertical center displacement.
 */
internal object RobustMotionEstimator {

    private const val MAX_SPIN_RAD_PER_FRAME = 0.35

    private class EstimatorScratch {
        var motionDx = DoubleArray(64)
        var motionDy = DoubleArray(64)
        var sortScratch = DoubleArray(64)
        var candDx = DoubleArray(64)
        var candDy = DoubleArray(64)
        var coreRes = DoubleArray(64)
        var residuals = DoubleArray(64)
        var temp = DoubleArray(64)
        var inlierIndices = IntArray(64)
        var inlierDx = DoubleArray(64)
        var inlierDy = DoubleArray(64)
        var inlierW = DoubleArray(64)
        var tx = DoubleArray(64)
        var ty = DoubleArray(64)
        var baseWeights = DoubleArray(64)
        var weights = DoubleArray(64)
        var madInput = DoubleArray(64)
        var order = IntArray(64)

        fun ensureCapacity(n: Int) {
            if (motionDx.size < n) {
                motionDx = DoubleArray(n)
                motionDy = DoubleArray(n)
                sortScratch = DoubleArray(n)
                candDx = DoubleArray(n)
                candDy = DoubleArray(n)
                coreRes = DoubleArray(n)
                residuals = DoubleArray(n)
                temp = DoubleArray(n)
                inlierIndices = IntArray(n)
                inlierDx = DoubleArray(n)
                inlierDy = DoubleArray(n)
                inlierW = DoubleArray(n)
                tx = DoubleArray(n)
                ty = DoubleArray(n)
                baseWeights = DoubleArray(n)
                weights = DoubleArray(n)
                madInput = DoubleArray(n)
                order = IntArray(n)
            }
        }
    }

    private val scratchLocal = ThreadLocal.withInitial { EstimatorScratch() }

    fun estimate(
        attemptedFeatures: Int,
        motions: List<FeatureMotion>,
        region: ImageRegion,
        minimumSupport: Int,
        predictedDx: Double = 0.0,
        predictedDy: Double = 0.0,
        hasVelocityPrediction: Boolean = false,
        plateEllipse: PlateEllipseTarget? = null,
        matureMask: BooleanArray? = null,
        featureWeights: DoubleArray? = null,
        coreMask: BooleanArray? = null,
    ): MotionEstimate? {
        if (attemptedFeatures <= 0 || motions.isEmpty()) return null

        val validWeights = featureWeights?.takeIf { it.size == motions.size }
        val maximumCoherentResidual = maxOf(1.5, min(region.width, region.height) * 0.08)

        // 1. Seed initial translation robustly, resisting static background / rack-upright hijack.
        val nMotions = motions.size
        val scratch = scratchLocal.get()!!
        scratch.ensureCapacity(nMotions)
        val motionDx = scratch.motionDx
        val motionDy = scratch.motionDy
        for (i in 0 until nMotions) {
            val m = motions[i]
            motionDx[i] = m.to.x - m.from.x
            motionDy[i] = m.to.y - m.from.y
        }
        val sortScratch = scratch.sortScratch
        var seedDx = if (validWeights != null) {
            weightedMedian(motionDx, validWeights, nMotions, scratch.order)
        } else {
            medianPrimitive(motionDx, nMotions, sortScratch)
        }
        var seedDy = if (validWeights != null) {
            weightedMedian(motionDy, validWeights, nMotions, scratch.order)
        } else {
            medianPrimitive(motionDy, nMotions, sortScratch)
        }
        var antiCaptureCapPx: Double? = null
        if (hasVelocityPrediction && nMotions >= 5) {
            val predSpeed = norm2(predictedDx, predictedDy)
            val medianSpeed = norm2(seedDx, seedDy)
            if (predSpeed >= 1.5 && medianSpeed < predSpeed * 0.35) {
                val clusterTol = max(2.5, predSpeed * 0.55)
                val clusterTolSq = clusterTol * clusterTol
                val candDx = scratch.candDx
                val candDy = scratch.candDy
                var candCount = 0
                var matureMoving = 0
                val validMature = matureMask?.takeIf { it.size == nMotions }
                for (idx in 0 until nMotions) {
                    val ddx = motionDx[idx] - predictedDx
                    val ddy = motionDy[idx] - predictedDy
                    if (ddx * ddx + ddy * ddy <= clusterTolSq) {
                        candDx[candCount] = motionDx[idx]
                        candDy[candCount] = motionDy[idx]
                        candCount++
                        if (validMature == null || validMature[idx]) matureMoving++
                    }
                }
                if (candCount >= 4 && matureMoving >= 3) {
                    seedDx = medianPrimitive(candDx, candCount, sortScratch)
                    seedDy = medianPrimitive(candDy, candCount, sortScratch)
                    // Cap translation inlier radius below the distance to static (0, 0) rack points so
                    // majority static features cannot pull the median back to zero.
                    antiCaptureCapPx = min(maximumCoherentResidual, max(2.0, predSpeed * 0.45))
                }
            }
        }
        // Free-point startup anti-capture: when starting to move from rest near a body silhouette,
        // outer-ring static background features can outvote the moving central garment. If the
        // core features form a tight moving cluster while the global median stays near (0, 0),
        // prefer the coherent core cluster.
        if (antiCaptureCapPx == null && plateEllipse == null && coreMask != null && coreMask.size == nMotions) {
            val medianSpeed = norm2(seedDx, seedDy)
            if (medianSpeed < 0.40) {
                val candDx = scratch.candDx
                val candDy = scratch.candDy
                var coreCount = 0
                for (idx in 0 until nMotions) {
                    if (coreMask[idx]) {
                        val dx = motionDx[idx]
                        val dy = motionDy[idx]
                        if (dx * dx + dy * dy >= 0.85 * 0.85) {
                            candDx[coreCount] = dx
                            candDy[coreCount] = dy
                            coreCount++
                        }
                    }
                }
                if (coreCount >= 4) {
                    val coreDx = medianPrimitive(candDx, coreCount, sortScratch)
                    val coreDy = medianPrimitive(candDy, coreCount, sortScratch)
                    val coreSpeed = norm2(coreDx, coreDy)
                    val coreRes = scratch.coreRes
                    for (i in 0 until coreCount) {
                        coreRes[i] = norm2(candDx[i] - coreDx, candDy[i] - coreDy)
                    }
                    val coreMad = medianPrimitive(coreRes, coreCount, sortScratch)
                    if (coreSpeed >= 0.90 && coreMad <= 1.25) {
                        seedDx = coreDx
                        seedDy = coreDy
                        antiCaptureCapPx = min(maximumCoherentResidual, max(1.5, coreSpeed * 0.55))
                    }
                }
            }
        }

        // 2. Pure translation baseline estimate.
        val translationResult = estimateTranslation(
            motions = motions,
            motionDx = motionDx,
            motionDy = motionDy,
            scratch = scratch,
            seedDx = seedDx,
            seedDy = seedDy,
            maximumCoherentResidual = maximumCoherentResidual,
            antiCaptureCapPx = antiCaptureCapPx,
            featureWeights = validWeights,
        ) ?: return null

        // 3. Optional 3-DOF elliptical-spin rigid IRLS around region.center when tracking a plate.
        val chosen = if (plateEllipse != null && nMotions >= 6) {
            val rigid = estimateEllipticalRigid(
                motions = motions,
                ux = motionDx,
                uy = motionDy,
                scratch = scratch,
                center = region.center,
                ellipse = plateEllipse,
                seedDx = translationResult.dx,
                seedDy = translationResult.dy,
                maximumCoherentResidual = maximumCoherentResidual,
                matureMask = matureMask,
            )
            if (rigid != null &&
                rigid.inliers.size >= max(4, (translationResult.inliers.size * 0.85).toInt()) &&
                (rigid.medianResidual < translationResult.medianResidual * 0.92 ||
                    (rigid.inliers.size > translationResult.inliers.size &&
                        rigid.medianResidual <= translationResult.medianResidual + 0.15))
            ) {
                rigid
            } else {
                translationResult
            }
        } else {
            translationResult
        }

        val coverage = spatialCoverageFromMotions(chosen.inliers, region)
        val supportScore = (chosen.inliers.size.toDouble() / minimumSupport).coerceIn(0.0, 1.0)
        val survivalScore = (motions.size.toDouble() / attemptedFeatures).coerceIn(0.0, 1.0)
        val inlierScore = (chosen.inliers.size.toDouble() / motions.size).coerceIn(0.0, 1.0)
        val coherenceScore = (1.0 - chosen.medianResidual / maximumCoherentResidual).coerceIn(0.0, 1.0)
        // Covering 15% of the ROI is enough to avoid trusting a tiny, local cluster.
        // For universal free targets (e.g. a narrow bare barbell bar, collar, or belt strap),
        // blend 2D area coverage with 1D linear span so coherent sub-pixel tracks on a narrow
        // object do not collapse confidence to 0.0 and falsely drop to LOST.
        val effectiveCoverage = if (plateEllipse == null) {
            max(coverage, linearSpanCoverageFromMotions(chosen.inliers, region) * 0.22)
        } else {
            coverage
        }
        val coverageScore = (effectiveCoverage / 0.15).coerceIn(if (plateEllipse == null) 0.18 else 0.0, 1.0)
        val confidence = (
            supportScore * survivalScore * inlierScore * coherenceScore * coverageScore
            ).coerceIn(0.0, 1.0).pow(1.0 / 5.0)

        return MotionEstimate(
            dx = chosen.dx,
            dy = chosen.dy,
            confidence = confidence,
            inliers = chosen.inliers,
            diagnostics = TrackingDiagnostics(
                attemptedFeatures = attemptedFeatures,
                validFeatures = motions.size,
                inlierFeatures = chosen.inliers.size,
                medianResidualPx = chosen.medianResidual,
                spatialCoverage = coverage,
            ),
            spinRadians = chosen.spinRadians,
        )
    }

    private data class CandidateEstimate(
        val dx: Double,
        val dy: Double,
        val spinRadians: Double,
        val inliers: List<FeatureMotion>,
        val medianResidual: Double,
    )

    private fun estimateTranslation(
        motions: List<FeatureMotion>,
        motionDx: DoubleArray,
        motionDy: DoubleArray,
        scratch: EstimatorScratch,
        seedDx: Double,
        seedDy: Double,
        maximumCoherentResidual: Double,
        antiCaptureCapPx: Double? = null,
        featureWeights: DoubleArray? = null,
    ): CandidateEstimate? {
        val n = motions.size
        val sortScratch = scratch.sortScratch
        val residuals = scratch.residuals
        for (i in 0 until n) {
            residuals[i] = norm2(motionDx[i] - seedDx, motionDy[i] - seedDy)
        }
        val temp = scratch.temp
        val inlierThreshold = if (antiCaptureCapPx != null) {
            var count = 0
            for (i in 0 until n) {
                val r = residuals[i]
                if (r <= antiCaptureCapPx) temp[count++] = r
            }
            if (count == 0) return null
            val clusterMed = medianPrimitive(temp, count, sortScratch)
            for (i in 0 until count) temp[i] = abs(temp[i] - clusterMed)
            val clusterMad = medianPrimitive(temp, count, sortScratch)
            min(antiCaptureCapPx, maxOf(1.5, clusterMed + 2.5 * maxOf(clusterMad, 0.25)))
        } else {
            val medianResidual = medianPrimitive(residuals, n, sortScratch)
            for (i in 0 until n) temp[i] = abs(residuals[i] - medianResidual)
            val mad = medianPrimitive(temp, n, sortScratch)
            min(
                maximumCoherentResidual,
                maxOf(1.5, medianResidual + 2.5 * maxOf(mad, 0.25)),
            )
        }
        val inlierIndices = scratch.inlierIndices
        var inlierCount = 0
        for (i in 0 until n) {
            if (residuals[i] <= inlierThreshold) inlierIndices[inlierCount++] = i
        }
        if (inlierCount == 0) return null
        val inliers = ArrayList<FeatureMotion>(inlierCount)
        val inlierDx = scratch.inlierDx
        val inlierDy = scratch.inlierDy
        for (k in 0 until inlierCount) {
            val idx = inlierIndices[k]
            inliers.add(motions[idx])
            inlierDx[k] = motionDx[idx]
            inlierDy[k] = motionDy[idx]
        }

        val robustDx: Double
        val robustDy: Double
        if (featureWeights != null) {
            val inlierW = scratch.inlierW
            for (k in 0 until inlierCount) {
                inlierW[k] = featureWeights[inlierIndices[k]]
            }
            robustDx = weightedMedian(inlierDx, inlierW, inlierCount, scratch.order)
            robustDy = weightedMedian(inlierDy, inlierW, inlierCount, scratch.order)
        } else {
            robustDx = medianPrimitive(inlierDx, inlierCount, sortScratch)
            robustDy = medianPrimitive(inlierDy, inlierCount, sortScratch)
        }
        for (k in 0 until inlierCount) {
            temp[k] = norm2(inlierDx[k] - robustDx, inlierDy[k] - robustDy)
        }
        val inlierResidual = medianPrimitive(temp, inlierCount, sortScratch)
        return CandidateEstimate(robustDx, robustDy, 0.0, inliers, inlierResidual)
    }

    /**
     * Solves 3-DOF motion (dx, dy, ω) for a rotating plate projected as an ellipse (a, b, φ):
     *   p = r_x cos φ + r_y sin φ,  q = -r_x sin φ + r_y cos φ
     *   t_p = -(a/b) q,             t_q = +(b/a) p
     *   u_i ≈ dx + ω t_{x,i},       v_i ≈ dy + ω t_{y,i}
     */
    private fun estimateEllipticalRigid(
        motions: List<FeatureMotion>,
        ux: DoubleArray,
        uy: DoubleArray,
        scratch: EstimatorScratch,
        center: ImagePoint,
        ellipse: PlateEllipseTarget,
        seedDx: Double,
        seedDy: Double,
        maximumCoherentResidual: Double,
        matureMask: BooleanArray?,
    ): CandidateEstimate? {
        val n = motions.size
        val sortScratch = scratch.sortScratch
        val cosPhi = ellipse.cosAngle
        val sinPhi = ellipse.sinAngle
        val ratioAB = ellipse.semiMajorPx / ellipse.semiMinorPx.coerceAtLeast(1e-6)
        val ratioBA = ellipse.semiMinorPx / ellipse.semiMajorPx.coerceAtLeast(1e-6)

        val tx = scratch.tx
        val ty = scratch.ty
        val baseWeights = scratch.baseWeights
        val validMature = matureMask != null && matureMask.size == n
        for (i in 0 until n) {
            baseWeights[i] = if (validMature && matureMask[i]) 1.5 else 1.0
        }

        for (i in 0 until n) {
            val m = motions[i]
            val rx = m.from.x - center.x
            val ry = m.from.y - center.y
            val p = rx * cosPhi + ry * sinPhi
            val q = -rx * sinPhi + ry * cosPhi
            val tp = -ratioAB * q
            val tq = ratioBA * p
            tx[i] = tp * cosPhi - tq * sinPhi
            ty[i] = tp * sinPhi + tq * cosPhi
        }

        var dx = seedDx
        var dy = seedDy
        var omega = 0.0
        val tol = min(maximumCoherentResidual, 2.2)
        val weights = scratch.weights
        for (i in 0 until n) {
            val r = norm2(ux[i] - dx, uy[i] - dy)
            weights[i] = when {
                r <= tol * 1.5 -> baseWeights[i]
                r <= tol * 3.0 -> baseWeights[i] * (tol * 1.5 / r) * 0.5
                else -> 0.0
            }
        }

        for (pass in 0 until 3) {
            // Symmetric 3x3 normal equations for [dx, dy, omega]:
            //   [ sW   0   sTx ] [ dx ]   [ rhsX ]
            //   [ 0    sW  sTy ] [ dy ] = [ rhsY ]
            //   [ sTx  sTy sT2 ] [ w  ]   [ rhsW ]
            var sW = 0.0
            var sTx = 0.0
            var sTy = 0.0
            var sT2 = 0.0
            var rhsX = 0.0
            var rhsY = 0.0
            var rhsW = 0.0
            for (i in 0 until n) {
                val w = weights[i]
                if (w <= 0.0) continue
                sW += w
                sTx += w * tx[i]
                sTy += w * ty[i]
                sT2 += w * (tx[i] * tx[i] + ty[i] * ty[i])
                rhsX += w * ux[i]
                rhsY += w * uy[i]
                rhsW += w * (tx[i] * ux[i] + ty[i] * uy[i])
            }
            if (sW < 4.0) return null
            // Schur complement eliminates dx and dy cleanly:
            //   (sT2 - (sTx² + sTy²)/sW) * omega = rhsW - (sTx*rhsX + sTy*rhsY)/sW
            val schur = sT2 - (sTx * sTx + sTy * sTy) / sW
            // Require meaningful spatial spread around the center so spin does not overfit a tiny patch.
            val minSpread = max(36.0, ellipse.semiMinorPx * ellipse.semiMinorPx * 0.04) * sW
            if (!schur.isFinite() || schur < minSpread) return null
            val rawOmega = (rhsW - (sTx * rhsX + sTy * rhsY) / sW) / schur
            if (!rawOmega.isFinite() || abs(rawOmega) > MAX_SPIN_RAD_PER_FRAME) return null
            omega = rawOmega
            dx = (rhsX - sTx * omega) / sW
            dy = (rhsY - sTy * omega) / sW
            if (!dx.isFinite() || !dy.isFinite()) return null

            if (pass < 2) {
                for (i in 0 until n) {
                    val res = norm2(ux[i] - (dx + omega * tx[i]), uy[i] - (dy + omega * ty[i]))
                    weights[i] = when {
                        res <= tol -> baseWeights[i]
                        res <= tol * 2.0 -> baseWeights[i] * (tol / res) * 0.5
                        else -> 0.0
                    }
                }
            }
        }

        val residuals = scratch.residuals
        for (i in 0 until n) {
            residuals[i] = norm2(ux[i] - (dx + omega * tx[i]), uy[i] - (dy + omega * ty[i]))
        }
        val med = medianPrimitive(residuals, n, sortScratch)
        val madInput = scratch.madInput
        for (i in 0 until n) {
            madInput[i] = abs(residuals[i] - med)
        }
        val mad = medianPrimitive(madInput, n, sortScratch)
        val inlierThreshold = min(maximumCoherentResidual, maxOf(1.5, med + 2.5 * maxOf(mad, 0.25)))
        val inliers = ArrayList<FeatureMotion>(n)
        var inlierResCount = 0
        for (i in 0 until n) {
            val r = residuals[i]
            if (r <= inlierThreshold) {
                inliers.add(motions[i])
                madInput[inlierResCount++] = r
            }
        }
        if (inliers.size < 4) return null
        val inlierMed = medianPrimitive(madInput, inlierResCount, sortScratch)
        return CandidateEstimate(dx, dy, omega, inliers, inlierMed)
    }

    private fun spatialCoverageFromMotions(motions: List<FeatureMotion>, region: ImageRegion): Double {
        if (motions.size < 2) return 0.0
        var minX = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (i in motions.indices) {
            val p = motions[i].from
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
        val area = (maxX - minX).coerceAtLeast(0.0) * (maxY - minY).coerceAtLeast(0.0)
        return (area / (region.width * region.height)).coerceIn(0.0, 1.0)
    }

    private fun linearSpanCoverageFromMotions(motions: List<FeatureMotion>, region: ImageRegion): Double {
        if (motions.size < 2) return 0.0
        var minX = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (i in motions.indices) {
            val p = motions[i].from
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
        val spanX = (maxX - minX).coerceAtLeast(0.0)
        val spanY = (maxY - minY).coerceAtLeast(0.0)
        val denom = max(region.width, region.height).coerceAtLeast(1.0)
        return (max(spanX, spanY) / denom).coerceIn(0.0, 1.0)
    }

    fun spatialCoverage(points: List<ImagePoint>, region: ImageRegion): Double {
        if (points.size < 2) return 0.0
        var minX = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (i in points.indices) {
            val p = points[i]
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
        val area = (maxX - minX).coerceAtLeast(0.0) * (maxY - minY).coerceAtLeast(0.0)
        return (area / (region.width * region.height)).coerceIn(0.0, 1.0)
    }

    internal fun linearSpanCoverage(points: List<ImagePoint>, region: ImageRegion): Double {
        if (points.size < 2) return 0.0
        var minX = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (i in points.indices) {
            val p = points[i]
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
        val spanX = (maxX - minX).coerceAtLeast(0.0)
        val spanY = (maxY - minY).coerceAtLeast(0.0)
        val denom = max(region.width, region.height).coerceAtLeast(1.0)
        return (max(spanX, spanY) / denom).coerceIn(0.0, 1.0)
    }

    private fun weightedMedian(
        values: DoubleArray,
        weights: DoubleArray,
        n: Int,
        order: IntArray,
    ): Double {
        require(n > 0)
        // Primitive insertion sort on IntArray indices avoids boxed Array<Int> allocation (n <= 48).
        for (i in 0 until n) order[i] = i
        for (i in 1 until n) {
            val keyIdx = order[i]
            val keyVal = values[keyIdx]
            var j = i - 1
            while (j >= 0 && values[order[j]] > keyVal) {
                order[j + 1] = order[j]
                j--
            }
            order[j + 1] = keyIdx
        }
        var totalWeight = 0.0
        for (i in 0 until n) {
            val w = weights[i]
            if (w.isFinite() && w > 0.0) totalWeight += w
        }
        if (totalWeight <= 0.0) {
            val mid = n / 2
            return if (n % 2 == 1) values[order[mid]] else (values[order[mid - 1]] + values[order[mid]]) * 0.5
        }
        val half = totalWeight * 0.5
        var cumulative = 0.0
        for (i in 0 until n) {
            val idx = order[i]
            val rawW = weights[idx]
            val w = if (rawW.isFinite() && rawW > 0.0) rawW else 0.0
            cumulative += w
            if (cumulative >= half) return values[idx]
        }
        return values[order[n - 1]]
    }

    private fun norm2(dx: Double, dy: Double): Double = sqrt(dx * dx + dy * dy)

    private fun medianPrimitive(values: DoubleArray, count: Int, scratch: DoubleArray): Double {
        require(count > 0)
        System.arraycopy(values, 0, scratch, 0, count)
        java.util.Arrays.sort(scratch, 0, count)
        val middle = count / 2
        return if (count % 2 == 1) {
            scratch[middle]
        } else {
            (scratch[middle - 1] + scratch[middle]) * 0.5
        }
    }
}

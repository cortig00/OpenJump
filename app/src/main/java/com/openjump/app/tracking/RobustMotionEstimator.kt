package com.openjump.app.tracking

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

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
        var seedDx = if (validWeights != null) {
            weightedMedian(DoubleArray(motions.size) { motions[it].to.x - motions[it].from.x }, validWeights)
        } else {
            median(motions.map { it.to.x - it.from.x })
        }
        var seedDy = if (validWeights != null) {
            weightedMedian(DoubleArray(motions.size) { motions[it].to.y - motions[it].from.y }, validWeights)
        } else {
            median(motions.map { it.to.y - it.from.y })
        }
        var antiCaptureCapPx: Double? = null
        if (hasVelocityPrediction && motions.size >= 5) {
            val predSpeed = hypot(predictedDx, predictedDy)
            val medianSpeed = hypot(seedDx, seedDy)
            if (predSpeed >= 1.5 && medianSpeed < predSpeed * 0.35) {
                val clusterTol = max(2.5, predSpeed * 0.55)
                val movingCandidates = motions.indices.filter { idx ->
                    val m = motions[idx]
                    hypot((m.to.x - m.from.x) - predictedDx, (m.to.y - m.from.y) - predictedDy) <= clusterTol
                }
                val matureMoving = if (matureMask != null && matureMask.size == motions.size) {
                    movingCandidates.count { matureMask[it] }
                } else {
                    movingCandidates.size
                }
                if (movingCandidates.size >= 4 && matureMoving >= 3) {
                    seedDx = median(movingCandidates.map { motions[it].to.x - motions[it].from.x })
                    seedDy = median(movingCandidates.map { motions[it].to.y - motions[it].from.y })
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
        if (antiCaptureCapPx == null && plateEllipse == null && coreMask != null && coreMask.size == motions.size) {
            val medianSpeed = hypot(seedDx, seedDy)
            if (medianSpeed < 0.40) {
                val coreMoving = motions.indices.filter { idx ->
                    coreMask[idx] && hypot(motions[idx].to.x - motions[idx].from.x, motions[idx].to.y - motions[idx].from.y) >= 0.85
                }
                if (coreMoving.size >= 4) {
                    val coreDx = median(coreMoving.map { motions[it].to.x - motions[it].from.x })
                    val coreDy = median(coreMoving.map { motions[it].to.y - motions[it].from.y })
                    val coreSpeed = hypot(coreDx, coreDy)
                    val coreMad = median(coreMoving.map { idx ->
                        hypot((motions[idx].to.x - motions[idx].from.x) - coreDx, (motions[idx].to.y - motions[idx].from.y) - coreDy)
                    })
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
            seedDx = seedDx,
            seedDy = seedDy,
            maximumCoherentResidual = maximumCoherentResidual,
            antiCaptureCapPx = antiCaptureCapPx,
            featureWeights = validWeights,
        ) ?: return null

        // 3. Optional 3-DOF elliptical-spin rigid IRLS around region.center when tracking a plate.
        val chosen = if (plateEllipse != null && motions.size >= 6) {
            val rigid = estimateEllipticalRigid(
                motions = motions,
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

        val coverage = spatialCoverage(chosen.inliers.map { it.from }, region)
        val supportScore = (chosen.inliers.size.toDouble() / minimumSupport).coerceIn(0.0, 1.0)
        val survivalScore = (motions.size.toDouble() / attemptedFeatures).coerceIn(0.0, 1.0)
        val inlierScore = (chosen.inliers.size.toDouble() / motions.size).coerceIn(0.0, 1.0)
        val coherenceScore = (1.0 - chosen.medianResidual / maximumCoherentResidual).coerceIn(0.0, 1.0)
        // Covering 15% of the ROI is enough to avoid trusting a tiny, local cluster.
        // For universal free targets (e.g. a narrow bare barbell bar, collar, or belt strap),
        // blend 2D area coverage with 1D linear span so coherent sub-pixel tracks on a narrow
        // object do not collapse confidence to 0.0 and falsely drop to LOST.
        val effectiveCoverage = if (plateEllipse == null) {
            max(coverage, linearSpanCoverage(chosen.inliers.map { it.from }, region) * 0.22)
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
        seedDx: Double,
        seedDy: Double,
        maximumCoherentResidual: Double,
        antiCaptureCapPx: Double? = null,
        featureWeights: DoubleArray? = null,
    ): CandidateEstimate? {
        val residuals = motions.map { motion ->
            hypot((motion.to.x - motion.from.x) - seedDx, (motion.to.y - motion.from.y) - seedDy)
        }
        val inlierThreshold = if (antiCaptureCapPx != null) {
            val clusterResiduals = residuals.filter { it <= antiCaptureCapPx }
            if (clusterResiduals.isEmpty()) return null
            val clusterMed = median(clusterResiduals)
            val clusterMad = median(clusterResiduals.map { abs(it - clusterMed) })
            min(antiCaptureCapPx, maxOf(1.5, clusterMed + 2.5 * maxOf(clusterMad, 0.25)))
        } else {
            val medianResidual = median(residuals)
            val mad = median(residuals.map { abs(it - medianResidual) })
            min(
                maximumCoherentResidual,
                maxOf(1.5, medianResidual + 2.5 * maxOf(mad, 0.25)),
            )
        }
        val inlierIndices = motions.indices.filter { residuals[it] <= inlierThreshold }
        if (inlierIndices.isEmpty()) return null
        val inliers = inlierIndices.map { motions[it] }

        val robustDx = if (featureWeights != null) {
            weightedMedian(
                DoubleArray(inlierIndices.size) { i -> motions[inlierIndices[i]].to.x - motions[inlierIndices[i]].from.x },
                DoubleArray(inlierIndices.size) { i -> featureWeights[inlierIndices[i]] },
            )
        } else {
            median(inliers.map { it.to.x - it.from.x })
        }
        val robustDy = if (featureWeights != null) {
            weightedMedian(
                DoubleArray(inlierIndices.size) { i -> motions[inlierIndices[i]].to.y - motions[inlierIndices[i]].from.y },
                DoubleArray(inlierIndices.size) { i -> featureWeights[inlierIndices[i]] },
            )
        } else {
            median(inliers.map { it.to.y - it.from.y })
        }
        val inlierResidual = median(inliers.map { motion ->
            hypot(
                (motion.to.x - motion.from.x) - robustDx,
                (motion.to.y - motion.from.y) - robustDy,
            )
        })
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
        center: ImagePoint,
        ellipse: PlateEllipseTarget,
        seedDx: Double,
        seedDy: Double,
        maximumCoherentResidual: Double,
        matureMask: BooleanArray?,
    ): CandidateEstimate? {
        val n = motions.size
        val cosPhi = cos(ellipse.angleRadians)
        val sinPhi = sin(ellipse.angleRadians)
        val ratioAB = ellipse.semiMajorPx / ellipse.semiMinorPx.coerceAtLeast(1e-6)
        val ratioBA = ellipse.semiMinorPx / ellipse.semiMajorPx.coerceAtLeast(1e-6)

        val tx = DoubleArray(n)
        val ty = DoubleArray(n)
        val ux = DoubleArray(n)
        val uy = DoubleArray(n)
        val baseWeights = DoubleArray(n) { i ->
            if (matureMask != null && matureMask.size == n && matureMask[i]) 1.5 else 1.0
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
            ux[i] = m.to.x - m.from.x
            uy[i] = m.to.y - m.from.y
        }

        var dx = seedDx
        var dy = seedDy
        var omega = 0.0
        val tol = min(maximumCoherentResidual, 2.2)
        val weights = DoubleArray(n) { i ->
            val r = hypot(ux[i] - dx, uy[i] - dy)
            when {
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
                    val res = hypot(ux[i] - (dx + omega * tx[i]), uy[i] - (dy + omega * ty[i]))
                    weights[i] = when {
                        res <= tol -> baseWeights[i]
                        res <= tol * 2.0 -> baseWeights[i] * (tol / res) * 0.5
                        else -> 0.0
                    }
                }
            }
        }

        val residuals = DoubleArray(n) { i ->
            hypot(ux[i] - (dx + omega * tx[i]), uy[i] - (dy + omega * ty[i]))
        }
        val med = median(residuals.toList())
        val mad = median(residuals.map { abs(it - med) })
        val inlierThreshold = min(maximumCoherentResidual, maxOf(1.5, med + 2.5 * maxOf(mad, 0.25)))
        val inliers = motions.filterIndexed { i, _ -> residuals[i] <= inlierThreshold }
        if (inliers.size < 4) return null
        val inlierMed = median(
            motions.indices.filter { residuals[it] <= inlierThreshold }.map { residuals[it] },
        )
        return CandidateEstimate(dx, dy, omega, inliers, inlierMed)
    }

    fun spatialCoverage(points: List<ImagePoint>, region: ImageRegion): Double {
        if (points.size < 2) return 0.0
        val minX = points.minOf { it.x }
        val maxX = points.maxOf { it.x }
        val minY = points.minOf { it.y }
        val maxY = points.maxOf { it.y }
        val area = (maxX - minX).coerceAtLeast(0.0) * (maxY - minY).coerceAtLeast(0.0)
        return (area / (region.width * region.height)).coerceIn(0.0, 1.0)
    }

    internal fun linearSpanCoverage(points: List<ImagePoint>, region: ImageRegion): Double {
        if (points.size < 2) return 0.0
        val spanX = (points.maxOf { it.x } - points.minOf { it.x }).coerceAtLeast(0.0)
        val spanY = (points.maxOf { it.y } - points.minOf { it.y }).coerceAtLeast(0.0)
        val denom = max(region.width, region.height).coerceAtLeast(1.0)
        return (max(spanX, spanY) / denom).coerceIn(0.0, 1.0)
    }

    private fun weightedMedian(values: DoubleArray, weights: DoubleArray): Double {
        require(values.isNotEmpty() && values.size == weights.size)
        val order = Array(values.size) { it }
        order.sortBy { values[it] }
        var totalWeight = 0.0
        for (w in weights) {
            if (w.isFinite() && w > 0.0) totalWeight += w
        }
        if (totalWeight <= 0.0) return median(values.toList())
        val half = totalWeight * 0.5
        var cumulative = 0.0
        for (idx in order) {
            val w = weights[idx].takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            cumulative += w
            if (cumulative >= half) return values[idx]
        }
        return values[order.last()]
    }

    private fun median(values: List<Double>): Double {
        require(values.isNotEmpty())
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[middle]
        } else {
            (sorted[middle - 1] + sorted[middle]) / 2.0
        }
    }
}

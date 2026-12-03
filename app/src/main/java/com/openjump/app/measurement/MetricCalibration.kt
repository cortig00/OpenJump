package com.openjump.app.measurement

import com.openjump.app.tracking.ImagePoint
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Affine metric model induced by a circular reference (e.g. an olympic barbell plate) of known
 * physical diameter lying in the plane of barbell motion.
 *
 * The projected image ellipse with axes [majorAxisPx] >= [minorAxisPx] > 0 and major-axis
 * orientation [angleRadians] in image coordinates (+x right, +y down) defines the unit-disk
 * covariance Σ = R(φ) diag(a², b²) R(φ)ᵀ. Assuming camera roll ≈ 0° (world vertical maps to
 * image -y), the unique lower-triangular Cholesky factor L of Σ (Σ = L Lᵀ, L11 > 0, L22 > 0)
 * recovers the exact weak-perspective mapping from plate-plane metric coordinates (X right, Y up)
 * to image pixels:
 *
 *     dx = (L11 / R) · ΔX
 *     dy = (L21 / R) · ΔX - (L22 / R) · ΔY
 *
 * Inverting L rectifies yaw, pitch, and combined yaw+pitch (including X-to-Y shear decoupling)
 * without camera intrinsics and without single-circle 3D dual pose ambiguity. When a == b it
 * reduces identically to isotropic scaling with zero sensitivity to [angleRadians].
 */
data class PlanePerspectiveModel(
    val majorAxisPx: Double,
    val minorAxisPx: Double,
    val angleRadians: Double,
) {
    init {
        require(majorAxisPx.isFinite() && majorAxisPx > 0.0) { "majorAxisPx must be finite and positive." }
        require(minorAxisPx.isFinite() && minorAxisPx > 0.0) { "minorAxisPx must be finite and positive." }
        require(minorAxisPx <= majorAxisPx + 1e-6) { "minorAxisPx cannot exceed majorAxisPx." }
        require(angleRadians.isFinite()) { "angleRadians must be finite." }
    }

    val semiMajorPx: Double get() = majorAxisPx / 2.0
    val semiMinorPx: Double get() = min(minorAxisPx, majorAxisPx) / 2.0
    val perspectiveRatio: Double get() = (min(minorAxisPx, majorAxisPx) / majorAxisPx).coerceIn(0.0, 1.0)

    private val cosPhi: Double = cos(angleRadians)
    private val sinPhi: Double = sin(angleRadians)
    private val sigmaXX: Double = semiMajorPx * semiMajorPx * cosPhi * cosPhi +
        semiMinorPx * semiMinorPx * sinPhi * sinPhi
    private val sigmaYY: Double = semiMajorPx * semiMajorPx * sinPhi * sinPhi +
        semiMinorPx * semiMinorPx * cosPhi * cosPhi
    private val sigmaXY: Double = (semiMajorPx * semiMajorPx - semiMinorPx * semiMinorPx) * sinPhi * cosPhi

    /** Lower-triangular Cholesky factor L of Σ = L Lᵀ. */
    val l11: Double = sqrt(sigmaXX.coerceAtLeast(1e-12))
    val l21: Double = sigmaXY / l11
    val l22: Double = (semiMajorPx * semiMinorPx) / l11

    /** Projected pixel diameter of a purely vertical barbell displacement equal to physical diameter D. */
    val effectiveVerticalDiameterPx: Double get() = 2.0 * l22

    /** Projected pixel diameter of a purely horizontal barbell displacement equal to physical diameter D. */
    val effectiveHorizontalDiameterPx: Double get() = 2.0 * l11

    /**
     * Converts an image pixel displacement ([dxPx] right, [dyPx] down) from origin into rectified
     * plate-plane metric coordinates (ΔX right, ΔY up) in meters.
     */
    fun displacementToMeters(dxPx: Double, dyPx: Double, referenceLengthM: Double): Pair<Double, Double> {
        val radiusM = referenceLengthM / 2.0
        val metricX = radiusM * (dxPx / l11)
        val metricY = radiusM * ((l21 / l11) * dxPx - dyPx) / l22
        return metricX to metricY
    }

    /** Exact axis-aligned bounding-box half-extents (halfWidthPx, halfHeightPx) of the rotated ellipse. */
    fun axisAlignedHalfExtents(): Pair<Double, Double> =
        sqrt(sigmaXX.coerceAtLeast(0.0)) to sqrt(sigmaYY.coerceAtLeast(0.0))

    /** Transforms this ellipse covariance under anisotropic coordinate scaling (scaleX, scaleY). */
    fun scaled(scaleX: Double, scaleY: Double): PlanePerspectiveModel {
        require(scaleX.isFinite() && scaleX > 0.0 && scaleY.isFinite() && scaleY > 0.0)
        val sXX = sigmaXX * scaleX * scaleX
        val sYY = sigmaYY * scaleY * scaleY
        val sXY = sigmaXY * scaleX * scaleY
        val traceHalf = 0.5 * (sXX + sYY)
        val diffHalf = 0.5 * (sXX - sYY)
        val disc = hypot(diffHalf, sXY)
        val lambda1 = (traceHalf + disc).coerceAtLeast(1e-12)
        val lambda2 = (traceHalf - disc).coerceAtLeast(1e-12)
        val newMajor = 2.0 * sqrt(lambda1)
        val newMinor = 2.0 * sqrt(min(lambda1, lambda2))
        val newAngle = if (disc <= 1e-12) angleRadians else 0.5 * atan2(2.0 * sXY, sXX - sYY)
        return PlanePerspectiveModel(
            majorAxisPx = max(newMajor, newMinor),
            minorAxisPx = min(newMajor, newMinor),
            angleRadians = newAngle,
        )
    }

    companion object {
        fun circular(diameterPx: Double, angleRadians: Double = 0.0): PlanePerspectiveModel =
            PlanePerspectiveModel(
                majorAxisPx = diameterPx,
                minorAxisPx = diameterPx,
                angleRadians = angleRadians,
            )
    }
}

/** Two-point metric scale in full-resolution presentation coordinates, with optional planar perspective rectification. */
data class MetricCalibration(
    val frameIndex: Int,
    val pointA: ImagePoint,
    val pointB: ImagePoint,
    val referenceLengthM: Double,
    val metersPerPixel: Double,
    val perspective: PlanePerspectiveModel? = null,
) {
    init {
        require(frameIndex >= 0)
        require(referenceLengthM.isFinite() && referenceLengthM > 0.0)
        require(metersPerPixel.isFinite() && metersPerPixel > 0.0)
    }
}

object MetricScale {
    const val MINIMUM_REFERENCE_PIXELS = 8.0

    fun create(
        frameIndex: Int,
        pointA: ImagePoint,
        pointB: ImagePoint,
        referenceLengthM: Double,
    ): MetricCalibration {
        require(referenceLengthM.isFinite() && referenceLengthM > 0.0) {
            "La longitud de referencia debe ser positiva."
        }
        val distancePixels = hypot(pointB.x - pointA.x, pointB.y - pointA.y)
        require(distancePixels >= MINIMUM_REFERENCE_PIXELS) {
            "Los puntos de calibración están demasiado juntos."
        }
        return MetricCalibration(
            frameIndex = frameIndex,
            pointA = pointA,
            pointB = pointB,
            referenceLengthM = referenceLengthM,
            metersPerPixel = referenceLengthM / distancePixels,
        )
    }

    /**
     * Creates a perspective-rectified metric calibration from a projected circular plate ellipse.
     *
     * [metersPerPixel] stores the effective vertical meters/pixel (`referenceLengthM / 2*L22`) so
     * legacy scalar displays and Room persistence remain consistent, while [perspective] supplies
     * the full affine Cholesky rectification (vertical, horizontal, and X->Y shear decoupling).
     */
    fun createFromEllipse(
        frameIndex: Int,
        center: ImagePoint,
        perspective: PlanePerspectiveModel,
        referenceLengthM: Double,
        endpointAngleRadians: Double? = null,
    ): MetricCalibration {
        require(referenceLengthM.isFinite() && referenceLengthM > 0.0) {
            "La longitud de referencia debe ser positiva."
        }
        val verticalDiameterPx = perspective.effectiveVerticalDiameterPx
        require(verticalDiameterPx >= MINIMUM_REFERENCE_PIXELS) {
            "Los puntos de calibración están demasiado juntos."
        }
        val half = verticalDiameterPx / 2.0
        val (dx, dy) = if (endpointAngleRadians != null && abs(perspective.majorAxisPx - perspective.minorAxisPx) <= 1e-6) {
            cos(endpointAngleRadians) * half to sin(endpointAngleRadians) * half
        } else {
            // Vertical chord through the ellipse center: strictly contained within the ellipse
            // because extentY = sqrt(l21^2 + l22^2) >= l22, and distance(A, B) == effectiveVerticalDiameterPx.
            0.0 to half
        }
        val pointA = ImagePoint(center.x - dx, center.y - dy)
        val pointB = ImagePoint(center.x + dx, center.y + dy)
        return MetricCalibration(
            frameIndex = frameIndex,
            pointA = pointA,
            pointB = pointB,
            referenceLengthM = referenceLengthM,
            metersPerPixel = referenceLengthM / verticalDiameterPx,
            perspective = perspective,
        )
    }

    /** Absolute progress from [start] to [end] projected onto the calibrated A→B floor axis. */
    fun projectedDistanceMeters(
        start: ImagePoint,
        end: ImagePoint,
        calibration: MetricCalibration,
    ): Double {
        val axisX = calibration.pointB.x - calibration.pointA.x
        val axisY = calibration.pointB.y - calibration.pointA.y
        val axisLengthPixels = hypot(axisX, axisY)
        require(axisLengthPixels >= MINIMUM_REFERENCE_PIXELS) {
            "La referencia de calibración no es válida."
        }
        val projectedPixels = abs(
            (end.x - start.x) * axisX / axisLengthPixels +
                (end.y - start.y) * axisY / axisLengthPixels,
        )
        val distanceMeters = projectedPixels * calibration.metersPerPixel
        require(distanceMeters.isFinite() && distanceMeters > 0.0) {
            "La salida y el talón no producen una distancia válida sobre el eje calibrado."
        }
        return distanceMeters
    }
}

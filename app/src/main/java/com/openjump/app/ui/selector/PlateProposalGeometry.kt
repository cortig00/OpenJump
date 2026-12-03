package com.openjump.app.ui.selector

import com.openjump.app.tracking.ImagePoint
import georegression.fitting.curves.FitEllipseAlgebraic_F64
import georegression.geometry.UtilEllipse_F64
import georegression.struct.curve.EllipseRotated_F64
import georegression.struct.point.Point2D_F64
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Frame coordinates end at dimension - 1, including at maximum diameter. */
internal fun boundedPlateProposalGeometry(
    center: ImagePoint,
    requestedDiameterPx: Double,
    width: Int,
    height: Int,
): Pair<ImagePoint, Double>? {
    val maximumDiameter = minOf(width, height) - 1.0
    if (maximumDiameter < 8.0 || !requestedDiameterPx.isFinite() || requestedDiameterPx <= 0.0 ||
        !center.x.isFinite() || !center.y.isFinite()) return null
    val diameter = requestedDiameterPx.coerceIn(8.0, maximumDiameter)
    val radius = diameter / 2.0
    return ImagePoint(
        center.x.coerceIn(radius, width - 1.0 - radius),
        center.y.coerceIn(radius, height - 1.0 - radius),
    ) to diameter
}

/**
 * Clamps a rotated plate ellipse `(center, majorAxisPx, minorAxisPx, angleRadians)` inside
 * `[0, width - 1] × [0, height - 1]` while preserving its perspective ratio when possible.
 */
internal fun boundedPlateEllipseGeometry(
    center: ImagePoint,
    requestedMajorAxisPx: Double,
    requestedMinorAxisPx: Double,
    angleRadians: Double,
    width: Int,
    height: Int,
): Triple<ImagePoint, Double, Double>? {
    val maxWidth = width - 1.0
    val maxHeight = height - 1.0
    if (minOf(maxWidth, maxHeight) < 8.0 ||
        !center.x.isFinite() || !center.y.isFinite() ||
        !requestedMajorAxisPx.isFinite() || requestedMajorAxisPx <= 0.0 ||
        !requestedMinorAxisPx.isFinite() || requestedMinorAxisPx <= 0.0 ||
        !angleRadians.isFinite()
    ) return null

    val cosA = cos(angleRadians)
    val sinA = sin(angleRadians)
    val ratio = (requestedMinorAxisPx / requestedMajorAxisPx).coerceIn(0.45, 1.0)
    // Unit-major bounding extents for this ratio & angle.
    val unitWidth = hypot(cosA, ratio * sinA).coerceAtLeast(1e-6)
    val unitHeight = hypot(sinA, ratio * cosA).coerceAtLeast(1e-6)
    val maxMajor = min(maxWidth / unitWidth, maxHeight / unitHeight)
    if (maxMajor < 8.0) return null

    val major = requestedMajorAxisPx.coerceIn(8.0, maxMajor)
    val minor = (major * ratio).coerceIn(min(8.0, major), major)
    val extentX = hypot((major / 2.0) * cosA, (minor / 2.0) * sinA).coerceAtMost(maxWidth / 2.0)
    val extentY = hypot((major / 2.0) * sinA, (minor / 2.0) * cosA).coerceAtMost(maxHeight / 2.0)
    val clampedCenter = ImagePoint(
        x = center.x.coerceIn(extentX, maxWidth - extentX),
        y = center.y.coerceIn(extentY, maxHeight - extentY),
    )
    return Triple(clampedCenter, major, minor)
}

/** A physical length change does not alter the reviewed pixel geometry. */
internal fun PlateCalibrationProposal.withReferenceDiameter(value: Double): PlateCalibrationProposal = copy(
    requestIdentity = requestIdentity?.copy(sessionPlateDiameterCm = value),
)

internal data class FittedPlateEllipse(
    val center: ImagePoint,
    val majorAxisPx: Double,
    val minorAxisPx: Double,
    val angleRadians: Double,
)

/** Wraps an ellipse axis orientation into `(-PI/2, PI/2]` (since an ellipse is symmetric under +PI). */
internal fun normalizeEllipseAngleRadians(angleRadians: Double): Double {
    if (!angleRadians.isFinite()) return 0.0
    var a = angleRadians % PI
    if (a <= -PI / 2.0) a += PI
    if (a > PI / 2.0) a -= PI
    return if (abs(a) < 1e-9) 0.0 else a
}

/**
 * Gently snaps an interactively rotated ellipse angle to horizontal (`0°`) or vertical (`±90°`)
 * when within [toleranceRadians] (~3.5°) so standard side-on/oblique plates align effortlessly.
 */
internal fun snapPlateAngleRadians(
    angleRadians: Double,
    toleranceRadians: Double = 0.061,
): Double {
    val norm = normalizeEllipseAngleRadians(angleRadians)
    return when {
        abs(norm) <= toleranceRadians -> 0.0
        abs(abs(norm) - PI / 2.0) <= toleranceRadians -> PI / 2.0
        else -> norm
    }
}

/**
 * Normalizes an arbitrary pair of perpendicular ellipse diameters `(axis1Px, axis2Px)` where
 * `axis1Px` lies along `axis1AngleRadians`, guaranteeing `majorAxisPx >= minorAxisPx` and
 * `angleRadians in (-PI/2, PI/2]`.
 */
internal fun normalizePlateEllipseAxes(
    axis1DiameterPx: Double,
    axis2DiameterPx: Double,
    axis1AngleRadians: Double,
): Triple<Double, Double, Double> {
    val safe1 = axis1DiameterPx.coerceAtLeast(8.0)
    val safe2 = axis2DiameterPx.coerceAtLeast(8.0)
    return if (safe1 >= safe2) {
        Triple(safe1, safe2, normalizeEllipseAngleRadians(axis1AngleRadians))
    } else {
        Triple(safe2, safe1, normalizeEllipseAngleRadians(axis1AngleRadians + PI / 2.0))
    }
}

/**
 * Fits a bounded plate ellipse directly from 4+ user-tapped boundary points on the plate rim.
 *
 * - For **4 points** (e.g. top, bottom, left, right), sorts them cyclically around their centroid
 *   and applies Apollonius' conjugate-diameter theorem (`Σ = u uᵀ + v vᵀ` from the two opposite
 *   chords), giving a closed-form, singularity-free exact fit for any tilt and obliquity.
 * - For **5+ points**, uses GeoRegression's algebraic ellipse fit with Apollonius fallback.
 */
internal fun fitPlateEllipseFromBoundaryPoints(
    points: List<ImagePoint>,
    frameWidth: Int,
    frameHeight: Int,
): FittedPlateEllipse? {
    if (points.size < 4 || frameWidth < 16 || frameHeight < 16) return null
    if (points.any { !it.x.isFinite() || !it.y.isFinite() }) return null

    var rawCenter: ImagePoint? = null
    var rawMajor = 0.0
    var rawMinor = 0.0
    var rawAngle = 0.0

    if (points.size >= 5) {
        val fitter = FitEllipseAlgebraic_F64()
        val pts = points.map { Point2D_F64(it.x, it.y) }
        if (fitter.process(pts)) {
            val rotated = UtilEllipse_F64.convert(fitter.ellipse, EllipseRotated_F64())
            if (rotated != null &&
                rotated.a.isFinite() && rotated.b.isFinite() &&
                rotated.a > 4.0 && rotated.b > 4.0 &&
                rotated.center.x.isFinite() && rotated.center.y.isFinite() &&
                rotated.phi.isFinite()
            ) {
                val maj = max(rotated.a, rotated.b) * 2.0
                val minAx = min(rotated.a, rotated.b) * 2.0
                val ang = if (rotated.a >= rotated.b) rotated.phi else rotated.phi + PI / 2.0
                rawCenter = ImagePoint(rotated.center.x, rotated.center.y)
                rawMajor = maj
                rawMinor = minAx
                rawAngle = normalizeEllipseAngleRadians(ang)
            }
        }
    }

    if (rawCenter == null) {
        val cx0 = points.sumOf { it.x } / points.size
        val cy0 = points.sumOf { it.y } / points.size
        val ordered = points.sortedBy { atan2(it.y - cy0, it.x - cx0) }
        val p0 = ordered[0]
        val p1 = ordered[1]
        val p2 = ordered[2]
        val p3 = ordered[3]

        // Opposite chords form conjugate diameters u = (p2 - p0)/2, v = (p3 - p1)/2.
        val ux = (p2.x - p0.x) * 0.5
        val uy = (p2.y - p0.y) * 0.5
        val vx = (p3.x - p1.x) * 0.5
        val vy = (p3.y - p1.y) * 0.5
        val uLen = hypot(ux, uy)
        val vLen = hypot(vx, vy)
        if (uLen < 4.0 || vLen < 4.0) return null

        // Reject degenerate nearly-collinear taps.
        val crossArea = abs(ux * vy - uy * vx)
        if (crossArea < uLen * vLen * 0.22) return null

        val mid02X = 0.5 * (p0.x + p2.x)
        val mid02Y = 0.5 * (p0.y + p2.y)
        val mid13X = 0.5 * (p1.x + p3.x)
        val mid13Y = 0.5 * (p1.y + p3.y)
        val center = ImagePoint(0.5 * (mid02X + mid13X), 0.5 * (mid02Y + mid13Y))

        val sXX = ux * ux + vx * vx
        val sYY = uy * uy + vy * vy
        val sXY = ux * uy + vx * vy
        val traceHalf = 0.5 * (sXX + sYY)
        val diffHalf = 0.5 * (sXX - sYY)
        val disc = hypot(diffHalf, sXY)
        val lam1 = (traceHalf + disc).coerceAtLeast(16.0)
        val lam2 = (traceHalf - disc).coerceAtLeast(16.0)
        val semiMajor = sqrt(lam1)
        val semiMinor = sqrt(min(lam1, lam2))
        val angle = if (disc <= 1e-6) 0.0 else normalizeEllipseAngleRadians(0.5 * atan2(2.0 * sXY, sXX - sYY))

        rawCenter = center
        rawMajor = semiMajor * 2.0
        rawMinor = semiMinor * 2.0
        rawAngle = angle
    }

    val clamped = boundedPlateEllipseGeometry(
        center = rawCenter,
        requestedMajorAxisPx = rawMajor,
        requestedMinorAxisPx = rawMinor,
        angleRadians = rawAngle,
        width = frameWidth,
        height = frameHeight,
    ) ?: return null
    val (clampedCenter, clampedMajor, clampedMinor) = clamped
    return FittedPlateEllipse(
        center = clampedCenter,
        majorAxisPx = clampedMajor,
        minorAxisPx = clampedMinor,
        angleRadians = normalizeEllipseAngleRadians(rawAngle),
    )
}

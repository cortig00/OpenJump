package com.openjump.app.encoder

import boofcv.alg.feature.detect.edge.CannyEdge
import boofcv.alg.filter.binary.BinaryImageOps
import boofcv.alg.filter.binary.ContourOps
import boofcv.alg.filter.binary.ThresholdImageOps
import boofcv.concurrency.BoofConcurrency
import boofcv.factory.feature.detect.edge.FactoryEdgeDetectors
import boofcv.struct.ConnectRule
import boofcv.struct.image.GrayS16
import boofcv.struct.image.GrayU8
import com.openjump.app.measurement.PlanePerspectiveModel
import com.openjump.app.tracking.GrayFrame
import com.openjump.app.tracking.ImagePoint
import georegression.fitting.curves.FitEllipseAlgebraic_F64
import georegression.fitting.curves.FitEllipseWeightedAlgebraic_F64
import georegression.fitting.curves.RefineEllipseEuclideanLeastSquares_F64
import georegression.geometry.UtilEllipse_F64
import georegression.struct.curve.EllipseRotated_F64
import georegression.struct.point.Point2D_F64
import georegression.struct.point.Point2D_I32
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class PlateDetectionMode { AUTO, ASSISTED, MANUAL }

enum class PlateDetectionSource { CONTOUR_ELLIPSE, ARC_ELLIPSE, GRADIENT_CIRCLE }

data class PlateDetection(
    val center: ImagePoint,
    val diameterPx: Double,
    val confidence: Double,
    val perspectiveRatio: Double,
    val mode: PlateDetectionMode,
    val ellipseMajorAxisPx: Double,
    val ellipseMinorAxisPx: Double,
    val ellipseAngleRadians: Double,
    val autoCalibrationAccepted: Boolean,
    val source: PlateDetectionSource = PlateDetectionSource.CONTOUR_ELLIPSE,
    val edgeSupport: Double = 0.0,
    val edgeAlignment: Double = 0.0,
    val coveredSectors: Int = 0,
) {
    init {
        require(diameterPx.isFinite() && diameterPx > 0.0)
        require(confidence.isFinite() && confidence in 0.0..1.0)
        require(perspectiveRatio.isFinite() && perspectiveRatio in 0.0..1.0)
        require(edgeSupport in 0.0..1.0)
        require(edgeAlignment in 0.0..1.0)
        require(coveredSectors in 0..12)
        require(ellipseMajorAxisPx.isFinite() && ellipseMajorAxisPx > 0.0)
        require(ellipseMinorAxisPx.isFinite() && ellipseMinorAxisPx > 0.0)
        require(ellipseAngleRadians.isFinite())
        require(mode != PlateDetectionMode.MANUAL)
    }

    /** Affine perspective model induced by this detected ellipse, or null for circle-only fallbacks. */
    fun perspectiveModel(): PlanePerspectiveModel? {
        if (source == PlateDetectionSource.GRADIENT_CIRCLE || perspectiveRatio <= 0.0) return null
        val major = max(ellipseMajorAxisPx, ellipseMinorAxisPx)
        val minor = min(ellipseMajorAxisPx, ellipseMinorAxisPx)
        return PlanePerspectiveModel(
            majorAxisPx = major,
            minorAxisPx = minor,
            angleRadians = ellipseAngleRadians,
        )
    }

    fun calibrationEndpoints(): Pair<ImagePoint, ImagePoint> {
        val half = diameterPx / 2.0
        val dx = cos(ellipseAngleRadians) * half
        val dy = sin(ellipseAngleRadians) * half
        return ImagePoint(center.x - dx, center.y - dy) to ImagePoint(center.x + dx, center.y + dy)
    }
}

data class PlateDetectorConfig(
    val assistedRoiFraction: Double = 1.0,
    val minimumAssistedRoiPx: Int = 160,
    val maximumAssistedRoiPx: Int = 520,
    /** First tight search radius around the tap (fraction of short frame side) to exclude distant shapes. */
    val assistedTightRadiusFraction: Double = 0.18,
    val minimumAssistedTightRadiusPx: Int = 110,
    val maximumAssistedTightRadiusPx: Int = 380,
    /** Second wider search radius around the tap used only if the tight pass finds no containing plate. */
    val assistedWideRadiusFraction: Double = 0.34,
    val minimumAssistedWideRadiusPx: Int = 180,
    val maximumAssistedWideRadiusPx: Int = 560,
    val minimumDiameterFraction: Double = 0.065,
    val maximumDiameterFraction: Double = 0.68,
    val minimumContourPoints: Int = 28,
    val minimumPerspectiveRatioForDetection: Double = 0.52,
    /**
     * With affine Cholesky perspective rectification, oblique angles up to ~47° (b/a >= 0.68)
     * remain accurately rectifiable without camera intrinsics. Steeper views stay detectable and
     * confirmable with an explicit obliquity warning.
     */
    val minimumPerspectiveRatioForCalibration: Double = 0.68,
    val minimumAssistedConfidence: Double = 0.62,
    val minimumAutomaticConfidence: Double = 0.78,
    val automaticAmbiguityMargin: Double = 0.14,
    val maximumStackCenterOffsetFraction: Double = 0.16,
    val minimumStackCenterOffsetPx: Double = 6.0,
    /** Assisted detections must genuinely contain the user's tap (1.0 = exact rim). */
    val maximumTapEllipseDistance: Double = 1.05,
) {
    init {
        require(assistedRoiFraction in 0.2..1.0)
        require(minimumAssistedRoiPx in 32..maximumAssistedRoiPx)
        require(assistedTightRadiusFraction in 0.05..assistedWideRadiusFraction)
        require(assistedWideRadiusFraction in assistedTightRadiusFraction..1.0)
        require(minimumAssistedTightRadiusPx in 32..maximumAssistedTightRadiusPx)
        require(minimumAssistedWideRadiusPx >= minimumAssistedTightRadiusPx)
        require(maximumAssistedWideRadiusPx >= maximumAssistedTightRadiusPx)
        require(minimumDiameterFraction in 0.01..maximumDiameterFraction)
        require(maximumDiameterFraction <= 1.0)
        require(minimumContourPoints >= 12)
        require(minimumPerspectiveRatioForDetection in 0.0..1.0)
        require(minimumPerspectiveRatioForCalibration in minimumPerspectiveRatioForDetection..1.0)
        require(minimumAssistedConfidence in 0.0..1.0)
        require(minimumAutomaticConfidence in minimumAssistedConfidence..1.0)
        require(automaticAmbiguityMargin in 0.0..1.0)
        require(maximumStackCenterOffsetFraction in 0.01..0.35)
        require(minimumStackCenterOffsetPx >= 0.0)
        require(maximumTapEllipseDistance >= 1.0)
    }
}

data class PlateDetectorDiagnostics(
    val contourScanMs: Double,
    val geometricRefinementMs: Double,
    val candidatesRejectedByEdge: Int = 0,
    val bestSource: PlateDetectionSource? = null,
    val candidateDiametersPx: List<Double> = emptyList(),
    val candidateSources: List<PlateDetectionSource> = emptyList(),
    val circleDiametersPassingGatesPx: List<Double> = emptyList(),
)

internal fun interface PlateDetectionTraceSink {
    fun onTrace(trace: PlateDetectionTrace)
    companion object { val NO_OP: PlateDetectionTraceSink = PlateDetectionTraceSink { } }
}

internal data class PlateDetectionTrace(
    val frameWidth: Int,
    val frameHeight: Int,
    val edgeThreshold: Int? = null,
    val edgesSampled: Int = 0,
    val pairsAttempted: Int = 0,
    val rejectedParallel: Int = 0,
    val rejectedRadius: Int = 0,
    val rejectedTap: Int = 0,
    val rejectedEvidence: Int = 0,
    val peaks: List<PlateDetectionTracePeak> = emptyList(),
    val referenceHypothesis: PlateDetectionTraceReference? = null,
)
internal data class PlateDetectionTracePeak(
    val rank: Int = 0, val localX: Int = 0, val localY: Int = 0,
    val frameX: Int = 0, val frameY: Int = 0, val votes: Int = 0,
    val centerX: Double = frameX.toDouble(), val centerY: Double = frameY.toDouble(),
    val radius: Double = 0.0, val support: Double = 0.0,
    val coveredSectors: Int = 0, val score: Double = 0.0,
)
internal data class PlateDetectionTraceReference(
    val centerX: Double, val centerY: Double, val diameterPx: Double,
    val support: Double = 0.0, val alignment: Double = 0.0,
    val coveredSectors: Int = 0, val perspectiveRatio: Double = 0.0,
    val rejection: String? = null,
)

sealed interface PlateDetectionOutcome {
    val diagnostics: PlateDetectorDiagnostics

    data class Found(
        val detection: PlateDetection,
        val candidateCount: Int,
        override val diagnostics: PlateDetectorDiagnostics,
    ) : PlateDetectionOutcome

    data class Ambiguous(
        val candidateCount: Int,
        val bestConfidence: Double,
        override val diagnostics: PlateDetectorDiagnostics,
    ) : PlateDetectionOutcome

    data class NotFound(
        val reason: String,
        val candidateCount: Int = 0,
        override val diagnostics: PlateDetectorDiagnostics = PlateDetectorDiagnostics(0.0, 0.0),
    ) : PlateDetectionOutcome
}

/**
 * One-shot geometric detector for lateral and oblique barbell plates.
 *
 * Combines three complementary detectors:
 * 1. Multi-threshold closed contours with outlier-trimmed ellipse fitting and sub-pixel edge snap.
 * 2. Canny curved-arc extraction + mutual-concavity arc pairing + Euclidean ellipse refinement
 *    (`ARC_ELLIPSE`), handling oblique views and partial rack/bench/limb occlusions simultaneously.
 * 3. Gradient-normal circular voting (`GRADIENT_CIRCLE`) as a last-resort assisted fallback when
 *    edges are too fragmented for reliable elliptical arc fitting.
 */
class GeometricPlateDetector(
    private val config: PlateDetectorConfig = PlateDetectorConfig(),
) {
    internal var traceSink: PlateDetectionTraceSink = PlateDetectionTraceSink.NO_OP
    internal constructor(config: PlateDetectorConfig = PlateDetectorConfig(), traceSink: PlateDetectionTraceSink) : this(config) {
        this.traceSink = traceSink
    }

    fun detectAutomatic(frame: GrayFrame): PlateDetectionOutcome = detect(
        frame = frame,
        mode = PlateDetectionMode.AUTO,
        tap = null,
        roi = Roi(0, 0, frame.width, frame.height),
    )

    /**
     * Tap-constrained assisted plate detection in two local passes:
     * 1. A tight window around the tap keeps unrelated curves (body/rack/background) out of reach.
     * 2. If the tight pass finds nothing OR only a circle fallback (e.g. a close-up plate clipped by
     *    the tight ROI), it widens once so full elliptical arcs can be recovered, still strictly
     *    requiring the returned ellipse to contain the user's tap.
     */
    fun detectAssisted(frame: GrayFrame, approximateTap: ImagePoint): PlateDetectionOutcome {
        require(approximateTap.x in 0.0..(frame.width - 1.0) && approximateTap.y in 0.0..(frame.height - 1.0))
        val minimumDimension = min(frame.width, frame.height)
        val tightRadius = (minimumDimension * config.assistedTightRadiusFraction)
            .coerceIn(config.minimumAssistedTightRadiusPx.toDouble(), config.maximumAssistedTightRadiusPx.toDouble())
            .coerceAtMost(minimumDimension / 2.0)
        val tight = detectInTapWindow(frame, approximateTap, tightRadius)
        if (tight is PlateDetectionOutcome.Found &&
            tight.detection.source != PlateDetectionSource.GRADIENT_CIRCLE
        ) {
            return tight
        }
        val wideRadius = (minimumDimension * config.assistedWideRadiusFraction)
            .coerceIn(config.minimumAssistedWideRadiusPx.toDouble(), config.maximumAssistedWideRadiusPx.toDouble())
            .coerceAtMost(minimumDimension / 2.0)
        if (wideRadius <= tightRadius) return tight
        val wide = detectInTapWindow(frame, approximateTap, wideRadius)
        return when {
            wide is PlateDetectionOutcome.Found && tight !is PlateDetectionOutcome.Found -> wide
            wide is PlateDetectionOutcome.Found && tight is PlateDetectionOutcome.Found -> {
                val wideIsEllipse = wide.detection.source != PlateDetectionSource.GRADIENT_CIRCLE
                if (wideIsEllipse || wide.detection.confidence > tight.detection.confidence) wide else tight
            }
            else -> tight
        }
    }

    private fun detectInTapWindow(
        frame: GrayFrame,
        approximateTap: ImagePoint,
        radiusPx: Double,
    ): PlateDetectionOutcome {
        val minimumDimension = min(frame.width, frame.height)
        val side = (radiusPx * 2.0).roundToInt()
            .coerceAtLeast(32)
            .coerceAtMost(minimumDimension)
        val left = (approximateTap.x - side / 2.0).roundToInt().coerceIn(0, frame.width - side)
        val top = (approximateTap.y - side / 2.0).roundToInt().coerceIn(0, frame.height - side)
        return detect(
            frame = frame,
            mode = PlateDetectionMode.ASSISTED,
            tap = approximateTap,
            roi = Roi(left, top, side, side),
        )
    }

    private fun detect(
        frame: GrayFrame,
        mode: PlateDetectionMode,
        tap: ImagePoint?,
        roi: Roi,
    ): PlateDetectionOutcome {
        val rawOutcome = detectSinglePass(frame, mode, tap, roi)
        val needsLowLightPass = when (rawOutcome) {
            is PlateDetectionOutcome.Found ->
                mode == PlateDetectionMode.ASSISTED &&
                    rawOutcome.detection.source == PlateDetectionSource.GRADIENT_CIRCLE
            is PlateDetectionOutcome.NotFound -> true
            is PlateDetectionOutcome.Ambiguous -> false
        }
        if (!needsLowLightPass) return rawOutcome

        val rawGray = copyRoi(frame, roi)
        if (!LowLightContrastEnhancer.shouldEnhance(rawGray)) return rawOutcome

        val enhancedFrame = LowLightContrastEnhancer.enhanceFrame(
            frame = frame,
            roiLeft = roi.left,
            roiTop = roi.top,
            roiWidth = roi.width,
            roiHeight = roi.height,
        )
        val enhancedOutcome = detectSinglePass(enhancedFrame, mode, tap, roi)
        return when {
            enhancedOutcome is PlateDetectionOutcome.Found && rawOutcome !is PlateDetectionOutcome.Found ->
                enhancedOutcome
            enhancedOutcome is PlateDetectionOutcome.Found && rawOutcome is PlateDetectionOutcome.Found -> {
                val enhancedIsEllipse = enhancedOutcome.detection.source != PlateDetectionSource.GRADIENT_CIRCLE
                if (enhancedIsEllipse || enhancedOutcome.detection.confidence > rawOutcome.detection.confidence) {
                    enhancedOutcome
                } else {
                    rawOutcome
                }
            }
            else -> rawOutcome
        }
    }

    private fun detectSinglePass(
        frame: GrayFrame,
        mode: PlateDetectionMode,
        tap: ImagePoint?,
        roi: Roi,
    ): PlateDetectionOutcome {
        val gray = copyRoi(frame, roi)
        val timing = TimingAccumulator(frame)
        try {
            val thresholds = quantileThresholds(gray)
            if (thresholds.isEmpty()) return PlateDetectionOutcome.NotFound("La imagen no tiene contraste suficiente.")

            val roiGrad = computeRoiGradients(frame, roi)
            val reusableBinary = GrayU8(gray.width, gray.height)
            val contourCandidates = buildList {
                thresholds.forEach { threshold ->
                    addAll(candidatesAtThreshold(gray, reusableBinary, roi, roiGrad, threshold, down = true, frame, tap, timing))
                    addAll(candidatesAtThreshold(gray, reusableBinary, roi, roiGrad, threshold, down = false, frame, tap, timing))
                }
            }
            val arcCandidates = arcEllipseCandidates(gray, roi, roiGrad, frame, mode, tap, timing)

            val primaryDistinct = collapseEquivalentCandidates(contourCandidates + arcCandidates)
                .sortedWith(compareByDescending<Candidate> { it.confidence }.thenByDescending { it.diameterPx })

            val hasEligiblePrimary = when (mode) {
                PlateDetectionMode.ASSISTED -> primaryDistinct.any {
                    it.tapDistance <= config.maximumTapEllipseDistance &&
                        it.confidence >= config.minimumAssistedConfidence
                }
                PlateDetectionMode.AUTO -> primaryDistinct.isNotEmpty()
                PlateDetectionMode.MANUAL -> false
            }

            val allCandidates = if (mode == PlateDetectionMode.ASSISTED && tap != null && !hasEligiblePrimary) {
                primaryDistinct + assistedCircleCandidates(frame, roi, roiGrad, tap, timing)
            } else {
                primaryDistinct
            }
            val distinct = collapseEquivalentCandidates(allCandidates)
                .sortedWith(compareByDescending<Candidate> { it.confidence }.thenByDescending { it.diameterPx })

            if (distinct.isEmpty()) {
                return PlateDetectionOutcome.NotFound(
                    "No se encontró un contorno circular o elíptico fiable.",
                    diagnostics = timing.snapshot(),
                )
            }

            return when (mode) {
                PlateDetectionMode.ASSISTED -> {
                    val eligible = distinct.filter {
                        it.tapDistance <= config.maximumTapEllipseDistance &&
                            it.confidence >= config.minimumAssistedConfidence
                    }
                    // Prefer geometry containing the tap; among candidates of clearly different
                    // scales prefer the larger outer rim over inner hubs/rings, while among
                    // similar-sized candidates prefer stronger geometric/edge confidence.
                    val best = selectBestAssistedCandidate(eligible) ?: return PlateDetectionOutcome.NotFound(
                        reason = "La geometría alrededor del toque no es suficientemente consistente.",
                        candidateCount = distinct.size,
                        diagnostics = timing.snapshot(),
                    )
                    PlateDetectionOutcome.Found(best.toDetection(mode), distinct.size, timing.snapshot(best, distinct))
                }

                PlateDetectionMode.AUTO -> {
                    val best = distinct.first()
                    if (best.confidence < config.minimumAutomaticConfidence) {
                        return PlateDetectionOutcome.NotFound(
                            reason = "La mejor geometría tiene confianza insuficiente.",
                            candidateCount = distinct.size,
                            diagnostics = timing.snapshot(),
                        )
                    }
                    val competing = distinct.drop(1).firstOrNull { other ->
                        !sameLoadedStack(best, other) &&
                            other.confidence >= best.confidence - config.automaticAmbiguityMargin
                    }
                    if (competing != null) {
                        PlateDetectionOutcome.Ambiguous(distinct.size, best.confidence, timing.snapshot())
                    } else {
                        PlateDetectionOutcome.Found(best.toDetection(mode), distinct.size, timing.snapshot(best, distinct))
                    }
                }

                PlateDetectionMode.MANUAL -> error("MANUAL does not run the geometric detector.")
            }
        } finally {
            if (traceSink !== PlateDetectionTraceSink.NO_OP) traceSink.onTrace(timing.trace())
        }
    }

    private fun selectBestAssistedCandidate(eligible: List<Candidate>): Candidate? {
        if (eligible.isEmpty()) return null
        val containing = eligible.filter { it.tapDistance <= config.maximumTapEllipseDistance }
        if (containing.isEmpty()) return null
        // Prefer candidates well-centered around the user's tap over a background/body shape
        // whose edge merely grazes the tap.
        val wellCentered = containing.filter { it.tapDistance <= 0.78 }.ifEmpty { containing }
        val strongest = wellCentered.maxWithOrNull(
            compareBy<Candidate> { it.source != PlateDetectionSource.GRADIENT_CIRCLE }
                .thenBy { it.confidence }
                .thenBy { it.edgeSupport }
                .thenByDescending { it.tapDistance },
        ) ?: return null
        // Prefer a clearly larger outer rim over an inner hub/change plate ONLY when both are
        // roughly concentric (real barbell stack) and the outer rim is geometrically competitive.
        // Non-concentric larger shapes (e.g. lifter torso/glute behind the bar) can never hijack
        // a cleanly detected plate under the tap.
        val competitiveLarger = containing.filter { candidate ->
            val centerOffset = hypot(
                candidate.center.x - strongest.center.x,
                candidate.center.y - strongest.center.y,
            )
            candidate.diameterPx >= strongest.diameterPx * 1.20 &&
                centerOffset <= candidate.diameterPx * 0.25 &&
                candidate.confidence >= strongest.confidence - 0.12 &&
                (strongest.edgeSupport <= 0.0 || candidate.edgeSupport >= strongest.edgeSupport - 0.16)
        }
        if (competitiveLarger.isNotEmpty()) {
            return competitiveLarger.maxWithOrNull(
                compareBy<Candidate> { it.diameterPx }.thenBy { it.confidence },
            )
        }
        return strongest
    }

    private fun candidatesAtThreshold(
        gray: GrayU8,
        binaryScratch: GrayU8,
        roi: Roi,
        roiGrad: RoiGradients,
        threshold: Int,
        down: Boolean,
        frame: GrayFrame,
        tap: ImagePoint?,
        timing: TimingAccumulator,
    ): List<Candidate> {
        val scanStartedNs = System.nanoTime()
        val binary = ThresholdImageOps.threshold(gray, binaryScratch, threshold, down)
        val contours = BinaryImageOps.contourExternal(binary, ConnectRule.EIGHT)
        timing.contourScanNs += System.nanoTime() - scanStartedNs
        return contours.mapNotNull { contour ->
            val refinementStartedNs = System.nanoTime()
            try {
                val points = contour.external
                if (points.size < config.minimumContourPoints ||
                    ContourOps.isTouchBorder(points, gray.width, gray.height)
                ) {
                    return@mapNotNull null
                }

                val perimeter = polygonPerimeter(points)
                val area = abs(polygonArea(points))
                if (perimeter <= 0.0 || area <= 0.0) return@mapNotNull null

                val sampled = sampleContour(points).map { point ->
                    Point2D_F64(point.x + roi.left.toDouble(), point.y + roi.top.toDouble())
                }
                val initial = fitTrimmedEllipse(sampled) ?: return@mapNotNull null
                contourEllipseCandidate(initial, sampled, perimeter, area, frame, tap, roiGrad.rimMinGrad)
            } finally {
                timing.geometricRefinementNs += System.nanoTime() - refinementStartedNs
            }
        }
    }

    /**
     * Two-pass outlier-trimmed ellipse fit on contour points so a small rack contact or shadow
     * protrusion does not pull the fitted ellipse center or axes off the true rim.
     */
    private fun fitTrimmedEllipse(points: List<Point2D_F64>): EllipseRotated_F64? {
        if (points.size < 12) return null
        val fitter = FitEllipseAlgebraic_F64()
        if (!fitter.process(points)) return null
        val first = UtilEllipse_F64.convert(fitter.ellipse, EllipseRotated_F64()) ?: return null
        if (!first.a.isFinite() || !first.b.isFinite() || first.a <= 2.0 || first.b <= 2.0) return null

        val major = max(first.a, first.b)
        val minor = min(first.a, first.b)
        val angle = if (first.a >= first.b) first.phi else first.phi + PI / 2.0
        val center = ImagePoint(first.center.x, first.center.y)
        val inliers = points.filter { pt ->
            abs(normalizedEllipseDistance(pt.x, pt.y, center, major, minor, angle) - 1.0) <= 0.14
        }
        if (inliers.size == points.size || inliers.size < max(12, (points.size * 0.65).toInt())) {
            return first
        }
        if (!fitter.process(inliers)) return first
        val second = UtilEllipse_F64.convert(fitter.ellipse, EllipseRotated_F64()) ?: return first
        if (!second.a.isFinite() || !second.b.isFinite() || second.a <= 2.0 || second.b <= 2.0) return first
        return second
    }

    /**
     * Curved-arc elliptical detector (`ARC_ELLIPSE`) resilient to simultaneous perspective tilt
     * and partial occlusions (rack uprights, bench edges, arms, or stacked rear plates).
     */
    private fun arcEllipseCandidates(
        gray: GrayU8,
        roi: Roi,
        roiGrad: RoiGradients,
        frame: GrayFrame,
        mode: PlateDetectionMode,
        tap: ImagePoint?,
        timing: TimingAccumulator,
    ): List<Candidate> {
        if (roi.width < 32 || roi.height < 32) return emptyList()
        val scanStartedNs = System.nanoTime()
        val canny: CannyEdge<GrayU8, GrayS16> = FactoryEdgeDetectors.canny(
            2,
            true,
            true,
            GrayU8::class.java,
            GrayS16::class.java,
        )
        canny.process(gray, 0.06f, 0.18f, null)
        val arcs = extractCurvedArcs(canny.contours, roi, roiGrad)
        timing.contourScanNs += System.nanoTime() - scanStartedNs
        if (arcs.isEmpty()) return emptyList()

        val refinementStartedNs = System.nanoTime()
        try {
            val frameMin = min(frame.width, frame.height).toDouble()
            val minDiameter = frameMin * config.minimumDiameterFraction
            val maxDiameter = frameMin * config.maximumDiameterFraction
            val rawHypotheses = mutableListOf<EllipseHypothesis>()

            // 1. Single long curved arcs (>= 72° span) can seed a hypothesis when one side is heavily occluded.
            for (arc in arcs) {
                if (arc.points.size < 20 || abs(arc.totalTurnRad) < 1.15) continue
                val sampled = uniformSample(arc.points, 48)
                val fit = fitAlgebraicAndValidate(sampled, frame, minDiameter, maxDiameter, tap) ?: continue
                if (medianNormalizedError(arc.points, fit) <= 0.11) {
                    rawHypotheses += fit
                }
            }

            // 2. Mutually-concave arc pairs (e.g., left & right rim arcs split by a rack upright).
            val pairLimit = min(arcs.size, MAX_ARCS_FOR_PAIRING)
            for (i in 0 until pairLimit) {
                val a = arcs[i]
                for (j in i + 1 until pairLimit) {
                    val b = arcs[j]
                    if (!arcsAreCompatible(a, b, minDiameter, maxDiameter, tap)) continue
                    val combined = uniformSample(a.points, 32) + uniformSample(b.points, 32)
                    val fit = fitAlgebraicAndValidate(combined, frame, minDiameter, maxDiameter, tap) ?: continue
                    if (medianNormalizedError(a.points, fit) <= 0.11 &&
                        medianNormalizedError(b.points, fit) <= 0.11
                    ) {
                        rawHypotheses += fit
                    }
                }
            }

            if (rawHypotheses.isEmpty()) return emptyList()

            // Deduplicate rough hypotheses, prioritize by arc consensus support (and tap proximity),
            // and refine only the strongest candidates to keep detection fast even on high-detail plates.
            val uniqueHypotheses = deduplicateHypotheses(rawHypotheses)
                .map { hyp ->
                    var consensusCount = 0
                    for (arc in arcs) {
                        if (medianNormalizedError(arc.points, hyp) <= 0.10) {
                            consensusCount += arc.points.size
                        }
                    }
                    val tapBonus = if (tap != null) {
                        val td = normalizedEllipseDistance(
                            tap.x,
                            tap.y,
                            hyp.center,
                            hyp.majorRadius,
                            hyp.minorRadius,
                            hyp.angleRadians,
                        )
                        if (td <= 1.0) 1.25 else 1.0
                    } else {
                        1.0
                    }
                    hyp to (consensusCount * tapBonus)
                }
                .sortedByDescending { it.second }
                .take(MAX_HYPOTHESES_TO_REFINE)
                .map { it.first }
            val candidates = mutableListOf<Candidate>()

            for (hyp in uniqueHypotheses) {
                // Gather consensus points from all curved arcs consistent with this ellipse.
                val consensusPts = mutableListOf<Point2D_F64>()
                for (arc in arcs) {
                    if (medianNormalizedError(arc.points, hyp) <= 0.10) {
                        consensusPts += uniformSample(arc.points, 32)
                    }
                }
                val refinedInitial = if (consensusPts.size >= 16) {
                    refineEllipseEuclidean(hyp, consensusPts) ?: hyp
                } else {
                    hyp
                }

                // Snap and verify against full-perimeter elliptical normal gradients (ignores occluded rays).
                val verified = verifyAndRefineEllipseEdges(
                    frame = frame,
                    initial = refinedInitial,
                    minDiameter = minDiameter,
                    maxDiameter = maxDiameter,
                    roiGradThreshold = max(roiGrad.rimMinGrad, roiGrad.edgeThreshold * 0.24),
                ) ?: continue

                val minSupport = if (mode == PlateDetectionMode.AUTO) 0.56 else 0.42
                val minSectors = if (mode == PlateDetectionMode.AUTO) 8 else 5
                val minAlignment = if (mode == PlateDetectionMode.AUTO) 0.78 else 0.70
                if (verified.edgeSupport < minSupport ||
                    verified.coveredSectors < minSectors ||
                    verified.edgeAlignment < minAlignment ||
                    verified.conditioningRatio < 0.12
                ) {
                    continue
                }

                val tapDistance = tap?.let {
                    normalizedEllipseDistance(
                        it.x,
                        it.y,
                        verified.ellipse.center,
                        verified.ellipse.majorRadius,
                        verified.ellipse.minorRadius,
                        verified.ellipse.angleRadians,
                    )
                } ?: Double.POSITIVE_INFINITY
                if (tap != null && tapDistance > config.maximumTapEllipseDistance) continue

                val major = verified.ellipse.majorRadius * 2.0
                val minor = verified.ellipse.minorRadius * 2.0
                val perspectiveRatio = (minor / major).coerceIn(0.0, 1.0)
                if (perspectiveRatio < config.minimumPerspectiveRatioForDetection) continue

                val supportScore = (verified.edgeSupport / 0.85).coerceIn(0.0, 1.0)
                val sectorScore = (verified.coveredSectors / 10.0).coerceIn(0.0, 1.0)
                val alignScore = ((verified.edgeAlignment - 0.55) / 0.40).coerceIn(0.0, 1.0)
                val residualScore = (1.0 - verified.medianResidualPx / max(2.2, verified.ellipse.minorRadius * 0.055))
                    .coerceIn(0.0, 1.0)
                val sizeScore = diameterSizeScore(major, frameMin)
                val hubBonus = 0.04 * measureConcentricHubScore(
                    frame = frame,
                    ellipse = verified.ellipse,
                    minHubGrad = max(7.0, roiGrad.rimMinGrad * 1.15),
                )

                val confidence = (
                    0.34 * supportScore +
                        0.24 * sectorScore +
                        0.20 * alignScore +
                        0.14 * residualScore +
                        0.08 * sizeScore +
                        hubBonus
                    ).coerceIn(0.0, 1.0)

                candidates += Candidate(
                    center = verified.ellipse.center,
                    diameterPx = major,
                    confidence = confidence,
                    perspectiveRatio = perspectiveRatio,
                    majorAxisPx = major,
                    minorAxisPx = minor,
                    angleRadians = verified.ellipse.angleRadians,
                    tapDistance = tapDistance,
                    source = PlateDetectionSource.ARC_ELLIPSE,
                    edgeSupport = verified.edgeSupport,
                    edgeAlignment = verified.edgeAlignment,
                    coveredSectors = verified.coveredSectors,
                )
            }
            return candidates
        } finally {
            timing.geometricRefinementNs += System.nanoTime() - refinementStartedNs
        }
    }

    private fun extractCurvedArcs(
        contours: List<boofcv.alg.feature.detect.edge.EdgeContour>,
        roi: Roi,
        roiGrad: RoiGradients,
    ): List<CurvedArc> {
        val result = mutableListOf<CurvedArc>()
        for (contour in contours) {
            for (segment in contour.segments) {
                val raw = segment.points
                if (raw.size < 10) continue
                splitSegmentIntoCurvedArcs(raw, roi, roiGrad, result)
            }
        }
        return result
            .sortedByDescending { it.points.size * it.meanGradient }
            .take(MAX_ARCS_RETAINED)
    }

    private fun splitSegmentIntoCurvedArcs(
        raw: List<Point2D_I32>,
        roi: Roi,
        roiGrad: RoiGradients,
        output: MutableList<CurvedArc>,
    ) {
        val step = 2
        val sampled = ArrayList<Point2D_I32>((raw.size / step) + 2)
        var idx = 0
        while (idx < raw.size) {
            sampled += raw[idx]
            idx += step
        }
        if (sampled.size < 6) return

        // Compute corner turning angles using incoming vs outgoing chords (k=3 steps ≈ 6 px).
        // Unlike smoothed tangent differences, incoming-vs-outgoing chord angle preserves the full
        // ~90° jump at rack/plate T-junctions and stacked-plate cusps.
        val count = sampled.size
        val k = 3
        val turnAngles = DoubleArray(count)
        for (i in k until count - k) {
            val prev = sampled[i - k]
            val curr = sampled[i]
            val next = sampled[i + k]
            val inAngle = atan2((curr.y - prev.y).toDouble(), (curr.x - prev.x).toDouble())
            val outAngle = atan2((next.y - curr.y).toDouble(), (next.x - curr.x).toDouble())
            turnAngles[i] = wrapAngle(outAngle - inAngle)
        }

        // Also detect straight-line runs (rack uprights, bench edges) so they are excluded before
        // ellipse fitting rather than remaining glued onto the ends of a curved plate rim.
        val isStraight = BooleanArray(count)
        val straightRunMin = 5 // >= 10 px straight segment
        var runStart = -1
        for (i in k until count - k) {
            if (abs(turnAngles[i]) < 0.08) {
                if (runStart < 0) runStart = i
            } else {
                if (runStart >= 0 && i - runStart >= straightRunMin) {
                    for (j in runStart until i) isStraight[j] = true
                }
                runStart = -1
            }
        }
        if (runStart >= 0 && (count - k) - runStart >= straightRunMin) {
            for (j in runStart until count - k) isStraight[j] = true
        }

        var start = -1
        var dominantSign = 0
        var oppositeStreak = 0
        fun flush(endInclusive: Int) {
            if (start >= 0 && endInclusive - start + 1 >= 6) {
                buildCurvedArc(sampled, start, endInclusive, roi, roiGrad)?.let(output::add)
            }
            start = -1
            dominantSign = 0
            oppositeStreak = 0
        }

        for (i in 0 until count) {
            if (isStraight[i]) {
                flush(i - 1)
                continue
            }
            val turn = turnAngles[i]
            val absTurn = abs(turn)
            // Local maximum above ~30° marks a sharp corner (rack upright meeting plate rim).
            val sharpCorner = i in k until count - k &&
                absTurn > 0.52 &&
                absTurn >= abs(turnAngles[i - 1]) &&
                absTurn >= abs(turnAngles[i + 1])
            if (sharpCorner) {
                flush(i - 1)
                continue
            }
            if (start < 0) start = i
            val sign = when {
                turn > 0.08 -> 1
                turn < -0.08 -> -1
                else -> 0
            }
            if (sign != 0) {
                if (dominantSign == 0) {
                    dominantSign = sign
                } else if (sign != dominantSign) {
                    oppositeStreak++
                    if (oppositeStreak >= 2) {
                        flush(i - 2)
                        start = i
                        dominantSign = sign
                        oppositeStreak = 0
                    }
                } else {
                    oppositeStreak = 0
                }
            }
        }
        flush(count - 1)
    }

    private fun buildCurvedArc(
        sampled: List<Point2D_I32>,
        startIdx: Int,
        endIdx: Int,
        roi: Roi,
        roiGrad: RoiGradients,
    ): CurvedArc? {
        val len = endIdx - startIdx + 1
        if (len < 6) return null
        val pStart = sampled[startIdx]
        val pEnd = sampled[endIdx]
        val chordDx = (pEnd.x - pStart.x).toDouble()
        val chordDy = (pEnd.y - pStart.y).toDouble()
        val chord = hypot(chordDx, chordDy)
        // Closed loops have chord ~0 while still being strongly curved; handle them cleanly.
        val isNearlyClosed = chord < 8.0 && len >= 14

        val pts = ArrayList<Point2D_F64>(len)
        var minX = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        var sumX = 0.0
        var sumY = 0.0
        var gradSum = 0.0
        var maxSignedSagitta = 0.0
        var maxAbsSagitta = 0.0
        val chordNormX = if (chord > 1e-6) -chordDy / chord else 0.0
        val chordNormY = if (chord > 1e-6) chordDx / chord else 0.0

        for (i in startIdx..endIdx) {
            val pt = sampled[i]
            val gx = pt.x + roi.left.toDouble()
            val gy = pt.y + roi.top.toDouble()
            pts += Point2D_F64(gx, gy)
            if (gx < minX) minX = gx
            if (gx > maxX) maxX = gx
            if (gy < minY) minY = gy
            if (gy > maxY) maxY = gy
            sumX += gx
            sumY += gy
            if (pt.x in 1 until roi.width - 1 && pt.y in 1 until roi.height - 1) {
                gradSum += roiGrad.magnitude[pt.y * roi.width + pt.x]
            }
            if (!isNearlyClosed && chord > 1e-6) {
                val signedDist = (pt.x - pStart.x) * chordNormX + (pt.y - pStart.y) * chordNormY
                if (abs(signedDist) > maxAbsSagitta) {
                    maxAbsSagitta = abs(signedDist)
                    maxSignedSagitta = signedDist
                }
            }
        }

        // Accumulate total turning angle across chord steps.
        var totalTurn = 0.0
        var prevAngle: Double? = null
        for (i in startIdx + 1..endIdx) {
            val a = sampled[i - 1]
            val b = sampled[i]
            val ang = atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())
            if (prevAngle != null) totalTurn += wrapAngle(ang - prevAngle)
            prevAngle = ang
        }

        if (!isNearlyClosed) {
            // Reject straight rack uprights / bench rails.
            if (chord < 8.0 || abs(totalTurn) < 0.22 || maxAbsSagitta / chord < 0.024) return null
        } else if (abs(totalTurn) < 1.2) {
            return null
        }

        val midPt = pts[pts.size / 2]
        val centroid = ImagePoint(sumX / len, sumY / len)
        // Direction pointing from the arc midpoint toward its concave interior.
        val inwardDir = if (isNearlyClosed) {
            val dx = centroid.x - midPt.x
            val dy = centroid.y - midPt.y
            val d = hypot(dx, dy)
            if (d > 1e-6) ImagePoint(dx / d, dy / d) else ImagePoint(0.0, 0.0)
        } else {
            val sign = if (maxSignedSagitta >= 0.0) -1.0 else 1.0
            ImagePoint(chordNormX * sign, chordNormY * sign)
        }

        return CurvedArc(
            points = pts,
            midpoint = midPt,
            inwardNormal = inwardDir,
            minX = minX,
            maxX = maxX,
            minY = minY,
            maxY = maxY,
            totalTurnRad = totalTurn,
            meanGradient = gradSum / len,
        )
    }

    private fun arcsAreCompatible(
        a: CurvedArc,
        b: CurvedArc,
        minDiameter: Double,
        maxDiameter: Double,
        tap: ImagePoint?,
    ): Boolean {
        val combW = max(a.maxX, b.maxX) - min(a.minX, b.minX)
        val combH = max(a.maxY, b.maxY) - min(a.minY, b.minY)
        val combSpan = max(combW, combH)
        if (combSpan < minDiameter * 0.45 || combSpan > maxDiameter * 1.15) return false

        if (tap != null) {
            val midX = 0.5 * (min(a.minX, b.minX) + max(a.maxX, b.maxX))
            val midY = 0.5 * (min(a.minY, b.minY) + max(a.maxY, b.maxY))
            if (hypot(midX - tap.x, midY - tap.y) > max(combSpan, minDiameter) * 0.90) return false
        }

        // Mutual concavity check: each arc's midpoint must lie on the concave interior side of the other.
        val abX = b.midpoint.x - a.midpoint.x
        val abY = b.midpoint.y - a.midpoint.y
        val dist = hypot(abX, abY)
        if (dist < minDiameter * 0.25) return false
        val dotA = (abX * a.inwardNormal.x + abY * a.inwardNormal.y) / dist
        val dotB = (-abX * b.inwardNormal.x - abY * b.inwardNormal.y) / dist
        return dotA > 0.12 && dotB > 0.12
    }

    private fun fitAlgebraicAndValidate(
        points: List<Point2D_F64>,
        frame: GrayFrame,
        minDiameter: Double,
        maxDiameter: Double,
        tap: ImagePoint?,
    ): EllipseHypothesis? {
        if (points.size < 10) return null
        val fitter = FitEllipseAlgebraic_F64()
        if (!fitter.process(points)) return null
        val rotated = UtilEllipse_F64.convert(fitter.ellipse, EllipseRotated_F64()) ?: return null
        return toValidatedHypothesis(rotated, frame, minDiameter, maxDiameter, tap)
    }

    private fun refineEllipseEuclidean(
        initial: EllipseHypothesis,
        points: List<Point2D_F64>,
    ): EllipseHypothesis? {
        if (points.size < 10) return null
        val start = EllipseRotated_F64(
            initial.center.x,
            initial.center.y,
            initial.majorRadius,
            initial.minorRadius,
            initial.angleRadians,
        )
        val refiner = RefineEllipseEuclideanLeastSquares_F64().apply {
            setMaxIterations(8)
        }
        val refined = if (refiner.refine(start, points)) refiner.found else start
        if (!refined.a.isFinite() || !refined.b.isFinite() || refined.a <= 2.0 || refined.b <= 2.0 ||
            !refined.center.x.isFinite() || !refined.center.y.isFinite() || !refined.phi.isFinite()
        ) return null
        val majorR = max(refined.a, refined.b)
        val minorR = min(refined.a, refined.b)
        val angle = if (refined.a >= refined.b) refined.phi else refined.phi + PI / 2.0
        return EllipseHypothesis(ImagePoint(refined.center.x, refined.center.y), majorR, minorR, angle)
    }

    private fun toValidatedHypothesis(
        rotated: EllipseRotated_F64,
        frame: GrayFrame,
        minDiameter: Double,
        maxDiameter: Double,
        tap: ImagePoint?,
    ): EllipseHypothesis? {
        if (!rotated.a.isFinite() || !rotated.b.isFinite() || rotated.a <= 2.0 || rotated.b <= 2.0 ||
            !rotated.center.x.isFinite() || !rotated.center.y.isFinite() || !rotated.phi.isFinite()
        ) return null
        val majorR = max(rotated.a, rotated.b)
        val minorR = min(rotated.a, rotated.b)
        val angle = if (rotated.a >= rotated.b) rotated.phi else rotated.phi + PI / 2.0
        val major = majorR * 2.0
        val minor = minorR * 2.0
        if (major !in minDiameter..maxDiameter) return null
        if (minor / major < config.minimumPerspectiveRatioForDetection) return null
        val center = ImagePoint(rotated.center.x, rotated.center.y)
        if (!isEllipseWithinFrame(center, majorR, minorR, angle, frame, edgeTolerancePx = 3.0)) return null
        if (tap != null) {
            val tapDist = normalizedEllipseDistance(tap.x, tap.y, center, majorR, minorR, angle)
            if (tapDist > config.maximumTapEllipseDistance) return null
        }
        return EllipseHypothesis(center, majorR, minorR, angle)
    }

    private fun isEllipseWithinFrame(
        center: ImagePoint,
        majorRadius: Double,
        minorRadius: Double,
        angleRadians: Double,
        frame: GrayFrame,
        edgeTolerancePx: Double = 2.0,
    ): Boolean {
        val c = cos(angleRadians)
        val s = sin(angleRadians)
        val extentX = hypot(majorRadius * c, minorRadius * s)
        val extentY = hypot(majorRadius * s, minorRadius * c)
        return center.x - extentX >= -edgeTolerancePx &&
            center.x + extentX <= frame.width - 1.0 + edgeTolerancePx &&
            center.y - extentY >= -edgeTolerancePx &&
            center.y + extentY <= frame.height - 1.0 + edgeTolerancePx
    }

    private fun verifyAndRefineEllipseEdges(
        frame: GrayFrame,
        initial: EllipseHypothesis,
        minDiameter: Double,
        maxDiameter: Double,
        roiGradThreshold: Double,
    ): VerifiedEllipse? {
        var current = initial
        // 2 passes: pass 0 snaps sub-pixel rim points & refits Euclidean ellipse; pass 1 scores final fit.
        for (pass in 0..1) {
            val band = if (pass == 0) {
                max(3.0, min(7.0, current.minorRadius * 0.13))
            } else {
                max(2.5, min(5.0, current.minorRadius * 0.08))
            }
            val scan = scanEllipticalRimEdges(frame, current, band, roiGradThreshold) ?: return null
            if (pass == 0) {
                if (scan.inlierPoints.size >= 16 && scan.coveredSectors >= 5) {
                    val fitted = fitWeightedAndRefine(current, scan.inlierPoints, scan.inlierWeights)
                    if (fitted != null) {
                        val major = fitted.majorRadius * 2.0
                        val ratio = fitted.minorRadius / fitted.majorRadius
                        if (major in minDiameter..maxDiameter &&
                            ratio >= config.minimumPerspectiveRatioForDetection &&
                            isEllipseWithinFrame(
                                fitted.center,
                                fitted.majorRadius,
                                fitted.minorRadius,
                                fitted.angleRadians,
                                frame,
                                edgeTolerancePx = 2.0,
                            )
                        ) {
                            current = fitted
                        }
                    }
                }
            } else {
                if (!isEllipseWithinFrame(
                        current.center,
                        current.majorRadius,
                        current.minorRadius,
                        current.angleRadians,
                        frame,
                        edgeTolerancePx = 2.0,
                    )
                ) {
                    return null
                }
                return VerifiedEllipse(
                    ellipse = current,
                    edgeSupport = scan.support,
                    edgeAlignment = scan.meanAlignment,
                    coveredSectors = scan.coveredSectors,
                    medianResidualPx = scan.medianResidualPx,
                    conditioningRatio = scan.conditioningRatio,
                )
            }
        }
        return null
    }

    private fun fitWeightedAndRefine(
        prior: EllipseHypothesis,
        points: List<Point2D_F64>,
        weights: DoubleArray,
    ): EllipseHypothesis? {
        val weighted = FitEllipseWeightedAlgebraic_F64()
        val start = if (weighted.process(points, weights)) {
            val conv = UtilEllipse_F64.convert(weighted.ellipse, EllipseRotated_F64())
            if (conv != null && conv.a.isFinite() && conv.b.isFinite() && conv.a > 2.0 && conv.b > 2.0) {
                val maj = max(conv.a, conv.b)
                val minR = min(conv.a, conv.b)
                val ang = if (conv.a >= conv.b) conv.phi else conv.phi + PI / 2.0
                EllipseHypothesis(ImagePoint(conv.center.x, conv.center.y), maj, minR, ang)
            } else prior
        } else prior
        return refineEllipseEuclidean(start, points) ?: start
    }

    private fun scanEllipticalRimEdges(
        frame: GrayFrame,
        ellipse: EllipseHypothesis,
        searchBand: Double,
        minGrad: Double,
    ): RimEdgeScan? {
        val samples = 48
        val cosPhi = cos(ellipse.angleRadians)
        val sinPhi = sin(ellipse.angleRadians)
        val a = ellipse.majorRadius
        val b = ellipse.minorRadius
        val cx = ellipse.center.x
        val cy = ellipse.center.y

        data class Hit(
            val rayIndex: Int,
            val sector: Int,
            val point: Point2D_F64,
            val normalX: Double,
            val normalY: Double,
            val offsetPx: Double,
            val signedGrad: Double,
            val alignment: Double,
        )

        val rawHits = ArrayList<Hit>(samples)
        var posSum = 0.0
        var negSum = 0.0

        for (i in 0 until samples) {
            val t = 2.0 * PI * i / samples
            val cosT = cos(t)
            val sinT = sin(t)
            val lx = a * cosT
            val ly = b * sinT
            val px = cx + lx * cosPhi - ly * sinPhi
            val py = cy + lx * sinPhi + ly * cosPhi
            // True outward normal of rotated ellipse: R(phi) * normalize(b*cosT, a*sinT).
            val nLocalX = b * cosT
            val nLocalY = a * sinT
            val nLen = hypot(nLocalX, nLocalY).coerceAtLeast(1e-9)
            val nuX = nLocalX / nLen
            val nuY = nLocalY / nLen
            val nx = nuX * cosPhi - nuY * sinPhi
            val ny = nuX * sinPhi + nuY * cosPhi

            val steps = (2.0 * searchBand).roundToInt().coerceAtLeast(2)
            var bestScore = 0.0
            var bestIdx = -1
            var bestSigned = 0.0
            var bestAlign = 0.0
            val grads = DoubleArray(steps + 1)
            val offsets = DoubleArray(steps + 1)

            for (s in 0..steps) {
                val off = -searchBand + (2.0 * searchBand) * s / steps
                offsets[s] = off
                val sx = px + off * nx
                val sy = py + off * ny
                val left = sampleBilinear(frame, sx - 1.0, sy)
                if (left.isNaN()) continue
                val right = sampleBilinear(frame, sx + 1.0, sy)
                if (right.isNaN()) continue
                val up = sampleBilinear(frame, sx, sy - 1.0)
                if (up.isNaN()) continue
                val down = sampleBilinear(frame, sx, sy + 1.0)
                if (down.isNaN()) continue
                val gx = right - left
                val gy = down - up
                val magSq = gx * gx + gy * gy
                if (magSq < minGrad * minGrad) continue
                val mag = sqrt(magSq)
                val g = gx * nx + gy * ny
                val align = abs(g) / mag
                if (align < 0.68) continue
                grads[s] = g
                val normDist = off / searchBand
                val score = abs(g) * align * (1.0 - 0.15 * normDist * normDist)
                if (score > bestScore) {
                    bestScore = score
                    bestIdx = s
                    bestSigned = g
                    bestAlign = align
                }
            }
            if (bestIdx < 0) continue
            var refinedOff = offsets[bestIdx]
            if (bestIdx in 1 until steps) {
                val g0 = abs(grads[bestIdx - 1])
                val g1 = abs(grads[bestIdx])
                val g2 = abs(grads[bestIdx + 1])
                val denom = g0 - 2.0 * g1 + g2
                if (denom < -1e-6) {
                    val stepSize = (2.0 * searchBand) / steps
                    val shift = (0.5 * (g0 - g2) / denom).coerceIn(-0.5, 0.5) * stepSize
                    refinedOff = offsets[bestIdx] + shift
                }
            }
            val sector = (i * 12) / samples
            rawHits += Hit(
                rayIndex = i,
                sector = sector,
                point = Point2D_F64(px + refinedOff * nx, py + refinedOff * ny),
                normalX = nx,
                normalY = ny,
                offsetPx = abs(refinedOff),
                signedGrad = bestSigned,
                alignment = bestAlign,
            )
            if (bestSigned > 0.0) posSum += abs(bestSigned) else negSum += abs(bestSigned)
        }

        if (rawHits.isEmpty()) return null
        val wantPositive = posSum >= negSum
        val dominantHits = rawHits.filter { if (wantPositive) it.signedGrad > 0.0 else it.signedGrad < 0.0 }
        if (dominantHits.size < 8) return null

        val inlierTol = max(2.0, b * 0.055)
        // Support split gym backgrounds (e.g. bright wall above / dark rubber floor below) by
        // retaining opposite-polarity rim hits ONLY when they form coherent contiguous angular
        // arcs (>= 3 rays with tight normal alignment and low offset), rejecting isolated clutter.
        val minorityMap = arrayOfNulls<Hit>(samples)
        var minorityCandidates = 0
        for (hit in rawHits) {
            val isMinority = if (wantPositive) hit.signedGrad < 0.0 else hit.signedGrad > 0.0
            if (isMinority && hit.alignment >= 0.76 && hit.offsetPx <= inlierTol) {
                minorityMap[hit.rayIndex] = hit
                minorityCandidates++
            }
        }
        val coherentMinority = if (minorityCandidates >= 3) {
            val visited = BooleanArray(samples)
            val accepted = ArrayList<Hit>(minorityCandidates)
            for (start in 0 until samples) {
                if (minorityMap[start] == null || visited[start]) continue
                val cluster = ArrayList<Hit>()
                val queue = ArrayDeque<Int>()
                queue.add(start)
                visited[start] = true
                while (queue.isNotEmpty()) {
                    val idx = queue.removeFirst()
                    minorityMap[idx]?.let(cluster::add)
                    for (step in intArrayOf(-2, -1, 1, 2)) {
                        val nb = (idx + step + samples) % samples
                        if (minorityMap[nb] != null && !visited[nb]) {
                            visited[nb] = true
                            queue.add(nb)
                        }
                    }
                }
                if (cluster.size >= 3) accepted.addAll(cluster)
            }
            accepted
        } else {
            emptyList()
        }
        val polFiltered = if (coherentMinority.isEmpty()) dominantHits else dominantHits + coherentMinority
        if (polFiltered.size < 10) return null

        val inliers = polFiltered.filter { it.offsetPx <= inlierTol }.ifEmpty { polFiltered }
        val sectors = BooleanArray(12)
        var hxx = 0.0
        var hxy = 0.0
        var hyy = 0.0
        var alignSum = 0.0
        val residuals = DoubleArray(inliers.size)
        val pts = ArrayList<Point2D_F64>(inliers.size)
        val weights = DoubleArray(inliers.size)

        inliers.forEachIndexed { idx, hit ->
            sectors[hit.sector] = true
            hxx += hit.normalX * hit.normalX
            hxy += hit.normalX * hit.normalY
            hyy += hit.normalY * hit.normalY
            alignSum += hit.alignment
            residuals[idx] = hit.offsetPx
            pts += hit.point
            weights[idx] = abs(hit.signedGrad) * hit.alignment
        }
        residuals.sort()
        val medianRes = residuals[residuals.size / 2]

        // Eigenvalue ratio of the 2x2 normal-equation matrix H verifies conditioning in BOTH axes.
        val traceHalf = 0.5 * (hxx + hyy)
        val disc = hypot(0.5 * (hxx - hyy), hxy)
        val lamMax = (traceHalf + disc).coerceAtLeast(1e-9)
        val lamMin = (traceHalf - disc).coerceAtLeast(0.0)

        return RimEdgeScan(
            inlierPoints = pts,
            inlierWeights = weights,
            support = inliers.size.toDouble() / samples,
            meanAlignment = alignSum / inliers.size,
            coveredSectors = sectors.count { it },
            medianResidualPx = medianRes,
            conditioningRatio = lamMin / lamMax,
        )
    }

    /** Gentle concentric axle/sleeve collar check to favor the true front-plate center on stacked plates. */
    private fun measureConcentricHubScore(
        frame: GrayFrame,
        ellipse: EllipseHypothesis,
        minHubGrad: Double = 14.0,
    ): Double {
        val a = ellipse.majorRadius
        val b = ellipse.minorRadius
        if (b < 20.0) return 0.0
        val cosPhi = cos(ellipse.angleRadians)
        val sinPhi = sin(ellipse.angleRadians)
        val hubFractions = doubleArrayOf(0.14, 0.19)
        var best = 0.0
        for (frac in hubFractions) {
            val ha = a * frac
            val hb = b * frac
            if (hb < 3.0) continue
            var hits = 0
            val samples = 24
            for (i in 0 until samples) {
                val t = 2.0 * PI * i / samples
                val cosT = cos(t)
                val sinT = sin(t)
                val lx = ha * cosT
                val ly = hb * sinT
                val px = ellipse.center.x + lx * cosPhi - ly * sinPhi
                val py = ellipse.center.y + lx * sinPhi + ly * cosPhi
                val nLocalX = hb * cosT
                val nLocalY = ha * sinT
                val nLen = hypot(nLocalX, nLocalY).coerceAtLeast(1e-9)
                val nx = (nLocalX / nLen) * cosPhi - (nLocalY / nLen) * sinPhi
                val ny = (nLocalX / nLen) * sinPhi + (nLocalY / nLen) * cosPhi
                val left = sampleBilinear(frame, px - 1.0, py)
                if (left.isNaN()) continue
                val right = sampleBilinear(frame, px + 1.0, py)
                if (right.isNaN()) continue
                val up = sampleBilinear(frame, px, py - 1.0)
                if (up.isNaN()) continue
                val down = sampleBilinear(frame, px, py + 1.0)
                if (down.isNaN()) continue
                val gx = right - left
                val gy = down - up
                val magSq = gx * gx + gy * gy
                if (magSq >= minHubGrad * minHubGrad) {
                    val mag = sqrt(magSq)
                    if (abs(gx * nx + gy * ny) / mag >= 0.72) {
                        hits++
                    }
                }
            }
            val score = hits.toDouble() / samples
            if (score > best) best = score
        }
        return best
    }

    private fun deduplicateHypotheses(hypotheses: List<EllipseHypothesis>): List<EllipseHypothesis> {
        val kept = mutableListOf<EllipseHypothesis>()
        for (h in hypotheses) {
            val duplicate = kept.any { existing ->
                val centerDist = hypot(existing.center.x - h.center.x, existing.center.y - h.center.y)
                val tol = max(6.0, max(existing.majorRadius, h.majorRadius) * 0.14)
                val majDiff = abs(existing.majorRadius - h.majorRadius) / max(existing.majorRadius, h.majorRadius)
                val minDiff = abs(existing.minorRadius - h.minorRadius) / max(existing.minorRadius, h.minorRadius)
                centerDist <= tol && majDiff <= 0.14 && minDiff <= 0.16
            }
            if (!duplicate) kept += h
        }
        return kept
    }

    private fun medianNormalizedError(points: List<Point2D_F64>, hyp: EllipseHypothesis): Double {
        if (points.isEmpty()) return Double.POSITIVE_INFINITY
        val errors = DoubleArray(points.size) { i ->
            val p = points[i]
            abs(
                normalizedEllipseDistance(
                    p.x,
                    p.y,
                    hyp.center,
                    hyp.majorRadius,
                    hyp.minorRadius,
                    hyp.angleRadians,
                ) - 1.0,
            )
        }
        errors.sort()
        return errors[errors.size / 2]
    }

    private fun uniformSample(points: List<Point2D_F64>, maxCount: Int): List<Point2D_F64> {
        if (points.size <= maxCount) return points
        val out = ArrayList<Point2D_F64>(maxCount)
        val step = (points.size - 1).toDouble() / (maxCount - 1).coerceAtLeast(1)
        for (i in 0 until maxCount) {
            out += points[(i * step).roundToInt().coerceIn(0, points.lastIndex)]
        }
        return out
    }

    private fun computeRoiGradients(frame: GrayFrame, roi: Roi): RoiGradients {
        val size = roi.width * roi.height
        val gradientX = IntArray(size)
        val gradientY = IntArray(size)
        val magnitude = IntArray(size)
        val histogram = IntArray(1_445)
        val lumaHistogram = IntArray(256)
        val framePixels = frame.pixels
        val frameW = frame.width
        val roiW = roi.width
        for (localY in 1 until roi.height - 1) {
            val y = roi.top + localY
            val rowAbove = (y - 1) * frameW
            val rowMid = y * frameW
            val rowBelow = (y + 1) * frameW
            val roiRow = localY * roiW
            for (localX in 1 until roiW - 1) {
                val x = roi.left + localX
                val tl = framePixels[rowAbove + x - 1].toInt() and 0xFF
                val tc = framePixels[rowAbove + x].toInt() and 0xFF
                val tr = framePixels[rowAbove + x + 1].toInt() and 0xFF
                val ml = framePixels[rowMid + x - 1].toInt() and 0xFF
                val mc = framePixels[rowMid + x].toInt() and 0xFF
                val mr = framePixels[rowMid + x + 1].toInt() and 0xFF
                val bl = framePixels[rowBelow + x - 1].toInt() and 0xFF
                val bc = framePixels[rowBelow + x].toInt() and 0xFF
                val br = framePixels[rowBelow + x + 1].toInt() and 0xFF
                lumaHistogram[mc]++
                val gx = -tl + tr - (ml shl 1) + (mr shl 1) - bl + br
                val gy = -tl - (tc shl 1) - tr + bl + (bc shl 1) + br
                val index = roiRow + localX
                val value = sqrt((gx * gx + gy * gy).toDouble()).roundToInt().coerceIn(0, histogram.lastIndex)
                gradientX[index] = gx
                gradientY[index] = gy
                magnitude[index] = value
                histogram[value]++
            }
        }
        val lumaP2 = histogramQuantile(lumaHistogram, 0.02)
        val lumaP98 = histogramQuantile(lumaHistogram, 0.98)
        val lumaRange = (lumaP98 - lumaP2).coerceAtLeast(0)
        val minSobelFloor = if (lumaRange >= 90) 38 else (lumaRange * 0.42).roundToInt().coerceIn(16, 38)
        val edgeThreshold = histogramQuantile(histogram, 0.86).coerceAtLeast(minSobelFloor)
        val rimMinGrad = if (lumaRange >= 90) 12.0 else (lumaRange * 0.13).coerceIn(5.5, 12.0)
        return RoiGradients(gradientX, gradientY, magnitude, edgeThreshold, lumaRange, rimMinGrad)
    }

    /** Last-resort gradient-normal circle voting when fragmented edges prevent elliptical arc fitting. */
    private fun assistedCircleCandidates(
        frame: GrayFrame,
        roi: Roi,
        roiGrad: RoiGradients,
        tap: ImagePoint,
        timing: TimingAccumulator,
    ): List<Candidate> {
        val scanStartedNs = System.nanoTime()
        val gradientX = roiGrad.gradientX
        val gradientY = roiGrad.gradientY
        val magnitude = roiGrad.magnitude
        val edgeThreshold = roiGrad.edgeThreshold
        val frameMinimum = min(frame.width, frame.height).toDouble()
        val minimumRadius = (frameMinimum * config.minimumDiameterFraction / 2.0).roundToInt().coerceAtLeast(12)
        val maximumRadius = (frameMinimum * config.maximumDiameterFraction / 2.0).roundToInt()
            .coerceAtMost(min(roi.width, roi.height) / 2 - 2)
        if (maximumRadius <= minimumRadius) return emptyList()
        val radiusStep = ((maximumRadius - minimumRadius) / 42).coerceAtLeast(3)
        val votes = IntArray(roi.width * roi.height)
        for (localY in 2 until roi.height - 2 step 2) {
            for (localX in 2 until roi.width - 2 step 2) {
                val index = localY * roi.width + localX
                val mag = magnitude[index]
                if (mag < edgeThreshold) continue
                val unitX = gradientX[index] / mag.toDouble()
                val unitY = gradientY[index] / mag.toDouble()
                var radius = minimumRadius
                while (radius <= maximumRadius) {
                    voteCircleCenter(localX, localY, unitX, unitY, radius, roi, tap, votes)
                    voteCircleCenter(localX, localY, -unitX, -unitY, radius, roi, tap, votes)
                    radius += radiusStep
                }
            }
        }
        val peaks = mutableListOf<Int>()
        votes.indices.asSequence()
            .filter { votes[it] > 0 }
            .sortedByDescending { votes[it] }
            .take(1_200)
            .forEach { candidate ->
                if (peaks.size >= 40) return@forEach
                val x = candidate % roi.width
                val y = candidate / roi.width
                if (peaks.none { existing ->
                        hypot(
                            (existing % roi.width - x).toDouble(),
                            (existing / roi.width - y).toDouble(),
                        ) < 8.0
                    }
                ) {
                    peaks += candidate
                }
            }
        timing.contourScanNs += System.nanoTime() - scanStartedNs

        val refinementStartedNs = System.nanoTime()
        try {
            return peaks.mapNotNull { peak ->
                val centerX = peak % roi.width
                val centerY = peak / roi.width
                val globalCenter = ImagePoint((centerX + roi.left).toDouble(), (centerY + roi.top).toDouble())
                var bestRadius = 0
                var bestSupport = 0.0
                var bestAlignment = 0.0
                var bestSectors = 0
                var radius = minimumRadius
                val tapDx = globalCenter.x - tap.x
                val tapDy = globalCenter.y - tap.y
                val tapDistSq = tapDx * tapDx + tapDy * tapDy
                while (radius <= maximumRadius) {
                    val maxTapDist = radius * GRADIENT_CIRCLE_MAX_TAP_DISTANCE
                    if (globalCenter.x - radius < -2.0 ||
                        globalCenter.x + radius > frame.width - 1.0 + 2.0 ||
                        globalCenter.y - radius < -2.0 ||
                        globalCenter.y + radius > frame.height - 1.0 + 2.0 ||
                        tapDistSq > maxTapDist * maxTapDist
                    ) {
                        radius += 2
                        continue
                    }
                    var supported = 0
                    var posHits = 0
                    var negHits = 0
                    var alignmentSum = 0.0
                    var sectorPosMask = 0
                    var sectorNegMask = 0
                    val samples = 96
                    for (sample in 0 until samples) {
                        val radialX = COS_96[sample]
                        val radialY = SIN_96[sample]
                        var bestMagnitude = 0
                        var bestIndex = -1
                        for (offset in -2..2) {
                            val x = (centerX + radialX * (radius + offset)).roundToInt()
                            val y = (centerY + radialY * (radius + offset)).roundToInt()
                            if (x !in 1 until roi.width - 1 || y !in 1 until roi.height - 1) continue
                            val index = y * roi.width + x
                            if (magnitude[index] > bestMagnitude) {
                                bestMagnitude = magnitude[index]
                                bestIndex = index
                            }
                        }
                        if (bestMagnitude >= edgeThreshold && bestIndex >= 0) {
                            val invMag = 1.0 / magnitude[bestIndex].coerceAtLeast(1).toDouble()
                            val signedDot = (gradientX[bestIndex] * radialX + gradientY[bestIndex] * radialY) * invMag
                            val align = abs(signedDot)
                            if (align >= 0.55) {
                                supported++
                                alignmentSum += align
                                val sectorBit = 1 shl ((sample * 12) / samples)
                                if (signedDot >= 0.0) {
                                    posHits++
                                    sectorPosMask = sectorPosMask or sectorBit
                                } else {
                                    negHits++
                                    sectorNegMask = sectorNegMask or sectorBit
                                }
                            }
                        }
                    }
                    val dominantHits = max(posHits, negHits)
                    val polarityConsistency = if (supported == 0) 0.0 else dominantHits.toDouble() / supported
                    val coveredSectors = Integer.bitCount(if (posHits >= negHits) sectorPosMask else sectorNegMask)
                    val support = dominantHits / samples.toDouble()
                    val alignment = if (supported == 0) 0.0 else alignmentSum / supported
                    val score = support * 0.72 + alignment * 0.28
                    if (polarityConsistency >= 0.65 && coveredSectors >= 6 &&
                        score > bestSupport * 0.72 + bestAlignment * 0.28
                    ) {
                        bestRadius = radius
                        bestSupport = support
                        bestAlignment = alignment
                        bestSectors = coveredSectors
                    }
                    radius += 2
                }
                if (bestRadius <= 0) return@mapNotNull null
                val tapDistance = hypot(globalCenter.x - tap.x, globalCenter.y - tap.y) / bestRadius
                if (tapDistance > GRADIENT_CIRCLE_MAX_TAP_DISTANCE) return@mapNotNull null
                val voteScore = (votes[peak] / 20.0).coerceIn(0.0, 1.0)
                val confidence = (bestSupport * 0.62 + bestAlignment * 0.23 + voteScore * 0.15)
                    .coerceIn(0.0, 1.0)
                if (bestSupport < 0.42 || bestAlignment < 0.58 || bestSectors < 6 ||
                    confidence < config.minimumAssistedConfidence
                ) {
                    return@mapNotNull null
                }
                timing.circleDiameters += bestRadius * 2.0
                Candidate(
                    center = globalCenter,
                    diameterPx = bestRadius * 2.0,
                    confidence = confidence,
                    perspectiveRatio = 0.0,
                    majorAxisPx = bestRadius * 2.0,
                    minorAxisPx = bestRadius * 2.0,
                    angleRadians = 0.0,
                    tapDistance = tapDistance,
                    source = PlateDetectionSource.GRADIENT_CIRCLE,
                    edgeSupport = bestSupport,
                    edgeAlignment = bestAlignment,
                    coveredSectors = bestSectors,
                )
            }
        } finally {
            timing.geometricRefinementNs += System.nanoTime() - refinementStartedNs
        }
    }

    private fun voteCircleCenter(
        edgeX: Int,
        edgeY: Int,
        directionX: Double,
        directionY: Double,
        radius: Int,
        roi: Roi,
        tap: ImagePoint,
        votes: IntArray,
    ) {
        val centerX = (edgeX + directionX * radius).roundToInt()
        val centerY = (edgeY + directionY * radius).roundToInt()
        if (centerX !in 1 until roi.width - 1 || centerY !in 1 until roi.height - 1) return
        val globalX = centerX + roi.left
        val globalY = centerY + roi.top
        if (hypot(globalX - tap.x, globalY - tap.y) > radius * GRADIENT_CIRCLE_MAX_TAP_DISTANCE) return
        votes[centerY * roi.width + centerX]++
    }

    private fun histogramQuantile(histogram: IntArray, quantile: Double): Int {
        val total = histogram.sum()
        if (total == 0) return 0
        val target = (total * quantile).toInt()
        var cumulative = 0
        histogram.forEachIndexed { value, count ->
            cumulative += count
            if (cumulative >= target) return value
        }
        return histogram.lastIndex
    }

    private fun contourEllipseCandidate(
        ellipse: EllipseRotated_F64,
        contour: List<Point2D_F64>,
        perimeter: Double,
        area: Double,
        frame: GrayFrame,
        tap: ImagePoint?,
        minRimGrad: Double = 12.0,
    ): Candidate? {
        if (!ellipse.a.isFinite() || !ellipse.b.isFinite() || ellipse.a <= 0.0 || ellipse.b <= 0.0) return null
        var majorRadius = max(ellipse.a, ellipse.b)
        var minorRadius = min(ellipse.a, ellipse.b)
        var angle = if (ellipse.a >= ellipse.b) ellipse.phi else ellipse.phi + PI / 2.0
        var center = ImagePoint(ellipse.center.x, ellipse.center.y)
        val frameMinimum = min(frame.width, frame.height).toDouble()
        val minDiam = frameMinimum * config.minimumDiameterFraction
        val maxDiam = frameMinimum * config.maximumDiameterFraction
        if (majorRadius * 2.0 !in minDiam..maxDiam) return null
        if (!isEllipseWithinFrame(center, majorRadius, minorRadius, angle, frame, edgeTolerancePx = 2.0)) return null
        var perspectiveRatio = (minorRadius / majorRadius).coerceIn(0.0, 1.0)
        if (perspectiveRatio < config.minimumPerspectiveRatioForDetection) return null

        val initialTapDist = tap?.let {
            normalizedEllipseDistance(it.x, it.y, center, majorRadius, minorRadius, angle)
        } ?: Double.POSITIVE_INFINITY
        if (tap != null && initialTapDist > config.maximumTapEllipseDistance * 1.15) return null

        val fitError = contour.map { point ->
            abs(normalizedEllipseDistance(point.x, point.y, center, majorRadius, minorRadius, angle) - 1.0)
        }.average()
        val fitScore = (1.0 - fitError / 0.24).coerceIn(0.0, 1.0)
        val ellipseArea = PI * majorRadius * minorRadius
        val fillScore = (1.0 - abs(area / ellipseArea - 1.0) / 0.38).coerceIn(0.0, 1.0)
        // Use Ramanujan ellipse perimeter so genuinely oblique ellipses are not penalized as non-circular.
        val expectedPerimeter = ellipsePerimeter(majorRadius, minorRadius)
        val perimeterRatio = min(expectedPerimeter, perimeter) / max(expectedPerimeter, perimeter).coerceAtLeast(1e-6)
        val shapeScore = (perimeterRatio / 0.88).coerceIn(0.0, 1.0)
        // Fast geometric gate: skip expensive rim edge scanning and LM refinement on non-elliptical
        // contours (plate lettering, limbs, rack holes) that cannot reach valid confidence.
        if (fitScore < 0.42 || fillScore < 0.35 || shapeScore < 0.45) return null

        // Sub-pixel edge verification & snap on the real grayscale frame.
        val edgeScan = scanEllipticalRimEdges(
            frame = frame,
            ellipse = EllipseHypothesis(center, majorRadius, minorRadius, angle),
            searchBand = max(2.5, min(5.0, minorRadius * 0.09)),
            minGrad = minRimGrad,
        )
        var edgeSupport = edgeScan?.support ?: 0.0
        var edgeAlignment = edgeScan?.meanAlignment ?: 0.0
        var coveredSectors = edgeScan?.coveredSectors ?: 0
        if (edgeScan != null && edgeScan.support >= 0.55 && edgeScan.coveredSectors >= 7 &&
            edgeScan.inlierPoints.size >= 18
        ) {
            val snapped = fitWeightedAndRefine(
                EllipseHypothesis(center, majorRadius, minorRadius, angle),
                edgeScan.inlierPoints,
                edgeScan.inlierWeights,
            )
            if (snapped != null &&
                snapped.majorRadius * 2.0 in minDiam..maxDiam &&
                snapped.minorRadius / snapped.majorRadius >= config.minimumPerspectiveRatioForDetection &&
                isEllipseWithinFrame(
                    snapped.center,
                    snapped.majorRadius,
                    snapped.minorRadius,
                    snapped.angleRadians,
                    frame,
                    edgeTolerancePx = 2.0,
                ) &&
                hypot(snapped.center.x - center.x, snapped.center.y - center.y) <= max(6.0, minorRadius * 0.14)
            ) {
                center = snapped.center
                majorRadius = snapped.majorRadius
                minorRadius = snapped.minorRadius
                angle = snapped.angleRadians
                perspectiveRatio = (minorRadius / majorRadius).coerceIn(0.0, 1.0)
                scanEllipticalRimEdges(
                    frame = frame,
                    ellipse = snapped,
                    searchBand = max(2.5, min(4.0, minorRadius * 0.07)),
                    minGrad = minRimGrad,
                )?.let { rescanned ->
                    edgeSupport = rescanned.support
                    edgeAlignment = rescanned.meanAlignment
                    coveredSectors = rescanned.coveredSectors
                }
            }
        }

        val major = majorRadius * 2.0
        val minor = minorRadius * 2.0
        val sizeScore = diameterSizeScore(major, frameMinimum)
        val edgeQualityScore = if (edgeSupport > 0.0) {
            (0.60 * (edgeSupport / 0.85).coerceIn(0.0, 1.0) +
                0.40 * ((edgeAlignment - 0.55) / 0.40).coerceIn(0.0, 1.0)).coerceIn(0.0, 1.0)
        } else {
            0.0
        }
        val hubBonus = 0.04 * measureConcentricHubScore(
            frame = frame,
            ellipse = EllipseHypothesis(center, majorRadius, minorRadius, angle),
            minHubGrad = max(7.0, minRimGrad * 1.15),
        )
        val confidence = (
            0.34 * fitScore +
                0.24 * shapeScore +
                0.22 * edgeQualityScore +
                0.12 * fillScore +
                0.08 * sizeScore +
                hubBonus
            ).coerceIn(0.0, 1.0)
        val tapDistance = tap?.let {
            normalizedEllipseDistance(it.x, it.y, center, majorRadius, minorRadius, angle)
        } ?: Double.POSITIVE_INFINITY

        return Candidate(
            center = center,
            // Major axis is the un-foreshortened physical diameter in weak perspective; full
            // yaw/pitch/shear rectification uses (majorAxisPx, minorAxisPx, angleRadians).
            diameterPx = major,
            confidence = confidence,
            perspectiveRatio = perspectiveRatio,
            majorAxisPx = major,
            minorAxisPx = minor,
            angleRadians = angle,
            tapDistance = tapDistance,
            source = PlateDetectionSource.CONTOUR_ELLIPSE,
            edgeSupport = edgeSupport,
            edgeAlignment = edgeAlignment,
            coveredSectors = coveredSectors,
        )
    }

    private fun diameterSizeScore(diameterPx: Double, frameMinimum: Double): Double {
        val diameterFraction = diameterPx / frameMinimum
        return when {
            diameterFraction < 0.10 -> ((diameterFraction - config.minimumDiameterFraction) / 0.035).coerceIn(0.0, 1.0)
            diameterFraction > 0.55 -> ((config.maximumDiameterFraction - diameterFraction) / 0.13).coerceIn(0.0, 1.0)
            else -> 1.0
        }
    }

    private fun ellipsePerimeter(a: Double, b: Double): Double {
        val h = ((a - b) * (a - b)) / ((a + b) * (a + b)).coerceAtLeast(1e-9)
        return PI * (a + b) * (1.0 + (3.0 * h) / (10.0 + sqrt((4.0 - 3.0 * h).coerceAtLeast(0.0))))
    }

    private fun collapseEquivalentCandidates(candidates: List<Candidate>): List<Candidate> {
        val groups = mutableListOf<MutableList<Candidate>>()
        candidates.sortedByDescending { it.confidence }.forEach { candidate ->
            val group = groups.firstOrNull { existing -> existing.any { sameLoadedStack(it, candidate) } }
            if (group == null) groups += mutableListOf(candidate) else group += candidate
        }
        return groups.map { group ->
            val coherent = group.filter { it.confidence >= config.minimumAssistedConfidence }
            val pool = coherent.ifEmpty { group }
            val strongest = pool.maxWithOrNull(
                compareBy<Candidate> { it.source != PlateDetectionSource.GRADIENT_CIRCLE }
                    .thenBy { it.confidence }
                    .thenBy { it.edgeSupport },
            ) ?: return@map pool.first()
            // Keep a larger outer plate over inner rings/hubs (>=20% larger) only when the larger
            // candidate is geometrically competitive with the strongest candidate in the stack.
            val competitiveLarger = pool.filter { candidate ->
                candidate.diameterPx >= strongest.diameterPx * 1.20 &&
                    candidate.confidence >= strongest.confidence - 0.12 &&
                    (strongest.edgeSupport <= 0.0 || candidate.edgeSupport >= strongest.edgeSupport - 0.16)
            }
            if (competitiveLarger.isNotEmpty()) {
                competitiveLarger.maxWithOrNull(
                    compareBy<Candidate> { it.diameterPx }.thenBy { it.confidence },
                ) ?: strongest
            } else {
                strongest
            }
        }
    }

    /**
     * Candidates sharing an axle belong to one loaded stack even when a small training plate and
     * a full-size plate have very different diameters. Nearby rack plates keep separate centers,
     * so AUTO will still treat those as ambiguous instead of choosing the largest object globally.
     */
    private fun sameLoadedStack(first: Candidate, second: Candidate): Boolean {
        val centerDistance = hypot(first.center.x - second.center.x, first.center.y - second.center.y)
        val largerDiameter = max(first.diameterPx, second.diameterPx)
        val centerTolerance = max(
            config.minimumStackCenterOffsetPx,
            largerDiameter * config.maximumStackCenterOffsetFraction,
        )
        return centerDistance <= centerTolerance
    }

    private fun Candidate.toDetection(mode: PlateDetectionMode): PlateDetection {
        val isEllipseSource = source == PlateDetectionSource.CONTOUR_ELLIPSE ||
            source == PlateDetectionSource.ARC_ELLIPSE
        val arcCalibrationSafe = source != PlateDetectionSource.ARC_ELLIPSE ||
            (coveredSectors >= 6 && edgeSupport >= 0.45 && edgeAlignment >= 0.72)
        return PlateDetection(
            center = center,
            diameterPx = diameterPx,
            confidence = confidence,
            perspectiveRatio = perspectiveRatio,
            mode = mode,
            ellipseMajorAxisPx = majorAxisPx,
            ellipseMinorAxisPx = minorAxisPx,
            ellipseAngleRadians = angleRadians,
            autoCalibrationAccepted = isEllipseSource &&
                arcCalibrationSafe &&
                perspectiveRatio >= config.minimumPerspectiveRatioForCalibration,
            source = source,
            edgeSupport = edgeSupport,
            edgeAlignment = edgeAlignment,
            coveredSectors = coveredSectors,
        )
    }

    private fun copyRoi(frame: GrayFrame, roi: Roi): GrayU8 {
        val output = GrayU8(roi.width, roi.height)
        for (y in 0 until roi.height) {
            System.arraycopy(
                frame.pixels,
                (roi.top + y) * frame.width + roi.left,
                output.data,
                y * output.stride,
                roi.width,
            )
        }
        return output
    }

    private fun quantileThresholds(gray: GrayU8): List<Int> {
        val histogram = IntArray(256)
        for (y in 0 until gray.height) {
            var index = gray.startIndex + y * gray.stride
            repeat(gray.width) { histogram[gray.data[index++].toInt() and 0xFF]++ }
        }
        val total = gray.width * gray.height
        if (total <= 0) return emptyList()
        return listOf(0.02, 0.05, 0.10, 0.20, 0.35, 0.50, 0.65, 0.80, 0.90, 0.95, 0.98)
            .map { quantile ->
                val target = (total * quantile).toInt()
                var cumulative = 0
                histogram.indexOfFirst { count ->
                    cumulative += count
                    cumulative >= target
                }
            }
            .filter { it in 4..251 }
            .distinct()
    }

    private fun sampleContour(points: List<Point2D_I32>) = buildList {
        val step = (points.size / 360).coerceAtLeast(1)
        var index = 0
        while (index < points.size) {
            add(points[index])
            index += step
        }
    }

    private fun polygonArea(points: List<Point2D_I32>): Double {
        var sum = 0.0
        points.forEachIndexed { index, point ->
            val next = points[(index + 1) % points.size]
            sum += point.x.toDouble() * next.y - next.x.toDouble() * point.y
        }
        return sum / 2.0
    }

    private fun polygonPerimeter(points: List<Point2D_I32>): Double {
        var sum = 0.0
        points.forEachIndexed { index, point ->
            val next = points[(index + 1) % points.size]
            sum += hypot((next.x - point.x).toDouble(), (next.y - point.y).toDouble())
        }
        return sum
    }

    /** Primitive bilinear luma sample returning [Double.NaN] when out of bounds (zero Double boxing). */
    private fun sampleBilinear(frame: GrayFrame, x: Double, y: Double): Double {
        if (x < 0.0 || y < 0.0 || x > frame.width - 1.001 || y > frame.height - 1.001) return Double.NaN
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

    private fun wrapAngle(delta: Double): Double {
        var a = delta
        while (a > PI) a -= 2.0 * PI
        while (a < -PI) a += 2.0 * PI
        return a
    }

    private fun normalizedEllipseDistance(
        x: Double,
        y: Double,
        center: ImagePoint,
        majorRadius: Double,
        minorRadius: Double,
        angle: Double,
    ): Double {
        val dx = x - center.x
        val dy = y - center.y
        val cosine = cos(angle)
        val sine = sin(angle)
        val majorCoordinate = dx * cosine + dy * sine
        val minorCoordinate = -dx * sine + dy * cosine
        return sqrt(
            majorCoordinate * majorCoordinate / (majorRadius * majorRadius) +
                minorCoordinate * minorCoordinate / (minorRadius * minorRadius),
        )
    }

    private data class Roi(val left: Int, val top: Int, val width: Int, val height: Int)

    private class RoiGradients(
        val gradientX: IntArray,
        val gradientY: IntArray,
        val magnitude: IntArray,
        val edgeThreshold: Int,
        val lumaRange: Int,
        val rimMinGrad: Double,
    )

    private data class CurvedArc(
        val points: List<Point2D_F64>,
        val midpoint: Point2D_F64,
        val inwardNormal: ImagePoint,
        val minX: Double,
        val maxX: Double,
        val minY: Double,
        val maxY: Double,
        val totalTurnRad: Double,
        val meanGradient: Double,
    )

    private data class EllipseHypothesis(
        val center: ImagePoint,
        val majorRadius: Double,
        val minorRadius: Double,
        val angleRadians: Double,
    )

    private data class RimEdgeScan(
        val inlierPoints: List<Point2D_F64>,
        val inlierWeights: DoubleArray,
        val support: Double,
        val meanAlignment: Double,
        val coveredSectors: Int,
        val medianResidualPx: Double,
        val conditioningRatio: Double,
    )

    private data class VerifiedEllipse(
        val ellipse: EllipseHypothesis,
        val edgeSupport: Double,
        val edgeAlignment: Double,
        val coveredSectors: Int,
        val medianResidualPx: Double,
        val conditioningRatio: Double,
    )

    private class TimingAccumulator(private val frame: GrayFrame) {
        var contourScanNs: Long = 0L
        var geometricRefinementNs: Long = 0L
        val circleDiameters = mutableListOf<Double>()

        fun snapshot(best: Candidate? = null, candidates: List<Candidate> = emptyList()) = PlateDetectorDiagnostics(
            contourScanMs = contourScanNs / 1_000_000.0,
            geometricRefinementMs = geometricRefinementNs / 1_000_000.0,
            bestSource = best?.source,
            candidateDiametersPx = candidates.map { it.diameterPx },
            candidateSources = candidates.map { it.source },
            circleDiametersPassingGatesPx = circleDiameters.distinct().sorted(),
        )

        fun trace() = PlateDetectionTrace(frame.width, frame.height)
    }

    private data class Candidate(
        val center: ImagePoint,
        val diameterPx: Double,
        val confidence: Double,
        val perspectiveRatio: Double,
        val majorAxisPx: Double,
        val minorAxisPx: Double,
        val angleRadians: Double,
        val tapDistance: Double,
        val source: PlateDetectionSource,
        val edgeSupport: Double = 0.0,
        val edgeAlignment: Double = 0.0,
        val coveredSectors: Int = 0,
    )

    private companion object {
        init {
            BoofConcurrency.setMaxThreads(1)
        }

        const val MAX_ARCS_RETAINED = 40
        const val MAX_ARCS_FOR_PAIRING = 24
        const val MAX_HYPOTHESES_TO_REFINE = 12
        const val GRADIENT_CIRCLE_MAX_TAP_DISTANCE = 0.92
        private val COS_96 = DoubleArray(96) { i -> cos(2.0 * PI * i / 96) }
        private val SIN_96 = DoubleArray(96) { i -> sin(2.0 * PI * i / 96) }
    }
}

/**
 * Tile-blended local CLAHE (Contrast-Limited Adaptive Histogram Equalization) used exclusively on
 * a second detection pass when raw grayscale detection fails or degrades to a circle fallback in
 * dim or spotlight-skewed gym lighting. Preserves flat/blank frames untouched.
 */
internal object LowLightContrastEnhancer {
    private const val HIST_BINS = 64
    private const val BIN_SHIFT = 2
    private const val CLIP_FACTOR = 10.0

    fun shouldEnhance(gray: GrayU8): Boolean {
        val total = gray.width * gray.height
        if (total < 64) return false
        val hist = IntArray(256)
        for (y in 0 until gray.height) {
            var idx = gray.startIndex + y * gray.stride
            repeat(gray.width) { hist[gray.data[idx++].toInt() and 0xFF]++ }
        }
        val p2 = quantile(hist, total, 0.02)
        val p50 = quantile(hist, total, 0.50)
        val p95 = quantile(hist, total, 0.95)
        val p98 = quantile(hist, total, 0.98)
        val dynamicRange = p98 - p2
        // Never amplify flat/blank/occluded frames.
        if (dynamicRange < 10) return false
        return p98 < 165 || dynamicRange < 110 || (p50 < 75 && (p95 - p2) < 95)
    }

    fun enhanceFrame(
        frame: GrayFrame,
        roiLeft: Int,
        roiTop: Int,
        roiWidth: Int,
        roiHeight: Int,
    ): GrayFrame {
        val out = frame.pixels.copyOf()
        val left = roiLeft.coerceIn(0, frame.width - 1)
        val top = roiTop.coerceIn(0, frame.height - 1)
        val width = roiWidth.coerceIn(1, frame.width - left)
        val height = roiHeight.coerceIn(1, frame.height - top)
        if (width < 16 || height < 16) return GrayFrame(frame.width, frame.height, out)

        val tilesX = (width / 64).coerceIn(2, 4)
        val tilesY = (height / 64).coerceIn(2, 4)
        val luts = Array(tilesY) { Array(tilesX) { IntArray(256) } }
        val tileCenterX = DoubleArray(tilesX)
        val tileCenterY = DoubleArray(tilesY)

        for (ty in 0 until tilesY) {
            val y0 = top + (ty * height) / tilesY
            val y1 = top + ((ty + 1) * height) / tilesY
            tileCenterY[ty] = 0.5 * (y0 + y1 - 1)
            for (tx in 0 until tilesX) {
                val x0 = left + (tx * width) / tilesX
                val x1 = left + ((tx + 1) * width) / tilesX
                tileCenterX[tx] = 0.5 * (x0 + x1 - 1)
                luts[ty][tx] = buildTileLut(frame, x0, y0, x1, y1)
            }
        }

        // Precompute horizontal tile indices and weights once per frame instead of allocating a
        // Triple<Int, Int, Double> per pixel (~1.25M boxed objects on 640x360 dim frames).
        val tx0Arr = IntArray(width)
        val tx1Arr = IntArray(width)
        val wxArr = DoubleArray(width)
        for (i in 0 until width) {
            val (tx0, tx1, wx) = tileWeights((left + i).toDouble(), tileCenterX)
            tx0Arr[i] = tx0
            tx1Arr[i] = tx1
            wxArr[i] = wx
        }

        val srcPixels = frame.pixels
        val frameW = frame.width
        for (y in top until top + height) {
            val (ty0, ty1, wy) = tileWeights(y.toDouble(), tileCenterY)
            val oneMinusWy = 1.0 - wy
            val topLuts = luts[ty0]
            val botLuts = luts[ty1]
            val rowOffset = y * frameW
            for (i in 0 until width) {
                val tx0 = tx0Arr[i]
                val tx1 = tx1Arr[i]
                val wx = wxArr[i]
                val oneMinusWx = 1.0 - wx
                val px = rowOffset + left + i
                val v = srcPixels[px].toInt() and 0xFF
                val topVal = topLuts[tx0][v] * oneMinusWx + topLuts[tx1][v] * wx
                val botVal = botLuts[tx0][v] * oneMinusWx + botLuts[tx1][v] * wx
                val mapped = (topVal * oneMinusWy + botVal * wy).roundToInt().coerceIn(0, 255)
                out[px] = mapped.toByte()
            }
        }
        return GrayFrame(frame.width, frame.height, out)
    }

    private fun buildTileLut(
        frame: GrayFrame,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
    ): IntArray {
        val bins = IntArray(HIST_BINS)
        var minV = 255
        var maxV = 0
        var count = 0
        for (y in y0 until y1) {
            val row = y * frame.width
            for (x in x0 until x1) {
                val v = frame.pixels[row + x].toInt() and 0xFF
                if (v < minV) minV = v
                if (v > maxV) maxV = v
                bins[v ushr BIN_SHIFT]++
                count++
            }
        }
        val range = maxV - minV
        if (count == 0 || range < 6) {
            return IntArray(256) { it }
        }

        val clipLimit = max(2, ((count.toDouble() / HIST_BINS) * CLIP_FACTOR).roundToInt())
        var excess = 0
        for (b in 0 until HIST_BINS) {
            if (bins[b] > clipLimit) {
                excess += bins[b] - clipLimit
                bins[b] = clipLimit
            }
        }
        val baseAdd = excess / HIST_BINS
        val rem = excess % HIST_BINS
        for (b in 0 until HIST_BINS) {
            bins[b] += baseAdd + if (b < rem) 1 else 0
        }

        val cdf = DoubleArray(HIST_BINS + 1)
        var running = 0
        for (b in 0 until HIST_BINS) {
            running += bins[b]
            cdf[b + 1] = running.toDouble() / count
        }

        // Smooth blend from identity (flat tile) to full CLAHE so adjacent flat/textured tiles stay seamless.
        val blend = ((range - 6.0) / 6.0).coerceIn(0.0, 1.0)
        val binWidth = 1 shl BIN_SHIFT
        return IntArray(256) { v ->
            val b = (v ushr BIN_SHIFT).coerceIn(0, HIST_BINS - 1)
            val frac = (v and (binWidth - 1)).toDouble() / binWidth
            val equalized = (cdf[b] + (cdf[b + 1] - cdf[b]) * frac) * 255.0
            (v * (1.0 - blend) + equalized * blend).roundToInt().coerceIn(0, 255)
        }
    }

    private fun tileWeights(coord: Double, centers: DoubleArray): Triple<Int, Int, Double> {
        val last = centers.lastIndex
        if (last <= 0 || coord <= centers[0]) return Triple(0, 0, 0.0)
        if (coord >= centers[last]) return Triple(last, last, 0.0)
        for (i in 0 until last) {
            if (coord <= centers[i + 1]) {
                val span = (centers[i + 1] - centers[i]).coerceAtLeast(1e-6)
                return Triple(i, i + 1, ((coord - centers[i]) / span).coerceIn(0.0, 1.0))
            }
        }
        return Triple(last, last, 0.0)
    }

    private fun quantile(hist: IntArray, total: Int, q: Double): Int {
        val target = (total * q).toInt()
        var acc = 0
        for (v in 0 until 256) {
            acc += hist[v]
            if (acc >= target) return v
        }
        return 255
    }
}

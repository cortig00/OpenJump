package com.openjump.app.tracking

import boofcv.abst.feature.detect.interest.ConfigGeneralDetector
import boofcv.abst.feature.detect.interest.ConfigPointDetector
import boofcv.abst.feature.detect.interest.ConfigShiTomasi
import boofcv.abst.feature.detect.interest.PointDetectorTypes
import boofcv.abst.filter.derivative.ImageGradient
import boofcv.abst.tracker.PointTrack
import boofcv.abst.tracker.PointTrackerKltPyramid
import boofcv.alg.feature.detect.interest.GeneralFeatureDetector
import boofcv.alg.filter.derivative.DerivativeType
import boofcv.alg.tracker.klt.ConfigPKlt
import boofcv.concurrency.BoofConcurrency
import boofcv.factory.feature.detect.interest.FactoryDetectPoint
import boofcv.factory.filter.derivative.FactoryDerivative
import boofcv.factory.tracker.FactoryPointTracker
import boofcv.struct.ConfigLength
import boofcv.struct.image.GrayS16
import boofcv.struct.image.GrayU8
import boofcv.struct.pyramid.ConfigDiscreteLevels
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Tracks a manually or automatically seeded visual region using Shi–Tomasi features and pyramidal
 * KLT. When a barbell plate geometry (circular or oblique ellipse) is available, combines:
 * - Elliptical interior feature masking (blocking rack/background bleed on oblique plates)
 * - Rotation-aware rigid 2D KLT estimation + static-occluder anti-capture
 * - Anisotropic covariance-fused elliptical rim re-anchoring (eliminating cumulative drift while
 *   keeping vertical center accuracy locked even under partial lateral rack occlusion)
 * - Kinematic velocity prediction + physical-time occlusion tolerance
 */
class PyramidalKltMotionTracker(
    private val config: Config = Config(),
    private val performanceProfiler: TrackingPerformanceProfiler = TrackingPerformanceProfiler(enabled = false),
) : MotionTracker {

    companion object {
        private const val MIN_SEED_PATCH_SPAN = 10
        private const val MIN_TRACK_PATCH_SPAN = 9
        private const val STRONG_FALLBACK_RIM_SUPPORT = 0.55
        private const val STRONG_FALLBACK_RIM_SECTORS = 7
        private const val STRONG_FALLBACK_RIM_RESIDUAL_PX = 1.2

        init {
            // On Android/ART the multi-threaded Shi-Tomasi implementation spends more time in
            // ForkJoin/JIT synchronization than in useful work at this image size. The serial and
            // concurrent implementations selected the same ROI support in the parity fixtures,
            // while one worker was 2.3–2.5x faster. Configure it once, as recommended by BoofCV.
            BoofConcurrency.setMaxThreads(1)
        }
    }

    data class Config(
        val targetFeatures: Int = 48,
        val minimumFeatures: Int = 8,
        val absoluteMinimumFeatures: Int = 4,
        val featureSpacingPx: Double = 5.0,
        val forwardBackwardTolerancePx: Double = 1.5,
        val trackingConfidenceThreshold: Double = 0.60,
        val lostConfidenceThreshold: Double = 0.20,
        val maximumUncertainFrames: Int = 5,
        /**
         * Physical-time occlusion/blur recovery budget (µs) while genuine partial visual evidence
         * (KLT inliers or elliptical rim arcs) remains available. Scales cleanly across 60/120/240 fps
         * without ever extrapolating on complete occlusion.
         */
        val maximumUncertainDurationUs: Long = 250_000L,
        val replenishmentRatio: Double = 0.75,
        /**
         * Optional calibrated barbell plate diameter in tracking-frame pixels (circular shorthand).
         * Ignored when [targetEllipse] is explicitly supplied.
         */
        val targetDiameterPx: Double? = null,
        /**
         * Optional calibrated barbell plate ellipse in tracking-frame pixels. Restricts features
         * to the elliptical interior and drives sub-pixel elliptical rim re-anchoring.
         */
        val targetEllipse: PlateEllipseTarget? = null,
        val enableCircularReanchor: Boolean = true,
        val reanchorIntervalFrames: Int = 1,
        /** Set false in live camera tracking when per-frame feature points are never rendered or stored. */
        val emitFeaturePoints: Boolean = true,
    )

    private val gradient: ImageGradient<GrayU8, GrayS16> =
        FactoryDerivative.sobel(GrayU8::class.java, GrayS16::class.java)
    private val featureDetector: GeneralFeatureDetector<GrayU8, GrayS16> = run {
        val general = ConfigGeneralDetector().apply {
            maxFeatures = 1_500
            radius = 3
            threshold = 1f
        }
        val corners = ConfigShiTomasi().apply {
            radius = general.radius
            weighted = true
        }
        FactoryDetectPoint.createShiTomasi(general, corners, GrayS16::class.java, gradient.divisor())
    }

    private var klt: PointTrackerKltPyramid<GrayU8, GrayS16>? = null
    private val activeTracksScratch = ArrayList<PointTrack>(64)
    private val previousPositionsScratch = HashMap<Long, ImagePoint>(64)
    private val survivingIdsScratch = HashSet<Long>(64)
    private val rawTrackedMotionsScratch = ArrayList<Pair<PointTrack, FeatureMotion>>(64)
    private val keptTrackedMotionsScratch = ArrayList<Pair<PointTrack, FeatureMotion>>(64)
    private val motionsScratch = ArrayList<FeatureMotion>(64)
    private var trackedSpansScratch = IntArray(64)
    private val inlierSetScratch = HashSet<FeatureMotion>(64)
    private var gray = GrayU8(1, 1)
    private var roiGray = GrayU8(1, 1)
    private var roiStretched = GrayU8(1, 1)
    private var derivX = GrayS16(1, 1)
    private var derivY = GrayS16(1, 1)
    private var frameWidth = 0
    private var frameHeight = 0
    private var region: ImageRegion? = null
    private var activePlateEllipse: PlateEllipseTarget? = null
    private var rimSignature: EllipticalRimSignature? = null
    private var freePointTemplate: FreePointTemplate? = null
    private var seedCoreLuma: Double? = null
    private var seedCoreSpan: Int = 255
    private var trackedFrameCount = 0
    private var lastTimestampUs: Long? = null
    private var uncertainFrames = 0
    private var uncertainStartTimestampUs: Long? = null
    private var velocityXPxPerSec = 0.0
    private var velocityYPxPerSec = 0.0
    private var hasVelocityEstimate = false
    private val trackAges = HashMap<Long, Int>()
    private var lumaGainLut: ByteArray? = null
    private var lost = false

    private fun resolvedPlateEllipse(): PlateEllipseTarget? {
        config.targetEllipse?.let { ellipse ->
            if (ellipse.semiMinorPx >= 10.0) return ellipse
        }
        val d = config.targetDiameterPx?.takeIf { it.isFinite() && it >= 24.0 } ?: return null
        return PlateEllipseTarget.circular(d)
    }

    override fun initialize(frame: GrayFrame, timestampUs: Long, seed: ImagePoint): TrackingResult {
        reset()
        require(timestampUs >= 0L)
        require(seed.x in 0.0..(frame.width - 1.0) && seed.y in 0.0..(frame.height - 1.0)) {
            "Seed must be inside the frame."
        }
        ensureEngine(frame)

        val maxW = frame.width - 4.0
        val maxH = frame.height - 4.0
        val plateEllipse = resolvedPlateEllipse()
        activePlateEllipse = plateEllipse
        val (regionW, regionH) = if (plateEllipse != null) {
            val (bboxW, bboxH) = plateEllipse.axisAlignedBoundingSize()
            bboxW.coerceIn(32.0, min(maxW, 240.0)) to bboxH.coerceIn(32.0, min(maxH, 240.0))
        } else {
            val side = (min(frame.width, frame.height) * 0.16)
                .coerceIn(48.0, 96.0)
                .coerceAtMost(min(maxW, maxH))
            side to side
        }
        val initialRegion = ImageRegion(seed, regionW, regionH).clampedTo(frame.width, frame.height)
        // Lock a fixed monotonic contrast-gain LUT for the whole set when the seeded region (or
        // the central garment core for a free point against a bright background) is genuinely dim
        // so KLT gradients and Shi-Tomasi corners operate cleanly without temporal flicker.
        // Bright/normal scenes and flat/blank seeds stay completely untouched (null).
        lumaGainLut = computeDimSceneGainLut(frame, initialRegion, isFreePoint = plateEllipse == null)
        performanceProfiler.measure(TrackingPerformanceProfiler.Stage.FRAME_COPY) {
            copyFrame(frame)
        }
        rimSignature = if (plateEllipse != null && config.enableCircularReanchor) {
            EllipticalPlateReanchor.learnSignature(frame, seed, plateEllipse)
        } else {
            null
        }
        if (plateEllipse == null) {
            freePointTemplate = FreePointTemplate.capture(gray, seed)
            val (coreMed, _) = computeCoreLumaStats(gray, seed)
            val rawCoreSpan = computeRawCoreLumaSpan(frame, seed)
            seedCoreLuma = coreMed
            seedCoreSpan = rawCoreSpan
        } else {
            freePointTemplate = null
            seedCoreLuma = null
            seedCoreSpan = 255
        }
        region = initialRegion

        val tracker = requireNotNull(klt)
        performanceProfiler.measure(TrackingPerformanceProfiler.Stage.KLT_FORWARD_BACKWARD) {
            tracker.process(gray)
        }
        performanceProfiler.measure(TrackingPerformanceProfiler.Stage.FEATURE_REPLENISHMENT) {
            prepareForManualSeeding(tracker)
            seedFeatures(tracker, initialRegion)
            // Universal free-point resilience (empty barbell, pull-ups, dark gym clothing):
            // if the tight initial ROI found too few corners on a genuinely non-flat zone,
            // widen the search window once before giving up.
            if (plateEllipse == null && tracker.totalActive < config.minimumFeatures) {
                val expandedW = (regionW * 1.45).coerceIn(regionW, min(maxW, 136.0))
                val expandedH = (regionH * 1.45).coerceIn(regionH, min(maxH, 136.0))
                if (expandedW > regionW + 1.0 || expandedH > regionH + 1.0) {
                    val expandedRegion = ImageRegion(seed, expandedW, expandedH).clampedTo(frame.width, frame.height)
                    region = expandedRegion
                    seedFeatures(tracker, expandedRegion)
                }
            }
        }
        val activeInitialRegion = requireNotNull(region)
        tracker.getActiveTracks(null).forEach { track -> trackAges[track.featureId] = 1 }
        val featurePoints = activeFeaturePoints(tracker)
        val coverage = RobustMotionEstimator.spatialCoverage(featurePoints, activeInitialRegion)
        val effectiveCoverage = if (plateEllipse == null) {
            max(coverage, RobustMotionEstimator.linearSpanCoverage(featurePoints, activeInitialRegion) * 0.22)
        } else {
            coverage
        }
        val support = (featurePoints.size.toDouble() / config.minimumFeatures).coerceIn(0.0, 1.0)
        val coverageScore = (effectiveCoverage / 0.15).coerceIn(if (plateEllipse == null) 0.18 else 0.0, 1.0)
        val rawConfidence = (support * coverageScore).coerceIn(0.0, 1.0).pow(0.5)
        val rimBackedInit = rimSignature != null && featurePoints.size < config.absoluteMinimumFeatures
        val confidence = if (rimBackedInit) max(rawConfidence, 0.45) else rawConfidence
        val status = when {
            rimBackedInit -> TrackingStatus.UNCERTAIN
            featurePoints.size < config.absoluteMinimumFeatures -> TrackingStatus.LOST
            featurePoints.size < config.minimumFeatures || confidence < config.trackingConfidenceThreshold ->
                TrackingStatus.UNCERTAIN
            else -> TrackingStatus.TRACKING
        }
        lastTimestampUs = timestampUs
        uncertainFrames = if (status == TrackingStatus.UNCERTAIN) 1 else 0
        uncertainStartTimestampUs = if (status == TrackingStatus.UNCERTAIN) timestampUs else null
        lost = status == TrackingStatus.LOST

        return if (lost) {
            lostResult(timestampUs, featurePoints.size, featurePoints.size)
        } else {
            TrackingResult(
                sample = TrackingSample(timestampUs, activeInitialRegion.center, confidence, status),
                region = activeInitialRegion,
                featurePoints = featurePoints,
                diagnostics = TrackingDiagnostics(
                    attemptedFeatures = featurePoints.size,
                    validFeatures = featurePoints.size,
                    inlierFeatures = featurePoints.size,
                    medianResidualPx = 0.0,
                    spatialCoverage = coverage,
                ),
            )
        }
    }

    override fun track(frame: GrayFrame, timestampUs: Long): TrackingResult {
        if (lost) return lostResult(timestampUs, 0, 0)
        val previousTimestamp = requireNotNull(lastTimestampUs) { "Initialize the tracker first." }
        require(timestampUs > previousTimestamp) { "Tracking timestamps must increase." }
        require(frame.width == frameWidth && frame.height == frameHeight) {
            "All tracking frames must have the same dimensions."
        }
        val dtSec = ((timestampUs - previousTimestamp) / 1_000_000.0).coerceIn(1e-4, 0.25)
        val previousRegion = requireNotNull(region)
        val tracker = requireNotNull(klt)
        activeTracksScratch.clear()
        previousPositionsScratch.clear()
        for (track in tracker.getActiveTracks(activeTracksScratch)) {
            previousPositionsScratch[track.featureId] = ImagePoint(track.pixel.x, track.pixel.y)
        }
        val previousPositions = previousPositionsScratch
        val attempted = previousPositions.size

        // Kinematic displacement prediction bounded to physically plausible plate motion per frame.
        val maxPredStepPx = max(14.0, (activePlateEllipse?.semiMajorPx ?: 30.0) * 0.65)
        val rawPredDx = if (hasVelocityEstimate) velocityXPxPerSec * dtSec else 0.0
        val rawPredDy = if (hasVelocityEstimate) velocityYPxPerSec * dtSec else 0.0
        val predNorm = hypot(rawPredDx, rawPredDy)
        val predScale = if (predNorm > maxPredStepPx && predNorm > 1e-9) maxPredStepPx / predNorm else 1.0
        val predDx = rawPredDx * predScale
        val predDy = rawPredDy * predScale
        val predictedCenter = ImagePoint(
            x = (previousRegion.center.x + predDx).coerceIn(0.0, frameWidth - 1.0),
            y = (previousRegion.center.y + predDy).coerceIn(0.0, frameHeight - 1.0),
        )

        performanceProfiler.measure(TrackingPerformanceProfiler.Stage.FRAME_COPY) {
            copyFrame(frame)
        }
        performanceProfiler.measure(TrackingPerformanceProfiler.Stage.KLT_FORWARD_BACKWARD) {
            tracker.process(gray)
        }
        activeTracksScratch.clear()
        val rawTrackedMotions = rawTrackedMotionsScratch
        rawTrackedMotions.clear()
        for (track in tracker.getActiveTracks(activeTracksScratch)) {
            previousPositions[track.featureId]?.let { previous ->
                rawTrackedMotions.add(track to FeatureMotion(previous, ImagePoint(track.pixel.x, track.pixel.y)))
            }
        }
        // Free-point flat-patch guard: compute 7x7 local patch span ONCE per track (reused for
        // contrast weighting below instead of recomputing per track).
        val trackedMotions: List<Pair<PointTrack, FeatureMotion>>
        val trackedSpans: IntArray?
        if (activePlateEllipse == null) {
            val kept = keptTrackedMotionsScratch
            kept.clear()
            if (trackedSpansScratch.size < rawTrackedMotions.size) {
                trackedSpansScratch = IntArray(rawTrackedMotions.size)
            }
            val spans = trackedSpansScratch
            var keptCount = 0
            for (i in rawTrackedMotions.indices) {
                val pair = rawTrackedMotions[i]
                val motion = pair.second
                val span = localPatchSpan(gray, motion.to.x, motion.to.y, halfRadius = 3)
                if (span >= MIN_TRACK_PATCH_SPAN) {
                    kept.add(pair)
                    spans[keptCount++] = span
                }
            }
            trackedMotions = kept
            trackedSpans = spans
        } else {
            trackedMotions = rawTrackedMotions
            trackedSpans = null
        }
        val motions = motionsScratch
        motions.clear()
        for (i in trackedMotions.indices) {
            motions.add(trackedMotions[i].second)
        }
        val matureMask = BooleanArray(trackedMotions.size) { i ->
            (trackAges[trackedMotions[i].first.featureId] ?: 0) >= 2
        }
        var featureWeights: DoubleArray? = null
        var coreMask: BooleanArray? = null
        if (activePlateEllipse == null && trackedMotions.isNotEmpty()) {
            val halfExtent = min(previousRegion.width, previousRegion.height) * 0.5
            val sigma = (halfExtent * 0.85).coerceAtLeast(12.0)
            val coreRadius = halfExtent * 0.62
            val coreLumaRef = seedCoreLuma
            val uniformCore = seedCoreSpan < 55
            featureWeights = DoubleArray(trackedMotions.size) { i ->
                val (track, motion) = trackedMotions[i]
                val dist = hypot(motion.from.x - previousRegion.center.x, motion.from.y - previousRegion.center.y)
                val radialW = exp(-0.5 * (dist / sigma) * (dist / sigma))
                val ageW = if ((trackAges[track.featureId] ?: 0) >= 2) 1.35 else 1.0
                val span = trackedSpans!![i]
                val contrastW = (span / 28.0).coerceIn(0.35, 1.25)
                val affinityW = if (uniformCore && coreLumaRef != null && dist > halfExtent * 0.52) {
                    val lumaDiff = abs(localPatchMean(gray, motion.from.x, motion.from.y, halfRadius = 2) - coreLumaRef)
                    if (lumaDiff > 75.0) 0.20 else if (lumaDiff > 45.0) 0.55 else 1.0
                } else {
                    1.0
                }
                radialW * ageW * contrastW * affinityW
            }
            coreMask = BooleanArray(trackedMotions.size) { i ->
                val motion = trackedMotions[i].second
                hypot(motion.from.x - previousRegion.center.x, motion.from.y - previousRegion.center.y) <= coreRadius
            }
        }
        val estimate = performanceProfiler.measure(TrackingPerformanceProfiler.Stage.ROBUST_ESTIMATE) {
            RobustMotionEstimator.estimate(
                attemptedFeatures = attempted,
                motions = motions,
                region = previousRegion,
                minimumSupport = config.minimumFeatures,
                predictedDx = predDx,
                predictedDy = predDy,
                hasVelocityPrediction = hasVelocityEstimate,
                plateEllipse = activePlateEllipse,
                matureMask = matureMask,
                featureWeights = featureWeights,
                coreMask = coreMask,
            )
        }
        lastTimestampUs = timestampUs
        trackedFrameCount++

        val activeRim = rimSignature
        val activeTemplate = freePointTemplate
        if (estimate == null ||
            estimate.inliers.size < config.absoluteMinimumFeatures ||
            estimate.confidence < config.lostConfidenceThreshold
        ) {
            // If KLT briefly lost texture support (rapid plate spin, motion blur, or partial rack
            // occlusion) but the calibrated elliptical plate rim is still clearly visible around
            // the kinematically predicted (or previous) center, recover conservatively as UNCERTAIN.
            // Complete occlusion has zero rim support and transitions immediately to LOST.
            val rimFallback = activeRim?.let { sig ->
                val expandedBand = max(6.0, min(22.0, sig.semiMajorPx * 0.34))
                val maxCorr = max(10.0, sig.semiMajorPx * 0.42)
                EllipticalPlateReanchor.refineCenter(
                    frame = frame,
                    predictedCenter = predictedCenter,
                    signature = sig,
                    maxCorrectionPx = maxCorr,
                    searchBandOverride = expandedBand,
                    minSupportOverride = 0.45,
                    minSectorsOverride = 6,
                    requireWellConditioned = true,
                ) ?: if (predNorm >= 1.0) {
                    EllipticalPlateReanchor.refineCenter(
                        frame = frame,
                        predictedCenter = previousRegion.center,
                        signature = sig,
                        maxCorrectionPx = maxCorr,
                        searchBandOverride = expandedBand,
                        minSupportOverride = 0.45,
                        minSectorsOverride = 6,
                        requireWellConditioned = true,
                    )
                } else {
                    null
                }
            }
            if (rimFallback != null) {
                val strongRimLock = rimFallback.supportFraction >= STRONG_FALLBACK_RIM_SUPPORT &&
                    rimFallback.coveredSectors >= STRONG_FALLBACK_RIM_SECTORS &&
                    rimFallback.medianResidualPx <= STRONG_FALLBACK_RIM_RESIDUAL_PX
                val withinBudget = if (strongRimLock) {
                    uncertainFrames = 0
                    uncertainStartTimestampUs = null
                    true
                } else {
                    if (uncertainStartTimestampUs == null) uncertainStartTimestampUs = timestampUs
                    uncertainFrames++
                    val uncertainElapsedUs = timestampUs - (uncertainStartTimestampUs ?: timestampUs)
                    uncertainFrames < config.maximumUncertainFrames ||
                        uncertainElapsedUs <= config.maximumUncertainDurationUs
                }
                if (withinBudget) {
                    val recoveredRegion = previousRegion.copy(center = rimFallback.center)
                        .clampedTo(frameWidth, frameHeight)
                    updateKinematicVelocity(
                        previousRegion.center,
                        recoveredRegion.center,
                        dtSec,
                        alpha = if (strongRimLock) 0.50 else 0.35,
                    )
                    region = recoveredRegion
                    tracker.dropAllTracks()
                    trackAges.clear()
                    performanceProfiler.measure(TrackingPerformanceProfiler.Stage.FEATURE_REPLENISHMENT) {
                        prepareForManualSeeding(tracker)
                        seedFeatures(tracker, recoveredRegion)
                    }
                    activeTracksScratch.clear()
                    tracker.getActiveTracks(activeTracksScratch).forEach { track -> trackAges[track.featureId] = 1 }
                    val currentFeatures = activeFeaturePoints(tracker)
                    val rimConfidence = if (strongRimLock) {
                        (rimFallback.supportFraction * 0.95).coerceIn(0.65, 0.88)
                    } else {
                        (rimFallback.supportFraction * 0.85).coerceIn(0.35, 0.75)
                    }
                    return TrackingResult(
                        sample = TrackingSample(
                            timestampUs = timestampUs,
                            point = recoveredRegion.center,
                            confidence = rimConfidence,
                            status = if (strongRimLock) TrackingStatus.TRACKING else TrackingStatus.UNCERTAIN,
                        ),
                        region = recoveredRegion,
                        featurePoints = currentFeatures,
                        diagnostics = TrackingDiagnostics(
                            attemptedFeatures = attempted.coerceAtLeast(motions.size),
                            validFeatures = motions.size,
                            inlierFeatures = estimate?.inliers?.size ?: 0,
                            medianResidualPx = rimFallback.medianResidualPx,
                            spatialCoverage = estimate?.diagnostics?.spatialCoverage ?: 0.0,
                        ),
                    )
                }
            }
            // Conservative ZNCC template fallback for free points during brief blur/fold loss.
            // Requires high score (>= 0.80) and strong axis sharpness so complete occlusion stays LOST.
            val templateFallback = if (activeRim == null && activeTemplate != null) {
                activeTemplate.refineCenter(
                    gray = gray,
                    predictedCenter = predictedCenter,
                    searchRadiusPx = 10,
                    minScore = 0.80,
                )?.takeIf { max(it.weightX, it.weightY) >= 0.45 }
            } else {
                null
            }
            if (templateFallback != null) {
                if (uncertainStartTimestampUs == null) uncertainStartTimestampUs = timestampUs
                uncertainFrames++
                val uncertainElapsedUs = timestampUs - (uncertainStartTimestampUs ?: timestampUs)
                val withinBudget = uncertainFrames < config.maximumUncertainFrames ||
                    uncertainElapsedUs <= config.maximumUncertainDurationUs
                if (withinBudget) {
                    val fused = templateFallback.fuseWithPrediction(
                        predictedCenter = predictedCenter,
                        baseBlend = 0.85,
                        maxStepPx = 10.0,
                        frameWidth = frameWidth,
                        frameHeight = frameHeight,
                    )
                    val recoveredRegion = previousRegion.copy(center = fused)
                        .clampedTo(frameWidth, frameHeight)
                    updateKinematicVelocity(previousRegion.center, recoveredRegion.center, dtSec, alpha = 0.35)
                    region = recoveredRegion
                    tracker.dropAllTracks()
                    trackAges.clear()
                    performanceProfiler.measure(TrackingPerformanceProfiler.Stage.FEATURE_REPLENISHMENT) {
                        prepareForManualSeeding(tracker)
                        seedFeatures(tracker, recoveredRegion)
                    }
                    activeTracksScratch.clear()
                    tracker.getActiveTracks(activeTracksScratch).forEach { track -> trackAges[track.featureId] = 1 }
                    val currentFeatures = activeFeaturePoints(tracker)
                    val tplConfidence = (templateFallback.score * 0.72).coerceIn(0.30, 0.70)
                    return TrackingResult(
                        sample = TrackingSample(
                            timestampUs = timestampUs,
                            point = recoveredRegion.center,
                            confidence = tplConfidence,
                            status = TrackingStatus.UNCERTAIN,
                        ),
                        region = recoveredRegion,
                        featurePoints = currentFeatures,
                        diagnostics = TrackingDiagnostics(
                            attemptedFeatures = attempted.coerceAtLeast(motions.size),
                            validFeatures = motions.size,
                            inlierFeatures = estimate?.inliers?.size ?: 0,
                            medianResidualPx = estimate?.diagnostics?.medianResidualPx ?: 0.0,
                            spatialCoverage = estimate?.diagnostics?.spatialCoverage ?: 0.0,
                        ),
                    )
                }
            }
            lost = true
            return lostResult(timestampUs, attempted, motions.size)
        }

        var nextRegion = previousRegion.moved(estimate.dx, estimate.dy).clampedTo(frameWidth, frameHeight)
        val weak = estimate.inliers.size < config.minimumFeatures ||
            estimate.confidence < config.trackingConfidenceThreshold ||
            estimate.diagnostics.spatialCoverage < 0.05

        // Anisotropic covariance-fused elliptical rim re-anchoring eliminates cumulative KLT drift
        // across long sets and locks vertical accuracy even when a rack upright blocks one side.
        var rimAnchoredStrongly = false
        if (activeRim != null && (weak || trackedFrameCount % config.reanchorIntervalFrames.coerceAtLeast(1) == 0)) {
            val rimEstimate = EllipticalPlateReanchor.refineCenter(
                frame = frame,
                predictedCenter = nextRegion.center,
                signature = activeRim,
            )
            if (rimEstimate != null) {
                // Prior KLT precision scales with KLT confidence/inliers; rim information H comes
                // directly from aligned normal-edge inliers (high in visible axes, low in occluded axes).
                val kltPrecision = if (weak) {
                    max(2.0, estimate.inliers.size * 0.30)
                } else {
                    max(6.0, estimate.inliers.size * 0.75 * estimate.confidence)
                }
                val fusedCenter = rimEstimate.fuseWithPrediction(
                    predictedCenter = nextRegion.center,
                    kltPrecision = kltPrecision,
                    maxStepPx = max(6.0, activeRim.semiMajorPx * 0.24),
                    frameWidth = frameWidth,
                    frameHeight = frameHeight,
                )
                nextRegion = nextRegion.copy(center = fusedCenter).clampedTo(frameWidth, frameHeight)
                rimAnchoredStrongly = rimEstimate.supportFraction >= 0.45 && rimEstimate.coveredSectors >= 6
            }
        } else if (activeRim == null && activeTemplate != null) {
            // Smooth anisotropic ZNCC template re-anchoring against the immutable initial anchor:
            // eliminates cumulative KLT drift and locks vertical accuracy on 1D horizontal edges
            // while using a high correlation bar (>= 0.82) and gentle blending (0.18) so healthy
            // KLT trajectories never receive jitter or false pulls.
            val tplMatch = activeTemplate.refineCenter(
                gray = gray,
                predictedCenter = nextRegion.center,
                searchRadiusPx = if (weak) 8 else 5,
                minScore = if (weak) 0.78 else 0.82,
            )
            if (tplMatch != null) {
                val fusedCenter = tplMatch.fuseWithPrediction(
                    predictedCenter = nextRegion.center,
                    baseBlend = if (weak) 0.40 else 0.18,
                    maxStepPx = if (weak) 4.0 else 2.0,
                    frameWidth = frameWidth,
                    frameHeight = frameHeight,
                )
                nextRegion = nextRegion.copy(center = fusedCenter).clampedTo(frameWidth, frameHeight)
            }
        }

        region = nextRegion
        updateKinematicVelocity(
            from = previousRegion.center,
            to = nextRegion.center,
            dtSec = dtSec,
            alpha = if (weak) 0.30 else 0.55,
        )

        if (weak && !rimAnchoredStrongly) {
            if (uncertainStartTimestampUs == null) uncertainStartTimestampUs = timestampUs
            uncertainFrames++
        } else {
            uncertainFrames = 0
            uncertainStartTimestampUs = null
        }

        val uncertainElapsedUs = if (uncertainStartTimestampUs != null) {
            timestampUs - uncertainStartTimestampUs!!
        } else {
            0L
        }
        val exceededUncertainBudget = uncertainFrames >= config.maximumUncertainFrames &&
            uncertainElapsedUs > config.maximumUncertainDurationUs
        if (exceededUncertainBudget) {
            lost = true
            return TrackingResult(
                sample = TrackingSample(timestampUs, null, estimate.confidence, TrackingStatus.LOST),
                region = null,
                featurePoints = emptyList(),
                diagnostics = estimate.diagnostics,
            )
        }

        // Retain mature inlier support inside the target interior; prune outliers and out-of-ellipse
        // tracks before replenishment. Flat-patch tracks were already excluded from trackedMotions
        // and therefore from `inliers` above.
        val inliers = inlierSetScratch
        inliers.clear()
        inliers.addAll(estimate.inliers)
        val survivingIds = survivingIdsScratch
        survivingIds.clear()
        val plate = activePlateEllipse
        for (i in rawTrackedMotions.indices) {
            val (track, motion) = rawTrackedMotions[i]
            val pt = motion.to
            val outsidePlate = plate != null && plate.normalizedDistance(pt, nextRegion.center) > 1.08
            if (motion !in inliers || outsidePlate) {
                tracker.dropTrack(track)
                trackAges.remove(track.featureId)
            } else {
                survivingIds += track.featureId
                trackAges[track.featureId] = (trackAges[track.featureId] ?: 1) + 1
            }
        }
        inliers.clear()
        trackAges.keys.retainAll(survivingIds)

        val replenishThreshold = (config.targetFeatures * config.replenishmentRatio)
            .toInt()
            .coerceIn(config.minimumFeatures, config.targetFeatures)
        if (weak || tracker.totalActive < replenishThreshold) {
            performanceProfiler.measure(TrackingPerformanceProfiler.Stage.FEATURE_REPLENISHMENT) {
                prepareForManualSeeding(tracker)
                seedFeatures(tracker, nextRegion)
            }
            activeTracksScratch.clear()
            tracker.getActiveTracks(activeTracksScratch).forEach { track ->
                if (track.featureId !in trackAges) trackAges[track.featureId] = 1
            }
        }
        val currentFeatures = activeFeaturePoints(tracker)

        val effectiveWeak = weak && !rimAnchoredStrongly
        return TrackingResult(
            sample = TrackingSample(
                timestampUs = timestampUs,
                point = nextRegion.center,
                confidence = if (rimAnchoredStrongly) max(estimate.confidence, 0.72) else estimate.confidence,
                status = if (effectiveWeak) TrackingStatus.UNCERTAIN else TrackingStatus.TRACKING,
            ),
            region = nextRegion,
            featurePoints = currentFeatures,
            diagnostics = estimate.diagnostics,
        )
    }

    private fun updateKinematicVelocity(from: ImagePoint, to: ImagePoint, dtSec: Double, alpha: Double) {
        val instVx = (to.x - from.x) / dtSec
        val instVy = (to.y - from.y) / dtSec
        if (!instVx.isFinite() || !instVy.isFinite()) return
        if (!hasVelocityEstimate) {
            velocityXPxPerSec = instVx
            velocityYPxPerSec = instVy
            hasVelocityEstimate = true
        } else {
            velocityXPxPerSec = velocityXPxPerSec * (1.0 - alpha) + instVx * alpha
            velocityYPxPerSec = velocityYPxPerSec * (1.0 - alpha) + instVy * alpha
        }
    }

    override fun reset() {
        klt = null
        activeTracksScratch.clear()
        previousPositionsScratch.clear()
        survivingIdsScratch.clear()
        rawTrackedMotionsScratch.clear()
        keptTrackedMotionsScratch.clear()
        motionsScratch.clear()
        inlierSetScratch.clear()
        frameWidth = 0
        frameHeight = 0
        region = null
        activePlateEllipse = null
        rimSignature = null
        freePointTemplate = null
        seedCoreLuma = null
        seedCoreSpan = 255
        trackedFrameCount = 0
        lastTimestampUs = null
        uncertainFrames = 0
        uncertainStartTimestampUs = null
        velocityXPxPerSec = 0.0
        velocityYPxPerSec = 0.0
        hasVelocityEstimate = false
        trackAges.clear()
        lumaGainLut = null
        lost = false
    }

    private fun ensureEngine(frame: GrayFrame) {
        frameWidth = frame.width
        frameHeight = frame.height
        gray = GrayU8(frame.width, frame.height)
        // derivX/derivY are only reshaped to ROI size inside seedFeatures(); keep them tiny here
        // to save 1-2 MB of permanent full-frame ShortArray heap on budget devices.
        derivX = GrayS16(1, 1)
        derivY = GrayS16(1, 1)
        val kltConfig = ConfigPKlt().apply {
            templateRadius = 4
            toleranceFB = this@PyramidalKltMotionTracker.config.forwardBackwardTolerancePx
            pyramidLevels = ConfigDiscreteLevels.minSize(24)
            maximumTracks = ConfigLength.fixed(this@PyramidalKltMotionTracker.config.targetFeatures.toDouble())
            this.config.maxPerPixelError = 30f
            this.config.maxIterations = 20
        }
        val detectorConfig = ConfigPointDetector().apply {
            type = PointDetectorTypes.SHI_TOMASI
            general.maxFeatures = config.targetFeatures
            general.radius = 3
            general.threshold = 1f
        }
        klt = FactoryPointTracker.klt(
            kltConfig,
            DerivativeType.SOBEL,
            detectorConfig,
            GrayU8::class.java,
            GrayS16::class.java,
        )
    }

    private fun computeDimSceneGainLut(
        frame: GrayFrame,
        targetRegion: ImageRegion,
        isFreePoint: Boolean,
    ): ByteArray? {
        val halfW = targetRegion.width / 2.0 + 12.0
        val halfH = targetRegion.height / 2.0 + 12.0
        val x0 = floor(targetRegion.center.x - halfW).toInt().coerceIn(0, frame.width - 1)
        val y0 = floor(targetRegion.center.y - halfH).toInt().coerceIn(0, frame.height - 1)
        val x1 = ceil(targetRegion.center.x + halfW).toInt().coerceIn(x0 + 1, frame.width)
        val y1 = ceil(targetRegion.center.y + halfH).toInt().coerceIn(y0 + 1, frame.height)
        var minV = 255
        var maxV = 0
        for (y in y0 until y1) {
            val row = y * frame.width
            for (x in x0 until x1) {
                val v = frame.pixels[row + x].toInt() and 0xFF
                if (v < minV) minV = v
                if (v > maxV) maxV = v
            }
        }
        val span = maxV - minV
        // 1. Uniformly dim scene (plate or free point): linear stretch across full ROI.
        if (span in 10..95 && maxV < 150) {
            val offset = (minV - 4).coerceAtLeast(0)
            val gain = (190.0 / span).coerceIn(1.25, 4.5)
            return ByteArray(256) { v ->
                ((v - offset) * gain).toInt().coerceIn(0, 255).toByte()
            }
        }
        // 2. High-dynamic-range free point (e.g. dark hoodie/garment in front of a bright gym):
        // check the inner core around the tapped point. If the core itself is dark and compressed,
        // apply a smooth monotonic piecewise-linear shadow boost that reveals subtle garment folds
        // while keeping bright highlights ordered without clipping flat to 255.
        if (isFreePoint) {
            val coreHalfW = (targetRegion.width * 0.23).coerceAtLeast(8.0)
            val coreHalfH = (targetRegion.height * 0.23).coerceAtLeast(8.0)
            val cx0 = floor(targetRegion.center.x - coreHalfW).toInt().coerceIn(0, frame.width - 1)
            val cy0 = floor(targetRegion.center.y - coreHalfH).toInt().coerceIn(0, frame.height - 1)
            val cx1 = ceil(targetRegion.center.x + coreHalfW).toInt().coerceIn(cx0 + 1, frame.width)
            val cy1 = ceil(targetRegion.center.y + coreHalfH).toInt().coerceIn(cy0 + 1, frame.height)
            val hist = IntArray(256)
            var count = 0
            for (y in cy0 until cy1) {
                val row = y * frame.width
                for (x in cx0 until cx1) {
                    hist[frame.pixels[row + x].toInt() and 0xFF]++
                    count++
                }
            }
            if (count >= 64) {
                val p5 = histogramPercentile(hist, count, 0.05)
                val p50 = histogramPercentile(hist, count, 0.50)
                val p95 = histogramPercentile(hist, count, 0.95)
                val coreSpan = p95 - p5
                if (p50 < 85 && p95 < 115 && coreSpan in 6..75) {
                    val floorIn = (p5 - 8).coerceAtLeast(0)
                    val kneeIn = (p95 + 18).coerceIn(floorIn + 36, 135)
                    val kneeOut = 165.0
                    val lowSlope = (kneeOut / (kneeIn - floorIn)).coerceIn(1.4, 2.4)
                    val kneeY = ((kneeIn - floorIn) * lowSlope).coerceAtMost(195.0)
                    val highSpan = (255 - kneeIn).coerceAtLeast(1)
                    return ByteArray(256) { v ->
                        val mapped = when {
                            v <= floorIn -> 0.0
                            v <= kneeIn -> (v - floorIn) * lowSlope
                            else -> kneeY + (v - kneeIn).toDouble() / highSpan * (255.0 - kneeY)
                        }
                        mapped.roundToInt().coerceIn(0, 255).toByte()
                    }
                }
            }
        }
        return null
    }

    private fun computeCoreLumaStats(image: GrayU8, center: ImagePoint): Pair<Double, Int> {
        val cx = center.x.roundToInt()
        val cy = center.y.roundToInt()
        val x0 = (cx - 7).coerceIn(0, image.width - 1)
        val y0 = (cy - 7).coerceIn(0, image.height - 1)
        val x1 = (cx + 8).coerceIn(x0 + 1, image.width)
        val y1 = (cy + 8).coerceIn(y0 + 1, image.height)
        val hist = IntArray(256)
        var count = 0
        for (y in y0 until y1) {
            val row = y * image.stride
            for (x in x0 until x1) {
                hist[image.data[row + x].toInt() and 0xFF]++
                count++
            }
        }
        if (count == 0) return 128.0 to 255
        val p5 = histogramPercentile(hist, count, 0.05)
        val p50 = histogramPercentile(hist, count, 0.50)
        val p95 = histogramPercentile(hist, count, 0.95)
        return p50.toDouble() to (p95 - p5)
    }

    private fun computeRawCoreLumaSpan(frame: GrayFrame, center: ImagePoint): Int {
        val cx = center.x.roundToInt()
        val cy = center.y.roundToInt()
        val x0 = (cx - 7).coerceIn(0, frame.width - 1)
        val y0 = (cy - 7).coerceIn(0, frame.height - 1)
        val x1 = (cx + 8).coerceIn(x0 + 1, frame.width)
        val y1 = (cy + 8).coerceIn(y0 + 1, frame.height)
        val hist = IntArray(256)
        var count = 0
        for (y in y0 until y1) {
            val row = y * frame.width
            for (x in x0 until x1) {
                hist[frame.pixels[row + x].toInt() and 0xFF]++
                count++
            }
        }
        if (count == 0) return 255
        return histogramPercentile(hist, count, 0.95) - histogramPercentile(hist, count, 0.05)
    }

    private fun histogramPercentile(hist: IntArray, total: Int, q: Double): Int {
        val target = (total * q).toInt().coerceIn(1, total)
        var acc = 0
        for (v in 0..255) {
            acc += hist[v]
            if (acc >= target) return v
        }
        return 255
    }

    private fun localPatchSpan(image: GrayU8, x: Double, y: Double, halfRadius: Int): Int {
        val cx = x.roundToInt()
        val cy = y.roundToInt()
        val x0 = (cx - halfRadius).coerceIn(0, image.width - 1)
        val y0 = (cy - halfRadius).coerceIn(0, image.height - 1)
        val x1 = (cx + halfRadius).coerceIn(x0, image.width - 1)
        val y1 = (cy + halfRadius).coerceIn(y0, image.height - 1)
        var mn = 255
        var mx = 0
        val data = image.data
        val stride = image.stride
        for (py in y0..y1) {
            val row = py * stride
            for (px in x0..x1) {
                val v = data[row + px].toInt() and 0xFF
                if (v < mn) mn = v
                if (v > mx) mx = v
            }
        }
        return (mx - mn).coerceAtLeast(0)
    }

    private fun localPatchMean(image: GrayU8, x: Double, y: Double, halfRadius: Int): Double {
        val cx = x.roundToInt()
        val cy = y.roundToInt()
        val x0 = (cx - halfRadius).coerceIn(0, image.width - 1)
        val y0 = (cy - halfRadius).coerceIn(0, image.height - 1)
        val x1 = (cx + halfRadius).coerceIn(x0, image.width - 1)
        val y1 = (cy + halfRadius).coerceIn(y0, image.height - 1)
        var sum = 0
        var count = 0
        val data = image.data
        val stride = image.stride
        for (py in y0..y1) {
            val row = py * stride
            for (px in x0..x1) {
                sum += data[row + px].toInt() and 0xFF
                count++
            }
        }
        return if (count > 0) sum.toDouble() / count else 128.0
    }

    private fun copyFrame(frame: GrayFrame) {
        gray.reshape(frame.width, frame.height)
        val lut = lumaGainLut
        if (lut == null) {
            frame.pixels.copyInto(gray.data, destinationOffset = 0, startIndex = 0, endIndex = frame.pixels.size)
        } else {
            val src = frame.pixels
            val dst = gray.data
            for (i in src.indices) {
                dst[i] = lut[src[i].toInt() and 0xFF]
            }
        }
    }

    /**
     * PointTrackerKltPyramid leaves its low-level descriptor on the previous pyramid after
     * forward-backward validation. spawnTracks() selects the current pyramid. Only its temporary
     * global tracks are discarded; mature ROI tracks must retain their identity and descriptors.
     */
    private fun prepareForManualSeeding(tracker: PointTrackerKltPyramid<GrayU8, GrayS16>) {
        val activeTracks = tracker.totalActive
        if (activeTracks == 0) {
            tracker.spawnTracks()
            tracker.getNewTracks(null).toList().forEach(tracker::dropTrack)
            return
        }

        val originalMaximumTracks = tracker.configMaxTracks.copy()
        tracker.configMaxTracks = ConfigLength.fixed(activeTracks.toDouble())
        try {
            tracker.spawnTracks()
            check(tracker.getNewTracks(null).isEmpty()) {
                "Selecting the current KLT pyramid must not spawn global tracks."
            }
        } finally {
            tracker.configMaxTracks = originalMaximumTracks
        }
    }

    private fun seedFeatures(
        tracker: PointTrackerKltPyramid<GrayU8, GrayS16>,
        targetRegion: ImageRegion,
    ) {
        val selected = activeFeaturePoints(tracker).toMutableList()
        if (selected.size >= config.targetFeatures) return

        val pad = 8
        val halfW = targetRegion.width / 2.0
        val halfH = targetRegion.height / 2.0
        val x0 = floor(targetRegion.center.x - halfW - pad).toInt().coerceIn(0, gray.width - 1)
        val y0 = floor(targetRegion.center.y - halfH - pad).toInt().coerceIn(0, gray.height - 1)
        val x1 = ceil(targetRegion.center.x + halfW + pad).toInt().coerceIn(x0 + 1, gray.width)
        val y1 = ceil(targetRegion.center.y + halfH + pad).toInt().coerceIn(y0 + 1, gray.height)
        val roiWidth = x1 - x0
        val roiHeight = y1 - y0
        if (roiWidth < 8 || roiHeight < 8) return

        roiGray.reshape(roiWidth, roiHeight)
        var minVal = 255
        var maxVal = 0
        for (row in 0 until roiHeight) {
            val srcOffset = (y0 + row) * gray.stride + x0
            val dstOffset = row * roiWidth
            System.arraycopy(gray.data, srcOffset, roiGray.data, dstOffset, roiWidth)
            for (col in 0 until roiWidth) {
                val v = roiGray.data[dstOffset + col].toInt() and 0xFF
                if (v < minVal) minVal = v
                if (v > maxVal) maxVal = v
            }
        }
        val maximumNewFeatures = if (selected.isEmpty()) {
            config.targetFeatures
        } else {
            minOf(config.targetFeatures - selected.size, selected.size)
        }
        var added = 0
        val plate = activePlateEllipse

        val halfSide = min(halfW, halfH).coerceAtLeast(8.0)
        val coreLumaRef = seedCoreLuma
        val uniformCore = plate == null && seedCoreSpan < 55 && coreLumaRef != null

        fun addCandidatesFromRoi(sourceRoi: GrayU8, maxPlateNormDist: Double, allowOuterContrastMismatch: Boolean = true) {
            if (added >= maximumNewFeatures) return
            derivX.reshape(roiWidth, roiHeight)
            derivY.reshape(roiWidth, roiHeight)
            gradient.process(sourceRoi, derivX, derivY)
            featureDetector.process(sourceRoi, derivX, derivY, null, null, null)
            val margin = 6.0
            val candidates = featureDetector.maximums.toList()
                .map { ImagePoint(it.x.toDouble() + x0, it.y.toDouble() + y0) }
                .filter { pt ->
                    targetRegion.contains(pt, margin) &&
                        (plate == null || plate.normalizedDistance(pt, targetRegion.center) <= maxPlateNormDist) &&
                        (plate != null || localPatchSpan(gray, pt.x, pt.y, halfRadius = 3) >= MIN_SEED_PATCH_SPAN) &&
                        (allowOuterContrastMismatch || !uniformCore ||
                            hypot(pt.x - targetRegion.center.x, pt.y - targetRegion.center.y) <= halfSide * 0.58 ||
                            abs(localPatchMean(gray, pt.x, pt.y, halfRadius = 2) - coreLumaRef!!) <= 75.0)
                }
                .sortedBy { pt ->
                    if (plate != null) {
                        plate.normalizedDistance(pt, targetRegion.center)
                    } else {
                        val dist = hypot(pt.x - targetRegion.center.x, pt.y - targetRegion.center.y)
                        val lumaPenalty = if (uniformCore && dist > halfSide * 0.45) {
                            (abs(localPatchMean(gray, pt.x, pt.y, halfRadius = 2) - coreLumaRef!!) - 45.0)
                                .coerceAtLeast(0.0) * 0.55
                        } else {
                            0.0
                        }
                        val span = localPatchSpan(gray, pt.x, pt.y, halfRadius = 3)
                        val weakPenalty = if (span < 18) (18 - span) * 1.2 else 0.0
                        dist + lumaPenalty + weakPenalty
                    }
                }
            for (candidate in candidates) {
                if (selected.all { hypot(it.x - candidate.x, it.y - candidate.y) >= config.featureSpacingPx } &&
                    tracker.addTrack(candidate.x, candidate.y) != null
                ) {
                    selected += candidate
                    added++
                    if (added >= maximumNewFeatures) break
                }
            }
        }

        // Pass 1: standard raw-luma Shi-Tomasi inside the clean interior (<= 0.88 for plates).
        // For uniform free-point cores (e.g. dark hoodie near a bright gym background), first
        // populate with center/foreground-compatible features before considering outer-ring edges.
        addCandidatesFromRoi(roiGray, maxPlateNormDist = 0.88, allowOuterContrastMismatch = !uniformCore)
        if (uniformCore && selected.size < config.minimumFeatures) {
            addCandidatesFromRoi(roiGray, maxPlateNormDist = 0.88, allowOuterContrastMismatch = true)
        }

        // Pass 2 (low-light / low-contrast resilience): if raw luma yielded too few corners on a
        // genuinely textured ROI (span >= 8 prevents amplifying flat/blank noise), linearly stretch
        // the ROI dynamic range to [0..255] so subtle corners on dark plates, bare barbell sleeves,
        // or dark clothing become detectable without affecting bright scenes.
        val contrastSpan = maxVal - minVal
        var stretchedRoi: GrayU8? = null
        if (selected.size < config.minimumFeatures && contrastSpan in 8..150) {
            roiStretched.reshape(roiWidth, roiHeight)
            val scale = 255.0 / contrastSpan
            for (idx in 0 until roiWidth * roiHeight) {
                val raw = roiGray.data[idx].toInt() and 0xFF
                roiStretched.data[idx] = ((raw - minVal) * scale).toInt().coerceIn(0, 255).toByte()
            }
            stretchedRoi = roiStretched
            addCandidatesFromRoi(roiStretched, maxPlateNormDist = 0.88)
        }

        // Pass 3 (matte-black plates in dim gyms): if the interior <= 0.88 still lacks features,
        // include the high-contrast rim boundary (<= 1.04) so confirmed plates never block tracking.
        if (plate != null && selected.size < config.minimumFeatures) {
            addCandidatesFromRoi(stretchedRoi ?: roiGray, maxPlateNormDist = 1.04)
        }
    }

    private fun activeFeaturePoints(tracker: PointTrackerKltPyramid<GrayU8, GrayS16>): List<ImagePoint> {
        if (!config.emitFeaturePoints) return emptyList()
        activeTracksScratch.clear()
        return tracker.getActiveTracks(activeTracksScratch).map { ImagePoint(it.pixel.x, it.pixel.y) }
    }

    private fun lostResult(timestampUs: Long, attempted: Int, valid: Int): TrackingResult = TrackingResult(
        sample = TrackingSample(timestampUs, null, 0.0, TrackingStatus.LOST),
        region = null,
        featurePoints = emptyList(),
        diagnostics = TrackingDiagnostics(
            attemptedFeatures = attempted.coerceAtLeast(valid),
            validFeatures = valid,
            inlierFeatures = 0,
            medianResidualPx = 0.0,
            spatialCoverage = 0.0,
        ),
    )
}

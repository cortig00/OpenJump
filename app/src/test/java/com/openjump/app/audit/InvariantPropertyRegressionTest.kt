package com.openjump.app.audit

import com.openjump.app.angles.AngleGeometry
import com.openjump.app.angles.AngleMeasurement
import com.openjump.app.angles.AnglePoint
import com.openjump.app.data.AthleteHistoryCursor
import com.openjump.app.data.RecentEncoderSession
import com.openjump.app.data.RecentMeasurement
import com.openjump.app.data.export.CsvDataExportWriter
import com.openjump.app.encoder.LocalPolynomialKinematics
import com.openjump.app.encoder.MetricPoint
import com.openjump.app.math.BilateralComparisonCalculator
import com.openjump.app.math.JumpMath
import com.openjump.app.measurement.MetricScale
import com.openjump.app.measurement.PlanePerspectiveModel
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.tracking.VideoPresentationGeometry
import com.openjump.app.ui.angles.distanceToSegment
import com.openjump.app.ui.angles.interiorArcSpec
import com.openjump.app.ui.history.AngleAnalysisHistoryEntry
import com.openjump.app.ui.history.AngleHistorySource
import com.openjump.app.ui.history.MeasurementHistoryItem
import com.openjump.app.ui.history.historyRowKey
import com.openjump.app.ui.history.kindKey
import com.openjump.app.ui.history.mergeMeasurementHistory
import com.openjump.app.ui.selector.CropAlignment
import com.openjump.app.ui.selector.VideoCoordinateMapper
import com.openjump.app.ui.selector.VideoScaleMode
import com.openjump.app.ui.selector.ViewportSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * Automated property-based / generative regression tests for formally verified invariants across
 * OpenJump's core mathematical, kinematic, geometric, coordinate-mapping, export, and pagination
 * subsystems.
 *
 * All PRNG seeds are fixed so every test is 100% deterministic and fast on the JVM.
 */
class InvariantPropertyRegressionTest {

    // =========================================================================
    // 1. JUMP PHYSICS & BILATERAL ASYMMETRY
    // =========================================================================

    @Test
    fun prop_jumpMath_energyConservationAndStrictMonotonicity() {
        val rng = Random(0xA0D1_0001L)
        repeat(1_000) {
            val takeoffUs = rng.nextLong(0L, 600_000_000L)
            val flight1Us = rng.nextLong(JumpMath.MIN_FLIGHT_TIME_US, 1_400_000L)
            val flight2Us = flight1Us + rng.nextLong(1L, 500_000L)
            val tttUs = rng.nextLong(1_000L, 2_000_000L)

            val f1 = JumpMath.computeFlight(takeoffUs, takeoffUs + flight1Us)
            val f2 = JumpMath.computeFlight(takeoffUs, takeoffUs + flight2Us)

            // Inv JUMP-01: Conservation of mechanical energy v_0^2 / (2g) == h
            assertEquals(
                f1.heightM,
                f1.takeoffVelocityMS * f1.takeoffVelocityMS / (2.0 * JumpMath.GRAVITY),
                1e-12 * maxOf(1.0, f1.heightM),
            )
            // Inv JUMP-02: Unit scaling consistency
            assertEquals(f1.heightM * 100.0, f1.heightCm, 1e-12 * maxOf(1.0, f1.heightCm))
            assertEquals(f1.flightTimeS * 1000.0, f1.flightTimeMs, 1e-12 * maxOf(1.0, f1.flightTimeMs))
            // Inv JUMP-03: Translation invariance in PTS origin
            val shifted = JumpMath.computeFlight(takeoffUs + 9_876_543L, takeoffUs + 9_876_543L + flight1Us)
            assertEquals(f1, shifted)
            // Inv JUMP-04: Strict monotonicity in flight time
            assertTrue(f2.heightM > f1.heightM)
            assertTrue(f2.takeoffVelocityMS > f1.takeoffVelocityMS)

            // Inv JUMP-05: RSI-mod == heightM / timeToTakeoffS
            val full = JumpMath.compute(takeoffUs - tttUs, takeoffUs, takeoffUs + flight1Us)
            assertEquals(full.heightM / full.timeToTakeoffS, full.rsiMod, 1e-12 * maxOf(1.0, full.rsiMod))
        }
    }

    @Test
    fun prop_bilateralAsymmetry_symmetryRangeScaleInvarianceAndIdentity() {
        val rng = Random(0xA0D1_0002L)
        repeat(1_000) {
            val left = rng.nextDouble(0.1, 100.0)
            val right = rng.nextDouble(0.1, 100.0)
            val scale = rng.nextDouble(0.05, 50.0)

            val asymLR = BilateralComparisonCalculator.asymmetryPercentage(left, right)
            val asymRL = BilateralComparisonCalculator.asymmetryPercentage(right, left)
            val asymScaled = BilateralComparisonCalculator.asymmetryPercentage(left * scale, right * scale)

            // Inv BIL-01: Symmetry
            assertEquals(asymLR, asymRL, 1e-12)
            // Inv BIL-02: Bounded in [0, 100)
            assertTrue("Asymmetry must be in [0, 100): $asymLR", asymLR >= 0.0 && asymLR < 100.0)
            // Inv BIL-03: Zero iff equal
            assertEquals(0.0, BilateralComparisonCalculator.asymmetryPercentage(left, left), 0.0)
            // Inv BIL-04: Positive homogeneous (scale-invariant)
            assertEquals(asymLR, asymScaled, 1e-9)
        }
    }

    // =========================================================================
    // 2. PLANAR PERSPECTIVE CHOLESKY RECTIFICATION & METRIC SCALE
    // =========================================================================

    @Test
    fun prop_planePerspectiveModel_choleskyFactorizationAndEllipseRectification() {
        val rng = Random(0xA0D1_0003L)
        repeat(1_000) {
            val major = rng.nextDouble(20.0, 600.0)
            val ratio = rng.nextDouble(0.35, 1.0)
            val minor = major * ratio
            val phi = rng.nextDouble(-PI, PI)
            val refLenM = rng.nextDouble(0.20, 0.60)
            val model = PlanePerspectiveModel(major, minor, phi)

            val a = major / 2.0
            val b = minor / 2.0
            val cosP = cos(phi)
            val sinP = sin(phi)
            val sigmaXX = a * a * cosP * cosP + b * b * sinP * sinP
            val sigmaYY = a * a * sinP * sinP + b * b * cosP * cosP
            val sigmaXY = (a * a - b * b) * sinP * cosP

            // Inv CAL-01: Exact Cholesky identity Σ = L L^T
            assertEquals(sigmaXX, model.l11 * model.l11, 1e-7 * sigmaXX)
            assertEquals(sigmaXY, model.l11 * model.l21, 1e-7 * maxOf(1.0, abs(sigmaXY)))
            assertEquals(sigmaYY, model.l21 * model.l21 + model.l22 * model.l22, 1e-7 * sigmaYY)
            // Inv CAL-02: Area determinant det(L) = l11 * l22 = a * b
            assertEquals(a * b, model.l11 * model.l22, 1e-7 * (a * b))

            // Inv CAL-03: Every point on the projected plate ellipse maps to a physical circle of radius R = D/2!
            val theta = rng.nextDouble(0.0, 2.0 * PI)
            val localX = a * cos(theta)
            val localY = b * sin(theta)
            val dxPx = localX * cosP - localY * sinP
            val dyPx = localX * sinP + localY * cosP
            val (mx, my) = model.displacementToMeters(dxPx, dyPx, refLenM)
            assertEquals(
                "Rectified ellipse boundary point must lie on circle of radius D/2",
                refLenM / 2.0,
                hypot(mx, my),
                1e-7 * refLenM,
            )

            // Inv CAL-04: Circular plate produces exact isotropic scale
            val circle = PlanePerspectiveModel.circular(major, phi)
            assertEquals(major, circle.effectiveHorizontalDiameterPx, 1e-9)
            assertEquals(major, circle.effectiveVerticalDiameterPx, 1e-9)
            assertEquals(0.0, circle.l21, 1e-9)

            // Inv CAL-05: MetricScale.createFromEllipse preserves metersPerPixel == D / effectiveVerticalDiameterPx
            val cal = MetricScale.createFromEllipse(0, ImagePoint(500.0, 500.0), model, refLenM)
            assertEquals(refLenM / model.effectiveVerticalDiameterPx, cal.metersPerPixel, 1e-12)
        }
    }

    // =========================================================================
    // 3. LOCAL POLYNOMIAL KINEMATICS (EXACT CUBIC RECOVERY ON IRREGULAR VFR)
    // =========================================================================

    @Test
    fun prop_localPolynomialKinematics_exactCubicRecoveryOnIrregularVfrTimestamps() {
        val rng = Random(0xA0D1_0004L)
        repeat(300) {
            val ax0 = rng.nextDouble(-1.0, 1.0)
            val ax1 = rng.nextDouble(-2.0, 2.0)
            val ax2 = rng.nextDouble(-3.0, 3.0)
            val ax3 = rng.nextDouble(-4.0, 4.0)
            val ay0 = rng.nextDouble(-1.0, 1.0)
            val ay1 = rng.nextDouble(-2.0, 2.0)
            val ay2 = rng.nextDouble(-3.0, 3.0)
            val ay3 = rng.nextDouble(-4.0, 4.0)

            // Irregular VFR timestamps (~60-120 fps jitter)
            var tUs = 100_000L
            val observations = (0 until 15).map { idx ->
                if (idx > 0) tUs += rng.nextLong(6_500L, 19_500L)
                val t = (tUs - 100_000L) / 1_000_000.0
                val px = ax0 + ax1 * t + ax2 * t * t + ax3 * t * t * t
                val py = ay0 + ay1 * t + ay2 * t * t + ay3 * t * t * t
                LocalPolynomialKinematics.Observation(
                    timeUs = tUs,
                    point = MetricPoint(px, py),
                    confidence = rng.nextDouble(0.4, 1.0),
                    block = 0,
                )
            }

            val estimates = LocalPolynomialKinematics.estimateAll(observations, windowSize = 7)
            observations.forEachIndexed { i, obs ->
                val est = estimates[i]
                assertNotNull("Estimate $i should not be null for 15-sample block", est)
                val t = (obs.timeUs - 100_000L) / 1_000_000.0
                val expectedVx = ax1 + 2.0 * ax2 * t + 3.0 * ax3 * t * t
                val expectedVy = ay1 + 2.0 * ay2 * t + 3.0 * ay3 * t * t

                // Inv KIN-01: Zero bias on degree <= 3 polynomials regardless of VFR spacing or weights
                assertEquals(obs.point.x, est!!.point.x, 1e-7)
                assertEquals(obs.point.y, est.point.y, 1e-7)
                assertEquals(expectedVx, est.velocityX, 1e-5)
                assertEquals(expectedVy, est.velocityY, 1e-5)
                assertEquals(0.0, est.residualM, 1e-7)
            }
        }
    }

    // =========================================================================
    // 4. ANGLE GEOMETRY & INTERIOR ARC SPEC
    // =========================================================================

    @Test
    fun prop_angleGeometry_rangeSymmetryAndEuclideanSimilarityInvariance() {
        val rng = Random(0xA0D1_0005L)
        repeat(1_000) {
            val b = AnglePoint(rng.nextDouble(0.0, 2000.0), rng.nextDouble(0.0, 2000.0))
            val r1 = rng.nextDouble(1.0, 800.0)
            val r2 = rng.nextDouble(1.0, 800.0)
            val th1 = rng.nextDouble(-PI, PI)
            val th2 = rng.nextDouble(-PI, PI)
            val a = AnglePoint(b.x + r1 * cos(th1), b.y + r1 * sin(th1))
            val c = AnglePoint(b.x + r2 * cos(th2), b.y + r2 * sin(th2))

            val mABC = AngleGeometry.measure(a, b, c) as AngleMeasurement.Measured
            val mCBA = AngleGeometry.measure(c, b, a) as AngleMeasurement.Measured

            // Inv ANG-01: Range [0, 180]
            assertTrue(mABC.degrees in 0.0..180.0)
            // Inv ANG-02: Vertex symmetry ∠(A,B,C) == ∠(C,B,A)
            assertEquals(mABC.degrees, mCBA.degrees, 1e-11)

            // Inv ANG-03: Similarity invariance (translation + rotation + uniform scaling + reflection)
            val tx = rng.nextDouble(-5000.0, 5000.0)
            val ty = rng.nextDouble(-5000.0, 5000.0)
            val scale = rng.nextDouble(0.01, 100.0)
            val rot = rng.nextDouble(-PI, PI)
            val reflect = if (rng.nextBoolean()) 1.0 else -1.0
            val cosR = cos(rot)
            val sinR = sin(rot)
            fun transform(p: AnglePoint): AnglePoint {
                val sx = p.x * scale * reflect
                val sy = p.y * scale
                return AnglePoint(sx * cosR - sy * sinR + tx, sx * sinR + sy * cosR + ty)
            }
            val mTrans = AngleGeometry.measure(transform(a), transform(b), transform(c)) as AngleMeasurement.Measured
            assertEquals(mABC.degrees, mTrans.degrees, 1e-8)

            // Inv ANG-04: interiorArcSpec sweep magnitude matches AngleGeometry.measure and never exceeds 180°
            val arc = interiorArcSpec(
                sideAView = ImagePoint(a.x, a.y),
                vertexView = ImagePoint(b.x, b.y),
                sideCView = ImagePoint(c.x, c.y),
                minRadiusPx = 14.0,
                maxRadiusPx = 72.0,
            )
            assertNotNull(arc)
            assertTrue(arc!!.startAngleDegrees in 0.0..360.0)
            assertTrue(arc.sweepAngleDegrees > -180.0 && arc.sweepAngleDegrees <= 180.0)
            assertEquals(mABC.degrees, abs(arc.sweepAngleDegrees), 1e-8)
            assertTrue(arc.radiusPx <= minOf(r1, r2) + 1e-9 && arc.radiusPx <= 72.0 + 1e-9)

            // Inv ANG-05: distanceToSegment is symmetric in endpoints and <= distance to either endpoint
            val p = ImagePoint(rng.nextDouble(0.0, 2000.0), rng.nextDouble(0.0, 2000.0))
            val d1 = distanceToSegment(p, ImagePoint(a.x, a.y), ImagePoint(b.x, b.y))
            val d2 = distanceToSegment(p, ImagePoint(b.x, b.y), ImagePoint(a.x, a.y))
            assertEquals(d1, d2, 1e-9)
            assertTrue(d1 >= 0.0 && d1 <= hypot(p.x - a.x, p.y - a.y) + 1e-9)
            assertTrue(d1 <= hypot(p.x - b.x, p.y - b.y) + 1e-9)
        }
    }

    // =========================================================================
    // 5. VIDEO COORDINATE MAPPER ROUND-TRIP
    // =========================================================================

    @Test
    fun prop_videoCoordinateMapper_roundTripBijectionInsideVisibleRegion() {
        val rng = Random(0xA0D1_0006L)
        repeat(500) {
            val vidW = rng.nextInt(320, 3841)
            val vidH = rng.nextInt(240, 2161)
            val vpW = rng.nextDouble(200.0, 1600.0)
            val vpH = rng.nextDouble(200.0, 2400.0)
            val mode = if (rng.nextBoolean()) VideoScaleMode.FIT else VideoScaleMode.CROP
            val allowFitZoom = rng.nextBoolean()
            val zoom = rng.nextDouble(1.0, 4.0)
            val alignment = CropAlignment(rng.nextDouble(0.0, 1.0), rng.nextDouble(0.0, 1.0))

            val mapper = VideoCoordinateMapper(
                video = VideoPresentationGeometry(vidW, vidH),
                viewport = ViewportSize(vpW, vpH),
                scaleMode = mode,
                cropAlignment = alignment,
                zoom = zoom,
                allowFitZoom = allowFitZoom,
            )

            // Pick a view point strictly inside intersection of viewport and contentRect
            val xLo = maxOf(0.0, mapper.contentRect.left) + 1e-3
            val xHi = minOf(vpW, mapper.contentRect.right) - 1e-3
            val yLo = maxOf(0.0, mapper.contentRect.top) + 1e-3
            val yHi = minOf(vpH, mapper.contentRect.bottom) - 1e-3
            if (xLo < xHi && yLo < yHi) {
                val viewPt = ImagePoint(rng.nextDouble(xLo, xHi), rng.nextDouble(yLo, yHi))
                val videoPt = mapper.viewToVideo(viewPt)
                assertNotNull("Visible point must map to video coordinates", videoPt)
                assertTrue(videoPt!!.x in -1e-6..(vidW - 1.0 + 1e-6))
                assertTrue(videoPt.y in -1e-6..(vidH - 1.0 + 1e-6))

                val roundTripped = mapper.videoToView(videoPt)
                assertEquals(viewPt.x, roundTripped.x, 1e-6)
                assertEquals(viewPt.y, roundTripped.y, 1e-6)
            }
        }
    }

    // =========================================================================
    // 6. CSV FORMULA INJECTION NEUTRALIZATION
    // =========================================================================

    @Test
    fun prop_csvCell_neutralizesFormulaPrefixesWithLeadingWhitespaceOrControlChars() {
        val prefixes = listOf("=", "+", "-", "@")
        val leadingNoise = listOf("", " ", "\t", "  \t ", "\u0000", "\u000B", "\u001F")
        for (noise in leadingNoise) {
            for (prefix in prefixes) {
                val payload = "${noise}${prefix}SUM(A1:A10)"
                val cell = CsvDataExportWriter.cell(payload)
                val unquoted = if (cell.startsWith("\"") && cell.endsWith("\"")) {
                    cell.substring(1, cell.length - 1).replace("\"\"", "\"")
                } else {
                    cell
                }
                assertTrue(
                    "CSV cell for '$payload' must be neutralized with leading single quote, got: $cell",
                    unquoted.startsWith("'"),
                )
            }
        }
    }

    // =========================================================================
    // 7. 4-TABLE KEYSET PAGINATION SOUNDNESS (DISJOINTNESS + COMPLETENESS)
    // =========================================================================

    @Test
    fun prop_fourTableKeysetPagination_exactEquivalenceWithGlobalOrder() {
        val rng = Random(0xA0D1_0007L)
        repeat(200) {
            // Deliberately use a tiny timestamp pool (5 values) and tiny ID pool (1..6) per table
            // to maximize exact (dateTime, id) collisions across all 4 tables!
            val timestamps = listOf(1000L, 2000L, 3000L, 4000L, 5000L)

            val jumps = (1L..rng.nextInt(0, 8).toLong()).map { id ->
                RecentMeasurement(
                    id = id,
                    dateTime = timestamps[rng.nextInt(timestamps.size)],
                    athleteId = 1L,
                    athleteName = "A",
                    protocolId = "CMJ",
                    primaryMetricKey = "HEIGHT_CM",
                    primaryMetricValue = 40.0,
                    primaryMetricUnit = "CENTIMETER",
                    side = null,
                    hasNotes = false,
                )
            }
            val encoders = (1L..rng.nextInt(0, 8).toLong()).map { id ->
                RecentEncoderSession(
                    id = id,
                    dateTime = timestamps[rng.nextInt(timestamps.size)],
                    athleteId = 1L,
                    athleteName = "A",
                    exercise = "SQUAT",
                    loadKg = 100.0,
                    validRepetitions = 3,
                    bestMcv = 0.75,
                    hasNotes = false,
                )
            }
            val anglesLegacy = (1L..rng.nextInt(0, 8).toLong()).map { id ->
                AngleAnalysisHistoryEntry(
                    id = id,
                    dateTime = timestamps[rng.nextInt(timestamps.size)],
                    athleteId = 1L,
                    athleteName = "A",
                    markCount = 2,
                    videoUri = null,
                    source = AngleHistorySource.LEGACY,
                )
            }
            val anglesV2 = (1L..rng.nextInt(0, 8).toLong()).map { id ->
                AngleAnalysisHistoryEntry(
                    id = id,
                    dateTime = timestamps[rng.nextInt(timestamps.size)],
                    athleteId = 1L,
                    athleteName = "A",
                    markCount = 3,
                    videoUri = null,
                    source = AngleHistorySource.MULTI_FRAME,
                    restoreToken = 1L,
                )
            }

            // Ground truth: full single-shot merge
            val expectedAll = mergeMeasurementHistory(
                jumps = jumps,
                encoderSessions = encoders,
                limit = null,
                angleAnalyses = anglesLegacy + anglesV2,
            )

            // Paginate with small page size (e.g. 3) using the EXACT SQL predicates from JumpDao & EncoderDao
            val pageSize = rng.nextInt(1, 6)
            val collected = mutableListOf<MeasurementHistoryItem>()
            var cursor: AthleteHistoryCursor? = null
            var guard = 0
            while (guard++ < 100) {
                val encPage = encoders
                    .filter { s ->
                        cursor == null || s.dateTime < cursor.dateTime ||
                            (s.dateTime == cursor.dateTime && s.id < cursor.id)
                    }
                    .sortedWith(compareByDescending<RecentEncoderSession> { it.dateTime }.thenByDescending { it.id })
                    .take(pageSize)
                val jumpPage = jumps
                    .filter { a ->
                        cursor == null || a.dateTime < cursor.dateTime ||
                            (a.dateTime == cursor.dateTime && (a.id < cursor.id || (cursor.kind == "ENCODER" && a.id == cursor.id)))
                    }
                    .sortedWith(compareByDescending<RecentMeasurement> { it.dateTime }.thenByDescending { it.id })
                    .take(pageSize)
                val angLegacyPage = anglesLegacy
                    .filter { an ->
                        cursor == null || an.dateTime < cursor.dateTime ||
                            (an.dateTime == cursor.dateTime && (an.id < cursor.id || (cursor.kind in setOf("ENCODER", "JUMP") && an.id == cursor.id)))
                    }
                    .sortedWith(compareByDescending<AngleAnalysisHistoryEntry> { it.dateTime }.thenByDescending { it.id })
                    .take(pageSize)
                val angV2Page = anglesV2
                    .filter { r ->
                        cursor == null || r.dateTime < cursor.dateTime ||
                            (r.dateTime == cursor.dateTime && (r.id < cursor.id || (cursor.kind != "ANGLE_V2" && r.id == cursor.id)))
                    }
                    .sortedWith(compareByDescending<AngleAnalysisHistoryEntry> { it.dateTime }.thenByDescending { it.id })
                    .take(pageSize)

                val page = mergeMeasurementHistory(
                    jumps = jumpPage,
                    encoderSessions = encPage,
                    limit = pageSize,
                    angleAnalyses = angLegacyPage + angV2Page,
                )
                if (page.isEmpty()) break
                collected += page
                val last = page.last()
                cursor = AthleteHistoryCursor(last.dateTime, last.id, last.kindKey())
            }

            // Inv PAG-01 (Completeness) & Inv PAG-02 (Disjointness / No duplicates) & Inv PAG-03 (Exact order)
            assertEquals(expectedAll.map { it.historyRowKey() }, collected.map { it.historyRowKey() })
            assertEquals(collected.size, collected.map { it.historyRowKey() }.toSet().size)
        }
    }
}

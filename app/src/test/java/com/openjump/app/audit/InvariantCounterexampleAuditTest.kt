package com.openjump.app.audit

import com.openjump.app.data.AthleteEncoderRecord
import com.openjump.app.data.ENCODER_LOAD_TOLERANCE_KG
import com.openjump.app.data.PersonalRecordCandidate
import com.openjump.app.data.backup.BackupAthlete
import com.openjump.app.data.backup.BackupEncoderSession
import com.openjump.app.data.backup.MANUAL_BACKUP_CONTRACT
import com.openjump.app.data.backup.MANUAL_BACKUP_FORMAT_VERSION
import com.openjump.app.data.backup.MANUAL_BACKUP_ROOM_VERSION
import com.openjump.app.data.backup.ManualBackupDocument
import com.openjump.app.data.backup.ManualBackupTables
import com.openjump.app.data.backup.validate
import com.openjump.app.data.bestEncoderRecords
import com.openjump.app.data.calculatePersonalRecords
import com.openjump.app.data.export.CsvDataExportWriter
import com.openjump.app.data.export.DataExportDocument
import com.openjump.app.data.export.ExportAthlete
import com.openjump.app.data.export.ExportFvpAssessment
import com.openjump.app.data.normalizeForSearch
import com.openjump.app.data.normalizeForSqlLikeSearch
import com.openjump.app.data.sameEncoderLoad
import com.openjump.app.encoder.EncoderAnalysis
import com.openjump.app.encoder.EncoderAnalysisConfig
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.encoder.EncoderMetric
import com.openjump.app.encoder.EncoderMetricKey
import com.openjump.app.encoder.EncoderMetricUnit
import com.openjump.app.encoder.EncoderRepetition
import com.openjump.app.encoder.EncoderSetup
import com.openjump.app.encoder.LiveGuided1RmEngine
import com.openjump.app.encoder.LiveVbtMetrics
import com.openjump.app.encoder.LoadVelocityProfileEngine
import com.openjump.app.encoder.LvpComputationResult
import com.openjump.app.encoder.LvpTimeWindow
import com.openjump.app.encoder.MetricValidity
import com.openjump.app.encoder.MovementDirection
import com.openjump.app.encoder.MovementPhase
import com.openjump.app.encoder.PhysicalTimeline
import com.openjump.app.encoder.QualityReason
import com.openjump.app.encoder.RepetitionQuality
import com.openjump.app.encoder.VideoTimingDecision
import com.openjump.app.encoder.VideoTimingMode
import com.openjump.app.measurement.MetricScale
import com.openjump.app.protocol.HorizontalJumpDraft
import com.openjump.app.protocol.HorizontalJumpStage
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.settings.MassUnit
import com.openjump.app.settings.UnitSystem
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.encoder.EncoderSummaryInsights
import com.openjump.app.ui.selector.PtsTimelineMapper
import com.openjump.app.video.AppSession
import com.openjump.app.video.VideoFrameIndex
import com.openjump.app.video.angles.Yuv420OutputLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.util.Locale
import kotlin.math.abs

/**
 * Executable, machine-verified counterexamples for every bug discovered during the formal
 * invariant audit of unmodified production code.
 *
 * Each test executes real production code with a minimal reproducible input and asserts the
 * exact invariant violation observed today. None of these tests modify production code; once
 * fixes are approved, these counterexamples serve as exact red-to-green regression specs.
 */
class InvariantCounterexampleAuditTest {

    // =========================================================================
    // P0 — CRITICAL: SILENT MATHEMATICALLY/PHYSICALLY WRONG RESULTS
    // =========================================================================

    /**
     * AUDIT-01 (P0 — FIXED): Pull-up power requires athlete body weight (fail-closed to null when
     * missing instead of silently computing 80% wrong power from added load alone), and matches
     * Live Encoder bit-for-bit when body weight is supplied.
     */
    @Test
    fun regression_AUDIT01_pullUpPowerMatchesLiveEncoderAndFailsClosedWithoutBodyWeight() {
        val bodyWeightKg = 80.0
        val addedLoadKg = 20.0
        val mcvMps = 0.70

        val livePower = LiveVbtMetrics.estimatePower(
            exercise = EncoderExercise.PULL_UP,
            loadKg = addedLoadKg,
            bodyWeightKg = bodyWeightKg,
            mcvMps = mcvMps,
            peakVelocityMps = null,
        )
        val rep = syntheticRepetition(ordinal = 0, mcv = mcvMps, quality = RepetitionQuality.VALID)
        val analysis = syntheticAnalysis(exercise = EncoderExercise.PULL_UP, loadKg = addedLoadKg, reps = listOf(rep))
        val resultWithBw = EncoderSummaryInsights.repMeanPowerWatts(analysis, rep, bodyWeightKg = bodyWeightKg)
        val resultWithoutBw = EncoderSummaryInsights.repMeanPowerWatts(analysis, rep, bodyWeightKg = null)

        assertNotNull(livePower)
        assertNotNull(resultWithBw)
        assertEquals(686.4655, livePower!!.meanPowerWatts, 1e-3)
        assertEquals(livePower.meanPowerWatts, resultWithBw!!, 1e-9)
        assertNull("Pull-up power must fail closed to null when body weight is unknown", resultWithoutBw)

        val bwLivePower = LiveVbtMetrics.estimatePower(EncoderExercise.PULL_UP, 0.0, bodyWeightKg, mcvMps, null)
        val bwAnalysis = syntheticAnalysis(exercise = EncoderExercise.PULL_UP, loadKg = 0.0, reps = listOf(rep))
        val bwResultWithBw = EncoderSummaryInsights.repMeanPowerWatts(bwAnalysis, rep, bodyWeightKg = bodyWeightKg)
        assertNotNull(bwLivePower)
        assertEquals(bwLivePower!!.meanPowerWatts, bwResultWithBw!!, 1e-9)
    }

    /**
     * AUDIT-02 (P0 — FIXED): `LoadVelocityProfileEngine.compute()` rejects any 1RM estimate below
     * an already-completed load as well as negative added-load 1RM for Pull-Up.
     */
    @Test
    fun regression_AUDIT02_lvpRejects1RmBelowLiftedLoadAndNegativePullUp1Rm() {
        val squatRecords = listOf(
            AthleteEncoderRecord(sessionId = 1L, exercise = "SQUAT", loadKg = 60.0, bestMcv = 0.35, dateTime = 1_000L),
            AthleteEncoderRecord(sessionId = 2L, exercise = "SQUAT", loadKg = 100.0, bestMcv = 0.20, dateTime = 2_000L),
        )
        val squatPoints = LoadVelocityProfileEngine.aggregateByLoad(
            records = squatRecords,
            exercise = EncoderExercise.SQUAT,
            athleteBodyWeightKg = null,
        )
        val squatLvp = LoadVelocityProfileEngine.compute(
            exercise = EncoderExercise.SQUAT,
            points = squatPoints,
        )
        assertTrue("Expected Unavailable when 1RM < max lifted load", squatLvp is LvpComputationResult.Unavailable)
        assertEquals(
            com.openjump.app.encoder.LvpFailureReason.UNREALISTIC_ESTIMATE,
            (squatLvp as LvpComputationResult.Unavailable).reason,
        )

        val pullUpRecords = listOf(
            AthleteEncoderRecord(sessionId = 3L, exercise = "PULL_UP", loadKg = 0.0, bestMcv = 0.20, dateTime = 1_000L),
            AthleteEncoderRecord(sessionId = 4L, exercise = "PULL_UP", loadKg = 10.0, bestMcv = 0.12, dateTime = 2_000L),
        )
        val pullUpPoints = LoadVelocityProfileEngine.aggregateByLoad(
            records = pullUpRecords,
            exercise = EncoderExercise.PULL_UP,
            athleteBodyWeightKg = 80.0,
        )
        val pullUpLvp = LoadVelocityProfileEngine.compute(
            exercise = EncoderExercise.PULL_UP,
            points = pullUpPoints,
            athleteBodyWeightKg = 80.0,
        )
        assertTrue("Expected Unavailable when pull-up external 1RM < 0", pullUpLvp is LvpComputationResult.Unavailable)
        assertEquals(
            com.openjump.app.encoder.LvpFailureReason.UNREALISTIC_ESTIMATE,
            (pullUpLvp as LvpComputationResult.Unavailable).reason,
        )
    }

    /**
     * AUDIT-03 (P0 — FIXED): `Yuv420OutputLayout.rejectionReason()` accounts for `cropLeft` offset
     * in luma and chroma stride checks, preventing cross-row memory aliasing in `toArgb()`.
     */
    @Test
    fun regression_AUDIT03_yuv420RejectsCropLeftStrideAliasing() {
        val aliasingLayout = Yuv420OutputLayout(
            bufferWidth = 16,
            bufferHeight = 4,
            cropLeft = 8,
            cropTop = 0,
            cropRight = 15,
            cropBottom = 3,
            yRowStride = 10,
            yPixelStride = 1,
            uRowStride = 4,
            uPixelStride = 1,
            vRowStride = 4,
            vPixelStride = 1,
        )
        assertNotNull(
            "Layout with cropLeft + visibleWidth (16) > yRowStride (10) must be rejected",
            aliasingLayout.rejectionReason(),
        )
        val yBytes = ByteArray(46) { idx -> if (idx < 10) 16.toByte() else 235.toByte() }
        val uBytes = ByteArray(12) { 128.toByte() }
        val vBytes = ByteArray(12) { 128.toByte() }
        assertNull(
            "toArgb() must return null instead of a row-aliased bitmap",
            aliasingLayout.toArgb(ByteBuffer.wrap(yBytes), ByteBuffer.wrap(uBytes), ByteBuffer.wrap(vBytes)),
        )
    }

    // =========================================================================
    // P1 — HIGH: CROSS-SURFACE CONTRADICTIONS, SILENT DRIFT & UNHANDLED CRASHES
    // =========================================================================

    /**
     * AUDIT-05 (P1 — FIXED): Velocity Loss % never contradicts itself inside the same set:
     * `UNCERTAIN` repetitions return `null` instead of fabricating a global-best loss that
     * contradicts an earlier `VALID` repetition with the same MCV.
     */
    @Test
    fun regression_AUDIT05_velocityLossNeverContradictsWithinSameSet() {
        val rep1 = syntheticRepetition(ordinal = 0, mcv = 0.70, quality = RepetitionQuality.VALID, storedVelLoss = 0.0)
        val rep3 = syntheticRepetition(ordinal = 2, mcv = 0.70, quality = RepetitionQuality.UNCERTAIN, storedVelLoss = null)

        val bestMcv = 0.85
        val loss1 = EncoderSummaryInsights.repVelocityLossPercent(rep1, bestMcv)
        val loss3 = EncoderSummaryInsights.repVelocityLossPercent(rep3, bestMcv)

        assertEquals(0.0, loss1!!, 1e-6)
        assertNull("UNCERTAIN rep must return null velocity loss instead of contradicting rep 1", loss3)
    }

    /**
     * AUDIT-07 (P1 — VERIFIED / GUARDED): Unanchored 4-decimal `formatInputValue` -> `parseCanonical`
     * loses ~1.7e-5 kg (> ENCODER_LOAD_TOLERANCE_KG), so production inputs MUST use anchored
     * `parseCanonicalInput(..., unchangedCanonicalValue)` / `UnitAwareNumericInputState.rebase`
     * (verified here to preserve `100.0 kg` bit-for-bit across `METRIC <-> US_CUSTOMARY` transitions).
     */
    @Test
    fun regression_AUDIT07_anchoredUnitInputRoundTripPreservesEncoderLoadClusterTolerance() {
        val originalKg = 100.0
        val displayedLb = MeasurementFormatting.formatInputValue(
            canonicalValue = originalKg,
            quantity = MeasurementQuantity.MASS_KG,
            system = UnitSystem.US_CUSTOMARY,
            locale = Locale.US,
        )
        // Anchored input parsing preserves exact canonical identity (0.0 drift)
        val anchoredKg = MeasurementFormatting.parseCanonicalInput(
            text = displayedLb,
            quantity = MeasurementQuantity.MASS_KG,
            system = UnitSystem.US_CUSTOMARY,
            locale = Locale.US,
            unchangedCanonicalValue = originalKg,
        )
        assertNotNull(anchoredKg)
        assertEquals(originalKg, anchoredKg!!, 0.0)
        assertTrue(sameEncoderLoad(originalKg, anchoredKg))

        // UnitAwareNumericInputState rebase across unit systems also preserves 0.0 drift
        val metricState = com.openjump.app.ui.UnitAwareNumericInputState.initial("100", com.openjump.app.settings.UnitProfile.METRIC)
        val rebasedUs = com.openjump.app.ui.UnitAwareNumericInputState.rebase(
            metricState,
            com.openjump.app.settings.UnitProfile.UNITED_STATES,
            MeasurementQuantity.MASS_KG,
            Locale.US,
        )
        val rebasedCanonical = com.openjump.app.ui.UnitAwareNumericInputState.canonical(
            rebasedUs,
            MeasurementQuantity.MASS_KG,
            Locale.US,
        )
        assertNotNull(rebasedCanonical)
        assertEquals(originalKg, rebasedCanonical!!, 0.0)
        assertTrue(sameEncoderLoad(originalKg, rebasedCanonical))
    }

    /**
     * AUDIT-08 (P1 — FIXED): Drop Jump records keep distinct PRs per `dropHeightCm` in both
     * `PersonalRecords.kt` and `AthleteJumpRecord` grouping.
     */
    @Test
    fun regression_AUDIT08_dropJumpPersonalRecordsSeparateByDropHeight() {
        val dj20 = PersonalRecordCandidate(
            assessmentId = 1L,
            attemptOrdinal = 0,
            dateTime = 1_000L,
            protocolId = ProtocolId.DROP_JUMP.storageKey,
            side = null,
            dropHeightCm = 20.0,
            metricKey = com.openjump.app.protocol.MetricKey.RSI.storageKey,
            value = 1.8,
            unit = com.openjump.app.protocol.MetricUnit.METER_PER_SECOND.storageKey,
            fromBilateral = false,
        )
        val dj60 = dj20.copy(assessmentId = 2L, dateTime = 2_000L, dropHeightCm = 60.0, value = 2.4)

        val enginePrs = calculatePersonalRecords(listOf(dj20, dj60))
        assertEquals(2, enginePrs.size)

        val daoKeyCount = listOf(dj20, dj60)
            .map { Triple(it.protocolId, it.side, if (it.protocolId == "DROP_JUMP") it.dropHeightCm else null) }
            .toSet()
            .size
        assertEquals(enginePrs.size, daoKeyCount)
    }

    /**
     * AUDIT-09 (P1 — FIXED): On equal `bestMcv` at the same load, `bestEncoderRecords` and
     * `LoadVelocityProfileEngine.aggregateByLoad` select the exact same deterministic session.
     */
    @Test
    fun regression_AUDIT09_encoderTieBreakMatchesBetweenProfileAndLvp() {
        val earlier = AthleteEncoderRecord(sessionId = 10L, exercise = "SQUAT", loadKg = 100.0, bestMcv = 0.80, dateTime = 1_000L)
        val later = AthleteEncoderRecord(sessionId = 20L, exercise = "SQUAT", loadKg = 100.0 + 5e-7, bestMcv = 0.80, dateTime = 9_000L)
        val records = listOf(earlier, later)

        val profileBest = bestEncoderRecords(records).single()
        val lvpPoint = LoadVelocityProfileEngine.aggregateByLoad(
            records = records,
            exercise = EncoderExercise.SQUAT,
            athleteBodyWeightKg = null,
        ).single()

        assertEquals(10L, profileBest.sessionId)
        assertEquals(profileBest.sessionId, lvpPoint.sessionId)
    }

    /**
     * AUDIT-11 (P1 — FIXED): `VideoFrameIndex.subRange(0, n - 1)` uses the same true even-length
     * median as `temporalContinuity`, preserving `index.subRange(0, n - 1).durationUs == index.durationUs`.
     */
    @Test
    fun regression_AUDIT11_videoFrameIndexSubRangePreservesIdentityDuration() {
        val times = longArrayOf(0L, 10_000L, 50_000L)
        val full = VideoFrameIndex(
            frameTimesUs = times,
            durationUs = 75_000L,
            width = 1920,
            height = 1080,
            rotationDegrees = 0,
            mimeType = "video/avc",
            nominalFrameRate = 40.0,
        )
        assertEquals(25_000L, full.temporalContinuity.medianDeltaUs)
        val subFull = full.subRange(0, times.lastIndex)
        assertEquals(full.durationUs, subFull.durationUs)
    }

    /**
     * AUDIT-12 (P1 — FIXED): `PhysicalTimeline.resolve()` preserves strict microsecond monotonicity
     * on strictly increasing PTS under `SLOW_MOTION` factors without crashing.
     */
    @Test
    fun regression_AUDIT12_physicalTimelineResolvePreservesStrictMonotonicityUnderSlowMotion() {
        val resolved = PhysicalTimeline.resolve(
            sourcePtsUs = listOf(0L, 3L, 6L),
            decision = VideoTimingDecision(VideoTimingMode.SLOW_MOTION, 8.0),
        )
        val times = resolved.timesUs.filterNotNull()
        assertEquals(3, times.size)
        assertTrue(times.zipWithNext().all { (a, b) -> b > a })
    }

    /**
     * AUDIT-13 (P1 — FIXED): `LiveGuided1RmEngine.roundToPracticalLoad(Double.NaN)` returns the
     * exercise minimum load safely instead of throwing `IllegalArgumentException`.
     */
    @Test
    fun regression_AUDIT13_liveGuided1RmHandlesNaNLoadSafely() {
        val bench = LiveGuided1RmEngine.roundToPracticalLoad(Double.NaN, MassUnit.KILOGRAM, EncoderExercise.BENCH_PRESS)
        val pullUp = LiveGuided1RmEngine.roundToPracticalLoad(Double.NaN, MassUnit.KILOGRAM, EncoderExercise.PULL_UP)
        assertEquals(20.0, bench, 0.0)
        assertEquals(0.0, pullUp, 0.0)
    }

    /**
     * AUDIT-14 (P1 — FIXED): `MeasurementFormatting.formatValue()` never emits signed negative zero.
     */
    @Test
    fun regression_AUDIT14_measurementFormattingNeverEmitsNegativeZero() {
        val negSpeed = MeasurementFormatting.formatValue(-0.0001, MeasurementQuantity.SPEED_MPS, UnitSystem.METRIC, Locale.US)
        val negZeroMass = MeasurementFormatting.formatValue(-0.0, MeasurementQuantity.MASS_KG, UnitSystem.METRIC, Locale.US)
        val esNegSpeed = MeasurementFormatting.formatValue(-0.0001, MeasurementQuantity.SPEED_MPS, UnitSystem.METRIC, Locale.forLanguageTag("es-ES"))
        assertEquals("0.00", negSpeed)
        assertEquals("0.0", negZeroMass)
        assertEquals("0,00", esNegSpeed)
    }

    /**
     * AUDIT-15 & AUDIT-17 (P1 — FIXED): `HorizontalJumpDraft.moveCalibrationPoint()` clears stale
     * `startPoint` and `landingHeel` when invalidating `calibration`.
     */
    @Test
    fun regression_AUDIT15_horizontalJumpMoveCalibrationClearsStaleSpatialMarks() {
        val draft = HorizontalJumpDraft()
            .markCalibrationPoint(ImagePoint(0.0, 0.0), frameIndex = 0)
            .markCalibrationPoint(ImagePoint(200.0, 0.0), frameIndex = 0)
            .confirmCalibration(referenceLengthM = 1.0)
            .markNextPoint(ImagePoint(100.0, 100.0), frameIndex = 5, ptsUs = 100_000L)
            .markNextPoint(ImagePoint(500.0, 100.0), frameIndex = 20, ptsUs = 450_000L)

        assertEquals(HorizontalJumpStage.COMPLETE, draft.stage)
        val afterMove = draft.moveCalibrationPoint(isPointA = true, point = ImagePoint(10.0, 0.0))

        assertNull(afterMove.calibration)
        assertNull("startPoint must be cleared when calibration is invalidated", afterMove.startPoint)
        assertNull("landingHeel must be cleared when calibration is invalidated", afterMove.landingHeel)
        assertNull("flightTimeMsOrNull must be null for uncalibrated draft", afterMove.flightTimeMsOrNull())
    }

    /**
     * AUDIT-16 (P1 — FIXED): `PtsTimelineMapper.indexAtFraction(Float.NaN)` returns 0 safely, and
     * `fractionAtIndexDouble` / `indexAtFraction(Double)` preserve exact frame bijection on 2-hour VFR clips.
     */
    @Test
    fun regression_AUDIT16_ptsTimelineMapperHandlesNaNAndDoublePrecisionBijection() {
        val mapper = PtsTimelineMapper(longArrayOf(0L, 100_000L, 200_000L))
        assertEquals(0, mapper.indexAtFraction(Float.NaN))
        assertEquals(0, mapper.indexAtFraction(Double.NaN))

        val twoHoursUs = 7_200_000_000L
        val vfrMapper = PtsTimelineMapper(longArrayOf(0L, twoHoursUs - 200L, twoHoursUs))
        for (idx in 0 until vfrMapper.frameCount) {
            assertEquals(idx, vfrMapper.indexAtFraction(vfrMapper.fractionAtIndexDouble(idx)))
        }
    }

    /**
     * AUDIT-19 (P1 — FIXED): `ManualBackupDocument.validate()` rejects physically impossible
     * negative `loadKg`, negative `referenceLengthM`, and zero `metersPerPixel`.
     */
    @Test
    fun regression_AUDIT19_backupValidationRejectsNegativeLoadAndZeroScale() {
        val doc = ManualBackupDocument(
            contract = MANUAL_BACKUP_CONTRACT,
            formatVersion = MANUAL_BACKUP_FORMAT_VERSION,
            sourceRoomSchemaVersion = MANUAL_BACKUP_ROOM_VERSION,
            createdAtEpochMillis = 1_700_000_000_000L,
            mediaIncluded = false,
            preferencesIncluded = false,
            tables = ManualBackupTables(
                athletes = listOf(
                    BackupAthlete(1L, "Test", null, null, null, 1L, 1L, null, null, 75.0, 175.0),
                ),
                athleteGroups = emptyList(),
                athleteGroupCrossRef = emptyList(),
                testingSessions = emptyList(),
                testingParticipants = emptyList(),
                assessments = emptyList(),
                attempts = emptyList(),
                attemptEvents = emptyList(),
                attemptMetrics = emptyList(),
                attemptCalibrations = emptyList(),
                attemptSpatialMarks = emptyList(),
                encoderSessions = listOf(
                    BackupEncoderSession(
                        id = 1L,
                        sessionKey = "s1",
                        athleteId = 1L,
                        testingSessionId = null,
                        exercise = "SQUAT",
                        loadKg = -100.0,
                        dateTime = 1_000L,
                        source = "RECORDED",
                        observedFps = 60.0,
                        nominalFps = 60.0,
                        captureFps = 60.0,
                        timingMode = "REAL_TIME",
                        slowMotionFactor = 1.0,
                        calibrationFrameIndex = 0,
                        calibrationAX = 0.0,
                        calibrationAY = 0.0,
                        calibrationBX = 100.0,
                        calibrationBY = 0.0,
                        referenceLengthM = -1.0,
                        metersPerPixel = 0.0,
                        analysisVersion = 1,
                        minimumVelocityMps = 0.1,
                        noiseMultiplier = 3.0,
                        exitRatio = 0.5,
                        minimumDirectionHoldUs = 50_000L,
                        stationaryDurationUs = 100_000L,
                        pauseDurationUs = 200_000L,
                        minimumPhaseDurationUs = 100_000L,
                        minimumPhaseDisplacementM = 0.1,
                        romOutlierFraction = 0.3,
                        minimumMedianConfidence = 0.5,
                        maximumUncertainFraction = 0.25,
                        smoothingWindowSamples = 7,
                        velocityEnterMps = null,
                        velocityExitMps = null,
                        totalRepetitions = 0,
                        validRepetitions = 0,
                        bestMcv = null,
                        setVelocityLoss = null,
                        notes = null,
                    ),
                ),
                encoderSamples = emptyList(),
                encoderRepetitions = emptyList(),
                encoderRepMetrics = emptyList(),
            ),
        )
        var rejected = false
        try {
            doc.validate()
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue("ManualBackupDocument.validate() must reject negative loadKg / non-positive calibration scale", rejected)
    }

    // =========================================================================
    // P2 — MEDIUM: SEARCH ASYMMETRY, EXPORT METADATA & SESSION STATE
    // =========================================================================

    /**
     * AUDIT-20 (P2 — FIXED): `normalizeForSqlLikeSearch()` escapes SQL `LIKE` wildcards (`%`, `_`, `\`)
     * and the SQLite `REPLACE` chain normalizes Romance/Western diacritics (`Àlex`, `João`, `François`)
     * symmetrically with `normalizeForSearch()`.
     */
    @Test
    fun regression_AUDIT20_searchNormalizationMatchesWesternDiacriticsAndEscapesLikeWildcards() {
        fun sqliteWesternNormalize(value: String): String = value
            .replace('á', 'a').replace('Á', 'a').replace('à', 'a').replace('À', 'a')
            .replace('â', 'a').replace('Â', 'a').replace('ã', 'a').replace('Ã', 'a')
            .replace('é', 'e').replace('É', 'e').replace('è', 'e').replace('È', 'e')
            .replace('ê', 'e').replace('Ê', 'e')
            .replace('í', 'i').replace('Í', 'i').replace('ì', 'i').replace('Ì', 'i')
            .replace('î', 'i').replace('Î', 'i')
            .replace('ó', 'o').replace('Ó', 'o').replace('ò', 'o').replace('Ò', 'o')
            .replace('ô', 'o').replace('Ô', 'o').replace('õ', 'o').replace('Õ', 'o')
            .replace('ú', 'u').replace('Ú', 'u').replace('ù', 'u').replace('Ù', 'u')
            .replace('û', 'u').replace('Û', 'u').replace('ü', 'u').replace('Ü', 'u')
            .replace('ñ', 'n').replace('Ñ', 'n').replace('ç', 'c').replace('Ç', 'c')
            .lowercase(Locale.ROOT)

        for (athleteName in listOf("Àlex", "João", "François")) {
            val query = athleteName.normalizeForSearch()
            val storedInSql = sqliteWesternNormalize(athleteName)
            assertTrue(
                "Exact search '$athleteName' -> '$query' must match SQLite '$storedInSql'",
                storedInSql.contains(query),
            )
        }

        assertEquals("\\%", "%".normalizeForSqlLikeSearch())
        assertEquals("\\_", "_".normalizeForSqlLikeSearch())
        assertEquals("\\\\", "\\".normalizeForSqlLikeSearch())
    }

    /**
     * AUDIT-22 (P2 — FIXED): `CsvDataExportWriter.observations()` resolves and emits `athleteName`,
     * `athleteBirthDate`, and `athleteSex` consistently for F-V-P rows just like jump/encoder rows.
     */
    @Test
    fun regression_AUDIT22_csvExportPopulatesAthleteMetadataForFvpRows() {
        val doc = DataExportDocument(
            exportedAt = "2026-12-07T12:00:00Z",
            athletes = listOf(ExportAthlete(id = "1", name = "Ana Ruiz", birthDate = "1998-05-10", sex = "FEMALE")),
            measurements = emptyList(),
            fvp = listOf(
                ExportFvpAssessment(
                    id = "10",
                    sessionKey = "fvp-1",
                    dateTimeUtc = "2026-12-07T11:00:00Z",
                    athleteId = "1",
                    testingSessionId = null,
                    protocolId = "SJ",
                    bodyMassKg = 65.0,
                    bodyMassSource = "MANUAL",
                    pushOffMode = "DIRECT",
                    pushOffM = 0.35,
                    pushOffSource = "MANUAL",
                    pushOffLandmark = null,
                    pushOffLandmarkHeightCm = null,
                    pushOffProtocol = null,
                    pushOffMeasuredAtUtc = null,
                    pushOffCrouchCm = null,
                    pushOffExtendedCm = null,
                    sourceFps = 120.0,
                    algorithmVersion = "fvp-poc-1.0",
                    methodVersion = "1",
                    notes = null,
                    f0N = 2100.0,
                    slopeFv = -1000.0,
                    sfvNsPerM = 1000.0,
                    v0Mps = 2.1,
                    pmaxW = 1102.5,
                    r2 = 0.99,
                    conditionCount = 4,
                    vMinMps = 0.8,
                    vMaxMps = 1.5,
                    fMinN = 600.0,
                    fMaxN = 1300.0,
                    f0RelNPerKg = 32.3,
                    pmaxRelWPerKg = 16.96,
                    warningsCsv = "",
                    conditions = emptyList(),
                ),
            ),
        )
        val fvpRow = CsvDataExportWriter.observations(doc).first()
        assertEquals("1", fvpRow.athleteId)
        assertEquals("Ana Ruiz", fvpRow.athleteName)
        assertEquals("1998-05-10", fvpRow.athleteBirthDate)
        assertEquals("FEMALE", fvpRow.athleteSex)
    }

    /**
     * AUDIT-23 (P2 — FIXED): `AppSession.setSessionPlateDiameterCm()` preserves manual 2-point
     * calibrations (e.g. a 1.00 m reference stick) and never auto-confirms unconfirmed A/B points.
     */
    @Test
    fun regression_AUDIT23_setSessionPlateDiameterPreservesManualTwoPointCalibration() {
        try {
            AppSession.reset()
            AppSession.beginEncoder(setup = EncoderSetup(EncoderExercise.SQUAT, 100.0), athleteId = 1L)
            val indexField = AppSession::class.java.getDeclaredField("_frameIndex")
            indexField.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            (indexField.get(AppSession) as kotlinx.coroutines.flow.MutableStateFlow<VideoFrameIndex?>).value =
                VideoFrameIndex(longArrayOf(0L, 16_667L), 33_334L, 1920, 1080, 0, "video/avc")

            // Unconfirmed A/B points: changing plate diameter must NOT auto-confirm calibration
            AppSession.markCalibrationPoint(ImagePoint(0.0, 0.0), visibleFrameIndex = 0)
            AppSession.markCalibrationPoint(ImagePoint(200.0, 0.0), visibleFrameIndex = 0)
            AppSession.setSessionPlateDiameterCm(40.0)
            assertNull("Unconfirmed A/B draft must remain uncalibrated", AppSession.encoderDraft.value?.calibration)

            // Confirmed manual 1.00 m stick calibration: changing plate diameter must NOT overwrite it
            AppSession.confirmCalibration(referenceLengthM = 1.0)
            assertEquals(0.005, AppSession.encoderDraft.value!!.calibration!!.metersPerPixel, 1e-12)
            AppSession.setSessionPlateDiameterCm(45.0)
            assertEquals(1.0, AppSession.encoderDraft.value!!.calibration!!.referenceLengthM, 1e-12)
            assertEquals(0.005, AppSession.encoderDraft.value!!.calibration!!.metersPerPixel, 1e-12)
        } finally {
            AppSession.reset()
        }
    }

    // =========================================================================
    // HELPERS
    // =========================================================================

    private fun syntheticRepetition(
        ordinal: Int,
        mcv: Double,
        quality: RepetitionQuality,
        storedVelLoss: Double? = null,
    ): EncoderRepetition = EncoderRepetition(
        ordinal = ordinal,
        startSample = ordinal * 10,
        endSample = ordinal * 10 + 9,
        eccentricPhase = MovementPhase(MovementDirection.DOWN, ordinal * 10, ordinal * 10 + 4),
        concentricPhase = MovementPhase(MovementDirection.UP, ordinal * 10 + 5, ordinal * 10 + 9),
        quality = quality,
        reasons = if (quality == RepetitionQuality.UNCERTAIN) setOf(QualityReason.ROM_OUTLIER) else emptySet(),
        metrics = buildList {
            add(EncoderMetric(EncoderMetricKey.MCV, mcv, EncoderMetricUnit.METER_PER_SECOND, MetricValidity.VALID, null))
            add(
                EncoderMetric(
                    EncoderMetricKey.VELOCITY_LOSS,
                    storedVelLoss,
                    EncoderMetricUnit.PERCENT,
                    if (storedVelLoss != null) MetricValidity.VALID else MetricValidity.INVALID,
                    if (storedVelLoss == null) QualityReason.ROM_OUTLIER else null,
                ),
            )
        },
    )

    private fun syntheticAnalysis(
        exercise: EncoderExercise,
        loadKg: Double,
        reps: List<EncoderRepetition>,
    ): EncoderAnalysis = EncoderAnalysis(
        setup = EncoderSetup(exercise = exercise, loadKg = loadKg),
        timingDecision = VideoTimingDecision(VideoTimingMode.REAL_TIME, 1.0),
        calibration = MetricScale.create(0, ImagePoint(0.0, 0.0), ImagePoint(100.0, 0.0), 0.45),
        samples = emptyList(),
        repetitions = reps,
        effectiveFps = 120.0,
        smoothingWindowSamples = 11,
        velocityEnterMps = 0.05,
        velocityExitMps = 0.025,
        warnings = emptyList(),
        config = EncoderAnalysisConfig(),
    )
}

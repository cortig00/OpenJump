package com.openjump.app.protocol

import com.openjump.app.measurement.MetricCalibration
import com.openjump.app.measurement.MetricScale
import com.openjump.app.tracking.ImagePoint

enum class SpatialMarkType(val storageKey: String) {
    START_POINT("START_POINT"),
    LANDING_HEEL("LANDING_HEEL");

    companion object {
        fun fromStorageKey(value: String?): SpatialMarkType? = entries.firstOrNull { it.storageKey == value }
    }
}

data class SpatialMark(
    val type: SpatialMarkType,
    val point: ImagePoint,
    val frameIndex: Int,
    val ptsUs: Long,
) {
    init {
        require(frameIndex >= 0)
    }
}

enum class HorizontalJumpStage { CALIBRATION, START_POINT, LANDING_HEEL, COMPLETE }

data class HorizontalJumpDraft(
    val calibrationPointA: ImagePoint? = null,
    val calibrationPointB: ImagePoint? = null,
    val calibrationFrameIndex: Int? = null,
    val calibration: MetricCalibration? = null,
    val startPoint: SpatialMark? = null,
    val landingHeel: SpatialMark? = null,
) {
    val stage: HorizontalJumpStage
        get() = when {
            calibration == null -> HorizontalJumpStage.CALIBRATION
            startPoint == null -> HorizontalJumpStage.START_POINT
            landingHeel == null -> HorizontalJumpStage.LANDING_HEEL
            else -> HorizontalJumpStage.COMPLETE
        }

    fun markCalibrationPoint(point: ImagePoint, frameIndex: Int): HorizontalJumpDraft {
        require(frameIndex >= 0)
        return when {
            calibrationPointA == null || calibrationFrameIndex != frameIndex -> copy(
                calibrationPointA = point,
                calibrationPointB = null,
                calibrationFrameIndex = frameIndex,
                calibration = null,
                startPoint = null,
                landingHeel = null,
            )
            calibrationPointB == null -> copy(
                calibrationPointB = point,
                calibration = null,
                startPoint = null,
                landingHeel = null,
            )
            else -> copy(
                calibrationPointA = point,
                calibrationPointB = null,
                calibrationFrameIndex = frameIndex,
                calibration = null,
                startPoint = null,
                landingHeel = null,
            )
        }
    }

    fun confirmCalibration(referenceLengthM: Double): HorizontalJumpDraft {
        val pointA = checkNotNull(calibrationPointA) { "Marca el punto A." }
        val pointB = checkNotNull(calibrationPointB) { "Marca el punto B." }
        val frameIndex = checkNotNull(calibrationFrameIndex)
        return copy(
            calibration = MetricScale.create(frameIndex, pointA, pointB, referenceLengthM),
            startPoint = null,
            landingHeel = null,
        )
    }

    fun markNextPoint(point: ImagePoint, frameIndex: Int, ptsUs: Long): HorizontalJumpDraft {
        checkNotNull(calibration) { "Completa primero la calibración." }
        val mark = when (stage) {
            HorizontalJumpStage.START_POINT -> SpatialMark(SpatialMarkType.START_POINT, point, frameIndex, ptsUs)
            HorizontalJumpStage.LANDING_HEEL -> SpatialMark(SpatialMarkType.LANDING_HEEL, point, frameIndex, ptsUs)
            HorizontalJumpStage.CALIBRATION -> error("Completa primero la calibración.")
            HorizontalJumpStage.COMPLETE -> error("La medición ya está completa.")
        }
        return when (mark.type) {
            SpatialMarkType.START_POINT -> copy(startPoint = mark, landingHeel = null)
            SpatialMarkType.LANDING_HEEL -> copy(landingHeel = mark)
        }
    }

    fun moveCalibrationPoint(isPointA: Boolean, point: ImagePoint): HorizontalJumpDraft {
        val frameIndex = calibrationFrameIndex ?: return this
        return if (isPointA) {
            if (calibrationPointA == null) return this
            copy(
                calibrationPointA = point,
                calibrationFrameIndex = frameIndex,
                calibration = null,
                startPoint = null,
                landingHeel = null,
            )
        } else {
            if (calibrationPointB == null) return this
            copy(
                calibrationPointB = point,
                calibrationFrameIndex = frameIndex,
                calibration = null,
                startPoint = null,
                landingHeel = null,
            )
        }
    }

    fun moveStartPoint(point: ImagePoint): HorizontalJumpDraft {
        val current = startPoint ?: return this
        return copy(startPoint = current.copy(point = point))
    }

    fun moveLandingHeel(point: ImagePoint): HorizontalJumpDraft {
        val current = landingHeel ?: return this
        return copy(landingHeel = current.copy(point = point))
    }

    fun clearCalibration(): HorizontalJumpDraft = HorizontalJumpDraft()

    fun clearStartPoint(): HorizontalJumpDraft = copy(startPoint = null, landingHeel = null)

    fun clearLandingHeel(): HorizontalJumpDraft = copy(landingHeel = null)

    /**
     * Flight duration in ms between takeoff and first heel contact when both marks sit
     * inside a biomechanically plausible standing-long-jump window (100 ms – 1200 ms).
     * Returns null when the start mark was placed long before actual takeoff or timestamps
     * are degenerate, so implausible speeds are never fabricated.
     */
    fun flightTimeMsOrNull(): Double? {
        val start = startPoint ?: return null
        val landing = landingHeel ?: return null
        val deltaUs = landing.ptsUs - start.ptsUs
        if (deltaUs <= 0L) return null
        val flightMs = deltaUs / 1_000.0
        return flightMs.takeIf { it in MIN_PLAUSIBLE_FLIGHT_TIME_MS..MAX_PLAUSIBLE_FLIGHT_TIME_MS }
    }

    /** Mean horizontal velocity across flight (D / t_flight) when both distance and flight time are plausible. */
    fun meanHorizontalVelocityMpsOrNull(): Double? {
        val flightMs = flightTimeMsOrNull() ?: return null
        val distanceM = runCatching(::distanceMeters).getOrNull() ?: return null
        val velocity = distanceM / (flightMs / 1_000.0)
        return velocity.takeIf {
            it.isFinite() && it in MIN_PLAUSIBLE_HORIZONTAL_VELOCITY_MPS..MAX_PLAUSIBLE_HORIZONTAL_VELOCITY_MPS
        }
    }

    /** Ratio of calibrated reference length to measured jump distance (higher = less extrapolation error). */
    fun referenceToJumpRatio(): Double? {
        val cal = calibration ?: return null
        val distanceM = runCatching(::distanceMeters).getOrNull()?.takeIf { it > 0.0 } ?: return null
        return (cal.referenceLengthM / distanceM).takeIf { it.isFinite() && it > 0.0 }
    }

    /** True when the calibrated floor reference is shorter than 35% of the measured jump. */
    fun isReferenceShortWarning(): Boolean =
        (referenceToJumpRatio() ?: Double.POSITIVE_INFINITY) < SHORT_REFERENCE_RATIO_THRESHOLD

    fun validationIssue(): MeasurementValidationIssue? {
        val calibration = calibration ?: return MeasurementValidationIssue.HORIZONTAL_CALIBRATION
        val start = startPoint ?: return MeasurementValidationIssue.HORIZONTAL_START
        val landing = landingHeel ?: return MeasurementValidationIssue.HORIZONTAL_LANDING
        if (landing.ptsUs <= start.ptsUs) return MeasurementValidationIssue.HORIZONTAL_EVENT_ORDER
        return runCatching { MetricScale.projectedDistanceMeters(start.point, landing.point, calibration) }
            .exceptionOrNull()?.let { MeasurementValidationIssue.HORIZONTAL_GEOMETRY }
    }

    fun validationError(): String? = when (validationIssue()) {
        null -> null
        MeasurementValidationIssue.HORIZONTAL_CALIBRATION -> "Falta confirmar la calibración."
        MeasurementValidationIssue.HORIZONTAL_START -> "Falta marcar el punto de salida."
        MeasurementValidationIssue.HORIZONTAL_LANDING -> "Falta marcar el talón del aterrizaje."
        MeasurementValidationIssue.HORIZONTAL_EVENT_ORDER -> "El aterrizaje debe estar después de la salida."
        MeasurementValidationIssue.HORIZONTAL_GEOMETRY -> runCatching {
            MetricScale.projectedDistanceMeters(
                checkNotNull(startPoint).point,
                checkNotNull(landingHeel).point,
                checkNotNull(calibration),
            )
        }.exceptionOrNull()?.message
        else -> null
    }

    fun distanceMeters(): Double {
        validationError()?.let { error(it) }
        return MetricScale.projectedDistanceMeters(
            checkNotNull(startPoint).point,
            checkNotNull(landingHeel).point,
            checkNotNull(calibration),
        )
    }

    companion object {
        const val MIN_PLAUSIBLE_FLIGHT_TIME_MS = 100.0
        const val MAX_PLAUSIBLE_FLIGHT_TIME_MS = 1_200.0
        const val MIN_PLAUSIBLE_HORIZONTAL_VELOCITY_MPS = 0.5
        const val MAX_PLAUSIBLE_HORIZONTAL_VELOCITY_MPS = 12.0
        const val SHORT_REFERENCE_RATIO_THRESHOLD = 0.35
        const val MIN_MANUAL_DISTANCE_M = 0.10
        const val MAX_MANUAL_DISTANCE_M = 6.00
    }
}

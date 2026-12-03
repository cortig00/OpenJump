package com.openjump.app.encoder

import com.openjump.app.measurement.MetricCalibration
import com.openjump.app.measurement.MetricScale
import com.openjump.app.measurement.PlanePerspectiveModel
import com.openjump.app.tracking.ImagePoint

/** Encoder compatibility facade over the shared metric calibration. */
object MetricCalibrator {
    const val MINIMUM_REFERENCE_PIXELS = MetricScale.MINIMUM_REFERENCE_PIXELS

    fun create(
        frameIndex: Int,
        pointA: ImagePoint,
        pointB: ImagePoint,
        referenceLengthM: Double,
    ): MetricCalibration = MetricScale.create(frameIndex, pointA, pointB, referenceLengthM)

    fun createFromEllipse(
        frameIndex: Int,
        center: ImagePoint,
        perspective: PlanePerspectiveModel,
        referenceLengthM: Double,
        endpointAngleRadians: Double? = null,
    ): MetricCalibration = MetricScale.createFromEllipse(
        frameIndex = frameIndex,
        center = center,
        perspective = perspective,
        referenceLengthM = referenceLengthM,
        endpointAngleRadians = endpointAngleRadians,
    )

    fun transform(point: ImagePoint, origin: ImagePoint, calibration: MetricCalibration): MetricPoint {
        val dx = point.x - origin.x
        val dy = point.y - origin.y
        val perspective = calibration.perspective
        if (perspective != null) {
            val (mx, my) = perspective.displacementToMeters(dx, dy, calibration.referenceLengthM)
            return MetricPoint(x = mx, y = my)
        }
        return MetricPoint(
            x = dx * calibration.metersPerPixel,
            y = -dy * calibration.metersPerPixel,
        )
    }
}

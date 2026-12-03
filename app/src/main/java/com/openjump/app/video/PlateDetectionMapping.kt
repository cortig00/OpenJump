package com.openjump.app.video

import com.openjump.app.encoder.PlateDetection
import com.openjump.app.encoder.PlateDetectorConfig
import com.openjump.app.measurement.PlanePerspectiveModel
import com.openjump.app.tracking.DecodedTrackingFrame
import com.openjump.app.tracking.ImagePoint
import kotlin.math.max
import kotlin.math.min

/** Maps one-shot detector geometry to post-rotation presentation pixels without changing policy. */
fun PlateDetection.toPresentation(
    frame: DecodedTrackingFrame,
    minimumPerspectiveRatioForCalibration: Double = PlateDetectorConfig().minimumPerspectiveRatioForCalibration,
): PlateDetection {
    require(minimumPerspectiveRatioForCalibration in 0.0..1.0)
    val scaleX = if (frame.image.width <= 1) 1.0 else
        (frame.presentationWidth - 1.0) / (frame.image.width - 1.0)
    val scaleY = if (frame.image.height <= 1) 1.0 else
        (frame.presentationHeight - 1.0) / (frame.image.height - 1.0)
    val scaledEllipse = PlanePerspectiveModel(
        majorAxisPx = max(ellipseMajorAxisPx, ellipseMinorAxisPx),
        minorAxisPx = min(ellipseMajorAxisPx, ellipseMinorAxisPx),
        angleRadians = ellipseAngleRadians,
    ).scaled(scaleX, scaleY)
    val mappedAxisRatio = scaledEllipse.perspectiveRatio
    val mappedPerspectiveRatio = min(perspectiveRatio, mappedAxisRatio)
    return copy(
        center = ImagePoint(center.x * scaleX, center.y * scaleY),
        diameterPx = diameterPx * (scaleX + scaleY) / 2.0,
        perspectiveRatio = mappedPerspectiveRatio,
        ellipseMajorAxisPx = scaledEllipse.majorAxisPx,
        ellipseMinorAxisPx = scaledEllipse.minorAxisPx,
        ellipseAngleRadians = scaledEllipse.angleRadians,
        // Rejection is sticky: a synthetic ratio or later mapping cannot re-enable scale.
        autoCalibrationAccepted = autoCalibrationAccepted &&
            mappedPerspectiveRatio >= minimumPerspectiveRatioForCalibration,
    )
}

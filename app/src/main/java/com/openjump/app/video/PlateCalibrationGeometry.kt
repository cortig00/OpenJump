package com.openjump.app.video

import com.openjump.app.tracking.ImagePoint
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Pure geometry policy shared by review confirmation and the in-memory session seam. */
fun isPlateCircleWithinFrame(
    center: ImagePoint,
    diameterPx: Double,
    angleRadians: Double,
    frameWidth: Int,
    frameHeight: Int,
): Boolean = isPlateEllipseWithinFrame(
    center = center,
    majorAxisPx = diameterPx,
    minorAxisPx = diameterPx,
    angleRadians = angleRadians,
    frameWidth = frameWidth,
    frameHeight = frameHeight,
)

/**
 * Exact axis-aligned containment guard for a rotated plate ellipse inside presentation coordinates
 * `[0, frameWidth - 1] × [0, frameHeight - 1]`. For a circle (`minorAxisPx == majorAxisPx`) the
 * half-extents reduce identically to `radius`, independent of [angleRadians].
 */
fun isPlateEllipseWithinFrame(
    center: ImagePoint,
    majorAxisPx: Double,
    minorAxisPx: Double,
    angleRadians: Double,
    frameWidth: Int,
    frameHeight: Int,
): Boolean {
    if (frameWidth <= 0 || frameHeight <= 0 ||
        !center.x.isFinite() || !center.y.isFinite() ||
        !majorAxisPx.isFinite() || majorAxisPx <= 0.0 ||
        !minorAxisPx.isFinite() || minorAxisPx <= 0.0 ||
        minorAxisPx > majorAxisPx + 1e-6 || !angleRadians.isFinite()
    ) return false
    val a = majorAxisPx / 2.0
    val b = minorAxisPx / 2.0
    val cosA = cos(angleRadians)
    val sinA = sin(angleRadians)
    val extentX = hypot(a * cosA, b * sinA)
    val extentY = hypot(a * sinA, b * cosA)
    return center.x - extentX >= 0.0 && center.x + extentX <= frameWidth - 1.0 &&
        center.y - extentY >= 0.0 && center.y + extentY <= frameHeight - 1.0
}

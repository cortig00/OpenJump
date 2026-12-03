package com.openjump.app.tracking

import kotlin.math.max

/**
 * Learned circular rim signature of a barbell plate at initialization time.
 * Compatibility facade over [EllipticalRimSignature] for circular callers and diagnostics.
 */
internal data class CircularRimSignature(
    val radiusPx: Double,
    /** +1.0 when rim transitions dark-inside -> bright-outside; -1.0 when bright-inside -> dark-outside. */
    val expectedPolarity: Double,
    val baselineGradient: Double,
)

internal data class CircularReanchorEstimate(
    val center: ImagePoint,
    val correctionPx: Double,
    val supportFraction: Double,
    val coveredSectors: Int,
    val medianResidualPx: Double,
)

/**
 * Circular compatibility facade over [EllipticalPlateReanchor].
 */
internal object CircularPlateReanchor {

    fun learnSignature(
        frame: GrayFrame,
        seedCenter: ImagePoint,
        radiusPx: Double,
    ): CircularRimSignature? {
        if (!radiusPx.isFinite() || radiusPx < 12.0) return null
        val sig = EllipticalPlateReanchor.learnSignature(
            frame = frame,
            seedCenter = seedCenter,
            target = PlateEllipseTarget(radiusPx, radiusPx, 0.0),
        ) ?: return null
        return CircularRimSignature(
            radiusPx = sig.semiMajorPx,
            expectedPolarity = sig.expectedPolarity,
            baselineGradient = sig.baselineGradient,
        )
    }

    fun refineCenter(
        frame: GrayFrame,
        predictedCenter: ImagePoint,
        signature: CircularRimSignature,
        maxCorrectionPx: Double = max(6.0, signature.radiusPx * 0.24),
    ): CircularReanchorEstimate? {
        val est = EllipticalPlateReanchor.refineCenter(
            frame = frame,
            predictedCenter = predictedCenter,
            signature = EllipticalRimSignature(
                semiMajorPx = signature.radiusPx,
                semiMinorPx = signature.radiusPx,
                angleRadians = 0.0,
                expectedPolarity = signature.expectedPolarity,
                baselineGradient = signature.baselineGradient,
            ),
            maxCorrectionPx = maxCorrectionPx,
            minSupportOverride = 0.38,
            minSectorsOverride = 5,
            requireWellConditioned = true,
        ) ?: return null
        return CircularReanchorEstimate(
            center = est.center,
            correctionPx = est.correctionPx,
            supportFraction = est.supportFraction,
            coveredSectors = est.coveredSectors,
            medianResidualPx = est.medianResidualPx,
        )
    }
}

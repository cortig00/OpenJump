package com.openjump.app.ui.encoder

import com.openjump.app.encoder.LiveMovementPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LiveBarPathAnalyzerTest {

    @Test
    fun fromPointsNormalizesOriginAndMeasuresHorizontalDrift() {
        assertNull(LiveBarPathAnalyzer.fromPoints(emptyList()))
        val raw = listOf(
            LiveBarPathPoint(xMeters = 0.10, yMeters = 0.00, velocityYMps = -0.3, phase = LiveMovementPhase.ECCENTRIC),
            LiveBarPathPoint(xMeters = 0.14, yMeters = -0.35, velocityYMps = -0.4, phase = LiveMovementPhase.ECCENTRIC),
            LiveBarPathPoint(xMeters = 0.08, yMeters = -0.15, velocityYMps = 0.6, phase = LiveMovementPhase.CONCENTRIC),
            LiveBarPathPoint(xMeters = 0.11, yMeters = 0.00, velocityYMps = 0.4, phase = LiveMovementPhase.CONCENTRIC),
        )
        val snap = LiveBarPathAnalyzer.fromPoints(raw)
        assertNotNull(snap)
        snap!!
        assertEquals(0.0, snap.points.first().xMeters, 1e-9)
        assertEquals(0.0, snap.points.first().yMeters, 1e-9)
        // Relative X spans [-0.02, +0.04] -> total drift = 0.06 m (6 cm)
        assertEquals(0.06, snap.horizontalDriftMeters, 1e-6)
        assertEquals(0.04, snap.maxPositiveXMeters, 1e-6)
        assertEquals(0.02, snap.maxNegativeXMeters, 1e-6)
    }
}

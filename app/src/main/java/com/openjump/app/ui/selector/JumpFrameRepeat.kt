package com.openjump.app.ui.selector

import kotlin.math.roundToLong

/** One instance per hold. Never catch up with a burst after a slow render. */
internal class JumpFrameRepeat(fps: Double?) {
    private val maximum = ((fps?.takeIf { it.isFinite() } ?: 30.0) * 0.85).coerceIn(25.0, 210.0)
    private var remainder = 0.0

    data class Pulse(val frames: Int, val delayMs: Long)

    fun next(elapsedMs: Long): Pulse {
        // Smoothstep has a flat slope at both ends of the ramp.
        val t = ((elapsedMs - 250.0) / 900.0).coerceIn(0.0, 1.0)
        val initial = 1000.0 / 95.0
        val rate = initial + (maximum - initial) * t * t * (3 - 2 * t)
        // Keep seeks at or below 20 Hz. Carry fractional frames so intermediate rates stay smooth.
        val perPulse = (rate / 20.0).coerceAtLeast(1.0) + remainder
        val frames = perPulse.toInt().coerceIn(1, 11)
        remainder = perPulse - frames
        return Pulse(frames, (1000.0 / rate).roundToLong().coerceAtLeast(50L))
    }
}

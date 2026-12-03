package com.openjump.app.ui.camera

import com.openjump.app.camera.JumpCameraState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class CameraHorizonLevelMathTest {
    private val g = 9.81f

    @Test
    fun uprightPortraitAndAllDisplayRotationsReadZeroRollAndLeveled() {
        val cases = listOf(
            // ROTATION_0: +Y is up
            Triple(0f, g, CameraHorizonLevelMath.ROTATION_0),
            // ROTATION_90 (CCW landscape): +X is up
            Triple(g, 0f, CameraHorizonLevelMath.ROTATION_90),
            // ROTATION_180 (upside down): -Y is up
            Triple(0f, -g, CameraHorizonLevelMath.ROTATION_180),
            // ROTATION_270 (CW landscape): -X is up
            Triple(-g, 0f, CameraHorizonLevelMath.ROTATION_270),
        )
        for ((gx, gy, rotation) in cases) {
            val reading = CameraHorizonLevelMath.evaluate(
                gx = gx,
                gy = gy,
                gz = 0f,
                displayRotation = rotation,
                previouslyLeveled = false,
            )
            assertFalse("Rotation $rotation should not be flat", reading.isFlat)
            assertEquals("Rotation $rotation should be 0°", 0f, reading.rollDegrees, 0.01f)
            assertTrue("Rotation $rotation should be leveled", reading.isLeveled)
        }
    }

    @Test
    fun clockwiseTiltProducesPositiveRollAcrossAllDisplayRotations() {
        val alphaDeg = 12f
        val rad = Math.toRadians(alphaDeg.toDouble())
        val s = (g * sin(rad)).toFloat()
        val c = (g * cos(rad)).toFloat()

        // ROTATION_0: screenRight=+X, screenUp=+Y -> sx = -s, sy = +c => gx = -s, gy = +c
        val r0 = CameraHorizonLevelMath.evaluate(-s, c, 0f, CameraHorizonLevelMath.ROTATION_0, false)
        assertEquals(alphaDeg, r0.rollDegrees, 0.05f)
        assertFalse(r0.isLeveled)

        // ROTATION_90: sx = -gy = -s -> gy = +s; sy = gx = +c -> gx = +c
        val r90 = CameraHorizonLevelMath.evaluate(c, s, 0f, CameraHorizonLevelMath.ROTATION_90, false)
        assertEquals(alphaDeg, r90.rollDegrees, 0.05f)

        // ROTATION_180: sx = -gx = -s -> gx = +s; sy = -gy = +c -> gy = -c
        val r180 = CameraHorizonLevelMath.evaluate(s, -c, 0f, CameraHorizonLevelMath.ROTATION_180, false)
        assertEquals(alphaDeg, r180.rollDegrees, 0.05f)

        // ROTATION_270: sx = gy = -s -> gy = -s; sy = -gx = +c -> gx = -c
        val r270 = CameraHorizonLevelMath.evaluate(-c, -s, 0f, CameraHorizonLevelMath.ROTATION_270, false)
        assertEquals(alphaDeg, r270.rollDegrees, 0.05f)
    }

    @Test
    fun counterClockwiseTiltProducesNegativeRoll() {
        val alphaDeg = 8f
        val rad = Math.toRadians(alphaDeg.toDouble())
        val reading = CameraHorizonLevelMath.evaluate(
            gx = (g * sin(rad)).toFloat(),
            gy = (g * cos(rad)).toFloat(),
            gz = 0f,
            displayRotation = CameraHorizonLevelMath.ROTATION_0,
            previouslyLeveled = false,
        )
        assertEquals(-alphaDeg, reading.rollDegrees, 0.05f)
        assertFalse(reading.isLeveled)
    }

    @Test
    fun leveledHysteresisPreventsBoundaryFlicker() {
        assertTrue(CameraHorizonLevelMath.updateLeveledState(1.2f, previouslyLeveled = false))
        assertFalse(CameraHorizonLevelMath.updateLeveledState(1.5f, previouslyLeveled = false))
        assertTrue(CameraHorizonLevelMath.updateLeveledState(1.5f, previouslyLeveled = true))
        assertFalse(CameraHorizonLevelMath.updateLeveledState(1.9f, previouslyLeveled = true))
    }

    @Test
    fun flatDeviceReturnsIsFlatAndHidesLevel() {
        val flatUp = CameraHorizonLevelMath.evaluate(0.1f, 0.1f, g, CameraHorizonLevelMath.ROTATION_0, false)
        assertTrue(flatUp.isFlat)
        assertFalse(flatUp.isLeveled)

        val flatDown = CameraHorizonLevelMath.evaluate(0.1f, 0.1f, -g, CameraHorizonLevelMath.ROTATION_0, true)
        assertTrue(flatDown.isFlat)
        assertFalse(flatDown.isLeveled)

        val zero = CameraHorizonLevelMath.evaluate(0f, 0f, 0f, CameraHorizonLevelMath.ROTATION_0, false)
        assertTrue(zero.isFlat)
    }

    @Test
    fun gravitySmootherConvergesAndResetsCleanly() {
        val smoother = CameraHorizonLevelMath.GravitySmoother(alpha = 0.25f)
        val first = smoother.filter(0f, g, 0f)
        assertEquals(Triple(0f, g, 0f), first)

        var current = first
        repeat(30) {
            current = smoother.filter(g, 0f, 0f)
        }
        assertEquals(g, current.first, 0.02f)
        assertEquals(0f, current.second, 0.02f)

        smoother.reset()
        val afterReset = smoother.filter(0f, -g, 0f)
        assertEquals(Triple(0f, -g, 0f), afterReset)
    }

    @Test
    fun visibilityShowsOnlyWhenReadyWithPermissionAndNoCountdown() {
        assertTrue(CameraHorizonLevelMath.shouldShowHorizon(JumpCameraState.READY, false, true))
        assertFalse(CameraHorizonLevelMath.shouldShowHorizon(JumpCameraState.READY, true, true))
        assertFalse(CameraHorizonLevelMath.shouldShowHorizon(JumpCameraState.READY, false, false))
        for (state in listOf(
            JumpCameraState.BLOCKED,
            JumpCameraState.BINDING,
            JumpCameraState.STARTING,
            JumpCameraState.RECORDING,
            JumpCameraState.FINALIZING,
            JumpCameraState.ERROR,
        )) {
            assertFalse("Hidden in $state", CameraHorizonLevelMath.shouldShowHorizon(state, false, true))
        }
    }
}

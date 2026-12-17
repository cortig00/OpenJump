package com.openjump.app.ui.jumps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JumpMotionTest {
    @Test fun squatIsHeldWithoutDippingAndArmsSwingOnlyOnFreeArmJumps() {
        val held = cmjPose(0f, squatStart = true)
        for (t in 0..1550 step 25) assertEquals(held, cmjPose(t.toFloat(), squatStart = true))
        assertTrue(cmjPose(1800f, squatStart = true).hip.y < held.hip.y)
        assertTrue(swingAngle(1500f, false) > 140f)
        assertTrue(swingAngle(CMJ_TAKEOFF_MS, false) < -45f)
    }

    @Test fun supportLegAndBoxStepKeepSegmentLengthsAndTheFreeFootOffTheGround() {
        var previousY = Float.NEGATIVE_INFINITY
        for (time in 0..6000 step 5) {
            val t = time.toFloat()
            val one = cmjPose(t, unilateral = true)
            val free = checkNotNull(one.farLeg)
            assertTrue(free.ankle.y + 45 < 0f)
            val drop = dropJumpPose(t)
            if (t <= DROP_CONTACT_MS) {
                assertTrue("Unexpected upward impulse at $t", drop.hip.y >= previousY - .001f)
                previousY = drop.hip.y
            }
            for (pose in listOf(one, drop, horizontalPose(t), repeatedPose(t))) {
                assertEquals("thigh at $t", 94f, (pose.hip - pose.knee).getDistance(), .01f)
                assertEquals("shin at $t", 94f, (pose.knee - pose.ankle).getDistance(), .01f)
                pose.farLeg?.let {
                    assertEquals(94f, (it.hip - it.knee).getDistance(), .01f)
                    assertEquals(94f, (it.knee - it.ankle).getDistance(), .01f)
                }
            }
        }
    }

    @Test fun dropHasTwoContactsWithOneRebound() {
        for (time in 0..6000 step 10) {
            val t = time.toFloat()
            val airborne = t < DROP_CONTACT_MS || t > REBOUND_MS && t < DROP_LANDING_MS
            assertEquals(airborne, dropJumpPose(t).toeClearance > 0f)
        }
    }

    @Test fun horizontalJumpHasFixedStartAndFinishAndTheRepeatedGuideContainsTenFlights() {
        assertEquals(0f, horizontalPose(0f).ankle.x, .01f)
        assertEquals(LONG_DISTANCE, horizontalPose(6000f).ankle.x, .01f)
        var airborne = false
        var flights = 0
        for (time in 0..6000 step 5) {
            val lifted = repeatedPose(time.toFloat()).toeClearance > 0f
            if (lifted && !airborne) flights++
            airborne = lifted
        }
        assertEquals(10, flights)
    }
}

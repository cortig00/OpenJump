package com.openjump.app.ui.jumps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CmjPoseTest {
    @Test fun theFeetHoldContactBeforeAndAfterFlightWithoutTuckingTheLegs() {
        for (time in 0..6000 step 10) {
            val pose = cmjPose(time.toFloat())
            assertEquals(94f, (pose.hip - pose.knee).getDistance(), .001f)
            assertEquals(94f, (pose.knee - pose.ankle).getDistance(), .001f)
            assertEquals(111f, (pose.shoulder - pose.hip).getDistance(), .001f)
            if (time > CMJ_TAKEOFF_MS && time < CMJ_CONTACT_MS) {
                assertTrue(pose.toeClearance > 0f)
                assertEquals(187f, pose.ankle.y - pose.hip.y, .001f)
            } else {
                assertEquals(0f, pose.toeClearance, .001f)
            }
        }
        assertEquals(cmjPose(CMJ_TAKEOFF_MS), cmjPose(CMJ_CONTACT_MS))
        assertEquals(cmjPose(0f), cmjPose(6000f))
    }

    @Test fun continuousCountermovementAndLandingAbsorption() {
        assertTrue(cmjPose(1550f).hip.y > cmjPose(1400f).hip.y)
        assertTrue(cmjPose(1550f).hip.y > cmjPose(1700f).hip.y)
        assertTrue(cmjPose(CMJ_APEX_MS).toeClearance > cmjPose(CMJ_APEX_MS - 100).toeClearance)
        assertTrue(cmjPose(4210f).hip.y > cmjPose(CMJ_CONTACT_MS).hip.y)
    }
}

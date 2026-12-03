package com.openjump.app

import com.openjump.app.ui.angles.ANGLE_MULTI_FRAME_SAVE_UI_ENABLED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `debug` comparte el flujo de ángulos V2 con `release` para evitar divergencias entre QA y producción.
 */
class AngleV2FeatureFlagTest {

    @Test
    fun debugBuildEnablesAngleMultiFrameSaveLikeRelease() {
        assertTrue(BuildConfig.ANGLE_MULTI_FRAME_SAVE_UI_ENABLED)
        assertTrue(FeatureFlags.angleMultiFrameSaveEnabled)
        assertTrue(ANGLE_MULTI_FRAME_SAVE_UI_ENABLED)
    }

    @Test
    fun debugBuildKeepsProductionIdentity() {
        assertEquals("com.openjump.app", BuildConfig.APPLICATION_ID)
        assertEquals("debug", BuildConfig.BUILD_TYPE)
    }
}

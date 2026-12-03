package com.openjump.app

import org.junit.Assert.assertFalse
import org.junit.Test

/** Debug also keeps the F-V-P profile hidden behind the flag; only the isolated demo sandbox enables it. */
class FvpFeatureFlagTest {
    @Test
    fun debugBuildHidesFvpProfile() {
        assertFalse(FeatureFlags.fvpEnabled)
    }
}

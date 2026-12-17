package com.openjump.app.ui.jumps

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.openjump.app.protocol.MeasurementSide
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.ui.protocol.JumpProtocolGuideSheet
import com.openjump.app.ui.protocol.ProtocolGuidanceCatalog
import com.openjump.app.ui.theme.OpenJumpTheme
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JumpAnimationTest {
    @get:Rule val rule = createComposeRule()

    @Test fun unilateralGuideRespectsTheSelectedSideAndLetsYouPreviewTheOtherOne() {
        rule.setContent {
            OpenJumpTheme {
                val guide = checkNotNull(ProtocolGuidanceCatalog.forProtocol(ProtocolId.UNILATERAL))
                JumpProtocolGuideSheet(ProtocolId.UNILATERAL, guide, MeasurementSide.RIGHT) {}
            }
        }
        rule.onNodeWithTag("unilateral-preview-RIGHT").assertIsSelected()
        rule.onNodeWithTag("unilateral-preview-LEFT").performClick().assertIsSelected()
        rule.onNodeWithTag("unilateral-guide-UNILATERAL").assertIsDisplayed()
    }

    @Test fun allSequencesMoveInBothThemes() {
        val export = InstrumentationRegistry.getArguments().getString("jumpEvidence") == "true"
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val bitmap = Bitmap.createBitmap(600, 330, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        for (protocol in ProtocolId.entries) {
            val sides = if (protocol == ProtocolId.UNILATERAL) MeasurementSide.entries else listOf(MeasurementSide.LEFT)
            for (side in sides) for (dark in listOf(false, true)) {
                val renderer = JumpGuideIllustration(dark, protocol, side)
                fun draw(t: Float) = renderer.draw(canvas, t, 600f, 330f)
                draw(0f)
                val start = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                draw(2850f)
                assertFalse(protocol.storageKey, start.sameAs(bitmap))
                if (!export) continue
                val suffix = if (sides.size > 1) "-${side.storageKey}" else ""
                val theme = if (dark) "dark" else "light"
                val directory = cache.resolve("jump-guides/${protocol.storageKey}$suffix-$theme")
                directory.mkdirs()
                for (frame in 0 until 120) {
                    draw(frame * 50f)
                    directory.resolve("$frame.png").outputStream().use {
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                    }
                }
            }
        }
    }
}

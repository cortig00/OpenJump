package com.openjump.app.ui.result

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.video.export.VideoHudEncoderRepSegment
import com.openjump.app.video.export.VideoHudSpec
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Alcance de exportación (#9 v1) en el estudio del encoder: "Full" es el valor por defecto y solo
 * aparece "Mejor rep. (MCV)" cuando hay una repetición VALID con MCV numérico utilizable. No exporta
 * ni valida MP4: eso lo cubre [com.openjump.app.video.export.TrajectoryVideoExporterInstrumentedTest].
 */
@RunWith(AndroidJUnit4::class)
class VideoExportBestRepInstrumentedTest {

    @get:Rule
    val rule = createComposeRule()

    private fun source(withMcv: Boolean): VideoExportSource {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val asset = File(context.cacheDir, "export_clip_3s.mp4")
        if (!asset.isFile) {
            InstrumentationRegistry.getInstrumentation().context.assets.open("export_clip_3s.mp4")
                .use { input -> asset.outputStream().use(input::copyTo) }
        }
        val reps = listOf(
            VideoHudEncoderRepSegment(
                repNumber = 1,
                startPtsUs = 200_000L,
                endPtsUs = 900_000L,
                mcvLabel = "0.62 m/s",
                mcvMps = if (withMcv) 0.62 else null,
            ),
            VideoHudEncoderRepSegment(
                repNumber = 2,
                startPtsUs = 1_000_000L,
                endPtsUs = 1_900_000L,
                mcvLabel = "0.81 m/s",
                mcvMps = if (withMcv) 0.81 else 0.0,
            ),
        )
        return VideoExportSource(
            videoUri = "file://${asset.absolutePath}",
            videoIndex = null,
            hudSpec = VideoHudSpec(
                title = "Sentadilla",
                subtitle = "MCV",
                primaryLabel = "MCV",
                primaryValue = "0.81 m/s",
                encoderReps = reps,
                repPrefix = "REP",
                totalReps = 2,
            ),
            previewTimeUs = 1_400_000L,
        )
    }

    private fun setStudio(source: VideoExportSource) {
        rule.setContent {
            OpenJumpTheme {
                VideoExportStudioSection(
                    source = source,
                    lightTheme = false,
                    onLightThemeChange = {},
                    onBusyChange = {},
                )
            }
        }
    }

    @Test
    fun muestra_full_por_defecto_y_permite_elegir_cualquier_repeticion() {
        setStudio(source(withMcv = true))

        rule.onNodeWithTag("video-studio-range-full").assertExists().assertIsSelected()
        rule.onNodeWithTag("video-studio-rep-picker").assertDoesNotExist()

        rule.onNodeWithTag("video-studio-range-best-rep").assertExists().performClick()
        rule.onNodeWithTag("video-studio-range-best-rep").assertIsSelected()
        rule.onNodeWithTag("video-studio-rep-picker").assertExists()
        // Preselects best MCV rep (rep 2 = 0.81 m/s) and allows switching to rep 1 (0.62 m/s).
        rule.onNodeWithTag("video-studio-range-rep-2").assertExists().assertIsSelected()
        rule.onNodeWithTag("video-studio-range-rep-1").assertExists().performClick()
        rule.onNodeWithTag("video-studio-range-rep-1").assertIsSelected()
        rule.onNodeWithTag("video-studio-export-btn").assertExists()
    }

    @Test
    fun oculta_el_alcance_mejor_rep_cuando_no_hay_mcv_numerico() {
        setStudio(source(withMcv = false))

        rule.onNodeWithTag("video-studio-range-full").assertDoesNotExist()
        rule.onNodeWithTag("video-studio-range-best-rep").assertDoesNotExist()
        rule.onNodeWithTag("video-studio-export-btn").assertExists()
    }
}

package com.openjump.app.video

import android.content.Context
import android.net.Uri
import com.openjump.app.R
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.encoder.EncoderSetup
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Offline examples for the same import and measurement pipelines as user videos. */
object DemoSampleVideo {
    // Change the cache key when replacing a clip. Existing saved sessions may still refer to the old URI.
    private const val DEMO_DIR = "demo"
    private const val DEMO_JUMP_FILE = "demo_cmj_sample_v2.mp4"

    const val ENCODER_DEMO_PLATE_DIAMETER_CM = 45.0
    const val BELT_PIN_DISTANCE_CM = 25.0

    enum class EncoderExample(val setup: EncoderSetup, val rawRes: Int, val fileName: String) {
        SQUAT(EncoderSetup(EncoderExercise.SQUAT, 80.0), R.raw.demo_encoder_squat_sample, "demo_encoder_squat_sample_v2.mp4"),
        PULL_UP(EncoderSetup(EncoderExercise.PULL_UP, 10.0), R.raw.demo_encoder_pullup_sample, "demo_encoder_pullup_sample.mp4"),
    }

    suspend fun ensureCachedUri(context: Context): Uri =
        ensureResourceCachedUri(context, R.raw.demo_cmj_sample, DEMO_JUMP_FILE)

    suspend fun ensureEncoderCachedUri(context: Context, example: EncoderExample): Uri =
        ensureResourceCachedUri(context, example.rawRes, example.fileName)

    private suspend fun ensureResourceCachedUri(
        context: Context,
        rawResId: Int,
        fileName: String,
    ): Uri = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, DEMO_DIR).apply { mkdirs() }
        val target = File(dir, fileName)
        if (!target.isFile || target.length() == 0L) {
            val tmp = File(dir, "$fileName.tmp")
            context.resources.openRawResource(rawResId).use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
        Uri.fromFile(target)
    }
}

package com.openjump.app.benchmark

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.openjump.app.tracking.DecodedTrackingFrame
import com.openjump.app.tracking.GrayFrame
import com.openjump.app.video.VideoFrameIndexer
import com.openjump.app.video.VideoTrackingFrameSource
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Android-only parity check for [MmrPrefetchFrameSource] against a real MP4 asset decoded via
 * `MediaMetadataRetriever` (comparing exact grayscale bytes + canonical PTS).
 * All pure-JVM backpressure/concurrency/error tests live in `MmrPrefetchFrameSourceUnitTest`.
 */
@RunWith(AndroidJUnit4::class)
@Suppress("DEPRECATION")
class MmrPrefetchFrameSourceTest {

    @Test(timeout = 120_000)
    fun prefetchPreservesExactGrayscaleAndPtsOnTranslatedFixture() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val video = File(context.cacheDir, "mmr-prefetch-translation-${System.nanoTime()}.mp4")
        instrumentation.context.assets.open("tracking_translation.mp4").use { input ->
            video.outputStream().use { output -> input.copyTo(output) }
        }
        var executor: java.util.concurrent.ExecutorService? = null
        var dispatcher: ExecutorCoroutineDispatcher? = null
        var direct: VideoTrackingFrameSource? = null
        var inner: VideoTrackingFrameSource? = null
        var wrapper: MmrPrefetchFrameSource? = null
        try {
            val index = VideoFrameIndexer.indexFromPath(video.absolutePath)
            assertTrue("translated fixture expected", index.frameCount in 2..120)
            direct = VideoTrackingFrameSource(context, Uri.fromFile(video), index)
            val expected = mutableListOf<DecodedTrackingFrame>()
            direct.forEachFrame(0) { frame ->
                expected += frame.copy(image = GrayFrame(frame.image.width, frame.image.height, frame.image.pixels.clone()))
                true
            }
            assertEquals(index.frameCount, expected.size)

            val owned = MmrPrefetchFrameSource.newOwnedDispatcher("mmr-prefetch-test-owner")
            executor = owned.first
            dispatcher = owned.second
            inner = VideoTrackingFrameSource(
                context = context,
                uri = Uri.fromFile(video),
                index = index,
                previewObserver = null,
                decoderDispatcher = dispatcher,
            )
            wrapper = MmrPrefetchFrameSource(
                delegate = inner,
                ownerDispatcher = dispatcher,
                ownerExecutor = executor,
            )
            val seed = wrapper.frameAt(0)
            assertEquals(index.timeOf(0), seed.timestampUs)
            assertEquals(expected[0].image.width, seed.image.width)
            assertTrue(seed.image.pixels.contentEquals(expected[0].image.pixels))

            val actual = mutableListOf<DecodedTrackingFrame>()
            val consumerThread = Thread.currentThread().id
            wrapper.forEachFrame(0) { frame ->
                assertEquals(consumerThread, Thread.currentThread().id)
                actual += frame
                true
            }
            assertEquals(expected.size, actual.size)
            actual.forEachIndexed { position, frame ->
                val want = expected[position]
                assertEquals(position, frame.frameIndex)
                assertEquals(index.timeOf(position), frame.timestampUs)
                assertEquals(index.frameTimesUs[position], frame.timestampUs)
                assertEquals(want.image.width, frame.image.width)
                assertEquals(want.image.height, frame.image.height)
                assertTrue("gray pixels differ at frame $position", want.image.pixels.contentEquals(frame.image.pixels))
                assertTrue(frame.image.width <= 720 && frame.image.height <= 720)
            }
            val diagnostics = wrapper.diagnostics()
            assertEquals(2, diagnostics.queueCapacity)
            assertTrue(diagnostics.highWaterMark in 0..4)
            assertTrue(diagnostics.maxOwnedBytes <= MmrPrefetchFrameSource.MAX_ADDITIONAL_BYTES)
            assertEquals(index.frameCount, diagnostics.produced)
            assertEquals(index.frameCount, diagnostics.consumed)
            assertEquals(1, diagnostics.producerThreadIds.size)
            assertNotEquals(consumerThread, diagnostics.producerThreadIds.single())
            assertEquals(consumerThread, diagnostics.consumerThreadId)
            assertTrue(diagnostics.joined)
            wrapper.close()
            assertTrue(executor.isShutdown)
            assertTrue("owner must actually terminate, not just shutdown", executor.awaitTermination(5, TimeUnit.SECONDS))
            assertTrue(wrapper.diagnostics().ownerShutdown)
            assertTrue(wrapper.diagnostics().ownerTerminated)
            wrapper.close()
        } finally {
            try { wrapper?.close() } catch (_: Throwable) {}
            try { direct?.close() } catch (_: Throwable) {}
            video.delete()
        }
    }
}

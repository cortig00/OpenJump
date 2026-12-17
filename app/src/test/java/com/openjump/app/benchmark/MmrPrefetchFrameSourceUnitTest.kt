package com.openjump.app.benchmark

import com.openjump.app.tracking.DecodedTrackingFrame
import com.openjump.app.tracking.GrayFrame
import com.openjump.app.tracking.TrackingFrameSource
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Pure-JVM concurrency, backpressure, cancellation, envelope, and lifecycle tests for
 * [MmrPrefetchFrameSource]. Real MP4 `MediaMetadataRetriever` parity stays in
 * `MmrPrefetchFrameSourceTest` (`androidTest`).
 */
@Suppress("DEPRECATION")
class MmrPrefetchFrameSourceUnitTest {

    @Test
    fun envelopeConstantsStayBounded() {
        assertEquals(2, MmrPrefetchFrameSource.QUEUE_CAPACITY)
        assertEquals(720, MmrPrefetchFrameSource.MAX_TRACKING_DIMENSION)
        assertEquals(518400, MmrPrefetchFrameSource.MAX_GRAY_BYTES)
        assertEquals(4, MmrPrefetchFrameSource.MAX_OUTSTANDING_FRAMES)
        assertEquals(2073600, MmrPrefetchFrameSource.MAX_ADDITIONAL_BYTES)
        assertTrue(MmrPrefetchFrameSource.MAX_ADDITIONAL_BYTES < 2 * 1024 * 1024)
        assertEquals(66L * 1024L * 1024L, MmrPrefetchFrameSource.COMBINED_IMAGE_ENVELOPE_BYTES)
    }

    @Test(timeout = 30_000)
    fun fakeOrderBackpressureAndSingleOwnerThread() = runBlocking {
        val (executor, dispatcher) = MmrPrefetchFrameSource.newOwnedDispatcher("mmr-prefetch-fake-owner")
        val frames = sampleFrames(6)
        val fake = FakeOwnerSource(frames, dispatcher)
        val wrapper = MmrPrefetchFrameSource(fake, dispatcher, executor)
        try {
            val seen = mutableListOf<Int>()
            wrapper.forEachFrame(0) { frame ->
                seen += frame.frameIndex
                delay(2)
                true
            }
            assertEquals(listOf(0, 1, 2, 3, 4, 5), seen)
            val diagnostics = wrapper.diagnostics()
            assertEquals(6, diagnostics.produced)
            assertEquals(6, diagnostics.consumed)
            assertTrue(diagnostics.highWaterMark in 1..4)
            assertTrue(diagnostics.maxOwnedBytes in 16..(4 * 16).toLong())
            assertEquals(1, diagnostics.producerThreadIds.size)
            assertTrue(fake.forEachThreads.isNotEmpty())
            assertEquals(1, fake.forEachThreads.toSet().size)
            assertEquals(diagnostics.producerThreadIds.single(), fake.forEachThreads.first())
            assertNotEquals(Thread.currentThread().id, fake.forEachThreads.first())
        } finally {
            wrapper.close()
            assertTrue(executor.isShutdown)
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
            assertTrue(wrapper.diagnostics().ownerTerminated)
        }
    }

    @Test(timeout = 30_000)
    fun consumerFalseStopsWithoutProgressingFuture() = runBlocking {
        val (executor, dispatcher) = MmrPrefetchFrameSource.newOwnedDispatcher("mmr-prefetch-false-owner")
        val frames = sampleFrames(8)
        val wrapper = MmrPrefetchFrameSource(FakeOwnerSource(frames, dispatcher), dispatcher, executor)
        try {
            val seen = mutableListOf<Int>()
            wrapper.forEachFrame(0) { frame ->
                seen += frame.frameIndex
                seen.size < 2
            }
            assertEquals(listOf(0, 1), seen)
            val diagnostics = wrapper.diagnostics()
            assertEquals(2, diagnostics.consumed)
            assertTrue(diagnostics.produced <= diagnostics.consumed + 3)
            if (diagnostics.produced < frames.size) assertTrue(diagnostics.cancelled)
            assertTrue(diagnostics.joined)
        } finally {
            wrapper.close()
        }
    }

    @Test(timeout = 30_000)
    fun producerErrorPropagatesAfterPendingConsumed() = runBlocking {
        val (executor, dispatcher) = MmrPrefetchFrameSource.newOwnedDispatcher("mmr-prefetch-error-owner")
        val fake = FakeOwnerSource(
            sampleFrames(5),
            dispatcher,
            failAtIndex = 3,
            failWith = RuntimeException("fake decode failure at 3"),
        )
        val wrapper = MmrPrefetchFrameSource(fake, dispatcher, executor)
        try {
            val seen = mutableListOf<Int>()
            try {
                wrapper.forEachFrame(0) { frame ->
                    seen += frame.frameIndex
                    true
                }
                fail("producer failure must propagate")
            } catch (error: RuntimeException) {
                assertEquals("fake decode failure at 3", error.message)
            }
            assertEquals(listOf(0, 1, 2), seen)
            assertTrue(wrapper.diagnostics().joined)
        } finally {
            wrapper.close()
        }
    }

    @Test(timeout = 30_000)
    fun consumerErrorCancelsProducerWithoutLosingPrimary() = runBlocking {
        val (executor, dispatcher) = MmrPrefetchFrameSource.newOwnedDispatcher("mmr-prefetch-consumer-error")
        val wrapper = MmrPrefetchFrameSource(FakeOwnerSource(sampleFrames(6), dispatcher), dispatcher, executor)
        try {
            try {
                wrapper.forEachFrame(0) { throw IllegalStateException("fake KLT failure") }
                fail("consumer failure must propagate")
            } catch (error: IllegalStateException) {
                assertEquals("fake KLT failure", error.message)
            }
            val diagnostics = wrapper.diagnostics()
            assertTrue(diagnostics.cancelled)
            assertTrue(diagnostics.joined)
            assertEquals(1, diagnostics.consumed)
            assertTrue(diagnostics.produced >= diagnostics.consumed)
        } finally {
            wrapper.close()
        }
    }

    @Test(timeout = 30_000)
    fun concurrentCloseAndReentryAreRejectedExplicitly() = runBlocking {
        val (executor, dispatcher) = MmrPrefetchFrameSource.newOwnedDispatcher("mmr-prefetch-reentry")
        val wrapper = MmrPrefetchFrameSource(FakeOwnerSource(sampleFrames(4, size = 2), dispatcher), dispatcher, executor)
        try {
            val entered = CompletableDeferred<Unit>()
            val first = launch {
                wrapper.forEachFrame(0) {
                    if (!entered.isCompleted) entered.complete(Unit)
                    delay(10)
                    true
                }
            }
            entered.await()
            try {
                wrapper.forEachFrame(0) { true }
                fail("concurrent forEachFrame must be rejected")
            } catch (_: IllegalStateException) {
            }
            first.join()
            wrapper.close()
            try {
                wrapper.frameAt(0)
                fail("frameAt after close must be rejected")
            } catch (_: IllegalStateException) {
            }
            try {
                wrapper.forEachFrame(0) { true }
                fail("forEachFrame after close must be rejected")
            } catch (_: IllegalStateException) {
            }
            wrapper.close()
            assertTrue(executor.isShutdown)
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
        } finally {
            runCatching { wrapper.close() }
        }
    }

    @Test(timeout = 30_000)
    fun closeFromOwnerThreadDoesNotDeadlock() = runBlocking {
        val (executor, dispatcher) = MmrPrefetchFrameSource.newOwnedDispatcher("mmr-prefetch-owner-close")
        val fake = FakeOwnerSource(sampleFrames(2, size = 2), dispatcher)
        val wrapper = MmrPrefetchFrameSource(fake, dispatcher, executor)
        try {
            withContext(dispatcher) { wrapper.close() }
            assertTrue(fake.closed)
            assertTrue(fake.closeThreads.isNotEmpty())
            assertTrue(executor.isShutdown)
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
            assertTrue(wrapper.diagnostics().ownerTerminated)
        } finally {
            runCatching { wrapper.close() }
        }
    }

    @Test(timeout = 30_000)
    fun cancellationWhenBlockedJoinsProducer() = runBlocking {
        val (executor, dispatcher) = MmrPrefetchFrameSource.newOwnedDispatcher("mmr-prefetch-cancel-blocked")
        val wrapper = MmrPrefetchFrameSource(FakeOwnerSource(sampleFrames(10), dispatcher), dispatcher, executor)
        try {
            val entered = CompletableDeferred<Unit>()
            val job = launch {
                wrapper.forEachFrame(0) {
                    if (!entered.isCompleted) entered.complete(Unit)
                    delay(20)
                    true
                }
            }
            entered.await()
            job.cancel(CancellationException("test cancel while producer blocked on backpressure"))
            job.join()
            val diagnostics = wrapper.diagnostics()
            assertTrue(diagnostics.cancelled)
            assertTrue(diagnostics.joined)
        } finally {
            wrapper.close()
        }
    }

    @Test(timeout = 30_000)
    fun concurrentCloseWhileActiveRejectedThenCancelJoinIdleClose() = runBlocking {
        val (executor, dispatcher) = MmrPrefetchFrameSource.newOwnedDispatcher("mmr-prefetch-close-active")
        val fake = FakeOwnerSource(sampleFrames(10), dispatcher)
        val wrapper = MmrPrefetchFrameSource(fake, dispatcher, executor)
        val entered = CompletableDeferred<Unit>()
        val work = launch {
            wrapper.forEachFrame(0) {
                if (!entered.isCompleted) entered.complete(Unit)
                delay(40)
                true
            }
        }
        try {
            entered.await()
            try {
                wrapper.close()
                fail("close while active must be rejected")
            } catch (_: IllegalStateException) {
            }
            assertFalse(wrapper.diagnostics().closed)
            assertFalse(wrapper.diagnostics().ownerShutdown)
            assertFalse(executor.isShutdown)
            work.cancel(CancellationException("test cancel active forEachFrame"))
            work.join()
            assertTrue(wrapper.diagnostics().joined)
            withContext(dispatcher) { wrapper.close() }
            assertTrue(fake.closed)
            assertTrue(executor.isShutdown)
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
            assertTrue(wrapper.diagnostics().ownerTerminated)
        } finally {
            if (work.isActive) {
                work.cancel(CancellationException("test cleanup"))
                work.join()
            }
            runCatching { wrapper.close() }
        }
    }

    @Test(timeout = 30_000)
    fun consumerCurrentBytesCountedDuringOnFrameAndOverWideFrameFailsFast() = runBlocking {
        val (executor, dispatcher) = MmrPrefetchFrameSource.newOwnedDispatcher("mmr-prefetch-consumer-current")
        val wrapper = MmrPrefetchFrameSource(FakeOwnerSource(sampleFrames(4), dispatcher), dispatcher, executor)
        try {
            val observedConsumed = mutableListOf<Int>()
            wrapper.forEachFrame(0) { frame ->
                observedConsumed += wrapper.diagnostics().consumed
                assertEquals(frame.frameIndex, wrapper.diagnostics().consumed)
                true
            }
            assertEquals(listOf(0, 1, 2, 3), observedConsumed)
            val diagnostics = wrapper.diagnostics()
            assertEquals(4, diagnostics.consumed)
            assertTrue(diagnostics.highWaterMark in 1..4)
            assertTrue(diagnostics.maxOwnedBytes in 16..(4 * 16).toLong())
        } finally {
            wrapper.close()
        }

        val (wideExec, wideDisp) = MmrPrefetchFrameSource.newOwnedDispatcher("mmr-prefetch-overwide")
        val wide = DecodedTrackingFrame(0, 0L, GrayFrame(800, 2, ByteArray(1600)), 800, 2)
        val wideWrapper = MmrPrefetchFrameSource(FakeOwnerSource(listOf(wide), wideDisp), wideDisp, wideExec)
        try {
            try {
                wideWrapper.forEachFrame(0) { true }
                fail("over-wide frame must fail fast")
            } catch (_: IllegalArgumentException) {
            }
            assertTrue(wideWrapper.diagnostics().joined)
            try {
                wideWrapper.frameAt(0)
                fail("over-wide seed must fail fast")
            } catch (_: IllegalArgumentException) {
            }
        } finally {
            wideWrapper.close()
            assertTrue(wideExec.awaitTermination(5, TimeUnit.SECONDS))
        }
    }

    @Test(timeout = 30_000)
    fun ownerTerminationSeparateFromShutdownAndRepeatedCancelHandoffStaysReusable() = runBlocking {
        val (executor, dispatcher) = MmrPrefetchFrameSource.newOwnedDispatcher("mmr-prefetch-cancel-race")
        val wrapper = MmrPrefetchFrameSource(FakeOwnerSource(sampleFrames(40, size = 2), dispatcher), dispatcher, executor)
        try {
            repeat(25) {
                val firstReceived = CompletableDeferred<Unit>()
                val running = launch {
                    wrapper.forEachFrame(0) {
                        firstReceived.complete(Unit)
                        yield()
                        true
                    }
                }
                firstReceived.await()
                running.cancel()
                running.join()
                assertTrue(wrapper.diagnostics().joined)
                assertEquals(0, wrapper.frameAt(0).frameIndex)
            }
            assertFalse(executor.isShutdown)
            wrapper.close()
            assertTrue(executor.isShutdown)
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
            val diagnostics = wrapper.diagnostics()
            assertTrue(diagnostics.ownerShutdown)
            assertTrue(diagnostics.ownerTerminated)
            assertTrue(diagnostics.ownerTerminatedOrShutdown)
        } finally {
            runCatching { wrapper.close() }
        }
    }

    private fun sampleFrames(count: Int, size: Int = 4): List<DecodedTrackingFrame> = (0 until count).map { pos ->
        DecodedTrackingFrame(
            frameIndex = pos,
            timestampUs = 1_000L * pos,
            image = GrayFrame(size, size, ByteArray(size * size) { pos.toByte() }),
            presentationWidth = size,
            presentationHeight = size,
        )
    }

    private class FakeOwnerSource(
        private val frames: List<DecodedTrackingFrame>,
        private val ownerDispatcher: ExecutorCoroutineDispatcher,
        private val failAtIndex: Int? = null,
        private val failWith: Throwable? = null,
    ) : TrackingFrameSource {
        override val frameCount: Int get() = frames.size
        val forEachThreads: MutableList<Long> = Collections.synchronizedList(mutableListOf())
        val closeThreads: MutableList<Long> = Collections.synchronizedList(mutableListOf())
        var closed: Boolean = false

        override suspend fun frameAt(index: Int): DecodedTrackingFrame = withContext(ownerDispatcher) {
            if (failAtIndex != null && index == failAtIndex) throw failWith ?: RuntimeException("fake failure at $index")
            frames[index]
        }

        override suspend fun forEachFrame(
            startIndex: Int,
            onFrame: suspend (DecodedTrackingFrame) -> Boolean,
        ) = withContext(ownerDispatcher) {
            forEachThreads += Thread.currentThread().id
            for (position in startIndex until frames.size) {
                if (failAtIndex != null && position == failAtIndex) {
                    throw failWith ?: RuntimeException("fake failure at $position")
                }
                if (!onFrame(frames[position])) break
            }
        }

        override fun close() {
            closeThreads += Thread.currentThread().id
            closed = true
        }
    }
}

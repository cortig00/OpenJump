package com.openjump.app.ui.result

import com.openjump.app.measurement.MetricCalibration
import com.openjump.app.protocol.EventType
import com.openjump.app.protocol.MeasurementMethod
import com.openjump.app.protocol.MetricKey
import com.openjump.app.protocol.MetricUnit
import com.openjump.app.protocol.MetricValue
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.protocol.SpatialMark
import com.openjump.app.protocol.SpatialMarkType
import com.openjump.app.protocol.VideoSource
import com.openjump.app.tracking.ImagePoint
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class JumpVideoPlaybackLogicTest {

    private fun uniformFrames(count: Int, startUs: Long = 100_000L, stepUs: Long = 16_667L): LongArray =
        LongArray(count) { i -> startUs + i * stepUs }

    private fun stubModel(
        protocolId: ProtocolId,
        events: List<ResultEventUiModel> = emptyList(),
        horizontal: HorizontalResultUiModel? = null,
    ): ResultUiModel = ResultUiModel(
        protocolId = protocolId,
        protocolTitle = protocolId.name,
        protocolShortName = protocolId.name,
        dateTime = null,
        primaryMetric = MetricValue(MetricKey.HEIGHT_CM, 35.0, MetricUnit.CENTIMETER),
        secondaryMetrics = emptyList(),
        estimatedMetrics = emptyList(),
        method = MeasurementMethod.FLIGHT_TIME,
        attempt = AttemptContextUiModel(
            ordinal = 0,
            side = null,
            source = VideoSource.RECORDED,
            detectedFps = 60,
            dropHeightCm = null,
            distanceCm = null,
        ),
        timeline = null,
        events = events,
        horizontal = horizontal,
        videoUri = "content://openjump/test.mp4",
    )

    @Test
    fun `buildMarkers maps CMJ events to exact nearest frames and initial focus lands on takeoff`() {
        val frames = uniformFrames(120, startUs = 0L, stepUs = 20_000L) // 50 fps, 0..2.38s
        val model = stubModel(
            protocolId = ProtocolId.CMJ,
            events = listOf(
                ResultEventUiModel(EventType.MOVEMENT_START, 0, 405_000L), // nearest idx 20 (400_000)
                ResultEventUiModel(EventType.TAKEOFF, 0, 800_000L),        // exact idx 40
                ResultEventUiModel(EventType.LANDING, 0, 1_300_000L),      // exact idx 65
            ),
        )

        val markers = JumpVideoPlaybackLogic.buildMarkers(model, frames)
        assertEquals(3, markers.size)
        assertEquals(JumpVideoMarkerKind.MOVEMENT_START, markers[0].kind)
        assertEquals(20, markers[0].frameIndex)
        assertEquals(JumpVideoMarkerKind.TAKEOFF, markers[1].kind)
        assertEquals(40, markers[1].frameIndex)
        assertEquals(JumpVideoMarkerKind.LANDING, markers[2].kind)
        assertEquals(65, markers[2].frameIndex)
        assertEquals(40, JumpVideoPlaybackLogic.initialFocusFrameIndex(markers, frames))
    }

    @Test
    fun `computeLoopWindow pads jump anchors and excludes horizontal calibration frame`() {
        val frames = uniformFrames(200, startUs = 0L, stepUs = 25_000L) // 40 fps, 0..4.975s
        val horizontal = HorizontalResultUiModel(
            calibration = MetricCalibration(
                frameIndex = 10, // 250ms (early calibration)
                pointA = ImagePoint(0.0, 0.0),
                pointB = ImagePoint(100.0, 0.0),
                referenceLengthM = 1.0,
                metersPerPixel = 0.01,
            ),
            startPoint = SpatialMark(SpatialMarkType.START_POINT, ImagePoint(10.0, 10.0), 80, 2_000_000L),
            landingHeel = SpatialMark(SpatialMarkType.LANDING_HEEL, ImagePoint(190.0, 10.0), 100, 2_500_000L),
        )
        val model = stubModel(protocolId = ProtocolId.HORIZONTAL, horizontal = horizontal)
        val markers = JumpVideoPlaybackLogic.buildMarkers(model, frames)
        assertEquals(3, markers.size)
        assertEquals(JumpVideoMarkerKind.HORIZONTAL_CALIBRATION, markers[0].kind)
        assertEquals(80, JumpVideoPlaybackLogic.initialFocusFrameIndex(markers, frames))

        val loop = JumpVideoPlaybackLogic.computeLoopWindow(markers, frames)
        assertNotNull(loop)
        // Loop starts around 2_000_000 - 350_000 = 1_650_000 (idx 66), NOT back at calibration (idx 10)
        assertEquals(66, loop!!.startIndex)
        // Loop ends around 2_500_000 + 450_000 = 2_950_000 (idx 118)
        assertEquals(118, loop.endIndex)
        assertEquals(1_300_000L, loop.durationUs)
        assertEquals("1.30 s", JumpVideoPlaybackLogic.formatLoopDurationShort(loop.durationUs, Locale.US))
    }

    @Test
    fun `resolvePhase distinguishes preparation contact flight and landing including repeated jumps`() {
        val frames = uniformFrames(200, startUs = 0L, stepUs = 20_000L)
        val repeatedModel = stubModel(
            protocolId = ProtocolId.REPEATED_10_5,
            events = listOf(
                ResultEventUiModel(EventType.INITIAL_CONTACT, 0, 200_000L),
                ResultEventUiModel(EventType.TAKEOFF, 0, 400_000L),
                ResultEventUiModel(EventType.LANDING, 0, 800_000L),
                ResultEventUiModel(EventType.TAKEOFF, 1, 1_000_000L),
                ResultEventUiModel(EventType.LANDING, 1, 1_400_000L),
            ),
        )
        val markers = JumpVideoPlaybackLogic.buildMarkers(repeatedModel, frames)

        assertEquals(JumpVideoPhase.READY, JumpVideoPlaybackLogic.resolvePhase(100_000L, markers))
        assertEquals(JumpVideoPhase.CONTACT, JumpVideoPlaybackLogic.resolvePhase(300_000L, markers))
        assertEquals(JumpVideoPhase.IN_FLIGHT, JumpVideoPlaybackLogic.resolvePhase(600_000L, markers))
        // Between first landing and second takeoff is ground contact, not final landed
        assertEquals(JumpVideoPhase.CONTACT, JumpVideoPlaybackLogic.resolvePhase(900_000L, markers))
        assertEquals(JumpVideoPhase.IN_FLIGHT, JumpVideoPlaybackLogic.resolvePhase(1_200_000L, markers))
        assertEquals(JumpVideoPhase.LANDED, JumpVideoPlaybackLogic.resolvePhase(1_500_000L, markers))
    }

    @Test
    fun `presentation and source pts conversions preserve non-zero origin and speed labels format cleanly`() {
        val origin = 500_000L
        assertEquals(250L, JumpVideoPlaybackLogic.presentationPositionMs(750_000L, origin))
        assertEquals(750_000L, JumpVideoPlaybackLogic.sourcePtsFromPresentation(250_000L, origin))
        assertEquals("0.25×", JumpVideoPlaybackLogic.formatSpeedLabel(0.25f))
        assertEquals("0.5×", JumpVideoPlaybackLogic.formatSpeedLabel(0.5f))
        assertEquals("1×", JumpVideoPlaybackLogic.formatSpeedLabel(1.0f))
        assertEquals(0.5f, JumpVideoPlaybackLogic.nextSpeed(1.0f), 0.001f)
        assertEquals(0.25f, JumpVideoPlaybackLogic.nextSpeed(0.5f), 0.001f)
        assertEquals(1.0f, JumpVideoPlaybackLogic.nextSpeed(0.25f), 0.001f)
        assertNull(JumpVideoPlaybackLogic.computeLoopWindow(emptyList(), uniformFrames(10)))
    }
}

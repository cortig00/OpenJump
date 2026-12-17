package com.openjump.app.ui.angles

import androidx.lifecycle.SavedStateHandle
import com.openjump.app.angles.AngleAnalysisFinalization
import com.openjump.app.angles.AngleClinicalQualifier
import com.openjump.app.angles.AngleEditorDefaults
import com.openjump.app.angles.AngleEditorOutcome
import com.openjump.app.angles.AngleEditorState
import com.openjump.app.angles.AngleFrameAnchor
import com.openjump.app.angles.AngleFrameConfirmation
import com.openjump.app.angles.AngleFrameDraft
import com.openjump.app.angles.AngleFrameId
import com.openjump.app.angles.AngleFrozenImage
import com.openjump.app.angles.AngleId
import com.openjump.app.angles.AnglePoint
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.ui.history.angleHistoryExerciseTitle
import com.openjump.app.video.PersistedVideoGrantStore
import com.openjump.app.video.VideoUriGrantReconciler
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AngleMobilityVideoBridgeTest {

    private class InMemoryGrantStore : PersistedVideoGrantStore {
        private val uris = linkedSetOf<String>()
        override fun persistedReadUris(): Set<String> = uris.toSet()
        override fun takeReadGrant(uri: String) {
            uris += uri
        }
        override fun releaseReadGrant(uri: String) {
            uris -= uri
        }
    }

    private fun newHandoffViewModel(savedStateHandle: SavedStateHandle = SavedStateHandle()): AngleEntryHandoffViewModel {
        val reconciler = VideoUriGrantReconciler(
            grants = InMemoryGrantStore(),
            savedReferences = { emptySet<String>() },
            liveReferences = { emptySet<String>() },
            diagnostic = {},
        )
        return AngleEntryHandoffViewModel(
            grants = reconciler,
            athleteValidator = AngleEntryAthleteValidator { true },
            savedStateHandle = savedStateHandle,
            ioDispatcher = Dispatchers.Unconfined,
            requestReconciliation = {},
        )
    }

    private fun measuredEditor(
        source: String,
        generation: Long,
        anchor: AngleFrameAnchor,
        prefix: String,
        points: List<AnglePoint>,
    ): AngleEditorState {
        var state = AngleEditorState.initial(
            sourceIdentity = source,
            generation = generation,
            defaults = AngleEditorDefaults(namePrefix = prefix, colorArgb = 0xFF1E88E5.toInt()),
        )
        val confirmation = AngleFrameConfirmation(
            frame = anchor,
            generation = generation,
            paused = true,
        )
        for (point in points) {
            state = (state.placePoint(point, confirmation) as AngleEditorOutcome.Applied).state
        }
        return state
    }

    private fun draftItem(
        id: AngleFrameId,
        anchor: AngleFrameAnchor,
        editor: AngleEditorState,
        active: Boolean,
    ): AngleMultiFrameItem = AngleMultiFrameItem(
        frame = AngleFrameDraft(
            id = id,
            anchor = anchor,
            image = AngleFrozenImage(token = "token-${id.value}", anchor = anchor),
            editor = editor,
            revision = 0L,
        ),
        isActive = active,
        capture = AngleDraftCapturePhase.Ready("token-${id.value}"),
        leaseCount = 0,
        retainedBytes = 0L,
    )

    @Test
    fun `extractMobilityVideoAngles devuelve vacio en opening o sin angulos completos`() {
        assertEquals(emptyList<MobilityVideoMeasuredAngle>(), extractMobilityVideoAngles(AngleMultiFrameState.NotOpened))
        assertEquals(emptyList<MobilityVideoMeasuredAngle>(), extractMobilityVideoAngles(AngleMultiFrameState.Opening))

        val source = "video://1"
        val anchor = AngleFrameAnchor(sourceIdentity = source, frameIndex = 10, sourcePtsUs = 100_000L)
        val incomplete = measuredEditor(
            source = source,
            generation = 1L,
            anchor = anchor,
            prefix = "Flexión de cadera",
            points = listOf(AnglePoint(0.2, 0.2), AnglePoint(0.2, 0.7)),
        )
        val session = AngleMultiFrameSessionState(
            sourceIdentity = source,
            generation = 1L,
            sourceFrameCount = 120,
            frames = listOf(draftItem(AngleFrameId(1L), anchor, incomplete, active = true)),
            activeFrameId = AngleFrameId(1L),
            retainedBytes = 0L,
            reservedCaptureBytes = 0L,
            droppedLateResults = 0L,
            isClosed = false,
            finalization = AngleAnalysisFinalization.Blocked(emptyList()),
            version = 1L,
        )
        assertEquals(emptyList<MobilityVideoMeasuredAngle>(), extractMobilityVideoAngles(AngleMultiFrameState.Ready(session)))
    }

    @Test
    fun `extractMobilityVideoAngles extrae angulos medidos por fotograma e ignora borradores vacios`() {
        val source = "video://mobility"
        val anchor1 = AngleFrameAnchor(sourceIdentity = source, frameIndex = 10, sourcePtsUs = 100_000L)
        val anchor2 = AngleFrameAnchor(sourceIdentity = source, frameIndex = 20, sourcePtsUs = 200_000L)
        val anchor3 = AngleFrameAnchor(sourceIdentity = source, frameIndex = 30, sourcePtsUs = 300_000L)

        // 90 deg corner
        val editor1 = measuredEditor(
            source = source,
            generation = 1L,
            anchor = anchor1,
            prefix = "Flexión de cadera",
            points = listOf(AnglePoint(0.2, 0.2), AnglePoint(0.2, 0.7), AnglePoint(0.7, 0.7)),
        )
        // Incomplete 1-point draft
        val editor2 = measuredEditor(
            source = source,
            generation = 1L,
            anchor = anchor2,
            prefix = "Flexión de cadera",
            points = listOf(AnglePoint(0.4, 0.4)),
        )
        // ~45 deg corner
        val editor3 = measuredEditor(
            source = source,
            generation = 1L,
            anchor = anchor3,
            prefix = "Flexión de cadera",
            points = listOf(AnglePoint(0.2, 0.2), AnglePoint(0.2, 0.7), AnglePoint(0.7, 0.2)),
        )

        val session = AngleMultiFrameSessionState(
            sourceIdentity = source,
            generation = 1L,
            sourceFrameCount = 120,
            frames = listOf(
                draftItem(AngleFrameId(1L), anchor1, editor1, active = false),
                draftItem(AngleFrameId(2L), anchor2, editor2, active = false),
                draftItem(AngleFrameId(3L), anchor3, editor3, active = true),
            ),
            activeFrameId = AngleFrameId(3L),
            retainedBytes = 0L,
            reservedCaptureBytes = 0L,
            droppedLateResults = 0L,
            isClosed = false,
            finalization = AngleAnalysisFinalization.Blocked(emptyList()),
            version = 3L,
        )

        val measured = extractMobilityVideoAngles(AngleMultiFrameState.Ready(session))
        assertEquals(2, measured.size)
        assertEquals(AngleFrameId(1L), measured[0].frameId)
        assertEquals(editor1.angles.single().id, measured[0].angleId)
        assertEquals(1, measured[0].frameOrdinal)
        assertEquals(90.0, measured[0].degrees, 0.1)
        assertEquals(AngleFrameId(3L), measured[1].frameId)
        assertEquals(editor3.angles.single().id, measured[1].angleId)
        assertEquals(3, measured[1].frameOrdinal)
        assertEquals(45.0, measured[1].degrees, 0.1)
    }

    @Test
    fun `inferInitialMobilitySideIndices infiere lados desde nombres o usa orden natural`() {
        fun angle(idx: Long, name: String, deg: Double) = MobilityVideoMeasuredAngle(
            frameId = AngleFrameId(idx),
            angleId = AngleId(idx),
            frameOrdinal = idx.toInt(),
            name = name,
            degrees = deg,
        )

        assertEquals(null to null, inferInitialMobilitySideIndices(emptyList()))
        assertEquals(0 to null, inferInitialMobilitySideIndices(listOf(angle(1L, "Flexión de cadera 1", 95.0))))
        assertEquals(null to 0, inferInitialMobilitySideIndices(listOf(angle(1L, "Cadera derecha", 92.0))))
        assertEquals(
            0 to 1,
            inferInitialMobilitySideIndices(listOf(angle(1L, "Ángulo 1", 90.0), angle(2L, "Ángulo 2", 88.0))),
        )
        assertEquals(
            1 to 0,
            inferInitialMobilitySideIndices(listOf(angle(1L, "Flexión Right", 91.0), angle(2L, "Flexión Izq", 94.0))),
        )
        assertEquals(
            2 to 1,
            inferInitialMobilitySideIndices(
                listOf(
                    angle(1L, "Flexión de hombro 1", 150.0),
                    angle(2L, "Hombro Der", 158.0),
                    angle(3L, "Hombro Left", 162.0),
                ),
            ),
        )
    }

    @Test
    fun `applyMobilitySideLabelIfDefault solo etiqueta nombres por defecto y respeta nombres propios`() {
        val template = "Flexión de cadera"
        assertEquals(
            "Flexión de cadera · Izquierda",
            applyMobilitySideLabelIfDefault("Flexión de cadera", template, "Izquierda"),
        )
        assertEquals(
            "Flexión de cadera · Derecha",
            applyMobilitySideLabelIfDefault("Flexión de cadera 2", template, "Derecha"),
        )
        assertEquals(
            "Flexión de cadera · Izquierda",
            applyMobilitySideLabelIfDefault("Ángulo 1", template, "Izquierda"),
        )
        assertEquals(
            "Flexión de cadera · Derecha",
            applyMobilitySideLabelIfDefault("Angle 2", template, "Derecha"),
        )
        assertNull(applyMobilitySideLabelIfDefault("Cadera lesionada", template, "Izquierda"))
        assertNull(applyMobilitySideLabelIfDefault("Flexión de cadera · Derecha", template, "Izquierda"))
    }

    @Test
    fun `summarizeAngleV2ExerciseLabel limpia numeracion y sufijo lateral`() {
        assertEquals(
            "Flexión de cadera",
            summarizeAngleV2ExerciseLabel(listOf("Flexión de cadera 1", "Flexión de cadera 2")),
        )
        assertEquals(
            "Flexión de hombro",
            summarizeAngleV2ExerciseLabel(listOf("Flexión de hombro · Izquierda", "Flexión de hombro · Derecha")),
        )
        assertNull(summarizeAngleV2ExerciseLabel(emptyList()))
        assertNull(summarizeAngleV2ExerciseLabel(listOf("   ", "")))
    }

    @Test
    fun `AngleEntryHandoffViewModel guarda y restaura contexto de ejercicio en SavedStateHandle`() {
        val handle = SavedStateHandle()
        val vm = newHandoffViewModel(handle)
        assertEquals(AngleEntryExerciseContext(AnglePlacementTemplate.FREE, null), vm.currentExerciseContext())

        val cases = listOf(
            AngleEntryExerciseContext(AnglePlacementTemplate.ANKLE_DORSIFLEXION, MobilityTest.ANKLE_LUNGE),
            AngleEntryExerciseContext(AnglePlacementTemplate.HIP_FLEXION, MobilityTest.HIP_FLEXION),
            AngleEntryExerciseContext(AnglePlacementTemplate.SHOULDER_FLEXION, MobilityTest.SHOULDER_FLEXION),
            AngleEntryExerciseContext(AnglePlacementTemplate.KNEE_AKE_90_90, MobilityTest.KNEE_AKE_90_90),
            AngleEntryExerciseContext(AnglePlacementTemplate.FREE, null),
        )
        for (test in MobilityTest.entries) {
            assertTrue("${test.name} must map to a guided template", anglePlacementTemplateForMobility(test).guided)
        }
        for (expected in cases) {
            vm.setExerciseContext(expected.template, expected.mobilityTest)
            assertEquals(expected, vm.currentExerciseContext())
            val restored = newHandoffViewModel(handle)
            assertEquals(expected, restored.currentExerciseContext())
        }
    }

    @Test
    fun `angleV2MatchesTemplateTitle filtra por titulo exacto o prefijado`() {
        assertTrue(angleV2MatchesTemplateTitle(listOf("Flexión de cadera"), "Flexión de cadera"))
        assertTrue(angleV2MatchesTemplateTitle(listOf("Ángulo 1", "Flexión de hombro 2"), "Flexión de hombro"))
        assertTrue(angleV2MatchesTemplateTitle(listOf("  flexión de tobillo 1 "), "Flexión de tobillo"))

        assertFalse(angleV2MatchesTemplateTitle(listOf("Ángulo 1"), "Flexión de cadera"))
        assertFalse(angleV2MatchesTemplateTitle(listOf("Flexión de hombro 1"), "Flexión de cadera"))
        assertFalse(angleV2MatchesTemplateTitle(emptyList(), "Flexión de cadera"))
        assertFalse(angleV2MatchesTemplateTitle(listOf("Ángulo 1"), ""))
    }

    @Test
    fun `angleHistoryExerciseTitle extrae ejercicio o devuelve null si es generico`() {
        assertEquals(
            "Flexión de cadera",
            angleHistoryExerciseTitle("Flexión de cadera · Izquierda", "Ángulo"),
        )
        assertEquals(
            "Flexión de hombro",
            angleHistoryExerciseTitle("Flexión de hombro 2", "Ángulo"),
        )
        assertEquals(
            "Sentadilla profunda",
            angleHistoryExerciseTitle("Sentadilla profunda", "Ángulo"),
        )
        assertNull(angleHistoryExerciseTitle("Ángulo 1", "Ángulo"))
        assertNull(angleHistoryExerciseTitle("Angle 2", "Ángulo"))
        assertNull(angleHistoryExerciseTitle("Winkel 1", "Winkel"))
        assertNull(angleHistoryExerciseTitle(null, "Ángulo"))
    }

    @Test
    fun `extractMobilityVideoAngles aplica conversion clinica por protocolo sin invertir los grados`() {
        val source = "video://clinical-bridge"
        val anchor1 = AngleFrameAnchor(sourceIdentity = source, frameIndex = 10, sourcePtsUs = 100_000L)

        fun sessionForPoints(points: List<AnglePoint>): AngleMultiFrameSessionState {
            val editor = measuredEditor(
                source = source,
                generation = 1L,
                anchor = anchor1,
                prefix = "Test",
                points = points,
            )
            return AngleMultiFrameSessionState(
                sourceIdentity = source,
                generation = 1L,
                sourceFrameCount = 120,
                frames = listOf(draftItem(AngleFrameId(1L), anchor1, editor, active = true)),
                activeFrameId = AngleFrameId(1L),
                retainedBytes = 0L,
                reservedCaptureBytes = 0L,
                droppedLateResults = 0L,
                isClosed = false,
                finalization = AngleAnalysisFinalization.Blocked(emptyList()),
                version = 1L,
            )
        }

        // 48° interior -> 132° knee flexion
        val rad48 = Math.toRadians(48.0)
        val flexPoints = listOf(
            AnglePoint(200.0 + 100.0, 200.0),
            AnglePoint(200.0, 200.0),
            AnglePoint(200.0 + 100.0 * kotlin.math.cos(rad48), 200.0 - 100.0 * kotlin.math.sin(rad48)),
        )
        val kneeFlex = extractMobilityVideoAngles(AngleMultiFrameState.Ready(sessionForPoints(flexPoints)), MobilityTest.KNEE_FLEXION).single()
        assertEquals(132.0, kneeFlex.degrees, 0.2)
        assertEquals(132.0, kneeFlex.displayDegrees, 0.2)

        val hipFlex = extractMobilityVideoAngles(AngleMultiFrameState.Ready(sessionForPoints(flexPoints)), MobilityTest.HIP_FLEXION).single()
        assertEquals(132.0, hipFlex.degrees, 0.2)

        // 136° interior -> 46° ankle plantarflexion & hip abduction
        val rad136 = Math.toRadians(136.0)
        val over90Points = listOf(
            AnglePoint(300.0, 200.0),
            AnglePoint(200.0, 200.0),
            AnglePoint(200.0 + 100.0 * kotlin.math.cos(rad136), 200.0 - 100.0 * kotlin.math.sin(rad136)),
        )
        val pf = extractMobilityVideoAngles(AngleMultiFrameState.Ready(sessionForPoints(over90Points)), MobilityTest.ANKLE_PLANTARFLEXION).single()
        assertEquals(46.0, pf.degrees, 0.2)
        val abd = extractMobilityVideoAngles(AngleMultiFrameState.Ready(sessionForPoints(over90Points)), MobilityTest.HIP_ABDUCTION).single()
        assertEquals(46.0, abd.degrees, 0.2)

        // Hyperextended knee -> negative displayDegrees, 0.0 saved to mobility
        val hyperKnee = extractMobilityVideoAngles(
            AngleMultiFrameState.Ready(sessionForPoints(listOf(AnglePoint(100.0, 200.0), AnglePoint(200.0, 215.0), AnglePoint(300.0, 200.0)))),
            MobilityTest.KNEE_EXTENSION,
        ).single()
        assertEquals(AngleClinicalQualifier.HYPEREXTENSION, hyperKnee.qualifier)
        assertTrue(hyperKnee.displayDegrees < -10.0)
        assertEquals(0.0, hyperKnee.degrees, 1e-6)

        // Thomas below bench -> negative displayDegrees, 0.0 saved to mobility
        val thomasBelow = extractMobilityVideoAngles(
            AngleMultiFrameState.Ready(sessionForPoints(listOf(AnglePoint(400.0, 200.0), AnglePoint(200.0, 200.0), AnglePoint(300.0, 217.633)))),
            MobilityTest.MODIFIED_THOMAS,
        ).single()
        assertEquals(AngleClinicalQualifier.BELOW_HORIZONTAL, thomasBelow.qualifier)
        assertEquals(-10.0, thomasBelow.displayDegrees, 0.2)
        assertEquals(0.0, thomasBelow.degrees, 1e-6)
    }

    @Test
    fun `resolveMobilitySideLabelRename corrige lado invertido automatico sin pisar nombres personalizados`() {
        assertEquals(
            "Flexión de rodilla · Derecha",
            resolveMobilitySideLabelRename(
                currentName = "Flexión de rodilla",
                templateTitle = "Flexión de rodilla",
                sideLabel = "Derecha",
                otherSideLabel = "Izquierda",
            ),
        )
        assertEquals(
            "Flexión de rodilla · Derecha",
            resolveMobilitySideLabelRename(
                currentName = "Flexión de rodilla · Izquierda",
                templateTitle = "Flexión de rodilla",
                sideLabel = "Derecha",
                otherSideLabel = "Izquierda",
            ),
        )
        assertNull(
            resolveMobilitySideLabelRename(
                currentName = "Mi nota clínica",
                templateTitle = "Flexión de rodilla",
                sideLabel = "Derecha",
                otherSideLabel = "Izquierda",
            ),
        )
    }
}

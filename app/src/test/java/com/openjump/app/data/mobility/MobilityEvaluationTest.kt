package com.openjump.app.data.mobility

import java.util.Locale
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contrato del dominio de movilidad (MVP): escalas, validación, evaluación previa y lectura del
 * campo de texto. Sin Android, sin disco y sin Compose.
 *
 * Los números de estas pruebas son valores causales de ejemplo, no baremos: aquí no se comprueba
 * ninguna norma, ni percentiles, ni ángulos derivados de vídeo.
 */
class MobilityEvaluationTest {

    private val owner = MobilityOwner(athleteId = 7L, athleteCreatedAt = 1_700_000_000_000L)

    private fun canonicalId(seed: String): String = UUID.nameUUIDFromBytes(seed.toByteArray()).toString()

    private fun evaluation(
        seed: String = "current",
        createdAt: Long = 2_000L,
        readings: List<MobilityReading> = listOf(
            MobilityReading(MobilityTest.ANKLE_LUNGE, left = 12.5, right = 11.0),
            MobilityReading(MobilityTest.HIP_FLEXION, left = 95.0, right = null),
        ),
        notes: String = "",
        protocolVersion: Int = MOBILITY_PROTOCOL_VERSION,
        owner: MobilityOwner = this.owner,
    ): MobilityEvaluation = MobilityEvaluation(
        id = canonicalId(seed),
        owner = owner,
        createdAt = createdAt,
        readings = readings,
        notes = notes,
        protocolVersion = protocolVersion,
    )

    // --- Escalas declaradas -------------------------------------------------------------------

    @Test
    fun `ankle lunge scale is zero to fifty centimetres`() {
        assertEquals(50.0, MobilityTest.ANKLE_LUNGE.maxValue, 0.0)
        assertTrue(MobilityTest.ANKLE_LUNGE.accepts(0.0))
        assertTrue(MobilityTest.ANKLE_LUNGE.accepts(12.5))
        assertTrue(MobilityTest.ANKLE_LUNGE.accepts(50.0))
        assertTrue(!MobilityTest.ANKLE_LUNGE.accepts(50.1))
        assertTrue(!MobilityTest.ANKLE_LUNGE.accepts(-0.1))
        assertTrue(!MobilityTest.ANKLE_LUNGE.accepts(Double.NaN))
        assertTrue(!MobilityTest.ANKLE_LUNGE.accepts(Double.POSITIVE_INFINITY))
        assertTrue(!MobilityTest.ANKLE_LUNGE.accepts(Double.NEGATIVE_INFINITY))
    }

    @Test
    fun `goniometry scales are zero to one hundred eighty degrees`() {
        val angular = MobilityTest.entries.filter { it.isAngular }
        assertEquals(16, angular.size)
        assertTrue(!MobilityTest.ANKLE_LUNGE.isAngular)
        assertEquals(
            listOf(MobilityTest.ANKLE_LUNGE, MobilityTest.HIP_FLEXION, MobilityTest.SHOULDER_FLEXION),
            DEFAULT_MOBILITY_ROUTINE,
        )
        assertEquals(
            mapOf(
                MobilityRegion.ANKLE to 2,
                MobilityRegion.KNEE to 4,
                MobilityRegion.HIP to 5,
                MobilityRegion.SHOULDER to 4,
                MobilityRegion.ELBOW to 2,
            ),
            MobilityRegion.entries.associateWith { it.tests().size },
        )
        assertEquals(MobilityTest.entries.toSet(), MobilityRegion.entries.flatMap { it.tests() }.toSet())
        for (test in angular) {
            assertEquals(test.name, 180.0, test.maxValue, 0.0)
            assertTrue(test.accepts(0.0))
            assertTrue(test.accepts(180.0))
            assertTrue(!test.accepts(180.5))
            assertTrue(!test.accepts(-1.0))
            assertTrue(!test.accepts(Double.NaN))
        }
    }

    // --- Validación de la evaluación ----------------------------------------------------------

    @Test
    fun `valid evaluation is returned unchanged and keeps routine order`() {
        val readings = listOf(
            MobilityReading(MobilityTest.SHOULDER_FLEXION, left = 165.0, right = 160.0),
            MobilityReading(MobilityTest.ANKLE_LUNGE, left = 9.0, right = 8.5),
            MobilityReading(MobilityTest.HIP_FLEXION, left = 120.0, right = 118.0),
        )
        val evaluation = evaluation(readings = readings)
        val validated = evaluation.validate()
        assertSame(evaluation, validated)
        assertEquals(readings, validated.readings)
    }

    @Test
    fun `explicit zero is a measurement and differs from a missing side`() {
        val evaluation = evaluation(
            readings = listOf(
                MobilityReading(MobilityTest.SHOULDER_FLEXION, left = 0.0, right = null),
                MobilityReading(MobilityTest.HIP_FLEXION, left = null, right = 0.0),
            ),
        )
        val validated = evaluation.validate()
        assertEquals(0.0, validated.readings[0].left!!, 0.0)
        assertNull(validated.readings[0].right)
        assertNull(validated.readings[1].left)
        assertEquals(0.0, validated.readings[1].right!!, 0.0)
    }

    @Test
    fun `a plan row without measurements is allowed beside a measured row`() {
        val evaluation = evaluation(
            readings = listOf(
                MobilityReading(MobilityTest.ANKLE_LUNGE),
                MobilityReading(MobilityTest.HIP_FLEXION, left = 95.0),
            ),
        )
        evaluation.validate()
    }

    @Test
    fun `an evaluation without any measured side is rejected`() {
        val evaluation = evaluation(
            readings = listOf(
                MobilityReading(MobilityTest.ANKLE_LUNGE),
                MobilityReading(MobilityTest.HIP_FLEXION, left = null, right = null),
            ),
        )
        assertThrows(IllegalArgumentException::class.java) { evaluation.validate() }
        assertThrows(IllegalArgumentException::class.java) {
            evaluation(readings = emptyList()).validate()
        }
    }

    @Test
    fun `a duplicated test row is rejected`() {
        val evaluation = evaluation(
            readings = listOf(
                MobilityReading(MobilityTest.ANKLE_LUNGE, left = 10.0),
                MobilityReading(MobilityTest.ANKLE_LUNGE, right = 10.0),
            ),
        )
        assertThrows(IllegalArgumentException::class.java) { evaluation.validate() }
    }

    @Test
    fun `values outside the scale of the test are rejected on both sides`() {
        val tooFar = evaluation(
            readings = listOf(MobilityReading(MobilityTest.ANKLE_LUNGE, left = 50.5)),
        )
        assertThrows(IllegalArgumentException::class.java) { tooFar.validate() }
        val tooMuchRange = evaluation(
            readings = listOf(MobilityReading(MobilityTest.SHOULDER_FLEXION, right = 181.0)),
        )
        assertThrows(IllegalArgumentException::class.java) { tooMuchRange.validate() }
        val negative = evaluation(
            readings = listOf(MobilityReading(MobilityTest.HIP_FLEXION, left = -1.0)),
        )
        assertThrows(IllegalArgumentException::class.java) { negative.validate() }
        val notFinite = evaluation(
            readings = listOf(MobilityReading(MobilityTest.HIP_FLEXION, left = Double.NaN)),
        )
        assertThrows(IllegalArgumentException::class.java) { notFinite.validate() }
    }

    @Test
    fun `the id must be a canonical stable uuid`() {
        val uppercase = canonicalId("current").uppercase(Locale.US)
        assertThrows(IllegalArgumentException::class.java) {
            evaluation(seed = "x").copy(id = uppercase).validate()
        }
        assertThrows(IllegalArgumentException::class.java) {
            evaluation(seed = "x").copy(id = "not-a-uuid").validate()
        }
        assertThrows(IllegalArgumentException::class.java) {
            evaluation(seed = "x").copy(id = "").validate()
        }
        assertEquals(canonicalId("current"), evaluation(seed = "current").validate().id)
    }

    @Test
    fun `owner pair and timestamps must be positive`() {
        assertThrows(IllegalArgumentException::class.java) {
            evaluation().copy(owner = MobilityOwner(athleteId = 0L, athleteCreatedAt = 1L)).validate()
        }
        assertThrows(IllegalArgumentException::class.java) {
            evaluation().copy(owner = MobilityOwner(athleteId = -3L, athleteCreatedAt = 1L)).validate()
        }
        assertThrows(IllegalArgumentException::class.java) {
            evaluation().copy(owner = MobilityOwner(athleteId = 1L, athleteCreatedAt = 0L)).validate()
        }
        assertThrows(IllegalArgumentException::class.java) {
            evaluation().copy(createdAt = 0L).validate()
        }
    }

    @Test
    fun `notes are bounded to the documented maximum`() {
        evaluation(notes = "x".repeat(MAX_MOBILITY_NOTES)).validate()
        assertThrows(IllegalArgumentException::class.java) {
            evaluation(notes = "x".repeat(MAX_MOBILITY_NOTES + 1)).validate()
        }
    }

    @Test
    fun `only the current protocol version is accepted`() {
        assertEquals(1, MOBILITY_PROTOCOL_VERSION)
        assertEquals(1, evaluation().protocolVersion)
        evaluation().validate()
        assertThrows(IllegalArgumentException::class.java) {
            evaluation(protocolVersion = MOBILITY_PROTOCOL_VERSION + 1).validate()
        }
    }

    // --- Evaluación anterior ------------------------------------------------------------------

    @Test
    fun `previous is the newest strictly earlier evaluation of the same routine`() {
        val current = evaluation(seed = "current", createdAt = 2_000L)
        val older = evaluation(seed = "older", createdAt = 1_000L)
        val newestEarlier = evaluation(seed = "newest-earlier", createdAt = 1_500L)
        val later = evaluation(seed = "later", createdAt = 2_500L)
        val sameInstant = evaluation(seed = "same-instant", createdAt = 2_000L)

        val previous = previousMobilityEvaluation(
            current,
            listOf(older, later, newestEarlier, sameInstant),
        )
        assertEquals(newestEarlier.id, previous?.id)
        assertEquals(1_500L, previous?.createdAt)
    }

    @Test
    fun `previous requires the exact owner pair`() {
        val current = evaluation(seed = "current", createdAt = 2_000L)
        val otherAthlete = evaluation(seed = "other-athlete", createdAt = 1_900L)
            .copy(owner = MobilityOwner(athleteId = 8L, athleteCreatedAt = owner.athleteCreatedAt))
        val sameIdNewerProfile = evaluation(seed = "same-id-newer-profile", createdAt = 1_800L)
            .copy(owner = MobilityOwner(athleteId = owner.athleteId, athleteCreatedAt = 1L))
        val own = evaluation(seed = "own", createdAt = 1_700L)

        val previous = previousMobilityEvaluation(current, listOf(otherAthlete, sameIdNewerProfile, own))
        assertEquals(own.id, previous?.id)
    }

    @Test
    fun `previous requires the same protocol version and the same selected tests`() {
        val current = evaluation(seed = "current", createdAt = 2_000L)
        val otherProtocol = evaluation(seed = "other-protocol", createdAt = 1_900L)
            .copy(protocolVersion = MOBILITY_PROTOCOL_VERSION - 1)
        val otherRoutine = evaluation(
            seed = "other-routine",
            createdAt = 1_800L,
            readings = listOf(
                MobilityReading(MobilityTest.ANKLE_LUNGE, left = 10.0),
                MobilityReading(MobilityTest.SHOULDER_FLEXION, left = 150.0),
            ),
        )
        val comparable = evaluation(seed = "comparable", createdAt = 1_700L)

        val previous = previousMobilityEvaluation(current, listOf(otherProtocol, otherRoutine, comparable))
        assertEquals(comparable.id, previous?.id)
    }

    @Test
    fun `previous compares test selection without imputing a missing side`() {
        val current = evaluation(
            seed = "current",
            createdAt = 2_000L,
            readings = listOf(MobilityReading(MobilityTest.ANKLE_LUNGE, left = 12.0)),
        )
        val onlyRightSide = evaluation(
            seed = "only-right",
            createdAt = 1_500L,
            readings = listOf(MobilityReading(MobilityTest.ANKLE_LUNGE, right = 9.0)),
        )
        val previous = previousMobilityEvaluation(current, listOf(onlyRightSide))
        assertEquals(onlyRightSide.id, previous?.id)
        assertNull(previous?.readings?.single()?.left)
        assertEquals(9.0, previous?.readings?.single()?.right!!, 0.0)
    }

    @Test
    fun `previous is deterministic on ties and independent of history order`() {
        val current = evaluation(seed = "current", createdAt = 2_000L)
        val tieA = evaluation(seed = "tie-a", createdAt = 1_000L)
        val tieB = evaluation(seed = "tie-b", createdAt = 1_000L)

        val firstOrder = previousMobilityEvaluation(current, listOf(tieA, tieB))
        val secondOrder = previousMobilityEvaluation(current, listOf(tieB, tieA))
        assertNotNull(firstOrder)
        assertEquals(firstOrder?.id, secondOrder?.id)
        assertEquals(maxOf(tieA.id, tieB.id), firstOrder?.id)
    }

    @Test
    fun `previous returns null without a comparable earlier evaluation`() {
        val current = evaluation(seed = "current", createdAt = 2_000L)
        assertNull(previousMobilityEvaluation(current, emptyList()))
        assertNull(previousMobilityEvaluation(current, listOf(current)))
        assertNull(
            previousMobilityEvaluation(current, listOf(evaluation(seed = "later", createdAt = 2_001L))),
        )
    }

    // --- Lectura del campo de texto -----------------------------------------------------------

    @Test
    fun `decimal input is parsed with the locale separator only`() {
        assertEquals(12.5, parseMobilityInput("12.5", MobilityTest.SHOULDER_FLEXION, Locale.US)!!, 0.0)
        assertEquals(12.5, parseMobilityInput("12,5", MobilityTest.SHOULDER_FLEXION, Locale.GERMANY)!!, 0.0)
        assertNull(parseMobilityInput("12,5", MobilityTest.SHOULDER_FLEXION, Locale.US))
        assertNull(parseMobilityInput("12.5", MobilityTest.SHOULDER_FLEXION, Locale.GERMANY))
        assertNull(parseMobilityInput("1.234,5", MobilityTest.SHOULDER_FLEXION, Locale.GERMANY))
        assertNull(parseMobilityInput("1,234.5", MobilityTest.SHOULDER_FLEXION, Locale.US))
        assertEquals(7.0, parseMobilityInput(" 7 ", MobilityTest.ANKLE_LUNGE, Locale.US)!!, 0.0)
    }

    @Test
    fun `input must be a complete plain decimal`() {
        for (text in listOf("", "   ", "1e2", "NaN", "Infinity", "-3", "+3", "12.", ".5", "12..5", "abc", "12 cm", "٣")) {
            assertNull(text, parseMobilityInput(text, MobilityTest.ANKLE_LUNGE, Locale.US))
        }
    }

    @Test
    fun `input is validated against the scale of the test`() {
        assertEquals(50.0, parseMobilityInput("50", MobilityTest.ANKLE_LUNGE, Locale.US)!!, 0.0)
        assertNull(parseMobilityInput("50.1", MobilityTest.ANKLE_LUNGE, Locale.US))
        assertEquals(180.0, parseMobilityInput("180", MobilityTest.SHOULDER_FLEXION, Locale.US)!!, 0.0)
        assertNull(parseMobilityInput("180.5", MobilityTest.SHOULDER_FLEXION, Locale.US))
        assertEquals(0.5, parseMobilityInput("0.5", MobilityTest.HIP_FLEXION, Locale.US)!!, 0.0)
    }

    @Test
    fun `zero parses as a measurement and never as missing`() {
        val zero = parseMobilityInput("0", MobilityTest.ANKLE_LUNGE, Locale.US)
        assertNotNull(zero)
        assertEquals(0.0, zero!!, 0.0)
        assertNull(parseMobilityInput("", MobilityTest.ANKLE_LUNGE, Locale.US))
    }
}

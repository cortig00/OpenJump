package com.openjump.app.ui.mobility

import com.openjump.app.data.mobility.MobilityEvaluation
import com.openjump.app.data.mobility.MobilityOwner
import com.openjump.app.data.mobility.MobilityReading
import com.openjump.app.data.mobility.MobilityTest
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regresión de los helpers puros de la pantalla de movilidad: interpretación estricta del texto
 * escrito, ausencia frente a cero, rutina no vacía y comparación sin umbrales. Sin Android.
 */
class MobilityUiStateTest {

    private val us = Locale.US
    private val germany = Locale.GERMANY
    private val owner = MobilityOwner(athleteId = 7L, athleteCreatedAt = 1_700_000_000_000L)

    private fun inputs(vararg entries: Pair<MobilityTest, Pair<String, String>>):
        Map<MobilityTest, Pair<String, String>> = entries.toMap()

    @Test
    fun `blank text is not measured and never becomes zero`() {
        assertEquals(MobilityFieldState.Blank, mobilityFieldState("", MobilityTest.ANKLE_LUNGE, us))
        assertEquals(MobilityFieldState.Blank, mobilityFieldState("   ", MobilityTest.HIP_FLEXION, us))
        // Zero is a real measurement and must stay distinguishable from an absent side.
        assertEquals(MobilityFieldState.Valid(0.0), mobilityFieldState("0", MobilityTest.ANKLE_LUNGE, us))
    }

    @Test
    fun `strict locale parsing rejects malformed or out of range text`() {
        assertEquals(MobilityFieldState.Valid(12.5), mobilityFieldState("12.5", MobilityTest.ANKLE_LUNGE, us))
        assertEquals(MobilityFieldState.Valid(12.5), mobilityFieldState("12,5", MobilityTest.ANKLE_LUNGE, germany))
        assertEquals(MobilityFieldState.Invalid, mobilityFieldState("12,5", MobilityTest.ANKLE_LUNGE, us))
        assertEquals(MobilityFieldState.Invalid, mobilityFieldState("51", MobilityTest.ANKLE_LUNGE, us))
        assertEquals(MobilityFieldState.Invalid, mobilityFieldState("181", MobilityTest.HIP_FLEXION, us))
        assertEquals(MobilityFieldState.Invalid, mobilityFieldState("1e2", MobilityTest.HIP_FLEXION, us))
        assertEquals(MobilityFieldState.Invalid, mobilityFieldState("-3", MobilityTest.HIP_FLEXION, us))
    }

    @Test
    fun `invalid fields are reported per included test and side`() {
        val values = inputs(
            MobilityTest.ANKLE_LUNGE to ("" to "12"),
            MobilityTest.HIP_FLEXION to ("abc" to ""),
            MobilityTest.SHOULDER_FLEXION to ("10" to "200"),
        )
        val included = MobilityTest.entries.toSet()
        assertEquals(
            listOf(MobilityTest.HIP_FLEXION to MobilitySide.LEFT, MobilityTest.SHOULDER_FLEXION to MobilitySide.RIGHT),
            mobilityInvalidFields(included, values, us),
        )
        // An excluded test cannot block the form even if its field still has text.
        assertEquals(
            listOf(MobilityTest.HIP_FLEXION to MobilitySide.LEFT),
            mobilityInvalidFields(setOf(MobilityTest.HIP_FLEXION), values, us),
        )
    }

    @Test
    fun `readings keep protocol order and leave unmeasured sides null`() {
        val values = inputs(
            MobilityTest.SHOULDER_FLEXION to ("150" to ""),
            MobilityTest.ANKLE_LUNGE to ("10" to "11,5"),
        )
        val readings = mobilityReadings(MobilityTest.entries.toSet(), values, us)
        assertEquals(
            MobilityTest.entries,
            readings.map { it.test },
        )
        val byTest = readings.associateBy { it.test }
        assertEquals(10.0, byTest.getValue(MobilityTest.ANKLE_LUNGE).left)
        assertEquals(null, byTest.getValue(MobilityTest.ANKLE_LUNGE).right)
        assertEquals(null, byTest.getValue(MobilityTest.HIP_FLEXION).left)
        assertEquals(null, byTest.getValue(MobilityTest.HIP_FLEXION).right)
        assertEquals(150.0, byTest.getValue(MobilityTest.SHOULDER_FLEXION).left)
        assertTrue(mobilityHasMeasurement(readings))
    }

    @Test
    fun `save needs a routine, no invalid text and at least one measured side`() {
        val allBlank = inputs(
            MobilityTest.ANKLE_LUNGE to ("" to ""),
            MobilityTest.HIP_FLEXION to ("" to ""),
            MobilityTest.SHOULDER_FLEXION to ("" to ""),
        )
        assertFalse(mobilityCanSave(MobilityTest.entries.toSet(), allBlank, us))
        assertFalse(mobilityCanSave(emptySet(), allBlank, us))

        val oneSide = allBlank + (MobilityTest.HIP_FLEXION to ("0" to ""))
        assertTrue(mobilityCanSave(MobilityTest.entries.toSet(), oneSide, us))

        val invalid = allBlank + (MobilityTest.ANKLE_LUNGE to ("x" to "10"))
        assertFalse(mobilityCanSave(MobilityTest.entries.toSet(), invalid, us))

        // Only the included tests count: a measurement in an excluded test cannot enable save.
        assertFalse(mobilityCanSave(setOf(MobilityTest.SHOULDER_FLEXION), oneSide, us))
        assertTrue(mobilityCanSave(setOf(MobilityTest.HIP_FLEXION), oneSide, us))
    }

    @Test
    fun `every test displays a fixed number of decimals`() {
        assertEquals(1, mobilityDisplayDecimals(MobilityTest.ANKLE_LUNGE))
        MobilityTest.entries.filter { it.isAngular }.forEach { test ->
            assertEquals(test.name, 0, mobilityDisplayDecimals(test))
        }
    }

    @Test
    fun `values always show exactly the displayed decimals with the locale separator`() {
        val spain = Locale.forLanguageTag("es-ES")
        // English dot and Spanish comma, same number, same single decimal.
        assertEquals("12.5", formatMobilityValue(12.5, us, 1))
        assertEquals("12,5", formatMobilityValue(12.5, spain, 1))
        assertEquals("12,5", formatMobilityValue(12.5, germany, 1))
        // The ankle test displays one decimal even when the value is whole: 8 is shown as 8.0, so a
        // comparison can never show "8 cm" next to "8.0 cm"/"7.5 cm".
        assertEquals("8.0", formatMobilityValue(8.0, us, 1))
        assertEquals("7.5", formatMobilityValue(7.5, us, 1))
        // Goniometry is read in whole degrees.
        assertEquals("8", formatMobilityValue(8.0, us, 0))
        assertEquals("12", formatMobilityValue(12.4, us, 0))
        // Rounding is HALF_UP and never pads or truncates a different number of digits.
        assertEquals("12.4", formatMobilityValue(12.35, us, 1))
        assertEquals("12.3", formatMobilityValue(12.25, us, 1))
        assertEquals("0.0", formatMobilityValue(0.0, us, 1))
        assertEquals("0", formatMobilityValue(0.0, us, 0))
        // No thousands grouping.
        assertEquals("1234.5", formatMobilityValue(1234.5, us, 1))
    }

    @Test
    fun `difference sign is decided after rounding to the displayed decimals`() {
        assertEquals("+0.5", formatMobilityDifference(8.0, 7.5, us, 1))
        assertEquals("+0,5", formatMobilityDifference(8.0, 7.5, Locale.forLanguageTag("es-ES"), 1))
        assertEquals("-5", formatMobilityDifference(8.0, 13.0, us, 0))
        assertEquals("+3", formatMobilityDifference(13.0, 10.0, us, 0))
        // Zero keeps the precision of the test: "0.0" for the tape measure, "0" for goniometry.
        assertEquals("0.0", formatMobilityDifference(8.0, 8.0, us, 1))
        assertEquals("0", formatMobilityDifference(8.0, 8.0, us, 0))
        // A delta below the displayed precision rounds to zero and is shown without a sign.
        assertEquals("0.0", formatMobilityDifference(8.04, 8.0, us, 1))
        assertEquals("0", formatMobilityDifference(8.4, 8.0, us, 0))
        assertEquals("0.0", formatMobilityDifference(7.96, 8.0, us, 1))
        // The rounded delta decides the sign, not the raw subtraction.
        assertEquals("+0.1", formatMobilityDifference(8.06, 8.0, us, 1))
    }

    @Test
    fun `unit suffix keeps a space for centimetres and none for degrees`() {
        // La unidad llega ya traducida por la UI; lo único que decide este helper es el separador.
        assertEquals(" cm", mobilityUnitSuffix(MobilityTest.ANKLE_LUNGE, "cm"))
        assertEquals("°", mobilityUnitSuffix(MobilityTest.HIP_FLEXION, "°"))
        assertEquals("°", mobilityUnitSuffix(MobilityTest.SHOULDER_FLEXION, "°"))
    }

    @Test
    fun `displayed value plus suffix is 8 point 0 cm and 90 degrees without a space`() {
        fun shown(test: MobilityTest, value: Double, locale: Locale, unit: String): String =
            formatMobilityValue(value, locale, mobilityDisplayDecimals(test)) +
                mobilityUnitSuffix(test, unit)

        // La cinta métrica conserva la décima y el espacio: 8 se muestra 8.0 cm.
        assertEquals("8.0 cm", shown(MobilityTest.ANKLE_LUNGE, 8.0, us, "cm"))
        assertEquals("7.5 cm", shown(MobilityTest.ANKLE_LUNGE, 7.5, us, "cm"))
        // Las goniometrías van en grados enteros pegados al número, sin espacio intermedio.
        assertEquals("90°", shown(MobilityTest.HIP_FLEXION, 90.0, us, "°"))
        assertEquals("120°", shown(MobilityTest.SHOULDER_FLEXION, 120.0, us, "°"))
        // El separador decimal sigue siendo el del locale: sólo el espacio delante de la unidad cambia.
        assertEquals("8,0 cm", shown(MobilityTest.ANKLE_LUNGE, 8.0, germany, "cm"))
        assertEquals("90°", shown(MobilityTest.HIP_FLEXION, 90.0, Locale.forLanguageTag("es-ES"), "°"))
        // Formato de la comparación: los catálogos concatenan `%1$s%2$s`, sin espacio propio.
        fun compared(
            test: MobilityTest,
            current: Double,
            previous: Double,
            unit: String,
            prefix: String,
            date: String,
        ): String = prefix +
            formatMobilityValue(previous, us, mobilityDisplayDecimals(test)) +
            mobilityUnitSuffix(test, unit) + " ($date)" + " - " +
            formatMobilityDifference(current, previous, us, mobilityDisplayDecimals(test)) +
            mobilityUnitSuffix(test, unit)
        assertEquals(
            "Previous: 90° (Jul 1, 2025) - +3°",
            compared(
                test = MobilityTest.HIP_FLEXION,
                current = 93.0,
                previous = 90.0,
                unit = "°",
                prefix = "Previous: ",
                date = "Jul 1, 2025",
            ),
        )
        assertEquals(
            "Previous: 8.0 cm (Jul 1, 2025) - +0.5 cm",
            compared(
                test = MobilityTest.ANKLE_LUNGE,
                current = 8.5,
                previous = 8.0,
                unit = "cm",
                prefix = "Previous: ",
                date = "Jul 1, 2025",
            ),
        )
    }

    @Test
    fun `negative zero is never rendered`() {
        assertEquals("0.0", formatMobilityValue(-0.0, us, 1))
        assertEquals("0", formatMobilityValue(-0.0, us, 0))
        assertEquals("0,0", formatMobilityValue(-0.0, Locale.forLanguageTag("es-ES"), 1))
        assertEquals("0.0", formatMobilityValue(-0.04, us, 1))
        assertEquals("0", formatMobilityValue(-0.4, us, 0))
        assertEquals("0.0", formatMobilityDifference(7.5, 7.5, us, 1))
        assertEquals("0", formatMobilityDifference(10.0, 10.0, us, 0))
    }

    @Test
    fun `history is latest first and ties break by id`() {
        fun evaluation(id: String, createdAt: Long) = MobilityEvaluation(
            id = id,
            owner = owner,
            createdAt = createdAt,
            readings = listOf(com.openjump.app.data.mobility.MobilityReading(MobilityTest.ANKLE_LUNGE, 10.0, null)),
        )
        val older = evaluation("00000000-0000-4000-8000-000000000001", 1_000L)
        val newerA = evaluation("00000000-0000-4000-8000-000000000003", 2_000L)
        val newerB = evaluation("00000000-0000-4000-8000-000000000002", 2_000L)
        assertEquals(listOf(newerB, newerA, older), sortMobilityHistory(listOf(older, newerA, newerB)))
    }

    // --- Pasos del borrador -------------------------------------------------------------------

    private val threeTests = listOf(
        MobilityTest.ANKLE_LUNGE,
        MobilityTest.HIP_FLEXION,
        MobilityTest.SHOULDER_FLEXION,
    )

    @Test
    fun `draft pages are setup, one page per test and a final summary`() {
        assertEquals(5, mobilityPageCount(3))
        assertEquals(4, mobilitySummaryPage(3))
        assertEquals(2, mobilityPageCount(0))
        assertEquals(1, mobilitySummaryPage(0))
        assertEquals(null, mobilityPageTest(threeTests, MOBILITY_SETUP_PAGE))
        assertEquals(MobilityTest.ANKLE_LUNGE, mobilityPageTest(threeTests, 1))
        assertEquals(MobilityTest.SHOULDER_FLEXION, mobilityPageTest(threeTests, 3))
        assertEquals(null, mobilityPageTest(threeTests, 4))
        assertEquals(null, mobilityPageTest(threeTests, 9))
        assertEquals(2, mobilityStepNumber(threeTests, 2))
        assertEquals(null, mobilityStepNumber(threeTests, 4))
    }

    @Test
    fun `only the current step is validated and an explicit omission overrides its text`() {
        val values = inputs(
            MobilityTest.ANKLE_LUNGE to ("abc" to "10"),
            MobilityTest.HIP_FLEXION to ("12" to "13"),
            MobilityTest.SHOULDER_FLEXION to ("200" to ""),
        )
        // Step 1 is the ankle test, so only its bad left field is reported now.
        assertEquals(
            listOf(MobilityTest.ANKLE_LUNGE to MobilitySide.LEFT),
            mobilityStepInvalid(threeTests, 1, values, us),
        )
        assertFalse(mobilityCanContinue(threeTests, 1, values, us))
        assertTrue(mobilityCanContinue(threeTests, 2, values, us))
        // The shoulder page has its own error; it is not shown while another step is current.
        assertEquals(
            listOf(MobilityTest.SHOULDER_FLEXION to MobilitySide.LEFT),
            mobilityStepInvalid(threeTests, 3, values, us),
        )
        // Empty routine cannot leave the setup page at all.
        assertFalse(mobilityCanContinue(emptyList(), MOBILITY_SETUP_PAGE, values, us))
        assertTrue(mobilityCanContinue(threeTests, MOBILITY_SETUP_PAGE, values, us))
        // Not measured wins over unreadable text on that side: no error blocks the step.
        val omittedBadSide = setOf(MobilityTest.ANKLE_LUNGE to MobilitySide.LEFT)
        assertTrue(mobilityStepInvalid(threeTests, 1, values, us, omittedBadSide).isEmpty())
        assertTrue(mobilityCanContinue(threeTests, 1, values, us, omittedBadSide))
    }

    @Test
    fun `an omitted side is saved as absent and never imputed`() {
        val values = inputs(
            MobilityTest.ANKLE_LUNGE to ("12" to "13"),
            MobilityTest.HIP_FLEXION to ("abc" to "50"),
        )
        val omitted = setOf(
            MobilityTest.ANKLE_LUNGE to MobilitySide.RIGHT,
            MobilityTest.HIP_FLEXION to MobilitySide.LEFT,
        )
        val readings = mobilityReadings(threeTests, values, us, omitted)
        assertEquals(12.0, readings[0].left)
        assertEquals(null, readings[0].right)
        assertEquals(null, readings[1].left)
        assertEquals(50.0, readings[1].right)
        assertEquals(null, readings[2].left)
        assertEquals(null, readings[2].right)
        assertTrue(mobilityInvalidFields(threeTests, values, us, omitted).isEmpty())
        assertTrue(mobilityCanSave(threeTests, values, us, omitted))
        // Everything omitted means no real measurement: saving stays disabled even with text.
        val allOmitted = MobilityTest.entries.flatMap { test ->
            listOf(test to MobilitySide.LEFT, test to MobilitySide.RIGHT)
        }.toSet()
        assertFalse(mobilityCanSave(threeTests, values, us, allOmitted))
    }

    @Test
    fun `a repeated routine starts blank and cannot save without new values`() {
        // Repetir is expressed as "same tests, empty inputs": no value is copied from the past.
        val blank = mobilityInputs(emptyMap(), emptyMap())
        val readings = mobilityReadings(threeTests, blank, us)
        assertTrue(readings.all { it.left == null && it.right == null })
        assertFalse(mobilityCanSave(threeTests, blank, us))
    }

    @Test
    fun `omitted side tags round trip in protocol order`() {
        val omitted = setOf(
            MobilityTest.SHOULDER_FLEXION to MobilitySide.RIGHT,
            MobilityTest.ANKLE_LUNGE to MobilitySide.LEFT,
        )
        val encoded = mobilityEncodeSideTags(omitted)
        assertEquals("ANKLE_LUNGE:LEFT,SHOULDER_FLEXION:RIGHT", encoded)
        assertEquals(omitted, mobilityParseSideTags(encoded))
        assertTrue(mobilityParseSideTags("").isEmpty())
        assertTrue(mobilityParseSideTags("NOT_A_TEST:LEFT,ANKLE_LUNGE:SIDEWAYS").isEmpty())
    }

    // --- Comparación por prueba y lado --------------------------------------------------------

    private fun historyEvaluation(
        suffix: Long,
        createdAt: Long,
        readings: List<MobilityReading>,
        evaluationOwner: MobilityOwner = owner,
        protocolVersion: Int = 1,
    ) = MobilityEvaluation(
        id = "00000000-0000-4000-8000-${suffix.toString().padStart(12, '0')}",
        owner = evaluationOwner,
        createdAt = createdAt,
        readings = readings,
        protocolVersion = protocolVersion,
    )

    private fun currentEvaluation(readings: List<MobilityReading>) = MobilityEvaluation(
        id = "00000000-0000-4000-8000-000000000900",
        owner = owner,
        createdAt = 2_500L,
        readings = readings,
    )

    @Test
    fun `each side compares with the nearest earlier evaluation that measured it`() {
        val current = currentEvaluation(
            listOf(MobilityReading(MobilityTest.ANKLE_LUNGE, 12.0, null)),
        )
        val olderOtherRoutine = historyEvaluation(
            suffix = 1L,
            createdAt = 1_000L,
            readings = listOf(MobilityReading(MobilityTest.ANKLE_LUNGE, 10.0, null)),
        )
        // Different whole routine (ankle + shoulder) but the ankle side was measured: it wins.
        val nearestOtherRoutine = historyEvaluation(
            suffix = 2L,
            createdAt = 2_000L,
            readings = listOf(
                MobilityReading(MobilityTest.ANKLE_LUNGE, 11.0, null),
                MobilityReading(MobilityTest.SHOULDER_FLEXION, 150.0, null),
            ),
        )
        val later = historyEvaluation(
            suffix = 3L,
            createdAt = 3_000L,
            readings = listOf(MobilityReading(MobilityTest.ANKLE_LUNGE, 99.0, null)),
        )
        val otherAthlete = historyEvaluation(
            suffix = 4L,
            createdAt = 2_400L,
            readings = listOf(MobilityReading(MobilityTest.ANKLE_LUNGE, 77.0, null)),
            evaluationOwner = MobilityOwner(athleteId = 8L, athleteCreatedAt = owner.athleteCreatedAt),
        )
        val otherProtocol = historyEvaluation(
            suffix = 5L,
            createdAt = 2_400L,
            readings = listOf(MobilityReading(MobilityTest.ANKLE_LUNGE, 66.0, null)),
            protocolVersion = 2,
        )
        val history = listOf(olderOtherRoutine, nearestOtherRoutine, later, otherAthlete, otherProtocol)

        val left = previousMobilitySideValue(current, history, MobilityTest.ANKLE_LUNGE, MobilitySide.LEFT)
        assertEquals(2_000L, left?.createdAt)
        assertEquals(11.0, left?.value)
        assertEquals(nearestOtherRoutine.id, left?.evaluationId)
        // The right side was never measured before, so there is nothing to compare against.
        assertEquals(
            null,
            previousMobilitySideValue(current, history, MobilityTest.ANKLE_LUNGE, MobilitySide.RIGHT),
        )
    }

    @Test
    fun `no comparison is invented for a side that was never measured`() {
        val current = currentEvaluation(
            listOf(MobilityReading(MobilityTest.HIP_FLEXION, 120.0, 118.0)),
        )
        val missingSide = historyEvaluation(
            suffix = 1L,
            createdAt = 1_000L,
            readings = listOf(MobilityReading(MobilityTest.HIP_FLEXION, 110.0, null)),
        )
        val otherAthlete = historyEvaluation(
            suffix = 2L,
            createdAt = 1_200L,
            readings = listOf(MobilityReading(MobilityTest.HIP_FLEXION, null, 100.0)),
            evaluationOwner = MobilityOwner(athleteId = 9L, athleteCreatedAt = owner.athleteCreatedAt),
        )
        val history = listOf(missingSide, otherAthlete)
        assertEquals(
            null,
            previousMobilitySideValue(current, history, MobilityTest.HIP_FLEXION, MobilitySide.RIGHT),
        )
        val comparisons = mobilitySideComparisons(current, history)
        assertEquals(2, comparisons.size)
        val left = comparisons.first { it.side == MobilitySide.LEFT }
        val right = comparisons.first { it.side == MobilitySide.RIGHT }
        assertEquals(120.0, left.current)
        assertEquals(110.0, left.previous?.value)
        assertEquals(118.0, right.current)
        assertEquals(null, right.previous)
    }

    @Test
    fun `an evaluation is not compared with itself or a later row tied on time`() {
        val current = currentEvaluation(
            listOf(MobilityReading(MobilityTest.SHOULDER_FLEXION, 160.0, null)),
        )
        val sameTimeHigherId = historyEvaluation(
            suffix = 999L,
            createdAt = current.createdAt,
            readings = listOf(MobilityReading(MobilityTest.SHOULDER_FLEXION, 170.0, null)),
        )
        val earlier = historyEvaluation(
            suffix = 10L,
            createdAt = 100L,
            readings = listOf(MobilityReading(MobilityTest.SHOULDER_FLEXION, 150.0, null)),
        )
        val left = previousMobilitySideValue(
            current,
            listOf(current, sameTimeHigherId, earlier),
            MobilityTest.SHOULDER_FLEXION,
            MobilitySide.LEFT,
        )
        assertEquals(150.0, left?.value)
        assertEquals(100L, left?.createdAt)
    }
}

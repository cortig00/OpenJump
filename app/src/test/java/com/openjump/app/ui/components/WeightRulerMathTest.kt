package com.openjump.app.ui.components

import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.settings.EncoderSettings
import com.openjump.app.settings.MassUnit
import com.openjump.app.settings.ShortLengthUnit
import com.openjump.app.settings.UnitProfile
import com.openjump.app.settings.WeightRulerStepOption
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.UnitAwareNumericInputState
import com.openjump.app.ui.encoder.EncoderLoadDrafts
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeightRulerMathTest {

    @Test
    fun defaultWeightStepOptionIsHalfKilogramAndMapsCleanlyToPounds() {
        assertEquals(WeightRulerStepOption.FINE, WeightRulerStepOption.DEFAULT)
        assertEquals(0.5, WeightRulerStepOption.DEFAULT.stepFor(MassUnit.KILOGRAM), 0.0)
        assertEquals(1.0, WeightRulerStepOption.DEFAULT.stepFor(MassUnit.POUND), 0.0)
        assertEquals(WeightRulerStepOption.STANDARD, WeightRulerStepOption.decode("2.5"))
        assertEquals(WeightRulerStepOption.FINE, WeightRulerStepOption.decode(null))
        assertEquals(WeightRulerStepOption.FINE, WeightRulerStepOption.decode("invalid"))
    }

    @Test
    fun barbellAndBodyWeightPresetsCoverExpectedKgAndLbRanges() {
        val barbellKg = WeightRulerMath.specFor(WeightRulerPreset.BARBELL_LOAD, MassUnit.KILOGRAM)
        assertEquals(0.0, barbellKg.minDisplay, 0.0)
        assertEquals(400.0, barbellKg.maxDisplay, 0.0)
        assertTrue(barbellKg.allowZero)

        val barbellLb = WeightRulerMath.specFor(WeightRulerPreset.BARBELL_LOAD, MassUnit.POUND)
        assertEquals(0.0, barbellLb.minDisplay, 0.0)
        assertEquals(880.0, barbellLb.maxDisplay, 0.0)
        assertTrue(barbellLb.allowZero)

        val bodyKg = WeightRulerMath.specFor(WeightRulerPreset.BODY_WEIGHT, MassUnit.KILOGRAM)
        assertEquals(20.0, bodyKg.minDisplay, 0.0)
        assertEquals(220.0, bodyKg.maxDisplay, 0.0)
        assertFalse(bodyKg.allowZero)

        val bodyLb = WeightRulerMath.specFor(WeightRulerPreset.BODY_WEIGHT, MassUnit.POUND)
        assertEquals(40.0, bodyLb.minDisplay, 0.0)
        assertEquals(480.0, bodyLb.maxDisplay, 0.0)
        assertFalse(bodyLb.allowZero)
    }

    @Test
    fun indexAndValueRoundTripWithoutFloatingPointDrift() {
        val min = 0.0
        val max = 400.0
        val step = 0.5
        assertEquals(801, WeightRulerMath.tickCount(min, max, step))

        val idx825 = WeightRulerMath.indexOf(82.5, min, max, step)
        assertEquals(165, idx825)
        assertEquals(82.5, WeightRulerMath.valueAt(idx825, min, max, step), 0.0)

        assertEquals(0, WeightRulerMath.indexOf(-15.0, min, max, step))
        assertEquals(0, WeightRulerMath.indexOf(Double.NaN, min, max, step))
        assertEquals(800, WeightRulerMath.indexOf(999.0, min, max, step))
        assertEquals(400.0, WeightRulerMath.valueAt(900, min, max, step), 0.0)
    }

    @Test
    fun effectiveBoundsExpandDynamicallyWithoutClampingExistingValues() {
        val barbellKg = WeightRulerMath.specFor(WeightRulerPreset.BARBELL_LOAD, MassUnit.KILOGRAM)
        assertEquals(0.0 to 400.0, WeightRulerMath.effectiveBounds(barbellKg, 120.0))
        val (expandedMin, expandedMax) = WeightRulerMath.effectiveBounds(barbellKg, 465.0)
        assertEquals(0.0, expandedMin, 0.0)
        assertTrue("Expected expanded max >= 465, got $expandedMax", expandedMax >= 465.0)

        val bodyKg = WeightRulerMath.specFor(WeightRulerPreset.BODY_WEIGHT, MassUnit.KILOGRAM)
        val (lowMin, lowMax) = WeightRulerMath.effectiveBounds(bodyKg, 14.0, step = 0.5)
        assertEquals(10.0, lowMin, 0.0)
        assertEquals(220.0, lowMax, 0.0)
        val (veryLowMin, _) = WeightRulerMath.effectiveBounds(bodyKg, 3.0, step = 0.5)
        assertTrue("Body weight min must remain strictly positive", veryLowMin > 0.0)
    }

    @Test
    fun halfKilogramCadenceHighlightsWholeKilogramsAndFiveKgMajors() {
        assertEquals(10, WeightRulerMath.majorEveryForStep(0.5))
        // 0.0 kg -> MAJOR, 0.5 kg -> MINOR, 1.0 kg -> MEDIUM, ..., 5.0 kg -> MAJOR
        assertEquals(RulerTickKind.MAJOR, WeightRulerMath.tickKind(0, 0.5))
        assertEquals(RulerTickKind.MINOR, WeightRulerMath.tickKind(1, 0.5))
        assertEquals(RulerTickKind.MEDIUM, WeightRulerMath.tickKind(2, 0.5))
        assertEquals(RulerTickKind.MINOR, WeightRulerMath.tickKind(3, 0.5))
        assertEquals(RulerTickKind.MEDIUM, WeightRulerMath.tickKind(4, 0.5))
        assertEquals(RulerTickKind.MAJOR, WeightRulerMath.tickKind(10, 0.5))

        // Standard 2.5 kg cadence: every 10 kg MAJOR, 5 kg MEDIUM, 2.5/7.5 kg MINOR
        assertEquals(RulerTickKind.MAJOR, WeightRulerMath.tickKind(0, 2.5))
        assertEquals(RulerTickKind.MINOR, WeightRulerMath.tickKind(1, 2.5))
        assertEquals(RulerTickKind.MEDIUM, WeightRulerMath.tickKind(2, 2.5))
        assertEquals(RulerTickKind.MINOR, WeightRulerMath.tickKind(3, 2.5))
        assertEquals(RulerTickKind.MAJOR, WeightRulerMath.tickKind(4, 2.5))
    }

    @Test
    fun holdStepMultiplierAcceleratesProgressively() {
        assertEquals(1, WeightRulerMath.holdStepMultiplier(0))
        assertEquals(1, WeightRulerMath.holdStepMultiplier(5))
        assertEquals(2, WeightRulerMath.holdStepMultiplier(6))
        assertEquals(2, WeightRulerMath.holdStepMultiplier(15))
        assertEquals(5, WeightRulerMath.holdStepMultiplier(16))
        assertEquals(5, WeightRulerMath.holdStepMultiplier(30))
    }

    @Test
    fun heroAndCompactFormattingRespectLocaleAndDecimalStability() {
        val es = Locale.forLanguageTag("es")
        val en = Locale.ENGLISH

        assertEquals("80,0", WeightRulerMath.formatHeroNumber(80.0, 0.5, es))
        assertEquals("82,5", WeightRulerMath.formatHeroNumber(82.5, 0.5, es))
        assertEquals("80", WeightRulerMath.formatHeroNumber(80.0, 5.0, es))
        assertEquals("82.5", WeightRulerMath.formatHeroNumber(82.5, 5.0, en))

        assertEquals("80", WeightRulerMath.formatCompactNumber(80.0, es))
        assertEquals("82,5", WeightRulerMath.formatCompactNumber(82.5, es))
        assertEquals("61.25", WeightRulerMath.formatCompactNumber(61.25, en))
    }

    @Test
    fun manualValidationAndImperialRoundTripStayConsistent() {
        assertTrue(WeightRulerMath.isValidManualDisplay(0.0, allowZero = true))
        assertFalse(WeightRulerMath.isValidManualDisplay(0.0, allowZero = false))
        assertFalse(WeightRulerMath.isValidManualDisplay(-2.5, allowZero = true))
        assertFalse(WeightRulerMath.isValidManualDisplay(null, allowZero = true))
        assertTrue(WeightRulerMath.isValidManualDisplay(61.25, allowZero = false))

        val us = UnitProfile.UNITED_STATES
        val canonical = MeasurementFormatting.toCanonical(135.0, MeasurementQuantity.MASS_KG, us)
        val backToDisplay = MeasurementFormatting.toDisplay(canonical, MeasurementQuantity.MASS_KG, us)
        assertEquals(135.0, WeightRulerMath.cleanDecimal(backToDisplay), 0.0)
    }

    @Test
    fun encoderLoadDraftsSetCanonicalUpdatesOnlyTargetExerciseWithExactAnchor() {
        val es = Locale.forLanguageTag("es")
        val us = UnitProfile.UNITED_STATES
        val defaults = mapOf(EncoderExercise.BENCH_PRESS to 60.0, EncoderExercise.SQUAT to 100.0)
        val drafts = EncoderLoadDrafts.initial(defaults, UnitProfile.METRIC, es)
            .setCanonical(EncoderExercise.BENCH_PRESS, 82.5, UnitProfile.METRIC, es)

        assertEquals("82,5", drafts.input(EncoderExercise.BENCH_PRESS).text)
        assertEquals(82.5, UnitAwareNumericInputState.canonical(drafts.input(EncoderExercise.BENCH_PRESS), MeasurementQuantity.MASS_KG, es)!!, 0.0)
        assertEquals(100.0, UnitAwareNumericInputState.canonical(drafts.input(EncoderExercise.SQUAT), MeasurementQuantity.MASS_KG, es)!!, 0.0)

        val imperialCanonical = MeasurementFormatting.toCanonical(135.0, MeasurementQuantity.MASS_KG, us)
        val imperialDrafts = EncoderLoadDrafts.initial(defaults, us, Locale.ENGLISH)
            .setCanonical(EncoderExercise.SQUAT, imperialCanonical, us, Locale.ENGLISH)
        assertEquals("135", imperialDrafts.input(EncoderExercise.SQUAT).text)
        assertEquals(
            imperialCanonical.toRawBits(),
            UnitAwareNumericInputState.canonical(imperialDrafts.input(EncoderExercise.SQUAT), MeasurementQuantity.MASS_KG, Locale.ENGLISH, us)!!.toRawBits(),
        )
    }

    @Test
    fun plateDiameterRulerTicksStayStrictlyInsideValidRangeInCmAndInches() {
        val cmSpec = WeightRulerMath.plateDiameterSpecFor(ShortLengthUnit.CENTIMETER)
        assertEquals(10.0, cmSpec.minDisplay, 0.0)
        assertEquals(60.0, cmSpec.maxDisplay, 0.0)
        assertEquals(0.5, cmSpec.step, 0.0)
        assertEquals(101, WeightRulerMath.tickCount(cmSpec.minDisplay, cmSpec.maxDisplay, cmSpec.step))
        for (i in 0 until WeightRulerMath.tickCount(cmSpec.minDisplay, cmSpec.maxDisplay, cmSpec.step)) {
            val cm = WeightRulerMath.valueAt(i, cmSpec.minDisplay, cmSpec.maxDisplay, cmSpec.step)
            assertTrue("Expected $cm cm to be valid plate diameter", EncoderSettings.isValidPlateDiameterCm(cm))
        }

        val inSpec = WeightRulerMath.plateDiameterSpecFor(ShortLengthUnit.INCH)
        assertEquals(4.0, inSpec.minDisplay, 0.0)
        assertEquals(23.5, inSpec.maxDisplay, 0.0)
        assertEquals(0.25, inSpec.step, 0.0)
        assertEquals(4, WeightRulerMath.majorEveryForStep(inSpec.step))
        assertEquals(RulerTickKind.MAJOR, WeightRulerMath.tickKind(0, inSpec.step))
        assertEquals(RulerTickKind.MINOR, WeightRulerMath.tickKind(1, inSpec.step))
        assertEquals(RulerTickKind.MEDIUM, WeightRulerMath.tickKind(2, inSpec.step))
        assertEquals(RulerTickKind.MINOR, WeightRulerMath.tickKind(3, inSpec.step))
        assertEquals(RulerTickKind.MAJOR, WeightRulerMath.tickKind(4, inSpec.step))
        assertEquals("17.75", WeightRulerMath.formatHeroNumber(17.75, inSpec.step, Locale.ENGLISH))
        assertEquals("18.00", WeightRulerMath.formatHeroNumber(18.0, inSpec.step, Locale.ENGLISH))

        for (i in 0 until WeightRulerMath.tickCount(inSpec.minDisplay, inSpec.maxDisplay, inSpec.step)) {
            val inches = WeightRulerMath.valueAt(i, inSpec.minDisplay, inSpec.maxDisplay, inSpec.step)
            val canonicalCm = MeasurementFormatting.toCanonical(inches, MeasurementQuantity.SHORT_LENGTH_CM, UnitProfile.UNITED_STATES)
            assertTrue("Expected $inches in ($canonicalCm cm) to be valid plate diameter", EncoderSettings.isValidPlateDiameterCm(canonicalCm))
        }
    }

    @Test
    fun dropHeightRulerTicksCoverStandardPlyoBoxRangesInCmAndInches() {
        val cmSpec = WeightRulerMath.dropHeightSpecFor(ShortLengthUnit.CENTIMETER)
        assertEquals(10.0, cmSpec.minDisplay, 0.0)
        assertEquals(100.0, cmSpec.maxDisplay, 0.0)
        assertEquals(1.0, cmSpec.step, 0.0)
        assertEquals(30.0, cmSpec.defaultInitialDisplay, 0.0)
        assertEquals(91, WeightRulerMath.tickCount(cmSpec.minDisplay, cmSpec.maxDisplay, cmSpec.step))
        assertEquals(RulerTickKind.MAJOR, WeightRulerMath.tickKind(0, cmSpec.step))
        assertEquals(RulerTickKind.MEDIUM, WeightRulerMath.tickKind(5, cmSpec.step))
        assertEquals(RulerTickKind.MINOR, WeightRulerMath.tickKind(1, cmSpec.step))
        assertEquals(RulerTickKind.MAJOR, WeightRulerMath.tickKind(10, cmSpec.step))

        val inSpec = WeightRulerMath.dropHeightSpecFor(ShortLengthUnit.INCH)
        assertEquals(5.0, inSpec.minDisplay, 0.0)
        assertEquals(40.0, inSpec.maxDisplay, 0.0)
        assertEquals(0.5, inSpec.step, 0.0)
        assertEquals(12.0, inSpec.defaultInitialDisplay, 0.0)
        assertEquals(71, WeightRulerMath.tickCount(inSpec.minDisplay, inSpec.maxDisplay, inSpec.step))
        assertEquals(RulerTickKind.MAJOR, WeightRulerMath.tickKind(0, inSpec.step))
        assertEquals(RulerTickKind.MEDIUM, WeightRulerMath.tickKind(2, inSpec.step))
        assertEquals(RulerTickKind.MINOR, WeightRulerMath.tickKind(1, inSpec.step))
        assertEquals(RulerTickKind.MAJOR, WeightRulerMath.tickKind(10, inSpec.step))
    }
}

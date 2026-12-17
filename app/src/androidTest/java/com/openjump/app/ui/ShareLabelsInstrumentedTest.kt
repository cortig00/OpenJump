package com.openjump.app.ui

import android.content.res.Configuration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.openjump.app.R
import com.openjump.app.data.mobility.MobilityEvaluation
import com.openjump.app.data.mobility.MobilityOwner
import com.openjump.app.data.mobility.MobilityReading
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.protocol.MeasurementSide
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.ui.mobility.buildMobilityShareCardData
import com.openjump.app.ui.result.jumpShareTitle
import java.util.Locale
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShareLabelsInstrumentedTest {
    private val spanish = Locale.forLanguageTag("es-ES")
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resources = context.createConfigurationContext(
        Configuration(context.resources.configuration).apply { setLocale(spanish) },
    ).resources

    @Test fun unilateralIdentifiesEitherSideWithoutGuessingMissingData() {
        val jump = ProtocolId.UNILATERAL
        val title = resources.getString(jump.titleResource())
        assertEquals("$title · Izquierda", jumpShareTitle(resources, jump, MeasurementSide.LEFT))
        assertEquals("$title · Derecha", jumpShareTitle(resources, jump, MeasurementSide.RIGHT))
        assertEquals(title, jumpShareTitle(resources, jump, null))
        assertEquals(resources.getString(ProtocolId.CMJ.titleResource()), jumpShareTitle(resources, ProtocolId.CMJ, null))
    }

    @Test fun mobilityComparesSidesOnlyWhenBothWereMeasured() {
        fun card(left: Double?, right: Double?) = buildMobilityShareCardData(
            MobilityEvaluation(
                UUID.randomUUID().toString(), MobilityOwner(7, 100), 200,
                listOf(MobilityReading(MobilityTest.SHOULDER_FLEXION, left, right)),
            ),
            "Ana", resources, spanish,
        )
        val both = requireNotNull(card(150.0, 155.0).bilateral)
        assertEquals("Diferencia entre lados", both.asymmetryLabel)
        assertTrue(both.asymmetryValue.contains("5"))
        assertEquals("Derecha mayor", both.asymmetrySubtext)
        val right = card(null, 155.0)
        assertNull(right.bilateral)
        assertEquals(resources.getString(R.string.mobility_field_right), right.primaryLabel)
        assertTrue(right.primaryValue.contains("155"))
        val left = card(150.0, null)
        assertNull(left.bilateral)
        assertEquals(resources.getString(R.string.mobility_field_left), left.primaryLabel)
        assertTrue(left.primaryValue.contains("150"))
    }
}

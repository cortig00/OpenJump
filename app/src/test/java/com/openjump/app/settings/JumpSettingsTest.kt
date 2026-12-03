package com.openjump.app.settings

import com.openjump.app.protocol.ProtocolId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JumpSettingsTest {
    @Test
    fun decodeLastProtocolIdReturnsValidAvailableProtocolAndFallsBackSafely() {
        assertEquals(ProtocolId.CMJ, JumpSettings.decodeLastProtocolId(null))
        assertEquals(ProtocolId.CMJ, JumpSettings.decodeLastProtocolId(""))
        assertEquals(ProtocolId.CMJ, JumpSettings.decodeLastProtocolId(42))
        assertEquals(ProtocolId.CMJ, JumpSettings.decodeLastProtocolId("UNKNOWN_TEST"))
        assertEquals(ProtocolId.CMJ, JumpSettings.decodeLastProtocolId(ProtocolId.REPEATED_10_5.storageKey))

        assertEquals(ProtocolId.SJ, JumpSettings.decodeLastProtocolId(ProtocolId.SJ.storageKey))
        assertEquals(ProtocolId.ABALAKOV, JumpSettings.decodeLastProtocolId(ProtocolId.ABALAKOV.storageKey))
        assertEquals(ProtocolId.UNILATERAL, JumpSettings.decodeLastProtocolId(ProtocolId.UNILATERAL.storageKey))
        assertEquals(ProtocolId.ASYMMETRY, JumpSettings.decodeLastProtocolId(ProtocolId.ASYMMETRY.storageKey))
        assertEquals(ProtocolId.DROP_JUMP, JumpSettings.decodeLastProtocolId(ProtocolId.DROP_JUMP.storageKey))
        assertEquals(ProtocolId.HORIZONTAL, JumpSettings.decodeLastProtocolId(ProtocolId.HORIZONTAL.storageKey))
    }

    @Test
    fun decodeLastDropHeightCmAcceptsValidValuesAndRejectsCorruptOrOutOfRange() {
        assertNull(JumpSettings.decodeLastDropHeightCm(null))
        assertNull(JumpSettings.decodeLastDropHeightCm(""))
        assertNull(JumpSettings.decodeLastDropHeightCm("abc"))
        assertNull(JumpSettings.decodeLastDropHeightCm(0.0))
        assertNull(JumpSettings.decodeLastDropHeightCm(-10.0))
        assertNull(JumpSettings.decodeLastDropHeightCm(250.0))
        assertNull(JumpSettings.decodeLastDropHeightCm(Double.NaN))

        assertEquals(30.0, JumpSettings.decodeLastDropHeightCm("30.0")!!, 1e-6)
        assertEquals(45.5, JumpSettings.decodeLastDropHeightCm(45.5f)!!, 1e-4)
        assertEquals(30.48, JumpSettings.decodeLastDropHeightCm("30.48")!!, 1e-6)
    }
}

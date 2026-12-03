package com.mcbane23.parentalcontrol

import com.mcbane23.parentalcontrol.data.PairingCodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PairingCodesTest {
    @Test
    fun generatedCodesAreWellFormed() {
        val random = Random(42)
        repeat(200) {
            assertTrue(PairingCodes.isWellFormed(PairingCodes.generate(random)))
        }
    }

    @Test
    fun normalizeIgnoresCaseSpacesAndDashes() {
        assertEquals("ABC234", PairingCodes.normalize(" abc-2 34 "))
    }

    @Test
    fun rejectsWrongLengthAndAmbiguousCharacters() {
        assertFalse(PairingCodes.isWellFormed("ABC23"))
        assertFalse(PairingCodes.isWellFormed("ABC10O"))
    }

    @Test
    fun qrCodeCarriesTheCodeAndIsReadBack() {
        val random = Random(7)
        repeat(50) {
            val code = PairingCodes.generate(random)
            assertEquals(code, PairingCodes.fromQr(PairingCodes.qrText(code)))
        }
        assertEquals("ABC234", PairingCodes.fromQr(" PCPAIR:abc234\n"))
    }

    @Test
    fun otherQrCodesAreNotPairingCodes() {
        assertNull(PairingCodes.fromQr("https://example.com/ABC234"))
        assertNull(PairingCodes.fromQr("ABC234"))
        assertNull(PairingCodes.fromQr("pcpair:ABC23"))
        assertNull(PairingCodes.fromQr("pcpair:ABC10O"))
        assertNull(PairingCodes.fromQr("pcpair:ABC234 and more"))
        assertNull(PairingCodes.fromQr(""))
    }
}

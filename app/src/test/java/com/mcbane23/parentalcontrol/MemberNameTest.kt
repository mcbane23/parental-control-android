package com.mcbane23.parentalcontrol

import com.mcbane23.parentalcontrol.data.Members
import org.junit.Assert.assertEquals
import org.junit.Test

class MemberNameTest {
    @Test
    fun trimsAndJoinsSpaces() {
        assertEquals("Mia's tablet", Members.cleanName("  Mia's \n  tablet "))
    }

    @Test
    fun blankStaysEmpty() {
        assertEquals("", Members.cleanName("   "))
    }

    @Test
    fun cutsLongNames() {
        assertEquals(Members.MAX_NAME_LENGTH, Members.cleanName("x".repeat(80)).length)
    }
}

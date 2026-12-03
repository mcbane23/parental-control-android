package com.mcbane23.parentalcontrol

import com.mcbane23.parentalcontrol.ui.DeleteAccount
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeleteAccountTest {
    @Test
    fun mainParentIsToldTheWholeFamilyGoes() {
        val text = DeleteAccount.text("Petrovic", owner = true, children = 2, otherParents = 1)
        assertTrue(text.contains("deletes the family \"Petrovic\" for everyone"))
        assertTrue(text.contains("Its 2 child phones are no longer supervised"))
        assertTrue(text.contains("The other parent loses access too."))
    }

    @Test
    fun mainParentAloneHearsNothingAboutOthers() {
        val text = DeleteAccount.text("Petrovic", owner = true, children = 0, otherParents = 0)
        assertFalse(text.contains("child phone"))
        assertFalse(text.contains("other parent"))
        assertTrue(text.endsWith("your sign-in for this app."))
    }

    @Test
    fun oneChildPhoneAndSeveralParentsReadNaturally() {
        val text = DeleteAccount.text("Petrovic", owner = true, children = 1, otherParents = 2)
        assertTrue(text.contains("Its child phone is no longer supervised"))
        assertTrue(text.contains("The 2 other parents lose access too."))
    }

    @Test
    fun anotherParentOnlyLeaves() {
        val text = DeleteAccount.text("Petrovic", owner = false, children = 2, otherParents = 1)
        assertTrue(text.contains("removes you from the family \"Petrovic\""))
        assertTrue(text.contains("stay as they are for the other parents"))
        assertFalse(text.contains("for everyone"))
    }
}

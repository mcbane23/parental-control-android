package com.mcbane23.parentalcontrol

import com.mcbane23.parentalcontrol.data.Alert
import com.mcbane23.parentalcontrol.data.AlertLog
import com.mcbane23.parentalcontrol.data.AlertMessages
import com.mcbane23.parentalcontrol.data.AlertType
import com.mcbane23.parentalcontrol.data.BlockReason
import com.mcbane23.parentalcontrol.ui.BlockMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockMessageTest {
    @Test
    fun appLimitNamesTheAppAndItsLimit() {
        val message = BlockMessage.of(BlockReason.APP_LIMIT, "YouTube", groupName = null, limitMinutes = 5)
        assertEquals("Time is up for YouTube", message.title)
        assertEquals("Today's 5 min for YouTube has been used up. It can be used again tomorrow.", message.body)
    }

    @Test
    fun groupLimitNamesTheGroup() {
        val message = BlockMessage.of(BlockReason.GROUP_LIMIT, "Minecraft", groupName = "Games", limitMinutes = 120)
        assertEquals("Time is up for Minecraft", message.title)
        assertEquals(
            "Minecraft is in the group \"Games\". Today's 2 h shared by the apps in that group has been " +
                "used up. It can be used again tomorrow.",
            message.body,
        )
    }

    @Test
    fun dailyLimitWithoutGroupsIsPlainScreenTime() {
        val message = BlockMessage.of(BlockReason.DAILY_LIMIT, "Chrome", groupName = null, limitMinutes = 90)
        assertEquals("Time is up for Chrome", message.title)
        assertEquals("Today's 1 h 30 min of screen time has been used up. Phone calls still work.", message.body)
    }

    @Test
    fun dailyLimitNamesTheDefaultGroupWhenThereAreOthers() {
        val message = BlockMessage.of(BlockReason.DAILY_LIMIT, "Chrome", groupName = "Default group", limitMinutes = 60)
        assertTrue(message.body.startsWith("Chrome is in the group \"Default group\". Today's 1 h shared"))
    }

    @Test
    fun blockedAppSaysSo() {
        val message = BlockMessage.of(BlockReason.BLOCKED, "TikTok", groupName = null, limitMinutes = null)
        assertEquals("TikTok is blocked", message.title)
    }

    @Test
    fun worksWithoutAnAppName() {
        assertEquals("Mobile data is off", BlockMessage.of(BlockReason.MOBILE_DATA_OFF, "", null, null).title)
        assertEquals("Time is up", BlockMessage.of(BlockReason.APP_LIMIT, "", null, null).title)
    }

    @Test
    fun onlyLimitsCanBeAskedAbout() {
        val limit = BlockMessage.of(BlockReason.GROUP_LIMIT, "Minecraft", groupName = "Games", limitMinutes = 60)
        assertTrue(limit.canAsk)
        assertEquals("Minecraft", limit.app)
        assertEquals("Games", limit.group)
        assertTrue(BlockMessage.of(BlockReason.DAILY_LIMIT, "Chrome", null, 60).canAsk)
        assertTrue(BlockMessage.of(BlockReason.APP_LIMIT, "YouTube", null, 30).canAsk)
        assertFalse(BlockMessage.of(BlockReason.BLOCKED, "TikTok", null, null).canAsk)
        assertFalse(BlockMessage.of(BlockReason.MOBILE_DATA_OFF, "", null, null).canAsk)
    }

    @Test
    fun timeRequestReadsWellOnTheParentPhone() {
        val text = AlertMessages.alert(Alert(AlertType.TIME_REQUEST, 0L, app = "Minecraft", word = "Games"), "Mia", 0L)
        assertEquals("Mia: asks for more time", text.title)
        assertEquals("Time ran out for Minecraft (group Games). Tap to give extra time for today.", text.body)
    }

    @Test
    fun timeRequestSurvivesTheAlertList() {
        val alert = Alert(AlertType.TIME_REQUEST, 5L, app = "YouTube", word = "Videos")
        assertEquals(listOf(alert), AlertLog.decode(AlertLog.encode(listOf(alert))))
    }

    @Test
    fun serbianPhoneGetsSerbianWords() {
        val group = BlockMessage.of(BlockReason.GROUP_LIMIT, "Minecraft", groupName = "Igre", limitMinutes = 90, serbian = true)
        assertEquals("Vreme je isteklo za Minecraft", group.title)
        assertEquals(
            "Minecraft je u grupi „Igre“. Današnje zajedničko vreme od 1 h 30 min za aplikacije u toj grupi je potrošeno. " +
                "Ponovo može da se koristi sutra.",
            group.body,
        )
        val daily = BlockMessage.of(BlockReason.DAILY_LIMIT, "Chrome", groupName = "Default group", limitMinutes = 60, serbian = true)
        assertTrue(daily.body.startsWith("Chrome je u grupi „Osnovna grupa“."))
        // The parent reads the request in the parent app, so it keeps the group's own name.
        assertEquals("Default group", daily.group)
        assertEquals("TikTok je blokirana", BlockMessage.of(BlockReason.BLOCKED, "TikTok", null, null, serbian = true).title)
    }
}

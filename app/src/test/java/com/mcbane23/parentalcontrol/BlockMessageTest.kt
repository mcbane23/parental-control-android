package com.mcbane23.parentalcontrol

import com.mcbane23.parentalcontrol.data.BlockReason
import com.mcbane23.parentalcontrol.ui.BlockMessage
import org.junit.Assert.assertEquals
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
}

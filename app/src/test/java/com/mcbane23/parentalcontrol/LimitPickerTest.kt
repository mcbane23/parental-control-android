package com.mcbane23.parentalcontrol

import com.mcbane23.parentalcontrol.data.AppGroup
import com.mcbane23.parentalcontrol.data.AppRule
import com.mcbane23.parentalcontrol.data.AppUsage
import com.mcbane23.parentalcontrol.data.ChildRules
import com.mcbane23.parentalcontrol.data.ExtraTime
import com.mcbane23.parentalcontrol.ui.DEFAULT_GROUP_NAME
import com.mcbane23.parentalcontrol.ui.LimitSteps
import com.mcbane23.parentalcontrol.ui.extraTargets
import org.junit.Assert.assertEquals
import org.junit.Test

class LimitPickerTest {
    @Test
    fun stepsGoToTheNextQuarterHour() {
        assertEquals(75, LimitSteps.up(60))
        assertEquals(45, LimitSteps.down(60))
        // An odd limit saved earlier snaps to the quarter hour on either side.
        assertEquals(60, LimitSteps.up(50))
        assertEquals(45, LimitSteps.down(50))
    }

    @Test
    fun stepsStayWithinOneQuarterHourAndOneDay() {
        assertEquals(15, LimitSteps.down(15))
        assertEquals(15, LimitSteps.down(10))
        assertEquals(24 * 60, LimitSteps.up(24 * 60))
    }

    @Test
    fun extraTimeListsEveryLimitButBlockedApps() {
        val today = "2026-12-10"
        val rules = ChildRules(
            dailyLimitMinutes = 120,
            groups = listOf(AppGroup("g1", "Games", 60)),
            apps = mapOf(
                "yt" to AppRule(limitMinutes = 30),
                "tt" to AppRule(blocked = true, limitMinutes = 10),
                "game" to AppRule(group = "g1"),
            ),
            extraToday = ExtraTime(today, mapOf(ExtraTime.groupKey("g1") to 15)),
        )
        val apps = listOf(
            AppUsage("yt", "YouTube", 20 * 60_000L),
            AppUsage("tt", "TikTok", 0L),
            AppUsage("game", "Game", 40 * 60_000L),
        )
        val targets = extraTargets(rules, apps, today)
        assertEquals(listOf(DEFAULT_GROUP_NAME, "Games", "YouTube"), targets.map { it.name })
        assertEquals(15, targets[1].extra)
        assertEquals(40 * 60_000L, targets[1].usedMs)
        assertEquals(ExtraTime.appKey("yt"), targets[2].key)
    }
}

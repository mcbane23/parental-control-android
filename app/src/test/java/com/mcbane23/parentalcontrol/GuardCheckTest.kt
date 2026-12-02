package com.mcbane23.parentalcontrol

import com.mcbane23.parentalcontrol.child.GuardCheck
import com.mcbane23.parentalcontrol.data.AppGroup
import com.mcbane23.parentalcontrol.data.AppGroups
import com.mcbane23.parentalcontrol.data.ChildRules
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneOffset

class GuardCheckTest {
    private val rules = ChildRules(dailyLimitMinutes = 5, groups = listOf(AppGroup("g1", "School", 120)))

    @Test
    fun saysWhichLimitTheGuardKnowsAndHowMuchIsUsed() {
        assertEquals(
            "Chrome: allowed. Group: default group, limit 5 min, 12 min used today. 30 apps are counted. Rules received 00:00:01.",
            GuardCheck.describe("Chrome", "allowed", null, 12 * 60_000L + 59_000L, rules, 1_000L, 30, ZoneOffset.UTC),
        )
    }

    @Test
    fun saysWhenNoLimitOrNoRulesHaveArrived() {
        assertEquals(
            "Chrome: allowed. Group: default group, limit not set, 0 min used today. 0 apps are counted. Rules not received yet.",
            GuardCheck.describe("Chrome", "allowed", null, 0L, ChildRules(), 0L, 0, ZoneOffset.UTC),
        )
    }

    @Test
    fun namesTheOtherGroups() {
        val school = GuardCheck.describe("Math", "allowed", "g1", 0L, rules, 0L, 1, ZoneOffset.UTC)
        val always = GuardCheck.describe("Phone", "allowed", AppGroups.ALWAYS, 0L, rules, 0L, 1, ZoneOffset.UTC)
        assertEquals(true, school.contains("group \"School\", limit 120 min"))
        assertEquals(true, always.contains("Group: always allowed"))
    }
}

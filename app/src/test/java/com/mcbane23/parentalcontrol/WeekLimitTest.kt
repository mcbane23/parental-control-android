package com.mcbane23.parentalcontrol

import com.mcbane23.parentalcontrol.data.AppGroup
import com.mcbane23.parentalcontrol.data.AppRule
import com.mcbane23.parentalcontrol.data.BlockReason
import com.mcbane23.parentalcontrol.data.ChildRules
import com.mcbane23.parentalcontrol.data.ExtraTime
import com.mcbane23.parentalcontrol.data.RuleEngine
import com.mcbane23.parentalcontrol.data.WeekLimit
import com.mcbane23.parentalcontrol.ui.WeekSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeekLimitTest {
    // 2026-12-11 is a Friday, 2026-12-12 a Saturday, 2026-12-13 a Sunday.
    private val friday = "2026-12-11"
    private val saturday = "2026-12-12"

    @Test
    fun weekdayOfDate() {
        assertEquals(5, WeekLimit.weekday(friday))
        assertEquals(6, WeekLimit.weekday(saturday))
        assertEquals(7, WeekLimit.weekday("2026-12-13"))
        assertNull(WeekLimit.weekday("not a date"))
    }

    @Test
    fun mostCommonLimitIsTheBase() {
        val limit = WeekLimit.of(listOf(60, 60, 60, 60, 60, 180, 180))
        assertEquals(60, limit.minutes)
        assertEquals(mapOf(6 to 180, 7 to 180), limit.byDay)
        assertTrue(limit.varies)
        assertEquals(listOf(60, 60, 60, 60, 60, 180, 180), limit.week())
    }

    @Test
    fun sameEveryDayHasNoDays() {
        val limit = WeekLimit.of(List(7) { 90 })
        assertEquals(WeekLimit(90), limit)
        assertFalse(limit.varies)
    }

    @Test
    fun dayWithoutLimit() {
        val limit = WeekLimit.of(listOf(60, 60, 60, 60, 60, 60, null))
        assertEquals(60, limit.minutes)
        assertEquals(mapOf(7 to WeekLimit.NO_LIMIT), limit.byDay)
        assertNull(limit.on(7))
        assertEquals(WeekLimit(null), WeekLimit.of(List(7) { null }))
    }

    @Test
    fun parsesStoredDays() {
        val parsed = WeekLimit.parseByDay(mapOf("6" to 240L, "7" to -1L, "9" to 10L, "x" to 5L, "1" to 0L))
        assertEquals(mapOf(6 to 240, 7 to WeekLimit.NO_LIMIT), parsed)
        assertEquals(mapOf("6" to 240), WeekLimit.storedByDay(mapOf(6 to 240)))
    }

    private val rules = ChildRules(
        dailyLimitMinutes = 60,
        dailyLimitByDay = mapOf(6 to 180, 7 to WeekLimit.NO_LIMIT),
        groups = listOf(AppGroup("g1", "Games", 30, mapOf(6 to 120))),
        apps = mapOf(
            "yt" to AppRule(limitMinutes = 20, limitByDay = mapOf(6 to 45)),
            "game" to AppRule(group = "g1"),
        ),
    )

    @Test
    fun weekdayLimitsApplyOnTheirDay() {
        val fri = RuleEngine.forWeekday(rules, friday)
        assertEquals(60, fri.dailyLimitMinutes)
        assertEquals(30, fri.groups.single().limitMinutes)
        assertEquals(20, fri.apps.getValue("yt").limitMinutes)

        val sat = RuleEngine.forWeekday(rules, saturday)
        assertEquals(180, sat.dailyLimitMinutes)
        assertEquals(120, sat.groups.single().limitMinutes)
        assertEquals(45, sat.apps.getValue("yt").limitMinutes)
        assertTrue(sat.dailyLimitByDay.isEmpty())

        assertNull(RuleEngine.forWeekday(rules, "2026-12-13").dailyLimitMinutes)
    }

    @Test
    fun enforcementUsesTheDay() {
        val usage = mapOf("chrome" to 90 * 60_000L)
        val counted = listOf("chrome", "yt", "game")
        assertEquals(BlockReason.DAILY_LIMIT, RuleEngine.check("chrome", RuleEngine.forDay(rules, friday), usage, counted))
        assertNull(RuleEngine.check("chrome", RuleEngine.forDay(rules, saturday), usage, counted))
    }

    @Test
    fun extraTimeAddsToTheDaysLimit() {
        val withExtra = rules.copy(extraToday = ExtraTime(saturday, mapOf(ExtraTime.DEFAULT_KEY to 30)))
        assertEquals(210, RuleEngine.forDay(withExtra, saturday).dailyLimitMinutes)
    }

    @Test
    fun oldRulesAreUnchanged() {
        val old = ChildRules(dailyLimitMinutes = 60, groups = listOf(AppGroup("g1", "Games", 30)))
        assertEquals(old, RuleEngine.forWeekday(old, saturday))
    }

    @Test
    fun summary() {
        assertEquals("1 h every day", WeekSummary.of(WeekLimit(60)))
        assertEquals("no limit", WeekSummary.of(WeekLimit(null)))
        assertEquals("Mon–Fri 1 h · Sat–Sun 3 h", WeekSummary.of(WeekLimit(60, mapOf(6 to 180, 7 to 180))))
        assertEquals("Mon, Wed–Sun 1 h · Tue 2 h", WeekSummary.of(WeekLimit(60, mapOf(2 to 120))))
    }
}

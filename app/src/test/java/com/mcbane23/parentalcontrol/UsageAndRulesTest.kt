package com.mcbane23.parentalcontrol

import com.mcbane23.parentalcontrol.child.UsageTracker
import com.mcbane23.parentalcontrol.child.UsageTracker.UsageEvent
import com.mcbane23.parentalcontrol.data.AppGroup
import com.mcbane23.parentalcontrol.data.AppGroups
import com.mcbane23.parentalcontrol.data.AppRule
import com.mcbane23.parentalcontrol.data.BlockReason
import com.mcbane23.parentalcontrol.data.ChildRules
import com.mcbane23.parentalcontrol.data.ExtraTime
import com.mcbane23.parentalcontrol.data.RuleEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsageAndRulesTest {
    private val resumed = 1
    private val paused = 2
    private val screenOff = 16

    @Test
    fun sumsResumeToPausePerPackage() {
        val events = listOf(
            UsageEvent(resumed, "a", "Main", 1_000),
            UsageEvent(paused, "a", "Main", 4_000),
            UsageEvent(resumed, "b", "Main", 4_000),
            UsageEvent(paused, "b", "Main", 5_000),
            UsageEvent(resumed, "a", "Main", 5_000),
            UsageEvent(paused, "a", "Main", 7_000),
        )
        assertEquals(mapOf("a" to 5_000L, "b" to 1_000L), UsageTracker.sumForeground(events, now = 10_000))
    }

    @Test
    fun appStillOpenCountsUntilNow() {
        val events = listOf(UsageEvent(resumed, "a", "Main", 2_000))
        assertEquals(mapOf("a" to 8_000L), UsageTracker.sumForeground(events, now = 10_000))
    }

    @Test
    fun screenOffStopsTheClock() {
        val events = listOf(
            UsageEvent(resumed, "a", "Main", 1_000),
            UsageEvent(screenOff, "android", "", 3_000),
        )
        assertEquals(mapOf("a" to 2_000L), UsageTracker.sumForeground(events, now = 60_000))
    }

    @Test
    fun pauseWithoutResumeIsIgnored() {
        val events = listOf(UsageEvent(paused, "a", "Main", 3_000))
        assertEquals(emptyMap<String, Long>(), UsageTracker.sumForeground(events, now = 10_000))
    }

    private val min = 60_000L

    @Test
    fun blockedAppIsBlockedEvenWithNoUsage() {
        val rules = ChildRules(apps = mapOf("a" to AppRule(blocked = true)))
        assertEquals(BlockReason.BLOCKED, RuleEngine.check("a", rules, emptyMap(), setOf("a", "b")))
        assertNull(RuleEngine.check("b", rules, emptyMap(), setOf("a", "b")))
    }

    @Test
    fun appLimitAppliesOnlyToThatApp() {
        val rules = ChildRules(apps = mapOf("a" to AppRule(limitMinutes = 10)))
        val usage = mapOf("a" to 10 * min, "b" to 50 * min)
        assertEquals(BlockReason.APP_LIMIT, RuleEngine.check("a", rules, usage, setOf("a", "b")))
        assertNull(RuleEngine.check("b", rules, usage, setOf("a", "b")))
        assertNull(RuleEngine.check("a", rules, mapOf("a" to 9 * min), setOf("a", "b")))
    }

    @Test
    fun dailyLimitBlocksEveryCountedApp() {
        val rules = ChildRules(dailyLimitMinutes = 60)
        val counted = setOf("a", "b")
        assertEquals(BlockReason.DAILY_LIMIT, RuleEngine.check("a", rules, mapOf("a" to 20 * min, "b" to 40 * min), counted))
        assertNull(RuleEngine.check("a", rules, mapOf("a" to 20 * min, "b" to 39 * min), counted))
        // Time in an app that is not counted, such as the home screen, does not use the limit up.
        assertNull(RuleEngine.check("a", rules, mapOf("a" to 20 * min, "home" to 90 * min), counted))
    }

    private val school = AppGroup("g1", "School", limitMinutes = 120)
    private val grouped = ChildRules(
        dailyLimitMinutes = 60,
        groups = listOf(school),
        apps = mapOf(
            "math" to AppRule(group = "g1"),
            "books" to AppRule(group = "g1"),
            "phone" to AppRule(group = AppGroups.ALWAYS),
            "old" to AppRule(group = "deleted"),
        ),
    )
    private val all = setOf("game", "video", "math", "books", "phone", "old")

    @Test
    fun eachGroupHasItsOwnTime() {
        // The default group is used up, the school group is not.
        val usage = mapOf("game" to 40 * min, "video" to 20 * min, "math" to 30 * min)
        assertEquals(BlockReason.DAILY_LIMIT, RuleEngine.check("game", grouped, usage, all))
        assertNull(RuleEngine.check("math", grouped, usage, all))
        assertNull(RuleEngine.check("books", grouped, usage, all))

        // And the other way round.
        val studied = mapOf("game" to 10 * min, "math" to 70 * min, "books" to 50 * min)
        assertEquals(BlockReason.GROUP_LIMIT, RuleEngine.check("math", grouped, studied, all))
        assertEquals(BlockReason.GROUP_LIMIT, RuleEngine.check("books", grouped, studied, all))
        assertNull(RuleEngine.check("game", grouped, studied, all))
    }

    @Test
    fun alwaysAllowedAppsHaveNoSharedLimitAndUseNoneUp() {
        val usage = mapOf("phone" to 300 * min, "game" to 59 * min, "math" to 119 * min)
        assertNull(RuleEngine.check("phone", grouped, usage, all))
        assertNull(RuleEngine.check("game", grouped, usage, all))
        assertNull(RuleEngine.check("math", grouped, usage, all))
    }

    @Test
    fun blockAndOwnLimitStillApplyInsideAGroup() {
        val rules = grouped.copy(
            apps = grouped.apps + mapOf(
                "math" to AppRule(group = "g1", limitMinutes = 15),
                "phone" to AppRule(group = AppGroups.ALWAYS, blocked = true),
            ),
        )
        assertEquals(BlockReason.APP_LIMIT, RuleEngine.check("math", rules, mapOf("math" to 15 * min), all))
        assertEquals(BlockReason.BLOCKED, RuleEngine.check("phone", rules, emptyMap(), all))
    }

    @Test
    fun appOfADeletedGroupIsBackInTheDefaultGroup() {
        assertNull(RuleEngine.groupOf("old", grouped))
        assertNull(RuleEngine.groupOf("game", grouped))
        assertEquals("g1", RuleEngine.groupOf("math", grouped))
        assertEquals(AppGroups.ALWAYS, RuleEngine.groupOf("phone", grouped))
        val usage = mapOf("old" to 60 * min)
        assertEquals(BlockReason.DAILY_LIMIT, RuleEngine.check("game", grouped, usage, all))
    }

    @Test
    fun groupUsageAddsUpPerGroupAndListsEmptyGroups() {
        val usage = mapOf("game" to 5 * min, "old" to 2 * min, "phone" to 7 * min, "home" to 99 * min)
        assertEquals(
            mapOf(null to 7 * min, "g1" to 0L, AppGroups.ALWAYS to 7 * min),
            RuleEngine.groupUsage(grouped, usage, all),
        )
    }

    @Test
    fun pickingAppsForAGroupMovesOnlyWhatChanged() {
        // "math" stays, "books" is unticked, "game" and the always allowed "phone" are ticked.
        assertEquals(
            mapOf("game" to "g1", "books" to null, "phone" to "g1"),
            AppGroups.membershipChanges("g1", setOf("math", "game", "phone"), all, grouped),
        )
        assertEquals(emptyMap<String, String?>(), AppGroups.membershipChanges("g1", setOf("math", "books"), all, grouped))
        assertEquals(
            mapOf("game" to AppGroups.ALWAYS, "phone" to null),
            AppGroups.membershipChanges(AppGroups.ALWAYS, setOf("game"), all, grouped),
        )
    }

    @Test
    fun nothingIsTakenOutOfTheDefaultGroupByUnticking() {
        // "game", "video" and "old" are in the default group; leaving them unticked changes nothing.
        assertEquals(mapOf("math" to null), AppGroups.membershipChanges(null, setOf("math"), all, grouped))
    }

    @Test
    fun groupsAreListedFromTheSmallestLimit() {
        val groups = listOf(AppGroup("a", "Zebra", 120), AppGroup("b", "apple", 120), AppGroup("c", "Short", 30))
        assertEquals(listOf("c", "b", "a"), AppGroups.sorted(groups).map { it.id })
    }

    @Test
    fun extraTimeCountsOnlyOnItsOwnDay() {
        val rules = ChildRules(
            dailyLimitMinutes = 60,
            groups = listOf(AppGroup("g1", "Learning", 30)),
            apps = mapOf("math" to AppRule(group = "g1"), "video" to AppRule(limitMinutes = 20)),
            extraToday = ExtraTime(
                "2026-12-10",
                mapOf(
                    ExtraTime.DEFAULT_KEY to 30,
                    ExtraTime.groupKey("g1") to ExtraTime.UNLIMITED,
                    ExtraTime.appKey("video") to 10,
                ),
            ),
        )
        val all = setOf("game", "math", "video")
        // "game" and "video" share the default group: 85 min of its 60, or of 90 today.
        val usage = mapOf("game" to 60 * min, "math" to 300 * min, "video" to 25 * min)

        val today = RuleEngine.forDay(rules, "2026-12-10")
        assertEquals(90, today.dailyLimitMinutes)
        assertNull(RuleEngine.check("game", today, usage, all))
        assertNull(RuleEngine.check("math", today, usage, all))
        assertNull(RuleEngine.check("video", today, usage, all))

        // The next day the stored limits apply again, untouched.
        val tomorrow = RuleEngine.forDay(rules, "2026-12-11")
        assertEquals(rules, tomorrow)
        assertEquals(BlockReason.DAILY_LIMIT, RuleEngine.check("game", tomorrow, usage, all))
        assertEquals(BlockReason.GROUP_LIMIT, RuleEngine.check("math", tomorrow, usage, all))
        assertEquals(BlockReason.APP_LIMIT, RuleEngine.check("video", tomorrow, usage, all))
    }

    @Test
    fun noLimitTodayLiftsTheDefaultLimit() {
        val rules = ChildRules(
            dailyLimitMinutes = 60,
            extraToday = ExtraTime("2026-12-10", mapOf(ExtraTime.DEFAULT_KEY to ExtraTime.UNLIMITED)),
        )
        assertNull(RuleEngine.forDay(rules, "2026-12-10").dailyLimitMinutes)
        assertEquals(60, RuleEngine.forDay(rules, "2026-12-11").dailyLimitMinutes)
    }

    @Test
    fun givingExtraTimeDropsWhatWasGivenOnAnotherDay() {
        val old = ExtraTime("2026-12-09", mapOf(ExtraTime.DEFAULT_KEY to 30))
        val added = ExtraTime.with(old, "2026-12-10", ExtraTime.appKey("video"), 15)
        assertEquals(ExtraTime("2026-12-10", mapOf(ExtraTime.appKey("video") to 15)), added)
        val more = ExtraTime.with(added, "2026-12-10", ExtraTime.DEFAULT_KEY, 60)
        assertEquals(2, more?.minutes?.size)
        assertEquals(15, more?.on("2026-12-10", ExtraTime.appKey("video")))
        assertNull(more?.on("2026-12-11", ExtraTime.appKey("video")))
        val back = ExtraTime.with(more, "2026-12-10", ExtraTime.DEFAULT_KEY, null)
        assertEquals(added, back)
        assertNull(ExtraTime.with(back, "2026-12-10", ExtraTime.appKey("video"), null))
    }
}

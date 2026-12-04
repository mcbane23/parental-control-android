package com.mcbane23.parentalcontrol

import com.mcbane23.parentalcontrol.data.AppGroup
import com.mcbane23.parentalcontrol.data.AppGroups
import com.mcbane23.parentalcontrol.data.AppRule
import com.mcbane23.parentalcontrol.data.Demo
import com.mcbane23.parentalcontrol.data.DeviceCheck
import com.mcbane23.parentalcontrol.data.DeviceHealth
import com.mcbane23.parentalcontrol.data.Role
import com.mcbane23.parentalcontrol.data.RuleEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoTest {
    private val now = 1_800_000_000_000L
    private val children = Demo.children(now, "2027-01-15")

    @Test
    fun familyHasOneOwnerAndDistinctMembers() {
        val members = Demo.parents + children.map { it.member }
        assertEquals(members.size, members.map { it.uid }.toSet().size)
        assertEquals(listOf(Demo.PARENT_UID), members.filter { it.owner }.map { it.uid })
        assertEquals(Demo.family.ownerUid, Demo.PARENT_UID)
        assertTrue(children.all { it.member.role == Role.CHILD })
    }

    @Test
    fun usageAddsUpAndRulesPointAtListedApps() {
        for (child in children) {
            val packages = child.apps.map { it.packageName }
            assertEquals(packages.size, packages.toSet().size)
            assertEquals(child.apps.sumOf { it.usedTodayMs }, child.status.usedTodayMs)
            assertTrue(packages.containsAll(child.rules.apps.keys))
            // Every app points at a group that exists.
            assertTrue(child.rules.apps.keys.all { RuleEngine.groupOf(it, child.rules) == child.rules.apps[it]?.group })
        }
    }

    @Test
    fun nothingIsDatedInTheFuture() {
        for (child in children) {
            assertTrue(child.status.lastSeenMillis <= now)
            assertTrue(child.location.timeMillis <= now)
            assertTrue(child.alerts.all { it.timeMillis <= now })
            assertEquals(child.alerts.sortedByDescending { it.timeMillis }, child.alerts)
        }
    }

    @Test
    fun demoShowsBothAHealthyPhoneAndOneWithAProblem() {
        assertTrue(children.any { it.status.mobileData && it.rules.pinSet })
        assertTrue(children.any { !it.status.mobileData && !it.rules.pinSet })
    }

    @Test
    fun changesKeepTheOtherRules() {
        val rules = children.first().rules
        val changed = Demo.withAppRule(rules, "com.roblox.client", AppRule(blocked = true))
        assertTrue(changed.apps.getValue("com.roblox.client").blocked)
        assertEquals(rules.apps.size + 1, changed.apps.size)
        assertEquals(rules.dailyLimitMinutes, changed.dailyLimitMinutes)

        assertFalse(Demo.withPin(rules, set = false).pinSet)
        assertTrue(Demo.withPin(Demo.withPin(rules, set = false), set = true).pinSet)
    }

    @Test
    fun demoShowsEveryKindOfGroup() {
        val rules = children.first().rules
        assertTrue(rules.dailyLimitMinutes != null && rules.groups.isNotEmpty())
        val used = rules.apps.values.map { it.group }.toSet()
        assertTrue(used.containsAll(rules.groups.map { it.id } + AppGroups.ALWAYS))
    }

    @Test
    fun groupsCanBeAddedChangedAndRemoved() {
        val rules = children.first().rules
        val group = rules.groups.first()
        val renamed = Demo.withGroup(rules, group.copy(name = "Other", limitMinutes = 5))
        assertEquals(rules.groups.size, renamed.groups.size)
        assertEquals("Other", renamed.groups.first { it.id == group.id }.name)
        assertEquals(rules.groups.size + 1, Demo.withGroup(rules, AppGroup("new", "New", 30)).groups.size)

        val removed = Demo.withoutGroup(rules, group.id)
        assertTrue(removed.groups.none { it.id == group.id })
        assertTrue(removed.apps.values.none { it.group == group.id })
        assertEquals(rules.apps.keys, removed.apps.keys)
    }

    @Test
    fun severalAppsMoveToAGroupAtOnceAndKeepTheirOtherRules() {
        val rules = children.first().rules
        val group = rules.groups.first().id
        val moved = Demo.withAppGroups(rules, mapOf("com.google.android.youtube" to group, "com.roblox.client" to group, "com.duolingo" to null))
        assertEquals(group, moved.apps.getValue("com.google.android.youtube").group)
        assertEquals(rules.apps.getValue("com.google.android.youtube").limitMinutes, moved.apps.getValue("com.google.android.youtube").limitMinutes)
        assertEquals(group, moved.apps.getValue("com.roblox.client").group)
        assertEquals(null, moved.apps.getValue("com.duolingo").group)
        assertEquals(rules.apps.getValue("com.instagram.android"), moved.apps.getValue("com.instagram.android"))
    }

    @Test
    fun demoParentHasNotificationsOnAndCanSwitchThemOff() {
        assertTrue(Demo.push.enabled)
        assertFalse(Demo.push.copy(alerts = false, unreachable = false).enabled)
        assertTrue(Demo.push.copy(alerts = false, unreachable = true).enabled)
    }

    @Test
    fun homeScreenSummariesShowOneCalmAndOneTroubledChild() {
        val summaries = Demo.summaries(children)
        assertEquals(children.map { it.member.uid }.toSet(), summaries.keys)
        val (mia, leo) = children.map { summaries.getValue(it.member.uid) }
        assertEquals("Park", mia.zone?.name)
        assertTrue(DeviceHealth.failed(mia.status!!).isEmpty())
        assertEquals(null, leo.zone)
        assertEquals(listOf(DeviceCheck.MOBILE_DATA), DeviceHealth.failed(leo.status!!))
        assertFalse(DeviceHealth.silent(leo.status!!, now))
        assertTrue(DeviceHealth.silent(leo.status!!, now + 2 * 60 * 60_000L))
    }

    @Test
    fun notificationsAreNewestFirstAndNoneComesFromASwitchedOffApp() {
        for (child in children) {
            assertTrue(child.notifications.isNotEmpty())
            assertTrue(child.notifications.all { it.timeMillis <= now })
            assertEquals(child.notifications.sortedByDescending { it.timeMillis }, child.notifications)
            assertTrue(child.notifications.none { it.packageName in child.mutedNotifications })
        }
        assertEquals(setOf("a", "b"), Demo.withMuted(setOf("a"), "b", off = true))
        assertEquals(setOf("a"), Demo.withMuted(setOf("a", "b"), "b", off = false))
    }

    @Test
    fun refreshMovesThePinAndTheClock() {
        val before = children.first().location
        val after = Demo.refreshed(before, now + 1000)
        assertEquals(now + 1000, after.timeMillis)
        assertTrue(after.latitude != before.latitude || after.longitude != before.longitude)
    }
}

package com.mcbane23.parentalcontrol

import com.mcbane23.parentalcontrol.data.AppUsage
import com.mcbane23.parentalcontrol.data.DayUsage
import com.mcbane23.parentalcontrol.data.Demo
import com.mcbane23.parentalcontrol.data.DeviceStatus
import com.mcbane23.parentalcontrol.data.UsageHistory
import com.mcbane23.parentalcontrol.data.UsageReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageHistoryTest {
    private val minute = 60_000L

    private fun status(day: String, usedMs: Long) = DeviceStatus(
        lastSeenMillis = 1,
        day = day,
        usedTodayMs = usedMs,
        usageAccess = true,
        accessibility = true,
        locationAccess = true,
        deviceAdmin = true,
        mobileData = true,
    )

    @Test
    fun yesterdaysReportDoesNotCountAsToday() {
        val old = status("2026-12-02", 106 * minute)
        assertEquals(0L, UsageHistory.statusOn(old, "2026-12-03").usedTodayMs)
        assertEquals(106 * minute, UsageHistory.statusOn(old, "2026-12-02").usedTodayMs)
        // The rest of the report, such as the permissions, still stands.
        assertEquals(old, UsageHistory.statusOn(old, "2026-12-03").copy(usedTodayMs = old.usedTodayMs))
        // A phone whose clock is already on the next day is not behind.
        assertEquals(5 * minute, UsageHistory.statusOn(status("2026-12-04", 5 * minute), "2026-12-03").usedTodayMs)
        // A phone that reported before it stored the day counts as behind.
        assertEquals(0L, UsageHistory.statusOn(status("", 5 * minute), "2026-12-03").usedTodayMs)
    }

    @Test
    fun yesterdaysAppsAreListedWithNoTimeToday() {
        val report = UsageReport(
            "2026-12-02",
            listOf(AppUsage("b", "Boosteroid", 87 * minute), AppUsage("a", "Chrome", 7 * minute), AppUsage("c", "alpha", 0)),
        )
        assertEquals(report.apps, UsageHistory.appsOn(report, "2026-12-02"))
        val today = UsageHistory.appsOn(report, "2026-12-03")
        assertEquals(listOf("alpha", "Boosteroid", "Chrome"), today.map { it.label })
        assertTrue(today.all { it.usedTodayMs == 0L })
    }

    @Test
    fun onlyUsedAppsAreStoredMostUsedFirst() {
        val apps = listOf(AppUsage("a", "A", 0), AppUsage("b", "B", minute), AppUsage("c", "C", 3 * minute))
        assertEquals(listOf("c", "b"), UsageHistory.used(apps).map { it.packageName })
        assertEquals(4 * minute, DayUsage("2026-12-02", UsageHistory.used(apps)).totalMs)
    }

    @Test
    fun daysOlderThanFiveWeeksExpire() {
        val days = listOf("2026-10-29", "2026-10-30", "2026-12-02", "2026-12-03")
        // 35 days ending on 3 December start on 30 October.
        assertEquals(listOf("2026-10-29"), UsageHistory.expired(days, "2026-12-03"))
    }

    @Test
    fun pagesAreWholeWeeksEndingToday() {
        val history = listOf(
            DayUsage("2026-11-26", listOf(AppUsage("a", "A", 9 * minute))),
            DayUsage("2026-12-02", listOf(AppUsage("a", "A", 5 * minute))),
        )
        val first = UsageHistory.page(history, "2026-12-03", 0)
        assertEquals(
            listOf("2026-11-27", "2026-11-28", "2026-11-29", "2026-11-30", "2026-12-01", "2026-12-02", "2026-12-03"),
            first.map { it.day },
        )
        assertEquals(listOf(0L, 0L, 0L, 0L, 0L, 5 * minute, 0L), first.map { it.totalMs })
        val second = UsageHistory.page(history, "2026-12-03", 1)
        assertEquals("2026-11-20", second.first().day)
        assertEquals("2026-11-26", second.last().day)
        assertEquals(9 * minute, second.last().totalMs)
        // The last page ends inside what is kept.
        val oldest = UsageHistory.page(history, "2026-12-03", UsageHistory.PAGES - 1).first().day
        assertTrue(UsageHistory.expired(listOf(oldest), "2026-12-03").isEmpty())
    }

    @Test
    fun demoHistoryCoversEveryKeptDayAndEndsWithToday() {
        for (child in Demo.children(1_800_000_000_000L, "2027-01-15")) {
            assertEquals(UsageHistory.KEEP_DAYS, child.history.size)
            assertEquals(child.history.sortedBy { it.day }, child.history)
            assertEquals(child.history.size, child.history.map { it.day }.toSet().size)
            assertEquals("2027-01-15", child.history.last().day)
            assertEquals(child.status.usedTodayMs, child.history.last().totalMs)
            assertTrue(UsageHistory.expired(child.history.map { it.day }, "2027-01-15").isEmpty())
            assertTrue(child.history.all { it.totalMs > 0 })
        }
    }
}

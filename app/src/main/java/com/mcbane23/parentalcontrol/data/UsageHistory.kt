package com.mcbane23.parentalcontrol.data

import java.time.LocalDate

/** The app list a child phone last reported, and the local date its times belong to. */
data class UsageReport(
    /** As yyyy-MM-dd. Empty when the phone has not reported yet. */
    val day: String = "",
    val apps: List<AppUsage> = emptyList(),
)

/** The time each app was used on one day. Apps that were not used are left out. */
data class DayUsage(
    /** As yyyy-MM-dd. */
    val day: String,
    /** Most used first. */
    val apps: List<AppUsage> = emptyList(),
) {
    val totalMs: Long get() = apps.sumOf { it.usedTodayMs }
}

/**
 * Usage per day, and telling today's numbers from the ones a phone reported on an earlier
 * day. Dates are yyyy-MM-dd texts, which sort in the order of the days.
 */
object UsageHistory {
    /** How many days a child phone keeps, today included. Five weeks, so five full pages. */
    const val KEEP_DAYS = 35
    const val DAYS_PER_PAGE = 7
    const val PAGES = KEEP_DAYS / DAYS_PER_PAGE

    /** Whether a report for [reportDay] still describes [today]. */
    fun isCurrent(reportDay: String, today: String): Boolean = reportDay >= today

    /**
     * [status] as it counts for [today]: a phone that last reported on an earlier day has
     * not been seen using anything today, so its time is back at zero.
     */
    fun statusOn(status: DeviceStatus, today: String): DeviceStatus =
        if (isCurrent(status.day, today)) status else status.copy(usedTodayMs = 0L)

    /** The apps of [report] with their time for [today], see [statusOn]. */
    fun appsOn(report: UsageReport, today: String): List<AppUsage> =
        if (isCurrent(report.day, today)) {
            report.apps
        } else {
            report.apps.map { it.copy(usedTodayMs = 0L) }.sortedBy { it.label.lowercase() }
        }

    /** What is stored for a day: the apps that were used, most used first. */
    fun used(apps: Collection<AppUsage>): List<AppUsage> =
        apps.filter { it.usedTodayMs > 0 }
            .sortedWith(compareByDescending<AppUsage> { it.usedTodayMs }.thenBy { it.label.lowercase() })

    /** The days among [days] that are too old to keep. */
    fun expired(days: Collection<String>, today: String): List<String> {
        val oldest = LocalDate.parse(today).minusDays(KEEP_DAYS - 1L).toString()
        return days.filter { it < oldest }
    }

    /**
     * Seven days in a row, oldest first. Page 0 ends with [today], page 1 with the day a
     * week earlier, and so on. Days nothing is known about are there with no apps.
     */
    fun page(history: Collection<DayUsage>, today: String, page: Int): List<DayUsage> {
        val byDay = history.associateBy { it.day }
        val last = LocalDate.parse(today).minusDays(page.toLong() * DAYS_PER_PAGE)
        return (DAYS_PER_PAGE - 1 downTo 0).map { back ->
            val day = last.minusDays(back.toLong()).toString()
            byDay[day] ?: DayUsage(day)
        }
    }
}

package com.mcbane23.parentalcontrol.data

import java.time.LocalDate

/** What a child phone last reported about itself. */
data class DeviceStatus(
    val lastSeenMillis: Long,
    /** Local date the usage numbers belong to, as yyyy-MM-dd. */
    val day: String,
    val usedTodayMs: Long,
    /** Whether the child phone has granted the two permissions the rules depend on. */
    val usageAccess: Boolean,
    val accessibility: Boolean,
    /** Location permission, including "Allow all the time". */
    val locationAccess: Boolean,
    /** Uninstall protection: the app is an active device admin app. */
    val deviceAdmin: Boolean,
    /** False when mobile data is switched off or flight mode is on. */
    val mobileData: Boolean,
    /** The device's own Location switch. With it off, no app can find the position. */
    val locationOn: Boolean = true,
    /** Notification access, which lets the phone pass on the notifications it receives. Optional. */
    val notificationAccess: Boolean = true,
    /** The microphone permission, which a parent needs to listen in live. Optional. */
    val microphoneAccess: Boolean = true,
    /** Battery level, 0..100, at the time of the report. Null from phones on an older app version. */
    val batteryPercent: Int? = null,
    /** Whether the phone was plugged in and charging. Null when not reported. */
    val charging: Boolean? = null,
)

data class ChildLocation(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float?,
    val timeMillis: Long,
    val batteryPercent: Int?,
)

data class AppUsage(
    val packageName: String,
    val label: String,
    val usedTodayMs: Long,
)

data class AppRule(
    val blocked: Boolean = false,
    val limitMinutes: Int? = null,
    /**
     * The [AppGroup.id] of the group this app shares its time with, [AppGroups.ALWAYS] for
     * "always allowed", or null for the default group.
     */
    val group: String? = null,
    /** Days of the week whose own limit differs from [limitMinutes], see [WeekLimit]. */
    val limitByDay: Map<Int, Int> = emptyMap(),
) {
    val weekLimit: WeekLimit get() = WeekLimit(limitMinutes, limitByDay)
}

/** Apps that share one daily limit, on top of the default group every other app is in. */
data class AppGroup(
    val id: String,
    val name: String,
    val limitMinutes: Int,
    /** Days of the week whose shared limit differs from [limitMinutes], see [WeekLimit]. */
    val limitByDay: Map<Int, Int> = emptyMap(),
) {
    val weekLimit: WeekLimit get() = WeekLimit(limitMinutes, limitByDay)
}

object AppGroups {
    /** [AppRule.group] of an app that no shared limit applies to. Never the id of a real group. */
    const val ALWAYS = "always"

    const val MAX_GROUPS = 8
    const val MAX_NAME_LENGTH = 24

    /**
     * What has to change so that exactly the [selected] apps are in [group]: apps picked from
     * elsewhere move in, and apps of the group that are no longer picked go back to the
     * default group. Nothing can be taken out of the default group this way, because there
     * is no group to send it to.
     *
     * @param group as [RuleEngine.groupOf] returns it
     * @return package name to its new [AppRule.group], only for the apps that change
     */
    fun membershipChanges(
        group: String?,
        selected: Set<String>,
        packages: Collection<String>,
        rules: ChildRules,
    ): Map<String, String?> {
        val changes = LinkedHashMap<String, String?>()
        for (pkg in packages) {
            val current = RuleEngine.groupOf(pkg, rules)
            if (pkg in selected && current != group) changes[pkg] = group
            if (pkg !in selected && current == group && group != null) changes[pkg] = null
        }
        return changes
    }

    /** Smallest limit first, so the list reads from the strictest group to the most generous. */
    fun sorted(groups: Collection<AppGroup>): List<AppGroup> =
        groups.sortedWith(compareBy<AppGroup> { it.limitMinutes }.thenBy { it.name.lowercase() }.thenBy { it.id })
}

/** The rules a parent has set for one child phone. */
data class ChildRules(
    /** The shared limit of the default group: every app that is not in another group. */
    val dailyLimitMinutes: Int? = null,
    /** Days of the week whose default group limit differs from [dailyLimitMinutes], see [WeekLimit]. */
    val dailyLimitByDay: Map<Int, Int> = emptyMap(),
    val apps: Map<String, AppRule> = emptyMap(),
    val groups: List<AppGroup> = emptyList(),
    /** Lock apps when the child switches mobile data off away from Wi-Fi. */
    val requireMobileData: Boolean = true,
    /** Salt and hash of the parent PIN, see [ParentPin]. Null until a parent sets one. */
    val pinSalt: String? = null,
    val pinHash: String? = null,
    /** How many digits the PIN has, so the PIN pad can accept it without an OK button. */
    val pinLength: Int? = null,
    /** Extra time a parent gave for one day only. Ignored on every other day. */
    val extraToday: ExtraTime? = null,
) {
    val pinSet: Boolean get() = !pinSalt.isNullOrEmpty() && !pinHash.isNullOrEmpty()

    /** The default group's limit with its days of the week. */
    val defaultLimit: WeekLimit get() = WeekLimit(dailyLimitMinutes, dailyLimitByDay)
}

/**
 * A daily limit that can differ by day of the week, for example longer at the weekend.
 * [minutes] is the limit on every day not in [byDay] (and the only one older app versions
 * know); [byDay] maps a day, 1 = Monday to 7 = Sunday, to its own minutes or [NO_LIMIT].
 * An empty [byDay] means the same limit every day, as all limits were before.
 */
data class WeekLimit(val minutes: Int?, val byDay: Map<Int, Int> = emptyMap()) {
    /** True when not every day has the same limit. */
    val varies: Boolean get() = week().distinct().size > 1

    /** The limit on [weekday] (1 = Monday), null for no limit. */
    fun on(weekday: Int): Int? {
        val own = byDay[weekday] ?: return minutes
        return own.takeIf { it != NO_LIMIT && it > 0 }
    }

    /** The limit of each day, Monday first, null for no limit. */
    fun week(): List<Int?> = DAYS.map(::on)

    companion object {
        const val NO_LIMIT = -1
        val DAYS = 1..7

        /** Day of the week of a yyyy-MM-dd date, 1 = Monday, or null if it cannot be read. */
        fun weekday(date: String): Int? = runCatching { LocalDate.parse(date).dayOfWeek.value }.getOrNull()

        /**
         * The limit for seven days, Monday first. The most common limit becomes [minutes], so
         * an older app version that only knows that one still gets the usual day's limit,
         * and only the days that differ are kept in [byDay]. Seven days without a limit is
         * no limit at all.
         */
        fun of(week: List<Int?>): WeekLimit {
            require(week.size == 7)
            val limited = week.filterNotNull()
            if (limited.isEmpty()) return WeekLimit(null)
            val counts = limited.groupingBy { it }.eachCount()
            val base = limited.first { counts[it] == counts.values.max() }
            val byDay = DAYS.filter { week[it - 1] != base }.associateWith { week[it - 1] ?: NO_LIMIT }
            return WeekLimit(base, byDay)
        }

        /** Reads [byDay] as Firestore keeps it: day number as text to minutes. */
        fun parseByDay(value: Any?): Map<Int, Int> {
            val map = value as? Map<*, *> ?: return emptyMap()
            return map.mapNotNull { (day, minutes) ->
                val d = day.toString().toIntOrNull()?.takeIf { it in DAYS } ?: return@mapNotNull null
                val m = (minutes as? Number)?.toInt()?.takeIf { it == NO_LIMIT || it > 0 } ?: return@mapNotNull null
                d to m
            }.toMap()
        }

        /** [byDay] as Firestore keeps it: map keys have to be text. */
        fun storedByDay(byDay: Map<Int, Int>): Map<String, Int> = byDay.mapKeys { it.key.toString() }
    }
}

/**
 * Extra time for one day only, on top of the limits that stay set. On any other [day] it
 * counts for nothing, so the usual limits are back the next morning without anyone changing
 * them.
 */
data class ExtraTime(
    /** The child phone's local date it is for, as yyyy-MM-dd. */
    val day: String,
    /** [ExtraTime.key] to extra minutes, or [UNLIMITED] for no limit at all that day. */
    val minutes: Map<String, Int> = emptyMap(),
) {
    /** Extra minutes for [key] on [today], [UNLIMITED], or null when there are none. */
    fun on(today: String, key: String): Int? = if (day == today) minutes[key] else null

    companion object {
        const val UNLIMITED = -1
        const val DEFAULT_KEY = "default"
        private const val APP_PREFIX = "app:"

        /** Key of a group's shared limit; [group] as [RuleEngine.groupOf] returns it. */
        fun groupKey(group: String?): String = group ?: DEFAULT_KEY

        /** Key of an app's own limit. */
        fun appKey(packageName: String): String = APP_PREFIX + packageName

        /**
         * The extra time after setting [key] to [minutes] on [today], or taking it away with
         * null. What was given for another day is dropped at the same time.
         */
        fun with(current: ExtraTime?, today: String, key: String, minutes: Int?): ExtraTime? {
            val kept = current?.takeIf { it.day == today }?.minutes.orEmpty()
            val updated = if (minutes == null) kept - key else kept + (key to minutes)
            return if (updated.isEmpty()) null else ExtraTime(today, updated)
        }

        /** [limit] with [extra] added; null (no limit) for [UNLIMITED]. */
        fun extend(limit: Int, extra: Int?): Int? = when {
            extra == null -> limit
            extra == UNLIMITED -> null
            else -> (limit + extra).coerceAtMost(MAX_DAY_MINUTES)
        }

        /** A whole day: a group limit this long can never run out. */
        const val MAX_DAY_MINUTES = 24 * 60
    }
}

enum class BlockReason { BLOCKED, APP_LIMIT, DAILY_LIMIT, GROUP_LIMIT, MOBILE_DATA_OFF }

object RuleEngine {
    /**
     * The rules with every limit set to what it is on the day of the week of [date]
     * (yyyy-MM-dd, the child phone's local date). The days of the week are gone from the
     * result, so it can be used like rules that never had any.
     */
    fun forWeekday(rules: ChildRules, date: String): ChildRules {
        val weekday = WeekLimit.weekday(date) ?: return rules
        val none = rules.dailyLimitByDay.isEmpty() && rules.groups.all { it.limitByDay.isEmpty() } &&
            rules.apps.values.all { it.limitByDay.isEmpty() }
        if (none) return rules
        return rules.copy(
            dailyLimitMinutes = rules.defaultLimit.on(weekday),
            dailyLimitByDay = emptyMap(),
            // A group has to have a limit; with none that day it gets one that cannot run out.
            groups = rules.groups.map { group ->
                if (group.limitByDay.isEmpty()) return@map group
                group.copy(limitMinutes = group.weekLimit.on(weekday) ?: ExtraTime.MAX_DAY_MINUTES, limitByDay = emptyMap())
            },
            apps = rules.apps.mapValues { (_, rule) ->
                if (rule.limitByDay.isEmpty()) return@mapValues rule
                rule.copy(limitMinutes = rule.weekLimit.on(weekday), limitByDay = emptyMap())
            },
        )
    }

    /**
     * The rules as they apply on [today]: every limit as set for that day of the week, with
     * that day's extra time added, and a limit lifted for the day gone. The stored limits are
     * not changed.
     */
    fun forDay(stored: ChildRules, today: String): ChildRules {
        val rules = forWeekday(stored, today)
        val extra = rules.extraToday?.takeIf { it.day == today && it.minutes.isNotEmpty() } ?: return rules
        return rules.copy(
            dailyLimitMinutes = rules.dailyLimitMinutes?.let {
                ExtraTime.extend(it, extra.on(today, ExtraTime.DEFAULT_KEY))
            },
            // A group has to have a limit; lifted for the day, it gets one that cannot run out.
            groups = rules.groups.map { group ->
                val limit = ExtraTime.extend(group.limitMinutes, extra.on(today, ExtraTime.groupKey(group.id)))
                group.copy(limitMinutes = limit ?: ExtraTime.MAX_DAY_MINUTES)
            },
            apps = rules.apps.mapValues { (pkg, rule) ->
                val limit = rule.limitMinutes ?: return@mapValues rule
                rule.copy(limitMinutes = ExtraTime.extend(limit, extra.on(today, ExtraTime.appKey(pkg))))
            },
        )
    }

    /**
     * The group [packageName] shares its time with: the id of one of [ChildRules.groups],
     * [AppGroups.ALWAYS], or null for the default group. An app left pointing at a group
     * that no longer exists is back in the default group.
     */
    fun groupOf(packageName: String, rules: ChildRules): String? {
        val group = rules.apps[packageName]?.group ?: return null
        return group.takeIf { it == AppGroups.ALWAYS || rules.groups.any { g -> g.id == it } }
    }

    /**
     * Time used today per group, keyed like [groupOf]. Every group is present, also with no use.
     *
     * @param counted the packages whose time counts: launchable apps minus the exempt ones
     */
    fun groupUsage(rules: ChildRules, usageMs: Map<String, Long>, counted: Collection<String>): Map<String?, Long> {
        val totals = HashMap<String?, Long>()
        totals[null] = 0L
        totals[AppGroups.ALWAYS] = 0L
        rules.groups.forEach { totals[it.id] = 0L }
        for (pkg in counted) {
            val group = groupOf(pkg, rules)
            totals[group] = (totals[group] ?: 0L) + (usageMs[pkg] ?: 0L)
        }
        return totals
    }

    /**
     * Decides whether [packageName] may be used right now. A block and the app's own limit
     * apply in every group; after that only the shared limit of the app's own group counts.
     *
     * @param usageMs time in the foreground today, per package
     * @param counted the packages whose time counts towards shared limits
     */
    fun check(
        packageName: String,
        rules: ChildRules,
        usageMs: Map<String, Long>,
        counted: Collection<String>,
    ): BlockReason? {
        val rule = rules.apps[packageName]
        if (rule?.blocked == true) return BlockReason.BLOCKED
        val appLimit = rule?.limitMinutes
        if (appLimit != null && (usageMs[packageName] ?: 0L) >= appLimit * 60_000L) {
            return BlockReason.APP_LIMIT
        }
        val group = groupOf(packageName, rules)
        if (group == AppGroups.ALWAYS) return null
        val limit = (if (group == null) rules.dailyLimitMinutes else rules.groups.first { it.id == group }.limitMinutes)
            ?: return null
        val used = counted.sumOf { if (groupOf(it, rules) == group) usageMs[it] ?: 0L else 0L }
        if (used < limit * 60_000L) return null
        return if (group == null) BlockReason.DAILY_LIMIT else BlockReason.GROUP_LIMIT
    }
}

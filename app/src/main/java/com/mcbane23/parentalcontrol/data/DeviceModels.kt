package com.mcbane23.parentalcontrol.data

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
)

/** Apps that share one daily limit, on top of the default group every other app is in. */
data class AppGroup(
    val id: String,
    val name: String,
    val limitMinutes: Int,
)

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
    val apps: Map<String, AppRule> = emptyMap(),
    val groups: List<AppGroup> = emptyList(),
    /** Lock apps when the child switches mobile data off away from Wi-Fi. */
    val requireMobileData: Boolean = true,
    /** Salt and hash of the parent PIN, see [ParentPin]. Null until a parent sets one. */
    val pinSalt: String? = null,
    val pinHash: String? = null,
    /** How many digits the PIN has, so the PIN pad can accept it without an OK button. */
    val pinLength: Int? = null,
) {
    val pinSet: Boolean get() = !pinSalt.isNullOrEmpty() && !pinHash.isNullOrEmpty()
}

enum class BlockReason { BLOCKED, APP_LIMIT, DAILY_LIMIT, GROUP_LIMIT, MOBILE_DATA_OFF }

object RuleEngine {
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

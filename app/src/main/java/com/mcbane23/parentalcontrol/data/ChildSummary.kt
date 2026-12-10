package com.mcbane23.parentalcontrol.data

/** What the parent's home screen knows about one child phone without opening it. */
data class ChildSummary(
    val status: DeviceStatus? = null,
    val location: ChildLocation? = null,
    val zones: List<Zone> = emptyList(),
    /** Newest first. */
    val alerts: List<Alert> = emptyList(),
    /** The time per app, for how far the Default group is into its limit. */
    val usage: UsageReport = UsageReport(),
    /** Null until read; only the Default limit and the groups are used here. */
    val rules: ChildRules? = null,
) {
    /** The zone the phone was last seen in, if any. */
    val zone: Zone? get() = location?.let { Zones.at(zones, it.latitude, it.longitude) }
}

/** One thing a child phone needs switched on for the rules, location and protection to work. */
enum class DeviceCheck(
    /** Name in the list of permissions. */
    val label: String,
    /** A few words for the child's card on the home screen. */
    val short: String,
    /** What is wrong and what follows from it, for the status card. */
    val problem: String,
) {
    USAGE_ACCESS(
        "Usage access",
        "Usage access is off",
        "Usage access is switched off on the child's phone, so time is not being counted.",
    ),
    ACCESSIBILITY(
        "Accessibility",
        "Rules are not applied",
        "The accessibility permission is switched off on the child's phone, so limits and blocks are not applied.",
    ),
    LOCATION_ACCESS(
        "Location, all the time",
        "Location is not allowed",
        "Location is not set to \"Allow all the time\" on the child's phone, so its position may be missing or old.",
    ),
    LOCATION_ON(
        "Location switched on",
        "Location is switched off",
        "Location is switched off in the settings of the child's phone, so its position cannot be found.",
    ),
    DEVICE_ADMIN(
        "Uninstall protection",
        "Uninstall protection is off",
        "Uninstall protection is switched off on the child's phone, so the app can be removed there.",
    ),
    MOBILE_DATA(
        "Mobile data",
        "Mobile data is off",
        "Mobile data or flight mode cuts the child's phone off when it leaves Wi-Fi.",
    ),
}

object DeviceHealth {
    fun passes(check: DeviceCheck, status: DeviceStatus): Boolean = when (check) {
        DeviceCheck.USAGE_ACCESS -> status.usageAccess
        DeviceCheck.ACCESSIBILITY -> status.accessibility
        DeviceCheck.LOCATION_ACCESS -> status.locationAccess
        DeviceCheck.LOCATION_ON -> status.locationOn
        DeviceCheck.DEVICE_ADMIN -> status.deviceAdmin
        DeviceCheck.MOBILE_DATA -> status.mobileData
    }

    /** What is switched off, most serious first. Empty when everything works. */
    fun failed(status: DeviceStatus): List<DeviceCheck> = DeviceCheck.entries.filter { !passes(it, status) }

    /** Whether the phone has been quiet for so long that what it last reported may be stale. */
    fun silent(status: DeviceStatus, nowMillis: Long): Boolean =
        status.lastSeenMillis > 0 && nowMillis - status.lastSeenMillis > AlertWatch.SILENT_MS
}

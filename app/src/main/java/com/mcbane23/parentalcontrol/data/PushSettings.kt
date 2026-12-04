package com.mcbane23.parentalcontrol.data

/** Which push notifications a parent wants on one phone. */
data class PushSettings(
    /** Alerts a child phone reports: cut off from mobile data, protection switched off, PIN. */
    val alerts: Boolean = false,
    /** A child phone that has not reported for an hour. */
    val unreachable: Boolean = false,
    /** Every notification a child phone receives, except from the apps switched off for it. */
    val childNotifications: Boolean = false,
) {
    val enabled: Boolean get() = alerts || unreachable || childNotifications
}

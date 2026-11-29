package com.mcbane23.parentalcontrol.data

/** Which push notifications a parent wants on one phone. */
data class PushSettings(
    /** Alerts a child phone reports: cut off from mobile data, protection switched off, PIN. */
    val alerts: Boolean = false,
    /** A child phone that has not reported for an hour. */
    val unreachable: Boolean = false,
) {
    val enabled: Boolean get() = alerts || unreachable
}

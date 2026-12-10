package com.mcbane23.parentalcontrol.data

/** The words of one notification on a parent's phone. */
data class AlertText(val title: String, val body: String)

/** Same wording as functions/messages.js, which sends these from a server instead. */
object AlertMessages {
    /** An alert that sat on an offline phone for longer than this says how old it is. */
    const val LATE_MS = 10 * 60_000L

    fun alert(
        type: AlertType,
        childName: String,
        atMillis: Long,
        nowMillis: Long,
        zone: String? = null,
        app: String? = null,
        word: String? = null,
        excerpt: String? = null,
        score: Int? = null,
    ): AlertText {
        val name = childName.ifBlank { "Child phone" }
        val place = zone?.takeIf { it.isNotBlank() } ?: "a zone"
        val where = app?.takeIf { it.isNotBlank() } ?: "an app"
        val (title, text) = when (type) {
            AlertType.DATA_OFF -> "mobile data was cut off" to
                "Mobile data was switched off or flight mode was on, away from Wi-Fi. Apps were locked."
            AlertType.DATA_ON -> "connected again" to
                "The phone has a connection again. Apps were unlocked."
            AlertType.ADMIN_OFF -> "uninstall protection is off" to
                "Uninstall protection was switched off. The app can now be removed from the phone."
            AlertType.GUARD_OFF -> "rules are not applied" to
                "The accessibility permission was switched off, so limits and blocked apps do not work."
            AlertType.SETTINGS_BLOCKED -> "protected settings were opened" to
                "A settings screen about Parental Control was opened and closed again."
            AlertType.PIN_WRONG -> "wrong parent PIN" to
                "The wrong PIN was entered several times."
            AlertType.PIN_USED -> "parent PIN was used" to
                "Protected settings were opened with the parent PIN."
            AlertType.ZONE_ENTER -> "arrived at $place" to
                "The phone entered the zone $place."
            AlertType.ZONE_EXIT -> "left $place" to
                "The phone left the zone $place."
            AlertType.LOCATION_OFF -> "location was switched off" to
                "Location was switched off in the phone's settings, so its position cannot be found."
            AlertType.CONTENT_WORD -> "flagged word in $where" to
                wordText(word, where, excerpt)
            AlertType.CONTENT_IMAGE -> "possible adult image in $where" to
                imageText(where, score)
            AlertType.TIME_REQUEST -> "asks for more time" to timeRequestText(app, word)
            AlertType.DATA_SWITCH_BLOCKED -> "tried to switch off mobile data" to
                "Someone tried to switch off mobile data or turn on flight mode and was asked for the parent PIN."
        }
        val age = nowMillis - atMillis
        val body = if (age > LATE_MS) "$text This happened ${ago(age)}." else text
        return AlertText("$name: $title", body)
    }

    fun alert(alert: Alert, childName: String, nowMillis: Long): AlertText = alert(
        alert.type, childName, alert.timeMillis, nowMillis, alert.zone, alert.app, alert.word, alert.excerpt, alert.score,
    )

    /** "\"porn\" appeared in Chrome: “…”." */
    fun wordText(word: String?, app: String, excerpt: String?): String {
        val what = word?.takeIf { it.isNotBlank() }?.let { "\"${it.trimEnd('*')}\"" } ?: "A word from your list"
        val quote = excerpt?.takeIf { it.isNotBlank() }?.let { ": “$it”" }.orEmpty()
        return "$what appeared in $app$quote."
    }

    /** "Time ran out for YouTube (group Games). Tap to give extra time for today." */
    fun timeRequestText(app: String?, group: String?): String {
        val what = app?.takeIf { it.isNotBlank() }?.let { "for $it" } ?: "on the phone"
        val inGroup = group?.takeIf { it.isNotBlank() }?.let { " (group $it)" }.orEmpty()
        return "Time ran out $what$inGroup. Tap to give extra time for today."
    }

    fun imageText(app: String, score: Int?): String {
        val sure = score?.let { " (the check was $it% sure)" }.orEmpty()
        return "A picture that looks like adult content was on screen in $app$sure. The picture itself is not sent."
    }

    fun unreachable(childName: String, silentMs: Long): AlertText = AlertText(
        title = "${childName.ifBlank { "Child phone" }}: phone is not reachable",
        body = "Nothing was heard from the phone since ${ago(silentMs)}. " +
            "It may be switched off, without signal or cut off from the internet.",
    )

    /** "25 minutes ago", "3 hours ago", "2 days ago". */
    fun ago(ms: Long): String {
        val minutes = Math.round(ms / 60_000.0)
        if (minutes < 60) return "$minutes minutes ago"
        val hours = Math.round(minutes / 60.0)
        if (hours < 24) return if (hours == 1L) "1 hour ago" else "$hours hours ago"
        val days = Math.round(hours / 24.0)
        return if (days == 1L) "1 day ago" else "$days days ago"
    }
}

/** What a parent's phone decides while it watches the children's phones by itself. */
object AlertWatch {
    /** A phone that reconnects after a long time does not flood the parent. */
    const val MAX_AT_ONCE = 5

    /**
     * Child phones report every 2 minutes while in use and every 15 minutes while they lie
     * idle. An hour leaves room for Android delaying the idle reports of a sleeping phone.
     */
    const val SILENT_MS = 60 * 60_000L

    /**
     * The alerts to show now: those newer than the newest one already shown, oldest first.
     *
     * @param shownUntilMillis time of the newest alert shown so far, or when watching started
     */
    fun fresh(alerts: List<Alert>, shownUntilMillis: Long): List<Alert> =
        alerts.filter { it.timeMillis > shownUntilMillis }.sortedBy { it.timeMillis }.takeLast(MAX_AT_ONCE)

    /**
     * Whether to tell the parent that a phone went quiet. Once per silence: [notifiedForMillis]
     * is the last-seen time that was already reported.
     */
    fun isNewSilence(lastSeenMillis: Long, nowMillis: Long, notifiedForMillis: Long): Boolean =
        lastSeenMillis > 0 && nowMillis - lastSeenMillis > SILENT_MS && lastSeenMillis != notifiedForMillis
}

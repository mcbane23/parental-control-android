package com.mcbane23.parentalcontrol.data

/** One notification that arrived on a child phone, as the parents see it. */
data class ChildNotification(
    val packageName: String,
    /** The app's name on the child phone. */
    val appLabel: String,
    val title: String,
    val text: String,
    val timeMillis: Long,
)

/** What parents chose about the notifications of one child phone. */
data class NotificationSettings(
    /** Package names of the apps whose notifications are not collected and not shown. */
    val muted: Set<String> = emptySet(),
)

/** The child phone keeps the notifications it last received in one list, oldest first. */
object NotificationLog {
    /** How many notifications are kept. The oldest drop off. */
    const val MAX = 200
    const val MAX_TITLE = 80
    const val MAX_TEXT = 240

    /** A parent's phone that was offline for a while does not show a flood afterwards. */
    const val MAX_AT_ONCE = 5

    /** Apps repeat a notification while they update it; the same words within this time count once. */
    const val REPEAT_MS = 10 * 60_000L

    /** Shown when a ringing phone's notification names the caller but says nothing more. */
    const val INCOMING_CALL_TEXT = "Incoming call"

    /** Phone apps whose notifications are about calls, on Samsung, Pixel and plain Android. */
    val DIALER_PACKAGES = setOf(
        "com.samsung.android.incallui",
        "com.samsung.android.dialer",
        "com.android.server.telecom",
        "com.android.phone",
        "com.android.incallui",
        "com.android.dialer",
        "com.google.android.dialer",
    )

    /**
     * Whether a notification is a phone ringing, from the dialer or a chat app's call, rather
     * than a call already in progress. Android's call style says which it is (1 incoming,
     * 3 screening, 2 ongoing). Phones that do not use it, Samsung among them, are read from
     * the rest: a call notification, or any ongoing one from the phone app, that does not
     * show a running call timer.
     */
    fun isIncomingCall(category: String?, callType: Int, fromDialer: Boolean, ongoing: Boolean, timer: Boolean): Boolean =
        when (callType) {
            1, 3 -> true
            2 -> false
            else -> !timer && (category == "call" || (fromDialer && ongoing))
        }

    /** One line, without odd spacing, and no longer than [max]. */
    fun clean(text: String?, max: Int): String {
        val line = text.orEmpty().replace(Regex("\\s+"), " ").trim()
        return if (line.length <= max) line else line.take(max - 1).trimEnd() + "…"
    }

    /**
     * [list] with [item] added at the end, or [list] itself when there is nothing to add:
     * the notification has no words, its app is switched off, or it repeats what the same
     * app said a moment ago.
     */
    fun add(list: List<ChildNotification>, item: ChildNotification, muted: Set<String>): List<ChildNotification> {
        if (item.packageName in muted) return list
        if (item.title.isEmpty() && item.text.isEmpty()) return list
        val repeated = list.any {
            it.packageName == item.packageName && it.title == item.title && it.text == item.text &&
                item.timeMillis - it.timeMillis in 0 until REPEAT_MS
        }
        if (repeated) return list
        return (list + item).takeLast(MAX)
    }

    /** Without the apps that were switched off. */
    fun visible(list: List<ChildNotification>, muted: Set<String>): List<ChildNotification> =
        if (muted.isEmpty()) list else list.filter { it.packageName !in muted }

    /**
     * The notifications to tell a parent about now: those newer than the newest one already
     * shown, oldest first.
     *
     * @param shownUntilMillis time of the newest one shown so far, or when this was switched on
     */
    fun fresh(list: List<ChildNotification>, shownUntilMillis: Long): List<ChildNotification> =
        list.filter { it.timeMillis > shownUntilMillis }.sortedBy { it.timeMillis }.takeLast(MAX_AT_ONCE)

    /** The words of the notification a parent's phone shows about [item]. */
    fun parentText(childName: String, item: ChildNotification): AlertText {
        val name = childName.ifBlank { "Child phone" }
        val app = item.appLabel.ifBlank { item.packageName }
        return if (item.title.isEmpty()) {
            AlertText("$name · $app", item.text)
        } else {
            AlertText("$name · $app", if (item.text.isEmpty()) item.title else "${item.title}: ${item.text}")
        }
    }
}

/** One app in the list where a parent switches notifications on and off per app. */
data class NotificationApp(
    val packageName: String,
    val label: String,
    /** How many of its notifications are in the list right now. */
    val count: Int,
    val muted: Boolean,
)

object NotificationApps {
    /**
     * Every app a parent can switch: the apps that sent something, the apps that are
     * switched off, and the other apps on the phone. The switched off apps come first, so a
     * parent finds them again to switch them back on; then the ones that sent the most,
     * the rest by name.
     *
     * @param installed package name to label, for the apps the phone reported
     */
    fun list(
        notifications: List<ChildNotification>,
        muted: Set<String>,
        installed: Map<String, String>,
    ): List<NotificationApp> {
        val counts = notifications.groupingBy { it.packageName }.eachCount()
        val labels = HashMap<String, String>(installed)
        notifications.forEach { if (it.appLabel.isNotBlank()) labels[it.packageName] = it.appLabel }
        return (labels.keys + muted + counts.keys)
            .map { NotificationApp(it, labels[it] ?: it, counts[it] ?: 0, it in muted) }
            .sortedWith(compareByDescending<NotificationApp> { it.muted }.thenByDescending { it.count }.thenBy { it.label.lowercase() }.thenBy { it.packageName })
    }
}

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

    /** One ring is noted once, whichever way it was seen first. */
    const val CALL_GAP_MS = 45_000L

    /** Word beginnings of the in-call screen's own labels and buttons, in English and Serbian. */
    private val CALL_SCREEN_STEMS = listOf(
        "call", "incoming", "dolazn", "poziv", "answer", "decline", "reject", "odgovor", "odbij", "swipe",
        "prevuc", "prevuć", "message", "poruk", "remind", "podset", "mute", "speaker", "zvučn", "zvucn",
        "missed", "propušt", "propust", "phone", "telefon",
    )
    private val CALL_SCREEN_WORDS = setOf("sim", "sim1", "sim2", "hd", "volte", "vowifi", "wifi", "lte", "4g", "5g")

    private fun isCallScreenLabel(line: String): Boolean =
        line.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.any { word ->
            word in CALL_SCREEN_WORDS || CALL_SCREEN_STEMS.any { word.startsWith(it) }
        }

    private val ANSWER_STEMS = listOf("answer", "accept", "odgovor", "prihvat", "javi se")
    private val DECLINE_STEMS = listOf("decline", "reject", "odbij", "odbac", "odbac")

    /**
     * Whether the phone app's screen is a call coming in: it offers both to answer and to
     * decline. A call log or a call in progress does not, so they are not taken for a ring.
     * Unlike the ringtone, this also works on a phone set to vibrate or silent.
     */
    fun isIncomingCallScreen(texts: List<String>): Boolean {
        val lower = texts.map { it.lowercase() }
        return lower.any { t -> ANSWER_STEMS.any { t.contains(it) } } && lower.any { t -> DECLINE_STEMS.any { t.contains(it) } }
    }

    /**
     * The caller as the in-call screen shows it: the first one or two lines that are not one
     * of the screen's own labels or buttons. Null when nothing like a name or number is there.
     */
    fun callerFromScreen(texts: List<String>): String? {
        val lines = texts.asSequence()
            .map { clean(it, MAX_TITLE) }
            .filter { it.length in 2..60 }
            .filterNot { isCallScreenLabel(it) }
            .filter { line -> !Regex("^\\d{1,2}:\\d{2}( ?[ap]m)?$", RegexOption.IGNORE_CASE).matches(line) }
            .distinct()
            .take(2)
            .toList()
        return lines.joinToString(" · ").ifEmpty { null }
    }

    /** One line, without odd spacing, and no longer than [max]. */
    fun clean(text: String?, max: Int): String {
        val line = text.orEmpty().replace(Regex("\\s+"), " ").trim()
        return if (line.length <= max) line else line.take(max - 1).trimEnd() + "…"
    }

    /**
     * [list] with [item] added at the end, or [list] itself when there is nothing to add:
     * the notification has no words, its app is switched off, or it repeats what the same
     * app said a moment ago. A [newMessage] is known to be a message of its own (a chat
     * notification that gained a message), so it is kept even when its words repeat.
     */
    fun add(
        list: List<ChildNotification>,
        item: ChildNotification,
        muted: Set<String>,
        newMessage: Boolean = false,
    ): List<ChildNotification> {
        if (item.packageName in muted) return list
        if (item.title.isEmpty() && item.text.isEmpty()) return list
        val repeated = !newMessage && list.any {
            it.packageName == item.packageName && it.title == item.title && it.text == item.text &&
                item.timeMillis - it.timeMillis in 0 until REPEAT_MS
        }
        if (repeated) return list
        return (list + item).takeLast(MAX)
    }

    /**
     * What a notification on the screen says, to tell an app or Android putting the same
     * notification up again (as the data usage warning does every few minutes) from a new one.
     * [messages] and [lastMessageAt] come from a chat notification's messages, so a second
     * chat message with the same words still counts as new.
     */
    data class Shown(val title: String, val text: String, val messages: Int, val lastMessageAt: Long)

    /**
     * Whether [now] only puts up again what [before] showed under the same notification, which
     * was not taken away in between. Such a repeat is not noted however much later it comes.
     */
    fun isRepost(before: Shown?, now: Shown): Boolean = before == now

    /** Whether [now] is a chat notification that gained a message since [before]. */
    fun isNewMessage(before: Shown?, now: Shown): Boolean =
        now.messages > 0 && (before == null || now.lastMessageAt != before.lastMessageAt || now.messages > before.messages)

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

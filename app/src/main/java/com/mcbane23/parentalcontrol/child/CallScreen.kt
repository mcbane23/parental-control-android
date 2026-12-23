package com.mcbane23.parentalcontrol.child

import android.content.Context
import android.telecom.TelecomManager
import com.mcbane23.parentalcontrol.data.NotificationLog

/**
 * What the phone app's screen last showed, as the accessibility service saw it. Samsung's
 * phone app does not always tell the notification listener who is calling, but its in-call
 * screen does, so a ringing phone can still be named.
 */
object CallScreen {
    private const val FRESH_MS = 15_000L

    @Volatile private var texts: List<String> = emptyList()

    @Volatile private var atMillis = 0L

    @Volatile private var dialers: Set<String>? = null

    /** The known phone apps plus this phone's default one. */
    fun dialerPackages(context: Context): Set<String> = dialers ?: (
        NotificationLog.DIALER_PACKAGES + listOfNotNull(
            runCatching { context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage }.getOrNull(),
        )
        ).also { dialers = it }

    /** Set by the notification listener while it runs: told when an incoming call screen shows. */
    @Volatile var onRinging: (() -> Unit)? = null

    fun update(seen: List<String>) {
        if (seen.isEmpty()) return
        texts = seen
        atMillis = System.currentTimeMillis()
        if (NotificationLog.isIncomingCallScreen(seen)) onRinging?.invoke()
    }

    /** The caller from the in-call screen seen in the last few seconds, if any. */
    fun caller(now: Long = System.currentTimeMillis()): String? =
        if (now - atMillis in 0..FRESH_MS) NotificationLog.callerFromScreen(texts) else null
}

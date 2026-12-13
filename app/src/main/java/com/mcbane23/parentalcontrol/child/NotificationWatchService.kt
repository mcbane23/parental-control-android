package com.mcbane23.parentalcontrol.child

import android.app.Notification
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.mcbane23.parentalcontrol.data.ChildNotification
import com.mcbane23.parentalcontrol.data.DeviceRepository
import com.mcbane23.parentalcontrol.data.NotificationLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * The notifications a child phone received, kept on the phone as well as sent to the family:
 * a notification often arrives while the phone is offline, and Firestore sends the queued
 * write once it is back online.
 */
object NotificationStore {
    private const val PREFS = "notifications"
    private const val KEY_ITEMS = "items"
    private const val KEY_MUTED = "muted"

    @Synchronized
    fun items(context: Context): List<ChildNotification> {
        val text = prefs(context).getString(KEY_ITEMS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(text)
            (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                ChildNotification(
                    packageName = item.getString("pkg"),
                    appLabel = item.optString("app"),
                    title = item.optString("title"),
                    text = item.optString("text"),
                    timeMillis = item.getLong("at"),
                )
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun save(context: Context, items: List<ChildNotification>) {
        val array = JSONArray()
        for (item in items) {
            array.put(
                JSONObject()
                    .put("pkg", item.packageName)
                    .put("app", item.appLabel)
                    .put("title", item.title)
                    .put("text", item.text)
                    .put("at", item.timeMillis),
            )
        }
        prefs(context).edit().putString(KEY_ITEMS, array.toString()).apply()
    }

    /** The apps a parent switched off, as last heard from the family. */
    fun muted(context: Context): Set<String> = prefs(context).getStringSet(KEY_MUTED, null).orEmpty().toSet()

    fun saveMuted(context: Context, muted: Set<String>) {
        prefs(context).edit().putStringSet(KEY_MUTED, muted).apply()
    }

    /** Called when the phone no longer belongs to a family. */
    fun forget(context: Context) {
        prefs(context).edit().clear().apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/**
 * Runs on a child phone once a parent has given the app notification access there. It notes
 * the app, title and text of each notification that arrives and sends the latest ones to
 * the family, leaving out the apps a parent switched off. On a parent's phone, and on a
 * phone that is not paired, it does nothing.
 */
class NotificationWatchService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private var settingsJob: Job? = null
    private var items: List<ChildNotification>? = null
    private var muted: Set<String> = emptySet()
    private var sendPending = false
    private val send = Runnable { sendNow() }

    override fun onListenerConnected() {
        muted = NotificationStore.muted(this)
        settingsJob?.cancel()
        settingsJob = scope.launch {
            // The phone may not be paired yet, or Firebase not ready: look again later. A
            // listener that fails is closed for good, so it is started again as well.
            while (isActive) {
                val paired = Alerts.paired(this@NotificationWatchService)
                if (paired != null && FirebaseApp.getApps(this@NotificationWatchService).isNotEmpty()) {
                    runCatching {
                        DeviceRepository(FirebaseFirestore.getInstance())
                            .notificationSettings(paired.first, paired.second)
                            .collect { mutedChanged(it.muted) }
                    }.onFailure { if (it is CancellationException) throw it }
                }
                delay(RETRY_MS)
            }
        }
    }

    override fun onListenerDisconnected() {
        settingsJob?.cancel()
        settingsJob = null
    }

    override fun onDestroy() {
        handler.removeCallbacks(send)
        scope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || Alerts.paired(this) == null) return
        runCatching { note(sbn) }
    }

    private fun note(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (pkg == packageName || pkg in muted) return
        val notification = sbn.notification ?: return
        val extras = notification.extras ?: return
        val incomingCall = NotificationLog.isIncomingCall(
            category = notification.category,
            callType = extras.getInt(EXTRA_CALL_TYPE, 0),
            fromDialer = pkg in dialers(),
            ongoing = sbn.isOngoing,
            timer = notification.`when` != 0L && extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER),
        )
        // Music players, downloads, calls in progress and the like are not messages to anyone,
        // and a group's summary only repeats what its own notifications already said. A phone
        // that is ringing is the exception: who is calling the child matters to a parent.
        if (!incomingCall && (sbn.isOngoing || notification.flags and Notification.FLAG_GROUP_SUMMARY != 0)) return
        // Samsung draws its call notification with a layout of its own, so the caller may be
        // only in the call style's person, the big title or the ticker.
        val title = (
            extras.getCharSequence(Notification.EXTRA_TITLE)?.takeIf { it.isNotBlank() }
                ?: if (incomingCall) {
                    callerOf(extras)
                        ?: extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.takeIf { it.isNotBlank() }
                        ?: notification.tickerText?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
            )?.toString()
        val text = (extras.getCharSequence(Notification.EXTRA_TEXT) ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
            ?.toString()
            .let { if (incomingCall && it.isNullOrBlank()) NotificationLog.INCOMING_CALL_TEXT else it }
        val item = ChildNotification(
            packageName = pkg,
            appLabel = NotificationLog.clean(labelOf(pkg), NotificationLog.MAX_TITLE),
            title = NotificationLog.clean(title, NotificationLog.MAX_TITLE),
            text = NotificationLog.clean(text, NotificationLog.MAX_TEXT),
            timeMillis = System.currentTimeMillis(),
        )
        // The content filter reads messages as they arrive, whatever the list below keeps.
        runCatching {
            ContentGuard.checkText(this, pkg, item.appLabel, listOf(title, text).filterNotNull().joinToString("\n"))
        }
        val current = loaded()
        val updated = NotificationLog.add(current, item, muted)
        if (updated === current) return
        items = updated
        NotificationStore.save(this, updated)
        sendSoon()
    }

    /** A parent switched an app off or on: what was collected from a switched-off app goes. */
    private fun mutedChanged(now: Set<String>) {
        if (now == muted) return
        muted = now
        NotificationStore.saveMuted(this, now)
        val current = loaded()
        val kept = NotificationLog.visible(current, now)
        if (kept.size == current.size) return
        items = kept
        NotificationStore.save(this, kept)
        sendSoon()
    }

    private var dialerPackages: Set<String>? = null

    /** The known phone apps plus this phone's default one. */
    private fun dialers(): Set<String> = dialerPackages ?: (
        NotificationLog.DIALER_PACKAGES + listOfNotNull(
            runCatching { getSystemService(android.telecom.TelecomManager::class.java)?.defaultDialerPackage }.getOrNull(),
        )
        ).also { dialerPackages = it }

    /** The caller's name from a call notification that gives no title of its own. */
    private fun callerOf(extras: android.os.Bundle): CharSequence? = runCatching {
        @Suppress("DEPRECATION")
        (extras.get(EXTRA_CALL_PERSON) as? android.app.Person)?.name
    }.getOrNull()

    private fun loaded(): List<ChildNotification> =
        items ?: NotificationStore.items(this).also { items = it }

    private fun labelOf(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /**
     * Several notifications in a row go out as one write. The wait starts with the first
     * of them, so a chat that never pauses is still sent.
     */
    private fun sendSoon() {
        if (sendPending) return
        sendPending = true
        handler.postDelayed(send, SEND_DELAY_MS)
    }

    private fun sendNow() {
        sendPending = false
        val (family, child) = Alerts.paired(this) ?: return
        val list = items ?: return
        runCatching {
            if (FirebaseApp.getApps(this).isEmpty()) return
            DeviceRepository(FirebaseFirestore.getInstance()).reportNotifications(family, child, list)
        }
    }

    companion object {
        private const val SEND_DELAY_MS = 15_000L
        private const val RETRY_MS = 60_000L

        // Notification.EXTRA_CALL_TYPE and EXTRA_CALL_PERSON, read by name so older phones work too.
        private const val EXTRA_CALL_TYPE = "android.callType"
        private const val EXTRA_CALL_PERSON = "android.callPerson"

        /** Whether a parent has switched on notification access for this app. */
        fun hasAccess(context: Context): Boolean =
            context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
    }
}

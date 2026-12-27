package com.mcbane23.parentalcontrol.child

import android.app.Notification
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.media.AudioManager
import android.os.Build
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
    private var lastCallAt = 0L
    private var modeListener: Any? = null
    private var callListener: Any? = null

    /** What each notification now on the screen said when it was last noted, by its key. */
    private val shown = HashMap<String, NotificationLog.Shown>()

    override fun onListenerConnected() {
        muted = NotificationStore.muted(this)
        // Notifications already on the screen were noted before this listener (re)started:
        // Android or their app putting them up again is not news.
        shown.clear()
        runCatching {
            activeNotifications?.forEach { sbn -> shownOf(sbn)?.let { shown[sbn.key] = it } }
        }
        watchRinging()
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
        stopWatchingRinging()
    }

    override fun onDestroy() {
        stopWatchingRinging()
        handler.removeCallbacksAndMessages(null)
        scope.cancel()
        super.onDestroy()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn?.key?.let { shown.remove(it) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || Alerts.paired(this) == null) return
        runCatching { note(sbn) }
        if (callListener == null) watchCallState()
        // Phones older than Android 12 cannot be told when the ringing starts: look now.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) runCatching { if (isRinging()) ringStarted() }
    }

    /**
     * Samsung's phone app does not mark its ringing notification in any way the checks in
     * [note] understand, so a ringing phone is also noticed from the sound settings: while it
     * rings, the phone is in ringtone mode. The caller then comes from the call notification
     * if it names one, or from the in-call screen.
     */
    private fun watchRinging() {
        // On vibrate or silent the phone never enters ringtone mode, but the phone app still
        // shows its incoming call screen, which the accessibility service passes on.
        CallScreen.onRinging = { handler.post { runCatching { ringStarted() } } }
        watchCallState()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || modeListener != null) return
        val audio = getSystemService(AudioManager::class.java) ?: return
        val listener = AudioManager.OnModeChangedListener { mode ->
            if (mode == AudioManager.MODE_RINGTONE) handler.post { ringStarted() }
        }
        runCatching { audio.addOnModeChangedListener(mainExecutor, listener) }.onSuccess { modeListener = listener }
    }

    /**
     * The surest sign of a ringing phone, whatever its sound setting: the phone's call state.
     * It needs the optional "Incoming calls" permission, which may come after this started,
     * so it is tried again whenever a notification arrives.
     */
    private fun watchCallState() {
        if (callListener != null) return
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) return
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return
        val telephony = getSystemService(TelephonyManager::class.java) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val listener = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        if (state == TelephonyManager.CALL_STATE_RINGING) handler.post { runCatching { ringStarted() } }
                    }
                }
                telephony.registerTelephonyCallback(mainExecutor, listener)
                callListener = listener
            } else {
                @Suppress("DEPRECATION")
                val listener = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        if (state == TelephonyManager.CALL_STATE_RINGING) handler.post { runCatching { ringStarted() } }
                    }
                }
                @Suppress("DEPRECATION")
                telephony.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
                callListener = listener
            }
        }
    }

    private fun stopWatchingCallState() {
        val listener = callListener ?: return
        callListener = null
        val telephony = getSystemService(TelephonyManager::class.java) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && listener is TelephonyCallback) {
                telephony.unregisterTelephonyCallback(listener)
            } else if (listener is PhoneStateListener) {
                @Suppress("DEPRECATION")
                telephony.listen(listener, PhoneStateListener.LISTEN_NONE)
            }
        }
    }

    private fun stopWatchingRinging() {
        CallScreen.onRinging = null
        stopWatchingCallState()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val listener = modeListener as? AudioManager.OnModeChangedListener ?: return
        modeListener = null
        runCatching { getSystemService(AudioManager::class.java)?.removeOnModeChangedListener(listener) }
    }

    private fun isRinging(): Boolean = getSystemService(AudioManager::class.java)?.mode == AudioManager.MODE_RINGTONE

    private var ringPending = false

    private fun ringStarted() {
        if (ringPending || Alerts.paired(this) == null) return
        if (System.currentTimeMillis() - lastCallAt < NotificationLog.CALL_GAP_MS) return
        ringPending = true
        // Give the phone app a moment to show who is calling, and look once more if it has not.
        handler.postDelayed({ runCatching { noteRing(lastTry = false) } }, RING_FIRST_LOOK_MS)
    }

    private fun noteRing(lastTry: Boolean) {
        if (System.currentTimeMillis() - lastCallAt < NotificationLog.CALL_GAP_MS) {
            ringPending = false
            return
        }
        val fromNotification = runCatching { activeNotifications?.toList() }.getOrNull().orEmpty()
            .filter { it.packageName != packageName && (it.packageName in dialers() || it.notification?.category == "call") }
            // Not a missed call or voicemail left over from earlier.
            .filter { it.isOngoing || System.currentTimeMillis() - it.postTime < NotificationLog.CALL_GAP_MS }
            .firstNotNullOfOrNull { sbn ->
                sbn.notification?.extras?.let { callerIn(it, sbn.notification) }?.toString()?.let { sbn.packageName to it }
            }
        val caller = fromNotification?.second ?: CallScreen.caller()
        if (caller == null && !lastTry) {
            handler.postDelayed({ runCatching { noteRing(lastTry = true) } }, RING_SECOND_LOOK_MS)
            return
        }
        ringPending = false
        val pkg = fromNotification?.first ?: defaultDialer()
        if (pkg in muted) return
        record(
            ChildNotification(
                packageName = pkg,
                appLabel = NotificationLog.clean(labelOf(pkg), NotificationLog.MAX_TITLE),
                title = NotificationLog.clean(caller, NotificationLog.MAX_TITLE),
                text = NotificationLog.INCOMING_CALL_TEXT,
                timeMillis = System.currentTimeMillis(),
            ),
            call = true,
        )
    }

    private fun defaultDialer(): String =
        runCatching { getSystemService(android.telecom.TelecomManager::class.java)?.defaultDialerPackage }.getOrNull()
            ?: "com.android.phone"

    /** Who a call notification names: its title, the call style's person, the big title or the ticker. */
    private fun callerIn(extras: android.os.Bundle, notification: Notification): CharSequence? =
        extras.getCharSequence(Notification.EXTRA_TITLE)?.takeIf { it.isNotBlank() }
            ?: callerOf(extras)
            ?: extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.takeIf { it.isNotBlank() }
            ?: notification.tickerText?.takeIf { it.isNotBlank() }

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
            if (incomingCall) callerIn(extras, notification) else extras.getCharSequence(Notification.EXTRA_TITLE)
            )?.toString()
        if (incomingCall) {
            // A ring already noted, or one that does not say who calls: the ringing watch
            // above names the caller from the in-call screen instead.
            if (System.currentTimeMillis() - lastCallAt < NotificationLog.CALL_GAP_MS) return
            if (title.isNullOrBlank()) return
        }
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
        // The same notification put up again with the same words, while it never left the
        // screen, is one notification, not a new one each time.
        var newMessage = false
        if (!incomingCall) {
            val now = NotificationLog.Shown(item.title, item.text, messageCount(extras), lastMessageAt(extras))
            val before = shown[sbn.key]
            shown[sbn.key] = now
            if (NotificationLog.isRepost(before, now)) return
            newMessage = NotificationLog.isNewMessage(before, now)
        }
        // The content filter reads messages as they arrive, whatever the list below keeps.
        runCatching {
            ContentGuard.checkText(this, pkg, item.appLabel, listOf(title, text).filterNotNull().joinToString("\n"))
        }
        record(item, call = incomingCall, newMessage = newMessage)
    }

    /** What [note] would remember of a notification, for those already on the screen. */
    private fun shownOf(sbn: StatusBarNotification): NotificationLog.Shown? {
        val extras = sbn.notification?.extras ?: return null
        val title = NotificationLog.clean(extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(), NotificationLog.MAX_TITLE)
        val text = NotificationLog.clean(
            (extras.getCharSequence(Notification.EXTRA_TEXT) ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString(),
            NotificationLog.MAX_TEXT,
        )
        return NotificationLog.Shown(title, text, messageCount(extras), lastMessageAt(extras))
    }

    @Suppress("DEPRECATION")
    private fun messages(extras: android.os.Bundle): Array<android.os.Parcelable>? =
        runCatching { extras.getParcelableArray(Notification.EXTRA_MESSAGES) }.getOrNull()

    private fun messageCount(extras: android.os.Bundle): Int = messages(extras)?.size ?: 0

    /** When a chat notification's newest message was sent, or 0 for other notifications. */
    private fun lastMessageAt(extras: android.os.Bundle): Long =
        (messages(extras)?.lastOrNull() as? android.os.Bundle)?.getLong("time", 0L) ?: 0L

    private fun record(item: ChildNotification, call: Boolean, newMessage: Boolean = false) {
        val current = loaded()
        val updated = NotificationLog.add(current, item, muted, newMessage)
        if (updated === current) return
        if (call) lastCallAt = item.timeMillis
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

    private fun dialers(): Set<String> = CallScreen.dialerPackages(this)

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
        private const val RING_FIRST_LOOK_MS = 1_500L
        private const val RING_SECOND_LOOK_MS = 3_000L

        // Notification.EXTRA_CALL_TYPE and EXTRA_CALL_PERSON, read by name so older phones work too.
        private const val EXTRA_CALL_TYPE = "android.callType"
        private const val EXTRA_CALL_PERSON = "android.callPerson"

        /** Whether a parent has switched on notification access for this app. */
        fun hasAccess(context: Context): Boolean =
            context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
    }
}

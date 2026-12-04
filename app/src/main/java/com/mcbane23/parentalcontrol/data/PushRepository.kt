package com.mcbane23.parentalcontrol.data

import android.content.Context
import android.content.SharedPreferences
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import com.mcbane23.parentalcontrol.push.AlertWatchService
import kotlinx.coroutines.tasks.await

/** What the watching service on a parent's phone needs to know. */
data class WatchConfig(
    val familyId: String,
    val uid: String,
    val settings: PushSettings,
    /** When notifications were switched on. Older alerts are not shown. */
    val sinceMillis: Long,
    /** When [PushSettings.childNotifications] was switched on. Older ones are not shown. */
    val notificationsSinceMillis: Long = sinceMillis,
)

/**
 * A parent's notification choices on this phone, and what makes the notifications arrive.
 *
 * There are two ways, chosen by [SERVER_PUSH]:
 *  - false (now): the phone watches the family's data itself with [AlertWatchService] and
 *    shows the notifications. Needs nothing on the server.
 *  - true: the phone stores its Firebase Cloud Messaging token in
 *    families/{familyId}/pushTokens/{token} -> uid, alerts, unreachable, updatedAt, and the
 *    Cloud Functions in functions/ send the notifications. Needs the Firebase Blaze plan and
 *    a deploy, see docs/push-notifications.md.
 */
class PushRepository(
    context: Context,
    private val db: FirebaseFirestore,
    private val messaging: FirebaseMessaging,
) {
    private val appContext = context.applicationContext
    private val prefs = prefs(context)

    /** What [uid] chose on this phone. Another account's choice does not carry over. */
    fun settings(uid: String): PushSettings =
        if (prefs.getString(KEY_UID, null) == uid) readSettings(prefs) else PushSettings()

    /** Stores the choice and starts or stops what delivers the notifications. */
    suspend fun save(familyId: String, uid: String, settings: PushSettings) {
        val before = this.settings(uid)
        val wasEnabled = before.enabled
        val edit = prefs.edit()
            .putString(KEY_FAMILY, familyId)
            .putString(KEY_UID, uid)
            .putBoolean(KEY_ALERTS, settings.alerts)
            .putBoolean(KEY_UNREACHABLE, settings.unreachable)
            .putBoolean(KEY_CHILD_NOTIFICATIONS, settings.childNotifications)
        if (settings.enabled && !wasEnabled) edit.putLong(KEY_SINCE, System.currentTimeMillis())
        if (settings.childNotifications && !before.childNotifications) {
            edit.putLong(KEY_NOTIFICATIONS_SINCE, System.currentTimeMillis())
        }
        edit.apply()

        if (SERVER_PUSH) {
            val token = messaging.token.await()
            val tokens = tokens(db, familyId)
            val old = prefs.getString(KEY_TOKEN, null)
            if (old != null && old != token) runCatching { tokens.document(old).delete().await() }
            // The server only knows the two kinds of alerts; the children's own notifications
            // are always watched for by this phone.
            if (settings.alerts || settings.unreachable) {
                tokens.document(token).set(fields(uid, settings)).await()
            } else {
                tokens.document(token).delete().await()
            }
            prefs.edit().putString(KEY_TOKEN, token).apply()
        }
        AlertWatchService.sync(appContext)
    }

    /** Before signing out: this phone stops receiving the family's notifications. */
    suspend fun forget() {
        val family = prefs.getString(KEY_FAMILY, null)
        val token = prefs.getString(KEY_TOKEN, null)
        prefs.edit().clear().apply()
        AlertWatchService.sync(appContext)
        if (family != null && token != null) tokens(db, family).document(token).delete().await()
    }

    companion object {
        /** See the class comment. Switch to true once the Cloud Functions are deployed. */
        const val SERVER_PUSH = false

        private const val PREFS = "push"
        private const val KEY_FAMILY = "familyId"
        private const val KEY_UID = "uid"
        private const val KEY_TOKEN = "token"
        private const val KEY_ALERTS = "alerts"
        private const val KEY_UNREACHABLE = "unreachable"
        private const val KEY_SINCE = "since"
        private const val KEY_CHILD_NOTIFICATIONS = "childNotifications"
        private const val KEY_NOTIFICATIONS_SINCE = "notificationsSince"

        /** What to watch on this phone, or null when it should not watch at all. */
        fun watchConfig(context: Context): WatchConfig? {
            val prefs = prefs(context)
            val family = prefs.getString(KEY_FAMILY, null) ?: return null
            val uid = prefs.getString(KEY_UID, null) ?: return null
            val chosen = readSettings(prefs)
            // With server push only the children's own notifications are left to watch for here.
            val settings = if (SERVER_PUSH) chosen.copy(alerts = false, unreachable = false) else chosen
            if (!settings.enabled) return null
            val now = System.currentTimeMillis()
            return WatchConfig(
                familyId = family,
                uid = uid,
                settings = settings,
                sinceMillis = prefs.getLong(KEY_SINCE, now),
                notificationsSinceMillis = prefs.getLong(KEY_NOTIFICATIONS_SINCE, now),
            )
        }

        /**
         * Firebase gave this phone a new token. Called by the messaging service, possibly
         * while the app is closed. Firestore queues the writes if the phone is offline.
         */
        fun onNewToken(context: Context, token: String) {
            if (!SERVER_PUSH) return
            val prefs = prefs(context)
            val family = prefs.getString(KEY_FAMILY, null) ?: return
            val uid = prefs.getString(KEY_UID, null) ?: return
            val settings = readSettings(prefs)
            if (!settings.enabled) return
            runCatching {
                if (FirebaseApp.getApps(context).isEmpty()) return
                if (FirebaseAuth.getInstance().currentUser?.uid != uid) return
                val tokens = tokens(FirebaseFirestore.getInstance(), family)
                val old = prefs.getString(KEY_TOKEN, null)
                if (old != null && old != token) tokens.document(old).delete()
                tokens.document(token).set(fields(uid, settings))
                prefs.edit().putString(KEY_TOKEN, token).apply()
            }
        }

        private fun prefs(context: Context): SharedPreferences =
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        private fun readSettings(prefs: SharedPreferences) = PushSettings(
            alerts = prefs.getBoolean(KEY_ALERTS, false),
            unreachable = prefs.getBoolean(KEY_UNREACHABLE, false),
            childNotifications = prefs.getBoolean(KEY_CHILD_NOTIFICATIONS, false),
        )

        private fun tokens(db: FirebaseFirestore, familyId: String): CollectionReference =
            db.collection("families").document(familyId).collection("pushTokens")

        private fun fields(uid: String, settings: PushSettings): Map<String, Any> = mapOf(
            "uid" to uid,
            "alerts" to settings.alerts,
            "unreachable" to settings.unreachable,
            "updatedAt" to FieldValue.serverTimestamp(),
        )
    }
}

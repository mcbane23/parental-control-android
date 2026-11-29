package com.mcbane23.parentalcontrol.data

import android.content.Context
import android.content.SharedPreferences
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.tasks.await

/**
 * Tells the server where to send a parent's push notifications.
 *
 * Firestore layout: families/{familyId}/pushTokens/{token} -> uid, alerts, unreachable,
 * updatedAt. The token is this phone's Firebase Cloud Messaging address. The Cloud Functions
 * in functions/ read these documents and send the notifications.
 *
 * What the parent chose is also kept on the phone, so a token that Firebase replaces later
 * can be stored again without the app being open.
 */
class PushRepository(
    context: Context,
    private val db: FirebaseFirestore,
    private val messaging: FirebaseMessaging,
) {
    private val prefs = prefs(context)

    /** What [uid] chose on this phone. Another account's choice does not carry over. */
    fun settings(uid: String): PushSettings =
        if (prefs.getString(KEY_UID, null) == uid) readSettings(prefs) else PushSettings()

    /** Stores the choice and registers this phone, or removes it when everything is off. */
    suspend fun save(familyId: String, uid: String, settings: PushSettings) {
        val token = messaging.token.await()
        val tokens = tokens(db, familyId)
        val old = prefs.getString(KEY_TOKEN, null)
        if (old != null && old != token) runCatching { tokens.document(old).delete().await() }
        if (settings.enabled) {
            tokens.document(token).set(fields(uid, settings)).await()
        } else {
            tokens.document(token).delete().await()
        }
        prefs.edit()
            .putString(KEY_FAMILY, familyId)
            .putString(KEY_UID, uid)
            .putString(KEY_TOKEN, token)
            .putBoolean(KEY_ALERTS, settings.alerts)
            .putBoolean(KEY_UNREACHABLE, settings.unreachable)
            .apply()
    }

    /** Before signing out: this phone stops receiving the family's notifications. */
    suspend fun forget() {
        val family = prefs.getString(KEY_FAMILY, null)
        val token = prefs.getString(KEY_TOKEN, null)
        prefs.edit().clear().apply()
        if (family != null && token != null) tokens(db, family).document(token).delete().await()
    }

    companion object {
        private const val PREFS = "push"
        private const val KEY_FAMILY = "familyId"
        private const val KEY_UID = "uid"
        private const val KEY_TOKEN = "token"
        private const val KEY_ALERTS = "alerts"
        private const val KEY_UNREACHABLE = "unreachable"

        /**
         * Firebase gave this phone a new token. Called by the messaging service, possibly
         * while the app is closed. Firestore queues the writes if the phone is offline.
         */
        fun onNewToken(context: Context, token: String) {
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

package com.mcbane23.parentalcontrol.child

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.mcbane23.parentalcontrol.data.Alert
import com.mcbane23.parentalcontrol.data.AlertLog
import com.mcbane23.parentalcontrol.data.AlertType
import com.mcbane23.parentalcontrol.data.DeviceRepository

/**
 * Records alerts on the child phone and sends them to the family.
 *
 * The list is kept on the phone as well, because an alert is often raised while the phone
 * is offline or from a place that has not loaded the family yet. Firestore sends the
 * queued write once the phone is back online.
 */
object Alerts {
    private const val PREFS = "guard"
    private const val KEY_FAMILY = "familyId"
    private const val KEY_CHILD = "childUid"
    private const val KEY_ALERTS = "alerts"

    /** Called once the phone knows which family it belongs to. */
    fun remember(context: Context, familyId: String, childUid: String) {
        prefs(context).edit().putString(KEY_FAMILY, familyId).putString(KEY_CHILD, childUid).apply()
    }

    /** The family and the child this phone reports as, or null when it is not paired as a child. */
    fun paired(context: Context): Pair<String, String>? {
        val prefs = prefs(context)
        val family = prefs.getString(KEY_FAMILY, null) ?: return null
        val child = prefs.getString(KEY_CHILD, null) ?: return null
        return family to child
    }

    /** Called when the phone no longer belongs to a family: nothing is reported any more. */
    fun forget(context: Context) {
        prefs(context).edit().clear().apply()
    }

    /**
     * @param zone for the zone alerts: the name of the zone
     * @param minGapMs skip the alert when the same kind was already recorded this recently
     */
    fun log(context: Context, type: AlertType, minGapMs: Long = 0L, zone: String? = null) =
        record(context, Alert(type, System.currentTimeMillis(), zone), minGapMs)

    /** An alert with more to say, such as the content alerts. A time of 0 is replaced by now. */
    fun log(context: Context, alert: Alert) =
        record(context, if (alert.timeMillis > 0) alert else alert.copy(timeMillis = System.currentTimeMillis()), 0L)

    /**
     * The child asks for more time from the block screen. False, and nothing is sent, when
     * the child already asked within [TIME_REQUEST_GAP_MS], so a parent is not flooded.
     */
    fun askForTime(context: Context, appLabel: String, groupName: String?): Boolean = record(
        context,
        Alert(AlertType.TIME_REQUEST, System.currentTimeMillis(), app = appLabel.ifBlank { null }, word = groupName),
        TIME_REQUEST_GAP_MS,
    )

    const val TIME_REQUEST_GAP_MS = 5 * 60_000L

    /** True when the alert was recorded, false when it was skipped for [minGapMs]. */
    @Synchronized
    private fun record(context: Context, alert: Alert, minGapMs: Long): Boolean {
        val prefs = prefs(context)
        val now = alert.timeMillis
        val list = AlertLog.decode(prefs.getString(KEY_ALERTS, "").orEmpty())
        val last = list.lastOrNull { it.type == alert.type }
        if (minGapMs > 0 && last != null && now - last.timeMillis in 0 until minGapMs) return false
        val updated = AlertLog.add(list, alert)
        prefs.edit().putString(KEY_ALERTS, AlertLog.encode(updated)).apply()

        val family = prefs.getString(KEY_FAMILY, null) ?: return true
        val child = prefs.getString(KEY_CHILD, null) ?: return true
        runCatching {
            if (FirebaseApp.getApps(context).isEmpty()) return true
            DeviceRepository(FirebaseFirestore.getInstance()).reportAlerts(family, child, updated)
        }
        return true
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

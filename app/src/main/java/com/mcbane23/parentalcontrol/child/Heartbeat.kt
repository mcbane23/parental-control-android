package com.mcbane23.parentalcontrol.child

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.mcbane23.parentalcontrol.data.DeviceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Tells the family that the child phone is still there while nobody uses it.
 *
 * The accessibility service reports every two minutes, but only while the screen is on: with
 * the screen off Android puts the phone to sleep and the service's own timers stop. An alarm
 * is what Android still delivers to a sleeping phone, so one is set for every quarter of an
 * hour, and each one sets the next.
 */
object Heartbeat {
    const val INTERVAL_MS = 15 * 60_000L

    /** How long one alarm may wait for the server. What is not sent by then stays queued. */
    private const val SEND_WAIT_MS = 8_000L

    /** Sets the next alarm. Safe to call repeatedly: there is only ever one. */
    fun schedule(context: Context) {
        val app = context.applicationContext
        val intent = PendingIntent.getBroadcast(
            app,
            0,
            Intent(app, HeartbeatReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        runCatching {
            app.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + INTERVAL_MS,
                intent,
            )
        }
    }

    /**
     * Sends one report and waits a moment for it to reach the server.
     *
     * @return false when this phone does not belong to a family as a child
     */
    suspend fun send(context: Context): Boolean {
        val app = context.applicationContext
        val (family, child) = Alerts.paired(app) ?: return false
        if (FirebaseApp.getApps(app).isEmpty()) return false
        runCatching {
            val snapshot = UsageTracker.snapshot(app)
            val sent = DeviceRepository(FirebaseFirestore.getInstance())
                .report(family, child, snapshot.status, snapshot.apps)
            withTimeoutOrNull(SEND_WAIT_MS) { sent.await() }
        }
        return true
    }
}

class HeartbeatReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Android keeps the phone awake until finish() is called.
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                // A phone that is no longer a child's stops here: no next alarm.
                if (Heartbeat.send(context)) Heartbeat.schedule(context)
            } finally {
                pending.finish()
            }
        }
    }
}

package com.mcbane23.parentalcontrol.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.mcbane23.parentalcontrol.MainActivity
import com.mcbane23.parentalcontrol.R
import com.mcbane23.parentalcontrol.data.PushRepository

/**
 * Receives push notifications on a parent's phone.
 *
 * While the app is closed or in the background Android shows them by itself, on the
 * "alerts" channel named in the manifest. This service only has to show the ones that
 * arrive while the app is open, and to pass on a new token.
 */
class PushService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        PushRepository.onNewToken(applicationContext, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val notification = message.notification ?: return
        PushNotifications.show(
            context = this,
            title = notification.title.orEmpty(),
            body = notification.body.orEmpty(),
            tag = message.data["tag"],
        )
    }
}

object PushNotifications {
    /** Must match the channel in the manifest and in functions/index.js. */
    const val CHANNEL_ID = "alerts"

    /** Safe to call repeatedly. Android keeps what the person changed about the channel. */
    fun ensureChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL_ID, "Alerts", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "When a child's phone is cut off or its protection is tampered with"
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** @param tag a newer notification with the same tag replaces the older one */
    fun show(context: Context, title: String, body: String, tag: String?) {
        ensureChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification))
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        manager.notify(tag ?: title, NOTIFICATION_ID, notification)
    }

    private const val NOTIFICATION_ID = 2
}

package com.mcbane23.parentalcontrol.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.graphics.Bitmap
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.mcbane23.parentalcontrol.ChildTab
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
        // Its own channel, so its sound can be changed or silenced in Android apart from the alerts.
        val child = NotificationChannel(CHILD_CHANNEL_ID, "Children's notifications", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "What arrives on a child's phone, when you switched that on"
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
        manager.createNotificationChannel(child)
    }

    /** For the notifications a child phone received and this phone passes on. */
    const val CHILD_CHANNEL_ID = "child_notifications"

    /** Says in the intent of a tapped notification which child's screen to open, and on which tab. */
    const val EXTRA_CHILD_UID = "open_child_uid"
    const val EXTRA_CHILD_TAB = "open_child_tab"
    /** The child asked for more time: open the extra time at once. */
    const val EXTRA_ASK_EXTRA = "open_ask_extra"

    /**
     * @param tag a newer notification with the same tag replaces the older one
     * @param childUid the child the notification is about: a tap opens that child's screen
     *   on [tab]. Without it a tap opens the app where it was left.
     */
    fun show(
        context: Context,
        title: String,
        body: String,
        tag: String?,
        channelId: String = CHANNEL_ID,
        childUid: String? = null,
        tab: ChildTab = ChildTab.NOTIFICATIONS,
        askExtra: Boolean = false,
        /** Shown large under the text, such as the blurred picture of a content image alert. */
        picture: Bitmap? = null,
        /** Replaces a notification that is already there without a second sound. */
        silent: Boolean = false,
    ) {
        ensureChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (childUid != null) {
            intent.putExtra(EXTRA_CHILD_UID, childUid).putExtra(EXTRA_CHILD_TAB, tab.name)
                .putExtra(EXTRA_ASK_EXTRA, askExtra)
            // Android tells pending intents apart by this address, not by the extras: without
            // it every notification would open the child of the latest one.
            intent.data = Uri.Builder().scheme("parentalcontrol").authority("child")
                .appendPath(childUid).appendPath(tab.name)
                .apply { if (askExtra) appendPath("extra") }
                .build()
        }
        val open = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification))
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(
                if (picture != null) {
                    NotificationCompat.BigPictureStyle().bigPicture(picture).setSummaryText(body)
                } else {
                    NotificationCompat.BigTextStyle().bigText(body)
                },
            )
            .apply { if (picture != null) setLargeIcon(picture) }
            .setSilent(silent)
            .setPriority(if (channelId == CHANNEL_ID) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        manager.notify(tag ?: title, NOTIFICATION_ID, notification)
    }

    private const val NOTIFICATION_ID = 2
}

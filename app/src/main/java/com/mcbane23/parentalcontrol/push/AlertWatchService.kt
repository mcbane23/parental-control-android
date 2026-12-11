package com.mcbane23.parentalcontrol.push

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.mcbane23.parentalcontrol.ChildTab
import com.mcbane23.parentalcontrol.MainActivity
import com.mcbane23.parentalcontrol.R
import com.mcbane23.parentalcontrol.data.Alert
import com.mcbane23.parentalcontrol.data.AlertMessages
import com.mcbane23.parentalcontrol.data.AlertType
import com.mcbane23.parentalcontrol.data.AlertWatch
import com.mcbane23.parentalcontrol.data.ChildNotification
import com.mcbane23.parentalcontrol.data.NotificationLog
import com.mcbane23.parentalcontrol.data.DeviceRepository
import com.mcbane23.parentalcontrol.data.FamilyRepository
import com.mcbane23.parentalcontrol.data.Member
import com.mcbane23.parentalcontrol.data.PushRepository
import com.mcbane23.parentalcontrol.data.Role
import com.mcbane23.parentalcontrol.data.WatchConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs on a parent's phone while notifications are switched on. It follows the alerts of
 * every child phone in the family and shows a notification for each new one, so nothing
 * has to run on a server. Android keeps a foreground service like this alive, at the price
 * of a small permanent notification.
 *
 * While the parent's phone is idle for a long time Android may hold back its network, and
 * a notification then arrives when the phone wakes up. Setting the app's battery use to
 * "Unrestricted" avoids most of that.
 */
class AlertWatchService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val config = PushRepository.watchConfig(this)
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    0
                },
            )
        } catch (e: Exception) {
            // Android refused to start it from the background. Opening the app starts it again.
            stopSelf()
            return START_NOT_STICKY
        }
        if (config == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Called again whenever the switches change: start over with the new choice.
        job?.cancel()
        job = scope.launch { watch(config) }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun watch(config: WatchConfig) {
        if (FirebaseApp.getApps(this).isEmpty() || FirebaseAuth.getInstance().currentUser?.uid != config.uid) {
            stopSelf()
            return
        }
        val db = FirebaseFirestore.getInstance()
        val families = FamilyRepository(FirebaseAuth.getInstance(), db)
        val devices = DeviceRepository(db)
        val children = MutableStateFlow<List<Member>>(emptyList())

        coroutineScope {
            launch {
                families.members(config.familyId)
                    .retryWhen { _, _ -> delay(RETRY_MS); true }
                    .collect { members -> children.value = members.filter { it.role == Role.CHILD } }
            }
            if (config.settings.alerts) {
                launch {
                    // A child added or removed restarts the listeners with the new list.
                    children.collectLatest { list ->
                        coroutineScope {
                            for (child in list) {
                                launch {
                                    devices.alerts(config.familyId, child.uid)
                                        .retryWhen { _, _ -> delay(RETRY_MS); true }
                                        .collect { alerts -> showNew(config, child, alerts, devices) }
                                }
                            }
                        }
                    }
                }
            }
            if (config.settings.childNotifications) {
                launch {
                    children.collectLatest { list ->
                        coroutineScope {
                            for (child in list) {
                                launch {
                                    devices.notifications(config.familyId, child.uid)
                                        .retryWhen { _, _ -> delay(RETRY_MS); true }
                                        .collect { notifications -> showNewNotifications(config, child, notifications) }
                                }
                            }
                        }
                    }
                }
            }
            if (config.settings.unreachable) {
                launch {
                    delay(FIRST_CHECK_MS)
                    while (isActive) {
                        for (child in children.value) {
                            runCatching { checkReachable(config, devices, child) }
                        }
                        delay(CHECK_MS)
                    }
                }
            }
        }
    }

    private fun showNew(config: WatchConfig, child: Member, alerts: List<Alert>, devices: DeviceRepository) {
        val prefs = prefs()
        val key = "shown_${child.uid}"
        val shownUntil = maxOf(prefs.getLong(key, 0L), config.sinceMillis)
        val fresh = AlertWatch.fresh(alerts, shownUntil)
        if (fresh.isEmpty()) return
        val now = System.currentTimeMillis()
        for (alert in fresh) {
            val text = AlertMessages.alert(alert, child.name, now)
            // Arriving at a zone replaces the note about leaving it, and the other way round.
            // Each flagged word and each app with a picture keeps a notification of its own.
            val tag = when {
                alert.zone != null -> "${child.uid}-ZONE-${alert.zone}"
                alert.type == AlertType.CONTENT_WORD -> "${child.uid}-WORD-${alert.word}-${alert.app}"
                alert.type == AlertType.CONTENT_IMAGE -> "${child.uid}-IMAGE-${alert.app}"
                // One request at a time: a new one replaces the last.
                alert.type == AlertType.TIME_REQUEST -> "${child.uid}-TIME"
                else -> "${child.uid}-${alert.type.name}"
            }
            val request = alert.type == AlertType.TIME_REQUEST
            PushNotifications.show(
                this,
                text.title,
                text.body,
                tag = tag,
                childUid = child.uid,
                // A request for time opens the child's Today tab with the extra time ready.
                tab = if (request) ChildTab.OVERVIEW else ChildTab.NOTIFICATIONS,
                askExtra = request,
            )
            if (alert.type == AlertType.CONTENT_IMAGE && alert.image != null) {
                scope.launch { addPicture(config, child, alert, devices, text.title, text.body, tag) }
            }
        }
        prefs.edit().putLong(key, fresh.last().timeMillis).apply()
    }

    /**
     * Puts the blurred picture of a content image alert into its notification, once it has
     * arrived. It is written just before the alert, so it is normally there already.
     */
    private suspend fun addPicture(
        config: WatchConfig,
        child: Member,
        alert: Alert,
        devices: DeviceRepository,
        title: String,
        body: String,
        tag: String,
    ) {
        val id = alert.image ?: return
        repeat(PICTURE_TRIES) { attempt ->
            val bytes = runCatching { devices.flaggedPicture(config.familyId, child.uid, id, alert.timeMillis) }.getOrNull()
            val bitmap = bytes?.let { withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(it, 0, it.size) } }
            if (bitmap != null) {
                PushNotifications.show(
                    this, title, body, tag = tag, childUid = child.uid, tab = ChildTab.NOTIFICATIONS,
                    picture = bitmap, silent = true,
                )
                return
            }
            if (attempt < PICTURE_TRIES - 1) delay(PICTURE_RETRY_MS)
        }
    }

    /** Passes on what the child phone received, one notification per app so the shade stays short. */
    private fun showNewNotifications(config: WatchConfig, child: Member, notifications: List<ChildNotification>) {
        val prefs = prefs()
        val key = "notified_${child.uid}"
        val shownUntil = maxOf(prefs.getLong(key, 0L), config.notificationsSinceMillis)
        val fresh = NotificationLog.fresh(notifications, shownUntil)
        if (fresh.isEmpty()) return
        for (item in fresh) {
            val text = NotificationLog.parentText(child.name, item)
            PushNotifications.show(
                this,
                text.title,
                text.body,
                tag = "${child.uid}-APP-${item.packageName}",
                channelId = PushNotifications.CHILD_CHANNEL_ID,
                childUid = child.uid,
            )
        }
        prefs.edit().putLong(key, fresh.last().timeMillis).apply()
    }

    /**
     * Asks the server, not the copy kept on this phone: otherwise a parent's phone that is
     * offline itself would call every child phone unreachable.
     */
    private suspend fun checkReachable(config: WatchConfig, devices: DeviceRepository, child: Member) {
        val lastSeen = withTimeoutOrNull(SERVER_WAIT_MS) {
            devices.lastSeenFromServer(config.familyId, child.uid)
        } ?: return
        val prefs = prefs()
        val key = "silent_${child.uid}"
        val now = System.currentTimeMillis()
        if (!AlertWatch.isNewSilence(lastSeen, now, prefs.getLong(key, 0L))) return
        val text = AlertMessages.unreachable(child.name, now - lastSeen)
        // Nothing new is in the phone's activity then: its state is on the first tab.
        PushNotifications.show(
            this,
            text.title,
            text.body,
            tag = "${child.uid}-UNREACHABLE",
            childUid = child.uid,
            tab = ChildTab.OVERVIEW,
        )
        prefs.edit().putLong(key, lastSeen).apply()
    }

    private fun prefs(): SharedPreferences = getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun buildNotification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Background service", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Stays visible while the app runs in the background"
            },
        )
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(this, R.color.notification))
            .setContentTitle(getString(R.string.service_notification_title, getString(R.string.app_name)))
            .setContentText(getString(R.string.service_notification_text))
            .setOngoing(true)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val PREFS = "watch"
        private const val CHANNEL_ID = "watch"
        private const val NOTIFICATION_ID = 3
        private const val RETRY_MS = 60_000L
        private const val FIRST_CHECK_MS = 60_000L
        private const val CHECK_MS = 10 * 60_000L
        private const val SERVER_WAIT_MS = 20_000L
        private const val PICTURE_TRIES = 3
        private const val PICTURE_RETRY_MS = 5_000L

        /**
         * Starts, restarts or stops the service so that it matches what the parent chose.
         * Safe to call anywhere, also on a child's phone, where there is nothing to watch.
         */
        fun sync(context: Context) {
            val intent = Intent(context, AlertWatchService::class.java)
            if (PushRepository.watchConfig(context) == null) {
                context.stopService(intent)
                return
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }
    }
}

package com.mcbane23.parentalcontrol.child

import com.mcbane23.parentalcontrol.ui.tr
import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.IntentFilter
import android.location.Location
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import android.os.CancellationSignal
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.mcbane23.parentalcontrol.MainActivity
import com.mcbane23.parentalcontrol.R
import com.mcbane23.parentalcontrol.push.AlertWatchService
import com.mcbane23.parentalcontrol.data.ChildLocation
import com.mcbane23.parentalcontrol.data.DeviceRepository
import com.mcbane23.parentalcontrol.data.FamilyRepository
import com.mcbane23.parentalcontrol.data.AlertType
import com.mcbane23.parentalcontrol.data.Role
import com.mcbane23.parentalcontrol.data.Zone
import com.mcbane23.parentalcontrol.data.ZoneTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Shares the child phone's position with the family, and tells the family when the phone
 * enters or leaves one of the zones a parent drew for it.
 *
 * It runs as a foreground service with a permanent notification, which is what lets
 * Android keep delivering locations while the app is not on screen. On a parent's
 * phone it stops itself straight away.
 */
class LocationService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var client: FusedLocationProviderClient
    private var started = false

    /** Whether a position was sent to the family since the service started. */
    private var published = false
    private var locating = false

    /** The phone's Location switch was flipped: say so in the notice, and look again. */
    private val switchReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!LocationPermissions.isSwitchedOn(this@LocationService)) {
                published = false
                Alerts.log(this@LocationService, AlertType.LOCATION_OFF, minGapMs = SWITCH_ALERT_GAP_MS)
            }
            showNotification()
            locateNow()
        }
    }

    private var devices: DeviceRepository? = null
    private var familyId: String? = null
    private var childUid: String? = null

    /** Null until the zones were read for the first time. */
    private var zones: List<Zone>? = null

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { publish(it) }
        }
    }

    override fun onCreate() {
        super.onCreate()
        client = LocationServices.getFusedLocationProviderClient(this)
        ContextCompat.registerReceiver(
            this,
            switchReceiver,
            IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!LocationPermissions.hasForeground(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0,
            )
        } catch (e: Exception) {
            // Android refused, for example because the app is in the background without
            // "Allow all the time". The next time the app is opened it is started again.
            stopSelf()
            return START_NOT_STICKY
        }
        if (!started) {
            started = true
            scope.launch { share() }
        } else if (!published) {
            // The app was opened again and there is still no position: look once more.
            locateNow()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(switchReceiver) }
        client.removeLocationUpdates(callback)
        scope.cancel()
        super.onDestroy()
    }

    @SuppressLint("MissingPermission") // Checked in onStartCommand.
    private suspend fun share() {
        // Wait until this phone is paired as a child. Until then there is nobody to report to.
        while (familyId == null) {
            val connected = runCatching { connect() }.getOrDefault(Connection.RETRY)
            if (connected == Connection.NOT_A_CHILD) {
                stopSelf()
                return
            }
            if (familyId == null) delay(RETRY_MS)
        }
        Alerts.remember(this, familyId!!, childUid!!)
        Heartbeat.schedule(this)
        val request = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, INTERVAL_MS)
            .setMinUpdateIntervalMillis(MIN_INTERVAL_MS)
            .build()
        scope.launch {
            devices?.zones(familyId!!, childUid!!)
                ?.retryWhen { _, _ -> delay(RETRY_MS); true }
                ?.collect { zones = it }
        }
        client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        runCatching { client.lastLocation.await() }.getOrNull()?.let { publish(it) }
        // The regular updates can take minutes to bring the first position, so ask for one now.
        locateNow()

        // A parent tapping "Refresh" writes a new request time; answer with a precise fix.
        val serviceStart = System.currentTimeMillis()
        devices?.locateRequests(familyId!!, childUid!!)
            ?.catch { }
            ?.collect { requestedAt ->
                if (requestedAt > serviceStart - STALE_REQUEST_MS) {
                    freshLocation()?.let { publish(it) }
                }
            }
    }

    /**
     * Compares a position with the zones and reports each zone that was entered or left.
     * A crossing seen for the first time is checked at once with a fresh, precise position,
     * so the alert does not wait two minutes for the next regular one.
     */
    @SuppressLint("MissingPermission") // Checked in onStartCommand.
    private fun checkZones(location: Location, mayConfirm: Boolean) {
        val list = zones ?: return
        if (System.currentTimeMillis() - location.time > ZoneTracker.MAX_AGE_MS) return
        val prefs = getSharedPreferences(ZONE_PREFS, Context.MODE_PRIVATE)
        val update = ZoneTracker.update(
            zones = list,
            states = ZoneTracker.decode(prefs.getString(KEY_ZONE_STATES, "").orEmpty()),
            latitude = location.latitude,
            longitude = location.longitude,
            accuracyMeters = if (location.hasAccuracy()) location.accuracy else null,
        )
        prefs.edit().putString(KEY_ZONE_STATES, ZoneTracker.encode(update.states)).apply()
        for (event in update.events) {
            Alerts.log(
                this,
                if (event.entered) AlertType.ZONE_ENTER else AlertType.ZONE_EXIT,
                zone = event.zone.name,
            )
        }
        if (update.needsConfirmation && mayConfirm) {
            scope.launch {
                val precise = CurrentLocationRequest.Builder()
                    .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
                    .setMaxUpdateAgeMillis(0)
                    .build()
                runCatching { client.getCurrentLocation(precise, null).await() }.getOrNull()
                    ?.let { publish(it, mayConfirm = false) }
            }
        }
    }

    private fun locateNow() {
        if (familyId == null || locating) return
        locating = true
        scope.launch {
            try {
                freshLocation()?.let { publish(it) }
            } finally {
                locating = false
            }
        }
    }

    /**
     * One position, as fresh as the phone can give. Google's location service is asked first.
     * When it has nothing, which happens on devices without GPS or with Google's location
     * accuracy switched off, Android's own providers are asked one by one.
     */
    @SuppressLint("MissingPermission") // Checked in onStartCommand.
    private suspend fun freshLocation(): Location? {
        if (!LocationPermissions.isSwitchedOn(this)) return null
        val fused = withTimeoutOrNull(FIX_TIMEOUT_MS) {
            runCatching { client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null).await() }.getOrNull()
        }
        if (fused != null) return fused
        val manager = getSystemService(LocationManager::class.java) ?: return null
        val providers = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        for (provider in providers) {
            val found = withTimeoutOrNull(FIX_TIMEOUT_MS) {
                suspendCancellableCoroutine<Location?> { continuation ->
                    val signal = CancellationSignal()
                    continuation.invokeOnCancellation { signal.cancel() }
                    runCatching {
                        LocationManagerCompat.getCurrentLocation(
                            manager,
                            provider,
                            signal,
                            ContextCompat.getMainExecutor(this@LocationService),
                        ) { location -> if (continuation.isActive) continuation.resume(location) }
                    }.onFailure { if (continuation.isActive) continuation.resume(null) }
                }
            }
            if (found != null) return found
        }
        // Better an old position than none at all.
        return providers
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    private enum class Connection { OK, RETRY, NOT_A_CHILD }

    private suspend fun connect(): Connection {
        if (FirebaseApp.getApps(this).isEmpty()) return Connection.NOT_A_CHILD
        val auth = FirebaseAuth.getInstance()
        if (auth.currentUser == null) return Connection.RETRY
        val db = FirebaseFirestore.getInstance()
        val profile = FamilyRepository(auth, db).loadProfile() ?: return Connection.RETRY
        if (profile.role != Role.CHILD) return Connection.NOT_A_CHILD
        devices = DeviceRepository(db)
        childUid = profile.uid
        familyId = profile.familyId
        return Connection.OK
    }

    private fun publish(location: Location, mayConfirm: Boolean = true) {
        val family = familyId ?: return
        val uid = childUid ?: return
        checkZones(location, mayConfirm)
        if (!published) {
            published = true
            showNotification()
        }
        val battery = getSystemService(BatteryManager::class.java)
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 }
        devices?.reportLocation(
            family,
            uid,
            ChildLocation(
                latitude = location.latitude,
                longitude = location.longitude,
                accuracyMeters = if (location.hasAccuracy()) location.accuracy else null,
                timeMillis = location.time,
                batteryPercent = battery,
            ),
        )
    }

    private fun showNotification() {
        runCatching {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
        }
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, tr("Protection", "Zaštita"), NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.service_notification_title, getString(R.string.app_name)))
            .setContentText(
                if (LocationPermissions.isSwitchedOn(this)) {
                    getString(R.string.service_notification_text)
                } else {
                    tr(
                        "Location is switched off in this phone's settings. Switch it on.",
                        "Lokacija je isključena u podešavanjima telefona. Uključi je.",
                    )
                },
            )
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "protection"
        private const val NOTIFICATION_ID = 1
        private const val INTERVAL_MS = 120_000L
        private const val MIN_INTERVAL_MS = 60_000L
        private const val RETRY_MS = 30_000L
        private const val FIX_TIMEOUT_MS = 25_000L
        private const val SWITCH_ALERT_GAP_MS = 60_000L
        private const val STALE_REQUEST_MS = 120_000L
        private const val ZONE_PREFS = "zones"
        private const val KEY_ZONE_STATES = "states"

        /** Starts sharing if the permission is there. Safe to call repeatedly. */
        fun start(context: Context) {
            if (!LocationPermissions.hasForeground(context)) return
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, LocationService::class.java))
            }
        }
    }
}

object LocationPermissions {
    fun hasForeground(context: Context): Boolean =
        granted(context, Manifest.permission.ACCESS_FINE_LOCATION) ||
            granted(context, Manifest.permission.ACCESS_COARSE_LOCATION)

    /** "Allow all the time". Needed for sharing to restart after a reboot without opening the app. */
    fun hasBackground(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            granted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    /** The phone's own Location switch, in quick settings. */
    fun isSwitchedOn(context: Context): Boolean {
        val manager = context.getSystemService(LocationManager::class.java) ?: return true
        return runCatching { LocationManagerCompat.isLocationEnabled(manager) }.getOrDefault(true)
    }

    fun hasAll(context: Context): Boolean = hasForeground(context) && hasBackground(context)

    private fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}

/**
 * After the phone reboots or the app is updated: restarts location sharing on a child's
 * phone and the watch for alerts on a parent's phone. Each does nothing on the other kind.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                LocationService.start(context)
                // Alarms do not survive a reboot. On a phone that is not a child's it stops by itself.
                Heartbeat.schedule(context)
                AlertWatchService.sync(context)
            }
        }
    }
}

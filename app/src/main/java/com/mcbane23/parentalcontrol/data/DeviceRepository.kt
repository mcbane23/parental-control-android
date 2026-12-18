package com.mcbane23.parentalcontrol.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.google.android.gms.tasks.Task
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/**
 * Usage reports written by a child phone and rules written by parents.
 *
 * Firestore layout, under families/{familyId}/devices/{childUid}:
 *  - (the document itself)  -> lastSeen, day, usedTodayMs, usageAccess, accessibility,
 *                              locationAccess, deviceAdmin, mobileData, locationOn,
 *                              notificationAccess, microphoneAccess, battery, charging
 *  - reports/flagged-N      -> at, app, jpeg (bytes): a picture sent with a content image alert,
 *                              see [FlaggedPictures]
 *  - reports/alerts         -> events: [ { type, at, zone?, app?, word?, excerpt?, score?, image? } ], the
 *                              latest alerts, oldest first
 *  - reports/usage          -> day, apps: { package: { label, ms } }
 *  - reports/history        -> days: { yyyy-MM-dd: { apps: { package: { label, ms } } } }, the
 *                              used apps of each of the last [UsageHistory.KEEP_DAYS] days
 *  - reports/location       -> lat, lng, accuracy, time, battery
 *  - reports/icons          -> icons: { package: base64 WebP }, each app's icon, small, sent once
 *                              per app by the child phone (see [com.mcbane23.parentalcontrol.child.AppIconReport])
 *  - reports/notifications  -> items: [ { pkg, app, title, text, at } ], the notifications the
 *                              phone last received, oldest first, at most [NotificationLog.MAX]
 *  - settings/locate        -> at (a parent asking for a fresh position)
 *  - settings/rules         -> dailyLimitMinutes, dailyLimitByDay: { "1".. "7": minutes or -1 },
 *                              apps: { package: { blocked, limitMinutes, group, limitByDay } },
 *                              extraToday: { day, minutes: { key: n } },
 *                              groups: { id: { name, limitMinutes, limitByDay } }, requireMobileData,
 *                              pinSalt, pinHash, pinLength
 *  - settings/zones         -> zones: [ { id, name, lat, lng, radius, shared } ], a shared zone
 *                              is on every child phone of the family with the same id
 *  - settings/notifications -> muted: [ package ], the apps whose notifications are not collected
 *  - settings/content       -> words, images (switches), list: [ word ] (missing for the default
 *                              list), see [ContentSettings]
 *  - settings/live, reports/live -> a live screenshot or listening session, see [com.mcbane23.parentalcontrol.live.LiveSignal]
 *
 * Usage and rules each live in a single document so that a sync is one write, not one per app.
 */
class DeviceRepository(private val db: FirebaseFirestore) {

    private fun device(familyId: String, childUid: String): DocumentReference =
        db.collection("families").document(familyId).collection("devices").document(childUid)

    private fun usageDoc(familyId: String, childUid: String) =
        device(familyId, childUid).collection("reports").document("usage")

    private fun historyDoc(familyId: String, childUid: String) =
        device(familyId, childUid).collection("reports").document("history")

    private fun locationDoc(familyId: String, childUid: String) =
        device(familyId, childUid).collection("reports").document("location")

    private fun iconsDoc(familyId: String, childUid: String) =
        device(familyId, childUid).collection("reports").document("icons")

    private fun locateDoc(familyId: String, childUid: String) =
        device(familyId, childUid).collection("settings").document("locate")

    private fun alertsDoc(familyId: String, childUid: String) =
        device(familyId, childUid).collection("reports").document("alerts")

    private fun zonesDoc(familyId: String, childUid: String) =
        device(familyId, childUid).collection("settings").document("zones")

    private fun rulesDoc(familyId: String, childUid: String) =
        device(familyId, childUid).collection("settings").document("rules")

    private fun notificationsDoc(familyId: String, childUid: String) =
        device(familyId, childUid).collection("reports").document("notifications")

    private fun notificationSettingsDoc(familyId: String, childUid: String) =
        device(familyId, childUid).collection("settings").document("notifications")

    /**
     * Called on the child phone. Does not wait for the server: Firestore queues the write
     * and sends it when the phone is online.
     */
    fun report(familyId: String, childUid: String, status: DeviceStatus, apps: List<AppUsage>): Task<Void> {
        val batch = db.batch()
        batch.set(
            device(familyId, childUid),
            mapOf(
                "lastSeen" to FieldValue.serverTimestamp(),
                "day" to status.day,
                "usedTodayMs" to status.usedTodayMs,
                "usageAccess" to status.usageAccess,
                "accessibility" to status.accessibility,
                "locationAccess" to status.locationAccess,
                "deviceAdmin" to status.deviceAdmin,
                "mobileData" to status.mobileData,
                "locationOn" to status.locationOn,
                "notificationAccess" to status.notificationAccess,
                "microphoneAccess" to status.microphoneAccess,
                "battery" to status.batteryPercent,
                "charging" to status.charging,
            ),
        )
        batch.set(
            usageDoc(familyId, childUid),
            mapOf(
                "day" to status.day,
                "apps" to apps.associate {
                    it.packageName to mapOf("label" to it.label, "ms" to it.usedTodayMs)
                },
            ),
        )
        // The same numbers under their date, so they are still there after midnight. Merged,
        // so the other days stay as they are.
        batch.set(historyDoc(familyId, childUid), historyFields(DayUsage(status.day, apps)), SetOptions.merge())
        return batch.commit()
    }

    private fun historyFields(day: DayUsage, expired: Collection<String> = emptyList()): Map<String, Any> {
        val days = HashMap<String, Any>()
        expired.forEach { days[it] = FieldValue.delete() }
        days[day.day] = mapOf(
            "apps" to UsageHistory.used(day.apps).associate {
                it.packageName to mapOf("label" to it.label, "ms" to it.usedTodayMs)
            },
        )
        return mapOf("days" to days)
    }

    /**
     * Called on the child phone when a new day has started: stores the final numbers of the
     * day that ended, and drops the days that are too old to keep.
     */
    suspend fun closeDay(familyId: String, childUid: String, ended: DayUsage, today: String) {
        val doc = historyDoc(familyId, childUid)
        val stored = (runCatching { doc.get().await() }.getOrNull()?.get("days") as? Map<*, *>)
            ?.keys.orEmpty().map { it.toString() }
        doc.set(historyFields(ended, UsageHistory.expired(stored, today) - ended.day), SetOptions.merge())
    }

    /** The days a child phone has stored, oldest first. */
    fun history(familyId: String, childUid: String): Flow<List<DayUsage>> =
        historyDoc(familyId, childUid).snapshots { doc ->
            val days = doc.get("days") as? Map<*, *> ?: emptyMap<Any, Any>()
            days.mapNotNull { (day, value) ->
                val fields = value as? Map<*, *> ?: return@mapNotNull null
                DayUsage(day.toString(), UsageHistory.used(parseApps(fields["apps"])))
            }.sortedBy { it.day }
        }

    private fun parseApps(value: Any?): List<AppUsage> {
        val apps = value as? Map<*, *> ?: return emptyList()
        return apps.mapNotNull { (pkg, app) ->
            val fields = app as? Map<*, *> ?: return@mapNotNull null
            AppUsage(
                packageName = pkg.toString(),
                label = fields["label"]?.toString() ?: pkg.toString(),
                usedTodayMs = (fields["ms"] as? Number)?.toLong() ?: 0L,
            )
        }
    }

    fun status(familyId: String, childUid: String): Flow<DeviceStatus?> =
        device(familyId, childUid).snapshots { doc ->
            if (!doc.exists()) return@snapshots null
            DeviceStatus(
                lastSeenMillis = doc.getTimestamp("lastSeen", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    ?.toDate()?.time ?: 0L,
                day = doc.getString("day").orEmpty(),
                usedTodayMs = doc.getLong("usedTodayMs") ?: 0L,
                usageAccess = doc.getBoolean("usageAccess") == true,
                accessibility = doc.getBoolean("accessibility") == true,
                // Phones on an older app version do not report this; do not warn about them.
                locationAccess = doc.getBoolean("locationAccess") != false,
                deviceAdmin = doc.getBoolean("deviceAdmin") != false,
                mobileData = doc.getBoolean("mobileData") != false,
                locationOn = doc.getBoolean("locationOn") != false,
                // Optional, so a phone that does not report it simply has it off.
                notificationAccess = doc.getBoolean("notificationAccess") == true,
                microphoneAccess = doc.getBoolean("microphoneAccess") == true,
                batteryPercent = doc.getLong("battery")?.toInt(),
                charging = doc.getBoolean("charging"),
            )
        }

    /**
     * When the child phone last reported, asked from the server and never from the copy on
     * this phone. 0 when it has not reported yet. Fails when this phone is offline.
     */
    suspend fun lastSeenFromServer(familyId: String, childUid: String): Long =
        device(familyId, childUid).get(Source.SERVER).await().getTimestamp("lastSeen")?.toDate()?.time ?: 0L

    /** The app list the child phone last reported, most used first. */
    fun usage(familyId: String, childUid: String): Flow<UsageReport> =
        usageDoc(familyId, childUid).snapshots { doc ->
            UsageReport(
                day = doc.getString("day").orEmpty(),
                apps = parseApps(doc.get("apps"))
                    .sortedWith(compareByDescending<AppUsage> { it.usedTodayMs }.thenBy { it.label.lowercase() }),
            )
        }

    /** Called on the child phone with the icons of apps not sent before. Merged, so the others stay. */
    fun reportIcons(familyId: String, childUid: String, icons: Map<String, String>): Task<Void> =
        iconsDoc(familyId, childUid).set(mapOf("icons" to icons), SetOptions.merge())

    /** Each app's icon as the child phone sent it, by package name. Apps without one are missing. */
    fun icons(familyId: String, childUid: String): Flow<Map<String, Bitmap>> =
        iconsDoc(familyId, childUid).snapshots { doc ->
            (doc.get("icons") as? Map<*, *>).orEmpty().mapNotNull { (pkg, value) ->
                val bytes = runCatching { Base64.decode(value as? String ?: return@mapNotNull null, Base64.NO_WRAP) }
                    .getOrNull() ?: return@mapNotNull null
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { pkg.toString() to it }
            }.toMap()
        }

    fun rules(familyId: String, childUid: String): Flow<ChildRules> =
        rulesDoc(familyId, childUid).snapshots { doc ->
            val apps = doc.get("apps") as? Map<*, *> ?: emptyMap<Any, Any>()
            val groups = doc.get("groups") as? Map<*, *> ?: emptyMap<Any, Any>()
            ChildRules(
                groups = AppGroups.sorted(
                    groups.mapNotNull { (id, value) ->
                        val fields = value as? Map<*, *> ?: return@mapNotNull null
                        val minutes = (fields["limitMinutes"] as? Number)?.toInt() ?: return@mapNotNull null
                        AppGroup(
                            id.toString(),
                            fields["name"]?.toString().orEmpty(),
                            minutes,
                            WeekLimit.parseByDay(fields["limitByDay"]),
                        )
                    },
                ),
                dailyLimitMinutes = doc.getLong("dailyLimitMinutes")?.toInt(),
                dailyLimitByDay = WeekLimit.parseByDay(doc.get("dailyLimitByDay")),
                requireMobileData = doc.getBoolean("requireMobileData") != false,
                pinSalt = doc.getString("pinSalt"),
                pinHash = doc.getString("pinHash"),
                pinLength = doc.getLong("pinLength")?.toInt(),
                extraToday = parseExtraTime(doc.get("extraToday")),
                apps = apps.mapNotNull { (pkg, value) ->
                    val fields = value as? Map<*, *> ?: return@mapNotNull null
                    pkg.toString() to AppRule(
                        blocked = fields["blocked"] == true,
                        limitMinutes = (fields["limitMinutes"] as? Number)?.toInt(),
                        group = fields["group"] as? String,
                        limitByDay = WeekLimit.parseByDay(fields["limitByDay"]),
                    )
                }.toMap(),
            )
        }

    /** Called on the child phone. Queued by Firestore when offline, like [report]. */
    fun reportLocation(familyId: String, childUid: String, location: ChildLocation) {
        locationDoc(familyId, childUid).set(
            mapOf(
                "lat" to location.latitude,
                "lng" to location.longitude,
                "accuracy" to location.accuracyMeters,
                "time" to location.timeMillis,
                "battery" to location.batteryPercent,
            ),
        )
    }

    fun location(familyId: String, childUid: String): Flow<ChildLocation?> =
        locationDoc(familyId, childUid).snapshots { doc ->
            val lat = doc.getDouble("lat")
            val lng = doc.getDouble("lng")
            if (lat == null || lng == null) return@snapshots null
            ChildLocation(
                latitude = lat,
                longitude = lng,
                accuracyMeters = doc.getDouble("accuracy")?.toFloat(),
                timeMillis = doc.getLong("time") ?: 0L,
                batteryPercent = doc.getLong("battery")?.toInt(),
            )
        }

    /** A parent asks the child phone for a fresh, precise position. */
    suspend fun requestLocation(familyId: String, childUid: String) {
        locateDoc(familyId, childUid).set(mapOf("at" to FieldValue.serverTimestamp())).await()
    }

    /** On the child phone: the time of the latest request, in milliseconds. */
    fun locateRequests(familyId: String, childUid: String): Flow<Long> =
        locateDoc(familyId, childUid).snapshots { doc ->
            doc.getTimestamp("at", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L
        }

    /** Called on the child phone with its whole alert list. Queued by Firestore when offline. */
    fun reportAlerts(familyId: String, childUid: String, alerts: List<Alert>) {
        alertsDoc(familyId, childUid).set(
            mapOf(
                "events" to alerts.map { alert ->
                    buildMap<String, Any> {
                        put("type", alert.type.name)
                        put("at", alert.timeMillis)
                        alert.zone?.let { put("zone", it) }
                        alert.app?.let { put("app", it) }
                        alert.word?.let { put("word", it) }
                        alert.excerpt?.let { put("excerpt", it) }
                        alert.score?.let { put("score", it) }
                        alert.image?.let { put("image", it) }
                    }
                },
            ),
        )
    }

    /** Called on the child phone with the picture of a flagged screen. Queued by Firestore when offline. */
    fun reportFlaggedPicture(familyId: String, childUid: String, id: String, atMillis: Long, app: String, jpeg: ByteArray) {
        device(familyId, childUid).collection("reports").document(id).set(
            mapOf("at" to atMillis, "app" to app, "jpeg" to Blob.fromBytes(jpeg)),
        )
    }

    /**
     * The picture of a content image alert, or null once a newer picture has taken its place
     * (or it never arrived).
     */
    suspend fun flaggedPicture(familyId: String, childUid: String, id: String, atMillis: Long): ByteArray? {
        val doc = device(familyId, childUid).collection("reports").document(id).get().await()
        if ((doc.get("at") as? Number)?.toLong() != atMillis) return null
        return doc.getBlob("jpeg")?.toBytes()
    }

    /** The child phone's latest alerts, newest first. */
    fun alerts(familyId: String, childUid: String): Flow<List<Alert>> =
        alertsDoc(familyId, childUid).snapshots { doc ->
            val events = doc.get("events") as? List<*> ?: emptyList<Any>()
            events.mapNotNull { value ->
                val fields = value as? Map<*, *> ?: return@mapNotNull null
                val type = AlertType.entries.firstOrNull { it.name == fields["type"] }
                val time = (fields["at"] as? Number)?.toLong()
                if (type != null && time != null) {
                    Alert(
                        type = type,
                        timeMillis = time,
                        zone = fields["zone"] as? String,
                        app = fields["app"] as? String,
                        word = fields["word"] as? String,
                        excerpt = fields["excerpt"] as? String,
                        score = (fields["score"] as? Number)?.toInt(),
                        image = fields["image"] as? String,
                    )
                } else {
                    null
                }
            }.sortedByDescending { it.timeMillis }
        }

    /** Called on the child phone with its whole list. Queued by Firestore when offline. */
    fun reportNotifications(familyId: String, childUid: String, notifications: List<ChildNotification>) {
        notificationsDoc(familyId, childUid).set(
            mapOf(
                "items" to notifications.map {
                    mapOf(
                        "pkg" to it.packageName,
                        "app" to it.appLabel,
                        "title" to it.title,
                        "text" to it.text,
                        "at" to it.timeMillis,
                    )
                },
            ),
        )
    }

    /** The notifications the child phone last received, newest first. */
    fun notifications(familyId: String, childUid: String): Flow<List<ChildNotification>> =
        notificationsDoc(familyId, childUid).snapshots { doc ->
            val items = doc.get("items") as? List<*> ?: emptyList<Any>()
            items.mapNotNull { value ->
                val fields = value as? Map<*, *> ?: return@mapNotNull null
                val pkg = fields["pkg"] as? String ?: return@mapNotNull null
                val time = (fields["at"] as? Number)?.toLong() ?: return@mapNotNull null
                ChildNotification(
                    packageName = pkg,
                    appLabel = fields["app"]?.toString().orEmpty().ifBlank { pkg },
                    title = fields["title"]?.toString().orEmpty(),
                    text = fields["text"]?.toString().orEmpty(),
                    timeMillis = time,
                )
            }.sortedByDescending { it.timeMillis }
        }

    private fun contentSettingsDoc(familyId: String, childUid: String) =
        device(familyId, childUid).collection("settings").document("content")

    /** What the content filter on the child phone looks for. A phone with no document yet uses the defaults. */
    fun contentSettings(familyId: String, childUid: String): Flow<ContentSettings> =
        contentSettingsDoc(familyId, childUid).snapshots { doc ->
            val defaults = ContentSettings()
            ContentSettings(
                words = doc.getBoolean("words") ?: defaults.words,
                images = doc.getBoolean("images") ?: defaults.images,
                customWords = (doc.get("list") as? List<*>)?.mapNotNull { it as? String },
            )
        }

    /** Saves all of it at once: it is small, and the child phone reads one document. */
    suspend fun setContentSettings(familyId: String, childUid: String, settings: ContentSettings) {
        contentSettingsDoc(familyId, childUid).set(
            mapOf(
                "words" to settings.words,
                "images" to settings.images,
                // Null removes a saved list, so the phone follows the default one again.
                "list" to (settings.customWords ?: FieldValue.delete()),
            ),
            SetOptions.merge(),
        ).await()
    }

    fun notificationSettings(familyId: String, childUid: String): Flow<NotificationSettings> =
        notificationSettingsDoc(familyId, childUid).snapshots { doc ->
            val muted = doc.get("muted") as? List<*> ?: emptyList<Any>()
            NotificationSettings(muted = muted.mapNotNull { it as? String }.toSet())
        }

    /** A parent switches the notifications of one app off or on again. */
    suspend fun setNotificationsMuted(familyId: String, childUid: String, packageName: String, muted: Boolean) {
        val change = if (muted) FieldValue.arrayUnion(packageName) else FieldValue.arrayRemove(packageName)
        notificationSettingsDoc(familyId, childUid).set(mapOf("muted" to change), SetOptions.merge()).await()
    }

    /** The zones a parent drew for this child phone, in the order they were added. */
    fun zones(familyId: String, childUid: String): Flow<List<Zone>> =
        zonesDoc(familyId, childUid).snapshots { doc ->
            val zones = doc.get("zones") as? List<*> ?: emptyList<Any>()
            zones.mapNotNull { value ->
                val fields = value as? Map<*, *> ?: return@mapNotNull null
                val id = fields["id"] as? String ?: return@mapNotNull null
                val lat = (fields["lat"] as? Number)?.toDouble() ?: return@mapNotNull null
                val lng = (fields["lng"] as? Number)?.toDouble() ?: return@mapNotNull null
                Zone(
                    id = id,
                    name = fields["name"]?.toString().orEmpty(),
                    latitude = lat,
                    longitude = lng,
                    radiusMeters = ((fields["radius"] as? Number)?.toInt() ?: Zones.DEFAULT_RADIUS)
                        .coerceIn(Zones.MIN_RADIUS, Zones.MAX_RADIUS),
                    shared = fields["shared"] == true,
                )
            }
        }

    /** Replaces the whole list: it is short, and one document keeps it one read for the child phone. */
    suspend fun setZones(familyId: String, childUid: String, zones: List<Zone>) {
        zonesDoc(familyId, childUid).set(
            mapOf(
                "zones" to zones.map {
                    mapOf(
                        "id" to it.id,
                        "name" to it.name,
                        "lat" to it.latitude,
                        "lng" to it.longitude,
                        "radius" to it.radiusMeters,
                        "shared" to it.shared,
                    )
                },
            ),
        ).await()
    }

    suspend fun setRequireMobileData(familyId: String, childUid: String, required: Boolean) {
        rulesDoc(familyId, childUid)
            .set(mapOf("requireMobileData" to required), SetOptions.merge())
            .await()
    }

    /** Stores the parent PIN as a salted hash, or removes it when [pin] is null. */
    suspend fun setPin(familyId: String, childUid: String, pin: String?) {
        val salt = pin?.let { ParentPin.newSalt() }
        val fields = mapOf(
            "pinSalt" to (salt ?: FieldValue.delete()),
            "pinHash" to (if (pin != null && salt != null) ParentPin.hash(pin, salt) else FieldValue.delete()),
            "pinLength" to (pin?.length ?: FieldValue.delete()),
        )
        rulesDoc(familyId, childUid).set(fields, SetOptions.merge()).await()
    }

    /**
     * Sets the default group's limit with its days of the week, or removes it with null.
     * Written over the old value rather than merged, so a day taken out does not linger.
     */
    suspend fun setDailyLimit(familyId: String, childUid: String, limit: WeekLimit?) {
        val byDay: Any = limit?.byDay?.takeIf { it.isNotEmpty() }?.let(WeekLimit::storedByDay) ?: FieldValue.delete()
        rulesDoc(familyId, childUid)
            .set(
                mapOf("dailyLimitMinutes" to limit?.minutes, "dailyLimitByDay" to byDay),
                SetOptions.mergeFields("dailyLimitMinutes", "dailyLimitByDay"),
            )
            .await()
    }

    /** Replaces everything set for one app: its block, own limit with its days, and group. */
    suspend fun setAppRule(familyId: String, childUid: String, packageName: String, rule: AppRule) {
        val value = mapOf(
            "blocked" to rule.blocked,
            "limitMinutes" to rule.limitMinutes,
            "group" to rule.group,
            "limitByDay" to WeekLimit.storedByDay(rule.limitByDay),
        )
        // The app's whole entry is replaced, so days taken out of its limit do not linger.
        // A field path, because package names have dots in them.
        rulesDoc(familyId, childUid)
            .set(
                mapOf("apps" to mapOf(packageName to value)),
                SetOptions.mergeFieldPaths(listOf(FieldPath.of("apps", packageName))),
            )
            .await()
    }

    /**
     * Moves several apps to other groups in one write, leaving their block and own limit
     * as they are.
     *
     * @param groups package name to its new [AppRule.group]
     */
    suspend fun setAppGroups(familyId: String, childUid: String, groups: Map<String, String?>) {
        if (groups.isEmpty()) return
        rulesDoc(familyId, childUid)
            .set(mapOf("apps" to groups.mapValues { (_, group) -> mapOf("group" to group) }), SetOptions.merge())
            .await()
    }

    /**
     * Replaces the extra time for one day as a whole, or removes it with null. Written over
     * the old value rather than merged, so minutes given on an earlier day do not linger.
     */
    suspend fun setExtraTime(familyId: String, childUid: String, extra: ExtraTime?) {
        val value: Any = extra?.let { mapOf("day" to it.day, "minutes" to it.minutes) } ?: FieldValue.delete()
        rulesDoc(familyId, childUid)
            .set(mapOf("extraToday" to value), SetOptions.mergeFields("extraToday"))
            .await()
    }

    /** Adds a group, or changes the name and limit (with its days) of the one with the same id. */
    suspend fun saveGroup(familyId: String, childUid: String, group: AppGroup) {
        val value = mapOf(
            "name" to group.name,
            "limitMinutes" to group.limitMinutes,
            "limitByDay" to WeekLimit.storedByDay(group.limitByDay),
        )
        // The group's whole entry is replaced, so days taken out of its limit do not linger.
        rulesDoc(familyId, childUid)
            .set(
                mapOf("groups" to mapOf(group.id to value)),
                SetOptions.mergeFieldPaths(listOf(FieldPath.of("groups", group.id))),
            )
            .await()
    }

    /**
     * Removes a group in one write, together with moving [members], the apps that were in
     * it, back to the default group.
     */
    suspend fun deleteGroup(familyId: String, childUid: String, groupId: String, members: Collection<String>) {
        val fields = HashMap<String, Any>()
        fields["groups"] = mapOf(groupId to FieldValue.delete())
        if (members.isNotEmpty()) fields["apps"] = members.associateWith { mapOf("group" to null) }
        rulesDoc(familyId, childUid).set(fields, SetOptions.merge()).await()
    }

    private fun <T> DocumentReference.snapshots(map: (DocumentSnapshot) -> T): Flow<T> = callbackFlow {
        val registration = addSnapshotListener { snapshot, error ->
            if (error != null) {
                close(error)
                return@addSnapshotListener
            }
            if (snapshot != null) trySend(map(snapshot))
        }
        awaitClose { registration.remove() }
    }

    private fun parseExtraTime(value: Any?): ExtraTime? {
        val fields = value as? Map<*, *> ?: return null
        val day = fields["day"] as? String ?: return null
        val minutes = (fields["minutes"] as? Map<*, *>).orEmpty().mapNotNull { (key, n) ->
            (n as? Number)?.toInt()?.let { key.toString() to it }
        }.toMap()
        return ExtraTime(day, minutes).takeIf { minutes.isNotEmpty() }
    }
}

package com.mcbane23.parentalcontrol.data

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A round area on the map, such as home or school, that a parent watches for one child phone,
 * or for every child phone of the family when it is [shared].
 */
data class Zone(
    /** Empty for a zone that has not been saved yet. */
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Int,
    /**
     * Set on every child phone of the family, with the same id. Saving or deleting it on one
     * phone does the same on all of them, and a phone paired later gets it too.
     */
    val shared: Boolean = false,
) {
    /**
     * Changes whenever the zone is moved or resized, so what the child phone remembers about
     * the old shape is dropped instead of raising a false alert.
     */
    val shapeKey: String get() = "$id@$latitude,$longitude,$radiusMeters"
}

object Zones {
    /** Smaller zones would flicker: positions from Wi-Fi and cell towers are often 50 m off. */
    const val MIN_RADIUS = 100
    const val MAX_RADIUS = 1000
    const val DEFAULT_RADIUS = 150
    const val RADIUS_STEP = 50
    const val MAX_ZONES = 10
    const val MAX_NAME_LENGTH = 30

    private const val EARTH_RADIUS_M = 6_371_000.0

    /** Distance between two points on the ground, in metres. */
    fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
        return 2 * EARTH_RADIUS_M * asin(min(1.0, sqrt(a)))
    }

    /** The zone a position lies in. Where zones overlap, the one whose centre is nearest. */
    fun at(zones: List<Zone>, latitude: Double, longitude: Double): Zone? = zones
        .map { it to distanceMeters(latitude, longitude, it.latitude, it.longitude) }
        .filter { (zone, distance) -> distance <= zone.radiusMeters }
        .minByOrNull { it.second }
        ?.first

    /** Adds [zone], or puts it in place of the zone with the same id. */
    fun upsert(zones: List<Zone>, zone: Zone): List<Zone> =
        if (zones.any { it.id == zone.id }) zones.map { if (it.id == zone.id) zone else it } else zones + zone

    /**
     * What to write on each child phone after [zone] was saved on the phone [onUid], given the
     * zones every phone of the family has now. A shared zone goes on every phone; a zone that
     * stopped being shared stays only on [onUid]. Phones whose list does not change are left out.
     */
    fun spread(all: Map<String, List<Zone>>, onUid: String, zone: Zone): ZoneSpread {
        val changes = LinkedHashMap<String, List<Zone>>()
        val full = ArrayList<String>()
        for ((uid, zones) in all + (onUid to all[onUid].orEmpty())) {
            val has = zones.any { it.id == zone.id }
            val next = when {
                uid == onUid || (zone.shared && has) -> upsert(zones, zone)
                zone.shared && zones.size < MAX_ZONES -> zones + zone
                zone.shared -> { full += uid; zones }
                has -> zones.filter { it.id != zone.id }
                else -> zones
            }
            if (next != zones) changes[uid] = next
        }
        return ZoneSpread(changes, full)
    }

    /**
     * What to write on each child phone after the zone [zoneId] was deleted on [onUid]:
     * a shared zone goes from every phone, any other only from that one.
     */
    fun removal(all: Map<String, List<Zone>>, onUid: String, zoneId: String): Map<String, List<Zone>> {
        val shared = all[onUid].orEmpty().firstOrNull { it.id == zoneId }?.shared == true
        return all.filter { (uid, zones) -> (uid == onUid || shared) && zones.any { it.id == zoneId } }
            .mapValues { (_, zones) -> zones.filter { it.id != zoneId } }
    }

    /** The shared zones found on any phone, for a phone that joins the family. */
    fun sharedOf(all: Collection<List<Zone>>): List<Zone> =
        all.flatten().filter { it.shared }.distinctBy { it.id }.take(MAX_ZONES)

    /** Names end up in notifications and in a compact list on the phone; keep them short and plain. */
    fun cleanName(name: String): String =
        name.replace(Regex("[;|\\s]+"), " ").trim().take(MAX_NAME_LENGTH)
}

/** The new zone lists by phone, and the phones that had no room for a shared zone. */
data class ZoneSpread(val changes: Map<String, List<Zone>>, val full: List<String>)

/** What the child phone remembers about one zone between two positions. */
data class ZoneState(
    val inside: Boolean,
    /** Positions in a row that disagreed with [inside]. */
    val pending: Int = 0,
)

data class ZoneEvent(val zone: Zone, val entered: Boolean)

data class ZoneUpdate(
    /** Keyed by [Zone.shapeKey]. */
    val states: Map<String, ZoneState>,
    val events: List<ZoneEvent>,
    /** A crossing was seen once and waits for a second position to confirm it. */
    val needsConfirmation: Boolean,
)

/**
 * Decides on the child phone when a zone was entered or left.
 *
 * Positions jump around, especially indoors and on devices without GPS, so a crossing only
 * counts when two positions in a row agree, and a position near the edge or too vague to
 * tell changes nothing.
 */
object ZoneTracker {
    const val CONFIRMATIONS = 2

    /** Leaving counts only this far beyond the edge, or further when the position is vague. */
    const val MIN_MARGIN_M = 30.0

    /** Older positions say where the phone was, not where it is. */
    const val MAX_AGE_MS = 5 * 60_000L

    fun update(
        zones: List<Zone>,
        states: Map<String, ZoneState>,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float?,
    ): ZoneUpdate {
        val accuracy = (accuracyMeters ?: 0f).toDouble()
        val next = HashMap<String, ZoneState>()
        val events = ArrayList<ZoneEvent>()
        var unsure = false
        for (zone in zones) {
            val key = zone.shapeKey
            val before = states[key]
            val distance = Zones.distanceMeters(latitude, longitude, zone.latitude, zone.longitude)
            val seen: Boolean? = when {
                distance > zone.radiusMeters + maxOf(MIN_MARGIN_M, accuracy) -> false
                distance <= zone.radiusMeters && accuracy <= zone.radiusMeters -> true
                else -> null
            }
            when {
                // A new or changed zone: note where the phone is, without an alert.
                before == null -> if (seen != null) next[key] = ZoneState(seen)
                seen == null || seen == before.inside -> next[key] = before.copy(pending = 0)
                before.pending + 1 >= CONFIRMATIONS -> {
                    next[key] = ZoneState(seen)
                    events += ZoneEvent(zone, entered = seen)
                }
                else -> {
                    next[key] = before.copy(pending = before.pending + 1)
                    unsure = true
                }
            }
        }
        return ZoneUpdate(next, events, unsure)
    }

    fun encode(states: Map<String, ZoneState>): String =
        states.entries.joinToString(";") { (key, s) -> "$key|${if (s.inside) 1 else 0}|${s.pending}" }

    fun decode(text: String): Map<String, ZoneState> = text.split(';').mapNotNull { entry ->
        val parts = entry.split('|')
        val inside = parts.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
        if (parts[0].isEmpty()) return@mapNotNull null
        parts[0] to ZoneState(inside == 1, parts.getOrNull(2)?.toIntOrNull() ?: 0)
    }.toMap()
}

package com.mcbane23.parentalcontrol.child

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mcbane23.parentalcontrol.data.AppGroups
import com.mcbane23.parentalcontrol.data.ChildRules
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Words for the latest decision of the guard, shown on the child screen to explain what it did. */
object GuardCheck {
    private val clock = DateTimeFormatter.ofPattern("HH:mm:ss")

    fun describe(
        app: String,
        outcome: String,
        group: String?,
        groupUsedMs: Long,
        rules: ChildRules,
        rulesAt: Long,
        countedApps: Int,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val groupText = when (group) {
            null -> "default group, limit " + (rules.dailyLimitMinutes?.let { "$it min" } ?: "not set")
            AppGroups.ALWAYS -> "always allowed"
            else -> rules.groups.firstOrNull { it.id == group }
                ?.let { "group \"${it.name}\", limit ${it.limitMinutes} min" } ?: "unknown group"
        }
        val received = if (rulesAt == 0L) "not received yet" else "received " + clock.format(Instant.ofEpochMilli(rulesAt).atZone(zone))
        return "$app: $outcome. Group: $groupText, ${groupUsedMs / 60_000} min used today. $countedApps apps are counted. Rules $received."
    }
}

/**
 * What the accessibility service and the PIN screen share while the app is running.
 * Times use the clock that counts from boot, so changing the phone's date does not help.
 */
object GuardState {
    const val UNLOCK_MS = 5 * 60_000L
    const val MAX_ATTEMPTS = 5
    const val LOCKOUT_MS = 60_000L

    /** What the guard last decided about an app, in words. Written and read on the main thread. */
    var lastCheck by mutableStateOf("")

    @Volatile var pinSalt: String? = null
    @Volatile var pinHash: String? = null
    @Volatile var pinLength: Int? = null

    @Volatile private var unlockedUntil = 0L
    @Volatile private var lockedOutUntil = 0L
    private var wrongAttempts = 0

    /** Protected settings are only guarded once a parent has set a PIN. */
    val armed: Boolean get() = !pinSalt.isNullOrEmpty() && !pinHash.isNullOrEmpty()

    fun isUnlocked(): Boolean = SystemClock.elapsedRealtime() < unlockedUntil

    fun unlock() {
        wrongAttempts = 0
        unlockedUntil = SystemClock.elapsedRealtime() + UNLOCK_MS
    }

    /** Seconds until the PIN can be tried again, or 0. */
    fun lockoutSeconds(): Int {
        val left = lockedOutUntil - SystemClock.elapsedRealtime()
        return if (left <= 0) 0 else ((left + 999) / 1000).toInt()
    }

    /** Counts a wrong PIN. Returns true when this one started a lockout. */
    @Synchronized
    fun wrongAttempt(): Boolean {
        wrongAttempts++
        if (wrongAttempts < MAX_ATTEMPTS) return false
        wrongAttempts = 0
        lockedOutUntil = SystemClock.elapsedRealtime() + LOCKOUT_MS
        return true
    }
}

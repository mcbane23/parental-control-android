package com.mcbane23.parentalcontrol.ui

/** "1 h 20 min", "45 min" or "Under 1 min": short enough for a headline or a row on a narrow phone. */
fun formatDuration(ms: Long): String {
    val minutes = ms / 60_000
    return when {
        minutes < 1 -> "Under 1 min"
        minutes < 60 -> "$minutes min"
        minutes % 60 == 0L -> "${minutes / 60} h"
        else -> "${minutes / 60} h ${minutes % 60} min"
    }
}

fun formatMinutes(minutes: Int): String = formatDuration(minutes * 60_000L)

/**
 * The same time with the shortest units, for a small space such as the middle of a ring:
 * "<1 min", "45 min", "2 h" or "1h 20m". The same in English and Serbian.
 */
fun formatDurationCompact(ms: Long): String {
    val minutes = ms / 60_000
    return when {
        minutes < 1 -> "<1 min"
        minutes < 60 -> "$minutes min"
        minutes % 60 == 0L -> "${minutes / 60} h"
        else -> "${minutes / 60}h ${minutes % 60}m"
    }
}

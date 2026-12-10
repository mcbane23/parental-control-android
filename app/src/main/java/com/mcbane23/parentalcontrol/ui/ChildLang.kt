package com.mcbane23.parentalcontrol.ui

import java.util.Locale

/**
 * The language of what the child sees on their own phone: the block screen, the PIN pad,
 * the child's home and pairing screens. Serbian (Latin script) when the phone is set to
 * Serbian in either script, English otherwise. The parent's screens stay in English.
 *
 * Both wordings sit side by side in the code through [tr], so a sentence and its
 * translation are changed together.
 */
object ChildLang {
    /** True when the phone's language is Serbian. Read each time, so a change of language applies at once. */
    val serbian: Boolean get() = Locale.getDefault().language == "sr"
}

/** [en] or, on a phone set to Serbian, [sr]. */
fun tr(en: String, sr: String, serbian: Boolean = ChildLang.serbian): String = if (serbian) sr else en

/** "1 h 20 min" in the child's language; Serbian uses the same short units. */
fun formatMinutesChild(minutes: Int, serbian: Boolean = ChildLang.serbian): String =
    formatDurationChild(minutes * 60_000L, serbian)

fun formatDurationChild(ms: Long, serbian: Boolean = ChildLang.serbian): String {
    if (!serbian) return formatDuration(ms)
    val minutes = ms / 60_000
    return when {
        minutes < 1 -> "Manje od minuta"
        minutes < 60 -> "$minutes min"
        minutes % 60 == 0L -> "${minutes / 60} h"
        else -> "${minutes / 60} h ${minutes % 60} min"
    }
}

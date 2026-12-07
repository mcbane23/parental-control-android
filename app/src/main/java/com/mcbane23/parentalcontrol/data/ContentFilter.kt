package com.mcbane23.parentalcontrol.data

import java.text.Normalizer

/**
 * What parents chose about the content filter of one child phone. Stored in
 * settings/content. Nothing is blocked: the child phone only tells the parents.
 *
 * @param words look for the [wordList] in the text on screen and in notifications
 * @param images look at the pictures on screen with the model in the app (Android 11 and newer)
 * @param customWords the parent's own list, or null for [ContentFilter.DEFAULT_WORDS]
 */
data class ContentSettings(
    val words: Boolean = true,
    val images: Boolean = true,
    val customWords: List<String>? = null,
) {
    val wordList: List<String> get() = customWords ?: ContentFilter.DEFAULT_WORDS
}

/** A word from the list found in a piece of text. */
data class WordMatch(
    /** The entry of the list that matched, as the parent wrote it. */
    val word: String,
    /** The text around it, short enough for an alert. */
    val excerpt: String,
)

/**
 * Finds the words of the list in text, whatever the alphabet, accents or letter case.
 *
 * Every entry matches at the start of a word: "porn" finds "porn" but not "sporny". An entry
 * ending in "*" also matches longer words that start with it: "kockar*" finds "kockarnica".
 * An entry of several words matches them in that order: "kill myself".
 */
class WordMatcher(words: Collection<String>) {
    private class Entry(val original: String, val needle: String, val prefix: Boolean)

    private val entries: List<Entry> = words.mapNotNull { raw ->
        val word = raw.trim()
        val prefix = word.endsWith("*")
        val needle = ContentFilter.normalize(word.trimEnd('*'))
        if (needle.length < ContentFilter.MIN_WORD) null else Entry(word, needle, prefix)
    }.distinctBy { it.needle to it.prefix }

    val isEmpty: Boolean get() = entries.isEmpty()

    /** The first entry found in [text], or null. */
    fun find(text: String): WordMatch? {
        if (entries.isEmpty() || text.isBlank()) return null
        val padded = " " + ContentFilter.normalize(text) + " "
        for (entry in entries) {
            val target = if (entry.prefix) " ${entry.needle}" else " ${entry.needle} "
            if (padded.contains(target)) return WordMatch(entry.original, ContentFilter.excerpt(text, entry.needle))
        }
        return null
    }
}

object ContentFilter {
    /** Shorter entries would match far too much. */
    const val MIN_WORD = 3
    const val MAX_WORD = 40
    const val MAX_WORDS = 300
    const val MAX_EXCERPT = 120

    /** The same word in the same app is reported once in this time. */
    const val WORD_REPEAT_MS = 30 * 60_000L

    /** At most this many word alerts in an hour, so a chat full of swearing does not flood the parent. */
    const val WORDS_PER_HOUR = 12

    /** The same app is reported for a picture once in this time. */
    const val IMAGE_REPEAT_MS = 20 * 60_000L

    /**
     * The list a phone starts with. Aimed at real risks rather than everyday swearing, which
     * would only bury them: sexual content, drugs, self-harm, gambling and grooming, in
     * Serbian (Latin, without accents; Cyrillic text is converted before matching) and English.
     */
    val DEFAULT_WORDS: List<String> = listOf(
        // Sexual content
        "porn*", "pornic*", "xxx", "nsfw", "hentai", "onlyfans", "pornhub", "xvideos", "xhamster",
        "nudes", "sex", "sexting", "seks", "seksa", "seksu", "seksom",
        "gola slika", "gole slike", "golisav*", "posalji golu",
        // Drugs
        "kokain*", "cocaine", "heroin", "marihuan*", "marijuana", "ekstazi", "ecstasy", "mdma",
        "drogir*", "dilera", "diler droge", "dzoint",
        // Self-harm
        "suicid*", "samoubis*", "ubicu se", "ubijem se", "zelim da umrem", "hocu da umrem",
        "secem se", "secem ruke", "kill myself", "want to die", "self harm", "selfharm", "cut myself",
        // Gambling
        "kladionic*", "kladjenj*", "kazino", "casino", "betting", "online rulet",
        // Grooming and secrets
        "send nudes", "ne govori roditeljima", "nemoj reci roditeljima", "nemoj reci mami",
        "nemoj reci tati", "nasa mala tajna", "dont tell your parents", "our little secret",
    )

    /**
     * Lower case, Latin letters without accents, Serbian Cyrillic converted, common digit
     * look-alikes inside words read as letters, and everything else made a single space.
     */
    fun normalize(text: String): String {
        val lower = text.lowercase()
        val latin = StringBuilder(lower.length + 8)
        for (ch in lower) latin.append(CYRILLIC[ch] ?: ch.toString())
        val stripped = Normalizer.normalize(latin.toString().replace("đ", "dj"), Normalizer.Form.NFD)
            .replace(MARKS, "")
        val out = StringBuilder(stripped.length)
        var space = true
        for ((i, ch) in stripped.withIndex()) {
            val mapped = when {
                ch in 'a'..'z' -> ch
                ch.isDigit() || ch == '@' || ch == '$' -> {
                    // "s3x" and "p0rn", but not "100" or "2024".
                    val prev = stripped.getOrNull(i - 1)
                    val next = stripped.getOrNull(i + 1)
                    if ((prev != null && prev in 'a'..'z') || (next != null && next in 'a'..'z')) LEET[ch] ?: ch else ch
                }
                ch.isLetter() -> ch
                else -> ' '
            }
            if (mapped == ' ') {
                if (!space) out.append(' ')
                space = true
            } else {
                out.append(mapped)
                space = false
            }
        }
        return out.toString().trim()
    }

    /** The part of [text] around the first place [needle] (already normalized) appears. */
    fun excerpt(text: String, needle: String): String {
        val flat = text.replace(WHITESPACE, " ").trim()
        if (flat.length <= MAX_EXCERPT) return flat
        // Normalizing can change the length, so find the place word by word instead.
        val firstWord = needle.substringBefore(' ')
        var at = 0
        var index = -1
        for (word in flat.split(' ')) {
            if (normalize(word).startsWith(firstWord)) {
                index = at
                break
            }
            at += word.length + 1
        }
        if (index < 0) return flat.take(MAX_EXCERPT - 1) + "…"
        val start = (index - MAX_EXCERPT / 3).coerceAtLeast(0)
        val end = (start + MAX_EXCERPT).coerceAtMost(flat.length)
        val head = if (start > 0) "…" else ""
        val tail = if (end < flat.length) "…" else ""
        return head + flat.substring(start, end).trim() + tail
    }

    /** One entry as the parent typed it, cleaned up, or null when it cannot be used. */
    fun cleanWord(raw: String): String? {
        val word = raw.replace(WHITESPACE, " ").trim().lowercase().take(MAX_WORD)
        val needle = normalize(word.trimEnd('*'))
        return if (needle.length < MIN_WORD) null else word
    }

    /** Adds [raw] to [list] unless it is there already or too short. */
    fun withWord(list: List<String>, raw: String): List<String> {
        val word = cleanWord(raw) ?: return list
        if (list.any { it.equals(word, ignoreCase = true) } || list.size >= MAX_WORDS) return list
        return list + word
    }

    private val MARKS = Regex("\\p{Mn}+")
    private val WHITESPACE = Regex("\\s+")

    private val LEET = mapOf('0' to 'o', '1' to 'i', '3' to 'e', '4' to 'a', '5' to 's', '7' to 't', '@' to 'a', '$' to 's')

    private val CYRILLIC: Map<Char, String> = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'ђ' to "dj", 'е' to "e", 'ж' to "z",
        'з' to "z", 'и' to "i", 'ј' to "j", 'к' to "k", 'л' to "l", 'љ' to "lj", 'м' to "m", 'н' to "n",
        'њ' to "nj", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'ћ' to "c", 'у' to "u",
        'ф' to "f", 'х' to "h", 'ц' to "c", 'ч' to "c", 'џ' to "dz", 'ш' to "s",
        // Russian letters that Serbian does not use.
        'й' to "j", 'ы' to "y", 'э' to "e", 'ю' to "ju", 'я' to "ja", 'щ' to "sc", 'ь' to "", 'ъ' to "", 'ё' to "e",
    )
}

/**
 * Decides from the model's answers whether a picture on screen is adult content.
 *
 * The model gives five chances that add up to 1: drawing, hentai, neutral, porn and sexy.
 * Only porn and hentai count: "sexy" also covers swimwear and underwear adverts, which
 * would make the alerts worthless.
 */
object ImageVerdict {
    const val DRAWING = 0
    const val HENTAI = 1
    const val NEUTRAL = 2
    const val PORN = 3
    const val SEXY = 4

    /** Sure enough after one look. */
    const val SURE = 0.85f

    /** Likely: reported when two looks in a row at the same app say so. */
    const val LIKELY = 0.6f

    fun score(chances: FloatArray): Float = chances.getOrElse(PORN) { 0f } + chances.getOrElse(HENTAI) { 0f }

    /**
     * Whether to report now.
     *
     * @param score the highest score of this look
     * @param previous the highest score of the look before, at the same app, or null
     */
    fun flag(score: Float, previous: Float?): Boolean =
        score >= SURE || (score >= LIKELY && previous != null && previous >= LIKELY)
}

/**
 * Remembers what was reported lately, so the same thing does not reach the parent again and
 * again. Kept in memory: after a restart of the phone something may be reported once more.
 */
class ContentThrottle(
    private val repeatMs: Long,
    private val perHour: Int = Int.MAX_VALUE,
) {
    private val last = HashMap<String, Long>()
    private val recent = ArrayDeque<Long>()

    /** True, and remembered, when [key] may be reported at [nowMillis]. */
    @Synchronized
    fun allow(key: String, nowMillis: Long): Boolean {
        val before = last[key]
        if (before != null && nowMillis - before < repeatMs) return false
        while (recent.isNotEmpty() && nowMillis - recent.first() >= HOUR_MS) recent.removeFirst()
        if (recent.size >= perHour) return false
        last[key] = nowMillis
        recent.addLast(nowMillis)
        if (last.size > MAX_KEYS) last.entries.removeAll { nowMillis - it.value >= repeatMs }
        return true
    }

    private companion object {
        const val HOUR_MS = 3_600_000L
        const val MAX_KEYS = 500
    }
}

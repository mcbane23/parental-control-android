package com.mcbane23.parentalcontrol.data

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * The PIN a parent types on the child phone to open the screens that could remove or
 * switch off the app. Only a salted hash is stored with the child's rules.
 */
object ParentPin {
    const val MIN_LENGTH = 4
    const val MAX_LENGTH = 8
    private const val ITERATIONS = 20_000
    private const val KEY_BITS = 256

    fun isValid(pin: String): Boolean =
        pin.length in MIN_LENGTH..MAX_LENGTH && pin.all { it in '0'..'9' }

    fun newSalt(): String = ByteArray(16).also { SecureRandom().nextBytes(it) }.toHex()

    fun hash(pin: String, salt: String): String {
        val spec = PBEKeySpec(pin.toCharArray(), salt.toByteArray(Charsets.UTF_8), ITERATIONS, KEY_BITS)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded.toHex()
    }

    fun matches(pin: String, salt: String, hash: String): Boolean =
        MessageDigest.isEqual(hash(pin, salt).toByteArray(), hash.toByteArray())

    /** The stored length if it is one a PIN can have. PINs set before 0.11.0 have none stored. */
    fun knownLength(pinLength: Int?): Int? = pinLength?.takeIf { it in MIN_LENGTH..MAX_LENGTH }

    /** How many digits the PIN pad takes before it stops accepting more. */
    fun entryLength(pinLength: Int?): Int = knownLength(pinLength) ?: MAX_LENGTH

    /**
     * Whether [entered] digits should be compared with the PIN now, with no OK button. With
     * a known length that is the moment the last digit is typed. Without one, every length
     * a PIN can have is tried, so the right PIN is still taken the moment it is complete.
     */
    fun shouldCheck(entered: Int, pinLength: Int?): Boolean {
        val known = knownLength(pinLength)
        return if (known != null) entered == known else entered in MIN_LENGTH..MAX_LENGTH
    }

    /** Whether digits that did not match count as a wrong PIN, or more may still follow. */
    fun isFinal(entered: Int, pinLength: Int?): Boolean = entered >= entryLength(pinLength)

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}

/** Things a child phone tells the parents about, besides usage and location. */
enum class AlertType {
    /** Apps were locked because mobile data or flight mode cut the phone off, away from Wi-Fi. */
    DATA_OFF,
    DATA_ON,
    /** Uninstall protection (device admin) was switched off. */
    ADMIN_OFF,
    /** The accessibility service was switched off, so nothing is enforced any more. */
    GUARD_OFF,
    /** Someone opened a protected settings screen and was asked for the PIN. */
    SETTINGS_BLOCKED,
    /** Several wrong PINs in a row. */
    PIN_WRONG,
    /** The right PIN was entered; protected settings were open for a few minutes. */
    PIN_USED,
    /** The phone arrived in a zone a parent drew on the map. */
    ZONE_ENTER,
    ZONE_EXIT,
    /** The phone's Location switch was turned off, so its position cannot be found. */
    LOCATION_OFF,
    /** A word from the parent's list was on screen or in a notification. */
    CONTENT_WORD,
    /** The model in the app saw what looks like adult content on screen. */
    CONTENT_IMAGE,
    /** The child asked for more time from the block screen; app and group say what ran out. */
    TIME_REQUEST,
    /** Someone tried to reach the mobile data, flight mode or SIM switches and was asked for the PIN. */
    DATA_SWITCH_BLOCKED,
}

/**
 * @param zone for the two zone alerts: the name of the zone
 * @param app for the content alerts: the name of the app it was seen in; for
 *   [AlertType.TIME_REQUEST]: the app whose time ran out
 * @param word for [AlertType.CONTENT_WORD]: the entry of the list that matched; for
 *   [AlertType.TIME_REQUEST]: the group whose shared time ran out, if any
 * @param excerpt for [AlertType.CONTENT_WORD]: the text around the word
 * @param score for [AlertType.CONTENT_IMAGE]: how sure the model was, in percent
 * @param image for [AlertType.CONTENT_IMAGE]: the reports document holding the picture, see [FlaggedPictures]
 */
data class Alert(
    val type: AlertType,
    val timeMillis: Long,
    val zone: String? = null,
    val app: String? = null,
    val word: String? = null,
    val excerpt: String? = null,
    val score: Int? = null,
    val image: String? = null,
)

/** The child phone keeps its latest alerts in one short list. */
object AlertLog {
    const val MAX = 40

    fun add(list: List<Alert>, alert: Alert): List<Alert> = (list + alert).takeLast(MAX)

    fun encode(list: List<Alert>): String = list.joinToString(";") {
        val zone = it.zone?.let(Zones::cleanName).orEmpty()
        val extra = listOf(clean(it.app), clean(it.word), clean(it.excerpt), it.score?.toString().orEmpty(), clean(it.image))
        if (extra.all { part -> part.isEmpty() }) {
            if (zone.isEmpty()) "${it.type.name}|${it.timeMillis}" else "${it.type.name}|${it.timeMillis}|$zone"
        } else {
            (listOf(it.type.name, it.timeMillis.toString(), zone) + extra).joinToString("|")
        }
    }

    fun decode(text: String): List<Alert> = text.split(';').mapNotNull { entry ->
        val parts = entry.split('|')
        val type = AlertType.entries.firstOrNull { it.name == parts.getOrNull(0) }
        val time = parts.getOrNull(1)?.toLongOrNull()
        fun part(i: Int) = parts.getOrNull(i)?.takeIf { it.isNotEmpty() }
        if (type != null && time != null) {
            Alert(type, time, zone = part(2), app = part(3), word = part(4), excerpt = part(5), score = part(6)?.toIntOrNull(), image = part(7))
        } else {
            null
        }
    }

    /** The separators of this list cannot be part of a text in it. */
    private fun clean(text: String?): String = text.orEmpty().replace(Regex("[|;\\s]+"), " ").trim()
}

/** How the child phone is connected right now. */
data class ConnectionState(
    /** False on a tablet that cannot use a mobile network at all. */
    val telephony: Boolean,
    val simPresent: Boolean,
    val wifi: Boolean,
    /** The "Mobile data" switch. */
    val mobileDataOn: Boolean,
    val airplaneMode: Boolean,
) {
    /** Whether the phone can reach its family when it leaves Wi-Fi. */
    val mobileDataUsable: Boolean
        get() = !telephony || !simPresent || (mobileDataOn && !airplaneMode)
}

object DataLock {
    /**
     * Apps are locked when the child has cut the phone off: mobile data is switched off or
     * flight mode is on. Never on Wi-Fi, never on a device without a SIM, and not when the
     * phone simply has no signal.
     */
    fun shouldLock(required: Boolean, state: ConnectionState): Boolean =
        required && !state.wifi && !state.mobileDataUsable
}

object SettingsGuard {
    /** A screen showing this many other apps by name is a list of apps, not a screen about ours. */
    const val LIST_THRESHOLD = 3

    /**
     * Decides from the text on a system settings screen whether it is about this app: its
     * app info, its uninstall dialog, its device admin or accessibility page. It does not
     * depend on the phone's language, only on app names.
     */
    fun isProtectedPage(texts: Collection<String>, ownLabel: String, otherLabels: Set<String>): Boolean {
        if (texts.none { it.contains(ownLabel) }) return false
        val others = texts.filterTo(HashSet()) { it in otherLabels }
        return others.size < LIST_THRESHOLD
    }
}

/**
 * Decides, from the words on screen, where the switches are that could cut the child phone
 * off from mobile data: the Mobile data and Flight mode buttons of the quick settings, and
 * the rows and pages for them in Settings. English and Serbian (Latin and Cyrillic), as
 * Samsung and plain Android word them. Labels are compared whole, so a longer sentence
 * that merely mentions mobile data does not count.
 */
object DataSwitchGuard {
    /** Buttons in the quick settings that switch the phone off the mobile network. */
    val TILE_LABELS = setOf(
        "mobile data", "cellular data", "flight mode", "airplane mode", "aeroplane mode",
        "mobilni podaci", "režim letenja", "režim rada u avionu", "avionski režim", "režim za avion",
        "мобилни подаци", "режим летења", "режим рада у авиону", "авионски режим", "режим за авион",
    )

    /** Rows in Settings that lead to those switches, or are them. */
    val ROW_LABELS = TILE_LABELS + setOf(
        "mobile networks", "mobile network", "sim manager", "sim card manager", "sims", "sim cards",
        "mobilne mreže", "mobilna mreža", "menadžer sim kartica", "upravljanje sim karticama", "sim kartice",
        "мобилне мреже", "мобилна мрежа", "менаџер sim картица", "управљање sim картицама", "sim картице",
    )

    /**
     * Words found only on the pages behind those rows (roaming, network mode, access point
     * names, the preferred SIM). Such a page is covered whole with the PIN pad.
     */
    val PAGE_MARKERS = setOf(
        "data roaming", "roaming", "network mode", "preferred network type", "access point names",
        "preferred sim card", "preferred sim",
        "roming podataka", "roming", "prenos podataka u romingu", "režim mreže", "mrežni režim",
        "željeni tip mreže", "nazivi pristupnih tačaka", "imena pristupnih tačaka",
        "роминг података", "роминг", "пренос података у ромингу", "режим мреже", "мрежни режим",
        "жељени тип мреже", "називи приступних тачака", "имена приступних тачака",
    )

    /** At most this much may follow a label, such as the ", On" a quick settings button adds. */
    private const val MAX_SUFFIX = 16

    /**
     * Whether the switches need guarding right now: only while the phone has mobile data
     * on. Once it is off or flight mode is on, the child must be able to switch it back.
     */
    fun shouldGuard(required: Boolean, state: ConnectionState): Boolean =
        required && state.telephony && state.simPresent && state.mobileDataOn && !state.airplaneMode

    fun normalize(text: String): String =
        text.lowercase(java.util.Locale.ROOT).replace(Regex("[\\s\u00a0]+"), " ").trim()

    /** True when [text] is one of [labels], maybe followed by a short state such as ", On". */
    fun matches(text: String, labels: Set<String>): Boolean {
        val n = normalize(text)
        if (n in labels) return true
        return labels.any { label ->
            n.length <= label.length + MAX_SUFFIX && n.startsWith(label) &&
                n[label.length] in SEPARATORS
        }
    }

    fun isTile(text: String): Boolean = matches(text, TILE_LABELS)
    fun isRow(text: String): Boolean = matches(text, ROW_LABELS)
    fun isPageMarker(text: String): Boolean = normalize(text) in PAGE_MARKERS

    /** Apps that show the phone's network settings. */
    fun isNetworkSettingsPackage(pkg: String): Boolean =
        pkg == "com.android.settings" || pkg == "com.android.phone" ||
            pkg.contains("telephonyui") || pkg.contains("simcard") || pkg.endsWith(".settings")

    private val SEPARATORS = setOf(' ', ',', '.', ';', ':')
}

/**
 * The pictures sent with [AlertType.CONTENT_IMAGE]. They take turns in a few reports
 * documents, so only the latest ones are kept and the family's data stays small. An alert
 * names its document and its time; once a newer picture took the place, the old one is gone.
 */
object FlaggedPictures {
    const val SLOTS = 5

    /** Clear pictures are this wide, blurred ones are made from far fewer pixels. */
    const val WIDTH = 540
    const val QUALITY = 70

    fun slotId(index: Int): String = "flagged-${Math.floorMod(index, SLOTS)}"
}

package com.mcbane23.parentalcontrol.child

import android.content.Context
import com.mcbane23.parentalcontrol.data.Alert
import com.mcbane23.parentalcontrol.data.AlertType
import com.mcbane23.parentalcontrol.data.ContentFilter
import com.mcbane23.parentalcontrol.data.ContentSettings
import com.mcbane23.parentalcontrol.data.ContentThrottle
import com.mcbane23.parentalcontrol.data.DeviceRepository
import com.mcbane23.parentalcontrol.data.FlaggedPictures
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.mcbane23.parentalcontrol.data.WordMatcher

/**
 * The content filter's settings and what it reported lately, shared by the accessibility
 * service (text and pictures on screen) and the notification listener (text of notifications).
 *
 * Settings are kept on the phone as well, so the filter works right after a restart and
 * while the phone is offline. Nothing that was looked at leaves the phone, only the alerts.
 */
object ContentGuard {
    private const val PREFS = "content_filter"
    private const val KEY_WORDS = "words"
    private const val KEY_IMAGES = "images"
    private const val KEY_LIST = "list"
    private const val KEY_SLOT = "pictureSlot"

    @Volatile private var loaded: ContentSettings? = null
    @Volatile private var matcher: WordMatcher? = null

    private val wordThrottle = ContentThrottle(ContentFilter.WORD_REPEAT_MS, ContentFilter.WORDS_PER_HOUR)
    private val imageThrottle = ContentThrottle(ContentFilter.IMAGE_REPEAT_MS)

    /** Bumped whenever the list changes, so text already looked at is looked at again. */
    @Volatile var version = 0
        private set

    fun settings(context: Context): ContentSettings = loaded ?: read(context).also { loaded = it }

    /** A parent changed the settings. */
    @Synchronized
    fun update(context: Context, settings: ContentSettings) {
        if (settings == loaded) return
        loaded = settings
        matcher = null
        version++
        prefs(context).edit()
            .putBoolean(KEY_WORDS, settings.words)
            .putBoolean(KEY_IMAGES, settings.images)
            .apply {
                val list = settings.customWords
                if (list == null) remove(KEY_LIST) else putString(KEY_LIST, list.joinToString("\n"))
            }
            .apply()
    }

    /** The phone left its family. */
    fun forget(context: Context) {
        prefs(context).edit().clear().apply()
        loaded = null
        matcher = null
        version++
    }

    private fun matcher(context: Context): WordMatcher =
        matcher ?: WordMatcher(settings(context).wordList).also { matcher = it }

    /**
     * Looks for the words of the list in [text], seen in the app [pkg] called [appLabel], and
     * tells the parents when one is found that was not reported lately. Returns true if it did.
     */
    fun checkText(context: Context, pkg: String, appLabel: String, text: String): Boolean {
        if (!settings(context).words) return false
        val match = matcher(context).find(text) ?: return false
        if (!wordThrottle.allow("${match.word}|$pkg", System.currentTimeMillis())) return false
        Alerts.log(
            context,
            Alert(AlertType.CONTENT_WORD, 0L, app = appLabel, word = match.word, excerpt = match.excerpt),
        )
        return true
    }

    /** Whether the screen of [pkg] may be reported now. Remembered: ask once per report. */
    fun mayReportImage(pkg: String): Boolean = imageThrottle.allow(pkg, System.currentTimeMillis())

    /**
     * The picture check flagged the screen of [pkg]. [jpeg] is a blurred picture of it, sent
     * to the family next to the alert; without one only the alert goes.
     */
    fun reportImage(context: Context, appLabel: String, score: Float, jpeg: ByteArray?) {
        val now = System.currentTimeMillis()
        var image: String? = null
        if (jpeg != null) {
            runCatching {
                val (family, child) = Alerts.paired(context) ?: return@runCatching
                if (FirebaseApp.getApps(context).isEmpty()) return@runCatching
                val prefs = prefs(context)
                val slot = prefs.getInt(KEY_SLOT, 0)
                val id = FlaggedPictures.slotId(slot)
                DeviceRepository(FirebaseFirestore.getInstance()).reportFlaggedPicture(family, child, id, now, appLabel, jpeg)
                prefs.edit().putInt(KEY_SLOT, (slot + 1) % FlaggedPictures.SLOTS).apply()
                image = id
            }
        }
        Alerts.log(
            context,
            Alert(AlertType.CONTENT_IMAGE, now, app = appLabel, score = (score * 100).toInt().coerceIn(0, 100), image = image),
        )
    }

    private fun read(context: Context): ContentSettings {
        val prefs = prefs(context)
        val defaults = ContentSettings()
        return ContentSettings(
            words = prefs.getBoolean(KEY_WORDS, defaults.words),
            images = prefs.getBoolean(KEY_IMAGES, defaults.images),
            customWords = prefs.getString(KEY_LIST, null)?.split('\n')?.filter { it.isNotBlank() },
        )
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

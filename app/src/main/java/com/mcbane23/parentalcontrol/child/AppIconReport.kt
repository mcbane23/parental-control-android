package com.mcbane23.parentalcontrol.child

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.util.Base64
import androidx.core.graphics.drawable.toBitmap
import com.mcbane23.parentalcontrol.data.DeviceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream

/**
 * Sends the parents a small picture of each app's icon, so their phone shows the real icon
 * instead of a letter. Each icon is sent once per family and phone: the packages already sent
 * are remembered here, and an app installed later is sent with the next report.
 */
object AppIconReport {
    private const val PREFS = "app_icons"
    /** Pixels a side. Drawn at 36 to 40dp on the parent's phone, this stays sharp and small. */
    private const val SIZE = 64
    private const val QUALITY = 80
    /** At most this many icons in one write, so the first report stays quick. */
    private const val MAX_PER_SEND = 40
    private const val SEND_WAIT_MS = 15_000L

    suspend fun sendMissing(context: Context, devices: DeviceRepository, familyId: String, childUid: String, packages: Collection<String>) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "sent:$familyId:$childUid"
        val sent = prefs.getStringSet(key, emptySet()).orEmpty()
        val missing = packages.filter { it !in sent }.distinct().take(MAX_PER_SEND)
        if (missing.isEmpty()) return
        val icons = withContext(Dispatchers.Default) {
            missing.mapNotNull { pkg -> encode(app, pkg)?.let { pkg to it } }.toMap()
        }
        val ok = icons.isEmpty() || runCatching {
            withTimeoutOrNull(SEND_WAIT_MS) { devices.reportIcons(familyId, childUid, icons).await() } != null
        }.getOrDefault(false)
        // An app whose icon cannot be read is marked too, so it is not tried on every report.
        if (ok) prefs.edit().putStringSet(key, sent + missing).apply()
    }

    private fun encode(context: Context, packageName: String): String? = runCatching {
        val bitmap = context.packageManager.getApplicationIcon(packageName).toBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream()
        @Suppress("DEPRECATION")
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        bitmap.compress(format, QUALITY, out)
        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }.getOrNull()
}

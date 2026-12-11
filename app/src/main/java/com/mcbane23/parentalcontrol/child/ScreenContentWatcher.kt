package com.mcbane23.parentalcontrol.child

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.annotation.RequiresApi
import com.mcbane23.parentalcontrol.data.ImageVerdict
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.math.ceil

/**
 * The content filter's eyes on the child phone: reads the text of the app in front and,
 * on Android 11 and newer, looks at its pictures with [NsfwModel]. Everything happens on
 * the phone; only an alert from [ContentGuard] leaves it.
 *
 * To spare the battery it only looks while the screen is on, reads text at most every few
 * seconds and only after the screen changed, and takes a picture of the screen at most every
 * [IMAGE_MIN_GAP_MS] (and every [IMAGE_MAX_GAP_MS] while nothing seems to change, for videos).
 *
 * @param skip whether an app is not looked at: this app, the home screen, settings, the phone app
 * @param labelOf the name of an app, for the alerts
 * @param covered whether the block screen or the PIN pad is up, which is not the child's content
 * @param active whether to look at all: the phone belongs to a family and its screen is on
 */
class ScreenContentWatcher(
    private val service: AccessibilityService,
    private val scope: CoroutineScope,
    private val skip: (String) -> Boolean,
    private val labelOf: (String) -> String,
    private val covered: () -> Boolean,
    private val active: () -> Boolean,
) {
    private var textJob: Job? = null
    private var lastTextAt = 0L
    private var changedSinceImage = true
    private var lastImageAt = 0L
    private var lastImagePkg: String? = null
    private var lastImageScore: Float? = null
    private var model: NsfwModel? = null
    private var modelFailed = false
    private val worker = Executors.newSingleThreadExecutor()

    /** Texts already looked at, so a list that scrolls is not read again and again. */
    private val seen = LinkedHashSet<Int>()
    private var seenVersion = -1

    fun start() {
        scope.launch {
            while (isActive) {
                delay(IMAGE_TICK_MS)
                runCatching { maybeCheckImage() }
            }
        }
    }

    fun stop() {
        textJob?.cancel()
        worker.shutdown()
        model?.close()
        model = null
    }

    /** Something on screen changed in [pkg]. */
    fun onChange(pkg: String) {
        if (skip(pkg)) return
        changedSinceImage = true
        if (!ContentGuard.settings(service).words || textJob?.isActive == true) return
        val wait = (lastTextAt + TEXT_MIN_GAP_MS - SystemClock.elapsedRealtime()).coerceAtLeast(TEXT_SETTLE_MS)
        textJob = scope.launch {
            delay(wait)
            lastTextAt = SystemClock.elapsedRealtime()
            // Reading a long screen takes many calls to the system: not on the main thread.
            withContext(Dispatchers.Default) { runCatching { scanText() } }
        }
    }

    // ---- Text ----

    private fun scanText() {
        if (!active() || covered()) return
        if (seenVersion != ContentGuard.version) {
            seen.clear()
            seenVersion = ContentGuard.version
        }
        for ((pkg, root) in appRoots()) {
            val label = labelOf(pkg)
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            var visited = 0
            while (queue.isNotEmpty() && visited < MAX_NODES) {
                val node = queue.removeFirst()
                visited++
                if (!node.isPassword) {
                    for (text in listOfNotNull(node.text, node.contentDescription)) {
                        val value = text.toString()
                        if (value.length < 3) continue
                        // The app is part of the key: the same words elsewhere are another matter.
                        if (!seen.add(value.hashCode() * 31 + pkg.hashCode())) continue
                        if (ContentGuard.checkText(service, pkg, label, value)) return
                    }
                }
                for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
            }
        }
        while (seen.size > MAX_SEEN) seen.remove(seen.first())
    }

    /** The apps on screen with their content, leaving out the ones not looked at. */
    private fun appRoots(): List<Pair<String, AccessibilityNodeInfo>> {
        val windows = runCatching { service.windows }.getOrDefault(emptyList())
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        val roots = windows.mapNotNull { it.root }.ifEmpty { listOfNotNull(service.rootInActiveWindow) }
        return roots.mapNotNull { root ->
            val pkg = root.packageName?.toString() ?: return@mapNotNull null
            if (skip(pkg)) null else pkg to root
        }
    }

    // ---- Pictures ----

    private suspend fun maybeCheckImage() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || modelFailed) return
        if (!ContentGuard.settings(service).images || !active() || covered()) return
        val now = SystemClock.elapsedRealtime()
        val since = now - lastImageAt
        if (since < IMAGE_MIN_GAP_MS || (!changedSinceImage && since < IMAGE_MAX_GAP_MS)) return
        val pkg = appRoots().firstOrNull()?.first ?: return
        lastImageAt = now
        changedSinceImage = false
        // A moment ago at another app says nothing about this one.
        val previous = lastImageScore.takeIf { lastImagePkg == pkg }
        val look = withContext(Dispatchers.Default) {
            lookAtScreen { score -> ImageVerdict.flag(score, previous) && ContentGuard.mayReportImage(pkg) }
        } ?: return
        lastImagePkg = pkg
        lastImageScore = look.score
        if (look.report) {
            val label = labelOf(pkg)
            withContext(Dispatchers.IO) { ContentGuard.reportImage(service, label, look.score, look.jpeg) }
        }
    }

    /** One look at the screen: the highest score of its pieces, and the picture to send if it is reported. */
    private class Look(val score: Float, val report: Boolean, val jpeg: ByteArray?)

    /**
     * Takes a picture of the screen and scores it. [shouldReport] decides from the score
     * whether to report; only then is the blurred picture made, before the screen is let go.
     * Null when no picture could be taken.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun lookAtScreen(shouldReport: (Float) -> Boolean): Look? {
        val model = model ?: NsfwModel.load(service).also {
            model = it
            if (it == null) modelFailed = true
        } ?: return null
        val screen = screenshot() ?: return null
        return try {
            val score = tiles(screen).maxOfOrNull { tile ->
                try {
                    ImageVerdict.score(model.classify(tile))
                } finally {
                    tile.recycle()
                }
            } ?: return null
            val report = shouldReport(score)
            Look(score, report, if (report) FlaggedPicture.jpeg(screen, blur = true) else null)
        } finally {
            screen.recycle()
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun screenshot(): Bitmap? = suspendCancellableCoroutine { cont ->
        runCatching {
            service.takeScreenshot(
                Display.DEFAULT_DISPLAY,
                worker,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                        val bitmap = runCatching {
                            result.hardwareBuffer.use { buffer ->
                                Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                                    ?.let { hardware -> hardware.copy(Bitmap.Config.ARGB_8888, false).also { hardware.recycle() } }
                            }
                        }.getOrNull()
                        if (cont.isActive) cont.resume(bitmap) else bitmap?.recycle()
                    }

                    // Too soon after the last one, or a screen that may not be captured (FLAG_SECURE).
                    override fun onFailure(errorCode: Int) {
                        if (cont.isActive) cont.resume(null)
                    }
                },
            )
        }.onFailure { if (cont.isActive) cont.resume(null) }
    }

    /**
     * Square pieces of the screen, each scaled to the model's size: a tall phone screen
     * squeezed into one square would make every picture on it too thin to judge.
     */
    private fun tiles(screen: Bitmap): List<Bitmap> {
        val top = (screen.height * STATUS_BAR_SHARE).toInt()
        val width = screen.width
        val height = screen.height - top
        val side = minOf(width, height)
        val count = ceil(maxOf(width, height).toDouble() / side).toInt().coerceIn(1, MAX_TILES)
        return (0 until count).map { i ->
            val x = if (width > height && count > 1) (width - side) * i / (count - 1) else 0
            val y = top + if (height > width && count > 1) (height - side) * i / (count - 1) else 0
            val piece = Bitmap.createBitmap(screen, x, y, side, side)
            Bitmap.createScaledBitmap(piece, NsfwModel.SIZE, NsfwModel.SIZE, true).also {
                if (it !== piece) piece.recycle()
            }
        }
    }

    private companion object {
        const val TEXT_SETTLE_MS = 1_200L
        const val TEXT_MIN_GAP_MS = 3_000L
        const val MAX_NODES = 1_000
        const val MAX_SEEN = 4_000

        const val IMAGE_TICK_MS = 2_000L
        const val IMAGE_MIN_GAP_MS = 8_000L
        const val IMAGE_MAX_GAP_MS = 20_000L
        const val MAX_TILES = 3
        const val STATUS_BAR_SHARE = 0.03
    }
}

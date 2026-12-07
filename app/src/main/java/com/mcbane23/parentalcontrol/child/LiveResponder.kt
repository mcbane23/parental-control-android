package com.mcbane23.parentalcontrol.child

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.mcbane23.parentalcontrol.live.LiveCall
import com.mcbane23.parentalcontrol.live.LiveErrors
import com.mcbane23.parentalcontrol.live.LiveKind
import com.mcbane23.parentalcontrol.live.LiveRequest
import com.mcbane23.parentalcontrol.live.LiveRtc
import com.mcbane23.parentalcontrol.live.LiveSignal
import com.mcbane23.parentalcontrol.live.awaitAnswer
import com.mcbane23.parentalcontrol.live.awaitSetLocal
import com.mcbane23.parentalcontrol.live.awaitSetRemote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.SessionDescription
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** A screenshot the phone could not take, with Android's reason code. */
class ScreenshotFailed(val code: Int) : Exception("screenshot failed: $code")

/**
 * On a child phone: answers a parent who asks for a screenshot or to listen in. Runs inside
 * the accessibility service, which is what lets the phone take a screenshot and, as a service
 * that Android itself keeps bound, use the microphone while the app is not on screen.
 *
 * Only one session runs at a time; a new request ends the one before. Requests older than
 * [MAX_REQUEST_AGE_MS] are ignored, so nothing happens later for a parent who gave up.
 */
class LiveResponder(
    private val context: Context,
    private val scope: CoroutineScope,
    private val signal: LiveSignal,
    private val familyId: String,
    private val childUid: String,
    /** Takes a screenshot of the whole screen. Throws [ScreenshotFailed] when Android refuses. */
    private val capture: suspend () -> Bitmap,
) {
    private var handled: String? = null
    private var current: Job? = null
    private var currentSid: String? = null

    /** Listens for requests until [scope] ends. Reconnects when the listener fails. */
    fun start(): Job = scope.launch {
        while (isActive) {
            runCatching {
                signal.requests(familyId, childUid).collect { request -> if (request != null) onRequest(request) }
            }.onFailure { if (it is CancellationException) throw it }
            delay(RETRY_MS)
        }
    }

    private fun onRequest(request: LiveRequest) {
        if (request.stop) {
            if (request.sid == currentSid) current?.cancel()
            return
        }
        if (request.sid == handled) return
        // The server's time is only known once the write reached it; wait for that version.
        if (request.atMillis == 0L) return
        handled = request.sid
        if (System.currentTimeMillis() - request.atMillis > MAX_REQUEST_AGE_MS) return
        // The session before is ended first, and this one waits (briefly) until it has let go,
        // so two sessions never overlap.
        val previous = current
        previous?.cancel()
        currentSid = request.sid
        current = scope.launch {
            if (previous != null) withTimeoutOrNull(PREVIOUS_END_MS) { previous.join() }
            try {
                when (request.kind) {
                    LiveKind.SCREENSHOT -> sendScreenshot(request)
                    LiveKind.LISTEN -> sendSound(request)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "live session failed", e)
                val code = if (e is LiveRtc.Stalled) "${LiveErrors.FAILED}:${e.step}" else LiveErrors.FAILED
                runCatching { signal.reply(familyId, childUid, request.sid, error = code) }
            }
        }
    }

    private suspend fun sendScreenshot(request: LiveRequest) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) {
            return signal.reply(familyId, childUid, request.sid, error = LiveErrors.TOO_OLD)
        }
        if (!context.getSystemService(PowerManager::class.java).isInteractive) {
            return signal.reply(familyId, childUid, request.sid, error = LiveErrors.SCREEN_OFF)
        }
        // Taken at once, so the parent sees the screen as it was when they asked.
        val jpeg = try {
            val bitmap = capture()
            withContext(Dispatchers.Default) { compress(bitmap) }
        } catch (e: ScreenshotFailed) {
            return signal.reply(familyId, childUid, request.sid, error = "${LiveErrors.SCREENSHOT_FAILED}:${e.code}")
        }

        val events = LiveRtc.Events()
        val channel = CompletableDeferred<DataChannel>()
        events.onDataChannel = { channel.complete(it) }
        var peer: PeerConnection? = null
        var opened: DataChannel? = null
        try {
            val pc = LiveRtc.newPeer(context, events)
            peer = pc
            answer(pc, events, request)
            val dc = withTimeoutOrNull(OPEN_TIMEOUT_MS) { channel.await() } ?: return
            opened = dc
            withTimeoutOrNull(OPEN_TIMEOUT_MS) {
                while (dc.state() != DataChannel.State.OPEN) delay(50)
            } ?: return
            dc.send(text(JSONObject().put("t", "meta").put("bytes", jpeg.size)))
            var offset = 0
            while (offset < jpeg.size) {
                while (dc.bufferedAmount() > LiveRtc.MAX_BUFFERED_BYTES) delay(20)
                val end = minOf(offset + LiveRtc.CHUNK_BYTES, jpeg.size)
                if (!dc.send(DataChannel.Buffer(ByteBuffer.wrap(jpeg, offset, end - offset), true))) return
                offset = end
            }
            // Give the last pieces time to arrive; the parent closes the connection when it has
            // them. Stop as soon as everything is sent and the parent is gone.
            withTimeoutOrNull(DELIVERY_TIMEOUT_MS) {
                while (dc.bufferedAmount() > 0) delay(50)
                LiveCall.waitUntilGone(events)
            }
        } finally {
            val dc = opened
            val pc = peer
            LiveRtc.release({ dc?.close() }, { dc?.dispose() }, { pc?.close() }, { pc?.dispose() })
        }
    }

    private suspend fun sendSound(request: LiveRequest) {
        val allowed = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!allowed) return signal.reply(familyId, childUid, request.sid, error = LiveErrors.NO_MIC)

        val events = LiveRtc.Events()
        var peer: PeerConnection? = null
        var source: AudioSource? = null
        var track: AudioTrack? = null
        try {
            val pc = LiveRtc.newPeer(context, events)
            peer = pc
            LiveRtc.step("set offer") { pc.awaitSetRemote(SessionDescription(SessionDescription.Type.OFFER, request.offer)) }
            val factory = LiveRtc.sharedFactory(context)
            LiveRtc.onRtcThread("microphone") {
                val audioSource: AudioSource = factory.createAudioSource(MediaConstraints())
                source = audioSource
                val audioTrack: AudioTrack = factory.createAudioTrack("mic", audioSource)
                track = audioTrack
                // Takes the slot the parent offered for receiving sound.
                pc.addTrack(audioTrack, listOf("live"))
            }
            answer(pc, events, request, remoteSet = true)
            withTimeoutOrNull(LiveCall.CONNECT_TIMEOUT_MS) { events.connected.await() } ?: return
            withTimeoutOrNull(LiveCall.MAX_LISTEN_MS) { LiveCall.waitUntilGone(events) }
        } finally {
            val pc = peer
            val t = track
            val src = source
            LiveRtc.release({ pc?.close() }, { t?.dispose() }, { src?.dispose() }, { pc?.dispose() })
        }
    }

    /** Accepts the parent's offer and sends this phone's connection details back. */
    private suspend fun answer(peer: PeerConnection, events: LiveRtc.Events, request: LiveRequest, remoteSet: Boolean = false) {
        if (!remoteSet) {
            LiveRtc.step("set offer") { peer.awaitSetRemote(SessionDescription(SessionDescription.Type.OFFER, request.offer)) }
        }
        val answer = LiveRtc.step("answer") { peer.awaitAnswer() }
        LiveRtc.step("set answer") { peer.awaitSetLocal(answer) }
        LiveRtc.awaitGathering(events)
        val full = LiveRtc.onRtcThread("answer details") { peer.localDescription?.description } ?: answer.description
        LiveRtc.step("reply") { signal.reply(familyId, childUid, request.sid, answer = full) }
    }

    private fun text(json: JSONObject): DataChannel.Buffer =
        DataChannel.Buffer(ByteBuffer.wrap(json.toString().toByteArray(Charsets.UTF_8)), false)

    companion object {
        /** A parent waits [LiveCall.ANSWER_TIMEOUT_MS]; a little more allows for clocks that differ. */
        const val MAX_REQUEST_AGE_MS = 90_000L
        private const val TAG = "LiveResponder"
        private const val RETRY_MS = 10_000L
        /** How long a new session waits for the one before it to let go. */
        private const val PREVIOUS_END_MS = 3_000L
        private const val OPEN_TIMEOUT_MS = 20_000L
        private const val DELIVERY_TIMEOUT_MS = 15_000L
        /** Wide enough to read, small enough to arrive quickly over mobile data. */
        private const val MAX_WIDTH = 1080
        private const val JPEG_QUALITY = 75

        fun compress(bitmap: Bitmap): ByteArray {
            val scaled = if (bitmap.width > MAX_WIDTH) {
                val height = (bitmap.height * MAX_WIDTH / bitmap.width.toFloat()).roundToInt()
                Bitmap.createScaledBitmap(bitmap, MAX_WIDTH, height, true)
            } else {
                bitmap
            }
            return ByteArrayOutputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                out.toByteArray()
            }
        }
    }
}

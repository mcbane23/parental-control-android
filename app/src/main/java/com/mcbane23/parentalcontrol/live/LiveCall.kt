package com.mcbane23.parentalcontrol.live

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.webrtc.DataChannel
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.RtpTransceiver
import org.webrtc.SessionDescription
import java.io.ByteArrayOutputStream
import java.util.UUID

/** What the parent sees while a screenshot or listening session runs. */
sealed interface LiveState {
    /** Something is on its way. */
    data class Working(val step: Step) : LiveState
    data class Picture(val bitmap: Bitmap, val takenAtMillis: Long) : LiveState
    data class Listening(val sinceMillis: Long, val demo: Boolean = false) : LiveState
    data class Failed(val reason: Reason, val detail: String? = null) : LiveState

    enum class Step { ASKING, CONNECTING, RECEIVING }

    enum class Reason {
        NO_ANSWER,
        NO_DIRECT_CONNECTION,
        LOST,
        SCREEN_OFF,
        TOO_OLD,
        NO_MIC,
        SCREENSHOT_FAILED,
        TIME_UP,
        /** A step of setting up the connection never finished; detail names it. */
        STALLED,
        OTHER,
    }
}

/**
 * One screenshot or listening session on a parent's phone, from asking the child phone until
 * the parent closes it. [connect] reports every change to [onState] and cleans up when it returns
 * or is cancelled.
 */
class LiveCall(
    private val context: Context,
    private val signal: LiveSignal,
    private val familyId: String,
    private val childUid: String,
    private val myUid: String,
    private val kind: LiveKind,
) {
    suspend fun connect(onState: (LiveState) -> Unit) {
        val events = LiveRtc.Events()
        var peer: PeerConnection? = null
        var channel: DataChannel? = null
        var sid: String? = null
        var audio: SpeakerRoute? = null
        try {
            onState(LiveState.Working(LiveState.Step.ASKING))
            val pc = LiveRtc.newPeer(context, events)
            peer = pc
            val picture = CompletableDeferred<ByteArray>()
            val pictureError = CompletableDeferred<String>()
            LiveRtc.onRtcThread("prepare") {
                when (kind) {
                    LiveKind.SCREENSHOT -> {
                        val dc: DataChannel = pc.createDataChannel("screenshot", DataChannel.Init().apply { ordered = true })
                        channel = dc
                        dc.registerObserver(PictureReceiver(picture, pictureError))
                    }
                    LiveKind.LISTEN -> {
                        pc.addTransceiver(
                            MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO,
                            RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY),
                        )
                    }
                }
            }
            val offer = LiveRtc.step("offer") { pc.awaitOffer() }
            LiveRtc.step("set offer") { pc.awaitSetLocal(offer) }
            LiveRtc.awaitGathering(events)
            val fullOffer = LiveRtc.onRtcThread("offer details") { pc.localDescription?.description } ?: offer.description

            // A new id every time, so an old answer can never be taken for this one.
            val id = UUID.randomUUID().toString()
            sid = id
            LiveRtc.step("ask") { signal.ask(familyId, childUid, id, kind, fullOffer, myUid) }
            val reply = withTimeoutOrNull(ANSWER_TIMEOUT_MS) {
                signal.replies(familyId, childUid).filterNotNull().first { it.sid == id }
            } ?: return onState(LiveState.Failed(LiveState.Reason.NO_ANSWER))
            reply.error?.let { return onState(failure(it)) }
            val answer = reply.answer ?: return onState(LiveState.Failed(LiveState.Reason.OTHER, "empty answer"))

            onState(LiveState.Working(LiveState.Step.CONNECTING))
            LiveRtc.step("set answer") { pc.awaitSetRemote(SessionDescription(SessionDescription.Type.ANSWER, answer)) }
            // Connected, failed, or out of time: whichever comes first.
            val connected = withTimeoutOrNull(CONNECT_TIMEOUT_MS) {
                select<Boolean> {
                    events.connected.onAwait { true }
                    events.ended.onAwait { false }
                }
            } ?: false
            if (!connected) return onState(LiveState.Failed(LiveState.Reason.NO_DIRECT_CONNECTION))

            when (kind) {
                LiveKind.SCREENSHOT -> {
                    onState(LiveState.Working(LiveState.Step.RECEIVING))
                    val outcome = withTimeoutOrNull(PICTURE_TIMEOUT_MS) {
                        select<Result<ByteArray>> {
                            picture.onAwait { Result.success(it) }
                            pictureError.onAwait { Result.failure(Exception(it)) }
                            events.ended.onAwait { Result.failure(Exception(LOST)) }
                        }
                    } ?: return onState(LiveState.Failed(LiveState.Reason.LOST))
                    val bytes = outcome.getOrElse { return onState(failure(it.message ?: LiveErrors.FAILED)) }
                    val bitmap = withContext(Dispatchers.Default) {
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    } ?: return onState(LiveState.Failed(LiveState.Reason.SCREENSHOT_FAILED, "unreadable picture"))
                    onState(LiveState.Picture(bitmap, System.currentTimeMillis()))
                }
                LiveKind.LISTEN -> {
                    audio = SpeakerRoute(context).also { it.on() }
                    onState(LiveState.Listening(System.currentTimeMillis()))
                    val ended = withTimeoutOrNull(MAX_LISTEN_MS) { waitUntilGone(events) }
                    onState(LiveState.Failed(if (ended == null) LiveState.Reason.TIME_UP else LiveState.Reason.LOST))
                }
            }
        } catch (e: LiveRtc.Stalled) {
            onState(LiveState.Failed(LiveState.Reason.STALLED, e.step))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onState(LiveState.Failed(LiveState.Reason.OTHER, e.message))
        } finally {
            audio?.off()
            // Closed in the background: the screen and the next session never wait for it.
            val dc = channel
            val pc = peer
            LiveRtc.release(
                { dc?.unregisterObserver() },
                { dc?.close() },
                { dc?.dispose() },
                { pc?.close() },
                { pc?.dispose() },
            )
            sid?.let { id ->
                withContext(NonCancellable) {
                    withTimeoutOrNull(HANG_UP_TIMEOUT_MS) { runCatching { signal.hangUp(familyId, childUid, id) } }
                }
            }
        }
    }

    private fun failure(code: String): LiveState.Failed = when {
        code == LiveErrors.SCREEN_OFF -> LiveState.Failed(LiveState.Reason.SCREEN_OFF)
        code == LiveErrors.TOO_OLD -> LiveState.Failed(LiveState.Reason.TOO_OLD)
        code == LiveErrors.NO_MIC -> LiveState.Failed(LiveState.Reason.NO_MIC)
        code.startsWith(LiveErrors.SCREENSHOT_FAILED) -> LiveState.Failed(LiveState.Reason.SCREENSHOT_FAILED, code)
        code == LOST -> LiveState.Failed(LiveState.Reason.LOST)
        else -> LiveState.Failed(LiveState.Reason.OTHER, code)
    }

    /** Receives the picture: a JSON line with its size, then the bytes in pieces. */
    private class PictureReceiver(
        private val picture: CompletableDeferred<ByteArray>,
        private val error: CompletableDeferred<String>,
    ) : DataChannel.Observer {
        private var expected = -1
        private val received = ByteArrayOutputStream()

        override fun onMessage(buffer: DataChannel.Buffer) {
            val bytes = ByteArray(buffer.data.remaining()).also { buffer.data.get(it) }
            if (!buffer.binary) {
                val message = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull() ?: return
                when (message.optString("t")) {
                    "meta" -> expected = message.optInt("bytes", -1)
                    "error" -> error.complete(message.optString("code", LiveErrors.FAILED))
                }
                return
            }
            received.write(bytes)
            if (expected > 0 && received.size() >= expected) picture.complete(received.toByteArray())
        }

        override fun onBufferedAmountChange(previousAmount: Long) = Unit
        override fun onStateChange() = Unit
    }

    /** Sends the child phone's sound to the loudspeaker while listening, and back afterwards. */
    private class SpeakerRoute(context: Context) {
        private val manager = context.getSystemService(AudioManager::class.java)
        private var previousMode = AudioManager.MODE_NORMAL

        @Suppress("DEPRECATION")
        fun on() {
            runCatching {
                previousMode = manager.mode
                manager.mode = AudioManager.MODE_IN_COMMUNICATION
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    manager.availableCommunicationDevices
                        .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                        ?.let { manager.setCommunicationDevice(it) }
                } else {
                    manager.isSpeakerphoneOn = true
                }
            }
        }

        @Suppress("DEPRECATION")
        fun off() {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    manager.clearCommunicationDevice()
                } else {
                    manager.isSpeakerphoneOn = false
                }
                manager.mode = previousMode
            }
        }
    }

    companion object {
        /** The child phone has this long to answer, which it does only while it is online. */
        const val ANSWER_TIMEOUT_MS = 25_000L
        const val CONNECT_TIMEOUT_MS = 20_000L
        private const val HANG_UP_TIMEOUT_MS = 5_000L
        const val PICTURE_TIMEOUT_MS = 30_000L
        /** Listening stops by itself after this long, on both phones. */
        const val MAX_LISTEN_MS = 30 * 60_000L
        /** A connection that stays interrupted this long is treated as lost. */
        const val DISCONNECTED_GRACE_MS = 10_000L
        private const val LOST = "lost"

        /** Returns when the connection has failed, closed, or stayed interrupted too long. */
        suspend fun waitUntilGone(events: LiveRtc.Events) {
            var downSince = 0L
            while (!events.ended.isCompleted) {
                if (events.state == PeerConnection.PeerConnectionState.DISCONNECTED) {
                    if (downSince == 0L) downSince = System.currentTimeMillis()
                    if (System.currentTimeMillis() - downSince > DISCONNECTED_GRACE_MS) return
                } else {
                    downSince = 0L
                }
                delay(500)
            }
        }
    }
}

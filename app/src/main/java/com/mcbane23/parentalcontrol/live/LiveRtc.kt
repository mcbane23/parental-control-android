package com.mcbane23.parentalcontrol.live

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * What a parent's phone and a child phone share to talk to each other directly (WebRTC).
 *
 * The two phones only use Firestore to exchange their connection details (see [LiveSignal]).
 * The picture and the sound then go straight from one phone to the other, encrypted, and are
 * never stored anywhere. Only Google's public STUN servers are used, which help each phone
 * find its own public address. There is no relay (TURN) server: on some mobile networks the
 * phones cannot reach each other directly, and then the connection fails.
 */
object LiveRtc {
    private const val TAG = "LiveRtc"
    private var shared: PeerConnectionFactory? = null

    /**
     * One thread for every WebRTC call that blocks (creating, closing and disposing a
     * connection). Those calls wait for WebRTC's own threads, so they must never run on the
     * main thread: a stuck one there froze the next session.
     */
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "live-rtc").apply { isDaemon = true } }
        .asCoroutineDispatcher()

    /** Where cleanup runs, so that nobody waits for it. */
    private val cleanupScope = CoroutineScope(SupervisorJob() + thread)

    private val iceServers = listOf(
        PeerConnection.IceServer.builder(
            listOf(
                "stun:stun.l.google.com:19302",
                "stun:stun1.l.google.com:19302",
                "stun:stun2.l.google.com:19302",
            ),
        ).createIceServer(),
    )

    /**
     * The one factory of this app process, made on first use and kept. A new factory for every
     * session, disposed afterwards, is what WebRTC does not cope with well: the second session
     * could hang while the first one's factory was still being torn down.
     */
    @Synchronized
    private fun factory(context: Context): PeerConnectionFactory {
        shared?.let { return it }
        val app = context.applicationContext
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions(),
        )
        val audio = JavaAudioDeviceModule.builder(app)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()
        val made = PeerConnectionFactory.builder()
            .setAudioDeviceModule(audio)
            .createPeerConnectionFactory()
        // The factory keeps its own reference.
        audio.release()
        shared = made
        return made
    }

    /**
     * Runs [block] on the WebRTC thread and waits at most [timeoutMs] for it. Throws [Stalled]
     * naming [step] when it takes longer, instead of waiting for ever.
     */
    suspend fun <T> onRtcThread(step: String, timeoutMs: Long = STEP_TIMEOUT_MS, block: () -> T): T {
        val result = CompletableDeferred<Result<T>>()
        cleanupScope.launch { result.complete(runCatching(block)) }
        val done = withTimeoutOrNull(timeoutMs) { result.await() } ?: throw Stalled(step)
        return done.getOrThrow()
    }

    /** Waits at most [timeoutMs] for [block], one step of setting up a connection. */
    suspend fun <T> step(step: String, timeoutMs: Long = STEP_TIMEOUT_MS, block: suspend () -> T): T =
        withTimeoutOrNull(timeoutMs) { block() } ?: throw Stalled(step)

    /** A new connection, made on the WebRTC thread. */
    suspend fun newPeer(context: Context, events: Events): PeerConnection =
        onRtcThread("create") {
            factory(context).createPeerConnection(configuration(), events) ?: error("no connection")
        }

    /** The factory, for audio sources and tracks. Made on the WebRTC thread. */
    suspend fun sharedFactory(context: Context): PeerConnectionFactory = onRtcThread("factory") { factory(context) }

    /**
     * Closes and frees a session's parts in the background, in order. The caller does not wait,
     * so a close that hangs can never hold up the screen or the next session.
     */
    fun release(vararg steps: () -> Unit) {
        cleanupScope.launch {
            for (step in steps) {
                runCatching(step).onFailure { Log.w(TAG, "cleanup failed", it) }
            }
        }
    }

    /** A step of setting up a connection that never finished. */
    class Stalled(val step: String) : Exception("stalled: $step")

    fun configuration(): PeerConnection.RTCConfiguration =
        PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_ONCE
        }

    /**
     * Waits until the phone has found all its addresses, so that they all travel in the one
     * offer or answer. Gives up after [timeoutMs] and goes on with the addresses found so far.
     */
    suspend fun awaitGathering(events: Events, timeoutMs: Long = GATHER_TIMEOUT_MS) {
        withTimeoutOrNull(timeoutMs) { events.gathered.await() }
    }

    const val GATHER_TIMEOUT_MS = 6_000L
    /** The longest any single setup step may take. */
    const val STEP_TIMEOUT_MS = 10_000L
    /** Data channel messages are kept small, as some WebRTC versions refuse large ones. */
    const val CHUNK_BYTES = 16 * 1024
    /** How much may wait to be sent before the sender pauses. */
    const val MAX_BUFFERED_BYTES = 1024L * 1024L

    /** The events of one connection, as something to wait for. */
    class Events : PeerConnection.Observer {
        val gathered = CompletableDeferred<Unit>()
        val connected = CompletableDeferred<Unit>()
        /** Completes when the connection fails or is closed for good. */
        val ended = CompletableDeferred<Unit>()
        @Volatile var state: PeerConnection.PeerConnectionState = PeerConnection.PeerConnectionState.NEW
            private set
        @Volatile var onDataChannel: (DataChannel) -> Unit = {}

        override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
            Log.d(TAG, "connection $newState")
            state = newState
            when (newState) {
                PeerConnection.PeerConnectionState.CONNECTED -> connected.complete(Unit)
                PeerConnection.PeerConnectionState.FAILED,
                PeerConnection.PeerConnectionState.CLOSED -> ended.complete(Unit)
                else -> Unit
            }
        }

        // Some WebRTC builds report the overall state late; the ICE state says the same sooner.
        override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState) {
            Log.d(TAG, "ice $newState")
            when (newState) {
                PeerConnection.IceConnectionState.CONNECTED,
                PeerConnection.IceConnectionState.COMPLETED -> connected.complete(Unit)
                PeerConnection.IceConnectionState.FAILED -> ended.complete(Unit)
                else -> Unit
            }
        }

        override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState) {
            if (newState == PeerConnection.IceGatheringState.COMPLETE) gathered.complete(Unit)
        }

        override fun onDataChannel(channel: DataChannel) = onDataChannel.invoke(channel)

        override fun onSignalingChange(newState: PeerConnection.SignalingState) = Unit
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceCandidate(candidate: IceCandidate) = Unit
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
        override fun onAddStream(stream: MediaStream) = Unit
        override fun onRemoveStream(stream: MediaStream) = Unit
        override fun onRenegotiationNeeded() = Unit
    }
}

suspend fun PeerConnection.awaitOffer(): SessionDescription = suspendCancellableCoroutine<SessionDescription> { cont ->
    createOffer(CreateObserver { result -> result.fold({ cont.resume(it) }, { cont.resumeWithException(it) }) }, MediaConstraints())
}

suspend fun PeerConnection.awaitAnswer(): SessionDescription = suspendCancellableCoroutine<SessionDescription> { cont ->
    createAnswer(CreateObserver { result -> result.fold({ cont.resume(it) }, { cont.resumeWithException(it) }) }, MediaConstraints())
}

suspend fun PeerConnection.awaitSetLocal(description: SessionDescription) {
    suspendCancellableCoroutine<Unit> { cont ->
        setLocalDescription(SetObserver { result -> result.fold({ cont.resume(Unit) }, { cont.resumeWithException(it) }) }, description)
    }
}

suspend fun PeerConnection.awaitSetRemote(description: SessionDescription) {
    suspendCancellableCoroutine<Unit> { cont ->
        setRemoteDescription(SetObserver { result -> result.fold({ cont.resume(Unit) }, { cont.resumeWithException(it) }) }, description)
    }
}

private class CreateObserver(private val done: (Result<SessionDescription>) -> Unit) : SdpObserver {
    override fun onCreateSuccess(description: SessionDescription) = done(Result.success(description))
    override fun onCreateFailure(error: String?) = done(Result.failure(IllegalStateException(error ?: "create failed")))
    override fun onSetSuccess() = Unit
    override fun onSetFailure(error: String?) = Unit
}

private class SetObserver(private val done: (Result<Unit>) -> Unit) : SdpObserver {
    override fun onCreateSuccess(description: SessionDescription) = Unit
    override fun onCreateFailure(error: String?) = Unit
    override fun onSetSuccess() = done(Result.success(Unit))
    override fun onSetFailure(error: String?) = done(Result.failure(IllegalStateException(error ?: "set failed")))
}

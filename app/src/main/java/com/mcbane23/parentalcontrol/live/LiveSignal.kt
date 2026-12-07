package com.mcbane23.parentalcontrol.live

import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/** What a parent asks a child phone for. */
enum class LiveKind(val id: String) {
    SCREENSHOT("screenshot"),
    LISTEN("listen"),
    ;

    companion object {
        fun of(id: String?): LiveKind? = entries.firstOrNull { it.id == id }
    }
}

/** A parent's request, as the child phone reads it. */
data class LiveRequest(
    val sid: String,
    val kind: LiveKind,
    /** The parent phone's connection offer (SDP). */
    val offer: String,
    /** When the parent asked, by the server's clock, in milliseconds. 0 while unknown. */
    val atMillis: Long,
    /** The parent has hung up. */
    val stop: Boolean,
)

/** The child phone's answer: either its connection details, or why it cannot. */
data class LiveReply(val sid: String, val answer: String?, val error: String?)

/** Why a child phone could not do what was asked. Sent as [LiveReply.error]. */
object LiveErrors {
    const val SCREEN_OFF = "screen_off"
    const val TOO_OLD = "too_old"
    const val NO_MIC = "no_mic"
    const val SCREENSHOT_FAILED = "screenshot_failed"
    const val FAILED = "failed"
}

/**
 * The two documents that carry the connection details between a parent's phone and a child
 * phone. Nothing of the picture or the sound passes through here.
 *
 * Under families/{familyId}/devices/{childUid}:
 *  - settings/live -> sid, kind, offer, from, at, stop: written by a parent with full control
 *  - reports/live  -> sid, answer or error, at: written by the child phone
 *
 * Both fall under the security rules that already cover settings and reports, so no rule
 * change is needed: only parents with full control can ask, and only the phone itself answers.
 */
class LiveSignal(private val db: FirebaseFirestore) {

    private fun device(familyId: String, childUid: String): DocumentReference =
        db.collection("families").document(familyId).collection("devices").document(childUid)

    private fun requestDoc(familyId: String, childUid: String) =
        device(familyId, childUid).collection("settings").document("live")

    private fun replyDoc(familyId: String, childUid: String) =
        device(familyId, childUid).collection("reports").document("live")

    suspend fun ask(familyId: String, childUid: String, sid: String, kind: LiveKind, offer: String, fromUid: String) {
        requestDoc(familyId, childUid).set(
            mapOf(
                "sid" to sid,
                "kind" to kind.id,
                "offer" to offer,
                "from" to fromUid,
                "at" to FieldValue.serverTimestamp(),
                "stop" to false,
            ),
        ).await()
    }

    /** The parent hangs up. Only touches the request if it is still this one. */
    suspend fun hangUp(familyId: String, childUid: String, sid: String) {
        val doc = requestDoc(familyId, childUid)
        db.runTransaction { tx ->
            val current = tx.get(doc)
            if (current.getString("sid") == sid) tx.set(doc, mapOf("stop" to true), SetOptions.merge())
        }.await()
    }

    /** On the child phone: the latest request. */
    fun requests(familyId: String, childUid: String): Flow<LiveRequest?> =
        requestDoc(familyId, childUid).snapshots { doc ->
            val sid = doc.getString("sid") ?: return@snapshots null
            val kind = LiveKind.of(doc.getString("kind")) ?: return@snapshots null
            LiveRequest(
                sid = sid,
                kind = kind,
                offer = doc.getString("offer").orEmpty(),
                atMillis = doc.getTimestamp("at", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    ?.toDate()?.time ?: 0L,
                stop = doc.getBoolean("stop") == true,
            )
        }

    /** On the child phone. */
    suspend fun reply(familyId: String, childUid: String, sid: String, answer: String? = null, error: String? = null) {
        replyDoc(familyId, childUid).set(
            buildMap<String, Any> {
                put("sid", sid)
                answer?.let { put("answer", it) }
                error?.let { put("error", it) }
                put("at", FieldValue.serverTimestamp())
            },
        ).await()
    }

    /** On the parent's phone: the child phone's latest reply. */
    fun replies(familyId: String, childUid: String): Flow<LiveReply?> =
        replyDoc(familyId, childUid).snapshots { doc ->
            val sid = doc.getString("sid") ?: return@snapshots null
            LiveReply(sid, doc.getString("answer"), doc.getString("error"))
        }

    private fun <T> DocumentReference.snapshots(map: (DocumentSnapshot) -> T): Flow<T> = callbackFlow {
        val registration = addSnapshotListener { snapshot, error ->
            if (error != null) {
                close(error)
                return@addSnapshotListener
            }
            if (snapshot != null) trySend(map(snapshot))
        }
        awaitClose { registration.remove() }
    }
}

package com.mcbane23.parentalcontrol.data

import com.google.firebase.Timestamp
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.Source
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.Date

class PairingException(message: String) : Exception(message)

/**
 * All Firebase access for accounts, families and pairing.
 *
 * Firestore layout:
 *  - users/{uid}                    -> familyId, role
 *  - families/{familyId}            -> name, ownerUid, createdAt
 *  - families/{familyId}/members/{uid} -> name, role, owner, fullControl, code
 *  - pairingCodes/{code}            -> familyId, familyName, role, createdBy, expiresAt
 *                                      (a parent inviting another parent)
 *  - pairingRequests/{code}         -> deviceUid, createdAt
 *                                      (a child phone showing its code, until a parent uses it)
 *
 * [DeviceRepository] and [PushRepository] describe what else lives under a family.
 *
 * The matching security rules are in firestore.rules at the repository root.
 */
class FamilyRepository(
    private val auth: FirebaseAuth,
    private val db: FirebaseFirestore,
) {
    val currentUid: String? get() = auth.currentUser?.uid
    val isAnonymous: Boolean get() = auth.currentUser?.isAnonymous == true
    val accountName: String? get() = auth.currentUser?.displayName

    suspend fun signInWithGoogle(credential: AuthCredential) {
        auth.signInWithCredential(credential).await()
    }

    suspend fun signInChildDevice() {
        if (auth.currentUser == null) auth.signInAnonymously().await()
    }

    fun signOut() = auth.signOut()

    /**
     * Proves again who is signed in, with a credential from a fresh Google sign-in. Fails
     * when it belongs to another account. Firebase only deletes a sign-in confirmed like this.
     */
    suspend fun confirmSignIn(credential: AuthCredential) {
        requireNotNull(auth.currentUser) { "Not signed in" }.reauthenticate(credential).await()
    }

    /** Removes the signed-in account from Firebase itself, which also signs it out. */
    suspend fun deleteSignIn() {
        auth.currentUser?.delete()?.await()
    }

    /**
     * On a child phone whose family is gone: removes its nameless sign-in, or at least
     * signs it out, so the phone is back where it was before pairing.
     */
    suspend fun dropChildSignIn() {
        val user = auth.currentUser ?: return
        if (!user.isAnonymous) return
        runCatching { user.delete().await() }
        auth.signOut()
    }

    /**
     * Emits once the server says that [uid] no longer belongs to any family: its family was
     * deleted, or a parent deleted their account on another phone. Says nothing while
     * offline, because a missing answer is not a removal.
     */
    fun removedFromFamily(uid: String): Flow<Unit> = callbackFlow {
        val registration = db.collection(USERS).document(uid).addSnapshotListener { snapshot, error ->
            if (error != null) {
                close(error)
                return@addSnapshotListener
            }
            if (snapshot != null && !snapshot.exists() && !snapshot.metadata.isFromCache) trySend(Unit)
        }
        awaitClose { registration.remove() }
    }

    /**
     * Deletes the whole family: what its child phones reported, the rules, zones and PIN set
     * for them, every member, the notification entries and unused pairing codes. Only the
     * main parent may do this; the security rules enforce it.
     *
     * Everything is read from the server, so nothing is left behind because this phone did
     * not know about it. The family itself goes last and together with the main parent's own
     * entries, so that a run that was cut short can simply be repeated.
     */
    suspend fun deleteFamily(familyId: String) {
        val uid = requireNotNull(currentUid) { "Not signed in" }
        val family = db.collection(FAMILIES).document(familyId)

        // First the two things only the newest security rules allow, so that with older
        // rules this stops before anything is deleted.
        family.collection(PUSH_TOKENS).get(Source.SERVER).await().deleteAll()
        db.collection(CODES).whereEqualTo("familyId", familyId).get(Source.SERVER).await().deleteAll()

        val members = family.collection(MEMBERS).get(Source.SERVER).await()
        val devices = family.collection(DEVICES).get(Source.SERVER).await()
        // A phone that never reported has a member entry but no device document, and its
        // rules still sit below where that document would be.
        for (deviceId in (devices.documents.map { it.id } + members.documents.map { it.id }).toSet()) {
            val device = family.collection(DEVICES).document(deviceId)
            device.collection(REPORTS).get(Source.SERVER).await().deleteAll()
            device.collection(SETTINGS).get(Source.SERVER).await().deleteAll()
            device.delete().await()
        }
        for (member in members.documents) {
            if (member.id == uid) continue
            db.collection(USERS).document(member.id).delete().await()
            member.reference.delete().await()
        }

        val batch = db.batch()
        batch.delete(family.collection(MEMBERS).document(uid))
        batch.delete(db.collection(USERS).document(uid))
        batch.delete(family)
        batch.commit().await()
    }

    /**
     * Takes a parent who is not the main parent out of the family: their entry, their
     * notification entries and the pairing codes they made. The family stays for the others.
     */
    suspend fun leaveFamily(familyId: String) {
        val uid = requireNotNull(currentUid) { "Not signed in" }
        val family = db.collection(FAMILIES).document(familyId)
        family.collection(PUSH_TOKENS).whereEqualTo("uid", uid).get(Source.SERVER).await().deleteAll()
        db.collection(CODES).whereEqualTo("createdBy", uid).get(Source.SERVER).await().deleteAll()

        val batch = db.batch()
        batch.delete(family.collection(MEMBERS).document(uid))
        batch.delete(db.collection(USERS).document(uid))
        batch.commit().await()
    }

    private suspend fun QuerySnapshot.deleteAll() {
        for (doc in documents) doc.reference.delete().await()
    }

    suspend fun loadProfile(): UserProfile? {
        val uid = currentUid ?: return null
        val doc = db.collection(USERS).document(uid).get().await()
        val familyId = doc.getString("familyId") ?: return null
        val role = Role.fromId(doc.getString("role")) ?: return null
        return UserProfile(uid, familyId, role)
    }

    suspend fun loadFamily(familyId: String): Family? {
        val doc = db.collection(FAMILIES).document(familyId).get().await()
        if (!doc.exists()) return null
        return Family(
            id = doc.id,
            name = doc.getString("name").orEmpty(),
            ownerUid = doc.getString("ownerUid").orEmpty(),
        )
    }

    /** Creates a family with the signed-in parent as its owner. */
    suspend fun createFamily(familyName: String, parentName: String): UserProfile {
        val uid = requireNotNull(currentUid) { "Not signed in" }
        val familyRef = db.collection(FAMILIES).document()
        val batch = db.batch()
        batch.set(
            familyRef,
            mapOf(
                "name" to familyName,
                "ownerUid" to uid,
                "createdAt" to Timestamp.now(),
            ),
        )
        batch.set(
            familyRef.collection(MEMBERS).document(uid),
            mapOf(
                "name" to parentName,
                "role" to Role.PARENT.id,
                "owner" to true,
                "fullControl" to true,
            ),
        )
        batch.set(
            db.collection(USERS).document(uid),
            mapOf("familyId" to familyRef.id, "role" to Role.PARENT.id),
        )
        batch.commit().await()
        return UserProfile(uid, familyRef.id, Role.PARENT)
    }

    /**
     * On a child phone: puts up a fresh code that a parent types or scans to add this phone
     * to their family, and takes back the codes it showed before. The server stamps the time,
     * so a wrong clock on the phone does not matter; the code is good for
     * [PairingCodes.VALID_MINUTES] from then.
     */
    suspend fun createPairingRequest(): PairingCode {
        val uid = requireNotNull(currentUid) { "Not signed in" }
        deletePairingRequests()
        var failure: Exception? = null
        // A code that another phone is showing right now is refused; another one is tried.
        repeat(CODE_ATTEMPTS) {
            val code = PairingCodes.generate()
            try {
                db.collection(REQUESTS).document(code)
                    .set(mapOf("deviceUid" to uid, "createdAt" to FieldValue.serverTimestamp()))
                    .await()
                return PairingCode(code, Role.CHILD, System.currentTimeMillis() + PairingCodes.VALID_MINUTES * 60_000)
            } catch (e: FirebaseFirestoreException) {
                if (e.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
                failure = e
            }
        }
        throw checkNotNull(failure)
    }

    /** On a child phone: takes back every code it is still showing. */
    suspend fun deletePairingRequests() {
        val uid = currentUid ?: return
        db.collection(REQUESTS).whereEqualTo("deviceUid", uid).get(Source.SERVER).await().deleteAll()
    }

    /** On a child phone: emits once a parent has added it to a family. */
    fun joinedFamily(uid: String): Flow<Unit> = callbackFlow {
        val registration = db.collection(USERS).document(uid).addSnapshotListener { snapshot, error ->
            if (error != null) {
                close(error)
                return@addSnapshotListener
            }
            if (snapshot != null && snapshot.exists()) trySend(Unit)
        }
        awaitClose { registration.remove() }
    }

    /**
     * On a parent's phone: adds the child phone that is showing [rawCode] to the family, as
     * [name]. One write creates its entries and uses up the code, so a code pairs one phone
     * once. Only parents with full control may do this; the security rules enforce it.
     * Returns the child phone's uid.
     */
    suspend fun pairChildDevice(familyId: String, rawCode: String, name: String): String {
        val code = PairingCodes.normalize(rawCode)
        if (!PairingCodes.isWellFormed(code)) {
            throw PairingException("The code should be ${PairingCodes.LENGTH} letters and digits.")
        }
        val requestRef = db.collection(REQUESTS).document(code)
        val request = try {
            requestRef.get(Source.SERVER).await()
        } catch (e: FirebaseFirestoreException) {
            if (e.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
            throw PairingException("Pairing needs the newest Firestore rules. See docs/firebase-setup.md.")
        }
        val deviceUid = request.getString("deviceUid")
            ?: throw PairingException("That code was not found. Check it against the child's phone and try again.")

        val batch = db.batch()
        batch.set(
            db.collection(FAMILIES).document(familyId).collection(MEMBERS).document(deviceUid),
            mapOf(
                "name" to name,
                "role" to Role.CHILD.id,
                "owner" to false,
                "fullControl" to false,
                "code" to code,
            ),
        )
        batch.set(
            db.collection(USERS).document(deviceUid),
            mapOf("familyId" to familyId, "role" to Role.CHILD.id),
        )
        batch.delete(requestRef)
        try {
            batch.commit().await()
        } catch (e: FirebaseFirestoreException) {
            if (e.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
            throw PairingException("That code no longer works. Use the code the child's phone shows now.")
        }
        return deviceUid
    }

    /** Creates a short-lived code that lets a second parent join the family. */
    suspend fun createPairingCode(family: Family, role: Role): PairingCode {
        val uid = requireNotNull(currentUid) { "Not signed in" }
        val code = PairingCodes.generate()
        val expiresAt = System.currentTimeMillis() + PairingCodes.VALID_MINUTES * 60_000
        db.collection(CODES).document(code).set(
            mapOf(
                "familyId" to family.id,
                "familyName" to family.name,
                "role" to role.id,
                "createdBy" to uid,
                "expiresAt" to Timestamp(Date(expiresAt)),
            ),
        ).await()
        return PairingCode(code, role, expiresAt)
    }

    /** Joins the family a pairing code belongs to. The caller must already be signed in. */
    suspend fun joinWithCode(rawCode: String, name: String, expectedRole: Role): UserProfile {
        val uid = requireNotNull(currentUid) { "Not signed in" }
        val code = PairingCodes.normalize(rawCode)
        if (!PairingCodes.isWellFormed(code)) {
            throw PairingException("The code should be ${PairingCodes.LENGTH} letters and digits.")
        }
        val codeRef = db.collection(CODES).document(code)
        val codeDoc = codeRef.get().await()
        if (!codeDoc.exists()) throw PairingException("That code was not found. Check it and try again.")
        val expiresAt = codeDoc.getTimestamp("expiresAt")?.toDate()?.time ?: 0L
        if (expiresAt < System.currentTimeMillis()) {
            throw PairingException("That code has expired. Ask for a new one.")
        }
        val role = Role.fromId(codeDoc.getString("role"))
        if (role != expectedRole) {
            throw PairingException(
                if (expectedRole == Role.CHILD) "That code is for inviting a parent, not for a child's phone."
                else "That code is for a child's phone, not for inviting a parent.",
            )
        }
        val familyId = codeDoc.getString("familyId")
            ?: throw PairingException("That code is not valid.")

        val batch = db.batch()
        batch.set(
            db.collection(FAMILIES).document(familyId).collection(MEMBERS).document(uid),
            mapOf(
                "name" to name,
                "role" to expectedRole.id,
                "owner" to false,
                "fullControl" to false,
                "code" to code,
            ),
        )
        batch.set(
            db.collection(USERS).document(uid),
            mapOf("familyId" to familyId, "role" to expectedRole.id),
        )
        batch.commit().await()

        // A code is single use. Failing to remove it is harmless because it expires anyway.
        runCatching { codeRef.delete().await() }
        return UserProfile(uid, familyId, expectedRole)
    }

    fun members(familyId: String): Flow<List<Member>> = callbackFlow {
        val registration: ListenerRegistration = db.collection(FAMILIES).document(familyId)
            .collection(MEMBERS)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val list = snapshot?.documents.orEmpty().mapNotNull { it.toMember() }
                    .sortedWith(compareByDescending<Member> { it.owner }.thenBy { it.role }.thenBy { it.name })
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    /** Only the family owner may do this; the security rules enforce it. */
    suspend fun setFullControl(familyId: String, memberUid: String, fullControl: Boolean) {
        db.collection(FAMILIES).document(familyId).collection(MEMBERS).document(memberUid)
            .update("fullControl", fullControl).await()
    }

    /**
     * Changes the name a child phone is shown under. Parents with full control may do this;
     * the security rules enforce it.
     */
    suspend fun renameMember(familyId: String, memberUid: String, name: String) {
        db.collection(FAMILIES).document(familyId).collection(MEMBERS).document(memberUid)
            .update("name", name).await()
    }

    private fun DocumentSnapshot.toMember(): Member? {
        val role = Role.fromId(getString("role")) ?: return null
        return Member(
            uid = id,
            name = getString("name").orEmpty(),
            role = role,
            owner = getBoolean("owner") == true,
            fullControl = getBoolean("fullControl") == true,
        )
    }

    private companion object {
        const val USERS = "users"
        const val FAMILIES = "families"
        const val MEMBERS = "members"
        const val CODES = "pairingCodes"
        const val REQUESTS = "pairingRequests"
        const val CODE_ATTEMPTS = 3
        const val PUSH_TOKENS = "pushTokens"
        const val DEVICES = "devices"
        const val REPORTS = "reports"
        const val SETTINGS = "settings"
    }
}

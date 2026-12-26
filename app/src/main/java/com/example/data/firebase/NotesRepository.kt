package com.example.data.firebase

import com.example.data.model.Conversation
import com.example.data.model.NoteItem
import com.example.data.model.PublicProfile
import com.example.data.model.VybesTrack
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/**
 * Firestore repository for Instagram-style 24-hour Notes with optional music sharing,
 * server-enforced audience targeting (PUBLIC / FOLLOWERS / CLOSE_FRIENDS),
 * atomic transactional likes, and direct-message replies.
 */
class NotesRepository(
    private val db: FirebaseFirestore,
    private val socialRepo: VybesRepository
) {
    private val notesCol = db.collection("notes")

    private fun requireUid(): String =
        Firebase.auth.currentUser?.uid ?: throw IllegalStateException("Authentication required.")

    /**
     * Privacy-partitioned Notes stream matching strict Firestore rules:
     * 1) Owner's own note
     * 2) Active PUBLIC notes from public accounts
     * 3) Active CLOSE_FRIENDS notes explicitly including [uid]
     * 4) Individual note reads (`get`) for each approved followed user (rule checks FOLLOWERS/CLOSE_FRIENDS live)
     */
    fun observeActiveNotes(
        uid: String = Firebase.auth.currentUser?.uid.orEmpty(),
        followingIds: Set<String> = emptySet()
    ): Flow<List<NoteItem>> = callbackFlow {
        if (uid.isBlank()) {
            trySend(emptyList())
            awaitClose { }
            return@callbackFlow
        }
        val buckets = LinkedHashMap<String, List<NoteItem>>()
        val regs = mutableListOf<ListenerRegistration>()

        fun emitMerged() {
            val now = System.currentTimeMillis()
            val merged = buckets.values
                .flatten()
                .filter { it.userId == uid || it.isActive(now) }
                .distinctBy { it.userId }
                .sortedByDescending { it.updatedAt ?: Timestamp(0, 0) }
            trySend(merged)
        }

        val now = System.currentTimeMillis()

        // 1. My own note (exact doc get avoids index & lets owner manage expired note)
        regs += notesCol.document(uid).addSnapshotListener { snap, err ->
            if (err != null) return@addSnapshotListener
            val item = snap?.takeIf { it.exists() }?.toObject(NoteItem::class.java)
            buckets["me"] = listOfNotNull(item)
            emitMerged()
        }

        // 2. Active PUBLIC notes from public accounts
        regs += notesCol
            .whereEqualTo("authorPrivate", false)
            .whereEqualTo("audience", "PUBLIC")
            .whereGreaterThan("expiresAtMs", now)
            .orderBy("expiresAtMs", Query.Direction.DESCENDING)
            .limit(40)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    buckets["public"] = emptyList()
                    emitMerged()
                    return@addSnapshotListener
                }
                buckets["public"] = snap?.documents
                    ?.mapNotNull { it.toObject(NoteItem::class.java) }
                    .orEmpty()
                emitMerged()
            }

        // 3. Active CLOSE_FRIENDS notes where I am listed
        regs += notesCol
            .whereEqualTo("audience", "CLOSE_FRIENDS")
            .whereArrayContains("closeFriendUids", uid)
            .whereGreaterThan("expiresAtMs", now)
            .orderBy("expiresAtMs", Query.Direction.DESCENDING)
            .limit(40)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    buckets["close_friends"] = emptyList()
                    emitMerged()
                    return@addSnapshotListener
                }
                buckets["close_friends"] = snap?.documents
                    ?.mapNotNull { it.toObject(NoteItem::class.java) }
                    .orEmpty()
                emitMerged()
            }

        // 4. Individual doc listeners for approved followed users (authoritatively checked by rules)
        followingIds.filter { it != uid }.take(30).forEach { followedUid ->
            regs += notesCol.document(followedUid).addSnapshotListener { snap, err ->
                if (err != null) {
                    buckets["f_$followedUid"] = emptyList()
                    emitMerged()
                    return@addSnapshotListener
                }
                val item = snap?.takeIf { it.exists() }?.toObject(NoteItem::class.java)
                buckets["f_$followedUid"] = listOfNotNull(item)
                emitMerged()
            }
        }

        awaitClose { regs.forEach { it.remove() } }
    }

    suspend fun publishNote(
        author: PublicProfile,
        text: String,
        emoji: String,
        audience: String,
        attachedTrack: VybesTrack?,
        closeFriendUids: List<String> = emptyList()
    ): Result<Unit> = runCatching {
        val uid = requireUid()
        val safeText = text.trim().take(60)
        val safeEmoji = emoji.trim().take(12)
        val safeAudience = when (audience) {
            "PUBLIC" -> "PUBLIC"
            "CLOSE_FRIENDS" -> "CLOSE_FRIENDS"
            else -> "FOLLOWERS"
        }
        val safeCloseFriends = if (safeAudience == "CLOSE_FRIENDS") {
            closeFriendUids.filter { it.isNotBlank() && it != uid }.distinct().take(100)
        } else {
            emptyList()
        }
        if (safeText.isBlank() && safeEmoji.isBlank() && attachedTrack == null) {
            error("Add a thought, emoji, or song to publish your Note.")
        }
        val now = System.currentTimeMillis()
        val expiresAtMs = now + NOTE_TTL_MS
        val streamUrl = attachedTrack?.let { it.remoteStreamUrl.ifBlank { it.streamUrl } }.orEmpty().take(2000)

        val payload = hashMapOf<String, Any>(
            "userId" to uid,
            "authorName" to author.displayName.trim().take(80).ifBlank { "VYBES User" },
            "authorUsername" to author.username.trim().take(40).ifBlank { "vybes" },
            "authorAvatarUrl" to author.avatarUrl.take(200000),
            "authorPrivate" to author.privateAccount,
            "text" to safeText,
            "emoji" to safeEmoji,
            "audience" to safeAudience,
            "closeFriendUids" to safeCloseFriends,
            "attachedTrackId" to (attachedTrack?.trackId.orEmpty().take(160)),
            "attachedTrackTitle" to (attachedTrack?.title.orEmpty().take(200)),
            "attachedTrackArtist" to (attachedTrack?.artist.orEmpty().take(160)),
            "attachedTrackArtUrl" to (attachedTrack?.artworkUrl.orEmpty().take(2000)),
            "attachedTrackStreamUrl" to streamUrl,
            "attachedTrackDurationMs" to (attachedTrack?.durationMs ?: 0L).coerceIn(0L, 7_200_000L),
            "likedByUids" to emptyList<String>(),
            "expiresAtMs" to expiresAtMs,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        notesCol.document(uid).set(payload).await()
    }

    suspend fun deleteMyNote(): Result<Unit> = runCatching {
        val uid = requireUid()
        notesCol.document(uid).delete().await()
    }

    /**
     * Atomic transactional like/unlike using [FieldValue.arrayUnion] / [FieldValue.arrayRemove]
     * so concurrent likes from multiple users never overwrite one another.
     */
    suspend fun toggleLikeNote(note: NoteItem, actor: PublicProfile): Result<Unit> = runCatching {
        val uid = requireUid()
        val noteRef = notesCol.document(note.userId)
        val didLike = db.runTransaction { tx ->
            val snap = tx.get(noteRef)
            if (!snap.exists()) {
                throw IllegalStateException("This Note is no longer available.")
            }
            @Suppress("UNCHECKED_CAST")
            val currentLikes = (snap.get("likedByUids") as? List<String>).orEmpty()
            val alreadyLiked = uid in currentLikes
            val op = if (alreadyLiked) FieldValue.arrayRemove(uid) else FieldValue.arrayUnion(uid)
            tx.update(
                noteRef,
                mapOf(
                    "likedByUids" to op,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            !alreadyLiked
        }.await()

        if (didLike && note.userId != uid) {
            val preview = note.text.ifBlank { note.attachedTrackTitle.ifBlank { note.emoji } }.take(40)
            runCatching {
                db.collection("users").document(note.userId).collection("notifications").add(
                    mapOf(
                        "targetUserId" to note.userId,
                        "senderId" to uid,
                        "senderName" to actor.displayName.take(80).ifBlank { "VYBES User" },
                        "senderAvatarUrl" to actor.avatarUrl.take(200000),
                        "type" to "LIKE",
                        "message" to "liked your Note: \"$preview\"",
                        "refId" to note.userId,
                        "readFlag" to false,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        }
    }

    suspend fun replyToNote(
        note: NoteItem,
        myProfile: PublicProfile,
        otherProfile: PublicProfile,
        replyText: String
    ): Result<String> = runCatching {
        val clean = replyText.trim().take(1000)
        if (clean.isBlank()) error("Enter a reply message.")
        val convId = socialRepo.createOrOpenDirectChat(myProfile, otherProfile).getOrThrow()
        val sortedIds = listOf(myProfile.userId, otherProfile.userId).sorted()
        val conversation = Conversation(
            id = convId,
            memberUids = sortedIds,
            memberNames = mapOf(
                myProfile.userId to myProfile.displayName.ifBlank { "Me" },
                otherProfile.userId to otherProfile.displayName.ifBlank { "VYBES User" }
            ),
            memberAvatars = mapOf(
                myProfile.userId to myProfile.avatarUrl,
                otherProfile.userId to otherProfile.avatarUrl
            ),
            groupChat = false
        )
        val noteQuote = note.text.ifBlank { note.attachedTrackTitle.ifBlank { note.emoji } }.take(60)
        socialRepo.sendMessage(
            conversation = conversation,
            sender = myProfile,
            text = "Replied to Note \"$noteQuote\": $clean",
            messageType = "TEXT"
        ).getOrThrow()
        convId
    }

    companion object {
        const val NOTE_TTL_MS = 24L * 60L * 60L * 1000L
    }
}

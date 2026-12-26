package com.example.data.firebase

import com.example.data.model.ChatMessage
import com.example.data.model.Comment
import com.example.data.model.Conversation
import com.example.data.model.NoteItem
import com.example.data.model.PagedResult
import com.example.data.model.PaginationLogic
import com.example.data.model.Playlist
import com.example.data.model.Post
import com.example.data.model.PublicProfile
import com.example.data.model.Reel
import com.example.data.model.Story
import com.example.util.MediaUtils
import com.example.util.ReelNotificationPolicy
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/**
 * Dedicated Phase 2.3 repository providing:
 * - Cursor-based Firestore pagination with deterministic tie-breaker ordering
 * - Stale/deleted cursor resilience
 * - Deduplicated, threshold-guarded Reel view recording (server-authoritative viewsCount)
 * - Comment likes, replies, and Reel comment moderation
 * - Owner-only post pinning (max 3) and creator category editing
 * - Membership-checked DM forwarding with original sender attribution
 */
class VybesPaginationRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private val estimate = DocumentSnapshot.ServerTimestampBehavior.ESTIMATE

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google.")

    private suspend inline fun <T> executePage(
        baseQuery: Query,
        pageSize: Int,
        cursor: DocumentSnapshot?,
        crossinline mapper: (DocumentSnapshot) -> T?
    ): Result<PagedResult<T>> = try {
        val safeSize = pageSize.coerceIn(1, 50)
        // Fetch +1 to reliably determine whether more pages remain.
        val targetLimit = (safeSize + 1).toLong()
        val finalQuery = if (cursor != null) {
            baseQuery.startAfter(cursor).limit(targetLimit)
        } else {
            baseQuery.limit(targetLimit)
        }
        val snap = finalQuery.get().await()
        val docs = snap.documents
        val hasMore = docs.size > safeSize
        val pageDocs = if (hasMore) docs.take(safeSize) else docs
        val items = pageDocs.mapNotNull(mapper)
        Result.success(
            PagedResult(
                items = items,
                lastCursor = pageDocs.lastOrNull(),
                hasMore = hasMore
            )
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: FirebaseFirestoreException) {
        // Stale or incompatible cursor -> signal caller to reset safely.
        if (cursor != null && (
                e.code == FirebaseFirestoreException.Code.NOT_FOUND ||
                    e.code == FirebaseFirestoreException.Code.INVALID_ARGUMENT
                )
        ) {
            Result.failure(StaleCursorException("Pagination cursor expired; refreshing feed.", e))
        } else {
            Result.failure(e)
        }
    } catch (e: Exception) {
        Result.failure(e)
    }

    // --- 1. Cursor-Based Pagination ---

    suspend fun fetchForYouPostsPage(
        pageSize: Int = PaginationLogic.DEFAULT_POSTS_PAGE_SIZE,
        cursor: DocumentSnapshot? = null
    ): Result<PagedResult<Post>> {
        val query = db.collection("posts")
            .whereEqualTo("authorPrivate", false)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .orderBy(FieldPath.documentId(), Query.Direction.DESCENDING)
        return executePage(query, pageSize, cursor) { it.toObject(Post::class.java, estimate) }
    }

    suspend fun fetchFollowingPostsPage(
        currentUid: String,
        followingIds: Set<String>,
        pageSize: Int = PaginationLogic.DEFAULT_POSTS_PAGE_SIZE,
        cursor: DocumentSnapshot? = null
    ): Result<PagedResult<Post>> {
        if (currentUid.isBlank()) return Result.success(PagedResult(emptyList(), null, false))
        val targetAuthorIds = (followingIds + currentUid)
            .filter { it.isNotBlank() }
            .distinct()
            .take(30) // Single-chunk convenience overload
        if (targetAuthorIds.isEmpty()) {
            return Result.success(PagedResult(emptyList(), null, false))
        }
        val query = db.collection("posts")
            .whereIn("authorId", targetAuthorIds)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .orderBy(FieldPath.documentId(), Query.Direction.DESCENDING)
        return executePage(query, pageSize, cursor) { it.toObject(Post::class.java, estimate) }
    }

    /**
     * Multi-chunk Following feed loader supporting arbitrarily large follow graphs (>30 accounts).
     * Each <=30-author chunk keeps an independent cursor so pagination never drops creators.
     */
    suspend fun fetchFollowingPostsMultiChunk(
        currentUid: String,
        followingIds: Set<String>,
        chunkCursors: Map<Int, DocumentSnapshot?>,
        chunkHasMore: Map<Int, Boolean>,
        pageSize: Int = PaginationLogic.DEFAULT_POSTS_PAGE_SIZE
    ): Result<MultiChunkPagedResult<Post>> {
        if (currentUid.isBlank()) {
            return Result.success(MultiChunkPagedResult(emptyList(), emptyMap(), emptyMap(), false))
        }
        val chunks = com.example.data.model.Phase24Logic.chunkAuthorIds(followingIds + currentUid)
        if (chunks.isEmpty()) {
            return Result.success(MultiChunkPagedResult(emptyList(), emptyMap(), emptyMap(), false))
        }
        val perChunkSize = (pageSize / chunks.size.coerceAtLeast(1)).coerceIn(5, pageSize)
        val collectedPages = mutableListOf<List<Post>>()
        val nextCursors = chunkCursors.toMutableMap()
        val nextHasMore = chunkHasMore.toMutableMap()
        var firstError: Throwable? = null
        var anySucceeded = false

        for ((index, chunkIds) in chunks.withIndex()) {
            val active = chunkHasMore[index] ?: true
            if (!active) continue
            val query = db.collection("posts")
                .whereIn("authorId", chunkIds)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .orderBy(FieldPath.documentId(), Query.Direction.DESCENDING)
            val result = executePage(query, perChunkSize, chunkCursors[index]) {
                it.toObject(Post::class.java, estimate)
            }
            result.onSuccess { page ->
                anySucceeded = true
                collectedPages += page.items
                nextCursors[index] = page.lastCursor
                nextHasMore[index] = page.hasMore
            }.onFailure { err ->
                if (err is CancellationException) throw err
                if (firstError == null) firstError = err
            }
        }
        if (!anySucceeded && firstError != null) {
            return Result.failure(firstError!!)
        }
        val merged = com.example.data.model.Phase24Logic.mergeMultiChunkPosts(collectedPages)
        val overallMore = chunks.indices.any { nextHasMore[it] == true }
        return Result.success(
            MultiChunkPagedResult(
                items = merged,
                chunkCursors = nextCursors,
                chunkHasMore = nextHasMore,
                hasMore = overallMore
            )
        )
    }

    data class MultiChunkPagedResult<T>(
        val items: List<T>,
        val chunkCursors: Map<Int, DocumentSnapshot?>,
        val chunkHasMore: Map<Int, Boolean>,
        val hasMore: Boolean
    )

    suspend fun fetchExplorePostsPage(
        pageSize: Int = PaginationLogic.DEFAULT_EXPLORE_PAGE_SIZE,
        cursor: DocumentSnapshot? = null
    ): Result<PagedResult<Post>> = fetchForYouPostsPage(pageSize, cursor)

    suspend fun fetchReelsPage(
        pageSize: Int = PaginationLogic.DEFAULT_REELS_PAGE_SIZE,
        cursor: DocumentSnapshot? = null
    ): Result<PagedResult<Reel>> {
        val query = db.collection("reels")
            .whereEqualTo("authorPrivate", false)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .orderBy(FieldPath.documentId(), Query.Direction.DESCENDING)
        return executePage(query, pageSize, cursor) { it.toObject(Reel::class.java, estimate) }
    }

    suspend fun fetchReelsBySoundPage(
        trackId: String,
        pageSize: Int = PaginationLogic.DEFAULT_REELS_PAGE_SIZE,
        cursor: DocumentSnapshot? = null
    ): Result<PagedResult<Reel>> {
        val safeTrackId = trackId.trim()
        if (safeTrackId.isBlank()) return Result.success(PagedResult(emptyList(), null, false))
        val query = db.collection("reels")
            .whereEqualTo("authorPrivate", false)
            .whereEqualTo("attachedTrackId", safeTrackId)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .orderBy(FieldPath.documentId(), Query.Direction.DESCENDING)
        return executePage(query, pageSize, cursor) { it.toObject(Reel::class.java, estimate) }
    }

    suspend fun fetchProfilePostsPage(
        profileUid: String,
        pageSize: Int = PaginationLogic.DEFAULT_PROFILE_PAGE_SIZE,
        cursor: DocumentSnapshot? = null
    ): Result<PagedResult<Post>> {
        if (profileUid.isBlank()) return Result.success(PagedResult(emptyList(), null, false))
        val query = db.collection("posts")
            .whereEqualTo("authorId", profileUid)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .orderBy(FieldPath.documentId(), Query.Direction.DESCENDING)
        return executePage(query, pageSize, cursor) { it.toObject(Post::class.java, estimate) }
    }

    suspend fun fetchProfileReelsPage(
        profileUid: String,
        pageSize: Int = PaginationLogic.DEFAULT_REELS_PAGE_SIZE,
        cursor: DocumentSnapshot? = null
    ): Result<PagedResult<Reel>> {
        if (profileUid.isBlank()) return Result.success(PagedResult(emptyList(), null, false))
        val query = db.collection("reels")
            .whereEqualTo("authorId", profileUid)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .orderBy(FieldPath.documentId(), Query.Direction.DESCENDING)
        return executePage(query, pageSize, cursor) { it.toObject(Reel::class.java, estimate) }
    }

    suspend fun fetchPublicStoriesPage(
        pageSize: Int = PaginationLogic.DEFAULT_STORIES_PAGE_SIZE,
        cursor: DocumentSnapshot? = null
    ): Result<PagedResult<Story>> {
        val now = System.currentTimeMillis()
        val query = db.collection("stories")
            .whereEqualTo("authorPrivate", false)
            .whereEqualTo("audience", "PUBLIC")
            .whereGreaterThan("expiresAtMs", now)
            .orderBy("expiresAtMs", Query.Direction.DESCENDING)
            .orderBy(FieldPath.documentId(), Query.Direction.DESCENDING)
        return executePage(query, pageSize, cursor) { it.toObject(Story::class.java, estimate) }
    }

    suspend fun fetchPublicNotesPage(
        pageSize: Int = PaginationLogic.DEFAULT_NOTES_PAGE_SIZE,
        cursor: DocumentSnapshot? = null
    ): Result<PagedResult<NoteItem>> {
        val now = System.currentTimeMillis()
        val query = db.collection("notes")
            .whereEqualTo("authorPrivate", false)
            .whereEqualTo("audience", "PUBLIC")
            .whereGreaterThan("expiresAtMs", now)
            .orderBy("expiresAtMs", Query.Direction.DESCENDING)
            .orderBy(FieldPath.documentId(), Query.Direction.DESCENDING)
        return executePage(query, pageSize, cursor) { it.toObject(NoteItem::class.java, estimate) }
    }

    suspend fun fetchPublicPlaylistsPage(
        pageSize: Int = PaginationLogic.DEFAULT_PLAYLISTS_PAGE_SIZE,
        cursor: DocumentSnapshot? = null
    ): Result<PagedResult<Playlist>> {
        val query = db.collection("playlists")
            .whereEqualTo("publicVisible", true)
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .orderBy(FieldPath.documentId(), Query.Direction.DESCENDING)
        return executePage(query, pageSize, cursor) { it.toObject(Playlist::class.java, estimate) }
    }

    suspend fun fetchCommentsPage(
        collectionName: String,
        contentId: String,
        pageSize: Int = PaginationLogic.DEFAULT_COMMENTS_PAGE_SIZE,
        cursor: DocumentSnapshot? = null
    ): Result<PagedResult<Comment>> {
        if (collectionName !in setOf("posts", "reels") || contentId.isBlank()) {
            return Result.success(PagedResult(emptyList(), null, false))
        }
        val query = db.collection(collectionName)
            .document(contentId)
            .collection("comments")
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .orderBy(FieldPath.documentId(), Query.Direction.ASCENDING)
        return executePage(query, pageSize, cursor) { it.toObject(Comment::class.java, estimate) }
    }

    // --- 2. Reel View Tracking (Create-Once Deduplicated, Server-Authoritative Count) ---

    suspend fun recordReelView(reel: Reel): Result<Boolean> = try {
        val uid = requireUserId()
        if (reel.id.isBlank()) {
            Result.success(false)
        } else {
            val viewRef = db.collection("reels").document(reel.id)
                .collection("views").document(uid)
            val existing = viewRef.get().await()
            if (existing.exists()) {
                Result.success(false)
            } else {
                // Only creates the deduplicated marker doc; viewsCount is incremented
                // strictly by the idempotent Cloud Function trigger (not writable by clients).
                viewRef.set(
                    mapOf(
                        "userId" to uid,
                        "viewedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                Result.success(true)
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: FirebaseFirestoreException) {
        // Already exists / create-once conflict is expected under rapid concurrency.
        if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ||
            e.code == FirebaseFirestoreException.Code.ALREADY_EXISTS
        ) {
            Result.success(false)
        } else {
            Result.failure(e)
        }
    } catch (e: Exception) {
        Result.failure(e)
    }

    // --- 3. Comment Likes, Replies & Reel Comment Moderation ---

    suspend fun fetchLikedCommentIds(
        collectionName: String,
        contentId: String,
        commentIds: List<String>
    ): Set<String> {
        val uid = auth.currentUser?.uid ?: return emptySet()
        if (collectionName !in setOf("posts", "reels") || contentId.isBlank()) return emptySet()
        val liked = mutableSetOf<String>()
        for (commentId in commentIds.distinct().take(40)) {
            runCatching {
                val snap = db.collection(collectionName)
                    .document(contentId)
                    .collection("comments")
                    .document(commentId)
                    .collection("likes")
                    .document(uid)
                    .get()
                    .await()
                if (snap.exists()) liked += commentId
            }
        }
        return liked
    }

    suspend fun toggleCommentLike(
        collectionName: String,
        contentId: String,
        commentId: String,
        currentlyLiked: Boolean
    ): Result<Boolean> = try {
        val uid = requireUserId()
        require(collectionName in setOf("posts", "reels")) { "Invalid collection" }
        val commentRef = db.collection(collectionName).document(contentId)
            .collection("comments").document(commentId)
        val likeRef = commentRef.collection("likes").document(uid)

        val nowLiked = db.runTransaction { tx ->
            val likeSnap = tx.get(likeRef)
            val commentSnap = tx.get(commentRef)
            if (!commentSnap.exists()) throw IllegalStateException("Comment no longer exists.")
            val currentCount = (commentSnap.getLong("likesCount") ?: 0L).coerceAtLeast(0L)
            if (likeSnap.exists() || currentlyLiked && likeSnap.exists()) {
                tx.delete(likeRef)
                tx.update(commentRef, "likesCount", (currentCount - 1L).coerceAtLeast(0L))
                false
            } else {
                tx.set(likeRef, mapOf("userId" to uid, "createdAt" to FieldValue.serverTimestamp()))
                tx.update(commentRef, "likesCount", currentCount + 1L)
                true
            }
        }.await()
        Result.success(nowLiked)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun deleteComment(
        collectionName: String,
        contentId: String,
        commentId: String
    ): Result<Unit> = try {
        requireUserId()
        require(collectionName in setOf("posts", "reels")) { "Invalid collection" }
        db.collection(collectionName).document(contentId)
            .collection("comments").document(commentId)
            .delete().await()
        runCatching {
            db.collection(collectionName).document(contentId).update(
                mapOf("commentsCount" to FieldValue.increment(-1L), "updatedAt" to FieldValue.serverTimestamp())
            ).await()
        }
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun setCommentHidden(
        collectionName: String,
        contentId: String,
        commentId: String,
        hidden: Boolean
    ): Result<Unit> = try {
        requireUserId()
        require(collectionName in setOf("posts", "reels")) { "Invalid collection" }
        db.collection(collectionName).document(contentId)
            .collection("comments").document(commentId)
            .update("hidden", hidden).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun addThreadedComment(
        collectionName: String,
        contentId: String,
        contentAuthorId: String,
        isPrivateContent: Boolean,
        myProfile: PublicProfile,
        text: String,
        parentComment: Comment? = null,
        blockedUids: Set<String> = emptySet()
    ): Result<Unit> = try {
        val uid = requireUserId()
        require(collectionName in setOf("posts", "reels")) { "Invalid collection" }
        val trimmed = text.trim().take(1000)
        require(trimmed.isNotEmpty()) { "Comment cannot be empty" }
        val payload = hashMapOf<String, Any>(
            "authorId" to uid,
            "authorName" to myProfile.displayName.ifBlank { "VYBES User" }.take(80),
            "authorUsername" to myProfile.username.take(40),
            "authorAvatarUrl" to myProfile.avatarUrl.take(200000),
            "text" to trimmed,
            "hidden" to false,
            "likesCount" to 0L,
            "createdAt" to FieldValue.serverTimestamp()
        )
        if (parentComment != null && parentComment.id.isNotBlank()) {
            // Flatten replies under root parent to prevent unbounded nesting depth.
            payload["parentCommentId"] = parentComment.parentCommentId.ifBlank { parentComment.id }.take(160)
            payload["replyToAuthorName"] = parentComment.authorName.take(80)
        }
        db.collection(collectionName).document(contentId)
            .collection("comments").document().set(payload).await()
        db.collection(collectionName).document(contentId).update(
            mapOf("commentsCount" to FieldValue.increment(1L), "updatedAt" to FieldValue.serverTimestamp())
        ).await()

        val name = myProfile.displayName.ifBlank { "Someone" }
        if (ReelNotificationPolicy.shouldNotify(uid, contentAuthorId, blockedUids)) {
            val message = ReelNotificationPolicy.commentMessage(
                senderName = name,
                isPrivateReel = isPrivateContent,
                commentPreview = trimmed
            )
            runCatching {
                db.collection("users").document(contentAuthorId).collection("notifications").document().set(
                    mapOf(
                        "targetUserId" to contentAuthorId,
                        "senderId" to uid,
                        "senderName" to name.take(80),
                        "senderAvatarUrl" to myProfile.avatarUrl.take(200000),
                        "type" to "COMMENT",
                        "message" to message.take(500),
                        "refId" to contentId.take(160),
                        "readFlag" to false,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        }
        if (parentComment != null &&
            parentComment.authorId != contentAuthorId &&
            ReelNotificationPolicy.shouldNotify(uid, parentComment.authorId, blockedUids)
        ) {
            val replyMsg = if (isPrivateContent) {
                "$name replied to your comment on a private post"
            } else {
                "$name replied to your comment: ${trimmed.take(70)}"
            }
            runCatching {
                db.collection("users").document(parentComment.authorId).collection("notifications").document().set(
                    mapOf(
                        "targetUserId" to parentComment.authorId,
                        "senderId" to uid,
                        "senderName" to name.take(80),
                        "senderAvatarUrl" to myProfile.avatarUrl.take(200000),
                        "type" to "COMMENT",
                        "message" to replyMsg.take(500),
                        "refId" to contentId.take(160),
                        "readFlag" to false,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        }
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    // --- 4. Post Pinning & Creator Category ---

    suspend fun togglePinPost(
        currentProfile: PublicProfile,
        post: Post
    ): Result<List<String>> = try {
        val uid = requireUserId()
        val updated = PaginationLogic.computeUpdatedPinnedIds(
            currentPinnedIds = currentProfile.pinnedPostIds,
            post = post,
            currentUid = uid
        ).getOrThrow()
        db.collection("public_profiles").document(uid).update(
            mapOf(
                "pinnedPostIds" to updated,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        Result.success(updated)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun updateCreatorCategory(category: String): Result<Unit> = try {
        val uid = requireUserId()
        val clean = category.trim().take(PaginationLogic.MAX_CREATOR_CATEGORY_LENGTH)
        db.collection("public_profiles").document(uid).update(
            mapOf(
                "creatorCategory" to clean,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    // --- 5. Direct Message Forwarding (Membership-checked, Attribution-preserving) ---

    suspend fun forwardMessage(
        original: ChatMessage,
        targetConversation: Conversation,
        sender: PublicProfile
    ): Result<Unit> = try {
        val uid = requireUserId()
        require(PaginationLogic.isForwardableMessage(original)) {
            "This message type cannot be forwarded."
        }
        require(PaginationLogic.canForwardToConversation(uid, targetConversation)) {
            "You do not have permission to send messages to that conversation."
        }
        val forwardAttr = original.forwardedFromName
            .ifBlank { original.senderName }
            .ifBlank { "VYBES User" }
            .take(80)

        val payload = mutableMapOf<String, Any>(
            "memberUids" to targetConversation.memberUids,
            "senderId" to uid,
            "senderName" to sender.displayName.ifBlank { "VYBES User" }.take(80),
            "text" to original.text.trim().take(2000),
            "messageType" to original.messageType,
            "mediaUrl" to original.mediaUrl.take(250000),
            "mediaType" to original.mediaType.take(20),
            "voiceDurationMs" to 0L,
            "replyToMessageId" to "",
            "replyToText" to "",
            "replyToSender" to "",
            "reactions" to emptyMap<String, String>(),
            "deleted" to false,
            "forwarded" to true,
            "forwardedFromName" to forwardAttr,
            "createdAt" to FieldValue.serverTimestamp()
        )
        if (original.sharedTrackId.isNotBlank()) {
            payload["sharedTrackId"] = original.sharedTrackId.take(160)
            payload["sharedTrackTitle"] = original.sharedTrackTitle.take(200)
            payload["sharedTrackArtist"] = original.sharedTrackArtist.take(160)
            payload["sharedTrackArtUrl"] = original.sharedTrackArtUrl.take(2000)
            payload["sharedTrackStreamUrl"] = original.sharedTrackStreamUrl.take(2000)
            payload["sharedTrackDurationMs"] = original.sharedTrackDurationMs.coerceIn(0L, 7200000L)
        }
        if (original.sharedPlaylistId.isNotBlank()) {
            payload["sharedPlaylistId"] = original.sharedPlaylistId.take(160)
            payload["sharedPlaylistTitle"] = original.sharedPlaylistTitle.take(200)
        }
        if (original.sharedPostId.isNotBlank()) {
            payload["sharedPostId"] = original.sharedPostId.take(160)
        }

        val convRef = db.collection("conversations").document(targetConversation.id)
        convRef.collection("messages").document().set(payload).await()
        val preview = when (original.messageType) {
            "IMAGE" -> "Forwarded photo"
            "VIDEO" -> "Forwarded video"
            "TRACK" -> "Forwarded track: ${original.sharedTrackTitle}"
            "PLAYLIST" -> "Forwarded playlist: ${original.sharedPlaylistTitle}"
            "POST" -> "Forwarded post"
            "REEL" -> "Forwarded reel"
            else -> "Forwarded: ${original.text.take(80)}"
        }.take(500)
        convRef.update(
            mapOf(
                "lastMessage" to preview,
                "lastMessageSenderId" to uid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}

class StaleCursorException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

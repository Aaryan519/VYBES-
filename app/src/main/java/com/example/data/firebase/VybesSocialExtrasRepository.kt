package com.example.data.firebase

import android.os.Build
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import com.example.data.model.FollowEdge
import com.example.data.model.LoginSession
import com.example.data.model.Post
import com.example.data.model.PublicProfile
import com.example.data.model.Reel
import com.example.data.model.SavedReel
import com.example.data.model.SearchHistoryItem
import com.example.data.model.Story
import com.example.data.model.StoryHighlight
import com.example.data.model.StoryReaction
import com.example.data.model.StoryViewer
import com.example.data.model.VybesTrack
import com.example.util.MediaUtils
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

/**
 * Modular Phase 2 repository covering post editing/moderation, stories viewers/reactions/highlights,
 * reels saving, DM requests/media/voice/reactions/replies/read-receipts/typing,
 * safety lists (block/restrict/mute/close-friends/hidden-words), reporting, sessions, and account deletion.
 */
class VybesSocialExtrasRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private val estimate = DocumentSnapshot.ServerTimestampBehavior.ESTIMATE

    private fun requireUid(): String =
        auth.currentUser?.uid ?: throw IllegalStateException("Please sign in to continue.")

    // --- Posts: Multi-photo Carousel Create, Edit, Comment Moderation ---
    suspend fun createCarouselPost(
        profile: PublicProfile,
        mediaUrls: List<String>,
        mediaType: String,
        caption: String,
        hashtags: List<String>,
        mentions: List<String>,
        taggedUsernames: List<String>,
        attachedTrack: VybesTrack?
    ): Result<String> = runOp(OperationType.CREATE, "posts") { uid ->
        val cleanUrls = mediaUrls.filter { it.isNotBlank() }.take(5)
        require(cleanUrls.isNotEmpty()) { "Select at least one photo or video" }
        val docRef = db.collection("posts").document()
        val map = mutableMapOf<String, Any?>(
            "authorId" to uid,
            "authorName" to profile.displayName.ifBlank { "VYBES Creator" }.take(80),
            "authorUsername" to profile.username.ifBlank { "creator" }.take(40),
            "authorAvatarUrl" to profile.avatarUrl.take(200000),
            "authorPrivate" to profile.privateAccount,
            "mediaUrl" to cleanUrls.first().take(250000),
            "mediaUrls" to cleanUrls.map { it.take(180000) },
            "mediaType" to if (mediaType == "VIDEO") "VIDEO" else "PHOTO",
            "caption" to caption.trim().take(2200),
            "hashtags" to hashtags.distinct().take(20),
            "mentions" to mentions.distinct().take(20),
            "taggedUsernames" to taggedUsernames.distinct().take(20),
            "edited" to false,
            "likesCount" to 0L,
            "commentsCount" to 0L,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (attachedTrack != null) {
            map["attachedTrackId"] = attachedTrack.trackId.take(160)
            map["attachedTrackTitle"] = attachedTrack.title.take(200)
            map["attachedTrackArtist"] = attachedTrack.artist.take(160)
            map["attachedTrackArtUrl"] = attachedTrack.artworkUrl.take(2000)
            map["attachedTrackStreamUrl"] = attachedTrack.remoteStreamUrl.ifBlank { attachedTrack.streamUrl }.take(2000)
            map["attachedTrackDurationMs"] = attachedTrack.durationMs.coerceIn(0L, 7200000L)
        }
        docRef.set(map.filterValues { it != null }).await()
        runCatching {
            db.collection("public_profiles").document(uid).update(
                mapOf("postsCount" to FieldValue.increment(1L), "updatedAt" to FieldValue.serverTimestamp())
            ).await()
        }
        docRef.id
    }

    suspend fun updatePost(
        postId: String,
        caption: String,
        hashtags: List<String>,
        mentions: List<String>
    ): Result<Unit> = runOpUnit(OperationType.UPDATE, "posts/$postId") {
        db.collection("posts").document(postId).update(
            mapOf(
                "caption" to caption.trim().take(2200),
                "hashtags" to hashtags.distinct().take(20),
                "mentions" to mentions.distinct().take(20),
                "edited" to true,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun deletePostComment(post: Post, commentId: String): Result<Unit> =
        runOpUnit(OperationType.DELETE, "posts/${post.id}/comments/$commentId") {
            db.collection("posts").document(post.id).collection("comments").document(commentId).delete().await()
            if (post.commentsCount > 0L) {
                runCatching {
                    db.collection("posts").document(post.id).update(
                        mapOf("commentsCount" to FieldValue.increment(-1L), "updatedAt" to FieldValue.serverTimestamp())
                    ).await()
                }
            }
        }

    suspend fun toggleHidePostComment(postId: String, commentId: String, hidden: Boolean): Result<Unit> =
        runOpUnit(OperationType.UPDATE, "posts/$postId/comments/$commentId") {
            db.collection("posts").document(postId).collection("comments").document(commentId)
                .update(mapOf("hidden" to hidden)).await()
        }

    // --- Reels: Enhanced Create, Save/Unsave, Delete, Comment Moderation ---
    suspend fun createEnhancedReel(
        profile: PublicProfile,
        mediaUrl: String,
        mediaType: String,
        caption: String,
        hashtags: List<String>,
        mentions: List<String>,
        originalAudio: Boolean,
        audioLabel: String,
        attachedTrack: VybesTrack?
    ): Result<String> = runOp(OperationType.CREATE, "reels") { uid ->
        require(mediaUrl.isNotBlank()) { "Please select media for your Reel" }
        val docRef = db.collection("reels").document()
        val map = mutableMapOf<String, Any?>(
            "authorId" to uid,
            "authorName" to profile.displayName.ifBlank { "VYBES Creator" }.take(80),
            "authorUsername" to profile.username.ifBlank { "creator" }.take(40),
            "authorAvatarUrl" to profile.avatarUrl.take(200000),
            "authorPrivate" to profile.privateAccount,
            "mediaUrl" to mediaUrl.take(250000),
            "mediaType" to if (mediaType == "VIDEO") "VIDEO" else "PHOTO",
            "caption" to caption.trim().take(2200),
            "hashtags" to hashtags.distinct().take(20),
            "mentions" to mentions.distinct().take(20),
            "originalAudio" to originalAudio,
            "audioLabel" to audioLabel.ifBlank {
                if (attachedTrack != null) "${attachedTrack.title} • ${attachedTrack.artist}"
                else "Original audio • @${profile.username}"
            }.take(160),
            "likesCount" to 0L,
            "commentsCount" to 0L,
            "savesCount" to 0L,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (attachedTrack != null) {
            map["attachedTrackId"] = attachedTrack.trackId.take(160)
            map["attachedTrackTitle"] = attachedTrack.title.take(200)
            map["attachedTrackArtist"] = attachedTrack.artist.take(160)
            map["attachedTrackArtUrl"] = attachedTrack.artworkUrl.take(2000)
            map["attachedTrackStreamUrl"] = attachedTrack.remoteStreamUrl.ifBlank { attachedTrack.streamUrl }.take(2000)
            map["attachedTrackDurationMs"] = attachedTrack.durationMs.coerceIn(0L, 7200000L)
        }
        docRef.set(map.filterValues { it != null }).await()
        docRef.id
    }

    fun observeSavedReels(uid: String): Flow<List<SavedReel>> =
        db.collection("users").document(uid).collection("saved_reels")
            .snapshots()
            .map { snap -> snap.toObjects(SavedReel::class.java, estimate) }

    suspend fun toggleSaveReel(reel: Reel, currentlySaved: Boolean): Result<Unit> =
        runOpUnit(OperationType.WRITE, "users/saved_reels/${reel.id}") { uid ->
            val safeId = MediaUtils.sanitizeFirestoreId(reel.id)
            val ref = db.collection("users").document(uid).collection("saved_reels").document(safeId)
            val reelRef = db.collection("reels").document(reel.id)
            if (currentlySaved) {
                ref.delete().await()
                if (reel.savesCount > 0L) {
                    runCatching { reelRef.update(mapOf("savesCount" to FieldValue.increment(-1L), "updatedAt" to FieldValue.serverTimestamp())).await() }
                }
            } else {
                ref.set(mapOf("reelId" to reel.id, "createdAt" to FieldValue.serverTimestamp())).await()
                runCatching { reelRef.update(mapOf("savesCount" to FieldValue.increment(1L), "updatedAt" to FieldValue.serverTimestamp())).await() }
            }
        }

    suspend fun deleteReel(reelId: String): Result<Unit> =
        runOpUnit(OperationType.DELETE, "reels/$reelId") {
            db.collection("reels").document(reelId).delete().await()
        }

    // --- Stories: MediaType, Audience, Viewers, Reactions, Highlights ---
    suspend fun createEnhancedStory(
        profile: PublicProfile,
        mediaUrl: String,
        mediaType: String,
        audience: String,
        caption: String,
        attachedTrack: VybesTrack?,
        closeFriendUids: List<String> = emptyList()
    ): Result<Unit> = runOpUnit(OperationType.CREATE, "stories") { uid ->
        require(mediaUrl.isNotBlank()) { "Please select an image or video for your story" }
        val normalizedAudience = when (audience) {
            "EVERYONE", "PUBLIC" -> "PUBLIC"
            "FOLLOWERS" -> "FOLLOWERS"
            "CLOSE_FRIENDS" -> "CLOSE_FRIENDS"
            else -> "PUBLIC"
        }
        val safeCloseFriends = if (normalizedAudience == "CLOSE_FRIENDS") {
            closeFriendUids.filter { it.isNotBlank() && it != uid }.distinct().take(100)
        } else {
            emptyList()
        }
        val payload = mutableMapOf<String, Any?>(
            "authorId" to uid,
            "authorName" to profile.displayName.ifBlank { "VYBES User" }.take(80),
            "authorAvatarUrl" to profile.avatarUrl.take(200000),
            "authorPrivate" to profile.privateAccount,
            "mediaUrl" to mediaUrl.take(250000),
            "mediaType" to if (mediaType == "VIDEO") "VIDEO" else "PHOTO",
            "audience" to normalizedAudience,
            "closeFriendUids" to safeCloseFriends,
            "caption" to caption.trim().take(400),
            "viewersCount" to 0L,
            "expiresAtMs" to (System.currentTimeMillis() + 24L * 60L * 60L * 1000L),
            "createdAt" to FieldValue.serverTimestamp()
        )
        if (attachedTrack != null) {
            payload["attachedTrackId"] = attachedTrack.trackId.take(160)
            payload["attachedTrackTitle"] = attachedTrack.title.take(200)
            payload["attachedTrackArtist"] = attachedTrack.artist.take(160)
            payload["attachedTrackArtUrl"] = attachedTrack.artworkUrl.take(2000)
            payload["attachedTrackStreamUrl"] = attachedTrack.remoteStreamUrl.ifBlank { attachedTrack.streamUrl }.take(2000)
            payload["attachedTrackDurationMs"] = attachedTrack.durationMs.coerceIn(0L, 7200000L)
        }
        db.collection("stories").document().set(payload.filterValues { it != null }).await()
    }

    suspend fun deleteStory(storyId: String): Result<Unit> =
        runOpUnit(OperationType.DELETE, "stories/$storyId") {
            db.collection("stories").document(storyId).delete().await()
        }

    suspend fun recordStoryView(story: Story, viewer: PublicProfile): Result<Unit> =
        runOpUnit(OperationType.WRITE, "stories/${story.id}/viewers") { uid ->
            if (story.authorId == uid) return@runOpUnit
            val ref = db.collection("stories").document(story.id).collection("viewers").document(uid)
            val snap = runCatching { ref.get().await() }.getOrNull()
            if (snap == null || !snap.exists()) {
                ref.set(
                    mapOf(
                        "userId" to uid,
                        "displayName" to viewer.displayName.ifBlank { "VYBES User" }.take(80),
                        "username" to viewer.username.take(40),
                        "avatarUrl" to viewer.avatarUrl.take(200000),
                        "viewedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                runCatching {
                    db.collection("stories").document(story.id).update(
                        mapOf("viewersCount" to FieldValue.increment(1L))
                    ).await()
                }
            }
        }

    fun observeStoryViewers(
        storyId: String,
        onError: ((String) -> Unit)? = null
    ): Flow<List<StoryViewer>> =
        db.collection("stories").document(storyId).collection("viewers")
            .snapshots()
            .map { snap -> snap.toObjects(StoryViewer::class.java, estimate) }
            .catch { err ->
                if (err is CancellationException) throw err
                val msg = if (err is FirebaseFirestoreException && err.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    "Only the story owner can view the viewer list."
                } else {
                    err.localizedMessage ?: "Couldn't load story viewers."
                }
                onError?.invoke(msg)
                emit(emptyList())
            }

    suspend fun reactToStory(story: Story, viewer: PublicProfile, emoji: String): Result<Unit> =
        runOpUnit(OperationType.WRITE, "stories/${story.id}/reactions") { uid ->
            db.collection("stories").document(story.id).collection("reactions").document(uid).set(
                mapOf(
                    "userId" to uid,
                    "displayName" to viewer.displayName.ifBlank { "VYBES User" }.take(80),
                    "emoji" to emoji.take(12),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            if (story.authorId != uid) {
                runCatching {
                    db.collection("users").document(story.authorId).collection("notifications").document().set(
                        mapOf(
                            "targetUserId" to story.authorId,
                            "senderId" to uid,
                            "senderName" to viewer.displayName.ifBlank { "Someone" }.take(80),
                            "senderAvatarUrl" to viewer.avatarUrl.take(200000),
                            "type" to "STORY",
                            "message" to "${viewer.displayName.ifBlank { "Someone" }} reacted $emoji to your story",
                            "refId" to story.id,
                            "readFlag" to false,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
        }

    fun observeStoryReactions(
        storyId: String,
        onError: ((String) -> Unit)? = null
    ): Flow<List<StoryReaction>> =
        db.collection("stories").document(storyId).collection("reactions")
            .snapshots()
            .map { snap -> snap.toObjects(StoryReaction::class.java, estimate) }
            .catch { err ->
                if (err is CancellationException) throw err
                val msg = if (err is FirebaseFirestoreException && err.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    "Only the story owner can view reactions."
                } else {
                    err.localizedMessage ?: "Couldn't load story reactions."
                }
                onError?.invoke(msg)
                emit(emptyList())
            }

    fun observeHighlights(ownerId: String): Flow<List<StoryHighlight>> =
        db.collection("highlights")
            .whereEqualTo("ownerId", ownerId)
            .snapshots()
            .map { snap -> snap.toObjects(StoryHighlight::class.java, estimate) }
            .catch { err ->
                if (err is CancellationException) throw err
                emit(emptyList())
            }

    suspend fun createHighlight(
        title: String,
        coverUrl: String,
        storyMediaUrls: List<String>,
        storyCaptions: List<String>,
        ownerPrivate: Boolean = false
    ): Result<String> = runOp(OperationType.CREATE, "highlights") { uid ->
        val safeTitle = title.trim().take(60)
        require(safeTitle.isNotEmpty()) { "Highlight title is required" }
        val ref = db.collection("highlights").document()
        ref.set(
            mapOf(
                "ownerId" to uid,
                "ownerPrivate" to ownerPrivate,
                "title" to safeTitle,
                "coverUrl" to coverUrl.ifBlank { storyMediaUrls.firstOrNull().orEmpty() }.take(200000),
                "storyMediaUrls" to storyMediaUrls.take(20),
                "storyCaptions" to storyCaptions.take(20),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        ref.id
    }

    suspend fun updateHighlight(id: String, title: String, coverUrl: String): Result<Unit> =
        runOpUnit(OperationType.UPDATE, "highlights/$id") {
            db.collection("highlights").document(id).update(
                mapOf(
                    "title" to title.trim().take(60),
                    "coverUrl" to coverUrl.take(200000),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }

    suspend fun deleteHighlight(id: String): Result<Unit> =
        runOpUnit(OperationType.DELETE, "highlights/$id") {
            db.collection("highlights").document(id).delete().await()
        }

    // --- Direct Messages: Rich Media, Voice Notes, Reply, React, Delete, Requests, Read Receipts, Typing ---
    suspend fun sendRichMessage(
        conversation: Conversation,
        sender: PublicProfile,
        text: String,
        messageType: String = "TEXT",
        mediaUrl: String = "",
        mediaType: String = "",
        voiceDurationMs: Long = 0L,
        replyTo: ChatMessage? = null,
        sharedTrack: VybesTrack? = null
    ): Result<Unit> = runOpUnit(OperationType.CREATE, "conversations/${conversation.id}/messages") { uid ->
        val payload = mutableMapOf<String, Any?>(
            "memberUids" to conversation.memberUids,
            "senderId" to uid,
            "senderName" to sender.displayName.ifBlank { "VYBES User" }.take(80),
            "text" to text.trim().take(2000),
            "messageType" to messageType,
            "mediaUrl" to mediaUrl.take(250000),
            "mediaType" to mediaType.take(20),
            "voiceDurationMs" to voiceDurationMs.coerceIn(0L, 600000L),
            "replyToMessageId" to (replyTo?.id.orEmpty()).take(160),
            "replyToText" to (replyTo?.text.orEmpty()).take(200),
            "replyToSender" to (replyTo?.senderName.orEmpty()).take(80),
            "reactions" to emptyMap<String, String>(),
            "deleted" to false,
            "createdAt" to FieldValue.serverTimestamp()
        )
        if (sharedTrack != null) {
            payload["sharedTrackId"] = sharedTrack.trackId.take(160)
            payload["sharedTrackTitle"] = sharedTrack.title.take(200)
            payload["sharedTrackArtist"] = sharedTrack.artist.take(160)
            payload["sharedTrackArtUrl"] = sharedTrack.artworkUrl.take(2000)
            payload["sharedTrackStreamUrl"] = sharedTrack.remoteStreamUrl.ifBlank { sharedTrack.streamUrl }.take(2000)
            payload["sharedTrackDurationMs"] = sharedTrack.durationMs.coerceIn(0L, 7200000L)
        }
        db.collection("conversations").document(conversation.id).collection("messages").document()
            .set(payload.filterValues { it != null }).await()

        val preview = when (messageType) {
            "IMAGE" -> "Sent a photo"
            "VIDEO" -> "Sent a video"
            "VOICE" -> "Sent a voice message (${MediaUtils.formatDuration(voiceDurationMs)})"
            "STORY_REPLY" -> "Replied to story: ${text.take(60)}"
            "TRACK" -> "Shared track: ${sharedTrack?.title.orEmpty()}"
            else -> text.trim()
        }.take(500)
        db.collection("conversations").document(conversation.id).update(
            mapOf(
                "lastMessage" to preview,
                "lastMessageSenderId" to uid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun toggleMessageReaction(conversationId: String, msg: ChatMessage, emoji: String): Result<Unit> =
        runOpUnit(OperationType.UPDATE, "conversations/$conversationId/messages/${msg.id}") { uid ->
            val sanitized = emoji.trim().take(12)
            require(sanitized.isNotEmpty()) { "Reaction cannot be empty" }
            val nextValue: Any = if (msg.reactions[uid] == sanitized) FieldValue.delete() else sanitized
            db.collection("conversations").document(conversationId).collection("messages").document(msg.id)
                .update(com.google.firebase.firestore.FieldPath.of("reactions", uid), nextValue).await()
        }

    suspend fun softDeleteMessage(conversationId: String, messageId: String): Result<Unit> =
        runOpUnit(OperationType.UPDATE, "conversations/$conversationId/messages/$messageId") {
            db.collection("conversations").document(conversationId).collection("messages").document(messageId)
                .update(mapOf("deleted" to true, "text" to "", "mediaUrl" to "")).await()
        }

    suspend fun markConversationRead(conversation: Conversation): Result<Unit> =
        runOpUnit(OperationType.UPDATE, "conversations/${conversation.id}") { uid ->
            val updated = conversation.lastReadBy.toMutableMap()
            updated[uid] = System.currentTimeMillis()
            db.collection("conversations").document(conversation.id).update(
                mapOf("lastReadBy" to updated, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
        }

    suspend fun setTypingStatus(conversation: Conversation, isTyping: Boolean): Result<Unit> =
        runOpUnit(OperationType.UPDATE, "conversations/${conversation.id}") { uid ->
            val current = conversation.typingUids.toMutableSet()
            val changed = if (isTyping) current.add(uid) else current.remove(uid)
            if (changed) {
                db.collection("conversations").document(conversation.id).update(
                    mapOf("typingUids" to current.toList(), "updatedAt" to FieldValue.serverTimestamp())
                ).await()
            }
        }

    suspend fun respondToMessageRequest(conversationId: String, accept: Boolean): Result<Unit> =
        runOpUnit(OperationType.UPDATE, "conversations/$conversationId") {
            db.collection("conversations").document(conversationId).update(
                mapOf(
                    "isRequest" to false,
                    "requestStatus" to if (accept) "ACCEPTED" else "DECLINED",
                    "requestRecipientIds" to emptyList<String>(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }

    suspend fun updateGroupName(conversationId: String, newName: String): Result<Unit> =
        runOpUnit(OperationType.UPDATE, "conversations/$conversationId") {
            val safe = newName.trim().take(100)
            require(safe.isNotEmpty()) { "Group name cannot be empty" }
            db.collection("conversations").document(conversationId).update(
                mapOf("groupName" to safe, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
        }

    suspend fun updateGroupMembers(
        conversationId: String,
        memberUids: List<String>,
        memberNames: Map<String, String>,
        memberAvatars: Map<String, String>,
        adminUids: List<String>
    ): Result<Unit> = runOpUnit(OperationType.UPDATE, "conversations/$conversationId") {
        val cleanMembers = memberUids.distinct().take(50)
        val cleanAdmins = adminUids.filter { it in cleanMembers }.distinct()
        require(cleanMembers.size >= 2) { "A group must keep at least 2 members" }
        require(cleanAdmins.isNotEmpty()) { "A group must have at least 1 admin" }
        db.collection("conversations").document(conversationId).update(
            mapOf(
                "memberUids" to cleanMembers,
                "memberNames" to memberNames,
                "memberAvatars" to memberAvatars,
                "adminUids" to cleanAdmins,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun leaveGroupChat(conversation: Conversation): Result<Unit> =
        runOpUnit(OperationType.UPDATE, "conversations/${conversation.id}") { uid ->
            require(conversation.groupChat) { "Use delete for direct chats" }
            val nextMembers = conversation.memberUids.filter { it != uid }
            require(nextMembers.size >= 2) { "A group must keep at least 2 members to leave" }
            val nextAdmins = conversation.adminUids.filter { it != uid }
            db.collection("conversations").document(conversation.id).update(
                mapOf(
                    "memberUids" to nextMembers,
                    "adminUids" to nextAdmins,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }

    // --- Followers / Following Lists ---
    fun observeFollowersOf(
        targetUid: String,
        currentUid: String = auth.currentUser?.uid.orEmpty(),
        isTargetPrivate: Boolean = false
    ): Flow<List<FollowEdge>> {
        val query = if (targetUid == currentUid) {
            db.collection("follows").whereEqualTo("targetId", targetUid)
        } else {
            db.collection("follows")
                .whereEqualTo("targetId", targetUid)
                .whereEqualTo("targetPrivate", false)
        }
        if (targetUid != currentUid && isTargetPrivate) {
            return kotlinx.coroutines.flow.flowOf(emptyList())
        }
        return query.snapshots()
            .map { snap -> snap.toObjects(FollowEdge::class.java, estimate) }
            .catch { err ->
                if (err is CancellationException) throw err
                emit(emptyList())
            }
    }

    fun observeFollowingOf(
        followerUid: String,
        currentUid: String = auth.currentUser?.uid.orEmpty()
    ): Flow<List<FollowEdge>> {
        val query = if (followerUid == currentUid) {
            db.collection("follows").whereEqualTo("followerId", followerUid)
        } else {
            db.collection("follows")
                .whereEqualTo("followerId", followerUid)
                .whereEqualTo("targetPrivate", false)
        }
        return query.snapshots()
            .map { snap -> snap.toObjects(FollowEdge::class.java, estimate) }
            .catch { err ->
                if (err is CancellationException) throw err
                emit(emptyList())
            }
    }

    // --- Profile Extended Update (with website + privacy badge) ---
    suspend fun updateExtendedProfile(
        displayName: String,
        username: String,
        bio: String,
        website: String,
        avatarUrl: String?
    ): Result<Unit> = runOpUnit(OperationType.UPDATE, "public_profiles") { uid ->
        val safeName = displayName.trim().take(80).ifBlank { error("Display name cannot be empty") }
        val safeUsername = AccountValidation.validateUsernameFormat(username).getOrThrow()
        val trimmedSite = website.trim().take(200)
        val safeWebsite = when {
            trimmedSite.isBlank() -> ""
            trimmedSite.startsWith("https://", ignoreCase = true) || trimmedSite.startsWith("http://", ignoreCase = true) -> trimmedSite
            else -> "https://$trimmedSite"
        }
        val publicRef = db.collection("public_profiles").document(uid)
        val newUsernameRef = db.collection("usernames").document(safeUsername)

        db.runTransaction { tx ->
            val currentPublic = tx.get(publicRef)
            val oldUsername = currentPublic.getString("username")?.trim()?.lowercase().orEmpty()
            if (oldUsername != safeUsername) {
                val targetSnap = tx.get(newUsernameRef)
                if (targetSnap.exists() && targetSnap.getString("userId") != uid) {
                    throw IllegalStateException("That username is already taken.")
                }
                if (!targetSnap.exists()) {
                    tx.set(newUsernameRef, mapOf("userId" to uid, "createdAt" to FieldValue.serverTimestamp()))
                }
                if (oldUsername.isNotBlank()) {
                    val oldRef = db.collection("usernames").document(oldUsername)
                    val oldSnap = tx.get(oldRef)
                    if (oldSnap.exists() && oldSnap.getString("userId") == uid) tx.delete(oldRef)
                }
            }
            val updates = mutableMapOf<String, Any>(
                "displayName" to safeName,
                "username" to safeUsername,
                "bio" to bio.trim().take(250),
                "website" to safeWebsite,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (avatarUrl != null) updates["avatarUrl"] = avatarUrl.take(200000)
            tx.update(publicRef, updates)
            null
        }.await()
    }

    suspend fun updateOnlinePresence(online: Boolean, showActivityStatus: Boolean): Result<Unit> =
        runOpUnit(OperationType.UPDATE, "public_profiles") { uid ->
            db.collection("public_profiles").document(uid).update(
                mapOf(
                    "onlineStatus" to (online && showActivityStatus),
                    "lastSeenMs" to System.currentTimeMillis(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }

    // --- Full Privacy, Preferences & Safety Settings ---
    suspend fun updateAdvancedSettings(fields: Map<String, Any>): Result<Unit> =
        runOpUnit(OperationType.UPDATE, "users") { uid ->
            val safe = fields.toMutableMap()
            safe["updatedAt"] = FieldValue.serverTimestamp()
            db.collection("users").document(uid).update(safe).await()
            val pubUpdates = mutableMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
            if (fields.containsKey("privateAccount")) pubUpdates["privateAccount"] = fields["privateAccount"] as Boolean
            if (fields.containsKey("showMusicActivity")) {
                val show = fields["showMusicActivity"] as Boolean
                pubUpdates["showMusicActivity"] = show
                if (!show) {
                    pubUpdates["nowPlayingTrackId"] = ""
                    pubUpdates["nowPlayingTitle"] = ""
                    pubUpdates["nowPlayingArtist"] = ""
                    pubUpdates["nowPlayingArtUrl"] = ""
                    pubUpdates["nowPlayingStreamUrl"] = ""
                }
            }
            if (fields.containsKey("showActivityStatus") && !(fields["showActivityStatus"] as Boolean)) {
                pubUpdates["onlineStatus"] = false
            }
            if (pubUpdates.size > 1) {
                db.collection("public_profiles").document(uid).update(pubUpdates).await()
            }
            if (fields.containsKey("privateAccount")) {
                syncPrivacyFlags(db, uid, fields["privateAccount"] as Boolean)
            }
        }

    suspend fun updateSafetyList(field: String, updatedList: List<String>): Result<Unit> =
        runOpUnit(OperationType.UPDATE, "users") { uid ->
            require(field in listOf("blockedUids", "restrictedUids", "mutedUids", "closeFriendUids", "hiddenWords"))
            val clean = updatedList.distinct().take(100)
            db.collection("users").document(uid).update(
                mapOf(
                    field to clean,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            if (field == "closeFriendUids") {
                syncCloseFriendsFlags(db, uid, clean)
            }
        }

    // --- Reporting & Support Tickets ---
    suspend fun submitReport(
        targetType: String,
        targetId: String,
        reason: String,
        details: String = ""
    ): Result<Unit> = runOpUnit(OperationType.CREATE, "reports") { uid ->
        require(reason.isNotBlank()) { "Please select a reason" }
        db.collection("reports").document().set(
            mapOf(
                "reporterId" to uid,
                "targetType" to targetType.take(20),
                "targetId" to targetId.take(160),
                "reason" to reason.trim().take(120),
                "details" to details.trim().take(1000),
                "status" to "OPEN",
                "createdAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun submitSupportTicket(
        category: String,
        subject: String,
        description: String
    ): Result<Unit> = runOpUnit(OperationType.CREATE, "support_reports") { uid ->
        require(subject.isNotBlank() && description.isNotBlank()) { "Please enter a subject and description" }
        db.collection("support_reports").document().set(
            mapOf(
                "userId" to uid,
                "category" to category.take(40),
                "subject" to subject.trim().take(140),
                "description" to description.trim().take(1500),
                "status" to "OPEN",
                "createdAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    // --- Login Activity Sessions ---
    suspend fun recordLoginSession(appVersion: String): Result<Unit> =
        runOpUnit(OperationType.WRITE, "users/sessions") { uid ->
            val provider = auth.currentUser?.providerData?.mapNotNull { it.providerId }
                ?.firstOrNull { it != "firebase" } ?: "firebase"
            val deviceId = MediaUtils.sanitizeFirestoreId("${Build.MANUFACTURER}_${Build.MODEL}")
            db.collection("users").document(uid).collection("sessions").document(deviceId).set(
                mapOf(
                    "userId" to uid,
                    "deviceModel" to "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(80),
                    "osVersion" to "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})".take(50),
                    "appVersion" to appVersion.take(30),
                    "provider" to provider.take(40),
                    "lastActiveAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }

    fun observeLoginSessions(uid: String): Flow<List<LoginSession>> =
        db.collection("users").document(uid).collection("sessions")
            .snapshots()
            .map { snap -> snap.toObjects(LoginSession::class.java, estimate) }

    // --- Persisted Search History ---
    fun observeSearchHistory(uid: String): Flow<List<SearchHistoryItem>> =
        db.collection("users").document(uid).collection("search_history")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(15)
            .snapshots()
            .map { snap -> snap.toObjects(SearchHistoryItem::class.java, estimate) }

    suspend fun addSearchHistory(query: String): Result<Unit> =
        runOpUnit(OperationType.WRITE, "users/search_history") { uid ->
            val clean = query.trim().take(80)
            if (clean.length < 2) return@runOpUnit
            val id = MediaUtils.sanitizeFirestoreId(clean.lowercase())
            db.collection("users").document(uid).collection("search_history").document(id).set(
                mapOf(
                    "query" to clean,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }

    suspend fun clearSearchHistory(): Result<Unit> =
        runOpUnit(OperationType.DELETE, "users/search_history") { uid ->
            val snap = db.collection("users").document(uid).collection("search_history").get().await()
            val batch = db.batch()
            snap.documents.forEach { batch.delete(it.reference) }
            batch.commit().await()
        }

    // --- Account Security: Change Password & Account Deletion ---
    suspend fun changePassword(currentPassword: String, newPassword: String): Result<Unit> = try {
        val user = auth.currentUser ?: error("Not signed in")
        val email = user.email ?: error("No email linked to this account")
        AccountValidation.validatePassword(newPassword).getOrThrow()
        val cred = EmailAuthProvider.getCredential(email, currentPassword)
        user.reauthenticate(cred).await()
        user.updatePassword(newPassword).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    data class AccountDeletionResult(
        val vybesDataDeleted: Boolean,
        val sharedAuthIdentityDeleted: Boolean,
        val partialFailures: List<String> = emptyList()
    )

    /**
     * Deletes VYBES-scoped data inside the named VYBES Firestore database.
     * Because Firebase Auth is shared with sibling apps, deleting the Auth identity
     * is strictly opt-in and requires [deleteSharedAuthIdentity] = true AND
     * [confirmationPhrase] == "DELETE_SHARED_AUTH_ACCOUNT".
     * Reports any individual cleanup step failures via [AccountDeletionResult.partialFailures].
     */
    suspend fun deleteAccountAndData(
        reauthPassword: String? = null,
        deleteSharedAuthIdentity: Boolean = false,
        confirmationPhrase: String = ""
    ): Result<AccountDeletionResult> = try {
        val user = auth.currentUser ?: error("Not signed in")
        val uid = user.uid
        if (deleteSharedAuthIdentity && confirmationPhrase != "DELETE_SHARED_AUTH_ACCOUNT") {
            error("Explicit confirmation required before deleting your shared Firebase login.")
        }
        if (!reauthPassword.isNullOrBlank() && !user.email.isNullOrBlank()) {
            val cred = EmailAuthProvider.getCredential(user.email!!, reauthPassword)
            user.reauthenticate(cred).await()
        }
        val partialFailures = mutableListOf<String>()
        suspend fun runCleanupStep(step: String, block: suspend () -> Unit) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                partialFailures.add(step)
            }
        }
        // Release username reservation in VYBES named database
        var username: String? = null
        runCleanupStep("public_profile_read") {
            val pubSnap = db.collection("public_profiles").document(uid).get().await()
            username = pubSnap.getString("username")?.lowercase()?.trim()
        }
        if (!username.isNullOrBlank()) {
            runCleanupStep("username_release") {
                db.collection("usernames").document(username!!).delete().await()
            }
        }
        // Delete VYBES-owned profile docs & subcollections and record partial failures
        listOf(
            "liked_tracks", "recently_played", "downloads", "saved_posts",
            "saved_reels", "notifications", "sessions", "search_history",
            "music_signals", "music_prefs", "fcm_tokens"
        ).forEach { sub ->
            runCleanupStep("sub_$sub") {
                val col = db.collection("users").document(uid).collection(sub).get().await()
                col.documents.forEach { it.reference.delete().await() }
            }
        }
        runCleanupStep("note_delete") {
            db.collection("notes").document(uid).delete().await()
        }
        val usernameStepFailed =
            partialFailures.contains("public_profile_read") || partialFailures.contains("username_release")
        if (!usernameStepFailed) {
            runCleanupStep("public_profile_delete") {
                db.collection("public_profiles").document(uid).delete().await()
            }
        } else {
            partialFailures.add("public_profile_delete_deferred")
        }
        runCleanupStep("user_doc_delete") {
            db.collection("users").document(uid).delete().await()
        }

        var deletedAuthIdentity = false
        if (deleteSharedAuthIdentity) {
            user.delete().await()
            deletedAuthIdentity = true
        } else {
            // Sign out locally without deleting the shared Firebase Auth identity
            auth.signOut()
        }
        Result.success(
            AccountDeletionResult(
                vybesDataDeleted = true,
                sharedAuthIdentityDeleted = deletedAuthIdentity,
                partialFailures = partialFailures.toList()
            )
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private suspend fun <T> runOp(op: OperationType, path: String, block: suspend (String) -> T): Result<T> = try {
        val uid = requireUid()
        Result.success(block(uid))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        handleFirestoreError(e, op, path)
        Result.failure(e)
    }

    private suspend fun runOpUnit(op: OperationType, path: String, block: suspend (String) -> Unit): Result<Unit> =
        runOp(op, path) { block(it) }
}

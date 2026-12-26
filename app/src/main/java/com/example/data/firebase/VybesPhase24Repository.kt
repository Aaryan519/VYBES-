package com.example.data.firebase

import com.example.data.model.BroadcastChannel
import com.example.data.model.ChannelMember
import com.example.data.model.ChannelMembershipIndex
import com.example.data.model.ChannelMessage
import com.example.data.model.CreatorInsightWindow
import com.example.data.model.CreatorInsightsSummary
import com.example.data.model.InsightDailySnapshot
import com.example.data.model.Phase24Logic
import com.example.data.model.Post
import com.example.data.model.PostDraft
import com.example.data.model.PublicProfile
import com.example.data.model.Reel
import com.example.data.model.ScheduledPost
import com.example.data.model.Story
import com.example.data.model.StoryHighlight
import com.example.data.model.StorySticker
import com.example.data.model.StoryStickerResponse
import com.example.data.model.StoryStickerStats
import com.example.data.model.VybesTrack
import com.google.firebase.Firebase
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
 * Phase 2.4 repository for:
 * - Story Archive & Highlights (owner-only archive, restore, highlight CRUD/reorder)
 * - Interactive Story Stickers (poll, question, emoji reaction, quiz, music)
 * - Post Drafts & Scheduled Posts (strictly owner-only)
 * - Creator Insights (strictly real stored records + server daily snapshots)
 * - Broadcast Channels (public/private discovery, moderators, members, messages, reactions)
 * - Safe Deep-Link entity lookups
 */
class VybesPhase24Repository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private val estimate = DocumentSnapshot.ServerTimestampBehavior.ESTIMATE

    private fun requireUid(): String =
        auth.currentUser?.uid ?: throw IllegalStateException("Please sign in to continue.")

    // --- 1. Story Archive, Enhanced Story Creation with Stickers & Highlights ---

    suspend fun createStoryWithStickers(
        profile: PublicProfile,
        mediaUrl: String,
        mediaType: String,
        audience: String,
        caption: String,
        attachedTrack: VybesTrack?,
        stickers: List<StorySticker>,
        closeFriendUids: List<String> = emptyList()
    ): Result<String> = runOp(OperationType.CREATE, "stories") { uid ->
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
        val validatedStickers = stickers
            .take(Phase24Logic.MAX_STICKERS_PER_STORY)
            .map { Phase24Logic.validateSticker(it).getOrThrow().toMap() }

        val docRef = db.collection("stories").document()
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
            "archived" to false,
            "restoredAtMs" to 0L,
            "expiresAtMs" to (System.currentTimeMillis() + 24L * 60L * 60L * 1000L),
            "createdAt" to FieldValue.serverTimestamp()
        )
        if (validatedStickers.isNotEmpty()) {
            payload["stickerConfigs"] = validatedStickers
        }
        if (attachedTrack != null) {
            payload["attachedTrackId"] = attachedTrack.trackId.take(160)
            payload["attachedTrackTitle"] = attachedTrack.title.take(200)
            payload["attachedTrackArtist"] = attachedTrack.artist.take(160)
            payload["attachedTrackArtUrl"] = attachedTrack.artworkUrl.take(2000)
            payload["attachedTrackStreamUrl"] = attachedTrack.remoteStreamUrl.ifBlank { attachedTrack.streamUrl }.take(2000)
            payload["attachedTrackDurationMs"] = attachedTrack.durationMs.coerceIn(0L, 7200000L)
        }
        docRef.set(payload.filterValues { it != null }).await()
        docRef.id
    }

    /**
     * Observes strictly the signed-in owner's story archive (active, archived, and expired).
     * Firestore rules enforce `resource.data.authorId == request.auth.uid` for expired/archived stories.
     */
    fun observeMyStoryArchive(uid: String): Flow<List<Story>> =
        db.collection("stories")
            .whereEqualTo("authorId", uid)
            .orderBy("expiresAtMs", Query.Direction.DESCENDING)
            .limit(100)
            .snapshots()
            .map { snap -> snap.toObjects(Story::class.java, estimate) }
            .catch { err ->
                if (err is CancellationException) throw err
                emit(emptyList())
            }

    suspend fun setStoryArchived(storyId: String, archived: Boolean): Result<Unit> =
        runOpUnit(OperationType.UPDATE, "stories/$storyId") {
            val updates = mutableMapOf<String, Any>("archived" to archived)
            if (!archived) {
                updates["restoredAtMs"] = System.currentTimeMillis()
            }
            db.collection("stories").document(storyId).update(updates).await()
        }

    suspend fun createHighlightFromStories(
        title: String,
        coverUrl: String,
        stories: List<Story>,
        ownerPrivate: Boolean
    ): Result<String> = runOp(OperationType.CREATE, "highlights") { uid ->
        val safeTitle = title.trim().take(60)
        require(safeTitle.isNotEmpty()) { "Highlight title is required" }
        val eligible = stories
            .filter { Phase24Logic.isStoryEligibleForHighlight(it, uid) }
            .distinctBy { it.id }
            .take(Phase24Logic.MAX_HIGHLIGHT_ITEMS)
        require(eligible.isNotEmpty()) { "Select at least one of your stories." }

        val ref = db.collection("highlights").document()
        ref.set(
            mapOf(
                "ownerId" to uid,
                "ownerPrivate" to ownerPrivate,
                "title" to safeTitle,
                "coverUrl" to coverUrl.ifBlank { eligible.first().mediaUrl }.take(200000),
                "storyIds" to eligible.map { it.id },
                "storyMediaUrls" to eligible.map { it.mediaUrl },
                "storyCaptions" to eligible.map { it.caption.take(400) },
                "sortOrder" to 0,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        ref.id
    }

    suspend fun updateHighlightFull(
        highlightId: String,
        title: String,
        coverUrl: String,
        stories: List<Story>? = null,
        sortOrder: Int? = null
    ): Result<Unit> = runOpUnit(OperationType.UPDATE, "highlights/$highlightId") { uid ->
        val safeTitle = title.trim().take(60)
        require(safeTitle.isNotEmpty()) { "Highlight title is required" }
        val updates = mutableMapOf<String, Any>(
            "title" to safeTitle,
            "coverUrl" to coverUrl.take(200000),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (stories != null) {
            val eligible = stories
                .filter { Phase24Logic.isStoryEligibleForHighlight(it, uid) }
                .distinctBy { it.id }
                .take(Phase24Logic.MAX_HIGHLIGHT_ITEMS)
            updates["storyIds"] = eligible.map { it.id }
            updates["storyMediaUrls"] = eligible.map { it.mediaUrl }
            updates["storyCaptions"] = eligible.map { it.caption.take(400) }
        }
        if (sortOrder != null) {
            updates["sortOrder"] = sortOrder.coerceIn(0, 999)
        }
        db.collection("highlights").document(highlightId).update(updates).await()
    }

    suspend fun reorderHighlights(orderedHighlights: List<StoryHighlight>): Result<Unit> =
        runOpUnit(OperationType.UPDATE, "highlights") { uid ->
            val batch = db.batch()
            orderedHighlights.forEachIndexed { idx, hl ->
                if (hl.ownerId == uid && hl.id.isNotBlank()) {
                    batch.update(
                        db.collection("highlights").document(hl.id),
                        mapOf(
                            "sortOrder" to idx,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
            batch.commit().await()
        }

    // --- 2. Interactive Story Sticker Responses ---

    suspend fun submitStickerResponse(
        story: Story,
        sticker: StorySticker,
        responder: PublicProfile,
        selectedOptionIndex: Int = -1,
        answerText: String = "",
        emojiValue: String = ""
    ): Result<Unit> = runOpUnit(OperationType.CREATE, "stories/${story.id}/sticker_responses") { uid ->
        if (story.isExpired()) {
            throw IllegalStateException("This story has expired and no longer accepts responses.")
        }
        if (story.authorId == uid) {
            throw IllegalStateException("Story owners cannot respond to their own stickers.")
        }
        val responseId = "${sticker.id}_$uid"
        val ref = db.collection("stories").document(story.id)
            .collection("sticker_responses").document(responseId)
        val payload = mapOf(
            "stickerId" to sticker.id.take(64),
            "stickerType" to sticker.type.take(24),
            "userId" to uid,
            "displayName" to responder.displayName.ifBlank { "VYBES User" }.take(80),
            "selectedOptionIndex" to selectedOptionIndex.coerceIn(-1, 3),
            "answerText" to answerText.trim().take(240),
            "emojiValue" to emojiValue.take(12),
            "createdAt" to FieldValue.serverTimestamp()
        )
        ref.set(payload).await()
    }

    suspend fun fetchMyStickerResponses(
        storyId: String,
        stickerIds: List<String>
    ): Map<String, StoryStickerResponse> {
        val uid = auth.currentUser?.uid ?: return emptyMap()
        if (storyId.isBlank() || stickerIds.isEmpty()) return emptyMap()
        val out = mutableMapOf<String, StoryStickerResponse>()
        for (sid in stickerIds.distinct().take(Phase24Logic.MAX_STICKERS_PER_STORY)) {
            runCatching {
                val doc = db.collection("stories").document(storyId)
                    .collection("sticker_responses").document("${sid}_$uid").get().await()
                doc.toObject(StoryStickerResponse::class.java, estimate)?.let { out[sid] = it }
            }
        }
        return out
    }

    fun observeOwnerStickerResponses(storyId: String): Flow<List<StoryStickerResponse>> =
        db.collection("stories").document(storyId).collection("sticker_responses")
            .snapshots()
            .map { snap -> snap.toObjects(StoryStickerResponse::class.java, estimate) }
            .catch { err ->
                if (err is CancellationException) throw err
                emit(emptyList())
            }

    fun observeStickerStats(storyId: String): Flow<Map<String, StoryStickerStats>> =
        db.collection("stories").document(storyId).collection("sticker_stats")
            .snapshots()
            .map { snap ->
                snap.toObjects(StoryStickerStats::class.java, estimate)
                    .associateBy { it.stickerId.ifBlank { it.id } }
            }
            .catch { err ->
                if (err is CancellationException) throw err
                emit(emptyMap())
            }

    // --- 3. Post Drafts & Scheduled Posts (Strictly Owner-Only) ---

    fun observeMyDrafts(uid: String): Flow<List<PostDraft>> =
        db.collection("users").document(uid).collection("drafts")
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .limit(50)
            .snapshots()
            .map { snap -> snap.toObjects(PostDraft::class.java, estimate) }
            .catch { err ->
                if (err is CancellationException) throw err
                emit(emptyList())
            }

    suspend fun saveDraft(draft: PostDraft): Result<String> =
        runOp(OperationType.WRITE, "users/drafts") { uid ->
            val ref = if (draft.id.isNotBlank()) {
                db.collection("users").document(uid).collection("drafts").document(draft.id)
            } else {
                db.collection("users").document(uid).collection("drafts").document()
            }
            val payload = mutableMapOf<String, Any>(
                "ownerId" to uid,
                "mode" to if (draft.mode in setOf("POST", "REEL", "STORY")) draft.mode else "POST",
                "caption" to draft.caption.trim().take(2200),
                "mediaUrls" to draft.mediaUrls.filter { it.isNotBlank() }.take(5),
                "storagePaths" to draft.storagePaths.filter { it.isNotBlank() }.take(5),
                "mediaType" to if (draft.mediaType == "VIDEO") "VIDEO" else "PHOTO",
                "hashtags" to draft.hashtags.distinct().take(20),
                "mentions" to draft.mentions.distinct().take(20),
                "taggedUsernames" to draft.taggedUsernames.distinct().take(20),
                "storyAudience" to draft.storyAudience.ifBlank { "PUBLIC" }.take(20),
                "originalAudio" to draft.originalAudio,
                "attachedTrackId" to draft.attachedTrackId.take(160),
                "attachedTrackTitle" to draft.attachedTrackTitle.take(200),
                "attachedTrackArtist" to draft.attachedTrackArtist.take(160),
                "attachedTrackArtUrl" to draft.attachedTrackArtUrl.take(2000),
                "attachedTrackStreamUrl" to draft.attachedTrackStreamUrl.take(2000),
                "attachedTrackDurationMs" to draft.attachedTrackDurationMs.coerceIn(0L, 7200000L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (draft.id.isBlank()) {
                payload["createdAt"] = FieldValue.serverTimestamp()
                ref.set(payload).await()
            } else {
                ref.set(payload + ("createdAt" to (draft.createdAt ?: FieldValue.serverTimestamp()))).await()
            }
            ref.id
        }

    suspend fun deleteDraft(draft: PostDraft, storageRepo: VybesStorageRepository? = null): Result<Unit> =
        runOpUnit(OperationType.DELETE, "users/drafts/${draft.id}") { uid ->
            db.collection("users").document(uid).collection("drafts").document(draft.id).delete().await()
            // Clean up any orphaned uploaded media belonging to this user.
            if (storageRepo != null && draft.storagePaths.isNotEmpty()) {
                draft.storagePaths.forEach { path ->
                    if (path.contains("/$uid/")) {
                        runCatching { storageRepo.deleteObject(path) }
                    }
                }
            }
        }

    fun observeMyScheduledPosts(uid: String): Flow<List<ScheduledPost>> =
        db.collection("users").document(uid).collection("scheduled_posts")
            .orderBy("scheduledForMs", Query.Direction.ASCENDING)
            .limit(50)
            .snapshots()
            .map { snap -> snap.toObjects(ScheduledPost::class.java, estimate) }
            .catch { err ->
                if (err is CancellationException) throw err
                emit(emptyList())
            }

    suspend fun schedulePost(
        profile: PublicProfile,
        caption: String,
        mediaUrls: List<String>,
        storagePaths: List<String>,
        mediaType: String,
        hashtags: List<String>,
        mentions: List<String>,
        taggedUsernames: List<String>,
        attachedTrack: VybesTrack?,
        scheduledForMs: Long
    ): Result<String> = runOp(OperationType.CREATE, "users/scheduled_posts") { uid ->
        Phase24Logic.validateScheduleTimestamp(scheduledForMs).getOrThrow()
        val cleanUrls = mediaUrls.filter { it.isNotBlank() }.take(5)
        require(cleanUrls.isNotEmpty()) { "Select media before scheduling a post." }

        val ref = db.collection("users").document(uid).collection("scheduled_posts").document()
        val payload = mapOf(
            "ownerId" to uid,
            "authorName" to profile.displayName.ifBlank { "VYBES Creator" }.take(80),
            "authorUsername" to profile.username.ifBlank { "creator" }.take(40),
            "authorAvatarUrl" to profile.avatarUrl.take(200000),
            "authorPrivate" to profile.privateAccount,
            "caption" to caption.trim().take(2200),
            "mediaUrls" to cleanUrls,
            "storagePaths" to storagePaths.filter { it.isNotBlank() }.take(5),
            "mediaType" to if (mediaType == "VIDEO") "VIDEO" else "PHOTO",
            "hashtags" to hashtags.distinct().take(20),
            "mentions" to mentions.distinct().take(20),
            "taggedUsernames" to taggedUsernames.distinct().take(20),
            "attachedTrackId" to (attachedTrack?.trackId.orEmpty()).take(160),
            "attachedTrackTitle" to (attachedTrack?.title.orEmpty()).take(200),
            "attachedTrackArtist" to (attachedTrack?.artist.orEmpty()).take(160),
            "attachedTrackArtUrl" to (attachedTrack?.artworkUrl.orEmpty()).take(2000),
            "attachedTrackStreamUrl" to (attachedTrack?.let { it.remoteStreamUrl.ifBlank { it.streamUrl } }.orEmpty()).take(2000),
            "attachedTrackDurationMs" to (attachedTrack?.durationMs ?: 0L).coerceIn(0L, 7200000L),
            "scheduledForMs" to scheduledForMs,
            "status" to "SCHEDULED",
            "publishedPostId" to "",
            "failureReason" to "",
            "attemptCount" to 0,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        ref.set(payload).await()
        ref.id
    }

    suspend fun cancelScheduledPost(
        scheduled: ScheduledPost,
        storageRepo: VybesStorageRepository? = null
    ): Result<Unit> = runOpUnit(OperationType.UPDATE, "users/scheduled_posts/${scheduled.id}") { uid ->
        require(scheduled.status in setOf("SCHEDULED", "FAILED")) {
            "Only pending or failed scheduled posts can be cancelled."
        }
        db.collection("users").document(uid).collection("scheduled_posts").document(scheduled.id)
            .update(
                mapOf(
                    "status" to "CANCELLED",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        if (storageRepo != null && scheduled.storagePaths.isNotEmpty()) {
            scheduled.storagePaths.forEach { path ->
                if (path.contains("/$uid/")) {
                    runCatching { storageRepo.deleteObject(path) }
                }
            }
        }
    }

    // --- 4. Creator Insights (Real Stored Data Only) ---

    suspend fun loadCreatorInsights(
        window: CreatorInsightWindow,
        followerCount: Long
    ): Result<CreatorInsightsSummary> = runOp(OperationType.LIST, "creator_insights") { uid ->
        val postsSnap = db.collection("posts").whereEqualTo("authorId", uid).limit(200).get().await()
        val reelsSnap = db.collection("reels").whereEqualTo("authorId", uid).limit(200).get().await()
        val storiesSnap = db.collection("stories").whereEqualTo("authorId", uid).limit(200).get().await()
        val snapshotsSnap = runCatching {
            db.collection("users").document(uid).collection("insight_snapshots")
                .orderBy("dateKey", Query.Direction.DESCENDING)
                .limit(90)
                .get()
                .await()
        }.getOrNull()

        val posts = postsSnap.toObjects(Post::class.java, estimate)
        val reels = reelsSnap.toObjects(Reel::class.java, estimate)
        val stories = storiesSnap.toObjects(Story::class.java, estimate)
        val snapshots = snapshotsSnap?.toObjects(InsightDailySnapshot::class.java, estimate).orEmpty()

        Phase24Logic.computeCreatorInsights(
            window = window,
            ownerId = uid,
            posts = posts,
            reels = reels,
            stories = stories,
            followerCount = followerCount,
            snapshots = snapshots
        )
    }

    // --- 5. Broadcast Channels ---

    fun observePublicChannels(): Flow<List<BroadcastChannel>> =
        db.collection("broadcast_channels")
            .whereEqualTo("publicChannel", true)
            .whereEqualTo("deleted", false)
            .limit(50)
            .snapshots()
            .map { snap -> snap.toObjects(BroadcastChannel::class.java, estimate) }
            .catch { err ->
                if (err is CancellationException) throw err
                emit(emptyList())
            }

    fun observeMyOwnedChannels(uid: String): Flow<List<BroadcastChannel>> =
        db.collection("broadcast_channels")
            .whereEqualTo("ownerId", uid)
            .whereEqualTo("deleted", false)
            .limit(30)
            .snapshots()
            .map { snap -> snap.toObjects(BroadcastChannel::class.java, estimate) }
            .catch { err ->
                if (err is CancellationException) throw err
                emit(emptyList())
            }

    fun observeMyChannelMemberships(uid: String): Flow<List<ChannelMembershipIndex>> =
        db.collection("users").document(uid).collection("channel_memberships")
            .snapshots()
            .map { snap -> snap.toObjects(ChannelMembershipIndex::class.java, estimate) }
            .catch { err ->
                if (err is CancellationException) throw err
                emit(emptyList())
            }

    fun observeChannelMessages(channelId: String): Flow<List<ChannelMessage>> =
        db.collection("broadcast_channels").document(channelId)
            .collection("messages")
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .limit(100)
            .snapshots()
            .map { snap -> snap.toObjects(ChannelMessage::class.java, estimate) }
            .catch { err ->
                if (err is CancellationException) throw err
                emit(emptyList())
            }

    fun observeChannelMembers(channelId: String): Flow<List<ChannelMember>> =
        db.collection("broadcast_channels").document(channelId)
            .collection("members")
            .limit(100)
            .snapshots()
            .map { snap -> snap.toObjects(ChannelMember::class.java, estimate) }
            .catch { err ->
                if (err is CancellationException) throw err
                emit(emptyList())
            }

    suspend fun createBroadcastChannel(
        owner: PublicProfile,
        name: String,
        description: String,
        avatarUrl: String,
        publicChannel: Boolean
    ): Result<String> = runOp(OperationType.CREATE, "broadcast_channels") { uid ->
        val safeName = name.trim().take(80)
        require(safeName.length >= 2) { "Channel name must be at least 2 characters." }
        val ref = db.collection("broadcast_channels").document()
        val batch = db.batch()
        batch.set(
            ref,
            mapOf(
                "ownerId" to uid,
                "ownerName" to owner.displayName.ifBlank { "VYBES Creator" }.take(80),
                "ownerUsername" to owner.username.take(40),
                "ownerAvatarUrl" to owner.avatarUrl.take(200000),
                "name" to safeName,
                "description" to description.trim().take(300),
                "avatarUrl" to avatarUrl.take(200000),
                "publicChannel" to publicChannel,
                "moderatorUids" to emptyList<String>(),
                "memberCount" to 1L,
                "lastMessage" to "",
                "deleted" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
        batch.set(
            ref.collection("members").document(uid),
            mapOf(
                "userId" to uid,
                "displayName" to owner.displayName.ifBlank { "VYBES Creator" }.take(80),
                "username" to owner.username.take(40),
                "avatarUrl" to owner.avatarUrl.take(200000),
                "role" to "OWNER",
                "joinedAt" to FieldValue.serverTimestamp()
            )
        )
        batch.set(
            db.collection("users").document(uid).collection("channel_memberships").document(ref.id),
            mapOf(
                "channelId" to ref.id,
                "channelName" to safeName,
                "publicChannel" to publicChannel,
                "role" to "OWNER",
                "joinedAt" to FieldValue.serverTimestamp()
            )
        )
        batch.commit().await()
        ref.id
    }

    suspend fun joinBroadcastChannel(channel: BroadcastChannel, member: PublicProfile): Result<Unit> =
        runOpUnit(OperationType.CREATE, "broadcast_channels/${channel.id}/members") { uid ->
            require(Phase24Logic.canJoinBroadcastChannel(channel, uid)) {
                "You cannot join this private or deleted channel."
            }
            val role = when {
                channel.ownerId == uid -> "OWNER"
                uid in channel.moderatorUids -> "MODERATOR"
                else -> "MEMBER"
            }
            val batch = db.batch()
            batch.set(
                db.collection("broadcast_channels").document(channel.id).collection("members").document(uid),
                mapOf(
                    "userId" to uid,
                    "displayName" to member.displayName.ifBlank { "VYBES User" }.take(80),
                    "username" to member.username.take(40),
                    "avatarUrl" to member.avatarUrl.take(200000),
                    "role" to role,
                    "joinedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.set(
                db.collection("users").document(uid).collection("channel_memberships").document(channel.id),
                mapOf(
                    "channelId" to channel.id,
                    "channelName" to channel.name.take(80),
                    "publicChannel" to channel.publicChannel,
                    "role" to role,
                    "joinedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
        }

    suspend fun leaveBroadcastChannel(channelId: String): Result<Unit> =
        runOpUnit(OperationType.DELETE, "broadcast_channels/$channelId/members") { uid ->
            val batch = db.batch()
            batch.delete(db.collection("broadcast_channels").document(channelId).collection("members").document(uid))
            batch.delete(db.collection("users").document(uid).collection("channel_memberships").document(channelId))
            batch.commit().await()
        }

    suspend fun updateChannelMetadata(
        channelId: String,
        name: String,
        description: String,
        publicChannel: Boolean
    ): Result<Unit> = runOpUnit(OperationType.UPDATE, "broadcast_channels/$channelId") {
        val safeName = name.trim().take(80)
        require(safeName.length >= 2) { "Channel name must be at least 2 characters." }
        db.collection("broadcast_channels").document(channelId).update(
            mapOf(
                "name" to safeName,
                "description" to description.trim().take(300),
                "publicChannel" to publicChannel,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun setChannelModerator(
        channel: BroadcastChannel,
        targetUid: String,
        makeModerator: Boolean
    ): Result<Unit> = runOpUnit(OperationType.UPDATE, "broadcast_channels/${channel.id}") { uid ->
        require(channel.isOwner(uid)) { "Only the channel owner can manage moderators." }
        require(targetUid.isNotBlank() && targetUid != uid) { "Select a valid member." }
        val updatedMods = if (makeModerator) {
            (channel.moderatorUids + targetUid).distinct().take(20)
        } else {
            channel.moderatorUids.filterNot { it == targetUid }
        }
        val batch = db.batch()
        batch.update(
            db.collection("broadcast_channels").document(channel.id),
            mapOf(
                "moderatorUids" to updatedMods,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
        batch.update(
            db.collection("broadcast_channels").document(channel.id).collection("members").document(targetUid),
            mapOf("role" to if (makeModerator) "MODERATOR" else "MEMBER")
        )
        batch.commit().await()
    }

    suspend fun publishChannelMessage(
        channel: BroadcastChannel,
        sender: PublicProfile,
        text: String,
        mediaUrl: String = "",
        mediaType: String = "TEXT",
        sharedTrack: VybesTrack? = null
    ): Result<Unit> = runOpUnit(OperationType.CREATE, "broadcast_channels/${channel.id}/messages") { uid ->
        require(channel.canPublish(uid)) { "Only the owner or moderators can post in this channel." }
        val cleanText = text.trim().take(2000)
        require(cleanText.isNotBlank() || mediaUrl.isNotBlank() || sharedTrack != null) {
            "Enter a message or attach media."
        }
        val msgRef = db.collection("broadcast_channels").document(channel.id)
            .collection("messages").document()
        val payload = mutableMapOf<String, Any>(
            "senderId" to uid,
            "senderName" to sender.displayName.ifBlank { "Creator" }.take(80),
            "senderAvatarUrl" to sender.avatarUrl.take(200000),
            "text" to cleanText,
            "mediaUrl" to mediaUrl.take(250000),
            "mediaType" to if (mediaType in setOf("TEXT", "IMAGE", "VIDEO", "TRACK")) mediaType else "TEXT",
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
        msgRef.set(payload).await()
    }

    suspend fun toggleChannelMessageReaction(
        channelId: String,
        message: ChannelMessage,
        emoji: String
    ): Result<Unit> = runOpUnit(OperationType.UPDATE, "broadcast_channels/$channelId/messages/${message.id}") { uid ->
        val ref = db.collection("broadcast_channels").document(channelId)
            .collection("messages").document(message.id)
        if (message.reactions[uid] == emoji) {
            ref.update("reactions.$uid", FieldValue.delete()).await()
        } else {
            ref.update("reactions.$uid", emoji.take(12)).await()
        }
    }

    suspend fun softDeleteChannel(channelId: String): Result<Unit> =
        runOpUnit(OperationType.UPDATE, "broadcast_channels/$channelId") {
            db.collection("broadcast_channels").document(channelId).update(
                mapOf(
                    "deleted" to true,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }

    // --- 6. Safe Deep-Link Lookups ---

    suspend fun fetchProfileByIdentifier(identifier: String): Result<PublicProfile?> = runOp(OperationType.GET, "public_profiles") {
        val clean = identifier.trim().removePrefix("@")
        if (clean.isBlank()) return@runOp null
        val byId = runCatching {
            db.collection("public_profiles").document(clean).get().await()
                .toObject(PublicProfile::class.java, estimate)
        }.getOrNull()
        if (byId != null && byId.userId.isNotBlank()) return@runOp byId

        val byUsername = db.collection("public_profiles")
            .whereEqualTo("username", clean.lowercase())
            .limit(1)
            .get().await()
            .toObjects(PublicProfile::class.java, estimate)
            .firstOrNull()
        byUsername
    }

    suspend fun fetchPostById(postId: String): Result<Post?> = runOp(OperationType.GET, "posts/$postId") {
        db.collection("posts").document(postId).get().await().toObject(Post::class.java, estimate)
    }

    suspend fun fetchReelById(reelId: String): Result<Reel?> = runOp(OperationType.GET, "reels/$reelId") {
        db.collection("reels").document(reelId).get().await().toObject(Reel::class.java, estimate)
    }

    suspend fun fetchChannelById(channelId: String): Result<BroadcastChannel?> =
        runOp(OperationType.GET, "broadcast_channels/$channelId") {
            val ch = db.collection("broadcast_channels").document(channelId).get().await()
                .toObject(BroadcastChannel::class.java, estimate)
            if (ch?.deleted == true) null else ch
        }

    private suspend fun <T> runOp(op: OperationType, path: String, block: suspend (String) -> T): Result<T> = try {
        val uid = requireUid()
        Result.success(block(uid))
    } catch (e: CancellationException) {
        throw e
    } catch (e: FirebaseFirestoreException) {
        handleFirestoreError(e, op, path)
        Result.failure(e)
    } catch (e: Exception) {
        Result.failure(e)
    }

    private suspend fun runOpUnit(op: OperationType, path: String, block: suspend (String) -> Unit): Result<Unit> =
        runOp(op, path) { block(it) }
}

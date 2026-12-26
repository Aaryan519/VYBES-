package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

// --- 1. Interactive Story Stickers ---

enum class StoryStickerType(val wire: String) {
    POLL("POLL"),
    QUESTION("QUESTION"),
    EMOJI_REACTION("EMOJI_REACTION"),
    QUIZ("QUIZ"),
    MUSIC("MUSIC");

    companion object {
        fun fromWire(raw: String?): StoryStickerType? =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) }
    }
}

@Keep
data class StorySticker(
    val id: String = "",
    val type: String = "POLL", // POLL | QUESTION | EMOJI_REACTION | QUIZ | MUSIC
    val prompt: String = "",
    val options: List<String> = emptyList(),
    val correctOptionIndex: Int = -1,
    val emoji: String = "🔥",
    val trackId: String = "",
    val trackTitle: String = "",
    val trackArtist: String = "",
    val trackArtUrl: String = "",
    val trackStreamUrl: String = "",
    val trackDurationMs: Long = 0L
) {
    fun toMap(): Map<String, Any> {
        val map = mutableMapOf<String, Any>(
            "id" to id.take(64),
            "type" to type.take(24),
            "prompt" to prompt.trim().take(160)
        )
        if (options.isNotEmpty()) {
            map["options"] = options.map { it.trim().take(60) }.filter { it.isNotEmpty() }.take(4)
        }
        if (type == StoryStickerType.QUIZ.wire && correctOptionIndex >= 0) {
            map["correctOptionIndex"] = correctOptionIndex
        }
        if (type == StoryStickerType.EMOJI_REACTION.wire && emoji.isNotBlank()) {
            map["emoji"] = emoji.take(12)
        }
        if (type == StoryStickerType.MUSIC.wire && trackId.isNotBlank()) {
            map["trackId"] = trackId.take(160)
            map["trackTitle"] = trackTitle.take(200)
            map["trackArtist"] = trackArtist.take(160)
            map["trackArtUrl"] = trackArtUrl.take(2000)
            map["trackStreamUrl"] = trackStreamUrl.take(2000)
            map["trackDurationMs"] = trackDurationMs.coerceIn(0L, 7200000L)
        }
        return map
    }

    fun toTrackOrNull(): VybesTrack? {
        if (trackId.isBlank() || trackStreamUrl.isBlank()) return null
        return VybesTrack(
            trackId = trackId,
            title = trackTitle.ifBlank { "Story Track" },
            artist = trackArtist.ifBlank { "Unknown Artist" },
            artworkUrl = trackArtUrl,
            streamUrl = trackStreamUrl,
            durationMs = trackDurationMs,
            provider = "AUDIUS",
            fullTrackAvailable = true
        )
    }

    companion object {
        fun fromMap(map: Map<String, Any?>): StorySticker? {
            val id = (map["id"] as? String)?.trim().orEmpty()
            val type = (map["type"] as? String)?.trim()?.uppercase().orEmpty()
            if (id.isBlank() || StoryStickerType.fromWire(type) == null) return null
            val rawOptions = (map["options"] as? List<*>)
                ?.mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }
                .orEmpty()
            return StorySticker(
                id = id,
                type = type,
                prompt = (map["prompt"] as? String).orEmpty(),
                options = rawOptions,
                correctOptionIndex = (map["correctOptionIndex"] as? Number)?.toInt() ?: -1,
                emoji = (map["emoji"] as? String).orEmpty().ifBlank { "🔥" },
                trackId = (map["trackId"] as? String).orEmpty(),
                trackTitle = (map["trackTitle"] as? String).orEmpty(),
                trackArtist = (map["trackArtist"] as? String).orEmpty(),
                trackArtUrl = (map["trackArtUrl"] as? String).orEmpty(),
                trackStreamUrl = (map["trackStreamUrl"] as? String).orEmpty(),
                trackDurationMs = (map["trackDurationMs"] as? Number)?.toLong() ?: 0L
            )
        }
    }
}

@Keep
@IgnoreExtraProperties
data class StoryStickerResponse(
    @DocumentId val id: String = "",
    val stickerId: String = "",
    val stickerType: String = "POLL",
    val userId: String = "",
    val displayName: String = "",
    val selectedOptionIndex: Int = -1,
    val answerText: String = "",
    val emojiValue: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class StoryStickerStats(
    @DocumentId val id: String = "",
    val stickerId: String = "",
    val stickerType: String = "POLL",
    val totalResponses: Long = 0L,
    val optionCounts: Map<String, Long> = emptyMap(),
    @ServerTimestamp val updatedAt: Timestamp? = null
)

// --- 2. Post Drafts & Scheduled Posts (Strictly Owner-Only) ---

@Keep
@IgnoreExtraProperties
data class PostDraft(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val mode: String = "POST", // POST | REEL | STORY
    val caption: String = "",
    val mediaUrls: List<String> = emptyList(),
    val storagePaths: List<String> = emptyList(),
    val mediaType: String = "PHOTO",
    val hashtags: List<String> = emptyList(),
    val mentions: List<String> = emptyList(),
    val taggedUsernames: List<String> = emptyList(),
    val storyAudience: String = "PUBLIC",
    val originalAudio: Boolean = false,
    val attachedTrackId: String = "",
    val attachedTrackTitle: String = "",
    val attachedTrackArtist: String = "",
    val attachedTrackArtUrl: String = "",
    val attachedTrackStreamUrl: String = "",
    val attachedTrackDurationMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toAttachedTrackOrNull(): VybesTrack? {
        if (attachedTrackId.isBlank() || attachedTrackStreamUrl.isBlank()) return null
        return VybesTrack(
            trackId = attachedTrackId,
            title = attachedTrackTitle.ifBlank { "Attached Track" },
            artist = attachedTrackArtist.ifBlank { "Unknown Artist" },
            artworkUrl = attachedTrackArtUrl,
            streamUrl = attachedTrackStreamUrl,
            durationMs = attachedTrackDurationMs,
            provider = "AUDIUS",
            fullTrackAvailable = true
        )
    }
}

@Keep
@IgnoreExtraProperties
data class ScheduledPost(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val authorName: String = "",
    val authorUsername: String = "",
    val authorAvatarUrl: String = "",
    val authorPrivate: Boolean = false,
    val caption: String = "",
    val mediaUrls: List<String> = emptyList(),
    val storagePaths: List<String> = emptyList(),
    val mediaType: String = "PHOTO",
    val hashtags: List<String> = emptyList(),
    val mentions: List<String> = emptyList(),
    val taggedUsernames: List<String> = emptyList(),
    val attachedTrackId: String = "",
    val attachedTrackTitle: String = "",
    val attachedTrackArtist: String = "",
    val attachedTrackArtUrl: String = "",
    val attachedTrackStreamUrl: String = "",
    val attachedTrackDurationMs: Long = 0L,
    val scheduledForMs: Long = 0L,
    val status: String = "SCHEDULED", // SCHEDULED | PROCESSING | PUBLISHED | FAILED | CANCELLED
    val publishedPostId: String = "",
    val failureReason: String = "",
    val attemptCount: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

// --- 3. Creator Insights ---

enum class CreatorInsightWindow(val label: String, val days: Int) {
    DAYS_7("7D", 7),
    DAYS_30("30D", 30),
    DAYS_90("90D", 90),
    ALL("All", 0)
}

@Keep
@IgnoreExtraProperties
data class InsightDailySnapshot(
    @DocumentId val id: String = "", // yyyy-MM-dd
    val dateKey: String = "",
    val followersCount: Long = 0L,
    val postViews: Long = 0L,
    val postReach: Long = 0L,
    val postImpressions: Long = 0L,
    val reelViews: Long = 0L,
    val storyViews: Long = 0L,
    val sharesCount: Long = 0L,
    val recorded: Boolean = true,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class CreatorInsightsSummary(
    val window: CreatorInsightWindow,
    val postsCount: Int = 0,
    val reelsCount: Int = 0,
    val storiesCount: Int = 0,
    val postLikes: Long = 0L,
    val postComments: Long = 0L,
    val reelViews: Long = 0L,
    val reelLikes: Long = 0L,
    val reelComments: Long = 0L,
    val reelSaves: Long = 0L,
    val storyViews: Long = 0L,
    val followerCount: Long = 0L,
    val followerGrowthDelta: Long? = null,
    val postReach: Long? = null,
    val postImpressions: Long? = null,
    val sharesCount: Long? = null,
    val totalEngagements: Long = 0L,
    val engagementRatePercent: Double? = null,
    val windowStartMs: Long = 0L,
    val windowEndMs: Long = 0L,
    val hasSufficientSnapshotHistory: Boolean = false
)

// --- 4. Broadcast Channels ---

@Keep
@IgnoreExtraProperties
data class BroadcastChannel(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val ownerName: String = "",
    val ownerUsername: String = "",
    val ownerAvatarUrl: String = "",
    val name: String = "",
    val description: String = "",
    val avatarUrl: String = "",
    val publicChannel: Boolean = true,
    val moderatorUids: List<String> = emptyList(),
    val memberCount: Long = 1L,
    val lastMessage: String = "",
    val deleted: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun canPublish(uid: String): Boolean =
        !deleted && uid.isNotBlank() && (ownerId == uid || uid in moderatorUids)

    fun isOwner(uid: String): Boolean = uid.isNotBlank() && ownerId == uid
}

@Keep
@IgnoreExtraProperties
data class ChannelMember(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val username: String = "",
    val avatarUrl: String = "",
    val role: String = "MEMBER", // OWNER | MODERATOR | MEMBER
    @ServerTimestamp val joinedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChannelMessage(
    @DocumentId val id: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val senderAvatarUrl: String = "",
    val text: String = "",
    val mediaUrl: String = "",
    val mediaType: String = "TEXT", // TEXT | IMAGE | VIDEO | TRACK
    val sharedTrackId: String = "",
    val sharedTrackTitle: String = "",
    val sharedTrackArtist: String = "",
    val sharedTrackArtUrl: String = "",
    val sharedTrackStreamUrl: String = "",
    val sharedTrackDurationMs: Long = 0L,
    val reactions: Map<String, String> = emptyMap(),
    val deleted: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    fun toSharedTrackOrNull(): VybesTrack? {
        if (sharedTrackId.isBlank() || sharedTrackStreamUrl.isBlank()) return null
        return VybesTrack(
            trackId = sharedTrackId,
            title = sharedTrackTitle.ifBlank { "Channel Track" },
            artist = sharedTrackArtist.ifBlank { "Unknown Artist" },
            artworkUrl = sharedTrackArtUrl,
            streamUrl = sharedTrackStreamUrl,
            durationMs = sharedTrackDurationMs,
            provider = "AUDIUS",
            fullTrackAvailable = true
        )
    }
}

@Keep
@IgnoreExtraProperties
data class ChannelMembershipIndex(
    @DocumentId val id: String = "",
    val channelId: String = "",
    val channelName: String = "",
    val publicChannel: Boolean = true,
    val role: String = "MEMBER",
    @ServerTimestamp val joinedAt: Timestamp? = null
)

// --- 5. Pure Phase 2.4 Domain Logic (JVM Unit-Testable) ---

object Phase24Logic {
    const val MIN_SCHEDULE_LEAD_MS = 2 * 60 * 1000L // 2 minutes in future
    const val MAX_SCHEDULE_HORIZON_MS = 90L * 24L * 60L * 60L * 1000L // 90 days
    const val MAX_STICKERS_PER_STORY = 3
    const val MAX_HIGHLIGHT_ITEMS = 20
    const val FIRESTORE_IN_CHUNK_SIZE = 30

    fun validateScheduleTimestamp(scheduledForMs: Long, nowMs: Long = System.currentTimeMillis()): Result<Long> {
        if (scheduledForMs <= nowMs) {
            return Result.failure(IllegalArgumentException("Schedule time must be in the future."))
        }
        if (scheduledForMs < nowMs + MIN_SCHEDULE_LEAD_MS) {
            return Result.failure(IllegalArgumentException("Schedule time must be at least 2 minutes from now."))
        }
        if (scheduledForMs > nowMs + MAX_SCHEDULE_HORIZON_MS) {
            return Result.failure(IllegalArgumentException("Schedule time cannot be more than 90 days ahead."))
        }
        return Result.success(scheduledForMs)
    }

    fun isStoryEligibleForHighlight(story: Story, currentUid: String): Boolean =
        currentUid.isNotBlank() && story.authorId == currentUid && story.mediaUrl.isNotBlank()

    fun canRestoreStory(story: Story, currentUid: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        currentUid.isNotBlank() &&
            story.authorId == currentUid &&
            story.archived &&
            story.expiresAtMs > nowMs

    fun reorderHighlights(highlights: List<StoryHighlight>, orderedIds: List<String>): List<StoryHighlight> {
        val rank = orderedIds.withIndex().associate { (i, id) -> id to i }
        return highlights.sortedBy { rank[it.id] ?: Int.MAX_VALUE }
            .mapIndexed { idx, hl -> hl.copy(sortOrder = idx) }
    }

    fun validateSticker(sticker: StorySticker): Result<StorySticker> {
        val type = StoryStickerType.fromWire(sticker.type)
            ?: return Result.failure(IllegalArgumentException("Unsupported sticker type."))
        if (sticker.id.isBlank()) {
            return Result.failure(IllegalArgumentException("Sticker ID is required."))
        }
        return when (type) {
            StoryStickerType.POLL -> {
                val opts = sticker.options.map { it.trim() }.filter { it.isNotEmpty() }
                if (sticker.prompt.isBlank()) Result.failure(IllegalArgumentException("Poll question is required."))
                else if (opts.size < 2 || opts.size > 4) Result.failure(IllegalArgumentException("Polls need 2–4 options."))
                else Result.success(sticker.copy(prompt = sticker.prompt.trim().take(160), options = opts))
            }
            StoryStickerType.QUIZ -> {
                val opts = sticker.options.map { it.trim() }.filter { it.isNotEmpty() }
                if (sticker.prompt.isBlank()) Result.failure(IllegalArgumentException("Quiz question is required."))
                else if (opts.size < 2 || opts.size > 4) Result.failure(IllegalArgumentException("Quizzes need 2–4 options."))
                else if (sticker.correctOptionIndex !in opts.indices) Result.failure(IllegalArgumentException("Pick a valid correct answer."))
                else Result.success(sticker.copy(prompt = sticker.prompt.trim().take(160), options = opts))
            }
            StoryStickerType.QUESTION -> {
                if (sticker.prompt.isBlank()) Result.failure(IllegalArgumentException("Question prompt is required."))
                else Result.success(sticker.copy(prompt = sticker.prompt.trim().take(160)))
            }
            StoryStickerType.EMOJI_REACTION -> {
                if (sticker.emoji.isBlank()) Result.failure(IllegalArgumentException("Choose an emoji."))
                else Result.success(sticker.copy(emoji = sticker.emoji.take(12), prompt = sticker.prompt.trim().take(80)))
            }
            StoryStickerType.MUSIC -> {
                if (sticker.trackId.isBlank() || sticker.trackStreamUrl.isBlank()) {
                    Result.failure(IllegalArgumentException("Select a valid track for the music sticker."))
                } else {
                    Result.success(sticker)
                }
            }
        }
    }

    fun computePollPercentages(optionCount: Int, counts: Map<String, Long>): List<Float> {
        if (optionCount <= 0) return emptyList()
        val raw = (0 until optionCount).map { idx -> (counts[idx.toString()] ?: 0L).coerceAtLeast(0L) }
        val total = raw.sum()
        if (total == 0L) return List(optionCount) { 0f }
        return raw.map { it.toFloat() / total.toFloat() }
    }

    /**
     * Pure Creator Insights calculator using strictly stored records.
     * Never fabricates reach, impressions, shares, or follower deltas when absent.
     */
    fun computeCreatorInsights(
        window: CreatorInsightWindow,
        ownerId: String,
        posts: List<Post>,
        reels: List<Reel>,
        stories: List<Story>,
        followerCount: Long,
        snapshots: List<InsightDailySnapshot>,
        nowMs: Long = System.currentTimeMillis()
    ): CreatorInsightsSummary {
        val startMs = if (window.days > 0) nowMs - window.days.toLong() * 86_400_000L else 0L
        fun inWindow(createdAt: Timestamp?): Boolean {
            if (window.days == 0) return true
            val ts = createdAt?.toDate()?.time ?: return false
            return ts >= startMs && ts <= nowMs
        }

        val myPosts = posts.filter { it.authorId == ownerId && inWindow(it.createdAt) }.distinctBy { it.id }
        val myReels = reels.filter { it.authorId == ownerId && inWindow(it.createdAt) }.distinctBy { it.id }
        val myStories = stories.filter { it.authorId == ownerId && inWindow(it.createdAt) }.distinctBy { it.id }

        val postLikes = myPosts.sumOf { it.likesCount.coerceAtLeast(0L) }
        val postComments = myPosts.sumOf { it.commentsCount.coerceAtLeast(0L) }
        val reelViews = myReels.sumOf { it.viewsCount.coerceAtLeast(0L) }
        val reelLikes = myReels.sumOf { it.likesCount.coerceAtLeast(0L) }
        val reelComments = myReels.sumOf { it.commentsCount.coerceAtLeast(0L) }
        val reelSaves = myReels.sumOf { it.savesCount.coerceAtLeast(0L) }
        val storyViews = myStories.sumOf { it.viewersCount.coerceAtLeast(0L) }

        val windowSnapshots = snapshots
            .filter { it.recorded && it.dateKey.isNotBlank() }
            .sortedBy { it.dateKey }
            .let { sorted -> if (window.days > 0) sorted.takeLast(window.days) else sorted }

        val followerGrowth = if (windowSnapshots.size >= 2) {
            windowSnapshots.last().followersCount - windowSnapshots.first().followersCount
        } else null

        val snapReach = windowSnapshots.takeIf { it.isNotEmpty() && it.any { s -> s.postReach > 0L } }
            ?.sumOf { it.postReach.coerceAtLeast(0L) }
        val snapImpressions = windowSnapshots.takeIf { it.isNotEmpty() && it.any { s -> s.postImpressions > 0L } }
            ?.sumOf { it.postImpressions.coerceAtLeast(0L) }
        val snapShares = windowSnapshots.takeIf { it.isNotEmpty() && it.any { s -> s.sharesCount > 0L } }
            ?.sumOf { it.sharesCount.coerceAtLeast(0L) }

        val totalEngagements = postLikes + postComments + reelLikes + reelComments + reelSaves
        val denominator = when {
            reelViews + storyViews > 0L -> reelViews + storyViews
            followerCount > 0L -> followerCount
            else -> 0L
        }
        val engagementRate = if (denominator > 0L && (myPosts.isNotEmpty() || myReels.isNotEmpty() || myStories.isNotEmpty())) {
            (totalEngagements.toDouble() / denominator.toDouble()) * 100.0
        } else null

        return CreatorInsightsSummary(
            window = window,
            postsCount = myPosts.size,
            reelsCount = myReels.size,
            storiesCount = myStories.size,
            postLikes = postLikes,
            postComments = postComments,
            reelViews = reelViews,
            reelLikes = reelLikes,
            reelComments = reelComments,
            reelSaves = reelSaves,
            storyViews = storyViews,
            followerCount = followerCount.coerceAtLeast(0L),
            followerGrowthDelta = followerGrowth,
            postReach = snapReach,
            postImpressions = snapImpressions,
            sharesCount = snapShares,
            totalEngagements = totalEngagements,
            engagementRatePercent = engagementRate,
            windowStartMs = startMs,
            windowEndMs = nowMs,
            hasSufficientSnapshotHistory = windowSnapshots.size >= 2
        )
    }

    /**
     * Splits arbitrarily large following lists into Firestore-safe `in` query chunks (<= 30).
     */
    fun chunkAuthorIds(authorIds: Collection<String>, chunkSize: Int = FIRESTORE_IN_CHUNK_SIZE): List<List<String>> {
        val safeChunk = chunkSize.coerceIn(1, FIRESTORE_IN_CHUNK_SIZE)
        return authorIds
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
            .chunked(safeChunk)
    }

    /**
     * Deterministically merges posts from multiple `whereIn` chunks, deduplicating by ID
     * and sorting newest-first with document-ID tie-breaker.
     */
    fun mergeMultiChunkPosts(pages: List<List<Post>>): List<Post> = pages
        .flatten()
        .distinctBy { it.id }
        .sortedWith(
            compareByDescending<Post> { it.createdAt?.toDate()?.time ?: 0L }
                .thenByDescending { it.id }
        )

    fun canJoinBroadcastChannel(channel: BroadcastChannel, uid: String): Boolean =
        uid.isNotBlank() && !channel.deleted && (channel.publicChannel || channel.ownerId == uid || uid in channel.moderatorUids)
}

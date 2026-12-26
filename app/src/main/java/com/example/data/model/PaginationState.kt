package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.firestore.DocumentSnapshot
import kotlin.math.ln

enum class HomeFeedMode(val label: String) {
    FOR_YOU("For You"),
    FOLLOWING("Following")
}

data class PagedResult<T>(
    val items: List<T>,
    val lastCursor: DocumentSnapshot? = null,
    val hasMore: Boolean = false
)

data class FeedPageState<T>(
    val items: List<T> = emptyList(),
    val isInitialLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val isRefreshing: Boolean = false,
    val hasMore: Boolean = true,
    val error: String? = null
)

@Keep
data class ReelSoundSummary(
    val trackId: String,
    val title: String,
    val artist: String,
    val artworkUrl: String = "",
    val streamUrl: String = "",
    val durationMs: Long = 0L,
    val originalAudio: Boolean = false,
    val sourceReelId: String = ""
)

object PaginationLogic {
    const val DEFAULT_POSTS_PAGE_SIZE = 15
    const val DEFAULT_REELS_PAGE_SIZE = 10
    const val DEFAULT_EXPLORE_PAGE_SIZE = 18
    const val DEFAULT_PROFILE_PAGE_SIZE = 18
    const val DEFAULT_STORIES_PAGE_SIZE = 20
    const val DEFAULT_NOTES_PAGE_SIZE = 20
    const val DEFAULT_PLAYLISTS_PAGE_SIZE = 20
    const val DEFAULT_COMMENTS_PAGE_SIZE = 25
    const val MAX_PINNED_POSTS = 3
    const val REEL_VIEW_MIN_PLAYBACK_MS = 2000L
    const val MAX_CREATOR_CATEGORY_LENGTH = 40

    private val FORWARDABLE_TYPES = setOf(
        "TEXT", "IMAGE", "VIDEO", "TRACK", "PLAYLIST", "POST", "REEL"
    )

    val CREATOR_CATEGORIES = listOf(
        "",
        "Artist",
        "Music Producer",
        "DJ",
        "Vocalist",
        "Creator",
        "Curator",
        "Podcaster",
        "Photographer",
        "Videographer"
    )

    fun <T> mergeUniquePage(
        existing: List<T>,
        incoming: List<T>,
        replaceExisting: Boolean = false,
        keySelector: (T) -> String
    ): List<T> {
        val seed = if (replaceExisting) emptyList() else existing
        val seen = LinkedHashMap<String, T>(seed.size + incoming.size)
        seed.forEach { item ->
            val k = keySelector(item)
            if (k.isNotBlank()) seen[k] = item
        }
        incoming.forEach { item ->
            val k = keySelector(item)
            if (k.isNotBlank() && !seen.containsKey(k)) {
                seen[k] = item
            }
        }
        return seen.values.toList()
    }

    /**
     * Deterministic, explainable "For You" ranking using real signals only:
     * - Recency decay (fresh content ranks higher)
     * - Engagement (likes & comments with logarithmic dampening)
     * - Relationship signal (small boost for followed creators)
     * - Music taste signal (boost when attached track matches user's liked tracks)
     *
     * Strictly excludes blocked authors and inaccessible private posts.
     */
    fun rankForYouPosts(
        posts: List<Post>,
        currentUid: String,
        followingIds: Set<String>,
        blockedUids: Set<String>,
        likedTrackIds: Set<String>,
        nowMs: Long = System.currentTimeMillis()
    ): List<Post> {
        val eligible = posts.filter { post ->
            if (post.authorId in blockedUids) return@filter false
            if (post.authorPrivate && post.authorId != currentUid && post.authorId !in followingIds) {
                return@filter false
            }
            true
        }
        return eligible.distinctBy { it.id }.sortedWith(
            compareByDescending<Post> { scoreForYouPost(it, followingIds, likedTrackIds, nowMs) }
                .thenByDescending { it.createdAt?.toDate()?.time ?: 0L }
                .thenByDescending { it.id }
        )
    }

    fun scoreForYouPost(
        post: Post,
        followingIds: Set<String>,
        likedTrackIds: Set<String>,
        nowMs: Long = System.currentTimeMillis()
    ): Double {
        val createdMs = post.createdAt?.toDate()?.time ?: 0L
        val ageHours = ((nowMs - createdMs).coerceAtLeast(0L)) / 3_600_000.0
        val recencyScore = 100.0 / (1.0 + ageHours / 18.0)
        val engagementRaw = post.likesCount.coerceAtLeast(0L) * 1.5 +
            post.commentsCount.coerceAtLeast(0L) * 2.5
        val engagementScore = ln(1.0 + engagementRaw) * 12.0
        val followBoost = if (post.authorId in followingIds) 8.0 else 0.0
        val tasteBoost = if (post.attachedTrackId.isNotBlank() && post.attachedTrackId in likedTrackIds) {
            14.0
        } else {
            0.0
        }
        return recencyScore + engagementScore + followBoost + tasteBoost
    }

    fun filterFollowingPosts(
        posts: List<Post>,
        currentUid: String,
        followingIds: Set<String>,
        blockedUids: Set<String>
    ): List<Post> = posts
        .filter { post ->
            post.authorId !in blockedUids &&
                (post.authorId == currentUid || post.authorId in followingIds)
        }
        .distinctBy { it.id }
        .sortedWith(
            compareByDescending<Post> { it.createdAt?.toDate()?.time ?: 0L }
                .thenByDescending { it.id }
        )

    fun orderPinnedFirst(posts: List<Post>, pinnedPostIds: List<String>): List<Post> {
        if (pinnedPostIds.isEmpty()) return posts
        val rank = pinnedPostIds.take(MAX_PINNED_POSTS).withIndex().associate { (idx, id) -> id to idx }
        return posts.sortedWith(
            compareBy<Post> { rank[it.id] ?: Int.MAX_VALUE }
                .thenByDescending { it.createdAt?.toDate()?.time ?: 0L }
        )
    }

    fun computeUpdatedPinnedIds(
        currentPinnedIds: List<String>,
        post: Post,
        currentUid: String,
        maxPins: Int = MAX_PINNED_POSTS
    ): Result<List<String>> {
        if (currentUid.isBlank() || post.authorId != currentUid) {
            return Result.failure(IllegalAccessException("You can only pin your own posts."))
        }
        val clean = currentPinnedIds.filter { it.isNotBlank() }.distinct()
        return if (post.id in clean) {
            Result.success(clean.filterNot { it == post.id })
        } else {
            if (clean.size >= maxPins) {
                Result.failure(IllegalStateException("You can pin up to $maxPins posts. Unpin one first."))
            } else {
                Result.success(listOf(post.id) + clean)
            }
        }
    }

    fun shouldRecordReelView(
        reelId: String,
        elapsedPlaybackMs: Long,
        alreadyRecordedIds: Set<String>,
        thresholdMs: Long = REEL_VIEW_MIN_PLAYBACK_MS
    ): Boolean = reelId.isNotBlank() &&
        elapsedPlaybackMs >= thresholdMs &&
        reelId !in alreadyRecordedIds

    fun isForwardableMessage(message: ChatMessage): Boolean {
        if (message.deleted) return false
        if (message.messageType !in FORWARDABLE_TYPES) return false
        return when (message.messageType) {
            "TEXT" -> message.text.isNotBlank()
            "IMAGE", "VIDEO" -> message.mediaUrl.isNotBlank() || message.text.isNotBlank()
            "TRACK" -> message.sharedTrackId.isNotBlank()
            "PLAYLIST" -> message.sharedPlaylistId.isNotBlank()
            "POST", "REEL" -> message.sharedPostId.isNotBlank()
            else -> false
        }
    }

    fun canForwardToConversation(
        currentUid: String,
        targetConversation: Conversation
    ): Boolean {
        if (currentUid.isBlank()) return false
        if (currentUid !in targetConversation.memberUids) return false
        if (targetConversation.requestStatus == "DECLINED") return false
        return true
    }

    fun buildReelSoundSummary(reel: Reel): ReelSoundSummary? {
        if (reel.attachedTrackId.isNotBlank()) {
            return ReelSoundSummary(
                trackId = reel.attachedTrackId,
                title = reel.attachedTrackTitle.ifBlank { reel.audioLabel.ifBlank { "Attached Track" } },
                artist = reel.attachedTrackArtist.ifBlank { reel.authorName.ifBlank { "Unknown Artist" } },
                artworkUrl = reel.attachedTrackArtUrl,
                streamUrl = reel.attachedTrackStreamUrl,
                durationMs = reel.attachedTrackDurationMs,
                originalAudio = false,
                sourceReelId = reel.id
            )
        }
        if (reel.originalAudio || reel.audioLabel.isNotBlank()) {
            return ReelSoundSummary(
                trackId = "",
                title = reel.audioLabel.ifBlank { "Original audio" },
                artist = reel.authorName.ifBlank { reel.authorUsername.ifBlank { "Creator" } },
                artworkUrl = reel.authorAvatarUrl,
                originalAudio = true,
                sourceReelId = reel.id
            )
        }
        return null
    }

    fun groupCommentsByThread(comments: List<Comment>): List<Pair<Comment, List<Comment>>> {
        val idSet = comments.map { it.id }.toSet()
        val topLevel = comments.filter { it.parentCommentId.isBlank() || it.parentCommentId !in idSet }
        val repliesByParent = comments
            .filter { it.parentCommentId.isNotBlank() && it.parentCommentId in idSet }
            .groupBy { it.parentCommentId }
        return topLevel.map { parent ->
            parent to (repliesByParent[parent.id].orEmpty().sortedBy { it.createdAt?.toDate()?.time ?: 0L })
        }
    }
}

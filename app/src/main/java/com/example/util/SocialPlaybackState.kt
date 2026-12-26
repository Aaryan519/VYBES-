package com.example.util

import com.example.data.model.NotificationItem
import com.example.data.model.Story

/**
 * Pure state machine enforcing single-active-video playback in scrollable feeds
 * so at most one ExoPlayer instance is active at any time.
 */
data class SingleActiveVideoState(
    val activePostId: String? = null,
    val isPlaying: Boolean = false,
    val isMuted: Boolean = true,
    val isBuffering: Boolean = false,
    val errorMessage: String? = null
) {
    fun activate(postId: String): SingleActiveVideoState {
        return if (activePostId == postId) {
            copy(isPlaying = !isPlaying, errorMessage = null)
        } else {
            SingleActiveVideoState(
                activePostId = postId,
                isPlaying = true,
                isMuted = isMuted,
                isBuffering = true,
                errorMessage = null
            )
        }
    }

    fun pause(): SingleActiveVideoState = copy(isPlaying = false, isBuffering = false)

    fun resume(): SingleActiveVideoState =
        if (activePostId != null) copy(isPlaying = true, errorMessage = null) else this

    fun toggleMute(): SingleActiveVideoState = copy(isMuted = !isMuted)

    fun onBuffering(buffering: Boolean): SingleActiveVideoState =
        copy(isBuffering = buffering)

    fun onError(message: String): SingleActiveVideoState =
        copy(isPlaying = false, isBuffering = false, errorMessage = message)

    fun releaseIfNotVisible(visiblePostIds: Set<String>): SingleActiveVideoState =
        if (activePostId != null && activePostId !in visiblePostIds) {
            SingleActiveVideoState(isMuted = isMuted)
        } else {
            this
        }

    fun release(): SingleActiveVideoState = SingleActiveVideoState(isMuted = isMuted)
}

/**
 * Pure state machine enforcing single-active voice note playback inside a DM thread.
 */
data class SingleActiveVoiceNoteState(
    val activeMessageId: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val errorMessage: String? = null
) {
    val progress: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    fun toggle(messageId: String, knownDurationMs: Long = 0L): SingleActiveVoiceNoteState {
        return if (activeMessageId == messageId && errorMessage == null) {
            copy(isPlaying = !isPlaying)
        } else {
            SingleActiveVoiceNoteState(
                activeMessageId = messageId,
                isPlaying = true,
                isBuffering = true,
                positionMs = 0L,
                durationMs = knownDurationMs.coerceAtLeast(0L),
                errorMessage = null
            )
        }
    }

    fun onProgress(posMs: Long, durMs: Long): SingleActiveVoiceNoteState {
        val safeDur = if (durMs > 0L) durMs else durationMs
        return copy(
            positionMs = posMs.coerceIn(0L, safeDur.coerceAtLeast(posMs)),
            durationMs = safeDur
        )
    }

    fun onCompleted(): SingleActiveVoiceNoteState =
        copy(isPlaying = false, isBuffering = false, positionMs = 0L)

    fun onError(message: String): SingleActiveVoiceNoteState =
        copy(isPlaying = false, isBuffering = false, errorMessage = message)

    fun stop(): SingleActiveVoiceNoteState = SingleActiveVoiceNoteState()
}

data class StoryAuthorGroup(
    val authorId: String,
    val authorName: String,
    val authorAvatarUrl: String,
    val stories: List<Story>
)

/**
 * Multi-author, multi-story navigation helper for StoryViewerScreen.
 * Filters out expired stories for non-owners while letting owners inspect their own stories.
 */
data class StoryViewerDeck(
    val groups: List<StoryAuthorGroup>,
    val authorIndex: Int = 0,
    val storyIndex: Int = 0
) {
    val currentGroup: StoryAuthorGroup?
        get() = groups.getOrNull(authorIndex)

    val currentStory: Story?
        get() = currentGroup?.stories?.getOrNull(storyIndex)

    val totalStoriesInCurrentGroup: Int
        get() = currentGroup?.stories?.size ?: 0

    val isLastStoryOverall: Boolean
        get() = groups.isEmpty() ||
            (authorIndex >= groups.lastIndex && storyIndex >= (currentGroup?.stories?.lastIndex ?: 0))

    /**
     * Advances to the next story within the current author, or to the next author's first story.
     * Returns null when advancing past the very last story (signaling viewer dismissal).
     */
    fun next(): StoryViewerDeck? {
        val group = currentGroup ?: return null
        return when {
            storyIndex < group.stories.lastIndex -> copy(storyIndex = storyIndex + 1)
            authorIndex < groups.lastIndex -> copy(authorIndex = authorIndex + 1, storyIndex = 0)
            else -> null
        }
    }

    /**
     * Steps back to the previous story within the current author, or to the previous author's last story.
     * Stays at (0, 0) if already at the first story.
     */
    fun previous(): StoryViewerDeck {
        return when {
            storyIndex > 0 -> copy(storyIndex = storyIndex - 1)
            authorIndex > 0 -> {
                val prevGroup = groups[authorIndex - 1]
                copy(authorIndex = authorIndex - 1, storyIndex = prevGroup.stories.lastIndex.coerceAtLeast(0))
            }
            else -> this
        }
    }

    fun goToAuthor(targetIndex: Int): StoryViewerDeck {
        if (groups.isEmpty()) return this
        val clamped = targetIndex.coerceIn(0, groups.lastIndex)
        return copy(authorIndex = clamped, storyIndex = 0)
    }

    companion object {
        fun build(
            stories: List<Story>,
            initialStoryId: String,
            currentUid: String,
            nowMs: Long = System.currentTimeMillis()
        ): StoryViewerDeck {
            val valid = stories.filter { it.authorId == currentUid || it.expiresAtMs > nowMs }
            val grouped = valid
                .groupBy { it.authorId }
                .map { (authorId, list) ->
                    val ordered = list.sortedBy { it.createdAt?.toDate()?.time ?: Long.MAX_VALUE }
                    val first = ordered.first()
                    StoryAuthorGroup(
                        authorId = authorId,
                        authorName = first.authorName,
                        authorAvatarUrl = first.authorAvatarUrl,
                        stories = ordered
                    )
                }
            if (grouped.isEmpty()) return StoryViewerDeck(emptyList())

            var startAuthor = 0
            var startStory = 0
            grouped.forEachIndexed { aIdx, group ->
                val sIdx = group.stories.indexOfFirst { it.id == initialStoryId }
                if (sIdx >= 0) {
                    startAuthor = aIdx
                    startStory = sIdx
                }
            }
            return StoryViewerDeck(grouped, startAuthor, startStory)
        }
    }
}

/**
 * Strongly typed navigation destination resolved from a NotificationItem.
 */
sealed class NotificationDestination {
    data class PostDetail(val postId: String) : NotificationDestination()
    data class ReelDetail(val reelId: String) : NotificationDestination()
    data class StoryDetail(val storyId: String) : NotificationDestination()
    data class UserProfile(val userId: String) : NotificationDestination()
    data object FollowRequests : NotificationDestination()
    data class ConversationThread(val conversationId: String) : NotificationDestination()
    data class PlaylistDetail(val playlistId: String) : NotificationDestination()
    data class Unavailable(val reason: String) : NotificationDestination()
}

fun resolveNotificationDestination(
    item: NotificationItem,
    availablePostIds: Set<String> = emptySet(),
    availableReelIds: Set<String> = emptySet(),
    activeStoryIds: Set<String> = emptySet(),
    availableProfileIds: Set<String> = emptySet(),
    availableConversationIds: Set<String> = emptySet()
): NotificationDestination {
    val ref = item.refId.trim()
    val msgLower = item.message.lowercase()
    val looksLikeReel = item.type == "REEL" || msgLower.contains(" reel")
    return when (item.type) {
        "REEL" -> {
            if (ref.isNotBlank() && (availableReelIds.isEmpty() || ref in availableReelIds)) {
                NotificationDestination.ReelDetail(ref)
            } else {
                NotificationDestination.Unavailable("This Reel is no longer available.")
            }
        }
        "LIKE", "COMMENT", "MENTION" -> {
            when {
                ref.isBlank() -> NotificationDestination.Unavailable("The linked content is no longer available.")
                looksLikeReel || ref in availableReelIds -> {
                    if (ref in availableReelIds) NotificationDestination.ReelDetail(ref)
                    else NotificationDestination.Unavailable("This Reel was deleted or is unavailable.")
                }
                ref in availablePostIds -> NotificationDestination.PostDetail(ref)
                availablePostIds.isEmpty() && availableReelIds.isEmpty() -> {
                    if (looksLikeReel) NotificationDestination.ReelDetail(ref)
                    else NotificationDestination.PostDetail(ref)
                }
                else -> NotificationDestination.Unavailable("This post was deleted or is no longer accessible.")
            }
        }
        "STORY" -> {
            if (ref.isNotBlank() && ref in activeStoryIds) {
                NotificationDestination.StoryDetail(ref)
            } else {
                NotificationDestination.Unavailable("This story has expired or is no longer available.")
            }
        }
        "FOLLOW" -> {
            val uid = item.senderId.ifBlank { ref }
            if (uid.isNotBlank() && (availableProfileIds.isEmpty() || uid in availableProfileIds)) {
                NotificationDestination.UserProfile(uid)
            } else {
                NotificationDestination.Unavailable("This profile is no longer available.")
            }
        }
        "REQUEST" -> NotificationDestination.FollowRequests
        "MESSAGE" -> {
            if (ref.isNotBlank() && (availableConversationIds.isEmpty() || ref in availableConversationIds)) {
                NotificationDestination.ConversationThread(ref)
            } else if (ref.isBlank()) {
                NotificationDestination.ConversationThread("")
            } else {
                NotificationDestination.Unavailable("This conversation is no longer available.")
            }
        }
        "PLAYLIST" -> {
            if (ref.isNotBlank()) NotificationDestination.PlaylistDetail(ref)
            else NotificationDestination.Unavailable("This playlist is no longer available.")
        }
        else -> {
            if (item.senderId.isNotBlank()) NotificationDestination.UserProfile(item.senderId)
            else NotificationDestination.Unavailable("This notification has no destination.")
        }
    }
}

/**
 * Privacy- and deduplication-aware helpers for Reel engagement notifications.
 */
object ReelNotificationPolicy {
    fun shouldNotify(
        actorUid: String,
        reelOwnerUid: String,
        blockedUids: Set<String> = emptySet()
    ): Boolean {
        if (actorUid.isBlank() || reelOwnerUid.isBlank()) return false
        if (actorUid == reelOwnerUid) return false
        if (reelOwnerUid in blockedUids || actorUid in blockedUids) return false
        return true
    }

    /**
     * Deterministic Firestore document ID for a Reel like notification so
     * repeated like/unlike toggles cannot create duplicate notifications.
     */
    fun likeNotificationId(reelId: String, actorUid: String): String {
        val raw = "reel_like_${MediaUtils.sanitizeFirestoreId(reelId)}_${MediaUtils.sanitizeFirestoreId(actorUid)}"
        return raw.take(120)
    }

    fun likeMessage(senderName: String): String {
        val safeName = senderName.trim().ifBlank { "Someone" }.take(60)
        return "$safeName liked your Reel"
    }

    fun commentMessage(senderName: String, isPrivateReel: Boolean, commentPreview: String): String {
        val safeName = senderName.trim().ifBlank { "Someone" }.take(60)
        return if (isPrivateReel) {
            "$safeName commented on your Reel"
        } else {
            val preview = commentPreview.trim().take(80)
            if (preview.isBlank()) "$safeName commented on your Reel"
            else "$safeName commented on your Reel: $preview"
        }
    }
}

/**
 * Toggles a user ID inside a private safety list (e.g. restrictedUids, mutedUids, blockedUids).
 * Never adds self or blank IDs.
 */
fun toggleSafetyUidList(currentList: List<String>, targetUid: String, currentUid: String): List<String> {
    val distinct = currentList.filter { it.isNotBlank() }.distinct()
    if (targetUid.isBlank() || targetUid == currentUid) return distinct
    return if (targetUid in distinct) distinct - targetUid else distinct + targetUid
}

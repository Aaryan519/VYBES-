package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserPrivate(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val dateOfBirth: String = "",
    val age: Int = 0,
    val profileCompleted: Boolean = false,
    val accountDeactivated: Boolean = false,
    val privateAccount: Boolean = false,
    val showMusicActivity: Boolean = true,
    val showActivityStatus: Boolean = true,
    val storyPrivacy: String = "EVERYONE", // EVERYONE | FOLLOWERS | CLOSE_FRIENDS
    val messagePermission: String = "EVERYONE", // EVERYONE | FOLLOWERS | NO_ONE
    val commentPermission: String = "EVERYONE", // EVERYONE | FOLLOWERS | NO_ONE
    val mentionPermission: String = "EVERYONE", // EVERYONE | FOLLOWERS | NO_ONE
    val tagPermission: String = "EVERYONE", // EVERYONE | FOLLOWERS | NO_ONE
    val hiddenWords: List<String> = emptyList(),
    val blockedUids: List<String> = emptyList(),
    val restrictedUids: List<String> = emptyList(),
    val mutedUids: List<String> = emptyList(),
    val closeFriendUids: List<String> = emptyList(),
    val twoFactorEnabled: Boolean = false,
    val notifyLikes: Boolean = true,
    val notifyComments: Boolean = true,
    val notifyMessages: Boolean = true,
    val notifyFollows: Boolean = true,
    val notifyMentions: Boolean = true,
    val notifyStories: Boolean = true,
    val notifyReels: Boolean = true,
    val notifyRequests: Boolean = true,
    val language: String = "English",
    val reduceMotion: Boolean = false,
    val highContrast: Boolean = false,
    val dataSaver: Boolean = false,
    val autoplayVideos: Boolean = true,
    val dailyScreenTimeGoalMin: Int = 60,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PublicProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val username: String = "",
    val bio: String = "",
    val website: String = "",
    val avatarUrl: String = "",
    val privateAccount: Boolean = false,
    val suspended: Boolean = false,
    val onlineStatus: Boolean = false,
    val lastSeenMs: Long = 0L,
    val followersCount: Long = 0L,
    val followingCount: Long = 0L,
    val postsCount: Long = 0L,
    val showMusicActivity: Boolean = true,
    val nowPlayingTrackId: String = "",
    val nowPlayingTitle: String = "",
    val nowPlayingArtist: String = "",
    val nowPlayingArtUrl: String = "",
    val nowPlayingStreamUrl: String = "",
    val pinnedPostIds: List<String> = emptyList(),
    val creatorCategory: String = "",
    val verified: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Post(
    @DocumentId val id: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val authorUsername: String = "",
    val authorAvatarUrl: String = "",
    val authorPrivate: Boolean = false,
    val mediaUrl: String = "",
    val mediaUrls: List<String> = emptyList(),
    val mediaType: String = "PHOTO",
    val caption: String = "",
    val hashtags: List<String> = emptyList(),
    val mentions: List<String> = emptyList(),
    val taggedUsernames: List<String> = emptyList(),
    val edited: Boolean = false,
    val attachedTrackId: String = "",
    val attachedTrackTitle: String = "",
    val attachedTrackArtist: String = "",
    val attachedTrackArtUrl: String = "",
    val attachedTrackStreamUrl: String = "",
    val attachedTrackDurationMs: Long = 0L,
    val likesCount: Long = 0L,
    val commentsCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun allMediaUrls(): List<String> {
        val list = mediaUrls.filter { it.isNotBlank() }
        return if (list.isNotEmpty()) list else listOfNotNull(mediaUrl.takeIf { it.isNotBlank() })
    }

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
data class Reel(
    @DocumentId val id: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val authorUsername: String = "",
    val authorAvatarUrl: String = "",
    val authorPrivate: Boolean = false,
    val mediaUrl: String = "",
    val mediaUrls: List<String> = emptyList(),
    val mediaType: String = "PHOTO",
    val caption: String = "",
    val hashtags: List<String> = emptyList(),
    val mentions: List<String> = emptyList(),
    val taggedUsernames: List<String> = emptyList(),
    val originalAudio: Boolean = false,
    val audioLabel: String = "",
    val edited: Boolean = false,
    val attachedTrackId: String = "",
    val attachedTrackTitle: String = "",
    val attachedTrackArtist: String = "",
    val attachedTrackArtUrl: String = "",
    val attachedTrackStreamUrl: String = "",
    val attachedTrackDurationMs: Long = 0L,
    val likesCount: Long = 0L,
    val commentsCount: Long = 0L,
    val savesCount: Long = 0L,
    val viewsCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toAttachedTrackOrNull(): VybesTrack? {
        if (attachedTrackId.isBlank() || attachedTrackStreamUrl.isBlank()) return null
        return VybesTrack(
            trackId = attachedTrackId,
            title = attachedTrackTitle.ifBlank { "Reel Sound" },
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
data class Story(
    @DocumentId val id: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val authorAvatarUrl: String = "",
    val authorPrivate: Boolean = false,
    val mediaUrl: String = "",
    val mediaType: String = "PHOTO", // PHOTO | VIDEO
    val audience: String = "PUBLIC", // PUBLIC | EVERYONE | FOLLOWERS | CLOSE_FRIENDS
    val closeFriendUids: List<String> = emptyList(),
    val caption: String = "",
    val attachedTrackId: String = "",
    val attachedTrackTitle: String = "",
    val attachedTrackArtist: String = "",
    val attachedTrackArtUrl: String = "",
    val attachedTrackStreamUrl: String = "",
    val attachedTrackDurationMs: Long = 0L,
    val viewersCount: Long = 0L,
    val expiresAtMs: Long = 0L,
    val archived: Boolean = false,
    val restoredAtMs: Long = 0L,
    val stickerConfigs: List<Map<String, Any?>> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean = expiresAtMs in 1..nowMs

    fun parsedStickers(): List<StorySticker> = stickerConfigs.mapNotNull { StorySticker.fromMap(it) }

    fun toAttachedTrackOrNull(): VybesTrack? {
        if (attachedTrackId.isBlank() || attachedTrackStreamUrl.isBlank()) return null
        return VybesTrack(
            trackId = attachedTrackId,
            title = attachedTrackTitle.ifBlank { "Story Track" },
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
data class StoryViewer(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val username: String = "",
    val avatarUrl: String = "",
    @ServerTimestamp val viewedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class StoryReaction(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val emoji: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class StoryHighlight(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val ownerPrivate: Boolean = false,
    val title: String = "",
    val coverUrl: String = "",
    val storyMediaUrls: List<String> = emptyList(),
    val storyCaptions: List<String> = emptyList(),
    val storyIds: List<String> = emptyList(),
    val sortOrder: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Comment(
    @DocumentId val id: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val authorUsername: String = "",
    val authorAvatarUrl: String = "",
    val text: String = "",
    val hidden: Boolean = false,
    val parentCommentId: String = "",
    val replyToAuthorName: String = "",
    val likesCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SavedTrack(
    @DocumentId val id: String = "",
    val trackId: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val genre: String = "",
    val artworkUrl: String = "",
    val streamUrl: String = "",
    val durationMs: Long = 0L,
    val provider: String = "AUDIUS",
    val localUri: String = "",
    val downloadable: Boolean = false,
    val fullTrackAvailable: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toVybesTrack(): VybesTrack = VybesTrack(
        trackId = trackId.ifBlank { id },
        title = title,
        artist = artist,
        album = album,
        genre = genre,
        artworkUrl = artworkUrl,
        streamUrl = localUri.ifBlank { streamUrl },
        remoteStreamUrl = streamUrl,
        durationMs = durationMs,
        provider = provider,
        downloadable = downloadable,
        fullTrackAvailable = fullTrackAvailable,
        localUri = localUri
    )
}

@Keep
@IgnoreExtraProperties
data class Playlist(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val ownerName: String = "",
    val title: String = "",
    val description: String = "",
    val coverArtUrl: String = "",
    val collaborative: Boolean = false,
    val publicVisible: Boolean = true,
    val collaboratorUids: List<String> = emptyList(),
    val tracks: List<Map<String, Any?>> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun parsedTracks(): List<VybesTrack> = tracks.mapNotNull { map ->
        val tid = map["trackId"] as? String ?: return@mapNotNull null
        val url = map["streamUrl"] as? String ?: return@mapNotNull null
        VybesTrack(
            trackId = tid,
            title = map["title"] as? String ?: "Untitled",
            artist = map["artist"] as? String ?: "Unknown Artist",
            artworkUrl = map["artworkUrl"] as? String ?: "",
            streamUrl = url,
            durationMs = (map["durationMs"] as? Number)?.toLong() ?: 0L,
            genre = map["genre"] as? String ?: "",
            provider = map["provider"] as? String ?: "AUDIUS",
            fullTrackAvailable = (map["fullTrackAvailable"] as? Boolean) ?: true
        )
    }
}

@Keep
@IgnoreExtraProperties
data class SavedPost(
    @DocumentId val id: String = "",
    val postId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SavedReel(
    @DocumentId val id: String = "",
    val reelId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FollowEdge(
    @DocumentId val id: String = "",
    val followerId: String = "",
    val targetId: String = "",
    val targetPrivate: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FollowRequest(
    @DocumentId val id: String = "",
    val requesterId: String = "",
    val targetId: String = "",
    val requesterName: String = "",
    val requesterUsername: String = "",
    val requesterAvatarUrl: String = "",
    val status: String = "PENDING", // PENDING | ACCEPTED | DECLINED
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Conversation(
    @DocumentId val id: String = "",
    val memberUids: List<String> = emptyList(),
    val adminUids: List<String> = emptyList(),
    val memberNames: Map<String, String> = emptyMap(),
    val memberAvatars: Map<String, String> = emptyMap(),
    val groupChat: Boolean = false,
    val groupName: String = "",
    val lastMessage: String = "",
    val lastMessageSenderId: String = "",
    val isRequest: Boolean = false,
    val requestStatus: String = "ACCEPTED", // ACCEPTED | PENDING | DECLINED
    val requestRecipientIds: List<String> = emptyList(),
    val typingUids: List<String> = emptyList(),
    val lastReadBy: Map<String, Long> = emptyMap(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun displayTitle(currentUid: String): String {
        if (groupChat && groupName.isNotBlank()) return groupName
        val otherUid = memberUids.firstOrNull { it != currentUid }
        return if (otherUid != null) memberNames[otherUid].orEmpty().ifBlank { "VYBES User" }
        else "VYBES Chat"
    }

    fun displayAvatar(currentUid: String): String {
        if (groupChat) return ""
        val otherUid = memberUids.firstOrNull { it != currentUid }
        return if (otherUid != null) memberAvatars[otherUid].orEmpty() else ""
    }

    fun isPendingRequestFor(uid: String): Boolean =
        isRequest && requestStatus == "PENDING" && uid in requestRecipientIds
}

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val memberUids: List<String> = emptyList(),
    val senderId: String = "",
    val senderName: String = "",
    val text: String = "",
    val messageType: String = "TEXT", // TEXT | TRACK | PLAYLIST | POST | REEL | IMAGE | VIDEO | VOICE | STORY_REPLY
    val mediaUrl: String = "",
    val mediaType: String = "",
    val voiceDurationMs: Long = 0L,
    val replyToMessageId: String = "",
    val replyToText: String = "",
    val replyToSender: String = "",
    val reactions: Map<String, String> = emptyMap(),
    val deleted: Boolean = false,
    val sharedTrackId: String = "",
    val sharedTrackTitle: String = "",
    val sharedTrackArtist: String = "",
    val sharedTrackArtUrl: String = "",
    val sharedTrackStreamUrl: String = "",
    val sharedTrackDurationMs: Long = 0L,
    val sharedPlaylistId: String = "",
    val sharedPlaylistTitle: String = "",
    val sharedPostId: String = "",
    val forwarded: Boolean = false,
    val forwardedFromName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    fun toSharedTrackOrNull(): VybesTrack? {
        if (sharedTrackId.isBlank() || sharedTrackStreamUrl.isBlank()) return null
        return VybesTrack(
            trackId = sharedTrackId,
            title = sharedTrackTitle.ifBlank { "Shared Track" },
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
data class NotificationItem(
    @DocumentId val id: String = "",
    val targetUserId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val senderAvatarUrl: String = "",
    val type: String = "LIKE", // LIKE | COMMENT | FOLLOW | MESSAGE | PLAYLIST | MENTION | STORY | REEL | REQUEST
    val message: String = "",
    val refId: String = "",
    val readFlag: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ReportItem(
    @DocumentId val id: String = "",
    val reporterId: String = "",
    val targetType: String = "POST", // POST | REEL | USER | COMMENT | MESSAGE | STORY
    val targetId: String = "",
    val reason: String = "",
    val details: String = "",
    val status: String = "OPEN",
    val resolutionNote: String = "",
    val reviewedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SupportTicket(
    @DocumentId val id: String = "",
    val userId: String = "",
    val category: String = "GENERAL",
    val subject: String = "",
    val description: String = "",
    val status: String = "OPEN",
    val resolutionNote: String = "",
    val reviewedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class LoginSession(
    @DocumentId val id: String = "",
    val userId: String = "",
    val deviceModel: String = "",
    val osVersion: String = "",
    val appVersion: String = "",
    val provider: String = "",
    @ServerTimestamp val lastActiveAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SearchHistoryItem(
    @DocumentId val id: String = "",
    val query: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class NoteItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val authorName: String = "",
    val authorUsername: String = "",
    val authorAvatarUrl: String = "",
    val authorPrivate: Boolean = false,
    val text: String = "",
    val emoji: String = "",
    val audience: String = "FOLLOWERS", // PUBLIC | FOLLOWERS | CLOSE_FRIENDS
    val closeFriendUids: List<String> = emptyList(),
    val attachedTrackId: String = "",
    val attachedTrackTitle: String = "",
    val attachedTrackArtist: String = "",
    val attachedTrackArtUrl: String = "",
    val attachedTrackStreamUrl: String = "",
    val attachedTrackDurationMs: Long = 0L,
    val likedByUids: List<String> = emptyList(),
    val expiresAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun isActive(nowMs: Long = System.currentTimeMillis()): Boolean =
        expiresAtMs > nowMs && (text.isNotBlank() || emoji.isNotBlank() || attachedTrackId.isNotBlank())

    fun toAttachedTrackOrNull(): VybesTrack? {
        if (attachedTrackId.isBlank() || attachedTrackStreamUrl.isBlank()) return null
        return VybesTrack(
            trackId = attachedTrackId,
            title = attachedTrackTitle.ifBlank { "Note Track" },
            artist = attachedTrackArtist.ifBlank { "Artist" },
            artworkUrl = attachedTrackArtUrl,
            streamUrl = attachedTrackStreamUrl,
            durationMs = attachedTrackDurationMs,
            provider = "AUDIUS",
            fullTrackAvailable = true
        )
    }
}


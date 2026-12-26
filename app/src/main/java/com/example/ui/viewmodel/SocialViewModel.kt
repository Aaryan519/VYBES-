package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firebase.NotesRepository
import com.example.data.firebase.VybesBackendError
import com.example.data.firebase.VybesFunctionsContract.RefreshMusicRecommendationsResponse
import com.example.data.firebase.VybesFunctionsRepository
import com.example.data.firebase.VybesPaginationRepository
import com.example.data.firebase.VybesPhase24Repository
import com.example.data.firebase.VybesRepository
import com.example.data.firebase.VybesSocialExtrasRepository
import com.example.data.model.BroadcastChannel
import com.example.data.model.ChannelMembershipIndex
import com.example.data.model.ChatMessage
import com.example.data.model.Comment
import com.example.data.model.Conversation
import com.example.data.model.FollowRequest
import com.example.data.model.HomeFeedMode
import com.example.data.model.LoginSession
import com.example.data.model.NoteItem
import com.example.data.model.NotificationItem
import com.example.data.model.PaginationLogic
import com.example.data.model.Playlist
import com.example.data.model.Post
import com.example.data.model.PostDraft
import com.example.data.model.PublicProfile
import com.example.data.model.Reel
import com.example.data.model.SavedTrack
import com.example.data.model.ScheduledPost
import com.example.data.model.SearchHistoryItem
import com.example.data.model.Story
import com.example.data.model.StoryHighlight
import com.example.data.model.UiState
import com.example.data.model.UserPrivate
import com.example.data.model.VybesTrack
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class MusicTasteErrorKind {
    BACKEND_UNAVAILABLE,
    PERMISSION_DENIED,
    NETWORK_FAILURE,
    UNAUTHENTICATED,
    GENERIC
}

sealed interface MusicTasteUiState {
    data object Idle : MusicTasteUiState
    data object Loading : MusicTasteUiState
    data class Success(val summary: RefreshMusicRecommendationsResponse) : MusicTasteUiState
    data object PrivacyPaused : MusicTasteUiState
    data class Error(val kind: MusicTasteErrorKind, val message: String) : MusicTasteUiState
}

/**
 * Pure, unit-testable classifier mapping callable failures to clear Music UI states.
 * Never swallows errors or turns failures into synthetic success states.
 */
fun classifyMusicTasteError(error: Throwable): Pair<MusicTasteErrorKind, String> = when (error) {
    is VybesBackendError.NotConfigured ->
        MusicTasteErrorKind.BACKEND_UNAVAILABLE to
            "Cloud recommendations aren't configured yet. Your local music playback still works normally."
    is VybesBackendError.FunctionNotFound ->
        MusicTasteErrorKind.BACKEND_UNAVAILABLE to
            "The recommendation service isn't available right now. Please try again later."
    is VybesBackendError.PermissionDenied ->
        MusicTasteErrorKind.PERMISSION_DENIED to
            "You don't have permission to refresh recommendations for this account."
    is VybesBackendError.Unauthenticated ->
        MusicTasteErrorKind.UNAUTHENTICATED to
            "Please sign in again to refresh your music taste profile."
    is VybesBackendError.NetworkError, is VybesBackendError.Timeout ->
        MusicTasteErrorKind.NETWORK_FAILURE to
            "Network issue while reaching the recommendation service. Check your connection and retry."
    else ->
        MusicTasteErrorKind.GENERIC to
            (error.localizedMessage?.takeIf { it.isNotBlank() }
                ?: "Couldn't refresh music recommendations. Please try again.")
}

class SocialViewModel(
    val repository: VybesRepository,
    val currentUserId: String,
    val functionsRepo: VybesFunctionsRepository? = null
) : ViewModel() {

    val extras: VybesSocialExtrasRepository = VybesSocialExtrasRepository(repository.firestoreInstance())
    val notesRepo: NotesRepository = NotesRepository(repository.firestoreInstance(), repository)
    val paginationRepo: VybesPaginationRepository = VybesPaginationRepository(repository.firestoreInstance())
    val phase24: VybesPhase24Repository = VybesPhase24Repository(repository.firestoreInstance())

    val pagination: FeedPaginationController by lazy {
        FeedPaginationController(
            paginationRepo = paginationRepo,
            scope = viewModelScope,
            currentUid = currentUserId,
            followingIdsProvider = { followingIds.value },
            blockedUidsProvider = { privateUser.value?.blockedUids.orEmpty().toSet() },
            likedTrackIdsProvider = { likedTrackIds.value }
        )
    }

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _tasteSummary = MutableStateFlow<RefreshMusicRecommendationsResponse?>(null)
    val tasteSummary: StateFlow<RefreshMusicRecommendationsResponse?> = _tasteSummary.asStateFlow()

    private val _isRefreshingTaste = MutableStateFlow(false)
    val isRefreshingTaste: StateFlow<Boolean> = _isRefreshingTaste.asStateFlow()

    private val _musicTasteState = MutableStateFlow<MusicTasteUiState>(MusicTasteUiState.Idle)
    val musicTasteState: StateFlow<MusicTasteUiState> = _musicTasteState.asStateFlow()

    val privateUser: StateFlow<UserPrivate?> = repository.observePrivateUser(currentUserId)
        .safeCatch(null, "privateUser")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val myProfile: StateFlow<PublicProfile?> = repository.observePublicProfile(currentUserId)
        .safeCatch(null, "myProfile")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val allProfiles: StateFlow<List<PublicProfile>> = repository.observeAllPublicProfiles(currentUserId)
        .safeCatch(emptyList(), "allProfiles")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val followingIds: StateFlow<Set<String>> = repository.observeMyFollows(currentUserId)
        .map { edges -> edges.map { it.targetId }.toSet() }
        .safeCatch(emptySet(), "followingIds")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptySet())

    val incomingFollowRequests: StateFlow<List<FollowRequest>> = repository.observeIncomingFollowRequests(currentUserId)
        .safeCatch(emptyList(), "incomingFollowRequests")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val outgoingFollowRequestIds: StateFlow<Set<String>> = repository.observeOutgoingFollowRequests(currentUserId)
        .map { list -> list.map { it.targetId }.toSet() }
        .safeCatch(emptySet(), "outgoingFollowRequestIds")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptySet())

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeNotes: StateFlow<List<NoteItem>> = followingIds
        .flatMapLatest { fIds ->
            notesRepo.observeActiveNotes(currentUserId, fIds)
                .safeCatch(emptyList(), "activeNotes")
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val postsState: StateFlow<UiState<List<Post>>> = followingIds
        .flatMapLatest { fIds ->
            repository.observePosts(currentUserId, fIds).toUiState("posts")
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    @OptIn(ExperimentalCoroutinesApi::class)
    val stories: StateFlow<List<Story>> = followingIds
        .flatMapLatest { fIds ->
            repository.observeActiveStories(currentUserId, fIds)
                .safeCatch(emptyList(), "stories")
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val reelsState: StateFlow<UiState<List<Reel>>> = followingIds
        .flatMapLatest { fIds ->
            repository.observeReels(currentUserId, fIds).toUiState("reels")
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val savedPostIds: StateFlow<Set<String>> = repository.observeSavedPosts(currentUserId)
        .map { list -> list.map { it.postId }.toSet() }
        .safeCatch(emptySet(), "savedPosts")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptySet())

    val savedReelIds: StateFlow<Set<String>> = extras.observeSavedReels(currentUserId)
        .map { list -> list.map { it.reelId }.toSet() }
        .safeCatch(emptySet(), "savedReels")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptySet())

    val myHighlights: StateFlow<List<StoryHighlight>> = extras.observeHighlights(currentUserId)
        .map { list -> list.sortedWith(compareBy<StoryHighlight> { it.sortOrder }.thenByDescending { it.createdAt?.toDate()?.time ?: 0L }) }
        .safeCatch(emptyList(), "myHighlights")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val myStoryArchive: StateFlow<List<Story>> = phase24.observeMyStoryArchive(currentUserId)
        .safeCatch(emptyList(), "myStoryArchive")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val myDrafts: StateFlow<List<PostDraft>> = phase24.observeMyDrafts(currentUserId)
        .safeCatch(emptyList(), "myDrafts")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val myScheduledPosts: StateFlow<List<ScheduledPost>> = phase24.observeMyScheduledPosts(currentUserId)
        .safeCatch(emptyList(), "myScheduledPosts")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val publicChannels: StateFlow<List<BroadcastChannel>> = phase24.observePublicChannels()
        .safeCatch(emptyList(), "publicChannels")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val myOwnedChannels: StateFlow<List<BroadcastChannel>> = phase24.observeMyOwnedChannels(currentUserId)
        .safeCatch(emptyList(), "myOwnedChannels")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val myChannelMemberships: StateFlow<List<ChannelMembershipIndex>> = phase24.observeMyChannelMemberships(currentUserId)
        .safeCatch(emptyList(), "myChannelMemberships")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val searchHistory: StateFlow<List<SearchHistoryItem>> = extras.observeSearchHistory(currentUserId)
        .safeCatch(emptyList(), "searchHistory")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val loginSessions: StateFlow<List<LoginSession>> = extras.observeLoginSessions(currentUserId)
        .safeCatch(emptyList(), "loginSessions")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val likedTracks: StateFlow<List<SavedTrack>> = repository.observeLikedTracks(currentUserId)
        .safeCatch(emptyList(), "likedTracks")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val likedTrackIds: StateFlow<Set<String>> = likedTracks
        .map { list -> list.map { it.trackId }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptySet())

    val recentlyPlayed: StateFlow<List<SavedTrack>> = repository.observeRecentlyPlayed(currentUserId)
        .safeCatch(emptyList(), "recentlyPlayed")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val downloads: StateFlow<List<SavedTrack>> = repository.observeDownloads(currentUserId)
        .safeCatch(emptyList(), "downloads")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val playlists: StateFlow<List<Playlist>> = combine(
        repository.observeMyPlaylists(currentUserId).safeCatch(emptyList(), "myPlaylists"),
        repository.observeCollabPlaylists(currentUserId).safeCatch(emptyList(), "collabPlaylists")
    ) { mine, collab ->
        (mine + collab).distinctBy { it.id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val publicPlaylists: StateFlow<List<Playlist>> = repository.observePublicPlaylists(currentUserId)
        .safeCatch(emptyList(), "publicPlaylists")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val conversations: StateFlow<List<Conversation>> = repository.observeConversations(currentUserId)
        .safeCatch(emptyList(), "conversations")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val notifications: StateFlow<List<NotificationItem>> = repository.observeNotifications(currentUserId)
        .safeCatch(emptyList(), "notifications")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val unreadNotificationsCount: StateFlow<Int> = notifications
        .map { list -> list.count { !it.readFlag } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), 0)

    fun containsHiddenWord(text: String): Boolean {
        val words = privateUser.value?.hiddenWords.orEmpty()
        if (words.isEmpty() || text.isBlank()) return false
        val lower = text.lowercase()
        return words.any { it.isNotBlank() && lower.contains(it.trim().lowercase()) }
    }

    fun showToast(message: String) {
        _toastMessage.value = message
    }

    fun consumeToast() {
        _toastMessage.value = null
    }

    fun currentProfileFallback(): PublicProfile =
        myProfile.value ?: PublicProfile(
            userId = currentUserId,
            displayName = "VYBES Creator",
            username = "creator_${currentUserId.take(5).lowercase()}"
        )

    fun observePostComments(postId: String): Flow<List<Comment>> =
        repository.observePostComments(postId, currentUserId).safeCatch(emptyList(), "postComments")

    fun observeReelComments(reelId: String): Flow<List<Comment>> =
        repository.observeReelComments(reelId, currentUserId).safeCatch(emptyList(), "reelComments")

    fun observeReelLikedByMe(reelId: String): Flow<Boolean> =
        repository.observeReelLikedByMe(reelId, currentUserId).safeCatch(false, "reelLiked")

    fun observeMessages(conversationId: String): Flow<List<ChatMessage>> =
        repository.observeMessages(conversationId, currentUserId).safeCatch(emptyList(), "messages")

    fun onTrackPlayed(track: VybesTrack) {
        viewModelScope.launch {
            repository.recordRecentlyPlayed(track)
            val showActivity = privateUser.value?.showMusicActivity ?: true
            repository.updateNowPlayingStatus(track, showActivity)
        }
    }

    /**
     * Triggers the server-side `refreshMusicRecommendations` callable without fake success
     * or silent local fallback. Surfaces honest error/not-configured messages to callers.
     */
    fun refreshMusicRecommendations(onResult: ((Result<RefreshMusicRecommendationsResponse>) -> Unit)? = null) {
        val repo = functionsRepo
        if (repo == null) {
            val err = VybesBackendError.NotConfigured("Recommendation service is not configured.")
            val (kind, msg) = classifyMusicTasteError(err)
            _musicTasteState.value = MusicTasteUiState.Error(kind, msg)
            showToast(msg)
            onResult?.invoke(Result.failure(err))
            return
        }
        if (_isRefreshingTaste.value) return
        _isRefreshingTaste.value = true
        _musicTasteState.value = MusicTasteUiState.Loading
        viewModelScope.launch {
            val res = repo.refreshMusicRecommendations()
            _isRefreshingTaste.value = false
            res.onSuccess { summary ->
                when {
                    !summary.ok -> {
                        val err = VybesBackendError.InternalError("Server did not confirm taste refresh.")
                        val (kind, msg) = classifyMusicTasteError(err)
                        _musicTasteState.value = MusicTasteUiState.Error(kind, msg)
                        showToast(msg)
                        onResult?.invoke(Result.failure(err))
                        return@launch
                    }
                    summary.skipped -> {
                        _tasteSummary.value = summary
                        _musicTasteState.value = MusicTasteUiState.PrivacyPaused
                        showToast("Personalized recommendations are paused in your privacy settings.")
                    }
                    else -> {
                        _tasteSummary.value = summary
                        _musicTasteState.value = MusicTasteUiState.Success(summary)
                        showToast("Music taste profile refreshed.")
                    }
                }
                onResult?.invoke(res)
            }.onFailure { err ->
                val (kind, msg) = classifyMusicTasteError(err)
                _musicTasteState.value = MusicTasteUiState.Error(kind, msg)
                showToast(msg)
                onResult?.invoke(res)
            }
        }
    }

    fun toggleLikeTrack(track: VybesTrack) {
        val safeId = com.example.util.MediaUtils.sanitizeFirestoreId(track.trackId)
        val isLiked = likedTrackIds.value.contains(safeId)
        viewModelScope.launch {
            repository.toggleLikeTrack(track, isLiked)
                .onSuccess { showToast(if (isLiked) "Removed from Liked Songs" else "Added to Liked Songs") }
                .onFailure { showToast(it.localizedMessage ?: "Couldn't update liked track") }
        }
    }

    fun toggleFollow(targetUserId: String) {
        val currently = followingIds.value.contains(targetUserId)
        val pending = outgoingFollowRequestIds.value.contains(targetUserId)
        val targetPrivate = allProfiles.value.firstOrNull { it.userId == targetUserId }?.privateAccount ?: false
        viewModelScope.launch {
            when {
                currently -> {
                    repository.toggleFollow(targetUserId, currentProfileFallback(), true, targetPrivate)
                        .onSuccess { showToast("Unfollowed") }
                        .onFailure { showToast(it.localizedMessage ?: "Couldn't unfollow") }
                }
                pending -> {
                    repository.cancelFollowRequest(targetUserId)
                        .onSuccess { showToast("Follow request cancelled") }
                        .onFailure { showToast(it.localizedMessage ?: "Couldn't cancel request") }
                }
                targetPrivate -> {
                    repository.sendFollowRequest(targetUserId, currentProfileFallback())
                        .onSuccess { showToast("Follow request sent") }
                        .onFailure { showToast(it.localizedMessage ?: "Couldn't send follow request") }
                }
                else -> {
                    repository.toggleFollow(targetUserId, currentProfileFallback(), false, false)
                        .onSuccess { showToast("Following") }
                        .onFailure { showToast(it.localizedMessage ?: "Couldn't follow") }
                }
            }
        }
    }

    fun acceptFollowRequest(request: FollowRequest) {
        viewModelScope.launch {
            repository.acceptFollowRequest(request, currentProfileFallback())
                .onSuccess { showToast("Approved ${request.requesterName.ifBlank { "request" }}") }
                .onFailure { showToast(it.localizedMessage ?: "Couldn't accept follow request") }
        }
    }

    fun declineFollowRequest(request: FollowRequest) {
        viewModelScope.launch {
            repository.declineFollowRequest(request)
                .onSuccess { showToast("Declined follow request") }
                .onFailure { showToast(it.localizedMessage ?: "Couldn't decline follow request") }
        }
    }

    fun removeFollower(followerUid: String) {
        viewModelScope.launch {
            repository.removeFollower(followerUid)
                .onSuccess { showToast("Removed follower") }
                .onFailure { showToast(it.localizedMessage ?: "Couldn't remove follower") }
        }
    }

    fun toggleSavePost(postId: String) {
        val saved = savedPostIds.value.contains(postId)
        viewModelScope.launch {
            repository.toggleSavePost(postId, saved)
                .onSuccess { showToast(if (saved) "Removed from Saved" else "Saved to profile") }
                .onFailure { showToast(it.localizedMessage ?: "Couldn't update saved post") }
        }
    }

    fun togglePostLike(post: Post, currentlyLiked: Boolean) {
        viewModelScope.launch {
            repository.togglePostLike(post, currentProfileFallback(), currentlyLiked)
        }
    }

    fun toggleReelLike(reel: Reel, currentlyLiked: Boolean) {
        viewModelScope.launch {
            repository.toggleReelLike(
                reel = reel,
                currentlyLiked = currentlyLiked,
                myProfile = currentProfileFallback(),
                blockedUids = privateUser.value?.blockedUids.orEmpty().toSet()
            )
        }
    }

    fun addPostComment(post: Post, text: String, parentComment: Comment? = null) {
        viewModelScope.launch {
            paginationRepo.addThreadedComment(
                collectionName = "posts",
                contentId = post.id,
                contentAuthorId = post.authorId,
                isPrivateContent = post.authorPrivate,
                myProfile = currentProfileFallback(),
                text = text,
                parentComment = parentComment,
                blockedUids = privateUser.value?.blockedUids.orEmpty().toSet()
            ).onFailure { showToast(it.localizedMessage ?: "Comment failed") }
        }
    }

    fun addReelComment(reel: Reel, text: String, parentComment: Comment? = null) {
        viewModelScope.launch {
            paginationRepo.addThreadedComment(
                collectionName = "reels",
                contentId = reel.id,
                contentAuthorId = reel.authorId,
                isPrivateContent = reel.authorPrivate,
                myProfile = currentProfileFallback(),
                text = text,
                parentComment = parentComment,
                blockedUids = privateUser.value?.blockedUids.orEmpty().toSet()
            ).onFailure { showToast(it.localizedMessage ?: "Comment failed") }
        }
    }

    fun toggleCommentLike(collectionName: String, contentId: String, comment: Comment) {
        val currentlyLiked = comment.id in pagination.likedCommentIds.value
        pagination.markCommentLikedLocal(comment.id, !currentlyLiked)
        viewModelScope.launch {
            paginationRepo.toggleCommentLike(collectionName, contentId, comment.id, currentlyLiked)
                .onSuccess { nowLiked -> pagination.markCommentLikedLocal(comment.id, nowLiked) }
                .onFailure {
                    pagination.markCommentLikedLocal(comment.id, currentlyLiked)
                    showToast(it.localizedMessage ?: "Couldn't update comment like")
                }
        }
    }

    fun deleteReelComment(reelId: String, commentId: String) {
        viewModelScope.launch {
            paginationRepo.deleteComment("reels", reelId, commentId)
                .onSuccess { showToast("Comment deleted") }
                .onFailure { showToast(it.localizedMessage ?: "Couldn't delete comment") }
        }
    }

    fun toggleHideReelComment(reelId: String, comment: Comment) {
        viewModelScope.launch {
            paginationRepo.setCommentHidden("reels", reelId, comment.id, !comment.hidden)
                .onFailure { showToast(it.localizedMessage ?: "Couldn't update comment") }
        }
    }

    fun recordReelViewIfEligible(reel: Reel, elapsedPlaybackMs: Long) {
        val already = pagination.recordedReelViewIds.value
        if (!PaginationLogic.shouldRecordReelView(reel.id, elapsedPlaybackMs, already)) return
        pagination.markReelViewRecorded(reel.id)
        viewModelScope.launch {
            paginationRepo.recordReelView(reel)
        }
    }

    fun togglePinPost(post: Post) {
        val profile = myProfile.value ?: return
        viewModelScope.launch {
            paginationRepo.togglePinPost(profile, post)
                .onSuccess { updated ->
                    val pinned = post.id in updated
                    showToast(if (pinned) "Post pinned to profile" else "Post unpinned")
                }
                .onFailure { showToast(it.localizedMessage ?: "Couldn't update pinned post") }
        }
    }

    fun updateCreatorCategory(category: String) {
        viewModelScope.launch {
            paginationRepo.updateCreatorCategory(category)
                .onSuccess {
                    showToast(if (category.isBlank()) "Category cleared" else "Category set to $category")
                }
                .onFailure { showToast(it.localizedMessage ?: "Couldn't update category") }
        }
    }

    fun forwardMessage(original: ChatMessage, targetConversation: Conversation) {
        viewModelScope.launch {
            paginationRepo.forwardMessage(original, targetConversation, currentProfileFallback())
                .onSuccess { showToast("Message forwarded") }
                .onFailure { showToast(it.localizedMessage ?: "Couldn't forward message") }
        }
    }

    fun setHomeFeedMode(mode: HomeFeedMode) {
        pagination.setActiveHomeFeed(mode)
    }

    fun deletePost(postId: String) {
        viewModelScope.launch {
            repository.deletePost(postId)
                .onSuccess {
                    pagination.patchLocalPostRemoved(postId)
                    showToast("Post deleted")
                }
                .onFailure { showToast(it.localizedMessage ?: "Failed to delete post") }
        }
    }

    fun createPlaylist(title: String, description: String, collaborative: Boolean, publicVisible: Boolean, initialTrack: VybesTrack? = null) {
        viewModelScope.launch {
            repository.createPlaylist(currentProfileFallback(), title, description, collaborative, publicVisible, initialTrack)
                .onSuccess { showToast("Playlist \"$title\" created") }
                .onFailure { showToast(it.localizedMessage ?: "Failed to create playlist") }
        }
    }

    fun addTrackToPlaylist(playlist: Playlist, track: VybesTrack) {
        val existing = playlist.parsedTracks()
        if (existing.any { it.trackId == track.trackId }) {
            showToast("Already in ${playlist.title}")
            return
        }
        viewModelScope.launch {
            repository.updatePlaylistTracks(playlist.id, existing + track)
                .onSuccess { showToast("Added to ${playlist.title}") }
                .onFailure { showToast(it.localizedMessage ?: "Couldn't add to playlist") }
        }
    }

    fun markNotificationRead(notificationId: String) {
        if (notificationId.isBlank()) return
        viewModelScope.launch {
            repository.markNotificationRead(notificationId)
        }
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch {
            notifications.value.filter { !it.readFlag }.forEach { item ->
                repository.markNotificationRead(item.id)
            }
        }
    }

    private fun <T> Flow<T>.toUiState(label: String): Flow<UiState<T>> =
        this.map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val fsError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                val root = fsError ?: error
                Log.w("SocialVM", "Error observing $label", root)
                emit(UiState.Error(root.message ?: "Unable to load $label"))
            }

    private fun <T> Flow<T>.safeCatch(fallback: T, label: String): Flow<T> =
        this.catch { error ->
            val fsError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsError == null && error is CancellationException) throw error
            Log.w("SocialVM", "Stream error in $label", fsError ?: error)
            emit(fallback)
        }
}

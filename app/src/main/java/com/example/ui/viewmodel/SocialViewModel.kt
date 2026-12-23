package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firebase.VybesRepository
import com.example.data.firebase.VybesSocialExtrasRepository
import com.example.data.model.ChatMessage
import com.example.data.model.Comment
import com.example.data.model.Conversation
import com.example.data.model.LoginSession
import com.example.data.model.NotificationItem
import com.example.data.model.Playlist
import com.example.data.model.Post
import com.example.data.model.PublicProfile
import com.example.data.model.Reel
import com.example.data.model.SavedTrack
import com.example.data.model.SearchHistoryItem
import com.example.data.model.Story
import com.example.data.model.StoryHighlight
import com.example.data.model.UiState
import com.example.data.model.UserPrivate
import com.example.data.model.VybesTrack
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SocialViewModel(
    val repository: VybesRepository,
    val currentUserId: String
) : ViewModel() {

    val extras: VybesSocialExtrasRepository = VybesSocialExtrasRepository(repository.firestoreInstance())

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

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

    val postsState: StateFlow<UiState<List<Post>>> = repository.observePosts(currentUserId)
        .toUiState("posts")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val stories: StateFlow<List<Story>> = repository.observeActiveStories(currentUserId)
        .safeCatch(emptyList(), "stories")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val reelsState: StateFlow<UiState<List<Reel>>> = repository.observeReels(currentUserId)
        .toUiState("reels")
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
        .safeCatch(emptyList(), "myHighlights")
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
        viewModelScope.launch {
            repository.toggleFollow(targetUserId, currentProfileFallback(), currently)
                .onSuccess { showToast(if (currently) "Unfollowed" else "Following") }
                .onFailure { showToast(it.localizedMessage ?: "Couldn't update follow") }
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
            repository.toggleReelLike(reel, currentlyLiked)
        }
    }

    fun addPostComment(post: Post, text: String) {
        viewModelScope.launch {
            repository.addPostComment(post, currentProfileFallback(), text)
                .onFailure { showToast(it.localizedMessage ?: "Comment failed") }
        }
    }

    fun addReelComment(reel: Reel, text: String) {
        viewModelScope.launch {
            repository.addReelComment(reel, currentProfileFallback(), text)
                .onFailure { showToast(it.localizedMessage ?: "Comment failed") }
        }
    }

    fun deletePost(postId: String) {
        viewModelScope.launch {
            repository.deletePost(postId)
                .onSuccess { showToast("Post deleted") }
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

package com.example.ui.viewmodel

import com.example.data.firebase.StaleCursorException
import com.example.data.firebase.VybesPaginationRepository
import com.example.data.model.Comment
import com.example.data.model.FeedPageState
import com.example.data.model.HomeFeedMode
import com.example.data.model.NoteItem
import com.example.data.model.PagedResult
import com.example.data.model.PaginationLogic
import com.example.data.model.Playlist
import com.example.data.model.Post
import com.example.data.model.Reel
import com.example.data.model.Story
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Manages independent cursor-paginated feed states, deduplication, in-flight
 * guards, pull-to-refresh cancellation, and stale-cursor recovery.
 */
class FeedPaginationController(
    private val paginationRepo: VybesPaginationRepository,
    private val scope: CoroutineScope,
    private val currentUid: String,
    private val followingIdsProvider: () -> Set<String>,
    private val blockedUidsProvider: () -> Set<String>,
    private val likedTrackIdsProvider: () -> Set<String>
) {
    private val _activeHomeFeed = MutableStateFlow(HomeFeedMode.FOR_YOU)
    val activeHomeFeed: StateFlow<HomeFeedMode> = _activeHomeFeed.asStateFlow()

    val forYouPosts = FeedBucket<Post>(keySelector = { it.id })
    val followingPosts = FeedBucket<Post>(keySelector = { it.id })
    val explorePosts = FeedBucket<Post>(keySelector = { it.id })
    val reelsPage = FeedBucket<Reel>(keySelector = { it.id })
    val soundReels = FeedBucket<Reel>(keySelector = { it.id })
    val profilePosts = FeedBucket<Post>(keySelector = { it.id })
    val profileReels = FeedBucket<Reel>(keySelector = { it.id })
    val publicPlaylists = FeedBucket<Playlist>(keySelector = { it.id })
    val publicStories = FeedBucket<Story>(keySelector = { it.id })
    val publicNotes = FeedBucket<NoteItem>(keySelector = { it.id })
    val commentsPage = FeedBucket<Comment>(keySelector = { it.id })

    private val _likedCommentIds = MutableStateFlow<Set<String>>(emptySet())
    val likedCommentIds: StateFlow<Set<String>> = _likedCommentIds.asStateFlow()

    private val _recordedReelViewIds = MutableStateFlow<Set<String>>(emptySet())
    val recordedReelViewIds: StateFlow<Set<String>> = _recordedReelViewIds.asStateFlow()

    private var activeSoundTrackId: String = ""
    private var activeProfileUid: String = ""
    private var activeCommentCollection: String = ""
    private var activeCommentContentId: String = ""
    private var followingChunkCursors: Map<Int, DocumentSnapshot?> = emptyMap()
    private var followingChunkHasMore: Map<Int, Boolean> = emptyMap()
    private var followingJob: Job? = null
    private var followingGen: Long = 0L

    fun setActiveHomeFeed(mode: HomeFeedMode) {
        _activeHomeFeed.value = mode
        if (mode == HomeFeedMode.FOLLOWING && followingPosts.state.value.items.isEmpty()) {
            loadFollowingPosts(reset = true)
        } else if (mode == HomeFeedMode.FOR_YOU && forYouPosts.state.value.items.isEmpty()) {
            loadForYouPosts(reset = true)
        }
    }

    fun loadForYouPosts(reset: Boolean = false, isRefresh: Boolean = false) {
        forYouPosts.load(
            scope = scope,
            reset = reset,
            isRefresh = isRefresh,
            fetcher = { cursor -> paginationRepo.fetchForYouPostsPage(cursor = cursor) },
            postProcess = { items ->
                PaginationLogic.rankForYouPosts(
                    posts = items,
                    currentUid = currentUid,
                    followingIds = followingIdsProvider(),
                    blockedUids = blockedUidsProvider(),
                    likedTrackIds = likedTrackIdsProvider()
                )
            }
        )
    }

    fun loadFollowingPosts(reset: Boolean = false, isRefresh: Boolean = false) {
        val fIds = followingIdsProvider()
        val current = followingPosts.state.value
        if (!reset && !isRefresh) {
            if (current.isLoadingMore || current.isInitialLoading || current.isRefreshing || !current.hasMore) {
                return
            }
        }
        if (reset || isRefresh) {
            followingJob?.cancel()
            followingGen++
            followingChunkCursors = emptyMap()
            followingChunkHasMore = emptyMap()
        }
        val myGen = followingGen
        followingPosts.setLoadingState(reset = reset, isRefresh = isRefresh)
        followingJob = scope.launch {
            var res = paginationRepo.fetchFollowingPostsMultiChunk(
                currentUid = currentUid,
                followingIds = fIds,
                chunkCursors = if (reset || isRefresh) emptyMap() else followingChunkCursors,
                chunkHasMore = if (reset || isRefresh) emptyMap() else followingChunkHasMore
            )
            if (res.exceptionOrNull() is StaleCursorException && !reset && !isRefresh) {
                if (myGen != followingGen) return@launch
                followingChunkCursors = emptyMap()
                followingChunkHasMore = emptyMap()
                res = paginationRepo.fetchFollowingPostsMultiChunk(
                    currentUid = currentUid,
                    followingIds = fIds,
                    chunkCursors = emptyMap(),
                    chunkHasMore = emptyMap()
                )
            }
            if (myGen != followingGen) return@launch
            res.onSuccess { page ->
                followingChunkCursors = page.chunkCursors
                followingChunkHasMore = page.chunkHasMore
                val merged = PaginationLogic.mergeUniquePage(
                    existing = followingPosts.state.value.items,
                    incoming = page.items,
                    replaceExisting = reset || isRefresh,
                    keySelector = { it.id }
                )
                val filtered = PaginationLogic.filterFollowingPosts(
                    posts = merged,
                    currentUid = currentUid,
                    followingIds = fIds,
                    blockedUids = blockedUidsProvider()
                )
                followingPosts.applyExternalResult(items = filtered, hasMore = page.hasMore)
            }.onFailure { err ->
                if (err is CancellationException) throw err
                followingPosts.applyExternalError(err.localizedMessage ?: "Unable to load following feed.")
            }
        }
    }

    fun loadExplorePosts(reset: Boolean = false, isRefresh: Boolean = false) {
        explorePosts.load(
            scope = scope,
            reset = reset,
            isRefresh = isRefresh,
            fetcher = { cursor -> paginationRepo.fetchExplorePostsPage(cursor = cursor) },
            postProcess = { items ->
                val blocked = blockedUidsProvider()
                items.filter { it.authorId !in blocked }
            }
        )
    }

    fun loadReelsPage(reset: Boolean = false, isRefresh: Boolean = false) {
        reelsPage.load(
            scope = scope,
            reset = reset,
            isRefresh = isRefresh,
            fetcher = { cursor -> paginationRepo.fetchReelsPage(cursor = cursor) },
            postProcess = { items ->
                val blocked = blockedUidsProvider()
                items.filter { it.authorId !in blocked }
            }
        )
    }

    fun loadReelsBySound(trackId: String, reset: Boolean = false) {
        val clean = trackId.trim()
        val isSwitch = clean != activeSoundTrackId
        activeSoundTrackId = clean
        if (clean.isBlank()) {
            soundReels.clear()
            return
        }
        soundReels.load(
            scope = scope,
            reset = reset || isSwitch,
            isRefresh = false,
            fetcher = { cursor -> paginationRepo.fetchReelsBySoundPage(clean, cursor = cursor) },
            postProcess = { items ->
                val blocked = blockedUidsProvider()
                items.filter { it.authorId !in blocked }
            }
        )
    }

    fun loadProfilePosts(profileUid: String, reset: Boolean = false) {
        val isSwitch = profileUid != activeProfileUid
        activeProfileUid = profileUid
        profilePosts.load(
            scope = scope,
            reset = reset || isSwitch,
            isRefresh = false,
            fetcher = { cursor -> paginationRepo.fetchProfilePostsPage(profileUid, cursor = cursor) }
        )
    }

    fun loadProfileReels(profileUid: String, reset: Boolean = false) {
        val isSwitch = profileUid != activeProfileUid
        if (isSwitch) activeProfileUid = profileUid
        profileReels.load(
            scope = scope,
            reset = reset || isSwitch,
            isRefresh = false,
            fetcher = { cursor -> paginationRepo.fetchProfileReelsPage(profileUid, cursor = cursor) }
        )
    }

    fun loadPublicPlaylists(reset: Boolean = false, isRefresh: Boolean = false) {
        publicPlaylists.load(
            scope = scope,
            reset = reset,
            isRefresh = isRefresh,
            fetcher = { cursor -> paginationRepo.fetchPublicPlaylistsPage(cursor = cursor) }
        )
    }

    fun loadPublicStories(reset: Boolean = false, isRefresh: Boolean = false) {
        publicStories.load(
            scope = scope,
            reset = reset,
            isRefresh = isRefresh,
            fetcher = { cursor -> paginationRepo.fetchPublicStoriesPage(cursor = cursor) }
        )
    }

    fun loadPublicNotes(reset: Boolean = false, isRefresh: Boolean = false) {
        publicNotes.load(
            scope = scope,
            reset = reset,
            isRefresh = isRefresh,
            fetcher = { cursor -> paginationRepo.fetchPublicNotesPage(cursor = cursor) }
        )
    }

    fun openCommentsPage(collectionName: String, contentId: String) {
        activeCommentCollection = collectionName
        activeCommentContentId = contentId
        _likedCommentIds.value = emptySet()
        commentsPage.load(
            scope = scope,
            reset = true,
            isRefresh = false,
            fetcher = { cursor ->
                paginationRepo.fetchCommentsPage(collectionName, contentId, cursor = cursor)
            },
            onLoaded = { newItems ->
                hydrateCommentLikes(collectionName, contentId, newItems.map { it.id })
            }
        )
    }

    fun loadMoreComments() {
        val col = activeCommentCollection
        val id = activeCommentContentId
        if (col.isBlank() || id.isBlank()) return
        commentsPage.load(
            scope = scope,
            reset = false,
            isRefresh = false,
            fetcher = { cursor ->
                paginationRepo.fetchCommentsPage(col, id, cursor = cursor)
            },
            onLoaded = { newItems ->
                hydrateCommentLikes(col, id, newItems.map { it.id })
            }
        )
    }

    private fun hydrateCommentLikes(collectionName: String, contentId: String, commentIds: List<String>) {
        if (commentIds.isEmpty()) return
        scope.launch {
            val liked = paginationRepo.fetchLikedCommentIds(collectionName, contentId, commentIds)
            if (activeCommentCollection == collectionName && activeCommentContentId == contentId && liked.isNotEmpty()) {
                _likedCommentIds.value = _likedCommentIds.value + liked
            }
        }
    }

    fun markCommentLikedLocal(commentId: String, liked: Boolean) {
        _likedCommentIds.value = if (liked) {
            _likedCommentIds.value + commentId
        } else {
            _likedCommentIds.value - commentId
        }
    }

    fun markReelViewRecorded(reelId: String) {
        if (reelId.isNotBlank()) {
            _recordedReelViewIds.value = _recordedReelViewIds.value + reelId
        }
    }

    fun patchLocalPostRemoved(postId: String) {
        forYouPosts.removeIf { it.id == postId }
        followingPosts.removeIf { it.id == postId }
        explorePosts.removeIf { it.id == postId }
        profilePosts.removeIf { it.id == postId }
    }
}

class FeedBucket<T>(
    private val keySelector: (T) -> String
) {
    private val _state = MutableStateFlow(FeedPageState<T>())
    val state: StateFlow<FeedPageState<T>> = _state.asStateFlow()

    private var cursor: DocumentSnapshot? = null
    private var activeJob: Job? = null
    private var generation: Long = 0L

    fun load(
        scope: CoroutineScope,
        reset: Boolean,
        isRefresh: Boolean,
        fetcher: suspend (DocumentSnapshot?) -> Result<PagedResult<T>>,
        postProcess: (List<T>) -> List<T> = { it },
        onLoaded: ((List<T>) -> Unit)? = null
    ) {
        val current = _state.value
        if (!reset && !isRefresh) {
            if (current.isLoadingMore || current.isInitialLoading || current.isRefreshing || !current.hasMore) {
                return
            }
        }
        if (reset || isRefresh) {
            activeJob?.cancel()
            generation++
            cursor = null
        }
        val myGen = generation
        val requestedCursor = if (reset || isRefresh) null else cursor

        _state.value = when {
            isRefresh -> current.copy(isRefreshing = true, isLoadingMore = false, error = null)
            reset -> FeedPageState(
                items = if (current.items.isNotEmpty() && !reset) current.items else emptyList(),
                isInitialLoading = true,
                hasMore = true,
                error = null
            )
            else -> current.copy(isLoadingMore = true, error = null)
        }

        activeJob = scope.launch {
            var result = fetcher(requestedCursor)
            // Handle stale/deleted cursor once by resetting cleanly to page 1.
            if (result.exceptionOrNull() is StaleCursorException && requestedCursor != null) {
                if (myGen != generation) return@launch
                cursor = null
                result = fetcher(null)
            }
            if (myGen != generation) return@launch

            result.onSuccess { page ->
                cursor = page.lastCursor
                val merged = PaginationLogic.mergeUniquePage(
                    existing = _state.value.items,
                    incoming = page.items,
                    replaceExisting = reset || isRefresh,
                    keySelector = keySelector
                )
                val finalItems = postProcess(merged)
                _state.value = FeedPageState(
                    items = finalItems,
                    isInitialLoading = false,
                    isLoadingMore = false,
                    isRefreshing = false,
                    hasMore = page.hasMore,
                    error = null
                )
                onLoaded?.invoke(page.items)
            }.onFailure { err ->
                if (err is CancellationException) throw err
                _state.value = _state.value.copy(
                    isInitialLoading = false,
                    isLoadingMore = false,
                    isRefreshing = false,
                    error = err.localizedMessage ?: "Unable to load more items."
                )
            }
        }
    }

    fun setLoadingState(reset: Boolean, isRefresh: Boolean) {
        val current = _state.value
        _state.value = when {
            isRefresh -> current.copy(isRefreshing = true, isLoadingMore = false, error = null)
            reset -> FeedPageState(items = emptyList(), isInitialLoading = true, hasMore = true, error = null)
            else -> current.copy(isLoadingMore = true, error = null)
        }
    }

    fun applyExternalResult(items: List<T>, hasMore: Boolean) {
        _state.value = FeedPageState(
            items = items,
            isInitialLoading = false,
            isLoadingMore = false,
            isRefreshing = false,
            hasMore = hasMore,
            error = null
        )
    }

    fun applyExternalError(message: String) {
        _state.value = _state.value.copy(
            isInitialLoading = false,
            isLoadingMore = false,
            isRefreshing = false,
            error = message
        )
    }

    fun removeIf(predicate: (T) -> Boolean) {
        _state.value = _state.value.copy(items = _state.value.items.filterNot(predicate))
    }

    fun clear() {
        activeJob?.cancel()
        generation++
        cursor = null
        _state.value = FeedPageState(items = emptyList(), hasMore = false)
    }
}

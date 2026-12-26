package com.example.ui.screens

import androidx.annotation.OptIn as AndroidOptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.DynamicFeed
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.data.model.HomeFeedMode
import com.example.data.model.MusicPlayerState
import com.example.data.model.PaginationLogic
import com.example.data.model.Post
import com.example.data.model.PublicProfile
import com.example.data.model.Story
import com.example.data.model.UiState
import com.example.data.model.VybesTrack
import com.example.ui.components.AttachedTrackPill
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonPink
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VybesAvatar
import com.example.ui.theme.VybesBrandGradient
import com.example.ui.theme.VybesEmptyState
import com.example.ui.viewmodel.SocialViewModel
import com.example.util.MediaUtils
import com.example.util.SingleActiveVideoState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    socialVm: SocialViewModel,
    playerState: MusicPlayerState,
    bottomPadding: PaddingValues,
    onOpenReels: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenMessages: () -> Unit,
    onAddStory: () -> Unit,
    onOpenStory: (Story) -> Unit,
    onOpenComments: (Post) -> Unit,
    onEditPost: (Post) -> Unit,
    onReportPost: (Post) -> Unit,
    onSharePost: (Post) -> Unit,
    onRestrictUser: (String) -> Unit,
    onMuteUser: (String) -> Unit,
    onBlockUser: (String) -> Unit,
    onPlayTrack: (VybesTrack) -> Unit,
    onPauseMusicForVideo: () -> Unit = {},
    onOpenCreate: () -> Unit,
    onHashtagClick: (String) -> Unit,
    onMentionClick: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // Separate LazyListState per feed so switching preserves scroll position.
    val forYouListState = rememberLazyListState()
    val followingListState = rememberLazyListState()

    val feedMode by socialVm.pagination.activeHomeFeed.collectAsState()
    val listState = if (feedMode == HomeFeedMode.FOR_YOU) forYouListState else followingListState
    val forYouPage by socialVm.pagination.forYouPosts.state.collectAsState()
    val followingPage by socialVm.pagination.followingPosts.state.collectAsState()
    val activePage = if (feedMode == HomeFeedMode.FOR_YOU) forYouPage else followingPage

    val postsState by socialVm.postsState.collectAsState()
    val stories by socialVm.stories.collectAsState()
    val storiesPage by socialVm.pagination.publicStories.state.collectAsState()
    val myProfile by socialVm.myProfile.collectAsState()
    val privateUser by socialVm.privateUser.collectAsState()
    val savedIds by socialVm.savedPostIds.collectAsState()
    val followingIds by socialVm.followingIds.collectAsState()
    val likedTrackIds by socialVm.likedTrackIds.collectAsState()
    val unreadCount by socialVm.unreadNotificationsCount.collectAsState()

    LaunchedEffect(Unit) {
        if (forYouPage.items.isEmpty() && !forYouPage.isInitialLoading) {
            socialVm.pagination.loadForYouPosts(reset = true)
        }
        if (storiesPage.items.isEmpty() && !storiesPage.isInitialLoading) {
            socialVm.pagination.loadPublicStories(reset = true)
        }
    }

    val blocked = privateUser?.blockedUids.orEmpty().toSet()
    val muted = privateUser?.mutedUids.orEmpty().toSet()
    val restricted = privateUser?.restrictedUids.orEmpty().toSet()
    val pinnedPostIds = myProfile?.pinnedPostIds.orEmpty().toSet()
    val mergedStories = remember(storiesPage.items, stories) {
        PaginationLogic.mergeUniquePage(
            existing = storiesPage.items,
            incoming = stories,
            replaceExisting = false,
            keySelector = { it.id }
        )
    }
    val visibleStories = mergedStories.filter { story ->
        story.authorId !in blocked && (
            story.authorId == socialVm.currentUserId ||
                story.audience == "PUBLIC" ||
                story.audience == "EVERYONE" ||
                (story.audience == "FOLLOWERS" && story.authorId in followingIds) ||
                (story.audience == "CLOSE_FRIENDS" && socialVm.currentUserId in story.closeFriendUids)
            )
    }

    var restrictConfirmTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var videoState by remember { mutableStateOf(SingleActiveVideoState()) }
    var activeExoPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var activeVideoUrl by remember { mutableStateOf<String?>(null) }

    // Combine paginated cursor results with live snapshot fallback so newly created posts show right away.
    val livePosts = (postsState as? UiState.Success)?.data.orEmpty()
    val allPosts = remember(feedMode, activePage.items, livePosts, followingIds, blocked, likedTrackIds) {
        val merged = PaginationLogic.mergeUniquePage(
            existing = activePage.items,
            incoming = livePosts,
            replaceExisting = false,
            keySelector = { it.id }
        )
        if (feedMode == HomeFeedMode.FOR_YOU) {
            PaginationLogic.rankForYouPosts(
                posts = merged,
                currentUid = socialVm.currentUserId,
                followingIds = followingIds,
                blockedUids = blocked,
                likedTrackIds = likedTrackIds
            )
        } else {
            PaginationLogic.filterFollowingPosts(
                posts = merged,
                currentUid = socialVm.currentUserId,
                followingIds = followingIds,
                blockedUids = blocked
            )
        }
    }

    // Lifecycle-aware pause/cleanup for the single shared feed ExoPlayer
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                videoState = videoState.pause()
                activeExoPlayer?.playWhenReady = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            activeExoPlayer?.release()
            activeExoPlayer = null
            activeVideoUrl = null
        }
    }

    // Release active video immediately when scrolled out of viewport
    LaunchedEffect(listState) {
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }.toSet()
        }.collect { visibleKeys ->
            val updated = videoState.releaseIfNotVisible(visibleKeys)
            if (updated.activePostId == null && videoState.activePostId != null) {
                activeExoPlayer?.release()
                activeExoPlayer = null
                activeVideoUrl = null
                videoState = updated
            }
        }
    }

    // Drive the single ExoPlayer instance from videoState
    LaunchedEffect(videoState.activePostId, videoState.isPlaying, videoState.isMuted, allPosts) {
        val activeId = videoState.activePostId
        if (activeId == null) {
            activeExoPlayer?.release()
            activeExoPlayer = null
            activeVideoUrl = null
            return@LaunchedEffect
        }
        val targetPost = allPosts.firstOrNull { it.id == activeId }
        val url = targetPost?.mediaUrl?.takeIf { it.isNotBlank() }
        if (targetPost == null || targetPost.mediaType != "VIDEO" || url == null) {
            activeExoPlayer?.release()
            activeExoPlayer = null
            activeVideoUrl = null
            videoState = videoState.onError("Video source is unavailable.")
            return@LaunchedEffect
        }
        val player = activeExoPlayer ?: ExoPlayer.Builder(context).build().also { built ->
            built.repeatMode = Player.REPEAT_MODE_ONE
            built.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    when (playbackState) {
                        Player.STATE_BUFFERING -> videoState = videoState.onBuffering(true)
                        Player.STATE_READY -> videoState = videoState.onBuffering(false).copy(errorMessage = null)
                        else -> Unit
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    videoState = videoState.onError("Couldn't play this video. Tap to retry.")
                }
            })
            activeExoPlayer = built
        }
        if (activeVideoUrl != url) {
            activeVideoUrl = url
            player.setMediaItem(MediaItem.fromUri(url))
            player.prepare()
        }
        player.volume = if (videoState.isMuted) 0f else 1f
        player.playWhenReady = videoState.isPlaying
        if (videoState.isPlaying && !videoState.isMuted) {
            onPauseMusicForVideo()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Top Header Bar with Reels shortcut, Notifications, and Messages
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "VYBES",
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontWeight = FontWeight.Bold,
                    brush = VybesBrandGradient
                ),
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onOpenReels,
                modifier = Modifier.testTag("home_reels_btn")
            ) {
                Icon(Icons.Rounded.VideoLibrary, "Reels", tint = SoftLavender)
            }
            IconButton(
                onClick = onOpenNotifications,
                modifier = Modifier.testTag("home_notifications_btn")
            ) {
                BadgedBox(
                    badge = {
                        if (unreadCount > 0) {
                            Badge(containerColor = NeonPink, contentColor = TextPrimary) {
                                Text(unreadCount.coerceAtMost(9).toString())
                            }
                        }
                    }
                ) {
                    Icon(Icons.Rounded.Notifications, "Notifications", tint = TextPrimary)
                }
            }
            IconButton(
                onClick = onOpenMessages,
                modifier = Modifier.testTag("home_messages_btn")
            ) {
                Icon(Icons.AutoMirrored.Rounded.Chat, "Messages", tint = TextPrimary)
            }
        }

        // Feed selector: For You / Following (preserves independent scroll & cursors)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HomeFeedMode.entries.forEach { mode ->
                val selected = feedMode == mode
                Surface(
                    onClick = { socialVm.setHomeFeedMode(mode) },
                    shape = RoundedCornerShape(50),
                    color = if (selected) ElectricPurple else ElevatedGlass,
                    border = BorderStroke(1.dp, if (selected) ElectricPurpleBright else GlassBorder),
                    modifier = Modifier.weight(1f).testTag("home_feed_tab_${mode.name.lowercase()}")
                ) {
                    Text(
                        text = mode.label,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
                        color = if (selected) TextPrimary else TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 10.dp)
                    )
                }
            }
        }

        val filtered = remember(allPosts, blocked, muted, privateUser?.hiddenWords) {
            allPosts.filter { post ->
                post.authorId !in blocked && post.authorId !in muted && !socialVm.containsHiddenWord(post.caption)
            }
        }

        // Auto-load next cursor page when scrolled within 3 items of the bottom.
        LaunchedEffect(listState, feedMode, activePage.hasMore, activePage.isLoadingMore) {
            snapshotFlow {
                val info = listState.layoutInfo
                val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible to info.totalItemsCount
            }.collect { (lastVisible, total) ->
                if (total > 2 && lastVisible >= total - 3 && activePage.hasMore && !activePage.isLoadingMore && !activePage.isRefreshing) {
                    if (feedMode == HomeFeedMode.FOR_YOU) {
                        socialVm.pagination.loadForYouPosts(reset = false)
                    } else {
                        socialVm.pagination.loadFollowingPosts(reset = false)
                    }
                }
            }
        }

        PullToRefreshBox(
            isRefreshing = activePage.isRefreshing,
            onRefresh = {
                if (feedMode == HomeFeedMode.FOR_YOU) {
                    socialVm.pagination.loadForYouPosts(reset = false, isRefresh = true)
                } else {
                    socialVm.pagination.loadFollowingPosts(reset = false, isRefresh = true)
                }
            },
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = bottomPadding.calculateBottomPadding() + 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Stories Strip
                item(key = "stories_strip") {
                    StoriesStrip(
                        myProfile = myProfile,
                        stories = visibleStories,
                        onAddStory = onAddStory,
                        onOpenStory = onOpenStory
                    )
                }

                val isInitialLoading = activePage.isInitialLoading && postsState is UiState.Loading && filtered.isEmpty()
                if (isInitialLoading) {
                    item(key = "loading") {
                        Box(modifier = Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = ElectricPurpleBright)
                        }
                    }
                } else if (filtered.isEmpty() && activePage.error != null) {
                    item(key = "error") {
                        VybesEmptyState(
                            icon = Icons.Rounded.DynamicFeed,
                            title = "Couldn't load feed",
                            subtitle = activePage.error ?: "Check your connection and try again.",
                            actionLabel = "Retry",
                            onAction = {
                                if (feedMode == HomeFeedMode.FOR_YOU) socialVm.pagination.loadForYouPosts(reset = true)
                                else socialVm.pagination.loadFollowingPosts(reset = true)
                            }
                        )
                    }
                } else if (filtered.isEmpty()) {
                    item(key = "empty") {
                        if (feedMode == HomeFeedMode.FOLLOWING && followingIds.isEmpty()) {
                            VybesEmptyState(
                                icon = Icons.Rounded.DynamicFeed,
                                title = "Follow creators to fill this feed",
                                subtitle = "Switch to For You to discover public posts, or follow artists you love.",
                                actionLabel = "Browse For You",
                                onAction = { socialVm.setHomeFeedMode(HomeFeedMode.FOR_YOU) }
                            )
                        } else {
                            VybesEmptyState(
                                icon = Icons.Rounded.DynamicFeed,
                                title = "Your feed is ready",
                                subtitle = "Share your first photo carousel or video post with VYBES Music attached.",
                                actionLabel = "Create Post",
                                onAction = onOpenCreate
                            )
                        }
                    }
                } else {
                    items(filtered, key = { it.id }) { post ->
                        val isLiked by remember(post.id) {
                            socialVm.repository.observePostLikedByMe(post.id, socialVm.currentUserId)
                        }.collectAsState(initial = false)
                        val isAuthorRestricted = post.authorId in restricted
                        val isActiveVideo = videoState.activePostId == post.id
                        PostCard(
                            post = post,
                            currentUid = socialVm.currentUserId,
                            isLiked = isLiked,
                            isSaved = savedIds.contains(post.id),
                            isFollowing = followingIds.contains(post.authorId),
                            isRestricted = isAuthorRestricted,
                            isPinned = post.id in pinnedPostIds,
                            playerState = playerState,
                            activeVideoPlayer = if (isActiveVideo) activeExoPlayer else null,
                            isActiveVideo = isActiveVideo,
                            isVideoPlaying = isActiveVideo && videoState.isPlaying,
                            isVideoMuted = videoState.isMuted,
                            isVideoBuffering = isActiveVideo && videoState.isBuffering,
                            videoError = if (isActiveVideo) videoState.errorMessage else null,
                            onToggleVideoPlay = {
                                if (post.mediaType == "VIDEO") {
                                    if (videoState.activePostId == post.id && videoState.errorMessage != null) {
                                        activeVideoUrl = null
                                        videoState = SingleActiveVideoState(
                                            activePostId = post.id,
                                            isPlaying = true,
                                            isMuted = videoState.isMuted,
                                            isBuffering = true
                                        )
                                    } else {
                                        videoState = videoState.activate(post.id)
                                    }
                                }
                            },
                            onToggleVideoMute = { videoState = videoState.toggleMute() },
                            onToggleLike = { socialVm.togglePostLike(post, isLiked) },
                            onOpenComments = { onOpenComments(post) },
                            onToggleSave = { socialVm.toggleSavePost(post.id) },
                            onShare = { onSharePost(post) },
                            onToggleFollow = { socialVm.toggleFollow(post.authorId) },
                            onTogglePin = { socialVm.togglePinPost(post) },
                            onEdit = { onEditPost(post) },
                            onDelete = { socialVm.deletePost(post.id) },
                            onReport = { onReportPost(post) },
                            onRestrict = {
                                restrictConfirmTarget = post.authorId to post.authorUsername
                            },
                            onMute = { onMuteUser(post.authorId) },
                            onBlock = { onBlockUser(post.authorId) },
                            onPlayTrack = onPlayTrack,
                            onHashtagClick = onHashtagClick,
                            onMentionClick = onMentionClick
                        )
                    }

                    // Cursor pagination footer
                    item(key = "feed_footer") {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                activePage.isLoadingMore -> {
                                    CircularProgressIndicator(color = ElectricPurpleBright, modifier = Modifier.size(26.dp), strokeWidth = 2.dp)
                                }
                                activePage.hasMore -> {
                                    TextButton(
                                        onClick = {
                                            if (feedMode == HomeFeedMode.FOR_YOU) socialVm.pagination.loadForYouPosts(reset = false)
                                            else socialVm.pagination.loadFollowingPosts(reset = false)
                                        },
                                        modifier = Modifier.testTag("home_load_more_btn")
                                    ) {
                                        Text("Load more posts", color = SoftLavender)
                                    }
                                }
                                else -> {
                                    Text("You're all caught up", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    restrictConfirmTarget?.let { (targetUid, targetUsername) ->
        val alreadyRestricted = targetUid in restricted
        AlertDialog(
            onDismissRequest = { restrictConfirmTarget = null },
            containerColor = ObsidianSurface,
            title = {
                Text(
                    if (alreadyRestricted) "Unrestrict @$targetUsername?" else "Restrict @$targetUsername?",
                    color = TextPrimary
                )
            },
            text = {
                Text(
                    if (alreadyRestricted) {
                        "This removes @$targetUsername from your Restricted list. Their future comments and interactions will appear normally without blocking or unfollowing."
                    } else {
                        "Restricting limits unwanted interactions without blocking or unfollowing @$targetUsername. They won't be notified, and you can undo this anytime in Settings → Restricted Accounts."
                    },
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRestrictUser(targetUid)
                        restrictConfirmTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                    modifier = Modifier.testTag("confirm_restrict_btn")
                ) {
                    Text(if (alreadyRestricted) "Unrestrict" else "Restrict")
                }
            },
            dismissButton = {
                TextButton(onClick = { restrictConfirmTarget = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun StoriesStrip(
    myProfile: PublicProfile?,
    stories: List<Story>,
    onAddStory: () -> Unit,
    onOpenStory: (Story) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.width(72.dp).clickable(onClick = onAddStory).testTag("add_story_btn")
            ) {
                Box(modifier = Modifier.size(66.dp)) {
                    VybesAvatar(myProfile?.avatarUrl, myProfile?.displayName ?: "You", size = 64.dp, showRing = false)
                    Surface(
                        shape = CircleShape,
                        color = ElectricPurple,
                        border = BorderStroke(2.dp, Color(0xFF06060B)),
                        modifier = Modifier.size(24.dp).align(Alignment.BottomEnd)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Add, "Add story", tint = TextPrimary, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text("Your Story", style = MaterialTheme.typography.labelSmall, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        items(stories, key = { it.id }) { story ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.width(72.dp).clickable { onOpenStory(story) }
            ) {
                Box {
                    VybesAvatar(
                        imageUrl = story.authorAvatarUrl.ifBlank { story.mediaUrl },
                        displayName = story.authorName,
                        size = 66.dp,
                        showRing = true
                    )
                    if (story.audience == "CLOSE_FRIENDS") {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFF16A34A),
                            modifier = Modifier.size(20.dp).align(Alignment.TopEnd)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Star, "Close Friends", tint = Color.White, modifier = Modifier.size(12.dp))
                            }
                        }
                    }
                    if (story.attachedTrackId.isNotBlank()) {
                        Surface(
                            shape = CircleShape,
                            color = NeonCyan,
                            modifier = Modifier.size(20.dp).align(Alignment.BottomEnd)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.MusicNote, null, tint = Color.Black, modifier = Modifier.size(12.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(story.authorName.substringBefore(' '), style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@AndroidOptIn(UnstableApi::class)
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PostCard(
    post: Post,
    currentUid: String,
    isLiked: Boolean,
    isSaved: Boolean,
    isFollowing: Boolean,
    isRestricted: Boolean = false,
    isPinned: Boolean = false,
    playerState: MusicPlayerState,
    activeVideoPlayer: ExoPlayer? = null,
    isActiveVideo: Boolean = false,
    isVideoPlaying: Boolean = false,
    isVideoMuted: Boolean = true,
    isVideoBuffering: Boolean = false,
    videoError: String? = null,
    onToggleVideoPlay: () -> Unit = {},
    onToggleVideoMute: () -> Unit = {},
    onToggleLike: () -> Unit,
    onOpenComments: () -> Unit,
    onToggleSave: () -> Unit,
    onShare: () -> Unit,
    onToggleFollow: () -> Unit,
    onTogglePin: () -> Unit = {},
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onReport: () -> Unit,
    onRestrict: () -> Unit = {},
    onMute: () -> Unit,
    onBlock: () -> Unit,
    onPlayTrack: (VybesTrack) -> Unit,
    onHashtagClick: (String) -> Unit,
    onMentionClick: (String) -> Unit
) {
    val isMine = post.authorId == currentUid
    val attached = post.toAttachedTrackOrNull()
    val playingThis = attached != null && playerState.currentTrack?.trackId == attached.trackId && playerState.isPlaying
    val mediaList = post.allMediaUrls()
    var menuOpen by remember { mutableStateOf(false) }

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        shape = RoundedCornerShape(24.dp),
        containerColor = Color(0xD4100F1C),
        borderColor = GlassBorder
    ) {
        Column {
            // Author Header
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                VybesAvatar(post.authorAvatarUrl, post.authorName, size = 40.dp, showRing = attached != null)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(post.authorName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        if (isPinned) {
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.Rounded.PushPin, "Pinned post", tint = NeonCyan, modifier = Modifier.size(13.dp))
                        }
                    }
                    Text(
                        "@${post.authorUsername} • ${MediaUtils.formatRelativeTime(post.createdAt)}${if (post.edited) " (edited)" else ""}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                if (!isMine) {
                    Surface(
                        onClick = onToggleFollow,
                        shape = RoundedCornerShape(50),
                        color = if (isFollowing) ElevatedGlass else ElectricPurple.copy(alpha = 0.25f),
                        border = BorderStroke(1.dp, if (isFollowing) GlassBorder else ElectricPurpleBright)
                    ) {
                        Text(
                            text = if (isFollowing) "Following" else "Follow",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isFollowing) TextSecondary else SoftLavender,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Rounded.MoreVert, "Post options", tint = TextSecondary)
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        containerColor = ObsidianSurface
                    ) {
                        if (isMine) {
                            DropdownMenuItem(
                                text = { Text(if (isPinned) "Unpin from Profile" else "Pin to Profile", color = NeonCyan) },
                                onClick = { menuOpen = false; onTogglePin() },
                                modifier = Modifier.testTag("post_pin_menu_item")
                            )
                            DropdownMenuItem(text = { Text("Edit Post", color = TextPrimary) }, onClick = { menuOpen = false; onEdit() })
                            DropdownMenuItem(text = { Text("Delete Post", color = CoralError) }, onClick = { menuOpen = false; onDelete() })
                        } else {
                            DropdownMenuItem(text = { Text("Share to DM", color = TextPrimary) }, onClick = { menuOpen = false; onShare() })
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (isRestricted) "Unrestrict @${post.authorUsername}" else "Restrict @${post.authorUsername}",
                                        color = SoftLavender
                                    )
                                },
                                onClick = { menuOpen = false; onRestrict() },
                                modifier = Modifier.testTag("post_restrict_menu_item")
                            )
                            DropdownMenuItem(text = { Text("Mute @${post.authorUsername}", color = TextSecondary) }, onClick = { menuOpen = false; onMute() })
                            DropdownMenuItem(text = { Text("Block @${post.authorUsername}", color = CoralError) }, onClick = { menuOpen = false; onBlock() })
                            DropdownMenuItem(text = { Text("Report Post", color = CoralError) }, onClick = { menuOpen = false; onReport() })
                        }
                    }
                }
            }

            // Media Carousel or Single Photo/Video
            Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f).background(ElevatedGlass)) {
                if (post.mediaType == "VIDEO" && mediaList.size <= 1) {
                    if (isActiveVideo && activeVideoPlayer != null) {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    useController = false
                                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    player = activeVideoPlayer
                                }
                            },
                            update = { pv ->
                                if (pv.player !== activeVideoPlayer) pv.player = activeVideoPlayer
                            },
                            onRelease = { pv ->
                                pv.player = null
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black)
                                .clickable { onToggleVideoPlay() }
                        )
                    } else {
                        AsyncImage(
                            model = mediaList.firstOrNull().orEmpty(),
                            contentDescription = post.caption.ifBlank { "Video post preview" },
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable { onToggleVideoPlay() }
                        )
                    }

                    if (videoError != null && isActiveVideo) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xBB06060B))
                                .clickable { onToggleVideoPlay() },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(16.dp)
                            ) {
                                Icon(Icons.Rounded.Refresh, "Retry video", tint = NeonCyan, modifier = Modifier.size(36.dp))
                                Text(videoError, style = MaterialTheme.typography.labelMedium, color = TextPrimary, textAlign = TextAlign.Center)
                            }
                        }
                    } else if (isActiveVideo && isVideoBuffering) {
                        CircularProgressIndicator(
                            color = ElectricPurpleBright,
                            modifier = Modifier.align(Alignment.Center).size(40.dp)
                        )
                    } else if (!isActiveVideo || !isVideoPlaying) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0x99000000),
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(56.dp)
                                .clickable { onToggleVideoPlay() }
                                .testTag("post_video_play_btn")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isActiveVideo && !isVideoPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayCircle,
                                    contentDescription = if (isActiveVideo && !isVideoPlaying) "Resume video" else "Play video",
                                    tint = TextPrimary,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        }
                    }

                    // Mute/Unmute toggle (48.dp touch target)
                    IconButton(
                        onClick = onToggleVideoMute,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .clip(CircleShape)
                            .background(Color(0x8806060B))
                            .testTag("post_video_mute_btn")
                    ) {
                        Icon(
                            imageVector = if (isVideoMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = if (isVideoMuted) "Unmute video" else "Mute video",
                            tint = TextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else if (mediaList.size > 1) {
                    val pagerState = rememberPagerState(pageCount = { mediaList.size })
                    HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                        AsyncImage(
                            model = mediaList[page],
                            contentDescription = "${post.caption} (${page + 1}/${mediaList.size})",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color(0xAA06060B),
                        modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
                    ) {
                        Text(
                            "${pagerState.currentPage + 1}/${mediaList.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Row(
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (attached != null) 54.dp else 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        repeat(mediaList.size) { idx ->
                            Box(
                                modifier = Modifier
                                    .size(if (idx == pagerState.currentPage) 8.dp else 6.dp)
                                    .clip(CircleShape)
                                    .background(if (idx == pagerState.currentPage) ElectricPurpleBright else Color(0x88FFFFFF))
                            )
                        }
                    }
                } else {
                    AsyncImage(
                        model = mediaList.firstOrNull().orEmpty(),
                        contentDescription = post.caption.ifBlank { "Post media" },
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (attached != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xAA06060B))))
                            .padding(12.dp)
                    ) {
                        AttachedTrackPill(track = attached, isPlaying = playingThis, onClick = { onPlayTrack(attached) })
                    }
                }
            }

            // Action Row
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onToggleLike, modifier = Modifier.testTag("post_like_btn")) {
                    Icon(
                        imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (isLiked) "Unlike" else "Like",
                        tint = if (isLiked) NeonPink else TextPrimary
                    )
                }
                Text(MediaUtils.formatCount(post.likesCount), style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = onOpenComments, modifier = Modifier.testTag("post_comment_btn")) {
                    Icon(Icons.AutoMirrored.Rounded.Chat, "Comments", tint = TextPrimary)
                }
                Text(MediaUtils.formatCount(post.commentsCount), style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = onShare, modifier = Modifier.testTag("post_share_btn")) {
                    Icon(Icons.AutoMirrored.Rounded.Send, "Share post", tint = TextPrimary)
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onToggleSave, modifier = Modifier.testTag("post_save_btn")) {
                    Icon(
                        imageVector = if (isSaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = if (isSaved) "Unsave" else "Save",
                        tint = if (isSaved) ElectricPurpleBright else TextPrimary
                    )
                }
            }

            // Caption, Hashtags, Mentions & Tagged Users
            if (post.caption.isNotBlank() || post.hashtags.isNotEmpty() || post.mentions.isNotEmpty() || post.taggedUsernames.isNotEmpty()) {
                Column(modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
                    if (post.caption.isNotBlank()) {
                        Text("${post.authorUsername}  ${post.caption}", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    }
                    val tags = post.hashtags
                    val mentions = (post.mentions + post.taggedUsernames).distinct()
                    if (tags.isNotEmpty() || mentions.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            tags.forEach { tag ->
                                Text("#$tag", style = MaterialTheme.typography.labelSmall, color = NeonCyan, modifier = Modifier.clickable { onHashtagClick(tag) })
                            }
                            mentions.forEach { handle ->
                                Text("@$handle", style = MaterialTheme.typography.labelSmall, color = SoftLavender, modifier = Modifier.clickable { onMentionClick(handle) })
                            }
                        }
                    }
                }
            }
        }
    }
}

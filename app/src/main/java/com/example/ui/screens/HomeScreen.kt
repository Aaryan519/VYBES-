package com.example.ui.screens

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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.DynamicFeed
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.model.MusicPlayerState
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
    onMuteUser: (String) -> Unit,
    onBlockUser: (String) -> Unit,
    onPlayTrack: (VybesTrack) -> Unit,
    onOpenCreate: () -> Unit,
    onHashtagClick: (String) -> Unit,
    onMentionClick: (String) -> Unit
) {
    val postsState by socialVm.postsState.collectAsState()
    val stories by socialVm.stories.collectAsState()
    val myProfile by socialVm.myProfile.collectAsState()
    val privateUser by socialVm.privateUser.collectAsState()
    val savedIds by socialVm.savedPostIds.collectAsState()
    val followingIds by socialVm.followingIds.collectAsState()
    val unreadCount by socialVm.unreadNotificationsCount.collectAsState()

    val blocked = privateUser?.blockedUids.orEmpty().toSet()
    val muted = privateUser?.mutedUids.orEmpty().toSet()
    val visibleStories = stories.filter { story ->
        story.authorId !in blocked && (
            story.authorId == socialVm.currentUserId ||
                story.audience == "EVERYONE" ||
                (story.audience == "FOLLOWERS" && story.authorId in followingIds) ||
                (story.audience == "CLOSE_FRIENDS" && socialVm.currentUserId in privateUser?.closeFriendUids.orEmpty())
            )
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

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomPadding.calculateBottomPadding() + 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Stories Strip
            item {
                StoriesStrip(
                    myProfile = myProfile,
                    stories = visibleStories,
                    onAddStory = onAddStory,
                    onOpenStory = onOpenStory
                )
            }

            when (val ui = postsState) {
                is UiState.Loading -> item {
                    Box(modifier = Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = ElectricPurpleBright)
                    }
                }
                is UiState.Error -> item {
                    VybesEmptyState(icon = Icons.Rounded.DynamicFeed, title = "Couldn't load feed", subtitle = ui.message)
                }
                is UiState.Success -> {
                    val filtered = ui.data.filter { post ->
                        post.authorId !in blocked && post.authorId !in muted && !socialVm.containsHiddenWord(post.caption)
                    }
                    if (filtered.isEmpty()) {
                        item {
                            VybesEmptyState(
                                icon = Icons.Rounded.DynamicFeed,
                                title = "Your feed is ready",
                                subtitle = "Share your first photo carousel or video post with VYBES Music attached.",
                                actionLabel = "Create Post",
                                onAction = onOpenCreate
                            )
                        }
                    } else {
                        items(filtered, key = { it.id }) { post ->
                            val isLiked by remember(post.id) {
                                socialVm.repository.observePostLikedByMe(post.id, socialVm.currentUserId)
                            }.collectAsState(initial = false)
                            PostCard(
                                post = post,
                                currentUid = socialVm.currentUserId,
                                isLiked = isLiked,
                                isSaved = savedIds.contains(post.id),
                                isFollowing = followingIds.contains(post.authorId),
                                playerState = playerState,
                                onToggleLike = { socialVm.togglePostLike(post, isLiked) },
                                onOpenComments = { onOpenComments(post) },
                                onToggleSave = { socialVm.toggleSavePost(post.id) },
                                onShare = { onSharePost(post) },
                                onToggleFollow = { socialVm.toggleFollow(post.authorId) },
                                onEdit = { onEditPost(post) },
                                onDelete = { socialVm.deletePost(post.id) },
                                onReport = { onReportPost(post) },
                                onMute = { onMuteUser(post.authorId) },
                                onBlock = { onBlockUser(post.authorId) },
                                onPlayTrack = onPlayTrack,
                                onHashtagClick = onHashtagClick,
                                onMentionClick = onMentionClick
                            )
                        }
                    }
                }
            }
        }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PostCard(
    post: Post,
    currentUid: String,
    isLiked: Boolean,
    isSaved: Boolean,
    isFollowing: Boolean,
    playerState: MusicPlayerState,
    onToggleLike: () -> Unit,
    onOpenComments: () -> Unit,
    onToggleSave: () -> Unit,
    onShare: () -> Unit,
    onToggleFollow: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onReport: () -> Unit,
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
                    Text(post.authorName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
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
                            DropdownMenuItem(text = { Text("Edit Post", color = TextPrimary) }, onClick = { menuOpen = false; onEdit() })
                            DropdownMenuItem(text = { Text("Delete Post", color = CoralError) }, onClick = { menuOpen = false; onDelete() })
                        } else {
                            DropdownMenuItem(text = { Text("Share to DM", color = TextPrimary) }, onClick = { menuOpen = false; onShare() })
                            DropdownMenuItem(text = { Text("Mute @${post.authorUsername}", color = TextSecondary) }, onClick = { menuOpen = false; onMute() })
                            DropdownMenuItem(text = { Text("Block @${post.authorUsername}", color = CoralError) }, onClick = { menuOpen = false; onBlock() })
                            DropdownMenuItem(text = { Text("Report Post", color = CoralError) }, onClick = { menuOpen = false; onReport() })
                        }
                    }
                }
            }

            // Media Carousel or Single Photo/Video
            Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f).background(ElevatedGlass)) {
                if (mediaList.size > 1) {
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
                if (post.mediaType == "VIDEO") {
                    Surface(
                        shape = CircleShape,
                        color = Color(0x99000000),
                        modifier = Modifier.align(Alignment.Center).size(56.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.PlayCircle, "Video post", tint = TextPrimary, modifier = Modifier.size(36.dp))
                        }
                    }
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

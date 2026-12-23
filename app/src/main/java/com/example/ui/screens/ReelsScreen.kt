package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.data.model.MusicPlayerState
import com.example.data.model.Reel
import com.example.data.model.UiState
import com.example.data.model.VybesTrack
import com.example.ui.components.AttachedTrackPill
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.MidnightBlack
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonPink
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.VybesAvatar
import com.example.ui.theme.VybesEmptyState
import com.example.ui.viewmodel.SocialViewModel
import com.example.util.MediaUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ReelsScreen(
    socialVm: SocialViewModel,
    playerState: MusicPlayerState,
    bottomPadding: PaddingValues,
    onOpenComments: (Reel) -> Unit,
    onShareReel: (Reel) -> Unit,
    onReportReel: (Reel) -> Unit,
    onPlayTrack: (VybesTrack) -> Unit,
    onPauseMusicForVideo: () -> Unit,
    onOpenCreateReel: () -> Unit,
    onDismiss: (() -> Unit)? = null
) {
    if (onDismiss != null) BackHandler(onBack = onDismiss)
    val scope = rememberCoroutineScope()
    val reelsState by socialVm.reelsState.collectAsState()
    val followingIds by socialVm.followingIds.collectAsState()
    val savedReelIds by socialVm.savedReelIds.collectAsState()
    val privateUser by socialVm.privateUser.collectAsState()
    val blocked = privateUser?.blockedUids.orEmpty().toSet()

    Box(modifier = Modifier.fillMaxSize().background(MidnightBlack)) {
        when (val ui = reelsState) {
            is UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ElectricPurpleBright)
            }
            is UiState.Error -> VybesEmptyState(Icons.Rounded.VideoLibrary, "Couldn't load Reels", ui.message)
            is UiState.Success -> {
                // Lightweight recommendation ranking: prioritize followed creators and non-blocked users
                val rankedReels = remember(ui.data, followingIds, blocked) {
                    ui.data.filter { it.authorId !in blocked }
                        .sortedByDescending { (if (it.authorId in followingIds) 10 else 0) + it.likesCount.coerceAtMost(50).toInt() }
                }
                if (rankedReels.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(bottom = bottomPadding.calculateBottomPadding()), contentAlignment = Alignment.Center) {
                        VybesEmptyState(
                            icon = Icons.Rounded.VideoLibrary,
                            title = "No Reels yet",
                            subtitle = "Create the first vertical Reel with a full-length soundtrack.",
                            actionLabel = "Create Reel",
                            onAction = onOpenCreateReel
                        )
                    }
                } else {
                    val pagerState = rememberPagerState(pageCount = { rankedReels.size })
                    VerticalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                        val reel = rankedReels[page]
                        val isCurrentPage = pagerState.currentPage == page
                        val liked by remember(reel.id) { socialVm.observeReelLikedByMe(reel.id) }.collectAsState(initial = false)
                        val isSaved = savedReelIds.contains(reel.id)
                        ReelPageItem(
                            reel = reel,
                            isCurrentPage = isCurrentPage,
                            isMine = reel.authorId == socialVm.currentUserId,
                            isFollowing = followingIds.contains(reel.authorId),
                            isLiked = liked,
                            isSaved = isSaved,
                            playerState = playerState,
                            bottomInset = bottomPadding.calculateBottomPadding(),
                            onToggleLike = { socialVm.toggleReelLike(reel, liked) },
                            onToggleSave = {
                                scope.launch {
                                    socialVm.extras.toggleSaveReel(reel, isSaved)
                                        .onSuccess { socialVm.showToast(if (isSaved) "Removed from Saved Reels" else "Reel saved") }
                                }
                            },
                            onOpenComments = { onOpenComments(reel) },
                            onShare = { onShareReel(reel) },
                            onReport = { onReportReel(reel) },
                            onDelete = {
                                scope.launch {
                                    socialVm.extras.deleteReel(reel.id)
                                        .onSuccess { socialVm.showToast("Reel deleted") }
                                }
                            },
                            onToggleFollow = { socialVm.toggleFollow(reel.authorId) },
                            onPlayTrack = onPlayTrack,
                            onPauseMusicForVideo = onPauseMusicForVideo
                        )
                    }
                }
            }
        }

        // Top Bar overlay (Back + Reels title + Create Reel shortcut)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onDismiss != null) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
                }
            }
            Text("Reels", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = TextPrimary, modifier = Modifier.weight(1f).padding(start = 6.dp))
            Surface(
                onClick = onOpenCreateReel,
                shape = RoundedCornerShape(50),
                color = Color(0x88161524),
                border = BorderStroke(1.dp, GlassBorder)
            ) {
                Text("+ Create", style = MaterialTheme.typography.labelMedium, color = TextPrimary, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ReelPageItem(
    reel: Reel,
    isCurrentPage: Boolean,
    isMine: Boolean,
    isFollowing: Boolean,
    isLiked: Boolean,
    isSaved: Boolean,
    playerState: MusicPlayerState,
    bottomInset: androidx.compose.ui.unit.Dp,
    onToggleLike: () -> Unit,
    onToggleSave: () -> Unit,
    onOpenComments: () -> Unit,
    onShare: () -> Unit,
    onReport: () -> Unit,
    onDelete: () -> Unit,
    onToggleFollow: () -> Unit,
    onPlayTrack: (VybesTrack) -> Unit,
    onPauseMusicForVideo: () -> Unit
) {
    val context = LocalContext.current
    val attached = reel.toAttachedTrackOrNull()
    val playingThis = attached != null && playerState.currentTrack?.trackId == attached.trackId && playerState.isPlaying
    var isPaused by remember(reel.id) { mutableStateOf(false) }
    var isMuted by remember(reel.id) { mutableStateOf(false) }
    var progress by remember(reel.id) { mutableFloatStateOf(0f) }
    var menuOpen by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MidnightBlack)
            .clickable { isPaused = !isPaused }
    ) {
        if (reel.mediaType == "VIDEO" && isCurrentPage) {
            val videoPlayer = remember(reel.mediaUrl) {
                ExoPlayer.Builder(context).build().apply {
                    setMediaItem(MediaItem.fromUri(reel.mediaUrl))
                    repeatMode = Player.REPEAT_MODE_ONE
                    prepare()
                    playWhenReady = true
                }
            }
            LaunchedEffect(isPaused) { videoPlayer.playWhenReady = !isPaused }
            LaunchedEffect(isMuted) { videoPlayer.volume = if (isMuted) 0f else 1f }
            LaunchedEffect(videoPlayer) {
                if (attached == null) onPauseMusicForVideo()
                while (true) {
                    val dur = videoPlayer.duration
                    if (dur > 0L) progress = (videoPlayer.currentPosition.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    delay(250L)
                }
            }
            DisposableEffect(videoPlayer) { onDispose { videoPlayer.release() } }
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        player = videoPlayer
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            AsyncImage(model = reel.mediaUrl, contentDescription = reel.caption, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }

        if (isPaused && reel.mediaType == "VIDEO") {
            Surface(shape = CircleShape, color = Color(0x88000000), modifier = Modifier.align(Alignment.Center).size(64.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Pause, "Paused", tint = TextPrimary, modifier = Modifier.size(34.dp))
                }
            }
        }

        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color(0x66000000), Color.Transparent, Color.Transparent, Color(0xDD06060B)))
            )
        )

        // Right Action Column
        Column(
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 10.dp, bottom = bottomInset + 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(onClick = onToggleLike) {
                Icon(if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Like reel", tint = if (isLiked) NeonPink else TextPrimary, modifier = Modifier.size(30.dp))
            }
            Text(MediaUtils.formatCount(reel.likesCount), style = MaterialTheme.typography.labelSmall, color = TextPrimary)
            IconButton(onClick = onOpenComments) {
                Icon(Icons.AutoMirrored.Rounded.Chat, "Comment on reel", tint = TextPrimary, modifier = Modifier.size(28.dp))
            }
            Text(MediaUtils.formatCount(reel.commentsCount), style = MaterialTheme.typography.labelSmall, color = TextPrimary)
            IconButton(onClick = onToggleSave) {
                Icon(if (isSaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, "Save reel", tint = if (isSaved) ElectricPurpleBright else TextPrimary, modifier = Modifier.size(28.dp))
            }
            IconButton(onClick = onShare) {
                Icon(Icons.AutoMirrored.Rounded.Send, "Share reel", tint = TextPrimary, modifier = Modifier.size(26.dp))
            }
            if (reel.mediaType == "VIDEO") {
                IconButton(onClick = { isMuted = !isMuted }) {
                    Icon(if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, if (isMuted) "Unmute" else "Mute", tint = TextPrimary)
                }
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Rounded.MoreVert, "Reel options", tint = TextPrimary)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = ObsidianSurface) {
                    if (isMine) {
                        DropdownMenuItem(text = { Text("Delete Reel", color = CoralError) }, onClick = { menuOpen = false; onDelete() })
                    } else {
                        DropdownMenuItem(text = { Text("Report Reel", color = CoralError) }, onClick = { menuOpen = false; onReport() })
                    }
                }
            }
        }

        // Bottom Left Info & Audio Attribution
        Column(
            modifier = Modifier.align(Alignment.BottomStart).navigationBarsPadding().fillMaxWidth(0.80f).padding(start = 16.dp, bottom = bottomInset + 22.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                VybesAvatar(reel.authorAvatarUrl, reel.authorName, size = 38.dp, showRing = true)
                Spacer(Modifier.width(10.dp))
                Text("@${reel.authorUsername}", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                if (!isMine) {
                    Spacer(Modifier.width(10.dp))
                    Surface(
                        onClick = onToggleFollow,
                        shape = RoundedCornerShape(50),
                        color = if (isFollowing) Color(0x661D1A30) else ElectricPurple,
                        border = BorderStroke(1.dp, if (isFollowing) GlassBorder else ElectricPurpleBright)
                    ) {
                        Text(if (isFollowing) "Following" else "Follow", style = MaterialTheme.typography.labelSmall, color = TextPrimary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                    }
                }
            }
            if (reel.caption.isNotBlank()) {
                Text(reel.caption, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, maxLines = 3)
            }
            if (attached != null) {
                AttachedTrackPill(track = attached, isPlaying = playingThis, onClick = { onPlayTrack(attached) })
            } else if (reel.originalAudio || reel.audioLabel.isNotBlank()) {
                Surface(shape = RoundedCornerShape(50), color = Color(0x77161524), border = BorderStroke(1.dp, GlassBorder)) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.GraphicEq, null, tint = NeonCyan, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(reel.audioLabel.ifBlank { "Original audio • @${reel.authorUsername}" }, style = MaterialTheme.typography.labelSmall, color = SoftLavender)
                    }
                }
            }
        }

        if (reel.mediaType == "VIDEO" && progress > 0f) {
            LinearProgressIndicator(
                progress = { progress },
                color = ElectricPurpleBright,
                trackColor = Color(0x33FFFFFF),
                modifier = Modifier.fillMaxWidth().height(2.dp).align(Alignment.BottomCenter).navigationBarsPadding()
            )
        }
    }
}

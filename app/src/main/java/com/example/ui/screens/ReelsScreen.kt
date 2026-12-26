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
import androidx.compose.material.icons.rounded.Visibility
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.data.model.MusicPlayerState
import com.example.data.model.PaginationLogic
import com.example.data.model.Reel
import com.example.data.model.ReelSoundSummary
import com.example.data.model.UiState
import com.example.data.model.VybesTrack
import com.example.ui.components.AttachedTrackPill
import com.example.ui.components.SoundDetailSheet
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
    initialReelId: String? = null,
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
    val reelsPage by socialVm.pagination.reelsPage.state.collectAsState()
    val followingIds by socialVm.followingIds.collectAsState()
    val savedReelIds by socialVm.savedReelIds.collectAsState()
    val privateUser by socialVm.privateUser.collectAsState()
    val blocked = privateUser?.blockedUids.orEmpty().toSet()

    var activeSoundDetail by remember { mutableStateOf<ReelSoundSummary?>(null) }
    var selectedSoundReelId by remember { mutableStateOf<String?>(initialReelId) }

    LaunchedEffect(Unit) {
        if (reelsPage.items.isEmpty() && !reelsPage.isInitialLoading) {
            socialVm.pagination.loadReelsPage(reset = true)
        }
    }

    val liveReels = (reelsState as? UiState.Success)?.data.orEmpty()
    val combinedReels = remember(reelsPage.items, liveReels, followingIds, blocked) {
        PaginationLogic.mergeUniquePage(
            existing = reelsPage.items,
            incoming = liveReels,
            replaceExisting = false,
            keySelector = { it.id }
        ).filter { it.authorId !in blocked }
            .sortedByDescending { (if (it.authorId in followingIds) 10 else 0) + it.likesCount.coerceAtMost(50).toInt() }
    }

    Box(modifier = Modifier.fillMaxSize().background(MidnightBlack)) {
        when {
            reelsPage.isInitialLoading && reelsState is UiState.Loading && combinedReels.isEmpty() ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ElectricPurpleBright)
                }
            combinedReels.isEmpty() && reelsState is UiState.Error && reelsPage.error != null ->
                VybesEmptyState(Icons.Rounded.VideoLibrary, "Couldn't load Reels", reelsPage.error ?: "Unable to load Reels.")
            combinedReels.isEmpty() -> {
                Box(Modifier.fillMaxSize().padding(bottom = bottomPadding.calculateBottomPadding()), contentAlignment = Alignment.Center) {
                    VybesEmptyState(
                        icon = Icons.Rounded.VideoLibrary,
                        title = "No Reels yet",
                        subtitle = "Create the first vertical Reel with a full-length soundtrack.",
                        actionLabel = "Create Reel",
                        onAction = onOpenCreateReel
                    )
                }
            }
            else -> {
                val targetId = selectedSoundReelId ?: initialReelId
                val targetIdx = remember(targetId, combinedReels) {
                    if (targetId.isNullOrBlank()) 0
                    else combinedReels.indexOfFirst { it.id == targetId }.takeIf { it >= 0 } ?: -1
                }
                LaunchedEffect(targetId, targetIdx) {
                    if (!targetId.isNullOrBlank() && targetIdx < 0) {
                        socialVm.showToast("That Reel is no longer available.")
                    }
                }
                val pagerState = rememberPagerState(
                    initialPage = targetIdx.coerceAtLeast(0),
                    pageCount = { combinedReels.size }
                )
                LaunchedEffect(targetId, combinedReels) {
                    if (!targetId.isNullOrBlank()) {
                        val idx = combinedReels.indexOfFirst { it.id == targetId }
                        if (idx >= 0 && idx != pagerState.currentPage) {
                            pagerState.scrollToPage(idx)
                        }
                    }
                }
                // Load next cursor page when approaching end of VerticalPager.
                LaunchedEffect(pagerState.currentPage, combinedReels.size, reelsPage.hasMore, reelsPage.isLoadingMore) {
                    if (combinedReels.isNotEmpty() && pagerState.currentPage >= combinedReels.size - 2 && reelsPage.hasMore && !reelsPage.isLoadingMore) {
                        socialVm.pagination.loadReelsPage(reset = false)
                    }
                }
                VerticalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                    val reel = combinedReels[page]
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
                        onRecordView = { elapsedMs -> socialVm.recordReelViewIfEligible(reel, elapsedMs) },
                        onOpenSoundDetail = {
                            PaginationLogic.buildReelSoundSummary(reel)?.let { activeSoundDetail = it }
                        },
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

        activeSoundDetail?.let { sound ->
            SoundDetailSheet(
                sound = sound,
                socialVm = socialVm,
                onPlayTrack = onPlayTrack,
                onSelectReel = { selectedSoundReelId = it.id },
                onDismiss = { activeSoundDetail = null }
            )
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
    onRecordView: (Long) -> Unit = {},
    onOpenSoundDetail: () -> Unit = {},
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

    // Deduplicated, playback-threshold Reel view tracking (minimum 2s active viewing).
    LaunchedEffect(reel.id, isCurrentPage, isPaused) {
        if (isCurrentPage && !isPaused) {
            delay(PaginationLogic.REEL_VIEW_MIN_PLAYBACK_MS)
            onRecordView(PaginationLogic.REEL_VIEW_MIN_PLAYBACK_MS)
        }
    }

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
            val lifecycleOwner = LocalLifecycleOwner.current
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
            DisposableEffect(lifecycleOwner, videoPlayer) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                        isPaused = true
                        videoPlayer.playWhenReady = false
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    videoPlayer.release()
                }
            }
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
            if (reel.viewsCount > 0L) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Visibility, null, tint = SoftLavender, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("${MediaUtils.formatCount(reel.viewsCount)} views", style = MaterialTheme.typography.labelSmall, color = SoftLavender)
                }
            }
            if (attached != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AttachedTrackPill(track = attached, isPlaying = playingThis, onClick = { onPlayTrack(attached) })
                    Surface(
                        onClick = onOpenSoundDetail,
                        shape = RoundedCornerShape(50),
                        color = Color(0x88161524),
                        border = BorderStroke(1.dp, GlassBorder)
                    ) {
                        Text(
                            "Sound",
                            style = MaterialTheme.typography.labelSmall,
                            color = NeonCyan,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            } else if (reel.originalAudio || reel.audioLabel.isNotBlank()) {
                Surface(
                    onClick = onOpenSoundDetail,
                    shape = RoundedCornerShape(50),
                    color = Color(0x77161524),
                    border = BorderStroke(1.dp, GlassBorder)
                ) {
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

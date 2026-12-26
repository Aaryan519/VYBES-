package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.model.MusicPlayerState
import com.example.data.model.Post
import com.example.data.model.VybesTrack
import com.example.ui.screens.PostCard
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.MidnightBlack
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.SocialViewModel
import com.example.util.SingleActiveVideoState

/**
 * Full-screen Post Detail view used when opening a Post from Explore or Notifications.
 * Reuses PostCard with real ExoPlayer video playback, likes, comments, saves, and safety actions.
 */
@Composable
fun PostDetailOverlay(
    post: Post,
    socialVm: SocialViewModel,
    playerState: MusicPlayerState,
    onOpenComments: (Post) -> Unit,
    onEditPost: (Post) -> Unit,
    onReportPost: (Post) -> Unit,
    onSharePost: (Post) -> Unit,
    onRestrictUser: (String) -> Unit,
    onMuteUser: (String) -> Unit,
    onBlockUser: (String) -> Unit,
    onPlayTrack: (VybesTrack) -> Unit,
    onPauseMusicForVideo: () -> Unit,
    onHashtagClick: (String) -> Unit,
    onMentionClick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val savedIds by socialVm.savedPostIds.collectAsState()
    val followingIds by socialVm.followingIds.collectAsState()
    val privateUser by socialVm.privateUser.collectAsState()
    val isLiked by remember(post.id) {
        socialVm.repository.observePostLikedByMe(post.id, socialVm.currentUserId)
    }.collectAsState(initial = false)
    val restricted = privateUser?.restrictedUids.orEmpty().toSet()

    var showRestrictConfirm by remember { mutableStateOf(false) }
    var videoState by remember(post.id) { mutableStateOf(SingleActiveVideoState()) }
    var videoPlayer by remember(post.id) { mutableStateOf<ExoPlayer?>(null) }

    DisposableEffect(lifecycleOwner, post.id) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                videoState = videoState.pause()
                videoPlayer?.playWhenReady = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            videoPlayer?.release()
            videoPlayer = null
        }
    }

    LaunchedEffect(videoState.activePostId, videoState.isPlaying, videoState.isMuted) {
        val active = videoState.activePostId == post.id
        if (!active || post.mediaType != "VIDEO") return@LaunchedEffect
        val url = post.mediaUrl.takeIf { it.isNotBlank() } ?: run {
            videoState = videoState.onError("Video source is unavailable.")
            return@LaunchedEffect
        }
        val player = videoPlayer ?: ExoPlayer.Builder(context).build().also { built ->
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
            built.setMediaItem(MediaItem.fromUri(url))
            built.prepare()
            videoPlayer = built
        }
        player.volume = if (videoState.isMuted) 0f else 1f
        player.playWhenReady = videoState.isPlaying
        if (videoState.isPlaying && !videoState.isMuted) {
            onPauseMusicForVideo()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MidnightBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onDismiss) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
            }
            Text("Post", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val isActive = videoState.activePostId == post.id
                PostCard(
                    post = post,
                    currentUid = socialVm.currentUserId,
                    isLiked = isLiked,
                    isSaved = savedIds.contains(post.id),
                    isFollowing = followingIds.contains(post.authorId),
                    isRestricted = post.authorId in restricted,
                    playerState = playerState,
                    activeVideoPlayer = if (isActive) videoPlayer else null,
                    isActiveVideo = isActive,
                    isVideoPlaying = isActive && videoState.isPlaying,
                    isVideoMuted = videoState.isMuted,
                    isVideoBuffering = isActive && videoState.isBuffering,
                    videoError = if (isActive) videoState.errorMessage else null,
                    onToggleVideoPlay = {
                        if (post.mediaType == "VIDEO") {
                            if (videoState.errorMessage != null) {
                                videoPlayer?.release()
                                videoPlayer = null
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
                    onEdit = { onEditPost(post) },
                    onDelete = {
                        socialVm.deletePost(post.id)
                        onDismiss()
                    },
                    onReport = { onReportPost(post) },
                    onRestrict = { showRestrictConfirm = true },
                    onMute = { onMuteUser(post.authorId) },
                    onBlock = {
                        onBlockUser(post.authorId)
                        onDismiss()
                    },
                    onPlayTrack = onPlayTrack,
                    onHashtagClick = { tag ->
                        onDismiss()
                        onHashtagClick(tag)
                    },
                    onMentionClick = { handle ->
                        onDismiss()
                        onMentionClick(handle)
                    }
                )
            }
        }
    }

    if (showRestrictConfirm) {
        val alreadyRestricted = post.authorId in restricted
        AlertDialog(
            onDismissRequest = { showRestrictConfirm = false },
            containerColor = ObsidianSurface,
            title = {
                Text(
                    if (alreadyRestricted) "Unrestrict @${post.authorUsername}?" else "Restrict @${post.authorUsername}?",
                    color = TextPrimary
                )
            },
            text = {
                Text(
                    if (alreadyRestricted) {
                        "This removes @${post.authorUsername} from your Restricted list without blocking or unfollowing."
                    } else {
                        "Restricting limits unwanted interactions without blocking or unfollowing @${post.authorUsername}."
                    },
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRestrictUser(post.authorId)
                        showRestrictConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)
                ) {
                    Text(if (alreadyRestricted) "Unrestrict" else "Restrict")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRestrictConfirm = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

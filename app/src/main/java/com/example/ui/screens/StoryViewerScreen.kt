package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.data.model.Story
import com.example.data.model.StoryViewer
import com.example.data.model.VybesTrack
import com.example.ui.components.AttachedTrackPill
import com.example.ui.components.CreateHighlightDialog
import com.example.ui.components.vybesTextFieldColors
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.MidnightBlack
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VybesAvatar
import com.example.ui.viewmodel.SocialViewModel
import com.example.util.MediaUtils
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoryViewerScreen(
    story: Story,
    socialVm: SocialViewModel,
    isPlayingAttached: Boolean,
    onPlayAttached: (VybesTrack) -> Unit,
    onPauseMusicForVideo: () -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isMine = story.authorId == socialVm.currentUserId
    var replyText by remember { mutableStateOf("") }
    var showViewers by remember { mutableStateOf(false) }
    var showHighlightDialog by remember { mutableStateOf(false) }
    val viewers by remember(story.id, isMine) {
        socialVm.extras.observeStoryViewers(story.id)
    }.collectAsState(initial = emptyList())
    val reactions by remember(story.id, isMine) {
        socialVm.extras.observeStoryReactions(story.id)
    }.collectAsState(initial = emptyList())

    LaunchedEffect(story.id) {
        if (!isMine) {
            socialVm.extras.recordStoryView(story, socialVm.currentProfileFallback())
        }
    }

    val remainingHours = ((story.expiresAtMs - System.currentTimeMillis()) / 3_600_000L).coerceAtLeast(0L)

    Box(modifier = Modifier.fillMaxSize().background(MidnightBlack)) {
        if (story.mediaType == "VIDEO") {
            val player = remember(story.mediaUrl) {
                ExoPlayer.Builder(context).build().apply {
                    setMediaItem(MediaItem.fromUri(story.mediaUrl))
                    repeatMode = Player.REPEAT_MODE_ONE
                    prepare()
                    playWhenReady = true
                }
            }
            LaunchedEffect(Unit) {
                if (story.attachedTrackId.isBlank()) onPauseMusicForVideo()
            }
            DisposableEffect(player) { onDispose { player.release() } }
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        this.player = player
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            AsyncImage(
                model = story.mediaUrl,
                contentDescription = story.caption,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent, Color(0xCC000000))))
        )

        // Top Bar
        Column(modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color(0x44FFFFFF), RoundedCornerShape(50))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.65f)
                        .height(3.dp)
                        .background(ElectricPurpleBright, RoundedCornerShape(50))
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                VybesAvatar(story.authorAvatarUrl, story.authorName, size = 40.dp, showRing = true)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(story.authorName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        if (story.audience == "CLOSE_FRIENDS") {
                            Surface(shape = RoundedCornerShape(50), color = Color(0xFF16A34A)) {
                                Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Star, null, tint = Color.White, modifier = Modifier.size(10.dp))
                                    Spacer(Modifier.width(2.dp))
                                    Text("Close Friends", fontSize = 9.sp, color = Color.White, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    Text(
                        "${MediaUtils.formatRelativeTime(story.createdAt)} • ${remainingHours}h left",
                        style = MaterialTheme.typography.labelSmall,
                        color = SoftLavender
                    )
                }
                if (isMine) {
                    IconButton(onClick = { showHighlightDialog = true }) {
                        Icon(Icons.Rounded.AutoAwesome, "Save to Highlight", tint = NeonCyan)
                    }
                    IconButton(onClick = {
                        scope.launch {
                            socialVm.extras.deleteStory(story.id)
                                .onSuccess {
                                    socialVm.showToast("Story deleted")
                                    onDismiss()
                                }
                        }
                    }) {
                        Icon(Icons.Rounded.DeleteOutline, "Delete story", tint = CoralError)
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "Close story", tint = TextPrimary)
                }
            }
        }

        // Bottom Controls
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            story.toAttachedTrackOrNull()?.let { attached ->
                AttachedTrackPill(
                    track = attached,
                    isPlaying = isPlayingAttached,
                    onClick = { onPlayAttached(attached) }
                )
            }
            if (story.caption.isNotBlank()) {
                Text(story.caption, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
            }

            if (isMine) {
                Surface(
                    onClick = { showViewers = true },
                    shape = RoundedCornerShape(50),
                    color = Color(0x88161524),
                    border = BorderStroke(1.dp, GlassBorder),
                    modifier = Modifier.testTag("story_viewers_btn")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.Visibility, null, tint = SoftLavender, modifier = Modifier.size(18.dp))
                        Text(
                            "${maxOf(story.viewersCount, viewers.size.toLong())} viewers • ${reactions.size} reactions",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextPrimary
                        )
                    }
                }
            } else {
                // Quick Emoji Reactions
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf("❤️", "🔥", "😍", "👏", "🎵").forEach { emoji ->
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color(0x66161524),
                            border = BorderStroke(0.5.dp, GlassBorder),
                            modifier = Modifier.clickable {
                                scope.launch {
                                    socialVm.extras.reactToStory(story, socialVm.currentProfileFallback(), emoji)
                                        .onSuccess { socialVm.showToast("Reacted $emoji") }
                                }
                            }
                        ) {
                            Text(emoji, fontSize = 18.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                    }
                }

                // Reply to Story (routed into Direct Messages)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = replyText,
                        onValueChange = { replyText = it },
                        placeholder = { Text("Reply to ${story.authorName.substringBefore(' ')}...") },
                        singleLine = true,
                        shape = RoundedCornerShape(50),
                        colors = vybesTextFieldColors(),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(onClick = {
                        val msg = replyText.trim()
                        if (msg.isNotBlank()) {
                            replyText = ""
                            scope.launch {
                                val me = socialVm.currentProfileFallback()
                                val authorProfile = socialVm.allProfiles.value.firstOrNull { it.userId == story.authorId }
                                    ?: com.example.data.model.PublicProfile(
                                        userId = story.authorId,
                                        displayName = story.authorName,
                                        avatarUrl = story.authorAvatarUrl
                                    )
                                socialVm.repository.createOrOpenDirectChat(me, authorProfile).onSuccess { convId ->
                                    val tempConv = com.example.data.model.Conversation(
                                        id = convId,
                                        memberUids = listOf(socialVm.currentUserId, story.authorId).sorted()
                                    )
                                    socialVm.extras.sendRichMessage(
                                        conversation = tempConv,
                                        sender = me,
                                        text = msg,
                                        messageType = "STORY_REPLY"
                                    ).onSuccess { socialVm.showToast("Reply sent to DM!") }
                                }
                            }
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.Send, "Send reply", tint = ElectricPurpleBright)
                    }
                }
            }
        }
    }

    if (showViewers) {
        ModalBottomSheet(
            onDismissRequest = { showViewers = false },
            containerColor = ObsidianSurface,
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
            ) {
                Text("Story Viewers (${viewers.size})", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Spacer(Modifier.height(10.dp))
                if (viewers.isEmpty()) {
                    Text("No viewers yet.", color = TextSecondary)
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(viewers, key = { it.userId }) { v ->
                            StoryViewerRow(v, reactions.firstOrNull { it.userId == v.userId }?.emoji)
                        }
                    }
                }
            }
        }
    }

    if (showHighlightDialog) {
        CreateHighlightDialog(
            defaultCoverUrl = story.mediaUrl,
            onCreate = { title, cover ->
                scope.launch {
                    socialVm.extras.createHighlight(title, cover, listOf(story.mediaUrl), listOf(story.caption))
                        .onSuccess { socialVm.showToast("Added to \"$title\" highlight") }
                        .onFailure { socialVm.showToast(it.localizedMessage ?: "Failed to save highlight") }
                }
            },
            onDismiss = { showHighlightDialog = false }
        )
    }
}

@Composable
private fun StoryViewerRow(viewer: StoryViewer, reactionEmoji: String?) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        VybesAvatar(viewer.avatarUrl, viewer.displayName, size = 40.dp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(viewer.displayName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            if (viewer.username.isNotBlank()) {
                Text("@${viewer.username}", style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
        }
        if (!reactionEmoji.isNullOrBlank()) {
            Text(reactionEmoji, fontSize = 20.sp)
        }
    }
}

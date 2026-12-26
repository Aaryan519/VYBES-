package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn as AndroidOptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Forward
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults.SecondaryIndicator
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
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
import com.example.call.CallInitiationGuard
import com.example.data.firebase.VybesStorageRepository
import com.example.data.firebase.VybesStorageRules
import com.example.data.firebase.VybesStorageRules.MediaCategory
import com.example.data.model.CallType
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import com.example.data.model.PaginationLogic
import com.example.data.model.PublicProfile
import com.example.data.model.VybesTrack
import com.example.ui.components.NotesStripSection
import com.example.ui.components.ReportDialog
import com.example.ui.components.vybesTextFieldColors
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.MidnightBlack
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VybesAvatar
import com.example.ui.theme.VybesEmptyState
import com.example.ui.viewmodel.SocialViewModel
import com.example.util.MediaUtils
import com.example.util.SingleActiveVoiceNoteState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun MessagesScreen(
    socialVm: SocialViewModel,
    initialConversationId: String? = null,
    onPlayTrack: (VybesTrack) -> Unit,
    onOpenPlaylist: (String, String) -> Unit = { _, _ -> },
    onOpenChannels: () -> Unit = {},
    onOpenCallHistory: (() -> Unit)? = null,
    onStartCall: ((conversation: Conversation, callType: CallType, peerName: String, peerUsername: String, peerAvatarUrl: String) -> Unit)? = null,
    onPauseMusicForMedia: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val conversations by socialVm.conversations.collectAsState()
    val profiles by socialVm.allProfiles.collectAsState()
    val privateUser by socialVm.privateUser.collectAsState()
    val rawNotes by socialVm.activeNotes.collectAsState()
    val notesPage by socialVm.pagination.publicNotes.state.collectAsState()
    val recentlyPlayed by socialVm.recentlyPlayed.collectAsState()
    val likedTracks by socialVm.likedTracks.collectAsState()
    LaunchedEffect(Unit) {
        if (notesPage.items.isEmpty() && !notesPage.isInitialLoading) {
            socialVm.pagination.loadPublicNotes(reset = true)
        }
    }
    val blocked = privateUser?.blockedUids.orEmpty().toSet()
    val mergedNotes = remember(notesPage.items, rawNotes) {
        PaginationLogic.mergeUniquePage(
            existing = notesPage.items,
            incoming = rawNotes,
            replaceExisting = false,
            keySelector = { it.id }
        )
    }
    val visibleNotes = remember(mergedNotes, blocked, socialVm.currentUserId) {
        mergedNotes.filter { note ->
            note.userId == socialVm.currentUserId || note.userId !in blocked
        }
    }
    val availableNoteTracks = remember(recentlyPlayed, likedTracks) {
        (recentlyPlayed + likedTracks)
            .map { it.toVybesTrack() }
            .distinctBy { it.trackId }
            .take(12)
    }

    var activeConvId by remember(initialConversationId) { mutableStateOf(initialConversationId) }
    var showGroupBuilder by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) } // 0 Chats, 1 Requests

    val activeConversation = conversations.firstOrNull { it.id == activeConvId }
    val requests = conversations.filter { it.isPendingRequestFor(socialVm.currentUserId) }
    val accepted = conversations.filter { !it.isPendingRequestFor(socialVm.currentUserId) && it.requestStatus != "DECLINED" }

    BackHandler {
        when {
            showGroupBuilder -> showGroupBuilder = false
            activeConvId != null -> activeConvId = null
            else -> onDismiss()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MidnightBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        when {
            showGroupBuilder -> GroupChatBuilder(
                profiles = profiles.filter { it.userId != socialVm.currentUserId && it.userId !in blocked },
                onBack = { showGroupBuilder = false },
                onCreate = { groupName, members ->
                    scope.launch {
                        socialVm.repository.createGroupChat(socialVm.currentProfileFallback(), members, groupName)
                            .onSuccess { convId ->
                                showGroupBuilder = false
                                activeConvId = convId
                            }.onFailure {
                                socialVm.showToast(it.localizedMessage ?: "Failed to create group")
                            }
                    }
                }
            )
            activeConversation != null -> ChatThreadView(
                conversation = activeConversation,
                profiles = profiles,
                socialVm = socialVm,
                onBack = { activeConvId = null },
                onPlayTrack = onPlayTrack,
                onOpenPlaylist = onOpenPlaylist,
                onStartCall = onStartCall,
                onPauseMusicForMedia = onPauseMusicForMedia
            )
            else -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
                    }
                    Text("Messages", style = MaterialTheme.typography.headlineMedium, color = TextPrimary, modifier = Modifier.weight(1f))
                    if (onOpenCallHistory != null) {
                        IconButton(onClick = onOpenCallHistory, modifier = Modifier.testTag("messages_call_history_btn")) {
                            Icon(Icons.Rounded.History, "Call history", tint = SoftLavender)
                        }
                    }
                    IconButton(onClick = onOpenChannels, modifier = Modifier.testTag("messages_channels_btn")) {
                        Icon(Icons.Rounded.Campaign, "Broadcast Channels", tint = NeonCyan)
                    }
                    IconButton(onClick = { showGroupBuilder = true }) {
                        Icon(Icons.Rounded.GroupAdd, "New group chat", tint = SoftLavender)
                    }
                }

                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = Color.Transparent,
                    contentColor = TextPrimary,
                    indicator = { positions ->
                        SecondaryIndicator(Modifier.tabIndicatorOffset(positions[selectedTab]), color = ElectricPurpleBright)
                    },
                    divider = {}
                ) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Chats (${accepted.size})") })
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Requests (${requests.size})") })
                }

                val shownList = if (selectedTab == 0) accepted else requests

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (selectedTab == 0) {
                        item(key = "notes_strip") {
                            NotesStripSection(
                                myProfile = socialVm.currentProfileFallback(),
                                notes = visibleNotes,
                                availableTracks = availableNoteTracks,
                                onPublishNote = { text, emoji, audience, track ->
                                    scope.launch {
                                        socialVm.notesRepo.publishNote(
                                            author = socialVm.currentProfileFallback(),
                                            text = text,
                                            emoji = emoji,
                                            audience = audience,
                                            attachedTrack = track,
                                            closeFriendUids = privateUser?.closeFriendUids.orEmpty()
                                        ).onSuccess {
                                            socialVm.showToast("Note shared for 24 hours")
                                        }.onFailure {
                                            socialVm.showToast(it.localizedMessage ?: "Couldn't publish Note")
                                        }
                                    }
                                },
                                onDeleteMyNote = {
                                    scope.launch {
                                        socialVm.notesRepo.deleteMyNote()
                                            .onSuccess { socialVm.showToast("Note deleted") }
                                            .onFailure { socialVm.showToast(it.localizedMessage ?: "Couldn't delete Note") }
                                    }
                                },
                                onToggleLikeNote = { note ->
                                    scope.launch {
                                        socialVm.notesRepo.toggleLikeNote(note, socialVm.currentProfileFallback())
                                            .onFailure { socialVm.showToast(it.localizedMessage ?: "Couldn't like Note") }
                                    }
                                },
                                onReplyToNote = { note, replyText ->
                                    scope.launch {
                                        val otherProfile = profiles.firstOrNull { it.userId == note.userId }
                                            ?: PublicProfile(
                                                userId = note.userId,
                                                displayName = note.authorName,
                                                username = note.authorUsername,
                                                avatarUrl = note.authorAvatarUrl
                                            )
                                        socialVm.notesRepo.replyToNote(
                                            note = note,
                                            myProfile = socialVm.currentProfileFallback(),
                                            otherProfile = otherProfile,
                                            replyText = replyText
                                        ).onSuccess { convId ->
                                            activeConvId = convId
                                        }.onFailure {
                                            socialVm.showToast(it.localizedMessage ?: "Couldn't send reply")
                                        }
                                    }
                                },
                                onPlayTrack = onPlayTrack
                            )
                        }
                    }

                    if (shownList.isEmpty()) {
                        item {
                            VybesEmptyState(
                                icon = Icons.AutoMirrored.Rounded.Chat,
                                title = if (selectedTab == 0) "No conversations yet" else "No message requests",
                                subtitle = if (selectedTab == 0) "Start a DM with any creator below or build a group vibe chat."
                                else "Requests from people outside your network appear here."
                            )
                        }
                    } else {
                        items(shownList, key = { it.id }) { conv ->
                            val otherUid = conv.memberUids.firstOrNull { it != socialVm.currentUserId }
                            val otherProfile = profiles.firstOrNull { it.userId == otherUid }
                            val isOnline = otherProfile?.onlineStatus == true && !conv.groupChat
                            LiquidGlassCard(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                onClick = { activeConvId = conv.id }
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box {
                                            VybesAvatar(conv.displayAvatar(socialVm.currentUserId), conv.displayTitle(socialVm.currentUserId), size = 48.dp, showRing = conv.groupChat)
                                            if (isOnline) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(12.dp)
                                                        .align(Alignment.BottomEnd)
                                                        .clip(CircleShape)
                                                        .background(Color(0xFF22C55E))
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(conv.displayTitle(socialVm.currentUserId), style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                            Text(conv.lastMessage, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Text(MediaUtils.formatRelativeTime(conv.updatedAt), style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                    }
                                    if (selectedTab == 1) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = { scope.launch { socialVm.extras.respondToMessageRequest(conv.id, true) } },
                                                colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                                                modifier = Modifier.weight(1f)
                                            ) { Text("Accept") }
                                            Surface(
                                                onClick = { scope.launch { socialVm.extras.respondToMessageRequest(conv.id, false) } },
                                                shape = RoundedCornerShape(50),
                                                color = ElevatedGlass,
                                                border = BorderStroke(1.dp, CoralError.copy(alpha = 0.5f)),
                                                modifier = Modifier.weight(1f).height(40.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) { Text("Decline", color = CoralError, style = MaterialTheme.typography.labelLarge) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (selectedTab == 0) {
                        val others = profiles.filter { it.userId != socialVm.currentUserId && it.userId !in blocked }
                        if (others.isNotEmpty()) {
                            item {
                                Spacer(Modifier.height(10.dp))
                                Text("Start a Direct Message", style = MaterialTheme.typography.titleSmall, color = SoftLavender)
                            }
                            items(others, key = { "dm_${it.userId}" }) { profile ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable {
                                            scope.launch {
                                                socialVm.repository.createOrOpenDirectChat(socialVm.currentProfileFallback(), profile)
                                                    .onSuccess { convId -> activeConvId = convId }
                                            }
                                        }
                                        .padding(vertical = 8.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    VybesAvatar(profile.avatarUrl, profile.displayName, size = 42.dp)
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(profile.displayName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                        Text("@${profile.username}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                    }
                                    Text("Message", style = MaterialTheme.typography.labelSmall, color = ElectricPurpleBright)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatThreadView(
    conversation: Conversation,
    profiles: List<PublicProfile>,
    socialVm: SocialViewModel,
    onBack: () -> Unit,
    onPlayTrack: (VybesTrack) -> Unit,
    onOpenPlaylist: (String, String) -> Unit,
    onStartCall: ((conversation: Conversation, callType: CallType, peerName: String, peerUsername: String, peerAvatarUrl: String) -> Unit)? = null,
    onPauseMusicForMedia: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val messages by remember(conversation.id) { socialVm.observeMessages(conversation.id) }.collectAsState(initial = emptyList())
    val conversations by socialVm.conversations.collectAsState()
    val privateUser by socialVm.privateUser.collectAsState()
    val myProfile by socialVm.myProfile.collectAsState()
    val followingIds by socialVm.followingIds.collectAsState()

    val storageRepo = remember(context) { VybesStorageRepository(context) }
    var draft by remember { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<ChatMessage?>(null) }
    var forwardTarget by remember { mutableStateOf<ChatMessage?>(null) }
    var isForwarding by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var showReport by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var recordStartMs by remember { mutableLongStateOf(0L) }
    var activeRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var voiceFile by remember { mutableStateOf<File?>(null) }
    var uploadProgress by remember { mutableStateOf<Float?>(null) }
    var activeUploadJob by remember { mutableStateOf<Job?>(null) }
    var fullScreenVideoUrl by remember { mutableStateOf<String?>(null) }

    // Single-active async Media3 ExoPlayer for DM voice notes (replaces synchronous MediaPlayer.prepare())
    var voiceState by remember { mutableStateOf(SingleActiveVoiceNoteState()) }
    var voicePlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var activeVoiceUrl by remember { mutableStateOf<String?>(null) }

    val otherUid = conversation.memberUids.firstOrNull { it != socialVm.currentUserId }
    val otherProfile = profiles.firstOrNull { it.userId == otherUid }
    val otherTyping = conversation.typingUids.any { it != socialVm.currentUserId }

    LaunchedEffect(conversation.id, messages.size) {
        socialVm.extras.markConversationRead(conversation)
    }

    LaunchedEffect(draft.isNotEmpty()) {
        socialVm.extras.setTypingStatus(conversation, draft.isNotEmpty())
    }

    // Progress polling while a voice note is playing
    LaunchedEffect(voiceState.activeMessageId, voiceState.isPlaying) {
        val player = voicePlayer ?: return@LaunchedEffect
        while (voiceState.activeMessageId != null && voiceState.isPlaying) {
            val pos = player.currentPosition.coerceAtLeast(0L)
            val dur = player.duration.coerceAtLeast(0L)
            voiceState = voiceState.onProgress(pos, dur)
            delay(150L)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                voicePlayer?.playWhenReady = false
                if (voiceState.isPlaying) {
                    voiceState = voiceState.copy(isPlaying = false, isBuffering = false)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { activeRecorder?.release() }
            voicePlayer?.release()
            voicePlayer = null
            activeVoiceUrl = null
            scope.launch { socialVm.extras.setTypingStatus(conversation, false) }
        }
    }

    fun toggleVoiceNote(msg: ChatMessage) {
        if (msg.mediaUrl.isBlank()) {
            voiceState = SingleActiveVoiceNoteState(
                activeMessageId = msg.id,
                errorMessage = "Audio file is unavailable."
            )
            socialVm.showToast("Audio file is unavailable.")
            return
        }
        val wasSame = voiceState.activeMessageId == msg.id && voiceState.errorMessage == null
        val next = voiceState.toggle(msg.id, msg.voiceDurationMs)
        voiceState = next

        val player = voicePlayer ?: ExoPlayer.Builder(context).build().also { built ->
            built.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    when (playbackState) {
                        Player.STATE_BUFFERING -> voiceState = voiceState.copy(isBuffering = true)
                        Player.STATE_READY -> voiceState = voiceState.copy(
                            isBuffering = false,
                            errorMessage = null,
                            durationMs = built.duration.takeIf { it > 0L } ?: voiceState.durationMs
                        )
                        Player.STATE_ENDED -> {
                            built.seekTo(0L)
                            built.playWhenReady = false
                            voiceState = voiceState.onCompleted()
                        }
                        else -> Unit
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    voiceState = voiceState.onError("Couldn't play voice note.")
                    socialVm.showToast("Couldn't play voice note.")
                }
            })
            voicePlayer = built
        }

        if (!wasSame || activeVoiceUrl != msg.mediaUrl) {
            onPauseMusicForMedia()
            activeVoiceUrl = msg.mediaUrl
            player.setMediaItem(MediaItem.fromUri(msg.mediaUrl))
            player.prepare()
            player.playWhenReady = true
        } else {
            if (next.isPlaying) onPauseMusicForMedia()
            player.playWhenReady = next.isPlaying
        }
    }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val (mime, size) = storageRepo.inspectUri(uri)
            val isVideo = mime.startsWith("video/")
            val valid = VybesStorageRules.validateUploadSpec(MediaCategory.MESSAGE, mime, size.coerceAtLeast(0L))
            if (valid.isFailure) {
                socialVm.showToast(valid.exceptionOrNull()?.message ?: "Selected media is not supported")
                return@rememberLauncherForActivityResult
            }
            val currentReply = replyTarget
            val job = scope.launch {
                uploadProgress = 0f
                try {
                    val uploaded = storageRepo.uploadAndAwait(
                        uri = uri,
                        category = MediaCategory.MESSAGE,
                        targetId = conversation.id,
                        explicitMimeType = valid.getOrNull(),
                        onProgress = { uploadProgress = it }
                    ).getOrElse { err ->
                        socialVm.showToast(err.message ?: "Failed to upload attachment")
                        return@launch
                    }
                    socialVm.extras.sendRichMessage(
                        conversation = conversation,
                        sender = socialVm.currentProfileFallback(),
                        text = if (isVideo) "Shared a video" else "",
                        messageType = if (isVideo) "VIDEO" else "IMAGE",
                        mediaUrl = uploaded.downloadUrl,
                        mediaType = if (isVideo) "VIDEO" else "IMAGE",
                        replyTo = currentReply
                    ).onSuccess {
                        replyTarget = null
                    }.onFailure { err ->
                        storageRepo.deleteObject(uploaded.storagePath)
                        socialVm.showToast(err.localizedMessage ?: "Could not send attachment")
                    }
                } catch (e: CancellationException) {
                    throw e
                } finally {
                    uploadProgress = null
                    activeUploadJob = null
                }
            }
            activeUploadJob = job
        }
    }

    fun startVoiceRecording() {
        runCatching {
            val file = File(context.cacheDir, "vybes_voice_${System.currentTimeMillis()}.m4a")
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(20000)
                setAudioSamplingRate(16000)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            voiceFile = file
            activeRecorder = recorder
            recordStartMs = System.currentTimeMillis()
            isRecording = true
        }.onFailure {
            socialVm.showToast("Could not start microphone recording")
        }
    }

    fun stopAndSendVoice() {
        val rec = activeRecorder ?: return
        val file = voiceFile
        val durationMs = (System.currentTimeMillis() - recordStartMs).coerceAtLeast(500L)
        activeRecorder = null
        isRecording = false
        runCatching { rec.stop() }
        runCatching { rec.release() }
        if (file != null && file.exists()) {
            val valid = VybesStorageRules.validateUploadSpec(MediaCategory.MESSAGE, "audio/mp4", file.length())
            if (valid.isFailure) {
                socialVm.showToast(valid.exceptionOrNull()?.message ?: "Voice note exceeds upload limit")
                file.delete()
                return
            }
            val currentReply = replyTarget
            val job = scope.launch {
                uploadProgress = 0f
                try {
                    var uploaded: VybesStorageRules.UploadedMedia? = null
                    storageRepo.uploadFile(
                        file = file,
                        category = MediaCategory.MESSAGE,
                        contentType = "audio/mp4",
                        targetId = conversation.id
                    ).collect { event ->
                        when (event) {
                            is VybesStorageRules.VybesUploadEvent.Progress -> uploadProgress = event.fraction
                            is VybesStorageRules.VybesUploadEvent.Completed -> uploaded = event.media
                            VybesStorageRules.VybesUploadEvent.Cancelled -> {
                                socialVm.showToast("Voice note upload cancelled")
                            }
                            is VybesStorageRules.VybesUploadEvent.Failed -> {
                                socialVm.showToast(event.error.message)
                            }
                        }
                    }
                    val done = uploaded ?: return@launch
                    socialVm.extras.sendRichMessage(
                        conversation = conversation,
                        sender = socialVm.currentProfileFallback(),
                        text = "Voice note",
                        messageType = "VOICE",
                        mediaUrl = done.downloadUrl,
                        mediaType = "AUDIO",
                        voiceDurationMs = durationMs,
                        replyTo = currentReply
                    ).onSuccess {
                        replyTarget = null
                    }.onFailure { err ->
                        storageRepo.deleteObject(done.storagePath)
                        socialVm.showToast(err.localizedMessage ?: "Failed to send voice note")
                    }
                } catch (e: CancellationException) {
                    throw e
                } finally {
                    file.delete()
                    uploadProgress = null
                    activeUploadJob = null
                }
            }
            activeUploadJob = job
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startVoiceRecording() else socialVm.showToast("Microphone permission is required for voice notes")
    }

    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().background(ObsidianSurface).padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to chats", tint = TextPrimary)
            }
            VybesAvatar(conversation.displayAvatar(socialVm.currentUserId), conversation.displayTitle(socialVm.currentUserId), size = 38.dp)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(conversation.displayTitle(socialVm.currentUserId), style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text(
                    when {
                        otherTyping -> "Typing..."
                        conversation.groupChat -> "${conversation.memberUids.size} members"
                        otherProfile?.onlineStatus == true -> "Active now"
                        else -> "Direct message"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (otherTyping || otherProfile?.onlineStatus == true) NeonCyan else TextSecondary
                )
            }
            if (onStartCall != null) {
                val launchValidatedCall: (CallType) -> Unit = { callType ->
                    val peerPrivateNotFollowing = !conversation.groupChat &&
                        otherProfile?.privateAccount == true &&
                        otherUid != null &&
                        otherUid !in followingIds
                    val decision = CallInitiationGuard.validateConversationCall(
                        currentUid = socialVm.currentUserId,
                        callerSuspended = myProfile?.suspended == true,
                        callerBlockedUids = privateUser?.blockedUids.orEmpty().toSet(),
                        conversation = conversation,
                        peerProfile = otherProfile,
                        peerPrivateAndNotFollowing = peerPrivateNotFollowing
                    )
                    if (!decision.allowed) {
                        socialVm.showToast(decision.denyMessage ?: "Unable to start call.")
                    } else {
                        onStartCall(
                            conversation,
                            callType,
                            conversation.displayTitle(socialVm.currentUserId),
                            otherProfile?.username.orEmpty(),
                            conversation.displayAvatar(socialVm.currentUserId)
                        )
                    }
                }
                IconButton(
                    onClick = { launchValidatedCall(CallType.AUDIO) },
                    modifier = Modifier.testTag("dm_audio_call_btn")
                ) {
                    Icon(Icons.Rounded.Call, "Start audio call", tint = SoftLavender)
                }
                IconButton(
                    onClick = { launchValidatedCall(CallType.VIDEO) },
                    modifier = Modifier.testTag("dm_video_call_btn")
                ) {
                    Icon(Icons.Rounded.Videocam, "Start video call", tint = NeonCyan)
                }
            }
            if (!conversation.groupChat && otherUid != null) {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Rounded.MoreVert, "Chat options", tint = TextPrimary)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = ObsidianSurface) {
                        DropdownMenuItem(
                            text = { Text("Block User", color = CoralError) },
                            onClick = {
                                menuOpen = false
                                val list = privateUser?.blockedUids.orEmpty() + otherUid
                                scope.launch {
                                    socialVm.extras.updateSafetyList("blockedUids", list)
                                        .onSuccess {
                                            socialVm.showToast("User blocked")
                                            onBack()
                                        }
                                }
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Report Conversation", color = CoralError) },
                            onClick = { menuOpen = false; showReport = true }
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(messages, key = { it.id }) { msg ->
                val isMine = msg.senderId == socialVm.currentUserId
                val seenByOther = isMine && conversation.lastReadBy.any { (uid, ts) ->
                    uid != socialVm.currentUserId && ts >= (msg.createdAt?.toDate()?.time ?: 0L)
                }
                val isActiveVoice = voiceState.activeMessageId == msg.id
                MessageBubble(
                    msg = msg,
                    isMine = isMine,
                    seen = seenByOther,
                    isVoicePlaying = isActiveVoice && voiceState.isPlaying,
                    isVoiceBuffering = isActiveVoice && voiceState.isBuffering,
                    voiceProgress = if (isActiveVoice) voiceState.progress else 0f,
                    voicePositionMs = if (isActiveVoice) voiceState.positionMs else 0L,
                    voiceDurationMs = if (isActiveVoice && voiceState.durationMs > 0L) voiceState.durationMs else msg.voiceDurationMs,
                    voiceError = if (isActiveVoice) voiceState.errorMessage else null,
                    onToggleVoice = { toggleVoiceNote(msg) },
                    onOpenVideo = { url ->
                        voicePlayer?.playWhenReady = false
                        voiceState = voiceState.copy(isPlaying = false, isBuffering = false)
                        onPauseMusicForMedia()
                        fullScreenVideoUrl = url
                    },
                    onPlayTrack = onPlayTrack,
                    onOpenPlaylist = onOpenPlaylist,
                    onReply = { replyTarget = msg },
                    onForward = if (PaginationLogic.isForwardableMessage(msg)) { { forwardTarget = msg } } else null,
                    onReact = { emoji ->
                        scope.launch { socialVm.extras.toggleMessageReaction(conversation.id, msg, emoji) }
                    },
                    onDelete = {
                        if (voiceState.activeMessageId == msg.id) {
                            voicePlayer?.stop()
                            voiceState = voiceState.stop()
                        }
                        scope.launch { socialVm.extras.softDeleteMessage(conversation.id, msg.id) }
                    }
                )
            }
        }

        // Reply Preview Banner
        replyTarget?.let { target ->
            Row(
                modifier = Modifier.fillMaxWidth().background(ElevatedGlass).padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.AutoMirrored.Rounded.Reply, null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Replying to ${target.senderName}", style = MaterialTheme.typography.labelSmall, color = NeonCyan)
                    Text(target.text.ifBlank { target.messageType }, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { replyTarget = null }) {
                    Icon(Icons.Rounded.Close, "Cancel reply", tint = TextMuted)
                }
            }
        }

        uploadProgress?.let { progress ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ElevatedGlass)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.weight(1f),
                    color = NeonCyan
                )
                TextButton(
                    onClick = {
                        activeUploadJob?.cancel()
                        activeUploadJob = null
                        uploadProgress = null
                        socialVm.showToast("Upload cancelled")
                    }
                ) {
                    Text("Cancel", color = SoftLavender)
                }
            }
        }

        // Composer Row
        Row(
            modifier = Modifier.fillMaxWidth().background(ObsidianSurface).padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }) {
                Icon(Icons.Rounded.AddPhotoAlternate, "Send media", tint = SoftLavender)
            }
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text(if (isRecording) "Recording voice note..." else "Send a vibe...") },
                singleLine = true,
                shape = RoundedCornerShape(20.dp),
                colors = vybesTextFieldColors(),
                modifier = Modifier.weight(1f)
            )
            if (draft.isBlank()) {
                IconButton(onClick = {
                    if (isRecording) {
                        stopAndSendVoice()
                    } else {
                        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                        if (granted) startVoiceRecording() else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }) {
                    Icon(
                        imageVector = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = if (isRecording) "Stop and send voice note" else "Record voice note",
                        tint = if (isRecording) CoralError else SoftLavender
                    )
                }
            } else {
                IconButton(onClick = {
                    val txt = draft.trim()
                    val rpl = replyTarget
                    draft = ""
                    replyTarget = null
                    scope.launch {
                        socialVm.extras.sendRichMessage(conversation, socialVm.currentProfileFallback(), txt, replyTo = rpl)
                    }
                }) {
                    Icon(Icons.AutoMirrored.Rounded.Send, "Send message", tint = ElectricPurpleBright)
                }
            }
        }
    }

    if (showReport) {
        ReportDialog(
            title = "Report Conversation",
            onSubmit = { reason, details ->
                scope.launch {
                    socialVm.extras.submitReport("MESSAGE", conversation.id, reason, details)
                        .onSuccess { socialVm.showToast("Report submitted") }
                }
            },
            onDismiss = { showReport = false }
        )
    }

    fullScreenVideoUrl?.let { url ->
        FullScreenVideoMessageDialog(
            videoUrl = url,
            onDismiss = { fullScreenVideoUrl = null }
        )
    }

    forwardTarget?.let { msgToForward ->
        val eligibleTargets = remember(conversations, conversation.id, socialVm.currentUserId) {
            conversations.filter { target ->
                target.id != conversation.id &&
                    PaginationLogic.canForwardToConversation(socialVm.currentUserId, target)
            }
        }
        AlertDialog(
            onDismissRequest = { if (!isForwarding) forwardTarget = null },
            containerColor = ObsidianSurface,
            title = { Text("Forward message", color = TextPrimary) },
            text = {
                if (eligibleTargets.isEmpty()) {
                    Text("No other active conversations available to forward to.", color = TextSecondary)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        eligibleTargets.forEach { target ->
                            Surface(
                                onClick = {
                                    if (!isForwarding) {
                                        isForwarding = true
                                        socialVm.forwardMessage(msgToForward, target)
                                        isForwarding = false
                                        forwardTarget = null
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = ElevatedGlass,
                                border = BorderStroke(1.dp, GlassBorder),
                                modifier = Modifier.fillMaxWidth().testTag("forward_target_${target.id}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    VybesAvatar(
                                        target.displayAvatar(socialVm.currentUserId),
                                        target.displayTitle(socialVm.currentUserId),
                                        size = 34.dp
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        target.displayTitle(socialVm.currentUserId),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(Icons.Rounded.Forward, null, tint = NeonCyan, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { forwardTarget = null }) {
                    Text("Cancel", color = SoftLavender)
                }
            }
        )
    }
}

@Composable
private fun MessageBubble(
    msg: ChatMessage,
    isMine: Boolean,
    seen: Boolean,
    isVoicePlaying: Boolean = false,
    isVoiceBuffering: Boolean = false,
    voiceProgress: Float = 0f,
    voicePositionMs: Long = 0L,
    voiceDurationMs: Long = msg.voiceDurationMs,
    voiceError: String? = null,
    onToggleVoice: () -> Unit = {},
    onOpenVideo: (String) -> Unit = {},
    onPlayTrack: (VybesTrack) -> Unit,
    onOpenPlaylist: (String, String) -> Unit = { _, _ -> },
    onReply: () -> Unit,
    onForward: (() -> Unit)? = null,
    onReact: (String) -> Unit,
    onDelete: () -> Unit
) {
    val sharedTrack = msg.toSharedTrackOrNull()
    var actionsOpen by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
    ) {
        if (!isMine) {
            Text(msg.senderName, style = MaterialTheme.typography.labelSmall, color = TextMuted, modifier = Modifier.padding(bottom = 2.dp))
        }
        Box {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (msg.deleted) Color(0x441A1926) else if (isMine) ElectricPurple else ElevatedGlass,
                border = if (isMine && !msg.deleted) null else BorderStroke(1.dp, GlassBorder),
                modifier = Modifier.widthIn(max = 280.dp).clickable(enabled = !msg.deleted) { actionsOpen = true }
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (msg.deleted) {
                        Text("Message deleted", style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic), color = TextMuted)
                    } else {
                        if (msg.forwarded) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Forward, null, tint = SoftLavender, modifier = Modifier.size(12.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    if (msg.forwardedFromName.isNotBlank()) "Forwarded from ${msg.forwardedFromName}" else "Forwarded",
                                    style = MaterialTheme.typography.labelSmall.copy(fontStyle = FontStyle.Italic),
                                    color = SoftLavender
                                )
                            }
                        }
                        if (msg.replyToText.isNotBlank()) {
                            Surface(shape = RoundedCornerShape(8.dp), color = Color(0x44000000)) {
                                Text(
                                    "${msg.replyToSender}: ${msg.replyToText}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SoftLavender,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        if (msg.messageType == "IMAGE" && msg.mediaUrl.isNotBlank()) {
                            AsyncImage(
                                model = msg.mediaUrl,
                                contentDescription = "Shared photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp))
                            )
                        } else if (msg.messageType == "VIDEO" && msg.mediaUrl.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 10f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.Black)
                                    .clickable { onOpenVideo(msg.mediaUrl) }
                                    .testTag("dm_video_bubble")
                            ) {
                                AsyncImage(
                                    model = msg.mediaUrl,
                                    contentDescription = "Shared video preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color(0x55000000)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Surface(shape = CircleShape, color = Color(0xAA06060B), modifier = Modifier.size(48.dp)) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(Icons.Rounded.PlayCircle, "Play video message", tint = TextPrimary, modifier = Modifier.size(30.dp))
                                        }
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = Color(0xAA06060B),
                                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                                ) {
                                    Text(
                                        "Video • Tap to watch",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextPrimary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        } else if (msg.messageType == "VOICE") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0x44000000))
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = onToggleVoice,
                                        modifier = Modifier.testTag("dm_voice_play_btn")
                                    ) {
                                        if (isVoiceBuffering) {
                                            CircularProgressIndicator(color = NeonCyan, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                        } else {
                                            Icon(
                                                imageVector = if (isVoicePlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                                contentDescription = if (isVoicePlaying) "Pause voice note" else "Play voice note",
                                                tint = NeonCyan
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        LinearProgressIndicator(
                                            progress = { voiceProgress.coerceIn(0f, 1f) },
                                            color = NeonCyan,
                                            trackColor = Color(0x44FFFFFF),
                                            modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50))
                                        )
                                        val timeLabel = if (isVoicePlaying || voicePositionMs > 0L) {
                                            "${MediaUtils.formatDuration(voicePositionMs)} / ${MediaUtils.formatDuration(voiceDurationMs)}"
                                        } else {
                                            "Voice message • ${MediaUtils.formatDuration(voiceDurationMs)}"
                                        }
                                        Text(timeLabel, style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                                    }
                                }
                                if (voiceError != null) {
                                    Text(
                                        voiceError,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CoralError,
                                        modifier = Modifier.padding(horizontal = 8.dp)
                                    )
                                }
                            }
                        } else if (sharedTrack != null) {
                            Surface(onClick = { onPlayTrack(sharedTrack) }, shape = RoundedCornerShape(12.dp), color = Color(0x5506060B)) {
                                Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x448B5CF6)), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.MusicNote, null, tint = NeonCyan)
                                        if (sharedTrack.artworkUrl.isNotBlank()) AsyncImage(sharedTrack.artworkUrl, sharedTrack.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(sharedTrack.title, style = MaterialTheme.typography.labelLarge, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(sharedTrack.artist, style = MaterialTheme.typography.labelSmall, color = SoftLavender, maxLines = 1)
                                    }
                                    Icon(Icons.Rounded.PlayArrow, "Play shared track", tint = NeonCyan)
                                }
                            }
                        } else if (msg.messageType == "PLAYLIST" && (msg.sharedPlaylistTitle.isNotBlank() || msg.sharedPlaylistId.isNotBlank())) {
                            val canOpen = msg.sharedPlaylistId.isNotBlank()
                            Surface(
                                onClick = {
                                    if (canOpen) onOpenPlaylist(msg.sharedPlaylistId, msg.sharedPlaylistTitle)
                                },
                                enabled = canOpen,
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0x5506060B),
                                modifier = Modifier.fillMaxWidth().testTag("dm_playlist_bubble")
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.LibraryMusic, null, tint = NeonCyan, modifier = Modifier.size(22.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            msg.sharedPlaylistTitle.ifBlank { "Shared Playlist" },
                                            style = MaterialTheme.typography.labelLarge,
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            if (canOpen) "Tap to open playlist" else "Playlist unavailable",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (canOpen) SoftLavender else TextMuted
                                        )
                                    }
                                    if (canOpen) {
                                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Open playlist", tint = NeonCyan)
                                    }
                                }
                            }
                        }
                        if (msg.text.isNotBlank()) {
                            Text(msg.text, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        }
                    }
                }
            }

            DropdownMenu(expanded = actionsOpen, onDismissRequest = { actionsOpen = false }, containerColor = ObsidianSurface) {
                DropdownMenuItem(
                    text = {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("❤️", "🔥", "😂", "👍", "🎵").forEach { e ->
                                Text(e, fontSize = 18.sp, modifier = Modifier.clickable { actionsOpen = false; onReact(e) })
                            }
                        }
                    },
                    onClick = { actionsOpen = false }
                )
                DropdownMenuItem(text = { Text("Reply", color = TextPrimary) }, onClick = { actionsOpen = false; onReply() })
                if (onForward != null) {
                    DropdownMenuItem(
                        text = { Text("Forward", color = NeonCyan) },
                        onClick = { actionsOpen = false; onForward() },
                        modifier = Modifier.testTag("dm_forward_menu_item")
                    )
                }
                if (isMine) {
                    DropdownMenuItem(text = { Text("Delete Message", color = CoralError) }, onClick = { actionsOpen = false; onDelete() })
                }
            }
        }

        if (msg.reactions.isNotEmpty() || isMine) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(top = 2.dp, start = 4.dp, end = 4.dp)
            ) {
                if (msg.reactions.isNotEmpty()) {
                    Text(msg.reactions.values.distinct().joinToString(" "), fontSize = 12.sp)
                }
                if (isMine) {
                    Icon(
                        Icons.Rounded.DoneAll,
                        contentDescription = if (seen) "Read" else "Sent",
                        tint = if (seen) NeonCyan else TextMuted,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
    }
}

@AndroidOptIn(UnstableApi::class)
@Composable
private fun FullScreenVideoMessageDialog(
    videoUrl: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isPlaying by remember(videoUrl) { mutableStateOf(true) }
    var isMuted by remember(videoUrl) { mutableStateOf(false) }
    var isBuffering by remember(videoUrl) { mutableStateOf(true) }
    var errorMsg by remember(videoUrl) { mutableStateOf<String?>(null) }

    val player = remember(videoUrl) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(videoUrl))
            repeatMode = Player.REPEAT_MODE_ONE
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    when (playbackState) {
                        Player.STATE_BUFFERING -> isBuffering = true
                        Player.STATE_READY -> {
                            isBuffering = false
                            errorMsg = null
                        }
                        else -> Unit
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    isBuffering = false
                    errorMsg = "Couldn't play this video message."
                }
            })
            prepare()
            playWhenReady = true
        }
    }

    LaunchedEffect(player, isPlaying) { player.playWhenReady = isPlaying }
    LaunchedEffect(player, isMuted) { player.volume = if (isMuted) 0f else 1f }

    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                isPlaying = false
                player.playWhenReady = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            player.release()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding()
                .navigationBarsPadding()
                .clickable { isPlaying = !isPlaying }
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        this.player = player
                    }
                },
                update = { pv -> if (pv.player !== player) pv.player = player },
                onRelease = { pv -> pv.player = null },
                modifier = Modifier.fillMaxSize()
            )
            if (isBuffering && errorMsg == null) {
                CircularProgressIndicator(color = ElectricPurpleBright, modifier = Modifier.align(Alignment.Center))
            }
            if (errorMsg != null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(Color(0xCC06060B), RoundedCornerShape(16.dp))
                        .padding(20.dp)
                        .clickable {
                            errorMsg = null
                            isBuffering = true
                            player.setMediaItem(MediaItem.fromUri(videoUrl))
                            player.prepare()
                            isPlaying = true
                            player.playWhenReady = true
                        }
                ) {
                    Icon(Icons.Rounded.Refresh, "Retry video", tint = NeonCyan, modifier = Modifier.size(32.dp))
                    Text(errorMsg!!, color = TextPrimary, textAlign = TextAlign.Center)
                    Text("Tap to retry", color = SoftLavender, style = MaterialTheme.typography.labelSmall)
                }
            } else if (!isPlaying) {
                Surface(shape = CircleShape, color = Color(0x99000000), modifier = Modifier.align(Alignment.Center).size(64.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Pause, "Paused", tint = TextPrimary, modifier = Modifier.size(34.dp))
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp).align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { isMuted = !isMuted }) {
                    Icon(
                        imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = if (isMuted) "Unmute" else "Mute",
                        tint = TextPrimary
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "Close video", tint = TextPrimary)
                }
            }
        }
    }
}

@Composable
private fun GroupChatBuilder(
    profiles: List<PublicProfile>,
    onBack: () -> Unit,
    onCreate: (String, List<PublicProfile>) -> Unit
) {
    var groupName by remember { mutableStateOf("") }
    val selected = remember { mutableStateListOf<PublicProfile>() }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary) }
            Text("New Group Chat", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
        }
        OutlinedTextField(
            value = groupName,
            onValueChange = { groupName = it },
            label = { Text("Group Name") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = vybesTextFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))
        Text("Select Members", style = MaterialTheme.typography.titleSmall, color = SoftLavender)
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(profiles, key = { it.userId }) { p ->
                val checked = selected.any { it.userId == p.userId }
                Row(
                    modifier = Modifier.fillMaxWidth().clickable {
                        if (checked) selected.removeAll { it.userId == p.userId } else selected.add(p)
                    }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VybesAvatar(p.avatarUrl, p.displayName, size = 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(p.displayName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        Text("@${p.username}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { if (checked) selected.removeAll { it.userId == p.userId } else selected.add(p) },
                        colors = CheckboxDefaults.colors(checkedColor = ElectricPurple)
                    )
                }
            }
        }
        Button(
            onClick = { if (groupName.isNotBlank() && selected.isNotEmpty()) onCreate(groupName, selected.toList()) },
            enabled = groupName.isNotBlank() && selected.isNotEmpty(),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
            modifier = Modifier.fillMaxWidth().height(52.dp).padding(bottom = 8.dp)
        ) {
            Text("Create Group", fontWeight = FontWeight.Bold)
        }
    }
}

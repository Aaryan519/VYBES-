package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults.SecondaryIndicator
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import com.example.data.model.PublicProfile
import com.example.data.model.VybesTrack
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
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun MessagesScreen(
    socialVm: SocialViewModel,
    initialConversationId: String? = null,
    onPlayTrack: (VybesTrack) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val conversations by socialVm.conversations.collectAsState()
    val profiles by socialVm.allProfiles.collectAsState()
    val privateUser by socialVm.privateUser.collectAsState()
    val blocked = privateUser?.blockedUids.orEmpty().toSet()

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
                onPlayTrack = onPlayTrack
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
    onPlayTrack: (VybesTrack) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val messages by remember(conversation.id) { socialVm.observeMessages(conversation.id) }.collectAsState(initial = emptyList())
    val privateUser by socialVm.privateUser.collectAsState()

    var draft by remember { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<ChatMessage?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var showReport by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var recordStartMs by remember { mutableLongStateOf(0L) }
    var activeRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var voiceFile by remember { mutableStateOf<File?>(null) }

    val otherUid = conversation.memberUids.firstOrNull { it != socialVm.currentUserId }
    val otherProfile = profiles.firstOrNull { it.userId == otherUid }
    val otherTyping = conversation.typingUids.any { it != socialVm.currentUserId }

    LaunchedEffect(conversation.id, messages.size) {
        socialVm.extras.markConversationRead(conversation)
    }

    LaunchedEffect(draft.isNotEmpty()) {
        socialVm.extras.setTypingStatus(conversation, draft.isNotEmpty())
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { activeRecorder?.release() }
            scope.launch { socialVm.extras.setTypingStatus(conversation, false) }
        }
    }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val mime = context.contentResolver.getType(uri).orEmpty()
                if (mime.startsWith("video/")) {
                    socialVm.extras.sendRichMessage(
                        conversation = conversation,
                        sender = socialVm.currentProfileFallback(),
                        text = "Shared a video",
                        messageType = "VIDEO",
                        mediaUrl = uri.toString(),
                        mediaType = "VIDEO",
                        replyTo = replyTarget
                    )
                    socialVm.showToast("Video sent locally. Cross-device raw video needs Firebase Storage.")
                } else {
                    MediaUtils.compressUriToDataUrl(context, uri, maxDimension = 520, quality = 60)
                        .onSuccess { dataUrl ->
                            socialVm.extras.sendRichMessage(
                                conversation = conversation,
                                sender = socialVm.currentProfileFallback(),
                                text = "",
                                messageType = "IMAGE",
                                mediaUrl = dataUrl,
                                mediaType = "IMAGE",
                                replyTo = replyTarget
                            )
                        }
                }
                replyTarget = null
            }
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
            val bytes = file.readBytes()
            if (bytes.size <= 165_000) {
                val dataUrl = "data:audio/mp4;base64,${Base64.encodeToString(bytes, Base64.NO_WRAP)}"
                scope.launch {
                    socialVm.extras.sendRichMessage(
                        conversation = conversation,
                        sender = socialVm.currentProfileFallback(),
                        text = "Voice note",
                        messageType = "VOICE",
                        mediaUrl = dataUrl,
                        mediaType = "AUDIO",
                        voiceDurationMs = durationMs,
                        replyTo = replyTarget
                    )
                    replyTarget = null
                }
            } else {
                socialVm.showToast("Voice note too long for inline send (keep under ~40s)")
            }
            file.delete()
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
                MessageBubble(
                    msg = msg,
                    isMine = isMine,
                    seen = seenByOther,
                    onPlayTrack = onPlayTrack,
                    onReply = { replyTarget = msg },
                    onReact = { emoji ->
                        scope.launch { socialVm.extras.toggleMessageReaction(conversation.id, msg, emoji) }
                    },
                    onDelete = {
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
}

@Composable
private fun MessageBubble(
    msg: ChatMessage,
    isMine: Boolean,
    seen: Boolean,
    onPlayTrack: (VybesTrack) -> Unit,
    onReply: () -> Unit,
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
                        } else if (msg.messageType == "VOICE" && msg.mediaUrl.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0x44000000))
                                    .clickable {
                                        runCatching {
                                            val mp = MediaPlayer()
                                            mp.setDataSource(msg.mediaUrl)
                                            mp.setOnCompletionListener { it.release() }
                                            mp.prepare()
                                            mp.start()
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, "Play voice note", tint = NeonCyan)
                                Spacer(Modifier.width(6.dp))
                                Text("Voice message • ${MediaUtils.formatDuration(msg.voiceDurationMs)}", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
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
                        } else if (msg.messageType == "PLAYLIST" && msg.sharedPlaylistTitle.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.LibraryMusic, null, tint = NeonCyan, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Playlist: ${msg.sharedPlaylistTitle}", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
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

package com.example.ui.screens

import android.net.Uri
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults.SecondaryIndicator
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.firebase.VybesStorageRepository
import com.example.data.firebase.VybesStorageRules
import com.example.data.model.BroadcastChannel
import com.example.data.model.ChannelMessage
import com.example.data.model.VybesTrack
import com.example.ui.components.AttachedTrackPill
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

@Composable
fun BroadcastChannelsScreen(
    socialVm: SocialViewModel,
    initialChannel: BroadcastChannel? = null,
    onPlayTrack: (VybesTrack) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val publicChannels by socialVm.publicChannels.collectAsState()
    val ownedChannels by socialVm.myOwnedChannels.collectAsState()
    val memberships by socialVm.myChannelMemberships.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) } // 0 Discover, 1 Mine
    var activeChannel by remember(initialChannel?.id) { mutableStateOf(initialChannel) }
    var showCreateDialog by remember { mutableStateOf(false) }

    if (activeChannel != null) {
        ChannelThreadScreen(
            channel = activeChannel!!,
            isJoined = memberships.any { it.channelId == activeChannel!!.id },
            socialVm = socialVm,
            onPlayTrack = onPlayTrack,
            onBack = { activeChannel = null }
        )
        return
    }

    BackHandler(onBack = onDismiss)
    val myJoinedIds = remember(memberships) { memberships.map { it.channelId }.toSet() }
    val myChannels = remember(ownedChannels, publicChannels, myJoinedIds) {
        (ownedChannels + publicChannels.filter { it.id in myJoinedIds }).distinctBy { it.id }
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
            IconButton(onClick = onDismiss, modifier = Modifier.testTag("channels_back_btn")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Broadcast Channels", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Text("One-to-many creator updates", style = MaterialTheme.typography.labelSmall, color = SoftLavender)
            }
            IconButton(onClick = { showCreateDialog = true }, modifier = Modifier.testTag("channels_create_btn")) {
                Icon(Icons.Rounded.Add, "Create channel", tint = NeonCyan)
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
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Discover (${publicChannels.size})") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("My Channels (${myChannels.size})") })
        }

        val displayed = if (selectedTab == 0) publicChannels else myChannels
        if (displayed.isEmpty()) {
            VybesEmptyState(
                Icons.Rounded.Campaign,
                if (selectedTab == 0) "No public channels yet" else "You haven't joined any channels",
                if (selectedTab == 0) "Create the first broadcast channel to share updates and tracks with fans."
                else "Join a public channel from Discover or create your own."
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(displayed, key = { it.id }) { ch ->
                    val joined = ch.id in myJoinedIds || ch.ownerId == socialVm.currentUserId
                    LiquidGlassCard(
                        modifier = Modifier.fillMaxWidth().testTag("channel_card_${ch.id}"),
                        shape = RoundedCornerShape(16.dp),
                        onClick = { activeChannel = ch }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            VybesAvatar(ch.avatarUrl.ifBlank { ch.ownerAvatarUrl }, ch.name, size = 48.dp, showRing = true)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(ch.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Icon(
                                        if (ch.publicChannel) Icons.Rounded.Public else Icons.Rounded.Lock,
                                        null,
                                        tint = if (ch.publicChannel) NeonCyan else SoftLavender,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                Text(
                                    ch.description.ifBlank { "By @${ch.ownerUsername.ifBlank { ch.ownerName }}" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${ch.memberCount} member${if (ch.memberCount == 1L) "" else "s"}" +
                                        if (ch.lastMessage.isNotBlank()) " • ${ch.lastMessage.take(36)}" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!joined && ch.publicChannel) {
                                Surface(
                                    onClick = {
                                        scope.launch {
                                            socialVm.phase24.joinBroadcastChannel(ch, socialVm.currentProfileFallback())
                                                .onSuccess { socialVm.showToast("Joined ${ch.name}") }
                                                .onFailure { socialVm.showToast(it.localizedMessage ?: "Couldn't join channel") }
                                        }
                                    },
                                    shape = RoundedCornerShape(50),
                                    color = ElectricPurple
                                ) {
                                    Text("Join", style = MaterialTheme.typography.labelSmall, color = Color.White, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        ChannelMetadataDialog(
            title = "Create Broadcast Channel",
            initialName = "",
            initialDescription = "",
            initialPublic = true,
            onSave = { name, desc, isPub ->
                scope.launch {
                    socialVm.phase24.createBroadcastChannel(
                        owner = socialVm.currentProfileFallback(),
                        name = name,
                        description = desc,
                        avatarUrl = socialVm.myProfile.value?.avatarUrl.orEmpty(),
                        publicChannel = isPub
                    ).onSuccess {
                        socialVm.showToast("Channel \"$name\" created")
                        selectedTab = 1
                    }.onFailure {
                        socialVm.showToast(it.localizedMessage ?: "Couldn't create channel")
                    }
                }
            },
            onDismiss = { showCreateDialog = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChannelThreadScreen(
    channel: BroadcastChannel,
    isJoined: Boolean,
    socialVm: SocialViewModel,
    onPlayTrack: (VybesTrack) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val storageRepo = remember(context) { VybesStorageRepository(context) }

    val messages by remember(channel.id) {
        socialVm.phase24.observeChannelMessages(channel.id)
    }.collectAsState(initial = emptyList())
    val members by remember(channel.id) {
        socialVm.phase24.observeChannelMembers(channel.id)
    }.collectAsState(initial = emptyList())

    val isOwner = channel.isOwner(socialVm.currentUserId)
    val canPublish = channel.canPublish(socialVm.currentUserId)
    var messageInput by remember { mutableStateOf("") }
    var showMembersSheet by remember { mutableStateOf(false) }
    var showEditDialog by remember { mutableStateOf(false) }
    var isUploading by remember { mutableStateOf(false) }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null || !canPublish) return@rememberLauncherForActivityResult
        val (mime, size) = storageRepo.inspectUri(uri)
        val isVideo = mime.startsWith("video/")
        VybesStorageRules.validateUploadSpec(VybesStorageRules.MediaCategory.BROADCAST_CHANNEL, mime, size.coerceAtLeast(0L))
            .onSuccess {
                isUploading = true
                scope.launch {
                    storageRepo.uploadAndAwait(
                        uri = uri,
                        category = VybesStorageRules.MediaCategory.BROADCAST_CHANNEL,
                        targetId = channel.id,
                        explicitMimeType = mime
                    ).onSuccess { uploaded ->
                        socialVm.phase24.publishChannelMessage(
                            channel = channel,
                            sender = socialVm.currentProfileFallback(),
                            text = messageInput,
                            mediaUrl = uploaded.downloadUrl,
                            mediaType = if (isVideo) "VIDEO" else "IMAGE"
                        ).onSuccess {
                            messageInput = ""
                        }.onFailure {
                            socialVm.showToast(it.localizedMessage ?: "Couldn't publish media")
                        }
                    }.onFailure {
                        socialVm.showToast("Media upload failed: ${it.localizedMessage}")
                    }
                    isUploading = false
                }
            }.onFailure {
                socialVm.showToast(it.message ?: "Unsupported media file")
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MidnightBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to channels", tint = TextPrimary)
            }
            VybesAvatar(channel.avatarUrl.ifBlank { channel.ownerAvatarUrl }, channel.name, size = 38.dp, showRing = true)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f).clickable { showMembersSheet = true }) {
                Text(channel.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${maxOf(channel.memberCount, members.size.toLong())} members • Tap for details", style = MaterialTheme.typography.labelSmall, color = SoftLavender)
            }
            if (isOwner) {
                IconButton(onClick = { showEditDialog = true }) {
                    Icon(Icons.Rounded.Edit, "Edit channel", tint = SoftLavender)
                }
            }
            IconButton(onClick = { showMembersSheet = true }) {
                Icon(Icons.Rounded.Group, "Channel members", tint = NeonCyan)
            }
        }

        if (channel.deleted) {
            Surface(color = CoralError.copy(alpha = 0.2f), modifier = Modifier.fillMaxWidth()) {
                Text("This channel has been deleted and is read-only.", color = CoralError, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(12.dp))
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (messages.isEmpty()) {
                item {
                    VybesEmptyState(
                        Icons.Rounded.Campaign,
                        "No broadcasts yet",
                        if (canPublish) "Share your first update with channel members."
                        else "Updates from ${channel.ownerName} will appear here."
                    )
                }
            } else {
                items(messages, key = { it.id }) { msg ->
                    ChannelMessageCard(
                        msg = msg,
                        currentUid = socialVm.currentUserId,
                        onPlayTrack = onPlayTrack,
                        onReact = { emoji ->
                            scope.launch {
                                socialVm.phase24.toggleChannelMessageReaction(channel.id, msg, emoji)
                            }
                        }
                    )
                }
            }
        }

        when {
            canPublish -> Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    enabled = !isUploading,
                    onClick = { mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
                ) {
                    Icon(Icons.Rounded.AddPhotoAlternate, "Attach media", tint = SoftLavender)
                }
                OutlinedTextField(
                    value = messageInput,
                    onValueChange = { messageInput = it.take(2000) },
                    placeholder = { Text(if (isUploading) "Uploading media..." else "Broadcast an update...") },
                    singleLine = true,
                    shape = RoundedCornerShape(50),
                    colors = vybesTextFieldColors(),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(6.dp))
                IconButton(
                    enabled = messageInput.trim().isNotEmpty() && !isUploading,
                    onClick = {
                        val text = messageInput.trim()
                        messageInput = ""
                        scope.launch {
                            socialVm.phase24.publishChannelMessage(
                                channel = channel,
                                sender = socialVm.currentProfileFallback(),
                                text = text
                            ).onFailure {
                                socialVm.showToast(it.localizedMessage ?: "Couldn't publish message")
                            }
                        }
                    }
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, "Publish broadcast", tint = ElectricPurpleBright)
                }
            }
            !isJoined && channel.publicChannel && !channel.deleted -> Box(
                modifier = Modifier.fillMaxWidth().padding(14.dp)
            ) {
                Button(
                    onClick = {
                        scope.launch {
                            socialVm.phase24.joinBroadcastChannel(channel, socialVm.currentProfileFallback())
                                .onSuccess { socialVm.showToast("Joined ${channel.name}") }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Join Channel to React & Get Updates", fontWeight = FontWeight.Bold) }
            }
            else -> Surface(color = ElevatedGlass, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Only owners & moderators can post here.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    if (isJoined && !isOwner) {
                        TextButton(
                            onClick = {
                                scope.launch {
                                    socialVm.phase24.leaveBroadcastChannel(channel.id)
                                        .onSuccess {
                                            socialVm.showToast("Left ${channel.name}")
                                            onBack()
                                        }
                                }
                            }
                        ) { Text("Leave", color = CoralError) }
                    }
                }
            }
        }
    }

    if (showMembersSheet) {
        ModalBottomSheet(
            onDismissRequest = { showMembersSheet = false },
            containerColor = ObsidianSurface,
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Channel Details & Members", style = MaterialTheme.typography.titleLarge, color = TextPrimary, modifier = Modifier.weight(1f))
                    if (isOwner && !channel.deleted) {
                        IconButton(
                            onClick = {
                                showMembersSheet = false
                                scope.launch {
                                    socialVm.phase24.softDeleteChannel(channel.id)
                                        .onSuccess {
                                            socialVm.showToast("Channel deleted")
                                            onBack()
                                        }
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, "Delete channel", tint = CoralError)
                        }
                    }
                }
                if (channel.description.isNotBlank()) {
                    Text(channel.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(members, key = { it.userId }) { m ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            VybesAvatar(m.avatarUrl, m.displayName, size = 38.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(m.displayName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                Text(m.role, style = MaterialTheme.typography.labelSmall, color = if (m.role == "OWNER") NeonCyan else SoftLavender)
                            }
                            if (isOwner && m.userId != socialVm.currentUserId && !channel.deleted) {
                                val isMod = m.userId in channel.moderatorUids || m.role == "MODERATOR"
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            socialVm.phase24.setChannelModerator(channel, m.userId, !isMod)
                                                .onSuccess {
                                                    socialVm.showToast(if (!isMod) "Promoted to moderator" else "Removed moderator")
                                                }
                                        }
                                    }
                                ) {
                                    Text(if (isMod) "Remove Mod" else "Make Mod", color = SoftLavender, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditDialog) {
        ChannelMetadataDialog(
            title = "Edit Channel",
            initialName = channel.name,
            initialDescription = channel.description,
            initialPublic = channel.publicChannel,
            onSave = { name, desc, isPub ->
                scope.launch {
                    socialVm.phase24.updateChannelMetadata(channel.id, name, desc, isPub)
                        .onSuccess { socialVm.showToast("Channel updated") }
                        .onFailure { socialVm.showToast(it.localizedMessage ?: "Couldn't update channel") }
                }
            },
            onDismiss = { showEditDialog = false }
        )
    }
}

@Composable
private fun ChannelMessageCard(
    msg: ChannelMessage,
    currentUid: String,
    onPlayTrack: (VybesTrack) -> Unit,
    onReact: (String) -> Unit
) {
    LiquidGlassCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                VybesAvatar(msg.senderAvatarUrl, msg.senderName, size = 28.dp)
                Spacer(Modifier.width(8.dp))
                Text(msg.senderName, style = MaterialTheme.typography.labelLarge, color = SoftLavender, modifier = Modifier.weight(1f))
                Text(MediaUtils.formatRelativeTime(msg.createdAt), style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
            if (msg.mediaUrl.isNotBlank() && !msg.deleted) {
                AsyncImage(
                    model = msg.mediaUrl,
                    contentDescription = "Channel attachment",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(12.dp))
                )
            }
            msg.toSharedTrackOrNull()?.let { track ->
                AttachedTrackPill(track = track, isPlaying = false, onClick = { onPlayTrack(track) })
            }
            if (msg.text.isNotBlank()) {
                Text(
                    if (msg.deleted) "Message removed" else msg.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (msg.deleted) TextMuted else TextPrimary
                )
            }
            if (!msg.deleted) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf("❤️", "🔥", "🎵", "👏").forEach { emoji ->
                        val count = msg.reactions.values.count { it == emoji }
                        val mine = msg.reactions[currentUid] == emoji
                        Surface(
                            onClick = { onReact(emoji) },
                            shape = RoundedCornerShape(50),
                            color = if (mine) ElectricPurple.copy(alpha = 0.55f) else ElevatedGlass,
                            border = BorderStroke(0.5.dp, if (mine) NeonCyan else GlassBorder)
                        ) {
                            Text(
                                text = if (count > 0) "$emoji $count" else emoji,
                                fontSize = 12.sp,
                                color = TextPrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelMetadataDialog(
    title: String,
    initialName: String,
    initialDescription: String,
    initialPublic: Boolean,
    onSave: (name: String, description: String, publicChannel: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var description by remember { mutableStateOf(initialDescription) }
    var isPublic by remember { mutableStateOf(initialPublic) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text(title, color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(80) },
                    label = { Text("Channel Name") },
                    singleLine = true,
                    colors = vybesTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it.take(300) },
                    label = { Text("Description") },
                    maxLines = 3,
                    colors = vybesTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Public Channel", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        Text("Discoverable and open for anyone to join.", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    }
                    Switch(
                        checked = isPublic,
                        onCheckedChange = { isPublic = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = ElectricPurple)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.trim().length >= 2,
                onClick = {
                    onSave(name.trim(), description.trim(), isPublic)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) }
        }
    )
}

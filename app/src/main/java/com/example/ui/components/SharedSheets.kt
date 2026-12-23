package com.example.ui.components

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import com.example.data.model.Comment
import com.example.data.model.Conversation
import com.example.data.model.Playlist
import com.example.data.model.PublicProfile
import com.example.data.model.Story
import com.example.data.model.UserPrivate
import com.example.data.model.VybesTrack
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
import com.example.ui.theme.VybesEqualizer
import com.example.util.MediaUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsSheet(
    title: String,
    comments: List<Comment>,
    currentUid: String = "",
    isContentOwner: Boolean = false,
    hiddenWords: List<String> = emptyList(),
    onSendComment: (String) -> Unit,
    onDeleteComment: ((Comment) -> Unit)? = null,
    onToggleHideComment: ((Comment) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    var draft by remember { mutableStateOf("") }
    val visibleComments = remember(comments, hiddenWords, isContentOwner) {
        comments.filter { c ->
            val hiddenByWord = hiddenWords.any { w -> w.isNotBlank() && c.text.lowercase().contains(w.trim().lowercase()) }
            isContentOwner || (!c.hidden && !hiddenByWord)
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = ObsidianSurface,
        contentColor = TextPrimary,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(460.dp)
                .imePadding()
                .padding(horizontal = 16.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            Spacer(Modifier.height(12.dp))
            if (visibleComments.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("No comments yet. Start the vibe!", color = TextSecondary)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(visibleComments, key = { it.id }) { comment ->
                        val canModerate = isContentOwner || comment.authorId == currentUid
                        Row(verticalAlignment = Alignment.Top) {
                            VybesAvatar(comment.authorAvatarUrl, comment.authorName, size = 34.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(comment.authorName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                    Spacer(Modifier.width(8.dp))
                                    Text(MediaUtils.formatRelativeTime(comment.createdAt), style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                    if (comment.hidden) {
                                        Spacer(Modifier.width(6.dp))
                                        Text("(hidden)", style = MaterialTheme.typography.labelSmall, color = CoralError)
                                    }
                                }
                                Text(comment.text, style = MaterialTheme.typography.bodyMedium, color = if (comment.hidden) TextMuted else TextSecondary)
                            }
                            if (canModerate) {
                                Row {
                                    if (isContentOwner && onToggleHideComment != null) {
                                        TextButton(onClick = { onToggleHideComment(comment) }) {
                                            Text(if (comment.hidden) "Show" else "Hide", style = MaterialTheme.typography.labelSmall, color = SoftLavender)
                                        }
                                    }
                                    if (onDeleteComment != null) {
                                        TextButton(onClick = { onDeleteComment(comment) }) {
                                            Text("Del", style = MaterialTheme.typography.labelSmall, color = CoralError)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text("Add a comment...") },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.weight(1f),
                    colors = vybesTextFieldColors()
                )
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = {
                        if (draft.isNotBlank()) {
                            onSendComment(draft.trim())
                            draft = ""
                        }
                    },
                    modifier = Modifier.testTag("send_comment_btn")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, "Send comment", tint = ElectricPurpleBright)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(
    track: VybesTrack,
    playlists: List<Playlist>,
    onSelectPlaylist: (Playlist) -> Unit,
    onCreateNewPlaylist: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var newTitle by remember { mutableStateOf("") }
    var collab by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        contentColor = TextPrimary,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text("Add to Playlist", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            Text("${track.title} • ${track.artist}", style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(14.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newTitle,
                    onValueChange = { newTitle = it },
                    placeholder = { Text("New playlist name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                    colors = vybesTextFieldColors()
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        if (newTitle.isNotBlank()) {
                            onCreateNewPlaylist(newTitle.trim(), collab)
                            newTitle = ""
                            onDismiss()
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)
                ) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Create")
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 6.dp)
            ) {
                Text("Collaborative playlist", style = MaterialTheme.typography.bodySmall, color = TextSecondary, modifier = Modifier.weight(1f))
                Switch(
                    checked = collab,
                    onCheckedChange = { collab = it },
                    colors = SwitchDefaults.colors(checkedTrackColor = ElectricPurple)
                )
            }

            Spacer(Modifier.height(10.dp))
            LazyColumn(
                modifier = Modifier.fillMaxWidth().height(220.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(playlists, key = { it.id }) { pl ->
                    LiquidGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        onClick = {
                            onSelectPlaylist(pl)
                            onDismiss()
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null, tint = SoftLavender)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pl.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                Text(
                                    "${pl.tracks.size} tracks${if (pl.collaborative) " • Collaborative" else ""}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareToDmSheet(
    header: String,
    currentUid: String,
    conversations: List<Conversation>,
    profiles: List<PublicProfile>,
    onSelectConversation: (Conversation) -> Unit,
    onSelectProfile: (PublicProfile) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        contentColor = TextPrimary,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(header, style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            Spacer(Modifier.height(12.dp))
            LazyColumn(
                modifier = Modifier.height(320.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (conversations.isNotEmpty()) {
                    item {
                        Text("Recent Chats", style = MaterialTheme.typography.labelMedium, color = SoftLavender)
                    }
                    items(conversations, key = { it.id }) { conv ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    onSelectConversation(conv)
                                    onDismiss()
                                }
                                .padding(vertical = 8.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            VybesAvatar(conv.displayAvatar(currentUid), conv.displayTitle(currentUid), size = 42.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(conv.displayTitle(currentUid), style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                Text(conv.lastMessage, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1)
                            }
                            Icon(Icons.AutoMirrored.Rounded.Send, "Send", tint = ElectricPurpleBright, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                val others = profiles.filter { it.userId != currentUid }
                if (others.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(6.dp))
                        Text("Creators", style = MaterialTheme.typography.labelMedium, color = SoftLavender)
                    }
                    items(others, key = { it.userId }) { p ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    onSelectProfile(p)
                                    onDismiss()
                                }
                                .padding(vertical = 8.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            VybesAvatar(p.avatarUrl, p.displayName, size = 42.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(p.displayName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                Text("@${p.username}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                            Icon(Icons.AutoMirrored.Rounded.Send, "Send", tint = NeonCyan, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackPickerSheet(
    tracks: List<VybesTrack>,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onPickTrack: (VybesTrack) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = ObsidianSurface,
        contentColor = TextPrimary,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(520.dp)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Text("Attach Full-Length Music", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = TextSecondary) },
                placeholder = { Text("Search Audius full tracks...") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = vybesTextFieldColors()
            )
            Spacer(Modifier.height(10.dp))
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(tracks, key = { it.trackId }) { track ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                onPickTrack(track)
                                onDismiss()
                            }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(ElevatedGlass),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.MusicNote, null, tint = SoftLavender, modifier = Modifier.size(20.dp))
                            if (track.artworkUrl.isNotBlank()) {
                                AsyncImage(
                                    model = track.artworkUrl,
                                    contentDescription = track.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(track.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${track.artist} • ${MediaUtils.formatDuration(track.durationMs)}", style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1)
                        }
                        Text("ATTACH", style = MaterialTheme.typography.labelSmall, color = ElectricPurpleBright)
                    }
                }
            }
        }
    }
}

@Composable
fun StoryViewerModal(
    story: Story,
    isPlayingAttached: Boolean,
    onPlayAttached: (VybesTrack) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MidnightBlack)
    ) {
        AsyncImage(
            model = story.mediaUrl,
            contentDescription = story.caption,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0x99000000), Color.Transparent, Color(0xBB000000))
                    )
                )
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            VybesAvatar(story.authorAvatarUrl, story.authorName, size = 40.dp, showRing = true)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(story.authorName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Text(MediaUtils.formatRelativeTime(story.createdAt), style = MaterialTheme.typography.labelSmall, color = SoftLavender)
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, "Close story", tint = TextPrimary)
            }
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val attached = story.toAttachedTrackOrNull()
            if (attached != null) {
                LiquidGlassCard(
                    shape = RoundedCornerShape(50),
                    borderColor = ElectricPurpleBright.copy(alpha = 0.6f),
                    onClick = { onPlayAttached(attached) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        VybesEqualizer(isPlaying = isPlayingAttached, barCount = 4, modifier = Modifier.size(18.dp, 14.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${attached.title} • ${attached.artist}",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            if (story.caption.isNotBlank()) {
                Text(story.caption, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditProfileSheet(
    profile: PublicProfile,
    onPickAvatar: () -> Unit,
    pendingAvatarUrl: String?,
    onSave: (String, String, String, String, String?) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(profile.displayName) }
    var username by remember { mutableStateOf(profile.username) }
    var bio by remember { mutableStateOf(profile.bio) }
    var website by remember { mutableStateOf(profile.website) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = ObsidianSurface,
        contentColor = TextPrimary,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Edit Profile", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            Row(verticalAlignment = Alignment.CenterVertically) {
                VybesAvatar(pendingAvatarUrl ?: profile.avatarUrl, name.ifBlank { "V" }, size = 64.dp, showRing = true)
                Spacer(Modifier.width(14.dp))
                TextButton(onClick = onPickAvatar) {
                    Text("Change Photo", color = SoftLavender)
                }
            }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Display Name") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = vybesTextFieldColors()
            )
            OutlinedTextField(
                value = username,
                onValueChange = { username = it.replace(" ", "") },
                label = { Text("Unique Username") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = vybesTextFieldColors()
            )
            OutlinedTextField(
                value = bio,
                onValueChange = { bio = it },
                label = { Text("Bio") },
                maxLines = 3,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = vybesTextFieldColors()
            )
            OutlinedTextField(
                value = website,
                onValueChange = { website = it },
                label = { Text("Website (optional)") },
                placeholder = { Text("https://yoursite.com") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = vybesTextFieldColors()
            )
            Button(
                onClick = {
                    onSave(name, username, bio, website, pendingAvatarUrl)
                    onDismiss()
                },
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Text("Save Changes", fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacySettingsSheet(
    privateUser: UserPrivate?,
    onSave: (Boolean, Boolean, Boolean, Boolean, Boolean) -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit
) {
    var privateAccount by remember(privateUser) { mutableStateOf(privateUser?.privateAccount ?: false) }
    var showMusic by remember(privateUser) { mutableStateOf(privateUser?.showMusicActivity ?: true) }
    var notifyLikes by remember(privateUser) { mutableStateOf(privateUser?.notifyLikes ?: true) }
    var notifyComments by remember(privateUser) { mutableStateOf(privateUser?.notifyComments ?: true) }
    var notifyMessages by remember(privateUser) { mutableStateOf(privateUser?.notifyMessages ?: true) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = ObsidianSurface,
        contentColor = TextPrimary,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Privacy & Settings", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            SettingSwitch("Private Account", "Approve who can see your full activity", privateAccount) { privateAccount = it }
            SettingSwitch("Share Music Activity", "Show currently playing track on your profile", showMusic) { showMusic = it }
            SettingSwitch("Like Notifications", "Alerts when someone likes your posts", notifyLikes) { notifyLikes = it }
            SettingSwitch("Comment Notifications", "Alerts for new comments", notifyComments) { notifyComments = it }
            SettingSwitch("Message Notifications", "Alerts for DMs and group chats", notifyMessages) { notifyMessages = it }
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = {
                    onSave(privateAccount, showMusic, notifyLikes, notifyComments, notifyMessages)
                    onDismiss()
                },
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Text("Save Preferences", fontWeight = FontWeight.Bold)
            }
            Surface(
                onClick = {
                    onDismiss()
                    onSignOut()
                },
                shape = RoundedCornerShape(16.dp),
                color = CoralError.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, CoralError.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("Sign Out", color = CoralError, style = MaterialTheme.typography.labelLarge)
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun SettingSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = ElectricPurple)
        )
    }
}

@Composable
fun vybesTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = ElectricPurpleBright,
    unfocusedBorderColor = GlassBorder,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    focusedPlaceholderColor = TextMuted,
    unfocusedPlaceholderColor = TextMuted,
    focusedLabelColor = SoftLavender,
    unfocusedLabelColor = TextSecondary,
    cursorColor = ElectricPurpleBright,
    focusedContainerColor = Color(0x88141322),
    unfocusedContainerColor = Color(0x66141322)
)

@Composable
fun AttachedTrackPill(
    track: VybesTrack,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = ElectricPurple.copy(alpha = 0.22f),
        border = BorderStroke(1.dp, ElectricPurpleBright.copy(alpha = 0.55f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isPlaying) {
                VybesEqualizer(isPlaying = true, barCount = 3, modifier = Modifier.size(14.dp, 12.dp))
            } else {
                Icon(Icons.Rounded.GraphicEq, null, tint = SoftLavender, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = "${track.title} • ${track.artist}",
                style = MaterialTheme.typography.labelSmall,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (track.durationMs > 0L) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = MediaUtils.formatDuration(track.durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = NeonCyan
                )
            }
        }
    }
}

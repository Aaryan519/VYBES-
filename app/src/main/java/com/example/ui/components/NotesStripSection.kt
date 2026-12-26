package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.NoteItem
import com.example.data.model.PublicProfile
import com.example.data.model.VybesTrack
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VybesAvatar

/**
 * Instagram-style 24h Notes horizontal strip with composer, music attachment,
 * Close Friends badge, like toggle, and direct-message reply.
 */
@Composable
fun NotesStripSection(
    myProfile: PublicProfile,
    notes: List<NoteItem>,
    availableTracks: List<VybesTrack>,
    onPublishNote: (text: String, emoji: String, audience: String, track: VybesTrack?) -> Unit,
    onDeleteMyNote: () -> Unit,
    onToggleLikeNote: (NoteItem) -> Unit,
    onReplyToNote: (NoteItem, String) -> Unit,
    onPlayTrack: (VybesTrack) -> Unit
) {
    val myNote = notes.firstOrNull { it.userId == myProfile.userId }
    val otherNotes = notes.filter { it.userId != myProfile.userId }

    var showComposer by remember { mutableStateOf(false) }
    var viewingNote by remember { mutableStateOf<NoteItem?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            "Notes • 24h",
            style = MaterialTheme.typography.labelMedium,
            color = SoftLavender,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "my_note") {
                NoteBubbleCard(
                    avatarUrl = myProfile.avatarUrl,
                    label = "Your Note",
                    bubbleText = myNote?.let {
                        buildString {
                            if (it.emoji.isNotBlank()) append("${it.emoji} ")
                            if (it.text.isNotBlank()) append(it.text)
                            else if (it.attachedTrackTitle.isNotBlank()) append(it.attachedTrackTitle)
                        }
                    } ?: "Share a vibe…",
                    hasMusic = myNote?.attachedTrackId?.isNotBlank() == true,
                    isCloseFriends = myNote?.audience == "CLOSE_FRIENDS",
                    isMeEmpty = myNote == null,
                    likesCount = myNote?.likedByUids?.size ?: 0,
                    onClick = {
                        if (myNote == null) showComposer = true
                        else viewingNote = myNote
                    },
                    modifier = Modifier.testTag("my_note_bubble")
                )
            }

            items(otherNotes, key = { it.userId }) { note ->
                NoteBubbleCard(
                    avatarUrl = note.authorAvatarUrl,
                    label = note.authorUsername.ifBlank { note.authorName.substringBefore(' ') },
                    bubbleText = buildString {
                        if (note.emoji.isNotBlank()) append("${note.emoji} ")
                        if (note.text.isNotBlank()) append(note.text)
                        else if (note.attachedTrackTitle.isNotBlank()) append(note.attachedTrackTitle)
                    },
                    hasMusic = note.attachedTrackId.isNotBlank(),
                    isCloseFriends = note.audience == "CLOSE_FRIENDS",
                    isMeEmpty = false,
                    likesCount = note.likedByUids.size,
                    onClick = { viewingNote = note },
                    modifier = Modifier.testTag("note_bubble_${note.userId}")
                )
            }
        }
    }

    if (showComposer) {
        NoteComposerDialog(
            initialNote = myNote,
            availableTracks = availableTracks,
            onPublish = { text, emoji, audience, track ->
                onPublishNote(text, emoji, audience, track)
                showComposer = false
            },
            onDismiss = { showComposer = false }
        )
    }

    viewingNote?.let { active ->
        val latest = notes.firstOrNull { it.userId == active.userId } ?: active
        val isMine = latest.userId == myProfile.userId
        val liked = myProfile.userId in latest.likedByUids
        NoteViewerDialog(
            note = latest,
            isMine = isMine,
            liked = liked,
            onToggleLike = { onToggleLikeNote(latest) },
            onPlayTrack = onPlayTrack,
            onReply = { reply ->
                onReplyToNote(latest, reply)
                viewingNote = null
            },
            onReplace = {
                viewingNote = null
                showComposer = true
            },
            onDelete = {
                onDeleteMyNote()
                viewingNote = null
            },
            onDismiss = { viewingNote = null }
        )
    }
}

@Composable
private fun NoteBubbleCard(
    avatarUrl: String,
    label: String,
    bubbleText: String,
    hasMusic: Boolean,
    isCloseFriends: Boolean,
    isMeEmpty: Boolean,
    likesCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .width(82.dp)
            .clickable(onClick = onClick)
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (isCloseFriends) EmeraldLive.copy(alpha = 0.22f) else ElevatedGlass,
            border = BorderStroke(
                1.dp,
                when {
                    isCloseFriends -> EmeraldLive.copy(alpha = 0.6f)
                    hasMusic -> NeonCyan.copy(alpha = 0.55f)
                    else -> GlassBorder
                }
            ),
            modifier = Modifier.fillMaxWidth().height(42.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (hasMusic) {
                    Icon(Icons.Rounded.MusicNote, null, tint = NeonCyan, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(2.dp))
                }
                Text(
                    bubbleText,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    color = if (isMeEmpty) TextMuted else TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Box(contentAlignment = Alignment.BottomEnd) {
            VybesAvatar(avatarUrl, label, size = 50.dp, showRing = isCloseFriends || hasMusic)
            if (isMeEmpty) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(ElectricPurple),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Add, "Add Note", tint = Color.White, modifier = Modifier.size(14.dp))
                }
            } else if (isCloseFriends) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(EmeraldLive),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Star, "Close Friends", tint = Color.White, modifier = Modifier.size(11.dp))
                }
            } else if (likesCount > 0) {
                Surface(shape = RoundedCornerShape(50), color = CoralError) {
                    Text(
                        "$likesCount",
                        fontSize = 9.sp,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun NoteComposerDialog(
    initialNote: NoteItem?,
    availableTracks: List<VybesTrack>,
    onPublish: (text: String, emoji: String, audience: String, track: VybesTrack?) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(initialNote?.text.orEmpty()) }
    var emoji by remember { mutableStateOf(initialNote?.emoji.orEmpty()) }
    var audience by remember { mutableStateOf(initialNote?.audience ?: "FOLLOWERS") }
    var selectedTrack by remember { mutableStateOf(initialNote?.toAttachedTrackOrNull()) }
    val emojiOptions = listOf("✨", "🎧", "🔥", "💜", "🌙", "☕", "🚀", "😭")

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text("Share a Note", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(60) },
                    label = { Text("Share a thought (60 chars)") },
                    supportingText = { Text("${text.length}/60 • Expires in 24h", color = TextMuted) },
                    colors = vybesTextFieldColors(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("note_text_input")
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(emojiOptions) { e ->
                        FilterChip(
                            selected = emoji == e,
                            onClick = { emoji = if (emoji == e) "" else e },
                            label = { Text(e) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ElectricPurple)
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = audience == "PUBLIC",
                        onClick = { audience = "PUBLIC" },
                        label = { Text("Public") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = NeonCyan.copy(alpha = 0.25f))
                    )
                    FilterChip(
                        selected = audience == "FOLLOWERS",
                        onClick = { audience = "FOLLOWERS" },
                        label = { Text("Followers") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ElectricPurple)
                    )
                    FilterChip(
                        selected = audience == "CLOSE_FRIENDS",
                        onClick = { audience = "CLOSE_FRIENDS" },
                        label = { Text("Close Friends") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = EmeraldLive)
                    )
                }
                if (availableTracks.isNotEmpty()) {
                    Text("Attach a song (optional)", style = MaterialTheme.typography.labelMedium, color = SoftLavender)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(availableTracks.take(8), key = { it.trackId }) { track ->
                            val picked = selectedTrack?.trackId == track.trackId
                            FilterChip(
                                selected = picked,
                                onClick = { selectedTrack = if (picked) null else track },
                                leadingIcon = { Icon(Icons.Rounded.MusicNote, null, modifier = Modifier.size(14.dp)) },
                                label = { Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = NeonCyan.copy(alpha = 0.25f))
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onPublish(text, emoji, audience, selectedTrack) },
                enabled = text.isNotBlank() || emoji.isNotBlank() || selectedTrack != null,
                colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                modifier = Modifier.height(48.dp).testTag("note_publish_btn")
            ) {
                Text("Share")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}

@Composable
private fun NoteViewerDialog(
    note: NoteItem,
    isMine: Boolean,
    liked: Boolean,
    onToggleLike: () -> Unit,
    onPlayTrack: (VybesTrack) -> Unit,
    onReply: (String) -> Unit,
    onReplace: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    var replyText by remember { mutableStateOf("") }
    val attached = note.toAttachedTrackOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VybesAvatar(note.authorAvatarUrl, note.authorName, size = 34.dp, showRing = note.audience == "CLOSE_FRIENDS")
                Column(Modifier.weight(1f)) {
                    Text(note.authorName, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(
                        if (note.audience == "CLOSE_FRIENDS") "Close Friends Note" else "Followers Note",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (note.audience == "CLOSE_FRIENDS") EmeraldLive else TextMuted
                    )
                }
                if (isMine) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Rounded.DeleteOutline, "Delete Note", tint = CoralError)
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val content = buildString {
                    if (note.emoji.isNotBlank()) append("${note.emoji} ")
                    append(note.text)
                }.trim()
                if (content.isNotBlank()) {
                    Text(content, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
                }
                if (attached != null) {
                    Surface(
                        onClick = { onPlayTrack(attached) },
                        shape = RoundedCornerShape(14.dp),
                        color = ElevatedGlass,
                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, "Play attached song", tint = NeonCyan)
                            Column(Modifier.weight(1f)) {
                                Text(attached.title, style = MaterialTheme.typography.labelLarge, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(attached.artist, style = MaterialTheme.typography.labelSmall, color = TextSecondary, maxLines = 1)
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(onClick = onToggleLike, modifier = Modifier.testTag("note_like_btn")) {
                        Icon(
                            if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = if (liked) "Unlike Note" else "Like Note",
                            tint = if (liked) CoralError else SoftLavender
                        )
                    }
                    Text("${note.likedByUids.size} like(s)", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                }
                if (!isMine) {
                    OutlinedTextField(
                        value = replyText,
                        onValueChange = { replyText = it.take(300) },
                        label = { Text("Reply via DM…") },
                        colors = vybesTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("note_reply_input")
                    )
                }
            }
        },
        confirmButton = {
            if (isMine) {
                Button(
                    onClick = onReplace,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                    modifier = Modifier.height(48.dp)
                ) { Text("Leave New Note") }
            } else {
                Button(
                    onClick = { onReply(replyText) },
                    enabled = replyText.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                    modifier = Modifier.height(48.dp).testTag("note_send_reply_btn")
                ) { Text("Send Reply") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
                Text("Close", color = TextSecondary)
            }
        }
    )
}

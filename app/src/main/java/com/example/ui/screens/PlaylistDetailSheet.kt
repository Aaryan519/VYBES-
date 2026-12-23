package com.example.ui.screens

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.Playlist
import com.example.data.model.VybesTrack
import com.example.ui.components.vybesTextFieldColors
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.MidnightBlack
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VybesEmptyState
import com.example.ui.viewmodel.SocialViewModel
import com.example.util.MediaUtils
import kotlinx.coroutines.launch

@Composable
fun PlaylistDetailScreen(
    playlist: Playlist,
    socialVm: SocialViewModel,
    onPlayTracks: (VybesTrack, List<VybesTrack>) -> Unit,
    onSharePlaylist: (Playlist) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val scope = rememberCoroutineScope()
    val isOwner = playlist.ownerId == socialVm.currentUserId
    val canEditTracks = isOwner || (playlist.collaborative && playlist.collaboratorUids.contains(socialVm.currentUserId))

    var tracks by remember(playlist.tracks) { mutableStateOf(playlist.parsedTracks()) }
    var editing by remember { mutableStateOf(false) }
    var title by remember(playlist.title) { mutableStateOf(playlist.title) }
    var desc by remember(playlist.description) { mutableStateOf(playlist.description) }
    var collab by remember(playlist.collaborative) { mutableStateOf(playlist.collaborative) }
    var publicVis by remember(playlist.publicVisible) { mutableStateOf(playlist.publicVisible) }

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
            Text(playlist.title, style = MaterialTheme.typography.titleLarge, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            IconButton(onClick = { onSharePlaylist(playlist) }) {
                Icon(Icons.Rounded.Share, "Share playlist", tint = SoftLavender)
            }
            if (isOwner) {
                IconButton(onClick = {
                    scope.launch {
                        socialVm.repository.deletePlaylist(playlist.id)
                            .onSuccess {
                                socialVm.showToast("Playlist deleted")
                                onDismiss()
                            }
                    }
                }) {
                    Icon(Icons.Rounded.DeleteOutline, "Delete playlist", tint = CoralError)
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                LiquidGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (editing && isOwner) {
                            OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true, colors = vybesTextFieldColors(), modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(desc, { desc = it }, label = { Text("Description") }, colors = vybesTextFieldColors(), modifier = Modifier.fillMaxWidth())
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Collaborative", color = TextPrimary, modifier = Modifier.weight(1f))
                                Switch(collab, { collab = it }, colors = SwitchDefaults.colors(checkedTrackColor = ElectricPurple))
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Public", color = TextPrimary, modifier = Modifier.weight(1f))
                                Switch(publicVis, { publicVis = it }, colors = SwitchDefaults.colors(checkedTrackColor = ElectricPurple))
                            }
                            Button(
                                onClick = {
                                    scope.launch {
                                        socialVm.repository.updatePlaylistMeta(
                                            playlist.id, title, desc, collab, publicVis, playlist.collaboratorUids
                                        ).onSuccess {
                                            editing = false
                                            socialVm.showToast("Playlist updated")
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Save")
                            }
                        } else {
                            Text(playlist.title, style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                            if (playlist.description.isNotBlank()) {
                                Text(playlist.description, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                            }
                            Text(
                                "${tracks.size} tracks • by ${playlist.ownerName}${if (playlist.collaborative) " • Collaborative" else ""}",
                                style = MaterialTheme.typography.labelSmall,
                                color = NeonCyan
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { tracks.firstOrNull()?.let { onPlayTracks(it, tracks) } },
                                    enabled = tracks.isNotEmpty(),
                                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Play All", fontWeight = FontWeight.Bold)
                                }
                                if (isOwner) {
                                    Surface(
                                        onClick = { editing = true },
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, ElectricPurpleBright),
                                        color = ElectricPurple.copy(alpha = 0.16f),
                                        modifier = Modifier.height(48.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 18.dp)) {
                                            Text("Edit", color = SoftLavender, style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (tracks.isEmpty()) {
                item {
                    VybesEmptyState(
                        Icons.Rounded.LibraryMusic,
                        "Empty playlist",
                        "Tap the playlist icon on any song to add it here."
                    )
                }
            } else {
                itemsIndexed(tracks, key = { idx, t -> "${t.trackId}_$idx" }) { idx, track ->
                    LiquidGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        onClick = { onPlayTracks(track, tracks) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(track.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${track.artist} • ${MediaUtils.formatDuration(track.durationMs)}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                            if (canEditTracks) {
                                if (idx > 0) {
                                    IconButton(onClick = {
                                        val mutable = tracks.toMutableList()
                                        val item = mutable.removeAt(idx)
                                        mutable.add(idx - 1, item)
                                        tracks = mutable
                                        scope.launch { socialVm.repository.updatePlaylistTracks(playlist.id, mutable) }
                                    }) {
                                        Icon(Icons.Rounded.ArrowUpward, "Move up", tint = TextSecondary, modifier = Modifier.size(18.dp))
                                    }
                                }
                                if (idx < tracks.lastIndex) {
                                    IconButton(onClick = {
                                        val mutable = tracks.toMutableList()
                                        val item = mutable.removeAt(idx)
                                        mutable.add(idx + 1, item)
                                        tracks = mutable
                                        scope.launch { socialVm.repository.updatePlaylistTracks(playlist.id, mutable) }
                                    }) {
                                        Icon(Icons.Rounded.ArrowDownward, "Move down", tint = TextSecondary, modifier = Modifier.size(18.dp))
                                    }
                                }
                                IconButton(onClick = {
                                    val mutable = tracks.toMutableList().apply { removeAt(idx) }
                                    tracks = mutable
                                    scope.launch { socialVm.repository.updatePlaylistTracks(playlist.id, mutable) }
                                }) {
                                    Icon(Icons.Rounded.Close, "Remove track", tint = TextMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.model.Reel
import com.example.data.model.ReelSoundSummary
import com.example.data.model.VybesTrack
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.SocialViewModel
import com.example.util.MediaUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundDetailSheet(
    sound: ReelSoundSummary,
    socialVm: SocialViewModel,
    onPlayTrack: (VybesTrack) -> Unit,
    onSelectReel: (Reel) -> Unit,
    onDismiss: () -> Unit
) {
    val soundReelsPage by socialVm.pagination.soundReels.state.collectAsState()

    LaunchedEffect(sound.trackId) {
        if (sound.trackId.isNotBlank()) {
            socialVm.pagination.loadReelsBySound(sound.trackId, reset = true)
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
                .height(480.dp)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(ElevatedGlass),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (sound.originalAudio) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                        null,
                        tint = NeonCyan,
                        modifier = Modifier.size(28.dp)
                    )
                    if (sound.artworkUrl.isNotBlank()) {
                        AsyncImage(
                            model = sound.artworkUrl,
                            contentDescription = sound.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        sound.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (sound.originalAudio) "Original audio • ${sound.artist}" else sound.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (sound.durationMs > 0L) {
                        Text(
                            MediaUtils.formatDuration(sound.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                }
            }

            if (sound.trackId.isNotBlank() && sound.streamUrl.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        onPlayTrack(
                            VybesTrack(
                                trackId = sound.trackId,
                                title = sound.title,
                                artist = sound.artist,
                                artworkUrl = sound.artworkUrl,
                                streamUrl = sound.streamUrl,
                                durationMs = sound.durationMs,
                                provider = "AUDIUS",
                                fullTrackAvailable = true
                            )
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                    modifier = Modifier.fillMaxWidth().testTag("sound_detail_play_btn")
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Play Full Track")
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                if (sound.originalAudio) "Original Audio Source" else "Reels Using This Sound",
                style = MaterialTheme.typography.titleSmall,
                color = SoftLavender
            )
            Spacer(Modifier.height(8.dp))

            when {
                sound.trackId.isBlank() -> {
                    Surface(
                        color = ElevatedGlass,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "This Reel uses original audio recorded by ${sound.artist}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
                soundReelsPage.isInitialLoading -> {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = ElectricPurpleBright)
                    }
                }
                soundReelsPage.items.isEmpty() -> {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(
                            soundReelsPage.error ?: "No public Reels found with this sound yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(soundReelsPage.items.chunked(3)) { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                row.forEach { reel ->
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(0.72f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(ElevatedGlass)
                                            .clickable {
                                                onSelectReel(reel)
                                                onDismiss()
                                            }
                                            .testTag("sound_reel_tile_${reel.id}")
                                    ) {
                                        AsyncImage(
                                            model = reel.mediaUrl,
                                            contentDescription = reel.caption.ifBlank { "Reel by ${reel.authorName}" },
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        if (reel.viewsCount > 0L) {
                                            Surface(
                                                color = ObsidianSurface.copy(alpha = 0.72f),
                                                shape = RoundedCornerShape(50),
                                                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                                            ) {
                                                Text(
                                                    "${MediaUtils.formatCount(reel.viewsCount)} views",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = TextPrimary,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                        if (soundReelsPage.hasMore) {
                            item(key = "sound_reels_more") {
                                Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                    if (soundReelsPage.isLoadingMore) {
                                        CircularProgressIndicator(color = ElectricPurpleBright, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                    } else {
                                        TextButton(onClick = { socialVm.pagination.loadReelsBySound(sound.trackId, reset = false) }) {
                                            Text("Load more Reels", color = SoftLavender)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.model.MusicPlayerState
import com.example.data.model.RepeatMode
import com.example.data.model.SleepTimerOption
import com.example.data.model.VybesTrack
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.MidnightBlack
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonPink
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VybesEqualizer
import com.example.ui.theme.VybesPulseBadge
import com.example.util.MediaUtils

private enum class NowPlayingTab { ARTWORK, LYRICS, QUEUE, AUDIO_FX }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NowPlayingSheet(
    state: MusicPlayerState,
    isLiked: Boolean,
    isDownloaded: Boolean,
    isDownloading: Boolean,
    onDismiss: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleLike: (VybesTrack) -> Unit,
    onAddToPlaylist: (VybesTrack) -> Unit,
    onShareTrack: (VybesTrack) -> Unit,
    onDownloadTrack: (VybesTrack) -> Unit,
    onJumpToQueueIndex: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onRemoveQueueItem: (Int) -> Unit,
    onSetEqBand: (Short, Short) -> Unit,
    onSetBassBoost: (Int) -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetSleepTimer: (SleepTimerOption) -> Unit
) {
    BackHandler(onBack = onDismiss)
    val track = state.currentTrack ?: return
    var activeTab by remember { mutableStateOf(NowPlayingTab.ARTWORK) }
    val glowColor by animateColorAsState(
        targetValue = state.dominantColor,
        animationSpec = tween(700),
        label = "artwork_glow"
    )
    var sliderDragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        glowColor.copy(alpha = 0.55f),
                        Color(0xFF140E24),
                        MidnightBlack,
                        MidnightBlack
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp)
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("now_playing_close")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Minimize player",
                        tint = TextPrimary,
                        modifier = Modifier.size(32.dp)
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "NOW PLAYING",
                        style = MaterialTheme.typography.labelSmall,
                        color = SoftLavender
                    )
                    VybesPulseBadge(
                        text = track.sourceBadge(),
                        color = if (track.fullTrackAvailable) EmeraldLive else NeonPink
                    )
                }
                IconButton(
                    onClick = { onShareTrack(track) },
                    modifier = Modifier.testTag("now_playing_share")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = "Share track to DM",
                        tint = TextPrimary
                    )
                }
            }

            // Main content switcher
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                AnimatedContent(targetState = activeTab, label = "player_tab") { tab ->
                    when (tab) {
                        NowPlayingTab.ARTWORK -> ArtworkView(track, state)
                        NowPlayingTab.LYRICS -> LyricsView(state, onSeek)
                        NowPlayingTab.QUEUE -> QueueView(
                            state = state,
                            onJump = onJumpToQueueIndex,
                            onMove = onMoveQueueItem,
                            onRemove = onRemoveQueueItem
                        )
                        NowPlayingTab.AUDIO_FX -> AudioFxView(
                            state = state,
                            onSetEqBand = onSetEqBand,
                            onSetBassBoost = onSetBassBoost,
                            onSetSpeed = onSetSpeed,
                            onSetSleepTimer = onSetSleepTimer
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Track Info & Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { onToggleLike(track) }, modifier = Modifier.testTag("player_like_btn")) {
                    Icon(
                        imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (isLiked) "Unlike song" else "Like song",
                        tint = if (isLiked) NeonPink else TextPrimary
                    )
                }
                IconButton(onClick = { onAddToPlaylist(track) }, modifier = Modifier.testTag("player_playlist_btn")) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = "Add to playlist",
                        tint = TextPrimary
                    )
                }
                if (track.downloadable || isDownloaded) {
                    IconButton(
                        onClick = { if (!isDownloading && !isDownloaded) onDownloadTrack(track) },
                        modifier = Modifier.testTag("player_download_btn")
                    ) {
                        when {
                            isDownloading -> CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = ElectricPurpleBright,
                                strokeWidth = 2.dp
                            )
                            isDownloaded -> Icon(
                                imageVector = Icons.Rounded.DownloadDone,
                                contentDescription = "Downloaded offline",
                                tint = EmeraldLive
                            )
                            else -> Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = "Download full track offline",
                                tint = TextPrimary
                            )
                        }
                    }
                }
            }

            if (state.errorMessage != null) {
                Text(
                    text = state.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = CoralError,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            // Progress Slider
            val durFloat = state.durationMs.coerceAtLeast(1L).toFloat()
            val posValue = if (sliderDragging) dragPosition else state.positionMs.toFloat().coerceIn(0f, durFloat)
            Slider(
                value = posValue,
                onValueChange = {
                    sliderDragging = true
                    dragPosition = it
                },
                onValueChangeFinished = {
                    sliderDragging = false
                    onSeek(dragPosition.toLong())
                },
                valueRange = 0f..durFloat,
                colors = SliderDefaults.colors(
                    thumbColor = TextPrimary,
                    activeTrackColor = glowColor.takeIf { it != Color.Transparent } ?: ElectricPurpleBright,
                    inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = MediaUtils.formatDuration(posValue.toLong()),
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
                if (state.sleepRemainingSeconds > 0L) {
                    Text(
                        text = "Sleep ${MediaUtils.formatDuration(state.sleepRemainingSeconds * 1000L)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonCyan
                    )
                }
                Text(
                    text = MediaUtils.formatDuration(state.durationMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
            }

            // Transport controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onToggleShuffle, modifier = Modifier.testTag("player_shuffle_btn")) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = "Toggle shuffle",
                        tint = if (state.shuffleEnabled) NeonCyan else TextSecondary
                    )
                }
                IconButton(onClick = onPrevious, modifier = Modifier.testTag("player_prev_btn")) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "Previous track",
                        tint = TextPrimary,
                        modifier = Modifier.size(34.dp)
                    )
                }
                Surface(
                    onClick = onTogglePlay,
                    shape = CircleShape,
                    color = TextPrimary,
                    modifier = Modifier
                        .size(68.dp)
                        .testTag("player_play_pause_btn")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (state.isBuffering) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(26.dp),
                                color = MidnightBlack,
                                strokeWidth = 2.5.dp
                            )
                        } else {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (state.isPlaying) "Pause" else "Play",
                                tint = MidnightBlack,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }
                }
                IconButton(onClick = onNext, modifier = Modifier.testTag("player_next_btn")) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next track",
                        tint = TextPrimary,
                        modifier = Modifier.size(34.dp)
                    )
                }
                IconButton(onClick = onCycleRepeat, modifier = Modifier.testTag("player_repeat_btn")) {
                    Icon(
                        imageVector = if (state.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        contentDescription = "Cycle repeat mode",
                        tint = if (state.repeatMode != RepeatMode.OFF) NeonCyan else TextSecondary
                    )
                }
            }

            // Bottom mode bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                ModeChip("Artwork", Icons.Rounded.MusicNote, activeTab == NowPlayingTab.ARTWORK) {
                    activeTab = NowPlayingTab.ARTWORK
                }
                ModeChip("Lyrics", Icons.Rounded.Lyrics, activeTab == NowPlayingTab.LYRICS) {
                    activeTab = NowPlayingTab.LYRICS
                }
                ModeChip("Queue", Icons.AutoMirrored.Rounded.QueueMusic, activeTab == NowPlayingTab.QUEUE) {
                    activeTab = NowPlayingTab.QUEUE
                }
                ModeChip("Audio FX", Icons.Rounded.Equalizer, activeTab == NowPlayingTab.AUDIO_FX) {
                    activeTab = NowPlayingTab.AUDIO_FX
                }
            }
        }
    }
}

@Composable
private fun ModeChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) ElectricPurple.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.06f),
        border = BorderStroke(1.dp, if (selected) ElectricPurpleBright else GlassBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) SoftLavender else TextSecondary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) TextPrimary else TextSecondary
            )
        }
    }
}

@Composable
private fun ArtworkView(track: VybesTrack, state: MusicPlayerState) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.84f)
                .aspectRatio(1f),
            shape = RoundedCornerShape(28.dp),
            color = ElevatedGlass,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
            shadowElevation = 24.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = SoftLavender.copy(alpha = 0.5f),
                    modifier = Modifier.size(72.dp)
                )
                if (track.artworkUrl.isNotBlank()) {
                    AsyncImage(
                        model = track.artworkUrl,
                        contentDescription = "${track.title} album art",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        VybesEqualizer(
            isPlaying = state.isPlaying,
            barCount = 16,
            color = state.dominantColor,
            secondaryColor = NeonCyan,
            modifier = Modifier
                .fillMaxWidth(0.55f)
                .height(26.dp)
        )
    }
}

@Composable
private fun LyricsView(state: MusicPlayerState, onSeek: (Long) -> Unit) {
    val listState = rememberLazyListState()
    val activeIdx = remember(state.positionMs, state.lyrics) {
        state.lyrics.indexOfLast { it.timestampMs <= state.positionMs }.coerceAtLeast(0)
    }
    LaunchedEffect(activeIdx) {
        if (state.lyrics.isNotEmpty() && activeIdx in state.lyrics.indices) {
            listState.animateScrollToItem((activeIdx - 2).coerceAtLeast(0))
        }
    }

    LiquidGlassCard(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 8.dp),
        containerColor = Color(0x800D0D16)
    ) {
        when {
            state.lyricsLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = ElectricPurpleBright)
                    Spacer(Modifier.height(12.dp))
                    Text("Fetching synced lyrics from LRCLIB...", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                }
            }
            state.lyrics.isNotEmpty() -> LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(state.lyrics) { index, line ->
                    val active = index == activeIdx
                    Text(
                        text = line.text,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = if (active) 22.sp else 18.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (active) TextPrimary else TextMuted,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSeek(line.timestampMs) }
                            .padding(vertical = 4.dp)
                    )
                }
            }
            state.plainLyrics.isNotBlank() -> LazyColumn(
                contentPadding = PaddingValues(20.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                item {
                    Text(
                        text = state.plainLyrics,
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 28.sp),
                        color = TextPrimary
                    )
                }
            }
            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Synchronized lyrics aren't available on LRCLIB for this track yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(24.dp)
                )
            }
        }
    }
}

@Composable
private fun QueueView(
    state: MusicPlayerState,
    onJump: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onRemove: (Int) -> Unit
) {
    LiquidGlassCard(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 8.dp),
        containerColor = Color(0x8A0D0D16)
    ) {
        Column(Modifier.fillMaxSize()) {
            Text(
                text = "Up Next (${state.queue.size})",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                modifier = Modifier.padding(16.dp)
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                itemsIndexed(state.queue, key = { idx, t -> "${t.trackId}_$idx" }) { index, track ->
                    val current = index == state.currentIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (current) ElectricPurple.copy(alpha = 0.22f) else Color.Transparent)
                            .clickable { onJump(index) }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (current) SoftLavender else TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${track.artist} • ${MediaUtils.formatDuration(track.durationMs)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (index > 0) {
                            IconButton(onClick = { onMove(index, index - 1) }) {
                                Icon(Icons.Rounded.ArrowUpward, "Move up", tint = TextSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                        if (index < state.queue.lastIndex) {
                            IconButton(onClick = { onMove(index, index + 1) }) {
                                Icon(Icons.Rounded.ArrowDownward, "Move down", tint = TextSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                        IconButton(onClick = { onRemove(index) }) {
                            Icon(Icons.Rounded.Close, "Remove from queue", tint = TextMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AudioFxView(
    state: MusicPlayerState,
    onSetEqBand: (Short, Short) -> Unit,
    onSetBassBoost: (Int) -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetSleepTimer: (SleepTimerOption) -> Unit
) {
    val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    LiquidGlassCard(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 8.dp),
        containerColor = Color(0x8A0D0D16)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                Text("Equalizer", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                if (state.eqAvailable && state.eqBands.isNotEmpty()) {
                    state.eqBands.forEach { band ->
                        val freqLabel = if (band.centerFreqHz >= 1000) "${band.centerFreqHz / 1000} kHz" else "${band.centerFreqHz} Hz"
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = freqLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = SoftLavender,
                                modifier = Modifier.width(56.dp)
                            )
                            Slider(
                                value = band.levelMb.toFloat(),
                                onValueChange = { onSetEqBand(band.index, it.toInt().toShort()) },
                                valueRange = band.minMb.toFloat()..band.maxMb.toFloat(),
                                modifier = Modifier.weight(1f),
                                colors = SliderDefaults.colors(
                                    thumbColor = NeonCyan,
                                    activeTrackColor = ElectricPurpleBright
                                )
                            )
                            Text(
                                text = "${band.levelMb / 100} dB",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                modifier = Modifier.width(42.dp),
                                textAlign = TextAlign.End
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Hardware equalizer attaches automatically while audio plays on supported devices.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            item {
                Text("Bass Boost", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                if (state.bassBoostAvailable) {
                    Slider(
                        value = state.bassBoostStrength.toFloat(),
                        onValueChange = { onSetBassBoost(it.toInt()) },
                        valueRange = 0f..1000f,
                        colors = SliderDefaults.colors(thumbColor = NeonPink, activeTrackColor = NeonPink)
                    )
                } else {
                    Text(
                        text = "Bass boost is unavailable on this audio output.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            item {
                Text("Playback Speed", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    speeds.forEach { spd ->
                        FilterChip(
                            selected = state.playbackSpeed == spd,
                            onClick = { onSetSpeed(spd) },
                            label = { Text("${spd}x", style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricPurple,
                                selectedLabelColor = TextPrimary
                            )
                        )
                    }
                }
            }

            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Timer, null, tint = NeonCyan, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sleep Timer", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                }
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SleepTimerOption.entries.forEach { option ->
                        FilterChip(
                            selected = state.sleepTimerOption == option,
                            onClick = { onSetSleepTimer(option) },
                            label = { Text(option.label, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricPurple,
                                selectedLabelColor = TextPrimary
                            )
                        )
                    }
                }
            }
        }
    }
}

package com.example.vybesmusic.ui

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.example.R
import com.example.vybesmusic.model.DownloadProgress
import com.example.vybesmusic.model.LyricsResult
import com.example.vybesmusic.model.MusicPlayerSnapshot
import com.example.vybesmusic.model.MusicTrack
import com.example.vybesmusic.model.NowPlayingTab
import com.example.vybesmusic.model.RepeatMode
import com.example.vybesmusic.model.SleepTimerOption
import com.example.vybesmusic.model.formatMusicTime
import com.example.vybesmusic.playback.YouTubePlayerController
import com.example.vybesmusic.theme.EqualizerBars
import com.example.vybesmusic.theme.GlassElevation
import com.example.vybesmusic.theme.LiquidGlassContainer
import com.example.vybesmusic.theme.LocalLiquidGlass
import com.example.vybesmusic.theme.MusicBrandColors
import com.example.vybesmusic.theme.TrackArtworkThumb

@Composable
fun NowPlayingOverlay(
    state: MusicPlayerSnapshot,
    playerController: YouTubePlayerController,
    lyrics: LyricsResult?,
    isLiked: Boolean,
    isDownloaded: Boolean,
    downloadProgress: DownloadProgress?,
    onDismiss: () -> Unit,
    onSwitchMode: (NowPlayingTab) -> Unit,
    onToggleLike: (MusicTrack) -> Unit,
    onAddToPlaylist: (MusicTrack) -> Unit,
    onDownloadOrRemove: (MusicTrack) -> Unit,
    onSaveToDevice: (MusicTrack) -> Unit,
    onStartRadio: (MusicTrack) -> Unit,
    onOpenEffects: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onRetryLyrics: (MusicTrack) -> Unit,
    onToggleAutoplayRadio: (Boolean) -> Unit
) {
    val track = state.currentTrack ?: return
    val glass = LocalLiquidGlass.current

    var showQueuePanel by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }

    BackHandler {
        if (showQueuePanel) showQueuePanel = false else onDismiss()
    }

    val backdropBrush = Brush.verticalGradient(
        colors = listOf(
            glass.accentPrimary.copy(alpha = if (glass.isDark) 0.42f else 0.24f),
            glass.accentSecondary.copy(alpha = if (glass.isDark) 0.16f else 0.10f),
            glass.background
        )
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(glass.background)
            .background(backdropBrush)
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .padding(horizontal = 16.dp)
        ) {
            // Top Header: Minimize | Song/Lyrics/Video segmented capsule | Queue | More
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("music_np_minimize")) {
                    Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.vybes_music_cd_minimize), tint = glass.textPrimary, modifier = Modifier.size(30.dp))
                }

                // Segmented Liquid Glass Capsule
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    LiquidGlassContainer(
                        shape = CircleShape,
                        elevation = GlassElevation.MID,
                        shadowElevation = 4.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            listOf(
                                NowPlayingTab.SONG to stringResource(R.string.vybes_music_tab_song),
                                NowPlayingTab.LYRICS to stringResource(R.string.vybes_music_tab_lyrics),
                                NowPlayingTab.VIDEO to stringResource(R.string.vybes_music_tab_video)
                            ).forEach { (tab, label) ->
                                val selected = !showQueuePanel && state.activeMode == tab
                                val enabled = tab != NowPlayingTab.VIDEO || track.canOpenVideo
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (selected) glass.activePillBg else Color.Transparent)
                                        .clickable(enabled = enabled) {
                                            showQueuePanel = false
                                            onSwitchMode(tab)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                        .testTag("music_np_mode_${tab.name.lowercase()}")
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                                        color = when {
                                            selected -> glass.activePillText
                                            !enabled -> glass.textTertiary.copy(alpha = 0.45f)
                                            else -> glass.textPrimary
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                IconButton(
                    onClick = { showQueuePanel = !showQueuePanel },
                    modifier = Modifier.testTag("music_np_queue_toggle")
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.QueueMusic,
                        stringResource(R.string.vybes_music_cd_queue),
                        tint = if (showQueuePanel) MusicBrandColors.RedPlay else glass.textPrimary
                    )
                }

                Box {
                    IconButton(onClick = { showMoreMenu = true }, modifier = Modifier.testTag("music_np_more")) {
                        Icon(Icons.Rounded.MoreVert, stringResource(R.string.vybes_music_cd_more), tint = glass.textPrimary)
                    }
                    DropdownMenu(
                        expanded = showMoreMenu,
                        onDismissRequest = { showMoreMenu = false },
                        containerColor = glass.elevatedSurface
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.vybes_music_start_radio), color = glass.textPrimary) },
                            leadingIcon = { Icon(Icons.Rounded.Radio, null, tint = MusicBrandColors.ElectricCyan) },
                            onClick = { showMoreMenu = false; onStartRadio(track) }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.vybes_music_audio_effects), color = glass.textPrimary) },
                            leadingIcon = { Icon(Icons.Rounded.Equalizer, null, tint = glass.textSecondary) },
                            onClick = { showMoreMenu = false; onOpenEffects() }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.vybes_music_sleep_timer), color = glass.textPrimary) },
                            leadingIcon = { Icon(Icons.Rounded.Timer, null, tint = MusicBrandColors.PrismViolet) },
                            onClick = { showMoreMenu = false; onOpenSleepTimer() }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.vybes_music_add_to_playlist), color = glass.textPrimary) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null, tint = glass.textSecondary) },
                            onClick = { showMoreMenu = false; onAddToPlaylist(track) }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(if (isDownloaded) R.string.vybes_music_remove_download else R.string.vybes_music_download), color = glass.textPrimary) },
                            leadingIcon = { Icon(Icons.Rounded.Download, null, tint = MusicBrandColors.EmeraldMint) },
                            onClick = { showMoreMenu = false; onDownloadOrRemove(track) }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.vybes_music_save_to_device), color = glass.textPrimary) },
                            leadingIcon = { Icon(Icons.Rounded.SaveAlt, null, tint = glass.textSecondary) },
                            onClick = { showMoreMenu = false; onSaveToDevice(track) }
                        )
                    }
                }
            }

            // Center Stage: Artwork / Synced Lyrics / Video WebView / Up Next Queue
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                when {
                    showQueuePanel -> UpNextQueuePanel(
                        state = state,
                        onPlayAt = { playerController.playQueueAt(it) },
                        onMove = { f, t -> playerController.moveQueueItem(f, t) },
                        onRemove = { playerController.removeQueueItem(it) },
                        onToggleAutoplay = onToggleAutoplayRadio
                    )
                    state.activeMode == NowPlayingTab.LYRICS -> SyncedLyricsPanel(
                        lyrics = lyrics,
                        positionMs = state.positionMs,
                        onSeek = { playerController.seekTo(it) },
                        onRetry = { onRetryLyrics(track) }
                    )
                    state.activeMode == NowPlayingTab.VIDEO -> {
                        val vid = state.resolvedVideoId ?: track.youtubeVideoId
                        if (!vid.isNullOrBlank()) {
                            YouTubeIFrameVideoPlayer(
                                videoId = vid,
                                playerController = playerController,
                                startSeconds = (state.positionMs / 1000L).toInt(),
                                autoPlay = state.isPlaying
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.vybes_music_video_local_unavailable),
                                style = MaterialTheme.typography.bodyLarge,
                                color = glass.textSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                    else -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.86f)
                                .aspectRatio(1f)
                                .shadow(24.dp, RoundedCornerShape(28.dp), ambientColor = glass.accentPrimary, spotColor = glass.accentPrimary)
                                .clip(RoundedCornerShape(28.dp))
                                .background(glass.elevatedSurface),
                            contentAlignment = Alignment.Center
                        ) {
                            if (track.artworkUrl.isNotBlank()) {
                                AsyncImage(
                                    model = track.artworkUrl,
                                    contentDescription = track.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(Icons.Rounded.MusicNote, track.title, tint = glass.textTertiary, modifier = Modifier.size(84.dp))
                            }
                            if (state.isBuffering) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black.copy(alpha = 0.36f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(color = Color.White)
                                }
                            }
                        }
                    }
                }
            }

            // Track Info + Heart
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = glass.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = track.artist,
                            style = MaterialTheme.typography.bodyLarge,
                            color = glass.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (state.streamSourceLabel.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(glass.glassMid)
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(state.streamSourceLabel, style = MaterialTheme.typography.labelSmall, color = glass.textSecondary)
                            }
                        }
                    }
                }
                IconButton(onClick = { onToggleLike(track) }, modifier = Modifier.testTag("music_np_like")) {
                    Icon(
                        if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        stringResource(R.string.vybes_music_cd_like),
                        tint = if (isLiked) MusicBrandColors.AuroraMagenta else glass.textPrimary,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            // Sleep timer badge / error hint
            if (state.sleepTimerOption != SleepTimerOption.OFF) {
                val timerText = if (state.sleepTimerOption == SleepTimerOption.END_OF_TRACK) {
                    "Sleep timer: End of track"
                } else {
                    "Sleep timer: ${formatMusicTime(state.sleepTimerRemainingMs)}"
                }
                Text(timerText, style = MaterialTheme.typography.labelSmall, color = MusicBrandColors.PrismViolet)
            }
            state.errorMessage?.let { err ->
                Text(err, style = MaterialTheme.typography.bodySmall, color = MusicBrandColors.CoralAlert, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            // Pill Action Row: Like | Playlist | Download | Save | Radio | Queue
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    ActionPill(
                        label = if (isLiked) "Liked" else "Like",
                        icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        tint = if (isLiked) MusicBrandColors.AuroraMagenta else glass.textPrimary,
                        onClick = { onToggleLike(track) }
                    )
                }
                item {
                    ActionPill("Playlist", Icons.AutoMirrored.Rounded.PlaylistAdd, glass.textPrimary) {
                        onAddToPlaylist(track)
                    }
                }
                item {
                    val dlIcon = if (isDownloaded) Icons.Rounded.CheckCircle else Icons.Rounded.Download
                    val dlLabel = when {
                        downloadProgress != null -> "${(downloadProgress.progress * 100).toInt()}%"
                        isDownloaded -> "Saved"
                        else -> "Download"
                    }
                    ActionPill(
                        label = dlLabel,
                        icon = dlIcon,
                        tint = if (isDownloaded || downloadProgress != null) MusicBrandColors.EmeraldMint else glass.textPrimary,
                        onClick = { onDownloadOrRemove(track) }
                    )
                }
                item {
                    ActionPill("Save", Icons.Rounded.SaveAlt, glass.textPrimary) { onSaveToDevice(track) }
                }
                item {
                    ActionPill("Radio", Icons.Rounded.Radio, MusicBrandColors.ElectricCyan) { onStartRadio(track) }
                }
                item {
                    ActionPill("Queue", Icons.AutoMirrored.Rounded.QueueMusic, glass.textPrimary) {
                        showQueuePanel = !showQueuePanel
                    }
                }
            }

            // Seek slider + tabular timestamps
            val dur = state.durationMs.coerceAtLeast(1L)
            val displayFraction = if (isScrubbing) scrubFraction else (state.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
            Slider(
                value = displayFraction,
                onValueChange = {
                    isScrubbing = true
                    scrubFraction = it
                },
                onValueChangeFinished = {
                    isScrubbing = false
                    playerController.seekTo((scrubFraction * dur).toLong())
                },
                colors = SliderDefaults.colors(
                    thumbColor = glass.textPrimary,
                    activeTrackColor = glass.textPrimary,
                    inactiveTrackColor = glass.glassHigh
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("music_np_seek_slider")
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    formatMusicTime(if (isScrubbing) (scrubFraction * dur).toLong() else state.positionMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = glass.textSecondary
                )
                Text(formatMusicTime(state.durationMs), style = MaterialTheme.typography.labelMedium, color = glass.textSecondary)
            }

            // Primary Transport Controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { playerController.toggleShuffle() }, modifier = Modifier.testTag("music_np_shuffle")) {
                    Icon(
                        Icons.Rounded.Shuffle,
                        stringResource(R.string.vybes_music_cd_shuffle),
                        tint = if (state.shuffleEnabled) MusicBrandColors.RedPlay else glass.textSecondary
                    )
                }
                IconButton(onClick = { playerController.skipPrevious() }, modifier = Modifier.testTag("music_np_prev")) {
                    Icon(Icons.Rounded.SkipPrevious, stringResource(R.string.vybes_music_cd_previous), tint = glass.textPrimary, modifier = Modifier.size(36.dp))
                }
                Surface(
                    onClick = { playerController.togglePlayPause() },
                    shape = CircleShape,
                    color = glass.activePillBg,
                    modifier = Modifier
                        .size(70.dp)
                        .testTag("music_np_play_pause")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.vybes_music_cd_play_pause),
                            tint = glass.activePillText,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }
                IconButton(onClick = { playerController.skipNext() }, modifier = Modifier.testTag("music_np_next")) {
                    Icon(Icons.Rounded.SkipNext, stringResource(R.string.vybes_music_cd_next), tint = glass.textPrimary, modifier = Modifier.size(36.dp))
                }
                IconButton(onClick = { playerController.cycleRepeatMode() }, modifier = Modifier.testTag("music_np_repeat")) {
                    Icon(
                        imageVector = if (state.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        contentDescription = stringResource(R.string.vybes_music_cd_repeat),
                        tint = if (state.repeatMode != RepeatMode.OFF) MusicBrandColors.RedPlay else glass.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun ActionPill(
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit
) {
    val glass = LocalLiquidGlass.current
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = glass.glassLow,
        border = BorderStroke(0.75.dp, glass.borderStroke)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(icon, label, tint = tint, modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp), color = glass.textPrimary)
        }
    }
}

@Composable
private fun SyncedLyricsPanel(
    lyrics: LyricsResult?,
    positionMs: Long,
    onSeek: (Long) -> Unit,
    onRetry: () -> Unit
) {
    val glass = LocalLiquidGlass.current
    when {
        lyrics == null || lyrics.isLoading -> CircularProgressIndicator(color = MusicBrandColors.RedPlay)
        lyrics.syncedLines.isNotEmpty() -> {
            val activeIndex = lyrics.syncedLines.indexOfLast { it.timestampMs <= positionMs }.coerceAtLeast(0)
            val listState = rememberLazyListState()
            LaunchedEffect(activeIndex) {
                listState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0))
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                itemsIndexed(lyrics.syncedLines) { idx, line ->
                    val isCurrent = idx == activeIndex
                    Text(
                        text = line.text,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = if (isCurrent) 21.sp else 17.sp,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (isCurrent) glass.textPrimary else glass.textTertiary.copy(alpha = 0.7f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSeek(line.timestampMs) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
        lyrics.plainLyrics.isNotBlank() -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 20.dp)
            ) {
                item {
                    Text(
                        text = lyrics.plainLyrics,
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 28.sp),
                        color = glass.textPrimary
                    )
                }
            }
        }
        else -> {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.vybes_music_lyrics_unavailable), color = glass.textSecondary, style = MaterialTheme.typography.bodyLarge)
                TextButton(onClick = onRetry, modifier = Modifier.testTag("music_lyrics_retry")) {
                    Text(stringResource(R.string.vybes_music_retry), color = MusicBrandColors.ElectricCyan, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun UpNextQueuePanel(
    state: MusicPlayerSnapshot,
    onPlayAt: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onRemove: (Int) -> Unit,
    onToggleAutoplay: (Boolean) -> Unit
) {
    val glass = LocalLiquidGlass.current
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.vybes_music_up_next), style = MaterialTheme.typography.titleLarge, color = glass.textPrimary, modifier = Modifier.weight(1f))
            Text("Autoplay", style = MaterialTheme.typography.labelLarge, color = glass.textSecondary)
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = state.autoplayRadioEnabled,
                onCheckedChange = onToggleAutoplay,
                colors = SwitchDefaults.colors(checkedTrackColor = MusicBrandColors.EmeraldMint)
            )
        }
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(state.queue, key = { idx, t -> "q_${idx}_${t.stableKey}" }) { index, track ->
                val isCurrent = index == state.queueIndex
                LiquidGlassContainer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlayAt(index) },
                    shape = RoundedCornerShape(14.dp),
                    elevation = if (isCurrent) GlassElevation.MID else GlassElevation.LOW,
                    tintColor = if (isCurrent) glass.accentPrimary else null
                ) {
                    Row(
                        modifier = Modifier.padding(start = 8.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TrackArtworkThumb(track.artworkUrl, track.title, size = 44.dp, cornerRadius = 9.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(track.title, style = MaterialTheme.typography.titleSmall, color = if (isCurrent) MusicBrandColors.RedPlay else glass.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist, style = MaterialTheme.typography.bodySmall, color = glass.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (isCurrent) {
                            EqualizerBars(isPlaying = state.isPlaying, modifier = Modifier.padding(end = 6.dp))
                        }
                        if (index > 0) {
                            IconButton(onClick = { onMove(index, index - 1) }) {
                                Icon(Icons.Rounded.ArrowUpward, "Move up", tint = glass.textSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                        if (index < state.queue.lastIndex) {
                            IconButton(onClick = { onMove(index, index + 1) }) {
                                Icon(Icons.Rounded.ArrowDownward, "Move down", tint = glass.textSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                        IconButton(onClick = { onRemove(index) }) {
                            Icon(Icons.Rounded.Close, "Remove from queue", tint = MusicBrandColors.CoralAlert, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTubeIFrameVideoPlayer(
    videoId: String,
    playerController: YouTubePlayerController,
    startSeconds: Int,
    autoPlay: Boolean
) {
    val safeVideoId = videoId.takeIf { Regex("^[a-zA-Z0-9_-]{6,15}$").matches(it) } ?: return
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val html = remember(safeVideoId) {
        """
        <!DOCTYPE html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width,initial-scale=1.0,maximum-scale=1.0"/>
          <style>html,body,#player{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden;}</style>
        </head>
        <body>
          <div id="player"></div>
          <script src="https://www.youtube.com/iframe_api"></script>
          <script>
            var player;
            function onYouTubeIframeAPIReady() {
              player = new YT.Player('player', {
                videoId: '$safeVideoId',
                playerVars: { autoplay: ${if (autoPlay) 1 else 0}, start: $startSeconds, controls: 1, playsinline: 1, rel: 0, modestbranding: 1 },
                events: {
                  onStateChange: function(e) {
                    if (e.data === 0) { VybesBridge.onEnded(); }
                    report();
                  },
                  onError: function(e) { VybesBridge.onError(e.data); }
                }
              });
              setInterval(report, 500);
            }
            function report() {
              if (!player || !player.getPlayerState) return;
              var st = player.getPlayerState();
              var playing = (st === 1);
              var cur = player.getCurrentTime ? player.getCurrentTime() : 0;
              var dur = player.getDuration ? player.getDuration() : 0;
              VybesBridge.onState(playing, cur, dur);
            }
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    DisposableEffect(playerController) {
        playerController.onVideoCommand = { cmd ->
            val wv = webViewRef
            if (wv != null) {
                mainHandler.post {
                    when (cmd) {
                        is YouTubePlayerController.VideoCommand.Play -> wv.evaluateJavascript("player&&player.playVideo();", null)
                        is YouTubePlayerController.VideoCommand.Pause -> wv.evaluateJavascript("player&&player.pauseVideo();", null)
                        is YouTubePlayerController.VideoCommand.Seek -> wv.evaluateJavascript("player&&player.seekTo(${cmd.seconds},true);", null)
                        is YouTubePlayerController.VideoCommand.Load -> {
                            val clean = cmd.videoId.replace(Regex("[^a-zA-Z0-9_-]"), "")
                            if (clean.length in 6..15) {
                                wv.evaluateJavascript("player&&player.loadVideoById('$clean',${cmd.startSeconds});", null)
                            }
                        }
                    }
                }
            }
        }
        onDispose {
            playerController.onVideoCommand = null
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.setSupportMultipleWindows(false)
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val host = request?.url?.host?.lowercase().orEmpty()
                        val allowed = host.endsWith("youtube.com") || host.endsWith("youtube-nocookie.com") ||
                            host.endsWith("youtu.be") || host.endsWith("googlevideo.com")
                        return !allowed
                    }
                }
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onState(playing: Boolean, posSec: Float, durSec: Float) {
                            mainHandler.post { playerController.onVideoStateUpdate(playing, posSec, durSec) }
                        }

                        @JavascriptInterface
                        fun onEnded() {
                            mainHandler.post { playerController.onVideoEnded() }
                        }

                        @JavascriptInterface
                        fun onError(code: Int) {
                            mainHandler.post { playerController.onVideoEmbedError(code) }
                        }
                    },
                    "VybesBridge"
                )
                loadDataWithBaseURL("https://www.youtube-nocookie.com", html, "text/html", "UTF-8", null)
                webViewRef = this
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(18.dp))
    )
}

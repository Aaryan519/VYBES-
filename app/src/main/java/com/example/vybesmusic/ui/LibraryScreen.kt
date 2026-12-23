package com.example.vybesmusic.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.vybesmusic.model.DownloadProgress
import com.example.vybesmusic.model.LibraryFilter
import com.example.vybesmusic.model.LocalPlaylist
import com.example.vybesmusic.model.LocalSortOrder
import com.example.vybesmusic.model.MusicPlayerSnapshot
import com.example.vybesmusic.model.MusicTrack
import com.example.vybesmusic.model.OfflineTrackRecord
import com.example.vybesmusic.model.formatStorageSize
import com.example.vybesmusic.theme.GlassChip
import com.example.vybesmusic.theme.GlassElevation
import com.example.vybesmusic.theme.GlassTrackRow
import com.example.vybesmusic.theme.LiquidGlassContainer
import com.example.vybesmusic.theme.LocalLiquidGlass
import com.example.vybesmusic.theme.MusicBrandColors
import com.example.vybesmusic.theme.TrackArtworkThumb
import com.example.vybesmusic.theme.liquidPress

@Composable
fun VybesMusicLibraryScreen(
    activeFilter: LibraryFilter,
    downloads: List<OfflineTrackRecord>,
    totalDownloadBytes: Long,
    downloadProgress: Map<String, DownloadProgress>,
    localTracks: List<MusicTrack>,
    localSortOrder: LocalSortOrder,
    localFilterQuery: String,
    hasAudioPermission: Boolean,
    playlists: List<LocalPlaylist>,
    likedTracks: List<MusicTrack>,
    history: List<MusicTrack>,
    playerState: MusicPlayerSnapshot,
    bottomPadding: PaddingValues,
    onSelectFilter: (LibraryFilter) -> Unit,
    onRequestAudioPermission: () -> Unit,
    onRefreshLocal: () -> Unit,
    onChangeLocalSort: (LocalSortOrder) -> Unit,
    onChangeLocalFilter: (String) -> Unit,
    onClearDownloads: () -> Unit,
    onClearHistory: () -> Unit,
    onCreatePlaylist: (String, String, String) -> Unit,
    onEditPlaylist: (String, String, String, String?) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onUpdatePlaylistTracks: (String, List<MusicTrack>) -> Unit,
    onPlayTrack: (MusicTrack, List<MusicTrack>) -> Unit,
    onToggleLike: (MusicTrack) -> Unit,
    onPlayNext: (MusicTrack) -> Unit,
    onAddToQueue: (MusicTrack) -> Unit,
    onStartRadio: (MusicTrack) -> Unit,
    onDownloadOrRemove: (MusicTrack) -> Unit,
    onSaveToDevice: (MusicTrack) -> Unit,
    onAddToPlaylist: (MusicTrack) -> Unit
) {
    val glass = LocalLiquidGlass.current
    val likedIds = remember(likedTracks) { likedTracks.map { it.stableKey }.toSet() }
    val downloadedIds = remember(downloads) { downloads.map { it.track.downloadSafeId }.toSet() }

    var showCreateDialog by remember { mutableStateOf(false) }
    var editingPlaylist by remember { mutableStateOf<LocalPlaylist?>(null) }
    var activePlaylistId by remember { mutableStateOf<String?>(null) }
    var showSearchBar by remember { mutableStateOf(false) }
    var showClearDownloadsConfirm by remember { mutableStateOf(false) }

    val openedPlaylist = playlists.firstOrNull { it.id == activePlaylistId }

    if (openedPlaylist != null) {
        BackHandler { activePlaylistId = null }
        PlaylistDetailView(
            playlist = openedPlaylist,
            playerState = playerState,
            bottomPadding = bottomPadding,
            onBack = { activePlaylistId = null },
            onEdit = { editingPlaylist = openedPlaylist },
            onDelete = {
                onDeletePlaylist(openedPlaylist.id)
                activePlaylistId = null
            },
            onPlayAll = {
                if (openedPlaylist.tracks.isNotEmpty()) onPlayTrack(openedPlaylist.tracks.first(), openedPlaylist.tracks)
            },
            onShuffleAll = {
                if (openedPlaylist.tracks.isNotEmpty()) {
                    val shuffled = openedPlaylist.tracks.shuffled()
                    onPlayTrack(shuffled.first(), shuffled)
                }
            },
            onPlayTrack = { t -> onPlayTrack(t, openedPlaylist.tracks) },
            onMoveTrack = { from, to ->
                val list = openedPlaylist.tracks.toMutableList()
                if (from in list.indices && to in list.indices) {
                    val item = list.removeAt(from)
                    list.add(to, item)
                    onUpdatePlaylistTracks(openedPlaylist.id, list)
                }
            },
            onRemoveTrack = { idx ->
                val list = openedPlaylist.tracks.toMutableList()
                if (idx in list.indices) {
                    list.removeAt(idx)
                    onUpdatePlaylistTracks(openedPlaylist.id, list)
                }
            }
        )
    } else {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp),
                contentPadding = PaddingValues(bottom = bottomPadding.calculateBottomPadding() + 20.dp)
            ) {
                // Header
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.vybes_music_nav_library),
                            style = MaterialTheme.typography.headlineLarge,
                            color = glass.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { showSearchBar = !showSearchBar },
                            modifier = Modifier.testTag("music_lib_search_toggle")
                        ) {
                            Icon(Icons.Rounded.Search, stringResource(R.string.vybes_music_cd_search), tint = glass.textPrimary)
                        }
                        TextButton(
                            onClick = { showCreateDialog = true },
                            modifier = Modifier.testTag("music_lib_new_playlist")
                        ) {
                            Icon(Icons.Rounded.Add, null, tint = MusicBrandColors.RedPlay, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "New Playlist",
                                color = MusicBrandColors.RedPlay,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                }

                if (showSearchBar) {
                    item {
                        OutlinedTextField(
                            value = localFilterQuery,
                            onValueChange = onChangeLocalFilter,
                            placeholder = { Text("Filter local & library tracks…") },
                            singleLine = true,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                .testTag("music_lib_filter_input")
                        )
                    }
                }

                // Filter chips row
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(LibraryFilter.entries) { filter ->
                            GlassChip(
                                label = filter.label,
                                selected = activeFilter == filter,
                                onClick = { onSelectFilter(filter) },
                                modifier = Modifier.testTag("music_lib_filter_${filter.name.lowercase()}")
                            )
                        }
                    }
                }

                when (activeFilter) {
                    LibraryFilter.DOWNLOADS -> {
                        val tracks = downloads.map { it.track }
                        item {
                            LiquidGlassContainer(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                shape = RoundedCornerShape(18.dp),
                                elevation = GlassElevation.MID,
                                tintColor = MusicBrandColors.EmeraldDeep
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Encrypted offline vault", style = MaterialTheme.typography.titleMedium, color = glass.textPrimary)
                                        Text(
                                            "${downloads.size} tracks • ${formatStorageSize(totalDownloadBytes)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = glass.textSecondary
                                        )
                                    }
                                    if (tracks.isNotEmpty()) {
                                        Button(
                                            onClick = { onPlayTrack(tracks.first(), tracks) },
                                            shape = CircleShape,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = glass.activePillBg,
                                                contentColor = glass.activePillText
                                            ),
                                            modifier = Modifier.testTag("music_downloads_play_all")
                                        ) {
                                            Text(stringResource(R.string.vybes_music_play_all))
                                        }
                                        IconButton(
                                            onClick = { showClearDownloadsConfirm = true },
                                            modifier = Modifier.testTag("music_downloads_clear_all")
                                        ) {
                                            Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.vybes_music_clear_all), tint = MusicBrandColors.CoralAlert)
                                        }
                                    }
                                }
                            }
                        }
                        if (downloadProgress.isNotEmpty()) {
                            items(downloadProgress.values.toList(), key = { "dlp_${it.trackId}" }) { prog ->
                                LiquidGlassContainer(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    elevation = GlassElevation.LOW
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(prog.statusText, style = MaterialTheme.typography.titleSmall, color = glass.textPrimary)
                                            Text("${(prog.progress * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = MusicBrandColors.EmeraldMint)
                                        }
                                        LinearProgressIndicator(
                                            progress = { prog.progress.coerceIn(0.05f, 1f) },
                                            color = MusicBrandColors.EmeraldMint,
                                            trackColor = glass.glassMid,
                                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape)
                                        )
                                    }
                                }
                            }
                        }
                        if (tracks.isEmpty() && downloadProgress.isEmpty()) {
                            item {
                                LibraryEmptyMessage("No offline downloads yet. Download any track to keep it encrypted in your vault.")
                            }
                        } else {
                            items(tracks, key = { "dl_${it.downloadSafeId}" }) { track ->
                                val isCurrent = playerState.currentTrack?.stableKey == track.stableKey
                                GlassTrackRow(
                                    track = track,
                                    isCurrentTrack = isCurrent,
                                    isPlaying = isCurrent && playerState.isPlaying,
                                    isLiked = likedIds.contains(track.stableKey),
                                    isDownloaded = true,
                                    downloadProgress = downloadProgress[track.downloadSafeId],
                                    onClick = { onPlayTrack(track, tracks) },
                                    onToggleLike = { onToggleLike(track) },
                                    onPlayNext = { onPlayNext(track) },
                                    onAddToQueue = { onAddToQueue(track) },
                                    onStartRadio = { onStartRadio(track) },
                                    onDownloadOrRemove = { onDownloadOrRemove(track) },
                                    onSaveToDevice = { onSaveToDevice(track) },
                                    onAddToPlaylist = { onAddToPlaylist(track) }
                                )
                            }
                        }
                    }

                    LibraryFilter.LOCAL -> {
                        if (!hasAudioPermission) {
                            item {
                                LiquidGlassContainer(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    shape = RoundedCornerShape(20.dp),
                                    elevation = GlassElevation.MID,
                                    tintColor = MusicBrandColors.ElectricCyan
                                ) {
                                    Column(
                                        modifier = Modifier.padding(18.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(Icons.Rounded.AudioFile, null, tint = MusicBrandColors.ElectricCyan, modifier = Modifier.size(32.dp))
                                        Text(stringResource(R.string.vybes_music_audio_permission_title), style = MaterialTheme.typography.titleLarge, color = glass.textPrimary)
                                        Text(stringResource(R.string.vybes_music_audio_permission_desc), style = MaterialTheme.typography.bodyMedium, color = glass.textSecondary)
                                        Button(
                                            onClick = onRequestAudioPermission,
                                            shape = CircleShape,
                                            colors = ButtonDefaults.buttonColors(containerColor = MusicBrandColors.ElectricCyan, contentColor = Color.Black),
                                            modifier = Modifier.testTag("music_local_grant_permission")
                                        ) {
                                            Text(stringResource(R.string.vybes_music_grant_access), fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        } else {
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(LocalSortOrder.entries) { sort ->
                                        GlassChip(
                                            label = sort.label,
                                            selected = localSortOrder == sort,
                                            onClick = { onChangeLocalSort(sort) }
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("${localTracks.size} device tracks", style = MaterialTheme.typography.bodySmall, color = glass.textSecondary, modifier = Modifier.weight(1f))
                                    IconButton(onClick = onRefreshLocal, modifier = Modifier.testTag("music_local_refresh")) {
                                        Icon(Icons.Rounded.Refresh, stringResource(R.string.vybes_music_cd_refresh), tint = glass.textPrimary)
                                    }
                                    if (localTracks.isNotEmpty()) {
                                        TextButton(onClick = { onPlayTrack(localTracks.first(), localTracks) }) {
                                            Text(stringResource(R.string.vybes_music_play_all), color = glass.textPrimary)
                                        }
                                        TextButton(onClick = {
                                            val s = localTracks.shuffled()
                                            onPlayTrack(s.first(), s)
                                        }) {
                                            Text(stringResource(R.string.vybes_music_shuffle_all), color = MusicBrandColors.RedPlay)
                                        }
                                    }
                                }
                            }
                            if (localTracks.isEmpty()) {
                                item { LibraryEmptyMessage("No audio files found on your device.") }
                            } else {
                                items(localTracks, key = { "loc_${it.stableKey}" }) { track ->
                                    val isCurrent = playerState.currentTrack?.stableKey == track.stableKey
                                    GlassTrackRow(
                                        track = track,
                                        isCurrentTrack = isCurrent,
                                        isPlaying = isCurrent && playerState.isPlaying,
                                        isLiked = likedIds.contains(track.stableKey),
                                        isDownloaded = false,
                                        onClick = { onPlayTrack(track, localTracks) },
                                        onToggleLike = { onToggleLike(track) },
                                        onPlayNext = { onPlayNext(track) },
                                        onAddToQueue = { onAddToQueue(track) },
                                        onStartRadio = { onStartRadio(track) },
                                        onDownloadOrRemove = { onDownloadOrRemove(track) },
                                        onSaveToDevice = { onSaveToDevice(track) },
                                        onAddToPlaylist = { onAddToPlaylist(track) }
                                    )
                                }
                            }
                        }
                    }

                    LibraryFilter.PLAYLISTS -> {
                        item {
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                PinnedAutoCard(
                                    title = stringResource(R.string.vybes_music_liked_music),
                                    subtitle = "${likedTracks.size} songs",
                                    icon = Icons.Rounded.Favorite,
                                    accent = MusicBrandColors.AuroraMagenta,
                                    onClick = { onSelectFilter(LibraryFilter.SONGS) }
                                )
                                PinnedAutoCard(
                                    title = stringResource(R.string.vybes_music_offline_downloads),
                                    subtitle = "${downloads.size} encrypted tracks • ${formatStorageSize(totalDownloadBytes)}",
                                    icon = Icons.Rounded.DownloadDone,
                                    accent = MusicBrandColors.EmeraldMint,
                                    onClick = { onSelectFilter(LibraryFilter.DOWNLOADS) }
                                )
                                PinnedAutoCard(
                                    title = stringResource(R.string.vybes_music_device_music),
                                    subtitle = if (hasAudioPermission) "${localTracks.size} local files" else "Tap to allow access",
                                    icon = Icons.Rounded.AudioFile,
                                    accent = MusicBrandColors.ElectricCyan,
                                    onClick = { onSelectFilter(LibraryFilter.LOCAL) }
                                )
                            }
                        }
                        if (playlists.isNotEmpty()) {
                            item {
                                Text(
                                    text = "Your playlists",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = glass.textPrimary,
                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)
                                )
                            }
                            items(playlists, key = { "pl_${it.id}" }) { pl ->
                                LiquidGlassContainer(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp)
                                        .liquidPress { activePlaylistId = pl.id },
                                    shape = RoundedCornerShape(16.dp),
                                    elevation = GlassElevation.LOW
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        TrackArtworkThumb(pl.coverUri, pl.title, size = 56.dp, cornerRadius = 12.dp)
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(pl.title, style = MaterialTheme.typography.titleMedium, color = glass.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                "${pl.tracks.size} tracks" + if (pl.description.isNotBlank()) " • ${pl.description}" else "",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = glass.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        IconButton(onClick = { editingPlaylist = pl }) {
                                            Icon(Icons.Rounded.Edit, stringResource(R.string.vybes_music_cd_edit), tint = glass.textSecondary, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    LibraryFilter.SONGS -> {
                        val filtered = likedTracks.filterByQuery(localFilterQuery)
                        if (filtered.isNotEmpty()) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = { onPlayTrack(filtered.first(), filtered) },
                                        shape = CircleShape,
                                        colors = ButtonDefaults.buttonColors(containerColor = glass.activePillBg, contentColor = glass.activePillText)
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.vybes_music_play_all))
                                    }
                                    Button(
                                        onClick = {
                                            val s = filtered.shuffled()
                                            onPlayTrack(s.first(), s)
                                        },
                                        shape = CircleShape,
                                        colors = ButtonDefaults.buttonColors(containerColor = MusicBrandColors.RedPlay, contentColor = Color.White)
                                    ) {
                                        Icon(Icons.Rounded.Shuffle, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.vybes_music_shuffle_all))
                                    }
                                }
                            }
                        }
                        if (filtered.isEmpty()) {
                            item { LibraryEmptyMessage("No liked songs yet. Tap the heart icon on any track.") }
                        } else {
                            items(filtered, key = { "lk_${it.stableKey}" }) { track ->
                                val isCurrent = playerState.currentTrack?.stableKey == track.stableKey
                                GlassTrackRow(
                                    track = track,
                                    isCurrentTrack = isCurrent,
                                    isPlaying = isCurrent && playerState.isPlaying,
                                    isLiked = true,
                                    isDownloaded = downloadedIds.contains(track.downloadSafeId),
                                    downloadProgress = downloadProgress[track.downloadSafeId],
                                    onClick = { onPlayTrack(track, filtered) },
                                    onToggleLike = { onToggleLike(track) },
                                    onPlayNext = { onPlayNext(track) },
                                    onAddToQueue = { onAddToQueue(track) },
                                    onStartRadio = { onStartRadio(track) },
                                    onDownloadOrRemove = { onDownloadOrRemove(track) },
                                    onSaveToDevice = { onSaveToDevice(track) },
                                    onAddToPlaylist = { onAddToPlaylist(track) }
                                )
                            }
                        }
                    }

                    LibraryFilter.HISTORY -> {
                        val filtered = history.filterByQuery(localFilterQuery)
                        if (history.isNotEmpty()) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.History, null, tint = glass.textSecondary, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Recently played (${filtered.size})", style = MaterialTheme.typography.titleSmall, color = glass.textSecondary, modifier = Modifier.weight(1f))
                                    TextButton(onClick = onClearHistory, modifier = Modifier.testTag("music_history_clear")) {
                                        Text(stringResource(R.string.vybes_music_clear_all), color = MusicBrandColors.CoralAlert)
                                    }
                                }
                            }
                        }
                        if (filtered.isEmpty()) {
                            item { LibraryEmptyMessage("Your listening history will appear here automatically.") }
                        } else {
                            items(filtered, key = { "hs_${it.stableKey}_${it.playedAtMs}" }) { track ->
                                val isCurrent = playerState.currentTrack?.stableKey == track.stableKey
                                GlassTrackRow(
                                    track = track,
                                    isCurrentTrack = isCurrent,
                                    isPlaying = isCurrent && playerState.isPlaying,
                                    isLiked = likedIds.contains(track.stableKey),
                                    isDownloaded = downloadedIds.contains(track.downloadSafeId),
                                    downloadProgress = downloadProgress[track.downloadSafeId],
                                    onClick = { onPlayTrack(track, filtered) },
                                    onToggleLike = { onToggleLike(track) },
                                    onPlayNext = { onPlayNext(track) },
                                    onAddToQueue = { onAddToQueue(track) },
                                    onStartRadio = { onStartRadio(track) },
                                    onDownloadOrRemove = { onDownloadOrRemove(track) },
                                    onSaveToDevice = { onSaveToDevice(track) },
                                    onAddToPlaylist = { onAddToPlaylist(track) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        PlaylistEditorDialog(
            heading = "Create Playlist",
            initialTitle = "",
            initialDescription = "",
            initialCover = "",
            onSave = { title, desc, cover ->
                onCreatePlaylist(title, desc, cover)
                showCreateDialog = false
            },
            onDismiss = { showCreateDialog = false }
        )
    }

    editingPlaylist?.let { pl ->
        PlaylistEditorDialog(
            heading = "Edit Playlist",
            initialTitle = pl.title,
            initialDescription = pl.description,
            initialCover = pl.coverUri,
            onSave = { title, desc, cover ->
                onEditPlaylist(pl.id, title, desc, cover.takeIf { it.isNotBlank() })
                editingPlaylist = null
            },
            onDismiss = { editingPlaylist = null }
        )
    }

    if (showClearDownloadsConfirm) {
        AlertDialog(
            onDismissRequest = { showClearDownloadsConfirm = false },
            containerColor = glass.elevatedSurface,
            title = { Text("Clear offline vault?", color = glass.textPrimary) },
            text = { Text("This removes all encrypted offline downloads (${formatStorageSize(totalDownloadBytes)}) from your device.", color = glass.textSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        onClearDownloads()
                        showClearDownloadsConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MusicBrandColors.CoralAlert)
                ) { Text(stringResource(R.string.vybes_music_clear_all)) }
            },
            dismissButton = {
                TextButton(onClick = { showClearDownloadsConfirm = false }) { Text("Cancel", color = glass.textSecondary) }
            }
        )
    }
}

@Composable
private fun PlaylistDetailView(
    playlist: LocalPlaylist,
    playerState: MusicPlayerSnapshot,
    bottomPadding: PaddingValues,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onPlayTrack: (MusicTrack) -> Unit,
    onMoveTrack: (Int, Int) -> Unit,
    onRemoveTrack: (Int) -> Unit
) {
    val glass = LocalLiquidGlass.current
    var showDeleteConfirm by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(bottom = bottomPadding.calculateBottomPadding() + 20.dp)
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.vybes_music_cd_back), tint = glass.textPrimary)
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Rounded.Edit, stringResource(R.string.vybes_music_cd_edit), tint = glass.textPrimary)
                    }
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.vybes_music_cd_delete), tint = MusicBrandColors.CoralAlert)
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(164.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(glass.elevatedSurface),
                        contentAlignment = Alignment.Center
                    ) {
                        if (playlist.coverUri.isNotBlank()) {
                            AsyncImage(playlist.coverUri, playlist.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        } else {
                            Icon(Icons.Rounded.MusicNote, playlist.title, tint = glass.textTertiary, modifier = Modifier.size(56.dp))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(playlist.title, style = MaterialTheme.typography.headlineMedium, color = glass.textPrimary)
                    if (playlist.description.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(playlist.description, style = MaterialTheme.typography.bodyMedium, color = glass.textSecondary)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("${playlist.tracks.size} tracks", style = MaterialTheme.typography.labelMedium, color = glass.textTertiary)
                    Spacer(Modifier.height(12.dp))
                    if (playlist.tracks.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onPlayAll,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = glass.activePillBg, contentColor = glass.activePillText)
                            ) { Text(stringResource(R.string.vybes_music_play_all)) }
                            Button(
                                onClick = onShuffleAll,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = MusicBrandColors.RedPlay, contentColor = Color.White)
                            ) { Text(stringResource(R.string.vybes_music_shuffle_all)) }
                        }
                    }
                }
            }
            if (playlist.tracks.isEmpty()) {
                item { LibraryEmptyMessage("Add songs from Home, Search, or Now Playing.") }
            } else {
                itemsIndexed(playlist.tracks, key = { idx, t -> "plt_${idx}_${t.stableKey}" }) { index, track ->
                    val isCurrent = playerState.currentTrack?.stableKey == track.stableKey
                    LiquidGlassContainer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 3.dp)
                            .liquidPress { onPlayTrack(track) },
                        shape = RoundedCornerShape(14.dp),
                        elevation = if (isCurrent) GlassElevation.MID else GlassElevation.LOW
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 8.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TrackArtworkThumb(track.artworkUrl, track.title, size = 46.dp, cornerRadius = 10.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(track.title, style = MaterialTheme.typography.titleSmall, color = if (isCurrent) MusicBrandColors.RedPlay else glass.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(track.artist, style = MaterialTheme.typography.bodySmall, color = glass.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (index > 0) {
                                IconButton(onClick = { onMoveTrack(index, index - 1) }) {
                                    Icon(Icons.Rounded.ArrowUpward, "Move up", tint = glass.textSecondary, modifier = Modifier.size(18.dp))
                                }
                            }
                            if (index < playlist.tracks.lastIndex) {
                                IconButton(onClick = { onMoveTrack(index, index + 1) }) {
                                    Icon(Icons.Rounded.ArrowDownward, "Move down", tint = glass.textSecondary, modifier = Modifier.size(18.dp))
                                }
                            }
                            IconButton(onClick = { onRemoveTrack(index) }) {
                                Icon(Icons.Rounded.DeleteOutline, "Remove track", tint = MusicBrandColors.CoralAlert, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = glass.elevatedSurface,
            title = { Text("Delete playlist?", color = glass.textPrimary) },
            text = { Text("Remove \"${playlist.title}\" from your device?", color = glass.textSecondary) },
            confirmButton = {
                Button(onClick = { showDeleteConfirm = false; onDelete() }, colors = ButtonDefaults.buttonColors(containerColor = MusicBrandColors.CoralAlert)) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel", color = glass.textSecondary) }
            }
        )
    }
}

@Composable
private fun PinnedAutoCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit
) {
    val glass = LocalLiquidGlass.current
    LiquidGlassContainer(
        modifier = Modifier
            .fillMaxWidth()
            .liquidPress(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        elevation = GlassElevation.LOW,
        tintColor = accent
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, title, tint = accent, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = glass.textPrimary)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = glass.textSecondary)
            }
        }
    }
}

@Composable
private fun PlaylistEditorDialog(
    heading: String,
    initialTitle: String,
    initialDescription: String,
    initialCover: String,
    onSave: (String, String, String) -> Unit,
    onDismiss: () -> Unit
) {
    val glass = LocalLiquidGlass.current
    var title by remember { mutableStateOf(initialTitle) }
    var description by remember { mutableStateOf(initialDescription) }
    var coverUri by remember { mutableStateOf(initialCover) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) coverUri = uri.toString()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = glass.elevatedSurface,
        title = { Text(heading, color = glass.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (optional)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TrackArtworkThumb(coverUri, "Cover", size = 44.dp, cornerRadius = 10.dp)
                    TextButton(
                        onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    ) {
                        Text("Pick cover art", color = MusicBrandColors.ElectricCyan)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title.trim(), description.trim(), coverUri) },
                enabled = title.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = MusicBrandColors.RedPlay, contentColor = Color.White)
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = glass.textSecondary) }
        }
    )
}

@Composable
private fun LibraryEmptyMessage(message: String) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodyMedium,
        color = LocalLiquidGlass.current.textSecondary,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 28.dp)
    )
}

private fun List<MusicTrack>.filterByQuery(q: String): List<MusicTrack> {
    val clean = q.trim().lowercase()
    if (clean.isEmpty()) return this
    return filter { it.title.lowercase().contains(clean) || it.artist.lowercase().contains(clean) || it.album.lowercase().contains(clean) }
}

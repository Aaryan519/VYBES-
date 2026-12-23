package com.example.vybesmusic.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.vybesmusic.model.DownloadProgress
import com.example.vybesmusic.model.GeneratedMix
import com.example.vybesmusic.model.MusicPlayerSnapshot
import com.example.vybesmusic.model.MusicTrack
import com.example.vybesmusic.model.SmartSearchBundle
import com.example.vybesmusic.theme.GlassChip
import com.example.vybesmusic.theme.GlassElevation
import com.example.vybesmusic.theme.GlassTrackRow
import com.example.vybesmusic.theme.LiquidGlassContainer
import com.example.vybesmusic.theme.LocalLiquidGlass
import com.example.vybesmusic.theme.MusicBrandColors
import com.example.vybesmusic.theme.PlayPillBadge
import com.example.vybesmusic.theme.ShimmerTrackSkeleton
import com.example.vybesmusic.theme.liquidPress

private val QuickSuggestions = listOf(
    "arijit singh",
    "pawan singh",
    "ap dhillon",
    "the weeknd",
    "lofi chill beats"
)

private data class ExploreTile(val title: String, val query: String, val icon: ImageVector, val colorA: Color, val colorB: Color)

private val ExploreTiles = listOf(
    ExploreTile("New releases", "new releases songs 2026", Icons.Rounded.NewReleases, MusicBrandColors.PrismViolet, MusicBrandColors.IndigoInk),
    ExploreTile("Charts", "top 50 global music chart", Icons.Rounded.AutoGraph, MusicBrandColors.ElectricCyan, MusicBrandColors.EmeraldDeep),
    ExploreTile("Moods & genres", "chill indie electronic pop mix", Icons.Rounded.GraphicEq, MusicBrandColors.AuroraMagenta, MusicBrandColors.PrismViolet),
    ExploreTile("Podcasts", "popular music podcast interview", Icons.Rounded.Podcasts, MusicBrandColors.EmeraldMint, MusicBrandColors.EmeraldDeep)
)

@Composable
fun VybesMusicSearchScreen(
    query: String,
    results: List<MusicTrack>,
    smartBundle: SmartSearchBundle,
    localTracks: List<MusicTrack>,
    newVideos: List<MusicTrack>,
    likedIds: Set<String>,
    downloadedIds: Set<String>,
    downloadProgress: Map<String, DownloadProgress>,
    isLoading: Boolean,
    isOnline: Boolean,
    playerState: MusicPlayerSnapshot,
    bottomPadding: PaddingValues,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: (String) -> Unit,
    onClearSearch: () -> Unit,
    onPlayTrack: (MusicTrack, List<MusicTrack>) -> Unit,
    onPlayMix: (GeneratedMix) -> Unit,
    onShuffleResults: () -> Unit,
    onToggleLike: (MusicTrack) -> Unit,
    onPlayNext: (MusicTrack) -> Unit,
    onAddToQueue: (MusicTrack) -> Unit,
    onStartRadio: (MusicTrack) -> Unit,
    onDownloadOrRemove: (MusicTrack) -> Unit,
    onSaveToDevice: (MusicTrack) -> Unit,
    onAddToPlaylist: (MusicTrack) -> Unit
) {
    val glass = LocalLiquidGlass.current
    val focusManager = LocalFocusManager.current

    val localMatches = if (query.isNotBlank()) {
        val q = query.trim().lowercase()
        localTracks.filter {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) || it.album.lowercase().contains(q)
        }
    } else emptyList()

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(bottom = bottomPadding.calculateBottomPadding() + 20.dp)
        ) {
            // Floating Liquid Glass search bar
            item {
                LiquidGlassContainer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    shape = CircleShape,
                    elevation = GlassElevation.MID,
                    shadowElevation = 6.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = stringResource(R.string.vybes_music_cd_search),
                            tint = glass.textSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (query.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.vybes_music_search_placeholder),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = glass.textTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = onQueryChange,
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(color = glass.textPrimary),
                                cursorBrush = SolidColor(MusicBrandColors.RedPlay),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(
                                    onSearch = {
                                        focusManager.clearFocus()
                                        onSubmitSearch(query)
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("music_search_input")
                            )
                        }
                        if (query.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    focusManager.clearFocus()
                                    onClearSearch()
                                },
                                modifier = Modifier.testTag("music_search_clear")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.vybes_music_cd_clear),
                                    tint = glass.textSecondary
                                )
                            }
                        } else {
                            Spacer(Modifier.size(12.dp))
                        }
                    }
                }
            }

            // Quick discovery suggestion chips
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(QuickSuggestions) { suggestion ->
                        GlassChip(
                            label = suggestion,
                            selected = query.equals(suggestion, ignoreCase = true),
                            onClick = {
                                focusManager.clearFocus()
                                onSubmitSearch(suggestion)
                            },
                            modifier = Modifier.testTag("music_suggest_${suggestion.replace(" ", "_")}")
                        )
                    }
                }
            }

            if (query.isBlank()) {
                // 2x2 Explore Tile Grid
                item {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ExploreTileCard(
                                tile = ExploreTiles[0],
                                modifier = Modifier.weight(1f),
                                onClick = { onSubmitSearch(ExploreTiles[0].query) }
                            )
                            ExploreTileCard(
                                tile = ExploreTiles[1],
                                modifier = Modifier.weight(1f),
                                onClick = { onSubmitSearch(ExploreTiles[1].query) }
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ExploreTileCard(
                                tile = ExploreTiles[2],
                                modifier = Modifier.weight(1f),
                                onClick = { onSubmitSearch(ExploreTiles[2].query) }
                            )
                            ExploreTileCard(
                                tile = ExploreTiles[3],
                                modifier = Modifier.weight(1f),
                                onClick = { onSubmitSearch(ExploreTiles[3].query) }
                            )
                        }
                    }
                }

                // New music videos 16:9 horizontal shelf
                if (newVideos.isNotEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.vybes_music_new_music_videos),
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                            color = glass.textPrimary,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 10.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(newVideos, key = { "vid_${it.stableKey}" }) { video ->
                                VideoThumbnailCard(
                                    track = video,
                                    onClick = { onPlayTrack(video, newVideos) }
                                )
                            }
                        }
                    }
                }
            } else {
                // Active Search Results
                if (isLoading) {
                    items(6) { ShimmerTrackSkeleton() }
                } else {
                    val exactList = smartBundle.exactMatches.ifEmpty { results }
                    if (exactList.isNotEmpty()) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Top exact matches (${exactList.size})",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = glass.textPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = onShuffleResults,
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = glass.activePillBg,
                                        contentColor = glass.activePillText
                                    ),
                                    modifier = Modifier.testTag("music_search_shuffle_all")
                                ) {
                                    Icon(Icons.Rounded.Shuffle, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.vybes_music_shuffle_all))
                                }
                            }
                        }
                        items(exactList, key = { "sr_${it.stableKey}" }) { track ->
                            val isCurrent = playerState.currentTrack?.stableKey == track.stableKey
                            GlassTrackRow(
                                track = track,
                                isCurrentTrack = isCurrent,
                                isPlaying = isCurrent && playerState.isPlaying,
                                isLiked = likedIds.contains(track.stableKey),
                                isDownloaded = downloadedIds.contains(track.downloadSafeId),
                                downloadProgress = downloadProgress[track.downloadSafeId],
                                onClick = { onPlayTrack(track, exactList) },
                                onToggleLike = { onToggleLike(track) },
                                onPlayNext = { onPlayNext(track) },
                                onAddToQueue = { onAddToQueue(track) },
                                onStartRadio = { onStartRadio(track) },
                                onDownloadOrRemove = { onDownloadOrRemove(track) },
                                onSaveToDevice = { onSaveToDevice(track) },
                                onAddToPlaylist = { onAddToPlaylist(track) }
                            )
                        }
                    } else if (localMatches.isEmpty()) {
                        item {
                            Text(
                                text = if (isOnline) "No matching songs found. Try another keyword." else "You are offline — no matching local files found.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = glass.textSecondary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp)
                            )
                        }
                    }

                    // Related Artists (Smart Search)
                    if (smartBundle.relatedArtists.isNotEmpty()) {
                        item {
                            Text(
                                text = "Related Artists",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = glass.textPrimary,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp)
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(smartBundle.relatedArtists) { artist ->
                                    GlassChip(
                                        label = artist,
                                        selected = false,
                                        onClick = {
                                            focusManager.clearFocus()
                                            onSubmitSearch(artist)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Related Playlists / Artist Essentials
                    if (smartBundle.relatedPlaylists.isNotEmpty()) {
                        item {
                            Text(
                                text = "Related Playlists & Radio",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = glass.textPrimary,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp)
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(smartBundle.relatedPlaylists, key = { it.id }) { mix ->
                                    LiquidGlassContainer(
                                        modifier = Modifier
                                            .width(190.dp)
                                            .liquidPress(onClick = { onPlayMix(mix) }),
                                        shape = RoundedCornerShape(16.dp),
                                        elevation = GlassElevation.LOW
                                    ) {
                                        Column(Modifier.padding(12.dp)) {
                                            Text(mix.badge, style = MaterialTheme.typography.labelSmall, color = glass.accentPrimary)
                                            Text(mix.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = glass.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("${mix.tracks.size} tracks • ${mix.subtitle}", style = MaterialTheme.typography.bodySmall, color = glass.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Recommended Albums
                    if (smartBundle.recommendedAlbums.isNotEmpty()) {
                        item {
                            Text(
                                text = "Recommended Albums",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = glass.textPrimary,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp)
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(smartBundle.recommendedAlbums) { album ->
                                    GlassChip(
                                        label = album,
                                        selected = false,
                                        onClick = {
                                            focusManager.clearFocus()
                                            onSubmitSearch(album)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Popular tracks from the same artist
                    if (smartBundle.sameArtistPopular.isNotEmpty()) {
                        item {
                            Text(
                                text = "More from this Artist",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = glass.textPrimary,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp)
                            )
                        }
                        items(smartBundle.sameArtistPopular, key = { "same_${it.stableKey}" }) { track ->
                            val isCurrent = playerState.currentTrack?.stableKey == track.stableKey
                            GlassTrackRow(
                                track = track,
                                isCurrentTrack = isCurrent,
                                isPlaying = isCurrent && playerState.isPlaying,
                                isLiked = likedIds.contains(track.stableKey),
                                isDownloaded = downloadedIds.contains(track.downloadSafeId),
                                downloadProgress = downloadProgress[track.downloadSafeId],
                                onClick = { onPlayTrack(track, smartBundle.sameArtistPopular) },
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

                    // Similar Songs / Similar Sound
                    if (smartBundle.similarSongs.isNotEmpty()) {
                        item {
                            Text(
                                text = "Similar Songs You Might Like",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = glass.textPrimary,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp)
                            )
                        }
                        items(smartBundle.similarSongs, key = { "sim_${it.stableKey}" }) { track ->
                            val isCurrent = playerState.currentTrack?.stableKey == track.stableKey
                            GlassTrackRow(
                                track = track,
                                isCurrentTrack = isCurrent,
                                isPlaying = isCurrent && playerState.isPlaying,
                                isLiked = likedIds.contains(track.stableKey),
                                isDownloaded = downloadedIds.contains(track.downloadSafeId),
                                downloadProgress = downloadProgress[track.downloadSafeId],
                                onClick = { onPlayTrack(track, smartBundle.similarSongs) },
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

                    // Local device file matches
                    if (localMatches.isNotEmpty()) {
                        item {
                            Text(
                                text = "On this device (${localMatches.size})",
                                style = MaterialTheme.typography.titleMedium,
                                color = glass.textPrimary,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp)
                            )
                        }
                        items(localMatches, key = { "lm_${it.stableKey}" }) { local ->
                            val isCurrent = playerState.currentTrack?.stableKey == local.stableKey
                            GlassTrackRow(
                                track = local,
                                isCurrentTrack = isCurrent,
                                isPlaying = isCurrent && playerState.isPlaying,
                                isLiked = likedIds.contains(local.stableKey),
                                isDownloaded = false,
                                onClick = { onPlayTrack(local, localMatches) },
                                onToggleLike = { onToggleLike(local) },
                                onPlayNext = { onPlayNext(local) },
                                onAddToQueue = { onAddToQueue(local) },
                                onStartRadio = { onStartRadio(local) },
                                onDownloadOrRemove = { onDownloadOrRemove(local) },
                                onSaveToDevice = { onSaveToDevice(local) },
                                onAddToPlaylist = { onAddToPlaylist(local) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExploreTileCard(
    tile: ExploreTile,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    LiquidGlassContainer(
        modifier = modifier
            .height(92.dp)
            .liquidPress(onClick = onClick)
            .testTag("music_tile_${tile.title.lowercase().replace(" ", "_")}"),
        shape = RoundedCornerShape(18.dp),
        elevation = GlassElevation.MID,
        tintColor = tile.colorA
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(tile.colorA.copy(alpha = 0.32f), tile.colorB.copy(alpha = 0.14f))
                    )
                )
                .padding(14.dp)
        ) {
            Icon(
                imageVector = tile.icon,
                contentDescription = tile.title,
                tint = tile.colorA,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(26.dp)
            )
            Text(
                text = tile.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = LocalLiquidGlass.current.textPrimary,
                modifier = Modifier.align(Alignment.BottomStart)
            )
        }
    }
}

@Composable
private fun VideoThumbnailCard(
    track: MusicTrack,
    onClick: () -> Unit
) {
    val glass = LocalLiquidGlass.current
    LiquidGlassContainer(
        modifier = Modifier
            .width(240.dp)
            .liquidPress(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        elevation = GlassElevation.LOW
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(glass.elevatedSurface)
            ) {
                AsyncImage(
                    model = track.artworkUrl,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                PlayPillBadge(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(track.title, style = MaterialTheme.typography.titleSmall, color = glass.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, style = MaterialTheme.typography.bodySmall, color = glass.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

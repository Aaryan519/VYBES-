package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.MusicPlayerState
import com.example.data.model.Playlist
import com.example.data.model.VybesTrack
import com.example.ui.components.MusicTasteProfileCard
import com.example.ui.components.vybesTextFieldColors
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
import com.example.ui.theme.VybesAvatar
import com.example.ui.theme.VybesEmptyState
import com.example.ui.theme.VybesEqualizer
import com.example.ui.theme.VybesPulseBadge
import com.example.ui.viewmodel.MusicDiscoveryViewModel
import com.example.ui.viewmodel.SocialViewModel
import com.example.util.MediaUtils

@Composable
fun MusicScreen(
    socialVm: SocialViewModel,
    musicVm: MusicDiscoveryViewModel,
    playerState: MusicPlayerState,
    bottomPadding: PaddingValues,
    onPlayTrack: (VybesTrack, List<VybesTrack>) -> Unit,
    onAddToPlaylist: (VybesTrack) -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
    onCreatePlaylist: () -> Unit
) {
    val context = LocalContext.current
    val musicState by musicVm.state.collectAsState()
    val likedTracks by socialVm.likedTracks.collectAsState()
    val likedIds by socialVm.likedTrackIds.collectAsState()
    val recentlyPlayed by socialVm.recentlyPlayed.collectAsState()
    val downloads by socialVm.downloads.collectAsState()
    val playlists by socialVm.playlists.collectAsState()
    val musicTasteState by socialVm.musicTasteState.collectAsState()

    var sectionTab by remember { mutableIntStateOf(0) } // 0 = Discover, 1 = Library
    var libraryFilter by remember { mutableStateOf("Liked") }

    val safAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            musicVm.addLocalAudioUris(context, uris) { added ->
                socialVm.showToast("Added ${added.size} local full-length track(s)")
            }
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            musicVm.scanMediaStoreAudio(context)
            socialVm.showToast("Scanning device audio...")
        } else {
            socialVm.showToast("Permission denied — use Pick Audio Files instead.")
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Header + Search
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Music", style = MaterialTheme.typography.headlineLarge, color = TextPrimary)
                    Text("Full-length streaming • zero 30s previews", style = MaterialTheme.typography.labelSmall, color = EmeraldLive)
                }
                IconButton(onClick = { musicVm.refreshAll() }) {
                    Icon(Icons.Rounded.Refresh, "Refresh music", tint = SoftLavender)
                }
            }
            Spacer(Modifier.height(8.dp))
            TabRow(
                selectedTabIndex = sectionTab,
                containerColor = Color.Transparent,
                contentColor = TextPrimary,
                indicator = { positions ->
                    SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(positions[sectionTab]),
                        color = ElectricPurpleBright
                    )
                },
                divider = {}
            ) {
                Tab(selected = sectionTab == 0, onClick = { sectionTab = 0 }, text = { Text("Discover") })
                Tab(selected = sectionTab == 1, onClick = { sectionTab = 1 }, text = { Text("Library") })
            }
        }

        if (sectionTab == 0) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = bottomPadding.calculateBottomPadding() + 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // Search Bar
                item {
                    OutlinedTextField(
                        value = musicState.searchQuery,
                        onValueChange = { musicVm.updateSearchQuery(it) },
                        leadingIcon = { Icon(Icons.Rounded.Search, null, tint = SoftLavender) },
                        trailingIcon = {
                            if (musicState.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { musicVm.updateSearchQuery("") }) {
                                    Icon(Icons.Rounded.Close, "Clear", tint = TextSecondary)
                                }
                            }
                        },
                        placeholder = { Text("Search songs, artists, moods...") },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        colors = vybesTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .testTag("music_search_input")
                    )
                }

                // Active Artist Drill-down
                val selectedArtist = musicState.selectedArtist
                if (selectedArtist != null) {
                    item {
                        LiquidGlassCard(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            borderColor = ElectricPurpleBright.copy(alpha = 0.55f)
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    VybesAvatar(selectedArtist.avatarUrl, selectedArtist.name, size = 48.dp, showRing = true)
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(selectedArtist.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                        Text("@${selectedArtist.handle} • ${MediaUtils.formatCount(selectedArtist.followerCount)} followers", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                    }
                                    IconButton(onClick = { musicVm.closeArtist() }) {
                                        Icon(Icons.Rounded.Close, "Close artist", tint = TextSecondary)
                                    }
                                }
                                musicState.artistTracks.take(8).forEach { t ->
                                    TrackRow(
                                        track = t,
                                        isActive = playerState.currentTrack?.trackId == t.trackId,
                                        isPlaying = playerState.isPlaying,
                                        isLiked = likedIds.contains(MediaUtils.sanitizeFirestoreId(t.trackId)),
                                        onPlay = { onPlayTrack(t, musicState.artistTracks) },
                                        onLike = { socialVm.toggleLikeTrack(t) },
                                        onAddToPlaylist = { onAddToPlaylist(t) }
                                    )
                                }
                            }
                        }
                    }
                }

                // Search results mode
                if (musicState.searchQuery.isNotBlank()) {
                    if (musicState.searchLoading) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = ElectricPurpleBright)
                            }
                        }
                    } else if (musicState.searchResults.isEmpty()) {
                        item {
                            VybesEmptyState(Icons.Rounded.Search, "No tracks found", "Try another artist or song keyword.")
                        }
                    } else {
                        item {
                            Text("Search Results", style = MaterialTheme.typography.titleLarge, color = TextPrimary, modifier = Modifier.padding(horizontal = 16.dp))
                        }
                        items(musicState.searchResults, key = { "sr_${it.trackId}" }) { track ->
                            TrackRow(
                                track = track,
                                isActive = playerState.currentTrack?.trackId == track.trackId,
                                isPlaying = playerState.isPlaying,
                                isLiked = likedIds.contains(MediaUtils.sanitizeFirestoreId(track.trackId)),
                                onPlay = { onPlayTrack(track, musicState.searchResults) },
                                onLike = { socialVm.toggleLikeTrack(track) },
                                onAddToPlaylist = { onAddToPlaylist(track) },
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                    }
                } else {
                    // Hero Banner
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(152.dp)
                                .padding(horizontal = 16.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .clickable {
                                    musicState.trending.firstOrNull()?.let { onPlayTrack(it, musicState.trending) }
                                }
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.vybes_music_banner),
                                contentDescription = "VYBES Music Hero",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Brush.horizontalGradient(listOf(Color(0xD906060B), Color(0x5506060B))))
                            )
                            Column(
                                modifier = Modifier.align(Alignment.CenterStart).padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                VybesPulseBadge("AUDIUS • FULL-LENGTH 320KBPS", color = NeonCyan)
                                Text("Feel the Sound", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                                Text(
                                    musicState.trending.firstOrNull()?.let { "Tap to play: ${it.title}" }
                                        ?: "Complete tracks, synced lyrics & EQ.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SoftLavender,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Mood / Genre chips
                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(musicVm.moodGenres) { genre ->
                                FilterChip(
                                    selected = musicState.selectedGenre == genre,
                                    onClick = { musicVm.selectGenre(genre) },
                                    label = { Text(genre) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = ElectricPurple,
                                        selectedLabelColor = TextPrimary
                                    )
                                )
                            }
                        }
                    }

                    if (musicState.isLoading) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = ElectricPurpleBright)
                            }
                        }
                    } else if (musicState.errorMessage != null && musicState.trending.isEmpty()) {
                        item {
                            VybesEmptyState(
                                icon = Icons.Rounded.GraphicEq,
                                title = "Stream catalog offline",
                                subtitle = musicState.errorMessage.orEmpty(),
                                actionLabel = "Retry",
                                onAction = { musicVm.refreshAll() }
                            )
                        }
                    } else {
                        // Quick Picks
                        if (musicState.trending.size >= 4) {
                            item {
                                Text("Quick Picks", style = MaterialTheme.typography.titleLarge, color = TextPrimary, modifier = Modifier.padding(horizontal = 16.dp))
                                Spacer(Modifier.height(10.dp))
                                Column(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    musicState.trending.take(4).chunked(2).forEach { pair ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            pair.forEach { t ->
                                                LiquidGlassCard(
                                                    modifier = Modifier.weight(1f),
                                                    shape = RoundedCornerShape(14.dp),
                                                    onClick = { onPlayTrack(t, musicState.trending) }
                                                ) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Box(
                                                            modifier = Modifier.size(52.dp).background(ElevatedGlass),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Icon(Icons.Rounded.MusicNote, null, tint = SoftLavender, modifier = Modifier.size(18.dp))
                                                            if (t.artworkUrl.isNotBlank()) {
                                                                AsyncImage(t.artworkUrl, t.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                                            }
                                                        }
                                                        Text(
                                                            t.title,
                                                            style = MaterialTheme.typography.labelLarge,
                                                            color = TextPrimary,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.padding(horizontal = 8.dp).weight(1f)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Recently Played
                        if (recentlyPlayed.isNotEmpty()) {
                            item {
                                val tracks = recentlyPlayed.map { it.toVybesTrack() }
                                HorizontalTrackCarousel(
                                    title = "Recently Played",
                                    tracks = tracks,
                                    onPlayTrack = { onPlayTrack(it, tracks) }
                                )
                            }
                        }

                        // New Releases
                        if (musicState.newReleases.isNotEmpty()) {
                            item {
                                HorizontalTrackCarousel(
                                    title = "New Releases",
                                    tracks = musicState.newReleases,
                                    onPlayTrack = { onPlayTrack(it, musicState.newReleases) }
                                )
                            }
                        }

                        // Server-backed Taste Profile Refresh (zero fake recommendations)
                        item {
                            MusicTasteProfileCard(
                                state = musicTasteState,
                                onRefresh = { socialVm.refreshMusicRecommendations() }
                            )
                        }

                        // Made For You
                        if (musicState.recommended.isNotEmpty()) {
                            item {
                                HorizontalTrackCarousel(
                                    title = "Made For You",
                                    tracks = musicState.recommended,
                                    onPlayTrack = { onPlayTrack(it, musicState.recommended) }
                                )
                            }
                        }

                        // Popular Artists
                        if (musicState.popularArtists.isNotEmpty()) {
                            item {
                                Column {
                                    Text("Popular Artists", style = MaterialTheme.typography.titleLarge, color = TextPrimary, modifier = Modifier.padding(horizontal = 16.dp))
                                    Spacer(Modifier.height(10.dp))
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        items(musicState.popularArtists, key = { it.id }) { artist ->
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier
                                                    .width(86.dp)
                                                    .clickable { musicVm.openArtist(artist) }
                                            ) {
                                                VybesAvatar(artist.avatarUrl, artist.name, size = 76.dp, showRing = artist.verified)
                                                Spacer(Modifier.height(6.dp))
                                                Text(artist.name, style = MaterialTheme.typography.labelLarge, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(MediaUtils.formatCount(artist.followerCount), style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Trending Full List
                        if (musicState.trending.isNotEmpty()) {
                            item {
                                Text(
                                    "Trending ${if (musicState.selectedGenre == "All") "Now" else musicState.selectedGenre}",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = TextPrimary,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            }
                            items(musicState.trending, key = { "tr_${it.trackId}" }) { track ->
                                TrackRow(
                                    track = track,
                                    isActive = playerState.currentTrack?.trackId == track.trackId,
                                    isPlaying = playerState.isPlaying,
                                    isLiked = likedIds.contains(MediaUtils.sanitizeFirestoreId(track.trackId)),
                                    onPlay = { onPlayTrack(track, musicState.trending) },
                                    onLike = { socialVm.toggleLikeTrack(track) },
                                    onAddToPlaylist = { onAddToPlaylist(track) },
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // Library Section
            Column(modifier = Modifier.fillMaxSize()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(listOf("Liked", "Playlists", "Downloads", "Device Audio")) { chip ->
                        FilterChip(
                            selected = libraryFilter == chip,
                            onClick = { libraryFilter = chip },
                            label = { Text(chip) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricPurple,
                                selectedLabelColor = TextPrimary
                            )
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 6.dp,
                        bottom = bottomPadding.calculateBottomPadding() + 24.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (libraryFilter) {
                        "Liked" -> {
                            val tracks = likedTracks.map { it.toVybesTrack() }
                            if (tracks.isEmpty()) {
                                item {
                                    VybesEmptyState(
                                        Icons.Rounded.FavoriteBorder,
                                        "No liked songs yet",
                                        "Tap the heart on any full-length track to save it here forever."
                                    )
                                }
                            } else {
                                items(tracks, key = { "lk_${it.trackId}" }) { t ->
                                    TrackRow(
                                        track = t,
                                        isActive = playerState.currentTrack?.trackId == t.trackId,
                                        isPlaying = playerState.isPlaying,
                                        isLiked = true,
                                        onPlay = { onPlayTrack(t, tracks) },
                                        onLike = { socialVm.toggleLikeTrack(t) },
                                        onAddToPlaylist = { onAddToPlaylist(t) }
                                    )
                                }
                            }
                        }
                        "Playlists" -> {
                            item {
                                Button(
                                    onClick = onCreatePlaylist,
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                                    modifier = Modifier.fillMaxWidth().testTag("create_playlist_btn")
                                ) {
                                    Icon(Icons.Rounded.Add, null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Create Playlist", fontWeight = FontWeight.Bold)
                                }
                            }
                            if (playlists.isEmpty()) {
                                item {
                                    VybesEmptyState(
                                        Icons.Rounded.LibraryMusic,
                                        "Build your sound",
                                        "Create personal or collaborative playlists and share them in DMs."
                                    )
                                }
                            } else {
                                items(playlists, key = { it.id }) { pl ->
                                    LiquidGlassCard(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(18.dp),
                                        onClick = { onOpenPlaylist(pl) }
                                    ) {
                                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(54.dp)
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(ElevatedGlass),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Rounded.LibraryMusic, null, tint = SoftLavender)
                                                if (pl.coverArtUrl.isNotBlank()) {
                                                    AsyncImage(pl.coverArtUrl, pl.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                                }
                                            }
                                            Spacer(Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(pl.title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                                Text(
                                                    "${pl.tracks.size} tracks${if (pl.collaborative) " • Collaborative" else ""}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = TextSecondary
                                                )
                                            }
                                            Icon(Icons.Rounded.PlayArrow, "Open playlist", tint = ElectricPurpleBright)
                                        }
                                    }
                                }
                            }
                        }
                        "Downloads" -> {
                            val tracks = downloads.map { it.toVybesTrack() }
                            if (tracks.isEmpty()) {
                                item {
                                    VybesEmptyState(
                                        Icons.Rounded.DownloadDone,
                                        "No offline downloads",
                                        "Tracks that allow offline rights show a download icon inside Now Playing."
                                    )
                                }
                            } else {
                                items(tracks, key = { "dl_${it.trackId}" }) { t ->
                                    TrackRow(
                                        track = t,
                                        isActive = playerState.currentTrack?.trackId == t.trackId,
                                        isPlaying = playerState.isPlaying,
                                        isLiked = likedIds.contains(MediaUtils.sanitizeFirestoreId(t.trackId)),
                                        onPlay = { onPlayTrack(t, tracks) },
                                        onLike = { socialVm.toggleLikeTrack(t) },
                                        onAddToPlaylist = { onAddToPlaylist(t) }
                                    )
                                }
                            }
                        }
                        "Device Audio" -> {
                            item {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    Button(
                                        onClick = { safAudioPicker.launch(arrayOf("audio/*")) },
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Pick Audio Files")
                                    }
                                    Surface(
                                        onClick = {
                                            val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                Manifest.permission.READ_MEDIA_AUDIO
                                            } else {
                                                Manifest.permission.READ_EXTERNAL_STORAGE
                                            }
                                            audioPermissionLauncher.launch(perm)
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        color = ElevatedGlass,
                                        border = BorderStroke(1.dp, GlassBorder),
                                        modifier = Modifier.weight(1f).height(48.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text("Scan Device", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                                        }
                                    }
                                }
                            }
                            if (musicState.localTracks.isEmpty()) {
                                item {
                                    VybesEmptyState(
                                        Icons.Rounded.AudioFile,
                                        "Play your local audio",
                                        "Select MP3, FLAC, or WAV files from your phone to play at full duration with EQ & background controls."
                                    )
                                }
                            } else {
                                items(musicState.localTracks, key = { "loc_${it.trackId}" }) { t ->
                                    TrackRow(
                                        track = t,
                                        isActive = playerState.currentTrack?.trackId == t.trackId,
                                        isPlaying = playerState.isPlaying,
                                        isLiked = likedIds.contains(MediaUtils.sanitizeFirestoreId(t.trackId)),
                                        onPlay = { onPlayTrack(t, musicState.localTracks) },
                                        onLike = { socialVm.toggleLikeTrack(t) },
                                        onAddToPlaylist = { onAddToPlaylist(t) }
                                    )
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
private fun HorizontalTrackCarousel(
    title: String,
    tracks: List<VybesTrack>,
    onPlayTrack: (VybesTrack) -> Unit
) {
    Column {
        Text(title, style = MaterialTheme.typography.titleLarge, color = TextPrimary, modifier = Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(tracks, key = { "${title}_${it.trackId}" }) { track ->
                Column(
                    modifier = Modifier
                        .width(138.dp)
                        .clickable { onPlayTrack(track) }
                ) {
                    Box(
                        modifier = Modifier
                            .size(138.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(ElevatedGlass),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.MusicNote, null, tint = SoftLavender.copy(alpha = 0.6f), modifier = Modifier.size(36.dp))
                        if (track.artworkUrl.isNotBlank()) {
                            AsyncImage(track.artworkUrl, track.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xBB06060B),
                            modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        ) {
                            Text(
                                MediaUtils.formatDuration(track.durationMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(track.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun TrackRow(
    track: VybesTrack,
    isActive: Boolean,
    isPlaying: Boolean,
    isLiked: Boolean,
    onPlay: () -> Unit,
    onLike: () -> Unit,
    onAddToPlaylist: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (isActive) ElectricPurple.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onPlay)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(ElevatedGlass),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.MusicNote, null, tint = SoftLavender)
            if (track.artworkUrl.isNotBlank()) {
                AsyncImage(track.artworkUrl, track.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            if (isActive) {
                Box(
                    modifier = Modifier.fillMaxSize().background(Color(0x9906060B)),
                    contentAlignment = Alignment.Center
                ) {
                    VybesEqualizer(isPlaying = isPlaying, barCount = 3, modifier = Modifier.size(18.dp, 14.dp))
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleSmall,
                color = if (isActive) SoftLavender else TextPrimary,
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
        IconButton(onClick = onLike) {
            Icon(
                imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = if (isLiked) "Unlike" else "Like",
                tint = if (isLiked) NeonPink else TextMuted,
                modifier = Modifier.size(20.dp)
            )
        }
        IconButton(onClick = onAddToPlaylist) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                contentDescription = "Add to playlist",
                tint = TextSecondary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

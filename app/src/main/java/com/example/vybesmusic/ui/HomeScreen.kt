package com.example.vybesmusic.ui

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.MusicCurationConfig
import com.example.vybesmusic.model.DownloadProgress
import com.example.vybesmusic.model.GeneratedMix
import com.example.vybesmusic.model.LocalPlaylist
import com.example.vybesmusic.model.MusicMood
import com.example.vybesmusic.model.MusicPlayerSnapshot
import com.example.vybesmusic.model.MusicTrack
import com.example.vybesmusic.model.RecommendationPrivacySettings
import com.example.vybesmusic.model.RecommendationSection
import com.example.vybesmusic.model.TasteProfile
import com.example.vybesmusic.theme.GlassChip
import com.example.vybesmusic.theme.GlassElevation
import com.example.vybesmusic.theme.GlassTrackRow
import com.example.vybesmusic.theme.LiquidGlassContainer
import com.example.vybesmusic.theme.LocalLiquidGlass
import com.example.vybesmusic.theme.MusicBrandColors
import com.example.vybesmusic.theme.PlayPillBadge
import com.example.vybesmusic.theme.ShimmerTrackSkeleton
import com.example.vybesmusic.theme.TrackArtworkThumb
import com.example.vybesmusic.theme.VybesMusicLogoMark
import com.example.vybesmusic.theme.liquidPress

@Composable
fun VybesMusicHomeScreen(
    quickPicks: List<MusicTrack>,
    sections: List<RecommendationSection>,
    generatedMixes: List<GeneratedMix>,
    tasteProfile: TasteProfile,
    adminCuration: MusicCurationConfig,
    recPrivacy: RecommendationPrivacySettings,
    playlists: List<LocalPlaylist>,
    likedIds: Set<String>,
    downloadedIds: Set<String>,
    downloadProgress: Map<String, DownloadProgress>,
    selectedMood: MusicMood?,
    isLoading: Boolean,
    playerState: MusicPlayerSnapshot,
    bottomPadding: PaddingValues,
    onSelectMood: (MusicMood) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenLibraryPlaylists: () -> Unit,
    onOpenPrivacyControls: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onPlayTrack: (MusicTrack, List<MusicTrack>) -> Unit,
    onToggleLike: (MusicTrack) -> Unit,
    onToggleDislike: (MusicTrack) -> Unit,
    onToggleFollowArtist: (String) -> Unit,
    onSaveMixAsPlaylist: (GeneratedMix) -> Unit,
    onPlayNext: (MusicTrack) -> Unit,
    onAddToQueue: (MusicTrack) -> Unit,
    onStartRadio: (MusicTrack) -> Unit,
    onDownloadOrRemove: (MusicTrack) -> Unit,
    onSaveToDevice: (MusicTrack) -> Unit,
    onAddToPlaylist: (MusicTrack) -> Unit
) {
    val glass = LocalLiquidGlass.current

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(bottom = bottomPadding.calculateBottomPadding() + 24.dp)
        ) {
            // Top Header
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VybesMusicLogoMark(size = 30.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.vybes_music_brand),
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = glass.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onOpenSearch, modifier = Modifier.testTag("music_home_search")) {
                        Icon(Icons.Rounded.Search, stringResource(R.string.vybes_music_cd_search), tint = glass.accentPrimary)
                    }
                    IconButton(onClick = onRefresh, modifier = Modifier.testTag("music_home_refresh")) {
                        Icon(Icons.Rounded.Refresh, stringResource(R.string.vybes_music_cd_refresh), tint = glass.textPrimary)
                    }
                    IconButton(onClick = onOpenSettings, modifier = Modifier.testTag("music_home_settings")) {
                        Icon(Icons.Rounded.Settings, stringResource(R.string.vybes_music_cd_settings), tint = glass.textPrimary)
                    }
                }
            }

            // 12-Mood Selector Strip
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(MusicMood.entries) { mood ->
                        GlassChip(
                            label = "${mood.emoji} ${mood.label}",
                            selected = selectedMood == mood,
                            onClick = { onSelectMood(mood) },
                            modifier = Modifier.testTag("music_mood_${mood.name.lowercase()}")
                        )
                    }
                }
            }

            // Admin-Curated Promotional Music Banner + Taste Pill
            item {
                LiquidGlassContainer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .liquidPress(onClick = onOpenPrivacyControls),
                    shape = RoundedCornerShape(20.dp),
                    elevation = GlassElevation.MID,
                    tintColor = glass.accentPrimary
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.linearGradient(
                                    listOf(glass.accentPrimary.copy(alpha = 0.25f), Color.Transparent)
                                )
                            )
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(glass.accentPrimary.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, null, tint = glass.accentPrimary)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = adminCuration.promoBannerTitle,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = glass.textPrimary
                            )
                            Text(
                                text = if (recPrivacy.personalizationEnabled) {
                                    "Active vibe: ${tasteProfile.dominantMood.emoji} ${tasteProfile.dominantMood.label} • Tap to tune privacy"
                                } else {
                                    "Personalization paused • Showing popular tracks"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = glass.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Personalized Auto Mixes (Daily Mix, Mood Mix, Workout Mix, Romantic Mix, Chill Mix, Discover Weekly, Recently Played Mix)
            if (generatedMixes.isNotEmpty() || playlists.any { it.tracks.isNotEmpty() }) {
                item {
                    SectionHeading(
                        title = stringResource(R.string.vybes_music_recommended_playlists),
                        subtitle = "Auto-generated mixes & your playlists (tap to play)",
                        modifier = Modifier.padding(top = 14.dp, bottom = 8.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(generatedMixes, key = { it.id }) { mix ->
                            val art = mix.tracks.firstOrNull()?.artworkUrl.orEmpty()
                            LiquidGlassContainer(
                                modifier = Modifier
                                    .width(158.dp)
                                    .liquidPress(onClick = {
                                        mix.tracks.firstOrNull()?.let { onPlayTrack(it, mix.tracks) }
                                    })
                                    .testTag("music_mix_${mix.id}"),
                                shape = RoundedCornerShape(18.dp),
                                elevation = GlassElevation.LOW
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Box {
                                        TrackArtworkThumb(art, mix.title, size = 138.dp, cornerRadius = 13.dp)
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = glass.accentPrimary.copy(alpha = 0.88f),
                                            modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                                        ) {
                                            Text(
                                                mix.badge,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                                color = Color.White,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        PlayPillBadge(modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp))
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text(mix.title, style = MaterialTheme.typography.titleSmall, color = glass.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(mix.subtitle, style = MaterialTheme.typography.bodySmall, color = glass.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "Save Mix",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = glass.accentPrimary,
                                        modifier = Modifier
                                            .clickable { onSaveMixAsPlaylist(mix) }
                                            .padding(vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        items(playlists.filter { it.tracks.isNotEmpty() }, key = { "pl_${it.id}" }) { pl ->
                            LiquidGlassContainer(
                                modifier = Modifier
                                    .width(158.dp)
                                    .liquidPress(onClick = {
                                        val first = pl.tracks.firstOrNull()
                                        if (first != null) onPlayTrack(first, pl.tracks) else onOpenLibraryPlaylists()
                                    }),
                                shape = RoundedCornerShape(18.dp),
                                elevation = GlassElevation.LOW
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    TrackArtworkThumb(pl.tracks.firstOrNull()?.artworkUrl.orEmpty(), pl.title, size = 138.dp, cornerRadius = 13.dp)
                                    Spacer(Modifier.height(8.dp))
                                    Text(pl.title, style = MaterialTheme.typography.titleSmall, color = glass.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${pl.tracks.size} tracks • Saved", style = MaterialTheme.typography.bodySmall, color = glass.textSecondary, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }

            // Admin-Featured Artists / Follow Strip (Similar Artists + Curated)
            val artistChips = (adminCuration.featuredArtists + tasteProfile.topArtists).distinct().take(12)
            if (artistChips.isNotEmpty()) {
                item {
                    SectionHeading(
                        title = "Similar & Featured Artists",
                        subtitle = "Follow artists to shape your recommendations",
                        modifier = Modifier.padding(top = 18.dp, bottom = 8.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(artistChips) { artist ->
                            val isFollowing = recPrivacy.followedArtists.any { it.equals(artist, ignoreCase = true) }
                            LiquidGlassContainer(
                                modifier = Modifier.liquidPress(onClick = { onToggleFollowArtist(artist) }),
                                shape = CircleShape,
                                elevation = GlassElevation.LOW,
                                tintColor = if (isFollowing) glass.accentPrimary else Color.Transparent
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isFollowing) Icons.Rounded.PersonRemove else Icons.Rounded.PersonAdd,
                                        contentDescription = if (isFollowing) "Unfollow $artist" else "Follow $artist",
                                        tint = if (isFollowing) glass.accentPrimary else glass.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(artist, style = MaterialTheme.typography.labelLarge, color = glass.textPrimary)
                                }
                            }
                        }
                    }
                }
            }

            // Dynamic Personalized Sections (Made for You, Recommended for You, Because You Listened To, Daily Mix, Discover New Music, etc.)
            if (isLoading && quickPicks.isEmpty()) {
                items(6) { ShimmerTrackSkeleton() }
            } else {
                sections.forEach { section ->
                    if (section.isHorizontal) {
                        item(key = "sec_h_${section.id}") {
                            SectionHeading(
                                title = section.title,
                                subtitle = section.subtitle,
                                modifier = Modifier.padding(top = 20.dp, bottom = 8.dp)
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(section.tracks, key = { "${section.id}_${it.stableKey}" }) { track ->
                                    SquareTrackShelfCard(
                                        track = track,
                                        width = 148.dp,
                                        showPlayOverlay = true,
                                        onHide = { onToggleDislike(track) },
                                        onClick = { onPlayTrack(track, section.tracks) }
                                    )
                                }
                            }
                        }
                    } else {
                        item(key = "sec_v_hdr_${section.id}") {
                            SectionHeading(
                                title = section.title,
                                subtitle = section.subtitle,
                                modifier = Modifier.padding(top = 20.dp, bottom = 6.dp)
                            )
                        }
                        items(section.tracks, key = { "sec_v_${section.id}_${it.stableKey}" }) { track ->
                            val isCurrent = playerState.currentTrack?.stableKey == track.stableKey
                            GlassTrackRow(
                                track = track,
                                isCurrentTrack = isCurrent,
                                isPlaying = isCurrent && playerState.isPlaying,
                                isLiked = likedIds.contains(track.stableKey),
                                isDownloaded = downloadedIds.contains(track.downloadSafeId),
                                downloadProgress = downloadProgress[track.downloadSafeId],
                                onClick = { onPlayTrack(track, section.tracks) },
                                onToggleLike = { onToggleLike(track) },
                                onPlayNext = { onPlayNext(track) },
                                onAddToQueue = { onAddToQueue(track) },
                                onStartRadio = { onStartRadio(track) },
                                onDownloadOrRemove = { onDownloadOrRemove(track) },
                                onSaveToDevice = { onSaveToDevice(track) },
                                onAddToPlaylist = { onAddToPlaylist(track) },
                                testTag = "music_qp_${track.downloadSafeId}"
                            )
                        }
                    }
                }

                // Fallback Popular Tracks list if sections empty
                if (sections.isEmpty() && quickPicks.isNotEmpty()) {
                    item {
                        SectionHeading(
                            title = selectedMood?.label ?: stringResource(R.string.vybes_music_popular_tracks),
                            modifier = Modifier.padding(top = 20.dp, bottom = 6.dp)
                        )
                    }
                    items(quickPicks, key = { "qp_${it.stableKey}" }) { track ->
                        val isCurrent = playerState.currentTrack?.stableKey == track.stableKey
                        GlassTrackRow(
                            track = track,
                            isCurrentTrack = isCurrent,
                            isPlaying = isCurrent && playerState.isPlaying,
                            isLiked = likedIds.contains(track.stableKey),
                            isDownloaded = downloadedIds.contains(track.downloadSafeId),
                            downloadProgress = downloadProgress[track.downloadSafeId],
                            onClick = { onPlayTrack(track, quickPicks) },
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

@Composable
private fun SectionHeading(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    val glass = LocalLiquidGlass.current
    Column(modifier = modifier.padding(horizontal = 16.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = glass.textPrimary)
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = glass.textTertiary)
        }
    }
}

@Composable
private fun SquareTrackShelfCard(
    track: MusicTrack,
    width: androidx.compose.ui.unit.Dp,
    showPlayOverlay: Boolean = false,
    onHide: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val glass = LocalLiquidGlass.current
    LiquidGlassContainer(
        modifier = Modifier.width(width).liquidPress(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        elevation = GlassElevation.LOW
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Box {
                TrackArtworkThumb(track.artworkUrl, track.title, size = width - 16.dp, cornerRadius = 13.dp)
                if (onHide != null) {
                    IconButton(
                        onClick = onHide,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(2.dp)
                            .size(48.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color(0x88000000)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.VisibilityOff, "Not interested", tint = Color.White, modifier = Modifier.size(13.dp))
                        }
                    }
                }
                if (showPlayOverlay) {
                    PlayPillBadge(modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(track.title, style = MaterialTheme.typography.titleSmall, color = glass.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, style = MaterialTheme.typography.bodySmall, color = glass.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

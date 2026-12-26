package com.example.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoLibrary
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.model.Playlist
import com.example.data.model.Post
import com.example.data.model.PublicProfile
import com.example.data.model.UiState
import com.example.data.model.VybesTrack
import com.example.ui.components.vybesTextFieldColors
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VybesAvatar
import com.example.ui.theme.VybesEmptyState
import com.example.ui.viewmodel.MusicDiscoveryViewModel
import com.example.ui.viewmodel.SocialViewModel
import com.example.util.MediaUtils
import kotlinx.coroutines.launch

@Composable
fun ExploreScreen(
    socialVm: SocialViewModel,
    musicVm: MusicDiscoveryViewModel,
    initialQuery: String,
    bottomPadding: PaddingValues,
    onPlayTrack: (VybesTrack, List<VybesTrack>) -> Unit,
    onOpenReels: () -> Unit,
    onOpenReel: (String) -> Unit = { onOpenReels() },
    onOpenPost: (Post) -> Unit = {},
    onOpenPlaylist: (Playlist) -> Unit,
    onOpenCreatorProfile: (PublicProfile) -> Unit
) {
    val scope = rememberCoroutineScope()
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    var activeFilter by remember { mutableStateOf("All") }

    val postsState by socialVm.postsState.collectAsState()
    val explorePage by socialVm.pagination.explorePosts.state.collectAsState()
    val reelsState by socialVm.reelsState.collectAsState()
    val profiles by socialVm.allProfiles.collectAsState()
    val privateUser by socialVm.privateUser.collectAsState()
    val followingIds by socialVm.followingIds.collectAsState()
    val publicPlaylists by socialVm.publicPlaylists.collectAsState()
    val playlistsPage by socialVm.pagination.publicPlaylists.state.collectAsState()
    val myPlaylists by socialVm.playlists.collectAsState()
    val searchHistory by socialVm.searchHistory.collectAsState()
    val musicState by musicVm.state.collectAsState()

    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (explorePage.items.isEmpty() && !explorePage.isInitialLoading) {
            socialVm.pagination.loadExplorePosts(reset = true)
        }
        if (playlistsPage.items.isEmpty() && !playlistsPage.isInitialLoading) {
            socialVm.pagination.loadPublicPlaylists(reset = true)
        }
    }

    val blocked = privateUser?.blockedUids.orEmpty().toSet()
    val livePosts = (postsState as? UiState.Success)?.data.orEmpty()
    val posts = remember(explorePage.items, livePosts, blocked) {
        com.example.data.model.PaginationLogic.mergeUniquePage(
            existing = explorePage.items,
            incoming = livePosts,
            replaceExisting = false,
            keySelector = { it.id }
        ).filter { it.authorId !in blocked }
    }
    val reels = (reelsState as? UiState.Success)?.data.orEmpty().filter { it.authorId !in blocked }
    val allPlaylists = remember(playlistsPage.items, publicPlaylists, myPlaylists) {
        (myPlaylists + publicPlaylists + playlistsPage.items).distinctBy { it.id }
    }

    val trendingTags = remember(posts, reels) {
        (posts.flatMap { it.hashtags } + reels.flatMap { it.hashtags })
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .map { it.key }
            .take(16)
    }

    val q = query.trim().lowercase().removePrefix("#").removePrefix("@")
    val filteredPosts = remember(posts, q) {
        if (q.isBlank()) posts else posts.filter {
            it.caption.lowercase().contains(q) ||
                it.authorUsername.lowercase().contains(q) ||
                it.hashtags.any { tag -> tag.lowercase().contains(q) }
        }
    }
    val filteredReels = remember(reels, q) {
        if (q.isBlank()) reels else reels.filter {
            it.caption.lowercase().contains(q) ||
                it.authorUsername.lowercase().contains(q) ||
                it.hashtags.any { tag -> tag.lowercase().contains(q) }
        }
    }
    val filteredProfiles = remember(profiles, q, socialVm.currentUserId, blocked) {
        profiles.filter { it.userId != socialVm.currentUserId && it.userId !in blocked }.filter {
            q.isBlank() || it.displayName.lowercase().contains(q) || it.username.lowercase().contains(q)
        }
    }
    val filteredPlaylists = remember(allPlaylists, q) {
        if (q.isBlank()) allPlaylists else allPlaylists.filter {
            it.title.lowercase().contains(q) || it.ownerName.lowercase().contains(q) || it.description.lowercase().contains(q)
        }
    }
    val trackPool = remember(q, musicState.trending, musicState.searchResults) {
        val base = if (q.isBlank()) musicState.trending else musicState.searchResults
        if (q.isBlank()) base.take(10) else base.filter {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) || it.genre.lowercase().contains(q)
        }.ifEmpty { base }.take(12)
    }

    fun saveQuery() {
        val clean = query.trim()
        if (clean.length >= 2) scope.launch { socialVm.extras.addSearchHistory(clean) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("Explore", style = MaterialTheme.typography.headlineLarge, color = TextPrimary, modifier = Modifier.weight(1f))
                Surface(
                    onClick = onOpenReels,
                    shape = RoundedCornerShape(50),
                    color = ElectricPurple.copy(alpha = 0.22f),
                    border = BorderStroke(1.dp, ElectricPurpleBright.copy(alpha = 0.6f))
                ) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.VideoLibrary, null, tint = SoftLavender, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Reels", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    musicVm.updateSearchQuery(it.removePrefix("#").removePrefix("@"))
                },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = SoftLavender) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = {
                            query = ""
                            musicVm.updateSearchQuery("")
                        }) {
                            Icon(Icons.Rounded.Close, "Clear search", tint = TextSecondary)
                        }
                    }
                },
                placeholder = { Text("Search users, #hashtags, songs, playlists...") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { saveQuery() }),
                shape = RoundedCornerShape(18.dp),
                colors = vybesTextFieldColors(),
                modifier = Modifier.fillMaxWidth().testTag("explore_search_input")
            )
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("All", "Creators", "Posts", "Reels", "Music", "Playlists", "Hashtags")) { chip ->
                    FilterChip(
                        selected = activeFilter == chip,
                        onClick = { activeFilter = chip },
                        label = { Text(chip) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElectricPurple,
                            selectedLabelColor = TextPrimary
                        )
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomPadding.calculateBottomPadding() + 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Persisted Search History
            if (q.isBlank() && searchHistory.isNotEmpty() && activeFilter == "All") {
                item {
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.History, null, tint = TextMuted, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Recent Searches", style = MaterialTheme.typography.titleSmall, color = SoftLavender, modifier = Modifier.weight(1f))
                            TextButton(onClick = { scope.launch { socialVm.extras.clearSearchHistory() } }) {
                                Text("Clear", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(searchHistory, key = { it.id }) { h ->
                                Surface(
                                    onClick = {
                                        query = h.query
                                        musicVm.updateSearchQuery(h.query.removePrefix("#").removePrefix("@"))
                                    },
                                    shape = RoundedCornerShape(50),
                                    color = ElevatedGlass,
                                    border = BorderStroke(1.dp, GlassBorder)
                                ) {
                                    Text(h.query, style = MaterialTheme.typography.labelSmall, color = TextPrimary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                                }
                            }
                        }
                    }
                }
            }

            // Trending Hashtags
            if ((activeFilter == "All" || activeFilter == "Hashtags") && trendingTags.isNotEmpty()) {
                item {
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Text("Trending Hashtags", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(trendingTags) { tag ->
                                Surface(
                                    onClick = {
                                        query = "#$tag"
                                        scope.launch { socialVm.extras.addSearchHistory("#$tag") }
                                    },
                                    shape = RoundedCornerShape(50),
                                    color = NeonCyan.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.45f))
                                ) {
                                    Text("#$tag", style = MaterialTheme.typography.labelMedium, color = NeonCyan, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                                }
                            }
                        }
                    }
                }
            }

            // Reels Strip
            if ((activeFilter == "All" || activeFilter == "Reels") && filteredReels.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Trending Reels", style = MaterialTheme.typography.titleMedium, color = TextPrimary, modifier = Modifier.weight(1f))
                            Text("Watch all", style = MaterialTheme.typography.labelMedium, color = ElectricPurpleBright, modifier = Modifier.clickable { onOpenReels() })
                        }
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(filteredReels.take(10), key = { "exr_${it.id}" }) { reel ->
                                Box(
                                    modifier = Modifier
                                        .width(126.dp)
                                        .height(190.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(ElevatedGlass)
                                        .clickable { onOpenReel(reel.id) }
                                ) {
                                    AsyncImage(reel.mediaUrl, reel.caption, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xBB06060B)))))
                                    Column(modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)) {
                                        Text("@${reel.authorUsername}", style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${MediaUtils.formatCount(reel.likesCount)} likes", style = MaterialTheme.typography.labelSmall, color = SoftLavender)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Suggested Creators
            if ((activeFilter == "All" || activeFilter == "Creators") && filteredProfiles.isNotEmpty()) {
                item {
                    Text("Suggested Creators", style = MaterialTheme.typography.titleMedium, color = TextPrimary, modifier = Modifier.padding(horizontal = 16.dp))
                }
                items(filteredProfiles, key = { it.userId }) { profile ->
                    val isFollowing = followingIds.contains(profile.userId)
                    LiquidGlassCard(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        shape = RoundedCornerShape(18.dp),
                        onClick = { onOpenCreatorProfile(profile) }
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            VybesAvatar(profile.avatarUrl, profile.displayName, size = 46.dp, showRing = profile.nowPlayingTitle.isNotBlank())
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(profile.displayName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                Text("@${profile.username}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                if (profile.showMusicActivity && profile.nowPlayingTitle.isNotBlank()) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.MusicNote, null, tint = NeonCyan, modifier = Modifier.size(12.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Listening: ${profile.nowPlayingTitle}", style = MaterialTheme.typography.labelSmall, color = NeonCyan, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            Surface(
                                onClick = { socialVm.toggleFollow(profile.userId) },
                                shape = RoundedCornerShape(50),
                                color = if (isFollowing) ElevatedGlass else ElectricPurple,
                                border = BorderStroke(1.dp, if (isFollowing) GlassBorder else ElectricPurpleBright)
                            ) {
                                Text(if (isFollowing) "Following" else "Follow", style = MaterialTheme.typography.labelSmall, color = TextPrimary, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                            }
                        }
                    }
                }
            }

            // Playlists
            if ((activeFilter == "All" || activeFilter == "Playlists") && filteredPlaylists.isNotEmpty()) {
                item {
                    Text("Playlists", style = MaterialTheme.typography.titleMedium, color = TextPrimary, modifier = Modifier.padding(horizontal = 16.dp))
                    Spacer(Modifier.height(8.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(filteredPlaylists, key = { "pl_${it.id}" }) { pl ->
                            LiquidGlassCard(
                                modifier = Modifier.width(154.dp),
                                shape = RoundedCornerShape(18.dp),
                                onClick = { onOpenPlaylist(pl) }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Box(
                                        modifier = Modifier.fillMaxWidth().height(90.dp).clip(RoundedCornerShape(12.dp)).background(ElevatedGlass),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.LibraryMusic, null, tint = SoftLavender, modifier = Modifier.size(30.dp))
                                        if (pl.coverArtUrl.isNotBlank()) AsyncImage(pl.coverArtUrl, pl.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text(pl.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${pl.tracks.size} tracks • ${pl.ownerName}", style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }

            // Music Tracks
            if ((activeFilter == "All" || activeFilter == "Music") && trackPool.isNotEmpty()) {
                item {
                    Text(if (q.isBlank()) "Trending Full Tracks" else "Matching Tracks", style = MaterialTheme.typography.titleMedium, color = TextPrimary, modifier = Modifier.padding(horizontal = 16.dp))
                }
                items(trackPool, key = { "ex_${it.trackId}" }) { track ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable {
                            saveQuery()
                            onPlayTrack(track, trackPool)
                        }.padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.size(50.dp).clip(RoundedCornerShape(12.dp)).background(ElevatedGlass),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.MusicNote, null, tint = SoftLavender)
                            if (track.artworkUrl.isNotBlank()) AsyncImage(track.artworkUrl, track.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(track.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${track.artist} • ${MediaUtils.formatDuration(track.durationMs)}", style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1)
                        }
                        Icon(Icons.Rounded.PlayArrow, "Play track", tint = ElectricPurpleBright)
                    }
                }
            }

            // Discover Posts Grid
            if (activeFilter == "All" || activeFilter == "Posts") {
                if (filteredPosts.isEmpty()) {
                    item {
                        VybesEmptyState(Icons.Rounded.Explore, "No matching posts", "Try another keyword or create a post to start the trend.")
                    }
                } else {
                    item {
                        Text("Discover Posts", style = MaterialTheme.typography.titleMedium, color = TextPrimary, modifier = Modifier.padding(horizontal = 16.dp))
                    }
                    items(filteredPosts.chunked(3)) { rowPosts ->
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            rowPosts.forEach { post ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(ElevatedGlass)
                                        .clickable { onOpenPost(post) }
                                ) {
                                    AsyncImage(post.mediaUrl, post.caption, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    if (post.attachedTrackId.isNotBlank()) {
                                        Surface(shape = RoundedCornerShape(50), color = Color(0xAA06060B), modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                                            Icon(Icons.Rounded.MusicNote, null, tint = NeonCyan, modifier = Modifier.padding(4.dp).size(12.dp))
                                        }
                                    }
                                }
                            }
                            repeat(3 - rowPosts.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    if (explorePage.hasMore && q.isBlank()) {
                        item(key = "explore_load_more") {
                            Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                if (explorePage.isLoadingMore) {
                                    androidx.compose.material3.CircularProgressIndicator(color = ElectricPurpleBright, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                } else {
                                    TextButton(onClick = { socialVm.pagination.loadExplorePosts(reset = false) }) {
                                        Text("Load more posts", color = SoftLavender)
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

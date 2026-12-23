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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.model.MusicPlayerState
import com.example.data.model.Playlist
import com.example.data.model.PublicProfile
import com.example.data.model.UiState
import com.example.data.model.VybesTrack
import com.example.ui.components.CreateHighlightDialog
import com.example.ui.components.FollowersFollowingSheet
import com.example.ui.components.ReportDialog
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.MidnightBlack
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VybesAvatar
import com.example.ui.theme.VybesEmptyState
import com.example.ui.theme.VybesEqualizer
import com.example.ui.viewmodel.SocialViewModel
import com.example.util.MediaUtils
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen(
    socialVm: SocialViewModel,
    playerState: MusicPlayerState,
    bottomPadding: PaddingValues,
    viewedProfile: PublicProfile? = null,
    onEditProfile: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
    onOpenReels: () -> Unit = {},
    onPlayTrack: (VybesTrack) -> Unit,
    onOpenCreate: () -> Unit,
    onMessageCreator: ((PublicProfile) -> Unit)? = null,
    onSelectProfile: ((PublicProfile) -> Unit)? = null,
    onBack: (() -> Unit)? = null
) {
    if (onBack != null) BackHandler(onBack = onBack)
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current

    val myProfile by socialVm.myProfile.collectAsState()
    val allProfiles by socialVm.allProfiles.collectAsState()
    val privateUser by socialVm.privateUser.collectAsState()
    val followingIds by socialVm.followingIds.collectAsState()
    val postsState by socialVm.postsState.collectAsState()
    val reelsState by socialVm.reelsState.collectAsState()
    val savedIds by socialVm.savedPostIds.collectAsState()
    val savedReelIds by socialVm.savedReelIds.collectAsState()
    val playlists by socialVm.playlists.collectAsState()
    val publicPlaylists by socialVm.publicPlaylists.collectAsState()

    val isMe = viewedProfile == null || viewedProfile.userId == socialVm.currentUserId
    val profile = if (isMe) (myProfile ?: socialVm.currentProfileFallback()) else viewedProfile!!

    val highlights by remember(profile.userId) {
        socialVm.extras.observeHighlights(profile.userId)
    }.collectAsState(initial = emptyList())
    val followersEdges by remember(profile.userId) {
        socialVm.extras.observeFollowersOf(profile.userId)
    }.collectAsState(initial = emptyList())
    val followingEdges by remember(profile.userId) {
        socialVm.extras.observeFollowingOf(profile.userId)
    }.collectAsState(initial = emptyList())

    var selectedTab by remember { mutableIntStateOf(0) } // 0 Posts, 1 Reels, 2 Saved, 3 Tagged, 4 Playlists
    var showFollowersSheet by remember { mutableStateOf(false) }
    var showFollowingSheet by remember { mutableStateOf(false) }
    var showNewHighlight by remember { mutableStateOf(false) }
    var showReport by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }

    val allPosts = (postsState as? UiState.Success)?.data.orEmpty()
    val allReels = (reelsState as? UiState.Success)?.data.orEmpty()
    val userPosts = allPosts.filter { it.authorId == profile.userId }
    val userReels = allReels.filter { it.authorId == profile.userId }
    val savedPosts = allPosts.filter { savedIds.contains(it.id) }
    val savedReels = allReels.filter { savedReelIds.contains(it.id) }
    val taggedPosts = allPosts.filter {
        val u = profile.username.lowercase()
        it.taggedUsernames.any { t -> t.lowercase() == u } || it.mentions.any { m -> m.lowercase() == u }
    }
    val shownPlaylists = if (isMe) playlists else publicPlaylists.filter { it.ownerId == profile.userId }
    val isFollowing = followingIds.contains(profile.userId)
    val isPrivateLocked = !isMe && profile.privateAccount && !isFollowing

    val containerMod = if (onBack != null) {
        Modifier.fillMaxSize().background(MidnightBlack).statusBarsPadding().navigationBarsPadding()
    } else Modifier.fillMaxSize()

    LazyColumn(
        modifier = containerMod,
        contentPadding = PaddingValues(bottom = bottomPadding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header Bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
                    }
                }
                if (profile.privateAccount) {
                    Icon(Icons.Rounded.Lock, "Private account", tint = SoftLavender, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text("@${profile.username}", style = MaterialTheme.typography.titleLarge, color = TextPrimary, modifier = Modifier.weight(1f))
                if (isMe) {
                    IconButton(onClick = onOpenSettings, modifier = Modifier.testTag("profile_settings_btn")) {
                        Icon(Icons.Rounded.Settings, "Privacy and settings", tint = TextPrimary)
                    }
                } else {
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Rounded.MoreVert, "Profile options", tint = TextPrimary)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = ObsidianSurface) {
                            DropdownMenuItem(
                                text = { Text("Block User", color = CoralError) },
                                onClick = {
                                    menuOpen = false
                                    scope.launch {
                                        socialVm.extras.updateSafetyList("blockedUids", privateUser?.blockedUids.orEmpty() + profile.userId)
                                            .onSuccess {
                                                socialVm.showToast("Blocked @${profile.username}")
                                                onBack?.invoke()
                                            }
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Report Account", color = CoralError) },
                                onClick = { menuOpen = false; showReport = true }
                            )
                        }
                    }
                }
            }
        }

        // Avatar & Stats
        item {
            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    VybesAvatar(profile.avatarUrl, profile.displayName, size = 82.dp, showRing = true)
                    Spacer(Modifier.width(20.dp))
                    Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceEvenly) {
                        StatBlock("Posts", userPosts.size.toLong()) {}
                        StatBlock("Followers", maxOf(profile.followersCount, followersEdges.size.toLong())) { showFollowersSheet = true }
                        StatBlock("Following", maxOf(profile.followingCount, followingEdges.size.toLong())) { showFollowingSheet = true }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(profile.displayName, style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                if (profile.bio.isNotBlank()) {
                    Text(profile.bio, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                }
                if (profile.website.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable {
                            val site = profile.website
                            if (site.startsWith("https://", ignoreCase = true) || site.startsWith("http://", ignoreCase = true)) {
                                runCatching { uriHandler.openUri(site) }
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Link, null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(profile.website.removePrefix("https://").removePrefix("http://"), style = MaterialTheme.typography.labelMedium, color = NeonCyan, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (isMe) {
                        Button(
                            onClick = onEditProfile,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                            modifier = Modifier.weight(1f).testTag("edit_profile_btn")
                        ) {
                            Icon(Icons.Rounded.Edit, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Edit Profile", fontWeight = FontWeight.Bold)
                        }
                        Surface(
                            onClick = onOpenCreate,
                            shape = RoundedCornerShape(14.dp),
                            color = ElevatedGlass,
                            border = BorderStroke(1.dp, GlassBorder),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("New Post", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                            }
                        }
                    } else {
                        Button(
                            onClick = { socialVm.toggleFollow(profile.userId) },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = if (isFollowing) ElevatedGlass else ElectricPurple),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (isFollowing) "Following" else "Follow", fontWeight = FontWeight.Bold)
                        }
                        Surface(
                            onClick = { onMessageCreator?.invoke(profile) },
                            shape = RoundedCornerShape(14.dp),
                            color = ElevatedGlass,
                            border = BorderStroke(1.dp, GlassBorder),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.AutoMirrored.Rounded.Chat, null, tint = SoftLavender, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Message", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                            }
                        }
                    }
                }
            }
        }

        // Story Highlights Row
        if (isMe || highlights.isNotEmpty()) {
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (isMe) {
                        item {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.width(68.dp).clickable { showNewHighlight = true }
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = ElevatedGlass,
                                    border = BorderStroke(1.dp, GlassBorder),
                                    modifier = Modifier.size(60.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.Add, "New Highlight", tint = SoftLavender)
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text("New", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            }
                        }
                    }
                    items(highlights, key = { it.id }) { hl ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.width(68.dp).clickable {
                                if (isMe) {
                                    scope.launch {
                                        socialVm.extras.deleteHighlight(hl.id)
                                            .onSuccess { socialVm.showToast("Highlight \"${hl.title}\" removed") }
                                    }
                                }
                            }
                        ) {
                            VybesAvatar(hl.coverUrl, hl.title, size = 60.dp, showRing = true)
                            Spacer(Modifier.height(4.dp))
                            Text(hl.title, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        // Currently Playing Status Card
        val liveTrack = if (isMe) playerState.currentTrack else null
        if (profile.showMusicActivity && (liveTrack != null || profile.nowPlayingTitle.isNotBlank())) {
            val title = liveTrack?.title ?: profile.nowPlayingTitle
            val artist = liveTrack?.artist ?: profile.nowPlayingArtist
            val art = liveTrack?.artworkUrl ?: profile.nowPlayingArtUrl
            item {
                LiquidGlassCard(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(18.dp),
                    borderColor = NeonCyan.copy(alpha = 0.45f),
                    onClick = { if (liveTrack != null) onPlayTrack(liveTrack) }
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(ElevatedGlass), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.MusicNote, null, tint = SoftLavender)
                            if (art.isNotBlank()) AsyncImage(art, title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("CURRENTLY VIBING TO", style = MaterialTheme.typography.labelSmall, color = NeonCyan)
                            Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(artist, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1)
                        }
                        VybesEqualizer(isPlaying = playerState.isPlaying, barCount = 4, modifier = Modifier.size(20.dp, 16.dp))
                    }
                }
            }
        }

        if (isPrivateLocked) {
            item {
                VybesEmptyState(
                    Icons.Rounded.Lock,
                    "This account is private",
                    "Follow @${profile.username} to see their posts, reels, and tagged moments."
                )
            }
        } else {
            // Tabs: Posts | Reels | Saved (me) | Tagged | Playlists
            item {
                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = Color.Transparent,
                    contentColor = TextPrimary,
                    indicator = { positions ->
                        SecondaryIndicator(Modifier.tabIndicatorOffset(positions[selectedTab.coerceAtMost(positions.lastIndex)]), color = ElectricPurpleBright)
                    },
                    divider = {}
                ) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, icon = { Icon(Icons.Rounded.GridOn, "Posts") })
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, icon = { Icon(Icons.Rounded.VideoLibrary, "Reels") })
                    if (isMe) Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, icon = { Icon(Icons.Rounded.BookmarkBorder, "Saved") })
                    Tab(selected = selectedTab == 3, onClick = { selectedTab = 3 }, icon = { Icon(Icons.Rounded.AlternateEmail, "Tagged") })
                    Tab(selected = selectedTab == 4, onClick = { selectedTab = 4 }, icon = { Icon(Icons.Rounded.LibraryMusic, "Playlists") })
                }
            }

            when (selectedTab) {
                0 -> if (userPosts.isEmpty()) item { VybesEmptyState(Icons.Rounded.GridOn, "No posts yet", "Share your first photo carousel or video with music.") }
                else items(userPosts.chunked(3)) { row -> MediaGridRow(row.map { it.mediaUrl to it.attachedTrackId.isNotBlank() }) }

                1 -> if (userReels.isEmpty()) item { VybesEmptyState(Icons.Rounded.VideoLibrary, "No reels yet", "Publish your first vertical Reel.") }
                else items(userReels.chunked(3)) { row ->
                    MediaGridRow(row.map { it.mediaUrl to it.attachedTrackId.isNotBlank() }, onClick = onOpenReels)
                }

                2 -> if (savedPosts.isEmpty() && savedReels.isEmpty()) item { VybesEmptyState(Icons.Rounded.BookmarkBorder, "No saved items", "Bookmark posts or reels you love.") }
                else {
                    val combined = savedPosts.map { it.mediaUrl to it.attachedTrackId.isNotBlank() } + savedReels.map { it.mediaUrl to it.attachedTrackId.isNotBlank() }
                    items(combined.chunked(3)) { row -> MediaGridRow(row) }
                }

                3 -> if (taggedPosts.isEmpty()) item { VybesEmptyState(Icons.Rounded.AlternateEmail, "No tagged posts", "Posts mentioning @${profile.username} appear here.") }
                else items(taggedPosts.chunked(3)) { row -> MediaGridRow(row.map { it.mediaUrl to it.attachedTrackId.isNotBlank() }) }

                4 -> if (shownPlaylists.isEmpty()) item { VybesEmptyState(Icons.Rounded.LibraryMusic, "No playlists yet", "Create playlists inside the Music tab.") }
                else items(shownPlaylists, key = { it.id }) { pl ->
                    LiquidGlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), shape = RoundedCornerShape(16.dp), onClick = { onOpenPlaylist(pl) }) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.LibraryMusic, null, tint = SoftLavender)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pl.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                Text("${pl.tracks.size} tracks", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                            Icon(Icons.Rounded.PlayArrow, "Open playlist", tint = ElectricPurpleBright)
                        }
                    }
                }
            }
        }
    }

    if (showFollowersSheet) {
        val followerProfiles = allProfiles.filter { p -> followersEdges.any { it.followerId == p.userId } }
        FollowersFollowingSheet(
            title = "Followers",
            profiles = followerProfiles,
            followingIds = followingIds,
            currentUid = socialVm.currentUserId,
            onToggleFollow = { socialVm.toggleFollow(it) },
            onOpenProfile = { onSelectProfile?.invoke(it) },
            onDismiss = { showFollowersSheet = false }
        )
    }

    if (showFollowingSheet) {
        val followingProfiles = allProfiles.filter { p -> followingEdges.any { it.targetId == p.userId } }
        FollowersFollowingSheet(
            title = "Following",
            profiles = followingProfiles,
            followingIds = followingIds,
            currentUid = socialVm.currentUserId,
            onToggleFollow = { socialVm.toggleFollow(it) },
            onOpenProfile = { onSelectProfile?.invoke(it) },
            onDismiss = { showFollowingSheet = false }
        )
    }

    if (showNewHighlight) {
        CreateHighlightDialog(
            defaultCoverUrl = profile.avatarUrl,
            onCreate = { title, cover ->
                scope.launch {
                    socialVm.extras.createHighlight(title, cover, listOfNotNull(userPosts.firstOrNull()?.mediaUrl), listOfNotNull(userPosts.firstOrNull()?.caption))
                        .onSuccess { socialVm.showToast("Highlight \"$title\" created") }
                }
            },
            onDismiss = { showNewHighlight = false }
        )
    }

    if (showReport) {
        ReportDialog(
            title = "Report @${profile.username}",
            onSubmit = { reason, details ->
                scope.launch {
                    socialVm.extras.submitReport("USER", profile.userId, reason, details)
                        .onSuccess { socialVm.showToast("Account report submitted") }
                }
            },
            onDismiss = { showReport = false }
        )
    }
}

@Composable
private fun StatBlock(label: String, count: Long, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable(onClick = onClick).padding(4.dp)) {
        Text(MediaUtils.formatCount(count), style = MaterialTheme.typography.titleLarge, color = TextPrimary)
        Text(label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
    }
}

@Composable
private fun MediaGridRow(items: List<Pair<String, Boolean>>, onClick: (() -> Unit)? = null) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { (url, hasMusic) ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(ElevatedGlass)
                    .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            ) {
                AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                if (hasMusic) {
                    Surface(shape = RoundedCornerShape(50), color = Color(0xAA06060B), modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                        Icon(Icons.Rounded.MusicNote, null, tint = NeonCyan, modifier = Modifier.padding(4.dp).size(12.dp))
                    }
                }
            }
        }
        repeat(3 - items.size) { Spacer(Modifier.weight(1f)) }
    }
}

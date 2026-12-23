package com.example.vybesmusic.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.data.model.MusicCurationConfig
import com.example.vybesmusic.model.LibraryFilter
import com.example.vybesmusic.model.MusicNavSection
import com.example.vybesmusic.model.MusicPlayerSnapshot
import com.example.vybesmusic.model.MusicTrack
import com.example.vybesmusic.model.RecommendationPrivacySettings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TextButton
import com.example.vybesmusic.theme.EqualizerBars
import com.example.vybesmusic.theme.GlassChip
import com.example.vybesmusic.theme.GlassElevation
import com.example.vybesmusic.theme.LiquidGlassContainer
import com.example.vybesmusic.theme.LocalLiquidGlass
import com.example.vybesmusic.theme.MusicBrandColors
import com.example.vybesmusic.theme.OfflineModeBanner
import com.example.vybesmusic.theme.TrackArtworkThumb
import com.example.vybesmusic.theme.VybesMusicTheme
import com.example.vybesmusic.theme.rememberNetworkConnected

/**
 * Self-contained root composable for the **VYBES Music** module, embedded inside VYBES's Music tab.
 * Uses local persistence only (DataStore + atomic JSON + AES-encrypted vault) with zero sign-in gate.
 */
@Composable
fun VybesMusicHost(
    outerBottomPadding: PaddingValues,
    applySystemBottomInsets: Boolean = true,
    adminCuration: MusicCurationConfig = MusicCurationConfig(),
    onPauseExternalAudio: () -> Unit,
    onBackToVybesHome: () -> Unit = {},
    viewModel: VYBESMusicViewModel = viewModel()
) {
    LaunchedEffect(adminCuration) {
        viewModel.applyAdminCuration(adminCuration)
    }

    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val artworkColors by viewModel.artworkColors.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val quickPicks by viewModel.quickPicks.collectAsStateWithLifecycle()
    val recSections by viewModel.recommendationSections.collectAsStateWithLifecycle()
    val generatedMixes by viewModel.generatedMixes.collectAsStateWithLifecycle()
    val tasteProfile by viewModel.tasteProfile.collectAsStateWithLifecycle()
    val recPrivacy by viewModel.recPrivacy.collectAsStateWithLifecycle()
    val smartSearchBundle by viewModel.smartSearchBundle.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val likedTracks by viewModel.likedTracks.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val downloadProgress by viewModel.downloadProgress.collectAsStateWithLifecycle()
    val totalDownloadBytes by viewModel.offlineTotalBytes.collectAsStateWithLifecycle()
    val selectedMood by viewModel.selectedMood.collectAsStateWithLifecycle()
    val homeLoading by viewModel.homeLoading.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val searchLoading by viewModel.searchLoading.collectAsStateWithLifecycle()
    val newVideos by viewModel.newVideos.collectAsStateWithLifecycle()
    val localTracks by viewModel.localTracks.collectAsStateWithLifecycle()
    val localSortOrder by viewModel.localSortOrder.collectAsStateWithLifecycle()
    val localFilterQuery by viewModel.localFilterQuery.collectAsStateWithLifecycle()
    val hasAudioPermission by viewModel.hasAudioPermission.collectAsStateWithLifecycle()
    val libraryFilter by viewModel.libraryFilter.collectAsStateWithLifecycle()
    val lyrics by viewModel.lyrics.collectAsStateWithLifecycle()
    val toastMsg by viewModel.toastMessage.collectAsStateWithLifecycle()
    val safExportTrack by viewModel.safExportTrack.collectAsStateWithLifecycle()

    val isOnline = rememberNetworkConnected()
    val snackbarHostState = remember { SnackbarHostState() }

    val likedIds = remember(likedTracks) { likedTracks.map { it.stableKey }.toSet() }
    val downloadedIds = remember(downloads) { downloads.map { it.track.downloadSafeId }.toSet() }

    var activeSection by remember { mutableStateOf(MusicNavSection.HOME) }
    var showNowPlaying by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showAudioEffects by remember { mutableStateOf(false) }
    var showSleepTimer by remember { mutableStateOf(false) }
    var showRecPrivacy by remember { mutableStateOf(false) }
    var playlistTargetTrack by remember { mutableStateOf<MusicTrack?>(null) }

    // Wire host pause hook so VYBES social player pauses cleanly when VYBES Music starts
    LaunchedEffect(Unit) {
        viewModel.playerController.onStartExternalPause = onPauseExternalAudio
    }

    // Automatic background handoff on ON_STOP when Video mode is playing
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                viewModel.playerController.onAppStopped()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Permission launcher for MediaStore local device audio
    val audioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> viewModel.onAudioPermissionResult(granted) }

    // SAF CreateDocument fallback launcher (Android 9 and below)
    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/mpeg")
    ) { uri ->
        val pending = safExportTrack
        if (uri != null && pending != null) {
            viewModel.finishSafExport(pending, uri)
        }
        viewModel.consumeSafExportTrack()
    }

    LaunchedEffect(safExportTrack) {
        val track = safExportTrack
        if (track != null) {
            val safeName = track.title.replace(Regex("[^a-zA-Z0-9 _-]"), "").trim().take(50).ifBlank { "VYBES_Track" }
            safLauncher.launch("$safeName.mp3")
        }
    }

    LaunchedEffect(toastMsg) {
        toastMsg?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeToast()
        }
    }

    BackHandler(enabled = showNowPlaying || activeSection != MusicNavSection.HOME) {
        when {
            showNowPlaying -> showNowPlaying = false
            activeSection != MusicNavSection.HOME -> activeSection = MusicNavSection.HOME
            else -> onBackToVybesHome()
        }
    }

    VybesMusicTheme(
        darkMode = prefs.darkMode,
        fontOption = prefs.fontOption,
        artworkColors = artworkColors
    ) {
        val glass = LocalLiquidGlass.current

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(glass.background)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            glass.accentPrimary.copy(alpha = if (glass.isDark) 0.24f else 0.14f),
                            glass.accentSecondary.copy(alpha = if (glass.isDark) 0.08f else 0.06f),
                            Color.Transparent
                        ),
                        radius = 1200f
                    )
                )
        ) {
            val useRail = maxWidth >= 700.dp
            val outerBottom = outerBottomPadding.calculateBottomPadding()
            val miniHeight = if (playerState.currentTrack != null) 70.dp else 0.dp
            val internalNavHeight = if (!useRail) 68.dp else 0.dp
            val contentBottomPadding = PaddingValues(bottom = outerBottom + miniHeight + internalNavHeight + 8.dp)

            val navInsetMod = if (applySystemBottomInsets) Modifier.navigationBarsPadding() else Modifier

            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .then(navInsetMod)
                            .padding(bottom = outerBottom + miniHeight + internalNavHeight + 12.dp)
                    )
                }
            ) { _ ->
                Row(modifier = Modifier.fillMaxSize()) {
                    if (useRail) {
                        MusicNavRail(
                            active = activeSection,
                            onSelect = { activeSection = it }
                        )
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            OfflineModeBanner(
                                visible = !isOnline,
                                onOpenDownloads = {
                                    viewModel.setLibraryFilter(LibraryFilter.DOWNLOADS)
                                    activeSection = MusicNavSection.LIBRARY
                                }
                            )

                            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                when (activeSection) {
                                    MusicNavSection.HOME -> VybesMusicHomeScreen(
                                        quickPicks = quickPicks,
                                        sections = recSections,
                                        generatedMixes = generatedMixes,
                                        tasteProfile = tasteProfile,
                                        adminCuration = adminCuration,
                                        recPrivacy = recPrivacy,
                                        playlists = playlists,
                                        likedIds = likedIds,
                                        downloadedIds = downloadedIds,
                                        downloadProgress = downloadProgress,
                                        selectedMood = selectedMood,
                                        isLoading = homeLoading,
                                        playerState = playerState,
                                        bottomPadding = contentBottomPadding,
                                        onSelectMood = { viewModel.selectMood(it) },
                                        onOpenSearch = { activeSection = MusicNavSection.SEARCH },
                                        onOpenLibraryPlaylists = {
                                            viewModel.setLibraryFilter(LibraryFilter.PLAYLISTS)
                                            activeSection = MusicNavSection.LIBRARY
                                        },
                                        onOpenPrivacyControls = { showRecPrivacy = true },
                                        onRefresh = { viewModel.loadHomeFeed(refresh = true) },
                                        onOpenSettings = { showSettings = true },
                                        onPlayTrack = { t, q -> viewModel.playTrack(t, q) },
                                        onToggleLike = { viewModel.toggleLike(it) },
                                        onToggleDislike = { viewModel.toggleDislikeTrack(it) },
                                        onToggleFollowArtist = { viewModel.toggleFollowArtist(it) },
                                        onSaveMixAsPlaylist = { mix ->
                                            viewModel.createPlaylist(mix.title, mix.subtitle, mix.tracks.firstOrNull()?.artworkUrl.orEmpty(), mix.tracks.firstOrNull())
                                        },
                                        onPlayNext = { viewModel.playNext(it) },
                                        onAddToQueue = { viewModel.addToQueue(it) },
                                        onStartRadio = { viewModel.startSongRadio(it) },
                                        onDownloadOrRemove = { viewModel.toggleDownload(it) },
                                        onSaveToDevice = { viewModel.saveToDeviceMusic(it) },
                                        onAddToPlaylist = { playlistTargetTrack = it }
                                    )

                                    MusicNavSection.SEARCH -> VybesMusicSearchScreen(
                                        query = searchQuery,
                                        results = searchResults,
                                        smartBundle = smartSearchBundle,
                                        localTracks = localTracks,
                                        newVideos = newVideos,
                                        likedIds = likedIds,
                                        downloadedIds = downloadedIds,
                                        downloadProgress = downloadProgress,
                                        isLoading = searchLoading,
                                        isOnline = isOnline,
                                        playerState = playerState,
                                        bottomPadding = contentBottomPadding,
                                        onQueryChange = { viewModel.updateSearchQuery(it) },
                                        onSubmitSearch = { viewModel.submitSearch(it) },
                                        onClearSearch = { viewModel.clearSearch() },
                                        onPlayTrack = { t, q -> viewModel.playTrack(t, q) },
                                        onPlayMix = { mix -> mix.tracks.firstOrNull()?.let { viewModel.playTrack(it, mix.tracks) } },
                                        onShuffleResults = {
                                            if (searchResults.isNotEmpty()) {
                                                val s = searchResults.shuffled()
                                                viewModel.playTrack(s.first(), s)
                                            }
                                        },
                                        onToggleLike = { viewModel.toggleLike(it) },
                                        onPlayNext = { viewModel.playNext(it) },
                                        onAddToQueue = { viewModel.addToQueue(it) },
                                        onStartRadio = { viewModel.startSongRadio(it) },
                                        onDownloadOrRemove = { viewModel.toggleDownload(it) },
                                        onSaveToDevice = { viewModel.saveToDeviceMusic(it) },
                                        onAddToPlaylist = { playlistTargetTrack = it }
                                    )

                                    MusicNavSection.LIBRARY -> VybesMusicLibraryScreen(
                                        activeFilter = libraryFilter,
                                        downloads = downloads,
                                        totalDownloadBytes = totalDownloadBytes,
                                        downloadProgress = downloadProgress,
                                        localTracks = localTracks,
                                        localSortOrder = localSortOrder,
                                        localFilterQuery = localFilterQuery,
                                        hasAudioPermission = hasAudioPermission,
                                        playlists = playlists,
                                        likedTracks = likedTracks,
                                        history = history,
                                        playerState = playerState,
                                        bottomPadding = contentBottomPadding,
                                        onSelectFilter = { viewModel.setLibraryFilter(it) },
                                        onRequestAudioPermission = {
                                            audioPermLauncher.launch(viewModel.localAudioRepo.requiredAudioPermission())
                                        },
                                        onRefreshLocal = { viewModel.refreshLocalAudio() },
                                        onChangeLocalSort = { viewModel.setLocalSortOrder(it) },
                                        onChangeLocalFilter = { viewModel.setLocalFilterQuery(it) },
                                        onClearDownloads = { viewModel.clearAllDownloads() },
                                        onClearHistory = { viewModel.resetHistory() },
                                        onCreatePlaylist = { t, d, c -> viewModel.createPlaylist(t, d, c) },
                                        onEditPlaylist = { id, t, d, c -> viewModel.updatePlaylistMeta(id, t, d, c) },
                                        onDeletePlaylist = { viewModel.deletePlaylist(it) },
                                        onUpdatePlaylistTracks = { id, list -> viewModel.updatePlaylistTracks(id, list) },
                                        onPlayTrack = { t, q -> viewModel.playTrack(t, q) },
                                        onToggleLike = { viewModel.toggleLike(it) },
                                        onPlayNext = { viewModel.playNext(it) },
                                        onAddToQueue = { viewModel.addToQueue(it) },
                                        onStartRadio = { viewModel.startSongRadio(it) },
                                        onDownloadOrRemove = { viewModel.toggleDownload(it) },
                                        onSaveToDevice = { viewModel.saveToDeviceMusic(it) },
                                        onAddToPlaylist = { playlistTargetTrack = it }
                                    )
                                }
                            }
                        }

                        // Hovering FloatingMiniPlayer + Floating Liquid Glass Capsule (Home / Search / Library)
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .then(navInsetMod)
                                .padding(bottom = outerBottom + 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            AnimatedVisibility(
                                visible = playerState.currentTrack != null,
                                enter = slideInVertically { it },
                                exit = slideOutVertically { it }
                            ) {
                                FloatingMiniPlayer(
                                    state = playerState,
                                    onExpand = { showNowPlaying = true },
                                    onTogglePlay = { viewModel.playerController.togglePlayPause() },
                                    onNext = { viewModel.playerController.skipNext() }
                                )
                            }
                            if (!useRail) {
                                FloatingMusicNavCapsule(
                                    active = activeSection,
                                    onSelect = { activeSection = it }
                                )
                            }
                        }
                    }
                }
            }

            // Full-screen Now Playing Overlay
            AnimatedVisibility(
                visible = showNowPlaying && playerState.currentTrack != null,
                enter = slideInVertically { it },
                exit = slideOutVertically { it }
            ) {
                val track = playerState.currentTrack
                NowPlayingOverlay(
                    state = playerState,
                    playerController = viewModel.playerController,
                    lyrics = lyrics,
                    isLiked = track != null && likedIds.contains(track.stableKey),
                    isDownloaded = track != null && downloadedIds.contains(track.downloadSafeId),
                    downloadProgress = track?.let { downloadProgress[it.downloadSafeId] },
                    onDismiss = { showNowPlaying = false },
                    onSwitchMode = { viewModel.switchNowPlayingMode(it) },
                    onToggleLike = { viewModel.toggleLike(it) },
                    onAddToPlaylist = { playlistTargetTrack = it },
                    onDownloadOrRemove = { viewModel.toggleDownload(it) },
                    onSaveToDevice = { viewModel.saveToDeviceMusic(it) },
                    onStartRadio = { viewModel.startSongRadio(it) },
                    onOpenEffects = { showAudioEffects = true },
                    onOpenSleepTimer = { showSleepTimer = true },
                    onRetryLyrics = { viewModel.fetchLyrics(it, force = true) },
                    onToggleAutoplayRadio = { viewModel.setAutoplayRadio(it) }
                )
            }

            if (showSettings) {
                SettingsAppearanceSheet(
                    preferences = prefs,
                    offlineTrackCount = downloads.size,
                    offlineTotalBytes = totalDownloadBytes,
                    onSetDarkMode = { viewModel.setDarkMode(it) },
                    onSetFontOption = { viewModel.setFontOption(it) },
                    onSetAutoplayRadio = { viewModel.setAutoplayRadio(it) },
                    onResetHistory = { viewModel.resetHistory() },
                    onDismiss = { showSettings = false }
                )
            }

            if (showAudioEffects) {
                AudioEffectsDialog(
                    currentPreset = playerState.eqPreset,
                    bassBoostStrength = playerState.bassBoostStrength,
                    playbackSpeed = playerState.playbackSpeed,
                    onSelectPreset = { viewModel.setEqPreset(it) },
                    onChangeBassBoost = { viewModel.setBassBoost(it) },
                    onChangeSpeed = { viewModel.setPlaybackSpeed(it) },
                    onDismiss = { showAudioEffects = false }
                )
            }

            if (showSleepTimer) {
                SleepTimerDialog(
                    currentOption = playerState.sleepTimerOption,
                    remainingMs = playerState.sleepTimerRemainingMs,
                    onSelect = { viewModel.setSleepTimer(it) },
                    onDismiss = { showSleepTimer = false }
                )
            }

            if (showRecPrivacy) {
                RecommendationPrivacyDialog(
                    privacy = recPrivacy,
                    availableGenres = adminCuration.featuredGenres,
                    onTogglePersonalization = { viewModel.setPersonalizationEnabled(it) },
                    onToggleHistory = { viewModel.setCollectListeningHistory(it) },
                    onToggleGenre = { viewModel.togglePreferredGenre(it) },
                    onResetAll = {
                        viewModel.resetRecommendations()
                        showRecPrivacy = false
                    },
                    onDismiss = { showRecPrivacy = false }
                )
            }

            playlistTargetTrack?.let { target ->
                AddToLocalPlaylistDialog(
                    track = target,
                    playlists = playlists,
                    onAddToExisting = { pl -> viewModel.addTrackToPlaylist(pl.id, target) },
                    onCreateAndAdd = { title -> viewModel.createPlaylist(title, "", initialTrack = target) },
                    onDismiss = { playlistTargetTrack = null }
                )
            }
        }
    }
}

@Composable
private fun RecommendationPrivacyDialog(
    privacy: RecommendationPrivacySettings,
    availableGenres: List<String>,
    onTogglePersonalization: (Boolean) -> Unit,
    onToggleHistory: (Boolean) -> Unit,
    onToggleGenre: (String) -> Unit,
    onResetAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val glass = LocalLiquidGlass.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = glass.elevatedSurface,
        title = { Text("Music Taste & Privacy", color = glass.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Personalized recommendations", style = MaterialTheme.typography.titleSmall, color = glass.textPrimary)
                        Text("Use moods, likes & signals", style = MaterialTheme.typography.bodySmall, color = glass.textSecondary)
                    }
                    Switch(
                        checked = privacy.personalizationEnabled,
                        onCheckedChange = onTogglePersonalization,
                        colors = SwitchDefaults.colors(checkedTrackColor = glass.accentPrimary)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Collect listening history", style = MaterialTheme.typography.titleSmall, color = glass.textPrimary)
                        Text("Stored privately on device", style = MaterialTheme.typography.bodySmall, color = glass.textSecondary)
                    }
                    Switch(
                        checked = privacy.collectListeningHistory,
                        onCheckedChange = onToggleHistory,
                        colors = SwitchDefaults.colors(checkedTrackColor = glass.accentPrimary)
                    )
                }
                Text("Preferred Genres", style = MaterialTheme.typography.labelLarge, color = glass.textPrimary)
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(availableGenres.size) { i ->
                        val g = availableGenres[i]
                        GlassChip(
                            label = g,
                            selected = privacy.preferredGenres.any { it.equals(g, ignoreCase = true) },
                            onClick = { onToggleGenre(g) }
                        )
                    }
                }
                Text(
                    "Hidden tracks: ${privacy.dislikedTrackKeys.size} • Followed artists: ${privacy.followedArtists.size}",
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.textTertiary
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done", color = glass.accentPrimary) }
        },
        dismissButton = {
            TextButton(onClick = onResetAll) { Text("Reset Taste", color = Color(0xFFFB7185)) }
        }
    )
}

@Composable
private fun FloatingMiniPlayer(
    state: MusicPlayerSnapshot,
    onExpand: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit
) {
    val track = state.currentTrack ?: return
    val glass = LocalLiquidGlass.current
    val progress = if (state.durationMs > 0L) (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    LiquidGlassContainer(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clickable { onExpand() }
            .testTag("music_mini_player"),
        shape = RoundedCornerShape(18.dp),
        elevation = GlassElevation.HIGH,
        shadowElevation = 12.dp,
        tintColor = glass.accentPrimary
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 4.dp, top = 7.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TrackArtworkThumb(track.artworkUrl, track.title, size = 46.dp, cornerRadius = 11.dp)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(track.title, style = MaterialTheme.typography.titleSmall, color = glass.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, style = MaterialTheme.typography.bodySmall, color = glass.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                EqualizerBars(isPlaying = state.isPlaying, modifier = Modifier.padding(horizontal = 6.dp), height = 14.dp)
                IconButton(onClick = onTogglePlay, modifier = Modifier.testTag("music_mini_play_pause")) {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        stringResource(R.string.vybes_music_cd_play_pause),
                        tint = glass.textPrimary
                    )
                }
                IconButton(onClick = onNext, modifier = Modifier.testTag("music_mini_next")) {
                    Icon(Icons.Rounded.SkipNext, stringResource(R.string.vybes_music_cd_next), tint = glass.textPrimary)
                }
            }
            LinearProgressIndicator(
                progress = { progress },
                color = MusicBrandColors.RedPlay,
                trackColor = glass.glassMid,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
            )
        }
    }
}

@Composable
private fun FloatingMusicNavCapsule(
    active: MusicNavSection,
    onSelect: (MusicNavSection) -> Unit
) {
    val glass = LocalLiquidGlass.current
    LiquidGlassContainer(
        modifier = Modifier
            .padding(horizontal = 28.dp, vertical = 6.dp),
        shape = CircleShape,
        elevation = GlassElevation.HIGH,
        shadowElevation = 10.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MusicNavSection.entries.forEach { section ->
                val selected = active == section
                val icon = when (section) {
                    MusicNavSection.HOME -> if (selected) Icons.Rounded.Home else Icons.Outlined.Home
                    MusicNavSection.SEARCH -> Icons.Outlined.Search
                    MusicNavSection.LIBRARY -> if (selected) Icons.Rounded.LibraryMusic else Icons.Outlined.LibraryMusic
                }
                val label = when (section) {
                    MusicNavSection.HOME -> stringResource(R.string.vybes_music_nav_home)
                    MusicNavSection.SEARCH -> stringResource(R.string.vybes_music_nav_search)
                    MusicNavSection.LIBRARY -> stringResource(R.string.vybes_music_nav_library)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (selected) glass.activePillBg else Color.Transparent)
                        .clickable { onSelect(section) }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag("music_nav_${section.name.lowercase()}")
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = if (selected) glass.activePillText else glass.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (selected) glass.activePillText else glass.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun MusicNavRail(
    active: MusicNavSection,
    onSelect: (MusicNavSection) -> Unit
) {
    val glass = LocalLiquidGlass.current
    Column(
        modifier = Modifier
            .width(78.dp)
            .fillMaxHeight()
            .background(glass.navBackdrop)
            .padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MusicNavSection.entries.forEach { section ->
            val selected = active == section
            val icon = when (section) {
                MusicNavSection.HOME -> if (selected) Icons.Rounded.Home else Icons.Outlined.Home
                MusicNavSection.SEARCH -> Icons.Outlined.Search
                MusicNavSection.LIBRARY -> if (selected) Icons.Rounded.LibraryMusic else Icons.Outlined.LibraryMusic
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (selected) glass.activePillBg else Color.Transparent)
                    .clickable { onSelect(section) }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("music_rail_${section.name.lowercase()}")
            ) {
                Icon(icon, section.labelResName, tint = if (selected) glass.activePillText else glass.textSecondary, modifier = Modifier.size(22.dp))
                Spacer(Modifier.height(2.dp))
                Text(section.labelResName, style = MaterialTheme.typography.labelSmall, color = if (selected) glass.activePillText else glass.textSecondary)
            }
        }
    }
}

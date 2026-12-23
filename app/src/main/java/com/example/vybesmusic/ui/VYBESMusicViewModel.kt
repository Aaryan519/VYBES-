package com.example.vybesmusic.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.MusicCurationConfig
import com.example.vybesmusic.data.LocalAudioRepository
import com.example.vybesmusic.data.LrclibClient
import com.example.vybesmusic.data.MusicPreferencesStore
import com.example.vybesmusic.data.MusicRecommendationEngine
import com.example.vybesmusic.data.MusicRecommendationStore
import com.example.vybesmusic.model.DownloadProgress
import com.example.vybesmusic.model.EqPreset
import com.example.vybesmusic.model.GeneratedMix
import com.example.vybesmusic.model.LibraryFilter
import com.example.vybesmusic.model.ListeningSignal
import com.example.vybesmusic.model.LocalPlaylist
import com.example.vybesmusic.model.LocalSortOrder
import com.example.vybesmusic.model.LyricsResult
import com.example.vybesmusic.model.MusicFontOption
import com.example.vybesmusic.model.MusicMood
import com.example.vybesmusic.model.MusicPlayerSnapshot
import com.example.vybesmusic.model.MusicPreferences
import com.example.vybesmusic.model.MusicTrack
import com.example.vybesmusic.model.NowPlayingTab
import com.example.vybesmusic.model.OfflineTrackRecord
import com.example.vybesmusic.model.RecommendationPrivacySettings
import com.example.vybesmusic.model.RecommendationSection
import com.example.vybesmusic.model.SleepTimerOption
import com.example.vybesmusic.model.SmartSearchBundle
import com.example.vybesmusic.model.TasteProfile
import com.example.vybesmusic.playback.YouTubePlayerController
import com.example.vybesmusic.theme.DynamicArtworkColors
import com.example.vybesmusic.theme.DynamicPaletteExtractor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class VYBESMusicViewModel(application: Application) : AndroidViewModel(application) {

    val prefsStore = MusicPreferencesStore(application)
    val recStore = MusicRecommendationStore(application)
    val localAudioRepo = LocalAudioRepository(application)
    val lrclibClient = LrclibClient()
    val playerController = YouTubePlayerController.getInstance(application)
    val ytRepo = playerController.youTubeRepository
    val offlineRepo = playerController.offlineRepository

    val preferences: StateFlow<MusicPreferences> = prefsStore.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), MusicPreferences())

    val likedTracks: StateFlow<List<MusicTrack>> = prefsStore.likedTracks
    val playlists: StateFlow<List<LocalPlaylist>> = prefsStore.playlists
    val history: StateFlow<List<MusicTrack>> = prefsStore.history
    val signals: StateFlow<Map<String, ListeningSignal>> = recStore.signals
    val recPrivacy: StateFlow<RecommendationPrivacySettings> = recStore.privacy
    val downloads: StateFlow<List<OfflineTrackRecord>> = offlineRepo.downloads
    val downloadProgress: StateFlow<Map<String, DownloadProgress>> = offlineRepo.activeProgress
    val offlineTotalBytes: StateFlow<Long> = offlineRepo.totalBytes
    val playerState: StateFlow<MusicPlayerSnapshot> = playerController.state

    private val _adminCuration = MutableStateFlow(MusicCurationConfig())
    val adminCuration: StateFlow<MusicCurationConfig> = _adminCuration.asStateFlow()

    private val _selectedMood = MutableStateFlow<MusicMood?>(null)
    val selectedMood: StateFlow<MusicMood?> = _selectedMood.asStateFlow()

    private val _quickPicks = MutableStateFlow<List<MusicTrack>>(emptyList())
    val quickPicks: StateFlow<List<MusicTrack>> = _quickPicks.asStateFlow()

    private val _madeForYou = MutableStateFlow<List<MusicTrack>>(emptyList())
    val madeForYou: StateFlow<List<MusicTrack>> = _madeForYou.asStateFlow()

    private val _discoveryPool = MutableStateFlow<List<MusicTrack>>(emptyList())
    val discoveryPool: StateFlow<List<MusicTrack>> = _discoveryPool.asStateFlow()

    private val _homeLoading = MutableStateFlow(true)
    val homeLoading: StateFlow<Boolean> = _homeLoading.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchResults = MutableStateFlow<List<MusicTrack>>(emptyList())
    val searchResults: StateFlow<List<MusicTrack>> = _searchResults.asStateFlow()

    private val _searchLoading = MutableStateFlow(false)
    val searchLoading: StateFlow<Boolean> = _searchLoading.asStateFlow()

    private val _newVideos = MutableStateFlow<List<MusicTrack>>(emptyList())
    val newVideos: StateFlow<List<MusicTrack>> = _newVideos.asStateFlow()

    private val _localTracks = MutableStateFlow<List<MusicTrack>>(emptyList())
    val localTracks: StateFlow<List<MusicTrack>> = _localTracks.asStateFlow()

    private val _localSortOrder = MutableStateFlow(LocalSortOrder.RECENTLY_ADDED)
    val localSortOrder: StateFlow<LocalSortOrder> = _localSortOrder.asStateFlow()

    private val _localFilterQuery = MutableStateFlow("")
    val localFilterQuery: StateFlow<String> = _localFilterQuery.asStateFlow()

    private val _hasAudioPermission = MutableStateFlow(localAudioRepo.hasAudioPermission())
    val hasAudioPermission: StateFlow<Boolean> = _hasAudioPermission.asStateFlow()

    private val _libraryFilter = MutableStateFlow(LibraryFilter.PLAYLISTS)
    val libraryFilter: StateFlow<LibraryFilter> = _libraryFilter.asStateFlow()

    private val _artworkColors = MutableStateFlow(DynamicArtworkColors())
    val artworkColors: StateFlow<DynamicArtworkColors> = _artworkColors.asStateFlow()

    private val _lyrics = MutableStateFlow<LyricsResult?>(null)
    val lyrics: StateFlow<LyricsResult?> = _lyrics.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _safExportTrack = MutableStateFlow<MusicTrack?>(null)
    val safExportTrack: StateFlow<MusicTrack?> = _safExportTrack.asStateFlow()

    // Reactive Spotify-style derived streams
    val tasteProfile: StateFlow<TasteProfile> = combine(
        history, likedTracks, signals, recPrivacy, _selectedMood
    ) { hist, likes, sigs, priv, mood ->
        MusicRecommendationEngine.buildTasteProfile(hist, likes, sigs, priv, mood)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000L),
        MusicRecommendationEngine.buildTasteProfile(emptyList(), emptyList(), emptyMap(), RecommendationPrivacySettings(), null)
    )

    val recommendationSections: StateFlow<List<RecommendationSection>> = combine(
        _discoveryPool, history, likedTracks, signals, recPrivacy, _selectedMood, _adminCuration
    ) { arr ->
        @Suppress("UNCHECKED_CAST")
        val pool = arr[0] as List<MusicTrack>
        @Suppress("UNCHECKED_CAST")
        val hist = arr[1] as List<MusicTrack>
        @Suppress("UNCHECKED_CAST")
        val likes = arr[2] as List<MusicTrack>
        @Suppress("UNCHECKED_CAST")
        val sigs = arr[3] as Map<String, ListeningSignal>
        val priv = arr[4] as RecommendationPrivacySettings
        val mood = arr[5] as MusicMood?
        val curation = arr[6] as MusicCurationConfig
        MusicRecommendationEngine.buildHomeSections(
            pool = pool,
            history = hist,
            likes = likes,
            signals = sigs,
            privacy = priv,
            selectedMood = mood,
            enabledSectionTitles = curation.enabledSections.toSet()
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val generatedMixes: StateFlow<List<GeneratedMix>> = combine(
        _discoveryPool, history, likedTracks, signals, recPrivacy, _selectedMood
    ) { arr ->
        @Suppress("UNCHECKED_CAST")
        val pool = arr[0] as List<MusicTrack>
        @Suppress("UNCHECKED_CAST")
        val hist = arr[1] as List<MusicTrack>
        @Suppress("UNCHECKED_CAST")
        val likes = arr[2] as List<MusicTrack>
        @Suppress("UNCHECKED_CAST")
        val sigs = arr[3] as Map<String, ListeningSignal>
        val priv = arr[4] as RecommendationPrivacySettings
        val mood = arr[5] as MusicMood?
        MusicRecommendationEngine.buildPersonalizedMixes(pool, hist, likes, sigs, priv, mood)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val smartSearchBundle: StateFlow<SmartSearchBundle> = combine(
        _searchQuery, _searchResults, _discoveryPool, recPrivacy
    ) { query, results, pool, priv ->
        if (query.isBlank()) SmartSearchBundle(query = "")
        else MusicRecommendationEngine.buildSmartSearchBundle(query, results, pool, priv)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), SmartSearchBundle(""))

    private var lastStartedTrack: MusicTrack? = null
    private var lastStartedAtMs: Long = 0L

    init {
        playerController.onTrackStarted = { track ->
            val prev = lastStartedTrack
            val elapsed = System.currentTimeMillis() - lastStartedAtMs
            if (prev != null && prev.stableKey != track.stableKey) {
                viewModelScope.launch {
                    if (elapsed in 3_000L..25_000L) recStore.recordSkip(prev)
                    else if (prev.durationMs > 30_000L && elapsed >= (prev.durationMs * 0.7)) recStore.recordCompletion(prev)
                }
            }
            lastStartedTrack = track
            lastStartedAtMs = System.currentTimeMillis()
            viewModelScope.launch {
                if (recPrivacy.value.collectListeningHistory) {
                    prefsStore.recordHistory(track)
                }
                recStore.recordPlay(track, _selectedMood.value?.label.orEmpty())
            }
            updateDynamicPalette(track.artworkUrl)
            fetchLyrics(track, force = false)
        }

        viewModelScope.launch {
            prefsStore.loadAll()
            recStore.loadAll()
            offlineRepo.initialize()
            loadHomeFeed(refresh = false)
            loadNewVideos(refresh = false)
            if (localAudioRepo.hasAudioPermission()) {
                refreshLocalAudio()
            }
        }

        viewModelScope.launch {
            preferences.collect { prefs ->
                playerController.hydrateAudioPreferences(
                    autoplayRadio = prefs.autoplayRadio,
                    eqPreset = prefs.eqPreset,
                    bassBoostStrength = prefs.bassBoostStrength,
                    playbackSpeed = prefs.playbackSpeed
                )
            }
        }
    }

    fun applyAdminCuration(config: MusicCurationConfig) {
        _adminCuration.value = config
    }

    fun consumeToast() { _toastMessage.value = null }
    fun postToast(msg: String) { _toastMessage.value = msg }
    fun consumeSafExportTrack() { _safExportTrack.value = null }
    fun setLibraryFilter(filter: LibraryFilter) { _libraryFilter.value = filter }

    fun loadHomeFeed(refresh: Boolean) {
        viewModelScope.launch {
            _homeLoading.value = true
            val mood = _selectedMood.value
            val qp = if (mood != null) {
                ytRepo.searchMusic(mood.query, bypassCache = refresh).take(20)
            } else {
                ytRepo.loadQuickPicks(history.value, likedTracks.value, refresh)
            }
            val mfy = ytRepo.loadMadeForYou(history.value, likedTracks.value, refresh)
            val artistSeed = _adminCuration.value.featuredArtists.firstOrNull()
                ?: recPrivacy.value.followedArtists.firstOrNull()
                ?: "global viral pop hits"
            val extra = if (refresh || _discoveryPool.value.size < 18) {
                ytRepo.searchMusic("$artistSeed top songs", bypassCache = refresh).take(12)
            } else emptyList()

            val mergedPool = (qp + mfy + extra + _discoveryPool.value)
                .distinctBy { it.stableKey }
                .take(80)

            _quickPicks.value = qp
            _madeForYou.value = mfy
            _discoveryPool.value = mergedPool
            _homeLoading.value = false
        }
    }

    fun selectMood(mood: MusicMood) {
        _selectedMood.value = if (_selectedMood.value == mood) null else mood
        loadHomeFeed(refresh = false)
    }

    fun loadNewVideos(refresh: Boolean) {
        viewModelScope.launch {
            _newVideos.value = ytRepo.loadNewMusicVideos(refresh)
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
        if (query.isBlank()) _searchResults.value = emptyList()
    }

    fun submitSearch(query: String = _searchQuery.value, bypassCache: Boolean = false) {
        val trimmed = query.trim()
        _searchQuery.value = trimmed
        if (trimmed.isEmpty()) {
            _searchResults.value = emptyList()
            return
        }
        viewModelScope.launch {
            _searchLoading.value = true
            recStore.recordSearchQuery(trimmed)
            val res = ytRepo.searchMusic(trimmed, bypassCache = bypassCache)
            _searchResults.value = res
            if (res.isNotEmpty()) {
                _discoveryPool.value = (res + _discoveryPool.value).distinctBy { it.stableKey }.take(90)
            }
            _searchLoading.value = false
        }
    }

    fun clearSearch() {
        _searchQuery.value = ""
        _searchResults.value = emptyList()
    }

    // --- Recommendation User Controls ---
    fun toggleDislikeTrack(track: MusicTrack) {
        viewModelScope.launch {
            val disliked = recStore.toggleDislikeTrack(track.stableKey)
            postToast(if (disliked) "Hidden \"${track.title}\" from recommendations" else "Restored \"${track.title}\"")
        }
    }

    fun toggleFollowArtist(artist: String) {
        viewModelScope.launch {
            val followed = recStore.toggleFollowArtist(artist)
            postToast(if (followed) "Following $artist" else "Unfollowed $artist")
        }
    }

    fun togglePreferredGenre(genre: String) {
        viewModelScope.launch { recStore.togglePreferredGenre(genre) }
    }

    fun removeFromRecommendationHistory(track: MusicTrack) {
        viewModelScope.launch {
            recStore.excludeTrackFromHistory(track.stableKey)
            postToast("Removed from recommendation taste")
        }
    }

    fun setPersonalizationEnabled(enabled: Boolean) {
        viewModelScope.launch {
            recStore.setPersonalizationEnabled(enabled)
            postToast(if (enabled) "Personalized recommendations on" else "Personalized recommendations paused")
        }
    }

    fun setCollectListeningHistory(enabled: Boolean) {
        viewModelScope.launch {
            recStore.setCollectListeningHistory(enabled)
            postToast(if (enabled) "Listening history collection on" else "Listening history collection paused")
        }
    }

    fun resetRecommendations() {
        viewModelScope.launch {
            recStore.resetRecommendations()
            prefsStore.clearHistory()
            postToast("Recommendations & listening signals reset")
            loadHomeFeed(refresh = true)
        }
    }

    fun onAudioPermissionResult(granted: Boolean) {
        _hasAudioPermission.value = granted
        if (granted) refreshLocalAudio()
    }

    fun refreshLocalAudio() {
        val hasPerm = localAudioRepo.hasAudioPermission()
        _hasAudioPermission.value = hasPerm
        if (!hasPerm) return
        viewModelScope.launch {
            _localTracks.value = localAudioRepo.scanDeviceAudio(_localSortOrder.value, _localFilterQuery.value)
        }
    }

    fun setLocalSortOrder(order: LocalSortOrder) { _localSortOrder.value = order; refreshLocalAudio() }
    fun setLocalFilterQuery(query: String) { _localFilterQuery.value = query; refreshLocalAudio() }

    fun playTrack(track: MusicTrack, queue: List<MusicTrack> = listOf(track)) {
        playerController.playTrack(track, queue)
    }

    fun playNext(track: MusicTrack) { playerController.playNext(track); postToast("Playing next: ${track.title}") }
    fun addToQueue(track: MusicTrack) { playerController.addToQueue(track); postToast("Added to queue: ${track.title}") }

    fun startSongRadio(seed: MusicTrack) {
        postToast("Starting radio from ${seed.title}")
        playerController.playTrack(seed, listOf(seed))
        viewModelScope.launch {
            val radio = ytRepo.loadRadioTracks(seed, setOf(seed.stableKey))
            radio.forEach { playerController.addToQueue(it) }
        }
    }

    fun toggleLike(track: MusicTrack) {
        viewModelScope.launch {
            val liked = prefsStore.toggleLike(track)
            postToast(if (liked) "Saved to Liked music" else "Removed from Liked music")
        }
    }

    fun isLiked(track: MusicTrack): Boolean = likedTracks.value.any { it.stableKey == track.stableKey }

    fun toggleDownload(track: MusicTrack) {
        if (offlineRepo.isDownloaded(track)) {
            viewModelScope.launch {
                offlineRepo.removeDownload(track.offlineEncryptedId ?: track.downloadSafeId)
                postToast("Removed offline download")
            }
            return
        }
        viewModelScope.launch {
            postToast("Downloading \"${track.title}\"…")
            val resolved = ytRepo.resolveFullAudioStream(track)
            if (resolved == null) {
                postToast("No downloadable full-length stream found")
                return@launch
            }
            offlineRepo.downloadTrack(track, resolved.url)
                .onSuccess { postToast("Saved \"${track.title}\" to offline vault") }
                .onFailure { postToast(it.localizedMessage ?: "Download failed") }
        }
    }

    fun clearAllDownloads() {
        viewModelScope.launch { offlineRepo.clearAllDownloads(); postToast("Cleared offline vault") }
    }

    fun saveToDeviceMusic(track: MusicTrack) {
        viewModelScope.launch {
            val streamFallback = if (offlineRepo.isDownloaded(track) || !track.localContentUri.isNullOrBlank()) null
            else ytRepo.resolveFullAudioStream(track)?.url
            offlineRepo.exportToDeviceMusic(track, streamFallback)
                .onSuccess { postToast(it) }
                .onFailure { err ->
                    if (err.message == "SAF_REQUIRED") _safExportTrack.value = track
                    else postToast(err.localizedMessage ?: "Export failed")
                }
        }
    }

    fun finishSafExport(track: MusicTrack, targetUri: Uri) {
        viewModelScope.launch {
            val streamFallback = if (offlineRepo.isDownloaded(track) || !track.localContentUri.isNullOrBlank()) null
            else ytRepo.resolveFullAudioStream(track)?.url
            offlineRepo.writeTrackToSafUri(track, targetUri, streamFallback)
                .onSuccess { postToast(it) }
                .onFailure { postToast(it.localizedMessage ?: "Export failed") }
        }
    }

    fun createPlaylist(title: String, description: String, coverUri: String = "", initialTrack: MusicTrack? = null) {
        if (title.isBlank()) return
        viewModelScope.launch {
            prefsStore.createPlaylist(title, description, coverUri, initialTrack)
            postToast("Created playlist \"$title\"")
        }
    }

    fun updatePlaylistMeta(playlistId: String, title: String, description: String, coverUri: String?) {
        viewModelScope.launch { prefsStore.updatePlaylistMeta(playlistId, title, description, coverUri); postToast("Playlist updated") }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch { prefsStore.deletePlaylist(playlistId); postToast("Playlist deleted") }
    }

    fun addTrackToPlaylist(playlistId: String, track: MusicTrack) {
        viewModelScope.launch {
            val added = prefsStore.addTrackToPlaylist(playlistId, track)
            postToast(if (added) "Added to playlist" else "Already in playlist")
        }
    }

    fun updatePlaylistTracks(playlistId: String, tracks: List<MusicTrack>) {
        viewModelScope.launch { prefsStore.updatePlaylistTracks(playlistId, tracks) }
    }

    fun setDarkMode(dark: Boolean) { viewModelScope.launch { prefsStore.setDarkMode(dark) } }
    fun setFontOption(option: MusicFontOption) { viewModelScope.launch { prefsStore.setFontOption(option) } }
    fun setAutoplayRadio(enabled: Boolean) { viewModelScope.launch { prefsStore.setAutoplayRadio(enabled) } }

    fun resetHistory() {
        viewModelScope.launch {
            prefsStore.clearHistory()
            postToast("Local history cleared")
            loadHomeFeed(refresh = true)
        }
    }

    fun fetchLyrics(track: MusicTrack, force: Boolean) {
        viewModelScope.launch {
            _lyrics.value = LyricsResult(trackId = track.stableKey, isLoading = true)
            _lyrics.value = lrclibClient.fetchLyrics(track, forceRefresh = force)
        }
    }

    fun setEqPreset(preset: EqPreset) {
        playerController.setEqPreset(preset)
        viewModelScope.launch { prefsStore.setEqPreset(preset) }
    }

    fun setBassBoost(strength: Int) {
        playerController.setBassBoost(strength)
        viewModelScope.launch { prefsStore.setBassBoost(strength) }
    }

    fun setPlaybackSpeed(speed: Float) {
        playerController.setPlaybackSpeed(speed)
        viewModelScope.launch { prefsStore.setPlaybackSpeed(speed) }
    }

    fun setSleepTimer(option: SleepTimerOption) = playerController.setSleepTimer(option)
    fun switchNowPlayingMode(mode: NowPlayingTab) = playerController.switchMode(mode)

    private fun updateDynamicPalette(artworkUrl: String) {
        viewModelScope.launch {
            _artworkColors.value = DynamicPaletteExtractor.extractFromUrl(getApplication(), artworkUrl)
        }
    }
}

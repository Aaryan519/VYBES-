package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.ArtistSummary
import com.example.data.model.VybesTrack
import com.example.music.AudiusMusicProvider
import com.example.music.LocalAudioScanner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MusicDiscoveryState(
    val selectedGenre: String = "All",
    val trending: List<VybesTrack> = emptyList(),
    val newReleases: List<VybesTrack> = emptyList(),
    val recommended: List<VybesTrack> = emptyList(),
    val popularArtists: List<ArtistSummary> = emptyList(),
    val searchQuery: String = "",
    val searchResults: List<VybesTrack> = emptyList(),
    val searchLoading: Boolean = false,
    val selectedArtist: ArtistSummary? = null,
    val artistTracks: List<VybesTrack> = emptyList(),
    val localTracks: List<VybesTrack> = emptyList(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null
)

class MusicDiscoveryViewModel : ViewModel() {

    private val provider = AudiusMusicProvider()

    private val _state = MutableStateFlow(MusicDiscoveryState())
    val state: StateFlow<MusicDiscoveryState> = _state.asStateFlow()

    val moodGenres = listOf(
        "All", "Electronic", "Hip-Hop/Rap", "Lo-Fi", "Pop", "R&B/Soul",
        "Ambient", "Trap", "Rock", "Indie", "House"
    )

    init {
        refreshAll()
    }

    fun refreshAll() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            val genre = _state.value.selectedGenre
            val trendingResult = provider.getTrending(genre = genre, limit = 25)
            val newResult = provider.getNewReleases(limit = 20)
            val recResult = provider.getRecommended(limit = 18)
            val artistsResult = provider.searchArtists("electronic")

            val trending = trendingResult.getOrDefault(emptyList())
            val newReleases = newResult.getOrDefault(emptyList())
            val rec = recResult.getOrDefault(emptyList())
            val artists = artistsResult.getOrDefault(emptyList())

            val anySuccess = trending.isNotEmpty() || newReleases.isNotEmpty() || rec.isNotEmpty()
            _state.update {
                it.copy(
                    trending = trending,
                    newReleases = newReleases,
                    recommended = rec,
                    popularArtists = artists,
                    isLoading = false,
                    errorMessage = if (!anySuccess) {
                        trendingResult.exceptionOrNull()?.localizedMessage
                            ?: "Unable to reach Audius full-track stream network. Check internet connection."
                    } else null
                )
            }
        }
    }

    fun selectGenre(genre: String) {
        if (genre == _state.value.selectedGenre) return
        _state.update { it.copy(selectedGenre = genre, isLoading = true, errorMessage = null) }
        viewModelScope.launch {
            provider.getTrending(genre = genre, limit = 25)
                .onSuccess { list ->
                    _state.update { it.copy(trending = list, isLoading = false) }
                }
                .onFailure { err ->
                    _state.update { it.copy(isLoading = false, errorMessage = err.localizedMessage) }
                }
        }
    }

    fun updateSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
        if (query.isBlank()) {
            _state.update { it.copy(searchResults = emptyList(), searchLoading = false) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(searchLoading = true) }
            provider.searchTracks(query.trim(), limit = 25)
                .onSuccess { tracks ->
                    _state.update { it.copy(searchResults = tracks, searchLoading = false) }
                }
                .onFailure {
                    _state.update { it.copy(searchLoading = false) }
                }
        }
    }

    fun openArtist(artist: ArtistSummary) {
        _state.update { it.copy(selectedArtist = artist, artistTracks = emptyList()) }
        viewModelScope.launch {
            provider.getArtistTracks(artist.id, limit = 20)
                .onSuccess { list ->
                    _state.update { it.copy(artistTracks = list) }
                }
        }
    }

    fun closeArtist() {
        _state.update { it.copy(selectedArtist = null, artistTracks = emptyList()) }
    }

    fun scanMediaStoreAudio(context: Context) {
        viewModelScope.launch {
            val found = LocalAudioScanner.scanDeviceAudio(context)
            _state.update { current ->
                current.copy(localTracks = (found + current.localTracks).distinctBy { it.trackId })
            }
        }
    }

    fun addLocalAudioUris(context: Context, uris: List<Uri>, onAdded: (List<VybesTrack>) -> Unit = {}) {
        viewModelScope.launch {
            val extracted = uris.mapNotNull { LocalAudioScanner.trackFromUri(context, it) }
            if (extracted.isNotEmpty()) {
                _state.update { current ->
                    current.copy(localTracks = (extracted + current.localTracks).distinctBy { it.trackId })
                }
                onAdded(extracted)
            }
        }
    }
}

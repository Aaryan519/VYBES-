package com.example.data.model

import androidx.compose.ui.graphics.Color

data class VybesTrack(
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val genre: String = "",
    val mood: String = "",
    val artworkUrl: String = "",
    val streamUrl: String,
    val remoteStreamUrl: String = streamUrl,
    val durationMs: Long = 0L,
    val playCount: Long = 0L,
    val artistId: String = "",
    val provider: String = "AUDIUS", // AUDIUS, LOCAL, OFFLINE
    val downloadable: Boolean = false,
    val fullTrackAvailable: Boolean = true,
    val localUri: String = ""
) {
    fun toFirestoreMap(): Map<String, Any?> = mapOf(
        "trackId" to trackId,
        "title" to title.take(220),
        "artist" to artist.take(160),
        "album" to album.take(200),
        "genre" to genre.take(80),
        "artworkUrl" to artworkUrl.take(2000),
        "streamUrl" to (remoteStreamUrl.ifBlank { streamUrl }).take(2500),
        "durationMs" to durationMs.coerceIn(0L, 14400000L),
        "provider" to provider.take(40),
        "localUri" to localUri.take(2500),
        "downloadable" to downloadable,
        "fullTrackAvailable" to fullTrackAvailable
    )

    fun toPlaylistEntryMap(): Map<String, Any> = mapOf(
        "trackId" to trackId,
        "title" to title.take(220),
        "artist" to artist.take(160),
        "genre" to genre.take(80),
        "artworkUrl" to artworkUrl.take(2000),
        "streamUrl" to (remoteStreamUrl.ifBlank { streamUrl }).take(2500),
        "durationMs" to durationMs.coerceIn(0L, 14400000L),
        "provider" to provider.take(40),
        "fullTrackAvailable" to fullTrackAvailable
    )

    fun sourceBadge(): String = when {
        provider == "LOCAL" -> "LOCAL • FULL"
        provider == "OFFLINE" || localUri.startsWith("file://") -> "OFFLINE • FULL"
        fullTrackAvailable -> "FULL STREAM • $provider"
        else -> "PREVIEW ONLY"
    }
}

data class ArtistSummary(
    val id: String,
    val name: String,
    val handle: String,
    val avatarUrl: String,
    val followerCount: Long = 0L,
    val trackCount: Int = 0,
    val verified: Boolean = false
)

data class LyricLine(
    val timestampMs: Long,
    val text: String
)

enum class RepeatMode {
    OFF, ALL, ONE
}

data class EqBandState(
    val index: Short,
    val centerFreqHz: Int,
    val levelMb: Short,
    val minMb: Short,
    val maxMb: Short
)

enum class SleepTimerOption(val label: String, val minutes: Int?) {
    OFF("Off", null),
    MIN_10("10m", 10),
    MIN_15("15m", 15),
    MIN_30("30m", 30),
    MIN_45("45m", 45),
    MIN_60("60m", 60)
}

data class MusicPlayerState(
    val currentTrack: VybesTrack? = null,
    val queue: List<VybesTrack> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val playbackSpeed: Float = 1.0f,
    val dominantColor: Color = Color(0xFF7C3AED),
    val errorMessage: String? = null,
    val lyrics: List<LyricLine> = emptyList(),
    val plainLyrics: String = "",
    val lyricsLoading: Boolean = false,
    val lyricsNotFound: Boolean = false,
    val eqBands: List<EqBandState> = emptyList(),
    val eqAvailable: Boolean = false,
    val bassBoostStrength: Int = 0,
    val bassBoostAvailable: Boolean = false,
    val sleepTimerOption: SleepTimerOption = SleepTimerOption.OFF,
    val sleepRemainingSeconds: Long = 0L
)

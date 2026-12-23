package com.example.vybesmusic.model

import androidx.compose.runtime.Immutable

enum class TrackSource(val label: String) {
    YOUTUBE("YouTube"),
    SAAVN("Full Audio"),
    AUDIUS("Audius"),
    LOCAL("Device"),
    OFFLINE("Offline")
}

@Immutable
data class MusicTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val artworkUrl: String = "",
    val durationMs: Long = 0L,
    val source: TrackSource = TrackSource.YOUTUBE,
    val youtubeVideoId: String? = null,
    val saavnId: String? = null,
    val audiusId: String? = null,
    val directAudioUrl: String? = null,
    val localContentUri: String? = null,
    val offlineEncryptedId: String? = null,
    val isMusicVideo: Boolean = false,
    val dateAddedSec: Long = 0L,
    val playedAtMs: Long = 0L
) {
    val isLocalOnly: Boolean
        get() = source == TrackSource.LOCAL && youtubeVideoId.isNullOrBlank() && saavnId.isNullOrBlank() && audiusId.isNullOrBlank()

    val canOpenVideo: Boolean
        get() = !youtubeVideoId.isNullOrBlank() || (!isLocalOnly && source != TrackSource.OFFLINE)

    val stableKey: String
        get() = id.ifBlank { youtubeVideoId ?: saavnId ?: audiusId ?: localContentUri ?: title }

    val downloadSafeId: String
        get() = stableKey.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(80).ifBlank { "track" }
}

@Immutable
data class LocalPlaylist(
    val id: String,
    val title: String,
    val description: String = "",
    val coverUri: String = "",
    val tracks: List<MusicTrack> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Immutable
data class LyricLine(
    val timestampMs: Long,
    val text: String
)

@Immutable
data class LyricsResult(
    val trackId: String,
    val syncedLines: List<LyricLine> = emptyList(),
    val plainLyrics: String = "",
    val isLoading: Boolean = false,
    val error: String? = null
)

enum class RepeatMode { OFF, ALL, ONE }

enum class NowPlayingTab { SONG, LYRICS, VIDEO }

enum class MusicNavSection(val labelResName: String) {
    HOME("Home"),
    SEARCH("Search"),
    LIBRARY("Library")
}

enum class LibraryFilter(val label: String) {
    DOWNLOADS("Downloads"),
    LOCAL("Local"),
    PLAYLISTS("Playlists"),
    SONGS("Songs"),
    HISTORY("History")
}

enum class LocalSortOrder(val label: String) {
    RECENTLY_ADDED("Recently added"),
    TITLE_AZ("Title A–Z"),
    ARTIST("Artist"),
    DURATION("Duration")
}

enum class MoodChip(val label: String, val query: String) {
    PODCASTS("Podcasts", "popular music podcast interview"),
    FEEL_GOOD("Feel good", "feel good upbeat pop songs"),
    PARTY("Party", "party dance club hits"),
    ENERGISE("Energise", "energetic workout hip hop songs"),
    RELAX("Relax", "relaxing acoustic lofi chill"),
    ROMANCE("Romance", "romantic love ballads songs")
}

enum class EqPreset(val label: String, val bandsRatio: List<Float>, val bassBoost: Int) {
    FLAT("Flat", listOf(0f, 0f, 0f, 0f, 0f), 0),
    BASS_BOOST("Bass Boost", listOf(0.85f, 0.55f, 0f, -0.1f, 0.15f), 650),
    VOCAL_BOOST("Vocal Boost", listOf(-0.25f, 0.2f, 0.75f, 0.6f, 0.15f), 120),
    LO_FI("Lo-Fi", listOf(0.45f, 0.25f, -0.15f, -0.45f, -0.6f), 400),
    PARTY("Party", listOf(0.75f, 0.35f, -0.1f, 0.4f, 0.75f), 700)
}

enum class SleepTimerOption(val label: String, val durationMs: Long?) {
    OFF("Off", null),
    MIN_15("15 min", 15L * 60L * 1000L),
    MIN_30("30 min", 30L * 60L * 1000L),
    MIN_45("45 min", 45L * 60L * 1000L),
    MIN_60("60 min", 60L * 60L * 1000L),
    END_OF_TRACK("End of current track", -1L)
}

enum class MusicFontOption(val id: String, val displayName: String, val subtitle: String) {
    VYBES_CLASSIC("vybes_classic", "VYBES Classic", "Plus Jakarta Sans + Inter"),
    OUTFIT("outfit", "Outfit", "Modern geometric"),
    SPACE_GROTESK("space_grotesk", "Space Grotesk", "Editorial tech"),
    POPPINS("poppins", "Poppins", "Rounded clean"),
    DM_SANS("dm_sans", "DM Sans", "Balanced neutral"),
    SORA("sora", "Sora", "Crisp futuristic"),
    SYNE("syne", "Syne", "Bold avant-garde"),
    PLAYFAIR_DISPLAY("playfair_display", "Playfair Display", "Classic serif"),
    JETBRAINS_MONO("jetbrains_mono", "JetBrains Mono", "Studio monospace"),
    PACIFICO("pacifico", "Pacifico", "Expressive script"),
    FREDOKA("fredoka", "Fredoka", "Friendly soft"),
    INTER("inter", "Inter", "Clean UI standard"),
    SYSTEM_CLEAN("system_clean", "System Clean", "Native sans-serif");

    companion object {
        fun fromId(id: String?): MusicFontOption =
            entries.firstOrNull { it.id == id } ?: VYBES_CLASSIC
    }
}

@Immutable
data class OfflineTrackRecord(
    val track: MusicTrack,
    val fileSizeBytes: Long,
    val savedAtMs: Long,
    val mimeType: String = "audio/mpeg",
    val hasArtwork: Boolean = false
)

@Immutable
data class DownloadProgress(
    val trackId: String,
    val progress: Float, // 0f..1f
    val statusText: String = "Downloading..."
)

@Immutable
data class MusicPlayerSnapshot(
    val currentTrack: MusicTrack? = null,
    val queue: List<MusicTrack> = emptyList(),
    val queueIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val autoplayRadioEnabled: Boolean = true,
    val activeMode: NowPlayingTab = NowPlayingTab.SONG,
    val playbackSpeed: Float = 1.0f,
    val eqPreset: EqPreset = EqPreset.FLAT,
    val bassBoostStrength: Int = 0,
    val sleepTimerOption: SleepTimerOption = SleepTimerOption.OFF,
    val sleepTimerRemainingMs: Long = 0L,
    val resolvedVideoId: String? = null,
    val streamSourceLabel: String = "",
    val errorMessage: String? = null
)

@Immutable
data class MusicPreferences(
    val darkMode: Boolean = true,
    val fontOption: MusicFontOption = MusicFontOption.VYBES_CLASSIC,
    val autoplayRadio: Boolean = true,
    val eqPreset: EqPreset = EqPreset.FLAT,
    val bassBoostStrength: Int = 0,
    val playbackSpeed: Float = 1.0f
)

fun formatMusicTime(ms: Long): String {
    val safe = (ms / 1000L).coerceAtLeast(0L)
    val h = safe / 3600L
    val m = (safe % 3600L) / 60L
    val s = safe % 60L
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun formatStorageSize(bytes: Long): String {
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> "%.2f GB".format(gb)
        mb >= 1.0 -> "%.1f MB".format(mb)
        kb >= 1.0 -> "%.0f KB".format(kb)
        else -> "$bytes B"
    }
}

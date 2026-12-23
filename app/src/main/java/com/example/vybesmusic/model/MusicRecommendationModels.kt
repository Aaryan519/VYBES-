package com.example.vybesmusic.model

import androidx.compose.runtime.Immutable

/**
 * Full 12-mood taxonomy for the Spotify-style VYBES Music Recommendation Engine.
 */
enum class MusicMood(
    val label: String,
    val query: String,
    val emoji: String,
    val preferredGenres: List<String>,
    val timeBoostHours: IntRange = 0..23
) {
    HAPPY("Happy", "happy upbeat feel good pop songs", "😊", listOf("Pop", "Dance"), 8..19),
    SAD("Sad", "sad emotional ballads heartbreak songs", "🌧️", listOf("Ballad", "Indie"), 20..23),
    ROMANTIC("Romantic", "romantic love songs soulful melodies", "💜", listOf("Bollywood", "R&B"), 18..23),
    RELAXED("Relaxed", "relaxed acoustic soft ambient songs", "🌿", listOf("Acoustic", "Ambient"), 14..23),
    ENERGETIC("Energetic", "high energy hype upbeat electronic hits", "⚡", listOf("Electronic", "Pop"), 7..18),
    PARTY("Party", "party club dance bangers hits", "🎉", listOf("Dance", "Hip-Hop"), 19..23),
    FOCUS("Focus", "deep focus instrumental lofi study beats", "🎧", listOf("Lo-Fi", "Instrumental"), 8..17),
    WORKOUT("Workout", "workout gym pump up motivation music", "💪", listOf("Hip-Hop", "Electronic"), 5..11),
    CHILL("Chill", "chill vibes indie lofi evening mix", "🌙", listOf("Lo-Fi", "Indie"), 16..23),
    MOTIVATIONAL("Motivational", "motivational inspiring anthem songs", "🔥", listOf("Pop", "Hip-Hop"), 5..12),
    SLEEP("Sleep", "sleep calm piano rain relaxing music", "💤", listOf("Ambient", "Piano"), 21..23),
    NOSTALGIC("Nostalgic", "nostalgic 90s 2000s classic throwback songs", "📼", listOf("Classic", "Pop"), 15..22);

    companion object {
        fun fromLabel(label: String?): MusicMood? =
            entries.firstOrNull { it.label.equals(label?.trim(), ignoreCase = true) }
    }
}

@Immutable
data class ListeningSignal(
    val trackKey: String,
    val title: String,
    val artist: String,
    val genre: String = "",
    val playCount: Int = 0,
    val completionCount: Int = 0,
    val skipCount: Int = 0,
    val lastPlayedMs: Long = 0L,
    val lastMood: String = ""
)

@Immutable
data class RecommendationPrivacySettings(
    val personalizationEnabled: Boolean = true,
    val collectListeningHistory: Boolean = true,
    val dislikedTrackKeys: Set<String> = emptySet(),
    val followedArtists: Set<String> = emptySet(),
    val preferredGenres: Set<String> = emptySet(),
    val recentSearches: List<String> = emptyList(),
    val excludedFromHistoryKeys: Set<String> = emptySet()
)

@Immutable
data class RecommendationSection(
    val id: String,
    val title: String,
    val subtitle: String,
    val tracks: List<MusicTrack>,
    val isHorizontal: Boolean = true
)

@Immutable
data class GeneratedMix(
    val id: String,
    val title: String,
    val subtitle: String,
    val badge: String,
    val tracks: List<MusicTrack>
)

@Immutable
data class SmartSearchBundle(
    val query: String,
    val exactMatches: List<MusicTrack> = emptyList(),
    val sameArtistPopular: List<MusicTrack> = emptyList(),
    val similarSongs: List<MusicTrack> = emptyList(),
    val relatedArtists: List<String> = emptyList(),
    val recommendedAlbums: List<String> = emptyList(),
    val relatedPlaylists: List<GeneratedMix> = emptyList()
)

@Immutable
data class TasteProfile(
    val topArtists: List<String>,
    val topGenres: List<String>,
    val dominantMood: MusicMood,
    val totalPlays: Int,
    val totalCompletions: Int,
    val totalSkips: Int
)

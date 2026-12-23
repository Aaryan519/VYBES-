package com.example.vybesmusic.data

import com.example.vybesmusic.model.GeneratedMix
import com.example.vybesmusic.model.ListeningSignal
import com.example.vybesmusic.model.MusicMood
import com.example.vybesmusic.model.MusicTrack
import com.example.vybesmusic.model.RecommendationPrivacySettings
import com.example.vybesmusic.model.RecommendationSection
import com.example.vybesmusic.model.SmartSearchBundle
import com.example.vybesmusic.model.TasteProfile
import java.util.Calendar

/**
 * Pure, deterministic, unit-testable Spotify-style music recommendation engine.
 * Combines listening frequency, completions, skips, likes, dislikes, followed artists,
 * preferred genres, search history, selected mood, and time-of-day context.
 * Strictly honors user privacy toggles and anti-repetition rules.
 */
object MusicRecommendationEngine {

    private val artistGenreHints = mapOf(
        "arijit" to listOf("Bollywood", "Romantic", "Pop"),
        "shreya" to listOf("Bollywood", "Romantic", "Classical"),
        "ap dhillon" to listOf("Punjabi", "Hip-Hop", "Pop"),
        "diljit" to listOf("Punjabi", "Pop", "Dance"),
        "pawan singh" to listOf("Bhojpuri", "Dance", "Folk"),
        "weeknd" to listOf("Pop", "R&B", "Electronic"),
        "drake" to listOf("Hip-Hop", "R&B", "Pop"),
        "taylor" to listOf("Pop", "Indie", "Acoustic"),
        "lofi" to listOf("Lo-Fi", "Chill", "Focus"),
        "synth" to listOf("Electronic", "Synthwave"),
        "badshah" to listOf("Hip-Hop", "Party", "Punjabi"),
        "pritam" to listOf("Bollywood", "Pop", "Romantic"),
        "rahman" to listOf("Bollywood", "Soundtrack", "Classical"),
        "ed sheeran" to listOf("Pop", "Acoustic", "Romantic"),
        "billie" to listOf("Indie", "Pop", "Chill")
    )

    private val relatedArtistsMap = mapOf(
        "arijit singh" to listOf("Shreya Ghoshal", "Atif Aslam", "Jubin Nautiyal", "Pritam", "Darshan Raval"),
        "the weeknd" to listOf("Drake", "Bruno Mars", "Dua Lipa", "SZA", "Travis Scott"),
        "ap dhillon" to listOf("Diljit Dosanjh", "Shubh", "Karan Aujla", "Sidhu Moose Wala", "Guru Randhawa"),
        "pawan singh" to listOf("Khesari Lal Yadav", "Arvind Akela Kallu", "Pramod Premi", "Ritesh Pandey"),
        "shreya ghoshal" to listOf("Arijit Singh", "Sunidhi Chauhan", "A.R. Rahman", "Armaan Malik"),
        "drake" to listOf("The Weeknd", "Travis Scott", "Future", "J. Cole", "Metro Boomin"),
        "taylor swift" to listOf("Olivia Rodrigo", "Lana Del Rey", "Gracie Abrams", "Sabrina Carpenter")
    )

    fun inferGenres(track: MusicTrack): List<String> {
        val hay = "${track.artist} ${track.title} ${track.album}".lowercase()
        val found = mutableSetOf<String>()
        artistGenreHints.forEach { (needle, genres) ->
            if (hay.contains(needle)) found.addAll(genres)
        }
        when {
            hay.contains("lofi") || hay.contains("lo-fi") || hay.contains("study") -> found.add("Lo-Fi")
            hay.contains("remix") || hay.contains("party") || hay.contains("club") -> found.add("Dance")
            hay.contains("workout") || hay.contains("gym") || hay.contains("beast") -> found.add("Workout")
            hay.contains("acoustic") || hay.contains("unplugged") -> found.add("Acoustic")
            hay.contains("piano") || hay.contains("rain") || hay.contains("sleep") -> found.add("Ambient")
            hay.contains("love") || hay.contains("romantic") || hay.contains("dil") -> found.add("Romantic")
            hay.contains("90s") || hay.contains("classic") || hay.contains("retro") -> found.add("Classic")
        }
        return if (found.isEmpty()) listOf("Pop") else found.toList()
    }

    fun contextualMoodForHour(hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): MusicMood =
        when (hourOfDay) {
            in 5..8 -> MusicMood.MOTIVATIONAL
            in 9..11 -> MusicMood.FOCUS
            in 12..15 -> MusicMood.ENERGETIC
            in 16..18 -> MusicMood.HAPPY
            in 19..21 -> MusicMood.CHILL
            else -> MusicMood.SLEEP
        }

    fun buildTasteProfile(
        history: List<MusicTrack>,
        likes: List<MusicTrack>,
        signals: Map<String, ListeningSignal>,
        privacy: RecommendationPrivacySettings,
        selectedMood: MusicMood?,
        hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    ): TasteProfile {
        val artistScores = mutableMapOf<String, Int>()
        val genreScores = mutableMapOf<String, Int>()
        var totalPlays = 0
        var totalCompletions = 0
        var totalSkips = 0

        if (privacy.personalizationEnabled) {
            likes.filterNot { it.stableKey in privacy.dislikedTrackKeys }.forEach { t ->
                val artist = t.artist.trim()
                if (artist.isNotBlank() && artist != "Unknown Artist") {
                    artistScores[artist] = (artistScores[artist] ?: 0) + 5
                }
                inferGenres(t).forEach { g -> genreScores[g] = (genreScores[g] ?: 0) + 3 }
            }
            privacy.followedArtists.forEach { a ->
                if (a.isNotBlank()) artistScores[a] = (artistScores[a] ?: 0) + 8
            }
            privacy.preferredGenres.forEach { g ->
                if (g.isNotBlank()) genreScores[g] = (genreScores[g] ?: 0) + 6
            }
            if (privacy.collectListeningHistory) {
                history.filterNot { it.stableKey in privacy.excludedFromHistoryKeys || it.stableKey in privacy.dislikedTrackKeys }
                    .forEach { t ->
                        val sig = signals[t.stableKey]
                        val plays = sig?.playCount ?: 1
                        val completions = sig?.completionCount ?: 0
                        val skips = sig?.skipCount ?: 0
                        totalPlays += plays
                        totalCompletions += completions
                        totalSkips += skips
                        val weight = (plays * 2 + completions * 3 - skips).coerceAtLeast(0)
                        if (weight > 0 && t.artist.isNotBlank()) {
                            artistScores[t.artist] = (artistScores[t.artist] ?: 0) + weight
                            inferGenres(t).forEach { g -> genreScores[g] = (genreScores[g] ?: 0) + (weight / 2).coerceAtLeast(1) }
                        }
                    }
            }
        }

        val mood = selectedMood ?: contextualMoodForHour(hourOfDay)
        return TasteProfile(
            topArtists = artistScores.entries.sortedByDescending { it.value }.map { it.key }.take(8),
            topGenres = genreScores.entries.sortedByDescending { it.value }.map { it.key }.take(6),
            dominantMood = mood,
            totalPlays = totalPlays,
            totalCompletions = totalCompletions,
            totalSkips = totalSkips
        )
    }

    /** Scores and ranks tracks while filtering disliked items and discouraging excessive artist repetition. */
    fun scoreAndDiversify(
        candidates: List<MusicTrack>,
        taste: TasteProfile,
        signals: Map<String, ListeningSignal>,
        privacy: RecommendationPrivacySettings,
        selectedMood: MusicMood?,
        maxArtistRepeat: Int = 2,
        limit: Int = 18
    ): List<MusicTrack> {
        val unique = candidates
            .distinctBy { it.stableKey }
            .filterNot { it.stableKey in privacy.dislikedTrackKeys }

        val topArtistLower = taste.topArtists.map { it.lowercase() }.toSet()
        val followedLower = privacy.followedArtists.map { it.lowercase() }.toSet()
        val topGenreLower = taste.topGenres.map { it.lowercase() }.toSet()
        val moodGenres = (selectedMood ?: taste.dominantMood).preferredGenres.map { it.lowercase() }.toSet()
        val searchTokens = privacy.recentSearches.flatMap { it.lowercase().split(" ") }.filter { it.length >= 3 }.toSet()

        val scored = unique.map { track ->
            var score = 10.0
            if (privacy.personalizationEnabled) {
                val artistL = track.artist.lowercase()
                val titleL = track.title.lowercase()
                if (followedLower.any { artistL.contains(it) }) score += 28.0
                if (topArtistLower.any { artistL.contains(it) }) score += 18.0
                val trackGenres = inferGenres(track).map { it.lowercase() }
                score += trackGenres.count { it in topGenreLower } * 9.0
                score += trackGenres.count { it in moodGenres } * 6.0
                if (searchTokens.any { titleL.contains(it) || artistL.contains(it) }) score += 8.0
                signals[track.stableKey]?.let { sig ->
                    score += (sig.completionCount * 4.0) + (sig.playCount.coerceAtMost(8) * 1.5)
                    score -= (sig.skipCount * 5.0)
                }
            }
            track to score
        }.sortedByDescending { it.second }

        val artistCounts = mutableMapOf<String, Int>()
        val result = mutableListOf<MusicTrack>()
        for ((track, _) in scored) {
            val aKey = track.artist.lowercase().ifBlank { "unknown" }
            val count = artistCounts[aKey] ?: 0
            if (count < maxArtistRepeat) {
                result.add(track)
                artistCounts[aKey] = count + 1
            }
            if (result.size >= limit) break
        }
        return result
    }

    /** Generates all personalized sections allowed by admin curation & privacy settings. */
    fun buildHomeSections(
        pool: List<MusicTrack>,
        history: List<MusicTrack>,
        likes: List<MusicTrack>,
        signals: Map<String, ListeningSignal>,
        privacy: RecommendationPrivacySettings,
        selectedMood: MusicMood?,
        enabledSectionTitles: Set<String> = emptySet(),
        hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    ): List<RecommendationSection> {
        val taste = buildTasteProfile(history, likes, signals, privacy, selectedMood, hourOfDay)
        val filteredPool = pool.distinctBy { it.stableKey }.filterNot { it.stableKey in privacy.dislikedTrackKeys }
        val filteredHistory = history.filterNot { it.stableKey in privacy.excludedFromHistoryKeys || it.stableKey in privacy.dislikedTrackKeys }
        val ranked = scoreAndDiversify(filteredPool, taste, signals, privacy, selectedMood, maxArtistRepeat = 2, limit = 30)
        val seedTrack = (likes + filteredHistory).firstOrNull()

        fun isEnabled(title: String): Boolean =
            enabledSectionTitles.isEmpty() || enabledSectionTitles.any { it.equals(title, ignoreCase = true) }

        val out = mutableListOf<RecommendationSection>()

        if (isEnabled("Made for You") && ranked.isNotEmpty()) {
            out.add(RecommendationSection("made_for_you", "Made for You", "Curated from your ${taste.dominantMood.label.lowercase()} vibe", ranked.take(12)))
        }
        if (isEnabled("Recommended for You") && ranked.size > 3) {
            out.add(RecommendationSection("rec_for_you", "Recommended for You", if (privacy.personalizationEnabled) "Tuned to your listening signals" else "Popular picks (personalization paused)", ranked.drop(2).take(12)))
        }
        if (isEnabled("Because You Listened To") && seedTrack != null) {
            val seedArtist = seedTrack.artist.lowercase()
            val seedGenres = inferGenres(seedTrack).toSet()
            val similar = filteredPool.filter {
                it.stableKey != seedTrack.stableKey &&
                    (it.artist.lowercase().contains(seedArtist.take(8)) || inferGenres(it).any { g -> g in seedGenres })
            }.take(10).ifEmpty { ranked.take(8) }
            out.add(RecommendationSection("because_listened", "Because You Listened To", seedTrack.title, similar))
        }
        if (isEnabled("Your Daily Mix") && ranked.isNotEmpty()) {
            out.add(RecommendationSection("daily_mix", "Your Daily Mix", "${taste.dominantMood.label} blend • Updated daily", ranked.shuffled(java.util.Random(42)).take(12)))
        }
        if (isEnabled("Discover New Music")) {
            val heardKeys = (filteredHistory + likes).map { it.stableKey }.toSet()
            val unheard = filteredPool.filterNot { it.stableKey in heardKeys }.take(12)
            if (unheard.isNotEmpty()) {
                out.add(RecommendationSection("discover_new", "Discover New Music", "Fresh full-length tracks you haven't played yet", unheard))
            }
        }
        if (isEnabled("Trending in Your Taste") && ranked.isNotEmpty()) {
            out.add(RecommendationSection("trending_taste", "Trending in Your Taste", taste.topGenres.take(2).joinToString(" • ").ifBlank { "Global momentum" }, ranked.asReversed().take(10)))
        }
        if (isEnabled("Recently Played") && filteredHistory.isNotEmpty()) {
            out.add(RecommendationSection("recently_played", "Recently Played", "Jump right back in", filteredHistory.take(12)))
        }
        if (isEnabled("Your Favourite Genres") && taste.topGenres.isNotEmpty()) {
            val genreMatches = filteredPool.filter { t -> inferGenres(t).any { g -> g in taste.topGenres } }.take(12)
            if (genreMatches.isNotEmpty()) {
                out.add(RecommendationSection("fav_genres", "Your Favourite Genres", taste.topGenres.take(3).joinToString(", "), genreMatches))
            }
        }
        if (isEnabled("Songs You Might Like") && ranked.isNotEmpty()) {
            out.add(RecommendationSection("might_like", "Songs You Might Like", "Balanced mix without repeats", scoreAndDiversify(filteredPool, taste, signals, privacy, selectedMood, maxArtistRepeat = 1, limit = 12), isHorizontal = false))
        }
        return out
    }

    /** Generates Spotify-style auto mixes with anti-repetition rules. */
    fun buildPersonalizedMixes(
        pool: List<MusicTrack>,
        history: List<MusicTrack>,
        likes: List<MusicTrack>,
        signals: Map<String, ListeningSignal>,
        privacy: RecommendationPrivacySettings,
        selectedMood: MusicMood?
    ): List<GeneratedMix> {
        val taste = buildTasteProfile(history, likes, signals, privacy, selectedMood)
        val cleanPool = pool.distinctBy { it.stableKey }.filterNot { it.stableKey in privacy.dislikedTrackKeys }
        if (cleanPool.isEmpty()) return emptyList()

        val heardKeys = (history + likes).map { it.stableKey }.toSet()
        val mixes = mutableListOf<GeneratedMix>()

        mixes.add(
            GeneratedMix(
                id = "mix_daily",
                title = "Daily Mix",
                subtitle = taste.topArtists.take(2).joinToString(", ").ifBlank { "Personalized rotation" },
                badge = "DAILY",
                tracks = scoreAndDiversify(cleanPool, taste, signals, privacy, selectedMood, maxArtistRepeat = 2, limit = 12)
            )
        )
        val mood = selectedMood ?: taste.dominantMood
        mixes.add(
            GeneratedMix(
                id = "mix_mood",
                title = "${mood.label} Mix",
                subtitle = "${mood.emoji} Tuned for ${mood.label.lowercase()} moments",
                badge = "MOOD",
                tracks = scoreAndDiversify(cleanPool, taste, signals, privacy, mood, maxArtistRepeat = 2, limit = 10)
            )
        )
        mixes.add(
            GeneratedMix(
                id = "mix_workout",
                title = "Workout Mix",
                subtitle = "High-energy tempo picks",
                badge = "ENERGY",
                tracks = scoreAndDiversify(cleanPool, taste, signals, privacy, MusicMood.WORKOUT, maxArtistRepeat = 2, limit = 10)
            )
        )
        mixes.add(
            GeneratedMix(
                id = "mix_romantic",
                title = "Romantic Mix",
                subtitle = "Soulful love songs & ballads",
                badge = "LOVE",
                tracks = scoreAndDiversify(cleanPool, taste, signals, privacy, MusicMood.ROMANTIC, maxArtistRepeat = 2, limit = 10)
            )
        )
        mixes.add(
            GeneratedMix(
                id = "mix_chill",
                title = "Chill Mix",
                subtitle = "Lo-fi, indie & unwind cuts",
                badge = "CHILL",
                tracks = scoreAndDiversify(cleanPool, taste, signals, privacy, MusicMood.CHILL, maxArtistRepeat = 2, limit = 10)
            )
        )
        val discoveryTracks = cleanPool.filterNot { it.stableKey in heardKeys }.ifEmpty { cleanPool }.take(12)
        mixes.add(
            GeneratedMix(
                id = "mix_discover_weekly",
                title = "Discover Weekly",
                subtitle = "New artists & fresh finds",
                badge = "NEW",
                tracks = discoveryTracks
            )
        )
        val recentClean = history.filterNot { it.stableKey in privacy.excludedFromHistoryKeys || it.stableKey in privacy.dislikedTrackKeys }
        if (recentClean.size >= 2) {
            mixes.add(
                GeneratedMix(
                    id = "mix_recent",
                    title = "Recently Played Mix",
                    subtitle = "Your latest listening streak",
                    badge = "RECENT",
                    tracks = recentClean.distinctBy { it.stableKey }.take(12)
                )
            )
        }
        return mixes.filter { it.tracks.isNotEmpty() }
    }

    /**
     * Smart Search preserving exact matches FIRST, followed by same-artist popular tracks,
     * similar songs, related artists, recommended albums, and related playlists.
     */
    fun buildSmartSearchBundle(
        query: String,
        results: List<MusicTrack>,
        catalogPool: List<MusicTrack>,
        privacy: RecommendationPrivacySettings
    ): SmartSearchBundle {
        val q = query.trim().lowercase()
        val visibleResults = results.filterNot { it.stableKey in privacy.dislikedTrackKeys }
        val exact = visibleResults.filter {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) || it.album.lowercase().contains(q)
        }
        val exactFirst = (exact + visibleResults.filterNot { e -> exact.any { it.stableKey == e.stableKey } })
        val exactKeys = exact.map { it.stableKey }.toSet()

        val primaryArtist = exactFirst.firstOrNull()?.artist?.trim().orEmpty()
        val primaryArtistL = primaryArtist.lowercase()

        val combinedPool = (visibleResults + catalogPool)
            .distinctBy { it.stableKey }
            .filterNot { it.stableKey in privacy.dislikedTrackKeys }

        val sameArtistPopular = if (primaryArtistL.isNotBlank()) {
            combinedPool.filter {
                it.stableKey !in exactKeys && it.artist.lowercase().contains(primaryArtistL.take(10))
            }.take(8)
        } else emptyList()

        val primaryGenres = exactFirst.firstOrNull()?.let { inferGenres(it).toSet() }.orEmpty()
        val similarSongs = combinedPool.filter {
            it.stableKey !in exactKeys &&
                !it.artist.lowercase().contains(primaryArtistL.take(10).ifBlank { "___" }) &&
                (primaryGenres.isEmpty() || inferGenres(it).any { g -> g in primaryGenres })
        }.take(10)

        val relatedArtists = buildList {
            relatedArtistsMap.entries.firstOrNull { (k, _) ->
                q.contains(k) || primaryArtistL.contains(k)
            }?.value?.let { addAll(it) }
            combinedPool.map { it.artist.trim() }
                .filter { it.isNotBlank() && !it.equals(primaryArtist, ignoreCase = true) }
                .distinct()
                .forEach { if (it !in this) add(it) }
        }.take(8)

        val albums = combinedPool.mapNotNull { it.album.trim().takeIf { a -> a.length >= 2 } }
            .distinct()
            .take(6)

        val relatedPlaylists = buildList {
            if (sameArtistPopular.isNotEmpty()) {
                add(GeneratedMix("sr_artist_mix", "$primaryArtist Essentials", "Top tracks & fan favorites", "ARTIST", (exact.take(4) + sameArtistPopular).distinctBy { it.stableKey }.take(10)))
            }
            if (similarSongs.size >= 2) {
                add(GeneratedMix("sr_radio_mix", "${query.trim()} Radio", "Similar vibe & related artists", "RADIO", similarSongs.take(10)))
            }
        }

        return SmartSearchBundle(
            query = query,
            exactMatches = exactFirst,
            sameArtistPopular = sameArtistPopular,
            similarSongs = similarSongs,
            relatedArtists = relatedArtists,
            recommendedAlbums = albums,
            relatedPlaylists = relatedPlaylists
        )
    }

    fun getRelatedArtistsFor(artistName: String): List<String> {
        val key = artistName.trim().lowercase()
        return relatedArtistsMap.entries.firstOrNull { key.contains(it.key) }?.value.orEmpty()
    }
}

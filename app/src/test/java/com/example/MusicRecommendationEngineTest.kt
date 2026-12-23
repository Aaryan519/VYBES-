package com.example

import com.example.vybesmusic.data.MusicRecommendationEngine
import com.example.vybesmusic.model.ListeningSignal
import com.example.vybesmusic.model.MusicMood
import com.example.vybesmusic.model.MusicTrack
import com.example.vybesmusic.model.RecommendationPrivacySettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicRecommendationEngineTest {

    private fun track(id: String, title: String, artist: String, album: String = "") = MusicTrack(
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationMs = 210_000L,
        artworkUrl = "https://example.com/$id.jpg",
        directAudioUrl = "https://example.com/$id.mp3"
    )

    private val samplePool = listOf(
        track("t1", "Tum Hi Ho", "Arijit Singh", "Aashiqui 2"),
        track("t2", "Kesariya", "Arijit Singh", "Brahmastra"),
        track("t3", "Channa Mereya", "Arijit Singh", "ADHM"),
        track("t4", "Blinding Lights", "The Weeknd", "After Hours"),
        track("t5", "Starboy", "The Weeknd", "Starboy"),
        track("t6", "Excuses", "AP Dhillon", "Hidden Gems"),
        track("t7", "Teri Ore", "Shreya Ghoshal", "Singh Is Kinng"),
        track("t8", "Late Night Lofi Study", "Lofi Girl", "Focus Beats"),
        track("t9", "Gym Beast Mode", "DJ Pulse", "Workout Fuel"),
        track("t10", "Rain Piano Sleep", "Calm Studio", "Night Rest")
    )

    @Test
    fun allTwelveMoodsArePresentWithQueries() {
        assertEquals(12, MusicMood.entries.size)
        MusicMood.entries.forEach { mood ->
            assertTrue(mood.label.isNotBlank())
            assertTrue(mood.query.isNotBlank())
            assertTrue(mood.emoji.isNotBlank())
        }
        assertEquals(MusicMood.ROMANTIC, MusicMood.fromLabel("romantic"))
    }

    @Test
    fun contextualMoodChangesByTimeOfDay() {
        assertEquals(MusicMood.MOTIVATIONAL, MusicRecommendationEngine.contextualMoodForHour(6))
        assertEquals(MusicMood.FOCUS, MusicRecommendationEngine.contextualMoodForHour(10))
        assertEquals(MusicMood.ENERGETIC, MusicRecommendationEngine.contextualMoodForHour(14))
        assertEquals(MusicMood.HAPPY, MusicRecommendationEngine.contextualMoodForHour(17))
        assertEquals(MusicMood.CHILL, MusicRecommendationEngine.contextualMoodForHour(20))
        assertEquals(MusicMood.SLEEP, MusicRecommendationEngine.contextualMoodForHour(23))
    }

    @Test
    fun dislikesAreStrictlyFilteredAndFollowedArtistsBoosted() {
        val disliked = samplePool.first { it.id == "t1" }
        val privacy = RecommendationPrivacySettings(
            personalizationEnabled = true,
            dislikedTrackKeys = setOf(disliked.stableKey),
            followedArtists = setOf("AP Dhillon")
        )
        val taste = MusicRecommendationEngine.buildTasteProfile(
            history = emptyList(),
            likes = emptyList(),
            signals = emptyMap(),
            privacy = privacy,
            selectedMood = MusicMood.ENERGETIC,
            hourOfDay = 14
        )
        val ranked = MusicRecommendationEngine.scoreAndDiversify(
            candidates = samplePool,
            taste = taste,
            signals = emptyMap(),
            privacy = privacy,
            selectedMood = MusicMood.ENERGETIC
        )
        assertFalse(ranked.any { it.id == "t1" })
        assertEquals("AP Dhillon", ranked.first().artist)
    }

    @Test
    fun antiRepetitionLimitsTracksPerArtist() {
        val privacy = RecommendationPrivacySettings(personalizationEnabled = true)
        val taste = MusicRecommendationEngine.buildTasteProfile(
            history = samplePool.take(3),
            likes = samplePool.take(3),
            signals = emptyMap(),
            privacy = privacy,
            selectedMood = MusicMood.ROMANTIC,
            hourOfDay = 19
        )
        val ranked = MusicRecommendationEngine.scoreAndDiversify(
            candidates = samplePool,
            taste = taste,
            signals = emptyMap(),
            privacy = privacy,
            selectedMood = MusicMood.ROMANTIC,
            maxArtistRepeat = 1
        )
        val arijitCount = ranked.count { it.artist == "Arijit Singh" }
        assertEquals(1, arijitCount)
    }

    @Test
    fun skipSignalReducesScoreBelowCompletedTrack() {
        val tA = samplePool.first { it.id == "t4" } // The Weeknd
        val tB = samplePool.first { it.id == "t5" } // The Weeknd
        val signals = mapOf(
            tA.stableKey to ListeningSignal(tA.stableKey, tA.title, tA.artist, playCount = 5, completionCount = 0, skipCount = 5),
            tB.stableKey to ListeningSignal(tB.stableKey, tB.title, tB.artist, playCount = 5, completionCount = 5, skipCount = 0)
        )
        val privacy = RecommendationPrivacySettings(personalizationEnabled = true)
        val taste = MusicRecommendationEngine.buildTasteProfile(listOf(tA, tB), emptyList(), signals, privacy, null, 15)
        val ranked = MusicRecommendationEngine.scoreAndDiversify(listOf(tA, tB), taste, signals, privacy, null, maxArtistRepeat = 2)
        assertEquals("t5", ranked.first().id)
    }

    @Test
    fun pausedPersonalizationIgnoresHistoryAndReturnsNeutralTaste() {
        val privacy = RecommendationPrivacySettings(
            personalizationEnabled = false,
            collectListeningHistory = false,
            followedArtists = setOf("Arijit Singh")
        )
        val taste = MusicRecommendationEngine.buildTasteProfile(
            history = samplePool.take(3),
            likes = samplePool.take(2),
            signals = emptyMap(),
            privacy = privacy,
            selectedMood = null,
            hourOfDay = 10
        )
        assertTrue(taste.topArtists.isEmpty())
        assertTrue(taste.topGenres.isEmpty())
        assertEquals(0, taste.totalPlays)
    }

    @Test
    fun smartSearchKeepsExactMatchFirstAndBuildsRelatedSections() {
        val exact = track("t1", "Tum Hi Ho", "Arijit Singh", "Aashiqui 2")
        val bundle = MusicRecommendationEngine.buildSmartSearchBundle(
            query = "Tum Hi Ho",
            results = listOf(samplePool.first { it.id == "t4" }, exact),
            catalogPool = samplePool,
            privacy = RecommendationPrivacySettings()
        )
        assertEquals("t1", bundle.exactMatches.first().id)
        assertTrue(bundle.sameArtistPopular.any { it.artist == "Arijit Singh" && it.id != "t1" })
        assertTrue(bundle.relatedArtists.contains("Shreya Ghoshal"))
        assertTrue(bundle.relatedPlaylists.isNotEmpty())
        assertTrue(bundle.recommendedAlbums.contains("Aashiqui 2"))
    }

    @Test
    fun homeSectionsAndMixesHonorEnabledSectionsFilter() {
        val privacy = RecommendationPrivacySettings()
        val sections = MusicRecommendationEngine.buildHomeSections(
            pool = samplePool,
            history = samplePool.take(3),
            likes = listOf(samplePool.first()),
            signals = emptyMap(),
            privacy = privacy,
            selectedMood = MusicMood.CHILL,
            enabledSectionTitles = setOf("Made for You", "Recently Played"),
            hourOfDay = 20
        )
        assertEquals(setOf("Made for You", "Recently Played"), sections.map { it.title }.toSet())

        val mixes = MusicRecommendationEngine.buildPersonalizedMixes(
            pool = samplePool,
            history = samplePool.take(3),
            likes = listOf(samplePool.first()),
            signals = emptyMap(),
            privacy = privacy,
            selectedMood = MusicMood.CHILL
        )
        assertTrue(mixes.any { it.title == "Daily Mix" })
        assertTrue(mixes.any { it.title == "Workout Mix" })
        assertTrue(mixes.any { it.title == "Romantic Mix" })
        assertTrue(mixes.any { it.title == "Chill Mix" })
        assertTrue(mixes.any { it.title == "Discover Weekly" })
        assertTrue(mixes.any { it.title == "Recently Played Mix" })
    }
}

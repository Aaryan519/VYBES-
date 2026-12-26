package com.example

import com.example.vybesmusic.data.TrackMatchValidator
import com.example.vybesmusic.model.MusicTrack
import com.example.vybesmusic.model.TrackSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Automated validation for VYBES Music track identity matching and catalog integrity.
 * Prevents wrong-audio / wrong-artwork regressions across YouTube, JioSaavn, and Audius.
 */
class MusicPlaybackIntegrityTest {

    @Test
    fun strictMatcher_acceptsExactSameSongAcrossProviders() {
        val yt = MusicTrack(
            id = "yt_abc123",
            title = "Kesariya (Official Video) | Brahmastra",
            artist = "Sony Music India",
            durationMs = 268_000L,
            source = TrackSource.YOUTUBE,
            youtubeVideoId = "abc123"
        )
        val saavn = MusicTrack(
            id = "saavn_987",
            title = "Kesariya",
            artist = "Arijit Singh, Pritam",
            durationMs = 268_000L,
            source = TrackSource.SAAVN,
            saavnId = "987",
            directAudioUrl = "https://aac.saavncdn.com/test_320.mp4"
        )
        // Generic label vs specific artist with identical title & duration -> wait: Sony Music India != Arijit Singh
        assertFalse(TrackMatchValidator.isStrictSameSong(yt, saavn))

        val ytTopic = yt.copy(title = "Kesariya", artist = "Arijit Singh")
        assertTrue(TrackMatchValidator.isStrictSameSong(ytTopic, saavn))
    }

    @Test
    fun strictMatcher_rejectsDifferentSongWithSubstringTitle() {
        val target = MusicTrack(
            id = "yt_1",
            title = "Blinding Lights",
            artist = "The Weeknd",
            durationMs = 200_000L,
            source = TrackSource.YOUTUBE,
            youtubeVideoId = "1"
        )
        val wrongCover = MusicTrack(
            id = "saavn_2",
            title = "Blinding Lights (Slowed Remix)",
            artist = "DJ Random",
            durationMs = 260_000L,
            source = TrackSource.SAAVN,
            saavnId = "2",
            directAudioUrl = "https://aac.saavncdn.com/wrong_320.mp4"
        )
        val wrongArtist = MusicTrack(
            id = "saavn_3",
            title = "Blinding Lights",
            artist = "Completely Different Band",
            durationMs = 200_000L,
            source = TrackSource.SAAVN,
            saavnId = "3",
            directAudioUrl = "https://aac.saavncdn.com/wrong2_320.mp4"
        )
        assertFalse(TrackMatchValidator.isStrictSameSong(target, wrongCover))
        assertFalse(TrackMatchValidator.isStrictSameSong(target, wrongArtist))
    }

    @Test
    fun strictMatcher_rejectsDurationMismatchBeyondThreshold() {
        val shortEdit = MusicTrack(
            id = "yt_s1",
            title = "Midnight City",
            artist = "M83",
            durationMs = 120_000L,
            source = TrackSource.YOUTUBE,
            youtubeVideoId = "s1"
        )
        val fullTrack = MusicTrack(
            id = "saavn_s1",
            title = "Midnight City",
            artist = "M83",
            durationMs = 244_000L,
            source = TrackSource.SAAVN,
            saavnId = "s1",
            directAudioUrl = "https://aac.saavncdn.com/m83_320.mp4"
        )
        assertFalse(TrackMatchValidator.isStrictSameSong(shortEdit, fullTrack))
    }

    @Test
    fun validateCatalog_flagsDuplicatesPreviewUrlsAndMissingSources() {
        val catalog = listOf(
            MusicTrack(
                id = "yt_ok",
                title = "Good Track",
                artist = "Good Artist",
                artworkUrl = "https://i.ytimg.com/vi/ok/hqdefault.jpg",
                durationMs = 210_000L,
                source = TrackSource.YOUTUBE,
                youtubeVideoId = "ok"
            ),
            MusicTrack(
                id = "yt_ok",
                title = "Duplicate ID",
                artist = "Artist",
                source = TrackSource.YOUTUBE,
                youtubeVideoId = "dup"
            ),
            MusicTrack(
                id = "saavn_bad",
                title = "Preview Song",
                artist = "Artist",
                durationMs = 200_000L,
                source = TrackSource.SAAVN,
                saavnId = "bad",
                directAudioUrl = "https://p.scdn.co/mp3-preview/12345"
            )
        )
        val report = TrackMatchValidator.validateCatalog(catalog)
        assertEquals(3, report.totalTracks)
        assertEquals(1, report.validTracks)
        assertFalse(report.isHealthy)
        assertTrue(report.issues.any { it.reason.contains("duplicate_id") })
        assertTrue(report.issues.any { it.reason.contains("preview_url_forbidden") })
    }
}

package com.example.vybesmusic.data

import com.example.vybesmusic.model.MusicTrack
import com.example.vybesmusic.model.TrackSource

data class CatalogIssue(
    val trackId: String,
    val title: String,
    val reason: String
)

data class CatalogValidationReport(
    val totalTracks: Int,
    val validTracks: Int,
    val issues: List<CatalogIssue>
) {
    val isHealthy: Boolean get() = issues.isEmpty()
}

/**
 * Strict cross-provider track matching and catalog integrity validator.
 * Prevents attaching an unrelated song's audio stream or artwork onto a displayed track.
 */
object TrackMatchValidator {

    private val noiseWords = setOf(
        "official", "video", "audio", "lyrics", "lyric", "full", "song", "songs",
        "music", "hd", "4k", "hq", "ft", "feat", "featuring", "topic", "vevo",
        "records", "studio", "studios", "channel", "presents", "original", "version"
    )

    private val variantWords = setOf(
        "remix", "lofi", "slowed", "reverb", "sped", "acoustic", "live",
        "cover", "karaoke", "instrumental", "mashup", "unplugged", "dj"
    )

    fun normalizeTitle(raw: String): String =
        raw.lowercase()
            .replace(Regex("\\([^)]*\\)|\\[[^]]*]"), " ")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() && it !in noiseWords }
            .joinToString(" ")
            .trim()

    fun normalizeTokens(raw: String): Set<String> =
        raw.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 && it !in noiseWords }
            .toSet()

    private fun extractVariants(rawTitle: String): Set<String> =
        rawTitle.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it in variantWords }
            .toSet()

    fun isPreviewUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("mp3-preview") ||
            lower.contains("preview.mp3") ||
            lower.contains("p.scdn.co") ||
            lower.contains("audio-ssl.itunes.apple.com") ||
            lower.contains("cdns-preview") ||
            lower.contains("preview=1")
    }

    /**
     * Strict song identity check requiring:
     * 1. Exact or very high normalized title similarity (never loose substring matching)
     * 2. Matching remix/live/lofi/instrumental variant tags
     * 3. Compatible artist tokens (when both sides have non-generic artist names)
     * 4. Duration within 35 seconds (when both durations are known)
     */
    fun isStrictSameSong(a: MusicTrack, b: MusicTrack): Boolean {
        if (a.source == b.source && a.stableKey == b.stableKey) return true

        val ta = normalizeTitle(a.title)
        val tb = normalizeTitle(b.title)
        if (ta.isBlank() || tb.isBlank()) return false

        // Reject remix/lofi/live/cover mismatches immediately
        if (extractVariants(a.title) != extractVariants(b.title)) return false

        val titleCompactA = ta.replace(" ", "")
        val titleCompactB = tb.replace(" ", "")
        val tokensA = normalizeTokens(ta)
        val tokensB = normalizeTokens(tb)

        val titleMatches = if (titleCompactA == titleCompactB) {
            true
        } else if (tokensA.isNotEmpty() && tokensB.isNotEmpty()) {
            val shared = tokensA.intersect(tokensB).size
            val coverageA = shared.toDouble() / tokensA.size
            val coverageB = shared.toDouble() / tokensB.size
            coverageA >= 0.85 && coverageB >= 0.85
        } else {
            false
        }
        if (!titleMatches) return false

        // Duration guard: reject wildly different lengths (e.g. mashups, intros, full albums)
        if (a.durationMs > 0L && b.durationMs > 0L) {
            val diffMs = kotlin.math.abs(a.durationMs - b.durationMs)
            if (diffMs > MAX_DURATION_DRIFT_MS) return false
        }

        // Artist verification: require token overlap unless one side is a generic label
        val genericArtists = setOf("youtube", "artist", "unknown", "unknown artist", "local artist", "audius artist")
        val artA = a.artist.trim().lowercase()
        val artB = b.artist.trim().lowercase()
        if (artA.isNotBlank() && artB.isNotBlank() && artA !in genericArtists && artB !in genericArtists) {
            val aTokens = normalizeTokens(artA)
            val bTokens = normalizeTokens(artB)
            val rawCombinedA = normalizeTitle(a.title) + " " + artA
            val rawCombinedB = normalizeTitle(b.title) + " " + artB
            val overlap = aTokens.intersect(bTokens)
            val crossMentionA = bTokens.any { it.length >= 4 && rawCombinedA.contains(it) }
            val crossMentionB = aTokens.any { it.length >= 4 && rawCombinedB.contains(it) }
            if (overlap.isEmpty() && !crossMentionA && !crossMentionB) {
                return false
            }
        }

        return true
    }

    /**
     * Audits a catalog snapshot for duplicate IDs, missing metadata, preview URLs,
     * and mismatched provider references.
     */
    fun validateCatalog(tracks: List<MusicTrack>): CatalogValidationReport {
        val issues = mutableListOf<CatalogIssue>()
        val seenIds = mutableSetOf<String>()
        var validCount = 0

        tracks.forEach { t ->
            val trackIssues = mutableListOf<String>()
            if (t.stableKey.isBlank()) trackIssues.add("missing_id")
            else if (!seenIds.add(t.stableKey)) trackIssues.add("duplicate_id")
            if (t.title.isBlank()) trackIssues.add("missing_title")
            if (t.artist.isBlank()) trackIssues.add("missing_artist")
            if (t.durationMs in 1L..30_000L && t.source != TrackSource.LOCAL) trackIssues.add("suspicious_short_duration")
            if (!t.directAudioUrl.isNullOrBlank()) {
                if (!t.directAudioUrl.startsWith("https://") && !t.directAudioUrl.startsWith("http://")) {
                    trackIssues.add("invalid_audio_url_scheme")
                }
                if (isPreviewUrl(t.directAudioUrl)) {
                    trackIssues.add("preview_url_forbidden")
                }
            }
            if (t.source == TrackSource.YOUTUBE && t.youtubeVideoId.isNullOrBlank()) {
                trackIssues.add("missing_youtube_video_id")
            }
            if (t.source == TrackSource.SAAVN && t.saavnId.isNullOrBlank() && t.directAudioUrl.isNullOrBlank()) {
                trackIssues.add("missing_saavn_source")
            }
            if (t.source == TrackSource.AUDIUS && t.audiusId.isNullOrBlank() && t.directAudioUrl.isNullOrBlank()) {
                trackIssues.add("missing_audius_source")
            }
            if (t.source != TrackSource.LOCAL && t.artworkUrl.isNotBlank() && !t.artworkUrl.startsWith("https://")) {
                trackIssues.add("non_https_artwork_url")
            }

            if (trackIssues.isEmpty()) {
                validCount++
            } else {
                issues.add(CatalogIssue(t.stableKey, t.title.ifBlank { "(untitled)" }, trackIssues.joinToString(", ")))
            }
        }
        return CatalogValidationReport(
            totalTracks = tracks.size,
            validTracks = validCount,
            issues = issues
        )
    }

    const val MAX_DURATION_DRIFT_MS = 35_000L
}

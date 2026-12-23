package com.example.vybesmusic.data

import com.example.vybesmusic.model.LyricLine
import com.example.vybesmusic.model.LyricsResult
import com.example.vybesmusic.model.MusicTrack
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class LrclibTrackDto(
    val id: Long? = null,
    val trackName: String? = null,
    val artistName: String? = null,
    val duration: Double? = null,
    val plainLyrics: String? = null,
    val syncedLyrics: String? = null
)

interface LrclibRetrofitApi {
    @GET("api/get")
    suspend fun getExact(
        @Query("track_name") trackName: String,
        @Query("artist_name") artistName: String,
        @Query("duration") durationSeconds: Int? = null
    ): LrclibTrackDto

    @GET("api/search")
    suspend fun search(
        @Query("q") query: String
    ): List<LrclibTrackDto>
}

class LrclibClient {
    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("User-Agent", "VYBESMusic/1.0 (Android)")
                    .build()
            )
        }
        .build()

    private val api: LrclibRetrofitApi = Retrofit.Builder()
        .baseUrl("https://lrclib.net/")
        .client(okHttp)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(LrclibRetrofitApi::class.java)

    private val cache = ConcurrentHashMap<String, LyricsResult>()

    suspend fun fetchLyrics(track: MusicTrack, forceRefresh: Boolean = false): LyricsResult =
        withContext(Dispatchers.IO) {
            if (!forceRefresh) {
                cache[track.stableKey]?.let { if (it.syncedLines.isNotEmpty() || it.plainLyrics.isNotBlank()) return@withContext it }
            }

            val cleanTitle = cleanQueryText(track.title)
            val cleanArtist = cleanQueryText(track.artist)
            val durSec = (track.durationMs / 1000L).toInt().takeIf { it in 20..1800 }

            val exact = runCatching {
                api.getExact(cleanTitle, cleanArtist, durSec)
            }.getOrNull()

            val chosen = exact?.takeIf { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }
                ?: runCatching {
                    val candidates = api.search("$cleanTitle $cleanArtist".trim())
                    candidates.firstOrNull { !it.syncedLyrics.isNullOrBlank() }
                        ?: candidates.firstOrNull { !it.plainLyrics.isNullOrBlank() }
                }.getOrNull()
                ?: runCatching {
                    val candidates = api.search(cleanTitle)
                    candidates.firstOrNull { !it.syncedLyrics.isNullOrBlank() }
                        ?: candidates.firstOrNull { !it.plainLyrics.isNullOrBlank() }
                }.getOrNull()

            val result = if (chosen != null) {
                LyricsResult(
                    trackId = track.stableKey,
                    syncedLines = parseLrc(chosen.syncedLyrics.orEmpty()),
                    plainLyrics = chosen.plainLyrics.orEmpty().trim()
                )
            } else {
                LyricsResult(
                    trackId = track.stableKey,
                    error = "No lyrics found for this track."
                )
            }
            cache[track.stableKey] = result
            result
        }

    private fun cleanQueryText(raw: String): String =
        raw.replace(Regex("\\([^)]*(official|video|audio|lyrics|hd|4k|remix)[^)]*\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\[[^]]*(official|video|audio|lyrics|hd|4k)[^]]*]", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+-\\s+.*(topic|vevo).*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\b(official|video|audio|lyrics|music video|full song)\\b", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")
            .trim()

    companion object {
        private val LRC_REGEX = Regex("\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?](.*)")

        fun parseLrc(lrc: String): List<LyricLine> {
            if (lrc.isBlank()) return emptyList()
            return lrc.lineSequence()
                .mapNotNull { line ->
                    val match = LRC_REGEX.find(line.trim()) ?: return@mapNotNull null
                    val min = match.groupValues[1].toLongOrNull() ?: return@mapNotNull null
                    val sec = match.groupValues[2].toLongOrNull() ?: return@mapNotNull null
                    val fracStr = match.groupValues[3]
                    val ms = when (fracStr.length) {
                        0 -> 0L
                        1 -> fracStr.toLongOrNull()?.times(100L) ?: 0L
                        2 -> fracStr.toLongOrNull()?.times(10L) ?: 0L
                        else -> fracStr.take(3).toLongOrNull() ?: 0L
                    }
                    val text = match.groupValues[4].trim()
                    if (text.isEmpty()) return@mapNotNull null
                    LyricLine(timestampMs = (min * 60L + sec) * 1000L + ms, text = text)
                }
                .sortedBy { it.timestampMs }
                .toList()
        }
    }
}

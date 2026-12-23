package com.example.music

import com.example.data.model.LyricLine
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
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class LrclibResponseDto(
    val id: Long = 0L,
    val trackName: String? = null,
    val artistName: String? = null,
    val albumName: String? = null,
    val duration: Double? = null,
    val instrumental: Boolean = false,
    val plainLyrics: String? = null,
    val syncedLyrics: String? = null
)

interface LrclibRetrofitApi {
    @GET("api/get")
    suspend fun getLyrics(
        @Query("track_name") trackName: String,
        @Query("artist_name") artistName: String,
        @Query("duration") durationSeconds: Int? = null
    ): LrclibResponseDto

    @GET("api/search")
    suspend fun searchLyrics(
        @Query("q") query: String
    ): List<LrclibResponseDto>
}

data class LyricsPayload(
    val syncedLines: List<LyricLine>,
    val plainLyrics: String,
    val instrumental: Boolean = false
)

class LrclibService {
    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("User-Agent", "VYBES Android/1.0 (social music streaming)")
                .build()
            chain.proceed(request)
        }
        .build()

    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val api: LrclibRetrofitApi = Retrofit.Builder()
        .baseUrl("https://lrclib.net/")
        .client(okHttp)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(LrclibRetrofitApi::class.java)

    suspend fun fetchLyrics(title: String, artist: String, durationMs: Long): Result<LyricsPayload> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanedTitle = cleanTrackTitle(title)
                val durationSec = (durationMs / 1000L).toInt().takeIf { it > 0 }
                val direct = try {
                    api.getLyrics(cleanedTitle, artist.trim(), durationSec)
                } catch (_: Exception) {
                    null
                }
                val match = direct?.takeIf { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() || it.instrumental }
                    ?: run {
                        val candidates = api.searchLyrics("$cleanedTitle ${artist.trim()}")
                        candidates.firstOrNull { !it.syncedLyrics.isNullOrBlank() }
                            ?: candidates.firstOrNull { !it.plainLyrics.isNullOrBlank() }
                    }
                    ?: error("Lyrics not available for this track")

                val synced = match.syncedLyrics?.let { parseLrc(it) }.orEmpty()
                val plain = match.plainLyrics.orEmpty()
                LyricsPayload(syncedLines = synced, plainLyrics = plain, instrumental = match.instrumental)
            }
        }

    private fun cleanTrackTitle(title: String): String =
        title.replace(Regex("\\s*\\((feat|ft|prod|remix|official).*?\\)", RegexOption.IGNORE_CASE), "")
            .trim()
            .ifBlank { title.trim() }

    companion object {
        private val LRC_LINE_REGEX = Regex("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?](.*)")

        fun parseLrc(raw: String): List<LyricLine> {
            val result = mutableListOf<LyricLine>()
            raw.lineSequence().forEach { line ->
                val matches = LRC_LINE_REGEX.findAll(line).toList()
                if (matches.isEmpty()) return@forEach
                val text = matches.last().groupValues[4].trim()
                if (text.isEmpty()) return@forEach
                matches.forEach { m ->
                    val min = m.groupValues[1].toLongOrNull() ?: 0L
                    val sec = m.groupValues[2].toLongOrNull() ?: 0L
                    val fracStr = m.groupValues[3]
                    val ms = when (fracStr.length) {
                        1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                        2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                        3 -> fracStr.toLongOrNull() ?: 0L
                        else -> 0L
                    }
                    result.add(LyricLine(timestampMs = min * 60_000L + sec * 1_000L + ms, text = text))
                }
            }
            return result.sortedBy { it.timestampMs }
        }
    }
}

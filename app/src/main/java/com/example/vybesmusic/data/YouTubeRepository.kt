package com.example.vybesmusic.data

import android.util.Base64
import com.example.BuildConfig
import com.example.vybesmusic.model.MoodChip
import com.example.vybesmusic.model.MusicTrack
import com.example.vybesmusic.model.TrackSource
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

@JsonClass(generateAdapter = true)
data class YtV3SearchResponse(val items: List<YtV3Item> = emptyList())

@JsonClass(generateAdapter = true)
data class YtV3Item(val id: YtV3Id? = null, val snippet: YtV3Snippet? = null)

@JsonClass(generateAdapter = true)
data class YtV3Id(val videoId: String? = null)

@JsonClass(generateAdapter = true)
data class YtV3Snippet(
    val title: String? = null,
    val channelTitle: String? = null,
    val thumbnails: YtV3Thumbs? = null
)

@JsonClass(generateAdapter = true)
data class YtV3Thumbs(val high: YtV3Thumb? = null, val medium: YtV3Thumb? = null, val default: YtV3Thumb? = null)

@JsonClass(generateAdapter = true)
data class YtV3Thumb(val url: String? = null)

interface YouTubeDataV3Api {
    @GET("youtube/v3/search")
    suspend fun search(
        @Query("part") part: String = "snippet",
        @Query("type") type: String = "video",
        @Query("videoCategoryId") categoryId: String = "10",
        @Query("maxResults") maxResults: Int = 20,
        @Query("q") query: String,
        @Query("key") apiKey: String
    ): YtV3SearchResponse
}

data class ResolvedStream(
    val url: String,
    val sourceLabel: String,
    val isLocalFile: Boolean = false
)

private data class CachedStream(val stream: ResolvedStream, val expiresAtMs: Long)

/**
 * Multi-source full-length music search and stream resolver for VYBES Music.
 * Guarantees full-length audio playback by rejecting known 30-second preview URLs.
 */
class YouTubeRepository {

    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(14, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .build()
            )
        }
        .build()

    private val ytV3Api: YouTubeDataV3Api = Retrofit.Builder()
        .baseUrl("https://www.googleapis.com/")
        .client(httpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(YouTubeDataV3Api::class.java)

    private val searchCache = ConcurrentHashMap<String, List<MusicTrack>>()
    private val streamCache = ConcurrentHashMap<String, CachedStream>()
    private val queryRotation = AtomicInteger(0)

    private val saavnMirrors = listOf(
        "https://saavn.dev",
        "https://jiosaavn-api-privatecvc2.vercel.app"
    )

    private val pipedInstances = listOf(
        "https://pipedapi.kavin.rocks",
        "https://pipedapi.adminforge.de",
        "https://api.piped.yt"
    )

    private val invidiousInstances = listOf(
        "https://inv.nadeko.net",
        "https://invidious.nerdvpn.de",
        "https://yewtu.be"
    )

    private val discoverySeeds = listOf(
        "trending hindi english hits 2026",
        "arijit singh top songs",
        "the weeknd popular tracks",
        "ap dhillon punjabi hits",
        "lofi chill study beats",
        "electronic synthwave full track",
        "global viral pop songs",
        "pawan singh superhit songs"
    )

    suspend fun searchMusic(query: String, bypassCache: Boolean = false): List<MusicTrack> =
        withContext(Dispatchers.IO) {
            val cleanQuery = query.trim()
            if (cleanQuery.isEmpty()) return@withContext emptyList()
            val cacheKey = cleanQuery.lowercase()
            if (!bypassCache) {
                searchCache[cacheKey]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
            }

            val apiKey = BuildConfig.YT_API_KEY.trim()
            val merged = coroutineScope {
                val ytDeferred = async {
                    withTimeoutOrNull(7500L) {
                        if (apiKey.isNotEmpty()) {
                            searchYouTubeV3(cleanQuery, apiKey).ifEmpty { searchYouTubeInnerTube(cleanQuery) }
                        } else {
                            searchYouTubeInnerTube(cleanQuery)
                        }
                    }.orEmpty()
                }
                val saavnDeferred = async {
                    withTimeoutOrNull(6500L) { searchJioSaavn(cleanQuery) }.orEmpty()
                }
                val ytList = ytDeferred.await()
                val saavnList = saavnDeferred.await()

                val combined = mergeAndAttachStreams(ytList, saavnList)
                combined.ifEmpty {
                    withTimeoutOrNull(6500L) { searchAudius(cleanQuery) }.orEmpty()
                }
            }

            if (merged.isNotEmpty()) {
                searchCache[cacheKey] = merged
            }
            merged
        }

    suspend fun loadQuickPicks(history: List<MusicTrack>, likes: List<MusicTrack>, refresh: Boolean): List<MusicTrack> {
        val seed = buildPersonalizedQuery(history, likes, fallbackRotate = true)
        return searchMusic(seed, bypassCache = refresh).take(18)
    }

    suspend fun loadMadeForYou(history: List<MusicTrack>, likes: List<MusicTrack>, refresh: Boolean): List<MusicTrack> {
        val artist = (likes + history).map { it.artist }.filter { it.isNotBlank() && it != "Local Artist" }.distinct().randomOrNull()
        val query = if (artist != null) "$artist mix songs" else "top global hits playlist"
        return searchMusic(query, bypassCache = refresh).take(12)
    }

    suspend fun loadMoodFeed(mood: MoodChip, refresh: Boolean): List<MusicTrack> =
        searchMusic(mood.query, bypassCache = refresh).take(20)

    suspend fun loadNewMusicVideos(refresh: Boolean): List<MusicTrack> =
        searchMusic("new official music video 2026", bypassCache = refresh)
            .map { it.copy(isMusicVideo = true) }
            .take(12)

    suspend fun loadRadioTracks(seedTrack: MusicTrack, existingKeys: Set<String>): List<MusicTrack> {
        val q = "${seedTrack.artist} ${seedTrack.title.take(28)} mix songs".trim()
        val results = searchMusic(q, bypassCache = false)
            .ifEmpty { searchMusic(seedTrack.artist.ifBlank { "trending hits" }, bypassCache = false) }
        return results.filterNot { existingKeys.contains(it.stableKey) }.take(15)
    }

    /**
     * Finds an alternate embeddable Official Audio / Topic / Lyrics YouTube videoId
     * when the primary video triggers embed errors 101 / 150 / 152 / 153.
     */
    suspend fun findAlternateVideoId(track: MusicTrack): String? = withContext(Dispatchers.IO) {
        val q = "${track.title} ${track.artist} official audio lyrics"
        val candidates = withTimeoutOrNull(6500L) { searchYouTubeInnerTube(q) }.orEmpty()
        candidates.firstOrNull {
            !it.youtubeVideoId.isNullOrBlank() && it.youtubeVideoId != track.youtubeVideoId
        }?.youtubeVideoId
    }

    /**
     * Concurrent full-length audio stream resolver with TTL cache and preview rejection.
     */
    suspend fun resolveFullAudioStream(track: MusicTrack, forceRefresh: Boolean = false): ResolvedStream? =
        withContext(Dispatchers.IO) {
            // 1. Direct local content URI (instant)
            if (!track.localContentUri.isNullOrBlank()) {
                return@withContext ResolvedStream(track.localContentUri, "Device Audio", isLocalFile = true)
            }

            // 2. Cache check
            val cacheKey = track.stableKey
            if (!forceRefresh) {
                streamCache[cacheKey]?.let { entry ->
                    if (entry.expiresAtMs > System.currentTimeMillis() && !isPreviewUrl(entry.stream.url)) {
                        return@withContext entry.stream
                    }
                }
            }

            // Direct already-attached safe full-length URL
            if (!forceRefresh && !track.directAudioUrl.isNullOrBlank() && !isPreviewUrl(track.directAudioUrl)) {
                val res = ResolvedStream(track.directAudioUrl, track.source.label)
                cacheStream(cacheKey, res)
                return@withContext res
            }

            // 3. Direct JioSaavn ID lookup if present
            if (!track.saavnId.isNullOrBlank()) {
                val saavnUrl = withTimeoutOrNull(5000L) { resolveJioSaavnById(track.saavnId) }
                if (!saavnUrl.isNullOrBlank() && !isPreviewUrl(saavnUrl)) {
                    val res = ResolvedStream(saavnUrl, "Full Audio (320k)")
                    cacheStream(cacheKey, res)
                    return@withContext res
                }
            }

            // 4. Direct Audius ID if track originated from Audius
            if (!track.audiusId.isNullOrBlank()) {
                val audiusUrl = "https://api.audius.co/v1/tracks/${encode(track.audiusId)}/stream?app_name=VYBES"
                val res = ResolvedStream(audiusUrl, "Audius Full Track")
                cacheStream(cacheKey, res)
                return@withContext res
            }

            // 5. Race YouTube InnerTube direct audio vs strictly verified JioSaavn match concurrently
            val primaryWin = coroutineScope {
                val jobs = mutableListOf(
                    async {
                        withTimeoutOrNull(6500L) {
                            val cleanQ = "${track.title} ${track.artist}".trim()
                            val hit = searchJioSaavn(cleanQ).firstOrNull { candidate ->
                                !candidate.directAudioUrl.isNullOrBlank() &&
                                    !isPreviewUrl(candidate.directAudioUrl) &&
                                    TrackMatchValidator.isStrictSameSong(track, candidate)
                            }
                            hit?.directAudioUrl?.let { ResolvedStream(it, "Full Audio") }
                        }
                    }
                )
                if (!track.youtubeVideoId.isNullOrBlank()) {
                    jobs.add(async {
                        withTimeoutOrNull(6500L) {
                            extractInnerTubeAudioUrl(track.youtubeVideoId)?.let { ResolvedStream(it, "YouTube Audio") }
                        }
                    })
                }
                firstNonNull(jobs)
            }
            if (primaryWin != null) {
                cacheStream(cacheKey, primaryWin)
                return@withContext primaryWin
            }

            // 6. Parallel fallback to Piped + Invidious audio instances
            if (!track.youtubeVideoId.isNullOrBlank()) {
                val fallbackWin = coroutineScope {
                    val jobs = pipedInstances.map { base ->
                        async { withTimeoutOrNull(6000L) { extractPipedAudio(base, track.youtubeVideoId) } }
                    } + invidiousInstances.map { base ->
                        async { withTimeoutOrNull(6000L) { extractInvidiousAudio(base, track.youtubeVideoId) } }
                    }
                    firstNonNull(jobs)
                }
                if (fallbackWin != null) {
                    cacheStream(cacheKey, fallbackWin)
                    return@withContext fallbackWin
                }
            }

            // 7. Audius full-track fallback — ONLY accept a strictly verified matching song
            val audiusHit = withTimeoutOrNull(6000L) {
                searchAudius("${track.title} ${track.artist}".trim()).firstOrNull { candidate ->
                    !candidate.directAudioUrl.isNullOrBlank() &&
                        !isPreviewUrl(candidate.directAudioUrl) &&
                        TrackMatchValidator.isStrictSameSong(track, candidate)
                }
            }
            if (audiusHit?.directAudioUrl != null && !isPreviewUrl(audiusHit.directAudioUrl)) {
                val res = ResolvedStream(audiusHit.directAudioUrl, "Audius Full Track")
                cacheStream(cacheKey, res)
                return@withContext res
            }

            null
        }

    private suspend fun <T : Any> firstNonNull(deferreds: List<kotlinx.coroutines.Deferred<T?>>): T? = coroutineScope {
        val pending = deferreds.toMutableList()
        while (pending.isNotEmpty()) {
            val winner = select<Pair<kotlinx.coroutines.Deferred<T?>, T?>> {
                pending.forEach { d ->
                    d.onAwait { value -> d to value }
                }
            }
            pending.remove(winner.first)
            if (winner.second != null) {
                pending.forEach { it.cancel() }
                return@coroutineScope winner.second
            }
        }
        null
    }

    private fun cacheStream(key: String, stream: ResolvedStream) {
        val ttlMs = 20L * 60L * 1000L
        streamCache[key] = CachedStream(stream, System.currentTimeMillis() + ttlMs)
    }

    private fun buildPersonalizedQuery(history: List<MusicTrack>, likes: List<MusicTrack>, fallbackRotate: Boolean): String {
        val pool = (likes.take(6) + history.take(10)).mapNotNull { t ->
            t.artist.takeIf { it.isNotBlank() && it != "Local Artist" && it != "Unknown Artist" }
        }.distinct()
        return if (pool.isNotEmpty()) {
            val idx = queryRotation.getAndIncrement() % pool.size
            "${pool[idx]} songs"
        } else if (fallbackRotate) {
            val idx = queryRotation.getAndIncrement() % discoverySeeds.size
            discoverySeeds[idx]
        } else {
            discoverySeeds.first()
        }
    }

    private fun mergeAndAttachStreams(ytList: List<MusicTrack>, saavnList: List<MusicTrack>): List<MusicTrack> {
        val result = mutableListOf<MusicTrack>()
        val seenIds = mutableSetOf<String>()
        val matchedSaavnIds = mutableSetOf<String>()

        ytList.forEach { yt ->
            if (!seenIds.add(yt.stableKey)) return@forEach
            val match = saavnList.firstOrNull {
                !it.saavnId.isNullOrBlank() &&
                    it.saavnId !in matchedSaavnIds &&
                    TrackMatchValidator.isStrictSameSong(yt, it)
            }
            val enriched = if (match != null && !match.directAudioUrl.isNullOrBlank() && !isPreviewUrl(match.directAudioUrl)) {
                match.saavnId?.let { matchedSaavnIds.add(it) }
                yt.copy(
                    directAudioUrl = match.directAudioUrl,
                    saavnId = match.saavnId,
                    durationMs = if (yt.durationMs > 0L) yt.durationMs else match.durationMs,
                    artworkUrl = yt.artworkUrl.ifBlank { match.artworkUrl }
                )
            } else {
                // Keep pure YouTube metadata so it resolves strictly to its own videoId stream
                yt
            }
            result.add(enriched)
        }

        saavnList.forEach { sv ->
            if (sv.saavnId != null && sv.saavnId in matchedSaavnIds) return@forEach
            if (!seenIds.add(sv.stableKey)) return@forEach
            result.add(sv)
        }
        return result
    }

    private suspend fun searchYouTubeV3(query: String, apiKey: String): List<MusicTrack> =
        runCatching {
            val resp = ytV3Api.search(query = query, apiKey = apiKey)
            resp.items.mapNotNull { item ->
                val vid = item.id?.videoId ?: return@mapNotNull null
                val sn = item.snippet ?: return@mapNotNull null
                val thumb = sn.thumbnails?.high?.url ?: sn.thumbnails?.medium?.url ?: sn.thumbnails?.default?.url ?: ""
                MusicTrack(
                    id = "yt_$vid",
                    title = htmlUnescape(sn.title.orEmpty()),
                    artist = htmlUnescape(sn.channelTitle.orEmpty().ifBlank { "YouTube" }),
                    artworkUrl = thumb,
                    source = TrackSource.YOUTUBE,
                    youtubeVideoId = vid
                )
            }
        }.getOrDefault(emptyList())

    private fun searchYouTubeInnerTube(query: String): List<MusicTrack> {
        val payload = JSONObject().apply {
            put("query", query)
            put("params", "EgWKAQIIAWoMEAMQBBAJEAoQBRAV") // music/video bias
            put(
                "context",
                JSONObject().put(
                    "client",
                    JSONObject()
                        .put("clientName", "WEB")
                        .put("clientVersion", "2.20250101.00.00")
                        .put("hl", "en")
                        .put("gl", "US")
                )
            )
        }
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val raw = resp.body?.string() ?: return emptyList()
                parseInnerTubeSearch(raw)
            }
        }.getOrDefault(emptyList())
    }

    private fun parseInnerTubeSearch(jsonStr: String): List<MusicTrack> {
        val tracks = mutableListOf<MusicTrack>()
        val root = JSONObject(jsonStr)
        val contents = root
            .optJSONObject("contents")
            ?.optJSONObject("twoColumnSearchResultsRenderer")
            ?.optJSONObject("primaryContents")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents") ?: return emptyList()

        for (i in 0 until contents.length()) {
            val items = contents.optJSONObject(i)
                ?.optJSONObject("itemSectionRenderer")
                ?.optJSONArray("contents") ?: continue
            for (j in 0 until items.length()) {
                val vr = items.optJSONObject(j)?.optJSONObject("videoRenderer") ?: continue
                val vid = vr.optString("videoId").takeIf { it.isNotBlank() } ?: continue
                val title = readRuns(vr.optJSONObject("title")).ifBlank { continue }
                val artist = readRuns(vr.optJSONObject("ownerText"))
                    .ifBlank { readRuns(vr.optJSONObject("shortBylineText")) }
                    .replace(" - Topic", "")
                    .ifBlank { "YouTube" }
                val durText = vr.optJSONObject("lengthText")?.optString("simpleText").orEmpty()
                val durationMs = parseDurationText(durText)
                // Skip very short clips (< 45s) unless duration unknown
                if (durationMs in 1L..44_999L) continue
                val thumbs = vr.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                val artUrl = thumbs?.optJSONObject(thumbs.length() - 1)?.optString("url")
                    ?.let { if (it.startsWith("//")) "https:$it" else it }
                    ?: "https://i.ytimg.com/vi/$vid/hqdefault.jpg"
                tracks.add(
                    MusicTrack(
                        id = "yt_$vid",
                        title = title,
                        artist = artist,
                        artworkUrl = artUrl,
                        durationMs = durationMs,
                        source = TrackSource.YOUTUBE,
                        youtubeVideoId = vid
                    )
                )
                if (tracks.size >= 22) return tracks
            }
        }
        return tracks
    }

    private fun readRuns(obj: JSONObject?): String {
        if (obj == null) return ""
        val simple = obj.optString("simpleText")
        if (simple.isNotBlank()) return simple
        val runs = obj.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
        }
        return sb.toString().trim()
    }

    private fun parseDurationText(text: String): Long {
        if (text.isBlank()) return 0L
        val parts = text.trim().split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60L + parts[1]) * 1000L
            3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
            else -> 0L
        }
    }

    private fun extractInnerTubeAudioUrl(videoId: String): String? {
        val payload = JSONObject().apply {
            put("videoId", videoId)
            put(
                "context",
                JSONObject().put(
                    "client",
                    JSONObject()
                        .put("clientName", "ANDROID")
                        .put("clientVersion", "19.09.37")
                        .put("androidSdkVersion", 30)
                        .put("hl", "en")
                        .put("gl", "US")
                )
            )
        }
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .header("User-Agent", "com.google.android.youtube/19.09.37 (Linux; U; Android 11) gzip")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val root = JSONObject(resp.body?.string() ?: return null)
                val streaming = root.optJSONObject("streamingData") ?: return null
                val adaptive = streaming.optJSONArray("adaptiveFormats") ?: return null
                var bestUrl: String? = null
                var bestBitrate = 0
                for (i in 0 until adaptive.length()) {
                    val fmt = adaptive.optJSONObject(i) ?: continue
                    val mime = fmt.optString("mimeType")
                    val url = fmt.optString("url").takeIf { it.startsWith("https://") } ?: continue
                    if (mime.startsWith("audio/mp4") || mime.startsWith("audio/webm")) {
                        val bitrate = fmt.optInt("bitrate", 0)
                        // Prefer m4a for broad MediaPlayer compatibility
                        val score = if (mime.startsWith("audio/mp4")) bitrate + 100_000 else bitrate
                        if (score > bestBitrate && !isPreviewUrl(url)) {
                            bestBitrate = score
                            bestUrl = url
                        }
                    }
                }
                bestUrl
            }
        }.getOrNull()
    }

    private fun extractPipedAudio(baseUrl: String, videoId: String): ResolvedStream? {
        val req = Request.Builder().url("$baseUrl/streams/$videoId").build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val obj = JSONObject(resp.body?.string() ?: return null)
                val streams = obj.optJSONArray("audioStreams") ?: return null
                var bestUrl: String? = null
                var bestScore = 0
                for (i in 0 until streams.length()) {
                    val s = streams.optJSONObject(i) ?: continue
                    val url = s.optString("url").takeIf { it.startsWith("https://") } ?: continue
                    val mime = s.optString("mimeType")
                    val br = s.optInt("bitrate", 0)
                    val score = if (mime.contains("mp4") || mime.contains("m4a")) br + 100_000 else br
                    if (score > bestScore && !isPreviewUrl(url)) {
                        bestScore = score
                        bestUrl = url
                    }
                }
                bestUrl?.let { ResolvedStream(it, "Piped Full Audio") }
            }
        }.getOrNull()
    }

    private fun extractInvidiousAudio(baseUrl: String, videoId: String): ResolvedStream? {
        val req = Request.Builder().url("$baseUrl/api/v1/videos/$videoId").build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val obj = JSONObject(resp.body?.string() ?: return null)
                val formats = obj.optJSONArray("adaptiveFormats") ?: return null
                var bestUrl: String? = null
                var bestScore = 0
                for (i in 0 until formats.length()) {
                    val f = formats.optJSONObject(i) ?: continue
                    val type = f.optString("type")
                    val url = f.optString("url").takeIf { it.startsWith("https://") } ?: continue
                    if (type.startsWith("audio/")) {
                        val br = f.optString("bitrate").toIntOrNull() ?: 0
                        val score = if (type.contains("mp4")) br + 100_000 else br
                        if (score > bestScore && !isPreviewUrl(url)) {
                            bestScore = score
                            bestUrl = url
                        }
                    }
                }
                bestUrl?.let { ResolvedStream(it, "Invidious Full Audio") }
            }
        }.getOrNull()
    }

    private fun searchJioSaavn(query: String): List<MusicTrack> {
        val enc = encode(query)
        // Mirror API search
        for (mirror in saavnMirrors) {
            val req = Request.Builder().url("$mirror/api/search/songs?query=$enc&limit=18").build()
            val list = runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val root = JSONObject(resp.body?.string() ?: return@use emptyList())
                    val results = root.optJSONObject("data")?.optJSONArray("results") ?: return@use emptyList()
                    parseSaavnMirrorSongs(results)
                }
            }.getOrDefault(emptyList())
            if (list.isNotEmpty()) return list
        }

        // Direct official public JSON search endpoint fallback with DES media URL decryption
        val directReq = Request.Builder()
            .url("https://www.jiosaavn.com/api.php?__call=search.getResults&q=$enc&_format=json&_marker=0&cc=in&includeMetaTags=1&n=18&p=1")
            .build()
        return runCatching {
            httpClient.newCall(directReq).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val root = JSONObject(resp.body?.string() ?: return emptyList())
                val arr = root.optJSONArray("results") ?: return emptyList()
                parseSaavnDirectSongs(arr)
            }
        }.getOrDefault(emptyList())
    }

    private fun resolveJioSaavnById(saavnId: String): String? {
        for (mirror in saavnMirrors) {
            val req = Request.Builder().url("$mirror/api/songs/${encode(saavnId)}").build()
            val found = runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val root = JSONObject(resp.body?.string() ?: return@use null)
                    val first = root.optJSONArray("data")?.optJSONObject(0) ?: return@use null
                    pickBestDownloadUrl(first.optJSONArray("downloadUrl"))
                }
            }.getOrNull()
            if (!found.isNullOrBlank()) return found
        }
        val directReq = Request.Builder()
            .url("https://www.jiosaavn.com/api.php?__call=song.getDetails&pids=${encode(saavnId)}&_format=json")
            .build()
        return runCatching {
            httpClient.newCall(directReq).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val root = JSONObject(resp.body?.string() ?: return null)
                val obj = root.optJSONObject(saavnId) ?: return null
                val encUrl = obj.optString("encrypted_media_url").takeIf { it.isNotBlank() } ?: return null
                decryptSaavnMediaUrl(encUrl)
            }
        }.getOrNull()
    }

    private fun parseSaavnMirrorSongs(arr: JSONArray): List<MusicTrack> = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
            val title = htmlUnescape(o.optString("name"))
            if (title.isBlank()) continue
            val primaryArtists = o.optJSONObject("artists")?.optJSONArray("primary")
            val artist = buildString {
                if (primaryArtists != null) {
                    for (k in 0 until minOf(primaryArtists.length(), 2)) {
                        val n = primaryArtists.optJSONObject(k)?.optString("name").orEmpty()
                        if (n.isNotBlank()) {
                            if (isNotEmpty()) append(", ")
                            append(htmlUnescape(n))
                        }
                    }
                }
            }.ifBlank { htmlUnescape(o.optString("label", "Artist")) }
            val album = htmlUnescape(o.optJSONObject("album")?.optString("name").orEmpty())
            val durationMs = o.optLong("duration", 0L) * 1000L
            if (durationMs in 1L..40_000L) continue
            val imgs = o.optJSONArray("image")
            val artUrl = imgs?.optJSONObject(imgs.length() - 1)?.optString("url").orEmpty()
            val streamUrl = pickBestDownloadUrl(o.optJSONArray("downloadUrl"))
            add(
                MusicTrack(
                    id = "saavn_$id",
                    title = title,
                    artist = artist,
                    album = album,
                    artworkUrl = artUrl,
                    durationMs = durationMs,
                    source = TrackSource.SAAVN,
                    saavnId = id,
                    directAudioUrl = streamUrl?.takeUnless { isPreviewUrl(it) }
                )
            )
        }
    }

    private fun parseSaavnDirectSongs(arr: JSONArray): List<MusicTrack> = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
            val title = htmlUnescape(o.optString("song").ifBlank { o.optString("title") })
            if (title.isBlank()) continue
            val more = o.optJSONObject("more_info")
            val artist = htmlUnescape(
                o.optString("primary_artists")
                    .ifBlank { more?.optString("music").orEmpty() }
                    .ifBlank { o.optString("subtitle") }
            )
            val durSec = o.optString("duration").toLongOrNull() ?: more?.optString("duration")?.toLongOrNull() ?: 0L
            val durationMs = durSec * 1000L
            if (durationMs in 1L..40_000L) continue
            val img = o.optString("image").replace("150x150", "500x500").replace("http://", "https://")
            val encMedia = more?.optString("encrypted_media_url").orEmpty().ifBlank { o.optString("encrypted_media_url") }
            val decrypted = encMedia.takeIf { it.isNotBlank() }?.let { decryptSaavnMediaUrl(it) }
            add(
                MusicTrack(
                    id = "saavn_$id",
                    title = title,
                    artist = artist.ifBlank { "Artist" },
                    album = htmlUnescape(o.optString("album")),
                    artworkUrl = img,
                    durationMs = durationMs,
                    source = TrackSource.SAAVN,
                    saavnId = id,
                    directAudioUrl = decrypted?.takeUnless { isPreviewUrl(it) }
                )
            )
        }
    }

    private fun pickBestDownloadUrl(arr: JSONArray?): String? {
        if (arr == null || arr.length() == 0) return null
        val preferredOrder = listOf("320kbps", "160kbps", "96kbps", "48kbps")
        for (q in preferredOrder) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("quality") == q) {
                    val u = o.optString("url").ifBlank { o.optString("link") }
                    if (u.startsWith("https://")) return u
                }
            }
        }
        val last = arr.optJSONObject(arr.length() - 1) ?: return null
        return last.optString("url").ifBlank { last.optString("link") }.takeIf { it.startsWith("https://") }
    }

    /** Decrypts JioSaavn DES-ECB media URL into a full-length 320kbps/160kbps HTTPS stream URL. */
    private fun decryptSaavnMediaUrl(encryptedBase64: String): String? = runCatching {
        val keyBytes = "38346591".toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "DES"))
        val decoded = Base64.decode(encryptedBase64.trim(), Base64.DEFAULT)
        val plain = String(cipher.doFinal(decoded), Charsets.UTF_8)
        val upgraded = plain
            .replace("http://", "https://")
            .replace("_96.mp4", "_320.mp4")
            .replace("_160.mp4", "_320.mp4")
        upgraded.takeIf { it.startsWith("https://") }
    }.getOrNull()

    private fun searchAudius(query: String): List<MusicTrack> {
        val req = Request.Builder()
            .url("https://api.audius.co/v1/tracks/search?query=${encode(query)}&app_name=VYBES&limit=18")
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val arr = JSONObject(resp.body?.string() ?: return emptyList()).optJSONArray("data") ?: return emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                        val title = o.optString("title").takeIf { it.isNotBlank() } ?: continue
                        val user = o.optJSONObject("user")
                        val artist = user?.optString("name").orEmpty().ifBlank { "Audius Artist" }
                        val durMs = o.optLong("duration", 0L) * 1000L
                        val art = o.optJSONObject("artwork")
                        val artUrl = art?.optString("480x480").orEmpty()
                            .ifBlank { art?.optString("150x150").orEmpty() }
                            .replace("http://", "https://")
                        val streamUrl = "https://api.audius.co/v1/tracks/${encode(id)}/stream?app_name=VYBES"
                        add(
                            MusicTrack(
                                id = "audius_$id",
                                title = title,
                                artist = artist,
                                album = o.optString("genre"),
                                artworkUrl = artUrl,
                                durationMs = durMs,
                                source = TrackSource.AUDIUS,
                                audiusId = id,
                                directAudioUrl = streamUrl
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun isPreviewUrl(url: String): Boolean = TrackMatchValidator.isPreviewUrl(url)

    private fun encode(v: String): String = URLEncoder.encode(v, "UTF-8")

    private fun htmlUnescape(input: String): String =
        input.replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
}

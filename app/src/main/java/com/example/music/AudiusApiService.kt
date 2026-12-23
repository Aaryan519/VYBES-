package com.example.music

import com.example.data.model.ArtistSummary
import com.example.data.model.VybesTrack
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class AudiusTrackListResponse(
    val data: List<AudiusTrackDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class AudiusArtistListResponse(
    val data: List<AudiusUserDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class AudiusTrackDto(
    val id: String = "",
    val title: String = "",
    val genre: String? = null,
    val mood: String? = null,
    val duration: Long = 0L,
    @Json(name = "play_count") val playCount: Long = 0L,
    @Json(name = "is_downloadable") val isDownloadable: Boolean = false,
    @Json(name = "is_streamable") val isStreamable: Boolean = true,
    val artwork: AudiusArtworkDto? = null,
    val user: AudiusUserDto? = null
)

@JsonClass(generateAdapter = true)
data class AudiusArtworkDto(
    @Json(name = "150x150") val small: String? = null,
    @Json(name = "480x480") val medium: String? = null,
    @Json(name = "1000x1000") val large: String? = null
)

@JsonClass(generateAdapter = true)
data class AudiusUserDto(
    val id: String = "",
    val name: String = "",
    val handle: String = "",
    @Json(name = "follower_count") val followerCount: Long = 0L,
    @Json(name = "track_count") val trackCount: Int = 0,
    @Json(name = "is_verified") val isVerified: Boolean = false,
    @Json(name = "profile_picture") val profilePicture: AudiusArtworkDto? = null
)

interface AudiusRetrofitApi {
    @GET("v1/tracks/trending")
    suspend fun getTrendingTracks(
        @Query("app_name") appName: String = APP_NAME,
        @Query("genre") genre: String? = null,
        @Query("time") time: String = "week",
        @Query("limit") limit: Int = 25
    ): AudiusTrackListResponse

    @GET("v1/tracks/trending/underground")
    suspend fun getUndergroundTracks(
        @Query("app_name") appName: String = APP_NAME,
        @Query("limit") limit: Int = 20
    ): AudiusTrackListResponse

    @GET("v1/tracks/search")
    suspend fun searchTracks(
        @Query("query") query: String,
        @Query("app_name") appName: String = APP_NAME,
        @Query("limit") limit: Int = 25
    ): AudiusTrackListResponse

    @GET("v1/users/search")
    suspend fun searchUsers(
        @Query("query") query: String,
        @Query("app_name") appName: String = APP_NAME,
        @Query("limit") limit: Int = 15
    ): AudiusArtistListResponse

    @GET("v1/users/{userId}/tracks")
    suspend fun getArtistTracks(
        @Path("userId") userId: String,
        @Query("app_name") appName: String = APP_NAME,
        @Query("limit") limit: Int = 20
    ): AudiusTrackListResponse

    companion object {
        const val APP_NAME = "VYBES"
        const val BASE_URL = "https://api.audius.co/"
    }
}

class AudiusMusicProvider {
    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val api: AudiusRetrofitApi = Retrofit.Builder()
        .baseUrl(AudiusRetrofitApi.BASE_URL)
        .client(okHttp)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(AudiusRetrofitApi::class.java)

    suspend fun getTrending(genre: String? = null, time: String = "week", limit: Int = 25): Result<List<VybesTrack>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeGenre = genre?.takeIf { it.isNotBlank() && it != "All" }
                api.getTrendingTracks(genre = safeGenre, time = time, limit = limit)
                    .data
                    .mapNotNull { it.toVybesTrackOrNull() }
            }
        }

    suspend fun getNewReleases(limit: Int = 20): Result<List<VybesTrack>> =
        withContext(Dispatchers.IO) {
            runCatching {
                api.getUndergroundTracks(limit = limit)
                    .data
                    .mapNotNull { it.toVybesTrackOrNull() }
            }
        }

    suspend fun getRecommended(limit: Int = 20): Result<List<VybesTrack>> =
        withContext(Dispatchers.IO) {
            runCatching {
                api.getTrendingTracks(time = "month", limit = limit)
                    .data
                    .mapNotNull { it.toVybesTrackOrNull() }
                    .shuffled()
            }
        }

    suspend fun searchTracks(query: String, limit: Int = 25): Result<List<VybesTrack>> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (query.isBlank()) return@runCatching emptyList()
                api.searchTracks(query = query.trim(), limit = limit)
                    .data
                    .mapNotNull { it.toVybesTrackOrNull() }
            }
        }

    suspend fun getArtistTracks(artistId: String, limit: Int = 20): Result<List<VybesTrack>> =
        withContext(Dispatchers.IO) {
            runCatching {
                api.getArtistTracks(userId = artistId, limit = limit)
                    .data
                    .mapNotNull { it.toVybesTrackOrNull() }
            }
        }

    suspend fun searchArtists(query: String): Result<List<ArtistSummary>> =
        withContext(Dispatchers.IO) {
            runCatching {
                api.searchUsers(query = query, limit = 15)
                    .data
                    .map { it.toArtistSummary() }
            }
        }

    private fun AudiusTrackDto.toVybesTrackOrNull(): VybesTrack? {
        if (id.isBlank() || title.isBlank() || !isStreamable || duration <= 0L) return null
        val streamUrl = "${AudiusRetrofitApi.BASE_URL}v1/tracks/$id/stream?app_name=${AudiusRetrofitApi.APP_NAME}"
        val artUrl = artwork?.large ?: artwork?.medium ?: artwork?.small ?: ""
        return VybesTrack(
            trackId = id,
            title = title,
            artist = user?.name?.ifBlank { user.handle } ?: "Independent Artist",
            artistId = user?.id.orEmpty(),
            genre = genre.orEmpty(),
            mood = mood.orEmpty(),
            artworkUrl = artUrl,
            streamUrl = streamUrl,
            remoteStreamUrl = streamUrl,
            durationMs = duration * 1000L,
            playCount = playCount,
            provider = "AUDIUS",
            downloadable = isDownloadable,
            fullTrackAvailable = true
        )
    }

    private fun AudiusUserDto.toArtistSummary(): ArtistSummary = ArtistSummary(
        id = id,
        name = name.ifBlank { handle },
        handle = handle,
        avatarUrl = profilePicture?.medium ?: profilePicture?.small ?: "",
        followerCount = followerCount,
        trackCount = trackCount,
        verified = isVerified
    )
}

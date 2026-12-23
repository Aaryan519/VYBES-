package com.example.vybesmusic.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.vybesmusic.model.EqPreset
import com.example.vybesmusic.model.LocalPlaylist
import com.example.vybesmusic.model.MusicFontOption
import com.example.vybesmusic.model.MusicPreferences
import com.example.vybesmusic.model.MusicTrack
import com.example.vybesmusic.model.TrackSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private val Context.vybesMusicDataStore by preferencesDataStore(name = "vybes_music_prefs")

/**
 * Local-only persistence for VYBES Music:
 * - DataStore Preferences for theme, typography, and autoplay settings.
 * - Atomic temp-file-rename JSON files inside app-private filesDir for likes, playlists, and history.
 * Zero Firebase/Google Sign-In required.
 */
class MusicPreferencesStore(private val context: Context) {
    private val ioMutex = Mutex()
    private val dataDir: File = File(context.filesDir, "vybes_music_data").apply { mkdirs() }
    private val likesFile = File(dataDir, "likes.json")
    private val playlistsFile = File(dataDir, "playlists.json")
    private val historyFile = File(dataDir, "history.json")

    private object Keys {
        val DARK_MODE = booleanPreferencesKey("dark_mode")
        val FONT_OPTION = stringPreferencesKey("font_option")
        val AUTOPLAY_RADIO = booleanPreferencesKey("autoplay_radio")
        val EQ_PRESET = stringPreferencesKey("eq_preset")
        val BASS_BOOST = intPreferencesKey("bass_boost")
        val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
    }

    val preferencesFlow: Flow<MusicPreferences> = context.vybesMusicDataStore.data.map { prefs ->
        val presetName = prefs[Keys.EQ_PRESET]
        val preset = runCatching { EqPreset.valueOf(presetName.orEmpty()) }.getOrDefault(EqPreset.FLAT)
        MusicPreferences(
            darkMode = prefs[Keys.DARK_MODE] ?: true,
            fontOption = MusicFontOption.fromId(prefs[Keys.FONT_OPTION]),
            autoplayRadio = prefs[Keys.AUTOPLAY_RADIO] ?: true,
            eqPreset = preset,
            bassBoostStrength = (prefs[Keys.BASS_BOOST] ?: preset.bassBoost).coerceIn(0, 1000),
            playbackSpeed = (prefs[Keys.PLAYBACK_SPEED] ?: 1.0f).coerceIn(0.75f, 1.5f)
        )
    }

    private val _likedTracks = MutableStateFlow<List<MusicTrack>>(emptyList())
    val likedTracks: StateFlow<List<MusicTrack>> = _likedTracks.asStateFlow()

    private val _playlists = MutableStateFlow<List<LocalPlaylist>>(emptyList())
    val playlists: StateFlow<List<LocalPlaylist>> = _playlists.asStateFlow()

    private val _history = MutableStateFlow<List<MusicTrack>>(emptyList())
    val history: StateFlow<List<MusicTrack>> = _history.asStateFlow()

    suspend fun loadAll() = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            _likedTracks.value = readTracks(likesFile)
            _playlists.value = readPlaylists(playlistsFile)
            _history.value = readTracks(historyFile)
        }
    }

    suspend fun setDarkMode(dark: Boolean) {
        context.vybesMusicDataStore.edit { it[Keys.DARK_MODE] = dark }
    }

    suspend fun setFontOption(option: MusicFontOption) {
        context.vybesMusicDataStore.edit { it[Keys.FONT_OPTION] = option.id }
    }

    suspend fun setAutoplayRadio(enabled: Boolean) {
        context.vybesMusicDataStore.edit { it[Keys.AUTOPLAY_RADIO] = enabled }
    }

    suspend fun setEqPreset(preset: EqPreset) {
        context.vybesMusicDataStore.edit {
            it[Keys.EQ_PRESET] = preset.name
            it[Keys.BASS_BOOST] = preset.bassBoost
        }
    }

    suspend fun setBassBoost(strength: Int) {
        context.vybesMusicDataStore.edit { it[Keys.BASS_BOOST] = strength.coerceIn(0, 1000) }
    }

    suspend fun setPlaybackSpeed(speed: Float) {
        context.vybesMusicDataStore.edit { it[Keys.PLAYBACK_SPEED] = speed.coerceIn(0.75f, 1.5f) }
    }

    suspend fun toggleLike(track: MusicTrack): Boolean = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val current = _likedTracks.value.toMutableList()
            val idx = current.indexOfFirst { it.stableKey == track.stableKey }
            val nowLiked = if (idx >= 0) {
                current.removeAt(idx)
                false
            } else {
                current.add(0, track.copy(playedAtMs = System.currentTimeMillis()))
                true
            }
            _likedTracks.value = current
            writeTracksAtomically(likesFile, current)
            nowLiked
        }
    }

    suspend fun recordHistory(track: MusicTrack) = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val updated = _history.value
                .filterNot { it.stableKey == track.stableKey }
                .toMutableList()
            updated.add(0, track.copy(playedAtMs = System.currentTimeMillis()))
            val trimmed = updated.take(120)
            _history.value = trimmed
            writeTracksAtomically(historyFile, trimmed)
        }
    }

    suspend fun clearHistory() = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            _history.value = emptyList()
            writeTracksAtomically(historyFile, emptyList())
        }
    }

    suspend fun createPlaylist(
        title: String,
        description: String,
        coverUri: String = "",
        initialTrack: MusicTrack? = null
    ): LocalPlaylist = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val now = System.currentTimeMillis()
            val playlist = LocalPlaylist(
                id = UUID.randomUUID().toString(),
                title = title.trim().take(80),
                description = description.trim().take(300),
                coverUri = coverUri.ifBlank { initialTrack?.artworkUrl.orEmpty() },
                tracks = listOfNotNull(initialTrack),
                createdAtMs = now,
                updatedAtMs = now
            )
            val updated = listOf(playlist) + _playlists.value
            _playlists.value = updated
            writePlaylistsAtomically(playlistsFile, updated)
            playlist
        }
    }

    suspend fun updatePlaylistMeta(
        playlistId: String,
        title: String,
        description: String,
        coverUri: String?
    ) = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val updated = _playlists.value.map { pl ->
                if (pl.id == playlistId) {
                    pl.copy(
                        title = title.trim().take(80),
                        description = description.trim().take(300),
                        coverUri = coverUri ?: pl.coverUri,
                        updatedAtMs = System.currentTimeMillis()
                    )
                } else pl
            }
            _playlists.value = updated
            writePlaylistsAtomically(playlistsFile, updated)
        }
    }

    suspend fun deletePlaylist(playlistId: String) = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val updated = _playlists.value.filterNot { it.id == playlistId }
            _playlists.value = updated
            writePlaylistsAtomically(playlistsFile, updated)
        }
    }

    suspend fun addTrackToPlaylist(playlistId: String, track: MusicTrack): Boolean = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            var added = false
            val updated = _playlists.value.map { pl ->
                if (pl.id == playlistId && pl.tracks.none { it.stableKey == track.stableKey }) {
                    added = true
                    pl.copy(
                        tracks = pl.tracks + track,
                        coverUri = pl.coverUri.ifBlank { track.artworkUrl },
                        updatedAtMs = System.currentTimeMillis()
                    )
                } else pl
            }
            if (added) {
                _playlists.value = updated
                writePlaylistsAtomically(playlistsFile, updated)
            }
            added
        }
    }

    suspend fun updatePlaylistTracks(playlistId: String, tracks: List<MusicTrack>) = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val updated = _playlists.value.map { pl ->
                if (pl.id == playlistId) {
                    pl.copy(tracks = tracks, updatedAtMs = System.currentTimeMillis())
                } else pl
            }
            _playlists.value = updated
            writePlaylistsAtomically(playlistsFile, updated)
        }
    }

    private fun writeAtomically(target: File, content: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(content, Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun writeTracksAtomically(file: File, tracks: List<MusicTrack>) {
        val arr = JSONArray()
        tracks.forEach { arr.put(trackToJson(it)) }
        writeAtomically(file, arr.toString())
    }

    private fun readTracks(file: File): List<MusicTrack> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    jsonToTrack(arr.getJSONObject(i))?.let { add(it) }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writePlaylistsAtomically(file: File, playlists: List<LocalPlaylist>) {
        val arr = JSONArray()
        playlists.forEach { pl ->
            val obj = JSONObject()
            obj.put("id", pl.id)
            obj.put("title", pl.title)
            obj.put("description", pl.description)
            obj.put("coverUri", pl.coverUri)
            obj.put("createdAtMs", pl.createdAtMs)
            obj.put("updatedAtMs", pl.updatedAtMs)
            val tArr = JSONArray()
            pl.tracks.forEach { tArr.put(trackToJson(it)) }
            obj.put("tracks", tArr)
            arr.put(obj)
        }
        writeAtomically(file, arr.toString())
    }

    private fun readPlaylists(file: File): List<LocalPlaylist> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val tArr = obj.optJSONArray("tracks") ?: JSONArray()
                    val tracks = buildList {
                        for (j in 0 until tArr.length()) {
                            jsonToTrack(tArr.getJSONObject(j))?.let { add(it) }
                        }
                    }
                    add(
                        LocalPlaylist(
                            id = obj.optString("id"),
                            title = obj.optString("title", "Playlist"),
                            description = obj.optString("description"),
                            coverUri = obj.optString("coverUri"),
                            tracks = tracks,
                            createdAtMs = obj.optLong("createdAtMs"),
                            updatedAtMs = obj.optLong("updatedAtMs")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        fun trackToJson(t: MusicTrack): JSONObject = JSONObject().apply {
            put("id", t.id)
            put("title", t.title)
            put("artist", t.artist)
            put("album", t.album)
            put("artworkUrl", t.artworkUrl)
            put("durationMs", t.durationMs)
            put("source", t.source.name)
            put("youtubeVideoId", t.youtubeVideoId ?: JSONObject.NULL)
            put("saavnId", t.saavnId ?: JSONObject.NULL)
            put("audiusId", t.audiusId ?: JSONObject.NULL)
            put("directAudioUrl", t.directAudioUrl ?: JSONObject.NULL)
            put("localContentUri", t.localContentUri ?: JSONObject.NULL)
            put("offlineEncryptedId", t.offlineEncryptedId ?: JSONObject.NULL)
            put("isMusicVideo", t.isMusicVideo)
            put("dateAddedSec", t.dateAddedSec)
            put("playedAtMs", t.playedAtMs)
        }

        fun jsonToTrack(o: JSONObject): MusicTrack? {
            val id = o.optString("id")
            val title = o.optString("title")
            if (id.isBlank() && title.isBlank()) return null
            val sourceName = o.optString("source", TrackSource.YOUTUBE.name)
            val source = runCatching { TrackSource.valueOf(sourceName) }.getOrDefault(TrackSource.YOUTUBE)
            fun optNull(key: String): String? = if (o.isNull(key)) null else o.optString(key).takeIf { it.isNotBlank() }
            return MusicTrack(
                id = id,
                title = title,
                artist = o.optString("artist", "Unknown Artist"),
                album = o.optString("album"),
                artworkUrl = o.optString("artworkUrl"),
                durationMs = o.optLong("durationMs", 0L),
                source = source,
                youtubeVideoId = optNull("youtubeVideoId"),
                saavnId = optNull("saavnId"),
                audiusId = optNull("audiusId"),
                directAudioUrl = optNull("directAudioUrl"),
                localContentUri = optNull("localContentUri"),
                offlineEncryptedId = optNull("offlineEncryptedId"),
                isMusicVideo = o.optBoolean("isMusicVideo", false),
                dateAddedSec = o.optLong("dateAddedSec", 0L),
                playedAtMs = o.optLong("playedAtMs", 0L)
            )
        }
    }
}

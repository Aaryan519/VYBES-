package com.example.vybesmusic.data

import android.content.Context
import com.example.vybesmusic.model.ListeningSignal
import com.example.vybesmusic.model.MusicTrack
import com.example.vybesmusic.model.RecommendationPrivacySettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Atomic local JSON store for VYBES Music recommendation signals and privacy controls.
 * Preserves full offline functionality and allows users to pause collection or reset taste signals.
 */
class MusicRecommendationStore(context: Context) {
    private val ioMutex = Mutex()
    private val dataDir = File(context.filesDir, "vybes_music_data").apply { mkdirs() }
    private val signalsFile = File(dataDir, "rec_signals.json")
    private val privacyFile = File(dataDir, "rec_privacy.json")

    private val _signals = MutableStateFlow<Map<String, ListeningSignal>>(emptyMap())
    val signals: StateFlow<Map<String, ListeningSignal>> = _signals.asStateFlow()

    private val _privacy = MutableStateFlow(RecommendationPrivacySettings())
    val privacy: StateFlow<RecommendationPrivacySettings> = _privacy.asStateFlow()

    suspend fun loadAll() = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            _signals.value = readSignals()
            _privacy.value = readPrivacy()
        }
    }

    suspend fun recordPlay(track: MusicTrack, moodLabel: String = "") = withContext(Dispatchers.IO) {
        if (!_privacy.value.collectListeningHistory) return@withContext
        ioMutex.withLock {
            val map = _signals.value.toMutableMap()
            val key = track.stableKey
            val prev = map[key]
            val genre = MusicRecommendationEngine.inferGenres(track).firstOrNull().orEmpty()
            map[key] = ListeningSignal(
                trackKey = key,
                title = track.title,
                artist = track.artist,
                genre = prev?.genre?.ifBlank { genre } ?: genre,
                playCount = (prev?.playCount ?: 0) + 1,
                completionCount = prev?.completionCount ?: 0,
                skipCount = prev?.skipCount ?: 0,
                lastPlayedMs = System.currentTimeMillis(),
                lastMood = moodLabel.ifBlank { prev?.lastMood.orEmpty() }
            )
            val trimmed = map.entries
                .sortedByDescending { it.value.lastPlayedMs }
                .take(250)
                .associate { it.key to it.value }
            _signals.value = trimmed
            writeSignals(trimmed)
        }
    }

    suspend fun recordCompletion(track: MusicTrack) = withContext(Dispatchers.IO) {
        if (!_privacy.value.collectListeningHistory) return@withContext
        ioMutex.withLock {
            val map = _signals.value.toMutableMap()
            val prev = map[track.stableKey] ?: ListeningSignal(
                trackKey = track.stableKey,
                title = track.title,
                artist = track.artist,
                genre = MusicRecommendationEngine.inferGenres(track).firstOrNull().orEmpty(),
                lastPlayedMs = System.currentTimeMillis()
            )
            map[track.stableKey] = prev.copy(
                completionCount = prev.completionCount + 1,
                lastPlayedMs = System.currentTimeMillis()
            )
            _signals.value = map
            writeSignals(map)
        }
    }

    suspend fun recordSkip(track: MusicTrack) = withContext(Dispatchers.IO) {
        if (!_privacy.value.collectListeningHistory) return@withContext
        ioMutex.withLock {
            val map = _signals.value.toMutableMap()
            val prev = map[track.stableKey] ?: ListeningSignal(
                trackKey = track.stableKey,
                title = track.title,
                artist = track.artist,
                genre = MusicRecommendationEngine.inferGenres(track).firstOrNull().orEmpty(),
                lastPlayedMs = System.currentTimeMillis()
            )
            map[track.stableKey] = prev.copy(
                skipCount = prev.skipCount + 1,
                lastPlayedMs = System.currentTimeMillis()
            )
            _signals.value = map
            writeSignals(map)
        }
    }

    suspend fun recordSearchQuery(query: String) = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.length < 2 || !_privacy.value.collectListeningHistory) return@withContext
        updatePrivacy { cur ->
            val updated = (listOf(clean) + cur.recentSearches.filterNot { it.equals(clean, ignoreCase = true) }).take(25)
            cur.copy(recentSearches = updated)
        }
    }

    suspend fun toggleDislikeTrack(trackKey: String): Boolean {
        var disliked = false
        updatePrivacy { cur ->
            val set = cur.dislikedTrackKeys.toMutableSet()
            disliked = if (set.contains(trackKey)) {
                set.remove(trackKey); false
            } else {
                set.add(trackKey); true
            }
            cur.copy(dislikedTrackKeys = set)
        }
        return disliked
    }

    suspend fun toggleFollowArtist(artistName: String): Boolean {
        val clean = artistName.trim()
        if (clean.isBlank()) return false
        var followed = false
        updatePrivacy { cur ->
            val set = cur.followedArtists.toMutableSet()
            val existing = set.firstOrNull { it.equals(clean, ignoreCase = true) }
            followed = if (existing != null) {
                set.remove(existing); false
            } else {
                set.add(clean); true
            }
            cur.copy(followedArtists = set)
        }
        return followed
    }

    suspend fun togglePreferredGenre(genre: String) {
        val clean = genre.trim()
        if (clean.isBlank()) return
        updatePrivacy { cur ->
            val set = cur.preferredGenres.toMutableSet()
            val existing = set.firstOrNull { it.equals(clean, ignoreCase = true) }
            if (existing != null) set.remove(existing) else set.add(clean)
            cur.copy(preferredGenres = set)
        }
    }

    suspend fun excludeTrackFromHistory(trackKey: String) = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val map = _signals.value.toMutableMap()
            map.remove(trackKey)
            _signals.value = map
            writeSignals(map)
        }
        updatePrivacy { cur -> cur.copy(excludedFromHistoryKeys = cur.excludedFromHistoryKeys + trackKey) }
    }

    suspend fun setPersonalizationEnabled(enabled: Boolean) {
        updatePrivacy { it.copy(personalizationEnabled = enabled) }
    }

    suspend fun setCollectListeningHistory(enabled: Boolean) {
        updatePrivacy { it.copy(collectListeningHistory = enabled) }
    }

    suspend fun resetRecommendations() = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            _signals.value = emptyMap()
            writeSignals(emptyMap())
            val reset = RecommendationPrivacySettings(
                personalizationEnabled = _privacy.value.personalizationEnabled,
                collectListeningHistory = _privacy.value.collectListeningHistory
            )
            _privacy.value = reset
            writePrivacy(reset)
        }
    }

    private suspend fun updatePrivacy(transform: (RecommendationPrivacySettings) -> RecommendationPrivacySettings) =
        withContext(Dispatchers.IO) {
            ioMutex.withLock {
                val next = transform(_privacy.value)
                _privacy.value = next
                writePrivacy(next)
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

    private fun writeSignals(map: Map<String, ListeningSignal>) {
        val arr = JSONArray()
        map.values.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("trackKey", s.trackKey)
                    put("title", s.title)
                    put("artist", s.artist)
                    put("genre", s.genre)
                    put("playCount", s.playCount)
                    put("completionCount", s.completionCount)
                    put("skipCount", s.skipCount)
                    put("lastPlayedMs", s.lastPlayedMs)
                    put("lastMood", s.lastMood)
                }
            )
        }
        writeAtomically(signalsFile, arr.toString())
    }

    private fun readSignals(): Map<String, ListeningSignal> {
        if (!signalsFile.exists()) return emptyMap()
        return runCatching {
            val arr = JSONArray(signalsFile.readText(Charsets.UTF_8))
            buildMap {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val key = o.optString("trackKey")
                    if (key.isNotBlank()) {
                        put(
                            key,
                            ListeningSignal(
                                trackKey = key,
                                title = o.optString("title"),
                                artist = o.optString("artist"),
                                genre = o.optString("genre"),
                                playCount = o.optInt("playCount", 0),
                                completionCount = o.optInt("completionCount", 0),
                                skipCount = o.optInt("skipCount", 0),
                                lastPlayedMs = o.optLong("lastPlayedMs", 0L),
                                lastMood = o.optString("lastMood")
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun writePrivacy(p: RecommendationPrivacySettings) {
        val obj = JSONObject().apply {
            put("personalizationEnabled", p.personalizationEnabled)
            put("collectListeningHistory", p.collectListeningHistory)
            put("dislikedTrackKeys", JSONArray(p.dislikedTrackKeys.toList()))
            put("followedArtists", JSONArray(p.followedArtists.toList()))
            put("preferredGenres", JSONArray(p.preferredGenres.toList()))
            put("recentSearches", JSONArray(p.recentSearches))
            put("excludedFromHistoryKeys", JSONArray(p.excludedFromHistoryKeys.toList()))
        }
        writeAtomically(privacyFile, obj.toString())
    }

    private fun readPrivacy(): RecommendationPrivacySettings {
        if (!privacyFile.exists()) return RecommendationPrivacySettings()
        return runCatching {
            val o = JSONObject(privacyFile.readText(Charsets.UTF_8))
            fun strList(key: String): List<String> {
                val arr = o.optJSONArray(key) ?: return emptyList()
                return buildList {
                    for (i in 0 until arr.length()) {
                        arr.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }
            }
            RecommendationPrivacySettings(
                personalizationEnabled = o.optBoolean("personalizationEnabled", true),
                collectListeningHistory = o.optBoolean("collectListeningHistory", true),
                dislikedTrackKeys = strList("dislikedTrackKeys").toSet(),
                followedArtists = strList("followedArtists").toSet(),
                preferredGenres = strList("preferredGenres").toSet(),
                recentSearches = strList("recentSearches"),
                excludedFromHistoryKeys = strList("excludedFromHistoryKeys").toSet()
            )
        }.getOrDefault(RecommendationPrivacySettings())
    }
}

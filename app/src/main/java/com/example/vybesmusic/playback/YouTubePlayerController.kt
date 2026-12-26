package com.example.vybesmusic.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import com.example.vybesmusic.data.OfflineDownloadsRepository
import com.example.vybesmusic.data.YouTubeRepository
import com.example.vybesmusic.model.EqPreset
import com.example.vybesmusic.model.MusicPlayerSnapshot
import com.example.vybesmusic.model.MusicTrack
import com.example.vybesmusic.model.NowPlayingTab
import com.example.vybesmusic.model.RepeatMode
import com.example.vybesmusic.model.SleepTimerOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * Full-length music playback engine for VYBES Music:
 * - Native MediaPlayer for streaming audio, offline decrypted files, and local content:// URIs.
 * - AudioFocus handling (LOSS, LOSS_TRANSIENT, LOSS_TRANSIENT_CAN_DUCK, GAIN).
 * - PlaybackParams speed control, hardware Equalizer & BassBoost, WakeLock.
 * - Seamless Video <-> Audio mode handoff & ON_STOP background service transition.
 * - Endless Autoplay Radio prefetch & consecutive failure auto-skip guard.
 */
class YouTubePlayerController private constructor(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VYBESMusic::PlaybackWakeLock")

    val youTubeRepository = YouTubeRepository()
    val offlineRepository = OfflineDownloadsRepository(appContext)

    private var mediaPlayer: MediaPlayer? = null
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var focusRequest: AudioFocusRequest? = null
    private var pausedByTransientFocus = false

    private var loadJob: Job? = null
    private var progressJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var radioPrefetchJob: Job? = null
    private var pendingAutoSkipJob: Job? = null
    private var consecutiveFailures = 0
    private val activeLoadToken = AtomicLong(0L)
    private val shuffleHistory = ArrayDeque<Int>()
    private val playbackPrefs by lazy {
        appContext.getSharedPreferences("vybes_music_playback_snapshot", Context.MODE_PRIVATE)
    }

    // Optional hooks for host integration (e.g. pausing VYBES social player & logging history)
    var onStartExternalPause: (() -> Unit)? = null
    var onTrackStarted: ((MusicTrack) -> Unit)? = null

    private val _state = MutableStateFlow(MusicPlayerSnapshot())
    val state: StateFlow<MusicPlayerSnapshot> = _state.asStateFlow()

    // Callback to sync WebView Video player when user interacts with transport controls
    var onVideoCommand: ((VideoCommand) -> Unit)? = null

    sealed interface VideoCommand {
        data class Load(val videoId: String, val startSeconds: Int, val autoPlay: Boolean) : VideoCommand
        data object Play : VideoCommand
        data object Pause : VideoCommand
        data class Seek(val seconds: Float) : VideoCommand
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                pausedByTransientFocus = false
                pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (_state.value.isPlaying) {
                    pausedByTransientFocus = true
                    pauseInternal()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                runCatching { mediaPlayer?.setVolume(0.25f, 0.25f) }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                runCatching { mediaPlayer?.setVolume(1.0f, 1.0f) }
                if (pausedByTransientFocus) {
                    pausedByTransientFocus = false
                    resumeInternal()
                }
            }
        }
    }

    init {
        startProgressTicker()
    }

    fun playTrack(track: MusicTrack, queue: List<MusicTrack> = listOf(track)) {
        pendingAutoSkipJob?.cancel()
        val dedupedQueue = if (queue.isEmpty()) listOf(track) else queue.distinctBy { it.stableKey }
        val finalQueue = if (dedupedQueue.any { it.stableKey == track.stableKey }) dedupedQueue else listOf(track) + dedupedQueue
        val idx = finalQueue.indexOfFirst { it.stableKey == track.stableKey }.coerceAtLeast(0)
        consecutiveFailures = 0
        shuffleHistory.clear()
        _state.update {
            it.copy(
                queue = finalQueue,
                queueIndex = idx,
                currentTrack = finalQueue[idx],
                positionMs = 0L,
                durationMs = finalQueue[idx].durationMs,
                errorMessage = null
            )
        }
        persistPlaybackSnapshot()
        loadCurrentTrack(startPositionMs = 0L, autoPlay = true)
    }

    fun playQueueAt(index: Int) {
        pendingAutoSkipJob?.cancel()
        val q = _state.value.queue
        if (index !in q.indices) return
        val prevIdx = _state.value.queueIndex
        if (prevIdx in q.indices && prevIdx != index) shuffleHistory.addLast(prevIdx)
        consecutiveFailures = 0
        _state.update {
            it.copy(queueIndex = index, currentTrack = q[index], positionMs = 0L, errorMessage = null)
        }
        persistPlaybackSnapshot()
        loadCurrentTrack(startPositionMs = 0L, autoPlay = true)
    }

    fun playNext(track: MusicTrack) {
        _state.update { snap ->
            if (snap.queue.isEmpty()) {
                snap.copy(queue = listOf(track), queueIndex = 0, currentTrack = track)
            } else {
                val mutable = snap.queue.toMutableList()
                val insertAt = (snap.queueIndex + 1).coerceIn(0, mutable.size)
                mutable.add(insertAt, track)
                snap.copy(queue = mutable)
            }
        }
        if (_state.value.currentTrack == track && mediaPlayer == null) {
            loadCurrentTrack(0L, true)
        }
    }

    fun addToQueue(track: MusicTrack) {
        _state.update { snap ->
            if (snap.queue.isEmpty()) {
                snap.copy(queue = listOf(track), queueIndex = 0, currentTrack = track)
            } else {
                snap.copy(queue = snap.queue + track)
            }
        }
    }

    fun moveQueueItem(from: Int, to: Int) {
        _state.update { snap ->
            if (from !in snap.queue.indices || to !in snap.queue.indices || from == to) return@update snap
            val mutable = snap.queue.toMutableList()
            val item = mutable.removeAt(from)
            mutable.add(to, item)
            val newIndex = when (snap.queueIndex) {
                from -> to
                in (from + 1)..to -> snap.queueIndex - 1
                in to until from -> snap.queueIndex + 1
                else -> snap.queueIndex
            }
            snap.copy(queue = mutable, queueIndex = newIndex)
        }
    }

    fun removeQueueItem(index: Int) {
        pendingAutoSkipJob?.cancel()
        val snap = _state.value
        if (index !in snap.queue.indices) return
        val mutable = snap.queue.toMutableList().apply { removeAt(index) }
        if (mutable.isEmpty()) {
            stopAndClear()
            return
        }
        val newIndex = when {
            index < snap.queueIndex -> snap.queueIndex - 1
            index == snap.queueIndex -> index.coerceAtMost(mutable.lastIndex)
            else -> snap.queueIndex
        }
        val removedCurrent = index == snap.queueIndex
        _state.update { it.copy(queue = mutable, queueIndex = newIndex, currentTrack = mutable[newIndex]) }
        if (removedCurrent) loadCurrentTrack(0L, snap.isPlaying)
    }

    fun setAutoplayRadio(enabled: Boolean) {
        _state.update { it.copy(autoplayRadioEnabled = enabled) }
    }

    fun toggleShuffle() {
        _state.update { it.copy(shuffleEnabled = !it.shuffleEnabled) }
    }

    fun cycleRepeatMode() {
        _state.update {
            val next = when (it.repeatMode) {
                RepeatMode.OFF -> RepeatMode.ALL
                RepeatMode.ALL -> RepeatMode.ONE
                RepeatMode.ONE -> RepeatMode.OFF
            }
            it.copy(repeatMode = next)
        }
    }

    fun togglePlayPause(forcePlay: Boolean = false) {
        val snap = _state.value
        if (snap.currentTrack == null) return
        if (snap.isPlaying && !forcePlay) {
            pause()
        } else {
            resumeInternal()
        }
    }

    fun pause() {
        pendingAutoSkipJob?.cancel()
        pausedByTransientFocus = false
        com.example.call.VybesCallRuntime.onUserManualPauseYouTube()
        pauseInternal()
        persistPlaybackSnapshot()
    }

    fun pauseForExternalMedia() {
        pendingAutoSkipJob?.cancel()
        pausedByTransientFocus = false
        if (_state.value.isPlaying) {
            pauseInternal()
        }
    }

    fun resumeAfterExternalCall() {
        if (com.example.call.VybesCallRuntime.isCallAudioActive()) return
        if (_state.value.currentTrack != null && !_state.value.isPlaying) {
            resumeInternal()
        }
    }

    private fun pauseInternal() {
        if (_state.value.activeMode == NowPlayingTab.VIDEO) {
            onVideoCommand?.invoke(VideoCommand.Pause)
        } else {
            runCatching { if (mediaPlayer?.isPlaying == true) mediaPlayer?.pause() }
        }
        releaseWakeLock()
        _state.update { it.copy(isPlaying = false) }
    }

    private fun resumeInternal() {
        if (com.example.call.VybesCallRuntime.isCallAudioActive()) return
        val snap = _state.value
        if (snap.currentTrack == null) return
        onStartExternalPause?.invoke()
        if (!requestAudioFocus()) return
        acquireWakeLock()
        VYBESMusicPlaybackService.ensureRunning(appContext)
        if (snap.activeMode == NowPlayingTab.VIDEO && !snap.resolvedVideoId.isNullOrBlank()) {
            onVideoCommand?.invoke(VideoCommand.Play)
            _state.update { it.copy(isPlaying = true) }
        } else {
            val mp = mediaPlayer
            if (mp != null) {
                runCatching {
                    mp.start()
                    _state.update { it.copy(isPlaying = true, errorMessage = null) }
                }.onFailure { loadCurrentTrack(snap.positionMs, true) }
            } else {
                loadCurrentTrack(snap.positionMs, true)
            }
        }
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(1L))
        _state.update { it.copy(positionMs = clamped) }
        if (_state.value.activeMode == NowPlayingTab.VIDEO) {
            onVideoCommand?.invoke(VideoCommand.Seek(clamped / 1000f))
        } else {
            runCatching { mediaPlayer?.seekTo(clamped.toInt()) }
        }
    }

    fun skipNext(isAutoAdvance: Boolean = false) {
        pendingAutoSkipJob?.cancel()
        val snap = _state.value
        if (isAutoAdvance && snap.sleepTimerOption == SleepTimerOption.END_OF_TRACK) {
            pause()
            _state.update { it.copy(sleepTimerOption = SleepTimerOption.OFF, sleepTimerRemainingMs = 0L) }
            return
        }
        val q = snap.queue
        if (q.isEmpty()) return
        if (isAutoAdvance && snap.repeatMode == RepeatMode.ONE) {
            seekTo(0L)
            resumeInternal()
            return
        }
        val nextIndex = when {
            snap.shuffleEnabled && q.size > 1 -> {
                val recent = shuffleHistory.takeLast(minOf(q.size - 1, 5)).toSet()
                val candidates = q.indices.filter { it != snap.queueIndex && it !in recent }
                    .ifEmpty { q.indices.filterNot { it == snap.queueIndex } }
                candidates.random()
            }
            snap.queueIndex < q.lastIndex -> snap.queueIndex + 1
            snap.repeatMode == RepeatMode.ALL -> 0
            else -> {
                if (snap.autoplayRadioEnabled) {
                    prefetchRadioIfNeeded(forceStartNext = true)
                    return
                }
                pause()
                return
            }
        }
        if (snap.queueIndex in q.indices) shuffleHistory.addLast(snap.queueIndex)
        if (shuffleHistory.size > 100) shuffleHistory.removeFirst()
        _state.update {
            it.copy(queueIndex = nextIndex, currentTrack = q[nextIndex], positionMs = 0L, errorMessage = null)
        }
        persistPlaybackSnapshot()
        loadCurrentTrack(0L, true)
    }

    fun skipPrevious() {
        pendingAutoSkipJob?.cancel()
        val snap = _state.value
        if (snap.positionMs > 4000L) {
            seekTo(0L)
            return
        }
        val q = snap.queue
        if (q.isEmpty()) return
        val prevIndex = if (snap.shuffleEnabled && shuffleHistory.isNotEmpty()) {
            shuffleHistory.removeLast().takeIf { it in q.indices } ?: if (snap.queueIndex > 0) snap.queueIndex - 1 else q.lastIndex
        } else {
            if (snap.queueIndex > 0) snap.queueIndex - 1 else q.lastIndex
        }
        _state.update {
            it.copy(queueIndex = prevIndex, currentTrack = q[prevIndex], positionMs = 0L, errorMessage = null)
        }
        persistPlaybackSnapshot()
        loadCurrentTrack(0L, true)
    }

    /**
     * Seamless switch between Song / Lyrics (native MediaPlayer) and Video (YouTube IFrame WebView),
     * preserving exact playback position and play/pause state.
     */
    fun switchMode(tab: NowPlayingTab) {
        val snap = _state.value
        val track = snap.currentTrack ?: return
        if (tab == NowPlayingTab.VIDEO && !track.canOpenVideo) return
        val wasVideo = snap.activeMode == NowPlayingTab.VIDEO
        val willBeVideo = tab == NowPlayingTab.VIDEO
        val keepPos = snap.positionMs
        val keepPlaying = snap.isPlaying

        _state.update { it.copy(activeMode = tab) }

        if (!wasVideo && willBeVideo) {
            runCatching { mediaPlayer?.pause() }
            val vid = snap.resolvedVideoId ?: track.youtubeVideoId
            if (!vid.isNullOrBlank()) {
                _state.update { it.copy(resolvedVideoId = vid) }
                onVideoCommand?.invoke(VideoCommand.Load(vid, (keepPos / 1000L).toInt(), keepPlaying))
            } else {
                scope.launch {
                    val alt = youTubeRepository.findAlternateVideoId(track)
                    if (!alt.isNullOrBlank()) {
                        _state.update { it.copy(resolvedVideoId = alt) }
                        onVideoCommand?.invoke(VideoCommand.Load(alt, (keepPos / 1000L).toInt(), keepPlaying))
                    } else {
                        _state.update { it.copy(activeMode = NowPlayingTab.SONG, errorMessage = "Video unavailable for this track") }
                        loadCurrentTrack(keepPos, keepPlaying)
                    }
                }
            }
        } else if (wasVideo && !willBeVideo) {
            onVideoCommand?.invoke(VideoCommand.Pause)
            loadCurrentTrack(keepPos, keepPlaying)
        }
    }

    /** Called by host LifecycleObserver on ON_STOP to hand Video playback back to native MediaPlayer. */
    fun onAppStopped() {
        val snap = _state.value
        if (snap.activeMode == NowPlayingTab.VIDEO && snap.isPlaying) {
            val pos = snap.positionMs
            _state.update { it.copy(activeMode = NowPlayingTab.SONG) }
            onVideoCommand?.invoke(VideoCommand.Pause)
            loadCurrentTrack(startPositionMs = pos, autoPlay = true)
        }
    }

    /** Sync callbacks from embedded YouTube IFrame JS bridge. */
    fun onVideoStateUpdate(isPlaying: Boolean, positionSec: Float, durationSec: Float) {
        if (_state.value.activeMode != NowPlayingTab.VIDEO) return
        _state.update {
            it.copy(
                isPlaying = isPlaying,
                positionMs = (positionSec * 1000f).toLong().coerceAtLeast(0L),
                durationMs = if (durationSec > 1f) (durationSec * 1000f).toLong() else it.durationMs,
                isBuffering = false
            )
        }
    }

    fun onVideoEnded() {
        if (_state.value.activeMode == NowPlayingTab.VIDEO) {
            skipNext(isAutoAdvance = true)
        }
    }

    /** Auto-swap to alternate Official Audio / Topic / Lyrics videoId on embed error 101/150/152/153. */
    fun onVideoEmbedError(errorCode: Int) {
        val track = _state.value.currentTrack ?: return
        if (errorCode in listOf(101, 150, 152, 153)) {
            scope.launch {
                val alt = youTubeRepository.findAlternateVideoId(track)
                if (!alt.isNullOrBlank()) {
                    _state.update { it.copy(resolvedVideoId = alt) }
                    onVideoCommand?.invoke(VideoCommand.Load(alt, (_state.value.positionMs / 1000L).toInt(), _state.value.isPlaying))
                } else {
                    // Fallback seamlessly to full-length native audio
                    switchMode(NowPlayingTab.SONG)
                }
            }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.75f, 1.5f)
        _state.update { it.copy(playbackSpeed = clamped) }
        applyPlaybackParams(clamped)
    }

    fun setEqPreset(preset: EqPreset) {
        _state.update { it.copy(eqPreset = preset, bassBoostStrength = preset.bassBoost) }
        applyAudioEffects()
    }

    fun setBassBoost(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        _state.update { it.copy(bassBoostStrength = clamped) }
        applyAudioEffects()
    }

    fun hydrateAudioPreferences(
        autoplayRadio: Boolean,
        eqPreset: EqPreset,
        bassBoostStrength: Int,
        playbackSpeed: Float
    ) {
        val clampedBass = bassBoostStrength.coerceIn(0, 1000)
        val clampedSpeed = playbackSpeed.coerceIn(0.75f, 1.5f)
        _state.update {
            it.copy(
                autoplayRadioEnabled = autoplayRadio,
                eqPreset = eqPreset,
                bassBoostStrength = clampedBass,
                playbackSpeed = clampedSpeed
            )
        }
        applyAudioEffects()
        applyPlaybackParams(clampedSpeed)
    }

    fun setSleepTimer(option: SleepTimerOption) {
        sleepTimerJob?.cancel()
        _state.update {
            it.copy(
                sleepTimerOption = option,
                sleepTimerRemainingMs = option.durationMs?.takeIf { d -> d > 0L } ?: 0L
            )
        }
        val duration = option.durationMs ?: return
        if (duration > 0L) {
            sleepTimerJob = scope.launch {
                var remaining = duration
                while (remaining > 0L && isActive) {
                    delay(1000L)
                    remaining = (remaining - 1000L).coerceAtLeast(0L)
                    _state.update { it.copy(sleepTimerRemainingMs = remaining) }
                }
                if (remaining == 0L) {
                    pause()
                    _state.update { it.copy(sleepTimerOption = SleepTimerOption.OFF, sleepTimerRemainingMs = 0L) }
                }
            }
        }
    }

    private fun loadCurrentTrack(startPositionMs: Long, autoPlay: Boolean) {
        val track = _state.value.currentTrack ?: return
        val loadToken = activeLoadToken.incrementAndGet()
        pendingAutoSkipJob?.cancel()
        loadJob?.cancel()
        releaseMediaPlayer()
        onStartExternalPause?.invoke()

        _state.update {
            it.copy(
                isBuffering = true,
                isPlaying = false,
                errorMessage = null,
                resolvedVideoId = track.youtubeVideoId
            )
        }

        if (_state.value.activeMode == NowPlayingTab.VIDEO && !track.youtubeVideoId.isNullOrBlank()) {
            onTrackStarted?.invoke(track)
            onVideoCommand?.invoke(VideoCommand.Load(track.youtubeVideoId, (startPositionMs / 1000L).toInt(), autoPlay))
            _state.update { it.copy(isBuffering = false, isPlaying = autoPlay, streamSourceLabel = "YouTube Video") }
            return
        }

        loadJob = scope.launch {
            if (!requestAudioFocus()) {
                if (loadToken == activeLoadToken.get()) {
                    _state.update { it.copy(isBuffering = false, isPlaying = false) }
                }
                return@launch
            }

            // 1. Offline encrypted blob check (instant offline playback)
            val cachedOfflineFile = offlineRepository.decryptToPlayCache(track)
            if (loadToken != activeLoadToken.get()) return@launch
            if (cachedOfflineFile != null) {
                prepareMediaPlayer(
                    loadToken = loadToken,
                    track = track,
                    localFilePath = cachedOfflineFile.absolutePath,
                    contentUri = null,
                    httpUrl = null,
                    sourceLabel = "Offline Vault",
                    startPositionMs = startPositionMs,
                    autoPlay = autoPlay
                )
                return@launch
            }

            // 2. Local MediaStore content URI check
            if (!track.localContentUri.isNullOrBlank()) {
                prepareMediaPlayer(
                    loadToken = loadToken,
                    track = track,
                    localFilePath = null,
                    contentUri = Uri.parse(track.localContentUri),
                    httpUrl = null,
                    sourceLabel = "Device Audio",
                    startPositionMs = startPositionMs,
                    autoPlay = autoPlay
                )
                return@launch
            }

            // 3. Full-length remote stream resolver (strictly identity-verified)
            val resolved = youTubeRepository.resolveFullAudioStream(track)
            if (loadToken != activeLoadToken.get()) return@launch
            if (resolved != null) {
                prepareMediaPlayer(
                    loadToken = loadToken,
                    track = track,
                    localFilePath = null,
                    contentUri = null,
                    httpUrl = resolved.url,
                    sourceLabel = resolved.sourceLabel,
                    startPositionMs = startPositionMs,
                    autoPlay = autoPlay
                )
                prefetchRadioIfNeeded(forceStartNext = false)
            } else if (!track.youtubeVideoId.isNullOrBlank() && onVideoCommand != null) {
                // Graceful fallback to the EXACT same YouTube videoId when direct audio is unavailable
                onTrackStarted?.invoke(track)
                _state.update {
                    it.copy(
                        activeMode = NowPlayingTab.VIDEO,
                        resolvedVideoId = track.youtubeVideoId,
                        isBuffering = false,
                        isPlaying = autoPlay,
                        streamSourceLabel = "YouTube Video",
                        errorMessage = null
                    )
                }
                onVideoCommand?.invoke(VideoCommand.Load(track.youtubeVideoId, (startPositionMs / 1000L).toInt(), autoPlay))
            } else {
                handleUnrecoverableStreamError(loadToken, "Unable to load full-length audio for \"${track.title}\"")
            }
        }
    }

    private fun prepareMediaPlayer(
        loadToken: Long,
        track: MusicTrack,
        localFilePath: String?,
        contentUri: Uri?,
        httpUrl: String?,
        sourceLabel: String,
        startPositionMs: Long,
        autoPlay: Boolean
    ) {
        if (loadToken != activeLoadToken.get()) return
        releaseMediaPlayer()
        runCatching {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                when {
                    localFilePath != null -> setDataSource(localFilePath)
                    contentUri != null -> setDataSource(appContext, contentUri)
                    httpUrl != null -> setDataSource(httpUrl)
                    else -> error("No media source")
                }
                setOnPreparedListener { prepared ->
                    // Discard stale prepared callbacks from superseded tracks
                    if (loadToken != activeLoadToken.get() || mediaPlayer !== prepared) {
                        runCatching { prepared.release() }
                        return@setOnPreparedListener
                    }
                    consecutiveFailures = 0
                    attachAudioEffects(prepared.audioSessionId)
                    applyPlaybackParams(_state.value.playbackSpeed)
                    if (startPositionMs > 0L) runCatching { prepared.seekTo(startPositionMs.toInt()) }
                    val dur = prepared.duration.toLong().takeIf { it > 0L } ?: track.durationMs
                    if (autoPlay) {
                        acquireWakeLock()
                        VYBESMusicPlaybackService.ensureRunning(appContext)
                        prepared.start()
                    }
                    onTrackStarted?.invoke(track)
                    _state.update {
                        it.copy(
                            isBuffering = false,
                            isPlaying = autoPlay,
                            durationMs = dur,
                            streamSourceLabel = sourceLabel,
                            errorMessage = null
                        )
                    }
                }
                setOnCompletionListener { completed ->
                    if (loadToken != activeLoadToken.get() || mediaPlayer !== completed) return@setOnCompletionListener
                    skipNext(isAutoAdvance = true)
                }
                setOnErrorListener { errored, _, _ ->
                    if (loadToken != activeLoadToken.get() || mediaPlayer !== errored) return@setOnErrorListener true
                    handleUnrecoverableStreamError(loadToken, "Stream interrupted for \"${track.title}\". Tap retry or next.")
                    true
                }
                prepareAsync()
            }
            mediaPlayer = mp
        }.onFailure { err ->
            handleUnrecoverableStreamError(loadToken, err.localizedMessage ?: "Playback failed")
        }
    }

    private fun handleUnrecoverableStreamError(loadToken: Long, message: String) {
        if (loadToken != activeLoadToken.get()) return
        releaseWakeLock()
        consecutiveFailures++
        _state.update { it.copy(isBuffering = false, isPlaying = false, errorMessage = message) }
        // Only auto-skip if this exact load is still active and user has NOT intervened
        pendingAutoSkipJob?.cancel()
        if (_state.value.autoplayRadioEnabled && consecutiveFailures < MAX_CONSECUTIVE_SKIPS && _state.value.queue.size > 1) {
            pendingAutoSkipJob = scope.launch {
                delay(1200L)
                if (loadToken == activeLoadToken.get() && !_state.value.isPlaying) {
                    skipNext(isAutoAdvance = false)
                }
            }
        }
    }

    private fun persistPlaybackSnapshot() {
        val snap = _state.value
        val track = snap.currentTrack ?: return
        runCatching {
            playbackPrefs.edit()
                .putString("last_track_key", track.stableKey)
                .putString("last_track_title", track.title)
                .putString("last_track_artist", track.artist)
                .putLong("last_pos_ms", snap.positionMs)
                .putBoolean("shuffle", snap.shuffleEnabled)
                .putString("repeat", snap.repeatMode.name)
                .apply()
        }
    }

    private fun prefetchRadioIfNeeded(forceStartNext: Boolean) {
        val snap = _state.value
        val current = snap.currentTrack ?: return
        if (!snap.autoplayRadioEnabled) return
        if (!forceStartNext && snap.queueIndex < snap.queue.lastIndex - 2) return
        if (radioPrefetchJob?.isActive == true) return
        radioPrefetchJob = scope.launch {
            val existingKeys = _state.value.queue.map { it.stableKey }.toSet()
            val added = youTubeRepository.loadRadioTracks(current, existingKeys)
            if (added.isNotEmpty()) {
                _state.update { it.copy(queue = it.queue + added) }
                if (forceStartNext) {
                    skipNext(isAutoAdvance = false)
                }
            }
        }
    }

    private fun attachAudioEffects(sessionId: Int) {
        runCatching {
            equalizer?.release()
            equalizer = Equalizer(0, sessionId).apply { enabled = true }
        }
        runCatching {
            bassBoost?.release()
            bassBoost = BassBoost(0, sessionId).apply { enabled = true }
        }
        applyAudioEffects()
    }

    private fun applyAudioEffects() {
        val snap = _state.value
        equalizer?.let { eq ->
            runCatching {
                val range = eq.bandLevelRange
                val min = range[0].toInt()
                val max = range[1].toInt()
                val count = eq.numberOfBands.toInt()
                val ratios = snap.eqPreset.bandsRatio
                for (i in 0 until count) {
                    val r = ratios.getOrElse(i) { 0f }
                    val target = if (r >= 0f) (r * max).toInt() else (-r * min).toInt()
                    eq.setBandLevel(i.toShort(), target.coerceIn(min, max).toShort())
                }
            }
        }
        bassBoost?.let { bb ->
            runCatching {
                if (bb.strengthSupported) {
                    bb.setStrength(snap.bassBoostStrength.coerceIn(0, 1000).toShort())
                }
            }
        }
    }

    private fun applyPlaybackParams(speed: Float) {
        val mp = mediaPlayer ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val params = (mp.playbackParams ?: PlaybackParams()).setSpeed(speed)
                val wasPlaying = mp.isPlaying
                mp.playbackParams = params
                if (!wasPlaying && !_state.value.isPlaying) mp.pause()
            }
        }
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                delay(450L)
                val mp = mediaPlayer
                if (mp != null && _state.value.activeMode != NowPlayingTab.VIDEO) {
                    runCatching {
                        if (mp.isPlaying) {
                            val pos = mp.currentPosition.toLong()
                            val dur = mp.duration.toLong().takeIf { it > 0L } ?: _state.value.durationMs
                            _state.update { it.copy(positionMs = pos, durationMs = dur) }
                        }
                    }
                }
            }
        }
    }

    private fun requestAudioFocus(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAcceptsDelayedFocusGain(true)
                .setOnAudioFocusChangeListener(focusListener)
                .build()
                .also { focusRequest = it }
            audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) ==
                AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun acquireWakeLock() {
        runCatching {
            if (!wakeLock.isHeld) wakeLock.acquire(3 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        runCatching { if (wakeLock.isHeld) wakeLock.release() }
    }

    private fun releaseMediaPlayer() {
        runCatching { equalizer?.release() }
        equalizer = null
        runCatching { bassBoost?.release() }
        bassBoost = null
        runCatching {
            mediaPlayer?.reset()
            mediaPlayer?.release()
        }
        mediaPlayer = null
    }

    fun stopAndClear() {
        activeLoadToken.incrementAndGet()
        pendingAutoSkipJob?.cancel()
        loadJob?.cancel()
        shuffleHistory.clear()
        releaseMediaPlayer()
        releaseWakeLock()
        _state.update { MusicPlayerSnapshot(autoplayRadioEnabled = it.autoplayRadioEnabled, eqPreset = it.eqPreset, playbackSpeed = it.playbackSpeed) }
    }

    companion object {
        private const val MAX_CONSECUTIVE_SKIPS = 4

        @Volatile
        private var INSTANCE: YouTubePlayerController? = null

        fun getInstance(context: Context): YouTubePlayerController =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: YouTubePlayerController(context.applicationContext).also { INSTANCE = it }
            }
    }
}

package com.example.music

import android.content.ComponentName
import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.model.EqBandState
import com.example.data.model.MusicPlayerState
import com.example.data.model.RepeatMode
import com.example.data.model.SleepTimerOption
import com.example.data.model.VybesTrack
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MusicPlayerController private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val lrclibService = LrclibService()

    private val _state = MutableStateFlow(MusicPlayerState())
    val state: StateFlow<MusicPlayerState> = _state.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var progressJob: Job? = null
    private var sleepJob: Job? = null
    private var lyricsJob: Job? = null
    private var colorJob: Job? = null

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var attachedAudioSessionId: Int = -1

    private var onTrackPlayedCallback: ((VybesTrack) -> Unit)? = null
    private var lastReportedTrackId: String? = null
    private var activeMetadataTrackId: String? = null
    var onStartExternalPause: (() -> Unit)? = null

    private val pendingQueue = mutableListOf<VybesTrack>()
    private var pendingStartIndex = -1

    init {
        connectController()
    }

    fun setOnTrackPlayedListener(listener: (VybesTrack) -> Unit) {
        onTrackPlayedCallback = listener
    }

    private fun connectController() {
        val token = SessionToken(appContext, ComponentName(appContext, VybesPlaybackService::class.java))
        controllerFuture = MediaController.Builder(appContext, token).buildAsync().also { future ->
            future.addListener({
                runCatching {
                    val controller = future.get()
                    mediaController = controller
                    controller.addListener(playerListener)
                    controller.playbackParameters = PlaybackParameters(_state.value.playbackSpeed)
                    if (pendingQueue.isNotEmpty() && pendingStartIndex in pendingQueue.indices) {
                        val q = pendingQueue.toList()
                        val idx = pendingStartIndex
                        pendingQueue.clear()
                        pendingStartIndex = -1
                        applyQueueToPlayer(q, idx, autoPlay = true)
                    } else {
                        syncStateFromPlayer()
                    }
                    startProgressLoop()
                }.onFailure {
                    Log.e(TAG, "Failed to connect MediaController", it)
                }
            }, ContextCompat.getMainExecutor(appContext))
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) ensureAudioEffectsAttached()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            _state.update {
                it.copy(
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    durationMs = resolveDurationMs()
                )
            }
            if (playbackState == Player.STATE_READY) {
                ensureAudioEffectsAttached()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            syncCurrentIndexAndMetadata()
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "Playback error: ${error.errorCodeName} - ${error.message}", error)
            _state.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    errorMessage = "Unable to stream this track right now. Tap next or retry."
                )
            }
        }
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (true) {
                val controller = mediaController
                if (controller != null) {
                    val pos = controller.currentPosition.coerceAtLeast(0L)
                    val dur = resolveDurationMs()
                    _state.update {
                        it.copy(
                            positionMs = pos,
                            durationMs = dur,
                            isPlaying = controller.isPlaying
                        )
                    }
                }
                delay(400L)
            }
        }
    }

    private fun resolveDurationMs(): Long {
        val controller = mediaController
        val activeTrack = _state.value.currentTrack
        val playerDur = controller?.duration ?: 0L
        val mediaIdMatches = activeTrack == null || controller?.currentMediaItem?.mediaId == activeTrack.trackId
        if (mediaIdMatches && playerDur > 0L && playerDur != androidx.media3.common.C.TIME_UNSET) return playerDur
        return activeTrack?.durationMs ?: 0L
    }

    private fun syncStateFromPlayer() {
        val controller = mediaController ?: return
        _state.update {
            it.copy(
                isPlaying = controller.isPlaying,
                isBuffering = controller.playbackState == Player.STATE_BUFFERING,
                positionMs = controller.currentPosition.coerceAtLeast(0L),
                durationMs = resolveDurationMs()
            )
        }
    }

    private fun syncCurrentIndexAndMetadata() {
        val controller = mediaController ?: return
        val q = _state.value.queue
        val mediaId = controller.currentMediaItem?.mediaId
        val idx = if (!mediaId.isNullOrBlank()) {
            q.indexOfFirst { it.trackId == mediaId }.takeIf { it >= 0 } ?: controller.currentMediaItemIndex
        } else {
            controller.currentMediaItemIndex
        }
        if (idx in q.indices) {
            val track = q[idx]
            if (mediaId != null && mediaId != track.trackId) return
            _state.update {
                it.copy(
                    currentIndex = idx,
                    currentTrack = track,
                    durationMs = track.durationMs.coerceAtLeast(resolveDurationMs()),
                    errorMessage = null
                )
            }
            if (activeMetadataTrackId != track.trackId) {
                onTrackBecameActive(track)
            }
        }
    }

    private fun onTrackBecameActive(track: VybesTrack) {
        activeMetadataTrackId = track.trackId
        if (lastReportedTrackId != track.trackId) {
            lastReportedTrackId = track.trackId
            onTrackPlayedCallback?.invoke(track)
        }
        colorJob?.cancel()
        colorJob = scope.launch {
            val color = ArtworkColorExtractor.extractDominantColor(appContext, track.artworkUrl)
            _state.update { it.copy(dominantColor = color) }
        }
        lyricsJob?.cancel()
        _state.update {
            it.copy(lyrics = emptyList(), plainLyrics = "", lyricsLoading = true, lyricsNotFound = false)
        }
        lyricsJob = scope.launch {
            lrclibService.fetchLyrics(track.title, track.artist, track.durationMs)
                .onSuccess { payload ->
                    _state.update {
                        it.copy(
                            lyrics = payload.syncedLines,
                            plainLyrics = payload.plainLyrics,
                            lyricsLoading = false,
                            lyricsNotFound = payload.syncedLines.isEmpty() && payload.plainLyrics.isBlank()
                        )
                    }
                }
                .onFailure {
                    _state.update {
                        it.copy(lyricsLoading = false, lyricsNotFound = true)
                    }
                }
        }
    }

    fun playTrack(track: VybesTrack, queue: List<VybesTrack> = listOf(track)) {
        onStartExternalPause?.invoke()
        val dedupedQueue = queue.distinctBy { it.trackId }
        val finalQueue = if (dedupedQueue.any { it.trackId == track.trackId }) dedupedQueue else listOf(track) + dedupedQueue
        val index = finalQueue.indexOfFirst { it.trackId == track.trackId }.coerceAtLeast(0)
        _state.update {
            it.copy(
                queue = finalQueue,
                currentIndex = index,
                currentTrack = track,
                durationMs = track.durationMs,
                positionMs = 0L,
                isBuffering = true,
                errorMessage = null
            )
        }
        onTrackBecameActive(track)
        if (mediaController == null) {
            pendingQueue.clear()
            pendingQueue.addAll(finalQueue)
            pendingStartIndex = index
            connectController()
        } else {
            applyQueueToPlayer(finalQueue, index, autoPlay = true)
        }
    }

    fun addToQueue(track: VybesTrack) {
        val currentQueue = _state.value.queue.toMutableList()
        if (currentQueue.none { it.trackId == track.trackId }) {
            currentQueue.add(track)
            _state.update { it.copy(queue = currentQueue) }
            mediaController?.addMediaItem(track.toMediaItem())
            if (_state.value.currentTrack == null) {
                playTrack(track, currentQueue)
            }
        }
    }

    fun removeFromQueue(index: Int) {
        val q = _state.value.queue.toMutableList()
        if (index !in q.indices) return
        val wasCurrent = index == _state.value.currentIndex
        q.removeAt(index)
        mediaController?.removeMediaItem(index)
        val newIndex = when {
            q.isEmpty() -> -1
            index < _state.value.currentIndex -> _state.value.currentIndex - 1
            wasCurrent -> index.coerceAtMost(q.lastIndex)
            else -> _state.value.currentIndex
        }
        _state.update {
            it.copy(
                queue = q,
                currentIndex = newIndex,
                currentTrack = q.getOrNull(newIndex)
            )
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val q = _state.value.queue.toMutableList()
        if (fromIndex !in q.indices || toIndex !in q.indices || fromIndex == toIndex) return
        val moved = q.removeAt(fromIndex)
        q.add(toIndex, moved)
        mediaController?.moveMediaItem(fromIndex, toIndex)
        val cur = _state.value.currentIndex
        val newCur = when {
            cur == fromIndex -> toIndex
            fromIndex < cur && toIndex >= cur -> cur - 1
            fromIndex > cur && toIndex <= cur -> cur + 1
            else -> cur
        }
        _state.update { it.copy(queue = q, currentIndex = newCur) }
    }

    fun jumpToQueueIndex(index: Int) {
        val q = _state.value.queue
        if (index !in q.indices) return
        mediaController?.seekToDefaultPosition(index)
        mediaController?.play()
        _state.update {
            it.copy(currentIndex = index, currentTrack = q[index], errorMessage = null)
        }
        onTrackBecameActive(q[index])
    }

    private fun applyQueueToPlayer(tracks: List<VybesTrack>, startIndex: Int, autoPlay: Boolean) {
        val controller = mediaController ?: return
        val items = tracks.map { it.toMediaItem() }
        controller.setMediaItems(items, startIndex, 0L)
        controller.prepare()
        controller.shuffleModeEnabled = _state.value.shuffleEnabled
        controller.repeatMode = when (_state.value.repeatMode) {
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
        }
        controller.playbackParameters = PlaybackParameters(_state.value.playbackSpeed)
        if (autoPlay) controller.play()
    }

    fun togglePlayPause() {
        val controller = mediaController ?: return
        if (controller.isPlaying) {
            com.example.call.VybesCallRuntime.onUserManualPauseSocial()
            controller.pause()
        } else {
            if (com.example.call.VybesCallRuntime.isCallAudioActive()) return
            onStartExternalPause?.invoke()
            if (controller.playbackState == Player.STATE_ENDED) {
                controller.seekTo(0L)
            }
            if (controller.playbackState == Player.STATE_IDLE && _state.value.currentTrack != null) {
                applyQueueToPlayer(_state.value.queue, _state.value.currentIndex.coerceAtLeast(0), autoPlay = true)
            } else {
                controller.play()
            }
        }
    }

    fun pauseForExternalCall() {
        val controller = mediaController ?: return
        if (controller.isPlaying) {
            controller.pause()
        }
    }

    fun resumeAfterExternalCall() {
        if (com.example.call.VybesCallRuntime.isCallAudioActive()) return
        val controller = mediaController ?: return
        if (_state.value.currentTrack != null && !controller.isPlaying) {
            onStartExternalPause?.invoke()
            controller.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceIn(0L, resolveDurationMs().coerceAtLeast(0L))
        mediaController?.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped) }
    }

    fun next() {
        val controller = mediaController ?: return
        if (controller.hasNextMediaItem()) {
            controller.seekToNextMediaItem()
            controller.play()
        } else if (_state.value.queue.isNotEmpty()) {
            controller.seekToDefaultPosition(0)
            controller.play()
        }
    }

    fun previous() {
        val controller = mediaController ?: return
        if (controller.currentPosition > 3000L) {
            controller.seekTo(0L)
        } else if (controller.hasPreviousMediaItem()) {
            controller.seekToPreviousMediaItem()
            controller.play()
        } else {
            controller.seekTo(0L)
        }
    }

    fun toggleShuffle() {
        val next = !_state.value.shuffleEnabled
        mediaController?.shuffleModeEnabled = next
        _state.update { it.copy(shuffleEnabled = next) }
    }

    fun cycleRepeatMode() {
        val next = when (_state.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        mediaController?.repeatMode = when (next) {
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
        }
        _state.update { it.copy(repeatMode = next) }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        mediaController?.playbackParameters = PlaybackParameters(clamped)
        _state.update { it.copy(playbackSpeed = clamped) }
    }

    fun setSleepTimer(option: SleepTimerOption) {
        sleepJob?.cancel()
        val minutes = option.minutes
        if (minutes == null) {
            _state.update { it.copy(sleepTimerOption = SleepTimerOption.OFF, sleepRemainingSeconds = 0L) }
            return
        }
        var remaining = minutes * 60L
        _state.update { it.copy(sleepTimerOption = option, sleepRemainingSeconds = remaining) }
        sleepJob = scope.launch {
            while (remaining > 0) {
                delay(1000L)
                remaining -= 1L
                _state.update { it.copy(sleepRemainingSeconds = remaining) }
            }
            mediaController?.pause()
            _state.update { it.copy(sleepTimerOption = SleepTimerOption.OFF, sleepRemainingSeconds = 0L) }
        }
    }

    fun pauseForExternalMedia() {
        if (mediaController?.isPlaying == true) {
            mediaController?.pause()
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    private fun ensureAudioEffectsAttached() {
        val sessionId = VybesAudioEngineBridge.activePlayer?.audioSessionId ?: return
        if (sessionId <= 0 || sessionId == attachedAudioSessionId) return
        releaseAudioEffects()
        attachedAudioSessionId = sessionId
        runCatching {
            val eq = Equalizer(0, sessionId).apply { enabled = true }
            equalizer = eq
            val range = eq.bandLevelRange
            val bands = (0 until eq.numberOfBands.toInt()).map { i ->
                val band = i.toShort()
                EqBandState(
                    index = band,
                    centerFreqHz = eq.getCenterFreq(band) / 1000,
                    levelMb = eq.getBandLevel(band),
                    minMb = range[0],
                    maxMb = range[1]
                )
            }
            _state.update { it.copy(eqBands = bands, eqAvailable = true) }
        }.onFailure {
            _state.update { it.copy(eqAvailable = false) }
        }
        runCatching {
            val boost = BassBoost(0, sessionId).apply { enabled = true }
            bassBoost = boost
            _state.update { it.copy(bassBoostAvailable = boost.strengthSupported, bassBoostStrength = boost.roundedStrength.toInt()) }
        }.onFailure {
            _state.update { it.copy(bassBoostAvailable = false) }
        }
    }

    fun setEqBandLevel(bandIndex: Short, levelMb: Short) {
        val eq = equalizer ?: return
        runCatching {
            val clamped = levelMb.coerceIn(eq.bandLevelRange[0], eq.bandLevelRange[1])
            eq.setBandLevel(bandIndex, clamped)
            _state.update { current ->
                current.copy(
                    eqBands = current.eqBands.map {
                        if (it.index == bandIndex) it.copy(levelMb = clamped) else it
                    }
                )
            }
        }
    }

    fun setBassBoost(strength: Int) {
        val boost = bassBoost ?: return
        val clamped = strength.coerceIn(0, 1000).toShort()
        runCatching {
            boost.setStrength(clamped)
            _state.update { it.copy(bassBoostStrength = clamped.toInt()) }
        }
    }

    private fun releaseAudioEffects() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        equalizer = null
        bassBoost = null
    }

    private fun VybesTrack.toMediaItem(): MediaItem {
        val resolvedUri = localUri.takeIf { it.isNotBlank() } ?: streamUrl
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album.ifBlank { "VYBES" })
            .setArtworkUri(artworkUrl.takeIf { it.isNotBlank() }?.let { Uri.parse(it) })
            .build()
        return MediaItem.Builder()
            .setMediaId(trackId)
            .setUri(resolvedUri)
            .setMediaMetadata(metadata)
            .build()
    }

    companion object {
        private const val TAG = "MusicPlayerCtrl"

        @Volatile
        private var instance: MusicPlayerController? = null

        fun getInstance(context: Context): MusicPlayerController {
            return instance ?: synchronized(this) {
                instance ?: MusicPlayerController(context).also { instance = it }
            }
        }
    }
}

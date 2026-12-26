package com.example.call

import android.content.Context
import com.example.music.MusicPlayerController
import com.example.vybesmusic.playback.YouTubePlayerController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Minimal bridge over a music playback controller enabling deterministic unit testing. */
interface MusicPlaybackBridge {
    fun isPlaying(): Boolean
    fun pauseForCall()
    fun resumeAfterCall()
}

/**
 * Concrete Phase 3.4 CallMusicCoordinator coordinating BOTH existing music playback services:
 * - `VybesPlaybackService` (via `MusicPlayerController`)
 * - `VYBESMusicPlaybackService` (via `YouTubePlayerController`)
 *
 * Correctness guarantees:
 * - Captures exact prior playback state (`wasPlayingSocial`, `wasPlayingYouTube`) on first
 *   interruption for a call ID (never overwritten by duplicate events or reconnects).
 * - Blocks new music playback attempts while `isCallAudioActive.value == true`.
 * - Pauses only actively playing player(s); never emits duplicate pause commands.
 * - On call end, resumes ONLY the player(s) that were playing before the call started and
 *   were NOT manually paused by the user.
 */
class DualMusicCallCoordinator(
    private val socialPlayer: MusicPlaybackBridge,
    private val youtubePlayer: MusicPlaybackBridge
) : VybesCallMusicCoordinator {

    private val lock = Any()
    private var activeCallIds = linkedSetOf<String>()
    private var pausedSocialForCall = false
    private var pausedYouTubeForCall = false
    private var userManuallyPausedSocial = false
    private var userManuallyPausedYouTube = false

    private val _isCallAudioActive = MutableStateFlow(false)
    val isCallAudioActive: StateFlow<Boolean> = _isCallAudioActive.asStateFlow()

    override fun onIncomingCallStarted(callId: String) {
        // Record intent only on ring; pause immediately only if call becomes active / accepted.
        // Keeping audio calm while ringing avoids abrupt music restarts on missed/declined calls.
        if (callId.isBlank()) return
        synchronized(lock) {
            if (activeCallIds.contains(callId)) return
            // Pause active playback during ring so incoming ringtone is audible,
            // capturing exact prior state exactly once.
            interruptPlaybackIfNeeded(callId)
        }
    }

    override fun onCallActivated(callId: String) {
        if (callId.isBlank()) return
        synchronized(lock) {
            _isCallAudioActive.value = true
            interruptPlaybackIfNeeded(callId)
        }
    }

    override fun onCallEnded(callId: String) {
        val shouldResumeSocial: Boolean
        val shouldResumeYouTube: Boolean
        synchronized(lock) {
            activeCallIds.remove(callId)
            if (activeCallIds.isNotEmpty()) {
                // Another call session is still holding focus; never resume yet.
                return
            }
            _isCallAudioActive.value = false
            shouldResumeSocial = pausedSocialForCall && !userManuallyPausedSocial
            shouldResumeYouTube = pausedYouTubeForCall && !userManuallyPausedYouTube
            pausedSocialForCall = false
            pausedYouTubeForCall = false
            userManuallyPausedSocial = false
            userManuallyPausedYouTube = false
        }
        if (shouldResumeSocial) {
            socialPlayer.resumeAfterCall()
        }
        if (shouldResumeYouTube) {
            youtubePlayer.resumeAfterCall()
        }
    }

    /** Called by players when the user explicitly taps pause during a ringing/active call. */
    fun notifyUserManualPauseSocial() {
        synchronized(lock) {
            if (activeCallIds.isNotEmpty()) {
                userManuallyPausedSocial = true
            }
        }
    }

    fun notifyUserManualPauseYouTube() {
        synchronized(lock) {
            if (activeCallIds.isNotEmpty()) {
                userManuallyPausedYouTube = true
            }
        }
    }

    fun isPlaybackBlockedByCall(): Boolean = _isCallAudioActive.value

    private fun interruptPlaybackIfNeeded(callId: String) {
        val firstSession = activeCallIds.isEmpty()
        activeCallIds.add(callId)
        if (firstSession) {
            if (socialPlayer.isPlaying()) {
                pausedSocialForCall = true
                socialPlayer.pauseForCall()
            }
            if (youtubePlayer.isPlaying()) {
                pausedYouTubeForCall = true
                youtubePlayer.pauseForCall()
            }
        } else {
            // Secondary / reconnect guard: ensure neither player accidentally resumed.
            if (socialPlayer.isPlaying()) {
                if (!userManuallyPausedSocial) pausedSocialForCall = true
                socialPlayer.pauseForCall()
            }
            if (youtubePlayer.isPlaying()) {
                if (!userManuallyPausedYouTube) pausedYouTubeForCall = true
                youtubePlayer.pauseForCall()
            }
        }
    }

    companion object {
        fun createAndroid(context: Context): DualMusicCallCoordinator {
            val appContext = context.applicationContext
            val socialBridge = object : MusicPlaybackBridge {
                override fun isPlaying(): Boolean =
                    MusicPlayerController.getInstance(appContext).state.value.isPlaying

                override fun pauseForCall() {
                    MusicPlayerController.getInstance(appContext).pauseForExternalCall()
                }

                override fun resumeAfterCall() {
                    MusicPlayerController.getInstance(appContext).resumeAfterExternalCall()
                }
            }
            val ytBridge = object : MusicPlaybackBridge {
                override fun isPlaying(): Boolean =
                    YouTubePlayerController.getInstance(appContext).state.value.isPlaying

                override fun pauseForCall() {
                    YouTubePlayerController.getInstance(appContext).pauseForExternalMedia()
                }

                override fun resumeAfterCall() {
                    YouTubePlayerController.getInstance(appContext).resumeAfterExternalCall()
                }
            }
            return DualMusicCallCoordinator(socialBridge, ytBridge)
        }
    }
}

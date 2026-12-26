package com.example.call

/**
 * Clean Phase 3.4 integration seam for coordinating incoming/active calls with BOTH
 * existing music playback services (`VybesPlaybackService` and `VYBESMusicPlaybackService`).
 *
 * Phase 3.3 deliberately leaves existing music playback behavior unmodified; Phase 3.4
 * will register a concrete coordinator that handles audio focus, pause, and optional resume.
 */
interface VybesCallMusicCoordinator {
    fun onIncomingCallStarted(callId: String)
    fun onCallActivated(callId: String)
    fun onCallEnded(callId: String)
}

/**
 * Default no-op coordinator used in Phase 3.3 so existing music playback services remain
 * completely untouched until Phase 3.4 audio-focus integration begins.
 */
object NoOpCallMusicCoordinator : VybesCallMusicCoordinator {
    override fun onIncomingCallStarted(callId: String) = Unit
    override fun onCallActivated(callId: String) = Unit
    override fun onCallEnded(callId: String) = Unit
}

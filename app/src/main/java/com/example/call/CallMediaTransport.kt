package com.example.call

import android.content.Context
import android.util.Log
import android.view.View
import io.livekit.android.ConnectOptions
import io.livekit.android.LiveKit
import io.livekit.android.RoomOptions
import io.livekit.android.events.DisconnectReason
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.Room
import io.livekit.android.room.participant.ConnectionQuality
import io.livekit.android.room.participant.RemoteParticipant
import io.livekit.android.room.track.CameraPosition
import io.livekit.android.room.track.LocalVideoTrack
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoTrack
import livekit.org.webrtc.RendererCommon
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

enum class MediaConnectionState {
    IDLE,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    DISCONNECTED,
    FAILED
}

enum class CallNetworkQuality {
    EXCELLENT,
    GOOD,
    POOR,
    LOST,
    UNKNOWN
}

enum class CameraFacing {
    FRONT,
    BACK
}

/** Opaque handle wrapping a platform video track without exposing LiveKit types outside this file. */
interface CallVideoTrackHandle

data class RemoteCallParticipant(
    val identity: String,
    val name: String,
    val isSpeaking: Boolean = false,
    val isMicMuted: Boolean = false,
    val isVideoEnabled: Boolean = false,
    val quality: CallNetworkQuality = CallNetworkQuality.UNKNOWN,
    val videoTrack: CallVideoTrackHandle? = null
)

sealed interface CallMediaEvent {
    data object Connected : CallMediaEvent
    data object Reconnecting : CallMediaEvent
    data object Reconnected : CallMediaEvent
    data class Disconnected(val remoteTerminated: Boolean, val reason: String) : CallMediaEvent
    data class ConnectionFailed(val safeReason: String) : CallMediaEvent
    data class ParticipantsUpdated(val participants: List<RemoteCallParticipant>) : CallMediaEvent
    data class LocalQualityChanged(val quality: CallNetworkQuality) : CallMediaEvent
    data class LocalVideoTrackUpdated(val track: CallVideoTrackHandle?) : CallMediaEvent
}

/** Pure policy governing proactive token refresh lead time and exponential reconnect backoff. */
object CallTokenRefreshPolicy {
    const val DEFAULT_REFRESH_LEAD_SEC = 120L
    const val MIN_REFRESH_DELAY_MS = 10_000L
    const val MAX_RECONNECT_ATTEMPTS = 5

    fun computeRefreshDelayMs(
        expiresAtEpochSec: Long,
        nowEpochSec: Long,
        leadSec: Long = DEFAULT_REFRESH_LEAD_SEC
    ): Long {
        if (expiresAtEpochSec <= nowEpochSec) return 0L
        val remainingSec = expiresAtEpochSec - nowEpochSec
        val targetDelaySec = (remainingSec - leadSec).coerceAtLeast(MIN_REFRESH_DELAY_MS / 1000L)
        return (targetDelaySec * 1000L).coerceAtMost(remainingSec * 1000L)
    }

    fun isExpiringSoon(
        expiresAtEpochSec: Long,
        nowEpochSec: Long,
        leadSec: Long = DEFAULT_REFRESH_LEAD_SEC
    ): Boolean = expiresAtEpochSec > 0L && (expiresAtEpochSec - nowEpochSec) <= leadSec

    fun reconnectBackoffMs(attempt: Int): Long {
        val clamped = attempt.coerceIn(1, MAX_RECONNECT_ATTEMPTS)
        return (1_000L shl (clamped - 1)).coerceAtMost(16_000L)
    }
}

/**
 * Provider-agnostic surface renderer contract so Compose video call UIs never import
 * LiveKit or WebRTC classes directly.
 */
interface CallVideoSurfaceController {
    fun createRendererView(context: Context): View
    fun bindTrack(view: View, track: CallVideoTrackHandle?, mirror: Boolean)
    fun releaseRendererView(view: View)
}

/**
 * Provider-agnostic media transport interface.
 * Keeps `VybesCallEngine` and all UI/feature modules completely decoupled from LiveKit SDK types.
 */
interface CallMediaTransport {
    val events: Flow<CallMediaEvent>
    val videoSurfaceController: CallVideoSurfaceController?
        get() = null
    suspend fun connect(url: String, token: String, enableMic: Boolean, enableCamera: Boolean): Result<Unit>
    suspend fun disconnect()
    suspend fun setMicrophoneEnabled(enabled: Boolean): Result<Unit>
    suspend fun setCameraEnabled(enabled: Boolean): Result<Unit>
    suspend fun switchCamera(facing: CameraFacing): Result<Unit>
    fun release()
}

private class LiveKitVideoTrackHandle(val rawTrack: Track) : CallVideoTrackHandle

/**
 * Production LiveKit Android SDK (`io.livekit:livekit-android:2.32.0`) transport.
 *
 * This is intentionally the ONLY class in the VYBES codebase that imports `io.livekit.android.*`.
 * - Never persists or logs JWT tokens.
 * - Uses LiveKit's built-in signalling/ICE transport (no SDP/ICE in Firestore).
 * - Configures `adaptiveStream = true` and `dynacast = true` for resilient mobile calls.
 */
class LiveKitMediaTransport(
    context: Context
) : CallMediaTransport {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _events = MutableSharedFlow<CallMediaEvent>(extraBufferCapacity = 32)
    override val events: Flow<CallMediaEvent> = _events.asSharedFlow()

    @Volatile
    private var room: Room? = null
    private var eventJob: Job? = null

    private val boundTracks = java.util.WeakHashMap<TextureViewRenderer, VideoTrack>()
    private val initializedRenderers = java.util.Collections.newSetFromMap(java.util.WeakHashMap<TextureViewRenderer, Boolean>())

    override val videoSurfaceController: CallVideoSurfaceController = object : CallVideoSurfaceController {
        override fun createRendererView(context: Context): View {
            val view = TextureViewRenderer(context)
            view.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
            view.setEnableHardwareScaler(true)
            room?.let { activeRoom ->
                runCatching {
                    activeRoom.initVideoRenderer(view)
                    initializedRenderers.add(view)
                }
            }
            return view
        }

        override fun bindTrack(view: View, track: CallVideoTrackHandle?, mirror: Boolean) {
            val renderer = view as? TextureViewRenderer ?: return
            val activeRoom = room
            if (activeRoom != null && renderer !in initializedRenderers) {
                runCatching {
                    activeRoom.initVideoRenderer(renderer)
                    initializedRenderers.add(renderer)
                }
            }
            runCatching { renderer.setMirror(mirror) }

            val nextTrack = (track as? LiveKitVideoTrackHandle)?.rawTrack as? VideoTrack
            val prevTrack = boundTracks[renderer]
            if (prevTrack === nextTrack) return

            if (prevTrack != null) {
                runCatching { prevTrack.removeRenderer(renderer) }
                boundTracks.remove(renderer)
            }
            if (nextTrack != null && renderer in initializedRenderers) {
                runCatching {
                    nextTrack.addRenderer(renderer)
                    boundTracks[renderer] = nextTrack
                }
            } else {
                runCatching { renderer.clearImage() }
            }
        }

        override fun releaseRendererView(view: View) {
            val renderer = view as? TextureViewRenderer ?: return
            boundTracks.remove(renderer)?.let { prev ->
                runCatching { prev.removeRenderer(renderer) }
            }
            initializedRenderers.remove(renderer)
            runCatching { renderer.release() }
        }
    }

    override suspend fun connect(
        url: String,
        token: String,
        enableMic: Boolean,
        enableCamera: Boolean
    ): Result<Unit> {
        if (url.isBlank() || token.isBlank()) {
            return Result.failure(IllegalArgumentException("Missing media connection parameters."))
        }
        return try {
            cleanupRoom()
            val newRoom = LiveKit.create(
                appContext = appContext,
                options = RoomOptions(
                    adaptiveStream = true,
                    dynacast = true
                )
            )
            room = newRoom
            observeRoomEvents(newRoom)

            // Never log `token`; `url` is validated wss:// server endpoint.
            newRoom.connect(
                url = url,
                token = token,
                options = ConnectOptions(autoSubscribe = true)
            )

            if (enableMic) {
                runCatching { newRoom.localParticipant.setMicrophoneEnabled(true) }
            }
            if (enableCamera) {
                runCatching { newRoom.localParticipant.setCameraEnabled(true) }
            }
            emitLocalVideoTrack(newRoom)
            emitRemoteParticipants(newRoom)
            _events.tryEmit(CallMediaEvent.Connected)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "LiveKit connect failed: ${e.javaClass.simpleName}")
            cleanupRoom()
            val safeMsg = "Unable to connect media (${e.javaClass.simpleName})."
            _events.tryEmit(CallMediaEvent.ConnectionFailed(safeMsg))
            Result.failure(IllegalStateException(safeMsg))
        }
    }

    override suspend fun disconnect() {
        cleanupRoom()
        _events.tryEmit(CallMediaEvent.Disconnected(remoteTerminated = false, reason = "LOCAL"))
    }

    override suspend fun setMicrophoneEnabled(enabled: Boolean): Result<Unit> {
        val activeRoom = room ?: return Result.failure(IllegalStateException("Call is not connected."))
        return try {
            activeRoom.localParticipant.setMicrophoneEnabled(enabled)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "Microphone toggle failed: ${e.javaClass.simpleName}")
            Result.failure(IllegalStateException("Microphone control failed."))
        }
    }

    override suspend fun setCameraEnabled(enabled: Boolean): Result<Unit> {
        val activeRoom = room ?: return Result.failure(IllegalStateException("Call is not connected."))
        return try {
            activeRoom.localParticipant.setCameraEnabled(enabled)
            emitLocalVideoTrack(activeRoom)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "Camera toggle failed: ${e.javaClass.simpleName}")
            Result.failure(IllegalStateException("Camera control failed."))
        }
    }

    override suspend fun switchCamera(facing: CameraFacing): Result<Unit> {
        val activeRoom = room ?: return Result.failure(IllegalStateException("Call is not connected."))
        return try {
            val pub = activeRoom.localParticipant.getTrackPublication(Track.Source.CAMERA)
            val localTrack = pub?.track as? LocalVideoTrack
                ?: return Result.failure(IllegalStateException("No active local video track."))
            val position = if (facing == CameraFacing.FRONT) {
                CameraPosition.FRONT
            } else {
                CameraPosition.BACK
            }
            localTrack.switchCamera(position = position)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "Camera switch failed: ${e.javaClass.simpleName}")
            Result.failure(IllegalStateException("Camera switch failed."))
        }
    }

    override fun release() {
        cleanupRoom()
    }

    private fun observeRoomEvents(targetRoom: Room) {
        eventJob?.cancel()
        eventJob = scope.launch {
            targetRoom.events.collect { event ->
                when (event) {
                    is RoomEvent.Connected -> {
                        emitRemoteParticipants(targetRoom)
                        _events.tryEmit(CallMediaEvent.Connected)
                    }
                    is RoomEvent.Reconnecting -> _events.tryEmit(CallMediaEvent.Reconnecting)
                    is RoomEvent.Reconnected -> {
                        emitRemoteParticipants(targetRoom)
                        _events.tryEmit(CallMediaEvent.Reconnected)
                    }
                    is RoomEvent.Disconnected -> {
                        val reason = event.reason ?: DisconnectReason.UNKNOWN_REASON
                        val remoteEnded = reason in setOf(
                            DisconnectReason.PARTICIPANT_REMOVED,
                            DisconnectReason.ROOM_DELETED,
                            DisconnectReason.DUPLICATE_IDENTITY,
                            DisconnectReason.ROOM_CLOSED
                        )
                        _events.tryEmit(
                            CallMediaEvent.Disconnected(
                                remoteTerminated = remoteEnded,
                                reason = reason.name
                            )
                        )
                    }
                    is RoomEvent.FailedToConnect -> {
                        _events.tryEmit(
                            CallMediaEvent.ConnectionFailed(
                                "Media connection failed (${event.error.javaClass.simpleName})."
                            )
                        )
                    }
                    is RoomEvent.ParticipantConnected,
                    is RoomEvent.ParticipantDisconnected,
                    is RoomEvent.TrackSubscribed,
                    is RoomEvent.TrackUnsubscribed,
                    is RoomEvent.TrackMuted,
                    is RoomEvent.TrackUnmuted,
                    is RoomEvent.ActiveSpeakersChanged -> emitRemoteParticipants(targetRoom)
                    is RoomEvent.TrackPublished -> {
                        if (event.participant == targetRoom.localParticipant) emitLocalVideoTrack(targetRoom)
                    }
                    is RoomEvent.TrackUnpublished -> {
                        if (event.participant == targetRoom.localParticipant) emitLocalVideoTrack(targetRoom)
                    }
                    is RoomEvent.ConnectionQualityChanged -> {
                        val mapped = mapQuality(event.quality)
                        if (event.participant == targetRoom.localParticipant) {
                            _events.tryEmit(CallMediaEvent.LocalQualityChanged(mapped))
                        } else {
                            emitRemoteParticipants(targetRoom)
                        }
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun emitLocalVideoTrack(activeRoom: Room) {
        val track = activeRoom.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track
        _events.tryEmit(CallMediaEvent.LocalVideoTrackUpdated(track?.let(::LiveKitVideoTrackHandle)))
    }

    private fun emitRemoteParticipants(activeRoom: Room) {
        val list = activeRoom.remoteParticipants.values.map(::mapRemoteParticipant)
        _events.tryEmit(CallMediaEvent.ParticipantsUpdated(list))
    }

    private fun mapRemoteParticipant(p: RemoteParticipant): RemoteCallParticipant {
        val videoPub = p.getTrackPublication(Track.Source.CAMERA)
        val audioPub = p.getTrackPublication(Track.Source.MICROPHONE)
        return RemoteCallParticipant(
            identity = p.identity?.value.orEmpty(),
            name = p.name.orEmpty().ifBlank { "VYBES User" },
            isSpeaking = p.isSpeaking,
            isMicMuted = audioPub?.muted ?: true,
            isVideoEnabled = videoPub != null && !videoPub.muted,
            quality = mapQuality(p.connectionQuality),
            videoTrack = videoPub?.track?.let(::LiveKitVideoTrackHandle)
        )
    }

    private fun mapQuality(quality: ConnectionQuality): CallNetworkQuality = when (quality) {
        ConnectionQuality.EXCELLENT -> CallNetworkQuality.EXCELLENT
        ConnectionQuality.GOOD -> CallNetworkQuality.GOOD
        ConnectionQuality.POOR -> CallNetworkQuality.POOR
        ConnectionQuality.LOST -> CallNetworkQuality.LOST
        ConnectionQuality.UNKNOWN -> CallNetworkQuality.UNKNOWN
    }

    private fun cleanupRoom() {
        eventJob?.cancel()
        eventJob = null
        val old = room
        room = null
        if (old != null) {
            runCatching { old.disconnect() }
            runCatching { old.release() }
        }
    }

    companion object {
        private const val TAG = "LiveKitMediaTransport"
    }
}

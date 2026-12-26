package com.example.call

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.telecom.DisconnectCause
import android.util.Log
import com.example.data.firebase.VybesBackendError
import com.example.data.model.CallMode
import com.example.data.model.CallParticipantRole
import com.example.data.model.CallParticipantStatus
import com.example.data.model.CallState
import com.example.data.model.CallType
import kotlinx.coroutines.CoroutineDispatcher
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

/** Abstraction for observing real Android network changes cleanly in tests. */
interface CallConnectivityObserver {
    fun start(onNetworkAvailable: () -> Unit, onNetworkLost: () -> Unit)
    fun stop()
}

class AndroidCallConnectivityObserver(
    context: Context
) : CallConnectivityObserver {
    private val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private var callback: ConnectivityManager.NetworkCallback? = null

    override fun start(onNetworkAvailable: () -> Unit, onNetworkLost: () -> Unit) {
        stop()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = onNetworkAvailable()
            override fun onLost(network: Network) = onNetworkLost()
        }
        callback = cb
        runCatching {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, cb)
        }
    }

    override fun stop() {
        val existing = callback ?: return
        callback = null
        runCatching { cm.unregisterNetworkCallback(existing) }
    }
}

object NoOpCallConnectivityObserver : CallConnectivityObserver {
    override fun start(onNetworkAvailable: () -> Unit, onNetworkLost: () -> Unit) = Unit
    override fun stop() = Unit
}

data class CallEnginePermissions(
    val hasRecordAudio: Boolean = false,
    val hasCamera: Boolean = false
)

data class CallEngineState(
    val callId: String? = null,
    val callType: CallType = CallType.AUDIO,
    val mode: CallMode = CallMode.DIRECT,
    val role: CallParticipantRole = CallParticipantRole.PARTICIPANT,
    val peerLabel: String = "",
    val connectionState: MediaConnectionState = MediaConnectionState.IDLE,
    val isMicrophoneMuted: Boolean = false,
    val isCameraEnabled: Boolean = false,
    val cameraFacing: CameraFacing = CameraFacing.FRONT,
    val videoDowngradedToAudio: Boolean = false,
    val localVideoTrack: CallVideoTrackHandle? = null,
    val remoteParticipants: List<RemoteCallParticipant> = emptyList(),
    val localQuality: CallNetworkQuality = CallNetworkQuality.UNKNOWN,
    val audioRouting: CallAudioRoutingState = CallAudioRoutingState(),
    val reconnectAttempt: Int = 0,
    val networkAvailable: Boolean = true,
    val connectedAtMs: Long = 0L,
    val lastError: String? = null,
    val terminalReason: String? = null
)

/**
 * UI-independent calling engine coordinating:
 * - Authoritative Firestore validation + Cloud Functions token lifecycle (`joinCall`, `refreshCallToken`, `leaveCall`, `endCall`)
 * - Isolated `CallMediaTransport` (`LiveKitMediaTransport` in production)
 * - Modern `CallAudioController` (`AudioFocusRequest` + `setCommunicationDevice` + `BLUETOOTH_CONNECT`)
 * - Dual-player `VybesCallMusicCoordinator`
 * - `VybesTelecomGateway` (syncs active/disconnect strictly with real media state, zero duplicates)
 * - `CallServiceController` & `CallNotificationSink`
 * - Network change observation, exponential reconnect backoff, proactive token refresh, and automatic video->audio downgrade
 *
 * Security invariants:
 * - Tokens live strictly in `@Volatile private var inMemoryGrant` and are wiped on disconnect/failure.
 * - Never writes tokens to Firestore, DataStore, SharedPreferences, Intents, or logs.
 * - Never sends SDP or ICE candidates to Firestore.
 * - Refuses to join terminal or unauthorized calls.
 * - Refuses to activate camera capture without runtime CAMERA permission and video call modality.
 */
class VybesCallEngine(
    private val authoritativeReader: CallAuthoritativeReader,
    private val signaling: CallSignalingActions,
    private val mediaTransport: CallMediaTransport,
    private val audioController: CallAudioController,
    private val musicCoordinator: VybesCallMusicCoordinator,
    private val telecom: VybesTelecomGateway,
    private val serviceController: CallServiceController,
    private val notifications: CallNotificationSink,
    private val connectivityObserver: CallConnectivityObserver = NoOpCallConnectivityObserver,
    private val clockEpochSec: () -> Long = { System.currentTimeMillis() / 1000L },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    dispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val _state = MutableStateFlow(CallEngineState())
    val state: StateFlow<CallEngineState> = _state.asStateFlow()

    @Volatile
    private var inMemoryGrant: CallMediaGrant? = null

    @Volatile
    private var currentPermissions = CallEnginePermissions()

    private var eventJob: Job? = null
    private var audioStateJob: Job? = null
    private var tokenRefreshJob: Job? = null
    private var reconnectJob: Job? = null
    private var poorQualityStreak = 0
    private var intentionalDisconnect = false

    init {
        eventJob = scope.launch {
            mediaTransport.events.collect(::handleMediaEvent)
        }
        audioStateJob = scope.launch {
            audioController.routingState.collect { routing ->
                _state.update { it.copy(audioRouting = routing) }
            }
        }
    }

    fun videoSurfaceController(): CallVideoSurfaceController? = mediaTransport.videoSurfaceController

    /**
     * Authoritatively validates and connects to a call via `joinCall`, or attaches an already-issued
     * transient in-memory grant returned by `VybesIncomingCallCoordinator.handleAnswer()`.
     */
    suspend fun joinCall(
        callId: String,
        permissions: CallEnginePermissions,
        preIssuedGrant: JoinCallResult? = null,
        startWithCameraDisabled: Boolean = false
    ): Result<Unit> {
        if (callId.isBlank()) {
            return failAndRecord("Invalid call ID.")
        }
        currentPermissions = permissions
        intentionalDisconnect = false
        poorQualityStreak = 0

        val uid = authoritativeReader.currentUid()
            ?: return failAndCleanup(callId, "Authentication required to join a call.", DisconnectCause.ERROR)

        val authSnap = try {
            authoritativeReader.fetch(callId, uid)
        } catch (e: Exception) {
            return failAndCleanup(callId, "Unable to verify call authorization.", DisconnectCause.ERROR)
        } ?: return failAndCleanup(callId, "Call not found or unauthorized.", DisconnectCause.ERROR)

        val call = authSnap.call
        if (call.isTerminal() || call.isRingExpired(clockMs())) {
            return failAndCleanup(callId, "This call is no longer active.", DisconnectCause.REMOTE)
        }
        if (uid !in call.memberUids) {
            return failAndCleanup(callId, "Not authorized for this call.", DisconnectCause.ERROR)
        }
        val status = authSnap.participant?.parsedStatus()
        if (status == CallParticipantStatus.KICKED || status == CallParticipantStatus.DECLINED) {
            return failAndCleanup(callId, "Participant is not permitted to join.", DisconnectCause.ERROR)
        }
        if (call.invitedUids.isNotEmpty() && uid != call.initiatorId && uid !in call.invitedUids) {
            return failAndCleanup(callId, "Not invited to this call.", DisconnectCause.ERROR)
        }

        val joinResult = if (preIssuedGrant != null && preIssuedGrant.callId == callId) {
            preIssuedGrant
        } else {
            val res = signaling.joinCall(callId)
            val value = res.getOrNull()
            if (value == null) {
                val errMsg = safeErrorMessage(res.exceptionOrNull(), "Unable to obtain call authorization.")
                return failAndCleanup(callId, errMsg, DisconnectCause.ERROR)
            }
            value
        }

        val grant = joinResult.media
        if (grant.token.isBlank() || grant.url.isBlank()) {
            return failAndCleanup(callId, "Received invalid media authorization.", DisconnectCause.ERROR)
        }

        inMemoryGrant = grant
        val callType = call.parsedType()
        val peerLabel = call.initiatorName.ifBlank { "VYBES User" }
        val allowMic = permissions.hasRecordAudio
        val allowCamera = callType == CallType.VIDEO && permissions.hasCamera && !startWithCameraDisabled

        _state.update {
            CallEngineState(
                callId = callId,
                callType = callType,
                mode = call.parsedMode(),
                role = joinResult.role,
                peerLabel = peerLabel,
                connectionState = MediaConnectionState.CONNECTING,
                isMicrophoneMuted = !allowMic,
                isCameraEnabled = allowCamera,
                cameraFacing = CameraFacing.FRONT,
                audioRouting = audioController.routingState.value
            )
        }

        musicCoordinator.onCallActivated(callId)
        audioController.acquireCallAudio(preferSpeaker = callType == CallType.VIDEO)
        notifications.cancelIncomingCall(callId)
        notifications.showOngoingCall(callId, peerLabel, callType, call.conversationId, call.parsedMode())
        serviceController.startOngoing(callId, peerLabel, callType, call.conversationId, call.parsedMode())
        observeConnectivity()

        val connectResult = mediaTransport.connect(
            url = grant.url,
            token = grant.token,
            enableMic = allowMic,
            enableCamera = allowCamera
        )
        if (connectResult.isFailure) {
            val errMsg = safeErrorMessage(connectResult.exceptionOrNull(), "Unable to connect call media.")
            return failAndCleanup(callId, errMsg, DisconnectCause.ERROR)
        }

        // Only mark Telecom active once media is actually connected (avoid duplicate registrations).
        if (telecom.hasActiveCall(callId)) {
            telecom.markActive(callId)
        } else {
            telecom.addCall(
                request = TelecomCallRequest(
                    callId = callId,
                    displayName = peerLabel,
                    callType = callType,
                    isIncoming = uid != call.initiatorId
                ),
                callbacks = TelecomCallbacks(
                    onAnswer = { _, _ -> Unit },
                    onDisconnect = { id, _ -> leaveActiveCall(id, endForAll = false) },
                    onSetActive = { _ -> audioController.acquireCallAudio(preferSpeaker = callType == CallType.VIDEO) },
                    onSetInactive = { _ -> audioController.setMicrophoneMuted(true) }
                )
            )
            telecom.markActive(callId)
        }

        _state.update {
            it.copy(
                connectionState = MediaConnectionState.CONNECTED,
                connectedAtMs = if (it.connectedAtMs > 0L) it.connectedAtMs else clockMs(),
                reconnectAttempt = 0,
                lastError = null
            )
        }
        scheduleTokenRefresh(callId, grant.expiresAtEpochSec)
        return Result.success(Unit)
    }

    suspend fun reconnect(): Result<Unit> {
        val current = _state.value
        val callId = current.callId ?: return Result.failure(IllegalStateException("No active call."))
        if (intentionalDisconnect) return Result.failure(IllegalStateException("Call already disconnected."))

        val nextAttempt = current.reconnectAttempt + 1
        if (nextAttempt > CallTokenRefreshPolicy.MAX_RECONNECT_ATTEMPTS) {
            cleanupSession(callId, DisconnectCause.ERROR, "RECONNECT_EXHAUSTED")
            return Result.failure(IllegalStateException("Reconnection failed after max attempts."))
        }

        _state.update {
            it.copy(
                connectionState = MediaConnectionState.RECONNECTING,
                reconnectAttempt = nextAttempt
            )
        }

        val nowSec = clockEpochSec()
        val grant = inMemoryGrant
        val effectiveGrant = if (grant == null || CallTokenRefreshPolicy.isExpiringSoon(grant.expiresAtEpochSec, nowSec)) {
            val refreshed = refreshTokenNow(callId)
            refreshed.getOrNull() ?: return Result.failure(
                refreshed.exceptionOrNull() ?: IllegalStateException("Token refresh failed.")
            )
        } else {
            grant
        }

        val res = mediaTransport.connect(
            url = effectiveGrant.url,
            token = effectiveGrant.token,
            enableMic = !current.isMicrophoneMuted && currentPermissions.hasRecordAudio,
            enableCamera = current.isCameraEnabled && currentPermissions.hasCamera && !current.videoDowngradedToAudio
        )
        return if (res.isSuccess) {
            _state.update {
                it.copy(
                    connectionState = MediaConnectionState.CONNECTED,
                    reconnectAttempt = 0,
                    lastError = null
                )
            }
            // Do NOT re-register Telecom on reconnect; only refresh active flag if present.
            if (telecom.hasActiveCall(callId)) telecom.markActive(callId)
            scheduleTokenRefresh(callId, effectiveGrant.expiresAtEpochSec)
            Result.success(Unit)
        } else {
            scheduleReconnectBackoff(callId, nextAttempt)
            Result.failure(res.exceptionOrNull() ?: IllegalStateException("Reconnect failed."))
        }
    }

    suspend fun refreshTokenNow(callId: String? = _state.value.callId): Result<CallMediaGrant> {
        val targetId = callId ?: return Result.failure(IllegalStateException("No active call."))
        val res = signaling.refreshCallToken(targetId)
        val value = res.getOrNull()
        if (value == null) {
            val err = res.exceptionOrNull()
            if (isAuthorizationRevoked(err)) {
                cleanupSession(targetId, DisconnectCause.REMOTE, "AUTH_REVOKED")
            }
            return Result.failure(IllegalStateException(safeErrorMessage(err, "Token refresh denied.")))
        }
        if (value.state.isTerminal) {
            cleanupSession(targetId, DisconnectCause.REMOTE, "BACKEND_TERMINATED")
            return Result.failure(IllegalStateException("Call has already ended."))
        }
        inMemoryGrant = value.media
        scheduleTokenRefresh(targetId, value.media.expiresAtEpochSec)
        return Result.success(value.media)
    }

    suspend fun setMicrophoneMuted(muted: Boolean): Result<Unit> {
        if (!muted && !currentPermissions.hasRecordAudio) {
            return Result.failure(SecurityException("Microphone permission is required."))
        }
        val res = mediaTransport.setMicrophoneEnabled(!muted)
        if (res.isSuccess) {
            audioController.setMicrophoneMuted(muted)
            _state.update { it.copy(isMicrophoneMuted = muted) }
        }
        return res
    }

    suspend fun setCameraEnabled(enabled: Boolean): Result<Unit> {
        val current = _state.value
        if (enabled) {
            if (current.callType != CallType.VIDEO) {
                return Result.failure(IllegalStateException("Camera is unavailable in audio-only calls."))
            }
            if (!currentPermissions.hasCamera) {
                return Result.failure(SecurityException("Camera permission is required."))
            }
        }
        val res = mediaTransport.setCameraEnabled(enabled)
        if (res.isSuccess) {
            _state.update {
                it.copy(
                    isCameraEnabled = enabled,
                    videoDowngradedToAudio = if (enabled) false else it.videoDowngradedToAudio
                )
            }
        } else if (enabled) {
            // Camera capture failure recovery: fall back gracefully to audio-only without dropping call.
            _state.update {
                it.copy(
                    isCameraEnabled = false,
                    videoDowngradedToAudio = true,
                    lastError = "Camera unavailable; continuing with audio."
                )
            }
        }
        return res
    }

    suspend fun switchCamera(): Result<Unit> {
        if (!_state.value.isCameraEnabled || !currentPermissions.hasCamera) {
            return Result.failure(IllegalStateException("Enable camera before switching."))
        }
        val nextFacing = if (_state.value.cameraFacing == CameraFacing.FRONT) {
            CameraFacing.BACK
        } else {
            CameraFacing.FRONT
        }
        val res = mediaTransport.switchCamera(nextFacing)
        if (res.isSuccess) {
            _state.update { it.copy(cameraFacing = nextFacing) }
        }
        return res
    }

    fun selectAudioRoute(route: CallAudioRoute): Boolean = audioController.selectRoute(route)

    fun setSpeakerphone(enabled: Boolean): Boolean = audioController.setSpeakerphone(enabled)

    fun updatePermissions(permissions: CallEnginePermissions) {
        currentPermissions = permissions
    }

    suspend fun leaveActiveCall(callId: String? = _state.value.callId, endForAll: Boolean = false) {
        val targetId = callId ?: return
        intentionalDisconnect = true
        cleanupSession(targetId, DisconnectCause.LOCAL, if (endForAll) "HOST_ENDED" else "LOCAL_LEFT")
        if (endForAll) {
            runCatching { signaling.endCall(targetId) }
        } else {
            runCatching { signaling.leaveCall(targetId) }
        }
    }

    /** Called when backend FCM signals call termination while media is active. */
    suspend fun handleBackendTermination(callId: String, reason: String) {
        if (_state.value.callId != callId) return
        intentionalDisconnect = true
        cleanupSession(callId, DisconnectCause.REMOTE, reason)
    }

    fun release() {
        eventJob?.cancel()
        audioStateJob?.cancel()
        tokenRefreshJob?.cancel()
        reconnectJob?.cancel()
        connectivityObserver.stop()
        inMemoryGrant = null
        mediaTransport.release()
        audioController.releaseCallAudio()
    }

    private suspend fun handleMediaEvent(event: CallMediaEvent) {
        val activeCallId = _state.value.callId
        when (event) {
            is CallMediaEvent.Connected -> {
                _state.update {
                    it.copy(
                        connectionState = MediaConnectionState.CONNECTED,
                        reconnectAttempt = 0,
                        lastError = null
                    )
                }
                if (activeCallId != null && telecom.hasActiveCall(activeCallId)) {
                    telecom.markActive(activeCallId)
                }
            }
            is CallMediaEvent.Reconnecting -> {
                _state.update { it.copy(connectionState = MediaConnectionState.RECONNECTING) }
            }
            is CallMediaEvent.Reconnected -> {
                _state.update {
                    it.copy(
                        connectionState = MediaConnectionState.CONNECTED,
                        reconnectAttempt = 0,
                        lastError = null
                    )
                }
            }
            is CallMediaEvent.Disconnected -> {
                if (activeCallId != null && (event.remoteTerminated || intentionalDisconnect)) {
                    cleanupSession(activeCallId, DisconnectCause.REMOTE, event.reason)
                } else if (activeCallId != null && !intentionalDisconnect) {
                    scheduleReconnectBackoff(activeCallId, _state.value.reconnectAttempt + 1)
                }
            }
            is CallMediaEvent.ConnectionFailed -> {
                _state.update {
                    it.copy(
                        connectionState = MediaConnectionState.FAILED,
                        lastError = event.safeReason
                    )
                }
                if (activeCallId != null && !intentionalDisconnect) {
                    cleanupSession(activeCallId, DisconnectCause.ERROR, "MEDIA_CONNECT_FAILED")
                }
            }
            is CallMediaEvent.ParticipantsUpdated -> {
                _state.update { it.copy(remoteParticipants = event.participants) }
            }
            is CallMediaEvent.LocalVideoTrackUpdated -> {
                _state.update { it.copy(localVideoTrack = event.track) }
            }
            is CallMediaEvent.LocalQualityChanged -> {
                _state.update { it.copy(localQuality = event.quality) }
                handleQualityChange(event.quality)
            }
        }
    }

    private suspend fun handleQualityChange(quality: CallNetworkQuality) {
        if (quality == CallNetworkQuality.POOR || quality == CallNetworkQuality.LOST) {
            poorQualityStreak++
            // Automatic video-to-audio downgrade after sustained poor quality preserves audio continuity.
            if (poorQualityStreak >= 3 && _state.value.isCameraEnabled) {
                runCatching { mediaTransport.setCameraEnabled(false) }
                _state.update {
                    it.copy(
                        isCameraEnabled = false,
                        videoDowngradedToAudio = true,
                        lastError = "Poor connection: switched to audio-only."
                    )
                }
            }
        } else {
            poorQualityStreak = 0
        }
    }

    private fun observeConnectivity() {
        connectivityObserver.start(
            onNetworkAvailable = {
                _state.update { it.copy(networkAvailable = true) }
                val current = _state.value
                val callId = current.callId
                if (callId != null && !intentionalDisconnect &&
                    (current.connectionState == MediaConnectionState.RECONNECTING ||
                        current.connectionState == MediaConnectionState.DISCONNECTED)
                ) {
                    scope.launch { reconnect() }
                }
            },
            onNetworkLost = {
                _state.update {
                    it.copy(
                        networkAvailable = false,
                        connectionState = if (it.callId != null && it.connectionState == MediaConnectionState.CONNECTED) {
                            MediaConnectionState.RECONNECTING
                        } else {
                            it.connectionState
                        }
                    )
                }
            }
        )
    }

    private fun scheduleTokenRefresh(callId: String, expiresAtEpochSec: Long) {
        tokenRefreshJob?.cancel()
        if (expiresAtEpochSec <= 0L) return
        val delayMs = CallTokenRefreshPolicy.computeRefreshDelayMs(expiresAtEpochSec, clockEpochSec())
            .coerceAtLeast(CallTokenRefreshPolicy.MIN_REFRESH_DELAY_MS)
        tokenRefreshJob = scope.launch {
            delay(delayMs)
            if (_state.value.callId == callId && !intentionalDisconnect) {
                refreshTokenNow(callId)
            }
        }
    }

    private fun scheduleReconnectBackoff(callId: String, attempt: Int) {
        if (attempt > CallTokenRefreshPolicy.MAX_RECONNECT_ATTEMPTS) {
            scope.launch { cleanupSession(callId, DisconnectCause.ERROR, "RECONNECT_EXHAUSTED") }
            return
        }
        reconnectJob?.cancel()
        val waitMs = CallTokenRefreshPolicy.reconnectBackoffMs(attempt)
        _state.update {
            it.copy(connectionState = MediaConnectionState.RECONNECTING, reconnectAttempt = attempt)
        }
        reconnectJob = scope.launch {
            delay(waitMs)
            if (_state.value.callId == callId && !intentionalDisconnect) {
                reconnect()
            }
        }
    }

    private suspend fun cleanupSession(callId: String, disconnectCause: Int, terminalReason: String) {
        tokenRefreshJob?.cancel()
        tokenRefreshJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        connectivityObserver.stop()

        // Wipe in-memory JWT immediately so stale tokens can never be reused.
        inMemoryGrant = null
        poorQualityStreak = 0

        runCatching { mediaTransport.disconnect() }
        audioController.releaseCallAudio()
        notifications.cancelIncomingCall(callId)
        serviceController.stopCall(callId)
        telecom.disconnect(callId, disconnectCause)
        musicCoordinator.onCallEnded(callId)

        _state.update {
            CallEngineState(
                callId = null,
                connectionState = MediaConnectionState.DISCONNECTED,
                lastError = if (disconnectCause == DisconnectCause.ERROR) it.lastError ?: terminalReason else null,
                terminalReason = terminalReason
            )
        }
    }

    private suspend fun failAndCleanup(callId: String, message: String, cause: Int): Result<Unit> {
        cleanupSession(callId, cause, message)
        _state.update {
            it.copy(connectionState = MediaConnectionState.FAILED, lastError = message)
        }
        return Result.failure(IllegalStateException(message))
    }

    private fun failAndRecord(message: String): Result<Unit> {
        _state.update { it.copy(connectionState = MediaConnectionState.FAILED, lastError = message) }
        return Result.failure(IllegalArgumentException(message))
    }

    private fun isAuthorizationRevoked(err: Throwable?): Boolean =
        err is VybesBackendError.Unauthenticated ||
            err is VybesBackendError.PermissionDenied ||
            err is VybesBackendError.PreconditionFailed

    private fun safeErrorMessage(err: Throwable?, fallback: String): String {
        val raw = err?.message?.takeIf { it.isNotBlank() } ?: return fallback
        // Never leak JWT-like strings into UI state or logs.
        return if (raw.contains("eyJ") || raw.length > 160) fallback else raw
    }
}

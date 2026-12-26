package com.example.call

import com.example.data.model.CallMode
import com.example.data.model.CallParticipantStatus
import com.example.data.model.CallState
import com.example.data.model.CallType
import com.example.data.model.VybesCall
import com.example.data.model.VybesCallParticipant
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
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
import java.util.concurrent.atomic.AtomicBoolean

/** Abstraction for observing authoritative `/calls/{callId}` and `/participants` updates. */
interface CallDocumentObserver {
    fun observe(
        callId: String,
        onCallUpdated: (VybesCall) -> Unit,
        onParticipantsUpdated: (List<VybesCallParticipant>) -> Unit,
        onError: (Throwable) -> Unit
    )
    fun stop()
}

class FirestoreCallDocumentObserver(
    private val dbProvider: () -> FirebaseFirestore
) : CallDocumentObserver {
    private var callReg: ListenerRegistration? = null
    private var participantsReg: ListenerRegistration? = null

    override fun observe(
        callId: String,
        onCallUpdated: (VybesCall) -> Unit,
        onParticipantsUpdated: (List<VybesCallParticipant>) -> Unit,
        onError: (Throwable) -> Unit
    ) {
        stop()
        val callRef = runCatching { dbProvider().collection("calls").document(callId) }
            .getOrElse { onError(it); return }

        callReg = callRef.addSnapshotListener { snap, err ->
            if (err != null) {
                onError(err)
                return@addSnapshotListener
            }
            if (snap != null && snap.exists()) {
                snap.toObject(VybesCall::class.java)?.copy(id = snap.id)?.let(onCallUpdated)
            }
        }
        participantsReg = callRef.collection("participants").addSnapshotListener { snap, err ->
            if (err != null) {
                onError(err)
                return@addSnapshotListener
            }
            if (snap != null) {
                val list = snap.documents.mapNotNull { doc ->
                    doc.toObject(VybesCallParticipant::class.java)?.copy(id = doc.id)
                }
                onParticipantsUpdated(list)
            }
        }
    }

    override fun stop() {
        runCatching { callReg?.remove() }
        runCatching { participantsReg?.remove() }
        callReg = null
        participantsReg = null
    }
}

object NoOpCallDocumentObserver : CallDocumentObserver {
    override fun observe(
        callId: String,
        onCallUpdated: (VybesCall) -> Unit,
        onParticipantsUpdated: (List<VybesCallParticipant>) -> Unit,
        onError: (Throwable) -> Unit
    ) = Unit
    override fun stop() = Unit
}

/**
 * Coordinates the full Phase 3.5 user-facing calling lifecycle on top of existing Phase 3.1–3.4
 * infrastructure (`VybesIncomingCallCoordinator`, `VybesCallEngine`, `CallSignalingActions`,
 * and authoritative Firestore call snapshots).
 *
 * Guarantees:
 * - Notification actions and incoming-call UI share the EXACT same accept/decline logic.
 * - Duplicate taps on accept/decline/cancel/end/leave are safely deduplicated.
 * - Outgoing calls never render a Connected state until LiveKit media reaches CONNECTED.
 * - Resources (listeners, timers, engine) are released cleanly on terminal transitions.
 */
class VybesCallSessionController(
    private val engine: VybesCallEngine,
    private val incomingCoordinator: VybesIncomingCallCoordinator,
    private val signaling: CallSignalingActions,
    private val authoritativeReader: CallAuthoritativeReader,
    private val docObserver: CallDocumentObserver = NoOpCallDocumentObserver,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val _uiState = MutableStateFlow(CallUiState())
    val uiState: StateFlow<CallUiState> = _uiState.asStateFlow()

    private val actionGuard = AtomicBoolean(false)
    private var ringTimeoutJob: Job? = null
    private var cleanupDoneForCallId: String? = null
    private var pendingCameraOffOnJoin = false

    init {
        scope.launch {
            engine.state.collect { engineState ->
                _uiState.update { current ->
                    val nextMeta = if (engineState.connectedAtMs > 0L && current.meta.connectedAtMs <= 0L) {
                        current.meta.copy(connectedAtMs = engineState.connectedAtMs)
                    } else if (engineState.terminalReason != null && current.meta.endReason.isBlank()) {
                        current.meta.copy(endReason = engineState.terminalReason)
                    } else {
                        current.meta
                    }
                    val mode = CallInitiationGuard.resolveScreenMode(nextMeta, engineState)
                    current.copy(
                        screenMode = mode,
                        meta = nextMeta,
                        engine = engineState,
                        errorMessage = engineState.lastError ?: current.errorMessage
                    )
                }
            }
        }
    }

    fun videoSurfaceController(): CallVideoSurfaceController? = engine.videoSurfaceController()

    fun updateRuntimeFlags(
        hasRecordAudio: Boolean,
        hasCamera: Boolean,
        hasBluetooth: Boolean,
        pipSupported: Boolean
    ) {
        engine.updatePermissions(CallEnginePermissions(hasRecordAudio = hasRecordAudio, hasCamera = hasCamera))
        _uiState.update {
            it.copy(
                hasRecordAudioPermission = hasRecordAudio,
                hasCameraPermission = hasCamera,
                hasBluetoothPermission = hasBluetooth,
                pipSupported = pipSupported
            )
        }
    }

    fun setInPipMode(inPip: Boolean) {
        _uiState.update { it.copy(isInPipMode = inPip) }
    }

    /**
     * Attaches UI metadata for an existing incoming call (e.g., opened from notification tap
     * or full-screen intent) and re-fetches authoritative state from Firestore.
     */
    fun attachIncomingCall(
        callId: String,
        conversationId: String = "",
        callTypeHint: CallType = CallType.AUDIO,
        modeHint: CallMode = CallMode.DIRECT,
        callerNameHint: String = "",
        callerAvatarHint: String = ""
    ) {
        if (callId.isBlank()) return
        val existing = _uiState.value.meta
        if (existing.callId == callId && existing.serverState.isTerminal.not() &&
            _uiState.value.screenMode in setOf(
                CallScreenMode.ACTIVE_AUDIO,
                CallScreenMode.ACTIVE_VIDEO,
                CallScreenMode.ACTIVE_GROUP
            )
        ) {
            return // Preserve active call during Activity recreation!
        }

        cleanupDoneForCallId = null
        val provisional = CallSessionUiMeta(
            callId = callId,
            conversationId = conversationId,
            callType = callTypeHint,
            mode = modeHint,
            isIncoming = true,
            peerName = callerNameHint.ifBlank { "VYBES User" },
            peerAvatarUrl = callerAvatarHint,
            serverState = CallState.RINGING
        )
        _uiState.update {
            it.copy(
                screenMode = CallInitiationGuard.resolveScreenMode(provisional, it.engine),
                meta = provisional,
                errorMessage = null
            )
        }
        startObservingCall(callId)
        scope.launch {
            val uid = authoritativeReader.currentUid() ?: run {
                markTerminated(callId, CallState.FAILED, "Sign in to answer this call.")
                return@launch
            }
            val snap = runCatching { authoritativeReader.fetch(callId, uid) }.getOrNull()
                ?: run {
                    markTerminated(callId, CallState.FAILED, "This call is no longer available.")
                    return@launch
                }
            if (snap.call.isTerminal() || snap.call.isRingExpired(clockMs())) {
                markTerminated(
                    callId,
                    if (snap.call.isTerminal()) snap.call.parsedState() else CallState.MISSED,
                    "This call has expired."
                )
                return@launch
            }
            applyServerCallSnapshot(snap.call, uid)
        }
    }

    /**
     * Initiates an outgoing direct or group call strictly via the Phase 3.2 `initiateCall` callable.
     * Caller joins media room immediately after server creates call doc, but UI remains `OUTGOING`
     * until remote peer accepts / media actually reaches `CONNECTED`.
     */
    suspend fun startOutgoingCall(
        conversationId: String,
        callType: CallType,
        modeHint: CallMode,
        peerName: String,
        peerUsername: String,
        peerAvatarUrl: String,
        groupMemberCount: Int,
        permissions: CallEnginePermissions
    ): Result<InitiateCallResult> {
        if (!actionGuard.compareAndSet(false, true)) {
            return Result.failure(IllegalStateException("A call action is already in progress."))
        }
        try {
            cleanupDoneForCallId = null
            val res = signaling.initiateCall(conversationId, callType)
            val created = res.getOrElse { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "Unable to start call.") }
                return Result.failure(err)
            }
            val meta = CallSessionUiMeta(
                callId = created.callId,
                conversationId = created.conversationId,
                callType = created.callType,
                mode = created.mode,
                isIncoming = false,
                peerName = peerName.ifBlank { if (created.mode == CallMode.GROUP) "Group Call" else "VYBES User" },
                peerUsername = peerUsername,
                peerAvatarUrl = peerAvatarUrl,
                groupMemberCount = if (groupMemberCount > 0) groupMemberCount else created.invitedUids.size + 1,
                serverState = created.state,
                ringExpiresAtMs = created.ringExpiresAtMs,
                isHost = true,
                statusBanner = "Ringing…"
            )
            _uiState.update {
                it.copy(
                    screenMode = CallScreenMode.OUTGOING,
                    meta = meta,
                    hasRecordAudioPermission = permissions.hasRecordAudio,
                    hasCameraPermission = permissions.hasCamera,
                    errorMessage = null
                )
            }
            startObservingCall(created.callId)
            scheduleRingTimeout(created.callId, created.ringExpiresAtMs)

            // Wait to see media join only via authoritative engine; keep OUTGOING until peer answers.
            scope.launch {
                val joinRes = engine.joinCall(created.callId, permissions)
                if (joinRes.isFailure) {
                    markTerminated(
                        created.callId,
                        CallState.FAILED,
                        joinRes.exceptionOrNull()?.message ?: "Unable to connect call."
                    )
                }
            }
            return Result.success(created)
        } finally {
            actionGuard.set(false)
        }
    }

    /**
     * Attaches an outgoing call already started via `initiateCall` from DM/Profile UI
     * (so `CallActivity` displays immediately without duplicating the `initiateCall` RPC).
     */
    fun attachInitiatedOutgoingCall(
        result: InitiateCallResult,
        peerName: String,
        peerUsername: String,
        peerAvatarUrl: String,
        groupMemberCount: Int,
        permissions: CallEnginePermissions
    ) {
        if (_uiState.value.meta.callId == result.callId &&
            _uiState.value.screenMode != CallScreenMode.HIDDEN
        ) {
            return
        }
        cleanupDoneForCallId = null
        val meta = CallSessionUiMeta(
            callId = result.callId,
            conversationId = result.conversationId,
            callType = result.callType,
            mode = result.mode,
            isIncoming = false,
            peerName = peerName.ifBlank { if (result.mode == CallMode.GROUP) "Group Call" else "VYBES User" },
            peerUsername = peerUsername,
            peerAvatarUrl = peerAvatarUrl,
            groupMemberCount = if (groupMemberCount > 0) groupMemberCount else result.invitedUids.size + 1,
            serverState = result.state,
            ringExpiresAtMs = result.ringExpiresAtMs,
            isHost = true,
            statusBanner = "Ringing…"
        )
        _uiState.update {
            it.copy(
                screenMode = CallScreenMode.OUTGOING,
                meta = meta,
                hasRecordAudioPermission = permissions.hasRecordAudio,
                hasCameraPermission = permissions.hasCamera,
                errorMessage = null
            )
        }
        startObservingCall(result.callId)
        scheduleRingTimeout(result.callId, result.ringExpiresAtMs)
        scope.launch {
            val joinRes = engine.joinCall(result.callId, permissions)
            if (joinRes.isFailure) {
                markTerminated(
                    result.callId,
                    CallState.FAILED,
                    joinRes.exceptionOrNull()?.message ?: "Unable to connect call."
                )
            }
        }
    }

    /** Called by `VybesCallRuntime.mediaGrantConsumer` when answered from a notification action. */
    fun onNotificationGrantReady(grant: JoinCallResult, permissions: CallEnginePermissions) {
        val cameraOff = pendingCameraOffOnJoin
        pendingCameraOffOnJoin = false
        scope.launch {
            engine.joinCall(
                callId = grant.callId,
                permissions = permissions,
                preIssuedGrant = grant,
                startWithCameraDisabled = cameraOff
            )
        }
    }

    /**
     * Accepts an incoming call using the EXACT same `VybesIncomingCallCoordinator.handleAnswer`
     * authorization & signalling path as notification actions.
     */
    fun acceptIncomingCall(
        permissions: CallEnginePermissions,
        cameraDisabledInitially: Boolean = false
    ) {
        val callId = _uiState.value.meta.callId
        if (callId.isBlank() || !actionGuard.compareAndSet(false, true)) return
        pendingCameraOffOnJoin = cameraDisabledInitially
        _uiState.update {
            it.copy(meta = it.meta.copy(actionInFlight = true, acceptWithCameraOff = cameraDisabledInitially))
        }
        scope.launch {
            try {
                when (val outcome = incomingCoordinator.handleAnswer(callId)) {
                    CallActionOutcome.ANSWERED -> {
                        // Engine connects via onNotificationGrantReady callback when wired,
                        // or directly below if standalone.
                        _uiState.update {
                            it.copy(meta = it.meta.copy(actionInFlight = false, statusBanner = "Connecting…"))
                        }
                    }
                    CallActionOutcome.IGNORED_EXPIRED -> {
                        markTerminated(callId, CallState.MISSED, "This call invitation expired.")
                    }
                    CallActionOutcome.IGNORED_UNAUTHORIZED -> {
                        markTerminated(callId, CallState.FAILED, "You are not authorized for this call.")
                    }
                    else -> {
                        _uiState.update {
                            it.copy(
                                meta = it.meta.copy(actionInFlight = false),
                                errorMessage = "Unable to answer call. Please try again."
                            )
                        }
                    }
                }
            } finally {
                actionGuard.set(false)
            }
        }
    }

    /** Declines an incoming call using `VybesIncomingCallCoordinator.handleDecline` (never `endCall`). */
    fun declineIncomingCall() {
        val callId = _uiState.value.meta.callId
        if (callId.isBlank() || !actionGuard.compareAndSet(false, true)) return
        _uiState.update { it.copy(meta = it.meta.copy(actionInFlight = true)) }
        scope.launch {
            try {
                incomingCoordinator.handleDecline(callId)
                markTerminated(callId, CallState.DECLINED, "Call declined")
            } finally {
                actionGuard.set(false)
            }
        }
    }

    /** Cancels an outgoing ringing call (host-only `endCall` during `RINGING`). */
    fun cancelOutgoingCall() {
        val callId = _uiState.value.meta.callId
        if (callId.isBlank() || !actionGuard.compareAndSet(false, true)) return
        _uiState.update { it.copy(meta = it.meta.copy(actionInFlight = true)) }
        scope.launch {
            try {
                engine.leaveActiveCall(callId, endForAll = true)
                markTerminated(callId, CallState.CANCELLED, "Call cancelled")
            } finally {
                actionGuard.set(false)
            }
        }
    }

    /** Leaves an active call (`endForAll = true` terminates direct calls or host-ended group calls). */
    fun hangUp(endForAll: Boolean = false) {
        val meta = _uiState.value.meta
        val callId = meta.callId.ifBlank { _uiState.value.engine.callId.orEmpty() }
        if (callId.isBlank() || !actionGuard.compareAndSet(false, true)) return
        val allowEndAll = endForAll && (meta.mode == CallMode.DIRECT || meta.isHost)
        _uiState.update { it.copy(meta = it.meta.copy(actionInFlight = true)) }
        scope.launch {
            try {
                engine.leaveActiveCall(callId, endForAll = allowEndAll)
                markTerminated(
                    callId,
                    CallState.ENDED,
                    if (allowEndAll && meta.mode == CallMode.GROUP) "Call ended by host" else "Call ended"
                )
            } finally {
                actionGuard.set(false)
            }
        }
    }

    fun toggleMute() {
        val nextMuted = !_uiState.value.engine.isMicrophoneMuted
        scope.launch { engine.setMicrophoneMuted(nextMuted) }
    }

    fun toggleSpeaker() {
        val next = !_uiState.value.engine.audioRouting.speakerphoneOn
        engine.setSpeakerphone(next)
    }

    fun selectAudioRoute(route: CallAudioRoute): Boolean = engine.selectAudioRoute(route)

    fun toggleCamera() {
        val nextEnabled = !_uiState.value.engine.isCameraEnabled
        scope.launch { engine.setCameraEnabled(nextEnabled) }
    }

    fun switchCamera() {
        scope.launch { engine.switchCamera() }
    }

    fun retryVideo() {
        scope.launch { engine.setCameraEnabled(true) }
    }

    fun clearEndedState() {
        val currentCallId = _uiState.value.meta.callId
        if (currentCallId.isNotBlank()) {
            docObserver.stop()
            ringTimeoutJob?.cancel()
        }
        _uiState.update {
            CallUiState(
                pipSupported = it.pipSupported,
                hasRecordAudioPermission = it.hasRecordAudioPermission,
                hasCameraPermission = it.hasCameraPermission,
                hasBluetoothPermission = it.hasBluetoothPermission
            )
        }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    private fun startObservingCall(callId: String) {
        docObserver.observe(
            callId = callId,
            onCallUpdated = { call ->
                val uid = authoritativeReader.currentUid().orEmpty()
                applyServerCallSnapshot(call, uid)
            },
            onParticipantsUpdated = { participants ->
                _uiState.update { current ->
                    val activeCount = participants.count {
                        it.parsedStatus() != CallParticipantStatus.DECLINED &&
                            it.parsedStatus() != CallParticipantStatus.KICKED
                    }
                    current.copy(
                        firestoreParticipants = participants,
                        meta = if (current.meta.mode == CallMode.GROUP && activeCount > 0) {
                            current.meta.copy(groupMemberCount = activeCount)
                        } else current.meta
                    )
                }
            },
            onError = {
                // Keep active call running on transient listener error; media/token checks remain authoritative.
            }
        )
    }

    private fun applyServerCallSnapshot(call: VybesCall, currentUid: String) {
        val parsedState = call.parsedState()
        if (parsedState.isTerminal) {
            val reason = when (parsedState) {
                CallState.DECLINED -> "Call declined"
                CallState.MISSED -> "No answer"
                CallState.CANCELLED -> "Call cancelled"
                CallState.FAILED -> "Call failed"
                else -> "Call ended"
            }
            scope.launch {
                engine.handleBackendTermination(call.id, reason)
                markTerminated(call.id, parsedState, reason)
            }
            return
        }

        _uiState.update { current ->
            val updatedMeta = current.meta.copy(
                callId = call.id,
                conversationId = call.conversationId.ifBlank { current.meta.conversationId },
                callType = call.parsedType(),
                mode = call.parsedMode(),
                peerName = if (current.meta.isIncoming) {
                    call.initiatorName.ifBlank { current.meta.peerName }
                } else {
                    current.meta.peerName
                },
                peerAvatarUrl = if (current.meta.isIncoming) {
                    call.initiatorAvatarUrl.ifBlank { current.meta.peerAvatarUrl }
                } else {
                    current.meta.peerAvatarUrl
                },
                isHost = currentUid.isNotBlank() && call.initiatorId == currentUid,
                groupMemberCount = if (call.parsedMode() == CallMode.GROUP) {
                    call.memberUids.size.coerceAtLeast(current.meta.groupMemberCount)
                } else current.meta.groupMemberCount,
                serverState = parsedState,
                ringExpiresAtMs = call.ringExpiresAtMs.takeIf { it > 0L } ?: current.meta.ringExpiresAtMs
            )
            current.copy(
                meta = updatedMeta,
                screenMode = CallInitiationGuard.resolveScreenMode(updatedMeta, current.engine)
            )
        }
    }

    private fun scheduleRingTimeout(callId: String, ringExpiresAtMs: Long) {
        ringTimeoutJob?.cancel()
        if (ringExpiresAtMs <= 0L) return
        val delayMs = (ringExpiresAtMs - clockMs()).coerceAtLeast(0L)
        ringTimeoutJob = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            val current = _uiState.value
            if (current.meta.callId == callId && current.screenMode == CallScreenMode.OUTGOING) {
                engine.leaveActiveCall(callId, endForAll = true)
                markTerminated(callId, CallState.MISSED, "No answer")
            }
        }
    }

    private fun markTerminated(callId: String, terminalState: CallState, reason: String) {
        if (cleanupDoneForCallId == callId) return
        cleanupDoneForCallId = callId
        ringTimeoutJob?.cancel()
        ringTimeoutJob = null
        docObserver.stop()
        _uiState.update { current ->
            val updatedMeta = current.meta.copy(
                serverState = terminalState,
                endReason = reason,
                actionInFlight = false
            )
            current.copy(
                screenMode = CallScreenMode.ENDED,
                meta = updatedMeta,
                isInPipMode = false,
                errorMessage = if (terminalState == CallState.FAILED) reason else null
            )
        }
    }
}

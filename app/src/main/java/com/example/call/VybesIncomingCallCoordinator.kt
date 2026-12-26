package com.example.call

import android.telecom.DisconnectCause
import android.util.Log
import com.example.data.model.CallEndReason
import com.example.data.model.CallParticipantStatus
import com.example.data.model.CallState
import com.example.data.model.CallType
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

enum class CallActionOutcome {
    SHOWN,
    IGNORED_INVALID,
    IGNORED_EXPIRED,
    IGNORED_DUPLICATE,
    IGNORED_UNAUTHORIZED,
    IGNORED_MUTED,
    CANCELLED,
    STATE_UPDATED,
    ANSWERED,
    DECLINED,
    DISMISSED,
    FAILED
}

/**
 * Central, dependency-injected coordinator for VYBES Phase 3.3 incoming call handling.
 *
 * Security & correctness invariants:
 * - Never trusts FCM payload fields as authorization; ALWAYS fetches authoritative call
 *   and participant docs from the named VYBES Firestore database.
 * - Deduplicates repeated `CALL_INVITE` / `CALL_CANCEL` deliveries and blocks delayed
 *   invites for already-cancelled/terminal calls.
 * - On Answer: revalidates authoritative state, checks expiry & membership, invokes
 *   `respondToCall(ACCEPT)` BEFORE `joinCall(callId)`, and hands the returned media grant
 *   only to an in-memory Phase 3.4 callback (never persisted in notifications or logs).
 * - On Decline: invokes `respondToCall(DECLINE)` — NEVER `endCall` for a ringing callee.
 * - On Cancel / Timeout: dismisses notification, disconnects Telecom call, stops FGS,
 *   and notifies the Phase 3.4 music coordinator seam idempotently.
 */
class VybesIncomingCallCoordinator(
    private val authoritativeReader: CallAuthoritativeReader,
    private val signaling: CallSignalingActions,
    private val notifications: CallNotificationSink,
    private val telecom: VybesTelecomGateway,
    private val serviceController: CallServiceController,
    private val musicCoordinator: VybesCallMusicCoordinator = NoOpCallMusicCoordinator,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val onMediaGrantReady: (JoinCallResult) -> Unit = {}
) {
    private val activeInvites = ConcurrentHashMap<String, CallFcmPayload>()
    private val handledTerminalIds: MutableSet<String> = Collections.synchronizedSet(
        object : LinkedHashMap<String, Boolean>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean =
                size > MAX_TERMINAL_CACHE
        }.let { Collections.newSetFromMap(it) }
    )

    suspend fun handleRawFcmData(data: Map<String, String>): CallActionOutcome {
        val nowMs = clockMs()
        val parsed = when (val res = CallFcmPayloadParser.parse(data, nowMs)) {
            is CallFcmParseResult.Ignored -> {
                if (res.reason == "EXPIRED_INVITE") {
                    data["callId"]?.trim()?.takeIf { it.isNotEmpty() }?.let { cleanupLocal(it) }
                    return CallActionOutcome.IGNORED_EXPIRED
                }
                return CallActionOutcome.IGNORED_INVALID
            }
            is CallFcmParseResult.Valid -> res.payload
        }

        return when (parsed.eventType) {
            CallFcmEventType.CALL_INVITE -> handleInvite(parsed, nowMs)
            CallFcmEventType.CALL_CANCEL -> handleCancel(parsed)
            CallFcmEventType.CALL_STATE_CHANGED -> handleStateChanged(parsed)
        }
    }

    private suspend fun handleInvite(payload: CallFcmPayload, nowMs: Long): CallActionOutcome {
        if (payload.isExpired(nowMs)) {
            cleanupLocal(payload.callId)
            return CallActionOutcome.IGNORED_EXPIRED
        }
        if (payload.callId in handledTerminalIds || activeInvites.containsKey(payload.callId)) {
            return CallActionOutcome.IGNORED_DUPLICATE
        }

        val uid = authoritativeReader.currentUid()
            ?: return CallActionOutcome.IGNORED_UNAUTHORIZED

        val authSnap = try {
            authoritativeReader.fetch(payload.callId, uid)
        } catch (e: Exception) {
            Log.w(TAG, "Authoritative call fetch failed: ${e.javaClass.simpleName}")
            return CallActionOutcome.FAILED
        } ?: return CallActionOutcome.IGNORED_UNAUTHORIZED

        if (!authSnap.notifyCallsEnabled) {
            return CallActionOutcome.IGNORED_MUTED
        }

        val call = authSnap.call
        if (call.isTerminal() || call.isRingExpired(nowMs)) {
            handledTerminalIds.add(payload.callId)
            return CallActionOutcome.IGNORED_EXPIRED
        }
        if (uid !in call.memberUids || uid == call.initiatorId) {
            return CallActionOutcome.IGNORED_UNAUTHORIZED
        }
        val participant = authSnap.participant
        if (participant != null && participant.parsedStatus().isTerminal) {
            return CallActionOutcome.IGNORED_UNAUTHORIZED
        }
        if (call.invitedUids.isNotEmpty() && uid !in call.invitedUids) {
            return CallActionOutcome.IGNORED_UNAUTHORIZED
        }

        // Guard against race if a duplicate invite or cancel arrived during Firestore fetch.
        if (payload.callId in handledTerminalIds || activeInvites.putIfAbsent(payload.callId, payload) != null) {
            return CallActionOutcome.IGNORED_DUPLICATE
        }

        musicCoordinator.onIncomingCallStarted(payload.callId)

        val shown = notifications.showIncomingCall(payload)
        if (shown) {
            serviceController.startIncoming(payload)
        }

        telecom.addCall(
            request = TelecomCallRequest(
                callId = payload.callId,
                displayName = call.initiatorName.ifBlank { payload.callerName },
                callType = call.parsedType(),
                isIncoming = true
            ),
            callbacks = TelecomCallbacks(
                onAnswer = { id, _ -> handleAnswer(id) },
                onDisconnect = { id, cause ->
                    if (cause.code == DisconnectCause.REJECTED) {
                        handleDecline(id)
                    } else {
                        cleanupLocal(id)
                    }
                }
            )
        )

        return if (shown) CallActionOutcome.SHOWN else CallActionOutcome.IGNORED_MUTED
    }

    private suspend fun handleCancel(payload: CallFcmPayload): CallActionOutcome {
        val alreadyHandled = !handledTerminalIds.add(payload.callId)
        val previous = activeInvites.remove(payload.callId)

        // Always cancel notification & Telecom idempotently even if invitation wasn't posted locally.
        notifications.cancelIncomingCall(payload.callId)
        serviceController.stopCall(payload.callId)
        val cause = when (payload.endReason) {
            CallEndReason.CALLEE_DECLINED -> DisconnectCause.REJECTED
            CallEndReason.RING_TIMEOUT -> DisconnectCause.MISSED
            else -> DisconnectCause.REMOTE
        }
        telecom.disconnect(payload.callId, cause)
        musicCoordinator.onCallEnded(payload.callId)

        if (!alreadyHandled &&
            (payload.endReason == CallEndReason.RING_TIMEOUT || payload.state == CallState.MISSED)
        ) {
            val callerName = previous?.callerName ?: payload.callerName
            notifications.showMissedCall(payload.callId, callerName, payload.callType)
        }

        return if (alreadyHandled && previous == null) {
            CallActionOutcome.IGNORED_DUPLICATE
        } else {
            CallActionOutcome.CANCELLED
        }
    }

    private suspend fun handleStateChanged(payload: CallFcmPayload): CallActionOutcome {
        if (payload.state.isTerminal) {
            return handleCancel(payload)
        }
        if (payload.state == CallState.ACTIVE) {
            musicCoordinator.onCallActivated(payload.callId)
            telecom.markActive(payload.callId)
        }
        return CallActionOutcome.STATE_UPDATED
    }

    /**
     * Authoritative Answer flow:
     * 1. Re-fetch call & participant from named Firestore DB.
     * 2. Confirm user is an invited, non-terminal, non-kicked participant on an active/ringing call.
     * 3. Call `respondToCall(callId, "ACCEPT")`.
     * 4. Only on success, call `joinCall(callId)` and pass the transient grant to Phase 3.4 hook.
     */
    suspend fun handleAnswer(callId: String): CallActionOutcome {
        val nowMs = clockMs()
        val uid = authoritativeReader.currentUid()
            ?: run {
                cleanupLocal(callId)
                return CallActionOutcome.IGNORED_UNAUTHORIZED
            }

        val authSnap = try {
            authoritativeReader.fetch(callId, uid)
        } catch (e: Exception) {
            Log.w(TAG, "Answer revalidation failed: ${e.javaClass.simpleName}")
            return CallActionOutcome.FAILED
        } ?: run {
            cleanupLocal(callId)
            return CallActionOutcome.IGNORED_UNAUTHORIZED
        }

        val call = authSnap.call
        if (call.isTerminal() || call.isRingExpired(nowMs)) {
            cleanupLocal(callId)
            return CallActionOutcome.IGNORED_EXPIRED
        }
        if (uid !in call.memberUids) {
            cleanupLocal(callId)
            return CallActionOutcome.IGNORED_UNAUTHORIZED
        }
        val participant = authSnap.participant
        if (participant?.parsedStatus() == CallParticipantStatus.KICKED ||
            participant?.parsedStatus() == CallParticipantStatus.DECLINED
        ) {
            cleanupLocal(callId)
            return CallActionOutcome.IGNORED_UNAUTHORIZED
        }
        if (call.invitedUids.isNotEmpty() && uid != call.initiatorId && uid !in call.invitedUids) {
            cleanupLocal(callId)
            return CallActionOutcome.IGNORED_UNAUTHORIZED
        }

        val acceptResult = signaling.respondToCall(callId, "ACCEPT")
        if (acceptResult.isFailure) {
            cleanupLocal(callId)
            return CallActionOutcome.FAILED
        }

        val joinResult = signaling.joinCall(callId)
        val grant = joinResult.getOrNull()
        if (grant == null) {
            return CallActionOutcome.FAILED
        }

        activeInvites.remove(callId)
        notifications.cancelIncomingCall(callId)
        val callerLabel = call.initiatorName.ifBlank { "VYBES User" }
        notifications.showOngoingCall(callId, callerLabel, call.parsedType(), call.conversationId, call.parsedMode())
        serviceController.startOngoing(callId, callerLabel, call.parsedType(), call.conversationId, call.parsedMode())
        telecom.markActive(callId)
        musicCoordinator.onCallActivated(callId)

        // Deliver token solely in-memory to Phase 3.4 hook (never written to Intent/Notification/Logs).
        onMediaGrantReady(grant)
        return CallActionOutcome.ANSWERED
    }

    /**
     * Authoritative Decline flow: strictly calls `respondToCall(callId, "DECLINE")`.
     * Never calls `endCall` for a ringing callee rejection.
     */
    suspend fun handleDecline(callId: String): CallActionOutcome {
        handledTerminalIds.add(callId)
        cleanupLocal(callId)

        val result = signaling.respondToCall(callId, "DECLINE")
        return if (result.isSuccess) {
            CallActionOutcome.DECLINED
        } else {
            CallActionOutcome.FAILED
        }
    }

    /** User swiped away notification without explicitly rejecting the backend call. */
    fun handleDismiss(callId: String): CallActionOutcome {
        notifications.cancelIncomingCall(callId)
        return CallActionOutcome.DISMISSED
    }

    suspend fun cleanupLocal(callId: String) {
        activeInvites.remove(callId)
        notifications.cancelIncomingCall(callId)
        serviceController.stopCall(callId)
        telecom.disconnect(callId, DisconnectCause.LOCAL)
        musicCoordinator.onCallEnded(callId)
    }

    companion object {
        private const val TAG = "VybesCallCoordinator"
        private const val MAX_TERMINAL_CACHE = 128
    }
}

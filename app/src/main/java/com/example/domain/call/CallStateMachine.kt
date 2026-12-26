package com.example.domain.call

import com.example.data.model.CallEndReason
import com.example.data.model.CallMode
import com.example.data.model.CallParticipantRole
import com.example.data.model.CallParticipantStatus
import com.example.data.model.CallState
import com.example.data.model.VybesCall
import com.example.data.model.VybesCallParticipant

/**
 * Pure, immutable state machine governing VYBES direct and group call lifecycles.
 * Free of Android/Firebase framework dependencies for fast JVM verification and
 * exact parity with Cloud Functions signaling (Subphase 3.2).
 */
object CallStateMachine {

    /**
     * Authoritative directed graph of permitted call state transitions.
     * Terminal states map to empty sets and can NEVER be resurrected.
     */
    val PERMITTED_TRANSITIONS: Map<CallState, Set<CallState>> = mapOf(
        CallState.INITIATED to setOf(
            CallState.RINGING,
            CallState.CANCELLED,
            CallState.DECLINED,
            CallState.MISSED,
            CallState.FAILED
        ),
        CallState.RINGING to setOf(
            CallState.CONNECTING,
            CallState.CANCELLED,
            CallState.DECLINED,
            CallState.MISSED,
            CallState.FAILED
        ),
        CallState.CONNECTING to setOf(
            CallState.ACTIVE,
            CallState.ENDED,
            CallState.FAILED
        ),
        CallState.ACTIVE to setOf(
            CallState.ENDED,
            CallState.FAILED
        ),
        CallState.ENDED to emptySet(),
        CallState.MISSED to emptySet(),
        CallState.DECLINED to emptySet(),
        CallState.CANCELLED to emptySet(),
        CallState.FAILED to emptySet()
    )

    data class Snapshot(
        val call: VybesCall,
        val participants: Map<String, VybesCallParticipant>
    )

    sealed class Command {
        data class StartRinging(
            val ringExpiresAtMs: Long,
            val nowMs: Long
        ) : Command()

        data class Accept(
            val actorUid: String,
            val nowMs: Long
        ) : Command()

        data class MarkConnected(
            val actorUid: String,
            val nowMs: Long
        ) : Command()

        data class ParticipantLeave(
            val actorUid: String,
            val nowMs: Long
        ) : Command()

        data class Decline(
            val actorUid: String,
            val nowMs: Long
        ) : Command()

        data class Cancel(
            val actorUid: String,
            val nowMs: Long
        ) : Command()

        data class ExpireRing(
            val nowMs: Long
        ) : Command()

        data class End(
            val actorUid: String,
            val reason: CallEndReason,
            val nowMs: Long,
            val isServerAction: Boolean = false
        ) : Command()

        data class Fail(
            val reason: CallEndReason,
            val nowMs: Long
        ) : Command()
    }

    enum class ErrorCode {
        TERMINAL_STATE_IMMUTABLE,
        INVALID_TRANSITION,
        RING_EXPIRED,
        RING_NOT_EXPIRED,
        INVALID_EXPIRY,
        NOT_AUTHORIZED,
        UNKNOWN_PARTICIPANT,
        PARTICIPANT_REMOVED
    }

    sealed class Result {
        data class Applied(val snapshot: Snapshot) : Result()
        data class IdempotentNoOp(val snapshot: Snapshot, val reason: String) : Result()
        data class Rejected(val code: ErrorCode, val message: String) : Result()
    }

    fun canTransition(from: CallState, to: CallState): Boolean =
        to in (PERMITTED_TRANSITIONS[from] ?: emptySet())

    fun apply(snapshot: Snapshot, command: Command): Result {
        val call = snapshot.call
        val currentState = call.parsedState()
        val mode = call.parsedMode()

        // Guard terminal immutability first, allowing strictly matching idempotent retries.
        if (currentState.isTerminal) {
            return handleTerminalIdempotency(snapshot, currentState, command)
        }

        return when (command) {
            is Command.StartRinging -> applyStartRinging(snapshot, currentState, command)
            is Command.Accept -> applyAccept(snapshot, currentState, mode, command)
            is Command.MarkConnected -> applyMarkConnected(snapshot, currentState, mode, command)
            is Command.ParticipantLeave -> applyLeave(snapshot, currentState, mode, command)
            is Command.Decline -> applyDecline(snapshot, currentState, mode, command)
            is Command.Cancel -> applyCancel(snapshot, currentState, command)
            is Command.ExpireRing -> applyExpireRing(snapshot, currentState, command)
            is Command.End -> applyEnd(snapshot, currentState, mode, command)
            is Command.Fail -> applyFail(snapshot, currentState, command)
        }
    }

    private fun handleTerminalIdempotency(
        snapshot: Snapshot,
        currentState: CallState,
        command: Command
    ): Result {
        val call = snapshot.call
        return when (command) {
            is Command.Cancel ->
                if (currentState == CallState.CANCELLED && command.actorUid == call.initiatorId) {
                    Result.IdempotentNoOp(snapshot, "Call is already cancelled.")
                } else {
                    terminalRejected(currentState, "cancel")
                }

            is Command.Decline ->
                if (currentState == CallState.DECLINED &&
                    command.actorUid in call.memberUids &&
                    command.actorUid != call.initiatorId
                ) {
                    Result.IdempotentNoOp(snapshot, "Call is already declined.")
                } else {
                    terminalRejected(currentState, "decline")
                }

            is Command.ExpireRing ->
                if (currentState == CallState.MISSED) {
                    Result.IdempotentNoOp(snapshot, "Call is already marked missed.")
                } else {
                    terminalRejected(currentState, "expire")
                }

            is Command.End ->
                if (currentState == CallState.ENDED) {
                    Result.IdempotentNoOp(snapshot, "Call has already ended.")
                } else {
                    terminalRejected(currentState, "end")
                }

            is Command.Fail ->
                if (currentState == CallState.FAILED) {
                    Result.IdempotentNoOp(snapshot, "Call is already failed.")
                } else {
                    terminalRejected(currentState, "fail")
                }

            is Command.ParticipantLeave ->
                if (command.actorUid in call.memberUids) {
                    Result.IdempotentNoOp(snapshot, "Call is already in terminal state ${currentState.wire}.")
                } else {
                    Result.Rejected(ErrorCode.NOT_AUTHORIZED, "Actor is not a member of this call.")
                }

            else -> terminalRejected(currentState, command::class.simpleName ?: "command")
        }
    }

    private fun terminalRejected(state: CallState, action: String): Result.Rejected =
        Result.Rejected(
            ErrorCode.TERMINAL_STATE_IMMUTABLE,
            "Cannot $action a call in terminal state ${state.wire}."
        )

    private fun applyStartRinging(
        snapshot: Snapshot,
        currentState: CallState,
        cmd: Command.StartRinging
    ): Result {
        if (currentState == CallState.RINGING) {
            return Result.IdempotentNoOp(snapshot, "Call is already ringing.")
        }
        if (!canTransition(currentState, CallState.RINGING)) {
            return Result.Rejected(
                ErrorCode.INVALID_TRANSITION,
                "Cannot transition ${currentState.wire} -> RINGING."
            )
        }
        if (cmd.ringExpiresAtMs <= cmd.nowMs) {
            return Result.Rejected(
                ErrorCode.INVALID_EXPIRY,
                "ringExpiresAtMs must be strictly after nowMs."
            )
        }
        val initiatorId = snapshot.call.initiatorId
        val updatedParticipants = snapshot.participants.mapValues { (uid, p) ->
            if (uid == initiatorId) {
                p.copy(status = CallParticipantStatus.JOINED.wire, joinedAtMs = cmd.nowMs, updatedAtMs = cmd.nowMs)
            } else if (p.parsedStatus() == CallParticipantStatus.INVITED) {
                p.copy(status = CallParticipantStatus.RINGING.wire, updatedAtMs = cmd.nowMs)
            } else {
                p
            }
        }
        val updatedCall = snapshot.call.copy(
            state = CallState.RINGING.wire,
            ringExpiresAtMs = cmd.ringExpiresAtMs,
            startedAtMs = if (snapshot.call.startedAtMs > 0L) snapshot.call.startedAtMs else cmd.nowMs,
            activeParticipantIds = if (initiatorId in snapshot.participants) listOf(initiatorId) else emptyList()
        )
        return Result.Applied(Snapshot(updatedCall, updatedParticipants))
    }

    private fun applyAccept(
        snapshot: Snapshot,
        currentState: CallState,
        mode: CallMode,
        cmd: Command.Accept
    ): Result {
        val call = snapshot.call
        if (cmd.actorUid !in call.memberUids) {
            return Result.Rejected(ErrorCode.NOT_AUTHORIZED, "Actor is not a member of this call.")
        }
        val participant = snapshot.participants[cmd.actorUid]
            ?: return Result.Rejected(ErrorCode.UNKNOWN_PARTICIPANT, "Participant record not found.")

        if (participant.parsedStatus() == CallParticipantStatus.KICKED) {
            return Result.Rejected(ErrorCode.PARTICIPANT_REMOVED, "Participant was removed from this call.")
        }

        // Duplicate accept by the same participant is safely idempotent (if call hasn't expired).
        if (participant.parsedStatus() == CallParticipantStatus.JOINED &&
            currentState in setOf(CallState.CONNECTING, CallState.ACTIVE)
        ) {
            return Result.IdempotentNoOp(snapshot, "Participant has already accepted this call.")
        }

        // Initiator is already seated in a direct call; cannot accept their own invite to advance state.
        if (mode == CallMode.DIRECT && cmd.actorUid == call.initiatorId && currentState == CallState.RINGING) {
            return Result.IdempotentNoOp(snapshot, "Initiator is already in the outgoing direct call.")
        }

        // Reject late accepts on an expired ringing call (nobody else has connected yet).
        if (call.isRingExpired(cmd.nowMs)) {
            return Result.Rejected(ErrorCode.RING_EXPIRED, "Call ring window has expired.")
        }

        val targetState = when (currentState) {
            CallState.RINGING -> CallState.CONNECTING
            CallState.CONNECTING -> CallState.CONNECTING
            CallState.ACTIVE -> if (mode == CallMode.GROUP) CallState.ACTIVE else null
            else -> null
        } ?: return Result.Rejected(
            ErrorCode.INVALID_TRANSITION,
            "Cannot accept call in state ${currentState.wire}."
        )

        if (targetState != currentState && !canTransition(currentState, targetState)) {
            return Result.Rejected(
                ErrorCode.INVALID_TRANSITION,
                "Cannot transition ${currentState.wire} -> ${targetState.wire}."
            )
        }

        val updatedParticipant = participant.copy(
            status = CallParticipantStatus.JOINED.wire,
            joinedAtMs = if (participant.joinedAtMs > 0L) participant.joinedAtMs else cmd.nowMs,
            leftAtMs = 0L,
            updatedAtMs = cmd.nowMs
        )
        val updatedParticipants = snapshot.participants + (cmd.actorUid to updatedParticipant)
        val activeIds = updatedParticipants.values
            .filter { it.parsedStatus() == CallParticipantStatus.JOINED }
            .map { it.userId }
            .sorted()

        val updatedCall = call.copy(
            state = targetState.wire,
            activeParticipantIds = activeIds
        )
        return Result.Applied(Snapshot(updatedCall, updatedParticipants))
    }

    private fun applyMarkConnected(
        snapshot: Snapshot,
        currentState: CallState,
        mode: CallMode,
        cmd: Command.MarkConnected
    ): Result {
        val call = snapshot.call
        if (cmd.actorUid !in call.memberUids) {
            return Result.Rejected(ErrorCode.NOT_AUTHORIZED, "Actor is not a member of this call.")
        }
        val participant = snapshot.participants[cmd.actorUid]
            ?: return Result.Rejected(ErrorCode.UNKNOWN_PARTICIPANT, "Participant record not found.")

        if (participant.parsedStatus() != CallParticipantStatus.JOINED) {
            return Result.Rejected(
                ErrorCode.INVALID_TRANSITION,
                "Participant must accept/join before marking call connected."
            )
        }
        if (currentState == CallState.ACTIVE) {
            return Result.IdempotentNoOp(snapshot, "Call is already active.")
        }
        if (!canTransition(currentState, CallState.ACTIVE)) {
            return Result.Rejected(
                ErrorCode.INVALID_TRANSITION,
                "Cannot transition ${currentState.wire} -> ACTIVE."
            )
        }
        if (mode == CallMode.DIRECT && call.activeParticipantIds.size < 2) {
            return Result.Rejected(
                ErrorCode.INVALID_TRANSITION,
                "Direct call requires both participants before becoming ACTIVE."
            )
        }
        val updatedCall = call.copy(
            state = CallState.ACTIVE.wire,
            connectedAtMs = if (call.connectedAtMs > 0L) call.connectedAtMs else cmd.nowMs
        )
        return Result.Applied(Snapshot(updatedCall, snapshot.participants))
    }

    private fun applyLeave(
        snapshot: Snapshot,
        currentState: CallState,
        mode: CallMode,
        cmd: Command.ParticipantLeave
    ): Result {
        val call = snapshot.call
        if (cmd.actorUid !in call.memberUids) {
            return Result.Rejected(ErrorCode.NOT_AUTHORIZED, "Actor is not a member of this call.")
        }
        val participant = snapshot.participants[cmd.actorUid]
            ?: return Result.Rejected(ErrorCode.UNKNOWN_PARTICIPANT, "Participant record not found.")

        if (participant.parsedStatus().isTerminal) {
            return Result.IdempotentNoOp(snapshot, "Participant already left/terminated (${participant.status}).")
        }

        // Before anyone answers, initiator leaving is a cancel and direct callee leaving is a decline.
        if (currentState in setOf(CallState.INITIATED, CallState.RINGING)) {
            return if (cmd.actorUid == call.initiatorId) {
                applyCancel(snapshot, currentState, Command.Cancel(cmd.actorUid, cmd.nowMs))
            } else {
                applyDecline(snapshot, currentState, mode, Command.Decline(cmd.actorUid, cmd.nowMs))
            }
        }

        val updatedParticipant = participant.copy(
            status = CallParticipantStatus.LEFT.wire,
            leftAtMs = cmd.nowMs,
            updatedAtMs = cmd.nowMs
        )
        val updatedParticipants = snapshot.participants + (cmd.actorUid to updatedParticipant)
        val remainingJoined = updatedParticipants.values
            .filter { it.parsedStatus() == CallParticipantStatus.JOINED }
            .map { it.userId }
            .sorted()

        // Direct calls always terminate when either peer leaves an active/connecting call.
        if (mode == CallMode.DIRECT) {
            return finalizeCall(
                call = call,
                participants = updatedParticipants,
                targetState = CallState.ENDED,
                reason = CallEndReason.COMPLETED,
                nowMs = cmd.nowMs
            )
        }

        // Group calls remain ACTIVE as long as at least one participant stays joined.
        if (remainingJoined.isNotEmpty()) {
            val updatedCall = call.copy(activeParticipantIds = remainingJoined)
            return Result.Applied(Snapshot(updatedCall, updatedParticipants))
        }

        return finalizeCall(
            call = call,
            participants = updatedParticipants,
            targetState = CallState.ENDED,
            reason = CallEndReason.ALL_PARTICIPANTS_LEFT,
            nowMs = cmd.nowMs
        )
    }

    private fun applyDecline(
        snapshot: Snapshot,
        currentState: CallState,
        mode: CallMode,
        cmd: Command.Decline
    ): Result {
        val call = snapshot.call
        if (cmd.actorUid !in call.memberUids) {
            return Result.Rejected(ErrorCode.NOT_AUTHORIZED, "Actor is not a member of this call.")
        }
        if (cmd.actorUid == call.initiatorId) {
            return Result.Rejected(
                ErrorCode.NOT_AUTHORIZED,
                "Initiator must cancel rather than decline their own call."
            )
        }
        val participant = snapshot.participants[cmd.actorUid]
            ?: return Result.Rejected(ErrorCode.UNKNOWN_PARTICIPANT, "Participant record not found.")

        if (participant.parsedStatus() == CallParticipantStatus.DECLINED) {
            return Result.IdempotentNoOp(snapshot, "Participant has already declined.")
        }
        if (currentState !in setOf(CallState.INITIATED, CallState.RINGING)) {
            if (mode == CallMode.GROUP && participant.parsedStatus() in setOf(
                    CallParticipantStatus.INVITED,
                    CallParticipantStatus.RINGING
                )
            ) {
                val updatedParticipants = snapshot.participants + (
                    cmd.actorUid to participant.copy(
                        status = CallParticipantStatus.DECLINED.wire,
                        updatedAtMs = cmd.nowMs
                    )
                )
                return Result.Applied(Snapshot(call, updatedParticipants))
            }
            return Result.Rejected(
                ErrorCode.INVALID_TRANSITION,
                "Cannot decline call in state ${currentState.wire}."
            )
        }

        val updatedParticipants = snapshot.participants + (
            cmd.actorUid to participant.copy(
                status = CallParticipantStatus.DECLINED.wire,
                updatedAtMs = cmd.nowMs
            )
        )

        if (mode == CallMode.DIRECT) {
            return finalizeCall(
                call = call,
                participants = updatedParticipants,
                targetState = CallState.DECLINED,
                reason = CallEndReason.CALLEE_DECLINED,
                nowMs = cmd.nowMs
            )
        }

        // In group calls, decline ends the call only if every invited non-host user declined.
        val nonHostParticipants = updatedParticipants.values.filter { it.userId != call.initiatorId }
        val allDeclined = nonHostParticipants.isNotEmpty() &&
            nonHostParticipants.all { it.parsedStatus() == CallParticipantStatus.DECLINED }

        return if (allDeclined) {
            finalizeCall(
                call = call,
                participants = updatedParticipants,
                targetState = CallState.DECLINED,
                reason = CallEndReason.CALLEE_DECLINED,
                nowMs = cmd.nowMs
            )
        } else {
            Result.Applied(Snapshot(call, updatedParticipants))
        }
    }

    private fun applyCancel(
        snapshot: Snapshot,
        currentState: CallState,
        cmd: Command.Cancel
    ): Result {
        val call = snapshot.call
        if (cmd.actorUid != call.initiatorId) {
            return Result.Rejected(ErrorCode.NOT_AUTHORIZED, "Only the call initiator can cancel a ringing call.")
        }
        if (!canTransition(currentState, CallState.CANCELLED)) {
            return Result.Rejected(
                ErrorCode.INVALID_TRANSITION,
                "Cannot cancel call in state ${currentState.wire}."
            )
        }
        return finalizeCall(
            call = call,
            participants = snapshot.participants,
            targetState = CallState.CANCELLED,
            reason = CallEndReason.CALLER_CANCELLED,
            nowMs = cmd.nowMs
        )
    }

    private fun applyExpireRing(
        snapshot: Snapshot,
        currentState: CallState,
        cmd: Command.ExpireRing
    ): Result {
        val call = snapshot.call
        if (!canTransition(currentState, CallState.MISSED)) {
            return Result.Rejected(
                ErrorCode.INVALID_TRANSITION,
                "Cannot expire ring for call in state ${currentState.wire}."
            )
        }
        if (call.ringExpiresAtMs <= 0L || cmd.nowMs < call.ringExpiresAtMs) {
            return Result.Rejected(
                ErrorCode.RING_NOT_EXPIRED,
                "Call ring window has not expired yet."
            )
        }
        return finalizeCall(
            call = call,
            participants = snapshot.participants,
            targetState = CallState.MISSED,
            reason = CallEndReason.RING_TIMEOUT,
            nowMs = cmd.nowMs
        )
    }

    private fun applyEnd(
        snapshot: Snapshot,
        currentState: CallState,
        mode: CallMode,
        cmd: Command.End
    ): Result {
        val call = snapshot.call
        if (!cmd.isServerAction) {
            if (cmd.actorUid !in call.memberUids) {
                return Result.Rejected(ErrorCode.NOT_AUTHORIZED, "Actor is not a member of this call.")
            }
            if (mode == CallMode.GROUP) {
                val role = snapshot.participants[cmd.actorUid]?.parsedRole()
                if (role != CallParticipantRole.HOST && cmd.actorUid != call.initiatorId) {
                    return Result.Rejected(
                        ErrorCode.NOT_AUTHORIZED,
                        "Only the host can end a group call for everyone."
                    )
                }
            }
        }
        if (!canTransition(currentState, CallState.ENDED)) {
            return Result.Rejected(
                ErrorCode.INVALID_TRANSITION,
                "Cannot end call in state ${currentState.wire}; use cancel or decline before connecting."
            )
        }
        return finalizeCall(
            call = call,
            participants = snapshot.participants,
            targetState = CallState.ENDED,
            reason = cmd.reason,
            nowMs = cmd.nowMs
        )
    }

    private fun applyFail(
        snapshot: Snapshot,
        currentState: CallState,
        cmd: Command.Fail
    ): Result {
        if (!canTransition(currentState, CallState.FAILED)) {
            return Result.Rejected(
                ErrorCode.INVALID_TRANSITION,
                "Cannot transition ${currentState.wire} -> FAILED."
            )
        }
        return finalizeCall(
            call = snapshot.call,
            participants = snapshot.participants,
            targetState = CallState.FAILED,
            reason = cmd.reason,
            nowMs = cmd.nowMs
        )
    }

    private fun finalizeCall(
        call: VybesCall,
        participants: Map<String, VybesCallParticipant>,
        targetState: CallState,
        reason: CallEndReason,
        nowMs: Long
    ): Result.Applied {
        val nextStatusForWaiting = if (targetState == CallState.MISSED) {
            CallParticipantStatus.MISSED
        } else {
            CallParticipantStatus.LEFT
        }
        val finalizedParticipants = participants.mapValues { (_, p) ->
            val st = p.parsedStatus()
            when {
                st.isTerminal -> p
                st == CallParticipantStatus.JOINED -> p.copy(
                    status = CallParticipantStatus.LEFT.wire,
                    leftAtMs = if (p.leftAtMs > 0L) p.leftAtMs else nowMs,
                    updatedAtMs = nowMs
                )
                else -> p.copy(
                    status = nextStatusForWaiting.wire,
                    updatedAtMs = nowMs
                )
            }
        }
        val durationSec = if (call.connectedAtMs > 0L && nowMs > call.connectedAtMs) {
            (nowMs - call.connectedAtMs) / 1000L
        } else {
            0L
        }
        val finalizedCall = call.copy(
            state = targetState.wire,
            endReason = reason.wire,
            activeParticipantIds = emptyList(),
            endedAtMs = nowMs,
            durationSec = durationSec
        )
        return Result.Applied(Snapshot(finalizedCall, finalizedParticipants))
    }
}

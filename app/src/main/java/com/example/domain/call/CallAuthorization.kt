package com.example.domain.call

import com.example.data.model.CallMode
import com.example.data.model.CallParticipantRole
import com.example.data.model.CallParticipantStatus
import com.example.data.model.CallState
import com.example.data.model.CallType
import com.example.data.model.VybesCall
import com.example.data.model.VybesCallParticipant

/**
 * Pure Kotlin authorization and validation policy for VYBES Phase 3 calling.
 * Mirrors the exact zero-trust checks enforced server-side in Cloud Functions (Subphase 3.2):
 * - Never trusts client-supplied participant lists, roles, or call modes.
 * - Derives authorized membership strictly from server-loaded conversation snapshots.
 * - Enforces mutual block lists and account suspension rules.
 */
object CallAuthorization {

    const val MAX_GROUP_CALL_PARTICIPANTS = 16
    const val DEFAULT_RING_TIMEOUT_MS = 45_000L
    const val MIN_RING_TIMEOUT_MS = 10_000L
    const val MAX_RING_TIMEOUT_MS = 90_000L

    data class ConversationSnapshot(
        val id: String,
        val memberUids: Set<String>,
        val groupChat: Boolean,
        val requestStatus: String = "ACCEPTED",
        val isRequest: Boolean = false
    )

    data class UserSafetySnapshot(
        val uid: String,
        val suspended: Boolean = false,
        val blockedUids: Set<String> = emptySet()
    )

    enum class DenyCode {
        UNAUTHENTICATED,
        INVALID_CONVERSATION,
        NOT_CONVERSATION_MEMBER,
        CONVERSATION_DECLINED,
        CONVERSATION_REQUEST_PENDING,
        INVALID_CALL_MODE,
        CALL_SIZE_EXCEEDED,
        CALLER_SUSPENDED,
        PEER_SUSPENDED,
        USER_BLOCKED,
        NO_ELIGIBLE_RECIPIENTS,
        CALL_ALREADY_ACTIVE,
        CALL_TERMINAL,
        RING_EXPIRED,
        NOT_CALL_MEMBER,
        PARTICIPANT_KICKED,
        HOST_REQUIRED,
        INVALID_RING_TIMEOUT
    }

    data class AuthorizedCallPlan(
        val mode: CallMode,
        val callType: CallType,
        val initiatorId: String,
        val authoritativeMemberUids: List<String>,
        val invitedUids: List<String>,
        val excludedBlockedOrSuspendedUids: List<String>,
        val ringTimeoutMs: Long
    )

    sealed class AuthResult<out T> {
        data class Allowed<T>(val value: T) : AuthResult<T>()
        data class Denied(val code: DenyCode, val message: String) : AuthResult<Nothing>()
    }

    /**
     * Authorizes initiating a call from an authoritative conversation snapshot.
     * Deliberately accepts NO client-supplied participant list or role fields.
     */
    fun authorizeInitiate(
        authenticatedCallerUid: String,
        requestedCallType: CallType,
        conversation: ConversationSnapshot?,
        userSafetyByUid: Map<String, UserSafetySnapshot>,
        existingActiveCallForConversation: VybesCall? = null,
        ringTimeoutMs: Long = DEFAULT_RING_TIMEOUT_MS,
        nowMs: Long = System.currentTimeMillis()
    ): AuthResult<AuthorizedCallPlan> {
        if (authenticatedCallerUid.isBlank()) {
            return AuthResult.Denied(DenyCode.UNAUTHENTICATED, "Authentication required to start a call.")
        }
        if (ringTimeoutMs !in MIN_RING_TIMEOUT_MS..MAX_RING_TIMEOUT_MS) {
            return AuthResult.Denied(
                DenyCode.INVALID_RING_TIMEOUT,
                "Ring timeout must be between ${MIN_RING_TIMEOUT_MS / 1000}s and ${MAX_RING_TIMEOUT_MS / 1000}s."
            )
        }
        if (conversation == null || conversation.id.isBlank()) {
            return AuthResult.Denied(DenyCode.INVALID_CONVERSATION, "Conversation not found.")
        }
        val cleanMembers = conversation.memberUids.map { it.trim() }.filter { it.isNotBlank() }.toSet()
        if (authenticatedCallerUid !in cleanMembers) {
            return AuthResult.Denied(
                DenyCode.NOT_CONVERSATION_MEMBER,
                "Caller is not a member of this conversation."
            )
        }
        if (conversation.requestStatus.equals("DECLINED", ignoreCase = true)) {
            return AuthResult.Denied(
                DenyCode.CONVERSATION_DECLINED,
                "Calls are blocked in a declined message request."
            )
        }
        if (conversation.isRequest || conversation.requestStatus.equals("PENDING", ignoreCase = true)) {
            return AuthResult.Denied(
                DenyCode.CONVERSATION_REQUEST_PENDING,
                "Accept the message request before calling."
            )
        }

        val callerSafety = userSafetyByUid[authenticatedCallerUid]
            ?: UserSafetySnapshot(uid = authenticatedCallerUid)
        if (callerSafety.suspended) {
            return AuthResult.Denied(
                DenyCode.CALLER_SUSPENDED,
                "Suspended accounts cannot place calls."
            )
        }

        if (existingActiveCallForConversation != null &&
            !existingActiveCallForConversation.isTerminal() &&
            !existingActiveCallForConversation.isRingExpired(nowMs)
        ) {
            return AuthResult.Denied(
                DenyCode.CALL_ALREADY_ACTIVE,
                "A call is already active or ringing in this conversation."
            )
        }

        val mode = if (conversation.groupChat) CallMode.GROUP else CallMode.DIRECT
        val otherMembers = cleanMembers.filter { it != authenticatedCallerUid }.sorted()

        if (mode == CallMode.DIRECT && otherMembers.size != 1) {
            return AuthResult.Denied(
                DenyCode.INVALID_CALL_MODE,
                "Direct calls require exactly two distinct conversation members."
            )
        }
        if (mode == CallMode.GROUP && cleanMembers.size > MAX_GROUP_CALL_PARTICIPANTS) {
            return AuthResult.Denied(
                DenyCode.CALL_SIZE_EXCEEDED,
                "Group calls support up to $MAX_GROUP_CALL_PARTICIPANTS participants."
            )
        }
        if (otherMembers.isEmpty()) {
            return AuthResult.Denied(
                DenyCode.NO_ELIGIBLE_RECIPIENTS,
                "No eligible recipients available to call."
            )
        }

        val eligibleCallees = mutableListOf<String>()
        val excluded = mutableListOf<String>()
        for (calleeUid in otherMembers) {
            val calleeSafety = userSafetyByUid[calleeUid] ?: UserSafetySnapshot(uid = calleeUid)
            val blockedMutually =
                calleeUid in callerSafety.blockedUids ||
                    authenticatedCallerUid in calleeSafety.blockedUids

            if (blockedMutually) {
                if (mode == CallMode.DIRECT) {
                    return AuthResult.Denied(
                        DenyCode.USER_BLOCKED,
                        "Cannot call a blocked user or a user who blocked you."
                    )
                }
                excluded.add(calleeUid)
                continue
            }
            if (calleeSafety.suspended) {
                if (mode == CallMode.DIRECT) {
                    return AuthResult.Denied(
                        DenyCode.PEER_SUSPENDED,
                        "This account is currently unavailable for calls."
                    )
                }
                excluded.add(calleeUid)
                continue
            }
            eligibleCallees.add(calleeUid)
        }

        if (eligibleCallees.isEmpty()) {
            return AuthResult.Denied(
                DenyCode.NO_ELIGIBLE_RECIPIENTS,
                "No eligible recipients remain after safety and block checks."
            )
        }

        val authoritativeMembers = (listOf(authenticatedCallerUid) + eligibleCallees).distinct().sorted()
        return AuthResult.Allowed(
            AuthorizedCallPlan(
                mode = mode,
                callType = requestedCallType,
                initiatorId = authenticatedCallerUid,
                authoritativeMemberUids = authoritativeMembers,
                invitedUids = eligibleCallees,
                excludedBlockedOrSuspendedUids = excluded,
                ringTimeoutMs = ringTimeoutMs
            )
        )
    }

    /**
     * Authorizes accepting or joining an existing server-created call.
     */
    fun authorizeJoin(
        authenticatedUid: String,
        call: VybesCall,
        existingParticipant: VybesCallParticipant?,
        userSafetyByUid: Map<String, UserSafetySnapshot>,
        nowMs: Long = System.currentTimeMillis()
    ): AuthResult<CallParticipantRole> {
        if (authenticatedUid.isBlank()) {
            return AuthResult.Denied(DenyCode.UNAUTHENTICATED, "Authentication required to join a call.")
        }
        if (call.isTerminal()) {
            return AuthResult.Denied(DenyCode.CALL_TERMINAL, "This call has already ended.")
        }
        if (call.isRingExpired(nowMs)) {
            return AuthResult.Denied(DenyCode.RING_EXPIRED, "This call has expired.")
        }
        val role = deriveRole(call, authenticatedUid)
            ?: return AuthResult.Denied(DenyCode.NOT_CALL_MEMBER, "User is not authorized for this call.")

        if (existingParticipant?.parsedStatus() == CallParticipantStatus.KICKED) {
            return AuthResult.Denied(DenyCode.PARTICIPANT_KICKED, "Participant was removed from this call.")
        }

        val callerSafety = userSafetyByUid[authenticatedUid] ?: UserSafetySnapshot(uid = authenticatedUid)
        if (callerSafety.suspended) {
            return AuthResult.Denied(DenyCode.CALLER_SUSPENDED, "Suspended accounts cannot join calls.")
        }

        if (call.parsedMode() == CallMode.DIRECT && authenticatedUid != call.initiatorId) {
            val hostSafety = userSafetyByUid[call.initiatorId] ?: UserSafetySnapshot(uid = call.initiatorId)
            if (call.initiatorId in callerSafety.blockedUids || authenticatedUid in hostSafety.blockedUids) {
                return AuthResult.Denied(DenyCode.USER_BLOCKED, "Cannot join a call with a blocked user.")
            }
        }
        return AuthResult.Allowed(role)
    }

    /**
     * Derives participant role strictly from the server-recorded call document,
     * ignoring any client-supplied role claim.
     */
    fun deriveRole(call: VybesCall, authenticatedUid: String): CallParticipantRole? {
        if (authenticatedUid.isBlank() || authenticatedUid !in call.memberUids) return null
        return if (authenticatedUid == call.initiatorId) {
            CallParticipantRole.HOST
        } else {
            CallParticipantRole.PARTICIPANT
        }
    }

    /**
     * Authorizes ending a call for all participants (host-only for group calls).
     */
    fun authorizeEndForAll(
        authenticatedUid: String,
        call: VybesCall
    ): AuthResult<Unit> {
        if (authenticatedUid.isBlank()) {
            return AuthResult.Denied(DenyCode.UNAUTHENTICATED, "Authentication required.")
        }
        if (call.isTerminal()) {
            return AuthResult.Denied(DenyCode.CALL_TERMINAL, "Call is already in terminal state ${call.state}.")
        }
        val role = deriveRole(call, authenticatedUid)
            ?: return AuthResult.Denied(DenyCode.NOT_CALL_MEMBER, "User is not a member of this call.")

        if (call.parsedMode() == CallMode.GROUP && role != CallParticipantRole.HOST) {
            return AuthResult.Denied(DenyCode.HOST_REQUIRED, "Only the host can end a group call for everyone.")
        }
        return AuthResult.Allowed(Unit)
    }

    /**
     * Authorizes kicking a participant from an active/ringing group call (host-only, cannot kick self).
     */
    fun authorizeKick(
        authenticatedUid: String,
        targetUid: String,
        call: VybesCall
    ): AuthResult<Unit> {
        if (authenticatedUid.isBlank()) {
            return AuthResult.Denied(DenyCode.UNAUTHENTICATED, "Authentication required.")
        }
        if (call.isTerminal()) {
            return AuthResult.Denied(DenyCode.CALL_TERMINAL, "Cannot remove participants from an ended call.")
        }
        if (call.parsedMode() != CallMode.GROUP) {
            return AuthResult.Denied(DenyCode.INVALID_CALL_MODE, "Removing participants applies only to group calls.")
        }
        if (deriveRole(call, authenticatedUid) != CallParticipantRole.HOST) {
            return AuthResult.Denied(DenyCode.HOST_REQUIRED, "Only the host can remove participants.")
        }
        if (targetUid == authenticatedUid || targetUid !in call.memberUids) {
            return AuthResult.Denied(DenyCode.NOT_CALL_MEMBER, "Target participant cannot be removed.")
        }
        return AuthResult.Allowed(Unit)
    }

    /**
     * Validates that a terminal transition cannot reopen or rewrite a finalized call state.
     */
    fun isTerminalImmutable(currentState: CallState, nextState: CallState): Boolean =
        currentState.isTerminal && nextState != currentState
}

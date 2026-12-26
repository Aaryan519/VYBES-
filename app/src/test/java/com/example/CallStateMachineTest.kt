package com.example

import com.example.data.model.CallEndReason
import com.example.data.model.CallMode
import com.example.data.model.CallParticipantRole
import com.example.data.model.CallParticipantStatus
import com.example.data.model.CallState
import com.example.data.model.CallType
import com.example.data.model.VybesCall
import com.example.data.model.VybesCallParticipant
import com.example.domain.call.CallAuthorization
import com.example.domain.call.CallStateMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallStateMachineTest {

    private fun directSnapshot(
        state: CallState = CallState.INITIATED,
        ringExpiresAtMs: Long = 0L,
        connectedAtMs: Long = 0L,
        aliceStatus: CallParticipantStatus = CallParticipantStatus.INVITED,
        bobStatus: CallParticipantStatus = CallParticipantStatus.INVITED
    ): CallStateMachine.Snapshot {
        val activeIds = buildList {
            if (aliceStatus == CallParticipantStatus.JOINED) add("alice")
            if (bobStatus == CallParticipantStatus.JOINED) add("bob")
        }
        return CallStateMachine.Snapshot(
            call = VybesCall(
                id = "call_direct_1",
                conversationId = "conv_1",
                callType = CallType.VIDEO.wire,
                mode = CallMode.DIRECT.wire,
                initiatorId = "alice",
                memberUids = listOf("alice", "bob"),
                invitedUids = listOf("bob"),
                activeParticipantIds = activeIds,
                state = state.wire,
                ringExpiresAtMs = ringExpiresAtMs,
                connectedAtMs = connectedAtMs
            ),
            participants = mapOf(
                "alice" to VybesCallParticipant(
                    id = "alice", callId = "call_direct_1", userId = "alice",
                    role = CallParticipantRole.HOST.wire, status = aliceStatus.wire
                ),
                "bob" to VybesCallParticipant(
                    id = "bob", callId = "call_direct_1", userId = "bob",
                    role = CallParticipantRole.PARTICIPANT.wire, status = bobStatus.wire
                )
            )
        )
    }

    private fun groupSnapshot(
        state: CallState = CallState.INITIATED,
        ringExpiresAtMs: Long = 0L
    ): CallStateMachine.Snapshot = CallStateMachine.Snapshot(
        call = VybesCall(
            id = "call_group_1",
            conversationId = "conv_grp",
            callType = CallType.AUDIO.wire,
            mode = CallMode.GROUP.wire,
            initiatorId = "alice",
            memberUids = listOf("alice", "bob", "carol"),
            invitedUids = listOf("bob", "carol"),
            activeParticipantIds = emptyList(),
            state = state.wire,
            ringExpiresAtMs = ringExpiresAtMs
        ),
        participants = mapOf(
            "alice" to VybesCallParticipant(
                id = "alice", callId = "call_group_1", userId = "alice",
                role = CallParticipantRole.HOST.wire, status = CallParticipantStatus.INVITED.wire
            ),
            "bob" to VybesCallParticipant(
                id = "bob", callId = "call_group_1", userId = "bob",
                role = CallParticipantRole.PARTICIPANT.wire, status = CallParticipantStatus.INVITED.wire
            ),
            "carol" to VybesCallParticipant(
                id = "carol", callId = "call_group_1", userId = "carol",
                role = CallParticipantRole.PARTICIPANT.wire, status = CallParticipantStatus.INVITED.wire
            )
        )
    )

    private fun requireApplied(res: CallStateMachine.Result): CallStateMachine.Snapshot {
        assertTrue("Expected Applied but got $res", res is CallStateMachine.Result.Applied)
        return (res as CallStateMachine.Result.Applied).snapshot
    }

    @Test
    fun transitionMatrixMatchesAuditExactly() {
        assertTrue(CallStateMachine.canTransition(CallState.INITIATED, CallState.RINGING))
        assertTrue(CallStateMachine.canTransition(CallState.INITIATED, CallState.CANCELLED))
        assertTrue(CallStateMachine.canTransition(CallState.INITIATED, CallState.DECLINED))
        assertTrue(CallStateMachine.canTransition(CallState.INITIATED, CallState.MISSED))
        assertTrue(CallStateMachine.canTransition(CallState.INITIATED, CallState.FAILED))
        assertFalse(CallStateMachine.canTransition(CallState.INITIATED, CallState.CONNECTING))
        assertFalse(CallStateMachine.canTransition(CallState.INITIATED, CallState.ACTIVE))
        assertFalse(CallStateMachine.canTransition(CallState.INITIATED, CallState.ENDED))

        assertTrue(CallStateMachine.canTransition(CallState.RINGING, CallState.CONNECTING))
        assertTrue(CallStateMachine.canTransition(CallState.RINGING, CallState.CANCELLED))
        assertTrue(CallStateMachine.canTransition(CallState.RINGING, CallState.DECLINED))
        assertTrue(CallStateMachine.canTransition(CallState.RINGING, CallState.MISSED))
        assertTrue(CallStateMachine.canTransition(CallState.RINGING, CallState.FAILED))
        assertFalse(CallStateMachine.canTransition(CallState.RINGING, CallState.ACTIVE))
        assertFalse(CallStateMachine.canTransition(CallState.RINGING, CallState.ENDED))

        assertTrue(CallStateMachine.canTransition(CallState.CONNECTING, CallState.ACTIVE))
        assertTrue(CallStateMachine.canTransition(CallState.CONNECTING, CallState.ENDED))
        assertTrue(CallStateMachine.canTransition(CallState.CONNECTING, CallState.FAILED))
        assertFalse(CallStateMachine.canTransition(CallState.CONNECTING, CallState.CANCELLED))
        assertFalse(CallStateMachine.canTransition(CallState.CONNECTING, CallState.MISSED))

        assertTrue(CallStateMachine.canTransition(CallState.ACTIVE, CallState.ENDED))
        assertTrue(CallStateMachine.canTransition(CallState.ACTIVE, CallState.FAILED))
        assertFalse(CallStateMachine.canTransition(CallState.ACTIVE, CallState.RINGING))
        assertFalse(CallStateMachine.canTransition(CallState.ACTIVE, CallState.DECLINED))

        val terminals = listOf(
            CallState.ENDED, CallState.MISSED, CallState.DECLINED, CallState.CANCELLED, CallState.FAILED
        )
        for (terminal in terminals) {
            assertTrue(terminal.isTerminal)
            for (target in CallState.entries) {
                assertFalse(
                    "Terminal $terminal must never transition to $target",
                    CallStateMachine.canTransition(terminal, target)
                )
            }
        }
    }

    @Test
    fun directCallFullLifecycleHappyPathAndDuration() {
        val t0 = 1_000_000L
        var snap = directSnapshot()

        snap = requireApplied(CallStateMachine.apply(snap, CallStateMachine.Command.StartRinging(t0 + 45_000L, t0)))
        assertEquals(CallState.RINGING, snap.call.parsedState())
        assertEquals(CallParticipantStatus.JOINED, snap.participants["alice"]?.parsedStatus())
        assertEquals(CallParticipantStatus.RINGING, snap.participants["bob"]?.parsedStatus())

        snap = requireApplied(CallStateMachine.apply(snap, CallStateMachine.Command.Accept("bob", t0 + 5_000L)))
        assertEquals(CallState.CONNECTING, snap.call.parsedState())
        assertEquals(listOf("alice", "bob"), snap.call.activeParticipantIds)

        snap = requireApplied(CallStateMachine.apply(snap, CallStateMachine.Command.MarkConnected("bob", t0 + 7_000L)))
        assertEquals(CallState.ACTIVE, snap.call.parsedState())
        assertEquals(t0 + 7_000L, snap.call.connectedAtMs)

        // Direct call terminates immediately when either participant leaves
        snap = requireApplied(CallStateMachine.apply(snap, CallStateMachine.Command.ParticipantLeave("bob", t0 + 67_000L)))
        assertEquals(CallState.ENDED, snap.call.parsedState())
        assertEquals(CallEndReason.COMPLETED, snap.call.parsedEndReason())
        assertEquals(60L, snap.call.durationSec)
        assertTrue(snap.call.activeParticipantIds.isEmpty())
        assertEquals(CallParticipantStatus.LEFT, snap.participants["alice"]?.parsedStatus())
        assertEquals(CallParticipantStatus.LEFT, snap.participants["bob"]?.parsedStatus())
    }

    @Test
    fun groupCallStaysActiveUntilLastParticipantLeavesOrHostEnds() {
        val t0 = 2_000_000L
        var snap = groupSnapshot()

        snap = requireApplied(CallStateMachine.apply(snap, CallStateMachine.Command.StartRinging(t0 + 45_000L, t0)))
        snap = requireApplied(CallStateMachine.apply(snap, CallStateMachine.Command.Accept("bob", t0 + 2_000L)))
        snap = requireApplied(CallStateMachine.apply(snap, CallStateMachine.Command.MarkConnected("bob", t0 + 3_000L)))
        assertEquals(CallState.ACTIVE, snap.call.parsedState())

        // Carol joins late while call is ACTIVE
        snap = requireApplied(CallStateMachine.apply(snap, CallStateMachine.Command.Accept("carol", t0 + 10_000L)))
        assertEquals(listOf("alice", "bob", "carol"), snap.call.activeParticipantIds)

        // Bob leaves -> call remains ACTIVE with alice & carol
        snap = requireApplied(CallStateMachine.apply(snap, CallStateMachine.Command.ParticipantLeave("bob", t0 + 20_000L)))
        assertEquals(CallState.ACTIVE, snap.call.parsedState())
        assertEquals(listOf("alice", "carol"), snap.call.activeParticipantIds)

        // Non-host Carol cannot end group call for everyone
        val nonHostEnd = CallStateMachine.apply(
            snap,
            CallStateMachine.Command.End("carol", CallEndReason.HOST_ENDED, t0 + 25_000L)
        )
        assertTrue(nonHostEnd is CallStateMachine.Result.Rejected)
        assertEquals(CallStateMachine.ErrorCode.NOT_AUTHORIZED, (nonHostEnd as CallStateMachine.Result.Rejected).code)

        // Alice leaves -> Carol remains alone, call stays ACTIVE
        snap = requireApplied(CallStateMachine.apply(snap, CallStateMachine.Command.ParticipantLeave("alice", t0 + 30_000L)))
        assertEquals(CallState.ACTIVE, snap.call.parsedState())
        assertEquals(listOf("carol"), snap.call.activeParticipantIds)

        // Last participant Carol leaves -> call ends with ALL_PARTICIPANTS_LEFT
        snap = requireApplied(CallStateMachine.apply(snap, CallStateMachine.Command.ParticipantLeave("carol", t0 + 40_000L)))
        assertEquals(CallState.ENDED, snap.call.parsedState())
        assertEquals(CallEndReason.ALL_PARTICIPANTS_LEFT, snap.call.parsedEndReason())
        assertEquals(37L, snap.call.durationSec)
    }

    @Test
    fun groupDeclineEndsCallOnlyWhenAllNonHostParticipantsDecline() {
        val t0 = 3_000_000L
        var snap = groupSnapshot()
        snap = requireApplied(CallStateMachine.apply(snap, CallStateMachine.Command.StartRinging(t0 + 45_000L, t0)))

        // Only Bob declines -> call remains RINGING for Carol
        snap = requireApplied(CallStateMachine.apply(snap, CallStateMachine.Command.Decline("bob", t0 + 4_000L)))
        assertEquals(CallState.RINGING, snap.call.parsedState())
        assertEquals(CallParticipantStatus.DECLINED, snap.participants["bob"]?.parsedStatus())

        // Now Carol declines -> all non-host declined, call becomes DECLINED
        snap = requireApplied(CallStateMachine.apply(snap, CallStateMachine.Command.Decline("carol", t0 + 6_000L)))
        assertEquals(CallState.DECLINED, snap.call.parsedState())
        assertEquals(CallEndReason.CALLEE_DECLINED, snap.call.parsedEndReason())
    }

    @Test
    fun ringExpirationBoundariesAndLateAcceptRejection() {
        val t0 = 4_000_000L
        val expiresAt = t0 + 45_000L
        var snap = directSnapshot()
        snap = requireApplied(CallStateMachine.apply(snap, CallStateMachine.Command.StartRinging(expiresAt, t0)))

        // Invalid expiry rejected on StartRinging
        val badExpiry = CallStateMachine.apply(
            directSnapshot(),
            CallStateMachine.Command.StartRinging(ringExpiresAtMs = t0, nowMs = t0)
        )
        assertEquals(CallStateMachine.ErrorCode.INVALID_EXPIRY, (badExpiry as CallStateMachine.Result.Rejected).code)

        // 1ms before expiry -> ExpireRing rejected
        val tooEarly = CallStateMachine.apply(snap, CallStateMachine.Command.ExpireRing(expiresAt - 1L))
        assertEquals(CallStateMachine.ErrorCode.RING_NOT_EXPIRED, (tooEarly as CallStateMachine.Result.Rejected).code)

        // Accept at exact expiry timestamp -> RING_EXPIRED
        val lateAccept = CallStateMachine.apply(snap, CallStateMachine.Command.Accept("bob", expiresAt))
        assertEquals(CallStateMachine.ErrorCode.RING_EXPIRED, (lateAccept as CallStateMachine.Result.Rejected).code)

        // ExpireRing at exact expiry timestamp -> MISSED
        snap = requireApplied(CallStateMachine.apply(snap, CallStateMachine.Command.ExpireRing(expiresAt)))
        assertEquals(CallState.MISSED, snap.call.parsedState())
        assertEquals(CallEndReason.RING_TIMEOUT, snap.call.parsedEndReason())
        assertEquals(CallParticipantStatus.MISSED, snap.participants["bob"]?.parsedStatus())

        // Duplicate ExpireRing -> idempotent no-op
        val dupExpire = CallStateMachine.apply(snap, CallStateMachine.Command.ExpireRing(expiresAt + 5_000L))
        assertTrue(dupExpire is CallStateMachine.Result.IdempotentNoOp)

        // Cannot expire an ACTIVE call
        val activeSnap = directSnapshot(
            state = CallState.ACTIVE,
            ringExpiresAtMs = expiresAt,
            connectedAtMs = t0 + 3_000L,
            aliceStatus = CallParticipantStatus.JOINED,
            bobStatus = CallParticipantStatus.JOINED
        )
        val expireActive = CallStateMachine.apply(activeSnap, CallStateMachine.Command.ExpireRing(expiresAt + 10_000L))
        assertEquals(CallStateMachine.ErrorCode.INVALID_TRANSITION, (expireActive as CallStateMachine.Result.Rejected).code)
    }

    @Test
    fun duplicateOperationsAreIdempotentAndTerminalStatesCannotResurrect() {
        val t0 = 5_000_000L
        var snap = directSnapshot()
        snap = requireApplied(CallStateMachine.apply(snap, CallStateMachine.Command.StartRinging(t0 + 45_000L, t0)))

        // Duplicate StartRinging -> idempotent
        assertTrue(
            CallStateMachine.apply(snap, CallStateMachine.Command.StartRinging(t0 + 60_000L, t0 + 1_000L))
                is CallStateMachine.Result.IdempotentNoOp
        )

        // Non-initiator cannot cancel
        assertEquals(
            CallStateMachine.ErrorCode.NOT_AUTHORIZED,
            (CallStateMachine.apply(snap, CallStateMachine.Command.Cancel("bob", t0 + 2_000L)) as CallStateMachine.Result.Rejected).code
        )

        // Cancel -> CANCELLED, duplicate Cancel -> idempotent
        val cancelled = requireApplied(CallStateMachine.apply(snap, CallStateMachine.Command.Cancel("alice", t0 + 3_000L)))
        assertEquals(CallState.CANCELLED, cancelled.call.parsedState())
        assertTrue(
            CallStateMachine.apply(cancelled, CallStateMachine.Command.Cancel("alice", t0 + 4_000L))
                is CallStateMachine.Result.IdempotentNoOp
        )

        // Attempting to resurrect CANCELLED call with Accept / StartRinging / MarkConnected / End / Decline / Fail -> Rejected
        val resurrectAttempts = listOf(
            CallStateMachine.Command.StartRinging(t0 + 90_000L, t0 + 5_000L),
            CallStateMachine.Command.Accept("bob", t0 + 5_000L),
            CallStateMachine.Command.MarkConnected("bob", t0 + 5_000L),
            CallStateMachine.Command.Decline("bob", t0 + 5_000L),
            CallStateMachine.Command.ExpireRing(t0 + 50_000L),
            CallStateMachine.Command.End("alice", CallEndReason.HOST_ENDED, t0 + 5_000L),
            CallStateMachine.Command.Fail(CallEndReason.NETWORK_LOST, t0 + 5_000L)
        )
        for (cmd in resurrectAttempts) {
            val res = CallStateMachine.apply(cancelled, cmd)
            assertTrue("Expected Rejected for $cmd on CANCELLED call, got $res", res is CallStateMachine.Result.Rejected)
            assertEquals(
                CallStateMachine.ErrorCode.TERMINAL_STATE_IMMUTABLE,
                (res as CallStateMachine.Result.Rejected).code
            )
        }

        // Duplicate Accept on CONNECTING call -> idempotent
        snap = requireApplied(CallStateMachine.apply(snap, CallStateMachine.Command.Accept("bob", t0 + 2_000L)))
        assertTrue(
            CallStateMachine.apply(snap, CallStateMachine.Command.Accept("bob", t0 + 2_500L))
                is CallStateMachine.Result.IdempotentNoOp
        )

        // End -> ENDED, duplicate End -> idempotent
        val ended = requireApplied(
            CallStateMachine.apply(snap, CallStateMachine.Command.End("alice", CallEndReason.COMPLETED, t0 + 9_000L))
        )
        assertEquals(CallState.ENDED, ended.call.parsedState())
        assertTrue(
            CallStateMachine.apply(ended, CallStateMachine.Command.End("bob", CallEndReason.COMPLETED, t0 + 10_000L))
                is CallStateMachine.Result.IdempotentNoOp
        )
    }

    @Test
    fun authorizationEnforcesMembershipBlocksSuspensionsAndServerDerivedRoles() {
        val now = 6_000_000L
        val directConv = CallAuthorization.ConversationSnapshot(
            id = "c_direct", memberUids = setOf("alice", "bob"), groupChat = false
        )

        // Outsider denied
        val outsider = CallAuthorization.authorizeInitiate(
            authenticatedCallerUid = "mallory",
            requestedCallType = CallType.AUDIO,
            conversation = directConv,
            userSafetyByUid = emptyMap(),
            nowMs = now
        )
        assertEquals(CallAuthorization.DenyCode.NOT_CONVERSATION_MEMBER, (outsider as CallAuthorization.AuthResult.Denied).code)

        // Mutual block denies direct call (either direction)
        val blockedByPeer = CallAuthorization.authorizeInitiate(
            authenticatedCallerUid = "alice",
            requestedCallType = CallType.VIDEO,
            conversation = directConv,
            userSafetyByUid = mapOf("bob" to CallAuthorization.UserSafetySnapshot("bob", blockedUids = setOf("alice"))),
            nowMs = now
        )
        assertEquals(CallAuthorization.DenyCode.USER_BLOCKED, (blockedByPeer as CallAuthorization.AuthResult.Denied).code)

        // Suspended caller denied
        val suspendedCaller = CallAuthorization.authorizeInitiate(
            authenticatedCallerUid = "alice",
            requestedCallType = CallType.AUDIO,
            conversation = directConv,
            userSafetyByUid = mapOf("alice" to CallAuthorization.UserSafetySnapshot("alice", suspended = true)),
            nowMs = now
        )
        assertEquals(CallAuthorization.DenyCode.CALLER_SUSPENDED, (suspendedCaller as CallAuthorization.AuthResult.Denied).code)

        // Declined / pending DM request denied
        val declinedConv = directConv.copy(requestStatus = "DECLINED")
        assertEquals(
            CallAuthorization.DenyCode.CONVERSATION_DECLINED,
            (CallAuthorization.authorizeInitiate("alice", CallType.AUDIO, declinedConv, emptyMap(), nowMs = now)
                as CallAuthorization.AuthResult.Denied).code
        )
        val pendingConv = directConv.copy(isRequest = true, requestStatus = "PENDING")
        assertEquals(
            CallAuthorization.DenyCode.CONVERSATION_REQUEST_PENDING,
            (CallAuthorization.authorizeInitiate("alice", CallType.AUDIO, pendingConv, emptyMap(), nowMs = now)
                as CallAuthorization.AuthResult.Denied).code
        )

        // Duplicate active call denied
        val activeCall = VybesCall(
            id = "existing", conversationId = "c_direct", state = CallState.RINGING.wire,
            ringExpiresAtMs = now + 20_000L
        )
        assertEquals(
            CallAuthorization.DenyCode.CALL_ALREADY_ACTIVE,
            (CallAuthorization.authorizeInitiate("alice", CallType.AUDIO, directConv, emptyMap(), activeCall, nowMs = now)
                as CallAuthorization.AuthResult.Denied).code
        )

        // Group call excludes blocked & suspended member while allowing remaining eligible members
        val grpConv = CallAuthorization.ConversationSnapshot(
            id = "c_grp", memberUids = setOf("alice", "bob", "carol", "dave"), groupChat = true
        )
        val grpPlan = CallAuthorization.authorizeInitiate(
            authenticatedCallerUid = "alice",
            requestedCallType = CallType.VIDEO,
            conversation = grpConv,
            userSafetyByUid = mapOf(
                "alice" to CallAuthorization.UserSafetySnapshot("alice", blockedUids = setOf("dave")),
                "carol" to CallAuthorization.UserSafetySnapshot("carol", suspended = true)
            ),
            nowMs = now
        )
        assertTrue(grpPlan is CallAuthorization.AuthResult.Allowed)
        val plan = (grpPlan as CallAuthorization.AuthResult.Allowed).value
        assertEquals(listOf("alice", "bob"), plan.authoritativeMemberUids)
        assertEquals(listOf("bob"), plan.invitedUids)
        assertEquals(listOf("carol", "dave"), plan.excludedBlockedOrSuspendedUids)

        // Group size cap enforced (>16 denied)
        val hugeConv = CallAuthorization.ConversationSnapshot(
            id = "c_huge", memberUids = (1..17).map { "u$it" }.toSet(), groupChat = true
        )
        assertEquals(
            CallAuthorization.DenyCode.CALL_SIZE_EXCEEDED,
            (CallAuthorization.authorizeInitiate("u1", CallType.AUDIO, hugeConv, emptyMap(), nowMs = now)
                as CallAuthorization.AuthResult.Denied).code
        )

        // Role derivation ignores client payloads and relies strictly on server initiatorId/memberUids
        val callDoc = VybesCall(
            id = "c1", initiatorId = "alice", mode = CallMode.GROUP.wire,
            memberUids = listOf("alice", "bob"), state = CallState.ACTIVE.wire
        )
        assertEquals(CallParticipantRole.HOST, CallAuthorization.deriveRole(callDoc, "alice"))
        assertEquals(CallParticipantRole.PARTICIPANT, CallAuthorization.deriveRole(callDoc, "bob"))
        assertNull(CallAuthorization.deriveRole(callDoc, "mallory"))
        assertTrue(CallAuthorization.isTerminalImmutable(CallState.ENDED, CallState.ACTIVE))
        assertFalse(CallAuthorization.isTerminalImmutable(CallState.ENDED, CallState.ENDED))
    }
}

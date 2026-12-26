package com.example

import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.telecom.DisconnectCause
import androidx.test.core.app.ApplicationProvider
import com.example.call.AndroidCallNotificationManager
import com.example.call.AuthoritativeCallSnapshot
import com.example.call.CallActionOutcome
import com.example.call.CallAuthoritativeReader
import com.example.call.CallFcmEventType
import com.example.call.CallFcmParseResult
import com.example.call.CallFcmPayload
import com.example.call.CallFcmPayloadParser
import com.example.call.CallForegroundTypePolicy
import com.example.call.CallMediaGrant
import com.example.call.CallNotificationSink
import com.example.call.CallServiceController
import com.example.call.CallSignalingActions
import com.example.call.JoinCallResult
import com.example.call.RespondToCallResult
import com.example.call.TelecomCallRequest
import com.example.call.TelecomCallbacks
import com.example.call.VybesCallFunctionsClient
import com.example.call.VybesCallMusicCoordinator
import com.example.call.VybesIncomingCallCoordinator
import com.example.call.VybesTelecomGateway
import com.example.data.model.CallEndReason
import com.example.data.model.CallMode
import com.example.data.model.CallParticipantRole
import com.example.data.model.CallParticipantStatus
import com.example.data.model.CallState
import com.example.data.model.CallType
import com.example.data.model.VybesCall
import com.example.data.model.VybesCallParticipant
import com.example.util.VybesNotificationChannels
import com.example.util.VybesNotificationPreferencePolicy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase33IncomingCallTest {

    private val nowMs = 1_766_690_000_000L

    private fun validInviteData(
        callId: String = "call_abc_123",
        callType: String = "VIDEO",
        mode: String = "DIRECT",
        expiresAtMs: Long = nowMs + 40_000L
    ): Map<String, String> = mapOf(
        "type" to "CALL_INVITE",
        "callId" to callId,
        "conversationId" to "conv_xyz_1",
        "callType" to callType,
        "mode" to mode,
        "state" to "RINGING",
        "callerId" to "alice_uid",
        "callerName" to "Alice",
        "callerAvatarUrl" to "https://example.com/a.jpg",
        "expiresAtMs" to expiresAtMs.toString()
    )

    private fun validCancelData(
        callId: String = "call_abc_123",
        state: String = "CANCELLED",
        endReason: String = "CALLER_CANCELLED"
    ): Map<String, String> = mapOf(
        "type" to "CALL_CANCEL",
        "callId" to callId,
        "conversationId" to "conv_xyz_1",
        "callType" to "VIDEO",
        "mode" to "DIRECT",
        "state" to state,
        "callerId" to "alice_uid",
        "callerName" to "Alice",
        "callerAvatarUrl" to "",
        "endReason" to endReason
    )

    private class FakeReader(
        var uid: String? = "bob_uid",
        var snapshot: AuthoritativeCallSnapshot? = null
    ) : CallAuthoritativeReader {
        var fetchCount = 0
        override fun currentUid(): String? = uid
        override suspend fun fetch(callId: String, uid: String): AuthoritativeCallSnapshot? {
            fetchCount++
            return snapshot
        }
    }

    private class FakeSignaling : CallSignalingActions {
        val calls = mutableListOf<String>()
        var acceptResult: Result<RespondToCallResult> = Result.success(
            RespondToCallResult(true, false, "call_abc_123", CallState.CONNECTING, CallParticipantStatus.JOINED)
        )
        var declineResult: Result<RespondToCallResult> = Result.success(
            RespondToCallResult(true, false, "call_abc_123", CallState.DECLINED, CallParticipantStatus.DECLINED)
        )
        var joinResult: Result<JoinCallResult> = Result.success(
            JoinCallResult(
                ok = true,
                callId = "call_abc_123",
                state = CallState.ACTIVE,
                role = CallParticipantRole.PARTICIPANT,
                media = CallMediaGrant(
                    provider = "LIVEKIT",
                    url = "wss://livekit.example.invalid",
                    token = "SUPER_SECRET_TEST_JWT",
                    roomName = "vybes_room_1",
                    identity = "bob_uid",
                    expiresAtEpochSec = 1_766_690_900L
                )
            )
        )

        override suspend fun respondToCall(callId: String, action: String): Result<RespondToCallResult> {
            calls.add("respondToCall:$action:$callId")
            return if (action == "ACCEPT") acceptResult else declineResult
        }

        override suspend fun joinCall(callId: String): Result<JoinCallResult> {
            calls.add("joinCall:$callId")
            return joinResult
        }
    }

    private class FakeNotifications(var allowPost: Boolean = true) : CallNotificationSink {
        val shownIncoming = mutableListOf<String>()
        val shownOngoing = mutableListOf<String>()
        val shownMissed = mutableListOf<String>()
        val cancelled = mutableListOf<String>()

        override fun showIncomingCall(payload: CallFcmPayload): Boolean {
            if (!allowPost) return false
            shownIncoming.add(payload.callId)
            return true
        }

        override fun showOngoingCall(
            callId: String,
            callerName: String,
            callType: CallType,
            conversationId: String,
            mode: CallMode
        ): android.app.Notification? {
            shownOngoing.add(callId)
            return null
        }

        override fun showMissedCall(callId: String, callerName: String, callType: CallType): Boolean {
            if (!allowPost) return false
            shownMissed.add(callId)
            return true
        }

        override fun cancelIncomingCall(callId: String) {
            cancelled.add(callId)
        }

        override fun canPostNotifications(): Boolean = allowPost
        override fun canUseFullScreenIntent(): Boolean = false
    }

    private class FakeTelecom : VybesTelecomGateway {
        val active = mutableSetOf<String>()
        val disconnected = mutableListOf<Pair<String, Int>>()
        var addCalls = 0
        var lastCallbacks: TelecomCallbacks? = null

        override suspend fun registerAppIfNeeded(): Boolean = true
        override fun hasActiveCall(callId: String): Boolean = callId in active
        override suspend fun addCall(request: TelecomCallRequest, callbacks: TelecomCallbacks): Boolean {
            if (request.callId in active) return false
            active.add(request.callId)
            addCalls++
            lastCallbacks = callbacks
            return true
        }

        override suspend fun markActive(callId: String): Boolean = callId in active
        override suspend fun disconnect(callId: String, disconnectCauseCode: Int): Boolean {
            val removed = active.remove(callId)
            if (removed) disconnected.add(callId to disconnectCauseCode)
            return removed
        }
    }

    private class FakeServiceController : CallServiceController {
        val events = mutableListOf<String>()
        override fun startIncoming(payload: CallFcmPayload) { events.add("startIncoming:${payload.callId}") }
        override fun startOngoing(
            callId: String,
            callerName: String,
            callType: CallType,
            conversationId: String,
            mode: CallMode
        ) { events.add("startOngoing:$callId") }
        override fun stopCall(callId: String) { events.add("stop:$callId") }
    }

    private class FakeMusicCoordinator : VybesCallMusicCoordinator {
        val events = mutableListOf<String>()
        override fun onIncomingCallStarted(callId: String) { events.add("ring:$callId") }
        override fun onCallActivated(callId: String) { events.add("active:$callId") }
        override fun onCallEnded(callId: String) { events.add("ended:$callId") }
    }

    private fun makeAuthSnap(
        callId: String = "call_abc_123",
        memberUids: List<String> = listOf("alice_uid", "bob_uid"),
        invitedUids: List<String> = listOf("bob_uid"),
        state: CallState = CallState.RINGING,
        participantStatus: CallParticipantStatus = CallParticipantStatus.RINGING,
        expiresAtMs: Long = nowMs + 40_000L,
        notifyCallsEnabled: Boolean = true
    ): AuthoritativeCallSnapshot = AuthoritativeCallSnapshot(
        currentUid = "bob_uid",
        call = VybesCall(
            id = callId,
            conversationId = "conv_xyz_1",
            callType = CallType.VIDEO.wire,
            mode = CallMode.DIRECT.wire,
            initiatorId = "alice_uid",
            initiatorName = "Alice",
            memberUids = memberUids,
            invitedUids = invitedUids,
            state = state.wire,
            ringExpiresAtMs = expiresAtMs
        ),
        participant = VybesCallParticipant(
            id = "bob_uid",
            callId = callId,
            userId = "bob_uid",
            role = CallParticipantRole.PARTICIPANT.wire,
            status = participantStatus.wire
        ),
        notifyCallsEnabled = notifyCallsEnabled
    )

    @Test
    fun parseValidAndRejectMalformedForbiddenExpiredPayloads() {
        val valid = CallFcmPayloadParser.parse(validInviteData(), nowMs)
        assertTrue(valid is CallFcmParseResult.Valid)
        val p = (valid as CallFcmParseResult.Valid).payload
        assertEquals(CallFcmEventType.CALL_INVITE, p.eventType)
        assertEquals(CallType.VIDEO, p.callType)
        assertFalse(p.toSafeLogString().contains("Alice"))

        // Malformed ID
        assertTrue(CallFcmPayloadParser.parse(validInviteData(callId = "../bad"), nowMs) is CallFcmParseResult.Ignored)
        // Invalid call type
        assertTrue(CallFcmPayloadParser.parse(validInviteData(callType = "HOLOGRAM"), nowMs) is CallFcmParseResult.Ignored)
        // Forbidden token key rejected
        val withToken = validInviteData().toMutableMap().apply { put("token", "leaked_jwt") }
        assertEquals("FORBIDDEN_KEY_PRESENT", (CallFcmPayloadParser.parse(withToken, nowMs) as CallFcmParseResult.Ignored).reason)
        // Missing expiry on invite rejected
        val noExpiry = validInviteData().toMutableMap().apply { remove("expiresAtMs") }
        assertEquals("MISSING_INVITE_EXPIRY", (CallFcmPayloadParser.parse(noExpiry, nowMs) as CallFcmParseResult.Ignored).reason)
        // Expired invite rejected
        assertEquals(
            "EXPIRED_INVITE",
            (CallFcmPayloadParser.parse(validInviteData(expiresAtMs = nowMs - 1), nowMs) as CallFcmParseResult.Ignored).reason
        )
        // Deterministic non-colliding notification IDs
        val id1 = CallFcmPayloadParser.stableNotificationId("call_abc_123")
        val id2 = CallFcmPayloadParser.stableNotificationId("call_abc_123")
        val idOther = CallFcmPayloadParser.stableNotificationId("call_def_456")
        assertEquals(id1, id2)
        assertNotEquals(id1, idOther)
        assertTrue(id1 >= 40_000)
        assertNotEquals(id1, CallFcmPayloadParser.missedNotificationId("call_abc_123"))
    }

    @Test
    fun duplicateInviteAndCancelAreIdempotentAndDelayedInviteIsIgnored() = runTest {
        val reader = FakeReader(snapshot = makeAuthSnap())
        val sig = FakeSignaling()
        val notif = FakeNotifications()
        val telecom = FakeTelecom()
        val fgs = FakeServiceController()
        val music = FakeMusicCoordinator()
        val coord = VybesIncomingCallCoordinator(reader, sig, notif, telecom, fgs, music, clockMs = { nowMs })

        assertEquals(CallActionOutcome.SHOWN, coord.handleRawFcmData(validInviteData()))
        assertEquals(CallActionOutcome.IGNORED_DUPLICATE, coord.handleRawFcmData(validInviteData()))
        assertEquals(1, notif.shownIncoming.size)
        assertEquals(1, telecom.addCalls)

        // Timeout cancel posts missed call once, disconnects Telecom, stops FGS, notifies music seam
        val missedCancel = validCancelData(state = "MISSED", endReason = "RING_TIMEOUT")
        assertEquals(CallActionOutcome.CANCELLED, coord.handleRawFcmData(missedCancel))
        assertEquals(CallActionOutcome.IGNORED_DUPLICATE, coord.handleRawFcmData(missedCancel))
        assertEquals(1, notif.shownMissed.size)
        assertEquals(DisconnectCause.MISSED, telecom.disconnected.single().second)
        assertTrue("stop:call_abc_123" in fgs.events)
        assertTrue("ended:call_abc_123" in music.events)

        // Delayed invite after cancellation is strictly ignored
        assertEquals(CallActionOutcome.IGNORED_DUPLICATE, coord.handleRawFcmData(validInviteData()))
    }

    @Test
    fun cancelWithoutPriorInviteStillCleansUpSafely() = runTest {
        val notif = FakeNotifications()
        val telecom = FakeTelecom()
        val fgs = FakeServiceController()
        val coord = VybesIncomingCallCoordinator(
            FakeReader(), FakeSignaling(), notif, telecom, fgs, clockMs = { nowMs }
        )

        assertEquals(CallActionOutcome.CANCELLED, coord.handleRawFcmData(validCancelData()))
        assertTrue("call_abc_123" in notif.cancelled)
        assertTrue("stop:call_abc_123" in fgs.events)
    }

    @Test
    fun answerCallsRespondThenJoinAndDeclineNeverUsesEndCall() = runTest {
        val reader = FakeReader(snapshot = makeAuthSnap())
        val sig = FakeSignaling()
        val notif = FakeNotifications()
        val telecom = FakeTelecom()
        val fgs = FakeServiceController()
        val music = FakeMusicCoordinator()
        var receivedGrant: JoinCallResult? = null
        val coord = VybesIncomingCallCoordinator(
            reader, sig, notif, telecom, fgs, music,
            clockMs = { nowMs },
            onMediaGrantReady = { receivedGrant = it }
        )

        assertEquals(CallActionOutcome.SHOWN, coord.handleRawFcmData(validInviteData()))
        assertEquals(CallActionOutcome.ANSWERED, coord.handleAnswer("call_abc_123"))
        assertEquals(listOf("respondToCall:ACCEPT:call_abc_123", "joinCall:call_abc_123"), sig.calls)
        assertTrue(receivedGrant != null)
        assertFalse(receivedGrant!!.media.toString().contains("SUPER_SECRET_TEST_JWT"))
        assertTrue(receivedGrant!!.media.toString().contains("<REDACTED>"))
        assertTrue("active:call_abc_123" in music.events)
        assertTrue("startOngoing:call_abc_123" in fgs.events)

        // Decline on a new call invokes respondToCall(DECLINE) only
        val sig2 = FakeSignaling()
        val coord2 = VybesIncomingCallCoordinator(reader, sig2, notif, telecom, fgs, music, clockMs = { nowMs })
        assertEquals(CallActionOutcome.DECLINED, coord2.handleDecline("call_abc_123"))
        assertEquals(listOf("respondToCall:DECLINE:call_abc_123"), sig2.calls)
    }

    @Test
    fun unauthorizedMutedAndDismissBehaviorAreEnforced() = runTest {
        val notif = FakeNotifications()
        val fgs = FakeServiceController()
        val sig = FakeSignaling()
        // Non-member rejected on invite and answer
        val unauthReader = FakeReader(snapshot = makeAuthSnap(memberUids = listOf("alice_uid", "carol_uid"), invitedUids = listOf("carol_uid")))
        val coordUnauth = VybesIncomingCallCoordinator(unauthReader, sig, notif, FakeTelecom(), fgs, clockMs = { nowMs })
        assertEquals(CallActionOutcome.IGNORED_UNAUTHORIZED, coordUnauth.handleRawFcmData(validInviteData()))
        assertEquals(CallActionOutcome.IGNORED_UNAUTHORIZED, coordUnauth.handleAnswer("call_abc_123"))
        assertTrue(sig.calls.isEmpty())

        // Muted notifyCalls suppresses ring UI
        val mutedReader = FakeReader(snapshot = makeAuthSnap(notifyCallsEnabled = false))
        val coordMuted = VybesIncomingCallCoordinator(mutedReader, sig, notif, FakeTelecom(), fgs, clockMs = { nowMs })
        assertEquals(CallActionOutcome.IGNORED_MUTED, coordMuted.handleRawFcmData(validInviteData()))

        // Dismiss clears notification without declining backend
        assertEquals(CallActionOutcome.DISMISSED, coordMuted.handleDismiss("call_abc_123"))
        assertTrue(sig.calls.isEmpty())
    }

    @Test
    fun permissionDenialAndForegroundServiceTypePolicy() = runTest {
        // When POST_NOTIFICATIONS denied, invite doesn't post notification or start FGS
        val notifDenied = FakeNotifications(allowPost = false)
        val fgs = FakeServiceController()
        val coord = VybesIncomingCallCoordinator(
            FakeReader(snapshot = makeAuthSnap()), FakeSignaling(), notifDenied, FakeTelecom(), fgs, clockMs = { nowMs }
        )
        assertEquals(CallActionOutcome.IGNORED_MUTED, coord.handleRawFcmData(validInviteData()))
        assertTrue(notifDenied.shownIncoming.isEmpty())
        assertTrue(fgs.events.isEmpty())

        // Android 14+ foreground service type masks honor exact runtime permissions
        val incomingMask = CallForegroundTypePolicy.resolveTypes(
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            isVideo = true,
            hasRecordAudio = false,
            hasCamera = false,
            hasManageOwnCalls = true,
            isOngoingMediaActive = false
        )
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL, incomingMask)

        val videoOngoingMask = CallForegroundTypePolicy.resolveTypes(
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            isVideo = true,
            hasRecordAudio = true,
            hasCamera = true,
            hasManageOwnCalls = true,
            isOngoingMediaActive = true
        )
        assertTrue((videoOngoingMask and ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL) != 0)
        assertTrue((videoOngoingMask and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) != 0)
        assertTrue((videoOngoingMask and ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA) != 0)

        val noCamMask = CallForegroundTypePolicy.resolveTypes(
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            isVideo = true,
            hasRecordAudio = true,
            hasCamera = false,
            hasManageOwnCalls = true,
            isOngoingMediaActive = true
        )
        assertTrue((noCamMask and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) != 0)
        assertEquals(0, noCamMask and ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
    }

    @Test
    fun channelsAndExistingNotificationPreferencePolicyRegression() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        VybesNotificationChannels.ensureCreated(context)
        val nm = context.getSystemService(NotificationManager::class.java)
        val ids = nm.notificationChannels.map { it.id }.toSet()

        // Existing channels preserved
        assertTrue(VybesNotificationChannels.CHANNEL_SOCIAL in ids)
        assertTrue(VybesNotificationChannels.CHANNEL_SECURITY in ids)
        assertTrue(VybesNotificationChannels.CHANNEL_ANNOUNCEMENTS in ids)
        // New Phase 3.3 call channels created
        assertTrue(VybesNotificationChannels.CHANNEL_CALLS_INCOMING_AUDIO in ids)
        assertTrue(VybesNotificationChannels.CHANNEL_CALLS_INCOMING_VIDEO in ids)
        assertTrue(VybesNotificationChannels.CHANNEL_CALLS_ONGOING in ids)
        assertTrue(VybesNotificationChannels.CHANNEL_CALLS_MISSED in ids)

        // Existing preference policy preserved + call type mapped
        assertTrue(VybesNotificationPreferencePolicy.isCritical("SECURITY"))
        assertTrue(VybesNotificationPreferencePolicy.isCritical("TEAM_INVITE"))
        assertTrue(VybesNotificationPreferencePolicy.isCritical("ANNOUNCEMENT"))
        assertEquals("notifyLikes", VybesNotificationPreferencePolicy.prefKeyForType("LIKE"))
        assertEquals("notifyCalls", VybesNotificationPreferencePolicy.prefKeyForType("CALL_INVITE"))

        // Build CallStyle notification cleanly under Robolectric API 36
        val payload = (CallFcmPayloadParser.parse(validInviteData(), nowMs) as CallFcmParseResult.Valid).payload
        val mgr = AndroidCallNotificationManager(context)
        val notif = mgr.buildIncomingNotification(payload)
        assertEquals(android.app.Notification.CATEGORY_CALL, notif.category)
        assertEquals("respondToCall", VybesCallFunctionsClient.FN_RESPOND_TO_CALL)
        assertEquals("joinCall", VybesCallFunctionsClient.FN_JOIN_CALL)
    }
}

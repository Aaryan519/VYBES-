package com.example

import android.app.Notification
import android.telecom.DisconnectCause
import com.example.call.AuthoritativeCallSnapshot
import com.example.call.CallAudioController
import com.example.call.CallAudioRoute
import com.example.call.CallAudioRoutePolicy
import com.example.call.CallAudioRoutingState
import com.example.call.CallAuthoritativeReader
import com.example.call.CallConnectivityObserver
import com.example.call.CallEnginePermissions
import com.example.call.CallFcmPayload
import com.example.call.CallMediaEvent
import com.example.call.CallMediaGrant
import com.example.call.CallMediaTransport
import com.example.call.CallNetworkQuality
import com.example.call.CallNotificationSink
import com.example.call.CallServiceController
import com.example.call.CallSignalingActions
import com.example.call.CallTokenRefreshPolicy
import com.example.call.CameraFacing
import com.example.call.DualMusicCallCoordinator
import com.example.call.JoinCallResult
import com.example.call.LeaveOrEndCallResult
import com.example.call.MediaConnectionState
import com.example.call.MusicPlaybackBridge
import com.example.call.RemoteCallParticipant
import com.example.call.RespondToCallResult
import com.example.call.TelecomCallRequest
import com.example.call.TelecomCallbacks
import com.example.call.VybesCallEngine
import com.example.call.VybesCallFunctionsClient
import com.example.call.VybesTelecomGateway
import com.example.data.firebase.VybesBackendError
import com.example.data.model.CallMode
import com.example.data.model.CallParticipantRole
import com.example.data.model.CallParticipantStatus
import com.example.data.model.CallState
import com.example.data.model.CallType
import com.example.data.model.VybesCall
import com.example.data.model.VybesCallParticipant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase34CallEngineTest {

    private var nowEpochSec = 1_766_695_000L
    private val nowMs: () -> Long = { nowEpochSec * 1000L }

    private fun grant(token: String = "TEST_ONLY_JWT_SECRET_VALUE", ttlSec: Long = 900L) = CallMediaGrant(
        provider = "LIVEKIT",
        url = "wss://test-only.example.invalid",
        token = token,
        roomName = "vybes_room_test",
        identity = "bob",
        expiresAtEpochSec = nowEpochSec + ttlSec
    )

    private fun authSnap(
        callId: String = "call_34_1",
        type: CallType = CallType.VIDEO,
        state: CallState = CallState.CONNECTING,
        members: List<String> = listOf("alice", "bob"),
        status: CallParticipantStatus = CallParticipantStatus.JOINED,
        expiresAtMs: Long = (nowEpochSec + 45L) * 1000L
    ) = AuthoritativeCallSnapshot(
        currentUid = "bob",
        call = VybesCall(
            id = callId,
            conversationId = "conv_34_1",
            callType = type.wire,
            mode = CallMode.DIRECT.wire,
            initiatorId = "alice",
            initiatorName = "Alice",
            memberUids = members,
            invitedUids = members.filter { it != "alice" },
            state = state.wire,
            ringExpiresAtMs = expiresAtMs
        ),
        participant = VybesCallParticipant(
            id = "bob",
            callId = callId,
            userId = "bob",
            role = CallParticipantRole.PARTICIPANT.wire,
            status = status.wire
        ),
        notifyCallsEnabled = true
    )

    private class FakeReader(var snap: AuthoritativeCallSnapshot?) : CallAuthoritativeReader {
        override fun currentUid(): String? = "bob"
        override suspend fun fetch(callId: String, uid: String): AuthoritativeCallSnapshot? = snap
    }

    private class FakeSignaling(
        var joinRes: Result<JoinCallResult>,
        var refreshRes: Result<JoinCallResult> = joinRes
    ) : CallSignalingActions {
        val log = mutableListOf<String>()
        override suspend fun respondToCall(callId: String, action: String): Result<RespondToCallResult> =
            Result.success(RespondToCallResult(true, false, callId, CallState.CONNECTING, CallParticipantStatus.JOINED))

        override suspend fun joinCall(callId: String): Result<JoinCallResult> {
            log.add("join:$callId")
            return joinRes
        }

        override suspend fun refreshCallToken(callId: String): Result<JoinCallResult> {
            log.add("refresh:$callId")
            return refreshRes
        }

        override suspend fun leaveCall(callId: String): Result<LeaveOrEndCallResult> {
            log.add("leave:$callId")
            return Result.success(LeaveOrEndCallResult(true, false, callId, CallState.ENDED, "COMPLETED"))
        }

        override suspend fun endCall(callId: String): Result<LeaveOrEndCallResult> {
            log.add("end:$callId")
            return Result.success(LeaveOrEndCallResult(true, false, callId, CallState.ENDED, "HOST_ENDED"))
        }
    }

    /** Test-only media transport stub; never used in production builds. */
    private class FakeMediaTransport : CallMediaTransport {
        val _events = MutableSharedFlow<CallMediaEvent>(extraBufferCapacity = 32)
        override val events: Flow<CallMediaEvent> = _events.asSharedFlow()
        var connectCalls = 0
        var disconnectCalls = 0
        var failConnect = false
        var failCamera = false
        var micEnabled = false
        var camEnabled = false
        var facing = CameraFacing.FRONT

        override suspend fun connect(url: String, token: String, enableMic: Boolean, enableCamera: Boolean): Result<Unit> {
            connectCalls++
            if (failConnect) return Result.failure(IllegalStateException("Simulated connect outage"))
            micEnabled = enableMic
            camEnabled = enableCamera
            return Result.success(Unit)
        }

        override suspend fun disconnect() {
            disconnectCalls++
            micEnabled = false
            camEnabled = false
        }

        override suspend fun setMicrophoneEnabled(enabled: Boolean): Result<Unit> {
            micEnabled = enabled
            return Result.success(Unit)
        }

        override suspend fun setCameraEnabled(enabled: Boolean): Result<Unit> {
            if (enabled && failCamera) return Result.failure(IllegalStateException("Camera hardware busy"))
            camEnabled = enabled
            return Result.success(Unit)
        }

        override suspend fun switchCamera(facing: CameraFacing): Result<Unit> {
            this.facing = facing
            return Result.success(Unit)
        }

        override fun release() = Unit
    }

    private class FakeAudio : CallAudioController {
        val _state = MutableStateFlow(CallAudioRoutingState())
        override val routingState: StateFlow<CallAudioRoutingState> = _state.asStateFlow()
        var acquireCount = 0
        var releaseCount = 0
        var micMuted = false
        override fun acquireCallAudio(preferSpeaker: Boolean): Boolean {
            acquireCount++
            _state.value = _state.value.copy(
                hasAudioFocus = true,
                activeRoute = if (preferSpeaker) CallAudioRoute.SPEAKER else CallAudioRoute.EARPIECE,
                speakerphoneOn = preferSpeaker
            )
            return true
        }
        override fun releaseCallAudio() {
            releaseCount++
            _state.value = _state.value.copy(hasAudioFocus = false, speakerphoneOn = false)
        }
        override fun selectRoute(route: CallAudioRoute): Boolean {
            _state.value = _state.value.copy(activeRoute = route, speakerphoneOn = route == CallAudioRoute.SPEAKER)
            return true
        }
        override fun setSpeakerphone(enabled: Boolean): Boolean = selectRoute(if (enabled) CallAudioRoute.SPEAKER else CallAudioRoute.EARPIECE)
        override fun setMicrophoneMuted(muted: Boolean) { micMuted = muted }
    }

    private class FakeTelecom : VybesTelecomGateway {
        val active = mutableSetOf<String>()
        var addCount = 0
        var markActiveCount = 0
        var disconnectCount = 0
        override suspend fun registerAppIfNeeded(): Boolean = true
        override fun hasActiveCall(callId: String): Boolean = callId in active
        override suspend fun addCall(request: TelecomCallRequest, callbacks: TelecomCallbacks): Boolean {
            if (!active.add(request.callId)) return false
            addCount++
            return true
        }
        override suspend fun markActive(callId: String): Boolean {
            markActiveCount++
            return callId in active
        }
        override suspend fun disconnect(callId: String, disconnectCauseCode: Int): Boolean {
            val removed = active.remove(callId)
            if (removed) disconnectCount++
            return removed
        }
    }

    private class FakeFgs : CallServiceController {
        val events = mutableListOf<String>()
        override fun startIncoming(payload: CallFcmPayload) { events.add("in:${payload.callId}") }
        override fun startOngoing(
            callId: String,
            callerName: String,
            callType: CallType,
            conversationId: String,
            mode: CallMode
        ) { events.add("on:$callId") }
        override fun stopCall(callId: String) { events.add("stop:$callId") }
    }

    private class FakeNotif : CallNotificationSink {
        val cancelled = mutableListOf<String>()
        override fun showIncomingCall(payload: CallFcmPayload): Boolean = true
        override fun showOngoingCall(
            callId: String,
            callerName: String,
            callType: CallType,
            conversationId: String,
            mode: CallMode
        ): Notification? = null
        override fun showMissedCall(callId: String, callerName: String, callType: CallType): Boolean = true
        override fun cancelIncomingCall(callId: String) { cancelled.add(callId) }
        override fun canPostNotifications(): Boolean = true
        override fun canUseFullScreenIntent(): Boolean = false
    }

    private class FakeConnectivity : CallConnectivityObserver {
        var onAvail: (() -> Unit)? = null
        var onLost: (() -> Unit)? = null
        override fun start(onNetworkAvailable: () -> Unit, onNetworkLost: () -> Unit) {
            onAvail = onNetworkAvailable
            onLost = onNetworkLost
        }
        override fun stop() { onAvail = null; onLost = null }
    }

    private class FakeMusicBridge(var playing: Boolean) : MusicPlaybackBridge {
        var pauseCalls = 0
        var resumeCalls = 0
        override fun isPlaying(): Boolean = playing
        override fun pauseForCall() { pauseCalls++; playing = false }
        override fun resumeAfterCall() { resumeCalls++; playing = true }
    }

    @Test
    fun joinConnectControlsReconnectAndLeaveLifecycle() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val joinOk = Result.success(JoinCallResult(true, "call_34_1", CallState.ACTIVE, CallParticipantRole.PARTICIPANT, grant()))
        val sig = FakeSignaling(joinOk)
        val media = FakeMediaTransport()
        val audio = FakeAudio()
        val telecom = FakeTelecom()
        val fgs = FakeFgs()
        val notif = FakeNotif()
        val net = FakeConnectivity()
        val social = FakeMusicBridge(playing = true)
        val yt = FakeMusicBridge(playing = false)
        val music = DualMusicCallCoordinator(social, yt)

        val engine = VybesCallEngine(
            authoritativeReader = FakeReader(authSnap()),
            signaling = sig,
            mediaTransport = media,
            audioController = audio,
            musicCoordinator = music,
            telecom = telecom,
            serviceController = fgs,
            notifications = notif,
            connectivityObserver = net,
            clockEpochSec = { nowEpochSec },
            clockMs = nowMs,
            dispatcher = dispatcher
        )

        val joined = engine.joinCall("call_34_1", CallEnginePermissions(hasRecordAudio = true, hasCamera = true))
        testScheduler.runCurrent()
        assertTrue(joined.isSuccess)
        assertEquals(MediaConnectionState.CONNECTED, engine.state.value.connectionState)
        assertEquals(1, telecom.addCount)
        assertEquals(1, audio.acquireCount)
        assertEquals(1, social.pauseCalls)
        assertEquals(0, yt.pauseCalls)

        // Controls
        assertTrue(engine.setMicrophoneMuted(true).isSuccess)
        assertTrue(engine.state.value.isMicrophoneMuted)
        assertFalse(media.micEnabled)
        assertTrue(audio.micMuted)

        assertTrue(engine.switchCamera().isSuccess)
        assertEquals(CameraFacing.BACK, engine.state.value.cameraFacing)

        // Remote participants update propagates without LiveKit types leaking
        media._events.tryEmit(
            CallMediaEvent.ParticipantsUpdated(
                listOf(RemoteCallParticipant("alice", "Alice", isSpeaking = true, isVideoEnabled = true))
            )
        )
        testScheduler.runCurrent()
        assertEquals(1, engine.state.value.remoteParticipants.size)

        // Reconnect must NOT register a duplicate Telecom call
        assertTrue(engine.reconnect().isSuccess)
        assertEquals(1, telecom.addCount)
        assertEquals(2, media.connectCalls)

        // Clean leave restores music, stops FGS, disconnects Telecom, releases audio
        engine.leaveActiveCall("call_34_1", endForAll = false)
        assertEquals(MediaConnectionState.DISCONNECTED, engine.state.value.connectionState)
        assertEquals(1, telecom.disconnectCount)
        assertEquals(1, audio.releaseCount)
        assertEquals(1, social.resumeCalls)
        assertEquals(0, yt.resumeCalls)
        assertTrue("stop:call_34_1" in fgs.events)
        assertTrue("leave:call_34_1" in sig.log)
        engine.release()
    }

    @Test
    fun unauthorizedTerminalAndConnectionFailureCleanUpSafely() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val joinOk = Result.success(JoinCallResult(true, "call_34_1", CallState.ACTIVE, CallParticipantRole.PARTICIPANT, grant()))
        val sig = FakeSignaling(joinOk)
        val media = FakeMediaTransport()
        val audio = FakeAudio()
        val telecom = FakeTelecom()
        val fgs = FakeFgs()

        // 1. Non-member denied before hitting joinCall or media
        val unauthEngine = VybesCallEngine(
            FakeReader(authSnap(members = listOf("alice", "carol"))),
            sig, media, audio, DualMusicCallCoordinator(FakeMusicBridge(false), FakeMusicBridge(false)),
            telecom, fgs, FakeNotif(), clockEpochSec = { nowEpochSec }, clockMs = nowMs, dispatcher = dispatcher
        )
        assertTrue(unauthEngine.joinCall("call_34_1", CallEnginePermissions(true, true)).isFailure)
        assertEquals(0, sig.log.size)
        assertEquals(0, media.connectCalls)

        // 2. Terminal call rejected
        val termEngine = VybesCallEngine(
            FakeReader(authSnap(state = CallState.ENDED)),
            sig, media, audio, DualMusicCallCoordinator(FakeMusicBridge(false), FakeMusicBridge(false)),
            telecom, fgs, FakeNotif(), clockEpochSec = { nowEpochSec }, clockMs = nowMs, dispatcher = dispatcher
        )
        assertTrue(termEngine.joinCall("call_34_1", CallEnginePermissions(true, true)).isFailure)
        assertEquals(0, sig.log.size)

        // 3. Media connection failure cleans up FGS, Telecom, audio, and resumes music
        val social = FakeMusicBridge(playing = true)
        media.failConnect = true
        val failEngine = VybesCallEngine(
            FakeReader(authSnap()),
            sig, media, audio, DualMusicCallCoordinator(social, FakeMusicBridge(false)),
            telecom, fgs, FakeNotif(), clockEpochSec = { nowEpochSec }, clockMs = nowMs, dispatcher = dispatcher
        )
        assertTrue(failEngine.joinCall("call_34_1", CallEnginePermissions(true, true)).isFailure)
        assertEquals(MediaConnectionState.FAILED, failEngine.state.value.connectionState)
        assertEquals(1, social.resumeCalls)
        assertTrue("stop:call_34_1" in fgs.events)
        unauthEngine.release(); termEngine.release(); failEngine.release()
    }

    @Test
    fun tokenRefreshRevocationCameraFallbackAndPoorQualityDowngrade() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val joinOk = Result.success(JoinCallResult(true, "call_34_1", CallState.ACTIVE, CallParticipantRole.PARTICIPANT, grant(ttlSec = 900L)))
        val revokedRefresh = Result.failure<JoinCallResult>(VybesBackendError.PermissionDenied("Participant kicked."))
        val sig = FakeSignaling(joinOk, refreshRes = revokedRefresh)
        val media = FakeMediaTransport()
        val telecom = FakeTelecom()
        val fgs = FakeFgs()
        val music = DualMusicCallCoordinator(FakeMusicBridge(true), FakeMusicBridge(false))

        val engine = VybesCallEngine(
            FakeReader(authSnap()),
            sig, media, FakeAudio(), music, telecom, fgs, FakeNotif(),
            clockEpochSec = { nowEpochSec }, clockMs = nowMs, dispatcher = dispatcher
        )

        // Camera permission denied -> does not enable camera on join
        assertTrue(engine.joinCall("call_34_1", CallEnginePermissions(hasRecordAudio = true, hasCamera = false)).isSuccess)
        testScheduler.runCurrent()
        assertFalse(engine.state.value.isCameraEnabled)
        assertTrue(engine.setCameraEnabled(true).isFailure)

        // Grant camera, simulate camera hardware failure -> graceful audio-only downgrade
        engine.updatePermissions(CallEnginePermissions(hasRecordAudio = true, hasCamera = true))
        media.failCamera = true
        assertTrue(engine.setCameraEnabled(true).isFailure)
        assertTrue(engine.state.value.videoDowngradedToAudio)
        media.failCamera = false
        assertTrue(engine.setCameraEnabled(true).isSuccess)
        assertTrue(engine.state.value.isCameraEnabled)

        // 3 consecutive POOR quality reports auto-downgrade video to audio
        repeat(3) { media._events.tryEmit(CallMediaEvent.LocalQualityChanged(CallNetworkQuality.POOR)) }
        testScheduler.runCurrent()
        assertFalse(engine.state.value.isCameraEnabled)
        assertTrue(engine.state.value.videoDowngradedToAudio)

        // Revoked refresh token disconnects call immediately and cleans up Telecom/FGS
        val refreshRes = engine.refreshTokenNow("call_34_1")
        assertTrue(refreshRes.isFailure)
        assertEquals(MediaConnectionState.DISCONNECTED, engine.state.value.connectionState)
        assertEquals("AUTH_REVOKED", engine.state.value.terminalReason)
        assertEquals(0, telecom.active.size)
        assertTrue("stop:call_34_1" in fgs.events)
        assertFalse(refreshRes.exceptionOrNull()?.message.orEmpty().contains("TEST_ONLY_JWT"))
        advanceUntilIdle()
        engine.release()
    }

    @Test
    fun audioRoutingBluetoothPermissionDenialAndTokenPolicies() {
        // Without BLUETOOTH_CONNECT, BT is never selected even when device present
        val routes = setOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER, CallAudioRoute.BLUETOOTH)
        assertEquals(
            CallAudioRoute.SPEAKER,
            CallAudioRoutePolicy.resolvePreferredRoute(routes, preferSpeaker = true, bluetoothPermissionGranted = false)
        )
        assertFalse(CallAudioRoutePolicy.canSelectRoute(CallAudioRoute.BLUETOOTH, routes, bluetoothPermissionGranted = false))
        assertEquals(
            CallAudioRoute.BLUETOOTH,
            CallAudioRoutePolicy.resolvePreferredRoute(routes, preferSpeaker = true, bluetoothPermissionGranted = true)
        )
        // Wired headset preferred over speaker when BT unavailable
        assertEquals(
            CallAudioRoute.WIRED_HEADSET,
            CallAudioRoutePolicy.resolvePreferredRoute(setOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER, CallAudioRoute.WIRED_HEADSET), true, false)
        )

        // Token refresh & exponential reconnect backoff policies
        assertEquals(780_000L, CallTokenRefreshPolicy.computeRefreshDelayMs(nowEpochSec + 900L, nowEpochSec))
        assertTrue(CallTokenRefreshPolicy.isExpiringSoon(nowEpochSec + 60L, nowEpochSec))
        assertFalse(CallTokenRefreshPolicy.isExpiringSoon(nowEpochSec + 600L, nowEpochSec))
        assertEquals(1_000L, CallTokenRefreshPolicy.reconnectBackoffMs(1))
        assertEquals(2_000L, CallTokenRefreshPolicy.reconnectBackoffMs(2))
        assertEquals(4_000L, CallTokenRefreshPolicy.reconnectBackoffMs(3))
        assertEquals(16_000L, CallTokenRefreshPolicy.reconnectBackoffMs(5))

        // Token redaction and new Phase 3.4 callable constants/parsers
        assertFalse(grant().toString().contains("TEST_ONLY_JWT_SECRET_VALUE"))
        assertEquals("refreshCallToken", VybesCallFunctionsClient.FN_REFRESH_CALL_TOKEN)
        assertEquals("leaveCall", VybesCallFunctionsClient.FN_LEAVE_CALL)
        assertEquals("endCall", VybesCallFunctionsClient.FN_END_CALL)
        val parsed = VybesCallFunctionsClient.parseLeaveOrEnd(
            mapOf("ok" to true, "idempotent" to false, "callId" to "c1", "state" to "ENDED", "endReason" to "COMPLETED", "durationSec" to 42)
        )
        assertEquals(CallState.ENDED, parsed.state)
        assertEquals(42L, parsed.durationSec)
    }

    @Test
    fun dualMusicCoordinatorPreservesManualPauseAndBlocksDuplicateCommands() {
        val social = FakeMusicBridge(playing = true)
        val yt = FakeMusicBridge(playing = false)
        val coordinator = DualMusicCallCoordinator(social, yt)

        coordinator.onIncomingCallStarted("call_1")
        coordinator.onIncomingCallStarted("call_1") // duplicate ignored
        coordinator.onCallActivated("call_1")
        assertTrue(coordinator.isPlaybackBlockedByCall())
        assertEquals(1, social.pauseCalls)
        assertEquals(0, yt.pauseCalls)

        // User manually paused social player during call -> must NOT auto-resume after call
        coordinator.notifyUserManualPauseSocial()
        coordinator.onCallEnded("call_1")
        assertFalse(coordinator.isPlaybackBlockedByCall())
        assertEquals(0, social.resumeCalls)
        assertEquals(0, yt.resumeCalls)

        // Normal call without manual pause -> resumes only YouTube player that was playing
        yt.playing = true
        social.playing = false
        coordinator.onCallActivated("call_2")
        assertEquals(1, yt.pauseCalls)
        coordinator.onCallEnded("call_2")
        assertEquals(1, yt.resumeCalls)
        assertEquals(0, social.resumeCalls)
    }
}

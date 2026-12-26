package com.example

import android.app.Notification
import android.os.Build
import android.telecom.DisconnectCause
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.call.AuthoritativeCallSnapshot
import com.example.call.CallActivity
import com.example.call.CallAudioController
import com.example.call.CallAudioRoute
import com.example.call.CallAudioRoutingState
import com.example.call.CallAuthoritativeReader
import com.example.call.CallDocumentObserver
import com.example.call.CallDurationFormatter
import com.example.call.CallEnginePermissions
import com.example.call.CallEngineState
import com.example.call.CallFcmPayload
import com.example.call.CallGroupGridPolicy
import com.example.call.CallHistoryDataSource
import com.example.call.CallHistoryDirection
import com.example.call.CallHistoryFilter
import com.example.call.CallHistoryFormatter
import com.example.call.CallInitiationGuard
import com.example.call.CallMediaEvent
import com.example.call.CallMediaGrant
import com.example.call.CallMediaTransport
import com.example.call.CallNetworkQuality
import com.example.call.CallNotificationActions
import com.example.call.CallNotificationSink
import com.example.call.CallPipPolicy
import com.example.call.CallScreenMode
import com.example.call.CallServiceController
import com.example.call.CallSessionUiMeta
import com.example.call.CallSignalingActions
import com.example.call.CallUiState
import com.example.call.CameraFacing
import com.example.call.InitiateCallResult
import com.example.call.JoinCallResult
import com.example.call.LeaveOrEndCallResult
import com.example.call.MediaConnectionState
import com.example.call.NoOpCallMusicCoordinator
import com.example.call.RemoteCallParticipant
import com.example.call.RespondToCallResult
import com.example.call.TelecomCallRequest
import com.example.call.TelecomCallbacks
import com.example.call.VybesCallEngine
import com.example.call.VybesCallFunctionsClient
import com.example.call.VybesCallSessionController
import com.example.call.VybesIncomingCallCoordinator
import com.example.call.VybesTelecomGateway
import com.example.data.firebase.CallableInvoker
import com.example.data.firebase.CallerAuthSnapshot
import com.example.data.model.CallEndReason
import com.example.data.model.CallMode
import com.example.data.model.CallParticipantRole
import com.example.data.model.CallParticipantStatus
import com.example.data.model.CallState
import com.example.data.model.CallType
import com.example.data.model.Conversation
import com.example.data.model.PagedResult
import com.example.data.model.PublicProfile
import com.example.data.model.VybesCall
import com.example.data.model.VybesCallEvent
import com.example.data.model.VybesCallParticipant
import com.example.ui.call.ActiveAudioCallScreen
import com.example.ui.call.ActiveVideoCallScreen
import com.example.ui.call.CallHistoryScreen
import com.example.ui.call.GroupCallScreen
import com.example.ui.call.IncomingCallScreen
import com.example.ui.call.OutgoingCallScreen
import com.example.ui.theme.VybesTheme
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class Phase35CallingUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var nowEpochSec = 1_766_700_000L
    private val nowMs: () -> Long = { nowEpochSec * 1000L }

    // --- Fakes ---

    private fun testGrant(callId: String = "call_35_1") = CallMediaGrant(
        provider = "LIVEKIT",
        url = "wss://test-only.example.invalid",
        token = "TEST_ONLY_REDACTED_TOKEN",
        roomName = "vybes_room_$callId",
        identity = "bob",
        expiresAtEpochSec = nowEpochSec + 900L
    )

    private fun testSnapshot(
        callId: String = "call_35_1",
        initiatorId: String = "alice",
        currentUid: String = "bob",
        type: CallType = CallType.VIDEO,
        mode: CallMode = CallMode.DIRECT,
        state: CallState = CallState.RINGING,
        members: List<String> = listOf("alice", "bob"),
        status: CallParticipantStatus = CallParticipantStatus.RINGING
    ) = AuthoritativeCallSnapshot(
        currentUid = currentUid,
        call = VybesCall(
            id = callId,
            conversationId = "conv_35_1",
            callType = type.wire,
            mode = mode.wire,
            initiatorId = initiatorId,
            initiatorName = "Alice",
            memberUids = members,
            invitedUids = members.filter { it != initiatorId },
            state = state.wire,
            ringExpiresAtMs = (nowEpochSec + 45L) * 1000L
        ),
        participant = VybesCallParticipant(
            id = currentUid,
            callId = callId,
            userId = currentUid,
            role = if (initiatorId == currentUid) CallParticipantRole.HOST.wire else CallParticipantRole.PARTICIPANT.wire,
            status = status.wire
        ),
        notifyCallsEnabled = true
    )

    private class FakeReader(var snap: AuthoritativeCallSnapshot?, var uid: String? = "bob") : CallAuthoritativeReader {
        override fun currentUid(): String? = uid
        override suspend fun fetch(callId: String, uid: String): AuthoritativeCallSnapshot? = snap
    }

    private class FakeSignaling(
        private val nowEpochSecProvider: () -> Long
    ) : CallSignalingActions {
        val log = mutableListOf<String>()
        var respondGate: CompletableDeferred<Unit>? = null
        var initResult: Result<InitiateCallResult>? = null

        override suspend fun initiateCall(conversationId: String, callType: CallType): Result<InitiateCallResult> {
            log.add("initiate:$conversationId:${callType.wire}")
            return initResult ?: Result.success(
                InitiateCallResult(
                    ok = true,
                    callId = "call_out_1",
                    conversationId = conversationId,
                    callType = callType,
                    mode = CallMode.DIRECT,
                    state = CallState.RINGING,
                    ringExpiresAtMs = (nowEpochSecProvider() + 45L) * 1000L,
                    invitedUids = listOf("alice")
                )
            )
        }

        override suspend fun respondToCall(callId: String, action: String): Result<RespondToCallResult> {
            log.add("respond:$callId:$action")
            respondGate?.await()
            val status = if (action == "ACCEPT") CallParticipantStatus.JOINED else CallParticipantStatus.DECLINED
            val nextState = if (action == "ACCEPT") CallState.CONNECTING else CallState.DECLINED
            return Result.success(RespondToCallResult(true, false, callId, nextState, status))
        }

        override suspend fun joinCall(callId: String): Result<JoinCallResult> {
            log.add("join:$callId")
            return Result.success(
                JoinCallResult(
                    ok = true,
                    callId = callId,
                    state = CallState.CONNECTING,
                    role = CallParticipantRole.PARTICIPANT,
                    media = CallMediaGrant(
                        provider = "LIVEKIT",
                        url = "wss://test-only.example.invalid",
                        token = "TEST_ONLY_JWT",
                        roomName = "vybes_room_$callId",
                        identity = "bob",
                        expiresAtEpochSec = nowEpochSecProvider() + 900L
                    )
                )
            )
        }

        override suspend fun refreshCallToken(callId: String): Result<JoinCallResult> = joinCall(callId)

        override suspend fun leaveCall(callId: String): Result<LeaveOrEndCallResult> {
            log.add("leave:$callId")
            return Result.success(LeaveOrEndCallResult(true, false, callId, CallState.ENDED, "COMPLETED"))
        }

        override suspend fun endCall(callId: String): Result<LeaveOrEndCallResult> {
            log.add("end:$callId")
            return Result.success(LeaveOrEndCallResult(true, false, callId, CallState.ENDED, "HOST_ENDED"))
        }
    }

    private class FakeTransport : CallMediaTransport {
        val _events = MutableSharedFlow<CallMediaEvent>(extraBufferCapacity = 32)
        override val events: Flow<CallMediaEvent> = _events.asSharedFlow()
        var lastEnableCam: Boolean? = null
        var disconnectCalls = 0

        override suspend fun connect(url: String, token: String, enableMic: Boolean, enableCamera: Boolean): Result<Unit> {
            lastEnableCam = enableCamera
            _events.tryEmit(CallMediaEvent.Connected)
            return Result.success(Unit)
        }
        override suspend fun disconnect() { disconnectCalls++ }
        override suspend fun setMicrophoneEnabled(enabled: Boolean): Result<Unit> = Result.success(Unit)
        override suspend fun setCameraEnabled(enabled: Boolean): Result<Unit> {
            lastEnableCam = enabled
            return Result.success(Unit)
        }
        override suspend fun switchCamera(facing: CameraFacing): Result<Unit> = Result.success(Unit)
        override fun release() = Unit
    }

    private class FakeAudio : CallAudioController {
        private val _state = MutableStateFlow(CallAudioRoutingState())
        override val routingState: StateFlow<CallAudioRoutingState> = _state.asStateFlow()
        override fun acquireCallAudio(preferSpeaker: Boolean): Boolean {
            _state.value = _state.value.copy(hasAudioFocus = true, speakerphoneOn = preferSpeaker, activeRoute = if (preferSpeaker) CallAudioRoute.SPEAKER else CallAudioRoute.EARPIECE)
            return true
        }
        override fun releaseCallAudio() {
            _state.value = _state.value.copy(hasAudioFocus = false, speakerphoneOn = false)
        }
        override fun selectRoute(route: CallAudioRoute): Boolean {
            _state.value = _state.value.copy(activeRoute = route, speakerphoneOn = route == CallAudioRoute.SPEAKER)
            return true
        }
        override fun setSpeakerphone(enabled: Boolean): Boolean =
            selectRoute(if (enabled) CallAudioRoute.SPEAKER else CallAudioRoute.EARPIECE)
        override fun setMicrophoneMuted(muted: Boolean) = Unit
    }

    private class FakeTelecom : VybesTelecomGateway {
        private val active = mutableSetOf<String>()
        override suspend fun registerAppIfNeeded(): Boolean = true
        override fun hasActiveCall(callId: String): Boolean = callId in active
        override suspend fun addCall(request: TelecomCallRequest, callbacks: TelecomCallbacks): Boolean = active.add(request.callId)
        override suspend fun markActive(callId: String): Boolean = callId in active
        override suspend fun disconnect(callId: String, disconnectCauseCode: Int): Boolean = active.remove(callId)
    }

    private class FakeService : CallServiceController {
        override fun startIncoming(payload: CallFcmPayload) = Unit
        override fun startOngoing(
            callId: String,
            callerName: String,
            callType: CallType,
            conversationId: String,
            mode: CallMode
        ) = Unit
        override fun stopCall(callId: String) = Unit
    }

    private class FakeNotifications : CallNotificationSink {
        override fun showIncomingCall(payload: CallFcmPayload): Boolean = true
        override fun showOngoingCall(
            callId: String,
            callerName: String,
            callType: CallType,
            conversationId: String,
            mode: CallMode
        ): Notification? = null
        override fun showMissedCall(callId: String, callerName: String, callType: CallType): Boolean = true
        override fun cancelIncomingCall(callId: String) = Unit
        override fun canPostNotifications(): Boolean = true
        override fun canUseFullScreenIntent(): Boolean = false
    }

    private class FakeDocObserver : CallDocumentObserver {
        var onCall: ((VybesCall) -> Unit)? = null
        var onParticipants: ((List<VybesCallParticipant>) -> Unit)? = null
        var stopped = false

        override fun observe(
            callId: String,
            onCallUpdated: (VybesCall) -> Unit,
            onParticipantsUpdated: (List<VybesCallParticipant>) -> Unit,
            onError: (Throwable) -> Unit
        ) {
            stopped = false
            onCall = onCallUpdated
            onParticipants = onParticipantsUpdated
        }

        override fun stop() {
            stopped = true
            onCall = null
            onParticipants = null
        }
    }

    private class FakeHistoryDataSource(
        private val uid: String?,
        private val pages: List<Result<PagedResult<VybesCallEvent>>>
    ) : CallHistoryDataSource {
        var callCount = 0
        override fun currentUid(): String? = uid
        override suspend fun fetchPage(pageSize: Int, cursor: DocumentSnapshot?): Result<PagedResult<VybesCallEvent>> {
            val idx = callCount.coerceAtMost((pages.size - 1).coerceAtLeast(0))
            callCount++
            return pages.getOrElse(idx) { Result.success(PagedResult(emptyList(), null, false)) }
        }
    }

    // --- 1. Incoming Call UI ---

    @Test
    fun incomingVideoCallScreen_showsGroupBadgeAndAcceptCameraOff() {
        var accepted = false
        var acceptedCamOff = false
        var declined = false

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            VybesTheme {
                IncomingCallScreen(
                    uiState = CallUiState(
                        screenMode = CallScreenMode.INCOMING,
                        meta = CallSessionUiMeta(
                            callId = "c_in",
                            callType = CallType.VIDEO,
                            mode = CallMode.GROUP,
                            isIncoming = true,
                            peerName = "Studio Crew",
                            peerUsername = "studio",
                            groupMemberCount = 5
                        )
                    ),
                    onAccept = { camOff ->
                        if (camOff) acceptedCamOff = true else accepted = true
                    },
                    onDecline = { declined = true }
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Studio Crew").assertIsDisplayed()
        composeRule.onNodeWithTag("incoming_group_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("incoming_accept_camera_off_btn").assertIsDisplayed().performClick()
        assertTrue(acceptedCamOff)
        composeRule.onNodeWithTag("incoming_accept_btn").performClick()
        assertTrue(accepted)
        composeRule.onNodeWithTag("incoming_decline_btn").performClick()
        assertTrue(declined)
    }

    @Test
    fun incomingAudioCallScreen_hidesCameraOffAndDisablesDuringActionInFlight() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            VybesTheme {
                IncomingCallScreen(
                    uiState = CallUiState(
                        screenMode = CallScreenMode.INCOMING,
                        meta = CallSessionUiMeta(
                            callId = "c_audio",
                            callType = CallType.AUDIO,
                            mode = CallMode.DIRECT,
                            isIncoming = true,
                            peerName = "Maya",
                            peerUsername = "maya",
                            actionInFlight = true
                        )
                    ),
                    onAccept = {},
                    onDecline = {}
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithTag("incoming_accept_camera_off_btn").assertDoesNotExist()
        composeRule.onNodeWithTag("incoming_accept_btn").assertIsNotEnabled()
        composeRule.onNodeWithTag("incoming_decline_btn").assertIsNotEnabled()
    }

    // --- 2. Outgoing Call UI ---

    @Test
    fun outgoingCallScreen_neverShowsConnectedAndHandlesCancel() {
        var cancelled = false
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            VybesTheme {
                OutgoingCallScreen(
                    uiState = CallUiState(
                        screenMode = CallScreenMode.OUTGOING,
                        meta = CallSessionUiMeta(
                            callId = "c_out",
                            callType = CallType.VIDEO,
                            mode = CallMode.DIRECT,
                            isIncoming = false,
                            peerName = "Jordan",
                            serverState = CallState.RINGING,
                            statusBanner = "Ringing…",
                            ringExpiresAtMs = System.currentTimeMillis() + 30_000L
                        )
                    ),
                    onCancel = { cancelled = true },
                    onToggleMute = {},
                    onToggleSpeaker = {}
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Ringing…").assertIsDisplayed()
        composeRule.onNodeWithText("Connected").assertDoesNotExist()
        composeRule.onNodeWithTag("outgoing_cancel_btn").performClick()
        assertTrue(cancelled)
    }

    // --- 3. Active Audio Call Controls ---

    @Test
    fun activeAudioCallScreen_triggersMuteSpeakerRouteAndEnd() {
        var muted = false
        var speaker = false
        var ended = false

        composeRule.setContent {
            VybesTheme {
                ActiveAudioCallScreen(
                    uiState = CallUiState(
                        screenMode = CallScreenMode.ACTIVE_AUDIO,
                        meta = CallSessionUiMeta(
                            callId = "c_act_a",
                            peerName = "Noah",
                            connectedAtMs = System.currentTimeMillis() - 65_000L
                        ),
                        engine = CallEngineState(
                            connectionState = MediaConnectionState.CONNECTED,
                            localQuality = CallNetworkQuality.EXCELLENT
                        )
                    ),
                    onToggleMute = { muted = true },
                    onToggleSpeaker = { speaker = true },
                    onSelectAudioRoute = { true },
                    onRequestMicPermission = {},
                    onRequestBluetoothPermission = {},
                    onEndCall = { ended = true }
                )
            }
        }

        composeRule.onNodeWithTag("audio_mute_btn").performClick()
        composeRule.onNodeWithTag("audio_speaker_btn").performClick()
        composeRule.onNodeWithTag("audio_route_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Audio Output").assertIsDisplayed()
        composeRule.onNodeWithText("Close").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("audio_end_btn").performClick()
        assertTrue(muted && speaker && ended)
    }

    // --- 4. Active Video Call Controls ---

    @Test
    fun activeVideoCallScreen_showsMissingCameraPermissionAndPipButton() {
        var camToggled = false
        var pipClicked = false
        var requestedCamera = false

        composeRule.setContent {
            VybesTheme {
                ActiveVideoCallScreen(
                    uiState = CallUiState(
                        screenMode = CallScreenMode.ACTIVE_VIDEO,
                        meta = CallSessionUiMeta(callId = "c_vid", callType = CallType.VIDEO, peerName = "Lena"),
                        engine = CallEngineState(
                            callType = CallType.VIDEO,
                            connectionState = MediaConnectionState.CONNECTED,
                            isCameraEnabled = false
                        ),
                        pipSupported = true,
                        hasCameraPermission = false
                    ),
                    videoSurfaceController = null,
                    onToggleMute = {},
                    onToggleCamera = { camToggled = true },
                    onSwitchCamera = {},
                    onSelectAudioRoute = { true },
                    onEnterPip = { pipClicked = true },
                    onRetryVideo = {},
                    onRequestCameraPermission = { requestedCamera = true },
                    onRequestMicPermission = {},
                    onRequestBluetoothPermission = {},
                    onEndCall = {}
                )
            }
        }

        composeRule.onNodeWithTag("video_camera_permission_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("video_downgraded_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("video_pip_btn").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("video_camera_toggle_btn").performClick()
        composeRule.onNodeWithTag("video_flip_camera_btn").assertIsNotEnabled()
        assertTrue(pipClicked && requestedCamera)
        assertFalse(camToggled)
    }

    @Test
    fun activeVideoCallScreen_showsDowngradedBannerWhenCameraPermissionGranted() {
        var flipped = false
        var retried = false
        var camToggled = false

        composeRule.setContent {
            VybesTheme {
                ActiveVideoCallScreen(
                    uiState = CallUiState(
                        screenMode = CallScreenMode.ACTIVE_VIDEO,
                        meta = CallSessionUiMeta(callId = "c_vid2", callType = CallType.VIDEO, peerName = "Lena"),
                        engine = CallEngineState(
                            callType = CallType.VIDEO,
                            connectionState = MediaConnectionState.CONNECTED,
                            isCameraEnabled = true,
                            videoDowngradedToAudio = true
                        ),
                        pipSupported = true,
                        hasCameraPermission = true
                    ),
                    videoSurfaceController = null,
                    onToggleMute = {},
                    onToggleCamera = { camToggled = true },
                    onSwitchCamera = { flipped = true },
                    onSelectAudioRoute = { true },
                    onEnterPip = {},
                    onRetryVideo = { retried = true },
                    onRequestCameraPermission = {},
                    onRequestMicPermission = {},
                    onRequestBluetoothPermission = {},
                    onEndCall = {}
                )
            }
        }

        composeRule.onNodeWithTag("video_downgraded_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("video_camera_permission_banner").assertDoesNotExist()
        composeRule.onNodeWithText("Try video").performClick()
        composeRule.onNodeWithTag("video_camera_toggle_btn").performClick()
        composeRule.onNodeWithTag("video_flip_camera_btn").performClick()
        assertTrue(retried && camToggled && flipped)
    }

    // --- 5 & 6. Group Call Grid & Host Permissions ---

    @Test
    fun groupCallScreen_hostSeesEndForAll_nonHostSeesLeaveOnly_andShowsParticipantBadges() {
        var endedForAll = false
        var leftOnly = false
        val participants = listOf(
            RemoteCallParticipant("u2", "Elena", isSpeaking = true, isMicMuted = false, quality = CallNetworkQuality.GOOD),
            RemoteCallParticipant("u3", "Omar", isSpeaking = false, isMicMuted = true, quality = CallNetworkQuality.POOR)
        )

        composeRule.setContent {
            VybesTheme {
                GroupCallScreen(
                    uiState = CallUiState(
                        screenMode = CallScreenMode.ACTIVE_GROUP,
                        meta = CallSessionUiMeta(
                            callId = "c_grp",
                            callType = CallType.VIDEO,
                            mode = CallMode.GROUP,
                            peerName = "Band Practice",
                            isHost = true
                        ),
                        engine = CallEngineState(
                            mode = CallMode.GROUP,
                            callType = CallType.VIDEO,
                            connectionState = MediaConnectionState.CONNECTED,
                            remoteParticipants = participants
                        )
                    ),
                    videoSurfaceController = null,
                    onToggleMute = {},
                    onToggleCamera = {},
                    onSwitchCamera = {},
                    onSelectAudioRoute = { true },
                    onEnterPip = {},
                    onRequestBluetoothPermission = {},
                    onLeaveCall = { leftOnly = true },
                    onEndForAll = { endedForAll = true }
                )
            }
        }

        composeRule.onNodeWithText("Elena").assertIsDisplayed()
        composeRule.onNodeWithText("Omar").assertIsDisplayed()
        composeRule.onNodeWithTag("group_end_all_btn").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("group_leave_btn").performClick()
        assertTrue(endedForAll && leftOnly)
        assertEquals(16, CallGroupGridPolicy.MAX_PARTICIPANTS)
        assertTrue(CallGroupGridPolicy.canShowEndForEveryone(CallMode.GROUP, isHost = true))
        assertFalse(CallGroupGridPolicy.canShowEndForEveryone(CallMode.GROUP, isHost = false))
    }

    @Test
    fun groupCallScreen_nonHostDoesNotSeeEndForAllButton() {
        composeRule.setContent {
            VybesTheme {
                GroupCallScreen(
                    uiState = CallUiState(
                        screenMode = CallScreenMode.ACTIVE_GROUP,
                        meta = CallSessionUiMeta(
                            callId = "c_grp_member",
                            callType = CallType.AUDIO,
                            mode = CallMode.GROUP,
                            peerName = "Podcast Club",
                            isHost = false
                        ),
                        engine = CallEngineState(
                            mode = CallMode.GROUP,
                            connectionState = MediaConnectionState.CONNECTED
                        )
                    ),
                    videoSurfaceController = null,
                    onToggleMute = {},
                    onToggleCamera = {},
                    onSwitchCamera = {},
                    onSelectAudioRoute = { true },
                    onEnterPip = {},
                    onRequestBluetoothPermission = {},
                    onLeaveCall = {},
                    onEndForAll = {}
                )
            }
        }

        composeRule.onNodeWithTag("group_leave_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("group_end_all_btn").assertDoesNotExist()
    }

    // --- 7. Call History Pagination, Filters, Empty & Error States ---

    @Test
    fun callHistoryScreen_paginatesAndFiltersAllMissedAndVideo() {
        val page1 = PagedResult(
            items = listOf(
                VybesCallEvent(
                    id = "e1", callId = "e1", ownerId = "bob", conversationId = "conv1",
                    peerName = "Alice", callType = CallType.VIDEO.wire, outgoing = false,
                    finalState = CallState.MISSED.wire, endReason = CallEndReason.RING_TIMEOUT.wire,
                    eventAtMs = 1_766_700_000_000L
                )
            ),
            lastCursor = null,
            hasMore = true
        )
        val page2 = PagedResult(
            items = listOf(
                VybesCallEvent(
                    id = "e2", callId = "e2", ownerId = "bob", conversationId = "conv2",
                    peerName = "Sam", callType = CallType.AUDIO.wire, outgoing = true,
                    finalState = CallState.ENDED.wire, durationSec = 125L,
                    eventAtMs = 1_766_699_000_000L
                )
            ),
            lastCursor = null,
            hasMore = false
        )
        val source = FakeHistoryDataSource("bob", listOf(Result.success(page1), Result.success(page2)))

        composeRule.setContent {
            VybesTheme {
                CallHistoryScreen(dataSource = source, onCallBack = { _, _, _, _, _ -> }, onDismiss = {})
            }
        }

        composeRule.onNodeWithText("Alice").assertIsDisplayed()
        composeRule.onNodeWithTag("call_history_load_more_btn").performClick()
        composeRule.onNodeWithText("Sam").assertIsDisplayed()

        composeRule.onNodeWithTag("call_history_filter_missed").performClick()
        composeRule.onNodeWithText("Alice").assertIsDisplayed()
        composeRule.onNodeWithText("Sam").assertDoesNotExist()

        composeRule.onNodeWithTag("call_history_filter_all").performClick()
        composeRule.onNodeWithText("Sam").assertIsDisplayed()

        assertEquals(CallHistoryDirection.MISSED, CallHistoryFormatter.classify(page1.items.first()))
        assertEquals(CallHistoryDirection.OUTGOING, CallHistoryFormatter.classify(page2.items.first()))
        assertEquals(1, CallHistoryFormatter.filterEvents(page1.items + page2.items, CallHistoryFilter.VIDEO).size)
    }

    @Test
    fun callHistoryScreen_showsEmptyAndPrivacySafeErrorStates() {
        val errorSource = FakeHistoryDataSource("bob", listOf(Result.failure(SecurityException("PERMISSION_DENIED"))))
        composeRule.setContent {
            VybesTheme {
                CallHistoryScreen(dataSource = errorSource, onCallBack = { _, _, _, _, _ -> }, onDismiss = {})
            }
        }
        composeRule.onNodeWithTag("call_history_error_state").assertIsDisplayed()
        assertTrue(CallHistoryFormatter.safeErrorMessage(SecurityException("PERMISSION_DENIED")).contains("private"))
    }

    // --- 8. DM Call Initiation Uses Phase 3.2 Callable Strictly ---

    @Test
    fun initiateCall_sendsOnlyConversationIdAndCallType_noClientRoles() = runTest {
        var capturedFn = ""
        var capturedPayload: Map<String, Any?> = emptyMap()
        val client = VybesCallFunctionsClient(
            regionProvider = { "us-central1" },
            authProvider = { CallerAuthSnapshot("alice", true) },
            invoker = object : CallableInvoker {
                override suspend fun call(
                    functionName: String,
                    region: String,
                    payload: Map<String, Any?>,
                    timeoutMs: Long
                ): Any? {
                    capturedFn = functionName
                    capturedPayload = payload
                    return mapOf(
                        "ok" to true,
                        "callId" to "call_server_1",
                        "conversationId" to "conv_dm_1",
                        "callType" to "VIDEO",
                        "mode" to "DIRECT",
                        "state" to "RINGING",
                        "ringExpiresAtMs" to (nowEpochSec + 45L) * 1000L
                    )
                }
            }
        )

        val res = client.initiateCall("conv_dm_1", CallType.VIDEO)
        assertTrue(res.isSuccess)
        assertEquals("initiateCall", capturedFn)
        assertEquals(setOf("conversationId", "callType"), capturedPayload.keys)
        assertEquals("conv_dm_1", capturedPayload["conversationId"])
        assertEquals("VIDEO", capturedPayload["callType"])
    }

    // --- 9. Privacy Restrictions ---

    @Test
    fun callInitiationGuard_blocksRequestsBlocksSuspendedNonMembersAndOverLimitGroups() {
        val pending = Conversation(id = "c1", memberUids = listOf("me", "peer"), isRequest = true, requestStatus = "PENDING")
        val declined = Conversation(id = "c2", memberUids = listOf("me", "peer"), requestStatus = "DECLINED")
        val nonMember = Conversation(id = "c3", memberUids = listOf("a", "b"), requestStatus = "ACCEPTED")
        val normal = Conversation(id = "c4", memberUids = listOf("me", "peer"), requestStatus = "ACCEPTED")
        val overGroup = Conversation(id = "c5", memberUids = (1..17).map { "u$it" }, groupChat = true, requestStatus = "ACCEPTED")

        assertFalse(CallInitiationGuard.validateConversationCall("me", false, emptySet(), pending).allowed)
        assertFalse(CallInitiationGuard.validateConversationCall("me", false, emptySet(), declined).allowed)
        assertFalse(CallInitiationGuard.validateConversationCall("me", false, emptySet(), nonMember).allowed)
        assertFalse(CallInitiationGuard.validateConversationCall("me", true, emptySet(), normal).allowed)
        assertFalse(CallInitiationGuard.validateConversationCall("me", false, setOf("peer"), normal).allowed)
        assertFalse(CallInitiationGuard.validateConversationCall("me", false, emptySet(), normal, peerProfile = PublicProfile(userId = "peer", suspended = true)).allowed)
        assertFalse(CallInitiationGuard.validateConversationCall("me", false, emptySet(), normal, peerPrivateAndNotFollowing = true).allowed)
        assertFalse(CallInitiationGuard.validateConversationCall("me", false, emptySet(), overGroup).allowed)
        assertTrue(CallInitiationGuard.validateConversationCall("me", false, emptySet(), normal).allowed)

        val privTarget = PublicProfile(userId = "priv", username = "secret", privateAccount = true)
        assertFalse(CallInitiationGuard.validateProfileCall("me", false, emptySet(), privTarget, isFollowing = false).allowed)
        assertTrue(CallInitiationGuard.validateProfileCall("me", false, emptySet(), privTarget, isFollowing = true).allowed)
    }

    // --- 10. PiP Lifecycle Policy ---

    @Test
    fun pipPolicy_enforcesSdkFeatureVideoOnlyActiveStateAndAspectRatioBounds() {
        assertFalse(CallPipPolicy.isPipAvailable(Build.VERSION_CODES.N_MR1, true))
        assertFalse(CallPipPolicy.isPipAvailable(Build.VERSION_CODES.O, false))
        assertTrue(CallPipPolicy.isPipAvailable(Build.VERSION_CODES.O, true))

        assertTrue(CallPipPolicy.canEnterPipNow(Build.VERSION_CODES.S, true, CallScreenMode.ACTIVE_VIDEO, CallType.VIDEO, MediaConnectionState.CONNECTED))
        assertFalse(CallPipPolicy.canEnterPipNow(Build.VERSION_CODES.S, true, CallScreenMode.ACTIVE_AUDIO, CallType.AUDIO, MediaConnectionState.CONNECTED))
        assertFalse(CallPipPolicy.canEnterPipNow(Build.VERSION_CODES.S, true, CallScreenMode.INCOMING, CallType.VIDEO, MediaConnectionState.IDLE))
        assertFalse(CallPipPolicy.canEnterPipNow(Build.VERSION_CODES.S, true, CallScreenMode.ACTIVE_GROUP, CallType.AUDIO, MediaConnectionState.CONNECTED))
        assertTrue(CallPipPolicy.canEnterPipNow(Build.VERSION_CODES.S, true, CallScreenMode.ACTIVE_GROUP, CallType.VIDEO, MediaConnectionState.CONNECTED))

        val extremeTall = CallPipPolicy.safeVideoAspectRatio(1, 10)
        assertTrue(extremeTall.toFloat() >= 0.45f)
        val extremeWide = CallPipPolicy.safeVideoAspectRatio(10, 1)
        assertTrue(extremeWide.toFloat() <= 2.25f)
    }

    // --- 11, 12, 13. Remote Termination, Duplicate Taps, Outgoing Media Rule & Activity Intents ---

    @Test
    fun sessionController_deduplicatesAccept_handlesRemoteTermination_andAcceptsCameraOff() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val reader = FakeReader(testSnapshot(state = CallState.RINGING))
        val signaling = FakeSignaling { nowEpochSec }.apply {
            respondGate = CompletableDeferred()
        }
        val transport = FakeTransport()
        val engine = VybesCallEngine(
            authoritativeReader = reader,
            signaling = signaling,
            mediaTransport = transport,
            audioController = FakeAudio(),
            musicCoordinator = NoOpCallMusicCoordinator,
            telecom = FakeTelecom(),
            serviceController = FakeService(),
            notifications = FakeNotifications(),
            clockEpochSec = { nowEpochSec },
            clockMs = nowMs,
            dispatcher = dispatcher
        )
        lateinit var session: VybesCallSessionController
        val incoming = VybesIncomingCallCoordinator(
            authoritativeReader = reader,
            signaling = signaling,
            notifications = FakeNotifications(),
            telecom = FakeTelecom(),
            serviceController = FakeService(),
            musicCoordinator = NoOpCallMusicCoordinator,
            clockMs = nowMs,
            onMediaGrantReady = { grant ->
                session.onNotificationGrantReady(grant, CallEnginePermissions(hasRecordAudio = true, hasCamera = true))
            }
        )
        val observer = FakeDocObserver()
        session = VybesCallSessionController(
            engine = engine,
            incomingCoordinator = incoming,
            signaling = signaling,
            authoritativeReader = reader,
            docObserver = observer,
            clockMs = nowMs,
            dispatcher = dispatcher
        )

        session.attachIncomingCall("call_35_1", "conv_35_1", CallType.VIDEO, CallMode.DIRECT, "Alice")
        testScheduler.runCurrent()
        assertEquals(CallScreenMode.INCOMING, session.uiState.value.screenMode)

        // Rapid double-tap accept must send exactly ONE respondToCall(ACCEPT).
        session.acceptIncomingCall(CallEnginePermissions(hasRecordAudio = true, hasCamera = true), cameraDisabledInitially = true)
        session.acceptIncomingCall(CallEnginePermissions(hasRecordAudio = true, hasCamera = true), cameraDisabledInitially = true)
        signaling.respondGate?.complete(Unit)
        testScheduler.runCurrent()

        assertEquals(1, signaling.log.count { it == "respond:call_35_1:ACCEPT" })
        assertEquals(false, transport.lastEnableCam)
        assertEquals(CallScreenMode.ACTIVE_VIDEO, session.uiState.value.screenMode)

        // Remote termination moves UI to ENDED and stops Firestore listener.
        observer.onCall?.invoke(
            VybesCall(id = "call_35_1", state = CallState.ENDED.wire, callType = CallType.VIDEO.wire, mode = CallMode.DIRECT.wire)
        )
        testScheduler.runCurrent()

        assertEquals(CallScreenMode.ENDED, session.uiState.value.screenMode)
        assertTrue(observer.stopped)
        assertTrue(transport.disconnectCalls >= 1)
        engine.release()
    }

    @Test
    fun callActivityIntents_containZeroTokensAndDurationFormatsCleanly() {
        val ctx = RuntimeEnvironment.getApplication()
        val inIntent = CallActivity.createIncomingIntent(ctx, "c1", "conv1", CallType.VIDEO, CallMode.DIRECT, "Alice")
        val outIntent = CallActivity.createOutgoingIntent(ctx, "c2", "conv2", CallType.AUDIO, CallMode.GROUP)

        val allKeys = (inIntent.extras?.keySet().orEmpty() + outIntent.extras?.keySet().orEmpty()).map { it.lowercase() }
        assertTrue(allKeys.none { it.contains("token") || it.contains("jwt") || it.contains("secret") })
        assertEquals("c1", inIntent.getStringExtra(CallNotificationActions.EXTRA_CALL_ID))
        assertEquals("c2", outIntent.getStringExtra(CallNotificationActions.EXTRA_CALL_ID))

        assertEquals("00:00", CallDurationFormatter.formatElapsed(0L, 5000L))
        assertEquals("01:05", CallDurationFormatter.formatSeconds(65L))
        assertEquals("1:01:05", CallDurationFormatter.formatSeconds(3665L))

        val outgoingMeta = CallSessionUiMeta(callId = "c_out", isIncoming = false, serverState = CallState.RINGING)
        val idleEngine = CallEngineState(callId = "c_out", connectionState = MediaConnectionState.CONNECTING)
        assertEquals(CallScreenMode.OUTGOING, CallInitiationGuard.resolveScreenMode(outgoingMeta, idleEngine))
        val connectedEngine = idleEngine.copy(connectionState = MediaConnectionState.CONNECTED)
        assertEquals(CallScreenMode.ACTIVE_AUDIO, CallInitiationGuard.resolveScreenMode(outgoingMeta, connectedEngine))
        assertNull(CallUiState().errorMessage)
    }
}

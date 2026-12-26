package com.example

import android.app.PendingIntent
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.call.AndroidCallNotificationManager
import com.example.call.AuthoritativeCallSnapshot
import com.example.call.CallActionOutcome
import com.example.call.CallAuthoritativeReader
import com.example.call.CallFcmEventType
import com.example.call.CallFcmPayload
import com.example.call.CallMediaGrant
import com.example.call.CallNotificationActions
import com.example.call.CallNotificationSink
import com.example.call.CallServiceController
import com.example.call.CallSignalingActions
import com.example.call.JoinCallResult
import com.example.call.RespondToCallResult
import com.example.call.TelecomCallRequest
import com.example.call.TelecomCallbacks
import com.example.call.VybesIncomingCallCoordinator
import com.example.call.VybesTelecomGateway
import com.example.data.model.CallMode
import com.example.data.model.CallParticipantRole
import com.example.data.model.CallParticipantStatus
import com.example.data.model.CallState
import com.example.data.model.CallType
import com.example.data.model.VybesCall
import com.example.data.model.VybesCallParticipant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase36ARemediationTest {

    private fun readIncludes(xmlResId: Int): Map<String, List<Pair<String, String>>> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val parser = context.resources.getXml(xmlResId)
        val result = mutableMapOf<String, MutableList<Pair<String, String>>>()
        var currentSection = "root"
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "full-backup-content", "cloud-backup", "device-transfer" -> {
                            currentSection = parser.name
                        }
                        "include" -> {
                            val domain = parser.getAttributeValue(null, "domain").orEmpty()
                            val path = parser.getAttributeValue(null, "path").orEmpty()
                            result.getOrPut(currentSection) { mutableListOf() }.add(domain to path)
                        }
                    }
                }
            }
            event = parser.next()
        }
        return result
    }

    @Test
    fun backupRules_allowlistOnlyNonSensitiveDataStorePreferences() {
        val expected = listOf(
            "file" to "datastore/vybes_app_preferences.preferences_pb",
            "file" to "datastore/vybes_music_prefs.preferences_pb"
        )

        val legacy = readIncludes(R.xml.backup_rules)
        assertEquals(expected, legacy["full-backup-content"])

        val api31 = readIncludes(R.xml.data_extraction_rules)
        assertEquals(expected, api31["cloud-backup"])
        assertEquals(expected, api31["device-transfer"])

        // Ensure zero wildcards, sharedpref, databases, offline vaults, or auth backups exist.
        (legacy.values + api31.values).flatten().forEach { (domain, path) ->
            assertFalse("Unexpected wildcard backup path: $path", path == "." || path.contains("*"))
            assertFalse("SharedPreferences must not be backed up", domain == "sharedpref")
            assertFalse("Databases must not be backed up", domain == "database")
            assertFalse("Offline music vault must not be backed up", path.contains("offline_music"))
            assertFalse("Downloads must not be backed up", path.contains("vybes_downloads"))
        }
    }

    @Test
    fun showOngoingCall_preservesGroupConversationIdAndModeWithImmutablePendingIntent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = AndroidCallNotificationManager(context)

        val notification = manager.showOngoingCall(
            callId = "call_group_36a",
            callerName = "Studio Crew",
            callType = CallType.VIDEO,
            conversationId = "conv_group_99",
            mode = CallMode.GROUP
        )
        assertNotNull(notification)

        val contentPending = notification!!.contentIntent
        assertNotNull(contentPending)
        val shadowContent = shadowOf(contentPending)
        assertTrue(
            "Content PendingIntent must be FLAG_IMMUTABLE",
            (shadowContent.flags and PendingIntent.FLAG_IMMUTABLE) != 0
        )
        assertEquals(
            "conv_group_99",
            shadowContent.savedIntent.getStringExtra(CallNotificationActions.EXTRA_CONVERSATION_ID)
        )
        assertEquals(
            CallMode.GROUP.wire,
            shadowContent.savedIntent.getStringExtra(CallNotificationActions.EXTRA_CALL_MODE)
        )
        assertEquals(
            "call_group_36a",
            shadowContent.savedIntent.getStringExtra(CallNotificationActions.EXTRA_CALL_ID)
        )
        assertEquals(
            CallType.VIDEO.wire,
            shadowContent.savedIntent.getStringExtra(CallNotificationActions.EXTRA_CALL_TYPE)
        )
    }

    @Test
    fun incomingCoordinator_answerPropagatesRealConversationIdAndGroupMode() = runTest {
        val callId = "call_group_ans_36a"
        val convId = "conv_group_77"
        var capturedNotifConvId: String? = null
        var capturedNotifMode: CallMode? = null
        var capturedFgsConvId: String? = null
        var capturedFgsMode: CallMode? = null

        val call = VybesCall(
            id = callId,
            conversationId = convId,
            callType = CallType.VIDEO.wire,
            mode = CallMode.GROUP.wire,
            initiatorId = "alice_uid",
            initiatorName = "Alice",
            memberUids = listOf("alice_uid", "bob_uid", "carol_uid"),
            invitedUids = listOf("bob_uid", "carol_uid"),
            state = CallState.RINGING.wire,
            ringExpiresAtMs = 1_700_045_000L
        )
        val participant = VybesCallParticipant(
            callId = callId,
            userId = "bob_uid",
            role = CallParticipantRole.PARTICIPANT.wire,
            status = CallParticipantStatus.RINGING.wire
        )

        val coordinator = VybesIncomingCallCoordinator(
            authoritativeReader = object : CallAuthoritativeReader {
                override fun currentUid(): String = "bob_uid"
                override suspend fun fetch(callId: String, uid: String): AuthoritativeCallSnapshot =
                    AuthoritativeCallSnapshot(
                        currentUid = uid,
                        call = call,
                        participant = participant,
                        notifyCallsEnabled = true
                    )
            },
            signaling = object : CallSignalingActions {
                override suspend fun respondToCall(callId: String, action: String): Result<RespondToCallResult> =
                    Result.success(
                        RespondToCallResult(
                            ok = true,
                            idempotent = false,
                            callId = callId,
                            state = CallState.RINGING,
                            participantStatus = CallParticipantStatus.JOINED
                        )
                    )
                override suspend fun joinCall(callId: String): Result<JoinCallResult> = Result.success(
                    JoinCallResult(
                        ok = true,
                        callId = callId,
                        state = CallState.CONNECTING,
                        role = CallParticipantRole.PARTICIPANT,
                        media = CallMediaGrant(
                            provider = "LIVEKIT",
                            url = "wss://example.invalid",
                            token = "ephemeral_test_jwt",
                            roomName = "room_test",
                            identity = "bob_uid",
                            expiresAtEpochSec = 1_700_000_900L
                        )
                    )
                )
            },
            notifications = object : CallNotificationSink {
                override fun showIncomingCall(payload: CallFcmPayload): Boolean = true
                override fun showOngoingCall(
                    callId: String,
                    callerName: String,
                    callType: CallType,
                    conversationId: String,
                    mode: CallMode
                ): android.app.Notification? {
                    capturedNotifConvId = conversationId
                    capturedNotifMode = mode
                    return null
                }
                override fun showMissedCall(callId: String, callerName: String, callType: CallType): Boolean = true
                override fun cancelIncomingCall(callId: String) = Unit
                override fun canPostNotifications(): Boolean = true
                override fun canUseFullScreenIntent(): Boolean = false
            },
            telecom = object : VybesTelecomGateway {
                override suspend fun registerAppIfNeeded(): Boolean = true
                override fun hasActiveCall(callId: String): Boolean = false
                override suspend fun addCall(request: TelecomCallRequest, callbacks: TelecomCallbacks): Boolean = true
                override suspend fun markActive(callId: String): Boolean = true
                override suspend fun disconnect(callId: String, disconnectCauseCode: Int): Boolean = true
            },
            serviceController = object : CallServiceController {
                override fun startIncoming(payload: CallFcmPayload) = Unit
                override fun startOngoing(
                    callId: String,
                    callerName: String,
                    callType: CallType,
                    conversationId: String,
                    mode: CallMode
                ) {
                    capturedFgsConvId = conversationId
                    capturedFgsMode = mode
                }
                override fun stopCall(callId: String) = Unit
            },
            clockMs = { 1_700_000_000L }
        )

        val outcome = coordinator.handleAnswer(callId)
        assertEquals(CallActionOutcome.ANSWERED, outcome)
        assertEquals(convId, capturedNotifConvId)
        assertEquals(CallMode.GROUP, capturedNotifMode)
        assertEquals(convId, capturedFgsConvId)
        assertEquals(CallMode.GROUP, capturedFgsMode)
    }

    @Test
    fun incomingNotification_remainsUnchangedAndImmutableForGroupVideo() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = AndroidCallNotificationManager(context)
        val payload = CallFcmPayload(
            eventType = CallFcmEventType.CALL_INVITE,
            callId = "call_in_group_36a",
            conversationId = "conv_in_group",
            callType = CallType.VIDEO,
            mode = CallMode.GROUP,
            state = CallState.RINGING,
            callerId = "alice_uid",
            callerName = "Alice",
            callerAvatarUrl = "",
            expiresAtMs = 1_700_045_000L,
            endReason = null
        )
        val notification = manager.buildIncomingNotification(payload)
        val shadowContent = shadowOf(notification.contentIntent)
        assertTrue((shadowContent.flags and PendingIntent.FLAG_IMMUTABLE) != 0)
        assertEquals("conv_in_group", shadowContent.savedIntent.getStringExtra(CallNotificationActions.EXTRA_CONVERSATION_ID))
        assertEquals(CallMode.GROUP.wire, shadowContent.savedIntent.getStringExtra(CallNotificationActions.EXTRA_CALL_MODE))
    }
}

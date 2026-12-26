package com.example.call

import android.os.Build
import android.util.Rational
import com.example.data.model.CallMode
import com.example.data.model.CallState
import com.example.data.model.CallType
import com.example.data.model.Conversation
import com.example.data.model.PublicProfile
import com.example.domain.call.CallAuthorization

enum class CallScreenMode {
    HIDDEN,
    INCOMING,
    OUTGOING,
    ACTIVE_AUDIO,
    ACTIVE_VIDEO,
    ACTIVE_GROUP,
    ENDED
}

/**
 * UI-level metadata for the active/ringing call session.
 * Contains strictly display metadata and non-secret IDs (never tokens or secrets).
 */
data class CallSessionUiMeta(
    val callId: String = "",
    val conversationId: String = "",
    val callType: CallType = CallType.AUDIO,
    val mode: CallMode = CallMode.DIRECT,
    val isIncoming: Boolean = false,
    val peerUserId: String = "",
    val peerName: String = "",
    val peerUsername: String = "",
    val peerAvatarUrl: String = "",
    val groupMemberCount: Int = 0,
    val serverState: CallState = CallState.INITIATED,
    val ringExpiresAtMs: Long = 0L,
    val connectedAtMs: Long = 0L,
    val endReason: String = "",
    val isHost: Boolean = false,
    val acceptWithCameraOff: Boolean = false,
    val actionInFlight: Boolean = false,
    val statusBanner: String? = null
)

/**
 * Combined immutable UI state observed by `CallActivity` and Compose call screens.
 */
data class CallUiState(
    val screenMode: CallScreenMode = CallScreenMode.HIDDEN,
    val meta: CallSessionUiMeta = CallSessionUiMeta(),
    val engine: CallEngineState = CallEngineState(),
    val firestoreParticipants: List<com.example.data.model.VybesCallParticipant> = emptyList(),
    val isInPipMode: Boolean = false,
    val pipSupported: Boolean = false,
    val hasRecordAudioPermission: Boolean = false,
    val hasCameraPermission: Boolean = false,
    val hasBluetoothPermission: Boolean = false,
    val errorMessage: String? = null
)

/** Pure helpers for computing call duration strings (`MM:SS` or `H:MM:SS`). */
object CallDurationFormatter {
    fun formatSeconds(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600L
        val mins = (safe % 3600L) / 60L
        val secs = safe % 60L
        return if (hours > 0L) {
            "%d:%02d:%02d".format(hours, mins, secs)
        } else {
            "%02d:%02d".format(mins, secs)
        }
    }

    fun formatElapsed(connectedAtMs: Long, nowMs: Long): String {
        if (connectedAtMs <= 0L || nowMs <= connectedAtMs) return "00:00"
        return formatSeconds((nowMs - connectedAtMs) / 1000L)
    }
}

/**
 * Pure policy resolving when Android Picture-in-Picture is allowed and what aspect ratio to request.
 * Never forces PiP on unsupported Android versions, audio-only calls, or ringing/ended states.
 */
object CallPipPolicy {
    fun isPipAvailable(sdkInt: Int, hasSystemPipFeature: Boolean): Boolean =
        sdkInt >= Build.VERSION_CODES.O && hasSystemPipFeature

    fun canEnterPipNow(
        sdkInt: Int,
        hasSystemPipFeature: Boolean,
        screenMode: CallScreenMode,
        callType: CallType,
        connectionState: MediaConnectionState
    ): Boolean {
        if (!isPipAvailable(sdkInt, hasSystemPipFeature)) return false
        if (connectionState != MediaConnectionState.CONNECTED &&
            connectionState != MediaConnectionState.RECONNECTING
        ) return false
        return when (screenMode) {
            CallScreenMode.ACTIVE_VIDEO -> true
            CallScreenMode.ACTIVE_GROUP -> callType == CallType.VIDEO
            else -> false
        }
    }

    fun safeVideoAspectRatio(width: Int = 9, height: Int = 16): Rational {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val ratio = w.toFloat() / h.toFloat()
        // Android PiP requires ratio strictly within [1/2.39, 2.39/1].
        return when {
            ratio < 0.45f -> Rational(9, 20)
            ratio > 2.2f -> Rational(20, 9)
            else -> Rational(w, h)
        }
    }
}

/** Pure policy computing responsive group-call grid columns and participant limits. */
object CallGroupGridPolicy {
    const val MAX_PARTICIPANTS = CallAuthorization.MAX_GROUP_CALL_PARTICIPANTS

    fun columnCount(participantCount: Int): Int = when {
        participantCount <= 1 -> 1
        participantCount <= 4 -> 2
        participantCount <= 9 -> 3
        else -> 4
    }

    fun canShowEndForEveryone(mode: CallMode, isHost: Boolean): Boolean =
        mode == CallMode.GROUP && isHost
}

/**
 * Pure client-side pre-flight validation mirroring server-side `CallAuthorization`
 * before invoking the authoritative `initiateCall` Cloud Function.
 * Never replaces server enforcement — it only gives instant privacy-safe UX feedback.
 */
object CallInitiationGuard {
    data class Decision(
        val allowed: Boolean,
        val denyMessage: String? = null
    )

    fun validateConversationCall(
        currentUid: String,
        callerSuspended: Boolean,
        callerBlockedUids: Set<String>,
        conversation: Conversation,
        peerProfile: PublicProfile? = null,
        peerPrivateAndNotFollowing: Boolean = false
    ): Decision {
        if (currentUid.isBlank()) {
            return Decision(false, "Sign in to place a call.")
        }
        if (callerSuspended) {
            return Decision(false, "Suspended accounts cannot place calls.")
        }
        if (currentUid !in conversation.memberUids) {
            return Decision(false, "You are not a member of this conversation.")
        }
        if (conversation.requestStatus.equals("DECLINED", ignoreCase = true)) {
            return Decision(false, "Calls are blocked in a declined message request.")
        }
        if (conversation.isRequest || conversation.requestStatus.equals("PENDING", ignoreCase = true)) {
            return Decision(false, "Accept the message request before calling.")
        }
        if (conversation.groupChat) {
            if (conversation.memberUids.size > CallAuthorization.MAX_GROUP_CALL_PARTICIPANTS) {
                return Decision(
                    false,
                    "Group calls support up to ${CallAuthorization.MAX_GROUP_CALL_PARTICIPANTS} participants."
                )
            }
            if (conversation.memberUids.size < 2) {
                return Decision(false, "No eligible recipients available to call.")
            }
            return Decision(true)
        }

        val otherUid = conversation.memberUids.firstOrNull { it != currentUid }
            ?: return Decision(false, "Recipient unavailable for calling.")
        if (otherUid in callerBlockedUids) {
            return Decision(false, "Unblock this user before placing a call.")
        }
        if (peerProfile?.suspended == true) {
            return Decision(false, "This account is currently unavailable for calls.")
        }
        if (peerPrivateAndNotFollowing) {
            return Decision(false, "Follow this private account and accept messages before calling.")
        }
        return Decision(true)
    }

    fun validateProfileCall(
        currentUid: String,
        callerSuspended: Boolean,
        callerBlockedUids: Set<String>,
        target: PublicProfile,
        isFollowing: Boolean
    ): Decision {
        if (currentUid.isBlank()) return Decision(false, "Sign in to place a call.")
        if (callerSuspended) return Decision(false, "Suspended accounts cannot place calls.")
        if (target.userId == currentUid) return Decision(false, "You cannot call yourself.")
        if (target.userId in callerBlockedUids) return Decision(false, "Unblock this user before calling.")
        if (target.suspended) return Decision(false, "This account is currently unavailable for calls.")
        if (target.privateAccount && !isFollowing) {
            return Decision(false, "Follow @${target.username} before starting a call.")
        }
        return Decision(true)
    }

    fun resolveScreenMode(meta: CallSessionUiMeta, engine: CallEngineState): CallScreenMode {
        if (meta.callId.isBlank() && engine.callId == null) return CallScreenMode.HIDDEN
        if (meta.serverState.isTerminal) return CallScreenMode.ENDED
        if (engine.connectionState == MediaConnectionState.DISCONNECTED ||
            engine.connectionState == MediaConnectionState.FAILED
        ) {
            if (meta.endReason.isNotBlank() || engine.terminalReason != null) {
                return CallScreenMode.ENDED
            }
        }
        if (meta.isIncoming && engine.connectionState == MediaConnectionState.IDLE) {
            return CallScreenMode.INCOMING
        }
        // Never show connected/active screen before real media connection succeeds!
        if (engine.connectionState != MediaConnectionState.CONNECTED &&
            engine.connectionState != MediaConnectionState.RECONNECTING
        ) {
            return if (meta.isIncoming) CallScreenMode.INCOMING else CallScreenMode.OUTGOING
        }
        return when {
            meta.mode == CallMode.GROUP || engine.mode == CallMode.GROUP -> CallScreenMode.ACTIVE_GROUP
            meta.callType == CallType.VIDEO || engine.callType == CallType.VIDEO -> CallScreenMode.ACTIVE_VIDEO
            else -> CallScreenMode.ACTIVE_AUDIO
        }
    }
}

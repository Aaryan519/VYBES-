package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

/**
 * Media modality for a VYBES real-time call.
 */
enum class CallType(val wire: String) {
    AUDIO("AUDIO"),
    VIDEO("VIDEO");

    companion object {
        fun fromWire(raw: String?): CallType? =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) }
    }
}

/**
 * Topology mode for a VYBES real-time call.
 */
enum class CallMode(val wire: String) {
    DIRECT("DIRECT"),
    GROUP("GROUP");

    companion object {
        fun fromWire(raw: String?): CallMode? =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) }
    }
}

/**
 * Authoritative server-controlled lifecycle states for a VYBES call.
 * Terminal states are strictly immutable and may never transition back to an active state.
 */
enum class CallState(val wire: String, val isTerminal: Boolean) {
    INITIATED("INITIATED", false),
    RINGING("RINGING", false),
    CONNECTING("CONNECTING", false),
    ACTIVE("ACTIVE", false),
    ENDED("ENDED", true),
    MISSED("MISSED", true),
    DECLINED("DECLINED", true),
    CANCELLED("CANCELLED", true),
    FAILED("FAILED", true);

    companion object {
        fun fromWire(raw: String?): CallState? =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) }
    }
}

/**
 * Authoritative per-participant lifecycle status inside a call.
 */
enum class CallParticipantStatus(val wire: String, val isTerminal: Boolean) {
    INVITED("INVITED", false),
    RINGING("RINGING", false),
    JOINED("JOINED", false),
    DECLINED("DECLINED", true),
    LEFT("LEFT", true),
    MISSED("MISSED", true),
    KICKED("KICKED", true);

    companion object {
        fun fromWire(raw: String?): CallParticipantStatus? =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) }
    }
}

/**
 * Server-assigned role inside a call. Clients may never supply or elevate roles.
 */
enum class CallParticipantRole(val wire: String) {
    HOST("HOST"),
    PARTICIPANT("PARTICIPANT");

    companion object {
        fun fromWire(raw: String?): CallParticipantRole? =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) }
    }
}

/**
 * Deterministic reason a call entered a terminal state.
 */
enum class CallEndReason(val wire: String) {
    COMPLETED("COMPLETED"),
    CALLER_CANCELLED("CALLER_CANCELLED"),
    CALLEE_DECLINED("CALLEE_DECLINED"),
    RING_TIMEOUT("RING_TIMEOUT"),
    HOST_ENDED("HOST_ENDED"),
    ALL_PARTICIPANTS_LEFT("ALL_PARTICIPANTS_LEFT"),
    USER_BLOCKED("USER_BLOCKED"),
    USER_SUSPENDED("USER_SUSPENDED"),
    MEDIA_ERROR("MEDIA_ERROR"),
    TOKEN_ERROR("TOKEN_ERROR"),
    NETWORK_LOST("NETWORK_LOST"),
    SERVER_CLEANUP("SERVER_CLEANUP");

    companion object {
        fun fromWire(raw: String?): CallEndReason? =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) }
    }
}

/**
 * Authoritative signaling document stored at `/calls/{callId}` in the named VYBES database.
 * Clients have read-only access when listed in [memberUids]; all writes are server-only.
 */
@Keep
@IgnoreExtraProperties
data class VybesCall(
    @DocumentId val id: String = "",
    val conversationId: String = "",
    val callType: String = CallType.AUDIO.wire,
    val mode: String = CallMode.DIRECT.wire,
    val initiatorId: String = "",
    val initiatorName: String = "",
    val initiatorAvatarUrl: String = "",
    val memberUids: List<String> = emptyList(),
    val invitedUids: List<String> = emptyList(),
    val activeParticipantIds: List<String> = emptyList(),
    val state: String = CallState.INITIATED.wire,
    val endReason: String = "",
    val roomName: String = "",
    val ringExpiresAtMs: Long = 0L,
    val startedAtMs: Long = 0L,
    val connectedAtMs: Long = 0L,
    val endedAtMs: Long = 0L,
    val durationSec: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun parsedType(): CallType = CallType.fromWire(callType) ?: CallType.AUDIO
    fun parsedMode(): CallMode = CallMode.fromWire(mode) ?: CallMode.DIRECT
    fun parsedState(): CallState = CallState.fromWire(state) ?: CallState.FAILED
    fun parsedEndReason(): CallEndReason? = CallEndReason.fromWire(endReason)
    fun isTerminal(): Boolean = parsedState().isTerminal
    fun isRingExpired(nowMs: Long): Boolean =
        parsedState() in setOf(CallState.INITIATED, CallState.RINGING) &&
            ringExpiresAtMs > 0L &&
            nowMs >= ringExpiresAtMs
}

/**
 * Authoritative participant record stored at `/calls/{callId}/participants/{uid}`.
 * Strictly written by Cloud Functions; readable only by members of the parent call.
 */
@Keep
@IgnoreExtraProperties
data class VybesCallParticipant(
    @DocumentId val id: String = "",
    val callId: String = "",
    val userId: String = "",
    val displayName: String = "",
    val avatarUrl: String = "",
    val role: String = CallParticipantRole.PARTICIPANT.wire,
    val status: String = CallParticipantStatus.INVITED.wire,
    val muted: Boolean = false,
    val videoEnabled: Boolean = false,
    val joinedAtMs: Long = 0L,
    val leftAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun parsedRole(): CallParticipantRole =
        CallParticipantRole.fromWire(role) ?: CallParticipantRole.PARTICIPANT

    fun parsedStatus(): CallParticipantStatus =
        CallParticipantStatus.fromWire(status) ?: CallParticipantStatus.INVITED
}

/**
 * Owner-only call history summary stored at `/users/{uid}/call_events/{callId}`.
 * Written exclusively by Cloud Functions to avoid broad cross-user `/calls` queries.
 */
@Keep
@IgnoreExtraProperties
data class VybesCallEvent(
    @DocumentId val id: String = "",
    val callId: String = "",
    val conversationId: String = "",
    val ownerId: String = "",
    val peerId: String = "",
    val peerName: String = "",
    val peerAvatarUrl: String = "",
    val callType: String = CallType.AUDIO.wire,
    val mode: String = CallMode.DIRECT.wire,
    val outgoing: Boolean = false,
    val finalState: String = CallState.ENDED.wire,
    val endReason: String = "",
    val durationSec: Long = 0L,
    val eventAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    fun parsedType(): CallType = CallType.fromWire(callType) ?: CallType.AUDIO
    fun parsedMode(): CallMode = CallMode.fromWire(mode) ?: CallMode.DIRECT
    fun parsedFinalState(): CallState = CallState.fromWire(finalState) ?: CallState.ENDED
    fun parsedEndReason(): CallEndReason? = CallEndReason.fromWire(endReason)
}

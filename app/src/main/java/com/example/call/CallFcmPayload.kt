package com.example.call

import com.example.data.model.CallEndReason
import com.example.data.model.CallMode
import com.example.data.model.CallState
import com.example.data.model.CallType
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import kotlin.math.abs

/**
 * Validated representation of a Phase 3.2 data-only FCM call signalling payload.
 * Never treated as authorization to join a call; authoritative Firestore state must
 * always be fetched from the named database before displaying or executing actions.
 */
enum class CallFcmEventType(val wire: String) {
    CALL_INVITE("CALL_INVITE"),
    CALL_CANCEL("CALL_CANCEL"),
    CALL_STATE_CHANGED("CALL_STATE_CHANGED");

    companion object {
        fun fromWire(raw: String?): CallFcmEventType? =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) }
    }
}

data class CallFcmPayload(
    val eventType: CallFcmEventType,
    val callId: String,
    val conversationId: String,
    val callType: CallType,
    val mode: CallMode,
    val state: CallState,
    val callerId: String,
    val callerName: String,
    val callerAvatarUrl: String,
    val expiresAtMs: Long,
    val endReason: CallEndReason?
) {
    fun isExpired(nowMs: Long): Boolean =
        expiresAtMs > 0L && nowMs >= expiresAtMs

    /** Non-PII summary safe for Android Logcat; excludes names, avatars, and raw maps. */
    fun toSafeLogString(): String =
        "type=${eventType.wire} callId=${callId.take(12)} mode=${mode.wire} callType=${callType.wire} state=${state.wire} reason=${endReason?.wire ?: "NONE"}"
}

sealed class CallFcmParseResult {
    data class Valid(val payload: CallFcmPayload) : CallFcmParseResult()
    data class Ignored(val reason: String) : CallFcmParseResult()
}

object CallFcmPayloadParser {
    private val SAFE_ID_REGEX = Regex("^[a-zA-Z0-9_-]{1,160}$")
    private val FORBIDDEN_KEY_REGEX = Regex("(token|secret|jwt|sdp|ice|candidate|password|apikey|api_key)", RegexOption.IGNORE_CASE)

    private const val NOTIFICATION_ID_BASE = 40_000
    private const val NOTIFICATION_ID_SPAN = 900_000
    private const val MISSED_ID_OFFSET = 1_000_000

    fun isCallEventType(rawType: String?): Boolean =
        CallFcmEventType.fromWire(rawType) != null

    /**
     * Parses and strictly validates the Phase 3.2 data-only FCM contract.
     * Rejects malformed IDs, unsupported enums, forbidden secret/token keys,
     * and expired invitations.
     */
    fun parse(data: Map<String, String>, nowMs: Long): CallFcmParseResult {
        val eventType = CallFcmEventType.fromWire(data["type"])
            ?: return CallFcmParseResult.Ignored("NOT_CALL_EVENT")

        // Reject any message carrying unexpected credential/SDP/ICE fields.
        if (data.keys.any { FORBIDDEN_KEY_REGEX.containsMatchIn(it) }) {
            return CallFcmParseResult.Ignored("FORBIDDEN_KEY_PRESENT")
        }

        val callId = data["callId"]?.trim().orEmpty()
        val conversationId = data["conversationId"]?.trim().orEmpty()
        val callerId = data["callerId"]?.trim().orEmpty()
        if (!SAFE_ID_REGEX.matches(callId) ||
            !SAFE_ID_REGEX.matches(conversationId) ||
            !SAFE_ID_REGEX.matches(callerId)
        ) {
            return CallFcmParseResult.Ignored("INVALID_IDENTIFIER")
        }

        val callType = CallType.fromWire(data["callType"])
            ?: return CallFcmParseResult.Ignored("INVALID_CALL_TYPE")
        val mode = CallMode.fromWire(data["mode"])
            ?: return CallFcmParseResult.Ignored("INVALID_CALL_MODE")
        val state = CallState.fromWire(data["state"])
            ?: return CallFcmParseResult.Ignored("INVALID_CALL_STATE")

        val rawExpires = data["expiresAtMs"]?.trim().orEmpty()
        val expiresAtMs = if (rawExpires.isEmpty()) {
            0L
        } else {
            val parsed = rawExpires.toLongOrNull()
                ?: return CallFcmParseResult.Ignored("INVALID_EXPIRY")
            if (parsed <= 0L) return CallFcmParseResult.Ignored("INVALID_EXPIRY")
            parsed
        }

        if (eventType == CallFcmEventType.CALL_INVITE) {
            if (expiresAtMs <= 0L) {
                return CallFcmParseResult.Ignored("MISSING_INVITE_EXPIRY")
            }
            if (nowMs >= expiresAtMs) {
                return CallFcmParseResult.Ignored("EXPIRED_INVITE")
            }
            if (state.isTerminal) {
                return CallFcmParseResult.Ignored("TERMINAL_INVITE_STATE")
            }
        }

        val endReason = data["endReason"]?.trim()?.takeIf { it.isNotEmpty() }?.let {
            CallEndReason.fromWire(it)
        }
        val callerName = data["callerName"]?.trim().orEmpty().ifBlank { "VYBES User" }.take(80)
        val callerAvatarUrl = data["callerAvatarUrl"]?.trim().orEmpty().take(500)

        return CallFcmParseResult.Valid(
            CallFcmPayload(
                eventType = eventType,
                callId = callId,
                conversationId = conversationId,
                callType = callType,
                mode = mode,
                state = state,
                callerId = callerId,
                callerName = callerName,
                callerAvatarUrl = callerAvatarUrl,
                expiresAtMs = expiresAtMs,
                endReason = endReason
            )
        )
    }

    /**
     * Deterministic notification ID derived from `callId` inside a dedicated range
     * (`40_000..939_999`) so it never collides with social (>=2000) or music service IDs.
     */
    fun stableNotificationId(callId: String): Int {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(callId.toByteArray(StandardCharsets.UTF_8))
        val raw = ((digest[0].toInt() and 0x7F) shl 24) or
            ((digest[1].toInt() and 0xFF) shl 16) or
            ((digest[2].toInt() and 0xFF) shl 8) or
            (digest[3].toInt() and 0xFF)
        return NOTIFICATION_ID_BASE + (abs(raw) % NOTIFICATION_ID_SPAN)
    }

    /** Separate stable notification ID for missed-call notifications so they never overwrite active ring cleanup. */
    fun missedNotificationId(callId: String): Int =
        stableNotificationId(callId) + MISSED_ID_OFFSET
}

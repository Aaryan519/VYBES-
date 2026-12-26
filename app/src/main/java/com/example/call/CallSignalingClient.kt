package com.example.call

import android.content.Context
import com.example.R
import com.example.data.firebase.CallableInvoker
import com.example.data.firebase.CallerAuthSnapshot
import com.example.data.firebase.FirebaseSdkCallableInvoker
import com.example.data.firebase.VybesBackendError
import com.example.data.firebase.VybesErrorMapper
import com.example.data.firebase.VybesFirebaseConfig
import com.example.data.model.CallParticipantRole
import com.example.data.model.CallParticipantStatus
import com.example.data.model.CallState
import com.example.data.model.VybesCall
import com.example.data.model.VybesCallParticipant
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/**
 * LiveKit media grant returned transiently by `joinCall`.
 * `toString()` deliberately redacts the JWT so tokens can never leak into logs.
 */
data class CallMediaGrant(
    val provider: String,
    val url: String,
    val token: String,
    val roomName: String,
    val identity: String,
    val expiresAtEpochSec: Long
) {
    override fun toString(): String =
        "CallMediaGrant(provider=$provider, room=$roomName, identity=$identity, expiresAt=$expiresAtEpochSec, token=<REDACTED>)"
}

data class RespondToCallResult(
    val ok: Boolean,
    val idempotent: Boolean,
    val callId: String,
    val state: CallState,
    val participantStatus: CallParticipantStatus
)

data class JoinCallResult(
    val ok: Boolean,
    val callId: String,
    val state: CallState,
    val role: CallParticipantRole,
    val media: CallMediaGrant
)

data class InitiateCallResult(
    val ok: Boolean,
    val callId: String,
    val conversationId: String,
    val callType: com.example.data.model.CallType,
    val mode: com.example.data.model.CallMode,
    val state: CallState,
    val ringExpiresAtMs: Long,
    val invitedUids: List<String> = emptyList(),
    val excludedUids: List<String> = emptyList()
)

data class LeaveOrEndCallResult(
    val ok: Boolean,
    val idempotent: Boolean,
    val callId: String,
    val state: CallState,
    val endReason: String = "",
    val durationSec: Long = 0L
)

/** Authoritative read result fetched strictly from the named VYBES Firestore database. */
data class AuthoritativeCallSnapshot(
    val currentUid: String,
    val call: VybesCall,
    val participant: VybesCallParticipant?,
    val notifyCallsEnabled: Boolean
)

/** Abstraction enabling pure JVM tests without hitting live Firestore. */
interface CallAuthoritativeReader {
    fun currentUid(): String?
    suspend fun fetch(callId: String, uid: String): AuthoritativeCallSnapshot?
}

/** Abstraction enabling pure JVM tests for Phase 3.3–3.5 call signalling actions. */
interface CallSignalingActions {
    suspend fun initiateCall(
        conversationId: String,
        callType: com.example.data.model.CallType
    ): Result<InitiateCallResult> =
        Result.failure(UnsupportedOperationException("initiateCall not implemented"))
    suspend fun respondToCall(callId: String, action: String): Result<RespondToCallResult>
    suspend fun joinCall(callId: String): Result<JoinCallResult>
    suspend fun refreshCallToken(callId: String): Result<JoinCallResult> =
        Result.failure(UnsupportedOperationException("refreshCallToken not implemented"))
    suspend fun leaveCall(callId: String): Result<LeaveOrEndCallResult> =
        Result.failure(UnsupportedOperationException("leaveCall not implemented"))
    suspend fun endCall(callId: String): Result<LeaveOrEndCallResult> =
        Result.failure(UnsupportedOperationException("endCall not implemented"))
}

class FirestoreCallAuthoritativeReader(
    private val context: Context
) : CallAuthoritativeReader {
    override fun currentUid(): String? = Firebase.auth.currentUser?.uid

    override suspend fun fetch(callId: String, uid: String): AuthoritativeCallSnapshot? {
        val dbId = context.getString(R.string.firestore_database_id)
        val db = FirebaseFirestore.getInstance(dbId)
        val callRef = db.collection("calls").document(callId)
        val callSnap = callRef.get().await()
        if (!callSnap.exists()) return null
        val call = callSnap.toObject(VybesCall::class.java)?.copy(id = callSnap.id) ?: return null

        val participantSnap = callRef.collection("participants").document(uid).get().await()
        val participant = if (participantSnap.exists()) {
            participantSnap.toObject(VybesCallParticipant::class.java)?.copy(id = participantSnap.id)
        } else {
            null
        }

        val userSnap = runCatching {
            db.collection("users").document(uid).get().await()
        }.getOrNull()
        val notifyCallsEnabled = userSnap?.getBoolean("notifyCalls") != false

        return AuthoritativeCallSnapshot(
            currentUid = uid,
            call = call,
            participant = participant,
            notifyCallsEnabled = notifyCallsEnabled
        )
    }
}

/**
 * Dedicated client for Phase 3.2 call signalling callables (`initiateCall`, `respondToCall`,
 * `joinCall`, `refreshCallToken`, `leaveCall`, `endCall`).
 * Deliberately kept separate from `VybesFunctionsContract` so existing admin/service
 * contract tests remain completely unaffected.
 *
 * Security invariants:
 * - Never sends client-supplied roles, participant lists, or call modes.
 * - Requires authenticated Firebase user + explicit validated region.
 * - Redacts returned LiveKit JWTs in `toString()`.
 */
class VybesCallFunctionsClient(
    private val regionProvider: () -> String?,
    private val authProvider: () -> CallerAuthSnapshot? = {
        Firebase.auth.currentUser?.let { CallerAuthSnapshot(it.uid, it.isEmailVerified) }
    },
    private val invoker: CallableInvoker = FirebaseSdkCallableInvoker(),
    private val timeoutMs: Long = 20_000L
) : CallSignalingActions {

    constructor(context: Context) : this(
        regionProvider = { context.getString(R.string.vybes_functions_region) }
    )

    override suspend fun initiateCall(
        conversationId: String,
        callType: com.example.data.model.CallType
    ): Result<InitiateCallResult> = try {
        val convId = conversationId.trim()
        if (convId.isBlank()) {
            throw VybesBackendError.InvalidArgument("Conversation ID is required.")
        }
        requireCaller("initiate a call")
        val region = VybesFirebaseConfig.resolveAndValidateFunctionsRegion(regionProvider()).getOrThrow()
        val raw = invoker.call(
            functionName = FN_INITIATE_CALL,
            region = region,
            payload = mapOf(
                "conversationId" to convId,
                "callType" to callType.wire
            ),
            timeoutMs = timeoutMs
        )
        Result.success(parseInitiateCall(raw))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(VybesErrorMapper.fromThrowable(e))
    }

    override suspend fun respondToCall(callId: String, action: String): Result<RespondToCallResult> = try {
        val normAction = action.trim().uppercase()
        if (normAction != "ACCEPT" && normAction != "DECLINE") {
            throw VybesBackendError.InvalidArgument("action must be ACCEPT or DECLINE.")
        }
        val caller = requireCaller("respond to a call")
        if (caller.uid.isBlank()) throw VybesBackendError.Unauthenticated("Sign in required.")
        val region = VybesFirebaseConfig.resolveAndValidateFunctionsRegion(regionProvider()).getOrThrow()
        val raw = invoker.call(
            functionName = FN_RESPOND_TO_CALL,
            region = region,
            payload = mapOf("callId" to callId.trim(), "action" to normAction),
            timeoutMs = timeoutMs
        )
        Result.success(parseRespondToCall(raw))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(VybesErrorMapper.fromThrowable(e))
    }

    override suspend fun joinCall(callId: String): Result<JoinCallResult> =
        invokeTokenCallable(FN_JOIN_CALL, callId, "join a call")

    override suspend fun refreshCallToken(callId: String): Result<JoinCallResult> =
        invokeTokenCallable(FN_REFRESH_CALL_TOKEN, callId, "refresh a call token")

    override suspend fun leaveCall(callId: String): Result<LeaveOrEndCallResult> =
        invokeTerminateCallable(FN_LEAVE_CALL, callId, "leave a call")

    override suspend fun endCall(callId: String): Result<LeaveOrEndCallResult> =
        invokeTerminateCallable(FN_END_CALL, callId, "end a call")

    private fun requireCaller(actionDesc: String): CallerAuthSnapshot {
        val caller = authProvider()
            ?: throw VybesBackendError.Unauthenticated("Sign in required to $actionDesc.")
        if (caller.uid.isBlank()) {
            throw VybesBackendError.Unauthenticated("Sign in required to $actionDesc.")
        }
        return caller
    }

    private suspend fun invokeTokenCallable(
        fnName: String,
        callId: String,
        actionDesc: String
    ): Result<JoinCallResult> = try {
        requireCaller(actionDesc)
        val region = VybesFirebaseConfig.resolveAndValidateFunctionsRegion(regionProvider()).getOrThrow()
        val raw = invoker.call(
            functionName = fnName,
            region = region,
            payload = mapOf("callId" to callId.trim()),
            timeoutMs = timeoutMs
        )
        Result.success(parseJoinCall(raw))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(VybesErrorMapper.fromThrowable(e))
    }

    private suspend fun invokeTerminateCallable(
        fnName: String,
        callId: String,
        actionDesc: String
    ): Result<LeaveOrEndCallResult> = try {
        requireCaller(actionDesc)
        val region = VybesFirebaseConfig.resolveAndValidateFunctionsRegion(regionProvider()).getOrThrow()
        val raw = invoker.call(
            functionName = fnName,
            region = region,
            payload = mapOf("callId" to callId.trim()),
            timeoutMs = timeoutMs
        )
        Result.success(parseLeaveOrEnd(raw))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(VybesErrorMapper.fromThrowable(e))
    }

    companion object {
        const val FN_INITIATE_CALL = "initiateCall"
        const val FN_RESPOND_TO_CALL = "respondToCall"
        const val FN_JOIN_CALL = "joinCall"
        const val FN_REFRESH_CALL_TOKEN = "refreshCallToken"
        const val FN_LEAVE_CALL = "leaveCall"
        const val FN_END_CALL = "endCall"

        fun parseInitiateCall(raw: Any?): InitiateCallResult {
            val m = raw as? Map<*, *> ?: throw VybesBackendError.InvalidResponse()
            val ok = m["ok"] as? Boolean ?: throw VybesBackendError.InvalidResponse("Missing ok.")
            val callId = (m["callId"] as? String)?.takeIf { it.isNotBlank() }
                ?: throw VybesBackendError.InvalidResponse("Missing callId.")
            val conversationId = (m["conversationId"] as? String)?.takeIf { it.isNotBlank() }
                ?: throw VybesBackendError.InvalidResponse("Missing conversationId.")
            val callType = com.example.data.model.CallType.fromWire(m["callType"] as? String)
                ?: com.example.data.model.CallType.AUDIO
            val mode = com.example.data.model.CallMode.fromWire(m["mode"] as? String)
                ?: com.example.data.model.CallMode.DIRECT
            val state = CallState.fromWire(m["state"] as? String)
                ?: throw VybesBackendError.InvalidResponse("Invalid call state.")
            val ringExpiresAtMs = (m["ringExpiresAtMs"] as? Number)?.toLong() ?: 0L
            val invited = (m["invitedUids"] as? List<*>)?.mapNotNull { it as? String }.orEmpty()
            val excluded = (m["excludedUids"] as? List<*>)?.mapNotNull { it as? String }.orEmpty()
            return InitiateCallResult(
                ok = ok,
                callId = callId,
                conversationId = conversationId,
                callType = callType,
                mode = mode,
                state = state,
                ringExpiresAtMs = ringExpiresAtMs,
                invitedUids = invited,
                excludedUids = excluded
            )
        }

        fun parseRespondToCall(raw: Any?): RespondToCallResult {
            val m = raw as? Map<*, *> ?: throw VybesBackendError.InvalidResponse()
            val ok = m["ok"] as? Boolean ?: throw VybesBackendError.InvalidResponse("Missing ok.")
            val callId = (m["callId"] as? String)?.takeIf { it.isNotBlank() }
                ?: throw VybesBackendError.InvalidResponse("Missing callId.")
            val state = CallState.fromWire(m["state"] as? String)
                ?: throw VybesBackendError.InvalidResponse("Invalid call state.")
            val status = CallParticipantStatus.fromWire(m["participantStatus"] as? String)
                ?: CallParticipantStatus.INVITED
            return RespondToCallResult(
                ok = ok,
                idempotent = m["idempotent"] as? Boolean ?: false,
                callId = callId,
                state = state,
                participantStatus = status
            )
        }

        fun parseJoinCall(raw: Any?): JoinCallResult {
            val m = raw as? Map<*, *> ?: throw VybesBackendError.InvalidResponse()
            val ok = m["ok"] as? Boolean ?: throw VybesBackendError.InvalidResponse("Missing ok.")
            val callId = (m["callId"] as? String)?.takeIf { it.isNotBlank() }
                ?: throw VybesBackendError.InvalidResponse("Missing callId.")
            val state = CallState.fromWire(m["state"] as? String)
                ?: throw VybesBackendError.InvalidResponse("Invalid call state.")
            val role = CallParticipantRole.fromWire(m["role"] as? String)
                ?: CallParticipantRole.PARTICIPANT
            val mediaMap = m["media"] as? Map<*, *>
                ?: throw VybesBackendError.InvalidResponse("Missing media grant.")
            val grant = CallMediaGrant(
                provider = (mediaMap["provider"] as? String).orEmpty(),
                url = (mediaMap["url"] as? String)?.takeIf { it.isNotBlank() }
                    ?: throw VybesBackendError.InvalidResponse("Missing media url."),
                token = (mediaMap["token"] as? String)?.takeIf { it.isNotBlank() }
                    ?: throw VybesBackendError.InvalidResponse("Missing media token."),
                roomName = (mediaMap["roomName"] as? String)?.takeIf { it.isNotBlank() }
                    ?: throw VybesBackendError.InvalidResponse("Missing roomName."),
                identity = (mediaMap["identity"] as? String)?.takeIf { it.isNotBlank() }
                    ?: throw VybesBackendError.InvalidResponse("Missing identity."),
                expiresAtEpochSec = (mediaMap["expiresAtEpochSec"] as? Number)?.toLong() ?: 0L
            )
            return JoinCallResult(ok = ok, callId = callId, state = state, role = role, media = grant)
        }

        fun parseLeaveOrEnd(raw: Any?): LeaveOrEndCallResult {
            val m = raw as? Map<*, *> ?: throw VybesBackendError.InvalidResponse()
            val ok = m["ok"] as? Boolean ?: throw VybesBackendError.InvalidResponse("Missing ok.")
            val callId = (m["callId"] as? String)?.takeIf { it.isNotBlank() }
                ?: throw VybesBackendError.InvalidResponse("Missing callId.")
            val state = CallState.fromWire(m["state"] as? String)
                ?: throw VybesBackendError.InvalidResponse("Invalid call state.")
            return LeaveOrEndCallResult(
                ok = ok,
                idempotent = m["idempotent"] as? Boolean ?: false,
                callId = callId,
                state = state,
                endReason = (m["endReason"] as? String).orEmpty(),
                durationSec = (m["durationSec"] as? Number)?.toLong() ?: 0L
            )
        }
    }
}

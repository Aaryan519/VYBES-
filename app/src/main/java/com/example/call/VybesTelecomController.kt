package com.example.call

import android.content.Context
import android.net.Uri
import android.os.Build
import android.telecom.DisconnectCause
import android.util.Log
import androidx.core.telecom.CallAttributesCompat
import androidx.core.telecom.CallControlResult
import androidx.core.telecom.CallControlScope
import androidx.core.telecom.CallsManager
import com.example.data.model.CallType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

data class TelecomCallRequest(
    val callId: String,
    val displayName: String,
    val callType: CallType,
    val isIncoming: Boolean
)

data class TelecomCallbacks(
    val onAnswer: suspend (callId: String, callType: Int) -> Unit,
    val onDisconnect: suspend (callId: String, cause: DisconnectCause) -> Unit,
    val onSetActive: suspend (callId: String) -> Unit = {},
    val onSetInactive: suspend (callId: String) -> Unit = {}
)

/** Abstraction over AndroidX Core Telecom for deterministic JVM/Robolectric testing. */
interface VybesTelecomGateway {
    suspend fun registerAppIfNeeded(): Boolean
    fun hasActiveCall(callId: String): Boolean
    suspend fun addCall(request: TelecomCallRequest, callbacks: TelecomCallbacks): Boolean
    suspend fun markActive(callId: String): Boolean
    suspend fun disconnect(callId: String, disconnectCauseCode: Int): Boolean
}

/**
 * Production AndroidX Core Telecom (`androidx.core:core-telecom:1.0.0`) integration.
 * - Registers VYBES baseline + video capabilities once per process.
 * - Deduplicates active call registrations by `callId`.
 * - Synchronizes Answer / Disconnect / SetActive / SetInactive callbacks cleanly.
 * - Cleans up sessions safely on cancel, expiry, or rejection.
 */
class AndroidXCoreTelecomGateway(
    context: Context
) : VybesTelecomGateway {

    private val appContext = context.applicationContext
    private val callsManager by lazy { CallsManager(appContext) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeScopes = ConcurrentHashMap<String, CallControlScope>()
    private val activeJobs = ConcurrentHashMap<String, Job>()

    @Volatile
    private var registered = false

    override suspend fun registerAppIfNeeded(): Boolean {
        if (registered) return true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return try {
            val capabilities: @CallsManager.Companion.Capability Int =
                CallsManager.CAPABILITY_BASELINE or CallsManager.CAPABILITY_SUPPORTS_VIDEO_CALLING
            callsManager.registerAppWithTelecom(capabilities)
            registered = true
            true
        } catch (e: Exception) {
            Log.w(TAG, "Core Telecom registration failed: ${e.javaClass.simpleName}")
            false
        }
    }

    override fun hasActiveCall(callId: String): Boolean =
        activeScopes.containsKey(callId) || activeJobs.containsKey(callId)

    override suspend fun addCall(request: TelecomCallRequest, callbacks: TelecomCallbacks): Boolean {
        if (request.callId.isBlank() || hasActiveCall(request.callId)) {
            return false
        }
        if (!registerAppIfNeeded()) return false

        val attributes = CallAttributesCompat(
            displayName = request.displayName.ifBlank { "VYBES User" }.take(80),
            address = Uri.parse("vybescall:${request.callId}"),
            direction = if (request.isIncoming) {
                CallAttributesCompat.DIRECTION_INCOMING
            } else {
                CallAttributesCompat.DIRECTION_OUTGOING
            },
            callType = if (request.callType == CallType.VIDEO) {
                CallAttributesCompat.CALL_TYPE_VIDEO_CALL
            } else {
                CallAttributesCompat.CALL_TYPE_AUDIO_CALL
            },
            callCapabilities = CallAttributesCompat.SUPPORTS_SET_INACTIVE
        )

        return try {
            val job = scope.launch {
                try {
                    callsManager.addCall(
                        callAttributes = attributes,
                        onAnswer = { callType -> callbacks.onAnswer(request.callId, callType) },
                        onDisconnect = { cause ->
                            activeScopes.remove(request.callId)
                            activeJobs.remove(request.callId)
                            callbacks.onDisconnect(request.callId, cause)
                        },
                        onSetActive = { callbacks.onSetActive(request.callId) },
                        onSetInactive = { callbacks.onSetInactive(request.callId) }
                    ) {
                        activeScopes[request.callId] = this
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Core Telecom addCall failed: ${e.javaClass.simpleName}")
                } finally {
                    activeScopes.remove(request.callId)
                    activeJobs.remove(request.callId)
                }
            }
            activeJobs[request.callId] = job
            true
        } catch (e: Exception) {
            Log.w(TAG, "Unable to launch Core Telecom call: ${e.javaClass.simpleName}")
            false
        }
    }

    override suspend fun markActive(callId: String): Boolean {
        val callScope = activeScopes[callId] ?: return false
        return try {
            callScope.setActive() is CallControlResult.Success
        } catch (e: Exception) {
            Log.w(TAG, "Core Telecom setActive failed: ${e.javaClass.simpleName}")
            false
        }
    }

    override suspend fun disconnect(callId: String, disconnectCauseCode: Int): Boolean {
        val callScope = activeScopes.remove(callId)
        val job = activeJobs.remove(callId)
        if (callScope == null && job == null) return false
        return try {
            val result = callScope?.disconnect(DisconnectCause(disconnectCauseCode))
            job?.cancel()
            result == null || result is CallControlResult.Success
        } catch (e: Exception) {
            Log.w(TAG, "Core Telecom disconnect failed: ${e.javaClass.simpleName}")
            job?.cancel()
            false
        }
    }

    companion object {
        private const val TAG = "VybesTelecom"
    }
}

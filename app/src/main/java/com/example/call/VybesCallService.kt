package com.example.call

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.data.model.CallMode
import com.example.data.model.CallType

/**
 * Pure policy computing the exact legal foreground-service type bitmask for Android 14–16
 * based on active call modality and currently granted runtime permissions.
 */
object CallForegroundTypePolicy {
    fun resolveTypes(
        sdkInt: Int,
        isVideo: Boolean,
        hasRecordAudio: Boolean,
        hasCamera: Boolean,
        hasManageOwnCalls: Boolean,
        isOngoingMediaActive: Boolean
    ): Int {
        if (sdkInt < Build.VERSION_CODES.Q) return 0
        var types = 0
        if (hasManageOwnCalls && sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
        }
        if (isOngoingMediaActive && hasRecordAudio && sdkInt >= Build.VERSION_CODES.R) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        if (isOngoingMediaActive && isVideo && hasCamera && sdkInt >= Build.VERSION_CODES.R) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        }
        return types
    }
}

/** Launcher abstraction enabling deterministic testing without starting real OS services. */
interface CallServiceController {
    fun startIncoming(payload: CallFcmPayload)
    fun startOngoing(
        callId: String,
        callerName: String,
        callType: CallType,
        conversationId: String = "",
        mode: CallMode = CallMode.DIRECT
    )
    fun stopCall(callId: String)
}

class AndroidCallServiceController(
    private val context: Context
) : CallServiceController {
    private val appContext = context.applicationContext

    override fun startIncoming(payload: CallFcmPayload) {
        val intent = Intent(appContext, VybesCallService::class.java).apply {
            action = VybesCallService.ACTION_START_INCOMING
            putExtra(VybesCallService.EXTRA_CALL_ID, payload.callId)
            putExtra(VybesCallService.EXTRA_CALLER_NAME, payload.callerName)
            putExtra(VybesCallService.EXTRA_CALL_TYPE, payload.callType.wire)
            putExtra(VybesCallService.EXTRA_CALL_MODE, payload.mode.wire)
            putExtra(VybesCallService.EXTRA_CONVERSATION_ID, payload.conversationId)
            putExtra(VybesCallService.EXTRA_CALLER_ID, payload.callerId)
            putExtra(VybesCallService.EXTRA_EXPIRES_AT_MS, payload.expiresAtMs)
        }
        safeStart(intent)
    }

    override fun startOngoing(
        callId: String,
        callerName: String,
        callType: CallType,
        conversationId: String,
        mode: CallMode
    ) {
        val intent = Intent(appContext, VybesCallService::class.java).apply {
            action = VybesCallService.ACTION_START_ONGOING
            putExtra(VybesCallService.EXTRA_CALL_ID, callId)
            putExtra(VybesCallService.EXTRA_CALLER_NAME, callerName)
            putExtra(VybesCallService.EXTRA_CALL_TYPE, callType.wire)
            putExtra(VybesCallService.EXTRA_CONVERSATION_ID, conversationId)
            putExtra(VybesCallService.EXTRA_CALL_MODE, mode.wire)
        }
        safeStart(intent)
    }

    override fun stopCall(callId: String) {
        val intent = Intent(appContext, VybesCallService::class.java).apply {
            action = VybesCallService.ACTION_STOP
            putExtra(VybesCallService.EXTRA_CALL_ID, callId)
        }
        runCatching { appContext.startService(intent) }
    }

    private fun safeStart(intent: Intent) {
        try {
            ContextCompat.startForegroundService(appContext, intent)
        } catch (e: Exception) {
            // Android 12–16 may deny background FGS starts; fall back safely to notification-only.
            Log.w("VybesCallService", "Foreground service start skipped: ${e.javaClass.simpleName}")
        }
    }
}

/**
 * Dedicated Android 14–16 compliant call foreground service.
 * - Uses `phoneCall` for incoming/active signalling (satisfied by `MANAGE_OWN_CALLS`).
 * - Adds `microphone` ONLY when ongoing call media is active AND `RECORD_AUDIO` is granted.
 * - Adds `camera` ONLY when ongoing video call is active AND `CAMERA` is granted.
 * - Cleans up notification and stops itself immediately on cancel/decline/timeout/end.
 */
class VybesCallService : Service() {

    private var activeCallId: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val callId = intent?.getStringExtra(EXTRA_CALL_ID).orEmpty()
        val notificationManager = AndroidCallNotificationManager(applicationContext)

        when (intent?.action) {
            ACTION_START_INCOMING -> {
                if (callId.isBlank()) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                val payload = CallFcmPayload(
                    eventType = CallFcmEventType.CALL_INVITE,
                    callId = callId,
                    conversationId = intent.getStringExtra(EXTRA_CONVERSATION_ID).orEmpty(),
                    callType = CallType.fromWire(intent.getStringExtra(EXTRA_CALL_TYPE)) ?: CallType.AUDIO,
                    mode = com.example.data.model.CallMode.fromWire(intent.getStringExtra(EXTRA_CALL_MODE))
                        ?: com.example.data.model.CallMode.DIRECT,
                    state = com.example.data.model.CallState.RINGING,
                    callerId = intent.getStringExtra(EXTRA_CALLER_ID).orEmpty(),
                    callerName = intent.getStringExtra(EXTRA_CALLER_NAME).orEmpty().ifBlank { "VYBES User" },
                    callerAvatarUrl = "",
                    expiresAtMs = intent.getLongExtra(EXTRA_EXPIRES_AT_MS, 0L),
                    endReason = null
                )
                val notification = notificationManager.buildIncomingNotification(payload)
                val promoted = promoteToForeground(
                    notificationId = CallFcmPayloadParser.stableNotificationId(callId),
                    notification = notification,
                    isVideo = payload.callType == CallType.VIDEO,
                    isOngoingMediaActive = false
                )
                if (promoted) {
                    activeCallId = callId
                } else {
                    stopSelf(startId)
                }
            }

            ACTION_START_ONGOING -> {
                if (callId.isBlank()) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                val callType = CallType.fromWire(intent.getStringExtra(EXTRA_CALL_TYPE)) ?: CallType.AUDIO
                val callMode = CallMode.fromWire(intent.getStringExtra(EXTRA_CALL_MODE)) ?: CallMode.DIRECT
                val conversationId = intent.getStringExtra(EXTRA_CONVERSATION_ID).orEmpty()
                val callerName = intent.getStringExtra(EXTRA_CALLER_NAME).orEmpty().ifBlank { "VYBES User" }
                val notification = notificationManager.showOngoingCall(
                    callId = callId,
                    callerName = callerName,
                    callType = callType,
                    conversationId = conversationId,
                    mode = callMode
                )
                if (notification != null) {
                    val promoted = promoteToForeground(
                        notificationId = CallFcmPayloadParser.stableNotificationId(callId),
                        notification = notification,
                        isVideo = callType == CallType.VIDEO,
                        isOngoingMediaActive = true
                    )
                    if (promoted) {
                        activeCallId = callId
                    } else {
                        stopSelf(startId)
                    }
                } else {
                    stopSelf(startId)
                }
            }

            ACTION_STOP -> {
                if (callId.isNotBlank()) {
                    notificationManager.cancelIncomingCall(callId)
                }
                if (activeCallId == null || callId.isBlank() || activeCallId == callId) {
                    activeCallId = null
                    stopForegroundCompat()
                    stopSelf(startId)
                }
            }

            else -> {
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    private fun promoteToForeground(
        notificationId: Int,
        notification: android.app.Notification,
        isVideo: Boolean,
        isOngoingMediaActive: Boolean
    ): Boolean {
        val hasMic = ContextCompat.checkSelfPermission(
            applicationContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val hasCam = ContextCompat.checkSelfPermission(
            applicationContext,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        val hasManageOwnCalls = ContextCompat.checkSelfPermission(
            applicationContext,
            Manifest.permission.MANAGE_OWN_CALLS
        ) == PackageManager.PERMISSION_GRANTED

        val fgsType = CallForegroundTypePolicy.resolveTypes(
            sdkInt = Build.VERSION.SDK_INT,
            isVideo = isVideo,
            hasRecordAudio = hasMic,
            hasCamera = hasCam,
            hasManageOwnCalls = hasManageOwnCalls,
            isOngoingMediaActive = isOngoingMediaActive
        )

        return try {
            ServiceCompat.startForeground(this, notificationId, notification, fgsType)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Unable to enter foreground (${e.javaClass.simpleName}); releasing service.")
            false
        }
    }

    private fun stopForegroundCompat() {
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
    }

    override fun onDestroy() {
        activeCallId = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "VybesCallService"
        const val ACTION_START_INCOMING = "com.aistudio.vybes.kxzpmr.FGS_START_INCOMING"
        const val ACTION_START_ONGOING = "com.aistudio.vybes.kxzpmr.FGS_START_ONGOING"
        const val ACTION_STOP = "com.aistudio.vybes.kxzpmr.FGS_STOP"

        const val EXTRA_CALL_ID = "call_id"
        const val EXTRA_CALLER_NAME = "caller_name"
        const val EXTRA_CALL_TYPE = "call_type"
        const val EXTRA_CALL_MODE = "call_mode"
        const val EXTRA_CONVERSATION_ID = "conversation_id"
        const val EXTRA_CALLER_ID = "caller_id"
        const val EXTRA_EXPIRES_AT_MS = "expires_at_ms"
    }
}

package com.example.call

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.model.CallMode
import com.example.data.model.CallType
import com.example.util.VybesNotificationChannels

/**
 * Abstraction for call notification rendering so unit/Robolectric tests can inspect
 * exact incoming, ongoing, missed, and cancellation operations deterministically.
 */
interface CallNotificationSink {
    fun showIncomingCall(payload: CallFcmPayload): Boolean
    fun showOngoingCall(
        callId: String,
        callerName: String,
        callType: CallType,
        conversationId: String = "",
        mode: CallMode = CallMode.DIRECT
    ): Notification?
    fun showMissedCall(callId: String, callerName: String, callType: CallType): Boolean
    fun cancelIncomingCall(callId: String)
    fun canPostNotifications(): Boolean
    fun canUseFullScreenIntent(): Boolean
}

object CallNotificationActions {
    const val ACTION_ANSWER_CALL = "com.aistudio.vybes.kxzpmr.ACTION_ANSWER_CALL"
    const val ACTION_DECLINE_CALL = "com.aistudio.vybes.kxzpmr.ACTION_DECLINE_CALL"
    const val ACTION_HANGUP_CALL = "com.aistudio.vybes.kxzpmr.ACTION_HANGUP_CALL"
    const val ACTION_DISMISS_CALL = "com.aistudio.vybes.kxzpmr.ACTION_DISMISS_CALL"

    const val EXTRA_CALL_ID = "vybes_call_id"
    const val EXTRA_CONVERSATION_ID = "vybes_call_conversation_id"
    const val EXTRA_CALL_TYPE = "vybes_call_type"
    const val EXTRA_CALL_MODE = "vybes_call_mode"
}

/**
 * Manages CallStyle incoming, ongoing, and missed call notifications using deterministic
 * IDs derived from `callId`.
 *
 * Compliance & security:
 * - Respects `POST_NOTIFICATIONS` (API 33+) and system-level notification toggles.
 * - Checks `NotificationManager.canUseFullScreenIntent()` on API 34+ before attaching
 *   full-screen intent; falls back cleanly to heads-up `CallStyle` notification when denied.
 * - Uses explicit `PendingIntent`s (`FLAG_IMMUTABLE`) containing only non-secret call IDs.
 */
class AndroidCallNotificationManager(
    private val context: Context
) : CallNotificationSink {

    private val appContext = context.applicationContext

    override fun canPostNotifications(): Boolean {
        if (!NotificationManagerCompat.from(appContext).areNotificationsEnabled()) {
            return false
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    override fun canUseFullScreenIntent(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        val nm = appContext.getSystemService(NotificationManager::class.java) ?: return false
        return nm.canUseFullScreenIntent()
    }

    fun buildIncomingNotification(payload: CallFcmPayload): Notification {
        VybesNotificationChannels.ensureCreated(appContext)
        val channelId = if (payload.callType == CallType.VIDEO) {
            VybesNotificationChannels.CHANNEL_CALLS_INCOMING_VIDEO
        } else {
            VybesNotificationChannels.CHANNEL_CALLS_INCOMING_AUDIO
        }
        val reqBase = CallFcmPayloadParser.stableNotificationId(payload.callId)
        val callerLabel = payload.callerName.ifBlank { appContext.getString(R.string.vybes_call_unknown_caller) }
        val callerPerson = Person.Builder()
            .setName(callerLabel)
            .setImportant(true)
            .build()

        val subtitle = when {
            payload.mode == CallMode.GROUP -> appContext.getString(R.string.vybes_call_incoming_group_text)
            payload.callType == CallType.VIDEO -> appContext.getString(R.string.vybes_call_incoming_video_text)
            else -> appContext.getString(R.string.vybes_call_incoming_audio_text)
        }

        val contentIntent = buildCallActivityPendingIntent(
            requestCode = reqBase,
            callId = payload.callId,
            conversationId = payload.conversationId,
            callType = payload.callType,
            mode = payload.mode,
            callerName = callerLabel,
            callerAvatarUrl = payload.callerAvatarUrl
        )
        val answerIntent = buildActionPendingIntent(reqBase + 1, CallNotificationActions.ACTION_ANSWER_CALL, payload)
        val declineIntent = buildActionPendingIntent(reqBase + 2, CallNotificationActions.ACTION_DECLINE_CALL, payload)
        val dismissIntent = buildActionPendingIntent(reqBase + 3, CallNotificationActions.ACTION_DISMISS_CALL, payload)

        val builder = NotificationCompat.Builder(appContext, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(callerLabel)
            .setContentText(subtitle)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(contentIntent)
            .setDeleteIntent(dismissIntent)
            .addPerson(callerPerson)
            .setStyle(
                NotificationCompat.CallStyle.forIncomingCall(
                    callerPerson,
                    declineIntent,
                    answerIntent
                ).setIsVideo(payload.callType == CallType.VIDEO)
            )

        // Compliant API 34+ full-screen intent gate with automatic heads-up fallback.
        if (canUseFullScreenIntent()) {
            builder.setFullScreenIntent(contentIntent, true)
        }

        return builder.build()
    }

    override fun showIncomingCall(payload: CallFcmPayload): Boolean {
        if (!canPostNotifications()) return false
        val notification = buildIncomingNotification(payload)
        val id = CallFcmPayloadParser.stableNotificationId(payload.callId)
        NotificationManagerCompat.from(appContext).notify(id, notification)
        return true
    }

    override fun showOngoingCall(
        callId: String,
        callerName: String,
        callType: CallType,
        conversationId: String,
        mode: CallMode
    ): Notification? {
        VybesNotificationChannels.ensureCreated(appContext)
        val reqBase = CallFcmPayloadParser.stableNotificationId(callId)
        val label = callerName.ifBlank { appContext.getString(R.string.vybes_call_unknown_caller) }
        val person = Person.Builder().setName(label).setImportant(true).build()
        val contentIntent = buildCallActivityPendingIntent(
            requestCode = reqBase,
            callId = callId,
            conversationId = conversationId,
            callType = callType,
            mode = mode,
            callerName = label,
            callerAvatarUrl = ""
        )
        val hangupIntent = PendingIntent.getBroadcast(
            appContext,
            reqBase + 4,
            Intent(appContext, VybesCallActionReceiver::class.java).apply {
                action = CallNotificationActions.ACTION_HANGUP_CALL
                putExtra(CallNotificationActions.EXTRA_CALL_ID, callId)
                putExtra(CallNotificationActions.EXTRA_CONVERSATION_ID, conversationId)
                putExtra(CallNotificationActions.EXTRA_CALL_TYPE, callType.wire)
                putExtra(CallNotificationActions.EXTRA_CALL_MODE, mode.wire)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(appContext, VybesNotificationChannels.CHANNEL_CALLS_ONGOING)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(label)
            .setContentText(appContext.getString(R.string.vybes_call_ongoing_text))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setOngoing(true)
            .setSilent(true)
            .setUsesChronometer(true)
            .setContentIntent(contentIntent)
            .addPerson(person)
            .setStyle(NotificationCompat.CallStyle.forOngoingCall(person, hangupIntent))
            .build()

        if (canPostNotifications()) {
            NotificationManagerCompat.from(appContext).notify(reqBase, notification)
        }
        return notification
    }

    override fun showMissedCall(callId: String, callerName: String, callType: CallType): Boolean {
        if (!canPostNotifications()) return false
        VybesNotificationChannels.ensureCreated(appContext)
        val label = callerName.ifBlank { appContext.getString(R.string.vybes_call_unknown_caller) }
        val body = if (callType == CallType.VIDEO) {
            appContext.getString(R.string.vybes_call_missed_video_text, label)
        } else {
            appContext.getString(R.string.vybes_call_missed_audio_text, label)
        }
        val missedId = CallFcmPayloadParser.missedNotificationId(callId)
        val contentIntent = buildMissedCallPendingIntent(missedId, callId, callType)

        val notification = NotificationCompat.Builder(appContext, VybesNotificationChannels.CHANNEL_CALLS_MISSED)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(appContext.getString(R.string.vybes_call_missed_title))
            .setContentText(body)
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        NotificationManagerCompat.from(appContext).notify(missedId, notification)
        return true
    }

    override fun cancelIncomingCall(callId: String) {
        val id = CallFcmPayloadParser.stableNotificationId(callId)
        NotificationManagerCompat.from(appContext).cancel(id)
    }

    private fun buildCallActivityPendingIntent(
        requestCode: Int,
        callId: String,
        conversationId: String,
        callType: CallType,
        mode: CallMode,
        callerName: String,
        callerAvatarUrl: String
    ): PendingIntent {
        val intent = CallActivity.createIncomingIntent(
            context = appContext,
            callId = callId,
            conversationId = conversationId,
            callType = callType,
            mode = mode,
            callerName = callerName,
            callerAvatarUrl = callerAvatarUrl
        )
        return PendingIntent.getActivity(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildMissedCallPendingIntent(
        requestCode: Int,
        callId: String,
        callType: CallType
    ): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("vybes_notification_type", "CALL_HISTORY")
            putExtra("vybes_notification_ref_id", callId)
            putExtra(CallNotificationActions.EXTRA_CALL_ID, callId)
            putExtra(CallNotificationActions.EXTRA_CALL_TYPE, callType.wire)
        }
        return PendingIntent.getActivity(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildActionPendingIntent(
        requestCode: Int,
        actionName: String,
        payload: CallFcmPayload
    ): PendingIntent {
        val intent = Intent(appContext, VybesCallActionReceiver::class.java).apply {
            action = actionName
            putExtra(CallNotificationActions.EXTRA_CALL_ID, payload.callId)
            putExtra(CallNotificationActions.EXTRA_CONVERSATION_ID, payload.conversationId)
            putExtra(CallNotificationActions.EXTRA_CALL_TYPE, payload.callType.wire)
            putExtra(CallNotificationActions.EXTRA_CALL_MODE, payload.mode.wire)
        }
        return PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

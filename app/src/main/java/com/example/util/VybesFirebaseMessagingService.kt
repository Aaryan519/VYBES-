package com.example.util

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.concurrent.atomic.AtomicInteger

/**
 * Handles Firebase Cloud Messaging token refreshes and incoming push payloads.
 * Strictly honors per-category preferences in `users/{uid}` while preserving
 * `SECURITY`, `TEAM_INVITE`, and `ANNOUNCEMENT` alerts. Never logs raw tokens.
 */
class VybesFirebaseMessagingService : FirebaseMessagingService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        val uid = Firebase.auth.currentUser?.uid ?: return
        serviceScope.launch {
            try {
                VybesFcmTokenManager.persistToken(applicationContext, uid, token)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to persist refreshed FCM token: ${e.javaClass.simpleName}")
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        VybesNotificationChannels.ensureCreated(applicationContext)
        val rawType = message.data["type"]
        if (com.example.call.CallFcmPayloadParser.isCallEventType(rawType)) {
            val payloadData = message.data.toMap()
            serviceScope.launch {
                try {
                    com.example.call.VybesCallRuntime
                        .coordinator(applicationContext)
                        .handleRawFcmData(payloadData)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Call FCM handling failed: ${e.javaClass.simpleName}")
                }
            }
            return
        }

        val type = VybesNotificationPreferencePolicy.normalizeType(rawType)
        val refId = message.data["refId"].orEmpty()
        val title = message.notification?.title ?: message.data["title"] ?: "VYBES"
        val body = message.notification?.body ?: message.data["body"] ?: "You have a new update on VYBES."

        serviceScope.launch {
            if (!shouldDisplayForCurrentUser(type)) return@launch
            postNotification(type, title, body, refId)
        }
    }

    private suspend fun shouldDisplayForCurrentUser(type: String): Boolean {
        if (VybesNotificationPreferencePolicy.isCritical(type)) {
            return true
        }
        val uid = Firebase.auth.currentUser?.uid
        if (uid == null) {
            return VybesNotificationPreferencePolicy.shouldDisplay(
                VybesNotificationPreferencePolicy.resolve(
                    rawType = type,
                    isAuthenticated = false,
                    prefValue = null,
                    readFailed = false
                )
            )
        }
        val prefKey = VybesNotificationPreferencePolicy.prefKeyForType(type)
            ?: return VybesNotificationPreferencePolicy.shouldDisplay(
                VybesNotificationPreferencePolicy.resolve(
                    rawType = type,
                    isAuthenticated = true,
                    prefValue = null,
                    readFailed = false
                )
            )

        return try {
            val dbId = applicationContext.getString(R.string.firestore_database_id)
            val snap = FirebaseFirestore.getInstance(dbId)
                .collection("users")
                .document(uid)
                .get()
                .await()
            val decision = VybesNotificationPreferencePolicy.resolve(
                rawType = type,
                isAuthenticated = true,
                prefValue = snap.getBoolean(prefKey),
                readFailed = false
            )
            VybesNotificationPreferencePolicy.shouldDisplay(decision)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val decision = VybesNotificationPreferencePolicy.resolve(
                rawType = type,
                isAuthenticated = true,
                prefValue = null,
                readFailed = true
            )
            Log.w(
                TAG,
                VybesNotificationPreferencePolicy.formatFailureLog(type, e.javaClass.simpleName, decision)
            )
            VybesNotificationPreferencePolicy.shouldDisplay(decision)
        }
    }

    private fun postNotification(type: String, title: String, body: String, refId: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val channelId = when (type) {
            "SECURITY", "TEAM_INVITE" -> VybesNotificationChannels.CHANNEL_SECURITY
            "ANNOUNCEMENT" -> VybesNotificationChannels.CHANNEL_ANNOUNCEMENTS
            else -> VybesNotificationChannels.CHANNEL_SOCIAL
        }

        val launchIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("vybes_notification_type", type)
            putExtra("vybes_notification_ref_id", refId)
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            nextNotificationId(),
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title.take(80))
            .setContentText(body.take(240))
            .setStyle(NotificationCompat.BigTextStyle().bigText(body.take(500)))
            .setPriority(
                if (channelId == VybesNotificationChannels.CHANNEL_ANNOUNCEMENTS) {
                    NotificationCompat.PRIORITY_DEFAULT
                } else {
                    NotificationCompat.PRIORITY_HIGH
                }
            )
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        NotificationManagerCompat.from(applicationContext).notify(nextNotificationId(), notification)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "VybesFcmService"
        private val notificationCounter = AtomicInteger(2000)
        private fun nextNotificationId(): Int = notificationCounter.incrementAndGet()
    }
}

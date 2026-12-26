package com.example.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build

/**
 * Registers VYBES notification channels matching Cloud Functions (`functions/src/services.ts`):
 * - `vybes_social`: likes, comments, follows, mentions, stories, reels, DMs, message requests
 * - `vybes_security`: security alerts & team invitations
 * - `vybes_announcements`: platform-wide announcements
 */
object VybesNotificationChannels {
    const val CHANNEL_SOCIAL = "vybes_social"
    const val CHANNEL_SECURITY = "vybes_security"
    const val CHANNEL_ANNOUNCEMENTS = "vybes_announcements"

    const val CHANNEL_CALLS_INCOMING_AUDIO = "vybes_calls_incoming_audio"
    const val CHANNEL_CALLS_INCOMING_VIDEO = "vybes_calls_incoming_video"
    const val CHANNEL_CALLS_ONGOING = "vybes_calls_ongoing"
    const val CHANNEL_CALLS_MISSED = "vybes_calls_missed"

    fun ensureCreated(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val ringtoneUri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE)
        val ringtoneAttrs = android.media.AudioAttributes.Builder()
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .build()

        val channels = listOf(
            NotificationChannel(
                CHANNEL_SOCIAL,
                "Social & Messages",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Direct messages, message requests, likes, comments, follows, and story updates."
            },
            NotificationChannel(
                CHANNEL_SECURITY,
                "Security & Team Invites",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Important account security alerts and VYBES team invitations."
            },
            NotificationChannel(
                CHANNEL_ANNOUNCEMENTS,
                "Announcements",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Official VYBES updates and platform announcements."
            },
            NotificationChannel(
                CHANNEL_CALLS_INCOMING_AUDIO,
                context.getString(com.example.R.string.vybes_call_channel_incoming_audio),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(com.example.R.string.vybes_call_channel_incoming_audio_desc)
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 800L, 400L, 800L)
                setSound(ringtoneUri, ringtoneAttrs)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            },
            NotificationChannel(
                CHANNEL_CALLS_INCOMING_VIDEO,
                context.getString(com.example.R.string.vybes_call_channel_incoming_video),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(com.example.R.string.vybes_call_channel_incoming_video_desc)
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 800L, 400L, 800L)
                setSound(ringtoneUri, ringtoneAttrs)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            },
            NotificationChannel(
                CHANNEL_CALLS_ONGOING,
                context.getString(com.example.R.string.vybes_call_channel_ongoing),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(com.example.R.string.vybes_call_channel_ongoing_desc)
                enableVibration(false)
                setSound(null, null)
            },
            NotificationChannel(
                CHANNEL_CALLS_MISSED,
                context.getString(com.example.R.string.vybes_call_channel_missed),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(com.example.R.string.vybes_call_channel_missed_desc)
                enableVibration(false)
                setSound(null, null)
            }
        )
        manager.createNotificationChannels(channels)
    }
}

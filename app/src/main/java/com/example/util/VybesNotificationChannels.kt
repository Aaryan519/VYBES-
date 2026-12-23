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

    fun ensureCreated(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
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
            }
        )
        manager.createNotificationChannels(channels)
    }
}

package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.NotificationItem
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.MidnightBlack
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonPink
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.VybesAvatar
import com.example.ui.theme.VybesEmptyState
import com.example.ui.viewmodel.SocialViewModel
import com.example.util.MediaUtils

@Composable
fun NotificationsScreen(
    socialVm: SocialViewModel,
    onOpenSettings: () -> Unit = {},
    onOpenNotification: (NotificationItem) -> Unit = {},
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val notifications by socialVm.notifications.collectAsState()
    var filter by remember { mutableStateOf("All") }

    val filtered = remember(notifications, filter) {
        when (filter) {
            "Social" -> notifications.filter { it.type in listOf("FOLLOW", "LIKE", "COMMENT", "MENTION") }
            "Stories & Reels" -> notifications.filter { it.type in listOf("STORY", "REEL") }
            "Requests" -> notifications.filter { it.type in listOf("MESSAGE", "REQUEST", "PLAYLIST") }
            else -> notifications
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MidnightBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onDismiss) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
            }
            Text("Notifications", style = MaterialTheme.typography.headlineMedium, color = TextPrimary, modifier = Modifier.weight(1f))
            IconButton(onClick = { socialVm.markAllNotificationsRead() }) {
                Icon(Icons.Rounded.DoneAll, "Mark all read", tint = SoftLavender)
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Rounded.Settings, "Notification preferences", tint = TextPrimary)
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(listOf("All", "Social", "Stories & Reels", "Requests")) { chip ->
                FilterChip(
                    selected = filter == chip,
                    onClick = { filter = chip },
                    label = { Text(chip) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ElectricPurple,
                        selectedLabelColor = TextPrimary
                    )
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (filtered.isEmpty()) {
                item {
                    VybesEmptyState(
                        Icons.Rounded.Notifications,
                        "All caught up",
                        "New followers, likes, comments, mentions, story/reel interactions, and requests appear here."
                    )
                }
            } else {
                items(filtered, key = { it.id }) { item ->
                    val typeIcon = when (item.type) {
                        "LIKE" -> Icons.Rounded.Favorite to NeonPink
                        "FOLLOW" -> Icons.Rounded.PersonAdd to NeonCyan
                        "COMMENT", "MESSAGE", "REQUEST" -> Icons.AutoMirrored.Rounded.Chat to SoftLavender
                        "MENTION" -> Icons.Rounded.AlternateEmail to ElectricPurpleBright
                        "STORY" -> Icons.Rounded.AutoAwesome to NeonCyan
                        "REEL" -> Icons.Rounded.VideoLibrary to NeonPink
                        else -> Icons.Rounded.Notifications to SoftLavender
                    }
                    LiquidGlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("notification_item_${item.id}"),
                        shape = RoundedCornerShape(16.dp),
                        borderColor = if (!item.readFlag) ElectricPurpleBright else GlassBorder,
                        onClick = {
                            if (!item.readFlag) {
                                socialVm.markNotificationRead(item.id)
                            }
                            onOpenNotification(item)
                        }
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            VybesAvatar(item.senderAvatarUrl, item.senderName, size = 42.dp, showRing = !item.readFlag)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.message, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                Text(MediaUtils.formatRelativeTime(item.createdAt), style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            }
                            Icon(typeIcon.first, item.type, tint = typeIcon.second, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

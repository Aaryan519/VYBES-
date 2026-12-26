package com.example.ui.call

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.call.CallDurationFormatter
import com.example.call.CallHistoryDataSource
import com.example.call.CallHistoryDirection
import com.example.call.CallHistoryFilter
import com.example.call.CallHistoryFormatter
import com.example.data.model.CallMode
import com.example.data.model.CallType
import com.example.data.model.PaginationLogic
import com.example.data.model.VybesCallEvent
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.MidnightBlack
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VybesAvatar
import com.example.ui.theme.VybesEmptyState
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.launch

/**
 * Dedicated owner-only Call History screen reading `/users/{uid}/call_events/{callId}`
 * with cursor-based pagination, filtering (All / Missed / Video), and privacy-safe empty/error states.
 */
@Composable
fun CallHistoryScreen(
    dataSource: CallHistoryDataSource,
    onCallBack: (conversationId: String, callType: CallType, peerName: String, peerAvatarUrl: String, mode: CallMode) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onDismiss)
    val scope = rememberCoroutineScope()

    var events by remember { mutableStateOf<List<VybesCallEvent>>(emptyList()) }
    var lastCursor by remember { mutableStateOf<DocumentSnapshot?>(null) }
    var hasMore by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var activeFilter by remember { mutableStateOf(CallHistoryFilter.ALL) }

    fun loadPage(reset: Boolean) {
        if (reset) {
            isLoading = true
            errorMessage = null
        } else {
            if (isLoadingMore || !hasMore) return
            isLoadingMore = true
        }
        scope.launch {
            val res = dataSource.fetchPage(
                pageSize = CallHistoryDataSource.DEFAULT_PAGE_SIZE,
                cursor = if (reset) null else lastCursor
            )
            res.onSuccess { page ->
                events = PaginationLogic.mergeUniquePage(
                    existing = events,
                    incoming = page.items,
                    replaceExisting = reset,
                    keySelector = { it.callId.ifBlank { it.id } }
                )
                lastCursor = page.lastCursor
                hasMore = page.hasMore
                errorMessage = null
            }.onFailure { err ->
                errorMessage = CallHistoryFormatter.safeErrorMessage(err)
            }
            isLoading = false
            isLoadingMore = false
        }
    }

    LaunchedEffect(Unit) { loadPage(reset = true) }

    val filteredEvents = remember(events, activeFilter) {
        CallHistoryFormatter.filterEvents(events, activeFilter)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MidnightBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onDismiss, modifier = Modifier.testTag("call_history_back_btn")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            Text(
                text = "Call History",
                style = MaterialTheme.typography.headlineMedium,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { loadPage(reset = true) }, modifier = Modifier.testTag("call_history_refresh_btn")) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh call history", tint = SoftLavender)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CallHistoryFilter.entries.forEach { filter ->
                val selected = activeFilter == filter
                FilterChip(
                    selected = selected,
                    onClick = { activeFilter = filter },
                    label = { Text(filter.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ElectricPurple.copy(alpha = 0.3f),
                        selectedLabelColor = SoftLavender,
                        containerColor = ElevatedGlass,
                        labelColor = TextSecondary
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = GlassBorder,
                        selectedBorderColor = ElectricPurpleBright
                    ),
                    modifier = Modifier.testTag("call_history_filter_${filter.name.lowercase()}")
                )
            }
        }

        when {
            isLoading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ElectricPurpleBright, modifier = Modifier.testTag("call_history_loading"))
            }
            errorMessage != null && events.isEmpty() -> {
                VybesEmptyState(
                    icon = Icons.Rounded.History,
                    title = "Couldn't load calls",
                    subtitle = errorMessage.orEmpty(),
                    actionLabel = "Retry",
                    onAction = { loadPage(reset = true) },
                    modifier = Modifier.testTag("call_history_error_state")
                )
            }
            filteredEvents.isEmpty() -> {
                VybesEmptyState(
                    icon = Icons.Rounded.History,
                    title = if (activeFilter == CallHistoryFilter.ALL) "No calls yet" else "No ${activeFilter.label.lowercase()} calls",
                    subtitle = "Your incoming, outgoing, and missed calls stay private to your account.",
                    modifier = Modifier.testTag("call_history_empty_state")
                )
            }
            else -> LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("call_history_list"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filteredEvents, key = { it.callId.ifBlank { it.id } }) { event ->
                    CallHistoryRow(
                        event = event,
                        onCallBack = {
                            if (event.conversationId.isNotBlank()) {
                                onCallBack(
                                    event.conversationId,
                                    event.parsedType(),
                                    event.peerName,
                                    event.peerAvatarUrl,
                                    event.parsedMode()
                                )
                            }
                        }
                    )
                }

                if (hasMore) {
                    item(key = "call_history_load_more") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isLoadingMore) {
                                CircularProgressIndicator(
                                    color = ElectricPurpleBright,
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                TextButton(
                                    onClick = { loadPage(reset = false) },
                                    modifier = Modifier.testTag("call_history_load_more_btn")
                                ) {
                                    Text("Load more calls", color = SoftLavender)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CallHistoryRow(
    event: VybesCallEvent,
    onCallBack: () -> Unit
) {
    val direction = CallHistoryFormatter.classify(event)
    val isVideo = event.parsedType() == CallType.VIDEO
    val (dirIcon, tint) = when (direction) {
        CallHistoryDirection.MISSED -> Icons.AutoMirrored.Rounded.CallMissed to CoralError
        CallHistoryDirection.DECLINED -> Icons.Rounded.CallEnd to CoralError
        CallHistoryDirection.OUTGOING -> Icons.AutoMirrored.Rounded.CallMade to NeonCyan
        CallHistoryDirection.INCOMING -> Icons.AutoMirrored.Rounded.CallReceived to EmeraldLive
    }
    val statusText = CallHistoryFormatter.statusLabel(event)
    val timestamp = CallHistoryFormatter.formatTimestamp(event.eventAtMs)
    val durationText = if (event.durationSec > 0L) CallDurationFormatter.formatSeconds(event.durationSec) else null

    LiquidGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("call_history_item_${event.callId.ifBlank { event.id }}"),
        shape = RoundedCornerShape(18.dp),
        borderColor = if (direction == CallHistoryDirection.MISSED) CoralError.copy(alpha = 0.35f) else GlassBorder
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            VybesAvatar(
                imageUrl = event.peerAvatarUrl.ifBlank { null },
                displayName = event.peerName.ifBlank { "VYBES User" },
                size = 46.dp,
                showRing = event.parsedMode() == CallMode.GROUP
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = event.peerName.ifBlank { "VYBES User" },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (direction == CallHistoryDirection.MISSED) CoralError else TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(dirIcon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
                    Text(
                        text = buildString {
                            append(statusText)
                            if (durationText != null) append(" • $durationText")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (timestamp.isNotBlank()) {
                    Text(timestamp, style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
            }
            if (event.conversationId.isNotBlank()) {
                IconButton(
                    onClick = onCallBack,
                    modifier = Modifier.testTag("call_history_callback_${event.callId.ifBlank { event.id }}")
                ) {
                    Icon(
                        imageVector = if (isVideo) Icons.Rounded.Videocam else Icons.Rounded.Call,
                        contentDescription = if (isVideo) "Call back with video" else "Call back",
                        tint = if (isVideo) NeonCyan else SoftLavender
                    )
                }
            }
        }
    }
}

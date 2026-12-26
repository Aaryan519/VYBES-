package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults.SecondaryIndicator
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.model.PostDraft
import com.example.data.model.ScheduledPost
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DraftsAndScheduledSheet(
    drafts: List<PostDraft>,
    scheduledPosts: List<ScheduledPost>,
    onResumeDraft: (PostDraft) -> Unit,
    onDeleteDraft: (PostDraft) -> Unit,
    onCancelScheduled: (ScheduledPost) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val formatter = remember { SimpleDateFormat("MMM d, h:mm a", Locale.US) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(460.dp)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Text("Drafts & Scheduled", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            Spacer(Modifier.height(8.dp))
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = Color.Transparent,
                contentColor = TextPrimary,
                indicator = { positions ->
                    SecondaryIndicator(Modifier.tabIndicatorOffset(positions[selectedTab]), color = ElectricPurpleBright)
                },
                divider = {}
            ) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Drafts (${drafts.size})") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Scheduled (${scheduledPosts.size})") })
            }
            Spacer(Modifier.height(10.dp))

            if (selectedTab == 0) {
                if (drafts.isEmpty()) {
                    Text("No saved drafts yet. Save unfinished posts, reels, or stories to resume later.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(drafts, key = { it.id }) { draft ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = ElevatedGlass,
                                border = BorderStroke(1.dp, GlassBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(ObsidianSurface)) {
                                        val thumb = draft.mediaUrls.firstOrNull().orEmpty()
                                        if (thumb.isNotBlank()) AsyncImage(thumb, "Draft preview", contentScale = ContentScale.Crop, modifier = Modifier.size(48.dp))
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(draft.mode, style = MaterialTheme.typography.labelSmall, color = NeonCyan)
                                        Text(draft.caption.ifBlank { "Untitled draft" }, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${draft.mediaUrls.size} media item(s)", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                    }
                                    IconButton(onClick = { onResumeDraft(draft); onDismiss() }) {
                                        Icon(Icons.Rounded.Edit, "Resume draft", tint = NeonCyan)
                                    }
                                    IconButton(onClick = { onDeleteDraft(draft) }) {
                                        Icon(Icons.Rounded.DeleteOutline, "Delete draft", tint = CoralError)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AmberWarning.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Schedule, null, tint = AmberWarning, modifier = Modifier.size(18.dp))
                        Text(
                            "Scheduled posts stay private until Cloud Functions scheduler is deployed in production.",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (scheduledPosts.isEmpty()) {
                    Text("No scheduled posts queued.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(scheduledPosts, key = { it.id }) { item ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = ElevatedGlass,
                                border = BorderStroke(1.dp, GlassBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "${item.status} • ${formatter.format(Date(item.scheduledForMs))}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = when (item.status) {
                                                "PUBLISHED" -> NeonCyan
                                                "FAILED" -> CoralError
                                                "CANCELLED" -> TextMuted
                                                else -> SoftLavender
                                            }
                                        )
                                        Text(item.caption.ifBlank { "Scheduled post" }, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (item.failureReason.isNotBlank()) {
                                            Text(item.failureReason, style = MaterialTheme.typography.labelSmall, color = CoralError, maxLines = 1)
                                        }
                                    }
                                    if (item.status in setOf("SCHEDULED", "FAILED")) {
                                        TextButton(onClick = { onCancelScheduled(item) }) {
                                            Text("Cancel", color = CoralError)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

package com.example.ui.screens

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.CreatorInsightWindow
import com.example.data.model.CreatorInsightsSummary
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.MidnightBlack
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VybesEmptyState
import com.example.ui.viewmodel.SocialViewModel
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun CreatorInsightsScreen(
    socialVm: SocialViewModel,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val scope = rememberCoroutineScope()
    val myProfile by socialVm.myProfile.collectAsState()
    var window by remember { mutableStateOf(CreatorInsightWindow.DAYS_30) }
    var summary by remember { mutableStateOf<CreatorInsightsSummary?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun refresh(selectedWindow: CreatorInsightWindow) {
        isLoading = true
        errorMsg = null
        scope.launch {
            socialVm.phase24.loadCreatorInsights(
                window = selectedWindow,
                followerCount = myProfile?.followersCount ?: 0L
            ).onSuccess {
                summary = it
                isLoading = false
            }.onFailure { err ->
                errorMsg = err.localizedMessage ?: "Couldn't load creator insights."
                isLoading = false
            }
        }
    }

    LaunchedEffect(window, myProfile?.followersCount) {
        refresh(window)
    }

    Column(
        modifier = Modifier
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
            IconButton(onClick = onDismiss, modifier = Modifier.testTag("insights_back_btn")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Creator Insights", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Text("Owner-only • Real stored metrics", style = MaterialTheme.typography.labelSmall, color = SoftLavender)
            }
            IconButton(onClick = { refresh(window) }) {
                Icon(Icons.Rounded.Refresh, "Refresh insights", tint = SoftLavender)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CreatorInsightWindow.entries.forEach { w ->
                FilterChip(
                    selected = window == w,
                    onClick = { window = w },
                    label = { Text(w.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ElectricPurple,
                        selectedLabelColor = TextPrimary
                    ),
                    modifier = Modifier.testTag("insights_window_${w.name}")
                )
            }
        }

        when {
            isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ElectricPurpleBright)
            }
            errorMsg != null -> VybesEmptyState(Icons.Rounded.BarChart, "Couldn't load insights", errorMsg!!)
            summary == null || (summary!!.postsCount == 0 && summary!!.reelsCount == 0 && summary!!.storiesCount == 0) -> {
                VybesEmptyState(
                    Icons.Rounded.BarChart,
                    "No activity in this window",
                    "Publish posts, reels, or stories to measure real engagement for ${window.label}."
                )
            }
            else -> {
                val s = summary!!
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        LiquidGlassCard(shape = RoundedCornerShape(18.dp), borderColor = NeonCyan.copy(alpha = 0.45f)) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Engagement Overview (${s.window.label})", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                Text(
                                    text = s.engagementRatePercent?.let {
                                        "${String.format(Locale.US, "%.1f", it)}% engagement rate"
                                    } ?: "Rate unavailable (no recorded views or followers yet)",
                                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                    color = NeonCyan
                                )
                                Text(
                                    "${s.totalEngagements} total engagements across ${s.postsCount} posts, ${s.reelsCount} reels, and ${s.storiesCount} stories.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }

                    item {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            InsightStatCard("Reel Views", s.reelViews.toString(), "Server-counted", Modifier.weight(1f))
                            InsightStatCard("Story Views", s.storyViews.toString(), "Unique viewers", Modifier.weight(1f))
                        }
                    }

                    item {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            InsightStatCard("Likes", (s.postLikes + s.reelLikes).toString(), "Posts + Reels", Modifier.weight(1f))
                            InsightStatCard("Comments", (s.postComments + s.reelComments).toString(), "Posts + Reels", Modifier.weight(1f))
                        }
                    }

                    item {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            InsightStatCard("Reel Saves", s.reelSaves.toString(), "Bookmarks", Modifier.weight(1f))
                            InsightStatCard(
                                title = "Followers",
                                value = s.followerCount.toString(),
                                subtitle = s.followerGrowthDelta?.let {
                                    val prefix = if (it >= 0) "+" else ""
                                    "$prefix$it in ${s.window.label}"
                                } ?: "Growth needs ≥2 daily snapshots",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = ElevatedGlass,
                            border = BorderStroke(1.dp, GlassBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Snapshot-Backed Metrics", style = MaterialTheme.typography.titleSmall, color = SoftLavender)
                                InsightRow("Post Reach (unique)", s.postReach?.toString() ?: "Unavailable yet")
                                InsightRow("Post Impressions (total)", s.postImpressions?.toString() ?: "Unavailable yet")
                                InsightRow("Shares", s.sharesCount?.toString() ?: "Unavailable yet")
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "VYBES never fabricates historical analytics. Reach, impressions, shares, and follower growth populate once server-side daily aggregation snapshots are deployed.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InsightStatCard(
    title: String,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    LiquidGlassCard(modifier = modifier, shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = SoftLavender)
            Text(value, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = TextMuted)
        }
    }
}

@Composable
private fun InsightRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        Text(value, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = TextPrimary)
    }
}

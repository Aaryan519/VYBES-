package com.example.ui.admin

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.AdminDashboardStats
import com.example.data.model.DailyMetricPoint
import com.example.data.model.MusicCurationConfig
import com.example.ui.components.vybesTextFieldColors
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.vybesmusic.model.MusicMood

private val AllRecommendationSectionTitles = listOf(
    "Made for You",
    "Recommended for You",
    "Because You Listened To",
    "Your Daily Mix",
    "Discover New Music",
    "Similar Artists",
    "Trending in Your Taste",
    "Recently Played",
    "Your Favourite Genres",
    "Songs You Might Like"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdminMusicSection(
    curation: MusicCurationConfig,
    canManage: Boolean,
    onSave: (MusicCurationConfig) -> Unit
) {
    var bannerTitle by remember(curation) { mutableStateOf(curation.promoBannerTitle) }
    var bannerSubtitle by remember(curation) { mutableStateOf(curation.promoBannerSubtitle) }
    var artistsCsv by remember(curation) { mutableStateOf(curation.featuredArtists.joinToString(", ")) }
    var genresCsv by remember(curation) { mutableStateOf(curation.featuredGenres.joinToString(", ")) }
    var selectedMoods by remember(curation) { mutableStateOf(curation.featuredMoods.toSet()) }
    var enabledSections by remember(curation) { mutableStateOf(curation.enabledSections.toSet()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            LiquidGlassCard(shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Live VYBES Music Curation", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                    Text("Changes written to music_curation/global update the VYBES Music discovery banner, featured artists, moods, genres, and enabled shelves in real time.", style = MaterialTheme.typography.bodySmall, color = TextMuted)

                    OutlinedTextField(bannerTitle, { bannerTitle = it }, enabled = canManage, label = { Text("Promo Banner Title") }, singleLine = true, colors = vybesTextFieldColors(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(bannerSubtitle, { bannerSubtitle = it }, enabled = canManage, label = { Text("Promo Banner Subtitle") }, colors = vybesTextFieldColors(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(artistsCsv, { artistsCsv = it }, enabled = canManage, label = { Text("Featured Artists (comma-separated)") }, colors = vybesTextFieldColors(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(genresCsv, { genresCsv = it }, enabled = canManage, label = { Text("Featured Genres (comma-separated)") }, colors = vybesTextFieldColors(), modifier = Modifier.fillMaxWidth())

                    Text("Featured Moods (${selectedMoods.size}/12)", style = MaterialTheme.typography.labelMedium, color = SoftLavender)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        MusicMood.entries.forEach { mood ->
                            val active = mood.label in selectedMoods
                            FilterChip(
                                selected = active,
                                onClick = {
                                    if (!canManage) return@FilterChip
                                    selectedMoods = if (active) selectedMoods - mood.label else selectedMoods + mood.label
                                },
                                label = { Text("${mood.emoji} ${mood.label}", style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ElectricPurple, selectedLabelColor = TextPrimary),
                                modifier = Modifier.height(48.dp)
                            )
                        }
                    }

                    Text("Enabled Recommendation Sections (${enabledSections.size}/10)", style = MaterialTheme.typography.labelMedium, color = SoftLavender)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        AllRecommendationSectionTitles.forEach { section ->
                            val active = section in enabledSections
                            FilterChip(
                                selected = active,
                                onClick = {
                                    if (!canManage) return@FilterChip
                                    enabledSections = if (active) enabledSections - section else enabledSections + section
                                },
                                label = { Text(section, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = NeonCyan.copy(alpha = 0.28f), selectedLabelColor = TextPrimary),
                                modifier = Modifier.height(48.dp)
                            )
                        }
                    }

                    if (canManage) {
                        Button(
                            onClick = {
                                onSave(
                                    curation.copy(
                                        promoBannerTitle = bannerTitle,
                                        promoBannerSubtitle = bannerSubtitle,
                                        featuredArtists = artistsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() },
                                        featuredGenres = genresCsv.split(",").map { it.trim() }.filter { it.isNotBlank() },
                                        featuredMoods = selectedMoods.toList(),
                                        enabledSections = enabledSections.toList()
                                    )
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("admin_save_music_curation_btn")
                        ) { Text("Publish Music Curation") }
                    }
                }
            }
        }
    }
}

@Composable
fun AdminAnalyticsSection(
    stats: AdminDashboardStats,
    curation: MusicCurationConfig,
    seriesProvider: (Int) -> List<DailyMetricPoint>
) {
    var rangeDays by remember { mutableIntStateOf(7) }
    val series = remember(rangeDays, stats) { seriesProvider(rangeDays) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(7, 30, 90).forEach { d ->
                    FilterChip(
                        selected = rangeDays == d,
                        onClick = { rangeDays = d },
                        label = { Text("${d}D") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ElectricPurple, selectedLabelColor = TextPrimary),
                        modifier = Modifier.height(48.dp).testTag("admin_analytics_${d}d")
                    )
                }
            }
        }

        item {
            AnalyticsBarChartCard(
                title = "User Registrations (${rangeDays}D)",
                subtitle = "Total: ${stats.totalUsers} • New (7d): ${stats.newRegistrations7d}",
                labels = series.map { it.label },
                values = series.map { it.registrations },
                barColor = ElectricPurple
            )
        }
        item {
            AnalyticsBarChartCard(
                title = "Content Engagement (${rangeDays}D)",
                subtitle = "Posts + Reels published per day",
                labels = series.map { it.label },
                values = series.map { it.engagement },
                barColor = NeonCyan
            )
        }
        item {
            AnalyticsBarChartCard(
                title = "Music Plays Estimate (${rangeDays}D)",
                subtitle = "Derived from track-attached posts & reels (full play telemetry needs server aggregation)",
                labels = series.map { it.label },
                values = series.map { it.musicPlays },
                barColor = EmeraldLive
            )
        }
        item {
            LiquidGlassCard(shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Top Configured Moods & Artists", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                    Text("Moods: ${curation.featuredMoods.joinToString(", ")}", style = MaterialTheme.typography.bodySmall, color = SoftLavender)
                    Text("Artists: ${curation.featuredArtists.joinToString(", ")}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    Text("Report queue health: ${stats.pendingReports} open • ${stats.openSupportTickets} support tickets", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
            }
        }
    }
}

@Composable
private fun AnalyticsBarChartCard(
    title: String,
    subtitle: String,
    labels: List<String>,
    values: List<Int>,
    barColor: Color
) {
    val maxVal = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    val totalSum = values.sum()
    LiquidGlassCard(shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
                Spacer(Modifier.width(8.dp))
                Text(totalSum.toString(), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = barColor)
            }
            Canvas(modifier = Modifier.fillMaxWidth().height(120.dp)) {
                val count = values.size.coerceAtLeast(1)
                val gap = if (count > 20) 2.dp.toPx() else 6.dp.toPx()
                val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2.dp.toPx())
                val baseline = size.height - 6.dp.toPx()
                drawLine(
                    color = Color.White.copy(alpha = 0.14f),
                    start = Offset(0f, baseline),
                    end = Offset(size.width, baseline),
                    strokeWidth = 1.dp.toPx()
                )
                values.forEachIndexed { idx, v ->
                    val ratio = (v.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                    val h = (baseline - 8.dp.toPx()) * ratio
                    val x = idx * (barW + gap)
                    val y = baseline - h.coerceAtLeast(3.dp.toPx())
                    drawRoundRect(
                        color = if (v > 0) barColor else barColor.copy(alpha = 0.18f),
                        topLeft = Offset(x, y),
                        size = Size(barW, baseline - y),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                    )
                }
            }
            if (labels.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(labels.first(), style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Text(labels[labels.size / 2], style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Text(labels.last(), style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
            }
        }
    }
}

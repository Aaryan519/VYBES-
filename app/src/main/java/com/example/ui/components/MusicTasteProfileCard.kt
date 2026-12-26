package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.MusicTasteErrorKind
import com.example.ui.viewmodel.MusicTasteUiState

/**
 * Displays the user's server-computed music taste profile (`refreshMusicRecommendations` callable).
 * Shows real loading, success, privacy-paused, and error states without fabricating recommendations
 * or claiming success when the backend fails or is unavailable.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MusicTasteProfileCard(
    state: MusicTasteUiState,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isRefreshing = state is MusicTasteUiState.Loading

    LiquidGlassCard(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("music_taste_profile_card")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ElectricPurple.copy(alpha = 0.22f),
                    border = BorderStroke(1.dp, ElectricPurple.copy(alpha = 0.45f)),
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = SoftLavender,
                        modifier = Modifier.padding(9.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Your Taste Profile",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = "Synced from your listening activity",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
                FilledTonalButton(
                    onClick = onRefresh,
                    enabled = !isRefreshing,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = ElectricPurple.copy(alpha = 0.28f),
                        contentColor = TextPrimary,
                        disabledContainerColor = ElevatedGlass,
                        disabledContentColor = TextMuted
                    ),
                    modifier = Modifier.testTag("music_refresh_taste_button")
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = SoftLavender
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Refreshing", style = MaterialTheme.typography.labelLarge)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh music recommendations",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (state is MusicTasteUiState.Error) "Retry" else "Refresh",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            AnimatedContent(targetState = state, label = "music_taste_state") { current ->
                when (current) {
                    MusicTasteUiState.Idle -> {
                        Text(
                            text = "Tap Refresh to compute your top artists and genres from your recent plays.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.testTag("music_taste_status_text")
                        )
                    }

                    MusicTasteUiState.Loading -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.testTag("music_taste_status_text")
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = NeonCyan
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "Analyzing your listening signals…",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }

                    MusicTasteUiState.PrivacyPaused -> {
                        TasteNoticeRow(
                            icon = Icons.Rounded.PauseCircleOutline,
                            tint = AmberWarning,
                            text = "Personalized recommendations are paused in your privacy settings.",
                            modifier = Modifier.testTag("music_taste_status_text")
                        )
                    }

                    is MusicTasteUiState.Error -> {
                        val (icon, tint) = when (current.kind) {
                            MusicTasteErrorKind.BACKEND_UNAVAILABLE -> Icons.Rounded.CloudOff to AmberWarning
                            MusicTasteErrorKind.PERMISSION_DENIED,
                            MusicTasteErrorKind.UNAUTHENTICATED -> Icons.Rounded.Lock to CoralError
                            MusicTasteErrorKind.NETWORK_FAILURE -> Icons.Rounded.WifiOff to AmberWarning
                            MusicTasteErrorKind.GENERIC -> Icons.Rounded.ErrorOutline to CoralError
                        }
                        TasteNoticeRow(
                            icon = icon,
                            tint = tint,
                            text = current.message,
                            modifier = Modifier.testTag("music_taste_status_text")
                        )
                    }

                    is MusicTasteUiState.Success -> {
                        val artists = current.summary.topArtists
                        val genres = current.summary.topGenres
                        if (artists.isEmpty() && genres.isEmpty()) {
                            Text(
                                text = "Taste profile refreshed, but there aren't enough listening signals yet. Play a few tracks and try again.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                modifier = Modifier.testTag("music_taste_status_text")
                            )
                        } else {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.testTag("music_taste_status_text")
                            ) {
                                Text(
                                    text = "Updated from your VYBES listening history",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldLive
                                )
                                if (artists.isNotEmpty()) {
                                    Text(
                                        text = "Top Artists",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextSecondary
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        artists.forEach { artist ->
                                            TastePill(text = artist, accent = SoftLavender)
                                        }
                                    }
                                }
                                if (genres.isNotEmpty()) {
                                    Text(
                                        text = "Top Genres",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextSecondary
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        genres.forEach { genre ->
                                            TastePill(text = genre, accent = NeonCyan)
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

@Composable
private fun TasteNoticeRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    text: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = tint.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary
            )
        }
    }
}

@Composable
private fun TastePill(
    text: String,
    accent: Color
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, GlassBorder)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = accent,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

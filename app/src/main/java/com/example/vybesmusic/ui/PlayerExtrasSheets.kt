package com.example.vybesmusic.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.vybesmusic.model.EqPreset
import com.example.vybesmusic.model.LocalPlaylist
import com.example.vybesmusic.model.MusicFontOption
import com.example.vybesmusic.model.MusicPreferences
import com.example.vybesmusic.model.MusicTrack
import com.example.vybesmusic.model.SleepTimerOption
import com.example.vybesmusic.model.formatMusicTime
import com.example.vybesmusic.model.formatStorageSize
import com.example.vybesmusic.theme.GlassChip
import com.example.vybesmusic.theme.LocalLiquidGlass
import com.example.vybesmusic.theme.MusicBrandColors
import com.example.vybesmusic.theme.TrackArtworkThumb
import com.example.vybesmusic.theme.fontPairFor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsAppearanceSheet(
    preferences: MusicPreferences,
    offlineTrackCount: Int,
    offlineTotalBytes: Long,
    onSetDarkMode: (Boolean) -> Unit,
    onSetFontOption: (MusicFontOption) -> Unit,
    onSetAutoplayRadio: (Boolean) -> Unit,
    onResetHistory: () -> Unit,
    onDismiss: () -> Unit
) {
    val glass = LocalLiquidGlass.current
    var showResetConfirm by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = glass.elevatedSurface,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.vybes_music_settings_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = glass.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.vybes_music_cd_clear), tint = glass.textSecondary)
                }
            }

            // Dark / Light Mode toggle
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = glass.glassLow,
                border = BorderStroke(0.8.dp, glass.borderStroke)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (preferences.darkMode) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                        null,
                        tint = MusicBrandColors.ElectricCyan
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.vybes_music_dark_mode), style = MaterialTheme.typography.titleSmall, color = glass.textPrimary)
                        Text(if (preferences.darkMode) "Obsidian Deep" else "Mist Light", style = MaterialTheme.typography.bodySmall, color = glass.textSecondary)
                    }
                    Switch(
                        checked = preferences.darkMode,
                        onCheckedChange = onSetDarkMode,
                        colors = SwitchDefaults.colors(checkedTrackColor = MusicBrandColors.PrismViolet),
                        modifier = Modifier.testTag("music_settings_dark_toggle")
                    )
                }
            }

            // Endless Autoplay toggle
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = glass.glassLow,
                border = BorderStroke(0.8.dp, glass.borderStroke)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.vybes_music_autoplay_radio), style = MaterialTheme.typography.titleSmall, color = glass.textPrimary)
                        Text("Automatically queue related full tracks", style = MaterialTheme.typography.bodySmall, color = glass.textSecondary)
                    }
                    Switch(
                        checked = preferences.autoplayRadio,
                        onCheckedChange = onSetAutoplayRadio,
                        colors = SwitchDefaults.colors(checkedTrackColor = MusicBrandColors.EmeraldMint),
                        modifier = Modifier.testTag("music_settings_autoplay_toggle")
                    )
                }
            }

            // Offline Storage summary
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = glass.glassLow,
                border = BorderStroke(0.8.dp, glass.borderStroke)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Storage, null, tint = MusicBrandColors.EmeraldMint)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.vybes_music_offline_storage), style = MaterialTheme.typography.titleSmall, color = glass.textPrimary)
                        Text(
                            "$offlineTrackCount encrypted tracks • ${formatStorageSize(offlineTotalBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.textSecondary
                        )
                    }
                }
            }

            // 13-font Typography Switcher
            Text(stringResource(R.string.vybes_music_font_style), style = MaterialTheme.typography.titleMedium, color = glass.textPrimary)
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(MusicFontOption.entries) { fontOpt ->
                    val selected = preferences.fontOption == fontOpt
                    val previewFamily = fontPairFor(fontOpt).first
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) glass.accentPrimary.copy(alpha = 0.22f) else glass.glassLow,
                        border = BorderStroke(
                            width = if (selected) 1.2.dp else 0.7.dp,
                            color = if (selected) glass.accentPrimary else glass.borderStroke
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSetFontOption(fontOpt) }
                            .testTag("music_font_${fontOpt.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = fontOpt.displayName,
                                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = previewFamily),
                                    color = glass.textPrimary
                                )
                                Text(fontOpt.subtitle, style = MaterialTheme.typography.bodySmall, color = glass.textTertiary)
                            }
                            if (selected) {
                                Icon(Icons.Rounded.Check, "Selected", tint = glass.accentPrimary)
                            }
                        }
                    }
                }
            }

            TextButton(
                onClick = { showResetConfirm = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("music_settings_reset_history")
            ) {
                Icon(Icons.Rounded.DeleteForever, null, tint = MusicBrandColors.CoralAlert, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.vybes_music_reset_history), color = MusicBrandColors.CoralAlert, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = glass.elevatedSurface,
            title = { Text("Reset local history?", color = glass.textPrimary) },
            text = { Text("This clears your local listening history and refreshes recommendations.", color = glass.textSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        showResetConfirm = false
                        onResetHistory()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MusicBrandColors.CoralAlert)
                ) { Text("Reset") }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text("Cancel", color = glass.textSecondary) }
            }
        )
    }
}

@Composable
fun AudioEffectsDialog(
    currentPreset: EqPreset,
    bassBoostStrength: Int,
    playbackSpeed: Float,
    onSelectPreset: (EqPreset) -> Unit,
    onChangeBassBoost: (Int) -> Unit,
    onChangeSpeed: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    val glass = LocalLiquidGlass.current
    val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = glass.elevatedSurface,
        icon = { Icon(Icons.Rounded.Equalizer, null, tint = MusicBrandColors.ElectricCyan) },
        title = { Text(stringResource(R.string.vybes_music_audio_effects), color = glass.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Equalizer Presets", style = MaterialTheme.typography.titleSmall, color = glass.textSecondary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(EqPreset.entries) { preset ->
                        GlassChip(
                            label = preset.label,
                            selected = currentPreset == preset,
                            onClick = { onSelectPreset(preset) },
                            modifier = Modifier.testTag("music_eq_${preset.name.lowercase()}")
                        )
                    }
                }

                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Bass Boost", style = MaterialTheme.typography.titleSmall, color = glass.textSecondary)
                        Text("$bassBoostStrength / 1000", style = MaterialTheme.typography.labelMedium, color = glass.textPrimary)
                    }
                    Slider(
                        value = bassBoostStrength.toFloat(),
                        onValueChange = { onChangeBassBoost(it.toInt()) },
                        valueRange = 0f..1000f,
                        colors = SliderDefaults.colors(
                            thumbColor = MusicBrandColors.ElectricCyan,
                            activeTrackColor = MusicBrandColors.ElectricCyan
                        ),
                        modifier = Modifier.testTag("music_bass_boost_slider")
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Playback Speed", style = MaterialTheme.typography.titleSmall, color = glass.textSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        speeds.forEach { spd ->
                            val label = if (spd == 1.0f) "1.0x" else "${spd}x"
                            GlassChip(
                                label = label,
                                selected = playbackSpeed == spd,
                                onClick = { onChangeSpeed(spd) },
                                modifier = Modifier.testTag("music_speed_${spd}")
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = glass.activePillBg, contentColor = glass.activePillText)
            ) { Text("Done") }
        }
    )
}

@Composable
fun SleepTimerDialog(
    currentOption: SleepTimerOption,
    remainingMs: Long,
    onSelect: (SleepTimerOption) -> Unit,
    onDismiss: () -> Unit
) {
    val glass = LocalLiquidGlass.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = glass.elevatedSurface,
        icon = { Icon(Icons.Rounded.Timer, null, tint = MusicBrandColors.PrismViolet) },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.vybes_music_sleep_timer), color = glass.textPrimary)
                if (currentOption != SleepTimerOption.OFF && remainingMs > 0L) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MusicBrandColors.PrismViolet.copy(alpha = 0.25f))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(formatMusicTime(remainingMs), style = MaterialTheme.typography.labelSmall, color = MusicBrandColors.PrismViolet)
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SleepTimerOption.entries.forEach { option ->
                    val selected = currentOption == option
                    Surface(
                        onClick = {
                            onSelect(option)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) glass.accentPrimary.copy(alpha = 0.24f) else glass.glassLow,
                        border = BorderStroke(0.8.dp, if (selected) glass.accentPrimary else glass.borderStroke),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(option.label, style = MaterialTheme.typography.bodyLarge, color = glass.textPrimary, modifier = Modifier.weight(1f))
                            if (selected) Icon(Icons.Rounded.Check, null, tint = glass.accentPrimary)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = glass.textSecondary) }
        }
    )
}

@Composable
fun AddToLocalPlaylistDialog(
    track: MusicTrack,
    playlists: List<LocalPlaylist>,
    onAddToExisting: (LocalPlaylist) -> Unit,
    onCreateAndAdd: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val glass = LocalLiquidGlass.current
    var newTitle by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = glass.elevatedSurface,
        title = { Text(stringResource(R.string.vybes_music_add_to_playlist), color = glass.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TrackArtworkThumb(track.artworkUrl, track.title, size = 40.dp, cornerRadius = 8.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(track.title, style = MaterialTheme.typography.titleSmall, color = glass.textPrimary, maxLines = 1)
                        Text(track.artist, style = MaterialTheme.typography.bodySmall, color = glass.textSecondary, maxLines = 1)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        placeholder = { Text("New playlist name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            if (newTitle.isNotBlank()) {
                                onCreateAndAdd(newTitle.trim())
                                onDismiss()
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Add, "Create and add", tint = MusicBrandColors.RedPlay)
                    }
                }
                if (playlists.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 180.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(playlists, key = { it.id }) { pl ->
                            Surface(
                                onClick = {
                                    onAddToExisting(pl)
                                    onDismiss()
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = glass.glassLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(pl.title, style = MaterialTheme.typography.titleSmall, color = glass.textPrimary, modifier = Modifier.weight(1f))
                                    Text("${pl.tracks.size}", style = MaterialTheme.typography.labelSmall, color = glass.textTertiary)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = glass.textSecondary) }
        }
    )
}

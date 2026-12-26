package com.example.ui.components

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Poll
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.QuestionAnswer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.Phase24Logic
import com.example.data.model.StorySticker
import com.example.data.model.StoryStickerResponse
import com.example.data.model.StoryStickerStats
import com.example.data.model.StoryStickerType
import com.example.data.model.VybesTrack
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.UUID

/**
 * Renders persisted, interactive Story stickers (Poll, Question, Emoji Reaction, Quiz, Music).
 * Only eligible non-owner viewers on active stories can submit a single response per sticker.
 */
@Composable
fun StoryStickersOverlay(
    stickers: List<StorySticker>,
    isOwner: Boolean,
    isExpired: Boolean,
    myResponses: Map<String, StoryStickerResponse>,
    statsBySticker: Map<String, StoryStickerStats>,
    onSubmitOption: (sticker: StorySticker, optionIndex: Int) -> Unit,
    onSubmitQuestion: (sticker: StorySticker, answer: String) -> Unit,
    onSubmitEmoji: (sticker: StorySticker, emoji: String) -> Unit,
    onPlayMusicTrack: (VybesTrack) -> Unit,
    modifier: Modifier = Modifier
) {
    if (stickers.isEmpty()) return
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        stickers.forEach { sticker ->
            val myResp = myResponses[sticker.id]
            val stats = statsBySticker[sticker.id]
            val canInteract = !isOwner && !isExpired && myResp == null
            when (StoryStickerType.fromWire(sticker.type)) {
                StoryStickerType.POLL, StoryStickerType.QUIZ -> {
                    val isQuiz = sticker.type == StoryStickerType.QUIZ.wire
                    val percentages = Phase24Logic.computePollPercentages(
                        sticker.options.size,
                        stats?.optionCounts.orEmpty()
                    )
                    val revealStats = isOwner || myResp != null
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xCC12111F),
                        border = BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(
                                    if (isQuiz) Icons.Rounded.Quiz else Icons.Rounded.Poll,
                                    null,
                                    tint = NeonCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    sticker.prompt,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                            }
                            sticker.options.forEachIndexed { idx, opt ->
                                val picked = myResp?.selectedOptionIndex == idx
                                val isCorrect = isQuiz && idx == sticker.correctOptionIndex
                                val pct = ((percentages.getOrNull(idx) ?: 0f) * 100f).toInt()
                                val barColor = when {
                                    revealStats && isQuiz && isCorrect -> Color(0xFF16A34A)
                                    revealStats && isQuiz && picked && !isCorrect -> CoralError
                                    picked -> ElectricPurpleBright
                                    else -> ElevatedGlass
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0x661F1E33))
                                        .clickable(enabled = canInteract) { onSubmitOption(sticker, idx) }
                                        .testTag("sticker_opt_${sticker.id}_$idx")
                                ) {
                                    if (revealStats) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth((percentages.getOrNull(idx) ?: 0f).coerceIn(0f, 1f))
                                                .height(38.dp)
                                                .background(barColor.copy(alpha = 0.55f))
                                        )
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(opt, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, modifier = Modifier.weight(1f))
                                        if (revealStats) {
                                            Text(
                                                text = if (isQuiz && isCorrect) "✓ $pct%" else "$pct%",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = if (isQuiz && isCorrect) Color(0xFF4ADE80) else SoftLavender
                                            )
                                        }
                                    }
                                }
                            }
                            if (stats != null && revealStats) {
                                Text(
                                    "${stats.totalResponses} vote${if (stats.totalResponses == 1L) "" else "s"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            } else if (isExpired) {
                                Text("Sticker closed (story expired)", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            }
                        }
                    }
                }
                StoryStickerType.QUESTION -> {
                    var answer by remember(sticker.id) { mutableStateOf("") }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xCC12111F),
                        border = BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.QuestionAnswer, null, tint = SoftLavender, modifier = Modifier.size(16.dp))
                                Text(sticker.prompt, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                            }
                            when {
                                myResp != null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Rounded.CheckCircle, null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                                    Text("Response sent privately to creator.", style = MaterialTheme.typography.bodySmall, color = SoftLavender)
                                }
                                canInteract -> Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = answer,
                                        onValueChange = { answer = it.take(240) },
                                        placeholder = { Text("Type your private answer...") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = vybesTextFieldColors(),
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        enabled = answer.trim().isNotEmpty(),
                                        onClick = {
                                            val submitted = answer.trim()
                                            answer = ""
                                            onSubmitQuestion(sticker, submitted)
                                        }
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.Send, "Send answer", tint = NeonCyan)
                                    }
                                }
                                isOwner -> Text("View responses in story viewers sheet.", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                else -> Text("Question closed.", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            }
                        }
                    }
                }
                StoryStickerType.EMOJI_REACTION -> {
                    Surface(
                        onClick = { if (canInteract) onSubmitEmoji(sticker, sticker.emoji) },
                        enabled = canInteract,
                        shape = RoundedCornerShape(50),
                        color = if (myResp != null) ElectricPurple.copy(alpha = 0.7f) else Color(0xCC12111F),
                        border = BorderStroke(1.dp, if (myResp != null) NeonCyan else GlassBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(sticker.emoji, fontSize = 22.sp)
                            Text(
                                text = when {
                                    myResp != null -> "Reacted!"
                                    sticker.prompt.isNotBlank() -> sticker.prompt
                                    else -> "Tap to react"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary
                            )
                            if (stats != null && stats.totalResponses > 0L) {
                                Text("${stats.totalResponses}", style = MaterialTheme.typography.labelSmall, color = NeonCyan)
                            }
                        }
                    }
                }
                StoryStickerType.MUSIC -> {
                    sticker.toTrackOrNull()?.let { track ->
                        Surface(
                            onClick = { onPlayMusicTrack(track) },
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xCC12111F),
                            border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.6f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.MusicNote, "Play sticker track", tint = NeonCyan, modifier = Modifier.size(18.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(track.title, style = MaterialTheme.typography.labelMedium, color = TextPrimary, maxLines = 1)
                                    Text(track.artist, style = MaterialTheme.typography.labelSmall, color = SoftLavender, maxLines = 1)
                                }
                            }
                        }
                    }
                }
                null -> Unit
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoryStickerResponsesSheet(
    responses: List<StoryStickerResponse>,
    stickers: List<StorySticker>,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(380.dp)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            Text("Sticker Responses (${responses.size})", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            Spacer(Modifier.height(10.dp))
            if (responses.isEmpty()) {
                Text("No sticker responses yet.", color = TextSecondary)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(responses, key = { it.id }) { resp ->
                        val sticker = stickers.firstOrNull { it.id == resp.stickerId }
                        val summary = when (resp.stickerType) {
                            StoryStickerType.QUESTION.wire -> resp.answerText
                            StoryStickerType.EMOJI_REACTION.wire -> resp.emojiValue
                            StoryStickerType.POLL.wire, StoryStickerType.QUIZ.wire ->
                                sticker?.options?.getOrNull(resp.selectedOptionIndex) ?: "Option ${resp.selectedOptionIndex + 1}"
                            else -> ""
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = ElevatedGlass,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(resp.displayName.ifBlank { "Viewer" }, style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                                    Text(
                                        "${resp.stickerType.lowercase().replaceFirstChar(Char::uppercase)} • ${sticker?.prompt.orEmpty()}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(summary, style = MaterialTheme.typography.bodyMedium, color = NeonCyan, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AddStoryStickerDialog(
    attachedTrack: VybesTrack?,
    onAdd: (StorySticker) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedType by remember { mutableStateOf(StoryStickerType.POLL) }
    var prompt by remember { mutableStateOf("") }
    var option1 by remember { mutableStateOf("Yes") }
    var option2 by remember { mutableStateOf("No") }
    var option3 by remember { mutableStateOf("") }
    var correctIdx by remember { mutableIntStateOf(0) }
    var emoji by remember { mutableStateOf("🔥") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text("Add Interactive Sticker", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        StoryStickerType.POLL to "Poll",
                        StoryStickerType.QUIZ to "Quiz",
                        StoryStickerType.QUESTION to "Q&A",
                        StoryStickerType.EMOJI_REACTION to "Emoji"
                    ).forEach { (type, label) ->
                        FilterChip(
                            selected = selectedType == type,
                            onClick = { selectedType = type },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    }
                }
                if (attachedTrack != null) {
                    TextButton(
                        onClick = {
                            onAdd(
                                StorySticker(
                                    id = "stk_${UUID.randomUUID().toString().take(8)}",
                                    type = StoryStickerType.MUSIC.wire,
                                    prompt = attachedTrack.title,
                                    trackId = attachedTrack.trackId,
                                    trackTitle = attachedTrack.title,
                                    trackArtist = attachedTrack.artist,
                                    trackArtUrl = attachedTrack.artworkUrl,
                                    trackStreamUrl = attachedTrack.remoteStreamUrl.ifBlank { attachedTrack.streamUrl },
                                    trackDurationMs = attachedTrack.durationMs
                                )
                            )
                            onDismiss()
                        }
                    ) {
                        Icon(Icons.Rounded.MusicNote, null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Use attached track as Music sticker", color = NeonCyan)
                    }
                }
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it.take(160) },
                    label = {
                        Text(
                            when (selectedType) {
                                StoryStickerType.POLL -> "Poll question"
                                StoryStickerType.QUIZ -> "Quiz question"
                                StoryStickerType.QUESTION -> "Ask me anything..."
                                else -> "Short label (optional)"
                            }
                        )
                    },
                    singleLine = true,
                    colors = vybesTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (selectedType == StoryStickerType.POLL || selectedType == StoryStickerType.QUIZ) {
                    OutlinedTextField(value = option1, onValueChange = { option1 = it.take(60) }, label = { Text("Option 1") }, singleLine = true, colors = vybesTextFieldColors(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = option2, onValueChange = { option2 = it.take(60) }, label = { Text("Option 2") }, singleLine = true, colors = vybesTextFieldColors(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = option3, onValueChange = { option3 = it.take(60) }, label = { Text("Option 3 (optional)") }, singleLine = true, colors = vybesTextFieldColors(), modifier = Modifier.fillMaxWidth())
                    if (selectedType == StoryStickerType.QUIZ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Correct:", style = MaterialTheme.typography.labelSmall, color = SoftLavender)
                            val count = if (option3.isNotBlank()) 3 else 2
                            repeat(count) { idx ->
                                FilterChip(
                                    selected = correctIdx == idx,
                                    onClick = { correctIdx = idx },
                                    label = { Text("#${idx + 1}", fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                }
                if (selectedType == StoryStickerType.EMOJI_REACTION) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("🔥", "❤️", "🎵", "😍", "👏").forEach { e ->
                            Surface(
                                onClick = { emoji = e },
                                shape = RoundedCornerShape(10.dp),
                                color = if (emoji == e) ElectricPurple else ElevatedGlass
                            ) {
                                Text(e, fontSize = 20.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val opts = listOf(option1, option2, option3).map { it.trim() }.filter { it.isNotEmpty() }
                    val candidate = StorySticker(
                        id = "stk_${UUID.randomUUID().toString().take(8)}",
                        type = selectedType.wire,
                        prompt = prompt.trim().ifBlank { if (selectedType == StoryStickerType.EMOJI_REACTION) "Tap to vibe" else "" },
                        options = if (selectedType == StoryStickerType.POLL || selectedType == StoryStickerType.QUIZ) opts else emptyList(),
                        correctOptionIndex = if (selectedType == StoryStickerType.QUIZ) correctIdx.coerceIn(0, (opts.size - 1).coerceAtLeast(0)) else -1,
                        emoji = emoji
                    )
                    if (Phase24Logic.validateSticker(candidate).isSuccess) {
                        onAdd(candidate)
                        onDismiss()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)
            ) { Text("Add Sticker") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) }
        }
    )
}

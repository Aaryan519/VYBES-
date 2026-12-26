package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.firebase.VybesStorageRepository
import com.example.data.firebase.VybesStorageRules
import com.example.data.firebase.VybesStorageRules.MediaCategory
import com.example.data.model.Phase24Logic
import com.example.data.model.PostDraft
import com.example.data.model.StorySticker
import com.example.data.model.VybesTrack
import com.example.ui.components.AddStoryStickerDialog
import com.example.ui.components.DraftsAndScheduledSheet
import com.example.ui.components.TrackPickerSheet
import com.example.ui.components.vybesTextFieldColors
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.MusicDiscoveryViewModel
import com.example.ui.viewmodel.SocialViewModel
import com.example.util.MediaUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class CreateMode(val label: String) {
    POST("Post"),
    STORY("Story"),
    REEL("Reel")
}

@Composable
fun CreateScreen(
    socialVm: SocialViewModel,
    musicVm: MusicDiscoveryViewModel,
    initialMode: CreateMode = CreateMode.POST,
    bottomPadding: PaddingValues,
    onPublished: (CreateMode) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val musicState by musicVm.state.collectAsState()

    val storageRepo = remember(context) { VybesStorageRepository(context) }
    var mode by remember(initialMode) { mutableStateOf(initialMode) }
    var caption by remember { mutableStateOf("") }
    var mediaUrlInput by remember { mutableStateOf("") }
    val selectedMediaUrls = remember { mutableStateListOf<String>() }
    val selectedLocalUris = remember { mutableStateListOf<Uri>() }
    var selectedMediaType by remember { mutableStateOf("PHOTO") }
    var storyAudience by remember { mutableStateOf("PUBLIC") }
    var originalAudio by remember { mutableStateOf(false) }
    var taggedPeopleText by remember { mutableStateOf("") }
    var attachedTrack by remember { mutableStateOf<VybesTrack?>(null) }
    var showTrackPicker by remember { mutableStateOf(false) }
    var showUrlField by remember { mutableStateOf(false) }
    var isProcessingMedia by remember { mutableStateOf(false) }
    var isPublishing by remember { mutableStateOf(false) }
    var uploadProgress by remember { mutableStateOf(0f) }
    var activePublishJob by remember { mutableStateOf<Job?>(null) }
    val storyStickers = remember { mutableStateListOf<StorySticker>() }
    var showAddStickerDialog by remember { mutableStateOf(false) }
    var showDraftsSheet by remember { mutableStateOf(false) }
    var activeDraftId by remember { mutableStateOf("") }
    var scheduledForMs by remember { mutableStateOf<Long?>(null) }
    val myDrafts by socialVm.myDrafts.collectAsState()
    val myScheduledPosts by socialVm.myScheduledPosts.collectAsState()
    val scheduleDateFmt = remember { SimpleDateFormat("MMM d, h:mm a", Locale.US) }

    fun currentCategory(): MediaCategory = when (mode) {
        CreateMode.POST -> MediaCategory.POST
        CreateMode.STORY -> MediaCategory.STORY
        CreateMode.REEL -> MediaCategory.REEL
    }

    val multiPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5)
    ) { uris ->
        if (uris.isNotEmpty()) {
            val category = currentCategory()
            val validUris = mutableListOf<Uri>()
            var lastError: String? = null
            uris.forEach { uri ->
                val (mime, size) = storageRepo.inspectUri(uri)
                VybesStorageRules.validateUploadSpec(category, mime, size.coerceAtLeast(0L))
                    .onSuccess { validUris.add(uri) }
                    .onFailure { lastError = it.message }
            }
            if (validUris.isNotEmpty()) {
                selectedMediaType = "PHOTO"
                selectedLocalUris.clear()
                selectedLocalUris.addAll(validUris)
                selectedMediaUrls.clear()
                selectedMediaUrls.addAll(validUris.map { it.toString() })
                mediaUrlInput = ""
                if (lastError != null) socialVm.showToast(lastError!!)
            } else {
                socialVm.showToast(lastError ?: "Selected photo(s) are not supported")
            }
        }
    }

    val singlePhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val (mime, size) = storageRepo.inspectUri(uri)
            VybesStorageRules.validateUploadSpec(currentCategory(), mime, size.coerceAtLeast(0L))
                .onSuccess {
                    selectedMediaType = "PHOTO"
                    selectedLocalUris.clear()
                    selectedLocalUris.add(uri)
                    selectedMediaUrls.clear()
                    selectedMediaUrls.add(uri.toString())
                    mediaUrlInput = ""
                }
                .onFailure { err ->
                    socialVm.showToast(err.message ?: "Selected photo is not supported")
                }
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val (mime, size) = storageRepo.inspectUri(uri)
            VybesStorageRules.validateUploadSpec(currentCategory(), mime, size.coerceAtLeast(0L))
                .onSuccess {
                    selectedMediaType = "VIDEO"
                    selectedLocalUris.clear()
                    selectedLocalUris.add(uri)
                    selectedMediaUrls.clear()
                    selectedMediaUrls.add(uri.toString())
                    mediaUrlInput = ""
                }
                .onFailure { err ->
                    socialVm.showToast(err.message ?: "Selected video is not supported")
                }
        }
    }

    val effectiveUrls = if (selectedMediaUrls.isNotEmpty()) selectedMediaUrls.toList()
    else listOfNotNull(mediaUrlInput.trim().takeIf { it.isNotBlank() })

    LazyColumn(
        modifier = Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp, top = 12.dp,
            bottom = bottomPadding.calculateBottomPadding() + 28.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Create", style = MaterialTheme.typography.headlineLarge, color = TextPrimary)
                    Text("Share carousels, stories, and reels powered by VYBES Music.", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                }
                val totalSaved = myDrafts.size + myScheduledPosts.count { it.status == "SCHEDULED" }
                Surface(
                    onClick = { showDraftsSheet = true },
                    shape = RoundedCornerShape(50),
                    color = ElevatedGlass,
                    border = BorderStroke(1.dp, GlassBorder),
                    modifier = Modifier.testTag("create_drafts_sheet_btn")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.FolderOpen, "Drafts and scheduled posts", tint = SoftLavender, modifier = Modifier.size(16.dp))
                        Text(
                            if (totalSaved > 0) "Drafts ($totalSaved)" else "Drafts",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextPrimary
                        )
                    }
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CreateMode.entries.forEach { m ->
                    FilterChip(
                        selected = mode == m,
                        onClick = { mode = m },
                        label = { Text(m.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElectricPurple,
                            selectedLabelColor = TextPrimary
                        )
                    )
                }
            }
        }

        // Media Picker Card
        item {
            LiquidGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                if (effectiveUrls.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (effectiveUrls.size == 1) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(if (mode == CreateMode.POST) 1f else 0.72f)
                                    .background(ElevatedGlass)
                            ) {
                                AsyncImage(
                                    model = effectiveUrls.first(),
                                    contentDescription = "Selected media preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Surface(
                                    onClick = {
                                        selectedMediaUrls.clear()
                                        selectedLocalUris.clear()
                                        mediaUrlInput = ""
                                    },
                                    shape = RoundedCornerShape(50),
                                    color = Color(0xB806060B),
                                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
                                ) {
                                    Icon(Icons.Rounded.Close, "Remove media", tint = TextPrimary, modifier = Modifier.padding(8.dp).size(18.dp))
                                }
                            }
                        } else {
                            LazyRow(
                                contentPadding = PaddingValues(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                itemsIndexed(effectiveUrls) { idx, url ->
                                    Box(
                                        modifier = Modifier
                                            .size(180.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(ElevatedGlass)
                                    ) {
                                        AsyncImage(url, "Carousel photo ${idx + 1}", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = Color(0xAA06060B),
                                            modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                                        ) {
                                            Text("${idx + 1}/${effectiveUrls.size}", style = MaterialTheme.typography.labelSmall, color = TextPrimary, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                                        }
                                        Surface(
                                            onClick = {
                                                if (idx < selectedMediaUrls.size) selectedMediaUrls.removeAt(idx)
                                                if (idx < selectedLocalUris.size) selectedLocalUris.removeAt(idx)
                                            },
                                            shape = RoundedCornerShape(50),
                                            color = Color(0xB806060B),
                                            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                                        ) {
                                            Icon(Icons.Rounded.Close, "Remove photo", tint = TextPrimary, modifier = Modifier.padding(4.dp).size(14.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (isProcessingMedia) {
                            CircularProgressIndicator(color = ElectricPurpleBright)
                            if (uploadProgress > 0f) LinearProgressIndicator(progress = { uploadProgress }, modifier = Modifier.fillMaxWidth(0.7f), color = NeonCyan)
                            Text("Preparing media...", color = TextSecondary)
                        } else {
                            Icon(
                                imageVector = if (mode == CreateMode.REEL) Icons.Rounded.VideoLibrary else Icons.Rounded.AddPhotoAlternate,
                                contentDescription = null,
                                tint = SoftLavender,
                                modifier = Modifier.size(44.dp)
                            )
                            Text("Choose Media for your ${mode.label}", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        if (mode == CreateMode.POST) {
                                            multiPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                        } else {
                                            singlePhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                        }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                                    modifier = Modifier.testTag("pick_photo_btn")
                                ) {
                                    if (mode == CreateMode.POST) {
                                        Icon(Icons.Rounded.Collections, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Photos (1–5)")
                                    } else {
                                        Text("Pick Photo")
                                    }
                                }
                                Surface(
                                    onClick = {
                                        videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    color = ElevatedGlass,
                                    border = BorderStroke(1.dp, GlassBorder)
                                ) {
                                    Text("Pick Video", style = MaterialTheme.typography.labelLarge, color = TextPrimary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                                }
                            }
                            Surface(onClick = { showUrlField = !showUrlField }, shape = RoundedCornerShape(50), color = Color.Transparent) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                    Icon(Icons.Rounded.Link, null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Or paste an HTTPS media URL", style = MaterialTheme.typography.labelSmall, color = NeonCyan)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showUrlField) {
            item {
                OutlinedTextField(
                    value = mediaUrlInput,
                    onValueChange = {
                        mediaUrlInput = it
                        selectedMediaUrls.clear()
                        selectedMediaType = if (it.endsWith(".mp4", ignoreCase = true)) "VIDEO" else "PHOTO"
                    },
                    label = { Text("Image or MP4 Video URL") },
                    placeholder = { Text("https://...") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = vybesTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Story Audience Selector & Interactive Stickers
        if (mode == CreateMode.STORY) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Story Audience", style = MaterialTheme.typography.titleSmall, color = SoftLavender)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("PUBLIC" to "Public", "FOLLOWERS" to "Followers", "CLOSE_FRIENDS" to "Close Friends").forEach { (key, label) ->
                            FilterChip(
                                selected = storyAudience == key || (key == "PUBLIC" && storyAudience == "EVERYONE"),
                                onClick = { storyAudience = key },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = if (key == "CLOSE_FRIENDS") Color(0xFF16A34A) else ElectricPurple,
                                    selectedLabelColor = TextPrimary
                                )
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Interactive Stickers (${storyStickers.size}/${Phase24Logic.MAX_STICKERS_PER_STORY})",
                            style = MaterialTheme.typography.titleSmall,
                            color = SoftLavender
                        )
                        TextButton(
                            onClick = { showAddStickerDialog = true },
                            enabled = storyStickers.size < Phase24Logic.MAX_STICKERS_PER_STORY,
                            modifier = Modifier.testTag("add_story_sticker_btn")
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Sticker", color = NeonCyan)
                        }
                    }
                    if (storyStickers.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(storyStickers) { idx, st ->
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = ElevatedGlass,
                                    border = BorderStroke(1.dp, ElectricPurpleBright.copy(alpha = 0.55f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            "${st.type}: ${st.prompt.ifBlank { st.trackTitle }.take(18)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextPrimary
                                        )
                                        TextButton(
                                            onClick = { storyStickers.removeAt(idx) },
                                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.Close,
                                                "Remove sticker",
                                                tint = TextMuted,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Caption & Mentions
        item {
            OutlinedTextField(
                value = caption,
                onValueChange = { caption = it },
                label = { Text("Caption, #hashtags & @mentions") },
                placeholder = { Text("Share your vibe... #midnight @creator") },
                minLines = 3,
                maxLines = 5,
                shape = RoundedCornerShape(16.dp),
                colors = vybesTextFieldColors(),
                modifier = Modifier.fillMaxWidth().testTag("create_caption_input")
            )
        }

        // Tag people (Posts)
        if (mode == CreateMode.POST) {
            item {
                OutlinedTextField(
                    value = taggedPeopleText,
                    onValueChange = { taggedPeopleText = it },
                    label = { Text("Tag People (usernames, comma-separated)") },
                    placeholder = { Text("alex, maya_vibes") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = vybesTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Reel Original Audio toggle
        if (mode == CreateMode.REEL) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Original Audio", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        Text("Label this Reel with your own creator audio", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                    Switch(
                        checked = originalAudio,
                        onCheckedChange = { originalAudio = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = ElectricPurple)
                    )
                }
            }
        }

        // Attach Music Track
        item {
            LiquidGlassCard(
                modifier = Modifier.fillMaxWidth().testTag("attach_music_card"),
                shape = RoundedCornerShape(18.dp),
                borderColor = if (attachedTrack != null) ElectricPurpleBright else GlassBorder,
                onClick = { showTrackPicker = true }
            ) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(ElectricPurple.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center
                    ) {
                        val art = attachedTrack?.artworkUrl.orEmpty()
                        Icon(Icons.Rounded.MusicNote, null, tint = SoftLavender)
                        if (art.isNotBlank()) AsyncImage(art, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(attachedTrack?.title ?: "Attach Full-Length Music", style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            attachedTrack?.let { "${it.artist} • ${MediaUtils.formatDuration(it.durationMs)}" } ?: "Search and add any Audius track",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (attachedTrack != null) NeonCyan else TextSecondary,
                            maxLines = 1
                        )
                    }
                    if (attachedTrack != null) {
                        IconButton(onClick = { attachedTrack = null }) {
                            Icon(Icons.Rounded.Close, "Remove music", tint = TextMuted)
                        }
                    }
                }
            }
        }

        // Schedule Post (POST mode only)
        if (mode == CreateMode.POST) {
            item {
                LiquidGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Schedule, null, tint = NeonCyan, modifier = Modifier.size(18.dp))
                            Text(
                                text = scheduledForMs?.let { "Scheduled: ${scheduleDateFmt.format(Date(it))}" }
                                    ?: "Publish timing: Immediate",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            if (scheduledForMs != null) {
                                TextButton(onClick = { scheduledForMs = null }) {
                                    Text("Clear", color = TextSecondary)
                                }
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val presets = listOf(
                                "+30m" to (30L * 60_000L),
                                "+2h" to (2L * 3_600_000L),
                                "+1d" to (24L * 3_600_000L),
                                "+3d" to (72L * 3_600_000L)
                            )
                            itemsIndexed(presets) { _, (label, offset) ->
                                FilterChip(
                                    selected = scheduledForMs != null && kotlin.math.abs((scheduledForMs ?: 0L) - (System.currentTimeMillis() + offset)) < 60_000L,
                                    onClick = { scheduledForMs = System.currentTimeMillis() + offset },
                                    label = { Text(label) }
                                )
                            }
                        }
                        Text(
                            "Scheduled posts are stored separately and published automatically once Cloud Functions scheduler is deployed.",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                }
            }
        }

        // Publish / Save Draft / Schedule Actions
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (isPublishing && selectedLocalUris.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LinearProgressIndicator(
                            progress = { uploadProgress },
                            modifier = Modifier.weight(1f),
                            color = NeonCyan
                        )
                        TextButton(
                            onClick = {
                                activePublishJob?.cancel()
                                activePublishJob = null
                                isPublishing = false
                                uploadProgress = 0f
                                socialVm.showToast("Upload cancelled")
                            },
                            modifier = Modifier.testTag("cancel_publish_upload_btn")
                        ) {
                            Text("Cancel", color = SoftLavender)
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            if (caption.isBlank() && effectiveUrls.isEmpty()) {
                                socialVm.showToast("Add a caption or media before saving a draft")
                                return@OutlinedButton
                            }
                            isPublishing = true
                            val localUrisSnapshot = selectedLocalUris.toList()
                            val tags = MediaUtils.extractHashtags(caption)
                            val mentions = MediaUtils.extractMentions(caption)
                            val tagged = taggedPeopleText.split(",").map { it.trim().removePrefix("@").lowercase() }.filter { it.isNotBlank() }
                            val entityId = activeDraftId.ifBlank { UUID.randomUUID().toString().replace("-", "").take(20) }
                            scope.launch {
                                try {
                                    val uploadedUrls = mutableListOf<String>()
                                    val uploadedPaths = mutableListOf<String>()
                                    if (localUrisSnapshot.isNotEmpty()) {
                                        for (uri in localUrisSnapshot) {
                                            val up = storageRepo.uploadAndAwait(uri, currentCategory(), targetId = entityId).getOrThrow()
                                            uploadedUrls.add(up.downloadUrl)
                                            uploadedPaths.add(up.storagePath)
                                        }
                                    } else {
                                        uploadedUrls.addAll(effectiveUrls.filter { VybesStorageRules.isRemoteUrl(it) })
                                    }
                                    val draft = PostDraft(
                                        id = activeDraftId,
                                        ownerId = socialVm.currentUserId,
                                        mode = mode.name,
                                        caption = caption,
                                        mediaUrls = uploadedUrls,
                                        storagePaths = uploadedPaths,
                                        mediaType = selectedMediaType,
                                        hashtags = tags,
                                        mentions = mentions,
                                        taggedUsernames = tagged,
                                        storyAudience = storyAudience,
                                        originalAudio = originalAudio,
                                        attachedTrackId = attachedTrack?.trackId.orEmpty(),
                                        attachedTrackTitle = attachedTrack?.title.orEmpty(),
                                        attachedTrackArtist = attachedTrack?.artist.orEmpty(),
                                        attachedTrackArtUrl = attachedTrack?.artworkUrl.orEmpty(),
                                        attachedTrackStreamUrl = attachedTrack?.let { it.remoteStreamUrl.ifBlank { it.streamUrl } }.orEmpty(),
                                        attachedTrackDurationMs = attachedTrack?.durationMs ?: 0L
                                    )
                                    socialVm.phase24.saveDraft(draft)
                                        .onSuccess { savedId ->
                                            activeDraftId = savedId
                                            socialVm.showToast("Draft saved privately")
                                        }
                                        .onFailure { socialVm.showToast(it.localizedMessage ?: "Couldn't save draft") }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    socialVm.showToast(e.localizedMessage ?: "Couldn't save draft")
                                } finally {
                                    isPublishing = false
                                }
                            }
                        },
                        enabled = !isPublishing && !isProcessingMedia,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.height(54.dp).testTag("save_draft_btn")
                    ) {
                        Icon(Icons.Rounded.BookmarkBorder, null, tint = SoftLavender, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Draft", color = SoftLavender)
                    }

                    Button(
                        onClick = {
                            if (effectiveUrls.isEmpty()) {
                                socialVm.showToast("Please pick media or paste an HTTPS URL first")
                                return@Button
                            }
                            val localUrisSnapshot = selectedLocalUris.toList()
                            if (localUrisSnapshot.isEmpty() && !VybesStorageRules.isRemoteUrl(effectiveUrls.first())) {
                                socialVm.showToast("Paste a valid HTTPS media URL or choose a device file")
                                return@Button
                            }
                            val targetScheduleMs = if (mode == CreateMode.POST) scheduledForMs else null
                            if (targetScheduleMs != null) {
                                val check = Phase24Logic.validateScheduleTimestamp(targetScheduleMs)
                                if (check.isFailure) {
                                    socialVm.showToast(check.exceptionOrNull()?.message ?: "Choose a valid future schedule time")
                                    return@Button
                                }
                            }
                            isPublishing = true
                            uploadProgress = 0f
                            val tags = MediaUtils.extractHashtags(caption)
                            val mentions = MediaUtils.extractMentions(caption)
                            val tagged = taggedPeopleText.split(",").map { it.trim().removePrefix("@").lowercase() }.filter { it.isNotBlank() }
                            val profile = socialVm.currentProfileFallback()
                            val publishMode = mode
                            val stickersSnapshot = storyStickers.toList()
                            val entityId = UUID.randomUUID().toString().replace("-", "").take(20)
                            val job = scope.launch {
                                try {
                                    val res = if (localUrisSnapshot.isNotEmpty()) {
                                        storageRepo.uploadBatchWithFirestoreCommit(
                                            uris = localUrisSnapshot,
                                            category = currentCategory(),
                                            targetId = entityId,
                                            onProgress = { uploadProgress = it }
                                        ) { uploaded ->
                                            val urls = uploaded.map { it.downloadUrl }
                                            val paths = uploaded.map { it.storagePath }
                                            when {
                                                publishMode == CreateMode.POST && targetScheduleMs != null -> socialVm.phase24.schedulePost(
                                                    profile, caption, urls, paths, selectedMediaType, tags, mentions, tagged, attachedTrack, targetScheduleMs
                                                ).map { }
                                                publishMode == CreateMode.POST -> socialVm.extras.createCarouselPost(
                                                    profile, urls, selectedMediaType, caption, tags, mentions, tagged, attachedTrack
                                                ).map { }
                                                publishMode == CreateMode.STORY && stickersSnapshot.isNotEmpty() -> socialVm.phase24.createStoryWithStickers(
                                                    profile, urls.first(), selectedMediaType, storyAudience, caption, attachedTrack, stickersSnapshot,
                                                    closeFriendUids = socialVm.privateUser.value?.closeFriendUids.orEmpty()
                                                ).map { }
                                                publishMode == CreateMode.STORY -> socialVm.extras.createEnhancedStory(
                                                    profile, urls.first(), selectedMediaType, storyAudience, caption, attachedTrack,
                                                    closeFriendUids = socialVm.privateUser.value?.closeFriendUids.orEmpty()
                                                )
                                                else -> socialVm.extras.createEnhancedReel(
                                                    profile, urls.first(), selectedMediaType, caption, tags, mentions,
                                                    originalAudio, if (originalAudio) "Original audio • @${profile.username}" else "", attachedTrack
                                                ).map { }
                                            }
                                        }
                                    } else {
                                        when {
                                            publishMode == CreateMode.POST && targetScheduleMs != null -> socialVm.phase24.schedulePost(
                                                profile, caption, effectiveUrls, emptyList(), selectedMediaType, tags, mentions, tagged, attachedTrack, targetScheduleMs
                                            ).map { }
                                            publishMode == CreateMode.POST -> socialVm.extras.createCarouselPost(
                                                profile, effectiveUrls, selectedMediaType, caption, tags, mentions, tagged, attachedTrack
                                            ).map { }
                                            publishMode == CreateMode.STORY && stickersSnapshot.isNotEmpty() -> socialVm.phase24.createStoryWithStickers(
                                                profile, effectiveUrls.first(), selectedMediaType, storyAudience, caption, attachedTrack, stickersSnapshot,
                                                closeFriendUids = socialVm.privateUser.value?.closeFriendUids.orEmpty()
                                            ).map { }
                                            publishMode == CreateMode.STORY -> socialVm.extras.createEnhancedStory(
                                                profile, effectiveUrls.first(), selectedMediaType, storyAudience, caption, attachedTrack,
                                                closeFriendUids = socialVm.privateUser.value?.closeFriendUids.orEmpty()
                                            )
                                            else -> socialVm.extras.createEnhancedReel(
                                                profile, effectiveUrls.first(), selectedMediaType, caption, tags, mentions,
                                                originalAudio, if (originalAudio) "Original audio • @${profile.username}" else "", attachedTrack
                                            ).map { }
                                        }
                                    }
                                    res.onSuccess {
                                        caption = ""
                                        taggedPeopleText = ""
                                        selectedMediaUrls.clear()
                                        selectedLocalUris.clear()
                                        storyStickers.clear()
                                        mediaUrlInput = ""
                                        attachedTrack = null
                                        activeDraftId = ""
                                        scheduledForMs = null
                                        if (targetScheduleMs != null) {
                                            socialVm.showToast("Post scheduled! Pending scheduler deployment.")
                                        } else {
                                            socialVm.showToast("${publishMode.label} published to VYBES!")
                                            onPublished(publishMode)
                                        }
                                    }.onFailure { err ->
                                        socialVm.showToast(err.localizedMessage ?: "Failed to publish ${publishMode.label}")
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } finally {
                                    isPublishing = false
                                    uploadProgress = 0f
                                    activePublishJob = null
                                }
                            }
                            activePublishJob = job
                        },
                        enabled = !isPublishing && !isProcessingMedia,
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                        modifier = Modifier.weight(1f).height(54.dp).testTag("publish_content_btn")
                    ) {
                        if (isPublishing) {
                            CircularProgressIndicator(Modifier.size(20.dp), color = TextPrimary, strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("Working...")
                        } else {
                            Text(
                                if (mode == CreateMode.POST && scheduledForMs != null) "Schedule Post"
                                else "Publish ${mode.label}",
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                    }
                }
            }
        }
    }

    if (showTrackPicker) {
        val pool = if (musicState.searchQuery.isNotBlank()) musicState.searchResults else musicState.trending
        TrackPickerSheet(
            tracks = pool,
            searchQuery = musicState.searchQuery,
            onSearchChange = { musicVm.updateSearchQuery(it) },
            onPickTrack = { attachedTrack = it },
            onDismiss = { showTrackPicker = false }
        )
    }

    if (showAddStickerDialog) {
        AddStoryStickerDialog(
            attachedTrack = attachedTrack,
            onAdd = { sticker ->
                if (storyStickers.size < Phase24Logic.MAX_STICKERS_PER_STORY) {
                    storyStickers.add(sticker)
                }
            },
            onDismiss = { showAddStickerDialog = false }
        )
    }

    if (showDraftsSheet) {
        DraftsAndScheduledSheet(
            drafts = myDrafts,
            scheduledPosts = myScheduledPosts,
            onResumeDraft = { draft ->
                activeDraftId = draft.id
                mode = runCatching { CreateMode.valueOf(draft.mode) }.getOrDefault(CreateMode.POST)
                caption = draft.caption
                selectedMediaType = draft.mediaType
                selectedLocalUris.clear()
                selectedMediaUrls.clear()
                selectedMediaUrls.addAll(draft.mediaUrls)
                taggedPeopleText = draft.taggedUsernames.joinToString(", ")
                storyAudience = draft.storyAudience
                originalAudio = draft.originalAudio
                attachedTrack = draft.attachedTrackId.takeIf { it.isNotBlank() }?.let { tid ->
                    VybesTrack(
                        trackId = tid,
                        title = draft.attachedTrackTitle,
                        artist = draft.attachedTrackArtist,
                        artworkUrl = draft.attachedTrackArtUrl,
                        streamUrl = draft.attachedTrackStreamUrl,
                        remoteStreamUrl = draft.attachedTrackStreamUrl,
                        durationMs = draft.attachedTrackDurationMs
                    )
                }
                showDraftsSheet = false
                socialVm.showToast("Draft loaded")
            },
            onDeleteDraft = { draft ->
                scope.launch {
                    socialVm.phase24.deleteDraft(draft, storageRepo)
                        .onSuccess {
                            if (activeDraftId == draft.id) activeDraftId = ""
                            socialVm.showToast("Draft deleted")
                        }
                        .onFailure { socialVm.showToast(it.localizedMessage ?: "Couldn't delete draft") }
                }
            },
            onCancelScheduled = { scheduled ->
                scope.launch {
                    socialVm.phase24.cancelScheduledPost(scheduled, storageRepo)
                        .onSuccess { socialVm.showToast("Scheduled post cancelled") }
                        .onFailure { socialVm.showToast(it.localizedMessage ?: "Couldn't cancel scheduled post") }
                }
            },
            onDismiss = { showDraftsSheet = false }
        )
    }
}

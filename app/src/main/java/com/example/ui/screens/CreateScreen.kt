package com.example.ui.screens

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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import com.example.data.model.VybesTrack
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
import kotlinx.coroutines.launch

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

    var mode by remember(initialMode) { mutableStateOf(initialMode) }
    var caption by remember { mutableStateOf("") }
    var mediaUrlInput by remember { mutableStateOf("") }
    val selectedMediaUrls = remember { mutableStateListOf<String>() }
    var selectedMediaType by remember { mutableStateOf("PHOTO") }
    var storyAudience by remember { mutableStateOf("EVERYONE") }
    var originalAudio by remember { mutableStateOf(false) }
    var taggedPeopleText by remember { mutableStateOf("") }
    var attachedTrack by remember { mutableStateOf<VybesTrack?>(null) }
    var showTrackPicker by remember { mutableStateOf(false) }
    var showUrlField by remember { mutableStateOf(false) }
    var isProcessingMedia by remember { mutableStateOf(false) }
    var isPublishing by remember { mutableStateOf(false) }
    var uploadProgress by remember { mutableStateOf(0f) }

    val multiPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5)
    ) { uris ->
        if (uris.isNotEmpty()) {
            isProcessingMedia = true
            selectedMediaType = "PHOTO"
            scope.launch {
                val urls = mutableListOf<String>()
                uris.forEachIndexed { idx, uri ->
                    uploadProgress = (idx + 1f) / uris.size
                    MediaUtils.compressUriToDataUrl(
                        context, uri,
                        maxDimension = if (uris.size > 1) 440 else 560,
                        quality = if (uris.size > 1) 54 else 64
                    ).onSuccess { urls.add(it) }
                }
                if (urls.isNotEmpty()) {
                    selectedMediaUrls.clear()
                    selectedMediaUrls.addAll(urls)
                    mediaUrlInput = ""
                } else {
                    socialVm.showToast("Could not process selected photo(s)")
                }
                isProcessingMedia = false
                uploadProgress = 0f
            }
        }
    }

    val singlePhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            isProcessingMedia = true
            selectedMediaType = "PHOTO"
            scope.launch {
                MediaUtils.compressUriToDataUrl(context, uri)
                    .onSuccess { dataUrl ->
                        selectedMediaUrls.clear()
                        selectedMediaUrls.add(dataUrl)
                        mediaUrlInput = ""
                    }
                    .onFailure { socialVm.showToast("Could not process selected photo") }
                isProcessingMedia = false
            }
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedMediaType = "VIDEO"
            selectedMediaUrls.clear()
            selectedMediaUrls.add(uri.toString())
            socialVm.showToast("Device video selected. Note: paste an HTTPS MP4 URL for cross-device playback until Firebase Storage is provisioned.")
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
            Text("Create", style = MaterialTheme.typography.headlineLarge, color = TextPrimary)
            Text("Share carousels, stories, and reels powered by VYBES Music.", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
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
                                            onClick = { if (idx < selectedMediaUrls.size) selectedMediaUrls.removeAt(idx) },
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

        // Story Audience Selector
        if (mode == CreateMode.STORY) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Story Audience", style = MaterialTheme.typography.titleSmall, color = SoftLavender)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("EVERYONE" to "Everyone", "FOLLOWERS" to "Followers", "CLOSE_FRIENDS" to "Close Friends").forEach { (key, label) ->
                            FilterChip(
                                selected = storyAudience == key,
                                onClick = { storyAudience = key },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = if (key == "CLOSE_FRIENDS") Color(0xFF16A34A) else ElectricPurple,
                                    selectedLabelColor = TextPrimary
                                )
                            )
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

        // Publish Button
        item {
            Button(
                onClick = {
                    if (effectiveUrls.isEmpty()) {
                        socialVm.showToast("Please pick media or paste an HTTPS URL first")
                        return@Button
                    }
                    isPublishing = true
                    val tags = MediaUtils.extractHashtags(caption)
                    val mentions = MediaUtils.extractMentions(caption)
                    val tagged = taggedPeopleText.split(",").map { it.trim().removePrefix("@").lowercase() }.filter { it.isNotBlank() }
                    val profile = socialVm.currentProfileFallback()
                    scope.launch {
                        val res = when (mode) {
                            CreateMode.POST -> socialVm.extras.createCarouselPost(
                                profile, effectiveUrls, selectedMediaType, caption, tags, mentions, tagged, attachedTrack
                            ).map { }
                            CreateMode.STORY -> socialVm.extras.createEnhancedStory(
                                profile, effectiveUrls.first(), selectedMediaType, storyAudience, caption, attachedTrack
                            )
                            CreateMode.REEL -> socialVm.extras.createEnhancedReel(
                                profile, effectiveUrls.first(), selectedMediaType, caption, tags, mentions,
                                originalAudio, if (originalAudio) "Original audio • @${profile.username}" else "", attachedTrack
                            ).map { }
                        }
                        isPublishing = false
                        res.onSuccess {
                            caption = ""
                            taggedPeopleText = ""
                            selectedMediaUrls.clear()
                            mediaUrlInput = ""
                            attachedTrack = null
                            socialVm.showToast("${mode.label} published to VYBES!")
                            onPublished(mode)
                        }.onFailure { err ->
                            socialVm.showToast(err.localizedMessage ?: "Failed to publish ${mode.label}")
                        }
                    }
                },
                enabled = !isPublishing && !isProcessingMedia,
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                modifier = Modifier.fillMaxWidth().height(54.dp).testTag("publish_content_btn")
            ) {
                if (isPublishing) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = TextPrimary, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Publishing...")
                } else {
                    Text("Publish ${mode.label}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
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
}

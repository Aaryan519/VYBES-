package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults.SecondaryIndicator
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.model.Phase24Logic
import com.example.data.model.Story
import com.example.data.model.StoryHighlight
import com.example.ui.components.vybesTextFieldColors
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.MidnightBlack
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VybesAvatar
import com.example.ui.theme.VybesEmptyState
import com.example.ui.viewmodel.SocialViewModel
import com.example.util.MediaUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun StoryArchiveScreen(
    socialVm: SocialViewModel,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val scope = rememberCoroutineScope()
    val archive by socialVm.myStoryArchive.collectAsState()
    val highlights by socialVm.myHighlights.collectAsState()
    val myProfile by socialVm.myProfile.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) } // 0 Archive, 1 Highlights
    val selectedForHighlight = remember { mutableStateListOf<String>() }
    var showCreateHighlight by remember { mutableStateOf(false) }
    var editingHighlight by remember { mutableStateOf<StoryHighlight?>(null) }
    var previewHighlight by remember { mutableStateOf<StoryHighlight?>(null) }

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
            IconButton(onClick = onDismiss, modifier = Modifier.testTag("story_archive_back_btn")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Story Archive & Highlights", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.Lock, null, tint = SoftLavender, modifier = Modifier.size(12.dp))
                    Text("Only visible to you unless added to a highlight", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
            }
            if (selectedTab == 0 && selectedForHighlight.isNotEmpty()) {
                Button(
                    onClick = { showCreateHighlight = true },
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("archive_create_highlight_btn")
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Highlight (${selectedForHighlight.size})", fontSize = 12.sp)
                }
            }
        }

        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = Color.Transparent,
            contentColor = TextPrimary,
            indicator = { positions ->
                SecondaryIndicator(
                    Modifier.tabIndicatorOffset(positions[selectedTab]),
                    color = ElectricPurpleBright
                )
            },
            divider = {}
        ) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Archive (${archive.size})") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Highlights (${highlights.size})") })
        }

        when (selectedTab) {
            0 -> {
                if (archive.isEmpty()) {
                    VybesEmptyState(
                        Icons.Rounded.Archive,
                        "Your story archive is empty",
                        "Stories you post automatically appear here for your eyes only, even after they expire."
                    )
                } else {
                    val now = System.currentTimeMillis()
                    LazyColumn(
                        contentPadding = PaddingValues(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            Text(
                                "Tap stories to select them for a highlight. Expired stories stay private and cannot be restored to active feeds.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        items(archive.chunked(3)) { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                row.forEach { st ->
                                    val isSelected = st.id in selectedForHighlight
                                    val isExpired = st.isExpired(now)
                                    val canRestore = Phase24Logic.canRestoreStory(st, socialVm.currentUserId, now)
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(0.72f)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(ElevatedGlass)
                                                .border(
                                                    width = if (isSelected) 2.dp else 1.dp,
                                                    color = if (isSelected) NeonCyan else GlassBorder,
                                                    shape = RoundedCornerShape(14.dp)
                                                )
                                                .clickable {
                                                    if (isSelected) selectedForHighlight.remove(st.id)
                                                    else if (selectedForHighlight.size < Phase24Logic.MAX_HIGHLIGHT_ITEMS) {
                                                        selectedForHighlight.add(st.id)
                                                    } else {
                                                        socialVm.showToast("Max ${Phase24Logic.MAX_HIGHLIGHT_ITEMS} stories per highlight")
                                                    }
                                                }
                                                .testTag("archive_story_${st.id}")
                                        ) {
                                            AsyncImage(
                                                model = st.mediaUrl,
                                                contentDescription = st.caption.ifBlank { "Archived story" },
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(50),
                                                color = Color(0xBB06060B),
                                                modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                                            ) {
                                                Text(
                                                    text = when {
                                                        isExpired -> "Expired"
                                                        st.archived -> "Archived"
                                                        else -> "Active"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                                    color = when {
                                                        isExpired -> TextMuted
                                                        st.archived -> SoftLavender
                                                        else -> NeonCyan
                                                    },
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                            if (isSelected) {
                                                Icon(
                                                    Icons.Rounded.CheckCircle,
                                                    "Selected",
                                                    tint = NeonCyan,
                                                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp)
                                                )
                                            }
                                            Text(
                                                text = MediaUtils.formatRelativeTime(st.createdAt),
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                                color = Color.White,
                                                modifier = Modifier
                                                    .align(Alignment.BottomStart)
                                                    .fillMaxWidth()
                                                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                                                    .padding(6.dp)
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                "${st.viewersCount} views",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextMuted,
                                                maxLines = 1
                                            )
                                            if (canRestore) {
                                                IconButton(
                                                    onClick = {
                                                        scope.launch {
                                                            socialVm.phase24.setStoryArchived(st.id, archived = false)
                                                                .onSuccess { socialVm.showToast("Story restored") }
                                                                .onFailure { socialVm.showToast(it.localizedMessage ?: "Couldn't restore story") }
                                                        }
                                                    }
                                                ) {
                                                    Icon(Icons.Rounded.Restore, "Restore story", tint = NeonCyan, modifier = Modifier.size(18.dp))
                                                }
                                            } else if (!st.archived && !isExpired) {
                                                IconButton(
                                                    onClick = {
                                                        scope.launch {
                                                            socialVm.phase24.setStoryArchived(st.id, archived = true)
                                                                .onSuccess { socialVm.showToast("Moved to archive") }
                                                                .onFailure { socialVm.showToast(it.localizedMessage ?: "Couldn't archive story") }
                                                        }
                                                    }
                                                ) {
                                                    Icon(Icons.Rounded.Archive, "Archive story", tint = SoftLavender, modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
            1 -> {
                if (highlights.isEmpty()) {
                    VybesEmptyState(
                        Icons.Rounded.AutoAwesome,
                        "No highlights yet",
                        "Select stories from your Archive tab to create permanent profile highlights."
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        itemsIndexed(highlights, key = { _, hl -> hl.id }) { index, hl ->
                            LiquidGlassCard(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                onClick = { previewHighlight = hl }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    VybesAvatar(hl.coverUrl, hl.title, size = 50.dp, showRing = true)
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(hl.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${hl.storyMediaUrls.size} stories", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                    }
                                    IconButton(
                                        enabled = index > 0,
                                        onClick = {
                                            val mutable = highlights.toMutableList()
                                            val moved = mutable.removeAt(index)
                                            mutable.add(index - 1, moved)
                                            scope.launch { socialVm.phase24.reorderHighlights(mutable) }
                                        }
                                    ) {
                                        Icon(Icons.Rounded.ArrowUpward, "Move up", tint = if (index > 0) SoftLavender else TextMuted, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(
                                        enabled = index < highlights.lastIndex,
                                        onClick = {
                                            val mutable = highlights.toMutableList()
                                            val moved = mutable.removeAt(index)
                                            mutable.add(index + 1, moved)
                                            scope.launch { socialVm.phase24.reorderHighlights(mutable) }
                                        }
                                    ) {
                                        Icon(Icons.Rounded.ArrowDownward, "Move down", tint = if (index < highlights.lastIndex) SoftLavender else TextMuted, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { editingHighlight = hl }) {
                                        Icon(Icons.Rounded.Edit, "Edit highlight", tint = NeonCyan, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                socialVm.extras.deleteHighlight(hl.id)
                                                    .onSuccess { socialVm.showToast("Deleted \"${hl.title}\"") }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, "Delete highlight", tint = CoralError, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateHighlight) {
        val chosenStories = archive.filter { it.id in selectedForHighlight }
        HighlightEditorDialog(
            dialogTitle = "Create Highlight",
            initialTitle = "",
            initialCoverUrl = chosenStories.firstOrNull()?.mediaUrl.orEmpty(),
            coverChoices = chosenStories.map { it.mediaUrl }.distinct(),
            onSave = { title, cover ->
                scope.launch {
                    socialVm.phase24.createHighlightFromStories(
                        title = title,
                        coverUrl = cover,
                        stories = chosenStories,
                        ownerPrivate = myProfile?.privateAccount ?: false
                    ).onSuccess {
                        selectedForHighlight.clear()
                        selectedTab = 1
                        socialVm.showToast("Highlight \"$title\" created")
                    }.onFailure {
                        socialVm.showToast(it.localizedMessage ?: "Couldn't create highlight")
                    }
                }
            },
            onDismiss = { showCreateHighlight = false }
        )
    }

    editingHighlight?.let { hl ->
        HighlightEditorDialog(
            dialogTitle = "Edit Highlight",
            initialTitle = hl.title,
            initialCoverUrl = hl.coverUrl,
            coverChoices = hl.storyMediaUrls.distinct(),
            onSave = { title, cover ->
                scope.launch {
                    socialVm.phase24.updateHighlightFull(
                        highlightId = hl.id,
                        title = title,
                        coverUrl = cover
                    ).onSuccess {
                        socialVm.showToast("Highlight updated")
                    }.onFailure {
                        socialVm.showToast(it.localizedMessage ?: "Couldn't update highlight")
                    }
                }
            },
            onDismiss = { editingHighlight = null }
        )
    }

    previewHighlight?.let { hl ->
        HighlightViewerOverlay(
            highlight = hl,
            ownerName = myProfile?.displayName ?: "You",
            ownerAvatarUrl = myProfile?.avatarUrl.orEmpty(),
            onDismiss = { previewHighlight = null }
        )
    }
}

@Composable
private fun HighlightEditorDialog(
    dialogTitle: String,
    initialTitle: String,
    initialCoverUrl: String,
    coverChoices: List<String>,
    onSave: (title: String, coverUrl: String) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf(initialTitle) }
    var coverUrl by remember { mutableStateOf(initialCoverUrl.ifBlank { coverChoices.firstOrNull().orEmpty() }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text(dialogTitle, color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(60) },
                    label = { Text("Highlight Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = vybesTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (coverChoices.size > 1) {
                    Text("Select cover", style = MaterialTheme.typography.labelMedium, color = SoftLavender)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(coverChoices) { url ->
                            val selected = url == coverUrl
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) NeonCyan else GlassBorder,
                                        shape = CircleShape
                                    )
                                    .clickable { coverUrl = url }
                            ) {
                                AsyncImage(url, "Cover choice", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = title.trim().isNotEmpty(),
                onClick = {
                    onSave(title.trim(), coverUrl)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) }
        }
    )
}

@Composable
fun HighlightViewerOverlay(
    highlight: StoryHighlight,
    ownerName: String,
    ownerAvatarUrl: String,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val mediaUrls = highlight.storyMediaUrls.filter { it.isNotBlank() }
    var currentIndex by remember(highlight.id) { mutableIntStateOf(0) }

    LaunchedEffect(highlight.id, currentIndex, mediaUrls.size) {
        if (mediaUrls.isEmpty()) return@LaunchedEffect
        delay(5_000L)
        if (currentIndex < mediaUrls.lastIndex) currentIndex++ else onDismiss()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MidnightBlack)
            .clickable {
                if (currentIndex < mediaUrls.lastIndex) currentIndex++ else onDismiss()
            }
    ) {
        if (mediaUrls.isNotEmpty()) {
            val safeIdx = currentIndex.coerceIn(0, mediaUrls.lastIndex)
            AsyncImage(
                model = mediaUrls[safeIdx],
                contentDescription = highlight.storyCaptions.getOrNull(safeIdx).orEmpty().ifBlank { highlight.title },
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent, Color(0xBB000000))))
            )
            highlight.storyCaptions.getOrNull(safeIdx)?.takeIf { it.isNotBlank() }?.let { caption ->
                Text(
                    text = caption,
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .navigationBarsPadding()
                        .padding(20.dp)
                )
            }
        } else {
            VybesEmptyState(Icons.Rounded.AutoAwesome, highlight.title, "No stories remain in this highlight.")
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            if (mediaUrls.isNotEmpty()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(mediaUrls.size) { idx ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (idx <= currentIndex) ElectricPurpleBright else Color(0x55FFFFFF))
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                VybesAvatar(ownerAvatarUrl, ownerName, size = 38.dp, showRing = true)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(highlight.title, style = MaterialTheme.typography.titleSmall, color = Color.White)
                    Text("Highlight by $ownerName", style = MaterialTheme.typography.labelSmall, color = SoftLavender)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "Close highlight", tint = Color.White)
                }
            }
        }
    }
}

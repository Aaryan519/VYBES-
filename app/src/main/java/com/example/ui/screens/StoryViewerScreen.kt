package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.data.model.Conversation
import com.example.data.model.PublicProfile
import com.example.data.model.Story
import com.example.data.model.StorySticker
import com.example.data.model.StoryStickerResponse
import com.example.data.model.StoryStickerStats
import com.example.data.model.StoryViewer
import com.example.data.model.VybesTrack
import com.example.ui.components.AttachedTrackPill
import com.example.ui.components.CreateHighlightDialog
import com.example.ui.components.StoryStickerResponsesSheet
import com.example.ui.components.StoryStickersOverlay
import com.example.ui.components.vybesTextFieldColors
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.MidnightBlack
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VybesAvatar
import com.example.ui.viewmodel.SocialViewModel
import com.example.util.MediaUtils
import com.example.util.StoryViewerDeck
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

private const val PHOTO_STORY_DURATION_MS = 5_000L
private const val STORY_TICK_MS = 50L

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoryViewerScreen(
    story: Story,
    stories: List<Story> = listOf(story),
    socialVm: SocialViewModel,
    isPlayingAttached: Boolean,
    onPlayAttached: (VybesTrack) -> Unit,
    onPauseMusicForVideo: () -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var deck by remember(story.id, stories) {
        val candidateList = if (stories.any { it.id == story.id }) stories else listOf(story) + stories
        mutableStateOf(
            StoryViewerDeck.build(
                stories = candidateList,
                initialStoryId = story.id,
                currentUid = socialVm.currentUserId
            )
        )
    }

    val activeStory = deck.currentStory
    if (activeStory == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MidnightBlack)
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(24.dp)
            ) {
                Text(
                    "This story has expired or is no longer available.",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    textAlign = TextAlign.Center
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "Close story viewer", tint = TextPrimary)
                }
            }
        }
        return
    }

    val isMine = activeStory.authorId == socialVm.currentUserId
    var replyText by remember(activeStory.id) { mutableStateOf("") }
    var isReplyFocused by remember { mutableStateOf(false) }
    var isHolding by remember { mutableStateOf(false) }
    var isBackgrounded by remember { mutableStateOf(false) }
    var showViewers by remember { mutableStateOf(false) }
    var showStickerResponses by remember { mutableStateOf(false) }
    var showHighlightDialog by remember { mutableStateOf(false) }
    var viewersError by remember(activeStory.id) { mutableStateOf<String?>(null) }
    var reactionsError by remember(activeStory.id) { mutableStateOf<String?>(null) }
    var storyProgress by remember(activeStory.id) { mutableFloatStateOf(0f) }
    var isVideoBuffering by remember(activeStory.id) { mutableStateOf(false) }
    var videoError by remember(activeStory.id) { mutableStateOf<String?>(null) }
    var myStickerResponses by remember(activeStory.id) { mutableStateOf<Map<String, StoryStickerResponse>>(emptyMap()) }
    val activeStickers = remember(activeStory.id, activeStory.stickerConfigs) { activeStory.parsedStickers() }
    val isStoryExpired = activeStory.isExpired()

    // Deduplicate viewer writes during this viewer session (Firestore also checks doc existence).
    val recordedViewedIds = remember { mutableSetOf<String>() }

    // Phase 2.1 security invariant: viewers/reactions/sticker-response listeners ONLY run for the story owner.
    val viewers by remember(activeStory.id, isMine) {
        if (isMine) socialVm.extras.observeStoryViewers(activeStory.id) { viewersError = it }
        else flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val reactions by remember(activeStory.id, isMine) {
        if (isMine) socialVm.extras.observeStoryReactions(activeStory.id) { reactionsError = it }
        else flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val stickerStats by remember(activeStory.id, activeStickers.size) {
        if (activeStickers.isNotEmpty()) socialVm.phase24.observeStickerStats(activeStory.id)
        else flowOf(emptyMap<String, StoryStickerStats>())
    }.collectAsState(initial = emptyMap())
    val ownerStickerResponses by remember(activeStory.id, isMine, activeStickers.size) {
        if (isMine && activeStickers.isNotEmpty()) socialVm.phase24.observeOwnerStickerResponses(activeStory.id)
        else flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    LaunchedEffect(activeStory.id, isMine, activeStickers) {
        if (!isMine && activeStickers.isNotEmpty()) {
            myStickerResponses = socialVm.phase24.fetchMyStickerResponses(
                storyId = activeStory.id,
                stickerIds = activeStickers.map { it.id }
            )
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isBackgrounded = false
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isBackgrounded = true
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isPaused = isHolding || isBackgrounded || showViewers || showStickerResponses || showHighlightDialog || isReplyFocused

    fun advanceNext() {
        val nextDeck = deck.next()
        if (nextDeck == null) {
            onDismiss()
        } else {
            storyProgress = 0f
            deck = nextDeck
        }
    }

    fun stepPrevious() {
        storyProgress = 0f
        deck = deck.previous()
    }

    LaunchedEffect(activeStory.id) {
        if (!isMine && activeStory.id !in recordedViewedIds) {
            recordedViewedIds.add(activeStory.id)
            socialVm.extras.recordStoryView(activeStory, socialVm.currentProfileFallback())
                .onFailure { err ->
                    recordedViewedIds.remove(activeStory.id)
                    socialVm.showToast(err.localizedMessage ?: "Couldn't record story view")
                }
        }
    }

    // Real-time progress timer for photo stories
    LaunchedEffect(activeStory.id, isPaused, activeStory.mediaType) {
        if (activeStory.mediaType == "VIDEO") return@LaunchedEffect
        var elapsedMs = (storyProgress * PHOTO_STORY_DURATION_MS).toLong()
        while (elapsedMs < PHOTO_STORY_DURATION_MS) {
            if (isPaused) {
                delay(STORY_TICK_MS)
                continue
            }
            delay(STORY_TICK_MS)
            elapsedMs += STORY_TICK_MS
            storyProgress = (elapsedMs.toFloat() / PHOTO_STORY_DURATION_MS.toFloat()).coerceIn(0f, 1f)
        }
        advanceNext()
    }

    val remainingHours = ((activeStory.expiresAtMs - System.currentTimeMillis()) / 3_600_000L).coerceAtLeast(0L)
    val currentGroup = deck.currentGroup
    val groupSize = deck.totalStoriesInCurrentGroup.coerceAtLeast(1)

    // Horizontal drag accumulator for author-to-author swipes
    var dragAccum by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MidnightBlack)
            .pointerInput(deck.authorIndex, deck.storyIndex, deck.groups.size) {
                detectHorizontalDragGestures(
                    onDragStart = { dragAccum = 0f },
                    onDragEnd = {
                        if (dragAccum < -120f && deck.authorIndex < deck.groups.lastIndex) {
                            storyProgress = 0f
                            deck = deck.goToAuthor(deck.authorIndex + 1)
                        } else if (dragAccum > 120f && deck.authorIndex > 0) {
                            storyProgress = 0f
                            deck = deck.goToAuthor(deck.authorIndex - 1)
                        }
                        dragAccum = 0f
                    },
                    onHorizontalDrag = { _, dragAmount -> dragAccum += dragAmount }
                )
            }
            .pointerInput(deck.authorIndex, deck.storyIndex, deck.groups.size) {
                detectTapGestures(
                    onPress = {
                        isHolding = true
                        tryAwaitRelease()
                        isHolding = false
                    },
                    onTap = { offset ->
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        if (offset.x < width * 0.30f) {
                            stepPrevious()
                        } else {
                            advanceNext()
                        }
                    }
                )
            }
    ) {
        if (activeStory.mediaType == "VIDEO") {
            val player = remember(activeStory.id, activeStory.mediaUrl) {
                ExoPlayer.Builder(context).build().apply {
                    setMediaItem(MediaItem.fromUri(activeStory.mediaUrl))
                    repeatMode = Player.REPEAT_MODE_OFF
                    addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            when (playbackState) {
                                Player.STATE_BUFFERING -> isVideoBuffering = true
                                Player.STATE_READY -> {
                                    isVideoBuffering = false
                                    videoError = null
                                }
                                Player.STATE_ENDED -> {
                                    isVideoBuffering = false
                                    advanceNext()
                                }
                                else -> Unit
                            }
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            isVideoBuffering = false
                            videoError = "Couldn't load video story."
                        }
                    })
                    prepare()
                    playWhenReady = !isPaused
                }
            }
            LaunchedEffect(player, isPaused) {
                player.playWhenReady = !isPaused
            }
            LaunchedEffect(activeStory.id) {
                if (activeStory.attachedTrackId.isBlank()) onPauseMusicForVideo()
                while (true) {
                    val dur = player.duration
                    if (dur > 0L && !isPaused) {
                        storyProgress = (player.currentPosition.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    }
                    delay(STORY_TICK_MS)
                }
            }
            DisposableEffect(player) { onDispose { player.release() } }
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        this.player = player
                    }
                },
                update = { pv -> if (pv.player !== player) pv.player = player },
                onRelease = { pv -> pv.player = null },
                modifier = Modifier.fillMaxSize().background(Color.Black)
            )
            if (isVideoBuffering) {
                CircularProgressIndicator(
                    color = ElectricPurpleBright,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
            if (videoError != null) {
                Text(
                    text = videoError!!,
                    color = CoralError,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(Color(0xAA06060B), RoundedCornerShape(12.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        } else {
            AsyncImage(
                model = activeStory.mediaUrl,
                contentDescription = activeStory.caption.ifBlank { "Story" },
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent, Color(0xCC000000))))
        )

        // Top Bar with real-time segmented progress indicator
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                repeat(groupSize) { idx ->
                    val segProgress = when {
                        idx < deck.storyIndex -> 1f
                        idx == deck.storyIndex -> storyProgress
                        else -> 0f
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x44FFFFFF))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(segProgress.coerceIn(0f, 1f))
                                .height(3.dp)
                                .background(ElectricPurpleBright, RoundedCornerShape(50))
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                VybesAvatar(activeStory.authorAvatarUrl, activeStory.authorName, size = 40.dp, showRing = true)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(activeStory.authorName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        if (activeStory.audience == "CLOSE_FRIENDS") {
                            Surface(shape = RoundedCornerShape(50), color = Color(0xFF16A34A)) {
                                Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Star, null, tint = Color.White, modifier = Modifier.size(10.dp))
                                    Spacer(Modifier.width(2.dp))
                                    Text("Close Friends", fontSize = 9.sp, color = Color.White, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    val counterSuffix = if (deck.groups.size > 1) " • ${deck.authorIndex + 1}/${deck.groups.size}" else ""
                    Text(
                        "${MediaUtils.formatRelativeTime(activeStory.createdAt)} • ${remainingHours}h left$counterSuffix",
                        style = MaterialTheme.typography.labelSmall,
                        color = SoftLavender
                    )
                }
                if (isMine) {
                    IconButton(onClick = { showHighlightDialog = true }) {
                        Icon(Icons.Rounded.AutoAwesome, "Save to Highlight", tint = NeonCyan)
                    }
                    IconButton(onClick = {
                        scope.launch {
                            socialVm.extras.deleteStory(activeStory.id)
                                .onSuccess {
                                    socialVm.showToast("Story deleted")
                                    advanceNext()
                                }
                        }
                    }) {
                        Icon(Icons.Rounded.DeleteOutline, "Delete story", tint = CoralError)
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("story_close_btn")) {
                    Icon(Icons.Rounded.Close, "Close story", tint = TextPrimary)
                }
            }
        }

        // Bottom Controls
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            activeStory.toAttachedTrackOrNull()?.let { attached ->
                AttachedTrackPill(
                    track = attached,
                    isPlaying = isPlayingAttached && currentGroup?.stories?.getOrNull(deck.storyIndex)?.attachedTrackId == attached.trackId,
                    onClick = { onPlayAttached(attached) }
                )
            }
            if (activeStickers.isNotEmpty()) {
                StoryStickersOverlay(
                    stickers = activeStickers,
                    isOwner = isMine,
                    isExpired = isStoryExpired,
                    myResponses = myStickerResponses,
                    statsBySticker = stickerStats,
                    onSubmitOption = { sticker, optIdx ->
                        if (isStoryExpired) {
                            socialVm.showToast("This story has expired.")
                        } else {
                            scope.launch {
                                val me = socialVm.currentProfileFallback()
                                socialVm.phase24.submitStickerResponse(
                                    story = activeStory,
                                    sticker = sticker,
                                    responder = me,
                                    selectedOptionIndex = optIdx
                                ).onSuccess {
                                    myStickerResponses = myStickerResponses + (sticker.id to StoryStickerResponse(
                                        stickerId = sticker.id,
                                        stickerType = sticker.type,
                                        userId = me.userId,
                                        displayName = me.displayName,
                                        selectedOptionIndex = optIdx
                                    ))
                                    socialVm.showToast("Response recorded!")
                                }.onFailure { err ->
                                    socialVm.showToast(err.localizedMessage ?: "Couldn't submit response")
                                }
                            }
                        }
                    },
                    onSubmitQuestion = { sticker, answer ->
                        if (isStoryExpired) {
                            socialVm.showToast("This story has expired.")
                        } else {
                            scope.launch {
                                val me = socialVm.currentProfileFallback()
                                socialVm.phase24.submitStickerResponse(
                                    story = activeStory,
                                    sticker = sticker,
                                    responder = me,
                                    answerText = answer
                                ).onSuccess {
                                    myStickerResponses = myStickerResponses + (sticker.id to StoryStickerResponse(
                                        stickerId = sticker.id,
                                        stickerType = sticker.type,
                                        userId = me.userId,
                                        displayName = me.displayName,
                                        answerText = answer
                                    ))
                                    socialVm.showToast("Answer sent to creator!")
                                }.onFailure { err ->
                                    socialVm.showToast(err.localizedMessage ?: "Couldn't submit answer")
                                }
                            }
                        }
                    },
                    onSubmitEmoji = { sticker, emoji ->
                        if (isStoryExpired) {
                            socialVm.showToast("This story has expired.")
                        } else {
                            scope.launch {
                                val me = socialVm.currentProfileFallback()
                                socialVm.phase24.submitStickerResponse(
                                    story = activeStory,
                                    sticker = sticker,
                                    responder = me,
                                    emojiValue = emoji
                                ).onSuccess {
                                    myStickerResponses = myStickerResponses + (sticker.id to StoryStickerResponse(
                                        stickerId = sticker.id,
                                        stickerType = sticker.type,
                                        userId = me.userId,
                                        displayName = me.displayName,
                                        emojiValue = emoji
                                    ))
                                    socialVm.showToast("Reacted $emoji")
                                }.onFailure { err ->
                                    socialVm.showToast(err.localizedMessage ?: "Couldn't submit reaction")
                                }
                            }
                        }
                    },
                    onPlayMusicTrack = { onPlayAttached(it) }
                )
            }

            if (activeStory.caption.isNotBlank()) {
                Text(activeStory.caption, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
            }

            if (isMine) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = { showViewers = true },
                        shape = RoundedCornerShape(50),
                        color = Color(0x88161524),
                        border = BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier.testTag("story_viewers_btn")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.Visibility, null, tint = SoftLavender, modifier = Modifier.size(18.dp))
                            Text(
                                "${maxOf(activeStory.viewersCount, viewers.size.toLong())} viewers • ${reactions.size} reactions",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary
                            )
                        }
                    }
                    if (activeStickers.isNotEmpty()) {
                        Surface(
                            onClick = { showStickerResponses = true },
                            shape = RoundedCornerShape(50),
                            color = ElectricPurpleBright.copy(alpha = 0.25f),
                            border = BorderStroke(1.dp, ElectricPurpleBright),
                            modifier = Modifier.testTag("story_sticker_responses_btn")
                        ) {
                            Text(
                                "${ownerStickerResponses.size} responses",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf("❤️", "🔥", "😍", "👏", "🎵").forEach { emoji ->
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color(0x66161524),
                            border = BorderStroke(0.5.dp, GlassBorder),
                            modifier = Modifier.clickable {
                                scope.launch {
                                    socialVm.extras.reactToStory(activeStory, socialVm.currentProfileFallback(), emoji)
                                        .onSuccess { socialVm.showToast("Reacted $emoji") }
                                        .onFailure { err -> socialVm.showToast(err.localizedMessage ?: "Couldn't react to story") }
                                }
                            }
                        ) {
                            Text(emoji, fontSize = 18.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = replyText,
                        onValueChange = { replyText = it },
                        placeholder = { Text("Reply to ${activeStory.authorName.substringBefore(' ')}...") },
                        singleLine = true,
                        shape = RoundedCornerShape(50),
                        colors = vybesTextFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .onFocusChanged { isReplyFocused = it.isFocused }
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(onClick = {
                        val msg = replyText.trim()
                        if (msg.isNotBlank()) {
                            replyText = ""
                            isReplyFocused = false
                            scope.launch {
                                val me = socialVm.currentProfileFallback()
                                val authorProfile = socialVm.allProfiles.value.firstOrNull { it.userId == activeStory.authorId }
                                    ?: PublicProfile(
                                        userId = activeStory.authorId,
                                        displayName = activeStory.authorName,
                                        avatarUrl = activeStory.authorAvatarUrl
                                    )
                                socialVm.repository.createOrOpenDirectChat(me, authorProfile).onSuccess { convId ->
                                    val tempConv = Conversation(
                                        id = convId,
                                        memberUids = listOf(socialVm.currentUserId, activeStory.authorId).sorted()
                                    )
                                    socialVm.extras.sendRichMessage(
                                        conversation = tempConv,
                                        sender = me,
                                        text = msg,
                                        messageType = "STORY_REPLY"
                                    ).onSuccess { socialVm.showToast("Reply sent to DM!") }
                                }
                            }
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.Send, "Send reply", tint = ElectricPurpleBright)
                    }
                }
            }
        }
    }

    if (showViewers) {
        ModalBottomSheet(
            onDismissRequest = { showViewers = false },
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
                Text("Story Viewers (${viewers.size})", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Spacer(Modifier.height(10.dp))
                if (viewersError != null) {
                    Text(viewersError!!, color = CoralError, style = MaterialTheme.typography.bodyMedium)
                } else if (reactionsError != null) {
                    Text(reactionsError!!, color = CoralError, style = MaterialTheme.typography.bodySmall)
                }
                if (viewers.isEmpty() && viewersError == null) {
                    Text("No viewers yet.", color = TextSecondary)
                } else if (viewers.isNotEmpty()) {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(viewers, key = { it.userId }) { v ->
                            StoryViewerRow(v, reactions.firstOrNull { it.userId == v.userId }?.emoji)
                        }
                    }
                }
            }
        }
    }

    if (showHighlightDialog) {
        CreateHighlightDialog(
            defaultCoverUrl = activeStory.mediaUrl,
            onCreate = { title, cover ->
                scope.launch {
                    val isPriv = socialVm.myProfile.value?.privateAccount ?: false
                    socialVm.phase24.createHighlightFromStories(
                        title = title,
                        coverUrl = cover,
                        stories = listOf(activeStory),
                        ownerPrivate = isPriv
                    )
                        .onSuccess { socialVm.showToast("Added to \"$title\" highlight") }
                        .onFailure { socialVm.showToast(it.localizedMessage ?: "Failed to save highlight") }
                }
            },
            onDismiss = { showHighlightDialog = false }
        )
    }

    if (showStickerResponses && isMine) {
        StoryStickerResponsesSheet(
            responses = ownerStickerResponses,
            stickers = activeStickers,
            onDismiss = { showStickerResponses = false }
        )
    }
}

@Composable
private fun StoryViewerRow(viewer: StoryViewer, reactionEmoji: String?) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        VybesAvatar(viewer.avatarUrl, viewer.displayName, size = 40.dp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(viewer.displayName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            if (viewer.username.isNotBlank()) {
                Text("@${viewer.username}", style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
        }
        if (!reactionEmoji.isNullOrBlank()) {
            Text(reactionEmoji, fontSize = 20.sp)
        }
    }
}

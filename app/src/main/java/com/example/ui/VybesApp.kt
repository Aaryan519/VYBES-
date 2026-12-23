package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.data.firebase.AdminRepository
import com.example.data.firebase.signOutUser
import com.example.data.model.Conversation
import com.example.data.model.Playlist
import com.example.data.model.Post
import com.example.data.model.PublicProfile
import com.example.data.model.Reel
import com.example.data.model.Story
import com.example.data.model.VybesTrack
import com.example.music.MusicPlayerController
import com.example.music.TrackDownloadManager
import com.example.ui.components.AddToPlaylistSheet
import com.example.ui.components.CommentsSheet
import com.example.ui.components.EditPostDialog
import com.example.ui.components.EditProfileSheet
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.NowPlayingSheet
import com.example.ui.components.ReportDialog
import com.example.ui.components.ShareToDmSheet
import com.example.ui.components.vybesTextFieldColors
import com.example.ui.screens.CreateMode
import com.example.ui.screens.CreateScreen
import com.example.ui.screens.ExploreScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LegalDocumentType
import com.example.ui.screens.LegalPolicyScreen
import com.example.ui.screens.MessagesScreen
import com.example.ui.screens.NotificationsScreen
import com.example.ui.screens.PlaylistDetailScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.ReelsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StoryViewerScreen
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.MidnightBlack
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VybesAuraBackground
import com.example.ui.admin.AdminDashboardScreen
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralError
import com.example.ui.viewmodel.AdminViewModel
import com.example.ui.viewmodel.MusicDiscoveryViewModel
import com.example.ui.viewmodel.SocialViewModel
import com.example.util.LocalPreferencesStore
import com.example.util.MediaUtils
import com.example.util.VybesFcmTokenManager
import com.example.vybesmusic.playback.YouTubePlayerController
import com.example.vybesmusic.ui.VybesMusicHost
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class VybesTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    HOME("Home", Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
    EXPLORE("Explore", Icons.Rounded.Explore, Icons.Outlined.Explore, "nav_explore"),
    CREATE("Create", Icons.Rounded.Add, Icons.Outlined.Add, "nav_create"),
    MUSIC("Music", Icons.Rounded.MusicNote, Icons.Outlined.MusicNote, "nav_music"),
    PROFILE("Profile", Icons.Rounded.Person, Icons.Outlined.Person, "nav_profile")
}

private sealed interface ShareTarget {
    data class Track(val track: VybesTrack) : ShareTarget
    data class PlaylistItem(val playlist: Playlist) : ShareTarget
    data class PostItem(val post: Post) : ShareTarget
    data class ReelItem(val reel: Reel) : ShareTarget
}

private data class ReportTarget(
    val targetType: String,
    val targetId: String,
    val title: String
)

@Composable
fun VybesApp(
    socialVm: SocialViewModel,
    musicVm: MusicDiscoveryViewModel,
    playerController: MusicPlayerController,
    onSignedOut: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val downloadManager = remember(context) { TrackDownloadManager(context) }
    val prefsStore = remember(context) { LocalPreferencesStore(context) }
    val adminRepo = remember(socialVm.currentUserId) {
        AdminRepository(socialVm.repository.firestoreInstance())
    }
    val adminVm = remember(socialVm.currentUserId) {
        AdminViewModel(adminRepo, socialVm)
    }

    val playerState by playerController.state.collectAsState()
    val myProfile by socialVm.myProfile.collectAsState()
    val privateUser by socialVm.privateUser.collectAsState()
    val likedIds by socialVm.likedTrackIds.collectAsState()
    val downloads by socialVm.downloads.collectAsState()
    val playlists by socialVm.playlists.collectAsState()
    val conversations by socialVm.conversations.collectAsState()
    val profiles by socialVm.allProfiles.collectAsState()
    val toastMsg by socialVm.toastMessage.collectAsState()
    val adminSession by adminVm.session.collectAsState()
    val musicCuration by adminVm.musicCuration.collectAsState()
    val announcements by adminVm.announcements.collectAsState()
    var dismissedAnnouncementId by remember { mutableStateOf<String?>(null) }

    val snackbarHost = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        playerController.setOnTrackPlayedListener { track ->
            socialVm.onTrackPlayed(track)
        }
        socialVm.extras.recordLoginSession("1.0")
    }

    // Track real active foreground screen time and online presence
    var isAppInForeground by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner, privateUser?.showActivityStatus) {
        val showStatus = privateUser?.showActivityStatus ?: true
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isAppInForeground = true
                    scope.launch { socialVm.extras.updateOnlinePresence(true, showStatus) }
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    isAppInForeground = false
                    scope.launch { socialVm.extras.updateOnlinePresence(false, showStatus) }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(isAppInForeground) {
        while (isActive && isAppInForeground) {
            delay(15_000L)
            prefsStore.addActiveSeconds(15L)
        }
    }

    LaunchedEffect(privateUser?.showActivityStatus) {
        socialVm.extras.updateOnlinePresence(isAppInForeground, privateUser?.showActivityStatus ?: true)
    }

    LaunchedEffect(socialVm.currentUserId, adminSession.isAuthorized) {
        VybesFcmTokenManager.syncToken(
            context = context,
            userId = socialVm.currentUserId,
            isVerifiedAdmin = adminSession.isAuthorized
        )
    }

    LaunchedEffect(toastMsg) {
        val msg = toastMsg
        if (msg != null) {
            snackbarHost.showSnackbar(msg)
            socialVm.consumeToast()
        }
    }

    var currentTab by remember { mutableStateOf(VybesTab.HOME) }
    var createMode by remember { mutableStateOf(CreateMode.POST) }
    var exploreQuery by remember { mutableStateOf("") }

    // Full-screen / overlay modals
    var showNowPlaying by remember { mutableStateOf(false) }
    var showReels by remember { mutableStateOf(false) }
    var showMessages by remember { mutableStateOf(false) }
    var activeConversationId by remember { mutableStateOf<String?>(null) }
    var showNotifications by remember { mutableStateOf(false) }
    var activeStory by remember { mutableStateOf<Story?>(null) }
    var activePlaylistId by remember { mutableStateOf<String?>(null) }
    val activePlaylist = playlists.firstOrNull { it.id == activePlaylistId }
    var viewedCreatorProfile by remember { mutableStateOf<PublicProfile?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var showAdminDashboard by remember { mutableStateOf(false) }
    var activeLegalDoc by remember { mutableStateOf<LegalDocumentType?>(null) }

    // Bottom sheets / dialogs
    var commentsPost by remember { mutableStateOf<Post?>(null) }
    var commentsReel by remember { mutableStateOf<Reel?>(null) }
    var editPostTarget by remember { mutableStateOf<Post?>(null) }
    var reportTarget by remember { mutableStateOf<ReportTarget?>(null) }
    var playlistTrackTarget by remember { mutableStateOf<VybesTrack?>(null) }
    var shareTarget by remember { mutableStateOf<ShareTarget?>(null) }
    var showEditProfile by remember { mutableStateOf(false) }
    var pendingAvatarUrl by remember { mutableStateOf<String?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var downloadingTrackId by remember { mutableStateOf<String?>(null) }

    val avatarPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                MediaUtils.compressUriToDataUrl(context, uri, maxDimension = 320, quality = 65)
                    .onSuccess { pendingAvatarUrl = it }
                    .onFailure { socialVm.showToast("Could not load avatar photo") }
            }
        }
    }

    val anyOverlayOpen = showNowPlaying || showReels || showMessages || showNotifications ||
        activeStory != null || activePlaylist != null || viewedCreatorProfile != null ||
        showSettings || showAdminDashboard || activeLegalDoc != null

    if (currentTab != VybesTab.HOME && !anyOverlayOpen) {
        BackHandler { currentTab = VybesTab.HOME }
    }

    fun playAndSync(track: VybesTrack, queue: List<VybesTrack> = listOf(track)) {
        YouTubePlayerController.getInstance(context).pause()
        playerController.playTrack(track, queue)
    }

    fun toggleUserSafetyList(field: String, targetUid: String, label: String) {
        if (targetUid.isBlank() || targetUid == socialVm.currentUserId) return
        val currentList = when (field) {
            "mutedUids" -> privateUser?.mutedUids.orEmpty()
            "blockedUids" -> privateUser?.blockedUids.orEmpty()
            "restrictedUids" -> privateUser?.restrictedUids.orEmpty()
            "closeFriendUids" -> privateUser?.closeFriendUids.orEmpty()
            else -> emptyList()
        }
        val alreadyIn = currentList.contains(targetUid)
        val updated = if (alreadyIn) currentList - targetUid else currentList + targetUid
        scope.launch {
            socialVm.extras.updateSafetyList(field, updated)
                .onSuccess {
                    socialVm.showToast(if (alreadyIn) "Removed from $label" else "Added to $label")
                }
                .onFailure {
                    socialVm.showToast(it.localizedMessage ?: "Couldn't update $label")
                }
        }
    }

    fun openDirectChatWith(other: PublicProfile) {
        scope.launch {
            socialVm.repository.createOrOpenDirectChat(
                socialVm.currentProfileFallback(),
                other
            ).onSuccess { convId ->
                activeConversationId = convId
                viewedCreatorProfile = null
                showMessages = true
            }.onFailure {
                socialVm.showToast(it.localizedMessage ?: "Couldn't start conversation")
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(MidnightBlack)) {
        val isExpanded = maxWidth >= 840.dp

        VybesAuraBackground(
            accentColor = playerState.dominantColor.takeIf { playerState.isPlaying } ?: ElectricPurple
        ) {
            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0, 0, 0, 0)
            ) { _ ->
                Row(modifier = Modifier.fillMaxSize()) {
                    if (isExpanded) {
                        Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .width(84.dp)
                                .background(ObsidianSurface.copy(alpha = 0.92f))
                                .statusBarsPadding()
                                .navigationBarsPadding()
                                .padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            VybesTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                val isCreate = tab == VybesTab.CREATE
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            when {
                                                isCreate -> ElectricPurple
                                                selected -> ElectricPurple.copy(alpha = 0.24f)
                                                else -> Color.Transparent
                                            }
                                        )
                                        .clickable {
                                            if (isCreate) createMode = CreateMode.POST
                                            currentTab = tab
                                        }
                                        .padding(horizontal = 10.dp, vertical = 10.dp)
                                        .testTag(tab.testTag)
                                ) {
                                    Icon(
                                        imageVector = if (selected || isCreate) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                        tint = when {
                                            isCreate -> Color.White
                                            selected -> SoftLavender
                                            else -> TextMuted
                                        }
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        tab.label,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                        color = if (selected || isCreate) TextPrimary else TextMuted
                                    )
                                }
                            }
                        }
                    }

                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        val contentTopMod = Modifier.statusBarsPadding()
                        val contentPadding = PaddingValues(bottom = 12.dp)
                        val activeAnnouncement = announcements.firstOrNull {
                            it.active && it.id != dismissedAnnouncementId &&
                                (it.audience == "ALL" || (it.audience == "ADMINS" && adminSession.isAuthorized))
                        }

                        if (myProfile?.suspended == true) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(contentTopMod)
                                    .background(CoralError.copy(alpha = 0.2f))
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Your account is currently suspended. Contact support in Settings for assistance.",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = CoralError
                                )
                            }
                        } else if (activeAnnouncement != null && currentTab == VybesTab.HOME) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(contentTopMod)
                                    .background(
                                        if (activeAnnouncement.priority == "HIGH") AmberWarning.copy(alpha = 0.16f)
                                        else ElectricPurple.copy(alpha = 0.2f)
                                    )
                                    .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(activeAnnouncement.title, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                                    Text(activeAnnouncement.message, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                }
                                TextButton(onClick = { dismissedAnnouncementId = activeAnnouncement.id }) {
                                    Text("Dismiss", color = SoftLavender, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }

                        val bodyTopMod = if (myProfile?.suspended == true || (activeAnnouncement != null && currentTab == VybesTab.HOME)) Modifier else contentTopMod
                        Box(modifier = Modifier.weight(1f).fillMaxWidth().then(bodyTopMod)) {
                            when (currentTab) {
                                VybesTab.HOME -> HomeScreen(
                                    socialVm = socialVm,
                                    playerState = playerState,
                                    bottomPadding = contentPadding,
                                    onOpenReels = { showReels = true },
                                    onOpenNotifications = { showNotifications = true },
                                    onOpenMessages = {
                                        activeConversationId = null
                                        showMessages = true
                                    },
                                    onAddStory = {
                                        createMode = CreateMode.STORY
                                        currentTab = VybesTab.CREATE
                                    },
                                    onOpenStory = { activeStory = it },
                                    onOpenComments = { commentsPost = it },
                                    onEditPost = { editPostTarget = it },
                                    onReportPost = { post ->
                                        reportTarget = ReportTarget(
                                            targetType = "POST",
                                            targetId = post.id,
                                            title = "Report Post"
                                        )
                                    },
                                    onSharePost = { shareTarget = ShareTarget.PostItem(it) },
                                    onMuteUser = { uid -> toggleUserSafetyList("mutedUids", uid, "Muted accounts") },
                                    onBlockUser = { uid -> toggleUserSafetyList("blockedUids", uid, "Blocked accounts") },
                                    onPlayTrack = { t -> playAndSync(t) },
                                    onOpenCreate = {
                                        createMode = CreateMode.POST
                                        currentTab = VybesTab.CREATE
                                    },
                                    onHashtagClick = { tag ->
                                        exploreQuery = "#$tag"
                                        currentTab = VybesTab.EXPLORE
                                    },
                                    onMentionClick = { username ->
                                        val clean = username.trim().removePrefix("@").lowercase()
                                        val matched = profiles.firstOrNull { it.username.lowercase() == clean }
                                        if (matched != null) {
                                            if (matched.userId == socialVm.currentUserId) {
                                                currentTab = VybesTab.PROFILE
                                            } else {
                                                viewedCreatorProfile = matched
                                            }
                                        } else {
                                            exploreQuery = "@$clean"
                                            currentTab = VybesTab.EXPLORE
                                        }
                                    }
                                )
                                VybesTab.EXPLORE -> ExploreScreen(
                                    socialVm = socialVm,
                                    musicVm = musicVm,
                                    initialQuery = exploreQuery,
                                    bottomPadding = contentPadding,
                                    onPlayTrack = { t, q -> playAndSync(t, q) },
                                    onOpenReels = { showReels = true },
                                    onOpenPlaylist = { activePlaylistId = it.id },
                                    onOpenCreatorProfile = { profile ->
                                        if (profile.userId == socialVm.currentUserId) {
                                            currentTab = VybesTab.PROFILE
                                        } else {
                                            viewedCreatorProfile = profile
                                        }
                                    }
                                )
                                VybesTab.CREATE -> CreateScreen(
                                    socialVm = socialVm,
                                    musicVm = musicVm,
                                    initialMode = createMode,
                                    bottomPadding = contentPadding,
                                    onPublished = { publishedMode ->
                                        if (publishedMode == CreateMode.REEL) {
                                            showReels = true
                                        } else {
                                            currentTab = VybesTab.HOME
                                        }
                                    }
                                )
                                VybesTab.MUSIC -> VybesMusicHost(
                                    outerBottomPadding = PaddingValues(0.dp),
                                    applySystemBottomInsets = isExpanded,
                                    adminCuration = musicCuration,
                                    onPauseExternalAudio = { playerController.pauseForExternalMedia() },
                                    onBackToVybesHome = { currentTab = VybesTab.HOME }
                                )
                                VybesTab.PROFILE -> ProfileScreen(
                                    socialVm = socialVm,
                                    playerState = playerState,
                                    bottomPadding = contentPadding,
                                    onEditProfile = {
                                        pendingAvatarUrl = null
                                        showEditProfile = true
                                    },
                                    onOpenSettings = { showSettings = true },
                                    onOpenPlaylist = { activePlaylistId = it.id },
                                    onOpenReels = { showReels = true },
                                    onPlayTrack = { t -> playAndSync(t) },
                                    onOpenCreate = {
                                        createMode = CreateMode.POST
                                        currentTab = VybesTab.CREATE
                                    },
                                    onSelectProfile = { profile ->
                                        if (profile.userId != socialVm.currentUserId) {
                                            viewedCreatorProfile = profile
                                        }
                                    }
                                )
                            }

                            SnackbarHost(
                                hostState = snackbarHost,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 8.dp)
                            )
                        }

                        // Docked Mini-Player + 5-Tab Liquid Glass Bottom Navigation
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (!isExpanded) Color(0xF20A0912) else Color.Transparent)
                                .navigationBarsPadding()
                        ) {
                            AnimatedVisibility(
                                visible = playerState.currentTrack != null && currentTab != VybesTab.MUSIC,
                                enter = slideInVertically { it },
                                exit = slideOutVertically { it }
                            ) {
                                MiniPlayerBar(
                                    state = playerState,
                                    onExpand = { showNowPlaying = true },
                                    onTogglePlay = { playerController.togglePlayPause() },
                                    onNext = { playerController.next() }
                                )
                            }

                            if (!isExpanded) {
                                LiquidGlassBottomNav(
                                    currentTab = currentTab,
                                    onSelect = { tab ->
                                        if (tab == VybesTab.CREATE) createMode = CreateMode.POST
                                        currentTab = tab
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Full-Screen Overlays (ordered back-to-front for BackHandler precedence)
            if (showReels) {
                ReelsScreen(
                    socialVm = socialVm,
                    playerState = playerState,
                    bottomPadding = PaddingValues(bottom = 12.dp),
                    onOpenComments = { commentsReel = it },
                    onShareReel = { shareTarget = ShareTarget.ReelItem(it) },
                    onReportReel = { reel ->
                        reportTarget = ReportTarget(
                            targetType = "REEL",
                            targetId = reel.id,
                            title = "Report Reel"
                        )
                    },
                    onPlayTrack = { t -> playAndSync(t) },
                    onPauseMusicForVideo = { playerController.pauseForExternalMedia() },
                    onOpenCreateReel = {
                        showReels = false
                        createMode = CreateMode.REEL
                        currentTab = VybesTab.CREATE
                    },
                    onDismiss = { showReels = false }
                )
            }

            viewedCreatorProfile?.let { creator ->
                Box(modifier = Modifier.fillMaxSize().background(MidnightBlack).statusBarsPadding()) {
                    ProfileScreen(
                        socialVm = socialVm,
                        playerState = playerState,
                        bottomPadding = PaddingValues(bottom = 16.dp),
                        viewedProfile = creator,
                        onEditProfile = {},
                        onOpenSettings = { showSettings = true },
                        onOpenPlaylist = { activePlaylistId = it.id },
                        onOpenReels = { showReels = true },
                        onPlayTrack = { t -> playAndSync(t) },
                        onOpenCreate = {
                            viewedCreatorProfile = null
                            createMode = CreateMode.POST
                            currentTab = VybesTab.CREATE
                        },
                        onMessageCreator = { other -> openDirectChatWith(other) },
                        onSelectProfile = { profile ->
                            if (profile.userId == socialVm.currentUserId) {
                                viewedCreatorProfile = null
                                currentTab = VybesTab.PROFILE
                            } else {
                                viewedCreatorProfile = profile
                            }
                        },
                        onBack = { viewedCreatorProfile = null }
                    )
                }
            }

            activePlaylist?.let { pl ->
                PlaylistDetailScreen(
                    playlist = pl,
                    socialVm = socialVm,
                    onPlayTracks = { track, q ->
                        playAndSync(track, q)
                        showNowPlaying = true
                    },
                    onSharePlaylist = { shareTarget = ShareTarget.PlaylistItem(it) },
                    onDismiss = { activePlaylistId = null }
                )
            }

            if (showNotifications) {
                NotificationsScreen(
                    socialVm = socialVm,
                    onOpenSettings = { showSettings = true },
                    onDismiss = { showNotifications = false }
                )
            }

            if (showMessages) {
                MessagesScreen(
                    socialVm = socialVm,
                    initialConversationId = activeConversationId,
                    onPlayTrack = {
                        playAndSync(it)
                        showMessages = false
                        showNowPlaying = true
                    },
                    onDismiss = { showMessages = false }
                )
            }

            activeStory?.let { story ->
                StoryViewerScreen(
                    story = story,
                    socialVm = socialVm,
                    isPlayingAttached = playerState.currentTrack?.trackId == story.attachedTrackId && playerState.isPlaying,
                    onPlayAttached = { playAndSync(it) },
                    onPauseMusicForVideo = { playerController.pauseForExternalMedia() },
                    onDismiss = { activeStory = null }
                )
            }

            AnimatedVisibility(
                visible = showNowPlaying && playerState.currentTrack != null,
                enter = slideInVertically { it },
                exit = slideOutVertically { it }
            ) {
                val track = playerState.currentTrack
                val safeId = track?.let { MediaUtils.sanitizeFirestoreId(it.trackId) }.orEmpty()
                NowPlayingSheet(
                    state = playerState,
                    isLiked = likedIds.contains(safeId),
                    isDownloaded = downloads.any { it.trackId == safeId } || (track != null && downloadManager.isDownloaded(track.trackId)),
                    isDownloading = track != null && downloadingTrackId == track.trackId,
                    onDismiss = { showNowPlaying = false },
                    onTogglePlay = { playerController.togglePlayPause() },
                    onNext = { playerController.next() },
                    onPrevious = { playerController.previous() },
                    onSeek = { playerController.seekTo(it) },
                    onToggleShuffle = { playerController.toggleShuffle() },
                    onCycleRepeat = { playerController.cycleRepeatMode() },
                    onToggleLike = { socialVm.toggleLikeTrack(it) },
                    onAddToPlaylist = { playlistTrackTarget = it },
                    onShareTrack = { shareTarget = ShareTarget.Track(it) },
                    onDownloadTrack = { dlTrack ->
                        downloadingTrackId = dlTrack.trackId
                        scope.launch {
                            downloadManager.downloadTrack(dlTrack)
                                .onSuccess { offline ->
                                    socialVm.repository.saveDownloadMetadata(offline)
                                    socialVm.showToast("Saved \"${dlTrack.title}\" for offline playback")
                                }
                                .onFailure { err ->
                                    socialVm.showToast(err.localizedMessage ?: "Download unavailable")
                                }
                            downloadingTrackId = null
                        }
                    },
                    onJumpToQueueIndex = { playerController.jumpToQueueIndex(it) },
                    onMoveQueueItem = { f, t -> playerController.moveQueueItem(f, t) },
                    onRemoveQueueItem = { playerController.removeFromQueue(it) },
                    onSetEqBand = { idx, lv -> playerController.setEqBandLevel(idx, lv) },
                    onSetBassBoost = { playerController.setBassBoost(it) },
                    onSetSpeed = { playerController.setPlaybackSpeed(it) },
                    onSetSleepTimer = { playerController.setSleepTimer(it) }
                )
            }

            if (showSettings) {
                SettingsScreen(
                    socialVm = socialVm,
                    prefsStore = prefsStore,
                    adminSession = adminSession,
                    onOpenAdminDashboard = { showAdminDashboard = true },
                    onOpenLegal = { activeLegalDoc = it },
                    onSignOut = {
                        playerController.pauseForExternalMedia()
                        scope.launch {
                            VybesFcmTokenManager.unregisterToken(context, socialVm.currentUserId)
                            signOutUser(credentialManager, scope, onSignOutComplete = onSignedOut)
                        }
                    },
                    onAccountDeleted = {
                        playerController.pauseForExternalMedia()
                        showSettings = false
                        onSignedOut()
                    },
                    onDismiss = { showSettings = false }
                )
            }

            if (showAdminDashboard) {
                AdminDashboardScreen(
                    adminVm = adminVm,
                    onDismiss = { showAdminDashboard = false }
                )
            }

            activeLegalDoc?.let { doc ->
                LegalPolicyScreen(
                    type = doc,
                    onBack = { activeLegalDoc = null }
                )
            }
        }
    }

    // Modal Bottom Sheets & Dialogs
    commentsPost?.let { post ->
        val comments by remember(post.id) { socialVm.observePostComments(post.id) }.collectAsState(initial = emptyList())
        val isOwner = post.authorId == socialVm.currentUserId
        CommentsSheet(
            title = "Comments",
            comments = comments,
            currentUid = socialVm.currentUserId,
            isContentOwner = isOwner,
            hiddenWords = privateUser?.hiddenWords.orEmpty(),
            onSendComment = { text -> socialVm.addPostComment(post, text) },
            onDeleteComment = { comment ->
                scope.launch {
                    socialVm.extras.deletePostComment(post, comment.id)
                        .onSuccess { socialVm.showToast("Comment removed") }
                        .onFailure { socialVm.showToast(it.localizedMessage ?: "Couldn't remove comment") }
                }
            },
            onToggleHideComment = { comment ->
                scope.launch {
                    socialVm.extras.toggleHidePostComment(post.id, comment.id, !comment.hidden)
                        .onSuccess {
                            socialVm.showToast(if (comment.hidden) "Comment visible again" else "Comment hidden")
                        }
                        .onFailure { socialVm.showToast(it.localizedMessage ?: "Couldn't update comment") }
                }
            },
            onDismiss = { commentsPost = null }
        )
    }

    commentsReel?.let { reel ->
        val comments by remember(reel.id) { socialVm.observeReelComments(reel.id) }.collectAsState(initial = emptyList())
        CommentsSheet(
            title = "Reel Comments",
            comments = comments,
            currentUid = socialVm.currentUserId,
            isContentOwner = reel.authorId == socialVm.currentUserId,
            hiddenWords = privateUser?.hiddenWords.orEmpty(),
            onSendComment = { text -> socialVm.addReelComment(reel, text) },
            onDismiss = { commentsReel = null }
        )
    }

    editPostTarget?.let { post ->
        EditPostDialog(
            post = post,
            onSave = { updatedCaption ->
                scope.launch {
                    socialVm.extras.updatePost(
                        postId = post.id,
                        caption = updatedCaption,
                        hashtags = MediaUtils.extractHashtags(updatedCaption),
                        mentions = MediaUtils.extractMentions(updatedCaption)
                    ).onSuccess {
                        socialVm.showToast("Post updated")
                        editPostTarget = null
                    }.onFailure {
                        socialVm.showToast(it.localizedMessage ?: "Couldn't update post")
                    }
                }
            },
            onDismiss = { editPostTarget = null }
        )
    }

    reportTarget?.let { target ->
        ReportDialog(
            title = target.title,
            onSubmit = { reason, details ->
                scope.launch {
                    socialVm.extras.submitReport(
                        targetType = target.targetType,
                        targetId = target.targetId,
                        reason = reason,
                        details = details
                    ).onSuccess {
                        socialVm.showToast("Report submitted for review")
                        reportTarget = null
                    }.onFailure {
                        socialVm.showToast(it.localizedMessage ?: "Couldn't submit report")
                    }
                }
            },
            onDismiss = { reportTarget = null }
        )
    }

    playlistTrackTarget?.let { track ->
        AddToPlaylistSheet(
            track = track,
            playlists = playlists,
            onSelectPlaylist = { pl -> socialVm.addTrackToPlaylist(pl, track) },
            onCreateNewPlaylist = { name, isCollab ->
                socialVm.createPlaylist(name, "", isCollab, publicVisible = true, initialTrack = track)
            },
            onDismiss = { playlistTrackTarget = null }
        )
    }

    shareTarget?.let { target ->
        val header = when (target) {
            is ShareTarget.Track -> "Share Song to DM"
            is ShareTarget.PlaylistItem -> "Share Playlist to DM"
            is ShareTarget.PostItem -> "Share Post to DM"
            is ShareTarget.ReelItem -> "Share Reel to DM"
        }
        fun sendInto(conv: Conversation) {
            scope.launch {
                val me = socialVm.currentProfileFallback()
                when (target) {
                    is ShareTarget.Track -> socialVm.repository.sendMessage(conv, me, "Check out this full track!", "TRACK", sharedTrack = target.track)
                    is ShareTarget.PlaylistItem -> socialVm.repository.sendMessage(conv, me, "Listen to my playlist: ${target.playlist.title}", "PLAYLIST", sharedPlaylist = target.playlist)
                    is ShareTarget.PostItem -> socialVm.repository.sendMessage(conv, me, target.post.caption.ifBlank { "Shared a post" }, "POST", sharedPostId = target.post.id)
                    is ShareTarget.ReelItem -> socialVm.repository.sendMessage(conv, me, target.reel.caption.ifBlank { "Shared a Reel" }, "POST", sharedPostId = target.reel.id)
                }.onSuccess { socialVm.showToast("Sent!") }
                    .onFailure { socialVm.showToast(it.localizedMessage ?: "Failed to share") }
            }
        }
        ShareToDmSheet(
            header = header,
            currentUid = socialVm.currentUserId,
            conversations = conversations,
            profiles = profiles,
            onSelectConversation = { conv -> sendInto(conv) },
            onSelectProfile = { profile ->
                scope.launch {
                    socialVm.repository.createOrOpenDirectChat(socialVm.currentProfileFallback(), profile)
                        .onSuccess { convId ->
                            val tempConv = Conversation(
                                id = convId,
                                memberUids = listOf(socialVm.currentUserId, profile.userId).sorted()
                            )
                            sendInto(tempConv)
                        }
                }
            },
            onDismiss = { shareTarget = null }
        )
    }

    if (showEditProfile) {
        EditProfileSheet(
            profile = myProfile ?: socialVm.currentProfileFallback(),
            onPickAvatar = {
                avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            pendingAvatarUrl = pendingAvatarUrl,
            onSave = { name, username, bio, website, avatar ->
                scope.launch {
                    socialVm.extras.updateExtendedProfile(name, username, bio, website, avatar)
                        .onSuccess { socialVm.showToast("Profile updated") }
                        .onFailure { socialVm.showToast(it.localizedMessage ?: "Failed to update profile") }
                }
            },
            onDismiss = { showEditProfile = false }
        )
    }

    if (showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            onCreate = { title, desc, collab, pub ->
                socialVm.createPlaylist(title, desc, collab, pub)
                showCreatePlaylistDialog = false
            },
            onDismiss = { showCreatePlaylistDialog = false }
        )
    }
}

@Composable
private fun LiquidGlassBottomNav(
    currentTab: VybesTab,
    onSelect: (VybesTab) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xE80A0912))
            .border(width = 0.5.dp, color = GlassBorder)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically
    ) {
        VybesTab.entries.forEach { tab ->
            val selected = currentTab == tab
            if (tab == VybesTab.CREATE) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .clickable { onSelect(tab) }
                        .testTag(tab.testTag)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .shadow(
                                elevation = 10.dp,
                                shape = CircleShape,
                                ambientColor = ElectricPurple,
                                spotColor = NeonCyan
                            )
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(ElectricPurple, ElectricPurpleBright, NeonCyan)
                                )
                            )
                            .border(
                                width = 1.dp,
                                color = Color.White.copy(alpha = 0.45f),
                                shape = CircleShape
                            )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = tab.label,
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onSelect(tab) }
                        .testTag(tab.testTag)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) ElectricPurple.copy(alpha = 0.25f) else Color.Transparent)
                            .padding(horizontal = 12.dp, vertical = 3.dp)
                    ) {
                        Icon(
                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                            contentDescription = tab.label,
                            tint = if (selected) ElectricPurpleBright else TextMuted,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (selected) TextPrimary else TextMuted,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun CreatePlaylistDialog(
    onCreate: (String, String, Boolean, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var collab by remember { mutableStateOf(false) }
    var pub by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text("New Playlist", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Playlist Name") }, singleLine = true, colors = vybesTextFieldColors())
                OutlinedTextField(desc, { desc = it }, label = { Text("Description (optional)") }, colors = vybesTextFieldColors())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Collaborative", color = TextPrimary, modifier = Modifier.weight(1f))
                    Switch(collab, { collab = it }, colors = SwitchDefaults.colors(checkedTrackColor = ElectricPurple))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Public", color = TextPrimary, modifier = Modifier.weight(1f))
                    Switch(pub, { pub = it }, colors = SwitchDefaults.colors(checkedTrackColor = ElectricPurple))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (title.isNotBlank()) onCreate(title, desc, collab, pub) },
                enabled = title.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) }
        }
    )
}

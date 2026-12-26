package com.example.ui.admin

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SupervisorAccount
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.firebase.VybesBackendFallbackPolicy
import com.example.data.model.AdminPermission
import com.example.data.model.Post
import com.example.data.model.Reel
import com.example.data.model.UiState
import com.example.ui.components.SmsMfaEnrollmentDialog
import com.example.ui.components.vybesTextFieldColors
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.MidnightBlack
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.AdminViewModel
import com.example.util.VybesSmsMfaHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

enum class AdminSection(val label: String, val icon: ImageVector, val testTag: String) {
    OVERVIEW("Overview", Icons.Rounded.Dashboard, "admin_tab_overview"),
    USERS("Users", Icons.Rounded.Group, "admin_tab_users"),
    MODERATION("Moderation", Icons.Rounded.Gavel, "admin_tab_moderation"),
    REPORTS("Reports", Icons.Rounded.Flag, "admin_tab_reports"),
    MUSIC("Music", Icons.Rounded.LibraryMusic, "admin_tab_music"),
    TEAM("Team", Icons.Rounded.SupervisorAccount, "admin_tab_team"),
    ANALYTICS("Analytics", Icons.Rounded.Analytics, "admin_tab_analytics"),
    ANNOUNCEMENTS("Notices", Icons.Rounded.Campaign, "admin_tab_announcements"),
    SETTINGS("Settings", Icons.Rounded.Settings, "admin_tab_settings"),
    AUDIT_LOGS("Audit Logs", Icons.Rounded.History, "admin_tab_audit_logs")
}

@Composable
fun AdminDashboardScreen(
    adminVm: AdminViewModel,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)

    val session by adminVm.session.collectAsState()
    val verifying by adminVm.verifying.collectAsState()
    val busyAction by adminVm.busyAction.collectAsState()
    val stats by adminVm.stats.collectAsState()
    val profiles by adminVm.allProfiles.collectAsState()
    val postsState by adminVm.postsState.collectAsState()
    val reelsState by adminVm.reelsState.collectAsState()
    val stories by adminVm.stories.collectAsState()
    val reports by adminVm.reports.collectAsState()
    val tickets by adminVm.supportTickets.collectAsState()
    val teamMembers by adminVm.teamMembers.collectAsState()
    val customRoles by adminVm.customRoles.collectAsState()
    val invites by adminVm.invites.collectAsState()
    val generatedToken by adminVm.lastGeneratedInviteToken.collectAsState()
    val announcements by adminVm.announcements.collectAsState()
    val platformSettings by adminVm.platformSettings.collectAsState()
    val musicCuration by adminVm.musicCuration.collectAsState()
    val auditLogs by adminVm.auditLogs.collectAsState()
    val toastMsg by adminVm.toastMessage.collectAsState()
    val currentUser = Firebase.auth.currentUser
    val showOwnerBootstrapUi = remember(currentUser?.email, currentUser?.isEmailVerified) {
        VybesBackendFallbackPolicy.canShowOwnerBootstrapButton(
            email = currentUser?.email,
            isEmailVerified = currentUser?.isEmailVerified == true
        )
    }
    var showAcceptInviteDialog by remember { mutableStateOf(false) }
    var showBootstrapConfirm by remember { mutableStateOf(false) }

    val snackbarHost = remember { SnackbarHostState() }
    LaunchedEffect(toastMsg) {
        val m = toastMsg
        if (m != null) {
            snackbarHost.showSnackbar(m)
            adminVm.consumeToast()
        }
    }

    val posts: List<Post> = (postsState as? UiState.Success)?.data.orEmpty()
    val reels: List<Reel> = (reelsState as? UiState.Success)?.data.orEmpty()

    val allowedSections = remember(session) {
        buildList {
            if (session.can(AdminPermission.VIEW_OVERVIEW) || session.isAuthorized) add(AdminSection.OVERVIEW)
            if (session.can(AdminPermission.MANAGE_USERS)) add(AdminSection.USERS)
            if (session.can(AdminPermission.MODERATE_CONTENT)) add(AdminSection.MODERATION)
            if (session.can(AdminPermission.MANAGE_REPORTS) || session.can(AdminPermission.MANAGE_SUPPORT)) add(AdminSection.REPORTS)
            if (session.can(AdminPermission.MANAGE_MUSIC)) add(AdminSection.MUSIC)
            if (session.isSuperAdmin || session.can(AdminPermission.MANAGE_TEAM) || session.can(AdminPermission.MANAGE_ROLES)) add(AdminSection.TEAM)
            if (session.can(AdminPermission.VIEW_ANALYTICS)) add(AdminSection.ANALYTICS)
            if (session.can(AdminPermission.MANAGE_ANNOUNCEMENTS)) add(AdminSection.ANNOUNCEMENTS)
            if (session.can(AdminPermission.MANAGE_SETTINGS)) add(AdminSection.SETTINGS)
            if (session.can(AdminPermission.VIEW_AUDIT_LOGS)) add(AdminSection.AUDIT_LOGS)
        }
    }

    var currentSection by remember(allowedSections) {
        mutableStateOf(allowedSections.firstOrNull() ?: AdminSection.OVERVIEW)
    }
    var showMfaEnrollment by remember { mutableStateOf(false) }
    var hasEnrolledMfa by remember(session) { mutableStateOf(VybesSmsMfaHelper.hasEnrolledFactor()) }
    val mfaGateBlocked = session.isAuthorized &&
        session.roleRecord?.mfaRequired == true &&
        !hasEnrolledMfa

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MidnightBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(Modifier.fillMaxSize()) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("admin_back_btn")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        "VYBES Admin Console",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    if (session.isAuthorized) {
                        val roleLabel = session.roleRecord?.role?.replace('_', ' ') ?: "TEAM"
                        Text(
                            "$roleLabel • Verified via ${session.source}",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldLive
                        )
                    }
                }
                IconButton(
                    onClick = { adminVm.refreshAdminSession(forceRefresh = true) },
                    modifier = Modifier.testTag("admin_refresh_btn")
                ) {
                    Icon(Icons.Rounded.Refresh, "Re-verify admin claims", tint = SoftLavender)
                }
            }

            if (busyAction != null) {
                LinearProgressIndicator(
                    color = ElectricPurple,
                    trackColor = MidnightBlack,
                    modifier = Modifier.fillMaxWidth().testTag("admin_busy_indicator")
                )
            }

            when {
                verifying -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(color = ElectricPurple)
                            Text("Verifying server-backed admin credentials…", color = TextSecondary)
                        }
                    }
                }
                !session.isAuthorized -> {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        LiquidGlassCard(shape = RoundedCornerShape(24.dp)) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(Icons.Rounded.Lock, "Access denied", tint = CoralError, modifier = Modifier.size(44.dp))
                                Text("Admin Access Restricted", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                                Text(
                                    "Access requires a server-issued Firebase custom claim or active admin_roles/{uid} document. Client email matching is strictly disabled.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                    textAlign = TextAlign.Center
                                )
                                OutlinedButton(
                                    onClick = { showAcceptInviteDialog = true },
                                    enabled = busyAction == null,
                                    border = BorderStroke(1.dp, GlassBorder),
                                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("admin_accept_invite_btn")
                                ) {
                                    Text("Accept Team Invite", color = SoftLavender)
                                }
                                if (showOwnerBootstrapUi) {
                                    OutlinedButton(
                                        onClick = { showBootstrapConfirm = true },
                                        enabled = busyAction == null,
                                        border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.6f)),
                                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("admin_bootstrap_owner_btn")
                                    ) {
                                        Text("Bootstrap Owner Account", color = AmberWarning)
                                    }
                                }
                                Button(
                                    onClick = onDismiss,
                                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    Text("Return to VYBES")
                                }
                            }
                        }
                    }
                }
                mfaGateBlocked -> {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        LiquidGlassCard(shape = RoundedCornerShape(24.dp)) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(Icons.Rounded.Lock, "MFA required", tint = AmberWarning, modifier = Modifier.size(44.dp))
                                Text("MFA Verification Required", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                                Text(
                                    "Your admin role requires SMS Multi-Factor Authentication. Enroll a verified phone factor to access the Admin Console.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                    textAlign = TextAlign.Center
                                )
                                Button(
                                    onClick = { showMfaEnrollment = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                                    modifier = Modifier.height(48.dp).testTag("admin_enroll_mfa_btn")
                                ) {
                                    Text("Enroll SMS MFA")
                                }
                            }
                        }
                    }
                }
                else -> {
                    // Honest infrastructure banner
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = AmberWarning.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)
                    ) {
                        Text(
                            busyAction ?: "Cloud Functions callables are wired in-app with narrow undeployed fallback. Set vybes_functions_region and deploy dedicated backend resources to activate server-side RBAC, invites, and Storage purge.",
                            style = MaterialTheme.typography.labelSmall,
                            color = AmberWarning,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }

                    // 10-Section Tab Strip
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(allowedSections) { section ->
                            val selected = currentSection == section
                            FilterChip(
                                selected = selected,
                                onClick = { currentSection = section },
                                leadingIcon = {
                                    Icon(
                                        section.icon,
                                        contentDescription = section.label,
                                        tint = if (selected) TextPrimary else SoftLavender,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text(section.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ElectricPurple,
                                    selectedLabelColor = TextPrimary,
                                    containerColor = MidnightBlack
                                ),
                                modifier = Modifier.height(48.dp).testTag(section.testTag)
                            )
                        }
                    }

                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when (currentSection) {
                            AdminSection.OVERVIEW -> AdminOverviewSection(
                                stats = stats,
                                session = session,
                                onJumpToSection = { if (it in allowedSections) currentSection = it }
                            )
                            AdminSection.USERS -> AdminUsersSection(
                                profiles = profiles,
                                canManageUsers = session.can(AdminPermission.MANAGE_USERS),
                                onToggleSuspend = { user, suspend -> adminVm.toggleUserSuspended(user, suspend) }
                            )
                            AdminSection.MODERATION -> AdminModerationSection(
                                posts = posts,
                                reels = reels,
                                stories = stories,
                                canModerate = session.can(AdminPermission.MODERATE_CONTENT),
                                isBusy = busyAction != null,
                                onDeleteContent = { col, id, reason -> adminVm.deleteContent(col, id, reason) },
                                onDeleteMediaPrefix = { prefix -> adminVm.deleteMediaPrefix(prefix) }
                            )
                            AdminSection.REPORTS -> AdminReportsSection(
                                reports = reports,
                                tickets = tickets,
                                canManageReports = session.can(AdminPermission.MANAGE_REPORTS),
                                canManageSupport = session.can(AdminPermission.MANAGE_SUPPORT),
                                onUpdateReport = { id, status, note -> adminVm.updateReportStatus(id, status, note) },
                                onUpdateTicket = { id, status, note -> adminVm.updateSupportTicketStatus(id, status, note) }
                            )
                            AdminSection.MUSIC -> AdminMusicSection(
                                curation = musicCuration,
                                canManage = session.can(AdminPermission.MANAGE_MUSIC),
                                onSave = { adminVm.saveMusicCuration(it) }
                            )
                            AdminSection.TEAM -> AdminTeamSection(
                                session = session,
                                members = teamMembers,
                                customRoles = customRoles,
                                invites = invites,
                                generatedInviteToken = generatedToken,
                                isBusy = busyAction != null,
                                onClearInviteToken = { adminVm.clearInviteToken() },
                                onCreateInvite = { email, role, cid, perms, hrs -> adminVm.createTeamInvite(email, role, cid, perms, hrs) },
                                onRevokeInvite = { id, email -> adminVm.revokeInvite(id, email) },
                                onUpdateMember = { target, role, perms, status, revokeSessions ->
                                    adminVm.updateTeamMember(target, role, perms, status, revokeSessions)
                                },
                                onRemoveMember = { target, revokeSessions ->
                                    adminVm.removeTeamMember(target, revokeSessions)
                                },
                                onCreateCustomRole = { name, desc, perms -> adminVm.createCustomRole(name, desc, perms) },
                                onCopyToast = { adminVm.showToast(it) }
                            )
                            AdminSection.ANALYTICS -> AdminAnalyticsSection(
                                stats = stats,
                                curation = musicCuration,
                                seriesProvider = { days -> adminVm.buildDailySeries(days) }
                            )
                            AdminSection.ANNOUNCEMENTS -> AdminAnnouncementsSection(
                                announcements = announcements,
                                canManage = session.can(AdminPermission.MANAGE_ANNOUNCEMENTS),
                                onPublish = { t, m, aud, pr -> adminVm.publishAnnouncement(t, m, aud, pr) },
                                onToggleActive = { id, active -> adminVm.toggleAnnouncement(id, active) }
                            )
                            AdminSection.SETTINGS -> AdminPlatformSettingsSection(
                                settings = platformSettings,
                                canManage = session.can(AdminPermission.MANAGE_SETTINGS),
                                onSave = { adminVm.savePlatformSettings(it) }
                            )
                            AdminSection.AUDIT_LOGS -> AdminAuditLogsSection(logs = auditLogs)
                        }
                    }
                }
            }
        }

        if (showAcceptInviteDialog) {
            var inviteTokenInput by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { if (busyAction == null) showAcceptInviteDialog = false },
                containerColor = ObsidianSurface,
                title = { Text("Accept Team Invite", color = TextPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Paste your one-time invitation token. Verification runs strictly on the server via acceptTeamInvite and requires a verified matching email address.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        OutlinedTextField(
                            value = inviteTokenInput,
                            onValueChange = { inviteTokenInput = it },
                            label = { Text("Invitation token") },
                            placeholder = { Text("vyb_...") },
                            singleLine = true,
                            colors = vybesTextFieldColors(),
                            modifier = Modifier.fillMaxWidth().testTag("admin_accept_invite_token_input")
                        )
                    }
                },
                confirmButton = {
                    Button(
                        enabled = busyAction == null && inviteTokenInput.trim().length >= 16,
                        onClick = {
                            adminVm.acceptTeamInvite(inviteTokenInput) {
                                showAcceptInviteDialog = false
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                        modifier = Modifier.testTag("admin_accept_invite_submit_btn")
                    ) { Text(if (busyAction != null) "Verifying…" else "Accept") }
                },
                dismissButton = {
                    TextButton(
                        enabled = busyAction == null,
                        onClick = { showAcceptInviteDialog = false }
                    ) { Text("Cancel", color = TextSecondary) }
                }
            )
        }

        if (showBootstrapConfirm) {
            AlertDialog(
                onDismissRequest = { if (busyAction == null) showBootstrapConfirm = false },
                containerColor = ObsidianSurface,
                title = { Text("Bootstrap Owner Account?", color = AmberWarning) },
                text = {
                    Text(
                        "Calls the server-side provisionSuperAdmin Cloud Function to verify your identity and issue VYBES-namespaced owner claims. Sibling app claims are never modified.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                },
                confirmButton = {
                    Button(
                        enabled = busyAction == null,
                        onClick = {
                            showBootstrapConfirm = false
                            adminVm.provisionSuperAdmin()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                        modifier = Modifier.testTag("admin_bootstrap_owner_confirm_btn")
                    ) { Text("Run Bootstrap") }
                },
                dismissButton = {
                    TextButton(
                        enabled = busyAction == null,
                        onClick = { showBootstrapConfirm = false }
                    ) { Text("Cancel", color = TextSecondary) }
                }
            )
        }

        if (showMfaEnrollment) {
            SmsMfaEnrollmentDialog(
                onMfaStateChanged = { enabled ->
                    hasEnrolledMfa = enabled
                },
                onDismiss = { showMfaEnrollment = false }
            )
        }

        SnackbarHost(
            hostState = snackbarHost,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)
        )
    }
}

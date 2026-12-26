package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Accessibility
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.ReportProblem
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.example.data.firebase.VybesBackendFallbackPolicy
import com.example.data.firebase.VybesFunctionsContract
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.model.AdminAuthSession
import com.example.ui.components.SmsMfaEnrollmentDialog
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
import com.example.ui.viewmodel.SocialViewModel
import com.example.util.LocalAppPreferences
import com.example.util.LocalPreferencesStore
import com.example.util.MediaUtils
import com.example.util.VybesSmsMfaHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    socialVm: SocialViewModel,
    prefsStore: LocalPreferencesStore,
    adminSession: AdminAuthSession = AdminAuthSession(),
    onOpenAdminDashboard: () -> Unit = {},
    onOpenLegal: (LegalDocumentType) -> Unit,
    onSignOut: () -> Unit,
    onAccountDeleted: () -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val scope = rememberCoroutineScope()
    val privateUser by socialVm.privateUser.collectAsState()
    val sessions by socialVm.loginSessions.collectAsState()
    val allProfiles by socialVm.allProfiles.collectAsState()
    val localPrefs by prefsStore.preferences.collectAsState(initial = LocalAppPreferences())

    val currentUser = Firebase.auth.currentUser
    val providers = currentUser?.providerData?.map { it.providerId }?.filter { it != "firebase" }.orEmpty()
    val hasEmailProvider = "password" in providers

    var showChangePassword by remember { mutableStateOf(false) }
    var showDeleteAccount by remember { mutableStateOf(false) }
    var showSupportReport by remember { mutableStateOf(false) }
    var showHiddenWords by remember { mutableStateOf(false) }
    var showSafetyListType by remember { mutableStateOf<String?>(null) }
    var showSessions by remember { mutableStateOf(false) }
    var showPersonalInfo by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showSmsMfa by remember { mutableStateOf(false) }
    var mfaFactorCount by remember(currentUser?.uid) { mutableStateOf(VybesSmsMfaHelper.enrolledFactors().size) }

    fun updateField(key: String, value: Any) {
        scope.launch {
            socialVm.extras.updateAdvancedSettings(mapOf(key to value))
                .onFailure { socialVm.showToast(it.localizedMessage ?: "Couldn't save setting") }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MidnightBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onDismiss) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
            }
            Text("Settings & Privacy", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // --- ADMINISTRATION (Strictly visible only to server-verified admins/team) ---
            if (adminSession.isAuthorized) {
                item { SettingsSectionHeader("ADMINISTRATION") }
                item {
                    LiquidGlassCard(shape = RoundedCornerShape(20.dp)) {
                        val roleLabel = adminSession.roleRecord?.role?.replace('_', ' ') ?: "TEAM"
                        SettingsNavRow(
                            icon = Icons.Rounded.AdminPanelSettings,
                            title = "VYBES Admin Console",
                            subtitle = "Verified $roleLabel • Open dashboard",
                            tint = NeonCyan,
                            modifier = Modifier.testTag("settings_open_admin_console"),
                            onClick = onOpenAdminDashboard
                        )
                    }
                }
            }

            // --- ACCOUNT ---
            item { SettingsSectionHeader("ACCOUNT") }
            item {
                LiquidGlassCard(shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(vertical = 4.dp)) {
                        SettingsNavRow(Icons.Rounded.Person, "Personal Information", privateUser?.email ?: currentUser?.email ?: "View private details") { showPersonalInfo = true }
                        if (hasEmailProvider) {
                            SettingsNavRow(Icons.Rounded.Password, "Change Password", "Re-authenticate & update password") { showChangePassword = true }
                        }
                        SettingsNavRow(Icons.Rounded.Devices, "Login Activity", "${sessions.size} recorded device(s)") { showSessions = true }
                        SettingsNavRow(
                            Icons.Rounded.Security,
                            "Security & 2FA Status",
                            "Connected: ${providers.joinToString(", ").ifBlank { "Firebase" }} • " +
                                if (mfaFactorCount > 0) "SMS MFA enabled ($mfaFactorCount factor)" else "Tap to enroll SMS MFA",
                            modifier = Modifier.testTag("settings_sms_mfa_row")
                        ) {
                            showSmsMfa = true
                        }
                        SettingsToggleRow(
                            Icons.Rounded.Lock,
                            "Deactivate Account",
                            "Temporarily pause profile visibility",
                            privateUser?.accountDeactivated ?: false
                        ) { updateField("accountDeactivated", it) }
                        SettingsNavRow(Icons.Rounded.DeleteForever, "Delete Account", "Permanently remove account & private data", tint = CoralError) { showDeleteAccount = true }
                    }
                }
            }

            // --- PRIVACY & SAFETY ---
            item { SettingsSectionHeader("PRIVACY & SAFETY") }
            item {
                LiquidGlassCard(shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SettingsToggleRow(Icons.Rounded.Lock, "Private Account", "Only followers can see posts & reels", privateUser?.privateAccount ?: false) { updateField("privateAccount", it) }
                        SettingsToggleRow(Icons.Rounded.Info, "Activity Status", "Show when you are active in DMs", privateUser?.showActivityStatus ?: true) { updateField("showActivityStatus", it) }
                        SettingsToggleRow(Icons.Rounded.Palette, "Share Music Activity", "Show currently playing song on profile", privateUser?.showMusicActivity ?: true) { updateField("showMusicActivity", it) }

                        AudienceSelectorRow("Story Privacy", privateUser?.storyPrivacy ?: "EVERYONE", listOf("EVERYONE", "FOLLOWERS", "CLOSE_FRIENDS")) { updateField("storyPrivacy", it) }
                        AudienceSelectorRow("Who can message you", privateUser?.messagePermission ?: "EVERYONE", listOf("EVERYONE", "FOLLOWERS", "NO_ONE")) { updateField("messagePermission", it) }
                        AudienceSelectorRow("Who can comment", privateUser?.commentPermission ?: "EVERYONE", listOf("EVERYONE", "FOLLOWERS", "NO_ONE")) { updateField("commentPermission", it) }
                        AudienceSelectorRow("Who can mention you", privateUser?.mentionPermission ?: "EVERYONE", listOf("EVERYONE", "FOLLOWERS", "NO_ONE")) { updateField("mentionPermission", it) }
                        AudienceSelectorRow("Who can tag you", privateUser?.tagPermission ?: "EVERYONE", listOf("EVERYONE", "FOLLOWERS", "NO_ONE")) { updateField("tagPermission", it) }

                        SettingsNavRow(Icons.Rounded.Block, "Blocked Accounts", "${privateUser?.blockedUids?.size ?: 0} blocked") { showSafetyListType = "blockedUids" }
                        SettingsNavRow(Icons.Rounded.Block, "Restricted Accounts", "${privateUser?.restrictedUids?.size ?: 0} restricted") { showSafetyListType = "restrictedUids" }
                        SettingsNavRow(Icons.Rounded.Block, "Muted Accounts", "${privateUser?.mutedUids?.size ?: 0} muted") { showSafetyListType = "mutedUids" }
                        SettingsNavRow(Icons.Rounded.Person, "Close Friends List", "${privateUser?.closeFriendUids?.size ?: 0} close friends") { showSafetyListType = "closeFriendUids" }
                        SettingsNavRow(Icons.Rounded.Security, "Hidden Words Filter", "${privateUser?.hiddenWords?.size ?: 0} filtered word(s)") { showHiddenWords = true }
                    }
                }
            }

            // --- NOTIFICATIONS ---
            item { SettingsSectionHeader("NOTIFICATIONS") }
            item {
                LiquidGlassCard(shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Device push tokens sync securely to your private account. Background push delivery requires deployed Cloud Functions & FCM enabled in Firebase Console.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                        SettingsToggleRow(Icons.Rounded.Notifications, "Likes", "Post & reel likes", privateUser?.notifyLikes ?: true) { updateField("notifyLikes", it) }
                        SettingsToggleRow(Icons.Rounded.Notifications, "Comments", "Comments on your content", privateUser?.notifyComments ?: true) { updateField("notifyComments", it) }
                        SettingsToggleRow(Icons.Rounded.Notifications, "Messages", "Direct messages & groups", privateUser?.notifyMessages ?: true) { updateField("notifyMessages", it) }
                        SettingsToggleRow(Icons.Rounded.Notifications, "New Followers", "When someone follows you", privateUser?.notifyFollows ?: true) { updateField("notifyFollows", it) }
                        SettingsToggleRow(Icons.Rounded.Notifications, "Mentions", "@username mentions", privateUser?.notifyMentions ?: true) { updateField("notifyMentions", it) }
                        SettingsToggleRow(Icons.Rounded.Notifications, "Stories & Reels", "Story replies, reactions & reels", privateUser?.notifyStories ?: true) { updateField("notifyStories", it) }
                        SettingsToggleRow(Icons.Rounded.Notifications, "Message Requests", "Pending DM requests", privateUser?.notifyRequests ?: true) { updateField("notifyRequests", it) }
                    }
                }
            }

            // --- PREFERENCES & WELLBEING ---
            item { SettingsSectionHeader("PREFERENCES & WELLBEING") }
            item {
                LiquidGlassCard(shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SettingsToggleRow(Icons.Rounded.Palette, "Midnight Dark Theme", "Stored locally (VYBES Music also has its own toggle)", localPrefs.darkTheme) {
                            scope.launch { prefsStore.setBoolean("darkTheme", it) }
                        }
                        AudienceSelectorRow("Language", localPrefs.language, listOf("English", "Hindi", "Spanish")) {
                            scope.launch { prefsStore.setLanguage(it) }
                        }
                        SettingsToggleRow(Icons.Rounded.Accessibility, "Reduce Motion", "Minimize transitions for comfort", localPrefs.reduceMotion) {
                            scope.launch { prefsStore.setBoolean("reduceMotion", it) }
                        }
                        SettingsToggleRow(Icons.Rounded.Accessibility, "High Contrast", "Increase visual contrast", localPrefs.highContrast) {
                            scope.launch { prefsStore.setBoolean("highContrast", it) }
                        }
                        SettingsToggleRow(Icons.Rounded.DataUsage, "Data Saver", "Reduce preloading on cellular", localPrefs.dataSaver) {
                            scope.launch { prefsStore.setBoolean("dataSaver", it) }
                        }
                        SettingsToggleRow(Icons.Rounded.DataUsage, "Autoplay Videos", "Autoplay reels & video stories", localPrefs.autoplayVideos) {
                            scope.launch { prefsStore.setBoolean("autoplayVideos", it) }
                        }
                        // Screen Time Card
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Timer, null, tint = NeonCyan, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Text("Screen Time Today: ${localPrefs.screenTimeTodayMinutes}m / ${localPrefs.dailyGoalMinutes}m goal", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            }
                            LinearProgressIndicator(
                                progress = { (localPrefs.screenTimeTodayMinutes.toFloat() / localPrefs.dailyGoalMinutes.coerceAtLeast(1)).coerceIn(0f, 1f) },
                                color = NeonCyan,
                                trackColor = ElevatedGlass,
                                modifier = Modifier.fillMaxWidth().height(6.dp)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(30, 60, 120).forEach { goal ->
                                    FilterChip(
                                        selected = localPrefs.dailyGoalMinutes == goal,
                                        onClick = { scope.launch { prefsStore.setDailyGoalMinutes(goal) } },
                                        label = { Text("${goal}m") },
                                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ElectricPurple, selectedLabelColor = TextPrimary)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // --- SUPPORT & LEGAL ---
            item { SettingsSectionHeader("SUPPORT & LEGAL") }
            item {
                LiquidGlassCard(shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(vertical = 4.dp)) {
                        SettingsNavRow(Icons.Rounded.HelpOutline, "Help Centre", "Privacy, playback & account guidance") {
                            socialVm.showToast("See Community Guidelines and Legal pages below for full VYBES guidance.")
                        }
                        SettingsNavRow(Icons.Rounded.ReportProblem, "Report a Problem", "Send bug or safety feedback to Firestore") { showSupportReport = true }
                        LegalDocumentType.entries.forEach { doc ->
                            SettingsNavRow(Icons.Rounded.Gavel, doc.title, "Draft — Review required before release") { onOpenLegal(doc) }
                        }
                        SettingsNavRow(Icons.Rounded.Info, "About VYBES", "Your Life, Your Music, Your VYBES.") { showAbout = true }
                    }
                }
            }

            item {
                Spacer(Modifier.height(4.dp))
                Surface(
                    onClick = {
                        onDismiss()
                        onSignOut()
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = CoralError.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, CoralError.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("Sign Out", color = CoralError, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (showSmsMfa) {
        SmsMfaEnrollmentDialog(
            onMfaStateChanged = { enabled ->
                mfaFactorCount = VybesSmsMfaHelper.enrolledFactors().size
                updateField("twoFactorEnabled", enabled)
            },
            onDismiss = { showSmsMfa = false }
        )
    }

    if (showPersonalInfo) {
        AlertDialog(
            onDismissRequest = { showPersonalInfo = false },
            containerColor = ObsidianSurface,
            title = { Text("Personal Information (Private)", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("UID: ${socialVm.currentUserId}", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    Text("Email: ${privateUser?.email?.ifBlank { currentUser?.email.orEmpty() } ?: "—"}", color = TextPrimary)
                    Text("Date of Birth: ${privateUser?.dateOfBirth?.ifBlank { "Not set" } ?: "Not set"}", color = TextPrimary)
                    Text("Age Verified (13+): ${if ((privateUser?.age ?: 0) >= 13) "${privateUser?.age} years" else "Pending"}", color = SoftLavender)
                    Text("Auth Providers: ${providers.joinToString(", ").ifBlank { "Firebase" }}", color = TextSecondary)
                }
            },
            confirmButton = { TextButton(onClick = { showPersonalInfo = false }) { Text("Close", color = SoftLavender) } }
        )
    }

    if (showSessions) {
        AlertDialog(
            onDismissRequest = { showSessions = false },
            containerColor = ObsidianSurface,
            title = { Text("Login Activity", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (sessions.isEmpty()) Text("No active sessions recorded yet.", color = TextSecondary)
                    else sessions.forEach { s ->
                        Column {
                            Text(s.deviceModel.ifBlank { "Android device" }, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text("${s.osVersion} • ${s.provider} • ${MediaUtils.formatRelativeTime(s.lastActiveAt)}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSessions = false }) { Text("Close", color = SoftLavender) } }
        )
    }

    if (showChangePassword) {
        var currentPw by remember { mutableStateOf("") }
        var newPw by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showChangePassword = false },
            containerColor = ObsidianSurface,
            title = { Text("Change Password", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(currentPw, { currentPw = it }, label = { Text("Current Password") }, visualTransformation = PasswordVisualTransformation(), colors = vybesTextFieldColors(), singleLine = true)
                    OutlinedTextField(newPw, { newPw = it }, label = { Text("New Password (min 6 chars)") }, visualTransformation = PasswordVisualTransformation(), colors = vybesTextFieldColors(), singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            socialVm.extras.changePassword(currentPw, newPw)
                                .onSuccess {
                                    socialVm.showToast("Password updated")
                                    showChangePassword = false
                                }
                                .onFailure { socialVm.showToast(it.localizedMessage ?: "Failed to update password") }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)
                ) { Text("Update") }
            },
            dismissButton = { TextButton(onClick = { showChangePassword = false }) { Text("Cancel", color = TextSecondary) } }
        )
    }

    if (showDeleteAccount) {
        var passwordConfirm by remember { mutableStateOf("") }
        var deleteSharedIdentity by remember { mutableStateOf(false) }
        var confirmPhrase by remember { mutableStateOf("") }
        var isDeletingAccount by remember { mutableStateOf(false) }
        val phraseMatches = confirmPhrase.trim() == "DELETE"
        AlertDialog(
            onDismissRequest = { if (!isDeletingAccount) showDeleteAccount = false },
            containerColor = ObsidianSurface,
            title = { Text("Delete VYBES Account Data?", color = CoralError) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "By default, this releases your VYBES username, removes your VYBES profile, notes, and private subcollections, and signs you out of VYBES while keeping your shared login intact for other connected apps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("delete_shared_auth_checkbox_row")
                    ) {
                        androidx.compose.material3.Checkbox(
                            checked = deleteSharedIdentity,
                            enabled = !isDeletingAccount,
                            onCheckedChange = {
                                deleteSharedIdentity = it
                                if (!it) confirmPhrase = ""
                            },
                            modifier = Modifier.testTag("delete_shared_auth_checkbox")
                        )
                        Text(
                            "Also permanently delete my shared Firebase login across all connected apps (irreversible)",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (deleteSharedIdentity) CoralError else TextSecondary
                        )
                    }
                    if (deleteSharedIdentity) {
                        OutlinedTextField(
                            value = confirmPhrase,
                            onValueChange = { confirmPhrase = it },
                            enabled = !isDeletingAccount,
                            label = { Text("Type DELETE to confirm") },
                            colors = vybesTextFieldColors(),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("delete_shared_auth_confirm_input")
                        )
                    }
                    if (hasEmailProvider) {
                        OutlinedTextField(
                            value = passwordConfirm,
                            onValueChange = { passwordConfirm = it },
                            enabled = !isDeletingAccount,
                            label = { Text("Confirm Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            colors = vybesTextFieldColors(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isDeletingAccount && (!deleteSharedIdentity || phraseMatches),
                    onClick = {
                        if (isDeletingAccount) return@Button
                        isDeletingAccount = true
                        scope.launch {
                            try {
                                val confirmArg = if (deleteSharedIdentity && phraseMatches) {
                                    VybesFunctionsContract.SHARED_AUTH_DELETE_CONFIRM_PHRASE
                                } else ""
                                val fnRepo = socialVm.functionsRepo
                                var shouldRunLocalFallback = fnRepo == null
                                if (fnRepo != null) {
                                    val serverRes = fnRepo.deleteAccountCascade(
                                        deleteSharedAuthIdentity = deleteSharedIdentity,
                                        confirmDeleteSharedIdentity = confirmArg
                                    )
                                    if (serverRes.isSuccess) {
                                        val res = serverRes.getOrThrow()
                                        showDeleteAccount = false
                                        val notices = buildList {
                                            if (res.partialFailures.isNotEmpty()) {
                                                add("${res.partialFailures.size} cleanup step(s) failed: ${res.partialFailures.take(3).joinToString(", ")}")
                                            }
                                            if (res.storageCleanup == "SKIPPED_BUCKET_NOT_CONFIGURED") {
                                                add("Storage media cleanup skipped (dedicated bucket not configured)")
                                            }
                                        }
                                        if (notices.isNotEmpty()) {
                                            socialVm.showToast(notices.joinToString(" • "))
                                        }
                                        runCatching { Firebase.auth.signOut() }
                                        onAccountDeleted()
                                        return@launch
                                    }
                                    val err = serverRes.exceptionOrNull()!!
                                    if (VybesBackendFallbackPolicy.shouldFallbackForUndeployedCallable(err)) {
                                        shouldRunLocalFallback = true
                                    } else {
                                        socialVm.showToast(
                                            err.localizedMessage ?: "Could not delete account data on server."
                                        )
                                        return@launch
                                    }
                                }
                                if (shouldRunLocalFallback) {
                                    socialVm.extras.deleteAccountAndData(
                                        reauthPassword = passwordConfirm.takeIf { hasEmailProvider },
                                        deleteSharedAuthIdentity = deleteSharedIdentity,
                                        confirmationPhrase = confirmArg
                                    )
                                        .onSuccess { result ->
                                            showDeleteAccount = false
                                            if (result.partialFailures.isNotEmpty()) {
                                                socialVm.showToast(
                                                    "Signed out, but ${result.partialFailures.size} cleanup step(s) failed: ${result.partialFailures.take(3).joinToString(", ")}"
                                                )
                                            }
                                            onAccountDeleted()
                                        }
                                        .onFailure {
                                            socialVm.showToast(
                                                it.localizedMessage ?: "Could not delete account data (re-login may be required)"
                                            )
                                        }
                                }
                            } finally {
                                isDeletingAccount = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CoralError),
                    modifier = Modifier.testTag("delete_account_confirm_button")
                ) {
                    Text(
                        when {
                            isDeletingAccount -> "Deleting…"
                            deleteSharedIdentity -> "Delete All Forever"
                            else -> "Delete VYBES Data"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isDeletingAccount,
                    onClick = { showDeleteAccount = false },
                    modifier = Modifier.testTag("delete_account_cancel_button")
                ) { Text("Cancel", color = TextSecondary) }
            }
        )
    }

    if (showHiddenWords) {
        var draft by remember { mutableStateOf(privateUser?.hiddenWords?.joinToString(", ").orEmpty()) }
        AlertDialog(
            onDismissRequest = { showHiddenWords = false },
            containerColor = ObsidianSurface,
            title = { Text("Hidden Words", color = TextPrimary) },
            text = {
                OutlinedTextField(draft, { draft = it }, label = { Text("Comma-separated words") }, placeholder = { Text("spam, spoiler") }, colors = vybesTextFieldColors(), maxLines = 4)
            },
            confirmButton = {
                Button(onClick = {
                    val words = draft.split(",").map { it.trim().lowercase() }.filter { it.isNotBlank() }
                    scope.launch {
                        socialVm.extras.updateSafetyList("hiddenWords", words)
                            .onSuccess { socialVm.showToast("Hidden words updated") }
                    }
                    showHiddenWords = false
                }, colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showHiddenWords = false }) { Text("Cancel", color = TextSecondary) } }
        )
    }

    showSafetyListType?.let { field ->
        val uids = when (field) {
            "blockedUids" -> privateUser?.blockedUids.orEmpty()
            "restrictedUids" -> privateUser?.restrictedUids.orEmpty()
            "mutedUids" -> privateUser?.mutedUids.orEmpty()
            else -> privateUser?.closeFriendUids.orEmpty()
        }
        val title = when (field) {
            "blockedUids" -> "Blocked Accounts"
            "restrictedUids" -> "Restricted Accounts"
            "mutedUids" -> "Muted Accounts"
            else -> "Close Friends"
        }
        AlertDialog(
            onDismissRequest = { showSafetyListType = null },
            containerColor = ObsidianSurface,
            title = { Text(title, color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (field == "closeFriendUids") {
                        allProfiles.filter { it.userId != socialVm.currentUserId }.take(12).forEach { p ->
                            val included = p.userId in uids
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("@${p.username}", color = TextPrimary, modifier = Modifier.weight(1f))
                                TextButton(onClick = {
                                    val next = if (included) uids - p.userId else uids + p.userId
                                    scope.launch { socialVm.extras.updateSafetyList(field, next) }
                                }) { Text(if (included) "Remove" else "Add", color = if (included) CoralError else NeonCyan) }
                            }
                        }
                    } else if (uids.isEmpty()) {
                        Text("No accounts in this list.", color = TextSecondary)
                    } else {
                        uids.forEach { uid ->
                            val label = allProfiles.firstOrNull { it.userId == uid }?.let { "@${it.username}" } ?: uid.take(10)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(label, color = TextPrimary, modifier = Modifier.weight(1f))
                                TextButton(onClick = {
                                    scope.launch { socialVm.extras.updateSafetyList(field, uids - uid) }
                                }) { Text("Remove", color = NeonCyan) }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSafetyListType = null }) { Text("Done", color = SoftLavender) } }
        )
    }

    if (showSupportReport) {
        var subject by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSupportReport = false },
            containerColor = ObsidianSurface,
            title = { Text("Report a Problem", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(subject, { subject = it }, label = { Text("Subject") }, singleLine = true, colors = vybesTextFieldColors())
                    OutlinedTextField(desc, { desc = it }, label = { Text("Describe the issue") }, minLines = 3, colors = vybesTextFieldColors())
                }
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        socialVm.extras.submitSupportTicket("BUG_OR_FEEDBACK", subject, desc)
                            .onSuccess {
                                socialVm.showToast("Problem report submitted. Thank you!")
                                showSupportReport = false
                            }
                            .onFailure { socialVm.showToast(it.localizedMessage ?: "Failed to submit") }
                    }
                }, colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)) { Text("Submit") }
            },
            dismissButton = { TextButton(onClick = { showSupportReport = false }) { Text("Cancel", color = TextSecondary) } }
        )
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            containerColor = ObsidianSurface,
            title = { Text("About VYBES", color = TextPrimary) },
            text = { Text("VYBES — Your Life, Your Music, Your VYBES.\nSocial media + full-length music streaming ecosystem built on Android (Kotlin + Jetpack Compose) with Firebase Auth & Cloud Firestore.", color = TextSecondary) },
            confirmButton = { TextButton(onClick = { showAbout = false }) { Text("Close", color = SoftLavender) } }
        )
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(title, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = SoftLavender, modifier = Modifier.padding(start = 6.dp, top = 6.dp))
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: androidx.compose.ui.graphics.Color = SoftLavender,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (tint == CoralError) CoralError else TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = TextMuted)
    }
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = SoftLavender, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        Switch(checked = checked, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedTrackColor = ElectricPurple))
    }
}

@Composable
private fun AudienceSelectorRow(label: String, current: String, options: List<String>, onSelect: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(horizontal = 6.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { opt ->
                val pretty = opt.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
                FilterChip(
                    selected = current == opt,
                    onClick = { onSelect(opt) },
                    label = { Text(pretty, style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ElectricPurple, selectedLabelColor = TextPrimary)
                )
            }
        }
    }
}

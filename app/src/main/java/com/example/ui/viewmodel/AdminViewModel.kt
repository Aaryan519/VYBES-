package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firebase.AdminRepository
import com.example.data.firebase.VybesBackendFallbackPolicy
import com.example.data.firebase.VybesFunctionsContract.TeamMemberAction
import com.example.data.firebase.VybesFunctionsRepository
import com.example.data.model.AdminAuthSession
import com.example.data.model.AdminDashboardStats
import com.example.data.model.AdminInvite
import com.example.data.model.AdminPermission
import com.example.data.model.AdminRoleRecord
import com.example.data.model.AuditLogEntry
import com.example.data.model.CustomRoleDefinition
import com.example.data.model.DailyMetricPoint
import com.example.data.model.MusicCurationConfig
import com.example.data.model.PlatformAnnouncement
import com.example.data.model.PlatformSettings
import com.example.data.model.Post
import com.example.data.model.PublicProfile
import com.example.data.model.Reel
import com.example.data.model.ReportItem
import com.example.data.model.Story
import com.example.data.model.SupportTicket
import com.example.data.model.UiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * State holder for the zero-trust VYBES Admin & Team Management Dashboard
 * and public read-only platform curation flows (music discovery, announcements, settings).
 */
class AdminViewModel(
    private val adminRepo: AdminRepository,
    private val socialVm: SocialViewModel,
    private val functionsRepo: VybesFunctionsRepository? = socialVm.functionsRepo
) : ViewModel() {

    private val _session = MutableStateFlow(AdminAuthSession())
    val session: StateFlow<AdminAuthSession> = _session.asStateFlow()

    private val _verifying = MutableStateFlow(true)
    val verifying: StateFlow<Boolean> = _verifying.asStateFlow()

    private val _busyAction = MutableStateFlow<String?>(null)
    val busyAction: StateFlow<String?> = _busyAction.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _lastGeneratedInviteToken = MutableStateFlow<Pair<String, String>?>(null)
    val lastGeneratedInviteToken: StateFlow<Pair<String, String>?> = _lastGeneratedInviteToken.asStateFlow()

    // Public read-only platform feeds (always safe for authenticated users)
    val musicCuration: StateFlow<MusicCurationConfig> = adminRepo.observeMusicCuration()
        .safeCatch(MusicCurationConfig(), "musicCuration")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), MusicCurationConfig())

    val announcements: StateFlow<List<PlatformAnnouncement>> = adminRepo.observeAnnouncements()
        .safeCatch(emptyList(), "announcements")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val platformSettings: StateFlow<PlatformSettings> = adminRepo.observePlatformSettings()
        .safeCatch(PlatformSettings(), "platformSettings")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), PlatformSettings())

    // Privileged admin streams (ONLY attached after server-verified authorization succeeds)
    private val _teamMembers = MutableStateFlow<List<AdminRoleRecord>>(emptyList())
    val teamMembers: StateFlow<List<AdminRoleRecord>> = _teamMembers.asStateFlow()

    private val _customRoles = MutableStateFlow<List<CustomRoleDefinition>>(emptyList())
    val customRoles: StateFlow<List<CustomRoleDefinition>> = _customRoles.asStateFlow()

    private val _invites = MutableStateFlow<List<AdminInvite>>(emptyList())
    val invites: StateFlow<List<AdminInvite>> = _invites.asStateFlow()

    private val _reports = MutableStateFlow<List<ReportItem>>(emptyList())
    val reports: StateFlow<List<ReportItem>> = _reports.asStateFlow()

    private val _supportTickets = MutableStateFlow<List<SupportTicket>>(emptyList())
    val supportTickets: StateFlow<List<SupportTicket>> = _supportTickets.asStateFlow()

    private val _auditLogs = MutableStateFlow<List<AuditLogEntry>>(emptyList())
    val auditLogs: StateFlow<List<AuditLogEntry>> = _auditLogs.asStateFlow()

    // Re-exposed social collections for overview/moderation/analytics
    val allProfiles: StateFlow<List<PublicProfile>> = socialVm.allProfiles
    val postsState: StateFlow<UiState<List<Post>>> = socialVm.postsState
    val reelsState: StateFlow<UiState<List<Reel>>> = socialVm.reelsState
    val stories: StateFlow<List<Story>> = socialVm.stories

    private val adminCollectorJobs = mutableListOf<Job>()

    val stats: StateFlow<AdminDashboardStats> = combine(
        socialVm.allProfiles,
        socialVm.postsState,
        socialVm.reelsState,
        socialVm.stories,
        socialVm.publicPlaylists,
        _reports,
        _supportTickets
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val profiles = values[0] as List<PublicProfile>
        @Suppress("UNCHECKED_CAST")
        val posts = (values[1] as? UiState.Success<List<Post>>)?.data.orEmpty()
        @Suppress("UNCHECKED_CAST")
        val reels = (values[2] as? UiState.Success<List<Reel>>)?.data.orEmpty()
        @Suppress("UNCHECKED_CAST")
        val storyList = values[3] as List<Story>
        @Suppress("UNCHECKED_CAST")
        val publicPlaylists = values[4] as List<*>
        @Suppress("UNCHECKED_CAST")
        val reps = values[5] as List<ReportItem>
        @Suppress("UNCHECKED_CAST")
        val ticks = values[6] as List<SupportTicket>

        adminRepo.computeStats(
            profiles = profiles,
            posts = posts,
            reels = reels,
            stories = storyList,
            playlistsCount = publicPlaylists.size,
            reports = reps,
            tickets = ticks
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), AdminDashboardStats())

    init {
        refreshAdminSession(forceRefresh = false)
    }

    fun refreshAdminSession(forceRefresh: Boolean = false) {
        viewModelScope.launch {
            _verifying.value = true
            val verified = adminRepo.verifyAdminSession(forceRefreshToken = forceRefresh)
            _session.value = verified
            _verifying.value = false
            cancelAdminObservers()
            if (verified.isAuthorized) {
                startAdminObservers(verified)
            }
        }
    }

    private fun cancelAdminObservers() {
        adminCollectorJobs.forEach { it.cancel() }
        adminCollectorJobs.clear()
        _teamMembers.value = emptyList()
        _customRoles.value = emptyList()
        _invites.value = emptyList()
        _reports.value = emptyList()
        _supportTickets.value = emptyList()
        _auditLogs.value = emptyList()
    }

    private fun startAdminObservers(authSession: AdminAuthSession) {
        if (authSession.isSuperAdmin || authSession.can(AdminPermission.MANAGE_TEAM)) {
            adminCollectorJobs += viewModelScope.launch {
                adminRepo.observeTeamMembers()
                    .safeCatch(emptyList(), "teamMembers")
                    .collect { _teamMembers.value = it }
            }
            adminCollectorJobs += viewModelScope.launch {
                adminRepo.observeInvites()
                    .safeCatch(emptyList(), "invites")
                    .collect { _invites.value = it }
            }
        }
        adminCollectorJobs += viewModelScope.launch {
            adminRepo.observeCustomRoles()
                .safeCatch(emptyList(), "customRoles")
                .collect { _customRoles.value = it }
        }
        if (authSession.can(AdminPermission.MANAGE_REPORTS)) {
            adminCollectorJobs += viewModelScope.launch {
                adminRepo.observeReports()
                    .safeCatch(emptyList(), "reports")
                    .collect { _reports.value = it }
            }
        }
        if (authSession.can(AdminPermission.MANAGE_SUPPORT) || authSession.can(AdminPermission.MANAGE_REPORTS)) {
            adminCollectorJobs += viewModelScope.launch {
                adminRepo.observeSupportTickets()
                    .safeCatch(emptyList(), "supportTickets")
                    .collect { _supportTickets.value = it }
            }
        }
        if (authSession.can(AdminPermission.VIEW_AUDIT_LOGS)) {
            adminCollectorJobs += viewModelScope.launch {
                adminRepo.observeAuditLogs()
                    .safeCatch(emptyList(), "auditLogs")
                    .collect { _auditLogs.value = it }
            }
        }
    }

    fun buildDailySeries(days: Int): List<DailyMetricPoint> {
        val posts = (socialVm.postsState.value as? UiState.Success)?.data.orEmpty()
        val reels = (socialVm.reelsState.value as? UiState.Success)?.data.orEmpty()
        return adminRepo.buildDailySeries(
            profiles = socialVm.allProfiles.value,
            posts = posts,
            reels = reels,
            days = days
        )
    }

    fun showToast(message: String) {
        _toastMessage.value = message
    }

    fun consumeToast() {
        _toastMessage.value = null
    }

    fun clearInviteToken() {
        _lastGeneratedInviteToken.value = null
    }

    private fun beginBusyAction(label: String): Boolean {
        if (_busyAction.value != null) return false
        _busyAction.value = label
        return true
    }

    private inline fun runAdminAction(
        actionLabel: String = "Processing…",
        crossinline block: suspend (AdminRoleRecord) -> Result<String>
    ) {
        val actor = _session.value.roleRecord
        if (!_session.value.isAuthorized || actor == null) {
            showToast("Unauthorized: active admin role required.")
            return
        }
        if (!beginBusyAction(actionLabel)) return
        viewModelScope.launch {
            try {
                block(actor)
                    .onSuccess { msg -> showToast(msg) }
                    .onFailure { err -> showToast(err.localizedMessage ?: "Action failed") }
            } finally {
                _busyAction.value = null
            }
        }
    }

    /**
     * Strictly server-backed Super Admin owner bootstrap.
     * No client-side fallback exists — server `provisionSuperAdmin` is the sole authority.
     */
    fun provisionSuperAdmin() {
        val repo = functionsRepo
        if (repo == null) {
            showToast("Cloud Functions client is not initialized.")
            return
        }
        if (!beginBusyAction("Bootstrapping owner…")) return
        viewModelScope.launch {
            try {
                repo.provisionSuperAdmin()
                    .onSuccess { res ->
                        showToast("Owner role provisioned (${res.vybesRole}). Refreshing credentials…")
                        val verified = adminRepo.verifyAdminSession(forceRefreshToken = true)
                        _session.value = verified
                        cancelAdminObservers()
                        if (verified.isAuthorized) {
                            startAdminObservers(verified)
                        }
                    }
                    .onFailure { err ->
                        showToast(err.localizedMessage ?: "Owner bootstrap failed.")
                    }
            } finally {
                _busyAction.value = null
            }
        }
    }

    /**
     * Strictly server-backed one-time team invite acceptance.
     * No client-side fallback exists — server `acceptTeamInvite` verifies token hash & email.
     */
    fun acceptTeamInvite(rawToken: String, onAccepted: () -> Unit = {}) {
        val repo = functionsRepo
        if (repo == null) {
            showToast("Cloud Functions client is not initialized.")
            return
        }
        val cleanToken = rawToken.trim()
        if (cleanToken.isEmpty()) {
            showToast("Enter your invitation token.")
            return
        }
        if (!beginBusyAction("Verifying invite…")) return
        viewModelScope.launch {
            try {
                repo.acceptTeamInvite(cleanToken)
                    .onSuccess { res ->
                        showToast("Invite accepted (${res.vybesRole}). Refreshing credentials…")
                        val verified = adminRepo.verifyAdminSession(forceRefreshToken = true)
                        _session.value = verified
                        cancelAdminObservers()
                        if (verified.isAuthorized) {
                            startAdminObservers(verified)
                        }
                        onAccepted()
                    }
                    .onFailure { err ->
                        showToast(err.localizedMessage ?: "Could not accept invitation.")
                    }
            } finally {
                _busyAction.value = null
            }
        }
    }

    /**
     * Strictly server-backed Storage media prefix deletion (`avatars|posts|reels|stories/{id}/`).
     * Requires `moderate_content` permission and dedicated `vybes-kxzpmr-media` bucket on server.
     */
    fun deleteMediaPrefix(rawPrefix: String) = runAdminAction("Purging media prefix…") { actor ->
        if (!actor.has(AdminPermission.MODERATE_CONTENT)) {
            return@runAdminAction Result.failure(IllegalStateException("Missing moderate_content permission."))
        }
        val repo = functionsRepo
            ?: return@runAdminAction Result.failure(IllegalStateException("Cloud Functions client is not initialized."))
        val normalized = VybesBackendFallbackPolicy.normalizeMediaPrefix(rawPrefix)
        repo.deleteMediaPrefix(normalized).map { res ->
            "Purged ${res.deletedPrefix} from ${res.bucket}"
        }
    }

    fun toggleUserSuspended(target: PublicProfile, suspend: Boolean) = runAdminAction("Updating user…") { actor ->
        adminRepo.suspendOrRestoreUser(actor, target, suspend).map {
            if (suspend) "Suspended @${target.username}" else "Restored @${target.username}"
        }
    }

    fun deleteContent(collection: String, docId: String, reason: String) = runAdminAction("Removing content…") { actor ->
        adminRepo.deleteReportedContent(actor, collection, docId, reason).map {
            "Removed content from $collection"
        }
    }

    fun updateReportStatus(reportId: String, status: String, note: String) = runAdminAction("Updating report…") { actor ->
        adminRepo.updateReportStatus(actor, reportId, status, note).map {
            "Report marked $status"
        }
    }

    fun updateSupportTicketStatus(ticketId: String, status: String, note: String) = runAdminAction("Updating ticket…") { actor ->
        adminRepo.updateSupportTicketStatus(actor, ticketId, status, note).map {
            "Ticket marked $status"
        }
    }

    fun createTeamInvite(
        email: String,
        role: String,
        customRoleId: String,
        permissions: List<String>,
        expiresHours: Int
    ) {
        val actor = _session.value.roleRecord
        if (!_session.value.isAuthorized || actor == null || !actor.isSuperAdmin) {
            showToast("Unauthorized: active Super Admin role required.")
            return
        }
        if (!beginBusyAction("Creating invite…")) return
        viewModelScope.launch {
            try {
                val repo = functionsRepo
                if (repo != null) {
                    val fnRes = repo.createTeamInvite(email, role, customRoleId, permissions, expiresHours)
                    if (fnRes.isSuccess) {
                        val res = fnRes.getOrThrow()
                        _lastGeneratedInviteToken.value = email.trim().lowercase() to res.token
                        showToast("One-time invite created via Cloud Function for ${email.trim()}")
                        return@launch
                    }
                    val err = fnRes.exceptionOrNull()!!
                    if (!VybesBackendFallbackPolicy.shouldFallbackForUndeployedCallable(err)) {
                        showToast(err.localizedMessage ?: "Failed to create invite")
                        return@launch
                    }
                }
                adminRepo.createTeamInvite(actor, email, role, customRoleId, permissions, expiresHours)
                    .onSuccess { token ->
                        _lastGeneratedInviteToken.value = email.trim().lowercase() to token
                        showToast("Invite saved in Firestore (Cloud Functions not deployed/configured yet).")
                    }
                    .onFailure { err -> showToast(err.localizedMessage ?: "Failed to create invite") }
            } finally {
                _busyAction.value = null
            }
        }
    }

    fun revokeInvite(inviteId: String, email: String) = runAdminAction("Revoking invite…") { actor ->
        if (!actor.isSuperAdmin) {
            return@runAdminAction Result.failure(IllegalStateException("Only the Super Admin can revoke invitations."))
        }
        val repo = functionsRepo
        if (repo != null) {
            val fnRes = repo.revokeTeamInvite(inviteId)
            if (fnRes.isSuccess) {
                return@runAdminAction Result.success("Invite revoked for $email")
            }
            val err = fnRes.exceptionOrNull()!!
            if (!VybesBackendFallbackPolicy.shouldFallbackForUndeployedCallable(err)) {
                return@runAdminAction Result.failure(err)
            }
        }
        adminRepo.revokeInvite(actor, inviteId, email).map {
            "Invite revoked in Firestore for $email (Cloud Functions not deployed/configured yet)."
        }
    }

    fun updateTeamMember(
        target: AdminRoleRecord,
        newRole: String,
        newPermissions: List<String>,
        newStatus: String,
        revokeSharedAuthSessions: Boolean = false
    ) = runAdminAction("Updating member…") { actor ->
        if (!actor.isSuperAdmin) {
            return@runAdminAction Result.failure(IllegalStateException("Only the Super Admin can manage team members."))
        }
        val repo = functionsRepo
        if (repo != null) {
            val actions = VybesBackendFallbackPolicy.planTeamMemberActions(
                currentRole = target.role,
                currentPermissions = target.permissions,
                currentStatus = target.status,
                newRole = newRole,
                newPermissions = newPermissions,
                newStatus = newStatus
            )
            var revokedSessions = false
            for (action in actions) {
                val res = repo.manageTeamMember(
                    targetUid = target.userId,
                    action = action,
                    role = if (action == TeamMemberAction.UPDATE) newRole else null,
                    permissions = if (action == TeamMemberAction.UPDATE) newPermissions else null,
                    revokeSharedAuthSessions = if (action == TeamMemberAction.SUSPEND) revokeSharedAuthSessions else false
                )
                if (res.isFailure) {
                    val err = res.exceptionOrNull()!!
                    if (action == actions.first() && VybesBackendFallbackPolicy.shouldFallbackForUndeployedCallable(err)) {
                        return@runAdminAction adminRepo.updateTeamMember(actor, target, newRole, newPermissions, newStatus).map {
                            "Updated ${target.email.ifBlank { target.displayName }} in Firestore (Cloud Functions not deployed/configured yet)."
                        }
                    }
                    return@runAdminAction Result.failure(err)
                }
                if (res.getOrThrow().sharedAuthSessionsRevoked) revokedSessions = true
            }
            val suffix = if (revokedSessions) " (shared Auth sessions revoked)" else ""
            return@runAdminAction Result.success("Updated ${target.email.ifBlank { target.displayName }}$suffix")
        }
        adminRepo.updateTeamMember(actor, target, newRole, newPermissions, newStatus).map {
            "Updated ${target.email.ifBlank { target.displayName }} in Firestore (Cloud Functions not configured yet)."
        }
    }

    fun removeTeamMember(
        target: AdminRoleRecord,
        revokeSharedAuthSessions: Boolean = false
    ) = runAdminAction("Removing member…") { actor ->
        if (!actor.isSuperAdmin) {
            return@runAdminAction Result.failure(IllegalStateException("Only the Super Admin can remove team members."))
        }
        val repo = functionsRepo
        if (repo != null) {
            val fnRes = repo.manageTeamMember(
                targetUid = target.userId,
                action = TeamMemberAction.REMOVE,
                revokeSharedAuthSessions = revokeSharedAuthSessions
            )
            if (fnRes.isSuccess) {
                val suffix = if (fnRes.getOrThrow().sharedAuthSessionsRevoked) " (shared Auth sessions revoked)" else ""
                return@runAdminAction Result.success("Removed ${target.email.ifBlank { target.displayName }} from team$suffix")
            }
            val err = fnRes.exceptionOrNull()!!
            if (!VybesBackendFallbackPolicy.shouldFallbackForUndeployedCallable(err)) {
                return@runAdminAction Result.failure(err)
            }
        }
        adminRepo.removeTeamMember(actor, target).map {
            "Removed ${target.email.ifBlank { target.displayName }} from Firestore (Cloud Functions not deployed/configured yet)."
        }
    }

    fun createCustomRole(name: String, description: String, permissions: List<String>) = runAdminAction { actor ->
        adminRepo.saveCustomRole(actor, name, description, permissions).map {
            "Created custom role \"$name\""
        }
    }

    fun publishAnnouncement(title: String, message: String, audience: String, priority: String) = runAdminAction { actor ->
        adminRepo.publishAnnouncement(actor, title, message, audience, priority).map {
            "Announcement published"
        }
    }

    fun toggleAnnouncement(id: String, active: Boolean) = runAdminAction { actor ->
        adminRepo.toggleAnnouncementActive(actor, id, active).map {
            if (active) "Announcement activated" else "Announcement paused"
        }
    }

    fun savePlatformSettings(settings: PlatformSettings) = runAdminAction { actor ->
        adminRepo.savePlatformSettings(actor, settings).map {
            "Platform settings saved"
        }
    }

    fun saveMusicCuration(config: MusicCurationConfig) = runAdminAction { actor ->
        adminRepo.saveMusicCuration(actor, config).map {
            "Music curation updated live"
        }
    }

    private fun <T> Flow<T>.safeCatch(fallback: T, tag: String): Flow<T> = catch { e ->
        if (e is CancellationException) throw e
        Log.w("AdminViewModel", "Flow error [$tag]: ${e.message}")
        emit(fallback)
    }
}

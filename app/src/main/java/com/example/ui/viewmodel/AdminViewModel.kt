package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firebase.AdminRepository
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
    private val socialVm: SocialViewModel
) : ViewModel() {

    private val _session = MutableStateFlow(AdminAuthSession())
    val session: StateFlow<AdminAuthSession> = _session.asStateFlow()

    private val _verifying = MutableStateFlow(true)
    val verifying: StateFlow<Boolean> = _verifying.asStateFlow()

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

    private inline fun runAdminAction(crossinline block: suspend (AdminRoleRecord) -> Result<String>) {
        val actor = _session.value.roleRecord
        if (!_session.value.isAuthorized || actor == null) {
            showToast("Unauthorized: active admin role required.")
            return
        }
        viewModelScope.launch {
            block(actor)
                .onSuccess { msg -> showToast(msg) }
                .onFailure { err -> showToast(err.localizedMessage ?: "Action failed") }
        }
    }

    fun toggleUserSuspended(target: PublicProfile, suspend: Boolean) = runAdminAction { actor ->
        adminRepo.suspendOrRestoreUser(actor, target, suspend).map {
            if (suspend) "Suspended @${target.username}" else "Restored @${target.username}"
        }
    }

    fun deleteContent(collection: String, docId: String, reason: String) = runAdminAction { actor ->
        adminRepo.deleteReportedContent(actor, collection, docId, reason).map {
            "Removed content from $collection"
        }
    }

    fun updateReportStatus(reportId: String, status: String, note: String) = runAdminAction { actor ->
        adminRepo.updateReportStatus(actor, reportId, status, note).map {
            "Report marked $status"
        }
    }

    fun updateSupportTicketStatus(ticketId: String, status: String, note: String) = runAdminAction { actor ->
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
        if (!_session.value.isAuthorized || actor == null) {
            showToast("Unauthorized: active Super Admin role required.")
            return
        }
        viewModelScope.launch {
            adminRepo.createTeamInvite(actor, email, role, customRoleId, permissions, expiresHours)
                .onSuccess { token ->
                    _lastGeneratedInviteToken.value = email.trim().lowercase() to token
                    showToast("One-time invite created for ${email.trim()}")
                }
                .onFailure { err -> showToast(err.localizedMessage ?: "Failed to create invite") }
        }
    }

    fun revokeInvite(inviteId: String, email: String) = runAdminAction { actor ->
        adminRepo.revokeInvite(actor, inviteId, email).map { "Invite revoked for $email" }
    }

    fun updateTeamMember(
        target: AdminRoleRecord,
        newRole: String,
        newPermissions: List<String>,
        newStatus: String
    ) = runAdminAction { actor ->
        adminRepo.updateTeamMember(actor, target, newRole, newPermissions, newStatus).map {
            "Updated ${target.email.ifBlank { target.displayName }}"
        }
    }

    fun removeTeamMember(target: AdminRoleRecord) = runAdminAction { actor ->
        adminRepo.removeTeamMember(actor, target).map {
            "Removed ${target.email.ifBlank { target.displayName }} from team"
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

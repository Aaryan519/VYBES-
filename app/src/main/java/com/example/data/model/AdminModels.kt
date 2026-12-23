package com.example.data.model

import com.google.firebase.Timestamp

/**
 * Primary Super Admin identity constant for display / server verification reference ONLY.
 * IMPORTANT: Client code NEVER grants admin access by matching this email string alone.
 * Authorization strictly requires trusted server-issued custom claims or an existing
 * server-provisioned `admin_roles/{uid}` document.
 */
const val VYBES_SUPER_ADMIN_EMAIL = "imaryan315@gmail.com"

enum class AdminRole(
    val id: String,
    val displayName: String,
    val description: String,
    val defaultPermissions: Set<AdminPermission>
) {
    SUPER_ADMIN(
        id = "SUPER_ADMIN",
        displayName = "Owner / Super Admin",
        description = "Full platform control. Cannot be removed or demoted.",
        defaultPermissions = AdminPermission.entries.toSet()
    ),
    ADMIN(
        id = "ADMIN",
        displayName = "Admin",
        description = "Manage users, reports, content, announcements, and platform operations.",
        defaultPermissions = setOf(
            AdminPermission.VIEW_OVERVIEW,
            AdminPermission.MANAGE_USERS,
            AdminPermission.MODERATE_CONTENT,
            AdminPermission.MANAGE_REPORTS,
            AdminPermission.MANAGE_MUSIC,
            AdminPermission.VIEW_ANALYTICS,
            AdminPermission.MANAGE_ANNOUNCEMENTS,
            AdminPermission.VIEW_AUDIT_LOGS
        )
    ),
    MODERATOR(
        id = "MODERATOR",
        displayName = "Moderator",
        description = "Review reports and moderate posts, comments, Stories, and Reels.",
        defaultPermissions = setOf(
            AdminPermission.VIEW_OVERVIEW,
            AdminPermission.MODERATE_CONTENT,
            AdminPermission.MANAGE_REPORTS,
            AdminPermission.VIEW_AUDIT_LOGS
        )
    ),
    MUSIC_MANAGER(
        id = "MUSIC_MANAGER",
        displayName = "Music Manager",
        description = "Manage music discovery, featured playlists, moods, genres, and shelves.",
        defaultPermissions = setOf(
            AdminPermission.VIEW_OVERVIEW,
            AdminPermission.MANAGE_MUSIC,
            AdminPermission.VIEW_ANALYTICS
        )
    ),
    SUPPORT(
        id = "SUPPORT",
        displayName = "Support Team",
        description = "Handle support requests and basic account assistance without sensitive PII.",
        defaultPermissions = setOf(
            AdminPermission.VIEW_OVERVIEW,
            AdminPermission.MANAGE_SUPPORT,
            AdminPermission.MANAGE_REPORTS
        )
    ),
    ANALYTICS(
        id = "ANALYTICS",
        displayName = "Analytics Team",
        description = "Read-only access to platform statistics and performance reports.",
        defaultPermissions = setOf(
            AdminPermission.VIEW_OVERVIEW,
            AdminPermission.VIEW_ANALYTICS
        )
    );

    companion object {
        fun fromId(id: String?): AdminRole? =
            entries.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) }
    }
}

enum class AdminPermission(val key: String, val label: String) {
    VIEW_OVERVIEW("view_overview", "View Dashboard Overview"),
    MANAGE_USERS("manage_users", "Suspend & Restore Users"),
    MODERATE_CONTENT("moderate_content", "Moderate Posts, Stories & Reels"),
    MANAGE_REPORTS("manage_reports", "Review Content Reports"),
    MANAGE_SUPPORT("manage_support", "Handle Support Tickets"),
    MANAGE_MUSIC("manage_music", "Manage Music & Recommendations"),
    MANAGE_TEAM("manage_team", "Invite & Manage Team Members"),
    MANAGE_ROLES("manage_roles", "Create & Edit Custom Roles"),
    VIEW_ANALYTICS("view_analytics", "View Analytics & Reports"),
    MANAGE_ANNOUNCEMENTS("manage_announcements", "Send Announcements & Notices"),
    MANAGE_SETTINGS("manage_settings", "Edit Platform Settings"),
    VIEW_AUDIT_LOGS("view_audit_logs", "View Administrative Audit Logs");

    companion object {
        fun fromKeys(keys: List<String>): Set<AdminPermission> =
            keys.mapNotNull { k -> entries.firstOrNull { it.key == k } }.toSet()
    }
}

data class AdminRoleRecord(
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val role: String = "",
    val customRoleId: String = "",
    val permissions: List<String> = emptyList(),
    val status: String = "ACTIVE", // ACTIVE | SUSPENDED | REVOKED
    val protectedOwner: Boolean = false,
    val mfaRequired: Boolean = false,
    val assignedBy: String = "",
    val assignedAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    val isActive: Boolean get() = status == "ACTIVE"
    val isSuperAdmin: Boolean get() = protectedOwner || role == AdminRole.SUPER_ADMIN.id

    fun effectivePermissions(): Set<AdminPermission> {
        if (!isActive) return emptySet()
        if (isSuperAdmin) return AdminPermission.entries.toSet()
        val fromList = AdminPermission.fromKeys(permissions)
        if (fromList.isNotEmpty()) return fromList
        return AdminRole.fromId(role)?.defaultPermissions.orEmpty()
    }

    fun has(permission: AdminPermission): Boolean =
        isActive && (isSuperAdmin || effectivePermissions().contains(permission))
}

data class CustomRoleDefinition(
    val id: String = "",
    val name: String = "",
    val description: String = "",
    val permissions: List<String> = emptyList(),
    val createdBy: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

data class AdminInvite(
    val id: String = "",
    val email: String = "",
    val role: String = AdminRole.MODERATOR.id,
    val customRoleId: String = "",
    val permissions: List<String> = emptyList(),
    val tokenHash: String = "",
    val tokenPreview: String = "",
    val status: String = "PENDING", // PENDING | ACCEPTED | REVOKED | EXPIRED
    val invitedByUid: String = "",
    val invitedByEmail: String = "",
    val expiresAtMs: Long = 0L,
    val acceptedByUid: String = "",
    val createdAt: Timestamp? = null
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        expiresAtMs > 0L && nowMs > expiresAtMs

    fun canAccept(callerEmail: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        status == "PENDING" && !isExpired(nowMs) &&
            email.trim().equals(callerEmail.trim(), ignoreCase = true)
}

data class AuditLogEntry(
    val id: String = "",
    val actorUid: String = "",
    val actorName: String = "",
    val actorRole: String = "",
    val action: String = "",
    val targetType: String = "",
    val targetId: String = "",
    val summary: String = "",
    val createdAt: Timestamp? = null
)

data class PlatformAnnouncement(
    val id: String = "",
    val title: String = "",
    val message: String = "",
    val audience: String = "ALL", // ALL | CREATORS | ADMINS
    val priority: String = "NORMAL", // NORMAL | HIGH
    val active: Boolean = true,
    val createdBy: String = "",
    val createdAt: Timestamp? = null
)

data class PlatformSettings(
    val id: String = "global",
    val maintenanceMode: Boolean = false,
    val registrationsOpen: Boolean = true,
    val requireAdminMfa: Boolean = false,
    val musicPersonalizationDefault: Boolean = true,
    val maxCarouselPhotos: Int = 5,
    val storageQuotaMb: Int = 5120,
    val storageNote: String = "Requires Firebase Storage bucket provisioning in Console",
    val updatedBy: String = "",
    val updatedAt: Timestamp? = null
)

data class MusicCurationConfig(
    val id: String = "global",
    val featuredArtists: List<String> = listOf("Arijit Singh", "The Weeknd", "AP Dhillon", "Shreya Ghoshal"),
    val featuredMoods: List<String> = listOf("Happy", "Romantic", "Chill", "Workout", "Focus", "Party"),
    val featuredGenres: List<String> = listOf("Pop", "Hip-Hop", "Lo-Fi", "Bollywood", "Punjabi", "Electronic", "Indie", "Acoustic"),
    val enabledSections: List<String> = listOf(
        "Made for You",
        "Recommended for You",
        "Because You Listened To",
        "Your Daily Mix",
        "Discover New Music",
        "Similar Artists",
        "Trending in Your Taste",
        "Recently Played",
        "Your Favourite Genres",
        "Songs You Might Like"
    ),
    val featuredPlaylistIds: List<String> = emptyList(),
    val promoBannerTitle: String = "VYBES Sound Curations",
    val promoBannerSubtitle: String = "Mood mixes tuned to your listening vibe",
    val updatedBy: String = "",
    val updatedAt: Timestamp? = null
)

data class AdminDashboardStats(
    val totalUsers: Int = 0,
    val dailyActiveUsers: Int = 0,
    val monthlyActiveUsers: Int = 0,
    val newRegistrations7d: Int = 0,
    val totalPosts: Int = 0,
    val totalStories: Int = 0,
    val totalReels: Int = 0,
    val totalPlaylists: Int = 0,
    val estimatedMusicPlays: Int = 0,
    val pendingReports: Int = 0,
    val openSupportTickets: Int = 0,
    val suspendedUsers: Int = 0,
    val mediaStorageEstimateKb: Long = 0L,
    val platformHealth: String = "Operational"
)

data class DailyMetricPoint(
    val label: String,
    val registrations: Int,
    val engagement: Int,
    val musicPlays: Int
)

data class AdminAuthSession(
    val isAuthorized: Boolean = false,
    val roleRecord: AdminRoleRecord? = null,
    val source: String = "NONE", // CUSTOM_CLAIM | ROLE_DOC | NONE
    val cloudFunctionsConfigured: Boolean = false
) {
    fun can(permission: AdminPermission): Boolean =
        isAuthorized && (roleRecord?.has(permission) == true)

    val isSuperAdmin: Boolean
        get() = isAuthorized && (roleRecord?.isSuperAdmin == true)
}

/** Pure RBAC guard helpers suitable for unit testing and UI gating. */
object AdminSecurityGuards {
    fun canModifyTeamMember(actor: AdminRoleRecord, target: AdminRoleRecord): Boolean {
        if (!actor.isActive) return false
        if (target.protectedOwner || target.role == AdminRole.SUPER_ADMIN.id) return false
        return actor.isSuperAdmin || actor.has(AdminPermission.MANAGE_TEAM)
    }

    fun canAssignRole(actor: AdminRoleRecord, roleId: String): Boolean {
        if (!actor.isActive) return false
        if (roleId == AdminRole.SUPER_ADMIN.id) return false
        return actor.isSuperAdmin || actor.has(AdminPermission.MANAGE_TEAM)
    }

    fun canDemoteOrRemove(actor: AdminRoleRecord, target: AdminRoleRecord): Boolean =
        canModifyTeamMember(actor, target)

    fun sanitizeInviteTokenInput(raw: String): String =
        raw.trim().replace(Regex("[^a-zA-Z0-9_-]"), "").take(128)

    fun sha256Hex(input: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        val bytes = md.digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}

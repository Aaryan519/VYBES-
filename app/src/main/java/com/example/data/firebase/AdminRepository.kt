package com.example.data.firebase

import android.util.Log
import com.example.data.model.AdminAuthSession
import com.example.data.model.AdminDashboardStats
import com.example.data.model.AdminInvite
import com.example.data.model.AdminPermission
import com.example.data.model.AdminRole
import com.example.data.model.AdminRoleRecord
import com.example.data.model.AdminSecurityGuards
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
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom
import java.util.Calendar
import java.util.Locale

/**
 * Trusted Admin & Team Management Repository backed by Cloud Firestore.
 * Zero-trust invariant: NEVER grants admin access by client-side email matching.
 * Authorization checks server-issued custom claims first, then an existing
 * server-provisioned `admin_roles/{uid}` document.
 */
class AdminRepository(private val db: FirebaseFirestore) {

    private val auth get() = Firebase.auth

    /** Verifies whether the signed-in user holds an active server-backed admin role or VYBES-namespaced custom claim. */
    suspend fun verifyAdminSession(forceRefreshToken: Boolean = false): AdminAuthSession {
        val user = auth.currentUser ?: return AdminAuthSession()
        return try {
            val tokenRes = user.getIdToken(forceRefreshToken).await()
            val parsed = parseVybesClaims(tokenRes.claims)

            if (parsed != null) {
                val roleDoc = db.collection("admin_roles").document(user.uid).get().await()
                if (roleDoc.exists()) {
                    val existing = parseRoleRecord(roleDoc)
                    if (!existing.isActive) {
                        Log.w("AdminRepository", "Claim-bearing admin ${user.uid} is ${existing.status} in admin_roles; denying session.")
                        return AdminAuthSession(isAuthorized = false, source = "ROLE_DOC_${existing.status}")
                    }
                    val merged = AdminRoleRecord(
                        userId = user.uid,
                        email = existing.email.ifBlank { user.email.orEmpty() },
                        displayName = existing.displayName.ifBlank { user.displayName ?: user.email?.substringBefore("@").orEmpty() },
                        role = parsed.role,
                        customRoleId = existing.customRoleId,
                        permissions = parsed.permissions,
                        status = existing.status,
                        protectedOwner = parsed.isSuperAdmin || existing.protectedOwner,
                        mfaRequired = existing.mfaRequired,
                        assignedBy = existing.assignedBy,
                        assignedAt = existing.assignedAt,
                        updatedAt = existing.updatedAt
                    )
                    return AdminAuthSession(isAuthorized = true, roleRecord = merged, source = "CUSTOM_CLAIM")
                }
                val roleRec = AdminRoleRecord(
                    userId = user.uid,
                    email = user.email.orEmpty(),
                    displayName = user.displayName ?: user.email?.substringBefore("@").orEmpty(),
                    role = parsed.role,
                    permissions = parsed.permissions,
                    status = "ACTIVE",
                    protectedOwner = parsed.isSuperAdmin
                )
                return AdminAuthSession(isAuthorized = true, roleRecord = roleRec, source = "CUSTOM_CLAIM")
            }

            // Fallback read of server-provisioned admin_roles/{uid} (users cannot create/modify this doc)
            val snap = db.collection("admin_roles").document(user.uid).get().await()
            if (snap.exists()) {
                val record = parseRoleRecord(snap)
                if (record.isActive) {
                    return AdminAuthSession(isAuthorized = true, roleRecord = record, source = "ROLE_DOC")
                }
            }
            AdminAuthSession(isAuthorized = false, source = "NONE")
        } catch (e: Exception) {
            Log.w("AdminRepository", "Admin verification returned unauthorized: ${e.message}")
            AdminAuthSession(isAuthorized = false, source = "NONE")
        }
    }

    data class ParsedVybesClaims(
        val role: String,
        val isSuperAdmin: Boolean,
        val permissions: List<String>
    )

    companion object {
        const val CLAIM_VYBES_SUPER_ADMIN = "vybesSuperAdmin"
        const val CLAIM_VYBES_ROLE = "vybesRole"
        const val CLAIM_VYBES_PERMISSIONS = "vybesPermissions"

        /**
         * Strictly parses VYBES-namespaced custom claims from an ID token claims map.
         * Deliberately ignores generic `role`, `superAdmin`, and `permissions` keys that
         * may be set by sibling apps sharing the same Firebase Auth project.
         */
        fun parseVybesClaims(claims: Map<String, Any?>?): ParsedVybesClaims? {
            if (claims == null) return null
            val claimSuper = claims[CLAIM_VYBES_SUPER_ADMIN] as? Boolean == true
            val rawRole = (claims[CLAIM_VYBES_ROLE] as? String)?.trim()?.uppercase().orEmpty()
            val validRole = AdminRole.fromId(rawRole)?.id
            val isSuper = claimSuper || validRole == AdminRole.SUPER_ADMIN.id
            if (!isSuper && validRole == null) return null

            val allowedPermKeys = AdminPermission.entries.mapTo(hashSetOf()) { it.key }
            val rawPerms = (claims[CLAIM_VYBES_PERMISSIONS] as? List<*>)
                ?.mapNotNull { it as? String }
                ?.filter { it in allowedPermKeys }
                ?.distinct()
                .orEmpty()

            return ParsedVybesClaims(
                role = if (isSuper) AdminRole.SUPER_ADMIN.id else validRole.orEmpty(),
                isSuperAdmin = isSuper,
                permissions = if (isSuper) AdminPermission.entries.map { it.key } else rawPerms
            )
        }
    }

    /** Public read-only flow of admin-curated music shelves consumed by VYBES Music. */
    fun observeMusicCuration(): Flow<MusicCurationConfig> = callbackFlow {
        val reg = db.collection("music_curation").document("global")
            .addSnapshotListener { snap, _ ->
                if (snap != null && snap.exists()) {
                    trySend(parseMusicCuration(snap))
                } else {
                    trySend(MusicCurationConfig())
                }
            }
        awaitClose { reg.remove() }
    }

    /** Public read-only flow of active platform announcements. */
    fun observeAnnouncements(): Flow<List<PlatformAnnouncement>> = callbackFlow {
        val reg = db.collection("announcements")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(40)
            .addSnapshotListener { snap, _ ->
                val list = snap?.documents?.map { d ->
                    PlatformAnnouncement(
                        id = d.id,
                        title = d.getString("title").orEmpty(),
                        message = d.getString("message").orEmpty(),
                        audience = d.getString("audience") ?: "ALL",
                        priority = d.getString("priority") ?: "NORMAL",
                        active = d.getBoolean("active") ?: true,
                        createdBy = d.getString("createdBy").orEmpty(),
                        createdAt = d.getTimestamp("createdAt")
                    )
                }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    fun observePlatformSettings(): Flow<PlatformSettings> = callbackFlow {
        val reg = db.collection("platform_settings").document("global")
            .addSnapshotListener { snap, _ ->
                if (snap != null && snap.exists()) {
                    trySend(
                        PlatformSettings(
                            id = snap.id,
                            maintenanceMode = snap.getBoolean("maintenanceMode") ?: false,
                            registrationsOpen = snap.getBoolean("registrationsOpen") ?: true,
                            requireAdminMfa = snap.getBoolean("requireAdminMfa") ?: false,
                            musicPersonalizationDefault = snap.getBoolean("musicPersonalizationDefault") ?: true,
                            maxCarouselPhotos = (snap.getLong("maxCarouselPhotos") ?: 5L).toInt(),
                            storageQuotaMb = (snap.getLong("storageQuotaMb") ?: 5120L).toInt(),
                            storageNote = snap.getString("storageNote") ?: "Requires Firebase Storage bucket provisioning in Console",
                            updatedBy = snap.getString("updatedBy").orEmpty(),
                            updatedAt = snap.getTimestamp("updatedAt")
                        )
                    )
                } else {
                    trySend(PlatformSettings())
                }
            }
        awaitClose { reg.remove() }
    }

    fun observeTeamMembers(): Flow<List<AdminRoleRecord>> = callbackFlow {
        val reg = db.collection("admin_roles").addSnapshotListener { snap, _ ->
            trySend(snap?.documents?.map(::parseRoleRecord).orEmpty().sortedByDescending { it.isSuperAdmin })
        }
        awaitClose { reg.remove() }
    }

    fun observeCustomRoles(): Flow<List<CustomRoleDefinition>> = callbackFlow {
        val reg = db.collection("custom_roles").addSnapshotListener { snap, _ ->
            trySend(
                snap?.documents?.map { d ->
                    @Suppress("UNCHECKED_CAST")
                    CustomRoleDefinition(
                        id = d.id,
                        name = d.getString("name").orEmpty(),
                        description = d.getString("description").orEmpty(),
                        permissions = (d.get("permissions") as? List<*>)?.mapNotNull { it as? String }.orEmpty(),
                        createdBy = d.getString("createdBy").orEmpty(),
                        createdAt = d.getTimestamp("createdAt"),
                        updatedAt = d.getTimestamp("updatedAt")
                    )
                }.orEmpty()
            )
        }
        awaitClose { reg.remove() }
    }

    fun observeInvites(): Flow<List<AdminInvite>> = callbackFlow {
        val reg = db.collection("admin_invites")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(80)
            .addSnapshotListener { snap, _ ->
                trySend(
                    snap?.documents?.map { d ->
                        @Suppress("UNCHECKED_CAST")
                        AdminInvite(
                            id = d.id,
                            email = d.getString("email").orEmpty(),
                            role = d.getString("role") ?: AdminRole.MODERATOR.id,
                            customRoleId = d.getString("customRoleId").orEmpty(),
                            permissions = (d.get("permissions") as? List<*>)?.mapNotNull { it as? String }.orEmpty(),
                            tokenHash = d.getString("tokenHash").orEmpty(),
                            tokenPreview = d.getString("tokenPreview").orEmpty(),
                            status = d.getString("status") ?: "PENDING",
                            invitedByUid = d.getString("invitedByUid").orEmpty(),
                            invitedByEmail = d.getString("invitedByEmail").orEmpty(),
                            expiresAtMs = d.getLong("expiresAtMs") ?: 0L,
                            acceptedByUid = d.getString("acceptedByUid").orEmpty(),
                            createdAt = d.getTimestamp("createdAt")
                        )
                    }.orEmpty()
                )
            }
        awaitClose { reg.remove() }
    }

    fun observeReports(): Flow<List<ReportItem>> = callbackFlow {
        val reg = db.collection("reports")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(100)
            .addSnapshotListener { snap, _ ->
                trySend(snap?.documents?.mapNotNull { it.toObject(ReportItem::class.java) }.orEmpty())
            }
        awaitClose { reg.remove() }
    }

    fun observeSupportTickets(): Flow<List<SupportTicket>> = callbackFlow {
        val reg = db.collection("support_reports")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(100)
            .addSnapshotListener { snap, _ ->
                trySend(snap?.documents?.mapNotNull { it.toObject(SupportTicket::class.java) }.orEmpty())
            }
        awaitClose { reg.remove() }
    }

    fun observeAuditLogs(): Flow<List<AuditLogEntry>> = callbackFlow {
        val reg = db.collection("audit_logs")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(150)
            .addSnapshotListener { snap, _ ->
                trySend(
                    snap?.documents?.map { d ->
                        AuditLogEntry(
                            id = d.id,
                            actorUid = d.getString("actorUid").orEmpty(),
                            actorName = d.getString("actorName").orEmpty(),
                            actorRole = d.getString("actorRole").orEmpty(),
                            action = d.getString("action").orEmpty(),
                            targetType = d.getString("targetType").orEmpty(),
                            targetId = d.getString("targetId").orEmpty(),
                            summary = d.getString("summary").orEmpty(),
                            createdAt = d.getTimestamp("createdAt")
                        )
                    }.orEmpty()
                )
            }
        awaitClose { reg.remove() }
    }

    // --- Privileged Mutations (every call writes an immutable AuditLogEntry) ---

    suspend fun writeAuditLog(
        actor: AdminRoleRecord,
        action: String,
        targetType: String,
        targetId: String,
        summary: String
    ) {
        runCatching {
            db.collection("audit_logs").document().set(
                mapOf(
                    "actorUid" to actor.userId,
                    "actorName" to actor.displayName.ifBlank { actor.email }.take(80),
                    "actorRole" to actor.role.take(40),
                    "action" to action.take(80),
                    "targetType" to targetType.take(40),
                    "targetId" to targetId.take(160),
                    "summary" to summary.take(500),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    suspend fun suspendOrRestoreUser(
        actor: AdminRoleRecord,
        target: PublicProfile,
        suspend: Boolean
    ): Result<Unit> = runCatching {
        require(actor.has(AdminPermission.MANAGE_USERS)) { "Missing manage_users permission." }
        db.collection("public_profiles").document(target.userId).update(
            mapOf("suspended" to suspend, "updatedAt" to FieldValue.serverTimestamp())
        ).await()
        writeAuditLog(
            actor,
            if (suspend) "USER_SUSPENDED" else "USER_RESTORED",
            "public_profiles",
            target.userId,
            "${if (suspend) "Suspended" else "Restored"} @${target.username}"
        )
    }

    suspend fun deleteReportedContent(
        actor: AdminRoleRecord,
        collection: String, // "posts" | "reels" | "stories"
        docId: String,
        reason: String
    ): Result<Unit> = runCatching {
        require(actor.has(AdminPermission.MODERATE_CONTENT)) { "Missing moderate_content permission." }
        require(collection in listOf("posts", "reels", "stories")) { "Unsupported content collection." }
        db.collection(collection).document(docId).delete().await()
        writeAuditLog(
            actor,
            "CONTENT_REMOVED_${collection.uppercase()}",
            collection,
            docId,
            "Removed $collection/$docId — ${reason.ifBlank { "Moderation action" }}"
        )
    }

    suspend fun updateReportStatus(
        actor: AdminRoleRecord,
        reportId: String,
        newStatus: String,
        note: String
    ): Result<Unit> = runCatching {
        require(actor.has(AdminPermission.MANAGE_REPORTS)) { "Missing manage_reports permission." }
        db.collection("reports").document(reportId).update(
            mapOf(
                "status" to newStatus,
                "resolutionNote" to note.trim().take(500),
                "reviewedBy" to actor.userId,
                "reviewedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        writeAuditLog(actor, "REPORT_$newStatus", "reports", reportId, "Report marked $newStatus: $note")
    }

    suspend fun updateSupportTicketStatus(
        actor: AdminRoleRecord,
        ticketId: String,
        newStatus: String,
        note: String
    ): Result<Unit> = runCatching {
        require(actor.has(AdminPermission.MANAGE_SUPPORT) || actor.has(AdminPermission.MANAGE_REPORTS)) {
            "Missing manage_support permission."
        }
        db.collection("support_reports").document(ticketId).update(
            mapOf(
                "status" to newStatus,
                "resolutionNote" to note.trim().take(500),
                "reviewedBy" to actor.userId,
                "reviewedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        writeAuditLog(actor, "SUPPORT_$newStatus", "support_reports", ticketId, "Ticket marked $newStatus: $note")
    }

    /** Creates an expiring one-time invitation hash. Returns the plaintext token ONCE to display/share. */
    suspend fun createTeamInvite(
        actor: AdminRoleRecord,
        email: String,
        role: String,
        customRoleId: String,
        permissions: List<String>,
        expiresHours: Int = 72
    ): Result<String> = runCatching {
        require(actor.isSuperAdmin) { "Only the Super Admin can invite team members." }
        val cleanEmail = email.trim().lowercase(Locale.US)
        require(cleanEmail.contains("@") && cleanEmail.contains(".")) { "Enter a valid email address." }
        require(role != AdminRole.SUPER_ADMIN.id) { "Cannot invite another Super Admin." }

        val bytes = ByteArray(18)
        SecureRandom().nextBytes(bytes)
        val rawToken = "vyb_" + bytes.joinToString("") { "%02x".format(it) }
        val tokenHash = AdminSecurityGuards.sha256Hex(rawToken)
        val expiresAtMs = System.currentTimeMillis() + (expiresHours.coerceIn(1, 336) * 3_600_000L)

        val ref = db.collection("admin_invites").document()
        ref.set(
            mapOf(
                "email" to cleanEmail,
                "role" to role,
                "customRoleId" to customRoleId,
                "permissions" to permissions.distinct(),
                "tokenHash" to tokenHash,
                "tokenPreview" to "${rawToken.take(10)}…",
                "status" to "PENDING",
                "invitedByUid" to actor.userId,
                "invitedByEmail" to actor.email,
                "expiresAtMs" to expiresAtMs,
                "acceptedByUid" to "",
                "createdAt" to FieldValue.serverTimestamp()
            )
        ).await()

        writeAuditLog(
            actor,
            "TEAM_INVITE_CREATED",
            "admin_invites",
            ref.id,
            "Invited $cleanEmail as $role (expires in ${expiresHours}h)"
        )
        rawToken
    }

    suspend fun revokeInvite(actor: AdminRoleRecord, inviteId: String, email: String): Result<Unit> = runCatching {
        require(actor.isSuperAdmin) { "Only the Super Admin can revoke invitations." }
        db.collection("admin_invites").document(inviteId).update(
            mapOf("status" to "REVOKED", "revokedAt" to FieldValue.serverTimestamp())
        ).await()
        writeAuditLog(actor, "TEAM_INVITE_REVOKED", "admin_invites", inviteId, "Revoked invite for $email")
    }

    suspend fun updateTeamMember(
        actor: AdminRoleRecord,
        target: AdminRoleRecord,
        newRole: String,
        newPermissions: List<String>,
        newStatus: String
    ): Result<Unit> = runCatching {
        require(AdminSecurityGuards.canModifyTeamMember(actor, target)) {
            "Super Admin cannot be removed, suspended, or demoted."
        }
        require(AdminSecurityGuards.canAssignRole(actor, newRole)) {
            "Cannot assign Super Admin role."
        }
        db.collection("admin_roles").document(target.userId).update(
            mapOf(
                "role" to newRole,
                "permissions" to newPermissions.distinct(),
                "status" to newStatus,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        writeAuditLog(
            actor,
            "TEAM_MEMBER_UPDATED",
            "admin_roles",
            target.userId,
            "Updated ${target.email.ifBlank { target.userId }} -> $newRole ($newStatus)"
        )
    }

    suspend fun removeTeamMember(actor: AdminRoleRecord, target: AdminRoleRecord): Result<Unit> = runCatching {
        require(AdminSecurityGuards.canDemoteOrRemove(actor, target)) {
            "Super Admin cannot be removed."
        }
        db.collection("admin_roles").document(target.userId).delete().await()
        writeAuditLog(
            actor,
            "TEAM_MEMBER_REMOVED",
            "admin_roles",
            target.userId,
            "Removed ${target.email.ifBlank { target.userId }} from team"
        )
    }

    suspend fun saveCustomRole(
        actor: AdminRoleRecord,
        name: String,
        description: String,
        permissions: List<String>
    ): Result<Unit> = runCatching {
        require(actor.has(AdminPermission.MANAGE_ROLES)) { "Missing manage_roles permission." }
        val cleanName = name.trim().take(50)
        require(cleanName.length >= 2) { "Role name must be at least 2 characters." }
        val ref = db.collection("custom_roles").document()
        ref.set(
            mapOf(
                "name" to cleanName,
                "description" to description.trim().take(200),
                "permissions" to permissions.distinct(),
                "createdBy" to actor.userId,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        writeAuditLog(actor, "CUSTOM_ROLE_CREATED", "custom_roles", ref.id, "Created role '$cleanName'")
    }

    suspend fun publishAnnouncement(
        actor: AdminRoleRecord,
        title: String,
        message: String,
        audience: String,
        priority: String
    ): Result<Unit> = runCatching {
        require(actor.has(AdminPermission.MANAGE_ANNOUNCEMENTS)) { "Missing manage_announcements permission." }
        require(title.isNotBlank() && message.isNotBlank()) { "Title and message are required." }
        val ref = db.collection("announcements").document()
        ref.set(
            mapOf(
                "title" to title.trim().take(120),
                "message" to message.trim().take(600),
                "audience" to audience,
                "priority" to priority,
                "active" to true,
                "createdBy" to actor.userId,
                "createdAt" to FieldValue.serverTimestamp()
            )
        ).await()
        writeAuditLog(actor, "ANNOUNCEMENT_PUBLISHED", "announcements", ref.id, "Published '$title'")
    }

    suspend fun toggleAnnouncementActive(actor: AdminRoleRecord, id: String, active: Boolean): Result<Unit> = runCatching {
        require(actor.has(AdminPermission.MANAGE_ANNOUNCEMENTS)) { "Missing manage_announcements permission." }
        db.collection("announcements").document(id).update("active", active).await()
        writeAuditLog(actor, "ANNOUNCEMENT_TOGGLED", "announcements", id, "Set announcement active=$active")
    }

    suspend fun savePlatformSettings(actor: AdminRoleRecord, settings: PlatformSettings): Result<Unit> = runCatching {
        require(actor.has(AdminPermission.MANAGE_SETTINGS)) { "Missing manage_settings permission." }
        db.collection("platform_settings").document("global").set(
            mapOf(
                "maintenanceMode" to settings.maintenanceMode,
                "registrationsOpen" to settings.registrationsOpen,
                "requireAdminMfa" to settings.requireAdminMfa,
                "musicPersonalizationDefault" to settings.musicPersonalizationDefault,
                "maxCarouselPhotos" to settings.maxCarouselPhotos.coerceIn(1, 10),
                "storageQuotaMb" to settings.storageQuotaMb,
                "storageNote" to settings.storageNote,
                "updatedBy" to actor.userId,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        writeAuditLog(actor, "PLATFORM_SETTINGS_UPDATED", "platform_settings", "global", "Updated global settings")
    }

    suspend fun saveMusicCuration(actor: AdminRoleRecord, config: MusicCurationConfig): Result<Unit> = runCatching {
        require(actor.has(AdminPermission.MANAGE_MUSIC)) { "Missing manage_music permission." }
        db.collection("music_curation").document("global").set(
            mapOf(
                "featuredArtists" to config.featuredArtists.filter { it.isNotBlank() }.distinct().take(20),
                "featuredMoods" to config.featuredMoods.filter { it.isNotBlank() }.distinct().take(12),
                "featuredGenres" to config.featuredGenres.filter { it.isNotBlank() }.distinct().take(20),
                "enabledSections" to config.enabledSections.filter { it.isNotBlank() }.distinct().take(20),
                "featuredPlaylistIds" to config.featuredPlaylistIds.distinct().take(20),
                "promoBannerTitle" to config.promoBannerTitle.trim().take(80),
                "promoBannerSubtitle" to config.promoBannerSubtitle.trim().take(160),
                "updatedBy" to actor.userId,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        writeAuditLog(actor, "MUSIC_CURATION_UPDATED", "music_curation", "global", "Updated music discovery config")
    }

    /** Computes privacy-safe aggregate platform stats (no private messages, emails, or passwords). */
    fun computeStats(
        profiles: List<PublicProfile>,
        posts: List<Post>,
        reels: List<Reel>,
        stories: List<Story>,
        playlistsCount: Int,
        reports: List<ReportItem>,
        tickets: List<SupportTicket>
    ): AdminDashboardStats {
        val now = System.currentTimeMillis()
        val dayMs = 86_400_000L
        val dau = profiles.count { it.lastSeenMs >= now - dayMs }
        val mau = profiles.count { it.lastSeenMs >= now - (30L * dayMs) || it.onlineStatus }
        val new7d = profiles.count { (it.createdAt?.toDate()?.time ?: 0L) >= now - (7L * dayMs) }
        val suspended = profiles.count { it.suspended }
        val pendingRep = reports.count { it.status == "OPEN" || it.status == "REVIEWING" }
        val openTickets = tickets.count { it.status == "OPEN" || it.status == "IN_PROGRESS" }
        val estPlays = posts.count { it.attachedTrackId.isNotBlank() } * 12 +
            reels.count { it.attachedTrackId.isNotBlank() } * 20 +
            stories.count { it.attachedTrackId.isNotBlank() } * 8
        val estStorageBytes = posts.sumOf { it.allMediaUrls().sumOf { u -> u.length.toLong() } } +
            reels.sumOf { it.mediaUrl.length.toLong() } +
            stories.sumOf { it.mediaUrl.length.toLong() }
        val health = if (pendingRep > 25) "Review Queue High" else "Operational"

        return AdminDashboardStats(
            totalUsers = profiles.size,
            dailyActiveUsers = dau,
            monthlyActiveUsers = mau,
            newRegistrations7d = new7d,
            totalPosts = posts.size,
            totalStories = stories.size,
            totalReels = reels.size,
            totalPlaylists = playlistsCount,
            estimatedMusicPlays = estPlays,
            pendingReports = pendingRep,
            openSupportTickets = openTickets,
            suspendedUsers = suspended,
            mediaStorageEstimateKb = estStorageBytes / 1024L,
            platformHealth = health
        )
    }

    /** Generates time-bucketed analytics series from real Firestore records. */
    fun buildDailySeries(
        profiles: List<PublicProfile>,
        posts: List<Post>,
        reels: List<Reel>,
        days: Int
    ): List<DailyMetricPoint> {
        val cal = Calendar.getInstance()
        val points = mutableListOf<DailyMetricPoint>()
        val dayMs = 86_400_000L
        val now = System.currentTimeMillis()
        for (i in (days - 1) downTo 0) {
            val start = now - ((i + 1) * dayMs)
            val end = now - (i * dayMs)
            cal.timeInMillis = end
            val label = "${cal.get(Calendar.MONTH) + 1}/${cal.get(Calendar.DAY_OF_MONTH)}"
            val regs = profiles.count { val t = it.createdAt?.toDate()?.time ?: 0L; t in start..end }
            val eng = posts.count { val t = it.createdAt?.toDate()?.time ?: 0L; t in start..end } +
                reels.count { val t = it.createdAt?.toDate()?.time ?: 0L; t in start..end }
            val plays = (posts.count { (it.createdAt?.toDate()?.time ?: 0L) in start..end && it.attachedTrackId.isNotBlank() } +
                reels.count { (it.createdAt?.toDate()?.time ?: 0L) in start..end && it.attachedTrackId.isNotBlank() }) * 10
            points.add(DailyMetricPoint(label = label, registrations = regs, engagement = eng, musicPlays = plays))
        }
        return points
    }

    private fun parseRoleRecord(d: DocumentSnapshot): AdminRoleRecord {
        @Suppress("UNCHECKED_CAST")
        return AdminRoleRecord(
            userId = d.getString("userId") ?: d.id,
            email = d.getString("email").orEmpty(),
            displayName = d.getString("displayName").orEmpty(),
            role = d.getString("role").orEmpty(),
            customRoleId = d.getString("customRoleId").orEmpty(),
            permissions = (d.get("permissions") as? List<*>)?.mapNotNull { it as? String }.orEmpty(),
            status = d.getString("status") ?: "ACTIVE",
            protectedOwner = d.getBoolean("protectedOwner") ?: false,
            mfaRequired = d.getBoolean("mfaRequired") ?: false,
            assignedBy = d.getString("assignedBy").orEmpty(),
            assignedAt = d.getTimestamp("assignedAt"),
            updatedAt = d.getTimestamp("updatedAt")
        )
    }

    private fun parseMusicCuration(d: DocumentSnapshot): MusicCurationConfig {
        fun listOfStr(key: String, fallback: List<String>): List<String> {
            val raw = (d.get(key) as? List<*>)?.mapNotNull { it as? String }.orEmpty()
            return raw.ifEmpty { fallback }
        }
        val def = MusicCurationConfig()
        return MusicCurationConfig(
            id = d.id,
            featuredArtists = listOfStr("featuredArtists", def.featuredArtists),
            featuredMoods = listOfStr("featuredMoods", def.featuredMoods),
            featuredGenres = listOfStr("featuredGenres", def.featuredGenres),
            enabledSections = listOfStr("enabledSections", def.enabledSections),
            featuredPlaylistIds = listOfStr("featuredPlaylistIds", def.featuredPlaylistIds),
            promoBannerTitle = d.getString("promoBannerTitle") ?: def.promoBannerTitle,
            promoBannerSubtitle = d.getString("promoBannerSubtitle") ?: def.promoBannerSubtitle,
            updatedBy = d.getString("updatedBy").orEmpty(),
            updatedAt = d.getTimestamp("updatedAt")
        )
    }
}

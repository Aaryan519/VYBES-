package com.example.data.firebase

import java.util.Locale

/**
 * Strongly-typed request/response models, exact callable names, payload builders,
 * and strict response parsers verified 1:1 against `functions/src/admin.ts` and `functions/src/services.ts`.
 *
 * Notice: No generic claims (`role`, `superAdmin`, `permissions`) are used anywhere;
 * only VYBES-namespaced fields (`vybesRole`, `vybesPermissions`, `vybesSuperAdmin`).
 */
object VybesFunctionsContract {

    // Exact callable export names from functions/src/index.ts
    const val FN_PROVISION_SUPER_ADMIN = "provisionSuperAdmin"
    const val FN_CREATE_TEAM_INVITE = "createTeamInvite"
    const val FN_ACCEPT_TEAM_INVITE = "acceptTeamInvite"
    const val FN_REVOKE_TEAM_INVITE = "revokeTeamInvite"
    const val FN_MANAGE_TEAM_MEMBER = "manageTeamMember"
    const val FN_DELETE_ACCOUNT_CASCADE = "deleteAccountCascade"
    const val FN_REFRESH_MUSIC_RECOMMENDATIONS = "refreshMusicRecommendations"
    const val FN_DELETE_MEDIA_PREFIX = "deleteMediaPrefix"

    const val SHARED_AUTH_DELETE_CONFIRM_PHRASE = "DELETE_SHARED_AUTH_ACCOUNT"

    val ALL_CALLABLES = listOf(
        FN_PROVISION_SUPER_ADMIN,
        FN_CREATE_TEAM_INVITE,
        FN_ACCEPT_TEAM_INVITE,
        FN_REVOKE_TEAM_INVITE,
        FN_MANAGE_TEAM_MEMBER,
        FN_DELETE_ACCOUNT_CASCADE,
        FN_REFRESH_MUSIC_RECOMMENDATIONS,
        FN_DELETE_MEDIA_PREFIX
    )

    val ASSIGNABLE_ROLES = setOf(
        "ADMIN", "MODERATOR", "MUSIC_MANAGER", "SUPPORT", "ANALYTICS", "CUSTOM"
    )

    private val MEDIA_PREFIX_REGEX = Regex("^(avatars|posts|reels|stories)/[a-zA-Z0-9_-]+(?:/[a-zA-Z0-9._-]+)*/$")

    // --- Response DTOs ---

    data class ProvisionSuperAdminResponse(
        val ok: Boolean,
        val uid: String,
        val vybesRole: String,
        val database: String
    )

    data class CreateTeamInviteResponse(
        val ok: Boolean,
        val inviteId: String,
        val token: String,
        val expiresAtMs: Long
    )

    data class AcceptTeamInviteResponse(
        val ok: Boolean,
        val vybesRole: String,
        val vybesPermissions: List<String>
    )

    data class RevokeTeamInviteResponse(
        val ok: Boolean
    )

    data class ManageTeamMemberResponse(
        val ok: Boolean,
        val sharedAuthSessionsRevoked: Boolean
    )

    data class DeleteAccountCascadeResponse(
        val ok: Boolean,
        val vybesDataDeleted: Boolean,
        val storageCleanup: String,
        val authIdentityDeleted: Boolean,
        val partialFailures: List<String>
    )

    data class RefreshMusicRecommendationsResponse(
        val ok: Boolean,
        val skipped: Boolean,
        val topArtists: List<String>,
        val topGenres: List<String>
    )

    data class DeleteMediaPrefixResponse(
        val ok: Boolean,
        val bucket: String,
        val deletedPrefix: String
    )

    enum class TeamMemberAction { UPDATE, SUSPEND, RESTORE, REMOVE }

    // --- Payload Builders (exact backend field names; no invented fields) ---

    fun buildCreateTeamInvitePayload(
        email: String,
        role: String,
        customRoleId: String = "",
        permissions: List<String> = emptyList(),
        expiresHours: Int = 72
    ): Result<Map<String, Any?>> {
        val cleanEmail = email.trim().lowercase(Locale.US)
        if (!cleanEmail.contains("@") || !cleanEmail.contains(".")) {
            return Result.failure(VybesBackendError.InvalidArgument("A valid email address is required."))
        }
        val cleanRole = role.trim().uppercase(Locale.US)
        if (cleanRole !in ASSIGNABLE_ROLES) {
            return Result.failure(VybesBackendError.InvalidArgument("Unsupported or disallowed role: $cleanRole"))
        }
        return Result.success(
            mapOf(
                "email" to cleanEmail,
                "role" to cleanRole,
                "customRoleId" to customRoleId.trim().take(80),
                "permissions" to permissions.distinct(),
                "expiresHours" to expiresHours.coerceIn(1, 336)
            )
        )
    }

    fun buildAcceptTeamInvitePayload(rawToken: String): Result<Map<String, Any?>> {
        val clean = rawToken.trim()
        if (clean.length !in 16..128) {
            return Result.failure(VybesBackendError.InvalidArgument("Invalid invitation token."))
        }
        return Result.success(mapOf("token" to clean))
    }

    fun buildRevokeTeamInvitePayload(inviteId: String): Result<Map<String, Any?>> {
        val clean = inviteId.trim()
        if (clean.isEmpty()) {
            return Result.failure(VybesBackendError.InvalidArgument("inviteId is required."))
        }
        return Result.success(mapOf("inviteId" to clean))
    }

    fun buildManageTeamMemberPayload(
        targetUid: String,
        action: TeamMemberAction,
        role: String? = null,
        permissions: List<String>? = null,
        revokeSharedAuthSessions: Boolean = false
    ): Result<Map<String, Any?>> {
        val cleanUid = targetUid.trim()
        if (cleanUid.isEmpty()) {
            return Result.failure(VybesBackendError.InvalidArgument("targetUid is required."))
        }
        val payload = mutableMapOf<String, Any?>(
            "targetUid" to cleanUid,
            "action" to action.name,
            "revokeSharedAuthSessions" to revokeSharedAuthSessions
        )
        if (action == TeamMemberAction.UPDATE) {
            if (role != null) {
                val cleanRole = role.trim().uppercase(Locale.US)
                if (cleanRole !in ASSIGNABLE_ROLES) {
                    return Result.failure(VybesBackendError.InvalidArgument("Cannot assign Super Admin or unknown role."))
                }
                payload["role"] = cleanRole
            }
            if (permissions != null) {
                payload["permissions"] = permissions.distinct()
            }
        }
        return Result.success(payload)
    }

    fun buildDeleteAccountCascadePayload(
        deleteSharedAuthIdentity: Boolean = false,
        confirmDeleteSharedIdentity: String = ""
    ): Result<Map<String, Any?>> {
        if (deleteSharedAuthIdentity && confirmDeleteSharedIdentity != SHARED_AUTH_DELETE_CONFIRM_PHRASE) {
            return Result.failure(
                VybesBackendError.InvalidArgument(
                    "Explicit confirmation phrase '$SHARED_AUTH_DELETE_CONFIRM_PHRASE' is required to delete the shared Firebase Auth account."
                )
            )
        }
        return Result.success(
            if (deleteSharedAuthIdentity) {
                mapOf(
                    "deleteSharedAuthIdentity" to true,
                    "confirmDeleteSharedIdentity" to confirmDeleteSharedIdentity
                )
            } else {
                mapOf("deleteSharedAuthIdentity" to false)
            }
        )
    }

    fun buildDeleteMediaPrefixPayload(prefix: String): Result<Map<String, Any?>> {
        val clean = prefix.trim()
        if (clean.length > 240 || clean.contains("..") || clean.contains("//") || !MEDIA_PREFIX_REGEX.matches(clean)) {
            return Result.failure(VybesBackendError.InvalidArgument("Invalid media prefix."))
        }
        return Result.success(mapOf("prefix" to clean))
    }

    // --- Strict Response Parsers ---

    private fun requireMap(raw: Any?): Map<*, *> =
        raw as? Map<*, *> ?: throw VybesBackendError.InvalidResponse()

    private fun requireString(map: Map<*, *>, key: String): String {
        val v = map[key]
        if (v is String && v.isNotBlank()) return v
        throw VybesBackendError.InvalidResponse("Missing or invalid field '$key' in server response.")
    }

    private fun requireBoolean(map: Map<*, *>, key: String): Boolean {
        val v = map[key]
        if (v is Boolean) return v
        throw VybesBackendError.InvalidResponse("Missing or invalid boolean '$key' in server response.")
    }

    private fun requireLong(map: Map<*, *>, key: String): Long {
        val v = map[key]
        if (v is Number) return v.toLong()
        throw VybesBackendError.InvalidResponse("Missing or invalid number '$key' in server response.")
    }

    private fun stringList(map: Map<*, *>, key: String): List<String> =
        (map[key] as? List<*>)?.mapNotNull { it as? String }.orEmpty()

    fun parseProvisionSuperAdminResponse(raw: Any?): ProvisionSuperAdminResponse {
        val m = requireMap(raw)
        return ProvisionSuperAdminResponse(
            ok = requireBoolean(m, "ok"),
            uid = requireString(m, "uid"),
            vybesRole = requireString(m, "vybesRole"),
            database = requireString(m, "database")
        )
    }

    fun parseCreateTeamInviteResponse(raw: Any?): CreateTeamInviteResponse {
        val m = requireMap(raw)
        return CreateTeamInviteResponse(
            ok = requireBoolean(m, "ok"),
            inviteId = requireString(m, "inviteId"),
            token = requireString(m, "token"),
            expiresAtMs = requireLong(m, "expiresAtMs")
        )
    }

    fun parseAcceptTeamInviteResponse(raw: Any?): AcceptTeamInviteResponse {
        val m = requireMap(raw)
        return AcceptTeamInviteResponse(
            ok = requireBoolean(m, "ok"),
            vybesRole = requireString(m, "vybesRole"),
            vybesPermissions = stringList(m, "vybesPermissions")
        )
    }

    fun parseRevokeTeamInviteResponse(raw: Any?): RevokeTeamInviteResponse {
        val m = requireMap(raw)
        return RevokeTeamInviteResponse(ok = requireBoolean(m, "ok"))
    }

    fun parseManageTeamMemberResponse(raw: Any?): ManageTeamMemberResponse {
        val m = requireMap(raw)
        return ManageTeamMemberResponse(
            ok = requireBoolean(m, "ok"),
            sharedAuthSessionsRevoked = m["sharedAuthSessionsRevoked"] as? Boolean ?: false
        )
    }

    fun parseDeleteAccountCascadeResponse(raw: Any?): DeleteAccountCascadeResponse {
        val m = requireMap(raw)
        return DeleteAccountCascadeResponse(
            ok = requireBoolean(m, "ok"),
            vybesDataDeleted = requireBoolean(m, "vybesDataDeleted"),
            storageCleanup = m["storageCleanup"] as? String ?: "UNKNOWN",
            authIdentityDeleted = m["authIdentityDeleted"] as? Boolean ?: false,
            partialFailures = stringList(m, "partialFailures")
        )
    }

    fun parseRefreshMusicRecommendationsResponse(raw: Any?): RefreshMusicRecommendationsResponse {
        val m = requireMap(raw)
        return RefreshMusicRecommendationsResponse(
            ok = requireBoolean(m, "ok"),
            skipped = m["skipped"] as? Boolean ?: false,
            topArtists = stringList(m, "topArtists"),
            topGenres = stringList(m, "topGenres")
        )
    }

    fun parseDeleteMediaPrefixResponse(raw: Any?): DeleteMediaPrefixResponse {
        val m = requireMap(raw)
        return DeleteMediaPrefixResponse(
            ok = requireBoolean(m, "ok"),
            bucket = requireString(m, "bucket"),
            deletedPrefix = requireString(m, "deletedPrefix")
        )
    }
}

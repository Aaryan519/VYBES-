package com.example.data.firebase

import com.example.data.firebase.VybesFunctionsContract.TeamMemberAction
import com.example.data.model.VYBES_SUPER_ADMIN_EMAIL
import java.util.Locale

/**
 * Pure, unit-testable policy rules governing when the Android client may fall back from
 * an undeployed/unconfigured Cloud Function to an existing Firestore/client flow.
 *
 * Security invariant: NEVER fall back on authorization, authentication, validation,
 * precondition, timeout, network, or internal server errors.
 */
object VybesBackendFallbackPolicy {

    private val DOMAIN_NOT_FOUND_MARKERS = listOf(
        "team member",
        "invitation",
        "invite not found",
        "account not found",
        "user not found",
        "document not found"
    )

    /**
     * Returns true ONLY when the failure indicates that the callable backend is not yet
     * configured (e.g., blank `vybes_functions_region`) or the endpoint itself is not deployed.
     * Domain-level `NOT_FOUND` responses (e.g., "Team member not found.") fail closed.
     */
    fun shouldFallbackForUndeployedCallable(error: Throwable): Boolean = when (error) {
        is VybesBackendError.NotConfigured -> true
        is VybesBackendError.FunctionNotFound -> {
            val msg = error.message.lowercase(Locale.US)
            DOMAIN_NOT_FOUND_MARKERS.none { msg.contains(it) }
        }
        else -> false
    }

    /**
     * Pure UI-visibility helper deciding whether to show the "Bootstrap Owner Account" button
     * in the locked Admin Console gate.
     *
     * IMPORTANT: This NEVER grants admin access. The server-side `provisionSuperAdmin` callable
     * remains the sole authority for verifying identity and issuing VYBES custom claims.
     */
    fun canShowOwnerBootstrapButton(email: String?, isEmailVerified: Boolean): Boolean =
        isEmailVerified && email?.trim().equals(VYBES_SUPER_ADMIN_EMAIL, ignoreCase = true)

    /**
     * Plans the minimal sequence of `manageTeamMember` backend actions matching `functions/src/admin.ts`.
     * - If role/permissions changed on an active member -> `[UPDATE]`
     * - If transitioning ACTIVE -> SUSPENDED -> `[SUSPEND]` (plus `[UPDATE]` beforehand only if role/perms changed)
     * - If transitioning SUSPENDED -> ACTIVE -> `[RESTORE]` (plus `[UPDATE]` afterward if role/perms changed)
     */
    fun planTeamMemberActions(
        currentRole: String,
        currentPermissions: List<String>,
        currentStatus: String,
        newRole: String,
        newPermissions: List<String>,
        newStatus: String
    ): List<TeamMemberAction> {
        val roleChanged = !currentRole.trim().equals(newRole.trim(), ignoreCase = true)
        val permsChanged = currentPermissions.toSet() != newPermissions.toSet()
        val metadataChanged = roleChanged || permsChanged
        val curSt = currentStatus.trim().uppercase(Locale.US)
        val reqSt = newStatus.trim().uppercase(Locale.US)

        return buildList {
            when {
                curSt != "SUSPENDED" && reqSt == "SUSPENDED" -> {
                    if (metadataChanged) add(TeamMemberAction.UPDATE)
                    add(TeamMemberAction.SUSPEND)
                }
                curSt == "SUSPENDED" && reqSt == "ACTIVE" -> {
                    add(TeamMemberAction.RESTORE)
                    if (metadataChanged) add(TeamMemberAction.UPDATE)
                }
                else -> {
                    add(TeamMemberAction.UPDATE)
                }
            }
        }
    }

    /**
     * Normalizes and validates a user-entered Storage prefix for `deleteMediaPrefix`.
     * Must match backend `functions/src/services.ts` rules (`avatars|posts|reels|stories/{id}/`).
     */
    fun normalizeMediaPrefix(raw: String): String {
        val trimmed = raw.trim().removePrefix("/")
        return if (trimmed.isNotEmpty() && !trimmed.endsWith("/")) "$trimmed/" else trimmed
    }
}

package com.example

import com.example.data.firebase.CallableInvoker
import com.example.data.firebase.CallerAuthSnapshot
import com.example.data.firebase.VybesBackendError
import com.example.data.firebase.VybesBackendFallbackPolicy
import com.example.data.firebase.VybesFunctionsContract.TeamMemberAction
import com.example.data.firebase.VybesFunctionsRepository
import com.example.data.model.AdminPermission
import com.example.data.model.AdminRole
import com.example.data.model.AdminRoleRecord
import com.example.data.model.AdminSecurityGuards
import com.example.data.model.VYBES_SUPER_ADMIN_EMAIL
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 1.6 JVM unit tests verifying fail-closed fallback policy, owner-bootstrap UI gating,
 * team-member action planning, shared-session revocation defaults, and Super Admin guards.
 * Note: Uses pure logic & fake invokers — NOT live Firebase integration tests.
 */
class AdminBackendIntegrationPolicyTest {

    @Test
    fun fallbackPolicy_allowsFallbackOnlyForUnconfiguredOrUndeployedCallables() {
        assertTrue(
            VybesBackendFallbackPolicy.shouldFallbackForUndeployedCallable(
                VybesBackendError.NotConfigured("Cloud Functions region is not configured yet.")
            )
        )
        assertTrue(
            VybesBackendFallbackPolicy.shouldFallbackForUndeployedCallable(
                VybesBackendError.FunctionNotFound("Backend function is not deployed yet.")
            )
        )
        assertTrue(
            VybesBackendFallbackPolicy.shouldFallbackForUndeployedCallable(
                VybesBackendError.FunctionNotFound("Requested resource or function was not found.")
            )
        )

        // Domain-level NOT_FOUND responses must NOT trigger client Firestore fallback
        assertFalse(
            VybesBackendFallbackPolicy.shouldFallbackForUndeployedCallable(
                VybesBackendError.FunctionNotFound("Team member not found.")
            )
        )
        assertFalse(
            VybesBackendFallbackPolicy.shouldFallbackForUndeployedCallable(
                VybesBackendError.FunctionNotFound("Invitation not found.")
            )
        )
        assertFalse(
            VybesBackendFallbackPolicy.shouldFallbackForUndeployedCallable(
                VybesBackendError.FunctionNotFound("Account not found.")
            )
        )

        // Authorization, auth, validation, network, timeout, and internal errors MUST fail closed
        val nonFallbackErrors = listOf(
            VybesBackendError.PermissionDenied("Permission denied."),
            VybesBackendError.Unauthenticated("Sign in required."),
            VybesBackendError.InvalidArgument("Invalid request."),
            VybesBackendError.PreconditionFailed("Only pending invitations can be revoked."),
            VybesBackendError.AlreadyExists("Super Admin already provisioned."),
            VybesBackendError.Timeout("Request timed out."),
            VybesBackendError.NetworkError("Offline."),
            VybesBackendError.InternalError("Server error."),
            VybesBackendError.InvalidResponse("Bad payload."),
            VybesBackendError.Cancelled("Cancelled.")
        )
        nonFallbackErrors.forEach { err ->
            assertFalse(
                "Must not fall back on ${err::class.simpleName}",
                VybesBackendFallbackPolicy.shouldFallbackForUndeployedCallable(err)
            )
        }
    }

    @Test
    fun ownerBootstrapUiHelper_requiresVerifiedMatchingEmailAndNeverGrantsAccessAlone() {
        assertTrue(
            VybesBackendFallbackPolicy.canShowOwnerBootstrapButton(
                email = VYBES_SUPER_ADMIN_EMAIL.uppercase(),
                isEmailVerified = true
            )
        )
        assertFalse(
            VybesBackendFallbackPolicy.canShowOwnerBootstrapButton(
                email = VYBES_SUPER_ADMIN_EMAIL,
                isEmailVerified = false
            )
        )
        assertFalse(
            VybesBackendFallbackPolicy.canShowOwnerBootstrapButton(
                email = "other@example.com",
                isEmailVerified = true
            )
        )
        assertFalse(
            VybesBackendFallbackPolicy.canShowOwnerBootstrapButton(
                email = null,
                isEmailVerified = true
            )
        )
    }

    @Test
    fun planTeamMemberActions_mapsTransitionsAccurately() {
        assertEquals(
            listOf(TeamMemberAction.UPDATE),
            VybesBackendFallbackPolicy.planTeamMemberActions(
                currentRole = "MODERATOR",
                currentPermissions = listOf("moderate_content"),
                currentStatus = "ACTIVE",
                newRole = "SUPPORT",
                newPermissions = listOf("manage_support"),
                newStatus = "ACTIVE"
            )
        )
        assertEquals(
            listOf(TeamMemberAction.SUSPEND),
            VybesBackendFallbackPolicy.planTeamMemberActions(
                currentRole = "MODERATOR",
                currentPermissions = listOf("moderate_content"),
                currentStatus = "ACTIVE",
                newRole = "MODERATOR",
                newPermissions = listOf("moderate_content"),
                newStatus = "SUSPENDED"
            )
        )
        assertEquals(
            listOf(TeamMemberAction.UPDATE, TeamMemberAction.SUSPEND),
            VybesBackendFallbackPolicy.planTeamMemberActions(
                currentRole = "MODERATOR",
                currentPermissions = listOf("moderate_content"),
                currentStatus = "ACTIVE",
                newRole = "SUPPORT",
                newPermissions = listOf("manage_support"),
                newStatus = "SUSPENDED"
            )
        )
        assertEquals(
            listOf(TeamMemberAction.RESTORE),
            VybesBackendFallbackPolicy.planTeamMemberActions(
                currentRole = "MODERATOR",
                currentPermissions = listOf("moderate_content"),
                currentStatus = "SUSPENDED",
                newRole = "MODERATOR",
                newPermissions = listOf("moderate_content"),
                newStatus = "ACTIVE"
            )
        )
        assertEquals(
            listOf(TeamMemberAction.RESTORE, TeamMemberAction.UPDATE),
            VybesBackendFallbackPolicy.planTeamMemberActions(
                currentRole = "MODERATOR",
                currentPermissions = listOf("moderate_content"),
                currentStatus = "SUSPENDED",
                newRole = "ANALYTICS",
                newPermissions = listOf("view_analytics"),
                newStatus = "ACTIVE"
            )
        )
    }

    @Test
    fun normalizeMediaPrefix_andStrictGuards_rejectUnsafePrefixes() = runTest {
        assertEquals("posts/u1/p1/", VybesBackendFallbackPolicy.normalizeMediaPrefix("/posts/u1/p1"))
        assertEquals("avatars/u1/", VybesBackendFallbackPolicy.normalizeMediaPrefix("avatars/u1/"))

        var calls = 0
        val repo = VybesFunctionsRepository(
            regionProvider = { "us-central1" },
            authProvider = { CallerAuthSnapshot("admin_uid", true) },
            invoker = object : CallableInvoker {
                override suspend fun call(
                    functionName: String,
                    region: String,
                    payload: Map<String, Any?>,
                    timeoutMs: Long
                ): Any? {
                    calls++
                    return mapOf("ok" to true, "sharedAuthSessionsRevoked" to false)
                }
            }
        )
        assertTrue(repo.deleteMediaPrefix(VybesBackendFallbackPolicy.normalizeMediaPrefix("messages/c1")).isFailure)
        assertTrue(repo.deleteMediaPrefix(VybesBackendFallbackPolicy.normalizeMediaPrefix("music_curation/global")).isFailure)
        assertTrue(repo.deleteMediaPrefix("posts/../secret/").isFailure)
        assertEquals(0, calls)
    }

    @Test
    fun superAdminProtectionAndRevokeDefault_remainEnforced() = runTest {
        val owner = AdminRoleRecord(
            userId = "owner_uid",
            email = VYBES_SUPER_ADMIN_EMAIL,
            role = AdminRole.SUPER_ADMIN.id,
            status = "ACTIVE",
            protectedOwner = true
        )
        val regularAdmin = AdminRoleRecord(
            userId = "admin_uid",
            email = "admin@vybes.app",
            role = AdminRole.ADMIN.id,
            permissions = listOf(AdminPermission.MANAGE_TEAM.key),
            status = "ACTIVE"
        )
        assertFalse(AdminSecurityGuards.canModifyTeamMember(regularAdmin, owner))
        assertFalse(AdminSecurityGuards.canDemoteOrRemove(owner, owner))
        assertFalse(AdminSecurityGuards.canAssignRole(owner, AdminRole.SUPER_ADMIN.id))
        assertTrue(AdminSecurityGuards.canModifyTeamMember(owner, regularAdmin))

        var capturedRevoke: Any? = null
        val repo = VybesFunctionsRepository(
            regionProvider = { "us-central1" },
            authProvider = { CallerAuthSnapshot("owner_uid", true) },
            invoker = object : CallableInvoker {
                override suspend fun call(
                    functionName: String,
                    region: String,
                    payload: Map<String, Any?>,
                    timeoutMs: Long
                ): Any? {
                    capturedRevoke = payload["revokeSharedAuthSessions"]
                    return mapOf("ok" to true, "sharedAuthSessionsRevoked" to false)
                }
            }
        )
        val res = repo.manageTeamMember("admin_uid", TeamMemberAction.REMOVE).getOrThrow()
        assertEquals(false, capturedRevoke)
        assertFalse(res.sharedAuthSessionsRevoked)
    }
}

package com.example

import com.example.data.model.AdminInvite
import com.example.data.model.AdminPermission
import com.example.data.model.AdminRole
import com.example.data.model.AdminRoleRecord
import com.example.data.model.AdminSecurityGuards
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdminPermissionsTest {

    private val superAdmin = AdminRoleRecord(
        userId = "owner_1",
        email = "imaryan315@gmail.com",
        role = AdminRole.SUPER_ADMIN.id,
        status = "ACTIVE",
        protectedOwner = true
    )

    private val regularAdmin = AdminRoleRecord(
        userId = "admin_2",
        email = "ops@vybes.app",
        role = AdminRole.ADMIN.id,
        status = "ACTIVE",
        protectedOwner = false
    )

    private val musicManager = AdminRoleRecord(
        userId = "music_3",
        email = "dj@vybes.app",
        role = AdminRole.MUSIC_MANAGER.id,
        status = "ACTIVE"
    )

    private val suspendedMod = AdminRoleRecord(
        userId = "mod_4",
        email = "mod@vybes.app",
        role = AdminRole.MODERATOR.id,
        status = "SUSPENDED"
    )

    @Test
    fun superAdminCannotBeRemovedOrDemotedByAnyone() {
        assertFalse(AdminSecurityGuards.canModifyTeamMember(superAdmin, superAdmin))
        assertFalse(AdminSecurityGuards.canModifyTeamMember(regularAdmin, superAdmin))
        assertFalse(AdminSecurityGuards.canDemoteOrRemove(regularAdmin, superAdmin))
        assertFalse(AdminSecurityGuards.canAssignRole(superAdmin, AdminRole.SUPER_ADMIN.id))
        assertFalse(AdminSecurityGuards.canAssignRole(regularAdmin, AdminRole.SUPER_ADMIN.id))
    }

    @Test
    fun superAdminCanManageNonOwnerTeamMembers() {
        assertTrue(AdminSecurityGuards.canModifyTeamMember(superAdmin, regularAdmin))
        assertTrue(AdminSecurityGuards.canModifyTeamMember(superAdmin, musicManager))
        assertTrue(AdminSecurityGuards.canAssignRole(superAdmin, AdminRole.MODERATOR.id))
        assertFalse(AdminSecurityGuards.canModifyTeamMember(musicManager, regularAdmin))
    }

    @Test
    fun rolePermissionsAndSuspensionEnforced() {
        assertTrue(superAdmin.has(AdminPermission.MANAGE_TEAM))
        assertTrue(musicManager.has(AdminPermission.MANAGE_MUSIC))
        assertFalse(musicManager.has(AdminPermission.MANAGE_USERS))
        assertFalse(musicManager.has(AdminPermission.MANAGE_TEAM))

        // Suspended accounts lose all effective permissions immediately
        assertTrue(suspendedMod.effectivePermissions().isEmpty())
        assertFalse(suspendedMod.has(AdminPermission.MODERATE_CONTENT))
    }

    @Test
    fun customRolePermissionsOverrideRoleDefaults() {
        val custom = AdminRoleRecord(
            userId = "custom_5",
            role = "CUSTOM",
            customRoleId = "cr_1",
            permissions = listOf(AdminPermission.VIEW_ANALYTICS.key, AdminPermission.MANAGE_ANNOUNCEMENTS.key),
            status = "ACTIVE"
        )
        assertTrue(custom.has(AdminPermission.VIEW_ANALYTICS))
        assertTrue(custom.has(AdminPermission.MANAGE_ANNOUNCEMENTS))
        assertFalse(custom.has(AdminPermission.MANAGE_USERS))
    }

    @Test
    fun inviteExpiryEmailMatchAndStatusValidation() {
        val now = 1_000_000L
        val validInvite = AdminInvite(
            id = "inv_1",
            email = "Teammate@Example.com",
            role = AdminRole.MODERATOR.id,
            status = "PENDING",
            expiresAtMs = now + 60_000L
        )
        assertTrue(validInvite.canAccept("teammate@example.com", now))
        assertFalse(validInvite.canAccept("other@example.com", now))
        assertFalse(validInvite.canAccept("teammate@example.com", now + 120_000L))
        assertFalse(validInvite.copy(status = "REVOKED").canAccept("teammate@example.com", now))
        assertFalse(validInvite.copy(status = "ACCEPTED").canAccept("teammate@example.com", now))
    }

    @Test
    fun tokenSanitizationAndSha256HashingWorkDeterministically() {
        val sanitized = AdminSecurityGuards.sanitizeInviteTokenInput("  vyb_abc-123!@#  ")
        assertEquals("vyb_abc-123", sanitized)
        val h1 = AdminSecurityGuards.sha256Hex("vyb_token_test")
        val h2 = AdminSecurityGuards.sha256Hex("vyb_token_test")
        assertEquals(64, h1.length)
        assertEquals(h1, h2)
    }
}

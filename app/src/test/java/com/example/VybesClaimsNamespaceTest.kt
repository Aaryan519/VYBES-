package com.example

import com.example.data.firebase.AdminRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VybesClaimsNamespaceTest {

    @Test
    fun `generic claims from sibling apps never grant VYBES access`() {
        val parsed = AdminRepository.parseVybesClaims(
            mapOf(
                "superAdmin" to true,
                "role" to "SUPER_ADMIN",
                "permissions" to listOf("manage_team", "manage_users"),
                "betadropRole" to "OWNER"
            )
        )
        assertNull(parsed)
    }

    @Test
    fun `unrelated sibling claims and missing claims fail closed`() {
        assertNull(AdminRepository.parseVybesClaims(null))
        assertNull(AdminRepository.parseVybesClaims(emptyMap()))
        assertNull(
            AdminRepository.parseVybesClaims(
                mapOf("studentHubTier" to "pro", "betadropRole" to "ADMIN")
            )
        )
    }

    @Test
    fun `malformed VYBES claim types fail closed`() {
        assertNull(
            AdminRepository.parseVybesClaims(
                mapOf(
                    "vybesSuperAdmin" to "true",
                    "vybesRole" to 123,
                    "vybesPermissions" to "manage_team"
                )
            )
        )
        assertNull(
            AdminRepository.parseVybesClaims(
                mapOf(
                    "vybesSuperAdmin" to false,
                    "vybesRole" to "UNKNOWN_ROLE"
                )
            )
        )
    }

    @Test
    fun `vybesSuperAdmin grants full VYBES permissions`() {
        val parsed = AdminRepository.parseVybesClaims(
            mapOf(
                "vybesSuperAdmin" to true,
                "vybesRole" to "SUPER_ADMIN",
                "studentHubTier" to "pro"
            )
        )
        assertNotNull(parsed)
        assertTrue(parsed!!.isSuperAdmin)
        assertEquals("SUPER_ADMIN", parsed.role)
        assertTrue(parsed.permissions.contains("manage_team"))
    }

    @Test
    fun `vybesRole filters malformed and unknown permissions`() {
        val parsed = AdminRepository.parseVybesClaims(
            mapOf(
                "vybesSuperAdmin" to false,
                "vybesRole" to "MUSIC_MANAGER",
                "vybesPermissions" to listOf("manage_music", "root_access", 99, "manage_music")
            )
        )
        assertNotNull(parsed)
        assertFalse(parsed!!.isSuperAdmin)
        assertEquals("MUSIC_MANAGER", parsed.role)
        assertEquals(listOf("manage_music"), parsed.permissions)
    }
}

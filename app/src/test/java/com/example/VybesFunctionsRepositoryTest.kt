package com.example

import com.example.data.firebase.CallableInvoker
import com.example.data.firebase.CallerAuthSnapshot
import com.example.data.firebase.VybesBackendError
import com.example.data.firebase.VybesErrorMapper
import com.example.data.firebase.VybesFirebaseConfig
import com.example.data.firebase.VybesFunctionsContract
import com.example.data.firebase.VybesFunctionsContract.TeamMemberAction
import com.example.data.firebase.VybesFunctionsRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeoutException

/**
 * Local JVM unit tests for [VybesFunctionsContract] and [VybesFunctionsRepository]
 * using a fake [CallableInvoker].
 * Note: These are NOT real Firebase Cloud Functions integration tests.
 */
class VybesFunctionsRepositoryTest {

    private class FakeInvoker(
        private val handler: suspend (String, String, Map<String, Any?>, Long) -> Any?
    ) : CallableInvoker {
        var callCount = 0
        var lastFunctionName = ""
        var lastRegion = ""
        var lastPayload: Map<String, Any?> = emptyMap()

        override suspend fun call(
            functionName: String,
            region: String,
            payload: Map<String, Any?>,
            timeoutMs: Long
        ): Any? {
            callCount++
            lastFunctionName = functionName
            lastRegion = region
            lastPayload = payload
            return handler(functionName, region, payload, timeoutMs)
        }
    }

    @Test
    fun callableNames_matchExactBackendExports() {
        assertEquals(
            setOf(
                "provisionSuperAdmin",
                "createTeamInvite",
                "acceptTeamInvite",
                "revokeTeamInvite",
                "manageTeamMember",
                "deleteAccountCascade",
                "refreshMusicRecommendations",
                "deleteMediaPrefix"
            ),
            VybesFunctionsContract.ALL_CALLABLES.toSet()
        )
    }

    @Test
    fun regionValidation_neverAssumesDefaultRegion() {
        assertTrue(VybesFirebaseConfig.resolveAndValidateFunctionsRegion("").exceptionOrNull() is VybesBackendError.NotConfigured)
        assertTrue(VybesFirebaseConfig.resolveAndValidateFunctionsRegion("   ").exceptionOrNull() is VybesBackendError.NotConfigured)
        assertTrue(VybesFirebaseConfig.resolveAndValidateFunctionsRegion("invalid_region").exceptionOrNull() is VybesBackendError.NotConfigured)
        assertEquals("us-central1", VybesFirebaseConfig.resolveAndValidateFunctionsRegion("us-central1").getOrThrow())
    }

    @Test
    fun unauthenticatedAndBlankRegion_failClosedWithoutInvokingBackend() = runTest {
        val invoker = FakeInvoker { _, _, _, _ -> emptyMap<String, Any>() }
        val unauthRepo = VybesFunctionsRepository(
            regionProvider = { "us-central1" },
            authProvider = { null },
            invoker = invoker
        )
        assertTrue(unauthRepo.refreshMusicRecommendations().exceptionOrNull() is VybesBackendError.Unauthenticated)
        assertEquals(0, invoker.callCount)

        val unconfiguredRepo = VybesFunctionsRepository(
            regionProvider = { "" },
            authProvider = { CallerAuthSnapshot("uid_1", true) },
            invoker = invoker
        )
        assertTrue(unconfiguredRepo.refreshMusicRecommendations().exceptionOrNull() is VybesBackendError.NotConfigured)
        assertEquals(0, invoker.callCount)
    }

    @Test
    fun verifiedEmailRequired_blocksAcceptInviteAndProvisionEarly() = runTest {
        val invoker = FakeInvoker { _, _, _, _ -> emptyMap<String, Any>() }
        val repo = VybesFunctionsRepository(
            regionProvider = { "us-central1" },
            authProvider = { CallerAuthSnapshot("uid_1", isEmailVerified = false) },
            invoker = invoker
        )
        assertTrue(repo.provisionSuperAdmin().exceptionOrNull() is VybesBackendError.PermissionDenied)
        assertTrue(repo.acceptTeamInvite("1234567890abcdef1234").exceptionOrNull() is VybesBackendError.PermissionDenied)
        assertEquals(0, invoker.callCount)
    }

    @Test
    fun requestPayloadsAndResponseParsing_matchBackendSchemas() = runTest {
        val invoker = FakeInvoker { name, _, _, _ ->
            when (name) {
                VybesFunctionsContract.FN_PROVISION_SUPER_ADMIN -> mapOf(
                    "ok" to true,
                    "uid" to "owner_uid",
                    "vybesRole" to "SUPER_ADMIN",
                    "database" to VybesFirebaseConfig.NAMED_FIRESTORE_DATABASE_ID
                )
                VybesFunctionsContract.FN_CREATE_TEAM_INVITE -> mapOf(
                    "ok" to true,
                    "inviteId" to "inv_1",
                    "token" to "tok_secret_12345678",
                    "expiresAtMs" to 999999L
                )
                VybesFunctionsContract.FN_ACCEPT_TEAM_INVITE -> mapOf(
                    "ok" to true,
                    "vybesRole" to "MODERATOR",
                    "vybesPermissions" to listOf("moderate_content")
                )
                VybesFunctionsContract.FN_REVOKE_TEAM_INVITE -> mapOf("ok" to true)
                VybesFunctionsContract.FN_MANAGE_TEAM_MEMBER -> mapOf(
                    "ok" to true,
                    "sharedAuthSessionsRevoked" to false
                )
                VybesFunctionsContract.FN_DELETE_ACCOUNT_CASCADE -> mapOf(
                    "ok" to false,
                    "vybesDataDeleted" to true,
                    "storageCleanup" to "SKIPPED_BUCKET_NOT_CONFIGURED",
                    "authIdentityDeleted" to false,
                    "partialFailures" to listOf("notes")
                )
                VybesFunctionsContract.FN_REFRESH_MUSIC_RECOMMENDATIONS -> mapOf(
                    "ok" to true,
                    "skipped" to false,
                    "topArtists" to listOf("Artist A"),
                    "topGenres" to listOf("Pop")
                )
                VybesFunctionsContract.FN_DELETE_MEDIA_PREFIX -> mapOf(
                    "ok" to true,
                    "bucket" to VybesFirebaseConfig.DEDICATED_STORAGE_BUCKET_NAME,
                    "deletedPrefix" to "posts/u1/p1/"
                )
                else -> error("Unknown function $name")
            }
        }
        val repo = VybesFunctionsRepository(
            regionProvider = { "us-central1" },
            authProvider = { CallerAuthSnapshot("owner_uid", true) },
            invoker = invoker
        )

        val prov = repo.provisionSuperAdmin().getOrThrow()
        assertEquals("SUPER_ADMIN", prov.vybesRole)
        assertEquals(VybesFirebaseConfig.NAMED_FIRESTORE_DATABASE_ID, prov.database)

        val inv = repo.createTeamInvite("mod@vybes.app", "MODERATOR", "", listOf("moderate_content"), 48).getOrThrow()
        assertEquals("inv_1", inv.inviteId)
        assertEquals("mod@vybes.app", invoker.lastPayload["email"])
        assertEquals(48, invoker.lastPayload["expiresHours"])

        val acc = repo.acceptTeamInvite("tok_secret_12345678").getOrThrow()
        assertEquals("MODERATOR", acc.vybesRole)
        assertEquals(listOf("moderate_content"), acc.vybesPermissions)

        assertTrue(repo.revokeTeamInvite("inv_1").getOrThrow().ok)

        val managed = repo.manageTeamMember("target_1", TeamMemberAction.SUSPEND).getOrThrow()
        assertFalse(managed.sharedAuthSessionsRevoked)
        assertEquals(false, invoker.lastPayload["revokeSharedAuthSessions"])

        val del = repo.deleteAccountCascade(deleteSharedAuthIdentity = false).getOrThrow()
        assertFalse(del.ok)
        assertTrue(del.vybesDataDeleted)
        assertFalse(del.authIdentityDeleted)
        assertEquals(listOf("notes"), del.partialFailures)

        val music = repo.refreshMusicRecommendations().getOrThrow()
        assertEquals(listOf("Artist A"), music.topArtists)

        val prefixRes = repo.deleteMediaPrefix("posts/u1/p1/").getOrThrow()
        assertEquals("vybes-kxzpmr-media", prefixRes.bucket)
    }

    @Test
    fun payloadGuards_rejectUnsafeInputsBeforeNetwork() = runTest {
        val invoker = FakeInvoker { _, _, _, _ -> emptyMap<String, Any>() }
        val repo = VybesFunctionsRepository(
            regionProvider = { "us-central1" },
            authProvider = { CallerAuthSnapshot("uid_1", true) },
            invoker = invoker
        )
        assertTrue(repo.createTeamInvite("bad-email", "MODERATOR").isFailure)
        assertTrue(repo.createTeamInvite("a@b.com", "SUPER_ADMIN").isFailure)
        assertTrue(repo.deleteAccountCascade(deleteSharedAuthIdentity = true, confirmDeleteSharedIdentity = "DELETE").isFailure)
        assertTrue(repo.deleteMediaPrefix("../etc/passwd").isFailure)
        assertEquals(0, invoker.callCount)
    }

    @Test
    fun invalidResponsesAndErrorCodes_mapCorrectlyWithoutRetries() = runTest {
        val badInvoker = FakeInvoker { _, _, _, _ -> mapOf("unexpected" to 1) }
        val badRepo = VybesFunctionsRepository(
            regionProvider = { "us-central1" },
            authProvider = { CallerAuthSnapshot("uid_1", true) },
            invoker = badInvoker
        )
        assertTrue(badRepo.provisionSuperAdmin().exceptionOrNull() is VybesBackendError.InvalidResponse)
        assertEquals(1, badInvoker.callCount)

        val timeoutInvoker = FakeInvoker { _, _, _, _ -> throw TimeoutException("boom") }
        val timeoutRepo = VybesFunctionsRepository(
            regionProvider = { "us-central1" },
            authProvider = { CallerAuthSnapshot("uid_1", true) },
            invoker = timeoutInvoker
        )
        assertTrue(timeoutRepo.deleteAccountCascade().exceptionOrNull() is VybesBackendError.Timeout)
        assertEquals(1, timeoutInvoker.callCount)

        val netInvoker = FakeInvoker { _, _, _, _ -> throw IOException("offline") }
        val netRepo = VybesFunctionsRepository(
            regionProvider = { "us-central1" },
            authProvider = { CallerAuthSnapshot("uid_1", true) },
            invoker = netInvoker
        )
        assertTrue(netRepo.manageTeamMember("u2", TeamMemberAction.REMOVE).exceptionOrNull() is VybesBackendError.NetworkError)
        assertEquals(1, netInvoker.callCount)

        assertTrue(VybesErrorMapper.mapFunctionsCode("PERMISSION_DENIED", null) is VybesBackendError.PermissionDenied)
        assertTrue(VybesErrorMapper.mapFunctionsCode("NOT_FOUND", null) is VybesBackendError.FunctionNotFound)
        assertTrue(VybesErrorMapper.mapFunctionsCode("DEADLINE_EXCEEDED", null) is VybesBackendError.Timeout)
        assertTrue(VybesErrorMapper.mapFunctionsCode("UNAVAILABLE", null) is VybesBackendError.NetworkError)
        assertTrue(VybesErrorMapper.mapFunctionsCode("FAILED_PRECONDITION", null) is VybesBackendError.PreconditionFailed)
        assertTrue(VybesErrorMapper.mapFunctionsCode("INTERNAL", null) is VybesBackendError.InternalError)
    }
}

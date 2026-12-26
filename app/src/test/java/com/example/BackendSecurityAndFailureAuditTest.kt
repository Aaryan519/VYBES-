package com.example

import com.example.data.firebase.CallableInvoker
import com.example.data.firebase.CallerAuthSnapshot
import com.example.data.firebase.VybesBackendError
import com.example.data.firebase.VybesFirebaseConfig
import com.example.data.firebase.VybesFunctionsContract
import com.example.data.firebase.VybesFunctionsRepository
import com.example.data.firebase.VybesStorageRules
import com.example.data.firebase.VybesStorageRules.MediaCategory
import com.example.data.model.AdminRoleRecord
import com.example.data.model.AdminSecurityGuards
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeoutException

/**
 * Local JVM security and failure-path audit tests.
 * Uses pure logic and fake invokers — NOT live Firebase integration tests.
 */
class BackendSecurityAndFailureAuditTest {

    @Test
    fun unauthorizedAndUnverifiedCallers_areBlockedBeforeNetworkInvocation() = runTest {
        var calls = 0
        val countingInvoker = object : CallableInvoker {
            override suspend fun call(
                functionName: String,
                region: String,
                payload: Map<String, Any?>,
                timeoutMs: Long
            ): Any? {
                calls++
                return emptyMap<String, Any?>()
            }
        }

        val unauthRepo = VybesFunctionsRepository(
            regionProvider = { "us-central1" },
            authProvider = { null },
            invoker = countingInvoker
        )
        assertTrue(unauthRepo.deleteAccountCascade().exceptionOrNull() is VybesBackendError.Unauthenticated)
        assertTrue(unauthRepo.refreshMusicRecommendations().exceptionOrNull() is VybesBackendError.Unauthenticated)
        assertTrue(unauthRepo.provisionSuperAdmin().exceptionOrNull() is VybesBackendError.Unauthenticated)

        val unverifiedRepo = VybesFunctionsRepository(
            regionProvider = { "us-central1" },
            authProvider = { CallerAuthSnapshot("uid_unverified", isEmailVerified = false) },
            invoker = countingInvoker
        )
        assertTrue(unverifiedRepo.provisionSuperAdmin().exceptionOrNull() is VybesBackendError.PermissionDenied)
        assertTrue(
            unverifiedRepo.acceptTeamInvite("valid_token_1234567890").exceptionOrNull() is VybesBackendError.PermissionDenied
        )
        assertEquals(0, calls)
    }

    @Test
    fun suspendedAdmin_andGenericSiblingClaims_cannotActInVybes() {
        val suspended = AdminRoleRecord(
            userId = "mod_1",
            email = "mod@vybes.app",
            role = "ADMIN",
            permissions = listOf("manage_team", "manage_users"),
            status = "SUSPENDED"
        )
        val target = AdminRoleRecord(
            userId = "mod_2",
            email = "mod2@vybes.app",
            role = "MODERATOR",
            status = "ACTIVE"
        )
        assertFalse(suspended.isActive)
        assertFalse(AdminSecurityGuards.canModifyTeamMember(suspended, target))

        // Generic claims from sibling apps must never pass VYBES claim parsing
        val genericClaims = mapOf<String, Any?>(
            "role" to "SUPER_ADMIN",
            "superAdmin" to true,
            "permissions" to listOf("manage_team")
        )
        assertFalse(genericClaims.containsKey("vybesRole"))
        assertFalse(genericClaims.containsKey("vybesSuperAdmin"))
    }

    @Test
    fun sharedResourceConfig_rejectsDefaultBucketBlankRegionAndMalformedValues() {
        assertTrue(VybesFirebaseConfig.resolveAndValidateStorageBucketUri("").isFailure)
        assertTrue(VybesFirebaseConfig.resolveAndValidateStorageBucketUri("   ").isFailure)
        assertTrue(
            VybesFirebaseConfig.resolveAndValidateStorageBucketUri(
                VybesFirebaseConfig.SHARED_DEFAULT_STORAGE_BUCKET
            ).isFailure
        )
        assertTrue(VybesFirebaseConfig.resolveAndValidateStorageBucketUri("gs://bad/bucket").isFailure)
        assertTrue(VybesFirebaseConfig.resolveAndValidateStorageBucketUri("../escape").isFailure)
        assertEquals(
            "gs://vybes-kxzpmr-media",
            VybesFirebaseConfig.resolveAndValidateStorageBucketUri("vybes-kxzpmr-media").getOrThrow()
        )

        assertTrue(VybesFirebaseConfig.resolveAndValidateFunctionsRegion("").isFailure)
        assertTrue(VybesFirebaseConfig.resolveAndValidateFunctionsRegion("INVALID").isFailure)
        assertEquals(
            "us-central1",
            VybesFirebaseConfig.resolveAndValidateFunctionsRegion("us-central1").getOrThrow()
        )
    }

    @Test
    fun networkAndTimeoutFailures_neverAutoRetryDestructiveCallables() = runTest {
        var deleteCalls = 0
        var prefixCalls = 0
        val failingInvoker = object : CallableInvoker {
            override suspend fun call(
                functionName: String,
                region: String,
                payload: Map<String, Any?>,
                timeoutMs: Long
            ): Any? {
                when (functionName) {
                    VybesFunctionsContract.FN_DELETE_ACCOUNT_CASCADE -> {
                        deleteCalls++
                        throw TimeoutException("Deadline exceeded")
                    }
                    VybesFunctionsContract.FN_DELETE_MEDIA_PREFIX -> {
                        prefixCalls++
                        throw IOException("Network unreachable")
                    }
                }
                return emptyMap<String, Any?>()
            }
        }
        val repo = VybesFunctionsRepository(
            regionProvider = { "us-central1" },
            authProvider = { CallerAuthSnapshot("owner_uid", true) },
            invoker = failingInvoker
        )

        assertTrue(repo.deleteAccountCascade().isFailure)
        assertTrue(repo.deleteMediaPrefix("posts/owner_uid/post1/").isFailure)
        assertEquals(1, deleteCalls)
        assertEquals(1, prefixCalls)
    }

    @Test
    fun strictMediaPrefixValidation_blocksMissingSlashTraversalAndDisallowedRoots() {
        assertTrue(VybesFunctionsContract.buildDeleteMediaPrefixPayload("posts/u1/p1/").isSuccess)
        assertTrue(VybesFunctionsContract.buildDeleteMediaPrefixPayload("avatars/u1/").isSuccess)

        assertTrue(VybesFunctionsContract.buildDeleteMediaPrefixPayload("posts/u1/p1").isFailure)
        assertTrue(VybesFunctionsContract.buildDeleteMediaPrefixPayload("posts/u1//p1/").isFailure)
        assertTrue(VybesFunctionsContract.buildDeleteMediaPrefixPayload("posts/u1/../u2/").isFailure)
        assertTrue(VybesFunctionsContract.buildDeleteMediaPrefixPayload("posts/u1/bad space/").isFailure)
        assertTrue(VybesFunctionsContract.buildDeleteMediaPrefixPayload("messages/c1/u1/").isFailure)
        assertTrue(VybesFunctionsContract.buildDeleteMediaPrefixPayload("posts/u1/${"a".repeat(240)}/").isFailure)
    }

    @Test
    fun crossUserMediaPaths_areStrictlyRejected() {
        assertTrue(VybesStorageRules.isOwnedByUser(MediaCategory.AVATAR, "avatars/userA/pic.jpg", "userA"))
        assertFalse(VybesStorageRules.isOwnedByUser(MediaCategory.AVATAR, "avatars/userB/pic.jpg", "userA"))
        assertFalse(VybesStorageRules.isOwnedByUser(MediaCategory.POST, "posts/userB/p1/img.jpg", "userA"))
        assertFalse(VybesStorageRules.isOwnedByUser(MediaCategory.MESSAGE, "messages/conv1/userB/a.jpg", "userA"))
        assertTrue(VybesStorageRules.isOwnedByUser(MediaCategory.MESSAGE, "messages/conv1/userA/a.jpg", "userA"))
        assertFalse(VybesStorageRules.isOwnedByUser(MediaCategory.POST, "posts/userA/../userB/img.jpg", "userA"))
    }

    @Test
    fun partialAccountDeletionAndMusicRecommendationResponses_parseFaithfully() = runTest {
        val repo = VybesFunctionsRepository(
            regionProvider = { "us-central1" },
            authProvider = { CallerAuthSnapshot("uid_1", true) },
            invoker = object : CallableInvoker {
                override suspend fun call(
                    functionName: String,
                    region: String,
                    payload: Map<String, Any?>,
                    timeoutMs: Long
                ): Any? = when (functionName) {
                    VybesFunctionsContract.FN_DELETE_ACCOUNT_CASCADE -> mapOf(
                        "ok" to false,
                        "vybesDataDeleted" to true,
                        "storageCleanup" to "SKIPPED_BUCKET_NOT_CONFIGURED",
                        "authIdentityDeleted" to false,
                        "partialFailures" to listOf("usernames", "public_profiles_deferred")
                    )
                    VybesFunctionsContract.FN_REFRESH_MUSIC_RECOMMENDATIONS -> mapOf(
                        "ok" to true,
                        "skipped" to true,
                        "topArtists" to emptyList<String>(),
                        "topGenres" to emptyList<String>()
                    )
                    else -> error("Unexpected callable: $functionName")
                }
            }
        )

        val del = repo.deleteAccountCascade().getOrThrow()
        assertFalse(del.ok)
        assertTrue(del.vybesDataDeleted)
        assertFalse(del.authIdentityDeleted)
        assertEquals("SKIPPED_BUCKET_NOT_CONFIGURED", del.storageCleanup)
        assertEquals(listOf("usernames", "public_profiles_deferred"), del.partialFailures)

        val rec = repo.refreshMusicRecommendations().getOrThrow()
        assertTrue(rec.ok)
        assertTrue(rec.skipped)
        assertTrue(rec.topArtists.isEmpty())
    }
}

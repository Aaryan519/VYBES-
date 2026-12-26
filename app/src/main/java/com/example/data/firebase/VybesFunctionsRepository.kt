package com.example.data.firebase

import android.content.Context
import com.example.R
import com.example.data.firebase.VybesFunctionsContract.AcceptTeamInviteResponse
import com.example.data.firebase.VybesFunctionsContract.CreateTeamInviteResponse
import com.example.data.firebase.VybesFunctionsContract.DeleteAccountCascadeResponse
import com.example.data.firebase.VybesFunctionsContract.DeleteMediaPrefixResponse
import com.example.data.firebase.VybesFunctionsContract.FN_ACCEPT_TEAM_INVITE
import com.example.data.firebase.VybesFunctionsContract.FN_CREATE_TEAM_INVITE
import com.example.data.firebase.VybesFunctionsContract.FN_DELETE_ACCOUNT_CASCADE
import com.example.data.firebase.VybesFunctionsContract.FN_DELETE_MEDIA_PREFIX
import com.example.data.firebase.VybesFunctionsContract.FN_MANAGE_TEAM_MEMBER
import com.example.data.firebase.VybesFunctionsContract.FN_PROVISION_SUPER_ADMIN
import com.example.data.firebase.VybesFunctionsContract.FN_REFRESH_MUSIC_RECOMMENDATIONS
import com.example.data.firebase.VybesFunctionsContract.FN_REVOKE_TEAM_INVITE
import com.example.data.firebase.VybesFunctionsContract.ManageTeamMemberResponse
import com.example.data.firebase.VybesFunctionsContract.ProvisionSuperAdminResponse
import com.example.data.firebase.VybesFunctionsContract.RefreshMusicRecommendationsResponse
import com.example.data.firebase.VybesFunctionsContract.RevokeTeamInviteResponse
import com.example.data.firebase.VybesFunctionsContract.TeamMemberAction
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

/** Snapshot of caller authentication state checked locally as UX guard (server remains authoritative). */
data class CallerAuthSnapshot(
    val uid: String,
    val isEmailVerified: Boolean
)

/** Abstraction enabling pure JVM unit tests without mocking Firebase statics. */
interface CallableInvoker {
    suspend fun call(
        functionName: String,
        region: String,
        payload: Map<String, Any?>,
        timeoutMs: Long
    ): Any?
}

class FirebaseSdkCallableInvoker : CallableInvoker {
    override suspend fun call(
        functionName: String,
        region: String,
        payload: Map<String, Any?>,
        timeoutMs: Long
    ): Any? {
        val functions = FirebaseFunctions.getInstance(FirebaseApp.getInstance(), region)
        val callable = functions.getHttpsCallable(functionName).apply {
            setTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        }
        return callable.call(payload).await().getData()
    }
}

/**
 * Centralized, fail-closed client repository for all 8 VYBES callable Cloud Functions.
 * - Requires explicit validated region (never assumes a default region).
 * - Requires authenticated Firebase Auth user before invoking any callable.
 * - Server remains the sole authorization authority; never sends client-trusted role assertions.
 * - Performs zero automatic retries for destructive or non-idempotent operations.
 */
class VybesFunctionsRepository(
    private val regionProvider: () -> String?,
    private val authProvider: () -> CallerAuthSnapshot? = {
        Firebase.auth.currentUser?.let { CallerAuthSnapshot(it.uid, it.isEmailVerified) }
    },
    private val invoker: CallableInvoker = FirebaseSdkCallableInvoker(),
    private val defaultTimeoutMs: Long = 30_000L,
    private val cascadeTimeoutMs: Long = 60_000L
) {

    constructor(context: Context) : this(
        regionProvider = { context.getString(R.string.vybes_functions_region) }
    )

    private suspend fun <T> invokeCallable(
        functionName: String,
        payload: Map<String, Any?>,
        timeoutMs: Long = defaultTimeoutMs,
        requireVerifiedEmail: Boolean = false,
        parser: (Any?) -> T
    ): Result<T> = try {
        val caller = authProvider()
            ?: throw VybesBackendError.Unauthenticated("Please sign in before calling $functionName.")
        if (requireVerifiedEmail && !caller.isEmailVerified) {
            throw VybesBackendError.PermissionDenied("A verified email address is required for this action.")
        }
        val region = VybesFirebaseConfig.resolveAndValidateFunctionsRegion(regionProvider()).getOrThrow()
        val raw = invoker.call(functionName, region, payload, timeoutMs)
        Result.success(parser(raw))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(VybesErrorMapper.fromThrowable(e))
    }

    suspend fun provisionSuperAdmin(): Result<ProvisionSuperAdminResponse> =
        invokeCallable(
            functionName = FN_PROVISION_SUPER_ADMIN,
            payload = emptyMap(),
            requireVerifiedEmail = true,
            parser = VybesFunctionsContract::parseProvisionSuperAdminResponse
        )

    suspend fun createTeamInvite(
        email: String,
        role: String,
        customRoleId: String = "",
        permissions: List<String> = emptyList(),
        expiresHours: Int = 72
    ): Result<CreateTeamInviteResponse> {
        val payload = VybesFunctionsContract.buildCreateTeamInvitePayload(
            email = email,
            role = role,
            customRoleId = customRoleId,
            permissions = permissions,
            expiresHours = expiresHours
        ).getOrElse { return Result.failure(VybesErrorMapper.fromThrowable(it)) }
        return invokeCallable(
            functionName = FN_CREATE_TEAM_INVITE,
            payload = payload,
            parser = VybesFunctionsContract::parseCreateTeamInviteResponse
        )
    }

    suspend fun acceptTeamInvite(rawToken: String): Result<AcceptTeamInviteResponse> {
        val payload = VybesFunctionsContract.buildAcceptTeamInvitePayload(rawToken)
            .getOrElse { return Result.failure(VybesErrorMapper.fromThrowable(it)) }
        return invokeCallable(
            functionName = FN_ACCEPT_TEAM_INVITE,
            payload = payload,
            requireVerifiedEmail = true,
            parser = VybesFunctionsContract::parseAcceptTeamInviteResponse
        )
    }

    suspend fun revokeTeamInvite(inviteId: String): Result<RevokeTeamInviteResponse> {
        val payload = VybesFunctionsContract.buildRevokeTeamInvitePayload(inviteId)
            .getOrElse { return Result.failure(VybesErrorMapper.fromThrowable(it)) }
        return invokeCallable(
            functionName = FN_REVOKE_TEAM_INVITE,
            payload = payload,
            parser = VybesFunctionsContract::parseRevokeTeamInviteResponse
        )
    }

    suspend fun manageTeamMember(
        targetUid: String,
        action: TeamMemberAction,
        role: String? = null,
        permissions: List<String>? = null,
        revokeSharedAuthSessions: Boolean = false
    ): Result<ManageTeamMemberResponse> {
        val payload = VybesFunctionsContract.buildManageTeamMemberPayload(
            targetUid = targetUid,
            action = action,
            role = role,
            permissions = permissions,
            revokeSharedAuthSessions = revokeSharedAuthSessions
        ).getOrElse { return Result.failure(VybesErrorMapper.fromThrowable(it)) }
        return invokeCallable(
            functionName = FN_MANAGE_TEAM_MEMBER,
            payload = payload,
            parser = VybesFunctionsContract::parseManageTeamMemberResponse
        )
    }

    suspend fun deleteAccountCascade(
        deleteSharedAuthIdentity: Boolean = false,
        confirmDeleteSharedIdentity: String = ""
    ): Result<DeleteAccountCascadeResponse> {
        val payload = VybesFunctionsContract.buildDeleteAccountCascadePayload(
            deleteSharedAuthIdentity = deleteSharedAuthIdentity,
            confirmDeleteSharedIdentity = confirmDeleteSharedIdentity
        ).getOrElse { return Result.failure(VybesErrorMapper.fromThrowable(it)) }
        return invokeCallable(
            functionName = FN_DELETE_ACCOUNT_CASCADE,
            payload = payload,
            timeoutMs = cascadeTimeoutMs,
            parser = VybesFunctionsContract::parseDeleteAccountCascadeResponse
        )
    }

    suspend fun refreshMusicRecommendations(): Result<RefreshMusicRecommendationsResponse> =
        invokeCallable(
            functionName = FN_REFRESH_MUSIC_RECOMMENDATIONS,
            payload = emptyMap(),
            parser = VybesFunctionsContract::parseRefreshMusicRecommendationsResponse
        )

    suspend fun deleteMediaPrefix(prefix: String): Result<DeleteMediaPrefixResponse> {
        val payload = VybesFunctionsContract.buildDeleteMediaPrefixPayload(prefix)
            .getOrElse { return Result.failure(VybesErrorMapper.fromThrowable(it)) }
        return invokeCallable(
            functionName = FN_DELETE_MEDIA_PREFIX,
            payload = payload,
            parser = VybesFunctionsContract::parseDeleteMediaPrefixResponse
        )
    }
}

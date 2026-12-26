package com.example.data.firebase

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.example.util.PendingMfaChallenge
import com.example.util.VybesSmsMfaHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuthMultiFactorException
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

sealed interface EmailSignInOutcome {
    data class Success(val uid: String) : EmailSignInOutcome
    data class MfaRequired(val challenge: PendingMfaChallenge) : EmailSignInOutcome
    data class Failure(val message: String) : EmailSignInOutcome
}

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit
) {
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    val activity = context.findActivity() ?: run {
        onUnauthenticated()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onUnauthenticated()
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()
    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: FirebaseAuthMultiFactorException) {
            Log.w("Auth", "Auto sign-in requires MFA verification; routing to AuthScreen.")
            onUnauthenticated()
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    onAuthCancelled: () -> Unit = {},
    onMfaRequired: ((PendingMfaChallenge) -> Unit)? = null
) {
    val activity = context.findActivity() ?: run {
        onAuthError("Unable to launch Google Sign-In without an Activity context")
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onAuthError("Google Sign-In configuration missing: default_web_client_id not found")
        return
    }
    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()
    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onAuthError("Unexpected credential type returned")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            onAuthCancelled()
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseAuthMultiFactorException) {
            val challenge = VybesSmsMfaHelper.createPendingChallenge(e.resolver)
            when {
                challenge.smsHints.isEmpty() ->
                    onAuthError("Two-factor verification is required, but no supported SMS factor is enrolled on this account.")
                onMfaRequired != null ->
                    onMfaRequired(challenge)
                else ->
                    onAuthError("Two-factor SMS verification is required to complete sign-in.")
            }
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            onAuthError(e.localizedMessage ?: "Sign in failed. Please try again.")
        }
    }
}

fun signOutUser(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                Firebase.auth.signOut()
                onSignOutComplete()
            }
        }
    }
}

suspend fun signUpWithEmail(email: String, password: String): Result<String> = try {
    val result = Firebase.auth.createUserWithEmailAndPassword(email.trim(), password).await()
    val uid = result.user?.uid ?: error("Account creation did not return a user ID.")
    Result.success(uid)
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Log.e("Auth", "Email sign-up failed", e)
    Result.failure(IllegalStateException(mapFirebaseAuthError(e)))
}

/**
 * Authenticates via email/password and explicitly detects FirebaseAuthMultiFactorException
 * so callers can run the second-factor SMS OTP verification workflow instead of failing or
 * bypassing MFA.
 */
suspend fun signInWithEmailOutcome(email: String, password: String): EmailSignInOutcome = try {
    val result = Firebase.auth.signInWithEmailAndPassword(email.trim(), password).await()
    val uid = result.user?.uid
    if (uid.isNullOrBlank()) {
        EmailSignInOutcome.Failure("Sign-in did not return a user ID.")
    } else {
        EmailSignInOutcome.Success(uid)
    }
} catch (e: CancellationException) {
    throw e
} catch (e: FirebaseAuthMultiFactorException) {
    val challenge = VybesSmsMfaHelper.createPendingChallenge(e.resolver)
    if (challenge.smsHints.isEmpty()) {
        EmailSignInOutcome.Failure(
            "Two-factor verification is required, but no supported SMS factor is enrolled on this account."
        )
    } else {
        EmailSignInOutcome.MfaRequired(challenge)
    }
} catch (e: Exception) {
    Log.e("Auth", "Email sign-in failed", e)
    EmailSignInOutcome.Failure(mapFirebaseAuthError(e))
}

suspend fun signInWithEmail(email: String, password: String): Result<String> =
    when (val outcome = signInWithEmailOutcome(email, password)) {
        is EmailSignInOutcome.Success -> Result.success(outcome.uid)
        is EmailSignInOutcome.MfaRequired -> Result.failure(
            IllegalStateException("Two-factor SMS verification is required to complete sign-in.")
        )
        is EmailSignInOutcome.Failure -> Result.failure(IllegalStateException(outcome.message))
    }

private fun mapFirebaseAuthError(e: Exception): String {
    val msg = e.message.orEmpty()
    return when {
        e is com.google.firebase.auth.FirebaseAuthUserCollisionException ->
            "An account already exists with this email. Try logging in instead."
        e is com.google.firebase.auth.FirebaseAuthInvalidUserException ->
            "No account found for this email address."
        e is com.google.firebase.auth.FirebaseAuthInvalidCredentialsException ->
            "Invalid email or password. Please double-check and try again."
        e is com.google.firebase.auth.FirebaseAuthWeakPasswordException ->
            "Password is too weak. Use at least 6 characters."
        e is FirebaseAuthMultiFactorException ->
            "Two-factor SMS verification is required to complete sign-in."
        msg.contains("CONFIGURATION_NOT_FOUND", ignoreCase = true) ||
            msg.contains("OPERATION_NOT_ALLOWED", ignoreCase = true) ->
            "Email/Password sign-in isn't enabled in Firebase Console yet. Enable it under Authentication → Sign-in method, or use Continue with Google."
        msg.contains("NETWORK", ignoreCase = true) ->
            "Network error. Check your internet connection and try again."
        else -> e.localizedMessage ?: "Authentication failed. Please try again."
    }
}


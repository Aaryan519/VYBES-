package com.example.util

import android.app.Activity
import com.google.firebase.Firebase
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.MultiFactorInfo
import com.google.firebase.auth.MultiFactorResolver
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.auth.PhoneMultiFactorGenerator
import com.google.firebase.auth.PhoneMultiFactorInfo
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

data class EnrolledMfaFactor(
    val uid: String,
    val displayName: String,
    val maskedPhone: String
)

enum class MfaSignInErrorType {
    INVALID_OTP,
    CODE_EXPIRED,
    MFA_SESSION_EXPIRED,
    NETWORK_ERROR,
    RATE_LIMITED,
    INVALID_PHONE_FACTOR,
    MFA_NOT_ENABLED,
    RECENT_LOGIN_REQUIRED,
    CANCELLED,
    UNKNOWN
}

data class MfaErrorInfo(
    val type: MfaSignInErrorType,
    val message: String,
    val requiresReauth: Boolean = false,
    val requiresResend: Boolean = false
)

/**
 * In-memory representation of a pending SMS multi-factor sign-in challenge.
 * Never persist this object to disk or SavedStateHandle.
 */
data class PendingMfaChallenge(
    val resolver: MultiFactorResolver,
    val smsHints: List<EnrolledMfaFactor>
)

/**
 * Helper for real Firebase Identity Platform SMS Multi-Factor Authentication enrollment,
 * login challenge resolution, and removal. Requires Identity Platform + SMS MFA to be
 * enabled in Firebase Console before live OTP delivery will succeed.
 */
object VybesSmsMfaHelper {

    const val OTP_LENGTH = 6
    const val SMS_TIMEOUT_SECONDS = 60L

    fun enrolledFactors(): List<EnrolledMfaFactor> {
        val user = Firebase.auth.currentUser ?: return emptyList()
        return extractSmsHints(user.multiFactor.enrolledFactors)
    }

    fun hasEnrolledFactor(): Boolean = enrolledFactors().isNotEmpty()

    fun extractSmsHints(factors: List<MultiFactorInfo>): List<EnrolledMfaFactor> {
        return factors.mapNotNull { factor ->
            val phoneInfo = factor as? PhoneMultiFactorInfo ?: return@mapNotNull null
            EnrolledMfaFactor(
                uid = phoneInfo.uid,
                displayName = phoneInfo.displayName.orEmpty().ifBlank { "SMS Verification" },
                maskedPhone = maskPhoneNumber(phoneInfo.phoneNumber.orEmpty())
            )
        }
    }

    fun maskPhoneNumber(rawPhone: String): String {
        val clean = rawPhone.trim()
        if (clean.isEmpty()) return "Phone factor"
        if (clean.contains("*")) return clean
        val visibleTail = clean.takeLast(4)
        val prefix = if (clean.startsWith("+") && clean.length > 6) {
            clean.take(2)
        } else ""
        val hiddenCount = (clean.length - prefix.length - visibleTail.length).coerceAtLeast(2)
        return prefix + "*".repeat(hiddenCount.coerceAtMost(8)) + visibleTail
    }

    fun validateSmsOtp(rawCode: String): Result<String> {
        val code = rawCode.trim()
        return when {
            code.isEmpty() -> Result.failure(IllegalArgumentException("Enter the 6-digit SMS verification code."))
            !code.all(Char::isDigit) -> Result.failure(IllegalArgumentException("The verification code must contain digits only."))
            code.length != OTP_LENGTH -> Result.failure(IllegalArgumentException("Enter the complete 6-digit code sent to your phone."))
            else -> Result.success(code)
        }
    }

    fun createPendingChallenge(resolver: MultiFactorResolver): PendingMfaChallenge {
        return PendingMfaChallenge(
            resolver = resolver,
            smsHints = extractSmsHints(resolver.hints)
        )
    }

    suspend fun startSmsEnrollment(
        activity: Activity,
        e164PhoneNumber: String,
        onCodeSent: (verificationId: String) -> Unit,
        onError: (String) -> Unit
    ) {
        val user = Firebase.auth.currentUser ?: run {
            onError("You must be signed in to enroll SMS MFA.")
            return
        }
        val cleanPhone = e164PhoneNumber.trim()
        if (!cleanPhone.startsWith("+") || cleanPhone.length < 8) {
            onError("Enter a valid phone number in international format (e.g. +14155552671).")
            return
        }
        try {
            val session = user.multiFactor.session.await()
            val options = PhoneAuthOptions.newBuilder(Firebase.auth)
                .setPhoneNumber(cleanPhone)
                .setTimeout(SMS_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .setActivity(activity)
                .setMultiFactorSession(session)
                .setCallbacks(object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                    override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                        val id = credential.smsCode
                        if (id.isNullOrBlank()) {
                            onError("Auto-verification completed without an SMS code. Please try again.")
                        }
                    }

                    override fun onVerificationFailed(e: FirebaseException) {
                        onError(mapMfaError(e))
                    }

                    override fun onCodeSent(
                        verificationId: String,
                        token: PhoneAuthProvider.ForceResendingToken
                    ) {
                        onCodeSent(verificationId)
                    }
                })
                .build()
            PhoneAuthProvider.verifyPhoneNumber(options)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(mapMfaError(e))
        }
    }

    suspend fun completeSmsEnrollment(
        verificationId: String,
        smsCode: String,
        displayName: String = "Primary SMS"
    ): Result<Unit> = try {
        val user = Firebase.auth.currentUser ?: error("Not signed in.")
        val validCode = validateSmsOtp(smsCode).getOrThrow()
        if (verificationId.isBlank()) error("Verification session is missing. Request a new SMS code.")
        val credential = PhoneAuthProvider.getCredential(verificationId, validCode)
        val assertion = PhoneMultiFactorGenerator.getAssertion(credential)
        user.multiFactor.enroll(assertion, displayName).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(IllegalStateException(mapMfaError(e)))
    }

    /**
     * Initiates or resends an SMS OTP challenge for a pending multi-factor sign-in.
     * Supports selecting among enrolled phone factors and passing a ForceResendingToken.
     */
    fun startSmsSignInChallenge(
        activity: Activity,
        resolver: MultiFactorResolver,
        factorUid: String,
        forceResendingToken: PhoneAuthProvider.ForceResendingToken? = null,
        onCodeSent: (verificationId: String, resendToken: PhoneAuthProvider.ForceResendingToken) -> Unit,
        onAutoVerified: (PhoneAuthCredential) -> Unit,
        onError: (MfaErrorInfo) -> Unit
    ) {
        val hint = resolver.hints
            .filterIsInstance<PhoneMultiFactorInfo>()
            .firstOrNull { it.uid == factorUid }
        if (hint == null) {
            onError(
                MfaErrorInfo(
                    type = MfaSignInErrorType.INVALID_PHONE_FACTOR,
                    message = "Selected SMS factor is no longer available. Log in again to refresh.",
                    requiresReauth = true
                )
            )
            return
        }
        try {
            val builder = PhoneAuthOptions.newBuilder(Firebase.auth)
                .setActivity(activity)
                .setTimeout(SMS_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .setMultiFactorSession(resolver.session)
                .setMultiFactorHint(hint)
                .setCallbacks(object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                    override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                        onAutoVerified(credential)
                    }

                    override fun onVerificationFailed(e: FirebaseException) {
                        onError(classifyMfaException(e))
                    }

                    override fun onCodeSent(
                        verificationId: String,
                        token: PhoneAuthProvider.ForceResendingToken
                    ) {
                        onCodeSent(verificationId, token)
                    }
                })
            if (forceResendingToken != null) {
                builder.setForceResendingToken(forceResendingToken)
            }
            PhoneAuthProvider.verifyPhoneNumber(builder.build())
        } catch (e: Exception) {
            onError(classifyMfaException(e))
        }
    }

    /**
     * Verifies the SMS OTP code and completes the pending multi-factor sign-in.
     * Never returns success unless Firebase returns a valid authenticated user UID.
     */
    suspend fun completeSmsSignInChallenge(
        resolver: MultiFactorResolver,
        verificationId: String,
        smsCode: String
    ): Result<String> {
        if (verificationId.isBlank()) {
            return Result.failure(
                MfaSignInException(
                    MfaErrorInfo(
                        type = MfaSignInErrorType.CODE_EXPIRED,
                        message = "Verification session expired. Request a new SMS code.",
                        requiresResend = true
                    )
                )
            )
        }
        val validCode = validateSmsOtp(smsCode).getOrElse { err ->
            return Result.failure(
                MfaSignInException(
                    MfaErrorInfo(
                        type = MfaSignInErrorType.INVALID_OTP,
                        message = err.message ?: "Enter a valid 6-digit SMS code."
                    )
                )
            )
        }
        val credential = PhoneAuthProvider.getCredential(verificationId, validCode)
        return completeSmsSignInWithCredential(resolver, credential)
    }

    suspend fun completeSmsSignInWithCredential(
        resolver: MultiFactorResolver,
        credential: PhoneAuthCredential
    ): Result<String> = try {
        val assertion = PhoneMultiFactorGenerator.getAssertion(credential)
        val authResult = resolver.resolveSignIn(assertion).await()
        val uid = authResult.user?.uid
        if (uid.isNullOrBlank()) {
            Result.failure(
                MfaSignInException(
                    MfaErrorInfo(
                        type = MfaSignInErrorType.UNKNOWN,
                        message = "Multi-factor verification did not return a user session. Please log in again.",
                        requiresReauth = true
                    )
                )
            )
        } else {
            Result.success(uid)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(MfaSignInException(classifyMfaException(e)))
    }

    suspend fun unenrollFactor(factorUid: String): Result<Unit> = try {
        val user = Firebase.auth.currentUser ?: error("Not signed in.")
        val factor = user.multiFactor.enrolledFactors.firstOrNull { it.uid == factorUid }
            ?: error("Selected MFA factor not found.")
        user.multiFactor.unenroll(factor).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(IllegalStateException(mapMfaError(e)))
    }

    fun classifyMfaException(e: Exception): MfaErrorInfo {
        val code = (e as? FirebaseAuthException)?.errorCode
        val isNetwork = e is FirebaseNetworkException
        val isRecentLogin = e is FirebaseAuthRecentLoginRequiredException
        return classifyMfaError(
            errorCode = code,
            message = e.message,
            isNetworkException = isNetwork,
            isRecentLogin = isRecentLogin
        )
    }

    /**
     * Pure classification function for Firebase MFA/SMS verification errors.
     * Kept free of Android/Firebase runtime types for deterministic JVM unit testing.
     */
    fun classifyMfaError(
        errorCode: String?,
        message: String?,
        isNetworkException: Boolean = false,
        isRecentLogin: Boolean = false
    ): MfaErrorInfo {
        val code = errorCode.orEmpty().uppercase()
        val msg = message.orEmpty()
        return when {
            isRecentLogin || code == "ERROR_REQUIRES_RECENT_LOGIN" -> MfaErrorInfo(
                type = MfaSignInErrorType.RECENT_LOGIN_REQUIRED,
                message = "Please sign out and sign back in before changing SMS MFA settings.",
                requiresReauth = true
            )
            isNetworkException ||
                code == "ERROR_NETWORK_REQUEST_FAILED" ||
                msg.contains("NETWORK", ignoreCase = true) ||
                msg.contains("A network error", ignoreCase = true) -> MfaErrorInfo(
                type = MfaSignInErrorType.NETWORK_ERROR,
                message = "Network error. Check your internet connection and try again."
            )
            code == "ERROR_INVALID_VERIFICATION_CODE" ||
                msg.contains("INVALID_VERIFICATION_CODE", ignoreCase = true) ||
                msg.contains("invalid code", ignoreCase = true) -> MfaErrorInfo(
                type = MfaSignInErrorType.INVALID_OTP,
                message = "Incorrect verification code. Please check the SMS and try again."
            )
            code == "ERROR_INVALID_VERIFICATION_ID" ||
                code == "ERROR_MISSING_VERIFICATION_ID" ||
                msg.contains("INVALID_SESSION_INFO", ignoreCase = true) ||
                msg.contains("MISSING_SESSION_INFO", ignoreCase = true) ||
                msg.contains("code has expired", ignoreCase = true) ||
                msg.contains("sms code has expired", ignoreCase = true) -> MfaErrorInfo(
                type = MfaSignInErrorType.CODE_EXPIRED,
                message = "That SMS verification code has expired. Tap Resend Code for a new one.",
                requiresResend = true
            )
            code == "ERROR_SESSION_EXPIRED" ||
                msg.contains("ERROR_SESSION_EXPIRED", ignoreCase = true) ||
                msg.contains("SECOND_FACTOR_SESSION_EXPIRED", ignoreCase = true) ||
                msg.contains("INVALID_MFA_PENDING_CREDENTIAL", ignoreCase = true) ||
                msg.contains("MISSING_MFA_PENDING_CREDENTIAL", ignoreCase = true) -> MfaErrorInfo(
                type = MfaSignInErrorType.MFA_SESSION_EXPIRED,
                message = "Your sign-in verification session expired. Please enter your email and password again.",
                requiresReauth = true
            )
            code == "ERROR_QUOTA_EXCEEDED" ||
                code == "ERROR_TOO_MANY_REQUESTS" ||
                msg.contains("QUOTA_EXCEEDED", ignoreCase = true) ||
                msg.contains("TOO_MANY_ATTEMPTS", ignoreCase = true) ||
                msg.contains("TOO_MANY_REQUESTS", ignoreCase = true) -> MfaErrorInfo(
                type = MfaSignInErrorType.RATE_LIMITED,
                message = "Too many SMS requests. Please wait a few minutes and try again."
            )
            code == "ERROR_INVALID_PHONE_NUMBER" ||
                msg.contains("INVALID_PHONE_NUMBER", ignoreCase = true) -> MfaErrorInfo(
                type = MfaSignInErrorType.INVALID_PHONE_FACTOR,
                message = "Invalid phone number. Include country code (e.g. +14155552671)."
            )
            code == "ERROR_OPERATION_NOT_ALLOWED" ||
                msg.contains("OPERATION_NOT_ALLOWED", ignoreCase = true) ||
                msg.contains("CONFIGURATION_NOT_FOUND", ignoreCase = true) ||
                msg.contains("MULTI_FACTOR", ignoreCase = true) ||
                msg.contains("billing", ignoreCase = true) -> MfaErrorInfo(
                type = MfaSignInErrorType.MFA_NOT_ENABLED,
                message = "SMS MFA isn't enabled in Firebase Identity Platform yet. Enable SMS Multi-Factor Auth in Firebase Console first."
            )
            else -> MfaErrorInfo(
                type = MfaSignInErrorType.UNKNOWN,
                message = message?.takeIf { it.isNotBlank() } ?: "SMS MFA verification could not be completed."
            )
        }
    }

    fun mapMfaError(e: Exception): String = classifyMfaException(e).message
}

class MfaSignInException(val errorInfo: MfaErrorInfo) : Exception(errorInfo.message)

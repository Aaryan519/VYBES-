package com.example.util

import android.app.Activity
import com.google.firebase.Firebase
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.MultiFactorInfo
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

/**
 * Helper for real Firebase Identity Platform SMS Multi-Factor Authentication enrollment
 * and removal. Requires SMS MFA to be enabled in Firebase Console (Identity Platform)
 * before live OTP delivery will succeed.
 */
object VybesSmsMfaHelper {

    fun enrolledFactors(): List<EnrolledMfaFactor> {
        val user = Firebase.auth.currentUser ?: return emptyList()
        return user.multiFactor.enrolledFactors.map { factor: MultiFactorInfo ->
            val phone = (factor as? PhoneMultiFactorInfo)?.phoneNumber.orEmpty()
            EnrolledMfaFactor(
                uid = factor.uid,
                displayName = factor.displayName.orEmpty().ifBlank { "SMS Verification" },
                maskedPhone = phone.ifBlank { "Phone factor" }
            )
        }
    }

    fun hasEnrolledFactor(): Boolean = enrolledFactors().isNotEmpty()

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
                .setTimeout(60L, TimeUnit.SECONDS)
                .setActivity(activity)
                .setMultiFactorSession(session)
                .setCallbacks(object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                    override fun onVerificationCompleted(credential: com.google.firebase.auth.PhoneAuthCredential) {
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
        val code = smsCode.trim()
        if (code.length < 4) error("Enter the verification code sent to your phone.")
        val credential = PhoneAuthProvider.getCredential(verificationId, code)
        val assertion = PhoneMultiFactorGenerator.getAssertion(credential)
        user.multiFactor.enroll(assertion, displayName).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(IllegalStateException(mapMfaError(e)))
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

    fun mapMfaError(e: Exception): String {
        val msg = e.message.orEmpty()
        return when {
            e is FirebaseAuthRecentLoginRequiredException ->
                "Please sign out and sign back in before changing SMS MFA settings."
            msg.contains("OPERATION_NOT_ALLOWED", ignoreCase = true) ||
                msg.contains("CONFIGURATION_NOT_FOUND", ignoreCase = true) ||
                msg.contains("MULTI_FACTOR", ignoreCase = true) ||
                msg.contains("billing", ignoreCase = true) ->
                "SMS MFA isn't enabled in Firebase Identity Platform yet. Enable SMS Multi-Factor Auth in Firebase Console first."
            msg.contains("INVALID_PHONE_NUMBER", ignoreCase = true) ->
                "Invalid phone number. Include country code (e.g. +14155552671)."
            msg.contains("INVALID_VERIFICATION_CODE", ignoreCase = true) ->
                "Incorrect verification code. Please check the SMS and try again."
            msg.contains("QUOTA_EXCEEDED", ignoreCase = true) ||
                msg.contains("TOO_MANY_ATTEMPTS", ignoreCase = true) ->
                "Too many SMS requests. Please wait a few minutes and try again."
            else -> e.localizedMessage ?: "SMS MFA setup could not be completed."
        }
    }
}

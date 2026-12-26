package com.example

import com.example.util.MfaSignInErrorType
import com.example.util.VybesSmsMfaHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsMfaLoginFlowTest {

    @Test
    fun `validateSmsOtp accepts exact 6-digit codes and trims whitespace`() {
        assertEquals("123456", VybesSmsMfaHelper.validateSmsOtp("123456").getOrNull())
        assertEquals("004219", VybesSmsMfaHelper.validateSmsOtp(" 004219 ").getOrNull())
    }

    @Test
    fun `validateSmsOtp rejects empty, short, long, and non-digit codes`() {
        assertTrue(VybesSmsMfaHelper.validateSmsOtp("").isFailure)
        assertTrue(VybesSmsMfaHelper.validateSmsOtp("   ").isFailure)
        assertTrue(VybesSmsMfaHelper.validateSmsOtp("12345").isFailure)
        assertTrue(VybesSmsMfaHelper.validateSmsOtp("1234567").isFailure)
        assertTrue(VybesSmsMfaHelper.validateSmsOtp("12a456").isFailure)
        assertTrue(VybesSmsMfaHelper.validateSmsOtp("12 456").isFailure)
    }

    @Test
    fun `maskPhoneNumber hides middle digits while keeping tail`() {
        val masked = VybesSmsMfaHelper.maskPhoneNumber("+14155552671")
        assertTrue(masked.startsWith("+1"))
        assertTrue(masked.endsWith("2671"))
        assertTrue(masked.contains("*"))
        assertFalse(masked.contains("5552"))
        assertEquals("Phone factor", VybesSmsMfaHelper.maskPhoneNumber(""))
        assertEquals("+1******2671", VybesSmsMfaHelper.maskPhoneNumber("+1******2671"))
    }

    @Test
    fun `classifyMfaError maps invalid OTP without forcing reauth or resend`() {
        val byCode = VybesSmsMfaHelper.classifyMfaError("ERROR_INVALID_VERIFICATION_CODE", null)
        assertEquals(MfaSignInErrorType.INVALID_OTP, byCode.type)
        assertFalse(byCode.requiresReauth)
        assertFalse(byCode.requiresResend)

        val byMsg = VybesSmsMfaHelper.classifyMfaError(null, "INVALID_VERIFICATION_CODE")
        assertEquals(MfaSignInErrorType.INVALID_OTP, byMsg.type)
    }

    @Test
    fun `classifyMfaError maps expired SMS code to requiresResend`() {
        val byCode = VybesSmsMfaHelper.classifyMfaError("ERROR_INVALID_VERIFICATION_ID", null)
        assertEquals(MfaSignInErrorType.CODE_EXPIRED, byCode.type)
        assertTrue(byCode.requiresResend)
        assertFalse(byCode.requiresReauth)

        val byMsg = VybesSmsMfaHelper.classifyMfaError(null, "The sms code has expired.")
        assertEquals(MfaSignInErrorType.CODE_EXPIRED, byMsg.type)
        assertTrue(byMsg.requiresResend)
    }

    @Test
    fun `classifyMfaError maps expired MFA session to requiresReauth`() {
        val byCode = VybesSmsMfaHelper.classifyMfaError("ERROR_SESSION_EXPIRED", null)
        assertEquals(MfaSignInErrorType.MFA_SESSION_EXPIRED, byCode.type)
        assertTrue(byCode.requiresReauth)

        val byPending = VybesSmsMfaHelper.classifyMfaError(null, "INVALID_MFA_PENDING_CREDENTIAL")
        assertEquals(MfaSignInErrorType.MFA_SESSION_EXPIRED, byPending.type)
        assertTrue(byPending.requiresReauth)
    }

    @Test
    fun `classifyMfaError maps network, rate-limit, recent-login, and disabled states`() {
        val net = VybesSmsMfaHelper.classifyMfaError(null, "A network error occurred", isNetworkException = true)
        assertEquals(MfaSignInErrorType.NETWORK_ERROR, net.type)

        val netCode = VybesSmsMfaHelper.classifyMfaError("ERROR_NETWORK_REQUEST_FAILED", null)
        assertEquals(MfaSignInErrorType.NETWORK_ERROR, netCode.type)

        val quota = VybesSmsMfaHelper.classifyMfaError("ERROR_QUOTA_EXCEEDED", null)
        assertEquals(MfaSignInErrorType.RATE_LIMITED, quota.type)

        val recent = VybesSmsMfaHelper.classifyMfaError(null, "recent login", isRecentLogin = true)
        assertEquals(MfaSignInErrorType.RECENT_LOGIN_REQUIRED, recent.type)
        assertTrue(recent.requiresReauth)

        val disabled = VybesSmsMfaHelper.classifyMfaError("ERROR_OPERATION_NOT_ALLOWED", null)
        assertEquals(MfaSignInErrorType.MFA_NOT_ENABLED, disabled.type)

        val invalidPhone = VybesSmsMfaHelper.classifyMfaError("ERROR_INVALID_PHONE_NUMBER", null)
        assertEquals(MfaSignInErrorType.INVALID_PHONE_FACTOR, invalidPhone.type)
    }
}

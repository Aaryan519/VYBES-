package com.example

import com.example.util.VybesFcmTokenManager
import com.example.util.VybesSmsMfaHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase35SecurityHelpersTest {

    @Test
    fun fcmTokenDocId_isDeterministicAndFirestoreSafe() {
        val sample = "fcm_token_sample_abcdefghijklmnopqrstuvwxyz_0123456789"
        val id1 = VybesFcmTokenManager.tokenDocId(sample)
        val id2 = VybesFcmTokenManager.tokenDocId(sample)
        val idOther = VybesFcmTokenManager.tokenDocId(sample + "_diff")

        assertEquals(id1, id2)
        assertNotEquals(id1, idOther)
        assertEquals(40, id1.length)
        assertTrue(id1.matches(Regex("^[a-f0-9]{40}$")))
    }

    @Test
    fun mapMfaError_returnsActionableMessageWhenConsoleDisabled() {
        val msg = VybesSmsMfaHelper.mapMfaError(IllegalStateException("OPERATION_NOT_ALLOWED"))
        assertTrue(msg.contains("Identity Platform", ignoreCase = true))
    }

    @Test
    fun mapMfaError_returnsClearMessageForInvalidPhone() {
        val msg = VybesSmsMfaHelper.mapMfaError(IllegalStateException("INVALID_PHONE_NUMBER"))
        assertTrue(msg.contains("country code", ignoreCase = true))
    }
}

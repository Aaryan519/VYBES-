package com.example

import com.example.data.firebase.AccountValidation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class AccountValidationTest {

    @Test
    fun normalizeUsername_trimsStripsAtAndLowercases() {
        assertEquals("vybes_user.1", AccountValidation.normalizeUsername("  @VyBeS_User.1  "))
    }

    @Test
    fun validateUsernameFormat_acceptsValidHandles() {
        assertTrue(AccountValidation.validateUsernameFormat("alex_99").isSuccess)
        assertTrue(AccountValidation.validateUsernameFormat("dj.nova").isSuccess)
    }

    @Test
    fun validateUsernameFormat_rejectsInvalidHandles() {
        assertTrue(AccountValidation.validateUsernameFormat("ab").isFailure)
        assertTrue(AccountValidation.validateUsernameFormat("_leading").isFailure)
        assertTrue(AccountValidation.validateUsernameFormat("bad name").isFailure)
        assertTrue(AccountValidation.validateUsernameFormat("a".repeat(31)).isFailure)
    }

    @Test
    fun validateEmailAndPassword_workCorrectly() {
        assertTrue(AccountValidation.validateEmail("user@example.com").isSuccess)
        assertTrue(AccountValidation.validateEmail("not-an-email").isFailure)
        assertTrue(AccountValidation.validatePassword("12345").isFailure)
        assertTrue(AccountValidation.validatePassword("secret12").isSuccess)
    }

    @Test
    fun validateDateOfBirth_enforcesMinimumAge13() {
        val now = Calendar.getInstance()
        val under13Year = now.get(Calendar.YEAR) - 10
        val adultYear = now.get(Calendar.YEAR) - 20

        assertTrue(AccountValidation.validateDateOfBirth("$under13Year-01-01").isFailure)
        val adultResult = AccountValidation.validateDateOfBirth("$adultYear-01-01")
        assertTrue(adultResult.isSuccess)
        assertTrue((adultResult.getOrNull() ?: 0) >= 19)
        assertTrue(AccountValidation.validateDateOfBirth("2020-02-31").isFailure)
        assertTrue(AccountValidation.validateDateOfBirth("${now.get(Calendar.YEAR) + 1}-01-01").isFailure)
    }
}

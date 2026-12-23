package com.example.data.firebase

import java.util.Calendar
import java.util.Locale

object AccountValidation {
    const val MIN_AGE = 13
    const val MAX_AGE = 125
    private val USERNAME_REGEX = Regex("^[a-z0-9][a-z0-9_.]{2,29}$")
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")
    private val DOB_REGEX = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$")

    fun normalizeUsername(raw: String): String =
        raw.trim().removePrefix("@").lowercase(Locale.US)

    fun validateUsernameFormat(raw: String): Result<String> {
        val normalized = normalizeUsername(raw)
        if (normalized.length < 3) {
            return Result.failure(IllegalArgumentException("Username must be at least 3 characters."))
        }
        if (normalized.length > 30) {
            return Result.failure(IllegalArgumentException("Username must be 30 characters or fewer."))
        }
        if (!USERNAME_REGEX.matches(normalized)) {
            return Result.failure(
                IllegalArgumentException("Start with a letter or number; use only letters, numbers, underscores, or periods.")
            )
        }
        return Result.success(normalized)
    }

    fun validateEmail(raw: String): Result<String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Email address is required."))
        }
        if (trimmed.length > 254 || !EMAIL_REGEX.matches(trimmed)) {
            return Result.failure(IllegalArgumentException("Enter a valid email address."))
        }
        return Result.success(trimmed)
    }

    fun validatePassword(raw: String): Result<String> {
        if (raw.length < 6) {
            return Result.failure(IllegalArgumentException("Password must be at least 6 characters."))
        }
        return Result.success(raw)
    }

    /**
     * Parses a YYYY-MM-DD date of birth and returns computed age in years if valid and >= 13.
     */
    fun validateDateOfBirth(dob: String): Result<Int> {
        val match = DOB_REGEX.matchEntire(dob.trim())
            ?: return Result.failure(IllegalArgumentException("Use format YYYY-MM-DD for your date of birth."))
        val year = match.groupValues[1].toIntOrNull() ?: 0
        val month = match.groupValues[2].toIntOrNull() ?: 0
        val day = match.groupValues[3].toIntOrNull() ?: 0
        if (month !in 1..12 || day !in 1..31 || year < 1900) {
            return Result.failure(IllegalArgumentException("Enter a valid calendar date."))
        }

        val maxDay = Calendar.getInstance().apply {
            isLenient = false
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, 1)
        }.getActualMaximum(Calendar.DAY_OF_MONTH)
        if (day > maxDay) {
            return Result.failure(IllegalArgumentException("Enter a valid calendar date."))
        }

        val today = Calendar.getInstance()
        val birth = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
        }
        if (birth.after(today)) {
            return Result.failure(IllegalArgumentException("Date of birth cannot be in the future."))
        }

        var age = today.get(Calendar.YEAR) - birth.get(Calendar.YEAR)
        val todayDayOfYear = today.get(Calendar.DAY_OF_YEAR)
        val birthDayOfYear = birth.get(Calendar.DAY_OF_YEAR)
        if (todayDayOfYear < birthDayOfYear) {
            age--
        }
        return when {
            age < MIN_AGE -> Result.failure(
                IllegalArgumentException("You must be at least $MIN_AGE years old to create a VYBES account.")
            )
            age > MAX_AGE -> Result.failure(
                IllegalArgumentException("Please enter a valid date of birth.")
            )
            else -> Result.success(age)
        }
    }

    fun formatDob(year: Int, monthZeroBased: Int, dayOfMonth: Int): String =
        String.format(Locale.US, "%04d-%02d-%02d", year, monthZeroBased + 1, dayOfMonth)
}

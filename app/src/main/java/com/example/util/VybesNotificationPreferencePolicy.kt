package com.example.util

/**
 * Pure, deterministic notification display policy shared by FCM client handling and unit tests.
 *
 * Design guarantees:
 * - Critical alerts (`SECURITY`, `TEAM_INVITE`, `ANNOUNCEMENT`) are NEVER dropped even when
 *   preferences cannot be read or auth state is unavailable.
 * - Non-critical social categories (`LIKE`, `COMMENT`, `MESSAGE`, `FOLLOW`, `MENTION`,
 *   `STORY`, `REEL`, `REQUEST`) fail CLOSED on preference-read failure so muted categories
 *   are never accidentally violated.
 * - Failure logs record only non-PII type, error class name, and decision.
 */
object VybesNotificationPreferencePolicy {

    val CRITICAL_TYPES = setOf("SECURITY", "TEAM_INVITE", "ANNOUNCEMENT")

    enum class Decision {
        ALLOW_CRITICAL,
        ALLOW_PREF_ENABLED,
        ALLOW_GENERAL_DEFAULT,
        SUPPRESS_USER_MUTED,
        SUPPRESS_UNAUTHENTICATED,
        SUPPRESS_PREF_READ_FAILED
    }

    fun normalizeType(rawType: String?): String =
        rawType?.trim()?.uppercase().orEmpty().ifBlank { "GENERAL" }

    fun isCritical(type: String): Boolean = normalizeType(type) in CRITICAL_TYPES

    fun prefKeyForType(type: String): String? = when (normalizeType(type)) {
        "LIKE" -> "notifyLikes"
        "COMMENT" -> "notifyComments"
        "MESSAGE" -> "notifyMessages"
        "FOLLOW" -> "notifyFollows"
        "MENTION" -> "notifyMentions"
        "STORY" -> "notifyStories"
        "REEL" -> "notifyReels"
        "REQUEST" -> "notifyRequests"
        "CALL", "CALL_INVITE" -> "notifyCalls"
        else -> null
    }

    fun resolve(
        rawType: String?,
        isAuthenticated: Boolean,
        prefValue: Boolean?,
        readFailed: Boolean
    ): Decision {
        val type = normalizeType(rawType)
        if (type in CRITICAL_TYPES) return Decision.ALLOW_CRITICAL
        if (!isAuthenticated) return Decision.SUPPRESS_UNAUTHENTICATED
        val prefKey = prefKeyForType(type)
        if (readFailed) {
            return if (prefKey != null) {
                Decision.SUPPRESS_PREF_READ_FAILED
            } else {
                Decision.ALLOW_GENERAL_DEFAULT
            }
        }
        if (prefKey == null) return Decision.ALLOW_GENERAL_DEFAULT
        return if (prefValue == false) {
            Decision.SUPPRESS_USER_MUTED
        } else {
            Decision.ALLOW_PREF_ENABLED
        }
    }

    fun shouldDisplay(decision: Decision): Boolean = when (decision) {
        Decision.ALLOW_CRITICAL,
        Decision.ALLOW_PREF_ENABLED,
        Decision.ALLOW_GENERAL_DEFAULT -> true
        Decision.SUPPRESS_USER_MUTED,
        Decision.SUPPRESS_UNAUTHENTICATED,
        Decision.SUPPRESS_PREF_READ_FAILED -> false
    }

    /**
     * Non-PII diagnostic message for preference-read failures.
     * Deliberately excludes UIDs, FCM tokens, notification titles/bodies, and exception messages.
     */
    fun formatFailureLog(rawType: String?, errorClassName: String?, decision: Decision): String {
        val safeType = normalizeType(rawType).replace(Regex("[^A-Z0-9_]"), "_").take(32)
        val safeErr = errorClassName?.replace(Regex("[^a-zA-Z0-9_]"), "_").orEmpty().ifBlank { "Unknown" }.take(48)
        return "FCM preference read failed: type=$safeType error=$safeErr decision=${decision.name}"
    }
}

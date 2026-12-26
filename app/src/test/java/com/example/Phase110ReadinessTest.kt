package com.example

import com.example.data.firebase.VybesBackendError
import com.example.ui.viewmodel.MusicTasteErrorKind
import com.example.ui.viewmodel.classifyMusicTasteError
import com.example.util.VybesAppCheckPolicy
import com.example.util.VybesAppCheckPolicy.ProviderChoice
import com.example.util.VybesNotificationPreferencePolicy
import com.example.util.VybesNotificationPreferencePolicy.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Local JVM unit tests for Phase 1.10 Music recommendation UI error mapping,
 * App Check provider selection policy, and FCM notification preference policy.
 * Note: Pure policy tests — NOT live Firebase integration tests.
 */
class Phase110ReadinessTest {

    @Test
    fun musicTasteErrorClassifier_mapsAllFailureCategoriesWithoutFakeSuccess() {
        val (notCfgKind, notCfgMsg) = classifyMusicTasteError(
            VybesBackendError.NotConfigured("Cloud Functions region is not configured yet.")
        )
        assertEquals(MusicTasteErrorKind.BACKEND_UNAVAILABLE, notCfgKind)
        assertTrue(notCfgMsg.contains("local music playback", ignoreCase = true))

        val (fnMissingKind, _) = classifyMusicTasteError(
            VybesBackendError.FunctionNotFound("Backend function is not deployed yet.")
        )
        assertEquals(MusicTasteErrorKind.BACKEND_UNAVAILABLE, fnMissingKind)

        val (permKind, _) = classifyMusicTasteError(
            VybesBackendError.PermissionDenied("Permission denied.")
        )
        assertEquals(MusicTasteErrorKind.PERMISSION_DENIED, permKind)

        val (unauthKind, _) = classifyMusicTasteError(
            VybesBackendError.Unauthenticated("Sign in required.")
        )
        assertEquals(MusicTasteErrorKind.UNAUTHENTICATED, unauthKind)

        val (netKind, _) = classifyMusicTasteError(
            VybesBackendError.NetworkError("Offline.")
        )
        assertEquals(MusicTasteErrorKind.NETWORK_FAILURE, netKind)

        val (timeoutKind, _) = classifyMusicTasteError(
            VybesBackendError.Timeout("Deadline exceeded.")
        )
        assertEquals(MusicTasteErrorKind.NETWORK_FAILURE, timeoutKind)

        val (genKind, genMsg) = classifyMusicTasteError(IllegalStateException("Unexpected payload"))
        assertEquals(MusicTasteErrorKind.GENERIC, genKind)
        assertEquals("Unexpected payload", genMsg)
    }

    @Test
    fun appCheckPolicy_selectsDebugOrPlayIntegrityAndSkipsTestOrMissingFirebase() {
        assertEquals(
            ProviderChoice.SKIP_TEST_ENV,
            VybesAppCheckPolicy.selectProvider(isDebugBuild = true, fingerprint = "robolectric", hasFirebaseApp = true)
        )
        assertEquals(
            ProviderChoice.SKIP_FIREBASE_UNAVAILABLE,
            VybesAppCheckPolicy.selectProvider(isDebugBuild = false, fingerprint = "google/husky", hasFirebaseApp = false)
        )
        assertEquals(
            ProviderChoice.DEBUG,
            VybesAppCheckPolicy.selectProvider(isDebugBuild = true, fingerprint = "google/emu64xa", hasFirebaseApp = true)
        )
        assertEquals(
            ProviderChoice.PLAY_INTEGRITY,
            VybesAppCheckPolicy.selectProvider(isDebugBuild = false, fingerprint = "google/husky", hasFirebaseApp = true)
        )
        // Token auto-refresh remains disabled until Console Play Integrity setup is verified
        assertFalse(VybesAppCheckPolicy.DEFAULT_AUTO_REFRESH_ENABLED)

        val log = VybesAppCheckPolicy.formatInitLog(ProviderChoice.DEBUG, providerName = "DEBUG")
        assertTrue(log.contains("decision=DEBUG"))
        assertTrue(log.contains("provider=DEBUG"))
        assertFalse(log.contains("token="))
    }

    @Test
    fun fcmNotificationPolicy_preservesCriticalAlertsAndFailsClosedForSocialReadFailures() {
        // Critical alerts always deliver even if unauthenticated or preference read failed
        for (critical in listOf("SECURITY", "team_invite", "ANNOUNCEMENT")) {
            val d = VybesNotificationPreferencePolicy.resolve(
                rawType = critical,
                isAuthenticated = false,
                prefValue = false,
                readFailed = true
            )
            assertEquals(Decision.ALLOW_CRITICAL, d)
            assertTrue(VybesNotificationPreferencePolicy.shouldDisplay(d))
        }

        // Social notifications honor muted preferences
        val muted = VybesNotificationPreferencePolicy.resolve(
            rawType = "LIKE",
            isAuthenticated = true,
            prefValue = false,
            readFailed = false
        )
        assertEquals(Decision.SUPPRESS_USER_MUTED, muted)
        assertFalse(VybesNotificationPreferencePolicy.shouldDisplay(muted))

        // Enabled or unset preference allows social notification
        val enabled = VybesNotificationPreferencePolicy.resolve(
            rawType = "MESSAGE",
            isAuthenticated = true,
            prefValue = null,
            readFailed = false
        )
        assertEquals(Decision.ALLOW_PREF_ENABLED, enabled)
        assertTrue(VybesNotificationPreferencePolicy.shouldDisplay(enabled))

        // Preference-read failure fails CLOSED for preference-controlled social categories
        val socialFailure = VybesNotificationPreferencePolicy.resolve(
            rawType = "COMMENT",
            isAuthenticated = true,
            prefValue = null,
            readFailed = true
        )
        assertEquals(Decision.SUPPRESS_PREF_READ_FAILED, socialFailure)
        assertFalse(VybesNotificationPreferencePolicy.shouldDisplay(socialFailure))

        // Unauthenticated non-critical notifications are suppressed
        val unauth = VybesNotificationPreferencePolicy.resolve(
            rawType = "FOLLOW",
            isAuthenticated = false,
            prefValue = true,
            readFailed = false
        )
        assertEquals(Decision.SUPPRESS_UNAUTHENTICATED, unauth)
        assertFalse(VybesNotificationPreferencePolicy.shouldDisplay(unauth))

        // Unmapped general notifications default to allowed when authenticated
        assertNull(VybesNotificationPreferencePolicy.prefKeyForType("GENERAL"))
        val general = VybesNotificationPreferencePolicy.resolve(
            rawType = "GENERAL",
            isAuthenticated = true,
            prefValue = null,
            readFailed = true
        )
        assertEquals(Decision.ALLOW_GENERAL_DEFAULT, general)
        assertTrue(VybesNotificationPreferencePolicy.shouldDisplay(general))

        // Non-PII failure log excludes arbitrary punctuation/secrets
        val log = VybesNotificationPreferencePolicy.formatFailureLog(
            rawType = "like",
            errorClassName = "FirebaseFirestoreException",
            decision = Decision.SUPPRESS_PREF_READ_FAILED
        )
        assertEquals(
            "FCM preference read failed: type=LIKE error=FirebaseFirestoreException decision=SUPPRESS_PREF_READ_FAILED",
            log
        )
    }
}

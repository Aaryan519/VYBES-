package com.example.util

import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

/**
 * Release App Check provider using Google Play Integrity attestation.
 * Live enforcement remains OFF until Play Integrity Console registration is completed.
 */
object VybesAppCheckProvider {
    fun install(appCheck: FirebaseAppCheck, autoRefreshEnabled: Boolean): String {
        appCheck.installAppCheckProviderFactory(
            PlayIntegrityAppCheckProviderFactory.getInstance(),
            autoRefreshEnabled
        )
        return "PLAY_INTEGRITY"
    }
}

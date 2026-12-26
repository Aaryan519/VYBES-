package com.example.util

import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

/**
 * Debug-only App Check provider. Excluded physically from release APKs via `debugImplementation`.
 * Never hardcodes, stores, or logs any debug token.
 */
object VybesAppCheckProvider {
    fun install(appCheck: FirebaseAppCheck, autoRefreshEnabled: Boolean): String {
        appCheck.installAppCheckProviderFactory(
            DebugAppCheckProviderFactory.getInstance(),
            autoRefreshEnabled
        )
        return "DEBUG"
    }
}

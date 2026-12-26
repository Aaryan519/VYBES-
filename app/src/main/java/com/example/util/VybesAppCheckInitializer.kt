package com.example.util

import android.content.Context
import android.os.Build
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck

/**
 * Pure, unit-testable selection policy for Firebase App Check initialization.
 * Never enables live server enforcement and never reads, stores, or logs debug tokens.
 */
object VybesAppCheckPolicy {

    enum class ProviderChoice {
        PLAY_INTEGRITY,
        DEBUG,
        SKIP_TEST_ENV,
        SKIP_FIREBASE_UNAVAILABLE
    }

    /**
     * Token auto-refresh stays disabled until Play Integrity SHA-256 fingerprints and
     * App Check Console registration are verified after 26 December 2026.
     */
    const val DEFAULT_AUTO_REFRESH_ENABLED = false

    fun selectProvider(
        isDebugBuild: Boolean,
        fingerprint: String?,
        hasFirebaseApp: Boolean
    ): ProviderChoice {
        if (fingerprint.equals("robolectric", ignoreCase = true)) {
            return ProviderChoice.SKIP_TEST_ENV
        }
        if (!hasFirebaseApp) {
            return ProviderChoice.SKIP_FIREBASE_UNAVAILABLE
        }
        return if (isDebugBuild) {
            ProviderChoice.DEBUG
        } else {
            ProviderChoice.PLAY_INTEGRITY
        }
    }

    fun formatInitLog(choice: ProviderChoice, providerName: String? = null, errorClass: String? = null): String {
        val base = "AppCheck init decision=${choice.name}"
        val withProvider = if (!providerName.isNullOrBlank()) "$base provider=$providerName" else base
        return if (!errorClass.isNullOrBlank()) "$withProvider error=$errorClass" else withProvider
    }
}

/**
 * Installs Firebase App Check strictly before any Firebase service (Auth/Firestore/Storage/Functions/FCM)
 * is accessed. Debug provider is physically isolated to the `debug` source set and excluded from release APKs.
 */
object VybesAppCheckInitializer {
    private const val TAG = "VybesAppCheck"

    @Volatile
    private var initialized = false

    @Volatile
    var lastDecision: VybesAppCheckPolicy.ProviderChoice? = null
        private set

    fun initialize(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val hasFirebaseApp = try {
                FirebaseApp.getApps(context).isNotEmpty() || FirebaseApp.initializeApp(context) != null
            } catch (e: Exception) {
                Log.w(TAG, VybesAppCheckPolicy.formatInitLog(
                    VybesAppCheckPolicy.ProviderChoice.SKIP_FIREBASE_UNAVAILABLE,
                    errorClass = e.javaClass.simpleName
                ))
                lastDecision = VybesAppCheckPolicy.ProviderChoice.SKIP_FIREBASE_UNAVAILABLE
                initialized = true
                return
            }

            val choice = VybesAppCheckPolicy.selectProvider(
                isDebugBuild = BuildConfig.DEBUG,
                fingerprint = Build.FINGERPRINT,
                hasFirebaseApp = hasFirebaseApp
            )
            lastDecision = choice

            if (choice == VybesAppCheckPolicy.ProviderChoice.SKIP_TEST_ENV ||
                choice == VybesAppCheckPolicy.ProviderChoice.SKIP_FIREBASE_UNAVAILABLE
            ) {
                Log.i(TAG, VybesAppCheckPolicy.formatInitLog(choice))
                initialized = true
                return
            }

            try {
                val appCheck = FirebaseAppCheck.getInstance()
                val installedProvider = VybesAppCheckProvider.install(
                    appCheck = appCheck,
                    autoRefreshEnabled = VybesAppCheckPolicy.DEFAULT_AUTO_REFRESH_ENABLED
                )
                Log.i(TAG, VybesAppCheckPolicy.formatInitLog(choice, providerName = installedProvider))
            } catch (e: Exception) {
                // Non-fatal while live enforcement is OFF so emulator/local development keeps working.
                Log.w(TAG, VybesAppCheckPolicy.formatInitLog(choice, errorClass = e.javaClass.simpleName))
            } finally {
                initialized = true
            }
        }
    }
}

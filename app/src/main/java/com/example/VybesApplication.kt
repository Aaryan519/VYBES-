package com.example

import android.app.Application
import com.example.util.VybesAppCheckInitializer

/**
 * Application entry point ensuring Firebase App Check provider selection runs
 * before MainActivity, MessagingService, or any Firebase SDK calls.
 */
class VybesApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        VybesAppCheckInitializer.initialize(this)
    }
}

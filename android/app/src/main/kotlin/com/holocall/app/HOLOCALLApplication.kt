package com.holocall.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import timber.log.Timber

/**
 * HOLOCALL Application class.
 * Entry point for the application with Hilt dependency injection.
 */
@HiltAndroidApp
class HOLOCALLApplication : Application() {

    override fun onCreate() {
        super.onCreate()

        // Initialize Timber for logging
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
    }
}

package com.holocall.app

import android.app.Application
import com.holocall.app.util.CrashCatcher
import dagger.hilt.android.HiltAndroidApp
import timber.log.Timber

/**
 * HOLOCALL Application class.
 * Entry point for the application with Hilt dependency injection.
 */
@HiltAndroidApp
class HOLOCALLApplication : Application() {

    override fun onCreate() {
        // CrashCatcher FIRST — before anything that could itself crash, so a
        // device-only bring-up failure is captured as a shareable report
        // (shown by CrashReportActivity when the report file exists).
        CrashCatcher.install(this)

        super.onCreate()

        // Initialize Timber for logging
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }

        CrashCatcher.launchReportIfPresent(this)
    }
}

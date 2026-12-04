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
        // CrashCatcher is installed even earlier by StartupCatcherProvider
        // (before Firebase/Hilt providers). Installing again is idempotent.
        CrashCatcher.install(this)

        super.onCreate()

        // Initialize Timber for logging
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }

        // Appearance preference must be loaded before any activity composes
        // (a call can open straight from a notification, without MainActivity).
        runCatching { com.holocall.design.theme.ThemePreference.init(this)
        runCatching { com.holocall.design.theme.AppearancePreference.init(this) } }

        CrashCatcher.launchReportIfPresent(this)
    }
}

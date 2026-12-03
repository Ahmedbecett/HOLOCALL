package com.holocall.app.presentation

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.holocall.app.presentation.navigation.HolocallNavHost
import com.holocall.app.util.CrashCatcher
import com.holocall.design.theme.HolocallTheme
import dagger.hilt.android.AndroidEntryPoint

/**
 * Main Activity - Single Activity architecture.
 * All navigation is handled via Jetpack Compose Navigation.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.holocall.common.util.LanguageManager.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // super.onCreate() MUST come first — Android throws
        // SuperNotCalledException otherwise (the v1.0.3 device crash:
        // the report hand-off returned before super, and every launch died).
        super.onCreate(savedInstanceState)

        // Now the report hand-off is safe: hand a saved crash report to the
        // Compose-free, Hilt-free report screen and leave immediately.
        if (CrashCatcher.hasFreshReport(this)) {
            startActivity(android.content.Intent(this, com.holocall.app.util.CrashReportActivity::class.java))
            finish()
            return
        }
        CrashCatcher.markUiReached(this)
        enableEdgeToEdge()
        // Appearance (System / Light / Dark) is read before the first frame so
        // no screen can paint the wrong palette at startup.
        com.holocall.design.theme.ThemePreference.init(this)

        setContent {
            HolocallTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    HolocallNavHost()
                }
            }
        }
    }
}

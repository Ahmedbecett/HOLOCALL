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

    override fun onCreate(savedInstanceState: Bundle?) {
        // Report check BEFORE super.onCreate(): if Hilt injection or anything
        // else in the boot path is what crashes, the report screen (which has
        // NO Hilt and NO Compose) still opens.
        if (CrashCatcher.hasFreshReport(this)) {
            startActivity(android.content.Intent(this, com.holocall.app.util.CrashReportActivity::class.java))
            finish()
            return
        }
        super.onCreate(savedInstanceState)
        CrashCatcher.markUiReached(this)
        enableEdgeToEdge()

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

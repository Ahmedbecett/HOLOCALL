package com.holocall.app.presentation

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.holocall.app.presentation.navigation.HolocallNavHost
import com.holocall.app.util.CrashCatcher
import com.holocall.design.theme.HolocallTheme
import kotlinx.coroutines.launch
import dagger.hilt.android.AndroidEntryPoint

/**
 * Main Activity - Single Activity architecture.
 * All navigation is handled via Jetpack Compose Navigation.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @javax.inject.Inject
    lateinit var incomingCallWatcher: com.holocall.app.service.IncomingCallWatcher

    private var incomingCallJob: kotlinx.coroutines.Job? = null

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        android.util.Log.i("MainActivity", "Notification permission granted=$granted")
    }

    /**
     * Ring for incoming calls while this screen is alive. Push (FCM) is the
     * primary path, but the deployed server has no Firebase service account, so
     * without this the receiver's phone never rang at all.
     */
    override fun onResume() {
        super.onResume()
        if (incomingCallJob?.isActive == true) return
        incomingCallJob = lifecycleScope.launch {
            incomingCallWatcher.loop()
        }
    }

    override fun onPause() {
        incomingCallJob?.cancel()
        incomingCallJob = null
        super.onPause()
    }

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
        dispatchNotificationIntent(intent)
        enableEdgeToEdge()
        // Appearance (System / Light / Dark) is read before the first frame so
        // no screen can paint the wrong palette at startup.
        com.holocall.design.theme.ThemePreference.init(this)
        runCatching { com.holocall.design.theme.AppearancePreference.init(this) }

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

        // Android 13+ blocks every app notification until the runtime permission
        // is granted. Declaring POST_NOTIFICATIONS in the manifest alone is not
        // sufficient, so ask once and let the user manage a later denial in OS settings.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            val preferences = getSharedPreferences("notification-permissions", MODE_PRIVATE)
            if (!preferences.getBoolean("asked", false)) {
                preferences.edit().putBoolean("asked", true).apply()
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dispatchNotificationIntent(intent)
    }

    private fun dispatchNotificationIntent(intent: Intent?) {
        if (intent?.getStringExtra(com.holocall.app.service.HOLOCALLFirebaseMessagingService.EXTRA_NOTIFICATION_TYPE) != "MESSAGE") {
            return
        }
        val conversationId = intent.getStringExtra(
            com.holocall.app.service.HOLOCALLFirebaseMessagingService.EXTRA_CONVERSATION_ID,
        ).orEmpty()
        if (conversationId.isBlank()) return
        com.holocall.app.service.NotificationNavigation.dispatch(
            com.holocall.app.service.NotificationNavigationTarget(
                conversationId = conversationId,
                peerId = intent.getStringExtra(
                    com.holocall.app.service.HOLOCALLFirebaseMessagingService.EXTRA_PEER_ID,
                ).orEmpty(),
                peerName = intent.getStringExtra(
                    com.holocall.app.service.HOLOCALLFirebaseMessagingService.EXTRA_PEER_NAME,
                ).orEmpty(),
                notificationId = intent.getStringExtra(
                    com.holocall.app.service.HOLOCALLFirebaseMessagingService.EXTRA_NOTIFICATION_ID,
                ).orEmpty(),
            ),
        )
        // Do not replay the same tap if Android recreates this activity later.
        intent.removeExtra(com.holocall.app.service.HOLOCALLFirebaseMessagingService.EXTRA_NOTIFICATION_TYPE)
        intent.removeExtra(com.holocall.app.service.HOLOCALLFirebaseMessagingService.EXTRA_CONVERSATION_ID)
        intent.removeExtra(com.holocall.app.service.HOLOCALLFirebaseMessagingService.EXTRA_PEER_ID)
        intent.removeExtra(com.holocall.app.service.HOLOCALLFirebaseMessagingService.EXTRA_PEER_NAME)
        intent.removeExtra(com.holocall.app.service.HOLOCALLFirebaseMessagingService.EXTRA_NOTIFICATION_ID)
    }
}

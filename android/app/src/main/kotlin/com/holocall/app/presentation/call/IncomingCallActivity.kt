package com.holocall.app.presentation.call

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import com.holocall.app.presentation.navigation.route.MainRoutes
import com.holocall.calls.data.IncomingCallData
import com.holocall.calls.presentation.IncomingCallScreen
import com.holocall.design.theme.HolocallTheme
import dagger.hilt.android.AndroidEntryPoint

/**
 * Incoming Call Activity
 *
 * Shows when there's an incoming call.
 * - Full-screen even when device is locked
 * - Turn on screen
 * - Dismiss keyguard (if allowed by system)
 *
 * This activity respects Android's permissions and doesn't bypass system restrictions.
 */
@AndroidEntryPoint
class IncomingCallActivity : ComponentActivity() {

    companion object {
        const val EXTRA_CALL_ID = "callId"
        const val EXTRA_CALLER_ID = "callerId"
        const val EXTRA_CALLER_NAME = "callerName"
        const val EXTRA_CALL_TYPE = "callType"
        const val EXTRA_AVATAR_MODEL_KEY = "avatarModelKey"
        const val EXTRA_AVATAR_PREVIEW_KEY = "avatarPreviewKey"

        fun createIntent(
            context: Context,
            callId: String,
            callerId: String,
            callerName: String,
            callType: String,
        ): Intent {
            return Intent(context, IncomingCallActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION
                putExtra(EXTRA_CALL_ID, callId)
                putExtra(EXTRA_CALLER_ID, callerId)
                putExtra(EXTRA_CALLER_NAME, callerName)
                putExtra(EXTRA_CALL_TYPE, callType)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Allow showing over lock screen
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)

            val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            keyguardManager.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            )
        }

        enableEdgeToEdge()

        setContent {
            HolocallTheme {
                IncomingCallContent(
                    callData = getCallDataFromIntent(),
                    onAccept = { handleAccept() },
                    onDecline = { handleDecline() },
                    onMuteRingtone = { /* Mute ringtone */ },
                )
            }
        }
    }

    private fun getCallDataFromIntent(): IncomingCallData {
        return IncomingCallData(
            callId = intent.getStringExtra(EXTRA_CALL_ID) ?: "",
            callerId = intent.getStringExtra(EXTRA_CALLER_ID) ?: "",
            callerName = intent.getStringExtra(EXTRA_CALLER_NAME) ?: "Unknown",
            callerUsername = "",
            callType = intent.getStringExtra(EXTRA_CALL_TYPE) ?: "HOLOGRAM",
            callerAvatarPreviewKey = intent.getStringExtra(EXTRA_AVATAR_PREVIEW_KEY),
            callerAvatarModelKey = intent.getStringExtra(EXTRA_AVATAR_MODEL_KEY),
        )
    }

    private fun handleAccept() {
        val callId = intent.getStringExtra(EXTRA_CALL_ID) ?: return
        val callerId = intent.getStringExtra(EXTRA_CALLER_ID) ?: return
        val callerName = intent.getStringExtra(EXTRA_CALLER_NAME) ?: "Unknown"
        val callType = intent.getStringExtra(EXTRA_CALL_TYPE) ?: "HOLOGRAM"

        // Start active call activity
        val callIntent = Intent(this, CallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(CallActivity.EXTRA_CALL_ID, callId)
            putExtra(CallActivity.EXTRA_CONTACT_ID, callerId)
            putExtra(CallActivity.EXTRA_CONTACT_NAME, callerName)
            putExtra(CallActivity.EXTRA_CALL_TYPE, callType)
        }
        startActivity(callIntent)

        finish()
    }

    private fun handleDecline() {
        // TODO: Send reject to backend via API
        finish()
    }
}

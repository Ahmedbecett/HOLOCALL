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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.holocall.app.presentation.navigation.route.MainRoutes
import com.holocall.calls.data.IncomingCallData
import com.holocall.calls.presentation.IncomingCallScreen
import com.holocall.design.theme.HolocallTheme
import com.holocall.network.data.remote.HolocallApiClient
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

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

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.holocall.common.util.LanguageManager.wrap(newBase))
    }

    @Inject lateinit var apiClient: HolocallApiClient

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

        // Messenger-style incoming ringtone + vibration
        com.holocall.app.util.CallTonePlayer.playIncoming(this)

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
                // Fetch the caller's avatar GLB (signed URL) so the incoming
                // screen shows THEIR hologram; fallback humanoid otherwise.
                var callData by remember { mutableStateOf(getCallDataFromIntent()) }

                LaunchedEffect(callData.callerId) {
                    if (callData.callerId.isNotBlank()) {
                        when (val res = safeApiCall { apiClient.getPeerAvatar(callData.callerId) }) {
                            is Result.Success -> {
                                val url = res.data.body()?.avatar?.modelUrl
                                if (!url.isNullOrBlank()) {
                                    callData = callData.copy(remoteAvatarUrl = url)
                                }
                            }
                            else -> Unit
                        }
                    }
                }

                IncomingCallScreen(
                    callData = callData,
                    onAccept = { handleAccept() },
                    onDecline = { handleDecline() },
                    onMuteRingtone = { com.holocall.app.util.CallTonePlayer.muteRingtone() },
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
        com.holocall.app.util.CallTonePlayer.stopAll()
        val callId = intent.getStringExtra(EXTRA_CALL_ID) ?: return
        val callerId = intent.getStringExtra(EXTRA_CALLER_ID) ?: return
        val callerName = intent.getStringExtra(EXTRA_CALLER_NAME) ?: "Unknown"
        val callType = intent.getStringExtra(EXTRA_CALL_TYPE) ?: "HOLOGRAM"

        // Tell the backend the call was answered (caller receives the signal),
        // then open the active call screen as the answering side.
        lifecycleScope.launch {
            runCatching { apiClient.acceptCall(callId) }
                .onFailure { Timber.w(it, "acceptCall failed") }
        }

        // Start active call activity
        val callIntent = CallActivity.createIntent(this, callId, callerId, callerName, callType, isCaller = false)
        startActivity(callIntent)

        finish()
    }

    private fun handleDecline() {
        com.holocall.app.util.CallTonePlayer.stopAll()
        val callId = intent.getStringExtra(EXTRA_CALL_ID)
        if (callId != null) {
            lifecycleScope.launch {
                runCatching { apiClient.rejectCall(callId) }
                    .onFailure { Timber.w(it, "rejectCall failed") }
            }
        }
        finish()
    }

    override fun onDestroy() {
        com.holocall.app.util.CallTonePlayer.stopAll()
        super.onDestroy()
    }
}
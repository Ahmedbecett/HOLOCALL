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

    private val acceptingCall = mutableStateOf(false)
    private val decliningCall = mutableStateOf(false)
    private val callActionError = mutableStateOf<String?>(null)

    companion object {
        const val EXTRA_CALL_ID = "callId"
        /** True while the ring screen is on screen (guards the poller). */
        @Volatile
        var isVisible: Boolean = false
            private set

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
        isVisible = true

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
                    accepting = acceptingCall.value,
                    declining = decliningCall.value,
                    errorMessage = callActionError.value,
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
        if (acceptingCall.value || decliningCall.value) return
        val callId = intent.getStringExtra(EXTRA_CALL_ID).orEmpty()
        val callerId = intent.getStringExtra(EXTRA_CALLER_ID).orEmpty()
        if (callId.isBlank() || callerId.isBlank()) {
            callActionError.value = "This call invite is incomplete. Close it and try again."
            return
        }

        acceptingCall.value = true
        callActionError.value = null
        val callerName = intent.getStringExtra(EXTRA_CALLER_NAME) ?: "Unknown"
        val callType = intent.getStringExtra(EXTRA_CALL_TYPE) ?: "HOLOGRAM"

        // Do not start WebRTC until the server has actually accepted the call.
        // Starting both asynchronously allowed the callee to join a call that
        // was still RINGING (or whose accept request had failed).
        lifecycleScope.launch {
            val response = try {
                kotlinx.coroutines.withTimeoutOrNull(12_000) { apiClient.acceptCall(callId) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.w(error, "acceptCall failed")
                null
            }
            val accepted = response?.takeIf { it.isSuccessful }?.body()
            if (accepted?.let { it.callId == callId && it.status == "CONNECTED" } == true) {
                com.holocall.app.util.CallTonePlayer.stopAll()
                val callIntent = CallActivity.createIntent(
                    this@IncomingCallActivity,
                    callId,
                    callerId,
                    callerName,
                    callType,
                    isCaller = false,
                )
                startActivity(callIntent)
                finish()
            } else {
                acceptingCall.value = false
                callActionError.value = if (response == null) {
                    "Couldn't accept the call. Check your connection and retry."
                } else {
                    "This call is no longer available."
                }
            }
        }
    }

    private fun handleDecline() {
        if (acceptingCall.value || decliningCall.value) return
        val callId = intent.getStringExtra(EXTRA_CALL_ID).orEmpty()
        if (callId.isBlank()) {
            finish()
            return
        }

        decliningCall.value = true
        callActionError.value = null
        com.holocall.app.util.CallTonePlayer.stopAll()
        lifecycleScope.launch {
            val response = try {
                kotlinx.coroutines.withTimeoutOrNull(12_000) { apiClient.rejectCall(callId) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.w(error, "rejectCall failed")
                null
            }
            if (response?.isSuccessful == true) {
                finish()
            } else {
                decliningCall.value = false
                callActionError.value = if (response == null) {
                    "Couldn't decline yet. Check your connection and retry."
                } else {
                    "The call couldn't be declined. Please try again."
                }
            }
        }
    }

    override fun onDestroy() {
        isVisible = false
        com.holocall.app.util.CallTonePlayer.stopAll()
        super.onDestroy()
    }
}
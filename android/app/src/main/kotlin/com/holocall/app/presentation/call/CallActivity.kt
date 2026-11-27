package com.holocall.app.presentation.call

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.core.content.ContextCompat
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.holocall.app.service.CallService
import com.holocall.calls.data.ActiveCallData
import com.holocall.calls.presentation.ActiveCallScreen
import com.holocall.design.theme.HolocallTheme
import dagger.hilt.android.AndroidEntryPoint
import timber.log.Timber

/**
 * Active Call Activity
 *
 * Shows the 3D avatar during an active call.
 * Requires camera and microphone permissions.
 * Starts CallService for foreground execution.
 */
@AndroidEntryPoint
class CallActivity : ComponentActivity() {

    companion object {
        const val EXTRA_CALL_ID = "callId"
        const val EXTRA_CONTACT_ID = "contactId"
        const val EXTRA_CONTACT_NAME = "contactName"
        const val EXTRA_CALL_TYPE = "callType"
        const val EXTRA_AVATAR_MODEL_KEY = "avatarModelKey"
        const val EXTRA_AVATAR_PREVIEW_KEY = "avatarPreviewKey"
        const val EXTRA_SESSION_ID = "sessionId"

        fun createIntent(
            context: Context,
            callId: String,
            contactId: String,
            contactName: String,
            callType: String,
        ): Intent {
            return Intent(context, CallActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                putExtra(EXTRA_CALL_ID, callId)
                putExtra(EXTRA_CONTACT_ID, contactId)
                putExtra(EXTRA_CONTACT_NAME, contactName)
                putExtra(EXTRA_CALL_TYPE, callType)
            }
        }
    }

    private var isMicOn = true
    private var isSpeakerOn = true
    private var isCameraOn = true

    @OptIn(ExperimentalPermissionsApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Request permissions
        val cameraPermissionState = rememberPermissionState(Manifest.permission.CAMERA)
        val microphonePermissionState = rememberPermissionState(Manifest.permission.RECORD_AUDIO)

        if (!cameraPermissionState.status.isGranted || !microphonePermissionState.status.isGranted) {
            cameraPermissionState.launchPermissionRequest()
            microphonePermissionState.launchPermissionRequest()
        }

        // Start call service
        startCallService()

        setContent {
            HolocallTheme {
                ActiveCallContent(
                    callData = getCallDataFromIntent(),
                    onToggleMic = { handleToggleMic() },
                    onToggleSpeaker = { handleToggleSpeaker() },
                    onToggleCamera = { handleToggleCamera() },
                    onSwitchCamera = { /* TODO: Switch front/back camera */ },
                    onEndCall = { handleEndCall() },
                    onChangeAngle = { /* TODO: Change camera angle */ },
                    onChangeBackground = { /* TODO: Change background */ },
                    onOpenChat = { /* TODO: Open chat overlay */ },
                )
            }
        }
    }

    private fun startCallService() {
        val callId = intent.getStringExtra(EXTRA_CALL_ID) ?: return
        val contactId = intent.getStringExtra(EXTRA_CONTACT_ID) ?: return
        val contactName = intent.getStringExtra(EXTRA_CONTACT_NAME) ?: "Unknown"
        val callType = intent.getStringExtra(EXTRA_CALL_TYPE) ?: "HOLOGRAM"

        val serviceIntent = Intent(this, CallService::class.java).apply {
            action = CallService.ACTION_START_CALL
            putExtra(CallService.EXTRA_CALL_ID, callId)
            putExtra(CallService.EXTRA_CONTACT_ID, contactId)
            putExtra(CallService.EXTRA_CONTACT_NAME, contactName)
            putExtra(CallService.EXTRA_CALL_TYPE, callType)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }
    }

    private fun getCallDataFromIntent(): ActiveCallData {
        return ActiveCallData(
            callId = intent.getStringExtra(EXTRA_CALL_ID) ?: "",
            sessionId = intent.getStringExtra(EXTRA_SESSION_ID) ?: "",
            contactId = intent.getStringExtra(EXTRA_CONTACT_ID) ?: "",
            contactName = intent.getStringExtra(EXTRA_CONTACT_NAME) ?: "Unknown",
            callType = intent.getStringExtra(EXTRA_CALL_TYPE) ?: "HOLOGRAM",
            callerAvatarModelKey = intent.getStringExtra(EXTRA_AVATAR_MODEL_KEY),
            callerAvatarPreviewKey = intent.getStringExtra(EXTRA_AVATAR_PREVIEW_KEY),
            startedAt = System.currentTimeMillis(),
        )
    }

    private fun handleToggleMic() {
        isMicOn = !isMicOn
        Timber.d("Microphone: ${if (isMicOn) "ON" else "OFF"}")
        // TODO: Update WebRTC audio track
    }

    private fun handleToggleSpeaker() {
        isSpeakerOn = !isSpeakerOn
        Timber.d("Speaker: ${if (isSpeakerOn) "ON" else "OFF"}")
        // TODO: Update audio routing
    }

    private fun handleToggleCamera() {
        isCameraOn = !isCameraOn
        Timber.d("Camera: ${if (isCameraOn) "ON" else "OFF"}")
        // TODO: Update WebRTC video track
    }

    private fun handleEndCall() {
        val callId = intent.getStringExtra(EXTRA_CALL_ID)

        // Stop call service
        val serviceIntent = Intent(this, CallService::class.java).apply {
            action = CallService.ACTION_END_CALL
        }
        startService(serviceIntent)

        Timber.d("Call ended: $callId")
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        Timber.d("CallActivity destroyed")
    }
}

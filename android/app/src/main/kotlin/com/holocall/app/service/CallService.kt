package com.holocall.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import com.holocall.app.R
import com.holocall.app.presentation.call.CallActivity
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import javax.inject.Inject

/**
 * Foreground notification/lifecycle for active calls. WebRTC media and
 * audio routing are owned by CallActivity/WebRtcManager; this service keeps
 * the call notification visible and persists server-side call termination.
 */
@AndroidEntryPoint
class CallService : Service() {

    @Inject lateinit var apiClient: HolocallApiClient

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    companion object {
        const val CHANNEL_ID = "call_channel"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START_CALL = "ACTION_START_CALL"
        const val ACTION_END_CALL = "ACTION_END_CALL"

        const val EXTRA_CALL_ID = "extra_call_id"
        const val EXTRA_CONTACT_ID = "extra_contact_id"
        const val EXTRA_CONTACT_NAME = "extra_contact_name"
        const val EXTRA_CALL_TYPE = "extra_call_type"
        const val EXTRA_IS_CALLER = "extra_is_caller"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        Timber.d("CallService created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_CALL -> handleStartCall(intent)
            ACTION_END_CALL -> handleEndCall(intent)
            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun handleStartCall(intent: Intent) {
        val callId = intent.getStringExtra(EXTRA_CALL_ID)?.takeIf { it.isNotBlank() }
        if (callId == null) {
            Timber.w("Ignoring call-service start without a call ID")
            stopSelf()
            return
        }
        val contactId = intent.getStringExtra(EXTRA_CONTACT_ID).orEmpty()
        val contactName = intent.getStringExtra(EXTRA_CONTACT_NAME) ?: "Unknown"
        val callType = intent.getStringExtra(EXTRA_CALL_TYPE) ?: "HOLOGRAM"
        val isCaller = intent.getBooleanExtra(EXTRA_IS_CALLER, false)

        Timber.d("Starting call notification: $callId with $contactName")

        val notification = createCallNotification(contactId, contactName, callType, callId, isCaller)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var serviceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (!callType.equals("AUDIO", ignoreCase = true)) {
                serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
            startForeground(NOTIFICATION_ID, notification, serviceType)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun handleEndCall(intent: Intent?) {
        val callId = intent?.getStringExtra(EXTRA_CALL_ID)
        Timber.d("Ending call${callId?.let { ": $it" } ?: ""}")

        if (callId.isNullOrBlank()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        // Keep this short-lived service alive while the server transition is
        // persisted. The Activity may finish immediately; its lifecycle scope
        // would cancel the same request and leave future calls blocked as
        // CONNECTED in the database.
        serviceScope.launch {
            val response = withTimeoutOrNull(5_000) {
                runCatching { apiClient.endCall(callId) }
                    .onFailure { Timber.w(it, "Could not persist end-call request for $callId") }
                    .getOrNull()
            }
            if (response != null && !response.isSuccessful) {
                Timber.w("End-call request for $callId returned HTTP ${response.code()}")
            }
            withContext(Dispatchers.Main) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createCallNotification(
        contactId: String,
        contactName: String,
        callType: String,
        callId: String,
        isCaller: Boolean,
    ): android.app.Notification {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, CallActivity::class.java).apply {
                putExtra(CallActivity.EXTRA_CALL_ID, callId)
                putExtra(CallActivity.EXTRA_CONTACT_ID, contactId)
                putExtra(CallActivity.EXTRA_CONTACT_NAME, contactName)
                putExtra(CallActivity.EXTRA_CALL_TYPE, callType)
                putExtra(CallActivity.EXTRA_IS_CALLER, isCaller)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(contactName)
            .setContentText("$callType call in progress")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val callChannel = NotificationChannel(
                CHANNEL_ID,
                "Active Calls",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Notifications for active calls"
                setShowBadge(false)
            }

            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(callChannel)
        }
    }
}

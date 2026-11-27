package com.holocall.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.holocall.app.R
import com.holocall.app.presentation.call.CallActivity
import com.holocall.app.presentation.call.IncomingCallActivity
import dagger.hilt.android.AndroidEntryPoint
import timber.log.Timber

/**
 * Foreground service for managing active calls.
 * Handles WebRTC connection lifecycle, audio routing,
 * and notification updates during calls.
 */
@AndroidEntryPoint
class CallService : Service() {

    companion object {
        const val CHANNEL_ID = "call_channel"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START_CALL = "ACTION_START_CALL"
        const val ACTION_ACCEPT_CALL = "ACTION_ACCEPT_CALL"
        const val ACTION_END_CALL = "ACTION_END_CALL"
        const val ACTION_TOGGLE_MIC = "ACTION_TOGGLE_MIC"
        const val ACTION_TOGGLE_SPEAKER = "ACTION_TOGGLE_SPEAKER"

        const val EXTRA_CALL_ID = "extra_call_id"
        const val EXTRA_CONTACT_ID = "extra_contact_id"
        const val EXTRA_CONTACT_NAME = "extra_contact_name"
        const val EXTRA_CALL_TYPE = "extra_call_type"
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
            ACTION_ACCEPT_CALL -> handleAcceptCall(intent)
            ACTION_END_CALL -> handleEndCall()
            ACTION_TOGGLE_MIC -> handleToggleMic()
            ACTION_TOGGLE_SPEAKER -> handleToggleSpeaker()
        }
        return START_STICKY
    }

    private fun handleStartCall(intent: Intent) {
        val callId = intent.getStringExtra(EXTRA_CALL_ID) ?: return
        val contactId = intent.getStringExtra(EXTRA_CONTACT_ID) ?: return
        val contactName = intent.getStringExtra(EXTRA_CONTACT_NAME) ?: "Unknown"
        val callType = intent.getStringExtra(EXTRA_CALL_TYPE) ?: "HOLOGRAM"

        Timber.d("Starting call: $callId with $contactName")

        val notification = createCallNotification(contactName, callType, callId)
        startForeground(NOTIFICATION_ID, notification)

        // TODO: Initialize WebRTC connection
        // TODO: Load 3D avatar model
        // TODO: Start audio capture
    }

    private fun handleAcceptCall(intent: Intent) {
        val callId = intent.getStringExtra(EXTRA_CALL_ID) ?: return
        Timber.d("Accepting call: $callId")

        // TODO: Accept WebRTC offer
        // TODO: Load caller's avatar
    }

    private fun handleEndCall() {
        Timber.d("Ending call")

        // TODO: Close WebRTC connection
        // TODO: Save call history

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun handleToggleMic() {
        Timber.d("Toggling microphone")
        // TODO: Toggle audio track enabled state
    }

    private fun handleToggleSpeaker() {
        Timber.d("Toggling speaker")
        // TODO: Toggle audio routing
    }

    private fun createCallNotification(contactName: String, callType: String, callId: String): android.app.Notification {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, CallActivity::class.java).apply {
                putExtra(EXTRA_CALL_ID, callId)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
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

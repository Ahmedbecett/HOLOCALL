package com.holocall.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.holocall.app.BuildConfig
import com.holocall.app.R
import com.holocall.app.presentation.MainActivity
import com.holocall.app.presentation.call.IncomingCallActivity
import com.holocall.network.data.local.TokenManager
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import timber.log.Timber
import java.io.IOException

/**
 * Firebase Cloud Messaging service for HOLOCALL.
 * Handles incoming push notifications for calls, messages, and friend requests.
 */
class HOLOCALLFirebaseMessagingService : FirebaseMessagingService() {

    companion object {
        const val CHANNEL_CALLS = "call_notifications"
        const val CHANNEL_MESSAGES = "message_notifications"
        const val CHANNEL_GENERAL = "general_notifications"
        const val EXTRA_NOTIFICATION_TYPE = "notificationType"
        const val EXTRA_CONVERSATION_ID = "conversationId"
        const val EXTRA_PEER_ID = "peerId"
        const val EXTRA_PEER_NAME = "peerName"
        const val EXTRA_NOTIFICATION_ID = "notificationId"
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Timber.d("FCM token refreshed")
        // Register/refresh the device + push token with the HOLOCALL backend
        // so incoming-call pushes reach this phone.
        registerDeviceToken(token)
    }

    /**
     * PUT /devices — persists deviceId + FCM pushToken against the logged-in
     * user. If no user is logged in yet, LoginViewModel re-registers after
     * authentication (see registerDevice after successful login).
     */
    private fun registerDeviceToken(pushToken: String) {
        val accessToken = runCatching {
            kotlinx.coroutines.runBlocking {
                TokenManager(applicationContext).getAccessToken()
            }
        }.getOrNull()

        if (accessToken.isNullOrBlank()) {
            Timber.d("No session yet — device registration deferred to login")
            return
        }

        val deviceId = Settings.Secure.getString(
            applicationContext.contentResolver,
            Settings.Secure.ANDROID_ID,
        ) ?: return

        val payload = JSONObject().apply {
            put("deviceId", deviceId)
            put("platform", "ANDROID")
            put("pushToken", pushToken)
            put("deviceModel", "${Build.MANUFACTURER} ${Build.MODEL}")
        }.toString()

        val request = Request.Builder()
            .url(BuildConfig.API_BASE_URL + "devices")
            .put(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Authorization", "Bearer $accessToken")
            .build()

        OkHttpClient().newCall(request).enqueue(object : Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                Timber.w(e, "Device registration failed")
            }

            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                response.use {
                    if (it.isSuccessful) {
                        Timber.d("Device registered with push token")
                    } else {
                        Timber.w("Device registration rejected: ${it.code}")
                    }
                }
            }
        })
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        Timber.d("FCM message received: ${message.data}")

        val notificationType = message.data["type"] ?: return

        when (notificationType) {
            "INCOMING_CALL" -> handleIncomingCall(message)
            "MISSED_CALL" -> handleMissedCall(message)
            "MESSAGE" -> handleMessage(message)
            "FRIEND_REQUEST" -> handleFriendRequest(message)
            "AVATAR_COMPLETE" -> handleAvatarComplete(message)
            else -> Timber.w("Unknown notification type: $notificationType")
        }
    }

    private fun handleIncomingCall(message: RemoteMessage) {
        val callId = message.data["callId"] ?: return
        val callerId = message.data["callerId"] ?: return
        val callerName = message.data["callerName"] ?: "Unknown"
        val callType = message.data["callType"] ?: "HOLOGRAM"

        Timber.d("Incoming call from $callerName")

        // Show full-screen notification for incoming call
        val fullScreenIntent = Intent(this, IncomingCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION
            putExtra("callId", callId)
            putExtra("callerId", callerId)
            putExtra("callerName", callerName)
            putExtra("callType", callType)
        }

        val fullScreenPendingIntent = PendingIntent.getActivity(
            this,
            callId.hashCode(),
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_CALLS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Incoming $callType call")
            .setContentText(callerName)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .setAutoCancel(true)
            .build()

        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(callId.hashCode(), notification)
    }

    private fun handleMissedCall(message: RemoteMessage) {
        val callerName = message.data["callerName"] ?: "Unknown"

        val notification = NotificationCompat.Builder(this, CHANNEL_CALLS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Missed call")
            .setContentText("You missed a call from $callerName")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        showNotification(notification, "missed_call_${System.currentTimeMillis()}".hashCode())
    }

    private fun handleMessage(message: RemoteMessage) {
        val conversationId = message.data["conversationId"] ?: return
        val senderName = message.data["senderName"] ?: "Unknown"
        val messageContent = message.data["content"] ?: "New message"

        val openConversation = Intent(this, MainActivity::class.java).apply {
            action = "com.holocall.OPEN_MESSAGE"
            // Bring the app forward without clearing an active CallActivity
            // from the task; the ongoing call can continue behind the chat.
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_NOTIFICATION_TYPE, "MESSAGE")
            putExtra(EXTRA_CONVERSATION_ID, conversationId)
            putExtra(EXTRA_PEER_ID, message.data["senderId"].orEmpty())
            putExtra(EXTRA_PEER_NAME, senderName)
            putExtra(EXTRA_NOTIFICATION_ID, message.data["notificationId"].orEmpty())
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            conversationId.hashCode(),
            openConversation,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(senderName)
            .setContentText(messageContent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .build()

        showNotification(notification, "message_${conversationId.hashCode()}".hashCode())
    }

    private fun handleFriendRequest(message: RemoteMessage) {
        val senderName = message.data["senderName"] ?: "Someone"

        val notification = NotificationCompat.Builder(this, CHANNEL_GENERAL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("New friend request")
            .setContentText("$senderName sent you a friend request")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()

        showNotification(notification, "friend_request_${System.currentTimeMillis()}".hashCode())
    }

    private fun handleAvatarComplete(message: RemoteMessage) {
        val notification = NotificationCompat.Builder(this, CHANNEL_GENERAL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Avatar Ready!")
            .setContentText("Your digital avatar has been created successfully.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()

        showNotification(notification, "avatar_complete_${System.currentTimeMillis()}".hashCode())
    }

    private fun showNotification(notification: android.app.Notification, id: Int) {
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(id, notification)
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            // Call notifications
            val callChannel = NotificationChannel(
                CHANNEL_CALLS,
                "Calls",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Notifications for incoming and missed calls"
                setShowBadge(false)
            }

            // Message notifications
            val messageChannel = NotificationChannel(
                CHANNEL_MESSAGES,
                "Messages",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Notifications for new messages"
            }

            // General notifications
            val generalChannel = NotificationChannel(
                CHANNEL_GENERAL,
                "General",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Other notifications"
            }

            notificationManager.createNotificationChannels(
                listOf(callChannel, messageChannel, generalChannel),
            )
        }
    }
}

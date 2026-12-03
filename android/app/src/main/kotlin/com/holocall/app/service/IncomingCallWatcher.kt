package com.holocall.app.service

import android.content.Context
import android.util.Log
import com.holocall.app.presentation.call.IncomingCallActivity
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.delay

/**
 * Makes the phone ring for an incoming call **without depending on FCM**.
 *
 * Why it exists: the only ringing path was
 * `HOLOCALLFirebaseMessagingService`, and the backend sends push only when a
 * Firebase service account is configured (`FCM_PROJECT_ID` /
 * `FIREBASE_SERVICE_ACCOUNT_JSON`). Those env vars are absent on the deployed
 * server, so `FcmService.isEnabled == false`, the push is skipped and the
 * receiver's phone never rang — which reads as "the call button does nothing".
 *
 * This watcher polls `GET /calls/incoming` (RINGING, addressed to me, younger
 * than 45 s) every few seconds while the app is in the foreground and opens the
 * real incoming-call screen. Push remains the faster path when it is configured;
 * both converge on the same [IncomingCallActivity].
 */
@Singleton
class IncomingCallWatcher @Inject constructor(
    private val apiClient: HolocallApiClient,
    private val tokenManager: com.holocall.network.data.local.TokenManager,
    @ApplicationContext private val context: Context,
) {
    /** Calls already surfaced, so a 3-second poll cannot spawn 15 ring screens. */
    private val handled = java.util.Collections.newSetFromMap(
        java.util.concurrent.ConcurrentHashMap<String, Boolean>(),
    )

    @Volatile
    private var polling = false

    /** Runs until the caller cancels the coroutine (activity paused). */
    suspend fun loop(intervalMs: Long = 3_000L) {
        if (polling) return
        polling = true
        try {
            while (true) {
                if (!IncomingCallActivity.isVisible && !CallActivityState.inCall) {
                    pollOnce()
                }
                delay(intervalMs)
            }
        } finally {
            polling = false
        }
    }

    private suspend fun pollOnce() {
        // Signed out: a protected poll would answer 401 forever and make the
        // token chain shout "session expired" on the login screen.
        if (runCatching { tokenManager.getAccessToken() }.getOrNull() == null) return
        val response = try {
            apiClient.getIncomingCall()
        } catch (error: Throwable) {
            // Offline is normal here: never crash the app from the poller.
            Log.d(TAG, "incoming-call poll failed: ${error.message}")
            return
        }
        if (!response.isSuccessful) {
            if (response.code() == 401) handled.clear()
            return
        }
        val call = response.body()?.call
        if (call == null) {
            // Nothing ringing: forget the ids so a later call can ring again.
            handled.clear()
            return
        }
        if (!handled.add(call.callId)) return
        Log.i(TAG, "incoming call ${call.callId} from ${call.callerId} (${call.callType})")
        runCatching {
            context.startActivity(
                IncomingCallActivity.createIntent(
                    context = context,
                    callId = call.callId,
                    callerId = call.callerId,
                    callerName = call.callerName.orEmpty(),
                    callType = call.callType,
                ),
            )
        }.onFailure { Log.w(TAG, "could not open the incoming-call screen: ${it.message}") }
    }

    private companion object {
        const val TAG = "IncomingCallWatcher"
    }
}

/** Tiny shared flag so the poller stays quiet while a call screen is running. */
object CallActivityState {
    @Volatile
    var inCall: Boolean = false
}

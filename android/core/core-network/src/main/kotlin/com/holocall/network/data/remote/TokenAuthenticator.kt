package com.holocall.network.data.remote

import com.holocall.network.BuildConfig
import com.holocall.network.data.local.SessionManager
import com.holocall.network.data.local.TokenManager
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * ROOT FIX for "Server error HTTP 401":
 *
 * The backend issues access tokens that expire after 15 minutes
 * (JWT_EXPIRES_IN '15m') plus a 7-day refresh token. Until now the app
 * had NO refresh flow — so 15 minutes after every login, ALL requests
 * started returning 401 forever (Home/Profile dead-end screens).
 *
 * This OkHttp Authenticator makes every 401 transparent:
 *   1. POST /auth/refresh with the refresh token (bare client — no
 *      interceptor/authenticator loop).
 *   2. Save the fresh token pair and REPLAY the original request once.
 *   3. If the refresh token is dead too: clear the session and fire
 *      SessionManager.sessionExpired → the app returns to Welcome with
 *      a notice instead of a permanent error screen.
 *
 * Concurrent 401s are deduplicated: threads re-check whether the stored
 * access token already changed before refreshing again.
 */
class TokenAuthenticator @Inject constructor(
    private val tokenManager: TokenManager,
    private val sessionManager: SessionManager,
) : Authenticator {

    /** Bare client for the refresh call — must never recurse into this authenticator. */
    private val refreshClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .build()

    override fun authenticate(route: Route?, response: Response): Request? {
        val path = response.request.url.encodedPath

        // Public endpoints 401 for wrong credentials — nothing to refresh.
        if (path.endsWith("/auth/login") ||
            path.endsWith("/auth/register") ||
            path.endsWith("/auth/refresh") ||
            path.endsWith("/health")
        ) {
            return null
        }

        val expiredAccess = response.request.header("Authorization")?.removePrefix("Bearer ")

        synchronized(this) {
            // Another thread may have refreshed while we waited on the lock.
            val current = runBlocking { tokenManager.getAccessToken() }
            if (current != null && current != expiredAccess) {
                return response.request.newBuilder()
                    .header("Authorization", "Bearer $current")
                    .build()
            }

            val refreshToken = runBlocking { tokenManager.getRefreshToken() }
                ?: return signOut()

            val refreshRequest = try {
                Request.Builder()
                    .url(BuildConfig.API_BASE_URL + "auth/refresh")
                    .post(
                        JSONObject(mapOf("refreshToken" to refreshToken))
                            .toString()
                            .toRequestBody("application/json".toMediaType()),
                    )
                    .build()
            } catch (_: Exception) {
                return signOut()
            }

            val refreshed = try {
                refreshClient.newCall(refreshRequest).execute()
            } catch (_: Exception) {
                // Network failure while refreshing — do NOT kill the session
                // (the refresh token may still be valid); just surface the 401.
                return null
            }

            refreshed.use { resp ->
                if (!resp.isSuccessful) return signOut()

                val body = resp.body?.string() ?: return signOut()
                val json = runCatching { JSONObject(body) }.getOrNull()
                    ?: return signOut()
                val newAccess = json.optString("accessToken").takeIf { it.isNotBlank() }
                    ?: return signOut()
                val newRefresh = json.optString("refreshToken")
                    .takeIf { it.isNotBlank() } ?: refreshToken

                runBlocking { tokenManager.saveTokens(newAccess, newRefresh) }

                return response.request.newBuilder()
                    .header("Authorization", "Bearer $newAccess")
                    .build()
            }
        }
    }

    private fun signOut(): Request? {
        runBlocking { tokenManager.clearTokens() }
        sessionManager.expireSession()
        return null
    }
}

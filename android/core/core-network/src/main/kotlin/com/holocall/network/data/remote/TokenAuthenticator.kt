package com.holocall.network.data.remote

import com.holocall.network.BuildConfig
import com.holocall.network.data.local.SessionManager
import com.holocall.network.data.local.TokenManager
import com.holocall.network.data.local.UserCache
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import org.json.JSONObject
import timber.log.Timber
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * ROOT FIX for "Server error HTTP 401":
 *
 * The backend issues access tokens that expire after 15 minutes
 * (JWT_EXPIRES_IN '15m') plus a 7-day refresh token. This OkHttp
 * Authenticator makes every 401 transparent:
 *   1. POST /auth/refresh with the refresh token (bare client — no
 *      interceptor/authenticator loop).
 *   2. Save the fresh token pair and REPLAY the original request once.
 *   3. Sign out ONLY when the backend definitively rejects the refresh
 *      token (HTTP 400/401). Transient failures — Render free-tier cold
 *      start 502/503, rate limits — must NEVER kill the session: the
 *      original 401 surfaces instead and Retry refreshes again.
 *
 * Concurrent 401s are deduplicated: threads re-check whether the stored
 * access token already changed before refreshing again.
 */
class TokenAuthenticator @Inject constructor(
    private val tokenManager: TokenManager,
    private val sessionManager: SessionManager,
    private val userCache: UserCache,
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

        // No stored session at all (never signed in, or signed out already):
        // this 401 is simply an unauthenticated call. Signalling "session
        // expired" here produced an endless toast on the login screen, because
        // background pollers keep hitting protected routes.
        val storedAccess = runBlocking { tokenManager.getAccessToken() }
        val storedRefresh = runBlocking { tokenManager.getRefreshToken() }
        if (storedAccess == null && storedRefresh == null) {
            Timber.d("401 without a stored session — no expiry notice")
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

            val refreshToken = storedRefresh ?: return signOut("no refresh token stored")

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
                return signOut("could not build refresh request")
            }

            val refreshed = try {
                refreshClient.newCall(refreshRequest).execute()
            } catch (e: Exception) {
                // Network failure while refreshing — do NOT kill the session
                // (the refresh token may still be valid); surface the 401.
                Timber.w(e, "Token refresh network failure — keeping session")
                return null
            }

            refreshed.use { resp ->
                val code = resp.code
                when {
                    // Definitive rejection: refresh token is malformed/expired.
                    code == 400 || code == 401 -> return signOut("refresh rejected HTTP $code")

                    // Transient (Render cold start 502/503, rate limits...):
                    // keep the session; the original 401 goes to the UI and
                    // Retry will refresh again once the server is up.
                    !resp.isSuccessful -> {
                        Timber.w("Token refresh transient failure HTTP %d — keeping session", code)
                        return null
                    }
                }

                val body = resp.body?.string() ?: return signOut("empty refresh body")
                val json = runCatching { JSONObject(body) }.getOrNull()
                    ?: return signOut("unparseable refresh body")
                val newAccess = json.optString("accessToken").takeIf { it.isNotBlank() }
                    ?: return signOut("refresh body missing accessToken")
                val newRefresh = json.optString("refreshToken")
                    .takeIf { it.isNotBlank() } ?: refreshToken

                runBlocking { tokenManager.saveTokens(newAccess, newRefresh) }
                Timber.i("Access token refreshed transparently (HTTP %d)", code)

                return response.request.newBuilder()
                    .header("Authorization", "Bearer $newAccess")
                    .build()
            }
        }
    }

    private fun signOut(reason: String): Request? {
        Timber.w("Session signed out: %s", reason)
        runBlocking {
            tokenManager.clearTokens()
            userCache.clear()
        }
        sessionManager.expireSession()
        return null
    }
}

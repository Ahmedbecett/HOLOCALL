package com.holocall.app.presentation.navigation

import androidx.lifecycle.ViewModel
import com.holocall.network.data.local.SessionManager
import com.holocall.network.data.local.TokenManager
import com.holocall.network.data.local.UserCache
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharedFlow

/**
 * Session lifecycle for the nav host: transparent token-refresh expiry
 * events plus the explicit logout used by Profile/Settings.
 */
@HiltViewModel
class SessionViewModel @Inject constructor(
    private val sessionManager: SessionManager,
    private val tokenManager: TokenManager,
    private val userCache: UserCache,
) : ViewModel() {

    /** Fired when the refresh chain decides the session is truly dead. */
    val sessionExpired: SharedFlow<Unit> = sessionManager.sessionExpired

    /** Explicit user logout: wipes tokens + cached profile. */
    suspend fun logout() {
        tokenManager.clearTokens()
        userCache.clear()
    }
}

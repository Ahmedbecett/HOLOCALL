package com.holocall.network.data.local

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * App-wide session events emitted by the token-refresh flow.
 *
 * When the access token (15-minute JWT) AND the refresh token are both
 * dead, TokenAuthenticator clears the session and fires [sessionExpired].
 * The nav host collects it: the app signs out and lands on the Welcome
 * screen with a friendly notice — never a dead-end HTTP error screen.
 */
@Singleton
class SessionManager @Inject constructor() {

    private val _sessionExpired = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val sessionExpired: SharedFlow<Unit> = _sessionExpired.asSharedFlow()

    fun expireSession() {
        _sessionExpired.tryEmit(Unit)
    }
}

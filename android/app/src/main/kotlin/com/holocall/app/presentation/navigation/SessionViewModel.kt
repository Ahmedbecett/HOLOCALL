package com.holocall.app.presentation.navigation

import androidx.lifecycle.ViewModel
import com.holocall.network.data.local.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/**
 * Exposes SessionManager's expiry flow to the nav host: when the token
 * refresh chain decides the session is truly dead, the app signs out to
 * Welcome with a notice instead of sitting on a dead-end error screen.
 */
@HiltViewModel
class SessionViewModel @Inject constructor(
    sessionManager: SessionManager,
) : ViewModel() {
    val sessionExpired = sessionManager.sessionExpired
}

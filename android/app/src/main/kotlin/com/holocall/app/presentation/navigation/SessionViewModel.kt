package com.holocall.app.presentation.navigation

import androidx.lifecycle.ViewModel
import com.holocall.network.data.local.SessionManager

/**
 * Exposes SessionManager's expiry flow to the nav host: when the refresh
 * token is dead too, the app signs out to Welcome with a notice instead
 * of sitting on a dead-end HTTP error screen.
 */
class SessionViewModel(sessionManager: SessionManager) : ViewModel() {
    val sessionExpired = sessionManager.sessionExpired
}

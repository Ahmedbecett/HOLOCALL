package com.holocall.app.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One-shot destination delivered by FCM taps to the Compose navigation host. */
data class NotificationNavigationTarget(
    val conversationId: String,
    val peerId: String,
    val peerName: String,
    val notificationId: String,
)

/**
 * Bridges Android activity intents and the Compose NavHost without coupling the
 * Firebase service to navigation internals. StateFlow retains a cold-start tap
 * until the NavHost has passed the authentication routes.
 */
object NotificationNavigation {
    private val mutableTarget = MutableStateFlow<NotificationNavigationTarget?>(null)
    val target: StateFlow<NotificationNavigationTarget?> = mutableTarget.asStateFlow()

    fun dispatch(target: NotificationNavigationTarget) {
        if (target.conversationId.isNotBlank()) mutableTarget.value = target
    }

    fun consume(target: NotificationNavigationTarget) {
        if (mutableTarget.value == target) mutableTarget.value = null
    }
}

package com.holocall.design.components

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Cross-screen channel for outgoing-call failures.
 *
 * Root cause it fixes: `HomeViewModel.startCall()` emitted errors on a private
 * SharedFlow nobody collected, so on a rejected call (not friends yet, peer
 * already in a call, no network, expired session) the phone call/video buttons
 * looked simply dead — no call screen, no message, nothing. Every screen that
 * starts a call now reports through this bus and the navigation host shows the
 * reason in a snackbar.
 */
object CallStartBus {
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    fun fail(message: String) {
        _messages.tryEmit(message)
    }
}

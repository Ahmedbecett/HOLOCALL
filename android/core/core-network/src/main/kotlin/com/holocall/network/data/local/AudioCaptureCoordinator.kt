package com.holocall.network.data.local

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Process-local coordination for exclusive microphone ownership.
 *
 * WebRTC calls and chat voice notes live in separate Android modules, but both
 * use the same physical microphone. This transient signal prevents a second
 * MediaRecorder from competing with WebRTC; it is not a replacement for any
 * server-side call state.
 */
@Singleton
class AudioCaptureCoordinator @Inject constructor() {
    private val _callActive = MutableStateFlow(false)
    val callActive: StateFlow<Boolean> = _callActive.asStateFlow()
    private var voiceNoteOwner: Any? = null

    @Synchronized
    fun tryBeginVoiceNote(owner: Any): Boolean {
        if (_callActive.value || voiceNoteOwner != null) return false
        voiceNoteOwner = owner
        return true
    }

    @Synchronized
    fun endVoiceNote(owner: Any) {
        if (voiceNoteOwner === owner) voiceNoteOwner = null
    }

    fun beginCall() {
        _callActive.value = true
    }

    fun endCall() {
        _callActive.value = false
    }
}

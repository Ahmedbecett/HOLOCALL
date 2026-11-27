package com.holocall.settings.presentation

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor() : ViewModel() {

    private val _settingsState = MutableStateFlow(SettingsState())
    val settingsState: StateFlow<SettingsState> = _settingsState.asStateFlow()

    fun toggleAutoStartHologram(enabled: Boolean) {
        _settingsState.value = _settingsState.value.copy(autoStartHologram = enabled)
    }

    fun toggleHighQuality(enabled: Boolean) {
        _settingsState.value = _settingsState.value.copy(highQualityMode = enabled)
    }

    fun toggleCallNotifications(enabled: Boolean) {
        _settingsState.value = _settingsState.value.copy(callNotifications = enabled)
    }

    fun toggleMessageNotifications(enabled: Boolean) {
        _settingsState.value = _settingsState.value.copy(messageNotifications = enabled)
    }

    fun setLanguage(language: String) {
        _settingsState.value = _settingsState.value.copy(language = language)
    }
}

data class SettingsState(
    val autoStartHologram: Boolean = true,
    val highQualityMode: Boolean = true,
    val callNotifications: Boolean = true,
    val messageNotifications: Boolean = true,
    val language: String = "English",
)

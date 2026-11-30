package com.holocall.settings.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.network.data.local.CallPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val callPreferences: CallPreferences,
) : ViewModel() {

    private val _settingsState = MutableStateFlow(SettingsState())
    val settingsState: StateFlow<SettingsState> = _settingsState.asStateFlow()

    /**
     * Holographic Presence device-mirror CONSENT — persisted in DataStore
     * (default OFF). Read at call time by CallActivity before sending any
     * device info over signaling.
     */
    val shareDeviceInfo: StateFlow<Boolean> = callPreferences.shareDeviceInfo
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        viewModelScope.launch {
            callPreferences.shareDeviceInfo.collect { enabled ->
                _settingsState.value = _settingsState.value.copy(shareDeviceInfoEnabled = enabled)
            }
        }
    }

    fun toggleShareDeviceInfo(enabled: Boolean) {
        viewModelScope.launch { callPreferences.setShareDeviceInfo(enabled) }
    }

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
    val shareDeviceInfoEnabled: Boolean = false,
    val language: String = "English",
)

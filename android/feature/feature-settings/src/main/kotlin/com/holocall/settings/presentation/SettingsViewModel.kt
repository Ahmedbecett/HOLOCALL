package com.holocall.settings.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.network.data.local.CallPreferences
import com.holocall.network.data.remote.HolocallApiClient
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
    private val apiClient: HolocallApiClient,
) : ViewModel() {

    private val _settingsState = MutableStateFlow(SettingsState())
    val settingsState: StateFlow<SettingsState> = _settingsState.asStateFlow()

    private val _accountDeletionState = MutableStateFlow(AccountDeletionState())
    val accountDeletionState: StateFlow<AccountDeletionState> = _accountDeletionState.asStateFlow()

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

    fun deleteAccount() {
        if (_accountDeletionState.value.isDeleting || _accountDeletionState.value.isComplete) return
        _accountDeletionState.value = AccountDeletionState(isDeleting = true)
        viewModelScope.launch {
            try {
                val response = apiClient.deleteAccount()
                if (response.isSuccessful) {
                    _accountDeletionState.value = AccountDeletionState(isComplete = true)
                } else {
                    _accountDeletionState.value = AccountDeletionState(
                        error = "Account deletion failed (HTTP ${response.code()}). Please try again.",
                    )
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _accountDeletionState.value = AccountDeletionState(
                    error = error.message?.takeIf { it.isNotBlank() }
                        ?: "Could not delete your account. Check your connection and try again.",
                )
            }
        }
    }

    fun resetAccountDeletionError() {
        if (!_accountDeletionState.value.isDeleting && !_accountDeletionState.value.isComplete) {
            _accountDeletionState.value = AccountDeletionState()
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

data class AccountDeletionState(
    val isDeleting: Boolean = false,
    val isComplete: Boolean = false,
    val error: String? = null,
)

data class SettingsState(
    val autoStartHologram: Boolean = true,
    val highQualityMode: Boolean = true,
    val callNotifications: Boolean = true,
    val messageNotifications: Boolean = true,
    val shareDeviceInfoEnabled: Boolean = false,
    val language: String = "English",
)

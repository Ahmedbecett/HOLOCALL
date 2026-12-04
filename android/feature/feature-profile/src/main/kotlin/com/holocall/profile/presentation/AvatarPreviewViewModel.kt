package com.holocall.profile.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AvatarPreviewViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
) : ViewModel() {
    private val _state = MutableStateFlow<AvatarPreviewState>(AvatarPreviewState.Loading)
    val state: StateFlow<AvatarPreviewState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = AvatarPreviewState.Loading
        viewModelScope.launch {
            val meResponse = when (val result = safeApiCall { apiClient.getMe() }) {
                is Result.Success -> result.data.takeIf { it.isSuccessful }?.body()
                is Result.Error -> null
                is Result.Loading -> null
            }
            if (meResponse == null) {
                _state.value = AvatarPreviewState.Error("Couldn't load your account. Check your connection and retry.")
                return@launch
            }

            when (val result = safeApiCall { apiClient.getPeerAvatar(meResponse.id) }) {
                is Result.Success -> {
                    val response = result.data
                    val body = response.takeIf { it.isSuccessful }?.body()
                    if (body == null) {
                        _state.value = AvatarPreviewState.Error("Couldn't load your 3D avatar (${response.code()}).")
                        return@launch
                    }
                    val avatar = body.avatar
                    when {
                        avatar == null -> _state.value = AvatarPreviewState.Empty
                        avatar.processingStatus != "COMPLETED" ->
                            _state.value = AvatarPreviewState.Processing(avatar.processingStatus)
                        else -> _state.value = AvatarPreviewState.Ready(
                            displayName = body.user.displayName ?: body.user.username,
                            previewUrl = avatar.previewUrl,
                        )
                    }
                }
                is Result.Error -> _state.value = AvatarPreviewState.Error("Couldn't connect to load your 3D avatar.")
                is Result.Loading -> Unit
            }
        }
    }
}

sealed class AvatarPreviewState {
    data object Loading : AvatarPreviewState()
    data object Empty : AvatarPreviewState()
    data class Processing(val status: String) : AvatarPreviewState()
    data class Ready(
        val displayName: String,
        val previewUrl: String?,
    ) : AvatarPreviewState()
    data class Error(val message: String) : AvatarPreviewState()
}

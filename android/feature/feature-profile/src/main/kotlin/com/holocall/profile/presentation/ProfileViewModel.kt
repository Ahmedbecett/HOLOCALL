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
class ProfileViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
) : ViewModel() {

    private val _profileState = MutableStateFlow<ProfileState>(ProfileState.Loading)
    val profileState: StateFlow<ProfileState> = _profileState.asStateFlow()

    init {
        loadProfile()
    }

    fun loadProfile() {
        viewModelScope.launch {
            _profileState.value = ProfileState.Loading

            when (val result = safeApiCall { apiClient.getMe() }) {
                is Result.Success -> {
                    val user = result.data.body()
                    if (user != null) {
                        _profileState.value = ProfileState.Success(
                            ProfileData(
                                userId = user.id,
                                username = user.username,
                                displayName = user.displayName,
                                bio = user.profile?.bio,
                                avatarStatus = user.avatar?.processingStatus ?: "Not Created",
                                friendCount = 0, // TODO
                            )
                        )
                    } else {
                        _profileState.value = ProfileState.Error("Failed to load profile")
                    }
                }
                is Result.Error -> {
                    _profileState.value = ProfileState.Error(result.message ?: "Failed to load profile")
                }
                is Result.Loading -> {}
            }
        }
    }
}

data class ProfileData(
    val userId: String,
    val username: String,
    val displayName: String?,
    val bio: String?,
    val avatarStatus: String,
    val friendCount: Int,
)

sealed class ProfileState {
    data object Loading : ProfileState()
    data class Success(val data: ProfileData) : ProfileState()
    data class Error(val message: String) : ProfileState()
}

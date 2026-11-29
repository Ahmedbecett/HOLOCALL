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
    private val userCache: com.holocall.network.data.local.UserCache,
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
                    val resp = result.data
                    val user = if (resp.isSuccessful) resp.body() else null
                    if (user != null) {
                        try {
                            userCache.saveUser(com.google.gson.Gson().toJson(user))
                        } catch (_: Throwable) {
                        }
                        _profileState.value = ProfileState.Success(
                            ProfileData(
                                userId = user.id,
                                username = user.username,
                                displayName = user.displayName,
                                bio = user.profile?.bio,
                                avatarStatus = user.avatar?.processingStatus ?: "Not Created",
                                friendCount = 0, // TODO
                                fromCache = false,
                            )
                        )
                    } else {
                        // Surface the REAL HTTP status — never mask it.
                        loadFromCacheOrError("Server error HTTP ${resp.code()}")
                    }
                }
                is Result.Error -> {
                    loadFromCacheOrError(result.message)
                }
                is Result.Loading -> {}
            }
        }
    }

    /**
     * Free-hosting cold start / flaky network: show the cached profile at
     * once (flagged) instead of a dead-end error screen.
     */
    private suspend fun loadFromCacheOrError(networkMessage: String? = null) {
        val cachedJson = try {
            userCache.readUser()
        } catch (_: Throwable) {
            null
        }
        val cached = cachedJson?.let {
            try {
                com.google.gson.Gson().fromJson(it, com.holocall.network.data.model.UserResponse::class.java)
            } catch (_: Throwable) {
                null
            }
        }
        if (cached != null) {
            _profileState.value = ProfileState.Success(
                ProfileData(
                    userId = cached.id,
                    username = cached.username,
                    displayName = cached.displayName,
                    bio = cached.profile?.bio,
                    avatarStatus = cached.avatar?.processingStatus ?: "Not Created",
                    friendCount = 0,
                    fromCache = true,
                )
            )
        } else {
            val hint = "Server may be waking up (free hosting) — tap Retry"
            _profileState.value = ProfileState.Error(networkMessage?.takeIf { it.isNotBlank() } ?: hint)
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
    /** True when shown from the local cache because the network failed. */
    val fromCache: Boolean = false,
)

sealed class ProfileState {
    data object Loading : ProfileState()
    data class Success(val data: ProfileData) : ProfileState()
    data class Error(val message: String) : ProfileState()
}

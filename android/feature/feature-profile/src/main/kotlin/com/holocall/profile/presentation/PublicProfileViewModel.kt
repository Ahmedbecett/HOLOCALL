package com.holocall.profile.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import com.holocall.network.data.model.CreateReportRequest
import com.holocall.network.data.model.PublicUserResponse
import com.holocall.network.data.model.SendFriendRequestRequest
import com.holocall.network.data.remote.HolocallApiClient
import com.holocall.network.data.local.TokenManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PublicProfileViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
    private val tokenManager: TokenManager,
) : ViewModel() {
    private val _state = MutableStateFlow<PublicProfileState>(PublicProfileState.Loading)
    val state: StateFlow<PublicProfileState> = _state.asStateFlow()

    private val _authHeader = MutableStateFlow("")
    val authHeader: StateFlow<String> = _authHeader.asStateFlow()

    private var requestedUserId: String? = null

    init {
        viewModelScope.launch {
            _authHeader.value = "Bearer " + (tokenManager.getAccessToken() ?: "")
        }
    }

    fun load(userId: String) {
        if (userId.isBlank() || requestedUserId == userId && _state.value is PublicProfileState.Success) return
        requestedUserId = userId
        _state.value = PublicProfileState.Loading
        viewModelScope.launch {
            when (val result = safeApiCall { apiClient.getUserById(userId) }) {
                is Result.Success -> {
                    val response = result.data
                    val profile = response.body()
                    if (response.isSuccessful && profile != null) {
                        _state.value = PublicProfileState.Success(profile.toPublicProfileData())
                    } else {
                        _state.value = PublicProfileState.Error(
                            when (response.code()) {
                                403 -> "This profile is private."
                                404 -> "This profile is no longer available."
                                else -> "Couldn't load this profile (HTTP ${response.code()})."
                            },
                        )
                    }
                }
                is Result.Error -> _state.value = PublicProfileState.Error(result.message ?: "Network error")
                is Result.Loading -> Unit
            }
        }
    }

    private fun PublicUserResponse.toPublicProfileData() = PublicProfileData(
        userId = id,
        username = username,
        displayName = displayName,
        bio = profile?.bio,
        profileImageKey = profile?.profileImageKey,
        avatarStatus = avatar?.processingStatus,
        isFriend = isFriend,
        isOnline = isOnline,
    )

    fun sendFriendRequest() = performAction("Friend request sent.", "Couldn't send friend request.") {
        apiClient.sendFriendRequest(SendFriendRequestRequest(userId = it))
    }

    fun blockUser() = performAction("User blocked.", "Couldn't block this user.") {
        apiClient.blockContact(it)
    }

    fun reportUser() = performAction("Report sent. Thank you.", "Couldn't send this report.") {
        apiClient.createReport(CreateReportRequest(it, "HARASSMENT", "Reported from public profile"))
    }

    private fun performAction(
        successMessage: String,
        failureMessage: String,
        request: suspend (String) -> retrofit2.Response<*>,
    ) {
        val profile = (_state.value as? PublicProfileState.Success)?.profile ?: return
        viewModelScope.launch {
            _state.value = PublicProfileState.Success(profile, busy = true)
            val result = safeApiCall { request(profile.userId) }
            val response = (result as? Result.Success)?.data
            val successful = response?.isSuccessful == true
            val updated = when {
                !successful -> profile
                successMessage.startsWith("Friend request") -> profile.copy(friendRequestSent = true)
                successMessage == "User blocked." -> profile.copy(blocked = true)
                else -> profile
            }
            _state.value = PublicProfileState.Success(
                profile = updated,
                busy = false,
                actionMessage = if (successful) successMessage else failureMessage,
            )
        }
    }

    fun dismissActionMessage() {
        val current = _state.value as? PublicProfileState.Success ?: return
        _state.value = current.copy(actionMessage = null)
    }
}

data class PublicProfileData(
    val userId: String,
    val username: String,
    val displayName: String?,
    val bio: String?,
    val profileImageKey: String?,
    val avatarStatus: String?,
    val isFriend: Boolean,
    val isOnline: Boolean,
    val friendRequestSent: Boolean = false,
    val blocked: Boolean = false,
)

sealed class PublicProfileState {
    data object Loading : PublicProfileState()
    data class Success(
        val profile: PublicProfileData,
        val busy: Boolean = false,
        val actionMessage: String? = null,
    ) : PublicProfileState()
    data class Error(val message: String) : PublicProfileState()
}

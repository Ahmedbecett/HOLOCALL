package com.holocall.home.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import com.holocall.home.data.ContactItem
import com.holocall.network.data.model.CallResponse
import com.holocall.network.data.model.CreateCallRequest
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
) : ViewModel() {

    private val _homeState = MutableStateFlow<HomeState>(HomeState.Loading)
    val homeState: StateFlow<HomeState> = _homeState.asStateFlow()

    init {
        loadHomeData()
    }

    fun loadHomeData() {
        viewModelScope.launch {
            _homeState.value = HomeState.Loading

            when (val result = safeApiCall { apiClient.getMe() }) {
                is Result.Success -> {
                    val user = result.data.body()
                    if (user != null) {
                        _homeState.value = HomeState.Success(
                            HomeData(
                                userId = user.id,
                                username = user.username,
                                displayName = user.displayName,
                                recentContacts = emptyList(), // TODO: Load from contacts
                            )
                        )
                    } else {
                        _homeState.value = HomeState.Error("Failed to load user data")
                    }
                }
                is Result.Error -> {
                    _homeState.value = HomeState.Error(result.message ?: "Failed to load home data")
                }
                is Result.Loading -> {}
            }
        }
    }

    /**
     * Starts a HOLOGRAM call: POST /calls creates the call row + notifies the
     * receiver over FCM, then onCallReady hands the CallResponse (callId etc.)
     * to the UI which launches CallActivity as the calling side.
     */
    fun startCall(contactId: String, callType: String = "HOLOGRAM", onCallReady: (CallResponse) -> Unit) {
        viewModelScope.launch {
            when (val result = safeApiCall {
                apiClient.createCall(CreateCallRequest(receiverId = contactId, callType = callType))
            }) {
                is Result.Success -> {
                    val call = result.data.body()
                    if (call != null) {
                        onCallReady(call)
                    } else {
                        Timber.w("createCall returned empty body")
                    }
                }
                is Result.Error -> {
                    Timber.w("createCall failed: ${result.message}")
                }
                is Result.Loading -> {}
            }
        }
    }
}

data class HomeData(
    val userId: String,
    val username: String,
    val displayName: String?,
    val recentContacts: List<ContactItem>,
)

sealed class HomeState {
    data object Loading : HomeState()
    data class Success(val data: HomeData) : HomeState()
    data class Error(val message: String) : HomeState()
}

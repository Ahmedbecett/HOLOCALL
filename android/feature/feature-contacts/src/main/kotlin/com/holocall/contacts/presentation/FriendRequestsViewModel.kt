package com.holocall.contacts.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import com.holocall.network.data.model.FriendRequestResponse
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class FriendRequestRow(
    val id: String,
    val requesterId: String,
    val name: String,
    val username: String,
    val profileImageKey: String?,
)

data class SentRequestRow(
    val id: String,
    val name: String,
    val username: String,
    val profileImageKey: String?,
)

data class FriendRequestsState(
    val loading: Boolean = true,
    val requests: List<FriendRequestRow> = emptyList(),
    /** Outgoing requests — "Request Sent" section. */
    val sentRequests: List<SentRequestRow> = emptyList(),
    val error: String? = null,
    /** requestId -> in-flight accept/reject */
    val busyIds: Set<String> = emptySet(),
    val handledMessage: String? = null,
)

/**
 * Incoming friend requests: list + Accept / Reject (this screen was missing,
 * so sent requests could never be accepted).
 */
@HiltViewModel
class FriendRequestsViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
    tokenManager: com.holocall.network.data.local.TokenManager,
) : ViewModel() {

    private val _state = MutableStateFlow(FriendRequestsState())
    val state: StateFlow<FriendRequestsState> = _state.asStateFlow()

    /** Bearer header for loading profile photos from /media (JWT-guarded). */
    private val _authHeader = MutableStateFlow("")
    val authHeader: StateFlow<String> = _authHeader.asStateFlow()

    init {
        viewModelScope.launch {
            _authHeader.value = "Bearer " + (tokenManager.getAccessToken() ?: "")
        }
        load()
    }

    fun clearMessage() {
        _state.value = _state.value.copy(handledMessage = null)
    }


    fun load() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            when (val result = safeApiCall { apiClient.getPendingRequests() }) {
                is Result.Success -> {
                    val body = result.data.body() ?: emptyList()
                    val incoming = body
                        .filter { it.status.equals("PENDING", ignoreCase = true) }
                        .map {
                            FriendRequestRow(
                                id = it.id,
                                requesterId = it.requester.id,
                                name = it.requester.displayName ?: it.requester.username,
                                username = it.requester.username,
                                profileImageKey = it.requester.profile?.profileImageKey,
                            )
                        }
                    // Outgoing (Request Sent) — best-effort; never blocks the incoming list.
                    val sent = when (val sentRes = safeApiCall { apiClient.getSentRequests() }) {
                        is Result.Success -> sentRes.data.body().orEmpty().map {
                            SentRequestRow(
                                id = it.id,
                                name = it.receiver.displayName ?: it.receiver.username,
                                username = it.receiver.username,
                                profileImageKey = it.receiver.profile?.profileImageKey,
                            )
                        }
                        else -> emptyList()
                    }
                    _state.value = _state.value.copy(
                        loading = false,
                        sentRequests = sent,
                        // Only PENDING rows are actionable; accepted ones leave the list.
                        requests = body
                            .filter { it.status.equals("PENDING", ignoreCase = true) }
                            .map {
                                FriendRequestRow(
                                    id = it.id,
                                    requesterId = it.requester.id,
                                    name = it.requester.displayName ?: it.requester.username,
                                    username = it.requester.username,
                                    profileImageKey = it.requester.profile?.profileImageKey,
                                )
                            },
                    )
                }
                is Result.Error -> {
                    _state.value = _state.value.copy(
                        loading = false,
                        error = result.message ?: "Network error",
                    )
                }
                else -> {}
            }
        }
    }

    fun accept(request: FriendRequestRow) = respond(request, accept = true)
    fun reject(request: FriendRequestRow) = respond(request, accept = false)

    private fun respond(request: FriendRequestRow, accept: Boolean) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busyIds = _state.value.busyIds + request.id)
            when (val result = safeApiCall {
                if (accept) apiClient.acceptFriendRequest(request.id)
                else apiClient.rejectFriendRequest(request.id)
            }) {
                is Result.Success -> {
                    if (result.data.isSuccessful) {
                        _state.value = _state.value.copy(
                            busyIds = _state.value.busyIds - request.id,
                            requests = _state.value.requests.filterNot { it.id == request.id },
                            handledMessage = if (accept) "${request.name} is now your friend ✓" else "Request rejected",
                        )
                    } else {
                        _state.value = _state.value.copy(
                            busyIds = _state.value.busyIds - request.id,
                            error = "Failed (HTTP ${result.data.code()})",
                        )
                    }
                }
                is Result.Error -> {
                    _state.value = _state.value.copy(
                        busyIds = _state.value.busyIds - request.id,
                        error = result.message ?: "Failed",
                    )
                }
                else -> {}
            }
        }
    }
}

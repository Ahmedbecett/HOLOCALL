package com.holocall.contacts.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import com.holocall.network.data.model.UserSearchResult
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AddFriendState(
    val query: String = "",
    val searching: Boolean = false,
    val results: List<UserSearchResult> = emptyList(),
    val searched: Boolean = false,
    val error: String? = null,
    /** userId -> in-flight add request */
    val addingIds: Set<String> = emptySet(),
    /** userId -> success marker for the snackbar/check icon */
    val addedIds: Set<String> = emptySet(),
)

/**
 * Search EVERY user of the app by name or @username and send friend
 * requests (this is what was missing — the old search only filtered the
 * already-friends list, so "no accounts" always appeared).
 */
@HiltViewModel
class AddFriendViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
    tokenManager: com.holocall.network.data.local.TokenManager,
) : ViewModel() {

    private val _state = MutableStateFlow(AddFriendState())
    val state: StateFlow<AddFriendState> = _state.asStateFlow()

    /** Bearer header for loading profile photos from /media (JWT-guarded). */
    private val _authHeader = MutableStateFlow("")
    val authHeader: StateFlow<String> = _authHeader.asStateFlow()

    init {
        viewModelScope.launch {
            _authHeader.value = "Bearer " + (tokenManager.getAccessToken() ?: "")
        }
    }

    private var searchJob: Job? = null

    fun onQueryChanged(query: String) {
        _state.value = _state.value.copy(query = query)
        searchJob?.cancel()
        if (query.trim().length < 2) {
            _state.value = _state.value.copy(results = emptyList(), searched = false, error = null)
            return
        }
        searchJob = viewModelScope.launch {
            delay(400) // debounce
            search(query.trim())
        }
    }

    private suspend fun search(q: String) {
        _state.value = _state.value.copy(searching = true, error = null)
        when (val result = safeApiCall { apiClient.searchUsers(q) }) {
            is Result.Success -> {
                val body = result.data.body()
                _state.value = _state.value.copy(
                    searching = false,
                    searched = true,
                    results = body ?: emptyList(),
                )
            }
            is Result.Error -> {
                _state.value = _state.value.copy(
                    searching = false,
                    searched = true,
                    results = emptyList(),
                    error = result.message ?: "Search failed",
                )
            }
            else -> {}
        }
    }

    fun sendFriendRequest(userId: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(addingIds = _state.value.addingIds + userId)
            when (val result = safeApiCall {
                apiClient.sendFriendRequest(com.holocall.network.data.model.SendFriendRequestRequest(userId))
            }) {
                is Result.Success -> {
                    if (result.data.isSuccessful) {
                        // Optimistic status flip → button becomes "Pending"
                        _state.value = _state.value.copy(
                            addingIds = _state.value.addingIds - userId,
                            results = _state.value.results.map {
                                if (it.id == userId) it.copy(friendshipStatus = "PENDING_SENT") else it
                            },
                            addedIds = _state.value.addedIds + userId,
                        )
                    } else {
                        _state.value = _state.value.copy(
                            addingIds = _state.value.addingIds - userId,
                            error = "Could not send request (HTTP ${result.data.code()})",
                        )
                    }
                }
                is Result.Error -> {
                    _state.value = _state.value.copy(
                        addingIds = _state.value.addingIds - userId,
                        error = result.message ?: "Could not send request",
                    )
                }
                else -> {}
            }
        }
    }
}

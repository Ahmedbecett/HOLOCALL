package com.holocall.calls.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.calls.data.CallHistoryItem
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
class CallsViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
) : ViewModel() {

    private val _callsState = MutableStateFlow<CallsState>(CallsState.Loading)
    val callsState: StateFlow<CallsState> = _callsState.asStateFlow()

    init {
        loadCalls()
    }

    fun loadCalls() {
        viewModelScope.launch {
            _callsState.value = CallsState.Loading

            when (val result = safeApiCall { apiClient.getCallHistory() }) {
                is Result.Success -> {
                    val data = result.data.body()
                    if (data != null) {
                        val calls = data.items.map { call ->
                            val isOutgoing = call.caller.username == "me" // TODO: compare with current user
                            CallHistoryItem(
                                id = call.id,
                                contactId = if (isOutgoing) call.receiver.id else call.caller.id,
                                contactName = (if (isOutgoing) call.receiver.displayName else call.caller.displayName)
                                    ?: (if (isOutgoing) call.receiver.username else call.caller.username),
                                callType = call.callType,
                                direction = when (call.status) {
                                    "MISSED" -> "missed"
                                    "ENDED" -> if (isOutgoing) "outgoing" else "incoming"
                                    else -> "incoming"
                                },
                                status = call.status,
                                timestamp = call.createdAt,
                                duration = call.endedAt?.let { "00:00" }, // TODO: calculate duration
                            )
                        }
                        _callsState.value = CallsState.Success(calls)
                    } else {
                        _callsState.value = CallsState.Success(emptyList())
                    }
                }
                is Result.Error -> {
                    _callsState.value = CallsState.Error(result.message ?: "Failed to load calls")
                }
                is Result.Loading -> {}
            }
        }
    }
}

sealed class CallsState {
    data object Loading : CallsState()
    data class Success(val calls: List<CallHistoryItem>) : CallsState()
    data class Error(val message: String) : CallsState()
}

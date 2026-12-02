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
                        val calls = data.items.orEmpty().filterNotNull().map { call ->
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
    // ========================= STAGE E: HOLO ROOMS =========================

    private val _roomsState = MutableStateFlow<RoomsState>(RoomsState.Loading)
    val roomsState: StateFlow<RoomsState> = _roomsState.asStateFlow()

    sealed class RoomsState {
        data object Loading : RoomsState()
        data class Success(val rooms: List<com.holocall.network.data.model.RoomResponse>) : RoomsState()
        data class Error(val message: String) : RoomsState()
    }

    init { loadRooms() } // second init block runs after the first — both run

    fun loadRooms() {
        viewModelScope.launch {
            _roomsState.value = RoomsState.Loading
            when (val r = safeApiCall { apiClient.getRooms() }) {
                is Result.Success -> _roomsState.value = RoomsState.Success(r.data.body().orEmpty())
                is Result.Error -> _roomsState.value = RoomsState.Error(r.message ?: "Failed to load rooms")
                is Result.Loading -> {}
            }
        }
    }

    fun createRoom(name: String, topic: String?) {
        viewModelScope.launch {
            safeApiCall { apiClient.createRoom(com.holocall.network.data.model.CreateRoomRequest(name, topic)) }
            loadRooms()
        }
    }

    /** Join a room (server marks participant; voice rides the signaling socket). */
    fun joinRoom(roomId: String, onJoined: (String, String) -> Unit) {
        viewModelScope.launch {
            when (val r = safeApiCall { apiClient.joinRoom(roomId) }) {
                is Result.Success -> {
                    val b = r.data.body()
                    val roomName = b?.room?.name ?: ""
                    val role = b?.role ?: "listener"
                    onJoined(roomId, "$roomName|$role")
                    loadRooms()
                }
                else -> loadRooms()
            }
        }
    }

    fun endRoom(roomId: String) {
        viewModelScope.launch {
            safeApiCall { apiClient.endRoom(roomId) }
            loadRooms()
        }
    }
}

sealed class CallsState {
    data object Loading : CallsState()
    data class Success(val calls: List<CallHistoryItem>) : CallsState()
    data class Error(val message: String) : CallsState()

}

package com.holocall.calls.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.calls.data.CallHistoryItem
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import com.holocall.common.util.toCallDurationString
import com.holocall.common.util.toIsoDate
import com.holocall.network.data.local.UserCache
import com.holocall.network.data.model.UserResponse
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CallsViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
    private val userCache: UserCache,
) : ViewModel() {

    private val _callsState = MutableStateFlow<CallsState>(CallsState.Loading)
    val callsState: StateFlow<CallsState> = _callsState.asStateFlow()

    private val _currentUserId = MutableStateFlow<String?>(null)
    val currentUserId: StateFlow<String?> = _currentUserId.asStateFlow()

    init {
        loadCalls()
    }

    fun loadCalls() {
        viewModelScope.launch {
            _callsState.value = CallsState.Loading

            val (userResult, historyResult, cachedUserId) = coroutineScope {
                val cached = async { readCachedUserId() }
                val user = async { safeApiCall { apiClient.getMe() } }
                val history = async { safeApiCall { apiClient.getCallHistory() } }
                Triple(user.await(), history.await(), cached.await())
            }
            val currentUserId = (userResult as? Result.Success)
                ?.data
                ?.takeIf { it.isSuccessful }
                ?.body()
                ?.id
                ?: cachedUserId
            _currentUserId.value = currentUserId

            when (val result = historyResult) {
                is Result.Success -> {
                    val data = result.data.body()
                    if (result.data.isSuccessful && data != null) {
                        val calls = data.items.orEmpty().filterNotNull().map { call ->
                            val isOutgoing = currentUserId != null && call.caller.id == currentUserId
                            val isIncoming = currentUserId != null && call.receiver.id == currentUserId
                            val durationMillis = if (call.status == "ENDED") {
                                val startedAt = call.startedAt?.toIsoDate()?.time
                                val endedAt = call.endedAt?.toIsoDate()?.time
                                if (startedAt != null && endedAt != null && endedAt >= startedAt) {
                                    endedAt - startedAt
                                } else {
                                    null
                                }
                            } else {
                                null
                            }
                            val contact = when {
                                isOutgoing -> call.receiver
                                isIncoming -> call.caller
                                else -> null
                            }
                            CallHistoryItem(
                                id = call.id,
                                contactId = contact?.id.orEmpty(),
                                contactName = contact?.displayName ?: contact?.username ?: "Unknown contact",
                                callType = call.callType,
                                direction = when {
                                    currentUserId == null -> "unknown"
                                    call.status == "MISSED" -> "missed"
                                    isOutgoing -> "outgoing"
                                    isIncoming -> "incoming"
                                    else -> "unknown"
                                },
                                status = call.status,
                                timestamp = call.createdAt,
                                duration = durationMillis?.toCallDurationString(),
                            )
                        }
                        _callsState.value = CallsState.Success(calls)
                    } else {
                        _callsState.value = CallsState.Error("Could not load call history")
                    }
                }
                is Result.Error -> {
                    _callsState.value = CallsState.Error(result.message ?: "Failed to load calls")
                }
                is Result.Loading -> {}
            }
        }
    }
    private suspend fun readCachedUserId(): String? {
        return try {
            userCache.readUser()?.let { json ->
                com.google.gson.Gson().fromJson(json, UserResponse::class.java)?.id
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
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

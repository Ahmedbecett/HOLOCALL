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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
    private val userCache: com.holocall.network.data.local.UserCache,
) : ViewModel() {

    private val _homeState = MutableStateFlow<HomeState>(HomeState.Loading)
    val homeState: StateFlow<HomeState> = _homeState.asStateFlow()

    /** Call-start failures surface as a Toast — never a silent dead button. */
    private val _callError = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val callError: SharedFlow<String> = _callError.asSharedFlow()

    init {
        loadHomeData()
    }

    fun loadHomeData() {
        viewModelScope.launch {
            when (val result = safeApiCall { apiClient.getMe() }) {
                is Result.Success -> {
                    val resp = result.data
                    val user = if (resp.isSuccessful) resp.body() else null
                    if (user != null) {
                        try {
                            userCache.saveUser(com.google.gson.Gson().toJson(user))
                        } catch (_: Throwable) {
                        }
                        val chats = loadConversations(myUserId = user.id)
                        // HOLO MOMENTS: real 24h stories of me + accepted friends.
                        val moments = safeApiCall { apiClient.getMoments() }
                        val momentList = (moments as? Result.Success)?.data?.body() ?: emptyList()
                        _homeState.value = HomeState.Success(
                            HomeData(
                                userId = user.id,
                                username = user.username,
                                displayName = user.displayName,
                                recentContacts = emptyList(),
                                chats = chats,
                                moments = momentList,
                            ),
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

    /** Reply-to-moment: open (create if needed) the DIRECT conversation. */
    fun startConversationWith(userId: String, onReady: (String) -> Unit) {
        viewModelScope.launch {
            when (val r = safeApiCall {
                apiClient.createConversation(
                    com.holocall.network.data.model.CreateConversationRequest(otherUserId = userId),
                )
            }) {
                is Result.Success -> r.data.body()?.id?.let { onReady(it) }
                else -> {}
            }
        }
    }

    private suspend fun loadConversations(myUserId: String = ""): List<HomeChatRow> {
        return when (val result = safeApiCall { apiClient.getConversations() }) {
            is Result.Success -> {
                val body = result.data.body() ?: emptyList()
                body.map { c ->
                    val lm = c.lastMessage
                    HomeChatRow(
                        conversationId = c.id,
                        peerId = c.otherUser?.id ?: "",
                        peerName = c.otherUser?.displayName ?: c.otherUser?.username ?: "Unknown",
                        peerProfileImage = c.otherUser?.profile?.profileImageKey,
                        lastMessageType = lm?.messageType,
                        lastMessageContent = lm?.content,
                        lastMessageMine = lm?.senderId != null && lm.senderId == myUserId,
                        lastMessageTime = lm?.createdAt,
                        unreadCount = c.unreadCount,
                        isGroup = c.conversationType == "GROUP",
                    )
                }
            }
            else -> emptyList()
        }
    }

    /**
     * Free-hosting cold start / flaky network: show the cached user at once
     * (flagged) instead of a dead-end error screen.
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
            _homeState.value = HomeState.Success(
                HomeData(
                    userId = cached.id,
                    username = cached.username,
                    displayName = cached.displayName,
                    recentContacts = emptyList(),
                    chats = emptyList(),
                    fromCache = true,
                ),
            )
        } else {
            val hint = "Server may be waking up (free hosting) — tap Retry"
            _homeState.value = HomeState.Error(networkMessage?.takeIf { it.isNotBlank() } ?: hint)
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
                    _callError.tryEmit("Couldn't start call: ${result.message ?: "network error"}")
                }
                is Result.Loading -> {}
            }
        }
    }
}

data class HomeChatRow(
    val conversationId: String,
    val peerId: String,
    val peerName: String,
    val peerProfileImage: String?,
    /** TEXT | AUDIO | LOCATION | IMAGE | FILE | null */
    val lastMessageType: String?,
    /** Real preview text of the last message (TEXT content only). */
    val lastMessageContent: String?,
    /** True when the last message was sent by ME. */
    val lastMessageMine: Boolean = false,
    val lastMessageTime: String?,
    val unreadCount: Int = 0,
    val isGroup: Boolean = false,
)

data class HomeData(
    val userId: String,
    val username: String,
    val displayName: String?,
    val recentContacts: List<ContactItem>,
    /** Messenger-style recent chats (real conversations). */
    val chats: List<HomeChatRow> = emptyList(),
    /** HOLO MOMENTS: active stories (me + accepted friends). */
    val moments: List<com.holocall.network.data.model.MomentResponse> = emptyList(),
    /** True when shown from the local cache because the network failed. */
    val fromCache: Boolean = false,
)

sealed class HomeState {
    data object Loading : HomeState()
    data class Success(val data: HomeData) : HomeState()
    data class Error(val message: String) : HomeState()
}

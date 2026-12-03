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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import retrofit2.Response
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
    private val userCache: com.holocall.network.data.local.UserCache,
    private val tokenManager: com.holocall.network.data.local.TokenManager,
) : ViewModel() {

    private val _homeState = MutableStateFlow<HomeState>(HomeState.Loading)
    val homeState: StateFlow<HomeState> = _homeState.asStateFlow()

    private val _authHeader = MutableStateFlow("")
    val authHeader: StateFlow<String> = _authHeader.asStateFlow()

    /** Call-start failures surface as a Toast — never a silent dead button. */
    private val _callError = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val callError: SharedFlow<String> = _callError.asSharedFlow()

    init {
        viewModelScope.launch {
            _authHeader.value = "Bearer " + (tokenManager.getAccessToken() ?: "")
        }
        loadHomeData()
    }

    /**
     * Show the cached account immediately, then fetch the account and chat list
     * concurrently. Moments have their own screen/ViewModel and load only when
     * opened, so they cannot delay chat startup or add work to every home visit.
     */
    fun loadHomeData() {
        viewModelScope.launch {
            val cachedUser = readCachedUser()
            if (cachedUser != null && (_homeState.value is HomeState.Loading || _homeState.value is HomeState.Error)) {
                _homeState.value = HomeState.Success(cachedHome(cachedUser))
            }

            val (meResult, conversationsResult) = coroutineScope {
                val me = async { safeApiCall { apiClient.getMe() } }
                val conversations = async { safeApiCall { apiClient.getConversations() } }
                me.await() to conversations.await()
            }

            val response = when (meResult) {
                is Result.Success -> meResult.data
                else -> null
            }
            val conversationsResponse = when (conversationsResult) {
                is Result.Success -> conversationsResult.data
                else -> null
            }
            val user = response?.takeIf { it.isSuccessful }?.body()
            if (user != null) {
                runCatching { userCache.saveUser(com.google.gson.Gson().toJson(user)) }
                _homeState.value = HomeState.Success(
                    HomeData(
                        userId = user.id,
                        username = user.username,
                        displayName = user.displayName,
                        recentContacts = emptyList(),
                        chats = mapConversations(conversationsResponse, user.id),
                        fromCache = false,
                    ),
                )
                loadRecentContacts(user.id)
                return@launch
            }

            val fallbackUser = cachedUser ?: readCachedUser()
            if (fallbackUser != null) {
                _homeState.value = HomeState.Success(
                    cachedHome(
                        fallbackUser,
                        mapConversations(conversationsResponse, fallbackUser.id),
                    ),
                )
                loadRecentContacts(fallbackUser.id)
            } else {
                val failure = when {
                    response != null -> "Server error HTTP ${response.code()}"
                    meResult is Result.Error -> meResult.message
                    else -> null
                }
                _homeState.value = HomeState.Error(
                    failure?.takeIf { it.isNotBlank() } ?: "Server may be waking up — tap Retry",
                )
            }
        }
    }

    /** Load a small first page after chat content is visible; presence never blocks home startup. */
    private fun loadRecentContacts(userId: String) {
        viewModelScope.launch {
            when (val result = safeApiCall { apiClient.getContacts(page = 1, limit = 12) }) {
                is Result.Success -> {
                    val response = result.data
                    if (!response.isSuccessful) return@launch
                    val contacts = response.body()?.items.orEmpty().filterNotNull().map { contact ->
                        ContactItem(
                            id = contact.id,
                            username = contact.username,
                            displayName = contact.displayName,
                            profileImageKey = contact.profile?.profileImageKey,
                            avatarPreviewKey = contact.avatar?.previewStorageKey,
                            isOnline = contact.isOnline,
                            lastSeenAt = null,
                        )
                    }.sortedByDescending { it.isOnline }
                    val current = _homeState.value as? HomeState.Success ?: return@launch
                    if (current.data.userId == userId) {
                        _homeState.value = current.copy(data = current.data.copy(recentContacts = contacts))
                    }
                }
                is Result.Error, is Result.Loading -> Unit
            }
        }
    }

    private suspend fun readCachedUser(): com.holocall.network.data.model.UserResponse? = runCatching {
        userCache.readUser()?.let {
            com.google.gson.Gson().fromJson(it, com.holocall.network.data.model.UserResponse::class.java)
        }
    }.getOrNull()

    private fun cachedHome(
        user: com.holocall.network.data.model.UserResponse,
        chats: List<HomeChatRow> = emptyList(),
    ) = HomeData(
        userId = user.id,
        username = user.username,
        displayName = user.displayName,
        recentContacts = emptyList(),
        chats = chats,
        fromCache = true,
    )

    private fun mapConversations(
        response: Response<List<com.holocall.network.data.model.ConversationResponse>>?,
        myUserId: String,
    ): List<HomeChatRow> {
        if (response?.isSuccessful != true) return emptyList()
        return response.body().orEmpty().filterNotNull().map { conversation ->
            val lastMessage = conversation.lastMessage
            HomeChatRow(
                conversationId = conversation.id,
                peerId = conversation.otherUser?.id ?: "",
                peerName = conversation.otherUser?.displayName ?: conversation.otherUser?.username ?: "Unknown",
                peerProfileImage = conversation.otherUser?.profile?.profileImageKey,
                lastMessageType = lastMessage?.messageType,
                lastMessageContent = lastMessage?.content,
                lastMessageMine = lastMessage?.senderId != null && lastMessage.senderId == myUserId,
                lastMessageTime = lastMessage?.createdAt,
                unreadCount = conversation.unreadCount,
                isGroup = conversation.conversationType == "GROUP",
            )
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
    /** True when shown from the local cache because the network failed. */
    val fromCache: Boolean = false,
)

sealed class HomeState {
    data object Loading : HomeState()
    data class Success(val data: HomeData) : HomeState()
    data class Error(val message: String) : HomeState()
}

package com.holocall.messages.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import com.holocall.messages.data.ConversationItem
import com.holocall.network.data.model.PinRequest
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MessagesViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
) : ViewModel() {

    private val _messagesState = MutableStateFlow<MessagesState>(MessagesState.Loading)
    val messagesState: StateFlow<MessagesState> = _messagesState.asStateFlow()

    init {
        loadConversations()
    }

    /** Stage A: pin/unpin a conversation (server persists per-user). */
    fun setPinned(conversationId: String, pinned: Boolean) {
        viewModelScope.launch {
            when (val result = safeApiCall { apiClient.setConversationPinned(conversationId, PinRequest(pinned)) }) {
                is Result.Success -> loadConversations()
                is Result.Error -> {}
                is Result.Loading -> {}
            }
        }
    }

    fun loadConversations() {
        viewModelScope.launch {
            _messagesState.value = MessagesState.Loading

            when (val result = safeApiCall { apiClient.getConversations() }) {
                is Result.Success -> {
                    val data = result.data.body()
                    if (data != null) {
                        val conversations = data.filterNotNull().map { c ->
                            val groupMembers = c.groupMembers.orEmpty().filterNotNull()
                            val preview = when (c.lastMessage?.messageType) {
                                "AUDIO" -> "🎤 Voice message"
                                "LOCATION" -> "📍 Location"
                                "IMAGE" -> "📷 Photo"
                                "FILE" -> "📎 File"
                                else -> c.lastMessage?.content?.takeIf { it.isNotBlank() }
                                    ?: groupMembers.takeIf { it.isNotEmpty() }?.let { "Group · ${it.size + 1} members" }
                                    ?: "Tap to start chatting"
                            }
                            val alias = c.otherUser?.id
                                ?.let { id -> c.nicknames?.get(id) }
                                ?.takeIf { it.isNotBlank() }
                            ConversationItem(
                                id = c.id,
                                otherUserId = c.otherUser?.id ?: "",
                                otherUserName = alias
                                    ?: c.otherUser?.displayName
                                    ?: c.otherUser?.username
                                    ?: groupMembers.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.displayName ?: it.username }?.take(40)
                                    ?: "Group",
                                nameIsNickname = alias != null,
                                otherUserProfileImage = c.otherUser?.profile?.profileImageKey,
                                lastMessage = preview,
                                lastMessageTime = c.lastMessage?.createdAt,
                                unreadCount = c.unreadCount,
                                pinned = c.pinned,
                                isOnline = c.otherUser?.isOnline ?: false,
                            )
                        }
                        _messagesState.value = MessagesState.Success(
                            conversations.sortedWith(
                                compareByDescending<ConversationItem> { it.pinned }
                                    .thenByDescending { it.lastMessageTime ?: "" },
                            ),
                        )
                    } else {
                        _messagesState.value = MessagesState.Success(emptyList())
                    }
                }
                is Result.Error -> {
                    _messagesState.value = MessagesState.Error(result.message ?: "Failed to load conversations")
                }
                is Result.Loading -> {}
            }
        }
    }
}

sealed class MessagesState {
    data object Loading : MessagesState()
    data class Success(val conversations: List<ConversationItem>) : MessagesState()
    data class Error(val message: String) : MessagesState()
}

package com.holocall.messages.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import com.holocall.messages.data.ConversationItem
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

    fun loadConversations() {
        viewModelScope.launch {
            _messagesState.value = MessagesState.Loading

            when (val result = safeApiCall { apiClient.getConversations() }) {
                is Result.Success -> {
                    val data = result.data.body()
                    if (data != null) {
                        val conversations = data.map { c ->
                            ConversationItem(
                                id = c.id,
                                otherUserId = c.otherUser?.id ?: "",
                                otherUserName = c.otherUser?.displayName ?: c.otherUser?.username ?: "Unknown",
                                otherUserProfileImage = c.otherUser?.profile?.profileImageKey,
                                lastMessage = c.lastMessage?.messageType,
                                lastMessageTime = c.lastMessage?.createdAt,
                                unreadCount = 0, // TODO
                            )
                        }
                        _messagesState.value = MessagesState.Success(conversations)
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

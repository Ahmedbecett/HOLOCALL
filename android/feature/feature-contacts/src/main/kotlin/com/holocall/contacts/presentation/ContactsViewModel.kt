package com.holocall.contacts.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import com.holocall.contacts.data.ContactItem
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ContactsViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
    tokenManager: com.holocall.network.data.local.TokenManager,
) : ViewModel() {

    private val _contactsState = MutableStateFlow<ContactsState>(ContactsState.Loading)
    val contactsState: StateFlow<ContactsState> = _contactsState.asStateFlow()

    /** Bearer header for loading contact profile photos from /media. */
    private val _authHeader = MutableStateFlow("")
    val authHeader: StateFlow<String> = _authHeader.asStateFlow()

    private val _pendingRequests = MutableStateFlow(0)
    val pendingRequests: StateFlow<Int> = _pendingRequests.asStateFlow()

    init {
        viewModelScope.launch {
            _authHeader.value = "Bearer " + (tokenManager.getAccessToken() ?: "")
        }
        loadContacts()
        loadPendingCount()
    }

    /** Open (or reuse) a DIRECT conversation with a friend — real DM. */
    fun openDirectChat(contactId: String, onReady: (conversationId: String) -> Unit) {
        viewModelScope.launch {
            when (val r = safeApiCall {
                apiClient.createConversation(
                    com.holocall.network.data.model.CreateConversationRequest(
                        otherUserId = contactId,
                    ),
                )
            }) {
                is Result.Success -> r.data.body()?.id?.let { onReady(it) }
                else -> {}
            }
        }
    }

    /** Messenger-style group chat with accepted friends (real backend group). */
    fun createGroup(name: String, memberIds: List<String>, onCreated: (String) -> Unit) {
        if (memberIds.isEmpty()) return
        viewModelScope.launch {
            when (val r = safeApiCall {
                apiClient.createConversation(
                    com.holocall.network.data.model.CreateConversationRequest(
                        groupMemberIds = memberIds,
                        groupName = name,
                    ),
                )
            }) {
                is Result.Success -> r.data.body()?.id?.let { onCreated(it) }
                else -> {}
            }
        }
    }

    fun loadPendingCount() {
        viewModelScope.launch {
            when (val r = safeApiCall { apiClient.getPendingRequests() }) {
                is Result.Success -> {
                    val body = r.data.body() ?: emptyList()
                    _pendingRequests.value = body.count { it.status.equals("PENDING", true) }
                }
                else -> {}
            }
        }
    }

    fun loadContacts() {
        viewModelScope.launch {
            _contactsState.value = ContactsState.Loading

            when (val result = safeApiCall { apiClient.getContacts() }) {
                is Result.Success -> {
                    val contactsData = result.data.body()
                    if (contactsData != null) {
                        val contacts = contactsData.items.orEmpty().filterNotNull().map { c ->
                            ContactItem(
                                id = c.id,
                                username = c.username,
                                displayName = c.displayName,
                                profileImageKey = c.profile?.profileImageKey,
                                avatarPreviewKey = c.avatar?.previewStorageKey,
                                isOnline = c.isOnline,
                            )
                        }
                        _contactsState.value = ContactsState.Success(contacts)
                    } else {
                        _contactsState.value = ContactsState.Success(emptyList())
                    }
                }
                is Result.Error -> {
                    _contactsState.value = ContactsState.Error(
                        result.message ?: "Failed to load contacts"
                    )
                }
                is Result.Loading -> {}
            }
        }
    }
}

sealed class ContactsState {
    data object Loading : ContactsState()
    data class Success(val contacts: List<ContactItem>) : ContactsState()
    data class Error(val message: String) : ContactsState()
}

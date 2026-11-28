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
) : ViewModel() {

    private val _contactsState = MutableStateFlow<ContactsState>(ContactsState.Loading)
    val contactsState: StateFlow<ContactsState> = _contactsState.asStateFlow()

    init {
        loadContacts()
    }

    fun loadContacts() {
        viewModelScope.launch {
            _contactsState.value = ContactsState.Loading

            when (val result = safeApiCall { apiClient.getContacts() }) {
                is Result.Success -> {
                    val contactsData = result.data.body()
                    if (contactsData != null) {
                        val contacts = contactsData.items.map { c ->
                            ContactItem(
                                id = c.id,
                                username = c.username,
                                displayName = c.displayName,
                                profileImageKey = c.profile?.profileImageKey,
                                avatarPreviewKey = c.avatar?.previewStorageKey,
                                isOnline = true, // TODO: Real status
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

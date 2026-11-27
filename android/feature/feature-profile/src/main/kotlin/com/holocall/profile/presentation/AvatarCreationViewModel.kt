package com.holocall.profile.presentation

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

@HiltViewModel
class AvatarCreationViewModel @Inject constructor() : ViewModel() {

    private val _creationState = MutableStateFlow<AvatarCreationState>(AvatarCreationState.Idle)
    val creationState: StateFlow<AvatarCreationState> = _creationState.asStateFlow()

    fun startProcessing(inputFileKeys: List<String>) {
        _creationState.value = AvatarCreationState.Processing("Uploading photos...")
        // TODO: Call API to start avatar reconstruction
    }
}

sealed class AvatarCreationState {
    data object Idle : AvatarCreationState()
    data class Processing(val status: String) : AvatarCreationState()
    data object Completed : AvatarCreationState()
    data class Error(val message: String) : AvatarCreationState()
}

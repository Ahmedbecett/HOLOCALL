package com.holocall.avatar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
class AvatarViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
) : ViewModel() {

    private val _avatarState = MutableStateFlow<AvatarUiState>(AvatarUiState.Loading)
    val avatarState: StateFlow<AvatarUiState> = _avatarState.asStateFlow()

    private val _creationState = MutableStateFlow<AvatarCreationState>(AvatarCreationState.Idle)
    val creationState: StateFlow<AvatarCreationState> = _creationState.asStateFlow()

    fun loadMyAvatar() {
        viewModelScope.launch {
            _avatarState.value = AvatarUiState.Loading
            when (val result = safeApiCall { apiClient.getMyAvatar() }) {
                is Result.Success -> {
                    val avatar = result.data.body()
                    if (avatar != null) {
                        _avatarState.value = AvatarUiState.Loaded(avatar)
                    } else {
                        _avatarState.value = AvatarUiState.Empty
                    }
                }
                is Result.Error -> {
                    _avatarState.value = AvatarUiState.Error(result.message ?: "Failed to load avatar")
                }
                is Result.Loading -> {}
            }
        }
    }

    fun startCreation(inputFileKeys: List<String>, consentVersion: String) {
        viewModelScope.launch {
            _creationState.value = AvatarCreationState.Processing("Starting...")

            val request = com.holocall.network.data.model.CreateAvatarJobRequest(
                inputFileKeys = inputFileKeys,
                qualityLevel = "MEDIUM",
                consentVersion = consentVersion,
                // Avatar creation is always explicit user consent (the screen
                // gates on the checkbox) — the backend rejects jobs without it.
                consentConfirmed = true,
            )

            when (val result = safeApiCall { apiClient.createAvatarJob(request) }) {
                is Result.Success -> {
                    val job = result.data.body()
                    if (job != null) {
                        _creationState.value = AvatarCreationState.JobCreated(job.id)
                        pollJobStatus(job.id)
                    } else {
                        _creationState.value = AvatarCreationState.Error("Failed to create job")
                    }
                }
                is Result.Error -> {
                    _creationState.value = AvatarCreationState.Error(result.message ?: "Failed to start creation")
                }
                is Result.Loading -> {}
            }
        }
    }

    private suspend fun pollJobStatus(jobId: String) {
        // Poll every 5 seconds until completion or failure
        while (true) {
            when (val result = safeApiCall { apiClient.getAvatarJobStatus(jobId) }) {
                is Result.Success -> {
                    val job = result.data.body()
                    if (job != null) {
                        _creationState.value = AvatarCreationState.Processing(
                            "Status: ${job.jobStatus}"
                        )

                        when (job.jobStatus) {
                            "COMPLETED" -> {
                                _creationState.value = AvatarCreationState.Completed
                                return
                            }
                            "FAILED" -> {
                                _creationState.value = AvatarCreationState.Error(
                                    job.errorMessage ?: "Processing failed"
                                )
                                return
                            }
                        }
                    }
                }
                is Result.Error -> {
                    _creationState.value = AvatarCreationState.Error(result.message ?: "Polling failed")
                    return
                }
                is Result.Loading -> {}
            }

            kotlinx.coroutines.delay(5000)
        }
    }

    fun resetCreationState() {
        _creationState.value = AvatarCreationState.Idle
    }
}

sealed class AvatarUiState {
    data object Loading : AvatarUiState()
    data object Empty : AvatarUiState()
    data class Loaded(val avatar: com.holocall.network.data.model.AvatarResponse) : AvatarUiState()
    data class Error(val message: String) : AvatarUiState()
}

sealed class AvatarCreationState {
    data object Idle : AvatarCreationState()
    data class Processing(val status: String) : AvatarCreationState()
    data class JobCreated(val jobId: String) : AvatarCreationState()
    data object Completed : AvatarCreationState()
    data class Error(val message: String) : AvatarCreationState()
}

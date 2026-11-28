package com.holocall.profile.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.network.data.model.CreateAvatarJobRequest
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/**
 * Drives the four-stage digital human creation pipeline:
 * Photo Input -> AI Reconstruction -> 3D Rigging -> Avatar Export (GLB).
 *
 * Consent is a hard gate: the screen's checkbox maps to consentConfirmed
 * and must be true or the backend rejects the job.
 */
@HiltViewModel
class AvatarCreationViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
) : ViewModel() {

    private val _creationState = MutableStateFlow<AvatarCreationState>(AvatarCreationState.Idle)
    val creationState: StateFlow<AvatarCreationState> = _creationState.asStateFlow()

    fun startProcessing(inputFileKeys: List<String>, consentConfirmed: Boolean) {
        if (!consentConfirmed) {
            _creationState.value = AvatarCreationState.Error("Consent is required before creating an avatar")
            return
        }

        _creationState.value = AvatarCreationState.Processing("Submitting photos...")

        viewModelScope.launch {
            try {
                val response = apiClient.createAvatarJob(
                    CreateAvatarJobRequest(
                        inputFileKeys = inputFileKeys,
                        qualityLevel = "MEDIUM",
                        consentVersion = CONSENT_VERSION,
                        consentConfirmed = true,
                    ),
                )

                if (!response.isSuccessful || response.body() == null) {
                    _creationState.value =
                        AvatarCreationState.Error("Failed to start avatar creation (${response.code()})")
                    return@launch
                }

                val jobId = response.body()!!.id
                pollJob(jobId)
            } catch (t: Throwable) {
                Timber.w(t, "Avatar creation failed to start")
                _creationState.value = AvatarCreationState.Error("Network error while starting avatar creation")
            }
        }
    }

    private suspend fun pollJob(jobId: String) {
        while (true) {
            delay(POLL_INTERVAL_MS)

            val job = try {
                val response = apiClient.getAvatarJobStatus(jobId)
                if (!response.isSuccessful) {
                    _creationState.value = AvatarCreationState.Error("Failed to check status (${response.code()})")
                    return
                }
                response.body() ?: return
            } catch (t: Throwable) {
                Timber.w(t, "Job status poll failed")
                continue
            }

            when (job.jobStatus) {
                "COMPLETED" -> {
                    _creationState.value = AvatarCreationState.Completed
                    return
                }
                "FAILED" -> {
                    _creationState.value =
                        AvatarCreationState.Error(job.errorMessage ?: "Avatar reconstruction failed")
                    return
                }
                "UPLOADING" -> _creationState.value = AvatarCreationState.Processing("Uploading to AI service...")
                "PROCESSING" -> _creationState.value = AvatarCreationState.Processing("Reconstructing your digital human...")
                "RIGGING" -> _creationState.value = AvatarCreationState.Processing("Rigging skeleton and expressions...")
                "OPTIMIZING" -> _creationState.value = AvatarCreationState.Processing("Optimizing for your device...")
            }
        }
    }

    companion object {
        // Bumped whenever the consent agreement text changes materially.
        const val CONSENT_VERSION = "2026-11-consent-v1"
        private const val POLL_INTERVAL_MS = 5000L
    }
}

sealed class AvatarCreationState {
    data object Idle : AvatarCreationState()
    data class Processing(val status: String) : AvatarCreationState()
    data object Completed : AvatarCreationState()
    data class Error(val message: String) : AvatarCreationState()
}

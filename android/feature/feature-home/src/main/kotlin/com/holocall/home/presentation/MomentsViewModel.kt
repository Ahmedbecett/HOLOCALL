package com.holocall.home.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.core.common.network.Result
import com.holocall.core.common.network.safeApiCall
import com.holocall.network.data.local.TokenManager
import com.holocall.network.data.model.CreateMomentRequest
import com.holocall.network.data.model.MomentResponse
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import javax.inject.Inject

data class MomentsState(
    val loading: Boolean = true,
    val moments: List<MomentResponse> = emptyList(),
    val error: String? = null,
    val uploading: Boolean = false,
)

@HiltViewModel
class MomentsViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val apiClient: HolocallApiClient,
    tokenManager: TokenManager,
) : ViewModel() {

    private val _state = MutableStateFlow(MomentsState())
    val state: StateFlow<MomentsState> = _state.asStateFlow()

    /** Bearer header for rendering moment photos from /media (JWT-guarded). */
    private val _authHeader = MutableStateFlow("")
    val authHeader: StateFlow<String> = _authHeader.asStateFlow()

    init {
        viewModelScope.launch {
            _authHeader.value = "Bearer " + (tokenManager.getAccessToken() ?: "")
        }
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            when (val r = safeApiCall { apiClient.getMoments() }) {
                is Result.Success -> _state.value = _state.value.copy(
                    loading = false,
                    moments = r.data.body() ?: emptyList(),
                )
                is Result.Error -> _state.value = _state.value.copy(loading = false, error = r.message)
                is Result.Loading -> {}
            }
        }
    }

    /** Text moment: kind=TEXT with the trimmed text. */
    fun createTextMoment(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        viewModelScope.launch {
            _state.value = _state.value.copy(uploading = true)
            safeApiCall { apiClient.createMoment(CreateMomentRequest(kind = "TEXT", text = t)) }
            _state.value = _state.value.copy(uploading = false)
            load()
        }
    }

    /** Photo moment: Photo Picker → POST /media → kind=IMAGE with mediaId. */
    fun createImageMoment(uri: android.net.Uri) {
        viewModelScope.launch {
            _state.value = _state.value.copy(uploading = true, error = null)
            try {
                val file = withContext(Dispatchers.IO) {
                    val f = File(appContext.cacheDir, "moment_${System.currentTimeMillis()}.jpg")
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        f.outputStream().use { output -> input.copyTo(output) }
                    } ?: error("Cannot open image")
                    f
                }
                val uploaded = withContext(Dispatchers.IO) {
                    runCatching {
                        val body = file.asRequestBody("image/jpeg".toMediaType())
                        val part = MultipartBody.Part.createFormData("file", file.name, body)
                        apiClient.uploadMedia(part)
                    }
                }
                file.delete()
                val media = uploaded.getOrNull()?.takeIf { it.isSuccessful }?.body()
                if (media == null) {
                    _state.value = _state.value.copy(uploading = false, error = "Upload failed")
                    return@launch
                }
                safeApiCall {
                    apiClient.createMoment(CreateMomentRequest(kind = "IMAGE", mediaId = media.mediaId))
                }
                _state.value = _state.value.copy(uploading = false)
                load()
            } catch (e: Exception) {
                _state.value = _state.value.copy(uploading = false, error = e.message ?: "Failed")
            }
        }
    }

    /** Mark as viewed (only counts for friends' moments). */
    fun markViewed(moment: MomentResponse) {
        if (moment.mine || moment.viewedByMe) return
        viewModelScope.launch {
            safeApiCall { apiClient.viewMoment(moment.id) }
        }
    }

    fun delete(moment: MomentResponse) {
        viewModelScope.launch {
            safeApiCall { apiClient.deleteMoment(moment.id) }
            load()
        }
    }
}

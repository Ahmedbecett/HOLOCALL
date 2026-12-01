package com.holocall.profile.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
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

@HiltViewModel
class ProfileViewModel @Inject constructor(
    @ApplicationContext private val appContext: android.content.Context,
    private val apiClient: HolocallApiClient,
    private val userCache: com.holocall.network.data.local.UserCache,
    private val tokenManager: com.holocall.network.data.local.TokenManager,
) : ViewModel() {

    private val _profileState = MutableStateFlow<ProfileState>(ProfileState.Loading)
    val profileState: StateFlow<ProfileState> = _profileState.asStateFlow()

    /** Bearer token for media image loading (Coil header). */
    private val _authHeader = MutableStateFlow("")
    val authHeader: StateFlow<String> = _authHeader.asStateFlow()

    init {
        viewModelScope.launch {
            _authHeader.value = "Bearer " + (tokenManager.getAccessToken() ?: "")
        }
        loadProfile()
    }

    fun loadProfile() {
        viewModelScope.launch {
            _profileState.value = ProfileState.Loading

            when (val result = safeApiCall { apiClient.getMe() }) {
                is Result.Success -> {
                    val resp = result.data
                    val user = if (resp.isSuccessful) resp.body() else null
                    if (user != null) {
                        try {
                            userCache.saveUser(com.google.gson.Gson().toJson(user))
                        } catch (_: Throwable) {
                        }
                        // REAL friends count (accepted contacts) — no fake data.
                        val friends = safeApiCall { apiClient.getContacts() }
                        val count = (friends as? Result.Success)?.data?.body()?.items?.size ?: 0
                        _profileState.value = ProfileState.Success(
                            ProfileData(
                                userId = user.id,
                                username = user.username,
                                displayName = user.displayName,
                                bio = user.profile?.bio,
                                friendCount = count,
                                profileImageKey = user.profile?.profileImageKey,
                                fromCache = false,
                            )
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

    // =================== EDIT PROFILE (bio + profile photo) ===================

    private val _editState = MutableStateFlow(EditProfileState())
    val editState: StateFlow<EditProfileState> = _editState.asStateFlow()

    /**
     * Facebook-style profile update:
     *  1. if [imageUri] != null → copy to cache → POST /media (multipart)
     *  2. PATCH profiles/me with { bio?, profileImageKey: "db:<mediaId>"? }
     *  3. reload profile so the UI reflects the change immediately.
     */
    fun saveProfile(bio: String?, imageUri: android.net.Uri?) {
        viewModelScope.launch {
            _editState.value = EditProfileState(working = true)
            try {
                var imageKey: String? = null

                if (imageUri != null) {
                    val file = withContext(Dispatchers.IO) {
                        val f = File(appContext.cacheDir, "avatar_${System.currentTimeMillis()}.jpg")
                        appContext.contentResolver.openInputStream(imageUri)?.use { input ->
                            f.outputStream().use { output -> input.copyTo(output) }
                        } ?: error("Cannot open selected image")
                        f
                    }
                    val upload = safeApiCall {
                        val body = file.asRequestBody("image/jpeg".toMediaType())
                        val part = MultipartBody.Part.createFormData("file", file.name, body)
                        apiClient.uploadMedia(part)
                    }
                    val media = (upload as? Result.Success)?.data
                        ?.takeIf { it.isSuccessful }?.body()
                    file.delete()
                    if (media == null) {
                        _editState.value = EditProfileState(error = "Photo upload failed")
                        return@launch
                    }
                    imageKey = "db:${media.mediaId}"
                }

                val patch = safeApiCall {
                    apiClient.updateProfile(
                        com.holocall.network.data.model.UpdateProfileRequest(
                            bio = bio?.takeIf { it.isNotBlank() },
                            countryCode = null,
                            language = null,
                            privacySettings = null,
                            profileImageKey = imageKey,
                        ),
                    )
                }
                val ok = (patch as? Result.Success)?.data?.isSuccessful == true
                if (!ok) {
                    _editState.value = EditProfileState(error = "Could not save profile")
                    return@launch
                }
                _editState.value = EditProfileState(done = true)
                loadProfile()
            } catch (e: Exception) {
                _editState.value = EditProfileState(error = e.message ?: "Save failed")
            }
        }
    }

    /**
     * Free-hosting cold start / flaky network: show the cached profile at
     * once (flagged) instead of a dead-end error screen.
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
            _profileState.value = ProfileState.Success(
                ProfileData(
                    userId = cached.id,
                    username = cached.username,
                    displayName = cached.displayName,
                    bio = cached.profile?.bio,
                    friendCount = 0,
                    profileImageKey = cached.profile?.profileImageKey,
                    fromCache = true,
                )
            )
        } else {
            val hint = "Server may be waking up (free hosting) — tap Retry"
            _profileState.value = ProfileState.Error(networkMessage?.takeIf { it.isNotBlank() } ?: hint)
        }
    }
}

data class ProfileData(
    val userId: String,
    val username: String,
    val displayName: String?,
    val bio: String?,
    val friendCount: Int,
    /** "db:<uuid>" when the user uploaded a Facebook-style profile photo. */
    val profileImageKey: String? = null,
    /** True when shown from the local cache because the network failed. */
    val fromCache: Boolean = false,
)

sealed class ProfileState {
    data object Loading : ProfileState()
    data class Success(val data: ProfileData) : ProfileState()
    data class Error(val message: String) : ProfileState()
}

data class EditProfileState(
    val working: Boolean = false,
    val done: Boolean = false,
    val error: String? = null,
)

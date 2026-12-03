package com.holocall.profile.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
            // Render a saved profile before waiting on a cold production API.
            if (_profileState.value !is ProfileState.Success) {
                readCachedUser()?.let { cached ->
                    _profileState.value = ProfileState.Success(cached.toProfileData(friendCount = 0, fromCache = true))
                }
            }

            // Profile and friends are independent requests; fetch them together.
            val (meResult, friendsResult) = coroutineScope {
                val me = async { safeApiCall { apiClient.getMe() } }
                val friends = async { safeApiCall { apiClient.getContacts() } }
                me.await() to friends.await()
            }
            val response = when (meResult) {
                is Result.Success -> meResult.data
                else -> null
            }
            val friendsResponse = when (friendsResult) {
                is Result.Success -> friendsResult.data
                else -> null
            }
            val user = response?.takeIf { it.isSuccessful }?.body()
            if (user != null) {
                runCatching { userCache.saveUser(com.google.gson.Gson().toJson(user)) }
                val count = friendsResponse
                    ?.takeIf { it.isSuccessful }
                    ?.body()?.items?.size ?: 0
                _profileState.value = ProfileState.Success(user.toProfileData(friendCount = count, fromCache = false))
            } else if (_profileState.value !is ProfileState.Success) {
                val message = when {
                    response != null -> "Server error HTTP ${response.code()}"
                    meResult is Result.Error -> meResult.message
                    else -> null
                }
                loadFromCacheOrError(message)
            }
        }
    }

    private suspend fun readCachedUser(): com.holocall.network.data.model.UserResponse? = runCatching {
        userCache.readUser()?.let {
            com.google.gson.Gson().fromJson(it, com.holocall.network.data.model.UserResponse::class.java)
        }
    }.getOrNull()

    private fun com.holocall.network.data.model.UserResponse.toProfileData(
        friendCount: Int,
        fromCache: Boolean,
    ) = ProfileData(
        userId = id,
        username = username,
        displayName = displayName,
        bio = profile?.bio,
        friendCount = friendCount,
        profileImageKey = profile?.profileImageKey,
        avatarStatus = avatar?.processingStatus,
        fromCache = fromCache,
    )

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
                    val uploadResponse = when (upload) {
                        is Result.Success -> upload.data
                        else -> null
                    }
                    val media = uploadResponse?.takeIf { it.isSuccessful }?.body()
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
                val patchResponse = when (patch) {
                    is Result.Success -> patch.data
                    else -> null
                }
                val ok = patchResponse?.isSuccessful == true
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
        val cached = readCachedUser()
        if (cached != null) {
            _profileState.value = ProfileState.Success(cached.toProfileData(friendCount = 0, fromCache = true))
        } else {
            val hint = "Server may be waking up — tap Retry"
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
    /** "db:<uuid>" when the user uploaded a profile photo. */
    val profileImageKey: String? = null,
    /** Avatar pipeline status from the real account response, if present. */
    val avatarStatus: String? = null,
    /** True when shown from the local cache while refreshing. */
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

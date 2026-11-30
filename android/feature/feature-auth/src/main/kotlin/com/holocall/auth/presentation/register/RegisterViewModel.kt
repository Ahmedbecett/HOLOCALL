package com.holocall.auth.presentation.register

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.messaging.FirebaseMessaging
import com.holocall.common.util.Result
import com.holocall.common.util.isValidEmail
import com.holocall.common.util.isValidPassword
import com.holocall.common.util.isValidUsername
import com.holocall.common.util.safeApiCall
import com.holocall.network.data.local.TokenManager
import com.holocall.network.data.model.DeviceRegistrationRequest
import com.holocall.network.data.model.RegisterRequest
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class RegisterViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
    private val tokenManager: TokenManager,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val _registerResult = MutableSharedFlow<RegisterResult>()
    val registerResult: SharedFlow<RegisterResult> = _registerResult.asSharedFlow()

    fun register(username: String, email: String, password: String, displayName: String? = null) {
        // Validate inputs
        if (!username.isValidUsername()) {
            viewModelScope.launch {
                _registerResult.emit(RegisterResult.Error("Username must be 3-30 characters (letters, numbers, underscores)"))
            }
            return
        }

        if (!email.isValidEmail()) {
            viewModelScope.launch {
                _registerResult.emit(RegisterResult.Error("Please enter a valid email"))
            }
            return
        }

        if (!password.isValidPassword()) {
            viewModelScope.launch {
                _registerResult.emit(RegisterResult.Error("Password must be at least 8 characters with uppercase, lowercase, and number"))
            }
            return
        }

        viewModelScope.launch {
            _registerResult.emit(RegisterResult.Loading)

            when (val result = safeApiCall {
                apiClient.register(
                    RegisterRequest(
                        username = username,
                        email = email,
                        password = password,
                        displayName = displayName,
                    )
                )
            }) {
                is Result.Success -> {
                    val resp = result.data
                    val authResponse = resp.body()
                    if (authResponse != null) {
                        tokenManager.saveTokens(
                            accessToken = authResponse.accessToken,
                            refreshToken = authResponse.refreshToken,
                        )
                        // Register device + FCM token right after signup so
                        // incoming-call pushes work from the first session.
                        registerDeviceToken()
                        _registerResult.emit(RegisterResult.Success)
                    } else {
                        // NEVER mask the failure: surface the real HTTP code.
                        val msg = when (resp.code()) {
                            409 -> "This email or username is already registered (HTTP 409)"
                            400 -> "Invalid registration details (HTTP 400) — check the fields"
                            in 500..599 -> "Server problem (HTTP ${resp.code()}) — hosting is cold or its database URL is wrong; try again shortly"
                            else -> "Registration failed (HTTP ${resp.code()})"
                        }
                        _registerResult.emit(RegisterResult.Error(msg))
                    }
                }
                is Result.Error -> {
                    _registerResult.emit(
                        RegisterResult.Error(result.message ?: "Network error — check your connection and try again")
                    )
                }
                is Result.Loading -> {}
            }
        }
    }

    /** PUT /devices — see LoginViewModel.registerDeviceToken. */
    private fun registerDeviceToken() {
        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
            if (!task.isSuccessful) {
                Timber.w("FCM token fetch failed: ${task.exception}")
                return@addOnCompleteListener
            }
            val pushToken = task.result
            val deviceId = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ANDROID_ID,
            ) ?: return@addOnCompleteListener

            viewModelScope.launch {
                runCatching {
                    apiClient.registerDevice(
                        DeviceRegistrationRequest(
                            deviceId = deviceId,
                            platform = "ANDROID",
                            pushToken = pushToken,
                            deviceName = null,
                            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
                        ),
                    )
                }.onFailure { Timber.w(it, "Device registration failed") }
            }
        }
    }
}

sealed class RegisterResult {
    data object Loading : RegisterResult()
    data object Success : RegisterResult()
    data class Error(val message: String) : RegisterResult()
}

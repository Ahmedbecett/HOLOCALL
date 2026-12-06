package com.holocall.auth.presentation.login

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.messaging.FirebaseMessaging
import com.holocall.common.util.Result
import com.holocall.common.util.isValidEmail
import com.holocall.common.util.safeApiCall
import com.holocall.network.data.local.TokenManager
import com.holocall.network.data.model.DeviceRegistrationRequest
import com.holocall.network.data.model.LoginRequest
import com.holocall.network.data.remote.HolocallApiClient
import android.provider.Settings
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
    private val tokenManager: TokenManager,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val _loginResult = MutableSharedFlow<LoginResult>()
    val loginResult: SharedFlow<LoginResult> = _loginResult.asSharedFlow()

    fun login(email: String, password: String) {
        // Validation
        if (!email.isValidEmail()) {
            viewModelScope.launch {
                _loginResult.emit(LoginResult.Error("Please enter a valid email"))
            }
            return
        }

        if (password.length < 8) {
            viewModelScope.launch {
                _loginResult.emit(LoginResult.Error("Password must be at least 8 characters"))
            }
            return
        }

        viewModelScope.launch {
            if (!hasValidatedInternet()) {
                _loginResult.emit(
                    LoginResult.Error("No internet connection. Connect to the internet and try signing in again.")
                )
                return@launch
            }

            _loginResult.emit(LoginResult.Loading)

            when (val result = safeApiCall {
                apiClient.login(LoginRequest(email = email, password = password))
            }) {
                is Result.Success -> {
                    val resp = result.data
                    val authResponse = resp.body()
                    if (authResponse != null) {
                        // Save tokens
                        tokenManager.saveTokens(
                            accessToken = authResponse.accessToken,
                            refreshToken = authResponse.refreshToken,
                        )
                        // Register this device + FCM token so incoming-call
                        // pushes reach the phone immediately after login.
                        registerDeviceToken()
                        _loginResult.emit(LoginResult.Success)
                    } else {
                        // NEVER mask the failure: surface the real HTTP code.
                        val msg = when (resp.code()) {
                            401 -> "Incorrect email or password (HTTP 401)"
                            403 -> "Account is suspended or inactive (HTTP 403)"
                            in 500..599 -> "Server problem (HTTP ${resp.code()}) — hosting is cold or its database URL is wrong; try again shortly"
                            else -> "Login failed (HTTP ${resp.code()})"
                        }
                        _loginResult.emit(LoginResult.Error(msg))
                    }
                }
                is Result.Error -> {
                    val message = if (!hasValidatedInternet()) {
                        "No internet connection. Connect to the internet and try signing in again."
                    } else {
                        result.message ?: "Couldn't reach the server. Check your connection and try again."
                    }
                    _loginResult.emit(LoginResult.Error(message))
                }
                is Result.Loading -> {}
            }
        }
    }

    /** True only when Android reports a validated network with internet access. */
    private fun hasValidatedInternet(): Boolean {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /**
     * PUT /devices — persists deviceId + FCM pushToken against the logged-in
     * user. The FCM service also re-registers on token rotation.
     */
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


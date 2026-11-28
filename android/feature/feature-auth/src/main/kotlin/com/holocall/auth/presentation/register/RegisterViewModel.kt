package com.holocall.auth.presentation.register

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.common.util.Result
import com.holocall.common.util.isValidEmail
import com.holocall.common.util.isValidPassword
import com.holocall.common.util.isValidUsername
import com.holocall.common.util.safeApiCall
import com.holocall.network.data.local.TokenManager
import com.holocall.network.data.model.RegisterRequest
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class RegisterViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
    private val tokenManager: TokenManager,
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
                    val authResponse = result.data.data
                    if (authResponse != null) {
                        tokenManager.saveTokens(
                            accessToken = authResponse.accessToken,
                            refreshToken = authResponse.refreshToken,
                        )
                        _registerResult.emit(RegisterResult.Success)
                    } else {
                        _registerResult.emit(RegisterResult.Error("Registration failed"))
                    }
                }
                is Result.Error -> {
                    _registerResult.emit(
                        RegisterResult.Error(result.message ?: "Registration failed")
                    )
                }
                is Result.Loading -> {}
            }
        }
    }
}

sealed class RegisterResult {
    data object Loading : RegisterResult()
    data object Success : RegisterResult()
    data class Error(val message: String) : RegisterResult()
}

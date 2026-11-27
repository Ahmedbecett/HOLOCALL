package com.holocall.auth.presentation.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.common.util.Result
import com.holocall.common.util.isValidEmail
import com.holocall.common.util.safeApiCall
import com.holocall.network.data.local.TokenManager
import com.holocall.network.data.model.LoginRequest
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
    private val tokenManager: TokenManager,
) : ViewModel() {

    private val _loginResult = MutableSharedFlow<LoginScreenResult>()
    val loginResult: SharedFlow<LoginScreenResult> = _loginResult.asSharedFlow()

    fun login(email: String, password: String) {
        // Validation
        if (!email.isValidEmail()) {
            viewModelScope.launch {
                _loginResult.emit(LoginScreenResult.Error("Please enter a valid email"))
            }
            return
        }

        if (password.length < 8) {
            viewModelScope.launch {
                _loginResult.emit(LoginScreenResult.Error("Password must be at least 8 characters"))
            }
            return
        }

        viewModelScope.launch {
            _loginResult.emit(LoginScreenResult.Loading)

            when (val result = safeApiCall {
                apiClient.login(LoginRequest(email = email, password = password))
            }) {
                is Result.Success -> {
                    val authResponse = result.data.data
                    if (authResponse != null) {
                        // Save tokens
                        tokenManager.saveTokens(
                            accessToken = authResponse.accessToken,
                            refreshToken = authResponse.refreshToken,
                        )
                        _loginResult.emit(LoginScreenResult.Success)
                    } else {
                        _loginResult.emit(LoginScreenResult.Error("Login failed"))
                    }
                }
                is Result.Error -> {
                    _loginResult.emit(
                        LoginScreenResult.Error(result.message ?: "Login failed. Please try again.")
                    )
                }
                is Result.Loading -> {}
            }
        }
    }
}

sealed class LoginScreenResult {
    data object Loading : LoginScreenResult()
    data object Success : LoginScreenResult()
    data class Error(val message: String) : LoginScreenResult()
}

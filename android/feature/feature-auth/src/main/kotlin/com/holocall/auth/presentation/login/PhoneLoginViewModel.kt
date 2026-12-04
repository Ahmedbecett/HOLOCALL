package com.holocall.auth.presentation.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import com.holocall.network.data.local.TokenManager
import com.holocall.network.data.model.PhoneOtpRequest
import com.holocall.network.data.model.PhoneOtpVerifyRequest
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Phone login: request a six-digit code, then verify it. The server owns every
 * rule (expiry, attempt limit, single use); this screen only mirrors them.
 */
@HiltViewModel
class PhoneLoginViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
    private val tokenManager: TokenManager,
) : ViewModel() {

    data class State(
        val phone: String = "+213",
        val code: String = "",
        val codeSent: Boolean = false,
        val busy: Boolean = false,
        val error: String? = null,
        val status: String? = null,
        val signedIn: Boolean = false,
        /** Only set by a development server without an SMS provider. */
        val devCode: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun onPhoneChange(value: String) {
        // Digits and one leading plus only: the server rejects anything else.
        _state.value = _state.value.copy(
            phone = value.filterIndexed { i, c -> c.isDigit() || (i == 0 && c == '+') }.take(16),
            error = null,
        )
    }

    fun onCodeChange(value: String) {
        _state.value = _state.value.copy(code = value.filter { it.isDigit() }.take(6), error = null)
    }

    fun requestCode() {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, error = null)
            when (val r = safeApiCall { apiClient.requestPhoneCode(PhoneOtpRequest(_state.value.phone)) }) {
                is Result.Success -> {
                    val body = r.data.body()
                    _state.value = _state.value.copy(
                        busy = false,
                        codeSent = true,
                        devCode = body?.devCode,
                        status = if (body?.sent == true) {
                            "Code sent. Check your messages."
                        } else {
                            "Code ready — this server has no SMS provider."
                        },
                    )
                }
                is Result.Error -> _state.value = _state.value.copy(
                    busy = false,
                    error = r.message ?: "Could not send the code",
                )
                else -> Unit
            }
        }
    }

    fun verifyCode() {
        if (_state.value.busy) return
        val state = _state.value
        if (state.code.length != 6) {
            _state.value = state.copy(error = "Enter the six-digit code")
            return
        }
        viewModelScope.launch {
            _state.value = state.copy(busy = true, error = null)
            when (
                val r = safeApiCall {
                    apiClient.verifyPhoneCode(PhoneOtpVerifyRequest(state.phone, state.code))
                }
            ) {
                is Result.Success -> {
                    val body = r.data.body()
                    if (body == null || body.accessToken.isBlank()) {
                        _state.value = _state.value.copy(busy = false, error = "Sign-in failed")
                        return@launch
                    }
                    tokenManager.saveTokens(
                        accessToken = body.accessToken,
                        refreshToken = body.refreshToken,
                    )
                    _state.value = _state.value.copy(busy = false, signedIn = true)
                }
                is Result.Error -> _state.value = _state.value.copy(
                    busy = false,
                    error = r.message ?: "Wrong or expired code",
                )
                else -> Unit
            }
        }
    }
}

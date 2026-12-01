@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.holocall.auth.presentation.forgot

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import com.holocall.design.theme.HolocallColors
import com.holocall.network.data.model.ForgotPasswordRequest
import com.holocall.network.data.model.ResetPasswordRequest
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ForgotUiState(
    val step: Int = 1, // 1 = email, 2 = code+new password, 3 = done
    val loading: Boolean = false,
    val error: String? = null,
    val info: String? = null, // e.g. "code sent via push"
    val email: String = "",
)

@HiltViewModel
class ForgotPasswordViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
) : ViewModel() {

    private val _state = MutableStateFlow(ForgotUiState())
    val state: StateFlow<ForgotUiState> = _state.asStateFlow()

    fun requestCode(email: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            when (val result = safeApiCall {
                apiClient.forgotPassword(ForgotPasswordRequest(email = email.trim()))
            }) {
                is Result.Success -> {
                    val body = result.data.body()
                    val sent = body?.sent == true
                    val via = body?.via
                    if (sent) {
                        _state.value = _state.value.copy(
                            loading = false,
                            step = 2,
                            email = email.trim(),
                            info = when (via) {
                                "push" -> "تم إرسال الرمز كإشعار داخل التطبيق على أجهزة هذا الحساب / Code sent as an in-app notification"
                                else -> "أدخل الرمز المرسل / Enter the code you received"
                            },
                        )
                    } else {
                        _state.value = _state.value.copy(
                            loading = false,
                            error = "لا توجد قناة توصيل — أضف SMTP على الخادم / No delivery channel configured",
                        )
                    }
                }
                is Result.Error -> {
                    _state.value = _state.value.copy(
                        loading = false,
                        error = result.message ?: "Network error — try again",
                    )
                }
                else -> {}
            }
        }
    }

    fun reset(email: String, code: String, newPassword: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            when (val result = safeApiCall {
                apiClient.resetPassword(
                    ResetPasswordRequest(email = email.trim(), code = code.trim(), newPassword = newPassword),
                )
            }) {
                is Result.Success -> {
                    if (result.data.isSuccessful) {
                        _state.value = _state.value.copy(loading = false, step = 3, error = null)
                    } else {
                        val err = result.data.errorBody()?.string()
                        val msg = when {
                            err?.contains("Invalid or expired", ignoreCase = true) == true ->
                                "الرمز غير صحيح أو منتهي / Invalid or expired code"
                            err?.contains("uppercase", ignoreCase = true) == true ->
                                "كلمة المرور: 8 أحرف مع حرف كبير وصغير ورقم / Password needs 8+ chars, upper+lower+digit"
                            else -> "Failed (HTTP ${result.data.code()})"
                        }
                        _state.value = _state.value.copy(loading = false, error = msg)
                    }
                }
                is Result.Error -> {
                    _state.value = _state.value.copy(loading = false, error = result.message ?: "Network error")
                }
                else -> {}
            }
        }
    }
}

/**
 * Password recovery — three steps: email → 6-digit code + new password → done.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForgotPasswordScreen(
    onBack: () -> Unit,
    onDone: () -> Unit,
    viewModel: ForgotPasswordViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reset Password", color = HolocallColors.TextPrimary) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = HolocallColors.TextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = HolocallColors.PrimaryBackground,
                ),
            )
        },
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(horizontal = 24.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(24.dp))
            Icon(
                when (state.step) { 1 -> Icons.Default.Email; 2 -> Icons.Default.Password; else -> Icons.Default.CheckCircle },
                null,
                tint = HolocallColors.PrimaryBlue,
                modifier = Modifier.size(52.dp),
            )
            Spacer(Modifier.height(12.dp))

            when (state.step) {
                1 -> {
                    Text(
                        "Enter your account email — we'll send a 6-digit code",
                        color = HolocallColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))
                    var email by remember { mutableStateOf("") }
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("Email") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = HolocallColors.PrimaryBlue,
                            unfocusedBorderColor = HolocallColors.Divider,
                        ),
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { viewModel.requestCode(email) },
                        enabled = email.contains("@") && !state.loading,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = HolocallColors.PrimaryBlue),
                    ) {
                        if (state.loading) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = HolocallColors.TextPrimary)
                        } else {
                            Text("Send Code")
                        }
                    }
                }
                2 -> {
                    state.info?.let {
                        Text(it, color = HolocallColors.TextSecondary, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(10.dp))
                    }
                    Text("Sent to: ${state.email}", color = HolocallColors.TextSecondary, fontSize = 13.sp)
                    Spacer(Modifier.height(16.dp))
                    var code by remember { mutableStateOf("") }
                    var newPass by remember { mutableStateOf("") }
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it.filter { c -> c.isDigit() }.take(6) },
                        label = { Text("6-digit code") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = HolocallColors.PrimaryBlue,
                            unfocusedBorderColor = HolocallColors.Divider,
                        ),
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = newPass,
                        onValueChange = { newPass = it },
                        label = { Text("New password (8+ chars, Aa1)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = HolocallColors.PrimaryBlue,
                            unfocusedBorderColor = HolocallColors.Divider,
                        ),
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { viewModel.reset(state.email, code, newPass) },
                        enabled = code.length == 6 &&
                            newPass.length >= 8 &&
                            newPass.any { it.isUpperCase() } &&
                            newPass.any { it.isLowerCase() } &&
                            newPass.any { it.isDigit() } &&
                            !state.loading,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = HolocallColors.PrimaryBlue),
                    ) {
                        if (state.loading) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = HolocallColors.TextPrimary)
                        } else {
                            Text("Set New Password")
                        }
                    }
                }
                else -> {
                    Icon(Icons.Default.CheckCircle, null, tint = HolocallColors.Success, modifier = Modifier.size(56.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "تم تغيير كلمة المرور بنجاح!\nPassword changed successfully",
                        color = HolocallColors.TextPrimary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = onDone,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = HolocallColors.PrimaryBlue),
                    ) { Text("Back to Sign In") }
                }
            }

            state.error?.let { err ->
                Spacer(Modifier.height(12.dp))
                Text(err, color = HolocallColors.Error, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

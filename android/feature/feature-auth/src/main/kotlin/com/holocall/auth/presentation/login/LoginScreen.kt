package com.holocall.auth.presentation.login

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.holocall.design.theme.HolocallColors
import com.holocall.design.theme.HolocallPrimaryButton

/**
 * Login Screen - HOLOCALL
 *
 * Dark themed login with email and password fields.
 * Supports error display and loading state.
 */
@Composable
fun LoginScreen(
    onLoginSuccess: () -> Unit,
    onNavigateToRegister: () -> Unit,
    onForgotPassword: () -> Unit,
    onPhoneLogin: () -> Unit = {},
    viewModel: LoginViewModel? = null,
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val focusManager = LocalFocusManager.current

    LaunchedEffect(Unit) {
        viewModel?.loginResult?.collect { result ->
            when (result) {
                is LoginResult.Success -> onLoginSuccess()
                is LoginResult.Error -> {
                    errorMessage = result.message
                    isLoading = false
                }
                LoginResult.Loading -> isLoading = true
                LoginResult.Idle -> {}
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(modifier = Modifier.weight(0.16f))

        // Logo / App Name
        Text(
            text = "HOLOCALL",
            style = MaterialTheme.typography.headlineLarge,
            color = HolocallColors.PrimaryBlue,
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "See the person. Feel the presence.",
            style = MaterialTheme.typography.bodyMedium,
            color = HolocallColors.TextSecondary,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.weight(0.10f))

        // Email Field
        OutlinedTextField(
            value = email,
            onValueChange = { email = it; errorMessage = null },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Email") },
            leadingIcon = { Icon(Icons.Default.Email, contentDescription = null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Next,
            ),
            keyboardActions = KeyboardActions(
                onNext = { focusManager.moveFocus(FocusDirection.Down) },
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = HolocallColors.PrimaryBlue,
                unfocusedBorderColor = HolocallColors.Divider,
                focusedLabelColor = HolocallColors.PrimaryBlue,
                cursorColor = HolocallColors.PrimaryBlue,
            ),
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Password Field
        OutlinedTextField(
            value = password,
            onValueChange = { password = it; errorMessage = null },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Password") },
            leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
            trailingIcon = {
                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                        imageVector = if (passwordVisible) Icons.Default.VisibilityOff
                            else Icons.Default.Visibility,
                        contentDescription = if (passwordVisible) "Hide password" else "Show password",
                        tint = HolocallColors.TextSecondary,
                    )
                }
            },
            singleLine = true,
            visualTransformation = if (passwordVisible) VisualTransformation.None
                else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(
                onDone = {
                    focusManager.clearFocus()
                    viewModel?.login(email, password)
                },
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = HolocallColors.PrimaryBlue,
                unfocusedBorderColor = HolocallColors.Divider,
                focusedLabelColor = HolocallColors.PrimaryBlue,
                cursorColor = HolocallColors.PrimaryBlue,
            ),
        )

        // Error message
        if (errorMessage != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = errorMessage!!,
                color = HolocallColors.Error,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Forgot Password / phone sign-in
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(onClick = onPhoneLogin) {
                Text("Use my number", color = HolocallColors.PrimaryBlue)
            }
            TextButton(onClick = onForgotPassword) {
                Text("Forgot Password?", color = HolocallColors.PrimaryBlue)
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Login Button
        HolocallPrimaryButton(
            text = "Sign In",
            onClick = {
                focusManager.clearFocus()
                viewModel?.login(email, password)
            },
            enabled = email.isNotBlank() && password.length >= 8,
            isLoading = isLoading,
        )

        Spacer(modifier = Modifier.weight(0.10f))

        // OR divider (Instagram-style)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            androidx.compose.material3.HorizontalDivider(
                modifier = Modifier.weight(1f),
                color = HolocallColors.Divider,
            )
            Text(
                text = "  OR  ",
                style = MaterialTheme.typography.labelMedium,
                color = HolocallColors.TextSecondary,
            )
            androidx.compose.material3.HorizontalDivider(
                modifier = Modifier.weight(1f),
                color = HolocallColors.Divider,
            )
        }

        Spacer(modifier = Modifier.weight(0.16f))

        // Register link
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(bottom = 24.dp),
        ) {
            Text(
                text = "Don't have an account? ",
                color = HolocallColors.TextSecondary,
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = onNavigateToRegister) {
                Text(
                    text = "Create Account",
                    color = HolocallColors.PrimaryBlue,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

sealed class LoginResult {
    data object Idle : LoginResult()
    data object Loading : LoginResult()
    data object Success : LoginResult()
    data class Error(val message: String) : LoginResult()
}

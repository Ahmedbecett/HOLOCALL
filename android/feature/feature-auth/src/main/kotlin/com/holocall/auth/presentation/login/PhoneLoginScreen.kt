package com.holocall.auth.presentation.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.holocall.design.components.HolocallPrimaryButton
import com.holocall.design.theme.HolocallColors

/** "Continue with your number" — Messenger's phone sign-in, on our own backend. */
@Composable
fun PhoneLoginScreen(
    onSignedIn: () -> Unit,
    onBack: () -> Unit,
    viewModel: PhoneLoginViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.signedIn) {
        if (state.signedIn) onSignedIn()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Continue with your number", style = MaterialTheme.typography.headlineMedium, color = HolocallColors.TextPrimary)
        Spacer(Modifier.height(8.dp))
        Text(
            "We will send a six-digit code. The number is only used to sign you in.",
            color = HolocallColors.TextSecondary,
        )
        Spacer(Modifier.height(24.dp))

        OutlinedTextField(
            value = state.phone,
            onValueChange = viewModel::onPhoneChange,
            label = { Text("Phone number (e.g. +213555012345)") },
            singleLine = true,
            enabled = !state.codeSent,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth(),
        )

        if (state.codeSent) {
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = state.code,
                onValueChange = viewModel::onCodeChange,
                label = { Text("Six-digit code") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        state.status?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = HolocallColors.TextSecondary)
        }
        state.devCode?.let { code ->
            Spacer(Modifier.height(4.dp))
            Text("Development code: $code", color = HolocallColors.Warning)
        }
        state.error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = HolocallColors.Error)
        }

        Spacer(Modifier.height(24.dp))
        HolocallPrimaryButton(
            text = if (state.codeSent) "Verify" else "Send code",
            onClick = { if (state.codeSent) viewModel.verifyCode() else viewModel.requestCode() },
            enabled = !state.busy,
            isLoading = state.busy,
            modifier = Modifier.fillMaxWidth(),
        )
        if (state.codeSent) {
            TextButton(onClick = viewModel::requestCode, enabled = !state.busy) {
                Text("Send a new code", color = HolocallColors.PrimaryBlue)
            }
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Back to email sign-in", color = HolocallColors.TextSecondary)
        }
    }
}

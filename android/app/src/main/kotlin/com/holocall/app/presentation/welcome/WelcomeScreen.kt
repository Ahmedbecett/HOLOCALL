package com.holocall.app.presentation.welcome

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.holocall.design.theme.HolocallColors
import com.holocall.design.theme.HolocallPrimaryButton
import com.holocall.design.theme.HolocallSecondaryButton

/**
 * Welcome Screen - First screen for new users.
 * Shows app introduction with login and register buttons.
 */
@Composable
fun WelcomeScreen(
    onLogin: () -> Unit,
    onRegister: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        HolocallColors.PrimaryBackground,
                        HolocallColors.SecondaryBackground,
                        HolocallColors.PrimaryBackground,
                    ),
                ),
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.weight(1f))

            // Logo placeholder
            Box(
                modifier = Modifier.size(150.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "H",
                    style = MaterialTheme.typography.displayLarge,
                    fontWeight = FontWeight.Bold,
                    color = HolocallColors.PrimaryBlue,
                )
            }

            Spacer(modifier = Modifier.height(32.dp))

            // App name
            Text(
                text = "HOLOCALL",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = HolocallColors.TextPrimary,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Tagline
            Text(
                text = "See the person. Feel the presence.",
                style = MaterialTheme.typography.bodyLarge,
                color = HolocallColors.TextSecondary,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Description
            Text(
                text = "Connect with realistic 3D digital humans. Make calls where you see the person's avatar as if they're standing in front of you.",
                style = MaterialTheme.typography.bodyMedium,
                color = HolocallColors.TextSecondary,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.weight(1f))

            // Language selector (simplified)
            Text(
                text = "🌍 English | العربية | Français",
                style = MaterialTheme.typography.labelMedium,
                color = HolocallColors.TextSecondary,
                modifier = Modifier.padding(bottom = 24.dp),
            )

            // Action buttons
            HolocallPrimaryButton(
                text = "Create Account",
                onClick = onRegister,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(12.dp))

            HolocallSecondaryButton(
                text = "Sign In",
                onClick = onLogin,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

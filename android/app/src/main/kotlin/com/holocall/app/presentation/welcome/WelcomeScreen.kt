package com.holocall.app.presentation.welcome

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Skip (per design ref, top-end)
        Text(
            text = "Skip",
            color = HolocallColors.TextSecondary,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 16.dp, end = 24.dp)
                .clickable { onLogin() },
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.weight(1f))

            // Glowing app logo (same art as the splash screen)
            Box(contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(220.dp)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    HolocallColors.PrimaryBlue.copy(alpha = 0.25f),
                                    androidx.compose.ui.graphics.Color.Transparent,
                                ),
                            ),
                            shape = androidx.compose.foundation.shape.CircleShape,
                        ),
                )
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(
                        com.holocall.app.R.drawable.splash_logo,
                    ),
                    contentDescription = "HOLOCALL logo",
                    modifier = Modifier.size(150.dp),
                )
            }

            Spacer(modifier = Modifier.height(32.dp))

            // App name
            Text(
                text = "Welcome to HOLOCALL",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = HolocallColors.TextPrimary,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Tagline (per design ref)
            Text(
                text = "3D Calls • Real Presence",
                style = MaterialTheme.typography.titleMedium,
                color = HolocallColors.PrimaryBlue,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "More than a call... A real hologram connection",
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

            // Action buttons (language follows the phone; default English)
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

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Don't have an account? Sign Up",
                color = HolocallColors.TextSecondary,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.clickable { onRegister() },
            )

            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

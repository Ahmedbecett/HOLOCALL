package com.holocall.app.presentation.splash

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.holocall.design.theme.HolocallColors
import kotlinx.coroutines.delay

/**
 * Splash Screen - First screen shown when app launches.
 * Shows HOLOCALL logo with light animation effect.
 */
@Composable
fun SplashScreen(
    onNavigateToWelcome: () -> Unit,
    onNavigateToHome: () -> Unit,
    checkSession: suspend () -> Boolean,
) {
    val infiniteTransition = rememberInfiniteTransition()
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.5f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = EaseInOut),
            repeatMode = RepeatMode.Reverse,
        ),
    )

    LaunchedEffect(Unit) {
        delay(2000) // Show splash for 2 seconds
        val hasSession = checkSession()
        if (hasSession) {
            onNavigateToHome()
        } else {
            onNavigateToWelcome()
        }
    }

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
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Logo placeholder (will be replaced with actual logo)
            Box(
                modifier = Modifier
                    .size(120.dp)
                    .alpha(alpha),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "H",
                    fontSize = 60.sp,
                    fontWeight = FontWeight.Bold,
                    color = HolocallColors.PrimaryBlue,
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            // App name
            Text(
                text = "HOLOCALL",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = HolocallColors.PrimaryBlue,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Tagline
            Text(
                text = "See the person. Feel the presence.",
                style = MaterialTheme.typography.bodyMedium,
                color = HolocallColors.TextSecondary,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(48.dp))

            // Loading indicator
            CircularProgressIndicator(
                color = HolocallColors.PrimaryBlue,
                strokeWidth = 3.dp,
            )
        }
    }
}

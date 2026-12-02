package com.holocall.app.presentation.splash

import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.holocall.app.BuildConfig
import com.holocall.app.R
import com.holocall.design.theme.HolocallColors
import kotlinx.coroutines.delay

/**
 * Splash Screen (v1.1.0 redesign, per the product concept):
 *  - glowing HOLOCALL hologram logo (the launcher concept icon)
 *  - "Welcome to HOLOCALL" with a soft neon glow
 *  - app version pinned at the bottom
 *  - short (~0.9s): the app must feel FAST
 */
@Composable
fun SplashScreen(
    onNavigateToWelcome: () -> Unit,
    onNavigateToHome: () -> Unit,
    checkSession: suspend () -> Boolean,
) {
    val pulse = rememberInfiniteTransition()
    val glowAlpha by pulse.animateFloat(
        initialValue = 0.55f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = EaseInOut),
            repeatMode = RepeatMode.Reverse,
        ),
    )
    val glowSize by pulse.animateFloat(
        initialValue = 138f,
        targetValue = 154f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = EaseInOut),
            repeatMode = RepeatMode.Reverse,
        ),
    )

    LaunchedEffect(Unit) {
        delay(900) // FAST boot; session check below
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
            // Glowing hologram logo
            Box(
                modifier = Modifier.size(glowSize.dp),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(id = R.drawable.splash_logo),
                    contentDescription = "HOLOCALL logo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(glowAlpha),
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "Welcome to HOLOCALL",
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    shadow = Shadow(
                        color = HolocallColors.PrimaryBlue.copy(alpha = glowAlpha),
                        blurRadius = 24f,
                    ),
                ),
                textAlign = TextAlign.Center,
                modifier = Modifier.alpha(glowAlpha),
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "See the person. Feel the presence.",
                style = MaterialTheme.typography.bodyMedium,
                color = HolocallColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
            Text(
                "3D Calls • Real Presence",
                color = HolocallColors.PrimaryBlue,
                style = MaterialTheme.typography.titleSmall,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "More than a call...\nA real hologram connection",
                color = HolocallColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(18.dp))
            androidx.compose.material3.CircularProgressIndicator(
                modifier = Modifier.size(26.dp),
                strokeWidth = 2.dp,
                color = HolocallColors.PrimaryBlue,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "Loading...",
                color = HolocallColors.TextSecondary,
                style = MaterialTheme.typography.labelSmall,
            )
        }

        // Version number — bottom center
Text(
            text = "v${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.labelMedium,
            color = HolocallColors.TextSecondary.copy(alpha = 0.7f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 28.dp),
        )
    }
}

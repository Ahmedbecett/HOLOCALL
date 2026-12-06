package com.holocall.app.presentation.splash

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.holocall.app.BuildConfig
import com.holocall.app.presentation.common.HologramHeroImage
import com.holocall.design.theme.HolocallColors
import kotlinx.coroutines.delay

/** Fast, image-led splash that mirrors the HOLOCALL concept without a large bitmap. */
@Composable
fun SplashScreen(
    onNavigateToWelcome: () -> Unit,
    onNavigateToHome: () -> Unit,
    checkSession: suspend () -> Boolean,
) {
    var retryAttempt by remember { mutableIntStateOf(0) }
    var sessionCheckFailed by remember { mutableStateOf(false) }

    LaunchedEffect(retryAttempt) {
        sessionCheckFailed = false
        // Do not treat a storage/read failure as a logged-out user: that can
        // silently discard the expected auto-login path. Retry instead.
        val sessionResult = runCatching { checkSession() }
        if (sessionResult.isSuccess) {
            delay(220)
            if (sessionResult.getOrThrow()) onNavigateToHome() else onNavigateToWelcome()
        } else {
            sessionCheckFailed = true
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF030817), Color(0xFF07122C), HolocallColors.PrimaryBackground),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 24.dp),
        ) {
            HologramHeroImage(
                Modifier
                    .fillMaxWidth()
                    .height(190.dp),
            )
            Spacer(Modifier.height(18.dp))
            Text(
                text = "HOLOCALL",
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontSize = 34.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.5.sp,
                ),
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "3D Calls • Real Presence",
                style = MaterialTheme.typography.titleMedium,
                color = Color(0xFF9EDCFF),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(42.dp))
            if (sessionCheckFailed) {
                Text(
                    "Couldn't verify your session. Your account is safe; please try again.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFFFD6A5),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = { retryAttempt++ }) {
                    Text("Try again")
                }
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    color = HolocallColors.PrimaryBlue,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.height(8.dp))
                Text("Loading…", style = MaterialTheme.typography.labelMedium, color = HolocallColors.TextSecondary)
            }
        }

        Text(
            text = "More than a call. A real presence.",
            style = MaterialTheme.typography.labelMedium,
            color = HolocallColors.TextSecondary.copy(alpha = 0.78f),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 42.dp),
        )
        Text(
            text = "v${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.labelSmall,
            color = HolocallColors.TextSecondary.copy(alpha = 0.45f),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp),
        )
    }
}

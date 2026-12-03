package com.holocall.app.presentation.welcome

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.holocall.design.components.HoloBrandMark
import com.holocall.design.theme.HolocallColors

/** First-run welcome, rebuilt around the dark neon identity in the supplied reference. */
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
                    listOf(Color(0xFF040817), Color(0xFF0B1230), HolocallColors.PrimaryBackground),
                ),
            )
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF153C93).copy(alpha = 0.34f), Color.Transparent),
                    radius = 620f,
                ),
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Text(
            text = "Skip",
            color = HolocallColors.TextSecondary,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 12.dp, end = 22.dp)
                .clickable(onClick = onLogin),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(30.dp))
            HoloBrandMark(Modifier.size(126.dp))
            Spacer(Modifier.height(4.dp))
            Text(
                "HOLOCALL",
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontSize = 30.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.2.sp,
                ),
                color = Color.White,
            )
            Spacer(Modifier.height(4.dp))
            Text("Connect in 3D", color = Color(0xFFB7C9FF), style = MaterialTheme.typography.bodyMedium)

            Spacer(Modifier.height(28.dp))
            Box(contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(104.dp)
                        .background(
                            Brush.radialGradient(
                                listOf(HolocallColors.PrimaryBlue.copy(alpha = 0.38f), Color.Transparent),
                            ),
                            CircleShape,
                        ),
                )
                Surface(
                    modifier = Modifier.size(84.dp),
                    shape = CircleShape,
                    color = Color(0xFF102450),
                    border = androidx.compose.foundation.BorderStroke(1.dp, HolocallColors.PrimaryBlue.copy(alpha = 0.55f)),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Person, null, tint = HolocallColors.PrimaryBlue, modifier = Modifier.size(48.dp))
                    }
                }
                Surface(
                    modifier = Modifier.align(Alignment.BottomEnd).size(28.dp),
                    shape = CircleShape,
                    color = HolocallColors.PrimaryBlue,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.CameraAlt, "Profile photo", tint = Color.White, modifier = Modifier.size(15.dp))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("Your presence, your way", color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Meet face to face, even from far away.", color = HolocallColors.TextSecondary, style = MaterialTheme.typography.bodySmall)

            Spacer(Modifier.height(24.dp))
            WelcomeFeatureCard(
                icon = Icons.Default.ViewInAr,
                title = "3D Avatar",
                subtitle = "Create your own digital presence",
            )
            Spacer(Modifier.height(10.dp))
            WelcomeFeatureCard(
                icon = Icons.Default.People,
                title = "Friends & Chats",
                subtitle = "Find friends and stay close",
            )

            Spacer(Modifier.height(22.dp))
            Button(
                onClick = onLogin,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(Brush.horizontalGradient(listOf(HolocallColors.PrimaryBlue, HolocallColors.PrimaryPurple))),
                shape = RoundedCornerShape(28.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color.White),
            ) {
                Text("Login", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Don't have an account? ", color = HolocallColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                Text(
                    "Sign Up",
                    color = Color(0xFF66BFFF),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable(onClick = onRegister),
                )
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun WelcomeFeatureCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF111A34).copy(alpha = 0.94f),
        border = androidx.compose.foundation.BorderStroke(1.dp, HolocallColors.PrimaryBlue.copy(alpha = 0.38f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 15.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(HolocallColors.PrimaryBlue.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = Color(0xFF5CCBFF), modifier = Modifier.size(23.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = Color.White, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = HolocallColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.Default.ChevronRight, null, tint = HolocallColors.TextSecondary)
        }
    }
}

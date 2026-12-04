package com.holocall.calls.presentation

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.holocall.avatar.HologramAvatar
import com.holocall.avatar.ViewMode
import com.holocall.calls.data.IncomingCallData
import com.holocall.design.theme.HolocallColors

/**
 * Incoming Call Screen - Full screen incoming call UI with 3D avatar.
 *
 * This is the most important screen in HOLOCALL.
 * When a user calls another user, the receiver sees the caller's
 * 3D digital avatar on screen with ambient lighting effects.
 *
 * The avatar should be loaded from cache or a low-quality version
 * should be shown first, while the full model loads.
 */
@Composable
fun IncomingCallScreen(
    callData: IncomingCallData,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onMuteRingtone: () -> Unit,
    accepting: Boolean = false,
    declining: Boolean = false,
    errorMessage: String? = null,
) {
    // Animated glow effect
    val infiniteTransition = rememberInfiniteTransition()
    val glowAlpha by infiniteTransition.animateFloat(
        initialValue = 0.2f,
        targetValue = 0.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = EaseInOut),
            repeatMode = RepeatMode.Reverse,
        ),
    )

    Box(
        modifier = Modifier.fillMaxSize(),
    ) {
        // The caller's hologram IS the background (concept-style incoming
        // call): full-screen GL scene — projection base, light cone, rising
        // particles. Falls back to the procedural humanoid when no avatar.
        com.holocall.avatar.HologramAvatar(
            modelUrl = callData.remoteAvatarUrl,
            modifier = Modifier.fillMaxSize(),
            speaking = false,
            viewMode = com.holocall.avatar.ViewMode.FULL_BODY,
            backgroundStyle = 0,
        )

        // Ambient glow behind the info panel
        Box(
            modifier = Modifier
                .size(300.dp)
                .align(Alignment.Center)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            HolocallColors.PrimaryBlue.copy(alpha = glowAlpha),
                            HolocallColors.PrimaryPurple.copy(alpha = glowAlpha * 0.5f),
                            HolocallColors.PrimaryBackground,
                        ),
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Top: Call type badge
            Spacer(modifier = Modifier.height(60.dp))

            Surface(
                shape = MaterialTheme.shapes.small,
                color = HolocallColors.PrimaryBlue.copy(alpha = 0.2f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Default.VideoCall,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = HolocallColors.PrimaryBlue,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = callData.callType,
                        style = MaterialTheme.typography.labelMedium,
                        color = HolocallColors.PrimaryBlue,
                    )
                }
            }

            Spacer(modifier = Modifier.height(40.dp))

            // 3D Avatar placeholder (will be replaced with actual 3D view)
            Surface(
                modifier = Modifier.size(200.dp),
                shape = MaterialTheme.shapes.medium,
                color = HolocallColors.PrimaryBlue.copy(alpha = 0.15f),
                shadowElevation = 20.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.Person,
                            contentDescription = null,
                            modifier = Modifier.size(80.dp),
                            tint = HolocallColors.PrimaryBlue.copy(alpha = 0.6f),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "3D Avatar",
                            style = MaterialTheme.typography.labelSmall,
                            color = HolocallColors.TextSecondary,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))

            // Caller name
            Text(
                text = callData.callerName,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = HolocallColors.TextPrimary,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Incoming ${callData.callType.lowercase()} call",
                style = MaterialTheme.typography.bodyMedium,
                color = HolocallColors.TextSecondary,
            )

            errorMessage?.let { message ->
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = HolocallColors.Error,
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            // Call action buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 60.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                // Mute button
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    FilledIconButton(
                        onClick = onMuteRingtone,
                        modifier = Modifier.size(56.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = HolocallColors.SurfaceCard,
                        ),
                    ) {
                        Icon(
                            Icons.Default.VolumeOff,
                            contentDescription = "Mute Ringtone",
                            tint = HolocallColors.TextPrimary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Mute", style = MaterialTheme.typography.labelSmall, color = HolocallColors.TextSecondary)
                }

                // Decline button
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    FilledIconButton(
                        onClick = onDecline,
                        enabled = !accepting && !declining,
                        modifier = Modifier.size(64.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = HolocallColors.Error,
                        ),
                    ) {
                        if (declining) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp,
                                color = HolocallColors.TextPrimary,
                            )
                        } else {
                            Icon(
                                Icons.Default.CallEnd,
                                contentDescription = "Decline",
                                tint = HolocallColors.TextPrimary,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        if (declining) "Ending…" else "Decline",
                        style = MaterialTheme.typography.labelSmall,
                        color = HolocallColors.TextSecondary,
                    )
                }

                // Accept button
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    FilledIconButton(
                        onClick = onAccept,
                        enabled = !accepting && !declining,
                        modifier = Modifier.size(64.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = HolocallColors.Success,
                        ),
                    ) {
                        if (accepting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp,
                                color = HolocallColors.TextPrimary,
                            )
                        } else {
                            Icon(
                                Icons.Default.Call,
                                contentDescription = "Accept",
                                tint = HolocallColors.TextPrimary,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        if (accepting) "Connecting…" else "Accept",
                        style = MaterialTheme.typography.labelSmall,
                        color = HolocallColors.TextSecondary,
                    )
                }
            }
        }
    }
}

package com.holocall.calls.presentation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.holocall.calls.data.ActiveCallData
import com.holocall.design.theme.HolocallColors

/**
 * Active Call Screen - The core 3D holographic call experience.
 *
 * Shows the caller's 3D digital avatar in the center of the screen.
 * User can change camera angle, view mode, background, and access
 * call controls.
 *
 * Key principle: If 3D avatar fails to load, the call continues
 * with audio only - never show a broken experience.
 */
@Composable
fun ActiveCallScreen(
    callData: ActiveCallData,
    onToggleMic: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleCamera: () -> Unit,
    onSwitchCamera: () -> Unit,
    onEndCall: () -> Unit,
    onChangeAngle: () -> Unit,
    onChangeBackground: () -> Unit,
    onOpenChat: () -> Unit,
    avatarRenderer: com.holocall.avatar.AvatarEngine? = null,
) {
    var showControls by remember { mutableStateOf(true) }
    var isMicOn by remember { mutableStateOf(true) }
    var isSpeakerOn by remember { mutableStateOf(true) }
    var isCameraOn by remember { mutableStateOf(true) }
    var callDuration by remember { mutableStateOf(0L) }
    var viewMode by remember { mutableStateOf("Half Body") }

    // Call timer
    LaunchedEffect(callData) {
        while (true) {
            kotlinx.coroutines.delay(1000)
            callDuration++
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
            )
            .pointerInput(Unit) {
                detectTapGestures {
                    showControls = !showControls
                }
            },
    ) {
        // 3D Avatar Area (center of screen)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 120.dp),
            contentAlignment = Alignment.Center,
        ) {
            // Ambient glow effect
            Box(
                modifier = Modifier
                    .size(350.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                HolocallColors.PrimaryBlue.copy(alpha = 0.15f),
                                HolocallColors.PrimaryPurple.copy(alpha = 0.08f),
                                HolocallColors.PrimaryBackground,
                            ),
                        ),
                    ),
            )

            // Avatar display area
            // In production, this would be replaced with:
            // - Unity view (Unity as a Library)
            // - Or 3D model viewer with GLB rendering
            Card(
                modifier = Modifier.size(250.dp),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = HolocallColors.SurfaceCard.copy(alpha = 0.5f),
                ),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.Person,
                            contentDescription = "3D Avatar",
                            modifier = Modifier.size(100.dp),
                            tint = HolocallColors.PrimaryBlue.copy(alpha = 0.4f),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "3D Avatar",
                            style = MaterialTheme.typography.labelMedium,
                            color = HolocallColors.TextSecondary,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = viewMode,
                            style = MaterialTheme.typography.labelSmall,
                            color = HolocallColors.TextSecondary.copy(alpha = 0.7f),
                        )
                    }
                }
            }
        }

        // Top bar: Caller info + HD badge
        AnimatedVisibility(
            visible = showControls,
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(HolocallColors.PrimaryBackground.copy(alpha = 0.8f)),
            ) {
                Spacer(modifier = Modifier.height(40.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Caller info
                    Column {
                        Text(
                            text = callData.contactName,
                            style = MaterialTheme.typography.titleMedium,
                            color = HolocallColors.TextPrimary,
                        )
                        Text(
                            text = formatDuration(callDuration),
                            style = MaterialTheme.typography.bodySmall,
                            color = HolocallColors.TextSecondary,
                        )
                    }

                    // Call type badge
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = HolocallColors.PrimaryBlue.copy(alpha = 0.2f),
                        ) {
                            Text(
                                text = "HD",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = HolocallColors.PrimaryBlue,
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }

        // Bottom: Call controls
        AnimatedVisibility(
            visible = showControls,
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(HolocallColors.PrimaryBackground.copy(alpha = 0.9f)),
            ) {
                // Additional controls row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    ControlButton(
                        icon = Icons.Default.Videocam,
                        label = "Camera",
                        isActive = isCameraOn,
                        onClick = {
                            isCameraOn = !isCameraOn
                            onToggleCamera()
                        },
                    )
                    ControlButton(
                        icon = Icons.Default.ViewInAr,
                        label = "Angle",
                        onClick = onChangeAngle,
                    )
                    ControlButton(
                        icon = Icons.Default.Wallpaper,
                        label = "Background",
                        onClick = onChangeBackground,
                    )
                    ControlButton(
                        icon = Icons.Default.Chat,
                        label = "Chat",
                        onClick = onOpenChat,
                    )
                }

                // Main controls row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    ControlButton(
                        icon = if (isMicOn) Icons.Default.Mic else Icons.Default.MicOff,
                        label = if (isMicOn) "Mic" else "Muted",
                        isActive = isMicOn,
                        onClick = {
                            isMicOn = !isMicOn
                            onToggleMic()
                        },
                    )

                    ControlButton(
                        icon = Icons.Default.VolumeUp,
                        label = "Speaker",
                        isActive = isSpeakerOn,
                        onClick = {
                            isSpeakerOn = !isSpeakerOn
                            onToggleSpeaker()
                        },
                    )

                    // End call button (large, red)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        FilledIconButton(
                            onClick = onEndCall,
                            modifier = Modifier.size(64.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = HolocallColors.Error,
                            ),
                        ) {
                            Icon(
                                Icons.Default.CallEnd,
                                contentDescription = "End Call",
                                tint = HolocallColors.TextPrimary,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("End", style = MaterialTheme.typography.labelSmall, color = HolocallColors.TextSecondary)
                    }

                    ControlButton(
                        icon = Icons.Default.Cameraswitch,
                        label = "Switch",
                        onClick = onSwitchCamera,
                    )

                    ControlButton(
                        icon = Icons.Default.MoreHoriz,
                        label = "More",
                        onClick = { /* Show more options */ },
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun ControlButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    isActive: Boolean = false,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledIconButton(
            onClick = onClick,
            modifier = Modifier.size(48.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = if (isActive) HolocallColors.PrimaryBlue
                    else HolocallColors.SurfaceCard,
            ),
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (isActive) HolocallColors.TextPrimary
                    else HolocallColors.TextSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = if (isActive) HolocallColors.PrimaryBlue else HolocallColors.TextSecondary,
        )
    }
}

private fun formatDuration(seconds: Long): String {
    val mins = seconds / 60
    val secs = seconds % 60
    return String.format("%02d:%02d", mins, secs)
}

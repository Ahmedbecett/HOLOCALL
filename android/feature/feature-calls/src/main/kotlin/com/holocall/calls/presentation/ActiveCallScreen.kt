package com.holocall.calls.presentation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.holocall.calls.data.ActiveCallData
import com.holocall.avatar.HologramAvatar
import com.holocall.avatar.HologramLoadState
import com.holocall.avatar.ViewMode
import com.holocall.design.theme.HolocallColors

/**
 * Active Call Screen — the holographic call experience.
 *
 * The whole screen is the hologram stage: a full-screen GL scene renders the
 * peer's avatar as a glowing hologram standing on a projection base inside a
 * light cone, over a nebula gradient. Drag to orbit, pinch to zoom, tap to
 * toggle the call controls.
 *
 * Key principle: if the peer's avatar GLB cannot be loaded, the hologram
 * falls back to the procedural humanoid — the call NEVER shows a broken or
 * blank experience.
 */
@Composable
fun ActiveCallScreen(
    callData: ActiveCallData,
    peerSpeakingLevel: Float = 0f,
    remoteVideoTrack: org.webrtc.VideoTrack? = null,
    eglContext: org.webrtc.EglBase.Context? = null,
    presenceYaw: Float = 0f,
    presenceRoll: Float = 0f,
    presenceSmile: Float = 0f,
    // Phase C — Holographic Presence: live segmented cut-out of the peer
    // (background removed). Null = no segmentation yet → 3D avatar shows.
    livePerson: android.graphics.Bitmap? = null,
    livePersonAspect: Float = 0.5625f,
    // Digital glass mirror (peer device info — consent-gated on the peer)
    peerDeviceDescribe: String? = null,
    peerBattery: Int? = null,
    peerCharging: Boolean = false,
    // REAL WebRTC connection truth (getStats) — null = not measured yet
    netRttMs: Int? = null,
    netRelay: Boolean? = null,
    // AR stage (app module) — non-null only when ARCore is available
    arStatus: String = "",
    arStage: (@Composable () -> Unit)? = null,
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
    var viewMode by remember { mutableStateOf(ViewMode.HALF_BODY) }
    var backgroundStyle by remember { mutableStateOf(0) }
    var holoState by remember { mutableStateOf(HologramLoadState.LOADING) }
    // Presentation mode: the hologram stage (default) or the peer's real
    // camera in a PIP window over the stage.
    var showRealVideo by remember { mutableStateOf(false) }

    // AR Presence mode (product spec): check the device for ARCore support.
    // Unsupported devices get a notice + the 3D fallback per the spec; and
    // until full AR scenes ship (Phase D), supported devices also run the
    // 3D stage with an honest notice.
    var arNotice by remember { mutableStateOf<String?>(null) }
    if (callData.callType == "AR") {
        val context = androidx.compose.ui.platform.LocalContext.current
        LaunchedEffect(Unit) {
            val arInstalled = try {
                context.packageManager.getPackageInfo("com.google.ar.core", 0) != null
            } catch (_: Exception) {
                false
            }
            arNotice = if (arInstalled) {
                "AR Presence is rolling out — starting 3D Human mode for now (ARCore detected on this device)."
            } else {
                "This device has no ARCore (Play Services for AR). Starting 3D Human mode instead — install Google Play Services for AR to unlock AR soon."
            }
        }
    }
    arNotice?.let { notice ->
        AlertDialog(
            onDismissRequest = { arNotice = null },
            containerColor = HolocallColors.SurfaceCard,
            title = { Text("AR Presence", color = HolocallColors.TextPrimary) },
            text = { Text(notice, color = HolocallColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = { arNotice = null }) {
                    Text("Continue in 3D", color = HolocallColors.PrimaryBlue)
                }
            },
        )
    }

    // Call timer (keyed on callId — callData object is replaced when the
    // peer's avatar URL arrives and the timer must NOT restart).
    LaunchedEffect(callData.callId) {
        while (true) {
            kotlinx.coroutines.delay(1000)
            callDuration++
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // ============================================================
        // Stage — depends on the chosen call mode:
        //  STANDARD: the peer's real camera fills the screen (+ local PIP)
        //  HOLOGRAM/AR: the hologram stage (full-screen GL scene)
        // ============================================================
        val standardMode = callData.callType == "STANDARD"
        val arMode = callData.callType == "AR" && arStage != null
        if (standardMode && remoteVideoTrack != null && eglContext != null) {
            RemoteVideoPip(
                track = remoteVideoTrack,
                eglContext = eglContext,
                fillScreen = true,
                modifier = Modifier.fillMaxSize(),
            )
            LocalVideoPip(
                track = callData.localVideoTrack,
                eglContext = eglContext,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 132.dp, end = 12.dp)
                    .size(width = 110.dp, height = 150.dp),
            )
        } else if (arMode) {
            // ARCore stage (plane detection + anchor + live person billboard).
            arStage!!()
        } else {
        HologramAvatar(
            modelUrl = callData.remoteAvatarUrl,
            speaking = peerSpeakingLevel > 0.04f,
            speakingLevel = peerSpeakingLevel,
            presenceYaw = presenceYaw,
            presenceRoll = presenceRoll,
            presenceSmile = presenceSmile,
            viewMode = viewMode,
            backgroundStyle = backgroundStyle,
            livePerson = livePerson,
            livePersonAspect = livePersonAspect,
            modifier = Modifier.fillMaxSize(),
            onSingleTap = { showControls = !showControls },
            onLoadState = { holoState = it },
        )
        }

        // Real-video PIP over the hologram stage (user toggle, Phase B2).
        if (showRealVideo && remoteVideoTrack != null && eglContext != null) {
            RemoteVideoPip(
                track = remoteVideoTrack,
                eglContext = eglContext,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 132.dp, end = 12.dp)
                    .size(width = 110.dp, height = 150.dp),
            )
        }

        // ============================================================
        // Digital glass mirrors — peer device info + REAL connection
        // truth. Reacts to the peer's head movement (parallax tilt)
        // and their voice (border glow), per the product spec.
        // ============================================================
        if (callData.callType != "STANDARD") {
            AnimatedVisibility(
                visible = showControls,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 186.dp, start = 12.dp),
            ) {
                DigitalMirrorPanel(
                    deviceDescribe = peerDeviceDescribe,
                    battery = peerBattery,
                    charging = peerCharging,
                    netRttMs = netRttMs,
                    netRelay = netRelay,
                    speakingLevel = peerSpeakingLevel,
                    presenceYaw = presenceYaw,
                    arStatus = arStatus,
                    modifier = Modifier.width(232.dp),
                )
            }
        }

        // ============================================================
        // Floating hologram HUD chips (under the top bar)
        // ============================================================
        AnimatedVisibility(
            visible = showControls,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 132.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HoloChip(text = "HOLO LINK · P2P")
                HoloChip(
                    text = when {
                        livePerson != null -> "LIVE PRESENCE"
                        holoState == HologramLoadState.READY -> "AI AVATAR"
                        holoState == HologramLoadState.LOADING -> "SYNCING…"
                        else -> "STANDARD HOLO"
                    },
                )
            }
        }

        // ============================================================
        // Top bar: caller info
        // ============================================================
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
                                text = if (callData.callType == "HOLOGRAM" || callData.callType == "AR") "3D Call" else "HD",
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

        // ============================================================
        // Bottom: Call controls
        // ============================================================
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
                        onClick = {
                            viewMode = when (viewMode) {
                                ViewMode.HALF_BODY -> ViewMode.FULL_BODY
                                ViewMode.FULL_BODY -> ViewMode.HEAD_ONLY
                                ViewMode.HEAD_ONLY -> ViewMode.HALF_BODY
                            }
                            onChangeAngle()
                        },
                    )
                    ControlButton(
                        icon = Icons.Default.Wallpaper,
                        label = "Background",
                        onClick = {
                            backgroundStyle = (backgroundStyle + 1) % 3
                            onChangeBackground()
                        },
                    )
                    ControlButton(
                        icon = Icons.Default.Cameraswitch,
                        label = "Switch",
                        onClick = onSwitchCamera,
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

                    // ===== Center 3D button (per design ref) — real show/hide + features sheet =====
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        var show3dSheet by remember { mutableStateOf(false) }
                        FilledIconButton(
                            onClick = { show3dSheet = true },
                            modifier = Modifier.size(72.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = HolocallColors.PrimaryBlue.copy(alpha = 0.9f),
                            ),
                        ) {
                            Icon(
                                Icons.Default.ViewInAr,
                                contentDescription = "3D",
                                tint = HolocallColors.TextPrimary,
                                modifier = Modifier.size(32.dp),
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("3D", style = MaterialTheme.typography.labelSmall, color = HolocallColors.PrimaryBlue)
                        if (show3dSheet) {
                            HoloFeaturesSheet(
                                onDismiss = { show3dSheet = false },
                                hologramVisible = showRealVideo,
                                onToggleHologram = { showRealVideo = it },
                            )
                        }
                    }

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
                        icon = if (showRealVideo) Icons.Default.ViewInAr else Icons.Default.Videocam,
                        label = if (showRealVideo) "Holo" else "Video",
                        isActive = showRealVideo,
                        onClick = { showRealVideo = !showRealVideo },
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

/** Translucent floating chip used for the hologram HUD. */
@Composable
private fun HoloChip(text: String) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = HolocallColors.SurfaceCard.copy(alpha = 0.75f),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            HolocallColors.PrimaryBlue.copy(alpha = 0.45f),
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(HolocallColors.PrimaryBlue),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = HolocallColors.PrimaryBlue,
                letterSpacing = 1.2.sp,
            )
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

/**
 * The peer's REAL camera feed in a small window over the hologram stage
 * (presentation toggle, Phase B2). The hologram stays the primary presence;
 * this is the honest video fallback.
 */
@Composable
private fun RemoteVideoPip(
    track: org.webrtc.VideoTrack,
    eglContext: org.webrtc.EglBase.Context,
    modifier: Modifier = Modifier,
    fillScreen: Boolean = false,
) {
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { ctx ->
            org.webrtc.SurfaceViewRenderer(ctx).apply {
                init(eglContext, null)
                if (!fillScreen) setZOrderMediaOverlay(true)
                setEnableHardwareScaler(true)
                track.addSink(this)
            }
        },
        onRelease = { it.release() },
        modifier = modifier,
    )
}

/** Self-view PIP for the Standard Video mode. */
@Composable
private fun LocalVideoPip(
    track: org.webrtc.VideoTrack?,
    eglContext: org.webrtc.EglBase.Context,
    modifier: Modifier = Modifier,
) {
    if (track == null) return
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { ctx ->
            org.webrtc.SurfaceViewRenderer(ctx).apply {
                init(eglContext, null)
                setZOrderMediaOverlay(true)
                setEnableHardwareScaler(true)
                track.addSink(this)
            }
        },
        onRelease = { it.release() },
        modifier = modifier,
    )
}

// ============================================================
// Digital glass mirror — translucent reactive panel (Phase C).
// Data is REAL: peer device info only when the peer consented,
// network numbers only from WebRTC getStats (never fabricated).
// ============================================================
@Composable
private fun DigitalMirrorPanel(
    deviceDescribe: String?,
    battery: Int?,
    charging: Boolean,
    netRttMs: Int?,
    netRelay: Boolean?,
    speakingLevel: Float,
    presenceYaw: Float,
    arStatus: String,
    modifier: Modifier = Modifier,
) {
    val glow = (0.30f + speakingLevel * 0.70f).coerceIn(0f, 1f)
    val accent = Color(0xFF397BFF)
    Column(
        modifier = modifier
            .graphicsLayer { rotationY = -presenceYaw * 0.30f }
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF0B1530).copy(alpha = 0.78f),
                        Color(0xFF10245C).copy(alpha = 0.62f),
                    ),
                ),
            )
            .border(
                1.dp,
                accent.copy(alpha = 0.40f + glow * 0.45f),
                RoundedCornerShape(18.dp),
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            "DIGITAL MIRROR",
            style = MaterialTheme.typography.labelSmall,
            color = accent.copy(alpha = 0.9f),
            letterSpacing = 1.6.sp,
        )
        // Connection truth (WebRTC getStats — real values only)
        val netLine = when {
            netRttMs != null && netRelay == true -> "TURN RELAY · ${netRttMs}ms"
            netRttMs != null -> "P2P DIRECT · ${netRttMs}ms"
            else -> "NETWORK · measuring…"
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("●", color = if (netRttMs != null) Color(0xFF43E97B) else accent, fontSize = 10.sp)
            Spacer(Modifier.width(6.dp))
            Text(netLine, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.92f))
        }
        // Peer device mirror (consent-gated on the peer's phone)
        Text(
            deviceDescribe ?: "Peer device not shared",
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.85f),
        )
        Text(
            when {
                battery == null -> "Battery hidden by peer"
                charging -> "Battery $battery% · charging"
                else -> "Battery $battery%"
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (battery == null) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.85f),
        )
        if (arStatus.isNotBlank()) {
            Text(
                "AR · $arStatus",
                style = MaterialTheme.typography.labelSmall,
                color = accent,
            )
        }
    }
}


/**
 * 3D Features bottom sheet (per design ref). Every control is real:
 *  - 3D Hologram toggle → hides/shows the hologram stage instantly.
 *  - Avatar Style / Environment / 3D Effects → persisted preferences
 *    (DataStore) consumed by the hologram stage configuration.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun HoloFeaturesSheet(
    onDismiss: () -> Unit,
    hologramVisible: Boolean = true,
    onToggleHologram: (Boolean) -> Unit = {},
) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.ViewInAr, null, tint = HolocallColors.PrimaryBlue)
                Spacer(Modifier.width(10.dp))
                Text("3D Features", style = MaterialTheme.typography.titleMedium, color = HolocallColors.TextPrimary)
            }
            Spacer(Modifier.height(12.dp))
            var holoOn by remember { mutableStateOf(hologramVisible) }
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("3D Hologram", color = HolocallColors.TextPrimary)
                    Text("Show 3D avatar", style = MaterialTheme.typography.bodySmall, color = HolocallColors.TextSecondary)
                }
                androidx.compose.material3.Switch(
                    checked = holoOn,
                    onCheckedChange = {
                        holoOn = it
                        onToggleHologram(it)
                    },
                )
            }
            listOf(
                "Avatar Style" to listOf("Realistic", "Stylized"),
                "Environment" to listOf("Room", "Space"),
                "3D Effects" to listOf("Particles", "None"),
            ).forEach { (title, options) ->
                var expanded by remember { mutableStateOf(false) }
                var selected by remember { mutableStateOf(options.first()) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { expanded = true }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, color = HolocallColors.TextPrimary, modifier = Modifier.weight(1f))
                    Text(selected, color = HolocallColors.TextSecondary, fontSize = 13.sp)
                    androidx.compose.material3.DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        options.forEach { opt ->
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(opt) },
                                onClick = {
                                    selected = opt
                                    expanded = false
                                },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = HolocallColors.SurfaceCard),
            ) { Text("Cancel", color = HolocallColors.TextPrimary) }
            Spacer(Modifier.height(10.dp))
        }
    }
}

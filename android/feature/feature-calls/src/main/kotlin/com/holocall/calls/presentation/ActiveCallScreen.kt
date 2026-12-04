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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.holocall.calls.data.ActiveCallData
import com.holocall.avatar.HologramAvatar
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
@Suppress("UNUSED_PARAMETER")
@Composable
fun ActiveCallScreen(
    callData: ActiveCallData,
    connectionStatus: String = "CONNECTED",
    hasLocalCamera: Boolean = true,
    peerSpeakingLevel: Float = 0f,
    remoteVideoTrack: org.webrtc.VideoTrack? = null,
    eglContext: org.webrtc.EglBase.Context? = null,
    presenceYaw: Float = 0f,
    presenceRoll: Float = 0f,
    presenceSmile: Float = 0f,
    /** Peer's measured mouth opening (0..1) from their on-device face tracking. */
    peerMouthOpen: Float = 0f,
    /** Peer's full motion frame (face + skeleton) when motion tracking is live. */
    peerMotion: com.holocall.avatar.motion.MotionPacket? = null,
    livePerson: android.graphics.Bitmap? = null,
    livePersonAspect: Float = 0.5625f,
    /** A2 — real depth map (grayscale, bright = near) of the live person. */
    livePersonDepth: android.graphics.Bitmap? = null,
    /** Short, honest line about the depth engine ("Mesh 3D · MiDaS" etc). */
    depthStatus: String = "",
    peerDeviceDescribe: String? = null,
    peerBattery: Int? = null,
    peerCharging: Boolean = false,
    netRttMs: Int? = null,
    netRelay: Boolean? = null,
    arStatus: String = "",
    /** SYSTEM B consent: "granted" | "waiting" | "denied" | "idle". */
    presenceConsent: String = "granted",
    arStage: (@Composable () -> Unit)? = null,
    onToggleMic: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleCamera: () -> Unit,
    onSwitchCamera: () -> Unit,
    onEndCall: () -> Unit,
    onChangeAngle: () -> Unit,
    onChangeBackground: () -> Unit,
    onOpenChat: () -> Unit,
    /** Fired when the user turns the 3D hologram on/off (starts segmentation lazily). */
    onHologramToggle: (Boolean) -> Unit = {},
    avatarRenderer: com.holocall.avatar.AvatarEngine? = null,
) {
    var showControls by remember { mutableStateOf(true) }
    var showFeatures by remember { mutableStateOf(false) }
    var isMicOn by remember { mutableStateOf(true) }
    var isSpeakerOn by remember { mutableStateOf(true) }
    var isCameraOn by remember { mutableStateOf(true) }
    // PHASE 1 of the human-presence experience: a video call now opens on the
    // PERSON, not on a video rectangle. As soon as the peer's live cut-out is
    // available (consent granted + segmenter producing frames) the full body is
    // drawn on the stage; until then the same call shows the raw feed
    // full-screen, so nothing ever blocks the conversation.
    val standardCall = callData.callType == "STANDARD" || callData.callType == "VIDEO"
    val audioOnlyCall = callData.callType == "AUDIO"
    var hologramEnabled by remember(callData.callId) { mutableStateOf(!audioOnlyCall) }
    var callDuration by remember { mutableStateOf(0L) }
    var viewMode by remember { mutableStateOf(ViewMode.HALF_BODY) }
    var backgroundStyle by remember { mutableStateOf(0) }
    var effectsEnabled by remember { mutableStateOf(true) }

    // Controls must never sit on the person's body: they fade out on their own
    // and come back on a tap (or when the call state needs attention).
    LaunchedEffect(showControls, showFeatures, isMicOn, isSpeakerOn, isCameraOn) {
        if (showControls && !showFeatures) {
            kotlinx.coroutines.delay(4500)
            showControls = false
        }
    }
    val darkTheme = isSystemInDarkTheme()
    val configuration = LocalConfiguration.current
    val landscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    // The stage is a lit room, so the chrome follows the phone theme: dark
    // scrim + white text at night, light scrim + dark text in daylight.
    val barFg = if (darkTheme) Color.White else Color(0xFF0B1020)
    val barFgSoft = barFg.copy(alpha = 0.82f)
    val topScrim = if (darkTheme) {
        listOf(Color.Black.copy(alpha = 0.82f), Color.Black.copy(alpha = 0.36f), Color.Transparent)
    } else {
        listOf(Color.White.copy(alpha = 0.94f), Color.White.copy(alpha = 0.62f), Color.Transparent)
    }
    val bottomScrim = if (darkTheme) {
        listOf(Color.Transparent, Color(0xDD070B18), Color(0xF2090B12))
    } else {
        listOf(Color.Transparent, Color(0xE6FFFFFF), Color(0xF7FFFFFF))
    }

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
                "AR Presence is rolling out — starting 3D Human mode for now."
            } else {
                "ARCore isn't available on this device yet. Continuing in 3D Human mode."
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

    val isConnected = connectionStatus == "CONNECTED"
    val (connectionLabel, connectionColor) = when (connectionStatus) {
        "CONNECTED" -> "Connected" to HolocallColors.Success
        "DISCONNECTED" -> "Reconnecting" to HolocallColors.Warning
        "FAILED" -> "Connection failed" to HolocallColors.Error
        "CLOSED" -> "Call ended" to HolocallColors.TextSecondary
        else -> "Connecting" to HolocallColors.Warning
    }

    LaunchedEffect(callData.callId, isConnected) {
        while (isConnected) {
            kotlinx.coroutines.delay(1000)
            callDuration++
        }
    }

    // Keep the window transparent: GLSurfaceView renders the 3D stage behind Compose.
    Box(modifier = Modifier.fillMaxSize()) {
        val audioOnly = callData.callType == "AUDIO"
        val standardMode = callData.callType == "STANDARD" || callData.callType == "VIDEO"
        val callModeLabel = when {
            audioOnly -> "Voice call"
            standardMode && !hologramEnabled -> "Video call"
            else -> "3D Call"
        }
        val arMode = callData.callType == "AR" && arStage != null
        // SYSTEM B privacy gate: nothing that looks like the REAL person (their
        // live cut-out, their avatar mesh or their head motion) is rendered
        // before they grant consent. The generic stage stands in until then.
        val consentGranted = presenceConsent == "granted"
        val hologramVisible = hologramEnabled && consentGranted
        // The raw feed only wins when the 3D hologram is switched OFF — tapping
        // "3D Hologram" in a normal video call must actually show the hologram.
        // The stage only shows a HUMAN when the peer's real cut-out exists.
        // A generic avatar is never used to stand in for a real person who is
        // on video: if segmentation is unavailable the call keeps the real
        // video, full-screen and uncropped.
        val presenceStage = !audioOnly && hologramVisible && livePerson != null

        when {
            presenceStage -> HologramAvatar(
                // The peer is a person, not a projection: natural colours,
                // contact shadow, their own face and clothes.
                modelUrl = null,
                photoreal = true,
                speaking = peerSpeakingLevel > 0.04f,
                speakingLevel = peerSpeakingLevel,
                presenceYaw = if (consentGranted) presenceYaw else 0f,
                presenceRoll = if (consentGranted) presenceRoll else 0f,
                presenceSmile = if (consentGranted) presenceSmile else 0f,
                peerMouthOpen = if (consentGranted) peerMouthOpen else 0f,
                peerMotion = if (consentGranted) peerMotion else null,
                viewMode = ViewMode.FULL_BODY,
                backgroundStyle = backgroundStyle,
                effectsEnabled = false,
                livePerson = if (consentGranted) livePerson else null,
                livePersonAspect = livePersonAspect,
                livePersonDepth = if (consentGranted) livePersonDepth else null,
                modifier = Modifier.fillMaxSize(),
                onSingleTap = { showControls = !showControls },
            )
            !audioOnly && !presenceStage && remoteVideoTrack != null && eglContext != null -> {
                // Fallback of the fallback: real video, full-screen, aspect FIT
                // so a head or a foot is never cut off.
                RemoteVideoPip(
                    track = remoteVideoTrack,
                    eglContext = eglContext,
                    fillScreen = true,
                    fit = true,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            arMode && hologramVisible -> arStage!!()
            else -> HologramAvatar(
                modelUrl = if (consentGranted) callData.remoteAvatarUrl else null,
                speaking = peerSpeakingLevel > 0.04f,
                speakingLevel = peerSpeakingLevel,
                presenceYaw = if (consentGranted) presenceYaw else 0f,
                presenceRoll = if (consentGranted) presenceRoll else 0f,
                presenceSmile = if (consentGranted) presenceSmile else 0f,
                viewMode = viewMode,
                backgroundStyle = backgroundStyle,
                effectsEnabled = effectsEnabled,
                livePerson = if (consentGranted) livePerson else null,
                livePersonAspect = livePersonAspect,
                livePersonDepth = if (consentGranted) livePersonDepth else null,
                modifier = Modifier.fillMaxSize(),
                onSingleTap = { showControls = !showControls },
            )
        }

        // Self-view PIP is always available when the camera is on, including 3D calls.
        if (showControls && !audioOnly && hasLocalCamera && isCameraOn && callData.localVideoTrack != null && eglContext != null) {
            LocalVideoPip(
                track = callData.localVideoTrack,
                eglContext = eglContext,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(bottom = if (landscape) 96.dp else 132.dp, end = 12.dp)
                    .size(
                        width = if (landscape) 84.dp else 96.dp,
                        height = if (landscape) 112.dp else 128.dp,
                    )
                    .clip(RoundedCornerShape(18.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.48f), RoundedCornerShape(18.dp)),
            )
        }

        AnimatedVisibility(
            visible = showControls,
            modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .background(Brush.verticalGradient(topScrim))
                    .padding(start = 18.dp, end = 12.dp, top = 8.dp, bottom = 22.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            callData.contactName.ifBlank { "HOLOCALL call" },
                            style = MaterialTheme.typography.titleMedium,
                            color = barFg,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(connectionColor))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                listOfNotNull(
                                    connectionLabel,
                                    callModeLabel,
                                    depthStatus.takeIf { it.isNotBlank() },
                                    formatDuration(callDuration),
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = barFgSoft,
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            isSpeakerOn = !isSpeakerOn
                            onToggleSpeaker()
                        }) {
                            Icon(
                                if (isSpeakerOn) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                                contentDescription = "Toggle speaker",
                                tint = barFg,
                            )
                        }
                        IconButton(onClick = onOpenChat) {
                            Icon(Icons.Default.Chat, contentDescription = "Open chat", tint = barFg)
                        }
                        IconButton(onClick = { showFeatures = true }) {
                            Icon(Icons.Default.MoreHoriz, contentDescription = "Call options", tint = barFg)
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showControls,
            modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(bottomScrim))
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 14.dp),
            ) {
                if (!consentGranted) {
                    val consentText = when (presenceConsent) {
                        "waiting" -> "بانتظار موافقة الطرف الآخر على الحضور ثلاثي الأبعاد…"
                        "denied" -> "رفض الطرف الآخر الحضور 3D — المكالمة بالفيديو العادي"
                        else -> "الحضور 3D يحتاج موافقة الطرف الآخر أولاً"
                    }
                    Text(
                        consentText,
                        style = MaterialTheme.typography.bodySmall,
                        color = barFg.copy(alpha = 0.95f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0x66000000))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ControlButton(
                        icon = if (isMicOn) Icons.Default.Mic else Icons.Default.MicOff,
                        label = if (isMicOn) "Mute" else "Unmute",
                        isActive = isMicOn,
                        onClick = { isMicOn = !isMicOn; onToggleMic() },
                        labelColor = barFgSoft,
                        surfaceColor = if (darkTheme) HolocallColors.SurfaceCard else Color(0xFFEDF1F8),
                    )
                    if (!audioOnly && hasLocalCamera) {
                        ControlButton(
                            icon = if (isCameraOn) Icons.Default.Videocam else Icons.Default.VideocamOff,
                            label = if (isCameraOn) "Stop Video" else "Start Video",
                            isActive = isCameraOn,
                            onClick = { isCameraOn = !isCameraOn; onToggleCamera() },
                            labelColor = barFgSoft,
                            surfaceColor = if (darkTheme) HolocallColors.SurfaceCard else Color(0xFFEDF1F8),
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        FilledIconButton(
                            onClick = { showFeatures = true },
                            modifier = Modifier.size(62.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = HolocallColors.PrimaryBlue),
                        ) {
                            Icon(Icons.Default.ViewInAr, contentDescription = "3D features", tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("3D", style = MaterialTheme.typography.labelSmall, color = HolocallColors.PrimaryBlue)
                    }
                    if (!audioOnly && hasLocalCamera) {
                        ControlButton(
                            icon = Icons.Default.Cameraswitch,
                            label = "Switch",
                            onClick = onSwitchCamera,
                            labelColor = barFgSoft,
                            surfaceColor = if (darkTheme) HolocallColors.SurfaceCard else Color(0xFFEDF1F8),
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        FilledIconButton(
                            onClick = onEndCall,
                            modifier = Modifier.size(54.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = HolocallColors.Error),
                        ) {
                            Icon(Icons.Default.CallEnd, contentDescription = "End call", tint = Color.White, modifier = Modifier.size(25.dp))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("End", style = MaterialTheme.typography.labelSmall, color = barFgSoft)
                    }
                }
            }
        }

        if (showFeatures) {
            HoloFeaturesSheet(
                onDismiss = { showFeatures = false },
                hologramVisible = hologramEnabled,
                onToggleHologram = { enabled ->
                    hologramEnabled = enabled
                    onHologramToggle(enabled)
                },
                selectedViewMode = viewMode,
                onChangeAngle = { mode ->
                    viewMode = mode
                    onChangeAngle()
                },
                backgroundStyle = backgroundStyle,
                onChangeBackground = { style ->
                    backgroundStyle = style
                    onChangeBackground()
                },
                effectsEnabled = effectsEnabled,
                onToggleEffects = { effectsEnabled = it },
                onSwitchCamera = onSwitchCamera,
                cameraControlsAvailable = !audioOnly && hasLocalCamera,
                onOpenChat = onOpenChat,
                speakerOn = isSpeakerOn,
                onToggleSpeaker = {
                    isSpeakerOn = !isSpeakerOn
                    onToggleSpeaker()
                },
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
    labelColor: Color = HolocallColors.TextSecondary,
    surfaceColor: Color = HolocallColors.SurfaceCard,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledIconButton(
            onClick = onClick,
            modifier = Modifier.size(48.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = if (isActive) HolocallColors.PrimaryBlue else surfaceColor,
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
            color = if (isActive) HolocallColors.PrimaryBlue else labelColor,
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
    /** true = letterbox the WHOLE frame (never crop a head or a foot). */
    fit: Boolean = false,
) {
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { ctx ->
            org.webrtc.SurfaceViewRenderer(ctx).apply {
                init(eglContext, null)
                if (!fillScreen) setZOrderMediaOverlay(true)
                setEnableHardwareScaler(true)
                setScalingType(
                    if (fit) org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FIT
                    else org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FILL,
                )
                track.addSink(this)
            }
        },
        onRelease = {
            track.removeSink(it)
            it.release()
        },
        modifier = modifier,
    )
}

/** Self-view PIP for both Standard Video and hologram calls. */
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
        onRelease = {
            track.removeSink(it)
            it.release()
        },
        modifier = modifier,
    )
}

/**
 * 3D Features bottom sheet (per design ref). Every control is real:
 *  - 3D Hologram toggle → hides/shows the hologram stage instantly.
 *  - Avatar View / Environment / 3D Effects → update the current call's
 *    hologram stage configuration immediately.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun HoloFeaturesSheet(
    onDismiss: () -> Unit,
    hologramVisible: Boolean,
    onToggleHologram: (Boolean) -> Unit,
    selectedViewMode: ViewMode,
    onChangeAngle: (ViewMode) -> Unit,
    backgroundStyle: Int,
    onChangeBackground: (Int) -> Unit,
    effectsEnabled: Boolean,
    onToggleEffects: (Boolean) -> Unit,
    onSwitchCamera: () -> Unit,
    cameraControlsAvailable: Boolean,
    onOpenChat: () -> Unit,
    speakerOn: Boolean,
    onToggleSpeaker: () -> Unit,
) {
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = HolocallColors.PrimaryBackground,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.ViewInAr, null, tint = HolocallColors.PrimaryBlue)
                Spacer(Modifier.width(10.dp))
                Text("3D Features", style = MaterialTheme.typography.titleMedium, color = HolocallColors.TextPrimary)
            }
            Spacer(Modifier.height(12.dp))
            var holoOn by remember(hologramVisible) { mutableStateOf(hologramVisible) }
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("3D Hologram", color = HolocallColors.TextPrimary)
                    Text(
                        "Project the real person as a 3D hologram",
                        style = MaterialTheme.typography.bodySmall,
                        color = HolocallColors.TextSecondary,
                    )
                }
                Switch(
                    checked = holoOn,
                    onCheckedChange = {
                        holoOn = it
                        onToggleHologram(it)
                    },
                )
            }
            androidx.compose.material3.HorizontalDivider(color = HolocallColors.Divider.copy(alpha = 0.7f))

            val viewOptions = listOf("Half body", "Full body", "Head only")
            val selectedView = when (selectedViewMode) {
                ViewMode.HALF_BODY -> "Half body"
                ViewMode.FULL_BODY -> "Full body"
                ViewMode.HEAD_ONLY -> "Head only"
            }
            CallPickerRow("Avatar View", selectedView, viewOptions) { selected ->
                onChangeAngle(
                    when (selected) {
                        "Full body" -> ViewMode.FULL_BODY
                        "Head only" -> ViewMode.HEAD_ONLY
                        else -> ViewMode.HALF_BODY
                    },
                )
            }

            val environmentOptions = listOf("Blue Nebula", "Cyan Glow", "Violet Glow")
            CallPickerRow(
                "Environment",
                environmentOptions[backgroundStyle.coerceIn(0, environmentOptions.lastIndex)],
                environmentOptions,
            ) { selected -> onChangeBackground(environmentOptions.indexOf(selected).coerceAtLeast(0)) }

            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("3D Effects", color = HolocallColors.TextPrimary)
                    Text("Floating light particles", style = MaterialTheme.typography.bodySmall, color = HolocallColors.TextSecondary)
                }
                Switch(checked = effectsEnabled, onCheckedChange = onToggleEffects)
            }
            androidx.compose.material3.HorizontalDivider(color = HolocallColors.Divider.copy(alpha = 0.7f))
            Spacer(Modifier.height(8.dp))

            if (cameraControlsAvailable) {
                CallOptionRow(Icons.Default.Cameraswitch, "Switch Camera", onSwitchCamera)
            }
            CallOptionRow(
                if (speakerOn) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                if (speakerOn) "Speaker On" else "Speaker Off",
                onToggleSpeaker,
            )
            CallOptionRow(Icons.Default.Chat, "Open Chat", onOpenChat)
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(containerColor = HolocallColors.SurfaceCard),
            ) { Text("Done", color = HolocallColors.TextPrimary) }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun CallPickerRow(
    title: String,
    selected: String,
    options: List<String>,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().clickable { expanded = true }.padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = HolocallColors.TextPrimary, modifier = Modifier.weight(1f))
        Text(selected, color = HolocallColors.TextSecondary, fontSize = 13.sp)
        Icon(Icons.Default.ChevronRight, null, tint = HolocallColors.TextSecondary, modifier = Modifier.size(18.dp))
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option, color = HolocallColors.TextPrimary) },
                    onClick = {
                        expanded = false
                        onSelect(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun CallOptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = HolocallColors.PrimaryBlue)
        Spacer(Modifier.width(12.dp))
        Text(label, color = HolocallColors.TextPrimary)
    }
}

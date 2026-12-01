@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.holocall.messages.presentation

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.holocall.design.theme.HolocallColors

// HOLOCALL is dark-only by design; the "light" argument is kept for call sites
// readability and always maps to the dark variant.
private fun lightDark(@Suppress("UNUSED_PARAMETER") light: androidx.compose.ui.graphics.Color, dark: androidx.compose.ui.graphics.Color): androidx.compose.ui.graphics.Color = dark

/**
 * Chat detail screen — HOLOCALL messaging: text, voice notes (tap mic to record, tap ✓ to send),
 * and location sharing, in the same spirit as Messenger.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    conversationId: String,
    peerId: String,
    peerName: String,
    onBack: () -> Unit,
    onStartCall: (peerId: String, callMode: String) -> Unit = { _, _ -> },
    viewModel: ChatViewModel? = null,
) {
    val vm = viewModel ?: return
    val state by vm.state.collectAsState()
    val authHeader by vm.authHeader.collectAsState()
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(conversationId, peerId) { vm.start(conversationId, peerId) }

    // Pause polling-driven reloads when hidden (the poll loop itself stops with the ViewModel).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) vm.loadMessages(showSpinner = false)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Auto-scroll to the newest message
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem((state.messages.size - 1).coerceAtLeast(0))
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        vm.onLocationPermissionResult(grants.values.any { it })
    }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri -> if (uri != null) vm.sendImage(uri) }

    var input by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = androidx.compose.foundation.shape.CircleShape,
                            color = HolocallColors.PrimaryBlue.copy(alpha = 0.25f),
                        ) {
                            Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    peerName.take(1).uppercase(),
                                    fontSize = 16.sp,
                                    color = HolocallColors.PrimaryBlue,
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(peerName, color = HolocallColors.TextPrimary)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = HolocallColors.TextPrimary)
                    }
                },
                actions = {
                    // Real in-chat calling (Messenger-style): audio + video (3D chosen in call)
                    IconButton(onClick = { onStartCall(vm.peerId, "STANDARD") }) {
                        Icon(Icons.Default.Call, "Voice call", tint = HolocallColors.PrimaryBlue)
                    }
                    IconButton(onClick = { onStartCall(vm.peerId, "HOLOGRAM") }) {
                        Icon(Icons.Default.Videocam, "Video call", tint = HolocallColors.PrimaryBlue)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = lightDark(HolocallColors.LightSurface, HolocallColors.PrimaryBackground),
                ),
            )
        },
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .background(lightDark(HolocallColors.LightSurface, HolocallColors.PrimaryBackground)),
        ) {
            // Messages
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (state.loading && state.messages.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = HolocallColors.PrimaryBlue)
                        }
                    }
                }
                items(state.messages, key = { it.id }) { msg ->
                    MessageBubble(
                        message = msg,
                        playing = state.playingMessageId == msg.id,
                        onPlayPause = { vm.togglePlayback(msg) },
                        imageAuthHeader = authHeader,
                        onOpenLocation = { lat, lng ->
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lng?q=$lat,$lng")),
                                )
                            }
                        },
                    )
                }
            }

            state.error?.let { err ->
                Text(
                    err,
                    color = HolocallColors.Error,
                    fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    textAlign = TextAlign.Center,
                )
            }

            // Composer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Location share
                IconButton(onClick = {
                    if (vm.state.value.hasLocationPermission) vm.sendLocation()
                    else locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                        ),
                    )
                }) {
                    Icon(Icons.Default.LocationOn, "Share location", tint = HolocallColors.PrimaryBlue)
                }

                // Text field
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Message…", fontSize = 14.sp) },
                    maxLines = 4,
                    shape = RoundedCornerShape(22.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = HolocallColors.PrimaryBlue,
                        unfocusedBorderColor = HolocallColors.Divider,
                    ),
                )

                // Attach photo
                IconButton(onClick = { imagePicker.launch("image/*") }, enabled = !state.sending) {
                    Icon(Icons.Default.AttachFile, "Send photo", tint = HolocallColors.PrimaryBlue)
                }

                // Mic: tap = start recording; tap again = send
                val recordingNow = state.recording
                IconButton(
                    onClick = {
                        if (recordingNow) vm.stopRecording(send = true)
                        else vm.startRecording()
                    },
                    enabled = !state.uploadingVoice,
                ) {
                    Icon(
                        if (recordingNow) Icons.Default.Check else Icons.Default.Mic,
                        contentDescription = if (recordingNow) "Send voice" else "Record voice",
                        tint = if (recordingNow) HolocallColors.Success else HolocallColors.PrimaryBlue,
                    )
                }

                // Send text
                IconButton(
                    onClick = {
                        if (input.isNotBlank()) {
                            vm.sendText(input)
                            input = ""
                        }
                    },
                    enabled = !state.sending,
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        "Send",
                        tint = HolocallColors.PrimaryBlue,
                    )
                }
            }

            if (state.recording) {
                Text(
                    "● Recording… ${state.recordingMs / 1000}s — tap ✓ to send",
                    color = HolocallColors.Error,
                    fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    textAlign = TextAlign.Center,
                )
            }
            if (state.uploadingVoice) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    color = HolocallColors.PrimaryBlue,
                )
            }
        }
    }
}

@Composable
private fun MessageBubble(
    message: ChatMessage,
    playing: Boolean,
    onPlayPause: () -> Unit,
    onOpenLocation: (Double, Double) -> Unit,
    imageAuthHeader: String,
) {
    val bubbleColor = if (message.mine) HolocallColors.PrimaryBlue else HolocallColors.SurfaceCard
    val contentColor = HolocallColors.TextPrimary

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.mine) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (message.mine) 16.dp else 4.dp,
                bottomEnd = if (message.mine) 4.dp else 16.dp,
            ),
            color = bubbleColor,
            modifier = Modifier.widthIn(max = 280.dp),
        ) {
            when (message.type) {
                "AUDIO" -> {
                    Row(
                        modifier = Modifier.padding(10.dp).clickable { onPlayPause() },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (playing) "Pause" else "Play",
                            tint = contentColor,
                        )
                        Spacer(Modifier.width(6.dp))
                        // Simple waveform placeholder bars
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            listOf(10, 16, 8, 20, 12, 18, 9, 14).forEach { h ->
                                Box(
                                    Modifier
                                        .width(3.dp)
                                        .height(h.dp)
                                        .background(contentColor.copy(alpha = 0.55f), RoundedCornerShape(2.dp)),
                                )
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "${message.durationSec ?: 0}\"",
                            color = contentColor,
                            fontSize = 12.sp,
                        )
                    }
                }
                "LOCATION" -> {
                    Column(
                        modifier = Modifier
                            .padding(10.dp)
                            .clickable {
                                message.latitude?.let { lat ->
                                    message.longitude?.let { lng -> onOpenLocation(lat, lng) }
                                }
                            },
                    ) {
                        Icon(Icons.Default.LocationOn, "Location", tint = contentColor)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "📍 ${message.latitude ?: "?"}, ${message.longitude ?: "?"}",
                            color = contentColor,
                            fontSize = 13.sp,
                        )
                        Text(
                            "Tap to open map",
                            color = contentColor.copy(alpha = 0.7f),
                            fontSize = 11.sp,
                        )
                    }
                }
                "IMAGE" -> {
                    val mediaUrl = message.mediaStorageKey?.takeIf { it.startsWith("db:") }
                        ?.let { "https://holocall-backend.vercel.app/api/v1/media/${it.removePrefix("db:")}" }
                    if (mediaUrl != null) {
                        coil.compose.AsyncImage(
                            model = coil.request.ImageRequest.Builder(LocalContext.current)
                                .data(mediaUrl)
                                .addHeader("Authorization", imageAuthHeader)
                                .build(),
                            contentDescription = "Shared photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .padding(6.dp)
                                .width(200.dp)
                                .height(200.dp)
                                .clip(RoundedCornerShape(12.dp)),
                        )
                    } else {
                        Text("📷 Photo", color = contentColor, fontSize = 14.sp, modifier = Modifier.padding(10.dp))
                    }
                }
                "FILE" -> {
                    Text(
                        "📎 ${message.type}",
                        color = contentColor,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                "SYSTEM" -> {
                    Text(
                        message.text ?: "",
                        color = HolocallColors.TextSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(8.dp),
                    )
                }
                else -> {
                    Text(
                        message.text ?: "",
                        color = contentColor,
                        fontSize = 15.sp,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        }
    }
}

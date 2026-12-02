@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.holocall.messages.presentation

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.holocall.design.theme.HolocallColors
import com.holocall.messages.R
import com.holocall.network.BuildConfig

// HOLOCALL is dark-only by design; the "light" argument is kept for call sites
// readability and always maps to the dark variant.
private fun lightDark(@Suppress("UNUSED_PARAMETER") light: androidx.compose.ui.graphics.Color, dark: androidx.compose.ui.graphics.Color): androidx.compose.ui.graphics.Color = dark

/**
 * Chat detail screen — HOLOCALL messaging with text, previewable voice notes,
 * camera/photo/video/file attachments, and location sharing.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    conversationId: String,
    peerId: String,
    peerName: String,
    onBack: () -> Unit,
    onStartCall: (peerId: String, callMode: String) -> Unit = { _, _ -> },
    onOpenPeerProfile: (peerId: String) -> Unit = {},
    viewModel: ChatViewModel? = null,
    inCall: Boolean = false,
) {
    val vm = viewModel ?: return
    val state by vm.state.collectAsState()
    val authHeader by vm.authHeader.collectAsState()
    val callAudioActive = inCall || state.callActive
    val context = LocalContext.current
    val displayPeerName = state.conversationTitle
        ?: peerName.takeIf { it.isNotBlank() }
        ?: "Conversation"
    val listState = rememberLazyListState()
    val themePreferences = remember(context.applicationContext) {
        context.applicationContext.getSharedPreferences("holocall_chat_themes", Context.MODE_PRIVATE)
    }
    var selectedTheme by remember(conversationId) {
        mutableStateOf(themePreferences.getString("conversation:$conversationId", "midnight") ?: "midnight")
    }
    var showThemeDialog by remember { mutableStateOf(false) }
    val wallpaperResource = when (selectedTheme) {
        "nebula" -> R.drawable.chat_wallpaper_nebula
        "orbit" -> R.drawable.chat_wallpaper_orbit
        else -> null
    }
    val chooseTheme: (String) -> Unit = { themeId ->
        selectedTheme = themeId
        themePreferences.edit().putString("conversation:$conversationId", themeId).apply()
    }

    LaunchedEffect(conversationId, peerId) {
        vm.start(conversationId, peerId)
        vm.setChatVisible(true)
    }

    // Pause polling-driven reloads when hidden (the poll loop itself stops with the ViewModel).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, conversationId, peerId) {
        var firstResume = true
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    if (firstResume) firstResume = false else vm.loadMessages(showSpinner = false)
                    vm.setChatVisible(true)
                }
                Lifecycle.Event.ON_PAUSE -> vm.setChatVisible(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            vm.setChatVisible(false)
        }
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

    val microphonePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) vm.startRecording() else vm.onRecordingPermissionDenied()
    }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri -> if (uri != null) vm.sendImage(uri) }

    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri -> if (uri != null) vm.sendVideo(uri) }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) vm.sendFile(uri) }

    var cameraCaptureUri by remember { mutableStateOf<Uri?>(null) }
    var cameraCaptureFile by remember { mutableStateOf<java.io.File?>(null) }
    val cameraCapture = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { saved ->
        val uri = cameraCaptureUri
        val file = cameraCaptureFile
        cameraCaptureUri = null
        cameraCaptureFile = null
        if (saved && uri != null) vm.sendImage(uri) { file?.delete() }
        else file?.delete()
    }

    // Messenger-grade chat features
    var searchQuery by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var moreActionsOpen by remember { mutableStateOf(false) }
    var forwardingMessage by remember { mutableStateOf<ChatMessage?>(null) }

    var input by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable(enabled = !state.isGroup && vm.peerId.isNotBlank()) {
                            onOpenPeerProfile(vm.peerId)
                        },
                    ) {
                        val peerPhoto = state.peerProfileImage
                            ?.takeIf { it.startsWith("db:") }
                            ?.let { "${BuildConfig.API_BASE_URL}media/${it.removePrefix("db:")}" }
                        Box {
                            if (peerPhoto != null) {
                                coil.compose.AsyncImage(
                                    model = coil.request.ImageRequest.Builder(LocalContext.current)
                                        .data(peerPhoto)
                                        .addHeader("Authorization", authHeader)
                                        .memoryCachePolicy(coil.request.CachePolicy.DISABLED)
                                        .diskCachePolicy(coil.request.CachePolicy.DISABLED)
                                        .build(),
                                    contentDescription = null,
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                    modifier = Modifier.size(38.dp).clip(androidx.compose.foundation.shape.CircleShape),
                                )
                            } else {
                                Surface(
                                    shape = androidx.compose.foundation.shape.CircleShape,
                                    color = HolocallColors.PrimaryBlue.copy(alpha = 0.25f),
                                ) {
                                    Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            displayPeerName.take(1).uppercase(),
                                            fontSize = 16.sp,
                                            color = HolocallColors.PrimaryBlue,
                                        )
                                    }
                                }
                            }
                            if (state.peerOnline) {
                                Surface(
                                    shape = androidx.compose.foundation.shape.CircleShape,
                                    color = HolocallColors.Success,
                                    modifier = Modifier.align(Alignment.BottomEnd).size(11.dp),
                                ) {}
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(displayPeerName, color = HolocallColors.TextPrimary)
                            Text(
                                if (state.peerTyping) "typing…" else if (state.peerOnline) "Online" else "",
                                fontSize = 11.sp,
                                color = HolocallColors.Success,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = HolocallColors.TextPrimary)
                    }
                },
                actions = {
                    if (!state.isGroup && !callAudioActive) {
                        IconButton(onClick = { onStartCall(vm.peerId, "AUDIO") }) {
                            Icon(Icons.Default.Call, "Voice call", tint = HolocallColors.PrimaryBlue)
                        }
                        IconButton(onClick = { onStartCall(vm.peerId, "HOLOGRAM") }) {
                            Icon(Icons.Default.Videocam, "Video call", tint = HolocallColors.PrimaryBlue)
                        }
        }
                    Box {
                        IconButton(onClick = { moreActionsOpen = true }) {
                            Icon(Icons.Default.MoreVert, "More", tint = HolocallColors.TextSecondary)
                        }
                        DropdownMenu(
                            expanded = moreActionsOpen,
                            onDismissRequest = { moreActionsOpen = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(if (searchOpen) "Close search" else "Search in chat", color = HolocallColors.TextPrimary) },
                                onClick = {
                                    moreActionsOpen = false
                                    searchOpen = !searchOpen
                                    if (!searchOpen) searchQuery = ""
                                },
                                leadingIcon = { Icon(Icons.Default.Search, null, tint = HolocallColors.PrimaryBlue) },
                            )
                            DropdownMenuItem(
                                text = { Text("Chat theme", color = HolocallColors.TextPrimary) },
                                onClick = { moreActionsOpen = false; showThemeDialog = true },
                                leadingIcon = { Icon(Icons.Default.Palette, null, tint = HolocallColors.PrimaryBlue) },
                            )
                            DropdownMenuItem(
                                text = { Text("AI summary", color = HolocallColors.TextPrimary) },
                                onClick = { moreActionsOpen = false; vm.summarize() },
                                leadingIcon = { Icon(Icons.Default.AutoAwesome, null, tint = HolocallColors.PrimaryBlue) },
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = lightDark(HolocallColors.LightSurface, HolocallColors.PrimaryBackground),
                ),
            )
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            if (wallpaperResource != null) {
                androidx.compose.foundation.Image(
                    painter = painterResource(wallpaperResource),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.22f)),
                )
            } else {
                Box(
                    Modifier.fillMaxSize().background(
                        lightDark(HolocallColors.LightSurface, HolocallColors.PrimaryBackground),
                    ),
                )
            }
            Column(Modifier.fillMaxSize()) {
            // Messages
            // In-chat search (client-side over loaded messages — real content).
            if (searchOpen) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    placeholder = { Text("Search in this chat…", color = HolocallColors.TextSecondary) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                )
            }
            // Typing indicator (WebSocket bridge — real peer activity).
            if (state.peerTyping) {
                Text(
                    "typing…",
                    color = HolocallColors.PrimaryBlue,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }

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
                        onDownloadAttachment = { target, callback -> vm.downloadAttachment(target, callback) },
                        isGroup = state.isGroup,
                        onLongPress = { vm.setActionTarget(it) },
                        onTranscribe = { vm.transcribeVoice(it) },
                        voiceToolLoadingFor = state.voiceToolLoadingFor,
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

            // Stage A: scheduled-notice banner
            state.scheduledNotice?.let { notice ->
                Text(
                    text = notice,
                    color = HolocallColors.Success,
                    fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
            }

            if (callAudioActive) {
                Text(
                    "Voice-note recording is unavailable during a call to protect call audio.",
                    color = HolocallColors.TextSecondary,
                    fontSize = 11.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 3.dp),
                    textAlign = TextAlign.Center,
                )
            }

            if (state.recording || state.voicePreviewAvailable) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = HolocallColors.SurfaceCard,
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        HolocallColors.PrimaryBlue.copy(alpha = 0.35f),
                    ),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { if (state.recording) vm.cancelRecording() else vm.cancelVoicePreview() },
                            enabled = !state.uploadingVoice,
                        ) {
                            Icon(Icons.Default.DeleteOutline, "Discard voice message", tint = HolocallColors.Error)
                        }
                        Column(Modifier.weight(1f)) {
                            val seconds = state.recordingMs / 1000
                            val time = String.format(java.util.Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
                            Text(
                                when {
                                    state.recording && state.recordingPaused -> "Paused · $time"
                                    state.recording -> "Recording · $time"
                                    state.voicePreviewPlaying -> "Preview · $time"
                                    else -> "Preview ready · ${state.voicePreviewDurationMs / 1000}s"
                                },
                                color = HolocallColors.TextPrimary,
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Spacer(Modifier.height(4.dp))
                            AudioWaveform(
                                levels = state.voiceLevels,
                                modifier = Modifier.fillMaxWidth().height(28.dp),
                                color = if (state.recording) HolocallColors.Error else HolocallColors.PrimaryBlue,
                            )
                        }
                        if (state.recording) {
                            IconButton(
                                onClick = { if (state.recordingPaused) vm.resumeRecording() else vm.pauseRecording() },
                            ) {
                                Icon(
                                    if (state.recordingPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                    if (state.recordingPaused) "Resume recording" else "Pause recording",
                                    tint = HolocallColors.PrimaryBlue,
                                )
                            }
                            IconButton(onClick = { vm.finishRecording() }) {
                                Icon(Icons.Default.StopCircle, "Stop and preview", tint = HolocallColors.Success)
                            }
                        } else {
                            IconButton(onClick = { vm.toggleVoicePreviewPlayback() }, enabled = !state.uploadingVoice) {
                                Icon(
                                    if (state.voicePreviewPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    if (state.voicePreviewPlaying) "Pause preview" else "Play preview",
                                    tint = HolocallColors.PrimaryBlue,
                                )
                            }
                            IconButton(onClick = { vm.sendVoicePreview() }, enabled = !state.uploadingVoice) {
                                Icon(Icons.AutoMirrored.Filled.Send, "Send voice message", tint = HolocallColors.Success)
                            }
                        }
                    }
                }
            }

            // Composer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),

                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Text field
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        vm.notifyTyping()
                    },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Message…", fontSize = 14.sp) },
                    maxLines = 4,
                    shape = RoundedCornerShape(22.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = HolocallColors.PrimaryBlue,
                        unfocusedBorderColor = HolocallColors.Divider,
                    ),
                )

                // One compact attachment menu keeps photo and location actions handy.
                var attachmentMenu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { attachmentMenu = true }, enabled = !state.sending) {
                        Icon(Icons.Default.AttachFile, "Attachments", tint = HolocallColors.PrimaryBlue)
                    }
                    DropdownMenu(
                        expanded = attachmentMenu,
                        onDismissRequest = { attachmentMenu = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Take photo", color = HolocallColors.TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.CameraAlt, null, tint = HolocallColors.PrimaryBlue) },
                            onClick = {
                                attachmentMenu = false
                                runCatching {
                                    val directory = java.io.File(context.cacheDir, "chat_media")
                                    if (!directory.exists() && !directory.mkdirs()) error("Couldn't prepare camera storage")
                                    val photoFile = java.io.File(directory, "capture_${System.currentTimeMillis()}.jpg")
                                    cameraCaptureFile = photoFile
                                    cameraCaptureUri = androidx.core.content.FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        photoFile,
                                    )
                                    cameraCapture.launch(cameraCaptureUri!!)
                                }.onFailure {
                                    cameraCaptureFile?.delete()
                                    cameraCaptureFile = null
                                    cameraCaptureUri = null
                                    android.widget.Toast.makeText(context, "Couldn't open the camera", android.widget.Toast.LENGTH_SHORT).show()
                                }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Choose photo", color = HolocallColors.TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.Image, null, tint = HolocallColors.PrimaryBlue) },
                            onClick = { attachmentMenu = false; imagePicker.launch("image/*") },
                        )
                        DropdownMenuItem(
                            text = { Text("Choose video", color = HolocallColors.TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.VideoLibrary, null, tint = HolocallColors.PrimaryBlue) },
                            onClick = { attachmentMenu = false; videoPicker.launch("video/*") },
                        )
                        DropdownMenuItem(
                            text = { Text("Choose file (up to 3.5 MB)", color = HolocallColors.TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.AttachFile, null, tint = HolocallColors.PrimaryBlue) },
                            onClick = {
                                attachmentMenu = false
                                filePicker.launch(
                                    arrayOf(
                                        "application/pdf",
                                        "text/plain",
                                        "text/csv",
                                        "application/zip",
                                        "application/x-zip-compressed",
                                        "application/msword",
                                        "application/vnd.ms-excel",
                                        "application/vnd.ms-powerpoint",
                                        "application/rtf",
                                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                                    ),
                                )
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Share location", color = HolocallColors.TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.LocationOn, null, tint = HolocallColors.PrimaryBlue) },
                            onClick = {
                                attachmentMenu = false
                                if (vm.state.value.hasLocationPermission) vm.sendLocation()
                                else locationPermissionLauncher.launch(
                                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                                )
                            },
                        )
                        if (input.isNotBlank()) {
                            DropdownMenuItem(
                                text = { Text("Rewrite with AI", color = HolocallColors.TextPrimary) },
                                leadingIcon = { Icon(Icons.Default.AutoFixHigh, null, tint = HolocallColors.PrimaryBlue) },
                                onClick = { attachmentMenu = false; vm.rephraseDraft(input, "friendly") },
                            )
                        }
                    }
                }

                // Request RECORD_AUDIO at runtime. A call owns the microphone
                // while active, so voice-note capture is intentionally disabled there.
                val recordingNow = state.recording
                val hasMicPermission = androidx.core.content.ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                IconButton(
                    onClick = {
                        when {
                            recordingNow -> vm.finishRecording()
                            hasMicPermission -> vm.startRecording()
                            else -> microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    enabled = !callAudioActive && !state.uploadingVoice && !state.voicePreviewAvailable,
                ) {
                    Icon(
                        if (recordingNow) Icons.Default.StopCircle else Icons.Default.Mic,
                        contentDescription = if (recordingNow) "Stop and preview voice" else "Record voice",
                        tint = if (recordingNow) HolocallColors.Error else HolocallColors.PrimaryBlue,
                    )
                }

                // Send text (long-press = schedule) — gradient circular (per design ref)
                var sendMenu by remember { mutableStateOf(false) }
                Box {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(
                                androidx.compose.ui.graphics.Brush.linearGradient(
                                    listOf(HolocallColors.PrimaryBlue, HolocallColors.PrimaryPurple),
                                ),
                            )
                            .combinedClickable(
                                onClick = {
                                    if (input.isNotBlank() && !state.sending) {
                                        vm.sendText(input)
                                        input = ""
                                    }
                                },
                                onLongClick = { if (input.isNotBlank()) sendMenu = true },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            "Send",
                            tint = HolocallColors.TextPrimary,
                        )
                    }
                    DropdownMenu(
                        expanded = sendMenu,
                        onDismissRequest = { sendMenu = false },
                    ) {
                        Text(
                            "Schedule for:",
                            color = HolocallColors.TextSecondary,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(8.dp),
                        )
                        listOf(15 to "15 minutes", 60 to "1 hour", 180 to "3 hours", 540 to "Tomorrow 9:00").forEach { (mins, label) ->
                            DropdownMenuItem(
                                text = { Text(label, color = HolocallColors.TextPrimary) },
                                onClick = {
                                    sendMenu = false
                                    vm.sendScheduled(input, mins)
                                    input = ""
                                },
                            )
                        }
                    }
                }
            }

            // Stage B: STT/summary result dialog
            state.voiceToolResult?.let { vt ->
                AlertDialog(
                    onDismissRequest = { vm.dismissVoiceTool() },
                    containerColor = HolocallColors.SurfaceCard,
                    titleContentColor = HolocallColors.TextPrimary,
                    textContentColor = HolocallColors.TextPrimary,
                    confirmButton = { TextButton(onClick = { vm.dismissVoiceTool() }) { Text("Close") } },
                    title = { Text(if (vt.summary != null) "Voice summary" else "Transcript") },
                    text = {
                        Column {
                            if (!vt.ok) {
                                Text(vt.reason ?: "AI unavailable", color = HolocallColors.Error)
                            } else {
                                vt.summary?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                                vt.transcript?.let {
                                    Spacer(Modifier.height(8.dp))
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = HolocallColors.TextSecondary)
                                }
                                if (vt.transcript == null && vt.summary == null) Text("No speech detected")
                            }
                        }
                    },
                )
            }

            // Reply bar (Messenger-style)
            state.replyTo?.let { r ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = HolocallColors.SurfaceCard,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Reply, null, tint = HolocallColors.PrimaryBlue)
                        Column(Modifier.weight(1f).padding(8.dp)) {
                            Text(
                                r.senderName?.takeIf { it.isNotBlank() } ?: "Reply",
                                color = HolocallColors.PrimaryBlue,
                                fontSize = 12.sp,
                            )
                            Text(
                                r.text ?: when (r.type) {
                                    "AUDIO" -> "🎤 Voice message"
                                    "IMAGE" -> "📷 Photo"
                                    "LOCATION" -> "📍 Location"
                                    else -> "Message"
                                },
                                color = HolocallColors.TextSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                            )
                        }
                        IconButton(onClick = { vm.setReplyTo(null) }) {
                            Icon(Icons.Default.Close, "Cancel reply", tint = HolocallColors.TextSecondary)
                        }
                    }
                }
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
    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            containerColor = HolocallColors.SurfaceCard,
            titleContentColor = HolocallColors.TextPrimary,
            textContentColor = HolocallColors.TextSecondary,
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) {
                    Text("Done", color = HolocallColors.PrimaryBlue)
                }
            },
            title = { Text("Chat theme") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Saved for this conversation on this device.", fontSize = 12.sp)
                    listOf(
                        "midnight" to ("Midnight" to "Solid deep navy"),
                        "nebula" to ("Nebula" to "Soft violet starlight"),
                        "orbit" to ("Orbit" to "Indigo orbital glow"),
                    ).forEach { (themeId, details) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { chooseTheme(themeId) }
                                .padding(vertical = 4.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selectedTheme == themeId,
                                onClick = { chooseTheme(themeId) },
                                colors = RadioButtonDefaults.colors(selectedColor = HolocallColors.PrimaryBlue),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(details.first, color = HolocallColors.TextPrimary)
                                Text(details.second, fontSize = 11.sp, color = HolocallColors.TextSecondary)
                            }
                            Surface(
                                modifier = Modifier.size(30.dp),
                                shape = CircleShape,
                                color = when (themeId) {
                                    "nebula" -> HolocallColors.PrimaryPurple
                                    "orbit" -> HolocallColors.PrimaryBlue
                                    else -> HolocallColors.PrimaryBackground
                                },
                            ) {}
                        }
                    }
                }
            },
        )
    }

    // ===== Long-press action sheet (Reply / Forward / React / Translate) =====
    state.actionTarget?.let { target ->
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { vm.setActionTarget(null) },
            containerColor = HolocallColors.PrimaryBackground,
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    listOf("❤️", "😂", "👍", "🔥").forEach { emoji ->
                        Surface(
                            shape = androidx.compose.foundation.shape.CircleShape,
                            color = HolocallColors.SurfaceCard,
                            modifier = Modifier.clickable {
                                vm.react(target, emoji)
                            },
                        ) {
                            Text(
                                emoji,
                                fontSize = 24.sp,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                }
                ActionRow(Icons.Default.Reply, "Reply") {
                    vm.setReplyTo(target)
                    vm.setActionTarget(null)
                }
                ActionRow(Icons.Default.Share, "Forward") {
                    forwardingMessage = target
                    vm.setActionTarget(null)
                    vm.showForwardDialog(true)
                }
                if (target.type == "TEXT" && target.text != null) {
                    ActionRow(Icons.Default.Translate, "Translate (HOLOCALL AI)") {
                        vm.translate(target)
                    }
                }
                if (!target.mine) {
                    ActionRow(Icons.Default.Block, "Block user") {
                        vm.setActionTarget(null)
                        vm.blockPeer { }
                    }
                    var showReport by remember(target.id) { mutableStateOf(false) }
                    ActionRow(Icons.Default.Flag, "Report user") {
                        showReport = true
                    }
                    if (showReport) {
                        var reason by remember(target.id) { mutableStateOf("") }
                        var type by remember(target.id) { mutableStateOf("HARASSMENT") }
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { showReport = false },
                            containerColor = HolocallColors.SurfaceCard,
                            titleContentColor = HolocallColors.TextPrimary,
                            textContentColor = HolocallColors.TextPrimary,
                            confirmButton = {
                                TextButton(onClick = {
                                    showReport = false
                                    vm.setActionTarget(null)
                                    vm.reportPeer(type, reason.ifBlank { null }) { }
                                }) { Text("Submit") }
                            },
                            dismissButton = { TextButton(onClick = { showReport = false }) { Text("Cancel") } },
                            title = { Text("Report user", color = HolocallColors.TextPrimary) },
                            text = {
                                Column {
                                    listOf("IMPERSONATION", "HARASSMENT", "INAPPROPRIATE_CONTENT", "SPAM", "OTHER").forEach { t ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth().clickable { type = t },
                                        ) {
                                            androidx.compose.material3.RadioButton(selected = type == t, onClick = { type = t })
                                            Text(t.replace('_', ' '), style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                    androidx.compose.material3.OutlinedTextField(
                                        value = reason,
                                        onValueChange = { reason = it },
                                        placeholder = { Text("Details (optional)") },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            },
                        )
                    }
                }
                ActionRow(Icons.Default.Close, "Cancel") {
                    vm.setActionTarget(null)
                }
            }
        }
    }

    // ===== Forward dialog: pick a real conversation =====
    if (state.showForwardDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = {
                forwardingMessage = null
                vm.showForwardDialog(false)
            },
            containerColor = HolocallColors.SurfaceCard,
            titleContentColor = HolocallColors.TextPrimary,
            textContentColor = HolocallColors.TextPrimary,
            confirmButton = {},
            dismissButton = {},
            title = { Text("Forward to…", color = HolocallColors.TextPrimary) },
            text = {
                Column {
                    if (state.forwardTargets.isEmpty()) {
                        Text("No other conversations yet", color = HolocallColors.TextSecondary)
                    } else {
                        state.forwardTargets.take(12).forEach { (convId, name) ->
                            Text(
                                name,
                                color = HolocallColors.TextPrimary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        forwardingMessage?.let { vm.forwardTo(it, convId) }
                                        forwardingMessage = null
                                        vm.showForwardDialog(false)
                                    }
                                    .padding(vertical = 10.dp),
                            )
                        }
                    }
                }
            },
        )
    }

    // ===== HOLOCALL AI dialog (translate / summarize result) =====
    if (state.aiLoading || state.aiResult != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { vm.clearAiResult() },
            containerColor = HolocallColors.SurfaceCard,
            titleContentColor = HolocallColors.TextPrimary,
            textContentColor = HolocallColors.TextPrimary,
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { vm.clearAiResult() }) {
                    Text("OK", color = HolocallColors.PrimaryBlue)
                }
            },
            title = { Text("HOLOCALL AI", color = HolocallColors.TextPrimary) },
            text = {
                Column {
                    if (state.aiLoading) {
                        CircularProgressIndicator(color = HolocallColors.PrimaryBlue)
                    } else {
                        Text(state.aiResult ?: "", color = HolocallColors.TextPrimary)
                    }
                }
            },
        )
    }
}

@Composable
private fun AudioWaveform(
    levels: List<Float>,
    modifier: Modifier = Modifier,
    color: androidx.compose.ui.graphics.Color,
) {
    androidx.compose.foundation.Canvas(modifier) {
        val samples = levels.takeLast(32)
        val count = maxOf(20, samples.size)
        val slotWidth = size.width / count
        for (index in 0 until count) {
            val sampleIndex = index - (count - samples.size)
            val level = if (sampleIndex in samples.indices) samples[sampleIndex].coerceIn(0f, 1f) else 0.08f
            val barHeight = (size.height * (0.16f + level * 0.84f)).coerceAtMost(size.height)
            val x = slotWidth * index + slotWidth / 2f
            drawLine(
                color = color.copy(alpha = if (sampleIndex in samples.indices) 0.92f else 0.25f),
                start = androidx.compose.ui.geometry.Offset(x, (size.height - barHeight) / 2f),
                end = androidx.compose.ui.geometry.Offset(x, (size.height + barHeight) / 2f),
                strokeWidth = maxOf(2.dp.toPx(), slotWidth * 0.42f),
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun ActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = HolocallColors.PrimaryBlue)
        Spacer(Modifier.width(12.dp))
        Text(title, color = HolocallColors.TextPrimary)
    }
}

@Composable
private fun MessageBubble(
    message: ChatMessage,
    playing: Boolean,
    onPlayPause: () -> Unit,
    onOpenLocation: (Double, Double) -> Unit,
    imageAuthHeader: String,
    onDownloadAttachment: (ChatMessage, (java.io.File?, String?) -> Unit) -> Unit,
    isGroup: Boolean,
    onLongPress: (ChatMessage) -> Unit,
    onTranscribe: (ChatMessage) -> Unit = {},
    voiceToolLoadingFor: String? = null,
) {
    val contentColor = HolocallColors.TextPrimary
    val bubbleBrush = if (message.mine) {
        androidx.compose.ui.graphics.Brush.linearGradient(
            listOf(HolocallColors.PrimaryBlue, HolocallColors.PrimaryPurple),
        )
    } else null

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.mine) Alignment.End else Alignment.Start,
    ) {
        if (isGroup && !message.mine && message.senderName != null) {
            Text(
                message.senderName,
                color = HolocallColors.PrimaryBlue,
                fontSize = 11.sp,
                modifier = Modifier.padding(start = 12.dp, bottom = 2.dp),
            )
        }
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
            color = if (message.mine) androidx.compose.ui.graphics.Color.Transparent else HolocallColors.SurfaceCard,
            modifier = Modifier
                .widthIn(max = 280.dp)
                .then(
                    if (message.mine) {
                        Modifier.background(
                            androidx.compose.ui.graphics.Brush.linearGradient(
                                listOf(HolocallColors.PrimaryBlue, HolocallColors.PrimaryPurple),
                            ),
                            shape = RoundedCornerShape(
                                topStart = 16.dp,
                                topEnd = 16.dp,
                                bottomStart = 4.dp,
                                bottomEnd = 16.dp,
                            ),
                        )
                    } else Modifier,
                )
                .combinedClickable(
                    onClick = {},
                    onLongClick = { onLongPress(message) },
                ),
        ) {
            // Quoted reply block (Messenger-style)
            if (message.replyToId != null) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = HolocallColors.PrimaryBackground.copy(alpha = 0.55f),
                    modifier = Modifier
                        .padding(start = 8.dp, end = 8.dp, top = 8.dp)
                        .fillMaxWidth(),
                ) {
                    Column(Modifier.padding(8.dp)) {
                        Text(
                            message.replyToSender?.takeIf { it.isNotBlank() } ?: "Reply",
                            color = HolocallColors.PrimaryBlue,
                            fontSize = 11.sp,
                        )
                        Text(
                            message.replyToPreview ?: "",
                            color = contentColor.copy(alpha = 0.8f),
                            fontSize = 12.sp,
                            maxLines = 2,
                        )
                    }
                }
            }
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
                        // Stage B: one-tap STT on any voice note
                        if (voiceToolLoadingFor == message.id) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = contentColor,
                            )
                        } else {
                            Text(
                                "Aa",
                                color = contentColor,
                                fontSize = 11.sp,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onTranscribe(message) }
                                    .padding(horizontal = 4.dp),
                            )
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
                        ?.let { "${BuildConfig.API_BASE_URL}media/${it.removePrefix("db:")}" }
                    val imageContext = LocalContext.current
                    var imageFailed by remember(message.id, mediaUrl, imageAuthHeader) { mutableStateOf(false) }
                    var retryIndex by remember(message.id, mediaUrl, imageAuthHeader) { mutableStateOf(0) }
                    if (mediaUrl != null && !imageFailed) {
                        coil.compose.AsyncImage(
                            model = coil.request.ImageRequest.Builder(imageContext)
                                .data(if (retryIndex == 0) mediaUrl else "$mediaUrl?retry=$retryIndex")
                                .addHeader("Authorization", imageAuthHeader)
                                .memoryCachePolicy(coil.request.CachePolicy.DISABLED)
                                .diskCachePolicy(coil.request.CachePolicy.DISABLED)
                                .crossfade(false)
                                .build(),
                            contentDescription = "Shared photo",
                            contentScale = ContentScale.Crop,
                            onState = { painterState ->
                                if (painterState is coil.compose.AsyncImagePainter.State.Error) imageFailed = true
                            },
                            modifier = Modifier
                                .padding(6.dp)
                                .widthIn(max = 240.dp)
                                .heightIn(max = 260.dp)
                                .clip(RoundedCornerShape(12.dp)),
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .padding(8.dp)
                                .width(210.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(HolocallColors.SecondaryBackground)
                                .padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(Icons.Default.BrokenImage, null, tint = HolocallColors.TextSecondary, modifier = Modifier.size(28.dp))
                            Text(
                                if (mediaUrl == null) "Photo attachment is unavailable" else "Photo couldn't load",
                                color = HolocallColors.TextPrimary,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center,
                            )
                            if (mediaUrl != null) {
                                TextButton(onClick = { imageFailed = false; retryIndex++ }) { Text("Try again") }
                            }
                        }
                    }
                }
                "FILE" -> {
                    val attachmentContext = LocalContext.current
                    val isVideo = message.mediaMimeType?.startsWith("video/") == true ||
                        message.mediaMimeType.isNullOrBlank() && message.text?.startsWith("video:") == true
                    var openingAttachment by remember(message.id) { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .widthIn(min = 190.dp, max = 250.dp)
                            .clickable(enabled = !openingAttachment) {
                                openingAttachment = true
                                onDownloadAttachment(message) { file, error ->
                                    openingAttachment = false
                                    if (file == null) {
                                        android.widget.Toast.makeText(
                                            attachmentContext,
                                            error ?: "Couldn't download this attachment",
                                            android.widget.Toast.LENGTH_LONG,
                                        ).show()
                                    } else {
                                        runCatching {
                                            val uri = androidx.core.content.FileProvider.getUriForFile(
                                                attachmentContext,
                                                "${attachmentContext.packageName}.fileprovider",
                                                file,
                                            )
                                            val mime = message.mediaMimeType
                                                ?: attachmentContext.contentResolver.getType(uri)
                                                ?: "application/octet-stream"
                                            attachmentContext.startActivity(
                                                Intent(Intent.ACTION_VIEW).apply {
                                                    setDataAndType(uri, mime)
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                },
                                            )
                                        }.onFailure {
                                            android.widget.Toast.makeText(
                                                attachmentContext,
                                                "No app can open this ${if (isVideo) "video" else "file"}",
                                                android.widget.Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    }
                                }
                            }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (isVideo) Icons.Default.PlayCircle else Icons.Default.InsertDriveFile,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(32.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                message.mediaFileName ?: if (isVideo) "Video" else "File attachment",
                                color = contentColor,
                                fontSize = 13.sp,
                                maxLines = 2,
                            )
                            Text(
                                if (openingAttachment) "Downloading…" else message.mediaMimeType ?: "Tap to open",
                                color = contentColor.copy(alpha = 0.75f),
                                fontSize = 10.sp,
                            )
                        }
                        if (openingAttachment) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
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
            // Time + delivery ticks footer (Messenger-style)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = formatBubbleTime(message.createdAt),
                    color = if (message.mine) HolocallColors.TextPrimary.copy(alpha = 0.85f) else HolocallColors.TextSecondary,
                    fontSize = 10.sp,
                )
                if (message.mine) {
                    Spacer(Modifier.width(3.dp))
                    Icon(
                        if (message.readAt != null) Icons.Default.DoneAll else Icons.Default.Done,
                        contentDescription = if (message.readAt != null) "Seen" else "Sent",
                        tint = if (message.readAt != null) HolocallColors.PrimaryBlue
                            else HolocallColors.TextPrimary.copy(alpha = 0.78f),
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
    }

        // Messenger-style reactions chips under the bubble.
        if (message.reactions.isNotEmpty()) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                message.reactions.values.distinct().forEach { emoji ->
                    Surface(
                        shape = androidx.compose.foundation.shape.CircleShape,
                        color = HolocallColors.SurfaceCard,
                    ) {
                        Text(
                            emoji,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }
}


private fun formatBubbleTime(iso: String): String = runCatching {
    val t = java.time.OffsetDateTime.parse(iso)
    t.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH))
}.getOrDefault("")
